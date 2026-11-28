-- 0113_moderation_notifications_and_account_lock_separation.sql
-- 1. Post moderation flags (hidden/flagged posts excluded from feeds)
ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS is_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS moderation_reason TEXT NULL,
    ADD COLUMN IF NOT EXISTS moderated_at TIMESTAMPTZ NULL;

CREATE INDEX IF NOT EXISTS idx_posts_feed_active_created
    ON posts (is_hidden, created_at DESC, id DESC);

-- 2. Account lock reason & appeal support for LOCKED_VIOLATION vs LOCKED_INACTIVE
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS lock_reason TEXT NULL;

CREATE TABLE IF NOT EXISTS account_appeals (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reason      TEXT NOT NULL,
    status      VARCHAR(24) NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    admin_note  TEXT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ NULL
);

CREATE INDEX IF NOT EXISTS idx_account_appeals_user_status
    ON account_appeals (user_id, status, created_at DESC);

-- 3. Expand notifications allowlist to include admin post/account moderation notices
ALTER TABLE notifications
    DROP CONSTRAINT IF EXISTS notifications_notification_type_check;

ALTER TABLE notifications
    ADD CONSTRAINT notifications_notification_type_check CHECK (
        notification_type IN (
            'POST_LIKE',
            'POST_COMMENT',
            'FRIEND_REQUEST',
            'COUPLE_REQUEST',
            'MENTION',
            'POST_MODERATION',
            'ACCOUNT_MODERATION'
        )
    );
