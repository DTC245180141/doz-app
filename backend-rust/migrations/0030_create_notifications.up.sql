-- 0030_create_notifications.up.sql
-- Persistent user notifications strictly limited to post likes, post comments,
-- friend requests, and couple requests. Bookmarks/saves are NEVER recorded or notified.

CREATE TABLE IF NOT EXISTS notifications (
    id                UUID PRIMARY KEY,
    recipient_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_id          UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    notification_type VARCHAR(32) NOT NULL CHECK (
        notification_type IN ('POST_LIKE', 'POST_COMMENT', 'FRIEND_REQUEST', 'COUPLE_REQUEST')
    ),
    post_id           UUID NULL REFERENCES posts(id) ON DELETE CASCADE,
    comment_id        UUID NULL REFERENCES post_comments(id) ON DELETE CASCADE,
    reference_id      UUID NULL,
    preview_text      TEXT NOT NULL DEFAULT '',
    is_read           BOOLEAN NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_notifications_recipient_created
    ON notifications (recipient_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_recipient_unread
    ON notifications (recipient_id, is_read)
    WHERE is_read = FALSE;
