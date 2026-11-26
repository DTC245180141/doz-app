-- 0014_user_moods.down.sql
-- Revert mood_emoji, mood_text, and mood_updated_at columns from users table

ALTER TABLE users
    DROP COLUMN IF EXISTS mood_emoji,
    DROP COLUMN IF EXISTS mood_text,
    DROP COLUMN IF EXISTS mood_updated_at;
