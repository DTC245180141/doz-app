-- 0001_create_access_keys.up.sql
-- Developer Gate: Device-bound Access Keys table

CREATE TABLE access_keys (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key_hash        VARCHAR(64) UNIQUE NOT NULL,
    owner_note      TEXT NOT NULL DEFAULT '',
    bound_device_id VARCHAR(128) NULL,
    max_devices     INT NOT NULL DEFAULT 1 CHECK (max_devices >= 1),
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at      TIMESTAMPTZ NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_access_keys_active
    ON access_keys (is_active)
    WHERE is_active = TRUE;

CREATE INDEX idx_access_keys_bound_device
    ON access_keys (bound_device_id)
    WHERE bound_device_id IS NOT NULL;

-- Seed default development test key: SHA-256("SOULLINK-DEV-2026")
INSERT INTO access_keys (key_hash, owner_note, max_devices, is_active)
VALUES (
    '092f57e6eb170fc57b3f761835e1a67ad15f3d43ac77a751a8e8c0c96963204c',
    'Default Development Test Key (SOULLINK-DEV-2026)',
    1,
    TRUE
)
ON CONFLICT (key_hash) DO NOTHING;
