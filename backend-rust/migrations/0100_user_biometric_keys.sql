-- Biometric Passkey / AndroidKeyStore ECDSA P-256 public keys per (user, device)
CREATE TABLE IF NOT EXISTS user_biometric_keys (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id VARCHAR(128) NOT NULL,
    device_name VARCHAR(100) NOT NULL,
    public_key_spki TEXT NOT NULL,
    last_used_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_user_biometric_keys_user_id ON user_biometric_keys(user_id);
CREATE INDEX IF NOT EXISTS idx_user_biometric_keys_device_id ON user_biometric_keys(device_id);

-- Single-use short-lived challenges (60s TTL) to prevent replay attacks
CREATE TABLE IF NOT EXISTS auth_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    challenge_bytes TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_auth_challenges_expires_at ON auth_challenges(expires_at);
