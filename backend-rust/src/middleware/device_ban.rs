use std::{
    net::SocketAddr,
    sync::atomic::Ordering,
};

use axum::{
    extract::{ConnectInfo, Request, State},
    http::StatusCode,
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use serde_json::json;
use uuid::Uuid;

use crate::{
    error::AppError,
    handlers::telemetry::extract_client_ip,
    jwt::{extract_bearer_token, extract_query_param, verify_access_token},
    middleware::{jwt_auth::AuthenticatedUser, zero_trust::VerifiedDevice},
    state::AppState,
};

/// Middleware kiểm tra:
/// 1. Chế độ bảo trì toàn hệ thống (`maintenance_mode`).
/// 2. Địa chỉ IP Cloudflare bị chặn (`banned_ips` / Redis `banned_ip:{ip}`).
/// 3. Trạng thái cấm (`is_banned = true`) của `user_devices` hoặc `users`.
pub async fn require_unbanned_device(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> Response {
    // 0. Kiểm tra chế độ bảo trì toàn hệ thống
    if state.maintenance_mode.load(Ordering::Relaxed) {
        let info = state.maintenance_info.read().await.clone();
        return (
            StatusCode::SERVICE_UNAVAILABLE,
            Json(json!({
                "success": false,
                "data": null,
                "error_code": "ERR_MAINTENANCE_MODE",
                "code": "MAINTENANCE",
                "title": info.title,
                "message": info.message,
                "eta": info.eta
            })),
        )
            .into_response();
    }

    // 1. Kiểm tra IP Cloudflare bị chặn (ưu tiên cache Redis)
    let connect_info = request.extensions().get::<ConnectInfo<SocketAddr>>();
    let client_ip = extract_client_ip(request.headers(), connect_info);
    if !client_ip.is_empty() && client_ip != "unknown" {
        let mut ip_banned = false;
        let mut ip_cache_hit = false;
        let ip_cache_key = format!("ip_ban_cache:{client_ip}");
        if let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
            && let Ok(vals) = redis::cmd("MGET")
                .arg(format!("banned_ip:{client_ip}"))
                .arg(&ip_cache_key)
                .query_async::<Vec<Option<String>>>(&mut conn)
                .await
        {
            if vals.first().and_then(|v| v.as_ref()).is_some() {
                ip_banned = true;
                ip_cache_hit = true;
            } else if let Some(cached) = vals.get(1).and_then(|v| v.as_deref()) {
                ip_banned = cached == "1";
                ip_cache_hit = true;
            }
        }
        if !ip_cache_hit
            && let Ok(exists_pg) = sqlx::query_scalar::<_, bool>(
                "SELECT EXISTS(SELECT 1 FROM banned_ips WHERE ip_address = $1)",
            )
            .bind(&client_ip)
            .fetch_one(&state.db.pg_pool)
            .await
        {
            ip_banned = exists_pg;
            if let Ok(mut conn) = state
                .db
                .redis_client
                .get_multiplexed_async_connection()
                .await
            {
                let _: Result<String, _> = redis::cmd("SET")
                    .arg(&ip_cache_key)
                    .arg(if exists_pg { "1" } else { "0" })
                    .arg("EX")
                    .arg(60)
                    .query_async(&mut conn)
                    .await;
            }
        }
        if ip_banned {
            tracing::warn!(ip = %client_ip, path = %request.uri().path(), "Rejected request from banned IP");
            return (
                StatusCode::FORBIDDEN,
                Json(json!({ "error": "IP_BANNED", "message": "Địa chỉ IP đã bị chặn bởi quản trị viên." })),
            )
                .into_response();
        }
    }

    // 2. Lấy device_id đã xác thực từ middleware Zero-Trust (hoặc fallback từ header)
    let device_id: Option<String> = request
        .extensions()
        .get::<VerifiedDevice>()
        .map(|dev| dev.device_id.clone())
        .or_else(|| {
            request
                .headers()
                .get("x-device-id")
                .and_then(|v| v.to_str().ok())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
        });

    // 3. Lấy user_id nếu request có mang Bearer Access Token hợp lệ hoặc đã qua require_jwt_auth
    let is_ws_path = matches!(request.uri().path(), "/api/v1/ws" | "/api/v1/ws/chat");
    let user_id: Option<Uuid> = request
        .extensions()
        .get::<AuthenticatedUser>()
        .map(|auth| auth.user_id)
        .or_else(|| {
            let token = extract_bearer_token(request.headers())
                .map(ToString::to_string)
                .ok()
                .or_else(|| {
                    if is_ws_path {
                        extract_query_param(request.uri(), "token")
                            .or_else(|| extract_query_param(request.uri(), "access_token"))
                    } else {
                        None
                    }
                })?;
            let claims = verify_access_token(&state.config.jwt_secret, &token).ok()?;
            Some(claims.sub)
        });

    // 4. Kiểm tra nhanh Redis Set `banned_devices` + cache `ban_check:*` + PostgreSQL (`banned_devices`, `user_devices`, `users`)
    if device_id.is_some() || user_id.is_some() {
        let mut redis_banned = false;
        let mut dev_clean_cached = device_id.is_none();
        let mut user_clean_cached = user_id.is_none();

        if let Ok(mut conn) = state.db.redis_client.get_multiplexed_async_connection().await {
            if let Some(dev_id) = device_id.as_deref() {
                if let Ok(is_member) = redis::cmd("SISMEMBER")
                    .arg("banned_devices")
                    .arg(dev_id)
                    .query_async::<i64>(&mut conn)
                    .await
                    && is_member > 0
                {
                    redis_banned = true;
                } else if let Ok(Some(cached)) = redis::cmd("GET")
                    .arg(format!("ban_check:dev:{dev_id}"))
                    .query_async::<Option<String>>(&mut conn)
                    .await
                {
                    if cached == "1" {
                        redis_banned = true;
                    } else if cached == "0" {
                        dev_clean_cached = true;
                    }
                }
            }
            if !redis_banned
                && let Some(uid) = user_id
                && let Ok(Some(cached)) = redis::cmd("GET")
                    .arg(format!("ban_check:user:{uid}"))
                    .query_async::<Option<String>>(&mut conn)
                    .await
            {
                if cached == "1" {
                    redis_banned = true;
                } else if cached == "0" {
                    user_clean_cached = true;
                }
            }
        }

        let banned_result = if redis_banned {
            Ok(true)
        } else if dev_clean_cached && user_clean_cached {
            Ok(false)
        } else {
            let res = sqlx::query_as::<_, (bool, bool)>(
                "SELECT \
                     ($1::text IS NOT NULL AND ( \
                         EXISTS (SELECT 1 FROM banned_devices WHERE device_fingerprint = $1) \
                         OR EXISTS (SELECT 1 FROM user_devices WHERE device_id = $1 AND is_banned = TRUE) \
                     )), \
                     ($2::uuid IS NOT NULL AND ( \
                         EXISTS (SELECT 1 FROM user_devices WHERE user_id = $2 AND is_banned = TRUE) \
                         OR EXISTS ( \
                             SELECT 1 FROM users \
                             WHERE id = $2 \
                               AND is_banned = TRUE \
                               AND LOWER(COALESCE(account_status, 'active')) <> 'locked_inactive' \
                         ) \
                     ))",
            )
            .bind(device_id.as_deref())
            .bind(user_id)
            .fetch_one(&state.db.pg_pool)
            .await;

            if let Ok((dev_banned, user_banned)) = res
                && let Ok(mut conn) = state.db.redis_client.get_multiplexed_async_connection().await
            {
                if let Some(dev_id) = device_id.as_deref() {
                    let _: Result<String, _> = redis::cmd("SET")
                        .arg(format!("ban_check:dev:{dev_id}"))
                        .arg(if dev_banned { "1" } else { "0" })
                        .arg("EX")
                        .arg(45)
                        .query_async(&mut conn)
                        .await;
                }
                if let Some(uid) = user_id {
                    let _: Result<String, _> = redis::cmd("SET")
                        .arg(format!("ban_check:user:{uid}"))
                        .arg(if user_banned { "1" } else { "0" })
                        .arg("EX")
                        .arg(45)
                        .query_async(&mut conn)
                        .await;
                }
            }
            res.map(|(dev_banned, user_banned)| dev_banned || user_banned)
        };

        match banned_result {
            Ok(true) => {
                let ban_reason: String = if let Some(dev_id) = device_id.as_deref() {
                    sqlx::query_scalar::<_, String>(
                        "SELECT reason FROM banned_devices WHERE device_fingerprint = $1 LIMIT 1",
                    )
                    .bind(dev_id)
                    .fetch_optional(&state.db.pg_pool)
                    .await
                    .ok()
                    .flatten()
                    .unwrap_or_else(|| {
                        "Thiết bị này đã bị khóa vĩnh viễn do vi phạm nghiêm trọng chính sách của DoffZuck.".to_string()
                    })
                } else {
                    "Tài khoản hoặc thiết bị đã bị khóa vĩnh viễn khỏi DoffZuck.".to_string()
                };
                tracing::warn!(
                    device_id = ?device_id,
                    user_id = ?user_id,
                    path = %request.uri().path(),
                    "Rejected request from banned device or user (DEVICE_BANNED)"
                );
                return (
                    StatusCode::FORBIDDEN,
                    Json(json!({
                        "success": false,
                        "data": serde_json::Value::Null,
                        "error_code": "DEVICE_BANNED",
                        "error": "DEVICE_BANNED",
                        "reason": ban_reason,
                        "message": ban_reason,
                    })),
                )
                    .into_response();
            }
            Ok(false) => {}
            Err(err) => {
                return AppError::Database(err).into_response();
            }
        }
    }

    next.run(request).await
}
