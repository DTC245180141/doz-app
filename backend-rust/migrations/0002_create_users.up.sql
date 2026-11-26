-- 0002_create_users.up.sql
-- Users & E2EE X25519 Identity table

CREATE TABLE users (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    access_key_id     UUID NOT NULL REFERENCES access_keys(id) ON DELETE RESTRICT,
    username          VARCHAR(32) UNIQUE NOT NULL,
    display_name      VARCHAR(64) NOT NULL,
    password_hash     TEXT NOT NULL,
    public_key_x25519 TEXT NOT NULL,
    avatar_url        TEXT NULL,
    last_seen_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_users_access_key_id
    ON users (access_key_id);

CREATE INDEX idx_users_last_seen_at
    ON users (last_seen_at DESC);
