-- 0117_post_attached_product_and_indexes.sql
-- Hỗ trợ gắn sản phẩm DoZ Marketplace vào bài đăng / Clips (tương thích ngược: nullable).

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS attached_product_id UUID NULL REFERENCES market_items(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_posts_attached_product_id
    ON posts (attached_product_id)
    WHERE attached_product_id IS NOT NULL;
