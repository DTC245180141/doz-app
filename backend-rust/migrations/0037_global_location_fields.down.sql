-- 0037_global_location_fields.down.sql
ALTER TABLE stories
    DROP COLUMN IF EXISTS country_code,
    DROP COLUMN IF EXISTS region_name;

ALTER TABLE posts
    DROP COLUMN IF EXISTS country_code,
    DROP COLUMN IF EXISTS region_name;

ALTER TABLE user_locations
    DROP COLUMN IF EXISTS country_code,
    DROP COLUMN IF EXISTS region_name;
