-- Phân tách bài đăng loại 'post' (Trang chủ: tối đa 1 video + 10 ảnh) và 'clip' (Tab Video độc lập)
ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS post_kind VARCHAR(16) NOT NULL DEFAULT 'post';

ALTER TABLE posts
    DROP CONSTRAINT IF EXISTS posts_post_kind_check;

ALTER TABLE posts
    ADD CONSTRAINT posts_post_kind_check CHECK (post_kind IN ('post', 'clip'));

CREATE INDEX IF NOT EXISTS idx_posts_post_kind_created_at
    ON posts (post_kind, created_at DESC, id DESC);
