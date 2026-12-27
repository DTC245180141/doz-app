use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicI64, AtomicU64, Ordering};
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{Duration, Instant};

use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use chrono::Utc;
use futures_util::StreamExt;
use obfstr::obfstr;
use reqwest::header::{CONTENT_LENGTH, HeaderMap, HeaderName, HeaderValue};
use serde::de::DeserializeOwned;
use serde::Serialize;
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio_util::io::ReaderStream;
use shared_types::{
    AppVersionOutdatedResponse, AuthResponse, DeviceTelemetryRequest, DeviceTelemetryResponse,
    HealthData, RefreshTokenRequest,
};

use crate::core_vault::SharedVault;
use crate::error::{DiagnosticScope, SoulLinkError};
use crate::events::{CoreEvent, CoreEventBus};
use crate::network::error_mapper::{
    clear_http_diagnostic, emit_http_diagnostic, is_retryable_error, is_retryable_reqwest_error,
    is_retryable_status, is_session_expired_error,
};
use crate::network::signing::{
    build_canonical_string, build_signed_headers_from_digest, extract_api_data,
    format_reqwest_error, parse_api_json_response, secret_fingerprint_label, SignedApiOutcome,
};
use crate::storage::LocalCacheDb;
use crate::{PersistedSession, SignedHeadersDto};

struct ZeroTrustDebugTrace {
    method: String,
    sign_path: String,
    body_len: usize,
    secret_fp: String,
    device_id: String,
    timestamp: String,
    nonce: String,
    signature: String,
    canonical: String,
}

impl ZeroTrustDebugTrace {
    fn capture(
        headers: &HeaderMap,
        method: &str,
        sign_path: &str,
        body_sha256_hex: &str,
        body_len: usize,
        secret_fp: String,
    ) -> Self {
        let hdr_val = |name: &str| -> String {
            headers
                .get(name)
                .and_then(|v| v.to_str().ok())
                .unwrap_or("")
                .to_string()
        };
        let device_id = hdr_val("x-device-id");
        let timestamp = hdr_val("x-timestamp");
        let nonce = hdr_val("x-nonce");
        let signature = hdr_val("x-signature");
        let canonical =
            build_canonical_string(method, sign_path, &timestamp, &nonce, body_sha256_hex);
        Self {
            method: method.to_string(),
            sign_path: sign_path.to_string(),
            body_len,
            secret_fp,
            device_id,
            timestamp,
            nonce,
            signature,
            canonical,
        }
    }

    fn log_request_if_debug(&self) {
        if !cfg!(debug_assertions) {
            return;
        }
        tracing::debug!(
            method = %self.method,
            path = %self.sign_path,
            body_len = self.body_len,
            secret_fp = %self.secret_fp,
            x_device_id = %self.device_id,
            x_timestamp = %self.timestamp,
            x_nonce = %self.nonce,
            x_signature = %self.signature,
            canonical = %self.canonical,
            "Zero-Trust signed HTTP request"
        );
        if cfg!(target_os = "ios") {
            eprintln!(
                "[Meyin ZeroTrust DEBUG] {} {} (body_bytes={}, secret_fp={})\nheaders: x-device-id={} | x-timestamp={} | x-nonce={} | x-signature={}\ncanonical:\n{}",
                self.method,
                self.sign_path,
                self.body_len,
                self.secret_fp,
                self.device_id,
                self.timestamp,
                self.nonce,
                self.signature,
                self.canonical
            );
        }
    }

    fn handle_invalid_signature<Res>(
        &self,
        status: reqwest::StatusCode,
        url: &str,
        parsed: &mut shared_types::ApiResponse<Res>,
    ) {
        if status != reqwest::StatusCode::UNAUTHORIZED
            || parsed.error_code.as_deref() != Some("ERR_INVALID_SIGNATURE")
        {
            return;
        }
        if cfg!(debug_assertions) {
            tracing::error!(
                url = %url,
                method = %self.method,
                path = %self.sign_path,
                body_len = self.body_len,
                secret_fp = %self.secret_fp,
                x_device_id = %self.device_id,
                x_timestamp = %self.timestamp,
                x_nonce = %self.nonce,
                x_signature = %self.signature,
                canonical = %self.canonical,
                "Server rejected Zero-Trust signature (ERR_INVALID_SIGNATURE)"
            );
            if cfg!(target_os = "ios") {
                eprintln!(
                    "[Meyin ZeroTrust ERR_INVALID_SIGNATURE] {} (body_bytes={}, secret_fp={})\nheaders: x-device-id={} | x-timestamp={} | x-nonce={} | x-signature={}\ncanonical:\n{}",
                    url,
                    self.body_len,
                    self.secret_fp,
                    self.device_id,
                    self.timestamp,
                    self.nonce,
                    self.signature,
                    self.canonical
                );
            }
            let hint = if self.secret_fp.starts_with("MOCK_FALLBACK") {
                "Client đang dùng fallback mock SOULLINK_HMAC_SECRET — cần truyền SOULLINK_HMAC_SECRET khớp backend khi build."
                    .to_string()
            } else {
                format!(
                    "secret_fp={}, body_bytes={}, ts={}",
                    self.secret_fp, self.body_len, self.timestamp
                )
            };
            let base_msg = parsed
                .message
                .clone()
                .unwrap_or_else(|| "Invalid Signature".to_string());
            parsed.message = Some(format!("{base_msg} ({hint})"));
        } else {
            let redacted_url = url.split_once('?').map(|(u, _)| u).unwrap_or(url);
            let redacted_path = self
                .sign_path
                .split_once('?')
                .map(|(p, _)| p)
                .unwrap_or(&self.sign_path);
            tracing::error!(
                url = %redacted_url,
                method = %self.method,
                path = %redacted_path,
                body_len = self.body_len,
                "Server rejected Zero-Trust signature (ERR_INVALID_SIGNATURE)"
            );
            let base_msg = parsed
                .message
                .clone()
                .unwrap_or_else(|| "Invalid Signature".to_string());
            parsed.message = Some(base_msg);
        }
    }
}

pub const SETTING_KEY_DEVICE_FINGERPRINT: &str = "device.fingerprint";

/// Giá trị header `X-Platform` gửi lên backend để áp dụng chính sách phiên bản độc lập giữa `android` và `ios`.
pub const fn client_platform_header_value() -> &'static str {
    if cfg!(target_os = "ios") {
        "ios"
    } else if cfg!(target_os = "android") {
        "android"
    } else {
        "desktop"
    }
}

/// Giải mã phần payload của JWT (không kiểm chứng chữ ký) để đối chiếu `device_id` cục bộ.
pub fn extract_jwt_device_id(token: &str) -> Option<String> {
    let mut parts = token.trim().split('.');
    let _header = parts.next()?;
    let payload_b64 = parts.next()?.trim();
    let _sig = parts.next()?;
    if payload_b64.is_empty() || parts.next().is_some() {
        return None;
    }
    let decoded = URL_SAFE_NO_PAD
        .decode(payload_b64.trim_end_matches('='))
        .ok()?;
    let json: serde_json::Value = serde_json::from_slice(&decoded).ok()?;
    json.get("device_id")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string)
}

/// Dữ liệu phần cứng thiết bị & điểm phát hiện giả lập truyền từ Android sang Rust Core.
#[derive(Debug, Clone, uniffi::Record)]
pub struct DeviceTelemetryInput {
    pub user_id: Option<String>,
    pub manufacturer: String,
    pub model: String,
    pub brand: String,
    pub device_code: String,
    pub board: String,
    pub hardware: String,
    pub os_version: String,
    pub sdk_int: i32,
    pub security_patch: String,
    pub total_ram_mb: i64,
    pub cpu_cores: i32,
    pub cpu_abi: String,
    pub screen_info: String,
    pub is_emulator: bool,
    pub emulator_score: i32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DeviceTelemetrySubmitResult {
    pub recorded: bool,
    pub last_seen_at: String,
}

pub type SessionCleanupHook = Arc<dyn Fn() + Send + Sync>;

const MAX_JSON_BODY_BYTES: usize = 16 * 1024 * 1024; // 16 MiB cap for API JSON responses
const MAX_MEDIA_BODY_BYTES: usize = 32 * 1024 * 1024; // 32 MiB cap for in-memory media fetches

async fn read_body_limited(
    mut resp: reqwest::Response,
    max_bytes: usize,
    url: &str,
) -> Result<Vec<u8>, SoulLinkError> {
    if let Some(len) = resp.content_length()
        && len > max_bytes as u64
    {
        return Err(SoulLinkError::Network {
            reason: format!(
                "Phản hồi từ {url} vượt quá giới hạn dung lượng ({len} > {max_bytes} bytes)"
            ),
        });
    }
    let mut buf = Vec::with_capacity(
        resp.content_length()
            .and_then(|l| usize::try_from(l).ok())
            .map(|l| l.min(64 * 1024))
            .unwrap_or(0),
    );
    while let Some(chunk) = resp.chunk().await.map_err(|err| SoulLinkError::Network {
        reason: format!("Không đọc được dữ liệu từ {url}: {err}"),
    })? {
        if buf.len().saturating_add(chunk.len()) > max_bytes {
            return Err(SoulLinkError::Network {
                reason: format!("Phản hồi từ {url} vượt quá giới hạn {max_bytes} bytes"),
            });
        }
        buf.extend_from_slice(&chunk);
    }
    Ok(buf)
}

async fn read_text_limited(
    resp: reqwest::Response,
    max_bytes: usize,
    url: &str,
) -> Result<String, SoulLinkError> {
    let bytes = read_body_limited(resp, max_bytes, url).await?;
    String::from_utf8(bytes).map_err(|err| SoulLinkError::Network {
        reason: format!("Phản hồi UTF-8 không hợp lệ từ {url}: {err}"),
    })
}

/// Thành phần mạng trung tâm (Reqwest + Zero-Trust HMAC + Token Refresh Single-Flight + Auto Retry + Diagnostic Push).
pub struct CoreHttpContext {
    pub session_file_path: PathBuf,
    pub http: reqwest::Client,
    pub vault: SharedVault,
    pub local_cache: LocalCacheDb,
    pub event_bus: Arc<CoreEventBus>,
    pub device_id: String,
    pub device_fingerprint: Arc<RwLock<Option<String>>>,
    pub device_model: Arc<RwLock<String>>,
    pub api_base_url: Arc<RwLock<String>>,
    pub(crate) session: Arc<RwLock<PersistedSession>>,
    pub server_time_offset_secs: Arc<AtomicI64>,
    pub clock_synced: Arc<AtomicBool>,
    pub refresh_lock: Arc<tokio::sync::Mutex<()>>,
    pub app_version_code: Arc<AtomicI32>,
    pub app_version_name: Arc<RwLock<String>>,
    pub last_login_instant: Arc<RwLock<Option<Instant>>>,
    pub hmac_secret_fp_cache: Arc<OnceLock<String>>,
    pub session_generation: Arc<AtomicU64>,
    pub(crate) session_cleanup_hook: Arc<RwLock<Option<SessionCleanupHook>>>,
}

impl CoreHttpContext {
    fn hmac_secret_fingerprint(&self, hmac_secret: &str) -> String {
        self.hmac_secret_fp_cache
            .get_or_init(|| secret_fingerprint_label(hmac_secret))
            .clone()
    }
    pub fn effective_device_id(&self) -> String {
        if let Ok(guard) = self.device_fingerprint.read()
            && let Some(fp) = guard.as_ref().map(|s| s.trim()).filter(|s| !s.is_empty())
        {
            return fp.to_string();
        }
        self.device_id.clone()
    }

    pub fn effective_device_model(&self) -> Option<String> {
        self.device_model
            .read()
            .ok()
            .map(|s| s.trim().chars().take(128).collect::<String>())
            .filter(|s| !s.is_empty())
    }

    pub fn full_endpoint_url(&self, path: &str) -> String {
        let base = self
            .api_base_url
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let trimmed_base = base.trim_end_matches('/');
        if path.starts_with('/') {
            format!("{trimmed_base}{path}")
        } else {
            format!("{trimmed_base}/{path}")
        }
    }

    fn persist_session_snapshot_sync(
        session_file_path: &Path,
        snapshot: &PersistedSession,
    ) -> Result<(), SoulLinkError> {
        let encoded = serde_json::to_string_pretty(snapshot).map_err(|err| {
            SoulLinkError::Storage {
                reason: format!("Failed to serialize session: {err}"),
            }
        })?;
        if let Some(parent) = session_file_path.parent()
            && !parent.as_os_str().is_empty()
        {
            fs::create_dir_all(parent).map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to create session directory: {err}"),
            })?;
        }
        let file_name = session_file_path
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("session.json");
        let tmp_path = session_file_path
            .with_file_name(format!("{file_name}.{}.tmp", uuid::Uuid::new_v4().simple()));
        let write_result = (|| -> std::io::Result<()> {
            use std::io::Write;
            let mut file = fs::File::create(&tmp_path)?;
            file.write_all(encoded.as_bytes())?;
            file.sync_all()?;
            Ok(())
        })();
        if let Err(err) = write_result {
            let _ = fs::remove_file(&tmp_path);
            tracing::error!(path = %session_file_path.display(), error = %err, "Failed to write temporary session file");
            return Err(SoulLinkError::Storage {
                reason: format!("Failed to persist session: {err}"),
            });
        }
        if let Err(err) = fs::rename(&tmp_path, session_file_path) {
            let _ = fs::remove_file(&tmp_path);
            tracing::error!(path = %session_file_path.display(), error = %err, "Failed to atomically replace session.json");
            return Err(SoulLinkError::Storage {
                reason: format!("Failed to atomically replace session: {err}"),
            });
        }
        Ok(())
    }

    pub(crate) fn update_session<F>(&self, updater: F) -> Result<(), SoulLinkError>
    where
        F: FnOnce(&mut PersistedSession),
    {
        let snapshot = {
            let mut guard = self.session.write().map_err(|_| SoulLinkError::Storage {
                reason: "Session lock poisoned".to_string(),
            })?;
            updater(&mut guard);
            guard.clone()
        };
        Self::persist_session_snapshot_sync(&self.session_file_path, &snapshot)
    }

    pub(crate) async fn update_session_async<F>(&self, updater: F) -> Result<(), SoulLinkError>
    where
        F: FnOnce(&mut PersistedSession),
    {
        let snapshot = {
            let mut guard = self.session.write().map_err(|_| SoulLinkError::Storage {
                reason: "Session lock poisoned".to_string(),
            })?;
            updater(&mut guard);
            guard.clone()
        };
        let path = self.session_file_path.clone();
        tokio::task::spawn_blocking(move || Self::persist_session_snapshot_sync(&path, &snapshot))
            .await
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to join session persistence task: {err}"),
            })?
    }

    pub fn has_refresh_token(&self) -> bool {
        self.session
            .read()
            .ok()
            .and_then(|s| s.refresh_token.clone())
            .is_some_and(|t| !t.trim().is_empty())
    }

    pub fn current_bearer_token(&self) -> Option<String> {
        self.session
            .read()
            .ok()
            .and_then(|s| s.access_token.clone())
            .filter(|t| !t.trim().is_empty())
    }

    /// Đối chiếu `device_id` trong JWT (`access_token`, `refresh_token`) với `effective_device_id()`.
    pub fn reconcile_session_device_mismatch(&self) {
        let active_dev = self.effective_device_id();
        if active_dev.trim().is_empty() {
            return;
        }
        let auth_mismatch = {
            let Ok(guard) = self.session.read() else {
                return;
            };
            let access_bad = guard
                .access_token
                .as_deref()
                .and_then(extract_jwt_device_id)
                .is_some_and(|cid| cid != active_dev);
            let refresh_bad = guard
                .refresh_token
                .as_deref()
                .and_then(extract_jwt_device_id)
                .is_some_and(|cid| cid != active_dev);
            access_bad || refresh_bad
        };

        if !auth_mismatch {
            return;
        }

        tracing::warn!(
            active_device_id = %active_dev,
            auth_mismatch,
            "Detected persisted token bound to a different device_id; clearing mismatched tokens"
        );
        self.bump_session_generation();
        let _ = self.local_cache.remove_app_setting("auth.access_token");
        let _ = self.local_cache.remove_app_setting("auth.refresh_token");
        if let Err(err) = self.update_session(|s| {
            s.access_token = None;
            s.refresh_token = None;
            s.user_id = None;
            s.username = None;
            s.display_name = None;
            s.sensitive_change_locked_until = None;
        }) {
            tracing::error!(error = %err, "Failed to persist cleared session");
        }
    }

    pub fn current_user_id(&self) -> String {
        self.session
            .read()
            .ok()
            .and_then(|s| s.user_id.clone())
            .unwrap_or_default()
    }

    pub fn current_display_name(&self) -> Option<String> {
        self.session
            .read()
            .ok()
            .and_then(|s| s.display_name.clone())
            .filter(|d| !d.trim().is_empty())
    }

    pub fn parse_http_date_unix_secs(raw: &str) -> Option<i64> {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return None;
        }
        if let Ok(dt) = chrono::DateTime::parse_from_rfc2822(trimmed) {
            return Some(dt.timestamp());
        }
        if let Some(without_gmt) = trimmed.strip_suffix(" GMT") {
            let normalized = format!("{without_gmt} +0000");
            if let Ok(dt) = chrono::DateTime::parse_from_rfc2822(&normalized) {
                return Some(dt.timestamp());
            }
        }
        None
    }

    pub fn update_clock_offset_from_headers(&self, headers: &HeaderMap) {
        if let Some(date_hdr) = headers
            .get(reqwest::header::DATE)
            .and_then(|v| v.to_str().ok())
            && let Some(server_ts) = Self::parse_http_date_unix_secs(date_hdr)
        {
            let offset = server_ts - Utc::now().timestamp();
            self.server_time_offset_secs.store(offset, Ordering::Relaxed);
            self.clock_synced.store(true, Ordering::Relaxed);
        }
    }

    pub fn sign_zero_trust_bytes(
        &self,
        method: &str,
        path: &str,
        body_bytes: &[u8],
    ) -> Result<SignedHeadersDto, SoulLinkError> {
        let offset = self.server_time_offset_secs.load(Ordering::Relaxed);
        let secret = self.vault.hmac_secret();
        let dev_id = self.effective_device_id();
        crate::network::signing::sign_zero_trust_bytes(
            &dev_id,
            &secret,
            offset,
            method,
            path,
            body_bytes,
        )
    }

    pub fn build_signed_headers(
        &self,
        method: &str,
        path: &str,
        body_bytes: &[u8],
        content_type: Option<&str>,
        bearer: Option<&str>,
    ) -> Result<HeaderMap, SoulLinkError> {
        let body_hash = hex::encode(Sha256::digest(body_bytes));
        self.build_signed_headers_from_digest(method, path, &body_hash, content_type, bearer)
    }

    pub fn build_signed_headers_from_digest(
        &self,
        method: &str,
        path: &str,
        body_sha256_hex: &str,
        content_type: Option<&str>,
        bearer: Option<&str>,
    ) -> Result<HeaderMap, SoulLinkError> {
        let offset = self.server_time_offset_secs.load(Ordering::Relaxed);
        let secret = self.vault.hmac_secret();
        let dev_id = self.effective_device_id();
        let mut headers = build_signed_headers_from_digest(
            &dev_id,
            &secret,
            offset,
            method,
            path,
            body_sha256_hex,
            content_type,
            bearer,
        )?;
        let version_code = self.app_version_code.load(Ordering::Relaxed);
        if version_code > 0
            && let Ok(hv) = HeaderValue::from_str(&version_code.to_string())
        {
            headers.insert(HeaderName::from_static("x-app-version-code"), hv);
        }
        headers.insert(
            HeaderName::from_static("x-platform"),
            HeaderValue::from_static(client_platform_header_value()),
        );
        if let Some(model) = self.effective_device_model() {
            let ascii_model: String = model
                .chars()
                .filter(|c| c.is_ascii() && !c.is_control())
                .take(120)
                .collect();
            if !ascii_model.is_empty()
                && let Ok(hv) = HeaderValue::from_str(&ascii_model)
            {
                headers.insert(HeaderName::from_static("x-device-model"), hv);
            }
        }
        Ok(headers)
    }

    pub async fn sync_server_time_offset(&self) -> Result<i64, SoulLinkError> {
        let candidate_paths = [
            obfstr!("/api/v1/health").to_string(),
            obfstr!("/health").to_string(),
            obfstr!("/api/health").to_string(),
        ];

        let mut last_err: Option<SoulLinkError> = None;
        for path in candidate_paths {
            let url = self.full_endpoint_url(&path);
            let resp = match self
                .http
                .get(&url)
                .timeout(Duration::from_secs(6))
                .send()
                .await
            {
                Ok(r) => r,
                Err(err) => {
                    last_err = Some(SoulLinkError::Network {
                        reason: format_reqwest_error(&err, &url),
                    });
                    continue;
                }
            };

            let header_ts = resp
                .headers()
                .get(reqwest::header::DATE)
                .and_then(|v| v.to_str().ok())
                .and_then(Self::parse_http_date_unix_secs);

            let body_text = read_text_limited(resp, MAX_JSON_BODY_BYTES, &url)
                .await
                .unwrap_or_default();
            let health_ts = serde_json::from_str::<crate::ApiResponse<HealthData>>(&body_text)
                .ok()
                .and_then(|api| api.data)
                .map(|health| health.timestamp.timestamp());
            let json_ts = serde_json::from_str::<serde_json::Value>(&body_text)
                .ok()
                .and_then(|json| {
                    json.pointer("/data/unix_timestamp")
                        .or_else(|| json.pointer("/data/timestamp"))
                        .or_else(|| json.get("unix_timestamp"))
                        .or_else(|| json.get("timestamp"))
                        .and_then(|v| v.as_i64())
                });

            if let Some(server_ts) = health_ts.or(json_ts).or(header_ts) {
                let offset = server_ts - Utc::now().timestamp();
                self.server_time_offset_secs.store(offset, Ordering::Relaxed);
                self.clock_synced.store(true, Ordering::Relaxed);
                return Ok(offset);
            }
        }

        Err(last_err.unwrap_or_else(|| SoulLinkError::Network {
            reason: "Không thể đồng bộ thời gian với máy chủ".to_string(),
        }))
    }

    pub fn canonical_sign_path_from_url(url: &reqwest::Url) -> String {
        match url.query() {
            Some(query) => format!("{}?{query}", url.path()),
            None => url.path().to_string(),
        }
    }

    /// Strict origin check: scheme, case-insensitive host, effective port, and absence of
    /// userinfo must match `base` before attaching Bearer tokens or Zero-Trust HMAC headers.
    pub(crate) fn url_matches_base_origin(base: &reqwest::Url, target: &reqwest::Url) -> bool {
        if !base.scheme().eq_ignore_ascii_case(target.scheme()) {
            return false;
        }
        if !target.username().is_empty() || target.password().is_some() {
            return false;
        }
        let (Some(base_host), Some(target_host)) = (base.host_str(), target.host_str()) else {
            return false;
        };
        base_host.eq_ignore_ascii_case(target_host)
            && base.port_or_known_default() == target.port_or_known_default()
    }

    pub async fn send_signed_raw<Res: DeserializeOwned>(
        &self,
        method: reqwest::Method,
        path: &str,
        body_bytes: Vec<u8>,
        content_type: Option<&str>,
        bearer: Option<&str>,
    ) -> Result<SignedApiOutcome<Res>, SoulLinkError> {
        if !self.clock_synced.load(Ordering::Relaxed) {
            let _ = self.sync_server_time_offset().await;
        }

        let url = self.full_endpoint_url(path);
        let parsed_url = reqwest::Url::parse(&url).map_err(|err| SoulLinkError::InvalidInput {
            reason: format!("URL không hợp lệ ({url}): {err}"),
        })?;
        let sign_path = Self::canonical_sign_path_from_url(&parsed_url);
        let is_idempotent = matches!(
            method,
            reqwest::Method::GET | reqwest::Method::HEAD | reqwest::Method::PUT
        );
        let max_attempts = if is_idempotent { 3usize } else { 2usize };
        let mut did_resync_clock = false;

        let timeout_secs = if body_bytes.len() > 64 * 1024 { 180 } else { 45 };
        let body_sha256_hex = hex::encode(Sha256::digest(&body_bytes));
        for attempt in 0..max_attempts {
            let headers = self.build_signed_headers_from_digest(
                method.as_str(),
                &sign_path,
                &body_sha256_hex,
                content_type,
                bearer,
            )?;

            let secret_fp = self.hmac_secret_fingerprint(&self.vault.hmac_secret());
            let trace = ZeroTrustDebugTrace::capture(
                &headers,
                method.as_str(),
                &sign_path,
                &body_sha256_hex,
                body_bytes.len(),
                secret_fp,
            );
            trace.log_request_if_debug();

            let mut req_builder = self
                .http
                .request(method.clone(), parsed_url.clone())
                .timeout(Duration::from_secs(timeout_secs))
                .headers(headers);
            if !body_bytes.is_empty() {
                req_builder = req_builder.body(body_bytes.clone());
            }

            let resp = match req_builder.send().await {
                Ok(r) => r,
                Err(err) => {
                    let mapped = SoulLinkError::Network {
                        reason: format_reqwest_error(&err, &url),
                    };
                    if is_idempotent && is_retryable_reqwest_error(&err) && attempt + 1 < max_attempts {
                        let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                        tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                        continue;
                    }
                    return Err(mapped);
                }
            };

            let status = resp.status();
            self.update_clock_offset_from_headers(resp.headers());
            let raw_body = read_text_limited(resp, MAX_JSON_BODY_BYTES, &url).await?;

            // Retry 5xx / 429 / 408 / Cloudflare Gateway (502, 503, 504) trên các request idempotent
            if is_idempotent
                && is_retryable_status(status.as_u16())
                && attempt + 1 < max_attempts
            {
                let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                continue;
            }

            if status == reqwest::StatusCode::UPGRADE_REQUIRED {
                let outdated = serde_json::from_str::<AppVersionOutdatedResponse>(&raw_body)
                    .unwrap_or_else(|_| AppVersionOutdatedResponse {
                        error: "APP_VERSION_OUTDATED".to_string(),
                        message: "Phiên bản ứng dụng của bạn đã quá cũ (cách hơn 5 bản cập nhật). Vui lòng cập nhật phiên bản mới nhất để tiếp tục sử dụng.".to_string(),
                        min_supported_version_code: 0,
                        latest_version_code: 0,
                        update_url: self.full_endpoint_url("/download/SoulLink-Share.apk"),
                    });
                let detail_msg = outdated.message.clone();
                if cfg!(target_os = "ios") {
                    tracing::warn!(
                        min_supported_version_code = outdated.min_supported_version_code,
                        latest_version_code = outdated.latest_version_code,
                        url = %url,
                        "Nhận HTTP 426 trên iOS; bỏ qua sự kiện khóa màn hình AppVersionOutdated"
                    );
                } else {
                    self.event_bus.emit(CoreEvent::AppVersionOutdated {
                        min_supported_version_code: outdated.min_supported_version_code,
                        latest_version_code: outdated.latest_version_code,
                        update_url: outdated.update_url,
                        message: outdated.message,
                    });
                }
                return Err(SoulLinkError::Api {
                    code: "APP_VERSION_OUTDATED".to_string(),
                    detail: format!("HTTP 426 tại {url}: {detail_msg}"),
                });
            }

            let mut parsed = parse_api_json_response::<Res>(status, &raw_body, &url)?;
            trace.handle_invalid_signature(status, &url, &mut parsed);
            if status == reqwest::StatusCode::FORBIDDEN
                && (parsed.error_code.as_deref() == Some("DEVICE_BANNED")
                    || raw_body.contains("\"DEVICE_BANNED\""))
            {
                let ban_reason = parsed
                    .message
                    .clone()
                    .or_else(|| {
                        serde_json::from_str::<serde_json::Value>(&raw_body)
                            .ok()
                            .and_then(|v| {
                                v.get("reason")
                                    .and_then(|r| r.as_str())
                                    .map(ToString::to_string)
                            })
                    })
                    .unwrap_or_else(|| {
                        "Thiết bị này đã bị khóa vĩnh viễn do vi phạm nghiêm trọng chính sách của Meyin.".to_string()
                    });
                self.reset_login_grace_window();
                self.clear_session_and_run_cleanup();
                let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
                self.event_bus.emit(CoreEvent::DeviceBanned {
                    reason: ban_reason.clone(),
                });
                return Err(SoulLinkError::Api {
                    code: "DEVICE_BANNED".to_string(),
                    detail: ban_reason,
                });
            }
            if (status == reqwest::StatusCode::UNAUTHORIZED || status == reqwest::StatusCode::FORBIDDEN)
                && (parsed.error_code.as_deref() == Some("ERR_SESSION_KICKED_NEW_DEVICE")
                    || raw_body.contains("\"ERR_SESSION_KICKED_NEW_DEVICE\""))
            {
                let detail_msg = parsed
                    .message
                    .clone()
                    .filter(|m| !m.trim().is_empty())
                    .unwrap_or_else(|| {
                        "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                            .to_string()
                    });
                if let Some(req_token) = bearer {
                    self.handle_session_kicked_new_device_for_token(
                        &detail_msg,
                        Some(req_token),
                        None,
                        None,
                    );
                }
                return Err(SoulLinkError::Api {
                    code: "ERR_SESSION_KICKED_NEW_DEVICE".to_string(),
                    detail: detail_msg,
                });
            }
            if !did_resync_clock
                && status == reqwest::StatusCode::UNAUTHORIZED
                && parsed.error_code.as_deref() == Some("ERR_TIMESTAMP_EXPIRED")
            {
                did_resync_clock = true;
                if self.sync_server_time_offset().await.is_ok() {
                    continue;
                }
            }

            return Ok(SignedApiOutcome {
                status,
                url,
                response: parsed,
            });
        }

        Err(SoulLinkError::Network {
            reason: format!("Request failed after retries: {url}"),
        })
    }

    pub async fn send_signed<Req, Res>(
        &self,
        method: reqwest::Method,
        path: &str,
        body: Option<&Req>,
        bearer: Option<&str>,
    ) -> Result<SignedApiOutcome<Res>, SoulLinkError>
    where
        Req: Serialize,
        Res: DeserializeOwned,
    {
        let (body_bytes, content_type) = match body {
            Some(payload) => {
                let bytes = serde_json::to_vec(payload).map_err(|err| SoulLinkError::InvalidInput {
                    reason: format!("JSON serialize error: {err}"),
                })?;
                (bytes, Some("application/json"))
            }
            None => (Vec::new(), None),
        };

        self.send_signed_raw(method, path, body_bytes, content_type, bearer)
            .await
    }

    pub fn set_session_cleanup_hook(&self, hook: SessionCleanupHook) {
        if let Ok(mut guard) = self.session_cleanup_hook.write() {
            *guard = Some(hook);
        }
    }

    pub fn bump_session_generation(&self) -> u64 {
        self.session_generation
            .fetch_add(1, Ordering::AcqRel)
            .wrapping_add(1)
    }

    pub fn mark_login_grace_window(&self) {
        self.bump_session_generation();
        if let Ok(mut guard) = self.last_login_instant.write() {
            *guard = Some(Instant::now());
        }
    }

    pub fn reset_login_grace_window(&self) {
        if let Ok(mut guard) = self.last_login_instant.write() {
            *guard = None;
        }
    }

    pub fn is_within_login_grace_window(&self) -> bool {
        self.last_login_instant
            .read()
            .ok()
            .and_then(|g| *g)
            .is_some_and(|started| started.elapsed() < Duration::from_secs(5))
    }

    /// Trả lỗi an toàn khi thiếu token hoặc làm mới thất bại trong grace window 5s sau login:
    /// tuyệt đối không trả `ERR_SESSION_EXPIRED` để tránh caller đá oan user về màn hình đăng nhập.
    /// Nếu vẫn còn `refresh_token`, không tự ý xóa phiên để tránh hủy phiên có thể phục hồi.
    pub fn missing_token_error(&self, reason: &str) -> SoulLinkError {
        if self.is_within_login_grace_window() {
            return SoulLinkError::Api {
                code: "ERR_AUTH_RETRY_GRACE".to_string(),
                detail: "Phiên đăng nhập vừa được cập nhật, vui lòng thử lại.".to_string(),
            };
        }
        if self.has_refresh_token() {
            return SoulLinkError::Api {
                code: "ERR_UNAUTHORIZED".to_string(),
                detail: "Phiên tạm thời thiếu access token, cần làm mới phiên đăng nhập."
                    .to_string(),
            };
        }
        self.clear_auth_tokens_and_emit_session_expired(reason);
        SoulLinkError::Api {
            code: "ERR_SESSION_EXPIRED".to_string(),
            detail: "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.".to_string(),
        }
    }

    /// Lấy bearer token hiện tại; nếu thiếu access token nhưng vẫn còn refresh token thì thử
    /// làm mới single-flight thay vì xóa phiên ngay lập tức.
    pub async fn require_bearer_token(&self, reason: &str) -> Result<String, SoulLinkError> {
        if let Some(token) = self.current_bearer_token() {
            return Ok(token);
        }
        if self.has_refresh_token() {
            return self.try_refresh_access_token(None).await;
        }
        Err(self.missing_token_error(reason))
    }

    /// Dọn sạch phiên đăng nhập, cache nội bộ, ngắt WebSocket/reset store qua `session_cleanup_hook`
    /// và xóa toàn bộ diagnostics. Dùng chung cho các luồng hủy phiên (SessionExpired, kicked, DEVICE_BANNED).
    pub(crate) fn clear_session_and_run_cleanup(&self) {
        self.bump_session_generation();
        if let Err(err) = self.update_session(|s| {
            s.access_token = None;
            s.refresh_token = None;
            s.user_id = None;
            s.username = None;
            s.display_name = None;
            s.sensitive_change_locked_until = None;
        }) {
            tracing::error!(error = %err, "Failed to persist cleared session");
        }
        let _ = self.local_cache.clear_user_cache_on_logout();

        let hook = self
            .session_cleanup_hook
            .read()
            .ok()
            .and_then(|g| g.clone());
        if let Some(cleanup) = hook {
            cleanup();
        }

        self.event_bus.clear_all_diagnostics();
    }

    pub fn clear_auth_tokens_and_emit_session_expired(&self, reason: &str) {
        if self.is_within_login_grace_window() {
            tracing::warn!(
                reason,
                "Ignoring SessionExpired inside 5s post-login grace window"
            );
            return;
        }
        let had_tokens = self
            .session
            .read()
            .map(|s| {
                s.access_token
                    .as_deref()
                    .is_some_and(|t| !t.trim().is_empty())
                    || s.refresh_token
                        .as_deref()
                        .is_some_and(|t| !t.trim().is_empty())
            })
            .unwrap_or(true);

        self.clear_session_and_run_cleanup();

        if had_tokens {
            let clean_reason = reason.trim();
            let final_reason = if clean_reason.is_empty() {
                "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
            } else {
                clean_reason
            };
            self.event_bus.emit(CoreEvent::SessionExpired {
                reason: final_reason.to_string(),
            });
        }
    }

    /// Xử lý đăng xuất khi tài khoản bị đăng nhập trên thiết bị mới (`ERR_SESSION_KICKED_NEW_DEVICE`):
    /// áp grace window sau login và kiểm tra `request_token == current_bearer_token()` để request cũ
    /// không đá văng phiên mới.
    pub fn handle_session_kicked_new_device(
        &self,
        reason: &str,
        new_device_model: Option<String>,
        kicked_at: Option<String>,
    ) {
        let _ = self.handle_session_kicked_new_device_for_token(
            reason,
            None,
            new_device_model,
            kicked_at,
        );
    }

    pub fn handle_session_kicked_new_device_for_token(
        &self,
        reason: &str,
        request_token: Option<&str>,
        new_device_model: Option<String>,
        kicked_at: Option<String>,
    ) -> bool {
        if self.is_within_login_grace_window() {
            tracing::warn!(
                reason,
                "Ignoring ERR_SESSION_KICKED_NEW_DEVICE inside 5s post-login grace window"
            );
            return false;
        }
        if let Some(req_tok) = request_token.map(str::trim).filter(|t| !t.is_empty()) {
            let current = self.current_bearer_token();
            if current.as_deref() != Some(req_tok) {
                tracing::warn!(
                    reason,
                    "Ignoring stale ERR_SESSION_KICKED_NEW_DEVICE from superseded bearer token"
                );
                return false;
            }
        }
        self.clear_session_and_run_cleanup();

        let clean_reason = reason.trim();
        let final_reason = if clean_reason.is_empty() {
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
        } else {
            clean_reason
        };
        self.event_bus.emit(CoreEvent::SessionKickedNewDevice {
            reason: final_reason.to_string(),
            new_device_model,
            kicked_at,
        });
        true
    }

    /// Refresh JWT theo cơ chế single-flight (chỉ gọi `/api/v1/auth/refresh` 1 lần dù nhiều API cùng gặp 401).
    /// Kiểm tra `session_generation` và `sent_refresh_token` trước khi ghi đè token để tránh race với `login()`/`logout()`.
    pub async fn try_refresh_access_token(&self, stale_token: Option<&str>) -> Result<String, SoulLinkError> {
        let _guard = self.refresh_lock.lock().await;

        if let Some(current) = self.current_bearer_token()
            && (stale_token.is_some_and(|old| old != current)
                || (stale_token.is_none() && self.is_within_login_grace_window()))
        {
            return Ok(current);
        }

        let gen_at_start = self.session_generation.load(Ordering::Acquire);
        let refresh_token = self
            .session
            .read()
            .ok()
            .and_then(|s| s.refresh_token.clone())
            .map(|t| t.trim().to_string())
            .filter(|t| !t.is_empty());

        let Some(sent_refresh_token) = refresh_token else {
            if self.is_within_login_grace_window() {
                return Err(SoulLinkError::Api {
                    code: "ERR_AUTH_RETRY_GRACE".to_string(),
                    detail: "Phiên đăng nhập vừa được cập nhật, vui lòng thử lại.".to_string(),
                });
            }
            return Err(SoulLinkError::Api {
                code: "ERR_NOT_AUTHENTICATED".to_string(),
                detail: "Chưa đăng nhập phiên tài khoản hợp lệ.".to_string(),
            });
        };

        let is_session_superseded = || -> bool {
            if self.session_generation.load(Ordering::Acquire) != gen_at_start {
                return true;
            }
            let current_refresh = self
                .session
                .read()
                .ok()
                .and_then(|s| s.refresh_token.clone())
                .map(|t| t.trim().to_string())
                .filter(|t| !t.is_empty());
            current_refresh.as_deref() != Some(sent_refresh_token.as_str())
        };

        let path = obfstr!("/api/v1/auth/refresh").to_string();
        let outcome = match self
            .send_signed::<RefreshTokenRequest, AuthResponse>(
                reqwest::Method::POST,
                &path,
                Some(&RefreshTokenRequest {
                    refresh_token: sent_refresh_token.clone(),
                    device_id: Some(self.effective_device_id()),
                    device_model: self.effective_device_model(),
                }),
                None,
            )
            .await
        {
            Ok(ok) => ok,
            Err(SoulLinkError::Api { code, detail })
                if code == "ERR_SESSION_KICKED_NEW_DEVICE" =>
            {
                if is_session_superseded() {
                    if let Some(current) = self.current_bearer_token() {
                        return Ok(current);
                    }
                    return Err(SoulLinkError::Api {
                        code: "ERR_AUTH_RETRY_GRACE".to_string(),
                        detail: "Phiên đăng nhập đã thay đổi, bỏ qua phản hồi làm mới cũ.".to_string(),
                    });
                }
                self.handle_session_kicked_new_device_for_token(&detail, None, None, None);
                return Err(SoulLinkError::Api { code, detail });
            }
            Err(SoulLinkError::Api { code, detail })
                if matches!(
                    code.as_str(),
                    "HTTP_401" | "ERR_UNAUTHORIZED" | "ERR_TOKEN_EXPIRED" | "ERR_DEVICE_MISMATCH"
                ) =>
            {
                if is_session_superseded() || self.is_within_login_grace_window() {
                    if let Some(current) = self.current_bearer_token()
                        && stale_token.is_none_or(|old| old != current)
                    {
                        return Ok(current);
                    }
                    return Err(SoulLinkError::Api {
                        code: "ERR_AUTH_RETRY_GRACE".to_string(),
                        detail: "Phiên đăng nhập vừa được cập nhật, vui lòng thử lại.".to_string(),
                    });
                }
                self.clear_auth_tokens_and_emit_session_expired(&detail);
                return Err(SoulLinkError::Api {
                    code: "ERR_SESSION_EXPIRED".to_string(),
                    detail,
                });
            }
            Err(err) => return Err(err),
        };

        if is_session_superseded() {
            tracing::warn!("Ignoring refresh response because session generation or refresh token changed in-flight");
            if let Some(current) = self.current_bearer_token() {
                return Ok(current);
            }
            return Err(SoulLinkError::Api {
                code: "ERR_AUTH_RETRY_GRACE".to_string(),
                detail: "Phiên đăng nhập đã thay đổi trong lúc làm mới token.".to_string(),
            });
        }

        if outcome.status == reqwest::StatusCode::FORBIDDEN
            && !matches!(outcome.response.error_code.as_deref(), Some("ERR_DEVICE_MISMATCH"))
        {
            let code = outcome
                .response
                .error_code
                .unwrap_or_else(|| "ERR_FORBIDDEN".to_string());
            let detail = outcome
                .response
                .message
                .as_deref()
                .map(str::trim)
                .filter(|m| !m.is_empty())
                .unwrap_or("Yêu cầu làm mới phiên bị từ chối (403)")
                .to_string();
            return Err(SoulLinkError::Api { code, detail });
        }

        if matches!(
            outcome.response.error_code.as_deref(),
            Some("ERR_INVALID_SIGNATURE" | "ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
        ) {
            let code = outcome
                .response
                .error_code
                .unwrap_or_else(|| "ERR_INVALID_SIGNATURE".to_string());
            let detail = outcome
                .response
                .message
                .as_deref()
                .map(str::trim)
                .filter(|m| !m.is_empty())
                .unwrap_or("Chữ ký hoặc dấu thời gian yêu cầu làm mới phiên không hợp lệ")
                .to_string();
            return Err(SoulLinkError::Api { code, detail });
        }

        if outcome.status == reqwest::StatusCode::UNAUTHORIZED
            || matches!(
                outcome.response.error_code.as_deref(),
                Some("ERR_UNAUTHORIZED" | "ERR_TOKEN_EXPIRED" | "ERR_DEVICE_MISMATCH")
            )
        {
            if self.is_within_login_grace_window() {
                if let Some(current) = self.current_bearer_token()
                    && stale_token.is_none_or(|old| old != current)
                {
                    return Ok(current);
                }
                return Err(SoulLinkError::Api {
                    code: "ERR_AUTH_RETRY_GRACE".to_string(),
                    detail: "Phiên đăng nhập vừa được cập nhật, vui lòng thử lại.".to_string(),
                });
            }
            let msg = outcome
                .response
                .message
                .as_deref()
                .map(str::trim)
                .filter(|m| !m.is_empty())
                .unwrap_or("Refresh token has been revoked or expired")
                .to_string();
            self.clear_auth_tokens_and_emit_session_expired(&msg);
            return Err(SoulLinkError::Api {
                code: "ERR_SESSION_EXPIRED".to_string(),
                detail: msg,
            });
        }

        let auth = extract_api_data(
            outcome,
            "ERR_TOKEN_EXPIRED",
            "Không thể làm mới phiên đăng nhập",
        )?;

        if is_session_superseded() {
            tracing::warn!("Refusing to overwrite session with stale refresh token result");
            if let Some(current) = self.current_bearer_token() {
                return Ok(current);
            }
            return Err(SoulLinkError::Api {
                code: "ERR_AUTH_RETRY_GRACE".to_string(),
                detail: "Phiên đăng nhập đã thay đổi trong lúc làm mới token.".to_string(),
            });
        }

        if let Err(err) = self
            .update_session_async(|s| {
                s.access_token = Some(auth.access_token.clone());
                s.refresh_token = Some(auth.refresh_token.clone());
                s.user_id = Some(auth.user.id.to_string());
                s.username = Some(auth.user.username.clone());
                s.display_name = Some(auth.user.display_name.clone());
            })
            .await
        {
            tracing::error!(error = %err, "Failed to persist refreshed session tokens");
            return Err(err);
        }

        Ok(auth.access_token)
    }

    pub async fn authenticated_request<Req, Res>(
        &self,
        method: reqwest::Method,
        path: &str,
        body: Option<&Req>,
    ) -> Result<Res, SoulLinkError>
    where
        Req: Serialize,
        Res: DeserializeOwned,
    {
        self.authenticated_request_scoped(method, path, body, None)
            .await
    }

    pub async fn authenticated_request_scoped<Req, Res>(
        &self,
        method: reqwest::Method,
        path: &str,
        body: Option<&Req>,
        diagnostic_scope: Option<DiagnosticScope>,
    ) -> Result<Res, SoulLinkError>
    where
        Req: Serialize,
        Res: DeserializeOwned,
    {
        let endpoint = self.full_endpoint_url(path);
        let token = self
            .require_bearer_token("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.")
            .await?;

        let first = self
            .send_signed::<Req, Res>(method.clone(), path, body, Some(&token))
            .await;

        let outcome = match first {
            Ok(ok) => ok,
            Err(err) => {
                emit_http_diagnostic(&self.event_bus, diagnostic_scope, &endpoint, &err);
                return Err(err);
            }
        };

        let is_sig_or_clock_error = matches!(
            outcome.response.error_code.as_deref(),
            Some("ERR_INVALID_SIGNATURE" | "ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
        );
        let final_outcome = if !is_sig_or_clock_error
            && (outcome.status == reqwest::StatusCode::UNAUTHORIZED
                || (outcome.response.data.is_none()
                    && outcome.response.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED")))
        {
            match self.try_refresh_access_token(Some(&token)).await {
                Ok(new_token) => {
                    match self
                        .send_signed::<Req, Res>(method, path, body, Some(&new_token))
                        .await
                    {
                        Ok(retried) => retried,
                        Err(err) => {
                            emit_http_diagnostic(&self.event_bus, diagnostic_scope, &endpoint, &err);
                            return Err(err);
                        }
                    }
                }
                Err(refresh_err) => {
                    emit_http_diagnostic(&self.event_bus, diagnostic_scope, &endpoint, &refresh_err);
                    return Err(refresh_err);
                }
            }
        } else {
            outcome
        };

        let result = extract_api_data(final_outcome, "ERR_API", "Yêu cầu API thất bại");
        match &result {
            Ok(_) => clear_http_diagnostic(&self.event_bus, diagnostic_scope, &endpoint),
            Err(err) => emit_http_diagnostic(&self.event_bus, diagnostic_scope, &endpoint, err),
        }
        result
    }

    pub async fn authenticated_binary_post<Res: DeserializeOwned>(
        &self,
        path: &str,
        content_type: &str,
        bytes: Vec<u8>,
    ) -> Result<Res, SoulLinkError> {
        let token = self
            .require_bearer_token("Bạn chưa đăng nhập phiên tài khoản hợp lệ")
            .await?;

        let outcome = self
            .send_signed_raw::<Res>(
                reqwest::Method::POST,
                path,
                bytes.clone(),
                Some(content_type),
                Some(&token),
            )
            .await?;

        let is_sig_or_clock_error = matches!(
            outcome.response.error_code.as_deref(),
            Some("ERR_INVALID_SIGNATURE" | "ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
        );
        let final_outcome = if !is_sig_or_clock_error
            && (outcome.status == reqwest::StatusCode::UNAUTHORIZED
                || (outcome.response.data.is_none()
                    && outcome.response.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED")))
        {
            let new_token = self.try_refresh_access_token(Some(&token)).await?;
            self.send_signed_raw::<Res>(
                reqwest::Method::POST,
                path,
                bytes,
                Some(content_type),
                Some(&new_token),
            )
            .await?
        } else {
            outcome
        };

        extract_api_data(final_outcome, "ERR_UPLOAD", "Tải tệp lên thất bại")
    }

    async fn compute_file_sha256_and_len(file_path: &Path) -> Result<(String, u64), SoulLinkError> {
        let mut file = tokio::fs::File::open(file_path).await.map_err(|err| {
            SoulLinkError::Storage {
                reason: format!("Không thể mở tệp {}: {err}", file_path.display()),
            }
        })?;
        let meta = file.metadata().await.map_err(|err| SoulLinkError::Storage {
            reason: format!("Không thể đọc kích thước tệp {}: {err}", file_path.display()),
        })?;
        let total_len = meta.len();
        let mut hasher = Sha256::new();
        let mut buf = vec![0_u8; 64 * 1024];
        loop {
            let n = file.read(&mut buf).await.map_err(|err| SoulLinkError::Storage {
                reason: format!("Lỗi đọc tệp {}: {err}", file_path.display()),
            })?;
            if n == 0 {
                break;
            }
            hasher.update(&buf[..n]);
        }
        Ok((hex::encode(hasher.finalize()), total_len))
    }

    async fn send_signed_file_raw<Res: DeserializeOwned>(
        &self,
        path: &str,
        file_path: &Path,
        body_sha256_hex: &str,
        content_len: u64,
        content_type: &str,
        bearer: &str,
    ) -> Result<SignedApiOutcome<Res>, SoulLinkError> {
        if !self.clock_synced.load(Ordering::Relaxed) {
            let _ = self.sync_server_time_offset().await;
        }

        let url = self.full_endpoint_url(path);
        let parsed_url = reqwest::Url::parse(&url).map_err(|err| SoulLinkError::InvalidInput {
            reason: format!("URL không hợp lệ ({url}): {err}"),
        })?;
        let sign_path = Self::canonical_sign_path_from_url(&parsed_url);
        let mut did_resync_clock = false;

        for attempt in 0..2usize {
            let mut headers = self.build_signed_headers_from_digest(
                "POST",
                &sign_path,
                body_sha256_hex,
                Some(content_type),
                Some(bearer),
            )?;
            if let Ok(hv) = HeaderValue::from_str(&content_len.to_string()) {
                headers.insert(CONTENT_LENGTH, hv);
            }
            let secret_fp = self.hmac_secret_fingerprint(&self.vault.hmac_secret());
            let trace = ZeroTrustDebugTrace::capture(
                &headers,
                "POST",
                &sign_path,
                body_sha256_hex,
                content_len as usize,
                secret_fp,
            );
            trace.log_request_if_debug();

            let file = tokio::fs::File::open(file_path).await.map_err(|err| {
                SoulLinkError::Storage {
                    reason: format!("Không thể mở tệp để stream {}: {err}", file_path.display()),
                }
            })?;
            let stream = ReaderStream::with_capacity(file, 64 * 1024);
            let body = reqwest::Body::wrap_stream(stream);

            let resp = self
                .http
                .post(parsed_url.clone())
                .timeout(Duration::from_secs(240))
                .headers(headers)
                .body(body)
                .send()
                .await
                .map_err(|err| SoulLinkError::Network {
                    reason: format_reqwest_error(&err, &url),
                })?;

            let status = resp.status();
            self.update_clock_offset_from_headers(resp.headers());
            let raw_body = read_text_limited(resp, MAX_JSON_BODY_BYTES, &url).await?;

            let mut parsed = parse_api_json_response::<Res>(status, &raw_body, &url)?;
            trace.handle_invalid_signature(status, &url, &mut parsed);
            if (status == reqwest::StatusCode::UNAUTHORIZED || status == reqwest::StatusCode::FORBIDDEN)
                && (parsed.error_code.as_deref() == Some("ERR_SESSION_KICKED_NEW_DEVICE")
                    || raw_body.contains("\"ERR_SESSION_KICKED_NEW_DEVICE\""))
            {
                let detail_msg = parsed
                    .message
                    .clone()
                    .filter(|m| !m.trim().is_empty())
                    .unwrap_or_else(|| {
                        "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                            .to_string()
                    });
                self.handle_session_kicked_new_device_for_token(
                    &detail_msg,
                    Some(bearer),
                    None,
                    None,
                );
                return Err(SoulLinkError::Api {
                    code: "ERR_SESSION_KICKED_NEW_DEVICE".to_string(),
                    detail: detail_msg,
                });
            }
            if !did_resync_clock
                && status == reqwest::StatusCode::UNAUTHORIZED
                && parsed.error_code.as_deref() == Some("ERR_TIMESTAMP_EXPIRED")
            {
                did_resync_clock = true;
                if self.sync_server_time_offset().await.is_ok() && attempt == 0 {
                    continue;
                }
            }

            return Ok(SignedApiOutcome {
                status,
                url,
                response: parsed,
            });
        }

        Err(SoulLinkError::Network {
            reason: format!("Request failed after retries: {url}"),
        })
    }

    /// Streams a file directly from disk to HTTP (`tokio::fs::File` + `ReaderStream` + `reqwest::Body::wrap_stream`)
    /// without buffering the entire file payload into RAM.
    pub async fn authenticated_binary_post_file<Res: DeserializeOwned>(
        &self,
        path: &str,
        content_type: &str,
        file_path: &Path,
    ) -> Result<Res, SoulLinkError> {
        let token = self
            .require_bearer_token("Bạn chưa đăng nhập phiên tài khoản hợp lệ")
            .await?;

        let (body_sha256_hex, content_len) = Self::compute_file_sha256_and_len(file_path).await?;
        let outcome = self
            .send_signed_file_raw::<Res>(
                path,
                file_path,
                &body_sha256_hex,
                content_len,
                content_type,
                &token,
            )
            .await?;

        let is_sig_or_clock_error = matches!(
            outcome.response.error_code.as_deref(),
            Some("ERR_INVALID_SIGNATURE" | "ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
        );
        let final_outcome = if !is_sig_or_clock_error
            && (outcome.status == reqwest::StatusCode::UNAUTHORIZED
                || (outcome.response.data.is_none()
                    && outcome.response.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED")))
        {
            let new_token = self.try_refresh_access_token(Some(&token)).await?;
            self.send_signed_file_raw::<Res>(
                path,
                file_path,
                &body_sha256_hex,
                content_len,
                content_type,
                &new_token,
            )
            .await?
        } else {
            outcome
        };

        extract_api_data(final_outcome, "ERR_UPLOAD", "Tải tệp lên thất bại")
    }

    pub async fn send_signed_video_chunk(
        &self,
        upload_id: &str,
        chunk_index: u32,
        total_chunks: u32,
        chunk_bytes: &[u8],
    ) -> Result<u64, SoulLinkError> {
        let parsed_upload_id = uuid::Uuid::parse_str(upload_id.trim()).map_err(|_| {
            SoulLinkError::InvalidInput {
                reason: "upload_id không hợp lệ".to_string(),
            }
        })?;
        let chunk_path = format!(
            "{}/{parsed_upload_id}/{chunk_index}",
            obfstr!("/api/v1/media/video/chunk")
        );
        let url = self.full_endpoint_url(&chunk_path);
        let chunk_timeout = Duration::from_secs(120);

        let mut token = self
            .require_bearer_token("Bạn chưa đăng nhập phiên tài khoản hợp lệ")
            .await?;

        let mut last_err: Option<SoulLinkError> = None;
        let max_attempts = 4usize; // 1 lần đầu + tối đa 3 lần retry
        for attempt in 0..max_attempts {
            if !self.clock_synced.load(Ordering::Relaxed) {
                let _ = self.sync_server_time_offset().await;
            }
            let headers = self.build_signed_headers(
                "POST",
                &chunk_path,
                chunk_bytes,
                Some("application/octet-stream"),
                Some(&token),
            )?;

            let started = std::time::Instant::now();
            let resp = match self
                .http
                .post(&url)
                .timeout(chunk_timeout)
                .headers(headers)
                .body(chunk_bytes.to_vec())
                .send()
                .await
            {
                Ok(r) => r,
                Err(err) => {
                    let elapsed_ms = started.elapsed().as_millis();
                    let net_err = SoulLinkError::Network {
                        reason: format_reqwest_error(&err, &url),
                    };
                    tracing::warn!(
                        upload_id = %parsed_upload_id,
                        chunk = chunk_index,
                        total_chunks = total_chunks,
                        chunk_bytes = chunk_bytes.len(),
                        elapsed_ms = %elapsed_ms,
                        attempt = attempt + 1,
                        max_attempts = max_attempts,
                        error = %err,
                        "Meyin: Upload video chunk gặp lỗi mạng/timeout"
                    );
                    last_err = Some(net_err);
                    if attempt + 1 < max_attempts && is_retryable_reqwest_error(&err) {
                        tokio::time::sleep(Duration::from_secs((attempt as u64) + 1)).await;
                        continue;
                    }
                    break;
                }
            };

            let status = resp.status();
            let elapsed_ms = started.elapsed().as_millis();
            self.update_clock_offset_from_headers(resp.headers());
            let raw_body = read_text_limited(resp, MAX_JSON_BODY_BYTES, &url).await?;

            if status == reqwest::StatusCode::UNAUTHORIZED {
                if raw_body.contains("\"ERR_SESSION_KICKED_NEW_DEVICE\"") {
                    let detail = serde_json::from_str::<crate::ApiResponse<serde_json::Value>>(&raw_body)
                        .ok()
                        .and_then(|r| r.message)
                        .filter(|m| !m.trim().is_empty())
                        .unwrap_or_else(|| {
                            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                                .to_string()
                        });
                    self.handle_session_kicked_new_device_for_token(
                        &detail,
                        Some(&token),
                        None,
                        None,
                    );
                    return Err(SoulLinkError::Api {
                        code: "ERR_SESSION_KICKED_NEW_DEVICE".to_string(),
                        detail,
                    });
                }
                if let Ok(parsed_err) =
                    serde_json::from_str::<crate::ApiResponse<serde_json::Value>>(&raw_body)
                {
                    if matches!(
                        parsed_err.error_code.as_deref(),
                        Some("ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
                    ) {
                        let _ = self.sync_server_time_offset().await;
                        continue;
                    }
                    if parsed_err.error_code.as_deref() == Some("ERR_INVALID_SIGNATURE") {
                        let detail = parsed_err
                            .message
                            .filter(|m| !m.trim().is_empty())
                            .unwrap_or_else(|| "Invalid Zero-Trust signature".to_string());
                        return Err(SoulLinkError::Api {
                            code: "ERR_INVALID_SIGNATURE".to_string(),
                            detail,
                        });
                    }
                }
                match self.try_refresh_access_token(Some(&token)).await {
                    Ok(new_tok) => {
                        token = new_tok;
                        continue;
                    }
                    Err(refresh_err) => {
                        if is_session_expired_error(&refresh_err) {
                            return Err(refresh_err);
                        }
                    }
                }
            }

            if is_retryable_status(status.as_u16()) && attempt + 1 < max_attempts {
                tracing::warn!(
                    upload_id = %parsed_upload_id,
                    chunk = chunk_index,
                    total_chunks = total_chunks,
                    chunk_bytes = chunk_bytes.len(),
                    elapsed_ms = %elapsed_ms,
                    http_status = status.as_u16(),
                    attempt = attempt + 1,
                    max_attempts = max_attempts,
                    "Meyin: Upload video chunk nhận HTTP tạm thời, sẽ retry"
                );
                tokio::time::sleep(Duration::from_secs((attempt as u64) + 1)).await;
                continue;
            }

            let parsed =
                parse_api_json_response::<shared_types::VideoChunkUploadResponse>(status, &raw_body, &url)?;
            let outcome = SignedApiOutcome {
                status,
                url: url.clone(),
                response: parsed,
            };
            let res = extract_api_data(
                outcome,
                "ERR_VIDEO_CHUNK",
                &format!("Tải lên mảnh video {chunk_index}/{total_chunks} thất bại"),
            )?;
            tracing::info!(
                upload_id = %parsed_upload_id,
                chunk = chunk_index,
                total_chunks = total_chunks,
                chunk_bytes = chunk_bytes.len(),
                elapsed_ms = %elapsed_ms,
                http_status = status.as_u16(),
                attempt = attempt + 1,
                "Meyin: Upload video chunk thành công"
            );
            clear_http_diagnostic(&self.event_bus, Some(DiagnosticScope::VideoUpload), &url);
            return Ok(res.received_bytes);
        }

        let err = last_err.unwrap_or_else(|| SoulLinkError::Network {
            reason: format!("Upload chunk {chunk_index}/{total_chunks} thất bại tại {url}"),
        });
        if is_retryable_error(&err) || !matches!(err, SoulLinkError::InvalidInput { .. }) {
            emit_http_diagnostic(&self.event_bus, Some(DiagnosticScope::VideoUpload), &url, &err);
        }
        Err(err)
    }

    fn resolve_external_or_protected_target(
        &self,
        url_or_path: &str,
    ) -> Result<(reqwest::Url, bool), SoulLinkError> {
        let trimmed = url_or_path.trim();
        if trimmed.is_empty() {
            return Err(SoulLinkError::InvalidInput {
                reason: "URL ảnh/video trống".to_string(),
            });
        }

        let base_url = self
            .api_base_url
            .read()
            .map(|g| g.trim_end_matches('/').to_string())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let parsed_base =
            reqwest::Url::parse(&base_url).map_err(|err| SoulLinkError::InvalidInput {
                reason: format!("Base URL không hợp lệ ({base_url}): {err}"),
            })?;

        let has_explicit_http_scheme = trimmed
            .get(..7)
            .is_some_and(|p| p.eq_ignore_ascii_case("http://"))
            || trimmed
                .get(..8)
                .is_some_and(|p| p.eq_ignore_ascii_case("https://"));

        let target_url_str = if has_explicit_http_scheme {
            trimmed.to_string()
        } else {
            if let Ok(other_scheme) = reqwest::Url::parse(trimmed) {
                return Err(SoulLinkError::InvalidInput {
                    reason: format!("Scheme URL không được hỗ trợ: {}", other_scheme.scheme()),
                });
            }
            self.full_endpoint_url(trimmed)
        };

        let parsed_target =
            reqwest::Url::parse(&target_url_str).map_err(|err| SoulLinkError::InvalidInput {
                reason: format!("URL không hợp lệ ({target_url_str}): {err}"),
            })?;

        let is_protected = Self::url_matches_base_origin(&parsed_base, &parsed_target);
        Ok((parsed_target, is_protected))
    }

    async fn send_external_or_protected_get(
        &self,
        url_or_path: &str,
        request_timeout: Duration,
    ) -> Result<(reqwest::Response, String), SoulLinkError> {
        self.send_external_or_protected_get_with_range(url_or_path, request_timeout, None, false)
            .await
    }

    async fn send_external_or_protected_get_with_range(
        &self,
        url_or_path: &str,
        request_timeout: Duration,
        range_header: Option<&str>,
        allow_non_success: bool,
    ) -> Result<(reqwest::Response, String), SoulLinkError> {
        let (parsed_target, is_protected) = self.resolve_external_or_protected_target(url_or_path)?;

        if !is_protected {
            // External domain/origin: NEVER attach Bearer token, device ID, access key, or HMAC headers.
            let target_url = parsed_target.as_str().to_string();
            let max_external_attempts = 3usize;
            for attempt in 0..max_external_attempts {
                let mut req = self.http.get(&target_url).timeout(request_timeout);
                if let Some(range_val) = range_header {
                    req = req.header(reqwest::header::RANGE, range_val);
                }
                let resp = match req.send().await {
                    Ok(r) => r,
                    Err(err) => {
                        let mapped = SoulLinkError::Network {
                            reason: format_reqwest_error(&err, &target_url),
                        };
                        if is_retryable_reqwest_error(&err) && attempt + 1 < max_external_attempts {
                            let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                            tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                            continue;
                        }
                        return Err(mapped);
                    }
                };
                let status = resp.status();
                if is_retryable_status(status.as_u16()) && attempt + 1 < max_external_attempts {
                    let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                    tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                    continue;
                }
                if !allow_non_success && !status.is_success() {
                    return Err(SoulLinkError::Api {
                        code: format!("HTTP_{}", status.as_u16()),
                        detail: format!("Tải tệp thất bại (HTTP {}) từ {target_url}", status.as_u16()),
                    });
                }
                return Ok((resp, target_url));
            }
            return Err(SoulLinkError::Network {
                reason: format!("Tải tệp thất bại sau nhiều lần thử tại {target_url}"),
            });
        }

        if !self.clock_synced.load(Ordering::Relaxed) {
            let _ = self.sync_server_time_offset().await;
        }

        let sign_path = Self::canonical_sign_path_from_url(&parsed_target);
        let target_url = parsed_target.as_str().to_string();
        let mut token = self
            .require_bearer_token("Bạn chưa đăng nhập phiên tài khoản hợp lệ")
            .await?;

        let max_attempts = 4usize;
        let mut did_resync_clock = false;
        let mut did_refresh_token = false;
        for attempt in 0..max_attempts {
            // Protected server request: attach Zero-Trust HMAC headers (x-device-id, x-timestamp,
            // x-nonce, x-signature), x-access-key, and Bearer token via build_signed_headers.
            let headers = self.build_signed_headers(
                "GET",
                &sign_path,
                b"",
                None,
                Some(&token),
            )?;

            let mut req = self
                .http
                .get(&target_url)
                .timeout(request_timeout)
                .headers(headers);
            if let Some(range_val) = range_header {
                req = req.header(reqwest::header::RANGE, range_val);
            }

            let resp = match req.send().await {
                Ok(r) => r,
                Err(err) => {
                    let mapped = SoulLinkError::Network {
                        reason: format_reqwest_error(&err, &target_url),
                    };
                    if is_retryable_reqwest_error(&err) && attempt + 1 < max_attempts {
                        let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                        tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                        continue;
                    }
                    return Err(mapped);
                }
            };

            let status = resp.status();
            self.update_clock_offset_from_headers(resp.headers());
            if status == reqwest::StatusCode::UNAUTHORIZED {
                let err_body = read_text_limited(resp, MAX_JSON_BODY_BYTES, &target_url)
                    .await
                    .unwrap_or_default();
                if err_body.contains("ERR_SESSION_KICKED_NEW_DEVICE") {
                    let detail = serde_json::from_str::<crate::ApiResponse<serde_json::Value>>(&err_body)
                        .ok()
                        .and_then(|r| r.message)
                        .filter(|m| !m.trim().is_empty())
                        .unwrap_or_else(|| {
                            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                                .to_string()
                        });
                    self.handle_session_kicked_new_device_for_token(
                        &detail,
                        Some(&token),
                        None,
                        None,
                    );
                    return Err(SoulLinkError::Api {
                        code: "ERR_SESSION_KICKED_NEW_DEVICE".to_string(),
                        detail,
                    });
                }
                let is_sig_error = err_body.contains("ERR_INVALID_SIGNATURE");
                if is_sig_error {
                    let snippet: String = err_body.trim().chars().take(200).collect();
                    let detail = if snippet.is_empty() {
                        format!("Chữ ký Zero-Trust không hợp lệ (HTTP 401) tại {target_url}")
                    } else {
                        format!("Chữ ký Zero-Trust không hợp lệ (HTTP 401) tại {target_url}: {snippet}")
                    };
                    return Err(SoulLinkError::Api {
                        code: "ERR_INVALID_SIGNATURE".to_string(),
                        detail,
                    });
                }
                let is_clock_error = err_body.contains("ERR_TIMESTAMP_EXPIRED")
                    || err_body.contains("ERR_REQUEST_EXPIRED")
                    || err_body.contains("Request Expired");
                if is_clock_error && !did_resync_clock && attempt + 1 < max_attempts {
                    did_resync_clock = true;
                    if self.sync_server_time_offset().await.is_ok() {
                        continue;
                    }
                }
                if !is_clock_error && !did_refresh_token && attempt + 1 < max_attempts {
                    did_refresh_token = true;
                    token = self.try_refresh_access_token(Some(&token)).await?;
                    continue;
                }
                let snippet: String = err_body.trim().chars().take(200).collect();
                let detail = if snippet.is_empty() {
                    format!("Tải tệp thất bại (HTTP 401) tại {target_url}")
                } else {
                    format!("Tải tệp thất bại (HTTP 401) tại {target_url}: {snippet}")
                };
                return Err(SoulLinkError::Api {
                    code: "ERR_UNAUTHORIZED".to_string(),
                    detail,
                });
            }
            if is_retryable_status(status.as_u16()) && attempt + 1 < max_attempts {
                let backoff_ms = if attempt == 0 { 800u64 } else { 1500u64 };
                tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                continue;
            }
            if !allow_non_success && !status.is_success() {
                return Err(SoulLinkError::Api {
                    code: format!("HTTP_{}", status.as_u16()),
                    detail: format!(
                        "Tải tệp thất bại (HTTP {}) tại {target_url}",
                        status.as_u16()
                    ),
                });
            }
            return Ok((resp, target_url));
        }

        Err(SoulLinkError::Api {
            code: "ERR_UNAUTHORIZED".to_string(),
            detail: "Không thể tải tệp được bảo vệ sau khi làm mới token".to_string(),
        })
    }

    async fn stream_response_to_file(
        resp: reqwest::Response,
        dest_path: &Path,
        target_url: &str,
    ) -> Result<u64, SoulLinkError> {
        if dest_path.as_os_str().is_empty() {
            return Err(SoulLinkError::InvalidInput {
                reason: "Đường dẫn đích lưu tệp trống".to_string(),
            });
        }
        let parent_dir = dest_path
            .parent()
            .filter(|p| !p.as_os_str().is_empty())
            .unwrap_or_else(|| Path::new("."));
        tokio::fs::create_dir_all(parent_dir)
            .await
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Không thể tạo thư mục đích {}: {err}", parent_dir.display()),
            })?;

        let tmp_name = format!(
            ".{}.part.{}",
            dest_path
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("media"),
            uuid::Uuid::new_v4().simple()
        );
        let tmp_path = parent_dir.join(tmp_name);

        let file = tokio::fs::File::create(&tmp_path)
            .await
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Không thể tạo tệp tạm {}: {err}", tmp_path.display()),
            })?;
        let mut writer = tokio::io::BufWriter::with_capacity(64 * 1024, file);
        let mut stream = resp.bytes_stream();
        let mut total_bytes: u64 = 0;

        while let Some(chunk_res) = stream.next().await {
            let chunk = match chunk_res {
                Ok(c) => c,
                Err(err) => {
                    drop(writer);
                    let _ = tokio::fs::remove_file(&tmp_path).await;
                    return Err(SoulLinkError::Network {
                        reason: format!("Lỗi luồng tải tệp tại {target_url}: {err}"),
                    });
                }
            };
            if chunk.is_empty() {
                continue;
            }
            if let Err(err) = writer.write_all(&chunk).await {
                drop(writer);
                let _ = tokio::fs::remove_file(&tmp_path).await;
                return Err(SoulLinkError::Storage {
                    reason: format!("Không thể ghi chunk ra đĩa {}: {err}", tmp_path.display()),
                });
            }
            total_bytes = total_bytes.saturating_add(chunk.len() as u64);
        }

        if let Err(err) = writer.flush().await {
            drop(writer);
            let _ = tokio::fs::remove_file(&tmp_path).await;
            return Err(SoulLinkError::Storage {
                reason: format!("Không thể flush tệp tải về {}: {err}", tmp_path.display()),
            });
        }
        drop(writer);

        if let Err(err) = tokio::fs::rename(&tmp_path, dest_path).await {
            let _ = tokio::fs::remove_file(&tmp_path).await;
            return Err(SoulLinkError::Storage {
                reason: format!("Không thể lưu tệp hoàn chỉnh {}: {err}", dest_path.display()),
            });
        }

        Ok(total_bytes)
    }

    /// Tải dữ liệu media trực tiếp xuống đĩa bằng streaming chunked (`bytes_stream()` + `AsyncWriteExt`),
    /// không giữ toàn bộ nội dung tệp trong RAM.
    pub async fn fetch_external_or_protected_to_file(
        &self,
        url_or_path: &str,
        dest_path: &Path,
    ) -> Result<u64, SoulLinkError> {
        let (resp, target_url) = self
            .send_external_or_protected_get(url_or_path, Duration::from_secs(300))
            .await?;
        Self::stream_response_to_file(resp, dest_path, &target_url).await
    }

    /// Tải dữ liệu nhỏ (JSON/API hoặc payload ngắn) từ đường dẫn bảo vệ của SoulLink hoặc URL công khai bên ngoài.
    pub async fn fetch_external_or_protected_bytes(&self, url_or_path: &str) -> Result<Vec<u8>, SoulLinkError> {
        let (resp, target_url) = self
            .send_external_or_protected_get(url_or_path, Duration::from_secs(25))
            .await?;
        let bytes = read_body_limited(resp, MAX_MEDIA_BODY_BYTES, &target_url).await?;
        Ok(bytes)
    }

    /// Tải một dải byte (`Range: bytes=start-end`) qua client có SSL Pinning, kèm metadata response.
    pub async fn fetch_external_or_protected_range_with_meta(
        &self,
        url_or_path: &str,
        start_byte: u64,
        end_byte: Option<u64>,
    ) -> Result<crate::ProtectedMediaRangeResult, SoulLinkError> {
        if let Some(end) = end_byte {
            if end < start_byte {
                return Err(SoulLinkError::InvalidInput {
                    reason: format!("Khoảng byte không hợp lệ ({start_byte}..={end})"),
                });
            }
            let span = end.saturating_sub(start_byte).saturating_add(1);
            if span > MAX_MEDIA_BODY_BYTES as u64 {
                return Err(SoulLinkError::InvalidInput {
                    reason: format!("Khoảng byte vượt giới hạn ({span} bytes)"),
                });
            }
        }
        let range_header = match end_byte {
            Some(end) => format!("bytes={start_byte}-{end}"),
            None => format!("bytes={start_byte}-"),
        };
        let (resp, target_url) = self
            .send_external_or_protected_get_with_range(
                url_or_path,
                Duration::from_secs(25),
                Some(&range_header),
                true,
            )
            .await?;
        let status_code = resp.status().as_u16();
        let content_range = resp
            .headers()
            .get(reqwest::header::CONTENT_RANGE)
            .and_then(|v| v.to_str().ok())
            .map(ToString::to_string);
        let content_type = resp
            .headers()
            .get(reqwest::header::CONTENT_TYPE)
            .and_then(|v| v.to_str().ok())
            .map(ToString::to_string);
        let bytes = if (200..300).contains(&status_code) {
            read_body_limited(resp, MAX_MEDIA_BODY_BYTES, &target_url).await?
        } else {
            Vec::new()
        };
        Ok(crate::ProtectedMediaRangeResult {
            status_code,
            content_range,
            content_type,
            bytes,
        })
    }

    /// Tải một dải byte (`Range: bytes=start-end`) qua client có SSL Pinning và báo lỗi nếu HTTP không thành công.
    pub async fn fetch_external_or_protected_range(
        &self,
        url_or_path: &str,
        start_byte: u64,
        end_byte: u64,
    ) -> Result<Vec<u8>, SoulLinkError> {
        let res = self
            .fetch_external_or_protected_range_with_meta(url_or_path, start_byte, Some(end_byte))
            .await?;
        if !(200..300).contains(&res.status_code) {
            return Err(SoulLinkError::Api {
                code: format!("HTTP_{}", res.status_code),
                detail: format!("Tải dải dữ liệu thất bại (HTTP {})", res.status_code),
            });
        }
        Ok(res.bytes)
    }

    /// Gửi request API tổng quát (GET/POST/PUT/PATCH/DELETE) có ký Zero-Trust HMAC + SSL Pinning,
    /// trả về nguyên JSON response body dạng chuỗi.
    pub async fn send_signed_api_request(
        &self,
        method: &str,
        path: &str,
        json_body: Option<&str>,
    ) -> Result<String, SoulLinkError> {
        let upper_method = method.trim().to_ascii_uppercase();
        let parsed_method = match upper_method.as_str() {
            "GET" => reqwest::Method::GET,
            "HEAD" => reqwest::Method::HEAD,
            "POST" => reqwest::Method::POST,
            "PUT" => reqwest::Method::PUT,
            "PATCH" => reqwest::Method::PATCH,
            "DELETE" => reqwest::Method::DELETE,
            _ => {
                return Err(SoulLinkError::InvalidInput {
                    reason: format!("HTTP method không được hỗ trợ: {method}"),
                });
            }
        };

        let (_, is_protected) = self.resolve_external_or_protected_target(path)?;
        if !is_protected {
            return Err(SoulLinkError::InvalidInput {
                reason: "Không cho phép gửi Auth/HMAC header tới domain ngoài máy chủ Meyin"
                    .to_string(),
            });
        }
        let (parsed_target, _) = self.resolve_external_or_protected_target(path)?;
        let clean_path = Self::canonical_sign_path_from_url(&parsed_target);

        let token = self
            .require_bearer_token("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.")
            .await?;

        let (body_bytes, content_type) = match json_body {
            Some(raw) => (raw.as_bytes().to_vec(), Some("application/json")),
            None => (Vec::new(), None),
        };

        let outcome = self
            .send_signed_raw::<serde_json::Value>(
                parsed_method.clone(),
                &clean_path,
                body_bytes.clone(),
                content_type,
                Some(&token),
            )
            .await?;

        let is_sig_or_clock_error = matches!(
            outcome.response.error_code.as_deref(),
            Some("ERR_INVALID_SIGNATURE" | "ERR_TIMESTAMP_EXPIRED" | "ERR_REQUEST_EXPIRED")
        );
        let final_outcome = if !is_sig_or_clock_error
            && (outcome.status == reqwest::StatusCode::UNAUTHORIZED
                || (outcome.response.data.is_none()
                    && outcome.response.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED")))
        {
            let new_token = self.try_refresh_access_token(Some(&token)).await?;
            self.send_signed_raw::<serde_json::Value>(
                parsed_method,
                &clean_path,
                body_bytes,
                content_type,
                Some(&new_token),
            )
            .await?
        } else {
            outcome
        };

        if !final_outcome.status.is_success() {
            let err_code = final_outcome
                .response
                .error_code
                .clone()
                .unwrap_or_else(|| format!("HTTP_{}", final_outcome.status.as_u16()));
            let detail = final_outcome
                .response
                .message
                .clone()
                .filter(|m| !m.trim().is_empty())
                .unwrap_or_else(|| format!("Yêu cầu API thất bại (HTTP {})", final_outcome.status.as_u16()));
            return Err(SoulLinkError::Api {
                code: err_code,
                detail,
            });
        }

        serde_json::to_string(&final_outcome.response).map_err(|err| SoulLinkError::InvalidInput {
            reason: format!("Không thể serialize JSON phản hồi: {err}"),
        })
    }

    /// Đo độ trễ nhẹ tới `/api/v1/health` qua `reqwest::Client` đã bật SSL Pinning (không gửi Auth/HMAC).
    pub async fn probe_health_latency(&self) -> Result<crate::HealthProbeResult, SoulLinkError> {
        let probe_url = self.full_endpoint_url(obfstr!("/api/v1/health"));
        let started = std::time::Instant::now();
        let mut resp = self
            .http
            .get(&probe_url)
            .timeout(Duration::from_secs(4))
            .header(reqwest::header::ACCEPT, "application/json")
            .header(reqwest::header::RANGE, "bytes=0-16383")
            .header(reqwest::header::CONNECTION, "close")
            .send()
            .await
            .map_err(|err| SoulLinkError::Network {
                reason: format_reqwest_error(&err, &probe_url),
            })?;

        let status_code = resp.status().as_u16();
        let mut read_bytes = 0usize;
        while let Ok(Some(chunk)) = resp.chunk().await {
            read_bytes = read_bytes.saturating_add(chunk.len());
            if read_bytes >= 16 * 1024 {
                break;
            }
        }
        let rtt_ms = started.elapsed().as_millis().max(1) as u64;
        Ok(crate::HealthProbeResult {
            status_code,
            rtt_ms,
        })
    }

    pub async fn submit_device_telemetry(
        &self,
        input: DeviceTelemetryInput,
    ) -> Result<DeviceTelemetrySubmitResult, SoulLinkError> {
        let bearer = self.current_bearer_token();
        let is_authenticated = bearer.is_some();
        let path = if is_authenticated {
            obfstr!("/api/v1/telemetry/device").to_string()
        } else {
            obfstr!("/api/telemetry/device/anonymous").to_string()
        };
        let endpoint = self.full_endpoint_url(&path);
        let session_uid = if is_authenticated {
            let uid = self.current_user_id();
            if uid.trim().is_empty() {
                None
            } else {
                Some(uid)
            }
        } else {
            None
        };
        let payload = DeviceTelemetryRequest {
            device_id: self.effective_device_id(),
            user_id: if is_authenticated {
                input
                    .user_id
                    .filter(|u| !u.trim().is_empty())
                    .or(session_uid)
            } else {
                None
            },
            manufacturer: input.manufacturer,
            model: input.model,
            brand: input.brand,
            device_code: input.device_code,
            board: input.board,
            hardware: input.hardware,
            os_version: input.os_version,
            sdk_int: input.sdk_int,
            security_patch: input.security_patch,
            total_ram_mb: input.total_ram_mb,
            cpu_cores: input.cpu_cores,
            cpu_abi: input.cpu_abi,
            screen_info: input.screen_info,
            is_emulator: input.is_emulator,
            emulator_score: input.emulator_score,
        };

        let outcome = match self
            .send_signed::<DeviceTelemetryRequest, DeviceTelemetryResponse>(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                bearer.as_deref(),
            )
            .await
        {
            Ok(out) => out,
            Err(err) => {
                emit_http_diagnostic(&self.event_bus, Some(DiagnosticScope::Telemetry), &endpoint, &err);
                return Err(err);
            }
        };

        match extract_api_data(outcome, "ERR_TELEMETRY", "Gửi telemetry thiết bị thất bại") {
            Ok(res) => {
                clear_http_diagnostic(&self.event_bus, Some(DiagnosticScope::Telemetry), &endpoint);
                Ok(DeviceTelemetrySubmitResult {
                    recorded: res.recorded,
                    last_seen_at: res.last_seen_at.to_rfc3339(),
                })
            }
            Err(err) => {
                emit_http_diagnostic(&self.event_bus, Some(DiagnosticScope::Telemetry), &endpoint, &err);
                Err(err)
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::error::DiagnosticScope;
    use crate::network::error_mapper::{classify_diagnostic_scope, is_retryable_status};
    use crate::network::signing::parse_api_json_response;

    #[test]
    fn classifies_404_bookmarks_and_feed_into_diagnostic_scopes() {
        assert_eq!(
            classify_diagnostic_scope("https://api.soullink.vn/api/v1/users/me/bookmarks"),
            Some(DiagnosticScope::Bookmarks)
        );
        assert_eq!(
            classify_diagnostic_scope("/api/v1/posts/feed"),
            Some(DiagnosticScope::Feed)
        );
        assert_eq!(
            classify_diagnostic_scope("/api/v1/stories"),
            Some(DiagnosticScope::Stories)
        );
    }

    #[test]
    fn extracts_404_error_for_bookmarks_without_panicking() {
        let url = "https://api.soullink.vn/api/v1/users/me/bookmarks";
        let parsed = parse_api_json_response::<Vec<serde_json::Value>>(
            reqwest::StatusCode::NOT_FOUND,
            r#"{"success":false,"error_code":"NOT_FOUND","message":"Route not found"}"#,
            url,
        )
        .expect("structured 404 JSON");
        let outcome = SignedApiOutcome {
            status: reqwest::StatusCode::NOT_FOUND,
            url: url.to_string(),
            response: parsed,
        };
        let err = extract_api_data(outcome, "HTTP_404", "Not Found").expect_err("must be error");
        let bus = CoreEventBus::new();
        emit_http_diagnostic(&bus, None, url, &err);
        let active = bus.active_diagnostics();
        assert_eq!(active.len(), 1);
        assert_eq!(active[0].scope, DiagnosticScope::Bookmarks);
        assert_eq!(active[0].http_status, Some(404));
        assert!(active[0].endpoint_url.contains("/api/v1/users/me/bookmarks"));
    }

    #[test]
    fn marks_5xx_and_429_as_retryable() {
        assert!(is_retryable_status(503));
        assert!(is_retryable_status(502));
        assert!(is_retryable_status(429));
        assert!(!is_retryable_status(404));
        assert!(!is_retryable_status(400));
    }

    #[test]
    fn build_signed_headers_attaches_bearer_and_zero_trust_headers() {
        let headers = crate::network::signing::build_signed_headers(
            "dev-1",
            "secret-hmac",
            0,
            "GET",
            "/api/v1/users/me/bookmarks",
            b"",
            None,
            Some("jwt-abc"),
        )
        .expect("signed headers");
        assert_eq!(
            headers.get("authorization").and_then(|v| v.to_str().ok()),
            Some("Bearer jwt-abc")
        );
        assert!(headers.contains_key("x-signature"));
    }

    #[test]
    fn canonical_sign_path_preserves_query_string_and_excludes_fragment() {
        let messages_url = reqwest::Url::parse(
            "https://api.duanlqd.tech/api/v1/messages/01a1fbe2-edd9-7369-be5d-a54759631d7b?limit=60",
        )
        .expect("parse messages url");
        assert_eq!(
            CoreHttpContext::canonical_sign_path_from_url(&messages_url),
            "/api/v1/messages/01a1fbe2-edd9-7369-be5d-a54759631d7b?limit=60"
        );

        let search_url = reqwest::Url::parse(
            "https://api.duanlqd.tech/api/v1/friends/search?q=minh%20an#frag",
        )
        .expect("parse search url");
        assert_eq!(
            CoreHttpContext::canonical_sign_path_from_url(&search_url),
            "/api/v1/friends/search?q=minh%20an"
        );

        let feed_url = reqwest::Url::parse("https://api.duanlqd.tech/api/v1/posts/feed")
            .expect("parse feed url");
        assert_eq!(
            CoreHttpContext::canonical_sign_path_from_url(&feed_url),
            "/api/v1/posts/feed"
        );
    }

    #[test]
    fn clear_auth_tokens_wipes_session_and_diagnostics_and_skips_session_expired_banner() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_session_expire_test_{}", uuid::Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        let bus = Arc::new(CoreEventBus::new());
        let session_path = tmp_dir.join("session.json");
        let initial_session = PersistedSession {
            access_token: Some("expired-access".to_string()),
            refresh_token: Some("revoked-refresh".to_string()),
            user_id: Some("user-1".to_string()),
            username: Some("minh".to_string()),
            display_name: Some("Minh".to_string()),
            sensitive_change_locked_until: None,
        };

        let ctx = CoreHttpContext {
            session_file_path: session_path.clone(),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db,
            event_bus: Arc::clone(&bus),
            device_id: "dev-1".to_string(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session: Arc::new(RwLock::new(initial_session)),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(false)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        let expired_err = SoulLinkError::Api {
            code: "ERR_SESSION_EXPIRED".to_string(),
            detail: "Refresh token has been revoked or expired".to_string(),
        };
        assert!(is_session_expired_error(&expired_err));
        emit_http_diagnostic(&bus, Some(DiagnosticScope::Feed), "https://api.soullink.test/api/v1/feed", &expired_err);
        assert!(bus.active_diagnostics().is_empty());

        ctx.clear_auth_tokens_and_emit_session_expired("Refresh token has been revoked or expired");
        let guard = ctx.session.read().expect("session read");
        assert!(guard.access_token.is_none());
        assert!(guard.refresh_token.is_none());
        assert!(guard.user_id.is_none());
        assert!(session_path.exists());
        drop(guard);

        let persisted_raw = fs::read_to_string(&session_path).expect("read persisted session");
        let persisted: PersistedSession = serde_json::from_str(&persisted_raw).expect("parse session");
        assert!(persisted.access_token.is_none());
        assert!(persisted.refresh_token.is_none());

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    fn make_fake_jwt(device_id: &str) -> String {
        let header = URL_SAFE_NO_PAD.encode(br#"{"alg":"HS256","typ":"JWT"}"#);
        let payload = URL_SAFE_NO_PAD.encode(
            serde_json::json!({ "device_id": device_id, "token_type": "gate" })
                .to_string()
                .as_bytes(),
        );
        format!("{header}.{payload}.sig")
    }

    #[test]
    fn reconcile_session_clears_mismatched_gate_and_auth_tokens_only() {
        let tmp_dir = std::env::temp_dir().join(format!(
            "soullink_device_mismatch_test_{}",
            uuid::Uuid::new_v4()
        ));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        let bus = Arc::new(CoreEventBus::new());
        let session_path = tmp_dir.join("session.json");

        let old_gate = make_fake_jwt("android-old-uuid");
        assert_eq!(
            extract_jwt_device_id(&old_gate).as_deref(),
            Some("android-old-uuid")
        );
        assert_eq!(extract_jwt_device_id("gate-ok"), None);

        let initial_session = PersistedSession {
            access_token: Some(make_fake_jwt("android-old-uuid")),
            refresh_token: Some(make_fake_jwt("android-old-uuid")),
            user_id: Some("user-1".to_string()),
            username: Some("minh".to_string()),
            display_name: Some("Minh".to_string()),
            sensitive_change_locked_until: None,
        };

        let ctx = CoreHttpContext {
            session_file_path: session_path.clone(),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db,
            event_bus: Arc::clone(&bus),
            device_id: "android-old-uuid".to_string(),
            device_fingerprint: Arc::new(RwLock::new(Some("fp-new-sha256".to_string()))),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session: Arc::new(RwLock::new(initial_session)),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(false)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        ctx.reconcile_session_device_mismatch();
        {
            let guard = ctx.session.read().expect("session read");
            assert!(guard.access_token.is_none());
            assert!(guard.refresh_token.is_none());
        }

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn url_matches_base_origin_prevents_prefix_spoofing_and_downgrades() {
        let base = reqwest::Url::parse("https://api.duanlqd.tech").expect("base");
        assert!(CoreHttpContext::url_matches_base_origin(
            &base,
            &reqwest::Url::parse("https://api.duanlqd.tech/media/a.jpg").expect("exact")
        ));
        assert!(CoreHttpContext::url_matches_base_origin(
            &base,
            &reqwest::Url::parse("https://API.DUANLQD.TECH:443/media/a.jpg").expect("case+port")
        ));
        assert!(!CoreHttpContext::url_matches_base_origin(
            &base,
            &reqwest::Url::parse("https://api.duanlqd.tech.evil.com/media/a.jpg")
                .expect("prefix spoof")
        ));
        assert!(!CoreHttpContext::url_matches_base_origin(
            &base,
            &reqwest::Url::parse("http://api.duanlqd.tech/media/a.jpg").expect("http downgrade")
        ));
        assert!(!CoreHttpContext::url_matches_base_origin(
            &base,
            &reqwest::Url::parse("https://user:pass@api.duanlqd.tech/media/a.jpg")
                .expect("userinfo")
        ));
    }

    #[tokio::test]
    async fn fetch_external_or_protected_bytes_sends_hmac_and_bearer_only_to_server_origin() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        async fn spawn_capture_server(body: &'static [u8]) -> (String, tokio::sync::oneshot::Receiver<String>) {
            let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
                .await
                .expect("bind");
            let addr = listener.local_addr().expect("addr");
            let (tx, rx) = tokio::sync::oneshot::channel();
            tokio::spawn(async move {
                if let Ok((mut stream, _)) = listener.accept().await {
                    let mut buf = [0u8; 4096];
                    let n = stream.read(&mut buf).await.unwrap_or(0);
                    let req_raw = String::from_utf8_lossy(&buf[..n]).to_string();
                    let _ = tx.send(req_raw);
                    let resp = format!(
                        "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                        body.len()
                    );
                    let _ = stream.write_all(resp.as_bytes()).await;
                    let _ = stream.write_all(body).await;
                }
            });
            (format!("http://{addr}"), rx)
        }

        let (server_base, server_rx) = spawn_capture_server(b"protected-bytes").await;
        let (ext_base, ext_rx) = spawn_capture_server(b"external-bytes").await;

        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_fetch_hdr_test_{}", uuid::Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        let bus = Arc::new(CoreEventBus::new());
        let ctx = CoreHttpContext {
            session_file_path: tmp_dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db,
            event_bus: bus,
            device_id: "dev-fetch-1".to_string(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(server_base.clone())),
            session: Arc::new(RwLock::new(PersistedSession {
                access_token: Some("secret-bearer-jwt".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        let protected = ctx
            .fetch_external_or_protected_bytes("/media/videos/test.mp4?v=2")
            .await
            .expect("protected fetch");
        assert_eq!(protected, b"protected-bytes");
        let server_req = server_rx.await.expect("captured server req").to_lowercase();
        assert!(server_req.contains("authorization: bearer secret-bearer-jwt"));
        assert!(server_req.contains("x-device-id: dev-fetch-1"));
        assert!(server_req.contains("x-timestamp:"));
        assert!(server_req.contains("x-nonce:"));
        assert!(server_req.contains("x-signature:"));

        let ext_url = format!("{ext_base}/public/music.mp3");
        let external = ctx
            .fetch_external_or_protected_bytes(&ext_url)
            .await
            .expect("external fetch");
        assert_eq!(external, b"external-bytes");
        let ext_req = ext_rx.await.expect("captured external req").to_lowercase();
        assert!(!ext_req.contains("authorization:"));
        assert!(!ext_req.contains("secret-bearer-jwt"));
        assert!(!ext_req.contains("x-signature:"));
        assert!(!ext_req.contains("x-nonce:"));
        assert!(!ext_req.contains("x-timestamp:"));
        assert!(!ext_req.contains("x-device-id:"));
        assert!(!ext_req.contains("x-access-key:"));

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[tokio::test]
    async fn fetch_external_or_protected_to_file_streams_chunks_to_disk() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let payload: Vec<u8> = (0..(256 * 1024)).map(|i| (i % 251) as u8).collect();
        let payload_srv = payload.clone();
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind");
        let addr = listener.local_addr().expect("addr");
        tokio::spawn(async move {
            if let Ok((mut stream, _)) = listener.accept().await {
                let mut buf = [0u8; 2048];
                let _ = stream.read(&mut buf).await;
                let header = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    payload_srv.len()
                );
                let _ = stream.write_all(header.as_bytes()).await;
                for chunk in payload_srv.chunks(16 * 1024) {
                    let _ = stream.write_all(chunk).await;
                }
            }
        });

        let tmp_dir = std::env::temp_dir().join(format!(
            "soullink_stream_file_test_{}",
            uuid::Uuid::new_v4()
        ));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        let bus = Arc::new(CoreEventBus::new());
        let ctx = CoreHttpContext {
            session_file_path: tmp_dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db,
            event_bus: bus,
            device_id: "dev-stream-1".to_string(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(format!("http://{addr}"))),
            session: Arc::new(RwLock::new(PersistedSession {
                access_token: Some("stream-jwt".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        let dest = tmp_dir.join("nested").join("video.mp4");
        let written = ctx
            .fetch_external_or_protected_to_file("/media/videos/big.mp4", &dest)
            .await
            .expect("stream download");
        assert_eq!(written, payload.len() as u64);
        assert_eq!(fs::read(&dest).expect("read streamed file"), payload);

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[tokio::test]
    async fn clear_auth_tokens_runs_cleanup_hook_and_grace_window_suppresses_session_expired_err() {
        use std::sync::atomic::AtomicBool as StdAtomicBool;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind");
        let addr = listener.local_addr().expect("addr");
        tokio::spawn(async move {
            if let Ok((mut stream, _)) = listener.accept().await {
                let mut buf = [0u8; 2048];
                let _ = stream.read(&mut buf).await;
                let body = r#"{"success":false,"data":null,"error_code":"ERR_UNAUTHORIZED","message":"Revoked"}"#;
                let resp = format!(
                    "HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = stream.write_all(resp.as_bytes()).await;
            }
        });

        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_grace_refresh_{}", uuid::Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        db.set_app_setting("auth.access_key", "SL-KEEP-KEY")
            .expect("keep access key");
        db.set_app_setting("auth.access_token", "tok-clear")
            .expect("set access token");
        db.upsert_friend_public_key("peer-1", "bob", "Bob", "pk");

        let bus = Arc::new(CoreEventBus::new());
        let ctx = CoreHttpContext {
            session_file_path: tmp_dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: "dev-grace-1".to_string(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(format!("http://{addr}"))),
            session: Arc::new(RwLock::new(PersistedSession {
                access_token: Some("new-login-access".to_string()),
                refresh_token: Some("new-login-refresh".to_string()),
                user_id: Some("user-1".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        let hook_called = Arc::new(StdAtomicBool::new(false));
        let hook_flag = Arc::clone(&hook_called);
        ctx.set_session_cleanup_hook(Arc::new(move || {
            hook_flag.store(true, Ordering::SeqCst);
        }));

        // 1. Inside 5s post-login grace window:
        // - old stale token resolves immediately to current token
        ctx.mark_login_grace_window();
        let recovered = ctx
            .try_refresh_access_token(Some("old-stale-token"))
            .await
            .expect("stale token in grace window returns new token");
        assert_eq!(recovered, "new-login-access");

        // - even if refresh endpoint returns 401 for current token inside grace window,
        //   try_refresh_access_token must NOT return ERR_SESSION_EXPIRED and must NOT clear session/caches
        let err = ctx
            .try_refresh_access_token(Some("new-login-access"))
            .await
            .expect_err("refresh 401 still errors when current token failed");
        assert!(!is_session_expired_error(&err));
        assert!(!hook_called.load(Ordering::SeqCst));
        assert!(ctx.current_bearer_token().is_some());

        // 2. Outside grace window: clear_auth_tokens_and_emit_session_expired clears tokens, SQLite user
        //    caches (preserving auth.access_key), and runs the cleanup hook (WsClient/CallStateMachine/RAM)
        ctx.reset_login_grace_window();
        ctx.clear_auth_tokens_and_emit_session_expired("Token revoked");
        assert!(hook_called.load(Ordering::SeqCst));
        assert!(ctx.current_bearer_token().is_none());
        assert!(db.get_friend_contact("peer-1").is_none());
        assert!(db.get_app_setting("auth.access_token").expect("get").is_none());
        assert_eq!(
            db.get_app_setting("auth.access_key").expect("get").as_deref(),
            Some("SL-KEEP-KEY")
        );

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[tokio::test]
    async fn refresh_skips_overwrite_on_generation_change_and_ignores_403_session_expired() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_refresh_gen_{}", uuid::Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open sqlite");
        let bus = Arc::new(CoreEventBus::new());

        // Server returns 403 ERR_FORBIDDEN -> must NOT emit SessionExpired or wipe session
        let listener_403 = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind 403");
        let addr_403 = listener_403.local_addr().expect("addr 403");
        tokio::spawn(async move {
            if let Ok((mut stream, _)) = listener_403.accept().await {
                let mut buf = [0u8; 2048];
                let _ = stream.read(&mut buf).await;
                let body = r#"{"success":false,"data":null,"error_code":"ERR_FORBIDDEN","message":"Forbidden"}"#;
                let resp = format!(
                    "HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = stream.write_all(resp.as_bytes()).await;
            }
        });

        let ctx = CoreHttpContext {
            session_file_path: tmp_dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: crate::core_vault::build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: "dev-gen-1".to_string(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(format!("http://{addr_403}"))),
            session: Arc::new(RwLock::new(PersistedSession {
                access_token: Some("tok-current".to_string()),
                refresh_token: Some("ref-current".to_string()),
                user_id: Some("user-1".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(OnceLock::new()),
            session_generation: Arc::new(AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        };

        let err_403 = ctx
            .try_refresh_access_token(Some("tok-current"))
            .await
            .expect_err("403 returns error");
        assert!(!is_session_expired_error(&err_403));
        assert_eq!(ctx.current_bearer_token().as_deref(), Some("tok-current"));

        // Stale kicked token must NOT wipe the active session
        let kicked_stale = ctx.handle_session_kicked_new_device_for_token(
            "kicked old",
            Some("tok-old-stale"),
            None,
            None,
        );
        assert!(!kicked_stale);
        assert_eq!(ctx.current_bearer_token().as_deref(), Some("tok-current"));

        // Inside grace window, even matching kicked token must be suppressed
        ctx.mark_login_grace_window();
        let kicked_grace = ctx.handle_session_kicked_new_device_for_token(
            "kicked grace",
            Some("tok-current"),
            None,
            None,
        );
        assert!(!kicked_grace);
        assert_eq!(ctx.current_bearer_token().as_deref(), Some("tok-current"));

        // Outside grace window, matching token DOES kick
        ctx.reset_login_grace_window();
        let kicked_real = ctx.handle_session_kicked_new_device_for_token(
            "kicked real",
            Some("tok-current"),
            None,
            None,
        );
        assert!(kicked_real);
        assert!(ctx.current_bearer_token().is_none());

        let _ = fs::remove_dir_all(&tmp_dir);
    }
}
