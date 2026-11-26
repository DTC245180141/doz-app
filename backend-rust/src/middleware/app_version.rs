use axum::{
    extract::{Request, State},
    http::StatusCode,
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use shared_types::AppVersionOutdatedResponse;

use crate::state::AppState;

pub const HEADER_APP_VERSION_CODE: &str = "x-app-version-code";

fn is_version_check_exempt(path: &str) -> bool {
    matches!(
        path,
        "/api/v1/app/version-policy" | "/health" | "/api/v1/health"
    ) || path.starts_with("/api/v1/app/download")
        || path.starts_with("/download/")
        || path.ends_with(".apk")
}

/// Middleware kiểm tra Header `X-App-Version-Code` trên các route API chính.
/// - Nếu thiếu header hoặc giá trị không hợp lệ: cho phép đi qua để tương thích ngược với các bản cũ.
/// - Nếu `client_version_code < min_supported_version_code`: chặn ngay với HTTP 426 Upgrade Required.
pub async fn require_supported_app_version(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> Response {
    let path = request.uri().path();
    if is_version_check_exempt(path) {
        return next.run(request).await;
    }

    let Some(raw_header) = request.headers().get(HEADER_APP_VERSION_CODE) else {
        return next.run(request).await;
    };

    let Ok(raw_str) = raw_header.to_str() else {
        return next.run(request).await;
    };

    let trimmed = raw_str.trim();
    if trimmed.is_empty() {
        return next.run(request).await;
    }

    let Ok(client_version_code) = trimmed.parse::<i32>() else {
        return next.run(request).await;
    };

    let policy = state.config.current_version_policy();
    if client_version_code < policy.min_supported_version_code {
        tracing::info!(
            client_version_code,
            min_supported_version_code = policy.min_supported_version_code,
            latest_version_code = policy.latest_version_code,
            path,
            "Blocked outdated app version with 426 Upgrade Required"
        );
        return (
            StatusCode::UPGRADE_REQUIRED,
            Json(AppVersionOutdatedResponse {
                error: "APP_VERSION_OUTDATED".to_string(),
                message: policy.force_update_message,
                min_supported_version_code: policy.min_supported_version_code,
                latest_version_code: policy.latest_version_code,
                update_url: policy.update_url,
            }),
        )
            .into_response();
    }

    next.run(request).await
}
