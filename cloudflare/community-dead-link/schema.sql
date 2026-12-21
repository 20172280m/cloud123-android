CREATE TABLE IF NOT EXISTS reports (
  tid TEXT NOT NULL CHECK(length(tid) BETWEEN 1 AND 20),
  link_hash TEXT NOT NULL CHECK(length(link_hash) = 64),
  ip_hash TEXT NOT NULL CHECK(length(ip_hash) = 64),
  day TEXT NOT NULL CHECK(length(day) = 10),
  error_type TEXT NOT NULL CHECK(error_type IN ('expired', 'deleted', 'not_found')),
  app_version TEXT NOT NULL CHECK(length(app_version) BETWEEN 1 AND 32),
  created_at INTEGER NOT NULL,
  PRIMARY KEY (tid, link_hash, ip_hash, day)
);

CREATE INDEX IF NOT EXISTS reports_created_at_idx ON reports (created_at);
CREATE INDEX IF NOT EXISTS reports_tid_created_at_idx ON reports (tid, created_at DESC);

CREATE TABLE IF NOT EXISTS rate_limits (
  ip_hash TEXT NOT NULL CHECK(length(ip_hash) = 64),
  scope TEXT NOT NULL CHECK(scope IN ('status', 'mutation')),
  minute_bucket INTEGER NOT NULL,
  requests INTEGER NOT NULL CHECK(requests > 0),
  PRIMARY KEY (ip_hash, scope, minute_bucket)
);

CREATE INDEX IF NOT EXISTS idx_rate_limits_bucket ON rate_limits(minute_bucket);

CREATE TABLE IF NOT EXISTS alive_confirmations (
  tid TEXT NOT NULL CHECK(length(tid) BETWEEN 1 AND 20),
  link_hash TEXT NOT NULL CHECK(length(link_hash) = 16),
  ip_hash TEXT NOT NULL CHECK(length(ip_hash) = 64),
  created_at INTEGER NOT NULL,
  PRIMARY KEY (tid, link_hash, ip_hash)
);

CREATE INDEX IF NOT EXISTS alive_confirmations_created_at_idx ON alive_confirmations (created_at);
