const MAX_STATUS_BODY_BYTES = 16 * 1024;
const MAX_MUTATION_BODY_BYTES = 4 * 1024;
const MAX_TIDS = 50;
const MIN_REPORTS = 2;
const STATUS_RATE_LIMIT_PER_MINUTE = 120;
const MUTATION_RATE_LIMIT_PER_MINUTE = 30;
const REPORT_WINDOW_MS = 30 * 24 * 60 * 60 * 1000;
const ALIVE_CONFIRMATION_WINDOW_MS = 60 * 60 * 1000;
const CLEANUP_INTERVAL_MS = 5 * 60 * 1000;
const MIN_ALIVE_CONFIRMATIONS = 2;
const lastCleanupByDb = new WeakMap();
const TID_PATTERN = /^[0-9]{1,20}$/;
const LINK_HASH_PATTERN = /^[a-f0-9]{64}$/;
const LINK_HASH_PREFIX_PATTERN = /^[a-f0-9]{16}$/;
const LINK_HASH_PREFIX_LENGTH = 16;
const ERROR_TYPES = new Set(['expired', 'deleted', 'not_found']);

// Native-app API only: no CORS headers are emitted.
function jsonResponse(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Cache-Control': 'no-store',
      'Content-Type': 'application/json; charset=utf-8',
      ...extraHeaders,
    },
  });
}

function validTid(value) {
  return typeof value === 'string' && TID_PATTERN.test(value);
}

function validHash(value) {
  return typeof value === 'string' && LINK_HASH_PATTERN.test(value);
}

function validHashPrefix(value) {
  return typeof value === 'string' && LINK_HASH_PREFIX_PATTERN.test(value);
}

function exactKeys(value, expected) {
  return value !== null && typeof value === 'object' && !Array.isArray(value) &&
    Object.keys(value).length === expected.length && expected.every((key) => Object.hasOwn(value, key));
}

async function readJson(request, maxBytes) {
  const declaredLength = Number(request.headers.get('Content-Length'));
  if (Number.isFinite(declaredLength) && declaredLength > maxBytes) return { error: 413 };
  if (!request.headers.get('Content-Type')?.toLowerCase().startsWith('application/json')) return { error: 415 };
  if (!request.body) return { error: 400 };

  const reader = request.body.getReader();
  const chunks = [];
  let length = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > maxBytes) {
        await reader.cancel();
        return { error: 413 };
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const bytes = new Uint8Array(length);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  try {
    const body = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
    if (body === null || typeof body !== 'object' || Array.isArray(body)) return { error: 400 };
    return { body };
  } catch {
    return { error: 400 };
  }
}

async function sha256(value) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
}

async function clientIpHash(request, salt) {
  const ip = request.headers.get('CF-Connecting-IP')?.trim();
  if (!ip || ip.length > 128) return null;
  return sha256(`${salt}\u0000${ip}`);
}

async function checkRateLimit(db, ipHash, scope, limit, now) {
  const minute = Math.floor(now / 60_000);
  const row = await db.prepare(`
    INSERT INTO rate_limits (ip_hash, scope, minute_bucket, requests)
    VALUES (?, ?, ?, 1)
    ON CONFLICT(ip_hash, scope, minute_bucket) DO UPDATE SET requests = requests + 1
    RETURNING requests
  `).bind(ipHash, scope, minute).first();
  return Number(row?.requests) <= limit;
}

async function cleanupExpiredRows(db, now) {
  const cutoff = now - REPORT_WINDOW_MS;
  const oldMinute = Math.floor(now / 60_000) - 2;
  await db.prepare('DELETE FROM reports WHERE created_at < ?').bind(cutoff).run();
  await db.prepare('DELETE FROM alive_confirmations WHERE created_at < ?')
    .bind(now - ALIVE_CONFIRMATION_WINDOW_MS).run();
  await db.prepare('DELETE FROM rate_limits WHERE minute_bucket < ?').bind(oldMinute).run();
}

async function maybeCleanupExpiredRows(db, now) {
  const lastCleanupAt = lastCleanupByDb.get(db) ?? 0;
  if (lastCleanupAt > 0 && now - lastCleanupAt < CLEANUP_INTERVAL_MS) return;
  await cleanupExpiredRows(db, now);
  lastCleanupByDb.set(db, now);
}

async function status(db, tids, now) {
  if (tids.length === 0) return { items: [] };
  const placeholders = tids.map(() => '?').join(',');
  const result = await db.prepare(`
    SELECT tid, link_hash AS linkHash,
      COUNT(DISTINCT ip_hash) AS reports,
      MAX(created_at) AS lastReportedAt
    FROM reports
    WHERE tid IN (${placeholders}) AND created_at >= ?
    GROUP BY tid, link_hash
    HAVING COUNT(DISTINCT ip_hash) >= ?
    ORDER BY lastReportedAt DESC
  `).bind(...tids, now - REPORT_WINDOW_MS, MIN_REPORTS).all();

  const latest = new Map();
  for (const row of result.results ?? []) {
    if (!validTid(row.tid) || !validHash(row.linkHash)) continue;
    if (!Number.isInteger(Number(row.reports)) || !Number.isFinite(Number(row.lastReportedAt))) continue;
    // Never return the full hash; a 16-hex prefix is enough for the client
    // to match the link it already holds.
    const linkHashPrefix = row.linkHash.slice(0, LINK_HASH_PREFIX_LENGTH);
    const key = `${row.tid}:${linkHashPrefix}`;
    if (!latest.has(key)) {
      latest.set(key, {
        tid: row.tid,
        reports: Number(row.reports),
        lastReportedAt: Number(row.lastReportedAt),
        linkHashPrefix,
        status: 'suspected_dead',
      });
    }
  }
  return { items: [...latest.values()].sort((left, right) => left.tid.localeCompare(right.tid) || right.lastReportedAt - left.lastReportedAt) };
}

async function report(db, ipHash, body, now) {
  const day = new Date(now).toISOString().slice(0, 10);
  await db.prepare(`
    INSERT OR IGNORE INTO reports
      (tid, link_hash, ip_hash, day, error_type, app_version, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).bind(body.tid, body.linkHash, ipHash, day, body.errorType, body.appVersion, now).run();
  const row = await db.prepare(`
    SELECT COUNT(DISTINCT ip_hash) AS reports
    FROM reports
    WHERE tid = ? AND link_hash = ? AND created_at >= ?
  `).bind(body.tid, body.linkHash, now - REPORT_WINDOW_MS).first();
  return { ok: true, reports: Number(row?.reports ?? 0) };
}

async function alive(db, ipHash, body, now) {
  await db.prepare(`
    INSERT OR IGNORE INTO alive_confirmations (tid, link_hash, ip_hash, created_at)
    VALUES (?, ?, ?, ?)
  `).bind(body.tid, body.linkHashPrefix, ipHash, now).run();
  const row = await db.prepare(`
    SELECT COUNT(DISTINCT ip_hash) AS confirmations
    FROM alive_confirmations
    WHERE tid = ? AND link_hash = ? AND created_at >= ?
  `).bind(body.tid, body.linkHashPrefix, now - ALIVE_CONFIRMATION_WINDOW_MS).first();
  const confirmations = Number(row?.confirmations ?? 0);
  if (confirmations < MIN_ALIVE_CONFIRMATIONS) {
    return { ok: true, cleared: false, confirmations };
  }

  const result = await db.prepare('DELETE FROM reports WHERE tid = ? AND substr(link_hash, 1, 16) = ?')
    .bind(body.tid, body.linkHashPrefix).run();
  await db.prepare('DELETE FROM alive_confirmations WHERE tid = ? AND link_hash = ?')
    .bind(body.tid, body.linkHashPrefix).run();
  return { ok: true, cleared: Number(result.meta?.changes ?? 0) > 0, confirmations };
}

function validateBody(path, body) {
  if (path === '/v1/status') {
    if (!exactKeys(body, ['tids']) || !Array.isArray(body.tids) || body.tids.length > MAX_TIDS || !body.tids.every(validTid)) return null;
    return { tids: [...new Set(body.tids)] };
  }
  if (path === '/v1/report') {
    if (!exactKeys(body, ['tid', 'linkHash', 'errorType', 'appVersion']) || !validTid(body.tid) ||
      !validHash(body.linkHash) || !ERROR_TYPES.has(body.errorType) ||
      typeof body.appVersion !== 'string' || !/^[A-Za-z0-9._+-]{1,32}$/.test(body.appVersion)) return null;
    return body;
  }
  if (path === '/v1/alive') {
    if (!exactKeys(body, ['tid', 'linkHashPrefix']) || !validTid(body.tid) || !validHashPrefix(body.linkHashPrefix)) return null;
    return body;
  }
  return null;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (!['/v1/status', '/v1/report', '/v1/alive'].includes(url.pathname)) return jsonResponse({ error: 'not_found' }, 404);
    if (request.method !== 'POST') return jsonResponse({ error: 'method_not_allowed' }, 405, { Allow: 'POST' });

    const path = url.pathname;
    const limit = path === '/v1/status' ? MAX_STATUS_BODY_BYTES : MAX_MUTATION_BODY_BYTES;
    const decoded = await readJson(request, limit);
    if (decoded.error) return jsonResponse({ error: decoded.error === 413 ? 'payload_too_large' : 'invalid_request' }, decoded.error);
    const body = validateBody(path, decoded.body);
    if (!body) return jsonResponse({ error: 'invalid_request' }, 400);

    if (!env.DB || typeof env.IP_HASH_SALT !== 'string' || env.IP_HASH_SALT.length < 32) {
      return jsonResponse({ error: 'service_unavailable' }, 503);
    }
    const ipHash = await clientIpHash(request, env.IP_HASH_SALT);
    if (!ipHash) return jsonResponse({ error: 'client_ip_unavailable' }, 400);

    const now = Date.now();
    try {
      const rateLimitScope = path === '/v1/status' ? 'status' : 'mutation';
      const rateLimit = rateLimitScope === 'status' ? STATUS_RATE_LIMIT_PER_MINUTE : MUTATION_RATE_LIMIT_PER_MINUTE;
      if (!await checkRateLimit(env.DB, ipHash, rateLimitScope, rateLimit, now)) {
        return jsonResponse({ error: 'rate_limited' }, 429, { 'Retry-After': '60' });
      }
      await maybeCleanupExpiredRows(env.DB, now);
      if (path === '/v1/status') return jsonResponse(await status(env.DB, body.tids, now));
      if (path === '/v1/report') return jsonResponse(await report(env.DB, ipHash, body, now));
      return jsonResponse(await alive(env.DB, ipHash, body, now));
    } catch {
      return jsonResponse({ error: 'service_unavailable' }, 503);
    }
  },
};
