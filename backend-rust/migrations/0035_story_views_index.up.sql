-- Đảm bảo bảng story_views tồn tại và có index tối ưu cho truy vấn danh sách người đã xem theo thời gian
CREATE TABLE IF NOT EXISTS story_views (
    story_id UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    viewer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (story_id, viewer_id)
);

CREATE INDEX IF NOT EXISTS idx_story_views_story_viewed_at
    ON story_views (story_id, viewed_at DESC);
