-- 0034_conversation_participants_clear_history.up.sql
-- Tracks per-user cleared_at timestamps for 1-sided ("scope=self") chat history deletion.

CREATE TABLE IF NOT EXISTS conversation_participants (
    conversation_id    VARCHAR(128) NOT NULL,
    conversation_type  VARCHAR(16) NOT NULL CHECK (conversation_type IN ('DIRECT', 'GROUP')),
    target_id          UUID NOT NULL,
    user_id            UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    cleared_at         TIMESTAMPTZ NULL,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (conversation_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_conversation_participants_user
    ON conversation_participants (user_id, conversation_type, target_id);
