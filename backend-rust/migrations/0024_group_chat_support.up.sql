-- 0024_group_chat_support.up.sql
-- Support Messenger-style CHAT groups and reply metadata on group chat messages

ALTER TABLE groups
    DROP CONSTRAINT IF EXISTS groups_group_type_check;

ALTER TABLE groups
    ADD CONSTRAINT groups_group_type_check
    CHECK (group_type IN ('COMMUNITY', 'PRIVATE', 'CHAT'));

ALTER TABLE group_messages_or_posts
    ADD COLUMN IF NOT EXISTS reply_to_id UUID NULL,
    ADD COLUMN IF NOT EXISTS reply_preview TEXT NULL;
