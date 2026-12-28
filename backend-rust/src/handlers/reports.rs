use std::net::SocketAddr;

use axum::{
    body::Bytes,
    extract::{ConnectInfo, Path, Query, State},
    http::{header, HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    Extension, Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use shared_types::{
    ApiResponse, CreateReportRequest, CreateReportResponse, DeviceCheckRequest,
    DeviceCheckResponse, UploadedReportEvidenceResponse,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const MAX_REPORT_EVIDENCE_BYTES: usize = 50 * 1024 * 1024; // 50 MiB
const MAX_EVIDENCE_ITEMS: usize = 5;
const AUTO_FLAG_DISTINCT_REPORTER_THRESHOLD: i64 = 8;
const AUTO_FLAG_CRITICAL_TRUSTED_THRESHOLD: i64 = 3;

#[derive(Debug, Deserialize)]
pub struct UploadEvidenceQuery {
    pub file_name: Option<String>,
    pub mime_type: Option<String>,
}

fn extension_from_evidence(bytes: &[u8], mime_hint: Option<&str>, name_hint: Option<&str>) -> &'static str {
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return "webp";
    }
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        return "jpg";
    }
    if bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
        return "png";
    }
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        return "mp4";
    }
    if bytes.len() >= 4 && &bytes[0..4] == b"\x1A\x45\xDF\xA3" {
        return "webm";
    }
    let lower_mime = mime_hint.unwrap_or("").trim().to_ascii_lowercase();
    if lower_mime.contains("webp") {
        return "webp";
    }
    if lower_mime.contains("png") {
        return "png";
    }
    if lower_mime.contains("jpeg") || lower_mime.contains("jpg") {
        return "jpg";
    }
    if lower_mime.contains("quicktime") {
        return "mov";
    }
    if lower_mime.contains("webm") {
        return "webm";
    }
    if lower_mime.contains("mp4") || lower_mime.starts_with("video/") {
        return "mp4";
    }
    if lower_mime.contains("pdf") {
        return "pdf";
    }
    if let Some(name) = name_hint {
        let lower_name = name.trim().to_ascii_lowercase();
        for ext in ["webp", "png", "jpg", "jpeg", "mp4", "mov", "webm", "pdf"] {
            if lower_name.ends_with(&format!(".{ext}")) {
                return if ext == "jpeg" { "jpg" } else { ext };
            }
        }
    }
    "bin"
}

/// POST /api/v1/reports/upload-evidence
/// Lưu bằng chứng vào `uploads/reports/` (không phục vụ công khai, chỉ admin có quyền xem).
pub async fn upload_evidence(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<UploadEvidenceQuery>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedReportEvidenceResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:report_evidence:{}", auth.user_id),
        15,
        3600,
        "Bạn đã tải lên quá nhiều tệp bằng chứng trong thời gian ngắn. Vui lòng thử lại sau.",
    )
    .await?;

    if body.is_empty() {
        return Err(AppError::BadRequest("Tệp bằng chứng bị trống.".to_string()));
    }
    if body.len() > MAX_REPORT_EVIDENCE_BYTES {
        return Err(AppError::BadRequest(
            "Tệp bằng chứng vượt quá giới hạn 50 MB.".to_string(),
        ));
    }

    let ext = extension_from_evidence(
        &body,
        query.mime_type.as_deref(),
        query.file_name.as_deref(),
    );

    let reports_dir = state.config.upload_dir.join("reports");
    tokio::fs::create_dir_all(&reports_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể tạo thư mục báo cáo: {err}")))?;

    let filename = format!("{}-{}.{}", auth.user_id, Uuid::now_v7(), ext);
    let file_path = reports_dir.join(&filename);
    tokio::fs::write(&file_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể lưu tệp bằng chứng: {err}")))?;

    let url = format!("/api/admin/reports/evidence/{filename}");
    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedReportEvidenceResponse { url })),
    ))
}

/// GET /api/admin/reports/evidence/{filename} (Admin-only route)
pub async fn serve_admin_evidence(
    State(state): State<AppState>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<Response> {
    if filename.is_empty()
        || filename.starts_with('.')
        || filename.contains("..")
        || filename.contains('/')
        || filename.contains('\\')
    {
        return Err(AppError::BadRequest("Tên tệp không hợp lệ.".to_string()));
    }

    let file_path = state.config.upload_dir.join("reports").join(&filename);
    let lower = filename.to_ascii_lowercase();
    let content_type = if lower.ends_with(".webp") {
        "image/webp"
    } else if lower.ends_with(".png") {
        "image/png"
    } else if lower.ends_with(".jpg") || lower.ends_with(".jpeg") {
        "image/jpeg"
    } else if lower.ends_with(".mp4") {
        "video/mp4"
    } else if lower.ends_with(".mov") {
        "video/quicktime"
    } else if lower.ends_with(".webm") {
        "video/webm"
    } else if lower.ends_with(".pdf") {
        "application/pdf"
    } else {
        "application/octet-stream"
    };

    let range_header = headers.get(header::RANGE).and_then(|v| v.to_str().ok());
    crate::handlers::media::stream_file_with_range(
        &file_path,
        content_type,
        range_header,
        "private, no-store",
        "Không tìm thấy tệp bằng chứng.",
    )
    .await
}

/// POST /api/v1/reports
pub async fn create_report(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateReportRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CreateReportResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:report:{}", auth.user_id),
        10,
        3600,
        "Bạn đã gửi quá nhiều báo cáo trong thời gian ngắn. Vui lòng thử lại sau.",
    )
    .await?;

    if auth.user_id == payload.reported_user_id {
        return Err(AppError::BadRequest(
            "Bạn không thể tự báo cáo chính tài khoản của mình.".to_string(),
        ));
    }

    let target_type = payload.target_type.trim();
    if !matches!(
        target_type,
        "private_chat" | "public_post" | "public_video" | "user_profile"
    ) {
        return Err(AppError::BadRequest(
            "Loại đối tượng báo cáo không hợp lệ.".to_string(),
        ));
    }

    let severity_level = payload.severity_level.trim();
    if !matches!(
        severity_level,
        "fraud_or_spam" | "low_text" | "critical_media"
    ) {
        return Err(AppError::BadRequest(
            "Mức độ vi phạm không hợp lệ.".to_string(),
        ));
    }

    let reason = payload.reason.trim();
    if reason.is_empty() {
        return Err(AppError::BadRequest(
            "Vui lòng chọn hoặc nhập lý do báo cáo.".to_string(),
        ));
    }
    let clean_reason: String = reason.chars().take(2000).collect();

    if payload.evidence_urls.len() > MAX_EVIDENCE_ITEMS {
        return Err(AppError::BadRequest(
            "Chỉ được đính kèm tối đa 5 tệp bằng chứng.".to_string(),
        ));
    }
    let clean_evidence: Vec<String> = payload
        .evidence_urls
        .into_iter()
        .map(|u| u.trim().to_string())
        .filter(|u| !u.is_empty() && u.starts_with("/api/admin/reports/evidence/"))
        .collect();

    let target_exists: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM users WHERE id = $1)")
            .bind(payload.reported_user_id)
            .fetch_one(&state.db.pg_pool)
            .await?;
    if !target_exists {
        return Err(AppError::NotFound(
            "Người dùng bị báo cáo không tồn tại.".to_string(),
        ));
    }

    let duplicate_pending: bool = sqlx::query_scalar(
        "SELECT EXISTS( \
             SELECT 1 FROM user_reports \
             WHERE reporter_id = $1 AND reported_user_id = $2 AND status = 'pending' \
         )",
    )
    .bind(auth.user_id)
    .bind(payload.reported_user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;
    if duplicate_pending {
        return Err(AppError::Conflict(
            "Bạn đã gửi báo cáo đối với người dùng này và đơn đang chờ xử lý.".to_string(),
        ));
    }

    let report_id = Uuid::now_v7();
    let evidence_json = serde_json::json!(clean_evidence);

    sqlx::query(
        "INSERT INTO user_reports (id, reporter_id, reported_user_id, target_type, severity_level, reason, evidence_urls, status) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, 'pending')",
    )
    .bind(report_id)
    .bind(auth.user_id)
    .bind(payload.reported_user_id)
    .bind(target_type)
    .bind(severity_level)
    .bind(&clean_reason)
    .bind(&evidence_json)
    .execute(&state.db.pg_pool)
    .await?;

    // Chỉ gắn cờ tự động khi có đủ số người báo cáo đáng tin cậy (đã xác thực CCCD hoặc hoạt động >= 7 ngày);
    // các báo cáo đơn lẻ / tài khoản mới tạo sẽ giữ ở trạng thái chờ Admin duyệt thay vì khóa/cờ ngay.
    let mut should_flag = false;
    if severity_level == "critical_media" {
        let trusted_critical_reporters: i64 = sqlx::query_scalar(
            "SELECT COUNT(DISTINCT r.reporter_id) \
             FROM user_reports r \
             INNER JOIN users rep ON rep.id = r.reporter_id \
             WHERE r.reported_user_id = $1 \
               AND r.status = 'pending' \
               AND r.severity_level = 'critical_media' \
               AND (COALESCE(rep.is_verified_real_user, FALSE) = TRUE OR rep.created_at <= NOW() - INTERVAL '7 days')",
        )
        .bind(payload.reported_user_id)
        .fetch_one(&state.db.pg_pool)
        .await?;
        if trusted_critical_reporters >= AUTO_FLAG_CRITICAL_TRUSTED_THRESHOLD {
            should_flag = true;
        }
    } else {
        let distinct_trusted_reporters: i64 = sqlx::query_scalar(
            "SELECT COUNT(DISTINCT r.reporter_id) \
             FROM user_reports r \
             INNER JOIN users rep ON rep.id = r.reporter_id \
             WHERE r.reported_user_id = $1 \
               AND r.status = 'pending' \
               AND (COALESCE(rep.is_verified_real_user, FALSE) = TRUE OR rep.created_at <= NOW() - INTERVAL '7 days')",
        )
        .bind(payload.reported_user_id)
        .fetch_one(&state.db.pg_pool)
        .await?;
        if distinct_trusted_reporters >= AUTO_FLAG_DISTINCT_REPORTER_THRESHOLD {
            should_flag = true;
        }
    }

    if should_flag {
        sqlx::query("UPDATE users SET is_flagged = TRUE WHERE id = $1")
            .bind(payload.reported_user_id)
            .execute(&state.db.pg_pool)
            .await?;
    }

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(CreateReportResponse {
            report_id,
            status: "pending".to_string(),
            flagged: should_flag,
        })),
    ))
}

/// Đồng bộ danh sách `banned_devices` từ PostgreSQL vào Redis Set `banned_devices` khi khởi động server.
pub async fn sync_banned_devices_to_redis(state: &AppState) {
    let Ok(fingerprints) =
        sqlx::query_scalar::<_, String>("SELECT device_fingerprint FROM banned_devices")
            .fetch_all(&state.db.pg_pool)
            .await
    else {
        return;
    };
    if fingerprints.is_empty() {
        return;
    }
    let mut conn = state.db.redis_conn.clone();
    let _: Result<i64, _> = redis::cmd("SADD")
        .arg("banned_devices")
        .arg(&fingerprints)
        .query_async(&mut conn)
        .await;
}

/// POST /api/v1/device/check -> Kiểm tra thiết bị có nằm trong `banned_devices` không (gọi lúc app khởi động).
pub async fn check_device(
    State(state): State<AppState>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<DeviceCheckRequest>,
) -> AppResult<Response> {
    let client_ip =
        crate::handlers::telemetry::extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:check_device:ip:{client_ip}"),
            30,
            60,
            "Quá nhiều yêu cầu kiểm tra thiết bị. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let fp = payload
        .device_fingerprint
        .trim()
        .to_string()
        .if_empty_or(|| {
            headers
                .get("x-device-id")
                .and_then(|v| v.to_str().ok())
                .map(str::trim)
                .unwrap_or("")
                .to_string()
        });

    if !fp.is_empty() {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:check_device:fp:{fp}"),
            15,
            60,
            "Quá nhiều yêu cầu kiểm tra thiết bị này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    if fp.is_empty() {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(DeviceCheckResponse {
                banned: false,
                reason: None,
            })),
        )
            .into_response());
    }

    let mut is_banned = false;
    {
        let mut conn = state.db.redis_conn.clone();
        if let Ok(member) = redis::cmd("SISMEMBER")
            .arg("banned_devices")
            .arg(&fp)
            .query_async::<i64>(&mut conn)
            .await
            && member > 0
        {
            is_banned = true;
        }
    }

    let ban_reason: Option<String> = sqlx::query_scalar(
        "SELECT reason FROM banned_devices WHERE device_fingerprint = $1 LIMIT 1",
    )
    .bind(&fp)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if ban_reason.is_some() {
        is_banned = true;
    } else if !is_banned {
        is_banned = sqlx::query_scalar::<_, bool>(
            "SELECT EXISTS(SELECT 1 FROM user_devices WHERE device_id = $1 AND is_banned = TRUE)",
        )
        .bind(&fp)
        .fetch_one(&state.db.pg_pool)
        .await?;
    }

    if is_banned {
        let reason_text = ban_reason.unwrap_or_else(|| {
            "Thiết bị này đã bị khóa vĩnh viễn do vi phạm nghiêm trọng chính sách của Meyin."
                .to_string()
        });
        return Ok((
            StatusCode::FORBIDDEN,
            Json(serde_json::json!({
                "success": false,
                "data": serde_json::Value::Null,
                "error_code": "DEVICE_BANNED",
                "reason": reason_text,
                "message": reason_text,
            })),
        )
            .into_response());
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(DeviceCheckResponse {
            banned: false,
            reason: None,
        })),
    )
        .into_response())
}

trait StringFallbackExt {
    fn if_empty_or(self, fallback: impl FnOnce() -> String) -> String;
}

impl StringFallbackExt for String {
    fn if_empty_or(self, fallback: impl FnOnce() -> String) -> String {
        if self.is_empty() {
            fallback()
        } else {
            self
        }
    }
}

#[derive(Debug, Serialize)]
pub struct AdminReportRiskProfileDto {
    pub is_cccd_verified: bool,
    pub device_count_30d: i64,
    pub latest_device_fingerprint: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct AdminReportItemDto {
    pub id: Uuid,
    pub reporter_id: Uuid,
    pub reporter_username: String,
    pub reported_user_id: Uuid,
    pub reported_username: String,
    pub reported_is_flagged: bool,
    pub target_type: String,
    pub severity_level: String,
    pub reason: String,
    pub evidence_urls: serde_json::Value,
    pub status: String,
    pub created_at: DateTime<Utc>,
    pub risk_profile: AdminReportRiskProfileDto,
}

#[derive(Debug, Deserialize)]
pub struct EnforceReportRequest {
    pub action: String,
    pub reason: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct EnforceReportResponse {
    pub report_id: Uuid,
    pub action: String,
    pub status: String,
    pub cccd_ban_months: Option<i32>,
    pub banned_device_fingerprint: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct BannedDeviceDto {
    pub id: Uuid,
    pub device_fingerprint: String,
    pub associated_user_id: Option<Uuid>,
    pub reason: String,
    pub banned_at: DateTime<Utc>,
}

#[derive(Debug, Serialize)]
pub struct CccdBlacklistDto {
    pub cccd_identity_hash: String,
    pub reason: String,
    pub ban_duration_months: i32,
    pub banned_until: DateTime<Utc>,
    pub created_at: DateTime<Utc>,
}

/// GET /api/v1/admin/reports -> Danh sách báo cáo ưu tiên `critical_media` + `is_flagged = true` kèm Hồ sơ rủi ro.
pub async fn admin_list_reports(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<AdminReportItemDto>>>)> {
    let rows = sqlx::query(
        "SELECT r.id, r.reporter_id, COALESCE(rep.username, '') AS reporter_username, \
                r.reported_user_id, COALESCE(u.username, '') AS reported_username, \
                COALESCE(u.is_flagged, FALSE) AS reported_is_flagged, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_cccd_verified, \
                r.target_type, r.severity_level, r.reason, r.evidence_urls, r.status, r.created_at, \
                (SELECT COUNT(DISTINCT d.device_fingerprint) FROM user_login_devices d \
                 WHERE d.user_id = r.reported_user_id AND d.last_seen_at >= NOW() - INTERVAL '30 days') AS device_count_30d, \
                (SELECT d.device_fingerprint FROM user_login_devices d \
                 WHERE d.user_id = r.reported_user_id ORDER BY d.last_seen_at DESC LIMIT 1) AS latest_device_fingerprint \
         FROM user_reports r \
         LEFT JOIN users rep ON rep.id = r.reporter_id \
         LEFT JOIN users u ON u.id = r.reported_user_id \
         ORDER BY \
            CASE WHEN r.status = 'pending' THEN 0 ELSE 1 END ASC, \
            COALESCE(u.is_flagged, FALSE) DESC, \
            CASE WHEN r.severity_level = 'critical_media' THEN 0 ELSE 1 END ASC, \
            r.created_at DESC \
         LIMIT 200",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut items = Vec::with_capacity(rows.len());
    for row in rows {
        items.push(AdminReportItemDto {
            id: row.try_get("id")?,
            reporter_id: row.try_get("reporter_id")?,
            reporter_username: row.try_get("reporter_username")?,
            reported_user_id: row.try_get("reported_user_id")?,
            reported_username: row.try_get("reported_username")?,
            reported_is_flagged: row.try_get("reported_is_flagged")?,
            target_type: row.try_get("target_type")?,
            severity_level: row.try_get("severity_level")?,
            reason: row.try_get("reason")?,
            evidence_urls: row.try_get("evidence_urls")?,
            status: row.try_get("status")?,
            created_at: row.try_get("created_at")?,
            risk_profile: AdminReportRiskProfileDto {
                is_cccd_verified: row.try_get("is_cccd_verified")?,
                device_count_30d: row.try_get("device_count_30d").unwrap_or(0),
                latest_device_fingerprint: row.try_get("latest_device_fingerprint").ok().flatten(),
            },
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(items))))
}

async fn revoke_user_sessions_on_enforce(state: &AppState, user_id: Uuid) {
    let _ = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1")
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await;
    let mut conn = state.db.redis_conn.clone();
    {
        let pattern = format!("refresh:{user_id}:*");
        let mut cursor: u64 = 0;
        let mut keys_to_delete: Vec<String> = Vec::new();
        loop {
            let Ok((next_cursor, batch)) = redis::cmd("SCAN")
                .arg(cursor)
                .arg("MATCH")
                .arg(&pattern)
                .arg("COUNT")
                .arg(200)
                .query_async::<(u64, Vec<String>)>(&mut conn)
                .await
            else {
                break;
            };
            keys_to_delete.extend(batch);
            cursor = next_cursor;
            if cursor == 0 {
                break;
            }
        }
        if !keys_to_delete.is_empty() {
            let _: Result<i64, _> = redis::cmd("DEL")
                .arg(&keys_to_delete)
                .query_async(&mut conn)
                .await;
        }
        let _: Result<String, _> = redis::cmd("SET")
            .arg(format!("revoked_after:{user_id}"))
            .arg(Utc::now().timestamp())
            .arg("EX")
            .arg(30 * 24 * 60 * 60)
            .query_async(&mut conn)
            .await;
    }
}

/// POST /api/v1/admin/reports/{id}/enforce
pub async fn admin_enforce_report(
    State(state): State<AppState>,
    Path(report_id): Path<Uuid>,
    Json(payload): Json<EnforceReportRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<EnforceReportResponse>>)> {
    let action = payload.action.trim();
    if !matches!(
        action,
        "dismiss" | "ban_account_auto_cccd" | "ban_device_permanent"
    ) {
        return Err(AppError::BadRequest(
            "Hành động xử lý không hợp lệ (dismiss | ban_account_auto_cccd | ban_device_permanent)."
                .to_string(),
        ));
    }

    let report_row = sqlx::query(
        "SELECT r.reported_user_id, r.reason, u.cccd_hash, \
                (SELECT COUNT(DISTINCT d.device_fingerprint) FROM user_login_devices d \
                 WHERE d.user_id = r.reported_user_id AND d.last_seen_at >= NOW() - INTERVAL '30 days') AS device_count_30d, \
                (SELECT d.device_fingerprint FROM user_login_devices d \
                 WHERE d.user_id = r.reported_user_id ORDER BY d.last_seen_at DESC LIMIT 1) AS latest_fp \
         FROM user_reports r \
         JOIN users u ON u.id = r.reported_user_id \
         WHERE r.id = $1",
    )
    .bind(report_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy đơn báo cáo.".to_string()))?;

    let reported_user_id: Uuid = report_row.try_get("reported_user_id")?;
    let report_reason: String = report_row.try_get("reason")?;
    let cccd_hash: Option<String> = report_row
        .try_get("cccd_hash")
        .ok()
        .flatten()
        .map(|s: String| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let device_count_30d: i64 = report_row.try_get("device_count_30d").unwrap_or(0);
    let latest_fp: Option<String> = report_row
        .try_get("latest_fp")
        .ok()
        .flatten()
        .map(|s: String| s.trim().to_string())
        .filter(|s| !s.is_empty());

    let enforce_reason = payload
        .reason
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(&report_reason)
        .to_string();

    if action == "dismiss" {
        sqlx::query("UPDATE user_reports SET status = 'dismissed' WHERE id = $1")
            .bind(report_id)
            .execute(&state.db.pg_pool)
            .await?;
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(EnforceReportResponse {
                report_id,
                action: action.to_string(),
                status: "dismissed".to_string(),
                cccd_ban_months: None,
                banned_device_fingerprint: None,
            })),
        ));
    }

    // Khóa tài khoản vi phạm + đồng bộ account_status = 'locked_violation' + bỏ cờ is_flagged
    sqlx::query(
        "UPDATE users \
         SET is_banned = TRUE, is_flagged = FALSE, account_status = 'locked_violation', \
             locked_at = COALESCE(locked_at, NOW()), lock_reason = $2 \
         WHERE id = $1",
    )
    .bind(reported_user_id)
    .bind(&enforce_reason)
    .execute(&state.db.pg_pool)
    .await?;

    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("ban_check:user:{reported_user_id}"))
            .arg(format!("user_account_status:{reported_user_id}"))
            .query_async(&mut conn)
            .await;
    }

    revoke_user_sessions_on_enforce(&state, reported_user_id).await;

    if action == "ban_account_auto_cccd" {
        sqlx::query("UPDATE user_reports SET status = 'account_banned' WHERE id = $1")
            .bind(report_id)
            .execute(&state.db.pg_pool)
            .await?;

        let mut cccd_ban_months: Option<i32> = None;
        if let Some(hash) = cccd_hash {
            let months: i32 = if device_count_30d >= 2 { 3 } else { 6 };
            cccd_ban_months = Some(months);
            let banned_until = Utc::now() + chrono::Duration::days(i64::from(months) * 30);
            sqlx::query(
                "INSERT INTO cccd_blacklist (cccd_identity_hash, reason, ban_duration_months, banned_until) \
                 VALUES ($1, $2, $3, $4) \
                 ON CONFLICT (cccd_identity_hash) DO UPDATE \
                 SET reason = EXCLUDED.reason, \
                     ban_duration_months = EXCLUDED.ban_duration_months, \
                     banned_until = GREATEST(cccd_blacklist.banned_until, EXCLUDED.banned_until)",
            )
            .bind(&hash)
            .bind(&enforce_reason)
            .bind(months)
            .bind(banned_until)
            .execute(&state.db.pg_pool)
            .await?;
        }

        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(EnforceReportResponse {
                report_id,
                action: action.to_string(),
                status: "account_banned".to_string(),
                cccd_ban_months,
                banned_device_fingerprint: None,
            })),
        ));
    }

    // action == "ban_device_permanent"
    sqlx::query("UPDATE user_reports SET status = 'device_banned' WHERE id = $1")
        .bind(report_id)
        .execute(&state.db.pg_pool)
        .await?;

    let mut cccd_ban_months: Option<i32> = None;
    if let Some(hash) = cccd_hash {
        cccd_ban_months = Some(6);
        let banned_until = Utc::now() + chrono::Duration::days(6 * 30);
        sqlx::query(
            "INSERT INTO cccd_blacklist (cccd_identity_hash, reason, ban_duration_months, banned_until) \
             VALUES ($1, $2, 6, $3) \
             ON CONFLICT (cccd_identity_hash) DO UPDATE \
             SET reason = EXCLUDED.reason, \
                 ban_duration_months = 6, \
                 banned_until = GREATEST(cccd_blacklist.banned_until, EXCLUDED.banned_until)",
        )
        .bind(&hash)
        .bind(&enforce_reason)
        .bind(banned_until)
        .execute(&state.db.pg_pool)
        .await?;
    }

    let target_fp = match latest_fp {
        Some(fp) => Some(fp),
        None => sqlx::query_scalar::<_, String>(
            "SELECT device_id FROM user_devices WHERE user_id = $1 ORDER BY last_seen_at DESC LIMIT 1",
        )
        .bind(reported_user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?,
    };

    if let Some(ref fp) = target_fp {
        sqlx::query(
            "INSERT INTO banned_devices (id, device_fingerprint, associated_user_id, reason) \
             VALUES ($1, $2, $3, $4) \
             ON CONFLICT (device_fingerprint) DO UPDATE \
             SET associated_user_id = COALESCE(EXCLUDED.associated_user_id, banned_devices.associated_user_id), \
                 reason = EXCLUDED.reason, \
                 banned_at = NOW()",
        )
        .bind(Uuid::now_v7())
        .bind(fp)
        .bind(reported_user_id)
        .bind(&enforce_reason)
        .execute(&state.db.pg_pool)
        .await?;

        let _ = sqlx::query("UPDATE user_devices SET is_banned = TRUE WHERE device_id = $1")
            .bind(fp)
            .execute(&state.db.pg_pool)
            .await;

        {
            let mut conn = state.db.redis_conn.clone();
            let _: Result<i64, _> = redis::cmd("SADD")
                .arg("banned_devices")
                .arg(fp)
                .query_async(&mut conn)
                .await;
            let _: Result<i64, _> = redis::cmd("DEL")
                .arg(format!("ban_check:dev:{fp}"))
                .query_async(&mut conn)
                .await;
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("device_ban:{fp}"))
                .arg("DEVICE_BANNED")
                .query_async(&mut conn)
                .await;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(EnforceReportResponse {
            report_id,
            action: action.to_string(),
            status: "device_banned".to_string(),
            cccd_ban_months,
            banned_device_fingerprint: target_fp,
        })),
    ))
}

/// GET /api/v1/admin/banned-devices
pub async fn admin_list_banned_devices(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<BannedDeviceDto>>>)> {
    let rows = sqlx::query(
        "SELECT id, device_fingerprint, associated_user_id, reason, banned_at \
         FROM banned_devices ORDER BY banned_at DESC LIMIT 200",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut list = Vec::with_capacity(rows.len());
    for row in rows {
        list.push(BannedDeviceDto {
            id: row.try_get("id")?,
            device_fingerprint: row.try_get("device_fingerprint")?,
            associated_user_id: row.try_get("associated_user_id").ok().flatten(),
            reason: row.try_get("reason")?,
            banned_at: row.try_get("banned_at")?,
        });
    }
    Ok((StatusCode::OK, Json(ApiResponse::ok(list))))
}

/// DELETE /api/v1/admin/banned-devices/{fingerprint}
pub async fn admin_unban_device(
    State(state): State<AppState>,
    Path(fingerprint): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let fp = fingerprint.trim().to_string();
    sqlx::query("DELETE FROM banned_devices WHERE device_fingerprint = $1")
        .bind(&fp)
        .execute(&state.db.pg_pool)
        .await?;
    let _ = sqlx::query("UPDATE user_devices SET is_banned = FALSE WHERE device_id = $1")
        .bind(&fp)
        .execute(&state.db.pg_pool)
        .await;
    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("SREM")
            .arg("banned_devices")
            .arg(&fp)
            .query_async(&mut conn)
            .await;
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(format!("ban_check:dev:{fp}"))
            .query_async(&mut conn)
            .await;
    }
    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

/// GET /api/v1/admin/cccd-blacklist
pub async fn admin_list_cccd_blacklist(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<CccdBlacklistDto>>>)> {
    let rows = sqlx::query(
        "SELECT cccd_identity_hash, reason, ban_duration_months, banned_until, created_at \
         FROM cccd_blacklist ORDER BY banned_until DESC LIMIT 200",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut list = Vec::with_capacity(rows.len());
    for row in rows {
        list.push(CccdBlacklistDto {
            cccd_identity_hash: row.try_get("cccd_identity_hash")?,
            reason: row.try_get("reason")?,
            ban_duration_months: row.try_get("ban_duration_months")?,
            banned_until: row.try_get("banned_until")?,
            created_at: row.try_get("created_at")?,
        });
    }
    Ok((StatusCode::OK, Json(ApiResponse::ok(list))))
}

/// DELETE /api/v1/admin/cccd-blacklist/{hash}
pub async fn admin_remove_cccd_blacklist(
    State(state): State<AppState>,
    Path(hash): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    sqlx::query("DELETE FROM cccd_blacklist WHERE cccd_identity_hash = $1")
        .bind(hash.trim())
        .execute(&state.db.pg_pool)
        .await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

#[derive(Debug, Deserialize)]
pub struct CreateBugReportRequest {
    #[serde(default)]
    pub title: Option<String>,
    pub description: String,
    #[serde(default)]
    pub platform: Option<String>,
    #[serde(default)]
    pub app_version: Option<String>,
    #[serde(default)]
    pub os_version: Option<String>,
    #[serde(default)]
    pub device_model: Option<String>,
    #[serde(default)]
    pub screenshot_urls: Vec<String>,
}

#[derive(Debug, Serialize)]
pub struct CreateBugReportResponse {
    pub id: Uuid,
    pub status: String,
    pub created_at: DateTime<Utc>,
}

/// POST /api/v1/feedback/bug-report -> Lưu báo cáo sự cố / góp ý từ người dùng
pub async fn create_bug_report(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateBugReportRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CreateBugReportResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:bug_report:{}", auth.user_id),
        10,
        3600,
        "Bạn đã gửi quá nhiều báo cáo sự cố trong thời gian ngắn. Vui lòng thử lại sau.",
    )
    .await?;

    let clean_description: String = payload.description.trim().chars().take(5000).collect();
    if clean_description.is_empty() {
        return Err(AppError::BadRequest(
            "Vui lòng nhập mô tả sự cố trước khi gửi.".to_string(),
        ));
    }

    let clean_title: String = payload
        .title
        .as_deref()
        .unwrap_or("")
        .trim()
        .chars()
        .take(300)
        .collect();

    let clean_platform = payload
        .platform
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_ascii_lowercase())
        .filter(|s| matches!(s.as_str(), "ios" | "android" | "web" | "desktop"))
        .unwrap_or_else(|| "unknown".to_string());

    let clean_opt = |raw: Option<String>, max_len: usize| -> Option<String> {
        raw.map(|v| v.trim().chars().take(max_len).collect::<String>())
            .filter(|v| !v.is_empty())
    };
    let app_version = clean_opt(payload.app_version, 64);
    let os_version = clean_opt(payload.os_version, 64);
    let device_model = clean_opt(payload.device_model, 128);

    let clean_screenshots: Vec<String> = payload
        .screenshot_urls
        .into_iter()
        .map(|u| u.trim().chars().take(1024).collect::<String>())
        .filter(|u| !u.is_empty())
        .take(MAX_EVIDENCE_ITEMS)
        .collect();

    let report_id = Uuid::now_v7();
    let row = sqlx::query(
        "INSERT INTO bug_reports (id, user_id, device_id, platform, app_version, os_version, device_model, title, description, screenshot_urls, status, created_at) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, 'open', NOW()) \
         RETURNING id, status, created_at",
    )
    .bind(report_id)
    .bind(auth.user_id)
    .bind(auth.device_id.trim())
    .bind(&clean_platform)
    .bind(&app_version)
    .bind(&os_version)
    .bind(&device_model)
    .bind(&clean_title)
    .bind(&clean_description)
    .bind(&clean_screenshots)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let id: Uuid = row.try_get("id")?;
    let status: String = row.try_get("status")?;
    let created_at: DateTime<Utc> = row.try_get("created_at")?;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(CreateBugReportResponse {
            id,
            status,
            created_at,
        })),
    ))
}
