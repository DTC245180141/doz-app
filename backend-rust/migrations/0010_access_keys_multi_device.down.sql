-- 0010_access_keys_multi_device.down.sql

DROP INDEX IF EXISTS idx_access_keys_bound_device_ids;
ALTER TABLE access_keys DROP COLUMN IF EXISTS bound_device_ids;
