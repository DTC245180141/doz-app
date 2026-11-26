use base64::{engine::general_purpose::STANDARD as BASE64_STANDARD, Engine};
use chacha20poly1305::{
    aead::{Aead, KeyInit},
    ChaCha20Poly1305, Nonce,
};
use hkdf::Hkdf;
use rand::{rngs::OsRng, RngCore};
use sha2::Sha256;
use thiserror::Error;

use crate::crypto_identity::CryptoIdentity;

const X25519_KEY_LEN: usize = 32;
const CHACHA_KEY_LEN: usize = 32;
const CHACHA_NONCE_LEN: usize = 12;

const HKDF_SALT: &[u8] = b"soul-link-e2ee-v1-salt";
const HKDF_INFO: &[u8] = b"soul-link-chacha20poly1305-message-key";

#[derive(Debug, Error)]
pub enum E2eeError {
    #[error("invalid base64 encoding: {0}")]
    InvalidBase64(String),

    #[error("invalid key length: expected {expected} bytes, got {actual}")]
    InvalidLength { expected: usize, actual: usize },

    #[error("HKDF key derivation failed")]
    KeyDerivation,

    #[error("AEAD encryption failed")]
    EncryptionFailed,

    #[error("AEAD decryption or authentication failed")]
    DecryptionFailed,

    #[error("decrypted payload is not valid UTF-8")]
    InvalidUtf8,
}

#[derive(Debug, Clone)]
pub struct EncryptedPayload {
    pub ciphertext_b64: String,
    pub nonce_b64: String,
}

/// Derives a symmetric 32-byte ChaCha20Poly1305 key from the local X25519
/// StaticSecret and the peer's Base64-encoded X25519 public key via HKDF-SHA256.
pub fn derive_shared_key(
    identity: &CryptoIdentity,
    peer_public_key_b64: &str,
) -> Result<[u8; CHACHA_KEY_LEN], E2eeError> {
    let peer_bytes = BASE64_STANDARD
        .decode(peer_public_key_b64.trim())
        .map_err(|err| E2eeError::InvalidBase64(err.to_string()))?;

    let peer_len = peer_bytes.len();
    let peer_array: [u8; X25519_KEY_LEN] = peer_bytes.try_into().map_err(|_| {
        E2eeError::InvalidLength {
            expected: X25519_KEY_LEN,
            actual: peer_len,
        }
    })?;

    let raw_shared_secret = identity.diffie_hellman_shared(peer_array);
    let hkdf = Hkdf::<Sha256>::new(Some(HKDF_SALT), &raw_shared_secret);

    let mut derived_key = [0_u8; CHACHA_KEY_LEN];
    hkdf.expand(HKDF_INFO, &mut derived_key)
        .map_err(|_| E2eeError::KeyDerivation)?;

    Ok(derived_key)
}

/// Encrypts arbitrary bytes using ChaCha20Poly1305 with a fresh random 12-byte nonce.
pub fn encrypt_bytes(
    shared_key: &[u8; CHACHA_KEY_LEN],
    plaintext: &[u8],
) -> Result<EncryptedPayload, E2eeError> {
    let cipher = ChaCha20Poly1305::new(shared_key.into());

    let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
    OsRng.fill_bytes(&mut nonce_bytes);
    let nonce = Nonce::from_slice(&nonce_bytes);

    let ciphertext = cipher
        .encrypt(nonce, plaintext)
        .map_err(|_| E2eeError::EncryptionFailed)?;

    Ok(EncryptedPayload {
        ciphertext_b64: BASE64_STANDARD.encode(ciphertext),
        nonce_b64: BASE64_STANDARD.encode(nonce_bytes),
    })
}

/// Decrypts a Base64-encoded ChaCha20Poly1305 ciphertext and 12-byte nonce.
pub fn decrypt_bytes(
    shared_key: &[u8; CHACHA_KEY_LEN],
    ciphertext_b64: &str,
    nonce_b64: &str,
) -> Result<Vec<u8>, E2eeError> {
    let ciphertext = BASE64_STANDARD
        .decode(ciphertext_b64.trim())
        .map_err(|err| E2eeError::InvalidBase64(err.to_string()))?;

    let nonce_vec = BASE64_STANDARD
        .decode(nonce_b64.trim())
        .map_err(|err| E2eeError::InvalidBase64(err.to_string()))?;

    let nonce_len = nonce_vec.len();
    let nonce_array: [u8; CHACHA_NONCE_LEN] = nonce_vec.try_into().map_err(|_| {
        E2eeError::InvalidLength {
            expected: CHACHA_NONCE_LEN,
            actual: nonce_len,
        }
    })?;

    let cipher = ChaCha20Poly1305::new(shared_key.into());
    let nonce = Nonce::from_slice(&nonce_array);

    cipher
        .decrypt(nonce, ciphertext.as_ref())
        .map_err(|_| E2eeError::DecryptionFailed)
}

pub fn encrypt_text(
    shared_key: &[u8; CHACHA_KEY_LEN],
    plaintext: &str,
) -> Result<EncryptedPayload, E2eeError> {
    encrypt_bytes(shared_key, plaintext.as_bytes())
}

pub fn decrypt_text(
    shared_key: &[u8; CHACHA_KEY_LEN],
    ciphertext_b64: &str,
    nonce_b64: &str,
) -> Result<String, E2eeError> {
    let raw = decrypt_bytes(shared_key, ciphertext_b64, nonce_b64)?;
    String::from_utf8(raw).map_err(|_| E2eeError::InvalidUtf8)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn e2ee_x25519_chacha20_text_and_binary_roundtrip() {
        let alice = CryptoIdentity::generate_ephemeral();
        let bob = CryptoIdentity::generate_ephemeral();

        let alice_key = derive_shared_key(&alice, &bob.public_key_x25519_b64());
        let bob_key = derive_shared_key(&bob, &alice.public_key_x25519_b64());
        assert!(alice_key.is_ok());
        assert!(bob_key.is_ok());

        if let (Ok(k_alice), Ok(k_bob)) = (alice_key, bob_key) {
            assert_eq!(k_alice, k_bob);

            let message = "Xin chào Soul-Link! Tin nhắn mã hóa đầu cuối 🔒❤️";
            let encrypted = encrypt_text(&k_alice, message);
            assert!(encrypted.is_ok());

            if let Ok(payload) = encrypted {
                assert_ne!(payload.ciphertext_b64, message);
                let decrypted = decrypt_text(&k_bob, &payload.ciphertext_b64, &payload.nonce_b64);
                assert_eq!(decrypted.ok().as_deref(), Some(message));
            }

            let raw_media = vec![0x52_u8, 0x49, 0x46, 0x46, 0x00, 0x11, 0x22, 0x33];
            let enc_bin = encrypt_bytes(&k_bob, &raw_media);
            assert!(enc_bin.is_ok());
            if let Ok(payload) = enc_bin {
                let dec_bin = decrypt_bytes(&k_alice, &payload.ciphertext_b64, &payload.nonce_b64);
                assert_eq!(dec_bin.ok(), Some(raw_media));
            }
        }
    }

    #[test]
    fn e2ee_rejects_wrong_key_and_tampered_ciphertext() {
        let alice = CryptoIdentity::generate_ephemeral();
        let bob = CryptoIdentity::generate_ephemeral();
        let eve = CryptoIdentity::generate_ephemeral();

        let k_ab = derive_shared_key(&alice, &bob.public_key_x25519_b64());
        let k_ae = derive_shared_key(&alice, &eve.public_key_x25519_b64());

        if let (Ok(shared_ab), Ok(shared_ae)) = (k_ab, k_ae) {
            assert_ne!(shared_ab, shared_ae);
            if let Ok(payload) = encrypt_text(&shared_ab, "Top secret memory") {
                // Wrong shared key must fail AEAD auth
                let wrong_key =
                    decrypt_text(&shared_ae, &payload.ciphertext_b64, &payload.nonce_b64);
                assert!(matches!(wrong_key, Err(E2eeError::DecryptionFailed)));

                // Tampered ciphertext byte must fail AEAD auth
                if let Ok(mut raw) = BASE64_STANDARD.decode(&payload.ciphertext_b64) {
                    if let Some(first) = raw.first_mut() {
                        *first ^= 0xFF;
                    }
                    let tampered_b64 = BASE64_STANDARD.encode(raw);
                    let tampered = decrypt_text(&shared_ab, &tampered_b64, &payload.nonce_b64);
                    assert!(matches!(tampered, Err(E2eeError::DecryptionFailed)));
                }
            }
        }
    }
}
