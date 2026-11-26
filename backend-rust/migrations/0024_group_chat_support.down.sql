-- 0024_group_chat_support.down.sql

ALTER TABLE group_messages_or_posts
    DROP COLUMN IF EXISTS reply_preview,
    DROP COLUMN IF EXISTS reply_to_id;

ALTER TABLE groups
    DROP CONSTRAINT IF EXISTS groups_group_type_check;

ALTER TABLE groups
    ADD CONSTRAINT groups_group_type_check
    CHECK (group_type IN ('COMMUNITY', 'PRIVATE'));
