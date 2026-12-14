use std::{
    fs,
    path::{Path, PathBuf},
    sync::RwLock,
};

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chrono::{DateTime, Utc};
use rand::rngs::OsRng;
use serde::{Deserialize, Serialize};
use shared_types::{AuthResponse, UserProfile};
use crate::device_profiler::{DeviceOptimizationConfig, VerifyKeyResponse};
use thiserror::Error;
use uuid::Uuid;
use x25519_dalek::{PublicKey, StaticSecret};

const IDENTITY_FILE_NAME: &str = "identity.json";
const SESSION_FILE_NAME: &str = "session.json";
const X25519_KEY_LEN: usize = 32;

#[derive(Debug, Error)]
pub enum IdentityError {
    #[error("storage I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("serialization error: {0}")]
    Serde(#[from] serde_json::Error),

    #[error("corrupted identity file: {0}")]
    Corrupted(String),

    #[error("session lock poisoned")]
    LockPoisoned,
}

#[derive(Serialize, Deserialize)]
struct PersistedIdentity {
    device_id: String,
    private_key_x25519_b64: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExportedIdentityBundle {
    pub device_id: String,
    pub public_key_x25519: String,
    pub private_key_x25519: String,
}

struct IdentityData {
    device_id: String,
    private_key: StaticSecret,
    public_key_b64: String,
}

pub struct CryptoIdentity {
    data_dir: PathBuf,
    inner: RwLock<IdentityData>,
}

impl CryptoIdentity {
    pub fn load_or_generate(data_dir: &Path) -> Result<Self, IdentityError> {
        fs::create_dir_all(data_dir)?;
        let identity_path = data_dir.join(IDENTITY_FILE_NAME);

        let data = if identity_path.exists() {
            let raw = fs::read_to_string(&identity_path)?;
            let persisted: PersistedIdentity = serde_json::from_str(&raw)?;
            let decoded = BASE64_STANDARD
                .decode(persisted.private_key_x25519_b64.trim())
                .map_err(|_| IdentityError::Corrupted("invalid base64 private key".to_string()))?;

            let key_bytes: [u8; X25519_KEY_LEN] = decoded.try_into().map_err(|_| {
                IdentityError::Corrupted("X25519 private key must be 32 bytes".to_string())
            })?;

            if persisted.device_id.trim().is_empty() {
                return Err(IdentityError::Corrupted("empty device_id".to_string()));
            }

            let private_key = StaticSecret::from(key_bytes);
            let public_key = PublicKey::from(&private_key);
            let public_key_b64 = BASE64_STANDARD.encode(public_key.as_bytes());

            IdentityData {
                device_id: persisted.device_id,
                private_key,
                public_key_b64,
            }
        } else {
            let device_id = Uuid::new_v4().to_string();
            let private_key = StaticSecret::random_from_rng(OsRng);
            let public_key = PublicKey::from(&private_key);
            let public_key_b64 = BASE64_STANDARD.encode(public_key.as_bytes());

            let persisted = PersistedIdentity {
                device_id: device_id.clone(),
                private_key_x25519_b64: BASE64_STANDARD.encode(private_key.to_bytes()),
            };

            let json_bytes = serde_json::to_vec_pretty(&persisted)?;
            write_private_file(&identity_path, &json_bytes)?;

            IdentityData {
                device_id,
                private_key,
                public_key_b64,
            }
        };

        Ok(Self {
            data_dir: data_dir.to_path_buf(),
            inner: RwLock::new(data),
        })
    }

    /// Generates an ephemeral in-memory X25519 identity (used in unit tests).
    #[cfg(test)]
    pub fn generate_ephemeral() -> Self {
        let device_id = Uuid::new_v4().to_string();
        let private_key = StaticSecret::random_from_rng(OsRng);
        let public_key = PublicKey::from(&private_key);
        let public_key_b64 = BASE64_STANDARD.encode(public_key.as_bytes());
        Self {
            data_dir: PathBuf::new(),
            inner: RwLock::new(IdentityData {
                device_id,
                private_key,
                public_key_b64,
            }),
        }
    }

    pub fn device_id(&self) -> String {
        self.inner
            .read()
            .map(|g| g.device_id.clone())
            .unwrap_or_default()
    }

    /// Returns only the Base64-encoded 32-byte X25519 public key.
    /// The private key remains strictly isolated inside Rust memory/local storage.
    pub fn public_key_x25519_b64(&self) -> String {
        self.inner
            .read()
            .map(|g| g.public_key_b64.clone())
            .unwrap_or_default()
    }

    /// Derives an X25519 shared secret with a peer's 32-byte public key (for E2EE modules).
    pub fn diffie_hellman_shared(&self, peer_public_key: [u8; X25519_KEY_LEN]) -> [u8; 32] {
        let peer = PublicKey::from(peer_public_key);
        if let Ok(guard) = self.inner.read() {
            *guard.private_key.diffie_hellman(&peer).as_bytes()
        } else {
            [0_u8; 32]
        }
    }

    /// Exports the full keypair bundle for backup purposes.
    pub fn export_identity_bundle(&self) -> Result<ExportedIdentityBundle, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        Ok(ExportedIdentityBundle {
            device_id: guard.device_id.clone(),
            public_key_x25519: guard.public_key_b64.clone(),
            private_key_x25519: BASE64_STANDARD.encode(guard.private_key.to_bytes()),
        })
    }

    /// Restores / imports an identity keypair from private key base64.
    pub fn restore_identity(
        &self,
        private_key_b64: &str,
        custom_device_id: Option<String>,
    ) -> Result<ExportedIdentityBundle, IdentityError> {
        let decoded = BASE64_STANDARD
            .decode(private_key_b64.trim())
            .map_err(|_| IdentityError::Corrupted("Mã khóa riêng tư Base64 không hợp lệ".to_string()))?;

        let key_bytes: [u8; X25519_KEY_LEN] = decoded.try_into().map_err(|_| {
            IdentityError::Corrupted("Khóa X25519 phải có độ dài đúng 32 bytes (256-bit)".to_string())
        })?;

        let private_key = StaticSecret::from(key_bytes);
        let public_key = PublicKey::from(&private_key);
        let public_key_b64 = BASE64_STANDARD.encode(public_key.as_bytes());

        let mut guard = self.inner.write().map_err(|_| IdentityError::LockPoisoned)?;
        let device_id = custom_device_id
            .filter(|d| !d.trim().is_empty())
            .unwrap_or_else(|| guard.device_id.clone());

        let persisted = PersistedIdentity {
            device_id: device_id.clone(),
            private_key_x25519_b64: BASE64_STANDARD.encode(private_key.to_bytes()),
        };

        let identity_path = self.data_dir.join(IDENTITY_FILE_NAME);
        let json_bytes = serde_json::to_vec_pretty(&persisted)?;
        write_private_file(&identity_path, &json_bytes)?;

        *guard = IdentityData {
            device_id: device_id.clone(),
            private_key,
            public_key_b64: public_key_b64.clone(),
        };

        Ok(ExportedIdentityBundle {
            device_id,
            public_key_x25519: public_key_b64,
            private_key_x25519: private_key_b64.trim().to_string(),
        })
    }
}

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
struct PersistedSession {
    gate_token: Option<String>,
    gate_expires_at: Option<DateTime<Utc>>,
    access_token: Option<String>,
    refresh_token: Option<String>,
    access_expires_at: Option<DateTime<Utc>>,
    refresh_expires_at: Option<DateTime<Utc>>,
    user: Option<UserProfile>,
    #[serde(default)]
    optimization: Option<DeviceOptimizationConfig>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ClientSessionStage {
    Gate,
    Auth,
    Main,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClientSessionSnapshot {
    pub stage: ClientSessionStage,
    pub device_id: String,
    pub public_key_x25519: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub user: Option<UserProfile>,
    pub optimization: DeviceOptimizationConfig,
    pub api_base_url: String,
}

pub struct SessionStore {
    path: PathBuf,
    inner: RwLock<PersistedSession>,
}

impl SessionStore {
    pub fn load_or_default(data_dir: &Path) -> Result<Self, IdentityError> {
        fs::create_dir_all(data_dir)?;
        let path = data_dir.join(SESSION_FILE_NAME);

        let session = if path.exists() {
            fs::read_to_string(&path)
                .ok()
                .and_then(|raw| serde_json::from_str::<PersistedSession>(&raw).ok())
                .unwrap_or_default()
        } else {
            PersistedSession::default()
        };

        Ok(Self {
            path,
            inner: RwLock::new(session),
        })
    }

    pub fn saved_optimization(&self) -> Option<DeviceOptimizationConfig> {
        self.inner
            .read()
            .ok()
            .and_then(|guard| guard.optimization.clone())
    }

    pub fn snapshot(
        &self,
        identity: &CryptoIdentity,
        fallback_optimization: DeviceOptimizationConfig,
        api_base_url: String,
    ) -> Result<ClientSessionSnapshot, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        let now = Utc::now();

        let has_valid_access =
            guard.access_token.is_some() && guard.access_expires_at.is_some_and(|exp| exp > now);
        let has_valid_refresh =
            guard.refresh_token.is_some() && guard.refresh_expires_at.is_some_and(|exp| exp > now);
        let has_valid_auth = guard.user.is_some() && (has_valid_access || has_valid_refresh);

        let has_valid_gate =
            guard.gate_token.is_some() && guard.gate_expires_at.is_some_and(|exp| exp > now);

        let stage = if has_valid_auth {
            ClientSessionStage::Main
        } else if has_valid_gate {
            ClientSessionStage::Auth
        } else {
            ClientSessionStage::Gate
        };

        Ok(ClientSessionSnapshot {
            stage,
            device_id: identity.device_id().to_string(),
            public_key_x25519: identity.public_key_x25519_b64(),
            user: if has_valid_auth {
                guard.user.clone()
            } else {
                None
            },
            optimization: guard.optimization.clone().unwrap_or(fallback_optimization),
            api_base_url,
        })
    }

    pub fn active_gate_token(&self) -> Result<Option<String>, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        let now = Utc::now();

        if guard.gate_expires_at.is_some_and(|exp| exp > now) {
            Ok(guard.gate_token.clone())
        } else {
            Ok(None)
        }
    }

    pub fn active_access_token(&self) -> Result<Option<String>, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        let now = Utc::now();

        if guard.access_expires_at.is_some_and(|exp| exp > now) {
            Ok(guard.access_token.clone())
        } else {
            Ok(None)
        }
    }

    pub fn active_refresh_token(&self) -> Result<Option<String>, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        let now = Utc::now();

        if guard.refresh_expires_at.is_some_and(|exp| exp > now) {
            Ok(guard.refresh_token.clone())
        } else {
            Ok(None)
        }
    }

    pub fn current_user_id(&self) -> Result<Option<Uuid>, IdentityError> {
        let guard = self.inner.read().map_err(|_| IdentityError::LockPoisoned)?;
        Ok(guard.user.as_ref().map(|user| user.id))
    }

    pub fn save_gate(&self, resp: &VerifyKeyResponse) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        guard.gate_token = Some(resp.gate_token.clone());
        guard.gate_expires_at = Some(resp.expires_at);
        guard.optimization = Some(DeviceOptimizationConfig {
            tier: resp.tier,
            max_image_cache_mb: resp.max_image_cache_mb,
            enable_animations: resp.enable_animations,
        });
        self.persist_locked(&guard)
    }

    pub fn save_auth(&self, resp: &AuthResponse) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        guard.access_token = Some(resp.access_token.clone());
        guard.refresh_token = Some(resp.refresh_token.clone());
        guard.access_expires_at = Some(resp.access_expires_at);
        guard.refresh_expires_at = Some(resp.refresh_expires_at);
        guard.user = Some(resp.user.clone());
        self.persist_locked(&guard)
    }

    pub fn update_user_profile(&self, user: UserProfile) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        guard.user = Some(user);
        self.persist_locked(&guard)
    }

    pub fn update_user_public_key(&self, new_key: String) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        if let Some(user) = guard.user.as_mut() {
            user.public_key_x25519 = new_key;
        }
        self.persist_locked(&guard)
    }

    pub fn clear_auth(&self) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        guard.access_token = None;
        guard.refresh_token = None;
        guard.access_expires_at = None;
        guard.refresh_expires_at = None;
        guard.user = None;
        self.persist_locked(&guard)
    }

    pub fn clear_gate(&self) -> Result<(), IdentityError> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| IdentityError::LockPoisoned)?;
        guard.gate_token = None;
        guard.gate_expires_at = None;
        self.persist_locked(&guard)
    }

    fn persist_locked(&self, session: &PersistedSession) -> Result<(), IdentityError> {
        let bytes = serde_json::to_vec_pretty(session)?;
        write_private_file(&self.path, &bytes)
    }
}

fn write_private_file(path: &Path, contents: &[u8]) -> Result<(), IdentityError> {
    let tmp_path = path.with_extension("tmp");
    fs::write(&tmp_path, contents)?;

    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let perms = fs::Permissions::from_mode(0o600);
        fs::set_permissions(&tmp_path, perms)?;
    }

    if path.exists() {
        fs::remove_file(path)?;
    }
    fs::rename(&tmp_path, path)?;
    Ok(())
}
