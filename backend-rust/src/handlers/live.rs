use axum::{
    extract::{Extension, Path, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use shared_types::{
    ApiResponse, LiveRoomDto, LiveRoomsListResponse, StartLiveRoomRequest, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

pub(crate) fn live_room_redis_channel(room_id: Uuid) -> String {
    format!("live_room:{room_id}")
}

pub(crate) const LIVE_GLOBAL_CHANNEL: &str = "live_global_events";

pub(crate) async fn publish_global_live_event(state: &AppState, event: &WsEvent) {
    let Ok(encoded) = serde_json::to_string(event) else {
        return;
    };
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return;
    };
    let _: Result<i64, _> = redis::cmd("PUBLISH")
        .arg(LIVE_GLOBAL_CHANNEL)
        .arg(&encoded)
        .query_async(&mut conn)
        .await;
}

/// Fetches a map of `host_user_id -> active_live_room_id` for all currently active live rooms.
pub(crate) async fn load_active_live_hosts_map(
    pool: &sqlx::PgPool,
) -> std::collections::HashMap<Uuid, Uuid> {
    let Ok(rows) = sqlx::query(
        "SELECT host_user_id, id FROM live_rooms \
         WHERE is_active = TRUE AND started_at > NOW() - INTERVAL '12 hours'",
    )
    .fetch_all(pool)
    .await
    else {
        return std::collections::HashMap::new();
    };
    let mut map = std::collections::HashMap::with_capacity(rows.len());
    for row in rows {
        if let (Ok(host_id), Ok(room_id)) = (row.try_get::<Uuid, _>("host_user_id"), row.try_get::<Uuid, _>("id")) {
            map.insert(host_id, room_id);
        }
    }
    map
}

pub(crate) async fn publish_to_live_room(state: &AppState, room_id: Uuid, event: &WsEvent) {
    let Ok(encoded) = serde_json::to_string(event) else {
        return;
    };
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return;
    };
    let _: Result<i64, _> = redis::cmd("PUBLISH")
        .arg(live_room_redis_channel(room_id))
        .arg(&encoded)
        .query_async(&mut conn)
        .await;
}

/// GET /api/v1/live/active
pub async fn list_active_live_rooms(
    State(state): State<AppState>,
    Extension(_auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<LiveRoomsListResponse>>)> {
    let rows = sqlx::query(
        "SELECT lr.id, lr.host_user_id, lr.title, lr.viewer_count, lr.like_count, lr.started_at, lr.is_active, \
                COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS host_username, \
                u.display_name AS host_display_name, u.avatar_url AS host_avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS host_is_verified_real_user \
         FROM live_rooms lr \
         INNER JOIN users u ON u.id = lr.host_user_id \
         WHERE lr.is_active = TRUE \
           AND lr.started_at > NOW() - INTERVAL '12 hours' \
         ORDER BY lr.started_at DESC \
         LIMIT 50",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut rooms = Vec::with_capacity(rows.len());
    for row in rows {
        rooms.push(LiveRoomDto {
            id: row.try_get("id")?,
            host_user_id: row.try_get("host_user_id")?,
            host_username: row.try_get("host_username")?,
            host_display_name: row.try_get("host_display_name")?,
            host_avatar_url: row.try_get("host_avatar_url").ok().flatten(),
            host_is_verified_real_user: row.try_get("host_is_verified_real_user").unwrap_or(false),
            title: row.try_get("title")?,
            viewer_count: row.try_get("viewer_count").unwrap_or(0),
            like_count: row.try_get("like_count").unwrap_or(0),
            started_at: row.try_get("started_at")?,
            is_active: row.try_get("is_active").unwrap_or(true),
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(LiveRoomsListResponse { rooms })),
    ))
}

/// POST /api/v1/live/start
pub async fn start_live_room(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<StartLiveRoomRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<LiveRoomDto>>)> {
    let clean_title: String = payload.title.trim().chars().take(120).collect();
    let final_title = if clean_title.is_empty() {
        "Phát trực tiếp trên DoffZuck".to_string()
    } else {
        clean_title
    };

    // Close any previous active room owned by this host
    let _ = sqlx::query(
        "UPDATE live_rooms SET is_active = FALSE, ended_at = NOW() \
         WHERE host_user_id = $1 AND is_active = TRUE",
    )
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await;

    let room_id = Uuid::now_v7();
    let row = sqlx::query(
        "INSERT INTO live_rooms (id, host_user_id, title, viewer_count, like_count, is_active) \
         VALUES ($1, $2, $3, 0, 0, TRUE) \
         RETURNING started_at",
    )
    .bind(room_id)
    .bind(auth.user_id)
    .bind(&final_title)
    .fetch_one(&state.db.pg_pool)
    .await?;
    let started_at: DateTime<Utc> = row.try_get("started_at").unwrap_or_else(|_| Utc::now());

    let host_row = sqlx::query(
        "SELECT COALESCE(NULLIF(TRIM(handle), ''), username) AS host_username, \
                display_name, avatar_url, COALESCE(is_verified_real_user, FALSE) AS is_verified_real_user \
         FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy tài khoản".to_string()))?;

    let dto = LiveRoomDto {
        id: room_id,
        host_user_id: auth.user_id,
        host_username: host_row.try_get("host_username")?,
        host_display_name: host_row.try_get("display_name")?,
        host_avatar_url: host_row.try_get("avatar_url").ok().flatten(),
        host_is_verified_real_user: host_row.try_get("is_verified_real_user").unwrap_or(false),
        title: final_title,
        viewer_count: 0,
        like_count: 0,
        started_at,
        is_active: true,
    };

    publish_global_live_event(&state, &WsEvent::LiveRoomStarted { room: dto.clone() }).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(dto))))
}

/// POST /api/v1/live/{id}/end
pub async fn end_live_room(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(room_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let updated = sqlx::query(
        "UPDATE live_rooms \
         SET is_active = FALSE, ended_at = COALESCE(ended_at, NOW()) \
         WHERE id = $1 AND host_user_id = $2 \
         RETURNING viewer_count, like_count",
    )
    .bind(room_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = updated else {
        return Err(AppError::NotFound(
            "Không tìm thấy phòng Live hoặc bạn không phải chủ phòng".to_string(),
        ));
    };

    let viewer_count: i32 = row.try_get("viewer_count").unwrap_or(0);
    let like_count: i64 = row.try_get("like_count").unwrap_or(0);
    publish_to_live_room(
        &state,
        room_id,
        &WsEvent::LiveRoomUpdated {
            room_id,
            viewer_count,
            like_count,
            is_active: false,
        },
    )
    .await;

    publish_global_live_event(
        &state,
        &WsEvent::LiveRoomEnded {
            room_id,
            host_user_id: auth.user_id,
        },
    )
    .await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}
