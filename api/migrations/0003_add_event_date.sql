-- Add nullable structured event_date (exam / DV / key event start date in YYYY-MM-DD)
ALTER TABLE notices ADD COLUMN event_date TEXT;

CREATE INDEX IF NOT EXISTS idx_notices_event_date
    ON notices (event_date);
