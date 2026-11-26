-- 0029_message_archive_and_recall.down.sql

DROP INDEX IF EXISTS idx_conversation_archives_user;
DROP TABLE IF EXISTS conversation_archives;

ALTER TABLE group_messages_or_posts
    DROP COLUMN IF EXISTS recalled_at,
    DROP COLUMN IF EXISTS is_recalled;

ALTER TABLE messages
    DROP COLUMN IF EXISTS recalled_at,
    DROP COLUMN IF EXISTS is_recalled;
