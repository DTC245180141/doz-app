use axum::{
    extract::{Extension, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::Deserialize;
use shared_types::{
    ApiResponse, MarkNotificationsReadRequest, MarkNotificationsReadResponse, NotificationItemDto,
    NotificationKind, NotificationsFeedResponse, PostAuthorDto, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::AppResult,
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const DEFAULT_NOTIFICATIONS_LIMIT: i64 = 40;
const MAX_NOTIFICATIONS_LIMIT: i64 = 100;

#[derive(Debug, Deserialize)]
pub struct NotificationsQuery {
    pub limit: Option<i64>,
}

/// Tạo và đẩy thông báo thời gian thực (chỉ cho phép Like, Comment, Kết bạn/Ghép đôi).
/// Tuyệt đối không tạo thông báo cho hành động Lưu bài viết (Bookmark/Save).
pub(crate) async fn create_and_push_notification(
    state: &AppState,
    recipient_id: Uuid,
    actor_id: Uuid,
    kind: NotificationKind,
    post_id: Option<Uuid>,
    comment_id: Option<Uuid>,
    reference_id: Option<Uuid>,
    preview_text: &str,
) {
    if recipient_id == actor_id {
        return;
    }

    // Strict allowlist guard: never persist or push non-allowlisted types
    let kind_str = match kind {
        NotificationKind::PostLike => "POST_LIKE",
        NotificationKind::PostComment => "POST_COMMENT",
        NotificationKind::FriendRequest => "FRIEND_REQUEST",
        NotificationKind::CoupleRequest => "COUPLE_REQUEST",
        NotificationKind::Mention => "MENTION",
        NotificationKind::PostModeration => "POST_MODERATION",
        NotificationKind::AccountModeration => "ACCOUNT_MODERATION",
    };

    // Deduplicate repeated likes from the same actor on the same post
    if kind == NotificationKind::PostLike
        && let Some(pid) = post_id {
            let _ = sqlx::query(
                "DELETE FROM notifications \
                 WHERE recipient_id = $1 AND actor_id = $2 AND post_id = $3 AND notification_type = 'POST_LIKE'",
            )
            .bind(recipient_id)
            .bind(actor_id)
            .bind(pid)
            .execute(&state.db.pg_pool)
            .await;
        }

    let trimmed_preview: String = preview_text.trim().chars().take(180).collect();
    let notif_id = Uuid::now_v7();

    let Ok(inserted) = sqlx::query(
        "INSERT INTO notifications \
         (id, recipient_id, actor_id, notification_type, post_id, comment_id, reference_id, preview_text) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) \
         RETURNING created_at",
    )
    .bind(notif_id)
    .bind(recipient_id)
    .bind(actor_id)
    .bind(kind_str)
    .bind(post_id)
    .bind(comment_id)
    .bind(reference_id)
    .bind(&trimmed_preview)
    .fetch_one(&state.db.pg_pool)
    .await
    else {
        return;
    };

    let created_at: DateTime<Utc> = inserted.try_get("created_at").unwrap_or_else(|_| Utc::now());

    let Ok(actor_row) = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user \
         FROM users WHERE id = $1",
    )
    .bind(actor_id)
    .fetch_one(&state.db.pg_pool)
    .await
    else {
        return;
    };

    let dto = NotificationItemDto {
        id: notif_id,
        notification_type: kind,
        actor: PostAuthorDto {
            id: actor_row.try_get("id").unwrap_or(actor_id),
            username: actor_row.try_get("username").unwrap_or_default(),
            display_name: actor_row.try_get("display_name").unwrap_or_default(),
            avatar_url: actor_row.try_get("avatar_url").ok().flatten(),
            is_verified_real_user: actor_row
                .try_get("is_verified_real_user")
                .unwrap_or(false),
            is_live: false,
            active_live_room_id: None,
        },
        post_id,
        comment_id,
        reference_id,
        preview_text: trimmed_preview,
        is_read: false,
        created_at,
    };

    let event = WsEvent::NotificationReceived { notification: dto };
    if let Ok(encoded) = serde_json::to_string(&event)
        && let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
        {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{recipient_id}"))
                .arg(&encoded)
                .query_async(&mut conn)
                .await;
        }
}

pub(crate) async fn create_and_push_system_notification(
    state: &AppState,
    recipient_id: Uuid,
    kind: NotificationKind,
    post_id: Option<Uuid>,
    reference_id: Option<Uuid>,
    preview_text: &str,
) {
    let kind_str = kind.as_db_str();
    let trimmed_preview: String = preview_text.trim().chars().take(240).collect();
    let notif_id = Uuid::now_v7();

    let Ok(inserted) = sqlx::query(
        "INSERT INTO notifications \
         (id, recipient_id, actor_id, notification_type, post_id, comment_id, reference_id, preview_text) \
         VALUES ($1, $2, $2, $3, $4, NULL, $5, $6) \
         RETURNING created_at",
    )
    .bind(notif_id)
    .bind(recipient_id)
    .bind(kind_str)
    .bind(post_id)
    .bind(reference_id)
    .bind(&trimmed_preview)
    .fetch_one(&state.db.pg_pool)
    .await
    else {
        return;
    };

    let created_at: DateTime<Utc> = inserted.try_get("created_at").unwrap_or_else(|_| Utc::now());

    let actor_row = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user \
         FROM users WHERE id = $1",
    )
    .bind(recipient_id)
    .fetch_optional(&state.db.pg_pool)
    .await
    .ok()
    .flatten();

    let actor = match actor_row {
        Some(row) => PostAuthorDto {
            id: row.try_get("id").unwrap_or(recipient_id),
            username: row.try_get("username").unwrap_or_default(),
            display_name: row.try_get("display_name").unwrap_or_default(),
            avatar_url: row.try_get("avatar_url").ok().flatten(),
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            is_live: false,
            active_live_room_id: None,
        },
        None => PostAuthorDto {
            id: recipient_id,
            username: "system".to_string(),
            display_name: "Hệ thống Meyin".to_string(),
            avatar_url: None,
            is_verified_real_user: true,
            is_live: false,
            active_live_room_id: None,
        },
    };

    let dto = NotificationItemDto {
        id: notif_id,
        notification_type: kind,
        actor,
        post_id,
        comment_id: None,
        reference_id,
        preview_text: trimmed_preview,
        is_read: false,
        created_at,
    };

    let event = WsEvent::NotificationReceived { notification: dto };
    if let Ok(encoded) = serde_json::to_string(&event)
        && let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
        {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{recipient_id}"))
                .arg(&encoded)
                .query_async(&mut conn)
                .await;
        }
}

pub(crate) async fn remove_post_like_notification(
    state: &AppState,
    recipient_id: Uuid,
    actor_id: Uuid,
    post_id: Uuid,
) {
    let _ = sqlx::query(
        "DELETE FROM notifications \
         WHERE recipient_id = $1 AND actor_id = $2 AND post_id = $3 \
           AND notification_type = 'POST_LIKE' AND is_read = FALSE",
    )
    .bind(recipient_id)
    .bind(actor_id)
    .bind(post_id)
    .execute(&state.db.pg_pool)
    .await;
}

/// GET /api/v1/notifications (và /api/notifications)
/// Trả về danh sách thông báo (chỉ Like, Bình luận, Lời mời kết bạn/ghép đôi)
/// cùng tổng số thông báo chưa đọc & tin nhắn 1-1 chưa đọc.
pub async fn list_notifications(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<NotificationsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<NotificationsFeedResponse>>)> {
    let limit = query
        .limit
        .unwrap_or(DEFAULT_NOTIFICATIONS_LIMIT)
        .clamp(1, MAX_NOTIFICATIONS_LIMIT);

    let rows = sqlx::query(
        "SELECT n.id, n.notification_type, n.post_id, n.comment_id, n.reference_id, \
                n.preview_text, n.is_read, n.created_at, \
                u.id AS actor_id, u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM notifications n \
         INNER JOIN users u ON u.id = n.actor_id \
         WHERE n.recipient_id = $1 \
           AND n.created_at >= NOW() - INTERVAL '30 days' \
           AND n.notification_type IN ('POST_LIKE', 'POST_COMMENT', 'FRIEND_REQUEST', 'COUPLE_REQUEST', 'MENTION') \
         ORDER BY n.created_at DESC, n.id DESC \
         LIMIT $2",
    )
    .bind(auth.user_id)
    .bind(limit)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut notifications = Vec::with_capacity(rows.len());
    for row in rows {
        let raw_type: String = row.try_get("notification_type")?;
        let Some(kind) = NotificationKind::from_db_str(&raw_type) else {
            continue;
        };
        notifications.push(NotificationItemDto {
            id: row.try_get("id")?,
            notification_type: kind,
            actor: PostAuthorDto {
                id: row.try_get("actor_id")?,
                username: row.try_get("username")?,
                display_name: row.try_get("display_name")?,
                avatar_url: row.try_get("avatar_url").ok().flatten(),
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                is_live: false,
                active_live_room_id: None,
            },
            post_id: row.try_get("post_id").ok().flatten(),
            comment_id: row.try_get("comment_id").ok().flatten(),
            reference_id: row.try_get("reference_id").ok().flatten(),
            preview_text: row.try_get("preview_text").unwrap_or_default(),
            is_read: row.try_get("is_read").unwrap_or(false),
            created_at: row.try_get("created_at")?,
        });
    }

    let unread_notifications_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM notifications \
         WHERE recipient_id = $1 AND is_read = FALSE \
           AND created_at >= NOW() - INTERVAL '30 days' \
           AND notification_type IN ('POST_LIKE', 'POST_COMMENT', 'FRIEND_REQUEST', 'COUPLE_REQUEST', 'MENTION')",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(0);

    let unread_messages_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM messages \
         WHERE receiver_id = $1 AND is_read = FALSE AND COALESCE(is_recalled, FALSE) = FALSE",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(0);

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(NotificationsFeedResponse {
            notifications,
            unread_notifications_count,
            unread_messages_count,
        })),
    ))
}

/// POST /api/v1/notifications/read (và /api/notifications/read)
pub async fn mark_notifications_read(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(req): Json<MarkNotificationsReadRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarkNotificationsReadResponse>>)> {
    let result = if let Some(target_id) = req.notification_id {
        sqlx::query(
            "UPDATE notifications SET is_read = TRUE \
             WHERE id = $1 AND recipient_id = $2 AND is_read = FALSE",
        )
        .bind(target_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "UPDATE notifications SET is_read = TRUE \
             WHERE recipient_id = $1 AND is_read = FALSE",
        )
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?
    };

    let marked_count = i64::try_from(result.rows_affected()).unwrap_or(0);
    let unread_notifications_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM notifications \
         WHERE recipient_id = $1 AND is_read = FALSE \
           AND created_at >= NOW() - INTERVAL '30 days' \
           AND notification_type IN ('POST_LIKE', 'POST_COMMENT', 'FRIEND_REQUEST', 'COUPLE_REQUEST', 'MENTION')",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(0);

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(MarkNotificationsReadResponse {
            marked_count,
            unread_notifications_count,
        })),
    ))
}
