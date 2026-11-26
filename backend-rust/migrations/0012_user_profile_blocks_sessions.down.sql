-- 0012_user_profile_blocks_sessions.down.sql

DROP TABLE IF EXISTS user_sessions;
DROP TABLE IF EXISTS user_blocks;

ALTER TABLE users
    DROP COLUMN IF EXISTS mood_status,
    DROP COLUMN IF EXISTS bio;
