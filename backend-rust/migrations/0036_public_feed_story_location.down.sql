-- 0036_public_feed_story_location.down.sql
DROP INDEX IF EXISTS idx_stories_public_active;
DROP INDEX IF EXISTS idx_posts_location;
DROP INDEX IF EXISTS idx_posts_visibility_created;

ALTER TABLE stories
    DROP COLUMN IF EXISTS province,
    DROP COLUMN IF EXISTS longitude,
    DROP COLUMN IF EXISTS latitude,
    DROP COLUMN IF EXISTS visibility;

ALTER TABLE posts
    DROP COLUMN IF EXISTS province,
    DROP COLUMN IF EXISTS longitude,
    DROP COLUMN IF EXISTS latitude;
