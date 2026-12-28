use std::{collections::HashMap, path::PathBuf};

use axum::{
    extract::{Extension, Multipart, Path, Query, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use shared_types::{
    ApiResponse, ClearConversationMessagesResponse, ConversationArchiveDto, ConversationKind,
    EncryptedMessageDto, MarkMessagesReadResponse, MessageHistoryResponse, MessageReactionDto,
    MessageType, ReactMessageRequest, ReactMessageResponse, RecallMessageResponse,
    SetConversationArchiveRequest, WsEvent, conversation_redis_channel, direct_conversation_id,
    group_conversation_id,
};
use sqlx::{types::Json as SqlxJson, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::groups::{publish_event_to_group_members, require_group_membership},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const DEFAULT_HISTORY_LIMIT: i64 = 50;
const MAX_HISTORY_LIMIT: i64 = 100;

#[derive(Debug, Deserialize)]
pub struct MessageHistoryQuery {
    pub before: Option<DateTime<Utc>>,
    pub limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
pub struct ClearConversationQuery {
    pub scope: Option<String>,
}

fn resolve_upload_disk_path(upload_dir: &std::path::Path, url: &str) -> Option<PathBuf> {
    crate::storage::resolve_object_key_disk_path(upload_dir, url)
}

fn escape_like_literal(raw: &str) -> String {
    raw.replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_")
}

pub(crate) async fn cleanup_unreferenced_media_url(state: &AppState, media_url: &str) {
    let trimmed = media_url.trim();
    if trimmed.is_empty() {
        return;
    }
    let Some(normalized_key) = crate::storage::normalize_object_key(trimmed) else {
        return;
    };
    if resolve_upload_disk_path(&state.config.upload_dir, &normalized_key).is_none() {
        return;
    }

    let rel = normalized_key
        .strip_prefix("uploads/")
        .unwrap_or(&normalized_key);
    let like_pattern = format!("%/{}%", escape_like_literal(rel));
    let alt_video_pattern = normalized_key
        .strip_prefix("uploads/videos/")
        .map(|fname| format!("%/api/v1/media/video/{}%", escape_like_literal(fname)))
        .unwrap_or_else(|| like_pattern.clone());

    let ref_count: i64 = sqlx::query_scalar(
        "SELECT \
            (SELECT COUNT(*) FROM stories \
             WHERE media_url = $1 OR media_url = $2 OR media_url LIKE $3 ESCAPE '\\' OR media_url LIKE $4 ESCAPE '\\' \
                OR thumbnail_url = $1 OR thumbnail_url = $2 OR thumbnail_url LIKE $3 ESCAPE '\\' OR thumbnail_url LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM posts \
             WHERE video_url = $1 OR video_url = $2 OR video_url LIKE $3 ESCAPE '\\' OR video_url LIKE $4 ESCAPE '\\' \
                OR video_thumbnail_url = $1 OR video_thumbnail_url = $2 OR video_thumbnail_url LIKE $3 ESCAPE '\\' OR video_thumbnail_url LIKE $4 ESCAPE '\\' \
                OR image_urls @> to_jsonb(ARRAY[$1]::text[]) OR image_urls @> to_jsonb(ARRAY[$2]::text[]) \
                OR image_urls::text LIKE $3 ESCAPE '\\' OR image_urls::text LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM group_messages_or_posts \
             WHERE file_url = $1 OR file_url = $2 OR file_url LIKE $3 ESCAPE '\\' OR file_url LIKE $4 ESCAPE '\\' \
                OR video_url = $1 OR video_url = $2 OR video_url LIKE $3 ESCAPE '\\' OR video_url LIKE $4 ESCAPE '\\' \
                OR video_thumbnail_url = $1 OR video_thumbnail_url = $2 OR video_thumbnail_url LIKE $3 ESCAPE '\\' OR video_thumbnail_url LIKE $4 ESCAPE '\\' \
                OR image_urls @> to_jsonb(ARRAY[$1]::text[]) OR image_urls @> to_jsonb(ARRAY[$2]::text[]) \
                OR image_urls::text LIKE $3 ESCAPE '\\' OR image_urls::text LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM messages \
             WHERE file_url = $1 OR file_url = $2 OR file_url LIKE $3 ESCAPE '\\' OR file_url LIKE $4 ESCAPE '\\' \
                OR ciphertext = $1 OR ciphertext = $2 OR ciphertext LIKE $3 ESCAPE '\\' OR ciphertext LIKE $4 ESCAPE '\\' \
                OR encrypted_payload = $1 OR encrypted_payload = $2 OR encrypted_payload LIKE $3 ESCAPE '\\' OR encrypted_payload LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM users \
             WHERE avatar_url = $1 OR avatar_url = $2 OR avatar_url LIKE $3 ESCAPE '\\' OR avatar_url LIKE $4 ESCAPE '\\' \
                OR cover_url = $1 OR cover_url = $2 OR cover_url LIKE $3 ESCAPE '\\' OR cover_url LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM couple_memories \
             WHERE image_url = $1 OR image_url = $2 OR image_url LIKE $3 ESCAPE '\\' OR image_url LIKE $4 ESCAPE '\\') \
          + (SELECT COUNT(*) FROM market_items \
             WHERE COALESCE(media_urls, '[]'::jsonb) @> to_jsonb(ARRAY[$1]::text[]) \
                OR COALESCE(media_urls, '[]'::jsonb) @> to_jsonb(ARRAY[$2]::text[]) \
                OR COALESCE(media_urls, '[]'::jsonb)::text LIKE $3 ESCAPE '\\' \
                OR COALESCE(media_urls, '[]'::jsonb)::text LIKE $4 ESCAPE '\\')",
    )
    .bind(trimmed)
    .bind(&normalized_key)
    .bind(&like_pattern)
    .bind(&alt_video_pattern)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(1);

    if ref_count == 0
        && let Some(disk_path) = resolve_upload_disk_path(&state.config.upload_dir, &normalized_key) {
            let _ = tokio::fs::remove_file(disk_path).await;
        }
}

pub(crate) async fn fetch_reactions_for_messages(
    state: &AppState,
    message_ids: &[Uuid],
) -> AppResult<HashMap<Uuid, Vec<MessageReactionDto>>> {
    let mut map: HashMap<Uuid, Vec<MessageReactionDto>> = HashMap::new();
    if message_ids.is_empty() {
        return Ok(map);
    }

    let rows = sqlx::query(
        "SELECT message_id, user_id, emoji, created_at \
         FROM message_reactions \
         WHERE message_id = ANY($1) \
         ORDER BY created_at ASC",
    )
    .bind(message_ids)
    .fetch_all(&state.db.pg_pool)
    .await?;

    for row in rows {
        let message_id: Uuid = row.try_get("message_id")?;
        let user_id: Uuid = row.try_get("user_id")?;
        let emoji: String = row.try_get("emoji")?;
        let created_at: DateTime<Utc> = row.try_get("created_at")?;
        map.entry(message_id)
            .or_default()
            .push(MessageReactionDto {
                user_id,
                emoji,
                created_at: Some(created_at),
            });
    }

    Ok(map)
}

async fn fetch_direct_messages_history(
    state: &AppState,
    viewer_id: Uuid,
    peer_id: Uuid,
    query: &MessageHistoryQuery,
) -> AppResult<MessageHistoryResponse> {
    let limit = query
        .limit
        .unwrap_or(DEFAULT_HISTORY_LIMIT)
        .clamp(1, MAX_HISTORY_LIMIT);
    let fetch_limit = limit + 1;

    let conv_id = direct_conversation_id(viewer_id, peer_id);
    let cleared_at: Option<DateTime<Utc>> = sqlx::query_scalar(
        "SELECT cleared_at FROM conversation_participants \
         WHERE conversation_id = $1 AND user_id = $2",
    )
    .bind(&conv_id)
    .bind(viewer_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let rows = if let Some(before_ts) = query.before {
        sqlx::query(
            "SELECT id, sender_id, receiver_id, msg_type, ciphertext, nonce, is_read, is_recalled, \
                    file_url, file_name, file_size, mime_type, created_at \
             FROM messages \
             WHERE ((sender_id = $1 AND receiver_id = $2) OR (sender_id = $2 AND receiver_id = $1)) \
               AND created_at < $3 \
               AND ($4::timestamptz IS NULL OR created_at > $4) \
             ORDER BY created_at DESC, id DESC \
             LIMIT $5",
        )
        .bind(viewer_id)
        .bind(peer_id)
        .bind(before_ts)
        .bind(cleared_at)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "SELECT id, sender_id, receiver_id, msg_type, ciphertext, nonce, is_read, is_recalled, \
                    file_url, file_name, file_size, mime_type, created_at \
             FROM messages \
             WHERE ((sender_id = $1 AND receiver_id = $2) OR (sender_id = $2 AND receiver_id = $1)) \
               AND ($3::timestamptz IS NULL OR created_at > $3) \
             ORDER BY created_at DESC, id DESC \
             LIMIT $4",
        )
        .bind(viewer_id)
        .bind(peer_id)
        .bind(cleared_at)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    };

    let limit_usize = usize::try_from(limit).unwrap_or(50);
    let has_more = rows.len() > limit_usize;
    let take_count = rows.len().min(limit_usize);

    let msg_ids: Vec<Uuid> = rows
        .iter()
        .take(take_count)
        .filter_map(|r| r.try_get::<Uuid, _>("id").ok())
        .collect();
    let mut reactions_map = fetch_reactions_for_messages(state, &msg_ids).await?;

    let mut messages = Vec::with_capacity(take_count);
    for row in rows.iter().take(take_count) {
        let id: Uuid = row.try_get("id")?;
        let msg_type_raw: String = row.try_get("msg_type")?;
        let is_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        let file_size_i64: Option<i64> = row.try_get("file_size").ok().flatten();
        messages.push(EncryptedMessageDto {
            id,
            sender_id: row.try_get("sender_id")?,
            receiver_id: row.try_get("receiver_id")?,
            msg_type: MessageType::from_db_str(&msg_type_raw),
            ciphertext: if is_recalled {
                String::new()
            } else {
                row.try_get("ciphertext")?
            },
            nonce: if is_recalled {
                String::new()
            } else {
                row.try_get("nonce")?
            },
            is_read: row.try_get("is_read")?,
            is_recalled,
            reactions: if is_recalled {
                Vec::new()
            } else {
                reactions_map.remove(&id).unwrap_or_default()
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
            created_at: row.try_get("created_at")?,
        });
    }

    let next_before = if has_more {
        messages.last().map(|msg| msg.created_at)
    } else {
        None
    };

    Ok(MessageHistoryResponse {
        messages,
        next_before,
        has_more,
    })
}

pub async fn get_messages(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(peer_id): Path<Uuid>,
    Query(query): Query<MessageHistoryQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<MessageHistoryResponse>>)> {
    if peer_id == auth.user_id {
        return Err(AppError::BadRequest(
            "peer_id cannot be the same as authenticated user".to_string(),
        ));
    }

    let history = fetch_direct_messages_history(&state, auth.user_id, peer_id, &query).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(history))))
}

/// GET /api/v1/conversations/{conversation_id}/messages
pub async fn get_conversation_messages(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conversation_id): Path<String>,
    Query(query): Query<MessageHistoryQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<MessageHistoryResponse>>)> {
    let (canonical_conv_id, conv_kind, target_id) =
        resolve_conversation_membership(&state, auth.user_id, &conversation_id).await?;

    if conv_kind == ConversationKind::Direct {
        let history = fetch_direct_messages_history(&state, auth.user_id, target_id, &query).await?;
        return Ok((StatusCode::OK, Json(ApiResponse::ok(history))));
    }

    let limit = query
        .limit
        .unwrap_or(DEFAULT_HISTORY_LIMIT)
        .clamp(1, MAX_HISTORY_LIMIT);
    let fetch_limit = limit + 1;

    let cleared_at: Option<DateTime<Utc>> = sqlx::query_scalar(
        "SELECT cleared_at FROM conversation_participants \
         WHERE conversation_id = $1 AND user_id = $2",
    )
    .bind(&canonical_conv_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let rows = if let Some(before_ts) = query.before {
        sqlx::query(
            "SELECT id, group_id, author_id, content, image_urls, video_url, \
                    file_url, file_name, file_size, mime_type, is_recalled, created_at \
             FROM group_messages_or_posts \
             WHERE group_id = $1 AND entry_kind = 'CHAT' \
               AND created_at < $2 \
               AND ($3::timestamptz IS NULL OR created_at > $3) \
             ORDER BY created_at DESC, id DESC \
             LIMIT $4",
        )
        .bind(target_id)
        .bind(before_ts)
        .bind(cleared_at)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "SELECT id, group_id, author_id, content, image_urls, video_url, \
                    file_url, file_name, file_size, mime_type, is_recalled, created_at \
             FROM group_messages_or_posts \
             WHERE group_id = $1 AND entry_kind = 'CHAT' \
               AND ($2::timestamptz IS NULL OR created_at > $2) \
             ORDER BY created_at DESC, id DESC \
             LIMIT $3",
        )
        .bind(target_id)
        .bind(cleared_at)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    };

    let limit_usize = usize::try_from(limit).unwrap_or(50);
    let has_more = rows.len() > limit_usize;
    let take_count = rows.len().min(limit_usize);

    let msg_ids: Vec<Uuid> = rows
        .iter()
        .take(take_count)
        .filter_map(|r| r.try_get::<Uuid, _>("id").ok())
        .collect();
    let mut reactions_map = fetch_reactions_for_messages(&state, &msg_ids).await?;

    let mut messages = Vec::with_capacity(take_count);
    for row in rows.iter().take(take_count) {
        let id: Uuid = row.try_get("id")?;
        let is_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        let file_url: Option<String> = row.try_get("file_url").ok().flatten();
        let video_url: Option<String> = row.try_get("video_url").ok().flatten();
        let image_urls: SqlxJson<Vec<String>> = row
            .try_get("image_urls")
            .unwrap_or_else(|_| SqlxJson(Vec::new()));
        let file_size_i64: Option<i64> = row.try_get("file_size").ok().flatten();

        let msg_type = if file_url.is_some() {
            MessageType::File
        } else if video_url.is_some() {
            MessageType::Video
        } else if !image_urls.0.is_empty() {
            MessageType::Image
        } else {
            MessageType::Text
        };

        messages.push(EncryptedMessageDto {
            id,
            sender_id: row.try_get("author_id")?,
            receiver_id: target_id,
            msg_type,
            ciphertext: if is_recalled {
                String::new()
            } else {
                row.try_get("content").unwrap_or_default()
            },
            nonce: String::new(),
            is_read: true,
            is_recalled,
            reactions: if is_recalled {
                Vec::new()
            } else {
                reactions_map.remove(&id).unwrap_or_default()
            },
            file_url: if is_recalled { None } else { file_url },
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
            created_at: row.try_get("created_at")?,
        });
    }

    let next_before = if has_more {
        messages.last().map(|msg| msg.created_at)
    } else {
        None
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(MessageHistoryResponse {
            messages,
            next_before,
            has_more,
        })),
    ))
}

pub async fn mark_messages_read(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(peer_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarkMessagesReadResponse>>)> {
    if peer_id == auth.user_id {
        return Err(AppError::BadRequest(
            "peer_id cannot be the same as authenticated user".to_string(),
        ));
    }

    let result = sqlx::query(
        "UPDATE messages \
         SET is_read = TRUE \
         WHERE sender_id = $1 AND receiver_id = $2 AND is_read = FALSE",
    )
    .bind(peer_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    let marked_count = result.rows_affected();
    let read_at = Utc::now();

    if marked_count > 0 {
        let conv_id = direct_conversation_id(auth.user_id, peer_id);
        let room_event = WsEvent::MessageRead {
            conversation_id: conv_id.clone(),
            reader_id: auth.user_id,
            peer_id,
            message_id: None,
            read_at,
        };
        let legacy_event = WsEvent::MessagesRead {
            reader_id: auth.user_id,
            peer_id,
            read_at,
        };
        let mut conn = state.db.redis_conn.clone();
        {
            if let Ok(encoded_room) = serde_json::to_string(&room_event) {
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(conversation_redis_channel(&conv_id))
                    .arg(&encoded_room)
                    .query_async(&mut conn)
                    .await;
            }
            if let Ok(encoded_legacy) = serde_json::to_string(&legacy_event) {
                for target_user_id in [peer_id, auth.user_id] {
                    let channel = format!("user_channel:{target_user_id}");
                    let _: Result<i64, _> = redis::cmd("PUBLISH")
                        .arg(&channel)
                        .arg(&encoded_legacy)
                        .query_async(&mut conn)
                        .await;
                }
            }
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(MarkMessagesReadResponse {
            peer_id,
            marked_count,
            read_at,
        })),
    ))
}

/// POST /api/messages/{id}/recall (and /api/v1/messages/{id}/recall)
/// Chỉ người gửi (`sender_id == auth.user_id`) được quyền thu hồi tin nhắn với mọi người.
/// Xóa nội dung gốc trong PostgreSQL, đặt `is_recalled = TRUE` và bắn sự kiện WS `MESSAGE_RECALLED`.
pub async fn recall_message(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(message_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<RecallMessageResponse>>)> {
    // 1) Kiểm tra tin nhắn 1-1 E2EE trong bảng `messages`
    let direct_row = sqlx::query(
        "SELECT sender_id, receiver_id, is_recalled, recalled_at, file_url, ciphertext, encrypted_payload \
         FROM messages WHERE id = $1",
    )
    .bind(message_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if let Some(row) = direct_row {
        let sender_id: Uuid = row.try_get("sender_id")?;
        let receiver_id: Uuid = row.try_get("receiver_id")?;
        if sender_id != auth.user_id {
            return Err(AppError::Forbidden(
                "Chỉ người gửi mới có quyền thu hồi tin nhắn này".to_string(),
            ));
        }

        let already_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        let old_file_url: Option<String> = row.try_get("file_url").ok().flatten();
        let old_ciphertext: String = row.try_get("ciphertext").unwrap_or_default();
        let old_encrypted_payload: Option<String> = row.try_get("encrypted_payload").ok().flatten();

        let recalled_at: DateTime<Utc> = if already_recalled {
            row.try_get::<Option<DateTime<Utc>>, _>("recalled_at")
                .ok()
                .flatten()
                .unwrap_or_else(Utc::now)
        } else {
            let updated = sqlx::query(
                "UPDATE messages \
                 SET is_recalled = TRUE, recalled_at = NOW(), ciphertext = '', nonce = '', \
                     encrypted_payload = NULL, payload_size_bytes = 0, \
                     file_url = NULL, file_name = NULL, file_size = NULL, mime_type = NULL \
                 WHERE id = $1 AND sender_id = $2 \
                 RETURNING recalled_at",
            )
            .bind(message_id)
            .bind(auth.user_id)
            .fetch_one(&state.db.pg_pool)
            .await?;

            if let Some(ref f_url) = old_file_url {
                cleanup_unreferenced_media_url(&state, f_url).await;
            }
            cleanup_unreferenced_media_url(&state, &old_ciphertext).await;
            if let Some(ref enc_payload) = old_encrypted_payload {
                cleanup_unreferenced_media_url(&state, enc_payload).await;
            }

            updated.try_get("recalled_at").unwrap_or_else(|_| Utc::now())
        };

        let event = WsEvent::MessageRecalled {
            message_id,
            conversation_type: ConversationKind::Direct,
            peer_id: Some(receiver_id),
            group_id: None,
            sender_id: auth.user_id,
            recalled_at,
        };
        if let Ok(encoded) = serde_json::to_string(&event) {
            let mut conn = state.db.redis_conn.clone();
            for target_user_id in [receiver_id, auth.user_id] {
                let channel = format!("user_channel:{target_user_id}");
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(&channel)
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
            }
        }

        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(RecallMessageResponse {
                message_id,
                conversation_type: ConversationKind::Direct,
                peer_id: Some(receiver_id),
                group_id: None,
                is_recalled: true,
                recalled_at,
            })),
        ));
    }

    // 2) Nếu không có trong chat 1-1, kiểm tra tin nhắn nhóm chat trong `group_messages_or_posts`
    let group_row = sqlx::query(
        "SELECT group_id, author_id, image_urls, video_url, video_thumbnail_url, file_url, is_recalled, recalled_at \
         FROM group_messages_or_posts WHERE id = $1 AND entry_kind = 'CHAT'",
    )
    .bind(message_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy tin nhắn cần thu hồi".to_string()))?;

    let group_id: Uuid = group_row.try_get("group_id")?;
    let author_id: Uuid = group_row.try_get("author_id")?;
    let _ = require_group_membership(&state, group_id, auth.user_id).await?;
    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ người gửi mới có quyền thu hồi tin nhắn này".to_string(),
        ));
    }

    let already_recalled: bool = group_row.try_get("is_recalled").unwrap_or(false);
    let old_images: SqlxJson<Vec<String>> = group_row.try_get("image_urls")?;
    let old_video: Option<String> = group_row.try_get("video_url").ok().flatten();
    let old_thumb: Option<String> = group_row.try_get("video_thumbnail_url").ok().flatten();
    let old_file_url: Option<String> = group_row.try_get("file_url").ok().flatten();

    let recalled_at: DateTime<Utc> = if already_recalled {
        group_row
            .try_get::<Option<DateTime<Utc>>, _>("recalled_at")
            .ok()
            .flatten()
            .unwrap_or_else(Utc::now)
    } else {
        let updated = sqlx::query(
            "UPDATE group_messages_or_posts \
             SET is_recalled = TRUE, recalled_at = NOW(), content = '', \
                 image_urls = '[]'::jsonb, video_url = NULL, video_thumbnail_url = NULL, \
                 file_url = NULL, file_name = NULL, file_size = NULL, mime_type = NULL, \
                 reply_to_id = NULL, reply_preview = NULL \
             WHERE id = $1 AND author_id = $2 \
             RETURNING recalled_at",
        )
        .bind(message_id)
        .bind(auth.user_id)
        .fetch_one(&state.db.pg_pool)
        .await?;

        for url in &old_images.0 {
            cleanup_unreferenced_media_url(&state, url).await;
        }
        if let Some(ref v_url) = old_video {
            cleanup_unreferenced_media_url(&state, v_url).await;
        }
        if let Some(ref thumb) = old_thumb {
            cleanup_unreferenced_media_url(&state, thumb).await;
        }
        if let Some(ref f_url) = old_file_url {
            cleanup_unreferenced_media_url(&state, f_url).await;
        }

        updated.try_get("recalled_at").unwrap_or_else(|_| Utc::now())
    };

    let event = WsEvent::MessageRecalled {
        message_id,
        conversation_type: ConversationKind::Group,
        peer_id: None,
        group_id: Some(group_id),
        sender_id: auth.user_id,
        recalled_at,
    };
    publish_event_to_group_members(&state, group_id, None, &event).await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(RecallMessageResponse {
            message_id,
            conversation_type: ConversationKind::Group,
            peer_id: None,
            group_id: Some(group_id),
            is_recalled: true,
            recalled_at,
        })),
    ))
}

pub(crate) async fn react_to_message_internal(
    state: &AppState,
    user_id: Uuid,
    message_id: Uuid,
    raw_emoji: Option<&str>,
) -> AppResult<ReactMessageResponse> {
    enum MessageTarget {
        Direct {
            conv_id: String,
            sender_id: Uuid,
            receiver_id: Uuid,
        },
        Group {
            conv_id: String,
            group_id: Uuid,
        },
    }

    let target = if let Some(row) = sqlx::query(
        "SELECT sender_id, receiver_id, is_recalled FROM messages WHERE id = $1",
    )
    .bind(message_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    {
        let sender_id: Uuid = row.try_get("sender_id")?;
        let receiver_id: Uuid = row.try_get("receiver_id")?;
        let is_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        if user_id != sender_id && user_id != receiver_id {
            return Err(AppError::Forbidden(
                "Bạn không thuộc cuộc trò chuyện này".to_string(),
            ));
        }
        if is_recalled {
            return Err(AppError::BadRequest(
                "Không thể thả cảm xúc vào tin nhắn đã thu hồi".to_string(),
            ));
        }
        MessageTarget::Direct {
            conv_id: direct_conversation_id(sender_id, receiver_id),
            sender_id,
            receiver_id,
        }
    } else if let Some(row) = sqlx::query(
        "SELECT group_id, is_recalled FROM group_messages_or_posts WHERE id = $1",
    )
    .bind(message_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    {
        let group_id: Uuid = row.try_get("group_id")?;
        let is_recalled: bool = row.try_get("is_recalled").unwrap_or(false);
        let _ = require_group_membership(state, group_id, user_id).await?;
        if is_recalled {
            return Err(AppError::BadRequest(
                "Không thể thả cảm xúc vào tin nhắn đã thu hồi".to_string(),
            ));
        }
        MessageTarget::Group {
            conv_id: group_conversation_id(group_id),
            group_id,
        }
    } else {
        return Err(AppError::NotFound(
            "Không tìm thấy tin nhắn để thả cảm xúc".to_string(),
        ));
    };

    let normalized_emoji = raw_emoji
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);

    let applied_emoji: Option<String>;
    if let Some(emoji) = normalized_emoji {
        if emoji.len() > 32 {
            return Err(AppError::BadRequest(
                "Biểu tượng cảm xúc không hợp lệ".to_string(),
            ));
        }

        let existing_emoji: Option<String> = sqlx::query_scalar(
            "SELECT emoji FROM message_reactions WHERE message_id = $1 AND user_id = $2",
        )
        .bind(message_id)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

        if existing_emoji.as_deref() == Some(emoji.as_str()) {
            sqlx::query(
                "DELETE FROM message_reactions WHERE message_id = $1 AND user_id = $2",
            )
            .bind(message_id)
            .bind(user_id)
            .execute(&state.db.pg_pool)
            .await?;
            applied_emoji = None;
        } else {
            sqlx::query(
                "INSERT INTO message_reactions (message_id, user_id, emoji, created_at, updated_at) \
                 VALUES ($1, $2, $3, NOW(), NOW()) \
                 ON CONFLICT (message_id, user_id) DO UPDATE SET \
                     emoji = EXCLUDED.emoji, \
                     updated_at = NOW()",
            )
            .bind(message_id)
            .bind(user_id)
            .bind(&emoji)
            .execute(&state.db.pg_pool)
            .await?;
            applied_emoji = Some(emoji);
        }
    } else {
        sqlx::query("DELETE FROM message_reactions WHERE message_id = $1 AND user_id = $2")
            .bind(message_id)
            .bind(user_id)
            .execute(&state.db.pg_pool)
            .await?;
        applied_emoji = None;
    }

    let mut map = fetch_reactions_for_messages(state, &[message_id]).await?;
    let reactions = map.remove(&message_id).unwrap_or_default();

    let conv_id = match &target {
        MessageTarget::Direct { conv_id, .. } | MessageTarget::Group { conv_id, .. } => {
            conv_id.clone()
        }
    };

    let event = WsEvent::MessageReactionUpdated {
        conversation_id: conv_id.clone(),
        message_id,
        reactions: reactions.clone(),
        actor_id: Some(user_id),
        emoji: applied_emoji,
        updated_at: Utc::now(),
    };

    match target {
        MessageTarget::Direct {
            conv_id: ref cid,
            sender_id,
            receiver_id,
        } => {
            if let Ok(encoded) = serde_json::to_string(&event) {
                let mut conn = state.db.redis_conn.clone();
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(conversation_redis_channel(cid))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
                for target_user_id in [sender_id, receiver_id] {
                    let channel = format!("user_channel:{target_user_id}");
                    let _: Result<i64, _> = redis::cmd("PUBLISH")
                        .arg(&channel)
                        .arg(&encoded)
                        .query_async(&mut conn)
                        .await;
                }
            }
        }
        MessageTarget::Group { group_id, .. } => {
            publish_event_to_group_members(state, group_id, None, &event).await;
        }
    }

    Ok(ReactMessageResponse {
        message_id,
        conversation_id: conv_id,
        reactions,
    })
}

/// POST /api/v1/messages/{id}/reactions (and /api/messages/{id}/reactions)
pub async fn react_message(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(message_id): Path<Uuid>,
    Json(payload): Json<ReactMessageRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactMessageResponse>>)> {
    let raw_emoji = payload
        .emoji
        .as_deref()
        .or(payload.reaction_type.as_deref());
    let resp = react_to_message_internal(&state, auth.user_id, message_id, raw_emoji).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// DELETE /api/v1/messages/{id}/reactions (and /api/messages/{id}/reactions)
pub async fn unreact_message(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(message_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactMessageResponse>>)> {
    let resp = react_to_message_internal(&state, auth.user_id, message_id, None).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// GET /api/v1/conversations/archives
/// Trả về danh sách các cuộc trò chuyện tin nhắn (DIRECT / GROUP) đã được lưu trữ của người dùng hiện tại.
pub async fn list_archived_conversations(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<ConversationArchiveDto>>>)> {
    let rows = sqlx::query(
        "SELECT conversation_type, target_id, is_archived, archived_at \
         FROM conversation_archives \
         WHERE user_id = $1 AND is_archived = TRUE \
         ORDER BY archived_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut out = Vec::with_capacity(rows.len());
    for row in rows {
        let kind_raw: String = row.try_get("conversation_type")?;
        if let Some(kind) = ConversationKind::from_db_str(&kind_raw) {
            out.push(ConversationArchiveDto {
                conversation_type: kind,
                target_id: row.try_get("target_id")?,
                is_archived: row.try_get("is_archived")?,
                archived_at: row.try_get("archived_at")?,
            });
        }
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(out))))
}

/// PUT /api/v1/conversations/archives (và POST /api/v1/conversations/archive)
/// Đồng bộ trạng thái lưu trữ / bỏ lưu trữ của một cuộc trò chuyện tin nhắn riêng lẻ.
pub async fn set_conversation_archive(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<SetConversationArchiveRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ConversationArchiveDto>>)> {
    if payload.conversation_type == ConversationKind::Direct && payload.target_id == auth.user_id {
        return Err(AppError::BadRequest(
            "Không thể lưu trữ cuộc trò chuyện với chính mình".to_string(),
        ));
    }

    if payload.conversation_type == ConversationKind::Group {
        let is_member: Option<i32> = sqlx::query_scalar(
            "SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2",
        )
        .bind(payload.target_id)
        .bind(auth.user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
        if is_member.is_none() {
            return Err(AppError::Forbidden(
                "Bạn không phải thành viên của nhóm chat này".to_string(),
            ));
        }
    }

    let row = sqlx::query(
        "INSERT INTO conversation_archives (user_id, conversation_type, target_id, is_archived, archived_at) \
         VALUES ($1, $2, $3, $4, NOW()) \
         ON CONFLICT (user_id, conversation_type, target_id) DO UPDATE SET \
             is_archived = EXCLUDED.is_archived, \
             archived_at = CASE WHEN EXCLUDED.is_archived THEN NOW() ELSE conversation_archives.archived_at END \
         RETURNING is_archived, archived_at",
    )
    .bind(auth.user_id)
    .bind(payload.conversation_type.as_db_str())
    .bind(payload.target_id)
    .bind(payload.is_archived)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let is_archived: bool = row.try_get("is_archived")?;
    let archived_at: DateTime<Utc> = row.try_get("archived_at")?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ConversationArchiveDto {
            conversation_type: payload.conversation_type,
            target_id: row.try_get("target_id").unwrap_or(payload.target_id),
            is_archived,
            archived_at,
        })),
    ))
}

fn parse_direct_conversation_id(
    trimmed: &str,
    viewer_id: Uuid,
) -> AppResult<Option<(String, Uuid)>> {
    let Some(rest) = trimmed.strip_prefix("direct:") else {
        return Ok(None);
    };
    let mut parts = rest.split('_');
    let u1 = parts
        .next()
        .and_then(|s| Uuid::parse_str(s).ok())
        .ok_or_else(|| AppError::BadRequest("conversation_id direct không hợp lệ".to_string()))?;
    let u2 = parts
        .next()
        .and_then(|s| Uuid::parse_str(s).ok())
        .ok_or_else(|| AppError::BadRequest("conversation_id direct không hợp lệ".to_string()))?;
    if parts.next().is_some() {
        return Err(AppError::BadRequest(
            "conversation_id direct không hợp lệ".to_string(),
        ));
    }
    if viewer_id != u1 && viewer_id != u2 {
        return Err(AppError::Forbidden(
            "Bạn không thuộc cuộc trò chuyện này".to_string(),
        ));
    }
    let peer_id = if viewer_id == u1 { u2 } else { u1 };
    Ok(Some((direct_conversation_id(u1, u2), peer_id)))
}

async fn resolve_conversation_membership(
    state: &AppState,
    viewer_id: Uuid,
    raw_conv_id: &str,
) -> AppResult<(String, ConversationKind, Uuid)> {
    let trimmed = raw_conv_id.trim();
    if let Some((conv_id, peer_id)) = parse_direct_conversation_id(trimmed, viewer_id)? {
        return Ok((conv_id, ConversationKind::Direct, peer_id));
    }

    if let Some(rest) = trimmed.strip_prefix("group:") {
        let group_id = Uuid::parse_str(rest)
            .map_err(|_| AppError::BadRequest("conversation_id group không hợp lệ".to_string()))?;
        let is_member: Option<i32> = sqlx::query_scalar(
            "SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2",
        )
        .bind(group_id)
        .bind(viewer_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
        if is_member.is_none() {
            return Err(AppError::Forbidden(
                "Bạn không phải thành viên của nhóm chat này".to_string(),
            ));
        }
        return Ok((
            group_conversation_id(group_id),
            ConversationKind::Group,
            group_id,
        ));
    }

    if let Ok(raw_uuid) = Uuid::parse_str(trimmed) {
        let is_group_member: Option<i32> = sqlx::query_scalar(
            "SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2",
        )
        .bind(raw_uuid)
        .bind(viewer_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;
        if is_group_member.is_some() {
            return Ok((
                group_conversation_id(raw_uuid),
                ConversationKind::Group,
                raw_uuid,
            ));
        }
        if raw_uuid != viewer_id {
            let user_exists: Option<i32> = sqlx::query_scalar("SELECT 1 FROM users WHERE id = $1")
                .bind(raw_uuid)
                .fetch_optional(&state.db.pg_pool)
                .await?;
            if user_exists.is_some() {
                return Ok((
                    direct_conversation_id(viewer_id, raw_uuid),
                    ConversationKind::Direct,
                    raw_uuid,
                ));
            }
        }
    }

    Err(AppError::Forbidden(
        "Bạn không có quyền truy cập cuộc trò chuyện này".to_string(),
    ))
}

/// DELETE /api/v1/conversations/{conversation_id}/messages?scope=self|everyone
pub async fn clear_conversation_messages(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conversation_id): Path<String>,
    Query(query): Query<ClearConversationQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<ClearConversationMessagesResponse>>)> {
    let scope = match query.scope.as_deref().map(str::trim) {
        None | Some("") | Some("self") => "self",
        Some(s) if s.eq_ignore_ascii_case("self") => "self",
        Some(s) if s.eq_ignore_ascii_case("everyone") => "everyone",
        _ => {
            return Err(AppError::BadRequest(
                "scope chỉ hỗ trợ 'self' hoặc 'everyone'".to_string(),
            ));
        }
    };

    let (canonical_conv_id, conv_kind, target_id) =
        resolve_conversation_membership(&state, auth.user_id, &conversation_id).await?;

    let cleared_at: DateTime<Utc> = if scope == "self" {
        let row = sqlx::query(
            "INSERT INTO conversation_participants (conversation_id, conversation_type, target_id, user_id, cleared_at, updated_at) \
             VALUES ($1, $2, $3, $4, NOW(), NOW()) \
             ON CONFLICT (conversation_id, user_id) DO UPDATE SET \
                 cleared_at = NOW(), \
                 updated_at = NOW() \
             RETURNING cleared_at",
        )
        .bind(&canonical_conv_id)
        .bind(conv_kind.as_db_str())
        .bind(target_id)
        .bind(auth.user_id)
        .fetch_one(&state.db.pg_pool)
        .await?;

        if conv_kind == ConversationKind::Direct {
            let _ = sqlx::query(
                "UPDATE messages SET is_read = TRUE \
                 WHERE sender_id = $1 AND receiver_id = $2 AND is_read = FALSE",
            )
            .bind(target_id)
            .bind(auth.user_id)
            .execute(&state.db.pg_pool)
            .await;
        }

        row.try_get("cleared_at").unwrap_or_else(|_| Utc::now())
    } else {
        match conv_kind {
            ConversationKind::Direct => {
                let deleted_rows = sqlx::query(
                    "DELETE FROM messages \
                     WHERE (sender_id = $1 AND receiver_id = $2) \
                        OR (sender_id = $2 AND receiver_id = $1) \
                     RETURNING id, file_url, ciphertext, encrypted_payload",
                )
                .bind(auth.user_id)
                .bind(target_id)
                .fetch_all(&state.db.pg_pool)
                .await?;

                let mut deleted_ids = Vec::with_capacity(deleted_rows.len());
                for r in deleted_rows {
                    if let Ok(mid) = r.try_get::<Uuid, _>("id") {
                        deleted_ids.push(mid);
                    }
                    if let Ok(Some(f_url)) = r.try_get::<Option<String>, _>("file_url") {
                        cleanup_unreferenced_media_url(&state, &f_url).await;
                    }
                    if let Ok(ct) = r.try_get::<String, _>("ciphertext") {
                        cleanup_unreferenced_media_url(&state, &ct).await;
                    }
                    if let Ok(Some(ep)) = r.try_get::<Option<String>, _>("encrypted_payload") {
                        cleanup_unreferenced_media_url(&state, &ep).await;
                    }
                }
                if !deleted_ids.is_empty() {
                    let _ = sqlx::query("DELETE FROM message_reactions WHERE message_id = ANY($1)")
                        .bind(&deleted_ids)
                        .execute(&state.db.pg_pool)
                        .await;
                }
            }
            ConversationKind::Group => {
                let role: Option<String> = sqlx::query_scalar(
                    "SELECT role FROM group_members WHERE group_id = $1 AND user_id = $2",
                )
                .bind(target_id)
                .bind(auth.user_id)
                .fetch_optional(&state.db.pg_pool)
                .await?;
                let member_count: i64 = sqlx::query_scalar(
                    "SELECT COUNT(*)::BIGINT FROM group_members WHERE group_id = $1",
                )
                .bind(target_id)
                .fetch_one(&state.db.pg_pool)
                .await?;
                if member_count > 3 && !matches!(role.as_deref(), Some("OWNER" | "ADMIN")) {
                    return Err(AppError::Forbidden(
                        "Chỉ chủ nhóm hoặc quản trị viên mới có thể xóa tin nhắn cho mọi người"
                            .to_string(),
                    ));
                }

                let deleted_rows = sqlx::query(
                    "DELETE FROM group_messages_or_posts \
                     WHERE group_id = $1 AND entry_kind = 'CHAT' \
                     RETURNING id, image_urls, video_url, video_thumbnail_url, file_url",
                )
                .bind(target_id)
                .fetch_all(&state.db.pg_pool)
                .await?;

                let mut deleted_ids = Vec::with_capacity(deleted_rows.len());
                for r in deleted_rows {
                    if let Ok(mid) = r.try_get::<Uuid, _>("id") {
                        deleted_ids.push(mid);
                    }
                    if let Ok(imgs) = r.try_get::<SqlxJson<Vec<String>>, _>("image_urls") {
                        for url in &imgs.0 {
                            cleanup_unreferenced_media_url(&state, url).await;
                        }
                    }
                    if let Ok(Some(v_url)) = r.try_get::<Option<String>, _>("video_url") {
                        cleanup_unreferenced_media_url(&state, &v_url).await;
                    }
                    if let Ok(Some(t_url)) = r.try_get::<Option<String>, _>("video_thumbnail_url") {
                        cleanup_unreferenced_media_url(&state, &t_url).await;
                    }
                    if let Ok(Some(f_url)) = r.try_get::<Option<String>, _>("file_url") {
                        cleanup_unreferenced_media_url(&state, &f_url).await;
                    }
                }
                if !deleted_ids.is_empty() {
                    let _ = sqlx::query("DELETE FROM message_reactions WHERE message_id = ANY($1)")
                        .bind(&deleted_ids)
                        .execute(&state.db.pg_pool)
                        .await;
                }
            }
        }

        let now = Utc::now();
        let event = WsEvent::ConversationCleared {
            conversation_id: canonical_conv_id.clone(),
            conversation_type: conv_kind,
            peer_id: if conv_kind == ConversationKind::Direct {
                Some(target_id)
            } else {
                None
            },
            group_id: if conv_kind == ConversationKind::Group {
                Some(target_id)
            } else {
                None
            },
            cleared_by: auth.user_id,
            scope: "everyone".to_string(),
            cleared_at: now,
        };

        if conv_kind == ConversationKind::Direct {
            if let Ok(encoded) = serde_json::to_string(&event) {
                let mut conn = state.db.redis_conn.clone();
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(conversation_redis_channel(&canonical_conv_id))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(format!("user_channel:{}", auth.user_id))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(format!("user_channel:{target_id}"))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
            }
        } else {
            publish_event_to_group_members(&state, target_id, None, &event).await;
            if let Ok(encoded) = serde_json::to_string(&event) {
                let mut conn = state.db.redis_conn.clone();
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(conversation_redis_channel(&canonical_conv_id))
                    .arg(&encoded)
                    .query_async(&mut conn)
                    .await;
            }
        }

        now
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ClearConversationMessagesResponse {
            conversation_id: canonical_conv_id,
            conversation_type: conv_kind,
            target_id: Some(target_id),
            scope: scope.to_string(),
            cleared_at,
        })),
    ))
}

#[derive(Debug, serde::Serialize)]
pub struct IceServerEntry {
    pub urls: Vec<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub credential: Option<String>,
}

#[derive(Debug, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct IceServersResponse {
    pub ice_servers: Vec<IceServerEntry>,
    pub ttl_seconds: u64,
}

const ICE_CREDENTIALS_TTL_SECS: u64 = 86_400; // 24h TTL for cross-border TURN credentials

fn sha1_digest(data: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xEFCD_AB89;
    let mut h2: u32 = 0x98BA_DCFE;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xC3D2_E1F0;

    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut padded = Vec::with_capacity(data.len() + 72);
    padded.extend_from_slice(data);
    padded.push(0x80);
    while padded.len() % 64 != 56 {
        padded.push(0);
    }
    padded.extend_from_slice(&bit_len.to_be_bytes());

    for chunk in padded.as_chunks::<64>().0 {
        let mut w = [0_u32; 80];
        for i in 0..16 {
            w[i] = u32::from_be_bytes([
                chunk[i * 4],
                chunk[i * 4 + 1],
                chunk[i * 4 + 2],
                chunk[i * 4 + 3],
            ]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }

        let (mut a, mut b, mut c, mut d, mut e) = (h0, h1, h2, h3, h4);
        for (i, &word) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999_u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1_u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDC_u32),
                _ => (b ^ c ^ d, 0xCA62_C1D6_u32),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(word);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }

        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0_u8; 20];
    out[0..4].copy_from_slice(&h0.to_be_bytes());
    out[4..8].copy_from_slice(&h1.to_be_bytes());
    out[8..12].copy_from_slice(&h2.to_be_bytes());
    out[12..16].copy_from_slice(&h3.to_be_bytes());
    out[16..20].copy_from_slice(&h4.to_be_bytes());
    out
}

fn hmac_sha1(key: &[u8], message: &[u8]) -> [u8; 20] {
    const BLOCK_SIZE: usize = 64;
    let mut normalized_key = [0_u8; BLOCK_SIZE];
    if key.len() > BLOCK_SIZE {
        let hashed = sha1_digest(key);
        normalized_key[..20].copy_from_slice(&hashed);
    } else {
        normalized_key[..key.len()].copy_from_slice(key);
    }

    let mut ipad = Vec::with_capacity(BLOCK_SIZE + message.len());
    let mut opad = Vec::with_capacity(BLOCK_SIZE + 20);
    for &b in &normalized_key {
        ipad.push(b ^ 0x36);
        opad.push(b ^ 0x5c);
    }
    ipad.extend_from_slice(message);
    let inner_hash = sha1_digest(&ipad);
    opad.extend_from_slice(&inner_hash);
    sha1_digest(&opad)
}

fn generate_coturn_hmac_sha1_credentials(
    secret: &str,
    base_username: Option<&str>,
    user_id: Uuid,
    now_unix: i64,
    ttl_seconds: u64,
) -> (String, String) {
    use base64::Engine as _;

    let expiry = now_unix.saturating_add(i64::try_from(ttl_seconds).unwrap_or(86_400));
    let username = match base_username.map(str::trim).filter(|s| !s.is_empty()) {
        Some(base) => format!("{expiry}:{base}:{user_id}"),
        None => format!("{expiry}:{user_id}"),
    };
    let mac = hmac_sha1(secret.as_bytes(), username.as_bytes());
    let credential = base64::engine::general_purpose::STANDARD.encode(mac);
    (username, credential)
}

/// GET /api/v1/calls/ice-servers (và /api/calls/ice-servers)
/// Trả về danh sách đầy đủ STUN + TURN servers phục vụ WebRTC NAT Traversal xuyên biên giới (4G/Wi-Fi).
/// Đọc cấu hình từ `.env` (`TURN_SERVER_URLS`, `TURN_USERNAME`, `TURN_CREDENTIAL`, `TURN_AUTH_SECRET`),
/// hỗ trợ tạo credential động theo chuẩn coturn HMAC-SHA1 (TTL 24h) hoặc static credentials từ `.env`.
pub async fn get_ice_servers(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<IceServersResponse>>)> {
    let mut stun_urls = vec![
        "stun:stun.l.google.com:19302".to_string(),
        "stun:stun1.l.google.com:19302".to_string(),
        "stun:stun2.l.google.com:19302".to_string(),
        "stun:stun3.l.google.com:19302".to_string(),
        "stun:stun4.l.google.com:19302".to_string(),
        "stun:stun.cloudflare.com:3478".to_string(),
    ];

    let mut turn_only_urls = Vec::new();
    for raw_url in &state.config.turn_urls {
        let lower = raw_url.to_ascii_lowercase();
        if lower.starts_with("stun:") || lower.starts_with("stuns:") {
            if !stun_urls.iter().any(|existing| existing == raw_url) {
                stun_urls.push(raw_url.clone());
            }
        } else {
            turn_only_urls.push(raw_url.clone());
        }
    }

    let mut ice_servers = vec![IceServerEntry {
        urls: stun_urls,
        username: None,
        credential: None,
    }];

    if !turn_only_urls.is_empty() {
        let dynamic_secret = state.config.turn_auth_secret.as_deref().or_else(|| {
            if state.config.turn_use_dynamic_credentials {
                state.config.turn_credential.as_deref()
            } else {
                None
            }
        });

        let (username, credential) = if let Some(secret) = dynamic_secret {
            let (u, c) = generate_coturn_hmac_sha1_credentials(
                secret,
                state.config.turn_username.as_deref(),
                auth.user_id,
                Utc::now().timestamp(),
                ICE_CREDENTIALS_TTL_SECS,
            );
            (Some(u), Some(c))
        } else {
            (
                state.config.turn_username.clone(),
                state.config.turn_credential.clone(),
            )
        };

        ice_servers.push(IceServerEntry {
            urls: turn_only_urls,
            username,
            credential,
        });
    } else {
        ice_servers.push(IceServerEntry {
            urls: vec![
                "stun:stun.relay.metered.ca:80".to_string(),
                "turn:openrelay.metered.ca:80".to_string(),
                "turn:openrelay.metered.ca:80?transport=tcp".to_string(),
                "turn:openrelay.metered.ca:443".to_string(),
                "turn:openrelay.metered.ca:443?transport=tcp".to_string(),
                "turns:openrelay.metered.ca:443?transport=tcp".to_string(),
            ],
            username: Some("openrelayproject".to_string()),
            credential: Some("openrelayproject".to_string()),
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(IceServersResponse {
            ice_servers,
            ttl_seconds: ICE_CREDENTIALS_TTL_SECS,
        })),
    ))
}

// ---------------------------------------------------------------------------
// Conversation background / theme (Meyin)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ConversationBackgroundResponse {
    pub conversation_id: String,
    pub theme_type: String,
    #[serde(default)]
    pub image_url: Option<String>,
    #[serde(default)]
    pub updated_by: Option<Uuid>,
    #[serde(default)]
    pub updated_by_name: Option<String>,
    #[serde(default)]
    pub notice_text: Option<String>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SetConversationBackgroundRequest {
    pub theme_type: String,
    #[serde(default)]
    pub image_url: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UploadConversationBackgroundJsonRequest {
    pub image_base64: String,
    #[serde(default)]
    pub content_type: Option<String>,
}

const BACKGROUNDS_UPLOAD_SUBDIR: &str = "backgrounds";

fn backgrounds_dir(state: &AppState) -> PathBuf {
    state.config.upload_dir.join(BACKGROUNDS_UPLOAD_SUBDIR)
}

fn legacy_backgrounds_dir() -> PathBuf {
    PathBuf::from("uploads").join(BACKGROUNDS_UPLOAD_SUBDIR)
}

fn validate_background_filename(filename: &str) -> Option<&'static str> {
    let trimmed = filename.trim();
    if trimmed.is_empty() || trimmed.contains("..") || trimmed.contains('/') || trimmed.contains('\\') {
        return None;
    }
    let stem = trimmed.strip_prefix("bg_")?;
    let (id_part, content_type) = if let Some(s) = stem.strip_suffix(".jpg") {
        (s, "image/jpeg")
    } else if let Some(s) = stem.strip_suffix(".jpeg") {
        (s, "image/jpeg")
    } else if let Some(s) = stem.strip_suffix(".png") {
        (s, "image/png")
    } else {
        let s = stem.strip_suffix(".webp")?;
        (s, "image/webp")
    };
    if Uuid::parse_str(id_part).is_ok() {
        Some(content_type)
    } else {
        None
    }
}

fn detect_bg_image_ext(bytes: &[u8]) -> Option<&'static str> {
    if bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
        Some("png")
    } else if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        Some("webp")
    } else if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        Some("jpg")
    } else {
        None
    }
}

async fn persist_conversation_background_bytes(
    state: &AppState,
    auth_user_id: Uuid,
    conv_id: &str,
    bytes: &[u8],
    ext: &str,
) -> AppResult<ConversationBackgroundResponse> {
    if bytes.is_empty() {
        return Err(AppError::BadRequest("Ảnh nền trống".to_string()));
    }
    if bytes.len() > 10 * 1024 * 1024 {
        return Err(AppError::BadRequest("Ảnh nền vượt quá 10MB".to_string()));
    }

    let dir = backgrounds_dir(state);
    tokio::fs::create_dir_all(&dir)
        .await
        .map_err(|e| AppError::Internal(format!("Không tạo được thư mục uploads/backgrounds: {e}")))?;

    let file_id = Uuid::new_v4();
    let filename = format!("bg_{file_id}.{ext}");
    let full_path = dir.join(&filename);
    let file_path_str = full_path.to_string_lossy().to_string();

    tokio::fs::write(&full_path, bytes)
        .await
        .map_err(|e| AppError::Internal(format!("Không lưu được ảnh nền: {e}")))?;

    let image_url = format!("/uploads/{BACKGROUNDS_UPLOAD_SUBDIR}/{filename}");

    sqlx::query(
        "INSERT INTO conversation_background_images (conversation_id, image_url, file_path, uploaded_by) \
         VALUES ($1, $2, $3, $4)",
    )
    .bind(conv_id)
    .bind(&image_url)
    .bind(&file_path_str)
    .bind(auth_user_id)
    .execute(&state.db.pg_pool)
    .await?;

    // Enforce max 3 custom background images per conversation (hard delete oldest file + record)
    let rows: Vec<(Uuid, String)> = sqlx::query_as(
        "SELECT id, file_path FROM conversation_background_images \
         WHERE conversation_id = $1 ORDER BY created_at ASC",
    )
    .bind(conv_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    if rows.len() > 3 {
        let to_delete_count = rows.len() - 3;
        let to_delete: Vec<(Uuid, String)> = rows.into_iter().take(to_delete_count).collect();
        let delete_ids: Vec<Uuid> = to_delete.iter().map(|(id, _)| *id).collect();
        let _ = sqlx::query(
            "DELETE FROM conversation_background_images \
             WHERE id IN (SELECT UNNEST($1::uuid[]))",
        )
        .bind(&delete_ids)
        .execute(&state.db.pg_pool)
        .await;
        for (_, old_path) in to_delete {
            let _ = tokio::fs::remove_file(&old_path).await;
        }
    }

    sqlx::query(
        "INSERT INTO conversation_backgrounds (conversation_id, theme_type, image_url, updated_by, updated_at) \
         VALUES ($1, 'IMAGE', $2, $3, NOW()) \
         ON CONFLICT (conversation_id) DO UPDATE \
         SET theme_type = 'IMAGE', \
             image_url = EXCLUDED.image_url, \
             updated_by = EXCLUDED.updated_by, \
             updated_at = NOW()",
    )
    .bind(conv_id)
    .bind(&image_url)
    .bind(auth_user_id)
    .execute(&state.db.pg_pool)
    .await?;

    let updated_by_name: Option<String> = sqlx::query_scalar(
        "SELECT COALESCE(NULLIF(display_name, ''), handle, username) FROM users WHERE id = $1",
    )
    .bind(auth_user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let display = updated_by_name
        .clone()
        .unwrap_or_else(|| "Một thành viên".to_string());
    let notice_text = format!("{display} đã thay đổi hình nền cuộc trò chuyện");
    let now_ms = chrono::Utc::now().timestamp_millis();

    Ok(ConversationBackgroundResponse {
        conversation_id: conv_id.to_string(),
        theme_type: "IMAGE".to_string(),
        image_url: Some(image_url),
        updated_by: Some(auth_user_id),
        updated_by_name,
        notice_text: Some(notice_text),
        updated_at_ms: now_ms,
    })
}

fn normalize_bg_theme_type(raw: &str) -> Result<&'static str, AppError> {
    match raw.trim().to_uppercase().as_str() {
        "SYSTEM" => Ok("SYSTEM"),
        "LOVE" => Ok("LOVE"),
        "SKY" => Ok("SKY"),
        "BLACK" => Ok("BLACK"),
        "IMAGE" => Ok("IMAGE"),
        _ => Err(AppError::BadRequest(
            "theme_type không hợp lệ (SYSTEM, LOVE, SKY, BLACK, IMAGE)".to_string(),
        )),
    }
}

/// GET /api/v1/conversations/{conv_id}/background
pub async fn get_conversation_background(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conv_id): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<ConversationBackgroundResponse>>)> {
    let conv_id = conv_id.trim().to_string();
    if conv_id.is_empty() || conv_id.len() > 128 {
        return Err(AppError::BadRequest("conversation_id không hợp lệ".to_string()));
    }
    let (conv_id, _, _) = resolve_conversation_membership(&state, auth.user_id, &conv_id).await?;

    type ConversationBgRow = (String, Option<String>, Option<Uuid>, Option<String>, i64);
    let row: Option<ConversationBgRow> = sqlx::query_as(
        "SELECT cb.theme_type, cb.image_url, cb.updated_by, \
                COALESCE(NULLIF(u.display_name, ''), u.handle, u.username) AS updated_by_name, \
                (EXTRACT(EPOCH FROM cb.updated_at) * 1000)::BIGINT AS updated_at_ms \
         FROM conversation_backgrounds cb \
         LEFT JOIN users u ON u.id = cb.updated_by \
         WHERE cb.conversation_id = $1",
    )
    .bind(&conv_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let resp = if let Some((theme_type, image_url, updated_by, updated_by_name, updated_at_ms)) = row
    {
        let notice_text = updated_by_name
            .as_deref()
            .map(|n| format!("{n} đã thay đổi hình nền cuộc trò chuyện"));
        ConversationBackgroundResponse {
            conversation_id: conv_id,
            theme_type,
            image_url,
            updated_by,
            updated_by_name,
            notice_text,
            updated_at_ms,
        }
    } else {
        ConversationBackgroundResponse {
            conversation_id: conv_id,
            theme_type: "SYSTEM".to_string(),
            image_url: None,
            updated_by: None,
            updated_by_name: None,
            notice_text: None,
            updated_at_ms: 0,
        }
    };

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// POST /api/v1/conversations/{conv_id}/background
pub async fn set_conversation_background(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conv_id): Path<String>,
    Json(payload): Json<SetConversationBackgroundRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ConversationBackgroundResponse>>)> {
    let conv_id = conv_id.trim().to_string();
    if conv_id.is_empty() || conv_id.len() > 128 {
        return Err(AppError::BadRequest("conversation_id không hợp lệ".to_string()));
    }
    let (conv_id, _, _) = resolve_conversation_membership(&state, auth.user_id, &conv_id).await?;
    let theme_type = normalize_bg_theme_type(&payload.theme_type)?;
    let image_url = if theme_type == "IMAGE" {
        match payload
            .image_url
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
        {
            None => None,
            Some(url) => {
                let exists_for_conv: bool = sqlx::query_scalar(
                    "SELECT EXISTS( \
                         SELECT 1 FROM conversation_background_images \
                         WHERE conversation_id = $1 AND image_url = $2 \
                     )",
                )
                .bind(&conv_id)
                .bind(url)
                .fetch_one(&state.db.pg_pool)
                .await?;

                let valid_internal_path = (url.starts_with("/uploads/")
                    || url.starts_with("/media/"))
                    && crate::storage::normalize_object_key(url).is_some();

                if !exists_for_conv && !valid_internal_path {
                    return Err(AppError::BadRequest(
                        "image_url không hợp lệ cho hình nền cuộc trò chuyện".to_string(),
                    ));
                }
                Some(url.to_string())
            }
        }
    } else {
        None
    };

    sqlx::query(
        "INSERT INTO conversation_backgrounds (conversation_id, theme_type, image_url, updated_by, updated_at) \
         VALUES ($1, $2, $3, $4, NOW()) \
         ON CONFLICT (conversation_id) DO UPDATE \
         SET theme_type = EXCLUDED.theme_type, \
             image_url = EXCLUDED.image_url, \
             updated_by = EXCLUDED.updated_by, \
             updated_at = NOW()",
    )
    .bind(&conv_id)
    .bind(theme_type)
    .bind(&image_url)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    let updated_by_name: Option<String> = sqlx::query_scalar(
        "SELECT COALESCE(NULLIF(display_name, ''), handle, username) FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .flatten();

    let display = updated_by_name.clone().unwrap_or_else(|| "Một thành viên".to_string());
    let notice_text = format!("{display} đã thay đổi hình nền cuộc trò chuyện");
    let now_ms = chrono::Utc::now().timestamp_millis();

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ConversationBackgroundResponse {
            conversation_id: conv_id,
            theme_type: theme_type.to_string(),
            image_url,
            updated_by: Some(auth.user_id),
            updated_by_name,
            notice_text: Some(notice_text),
            updated_at_ms: now_ms,
        })),
    ))
}

/// POST /api/v1/conversations/{conv_id}/background/upload
/// Max 3 custom background images per conversation; uploading the 4th hard-deletes the oldest file + DB record.
pub async fn upload_conversation_background(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conv_id): Path<String>,
    mut multipart: Multipart,
) -> AppResult<(StatusCode, Json<ApiResponse<ConversationBackgroundResponse>>)> {
    let conv_id = conv_id.trim().to_string();
    if conv_id.is_empty() || conv_id.len() > 128 {
        return Err(AppError::BadRequest("conversation_id không hợp lệ".to_string()));
    }
    let (conv_id, _, _) = resolve_conversation_membership(&state, auth.user_id, &conv_id).await?;

    let mut file_bytes: Option<Vec<u8>> = None;

    while let Some(field) = multipart
        .next_field()
        .await
        .map_err(|e| AppError::BadRequest(format!("Multipart error: {e}")))?
    {
        if field.name() == Some("file") || field.name() == Some("image") {
            let data = field
                .bytes()
                .await
                .map_err(|e| AppError::BadRequest(format!("Không đọc được dữ liệu ảnh: {e}")))?;
            if data.len() > 10 * 1024 * 1024 {
                return Err(AppError::BadRequest("Ảnh nền vượt quá 10MB".to_string()));
            }
            file_bytes = Some(data.to_vec());
            break;
        }
    }

    let bytes = file_bytes.ok_or_else(|| AppError::BadRequest("Thiếu file ảnh nền".to_string()))?;
    let detected_ext = detect_bg_image_ext(&bytes).ok_or_else(|| {
        AppError::BadRequest(
            "Định dạng ảnh nền không hợp lệ (chỉ hỗ trợ JPEG, PNG, WebP)".to_string(),
        )
    })?;
    let resp = persist_conversation_background_bytes(&state, auth.user_id, &conv_id, &bytes, detected_ext).await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// POST /api/v1/conversations/{conv_id}/background/upload-json
/// Allows Rust Core `send_signed_api_request` to upload a compressed chat background image with Zero-Trust HMAC.
pub async fn upload_conversation_background_json(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(conv_id): Path<String>,
    Json(payload): Json<UploadConversationBackgroundJsonRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ConversationBackgroundResponse>>)> {
    use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64_STANDARD};

    let conv_id = conv_id.trim().to_string();
    if conv_id.is_empty() || conv_id.len() > 128 {
        return Err(AppError::BadRequest("conversation_id không hợp lệ".to_string()));
    }
    let (conv_id, _, _) = resolve_conversation_membership(&state, auth.user_id, &conv_id).await?;

    let clean_b64 = payload
        .image_base64
        .trim()
        .split_once(',')
        .map_or(payload.image_base64.trim(), |(_, rest)| rest);
    if clean_b64.is_empty() {
        return Err(AppError::BadRequest("Thiếu dữ liệu ảnh nền base64".to_string()));
    }
    let bytes = BASE64_STANDARD
        .decode(clean_b64)
        .map_err(|_| AppError::BadRequest("Dữ liệu image_base64 không hợp lệ".to_string()))?;
    let _ = &payload.content_type;
    let ext = detect_bg_image_ext(&bytes).ok_or_else(|| {
        AppError::BadRequest(
            "Định dạng ảnh nền không hợp lệ (chỉ hỗ trợ JPEG, PNG, WebP)".to_string(),
        )
    })?;
    let resp = persist_conversation_background_bytes(&state, auth.user_id, &conv_id, &bytes, ext).await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// GET /uploads/backgrounds/{filename} & GET /media/backgrounds/{filename}
/// Protected conversation background image streaming endpoint (JWT + conversation membership check + Range).
pub async fn serve_conversation_background(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: axum::http::HeaderMap,
) -> AppResult<impl axum::response::IntoResponse> {
    let Some(content_type) = validate_background_filename(&filename) else {
        return Err(AppError::BadRequest("Tên file ảnh nền không hợp lệ".to_string()));
    };
    let image_url = format!("/uploads/{BACKGROUNDS_UPLOAD_SUBDIR}/{filename}");
    let conv_id: Option<String> = sqlx::query_scalar(
        "SELECT conversation_id FROM conversation_background_images WHERE image_url = $1 \
         UNION ALL \
         SELECT conversation_id FROM conversation_backgrounds WHERE image_url = $1 \
         LIMIT 1",
    )
    .bind(&image_url)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(conv_id) = conv_id else {
        return Err(AppError::NotFound("Không tìm thấy ảnh nền cuộc trò chuyện".to_string()));
    };

    let _ = resolve_conversation_membership(&state, auth.user_id, &conv_id).await?;

    let primary_path = backgrounds_dir(&state).join(&filename);
    let safe_path = if tokio::fs::try_exists(&primary_path).await.unwrap_or(false) {
        primary_path
    } else {
        legacy_backgrounds_dir().join(&filename)
    };

    let range_header = headers
        .get(axum::http::header::RANGE)
        .and_then(|val| val.to_str().ok());

    crate::handlers::media::stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=86400",
        "Không tìm thấy tệp ảnh nền",
    )
    .await
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hmac_sha1_matches_rfc2202_test_vector() {
        let mac = hmac_sha1(b"Jefe", b"what do ya want for nothing?");
        assert_eq!(hex::encode(mac), "effcdf6ae5eb2fa2d27416d5f184df9c259a7c79");
    }

    #[test]
    fn coturn_dynamic_credentials_have_24h_ttl_and_base64_signature() {
        let uid = Uuid::nil();
        let now = 1_700_000_000_i64;
        let (username, credential) =
            generate_coturn_hmac_sha1_credentials("super-secret", None, uid, now, 86_400);
        assert_eq!(username, format!("{}:{uid}", now + 86_400));
        assert!(!credential.is_empty());
    }

    #[test]
    fn parse_direct_conversation_id_accepts_underscore_format() {
        let u1 = Uuid::new_v4();
        let u2 = Uuid::new_v4();
        let conv_id = direct_conversation_id(u1, u2);
        let parsed = parse_direct_conversation_id(&conv_id, u1)
            .expect("valid direct conversation id")
            .expect("should match direct prefix");
        assert_eq!(parsed.0, conv_id);
        assert_eq!(parsed.1, u2);
    }

    #[test]
    fn parse_direct_conversation_id_rejects_colon_or_non_member() {
        let u1 = Uuid::new_v4();
        let u2 = Uuid::new_v4();
        let outsider = Uuid::new_v4();

        let legacy_colon = format!("direct:{u1}:{u2}");
        assert!(matches!(
            parse_direct_conversation_id(&legacy_colon, u1),
            Err(AppError::BadRequest(_))
        ));

        let conv_id = direct_conversation_id(u1, u2);
        assert!(matches!(
            parse_direct_conversation_id(&conv_id, outsider),
            Err(AppError::Forbidden(_))
        ));
    }
}
