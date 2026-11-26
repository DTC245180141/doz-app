-- 0019_video_support.down.sql

ALTER TABLE posts
    DROP COLUMN IF EXISTS video_thumbnail_url,
    DROP COLUMN IF EXISTS video_url;

ALTER TABLE messages
    DROP CONSTRAINT IF EXISTS messages_msg_type_check;

ALTER TABLE messages
    ADD CONSTRAINT messages_msg_type_check
    CHECK (msg_type IN ('TEXT', 'IMAGE', 'SYSTEM'));
