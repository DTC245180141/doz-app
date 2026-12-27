use std::net::SocketAddr;

use axum::{
    extract::{ConnectInfo, Request, State},
    http::header::AUTHORIZATION,
    middleware::Next,
    response::Response,
};
use chrono::Utc;
use uuid::Uuid;

use crate::{
    handlers::telemetry::extract_client_ip,
    jwt::verify_access_token,
    middleware::jwt_auth::AuthenticatedUser,
    state::{ApiErrorLogEntry, AppState, MAX_RECENT_API_ERRORS},
};

/// Middleware ghi nhận realtime các request lỗi 4xx/5xx từ app gửi lên vào ring-buffer `recent_api_errors`.
pub async fn track_api_errors(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> Response {
    let method = request.method().to_string();
    let path = request.uri().path().to_string();
    let connect_info = request.extensions().get::<ConnectInfo<SocketAddr>>();
    let ip_address = extract_client_ip(request.headers(), connect_info);
    let device_id = request
        .headers()
        .get("x-device-id")
        .and_then(|v| v.to_str().ok())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let pre_auth_user_id = request
        .extensions()
        .get::<AuthenticatedUser>()
        .map(|u| u.user_id);
    let raw_auth_header = request
        .headers()
        .get(AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .map(ToString::to_string);

    let response = next.run(request).await;
    let status = response.status();

    if status.as_u16() < 400 {
        return response;
    }

    let user_id: Option<Uuid> = response
        .extensions()
        .get::<AuthenticatedUser>()
        .map(|u| u.user_id)
        .or(pre_auth_user_id)
        .or_else(|| {
            let tok = raw_auth_header
                .as_deref()?
                .strip_prefix("Bearer ")
                .map(str::trim)
                .filter(|s| !s.is_empty())?;
            verify_access_token(&state.config.jwt_secret, tok)
                .ok()
                .map(|claims| claims.sub)
        });

    let entry = ApiErrorLogEntry {
        timestamp: Utc::now(),
        method,
        path,
        status_code: status.as_u16(),
        ip_address,
        device_id,
        user_id,
        detail: status.canonical_reason().unwrap_or("Error").to_string(),
    };

    let mut guard = state.recent_api_errors.write().await;
    if guard.len() >= MAX_RECENT_API_ERRORS {
        guard.pop_back();
    }
    guard.push_front(entry);

    response
}
