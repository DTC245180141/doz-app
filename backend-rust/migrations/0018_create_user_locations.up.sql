-- 0018_create_user_locations.up.sql
-- User GPS Location & Area Sharing State (synchronized with Redis GEO/Hash)

CREATE TABLE IF NOT EXISTS user_locations (
    user_id            UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    latitude           DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90.0 AND 90.0),
    longitude          DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180.0 AND 180.0),
    city_district      VARCHAR(160) NOT NULL DEFAULT '',
    is_sharing_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_user_locations_sharing_updated
    ON user_locations (is_sharing_enabled, updated_at DESC)
    WHERE is_sharing_enabled = TRUE;

CREATE INDEX IF NOT EXISTS idx_user_locations_city_district
    ON user_locations (city_district)
    WHERE is_sharing_enabled = TRUE;
