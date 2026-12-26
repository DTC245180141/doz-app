use std::{
    collections::{HashMap, VecDeque},
    net::SocketAddr,
    path::{Path as StdPath, PathBuf},
    sync::atomic::Ordering,
    time::{Duration, SystemTime},
};

use axum::{
    extract::{ConnectInfo, Extension, Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::Html,
    Json,
};
use chrono::{DateTime, Utc};
use futures_util::TryStreamExt;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use shared_types::{ApiResponse, NotificationItemDto, NotificationKind, PostAuthorDto, WsEvent};
use sqlx::{types::Json as SqlxJson, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        media::purge_stale_video_upload_parts,
        messages::cleanup_unreferenced_media_url,
        telemetry::{extract_client_ip, record_audit_log},
    },
    state::{ApiErrorLogEntry, AppState},
};

// =========================================================================
// HỆ THỐNG GIÁM SÁT & QUẢN TRỊ CHỦ HỆ THỐNG (`/admin` & `/api/admin/*`)
// Nguyên tắc E2EE: Tuyệt đối không truy xuất, giải mã hay hiển thị nội dung
// tin nhắn riêng tư và ảnh kỷ niệm đôi lứa của người dùng.
// =========================================================================

#[derive(Debug, Clone, Serialize)]
pub struct AdminOverviewDto {
    pub total_users: i64,
    pub total_devices: i64,
    pub active_devices_24h: i64,
    pub active_logged_in_devices: i64,
    pub emulator_devices: i64,
    pub banned_devices: i64,
    pub total_posts_and_stories: i64,
    pub active_couples: i64,
    pub total_e2ee_messages: i64,
    pub maintenance_mode: bool,
    pub e2ee_privacy_notice: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminUserDeviceDto {
    pub device_id: String,
    pub alias: String,
    pub user_id: Option<Uuid>,
    pub username: Option<String>,
    pub display_name: Option<String>,
    pub platform: String,
    pub manufacturer: String,
    pub model: String,
    pub device_code: String,
    pub brand: String,
    pub board: String,
    pub hardware: String,
    pub os_version: String,
    pub sdk_int: i32,
    pub security_patch: String,
    pub total_ram_mb: i64,
    pub cpu_cores: i32,
    pub cpu_abi: String,
    pub screen_info: String,
    pub is_emulator: bool,
    pub emulator_score: i32,
    pub last_ip: String,
    pub is_banned: bool,
    pub has_active_session: bool,
    pub last_seen_at: DateTime<Utc>,
    pub last_active_at: DateTime<Utc>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Deserialize)]
pub struct BanDeviceRequest {
    pub is_banned: Option<bool>,
}

#[derive(Debug, Clone, Serialize)]
pub struct BanDeviceResponse {
    pub device_id: String,
    pub is_banned: bool,
}

#[derive(Debug, Deserialize)]
pub struct UpdateDeviceAliasRequest {
    pub alias: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct UpdateDeviceAliasResponse {
    pub device_id: String,
    pub alias: String,
}

#[derive(Debug, Deserialize)]
pub struct AuditLogsQuery {
    pub limit: Option<i64>,
    pub action: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminAuditLogDto {
    pub id: Uuid,
    pub user_id: Option<Uuid>,
    pub username: Option<String>,
    pub display_name: Option<String>,
    pub device_id: Option<String>,
    pub action: String,
    pub metadata_json: Value,
    pub ip_address: String,
    pub created_at: DateTime<Utc>,
}

// --- Tab 2: Quản lý Người dùng, CCCD, IP Cloudflare & Phiên Redis ---

#[derive(Debug, Clone, Serialize)]
pub struct AdminUserItemDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub is_verified_real_user: bool,
    pub cccd_hash: Option<String>,
    pub cccd_duplicate_count: i64,
    pub is_banned: bool,
    pub device_count: i64,
    pub last_ip: Option<String>,
    pub active_sessions: i64,
    pub last_seen_at: DateTime<Utc>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminBannedIpDto {
    pub ip_address: String,
    pub reason: String,
    pub banned_by: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminUsersListResponse {
    pub users: Vec<AdminUserItemDto>,
    pub banned_ips: Vec<AdminBannedIpDto>,
}

#[derive(Debug, Deserialize)]
pub struct BanUserRequest {
    pub is_banned: Option<bool>,
    #[serde(default)]
    pub reason: Option<String>,
    #[serde(default)]
    pub lock_type: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct BanUserResponse {
    pub user_id: Uuid,
    pub is_banned: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct RevokeSessionsResponse {
    pub user_id: Uuid,
    pub deleted_redis_keys: usize,
    pub deleted_db_sessions: i64,
}

#[derive(Debug, Deserialize)]
pub struct ResetUserPasswordRequest {
    pub new_password: String,
    #[serde(default)]
    pub revoke_sessions: Option<bool>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ResetUserPasswordResponse {
    pub user_id: Uuid,
    pub username: String,
    pub revoked_sessions: bool,
}

#[derive(Debug, Deserialize)]
pub struct BanIpRequest {
    pub ip_address: String,
    pub reason: Option<String>,
}

// --- Tab 3: Kiểm duyệt Nội dung & Media ---

#[derive(Debug, Clone, Serialize)]
pub struct AdminModerationPostDto {
    pub id: Uuid,
    pub author_id: Uuid,
    pub author_username: String,
    pub author_display_name: String,
    pub content: String,
    pub media_type: String,
    pub image_urls: Vec<String>,
    pub video_url: Option<String>,
    pub video_thumbnail_url: Option<String>,
    pub visibility: String,
    pub total_media_bytes: u64,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminModerationStoryDto {
    pub id: Uuid,
    pub author_id: Uuid,
    pub author_username: String,
    pub author_display_name: String,
    pub media_type: String,
    pub media_url: String,
    pub thumbnail_url: Option<String>,
    pub caption: String,
    pub is_expired: bool,
    pub total_media_bytes: u64,
    pub expires_at: DateTime<Utc>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminStorageSummaryDto {
    pub posts_dir_bytes: u64,
    pub videos_dir_bytes: u64,
    pub tmp_dir_bytes: u64,
    pub total_upload_bytes: u64,
    pub expired_stories_count: i64,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminModerationContentResponse {
    pub posts: Vec<AdminModerationPostDto>,
    pub stories: Vec<AdminModerationStoryDto>,
    pub storage: AdminStorageSummaryDto,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminCleanupMediaResponse {
    pub deleted_expired_stories: i64,
    pub deleted_orphan_files: usize,
    pub deleted_tmp_files: u64,
    pub freed_bytes: u64,
}

// --- Tab 4: Giám sát Lỗi API & Hệ thống ---

#[derive(Debug, Clone, Serialize)]
pub struct AdminPostgresStatsDto {
    pub connected: bool,
    pub latency_ms: Option<u64>,
    pub pool_size: u32,
    pub idle_connections: usize,
    pub db_size_bytes: i64,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminRedisStatsDto {
    pub connected: bool,
    pub latency_ms: Option<u64>,
    pub used_memory_human: String,
    pub total_keys: i64,
    pub uptime_seconds: i64,
}

#[derive(Debug, Clone, Serialize)]
pub struct AdminSystemStatusDto {
    pub maintenance_mode: bool,
    pub disk_label: String,
    pub disk_free_bytes: u64,
    pub disk_total_bytes: u64,
    pub postgres: AdminPostgresStatsDto,
    pub redis: AdminRedisStatsDto,
}

#[derive(Debug, Deserialize)]
pub struct ToggleMaintenanceRequest {
    pub enabled: bool,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub message: Option<String>,
    #[serde(default)]
    pub eta: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ToggleMaintenanceResponse {
    pub maintenance_mode: bool,
    pub maintenance_title: String,
    pub maintenance_message: String,
    pub estimated_end_time: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct PublicSystemStatusResponse {
    pub ok: bool,
    pub is_maintenance: bool,
    pub maintenance_title: String,
    pub maintenance_message: String,
    pub estimated_end_time: Option<String>,
    pub min_supported_version: i32,
}

#[derive(Debug, Deserialize)]
pub struct SendTestNotificationRequest {
    pub target: String,
    pub title: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct SendTestNotificationResponse {
    pub delivered_to_user_id: Uuid,
    pub username: String,
    pub preview_text: String,
}

/// Phục vụ giao diện Web Dashboard quản trị tích hợp sẵn tại `GET /admin`
/// bằng cách nhúng trực tiếp file `admin_dashboard.html` vào binary Rust.
pub async fn serve_admin_dashboard() -> Html<&'static str> {
    Html(include_str!("../admin_dashboard.html"))
}

/// `GET /api/admin/overview`:
/// Trả về các số liệu thống kê tổng quan theo thời gian thực.
/// Với tin nhắn riêng tư chỉ đếm tổng số lượng bản ghi và gắn nhãn `[Nội dung đã mã hóa E2EE]`.
pub async fn get_admin_overview(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminOverviewDto>>)> {
    let total_users: i64 = sqlx::query_scalar("SELECT COUNT(*)::BIGINT FROM users")
        .fetch_one(&state.db.pg_pool)
        .await?;

    let total_devices: i64 = sqlx::query_scalar("SELECT COUNT(*)::BIGINT FROM user_devices")
        .fetch_one(&state.db.pg_pool)
        .await?;

    let active_devices_24h: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM user_devices \
         WHERE COALESCE(last_active_at, last_seen_at) >= NOW() - INTERVAL '24 hours'",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let active_logged_in_devices: i64 = sqlx::query_scalar(
        "SELECT COUNT(DISTINCT device_id)::BIGINT FROM user_sessions WHERE expires_at > NOW()",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let emulator_devices: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM user_devices WHERE is_emulator = TRUE",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let banned_devices: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM user_devices WHERE is_banned = TRUE",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let total_posts_and_stories: i64 = sqlx::query_scalar(
        "SELECT ( \
             (SELECT COUNT(*) FROM posts) + \
             (SELECT COUNT(*) FROM stories) + \
             (SELECT COUNT(*) FROM group_messages_or_posts WHERE entry_kind = 'POST') \
         )::BIGINT",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let active_couples: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM couples WHERE status IN ('ACTIVE', 'MARRIED')",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    // Chỉ đếm số lượng tin nhắn, tuyệt đối không truy xuất cột ciphertext/nonce hay ảnh kỷ niệm
    let total_e2ee_messages: i64 = sqlx::query_scalar("SELECT COUNT(*)::BIGINT FROM messages")
        .fetch_one(&state.db.pg_pool)
        .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminOverviewDto {
            total_users,
            total_devices,
            active_devices_24h,
            active_logged_in_devices,
            emulator_devices,
            banned_devices,
            total_posts_and_stories,
            active_couples,
            total_e2ee_messages,
            maintenance_mode: state.maintenance_mode.load(Ordering::Relaxed),
            e2ee_privacy_notice: "[Nội dung đã mã hóa E2EE]".to_string(),
        })),
    ))
}

/// `GET /api/admin/devices`:
/// Trả về danh sách toàn bộ thiết bị trong `user_devices` kèm tên gợi nhớ (alias), tên tài khoản liên kết,
/// cấu hình phần cứng (RAM/OS/ABI/Màn hình), điểm giả lập, IP Cloudflare và trạng thái khóa.
pub async fn list_admin_devices(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<AdminUserDeviceDto>>>)> {
    let rows = sqlx::query(
        "SELECT
             ud.device_id,
             ud.alias,
             COALESCE(ud.user_id, latest_sess.user_id) AS user_id,
             u.username,
             u.display_name,
             COALESCE(NULLIF(TRIM(ud.platform), ''), latest_sess.platform, 'android') AS platform,
             ud.manufacturer,
             COALESCE(NULLIF(TRIM(ud.model), ''), latest_sess.device_model, '') AS model,
             ud.device_code,
             ud.brand,
             ud.board,
             ud.hardware,
             ud.os_version,
             ud.sdk_int,
             ud.security_patch,
             ud.total_ram_mb,
             ud.cpu_cores,
             ud.cpu_abi,
             ud.screen_info,
             ud.is_emulator,
             ud.emulator_score,
             COALESCE(NULLIF(TRIM(ud.last_ip), ''), latest_sess.ip_address, '') AS last_ip,
             ud.is_banned,
             (latest_sess.device_id IS NOT NULL) AS has_active_session,
             ud.last_seen_at,
             COALESCE(ud.last_active_at, ud.last_seen_at) AS last_active_at,
             ud.created_at
         FROM user_devices ud
         LEFT JOIN LATERAL (
             SELECT us.user_id, us.device_id, us.device_model, us.platform, us.ip_address
             FROM user_sessions us
             WHERE us.device_id = ud.device_id AND us.expires_at > NOW()
             ORDER BY COALESCE(us.last_active_at, us.created_at) DESC
             LIMIT 1
         ) latest_sess ON TRUE
         LEFT JOIN users u ON u.id = COALESCE(ud.user_id, latest_sess.user_id)
         ORDER BY COALESCE(ud.last_active_at, ud.last_seen_at) DESC",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut devices = Vec::with_capacity(rows.len());
    for row in rows {
        devices.push(AdminUserDeviceDto {
            device_id: row.try_get("device_id")?,
            alias: row.try_get("alias")?,
            user_id: row.try_get("user_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            platform: row.try_get("platform")?,
            manufacturer: row.try_get("manufacturer")?,
            model: row.try_get("model")?,
            device_code: row.try_get("device_code")?,
            brand: row.try_get("brand")?,
            board: row.try_get("board")?,
            hardware: row.try_get("hardware")?,
            os_version: row.try_get("os_version")?,
            sdk_int: row.try_get("sdk_int")?,
            security_patch: row.try_get("security_patch")?,
            total_ram_mb: row.try_get("total_ram_mb")?,
            cpu_cores: row.try_get("cpu_cores")?,
            cpu_abi: row.try_get("cpu_abi")?,
            screen_info: row.try_get("screen_info")?,
            is_emulator: row.try_get("is_emulator")?,
            emulator_score: row.try_get("emulator_score")?,
            last_ip: row.try_get("last_ip")?,
            is_banned: row.try_get("is_banned")?,
            has_active_session: row.try_get("has_active_session")?,
            last_seen_at: row.try_get("last_seen_at")?,
            last_active_at: row.try_get("last_active_at")?,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(devices))))
}

/// `PATCH /api/admin/devices/{device_id}/alias`:
/// Đặt tên gợi nhớ (alias) cho từng `device_id`.
pub async fn update_device_alias(
    State(state): State<AppState>,
    Path(device_id): Path<String>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<UpdateDeviceAliasRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<UpdateDeviceAliasResponse>>)> {
    let clean_device_id = device_id.trim();
    if clean_device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }
    let clean_alias: String = payload.alias.trim().chars().take(128).collect();

    let updated = sqlx::query(
        "UPDATE user_devices SET alias = $2 WHERE device_id = $1 RETURNING device_id, user_id, alias",
    )
    .bind(clean_device_id)
    .bind(&clean_alias)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| {
        AppError::NotFound(format!("Device '{clean_device_id}' not found in user_devices"))
    })?;

    let linked_user_id: Option<Uuid> = updated.try_get("user_id")?;
    let saved_alias: String = updated.try_get("alias")?;
    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        linked_user_id,
        Some(clean_device_id),
        "ADMIN_SET_DEVICE_ALIAS",
        serde_json::json!({
            "target_device_id": clean_device_id,
            "alias": saved_alias,
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UpdateDeviceAliasResponse {
            device_id: clean_device_id.to_string(),
            alias: saved_alias,
        })),
    ))
}

/// `POST /api/admin/devices/{device_id}/ban`:
/// Bật/tắt trạng thái khóa thiết bị (`is_banned = true/false`) trong bảng `user_devices`.
pub async fn toggle_ban_device(
    State(state): State<AppState>,
    Path(device_id): Path<String>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<BanDeviceRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<BanDeviceResponse>>)> {
    let clean_device_id = device_id.trim();
    if clean_device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }

    let explicit_ban = payload.and_then(|Json(body)| body.is_banned);

    let updated_row = match explicit_ban {
        Some(target_banned) => {
            sqlx::query(
                "UPDATE user_devices \
                 SET is_banned = $2 \
                 WHERE device_id = $1 \
                 RETURNING device_id, user_id, is_banned",
            )
            .bind(clean_device_id)
            .bind(target_banned)
            .fetch_optional(&state.db.pg_pool)
            .await?
        }
        None => {
            sqlx::query(
                "UPDATE user_devices \
                 SET is_banned = NOT is_banned \
                 WHERE device_id = $1 \
                 RETURNING device_id, user_id, is_banned",
            )
            .bind(clean_device_id)
            .fetch_optional(&state.db.pg_pool)
            .await?
        }
    };

    let Some(row) = updated_row else {
        return Err(AppError::NotFound(format!(
            "Device '{clean_device_id}' not found in user_devices"
        )));
    };

    let saved_device_id: String = row.try_get("device_id")?;
    let linked_user_id: Option<Uuid> = row.try_get("user_id")?;
    let is_banned: bool = row.try_get("is_banned")?;

    if let Ok(mut conn) = state.db.redis_client.get_multiplexed_async_connection().await {
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("ban_check:dev:{saved_device_id}"))
            .query_async(&mut conn)
            .await;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let audit_action = if is_banned {
        "ADMIN_BAN_DEVICE"
    } else {
        "ADMIN_UNBAN_DEVICE"
    };
    record_audit_log(
        &state,
        linked_user_id,
        Some(&saved_device_id),
        audit_action,
        serde_json::json!({
            "target_device_id": saved_device_id,
            "is_banned": is_banned
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BanDeviceResponse {
            device_id: saved_device_id,
            is_banned,
        })),
    ))
}

/// `GET /api/admin/audit-logs`:
/// Trả về danh sách nhật ký hoạt động gần nhất trong bảng `audit_logs`.
pub async fn list_admin_audit_logs(
    State(state): State<AppState>,
    Query(query): Query<AuditLogsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<AdminAuditLogDto>>>)> {
    let limit = query.limit.unwrap_or(100).clamp(1, 200);
    let action_filter = query
        .action
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("ALL"))
        .map(ToString::to_string);

    let rows = sqlx::query(
        "SELECT
             al.id,
             al.user_id,
             u.username,
             u.display_name,
             al.device_id,
             al.action,
             al.metadata_json,
             al.ip_address,
             al.created_at
         FROM audit_logs al
         LEFT JOIN users u ON u.id = al.user_id
         WHERE ($1::text IS NULL OR al.action = $1)
         ORDER BY al.created_at DESC
         LIMIT $2",
    )
    .bind(action_filter)
    .bind(limit)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut logs = Vec::with_capacity(rows.len());
    for row in rows {
        let meta: SqlxJson<Value> = row.try_get("metadata_json")?;
        logs.push(AdminAuditLogDto {
            id: row.try_get("id")?,
            user_id: row.try_get("user_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            device_id: row.try_get("device_id")?,
            action: row.try_get("action")?,
            metadata_json: meta.0,
            ip_address: row.try_get("ip_address")?,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(logs))))
}

// =========================================================================
// TAB 2: QUẢN LÝ NGƯỜI DÙNG, XÁC THỰC CCCD, CHẶN IP CLOUDFLARE & PHIÊN REDIS
// =========================================================================

/// `GET /api/admin/users`:
/// Danh sách người dùng kèm trạng thái badge "Người dùng thực", hash CCCD (phát hiện trùng),
/// trạng thái khóa tài khoản, số thiết bị, IP gần nhất, phiên đang hoạt động và danh sách IP đang chặn.
pub async fn list_admin_users(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminUsersListResponse>>)> {
    let user_rows = sqlx::query(
        "SELECT
             u.id,
             u.username,
             u.display_name,
             u.avatar_url,
             u.is_verified_real_user,
             u.cccd_hash,
             CASE
                 WHEN u.cccd_hash IS NOT NULL AND TRIM(u.cccd_hash) <> ''
                 THEN COUNT(*) OVER (PARTITION BY u.cccd_hash)::BIGINT
                 ELSE 0::BIGINT
             END AS cccd_duplicate_count,
             u.is_banned,
             (SELECT COUNT(*)::BIGINT FROM user_devices ud WHERE ud.user_id = u.id) AS device_count,
             (SELECT ud.last_ip FROM user_devices ud WHERE ud.user_id = u.id ORDER BY ud.last_seen_at DESC LIMIT 1) AS last_ip,
             (SELECT COUNT(DISTINCT us.device_id)::BIGINT FROM user_sessions us WHERE us.user_id = u.id AND us.expires_at > NOW()) AS active_sessions,
             u.last_seen_at,
             u.created_at
         FROM users u
         ORDER BY u.created_at DESC",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut users = Vec::with_capacity(user_rows.len());
    for row in user_rows {
        users.push(AdminUserItemDto {
            id: row.try_get("id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url")?,
            is_verified_real_user: row.try_get("is_verified_real_user")?,
            cccd_hash: row.try_get("cccd_hash")?,
            cccd_duplicate_count: row.try_get("cccd_duplicate_count")?,
            is_banned: row.try_get("is_banned")?,
            device_count: row.try_get("device_count")?,
            last_ip: row.try_get("last_ip")?,
            active_sessions: row.try_get("active_sessions")?,
            last_seen_at: row.try_get("last_seen_at")?,
            created_at: row.try_get("created_at")?,
        });
    }

    let ip_rows = sqlx::query(
        "SELECT ip_address, reason, banned_by, created_at FROM banned_ips ORDER BY created_at DESC",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut banned_ips = Vec::with_capacity(ip_rows.len());
    for row in ip_rows {
        banned_ips.push(AdminBannedIpDto {
            ip_address: row.try_get("ip_address")?,
            reason: row.try_get("reason")?,
            banned_by: row.try_get("banned_by")?,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminUsersListResponse { users, banned_ips })),
    ))
}

/// `POST /api/admin/users/{user_id}/ban`:
/// Khóa hoặc mở khóa tài khoản người dùng (`users.is_banned`, phân tách `locked_violation` vs `locked_inactive`).
pub async fn toggle_ban_user(
    State(state): State<AppState>,
    Path(user_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<BanUserRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<BanUserResponse>>)> {
    let body = payload.map(|Json(b)| b);
    let explicit_ban = body.as_ref().and_then(|b| b.is_banned);
    let lock_reason = body
        .as_ref()
        .and_then(|b| b.reason.as_deref())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
        .unwrap_or_else(|| "Vi phạm quy định cộng đồng".to_string());
    let lock_status = body
        .as_ref()
        .and_then(|b| b.lock_type.as_deref())
        .map(|s| s.trim().to_ascii_lowercase())
        .filter(|s| s == "locked_inactive" || s == "locked_violation")
        .unwrap_or_else(|| "locked_violation".to_string());

    let current_is_banned: bool = sqlx::query_scalar("SELECT is_banned FROM users WHERE id = $1")
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .ok_or_else(|| AppError::NotFound("Không tìm thấy người dùng".to_string()))?;

    let target_banned = explicit_ban.unwrap_or(!current_is_banned);

    let updated = if target_banned {
        let set_is_banned = lock_status != "locked_inactive";
        sqlx::query(
            "UPDATE users \
             SET is_banned = $4, account_status = $2, locked_at = NOW(), lock_reason = $3 \
             WHERE id = $1 \
             RETURNING id, username, is_banned, locked_at",
        )
        .bind(user_id)
        .bind(&lock_status)
        .bind(&lock_reason)
        .bind(set_is_banned)
        .fetch_one(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "UPDATE users \
             SET is_banned = FALSE, account_status = 'active', locked_at = NULL, lock_reason = NULL \
             WHERE id = $1 \
             RETURNING id, username, is_banned, locked_at",
        )
        .bind(user_id)
        .fetch_one(&state.db.pg_pool)
        .await?
    };

    let is_banned: bool = updated.try_get("is_banned")?;
    let username: String = updated.try_get("username")?;
    let locked_at: Option<DateTime<Utc>> = updated.try_get("locked_at").ok().flatten();

    if let Ok(mut conn) = state.db.redis_client.get_multiplexed_async_connection().await {
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("ban_check:user:{user_id}"))
            .arg(format!("user_account_status:{user_id}"))
            .query_async(&mut conn)
            .await;
    }

    if target_banned && lock_status == "locked_violation" {
        let _ = revoke_all_sessions_internal(&state, user_id).await;
        let deadline_label = locked_at
            .unwrap_or_else(Utc::now)
            .checked_add_signed(chrono::Duration::days(7))
            .unwrap_or_else(Utc::now)
            .format("%d/%m/%Y %H:%M UTC");
        let preview = format!(
            "Tài khoản của bạn bị khóa do vi phạm ({lock_reason}). Bạn có thể gửi khiếu nại trước {deadline_label} trước khi dữ liệu bị xóa vĩnh viễn."
        );
        crate::handlers::notifications::create_and_push_system_notification(
            &state,
            user_id,
            NotificationKind::AccountModeration,
            None,
            None,
            &preview,
        )
        .await;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let action = if is_banned {
        "ADMIN_BAN_USER"
    } else {
        "ADMIN_UNBAN_USER"
    };

    record_audit_log(
        &state,
        Some(user_id),
        None,
        action,
        serde_json::json!({
            "target_user_id": user_id,
            "username": username,
            "is_banned": is_banned,
            "account_status": if is_banned { lock_status.as_str() } else { "active" },
            "reason": if is_banned { Some(lock_reason.as_str()) } else { None }
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BanUserResponse { user_id, is_banned })),
    ))
}

async fn revoke_all_sessions_internal(state: &AppState, user_id: Uuid) -> AppResult<(usize, i64)> {
    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    // Quét và xóa toàn bộ refresh token keys của user trên Redis
    let pattern = format!("refresh:{user_id}:*");
    let mut cursor: u64 = 0;
    let mut keys_to_delete: Vec<String> = Vec::new();
    loop {
        let (next_cursor, batch): (u64, Vec<String>) = redis::cmd("SCAN")
            .arg(cursor)
            .arg("MATCH")
            .arg(&pattern)
            .arg("COUNT")
            .arg(200)
            .query_async(&mut conn)
            .await?;
        keys_to_delete.extend(batch);
        cursor = next_cursor;
        if cursor == 0 {
            break;
        }
    }

    let mut deleted_redis_keys = 0_usize;
    if !keys_to_delete.is_empty() {
        let del_count: i64 = redis::cmd("DEL")
            .arg(&keys_to_delete)
            .query_async(&mut conn)
            .await?;
        deleted_redis_keys = usize::try_from(del_count.max(0)).unwrap_or(0);
    }

    // Đặt mốc thu hồi Access Token tức thì trên Redis (TTL 24h = ACCESS_TOKEN_TTL_SECS)
    let now_ts = Utc::now().timestamp();
    let _: String = redis::cmd("SET")
        .arg(format!("revoked_after:{user_id}"))
        .arg(now_ts)
        .arg("EX")
        .arg(86_400)
        .query_async(&mut conn)
        .await?;

    let db_res = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1")
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await?;
    let deleted_db_sessions = i64::try_from(db_res.rows_affected()).unwrap_or(0);

    Ok((deleted_redis_keys, deleted_db_sessions))
}

/// `POST /api/admin/users/{user_id}/revoke-sessions`:
/// Thu hồi toàn bộ phiên đăng nhập của user trên Redis (`refresh:{user_id}:*` + `revoked_after:{user_id}`)
/// và xóa bảng `user_sessions`.
pub async fn revoke_user_sessions(
    State(state): State<AppState>,
    Path(user_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<(StatusCode, Json<ApiResponse<RevokeSessionsResponse>>)> {
    let exists: bool = sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM users WHERE id = $1)")
        .bind(user_id)
        .fetch_one(&state.db.pg_pool)
        .await?;
    if !exists {
        return Err(AppError::NotFound("Không tìm thấy người dùng".to_string()));
    }

    let (deleted_redis_keys, deleted_db_sessions) =
        revoke_all_sessions_internal(&state, user_id).await?;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_REVOKE_USER_SESSIONS",
        serde_json::json!({
            "target_user_id": user_id,
            "deleted_redis_keys": deleted_redis_keys,
            "deleted_db_sessions": deleted_db_sessions,
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(RevokeSessionsResponse {
            user_id,
            deleted_redis_keys,
            deleted_db_sessions,
        })),
    ))
}

/// `POST /api/admin/users/{user_id}/reset-password`:
/// Đặt lại mật khẩu cho người dùng (băm Argon2id), tùy chọn thu hồi toàn bộ phiên hiện tại.
pub async fn reset_user_password(
    State(state): State<AppState>,
    Path(user_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<ResetUserPasswordRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ResetUserPasswordResponse>>)> {
    crate::handlers::auth::validate_password(&payload.new_password)?;
    let new_hash = crate::handlers::auth::hash_password_argon2id(payload.new_password).await?;

    let row = sqlx::query(
        "UPDATE users SET password_hash = $2 WHERE id = $1 RETURNING username",
    )
    .bind(user_id)
    .bind(&new_hash)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("Không tìm thấy người dùng".to_string()));
    };
    let username: String = row.try_get("username")?;

    let revoke_sessions = payload.revoke_sessions.unwrap_or(true);
    if revoke_sessions {
        let _ = revoke_all_sessions_internal(&state, user_id).await?;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_RESET_PASSWORD",
        serde_json::json!({
            "target_user_id": user_id,
            "username": username,
            "revoked_sessions": revoke_sessions,
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ResetUserPasswordResponse {
            user_id,
            username,
            revoked_sessions: revoke_sessions,
        })),
    ))
}

/// `POST /api/admin/ips/ban`:
/// Chặn địa chỉ IP Cloudflare (`banned_ips` + Redis `banned_ip:{ip}`).
pub async fn ban_cloudflare_ip(
    State(state): State<AppState>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<BanIpRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminBannedIpDto>>)> {
    let ip: String = payload.ip_address.trim().chars().take(64).collect();
    if ip.is_empty() || ip.eq_ignore_ascii_case("unknown") {
        return Err(AppError::BadRequest("Địa chỉ IP không hợp lệ".to_string()));
    }
    let reason: String = payload
        .reason
        .unwrap_or_else(|| "Chặn từ Admin Console".to_string())
        .trim()
        .chars()
        .take(256)
        .collect();

    let row = sqlx::query(
        "INSERT INTO banned_ips (ip_address, reason, banned_by)
         VALUES ($1, $2, 'admin')
         ON CONFLICT (ip_address) DO UPDATE SET reason = EXCLUDED.reason
         RETURNING ip_address, reason, banned_by, created_at",
    )
    .bind(&ip)
    .bind(&reason)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let _: Result<String, _> = redis::cmd("SET")
            .arg(format!("banned_ip:{ip}"))
            .arg("1")
            .query_async(&mut conn)
            .await;
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("ip_ban_cache:{ip}"))
            .query_async(&mut conn)
            .await;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        None,
        None,
        "ADMIN_BAN_IP",
        serde_json::json!({ "banned_ip": ip, "reason": reason }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminBannedIpDto {
            ip_address: row.try_get("ip_address")?,
            reason: row.try_get("reason")?,
            banned_by: row.try_get("banned_by")?,
            created_at: row.try_get("created_at")?,
        })),
    ))
}

/// `DELETE /api/admin/ips/ban/{ip}`:
/// Gỡ chặn địa chỉ IP Cloudflare.
pub async fn unban_cloudflare_ip(
    State(state): State<AppState>,
    Path(ip): Path<String>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let clean_ip = ip.trim();
    if clean_ip.is_empty() {
        return Err(AppError::BadRequest("IP is required".to_string()));
    }

    sqlx::query("DELETE FROM banned_ips WHERE ip_address = $1")
        .bind(clean_ip)
        .execute(&state.db.pg_pool)
        .await?;

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("banned_ip:{clean_ip}"))
            .arg(format!("ip_ban_cache:{clean_ip}"))
            .query_async(&mut conn)
            .await;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        None,
        None,
        "ADMIN_UNBAN_IP",
        serde_json::json!({ "unbanned_ip": clean_ip }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "unbanned": true,
            "ip_address": clean_ip
        }))),
    ))
}

// =========================================================================
// TAB 3: KIỂM DUYỆT NỘI DUNG & MEDIA
// =========================================================================

fn resolve_media_disk_path(upload_dir: &StdPath, url: &str) -> Option<PathBuf> {
    crate::storage::resolve_object_key_disk_path(upload_dir, url)
}

async fn sum_media_urls_bytes(upload_dir: &StdPath, urls: &[String]) -> u64 {
    let mut total = 0_u64;
    for url in urls {
        if let Some(path) = resolve_media_disk_path(upload_dir, url)
            && let Ok(meta) = tokio::fs::metadata(&path).await {
                total = total.saturating_add(meta.len());
            }
    }
    total
}

async fn dir_total_bytes(dir: &StdPath) -> u64 {
    let mut total = 0_u64;
    if let Ok(mut entries) = tokio::fs::read_dir(dir).await {
        while let Ok(Some(entry)) = entries.next_entry().await {
            if let Ok(meta) = entry.metadata().await
                && meta.is_file() {
                    total = total.saturating_add(meta.len());
                }
        }
    }
    total
}

/// `GET /api/admin/moderation/content`:
/// Danh sách bài viết, video 1080p, story 24h kèm dung lượng file thực tế trên đĩa.
pub async fn list_moderation_content(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminModerationContentResponse>>)> {
    let post_rows = sqlx::query(
        "SELECT
             p.id, p.author_id, u.username, u.display_name,
             p.content, p.media_type, p.image_urls, p.video_url, p.video_thumbnail_url,
             p.visibility, p.created_at
         FROM posts p
         JOIN users u ON u.id = p.author_id
         ORDER BY p.created_at DESC
         LIMIT 100",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut posts = Vec::with_capacity(post_rows.len());
    for row in post_rows {
        let image_urls: SqlxJson<Vec<String>> = row.try_get("image_urls")?;
        let video_url: Option<String> = row.try_get("video_url").ok().flatten();
        let video_thumbnail_url: Option<String> = row.try_get("video_thumbnail_url").ok().flatten();

        let mut all_urls = image_urls.0.clone();
        if let Some(ref v) = video_url {
            all_urls.push(v.clone());
        }
        if let Some(ref t) = video_thumbnail_url {
            all_urls.push(t.clone());
        }
        let total_media_bytes = sum_media_urls_bytes(&state.config.upload_dir, &all_urls).await;

        posts.push(AdminModerationPostDto {
            id: row.try_get("id")?,
            author_id: row.try_get("author_id")?,
            author_username: row.try_get("username")?,
            author_display_name: row.try_get("display_name")?,
            content: row.try_get("content")?,
            media_type: row.try_get("media_type")?,
            image_urls: image_urls.0,
            video_url,
            video_thumbnail_url,
            visibility: row.try_get("visibility")?,
            total_media_bytes,
            created_at: row.try_get("created_at")?,
        });
    }

    let story_rows = sqlx::query(
        "SELECT
             s.id, s.author_id, u.username, u.display_name,
             s.media_type, s.media_url, s.thumbnail_url, s.caption,
             s.expires_at, s.created_at
         FROM stories s
         JOIN users u ON u.id = s.author_id
         ORDER BY s.created_at DESC
         LIMIT 100",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let now = Utc::now();
    let mut stories = Vec::with_capacity(story_rows.len());
    for row in story_rows {
        let media_url: String = row.try_get("media_url")?;
        let thumbnail_url: Option<String> = row.try_get("thumbnail_url").ok().flatten();
        let expires_at: DateTime<Utc> = row.try_get("expires_at")?;

        let mut urls = vec![media_url.clone()];
        if let Some(ref t) = thumbnail_url {
            urls.push(t.clone());
        }
        let total_media_bytes = sum_media_urls_bytes(&state.config.upload_dir, &urls).await;

        stories.push(AdminModerationStoryDto {
            id: row.try_get("id")?,
            author_id: row.try_get("author_id")?,
            author_username: row.try_get("username")?,
            author_display_name: row.try_get("display_name")?,
            media_type: row.try_get("media_type")?,
            media_url,
            thumbnail_url,
            caption: row.try_get("caption")?,
            is_expired: expires_at <= now,
            total_media_bytes,
            expires_at,
            created_at: row.try_get("created_at")?,
        });
    }

    let expired_stories_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM stories WHERE expires_at <= NOW()",
    )
    .fetch_one(&state.db.pg_pool)
    .await?;

    let posts_dir = state.config.upload_dir.join("posts");
    let videos_dir = state.config.upload_dir.join("videos");
    let tmp_dir = state.config.upload_dir.join("tmp");
    let (posts_dir_bytes, videos_dir_bytes, tmp_dir_bytes) = tokio::join!(
        dir_total_bytes(&posts_dir),
        dir_total_bytes(&videos_dir),
        dir_total_bytes(&tmp_dir),
    );

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminModerationContentResponse {
            posts,
            stories,
            storage: AdminStorageSummaryDto {
                posts_dir_bytes,
                videos_dir_bytes,
                tmp_dir_bytes,
                total_upload_bytes: posts_dir_bytes + videos_dir_bytes + tmp_dir_bytes,
                expired_stories_count,
            },
        })),
    ))
}

#[derive(Debug, Deserialize)]
pub struct AdminModeratePostRequest {
    #[serde(default)]
    pub reason: Option<String>,
}

/// `DELETE /api/admin/moderation/posts/{post_id}`:
/// Admin xóa bài viết vi phạm, dọn file media và gửi thông báo realtime cho chủ bài viết.
pub async fn admin_delete_post(
    State(state): State<AppState>,
    Path(post_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<AdminModeratePostRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let row = sqlx::query(
        "SELECT author_id, image_urls, video_url, video_thumbnail_url FROM posts WHERE id = $1",
    )
    .bind(post_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy bài viết".to_string()))?;

    let author_id: Uuid = row.try_get("author_id")?;
    let image_urls: SqlxJson<Vec<String>> = row.try_get("image_urls")?;
    let video_url: Option<String> = row.try_get("video_url").ok().flatten();
    let video_thumbnail_url: Option<String> = row.try_get("video_thumbnail_url").ok().flatten();
    let reason = payload
        .and_then(|Json(b)| b.reason)
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "Vi phạm tiêu chuẩn cộng đồng".to_string());

    sqlx::query("DELETE FROM posts WHERE id = $1")
        .bind(post_id)
        .execute(&state.db.pg_pool)
        .await?;

    for url in &image_urls.0 {
        cleanup_unreferenced_media_url(&state, url).await;
    }
    if let Some(ref v) = video_url {
        cleanup_unreferenced_media_url(&state, v).await;
    }
    if let Some(ref t) = video_thumbnail_url {
        cleanup_unreferenced_media_url(&state, t).await;
    }

    let now_label = Utc::now().format("%d/%m/%Y %H:%M UTC");
    let notif_preview = format!(
        "Bài viết của bạn đã bị quản trị viên xóa lúc {now_label}. Lý do: {reason}"
    );
    crate::handlers::notifications::create_and_push_system_notification(
        &state,
        author_id,
        NotificationKind::PostModeration,
        None,
        Some(post_id),
        &notif_preview,
    )
    .await;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(author_id),
        None,
        "ADMIN_DELETE_POST",
        serde_json::json!({ "post_id": post_id, "author_id": author_id, "reason": reason }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "deleted": true,
            "post_id": post_id,
            "notified_author": true
        }))),
    ))
}

/// `POST /api/admin/moderation/posts/{post_id}/flag`:
/// Admin đánh dấu vi phạm / ẩn bài viết khỏi Feed và gửi thông báo realtime cho chủ bài viết.
pub async fn admin_flag_post(
    State(state): State<AppState>,
    Path(post_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<AdminModeratePostRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let reason = payload
        .and_then(|Json(b)| b.reason)
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "Nội dung bị đánh dấu vi phạm quy định cộng đồng".to_string());

    let row = sqlx::query(
        "UPDATE posts \
         SET is_hidden = TRUE, moderation_reason = $2, moderated_at = NOW() \
         WHERE id = $1 \
         RETURNING author_id",
    )
    .bind(post_id)
    .bind(&reason)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy bài viết".to_string()))?;

    let author_id: Uuid = row.try_get("author_id")?;
    let now_label = Utc::now().format("%d/%m/%Y %H:%M UTC");
    let notif_preview = format!(
        "Bài viết của bạn đã bị đánh dấu vi phạm và ẩn khỏi bảng tin lúc {now_label}. Lý do: {reason}"
    );
    crate::handlers::notifications::create_and_push_system_notification(
        &state,
        author_id,
        NotificationKind::PostModeration,
        Some(post_id),
        Some(post_id),
        &notif_preview,
    )
    .await;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(author_id),
        None,
        "ADMIN_FLAG_POST",
        serde_json::json!({ "post_id": post_id, "author_id": author_id, "reason": reason }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "flagged": true,
            "is_hidden": true,
            "post_id": post_id,
            "notified_author": true
        }))),
    ))
}

/// `DELETE /api/admin/moderation/stories/{story_id}`:
/// Admin xóa story vi phạm và dọn file media không còn tham chiếu.
pub async fn admin_delete_story(
    State(state): State<AppState>,
    Path(story_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let row = sqlx::query(
        "SELECT author_id, media_url, thumbnail_url FROM stories WHERE id = $1",
    )
    .bind(story_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy Story".to_string()))?;

    let author_id: Uuid = row.try_get("author_id")?;
    let media_url: String = row.try_get("media_url")?;
    let thumbnail_url: Option<String> = row.try_get("thumbnail_url").ok().flatten();

    sqlx::query("DELETE FROM stories WHERE id = $1")
        .bind(story_id)
        .execute(&state.db.pg_pool)
        .await?;

    cleanup_unreferenced_media_url(&state, &media_url).await;
    if let Some(ref t) = thumbnail_url {
        cleanup_unreferenced_media_url(&state, t).await;
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(author_id),
        None,
        "ADMIN_DELETE_STORY",
        serde_json::json!({ "story_id": story_id, "author_id": author_id }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "deleted": true,
            "story_id": story_id
        }))),
    ))
}

const ORPHAN_MEDIA_GRACE_AGE_SECS: u64 = 2 * 3600;
const MAX_ORPHAN_CANDIDATES_PER_RUN: usize = 50_000;

fn is_eligible_orphan_file_age(now: SystemTime, modified: SystemTime, grace_age: Duration) -> bool {
    match now.duration_since(modified) {
        Ok(age) => age >= grace_age,
        Err(_) => false,
    }
}

fn mark_referenced_url(
    upload_dir: &StdPath,
    url: &str,
    candidates: &mut HashMap<PathBuf, u64>,
) {
    if let Some(p) = resolve_media_disk_path(upload_dir, url) {
        candidates.remove(&p);
    }
}

async fn mark_referenced_single_col_stream(
    pool: &sqlx::PgPool,
    sql: &str,
    col: &str,
    upload_dir: &StdPath,
    candidates: &mut HashMap<PathBuf, u64>,
) -> AppResult<()> {
    if candidates.is_empty() {
        return Ok(());
    }
    let mut rows = sqlx::query(sql).fetch(pool);
    while let Some(row) = rows.try_next().await? {
        if let Ok(Some(val)) = row.try_get::<Option<String>, _>(col) {
            mark_referenced_url(upload_dir, &val, candidates);
        } else if let Ok(val) = row.try_get::<String, _>(col) {
            mark_referenced_url(upload_dir, &val, candidates);
        }
        if candidates.is_empty() {
            break;
        }
    }
    Ok(())
}

async fn mark_referenced_json_array_stream(
    pool: &sqlx::PgPool,
    sql: &str,
    col: &str,
    upload_dir: &StdPath,
    candidates: &mut HashMap<PathBuf, u64>,
) -> AppResult<()> {
    if candidates.is_empty() {
        return Ok(());
    }
    let mut rows = sqlx::query(sql).fetch(pool);
    while let Some(row) = rows.try_next().await? {
        if let Ok(urls) = row.try_get::<SqlxJson<Vec<String>>, _>(col) {
            for u in &urls.0 {
                mark_referenced_url(upload_dir, u, candidates);
            }
        }
        if candidates.is_empty() {
            break;
        }
    }
    Ok(())
}

/// `POST /api/admin/moderation/cleanup`:
/// Dọn dẹp story quá hạn chưa lưu trữ (`expires_at <= NOW() AND is_archived = FALSE`),
/// file media mồ côi trong `posts/` & `videos/` (có ngưỡng grace age 2 giờ) và file tạm `.part`/`.json` cũ trong `tmp/`.
pub async fn admin_cleanup_media(
    State(state): State<AppState>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminCleanupMediaResponse>>)> {
    // 1. Xóa story quá hạn (> 24h) chưa được lưu trữ
    let expired_res =
        sqlx::query("DELETE FROM stories WHERE expires_at <= NOW() AND is_archived = FALSE")
            .execute(&state.db.pg_pool)
            .await?;
    let deleted_expired_stories = i64::try_from(expired_res.rows_affected()).unwrap_or(0);

    // 2. Thu thập các file trên đĩa đủ ngưỡng grace age (tránh xóa file mới upload chưa kịp gắn record)
    let now = SystemTime::now();
    let grace_age = Duration::from_secs(ORPHAN_MEDIA_GRACE_AGE_SECS);
    let mut orphan_candidates: HashMap<PathBuf, u64> = HashMap::new();

    for sub in ["posts", "videos"] {
        let dir = state.config.upload_dir.join(sub);
        if let Ok(mut entries) = tokio::fs::read_dir(&dir).await {
            while let Ok(Some(entry)) = entries.next_entry().await {
                if orphan_candidates.len() >= MAX_ORPHAN_CANDIDATES_PER_RUN {
                    break;
                }
                let path = entry.path();
                if let Ok(meta) = entry.metadata().await
                    && meta.is_file()
                    && let Ok(modified) = meta.modified()
                    && is_eligible_orphan_file_age(now, modified, grace_age)
                {
                    orphan_candidates.insert(path, meta.len());
                }
            }
        }
    }

    // 3. Stream từng bảng tham chiếu (không dùng fetch_all không giới hạn vào RAM) để loại trừ file đang dùng
    let upload_dir = &state.config.upload_dir;

    if !orphan_candidates.is_empty() {
        let mut post_rows = sqlx::query(
            "SELECT image_urls, video_url, video_thumbnail_url \
             FROM posts \
             WHERE video_url IS NOT NULL \
                OR video_thumbnail_url IS NOT NULL \
                OR (jsonb_typeof(image_urls) = 'array' AND jsonb_array_length(image_urls) > 0)",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = post_rows.try_next().await? {
            if let Ok(imgs) = row.try_get::<SqlxJson<Vec<String>>, _>("image_urls") {
                for u in &imgs.0 {
                    mark_referenced_url(upload_dir, u, &mut orphan_candidates);
                }
            }
            if let Ok(Some(v)) = row.try_get::<Option<String>, _>("video_url") {
                mark_referenced_url(upload_dir, &v, &mut orphan_candidates);
            }
            if let Ok(Some(t)) = row.try_get::<Option<String>, _>("video_thumbnail_url") {
                mark_referenced_url(upload_dir, &t, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    if !orphan_candidates.is_empty() {
        let mut story_rows = sqlx::query(
            "SELECT media_url, thumbnail_url FROM stories \
             WHERE media_url <> '' OR thumbnail_url IS NOT NULL",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = story_rows.try_next().await? {
            if let Ok(m) = row.try_get::<String, _>("media_url") {
                mark_referenced_url(upload_dir, &m, &mut orphan_candidates);
            }
            if let Ok(Some(t)) = row.try_get::<Option<String>, _>("thumbnail_url") {
                mark_referenced_url(upload_dir, &t, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    if !orphan_candidates.is_empty() {
        let mut group_msg_rows = sqlx::query(
            "SELECT image_urls, video_url, video_thumbnail_url, file_url \
             FROM group_messages_or_posts \
             WHERE video_url IS NOT NULL \
                OR video_thumbnail_url IS NOT NULL \
                OR file_url IS NOT NULL \
                OR (jsonb_typeof(image_urls) = 'array' AND jsonb_array_length(image_urls) > 0)",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = group_msg_rows.try_next().await? {
            if let Ok(imgs) = row.try_get::<SqlxJson<Vec<String>>, _>("image_urls") {
                for u in &imgs.0 {
                    mark_referenced_url(upload_dir, u, &mut orphan_candidates);
                }
            }
            if let Ok(Some(v)) = row.try_get::<Option<String>, _>("video_url") {
                mark_referenced_url(upload_dir, &v, &mut orphan_candidates);
            }
            if let Ok(Some(t)) = row.try_get::<Option<String>, _>("video_thumbnail_url") {
                mark_referenced_url(upload_dir, &t, &mut orphan_candidates);
            }
            if let Ok(Some(f)) = row.try_get::<Option<String>, _>("file_url") {
                mark_referenced_url(upload_dir, &f, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    if !orphan_candidates.is_empty() {
        let mut message_rows = sqlx::query(
            "SELECT file_url, ciphertext, encrypted_payload FROM messages \
             WHERE file_url IS NOT NULL \
                OR encrypted_payload IS NOT NULL \
                OR ciphertext LIKE '%uploads/%' \
                OR ciphertext LIKE '%/media/%'",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = message_rows.try_next().await? {
            if let Ok(Some(f)) = row.try_get::<Option<String>, _>("file_url") {
                mark_referenced_url(upload_dir, &f, &mut orphan_candidates);
            }
            if let Ok(ct) = row.try_get::<String, _>("ciphertext") {
                mark_referenced_url(upload_dir, &ct, &mut orphan_candidates);
            }
            if let Ok(Some(ep)) = row.try_get::<Option<String>, _>("encrypted_payload") {
                mark_referenced_url(upload_dir, &ep, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    // Các bảng/cột tham chiếu bổ sung: moments, market_items, conversation_background_images,
    // conversation_backgrounds, user_reports, users (avatar_url, cover_url), groups (avatar_url), couple_memories/shared_memories.
    mark_referenced_single_col_stream(
        &state.db.pg_pool,
        "SELECT image_url FROM moments WHERE image_url <> ''",
        "image_url",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    mark_referenced_json_array_stream(
        &state.db.pg_pool,
        "SELECT media_urls FROM market_items \
         WHERE jsonb_typeof(media_urls) = 'array' AND jsonb_array_length(media_urls) > 0",
        "media_urls",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    if !orphan_candidates.is_empty() {
        let mut bg_rows = sqlx::query(
            "SELECT image_url, file_path FROM conversation_background_images \
             WHERE image_url <> '' OR file_path <> ''",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = bg_rows.try_next().await? {
            if let Ok(url) = row.try_get::<String, _>("image_url") {
                mark_referenced_url(upload_dir, &url, &mut orphan_candidates);
            }
            if let Ok(fp) = row.try_get::<String, _>("file_path") {
                mark_referenced_url(upload_dir, &fp, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    mark_referenced_single_col_stream(
        &state.db.pg_pool,
        "SELECT image_url FROM conversation_backgrounds WHERE image_url IS NOT NULL AND image_url <> ''",
        "image_url",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    mark_referenced_json_array_stream(
        &state.db.pg_pool,
        "SELECT evidence_urls FROM user_reports \
         WHERE jsonb_typeof(evidence_urls) = 'array' AND jsonb_array_length(evidence_urls) > 0",
        "evidence_urls",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    if !orphan_candidates.is_empty() {
        let mut user_rows = sqlx::query(
            "SELECT avatar_url, cover_url FROM users \
             WHERE avatar_url IS NOT NULL OR cover_url IS NOT NULL",
        )
        .fetch(&state.db.pg_pool);
        while let Some(row) = user_rows.try_next().await? {
            if let Ok(Some(a)) = row.try_get::<Option<String>, _>("avatar_url") {
                mark_referenced_url(upload_dir, &a, &mut orphan_candidates);
            }
            if let Ok(Some(c)) = row.try_get::<Option<String>, _>("cover_url") {
                mark_referenced_url(upload_dir, &c, &mut orphan_candidates);
            }
            if orphan_candidates.is_empty() {
                break;
            }
        }
    }

    mark_referenced_single_col_stream(
        &state.db.pg_pool,
        "SELECT avatar_url FROM groups WHERE avatar_url IS NOT NULL AND avatar_url <> ''",
        "avatar_url",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    mark_referenced_single_col_stream(
        &state.db.pg_pool,
        "SELECT image_url FROM couple_memories WHERE image_url IS NOT NULL AND image_url <> ''",
        "image_url",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    mark_referenced_single_col_stream(
        &state.db.pg_pool,
        "SELECT image_url FROM shared_memories WHERE image_url IS NOT NULL AND image_url <> ''",
        "image_url",
        upload_dir,
        &mut orphan_candidates,
    )
    .await?;

    // 4. Xóa các file mồ côi đã qua ngưỡng grace age
    let mut deleted_orphan_files = 0_usize;
    let mut freed_bytes = 0_u64;

    for (path, file_len) in orphan_candidates {
        if tokio::fs::remove_file(&path).await.is_ok() {
            deleted_orphan_files += 1;
            freed_bytes = freed_bytes.saturating_add(file_len);
        }
    }

    // 5. Dọn thêm file chunk tạm quá hạn
    let deleted_tmp_files = purge_stale_video_upload_parts(&state).await.unwrap_or(0);

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        None,
        None,
        "ADMIN_CLEANUP_MEDIA",
        serde_json::json!({
            "deleted_expired_stories": deleted_expired_stories,
            "deleted_orphan_files": deleted_orphan_files,
            "deleted_tmp_files": deleted_tmp_files,
            "freed_bytes": freed_bytes,
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminCleanupMediaResponse {
            deleted_expired_stories,
            deleted_orphan_files,
            deleted_tmp_files,
            freed_bytes,
        })),
    ))
}

// =========================================================================
// TAB 4: GIÁM SÁT LỖI API & HỆ THỐNG
// =========================================================================

async fn probe_disk_space() -> (String, u64, u64) {
    #[cfg(target_os = "windows")]
    {
        let output = tokio::process::Command::new("powershell")
            .args([
                "-NoProfile",
                "-Command",
                "$d = Get-PSDrive -Name C; Write-Output \"$($d.Free)|$($d.Free + $d.Used)\"",
            ])
            .output()
            .await;

        if let Ok(out) = output {
            let text = String::from_utf8_lossy(&out.stdout);
            let parts: Vec<&str> = text.trim().split('|').collect();
            if parts.len() == 2 {
                let free = parts[0].trim().parse::<u64>().unwrap_or(0);
                let total = parts[1].trim().parse::<u64>().unwrap_or(0);
                return ("C:\\".to_string(), free, total);
            }
        }
        ("C:\\".to_string(), 0, 0)
    }

    #[cfg(not(target_os = "windows"))]
    {
        let output = tokio::process::Command::new("df")
            .args(["-B1", "/"])
            .output()
            .await;
        if let Ok(out) = output {
            let text = String::from_utf8_lossy(&out.stdout);
            if let Some(line) = text.lines().nth(1) {
                let cols: Vec<&str> = line.split_whitespace().collect();
                if cols.len() >= 4 {
                    let total = cols[1].parse::<u64>().unwrap_or(0);
                    let free = cols[3].parse::<u64>().unwrap_or(0);
                    return ("/ (Container Root)".to_string(), free, total);
                }
            }
        }
        ("/".to_string(), 0, 0)
    }
}

fn parse_redis_info_field(info: &str, key: &str) -> Option<String> {
    for line in info.lines() {
        if let Some(rest) = line.strip_prefix(key)
            && let Some(val) = rest.strip_prefix(':') {
                return Some(val.trim().to_string());
            }
    }
    None
}

/// `GET /api/admin/system/status`:
/// Thông số ổ C: còn trống, PostgreSQL, Redis, và trạng thái Chế độ bảo trì.
pub async fn get_system_status(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<AdminSystemStatusDto>>)> {
    let ((disk_label, disk_free_bytes, disk_total_bytes), pg_health, redis_health) = tokio::join!(
        probe_disk_space(),
        state.db.check_postgres(),
        state.db.check_redis(),
    );

    let db_size_bytes: i64 = sqlx::query_scalar("SELECT pg_database_size(current_database())::BIGINT")
        .fetch_one(&state.db.pg_pool)
        .await
        .unwrap_or(0);

    let pool_size = state.db.pg_pool.size();
    let idle_connections = state.db.pg_pool.num_idle();

    let mut used_memory_human = "-".to_string();
    let mut uptime_seconds = 0_i64;
    let mut total_keys = 0_i64;

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        if let Ok(info) = redis::cmd("INFO").query_async::<String>(&mut conn).await {
            if let Some(mem) = parse_redis_info_field(&info, "used_memory_human") {
                used_memory_human = mem;
            }
            if let Some(up) = parse_redis_info_field(&info, "uptime_in_seconds") {
                uptime_seconds = up.parse::<i64>().unwrap_or(0);
            }
        }
        if let Ok(dbsize) = redis::cmd("DBSIZE").query_async::<i64>(&mut conn).await {
            total_keys = dbsize;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AdminSystemStatusDto {
            maintenance_mode: state.maintenance_mode.load(Ordering::Relaxed),
            disk_label,
            disk_free_bytes,
            disk_total_bytes,
            postgres: AdminPostgresStatsDto {
                connected: pg_health.connected,
                latency_ms: pg_health.latency_ms,
                pool_size,
                idle_connections,
                db_size_bytes,
            },
            redis: AdminRedisStatsDto {
                connected: redis_health.connected,
                latency_ms: redis_health.latency_ms,
                used_memory_human,
                total_keys,
                uptime_seconds,
            },
        })),
    ))
}

/// `GET /api/admin/system/errors`:
/// Danh sách realtime các request lỗi 4xx/5xx gần nhất từ app gửi lên.
pub async fn list_recent_api_errors(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<ApiErrorLogEntry>>>)> {
    let guard: &VecDeque<ApiErrorLogEntry> = &*state.recent_api_errors.read().await;
    let items: Vec<ApiErrorLogEntry> = guard.iter().cloned().collect();
    Ok((StatusCode::OK, Json(ApiResponse::ok(items))))
}

/// `GET /api/v1/system/status`:
/// Endpoint public nhẹ trả về trạng thái hoạt động, cờ bảo trì và `min_supported_version`.
pub async fn get_public_system_status(
    State(state): State<AppState>,
) -> (StatusCode, Json<PublicSystemStatusResponse>) {
    let info = state.maintenance_info.read().await.clone();
    let is_maintenance = state.maintenance_mode.load(Ordering::Relaxed);
    let min_supported_version = std::env::var("MIN_SUPPORTED_VERSION_ANDROID")
        .ok()
        .and_then(|v| v.parse::<i32>().ok())
        .unwrap_or(1);
    (
        StatusCode::OK,
        Json(PublicSystemStatusResponse {
            ok: !is_maintenance,
            is_maintenance,
            maintenance_title: info.title,
            maintenance_message: info.message,
            estimated_end_time: info.eta,
            min_supported_version,
        }),
    )
}

/// `POST /api/admin/system/maintenance`:
/// Công tắc bật/tắt Chế độ bảo trì toàn hệ thống.
pub async fn toggle_maintenance_mode(
    State(state): State<AppState>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<ToggleMaintenanceRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ToggleMaintenanceResponse>>)> {
    state
        .maintenance_mode
        .store(payload.enabled, Ordering::Relaxed);

    let updated_info = {
        let mut guard = state.maintenance_info.write().await;
        guard.enabled = payload.enabled;
        if let Some(title) = payload.title.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) {
            guard.title = title;
        }
        if let Some(message) = payload.message.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) {
            guard.message = message;
        }
        if payload.eta.is_some() {
            guard.eta = payload.eta.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
        }
        guard.clone()
    };

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let _: Result<String, _> = redis::cmd("SET")
            .arg("system:maintenance_mode")
            .arg(if payload.enabled { "1" } else { "0" })
            .query_async(&mut conn)
            .await;
        if let Ok(serialized) = serde_json::to_string(&updated_info) {
            let _: Result<String, _> = redis::cmd("SET")
                .arg("system:maintenance_info")
                .arg(serialized)
                .query_async(&mut conn)
                .await;
        }
    }

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        None,
        None,
        "ADMIN_TOGGLE_MAINTENANCE",
        serde_json::json!({
            "maintenance_mode": updated_info.enabled,
            "title": updated_info.title,
            "eta": updated_info.eta
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ToggleMaintenanceResponse {
            maintenance_mode: updated_info.enabled,
            maintenance_title: updated_info.title,
            maintenance_message: updated_info.message,
            estimated_end_time: updated_info.eta,
        })),
    ))
}

/// `POST /api/admin/notifications/test`:
/// Gửi Push Notification test realtime tới một user cụ thể (nhận theo UUID hoặc username).
pub async fn send_test_notification(
    State(state): State<AppState>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<SendTestNotificationRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<SendTestNotificationResponse>>)> {
    let target_raw = payload.target.trim();
    if target_raw.is_empty() {
        return Err(AppError::BadRequest(
            "Vui lòng nhập User ID (UUID) hoặc username".to_string(),
        ));
    }

    let user_row = if let Ok(uid) = Uuid::parse_str(target_raw) {
        sqlx::query("SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE id = $1 LIMIT 1")
            .bind(uid)
            .fetch_optional(&state.db.pg_pool)
            .await?
    } else {
        let clean_uname = target_raw.trim_start_matches('@');
        sqlx::query("SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE LOWER(username) = LOWER($1) LIMIT 1")
            .bind(clean_uname)
            .fetch_optional(&state.db.pg_pool)
            .await?
    }
    .ok_or_else(|| AppError::NotFound(format!("Không tìm thấy user '{target_raw}'")))?;

    let user_id: Uuid = user_row.try_get("id")?;
    let username: String = user_row.try_get("username")?;
    let display_name: String = user_row.try_get("display_name")?;
    let avatar_url: Option<String> = user_row.try_get("avatar_url").ok().flatten();
    let is_verified: bool = user_row.try_get("is_verified_real_user").unwrap_or(false);

    let title = payload.title.trim();
    let msg = payload.message.trim();
    let preview_text: String = if title.is_empty() {
        msg.chars().take(180).collect()
    } else {
        format!("[{title}] {msg}").chars().take(180).collect()
    };
    if preview_text.is_empty() {
        return Err(AppError::BadRequest(
            "Nội dung thông báo test không được để trống".to_string(),
        ));
    }

    let dto = NotificationItemDto {
        id: Uuid::now_v7(),
        notification_type: NotificationKind::PostComment,
        actor: PostAuthorDto {
            id: user_id,
            username: username.clone(),
            display_name,
            avatar_url,
            is_verified_real_user: is_verified,
            is_live: false,
            active_live_room_id: None,
        },
        post_id: None,
        comment_id: None,
        reference_id: None,
        preview_text: preview_text.clone(),
        is_read: false,
        created_at: Utc::now(),
    };

    let event = WsEvent::NotificationReceived { notification: dto };
    let encoded = serde_json::to_string(&event)
        .map_err(|err| AppError::Internal(format!("serialize notification failed: {err}")))?;

    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;
    let _: i64 = redis::cmd("PUBLISH")
        .arg(format!("user_channel:{user_id}"))
        .arg(&encoded)
        .query_async(&mut conn)
        .await?;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_SEND_TEST_NOTIFICATION",
        serde_json::json!({
            "target_user_id": user_id,
            "username": username,
            "preview_text": preview_text,
        }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SendTestNotificationResponse {
            delivered_to_user_id: user_id,
            username,
            preview_text,
        })),
    ))
}

// =========================================================================
// TAB 5: QUẢN LÝ BÁN CHUYÊN (PRO SHOP)
// =========================================================================

#[derive(Debug, Clone, Serialize)]
pub struct AdminProSellerApplicationDto {
    pub id: Uuid,
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    pub is_verified_real_user: bool,
    pub seller_tier: String,
    pub shop_name: String,
    pub shop_category: String,
    pub description: String,
    pub status: String,
    pub admin_note: Option<String>,
    pub created_at: DateTime<Utc>,
    pub reviewed_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Default, Deserialize)]
pub struct RejectProSellerRequest {
    #[serde(default)]
    pub admin_note: Option<String>,
}

/// `GET /api/v1/admin/pro-sellers` & `/api/admin/pro-sellers`
pub async fn list_admin_pro_sellers(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<AdminProSellerApplicationDto>>>)> {
    let rows = sqlx::query(
        "SELECT a.id, a.user_id, u.username, u.display_name, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user, \
                COALESCE(u.seller_tier, 'personal') AS seller_tier, \
                a.shop_name, a.shop_category, a.description, a.status, a.admin_note, \
                a.created_at, a.reviewed_at \
         FROM pro_seller_applications a \
         INNER JOIN users u ON u.id = a.user_id \
         ORDER BY CASE WHEN a.status = 'pending' THEN 0 ELSE 1 END, a.created_at DESC \
         LIMIT 200",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut items = Vec::with_capacity(rows.len());
    for row in rows {
        items.push(AdminProSellerApplicationDto {
            id: row.try_get("id")?,
            user_id: row.try_get("user_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            seller_tier: row
                .try_get::<String, _>("seller_tier")
                .unwrap_or_else(|_| "personal".to_string()),
            shop_name: row.try_get("shop_name")?,
            shop_category: row.try_get("shop_category")?,
            description: row.try_get("description")?,
            status: row.try_get("status")?,
            admin_note: row.try_get("admin_note").ok().flatten(),
            created_at: row.try_get("created_at")?,
            reviewed_at: row.try_get("reviewed_at").ok().flatten(),
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(items))))
}

/// `POST /api/v1/admin/pro-sellers/{application_id}/approve`
pub async fn approve_pro_seller(
    State(state): State<AppState>,
    Path(application_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let mut tx = state.db.pg_pool.begin().await?;

    let app_row = sqlx::query(
        "SELECT user_id, shop_name, description FROM pro_seller_applications WHERE id = $1",
    )
    .bind(application_id)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy đơn đăng ký Bán chuyên".to_string()))?;

    let user_id: Uuid = app_row.try_get("user_id")?;
    let shop_name: String = app_row.try_get("shop_name")?;
    let description: String = app_row.try_get("description")?;

    sqlx::query(
        "UPDATE pro_seller_applications \
         SET status = 'approved', reviewed_at = NOW(), admin_note = NULL \
         WHERE id = $1",
    )
    .bind(application_id)
    .execute(&mut *tx)
    .await?;

    sqlx::query(
        "UPDATE users \
         SET seller_tier = 'pro', shop_name = $2, shop_description = $3 \
         WHERE id = $1",
    )
    .bind(user_id)
    .bind(&shop_name)
    .bind(&description)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_APPROVE_PRO_SELLER",
        serde_json::json!({ "application_id": application_id, "shop_name": shop_name }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "approved": true,
            "application_id": application_id,
            "user_id": user_id,
            "seller_tier": "pro"
        }))),
    ))
}

/// `POST /api/v1/admin/pro-sellers/{application_id}/reject`
pub async fn reject_pro_seller(
    State(state): State<AppState>,
    Path(application_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<RejectProSellerRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let admin_note = payload
        .and_then(|Json(b)| b.admin_note)
        .map(|s| s.trim().chars().take(500).collect::<String>())
        .filter(|s| !s.is_empty());

    let mut tx = state.db.pg_pool.begin().await?;

    let app_row = sqlx::query("SELECT user_id FROM pro_seller_applications WHERE id = $1")
        .bind(application_id)
        .fetch_optional(&mut *tx)
        .await?
        .ok_or_else(|| AppError::NotFound("Không tìm thấy đơn đăng ký Bán chuyên".to_string()))?;

    let user_id: Uuid = app_row.try_get("user_id")?;

    sqlx::query(
        "UPDATE pro_seller_applications \
         SET status = 'rejected', admin_note = $2, reviewed_at = NOW() \
         WHERE id = $1",
    )
    .bind(application_id)
    .bind(&admin_note)
    .execute(&mut *tx)
    .await?;

    sqlx::query("UPDATE users SET seller_tier = 'personal' WHERE id = $1")
        .bind(user_id)
        .execute(&mut *tx)
        .await?;

    tx.commit().await?;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_REJECT_PRO_SELLER",
        serde_json::json!({ "application_id": application_id, "admin_note": admin_note }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "rejected": true,
            "application_id": application_id,
            "user_id": user_id,
            "seller_tier": "personal"
        }))),
    ))
}

/// `POST /api/v1/admin/pro-sellers/{user_id}/revoke`
pub async fn revoke_pro_seller(
    State(state): State<AppState>,
    Path(user_id): Path<Uuid>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    payload: Option<Json<RejectProSellerRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let admin_note = payload
        .and_then(|Json(b)| b.admin_note)
        .map(|s| s.trim().chars().take(500).collect::<String>())
        .filter(|s| !s.is_empty());

    let mut tx = state.db.pg_pool.begin().await?;

    let updated = sqlx::query(
        "UPDATE users SET seller_tier = 'personal' WHERE id = $1 RETURNING id",
    )
    .bind(user_id)
    .fetch_optional(&mut *tx)
    .await?;
    if updated.is_none() {
        return Err(AppError::NotFound("Không tìm thấy người dùng".to_string()));
    }

    sqlx::query(
        "UPDATE pro_seller_applications \
         SET status = 'rejected', \
             admin_note = COALESCE($2, 'Thu hồi quyền Bán chuyên bởi Admin'), \
             reviewed_at = NOW() \
         WHERE user_id = $1 AND status = 'approved'",
    )
    .bind(user_id)
    .bind(&admin_note)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;

    let admin_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(user_id),
        None,
        "ADMIN_REVOKE_PRO_SELLER",
        serde_json::json!({ "user_id": user_id, "admin_note": admin_note }),
        &admin_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "revoked": true,
            "user_id": user_id,
            "seller_tier": "personal"
        }))),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn orphan_cleanup_grace_age_and_mark_referenced_url() {
        let now = SystemTime::now();
        let grace = Duration::from_secs(ORPHAN_MEDIA_GRACE_AGE_SECS);
        let fresh = now - Duration::from_secs(60);
        let old = now - Duration::from_secs(ORPHAN_MEDIA_GRACE_AGE_SECS + 60);
        let future = now + Duration::from_secs(60);

        assert!(!is_eligible_orphan_file_age(now, fresh, grace));
        assert!(!is_eligible_orphan_file_age(now, future, grace));
        assert!(is_eligible_orphan_file_age(now, old, grace));

        let upload_dir = StdPath::new("/tmp/uploads");
        let kept_post = upload_dir.join("posts").join("avatar_1.webp");
        let kept_video = upload_dir.join("videos").join("clip_1.mp4");
        let orphan_post = upload_dir.join("posts").join("orphan.webp");

        let mut candidates = HashMap::from([
            (kept_post.clone(), 128_u64),
            (kept_video.clone(), 2048_u64),
            (orphan_post.clone(), 512_u64),
        ]);

        mark_referenced_url(upload_dir, "/uploads/posts/avatar_1.webp", &mut candidates);
        mark_referenced_url(
            upload_dir,
            "https://api.duanlqd.tech/api/v1/media/video/clip_1.mp4?exp=123",
            &mut candidates,
        );

        assert!(!candidates.contains_key(&kept_post));
        assert!(!candidates.contains_key(&kept_video));
        assert!(candidates.contains_key(&orphan_post));
    }
}
