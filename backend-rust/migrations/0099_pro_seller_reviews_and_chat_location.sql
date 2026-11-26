-- Migration: Pro Seller (Bán chuyên), Seller Reviews (1-5 sao), và mở rộng Chat Vị trí / Hỏi mua sản phẩm
-- Đảm bảo 100% tương thích ngược với các phiên bản APK cũ.

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS seller_tier VARCHAR(20) NOT NULL DEFAULT 'personal',
    ADD COLUMN IF NOT EXISTS shop_name VARCHAR(100) NULL,
    ADD COLUMN IF NOT EXISTS shop_description TEXT NULL,
    ADD COLUMN IF NOT EXISTS seller_rating_avg DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    ADD COLUMN IF NOT EXISTS seller_rating_count INTEGER NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS pro_seller_applications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    shop_name VARCHAR(100) NOT NULL,
    shop_category VARCHAR(60) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'pending',
    admin_note TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ NULL
);

CREATE INDEX IF NOT EXISTS idx_pro_seller_applications_user_created
    ON pro_seller_applications (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_pro_seller_applications_status_created
    ON pro_seller_applications (status, created_at DESC);

CREATE TABLE IF NOT EXISTS seller_reviews (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    seller_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reviewer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    item_id UUID NULL REFERENCES market_items(id) ON DELETE SET NULL,
    rating SMALLINT NOT NULL CHECK (rating >= 1 AND rating <= 5),
    comment TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_seller_reviews_not_self CHECK (seller_id <> reviewer_id),
    CONSTRAINT uq_seller_reviews_seller_reviewer_item UNIQUE (seller_id, reviewer_id, item_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_seller_reviews_general
    ON seller_reviews (seller_id, reviewer_id)
    WHERE item_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_seller_reviews_seller_created
    ON seller_reviews (seller_id, created_at DESC);

ALTER TABLE messages
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS location_address TEXT NULL,
    ADD COLUMN IF NOT EXISTS metadata_json JSONB NULL;

ALTER TABLE messages
    DROP CONSTRAINT IF EXISTS messages_msg_type_check;
