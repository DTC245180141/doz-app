-- Migration: Hierarchical User & Content Reports + Evidence Storage + Auto-Flagging
-- Backward compatible: default FALSE on users.is_flagged and new user_reports table.

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_flagged BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS user_reports (
    id UUID PRIMARY KEY,
    reporter_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reported_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_type VARCHAR(32) NOT NULL,
    severity_level VARCHAR(32) NOT NULL,
    reason TEXT NOT NULL,
    evidence_urls JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'pending',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_user_reports_reported_status
    ON user_reports (reported_user_id, status);

CREATE INDEX IF NOT EXISTS idx_user_reports_reporter_reported_status
    ON user_reports (reporter_id, reported_user_id, status);
