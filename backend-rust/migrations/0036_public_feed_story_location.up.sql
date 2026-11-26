-- 0036_public_feed_story_location.up.sql
-- Mở công khai mặc định & lưu tọa độ/khu vực cho Posts và Stories phục vụ chế độ Đề xuất & Khu vực

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS province VARCHAR(160) NULL;

ALTER TABLE stories
    ADD COLUMN IF NOT EXISTS visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC',
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS province VARCHAR(160) NULL;

CREATE INDEX IF NOT EXISTS idx_posts_visibility_created
    ON posts (visibility, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_posts_location
    ON posts (latitude, longitude)
    WHERE latitude IS NOT NULL AND longitude IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_stories_public_active
    ON stories (visibility, expires_at DESC, created_at DESC);
