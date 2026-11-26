-- 0005_create_couple_memories.up.sql
-- E2EE shared couple timeline memories (server stores ciphertext only)

CREATE TABLE couple_memories (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    couple_id      UUID NOT NULL REFERENCES couples(id) ON DELETE CASCADE,
    author_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title          VARCHAR(120) NOT NULL,
    encrypted_note TEXT NOT NULL,
    nonce          VARCHAR(64) NOT NULL,
    image_url      TEXT NULL,
    memory_date    DATE NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_couple_memories_date
    ON couple_memories (couple_id, memory_date DESC, created_at DESC);

CREATE INDEX idx_couple_memories_author
    ON couple_memories (author_id);
