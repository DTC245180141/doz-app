-- 0020_user_cccd_verification.down.sql

DROP INDEX IF EXISTS idx_users_verified_real_user;
DROP INDEX IF EXISTS uq_users_cccd_hash;

ALTER TABLE users
    DROP COLUMN IF EXISTS cccd_hash,
    DROP COLUMN IF EXISTS is_verified_real_user;
