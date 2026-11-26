-- Migration: Tiered Punishment System (3-6 Month CCCD Blacklist & Permanent Device Ban)
-- Backward compatible: new tables only.

CREATE TABLE IF NOT EXISTS cccd_blacklist (
    cccd_identity_hash VARCHAR(64) PRIMARY KEY,
    reason TEXT NOT NULL,
    ban_duration_months INT NOT NULL CHECK (ban_duration_months IN (3, 6)),
    banned_until TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS banned_devices (
    id UUID PRIMARY KEY,
    device_fingerprint VARCHAR(128) NOT NULL UNIQUE,
    associated_user_id UUID NULL REFERENCES users(id) ON DELETE SET NULL,
    reason TEXT NOT NULL,
    banned_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_banned_devices_fingerprint
    ON banned_devices (device_fingerprint);
