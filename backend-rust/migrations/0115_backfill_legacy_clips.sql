-- Cập nhật các bài đăng cũ chỉ có 1 video độc lập (không đính kèm ảnh) thành post_kind = 'clip'
-- để dữ liệu video cũ hiển thị ngay lập tức trên tab Video (Clips)
UPDATE posts
SET post_kind = 'clip'
WHERE NULLIF(TRIM(video_url), '') IS NOT NULL
  AND jsonb_array_length(COALESCE(image_urls, '[]'::jsonb)) = 0
  AND (post_kind IS NULL OR post_kind = 'post');
