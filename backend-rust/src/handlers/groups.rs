use std::collections::HashMap;

use argon2::password_hash::rand_core::{OsRng, RngCore};
use axum::{
    extract::{Extension, Path, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::Deserialize;
use shared_types::{
    ApiResponse, CreateCommentRequest, CreateGroupFeedEntryRequest, CreateGroupRequest,
    GroupEntryKind, GroupFeedEntryDto, GroupMemberDto, GroupRole, GroupSummaryDto, GroupType,
    InviteGroupMemberRequest, JoinGroupByInviteRequest, PostAuthorDto, PostCommentDto, WsEvent,
    conversation_redis_channel, group_conversation_id,
};
use sqlx::{types::Json as SqlxJson, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        media::ensure_finalized_video_exists,
        messages::fetch_reactions_for_messages,
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const INVITE_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const GROUP_INVITE_CODE_LEN: usize = 8;
const MAX_GROUP_NAME_CHARS: usize = 80;
const MAX_GROUP_DESC_CHARS: usize = 500;
const MAX_GROUP_CONTENT_CHARS: usize = 4000;
const MAX_GROUP_COMMENT_CHARS: usize = 1000;
const MAX_GROUP_IMAGES: usize = 4;

fn generate_group_invite_code() -> String {
    let mut raw = [0_u8; GROUP_INVITE_CODE_LEN];
    OsRng.fill_bytes(&mut raw);
    let mut code = String::with_capacity(GROUP_INVITE_CODE_LEN);
    for byte in raw {
        let idx = usize::from(byte) % INVITE_ALPHABET.len();
        let ch = INVITE_ALPHABET.get(idx).copied().unwrap_or(b'G');
        code.push(char::from(ch));
    }
    code
}

fn extract_invite_code(raw: &str) -> String {
    let trimmed = raw.trim();
    let without_query = trimmed
        .split(['?', '#'])
        .next()
        .unwrap_or(trimmed)
        .trim()
        .trim_end_matches('/');

    let code_part = if let Some(idx) = without_query.rfind('/') {
        &without_query[idx + 1..]
    } else {
        without_query
    };
    code_part.trim().to_ascii_uppercase()
}

fn validate_post_image_url(url: &str) -> AppResult<()> {
    let Some(filename) = url
        .strip_prefix("/uploads/posts/")
        .or_else(|| url.strip_prefix("/media/posts/"))
    else {
        return Err(AppError::BadRequest(
            "Invalid post image_url path".to_string(),
        ));
    };
    let stem = filename
        .strip_suffix(".webp")
        .or_else(|| filename.strip_suffix(".jpg"))
        .or_else(|| filename.strip_suffix(".png"))
        .ok_or_else(|| AppError::BadRequest("Invalid post image filename".to_string()))?;
    if Uuid::parse_str(stem).is_err() {
        return Err(AppError::BadRequest(
            "Invalid post image UUID filename".to_string(),
        ));
    }
    Ok(())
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

pub(crate) async fn require_group_membership(
    state: &AppState,
    group_id: Uuid,
    user_id: Uuid,
) -> AppResult<(GroupType, GroupRole)> {
    let group_row = sqlx::query("SELECT group_type FROM groups WHERE id = $1")
        .bind(group_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(group_row) = group_row else {
        return Err(AppError::NotFound("Nhóm không tồn tại".to_string()));
    };
    let g_type_raw: String = group_row.try_get("group_type")?;
    let group_type = GroupType::from_db_str(&g_type_raw);

    let member_row = sqlx::query(
        "SELECT role FROM group_members WHERE group_id = $1 AND user_id = $2",
    )
    .bind(group_id)
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(member_row) = member_row else {
        return Err(AppError::Forbidden(
            "Bạn phải là thành viên của nhóm để truy cập nội dung này".to_string(),
        ));
    };

    let role_raw: String = member_row.try_get("role")?;
    Ok((group_type, GroupRole::from_db_str(&role_raw)))
}

fn format_entry_preview(
    content: &str,
    image_urls: &[String],
    video_url: Option<&str>,
) -> Option<String> {
    let trimmed = content.trim();
    if !trimmed.is_empty() {
        return Some(trimmed.chars().take(80).collect());
    }
    if video_url.is_some() {
        return Some("🎬 Đã gửi một video".to_string());
    }
    if !image_urls.is_empty() {
        return Some("📷 Đã gửi một ảnh".to_string());
    }
    None
}

pub(crate) async fn publish_event_to_group_members(
    state: &AppState,
    group_id: Uuid,
    exclude_user_id: Option<Uuid>,
    event: &WsEvent,
) {
    let Ok(encoded) = serde_json::to_string(event) else {
        return;
    };
    let Ok(member_ids) = sqlx::query_scalar::<_, Uuid>(
        "SELECT user_id FROM group_members WHERE group_id = $1",
    )
    .bind(group_id)
    .fetch_all(&state.db.pg_pool)
    .await
    else {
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

    if exclude_user_id.is_none() {
        let conv_channel = conversation_redis_channel(&group_conversation_id(group_id));
        let _: Result<i64, _> = redis::cmd("PUBLISH")
            .arg(&conv_channel)
            .arg(&encoded)
            .query_async(&mut conn)
            .await;
    }

    for member_id in member_ids {
        if exclude_user_id == Some(member_id) {
            continue;
        }
        let channel = format!("user_channel:{member_id}");
        let _: Result<i64, _> = redis::cmd("PUBLISH")
            .arg(&channel)
            .arg(&encoded)
            .query_async(&mut conn)
            .await;
    }
}

async fn fetch_group_summary(
    state: &AppState,
    group_id: Uuid,
    viewer_id: Uuid,
) -> AppResult<GroupSummaryDto> {
    let row = sqlx::query(
        "SELECT g.id, g.name, g.description, g.avatar_url, g.group_type, g.invite_code, \
                g.owner_id, g.created_at, gm.role AS my_role, \
                (SELECT COUNT(*)::BIGINT FROM group_members gm2 WHERE gm2.group_id = g.id) AS members_count, \
                lm.content AS last_content, lm.image_urls AS last_images, \
                lm.video_url AS last_video_url, lm.is_recalled AS last_is_recalled, \
                lm.created_at AS last_message_at \
         FROM groups g \
         LEFT JOIN group_members gm ON gm.group_id = g.id AND gm.user_id = $2 \
         LEFT JOIN LATERAL ( \
             SELECT content, image_urls, video_url, is_recalled, created_at \
             FROM group_messages_or_posts \
             WHERE group_id = g.id \
             ORDER BY created_at DESC, id DESC \
             LIMIT 1 \
         ) lm ON TRUE \
         WHERE g.id = $1",
    )
    .bind(group_id)
    .bind(viewer_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Nhóm không tồn tại".to_string()))?;

    let group_type_raw: String = row.try_get("group_type")?;
    let group_type = GroupType::from_db_str(&group_type_raw);
    let my_role_raw: Option<String> = row.try_get("my_role").ok().flatten();
    let my_role = my_role_raw.as_deref().map(GroupRole::from_db_str);
    let is_member = my_role.is_some();

    let raw_invite: String = row.try_get("invite_code")?;
    let invite_code = if is_member { raw_invite } else { String::new() };
    let last_message_preview = if is_member {
        let last_recalled: bool = row.try_get::<Option<bool>, _>("last_is_recalled").ok().flatten().unwrap_or(false);
        if last_recalled {
            Some("Tin nhắn đã bị thu hồi".to_string())
        } else {
            let lc: Option<String> = row.try_get("last_content").ok().flatten();
            let li: Option<SqlxJson<Vec<String>>> = row.try_get("last_images").ok().flatten();
            let lv: Option<String> = row.try_get("last_video_url").ok().flatten();
            format_entry_preview(
                lc.as_deref().unwrap_or(""),
                li.as_ref().map(|j| j.0.as_slice()).unwrap_or(&[]),
                lv.as_deref(),
            )
        }
    } else {
        None
    };
    let last_message_at: Option<DateTime<Utc>> = if is_member {
        row.try_get("last_message_at").ok().flatten()
    } else {
        None
    };

    Ok(GroupSummaryDto {
        id: row.try_get("id")?,
        name: row.try_get("name")?,
        description: row.try_get("description")?,
        avatar_url: row.try_get("avatar_url").ok().flatten(),
        group_type,
        invite_code,
        owner_id: row.try_get("owner_id")?,
        members_count: row.try_get("members_count").unwrap_or(1),
        my_role,
        is_member,
        last_message_preview,
        last_message_at,
        created_at: row.try_get("created_at")?,
    })
}

/// POST /api/v1/groups -> Create a COMMUNITY, PRIVATE, or CHAT group
pub async fn create_group(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateGroupRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<GroupSummaryDto>>)> {
    let name = payload.name.trim().to_string();
    let description = payload.description.trim().to_string();
    let avatar_url = payload
        .avatar_url
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);

    if name.is_empty() || name.chars().count() > MAX_GROUP_NAME_CHARS {
        return Err(AppError::BadRequest(
            "Tên nhóm phải từ 1 đến 80 ký tự".to_string(),
        ));
    }
    if description.chars().count() > MAX_GROUP_DESC_CHARS {
        return Err(AppError::BadRequest(
            "Mô tả nhóm không được vượt quá 500 ký tự".to_string(),
        ));
    }

    let mut unique_members: Vec<Uuid> = Vec::new();
    for mid in payload.member_ids {
        if mid != auth.user_id && !unique_members.contains(&mid) {
            unique_members.push(mid);
        }
    }
    if unique_members.len() > 50 {
        return Err(AppError::BadRequest(
            "Nhóm chat tối đa 50 thành viên khi khởi tạo".to_string(),
        ));
    }

    let group_id = Uuid::now_v7();
    let invite_code = generate_group_invite_code();
    let mut tx = state.db.pg_pool.begin().await?;

    let row = sqlx::query(
        "INSERT INTO groups (id, name, description, avatar_url, group_type, invite_code, owner_id) \
         VALUES ($1, $2, $3, $4, $5, $6, $7) \
         RETURNING created_at",
    )
    .bind(group_id)
    .bind(&name)
    .bind(&description)
    .bind(&avatar_url)
    .bind(payload.group_type.as_db_str())
    .bind(&invite_code)
    .bind(auth.user_id)
    .fetch_one(&mut *tx)
    .await?;

    let created_at: DateTime<Utc> = row.try_get("created_at")?;

    sqlx::query(
        "INSERT INTO group_members (group_id, user_id, role) \
         VALUES ($1, $2, 'OWNER')",
    )
    .bind(group_id)
    .bind(auth.user_id)
    .execute(&mut *tx)
    .await?;

    let mut added_count: i64 = 1;
    if !unique_members.is_empty() {
        let valid_ids: Vec<Uuid> = sqlx::query_scalar(
            "SELECT u.id FROM users u \
             WHERE u.id = ANY($1) \
               AND NOT EXISTS ( \
                   SELECT 1 FROM user_blocks b \
                   WHERE (b.blocker_id = $2 AND b.blocked_id = u.id) \
                      OR (b.blocker_id = u.id AND b.blocked_id = $2) \
               )",
        )
        .bind(&unique_members)
        .bind(auth.user_id)
        .fetch_all(&mut *tx)
        .await?;

        for member_id in valid_ids {
            sqlx::query(
                "INSERT INTO group_members (group_id, user_id, role) \
                 VALUES ($1, $2, 'MEMBER') \
                 ON CONFLICT (group_id, user_id) DO NOTHING",
            )
            .bind(group_id)
            .bind(member_id)
            .execute(&mut *tx)
            .await?;
            added_count += 1;
        }
    }

    tx.commit().await?;

    let dto = GroupSummaryDto {
        id: group_id,
        name,
        description,
        avatar_url,
        group_type: payload.group_type,
        invite_code,
        owner_id: auth.user_id,
        members_count: added_count,
        my_role: Some(GroupRole::Owner),
        is_member: true,
        last_message_preview: None,
        last_message_at: None,
        created_at,
    };

    if payload.group_type == GroupType::Chat || added_count > 1 {
        let event = WsEvent::GroupCreatedOrUpdated {
            group: dto.clone(),
        };
        publish_event_to_group_members(&state, group_id, None, &event).await;
    }

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// GET /api/v1/groups/my -> List all groups (COMMUNITY, PRIVATE, and CHAT) the user has joined
pub async fn list_my_groups(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<GroupSummaryDto>>>)> {
    let rows = sqlx::query(
        "SELECT g.id, g.name, g.description, g.avatar_url, g.group_type, g.invite_code, \
                g.owner_id, g.created_at, gm.role AS my_role, \
                (SELECT COUNT(*)::BIGINT FROM group_members gm2 WHERE gm2.group_id = g.id) AS members_count, \
                lm.content AS last_content, lm.image_urls AS last_images, \
                lm.video_url AS last_video_url, lm.is_recalled AS last_is_recalled, \
                lm.created_at AS last_message_at \
         FROM group_members gm \
         INNER JOIN groups g ON g.id = gm.group_id \
         LEFT JOIN LATERAL ( \
             SELECT content, image_urls, video_url, is_recalled, created_at \
             FROM group_messages_or_posts \
             WHERE group_id = g.id \
             ORDER BY created_at DESC, id DESC \
             LIMIT 1 \
         ) lm ON TRUE \
         WHERE gm.user_id = $1 \
         ORDER BY COALESCE(lm.created_at, g.created_at) DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut groups = Vec::with_capacity(rows.len());
    for row in rows {
        let g_type_raw: String = row.try_get("group_type")?;
        let role_raw: String = row.try_get("my_role")?;
        let last_recalled: bool = row.try_get::<Option<bool>, _>("last_is_recalled").ok().flatten().unwrap_or(false);
        let last_message_preview = if last_recalled {
            Some("Tin nhắn đã bị thu hồi".to_string())
        } else {
            let lc: Option<String> = row.try_get("last_content").ok().flatten();
            let li: Option<SqlxJson<Vec<String>>> = row.try_get("last_images").ok().flatten();
            let lv: Option<String> = row.try_get("last_video_url").ok().flatten();
            format_entry_preview(
                lc.as_deref().unwrap_or(""),
                li.as_ref().map(|j| j.0.as_slice()).unwrap_or(&[]),
                lv.as_deref(),
            )
        };
        groups.push(GroupSummaryDto {
            id: row.try_get("id")?,
            name: row.try_get("name")?,
            description: row.try_get("description")?,
            avatar_url: row.try_get("avatar_url").ok().flatten(),
            group_type: GroupType::from_db_str(&g_type_raw),
            invite_code: row.try_get("invite_code")?,
            owner_id: row.try_get("owner_id")?,
            members_count: row.try_get("members_count").unwrap_or(1),
            my_role: Some(GroupRole::from_db_str(&role_raw)),
            is_member: true,
            last_message_preview,
            last_message_at: row.try_get("last_message_at").ok().flatten(),
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(groups))))
}

#[derive(Debug, Deserialize)]
pub struct DiscoverGroupsQuery {
    pub q: Option<String>,
}

/// GET /api/v1/groups/discover?q=... -> Strictly searches & lists ONLY `COMMUNITY` groups
pub async fn discover_community_groups(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<DiscoverGroupsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<GroupSummaryDto>>>)> {
    let raw_q = query.q.unwrap_or_default();
    let trimmed = raw_q.trim();

    let rows = if trimmed.is_empty() {
        sqlx::query(
            "SELECT g.id, g.name, g.description, g.avatar_url, g.group_type, g.invite_code, \
                    g.owner_id, g.created_at, gm.role AS my_role, \
                    (SELECT COUNT(*)::BIGINT FROM group_members gm2 WHERE gm2.group_id = g.id) AS members_count \
             FROM groups g \
             LEFT JOIN group_members gm ON gm.group_id = g.id AND gm.user_id = $1 \
             WHERE g.group_type = 'COMMUNITY' \
             ORDER BY members_count DESC, g.created_at DESC \
             LIMIT 30",
        )
        .bind(auth.user_id)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else {
        let escaped = trimmed
            .replace('\\', "\\\\")
            .replace('%', "\\%")
            .replace('_', "\\_");
        let pattern = format!("%{escaped}%");

        sqlx::query(
            "SELECT g.id, g.name, g.description, g.avatar_url, g.group_type, g.invite_code, \
                    g.owner_id, g.created_at, gm.role AS my_role, \
                    (SELECT COUNT(*)::BIGINT FROM group_members gm2 WHERE gm2.group_id = g.id) AS members_count \
             FROM groups g \
             LEFT JOIN group_members gm ON gm.group_id = g.id AND gm.user_id = $1 \
             WHERE g.group_type = 'COMMUNITY' \
               AND (g.name ILIKE $2 ESCAPE '\\' OR g.description ILIKE $2 ESCAPE '\\') \
             ORDER BY members_count DESC, g.created_at DESC \
             LIMIT 30",
        )
        .bind(auth.user_id)
        .bind(&pattern)
        .fetch_all(&state.db.pg_pool)
        .await?
    };

    let mut groups = Vec::with_capacity(rows.len());
    for row in rows {
        let my_role_raw: Option<String> = row.try_get("my_role").ok().flatten();
        let my_role = my_role_raw.as_deref().map(GroupRole::from_db_str);
        let is_member = my_role.is_some();
        let raw_invite: String = row.try_get("invite_code")?;

        groups.push(GroupSummaryDto {
            id: row.try_get("id")?,
            name: row.try_get("name")?,
            description: row.try_get("description")?,
            avatar_url: row.try_get("avatar_url").ok().flatten(),
            group_type: GroupType::Community,
            invite_code: if is_member { raw_invite } else { String::new() },
            owner_id: row.try_get("owner_id")?,
            members_count: row.try_get("members_count").unwrap_or(1),
            my_role,
            is_member,
            last_message_preview: None,
            last_message_at: None,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(groups))))
}

/// POST /api/v1/groups/{id}/join -> Directly join a COMMUNITY group (rejects PRIVATE and CHAT groups)
pub async fn join_community_group(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<GroupSummaryDto>>)> {
    let row = sqlx::query("SELECT group_type FROM groups WHERE id = $1")
        .bind(group_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .ok_or_else(|| AppError::NotFound("Nhóm không tồn tại".to_string()))?;

    let group_type_raw: String = row.try_get("group_type")?;
    if GroupType::from_db_str(&group_type_raw) != GroupType::Community {
        return Err(AppError::Forbidden(
            "Nhóm Cá nhân / Nhóm Chat chỉ có thể tham gia qua lời mời, link mời hoặc mã QR".to_string(),
        ));
    }

    sqlx::query(
        "INSERT INTO group_members (group_id, user_id, role) \
         VALUES ($1, $2, 'MEMBER') \
         ON CONFLICT (group_id, user_id) DO NOTHING",
    )
    .bind(group_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    let summary = fetch_group_summary(&state, group_id, auth.user_id).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(summary))))
}

/// POST /api/v1/groups/join-by-invite -> Join any group (including PRIVATE) via invite_code / QR / link
pub async fn join_by_invite(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<JoinGroupByInviteRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<GroupSummaryDto>>)> {
    let code = extract_invite_code(&payload.invite_code);
    if code.is_empty() || code.len() > 16 {
        return Err(AppError::BadRequest(
            "Mã mời hoặc đường link nhóm không hợp lệ".to_string(),
        ));
    }

    let group_id: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM groups WHERE UPPER(invite_code) = $1 LIMIT 1")
            .bind(&code)
            .fetch_optional(&state.db.pg_pool)
            .await?;

    let Some(group_id) = group_id else {
        return Err(AppError::NotFound(
            "Mã mời hoặc liên kết nhóm không tồn tại".to_string(),
        ));
    };

    sqlx::query(
        "INSERT INTO group_members (group_id, user_id, role) \
         VALUES ($1, $2, 'MEMBER') \
         ON CONFLICT (group_id, user_id) DO NOTHING",
    )
    .bind(group_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    let summary = fetch_group_summary(&state, group_id, auth.user_id).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(summary))))
}

/// GET /api/v1/groups/{id}/members -> List members (requires membership)
pub async fn list_members(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<GroupMemberDto>>>)> {
    let (_, role) = require_group_membership(&state, group_id, auth.user_id).await?;
    if !matches!(role, GroupRole::Owner | GroupRole::Admin | GroupRole::Member) {
        return Err(AppError::Forbidden(
            "Bạn phải là thành viên của nhóm để xem danh sách thành viên".to_string(),
        ));
    }

    let rows = sqlx::query(
        "SELECT gm.user_id, gm.role, gm.joined_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM group_members gm \
         INNER JOIN users u ON u.id = gm.user_id \
         WHERE gm.group_id = $1 \
         ORDER BY CASE gm.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END, gm.joined_at ASC",
    )
    .bind(group_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("user_id").ok())
        .collect();
    let online_flags = check_online_flags(&state, &ids).await;

    let mut members = Vec::with_capacity(rows.len());
    for (idx, row) in rows.into_iter().enumerate() {
        let role_raw: String = row.try_get("role")?;
        members.push(GroupMemberDto {
            user_id: row.try_get("user_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url").ok().flatten(),
            is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
            is_online: online_flags.get(idx).copied().unwrap_or(false),
            role: GroupRole::from_db_str(&role_raw),
            joined_at: row.try_get("joined_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(members))))
}

/// POST /api/v1/groups/{id}/invite -> Directly add/invite a user by user_id or username
pub async fn invite_member(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
    Json(payload): Json<InviteGroupMemberRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<GroupMemberDto>>)> {
    let (_, role) = require_group_membership(&state, group_id, auth.user_id).await?;
    if !matches!(role, GroupRole::Owner | GroupRole::Admin) {
        return Err(AppError::Forbidden(
            "Chỉ chủ nhóm hoặc quản trị viên mới có quyền mời thành viên".to_string(),
        ));
    }

    let target_row = if let Some(target_id) = payload.target_user_id {
        sqlx::query(
            "SELECT id, username, display_name, avatar_url, is_verified_real_user \
             FROM users WHERE id = $1",
        )
        .bind(target_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
    } else if let Some(raw_username) = payload.username.as_deref() {
        let clean = raw_username.trim().trim_start_matches('@').trim();
        if clean.is_empty() {
            return Err(AppError::BadRequest(
                "Vui lòng nhập username hoặc chọn người dùng để mời".to_string(),
            ));
        }
        sqlx::query(
            "SELECT id, username, display_name, avatar_url, is_verified_real_user \
             FROM users WHERE LOWER(username) = LOWER($1) LIMIT 1",
        )
        .bind(clean)
        .fetch_optional(&state.db.pg_pool)
        .await?
    } else {
        return Err(AppError::BadRequest(
            "Cần cung cấp target_user_id hoặc username".to_string(),
        ));
    };

    let Some(target_row) = target_row else {
        return Err(AppError::NotFound(
            "Không tìm thấy người dùng cần mời vào nhóm".to_string(),
        ));
    };
    let target_id: Uuid = target_row.try_get("id")?;

    let blocked = sqlx::query(
        "SELECT 1 FROM user_blocks \
         WHERE (blocker_id = $1 AND blocked_id = $2) \
            OR (blocker_id = $2 AND blocked_id = $1)",
    )
    .bind(auth.user_id)
    .bind(target_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;
    if blocked.is_some() {
        return Err(AppError::Forbidden(
            "Không thể mời người dùng này do trạng thái chặn".to_string(),
        ));
    }

    sqlx::query(
        "INSERT INTO group_members (group_id, user_id, role) \
         VALUES ($1, $2, 'MEMBER') \
         ON CONFLICT (group_id, user_id) DO NOTHING",
    )
    .bind(group_id)
    .bind(target_id)
    .execute(&state.db.pg_pool)
    .await?;

    let joined_row = sqlx::query(
        "SELECT role, joined_at FROM group_members WHERE group_id = $1 AND user_id = $2",
    )
    .bind(group_id)
    .bind(target_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let online_flags = check_online_flags(&state, &[target_id]).await;
    let role_raw: String = joined_row.try_get("role")?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(GroupMemberDto {
            user_id: target_id,
            username: target_row.try_get("username")?,
            display_name: target_row.try_get("display_name")?,
            avatar_url: target_row.try_get("avatar_url").ok().flatten(),
            is_verified_real_user: target_row.try_get("is_verified_real_user").unwrap_or(false),
            is_online: online_flags.first().copied().unwrap_or(false),
            role: GroupRole::from_db_str(&role_raw),
            joined_at: joined_row.try_get("joined_at")?,
        })),
    ))
}

/// GET /api/v1/groups/{id}/feed -> Fetch internal group posts & messages (403 if not member)
pub async fn list_group_feed(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<GroupFeedEntryDto>>>)> {
    let (_, role) = require_group_membership(&state, group_id, auth.user_id).await?;
    if !matches!(role, GroupRole::Owner | GroupRole::Admin | GroupRole::Member) {
        return Err(AppError::Forbidden(
            "Bạn phải là thành viên của nhóm để xem bảng tin nhóm".to_string(),
        ));
    }

    let group_conv_id = group_conversation_id(group_id);
    let cleared_at: Option<DateTime<Utc>> = sqlx::query_scalar(
        "SELECT cleared_at FROM conversation_participants \
         WHERE conversation_id = $1 AND user_id = $2",
    )
    .bind(&group_conv_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let rows = sqlx::query(
        "SELECT m.id, m.group_id, m.author_id, m.entry_kind, m.content, m.image_urls, \
                m.video_url, m.video_thumbnail_url, m.file_url, m.file_name, m.file_size, m.mime_type, \
                m.reply_to_id, m.reply_preview, m.is_recalled, m.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM group_messages_or_posts m \
         INNER JOIN users u ON u.id = m.author_id \
         WHERE m.group_id = $1 \
           AND (m.entry_kind <> 'CHAT' OR $2::timestamptz IS NULL OR m.created_at > $2) \
         ORDER BY m.created_at DESC, m.id DESC \
         LIMIT 100",
    )
    .bind(group_id)
    .bind(cleared_at)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let entry_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("id").ok())
        .collect();

    let mut reactions_map = fetch_reactions_for_messages(&state, &entry_ids).await?;

    let mut comment_counts: HashMap<Uuid, i64> = HashMap::new();
    if !entry_ids.is_empty() {
        let count_rows = sqlx::query(
            "SELECT entry_id, COUNT(*)::BIGINT AS cnt \
             FROM group_entry_comments \
             WHERE entry_id = ANY($1) \
             GROUP BY entry_id",
        )
        .bind(&entry_ids)
        .fetch_all(&state.db.pg_pool)
        .await?;
        for r in count_rows {
            let eid: Uuid = r.try_get("entry_id")?;
            let cnt: i64 = r.try_get("cnt")?;
            comment_counts.insert(eid, cnt);
        }
    }

    let mut entries = Vec::with_capacity(rows.len());
    for row in rows {
        let eid: Uuid = row.try_get("id")?;
        let kind_raw: String = row.try_get("entry_kind")?;
        let image_urls_json: SqlxJson<Vec<String>> = row.try_get("image_urls")?;
        let is_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        let file_size_i64: Option<i64> = row.try_get("file_size").ok().flatten();

        entries.push(GroupFeedEntryDto {
            id: eid,
            group_id: row.try_get("group_id")?,
            author: PostAuthorDto {
                id: row.try_get("author_id")?,
                username: row.try_get("username")?,
                display_name: row.try_get("display_name")?,
                avatar_url: row.try_get("avatar_url").ok().flatten(),
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                is_live: false,
                active_live_room_id: None,
            },
            entry_kind: GroupEntryKind::from_db_str(&kind_raw),
            content: if is_recalled {
                String::new()
            } else {
                row.try_get("content")?
            },
            image_urls: if is_recalled {
                Vec::new()
            } else {
                image_urls_json.0
            },
            video_url: if is_recalled {
                None
            } else {
                row.try_get("video_url").ok().flatten()
            },
            video_thumbnail_url: if is_recalled {
                None
            } else {
                row.try_get("video_thumbnail_url").ok().flatten()
            },
            file_url: if is_recalled {
                None
            } else {
                row.try_get("file_url").ok().flatten()
            },
            file_name: if is_recalled {
                None
            } else {
                row.try_get("file_name").ok().flatten()
            },
            file_size: if is_recalled {
                None
            } else {
                file_size_i64.and_then(|v| u64::try_from(v).ok())
            },
            mime_type: if is_recalled {
                None
            } else {
                row.try_get("mime_type").ok().flatten()
            },
            reply_to_id: if is_recalled {
                None
            } else {
                row.try_get("reply_to_id").ok().flatten()
            },
            reply_preview: if is_recalled {
                None
            } else {
                row.try_get("reply_preview").ok().flatten()
            },
            is_recalled,
            reactions: if is_recalled {
                Vec::new()
            } else {
                reactions_map.remove(&eid).unwrap_or_default()
            },
            comments_count: comment_counts.remove(&eid).unwrap_or(0),
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(entries))))
}

pub(crate) async fn persist_and_broadcast_group_entry(
    state: &AppState,
    author_id: Uuid,
    group_id: Uuid,
    payload: CreateGroupFeedEntryRequest,
) -> AppResult<GroupFeedEntryDto> {
    let _ = require_group_membership(state, group_id, author_id).await?;

    let content = payload.content.trim().to_string();
    let image_urls: Vec<String> = payload
        .image_urls
        .into_iter()
        .map(|u| u.trim().to_string())
        .filter(|u| !u.is_empty())
        .collect();
    let video_url = payload
        .video_url
        .as_deref()
        .map(str::trim)
        .filter(|u| !u.is_empty())
        .map(ToString::to_string);
    let video_thumbnail_url = payload
        .video_thumbnail_url
        .as_deref()
        .map(str::trim)
        .filter(|u| !u.is_empty())
        .map(ToString::to_string);
    let file_url = payload
        .file_url
        .as_deref()
        .map(str::trim)
        .filter(|u| !u.is_empty())
        .map(ToString::to_string);
    let file_name = payload
        .file_name
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(255).collect::<String>());
    let file_size = payload.file_size;
    let file_size_i64 = file_size.and_then(|v| i64::try_from(v).ok());
    let mime_type = payload
        .mime_type
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(128).collect::<String>());
    let reply_preview = payload
        .reply_preview
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(120).collect::<String>());

    if content.is_empty() && image_urls.is_empty() && video_url.is_none() && file_url.is_none() {
        return Err(AppError::BadRequest(
            "Nội dung bài viết hoặc tin nhắn không được để trống".to_string(),
        ));
    }
    if content.chars().count() > MAX_GROUP_CONTENT_CHARS {
        return Err(AppError::BadRequest(
            "Nội dung tối đa 4000 ký tự".to_string(),
        ));
    }
    if image_urls.len() > MAX_GROUP_IMAGES {
        return Err(AppError::BadRequest(
            "Tối đa 4 ảnh trong một bài đăng nhóm".to_string(),
        ));
    }
    for url in &image_urls {
        validate_post_image_url(url)?;
    }
    if let Some(ref v_url) = video_url {
        ensure_finalized_video_exists(&state.config.upload_dir, v_url).await?;
    }
    if let Some(ref thumb_url) = video_thumbnail_url {
        validate_post_image_url(thumb_url)?;
    }

    if payload.entry_kind == GroupEntryKind::Chat {
        let spam_fingerprint = format!(
            "{}|{}|{}|{}",
            content,
            image_urls.join(","),
            video_url.as_deref().unwrap_or(""),
            file_url.as_deref().unwrap_or("")
        );
        crate::spam_guard::check_chat_spam(state, author_id, &spam_fingerprint).await?;
    }

    let entry_id = Uuid::now_v7();
    let inserted = sqlx::query(
        "INSERT INTO group_messages_or_posts \
         (id, group_id, author_id, entry_kind, content, image_urls, video_url, video_thumbnail_url, \
          file_url, file_name, file_size, mime_type, reply_to_id, reply_preview) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14) \
         RETURNING created_at",
    )
    .bind(entry_id)
    .bind(group_id)
    .bind(author_id)
    .bind(payload.entry_kind.as_db_str())
    .bind(&content)
    .bind(SqlxJson(&image_urls))
    .bind(&video_url)
    .bind(&video_thumbnail_url)
    .bind(&file_url)
    .bind(&file_name)
    .bind(file_size_i64)
    .bind(&mime_type)
    .bind(payload.reply_to_id)
    .bind(&reply_preview)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let created_at: DateTime<Utc> = inserted.try_get("created_at")?;

    let author_row = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE id = $1",
    )
    .bind(author_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = GroupFeedEntryDto {
        id: entry_id,
        group_id,
        author: PostAuthorDto {
            id: author_row.try_get("id")?,
            username: author_row.try_get("username")?,
            display_name: author_row.try_get("display_name")?,
            avatar_url: author_row.try_get("avatar_url").ok().flatten(),
            is_verified_real_user: author_row.try_get("is_verified_real_user").unwrap_or(false),
            is_live: false,
            active_live_room_id: None,
        },
        entry_kind: payload.entry_kind,
        content,
        image_urls,
        video_url,
        video_thumbnail_url,
        file_url,
        file_name,
        file_size,
        mime_type,
        reply_to_id: payload.reply_to_id,
        reply_preview,
        is_recalled: false,
        reactions: Vec::new(),
        comments_count: 0,
        created_at,
    };

    let event = WsEvent::NewGroupMessage { entry: dto.clone() };
    publish_event_to_group_members(state, group_id, None, &event).await;

    Ok(dto)
}

/// POST /api/v1/groups/{id}/feed -> Publish post or chat message inside a group (403 if not member)
pub async fn create_group_feed_entry(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
    Json(payload): Json<CreateGroupFeedEntryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<GroupFeedEntryDto>>)> {
    let dto = persist_and_broadcast_group_entry(&state, auth.user_id, group_id, payload).await?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// GET /api/v1/groups/{id}/feed/{entry_id}/comments -> List comments on a group post (403 if not member)
pub async fn list_group_entry_comments(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path((group_id, entry_id)): Path<(Uuid, Uuid)>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<PostCommentDto>>>)> {
    let (_, role) = require_group_membership(&state, group_id, auth.user_id).await?;
    if !matches!(role, GroupRole::Owner | GroupRole::Admin | GroupRole::Member) {
        return Err(AppError::Forbidden(
            "Bạn phải là thành viên của nhóm để xem bình luận".to_string(),
        ));
    }

    let entry_exists = sqlx::query(
        "SELECT 1 FROM group_messages_or_posts WHERE id = $1 AND group_id = $2",
    )
    .bind(entry_id)
    .bind(group_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;
    if entry_exists.is_none() {
        return Err(AppError::NotFound(
            "Bài viết không tồn tại trong nhóm này".to_string(),
        ));
    }

    let rows = sqlx::query(
        "SELECT c.id, c.entry_id, c.author_id, c.content, c.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM group_entry_comments c \
         INNER JOIN users u ON u.id = c.author_id \
         WHERE c.entry_id = $1 \
         ORDER BY c.created_at ASC, c.id ASC \
         LIMIT 200",
    )
    .bind(entry_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut comments = Vec::with_capacity(rows.len());
    for row in rows {
        comments.push(PostCommentDto {
            id: row.try_get("id")?,
            post_id: row.try_get("entry_id")?,
            author: PostAuthorDto {
                id: row.try_get("author_id")?,
                username: row.try_get("username")?,
                display_name: row.try_get("display_name")?,
                avatar_url: row.try_get("avatar_url").ok().flatten(),
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                is_live: false,
                active_live_room_id: None,
            },
            content: row.try_get("content")?,
            parent_id: None,
            likes_count: 0,
            is_liked: false,
            reactions_count: HashMap::new(),
            user_reaction: None,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(comments))))
}

/// POST /api/v1/groups/{id}/feed/{entry_id}/comments -> Add comment on a group post (403 if not member)
pub async fn create_group_entry_comment(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path((group_id, entry_id)): Path<(Uuid, Uuid)>,
    Json(payload): Json<CreateCommentRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<PostCommentDto>>)> {
    let (_, role) = require_group_membership(&state, group_id, auth.user_id).await?;
    if !matches!(role, GroupRole::Owner | GroupRole::Admin | GroupRole::Member) {
        return Err(AppError::Forbidden(
            "Bạn phải là thành viên của nhóm để bình luận".to_string(),
        ));
    }

    let content = payload.content.trim().to_string();
    if content.is_empty() || content.chars().count() > MAX_GROUP_COMMENT_CHARS {
        return Err(AppError::BadRequest(
            "Bình luận phải từ 1 đến 1000 ký tự".to_string(),
        ));
    }

    let entry_exists = sqlx::query(
        "SELECT 1 FROM group_messages_or_posts WHERE id = $1 AND group_id = $2",
    )
    .bind(entry_id)
    .bind(group_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;
    if entry_exists.is_none() {
        return Err(AppError::NotFound(
            "Bài viết không tồn tại trong nhóm này".to_string(),
        ));
    }

    let comment_id = Uuid::now_v7();
    let inserted = sqlx::query(
        "INSERT INTO group_entry_comments (id, entry_id, author_id, content) \
         VALUES ($1, $2, $3, $4) \
         RETURNING created_at",
    )
    .bind(comment_id)
    .bind(entry_id)
    .bind(auth.user_id)
    .bind(&content)
    .fetch_one(&state.db.pg_pool)
    .await?;
    let created_at: DateTime<Utc> = inserted.try_get("created_at")?;

    let author_row = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(PostCommentDto {
            id: comment_id,
            post_id: entry_id,
            author: PostAuthorDto {
                id: author_row.try_get("id")?,
                username: author_row.try_get("username")?,
                display_name: author_row.try_get("display_name")?,
                avatar_url: author_row.try_get("avatar_url").ok().flatten(),
                is_verified_real_user: author_row.try_get("is_verified_real_user").unwrap_or(false),
                is_live: false,
                active_live_room_id: None,
            },
            content,
            parent_id: None,
            likes_count: 0,
            is_liked: false,
            reactions_count: HashMap::new(),
            user_reaction: None,
            created_at,
        })),
    ))
}

async fn hard_delete_group_data(state: &AppState, group_id: Uuid) -> AppResult<Vec<Uuid>> {
    let member_ids: Vec<Uuid> = sqlx::query_scalar(
        "SELECT user_id FROM group_members WHERE group_id = $1",
    )
    .bind(group_id)
    .fetch_all(&state.db.pg_pool)
    .await
    .unwrap_or_default();

    let avatar_url: Option<String> = sqlx::query_scalar(
        "SELECT avatar_url FROM groups WHERE id = $1",
    )
    .bind(group_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let entry_rows = sqlx::query(
        "SELECT id, image_urls, video_url, video_thumbnail_url, file_url \
         FROM group_messages_or_posts WHERE group_id = $1",
    )
    .bind(group_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut entry_ids = Vec::with_capacity(entry_rows.len());
    let mut media_urls = Vec::new();
    if let Some(a_url) = avatar_url {
        media_urls.push(a_url);
    }
    for r in entry_rows {
        if let Ok(eid) = r.try_get::<Uuid, _>("id") {
            entry_ids.push(eid);
        }
        if let Ok(imgs) = r.try_get::<SqlxJson<Vec<String>>, _>("image_urls") {
            media_urls.extend(imgs.0);
        }
        if let Ok(Some(v)) = r.try_get::<Option<String>, _>("video_url") {
            media_urls.push(v);
        }
        if let Ok(Some(t)) = r.try_get::<Option<String>, _>("video_thumbnail_url") {
            media_urls.push(t);
        }
        if let Ok(Some(f)) = r.try_get::<Option<String>, _>("file_url") {
            media_urls.push(f);
        }
    }

    if !entry_ids.is_empty() {
        let _ = sqlx::query("DELETE FROM message_reactions WHERE message_id = ANY($1)")
            .bind(&entry_ids)
            .execute(&state.db.pg_pool)
            .await;
        let _ = sqlx::query("DELETE FROM group_entry_comments WHERE entry_id = ANY($1)")
            .bind(&entry_ids)
            .execute(&state.db.pg_pool)
            .await;
    }

    let conv_id = group_conversation_id(group_id);
    let _ = sqlx::query("DELETE FROM conversation_participants WHERE conversation_id = $1")
        .bind(&conv_id)
        .execute(&state.db.pg_pool)
        .await;
    let _ = sqlx::query("DELETE FROM group_messages_or_posts WHERE group_id = $1")
        .bind(group_id)
        .execute(&state.db.pg_pool)
        .await;
    let _ = sqlx::query("DELETE FROM group_members WHERE group_id = $1")
        .bind(group_id)
        .execute(&state.db.pg_pool)
        .await;
    let _ = sqlx::query("DELETE FROM groups WHERE id = $1")
        .bind(group_id)
        .execute(&state.db.pg_pool)
        .await;

    for url in media_urls {
        crate::handlers::messages::cleanup_unreferenced_media_url(state, &url).await;
    }

    Ok(member_ids)
}

/// POST /api/v1/groups/{id}/leave -> Current user leaves the group.
pub async fn leave_group(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let role: Option<String> = sqlx::query_scalar(
        "SELECT role FROM group_members WHERE group_id = $1 AND user_id = $2",
    )
    .bind(group_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(my_role) = role else {
        return Err(AppError::NotFound("Bạn không phải thành viên nhóm này".to_string()));
    };

    let conv_id = group_conversation_id(group_id);
    let _ = sqlx::query("DELETE FROM group_members WHERE group_id = $1 AND user_id = $2")
        .bind(group_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await;
    let _ = sqlx::query(
        "DELETE FROM conversation_participants WHERE conversation_id = $1 AND user_id = $2",
    )
    .bind(&conv_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await;

    let remaining_next: Option<Uuid> = sqlx::query_scalar(
        "SELECT user_id FROM group_members WHERE group_id = $1 ORDER BY joined_at ASC LIMIT 1",
    )
    .bind(group_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if let Some(next_owner) = remaining_next {
        if my_role == "OWNER" {
            let _ = sqlx::query(
                "UPDATE group_members SET role = 'OWNER' WHERE group_id = $1 AND user_id = $2",
            )
            .bind(group_id)
            .bind(next_owner)
            .execute(&state.db.pg_pool)
            .await;
            let _ = sqlx::query("UPDATE groups SET owner_id = $2 WHERE id = $1")
                .bind(group_id)
                .bind(next_owner)
                .execute(&state.db.pg_pool)
                .await;
        }
    } else {
        let _ = hard_delete_group_data(&state, group_id).await;
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({ "left": true, "group_id": group_id }))),
    ))
}

/// DELETE /api/v1/groups/{id} -> Permanently delete group and all messages/media.
/// Allowed for OWNER/ADMIN, or any member when the group has <= 3 members.
pub async fn delete_group(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(group_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let role: Option<String> = sqlx::query_scalar(
        "SELECT role FROM group_members WHERE group_id = $1 AND user_id = $2",
    )
    .bind(group_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if role.is_none() {
        return Err(AppError::Forbidden("Bạn không thuộc nhóm này".to_string()));
    }

    let member_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM group_members WHERE group_id = $1",
    )
    .bind(group_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if member_count > 3 && !matches!(role.as_deref(), Some("OWNER" | "ADMIN")) {
        return Err(AppError::Forbidden(
            "Chỉ chủ nhóm hoặc quản trị viên mới có thể xóa nhóm".to_string(),
        ));
    }

    let conv_id = group_conversation_id(group_id);
    let member_ids = hard_delete_group_data(&state, group_id).await?;

    let event = WsEvent::ConversationCleared {
        conversation_id: conv_id.clone(),
        conversation_type: shared_types::ConversationKind::Group,
        peer_id: None,
        group_id: Some(group_id),
        cleared_by: auth.user_id,
        scope: "everyone".to_string(),
        cleared_at: Utc::now(),
    };
    if let Ok(encoded) = serde_json::to_string(&event)
        && let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
    {
        let _: Result<i64, _> = redis::cmd("PUBLISH")
            .arg(conversation_redis_channel(&conv_id))
            .arg(&encoded)
            .query_async(&mut conn)
            .await;
        for uid in member_ids {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{uid}"))
                .arg(&encoded)
                .query_async(&mut conn)
                .await;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({ "deleted": true, "group_id": group_id }))),
    ))
}
