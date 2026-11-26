-- Bổ sung cột media_type ('text' | 'image' | 'video') cho bảng posts
-- giúp phân nhánh rõ ràng giữa Ảnh và Video khi render bảng tin Trang chủ.
ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS media_type VARCHAR(16) NOT NULL DEFAULT 'text';

UPDATE posts
SET media_type = CASE
    WHEN video_url IS NOT NULL AND TRIM(video_url) <> '' THEN 'video'
    WHEN jsonb_array_length(image_urls) > 0 THEN 'image'
    ELSE 'text'
END;
