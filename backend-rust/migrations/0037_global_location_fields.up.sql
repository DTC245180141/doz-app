-- 0037_global_location_fields.up.sql
-- Hỗ trợ tọa độ toàn cầu & tên khu vực/quốc gia động (region_name, country_code)

ALTER TABLE user_locations
    ADD COLUMN IF NOT EXISTS region_name VARCHAR(160) NULL,
    ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NULL;

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS region_name VARCHAR(160) NULL,
    ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NULL;

ALTER TABLE stories
    ADD COLUMN IF NOT EXISTS region_name VARCHAR(160) NULL,
    ADD COLUMN IF NOT EXISTS country_code VARCHAR(8) NULL;
