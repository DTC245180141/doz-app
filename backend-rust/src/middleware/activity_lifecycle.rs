use axum::{
    extract::{Request, State},
    http::{Method, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use chrono::{DateTime, Duration, Utc};
use shared_types::ApiResponse;
use sqlx::Row;
use uuid::Uuid;

use crate::{middleware::jwt_auth::AuthenticatedUser, state::AppState};

const ACTIVITY_DEBOUNCE_SECS: i64 = 60; // 60 seconds debounce
const ACCOUNT_STATUS_CACHE_TTL_SECS: i64 = 60;

/// Updates `users.last_active_at = NOW()` at most once every 5 minutes per active user via Redis debounce.
pub async fn touch_user_activity(state: &AppState, user_id: Uuid) {
    let key = format!("user_activity_debounce:{user_id}");
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return;
    };

    let set_res: Result<Option<String>, _> = redis::cmd("SET")
        .arg(&key)
        .arg("1")
        .arg("EX")
        .arg(ACTIVITY_DEBOUNCE_SECS)
        .arg("NX")
        .query_async(&mut conn)
        .await;

    if matches!(set_res, Ok(Some(_))) {
        let pool = state.db.pg_pool.clone();
        tokio::spawn(async move {
            let _ = sqlx::query(
                "UPDATE users SET last_active_at = NOW() WHERE id = $1 AND account_status = 'active'",
            )
            .bind(user_id)
            .execute(&pool)
            .await;
        });
    }
}

fn is_allowed_during_grace_period(method: &Method, path: &str) -> bool {
    if *method == Method::GET {
        return path == "/api/v1/chat/backup/export"
            || path == "/api/v1/cloud/status"
            || path == "/api/v1/users/me"
            || path == "/api/users/me"
            || path.starts_with("/api/v1/messages/")
            || path.starts_with("/uploads/")
            || path.starts_with("/media/")
            || path.starts_with("/api/v1/media/video/");
    }

    if *method == Method::POST {
        return path == "/api/v1/users/me/reactivate"
            || path == "/api/v1/chat/ack-delivered"
            || path == "/api/v1/auth/logout";
    }

    false
}

async fn load_account_status_cached(
    state: &AppState,
    user_id: Uuid,
) -> Option<(String, Option<DateTime<Utc>>)> {
    let cache_key = format!("user_account_status:{user_id}");
    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
        && let Ok(Some(raw)) = redis::cmd("GET")
            .arg(&cache_key)
            .query_async::<Option<String>>(&mut conn)
            .await
        && let Some((status, ts_raw)) = raw.split_once('|')
    {
        let locked_at = if ts_raw.is_empty() {
            None
        } else {
            ts_raw
                .parse::<i64>()
                .ok()
                .and_then(|sec| DateTime::<Utc>::from_timestamp(sec, 0))
        };
        return Some((status.to_string(), locked_at));
    }

    let row = sqlx::query("SELECT account_status, locked_at FROM users WHERE id = $1")
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await
        .ok()
        .flatten()?;

    let account_status: String = row
        .try_get("account_status")
        .unwrap_or_else(|_| "active".to_string());
    let locked_at: Option<DateTime<Utc>> = row.try_get("locked_at").ok().flatten();

    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        let encoded = match locked_at {
            Some(ts) => format!("{account_status}|{}", ts.timestamp()),
            None => format!("{account_status}|"),
        };
        let _: Result<String, _> = redis::cmd("SET")
            .arg(&cache_key)
            .arg(encoded)
            .arg("EX")
            .arg(ACCOUNT_STATUS_CACHE_TTL_SECS)
            .query_async(&mut conn)
            .await;
    }

    Some((account_status, locked_at))
}

/// Middleware that:
/// 1. Tracks user activity (60-second debounced `last_active_at` update) for active users.
/// 2. Enforces 7-day grace-period restrictions when `account_status == 'locked_inactive'`:
///    blocks content creation, messaging, market posting, and cloud sync; allows export, media download, and reactivation.
pub async fn track_activity_and_enforce_grace_period(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> Response {
    let Some(auth) = request.extensions().get::<AuthenticatedUser>().cloned() else {
        return next.run(request).await;
    };

    let Some((account_status, locked_at)) = load_account_status_cached(&state, auth.user_id).await
    else {
        return next.run(request).await;
    };

    if account_status.eq_ignore_ascii_case("locked_violation") {
        let path = request.uri().path();
        if path != "/api/v1/auth/appeal" && path != "/api/v1/auth/logout" {
            return (
                StatusCode::FORBIDDEN,
                Json(ApiResponse::<()>::err(
                    "ERR_ACCOUNT_LOCKED_VIOLATION",
                    "Tài khoản đã bị khóa do vi phạm quy định. Vui lòng gửi đơn khiếu nại trong vòng 7 ngày.",
                )),
            )
                .into_response();
        }
        return next.run(request).await;
    }

    if account_status.eq_ignore_ascii_case("locked_inactive") {
        let now = Utc::now();
        let grace_valid = locked_at
            .map(|ts| ts + Duration::days(7) > now)
            .unwrap_or(false);

        if !grace_valid {
            return (
                StatusCode::FORBIDDEN,
                Json(ApiResponse::<()>::err(
                    "ACCOUNT_GRACE_EXPIRED",
                    "Tài khoản đã hết thời gian ân hạn 7 ngày.",
                )),
            )
                .into_response();
        }

        let method = request.method();
        let path = request.uri().path();
        if !is_allowed_during_grace_period(method, path) {
            return (
                StatusCode::FORBIDDEN,
                Json(ApiResponse::<()>::err(
                    "ACCOUNT_LOCKED_INACTIVE",
                    "Tài khoản đang trong thời gian ân hạn 7 ngày. Chỉ cho phép tải dữ liệu hoặc kích hoạt lại tài khoản.",
                )),
            )
                .into_response();
        }

        return next.run(request).await;
    }

    touch_user_activity(&state, auth.user_id).await;
    next.run(request).await
}
