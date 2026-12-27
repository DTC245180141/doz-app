use std::net::{IpAddr, Ipv4Addr, SocketAddr};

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
    middleware::{jwt_auth::AuthenticatedUser, zero_trust::VerifiedDevice},
    state::AppState,
};

/// Cắt gọn chuỗi theo số ký tự tối đa (tránh vượt quá giới hạn cột VARCHAR trong PostgreSQL).
fn truncate_trimmed(raw: &str, max_chars: usize) -> String {
    raw.trim().chars().take(max_chars).collect()
}

fn is_trusted_proxy_v4(ip: Ipv4Addr) -> bool {
    ip.is_loopback() || ip.is_private() || ip.is_link_local()
}

fn is_trusted_proxy_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => is_trusted_proxy_v4(v4),
        IpAddr::V6(v6) => {
            v6.is_loopback()
                || ((v6.segments()[0] & 0xfe00) == 0xfc00)
                || v6.to_ipv4_mapped().is_some_and(is_trusted_proxy_v4)
        }
    }
}

/// Trích xuất địa chỉ IP thực của client từ request:
/// Chỉ tin cậy header `CF-Connecting-IP` / `X-Forwarded-For` / `X-Real-IP` khi kết nối TCP trực tiếp
/// đi qua proxy tin cậy (loopback hoặc mạng nội bộ/Docker bridge). Nếu là IP công cộng kết nối trực tiếp,
/// trả về chính địa chỉ socket peer để chống giả mạo IP header.
pub fn extract_client_ip(
    headers: &HeaderMap,
    connect_info: Option<&ConnectInfo<SocketAddr>>,
) -> String {
    let Some(ci) = connect_info else {
        return "unknown".to_string();
    };

    let peer_ip = ci.0.ip();
    if is_trusted_proxy_ip(peer_ip) {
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
    }

    truncate_trimmed(&peer_ip.to_string(), 64)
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

/// Handler ẩn danh trước đăng nhập `POST /api/telemetry/device/anonymous`:
/// Chỉ cập nhật thông số phần cứng & cờ giả lập cho `device_id` đã ký HMAC,
/// TUYỆT ĐỐI không nhận hoặc ghi đè `user_devices.user_id` từ payload client.
pub async fn upsert_anonymous_device_telemetry(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<DeviceTelemetryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<DeviceTelemetryResponse>>)> {
    upsert_device_telemetry_inner(state, verified_device, None, connect_info, headers, payload).await
}

/// Handler đã xác thực JWT `POST /api/v1/telemetry/device`:
/// Chỉ cập nhật `user_devices.user_id` từ `AuthenticatedUser.user_id` đã xác thực qua middleware JWT.
pub async fn upsert_authenticated_device_telemetry(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<DeviceTelemetryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<DeviceTelemetryResponse>>)> {
    upsert_device_telemetry_inner(
        state,
        verified_device,
        Some(auth.user_id),
        connect_info,
        headers,
        payload,
    )
    .await
}

/// Handler tương thích ngược `POST /api/telemetry/device`:
/// Tiếp nhận gói thông số phần cứng từ Android; nếu có Access JWT hợp lệ mới gắn `user_id`
/// từ JWT claims (`claims.sub`), TUYỆT ĐỐI bỏ qua `payload.user_id` để chống giả mạo.
pub async fn upsert_device_telemetry(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<DeviceTelemetryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<DeviceTelemetryResponse>>)> {
    let jwt_user_id = authenticate_access_request(
        &headers,
        &state.config.jwt_secret,
        &verified_device.device_id,
    )
    .ok()
    .map(|claims| claims.sub);

    upsert_device_telemetry_inner(
        state,
        verified_device,
        jwt_user_id,
        connect_info,
        headers,
        payload,
    )
    .await
}

async fn upsert_device_telemetry_inner(
    state: AppState,
    verified_device: VerifiedDevice,
    resolved_user_id: Option<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: DeviceTelemetryRequest,
) -> AppResult<(StatusCode, Json<ApiResponse<DeviceTelemetryResponse>>)> {
    // 1. Đối chiếu device_id trong payload với device_id đã được ký HMAC trong Zero-Trust middleware
    let payload_device_id = payload.device_id.trim();
    if !payload_device_id.is_empty() && payload_device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: payload device_id does not match signed X-Device-Id".to_string(),
        ));
    }
    let device_id = verified_device.device_id.clone();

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
    let platform = crate::middleware::app_version::detect_client_platform(&headers).as_str();

    // 5. Upsert thông tin thiết bị vào bảng `user_devices`:
    //    - Giữ nguyên cột `is_banned` hiện tại trên DB để không tự mở khóa thiết bị đã bị cấm.
    //    - Dùng `COALESCE(EXCLUDED.user_id, user_devices.user_id)` để giữ liên kết tài khoản gần nhất.
    sqlx::query(
        "INSERT INTO user_devices (
             device_id, user_id, manufacturer, model, device_code,
             brand, board, hardware, os_version, sdk_int, security_patch,
             total_ram_mb, cpu_cores, cpu_abi, screen_info,
             is_emulator, emulator_score, last_ip, platform, last_seen_at, last_active_at
         ) VALUES (
             $1, $2, $3, $4, $5,
             $6, $7, $8, $9, $10, $11,
             $12, $13, $14, $15,
             $16, $17, $18, $19, $20, $20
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
             platform       = EXCLUDED.platform,
             last_seen_at   = EXCLUDED.last_seen_at,
             last_active_at = EXCLUDED.last_active_at",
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
    .bind(platform)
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

fn is_generic_device_label(raw: &str) -> bool {
    let clean = raw.trim();
    clean.is_empty()
        || clean.eq_ignore_ascii_case("Client Device")
        || clean.eq_ignore_ascii_case("Unknown Device")
}

/// Xác định tên thiết bị (device_model) từ payload, header `X-Device-Model` / `X-Device-Name`,
/// dữ liệu phần cứng đã lưu trong `user_devices`, hoặc fallback theo nền tảng.
pub async fn resolve_device_model(
    pool: &sqlx::PgPool,
    device_id: &str,
    headers: &HeaderMap,
    explicit_model: Option<&str>,
    platform: &str,
) -> String {
    if let Some(candidate) = explicit_model.map(str::trim).filter(|s| !is_generic_device_label(s)) {
        return truncate_trimmed(candidate, 128);
    }

    for header_name in ["x-device-model", "x-device-name"] {
        if let Some(hv) = headers
            .get(header_name)
            .and_then(|v| v.to_str().ok())
            .map(str::trim)
            .filter(|s| !is_generic_device_label(s))
        {
            return truncate_trimmed(hv, 128);
        }
    }

    if let Ok(Some(existing)) = sqlx::query_scalar::<_, String>(
        "SELECT COALESCE(NULLIF(TRIM(CONCAT(manufacturer, ' ', model)), ''), model) \
         FROM user_devices \
         WHERE device_id = $1 \
         LIMIT 1",
    )
    .bind(device_id)
    .fetch_optional(pool)
    .await
    {
        let clean = existing.trim();
        if !is_generic_device_label(clean) {
            return truncate_trimmed(clean, 128);
        }
    }

    if platform.eq_ignore_ascii_case("ios") {
        "iPhone / iPad".to_string()
    } else if platform.eq_ignore_ascii_case("android") {
        "Android Device".to_string()
    } else {
        "Unknown Device".to_string()
    }
}

/// Ghi nhận hoặc cập nhật bản ghi thiết bị trong `user_devices` tại các điểm login/register/refresh/WS.
pub async fn upsert_device_activity(
    pool: &sqlx::PgPool,
    device_id: &str,
    user_id: Option<Uuid>,
    device_model: &str,
    platform: &str,
    client_ip: &str,
) {
    let clean_device_id = truncate_trimmed(device_id, 128);
    if clean_device_id.is_empty() {
        return;
    }
    let clean_model = if is_generic_device_label(device_model) {
        String::new()
    } else {
        truncate_trimmed(device_model, 128)
    };
    let clean_platform = if platform.trim().is_empty() {
        "android".to_string()
    } else {
        truncate_trimmed(platform, 32).to_ascii_lowercase()
    };
    let clean_ip = if client_ip.trim().eq_ignore_ascii_case("unknown") {
        String::new()
    } else {
        truncate_trimmed(client_ip, 64)
    };

    if let Err(err) = sqlx::query(
        "INSERT INTO user_devices (
             device_id, user_id, model, platform, last_ip, last_seen_at, last_active_at
         ) VALUES ($1, $2, $3, $4, $5, NOW(), NOW())
         ON CONFLICT (device_id) DO UPDATE SET
             user_id = COALESCE(EXCLUDED.user_id, user_devices.user_id),
             model = CASE
                 WHEN TRIM(EXCLUDED.model) <> '' THEN EXCLUDED.model
                 ELSE user_devices.model
             END,
             platform = CASE
                 WHEN TRIM(EXCLUDED.platform) <> '' THEN EXCLUDED.platform
                 ELSE user_devices.platform
             END,
             last_ip = CASE
                 WHEN TRIM(EXCLUDED.last_ip) <> '' THEN EXCLUDED.last_ip
                 ELSE user_devices.last_ip
             END,
             last_seen_at = NOW(),
             last_active_at = NOW()",
    )
    .bind(&clean_device_id)
    .bind(user_id)
    .bind(&clean_model)
    .bind(&clean_platform)
    .bind(&clean_ip)
    .execute(pool)
    .await
    {
        tracing::warn!(device_id = %clean_device_id, error = %err, "Failed to upsert user_devices activity");
    }
}

/// Lưu/cập nhật phiên hoạt động trong `user_sessions` theo từng cặp `(user_id, device_id)`
/// để mỗi thiết bị giữ 1 bản ghi phiên sạch mà không ghi đè mất thiết bị khác.
#[allow(clippy::too_many_arguments)]
pub async fn upsert_user_session(
    pool: &sqlx::PgPool,
    user_id: Uuid,
    jti: Uuid,
    old_jti: Option<Uuid>,
    device_id: &str,
    device_model: &str,
    platform: &str,
    client_ip: &str,
    expires_at: chrono::DateTime<Utc>,
) {
    let clean_device_id = truncate_trimmed(device_id, 128);
    if clean_device_id.is_empty() {
        return;
    }
    let clean_model = truncate_trimmed(device_model, 128);
    let clean_platform = if platform.trim().is_empty() {
        "android".to_string()
    } else {
        truncate_trimmed(platform, 32).to_ascii_lowercase()
    };
    let clean_ip = truncate_trimmed(client_ip, 64);

    if let Some(prev_jti) = old_jti {
        let _ = sqlx::query(
            "DELETE FROM user_sessions WHERE user_id = $1 AND (jti = $2 OR device_id = $3)",
        )
        .bind(user_id)
        .bind(prev_jti)
        .bind(&clean_device_id)
        .execute(pool)
        .await;
    } else {
        let _ = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1 AND device_id = $2")
            .bind(user_id)
            .bind(&clean_device_id)
            .execute(pool)
            .await;
    }

    if let Err(err) = sqlx::query(
        "INSERT INTO user_sessions (
             user_id, jti, device_id, device_model, platform, ip_address, is_current, last_active_at, expires_at
         ) VALUES ($1, $2, $3, $4, $5, $6, TRUE, NOW(), $7)
         ON CONFLICT (jti) DO UPDATE SET
             device_model = EXCLUDED.device_model,
             platform = EXCLUDED.platform,
             ip_address = EXCLUDED.ip_address,
             last_active_at = NOW(),
             expires_at = EXCLUDED.expires_at",
    )
    .bind(user_id)
    .bind(jti)
    .bind(&clean_device_id)
    .bind(&clean_model)
    .bind(&clean_platform)
    .bind(&clean_ip)
    .bind(expires_at)
    .execute(pool)
    .await
    {
        tracing::warn!(%user_id, device_id = %clean_device_id, error = %err, "Failed to upsert user_sessions");
    }
}

/// Cập nhật `last_active_at` cho thiết bị và phiên khi kết nối hoặc ping WebSocket.
pub async fn touch_ws_device_activity(
    pool: &sqlx::PgPool,
    device_id: &str,
    user_id: Uuid,
    ip_address: Option<&str>,
) {
    let clean_device_id = truncate_trimmed(device_id, 128);
    if clean_device_id.is_empty() {
        return;
    }
    let clean_ip = ip_address
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("unknown"))
        .map(|s| truncate_trimmed(s, 64))
        .unwrap_or_default();

    let _ = sqlx::query(
        "UPDATE user_devices
         SET user_id = COALESCE(user_id, $2),
             last_ip = CASE WHEN $3 <> '' THEN $3 ELSE last_ip END,
             last_seen_at = NOW(),
             last_active_at = NOW()
         WHERE device_id = $1",
    )
    .bind(&clean_device_id)
    .bind(user_id)
    .bind(&clean_ip)
    .execute(pool)
    .await;

    let _ = sqlx::query(
        "UPDATE user_sessions
         SET last_active_at = NOW(),
             ip_address = CASE WHEN $3 <> '' THEN $3 ELSE ip_address END
         WHERE user_id = $1 AND device_id = $2 AND expires_at > NOW()",
    )
    .bind(user_id)
    .bind(&clean_device_id)
    .bind(&clean_ip)
    .execute(pool)
    .await;
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::HeaderValue;
    use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

    #[test]
    fn extract_client_ip_trusts_forwarded_headers_only_from_trusted_proxy() {
        let mut headers = HeaderMap::new();
        headers.insert("cf-connecting-ip", HeaderValue::from_static("203.0.113.42"));
        headers.insert("x-forwarded-for", HeaderValue::from_static("198.51.100.1, 10.0.0.1"));
        headers.insert("x-real-ip", HeaderValue::from_static("198.51.100.9"));

        let loopback = ConnectInfo(SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 54321));
        assert_eq!(extract_client_ip(&headers, Some(&loopback)), "203.0.113.42");

        // Docker bridge / private RFC1918 proxy is trusted
        let docker_bridge = ConnectInfo(SocketAddr::new(IpAddr::V4(Ipv4Addr::new(172, 18, 0, 2)), 443));
        assert_eq!(extract_client_ip(&headers, Some(&docker_bridge)), "203.0.113.42");

        // IPv6 ULA proxy is trusted
        let ula_proxy = ConnectInfo(SocketAddr::new(
            IpAddr::V6(Ipv6Addr::new(0xfd00, 0, 0, 0, 0, 0, 0, 1)),
            443,
        ));
        assert_eq!(extract_client_ip(&headers, Some(&ula_proxy)), "203.0.113.42");

        // Untrusted public direct peer MUST ignore spoofed proxy headers
        let direct_public = ConnectInfo(SocketAddr::new(IpAddr::V4(Ipv4Addr::new(198, 51, 100, 77)), 12345));
        assert_eq!(extract_client_ip(&headers, Some(&direct_public)), "198.51.100.77");

        // Missing ConnectInfo must not trust spoofed headers
        assert_eq!(extract_client_ip(&headers, None), "unknown");

        headers.remove("cf-connecting-ip");
        assert_eq!(extract_client_ip(&headers, Some(&loopback)), "198.51.100.1");

        headers.remove("x-forwarded-for");
        assert_eq!(extract_client_ip(&headers, Some(&loopback)), "198.51.100.9");

        headers.remove("x-real-ip");
        assert_eq!(extract_client_ip(&headers, Some(&loopback)), "127.0.0.1");
    }
}
