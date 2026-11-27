use std::path::PathBuf;

use axum::{
    extract::{Extension, Query, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use chrono::{DateTime, Duration, Utc};
use serde::Deserialize;
use shared_types::{
    AckDeliveredRequest, AckDeliveredResponse, ApiResponse, ChatBackupExportItem,
    ChatBackupExportResponse, CloudBackupSyncRequest, CloudBackupSyncResponse,
    CloudStatusResponse, ReactivateAccountResponse, UpdateCloudSettingsRequest,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

pub const CLOUD_QUOTA_BYTES: i64 = 1_073_741_824; // 1GB hard cap
const DEFAULT_EXPORT_LIMIT: i64 = 100;
const MAX_EXPORT_LIMIT: i64 = 500;
const MAX_ACK_IDS: usize = 500;

#[derive(Debug, Deserialize)]
pub struct ExportBackupQuery {
    pub before: Option<DateTime<Utc>>,
    pub limit: Option<i64>,
}

fn resolve_chat_disk_path(upload_dir: &std::path::Path, text: &str) -> Option<PathBuf> {
    let trimmed = text.trim();
    let fname = trimmed
        .strip_prefix("/uploads/chat/")
        .or_else(|| trimmed.strip_prefix("/media/chat/"))?;
    if !fname.is_empty()
        && !fname.contains('/')
        && !fname.contains('\\')
        && !fname.contains("..")
    {
        return Some(upload_dir.join("chat").join(fname));
    }
    None
}

/// GET /api/v1/cloud/status
pub async fn get_cloud_status(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<CloudStatusResponse>>)> {
    let row = sqlx::query(
        "SELECT cloud_backup_enabled, cloud_storage_used_bytes, chat_key_salt, chat_key_verifier, active_device_id \
         FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let enabled: bool = row.try_get("cloud_backup_enabled").unwrap_or(true);
    let used_bytes: i64 = row.try_get("cloud_storage_used_bytes").unwrap_or(0);
    let chat_key_salt: Option<String> = row.try_get("chat_key_salt").ok().flatten();
    let chat_key_verifier: Option<String> = row.try_get("chat_key_verifier").ok().flatten();
    let active_device_id: Option<String> = row.try_get("active_device_id").ok().flatten();

    let has_chat_key = chat_key_salt
        .as_deref()
        .is_some_and(|s| !s.trim().is_empty())
        && chat_key_verifier
            .as_deref()
            .is_some_and(|s| !s.trim().is_empty());

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(CloudStatusResponse {
            enabled,
            used_bytes,
            quota_bytes: CLOUD_QUOTA_BYTES,
            has_chat_key,
            active_device_id,
        })),
    ))
}

/// POST /api/v1/cloud/settings
pub async fn update_cloud_settings(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateCloudSettingsRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CloudStatusResponse>>)> {
    let row = sqlx::query(
        "UPDATE users \
         SET cloud_backup_enabled = COALESCE($1, cloud_backup_enabled), \
             chat_key_salt = COALESCE($2, chat_key_salt), \
             chat_key_verifier = COALESCE($3, chat_key_verifier), \
             active_device_id = COALESCE($4, active_device_id), \
             last_seen_at = NOW() \
         WHERE id = $5 \
         RETURNING cloud_backup_enabled, cloud_storage_used_bytes, chat_key_salt, chat_key_verifier, active_device_id",
    )
    .bind(payload.cloud_backup_enabled)
    .bind(payload.chat_key_salt.as_deref().map(str::trim))
    .bind(payload.chat_key_verifier.as_deref().map(str::trim))
    .bind(payload.active_device_id.as_deref().map(str::trim))
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let enabled: bool = row.try_get("cloud_backup_enabled").unwrap_or(true);
    let used_bytes: i64 = row.try_get("cloud_storage_used_bytes").unwrap_or(0);
    let chat_key_salt: Option<String> = row.try_get("chat_key_salt").ok().flatten();
    let chat_key_verifier: Option<String> = row.try_get("chat_key_verifier").ok().flatten();
    let active_device_id: Option<String> = row.try_get("active_device_id").ok().flatten();

    let has_chat_key = chat_key_salt
        .as_deref()
        .is_some_and(|s| !s.trim().is_empty())
        && chat_key_verifier
            .as_deref()
            .is_some_and(|s| !s.trim().is_empty());

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(CloudStatusResponse {
            enabled,
            used_bytes,
            quota_bytes: CLOUD_QUOTA_BYTES,
            has_chat_key,
            active_device_id,
        })),
    ))
}

/// POST /api/v1/cloud/backup/sync
pub async fn sync_cloud_backup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CloudBackupSyncRequest>,
) -> AppResult<Response> {
    if payload.items.is_empty() {
        return Err(AppError::BadRequest("items cannot be empty".to_string()));
    }

    let mut tx = state.db.pg_pool.begin().await?;

    let user_row = sqlx::query(
        "SELECT cloud_backup_enabled, cloud_storage_used_bytes \
         FROM users WHERE id = $1 FOR UPDATE",
    )
    .bind(auth.user_id)
    .fetch_optional(&mut *tx)
    .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let enabled: bool = user_row.try_get("cloud_backup_enabled").unwrap_or(true);
    if !enabled {
        return Ok((
            StatusCode::FORBIDDEN,
            Json(ApiResponse::<()>::err(
                "CLOUD_BACKUP_DISABLED",
                "Cloud Backup đang tắt cho tài khoản này.",
            )),
        )
            .into_response());
    }

    let current_used: i64 = user_row.try_get("cloud_storage_used_bytes").unwrap_or(0);
    let batch_size: i64 = payload
        .items
        .iter()
        .map(|item| item.encrypted_payload.len() as i64)
        .sum();

    if current_used.saturating_add(batch_size) > CLOUD_QUOTA_BYTES {
        return Ok((
            StatusCode::INSUFFICIENT_STORAGE,
            Json(ApiResponse::<()>::err(
                "CLOUD_QUOTA_EXCEEDED",
                "Dung lượng Cloud Backup đã vượt quá giới hạn 1GB.",
            )),
        )
            .into_response());
    }

    let mut added_bytes: i64 = 0;
    let synced_count = payload.items.len();

    for item in payload.items {
        let msg_id = item.message_id.unwrap_or_else(Uuid::now_v7);
        let peer_id = item.peer_id.unwrap_or(auth.user_id);
        let msg_type = item.msg_type.as_deref().unwrap_or("TEXT");
        let nonce = item.nonce.as_deref().unwrap_or("");
        let created_at = item.created_at.unwrap_or_else(Utc::now);
        let payload_size = item.encrypted_payload.len() as i64;

        let prev_size: Option<i64> = sqlx::query_scalar(
            "SELECT payload_size_bytes FROM messages WHERE id = $1 AND (sender_id = $2 OR receiver_id = $2)",
        )
        .bind(msg_id)
        .bind(auth.user_id)
        .fetch_optional(&mut *tx)
        .await?;

        let upsert_res = sqlx::query(
            "INSERT INTO messages \
                 (id, sender_id, receiver_id, msg_type, ciphertext, nonce, is_read, \
                  is_encrypted_backup, encrypted_payload, payload_size_bytes, delivered_to_local, created_at) \
             VALUES ($1, $2, $3, $4, $5, $6, TRUE, TRUE, $7, $8, TRUE, $9) \
             ON CONFLICT (id) DO UPDATE SET \
                 is_encrypted_backup = TRUE, \
                 encrypted_payload = EXCLUDED.encrypted_payload, \
                 payload_size_bytes = EXCLUDED.payload_size_bytes, \
                 delivered_to_local = TRUE \
             WHERE messages.sender_id = EXCLUDED.sender_id OR messages.receiver_id = EXCLUDED.sender_id",
        )
        .bind(msg_id)
        .bind(auth.user_id)
        .bind(peer_id)
        .bind(msg_type)
        .bind(&item.encrypted_payload)
        .bind(nonce)
        .bind(&item.encrypted_payload)
        .bind(payload_size)
        .bind(created_at)
        .execute(&mut *tx)
        .await?;

        if upsert_res.rows_affected() == 0 {
            return Err(AppError::Forbidden(
                "Không có quyền đồng bộ bản sao lưu cho tin nhắn không thuộc về bạn".to_string(),
            ));
        }

        let delta = payload_size - prev_size.unwrap_or(0);
        added_bytes = added_bytes.saturating_add(delta);
    }

    let new_used: i64 = sqlx::query_scalar(
        "UPDATE users \
         SET cloud_storage_used_bytes = GREATEST(0, cloud_storage_used_bytes + $1) \
         WHERE id = $2 \
         RETURNING cloud_storage_used_bytes",
    )
    .bind(added_bytes)
    .bind(auth.user_id)
    .fetch_one(&mut *tx)
    .await?;

    tx.commit().await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(CloudBackupSyncResponse {
            synced_count,
            used_bytes: new_used,
            quota_bytes: CLOUD_QUOTA_BYTES,
        })),
    )
        .into_response())
}

/// GET /api/v1/chat/backup/export
pub async fn export_chat_backup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<ExportBackupQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<ChatBackupExportResponse>>)> {
    let limit = query
        .limit
        .unwrap_or(DEFAULT_EXPORT_LIMIT)
        .clamp(1, MAX_EXPORT_LIMIT);
    let fetch_limit = limit + 1;

    let rows = sqlx::query(
        "SELECT id, sender_id, receiver_id, msg_type, encrypted_payload, ciphertext, nonce, payload_size_bytes, created_at \
         FROM messages \
         WHERE (sender_id = $1 OR receiver_id = $1) \
           AND is_encrypted_backup = TRUE \
           AND ($2::timestamptz IS NULL OR created_at < $2) \
         ORDER BY created_at DESC, id DESC \
         LIMIT $3",
    )
    .bind(auth.user_id)
    .bind(query.before)
    .bind(fetch_limit)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let limit_usize = usize::try_from(limit).unwrap_or(100);
    let has_more = rows.len() > limit_usize;
    let take_count = rows.len().min(limit_usize);

    let mut items = Vec::with_capacity(take_count);
    for row in rows.iter().take(take_count) {
        items.push(ChatBackupExportItem {
            id: row.try_get("id")?,
            sender_id: row.try_get("sender_id")?,
            receiver_id: row.try_get("receiver_id")?,
            msg_type: row.try_get("msg_type")?,
            encrypted_payload: row.try_get("encrypted_payload").ok().flatten(),
            ciphertext: row.try_get("ciphertext")?,
            nonce: row.try_get("nonce")?,
            payload_size_bytes: row.try_get("payload_size_bytes").unwrap_or(0),
            created_at: row.try_get("created_at")?,
        });
    }

    let next_before = if has_more {
        items.last().map(|item| item.created_at)
    } else {
        None
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ChatBackupExportResponse {
            items,
            next_before,
            has_more,
        })),
    ))
}

/// POST /api/v1/chat/ack-delivered
pub async fn ack_delivered(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<AckDeliveredRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<AckDeliveredResponse>>)> {
    if payload.message_ids.is_empty() {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(AckDeliveredResponse {
                acknowledged_count: 0,
                deleted_from_server_count: 0,
            })),
        ));
    }

    let message_ids: Vec<Uuid> = payload.message_ids.into_iter().take(MAX_ACK_IDS).collect();

    // Ghi nhận phía gọi (sender hoặc receiver) đã tải tin nhắn về máy cục bộ.
    let ack_res = sqlx::query(
        "UPDATE messages \
         SET sender_delivered_local = sender_delivered_local OR (sender_id = $2), \
             receiver_delivered_local = receiver_delivered_local OR (receiver_id = $2), \
             delivered_to_local = ( \
                 (sender_delivered_local OR (sender_id = $2)) \
                 AND (receiver_delivered_local OR (receiver_id = $2)) \
             ) \
         WHERE id = ANY($1) AND (receiver_id = $2 OR sender_id = $2)",
    )
    .bind(&message_ids)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;
    let acknowledged_count = ack_res.rows_affected();

    // Chỉ dọn dẹp row khỏi server khi CẢ HAI BÊN đã xác nhận nhận về máy cục bộ
    // VÀ cả hai đều tắt cloud_backup_enabled (không còn nhu cầu lưu/backup).
    let deleted_rows = sqlx::query(
        "DELETE FROM messages m \
         USING users u_s, users u_r \
         WHERE m.id = ANY($1) \
           AND (m.receiver_id = $2 OR m.sender_id = $2) \
           AND m.sender_id = u_s.id \
           AND m.receiver_id = u_r.id \
           AND m.is_encrypted_backup = FALSE \
           AND m.sender_delivered_local = TRUE \
           AND m.receiver_delivered_local = TRUE \
           AND COALESCE(u_s.cloud_backup_enabled, TRUE) = FALSE \
           AND COALESCE(u_r.cloud_backup_enabled, TRUE) = FALSE \
         RETURNING m.ciphertext, m.encrypted_payload",
    )
    .bind(&message_ids)
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let deleted_count = deleted_rows.len() as u64;
    for row in deleted_rows {
        let ciphertext: String = row.try_get("ciphertext").unwrap_or_default();
        let encrypted_payload: Option<String> = row.try_get("encrypted_payload").ok().flatten();
        for candidate in [Some(ciphertext.as_str()), encrypted_payload.as_deref()]
            .into_iter()
            .flatten()
        {
            if let Some(disk_path) = resolve_chat_disk_path(&state.config.upload_dir, candidate) {
                let _ = tokio::fs::remove_file(disk_path).await;
            }
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AckDeliveredResponse {
            acknowledged_count,
            deleted_from_server_count: deleted_count,
        })),
    ))
}

/// POST /api/v1/users/me/reactivate
pub async fn reactivate_account(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactivateAccountResponse>>)> {
    let row = sqlx::query("SELECT account_status, locked_at FROM users WHERE id = $1")
        .bind(auth.user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let account_status: String = row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let locked_at: Option<DateTime<Utc>> = row.try_get("locked_at").ok().flatten();

    if account_status == "locked_inactive" {
        let now = Utc::now();
        let grace_valid = locked_at
            .map(|ts| ts + Duration::days(7) > now)
            .unwrap_or(false);
        if !grace_valid {
            return Err(AppError::Forbidden(
                "Thời gian ân hạn 7 ngày đã kết thúc, tài khoản không thể kích hoạt lại."
                    .to_string(),
            ));
        }

        sqlx::query(
            "UPDATE users \
             SET account_status = 'active', \
                 locked_at = NULL, \
                 inactivity_warned_at = NULL, \
                 last_active_at = NOW(), \
                 last_seen_at = NOW() \
             WHERE id = $1",
        )
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ReactivateAccountResponse {
            reactivated: true,
            account_status: "active".to_string(),
        })),
    ))
}
