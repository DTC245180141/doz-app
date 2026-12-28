use std::net::SocketAddr;

use axum::{
    body::Bytes,
    extract::{ConnectInfo, Extension, Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    Json,
};
use chrono::{DateTime, Datelike, NaiveDate, Utc};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use shared_types::{
    ApiResponse, BlockUserRequest, BlockedUserDto, ChangePasswordRequest, DeleteAccountRequest,
    FriendMoodStatusDto, HandleRateLimitErrorData, PublicUserProfileDto, RevokeCccdRequest,
    UpdateHandleRequest, UpdateHandleResponse, UpdateMoodRequest, UpdatePrivacyRequest,
    UpdatePrivacyResponse, UpdateProfileRequest, UploadedMediaResponse, UserContactDto,
    UserMoodDto, UserProfile, UserSearchResultDto, UserSessionDto, VerifyCccdRequest,
    VerifyCccdResponse, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    storage::sign_media_url_or_passthrough,
    handlers::{
        auth::{
            hash_password_argon2id, row_to_user_profile, validate_password, verify_password_argon2,
        },
        feed::{find_active_partner_id, hydrate_feed_posts_from_rows},
        media::stream_file_with_range,
        telemetry::{extract_client_ip, record_audit_log},
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const MAX_AVATAR_UPLOAD_BYTES: usize = 500 * 1024; // 500KB

enum DetectedImageType {
    Webp,
    Jpeg,
    Png,
}

impl DetectedImageType {
    fn detect(bytes: &[u8]) -> Option<Self> {
        if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
            return Some(Self::Webp);
        }
        if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
            return Some(Self::Jpeg);
        }
        if bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
            return Some(Self::Png);
        }
        None
    }

    fn extension(&self) -> &'static str {
        match self {
            Self::Webp => "webp",
            Self::Jpeg => "jpg",
            Self::Png => "png",
        }
    }
}

fn validate_avatar_image_filename(filename: &str) -> Option<&'static str> {
    let (stem, content_type) = if let Some(s) = filename.strip_suffix(".webp") {
        (s, "image/webp")
    } else if let Some(s) = filename.strip_suffix(".jpg") {
        (s, "image/jpeg")
    } else {
        let s = filename.strip_suffix(".png")?;
        (s, "image/png")
    };

    if Uuid::parse_str(stem).is_ok() {
        Some(content_type)
    } else {
        None
    }
}

#[derive(Debug, Deserialize)]
pub struct SearchUsersQuery {
    #[serde(default)]
    pub q: Option<String>,
    #[serde(default)]
    pub query: Option<String>,
    #[serde(default)]
    pub keyword: Option<String>,
}

async fn check_online_flags(state: &AppState, user_ids: &[Uuid]) -> Vec<bool> {
    if user_ids.is_empty() {
        return Vec::new();
    }

    let keys: Vec<String> = user_ids.iter().map(|id| format!("presence:{id}")).collect();
    let mut conn = state.db.redis_conn.clone();

    let result: Result<Vec<Option<String>>, redis::RedisError> =
        redis::cmd("MGET").arg(&keys).query_async(&mut conn).await;

    match result {
        Ok(values) => values.into_iter().map(|v| v.is_some()).collect(),
        Err(_) => vec![false; user_ids.len()],
    }
}

pub async fn search_users(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<SearchUsersQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<UserContactDto>>>)> {
    let raw_q = [query.q, query.query, query.keyword]
        .into_iter()
        .flatten()
        .find(|s| !s.trim().trim_start_matches('@').trim().is_empty())
        .unwrap_or_default();
    let trimmed = raw_q.trim().trim_start_matches('@').trim();
    if trimmed.is_empty() {
        return Ok((StatusCode::OK, Json(ApiResponse::ok(Vec::new()))));
    }

    // Escape LIKE wildcards to avoid unintended full-table pattern scans
    let escaped = trimmed
        .replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_");
    let pattern = format!("%{escaped}%");
    let prefix_pattern = format!("{escaped}%");

    let rows = sqlx::query(
        "SELECT id, COALESCE(NULLIF(TRIM(handle), ''), username) AS public_handle, display_name, \
                public_key_x25519, avatar_url, is_verified_real_user, last_seen_at, \
                ( \
                    EXISTS ( \
                        SELECT 1 FROM friendships f \
                        WHERE LOWER(f.status) = 'accepted' \
                          AND ((f.requester_id = $1 AND f.addressee_id = users.id) \
                               OR (f.requester_id = users.id AND f.addressee_id = $1)) \
                    ) \
                    OR EXISTS ( \
                        SELECT 1 FROM couples c \
                        WHERE c.status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
                          AND ((c.user_1_id = $1 AND c.user_2_id = users.id) \
                               OR (c.user_1_id = users.id AND c.user_2_id = $1)) \
                    ) \
                ) AS has_relation \
         FROM users \
         WHERE id <> $1 \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks ub \
               WHERE (ub.blocker_id = $1 AND ub.blocked_id = users.id) \
                  OR (ub.blocker_id = users.id AND ub.blocked_id = $1) \
           ) \
           AND ( \
               COALESCE(is_private, FALSE) = FALSE \
               OR LOWER(TRIM(COALESCE(NULLIF(TRIM(handle), ''), username))) = LOWER($4) \
               OR LOWER(TRIM(id::text)) = LOWER($4) \
               OR EXISTS ( \
                   SELECT 1 FROM friendships f \
                   WHERE LOWER(f.status) IN ('accepted', 'pending') \
                     AND ((f.requester_id = $1 AND f.addressee_id = users.id) \
                          OR (f.requester_id = users.id AND f.addressee_id = $1)) \
               ) \
           ) \
           AND ( \
               TRIM(COALESCE(NULLIF(TRIM(handle), ''), username)) ILIKE $2 ESCAPE '\\' \
               OR TRIM(display_name) ILIKE $2 ESCAPE '\\' \
               OR (COALESCE(is_private, FALSE) = FALSE AND TRIM(COALESCE(email, '')) ILIKE $2 ESCAPE '\\') \
               OR LOWER(TRIM(COALESCE(NULLIF(TRIM(handle), ''), username))) = LOWER($4) \
               OR LOWER(TRIM(display_name)) = LOWER($4) \
               OR (COALESCE(is_private, FALSE) = FALSE AND LOWER(TRIM(COALESCE(email, ''))) = LOWER($4)) \
               OR id::text ILIKE $3 ESCAPE '\\' \
           ) \
         ORDER BY \
           CASE \
             WHEN LOWER(TRIM(COALESCE(NULLIF(TRIM(handle), ''), username))) = LOWER($4) THEN 0 \
             WHEN LOWER(TRIM(display_name)) = LOWER($4) THEN 1 \
             WHEN COALESCE(is_private, FALSE) = FALSE AND LOWER(TRIM(COALESCE(email, ''))) = LOWER($4) THEN 2 \
             ELSE 3 \
           END ASC, \
           is_verified_real_user DESC, \
           last_seen_at DESC \
         LIMIT 25",
    )
    .bind(auth.user_id)
    .bind(&pattern)
    .bind(&prefix_pattern)
    .bind(trimmed)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut ids = Vec::with_capacity(rows.len());
    for row in &rows {
        ids.push(row.try_get::<Uuid, _>("id")?);
    }

    let online_flags = check_online_flags(&state, &ids).await;

    let mut contacts = Vec::with_capacity(rows.len());
    for (idx, row) in rows.iter().enumerate() {
        let id: Uuid = row.try_get("id")?;
        let has_relation: bool = row.try_get("has_relation").unwrap_or(false);
        let username: String = row.try_get("public_handle")?;
        let display_name: String = row.try_get("display_name")?;
        let public_key_x25519: String = if has_relation {
            row.try_get("public_key_x25519")?
        } else {
            String::new()
        };
        let avatar_url: Option<String> = row.try_get("avatar_url")?;
        let last_seen_at: DateTime<Utc> = row.try_get("last_seen_at")?;
        let is_online = if has_relation {
            online_flags.get(idx).copied().unwrap_or(false)
        } else {
            false
        };

        contacts.push(UserContactDto {
            id,
            username,
            display_name,
            public_key_x25519,
            avatar_url,
            is_online,
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            last_seen_at,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(contacts))))
}

/// GET /api/v1/users/me & GET /api/users/me -> Get current user full profile
pub async fn get_my_profile(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<UserProfile>>)> {
    let row = sqlx::query(
        "SELECT id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, \
                nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, \
                phone_number, email, last_seen_at, created_at \
         FROM users \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User profile not found".to_string()));
    };

    let profile = row_to_user_profile(&row)?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(profile))))
}

/// GET /api/v1/users/{id} & GET /api/users/{id} -> Get target user full profile (strictly hides login_username)
pub async fn get_user_profile(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(user_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<UserProfile>>)> {
    if user_id != auth.user_id {
        let is_blocked = sqlx::query(
            "SELECT 1 FROM user_blocks \
             WHERE (blocker_id = $1 AND blocked_id = $2) \
                OR (blocker_id = $2 AND blocked_id = $1) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
        if is_blocked.is_some() {
            return Err(AppError::Forbidden(
                "Không thể xem hồ sơ này do thiết lập chặn giữa hai tài khoản".to_string(),
            ));
        }
    }

    let row = sqlx::query(
        "SELECT id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, \
                nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, \
                phone_number, email, last_seen_at, created_at \
         FROM users \
         WHERE id = $1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User profile not found".to_string()));
    };

    let online_flags = check_online_flags(&state, &[user_id]).await;
    let is_online = online_flags.first().copied().unwrap_or(false);

    let mut profile = row_to_user_profile(&row)?;
    if user_id != auth.user_id {
        profile.phone_number = None;
        profile.email = None;
        let has_relation = sqlx::query_scalar::<_, i32>(
            "SELECT 1 FROM friendships \
             WHERE LOWER(status) = 'accepted' \
               AND ((requester_id = $1 AND addressee_id = $2) OR (requester_id = $2 AND addressee_id = $1)) \
             UNION ALL \
             SELECT 1 FROM couples \
             WHERE status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
               AND ((user_1_id = $1 AND user_2_id = $2) OR (user_1_id = $2 AND user_2_id = $1)) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .is_some();
        if !has_relation {
            if profile.is_private {
                return Err(AppError::Forbidden(
                    "Tài khoản này đang ở chế độ riêng tư".to_string(),
                ));
            }
            profile.public_key_x25519 = String::new();
            profile.mood_status = String::new();
            profile.nickname_for_partner = String::new();
            profile.birthday = None;
            profile.is_online = false;
        } else {
            profile.is_online = is_online;
        }
    } else {
        profile.is_online = is_online;
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(profile))))
}

/// GET /api/v1/users/{user_id}/profile (và /api/users/{user_id}/profile)
/// Trả về hồ sơ công khai/được phép xem của một người dùng bất kỳ kèm:
/// - Thông tin định danh, ảnh đại diện, ảnh bìa, bio, huy hiệu xác thực CCCD (`is_verified`)
/// - Trạng thái quan hệ với người đang xem (`SELF`, `FRIEND`, `PARTNER`, `PENDING`, `NONE`)
/// - Danh sách bài viết hợp lệ theo cài đặt quyền riêng tư (`is_private`, chặn `user_blocks`).
pub async fn get_user_full_profile(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(user_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<PublicUserProfileDto>>)> {
    if user_id != auth.user_id {
        let is_blocked = sqlx::query(
            "SELECT 1 FROM user_blocks \
             WHERE (blocker_id = $1 AND blocked_id = $2) \
                OR (blocker_id = $2 AND blocked_id = $1) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

        if is_blocked.is_some() {
            return Err(AppError::Forbidden(
                "Không thể xem trang cá nhân này do thiết lập chặn giữa hai tài khoản".to_string(),
            ));
        }
    }

    let user_row = sqlx::query(
        "SELECT id, COALESCE(NULLIF(TRIM(handle), ''), username) AS public_handle, display_name, \
                avatar_url, cover_url, bio, is_verified_real_user, is_private \
         FROM users \
         WHERE id = $1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::NotFound("Không tìm thấy người dùng".to_string()));
    };

    let is_private: bool = user_row.try_get("is_private").unwrap_or(false);
    let mut pending_direction: Option<String> = None;
    let mut friendship_id: Option<Uuid> = None;

    let relation_status = if user_id == auth.user_id {
        "SELF".to_string()
    } else if find_active_partner_id(&state, auth.user_id).await? == Some(user_id) {
        "PARTNER".to_string()
    } else {
        let rel_row = sqlx::query(
            "SELECT id, requester_id, status, relation_type \
             FROM friendships \
             WHERE ( \
                 (requester_id = $1 AND addressee_id = $2) \
                 OR (requester_id = $2 AND addressee_id = $1) \
             ) \
             AND status IN ('pending', 'accepted') \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

        if let Some(rel) = rel_row {
            friendship_id = Some(rel.try_get::<Uuid, _>("id")?);
            let status: String = rel.try_get("status")?;
            let rel_type: String = rel
                .try_get::<String, _>("relation_type")
                .unwrap_or_else(|_| "friend".to_string());
            let requester_id: Uuid = rel.try_get("requester_id")?;
            match status.as_str() {
                "accepted" => {
                    if rel_type.eq_ignore_ascii_case("couple") {
                        "PARTNER".to_string()
                    } else {
                        "FRIEND".to_string()
                    }
                }
                "pending" => {
                    pending_direction = Some(if requester_id == auth.user_id {
                        "PENDING_SENT".to_string()
                    } else {
                        "PENDING_RECEIVED".to_string()
                    });
                    "PENDING".to_string()
                }
                _ => "NONE".to_string(),
            }
        } else {
            "NONE".to_string()
        }
    };

    let can_view_content =
        !is_private || matches!(relation_status.as_str(), "SELF" | "FRIEND" | "PARTNER");
    let include_couple_posts = matches!(relation_status.as_str(), "SELF" | "PARTNER");

    let posts = if can_view_content {
        let post_rows = sqlx::query(
            "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, \
                    COALESCE(p.media_type, 'text') AS media_type, p.visibility, \
                    COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, \
                    p.created_at, \
                    COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS username, \
                    u.display_name, u.avatar_url, u.is_verified_real_user \
             FROM posts p \
             INNER JOIN users u ON u.id = p.author_id \
             WHERE p.author_id = $1 \
               AND (p.visibility = 'PUBLIC' OR ($2 AND p.visibility = 'COUPLE')) \
             ORDER BY p.created_at DESC, p.id DESC \
             LIMIT 30",
        )
        .bind(user_id)
        .bind(include_couple_posts)
        .fetch_all(&state.db.pg_pool)
        .await?;

        hydrate_feed_posts_from_rows(&state, auth.user_id, &post_rows).await?
    } else {
        Vec::new()
    };

    let is_online = if can_view_content {
        user_id == auth.user_id
            || check_online_flags(&state, &[user_id])
                .await
                .first()
                .copied()
                .unwrap_or(false)
    } else {
        false
    };

    let public_handle: String = user_row.try_get("public_handle")?;
    let target_uid: Uuid = user_row.try_get("id")?;
    let live_hosts =
        crate::handlers::live::load_active_live_hosts_map(&state.db.pg_pool, &[target_uid]).await;
    let dto = PublicUserProfileDto {
        id: target_uid,
        display_name: user_row.try_get("display_name")?,
        username: public_handle.clone(),
        handle: Some(public_handle),
        avatar_url: user_row.try_get("avatar_url").ok().flatten(),
        cover_url: if can_view_content {
            user_row.try_get("cover_url").ok().flatten()
        } else {
            None
        },
        bio: if can_view_content {
            user_row.try_get("bio").unwrap_or_default()
        } else {
            String::new()
        },
        is_verified: user_row.try_get("is_verified_real_user").unwrap_or(false),
        is_private,
        is_live: live_hosts.contains_key(&target_uid),
        active_live_room_id: live_hosts.get(&target_uid).copied(),
        is_online,
        relation_status,
        pending_direction,
        friendship_id,
        posts,
    };

    Ok((StatusCode::OK, Json(ApiResponse::ok(dto))))
}

/// GET /api/v1/users/profile/{username_or_id} -> Direct Link / QR lookup (allows private profiles)
pub async fn get_profile_by_username_or_id(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(username_or_id): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<UserSearchResultDto>>)> {
    let cleaned = username_or_id.trim().trim_start_matches('@').trim();
    if cleaned.is_empty() {
        return Err(AppError::BadRequest(
            "Thiếu username hoặc ID tài khoản".to_string(),
        ));
    }

    let parsed_uuid = Uuid::parse_str(cleaned).ok();

    let row = if let Some(target_uuid) = parsed_uuid {
        sqlx::query(
            "SELECT u.id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, \
                    u.public_key_x25519, u.avatar_url, \
                    u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.is_private, \
                    f.id AS friendship_id, f.requester_id, f.status, f.relation_type \
             FROM users u \
             LEFT JOIN friendships f ON ( \
                 (f.requester_id = $1 AND f.addressee_id = u.id) \
                 OR (f.requester_id = u.id AND f.addressee_id = $1) \
             ) AND f.status IN ('pending', 'accepted') \
             WHERE u.id = $2 \
               AND u.id NOT IN (SELECT blocked_id FROM user_blocks WHERE blocker_id = $1) \
               AND u.id NOT IN (SELECT blocker_id FROM user_blocks WHERE blocked_id = $1) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(target_uuid)
        .fetch_optional(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "SELECT u.id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, \
                    u.public_key_x25519, u.avatar_url, \
                    u.bio, u.mood_emoji, u.mood_text, u.is_verified_real_user, u.is_private, \
                    f.id AS friendship_id, f.requester_id, f.status, f.relation_type \
             FROM users u \
             LEFT JOIN friendships f ON ( \
                 (f.requester_id = $1 AND f.addressee_id = u.id) \
                 OR (f.requester_id = u.id AND f.addressee_id = $1) \
             ) AND f.status IN ('pending', 'accepted') \
             WHERE LOWER(COALESCE(NULLIF(TRIM(u.handle), ''), u.username)) = LOWER($2) \
               AND u.id NOT IN (SELECT blocked_id FROM user_blocks WHERE blocker_id = $1) \
               AND u.id NOT IN (SELECT blocker_id FROM user_blocks WHERE blocked_id = $1) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(cleaned)
        .fetch_optional(&state.db.pg_pool)
        .await?
    };

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Không tìm thấy tài khoản tương ứng".to_string(),
        ));
    };

    let uid: Uuid = row.try_get("id")?;
    let friendship_id: Option<Uuid> = row.try_get("friendship_id").ok().flatten();
    let status: Option<String> = row.try_get("status").ok().flatten();
    let relation_type: Option<String> = row.try_get("relation_type").ok().flatten();
    let requester_id: Option<Uuid> = row.try_get("requester_id").ok().flatten();

    let is_couple_partner = if uid != auth.user_id {
        find_active_partner_id(&state, auth.user_id).await? == Some(uid)
    } else {
        false
    };

    let relation_status = if uid == auth.user_id {
        "self".to_string()
    } else if is_couple_partner {
        "accepted".to_string()
    } else {
        match status.as_deref() {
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
    let is_private: bool = row.try_get("is_private").unwrap_or(false);
    let is_online = if can_view_sensitive {
        if uid == auth.user_id {
            true
        } else {
            let online_flags = check_online_flags(&state, &[uid]).await;
            online_flags.first().copied().unwrap_or(false)
        }
    } else {
        false
    };

    let live_hosts =
        crate::handlers::live::load_active_live_hosts_map(&state.db.pg_pool, &[uid]).await;
    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UserSearchResultDto {
            id: uid,
            username: row.try_get("public_handle")?,
            display_name: row.try_get("display_name")?,
            public_key_x25519: if can_view_sensitive {
                row.try_get("public_key_x25519")?
            } else {
                String::new()
            },
            avatar_url: row.try_get("avatar_url").ok().flatten(),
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
        })),
    ))
}

fn normalize_and_validate_handle(raw: &str) -> AppResult<String> {
    let normalized = raw.trim().trim_start_matches('@').trim().to_lowercase();
    let len = normalized.chars().count();
    if !(3..=15).contains(&len) {
        return Err(AppError::BadRequest(
            "Tên người dùng phải có độ dài từ 3 đến 15 ký tự.".to_string(),
        ));
    }
    if !normalized
        .chars()
        .all(|ch| ch.is_ascii_lowercase() || ch.is_ascii_digit() || ch == '_')
    {
        return Err(AppError::BadRequest(
            "Tên người dùng chỉ được chứa chữ thường không dấu, chữ số và dấu gạch dưới (3–15 ký tự)."
                .to_string(),
        ));
    }
    Ok(normalized)
}

pub(crate) async fn check_sensitive_action_cooldown(
    state: &AppState,
    user_id: Uuid,
) -> AppResult<Option<Response>> {
    if state.config.sensitive_action_cooldown_days <= 0 {
        return Ok(None);
    }

    let locked_until: Option<DateTime<Utc>> =
        sqlx::query_scalar("SELECT sensitive_change_locked_until FROM users WHERE id = $1")
            .bind(user_id)
            .fetch_optional(&state.db.pg_pool)
            .await?
            .flatten();

    if let Some(unlock_at) = locked_until
        && unlock_at > Utc::now() {
            let resp = (
                StatusCode::FORBIDDEN,
                Json(serde_json::json!({
                    "success": false,
                    "data": serde_json::Value::Null,
                    "error_code": "SENSITIVE_ACTION_COOLDOWN",
                    "unlock_at": unlock_at.to_rfc3339(),
                    "message": "Tài khoản đang trong thời gian đóng băng 7 ngày đối với thao tác nhạy cảm do đăng nhập từ thiết bị mới.",
                })),
            )
                .into_response();
            return Ok(Some(resp));
        }
    Ok(None)
}

/// PUT /api/v1/users/me/handle -> Update public @handle (enforces 7-day ERR_HANDLE_COOLDOWN)
pub async fn update_my_handle(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateHandleRequest>,
) -> AppResult<Response> {
    if state.config.enforce_sensitive_cooldown_on_handle
        && let Some(blocked) = check_sensitive_action_cooldown(&state, auth.user_id).await?
    {
        return Ok(blocked);
    }
    let new_handle = normalize_and_validate_handle(&payload.new_handle)?;

    let user_row = sqlx::query(
        "SELECT COALESCE(NULLIF(TRIM(handle), ''), username) AS current_handle, handle_updated_at \
         FROM users \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy người dùng".to_string()))?;

    let current_handle: String = user_row.try_get("current_handle")?;
    let handle_updated_at: Option<DateTime<Utc>> =
        user_row.try_get("handle_updated_at").ok().flatten();
    let now = Utc::now();

    if let Some(last_updated) = handle_updated_at {
        let next_available_at = last_updated + chrono::Duration::days(7);
        if now < next_available_at {
            let body = ApiResponse {
                success: false,
                data: Some(HandleRateLimitErrorData {
                    handle_updated_at: last_updated,
                    next_available_at,
                }),
                error_code: Some("ERR_HANDLE_COOLDOWN".to_string()),
                message: Some(format!(
                    "Bạn chỉ có thể đổi tên người dùng 7 ngày một lần. Thời điểm được phép đổi tiếp: {}",
                    next_available_at.to_rfc3339()
                )),
            };
            return Ok((StatusCode::TOO_MANY_REQUESTS, Json(body)).into_response());
        }
    }

    if current_handle.eq_ignore_ascii_case(&new_handle) {
        let updated_ts = handle_updated_at.unwrap_or(now);
        let next_available_at = updated_ts + chrono::Duration::days(7);
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(UpdateHandleResponse {
                handle: current_handle,
                handle_updated_at: updated_ts,
                next_available_at,
            })),
        )
            .into_response());
    }

    let duplicate: bool = sqlx::query_scalar(
        "SELECT EXISTS( \
             SELECT 1 FROM users \
             WHERE id <> $1 \
               AND (LOWER(COALESCE(NULLIF(TRIM(handle), ''), username)) = $2 OR LOWER(username) = $2) \
         )",
    )
    .bind(auth.user_id)
    .bind(&new_handle)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if duplicate {
        return Err(AppError::Conflict(
            "@handle này đã có người sử dụng, vui lòng chọn @handle khác.".to_string(),
        ));
    }

    let update_res = sqlx::query(
        "UPDATE users \
         SET handle = $1, username = $1, handle_updated_at = NOW(), last_seen_at = NOW() \
         WHERE id = $2 \
         RETURNING handle, handle_updated_at",
    )
    .bind(&new_handle)
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await;

    let updated_row = match update_res {
        Ok(row) => row,
        Err(sqlx::Error::Database(db_err)) if db_err.code().as_deref() == Some("23505") => {
            return Err(AppError::Conflict(
                "Tên người dùng này đã có người sử dụng, vui lòng chọn tên khác.".to_string(),
            ));
        }
        Err(err) => return Err(AppError::Database(err)),
    };

    let saved_handle: String = updated_row
        .try_get::<Option<String>, _>("handle")
        .ok()
        .flatten()
        .unwrap_or(new_handle);
    let saved_updated_at: DateTime<Utc> = updated_row.try_get("handle_updated_at").unwrap_or(now);
    let next_available_at = saved_updated_at + chrono::Duration::days(7);

    crate::handlers::system_notifications::record_and_push_system_notification(
        &state,
        auth.user_id,
        "SECURITY_CHANGE",
        "Đã đổi tên người dùng",
        &format!("Tên người dùng của bạn đã đổi thành @{saved_handle}."),
        serde_json::json!({
            "handle": saved_handle,
            "timestamp": saved_updated_at.to_rfc3339(),
        }),
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UpdateHandleResponse {
            handle: saved_handle,
            handle_updated_at: saved_updated_at,
            next_available_at,
        })),
    )
        .into_response())
}

/// PATCH /api/v1/users/me/privacy -> Toggle Private Profile mode
pub async fn update_privacy(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdatePrivacyRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<UpdatePrivacyResponse>>)> {
    let row = sqlx::query(
        "UPDATE users \
         SET is_private = $1, last_seen_at = NOW() \
         WHERE id = $2 \
         RETURNING is_private",
    )
    .bind(payload.is_private)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let is_private: bool = row.try_get("is_private").unwrap_or(payload.is_private);
    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UpdatePrivacyResponse { is_private })),
    ))
}

/// PUT /api/users/me/profile & PATCH /api/v1/users/profile -> Update user profile
pub async fn update_my_profile(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateProfileRequest>,
) -> AppResult<Response> {
    // Khôi phục khóa E2EE từ mã PIN trên thiết bị mới cần đồng bộ lại `public_key_x25519`
    // ngay sau khi đăng nhập (auth.rs đã ghi đè khóa tạm của thiết bị mới).
    // Miễn trừ `SENSITIVE_ACTION_COOLDOWN` 7 ngày cho trường `public_key_x25519` tại đây;
    // đổi/ghi đè bản sao lưu PIN (`POST /api/v1/keys/backup`), đổi mật khẩu, @handle, CCCD
    // vẫn giữ nguyên cooldown 7 ngày và brute-force rate limit.
    let current_row = sqlx::query(
        "SELECT id, username, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, \
                nickname_for_partner, birthday, gender, profile_theme, phone_number, email, last_seen_at, created_at \
         FROM users \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(current_row) = current_row else {
        return Err(AppError::NotFound("User not found".to_string()));
    };

    let mut display_name: String = current_row.try_get("display_name")?;
    let mut bio: String = current_row.try_get("bio").unwrap_or_default();
    let mut mood_status: String = current_row.try_get("mood_status").unwrap_or_default();
    let mut avatar_url: Option<String> = current_row.try_get("avatar_url")?;
    let mut cover_url: Option<String> = current_row.try_get("cover_url").ok().flatten();
    let mut nickname_for_partner: String = current_row
        .try_get("nickname_for_partner")
        .unwrap_or_default();
    let mut birthday: Option<NaiveDate> = current_row.try_get("birthday").ok().flatten();
    let mut gender: String = current_row.try_get("gender").unwrap_or_default();
    let mut profile_theme: String = current_row
        .try_get("profile_theme")
        .unwrap_or_else(|_| "indigo".to_string());
    let mut public_key_x25519: String = current_row.try_get("public_key_x25519")?;
    let mut phone_number: Option<String> = current_row.try_get("phone_number").ok().flatten();
    let mut email: Option<String> = current_row.try_get("email").ok().flatten();

    if let Some(new_name) = payload.display_name {
        let trimmed = new_name.trim();
        if trimmed.is_empty() || trimmed.chars().count() > 64 {
            return Err(AppError::BadRequest(
                "Tên hiển thị phải từ 1 đến 64 ký tự".to_string(),
            ));
        }
        display_name = trimmed.to_string();
    }

    if let Some(new_bio) = payload.bio {
        let trimmed = new_bio.trim();
        if trimmed.chars().count() > 160 {
            return Err(AppError::BadRequest(
                "Tiểu sử không được vượt quá 160 ký tự".to_string(),
            ));
        }
        bio = trimmed.to_string();
    }

    if let Some(new_mood) = payload.mood_status {
        let trimmed = new_mood.trim();
        if trimmed.chars().count() > 64 {
            return Err(AppError::BadRequest(
                "Tâm trạng không được vượt quá 64 ký tự".to_string(),
            ));
        }
        mood_status = trimmed.to_string();
    }

    if let Some(new_avatar) = payload.avatar_url {
        let trimmed = new_avatar.trim();
        avatar_url = if trimmed.is_empty() {
            None
        } else {
            Some(trimmed.to_string())
        };
    }

    if let Some(new_cover) = payload.cover_url {
        let trimmed = new_cover.trim();
        cover_url = if trimmed.is_empty() {
            None
        } else {
            Some(trimmed.to_string())
        };
    }

    if let Some(new_nick) = payload.nickname_for_partner {
        let trimmed = new_nick.trim();
        if trimmed.chars().count() > 64 {
            return Err(AppError::BadRequest(
                "Biệt danh cho người yêu không được quá 64 ký tự".to_string(),
            ));
        }
        nickname_for_partner = trimmed.to_string();
    }

    if let Some(new_bday) = payload.birthday {
        birthday = Some(new_bday);
    }

    if let Some(new_gender) = payload.gender {
        gender = new_gender.trim().to_string();
    }

    if let Some(new_theme) = payload.profile_theme {
        let trimmed = new_theme.trim().to_lowercase();
        if !trimmed.is_empty() {
            profile_theme = trimmed;
        }
    }

    if let Some(new_key) = payload.public_key_x25519 {
        let trimmed = new_key.trim();
        crate::handlers::auth::validate_public_key_x25519(trimmed)?;
        public_key_x25519 = trimmed.to_string();
    }

    if let Some(new_phone) = payload.phone_number {
        let normalized = new_phone
            .trim()
            .chars()
            .filter(|c| c.is_ascii_digit() || *c == '+')
            .collect::<String>();
        if normalized.is_empty() {
            phone_number = None;
        } else {
            let digits_valid = if let Some(rest) = normalized.strip_prefix("+84") {
                rest.len() >= 9 && rest.len() <= 10 && rest.chars().all(|c| c.is_ascii_digit())
            } else if let Some(rest) = normalized.strip_prefix('0') {
                rest.len() >= 9 && rest.len() <= 10 && rest.chars().all(|c| c.is_ascii_digit())
            } else {
                false
            };
            if !digits_valid {
                return Err(AppError::BadRequest(
                    "Số điện thoại không hợp lệ (hỗ trợ đầu số 0... hoặc +84..., 10–11 chữ số)."
                        .to_string(),
                ));
            }
            phone_number = Some(normalized);
        }
    }

    if let Some(new_email) = payload.email {
        let normalized = new_email.trim().to_lowercase();
        if normalized.is_empty() {
            email = None;
        } else {
            let parts: Vec<&str> = normalized.split('@').collect();
            let is_valid = parts.len() == 2
                && !parts[0].is_empty()
                && !parts[1].is_empty()
                && parts[1].contains('.')
                && !parts[1].starts_with('.')
                && !parts[1].ends_with('.')
                && normalized.len() <= 255
                && !normalized.contains(' ');
            if !is_valid {
                return Err(AppError::BadRequest(
                    "Định dạng Email không hợp lệ.".to_string(),
                ));
            }
            email = Some(normalized);
        }
    }

    let updated_row = sqlx::query(
        "UPDATE users \
         SET display_name = $1, bio = $2, mood_status = $3, avatar_url = $4, cover_url = $5, \
             nickname_for_partner = $6, birthday = $7, gender = $8, profile_theme = $9, \
             public_key_x25519 = $10, phone_number = $11, email = $12, last_seen_at = NOW() \
         WHERE id = $13 \
         RETURNING id, username, handle, handle_updated_at, display_name, public_key_x25519, avatar_url, cover_url, bio, mood_status, \
                   nickname_for_partner, birthday, gender, profile_theme, is_verified_real_user, is_private, \
                   phone_number, email, last_seen_at, created_at",
    )
    .bind(&display_name)
    .bind(&bio)
    .bind(&mood_status)
    .bind(&avatar_url)
    .bind(&cover_url)
    .bind(&nickname_for_partner)
    .bind(birthday)
    .bind(&gender)
    .bind(&profile_theme)
    .bind(&public_key_x25519)
    .bind(&phone_number)
    .bind(&email)
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let profile = row_to_user_profile(&updated_row)?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(profile))).into_response())
}

/// POST /api/v1/users/avatar -> Upload avatar image
pub async fn upload_avatar(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedMediaResponse>>)> {
    if body.is_empty() {
        return Err(AppError::BadRequest(
            "Ảnh đại diện tải lên bị trống".to_string(),
        ));
    }
    if body.len() > MAX_AVATAR_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Ảnh vượt quá giới hạn 500KB".to_string(),
        ));
    }

    let Some(detected) = DetectedImageType::detect(&body) else {
        return Err(AppError::BadRequest(
            "Định dạng ảnh không hợp lệ (hỗ trợ WebP, JPEG, PNG)".to_string(),
        ));
    };

    let dir = state.config.upload_dir.join("avatars");
    tokio::fs::create_dir_all(&dir)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to prepare avatar upload dir: {err}")))?;

    let file_id = Uuid::now_v7();
    let filename = format!("{file_id}.{}", detected.extension());
    let full_path = dir.join(&filename);
    let size_bytes = body.len();

    tokio::fs::write(&full_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to save avatar image: {err}")))?;

    let image_url = format!("/uploads/avatars/{filename}");

    // Also automatically update user avatar_url
    let _ = sqlx::query("UPDATE users SET avatar_url = $1, last_seen_at = NOW() WHERE id = $2")
        .bind(&image_url)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedMediaResponse {
            image_url,
            size_bytes,
        })),
    ))
}

/// GET /uploads/avatars/{filename} & GET /media/avatars/{filename} -> Stream avatar file (Range-supported)
pub async fn serve_avatar_upload(
    State(state): State<AppState>,
    Extension(_auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let Some(content_type) = validate_avatar_image_filename(&filename) else {
        return Err(AppError::BadRequest(
            "Tên file ảnh không hợp lệ".to_string(),
        ));
    };

    let safe_path = state.config.upload_dir.join("avatars").join(&filename);
    let range_header = headers
        .get(axum::http::header::RANGE)
        .and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=31536000, immutable",
        "File không tồn tại",
    )
    .await
}

const MAX_COVER_UPLOAD_BYTES: usize = 2 * 1024 * 1024; // 2MB

/// POST /api/v1/users/cover & POST /api/users/me/cover -> Upload cover photo
pub async fn upload_cover(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedMediaResponse>>)> {
    if body.is_empty() {
        return Err(AppError::BadRequest("Ảnh bìa tải lên bị trống".to_string()));
    }
    if body.len() > MAX_COVER_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Ảnh bìa vượt quá giới hạn 2MB".to_string(),
        ));
    }

    let Some(detected) = DetectedImageType::detect(&body) else {
        return Err(AppError::BadRequest(
            "Định dạng ảnh không hợp lệ (hỗ trợ WebP, JPEG, PNG)".to_string(),
        ));
    };

    let dir = state.config.upload_dir.join("covers");
    tokio::fs::create_dir_all(&dir)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to prepare cover upload dir: {err}")))?;

    let file_id = Uuid::now_v7();
    let filename = format!("{file_id}.{}", detected.extension());
    let full_path = dir.join(&filename);
    let size_bytes = body.len();

    tokio::fs::write(&full_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to save cover image: {err}")))?;

    let image_url = format!("/uploads/covers/{filename}");

    // Also automatically update user cover_url
    let _ = sqlx::query("UPDATE users SET cover_url = $1, last_seen_at = NOW() WHERE id = $2")
        .bind(&image_url)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedMediaResponse {
            image_url,
            size_bytes,
        })),
    ))
}

/// GET /uploads/covers/{filename} & GET /media/covers/{filename} -> Stream cover file (Range-supported)
pub async fn serve_cover_upload(
    State(state): State<AppState>,
    Extension(_auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let Some(content_type) = validate_avatar_image_filename(&filename) else {
        return Err(AppError::BadRequest(
            "Tên file ảnh bìa không hợp lệ".to_string(),
        ));
    };

    let safe_path = state.config.upload_dir.join("covers").join(&filename);
    let range_header = headers
        .get(axum::http::header::RANGE)
        .and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=31536000, immutable",
        "File không tồn tại",
    )
    .await
}

/// POST /api/v1/users/change-password -> Change account password
pub async fn change_password(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<ChangePasswordRequest>,
) -> AppResult<Response> {
    if let Some(blocked) = check_sensitive_action_cooldown(&state, auth.user_id).await? {
        return Ok(blocked);
    }
    validate_password(&payload.new_password)?;

    let user_row = sqlx::query("SELECT password_hash FROM users WHERE id = $1")
        .bind(auth.user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::NotFound("Tài khoản không tồn tại".to_string()));
    };

    let current_hash: String = user_row.try_get("password_hash")?;
    let valid_old = verify_password_argon2(payload.current_password, current_hash).await?;
    if !valid_old {
        return Err(AppError::Unauthorized(
            "Mật khẩu hiện tại không chính xác".to_string(),
        ));
    }

    let new_hash = hash_password_argon2id(payload.new_password).await?;
    sqlx::query("UPDATE users SET password_hash = $1, last_seen_at = NOW() WHERE id = $2")
        .bind(&new_hash)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    crate::handlers::auth::revoke_all_user_sessions_and_tokens(&state, auth.user_id).await;

    crate::handlers::system_notifications::record_and_push_system_notification(
        &state,
        auth.user_id,
        "SECURITY_CHANGE",
        "Mật khẩu tài khoản đã được thay đổi",
        "Mật khẩu của bạn vừa được cập nhật. Tất cả phiên đăng nhập cũ đã được thu hồi.",
        serde_json::json!({
            "timestamp": Utc::now().to_rfc3339(),
        }),
    )
    .await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))).into_response())
}

/// GET /api/v1/users/sessions -> List active sessions (1 latest active session per device_id)
pub async fn list_sessions(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<UserSessionDto>>>)> {
    let rows = sqlx::query(
        "SELECT DISTINCT ON (us.device_id)
             us.id,
             us.jti,
             us.device_id,
             COALESCE(
                 NULLIF(NULLIF(TRIM(us.device_model), ''), 'Client Device'),
                 NULLIF(TRIM(CONCAT(ud.manufacturer, ' ', ud.model)), ''),
                 NULLIF(TRIM(ud.model), ''),
                 us.device_model
             ) AS resolved_device_model,
             COALESCE(NULLIF(TRIM(us.platform), ''), NULLIF(TRIM(ud.platform), ''), 'android') AS platform,
             COALESCE(NULLIF(TRIM(us.ip_address), ''), NULLIF(TRIM(ud.last_ip), ''), '') AS ip_address,
             us.created_at,
             COALESCE(us.last_active_at, us.created_at) AS last_active_at,
             us.expires_at
         FROM user_sessions us
         LEFT JOIN user_devices ud ON ud.device_id = us.device_id
         WHERE us.user_id = $1 AND us.expires_at > NOW()
         ORDER BY us.device_id, COALESCE(us.last_active_at, us.created_at) DESC, us.created_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut sessions = Vec::with_capacity(rows.len());
    for row in rows {
        let dev_id: String = row.try_get("device_id")?;
        let is_current = dev_id == auth.device_id;
        sessions.push(UserSessionDto {
            id: row.try_get("id")?,
            jti: row.try_get("jti")?,
            device_id: dev_id,
            device_model: row.try_get("resolved_device_model")?,
            platform: row.try_get("platform")?,
            ip_address: row.try_get("ip_address")?,
            is_current,
            created_at: row.try_get("created_at")?,
            last_active_at: row.try_get("last_active_at").ok(),
            expires_at: row.try_get("expires_at")?,
        });
    }

    sessions.sort_by(|a, b| {
        b.is_current
            .cmp(&a.is_current)
            .then_with(|| b.last_active_at.cmp(&a.last_active_at))
    });

    Ok((StatusCode::OK, Json(ApiResponse::ok(sessions))))
}

/// DELETE /api/v1/users/sessions/{session_id} -> Revoke a session
pub async fn revoke_session(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(session_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let row =
        sqlx::query("SELECT jti, device_id FROM user_sessions WHERE id = $1 AND user_id = $2")
            .bind(session_id)
            .bind(auth.user_id)
            .fetch_optional(&state.db.pg_pool)
            .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Phiên đăng nhập không tồn tại".to_string(),
        ));
    };

    let jti: Uuid = row.try_get("jti")?;
    let device_id: String = row.try_get("device_id")?;
    let redis_key = format!("refresh:{}:{jti}", auth.user_id);
    let revoked_jti_key = format!("revoked_jti:{jti}");
    let revoked_device_after_key = format!("revoked_device_after:{}:{device_id}", auth.user_id);
    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(&redis_key)
            .query_async(&mut conn)
            .await;
        let _: Result<String, _> = redis::cmd("SET")
            .arg(&revoked_jti_key)
            .arg("1")
            .arg("EX")
            .arg(crate::jwt::ACCESS_TOKEN_TTL_SECS)
            .query_async(&mut conn)
            .await;
        let _: Result<String, _> = redis::cmd("SET")
            .arg(&revoked_device_after_key)
            .arg(Utc::now().timestamp())
            .arg("EX")
            .arg(crate::jwt::ACCESS_TOKEN_TTL_SECS)
            .query_async(&mut conn)
            .await;
    }

    sqlx::query("DELETE FROM user_sessions WHERE id = $1 AND user_id = $2")
        .bind(session_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

/// GET /api/v1/users/blocks -> List blocked users
pub async fn list_blocked_users(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<BlockedUserDto>>>)> {
    let rows = sqlx::query(
        "SELECT u.id, COALESCE(NULLIF(TRIM(u.handle), ''), u.username) AS public_handle, u.display_name, u.avatar_url, b.created_at AS blocked_at \
         FROM user_blocks b \
         JOIN users u ON u.id = b.blocked_id \
         WHERE b.blocker_id = $1 \
         ORDER BY b.created_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut list = Vec::with_capacity(rows.len());
    for row in rows {
        list.push(BlockedUserDto {
            id: row.try_get("id")?,
            username: row.try_get("public_handle")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url")?,
            blocked_at: row.try_get("blocked_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(list))))
}

/// POST /api/v1/users/blocks -> Block a user
pub async fn block_user(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<BlockUserRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    if payload.target_user_id == auth.user_id {
        return Err(AppError::BadRequest(
            "Không thể tự chặn chính mình".to_string(),
        ));
    }

    sqlx::query(
        "INSERT INTO user_blocks (blocker_id, blocked_id) \
         VALUES ($1, $2) \
         ON CONFLICT (blocker_id, blocked_id) DO NOTHING",
    )
    .bind(auth.user_id)
    .bind(payload.target_user_id)
    .execute(&state.db.pg_pool)
    .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

/// DELETE /api/v1/users/blocks/{target_user_id} -> Unblock a user
pub async fn unblock_user(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(target_user_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    sqlx::query("DELETE FROM user_blocks WHERE blocker_id = $1 AND blocked_id = $2")
        .bind(auth.user_id)
        .bind(target_user_id)
        .execute(&state.db.pg_pool)
        .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

/// POST /api/v1/users/delete-account -> Delete account with password verification
pub async fn delete_account(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<DeleteAccountRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let user_row = sqlx::query("SELECT password_hash FROM users WHERE id = $1")
        .bind(auth.user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(user_row) = user_row else {
        return Err(AppError::NotFound("Tài khoản không tồn tại".to_string()));
    };

    let current_hash: String = user_row.try_get("password_hash")?;
    let valid = verify_password_argon2(payload.password, current_hash).await?;
    if !valid {
        return Err(AppError::Unauthorized(
            "Mật khẩu xác nhận không chính xác".to_string(),
        ));
    }

    // Delete user from DB (Cascades messages, posts, reactions, comments, couples, blocks, sessions)
    sqlx::query("DELETE FROM users WHERE id = $1")
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    // Revoke all refresh tokens & access tokens immediately and clear online presence
    crate::handlers::auth::revoke_all_user_sessions_and_tokens(&state, auth.user_id).await;

    crate::handlers::system_notifications::record_and_push_system_notification(
        &state,
        auth.user_id,
        "SECURITY_CHANGE",
        "Tài khoản đã được xóa",
        "Tài khoản Meyin của bạn đã được xóa vĩnh viễn. Tất cả phiên đăng nhập đã được thu hồi.",
        serde_json::json!({
            "action": "account_deleted",
            "timestamp": Utc::now().to_rfc3339(),
        }),
    )
    .await;
    let presence_key = format!("presence:{}", auth.user_id);
    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(&presence_key)
            .query_async(&mut conn)
            .await;
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

// ==========================================
// MOOD & STATUS HANDLERS & REAL-TIME BROADCAST
// ==========================================

pub async fn save_and_broadcast_user_mood(
    state: &AppState,
    user_id: Uuid,
    emoji: &str,
    status_text: &str,
) -> AppResult<UserMoodDto> {
    let emoji = emoji.trim();
    let status_text = status_text.trim();
    if emoji.is_empty() || emoji.chars().count() > 16 {
        return Err(AppError::BadRequest(
            "Biểu tượng cảm xúc không hợp lệ (tối đa 16 ký tự)".to_string(),
        ));
    }
    if status_text.chars().count() > 64 {
        return Err(AppError::BadRequest(
            "Trạng thái không được vượt quá 64 ký tự".to_string(),
        ));
    }

    let now = Utc::now();
    let mood_dto = UserMoodDto {
        user_id,
        emoji: emoji.to_string(),
        status_text: status_text.to_string(),
        updated_at: now,
    };

    // 1. Cache in Redis for instant <1ms retrieval
    let redis_key = format!("user_mood:{user_id}");
    if let Ok(json_str) = serde_json::to_string(&mood_dto) {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<(), _> = redis::cmd("SET")
            .arg(&redis_key)
            .arg(&json_str)
            .query_async(&mut conn)
            .await;
    }

    // 2. Persist in PostgreSQL
    let mood_combined = format!("{emoji} {status_text}").trim().to_string();
    let _ = sqlx::query(
        "UPDATE users \
         SET mood_emoji = $1, mood_text = $2, mood_status = $3, mood_updated_at = $4, last_seen_at = NOW() \
         WHERE id = $5",
    )
    .bind(emoji)
    .bind(status_text)
    .bind(&mood_combined)
    .bind(now)
    .bind(user_id)
    .execute(&state.db.pg_pool)
    .await;

    // 3. Find partner (if couple exists and is ACTIVE)
    let partner_id: Option<Uuid> = {
        let couple_row = sqlx::query(
            "SELECT user_1_id, user_2_id FROM couples \
             WHERE (user_1_id = $1 OR user_2_id = $1) AND status IN ('ACTIVE', 'MARRIED') LIMIT 1",
        )
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await
        .ok()
        .flatten();

        couple_row.and_then(|row| {
            let u1: Uuid = row.try_get("user_1_id").ok()?;
            let u2: Option<Uuid> = row.try_get("user_2_id").ok().flatten();
            if u1 == user_id {
                u2
            } else {
                Some(u1)
            }
        })
    };

    // 4. Broadcast MOOD_UPDATED event via Redis Pub/Sub
    let event = WsEvent::MoodUpdated {
        user_id,
        emoji: emoji.to_string(),
        status_text: status_text.to_string(),
        updated_at: now,
    };

    if let Ok(encoded) = serde_json::to_string(&event) {
        let mut conn = state.db.redis_conn.clone();
        // Send to partner's user channel
        if let Some(pid) = partner_id {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{pid}"))
                .arg(&encoded)
                .query_async(&mut conn)
                .await;
        }
        // Echo to user's own channel (for multi-device sync or instant local confirmation)
        let _: Result<i64, _> = redis::cmd("PUBLISH")
            .arg(format!("user_channel:{user_id}"))
            .arg(&encoded)
            .query_async(&mut conn)
            .await;
    }

    Ok(mood_dto)
}

pub async fn get_user_mood_internal(
    state: &AppState,
    user_id: Uuid,
) -> AppResult<Option<UserMoodDto>> {
    let redis_key = format!("user_mood:{user_id}");
    {
        let mut conn = state.db.redis_conn.clone();
        let cached_opt: Result<Option<String>, _> = redis::cmd("GET")
            .arg(&redis_key)
            .query_async(&mut conn)
            .await;
        if let Ok(Some(cached_json)) = cached_opt
            && let Ok(mood) = serde_json::from_str::<UserMoodDto>(&cached_json)
        {
            return Ok(Some(mood));
        }
    }

    let row = sqlx::query("SELECT mood_emoji, mood_text, mood_updated_at FROM users WHERE id = $1")
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    if let Some(row) = row {
        let emoji: String = row.try_get("mood_emoji").unwrap_or_default();
        let status_text: String = row.try_get("mood_text").unwrap_or_default();
        let updated_at: Option<DateTime<Utc>> = row.try_get("mood_updated_at").ok().flatten();

        if !emoji.is_empty() || !status_text.is_empty() {
            let mood = UserMoodDto {
                user_id,
                emoji,
                status_text,
                updated_at: updated_at.unwrap_or_else(Utc::now),
            };
            if let Ok(json_str) = serde_json::to_string(&mood) {
                let mut conn = state.db.redis_conn.clone();
                let _: Result<(), _> = redis::cmd("SET")
                    .arg(&redis_key)
                    .arg(&json_str)
                    .query_async(&mut conn)
                    .await;
            }
            return Ok(Some(mood));
        }
    }

    Ok(None)
}

/// POST /api/user/mood -> Update user mood and broadcast MOOD_UPDATED
pub async fn update_my_mood(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateMoodRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<UserMoodDto>>)> {
    let mood =
        save_and_broadcast_user_mood(&state, auth.user_id, &payload.emoji, &payload.status_text)
            .await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(mood))))
}

/// GET /api/user/mood -> Get my current mood
pub async fn get_my_mood(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Option<UserMoodDto>>>)> {
    let mood = get_user_mood_internal(&state, auth.user_id).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(mood))))
}

/// GET /api/user/mood/{user_id} -> Get target user's current mood
pub async fn get_target_user_mood(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(target_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<Option<UserMoodDto>>>)> {
    if target_id != auth.user_id {
        let is_blocked = sqlx::query(
            "SELECT 1 FROM user_blocks \
             WHERE (blocker_id = $1 AND blocked_id = $2) \
                OR (blocker_id = $2 AND blocked_id = $1) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(target_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
        if is_blocked.is_some() {
            return Err(AppError::Forbidden(
                "Không thể xem trạng thái này do thiết lập chặn giữa hai tài khoản".to_string(),
            ));
        }

        let has_relation = sqlx::query_scalar::<_, i32>(
            "SELECT 1 FROM friendships \
             WHERE LOWER(status) = 'accepted' \
               AND ((requester_id = $1 AND addressee_id = $2) OR (requester_id = $2 AND addressee_id = $1)) \
             UNION ALL \
             SELECT 1 FROM couples \
             WHERE status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
               AND ((user_1_id = $1 AND user_2_id = $2) OR (user_1_id = $2 AND user_2_id = $1)) \
             LIMIT 1",
        )
        .bind(auth.user_id)
        .bind(target_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .is_some();
        if !has_relation {
            return Err(AppError::Forbidden(
                "Chỉ bạn bè hoặc người yêu mới có thể xem trạng thái này".to_string(),
            ));
        }
    }

    let mood = get_user_mood_internal(&state, target_id).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(mood))))
}

/// GET /api/v1/users/moods/friends -> Danh sách trạng thái ghim ngắn (mood/status) của bạn bè & couple
pub async fn list_friends_moods(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<FriendMoodStatusDto>>>)> {
    let rows = sqlx::query(
        "WITH related_users AS ( \
             SELECT CASE WHEN c.user_1_id = $1 THEN c.user_2_id ELSE c.user_1_id END AS peer_id, \
                    TRUE AS is_couple \
             FROM couples c \
             WHERE c.status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
               AND (c.user_1_id = $1 OR c.user_2_id = $1) \
             UNION ALL \
             SELECT CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END AS peer_id, \
                    FALSE AS is_couple \
             FROM friendships f \
             WHERE LOWER(f.status) = 'accepted' \
               AND (f.requester_id = $1 OR f.addressee_id = $1) \
         ), \
         dedup AS ( \
             SELECT peer_id, BOOL_OR(is_couple) AS is_couple \
             FROM related_users \
             WHERE peer_id <> $1 \
             GROUP BY peer_id \
         ) \
         SELECT u.id, u.username, u.display_name, u.avatar_url, \
                COALESCE(u.mood_emoji, '') AS mood_emoji, \
                COALESCE(u.mood_text, '') AS mood_text, \
                u.mood_updated_at, \
                d.is_couple, \
                (u.last_seen_at IS NOT NULL AND u.last_seen_at >= NOW() - INTERVAL '3 minutes') AS is_online \
         FROM dedup d \
         INNER JOIN users u ON u.id = d.peer_id \
         WHERE COALESCE(u.account_status, 'active') = 'active' \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = u.id) \
                  OR (b.blocker_id = u.id AND b.blocked_id = $1) \
           ) \
         ORDER BY d.is_couple DESC, \
                  (NULLIF(TRIM(COALESCE(u.mood_text, '')), '') IS NOT NULL OR NULLIF(TRIM(COALESCE(u.mood_emoji, '')), '') IS NOT NULL) DESC, \
                  u.mood_updated_at DESC NULLS LAST, \
                  u.last_seen_at DESC NULLS LAST \
         LIMIT 50",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut items = Vec::with_capacity(rows.len());
    for row in rows {
        let raw_avatar: Option<String> = row.try_get("avatar_url").ok().flatten();
        let avatar_url = raw_avatar
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|s| sign_media_url_or_passthrough(&*state.media_storage, s));
        items.push(FriendMoodStatusDto {
            user_id: row.try_get("id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url,
            emoji: row.try_get("mood_emoji").unwrap_or_default(),
            status_text: row.try_get("mood_text").unwrap_or_default(),
            updated_at: row.try_get("mood_updated_at").ok().flatten(),
            is_couple: row.try_get("is_couple").unwrap_or(false),
            is_online: row.try_get("is_online").unwrap_or(false),
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(items))))
}

// ==========================================
// CCCD REAL-USER VERIFICATION (PRIVACY-FIRST)
// ==========================================

const VALID_VN_PROVINCE_CODES: &[u16] = &[
    1, 2, 4, 6, 8, 10, 11, 12, 14, 15, 17, 19, 20, 22, 24, 25, 26, 27, 30, 31, 33, 34, 35, 36, 37,
    38, 40, 42, 44, 45, 46, 48, 49, 51, 52, 54, 56, 58, 60, 62, 64, 66, 67, 68, 70, 72, 74, 75, 77,
    79, 80, 82, 83, 84, 86, 87, 89, 91, 92, 93, 94, 95, 96,
];

fn compute_cccd_hash(cccd_number: &str) -> String {
    hex::encode(Sha256::digest(cccd_number.trim().as_bytes()))
}

fn normalize_cccd_full_name(raw: &str) -> String {
    raw.split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

fn compute_cccd_full_name_hash(raw: &str) -> Option<String> {
    let normalized = normalize_cccd_full_name(raw);
    if normalized.is_empty() {
        None
    } else {
        Some(hex::encode(Sha256::digest(normalized.as_bytes())))
    }
}

fn validate_and_extract_cccd_number(
    payload: &VerifyCccdRequest,
) -> AppResult<(String, Option<String>)> {
    let mut birth_year_hint = payload.birth_year;
    let mut expected_is_female: Option<bool> = None;
    let mut extracted_full_name: Option<String> = payload
        .full_name
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);

    let raw_number = if let Some(qr) = payload
        .qr_payload
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        // Standard Vietnamese chip CCCD QR format:
        // <12-digit CCCD>|<old CMND>|<full name>|<DDMMYYYY>|<Nam/Nữ>|<address>|<issue DDMMYYYY>
        let parts: Vec<&str> = qr.split('|').collect();
        if parts.len() < 5 {
            return Err(AppError::BadRequest(
                "Mã QR CCCD không đúng định dạng chuẩn gắn chip".to_string(),
            ));
        }

        if let Some(qr_name) = parts.get(2).map(|s| s.trim()).filter(|s| !s.is_empty()) {
            extracted_full_name = Some(qr_name.to_string());
        }

        let dob_raw = parts.get(3).map(|s| s.trim()).unwrap_or("");
        if !dob_raw.is_empty() {
            if dob_raw.len() != 8 || !dob_raw.bytes().all(|b| b.is_ascii_digit()) {
                return Err(AppError::BadRequest(
                    "Ngày sinh trong mã QR CCCD không hợp lệ".to_string(),
                ));
            }
            let day: u32 = dob_raw[0..2]
                .parse()
                .map_err(|_| AppError::BadRequest("Ngày sinh QR không hợp lệ".to_string()))?;
            let month: u32 = dob_raw[2..4]
                .parse()
                .map_err(|_| AppError::BadRequest("Tháng sinh QR không hợp lệ".to_string()))?;
            let year: i32 = dob_raw[4..8]
                .parse()
                .map_err(|_| AppError::BadRequest("Năm sinh QR không hợp lệ".to_string()))?;
            if NaiveDate::from_ymd_opt(year, month, day).is_none() {
                return Err(AppError::BadRequest(
                    "Ngày tháng năm sinh trong mã QR CCCD không tồn tại".to_string(),
                ));
            }
            birth_year_hint = Some(year);
        }

        let gender_raw = parts
            .get(4)
            .map(|s| s.trim().to_lowercase())
            .unwrap_or_default();
        if !gender_raw.is_empty() {
            if gender_raw == "nam" || gender_raw == "male" {
                expected_is_female = Some(false);
            } else if gender_raw == "nữ" || gender_raw == "nu" || gender_raw == "female" {
                expected_is_female = Some(true);
            }
        }

        parts[0].trim().to_string()
    } else if let Some(num) = payload
        .cccd_number
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        num.to_string()
    } else {
        return Err(AppError::BadRequest(
            "Vui lòng cung cấp dữ liệu quét QR hoặc số CCCD 12 chữ số".to_string(),
        ));
    };

    if raw_number.len() != 12 || !raw_number.bytes().all(|b| b.is_ascii_digit()) {
        return Err(AppError::BadRequest(
            "Số CCCD phải gồm đúng 12 chữ số".to_string(),
        ));
    }

    let province_code: u16 = raw_number[0..3]
        .parse()
        .map_err(|_| AppError::BadRequest("Mã tỉnh/thành trên CCCD không hợp lệ".to_string()))?;
    if !VALID_VN_PROVINCE_CODES.contains(&province_code) {
        return Err(AppError::BadRequest(
            "Mã tỉnh/thành trên CCCD không thuộc danh mục hợp lệ".to_string(),
        ));
    }

    let century_gender_digit: u8 = raw_number[3..4]
        .parse()
        .map_err(|_| AppError::BadRequest("Mã thế kỷ/giới tính CCCD không hợp lệ".to_string()))?;
    let (century_base, is_female) = match century_gender_digit {
        0 => (1900_i32, false),
        1 => (1900_i32, true),
        2 => (2000_i32, false),
        3 => (2000_i32, true),
        _ => {
            return Err(AppError::BadRequest(
                "Mã thế kỷ/giới tính (chữ số thứ 4) trên CCCD không hợp lệ".to_string(),
            ));
        }
    };

    if let Some(qr_female) = expected_is_female
        && qr_female != is_female {
            return Err(AppError::BadRequest(
                "Thông tin giới tính không khớp với mã số CCCD".to_string(),
            ));
        }

    let yy: i32 = raw_number[4..6]
        .parse()
        .map_err(|_| AppError::BadRequest("Mã năm sinh trên CCCD không hợp lệ".to_string()))?;
    let cccd_birth_year = century_base + yy;
    let current_year = Utc::now().year();

    if cccd_birth_year < 1900 || cccd_birth_year > current_year {
        return Err(AppError::BadRequest(
            "Năm sinh suy ra từ CCCD không hợp lệ".to_string(),
        ));
    }
    if current_year - cccd_birth_year < 13 {
        return Err(AppError::BadRequest(
            "Chủ thẻ CCCD phải từ 13 tuổi trở lên".to_string(),
        ));
    }

    if let Some(hint_year) = birth_year_hint
        && hint_year != cccd_birth_year {
            return Err(AppError::BadRequest(
                "Năm sinh không khớp với mã năm sinh trên số CCCD".to_string(),
            ));
        }

    Ok((raw_number, extracted_full_name))
}

/// POST /api/account/verify-cccd & POST /api/v1/account/verify-cccd
/// Validates Vietnamese 12-digit CCCD (from QR scan or manual verification), hashes it with SHA-256
/// to prevent duplicate accounts per ID card without persisting raw CCCD or images, and grants
/// the "Người dùng thực" badge.
pub async fn verify_cccd(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<VerifyCccdRequest>,
) -> AppResult<Response> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:verify_cccd:user:{}", auth.user_id),
        5,
        900,
        "Bạn đã gửi yêu cầu xác thực CCCD quá nhiều lần. Vui lòng thử lại sau 15 phút.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:verify_cccd:ip:{client_ip}"),
            10,
            900,
            "Quá nhiều yêu cầu xác thực CCCD từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }
    if let Some(blocked) = check_sensitive_action_cooldown(&state, auth.user_id).await? {
        return Ok(blocked);
    }
    let (cccd_number, full_name) = validate_and_extract_cccd_number(&payload)?;
    let cccd_hash = compute_cccd_hash(&cccd_number);
    let full_name_hash = full_name.as_deref().and_then(compute_cccd_full_name_hash);

    let blacklist_row = sqlx::query(
        "SELECT banned_until, reason FROM cccd_blacklist \
         WHERE cccd_identity_hash = $1 AND banned_until > NOW() \
         LIMIT 1",
    )
    .bind(&cccd_hash)
    .fetch_optional(&state.db.pg_pool)
    .await?;
    if let Some(row) = blacklist_row {
        let banned_until: DateTime<Utc> = row.try_get("banned_until")?;
        let reason: String = row.try_get("reason").unwrap_or_default();
        return Err(AppError::Forbidden(format!(
            "Số CCCD này đang bị khóa định danh đến {}. Lý do: {}",
            banned_until.format("%d/%m/%Y %H:%M UTC"),
            if reason.is_empty() {
                "Vi phạm chính sách"
            } else {
                &reason
            }
        )));
    }

    let mut tx = state.db.pg_pool.begin().await?;

    let existing_owner: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM users WHERE cccd_hash = $1 AND id <> $2 LIMIT 1")
            .bind(&cccd_hash)
            .bind(auth.user_id)
            .fetch_optional(&mut *tx)
            .await?;

    if existing_owner.is_some() {
        return Err(AppError::Conflict(
            "Số CCCD này đã được liên kết với một tài khoản khác".to_string(),
        ));
    }

    let update_res = sqlx::query(
        "UPDATE users \
         SET is_verified_real_user = TRUE, cccd_hash = $1, cccd_full_name_hash = $2, last_seen_at = NOW() \
         WHERE id = $3",
    )
    .bind(&cccd_hash)
    .bind(full_name_hash.as_deref())
    .bind(auth.user_id)
    .execute(&mut *tx)
    .await;

    match update_res {
        Ok(_) => {}
        Err(sqlx::Error::Database(db_err)) if db_err.code().as_deref() == Some("23505") => {
            return Err(AppError::Conflict(
                "Số CCCD này đã được liên kết với một tài khoản khác".to_string(),
            ));
        }
        Err(err) => return Err(AppError::Database(err)),
    }

    tx.commit().await?;

    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "VERIFY_CCCD",
        serde_json::json!({ "verified": true }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VerifyCccdResponse {
            is_verified_real_user: true,
            message: "Xác thực tài khoản thành công · Đã cấp huy hiệu Người dùng thực".to_string(),
        })),
    )
        .into_response())
}

/// POST /api/v1/users/verify-cccd/revoke & POST /api/v1/account/verify-cccd/revoke
/// Xác minh chính chủ (quét lại QR CCCD cũ hoặc nhập Họ tên + Số CCCD cũ) và gỡ liên kết CCCD.
pub async fn revoke_cccd(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<RevokeCccdRequest>,
) -> AppResult<Response> {
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:revoke_cccd:user:{}", auth.user_id),
        5,
        900,
        "Bạn đã gửi yêu cầu gỡ xác thực CCCD quá nhiều lần. Vui lòng thử lại sau 15 phút.",
    )
    .await?;
    if !client_ip.is_empty() && client_ip != "unknown" {
        crate::spam_guard::check_redis_rate_limit(
            &state,
            &format!("rl:revoke_cccd:ip:{client_ip}"),
            10,
            900,
            "Quá nhiều yêu cầu gỡ xác thực CCCD từ địa chỉ IP này. Vui lòng thử lại sau.",
        )
        .await?;
    }
    if let Some(blocked) = check_sensitive_action_cooldown(&state, auth.user_id).await? {
        return Ok(blocked);
    }
    let row = sqlx::query(
        "SELECT is_verified_real_user, cccd_hash, cccd_full_name_hash FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Tài khoản không tồn tại".to_string()))?;

    let is_verified: bool = row.try_get("is_verified_real_user").unwrap_or(false);
    let stored_cccd_hash: Option<String> = row.try_get("cccd_hash").ok().flatten();
    let stored_full_name_hash: Option<String> = row
        .try_get::<Option<String>, _>("cccd_full_name_hash")
        .ok()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    let Some(expected_cccd_hash) = stored_cccd_hash.filter(|s| !s.trim().is_empty()) else {
        return Err(AppError::BadRequest(
            "Tài khoản hiện chưa liên kết CCCD nào.".to_string(),
        ));
    };
    if !is_verified {
        return Err(AppError::BadRequest(
            "Tài khoản hiện chưa xác thực CCCD.".to_string(),
        ));
    }

    let mismatch_err = || {
        AppError::BadRequest(
            "Thông tin Họ tên hoặc Số CCCD cũ không chính xác, không thể xóa xác thực.".to_string(),
        )
    };

    if let Some(qr) = payload
        .qr_payload
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        let (cccd_number, qr_name) = validate_and_extract_cccd_number(&VerifyCccdRequest {
            qr_payload: Some(qr.to_string()),
            cccd_number: None,
            birth_year: None,
            full_name: None,
        })
        .map_err(|_| mismatch_err())?;

        let provided_cccd_hash = compute_cccd_hash(&cccd_number);
        if provided_cccd_hash != expected_cccd_hash {
            return Err(mismatch_err());
        }
        if let Some(expected_name_hash) = stored_full_name_hash.as_deref() {
            let provided_name_hash = qr_name.as_deref().and_then(compute_cccd_full_name_hash);
            if provided_name_hash.as_deref() != Some(expected_name_hash) {
                return Err(mismatch_err());
            }
        }
    } else {
        let cccd_number = payload
            .cccd_number
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .ok_or_else(|| {
                AppError::BadRequest(
                    "Vui lòng quét mã QR CCCD cũ hoặc nhập đầy đủ Họ tên và Số CCCD cũ."
                        .to_string(),
                )
            })?;
        let raw_full_name = payload
            .full_name
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .ok_or_else(|| {
                AppError::BadRequest("Vui lòng nhập đầy đủ Họ và tên theo thẻ CCCD cũ.".to_string())
            })?;

        if cccd_number.len() != 12 || !cccd_number.bytes().all(|b| b.is_ascii_digit()) {
            return Err(mismatch_err());
        }

        let provided_cccd_hash = compute_cccd_hash(cccd_number);
        if provided_cccd_hash != expected_cccd_hash {
            return Err(mismatch_err());
        }
        if let Some(expected_name_hash) = stored_full_name_hash.as_deref() {
            let provided_name_hash = compute_cccd_full_name_hash(raw_full_name);
            if provided_name_hash.as_deref() != Some(expected_name_hash) {
                return Err(mismatch_err());
            }
        }
    }

    sqlx::query(
        "UPDATE users \
         SET is_verified_real_user = FALSE, cccd_hash = NULL, cccd_full_name_hash = NULL, last_seen_at = NOW() \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "REVOKE_CCCD",
        serde_json::json!({ "revoked": true }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VerifyCccdResponse {
            is_verified_real_user: false,
            message: "Đã gỡ liên kết CCCD cũ thành công.".to_string(),
        })),
    )
        .into_response())
}

#[derive(Debug, Deserialize)]
pub struct UpsertPushTokensRequest {
    #[serde(default)]
    pub platform: Option<String>,
    #[serde(default)]
    pub apns_token: Option<String>,
    #[serde(default)]
    pub voip_token: Option<String>,
    #[serde(default)]
    pub fcm_token: Option<String>,
}

#[derive(Debug, serde::Serialize)]
pub struct UpsertPushTokensResponse {
    pub saved: bool,
    pub platform: String,
    pub has_apns_token: bool,
    pub has_voip_token: bool,
    pub has_fcm_token: bool,
}

/// POST /api/v1/users/me/push-tokens -> Lưu/cập nhật APNs, PushKit VoIP hoặc FCM token theo thiết bị
pub async fn upsert_push_tokens(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpsertPushTokensRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<UpsertPushTokensResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:push_tokens:{}", auth.user_id),
        30,
        300,
        "Bạn cập nhật push token quá nhanh. Vui lòng thử lại sau.",
    )
    .await?;

    let clean_token = |raw: Option<String>| -> Option<String> {
        raw.map(|v| v.trim().to_string())
            .filter(|v| !v.is_empty() && v.len() <= 512)
    };

    let apns_token = clean_token(payload.apns_token);
    let voip_token = clean_token(payload.voip_token);
    let fcm_token = clean_token(payload.fcm_token);

    if apns_token.is_none() && voip_token.is_none() && fcm_token.is_none() {
        return Err(AppError::BadRequest(
            "Cần cung cấp ít nhất một push token hợp lệ (apns_token, voip_token hoặc fcm_token)."
                .to_string(),
        ));
    }

    let platform = payload
        .platform
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_ascii_lowercase())
        .filter(|s| matches!(s.as_str(), "ios" | "android" | "web" | "desktop"))
        .unwrap_or_else(|| "ios".to_string());

    let device_id = auth.device_id.trim();
    let effective_device_id = if device_id.is_empty() {
        "default-device"
    } else {
        device_id
    };

    let row = sqlx::query(
        "INSERT INTO user_push_tokens (id, user_id, device_id, platform, apns_token, voip_token, fcm_token, created_at, updated_at) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, NOW(), NOW()) \
         ON CONFLICT (user_id, device_id) DO UPDATE SET \
             platform = EXCLUDED.platform, \
             apns_token = COALESCE(EXCLUDED.apns_token, user_push_tokens.apns_token), \
             voip_token = COALESCE(EXCLUDED.voip_token, user_push_tokens.voip_token), \
             fcm_token = COALESCE(EXCLUDED.fcm_token, user_push_tokens.fcm_token), \
             updated_at = NOW() \
         RETURNING platform, apns_token, voip_token, fcm_token",
    )
    .bind(Uuid::now_v7())
    .bind(auth.user_id)
    .bind(effective_device_id)
    .bind(&platform)
    .bind(&apns_token)
    .bind(&voip_token)
    .bind(&fcm_token)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let saved_platform: String = row.try_get("platform")?;
    let saved_apns: Option<String> = row.try_get("apns_token")?;
    let saved_voip: Option<String> = row.try_get("voip_token")?;
    let saved_fcm: Option<String> = row.try_get("fcm_token")?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UpsertPushTokensResponse {
            saved: true,
            platform: saved_platform,
            has_apns_token: saved_apns.is_some(),
            has_voip_token: saved_voip.is_some(),
            has_fcm_token: saved_fcm.is_some(),
        })),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cccd_qr_and_manual_validation_enforces_province_and_birth_year() {
        let valid_qr = VerifyCccdRequest {
            qr_payload: Some(
                "079201001234|123456789|NGUYEN VAN A|15082001|Nam|TP HCM|10052021".to_string(),
            ),
            cccd_number: None,
            birth_year: None,
            full_name: None,
        };
        let (num, name) =
            validate_and_extract_cccd_number(&valid_qr).expect("valid QR should pass");
        assert_eq!(num, "079201001234");
        assert_eq!(name.as_deref(), Some("NGUYEN VAN A"));

        let mismatched_year_qr = VerifyCccdRequest {
            qr_payload: Some("079201001234||NGUYEN VAN A|15081999|Nam|TP HCM|10052021".to_string()),
            cccd_number: None,
            birth_year: None,
            full_name: None,
        };
        assert!(validate_and_extract_cccd_number(&mismatched_year_qr).is_err());

        let invalid_province = VerifyCccdRequest {
            qr_payload: None,
            cccd_number: Some("999201001234".to_string()),
            birth_year: Some(2001),
            full_name: None,
        };
        assert!(validate_and_extract_cccd_number(&invalid_province).is_err());

        let valid_manual = VerifyCccdRequest {
            qr_payload: None,
            cccd_number: Some("001300009999".to_string()),
            birth_year: Some(2000),
            full_name: None,
        };
        assert_eq!(
            validate_and_extract_cccd_number(&valid_manual)
                .expect("valid manual should pass")
                .0,
            "001300009999"
        );
    }

    #[test]
    fn cccd_full_name_normalization_matches_case_and_whitespace_variants() {
        assert_eq!(
            normalize_cccd_full_name("  Nguyễn   Văn   A \t"),
            "nguyễn văn a"
        );
        let h1 = compute_cccd_full_name_hash("NGUYỄN VĂN A");
        let h2 = compute_cccd_full_name_hash("  nguyễn   văn  a ");
        let h3 = compute_cccd_full_name_hash("NGUYỄN VĂN B");
        assert!(h1.is_some());
        assert_eq!(h1, h2);
        assert_ne!(h1, h3);
        assert!(compute_cccd_full_name_hash("   ").is_none());
    }
}
