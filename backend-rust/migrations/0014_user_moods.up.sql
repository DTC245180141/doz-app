-- 0014_user_moods.up.sql
-- Add explicit mood_emoji, mood_text, and mood_updated_at to users table

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS mood_emoji VARCHAR(16) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS mood_text VARCHAR(128) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS mood_updated_at TIMESTAMPTZ NULL;
