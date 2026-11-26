-- 0009_device_telemetry_and_demo_keys.up.sql
-- Device hardware telemetry tracking & 15 device-bound Demo Access Keys (DEMO-SOULLINK-01..15)

CREATE TABLE IF NOT EXISTS device_telemetries (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id            VARCHAR(128) UNIQUE NOT NULL,
    access_key_id        UUID NULL REFERENCES access_keys(id) ON DELETE SET NULL,
    device_model         VARCHAR(128) NOT NULL,
    manufacturer         VARCHAR(128) NOT NULL,
    android_sdk          INT NOT NULL DEFAULT 0,
    total_ram_mb         BIGINT NOT NULL CHECK (total_ram_mb >= 0),
    available_ram_mb     BIGINT NOT NULL CHECK (available_ram_mb >= 0),
    cpu_cores            INT NOT NULL CHECK (cpu_cores >= 1),
    cpu_arch             VARCHAR(32) NOT NULL,
    performance_tier     VARCHAR(16) NOT NULL
                         CHECK (performance_tier IN ('LOW_END', 'MID_RANGE', 'HIGH_END')),
    app_version          VARCHAR(32) NOT NULL DEFAULT '0.1.0',
    last_diagnostic_note TEXT NULL,
    last_ping_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_device_telemetries_tier
    ON device_telemetries (performance_tier);

CREATE INDEX IF NOT EXISTS idx_device_telemetries_last_ping
    ON device_telemetries (last_ping_at DESC);

CREATE INDEX IF NOT EXISTS idx_device_telemetries_access_key
    ON device_telemetries (access_key_id)
    WHERE access_key_id IS NOT NULL;

-- Seed 15 single-device Demo Access Keys (max_devices = 1): DEMO-SOULLINK-01 .. DEMO-SOULLINK-15
INSERT INTO access_keys (key_hash, owner_note, max_devices, is_active)
VALUES
    ('fb7850f7972aa5979424b371b634c885e05ae450ee6dec1c062384af973c17b7', 'Demo Tester Key #01 (DEMO-SOULLINK-01)', 1, TRUE),
    ('d692e51f5b4060f0fd93acc6d679fcf36c4a0ec36b07de65550e2e530a9b9221', 'Demo Tester Key #02 (DEMO-SOULLINK-02)', 1, TRUE),
    ('a529827e6d0166446ac078b5b79d07a1d257477ab09d383be4b5b796fad64e53', 'Demo Tester Key #03 (DEMO-SOULLINK-03)', 1, TRUE),
    ('c54d7837235cadd47181525d077f2d7453154a4888b02dd2b6b05bf4e0aea9ef', 'Demo Tester Key #04 (DEMO-SOULLINK-04)', 1, TRUE),
    ('959a966cde1748dd5f1cfe562d3140a0f42c6d14eeade87f74811e6b816fd07e', 'Demo Tester Key #05 (DEMO-SOULLINK-05)', 1, TRUE),
    ('475954fe5544e19dd2411872a03118bee20f388f1d9e8c1ceea7aae00e4e4a11', 'Demo Tester Key #06 (DEMO-SOULLINK-06)', 1, TRUE),
    ('8001ee7e7c497a8c4c5ad6c121b492550df95747a7fb96c0470dd4017a0740b7', 'Demo Tester Key #07 (DEMO-SOULLINK-07)', 1, TRUE),
    ('fe8a9e77dc78bb23554f59eb0dc7b95a01ff6e870c45937a97c188761c31377f', 'Demo Tester Key #08 (DEMO-SOULLINK-08)', 1, TRUE),
    ('6a85bc76b4c586eb535927c7ddfa74baf77ff78f8ff64728223b05136905561e', 'Demo Tester Key #09 (DEMO-SOULLINK-09)', 1, TRUE),
    ('c100d40454fcaf39ba372b8e13dc9f330474a1c3c1ad024f09baabad28b72980', 'Demo Tester Key #10 (DEMO-SOULLINK-10)', 1, TRUE),
    ('cfb962886820543ad6353969617cacbc3d90044ec97e791bb305184680171e55', 'Demo Tester Key #11 (DEMO-SOULLINK-11)', 1, TRUE),
    ('7e29f126f2383739fcfa621696770aaec791fb39386ec4014d4781b68501ceb4', 'Demo Tester Key #12 (DEMO-SOULLINK-12)', 1, TRUE),
    ('1c51157b9a134585693e9ad4381d1bbc999066505ed48150e0706b79986eef1a', 'Demo Tester Key #13 (DEMO-SOULLINK-13)', 1, TRUE),
    ('2cb77eb327394544ee128a843225c6393658620d6e8a95ac094bc3feccf1d3c0', 'Demo Tester Key #14 (DEMO-SOULLINK-14)', 1, TRUE),
    ('a2b7142e1d856018e2a897a67a0363e579b6dede3b191aaacefab88cada76387', 'Demo Tester Key #15 (DEMO-SOULLINK-15)', 1, TRUE)
ON CONFLICT (key_hash) DO NOTHING;
