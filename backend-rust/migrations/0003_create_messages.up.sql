-- 0003_create_messages.up.sql
-- Blind-relay E2EE messages table (server NEVER stores plaintext)

CREATE TABLE messages (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sender_id   UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    msg_type    VARCHAR(16) NOT NULL DEFAULT 'TEXT'
                CHECK (msg_type IN ('TEXT', 'IMAGE', 'SYSTEM')),
    ciphertext  TEXT NOT NULL,
    nonce       VARCHAR(64) NOT NULL,
    is_read     BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_messages_distinct_peers CHECK (sender_id <> receiver_id)
);

CREATE INDEX idx_messages_conversation
    ON messages (sender_id, receiver_id, created_at DESC);

CREATE INDEX idx_messages_conversation_reverse
    ON messages (receiver_id, sender_id, created_at DESC);

CREATE INDEX idx_messages_unread_receiver
    ON messages (receiver_id, created_at DESC)
    WHERE is_read = FALSE;
