use std::net::SocketAddr;

use argon2::{
    Algorithm, Argon2, Params, Version,
    password_hash::{PasswordHash, PasswordHasher, PasswordVerifier, SaltString, rand_core::OsRng},
};
use axum::{
    Json,
    extract::{ConnectInfo, Extension, Path, State},
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Response},
};
use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use shared_types::{
    ApiResponse, AuthResponse, DeviceAccountDto, LoginRequest, LogoutRequest, LogoutResponse,
    RefreshTokenRequest, RegisterRequest, RemoveDeviceAccountRequest, RemoveDeviceAccountResponse,
    UserProfile, VerifyOwnerRequest, VerifyOwnerResponse,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::telemetry::{
        extract_client_ip, record_audit_log, resolve_device_model, upsert_device_activity,
        upsert_user_session,
    },
    jwt::{REFRESH_TOKEN_TTL_SECS, issue_auth_tokens, verify_refresh_token},
    middleware::{
        app_version::detect_client_platform, jwt_auth::AuthenticatedUser,
        zero_trust::VerifiedDevice,
    },
    state::AppState,
};

const X25519_PUBLIC_KEY_BYTES: usize = 32;
const PG_UNIQUE_VIOLATION_CODE: &str = "23505";
const MAX_ACCOUNTS_PER_DEVICE: i64 = 3;
const DEVICE_ACCOUNT_LIMIT_MESSAGE: &str =
    "Thiết bị này đã đạt giới hạn tối đa 3 tài khoản lưu trữ";
const HANDLE_SUFFIX_CHARS: &[u8] = b"abcdefghijklmnopqrstuvwxyz0123456789_";
const COMMON_WEAK_PASSWORDS: &[&str] = &[
    "12345678",
    "123456789",
    "1234567890",
    "87654321",
    "00000000",
    "11111111",
    "password",
    "password1",
    "password123",
    "qwerty123",
    "qwertyuiop",
    "abc12345",
    "abcd1234",
    "admin123",
    "iloveyou",
    "soullink",
    "soullink123",
    "letmein1",
    "welcome1",
];

pub(crate) fn normalize_and_validate_login_username(raw: &str) -> AppResult<String> {
    let normalized = raw.trim().to_lowercase();
    let len = normalized.chars().count();
    if !(3..=32).contains(&len) {
        return Err(AppError::BadRequest(
            "Tên đăng nhập phải từ 3 đến 32 ký tự.".to_string(),
        ));
    }
    if !normalized
        .chars()
        .all(|ch| ch.is_ascii_lowercase() || ch.is_ascii_digit())
    {
        return Err(AppError::BadRequest(
            "Tên đăng nhập chỉ được chứa chữ thường không dấu và chữ số (^[a-z0-9]{3,32}$), không chứa dấu cách hoặc ký tự đặc biệt.".to_string(),
        ));
    }
    Ok(normalized)
}

fn validate_display_name(display_name: &str) -> AppResult<()> {
    let trimmed_len = display_name.trim().chars().count();
    if !(1..=64).contains(&trimmed_len) {
        return Err(AppError::BadRequest(
            "Display name must be between 1 and 64 characters".to_string(),
        ));
    }
    Ok(())
}

fn is_allowed_password_ascii_char(ch: char) -> bool {
    const ALLOWED_SPECIALS: &str = "!@#$%^&*()_+-=[]{}|;':\",./<>?~";
    ch.is_ascii_lowercase()
        || ch.is_ascii_uppercase()
        || ch.is_ascii_digit()
        || ALLOWED_SPECIALS.contains(ch)
}

pub(crate) fn validate_password(password: &str) -> AppResult<()> {
    if password.is_empty() {
        return Err(AppError::BadRequest("Vui lòng nhập mật khẩu.".to_string()));
    }
    if password != password.trim()
        || password.chars().next().is_some_and(|c| c.is_whitespace())
        || password.chars().last().is_some_and(|c| c.is_whitespace())
    {
        return Err(AppError::BadRequest(
            "Mật khẩu không được chứa khoảng trắng ở đầu hoặc cuối.".to_string(),
        ));
    }

    let char_count = password.chars().count();
    if !(8..=64).contains(&char_count) {
        return Err(AppError::BadRequest(
            "Mật khẩu phải có độ dài từ 8 đến 64 ký tự (chuẩn NIST/OWASP).".to_string(),
        ));
    }

    if !password.chars().all(is_allowed_password_ascii_char) {
        return Err(AppError::BadRequest(
            "Mật khẩu chỉ chấp nhận chữ hoa, chữ thường, chữ số và ký tự đặc biệt ASCII (!@#$%^&*()_+-=[]{}|;':\",./<>?~).".to_string(),
        ));
    }

    let lower = password.to_ascii_lowercase();
    if COMMON_WEAK_PASSWORDS.contains(&lower.as_str())
        || password.chars().all(|c| password.starts_with(c))
    {
        return Err(AppError::BadRequest(
            "Mật khẩu quá yếu hoặc quá phổ biến, vui lòng chọn mật khẩu an toàn hơn.".to_string(),
        ));
    }

    Ok(())
}

fn build_random_handle_candidate(login_username: &str) -> String {
    use argon2::password_hash::rand_core::RngCore;

    let mut base: String = login_username
        .chars()
        .filter(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || *c == '_')
        .collect();
    if base.len() < 3 {
        base = format!("user{base}");
    }
    if base.len() > 10 {
        base.truncate(10);
    }

    let mut raw = [0_u8; 4];
    OsRng.fill_bytes(&mut raw);
    let mut suffix = String::with_capacity(4);
    for b in raw {
        let idx = usize::from(b) % HANDLE_SUFFIX_CHARS.len();
        let ch = HANDLE_SUFFIX_CHARS.get(idx).copied().unwrap_or(b'a');
        suffix.push(char::from(ch));
    }

    let mut candidate = format!("{base}{suffix}");
    if candidate.len() > 15 {
        candidate.truncate(15);
    }
    candidate
}

async fn generate_unique_handle(pool: &sqlx::PgPool, login_username: &str) -> AppResult<String> {
    for _ in 0..10 {
        let candidate = build_random_handle_candidate(login_username);
        let exists: bool = sqlx::query_scalar(
            "SELECT EXISTS( \
                 SELECT 1 FROM users \
                 WHERE LOWER(COALESCE(handle, username)) = LOWER($1) \
                    OR LOWER(username) = LOWER($1) \
             )",
        )
        .bind(&candidate)
        .fetch_one(pool)
        .await?;

        if !exists {
            return Ok(candidate);
        }
    }
    Err(AppError::Conflict(
        "Không thể khởi tạo @handle định danh duy nhất lúc này, vui lòng thử lại.".to_string(),
    ))
}

pub(crate) fn validate_public_key_x25519(public_key_b64: &str) -> AppResult<()> {
    let decoded = BASE64_STANDARD
        .decode(public_key_b64.trim())
        .map_err(|_| AppError::BadRequest("public_key_x25519 must be valid base64".to_string()))?;

    if decoded.len() != X25519_PUBLIC_KEY_BYTES {
        return Err(AppError::BadRequest(
            "public_key_x25519 must decode to exactly 32 bytes".to_string(),
        ));
    }
    Ok(())
}

pub async fn hash_password_argon2id(password: String) -> AppResult<String> {
    tokio::task::spawn_blocking(move || {
        let salt = SaltString::generate(&mut OsRng);
        let argon2 = Argon2::new(Algorithm::Argon2id, Version::V0x13, Params::DEFAULT);
        argon2
            .hash_password(password.as_bytes(), &salt)
            .map(|hash| hash.to_string())
            .map_err(|err| AppError::Internal(format!("Argon2id hashing failed: {err}")))
    })
    .await
    .map_err(|err| AppError::Internal(format!("Password hashing task failed: {err}")))?
}

pub async fn verify_password_argon2(password: String, stored_hash: String) -> AppResult<bool> {
    tokio::task::spawn_blocking(move || {
        let parsed = PasswordHash::new(&stored_hash)
            .map_err(|err| AppError::Internal(format!("Stored password hash invalid: {err}")))?;
        Ok(Argon2::default()
            .verify_password(password.as_bytes(), &parsed)
            .is_ok())
    })
    .await
    .map_err(|err| AppError::Internal(format!("Password verification task failed: {err}")))?
}

pub(crate) async fn store_refresh_token_hash(
    state: &AppState,
    user_id: Uuid,
    jti: Uuid,
    refresh_token: &str,
) -> AppResult<()> {
    let token_hash = hex::encode(Sha256::digest(refresh_token.as_bytes()));
    let redis_key = format!("refresh:{user_id}:{jti}");
    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    let _: String = redis::cmd("SET")
        .arg(&redis_key)
        .arg(&token_hash)
        .arg("EX")
        .arg(REFRESH_TOKEN_TTL_SECS)
        .query_async(&mut conn)
        .await?;

    Ok(())
}

pub(crate) fn row_to_user_profile(row: &sqlx::postgres::PgRow) -> AppResult<UserProfile> {
    let id: Uuid = row.try_get("id")?;
    let raw_username: String = row.try_get("username")?;
    let handle_col: Option<String> = row
        .try_get::<Option<String>, _>("handle")
        .ok()
        .flatten()
        .filter(|s| !s.trim().is_empty());
    let public_handle = handle_col.clone().unwrap_or_else(|| raw_username.clone());
    let handle_updated_at: Option<DateTime<Utc>> = row.try_get("handle_updated_at").ok().flatten();
    let display_name: String = row.try_get("display_name")?;
    let public_key_x25519: String = row.try_get("public_key_x25519")?;
    let avatar_url: Option<String> = row.try_get("avatar_url").ok().flatten();
    let cover_url: Option<String> = row.try_get("cover_url").ok().flatten();
    let bio: String = row.try_get("bio").unwrap_or_default();
    let mood_status: String = row.try_get("mood_status").unwrap_or_default();
    let nickname_for_partner: String = row.try_get("nickname_for_partner").unwrap_or_default();
    let birthday: Option<chrono::NaiveDate> = row.try_get("birthday").ok().flatten();
    let gender: String = row.try_get("gender").unwrap_or_default();
    let profile_theme: String = row
        .try_get("profile_theme")
        .unwrap_or_else(|_| "indigo".to_string());
    let is_online: bool = true;
    let is_verified_real_user: bool = row.try_get("is_verified_real_user").unwrap_or(false);
    let is_private: bool = row.try_get("is_private").unwrap_or(false);
    let phone_number: Option<String> = row
        .try_get::<Option<String>, _>("phone_number")
        .ok()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let email: Option<String> = row
        .try_get::<Option<String>, _>("email")
        .ok()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let last_seen_at: DateTime<Utc> = row.try_get("last_seen_at")?;
    let created_at: DateTime<Utc> = row.try_get("created_at")?;

    Ok(UserProfile {
        id,
        username: public_handle.clone(),
        handle: Some(public_handle),
        handle_updated_at,
        display_name,
        public_key_x25519,
        avatar_url,
        cover_url,
        bio,
        mood_status,
        nickname_for_partner,
        birthday,
        gender,
        profile_theme,
        is_online,
        is_verified_real_user,
        is_private,
        is_live: false,
        active_live_room_id: None,
        phone_number,
        email,
        last_seen_at,
        created_at,
    })
}

pub(crate) fn extract_cf_country(headers: &HeaderMap) -> String {
    headers
        .get("cf-ipcountry")
        .and_then(|v| v.to_str().ok())
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("XX") && !s.eq_ignore_ascii_case("T1"))
        .map(|s| s.chars().take(10).collect::<String>().to_ascii_uppercase())
        .unwrap_or_else(|| "UNKNOWN".to_string())
}

pub(crate) async fn revoke_all_user_sessions_and_tokens(state: &AppState, user_id: Uuid) {
    let _ = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1")
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await;

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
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
        let revoked_after_key = format!("revoked_after:{user_id}");
        let _: Result<String, _> = redis::cmd("SET")
            .arg(&revoked_after_key)
            .arg(Utc::now().timestamp())
            .arg("EX")
            .arg(REFRESH_TOKEN_TTL_SECS)
            .query_async(&mut conn)
            .await;
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub(crate) struct ActiveDeviceCache {
    pub device_id: String,
    pub device_model: String,
    pub login_at: String,
}

fn format_kicked_reason(device_model: Option<&str>, login_at_iso: Option<&str>) -> String {
    let model = device_model.map(str::trim).filter(|m| !m.is_empty());
    let time_hint = login_at_iso
        .and_then(|iso| chrono::DateTime::parse_from_rfc3339(iso).ok())
        .map(|dt| {
            let vn = dt.with_timezone(
                &chrono::FixedOffset::east_opt(7 * 3600)
                    .unwrap_or_else(|| chrono::FixedOffset::east_opt(0).unwrap()),
            );
            vn.format("%H:%M %d/%m/%Y").to_string()
        });
    match (model, time_hint) {
        (Some(m), Some(t)) => format!(
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác ({m}) lúc {t}. Phiên trên thiết bị này đã bị đăng xuất."
        ),
        (Some(m), None) => format!(
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác ({m}). Phiên trên thiết bị này đã bị đăng xuất."
        ),
        (None, Some(t)) => format!(
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác lúc {t}. Phiên trên thiết bị này đã bị đăng xuất."
        ),
        (None, None) => {
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                .to_string()
        }
    }
}

pub(crate) async fn activate_single_device_session(
    state: &AppState,
    user_id: Uuid,
    new_device_id: &str,
    new_device_model: &str,
) {
    let prev_active: Option<String> =
        sqlx::query_scalar("SELECT active_device_id FROM users WHERE id = $1 LIMIT 1")
            .bind(user_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();

    let _ = sqlx::query("UPDATE users SET active_device_id = $2 WHERE id = $1")
        .bind(user_id)
        .bind(new_device_id)
        .execute(&state.db.pg_pool)
        .await;

    let _ = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1 AND device_id <> $2")
        .bind(user_id)
        .bind(new_device_id)
        .execute(&state.db.pg_pool)
        .await;

    let now = Utc::now();
    let now_iso = now.to_rfc3339();
    let active_cache = ActiveDeviceCache {
        device_id: new_device_id.to_string(),
        device_model: new_device_model.to_string(),
        login_at: now_iso.clone(),
    };

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        if let Ok(json_str) = serde_json::to_string(&active_cache) {
            let active_key = format!("active_device:{user_id}");
            let _: Result<String, _> = redis::cmd("SET")
                .arg(&active_key)
                .arg(&json_str)
                .arg("EX")
                .arg(REFRESH_TOKEN_TTL_SECS)
                .query_async(&mut conn)
                .await;
        }

        let is_different_device = prev_active
            .as_deref()
            .is_some_and(|prev| !prev.trim().is_empty() && prev.trim() != new_device_id);

        if is_different_device {
            crate::handlers::system_notifications::record_and_push_system_notification(
                state,
                user_id,
                "SESSION_KICKED",
                "Phiên đăng nhập cũ đã bị đăng xuất",
                &format!(
                    "Thiết bị {new_device_model} vừa đăng nhập nên phiên trên thiết bị trước đó đã được đăng xuất tự động."
                ),
                serde_json::json!({
                    "device_name": new_device_model,
                    "timestamp": now_iso,
                }),
            )
            .await;

            if let Some(prev_dev) = prev_active.as_deref() {
                let device_revoked_key = format!("revoked_device_after:{user_id}:{prev_dev}");
                let _: Result<String, _> = redis::cmd("SET")
                    .arg(&device_revoked_key)
                    .arg(now.timestamp())
                    .arg("EX")
                    .arg(REFRESH_TOKEN_TTL_SECS)
                    .query_async(&mut conn)
                    .await;
            }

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

            let reason = format_kicked_reason(Some(new_device_model), Some(&now_iso));
            let ws_event = shared_types::WsEvent::SessionKickedNewDevice {
                target_device_id: prev_active,
                new_device_id: new_device_id.to_string(),
                new_device_model: Some(new_device_model.to_string()),
                kicked_at: now,
                reason,
            };
            if let Ok(payload) = serde_json::to_string(&ws_event) {
                let channel = format!("user_channel:{user_id}");
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(&channel)
                    .arg(&payload)
                    .query_async(&mut conn)
                    .await;
            }
        }
    }
}

pub(crate) async fn check_active_device_or_kicked(
    state: &AppState,
    user_id: Uuid,
    device_id: &str,
) -> AppResult<()> {
    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let active_key = format!("active_device:{user_id}");
        if let Ok(Some(raw)) = redis::cmd("GET")
            .arg(&active_key)
            .query_async::<Option<String>>(&mut conn)
            .await
            && let Ok(cached) = serde_json::from_str::<ActiveDeviceCache>(&raw)
        {
            if cached.device_id != device_id {
                return Err(AppError::SessionKickedNewDevice(format_kicked_reason(
                    Some(&cached.device_model),
                    Some(&cached.login_at),
                )));
            }
            return Ok(());
        }
    }

    let db_active: Option<String> =
        sqlx::query_scalar("SELECT active_device_id FROM users WHERE id = $1 LIMIT 1")
            .bind(user_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();

    if let Some(active_dev) = db_active.filter(|s| !s.trim().is_empty())
        && active_dev != device_id
    {
        return Err(AppError::SessionKickedNewDevice(format_kicked_reason(
            None, None,
        )));
    }

    Ok(())
}

pub(crate) fn check_temp_lock_response(
    temp_locked_until: Option<DateTime<Utc>>,
    now: DateTime<Utc>,
) -> Option<Response> {
    let unlock_at = temp_locked_until.filter(|ts| *ts > now)?;
    Some(temp_locked_geo_response(
        unlock_at,
        "Tài khoản đang bị tạm khóa 24 giờ do phát hiện đăng nhập bất thường từ thiết bị lạ ở quốc gia khác.",
    ))
}

pub(crate) fn temp_locked_geo_response(unlock_at: DateTime<Utc>, message: &str) -> Response {
    (
        StatusCode::LOCKED,
        Json(serde_json::json!({
            "success": false,
            "data": serde_json::Value::Null,
            "error_code": "TEMP_LOCKED_GEO",
            "unlock_at": unlock_at.to_rfc3339(),
            "message": message,
        })),
    )
        .into_response()
}

fn normalize_terms_version(raw: Option<&str>) -> Option<String> {
    let trimmed = raw?.trim();
    if trimmed.is_empty() {
        return None;
    }
    Some(trimmed.chars().take(20).collect())
}

fn parse_terms_version_parts(version: &str) -> Option<Vec<u32>> {
    let stripped = version.trim().trim_start_matches(['v', 'V']);
    if stripped.is_empty() {
        return None;
    }
    stripped
        .split('.')
        .map(|part| part.parse::<u32>().ok())
        .collect()
}

fn should_update_terms_version(existing: Option<&str>, incoming: &str) -> bool {
    let Some(current) = existing.map(str::trim).filter(|s| !s.is_empty()) else {
        return true;
    };
    if current == incoming {
        return false;
    }
    match (
        parse_terms_version_parts(current),
        parse_terms_version_parts(incoming),
    ) {
        (Some(cur_parts), Some(inc_parts)) => inc_parts > cur_parts,
        _ => true,
    }
}

pub async fn register(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<RegisterRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<AuthResponse>>)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:register:dev:{}", verified_device.device_id),
        5,
        600,
        "Bạn thao tác đăng ký quá nhanh trên thiết bị này. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:register:ip:{client_ip}"),
            10,
            600,
            "Quá nhiều yêu cầu đăng ký từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let login_username = normalize_and_validate_login_username(&payload.username)?;
    let display_name = payload.display_name.trim();
    let public_key_x25519 = payload.public_key_x25519.trim();

    validate_display_name(display_name)?;
    validate_password(&payload.password)?;
    validate_public_key_x25519(public_key_x25519)?;

    let existing_login: bool = sqlx::query_scalar(
        "SELECT EXISTS( \
             SELECT 1 FROM users \
             WHERE LOWER(COALESCE(login_username, username)) = $1 \
         )",
    )
    .bind(&login_username)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if existing_login {
        return Err(AppError::Conflict(
            "Tên đăng nhập này đã được đăng ký.".to_string(),
        ));
    }

    // Fast-fail pre-check (non-authoritative) so a full device does not pay the Argon2 cost.
    // The authoritative check is repeated below inside the same transaction as INSERT INTO users.
    enforce_and_record_device_account(&state.db.pg_pool, &verified_device.device_id, None).await?;

    // Expensive work (Argon2id, handle generation) happens BEFORE opening the transaction so the
    // per-device advisory lock is held only for the short check + insert window.
    let generated_handle = generate_unique_handle(&state.db.pg_pool, &login_username).await?;
    let password_hash = hash_password_argon2id(payload.password).await?;
    let user_id = Uuid::now_v7();
    let accepted_terms_version = normalize_terms_version(payload.accepted_terms_version.as_deref());
    let current_country = extract_cf_country(&headers);
    let initial_country = (current_country != "UNKNOWN").then_some(current_country.as_str());

    // Single transaction: advisory lock (device_id) -> 3-account limit check -> INSERT users ->
    // INSERT device_accounts. Any failure drops `tx` and rolls everything back, so concurrent
    // registrations cannot exceed the limit (no TOCTOU) and no orphan user row is left behind.
    let mut tx = state.db.pg_pool.begin().await?;
    enforce_and_record_device_account_tx(&mut tx, &verified_device.device_id, None).await?;

    let insert_result = sqlx::query(
        "INSERT INTO users (id, login_username, username, handle, display_name, password_hash, public_key_x25519, accepted_terms_version, terms_accepted_at, last_login_country) \
         VALUES ($1, $2, $3, $3, $4, $5, $6, $7, CASE WHEN $7::VARCHAR IS NOT NULL THEN NOW() ELSE NULL END, $8) \
         RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, phone_number, email, last_seen_at, created_at",
    )
    .bind(user_id)
    .bind(&login_username)
    .bind(&generated_handle)
    .bind(display_name)
    .bind(&password_hash)
    .bind(public_key_x25519)
    .bind(accepted_terms_version.as_deref())
    .bind(initial_country)
    .fetch_one(&mut *tx)
    .await;

    let row = match insert_result {
        Ok(row) => row,
        Err(sqlx::Error::Database(db_err))
            if db_err.code().as_deref() == Some(PG_UNIQUE_VIOLATION_CODE) =>
        {
            return Err(AppError::Conflict(
                "Tên đăng nhập này đã được đăng ký.".to_string(),
            ));
        }
        Err(err) => return Err(AppError::Database(err)),
    };

    let user = row_to_user_profile(&row)?;
    // Same tx => advisory lock is still held; the count check is re-run and the binding is
    // inserted atomically together with the user row.
    enforce_and_record_device_account_tx(&mut tx, &verified_device.device_id, Some(user.id))
        .await?;
    tx.commit().await?;

    let _ = sqlx::query(
        "INSERT INTO user_login_devices (id, user_id, device_fingerprint, country_code, first_seen_at, last_seen_at) \
         VALUES ($1, $2, $3, $4, NOW(), NOW()) \
         ON CONFLICT (user_id, device_fingerprint) DO UPDATE SET last_seen_at = NOW(), country_code = EXCLUDED.country_code",
    )
    .bind(Uuid::now_v7())
    .bind(user.id)
    .bind(&verified_device.device_id)
    .bind(&current_country)
    .execute(&state.db.pg_pool)
    .await;

    let tokens = issue_auth_tokens(
        &state.config.jwt_secret,
        user.id,
        &verified_device.device_id,
    )?;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let platform = detect_client_platform(&headers).as_str();
    let device_model = resolve_device_model(
        &state.db.pg_pool,
        &verified_device.device_id,
        &headers,
        payload.device_model.as_deref(),
        platform,
    )
    .await;

    let prev_active_device: Option<String> =
        sqlx::query_scalar("SELECT active_device_id FROM users WHERE id = $1 LIMIT 1")
            .bind(user.id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();

    activate_single_device_session(&state, user.id, &verified_device.device_id, &device_model)
        .await;

    if prev_active_device
        .as_deref()
        .is_some_and(|prev| !prev.trim().is_empty() && prev.trim() != verified_device.device_id)
    {
        let masked_ip = crate::handlers::system_notifications::mask_ip_address(&client_ip);
        let ts_now = Utc::now().to_rfc3339();
        crate::handlers::system_notifications::record_and_push_system_notification(
            &state,
            user.id,
            "LOGIN_NEW_DEVICE",
            "Đăng nhập từ thiết bị mới",
            &format!("Tài khoản vừa đăng nhập trên {device_model} ({platform}) • IP: {masked_ip}."),
            serde_json::json!({
                "device_name": device_model,
                "os_version": platform,
                "ip_masked": masked_ip,
                "timestamp": ts_now,
            }),
        )
        .await;
    }
    store_refresh_token_hash(&state, user.id, tokens.refresh_jti, &tokens.refresh_token).await?;

    upsert_device_activity(
        &state.db.pg_pool,
        &verified_device.device_id,
        Some(user.id),
        &device_model,
        platform,
        &client_ip,
    )
    .await;

    upsert_user_session(
        &state.db.pg_pool,
        user.id,
        tokens.refresh_jti,
        None,
        &verified_device.device_id,
        &device_model,
        platform,
        &client_ip,
        tokens.refresh_expires_at,
    )
    .await;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(AuthResponse {
            access_token: tokens.access_token,
            refresh_token: tokens.refresh_token,
            access_expires_at: tokens.access_expires_at,
            refresh_expires_at: tokens.refresh_expires_at,
            user,
            is_locked_grace_period: None,
            grace_expires_at: None,
            sensitive_change_locked_until: None,
        })),
    ))
}

pub async fn login(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<LoginRequest>,
) -> AppResult<Response> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:login:dev:{}", verified_device.device_id),
        15,
        300,
        "Thử đăng nhập quá nhiều lần. Vui lòng thử lại sau 5 phút.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:login:ip:{client_ip}"),
            30,
            300,
            "Quá nhiều yêu cầu đăng nhập từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let login_username = normalize_and_validate_login_username(&payload.username)?;
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:login:user:{login_username}"),
        12,
        300,
        "Tài khoản đang bị giới hạn đăng nhập tạm thời do thử quá nhiều lần. Vui lòng thử lại sau 5 phút.",
    )
    .await?;
    let public_key_x25519 = payload.public_key_x25519.trim();

    validate_password(&payload.password)?;
    validate_public_key_x25519(public_key_x25519)?;

    let user_row = sqlx::query(
        "SELECT id, password_hash, public_key_x25519, account_status, is_banned, locked_at, lock_reason, accepted_terms_version, \
                last_login_country, temp_locked_until, sensitive_change_locked_until \
         FROM users \
         WHERE LOWER(COALESCE(login_username, username)) = $1 \
         LIMIT 1",
    )
    .bind(&login_username)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::Unauthorized(
            "Invalid username or password".to_string(),
        ));
    };

    let user_id: Uuid = user_row.try_get("id")?;
    let stored_hash: String = user_row.try_get("password_hash")?;
    let current_public_key: String = user_row.try_get("public_key_x25519")?;
    let account_status: String = user_row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let user_is_banned: bool = user_row.try_get("is_banned").unwrap_or(false);
    let locked_at: Option<DateTime<Utc>> = user_row.try_get("locked_at").ok().flatten();
    let lock_reason: Option<String> = user_row.try_get("lock_reason").ok().flatten();
    let existing_terms_version: Option<String> =
        user_row.try_get("accepted_terms_version").ok().flatten();
    let last_login_country: Option<String> = user_row
        .try_get("last_login_country")
        .ok()
        .flatten()
        .map(|s: String| s.trim().to_ascii_uppercase())
        .filter(|s| !s.is_empty());
    let temp_locked_until: Option<DateTime<Utc>> =
        user_row.try_get("temp_locked_until").ok().flatten();
    let existing_sensitive_lock: Option<DateTime<Utc>> = user_row
        .try_get("sensitive_change_locked_until")
        .ok()
        .flatten();
    let terms_to_update = normalize_terms_version(payload.accepted_terms_version.as_deref())
        .filter(|incoming| {
            should_update_terms_version(existing_terms_version.as_deref(), incoming)
        });

    let valid_password = verify_password_argon2(payload.password, stored_hash).await?;
    if !valid_password {
        if let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
        {
            let fail_key = format!("login_fail_cnt:{user_id}");
            let count: i64 = redis::cmd("INCR")
                .arg(&fail_key)
                .query_async(&mut conn)
                .await
                .unwrap_or(1);
            if count == 1 {
                let _: Result<(), _> = redis::cmd("EXPIRE")
                    .arg(&fail_key)
                    .arg(900)
                    .query_async(&mut conn)
                    .await;
            }
            if count >= 3 {
                let raw_ip = extract_client_ip(
                    &headers,
                    connect_info.as_ref().map(|Extension(ci)| ci),
                );
                let masked_ip =
                    crate::handlers::system_notifications::mask_ip_address(&raw_ip);
                let platform_hint = detect_client_platform(&headers).as_str();
                let dev_hint = payload
                    .device_model
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Thiết bị lạ");
                crate::handlers::system_notifications::record_and_push_system_notification(
                    &state,
                    user_id,
                    "SUSPICIOUS_ACTIVITY",
                    "Phát hiện đăng nhập sai mật khẩu nhiều lần",
                    &format!(
                        "Có {count} lần thử mật khẩu không thành công từ {dev_hint} (IP: {masked_ip})."
                    ),
                    serde_json::json!({
                        "device_name": dev_hint,
                        "os_version": platform_hint,
                        "ip_masked": masked_ip,
                        "timestamp": Utc::now().to_rfc3339(),
                    }),
                )
                .await;
            }
        }
        return Err(AppError::Unauthorized(
            "Invalid username or password".to_string(),
        ));
    }

    if account_status.eq_ignore_ascii_case("locked_violation") {
        let effective_locked_at = locked_at.unwrap_or_else(Utc::now);
        let appeal_deadline = effective_locked_at + chrono::Duration::days(7);
        let reason_text = lock_reason
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("Vi phạm quy định cộng đồng")
            .to_string();
        return Ok((
            StatusCode::FORBIDDEN,
            Json(serde_json::json!({
                "success": false,
                "error": "ERR_ACCOUNT_LOCKED_VIOLATION",
                "error_code": "ERR_ACCOUNT_LOCKED_VIOLATION",
                "message": format!("Tài khoản đã bị khóa do vi phạm ({reason_text}). Bạn có thể gửi khiếu nại trước {}.", appeal_deadline.format("%d/%m/%Y %H:%M UTC")),
                "data": {
                    "error_code": "ERR_ACCOUNT_LOCKED_VIOLATION",
                    "locked_at": effective_locked_at,
                    "appeal_deadline": appeal_deadline,
                    "reason": reason_text,
                }
            })),
        )
            .into_response());
    }

    // Chặn đăng nhập nếu users.is_banned (trừ locked_inactive để cho phép export/reactivate),
    // user_devices.is_banned hoặc banned_devices
    let device_is_banned: bool = sqlx::query_scalar(
        "SELECT ( \
             EXISTS ( \
                 SELECT 1 FROM user_devices \
                 WHERE is_banned = TRUE AND (device_id = $1 OR user_id = $2) \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM banned_devices WHERE device_fingerprint = $1 \
             ) \
         )",
    )
    .bind(&verified_device.device_id)
    .bind(user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let effective_banned =
        device_is_banned || (user_is_banned && !account_status.eq_ignore_ascii_case("locked_inactive"));

    if effective_banned {
        return Ok((
            StatusCode::FORBIDDEN,
            Json(serde_json::json!({ "error": "DEVICE_BANNED" })),
        )
            .into_response());
    }

    enforce_and_record_device_account(&state.db.pg_pool, &verified_device.device_id, Some(user_id))
        .await?;

    let now = Utc::now();
    if let Some(resp) = check_temp_lock_response(temp_locked_until, now) {
        return Ok(resp);
    }

    let current_country = extract_cf_country(&headers);
    let device_fingerprint = verified_device.device_id.trim();
    let known_device: bool = sqlx::query_scalar(
        "SELECT EXISTS( \
             SELECT 1 FROM user_login_devices \
             WHERE user_id = $1 AND device_fingerprint = $2 \
         )",
    )
    .bind(user_id)
    .bind(device_fingerprint)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let is_new_device = !known_device;
    let country_changed = match last_login_country.as_deref() {
        Some(prev) if prev != "UNKNOWN" && current_country != "UNKNOWN" => {
            !current_country.eq_ignore_ascii_case(prev)
        }
        _ => false,
    };

    if is_new_device && country_changed {
        let temp_unlock_at = now + chrono::Duration::days(1);
        let sensitive_unlock_at = now + chrono::Duration::days(7);

        sqlx::query(
            "UPDATE users \
             SET temp_locked_until = $1, sensitive_change_locked_until = $2 \
             WHERE id = $3",
        )
        .bind(temp_unlock_at)
        .bind(sensitive_unlock_at)
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await?;

        let _ = sqlx::query(
            "INSERT INTO user_login_devices (id, user_id, device_fingerprint, country_code, first_seen_at, last_seen_at) \
             VALUES ($1, $2, $3, $4, NOW(), NOW()) \
             ON CONFLICT (user_id, device_fingerprint) DO UPDATE SET last_seen_at = NOW(), country_code = EXCLUDED.country_code",
        )
        .bind(Uuid::now_v7())
        .bind(user_id)
        .bind(device_fingerprint)
        .bind(&current_country)
        .execute(&state.db.pg_pool)
        .await;

        revoke_all_user_sessions_and_tokens(&state, user_id).await;

        return Ok(temp_locked_geo_response(
            temp_unlock_at,
            "Phát hiện đăng nhập bất thường từ quốc gia mới trên thiết bị lạ. Tài khoản bị tạm khóa 24 giờ và đóng băng đổi thông tin nhạy cảm 7 ngày.",
        ));
    }

    let next_sensitive_lock: Option<DateTime<Utc>> = if is_new_device {
        let seven_days = now + chrono::Duration::days(7);
        Some(
            existing_sensitive_lock
                .filter(|existing| *existing > seven_days)
                .unwrap_or(seven_days),
        )
    } else {
        existing_sensitive_lock.filter(|existing| *existing > now)
    };

    let _ = sqlx::query(
        "INSERT INTO user_login_devices (id, user_id, device_fingerprint, country_code, first_seen_at, last_seen_at) \
         VALUES ($1, $2, $3, $4, NOW(), NOW()) \
         ON CONFLICT (user_id, device_fingerprint) DO UPDATE SET last_seen_at = NOW(), country_code = EXCLUDED.country_code",
    )
    .bind(Uuid::now_v7())
    .bind(user_id)
    .bind(device_fingerprint)
    .bind(&current_country)
    .execute(&state.db.pg_pool)
    .await;

    let country_to_persist = (current_country != "UNKNOWN").then_some(current_country.as_str());

    let (is_locked_grace_period, grace_expires_at) = if account_status == "locked_inactive" {
        let Some(expires) = locked_at.map(|ts| ts + chrono::Duration::days(7)) else {
            return Ok((
                StatusCode::FORBIDDEN,
                Json(ApiResponse::<()>::err(
                    "ACCOUNT_GRACE_EXPIRED",
                    "Tài khoản đã hết thời gian ân hạn 7 ngày.",
                )),
            )
                .into_response());
        };
        if expires <= Utc::now() {
            return Ok((
                StatusCode::FORBIDDEN,
                Json(ApiResponse::<()>::err(
                    "ACCOUNT_GRACE_EXPIRED",
                    "Tài khoản đã hết thời gian ân hạn 7 ngày.",
                )),
            )
                .into_response());
        }
        (Some(true), Some(expires))
    } else {
        (None, None)
    };

    // Cập nhật public_key_x25519 mới nhất khi đăng nhập với khóa X25519 hợp lệ
    // để đảm bảo các thiết bị đối phương (iOS / Android) luôn mã hóa & giải mã đúng khóa hiện hành.
    let updated_row = if !public_key_x25519.is_empty() && public_key_x25519 != current_public_key.trim() {
        sqlx::query(
            "UPDATE users \
             SET public_key_x25519 = $1, last_seen_at = NOW(), \
                 last_active_at = CASE WHEN account_status = 'active' THEN NOW() ELSE last_active_at END, \
                 accepted_terms_version = COALESCE($3, accepted_terms_version), \
                 terms_accepted_at = CASE WHEN $3::VARCHAR IS NOT NULL THEN NOW() ELSE terms_accepted_at END, \
                 last_login_country = COALESCE($4, last_login_country), \
                 sensitive_change_locked_until = COALESCE($5, sensitive_change_locked_until) \
             WHERE id = $2 \
             RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, phone_number, email, last_seen_at, created_at",
        )
        .bind(public_key_x25519)
        .bind(user_id)
        .bind(terms_to_update.as_deref())
        .bind(country_to_persist)
        .bind(next_sensitive_lock)
        .fetch_one(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "UPDATE users \
             SET last_seen_at = NOW(), \
                 last_active_at = CASE WHEN account_status = 'active' THEN NOW() ELSE last_active_at END, \
                 accepted_terms_version = COALESCE($2, accepted_terms_version), \
                 terms_accepted_at = CASE WHEN $2::VARCHAR IS NOT NULL THEN NOW() ELSE terms_accepted_at END, \
                 last_login_country = COALESCE($3, last_login_country), \
                 sensitive_change_locked_until = COALESCE($4, sensitive_change_locked_until) \
             WHERE id = $1 \
             RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, phone_number, email, last_seen_at, created_at",
        )
        .bind(user_id)
        .bind(terms_to_update.as_deref())
        .bind(country_to_persist)
        .bind(next_sensitive_lock)
        .fetch_one(&state.db.pg_pool)
        .await?
    };

    let user = row_to_user_profile(&updated_row)?;
    let tokens = issue_auth_tokens(
        &state.config.jwt_secret,
        user.id,
        &verified_device.device_id,
    )?;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let platform = detect_client_platform(&headers).as_str();
    let device_model = resolve_device_model(
        &state.db.pg_pool,
        &verified_device.device_id,
        &headers,
        payload.device_model.as_deref(),
        platform,
    )
    .await;

    let prev_active_device: Option<String> =
        sqlx::query_scalar("SELECT active_device_id FROM users WHERE id = $1 LIMIT 1")
            .bind(user.id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();

    activate_single_device_session(&state, user.id, &verified_device.device_id, &device_model)
        .await;

    if prev_active_device
        .as_deref()
        .is_some_and(|prev| !prev.trim().is_empty() && prev.trim() != verified_device.device_id)
    {
        let masked_ip = crate::handlers::system_notifications::mask_ip_address(&client_ip);
        let ts_now = Utc::now().to_rfc3339();
        crate::handlers::system_notifications::record_and_push_system_notification(
            &state,
            user.id,
            "LOGIN_NEW_DEVICE",
            "Đăng nhập từ thiết bị mới",
            &format!("Tài khoản vừa đăng nhập trên {device_model} ({platform}) • IP: {masked_ip}."),
            serde_json::json!({
                "device_name": device_model,
                "os_version": platform,
                "ip_masked": masked_ip,
                "timestamp": ts_now,
            }),
        )
        .await;
    }
    store_refresh_token_hash(&state, user.id, tokens.refresh_jti, &tokens.refresh_token).await?;

    upsert_device_activity(
        &state.db.pg_pool,
        &verified_device.device_id,
        Some(user.id),
        &device_model,
        platform,
        &client_ip,
    )
    .await;

    upsert_user_session(
        &state.db.pg_pool,
        user.id,
        tokens.refresh_jti,
        None,
        &verified_device.device_id,
        &device_model,
        platform,
        &client_ip,
        tokens.refresh_expires_at,
    )
    .await;

    // Ghi nhật ký kiểm toán sự kiện LOGIN vào bảng audit_logs
    record_audit_log(
        &state,
        Some(user.id),
        Some(&verified_device.device_id),
        "LOGIN",
        serde_json::json!({ "username": user.username }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AuthResponse {
            access_token: tokens.access_token,
            refresh_token: tokens.refresh_token,
            access_expires_at: tokens.access_expires_at,
            refresh_expires_at: tokens.refresh_expires_at,
            user,
            is_locked_grace_period,
            grace_expires_at,
            sensitive_change_locked_until: next_sensitive_lock,
        })),
    )
        .into_response())
}

fn constant_time_hex_eq(a: &str, b: &str) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0_u8;
    for (x, y) in a.bytes().zip(b.bytes()) {
        diff |= x ^ y;
    }
    diff == 0
}

/// Lua: `GET key`; if it equals ARGV[1] then `DEL key` in the same atomic step. Returns the stored
/// value (or nil). A mismatching value is left untouched so a forged token cannot revoke a session.
const REFRESH_CONSUME_LUA: &str = r#"
local v = redis.call('GET', KEYS[1])
if v and v == ARGV[1] then
    redis.call('DEL', KEYS[1])
end
return v
"#;

fn refresh_consume_script() -> &'static redis::Script {
    static SCRIPT: std::sync::OnceLock<redis::Script> = std::sync::OnceLock::new();
    SCRIPT.get_or_init(|| redis::Script::new(REFRESH_CONSUME_LUA))
}

pub async fn refresh(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<RefreshTokenRequest>,
) -> AppResult<Response> {
    let raw_refresh = payload.refresh_token.trim();
    if raw_refresh.is_empty() {
        return Err(AppError::BadRequest(
            "refresh_token is required".to_string(),
        ));
    }

    let claims = verify_refresh_token(&state.config.jwt_secret, raw_refresh)?;
    if claims.device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: refresh_token does not belong to this device".to_string(),
        ));
    }

    check_active_device_or_kicked(&state, claims.sub, &verified_device.device_id).await?;

    let provided_hash = hex::encode(Sha256::digest(raw_refresh.as_bytes()));
    let redis_key = format!("refresh:{}:{}", claims.sub, claims.jti);
    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    // Atomic compare-and-delete (single Lua script, executed atomically by Redis):
    // the old JTI is consumed only when the stored hash matches, and exactly one concurrent
    // refresh request can ever observe the matching value (replaces the racy GET + DEL pair).
    // The stored value is returned so the hash is still verified in constant time in Rust.
    let stored_hash: Option<String> = refresh_consume_script()
        .key(&redis_key)
        .arg(&provided_hash)
        .invoke_async(&mut conn)
        .await?;

    let Some(stored_hash) = stored_hash else {
        return Err(AppError::Unauthorized(
            "Refresh token has been revoked or expired".to_string(),
        ));
    };

    if !constant_time_hex_eq(&stored_hash, &provided_hash) {
        return Err(AppError::Unauthorized(
            "Invalid refresh token signature".to_string(),
        ));
    }

    let lock_row = sqlx::query("SELECT temp_locked_until FROM users WHERE id = $1 LIMIT 1")
        .bind(claims.sub)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(lock_row) = lock_row else {
        return Err(AppError::Unauthorized(
            "Account associated with refresh token no longer exists".to_string(),
        ));
    };

    let temp_locked_until: Option<DateTime<Utc>> =
        lock_row.try_get("temp_locked_until").ok().flatten();
    if let Some(resp) = check_temp_lock_response(temp_locked_until, Utc::now()) {
        return Ok(resp);
    }

    let user_row = sqlx::query(
        "UPDATE users \
         SET last_seen_at = NOW() \
         WHERE id = $1 \
         RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, phone_number, email, last_seen_at, created_at, account_status, is_banned, locked_at",
    )
    .bind(claims.sub)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::Unauthorized(
            "Account associated with refresh token no longer exists".to_string(),
        ));
    };

    let account_status: String = user_row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let user_is_banned: bool = user_row.try_get("is_banned").unwrap_or(false);
    if user_is_banned && !account_status.eq_ignore_ascii_case("locked_inactive") {
        return Err(AppError::Forbidden(
            "Tài khoản đã bị khóa do vi phạm.".to_string(),
        ));
    }
    let locked_at: Option<DateTime<Utc>> = user_row.try_get("locked_at").ok().flatten();
    let (is_locked_grace_period, grace_expires_at) = if account_status == "locked_inactive" {
        let expires = locked_at.map(|ts| ts + chrono::Duration::days(7));
        (Some(true), expires)
    } else {
        (None, None)
    };

    let user = row_to_user_profile(&user_row)?;
    let tokens = issue_auth_tokens(
        &state.config.jwt_secret,
        user.id,
        claims.device_id.as_str(),
    )?;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let platform = detect_client_platform(&headers).as_str();
    let device_model = resolve_device_model(
        &state.db.pg_pool,
        &verified_device.device_id,
        &headers,
        payload.device_model.as_deref(),
        platform,
    )
    .await;

    let prev_active_device: Option<String> =
        sqlx::query_scalar("SELECT active_device_id FROM users WHERE id = $1 LIMIT 1")
            .bind(user.id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();

    activate_single_device_session(&state, user.id, &verified_device.device_id, &device_model)
        .await;

    if prev_active_device
        .as_deref()
        .is_some_and(|prev| !prev.trim().is_empty() && prev.trim() != verified_device.device_id)
    {
        let masked_ip = crate::handlers::system_notifications::mask_ip_address(&client_ip);
        let ts_now = Utc::now().to_rfc3339();
        crate::handlers::system_notifications::record_and_push_system_notification(
            &state,
            user.id,
            "LOGIN_NEW_DEVICE",
            "Đăng nhập từ thiết bị mới",
            &format!("Tài khoản vừa đăng nhập trên {device_model} ({platform}) • IP: {masked_ip}."),
            serde_json::json!({
                "device_name": device_model,
                "os_version": platform,
                "ip_masked": masked_ip,
                "timestamp": ts_now,
            }),
        )
        .await;
    }
    store_refresh_token_hash(&state, user.id, tokens.refresh_jti, &tokens.refresh_token).await?;

    upsert_device_activity(
        &state.db.pg_pool,
        &verified_device.device_id,
        Some(user.id),
        &device_model,
        platform,
        &client_ip,
    )
    .await;

    upsert_user_session(
        &state.db.pg_pool,
        user.id,
        tokens.refresh_jti,
        Some(claims.jti),
        &verified_device.device_id,
        &device_model,
        platform,
        &client_ip,
        tokens.refresh_expires_at,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(AuthResponse {
            access_token: tokens.access_token,
            refresh_token: tokens.refresh_token,
            access_expires_at: tokens.access_expires_at,
            refresh_expires_at: tokens.refresh_expires_at,
            user,
            is_locked_grace_period,
            grace_expires_at,
            sensitive_change_locked_until: None,
        })),
    )
        .into_response())
}

pub async fn logout(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<LogoutRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<LogoutResponse>>)> {
    let mut revoked = false;

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let jti_key = format!("revoked_jti:{}", auth.jti);
        let _: Result<String, _> = redis::cmd("SET")
            .arg(&jti_key)
            .arg("1")
            .arg("EX")
            .arg(crate::jwt::ACCESS_TOKEN_TTL_SECS)
            .query_async(&mut conn)
            .await;
    }

    if let Some(raw_refresh) = payload
        .refresh_token
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        && let Ok(claims) = verify_refresh_token(&state.config.jwt_secret, raw_refresh)
            && claims.sub == auth.user_id && claims.device_id == auth.device_id {
                let redis_key = format!("refresh:{}:{}", claims.sub, claims.jti);
                let mut conn = state
                    .db
                    .redis_client
                    .get_multiplexed_async_connection()
                    .await?;
                let deleted: i64 = redis::cmd("DEL")
                    .arg(&redis_key)
                    .query_async(&mut conn)
                    .await?;
                revoked = deleted > 0;

                let _ = sqlx::query("DELETE FROM user_sessions WHERE user_id = $1 AND jti = $2")
                    .bind(claims.sub)
                    .bind(claims.jti)
                    .execute(&state.db.pg_pool)
                    .await;
            }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(LogoutResponse { revoked })),
    ))
}

pub async fn verify_owner(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<VerifyOwnerRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<VerifyOwnerResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:verify_owner:user:{}", auth.user_id),
        5,
        300,
        "Bạn đã xác minh mật khẩu quá nhiều lần. Vui lòng thử lại sau 5 phút.",
    )
    .await?;
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:verify_owner:dev:{}", auth.device_id),
        10,
        300,
        "Thiết bị đã gửi quá nhiều yêu cầu xác minh mật khẩu. Vui lòng thử lại sau.",
    )
    .await?;

    let input_username = payload.username.trim().to_lowercase();
    if input_username.is_empty() || payload.password.is_empty() {
        return Err(AppError::BadRequest(
            "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.".to_string(),
        ));
    }

    let user_row = sqlx::query(
        "SELECT COALESCE(login_username, username) AS login_username, username, COALESCE(handle, username) AS handle, password_hash \
         FROM users \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::Unauthorized(
            "Phiên đăng nhập không hợp lệ.".to_string(),
        ));
    };

    let owner_login_username: String = user_row.try_get("login_username")?;
    let owner_username: String = user_row.try_get("username")?;
    let owner_handle: String = user_row.try_get("handle")?;
    let stored_hash: String = user_row.try_get("password_hash")?;

    let clean_input = input_username.trim_start_matches('@');
    if clean_input != owner_login_username.trim().to_lowercase()
        && clean_input != owner_username.trim().to_lowercase()
        && clean_input != owner_handle.trim().to_lowercase()
    {
        return Err(AppError::Forbidden(
            "Tài khoản không khớp với phiên đang đăng nhập trên thiết bị này.".to_string(),
        ));
    }

    let valid_password = verify_password_argon2(payload.password, stored_hash).await?;
    if !valid_password {
        return Err(AppError::Unauthorized(
            "Mật khẩu không chính xác, vui lòng thử lại.".to_string(),
        ));
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VerifyOwnerResponse { verified: true })),
    ))
}

#[derive(Debug, serde::Deserialize)]
pub struct ForgotPasswordRequest {
    pub email: String,
}

#[derive(Debug, serde::Serialize)]
pub struct ForgotPasswordResponse {
    pub message: String,
}

#[derive(Debug, serde::Deserialize)]
pub struct ForgotPasswordVerifyOtpRequest {
    pub email: String,
    pub otp_code: String,
}

#[derive(Debug, serde::Serialize)]
pub struct ForgotPasswordVerifyOtpResponse {
    pub verified: bool,
    pub reset_token: String,
    pub message: String,
}

#[derive(Debug, serde::Deserialize)]
pub struct ForgotPasswordResetRequest {
    pub email: String,
    #[serde(default)]
    pub reset_token: Option<String>,
    #[serde(default)]
    pub otp_code: Option<String>,
    pub new_password: String,
}

#[derive(Debug, serde::Serialize)]
pub struct ForgotPasswordResetResponse {
    pub reset: bool,
    pub message: String,
}

const FORGOT_OTP_MAX_ATTEMPTS: i64 = 5;
const FORGOT_OTP_TTL_SECS: i64 = 600;

fn normalize_forgot_email(raw: &str) -> AppResult<String> {
    let email = raw.trim().to_lowercase();
    if email.is_empty() || !email.contains('@') || !email.contains('.') {
        return Err(AppError::BadRequest(
            "Vui lòng nhập địa chỉ email hợp lệ.".to_string(),
        ));
    }
    Ok(email)
}

fn generate_reset_token_secret() -> String {
    use argon2::password_hash::rand_core::RngCore;
    let mut bytes = [0_u8; 32];
    OsRng.fill_bytes(&mut bytes);
    hex::encode(bytes)
}

async fn consume_forgot_otp(
    conn: &mut redis::aio::MultiplexedConnection,
    email: &str,
    provided_otp: &str,
) -> AppResult<()> {
    let clean_otp = provided_otp.trim();
    if clean_otp.len() != 6 || !clean_otp.bytes().all(|b| b.is_ascii_digit()) {
        return Err(AppError::BadRequest(
            "Mã OTP phải gồm đúng 6 chữ số.".to_string(),
        ));
    }

    let otp_key = format!("forgot_otp:{email}");
    let attempts_key = format!("forgot_otp_attempts:{email}");

    let attempts: i64 = redis::cmd("GET")
        .arg(&attempts_key)
        .query_async::<Option<i64>>(conn)
        .await?
        .unwrap_or(0);
    if attempts >= FORGOT_OTP_MAX_ATTEMPTS {
        let _: Result<i64, _> = redis::cmd("DEL").arg(&otp_key).query_async(conn).await;
        return Err(AppError::TooManyRequests(
            "Bạn đã nhập sai mã OTP quá nhiều lần. Vui lòng yêu cầu gửi lại mã mới.".to_string(),
        ));
    }

    let stored_otp: Option<String> = redis::cmd("GET").arg(&otp_key).query_async(conn).await?;
    let Some(expected_otp) = stored_otp else {
        return Err(AppError::Unauthorized(
            "Mã OTP không chính xác hoặc đã hết hạn.".to_string(),
        ));
    };

    if !constant_time_hex_eq(expected_otp.trim(), clean_otp) {
        let new_attempts: i64 = redis::cmd("INCR")
            .arg(&attempts_key)
            .query_async(conn)
            .await
            .unwrap_or(attempts + 1);
        let _: Result<i64, _> = redis::cmd("EXPIRE")
            .arg(&attempts_key)
            .arg(FORGOT_OTP_TTL_SECS)
            .query_async(conn)
            .await;
        if new_attempts >= FORGOT_OTP_MAX_ATTEMPTS {
            let _: Result<i64, _> = redis::cmd("DEL").arg(&otp_key).query_async(conn).await;
            return Err(AppError::TooManyRequests(
                "Bạn đã nhập sai mã OTP quá nhiều lần. Vui lòng yêu cầu gửi lại mã mới."
                    .to_string(),
            ));
        }
        return Err(AppError::Unauthorized(
            "Mã OTP không chính xác hoặc đã hết hạn.".to_string(),
        ));
    }

    let _: Result<i64, _> = redis::cmd("DEL")
        .arg(&otp_key)
        .arg(&attempts_key)
        .query_async(conn)
        .await;
    Ok(())
}

fn generate_six_digit_otp() -> String {
    use argon2::password_hash::rand_core::RngCore;
    let code = (OsRng.next_u32() % 900_000) + 100_000;
    code.to_string()
}

async fn send_forgot_password_otp_email(
    config: &crate::config::AppConfig,
    to_email: &str,
    otp_code: &str,
) -> Result<(), String> {
    use lettre::{
        AsyncSmtpTransport, AsyncTransport, Message, Tokio1Executor, message::Mailbox,
        transport::smtp::authentication::Credentials,
    };

    if config.smtp_user.trim().is_empty() || config.smtp_pass.trim().is_empty() {
        return Err("SMTP_USER or SMTP_PASS is not configured".to_string());
    }

    let from_mailbox: Mailbox = format!("{} <{}>", config.smtp_from_name, config.smtp_user)
        .parse()
        .map_err(|err| format!("Invalid SMTP from address: {err}"))?;
    let to_mailbox: Mailbox = to_email
        .parse()
        .map_err(|err| format!("Invalid recipient email address: {err}"))?;

    let body = format!(
        "Xin chào,\n\n\
        Chúng tôi đã nhận được yêu cầu đặt lại mật khẩu cho tài khoản Meyin của bạn.\n\n\
        Mã xác nhận OTP của bạn là: {otp_code}\n\n\
        Mã này có hiệu lực trong vòng 10 phút.\n\
        Vui lòng KHÔNG chia sẻ mã này cho bất kỳ ai để đảm bảo an toàn cho tài khoản của bạn.\n\n\
        Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này.\n\n\
        Trân trọng,\n\
        Đội ngũ Meyin"
    );

    let email = Message::builder()
        .from(from_mailbox)
        .to(to_mailbox)
        .subject("[Meyin] Mã xác nhận đặt lại mật khẩu của bạn")
        .body(body)
        .map_err(|err| format!("Failed to build email message: {err}"))?;

    let creds = Credentials::new(config.smtp_user.clone(), config.smtp_pass.clone());
    let mailer = AsyncSmtpTransport::<Tokio1Executor>::starttls_relay(&config.smtp_host)
        .map_err(|err| format!("Failed to initialize SMTP relay: {err}"))?
        .port(config.smtp_port)
        .credentials(creds)
        .build();

    mailer
        .send(email)
        .await
        .map_err(|err| format!("SMTP send failed: {err}"))?;

    Ok(())
}

pub async fn forgot_password_request(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<ForgotPasswordRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ForgotPasswordResponse>>)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_pw:dev:{}", verified_device.device_id),
        5,
        600,
        "Bạn đã yêu cầu đặt lại mật khẩu quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:forgot_pw:ip:{client_ip}"),
            10,
            600,
            "Quá nhiều yêu cầu đặt lại mật khẩu từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let email = normalize_forgot_email(&payload.email)?;
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_pw:email:{email}"),
        3,
        600,
        "Mã OTP đã được gửi gần đây. Vui lòng kiểm tra hộp thư hoặc thử lại sau vài phút.",
    )
    .await?;

    let user_row = sqlx::query("SELECT id FROM users WHERE LOWER(email) = $1 LIMIT 1")
        .bind(&email)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    if user_row.is_none() {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(ForgotPasswordResponse {
                message: "Nếu email tồn tại trong hệ thống, mã xác nhận OTP đã được gửi."
                    .to_string(),
            })),
        ));
    }

    let otp_code = generate_six_digit_otp();
    let redis_key = format!("forgot_otp:{email}");
    let attempts_key = format!("forgot_otp_attempts:{email}");
    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    let _: String = redis::cmd("SET")
        .arg(&redis_key)
        .arg(&otp_code)
        .arg("EX")
        .arg(FORGOT_OTP_TTL_SECS)
        .query_async(&mut conn)
        .await?;
    let _: Result<i64, _> = redis::cmd("DEL")
        .arg(&attempts_key)
        .query_async(&mut conn)
        .await;

    if let Err(err) = send_forgot_password_otp_email(&state.config, &email, &otp_code).await {
        tracing::error!(email = %email, error = %err, "Failed to send forgot-password OTP email");
        return Err(AppError::Internal(
            "Không thể gửi email xác nhận lúc này. Vui lòng thử lại sau.".to_string(),
        ));
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ForgotPasswordResponse {
            message: "Mã xác nhận OTP đã được gửi đến email của bạn.".to_string(),
        })),
    ))
}

/// POST /api/v1/auth/forgot-password/verify-otp
pub async fn forgot_password_verify_otp(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<ForgotPasswordVerifyOtpRequest>,
) -> AppResult<(
    StatusCode,
    Json<ApiResponse<ForgotPasswordVerifyOtpResponse>>,
)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_verify:dev:{}", verified_device.device_id),
        10,
        600,
        "Bạn đã xác thực OTP quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:forgot_verify:ip:{client_ip}"),
            20,
            600,
            "Quá nhiều lần xác thực OTP từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let email = normalize_forgot_email(&payload.email)?;
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_verify:email:{email}"),
        5,
        600,
        "Bạn đã nhập sai OTP quá nhiều lần cho email này. Vui lòng thử lại sau.",
    )
    .await?;

    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    consume_forgot_otp(&mut conn, &email, &payload.otp_code).await?;

    let reset_token = generate_reset_token_secret();
    let token_hash = hex::encode(Sha256::digest(reset_token.as_bytes()));
    let reset_key = format!("forgot_reset:{email}");
    let _: String = redis::cmd("SET")
        .arg(&reset_key)
        .arg(&token_hash)
        .arg("EX")
        .arg(FORGOT_OTP_TTL_SECS)
        .query_async(&mut conn)
        .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ForgotPasswordVerifyOtpResponse {
            verified: true,
            reset_token,
            message: "Xác thực OTP thành công. Bạn có thể đặt lại mật khẩu mới.".to_string(),
        })),
    ))
}

/// POST /api/v1/auth/forgot-password/reset & /api/v1/auth/forgot-password/confirm
pub async fn forgot_password_reset(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<ForgotPasswordResetRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ForgotPasswordResetResponse>>)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_reset:dev:{}", verified_device.device_id),
        10,
        600,
        "Bạn đã đặt lại mật khẩu quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:forgot_reset:ip:{client_ip}"),
            20,
            600,
            "Quá nhiều yêu cầu đặt lại mật khẩu từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let email = normalize_forgot_email(&payload.email)?;
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:forgot_reset:email:{email}"),
        5,
        600,
        "Quá nhiều yêu cầu đặt lại mật khẩu cho email này. Vui lòng thử lại sau.",
    )
    .await?;
    validate_password(&payload.new_password)?;

    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await?;

    if let Some(raw_reset_token) = payload
        .reset_token
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        let provided_hash = hex::encode(Sha256::digest(raw_reset_token.as_bytes()));
        let reset_key = format!("forgot_reset:{email}");
        let stored_hash: Option<String> = refresh_consume_script()
            .key(&reset_key)
            .arg(&provided_hash)
            .invoke_async(&mut conn)
            .await?;
        let Some(expected_hash) = stored_hash else {
            return Err(AppError::Unauthorized(
                "Phiên đặt lại mật khẩu đã hết hạn hoặc không hợp lệ.".to_string(),
            ));
        };
        if !constant_time_hex_eq(&expected_hash, &provided_hash) {
            return Err(AppError::Unauthorized(
                "Token đặt lại mật khẩu không hợp lệ.".to_string(),
            ));
        }
    } else if let Some(otp_code) = payload
        .otp_code
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        consume_forgot_otp(&mut conn, &email, otp_code).await?;
    } else {
        return Err(AppError::BadRequest(
            "Vui lòng cung cấp reset_token hoặc mã OTP để đặt lại mật khẩu.".to_string(),
        ));
    }

    let user_id: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM users WHERE LOWER(email) = $1 LIMIT 1")
            .bind(&email)
            .fetch_optional(&state.db.pg_pool)
            .await?;
    let Some(user_id) = user_id else {
        return Err(AppError::NotFound(
            "Không tìm thấy tài khoản gắn với email này.".to_string(),
        ));
    };

    let new_hash = hash_password_argon2id(payload.new_password).await?;
    sqlx::query("UPDATE users SET password_hash = $1, last_seen_at = NOW() WHERE id = $2")
        .bind(&new_hash)
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await?;

    revoke_all_user_sessions_and_tokens(&state, user_id).await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ForgotPasswordResetResponse {
            reset: true,
            message: "Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại bằng mật khẩu mới."
                .to_string(),
        })),
    ))
}

/// Checks the 3-account-per-device limit and records `(device_id, user_id)` when `user_id` is provided.
/// Re-authenticating an account already stored on `device_id` only updates `last_login_at`.
pub(crate) async fn enforce_and_record_device_account(
    pool: &sqlx::PgPool,
    device_id: &str,
    user_id: Option<Uuid>,
) -> AppResult<()> {
    let mut tx = pool.begin().await?;
    enforce_and_record_device_account_tx(&mut tx, device_id, user_id).await?;
    tx.commit().await?;
    Ok(())
}

/// Transaction-scoped variant: acquires `pg_advisory_xact_lock(hashtext(device_id))` on `tx`,
/// checks the 3-account limit and records the binding. The advisory lock is held until the
/// caller commits/rolls back `tx`, so any further writes on `tx` (e.g. `INSERT INTO users`)
/// are serialized with the limit check (no TOCTOU between check and insert).
pub(crate) async fn enforce_and_record_device_account_tx(
    tx: &mut sqlx::Transaction<'_, sqlx::Postgres>,
    device_id: &str,
    user_id: Option<Uuid>,
) -> AppResult<()> {
    let clean_device_id = device_id.trim();
    if clean_device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }

    // Serialize concurrent logins/registrations on the same device_id
    let _ = sqlx::query("SELECT pg_advisory_xact_lock(hashtext($1))")
        .bind(clean_device_id)
        .execute(&mut **tx)
        .await?;

    if let Some(uid) = user_id {
        let already_linked: Option<i32> = sqlx::query_scalar(
            "SELECT 1 FROM device_accounts WHERE device_id = $1 AND user_id = $2",
        )
        .bind(clean_device_id)
        .bind(uid)
        .fetch_optional(&mut **tx)
        .await?;

        if already_linked.is_some() {
            sqlx::query(
                "UPDATE device_accounts SET last_login_at = NOW() \
                 WHERE device_id = $1 AND user_id = $2",
            )
            .bind(clean_device_id)
            .bind(uid)
            .execute(&mut **tx)
            .await?;
            return Ok(());
        }
    }

    let linked_count: i64 =
        sqlx::query_scalar("SELECT COUNT(*)::BIGINT FROM device_accounts WHERE device_id = $1")
            .bind(clean_device_id)
            .fetch_one(&mut **tx)
            .await?;

    if linked_count >= MAX_ACCOUNTS_PER_DEVICE {
        return Err(AppError::Forbidden(
            DEVICE_ACCOUNT_LIMIT_MESSAGE.to_string(),
        ));
    }

    if let Some(uid) = user_id {
        sqlx::query(
            "INSERT INTO device_accounts (device_id, user_id, last_login_at) \
             VALUES ($1, $2, NOW()) \
             ON CONFLICT (device_id, user_id) DO UPDATE SET last_login_at = NOW()",
        )
        .bind(clean_device_id)
        .bind(uid)
        .execute(&mut **tx)
        .await?;
    }

    Ok(())
}

async fn delete_device_account_binding(
    state: &AppState,
    device_id: &str,
    target_user_id: Uuid,
) -> AppResult<bool> {
    let res = sqlx::query("DELETE FROM device_accounts WHERE device_id = $1 AND user_id = $2")
        .bind(device_id)
        .bind(target_user_id)
        .execute(&state.db.pg_pool)
        .await?;

    let removed = res.rows_affected() > 0;

    let session_jtis: Vec<Uuid> = sqlx::query_scalar(
        "DELETE FROM user_sessions WHERE user_id = $1 AND device_id = $2 RETURNING jti",
    )
    .bind(target_user_id)
    .bind(device_id)
    .fetch_all(&state.db.pg_pool)
    .await
    .unwrap_or_default();

    if !session_jtis.is_empty()
        && let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
        {
            for jti in session_jtis {
                let redis_key = format!("refresh:{target_user_id}:{jti}");
                let _: Result<i64, _> = redis::cmd("DEL")
                    .arg(&redis_key)
                    .query_async(&mut conn)
                    .await;
            }
        }

    Ok(removed)
}

/// GET /api/v1/auth/device-accounts (JWT protected)
/// Lists accounts currently stored on the authenticated device (max 3).
pub async fn list_device_accounts(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<DeviceAccountDto>>>)> {
    let rows = sqlx::query(
        "SELECT da.device_id, da.user_id, da.last_login_at, \
                COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, \
                u.display_name, u.avatar_url \
         FROM device_accounts da \
         INNER JOIN users u ON u.id = da.user_id \
         WHERE da.device_id = $1 \
         ORDER BY da.last_login_at DESC",
    )
    .bind(&auth.device_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut accounts = Vec::with_capacity(rows.len());
    for row in rows {
        accounts.push(DeviceAccountDto {
            device_id: row.try_get("device_id")?,
            user_id: row.try_get("user_id")?,
            username: row.try_get("public_handle")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url").ok().flatten(),
            last_login_at: row.try_get("last_login_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(accounts))))
}

/// DELETE /api/v1/auth/device-accounts (JWT protected)
/// Unlinks the currently authenticated account from this device.
pub async fn remove_my_device_account(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<RemoveDeviceAccountResponse>>)> {
    let removed = delete_device_account_binding(&state, &auth.device_id, auth.user_id).await?;
    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(RemoveDeviceAccountResponse {
            removed,
            device_id: auth.device_id,
            user_id: auth.user_id,
        })),
    ))
}

/// DELETE /api/v1/auth/device-accounts/{user_id} (JWT protected)
/// Unlinks a stored account from this device so another account can sign in.
pub async fn remove_device_account_by_id(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(target_user_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<RemoveDeviceAccountResponse>>)> {
    let removed = delete_device_account_binding(&state, &auth.device_id, target_user_id).await?;
    if !removed {
        return Err(AppError::NotFound(
            "Tài khoản này không được lưu trên thiết bị hiện tại.".to_string(),
        ));
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(RemoveDeviceAccountResponse {
            removed,
            device_id: auth.device_id,
            user_id: target_user_id,
        })),
    ))
}

/// POST /api/v1/auth/device-accounts/remove (Zero-Trust protected)
/// Allows unlinking an existing stored account from this physical device when blocked at the 3-account cap.
pub async fn unlink_device_account(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<RemoveDeviceAccountRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<RemoveDeviceAccountResponse>>)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:unlink_dev_acc:dev:{}", verified_device.device_id),
        5,
        600,
        "Bạn đã thử gỡ tài khoản khỏi thiết bị quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:unlink_dev_acc:ip:{client_ip}"),
            10,
            600,
            "Quá nhiều yêu cầu gỡ tài khoản từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let password = payload
        .password
        .as_deref()
        .filter(|p| !p.is_empty())
        .ok_or_else(|| {
            AppError::BadRequest(
                "Vui lòng nhập mật khẩu để xác nhận gỡ tài khoản khỏi thiết bị.".to_string(),
            )
        })?
        .to_string();

    let user_row = if let Some(uid) = payload.user_id {
        sqlx::query("SELECT id, password_hash FROM users WHERE id = $1 LIMIT 1")
            .bind(uid)
            .fetch_optional(&state.db.pg_pool)
            .await?
    } else if let Some(raw_username) = payload
        .username
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        let clean = raw_username.trim_start_matches('@').to_lowercase();
        sqlx::query(
            "SELECT id, password_hash FROM users \
             WHERE LOWER(COALESCE(login_username, username)) = $1 \
                OR LOWER(COALESCE(handle, username)) = $1 \
             LIMIT 1",
        )
        .bind(&clean)
        .fetch_optional(&state.db.pg_pool)
        .await?
    } else {
        return Err(AppError::BadRequest(
            "Cần cung cấp user_id hoặc username để gỡ khỏi thiết bị.".to_string(),
        ));
    };

    let Some(user_row) = user_row else {
        return Err(AppError::NotFound(
            "Không tìm thấy tài khoản cần gỡ.".to_string(),
        ));
    };

    let target_user_id: Uuid = user_row.try_get("id")?;
    let stored_hash: String = user_row.try_get("password_hash")?;
    let valid_password = verify_password_argon2(password, stored_hash).await?;
    if !valid_password {
        return Err(AppError::Unauthorized(
            "Mật khẩu xác nhận không chính xác.".to_string(),
        ));
    }

    let removed =
        delete_device_account_binding(&state, &verified_device.device_id, target_user_id).await?;
    if !removed {
        return Err(AppError::NotFound(
            "Tài khoản này không được lưu trên thiết bị hiện tại.".to_string(),
        ));
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(RemoveDeviceAccountResponse {
            removed,
            device_id: verified_device.device_id,
            user_id: target_user_id,
        })),
    ))
}

#[derive(Debug, Deserialize)]
pub struct SubmitAppealRequest {
    pub username: String,
    pub password: String,
    pub reason: String,
}

#[derive(Debug, Serialize)]
pub struct SubmitAppealResponse {
    pub appeal_id: Uuid,
    pub status: String,
    pub appeal_deadline: DateTime<Utc>,
}

/// `POST /api/v1/auth/appeal`:
/// Cho phép tài khoản đang bị khóa `LOCKED_VIOLATION` gửi đơn khiếu nại trong thời hạn 7 ngày.
pub async fn submit_appeal(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<SubmitAppealRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<SubmitAppealResponse>>)> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:appeal:dev:{}", verified_device.device_id),
        5,
        900,
        "Bạn đã gửi đơn khiếu nại quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:appeal:ip:{client_ip}"),
            10,
            900,
            "Quá nhiều yêu cầu khiếu nại từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }

    let login_username = payload.username.trim().to_ascii_lowercase();
    if !login_username.is_empty() {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:appeal:user:{login_username}"),
            5,
            900,
            "Quá nhiều yêu cầu khiếu nại cho tài khoản này. Vui lòng thử lại sau.",
        )
        .await?;
    }
    let appeal_reason = payload.reason.trim().to_string();
    if login_username.is_empty() || payload.password.is_empty() {
        return Err(AppError::BadRequest(
            "Vui lòng nhập tên đăng nhập và mật khẩu".to_string(),
        ));
    }
    if appeal_reason.len() < 10 {
        return Err(AppError::BadRequest(
            "Lý do khiếu nại phải có ít nhất 10 ký tự".to_string(),
        ));
    }
    if appeal_reason.chars().count() > 2000 {
        return Err(AppError::BadRequest(
            "Lý do khiếu nại tối đa 2000 ký tự".to_string(),
        ));
    }

    let user_row = sqlx::query(
        "SELECT id, password_hash, account_status, locked_at \
         FROM users \
         WHERE LOWER(COALESCE(login_username, username)) = $1 \
         LIMIT 1",
    )
    .bind(&login_username)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Invalid username or password".to_string()))?;

    let user_id: Uuid = user_row.try_get("id")?;
    let stored_hash: String = user_row.try_get("password_hash")?;
    let account_status: String = user_row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let locked_at: Option<DateTime<Utc>> = user_row.try_get("locked_at").ok().flatten();

    if !verify_password_argon2(payload.password, stored_hash).await? {
        return Err(AppError::Unauthorized(
            "Invalid username or password".to_string(),
        ));
    }

    if !account_status.eq_ignore_ascii_case("locked_violation") {
        return Err(AppError::BadRequest(
            "Tài khoản hiện không ở trạng thái khóa do vi phạm.".to_string(),
        ));
    }

    let effective_locked_at = locked_at.unwrap_or_else(Utc::now);
    let appeal_deadline = effective_locked_at + chrono::Duration::days(7);
    if Utc::now() > appeal_deadline {
        return Err(AppError::Forbidden(
            "Đã quá thời hạn 7 ngày gửi đơn khiếu nại.".to_string(),
        ));
    }

    let appeal_id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO account_appeals (id, user_id, reason, status) \
         VALUES ($1, $2, $3, 'PENDING')",
    )
    .bind(appeal_id)
    .bind(user_id)
    .bind(&appeal_reason)
    .execute(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(SubmitAppealResponse {
            appeal_id,
            status: "PENDING".to_string(),
            appeal_deadline,
        })),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::Duration;

    #[test]
    fn check_temp_lock_response_blocks_active_lock_and_allows_expired_or_absent() {
        let now = Utc::now();
        assert!(check_temp_lock_response(None, now).is_none());
        assert!(check_temp_lock_response(Some(now - Duration::seconds(1)), now).is_none());
        assert!(check_temp_lock_response(Some(now), now).is_none());

        let active_resp = check_temp_lock_response(Some(now + Duration::hours(12)), now)
            .expect("active temp lock must return 423 Locked");
        assert_eq!(active_resp.status(), StatusCode::LOCKED);
    }

    #[test]
    fn normalize_forgot_email_validates_and_lowercases() {
        assert_eq!(
            normalize_forgot_email("  User@Example.COM ")
                .ok()
                .as_deref(),
            Some("user@example.com")
        );
        assert!(normalize_forgot_email("invalid-email").is_err());
        assert!(normalize_forgot_email("   ").is_err());
    }
}
