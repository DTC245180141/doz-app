-- 0022_user_private_profile.up.sql
-- Private Profile mode: hides user from public search while allowing direct Link / QR access

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_private BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_users_is_private
    ON users (is_private)
    WHERE is_private = FALSE;
