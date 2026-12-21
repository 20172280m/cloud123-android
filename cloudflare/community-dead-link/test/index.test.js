import test from 'node:test';
import assert from 'node:assert/strict';
import worker from '../src/index.js';

class FakeD1 {
  constructor() {
    this.reports = [];
    this.rateLimits = new Map();
    this.aliveConfirmations = [];
    this.statements = [];
  }

  prepare(sql) {
    return new FakeStatement(this, sql);
  }
}

class FakeStatement {
  constructor(db, sql) {
    this.db = db;
    this.sql = sql;
    this.values = [];
    db.statements.push(sql);
  }

  bind(...values) {
    this.values = values;
    return this;
  }

  async first() {
    if (this.sql.includes('INSERT INTO rate_limits')) {
      const [ipHash, scope, minute] = this.values;
      const key = `${ipHash}:${scope}:${minute}`;
      const requests = (this.db.rateLimits.get(key) ?? 0) + 1;
      this.db.rateLimits.set(key, requests);
      return { requests };
    }
    if (this.sql.includes('FROM alive_confirmations')) {
      const [tid, linkHash, cutoff] = this.values;
      const rows = this.db.aliveConfirmations.filter((row) => row.tid === tid && row.linkHash === linkHash && row.createdAt >= cutoff);
      return { confirmations: new Set(rows.map((row) => row.ipHash)).size };
    }
    if (this.sql.includes('COUNT(DISTINCT ip_hash)')) {
      const [tid, linkHash, cutoff] = this.values;
      const rows = this.db.reports.filter((row) => row.tid === tid && row.linkHash === linkHash && row.createdAt >= cutoff);
      return { reports: new Set(rows.map((row) => row.ipHash)).size };
    }
    throw new Error(`Unsupported first query: ${this.sql}`);
  }

  async all() {
    if (this.sql.includes('GROUP BY tid, link_hash')) {
      const tids = this.values.slice(0, -2);
      const cutoff = this.values.at(-2);
      const minReports = this.values.at(-1);
      const rows = this.db.reports.filter((row) => tids.includes(row.tid) && row.createdAt >= cutoff);
      const grouped = new Map();
      for (const row of rows) {
        const key = `${row.tid}:${row.linkHash}`;
        const current = grouped.get(key) ?? { tid: row.tid, linkHash: row.linkHash, ips: new Set(), lastReportedAt: 0 };
        current.ips.add(row.ipHash);
        current.lastReportedAt = Math.max(current.lastReportedAt, row.createdAt);
        grouped.set(key, current);
      }
      return {
        results: [...grouped.values()].filter(({ ips }) => ips.size >= minReports).map(({ tid, linkHash, ips, lastReportedAt }) => ({
          tid, linkHash, reports: ips.size, lastReportedAt,
        })),
      };
    }
    throw new Error(`Unsupported all query: ${this.sql}`);
  }

  async run() {
    if (this.sql.includes('DELETE FROM reports WHERE created_at <')) {
      const [cutoff] = this.values;
      this.db.reports = this.db.reports.filter((row) => row.createdAt >= cutoff);
      return { meta: { changes: 0 } };
    }
    if (this.sql.includes('DELETE FROM alive_confirmations WHERE created_at <')) {
      const [cutoff] = this.values;
      this.db.aliveConfirmations = this.db.aliveConfirmations.filter((row) => row.createdAt >= cutoff);
      return { meta: { changes: 0 } };
    }
    if (this.sql.includes('DELETE FROM rate_limits WHERE minute_bucket <')) {
      const [cutoff] = this.values;
      for (const key of this.db.rateLimits.keys()) {
        if (Number(key.split(':').at(-1)) < cutoff) this.db.rateLimits.delete(key);
      }
      return { meta: { changes: 0 } };
    }
    if (this.sql.includes('DELETE FROM alive_confirmations WHERE tid = ? AND link_hash = ?')) {
      const [tid, linkHash] = this.values;
      const before = this.db.aliveConfirmations.length;
      this.db.aliveConfirmations = this.db.aliveConfirmations.filter((row) => row.tid !== tid || row.linkHash !== linkHash);
      return { meta: { changes: before - this.db.aliveConfirmations.length } };
    }
    if (this.sql.includes('DELETE FROM reports WHERE tid = ? AND substr(link_hash, 1, 16) = ?')) {
      const [tid, linkHashPrefix] = this.values;
      const before = this.db.reports.length;
      this.db.reports = this.db.reports.filter((row) => row.tid !== tid || row.linkHash.slice(0, 16) !== linkHashPrefix);
      return { meta: { changes: before - this.db.reports.length } };
    }
    if (this.sql.includes('INTO alive_confirmations')) {
      const [tid, linkHash, ipHash, createdAt] = this.values;
      const exists = this.db.aliveConfirmations.some((row) => row.tid === tid && row.linkHash === linkHash && row.ipHash === ipHash);
      if (!exists) this.db.aliveConfirmations.push({ tid, linkHash, ipHash, createdAt });
      return { meta: { changes: exists ? 0 : 1 } };
    }
    if (this.sql.includes('INTO reports')) {
      const [tid, linkHash, ipHash, day, errorType, appVersion, createdAt] = this.values;
      const exists = this.db.reports.some((row) => row.tid === tid && row.linkHash === linkHash && row.ipHash === ipHash && row.day === day);
      if (!exists) this.db.reports.push({ tid, linkHash, ipHash, day, errorType, appVersion, createdAt });
      return { meta: { changes: exists ? 0 : 1 } };
    }
    if (this.sql.includes('DELETE FROM reports WHERE tid = ?')) {
      const [tid] = this.values;
      const before = this.db.reports.length;
      this.db.reports = this.db.reports.filter((row) => row.tid !== tid);
      return { meta: { changes: before - this.db.reports.length } };
    }
    throw new Error(`Unsupported run query: ${this.sql}`);
  }
}

function makeEnv() {
  return { DB: new FakeD1(), IP_HASH_SALT: 'test-salt-that-is-long-enough-for-tests' };
}

function request(path, body, ip = '192.0.2.1') {
  return new Request(`https://worker.test${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': ip },
    body: JSON.stringify(body),
  });
}

async function json(response) {
  return response.json();
}

const linkHash = 'a'.repeat(64);

test('reports are deduplicated per thread, hash, IP, and UTC day', async () => {
  const env = makeEnv();
  const body = { tid: '123', linkHash, errorType: 'expired', appVersion: '1.1.33' };
  const first = await worker.fetch(request('/v1/report', body), env);
  const duplicate = await worker.fetch(request('/v1/report', body), env);
  assert.equal(first.status, 200);
  assert.equal((await json(first)).reports, 1);
  assert.equal((await json(duplicate)).reports, 1);
  assert.equal(env.DB.reports.length, 1);
});

test('status waits for two distinct IP reports for the same link hash', async () => {
  const env = makeEnv();
  const body = { tid: '123', linkHash, errorType: 'not_found', appVersion: '1.1.33' };
  await worker.fetch(request('/v1/report', body, '192.0.2.1'), env);
  const belowThreshold = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.deepEqual((await json(belowThreshold)).items, []);
  await worker.fetch(request('/v1/report', body, '192.0.2.1'), env);
  const duplicateIp = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.deepEqual((await json(duplicateIp)).items, []);
  await worker.fetch(request('/v1/report', body, '192.0.2.2'), env);
  const after = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.deepEqual((await json(after)).items, [{
    tid: '123', reports: 2, lastReportedAt: Math.max(...env.DB.reports.map((row) => row.createdAt)),
    linkHashPrefix: linkHash.slice(0, 16), status: 'suspected_dead',
  }]);
  assert.equal(after.headers.get('Access-Control-Allow-Origin'), null);
});

test('reports older than 30 days are removed before status is returned', async () => {
  const env = makeEnv();
  env.DB.reports.push({
    tid: '123', linkHash, ipHash: 'b'.repeat(64), day: '2020-01-01',
    errorType: 'expired', appVersion: '1.1.33', createdAt: Date.now() - 31 * 24 * 60 * 60 * 1000,
  });
  const response = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.deepEqual((await json(response)).items, []);
  assert.equal(env.DB.reports.length, 0);
});

test('status keeps separate share hashes for the same thread after two distinct reports each', async () => {
  const env = makeEnv();
  for (const hash of [linkHash, 'b'.repeat(64)]) {
    for (const ip of ['192.0.2.1', '192.0.2.2']) {
      await worker.fetch(request('/v1/report', {
        tid: '123', linkHash: hash, errorType: 'deleted', appVersion: '1.1.33',
      }, ip), env);
    }
  }
  const response = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  const items = (await json(response)).items;
  assert.deepEqual(new Set(items.map((item) => item.linkHashPrefix)), new Set(['a'.repeat(16), 'b'.repeat(16)]));
  assert.ok(items.every((item) => !('linkHash' in item)));
});

test('alive clears only an exact thread and hash prefix after two distinct IP confirmations', async () => {
  const env = makeEnv();
  for (const [tid, hash] of [['123', linkHash], ['456', linkHash], ['123', 'b'.repeat(64)]]) {
    await worker.fetch(request('/v1/report', { tid, linkHash: hash, errorType: 'deleted', appVersion: '1.1.33' }, `${tid}-${hash[0]}`), env);
  }

  const linkHashPrefix = linkHash.slice(0, 16);
  const first = await worker.fetch(request('/v1/alive', { tid: '123', linkHashPrefix }, '198.51.100.1'), env);
  assert.deepEqual(await json(first), { ok: true, cleared: false, confirmations: 1 });
  assert.equal(env.DB.reports.length, 3);
  assert.equal(env.DB.aliveConfirmations.length, 1);
  assert.equal(env.DB.aliveConfirmations[0].linkHash, linkHashPrefix);
  assert.match(env.DB.aliveConfirmations[0].ipHash, /^[a-f0-9]{64}$/);
  assert.equal(JSON.stringify(env.DB.aliveConfirmations).includes('198.51.100.1'), false);

  const sameIp = await worker.fetch(request('/v1/alive', { tid: '123', linkHashPrefix }, '198.51.100.1'), env);
  assert.deepEqual(await json(sameIp), { ok: true, cleared: false, confirmations: 1 });
  assert.equal(env.DB.aliveConfirmations.length, 1);

  const otherThread = await worker.fetch(request('/v1/alive', { tid: '456', linkHashPrefix }, '198.51.100.2'), env);
  assert.deepEqual(await json(otherThread), { ok: true, cleared: false, confirmations: 1 });
  assert.equal(env.DB.reports.length, 3);

  const secondIp = await worker.fetch(request('/v1/alive', { tid: '123', linkHashPrefix }, '198.51.100.3'), env);
  assert.deepEqual(await json(secondIp), { ok: true, cleared: true, confirmations: 2 });
  assert.equal(env.DB.reports.length, 2);
  assert.ok(env.DB.reports.some((row) => row.tid === '123' && row.linkHash === 'b'.repeat(64)));
  assert.ok(env.DB.reports.some((row) => row.tid === '456'));
  assert.ok(!env.DB.aliveConfirmations.some((row) => row.tid === '123' && row.linkHash === linkHash));
});

test('alive confirmations expire after one hour and cannot be combined with a new vote', async () => {
  const env = makeEnv();
  const now = Date.now();
  const linkHashPrefix = linkHash.slice(0, 16);
  env.DB.aliveConfirmations.push({
    tid: '123', linkHash: linkHashPrefix, ipHash: 'a'.repeat(64), createdAt: now - 60 * 60 * 1000 - 1,
  });
  env.DB.reports.push({
    tid: '123', linkHash, ipHash: 'b'.repeat(64), day: '2026-12-18',
    errorType: 'deleted', appVersion: '1.1.33', createdAt: now,
  });

  const response = await worker.fetch(request('/v1/alive', { tid: '123', linkHashPrefix }, '203.0.113.8'), env);

  assert.deepEqual(await json(response), { ok: true, cleared: false, confirmations: 1 });
  assert.equal(env.DB.reports.length, 1);
  assert.equal(env.DB.aliveConfirmations.length, 1);
  assert.equal(env.DB.aliveConfirmations[0].createdAt >= now - 60 * 60 * 1000, true);
});

test('does not emit permissive CORS headers', async () => {
  const env = makeEnv();
  const response = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  const options = await worker.fetch(new Request('https://worker.test/v1/status', { method: 'OPTIONS' }), env);
  assert.deepEqual([...response.headers.keys()].filter((name) => name.toLowerCase().startsWith('access-control-')), []);
  assert.deepEqual([...options.headers.keys()].filter((name) => name.toLowerCase().startsWith('access-control-')), []);
});

test('validates methods, IDs, hashes, error types, count limits, and bounded request bodies', async () => {
  const env = makeEnv();
  const invalidTid = await worker.fetch(request('/v1/report', { tid: 'x', linkHash, errorType: 'expired', appVersion: '1.1.33' }), env);
  assert.equal(invalidTid.status, 400);
  const invalidType = await worker.fetch(request('/v1/report', { tid: '123', linkHash, errorType: 'timeout', appVersion: '1.1.33' }), env);
  assert.equal(invalidType.status, 400);
  const invalidHash = await worker.fetch(request('/v1/report', { tid: '123', linkHash: 'invalid', errorType: 'expired', appVersion: '1.1.33' }), env);
  assert.equal(invalidHash.status, 400);
  const extraCredential = await worker.fetch(request('/v1/report', {
    tid: '123', linkHash, errorType: 'expired', appVersion: '1.1.33', cookie: 'must-not-be-accepted',
  }), env);
  assert.equal(extraCredential.status, 400);
  const tooMany = await worker.fetch(request('/v1/status', { tids: Array.from({ length: 51 }, (_, index) => String(index + 1)) }), env);
  assert.equal(tooMany.status, 400);
  const oversized = await worker.fetch(new Request('https://worker.test/v1/status', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.1' },
    body: ' '.repeat(16 * 1024 + 1),
  }), env);
  assert.equal(oversized.status, 413);
  const oversizedReport = await worker.fetch(new Request('https://worker.test/v1/report', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.1' },
    body: ' '.repeat(4 * 1024 + 1),
  }), env);
  assert.equal(oversizedReport.status, 413);
  const get = await worker.fetch(new Request('https://worker.test/v1/status'), env);
  assert.equal(get.status, 405);
  const options = await worker.fetch(new Request('https://worker.test/v1/status', { method: 'OPTIONS' }), env);
  assert.equal(options.status, 405);
  assert.equal(options.headers.get('Access-Control-Allow-Origin'), null);
  const fullHashAlive = await worker.fetch(request('/v1/alive', { tid: '123', linkHash }), env);
  assert.equal(fullHashAlive.status, 400);
});

test('allows 120 status queries per minute and keeps raw addresses out of storage', async () => {
  const env = makeEnv();
  let final;
  for (let index = 0; index < 120; index += 1) {
    final = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
    assert.equal(final.status, 200);
  }
  final = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.equal(final.status, 429);
  assert.equal(env.DB.rateLimits.size, 1);
  assert.equal(JSON.stringify(env.DB.reports).includes('192.0.2.1'), false);
  assert.equal([...env.DB.rateLimits.keys()].some((key) => key.includes('192.0.2.1')), false);
});

test('reports and alive share a separate 30-request mutation limit', async () => {
  const env = makeEnv();
  for (let index = 0; index < 30; index += 1) {
    const response = await worker.fetch(request('/v1/report', {
      tid: '123', linkHash, errorType: 'deleted', appVersion: '1.1.33',
    }), env);
    assert.equal(response.status, 200);
  }
  const limited = await worker.fetch(request('/v1/alive', { tid: '123', linkHashPrefix: linkHash.slice(0, 16) }), env);
  assert.equal(limited.status, 429);
  assert.equal([...env.DB.rateLimits.keys()].some((key) => key.includes(':status:')), false);
});

test('expired rate-limit buckets from every scope are cleaned during requests', async () => {
  const env = makeEnv();
  env.DB.rateLimits.set('old-status:status:1', 1);
  env.DB.rateLimits.set('old-mutation:mutation:1', 1);
  env.DB.aliveConfirmations.push({
    tid: '123', linkHash, ipHash: 'a'.repeat(64), createdAt: Date.now() - 60 * 60 * 1000 - 1,
  });

  const response = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);

  assert.equal(response.status, 200);
  assert.equal(env.DB.rateLimits.has('old-status:status:1'), false);
  assert.equal(env.DB.rateLimits.has('old-mutation:mutation:1'), false);
  assert.equal(env.DB.aliveConfirmations.length, 0);
});

test('rejects requests without Cloudflare client IP metadata', async () => {
  const env = makeEnv();
  const response = await worker.fetch(new Request('https://worker.test/v1/status', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ tids: ['123'] }),
  }), env);
  assert.equal(response.status, 400);
});

test('throttles expired-row cleanup on repeated requests against the same DB', async () => {
  const env = makeEnv();
  const first = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.equal(first.status, 200);
  const deletesAfterFirst = env.DB.statements.filter((sql) => sql.startsWith('DELETE FROM')).length;
  assert.equal(deletesAfterFirst, 3);

  const second = await worker.fetch(request('/v1/status', { tids: ['123'] }), env);
  assert.equal(second.status, 200);
  const deletesAfterSecond = env.DB.statements.filter((sql) => sql.startsWith('DELETE FROM')).length;
  assert.equal(deletesAfterSecond, 3);
});
