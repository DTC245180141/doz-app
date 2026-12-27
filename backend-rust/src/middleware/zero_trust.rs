use std::io::{Read, SeekFrom};
use std::path::PathBuf;
use std::pin::Pin;
use std::task::{Context, Poll};

use axum::{
    body::{to_bytes, Body, Bytes},
    extract::{Request, State},
    http::{header, HeaderMap},
    middleware::Next,
    response::Response,
};
use chrono::Utc;
use futures_util::{Stream, StreamExt};
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncSeekExt, AsyncWriteExt, BufWriter};
use tokio_util::io::ReaderStream;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    state::AppState,
};

type HmacSha256 = Hmac<Sha256>;

const HEADER_DEVICE_ID: &str = "x-device-id";
const HEADER_TIMESTAMP: &str = "x-timestamp";
const HEADER_NONCE: &str = "x-nonce";
const HEADER_SIGNATURE: &str = "x-signature";

const MAX_TIMESTAMP_DRIFT_SECS: i64 = 30;
const MAX_MEDIA_TIMESTAMP_DRIFT_SECS: i64 = 300;
const NONCE_TTL_SECS: u64 = 60;
const MAX_BODY_BYTES: usize = 1024 * 1024; // 1 MiB limit for normal API requests
const MAX_COVER_BODY_BYTES: usize = 2 * 1024 * 1024; // 2 MiB limit for user cover, avatar, post/memory/market image uploads
const MAX_MUSIC_COVER_BODY_BYTES: usize = 3 * 1024 * 1024; // 3 MiB limit for music cover uploads
const MAX_CHUNK_BODY_BYTES: usize = 5 * 1024 * 1024; // 5 MiB limit for chunked video upload slices (2 MB chunk + overhead)
const MAX_CONV_BG_BODY_BYTES: usize = 14 * 1024 * 1024; // 14 MiB limit for conversation background uploads
const MAX_MOMENT_BODY_BYTES: usize = 16 * 1024 * 1024; // 16 MiB limit for moment photo uploads
const MAX_CLOUD_BACKUP_BODY_BYTES: usize = 20 * 1024 * 1024; // 20 MiB limit for cloud backup sync
const MAX_REPORT_EVIDENCE_BODY_BYTES: usize = 50 * 1024 * 1024; // 50 MiB limit for report evidence uploads
const MAX_CHAT_UPLOAD_BODY_BYTES: usize = 51 * 1024 * 1024; // 51 MiB limit for chat attachment uploads
const MAX_VIDEO_BODY_BYTES: usize = 100 * 1024 * 1024; // 100 MiB limit for legacy single-shot video uploads
const MAX_IN_MEMORY_BODY_BYTES: usize = MAX_CHUNK_BODY_BYTES; // Stream larger uploads via disk instead of buffering up to 100 MiB in RAM
const STREAM_IO_BUFFER_BYTES: usize = 64 * 1024;

#[derive(Debug, Clone)]
pub struct VerifiedDevice {
    pub device_id: String,
}

fn extract_required_header<'a>(headers: &'a HeaderMap, name: &str) -> AppResult<&'a str> {
    headers
        .get(name)
        .ok_or_else(|| AppError::Unauthorized(format!("Missing required security header: {name}")))?
        .to_str()
        .map(str::trim)
        .map_err(|_| AppError::Unauthorized(format!("Invalid UTF-8 in header: {name}")))
        .and_then(|val| {
            if val.is_empty() {
                Err(AppError::Unauthorized(format!(
                    "Empty required security header: {name}"
                )))
            } else {
                Ok(val)
            }
        })
}

fn validate_device_id(device_id: &str) -> AppResult<()> {
    if device_id.len() > 128
        || !device_id
            .chars()
            .all(|ch| ch.is_ascii_alphanumeric() || ch == '-' || ch == '_')
    {
        return Err(AppError::Unauthorized(
            "Malformed X-Device-Id header".to_string(),
        ));
    }
    Ok(())
}

pub fn validate_nonce(nonce: &str) -> AppResult<()> {
    if nonce.len() != 32
        || !nonce
            .bytes()
            .all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
    {
        return Err(AppError::Unauthorized(
            "X-Nonce must be 16 random bytes (32 lowercase hex chars)".to_string(),
        ));
    }
    Ok(())
}

pub fn validate_timestamp_drift(timestamp_raw: &str, server_now: i64) -> AppResult<i64> {
    validate_timestamp_drift_with_window(timestamp_raw, server_now, MAX_TIMESTAMP_DRIFT_SECS)
}

pub fn validate_timestamp_drift_with_window(
    timestamp_raw: &str,
    server_now: i64,
    max_drift_secs: i64,
) -> AppResult<i64> {
    let timestamp = timestamp_raw
        .parse::<i64>()
        .map_err(|_| AppError::Unauthorized("Invalid X-Timestamp header".to_string()))?;
    if (server_now - timestamp).abs() > max_drift_secs {
        return Err(AppError::RequestExpired("Request Expired".to_string()));
    }
    Ok(timestamp)
}

fn is_conv_bg_upload_path(req_path: &str) -> bool {
    req_path.starts_with("/api/v1/conversations/")
        && (req_path.ends_with("/background/upload")
            || req_path.ends_with("/background/upload-json"))
}

fn is_music_cover_upload_path(req_path: &str) -> bool {
    req_path.starts_with("/api/v1/music/library/") && req_path.ends_with("/cover")
}

fn is_media_upload_path(method: &axum::http::Method, req_path: &str) -> bool {
    (*method == axum::http::Method::PUT && req_path.starts_with("/api/v1/media/video/chunk/"))
        || (*method == axum::http::Method::POST
            && (req_path.starts_with("/api/v1/media/")
                || req_path.starts_with("/api/media/upload/")
                || is_conv_bg_upload_path(req_path)
                || is_music_cover_upload_path(req_path)
                || matches!(
                    req_path,
                    "/api/v1/media"
                        | "/api/media/upload"
                        | "/api/v1/chat/upload"
                        | "/api/chat/upload"
                        | "/api/v1/reports/upload-evidence"
                        | "/api/v1/posts/upload-video"
                        | "/api/v1/posts/upload-image"
                        | "/api/v1/market/upload-image"
                        | "/api/v1/couple/memories/upload"
                        | "/api/v1/users/avatar"
                        | "/api/users/me/avatar"
                        | "/api/v1/users/cover"
                        | "/api/v1/users/me/cover"
                        | "/api/users/me/cover"
                        | "/api/v1/moments"
                        | "/api/v1/moments/upload-json"
                )))
}

fn max_body_limit_for_request(method: &axum::http::Method, req_path: &str) -> usize {
    if matches!(*method, axum::http::Method::POST | axum::http::Method::PUT)
        && (req_path.starts_with("/api/v1/media/video/chunk/")
            || req_path == "/api/media/upload/chunk")
    {
        MAX_CHUNK_BODY_BYTES
    } else if *method == axum::http::Method::POST
        && matches!(
            req_path,
            "/api/v1/media/video" | "/api/v1/posts/upload-video" | "/api/media/upload"
        )
    {
        MAX_VIDEO_BODY_BYTES
    } else if *method == axum::http::Method::POST
        && matches!(
            req_path,
            "/api/v1/chat/upload" | "/api/chat/upload" | "/api/v1/media/upload"
        )
    {
        MAX_CHAT_UPLOAD_BODY_BYTES
    } else if *method == axum::http::Method::POST && req_path == "/api/v1/reports/upload-evidence" {
        MAX_REPORT_EVIDENCE_BODY_BYTES
    } else if *method == axum::http::Method::POST && req_path == "/api/v1/cloud/backup/sync" {
        MAX_CLOUD_BACKUP_BODY_BYTES
    } else if *method == axum::http::Method::POST
        && matches!(req_path, "/api/v1/moments" | "/api/v1/moments/upload-json")
    {
        MAX_MOMENT_BODY_BYTES
    } else if *method == axum::http::Method::POST && is_conv_bg_upload_path(req_path) {
        MAX_CONV_BG_BODY_BYTES
    } else if *method == axum::http::Method::POST && is_music_cover_upload_path(req_path) {
        MAX_MUSIC_COVER_BODY_BYTES
    } else if *method == axum::http::Method::POST
        && matches!(
            req_path,
            "/api/v1/users/cover"
                | "/api/v1/users/me/cover"
                | "/api/users/me/cover"
                | "/api/v1/users/avatar"
                | "/api/users/me/avatar"
                | "/api/v1/market/upload-image"
                | "/api/v1/posts/upload-image"
                | "/api/v1/couple/memories/upload"
        )
    {
        MAX_COVER_BODY_BYTES
    } else {
        MAX_BODY_BYTES
    }
}

fn build_canonical_string_from_digest(
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_sha256: &str,
) -> String {
    format!(
        "{}\n{}\n{}\n{}\n{}",
        method.trim().to_ascii_uppercase(),
        path.trim(),
        timestamp_raw.trim(),
        nonce.trim(),
        body_sha256
    )
}

fn build_canonical_string(
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_bytes: &[u8],
) -> String {
    let body_sha256 = hex::encode(Sha256::digest(body_bytes));
    build_canonical_string_from_digest(method, path, timestamp_raw, nonce, &body_sha256)
}

pub fn compute_zero_trust_signature(
    secret: &str,
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_bytes: &[u8],
) -> AppResult<String> {
    let canonical = build_canonical_string(method, path, timestamp_raw, nonce, body_bytes);

    let mut mac = HmacSha256::new_from_slice(secret.as_bytes())
        .map_err(|err| AppError::Internal(format!("HMAC initialization failed: {err}")))?;
    mac.update(canonical.as_bytes());
    Ok(hex::encode(mac.finalize().into_bytes()))
}

pub fn verify_zero_trust_signature(
    secret: &str,
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_bytes: &[u8],
    signature_hex: &str,
) -> AppResult<()> {
    let body_sha256 = hex::encode(Sha256::digest(body_bytes));
    verify_zero_trust_signature_from_digest(
        secret,
        None,
        method,
        path,
        timestamp_raw,
        nonce,
        &body_sha256,
        body_bytes.len(),
        signature_hex,
    )
}

#[allow(clippy::too_many_arguments)]
fn verify_zero_trust_signature_from_digest(
    secret: &str,
    cached_secret_fp: Option<&str>,
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_sha256_hex: &str,
    body_bytes_len: usize,
    signature_hex: &str,
) -> AppResult<()> {
    let canonical =
        build_canonical_string_from_digest(method, path, timestamp_raw, nonce, body_sha256_hex);

    let compute_secret_fp = || -> String {
        if let Some(fp) = cached_secret_fp {
            fp.to_string()
        } else {
            let full = hex::encode(Sha256::digest(secret.as_bytes()));
            format!("sha256:{}", &full[..8])
        }
    };

    let provided_signature = match hex::decode(signature_hex) {
        Ok(sig) => sig,
        Err(_) => {
            let secret_fp = compute_secret_fp();
            tracing::warn!(
                method = %method,
                path_and_query = %path,
                timestamp = %timestamp_raw,
                body_bytes_len,
                secret_fp = %secret_fp,
                reason = "invalid hex",
                "Zero-Trust HMAC signature verification failed"
            );
            return Err(AppError::InvalidSignature("Invalid Signature".to_string()));
        }
    };

    let mut verify_mac = HmacSha256::new_from_slice(secret.as_bytes())
        .map_err(|err| AppError::Internal(format!("HMAC initialization failed: {err}")))?;
    verify_mac.update(canonical.as_bytes());
    if verify_mac.verify_slice(&provided_signature).is_err() {
        let secret_fp = compute_secret_fp();
        tracing::warn!(
            method = %method,
            path_and_query = %path,
            timestamp = %timestamp_raw,
            body_bytes_len,
            secret_fp = %secret_fp,
            reason = "hmac mismatch",
            "Zero-Trust HMAC signature verification failed"
        );
        return Err(AppError::InvalidSignature("Invalid Signature".to_string()));
    }

    Ok(())
}

fn remove_temp_file_async_or_sync(path: PathBuf) {
    if path.as_os_str().is_empty() {
        return;
    }
    if let Ok(handle) = tokio::runtime::Handle::try_current() {
        handle.spawn(async move {
            let _ = tokio::fs::remove_file(path).await;
        });
    } else {
        let _ = std::fs::remove_file(path);
    }
}

struct TempPathGuard {
    path: Option<PathBuf>,
}

impl TempPathGuard {
    fn new(path: PathBuf) -> Self {
        Self { path: Some(path) }
    }

    fn disarm(&mut self) -> PathBuf {
        self.path.take().unwrap_or_default()
    }
}

impl Drop for TempPathGuard {
    fn drop(&mut self) {
        if let Some(path) = self.path.take() {
            remove_temp_file_async_or_sync(path);
        }
    }
}

struct TempFileCleanupStream {
    inner: ReaderStream<tokio::fs::File>,
    temp_path: PathBuf,
}

impl Stream for TempFileCleanupStream {
    type Item = Result<Bytes, std::io::Error>;

    fn poll_next(mut self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<Option<Self::Item>> {
        Pin::new(&mut self.inner).poll_next(cx)
    }
}

impl Drop for TempFileCleanupStream {
    fn drop(&mut self) {
        let path = std::mem::take(&mut self.temp_path);
        remove_temp_file_async_or_sync(path);
    }
}

async fn stream_body_to_temp_and_hash(
    state: &AppState,
    body: Body,
    max_body: usize,
) -> AppResult<(PathBuf, String, usize)> {
    let tmp_dir = state.config.upload_dir.join(".tmp_zero_trust");
    tokio::fs::create_dir_all(&tmp_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to prepare zero-trust temp dir: {err}")))?;
    let tmp_path = tmp_dir.join(format!("zt_{}.bin", Uuid::now_v7()));
    let mut guard = TempPathGuard::new(tmp_path.clone());

    let file = tokio::fs::File::create(&tmp_path)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to create zero-trust temp file: {err}")))?;
    let mut writer = BufWriter::with_capacity(STREAM_IO_BUFFER_BYTES, file);
    let mut hasher = Sha256::new();
    let mut total_bytes: usize = 0;

    let mut data_stream = body.into_data_stream();
    while let Some(chunk_res) = data_stream.next().await {
        let chunk = chunk_res
            .map_err(|_| AppError::BadRequest("Failed to read request body stream".to_string()))?;
        total_bytes = total_bytes
            .checked_add(chunk.len())
            .filter(|&n| n <= max_body)
            .ok_or_else(|| {
                AppError::BadRequest("Request body exceeds maximum allowed size".to_string())
            })?;
        hasher.update(&chunk);
        writer
            .write_all(&chunk)
            .await
            .map_err(|err| AppError::Internal(format!("Failed to buffer upload stream: {err}")))?;
    }

    writer
        .flush()
        .await
        .map_err(|err| AppError::Internal(format!("Failed to flush upload stream: {err}")))?;
    drop(writer);

    let body_sha256_hex = hex::encode(hasher.finalize());
    Ok((guard.disarm(), body_sha256_hex, total_bytes))
}

pub async fn verify_zero_trust(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> AppResult<Response> {
    let req_path_owned = request.uri().path().to_string();
    let is_ws = req_path_owned == "/api/v1/ws" || req_path_owned == "/api/v1/ws/chat";

    match verify_zero_trust_inner(state, request).await {
        Ok(reconstructed) => Ok(next.run(reconstructed).await),
        Err(err) => {
            if is_ws {
                tracing::warn!(
                    path = %req_path_owned,
                    reason = %err,
                    "WebSocket handshake rejected by Zero-Trust middleware"
                );
            }
            Err(err)
        }
    }
}

async fn verify_zero_trust_inner(state: AppState, request: Request) -> AppResult<Request> {
    let (mut parts, body) = request.into_parts();

    // 1. Extract & validate mandatory Zero-Trust headers
    let device_id = extract_required_header(&parts.headers, HEADER_DEVICE_ID)?.to_string();
    let timestamp_raw = extract_required_header(&parts.headers, HEADER_TIMESTAMP)?.to_string();
    let nonce = extract_required_header(&parts.headers, HEADER_NONCE)?.to_string();
    let signature_hex = extract_required_header(&parts.headers, HEADER_SIGNATURE)?.to_string();

    validate_device_id(&device_id)?;
    validate_nonce(&nonce)?;

    // 2. Validate X-Timestamp (+-300s window for media uploads, +-30s for normal requests)
    let req_path = parts.uri.path();
    let drift_window_secs = if is_media_upload_path(&parts.method, req_path) {
        MAX_MEDIA_TIMESTAMP_DRIFT_SECS
    } else {
        MAX_TIMESTAMP_DRIFT_SECS
    };
    let server_now = Utc::now().timestamp();
    validate_timestamp_drift_with_window(&timestamp_raw, server_now, drift_window_secs)?;

    // 3. For large uploads (> 1 MiB), verify JWT + revocation + nonce BEFORE buffering body into RAM
    let max_body = max_body_limit_for_request(&parts.method, req_path);
    let redis_key = format!("nonce:{device_id}:{nonce}");
    let mut redis_conn = state.db.redis_conn.clone();

    if max_body > MAX_BODY_BYTES {
        let claims = crate::jwt::authenticate_access_request(
            &parts.headers,
            &state.config.jwt_secret,
            &device_id,
        )?;
        crate::middleware::jwt_auth::ensure_token_not_revoked(
            &state,
            claims.jti,
            claims.sub,
            &claims.device_id,
            claims.iat,
            false,
            req_path,
        )
        .await?;

        parts.extensions.insert(crate::middleware::jwt_auth::AuthenticatedUser {
            user_id: claims.sub,
            device_id: claims.device_id,
            jti: claims.jti,
            iat: claims.iat,
        });
        parts
            .extensions
            .insert(crate::middleware::jwt_auth::JwtRevocationChecked);

        let already_used: i64 = redis::cmd("EXISTS")
            .arg(&redis_key)
            .query_async(&mut redis_conn)
            .await?;
        if already_used > 0 {
            return Err(AppError::ReplayAttack("Replay Attack Detected".to_string()));
        }
    }

    // Optional Zstd request decompression flag
    let is_zstd_request = parts
        .headers
        .get(header::CONTENT_ENCODING)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|enc| enc.trim().eq_ignore_ascii_case("zstd"));

    if let Some(content_len) = parts
        .headers
        .get(header::CONTENT_LENGTH)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.trim().parse::<usize>().ok())
        && content_len > max_body
    {
        return Err(AppError::BadRequest(
            "Request body exceeds maximum allowed size".to_string(),
        ));
    }

    let method = parts.method.as_str();
    let path = parts
        .uri
        .path_and_query()
        .map(|pq| pq.as_str())
        .unwrap_or_else(|| parts.uri.path());

    // 4. Read/stream body & verify constant-time HMAC-SHA256 signature.
    // Uploads exceeding MAX_IN_MEMORY_BODY_BYTES (5 MiB) are streamed to disk in 64 KiB chunks
    // instead of buffering up to 100 MiB into RAM.
    let final_body = if !is_zstd_request && max_body > MAX_IN_MEMORY_BODY_BYTES {
        let (tmp_path, body_sha256_hex, body_len) =
            stream_body_to_temp_and_hash(&state, body, max_body).await?;
        let mut temp_guard = TempPathGuard::new(tmp_path);

        verify_zero_trust_signature_from_digest(
            &state.config.hmac_secret,
            Some(&state.config.hmac_secret_fingerprint),
            method,
            path,
            &timestamp_raw,
            &nonce,
            &body_sha256_hex,
            body_len,
            &signature_hex,
        )?;

        // 5. Anti-Replay protection via Redis atomic SET NX EX 60
        let stored: Option<String> = redis::cmd("SET")
            .arg(&redis_key)
            .arg("1")
            .arg("NX")
            .arg("EX")
            .arg(NONCE_TTL_SECS)
            .query_async(&mut redis_conn)
            .await?;

        if stored.is_none() {
            return Err(AppError::ReplayAttack("Replay Attack Detected".to_string()));
        }

        let clean_path = temp_guard.disarm();
        let mut reopen_guard = TempPathGuard::new(clean_path.clone());
        let mut file = tokio::fs::File::open(&clean_path)
            .await
            .map_err(|err| AppError::Internal(format!("Failed to reopen upload temp file: {err}")))?;
        file.seek(SeekFrom::Start(0))
            .await
            .map_err(|err| AppError::Internal(format!("Failed to seek upload temp file: {err}")))?;
        let stream = TempFileCleanupStream {
            inner: ReaderStream::with_capacity(file, STREAM_IO_BUFFER_BYTES),
            temp_path: reopen_guard.disarm(),
        };
        Body::from_stream(stream)
    } else {
        let in_mem_limit = max_body.min(MAX_IN_MEMORY_BODY_BYTES);
        let body_bytes = to_bytes(body, in_mem_limit).await.map_err(|_| {
            AppError::BadRequest("Request body exceeds maximum allowed size".to_string())
        })?;

        let body_sha256_hex = hex::encode(Sha256::digest(&body_bytes));
        verify_zero_trust_signature_from_digest(
            &state.config.hmac_secret,
            Some(&state.config.hmac_secret_fingerprint),
            method,
            path,
            &timestamp_raw,
            &nonce,
            &body_sha256_hex,
            body_bytes.len(),
            &signature_hex,
        )?;

        // 5. Anti-Replay protection via Redis atomic SET NX EX 60
        let stored: Option<String> = redis::cmd("SET")
            .arg(&redis_key)
            .arg("1")
            .arg("NX")
            .arg("EX")
            .arg(NONCE_TTL_SECS)
            .query_async(&mut redis_conn)
            .await?;

        if stored.is_none() {
            return Err(AppError::ReplayAttack("Replay Attack Detected".to_string()));
        }

        if is_zstd_request && !body_bytes.is_empty() {
            let compressed = body_bytes.to_vec();
            let decompressed = tokio::task::spawn_blocking(move || -> Result<Vec<u8>, String> {
                let decoder = zstd::stream::read::Decoder::new(compressed.as_slice())
                    .map_err(|err| format!("invalid zstd stream: {err}"))?;
                let mut limited = decoder.take((max_body + 1) as u64);
                let mut out = Vec::new();
                limited
                    .read_to_end(&mut out)
                    .map_err(|err| format!("zstd decompression failed: {err}"))?;
                if out.len() > max_body {
                    return Err("decompressed body exceeds maximum allowed size".to_string());
                }
                Ok(out)
            })
            .await
            .map_err(|err| AppError::Internal(format!("zstd task join error: {err}")))?
            .map_err(AppError::BadRequest)?;

            parts.headers.remove(header::CONTENT_ENCODING);
            parts.headers.remove(header::CONTENT_LENGTH);
            Body::from(decompressed)
        } else {
            Body::from(body_bytes)
        }
    };

    // Reconstruct request with original (or decompressed) body and verified device context
    parts.extensions.insert(VerifiedDevice { device_id });
    let reconstructed = Request::from_parts(parts, final_body);

    Ok(reconstructed)
}

#[cfg(test)]
mod tests {
    use super::*;
    const TEST_HMAC_SECRET: &str = "unit-test-hmac-secret-do-not-use-in-prod";

    #[test]
    fn zero_trust_hmac_sign_and_verify_roundtrip() {
        let method = "POST";
        let path = "/api/v1/gate/verify-key";
        let ts = "1794990000";
        let nonce = "0123456789abcdef0123456789abcdef";
        let body = br#"{"access_key":"DEMO-SOULLINK-01","device_id":"dev-1"}"#;

        let sig =
            compute_zero_trust_signature(TEST_HMAC_SECRET, method, path, ts, nonce, body);
        assert!(sig.is_ok());

        if let Ok(signature_hex) = sig {
            assert_eq!(signature_hex.len(), 64);
            let verified = verify_zero_trust_signature(
                TEST_HMAC_SECRET,
                method,
                path,
                ts,
                nonce,
                body,
                &signature_hex,
            );
            assert!(verified.is_ok());

            // Tampered body must fail with InvalidSignature
            let tampered = verify_zero_trust_signature(
                TEST_HMAC_SECRET,
                method,
                path,
                ts,
                nonce,
                b"{\"tampered\":true}",
                &signature_hex,
            );
            assert!(matches!(tampered, Err(AppError::InvalidSignature(_))));

            // Wrong secret must fail with InvalidSignature
            let wrong_secret = verify_zero_trust_signature(
                "wrong-secret",
                method,
                path,
                ts,
                nonce,
                body,
                &signature_hex,
            );
            assert!(matches!(wrong_secret, Err(AppError::InvalidSignature(_))));
        }

        // GET with query string must include full path_and_query in canonical signature
        let query_path = "/api/v1/messages/01a1fbe2-edd9-7369-be5d-a54759631d7b?limit=60";
        let query_sig = compute_zero_trust_signature(
            TEST_HMAC_SECRET,
            "GET",
            query_path,
            ts,
            nonce,
            b"",
        )
        .expect("query signature");
        assert!(verify_zero_trust_signature(
            TEST_HMAC_SECRET,
            "GET",
            query_path,
            ts,
            nonce,
            b"",
            &query_sig,
        )
        .is_ok());
        assert!(matches!(
            verify_zero_trust_signature(
                TEST_HMAC_SECRET,
                "GET",
                "/api/v1/messages/01a1fbe2-edd9-7369-be5d-a54759631d7b",
                ts,
                nonce,
                b"",
                &query_sig,
            ),
            Err(AppError::InvalidSignature(_))
        ));
    }

    #[test]
    fn zero_trust_timestamp_drift_and_nonce_validation() {
        let server_now = 1_794_990_000_i64;
        assert!(validate_timestamp_drift("1794990000", server_now).is_ok());
        assert!(validate_timestamp_drift("1794990030", server_now).is_ok());
        assert!(matches!(
            validate_timestamp_drift("1794990031", server_now),
            Err(AppError::RequestExpired(_))
        ));
        assert!(matches!(
            validate_timestamp_drift("1794989969", server_now),
            Err(AppError::RequestExpired(_))
        ));

        // Media upload endpoints allow +-300s window
        assert!(validate_timestamp_drift_with_window("1794990300", server_now, 300).is_ok());
        assert!(validate_timestamp_drift_with_window("1794989700", server_now, 300).is_ok());
        assert!(matches!(
            validate_timestamp_drift_with_window("1794990301", server_now, 300),
            Err(AppError::RequestExpired(_))
        ));
        assert!(is_media_upload_path(
            &axum::http::Method::POST,
            "/api/v1/media/video"
        ));
        assert!(is_media_upload_path(
            &axum::http::Method::POST,
            "/api/v1/media/video/chunk/test-id/0"
        ));
        assert!(!is_media_upload_path(
            &axum::http::Method::GET,
            "/api/v1/media/video/test.mp4"
        ));
        assert_eq!(
            max_body_limit_for_request(
                &axum::http::Method::POST,
                "/api/v1/media/video/chunk/test-id/0"
            ),
            MAX_CHUNK_BODY_BYTES
        );
        assert_eq!(
            max_body_limit_for_request(&axum::http::Method::POST, "/api/v1/media/video"),
            MAX_VIDEO_BODY_BYTES
        );

        assert!(validate_nonce("0123456789abcdef0123456789abcdef").is_ok());
        assert!(validate_nonce("too-short").is_err());
        assert!(validate_nonce("0123456789ABCDEF0123456789ABCDEF").is_err());
    }
}
