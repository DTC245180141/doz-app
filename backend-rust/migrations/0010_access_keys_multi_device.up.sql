-- 0010_access_keys_multi_device.up.sql
-- Support multi-device access keys via bound_device_ids JSONB array aligned with max_devices

ALTER TABLE access_keys
    ADD COLUMN IF NOT EXISTS bound_device_ids JSONB NOT NULL DEFAULT '[]'::jsonb
    CHECK (jsonb_typeof(bound_device_ids) = 'array');

-- Backfill any pre-existing single bound_device_id into bound_device_ids
UPDATE access_keys
SET bound_device_ids = jsonb_build_array(bound_device_id)
WHERE bound_device_id IS NOT NULL
  AND NOT (bound_device_ids @> to_jsonb(bound_device_id));

CREATE INDEX IF NOT EXISTS idx_access_keys_bound_device_ids
    ON access_keys USING GIN (bound_device_ids);
