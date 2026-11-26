-- 0033_admin_enhancements.up.sql
-- Bổ sung alias cho thiết bị, cờ khóa tài khoản người dùng (is_banned),
-- và bảng banned_ips để chặn IP Cloudflare từ trang quản trị /admin.

ALTER TABLE user_devices
    ADD COLUMN IF NOT EXISTS alias VARCHAR(128) NOT NULL DEFAULT '';

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_banned BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_users_is_banned
    ON users (is_banned)
    WHERE is_banned = TRUE;

CREATE TABLE IF NOT EXISTS banned_ips (
    ip_address VARCHAR(64) PRIMARY KEY,
    reason     TEXT NOT NULL DEFAULT '',
    banned_by  VARCHAR(64) NOT NULL DEFAULT 'admin',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
