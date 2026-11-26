-- 0017_profile_customization.up.sql
-- Add profile customization fields to users table

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS cover_url TEXT NULL,
    ADD COLUMN IF NOT EXISTS nickname_for_partner VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS birthday DATE NULL,
    ADD COLUMN IF NOT EXISTS gender VARCHAR(16) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS profile_theme VARCHAR(32) NOT NULL DEFAULT 'indigo';
