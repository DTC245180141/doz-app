-- Migration: System Security Notifications (Login new device, Session kicked, Security changes, Suspicious activity)

CREATE TABLE IF NOT EXISTS system_notifications (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category VARCHAR(48) NOT NULL,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_system_notifications_user_created
    ON system_notifications (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_system_notifications_user_unread
    ON system_notifications (user_id, is_read)
    WHERE is_read = FALSE;
