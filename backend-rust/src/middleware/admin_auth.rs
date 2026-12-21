use std::net::SocketAddr;

use axum::{
    extract::{ConnectInfo, Request, State},
    http::{header::AUTHORIZATION, HeaderMap},
    middleware::Next,
    response::Response,
};
use sha2::{Digest, Sha256};

use crate::{
    error::{AppError, AppResult},
    handlers::telemetry::extract_client_ip,
    state::AppState,
};

const HEADER_ADMIN_KEY: &str = "x-admin-key";

/// So sánh chuỗi khóa bí mật theo thời gian hằng số (constant-time) thông qua băm SHA-256
/// để ngăn chặn tấn công dò từng ký tự qua độ trễ phản hồi (timing side-channel attack).
pub fn constant_time_admin_key_matches(expected: &str, provided: &str) -> bool {
    let expected_hash = Sha256::digest(expected.as_bytes());
    let provided_hash = Sha256::digest(provided.as_bytes());
    let mut diff = 0_u8;
    for (a, b) in expected_hash.iter().zip(provided_hash.iter()) {
        diff |= a ^ b;
    }
    diff == 0
}

/// Trích xuất key quản trị từ header `X-Admin-Key` hoặc `Authorization: Bearer <key>`.
pub fn extract_admin_key_from_headers(headers: &HeaderMap) -> Option<&str> {
    if let Some(raw_header) = headers
        .get(HEADER_ADMIN_KEY)
        .and_then(|val| val.to_str().ok())
        .map(str::trim)
        .filter(|val| !val.is_empty())
    {
        return Some(raw_header);
    }

    if let Some(auth_header) = headers
        .get(AUTHORIZATION)
        .and_then(|val| val.to_str().ok())
        .map(str::trim)
        && let Some(bearer) = auth_header
            .strip_prefix("Bearer ")
            .or_else(|| auth_header.strip_prefix("bearer "))
            .map(str::trim)
            .filter(|val| !val.is_empty())
        {
            return Some(bearer);
        }

    None
}

/// Middleware bảo vệ toàn bộ nhóm route `/api/admin/*`:
/// Kiểm tra `X-Admin-Key` hoặc `Authorization: Bearer <key>` khớp với `ADMIN_MASTER_KEY`.
/// Nếu thiếu hoặc sai khóa, trả về ngay `401 Unauthorized`.
pub async fn require_admin_auth(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> AppResult<Response> {
    let connect_info = request.extensions().get::<ConnectInfo<SocketAddr>>();
    let client_ip = extract_client_ip(request.headers(), connect_info);
    let ip_bucket = if client_ip.is_empty() {
        "unknown"
    } else {
        client_ip.as_str()
    };

    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:admin:ip:{ip_bucket}"),
        120,
        60,
        "Quá nhiều yêu cầu tới API quản trị. Vui lòng thử lại sau.",
    )
    .await?;

    let expected_key = state.config.admin_master_key.trim();
    if expected_key.is_empty() {
        return Err(AppError::Unauthorized(
            "ADMIN_MASTER_KEY is not configured".to_string(),
        ));
    }

    let provided_key = match extract_admin_key_from_headers(request.headers()) {
        Some(key) => key,
        None => {
            crate::spam_guard::check_redis_rate_limit(
                &state,
                &format!("rl:admin_auth_fail:ip:{ip_bucket}"),
                10,
                600,
                "Quá nhiều lần xác thực quản trị thất bại. Vui lòng thử lại sau 10 phút.",
            )
            .await?;
            return Err(AppError::Unauthorized(
                "Missing X-Admin-Key or Bearer admin token".to_string(),
            ));
        }
    };

    if !constant_time_admin_key_matches(expected_key, provided_key) {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:admin_auth_fail:ip:{ip_bucket}"),
            10,
            600,
            "Quá nhiều lần xác thực quản trị thất bại. Vui lòng thử lại sau 10 phút.",
        )
        .await?;
        tracing::warn!(
            path = %request.uri().path(),
            ip = %ip_bucket,
            "Rejected unauthorized request to /api/admin/*"
        );
        return Err(AppError::Unauthorized("Invalid ADMIN_MASTER_KEY".to_string()));
    }

    Ok(next.run(request).await)
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::HeaderValue;

    #[test]
    fn extract_and_match_admin_key_supports_x_admin_key_and_bearer() {
        let secret = "slm_test_master_key_123456";

        let mut h1 = HeaderMap::new();
        h1.insert("x-admin-key", HeaderValue::from_static("slm_test_master_key_123456"));
        let extracted1 = extract_admin_key_from_headers(&h1);
        assert_eq!(extracted1, Some(secret));
        assert!(constant_time_admin_key_matches(secret, extracted1.unwrap_or_default()));

        let mut h2 = HeaderMap::new();
        h2.insert(AUTHORIZATION, HeaderValue::from_static("Bearer slm_test_master_key_123456"));
        let extracted2 = extract_admin_key_from_headers(&h2);
        assert_eq!(extracted2, Some(secret));
        assert!(constant_time_admin_key_matches(secret, extracted2.unwrap_or_default()));

        let h_empty = HeaderMap::new();
        assert_eq!(extract_admin_key_from_headers(&h_empty), None);
        assert!(!constant_time_admin_key_matches(secret, "wrong-key"));
    }
}
