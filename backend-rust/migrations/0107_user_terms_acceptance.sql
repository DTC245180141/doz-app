-- Migration: Track E2EE Terms of Service & Disclaimer acceptance per user
-- Backward compatible: nullable columns for older app versions.

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS accepted_terms_version VARCHAR(20) NULL,
    ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ NULL;
