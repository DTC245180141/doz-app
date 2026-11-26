-- Migration: E2EE Cloud Backup (1GB quota), 30-day temporary delivery queue, and user lifecycle tracking
-- Backward compatible: uses ADD COLUMN IF NOT EXISTS and safe DEFAULT values for older APK versions.

-- 1. Extend users table
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS cloud_backup_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS cloud_storage_used_bytes BIGINT NOT NULL DEFAULT 0, -- Hard cap: 1_073_741_824 bytes (1GB)
    ADD COLUMN IF NOT EXISTS chat_key_salt VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS chat_key_verifier VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS active_device_id VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS account_status VARCHAR(20) NOT NULL DEFAULT 'active',
    ADD COLUMN IF NOT EXISTS inactivity_warned_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS locked_at TIMESTAMPTZ NULL;

-- 2. Extend messages table (separates 30-day temporary delivery queue from 1GB Cloud Backup)
ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS is_encrypted_backup BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS encrypted_payload TEXT NULL,
    ADD COLUMN IF NOT EXISTS payload_size_bytes BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS delivered_to_local BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '30 days');

-- 3. Indexes for expiration & lifecycle cronjobs
CREATE INDEX IF NOT EXISTS idx_messages_cleanup
    ON messages (expires_at, delivered_to_local, is_encrypted_backup);

CREATE INDEX IF NOT EXISTS idx_users_lifecycle
    ON users (account_status, is_verified_real_user, last_active_at, locked_at);
