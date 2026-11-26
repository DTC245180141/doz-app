-- 0020_user_cccd_verification.up.sql
-- Optional CCCD identity verification ("Người dùng thực" badge) with SHA-256 anti-duplicate hash

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_verified_real_user BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS cccd_hash VARCHAR(64) NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_cccd_hash
    ON users (cccd_hash)
    WHERE cccd_hash IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_users_verified_real_user
    ON users (is_verified_real_user)
    WHERE is_verified_real_user = TRUE;
