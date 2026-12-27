use axum::{
    extract::{Extension, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use chrono::{DateTime, Duration, Utc};
use shared_types::{
    ApiResponse, KeyBackupAttemptRequest, KeyBackupAttemptResponse, KeyBackupPayloadDto,
};
use sqlx::Row;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const MAX_FAILED_PIN_ATTEMPTS: i32 = 5;
const PIN_LOCK_DURATION_MINUTES: i64 = 15;
const MAX_GET_BACKUP_PER_WINDOW: i64 = 12;
const GET_BACKUP_WINDOW_SECS: i64 = 900;
const MAX_CIPHERTEXT_B64_LEN: usize = 16_384;

fn format_lock_remaining(locked_until: DateTime<Utc>, now: DateTime<Utc>) -> String {
    let secs = (locked_until - now).num_seconds().max(1);
    let mins = (secs + 59) / 60;
    format!("Nhập sai mã PIN quá {MAX_FAILED_PIN_ATTEMPTS} lần. Vui lòng thử lại sau {mins} phút.")
}

async fn enforce_redis_get_rate_limit(state: &AppState, user_id: uuid::Uuid) -> AppResult<()> {
    let key = format!("key_backup_get_rl:{user_id}");
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return Ok(());
    };

    let count: i64 = redis::cmd("INCR")
        .arg(&key)
        .query_async(&mut conn)
        .await
        .unwrap_or(1);

    if count == 1 {
        let _: Result<(), _> = redis::cmd("EXPIRE")
            .arg(&key)
            .arg(GET_BACKUP_WINDOW_SECS)
            .query_async(&mut conn)
            .await;
    }

    if count > MAX_GET_BACKUP_PER_WINDOW {
        return Err(AppError::TooManyRequests(
            "Bạn đã yêu cầu tải bản sao lưu khóa quá nhiều lần. Vui lòng thử lại sau 15 phút."
                .to_string(),
        ));
    }

    Ok(())
}

/// POST /api/v1/keys/backup
/// Stores or updates the user's Zero-Knowledge encrypted E2EE private key backup.
/// Server NEVER receives or stores plaintext PIN or plaintext private key.
pub async fn upsert_key_backup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<KeyBackupPayloadDto>,
) -> AppResult<Response> {
    if let Some(blocked) =
        crate::handlers::users::check_sensitive_action_cooldown(&state, auth.user_id).await?
    {
        return Ok(blocked);
    }

    let ciphertext = payload.ciphertext.trim().to_string();
    let nonce = payload.nonce.trim().to_string();
    let salt = payload.salt.trim().to_string();

    if ciphertext.is_empty() || ciphertext.len() > MAX_CIPHERTEXT_B64_LEN {
        return Err(AppError::BadRequest(
            "ciphertext sao lưu khóa không hợp lệ".to_string(),
        ));
    }
    if nonce.is_empty() || nonce.len() > 64 {
        return Err(AppError::BadRequest(
            "nonce sao lưu khóa không hợp lệ".to_string(),
        ));
    }
    if salt.is_empty() || salt.len() > 64 {
        return Err(AppError::BadRequest(
            "salt sao lưu khóa không hợp lệ".to_string(),
        ));
    }
    let version_i32 = i32::try_from(payload.version.max(1)).unwrap_or(1);

    sqlx::query(
        "INSERT INTO user_key_backups (user_id, ciphertext, nonce, salt, version, failed_attempts, locked_until, created_at, updated_at) \
         VALUES ($1, $2, $3, $4, $5, 0, NULL, NOW(), NOW()) \
         ON CONFLICT (user_id) DO UPDATE SET \
             ciphertext = EXCLUDED.ciphertext, \
             nonce = EXCLUDED.nonce, \
             salt = EXCLUDED.salt, \
             version = EXCLUDED.version, \
             failed_attempts = 0, \
             locked_until = NULL, \
             updated_at = NOW()",
    )
    .bind(auth.user_id)
    .bind(&ciphertext)
    .bind(&nonce)
    .bind(&salt)
    .bind(version_i32)
    .execute(&state.db.pg_pool)
    .await?;

    crate::handlers::system_notifications::record_and_push_system_notification(
        &state,
        auth.user_id,
        "SECURITY_CHANGE",
        "Đã cập nhật mã PIN sao lưu E2EE",
        "Khóa riêng tư E2EE đã được mã hóa bằng mã PIN 6 số mới và đồng bộ lên đám mây.",
        serde_json::json!({
            "timestamp": Utc::now().to_rfc3339(),
        }),
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(KeyBackupPayloadDto {
            ciphertext,
            nonce,
            salt,
            version: u32::try_from(version_i32).unwrap_or(1),
        })),
    )
        .into_response())
}

/// GET /api/v1/keys/backup
/// Returns the user's encrypted E2EE private key backup, or 404 if none exists,
/// or 429 if temporarily locked due to brute-force protection.
pub async fn get_key_backup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<KeyBackupPayloadDto>>)> {
    enforce_redis_get_rate_limit(&state, auth.user_id).await?;

    let row = sqlx::query(
        "SELECT ciphertext, nonce, salt, version, failed_attempts, locked_until \
         FROM user_key_backups WHERE user_id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Chưa có bản sao lưu khóa E2EE nào trên máy chủ".to_string(),
        ));
    };

    let now = Utc::now();
    let locked_until: Option<DateTime<Utc>> = row.try_get("locked_until").ok().flatten();
    if let Some(until) = locked_until
        && until > now
    {
        return Err(AppError::TooManyRequests(format_lock_remaining(until, now)));
    }

    let ciphertext: String = row.try_get("ciphertext")?;
    let nonce: String = row.try_get("nonce")?;
    let salt: String = row.try_get("salt")?;
    let version: i32 = row.try_get("version").unwrap_or(1);

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(KeyBackupPayloadDto {
            ciphertext,
            nonce,
            salt,
            version: u32::try_from(version.max(1)).unwrap_or(1),
        })),
    ))
}

/// POST /api/v1/keys/backup/attempt
/// Records a local PIN decryption attempt result (success/fail) for brute-force protection.
/// Locks key backup access for 15 minutes (HTTP 429) after 5 consecutive failed attempts.
pub async fn record_key_backup_attempt(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<KeyBackupAttemptRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<KeyBackupAttemptResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:key_backup_attempt:user:{}", auth.user_id),
        10,
        900,
        "Bạn đã thử xác minh mã PIN sao lưu quá nhiều lần. Vui lòng thử lại sau 15 phút.",
    )
    .await?;

    let now = Utc::now();

    let existing = sqlx::query(
        "SELECT failed_attempts, locked_until FROM user_key_backups WHERE user_id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = existing else {
        return Err(AppError::NotFound(
            "Chưa có bản sao lưu khóa E2EE nào trên máy chủ".to_string(),
        ));
    };

    let current_locked_until: Option<DateTime<Utc>> = row.try_get("locked_until").ok().flatten();
    if let Some(until) = current_locked_until
        && until > now
    {
        return Err(AppError::TooManyRequests(format_lock_remaining(until, now)));
    }

    let current_attempts: i32 = if current_locked_until.is_some() {
        0
    } else {
        row.try_get("failed_attempts").unwrap_or(0)
    };

    if payload.success {
        // Security: Never trust a client-supplied `success: true` flag to clear `failed_attempts`
        // or `locked_until` on the server (prevents trivial brute-force lockout reset).
        // Only an authenticated `upsert_key_backup` or natural lock expiration resets the counter.
        crate::handlers::system_notifications::record_and_push_system_notification(
            &state,
            auth.user_id,
            "SECURITY_CHANGE",
            "Đã khôi phục khóa E2EE bằng mã PIN",
            "Khóa mã hóa tin nhắn E2EE vừa được giải mã và khôi phục thành công.",
            serde_json::json!({
                "timestamp": now.to_rfc3339(),
            }),
        )
        .await;

        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(KeyBackupAttemptResponse {
                failed_attempts: current_attempts,
                max_attempts: MAX_FAILED_PIN_ATTEMPTS,
                locked_until: None,
            })),
        ));
    }

    // If a previous lock expired, reset counter from 0 before incrementing.
    let next_attempts = current_attempts.saturating_add(1);

    if next_attempts >= MAX_FAILED_PIN_ATTEMPTS {
        let lock_until = now + Duration::minutes(PIN_LOCK_DURATION_MINUTES);
        sqlx::query(
            "UPDATE user_key_backups \
             SET failed_attempts = $1, locked_until = $2, updated_at = NOW() \
             WHERE user_id = $3",
        )
        .bind(next_attempts)
        .bind(lock_until)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

        crate::handlers::system_notifications::record_and_push_system_notification(
            &state,
            auth.user_id,
            "SUSPICIOUS_ACTIVITY",
            "Nhập sai mã PIN sao lưu E2EE quá 5 lần",
            "Tính năng khôi phục khóa E2EE bằng mã PIN đã tạm khóa 15 phút để bảo vệ tài khoản.",
            serde_json::json!({
                "timestamp": now.to_rfc3339(),
            }),
        )
        .await;

        return Err(AppError::TooManyRequests(format_lock_remaining(
            lock_until,
            now,
        )));
    }

    sqlx::query(
        "UPDATE user_key_backups \
         SET failed_attempts = $1, locked_until = NULL, updated_at = NOW() \
         WHERE user_id = $2",
    )
    .bind(next_attempts)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(KeyBackupAttemptResponse {
            failed_attempts: next_attempts,
            max_attempts: MAX_FAILED_PIN_ATTEMPTS,
            locked_until: None,
        })),
    ))
}
