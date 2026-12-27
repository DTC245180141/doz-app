use std::{
    collections::HashMap,
    fs::OpenOptions,
    io::{Read, Seek, SeekFrom, Write},
    net::{IpAddr, SocketAddr},
    path::{Path, PathBuf},
    sync::{Arc, RwLock},
    time::{Duration, Instant, SystemTime},
};

use argon2::password_hash::rand_core::{OsRng, RngCore};
use sha2::{Digest, Sha256};
use shared_types::AppVersionPolicyResponse;

use crate::error::{AppError, AppResult};

pub const DEFAULT_LATEST_APP_VERSION_CODE: i32 = 56;
pub const DEFAULT_MAX_VERSION_LAG: i32 = 5;
pub const DEFAULT_MIN_SUPPORTED_VERSION_IOS: i32 = 35;
pub const DEFAULT_LATEST_APP_VERSION_CODE_IOS: i32 = 35;
pub const DEFAULT_IOS_ENFORCE_FORCE_UPDATE: bool = false;
pub const DEFAULT_FORCE_UPDATE_MESSAGE: &str = "Phiên bản ứng dụng của bạn đã cũ và không còn được hỗ trợ. Vui lòng cập nhật phiên bản mới nhất để tiếp tục sử dụng.";
pub const DEFAULT_FEED_MAX_AGE_DAYS: i32 = 30;
const VERSION_POLICY_CACHE_TTL: Duration = Duration::from_secs(30);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ClientPlatform {
    Android,
    Ios,
}

impl ClientPlatform {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Android => "android",
            Self::Ios => "ios",
        }
    }
}

fn parse_env_bool(raw: &str) -> bool {
    matches!(
        raw.trim().to_ascii_lowercase().as_str(),
        "1" | "true" | "yes" | "on"
    )
}

fn fatal_config_error(msg: impl Into<String>) -> AppError {
    let message = msg.into();
    eprintln!("FATAL STARTUP ERROR: {message}");
    AppError::Config(message)
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AppVersionPolicy {
    pub latest_version_code: i32,
    pub max_version_lag: i32,
    pub min_supported_version_code: i32,
    pub update_url: String,
    pub force_update_message: String,
    pub latest_version_code_ios: i32,
    pub min_supported_version_code_ios: i32,
    pub ios_enforce_force_update: bool,
}

impl AppVersionPolicy {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        latest_version_code: i32,
        max_version_lag: i32,
        update_url: String,
        force_update_message: String,
        latest_version_code_ios: i32,
        min_supported_version_code_ios: i32,
        ios_enforce_force_update: bool,
    ) -> Self {
        let clamped_lag = max_version_lag.max(0);
        let min_supported_version_code = latest_version_code.saturating_sub(clamped_lag).max(1);
        let min_ios = min_supported_version_code_ios.max(1);
        let latest_ios = latest_version_code_ios.max(min_ios);
        Self {
            latest_version_code,
            max_version_lag: clamped_lag,
            min_supported_version_code,
            update_url,
            force_update_message,
            latest_version_code_ios: latest_ios,
            min_supported_version_code_ios: min_ios,
            ios_enforce_force_update,
        }
    }

    pub fn to_policy_response(&self) -> AppVersionPolicyResponse {
        self.to_policy_response_for_platform(ClientPlatform::Android)
    }

    pub fn to_policy_response_for_platform(
        &self,
        platform: ClientPlatform,
    ) -> AppVersionPolicyResponse {
        match platform {
            ClientPlatform::Android => AppVersionPolicyResponse {
                latest_version_code: self.latest_version_code,
                min_supported_version_code: self.min_supported_version_code,
                update_url: self.update_url.clone(),
                force_update_message: self.force_update_message.clone(),
            },
            ClientPlatform::Ios => AppVersionPolicyResponse {
                latest_version_code: self.latest_version_code_ios,
                min_supported_version_code: self.min_supported_version_code_ios,
                update_url: String::new(),
                force_update_message: self.force_update_message.clone(),
            },
        }
    }
}

#[derive(Debug, Clone)]
struct CachedVersionPolicy {
    policy: AppVersionPolicy,
    refreshed_at: Instant,
    dotenv_modified_at: Option<SystemTime>,
}

#[derive(Debug, Clone)]
pub struct AppConfig {
    pub host: String,
    pub port: u16,
    pub database_url: String,
    pub redis_url: String,
    pub db_max_connections: u32,
    pub hmac_secret: String,
    pub hmac_secret_fingerprint: String,
    pub jwt_secret: String,
    /// Khóa quản trị chính dùng cho nhóm API `/api/admin/*` và Web Dashboard `/admin`
    pub admin_master_key: String,
    /// Đánh dấu khóa vừa được tự động sinh mới trong lần khởi động này để in ra terminal
    pub admin_master_key_was_generated: bool,
    pub upload_dir: PathBuf,
    pub media_music_dir: PathBuf,
    pub music_import_dir: PathBuf,
    pub base_media_url: String,
    pub media_signing_secret: String,
    pub log_filter: String,
    pub turn_urls: Vec<String>,
    pub turn_username: Option<String>,
    pub turn_credential: Option<String>,
    pub turn_auth_secret: Option<String>,
    pub turn_use_dynamic_credentials: bool,
    pub smtp_host: String,
    pub smtp_port: u16,
    pub smtp_user: String,
    pub smtp_pass: String,
    pub smtp_from_name: String,
    pub dotenv_path: PathBuf,
    pub latest_app_version_code: i32,
    pub max_version_lag: i32,
    pub app_update_url: String,
    pub app_force_update_message: String,
    pub latest_app_version_code_ios: i32,
    pub min_supported_version_ios: i32,
    pub ios_enforce_force_update: bool,
    pub feed_max_age_days: i32,
    pub enforce_sensitive_cooldown_on_handle: bool,
    pub sensitive_action_cooldown_days: i64,
    version_policy_cache: Arc<RwLock<CachedVersionPolicy>>,
}

fn workspace_root_dir() -> PathBuf {
    let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
    manifest_dir
        .parent()
        .map(Path::to_path_buf)
        .unwrap_or_else(|| manifest_dir.to_path_buf())
}

/// Xác định đường dẫn file `.env` ở thư mục gốc workspace (ưu tiên `workspace_root/.env`).
fn resolve_dotenv_path() -> PathBuf {
    let workspace_env = workspace_root_dir().join(".env");
    if workspace_env.exists() {
        return workspace_env;
    }
    let crate_env = Path::new(env!("CARGO_MANIFEST_DIR")).join(".env");
    if crate_env.exists() {
        return crate_env;
    }
    workspace_env
}

/// Sinh chuỗi `ADMIN_MASTER_KEY` ngẫu nhiên an toàn bằng `OsRng` (32 byte -> 64 ký tự hex).
fn generate_secure_admin_master_key() -> String {
    let mut bytes = [0_u8; 32];
    OsRng.fill_bytes(&mut bytes);
    format!("slm_{}", hex::encode(bytes))
}

/// Đọc trực tiếp giá trị non-empty cho `target_key` từ file `.env` (tránh trường hợp
/// biến môi trường rỗng trên OS che mất giá trị thật trong `.env`).
fn read_nonempty_key_from_dotenv(env_path: &Path, target_key: &str) -> Option<String> {
    if !env_path.exists() {
        return None;
    }
    let iter = dotenvy::from_path_iter(env_path).ok()?;
    for (k, v) in iter.flatten() {
        if k == target_key {
            let trimmed = v.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    None
}

/// Đọc và parse `.env` bất đồng bộ bằng `tokio::fs` để không block runtime threads.
async fn parse_dotenv_file_async(env_path: &Path) -> HashMap<String, String> {
    let mut map = HashMap::new();
    let Ok(content) = tokio::fs::read_to_string(env_path).await else {
        return map;
    };
    for raw_line in content.lines() {
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let line = line.strip_prefix("export ").map(str::trim).unwrap_or(line);
        let Some((k, v)) = line.split_once('=') else {
            continue;
        };
        let key = k.trim();
        if key.is_empty() {
            continue;
        }
        let mut val = v.trim();
        if (val.starts_with('"') && val.ends_with('"') && val.len() >= 2)
            || (val.starts_with('\'') && val.ends_with('\'') && val.len() >= 2)
        {
            val = &val[1..val.len() - 1];
        } else if let Some((before_comment, _)) = val.split_once(" #") {
            val = before_comment.trim();
        }
        map.insert(key.to_string(), val.to_string());
    }
    map
}

/// Đọc biến `ADMIN_MASTER_KEY` từ môi trường hoặc từ file `env_path`; nếu chưa có thì tự sinh key an toàn
/// và ghi nối vào cuối `env_path` mà không ghi đè các biến cấu hình hiện có.
pub(crate) fn resolve_or_generate_admin_master_key_at(
    env_path: &Path,
) -> AppResult<(String, bool)> {
    if let Ok(raw) = std::env::var("ADMIN_MASTER_KEY") {
        let trimmed = raw.trim();
        if !trimmed.is_empty() {
            return Ok((trimmed.to_string(), false));
        }
    }

    if let Some(val) = read_nonempty_key_from_dotenv(env_path, "ADMIN_MASTER_KEY") {
        return Ok((val, false));
    }

    if let Ok(raw) = std::env::var("ADMIN_SECRET") {
        let trimmed = raw.trim();
        if !trimmed.is_empty() {
            return Ok((trimmed.to_string(), false));
        }
    }

    if let Some(val) = read_nonempty_key_from_dotenv(env_path, "ADMIN_SECRET") {
        return Ok((val, false));
    }

    let generated = generate_secure_admin_master_key();

    // Kiểm tra byte cuối của file `.env` (nếu tồn tại) để đảm bảo luôn xuống dòng trước khi nối thêm
    let needs_leading_newline = if env_path.exists() {
        let mut reader = OpenOptions::new()
            .read(true)
            .open(env_path)
            .map_err(|err| AppError::Config(format!("failed to inspect .env file: {err}")))?;
        let file_len = reader
            .metadata()
            .map_err(|err| AppError::Config(format!("failed to read .env metadata: {err}")))?
            .len();
        if file_len > 0 {
            reader
                .seek(SeekFrom::End(-1))
                .map_err(|err| AppError::Config(format!("failed to seek .env: {err}")))?;
            let mut last_byte = [0_u8; 1];
            reader
                .read_exact(&mut last_byte)
                .map_err(|err| AppError::Config(format!("failed to read .env tail: {err}")))?;
            last_byte[0] != b'\n'
        } else {
            false
        }
    } else {
        false
    };

    let mut writer = OpenOptions::new()
        .create(true)
        .append(true)
        .open(env_path)
        .map_err(|err| {
            AppError::Config(format!(
                "failed to open .env for appending ADMIN_MASTER_KEY: {err}"
            ))
        })?;

    if needs_leading_newline {
        writeln!(writer)
            .map_err(|err| AppError::Config(format!("failed to write newline to .env: {err}")))?;
    }
    writeln!(writer, "ADMIN_MASTER_KEY={generated}").map_err(|err| {
        AppError::Config(format!("failed to append ADMIN_MASTER_KEY to .env: {err}"))
    })?;

    Ok((generated, true))
}

fn resolve_upload_dir() -> PathBuf {
    let workspace_root = workspace_root_dir();
    match std::env::var("UPLOAD_DIR") {
        Ok(raw) => {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                workspace_root.join("uploads")
            } else {
                let candidate = PathBuf::from(trimmed);
                if candidate.is_absolute() {
                    candidate
                } else {
                    workspace_root.join(candidate)
                }
            }
        }
        Err(_) => workspace_root.join("uploads"),
    }
}

fn resolve_media_music_dir() -> PathBuf {
    let workspace_root = workspace_root_dir();
    match std::env::var("MUSIC_DIR").or_else(|_| std::env::var("MEDIA_MUSIC_DIR")) {
        Ok(raw) => {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                workspace_root.join("media").join("music")
            } else {
                let candidate = PathBuf::from(trimmed);
                if candidate.is_absolute() {
                    candidate
                } else {
                    workspace_root.join(candidate)
                }
            }
        }
        Err(_) => workspace_root.join("media").join("music"),
    }
}

fn resolve_music_import_dir() -> PathBuf {
    let workspace_root = workspace_root_dir();
    match std::env::var("MUSIC_IMPORT_DIR") {
        Ok(raw) => {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                workspace_root.join("music_import")
            } else {
                let candidate = PathBuf::from(trimmed);
                if candidate.is_absolute() {
                    candidate
                } else {
                    workspace_root.join(candidate)
                }
            }
        }
        Err(_) => workspace_root.join("music_import"),
    }
}

fn read_env_or_dotenv_any(dotenv_path: &Path, keys: &[&str]) -> Option<String> {
    for &key in keys {
        if let Ok(raw) = std::env::var(key) {
            let trimmed = raw.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    for &key in keys {
        if let Some(val) = read_nonempty_key_from_dotenv(dotenv_path, key) {
            return Some(val);
        }
    }
    None
}

impl AppConfig {
    pub fn from_env() -> AppResult<Self> {
        let host = std::env::var("HOST").unwrap_or_else(|_| "0.0.0.0".to_string());

        let port = match std::env::var("PORT") {
            Ok(raw) => raw
                .parse::<u16>()
                .map_err(|err| fatal_config_error(format!("invalid PORT '{raw}': {err}")))?,
            Err(_) => 8080,
        };

        let database_url = std::env::var("DATABASE_URL")
            .map_err(|_| fatal_config_error("DATABASE_URL must be set"))?;

        let redis_url =
            std::env::var("REDIS_URL").map_err(|_| fatal_config_error("REDIS_URL must be set"))?;

        let db_max_connections = match std::env::var("DB_MAX_CONNECTIONS") {
            Ok(raw) => raw.parse::<u32>().map_err(|err| {
                fatal_config_error(format!("invalid DB_MAX_CONNECTIONS '{raw}': {err}"))
            })?,
            Err(_) => 16,
        };

        let hmac_secret = std::env::var("SOULLINK_HMAC_SECRET")
            .or_else(|_| std::env::var("HMAC_SECRET"))
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .ok_or_else(|| fatal_config_error("SOULLINK_HMAC_SECRET must be set and non-empty"))?;
        if hmac_secret == "dev-mock-hmac-secret-do-not-use-in-prod" {
            return Err(fatal_config_error(
                "SOULLINK_HMAC_SECRET must not use the insecure development mock secret",
            ));
        }
        let hmac_secret_fp_full = hex::encode(Sha256::digest(hmac_secret.as_bytes()));
        let hmac_secret_fingerprint = format!("sha256:{}", &hmac_secret_fp_full[..8]);

        const MIN_JWT_SECRET_LEN: usize = 32;
        let jwt_secret = std::env::var("JWT_SECRET")
            .map_err(|_| fatal_config_error("JWT_SECRET must be set"))?
            .trim()
            .to_string();
        if jwt_secret.is_empty() {
            return Err(fatal_config_error("JWT_SECRET must not be empty"));
        }
        if jwt_secret.len() < MIN_JWT_SECRET_LEN {
            return Err(fatal_config_error(format!(
                "JWT_SECRET must be at least {MIN_JWT_SECRET_LEN} characters long (got {})",
                jwt_secret.len()
            )));
        }

        let workspace_env = workspace_root_dir().join(".env");
        let crate_env = Path::new(env!("CARGO_MANIFEST_DIR")).join(".env");
        let dotenv_path =
            if read_nonempty_key_from_dotenv(&workspace_env, "ADMIN_MASTER_KEY").is_some() {
                workspace_env
            } else if read_nonempty_key_from_dotenv(&crate_env, "ADMIN_MASTER_KEY").is_some() {
                crate_env
            } else {
                resolve_dotenv_path()
            };
        let (admin_master_key, admin_master_key_was_generated) =
            resolve_or_generate_admin_master_key_at(&dotenv_path)?;

        let upload_dir = resolve_upload_dir();
        let media_music_dir = resolve_media_music_dir();
        let music_import_dir = resolve_music_import_dir();
        let base_media_url = std::env::var("BASE_MEDIA_URL")
            .unwrap_or_else(|_| "https://api.duanlqd.tech".to_string())
            .trim_end_matches('/')
            .to_string();
        let media_signing_secret = std::env::var("MEDIA_SIGNING_SECRET")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "MEDIA_SIGNING_SECRET"))
            .unwrap_or_else(|| format!("soullink-media-signing-{}", hmac_secret));

        let log_filter = std::env::var("RUST_LOG")
            .unwrap_or_else(|_| "backend_rust=debug,sqlx=warn".to_string());

        let raw_turn_urls =
            read_env_or_dotenv_any(&dotenv_path, &["TURN_SERVER_URLS", "TURN_URLS", "TURN_URL"])
                .unwrap_or_default();
        let turn_urls: Vec<String> = raw_turn_urls
            .split(',')
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(ToString::to_string)
            .collect();

        let turn_username = read_env_or_dotenv_any(&dotenv_path, &["TURN_USERNAME"]);
        let turn_credential = read_env_or_dotenv_any(&dotenv_path, &["TURN_CREDENTIAL"]);
        let turn_auth_secret =
            read_env_or_dotenv_any(&dotenv_path, &["TURN_AUTH_SECRET", "TURN_SECRET"]);
        let turn_use_dynamic_credentials =
            read_env_or_dotenv_any(&dotenv_path, &["TURN_USE_DYNAMIC_CREDENTIALS"])
                .is_some_and(|v| v == "1" || v.eq_ignore_ascii_case("true"));

        let smtp_host = std::env::var("SMTP_HOST")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SMTP_HOST"))
            .unwrap_or_else(|| "smtp.gmail.com".to_string());

        let smtp_port = match std::env::var("SMTP_PORT")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SMTP_PORT"))
        {
            Some(raw) => raw
                .trim()
                .parse::<u16>()
                .map_err(|err| AppError::Config(format!("invalid SMTP_PORT '{raw}': {err}")))?,
            None => 587,
        };

        let smtp_user = std::env::var("SMTP_USER")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SMTP_USER"))
            .unwrap_or_default();

        let smtp_pass = std::env::var("SMTP_PASS")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SMTP_PASS"))
            .unwrap_or_default();

        let smtp_from_name = std::env::var("SMTP_FROM_NAME")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SMTP_FROM_NAME"))
            .unwrap_or_else(|| "Meyin".to_string());

        let latest_app_version_code = match std::env::var("LATEST_APP_VERSION_CODE")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "LATEST_APP_VERSION_CODE"))
        {
            Some(raw) => raw.trim().parse::<i32>().map_err(|err| {
                AppError::Config(format!("invalid LATEST_APP_VERSION_CODE '{raw}': {err}"))
            })?,
            None => DEFAULT_LATEST_APP_VERSION_CODE,
        };

        let max_version_lag = match std::env::var("MAX_VERSION_LAG")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "MAX_VERSION_LAG"))
        {
            Some(raw) => raw
                .trim()
                .parse::<i32>()
                .map_err(|err| AppError::Config(format!("invalid MAX_VERSION_LAG '{raw}': {err}")))?
                .max(0),
            None => DEFAULT_MAX_VERSION_LAG,
        };

        let app_update_url = std::env::var("APP_UPDATE_URL")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "APP_UPDATE_URL"))
            .unwrap_or_else(|| format!("{base_media_url}/download/SoulLink-Share.apk"));

        let app_force_update_message = std::env::var("APP_FORCE_UPDATE_MESSAGE")
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "APP_FORCE_UPDATE_MESSAGE"))
            .unwrap_or_else(|| DEFAULT_FORCE_UPDATE_MESSAGE.to_string());

        let min_supported_version_ios = match std::env::var("MIN_SUPPORTED_VERSION_IOS")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "MIN_SUPPORTED_VERSION_IOS"))
        {
            Some(raw) => raw
                .trim()
                .parse::<i32>()
                .map_err(|err| {
                    AppError::Config(format!("invalid MIN_SUPPORTED_VERSION_IOS '{raw}': {err}"))
                })?
                .max(1),
            None => DEFAULT_MIN_SUPPORTED_VERSION_IOS,
        };

        let latest_app_version_code_ios = match std::env::var("LATEST_APP_VERSION_CODE_IOS")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "LATEST_APP_VERSION_CODE_IOS"))
        {
            Some(raw) => raw
                .trim()
                .parse::<i32>()
                .map_err(|err| {
                    AppError::Config(format!(
                        "invalid LATEST_APP_VERSION_CODE_IOS '{raw}': {err}"
                    ))
                })?
                .max(min_supported_version_ios),
            None => DEFAULT_LATEST_APP_VERSION_CODE_IOS.max(min_supported_version_ios),
        };

        let ios_enforce_force_update = std::env::var("IOS_ENFORCE_FORCE_UPDATE")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "IOS_ENFORCE_FORCE_UPDATE"))
            .map(|raw| parse_env_bool(&raw))
            .unwrap_or(DEFAULT_IOS_ENFORCE_FORCE_UPDATE);

        let feed_max_age_days = std::env::var("FEED_MAX_AGE_DAYS")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "FEED_MAX_AGE_DAYS"))
            .and_then(|raw| raw.trim().parse::<i32>().ok())
            .map(|d| d.max(1))
            .unwrap_or(DEFAULT_FEED_MAX_AGE_DAYS);

        let enforce_sensitive_cooldown_on_handle = std::env::var("ENFORCE_SENSITIVE_COOLDOWN_ON_HANDLE")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "ENFORCE_SENSITIVE_COOLDOWN_ON_HANDLE"))
            .map(|raw| parse_env_bool(&raw))
            .unwrap_or(false);

        let sensitive_action_cooldown_days = std::env::var("SENSITIVE_ACTION_COOLDOWN_DAYS")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| read_nonempty_key_from_dotenv(&dotenv_path, "SENSITIVE_ACTION_COOLDOWN_DAYS"))
            .and_then(|raw| raw.trim().parse::<i64>().ok())
            .map(|d| d.max(0))
            .unwrap_or(7);

        let initial_policy = AppVersionPolicy::new(
            latest_app_version_code,
            max_version_lag,
            app_update_url.clone(),
            app_force_update_message.clone(),
            latest_app_version_code_ios,
            min_supported_version_ios,
            ios_enforce_force_update,
        );
        let dotenv_modified_at = std::fs::metadata(&dotenv_path)
            .and_then(|m| m.modified())
            .ok();
        let version_policy_cache = Arc::new(RwLock::new(CachedVersionPolicy {
            policy: initial_policy,
            refreshed_at: Instant::now(),
            dotenv_modified_at,
        }));

        Ok(Self {
            host,
            port,
            database_url,
            redis_url,
            db_max_connections,
            hmac_secret,
            hmac_secret_fingerprint,
            jwt_secret,
            admin_master_key,
            admin_master_key_was_generated,
            upload_dir,
            media_music_dir,
            music_import_dir,
            base_media_url,
            media_signing_secret,
            log_filter,
            turn_urls,
            turn_username,
            turn_credential,
            turn_auth_secret,
            turn_use_dynamic_credentials,
            smtp_host,
            smtp_port,
            smtp_user,
            smtp_pass,
            smtp_from_name,
            dotenv_path,
            latest_app_version_code,
            max_version_lag,
            app_update_url,
            app_force_update_message,
            latest_app_version_code_ios,
            min_supported_version_ios,
            ios_enforce_force_update,
            feed_max_age_days,
            enforce_sensitive_cooldown_on_handle,
            sensitive_action_cooldown_days,
            version_policy_cache,
        })
    }

    /// Đọc chính sách phiên bản hiện tại bất đồng bộ (`tokio::fs`, cache 30 giây và chỉ parse lại `.env` khi mtime thay đổi).
    pub async fn current_version_policy(&self) -> AppVersionPolicy {
        let cached_snapshot = self.version_policy_cache.read().ok().map(|guard| {
            (
                guard.policy.clone(),
                guard.refreshed_at.elapsed() < VERSION_POLICY_CACHE_TTL,
                guard.dotenv_modified_at,
            )
        });

        if let Some((policy, true, _)) = cached_snapshot {
            return policy;
        }

        let prev_mtime = cached_snapshot.and_then(|(_, _, m)| m);
        let current_mtime = tokio::fs::metadata(&self.dotenv_path)
            .await
            .and_then(|m| m.modified())
            .ok();

        if current_mtime == prev_mtime
            && let Ok(mut guard) = self.version_policy_cache.write()
        {
            guard.refreshed_at = Instant::now();
            return guard.policy.clone();
        }

        let env_map = parse_dotenv_file_async(&self.dotenv_path).await;
        let read_key = |key: &str| -> Option<String> {
            env_map
                .get(key)
                .map(|v| v.trim())
                .filter(|v| !v.is_empty())
                .map(ToString::to_string)
        };

        let latest_version_code = read_key("LATEST_APP_VERSION_CODE")
            .and_then(|raw| raw.parse::<i32>().ok())
            .unwrap_or(self.latest_app_version_code);

        let max_version_lag = read_key("MAX_VERSION_LAG")
            .and_then(|raw| raw.parse::<i32>().ok())
            .unwrap_or(self.max_version_lag);

        let update_url = read_key("APP_UPDATE_URL").unwrap_or_else(|| self.app_update_url.clone());

        let force_update_message = read_key("APP_FORCE_UPDATE_MESSAGE")
            .unwrap_or_else(|| self.app_force_update_message.clone());

        let min_supported_version_ios = read_key("MIN_SUPPORTED_VERSION_IOS")
            .and_then(|raw| raw.parse::<i32>().ok())
            .unwrap_or(self.min_supported_version_ios);

        let latest_version_code_ios = read_key("LATEST_APP_VERSION_CODE_IOS")
            .and_then(|raw| raw.parse::<i32>().ok())
            .unwrap_or(self.latest_app_version_code_ios);

        let ios_enforce_force_update = read_key("IOS_ENFORCE_FORCE_UPDATE")
            .map(|raw| parse_env_bool(&raw))
            .unwrap_or(self.ios_enforce_force_update);

        let policy = AppVersionPolicy::new(
            latest_version_code,
            max_version_lag,
            update_url,
            force_update_message,
            latest_version_code_ios,
            min_supported_version_ios,
            ios_enforce_force_update,
        );

        if let Ok(mut guard) = self.version_policy_cache.write() {
            guard.policy = policy.clone();
            guard.refreshed_at = Instant::now();
            guard.dotenv_modified_at = current_mtime;
        }

        policy
    }

    pub fn socket_addr(&self) -> AppResult<SocketAddr> {
        let ip: IpAddr = self
            .host
            .parse()
            .map_err(|err| fatal_config_error(format!("invalid HOST IP '{}': {err}", self.host)))?;
        Ok(SocketAddr::new(ip, self.port))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn generates_and_appends_admin_master_key_when_missing() {
        let temp_env =
            std::env::temp_dir().join(format!("soullink_test_env_{}.env", uuid::Uuid::new_v4()));
        std::fs::write(&temp_env, "PORT=8080").expect("write temp env");

        // Đảm bảo trường hợp env var đang trống sẽ tự sinh và ghi nối vào file tạm
        let prev = std::env::var("ADMIN_MASTER_KEY").ok();
        if prev.is_none() {
            let (key, generated) =
                resolve_or_generate_admin_master_key_at(&temp_env).expect("generate key");
            assert!(generated);
            assert!(key.starts_with("slm_"));
            let content = std::fs::read_to_string(&temp_env).expect("read temp env");
            assert!(content.contains(&format!("PORT=8080\nADMIN_MASTER_KEY={key}")));
        }

        let _ = std::fs::remove_file(&temp_env);
    }

    #[test]
    fn android_version_bumps_do_not_raise_ios_min_supported_version() {
        let policy = AppVersionPolicy::new(
            120,
            5,
            "https://api.duanlqd.tech/download/SoulLink-Share.apk".to_string(),
            DEFAULT_FORCE_UPDATE_MESSAGE.to_string(),
            DEFAULT_LATEST_APP_VERSION_CODE_IOS,
            DEFAULT_MIN_SUPPORTED_VERSION_IOS,
            DEFAULT_IOS_ENFORCE_FORCE_UPDATE,
        );

        assert_eq!(policy.min_supported_version_code, 115);
        assert_eq!(policy.min_supported_version_code_ios, 35);
        assert!(!policy.ios_enforce_force_update);

        let android_resp = policy.to_policy_response_for_platform(ClientPlatform::Android);
        assert_eq!(android_resp.latest_version_code, 120);
        assert_eq!(android_resp.min_supported_version_code, 115);
        assert!(android_resp.update_url.ends_with(".apk"));

        let ios_resp = policy.to_policy_response_for_platform(ClientPlatform::Ios);
        assert_eq!(ios_resp.latest_version_code, 35);
        assert_eq!(ios_resp.min_supported_version_code, 35);
        assert!(ios_resp.update_url.is_empty());
    }
}
