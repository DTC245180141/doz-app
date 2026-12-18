-- Migration: Zero-Knowledge Encrypted E2EE Private Key Backup (PIN 6 digits, Argon2id + ChaCha20-Poly1305)
-- Server NEVER receives or stores plaintext PIN or plaintext private key.

CREATE TABLE IF NOT EXISTS user_key_backups (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    ciphertext TEXT NOT NULL,
    nonce VARCHAR(64) NOT NULL,
    salt VARCHAR(64) NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
