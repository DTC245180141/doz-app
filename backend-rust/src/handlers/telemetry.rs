use std::net::SocketAddr;

use axum::{
    extract::{ConnectInfo, Extension, State},
    http::{HeaderMap, StatusCode},
    Json,
};
use chrono::Utc;
use serde_json::Value;
use shared_types::{ApiResponse, DeviceTelemetryRequest, DeviceTelemetryResponse};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    jwt::authenticate_access_request,
    middleware::zero_trust::VerifiedDevice,
    state::AppState,
};

/// Cắt gọn chuỗi theo số ký tự tối đa (tránh vượt quá giới hạn cột VARCHAR trong PostgreSQL).
fn truncate_trimmed(raw: &str, max_chars: usize) -> String {
    raw.trim().chars().take(max_chars).collect()
}

/// Trích xuất địa chỉ IP thực của client từ request:
/// 1. Ưu tiên header `CF-Connecting-IP` do Cloudflare Tunnel gắn vào gói tin.
/// 2. Dự phòng kiểm tra `X-Forwarded-For` (lấy IP đầu tiên) hoặc `X-Real-IP`.
/// 3. Cuối cùng lấy IP trực tiếp từ TCP Socket (`ConnectInfo<SocketAddr>`).
pub fn extract_client_ip(
    headers: &HeaderMap,
    connect_info: Option<&ConnectInfo<SocketAddr>>,
) -> String {
    if let Some(cf_ip) = headers
        .get("cf-connecting-ip")
        .and_then(|val| val.to_str().ok())
        .map(str::trim)
        .filter(|val| !val.is_empty())
    {
        return truncate_trimmed(cf_ip, 64);
    }

    if let Some(xff) = headers
        .get("x-forwarded-for")
        .and_then(|val| val.to_str().ok())
        .and_then(|raw| raw.split(',').next())
        .map(str::trim)
        .filter(|val| !val.is_empty())
    {
        return truncate_trimmed(xff, 64);
    }

    if let Some(real_ip) = headers
        .get("x-real-ip")
        .and_then(|val| val.to_str().ok())
        .map(str::trim)
        .filter(|val| !val.is_empty())
    {
        return truncate_trimmed(real_ip, 64);
    }

    if let Some(ci) = connect_info {
        return truncate_trimmed(&ci.0.ip().to_string(), 64);
    }

    "unknown".to_string()
}

/// Helper ghi nhật ký kiểm toán hành động (`audit_logs`) vào PostgreSQL.
/// Sử dụng cơ chế an toàn (log cảnh báo nếu lỗi, không làm gián đoạn request chính của người dùng).
pub async fn record_audit_log(
    state: &AppState,
    user_id: Option<Uuid>,
    device_id: Option<&str>,
    action: &str,
    metadata: Value,
    ip_address: &str,
) {
    let clean_action = truncate_trimmed(action, 64);
    if clean_action.is_empty() {
        return;
    }

    let clean_device_id = device_id
        .map(|d| truncate_trimmed(d, 128))
        .filter(|d| !d.is_empty());
    let clean_ip = truncate_trimmed(ip_address, 64);

    if let Err(err) = sqlx::query(
        "INSERT INTO audit_logs (user_id, device_id, action, metadata_json, ip_address) \
         VALUES ($1, $2, $3, $4, $5)",
    )
    .bind(user_id)
    .bind(clean_device_id)
    .bind(&clean_action)
    .bind(sqlx::types::Json(metadata))
    .bind(&clean_ip)
    .execute(&state.db.pg_pool)
    .await
    {
        tracing::warn!(
            action = %clean_action,
            error = %err,
            "Failed to persist audit_logs entry"
        );
    }
}

/// Handler `POST /api/telemetry/device`:
/// Tiếp nhận gói thông số phần cứng + kết quả phát hiện giả lập chạy ngầm từ Android
/// và thực hiện upsert (thêm mới hoặc cập nhật) vào bảng `user_devices`.
pub async fn upsert_device_telemetry(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<DeviceTelemetryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<DeviceTelemetryResponse>>)> {
    // 1. Đối chiếu device_id trong payload với device_id đã được ký HMAC trong Zero-Trust middleware
    let payload_device_id = payload.device_id.trim();
    if !payload_device_id.is_empty() && payload_device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: payload device_id does not match signed X-Device-Id".to_string(),
        ));
    }
    let device_id = verified_device.device_id.clone();

    // 2. Xác định user_id: ưu tiên lấy từ Bearer Access JWT hợp lệ để chống giả mạo user_id.
    //    Nếu chưa có JWT (hoặc gọi ngay sau login), kiểm tra UUID từ payload có tồn tại trong bảng users.
    let jwt_user_id = authenticate_access_request(
        &headers,
        &state.config.jwt_secret,
        &device_id,
    )
    .ok()
    .map(|claims| claims.sub);

    let resolved_user_id: Option<Uuid> = if let Some(uid) = jwt_user_id {
        Some(uid)
    } else if let Some(raw_uid) = payload.user_id.as_deref().map(str::trim).filter(|s| !s.is_empty())
    {
        if let Ok(parsed_uid) = Uuid::parse_str(raw_uid) {
            sqlx::query_scalar::<_, Uuid>("SELECT id FROM users WHERE id = $1 LIMIT 1")
                .bind(parsed_uid)
                .fetch_optional(&state.db.pg_pool)
                .await?
        } else {
            None
        }
    } else {
        None
    };

    // 3. Trích xuất IP thật của thiết bị (ưu tiên CF-Connecting-IP từ Cloudflare Tunnel)
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));

    // 4. Chuẩn hóa dữ liệu phần cứng và kẹp thang điểm giả lập trong khoảng 0..=100
    let manufacturer = truncate_trimmed(&payload.manufacturer, 128);
    let model = truncate_trimmed(&payload.model, 128);
    let device_code = truncate_trimmed(&payload.device_code, 128);
    let brand = truncate_trimmed(&payload.brand, 128);
    let board = truncate_trimmed(&payload.board, 128);
    let hardware = truncate_trimmed(&payload.hardware, 128);
    let os_version = truncate_trimmed(&payload.os_version, 64);
    let sdk_int = payload.sdk_int.max(0);
    let security_patch = truncate_trimmed(&payload.security_patch, 32);
    let total_ram_mb = payload.total_ram_mb.max(0);
    let cpu_cores = payload.cpu_cores.max(0);
    let cpu_abi = truncate_trimmed(&payload.cpu_abi, 64);
    let screen_info = truncate_trimmed(&payload.screen_info, 64);
    let emulator_score = payload.emulator_score.clamp(0, 100);
    let is_emulator = payload.is_emulator || emulator_score >= 50;

    let now = Utc::now();

    // 5. Upsert thông tin thiết bị vào bảng `user_devices`:
    //    - Giữ nguyên cột `is_banned` hiện tại trên DB để không tự mở khóa thiết bị đã bị cấm.
    //    - Dùng `COALESCE(EXCLUDED.user_id, user_devices.user_id)` để giữ liên kết tài khoản gần nhất.
    sqlx::query(
        "INSERT INTO user_devices (
             device_id, user_id, manufacturer, model, device_code,
             brand, board, hardware, os_version, sdk_int, security_patch,
             total_ram_mb, cpu_cores, cpu_abi, screen_info,
             is_emulator, emulator_score, last_ip, last_seen_at
         ) VALUES (
             $1, $2, $3, $4, $5,
             $6, $7, $8, $9, $10, $11,
             $12, $13, $14, $15,
             $16, $17, $18, $19
         )
         ON CONFLICT (device_id) DO UPDATE SET
             user_id        = COALESCE(EXCLUDED.user_id, user_devices.user_id),
             manufacturer   = EXCLUDED.manufacturer,
             model          = EXCLUDED.model,
             device_code    = EXCLUDED.device_code,
             brand          = EXCLUDED.brand,
             board          = EXCLUDED.board,
             hardware       = EXCLUDED.hardware,
             os_version     = EXCLUDED.os_version,
             sdk_int        = EXCLUDED.sdk_int,
             security_patch = EXCLUDED.security_patch,
             total_ram_mb   = EXCLUDED.total_ram_mb,
             cpu_cores      = EXCLUDED.cpu_cores,
             cpu_abi        = EXCLUDED.cpu_abi,
             screen_info    = EXCLUDED.screen_info,
             is_emulator    = EXCLUDED.is_emulator,
             emulator_score = EXCLUDED.emulator_score,
             last_ip        = EXCLUDED.last_ip,
             last_seen_at   = EXCLUDED.last_seen_at",
    )
    .bind(&device_id)
    .bind(resolved_user_id)
    .bind(&manufacturer)
    .bind(&model)
    .bind(&device_code)
    .bind(&brand)
    .bind(&board)
    .bind(&hardware)
    .bind(&os_version)
    .bind(sdk_int)
    .bind(&security_patch)
    .bind(total_ram_mb)
    .bind(cpu_cores)
    .bind(&cpu_abi)
    .bind(&screen_info)
    .bind(is_emulator)
    .bind(emulator_score)
    .bind(&client_ip)
    .bind(now)
    .execute(&state.db.pg_pool)
    .await?;

    // 6. Nếu phát hiện dấu hiệu giả lập, ghi log cảnh báo nội bộ và lưu vào audit_logs để hậu kiểm
    if is_emulator {
        tracing::warn!(
            device_id = %device_id,
            user_id = ?resolved_user_id,
            model = %model,
            manufacturer = %manufacturer,
            cpu_abi = %cpu_abi,
            emulator_score,
            ip = %client_ip,
            "Silent telemetry detected probable emulator environment"
        );
        record_audit_log(
            &state,
            resolved_user_id,
            Some(&device_id),
            "EMULATOR_DETECTED",
            serde_json::json!({
                "manufacturer": manufacturer,
                "model": model,
                "device_code": device_code,
                "cpu_abi": cpu_abi,
                "emulator_score": emulator_score,
                "is_emulator": is_emulator
            }),
            &client_ip,
        )
        .await;
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(DeviceTelemetryResponse {
            recorded: true,
            last_seen_at: now,
        })),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::HeaderValue;
    use std::net::{IpAddr, Ipv4Addr};

    #[test]
    fn extract_client_ip_prefers_cf_connecting_ip_then_socket() {
        let mut headers = HeaderMap::new();
        headers.insert("cf-connecting-ip", HeaderValue::from_static("203.0.113.42"));
        headers.insert("x-forwarded-for", HeaderValue::from_static("198.51.100.1, 10.0.0.1"));
        let socket = ConnectInfo(SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 54321));

        assert_eq!(extract_client_ip(&headers, Some(&socket)), "203.0.113.42");

        headers.remove("cf-connecting-ip");
        assert_eq!(extract_client_ip(&headers, Some(&socket)), "198.51.100.1");

        headers.remove("x-forwarded-for");
        assert_eq!(extract_client_ip(&headers, Some(&socket)), "127.0.0.1");
        assert_eq!(extract_client_ip(&headers, None), "unknown");
    }
}
