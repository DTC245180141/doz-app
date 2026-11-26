-- 0017_profile_customization.down.sql
ALTER TABLE users
    DROP COLUMN IF EXISTS cover_url,
    DROP COLUMN IF EXISTS nickname_for_partner,
    DROP COLUMN IF EXISTS birthday,
    DROP COLUMN IF EXISTS gender,
    DROP COLUMN IF EXISTS profile_theme;
