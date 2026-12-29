-- Suneha D1 initial schema (multi-portal ready)

CREATE TABLE IF NOT EXISTS sources (
    id TEXT PRIMARY KEY,
    site_key TEXT NOT NULL,
    display_name TEXT NOT NULL,
    source_url TEXT NOT NULL,
    last_modified_header TEXT,
    last_etag TEXT,
    last_checked_at TEXT,
    last_changed_at TEXT,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    enabled INTEGER NOT NULL DEFAULT 1,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);

CREATE TABLE IF NOT EXISTS notices (
    id TEXT PRIMARY KEY,
    site_key TEXT NOT NULL,
    source_id TEXT NOT NULL,
    official_url TEXT NOT NULL UNIQUE,
    raw_title TEXT NOT NULL,
    category TEXT NOT NULL DEFAULT 'general',
    advt_number TEXT,
    issued_date TEXT,
    apply_start_date TEXT,
    apply_end_date TEXT,
    total_posts INTEGER,
    fee_summary TEXT,
    departments_json TEXT NOT NULL DEFAULT '[]',
    qualifications_json TEXT NOT NULL DEFAULT '[]',
    cadres_json TEXT NOT NULL DEFAULT '[]',
    notification_title TEXT NOT NULL,
    one_line_summary TEXT NOT NULL,
    detailed_summary TEXT,
    highlights_json TEXT NOT NULL DEFAULT '[]',
    ai_summarized INTEGER NOT NULL DEFAULT 0,
    ai_model TEXT,
    pdf_r2_key TEXT,
    pdf_sha256 TEXT,
    pdf_last_modified TEXT,
    pdf_size_bytes INTEGER,
    pdf_page_count INTEGER,
    pdf_is_scanned INTEGER NOT NULL DEFAULT 0,
    notified_at TEXT,
    discovered_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    FOREIGN KEY (source_id) REFERENCES sources(id)
);

CREATE TABLE IF NOT EXISTS sync_runs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    source_id TEXT NOT NULL,
    started_at TEXT NOT NULL,
    finished_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    status TEXT NOT NULL,
    items_found INTEGER NOT NULL DEFAULT 0,
    items_new INTEGER NOT NULL DEFAULT 0,
    items_updated INTEGER NOT NULL DEFAULT 0,
    error_message TEXT,
    FOREIGN KEY (source_id) REFERENCES sources(id)
);

CREATE INDEX IF NOT EXISTS idx_notices_site_discovered
    ON notices (site_key, discovered_at DESC);

CREATE INDEX IF NOT EXISTS idx_notices_category_discovered
    ON notices (category, discovered_at DESC);

CREATE INDEX IF NOT EXISTS idx_notices_issued_date
    ON notices (issued_date DESC, discovered_at DESC);

CREATE INDEX IF NOT EXISTS idx_notices_apply_end_date
    ON notices (apply_end_date);

CREATE INDEX IF NOT EXISTS idx_sync_runs_source_started
    ON sync_runs (source_id, started_at DESC);

-- Seed initial JKSSB sources
INSERT OR IGNORE INTO sources (id, site_key, display_name, source_url, enabled)
VALUES
    ('jkssb_whatsnew', 'jkssb', 'JKSSB — What''s New (Master Feed)', 'https://jkssb.nic.in/Whatsnew.html', 1),
    ('jkssb_advertisements', 'jkssb', 'JKSSB — Advertisements', 'https://jkssb.nic.in/Advertisement.html', 1);
