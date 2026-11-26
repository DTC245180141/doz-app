-- Migration: Message reactions (realtime sync) and chat file attachment metadata
-- Backward compatible: uses IF NOT EXISTS and nullable columns for older APK versions.

CREATE TABLE IF NOT EXISTS message_reactions (
    message_id UUID NOT NULL,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    emoji VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_message_reactions_message_id
    ON message_reactions (message_id);

CREATE INDEX IF NOT EXISTS idx_message_reactions_user_id
    ON message_reactions (user_id);

ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS file_url TEXT NULL,
    ADD COLUMN IF NOT EXISTS file_name VARCHAR(255) NULL,
    ADD COLUMN IF NOT EXISTS file_size BIGINT NULL,
    ADD COLUMN IF NOT EXISTS mime_type VARCHAR(128) NULL;

ALTER TABLE group_messages_or_posts
    ADD COLUMN IF NOT EXISTS file_url TEXT NULL,
    ADD COLUMN IF NOT EXISTS file_name VARCHAR(255) NULL,
    ADD COLUMN IF NOT EXISTS file_size BIGINT NULL,
    ADD COLUMN IF NOT EXISTS mime_type VARCHAR(128) NULL;
