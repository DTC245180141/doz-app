-- 0112_message_delivery_and_cccd_name.sql
-- Track per-party local delivery before deleting non-backup messages, and store privacy-preserving
-- SHA-256 hash of normalized CCCD full name for revoke verification.

ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS sender_delivered_local BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS receiver_delivered_local BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS cccd_full_name_hash VARCHAR(64) NULL;
