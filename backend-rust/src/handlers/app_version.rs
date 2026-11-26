use axum::{extract::State, Json};
use shared_types::AppVersionPolicyResponse;

use crate::state::AppState;

/// Endpoint công khai trả về chính sách phiên bản ứng dụng hiện tại.
/// Cho phép client kiểm tra bản cập nhật mới nhất và ngưỡng phiên bản tối thiểu được hỗ trợ.
pub async fn get_version_policy(
    State(state): State<AppState>,
) -> Json<AppVersionPolicyResponse> {
    Json(state.config.current_version_policy().to_policy_response())
}
