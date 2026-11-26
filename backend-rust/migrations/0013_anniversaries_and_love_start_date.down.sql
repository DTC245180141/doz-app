-- 0013_anniversaries_and_love_start_date.down.sql
DROP TABLE IF EXISTS anniversaries;
ALTER TABLE couples DROP COLUMN IF EXISTS love_start_date;
