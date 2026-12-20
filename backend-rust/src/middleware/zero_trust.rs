use std::io::Read;

use axum::{
    body::{to_bytes, Body},
    extract::{Request, State},
    http::{header, HeaderMap},
    middleware::Next,
    response::Response,
};
use chrono::Utc;
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};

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
const MAX_COVER_BODY_BYTES: usize = 2 * 1024 * 1024; // 2 MiB limit for user cover & market image uploads
const MAX_CHUNK_BODY_BYTES: usize = 5 * 1024 * 1024; // 5 MiB limit for chunked video upload slices (2 MB chunk + overhead)
const MAX_CLOUD_BACKUP_BODY_BYTES: usize = 20 * 1024 * 1024; // 20 MiB limit for cloud backup sync
const MAX_REPORT_EVIDENCE_BODY_BYTES: usize = 50 * 1024 * 1024; // 50 MiB limit for report evidence uploads
const MAX_CHAT_UPLOAD_BODY_BYTES: usize = 51 * 1024 * 1024; // 51 MiB limit for chat attachment uploads
const MAX_VIDEO_BODY_BYTES: usize = 100 * 1024 * 1024; // 100 MiB limit for legacy single-shot video uploads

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

fn is_media_upload_path(method: &axum::http::Method, req_path: &str) -> bool {
    (*method == axum::http::Method::PUT && req_path.starts_with("/api/v1/media/video/chunk/"))
        || (*method == axum::http::Method::POST
            && (req_path.starts_with("/api/v1/media/")
                || req_path.starts_with("/api/media/upload/")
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
                        | "/api/v1/users/cover"
                        | "/api/v1/users/me/cover"
                        | "/api/users/me/cover"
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
        && matches!(
            req_path,
            "/api/v1/users/cover"
                | "/api/v1/users/me/cover"
                | "/api/users/me/cover"
                | "/api/v1/market/upload-image"
        )
    {
        MAX_COVER_BODY_BYTES
    } else {
        MAX_BODY_BYTES
    }
}

fn build_canonical_string(
    method: &str,
    path: &str,
    timestamp_raw: &str,
    nonce: &str,
    body_bytes: &[u8],
) -> String {
    let body_sha256 = hex::encode(Sha256::digest(body_bytes));
    format!(
        "{}\n{}\n{}\n{}\n{}",
        method.trim().to_ascii_uppercase(),
        path.trim(),
        timestamp_raw.trim(),
        nonce.trim(),
        body_sha256
    )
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
    let canonical = build_canonical_string(method, path, timestamp_raw, nonce, body_bytes);

    let mut mac = HmacSha256::new_from_slice(secret.as_bytes())
        .map_err(|err| AppError::Internal(format!("HMAC initialization failed: {err}")))?;
    mac.update(canonical.as_bytes());
    let expected_bytes = mac.finalize().into_bytes();
    let expected_sig = hex::encode(expected_bytes);

    let secret_fp_full = hex::encode(Sha256::digest(secret.as_bytes()));
    let secret_fp = format!("sha256:{}", &secret_fp_full[..8]);

    let provided_signature = match hex::decode(signature_hex) {
        Ok(sig) => sig,
        Err(_) => {
            tracing::warn!(
                method = %method,
                path_and_query = %path,
                body_bytes_len = body_bytes.len(),
                secret_fp = %secret_fp,
                expected_sig = %expected_sig,
                received_sig = %signature_hex,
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
        tracing::warn!(
            method = %method,
            path_and_query = %path,
            body_bytes_len = body_bytes.len(),
            secret_fp = %secret_fp,
            expected_sig = %expected_sig,
            received_sig = %signature_hex,
            reason = "hmac mismatch",
            "Zero-Trust HMAC signature verification failed"
        );
        return Err(AppError::InvalidSignature("Invalid Signature".to_string()));
    }

    Ok(())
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
    let mut redis_conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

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

        let already_used: i64 = redis::cmd("EXISTS")
            .arg(&redis_key)
            .query_async(&mut redis_conn)
            .await?;
        if already_used > 0 {
            return Err(AppError::ReplayAttack("Replay Attack Detected".to_string()));
        }
    }

    // 4. Read raw body bytes & verify constant-time HMAC-SHA256 signature
    let body_bytes = to_bytes(body, max_body).await.map_err(|_| {
        AppError::BadRequest("Request body exceeds maximum allowed size".to_string())
    })?;

    let method = parts.method.as_str();
    let path = parts
        .uri
        .path_and_query()
        .map(|pq| pq.as_str())
        .unwrap_or_else(|| parts.uri.path());

    verify_zero_trust_signature(
        &state.config.hmac_secret,
        method,
        path,
        &timestamp_raw,
        &nonce,
        &body_bytes,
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

    // Optional Zstd request decompression (after HMAC verification over exact wire bytes)
    let is_zstd_request = parts
        .headers
        .get(header::CONTENT_ENCODING)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|enc| enc.trim().eq_ignore_ascii_case("zstd"));

    let final_body_bytes = if is_zstd_request && !body_bytes.is_empty() {
        let compressed = body_bytes.to_vec();
        let decompressed = tokio::task::spawn_blocking(move || -> Result<Vec<u8>, String> {
            let decoder = zstd::stream::read::Decoder::new(compressed.as_slice())
                .map_err(|err| format!("invalid zstd stream: {err}"))?;
            let mut limited = decoder.take((MAX_BODY_BYTES + 1) as u64);
            let mut out = Vec::new();
            limited
                .read_to_end(&mut out)
                .map_err(|err| format!("zstd decompression failed: {err}"))?;
            if out.len() > MAX_BODY_BYTES {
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
    };

    // Reconstruct request with original (or decompressed) body and verified device context
    parts.extensions.insert(VerifiedDevice { device_id });
    let reconstructed = Request::from_parts(parts, final_body_bytes);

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
