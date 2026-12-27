use axum::{
    extract::{Extension, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::Deserialize;
use shared_types::{
    ApiResponse, MarkSystemNotificationsReadRequest, MarkSystemNotificationsReadResponse,
    SystemNotificationDto, SystemNotificationsListResponse, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::AppResult,
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const DEFAULT_LIMIT: i64 = 50;
const MAX_LIMIT: i64 = 100;

#[derive(Debug, Deserialize)]
pub struct SystemNotificationsQuery {
    pub limit: Option<i64>,
}

/// Masks an IPv4/IPv6 address for privacy in security notifications (e.g. `113.161.42.10` -> `113.161.x.x`).
pub(crate) fn mask_ip_address(raw_ip: &str) -> String {
    let trimmed = raw_ip.trim();
    if trimmed.is_empty() {
        return "Không rõ IP".to_string();
    }
    if trimmed.contains('.') {
        let parts: Vec<&str> = trimmed.split('.').collect();
        if parts.len() == 4 {
            return format!("{}.{}.x.x", parts[0], parts[1]);
        }
    }
    if trimmed.contains(':') {
        let parts: Vec<&str> = trimmed.split(':').collect();
        if parts.len() >= 2 {
            return format!("{}:{}:x:x", parts[0], parts[1]);
        }
    }
    trimmed.to_string()
}

/// Persists a system security notification and pushes it in real time over Redis/WebSocket if online.
pub(crate) async fn record_and_push_system_notification(
    state: &AppState,
    user_id: Uuid,
    category: &str,
    title: &str,
    body: &str,
    metadata: serde_json::Value,
) {
    let notif_id = Uuid::now_v7();
    let clean_category = category.trim().to_ascii_uppercase();
    let clean_title = title.trim().to_string();
    let clean_body = body.trim().to_string();

    let Ok(row) = sqlx::query(
        "INSERT INTO system_notifications (id, user_id, category, title, body, metadata, is_read) \
         VALUES ($1, $2, $3, $4, $5, $6, FALSE) \
         RETURNING created_at",
    )
    .bind(notif_id)
    .bind(user_id)
    .bind(&clean_category)
    .bind(&clean_title)
    .bind(&clean_body)
    .bind(&metadata)
    .fetch_one(&state.db.pg_pool)
    .await
    else {
        return;
    };

    let created_at: DateTime<Utc> = row.try_get("created_at").unwrap_or_else(|_| Utc::now());
    let metadata_str = serde_json::to_string(&metadata).unwrap_or_else(|_| "{}".to_string());
    let dto = SystemNotificationDto {
        id: notif_id,
        user_id,
        category: clean_category,
        title: clean_title,
        body: clean_body,
        metadata: metadata_str,
        is_read: false,
        created_at,
    };

    let event = WsEvent::SystemNotificationReceived { notification: dto };
    if let Ok(encoded) = serde_json::to_string(&event)
        && let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
    {
        let _: Result<i64, _> = redis::cmd("PUBLISH")
            .arg(format!("user_channel:{user_id}"))
            .arg(&encoded)
            .query_async(&mut conn)
            .await;
    }
}

/// GET /api/v1/system-notifications
pub async fn list_system_notifications(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<SystemNotificationsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<SystemNotificationsListResponse>>)> {
    let limit = query.limit.unwrap_or(DEFAULT_LIMIT).clamp(1, MAX_LIMIT);

    let rows = sqlx::query(
        "SELECT id, user_id, category, title, body, metadata, is_read, created_at \
         FROM system_notifications \
         WHERE user_id = $1 \
           AND created_at >= NOW() - INTERVAL '30 days' \
         ORDER BY created_at DESC \
         LIMIT $2",
    )
    .bind(auth.user_id)
    .bind(limit)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut notifications = Vec::with_capacity(rows.len());
    for row in rows {
        notifications.push(SystemNotificationDto {
            id: row.try_get("id")?,
            user_id: row.try_get("user_id")?,
            category: row.try_get("category")?,
            title: row.try_get("title")?,
            body: row.try_get("body")?,
            metadata: row
                .try_get::<serde_json::Value, _>("metadata")
                .map(|v| v.to_string())
                .unwrap_or_else(|_| "{}".to_string()),
            is_read: row.try_get("is_read").unwrap_or(false),
            created_at: row.try_get("created_at")?,
        });
    }

    let unread_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM system_notifications \
         WHERE user_id = $1 AND is_read = FALSE \
           AND created_at >= NOW() - INTERVAL '30 days'",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SystemNotificationsListResponse {
            notifications,
            unread_count,
        })),
    ))
}

/// POST /api/v1/system-notifications/read
pub async fn mark_system_notifications_read(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<MarkSystemNotificationsReadRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarkSystemNotificationsReadResponse>>)> {
    let marked_count = if payload.notification_ids.is_empty() {
        sqlx::query(
            "UPDATE system_notifications SET is_read = TRUE \
             WHERE user_id = $1 AND is_read = FALSE",
        )
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?
        .rows_affected()
    } else {
        sqlx::query(
            "UPDATE system_notifications SET is_read = TRUE \
             WHERE user_id = $1 AND is_read = FALSE AND id = ANY($2)",
        )
        .bind(auth.user_id)
        .bind(&payload.notification_ids)
        .execute(&state.db.pg_pool)
        .await?
        .rows_affected()
    };

    let unread_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM system_notifications \
         WHERE user_id = $1 AND is_read = FALSE \
           AND created_at >= NOW() - INTERVAL '30 days'",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(MarkSystemNotificationsReadResponse {
            marked_count,
            unread_count,
        })),
    ))
}
