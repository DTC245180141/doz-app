use std::{fs, path::Path};

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chacha20poly1305::{
    ChaCha20Poly1305, Nonce,
    aead::{Aead, KeyInit},
};
use hkdf::Hkdf;
use rand::{RngCore, rngs::OsRng};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;
use x25519_dalek::{PublicKey, StaticSecret};

use crate::{EncryptedPayloadDto, error::AppError};

const HKDF_SALT: &[u8] = b"soul-link-e2ee-v1-salt";
const HKDF_INFO: &[u8] = b"soul-link-chacha20poly1305-message-key";
const X25519_KEY_LEN: usize = 32;
const CHACHA_KEY_LEN: usize = 32;
const CHACHA_NONCE_LEN: usize = 12;

#[derive(Debug, Clone, Serialize, Deserialize)]
struct PersistedIdentity {
    device_id: String,
    private_key_b64: String,
}

/// Wire JSON envelope encrypted inside ChaCha20-Poly1305 for Direct E2EE messages.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DirectE2eeEnvelope {
    pub v: u8,
    pub t: String,
    pub c: String,
    #[serde(default)]
    pub imgs: Vec<String>,
    #[serde(default)]
    pub vurl: Option<String>,
    #[serde(default)]
    pub vthumb: Option<String>,
    #[serde(default)]
    pub rid: Option<String>,
    #[serde(default)]
    pub rp: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub story_reply: Option<shared_types::StoryReplyMetadata>,
}

/// Device-bound X25519 identity keypair + ChaCha20-Poly1305 E2EE crypto primitives.
pub struct IdentityKeyPair {
    pub device_id: String,
    secret_key: StaticSecret,
    pub public_key_b64: String,
}

impl IdentityKeyPair {
    pub fn load_or_create(data_dir: &Path) -> Result<Self, AppError> {
        fs::create_dir_all(data_dir).map_err(|err| AppError::Storage {
            reason: format!("Failed to create data directory: {err}"),
        })?;

        let path = data_dir.join("identity.json");
        if path.exists() {
            let raw = fs::read_to_string(&path).map_err(|err| AppError::Storage {
                reason: format!("Failed to read identity file: {err}"),
            })?;
            let persisted: PersistedIdentity =
                serde_json::from_str(&raw).map_err(|err| AppError::Storage {
                    reason: format!("Corrupted identity file: {err}"),
                })?;
            let key_bytes = BASE64_STANDARD
                .decode(persisted.private_key_b64.trim())
                .map_err(|err| AppError::Crypto {
                    reason: format!("Invalid stored X25519 key: {err}"),
                })?;
            let key_arr: [u8; X25519_KEY_LEN] =
                key_bytes.try_into().map_err(|_| AppError::Crypto {
                    reason: "Stored X25519 key must be 32 bytes".to_string(),
                })?;
            let secret_key = StaticSecret::from(key_arr);
            let public_key = PublicKey::from(&secret_key);
            return Ok(Self {
                device_id: persisted.device_id,
                secret_key,
                public_key_b64: BASE64_STANDARD.encode(public_key.as_bytes()),
            });
        }

        let mut key_bytes = [0_u8; X25519_KEY_LEN];
        OsRng.fill_bytes(&mut key_bytes);
        let secret_key = StaticSecret::from(key_bytes);
        let public_key = PublicKey::from(&secret_key);
        let device_id = format!("android-{}", Uuid::new_v4());

        let persisted = PersistedIdentity {
            device_id: device_id.clone(),
            private_key_b64: BASE64_STANDARD.encode(secret_key.to_bytes()),
        };
        let encoded =
            serde_json::to_string_pretty(&persisted).map_err(|err| AppError::Storage {
                reason: format!("Failed to serialize identity: {err}"),
            })?;
        fs::write(&path, encoded).map_err(|err| AppError::Storage {
            reason: format!("Failed to persist identity: {err}"),
        })?;

        Ok(Self {
            device_id,
            secret_key,
            public_key_b64: BASE64_STANDARD.encode(public_key.as_bytes()),
        })
    }

    pub fn secret_key_bytes(&self) -> &[u8; 32] {
        self.secret_key.as_bytes()
    }

    pub fn derive_shared_key(
        &self,
        peer_public_key_b64: &str,
    ) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
        let peer_bytes = BASE64_STANDARD
            .decode(peer_public_key_b64.trim())
            .map_err(|err| AppError::Crypto {
                reason: format!("Invalid peer public key base64: {err}"),
            })?;
        let peer_arr: [u8; X25519_KEY_LEN] =
            peer_bytes.try_into().map_err(|_| AppError::Crypto {
                reason: "Peer X25519 public key must be 32 bytes".to_string(),
            })?;

        let peer_pub = PublicKey::from(peer_arr);
        let shared = self.secret_key.diffie_hellman(&peer_pub);
        let hkdf = Hkdf::<Sha256>::new(Some(HKDF_SALT), shared.as_bytes());
        let mut derived = [0_u8; CHACHA_KEY_LEN];
        hkdf.expand(HKDF_INFO, &mut derived)
            .map_err(|_| AppError::Crypto {
                reason: "HKDF-SHA256 expansion failed".to_string(),
            })?;
        Ok(derived)
    }

    pub fn encrypt_e2ee_text(
        &self,
        peer_public_key_b64: &str,
        plaintext: &str,
    ) -> Result<EncryptedPayloadDto, AppError> {
        let shared_key = self.derive_shared_key(peer_public_key_b64)?;
        let cipher = ChaCha20Poly1305::new((&shared_key).into());

        let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
        OsRng.fill_bytes(&mut nonce_bytes);
        let nonce = Nonce::from_slice(&nonce_bytes);

        let ciphertext = cipher
            .encrypt(nonce, plaintext.as_bytes())
            .map_err(|_| AppError::Crypto {
                reason: "ChaCha20-Poly1305 encryption failed".to_string(),
            })?;

        Ok(EncryptedPayloadDto {
            ciphertext_b64: BASE64_STANDARD.encode(ciphertext),
            nonce_b64: BASE64_STANDARD.encode(nonce_bytes),
        })
    }

    pub fn decrypt_e2ee_text(
        &self,
        peer_public_key_b64: &str,
        ciphertext_b64: &str,
        nonce_b64: &str,
    ) -> Result<String, AppError> {
        let shared_key = self.derive_shared_key(peer_public_key_b64)?;
        let ciphertext = BASE64_STANDARD
            .decode(ciphertext_b64.trim())
            .map_err(|err| AppError::Crypto {
                reason: format!("Invalid ciphertext base64: {err}"),
            })?;
        let nonce_raw = BASE64_STANDARD
            .decode(nonce_b64.trim())
            .map_err(|err| AppError::Crypto {
                reason: format!("Invalid nonce base64: {err}"),
            })?;
        let nonce_arr: [u8; CHACHA_NONCE_LEN] =
            nonce_raw.try_into().map_err(|_| AppError::Crypto {
                reason: "Nonce must be 12 bytes".to_string(),
            })?;

        let cipher = ChaCha20Poly1305::new((&shared_key).into());
        let plaintext = cipher
            .decrypt(Nonce::from_slice(&nonce_arr), ciphertext.as_ref())
            .map_err(|_| AppError::Crypto {
                reason: "ChaCha20-Poly1305 authentication failed".to_string(),
            })?;

        String::from_utf8(plaintext).map_err(|_| AppError::Crypto {
            reason: "Decrypted payload is not valid UTF-8".to_string(),
        })
    }

    pub fn fingerprint(&self) -> String {
        let digest = Sha256::digest(self.public_key_b64.as_bytes());
        let hex_upper = hex::encode_upper(digest);
        hex_upper
            .as_bytes()
            .chunks(4)
            .take(8)
            .filter_map(|c| std::str::from_utf8(c).ok())
            .collect::<Vec<_>>()
            .join(":")
    }

    pub fn export_key_backup(&self, data_dir: &Path) -> Result<String, AppError> {
        let path = data_dir.join("identity.json");
        let raw = fs::read_to_string(&path).map_err(|err| AppError::Storage {
            reason: format!("Không thể đọc khóa E2EE trên thiết bị: {err}"),
        })?;
        Ok(BASE64_STANDARD.encode(raw.as_bytes()))
    }

    pub fn import_key_backup(&self, data_dir: &Path, backup_b64: &str) -> Result<String, AppError> {
        let trimmed = backup_b64.trim();
        let decoded_bytes = BASE64_STANDARD
            .decode(trimmed)
            .map_err(|err| AppError::Crypto {
                reason: format!("Chuỗi sao lưu Base64 không hợp lệ: {err}"),
            })?;

        let persisted = if decoded_bytes.len() == X25519_KEY_LEN {
            PersistedIdentity {
                device_id: self.device_id.clone(),
                private_key_b64: BASE64_STANDARD.encode(&decoded_bytes),
            }
        } else {
            let json_str = String::from_utf8(decoded_bytes).map_err(|_| AppError::Crypto {
                reason: "Bản sao lưu khóa E2EE không đúng định dạng".to_string(),
            })?;
            serde_json::from_str::<PersistedIdentity>(&json_str).map_err(|err| {
                AppError::Crypto {
                    reason: format!("Cấu trúc bản sao lưu khóa không hợp lệ: {err}"),
                }
            })?
        };

        let key_bytes = BASE64_STANDARD
            .decode(persisted.private_key_b64.trim())
            .map_err(|err| AppError::Crypto {
                reason: format!("Khóa bí mật X25519 trong bản sao lưu lỗi: {err}"),
            })?;
        let key_arr: [u8; X25519_KEY_LEN] =
            key_bytes.try_into().map_err(|_| AppError::Crypto {
                reason: "Khóa X25519 phải có độ dài đúng 32 bytes".to_string(),
            })?;
        let secret = StaticSecret::from(key_arr);
        let pub_key = PublicKey::from(&secret);
        let pub_b64 = BASE64_STANDARD.encode(pub_key.as_bytes());

        let encoded =
            serde_json::to_string_pretty(&persisted).map_err(|err| AppError::Storage {
                reason: format!("Không thể đóng gói khóa E2EE: {err}"),
            })?;
        fs::write(data_dir.join("identity.json"), encoded).map_err(|err| AppError::Storage {
            reason: format!("Không thể lưu khóa E2EE: {err}"),
        })?;

        Ok(pub_b64)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn x25519_chacha20poly1305_encrypt_decrypt_roundtrip_and_tamper_detection() {
        let dir_a = std::env::temp_dir().join(format!("sl_crypto_a_{}", Uuid::new_v4()));
        let dir_b = std::env::temp_dir().join(format!("sl_crypto_b_{}", Uuid::new_v4()));
        let alice = IdentityKeyPair::load_or_create(&dir_a).expect("alice identity");
        let bob = IdentityKeyPair::load_or_create(&dir_b).expect("bob identity");

        let msg = "Xin chào từ SoulLink E2EE Phase 3 🔒";
        let encrypted = alice
            .encrypt_e2ee_text(&bob.public_key_b64, msg)
            .expect("encrypt");
        let decrypted = bob
            .decrypt_e2ee_text(
                &alice.public_key_b64,
                &encrypted.ciphertext_b64,
                &encrypted.nonce_b64,
            )
            .expect("decrypt");
        assert_eq!(decrypted, msg);

        // Tampered ciphertext must fail authentication cleanly without panicking
        let bad = bob.decrypt_e2ee_text(
            &alice.public_key_b64,
            "AAAA",
            &encrypted.nonce_b64,
        );
        assert!(bad.is_err());

        let _ = fs::remove_dir_all(dir_a);
        let _ = fs::remove_dir_all(dir_b);
    }
}
