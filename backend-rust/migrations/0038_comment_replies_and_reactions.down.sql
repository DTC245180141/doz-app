DROP TABLE IF EXISTS comment_reactions;
DROP INDEX IF EXISTS idx_post_comments_parent_id;
ALTER TABLE post_comments DROP COLUMN IF EXISTS parent_id;
