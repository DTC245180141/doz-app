use axum::{
    extract::{Request, State},
    http::{header, HeaderMap, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use shared_types::AppVersionOutdatedResponse;

use crate::{config::ClientPlatform, state::AppState};

pub const HEADER_APP_VERSION_CODE: &str = "x-app-version-code";
pub const HEADER_CLIENT_PLATFORM: &str = "x-platform";
const HEADER_DEVICE_ID: &str = "x-device-id";

/// Nhận diện nền tảng client (`android` hoặc `ios`) từ HTTP headers:
/// 1. Ưu tiên header tường minh `X-Platform` (`ios` / `android`).
/// 2. Fallback tương thích ngược cho bản iOS đã cài sẵn chưa gửi `X-Platform`:
///    - `X-Device-Id` bắt đầu bằng `ios-` (do `KeychainStore.loadOrCreateDeviceFingerprint` sinh ra).
///    - `User-Agent` chứa đặc trưng iOS (`iphone`, `ipad`, `cfnetwork`, `darwin`, `ios`) và không chứa `android`.
/// 3. Mặc định coi là `Android` để giữ nguyên 100% luồng Wi-Fi OTA của Android.
pub fn detect_client_platform(headers: &HeaderMap) -> ClientPlatform {
    if let Some(raw_platform) = headers
        .get(HEADER_CLIENT_PLATFORM)
        .and_then(|v| v.to_str().ok())
    {
        let normalized = raw_platform.trim().to_ascii_lowercase();
        if matches!(
            normalized.as_str(),
            "ios" | "iphone" | "ipad" | "ipados" | "apple"
        ) {
            return ClientPlatform::Ios;
        }
        if normalized == "android" {
            return ClientPlatform::Android;
        }
    }

    if let Some(device_id) = headers
        .get(HEADER_DEVICE_ID)
        .and_then(|v| v.to_str().ok())
    {
        if device_id.trim().to_ascii_lowercase().starts_with("ios-") {
            return ClientPlatform::Ios;
        }
    }

    if let Some(ua) = headers
        .get(header::USER_AGENT)
        .and_then(|v| v.to_str().ok())
    {
        let lower_ua = ua.to_ascii_lowercase();
        if !lower_ua.contains("android")
            && (lower_ua.contains("iphone")
                || lower_ua.contains("ipad")
                || lower_ua.contains("cfnetwork")
                || lower_ua.contains("darwin")
                || lower_ua.contains("ios"))
        {
            return ClientPlatform::Ios;
        }
    }

    ClientPlatform::Android
}

fn is_version_check_exempt(path: &str) -> bool {
    matches!(
        path,
        "/api/v1/app/version-policy" | "/health" | "/api/v1/health"
    ) || path.starts_with("/api/v1/app/download")
        || path.starts_with("/download/")
        || path.ends_with(".apk")
}

/// Middleware kiểm tra Header `X-App-Version-Code` (tách riêng chính sách giữa `android` và `ios` theo `X-Platform`).
/// - Nếu thiếu header hoặc giá trị không hợp lệ: cho phép đi qua để tương thích ngược với các bản cũ.
/// - Đối với `ios`: so sánh độc lập theo `min_supported_version_code_ios` (mặc định 35). Mặc định không chặn 426
///   (chỉ ghi log cảnh báo nhẹ) trừ khi `IOS_ENFORCE_FORCE_UPDATE=true` được bật tường minh.
/// - Đối với `android`: giữ nguyên cơ chế chặn HTTP 426 Upgrade Required khi `client_version_code < min_supported_version_code`.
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

    let platform = detect_client_platform(request.headers());
    let policy = state.config.current_version_policy();

    match platform {
        ClientPlatform::Ios => {
            if client_version_code < policy.min_supported_version_code_ios {
                if policy.ios_enforce_force_update {
                    tracing::info!(
                        platform = platform.as_str(),
                        client_version_code,
                        min_supported_version_code = policy.min_supported_version_code_ios,
                        latest_version_code = policy.latest_version_code_ios,
                        path,
                        "Blocked outdated iOS app version with 426 Upgrade Required"
                    );
                    return (
                        StatusCode::UPGRADE_REQUIRED,
                        Json(AppVersionOutdatedResponse {
                            error: "APP_VERSION_OUTDATED".to_string(),
                            message: policy.force_update_message,
                            min_supported_version_code: policy.min_supported_version_code_ios,
                            latest_version_code: policy.latest_version_code_ios,
                            update_url: String::new(),
                        }),
                    )
                        .into_response();
                }

                tracing::warn!(
                    platform = platform.as_str(),
                    client_version_code,
                    min_supported_version_code_ios = policy.min_supported_version_code_ios,
                    path,
                    "iOS client version is below min_supported_version_code_ios; allowing request (soft warning)"
                );
            }
        }
        ClientPlatform::Android => {
            if client_version_code < policy.min_supported_version_code {
                tracing::info!(
                    platform = platform.as_str(),
                    client_version_code,
                    min_supported_version_code = policy.min_supported_version_code,
                    latest_version_code = policy.latest_version_code,
                    path,
                    "Blocked outdated Android app version with 426 Upgrade Required"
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
        }
    }

    next.run(request).await
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::HeaderValue;

    #[test]
    fn detects_ios_from_explicit_platform_header() {
        let mut headers = HeaderMap::new();
        headers.insert(HEADER_CLIENT_PLATFORM, HeaderValue::from_static("iOS"));
        assert_eq!(detect_client_platform(&headers), ClientPlatform::Ios);
    }

    #[test]
    fn detects_android_from_explicit_platform_header() {
        let mut headers = HeaderMap::new();
        headers.insert(HEADER_CLIENT_PLATFORM, HeaderValue::from_static("android"));
        headers.insert(HEADER_DEVICE_ID, HeaderValue::from_static("ios-spoofed"));
        assert_eq!(detect_client_platform(&headers), ClientPlatform::Android);
    }

    #[test]
    fn detects_legacy_ios_from_device_id_prefix() {
        let mut headers = HeaderMap::new();
        headers.insert(
            HEADER_DEVICE_ID,
            HeaderValue::from_static("ios-7c2f94a1-1234-4abc-9def-001122334455"),
        );
        assert_eq!(detect_client_platform(&headers), ClientPlatform::Ios);
    }

    #[test]
    fn defaults_to_android_when_headers_absent() {
        let headers = HeaderMap::new();
        assert_eq!(detect_client_platform(&headers), ClientPlatform::Android);
    }
}
