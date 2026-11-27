-- 0111_device_session_tracking.sql
-- Track platform and last_active_at per device and active session without breaking older clients.

ALTER TABLE user_devices
    ADD COLUMN IF NOT EXISTS platform VARCHAR(32) NOT NULL DEFAULT 'android',
    ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

UPDATE user_devices
SET last_active_at = last_seen_at
WHERE last_active_at < last_seen_at;

UPDATE user_devices
SET platform = 'ios'
WHERE LOWER(device_id) LIKE 'ios-%'
  AND platform = 'android';

ALTER TABLE user_sessions
    ADD COLUMN IF NOT EXISTS platform VARCHAR(32) NOT NULL DEFAULT 'android',
    ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

UPDATE user_sessions
SET last_active_at = created_at
WHERE last_active_at < created_at;

UPDATE user_sessions
SET platform = 'ios'
WHERE LOWER(device_id) LIKE 'ios-%'
  AND platform = 'android';

CREATE INDEX IF NOT EXISTS idx_user_sessions_user_device_expires
    ON user_sessions (user_id, device_id, expires_at DESC);

CREATE INDEX IF NOT EXISTS idx_user_sessions_expires_at
    ON user_sessions (expires_at);
