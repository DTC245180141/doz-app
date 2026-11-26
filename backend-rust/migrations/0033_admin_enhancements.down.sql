-- 0033_admin_enhancements.down.sql
DROP TABLE IF EXISTS banned_ips;
DROP INDEX IF EXISTS idx_users_is_banned;
ALTER TABLE users DROP COLUMN IF EXISTS is_banned;
ALTER TABLE user_devices DROP COLUMN IF EXISTS alias;
