use std::{
    fs,
    path::{Path, PathBuf},
    sync::{
        PoisonError, RwLock, RwLockReadGuard,
        atomic::{AtomicBool, Ordering},
    },
};

use argon2::{Algorithm, Argon2, Params, Version};
use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chacha20poly1305::{
    ChaCha20Poly1305, Nonce,
    aead::{Aead, KeyInit, Payload},
};
use hkdf::Hkdf;
use rand::{RngCore, rngs::OsRng};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use thiserror::Error;
use uuid::Uuid;
use x25519_dalek::{PublicKey, StaticSecret};

use crate::{EncryptedPayloadDto, error::AppError};

const HKDF_SALT: &[u8] = b"soul-link-e2ee-v1-salt";
const HKDF_INFO: &[u8] = b"soul-link-chacha20poly1305-message-key";
const HKDF_FILE_INFO: &[u8] = b"soul-link-chacha20poly1305-file-key";
const TEXT_E2EE_AAD: &[u8] = b"meyin-e2ee-msg-v2";
pub const CHAT_FILE_MAGIC_PEER: &[u8; 8] = b"SLE2EE1\0";
pub const CHAT_FILE_MAGIC_EPH: &[u8; 8] = b"SLE2EE2\0";
pub const CHAT_FILE_MAGIC_PEER_V2: &[u8; 8] = b"SLE2EE3\0";
pub const CHAT_FILE_MAGIC_EPH_V2: &[u8; 8] = b"SLE2EE4\0";

/// Volatile memory wiping with a full compiler fence so the optimizer cannot elide scrubbing
/// of sensitive key and PIN buffers.
#[inline(never)]
pub(crate) fn zeroize_buf(buf: &mut [u8]) {
    for byte in buf.iter_mut() {
        // SAFETY: `byte` is a valid, aligned, uniquely borrowed reference into `buf`.
        unsafe {
            std::ptr::write_volatile(byte, 0);
        }
    }
    std::sync::atomic::compiler_fence(Ordering::SeqCst);
}
const X25519_KEY_LEN: usize = 32;
const CHACHA_KEY_LEN: usize = 32;
const CHACHA_NONCE_LEN: usize = 12;
const BACKUP_SALT_LEN: usize = 16;
const KEY_BACKUP_VERSION_V1: u32 = 1;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct KeyBackupPayload {
    pub ciphertext: String,
    pub nonce: String,
    pub salt: String,
    pub version: u32,
}

#[derive(Debug, Error, uniffi::Error)]
pub enum BackupError {
    #[error("Mã PIN phải gồm đúng 6 chữ số")]
    InvalidPinFormat,

    #[error("Khóa riêng tư hoặc dữ liệu sao lưu không hợp lệ: {reason}")]
    InvalidPayload { reason: String },

    #[error("Không thể tạo khóa bảo vệ từ mã PIN: {reason}")]
    KeyDerivationFailed { reason: String },

    #[error("Mã PIN 6 số không đúng hoặc dữ liệu sao lưu bị hỏng")]
    WrongPinOrCorrupted,

    #[error("Phiên bản bản sao lưu ({version}) không được hỗ trợ")]
    UnsupportedVersion { version: u32 },
}

fn validate_pin_6_digits(pin_6_digits: &str) -> Result<&str, BackupError> {
    let trimmed = pin_6_digits.trim();
    if trimmed.len() != 6 || !trimmed.bytes().all(|b| b.is_ascii_digit()) {
        return Err(BackupError::InvalidPinFormat);
    }
    Ok(trimmed)
}

fn derive_backup_wrap_key_argon2id(
    pin: &str,
    salt: &[u8],
) -> Result<[u8; CHACHA_KEY_LEN], BackupError> {
    // OWASP-aligned Argon2id parameters (19 MiB, 2 iterations, 1 lane) — fast on mobile (<100ms),
    // memory-hard against offline GPU/ASIC brute-force of 6-digit PINs.
    let params = Params::new(19 * 1024, 2, 1, Some(CHACHA_KEY_LEN)).map_err(|err| {
        BackupError::KeyDerivationFailed {
            reason: err.to_string(),
        }
    })?;
    let argon2 = Argon2::new(Algorithm::Argon2id, Version::V0x13, params);
    let mut wrap_key = [0_u8; CHACHA_KEY_LEN];
    argon2
        .hash_password_into(pin.as_bytes(), salt, &mut wrap_key)
        .map_err(|err| BackupError::KeyDerivationFailed {
            reason: err.to_string(),
        })?;
    Ok(wrap_key)
}

/// Encrypts `private_key_bytes` with a 6-digit PIN using Argon2id + ChaCha20-Poly1305.
pub fn encrypt_private_key_backup(
    mut private_key_bytes: Vec<u8>,
    pin_6_digits: String,
) -> Result<KeyBackupPayload, BackupError> {
    let mut pin_bytes = pin_6_digits.into_bytes();
    let pin_res = std::str::from_utf8(&pin_bytes)
        .ok()
        .and_then(|s| validate_pin_6_digits(s).ok().map(str::to_string));
    let Some(mut pin_clean) = pin_res.map(String::into_bytes) else {
        zeroize_buf(&mut pin_bytes);
        zeroize_buf(&mut private_key_bytes);
        return Err(BackupError::InvalidPinFormat);
    };
    zeroize_buf(&mut pin_bytes);

    if private_key_bytes.is_empty() {
        zeroize_buf(&mut pin_clean);
        return Err(BackupError::InvalidPayload {
            reason: "Khóa riêng tư rỗng".to_string(),
        });
    }

    let mut salt = [0_u8; BACKUP_SALT_LEN];
    OsRng.fill_bytes(&mut salt);
    let mut nonce = [0_u8; CHACHA_NONCE_LEN];
    OsRng.fill_bytes(&mut nonce);

    let wrap_key_res = std::str::from_utf8(&pin_clean)
        .map_err(|_| BackupError::InvalidPinFormat)
        .and_then(|pin| derive_backup_wrap_key_argon2id(pin, &salt));
    zeroize_buf(&mut pin_clean);
    let mut wrap_key = match wrap_key_res {
        Ok(k) => k,
        Err(err) => {
            zeroize_buf(&mut private_key_bytes);
            return Err(err);
        }
    };
    let cipher = ChaCha20Poly1305::new((&wrap_key).into());
    let encrypt_res = cipher.encrypt(Nonce::from_slice(&nonce), private_key_bytes.as_slice());
    zeroize_buf(&mut wrap_key);
    zeroize_buf(&mut private_key_bytes);

    let ciphertext = encrypt_res.map_err(|_| BackupError::InvalidPayload {
        reason: "Mã hóa ChaCha20-Poly1305 thất bại".to_string(),
    })?;

    Ok(KeyBackupPayload {
        ciphertext: BASE64_STANDARD.encode(ciphertext),
        nonce: BASE64_STANDARD.encode(nonce),
        salt: BASE64_STANDARD.encode(salt),
        version: KEY_BACKUP_VERSION_V1,
    })
}

/// Decrypts a `KeyBackupPayload` using the 6-digit PIN via Argon2id + ChaCha20-Poly1305.
/// Returns `BackupError::WrongPinOrCorrupted` if the PIN is wrong (AEAD auth tag failure).
pub fn decrypt_private_key_backup(
    backup_payload: KeyBackupPayload,
    pin_6_digits: String,
) -> Result<Vec<u8>, BackupError> {
    let mut pin_bytes = pin_6_digits.into_bytes();
    let pin_res = std::str::from_utf8(&pin_bytes)
        .ok()
        .and_then(|s| validate_pin_6_digits(s).ok().map(str::to_string));
    let Some(mut pin_clean) = pin_res.map(String::into_bytes) else {
        zeroize_buf(&mut pin_bytes);
        return Err(BackupError::InvalidPinFormat);
    };
    zeroize_buf(&mut pin_bytes);

    if backup_payload.version != KEY_BACKUP_VERSION_V1 {
        zeroize_buf(&mut pin_clean);
        return Err(BackupError::UnsupportedVersion {
            version: backup_payload.version,
        });
    }

    let salt_vec = match BASE64_STANDARD.decode(backup_payload.salt.trim()) {
        Ok(v) => v,
        Err(err) => {
            zeroize_buf(&mut pin_clean);
            return Err(BackupError::InvalidPayload {
                reason: format!("salt base64 không hợp lệ: {err}"),
            });
        }
    };
    let salt: [u8; BACKUP_SALT_LEN] = match salt_vec.try_into() {
        Ok(s) => s,
        Err(_) => {
            zeroize_buf(&mut pin_clean);
            return Err(BackupError::InvalidPayload {
                reason: "salt phải có đúng 16 byte".to_string(),
            });
        }
    };

    let nonce_vec = match BASE64_STANDARD.decode(backup_payload.nonce.trim()) {
        Ok(v) => v,
        Err(err) => {
            zeroize_buf(&mut pin_clean);
            return Err(BackupError::InvalidPayload {
                reason: format!("nonce base64 không hợp lệ: {err}"),
            });
        }
    };
    let nonce: [u8; CHACHA_NONCE_LEN] = match nonce_vec.try_into() {
        Ok(n) => n,
        Err(_) => {
            zeroize_buf(&mut pin_clean);
            return Err(BackupError::InvalidPayload {
                reason: "nonce phải có đúng 12 byte".to_string(),
            });
        }
    };

    let ciphertext = match BASE64_STANDARD.decode(backup_payload.ciphertext.trim()) {
        Ok(c) => c,
        Err(err) => {
            zeroize_buf(&mut pin_clean);
            return Err(BackupError::InvalidPayload {
                reason: format!("ciphertext base64 không hợp lệ: {err}"),
            });
        }
    };

    let wrap_key_res = std::str::from_utf8(&pin_clean)
        .map_err(|_| BackupError::InvalidPinFormat)
        .and_then(|pin| derive_backup_wrap_key_argon2id(pin, &salt));
    zeroize_buf(&mut pin_clean);
    let mut wrap_key = wrap_key_res?;
    let cipher = ChaCha20Poly1305::new((&wrap_key).into());
    let decrypt_res = cipher.decrypt(Nonce::from_slice(&nonce), ciphertext.as_slice());
    zeroize_buf(&mut wrap_key);

    decrypt_res.map_err(|_| BackupError::WrongPinOrCorrupted)
}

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
    #[serde(default)]
    previous_private_keys_b64: Vec<String>,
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

/// Device-bound X25519 identity keypair + per-account key ring + ChaCha20-Poly1305 E2EE primitives.
///
/// The keypair lives behind an `RwLock` so `import_key_backup` and account switches can hot-swap
/// it in RAM: every holder of the shared `Arc<IdentityKeyPair>` immediately encrypts/decrypts with
/// the restored key and historical key ring in the current session, without an app restart.
pub struct IdentityKeyPair {
    pub device_id: String,
    active_user_id: RwLock<Option<String>>,
    needs_key_backup: AtomicBool,
    keys: RwLock<IdentityKeys>,
}

struct IdentityKeys {
    secret_key: StaticSecret,
    public_key_b64: String,
    previous_secrets: Vec<StaticSecret>,
}

impl IdentityKeys {
    fn from_secret_and_history(
        secret_key: StaticSecret,
        previous_secrets: Vec<StaticSecret>,
    ) -> Self {
        let public_key = PublicKey::from(&secret_key);
        Self {
            secret_key,
            public_key_b64: BASE64_STANDARD.encode(public_key.as_bytes()),
            previous_secrets,
        }
    }

    fn from_secret(secret_key: StaticSecret) -> Self {
        Self::from_secret_and_history(secret_key, Vec::new())
    }

    fn contains_public_key(&self, target_pub_b64: &str) -> bool {
        let target = target_pub_b64.trim();
        if target.is_empty() {
            return false;
        }
        if self.public_key_b64 == target {
            return true;
        }
        self.previous_secrets
            .iter()
            .any(|sec| BASE64_STANDARD.encode(PublicKey::from(sec).as_bytes()) == target)
    }

    fn to_persisted(&self, device_id: &str) -> PersistedIdentity {
        let active_b64 = BASE64_STANDARD.encode(self.secret_key.to_bytes());
        let mut previous_private_keys_b64 = Vec::new();
        for sec in &self.previous_secrets {
            let b64 = BASE64_STANDARD.encode(sec.to_bytes());
            if b64 != active_b64 && !previous_private_keys_b64.contains(&b64) {
                previous_private_keys_b64.push(b64);
            }
        }
        PersistedIdentity {
            device_id: device_id.to_string(),
            private_key_b64: active_b64,
            previous_private_keys_b64,
        }
    }
}

/// Result of a successful key-backup import, used by the engine to re-key the disk media cache.
pub(crate) struct ImportedIdentity {
    pub public_key_b64: String,
    pub previous_secret: [u8; X25519_KEY_LEN],
    pub new_secret: [u8; X25519_KEY_LEN],
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum ReconcileIdentityStatus {
    Matched,
    MigratedFromLegacy,
    ServerMissingKey,
    NeedsKeyBackup,
}

pub(crate) struct ReconcileIdentityOutcome {
    pub status: ReconcileIdentityStatus,
    pub previous_secret: [u8; X25519_KEY_LEN],
    pub new_secret: [u8; X25519_KEY_LEN],
}

fn sanitize_user_id_for_filename(user_id: &str) -> Option<String> {
    let trimmed = user_id.trim().to_ascii_lowercase();
    if trimmed.is_empty()
        || !trimmed
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        return None;
    }
    Some(trimmed)
}

fn identity_file_path(data_dir: &Path, user_id: Option<&str>) -> PathBuf {
    if let Some(clean_uid) = user_id.and_then(sanitize_user_id_for_filename) {
        data_dir.join(format!("identity_{clean_uid}.json"))
    } else {
        data_dir.join("identity.json")
    }
}

fn decode_x25519_secret_b64(raw_b64: &str) -> Result<[u8; X25519_KEY_LEN], AppError> {
    let key_bytes = BASE64_STANDARD
        .decode(raw_b64.trim())
        .map_err(|err| AppError::Crypto {
            reason: format!("Invalid stored X25519 key: {err}"),
        })?;
    key_bytes.try_into().map_err(|_| AppError::Crypto {
        reason: "Stored X25519 key must be 32 bytes".to_string(),
    })
}

fn read_persisted_identity_file(path: &Path) -> Result<(String, IdentityKeys), AppError> {
    let raw = fs::read_to_string(path).map_err(|err| AppError::Storage {
        reason: format!("Failed to read identity file: {err}"),
    })?;
    let parse_res: Result<PersistedIdentity, _> = serde_json::from_str(&raw);
    let mut raw_bytes = raw.into_bytes();
    zeroize_buf(&mut raw_bytes);
    let persisted = parse_res.map_err(|err| AppError::Storage {
        reason: format!("Corrupted identity file: {err}"),
    })?;
    let mut active_arr = decode_x25519_secret_b64(&persisted.private_key_b64)?;
    let mut previous_secrets = Vec::new();
    for prev_b64 in &persisted.previous_private_keys_b64 {
        if let Ok(mut prev_arr) = decode_x25519_secret_b64(prev_b64) {
            if prev_arr != active_arr
                && !previous_secrets
                    .iter()
                    .any(|s: &StaticSecret| s.to_bytes() == prev_arr)
            {
                previous_secrets.push(StaticSecret::from(prev_arr));
            }
            zeroize_buf(&mut prev_arr);
        }
    }
    let active_secret = StaticSecret::from(active_arr);
    zeroize_buf(&mut active_arr);
    Ok((
        persisted.device_id,
        IdentityKeys::from_secret_and_history(active_secret, previous_secrets),
    ))
}

/// Writes an identity JSON file atomically (temp file + rename) so a crash mid-write can never
/// leave a truncated identity file that would brick E2EE on the next launch.
fn persist_identity_atomic_to(
    final_path: &Path,
    persisted: &PersistedIdentity,
) -> Result<(), AppError> {
    let encoded = serde_json::to_string_pretty(persisted).map_err(|err| AppError::Storage {
        reason: format!("Không thể đóng gói khóa E2EE: {err}"),
    })?;
    let mut encoded_bytes = encoded.into_bytes();
    let file_name = final_path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("identity.json");
    let tmp_path = final_path.with_file_name(format!("{file_name}.{}.tmp", Uuid::new_v4().simple()));
    let write_res = fs::write(&tmp_path, &encoded_bytes);
    zeroize_buf(&mut encoded_bytes);
    if let Err(err) = write_res {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Không thể lưu khóa E2EE: {err}"),
        });
    }
    if let Err(err) = fs::rename(&tmp_path, final_path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Không thể thay thế khóa E2EE: {err}"),
        });
    }
    Ok(())
}

fn generate_random_secret_bytes() -> [u8; X25519_KEY_LEN] {
    let mut key_bytes = [0_u8; X25519_KEY_LEN];
    OsRng.fill_bytes(&mut key_bytes);
    key_bytes
}

fn append_unique_secret(
    ring: &mut Vec<StaticSecret>,
    candidate: [u8; X25519_KEY_LEN],
    active: &[u8; X25519_KEY_LEN],
) {
    if candidate != *active && !ring.iter().any(|s| s.to_bytes() == candidate) {
        ring.push(StaticSecret::from(candidate));
    }
}

fn promote_matching_secret_if_present(keys: &mut IdentityKeys, target_pub_b64: &str) -> bool {
    let target = target_pub_b64.trim();
    if target.is_empty() || keys.public_key_b64 == target {
        return keys.public_key_b64 == target;
    }
    if let Some(pos) = keys
        .previous_secrets
        .iter()
        .position(|sec| BASE64_STANDARD.encode(PublicKey::from(sec).as_bytes()) == target)
    {
        let matched = keys.previous_secrets.remove(pos);
        let old_active = keys.secret_key.to_bytes();
        let matched_bytes = matched.to_bytes();
        append_unique_secret(&mut keys.previous_secrets, old_active, &matched_bytes);
        keys.secret_key = matched;
        keys.public_key_b64 = target.to_string();
        return true;
    }
    false
}

impl IdentityKeyPair {
    pub fn load_or_create(data_dir: &Path) -> Result<Self, AppError> {
        Self::load_or_create_for_user(data_dir, None)
    }

    pub fn load_or_create_for_user(
        data_dir: &Path,
        user_id: Option<&str>,
    ) -> Result<Self, AppError> {
        fs::create_dir_all(data_dir).map_err(|err| AppError::Storage {
            reason: format!("Failed to create data directory: {err}"),
        })?;

        let legacy_path = identity_file_path(data_dir, None);
        let legacy_loaded = if legacy_path.exists() {
            Some(read_persisted_identity_file(&legacy_path)?)
        } else {
            None
        };

        let clean_uid = user_id.and_then(sanitize_user_id_for_filename);
        if let Some(ref uid) = clean_uid {
            let user_path = identity_file_path(data_dir, Some(uid));
            if user_path.exists() {
                let (user_dev_id, keys) = read_persisted_identity_file(&user_path)?;
                let device_id = legacy_loaded
                    .as_ref()
                    .map(|(d, _)| d.clone())
                    .unwrap_or(user_dev_id);
                return Ok(Self {
                    device_id,
                    active_user_id: RwLock::new(Some(uid.clone())),
                    needs_key_backup: AtomicBool::new(false),
                    keys: RwLock::new(keys),
                });
            }

            // Automatic migration from legacy shared `identity.json` when booting into an active
            // persisted user session that hasn't migrated to `identity_{user_id}.json` yet.
            if let Some((legacy_dev_id, legacy_keys)) = legacy_loaded {
                let persisted = legacy_keys.to_persisted(&legacy_dev_id);
                persist_identity_atomic_to(&user_path, &persisted)?;
                return Ok(Self {
                    device_id: legacy_dev_id,
                    active_user_id: RwLock::new(Some(uid.clone())),
                    needs_key_backup: AtomicBool::new(false),
                    keys: RwLock::new(legacy_keys),
                });
            }
        }

        if let Some((device_id, keys)) = legacy_loaded {
            return Ok(Self {
                device_id,
                active_user_id: RwLock::new(clean_uid),
                needs_key_backup: AtomicBool::new(false),
                keys: RwLock::new(keys),
            });
        }

        let secret_key = StaticSecret::from(generate_random_secret_bytes());
        let device_id = format!("android-{}", Uuid::new_v4());
        let keys = IdentityKeys::from_secret(secret_key);
        let persisted = keys.to_persisted(&device_id);
        persist_identity_atomic_to(&legacy_path, &persisted)?;
        if let Some(ref uid) = clean_uid {
            let user_path = identity_file_path(data_dir, Some(uid));
            persist_identity_atomic_to(&user_path, &persisted)?;
        }

        Ok(Self {
            device_id,
            active_user_id: RwLock::new(clean_uid),
            needs_key_backup: AtomicBool::new(false),
            keys: RwLock::new(keys),
        })
    }

    fn read_keys(&self) -> RwLockReadGuard<'_, IdentityKeys> {
        self.keys.read().unwrap_or_else(PoisonError::into_inner)
    }

    pub fn active_user_id(&self) -> Option<String> {
        self.active_user_id
            .read()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    pub fn needs_key_backup(&self) -> bool {
        self.needs_key_backup.load(Ordering::Acquire)
    }

    /// Current X25519 public key (Base64). Reflects an imported backup immediately.
    pub fn public_key_b64(&self) -> String {
        self.read_keys().public_key_b64.clone()
    }

    /// Copy of the current X25519 secret (used to derive the disk media-cache key).
    pub fn secret_key_bytes(&self) -> [u8; X25519_KEY_LEN] {
        self.read_keys().secret_key.to_bytes()
    }

    pub fn contains_public_key(&self, target_pub_b64: &str) -> bool {
        self.read_keys().contains_public_key(target_pub_b64)
    }

    pub fn generate_pending_keypair(&self) -> ([u8; X25519_KEY_LEN], String) {
        let bytes = generate_random_secret_bytes();
        let secret = StaticSecret::from(bytes);
        let pub_b64 = BASE64_STANDARD.encode(PublicKey::from(&secret).as_bytes());
        (bytes, pub_b64)
    }

    pub(crate) fn install_registered_key_for_user(
        &self,
        data_dir: &Path,
        user_id: &str,
        secret_bytes: [u8; X25519_KEY_LEN],
    ) -> Result<([u8; X25519_KEY_LEN], [u8; X25519_KEY_LEN]), AppError> {
        let clean_uid =
            sanitize_user_id_for_filename(user_id).ok_or_else(|| AppError::InvalidInput {
                reason: "user_id không hợp lệ để lưu khóa E2EE".to_string(),
            })?;
        let user_path = identity_file_path(data_dir, Some(&clean_uid));
        let new_keys = IdentityKeys::from_secret(StaticSecret::from(secret_bytes));
        let persisted = new_keys.to_persisted(&self.device_id);
        persist_identity_atomic_to(&user_path, &persisted)?;

        let mut guard = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        let previous_secret = guard.secret_key.to_bytes();
        *guard = new_keys;
        drop(guard);

        *self
            .active_user_id
            .write()
            .unwrap_or_else(PoisonError::into_inner) = Some(clean_uid);
        self.needs_key_backup.store(false, Ordering::Release);
        Ok((previous_secret, secret_bytes))
    }

    /// Switches to `identity_{user_id}.json` (migrating from legacy `identity.json` if it matches
    /// the server's public key) without EVER generating a new key to overwrite an existing server key.
    pub(crate) fn switch_or_reconcile_for_user(
        &self,
        data_dir: &Path,
        user_id: &str,
        server_public_key_b64: &str,
    ) -> Result<ReconcileIdentityOutcome, AppError> {
        let clean_uid =
            sanitize_user_id_for_filename(user_id).ok_or_else(|| AppError::InvalidInput {
                reason: "user_id không hợp lệ để đồng bộ khóa E2EE".to_string(),
            })?;
        let user_path = identity_file_path(data_dir, Some(&clean_uid));
        let legacy_path = identity_file_path(data_dir, None);
        let clean_server_pk = server_public_key_b64.trim();
        let server_has_valid_pk = is_valid_x25519_public_key_b64(clean_server_pk);

        let legacy_keys_opt = if legacy_path.exists() {
            read_persisted_identity_file(&legacy_path)
                .ok()
                .map(|(_, k)| k)
        } else {
            None
        };

        let (mut next_keys, status) = if user_path.exists() {
            let (_, mut user_keys) = read_persisted_identity_file(&user_path)?;
            if !server_has_valid_pk {
                (user_keys, ReconcileIdentityStatus::ServerMissingKey)
            } else if promote_matching_secret_if_present(&mut user_keys, clean_server_pk) {
                let persisted = user_keys.to_persisted(&self.device_id);
                persist_identity_atomic_to(&user_path, &persisted)?;
                (user_keys, ReconcileIdentityStatus::Matched)
            } else if let Some(mut leg) = legacy_keys_opt
                && promote_matching_secret_if_present(&mut leg, clean_server_pk)
            {
                let old_active = user_keys.secret_key.to_bytes();
                let new_active = leg.secret_key.to_bytes();
                let mut combined_ring = user_keys.previous_secrets;
                append_unique_secret(&mut combined_ring, old_active, &new_active);
                for s in leg.previous_secrets {
                    append_unique_secret(&mut combined_ring, s.to_bytes(), &new_active);
                }
                let merged = IdentityKeys::from_secret_and_history(
                    StaticSecret::from(new_active),
                    combined_ring,
                );
                persist_identity_atomic_to(&user_path, &merged.to_persisted(&self.device_id))?;
                (merged, ReconcileIdentityStatus::MigratedFromLegacy)
            } else {
                (user_keys, ReconcileIdentityStatus::NeedsKeyBackup)
            }
        } else if let Some(mut leg) = legacy_keys_opt
            && (!server_has_valid_pk || promote_matching_secret_if_present(&mut leg, clean_server_pk))
        {
            let persisted = leg.to_persisted(&self.device_id);
            persist_identity_atomic_to(&user_path, &persisted)?;
            let st = if server_has_valid_pk {
                ReconcileIdentityStatus::MigratedFromLegacy
            } else {
                ReconcileIdentityStatus::ServerMissingKey
            };
            (leg, st)
        } else {
            let fresh_keys =
                IdentityKeys::from_secret(StaticSecret::from(generate_random_secret_bytes()));
            persist_identity_atomic_to(&user_path, &fresh_keys.to_persisted(&self.device_id))?;
            let st = if server_has_valid_pk {
                ReconcileIdentityStatus::NeedsKeyBackup
            } else {
                ReconcileIdentityStatus::ServerMissingKey
            };
            (fresh_keys, st)
        };

        let needs_backup = status == ReconcileIdentityStatus::NeedsKeyBackup;
        let new_secret = next_keys.secret_key.to_bytes();
        let same_user_active = self
            .active_user_id
            .read()
            .unwrap_or_else(PoisonError::into_inner)
            .as_deref()
            == Some(clean_uid.as_str());
        let mut guard = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        let previous_secret = guard.secret_key.to_bytes();
        if same_user_active && previous_secret != new_secret {
            append_unique_secret(&mut next_keys.previous_secrets, previous_secret, &new_secret);
            let _ = persist_identity_atomic_to(&user_path, &next_keys.to_persisted(&self.device_id));
        }
        *guard = next_keys;
        drop(guard);

        *self
            .active_user_id
            .write()
            .unwrap_or_else(PoisonError::into_inner) = Some(clean_uid);
        self.needs_key_backup.store(needs_backup, Ordering::Release);

        Ok(ReconcileIdentityOutcome {
            status,
            previous_secret,
            new_secret,
        })
    }

    pub fn reset_to_device_identity(&self, data_dir: &Path) {
        *self
            .active_user_id
            .write()
            .unwrap_or_else(PoisonError::into_inner) = None;
        self.needs_key_backup.store(false, Ordering::Release);
        let legacy_path = identity_file_path(data_dir, None);
        if let Ok((_, keys)) = read_persisted_identity_file(&legacy_path) {
            let mut guard = self.keys.write().unwrap_or_else(PoisonError::into_inner);
            *guard = keys;
        }
    }

    fn derive_shared_key_with_info(
        secret_key: &StaticSecret,
        peer_public_key_b64: &str,
        info: &[u8],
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
        let shared = secret_key.diffie_hellman(&peer_pub);
        if !shared.was_contributory() {
            return Err(AppError::Crypto {
                reason: "Khóa công khai X25519 của đối phương không hợp lệ (non-contributory)"
                    .to_string(),
            });
        }
        let hkdf = Hkdf::<Sha256>::new(Some(HKDF_SALT), shared.as_bytes());
        let mut derived = [0_u8; CHACHA_KEY_LEN];
        hkdf.expand(info, &mut derived)
            .map_err(|_| AppError::Crypto {
                reason: "HKDF-SHA256 expansion failed".to_string(),
            })?;
        Ok(derived)
    }

    pub fn derive_shared_key_with_secret(
        secret_key: &StaticSecret,
        peer_public_key_b64: &str,
    ) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
        Self::derive_shared_key_with_info(secret_key, peer_public_key_b64, HKDF_INFO)
    }

    pub fn derive_shared_file_key_with_secret(
        secret_key: &StaticSecret,
        peer_public_key_b64: &str,
    ) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
        Self::derive_shared_key_with_info(secret_key, peer_public_key_b64, HKDF_FILE_INFO)
    }

    pub fn derive_shared_key(
        &self,
        peer_public_key_b64: &str,
    ) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
        let guard = self.read_keys();
        Self::derive_shared_key_with_secret(&guard.secret_key, peer_public_key_b64)
    }

    pub fn derive_shared_file_key(
        &self,
        peer_public_key_b64: &str,
    ) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
        let guard = self.read_keys();
        Self::derive_shared_file_key_with_secret(&guard.secret_key, peer_public_key_b64)
    }

    pub fn encrypt_e2ee_text(
        &self,
        peer_public_key_b64: &str,
        plaintext: &str,
    ) -> Result<EncryptedPayloadDto, AppError> {
        let mut shared_key = self.derive_shared_key(peer_public_key_b64)?;
        let cipher = ChaCha20Poly1305::new((&shared_key).into());

        let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
        OsRng.fill_bytes(&mut nonce_bytes);
        let nonce = Nonce::from_slice(&nonce_bytes);

        let encrypt_res = cipher.encrypt(
            nonce,
            Payload {
                msg: plaintext.as_bytes(),
                aad: TEXT_E2EE_AAD,
            },
        );
        zeroize_buf(&mut shared_key);
        let ciphertext = encrypt_res.map_err(|_| AppError::Crypto {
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

        let (active_secret, prev_secrets, my_pk) = {
            let guard = self.read_keys();
            let active = StaticSecret::from(guard.secret_key.to_bytes());
            let prev: Vec<StaticSecret> = guard
                .previous_secrets
                .iter()
                .map(|s| StaticSecret::from(s.to_bytes()))
                .collect();
            (active, prev, guard.public_key_b64.clone())
        };

        let nonce = Nonce::from_slice(&nonce_arr);
        for secret in std::iter::once(&active_secret).chain(prev_secrets.iter()) {
            let mut shared_key = Self::derive_shared_key_with_secret(secret, peer_public_key_b64)?;
            let cipher = ChaCha20Poly1305::new((&shared_key).into());
            // Prefer v2 AAD-authenticated ciphertext, fallback to legacy v1 (empty AAD) for old messages.
            let decrypted = cipher
                .decrypt(
                    nonce,
                    Payload {
                        msg: ciphertext.as_ref(),
                        aad: TEXT_E2EE_AAD,
                    },
                )
                .or_else(|_| cipher.decrypt(nonce, ciphertext.as_ref()));
            zeroize_buf(&mut shared_key);
            if let Ok(plaintext) = decrypted {
                return String::from_utf8(plaintext).map_err(|_| AppError::Crypto {
                    reason: "Decrypted payload is not valid UTF-8".to_string(),
                });
            }
        }

        let my_pk_prefix: String = my_pk.chars().take(10).collect();
        let peer_pk_prefix: String = peer_public_key_b64.trim().chars().take(10).collect();
        tracing::warn!(
            my_pk_prefix = %my_pk_prefix,
            peer_pk_prefix = %peer_pk_prefix,
            ring_len = prev_secrets.len(),
            ciphertext_len = ciphertext.len(),
            nonce_len = CHACHA_NONCE_LEN,
            "ChaCha20-Poly1305 authentication failed during E2EE decrypt"
        );
        Err(AppError::Crypto {
            reason: format!(
                "ChaCha20-Poly1305 authentication failed (my_pk={my_pk_prefix}..., peer_pk={peer_pk_prefix}..., ct_len={})",
                ciphertext.len()
            ),
        })
    }

    /// Encrypts binary attachment bytes using X25519 ECDH + HKDF-SHA256 (`HKDF_FILE_INFO`) + ChaCha20-Poly1305 with AAD.
    /// Envelope layout: `b"SLE2EE3\0" (8B) || nonce (12B) || ciphertext`.
    pub fn encrypt_e2ee_bytes(
        &self,
        peer_public_key_b64: &str,
        plaintext: &[u8],
    ) -> Result<Vec<u8>, AppError> {
        let mut shared_key = self.derive_shared_file_key(peer_public_key_b64)?;
        let cipher = ChaCha20Poly1305::new((&shared_key).into());
        let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
        OsRng.fill_bytes(&mut nonce_bytes);
        let encrypt_res = cipher.encrypt(
            Nonce::from_slice(&nonce_bytes),
            Payload {
                msg: plaintext,
                aad: CHAT_FILE_MAGIC_PEER_V2,
            },
        );
        zeroize_buf(&mut shared_key);
        let ciphertext = encrypt_res.map_err(|_| AppError::Crypto {
            reason: "ChaCha20-Poly1305 file encryption failed".to_string(),
        })?;
        let mut out = Vec::with_capacity(
            CHAT_FILE_MAGIC_PEER_V2.len() + CHACHA_NONCE_LEN + ciphertext.len(),
        );
        out.extend_from_slice(CHAT_FILE_MAGIC_PEER_V2);
        out.extend_from_slice(&nonce_bytes);
        out.extend_from_slice(&ciphertext);
        Ok(out)
    }

    /// Decrypts a binary attachment encrypted with [`Self::encrypt_e2ee_bytes`] using the active
    /// key and historical key ring. Supports v2 (`SLE2EE3\0` with `HKDF_FILE_INFO` + AAD) and
    /// legacy v1 (`SLE2EE1\0` with `HKDF_INFO`, empty AAD). Fails closed when magic header is missing.
    pub fn decrypt_e2ee_bytes(
        &self,
        peer_public_key_b64: &str,
        encrypted_blob: &[u8],
    ) -> Result<Vec<u8>, AppError> {
        let (is_v2, magic_len) = if encrypted_blob.starts_with(CHAT_FILE_MAGIC_PEER_V2) {
            (true, CHAT_FILE_MAGIC_PEER_V2.len())
        } else if encrypted_blob.starts_with(CHAT_FILE_MAGIC_PEER) {
            (false, CHAT_FILE_MAGIC_PEER.len())
        } else {
            return Err(AppError::Crypto {
                reason: "Tệp E2EE đính kèm thiếu hoặc sai magic header (fail-closed)".to_string(),
            });
        };
        let header_len = magic_len + CHACHA_NONCE_LEN;
        if encrypted_blob.len() <= header_len {
            return Err(AppError::Crypto {
                reason: "Tệp E2EE đính kèm bị hỏng (thiếu nonce/ciphertext)".to_string(),
            });
        }
        let nonce_bytes = &encrypted_blob[magic_len..header_len];
        let ciphertext = &encrypted_blob[header_len..];

        let (active_secret, prev_secrets) = {
            let guard = self.read_keys();
            let active = StaticSecret::from(guard.secret_key.to_bytes());
            let prev: Vec<StaticSecret> = guard
                .previous_secrets
                .iter()
                .map(|s| StaticSecret::from(s.to_bytes()))
                .collect();
            (active, prev)
        };

        let nonce = Nonce::from_slice(nonce_bytes);
        for secret in std::iter::once(&active_secret).chain(prev_secrets.iter()) {
            let mut shared_key = if is_v2 {
                Self::derive_shared_file_key_with_secret(secret, peer_public_key_b64)?
            } else {
                Self::derive_shared_key_with_secret(secret, peer_public_key_b64)?
            };
            let cipher = ChaCha20Poly1305::new((&shared_key).into());
            let decrypted = if is_v2 {
                cipher.decrypt(
                    nonce,
                    Payload {
                        msg: ciphertext,
                        aad: CHAT_FILE_MAGIC_PEER_V2,
                    },
                )
            } else {
                cipher.decrypt(nonce, ciphertext)
            };
            zeroize_buf(&mut shared_key);
            if let Ok(plaintext) = decrypted {
                return Ok(plaintext);
            }
        }

        Err(AppError::Crypto {
            reason: "Không thể giải mã tệp đính kèm E2EE (khóa không khớp)".to_string(),
        })
    }

    /// Encrypts binary attachment bytes using an ephemeral X25519 ECDH exchange + ChaCha20-Poly1305 with AAD.
    /// Returns `(encrypted_blob, eph_secret_b64)` where `eph_secret_b64` is carried out-of-band
    /// inside the E2EE message envelope (e.g. URL `#k=` fragment, never sent to the HTTP server).
    /// Envelope layout: `b"SLE2EE4\0" (8B) || eph_pub_b (32B) || nonce (12B) || ciphertext`.
    pub fn encrypt_ephemeral_e2ee_bytes(plaintext: &[u8]) -> Result<(Vec<u8>, String), AppError> {
        let eph_secret_a = StaticSecret::from(generate_random_secret_bytes());
        let eph_secret_b = StaticSecret::from(generate_random_secret_bytes());
        let eph_pub_b = PublicKey::from(&eph_secret_b);
        let shared = eph_secret_a.diffie_hellman(&eph_pub_b);
        if !shared.was_contributory() {
            return Err(AppError::Crypto {
                reason: "Khóa trao đổi X25519 tạm thời không hợp lệ (non-contributory)".to_string(),
            });
        }
        let hkdf = Hkdf::<Sha256>::new(Some(HKDF_SALT), shared.as_bytes());
        let mut derived = [0_u8; CHACHA_KEY_LEN];
        hkdf.expand(HKDF_FILE_INFO, &mut derived)
            .map_err(|_| AppError::Crypto {
                reason: "HKDF-SHA256 expansion failed for ephemeral file key".to_string(),
            })?;

        let mut aad = Vec::with_capacity(CHAT_FILE_MAGIC_EPH_V2.len() + X25519_KEY_LEN);
        aad.extend_from_slice(CHAT_FILE_MAGIC_EPH_V2);
        aad.extend_from_slice(eph_pub_b.as_bytes());

        let cipher = ChaCha20Poly1305::new((&derived).into());
        let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
        OsRng.fill_bytes(&mut nonce_bytes);
        let encrypt_res = cipher.encrypt(
            Nonce::from_slice(&nonce_bytes),
            Payload {
                msg: plaintext,
                aad: &aad,
            },
        );
        zeroize_buf(&mut derived);
        let ciphertext = encrypt_res.map_err(|_| AppError::Crypto {
            reason: "ChaCha20-Poly1305 ephemeral file encryption failed".to_string(),
        })?;

        let mut out = Vec::with_capacity(
            CHAT_FILE_MAGIC_EPH_V2.len() + X25519_KEY_LEN + CHACHA_NONCE_LEN + ciphertext.len(),
        );
        out.extend_from_slice(CHAT_FILE_MAGIC_EPH_V2);
        out.extend_from_slice(eph_pub_b.as_bytes());
        out.extend_from_slice(&nonce_bytes);
        out.extend_from_slice(&ciphertext);
        let mut secret_bytes = eph_secret_a.to_bytes();
        let secret_b64 = BASE64_STANDARD.encode(secret_bytes);
        zeroize_buf(&mut secret_bytes);
        Ok((out, secret_b64))
    }

    pub fn decrypt_ephemeral_e2ee_bytes(
        eph_secret_b64: &str,
        encrypted_blob: &[u8],
    ) -> Result<Vec<u8>, AppError> {
        let (is_v2, magic_len) = if encrypted_blob.starts_with(CHAT_FILE_MAGIC_EPH_V2) {
            (true, CHAT_FILE_MAGIC_EPH_V2.len())
        } else if encrypted_blob.starts_with(CHAT_FILE_MAGIC_EPH) {
            (false, CHAT_FILE_MAGIC_EPH.len())
        } else {
            return Err(AppError::Crypto {
                reason: "Tệp E2EE đính kèm thiếu hoặc sai magic header ephemeral (fail-closed)"
                    .to_string(),
            });
        };
        let header_len = magic_len + X25519_KEY_LEN + CHACHA_NONCE_LEN;
        if encrypted_blob.len() <= header_len {
            return Err(AppError::Crypto {
                reason: "Tệp E2EE đính kèm bị hỏng (thiếu header ephemeral)".to_string(),
            });
        }
        let mut secret_arr = decode_x25519_secret_b64(eph_secret_b64)?;
        let eph_secret_a = StaticSecret::from(secret_arr);
        zeroize_buf(&mut secret_arr);
        let pub_start = magic_len;
        let pub_end = pub_start + X25519_KEY_LEN;
        let mut pub_arr = [0_u8; X25519_KEY_LEN];
        pub_arr.copy_from_slice(&encrypted_blob[pub_start..pub_end]);
        let eph_pub_b = PublicKey::from(pub_arr);

        let shared = eph_secret_a.diffie_hellman(&eph_pub_b);
        if !shared.was_contributory() {
            return Err(AppError::Crypto {
                reason: "Khóa công khai X25519 tạm thời không hợp lệ (non-contributory)".to_string(),
            });
        }
        let hkdf = Hkdf::<Sha256>::new(Some(HKDF_SALT), shared.as_bytes());
        let mut derived = [0_u8; CHACHA_KEY_LEN];
        hkdf.expand(HKDF_FILE_INFO, &mut derived)
            .map_err(|_| AppError::Crypto {
                reason: "HKDF-SHA256 expansion failed for ephemeral file decrypt".to_string(),
            })?;

        let nonce_bytes = &encrypted_blob[pub_end..header_len];
        let ciphertext = &encrypted_blob[header_len..];
        let cipher = ChaCha20Poly1305::new((&derived).into());
        let decrypt_res = if is_v2 {
            let mut aad = Vec::with_capacity(CHAT_FILE_MAGIC_EPH_V2.len() + X25519_KEY_LEN);
            aad.extend_from_slice(CHAT_FILE_MAGIC_EPH_V2);
            aad.extend_from_slice(eph_pub_b.as_bytes());
            cipher.decrypt(
                Nonce::from_slice(nonce_bytes),
                Payload {
                    msg: ciphertext,
                    aad: &aad,
                },
            )
        } else {
            cipher.decrypt(Nonce::from_slice(nonce_bytes), ciphertext)
        };
        zeroize_buf(&mut derived);
        decrypt_res.map_err(|_| AppError::Crypto {
            reason: "Không thể giải mã tệp đính kèm E2EE (xác thực ChaCha20-Poly1305 thất bại)"
                .to_string(),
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
        let active_uid = self.active_user_id();
        let user_path = identity_file_path(data_dir, active_uid.as_deref());
        let target_path = if user_path.exists() {
            user_path
        } else {
            identity_file_path(data_dir, None)
        };
        let raw = if target_path.exists() {
            fs::read_to_string(&target_path).map_err(|err| AppError::Storage {
                reason: format!("Không thể đọc khóa E2EE trên thiết bị: {err}"),
            })?
        } else {
            let persisted = self.read_keys().to_persisted(&self.device_id);
            serde_json::to_string_pretty(&persisted).map_err(|err| AppError::Storage {
                reason: format!("Không thể đóng gói khóa E2EE: {err}"),
            })?
        };
        Ok(BASE64_STANDARD.encode(raw.as_bytes()))
    }

    /// Restores an X25519 identity from a backup, persists it atomically to the active account's
    /// `identity_{user_id}.json` (or `identity.json` if unauthenticated) while preserving previous
    /// keys in `previous_private_keys_b64`, and hot-swaps the in-RAM keypair in the same critical
    /// section.
    pub(crate) fn import_key_backup(
        &self,
        data_dir: &Path,
        backup_b64: &str,
    ) -> Result<ImportedIdentity, AppError> {
        let trimmed = backup_b64.trim();
        let mut decoded_bytes = BASE64_STANDARD
            .decode(trimmed)
            .map_err(|err| AppError::Crypto {
                reason: format!("Mã dự phòng không hợp lệ: {err}"),
            })?;

        let (mut private_key_b64, backup_prev_b64s) = if decoded_bytes.len() == X25519_KEY_LEN {
            let b64 = BASE64_STANDARD.encode(&decoded_bytes);
            zeroize_buf(&mut decoded_bytes);
            (b64, Vec::new())
        } else {
            let json_str = match String::from_utf8(decoded_bytes) {
                Ok(s) => s,
                Err(err) => {
                    let mut bad = err.into_bytes();
                    zeroize_buf(&mut bad);
                    return Err(AppError::Crypto {
                        reason: "Mã dự phòng không đúng định dạng".to_string(),
                    });
                }
            };
            let parsed_res = serde_json::from_str::<PersistedIdentity>(&json_str);
            let mut json_bytes = json_str.into_bytes();
            zeroize_buf(&mut json_bytes);
            let parsed = parsed_res.map_err(|err| AppError::Crypto {
                reason: format!("Cấu trúc bản sao lưu khóa không hợp lệ: {err}"),
            })?;
            (parsed.private_key_b64, parsed.previous_private_keys_b64)
        };

        let key_arr_res = decode_x25519_secret_b64(&private_key_b64);
        let mut pk_bytes = std::mem::take(&mut private_key_b64).into_bytes();
        zeroize_buf(&mut pk_bytes);
        let key_arr = key_arr_res?;

        let active_uid = self.active_user_id();
        let target_path = identity_file_path(data_dir, active_uid.as_deref());

        let mut guard = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        let previous_secret = guard.secret_key.to_bytes();

        let mut new_ring = Vec::new();
        append_unique_secret(&mut new_ring, previous_secret, &key_arr);
        for s in &guard.previous_secrets {
            append_unique_secret(&mut new_ring, s.to_bytes(), &key_arr);
        }
        for prev_b64 in &backup_prev_b64s {
            if let Ok(mut prev_arr) = decode_x25519_secret_b64(prev_b64) {
                append_unique_secret(&mut new_ring, prev_arr, &key_arr);
                zeroize_buf(&mut prev_arr);
            }
        }

        let new_keys = IdentityKeys::from_secret_and_history(StaticSecret::from(key_arr), new_ring);
        let public_key_b64 = new_keys.public_key_b64.clone();
        let persisted = new_keys.to_persisted(&self.device_id);

        persist_identity_atomic_to(&target_path, &persisted)?;
        *guard = new_keys;
        drop(guard);

        self.needs_key_backup.store(false, Ordering::Release);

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
        let target_old_pub = target.public_key_b64();

        // Encrypt a message to target's old key before backup import
        let enc_old = peer
            .encrypt_e2ee_text(&target_old_pub, "tin cũ trước khi import")
            .expect("peer encrypt old");

        let backup = source.export_key_backup(&dir_a).expect("export");
        let outcome = target.import_key_backup(&dir_b, &backup).expect("import");

        // RAM updated immediately (no restart): same public key, can decrypt for both source key and old key via ring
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

        let plain_old = target
            .decrypt_e2ee_text(
                &peer.public_key_b64(),
                &enc_old.ciphertext_b64,
                &enc_old.nonce_b64,
            )
            .expect("decrypt old message via key ring");
        assert_eq!(plain_old, "tin cũ trước khi import");

        // Disk persisted: reload == restart; device_id of the target device is preserved
        let reloaded = IdentityKeyPair::load_or_create(&dir_b).expect("reload");
        assert_eq!(reloaded.public_key_b64(), source.public_key_b64());
        assert_eq!(reloaded.device_id, target_device);

        let _ = fs::remove_dir_all(dir_a);
        let _ = fs::remove_dir_all(dir_b);
        let _ = fs::remove_dir_all(dir_peer);
    }

    #[test]
    fn per_user_identity_isolation_and_needs_backup_flag() {
        let dir = std::env::temp_dir().join(format!("sl_per_user_{}", Uuid::new_v4()));
        let uid_a = Uuid::new_v4().to_string();
        let uid_b = Uuid::new_v4().to_string();

        let id = IdentityKeyPair::load_or_create(&dir).expect("init");
        let legacy_pk = id.public_key_b64();

        // User A matches legacy key -> migrates cleanly to identity_{uid_a}.json
        let res_a = id
            .switch_or_reconcile_for_user(&dir, &uid_a, &legacy_pk)
            .expect("reconcile A");
        assert_eq!(res_a.status, ReconcileIdentityStatus::MigratedFromLegacy);
        assert!(!id.needs_key_backup());
        assert!(dir.join(format!("identity_{uid_a}.json")).exists());

        // User B logs in on the same device with an existing server key that local doesn't have
        let dir_remote = std::env::temp_dir().join(format!("sl_remote_b_{}", Uuid::new_v4()));
        let remote_b = IdentityKeyPair::load_or_create(&dir_remote).expect("remote B");
        let res_b = id
            .switch_or_reconcile_for_user(&dir, &uid_b, &remote_b.public_key_b64())
            .expect("reconcile B");
        assert_eq!(res_b.status, ReconcileIdentityStatus::NeedsKeyBackup);
        assert!(id.needs_key_backup());
        assert!(dir.join(format!("identity_{uid_b}.json")).exists());
        // User A's identity file remains untouched
        assert!(dir.join(format!("identity_{uid_a}.json")).exists());

        let _ = fs::remove_dir_all(dir);
        let _ = fs::remove_dir_all(dir_remote);
    }

    #[test]
    fn e2ee_chat_attachment_peer_and_ephemeral_roundtrip() {
        let dir_a = std::env::temp_dir().join(format!("sl_file_a_{}", Uuid::new_v4()));
        let dir_b = std::env::temp_dir().join(format!("sl_file_b_{}", Uuid::new_v4()));
        let alice = IdentityKeyPair::load_or_create(&dir_a).expect("alice");
        let bob = IdentityKeyPair::load_or_create(&dir_b).expect("bob");
        let payload = b"PDF-binary-content-\x00\x01\x02\xff-SoulLink";

        // 1. Peer X25519 + ChaCha20-Poly1305 (v2 with HKDF_FILE_INFO + AAD)
        let enc_peer = alice
            .encrypt_e2ee_bytes(&bob.public_key_b64(), payload)
            .expect("peer encrypt bytes");
        assert!(enc_peer.starts_with(CHAT_FILE_MAGIC_PEER_V2));
        assert_ne!(&enc_peer[..], payload);
        let dec_peer = bob
            .decrypt_e2ee_bytes(&alice.public_key_b64(), &enc_peer)
            .expect("peer decrypt bytes");
        assert_eq!(dec_peer.as_slice(), payload);

        // Tamper detection
        let mut tampered = enc_peer.clone();
        let last = tampered.len() - 1;
        tampered[last] ^= 0x55;
        assert!(bob.decrypt_e2ee_bytes(&alice.public_key_b64(), &tampered).is_err());

        // 2. Ephemeral X25519 + ChaCha20-Poly1305 (v2 with AAD)
        let (enc_eph, eph_sec) =
            IdentityKeyPair::encrypt_ephemeral_e2ee_bytes(payload).expect("eph encrypt");
        assert!(enc_eph.starts_with(CHAT_FILE_MAGIC_EPH_V2));
        let dec_eph = IdentityKeyPair::decrypt_ephemeral_e2ee_bytes(&eph_sec, &enc_eph)
            .expect("eph decrypt");
        assert_eq!(dec_eph.as_slice(), payload);

        // 3. Legacy v1 fallback still decrypts old SLE2EE1\0 blobs
        let v1_key = alice.derive_shared_key(&bob.public_key_b64()).expect("v1 key");
        let v1_nonce = [7_u8; CHACHA_NONCE_LEN];
        let v1_ct = ChaCha20Poly1305::new((&v1_key).into())
            .encrypt(Nonce::from_slice(&v1_nonce), payload.as_slice())
            .expect("v1 encrypt");
        let mut v1_blob = Vec::with_capacity(CHAT_FILE_MAGIC_PEER.len() + CHACHA_NONCE_LEN + v1_ct.len());
        v1_blob.extend_from_slice(CHAT_FILE_MAGIC_PEER);
        v1_blob.extend_from_slice(&v1_nonce);
        v1_blob.extend_from_slice(&v1_ct);
        assert_eq!(
            bob.decrypt_e2ee_bytes(&alice.public_key_b64(), &v1_blob)
                .expect("v1 fallback decrypt")
                .as_slice(),
            payload
        );

        // 4. Missing magic header MUST fail closed
        assert!(bob.decrypt_e2ee_bytes(&alice.public_key_b64(), payload).is_err());
        assert!(IdentityKeyPair::decrypt_ephemeral_e2ee_bytes(&eph_sec, payload).is_err());

        let _ = fs::remove_dir_all(dir_a);
        let _ = fs::remove_dir_all(dir_b);
    }

    #[test]
    fn pin_6_digits_key_backup_encrypt_decrypt_roundtrip_and_wrong_pin() {
        let mut private_key = [0_u8; X25519_KEY_LEN];
        OsRng.fill_bytes(&mut private_key);

        let payload = encrypt_private_key_backup(private_key.to_vec(), "123456".to_string())
            .expect("encrypt backup");
        assert_eq!(payload.version, 1);
        assert!(!payload.ciphertext.is_empty());
        assert!(!payload.nonce.is_empty());
        assert!(!payload.salt.is_empty());

        let decrypted =
            decrypt_private_key_backup(payload.clone(), "123456".to_string()).expect("decrypt");
        assert_eq!(decrypted, private_key);

        // Wrong PIN must fail AEAD auth tag
        let wrong_pin = decrypt_private_key_backup(payload.clone(), "654321".to_string());
        assert!(matches!(wrong_pin, Err(BackupError::WrongPinOrCorrupted)));

        // Non-6-digit PIN must fail validation
        let bad_fmt = encrypt_private_key_backup(private_key.to_vec(), "12ab56".to_string());
        assert!(matches!(bad_fmt, Err(BackupError::InvalidPinFormat)));
    }
}
