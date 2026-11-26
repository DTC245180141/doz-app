-- 0012_user_profile_blocks_sessions.up.sql
-- Add bio, mood status, and soft/hard delete flags to users, plus user_blocks and user_sessions

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS bio TEXT NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS mood_status VARCHAR(64) NOT NULL DEFAULT '';

-- User block list table
CREATE TABLE IF NOT EXISTS user_blocks (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    blocker_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_user_blocks_distinct CHECK (blocker_id <> blocked_id),
    CONSTRAINT uq_user_blocks UNIQUE (blocker_id, blocked_id)
);

CREATE INDEX IF NOT EXISTS idx_user_blocks_blocker
    ON user_blocks (blocker_id);

CREATE INDEX IF NOT EXISTS idx_user_blocks_blocked
    ON user_blocks (blocked_id);

-- User active login sessions table (synchronized with JWT token issuance/revocation)
CREATE TABLE IF NOT EXISTS user_sessions (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    jti           UUID NOT NULL UNIQUE,
    device_id     VARCHAR(128) NOT NULL,
    device_model  VARCHAR(128) NOT NULL DEFAULT 'Unknown Device',
    ip_address    VARCHAR(64) NOT NULL DEFAULT '',
    is_current    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_user_sessions_user_id
    ON user_sessions (user_id, expires_at DESC);
