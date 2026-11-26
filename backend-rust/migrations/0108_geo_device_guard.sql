-- Migration: Geo + New Device Guard (anti-hijack & anti-account-trading)
-- Backward compatible: nullable columns and new table with IF NOT EXISTS.

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS last_login_country VARCHAR(10) NULL,
    ADD COLUMN IF NOT EXISTS temp_locked_until TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS sensitive_change_locked_until TIMESTAMPTZ NULL;

CREATE TABLE IF NOT EXISTS user_login_devices (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_fingerprint VARCHAR(128) NOT NULL,
    country_code VARCHAR(10) NOT NULL DEFAULT 'UNKNOWN',
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, device_fingerprint)
);

CREATE INDEX IF NOT EXISTS idx_user_login_devices_fingerprint
    ON user_login_devices (device_fingerprint);
