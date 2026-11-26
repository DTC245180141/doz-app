-- 0022_user_private_profile.down.sql

DROP INDEX IF EXISTS idx_users_is_private;

ALTER TABLE users
    DROP COLUMN IF EXISTS is_private;
