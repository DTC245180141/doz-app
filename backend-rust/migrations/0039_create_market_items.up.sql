-- Migration 0039: Tính năng Cửa hàng / Chợ cộng đồng định danh CCCD

CREATE TABLE IF NOT EXISTS market_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    seller_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    price BIGINT NOT NULL DEFAULT 0,
    category VARCHAR(50) NOT NULL DEFAULT 'general',
    condition_status VARCHAR(30) NOT NULL DEFAULT 'used',
    location_text VARCHAR(150),
    media_urls JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_market_items_status_created
    ON market_items (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_market_items_seller_created
    ON market_items (seller_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_market_items_category_status
    ON market_items (category, status, created_at DESC);
