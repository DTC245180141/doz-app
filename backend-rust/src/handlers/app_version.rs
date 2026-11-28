use axum::{extract::State, http::HeaderMap, Json};
use shared_types::AppVersionPolicyResponse;

use crate::{middleware::app_version::detect_client_platform, state::AppState};

/// Endpoint công khai trả về chính sách phiên bản ứng dụng hiện tại theo nền tảng (`X-Platform`: `android` | `ios`).
/// Cho phép client kiểm tra bản cập nhật mới nhất và ngưỡng phiên bản tối thiểu được hỗ trợ độc lập theo nền tảng.
pub async fn get_version_policy(
    State(state): State<AppState>,
    headers: HeaderMap,
) -> Json<AppVersionPolicyResponse> {
    let platform = detect_client_platform(&headers);
    Json(
        state
            .config
            .current_version_policy()
            .await
            .to_policy_response_for_platform(platform),
    )
}
