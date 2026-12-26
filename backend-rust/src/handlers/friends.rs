use std::{cmp::Ordering, collections::HashMap};

use argon2::password_hash::rand_core::{OsRng, RngCore};
use axum::{
    extract::{Extension, Path, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::Deserialize;
use shared_types::{
    AcceptFriendRequestInput, ApiResponse, CoupleStatus, FriendItemDto, FriendLocationDto,
    FriendRequestDto, FriendRequestItemDto, FriendRequestsListDto, NotificationKind,
    RespondFriendRequestInput, RespondFriendRequestResult, SendFriendRequestInput, UserContactDto,
    UserSearchResultDto, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        location::{
            get_cached_user_location, haversine_km, validate_coordinates, REDIS_LOCATIONS_GEO_KEY,
        },
        notifications::create_and_push_notification,
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const INVITE_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const INVITE_CODE_LEN: usize = 6;

fn generate_invite_code() -> String {
    let mut raw = [0_u8; INVITE_CODE_LEN];
    OsRng.fill_bytes(&mut raw);
    let mut code = String::with_capacity(INVITE_CODE_LEN);
    for byte in raw {
        let idx = usize::from(byte) % INVITE_ALPHABET.len();
        let ch = INVITE_ALPHABET.get(idx).copied().unwrap_or(b'A');
        code.push(char::from(ch));
    }
    code
}

async fn check_online_flags(state: &AppState, user_ids: &[Uuid]) -> Vec<bool> {
    if user_ids.is_empty() {
        return Vec::new();
    }

    let keys: Vec<String> = user_ids.iter().map(|id| format!("presence:{id}")).collect();
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return vec![false; user_ids.len()];
    };

    let result: Result<Vec<Option<String>>, redis::RedisError> =
        redis::cmd("MGET").arg(&keys).query_async(&mut conn).await;

    match result {
        Ok(values) => values.into_iter().map(|v| v.is_some()).collect(),
        Err(_) => vec![false; user_ids.len()],
    }
}

async fn fetch_user_contact(state: &AppState, user_id: Uuid) -> AppResult<UserContactDto> {
    let row = sqlx::query(
        "SELECT id, COALESCE(NULLIF(TRIM(handle), ''), username) AS public_handle, display_name, public_key_x25519, avatar_url, is_verified_real_user, last_seen_at \
         FROM users WHERE id = $1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("User not found".to_string()))?;

    let is_online = {
        let online_flags = check_online_flags(state, &[user_id]).await;
        online_flags.first().copied().unwrap_or(false)
    };

    Ok(UserContactDto {
        id: row.try_get("id")?,
        username: row.try_get("public_handle")?,
        display_name: row.try_get("display_name")?,
        public_key_x25519: row.try_get("public_key_x25519")?,
        avatar_url: row.try_get("avatar_url").ok(),
        is_online,
        is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
        last_seen_at: row.try_get("last_seen_at")?,
    })
}

#[derive(Debug, Deserialize)]
pub struct SearchFriendsQuery {
    #[serde(default)]
    pub q: Option<String>,
    #[serde(default)]
    pub query: Option<String>,
    #[serde(default)]
    pub keyword: Option<String>,
}

/// GET /api/friends/search?q=<handle_or_display_name> (also accepts ?query= and ?keyword=)
/// Searches users strictly by public @handle, display_name, public email, or UUID (never by login_username),
/// returning relationship status: self / none / pending_sent / pending_received / accepted.
pub async fn search_friends(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<SearchFriendsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<UserSearchResultDto>>>)> {
    let raw_q = [query.q, query.query, query.keyword]
        .into_iter()
        .flatten()
        .find(|s| !s.trim().trim_start_matches('@').trim().is_empty())
        .unwrap_or_default();
    let trimmed = raw_q.trim().trim_start_matches('@').trim();
    if trimmed.is_empty() {
        return Ok((StatusCode::OK, Json(ApiResponse::ok(Vec::new()))));
    }

    let escaped = trimmed
        .replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_");
    let pattern = format!("%{escaped}%");
    let prefix_pattern = format!("{escaped}%");

    let rows = sqlx::query(
        "SELECT u.id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, u.public_key_x25519, u.avatar_url, \
                u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.is_private, u.last_seen_at, \
                f.id as friendship_id, f.requester_id, f.addressee_id, f.status, f.relation_type, \
                EXISTS ( \
                    SELECT 1 FROM couples c \
                    WHERE c.status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
                      AND ((c.user_1_id = $1 AND c.user_2_id = u.id) \
                           OR (c.user_1_id = u.id AND c.user_2_id = $1)) \
                ) AS is_couple_partner \
         FROM users u \
         LEFT JOIN friendships f ON ( \
             (f.requester_id = $1 AND f.addressee_id = u.id) \
             OR (f.requester_id = u.id AND f.addressee_id = $1) \
         ) AND LOWER(f.status) IN ('pending', 'accepted') \
         WHERE ( \
             u.id <> $1 \
             OR LOWER(TRIM(COALESCE(NULLIF(TRIM(u.handle), ''), u.username))) = LOWER($4) \
             OR LOWER(TRIM(u.id::text)) = LOWER($4) \
         ) \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks ub \
               WHERE (ub.blocker_id = $1 AND ub.blocked_id = u.id) \
                  OR (ub.blocker_id = u.id AND ub.blocked_id = $1) \
           ) \
           AND ( \
               COALESCE(u.is_private, FALSE) = FALSE \
               OR LOWER(f.status) IN ('accepted', 'pending') \
               OR u.id = $1 \
               OR LOWER(TRIM(COALESCE(NULLIF(TRIM(u.handle), ''), u.username))) = LOWER($4) \
               OR LOWER(TRIM(u.id::text)) = LOWER($4) \
           ) \
           AND ( \
               TRIM(COALESCE(NULLIF(TRIM(u.handle), ''), u.username)) ILIKE $2 ESCAPE '\\' \
               OR TRIM(u.display_name) ILIKE $2 ESCAPE '\\' \
               OR (COALESCE(u.is_private, FALSE) = FALSE AND TRIM(COALESCE(u.email, '')) ILIKE $2 ESCAPE '\\') \
               OR LOWER(TRIM(COALESCE(NULLIF(TRIM(u.handle), ''), u.username))) = LOWER($4) \
               OR LOWER(TRIM(u.display_name)) = LOWER($4) \
               OR (COALESCE(u.is_private, FALSE) = FALSE AND LOWER(TRIM(COALESCE(u.email, ''))) = LOWER($4)) \
               OR u.id::text ILIKE $3 ESCAPE '\\' \
           ) \
         ORDER BY \
           CASE \
             WHEN LOWER(TRIM(COALESCE(NULLIF(TRIM(u.handle), ''), u.username))) = LOWER($4) THEN 0 \
             WHEN LOWER(TRIM(u.display_name)) = LOWER($4) THEN 1 \
             WHEN COALESCE(u.is_private, FALSE) = FALSE AND LOWER(TRIM(COALESCE(u.email, ''))) = LOWER($4) THEN 2 \
             WHEN LOWER(f.status) = 'accepted' THEN 3 \
             WHEN LOWER(f.status) = 'pending' THEN 4 \
             ELSE 5 \
           END ASC, \
           u.is_verified_real_user DESC, \
           u.last_seen_at DESC \
         LIMIT 30",
    )
    .bind(auth.user_id)
    .bind(&pattern)
    .bind(&prefix_pattern)
    .bind(trimmed)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let user_ids: Vec<Uuid> = rows
        .iter()
        .map(|r| r.try_get::<Uuid, _>("id").unwrap_or_default())
        .collect();
    let online_flags = check_online_flags(&state, &user_ids).await;
    let live_hosts = crate::handlers::live::load_active_live_hosts_map(&state.db.pg_pool).await;

    let mut results = Vec::with_capacity(rows.len());
    for (i, row) in rows.into_iter().enumerate() {
        let uid: Uuid = row.try_get("id")?;
        let is_couple_partner: bool = row.try_get("is_couple_partner").unwrap_or(false);
        let is_private: bool = row.try_get("is_private").unwrap_or(false);

        let friendship_id: Option<Uuid> = row.try_get("friendship_id").ok();
        let status: Option<String> = row.try_get("status").ok();
        let relation_type: Option<String> = row.try_get("relation_type").ok();
        let requester_id: Option<Uuid> = row.try_get("requester_id").ok();

        let relation_status = if uid == auth.user_id {
            "self".to_string()
        } else if is_couple_partner {
            "accepted".to_string()
        } else {
            match status.as_deref().map(str::to_ascii_lowercase).as_deref() {
                Some("accepted") => "accepted".to_string(),
                Some("pending") => {
                    if requester_id == Some(auth.user_id) {
                        "pending_sent".to_string()
                    } else {
                        "pending_received".to_string()
                    }
                }
                _ => "none".to_string(),
            }
        };

        let can_view_sensitive = matches!(relation_status.as_str(), "self" | "accepted");
        let is_online = if can_view_sensitive {
            uid == auth.user_id || online_flags.get(i).copied().unwrap_or(false)
        } else {
            false
        };

        results.push(UserSearchResultDto {
            id: uid,
            username: row.try_get("public_handle")?,
            display_name: row.try_get("display_name")?,
            public_key_x25519: if can_view_sensitive {
                row.try_get("public_key_x25519")?
            } else {
                String::new()
            },
            avatar_url: row.try_get("avatar_url").ok(),
            bio: if can_view_sensitive || !is_private {
                row.try_get("bio").unwrap_or_default()
            } else {
                String::new()
            },
            is_online,
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            is_private,
            is_live: live_hosts.contains_key(&uid),
            active_live_room_id: live_hosts.get(&uid).copied(),
            relation_status,
            relation_type: if is_couple_partner && relation_type.is_none() {
                Some("couple".to_string())
            } else {
                relation_type
            },
            mood_emoji: if can_view_sensitive {
                row.try_get("mood_emoji").unwrap_or_default()
            } else {
                String::new()
            },
            mood_text: if can_view_sensitive {
                row.try_get("mood_text").unwrap_or_default()
            } else {
                String::new()
            },
            friendship_id,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(results))))
}

/// POST /api/friends/request
/// Send a friend request or couple pairing invitation.
pub async fn send_request(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<SendFriendRequestInput>,
) -> AppResult<(StatusCode, Json<ApiResponse<FriendRequestDto>>)> {
    let target_user_id = payload.target_user_id;
    if target_user_id == auth.user_id {
        return Err(AppError::BadRequest(
            "Không thể gửi lời mời kết bạn cho chính mình".to_string(),
        ));
    }

    let rel_type = if payload.relation_type.trim().eq_ignore_ascii_case("couple") {
        "couple"
    } else {
        "friend"
    };

    // Target user must exist
    let target_exists = sqlx::query("SELECT 1 FROM users WHERE id = $1")
        .bind(target_user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
    if target_exists.is_none() {
        return Err(AppError::NotFound("Người dùng không tồn tại".to_string()));
    }

    // Check block list
    let is_blocked = sqlx::query(
        "SELECT 1 FROM user_blocks \
         WHERE (blocker_id = $1 AND blocked_id = $2) \
            OR (blocker_id = $2 AND blocked_id = $1)",
    )
    .bind(auth.user_id)
    .bind(target_user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;
    if is_blocked.is_some() {
        return Err(AppError::Forbidden(
            "Không thể gửi lời mời tới người dùng này do trạng thái chặn".to_string(),
        ));
    }

    // Check existing relationship
    let existing = sqlx::query(
        "SELECT id, requester_id, addressee_id, status, relation_type \
         FROM friendships \
         WHERE (requester_id = $1 AND addressee_id = $2) \
            OR (requester_id = $2 AND addressee_id = $1) \
         LIMIT 1",
    )
    .bind(auth.user_id)
    .bind(target_user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if let Some(row) = existing {
        let status: String = row.try_get("status")?;
        let requester_id: Uuid = row.try_get("requester_id")?;
        if status == "accepted" {
            return Err(AppError::Conflict(
                "Bạn và người dùng này đã là bạn bè hoặc đã ghép đôi rồi".to_string(),
            ));
        } else if status == "pending" {
            if requester_id == auth.user_id {
                return Err(AppError::Conflict(
                    "Bạn đã gửi lời mời trước đó rồi, vui lòng chờ đối phương phản hồi".to_string(),
                ));
            } else {
                return Err(AppError::Conflict(
                    "Đối phương đã gửi lời mời cho bạn, vui lòng mở tab Lời mời để chấp nhận".to_string(),
                ));
            }
        }
    }

    // Insert new pending friendship request
    let inserted = sqlx::query(
        "INSERT INTO friendships (requester_id, addressee_id, status, relation_type, updated_at) \
         VALUES ($1, $2, 'pending', $3, NOW()) \
         RETURNING id, requester_id, addressee_id, status, relation_type, created_at",
    )
    .bind(auth.user_id)
    .bind(target_user_id)
    .bind(rel_type)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let request_id: Uuid = inserted.try_get("id")?;
    let created_at: DateTime<Utc> = inserted.try_get("created_at")?;

    let dto = FriendRequestDto {
        id: request_id,
        requester_id: auth.user_id,
        addressee_id: target_user_id,
        status: "pending".to_string(),
        relation_type: rel_type.to_string(),
        created_at,
    };

    // Broadcast real-time WebSocket event to addressee
    if let Ok(requester_contact) = fetch_user_contact(&state, auth.user_id).await {
        let event = WsEvent::FriendRequestReceived {
            request_id,
            requester: requester_contact,
            relation_type: rel_type.to_string(),
            created_at,
        };

        if let Ok(encoded) = serde_json::to_string(&event)
            && let Ok(mut conn) = state
                .db
                .redis_client
                .get_multiplexed_async_connection()
                .await
            {
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(format!("user_channel:{target_user_id}"))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
            }
    }

    let notif_kind = if rel_type == "couple" {
        NotificationKind::CoupleRequest
    } else {
        NotificationKind::FriendRequest
    };
    create_and_push_notification(
        &state,
        target_user_id,
        auth.user_id,
        notif_kind,
        None,
        None,
        Some(request_id),
        "",
    )
    .await;

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// GET /api/friends/requests
/// List pending requests (incoming and outgoing).
pub async fn list_requests(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<FriendRequestsListDto>>)> {
    // Incoming requests (I am the addressee)
    let incoming_rows = sqlx::query(
        "SELECT f.id, f.relation_type, f.created_at, \
                u.id as user_id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, u.public_key_x25519, \
                u.avatar_url, u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.last_seen_at \
         FROM friendships f \
         JOIN users u ON u.id = f.requester_id \
         WHERE f.addressee_id = $1 AND f.status = 'pending' \
         ORDER BY f.created_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    // Outgoing requests (I am the requester)
    let outgoing_rows = sqlx::query(
        "SELECT f.id, f.relation_type, f.created_at, \
                u.id as user_id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, u.public_key_x25519, \
                u.avatar_url, u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.last_seen_at \
         FROM friendships f \
         JOIN users u ON u.id = f.addressee_id \
         WHERE f.requester_id = $1 AND f.status = 'pending' \
         ORDER BY f.created_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut user_ids: Vec<Uuid> = Vec::with_capacity(incoming_rows.len() + outgoing_rows.len());
    for r in &incoming_rows {
        if let Ok(uid) = r.try_get::<Uuid, _>("user_id") {
            user_ids.push(uid);
        }
    }
    for r in &outgoing_rows {
        if let Ok(uid) = r.try_get::<Uuid, _>("user_id") {
            user_ids.push(uid);
        }
    }

    let online_flags = check_online_flags(&state, &user_ids).await;

    let mut incoming = Vec::with_capacity(incoming_rows.len());
    for (i, row) in incoming_rows.into_iter().enumerate() {
        let is_online = online_flags.get(i).copied().unwrap_or(false);
        incoming.push(FriendRequestItemDto {
            id: row.try_get("id")?,
            user: UserContactDto {
                id: row.try_get("user_id")?,
                username: row.try_get("public_handle")?,
                display_name: row.try_get("display_name")?,
                public_key_x25519: row.try_get("public_key_x25519")?,
                avatar_url: row.try_get("avatar_url").ok(),
                is_online,
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                last_seen_at: row.try_get("last_seen_at")?,
            },
            relation_type: row.try_get("relation_type")?,
            created_at: row.try_get("created_at")?,
            bio: row.try_get("bio").unwrap_or_default(),
            mood_emoji: row.try_get("mood_emoji").unwrap_or_default(),
            mood_text: row.try_get("mood_text").unwrap_or_default(),
        });
    }

    let offset = incoming.len();
    let mut outgoing = Vec::with_capacity(outgoing_rows.len());
    for (i, row) in outgoing_rows.into_iter().enumerate() {
        let is_online = online_flags.get(offset + i).copied().unwrap_or(false);
        outgoing.push(FriendRequestItemDto {
            id: row.try_get("id")?,
            user: UserContactDto {
                id: row.try_get("user_id")?,
                username: row.try_get("public_handle")?,
                display_name: row.try_get("display_name")?,
                public_key_x25519: row.try_get("public_key_x25519")?,
                avatar_url: row.try_get("avatar_url").ok(),
                is_online,
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                last_seen_at: row.try_get("last_seen_at")?,
            },
            relation_type: row.try_get("relation_type")?,
            created_at: row.try_get("created_at")?,
            bio: row.try_get("bio").unwrap_or_default(),
            mood_emoji: row.try_get("mood_emoji").unwrap_or_default(),
            mood_text: row.try_get("mood_text").unwrap_or_default(),
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(FriendRequestsListDto {
            incoming,
            outgoing,
        })),
    ))
}

/// Shared helper to accept a pending friendship, trigger couple pairing if needed,
/// and broadcast real-time WebSocket events to the requester (and partner).
async fn accept_friendship_internal(
    state: &AppState,
    accepter_id: Uuid,
    request_id: Uuid,
    requester_id: Uuid,
    relation_type: String,
) -> AppResult<RespondFriendRequestResult> {
    sqlx::query("UPDATE friendships SET status = 'accepted', updated_at = NOW() WHERE id = $1")
        .bind(request_id)
        .execute(&state.db.pg_pool)
        .await?;

    let mut couple_paired = false;
    let mut couple_id: Option<Uuid> = None;

    // If relation_type == 'couple', automatically link couple for love day widget & E2EE
    if relation_type == "couple" {
        let existing_active_couple = sqlx::query(
            "SELECT id FROM couples \
             WHERE (user_1_id = $1 OR user_2_id = $1 OR user_1_id = $2 OR user_2_id = $2) \
               AND status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
             LIMIT 1",
        )
        .bind(requester_id)
        .bind(accepter_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

        if existing_active_couple.is_none() {
            let invite_code = generate_invite_code();
            let new_couple_id = Uuid::now_v7();
            let now = Utc::now();

            let insert_res = sqlx::query(
                "INSERT INTO couples (id, invite_code, user_1_id, user_2_id, couple_title, anniversary_date, love_start_date, status, created_at) \
                 VALUES ($1, $2, $3, $4, 'Bên nhau', $5, $5, 'ACTIVE', $5) \
                 RETURNING id",
            )
            .bind(new_couple_id)
            .bind(&invite_code)
            .bind(requester_id)
            .bind(accepter_id)
            .bind(now)
            .fetch_one(&state.db.pg_pool)
            .await;

            if let Ok(c_row) = insert_res {
                let cid: Uuid = c_row.try_get("id").unwrap_or(new_couple_id);
                couple_paired = true;
                couple_id = Some(cid);

                let couple_event = WsEvent::CouplePaired {
                    couple_id: cid,
                    user_1_id: requester_id,
                    user_2_id: accepter_id,
                    anniversary_date: now,
                    status: CoupleStatus::Active,
                };

                if let Ok(encoded_couple) = serde_json::to_string(&couple_event)
                    && let Ok(mut conn) = state
                        .db
                        .redis_client
                        .get_multiplexed_async_connection()
                        .await
                    {
                        let _: Result<i64, _> = redis::cmd("PUBLISH")
                            .arg(format!("user_channel:{requester_id}"))
                            .arg(&encoded_couple)
                            .query_async(&mut conn)
                            .await;
                        let _: Result<i64, _> = redis::cmd("PUBLISH")
                            .arg(format!("user_channel:{accepter_id}"))
                            .arg(&encoded_couple)
                            .query_async(&mut conn)
                            .await;
                    }
            }
        }
    }

    // Broadcast FRIEND_REQUEST_ACCEPTED to requester
    if let Ok(addressee_contact) = fetch_user_contact(state, accepter_id).await {
        let event = WsEvent::FriendRequestAccepted {
            friendship_id: request_id,
            friend: addressee_contact,
            relation_type: relation_type.clone(),
            accepted_at: Utc::now(),
        };

        if let Ok(encoded) = serde_json::to_string(&event)
            && let Ok(mut conn) = state
                .db
                .redis_client
                .get_multiplexed_async_connection()
                .await
            {
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(format!("user_channel:{requester_id}"))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
            }
    }

    Ok(RespondFriendRequestResult {
        id: request_id,
        status: "accepted".to_string(),
        relation_type,
        couple_paired,
        couple_id,
    })
}

/// POST /api/friends/respond
/// Accept or reject a pending friend/couple request.
pub async fn respond_request(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<RespondFriendRequestInput>,
) -> AppResult<(StatusCode, Json<ApiResponse<RespondFriendRequestResult>>)> {
    let action = payload.action.trim().to_lowercase();
    if action != "accept" && action != "reject" {
        return Err(AppError::BadRequest(
            "Thao tác không hợp lệ. Chỉ chấp nhận 'accept' hoặc 'reject'".to_string(),
        ));
    }

    let request_row = sqlx::query(
        "SELECT id, requester_id, addressee_id, relation_type, status \
         FROM friendships \
         WHERE id = $1 AND addressee_id = $2 AND status = 'pending'",
    )
    .bind(payload.request_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = request_row else {
        return Err(AppError::NotFound(
            "Không tìm thấy lời mời kết bạn hoặc lời mời đã được xử lý".to_string(),
        ));
    };

    let requester_id: Uuid = row.try_get("requester_id")?;
    let relation_type: String = row.try_get("relation_type")?;

    if action == "reject" {
        sqlx::query("DELETE FROM friendships WHERE id = $1")
            .bind(payload.request_id)
            .execute(&state.db.pg_pool)
            .await?;

        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(RespondFriendRequestResult {
                id: payload.request_id,
                status: "rejected".to_string(),
                relation_type,
                couple_paired: false,
                couple_id: None,
            })),
        ));
    }

    let result = accept_friendship_internal(
        &state,
        auth.user_id,
        payload.request_id,
        requester_id,
        relation_type,
    )
    .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(result))))
}

/// POST /api/friends/accept (and /api/v1/friends/accept)
/// Accepts a pending friend request by `request_id`, `requester_id`, or `friend_id`.
pub async fn accept_request(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<AcceptFriendRequestInput>,
) -> AppResult<(StatusCode, Json<ApiResponse<RespondFriendRequestResult>>)> {
    let target_id = payload
        .request_id
        .or(payload.requester_id)
        .or(payload.friend_id)
        .ok_or_else(|| {
            AppError::BadRequest(
                "Cần cung cấp request_id, requester_id hoặc friend_id để chấp nhận lời mời"
                    .to_string(),
            )
        })?;

    let request_row = sqlx::query(
        "SELECT id, requester_id, relation_type \
         FROM friendships \
         WHERE (id = $1 OR requester_id = $1) \
           AND addressee_id = $2 \
           AND status = 'pending' \
         LIMIT 1",
    )
    .bind(target_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = request_row else {
        return Err(AppError::NotFound(
            "Không tìm thấy lời mời kết bạn đang chờ xử lý".to_string(),
        ));
    };

    let request_id: Uuid = row.try_get("id")?;
    let requester_id: Uuid = row.try_get("requester_id")?;
    let relation_type: String = row.try_get("relation_type")?;

    let result = accept_friendship_internal(
        &state,
        auth.user_id,
        request_id,
        requester_id,
        relation_type,
    )
    .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(result))))
}

/// GET /api/friends
/// List accepted friends with online status and mood.
pub async fn list_friends(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<FriendItemDto>>>)> {
    let rows = sqlx::query(
        "SELECT f.id as friendship_id, f.relation_type, f.created_at, f.updated_at, \
                u.id as user_id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, u.public_key_x25519, \
                u.avatar_url, u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.last_seen_at \
         FROM friendships f \
         JOIN users u ON u.id = CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END \
         WHERE (f.requester_id = $1 OR f.addressee_id = $1) AND f.status = 'accepted' \
         ORDER BY u.is_verified_real_user DESC, u.display_name ASC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let user_ids: Vec<Uuid> = rows
        .iter()
        .map(|r| r.try_get::<Uuid, _>("user_id").unwrap_or_default())
        .collect();
    let online_flags = check_online_flags(&state, &user_ids).await;
    let live_hosts = crate::handlers::live::load_active_live_hosts_map(&state.db.pg_pool).await;

    let mut friends = Vec::with_capacity(rows.len());
    for (i, row) in rows.into_iter().enumerate() {
        let is_online = online_flags.get(i).copied().unwrap_or(false);
        let f_uid: Uuid = row.try_get("user_id")?;
        friends.push(FriendItemDto {
            friendship_id: row.try_get("friendship_id")?,
            user_id: f_uid,
            username: row.try_get("public_handle")?,
            display_name: row.try_get("display_name")?,
            public_key_x25519: row.try_get("public_key_x25519")?,
            avatar_url: row.try_get("avatar_url").ok(),
            bio: row.try_get("bio").unwrap_or_default(),
            relation_type: row.try_get("relation_type")?,
            is_online,
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            is_live: live_hosts.contains_key(&f_uid),
            active_live_room_id: live_hosts.get(&f_uid).copied(),
            mood_emoji: row.try_get("mood_emoji").unwrap_or_default(),
            mood_text: row.try_get("mood_text").unwrap_or_default(),
            last_seen_at: row.try_get("last_seen_at")?,
            since: row.try_get("updated_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(friends))))
}

/// DELETE /api/v1/friends/request/{user_id}
/// Cancel a pending outgoing friend/couple request by target user ID or request ID.
pub async fn cancel_request(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(user_id): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let target_id = Uuid::parse_str(user_id.trim()).map_err(|_| {
        AppError::BadRequest("ID người dùng không hợp lệ (cần định dạng UUID)".to_string())
    })?;

    let result = sqlx::query(
        "DELETE FROM friendships \
         WHERE status = 'pending' \
           AND requester_id = $2 \
           AND (addressee_id = $1 OR id = $1)",
    )
    .bind(target_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    if result.rows_affected() == 0 {
        return Err(AppError::NotFound(
            "Không tìm thấy lời mời kết bạn đang chờ để hủy".to_string(),
        ));
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

/// DELETE /api/friends/:friend_id
/// Delete friendship by target user ID or friendship ID.
pub async fn delete_friend(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(friend_id): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let parsed_id = Uuid::parse_str(&friend_id).map_err(|_| {
        AppError::BadRequest("ID bạn bè không hợp lệ (cần định dạng UUID)".to_string())
    })?;

    let result = sqlx::query(
        "DELETE FROM friendships \
         WHERE (id = $1 AND (requester_id = $2 OR addressee_id = $2)) \
            OR ((requester_id = $2 AND addressee_id = $1) OR (requester_id = $1 AND addressee_id = $2))",
    )
    .bind(parsed_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    if result.rows_affected() == 0 {
        return Err(AppError::NotFound(
            "Không tìm thấy mối quan hệ bạn bè để xóa".to_string(),
        ));
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

#[derive(Debug, Deserialize)]
pub struct NearbyFriendsQuery {
    pub lat: Option<f64>,
    pub lng: Option<f64>,
    pub radius_km: Option<f64>,
    pub area: Option<String>,
    pub city_district: Option<String>,
}

async fn redis_geosearch_distances(
    state: &AppState,
    ref_lat: f64,
    ref_lng: f64,
    radius_km: f64,
) -> HashMap<Uuid, f64> {
    let mut distances = HashMap::new();
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return distances;
    };

    let res: Result<Vec<(String, String)>, redis::RedisError> = redis::cmd("GEOSEARCH")
        .arg(REDIS_LOCATIONS_GEO_KEY)
        .arg("FROMLONLAT")
        .arg(ref_lng)
        .arg(ref_lat)
        .arg("BYRADIUS")
        .arg(radius_km)
        .arg("km")
        .arg("ASC")
        .arg("WITHDIST")
        .query_async(&mut conn)
        .await;

    if let Ok(entries) = res {
        for (id_str, dist_str) in entries {
            if let (Ok(uid), Ok(dist)) = (Uuid::parse_str(&id_str), dist_str.parse::<f64>()) {
                distances.insert(uid, dist);
            }
        }
    }
    distances
}

/// GET /api/friends/nearby?lat=...&lng=...&radius_km=...&area=...
/// Returns accepted friends who currently have `is_sharing_enabled = true`,
/// enriched with Haversine distance (km) and `city_district`, optionally filtered
/// by radius and/or area substring.
pub async fn get_nearby_friends(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<NearbyFriendsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<FriendLocationDto>>>)> {
    let ref_coords = match (query.lat, query.lng) {
        (Some(lat), Some(lng)) => {
            validate_coordinates(lat, lng)?;
            Some((lat, lng))
        }
        (None, None) => {
            if let Some(cached) = get_cached_user_location(&state, auth.user_id).await {
                Some((cached.latitude, cached.longitude))
            } else {
                let row = sqlx::query(
                    "SELECT latitude, longitude FROM user_locations WHERE user_id = $1",
                )
                .bind(auth.user_id)
                .fetch_optional(&state.db.pg_pool)
                .await?;
                match row {
                    Some(r) => {
                        let lat: f64 = r.try_get("latitude")?;
                        let lng: f64 = r.try_get("longitude")?;
                        Some((lat, lng))
                    }
                    None => None,
                }
            }
        }
        _ => {
            return Err(AppError::BadRequest(
                "Cần truyền đầy đủ cả lat và lng hoặc bỏ trống cả hai".to_string(),
            ));
        }
    };

    if let Some(radius) = query.radius_km {
        if !radius.is_finite() || radius <= 0.0 {
            return Err(AppError::BadRequest(
                "radius_km phải là số dương hợp lệ".to_string(),
            ));
        }
        if ref_coords.is_none() {
            return Err(AppError::BadRequest(
                "Cần truyền lat & lng (hoặc cập nhật vị trí trước) để lọc theo bán kính"
                    .to_string(),
            ));
        }
    }

    let area_filter = query
        .area
        .or(query.city_district)
        .map(|s| s.trim().to_lowercase())
        .filter(|s| !s.is_empty());

    let rows = sqlx::query(
        "SELECT f.id AS friendship_id, f.relation_type, \
                u.id AS user_id, u.username, u.display_name, u.avatar_url, \
                u.mood_emoji, u.mood_text, u.is_verified_real_user, \
                ul.latitude AS pg_lat, ul.longitude AS pg_lng, \
                ul.city_district AS pg_city_district, \
                ul.is_sharing_enabled AS pg_sharing, \
                ul.updated_at AS pg_updated_at \
         FROM friendships f \
         JOIN users u ON u.id = CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END \
         LEFT JOIN user_locations ul ON ul.user_id = u.id \
         WHERE (f.requester_id = $1 OR f.addressee_id = $1) \
           AND f.status = 'accepted' \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = u.id) \
                  OR (b.blocked_id = $1 AND b.blocker_id = u.id) \
           )",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let friend_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("user_id").ok())
        .collect();
    let online_flags = check_online_flags(&state, &friend_ids).await;

    let geo_distances = match (ref_coords, query.radius_km) {
        (Some((r_lat, r_lng)), Some(radius)) => {
            redis_geosearch_distances(&state, r_lat, r_lng, radius).await
        }
        _ => HashMap::new(),
    };

    let mut nearby = Vec::with_capacity(rows.len());

    for (idx, row) in rows.into_iter().enumerate() {
        let friend_uid: Uuid = row.try_get("user_id")?;
        let is_online = online_flags.get(idx).copied().unwrap_or(false);

        let pg_lat: Option<f64> = row.try_get("pg_lat").ok().flatten();
        let pg_lng: Option<f64> = row.try_get("pg_lng").ok().flatten();
        let pg_city: Option<String> = row.try_get("pg_city_district").ok().flatten();
        let pg_sharing: Option<bool> = row.try_get("pg_sharing").ok().flatten();
        let pg_updated: Option<DateTime<Utc>> = row.try_get("pg_updated_at").ok().flatten();

        // Prefer Redis Hash fast cache if available; fallback to PostgreSQL row
        let cached = get_cached_user_location(&state, friend_uid).await;
        let (lat, lng, city_district, is_sharing_enabled, updated_at) = match cached {
            Some(c) => (
                c.latitude,
                c.longitude,
                c.city_district,
                c.is_sharing_enabled,
                c.updated_at,
            ),
            None => match (pg_lat, pg_lng) {
                (Some(lat), Some(lng)) => (
                    lat,
                    lng,
                    pg_city.unwrap_or_default(),
                    pg_sharing.unwrap_or(false),
                    pg_updated.unwrap_or_else(Utc::now),
                ),
                _ => continue,
            },
        };

        // Strict privacy enforcement: never return location when sharing is disabled
        if !is_sharing_enabled {
            continue;
        }

        if let Some(ref area_kw) = area_filter
            && !city_district.to_lowercase().contains(area_kw) {
                continue;
            }

        let distance_km = ref_coords.map(|(r_lat, r_lng)| {
            geo_distances
                .get(&friend_uid)
                .copied()
                .unwrap_or_else(|| haversine_km(r_lat, r_lng, lat, lng))
        });

        if let (Some(max_r), Some(dist)) = (query.radius_km, distance_km)
            && dist > max_r {
                continue;
            }

        nearby.push(FriendLocationDto {
            friendship_id: row.try_get("friendship_id")?,
            user_id: friend_uid,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url").ok(),
            relation_type: row.try_get("relation_type").unwrap_or_else(|_| "friend".to_string()),
            is_online,
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            mood_emoji: row.try_get("mood_emoji").unwrap_or_default(),
            mood_text: row.try_get("mood_text").unwrap_or_default(),
            latitude: lat,
            longitude: lng,
            city_district,
            distance_km,
            is_sharing_enabled,
            updated_at,
        });
    }

    // Prioritize verified real users ("Người dùng thực") in nearby friend discovery
    nearby.sort_by(|a, b| {
        b.is_verified_real_user
            .cmp(&a.is_verified_real_user)
            .then_with(|| match (a.distance_km, b.distance_km) {
                (Some(da), Some(db)) => da.partial_cmp(&db).unwrap_or(Ordering::Equal),
                (Some(_), None) => Ordering::Less,
                (None, Some(_)) => Ordering::Greater,
                (None, None) => Ordering::Equal,
            })
            .then_with(|| b.updated_at.cmp(&a.updated_at))
    });

    Ok((StatusCode::OK, Json(ApiResponse::ok(nearby))))
}

#[derive(Debug, serde::Serialize)]
pub struct NearbyUserDto {
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub is_online: bool,
    pub is_verified_real_user: bool,
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub region_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub country_code: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_km: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_label: Option<String>,
    pub updated_at: DateTime<Utc>,
}

/// GET /api/v1/users/nearby?lat=...&lng=...&radius_km=...&area=...
/// Tìm người dùng quanh đây trên toàn cầu (mọi bán cầu WGS84), tính khoảng cách Haversine
/// theo `km` (hoặc `m` nếu dưới 1 km) và trả về kèm `region_name` / `country_code`.
pub async fn get_nearby_users(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<NearbyFriendsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<NearbyUserDto>>>)> {
    let ref_coords = match (query.lat, query.lng) {
        (Some(lat), Some(lng)) => {
            validate_coordinates(lat, lng)?;
            Some((lat, lng))
        }
        (None, None) => {
            if let Some(cached) = get_cached_user_location(&state, auth.user_id).await {
                Some((cached.latitude, cached.longitude))
            } else {
                let row = sqlx::query(
                    "SELECT latitude, longitude FROM user_locations WHERE user_id = $1",
                )
                .bind(auth.user_id)
                .fetch_optional(&state.db.pg_pool)
                .await?;
                match row {
                    Some(r) => Some((r.try_get("latitude")?, r.try_get("longitude")?)),
                    None => None,
                }
            }
        }
        _ => {
            return Err(AppError::BadRequest(
                "Cần truyền đầy đủ cả lat và lng hoặc bỏ trống cả hai".to_string(),
            ));
        }
    };

    if let Some(radius) = query.radius_km
        && (!radius.is_finite() || radius <= 0.0) {
            return Err(AppError::BadRequest(
                "radius_km phải là số dương hợp lệ".to_string(),
            ));
        }

    let area_filter = query
        .area
        .or(query.city_district)
        .map(|s| s.trim().to_lowercase())
        .filter(|s| !s.is_empty());

    let rows = sqlx::query(
        "SELECT u.id AS user_id, u.username, u.display_name, u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user, \
                ul.latitude, ul.longitude, ul.city_district, ul.region_name, ul.country_code, ul.updated_at \
         FROM user_locations ul \
         INNER JOIN users u ON u.id = ul.user_id \
         WHERE ul.is_sharing_enabled = TRUE \
           AND COALESCE(u.is_private, FALSE) = FALSE \
           AND u.id <> $1 \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = u.id) \
                  OR (b.blocked_id = $1 AND b.blocker_id = u.id) \
           ) \
         ORDER BY ul.updated_at DESC \
         LIMIT 200",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let user_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("user_id").ok())
        .collect();
    let online_flags = check_online_flags(&state, &user_ids).await;

    let mut users = Vec::with_capacity(rows.len());
    for (idx, row) in rows.into_iter().enumerate() {
        let uid: Uuid = row.try_get("user_id")?;
        let lat: f64 = row.try_get("latitude")?;
        let lng: f64 = row.try_get("longitude")?;
        let city_district: String = row.try_get("city_district")?;
        let region_name: Option<String> = row.try_get("region_name").ok().flatten();
        let country_code: Option<String> = row.try_get("country_code").ok().flatten();
        let effective_region = region_name
            .clone()
            .or_else(|| (!city_district.trim().is_empty()).then(|| city_district.clone()));

        if let Some(ref kw) = area_filter {
            let matches_region = effective_region
                .as_deref()
                .is_some_and(|r| r.to_lowercase().contains(kw));
            if !matches_region {
                continue;
            }
        }

        let distance_km = ref_coords.map(|(r_lat, r_lng)| haversine_km(r_lat, r_lng, lat, lng));
        if let (Some(max_r), Some(dist)) = (query.radius_km, distance_km)
            && dist > max_r {
                continue;
            }

        let distance_label = crate::handlers::location::format_distance_label(distance_km);

        // Làm tròn tọa độ (~1.1 km) để không lộ raw latitude/longitude chính xác cho người lạ
        let coarse_lat = (lat * 100.0).round() / 100.0;
        let coarse_lng = (lng * 100.0).round() / 100.0;

        users.push(NearbyUserDto {
            user_id: uid,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url").ok(),
            is_online: online_flags.get(idx).copied().unwrap_or(false),
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            latitude: coarse_lat,
            longitude: coarse_lng,
            city_district,
            region_name: effective_region,
            country_code,
            distance_km,
            distance_label,
            updated_at: row.try_get("updated_at")?,
        });
    }

    users.sort_by(|a, b| {
        match (a.distance_km, b.distance_km) {
            (Some(da), Some(db)) => da.partial_cmp(&db).unwrap_or(Ordering::Equal),
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (None, None) => Ordering::Equal,
        }
        .then_with(|| b.is_verified_real_user.cmp(&a.is_verified_real_user))
        .then_with(|| b.updated_at.cmp(&a.updated_at))
    });

    Ok((StatusCode::OK, Json(ApiResponse::ok(users))))
}
