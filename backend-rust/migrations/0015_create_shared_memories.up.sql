-- 0015_create_shared_memories.up.sql
-- Create shared_memories table for E2EE couple album & journal

CREATE TABLE IF NOT EXISTS shared_memories (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    couple_id         UUID NOT NULL REFERENCES couples(id) ON DELETE CASCADE,
    author_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title             VARCHAR(128) NOT NULL DEFAULT '',
    encrypted_content TEXT NOT NULL,
    nonce             VARCHAR(64) NOT NULL DEFAULT '',
    image_url         TEXT NULL,
    memory_date       DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_shared_memories_couple_date
    ON shared_memories (couple_id, memory_date DESC, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_shared_memories_author
    ON shared_memories (author_id);

-- Backfill existing data from couple_memories if any exists
INSERT INTO shared_memories (id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date, created_at)
SELECT id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date, created_at
FROM couple_memories
ON CONFLICT (id) DO NOTHING;
