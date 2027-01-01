-- Track official portal liveness verification and confirmed removals (2-strike audit)

ALTER TABLE notices ADD COLUMN removed_at TEXT;
ALTER TABLE notices ADD COLUMN missing_checks INTEGER NOT NULL DEFAULT 0;
ALTER TABLE notices ADD COLUMN last_verified_at TEXT;

CREATE INDEX IF NOT EXISTS idx_notices_removed_at
    ON notices (removed_at);
