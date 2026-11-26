-- Cơ chế Tự động lưu trữ Story (Auto-Archive sau 24 giờ):
-- - Story KHÔNG BAO GIỜ bị xóa vĩnh viễn khỏi PostgreSQL hay ổ cứng khi quá 24 giờ.
-- - Cột `expires_at` lưu mốc hết hạn hiển thị công khai trên bảng tin (mặc định +24 giờ).
--   API bảng tin công khai (`GET /api/stories`) chỉ lọc `expires_at > NOW()`.
-- - Cột `is_archived` mặc định `TRUE` giúp mọi Story sau khi hết 24h vẫn được giữ nguyên vẹn
--   trong Kho lưu trữ cá nhân (`GET /api/stories/archive`) cho tới khi chủ sở hữu chủ động xóa (`DELETE /api/stories/:id`).

CREATE TABLE IF NOT EXISTS stories (
    id UUID PRIMARY KEY,
    author_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_type VARCHAR(16) NOT NULL CHECK (media_type IN ('PHOTO', 'VIDEO')),
    media_url TEXT NOT NULL,
    thumbnail_url TEXT NULL,
    caption TEXT NOT NULL DEFAULT '',
    caption_color_argb BIGINT NOT NULL DEFAULT -1,
    music_track_id VARCHAR(64) NULL,
    is_archived BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '24 hours'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Bảng ghi nhận trạng thái đã xem Story theo từng người dùng
CREATE TABLE IF NOT EXISTS story_views (
    story_id UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    viewer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (story_id, viewer_id)
);

-- Index tối ưu truy vấn bảng tin công khai (< 24h)
CREATE INDEX IF NOT EXISTS idx_stories_active_expires
    ON stories (expires_at DESC, created_at ASC);

-- Index tối ưu truy vấn Kho lưu trữ Story của chủ sở hữu (sắp xếp mới nhất -> cũ nhất)
CREATE INDEX IF NOT EXISTS idx_stories_author_archive
    ON stories (author_id, is_archived, created_at DESC);

-- Index kiểm tra tham chiếu tệp media khi người dùng xóa vĩnh viễn một Story
CREATE INDEX IF NOT EXISTS idx_stories_media_url
    ON stories (media_url);
