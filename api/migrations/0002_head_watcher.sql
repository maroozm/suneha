-- Track source Content-Length & HEAD check timestamps, plus workflow_dispatch cooldown guard

ALTER TABLE sources ADD COLUMN last_content_length INTEGER;
ALTER TABLE sources ADD COLUMN last_head_checked_at TEXT;

CREATE TABLE IF NOT EXISTS watcher_state (
    key TEXT PRIMARY KEY,
    last_dispatched_at TEXT,
    last_dispatch_reason TEXT,
    last_dispatch_status INTEGER,
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);

INSERT OR IGNORE INTO watcher_state (key) VALUES ('scrape_workflow_dispatch');
