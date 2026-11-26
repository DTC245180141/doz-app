-- 0019_video_support.up.sql
-- Add VIDEO message type support and optional video fields on social feed posts

ALTER TABLE messages
    DROP CONSTRAINT IF EXISTS messages_msg_type_check;

ALTER TABLE messages
    ADD CONSTRAINT messages_msg_type_check
    CHECK (msg_type IN ('TEXT', 'IMAGE', 'VIDEO', 'SYSTEM'));

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS video_url TEXT NULL,
    ADD COLUMN IF NOT EXISTS video_thumbnail_url TEXT NULL;
