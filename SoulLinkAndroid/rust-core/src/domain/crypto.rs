use std::{
    fs,
    path::Path,
    sync::{PoisonError, RwLock, RwLockReadGuard},
};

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

/// Returns `true` if `public_key_b64` decodes as Base64 to a valid 32-byte non-zero X25519 key.
pub fn is_valid_x25519_public_key_b64(public_key_b64: &str) -> bool {
    let trimmed = public_key_b64.trim();
    if trimmed.is_empty() {
        return false;
    }
    let Ok(bytes) = BASE64_STANDARD.decode(trimmed) else {
        return false;
    };
    bytes.len() == X25519_KEY_LEN && bytes.iter().any(|&b| b != 0)
}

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
    #[serde(default, skip_serializing_if = "Option::is_none", alias = "client_msg_id")]
    pub cid: Option<String>,
}

/// Device-bound X25519 identity keypair + ChaCha20-Poly1305 E2EE crypto primitives.
///
/// The keypair lives behind an `RwLock` so `import_key_backup` can hot-swap it in RAM: every
/// holder of the shared `Arc<IdentityKeyPair>` (engine, `ChatDomainService`, ...) immediately
/// encrypts/decrypts with the restored key in the current session, without an app restart.
pub struct IdentityKeyPair {
    pub device_id: String,
    keys: RwLock<IdentityKeys>,
}

struct IdentityKeys {
    secret_key: StaticSecret,
    public_key_b64: String,
}

impl IdentityKeys {
    fn from_secret(secret_key: StaticSecret) -> Self {
        let public_key = PublicKey::from(&secret_key);
        Self {
            secret_key,
            public_key_b64: BASE64_STANDARD.encode(public_key.as_bytes()),
        }
    }
}

/// Result of a successful key-backup import, used by the engine to re-key the disk media cache.
pub(crate) struct ImportedIdentity {
    pub public_key_b64: String,
    pub previous_secret: [u8; X25519_KEY_LEN],
    pub new_secret: [u8; X25519_KEY_LEN],
}

/// Writes `identity.json` atomically (temp file + rename) so a crash mid-write can never leave
/// a truncated identity file that would brick E2EE on the next launch.
fn persist_identity_atomic(data_dir: &Path, persisted: &PersistedIdentity) -> Result<(), AppError> {
    let encoded = serde_json::to_string_pretty(persisted).map_err(|err| AppError::Storage {
        reason: format!("Không thể đóng gói khóa E2EE: {err}"),
    })?;
    let final_path = data_dir.join("identity.json");
    let tmp_path = data_dir.join(format!("identity.json.{}.tmp", Uuid::new_v4().simple()));
    if let Err(err) = fs::write(&tmp_path, encoded) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Không thể lưu khóa E2EE: {err}"),
        });
    }
    if let Err(err) = fs::rename(&tmp_path, &final_path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Không thể thay thế khóa E2EE: {err}"),
        });
    }
    Ok(())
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
            return Ok(Self {
                device_id: persisted.device_id,
                keys: RwLock::new(IdentityKeys::from_secret(StaticSecret::from(key_arr))),
            });
        }

        let mut key_bytes = [0_u8; X25519_KEY_LEN];
        OsRng.fill_bytes(&mut key_bytes);
        let secret_key = StaticSecret::from(key_bytes);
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
            keys: RwLock::new(IdentityKeys::from_secret(secret_key)),
        })
    }

    fn read_keys(&self) -> RwLockReadGuard<'_, IdentityKeys> {
        // A poisoned lock only means a panic happened while another thread held it; the key
        // material itself is always fully written (swap is a single assignment), so recover.
        self.keys.read().unwrap_or_else(PoisonError::into_inner)
    }

    /// Current X25519 public key (Base64). Reflects an imported backup immediately.
    pub fn public_key_b64(&self) -> String {
        self.read_keys().public_key_b64.clone()
    }

    /// Copy of the current X25519 secret (used to derive the disk media-cache key).
    pub fn secret_key_bytes(&self) -> [u8; X25519_KEY_LEN] {
        self.read_keys().secret_key.to_bytes()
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
        let shared = self.read_keys().secret_key.diffie_hellman(&peer_pub);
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
            .map_err(|_| {
                let my_pk = self.public_key_b64();
                let my_pk_prefix: String = my_pk.chars().take(10).collect();
                let peer_pk_prefix: String = peer_public_key_b64.trim().chars().take(10).collect();
                tracing::warn!(
                    my_pk_prefix = %my_pk_prefix,
                    peer_pk_prefix = %peer_pk_prefix,
                    ciphertext_len = ciphertext.len(),
                    nonce_len = CHACHA_NONCE_LEN,
                    "ChaCha20-Poly1305 authentication failed during E2EE decrypt"
                );
                AppError::Crypto {
                    reason: format!(
                        "ChaCha20-Poly1305 authentication failed (my_pk={my_pk_prefix}..., peer_pk={peer_pk_prefix}..., ct_len={})",
                        ciphertext.len()
                    ),
                }
            })?;

        String::from_utf8(plaintext).map_err(|_| AppError::Crypto {
            reason: "Decrypted payload is not valid UTF-8".to_string(),
        })
    }

    pub fn fingerprint(&self) -> String {
        let digest = Sha256::digest(self.public_key_b64().as_bytes());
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

    /// Restores an X25519 identity from a backup, persists it atomically to `identity.json`
    /// and hot-swaps the in-RAM keypair in the same critical section (disk and RAM never diverge).
    ///
    /// The current `device_id` is always kept: it is bound to the gate/access/refresh JWTs, so
    /// adopting the backup's `device_id` would trigger `ERR_DEVICE_MISMATCH` after a restart.
    pub(crate) fn import_key_backup(
        &self,
        data_dir: &Path,
        backup_b64: &str,
    ) -> Result<ImportedIdentity, AppError> {
        let trimmed = backup_b64.trim();
        let decoded_bytes = BASE64_STANDARD
            .decode(trimmed)
            .map_err(|err| AppError::Crypto {
                reason: format!("Chuỗi sao lưu Base64 không hợp lệ: {err}"),
            })?;

        let private_key_b64 = if decoded_bytes.len() == X25519_KEY_LEN {
            BASE64_STANDARD.encode(&decoded_bytes)
        } else {
            let json_str = String::from_utf8(decoded_bytes).map_err(|_| AppError::Crypto {
                reason: "Bản sao lưu khóa E2EE không đúng định dạng".to_string(),
            })?;
            serde_json::from_str::<PersistedIdentity>(&json_str)
                .map_err(|err| AppError::Crypto {
                    reason: format!("Cấu trúc bản sao lưu khóa không hợp lệ: {err}"),
                })?
                .private_key_b64
        };

        let key_bytes = BASE64_STANDARD
            .decode(private_key_b64.trim())
            .map_err(|err| AppError::Crypto {
                reason: format!("Khóa bí mật X25519 trong bản sao lưu lỗi: {err}"),
            })?;
        let key_arr: [u8; X25519_KEY_LEN] =
            key_bytes.try_into().map_err(|_| AppError::Crypto {
                reason: "Khóa X25519 phải có độ dài đúng 32 bytes".to_string(),
            })?;
        let new_keys = IdentityKeys::from_secret(StaticSecret::from(key_arr));
        let public_key_b64 = new_keys.public_key_b64.clone();

        let persisted = PersistedIdentity {
            device_id: self.device_id.clone(),
            private_key_b64: BASE64_STANDARD.encode(key_arr),
        };

        let mut guard = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        let previous_secret = guard.secret_key.to_bytes();
        persist_identity_atomic(data_dir, &persisted)?;
        *guard = new_keys;
        drop(guard);

        Ok(ImportedIdentity {
            public_key_b64,
            previous_secret,
            new_secret: key_arr,
        })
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
            .encrypt_e2ee_text(&bob.public_key_b64(), msg)
            .expect("encrypt");
        let decrypted = bob
            .decrypt_e2ee_text(
                &alice.public_key_b64(),
                &encrypted.ciphertext_b64,
                &encrypted.nonce_b64,
            )
            .expect("decrypt");
        assert_eq!(decrypted, msg);

        // Tampered ciphertext must fail authentication cleanly without panicking
        let bad = bob.decrypt_e2ee_text(
            &alice.public_key_b64(),
            "AAAA",
            &encrypted.nonce_b64,
        );
        assert!(bad.is_err());

        let _ = fs::remove_dir_all(dir_a);
        let _ = fs::remove_dir_all(dir_b);
    }

    #[test]
    fn import_key_backup_hot_swaps_ram_and_persists_with_current_device_id() {
        let dir_a = std::env::temp_dir().join(format!("sl_imp_a_{}", Uuid::new_v4()));
        let dir_b = std::env::temp_dir().join(format!("sl_imp_b_{}", Uuid::new_v4()));
        let dir_peer = std::env::temp_dir().join(format!("sl_imp_p_{}", Uuid::new_v4()));
        let source = IdentityKeyPair::load_or_create(&dir_a).expect("source identity");
        let target = IdentityKeyPair::load_or_create(&dir_b).expect("target identity");
        let peer = IdentityKeyPair::load_or_create(&dir_peer).expect("peer identity");
        let target_device = target.device_id.clone();

        let backup = source.export_key_backup(&dir_a).expect("export");
        let outcome = target.import_key_backup(&dir_b, &backup).expect("import");

        // RAM updated immediately (no restart): same public key, can decrypt for the source key
        assert_eq!(outcome.public_key_b64, source.public_key_b64());
        assert_eq!(target.public_key_b64(), source.public_key_b64());
        assert_eq!(outcome.new_secret, source.secret_key_bytes());
        assert_ne!(outcome.previous_secret, outcome.new_secret);
        let enc = peer
            .encrypt_e2ee_text(&source.public_key_b64(), "sau khi khôi phục")
            .expect("peer encrypt");
        let plain = target
            .decrypt_e2ee_text(&peer.public_key_b64(), &enc.ciphertext_b64, &enc.nonce_b64)
            .expect("decrypt with hot-swapped key");
        assert_eq!(plain, "sau khi khôi phục");

        // Disk persisted: reload == restart; device_id of the target device is preserved
        let reloaded = IdentityKeyPair::load_or_create(&dir_b).expect("reload");
        assert_eq!(reloaded.public_key_b64(), source.public_key_b64());
        assert_eq!(reloaded.device_id, target_device);

        let _ = fs::remove_dir_all(dir_a);
        let _ = fs::remove_dir_all(dir_b);
        let _ = fs::remove_dir_all(dir_peer);
    }
}
