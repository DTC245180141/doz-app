use std::net::SocketAddr;

use argon2::password_hash::rand_core::{OsRng, RngCore};
use axum::{
    extract::{ConnectInfo, Extension, Path, State},
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    Json,
};
use base64::{engine::general_purpose::STANDARD as BASE64_STANDARD, Engine};
use p256::{
    ecdsa::{signature::Verifier, DerSignature, VerifyingKey},
    pkcs8::DecodePublicKey,
};
use shared_types::{
    ApiResponse, AuthResponse, BiometricChallengeResponse, BiometricDeleteResponse,
    BiometricLoginRequest, BiometricRegisterRequest, BiometricRegisterResponse,
    BiometricResetPasswordRequest, BiometricResetPasswordResponse,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        auth::{
            check_temp_lock_response, hash_password_argon2id, revoke_all_user_sessions_and_tokens,
            row_to_user_profile, store_refresh_token_hash, validate_password,
            validate_public_key_x25519, verify_gate_for_device,
        },
        telemetry::{
            extract_client_ip, record_audit_log, resolve_device_model, upsert_device_activity,
            upsert_user_session,
        },
    },
    jwt::issue_auth_tokens,
    middleware::{
        app_version::detect_client_platform, jwt_auth::AuthenticatedUser,
        zero_trust::VerifiedDevice,
    },
    state::AppState,
};

fn decode_spki_verifying_key(public_key_spki_b64: &str) -> AppResult<VerifyingKey> {
    let spki_bytes = BASE64_STANDARD
        .decode(public_key_spki_b64.trim())
        .map_err(|_| AppError::BadRequest("public_key_spki must be valid base64".to_string()))?;
    VerifyingKey::from_public_key_der(&spki_bytes).map_err(|_| {
        AppError::BadRequest("public_key_spki must be a valid ECDSA P-256 SPKI key".to_string())
    })
}

fn verify_p256_signature(
    public_key_spki_b64: &str,
    challenge_b64: &str,
    signature_b64: &str,
) -> AppResult<()> {
    let verifying_key = decode_spki_verifying_key(public_key_spki_b64)?;
    let challenge_bytes = BASE64_STANDARD
        .decode(challenge_b64.trim())
        .map_err(|_| AppError::Internal("Stored challenge is invalid base64".to_string()))?;
    let sig_bytes = BASE64_STANDARD
        .decode(signature_b64.trim())
        .map_err(|_| AppError::BadRequest("signature must be valid base64".to_string()))?;
    let signature = DerSignature::from_bytes(&sig_bytes)
        .map_err(|_| AppError::Unauthorized("Malformed ECDSA DER signature".to_string()))?;

    verifying_key
        .verify(&challenge_bytes, &signature)
        .map_err(|_| AppError::Unauthorized("Xác thực chữ ký sinh trắc học thất bại.".to_string()))
}

async fn consume_auth_challenge(state: &AppState, challenge_id: Uuid) -> AppResult<String> {
    let row = sqlx::query(
        "DELETE FROM auth_challenges \
         WHERE id = $1 AND expires_at > NOW() \
         RETURNING challenge_bytes",
    )
    .bind(challenge_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::Unauthorized(
            "Thử thách xác thực đã hết hạn hoặc đã được sử dụng.".to_string(),
        ));
    };

    let challenge_bytes: String = row.try_get("challenge_bytes")?;
    Ok(challenge_bytes)
}

/// `POST /api/v1/auth/biometric/register` (JWT protected)
pub async fn register_biometric_key(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Extension(verified_device): Extension<VerifiedDevice>,
    Json(payload): Json<BiometricRegisterRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<BiometricRegisterResponse>>)> {
    let device_id = payload.device_id.trim();
    if device_id.is_empty() || device_id.len() > 128 {
        return Err(AppError::BadRequest(
            "device_id must be between 1 and 128 characters".to_string(),
        ));
    }
    if device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: device_id does not match verified device".to_string(),
        ));
    }

    let device_name: String = payload.device_name.trim().chars().take(100).collect();
    if device_name.is_empty() {
        return Err(AppError::BadRequest("device_name is required".to_string()));
    }

    let spki_b64 = payload.public_key_spki.trim();
    let _ = decode_spki_verifying_key(spki_b64)?;

    sqlx::query(
        "INSERT INTO user_biometric_keys (user_id, device_id, device_name, public_key_spki, last_used_at) \
         VALUES ($1, $2, $3, $4, NOW()) \
         ON CONFLICT (user_id, device_id) \
         DO UPDATE SET device_name = EXCLUDED.device_name, \
                       public_key_spki = EXCLUDED.public_key_spki, \
                       last_used_at = NOW()",
    )
    .bind(auth.user_id)
    .bind(device_id)
    .bind(&device_name)
    .bind(spki_b64)
    .execute(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BiometricRegisterResponse {
            registered: true,
            device_id: device_id.to_string(),
        })),
    ))
}

/// `DELETE /api/v1/auth/biometric/{device_id}` (JWT protected)
pub async fn delete_biometric_key(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(device_id): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<BiometricDeleteResponse>>)> {
    let clean_device_id = device_id.trim().to_string();
    if clean_device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }

    let res = sqlx::query("DELETE FROM user_biometric_keys WHERE user_id = $1 AND device_id = $2")
        .bind(auth.user_id)
        .bind(&clean_device_id)
        .execute(&state.db.pg_pool)
        .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BiometricDeleteResponse {
            deleted: res.rows_affected() > 0,
            device_id: clean_device_id,
        })),
    ))
}

/// `POST /api/v1/auth/biometric/challenge` (Public - Zero-Trust signed)
pub async fn create_biometric_challenge(
    State(state): State<AppState>,
) -> AppResult<(StatusCode, Json<ApiResponse<BiometricChallengeResponse>>)> {
    let mut raw = [0_u8; 32];
    OsRng.fill_bytes(&mut raw);
    let challenge_b64 = BASE64_STANDARD.encode(raw);
    let challenge_id = Uuid::now_v7();

    // Clean up expired challenges opportunistically
    let _ = sqlx::query("DELETE FROM auth_challenges WHERE expires_at <= NOW()")
        .execute(&state.db.pg_pool)
        .await;

    sqlx::query(
        "INSERT INTO auth_challenges (id, challenge_bytes, expires_at) \
         VALUES ($1, $2, NOW() + INTERVAL '60 seconds')",
    )
    .bind(challenge_id)
    .bind(&challenge_b64)
    .execute(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BiometricChallengeResponse {
            challenge_id,
            challenge: challenge_b64,
        })),
    ))
}

/// `POST /api/v1/auth/biometric/login` (Public - Zero-Trust + Gate Token)
pub async fn biometric_login(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<BiometricLoginRequest>,
) -> AppResult<Response> {
    let gate_claims = verify_gate_for_device(&headers, &state.config.jwt_secret, &verified_device)?;

    let username = payload.username.trim();
    let device_id = payload.device_id.trim();
    if username.is_empty() || device_id.is_empty() {
        return Err(AppError::BadRequest(
            "username and device_id are required".to_string(),
        ));
    }
    if device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: device_id does not match verified device".to_string(),
        ));
    }

    if let Some(ref pk) = payload.public_key_x25519 {
        validate_public_key_x25519(pk)?;
    }

    // Consume single-use challenge immediately
    let challenge_b64 = consume_auth_challenge(&state, payload.challenge_id).await?;

    let row = sqlx::query(
        "SELECT u.id AS user_id, u.public_key_x25519, u.account_status, u.locked_at, u.temp_locked_until, k.public_key_spki \
         FROM users u \
         INNER JOIN user_biometric_keys k ON k.user_id = u.id \
         WHERE (LOWER(COALESCE(u.login_username, u.username)) = LOWER($1) OR LOWER(u.username) = LOWER($1)) \
           AND k.device_id = $2 \
         LIMIT 1",
    )
    .bind(username)
    .bind(device_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::Unauthorized(
            "Thiết bị chưa đăng ký khóa sinh trắc học cho tài khoản này.".to_string(),
        ));
    };

    let user_id: Uuid = row.try_get("user_id")?;
    let current_x25519: String = row.try_get("public_key_x25519")?;
    let account_status: String = row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let locked_at: Option<chrono::DateTime<chrono::Utc>> = row.try_get("locked_at").ok().flatten();
    let temp_locked_until: Option<chrono::DateTime<chrono::Utc>> =
        row.try_get("temp_locked_until").ok().flatten();
    let public_key_spki: String = row.try_get("public_key_spki")?;

    verify_p256_signature(&public_key_spki, &challenge_b64, &payload.signature)?;

    // Enforce device/user ban check identically to password login
    let is_banned: bool = sqlx::query_scalar(
        "SELECT EXISTS( \
             SELECT 1 FROM user_devices \
             WHERE is_banned = TRUE AND (device_id = $1 OR user_id = $2) \
         )",
    )
    .bind(&verified_device.device_id)
    .bind(user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if is_banned {
        return Ok((
            StatusCode::FORBIDDEN,
            Json(serde_json::json!({ "error": "DEVICE_BANNED" })),
        )
            .into_response());
    }

    crate::handlers::auth::enforce_and_record_device_account(
        &state.db.pg_pool,
        &verified_device.device_id,
        Some(user_id),
    )
    .await?;

    if let Some(resp) = check_temp_lock_response(temp_locked_until, chrono::Utc::now()) {
        return Ok(resp);
    }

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
        if expires <= chrono::Utc::now() {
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

    let _ = sqlx::query(
        "UPDATE user_biometric_keys SET last_used_at = NOW() WHERE user_id = $1 AND device_id = $2",
    )
    .bind(user_id)
    .bind(device_id)
    .execute(&state.db.pg_pool)
    .await;

    let updated_row = match payload.public_key_x25519.as_deref().map(str::trim) {
        Some(new_pk) if !new_pk.is_empty() && new_pk != current_x25519 => {
            sqlx::query(
                "UPDATE users \
                 SET public_key_x25519 = $1, access_key_id = $2, last_seen_at = NOW(), \
                     last_active_at = CASE WHEN account_status = 'active' THEN NOW() ELSE last_active_at END \
                 WHERE id = $3 \
                 RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, last_seen_at, created_at",
            )
            .bind(new_pk)
            .bind(gate_claims.sub)
            .bind(user_id)
            .fetch_one(&state.db.pg_pool)
            .await?
        }
        _ => {
            sqlx::query(
                "UPDATE users \
                 SET last_seen_at = NOW(), \
                     last_active_at = CASE WHEN account_status = 'active' THEN NOW() ELSE last_active_at END \
                 WHERE id = $1 \
                 RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, last_seen_at, created_at",
            )
            .bind(user_id)
            .fetch_one(&state.db.pg_pool)
            .await?
        }
    };

    let user = row_to_user_profile(&updated_row)?;
    let tokens = issue_auth_tokens(
        &state.config.jwt_secret,
        user.id,
        gate_claims.sub,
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

    crate::handlers::auth::activate_single_device_session(
        &state,
        user.id,
        &verified_device.device_id,
        &device_model,
    )
    .await;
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

    record_audit_log(
        &state,
        Some(user.id),
        Some(&verified_device.device_id),
        "BIOMETRIC_LOGIN",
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
            sensitive_change_locked_until: None,
        })),
    )
        .into_response())
}

/// `POST /api/v1/auth/biometric/reset-password` (Public - Zero-Trust signed)
pub async fn biometric_reset_password(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    Json(payload): Json<BiometricResetPasswordRequest>,
) -> AppResult<(
    StatusCode,
    Json<ApiResponse<BiometricResetPasswordResponse>>,
)> {
    let username = payload.username.trim();
    let device_id = payload.device_id.trim();
    if username.is_empty() || device_id.is_empty() {
        return Err(AppError::BadRequest(
            "username and device_id are required".to_string(),
        ));
    }
    if device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: device_id does not match verified device".to_string(),
        ));
    }
    validate_password(&payload.new_password)?;

    let challenge_b64 = consume_auth_challenge(&state, payload.challenge_id).await?;

    let row = sqlx::query(
        "SELECT u.id AS user_id, k.public_key_spki \
         FROM users u \
         INNER JOIN user_biometric_keys k ON k.user_id = u.id \
         WHERE (LOWER(COALESCE(u.login_username, u.username)) = LOWER($1) OR LOWER(u.username) = LOWER($1)) \
           AND k.device_id = $2 \
         LIMIT 1",
    )
    .bind(username)
    .bind(device_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::Unauthorized(
            "Thiết bị chưa đăng ký khóa sinh trắc học cho tài khoản này.".to_string(),
        ));
    };

    let user_id: Uuid = row.try_get("user_id")?;
    let public_key_spki: String = row.try_get("public_key_spki")?;

    verify_p256_signature(&public_key_spki, &challenge_b64, &payload.signature)?;

    let new_hash = hash_password_argon2id(payload.new_password).await?;

    sqlx::query("UPDATE users SET password_hash = $1 WHERE id = $2")
        .bind(&new_hash)
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await?;

    revoke_all_user_sessions_and_tokens(&state, user_id).await;

    let _ = sqlx::query(
        "UPDATE user_biometric_keys SET last_used_at = NOW() WHERE user_id = $1 AND device_id = $2",
    )
    .bind(user_id)
    .bind(device_id)
    .execute(&state.db.pg_pool)
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BiometricResetPasswordResponse {
            updated: true,
            message: "Đặt lại mật khẩu bằng sinh trắc học thành công.".to_string(),
        })),
    ))
}
