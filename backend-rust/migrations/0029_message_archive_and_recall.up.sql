-- 0029_message_archive_and_recall.up.sql
-- Support:
-- 1) Message recall (unsend) for 1-1 E2EE messages and group chat messages
-- 2) Dedicated Message/Conversation Archive (strictly for messages/conversations, never stories/posts)

ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS is_recalled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS recalled_at TIMESTAMPTZ NULL;

ALTER TABLE group_messages_or_posts
    ADD COLUMN IF NOT EXISTS is_recalled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS recalled_at TIMESTAMPTZ NULL;

CREATE TABLE IF NOT EXISTS conversation_archives (
    user_id            UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    conversation_type  VARCHAR(16) NOT NULL CHECK (conversation_type IN ('DIRECT', 'GROUP')),
    target_id          UUID NOT NULL,
    is_archived        BOOLEAN NOT NULL DEFAULT TRUE,
    archived_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, conversation_type, target_id)
);

CREATE INDEX IF NOT EXISTS idx_conversation_archives_user
    ON conversation_archives (user_id, is_archived, archived_at DESC);
