use std::{
    collections::{HashMap, HashSet},
    net::SocketAddr,
};

use axum::{
    body::Bytes,
    extract::{ConnectInfo, Extension, Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use shared_types::{
    ApiResponse, AttachedProductSummaryDto, BookmarkPostResponse, CreateCommentRequest,
    DeletePostResponse, FeedPostDto, NotificationKind, PostAuthorDto, PostCommentDto,
    PostUpdateAction, PostVisibility, ReactCommentResponse, ReactPostRequest, ReactPostResponse,
    ReactionCountsDto, ReactionType, UploadedMediaResponse, WsEvent,
};
use sqlx::{postgres::PgRow, types::Json as SqlxJson, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        location::resolve_author_publish_location,
        location::resolve_viewer_reference_location,
        media::{
            ensure_finalized_video_exists, ensure_media_owned_for_attach, get_media_owner,
            record_media_owner, stream_file_with_range,
        },
        messages::cleanup_unreferenced_media_url,
        notifications::{create_and_push_notification, remove_post_like_notification},
        telemetry::{extract_client_ip, record_audit_log},
    },
    middleware::jwt_auth::AuthenticatedUser,
    search_normalizer::{
        compute_keyword_affinity_boost, compute_post_relevance_score, normalize_for_search,
    },
    state::AppState,
    storage::{
        normalize_object_key, sign_media_url_or_passthrough, DEFAULT_MEDIA_URL_TTL_SECS,
    },
};

pub const FEED_BROADCAST_CHANNEL: &str = "feed_channel";

const MAX_POST_UPLOAD_BYTES: usize = 500 * 1024;
const MAX_POST_IMAGES: usize = 10;
const DEFAULT_FEED_LIMIT: i64 = 10;
const MAX_FEED_LIMIT: i64 = 50;
const MAX_POST_CONTENT_CHARS: usize = 4000;
const MAX_COMMENT_CHARS: usize = 1000;

#[derive(Debug, Deserialize)]
pub struct FeedQuery {
    #[serde(default)]
    pub before_ts: Option<DateTime<Utc>>,
    #[serde(default)]
    pub before_id: Option<Uuid>,
    #[serde(default)]
    pub limit: Option<i64>,
    #[serde(default)]
    pub offset: Option<i64>,
    #[serde(default)]
    pub author_id: Option<Uuid>,
    #[serde(default)]
    pub mode: Option<String>,
    #[serde(default)]
    pub tab: Option<String>,
    #[serde(default)]
    pub lat: Option<f64>,
    #[serde(default)]
    pub lng: Option<f64>,
    #[serde(default, alias = "region_name", alias = "location")]
    pub province: Option<String>,
    #[serde(default, alias = "type", alias = "media_type")]
    pub content_type: Option<String>,
    #[serde(default, alias = "q")]
    pub keyword: Option<String>,
    #[serde(default, alias = "post_kind")]
    pub kind: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct CreatePostBody {
    pub content: String,
    #[serde(default)]
    pub image_urls: Vec<String>,
    #[serde(default)]
    pub video_url: Option<String>,
    #[serde(default, alias = "thumbnail_url")]
    pub video_thumbnail_url: Option<String>,
    #[serde(default, alias = "kind")]
    pub post_kind: Option<String>,
    #[serde(default)]
    pub visibility: Option<PostVisibility>,
    #[serde(default)]
    pub lat: Option<f64>,
    #[serde(default)]
    pub lng: Option<f64>,
    #[serde(default, alias = "region_name", alias = "location")]
    pub province: Option<String>,
    #[serde(default)]
    pub allow_download: Option<bool>,
    #[serde(default, alias = "music_track_id")]
    pub music_id: Option<String>,
    #[serde(default)]
    pub has_music: bool,
    #[serde(default)]
    pub attached_product_id: Option<Uuid>,
}

#[derive(Debug, Serialize)]
pub struct FeedPostWithLocationDto {
    #[serde(flatten)]
    pub post: FeedPostDto,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub province: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub region_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_km: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_label: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct FeedPageWithLocationResponse {
    pub posts: Vec<FeedPostWithLocationDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_ts: Option<DateTime<Utc>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_id: Option<Uuid>,
    pub has_more: bool,
    pub mode: String,
}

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

pub(crate) async fn find_active_partner_id(state: &AppState, user_id: Uuid) -> AppResult<Option<Uuid>> {
    let row = sqlx::query(
        "SELECT user_1_id, user_2_id \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('ACTIVE', 'MARRIED') \
         LIMIT 1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Ok(None);
    };

    let u1: Uuid = row.try_get("user_1_id")?;
    let u2: Option<Uuid> = row.try_get("user_2_id")?;
    if u1 == user_id {
        Ok(u2)
    } else {
        Ok(Some(u1))
    }
}

async fn publish_post_updated(
    state: &AppState,
    post_id: Uuid,
    author_id: Uuid,
    visibility: PostVisibility,
    action: PostUpdateAction,
) {
    let event = WsEvent::PostUpdated {
        post_id,
        author_id,
        action,
        updated_at: Utc::now(),
    };
    let Ok(payload) = serde_json::to_string(&event) else {
        return;
    };
    let mut conn = state.db.redis_conn.clone();

    match visibility {
        PostVisibility::Couple => {
            let mut channels = vec![format!("user_channel:{author_id}")];
            if let Ok(Some(partner_id)) = find_active_partner_id(state, author_id).await {
                channels.push(format!("user_channel:{partner_id}"));
            }
            for ch in channels {
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(&ch)
                    .arg(&payload)
                    .query_async(&mut conn)
                    .await;
            }
        }
        PostVisibility::Private => {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{author_id}"))
                .arg(&payload)
                .query_async(&mut conn)
                .await;
        }
        PostVisibility::Friends => {
            let mut channels = std::collections::HashSet::new();
            channels.insert(format!("user_channel:{author_id}"));
            if let Ok(Some(partner_id)) = find_active_partner_id(state, author_id).await {
                channels.insert(format!("user_channel:{partner_id}"));
            }
            if let Ok(friend_ids) = sqlx::query_scalar::<_, Uuid>(
                "SELECT CASE WHEN requester_id = $1 THEN addressee_id ELSE requester_id END \
                 FROM friendships \
                 WHERE status = 'accepted' AND (requester_id = $1 OR addressee_id = $1)",
            )
            .bind(author_id)
            .fetch_all(&state.db.pg_pool)
            .await
            {
                for fid in friend_ids {
                    channels.insert(format!("user_channel:{fid}"));
                }
            }
            for ch in channels {
                let _: Result<i64, _> = redis::cmd("PUBLISH")
                    .arg(&ch)
                    .arg(&payload)
                    .query_async(&mut conn)
                    .await;
            }
        }
        PostVisibility::Public => {
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(FEED_BROADCAST_CHANNEL)
                .arg(&payload)
                .query_async(&mut conn)
                .await;
        }
    }
}

pub(crate) async fn ensure_post_accessible(
    state: &AppState,
    post_id: Uuid,
    viewer_id: Uuid,
) -> AppResult<(Uuid, PostVisibility)> {
    let row = sqlx::query(
        "SELECT author_id, visibility, COALESCE(is_hidden, FALSE) AS is_hidden \
         FROM posts WHERE id = $1",
    )
    .bind(post_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("Post not found".to_string()));
    };

    let is_hidden: bool = row.try_get("is_hidden").unwrap_or(false);
    if is_hidden {
        return Err(AppError::NotFound("Post not found".to_string()));
    }

    let author_id: Uuid = row.try_get("author_id")?;
    let vis_raw: String = row.try_get("visibility")?;
    let visibility = PostVisibility::from_db_str(&vis_raw);

    if author_id != viewer_id {
        let is_blocked: bool = sqlx::query_scalar(
            "SELECT EXISTS ( \
                 SELECT 1 FROM user_blocks b \
                 WHERE (b.blocker_id = $1 AND b.blocked_id = $2) \
                    OR (b.blocker_id = $2 AND b.blocked_id = $1) \
             )",
        )
        .bind(viewer_id)
        .bind(author_id)
        .fetch_one(&state.db.pg_pool)
        .await?;
        if is_blocked {
            return Err(AppError::Forbidden(
                "You do not have permission to access this post".to_string(),
            ));
        }

        match visibility {
            PostVisibility::Private => {
                return Err(AppError::Forbidden(
                    "This post is private".to_string(),
                ));
            }
            PostVisibility::Couple => {
                let partner = find_active_partner_id(state, viewer_id).await?;
                if partner != Some(author_id) {
                    return Err(AppError::Forbidden(
                        "You do not have permission to access this couple post".to_string(),
                    ));
                }
            }
            PostVisibility::Friends => {
                let is_friend: bool = sqlx::query_scalar(
                    "SELECT EXISTS ( \
                         SELECT 1 FROM friendships f \
                         WHERE f.status = 'accepted' \
                           AND ((f.requester_id = $1 AND f.addressee_id = $2) \
                             OR (f.requester_id = $2 AND f.addressee_id = $1)) \
                     )",
                )
                .bind(viewer_id)
                .bind(author_id)
                .fetch_one(&state.db.pg_pool)
                .await?;
                if !is_friend {
                    return Err(AppError::Forbidden(
                        "Only friends can access this post".to_string(),
                    ));
                }
            }
            PostVisibility::Public => {}
        }
    }

    Ok((author_id, visibility))
}

async fn fetch_reaction_counts_for_post(
    state: &AppState,
    post_id: Uuid,
) -> AppResult<ReactionCountsDto> {
    let rows = sqlx::query(
        "SELECT reaction_type, COUNT(*)::BIGINT AS cnt \
         FROM post_reactions \
         WHERE post_id = $1 \
         GROUP BY reaction_type",
    )
    .bind(post_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut counts = ReactionCountsDto::default();
    for row in rows {
        let rt_raw: String = row.try_get("reaction_type")?;
        let cnt: i64 = row.try_get("cnt")?;
        if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
            counts.add_type(rt, cnt);
        }
    }
    Ok(counts)
}

pub async fn upload_post_image(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedMediaResponse>>)> {
    if body.is_empty() {
        return Err(AppError::BadRequest("Uploaded image is empty".to_string()));
    }
    if body.len() > MAX_POST_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Image exceeds 500KB upload limit".to_string(),
        ));
    }

    let Some(detected) = DetectedImageType::detect(&body) else {
        return Err(AppError::BadRequest(
            "Unsupported or corrupted image format (magic bytes must be WebP, JPEG, or PNG)"
                .to_string(),
        ));
    };

    let file_id = Uuid::now_v7();
    let filename = format!("{file_id}.{}", detected.extension());
    let object_key = format!("uploads/posts/{filename}");
    let size_bytes = body.len();

    state.media_storage.put_bytes(&object_key, &body).await?;
    record_media_owner(&state, &object_key, auth.user_id).await;

    let image_url = state
        .media_storage
        .sign_url(&object_key, DEFAULT_MEDIA_URL_TTL_SECS);

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedMediaResponse {
            image_url,
            size_bytes,
        })),
    ))
}

fn validate_post_image_filename(filename: &str) -> Option<&'static str> {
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

pub(crate) async fn ensure_post_image_accessible(
    state: &AppState,
    user_id: Uuid,
    filename: &str,
) -> AppResult<()> {
    let trimmed = filename.trim();
    if trimmed.is_empty()
        || trimmed.contains('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
        || validate_post_image_filename(trimmed).is_none()
    {
        return Err(AppError::BadRequest(
            "Invalid post media filename".to_string(),
        ));
    }

    let object_key = format!("uploads/posts/{trimmed}");
    if get_media_owner(state, &object_key).await == Some(user_id) {
        return Ok(());
    }

    let suffix_pattern = format!("%/posts/{trimmed}%");
    let exact_pattern = format!("%/posts/{trimmed}");

    let post_ids: Vec<Uuid> = sqlx::query_scalar(
        "SELECT id FROM posts \
         WHERE COALESCE(is_hidden, FALSE) = FALSE \
           AND ( \
               image_urls::text LIKE $1 \
               OR video_thumbnail_url LIKE $2 \
               OR video_thumbnail_url = $3 \
           ) \
         LIMIT 20",
    )
    .bind(&suffix_pattern)
    .bind(&suffix_pattern)
    .bind(&object_key)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut has_access = false;
    for post_id in post_ids {
        if ensure_post_accessible(state, post_id, user_id)
            .await
            .is_ok()
        {
            has_access = true;
            break;
        }
    }

    if !has_access {
        has_access = sqlx::query_scalar::<_, bool>(
            "SELECT ( \
                 EXISTS ( \
                     SELECT 1 FROM stories s \
                     WHERE ( \
                         s.media_url = $2 \
                         OR s.media_url LIKE $3 \
                         OR s.thumbnail_url = $2 \
                         OR s.thumbnail_url LIKE $3 \
                     ) \
                     AND ( \
                         s.author_id = $1 \
                         OR COALESCE(s.visibility, 'PUBLIC') = 'PUBLIC' \
                         OR (s.visibility = 'FRIENDS' AND EXISTS ( \
                             SELECT 1 FROM friendships f \
                             WHERE LOWER(f.status) = 'accepted' \
                               AND ((f.requester_id = $1 AND f.addressee_id = s.author_id) \
                                 OR (f.addressee_id = $1 AND f.requester_id = s.author_id)) \
                         )) \
                         OR (s.visibility = 'COUPLE' AND EXISTS ( \
                             SELECT 1 FROM couples c \
                             WHERE c.status IN ('ACTIVE', 'MARRIED') \
                               AND ((c.user_1_id = $1 AND c.user_2_id = s.author_id) \
                                 OR (c.user_2_id = $1 AND c.user_1_id = s.author_id)) \
                         )) \
                     ) \
                     AND NOT EXISTS ( \
                         SELECT 1 FROM user_blocks b \
                         WHERE (b.blocker_id = $1 AND b.blocked_id = s.author_id) \
                            OR (b.blocked_id = $1 AND b.blocker_id = s.author_id) \
                     ) \
                 ) \
                 OR EXISTS ( \
                     SELECT 1 \
                     FROM group_messages_or_posts gmp \
                     INNER JOIN group_members gm ON gm.group_id = gmp.group_id \
                     WHERE gm.user_id = $1 \
                       AND COALESCE(gmp.is_recalled, FALSE) = FALSE \
                       AND ( \
                           gmp.image_urls::text LIKE $4 \
                           OR gmp.video_thumbnail_url = $2 \
                           OR gmp.video_thumbnail_url LIKE $3 \
                       ) \
                 ) \
                 OR EXISTS ( \
                     SELECT 1 FROM messages m \
                     WHERE (m.sender_id = $1 OR m.receiver_id = $1) \
                       AND COALESCE(m.is_recalled, FALSE) = FALSE \
                       AND m.file_url IS NOT NULL \
                       AND (m.file_url = $2 OR m.file_url LIKE $4) \
                 ) \
             )",
        )
        .bind(user_id)
        .bind(&object_key)
        .bind(&exact_pattern)
        .bind(&suffix_pattern)
        .fetch_one(&state.db.pg_pool)
        .await?;
    }

    if !has_access {
        return Err(AppError::Forbidden(
            "Bạn không có quyền truy cập tệp media này".to_string(),
        ));
    }

    Ok(())
}

pub async fn serve_post_upload(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let Some(content_type) = validate_post_image_filename(&filename) else {
        return Err(AppError::BadRequest(
            "Invalid post media filename".to_string(),
        ));
    };

    ensure_post_image_accessible(&state, auth.user_id, &filename).await?;

    let safe_path = state.config.upload_dir.join("posts").join(&filename);
    let range_header = headers
        .get(axum::http::header::RANGE)
        .and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=31536000, immutable",
        "Uploaded file not found",
    )
    .await
}

pub async fn create_post(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<CreatePostBody>,
) -> AppResult<(StatusCode, Json<ApiResponse<FeedPostWithLocationDto>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:feed:create_post:{}", auth.user_id),
        15,
        60,
        "Bạn đăng bài quá nhanh. Vui lòng thử lại sau ít phút.",
    )
    .await?;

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

    if content.is_empty() && image_urls.is_empty() && video_url.is_none() {
        return Err(AppError::BadRequest(
            "Post must contain text content, at least 1 image, or a video".to_string(),
        ));
    }
    if content.chars().count() > MAX_POST_CONTENT_CHARS {
        return Err(AppError::BadRequest(
            "Post content exceeds 4000 characters".to_string(),
        ));
    }
    if image_urls.len() > MAX_POST_IMAGES {
        return Err(AppError::BadRequest(format!(
            "A post may include at most {MAX_POST_IMAGES} images"
        )));
    }
    let post_kind = match payload
        .post_kind
        .as_deref()
        .map(|s| s.trim().to_ascii_lowercase())
        .as_deref()
    {
        Some("clip") | Some("clips") | Some("reel") | Some("reels") => "clip",
        Some("post") | Some("") | None => "post",
        Some(other) => {
            return Err(AppError::BadRequest(format!(
                "Invalid post_kind '{other}': expected 'post' or 'clip'"
            )));
        }
    };
    if post_kind == "clip" {
        if video_url.is_none() {
            return Err(AppError::BadRequest(
                "A clip post must include a video".to_string(),
            ));
        }
        if !image_urls.is_empty() {
            return Err(AppError::BadRequest(
                "A standalone clip cannot include image_urls; use post_kind='post' for mixed media".to_string(),
            ));
        }
    }
    let mut normalized_image_urls = Vec::with_capacity(image_urls.len());
    for url in &image_urls {
        let Some(object_key) = normalize_object_key(url) else {
            return Err(AppError::BadRequest(
                "Invalid post image_url path".to_string(),
            ));
        };
        let Some(filename) = object_key.strip_prefix("uploads/posts/") else {
            return Err(AppError::BadRequest(
                "Invalid post image_url path".to_string(),
            ));
        };
        if validate_post_image_filename(filename).is_none() {
            return Err(AppError::BadRequest(
                "Invalid post image filename".to_string(),
            ));
        }
        ensure_media_owned_for_attach(&state, auth.user_id, &object_key).await?;
        normalized_image_urls.push(object_key);
    }
    let image_urls = normalized_image_urls;

    let video_url = if let Some(ref v_url) = video_url {
        let key = normalize_object_key(v_url)
            .ok_or_else(|| AppError::BadRequest("Invalid video_url path".to_string()))?;
        ensure_media_owned_for_attach(&state, auth.user_id, &key).await?;
        ensure_finalized_video_exists(&state.config.upload_dir, v_url).await?;
        Some(key)
    } else {
        None
    };

    let video_thumbnail_url = if let Some(ref thumb_url) = video_thumbnail_url {
        let Some(object_key) = normalize_object_key(thumb_url) else {
            return Err(AppError::BadRequest(
                "Invalid post video_thumbnail_url path".to_string(),
            ));
        };
        let Some(filename) = object_key.strip_prefix("uploads/posts/") else {
            return Err(AppError::BadRequest(
                "Invalid post video_thumbnail_url path".to_string(),
            ));
        };
        if validate_post_image_filename(filename).is_none() {
            return Err(AppError::BadRequest(
                "Invalid post video_thumbnail_url filename".to_string(),
            ));
        }
        ensure_media_owned_for_attach(&state, auth.user_id, &object_key).await?;
        Some(object_key)
    } else {
        None
    };

    let requested_visibility = payload.visibility.unwrap_or(PostVisibility::Public);
    let visibility = match requested_visibility {
        PostVisibility::Couple => {
            let partner = find_active_partner_id(&state, auth.user_id).await?;
            if partner.is_none() {
                return Err(AppError::Forbidden(
                    "Active couple required to publish a COUPLE visibility post".to_string(),
                ));
            }
            PostVisibility::Couple
        }
        PostVisibility::Friends => PostVisibility::Friends,
        PostVisibility::Private => PostVisibility::Private,
        PostVisibility::Public => PostVisibility::Public,
    };

    let (post_lat, post_lng, post_province) = resolve_author_publish_location(
        &state,
        auth.user_id,
        payload.lat,
        payload.lng,
        payload.province.as_deref(),
    )
    .await?;

    let media_type = if video_url.is_some() {
        "video"
    } else if !image_urls.is_empty() {
        "image"
    } else {
        "text"
    };

    let music_id = payload
        .music_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| {
            if s.chars().count() > 128 {
                return Err(AppError::BadRequest(
                    "music_id exceeds 128 characters".to_string(),
                ));
            }
            Ok(s.to_string())
        })
        .transpose()?;
    let has_music = payload.has_music || music_id.is_some();
    let allow_download = if has_music {
        false
    } else {
        payload.allow_download.unwrap_or(true)
    };

    let attached_product_id = payload.attached_product_id;
    let attached_product: Option<AttachedProductSummaryDto> =
        if let Some(product_id) = attached_product_id {
            let prod_row = sqlx::query(
                "SELECT id, title, price, media_urls \
                 FROM market_items \
                 WHERE id = $1 AND COALESCE(status, 'active') <> 'deleted'",
            )
            .bind(product_id)
            .fetch_optional(&state.db.pg_pool)
            .await?;

            let Some(prod_row) = prod_row else {
                return Err(AppError::BadRequest(
                    "Sản phẩm đính kèm không tồn tại hoặc đã bị xóa".to_string(),
                ));
            };
            let media_urls: SqlxJson<Vec<String>> = prod_row.try_get("media_urls")?;
            let thumbnail_url = media_urls
                .0
                .into_iter()
                .find(|u| !u.trim().is_empty())
                .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u));
            Some(AttachedProductSummaryDto {
                id: prod_row.try_get("id")?,
                title: prod_row.try_get("title")?,
                price: prod_row.try_get("price")?,
                thumbnail_url,
            })
        } else {
            None
        };

    let post_id = Uuid::now_v7();
    let inserted = sqlx::query(
        "INSERT INTO posts (id, author_id, content, image_urls, video_url, video_thumbnail_url, media_type, post_kind, visibility, latitude, longitude, province, allow_download, music_id, has_music, attached_product_id) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16) \
         RETURNING created_at",
    )
    .bind(post_id)
    .bind(auth.user_id)
    .bind(&content)
    .bind(SqlxJson(&image_urls))
    .bind(&video_url)
    .bind(&video_thumbnail_url)
    .bind(media_type)
    .bind(post_kind)
    .bind(visibility.as_db_str())
    .bind(post_lat)
    .bind(post_lng)
    .bind(&post_province)
    .bind(allow_download)
    .bind(&music_id)
    .bind(has_music)
    .bind(attached_product_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let created_at: DateTime<Utc> = inserted.try_get("created_at")?;

    let author_row = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

        let signed_thumb = video_thumbnail_url
            .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u));
        let post = FeedPostDto {
        id: post_id,
        author: PostAuthorDto {
            id: author_row.try_get("id")?,
            username: author_row.try_get("username")?,
            display_name: author_row.try_get("display_name")?,
            avatar_url: author_row.try_get("avatar_url")?,
            is_verified_real_user: author_row.try_get("is_verified_real_user").unwrap_or(false),
            is_live: false,
            active_live_room_id: None,
        },
        content,
        image_urls: image_urls
            .into_iter()
            .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u))
            .collect(),
        video_url: video_url.map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u)),
        video_thumbnail_url: signed_thumb.clone(),
        thumbnail_url: signed_thumb,
        media_type: media_type.to_string(),
        post_kind: post_kind.to_string(),
        visibility,
        reactions: ReactionCountsDto::default(),
        my_reaction: None,
        is_bookmarked: false,
        comments_count: 0,
        likes_count: 0,
        is_liked: false,
        reactions_count: HashMap::new(),
        user_reaction: None,
        allow_download,
        music_id,
        has_music,
        attached_product_id,
        attached_product,
        created_at,
    };

    publish_post_updated(
        &state,
        post.id,
        auth.user_id,
        visibility,
        PostUpdateAction::Created,
    )
    .await;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "CREATE_POST",
        serde_json::json!({
            "post_id": post.id,
            "visibility": visibility.as_db_str()
        }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(FeedPostWithLocationDto {
            post,
            province: post_province.clone(),
            region_name: post_province,
            distance_km: None,
            distance_label: None,
        })),
    ))
}

/// GET /api/v1/posts/clips (và /api/posts/clips, /api/v1/clips)
/// Trả về luồng Video ngắn độc lập (`post_kind = 'clip'`), không trộn bài viết Trang chủ (`post_kind = 'post'`).
pub async fn get_clips(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(mut query): Query<FeedQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<FeedPageWithLocationResponse>>)> {
    query.kind = Some("clip".to_string());
    query.content_type = Some("video".to_string());
    get_feed(State(state), Extension(auth), Query(query)).await
}

pub async fn get_feed(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<FeedQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<FeedPageWithLocationResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:feed:get_feed:{}", auth.user_id),
        60,
        60,
        "Bạn tải bảng tin quá nhanh. Vui lòng thử lại sau giây lát.",
    )
    .await?;

    let limit = query
        .limit
        .unwrap_or(DEFAULT_FEED_LIMIT)
        .clamp(1, MAX_FEED_LIMIT);
    let fetch_limit = limit + 1;
    let limit_usize = usize::try_from(limit).unwrap_or(10);
    let feed_max_age_days = state.config.feed_max_age_days.max(1);

    let requested_tab = query.tab.as_deref().or(query.mode.as_deref());
    let is_nearby = requested_tab.is_some_and(|m| {
        matches!(
            m.trim().to_ascii_lowercase().as_str(),
            "nearby" | "region" | "area" | "khu_vuc" | "local"
        )
    });
    let explicit_province = query
        .province
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string);
    let normalized_mode = if is_nearby { "nearby" } else { "recommended" };
    let normalized_content_type = normalize_post_type_filter(query.content_type.as_deref());
    let post_kind_filter: Option<&str> = match query
        .kind
        .as_deref()
        .map(|s| s.trim().to_ascii_lowercase())
        .as_deref()
    {
        Some("clip") | Some("clips") | Some("reel") | Some("reels") => Some("clip"),
        Some("all") => None,
        Some("post") | Some("posts") => Some("post"),
        _ => {
            if query.author_id.is_some() {
                None
            } else {
                Some("post")
            }
        }
    };

    let mut recent_search_keywords = if !is_nearby && query.author_id.is_none() {
        load_user_search_keywords(&state, auth.user_id).await
    } else {
        Vec::new()
    };
    if let Some(explicit_kw) = query.keyword.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        let norm_kw = normalize_for_search(explicit_kw);
        if norm_kw.chars().count() >= 2 {
            record_user_search_keyword(&state, auth.user_id, explicit_kw).await;
            if !recent_search_keywords.iter().any(|k| k == &norm_kw) {
                recent_search_keywords.insert(0, norm_kw);
            }
        }
    }

    let active_partner_id = find_active_partner_id(&state, auth.user_id).await?;
    let (ref_lat, ref_lng, ref_province_token) = if is_nearby || (query.lat.is_some() && query.lng.is_some()) {
        resolve_viewer_reference_location(
            &state,
            auth.user_id,
            query.lat,
            query.lng,
            query.province.as_deref(),
        )
        .await?
    } else {
        (None, None, None)
    };

    let (selected_rows, has_more): (Vec<PgRow>, bool) = if is_nearby {
        let rows = if let (Some(before_ts), Some(before_id)) = (query.before_ts, query.before_id) {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')) ELSE NULL END) AS eff_province, \
                        CASE \
                            WHEN $6::DOUBLE PRECISION IS NOT NULL AND $7::DOUBLE PRECISION IS NOT NULL \
                             AND COALESCE(p.latitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.latitude ELSE NULL END) IS NOT NULL \
                             AND COALESCE(p.longitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.longitude ELSE NULL END) IS NOT NULL THEN \
                                6371.0 * 2.0 * ASIN(SQRT(LEAST(1.0, GREATEST(0.0, \
                                    POWER(SIN(RADIANS(COALESCE(p.latitude, ul.latitude) - $6) / 2.0), 2) + \
                                    COS(RADIANS($6)) * COS(RADIANS(COALESCE(p.latitude, ul.latitude))) * \
                                    POWER(SIN(RADIANS(COALESCE(p.longitude, ul.longitude) - $7) / 2.0), 2) \
                                )))) \
                            ELSE NULL \
                        END AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND ($3::uuid IS NULL OR p.author_id = $3) \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 AND ( \
                     $10::TEXT IS NULL \
                     OR ($10 = 'clip' AND ( \
                         p.post_kind = 'clip' \
                         OR ( \
                             NULLIF(TRIM(p.video_url), '') IS NOT NULL \
                             AND jsonb_array_length(COALESCE(p.image_urls, '[]'::jsonb)) = 0 \
                             AND (p.post_kind IS NULL OR p.post_kind = 'post') \
                         ) \
                     )) \
                     OR ($10 <> 'clip' AND COALESCE(p.post_kind, 'post') = $10) \
                 ) \
                 AND ( \
                     $11::TEXT IS NULL \
                     OR LOWER(COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')) ELSE '' END, '')) LIKE '%' || LOWER($11) || '%' \
                 ) \
                 AND ($3::uuid IS NOT NULL OR p.created_at >= NOW() - MAKE_INTERVAL(days => $9)) \
                 AND (p.created_at, p.id) < ($4, $5) \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $8",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(query.author_id)
            .bind(before_ts)
            .bind(before_id)
            .bind(ref_lat)
            .bind(ref_lng)
            .bind(fetch_limit)
            .bind(feed_max_age_days)
            .bind(post_kind_filter)
            .bind(explicit_province.as_deref())
            .fetch_all(&state.db.pg_pool)
            .await?
        } else {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')) ELSE NULL END) AS eff_province, \
                        CASE \
                            WHEN $4::DOUBLE PRECISION IS NOT NULL AND $5::DOUBLE PRECISION IS NOT NULL \
                             AND COALESCE(p.latitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.latitude ELSE NULL END) IS NOT NULL \
                             AND COALESCE(p.longitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.longitude ELSE NULL END) IS NOT NULL THEN \
                                6371.0 * 2.0 * ASIN(SQRT(LEAST(1.0, GREATEST(0.0, \
                                    POWER(SIN(RADIANS(COALESCE(p.latitude, ul.latitude) - $4) / 2.0), 2) + \
                                    COS(RADIANS($4)) * COS(RADIANS(COALESCE(p.latitude, ul.latitude))) * \
                                    POWER(SIN(RADIANS(COALESCE(p.longitude, ul.longitude) - $5) / 2.0), 2) \
                                )))) \
                            ELSE NULL \
                        END AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND ($3::uuid IS NULL OR p.author_id = $3) \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 AND ( \
                     $9::TEXT IS NULL \
                     OR ($9 = 'clip' AND ( \
                         p.post_kind = 'clip' \
                         OR ( \
                             NULLIF(TRIM(p.video_url), '') IS NOT NULL \
                             AND jsonb_array_length(COALESCE(p.image_urls, '[]'::jsonb)) = 0 \
                             AND (p.post_kind IS NULL OR p.post_kind = 'post') \
                         ) \
                     )) \
                     OR ($9 <> 'clip' AND COALESCE(p.post_kind, 'post') = $9) \
                 ) \
                 AND ( \
                     $10::TEXT IS NULL \
                     OR LOWER(COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')) ELSE '' END, '')) LIKE '%' || LOWER($10) || '%' \
                 ) \
                 AND ($3::uuid IS NOT NULL OR p.created_at >= NOW() - MAKE_INTERVAL(days => $8)) \
                 ORDER BY \
                     CASE \
                         WHEN $6::TEXT IS NOT NULL \
                          AND COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')) ELSE NULL END) IS NOT NULL \
                          AND LOWER(COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), ''), COALESCE(NULLIF(TRIM(ul.city_district), ''), NULLIF(TRIM(ul.region_name), '')))) LIKE '%' || LOWER($6) || '%' THEN 0 \
                         WHEN $4::DOUBLE PRECISION IS NOT NULL AND $5::DOUBLE PRECISION IS NOT NULL \
                          AND COALESCE(p.latitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.latitude ELSE NULL END) IS NOT NULL \
                          AND COALESCE(p.longitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.longitude ELSE NULL END) IS NOT NULL THEN 1 \
                         ELSE 2 \
                     END ASC, \
                     CASE \
                         WHEN $4::DOUBLE PRECISION IS NOT NULL AND $5::DOUBLE PRECISION IS NOT NULL \
                          AND COALESCE(p.latitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.latitude ELSE NULL END) IS NOT NULL \
                          AND COALESCE(p.longitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.longitude ELSE NULL END) IS NOT NULL THEN \
                             6371.0 * 2.0 * ASIN(SQRT(LEAST(1.0, GREATEST(0.0, \
                                 POWER(SIN(RADIANS(COALESCE(p.latitude, ul.latitude) - $4) / 2.0), 2) + \
                                 COS(RADIANS($4)) * COS(RADIANS(COALESCE(p.latitude, ul.latitude))) * \
                                 POWER(SIN(RADIANS(COALESCE(p.longitude, ul.longitude) - $5) / 2.0), 2) \
                             )))) \
                         ELSE 999999.0 \
                     END ASC, \
                     p.created_at DESC, \
                     p.id DESC \
                 LIMIT $7",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(query.author_id)
            .bind(ref_lat)
            .bind(ref_lng)
            .bind(ref_province_token.as_deref())
            .bind(fetch_limit)
            .bind(feed_max_age_days)
            .bind(post_kind_filter)
            .bind(explicit_province.as_deref())
            .fetch_all(&state.db.pg_pool)
            .await?
        };
        let more = rows.len() > limit_usize;
        let mut selected: Vec<PgRow> = rows.into_iter().take(limit_usize).collect();
        // Fallback nếu tab Khu vực (hoặc bộ lọc tỉnh thành / giới hạn ngày) trả về rỗng ở trang đầu:
        // vẫn trả về đầy đủ bài viết công khai mới nhất để không bao giờ bị trắng feed.
        if selected.is_empty() && query.before_ts.is_none() && query.before_id.is_none() {
            let fallback_rows = sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), '')) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR p.author_id = $1 \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $3",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(limit)
            .fetch_all(&state.db.pg_pool)
            .await?;
            selected = fallback_rows;
        }
        (selected, more)
    } else if query.author_id.is_some() {
        let rows = if let (Some(before_ts), Some(before_id)) = (query.before_ts, query.before_id) {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND p.author_id = $3 \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 AND (p.created_at, p.id) < ($4, $5) \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $6",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(query.author_id)
            .bind(before_ts)
            .bind(before_id)
            .bind(fetch_limit)
            .fetch_all(&state.db.pg_pool)
            .await?
        } else {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND p.author_id = $3 \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $4",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(query.author_id)
            .bind(fetch_limit)
            .fetch_all(&state.db.pg_pool)
            .await?
        };
        let more = rows.len() > limit_usize;
        let selected = rows.into_iter().take(limit_usize).collect();
        (selected, more)
    } else {
        // Home Feed Ranking: 70% Friend/Self (newest first) / 30% Discovery (hot score, <=72h priority, 5% weight if already interacted)
        let friend_quota = ((limit_usize * 7) + 5) / 10;
        let discover_quota = limit_usize.saturating_sub(friend_quota);
        let raw_offset = query.offset.unwrap_or(0).clamp(0, 100_000);
        let is_fresh_page =
            query.before_ts.is_none() && query.before_id.is_none() && raw_offset == 0;

        let seen_key = format!("feed_seen_discover:{}", auth.user_id);
        let mut seen_discover_ids: Vec<Uuid> = Vec::new();
        {
            let mut conn = state.db.redis_conn.clone();
            if is_fresh_page {
                let _: Result<i64, _> = redis::cmd("DEL").arg(&seen_key).query_async(&mut conn).await;
            } else if query.offset.is_none()
                && let Ok(members) = redis::cmd("SMEMBERS")
                    .arg(&seen_key)
                    .query_async::<Vec<String>>(&mut conn)
                    .await
                {
                    seen_discover_ids = members
                        .into_iter()
                        .filter_map(|s| Uuid::parse_str(&s).ok())
                        .collect();
                }
        }

        let friend_offset = if query.before_ts.is_none() {
            let quota_i64 = i64::try_from(friend_quota).unwrap_or(10);
            let computed = i128::from(raw_offset)
                .saturating_mul(i128::from(quota_i64))
                / i128::from(limit.max(1));
            i64::try_from(computed).unwrap_or(raw_offset).clamp(0, raw_offset)
        } else {
            0
        };
        let discover_offset = if query.before_ts.is_none() {
            raw_offset.saturating_sub(friend_offset)
        } else {
            0
        };

        let friend_rows = if let (Some(before_ts), Some(before_id)) = (query.before_ts, query.before_id) {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND ( \
                     p.author_id = $1 \
                     OR p.author_id = $2 \
                     OR EXISTS ( \
                         SELECT 1 FROM friendships f \
                         WHERE LOWER(f.status) = 'accepted' \
                           AND ((f.requester_id = $1 AND f.addressee_id = p.author_id) \
                             OR (f.requester_id = p.author_id AND f.addressee_id = $1)) \
                     ) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 AND ( \
                     $7::TEXT IS NULL \
                     OR ($7 = 'clip' AND ( \
                         p.post_kind = 'clip' \
                         OR ( \
                             NULLIF(TRIM(p.video_url), '') IS NOT NULL \
                             AND jsonb_array_length(COALESCE(p.image_urls, '[]'::jsonb)) = 0 \
                             AND (p.post_kind IS NULL OR p.post_kind = 'post') \
                         ) \
                     )) \
                     OR ($7 <> 'clip' AND COALESCE(p.post_kind, 'post') = $7) \
                 ) \
                 AND p.created_at >= NOW() - MAKE_INTERVAL(days => $6) \
                 AND (p.created_at, p.id) < ($3, $4) \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $5",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(before_ts)
            .bind(before_id)
            .bind(fetch_limit)
            .bind(feed_max_age_days)
            .bind(post_kind_filter)
            .fetch_all(&state.db.pg_pool)
            .await?
        } else {
            sqlx::query(
                "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE ( \
                     p.visibility = 'PUBLIC' \
                     OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
                 ) \
                 AND ( \
                     p.author_id = $1 \
                     OR p.author_id = $2 \
                     OR EXISTS ( \
                         SELECT 1 FROM friendships f \
                         WHERE LOWER(f.status) = 'accepted' \
                           AND ((f.requester_id = $1 AND f.addressee_id = p.author_id) \
                             OR (f.requester_id = p.author_id AND f.addressee_id = $1)) \
                     ) \
                 ) \
                 AND NOT EXISTS ( \
                     SELECT 1 FROM user_blocks b \
                     WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                        OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                 ) \
                 AND COALESCE(p.is_hidden, FALSE) = FALSE \
                 AND ( \
                     $6::TEXT IS NULL \
                     OR ($6 = 'clip' AND ( \
                         p.post_kind = 'clip' \
                         OR ( \
                             NULLIF(TRIM(p.video_url), '') IS NOT NULL \
                             AND jsonb_array_length(COALESCE(p.image_urls, '[]'::jsonb)) = 0 \
                             AND (p.post_kind IS NULL OR p.post_kind = 'post') \
                         ) \
                     )) \
                     OR ($6 <> 'clip' AND COALESCE(p.post_kind, 'post') = $6) \
                 ) \
                 AND p.created_at >= NOW() - MAKE_INTERVAL(days => $5) \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT $3 OFFSET $4",
            )
            .bind(auth.user_id)
            .bind(active_partner_id)
            .bind(fetch_limit)
            .bind(friend_offset)
            .bind(feed_max_age_days)
            .bind(post_kind_filter)
            .fetch_all(&state.db.pg_pool)
            .await?
        };

        let discover_candidate_limit = if recent_search_keywords.is_empty() {
            fetch_limit
        } else {
            (fetch_limit * 4).clamp(40, 120)
        };
        let content_type_param: Option<&str> = match normalized_content_type {
            "video" => Some("video"),
            "post" => Some("post"),
            _ => None,
        };

        let mut discover_rows = sqlx::query(
            "WITH eligible_posts AS ( \
                 SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                        COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                        u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                        COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                        NULL::DOUBLE PRECISION AS distance_km, \
                        ( \
                            EXISTS (SELECT 1 FROM post_reactions pr WHERE pr.post_id = p.id AND pr.user_id = $1) \
                            OR EXISTS (SELECT 1 FROM post_comments pc WHERE pc.post_id = p.id AND pc.author_id = $1) \
                        ) AS has_interacted, \
                        CASE WHEN p.created_at >= NOW() - INTERVAL '72 hours' THEN 1 ELSE 0 END AS is_recent_72h, \
                        CASE WHEN p.id = ANY($3) THEN 1 ELSE 0 END AS is_seen_discover \
                 FROM posts p \
                 INNER JOIN users u ON u.id = p.author_id \
                 LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
                 WHERE p.visibility = 'PUBLIC' \
                   AND p.author_id <> $1 \
                   AND ($2::uuid IS NULL OR p.author_id <> $2) \
                   AND NOT EXISTS ( \
                       SELECT 1 FROM friendships f \
                       WHERE LOWER(f.status) = 'accepted' \
                         AND ((f.requester_id = $1 AND f.addressee_id = p.author_id) \
                           OR (f.requester_id = p.author_id AND f.addressee_id = $1)) \
                   ) \
                   AND NOT EXISTS ( \
                       SELECT 1 FROM user_blocks b \
                       WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                          OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
                   ) \
                   AND COALESCE(p.is_hidden, FALSE) = FALSE \
                   AND ( \
                       $8::TEXT IS NULL \
                       OR ($8 = 'clip' AND ( \
                           p.post_kind = 'clip' \
                           OR ( \
                               NULLIF(TRIM(p.video_url), '') IS NOT NULL \
                               AND jsonb_array_length(COALESCE(p.image_urls, '[]'::jsonb)) = 0 \
                               AND (p.post_kind IS NULL OR p.post_kind = 'post') \
                           ) \
                       )) \
                       OR ($8 <> 'clip' AND COALESCE(p.post_kind, 'post') = $8) \
                   ) \
                   AND p.created_at >= NOW() - MAKE_INTERVAL(days => $6) \
                   AND ( \
                       $7::TEXT IS NULL \
                       OR ($7 = 'video' AND (NULLIF(TRIM(p.video_url), '') IS NOT NULL OR LOWER(COALESCE(p.media_type, '')) = 'video')) \
                       OR ($7 = 'post' AND NULLIF(TRIM(p.video_url), '') IS NULL AND LOWER(COALESCE(p.media_type, 'text')) <> 'video') \
                   ) \
                 ORDER BY p.created_at DESC, p.id DESC \
                 LIMIT 300 \
             ) \
             SELECT ep.id, ep.author_id, ep.content, ep.image_urls, ep.video_url, ep.video_thumbnail_url, ep.attached_product_id, \
                    ep.media_type, ep.post_kind, ep.visibility, ep.allow_download, ep.music_id, ep.has_music, ep.created_at, \
                    ep.username, ep.display_name, ep.avatar_url, ep.is_verified_real_user, \
                    ep.eff_province, ep.distance_km, ep.has_interacted, ep.is_recent_72h, ep.is_seen_discover, \
                    ( \
                        (COALESCE(rc.cnt, 0)::DOUBLE PRECISION * 2.0 + COALESCE(cc.cnt, 0)::DOUBLE PRECISION * 3.0) \
                        * CASE WHEN ep.has_interacted THEN 0.05 ELSE 1.0 END \
                    ) AS discover_score \
             FROM eligible_posts ep \
             LEFT JOIN ( \
                 SELECT post_id, COUNT(*)::BIGINT AS cnt \
                 FROM post_reactions \
                 WHERE post_id = ANY(ARRAY(SELECT id FROM eligible_posts)) \
                 GROUP BY post_id \
             ) rc ON rc.post_id = ep.id \
             LEFT JOIN ( \
                 SELECT post_id, COUNT(*)::BIGINT AS cnt \
                 FROM post_comments \
                 WHERE post_id = ANY(ARRAY(SELECT id FROM eligible_posts)) \
                 GROUP BY post_id \
             ) cc ON cc.post_id = ep.id \
             ORDER BY \
                 ep.is_seen_discover ASC, \
                 ep.has_interacted ASC, \
                 ep.is_recent_72h DESC, \
                 discover_score DESC, \
                 ep.created_at DESC, \
                 ep.id DESC \
             LIMIT $4 OFFSET $5",
        )
        .bind(auth.user_id)
        .bind(active_partner_id)
        .bind(&seen_discover_ids)
        .bind(discover_candidate_limit)
        .bind(discover_offset)
        .bind(feed_max_age_days)
        .bind(content_type_param)
        .bind(post_kind_filter)
        .fetch_all(&state.db.pg_pool)
        .await?;

        if !recent_search_keywords.is_empty() && !discover_rows.is_empty() {
            let mut scored_rows: Vec<(i32, bool, f64, i32, DateTime<Utc>, PgRow)> = discover_rows
                .into_iter()
                .map(|row| {
                    let is_seen_discover = row.try_get::<i32, _>("is_seen_discover").unwrap_or(0);
                    let has_interacted = row.try_get::<bool, _>("has_interacted").unwrap_or(false);
                    let is_recent_72h = row.try_get::<i32, _>("is_recent_72h").unwrap_or(0);
                    let base_score = row.try_get::<f64, _>("discover_score").unwrap_or(0.0);
                    let created_at = row
                        .try_get::<DateTime<Utc>, _>("created_at")
                        .unwrap_or_else(|_| Utc::now());
                    let content = row.try_get::<String, _>("content").unwrap_or_default();
                    let display_name = row.try_get::<String, _>("display_name").unwrap_or_default();
                    let username = row.try_get::<String, _>("username").unwrap_or_default();

                    let kw_boost = compute_keyword_affinity_boost(
                        &recent_search_keywords,
                        &content,
                        &display_name,
                        &username,
                    );
                    let combined_score = base_score + (kw_boost * 1.25);
                    (is_seen_discover, has_interacted, combined_score, is_recent_72h, created_at, row)
                })
                .collect();

            scored_rows.sort_by(|a, b| {
                a.0.cmp(&b.0)
                    .then_with(|| a.1.cmp(&b.1))
                    .then_with(|| b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal))
                    .then_with(|| b.3.cmp(&a.3))
                    .then_with(|| b.4.cmp(&a.4))
            });

            discover_rows = scored_rows
                .into_iter()
                .take(usize::try_from(fetch_limit).unwrap_or(11))
                .map(|(_, _, _, _, _, r)| r)
                .collect();
        }

        let mut friend_iter = friend_rows.into_iter();
        let mut discover_iter = discover_rows.into_iter();

        let mut picked_friends: Vec<PgRow> = Vec::with_capacity(limit_usize);
        for _ in 0..friend_quota {
            if let Some(r) = friend_iter.next() {
                picked_friends.push(r);
            } else {
                break;
            }
        }

        let mut picked_discovers: Vec<PgRow> = Vec::with_capacity(limit_usize);
        for _ in 0..discover_quota {
            if let Some(r) = discover_iter.next() {
                picked_discovers.push(r);
            } else {
                break;
            }
        }

        // Backfill any unused slots from the other pool so the feed stays full up to `limit`
        while picked_friends.len() + picked_discovers.len() < limit_usize {
            if let Some(r) = friend_iter.next() {
                picked_friends.push(r);
            } else if let Some(r) = discover_iter.next() {
                picked_discovers.push(r);
            } else {
                break;
            }
        }

        let has_more_friends = friend_iter.next().is_some();
        let has_more_discovers = discover_iter.next().is_some();

        let new_discover_ids: Vec<String> = picked_discovers
            .iter()
            .filter_map(|r| r.try_get::<Uuid, _>("id").ok().map(|id| id.to_string()))
            .collect();
        if !new_discover_ids.is_empty() && query.offset.is_none() {
            let mut conn = state.db.redis_conn.clone();
            let _: Result<i64, _> = redis::cmd("SADD")
                .arg(&seen_key)
                .arg(&new_discover_ids)
                .query_async(&mut conn)
                .await;
            let _: Result<i64, _> = redis::cmd("EXPIRE")
                .arg(&seen_key)
                .arg(600)
                .query_async(&mut conn)
                .await;
        }

        // Interleave ~70% friend / ~30% discover, keeping a friend post at the very end when available
        // so cursor pagination `(next_before_ts, next_before_id)` advances cleanly on friend timestamps.
        let total_picked = picked_friends.len() + picked_discovers.len();
        let mut merged: Vec<PgRow> = Vec::with_capacity(total_picked);
        let tail_friend = picked_friends.pop();

        let mut f_drain = picked_friends.into_iter();
        let mut d_drain = picked_discovers.into_iter();
        loop {
            let mut pushed = false;
            for _ in 0..2 {
                if let Some(fr) = f_drain.next() {
                    merged.push(fr);
                    pushed = true;
                }
            }
            if let Some(dr) = d_drain.next() {
                merged.push(dr);
                pushed = true;
            }
            if !pushed {
                break;
            }
        }
        let mut merged = crate::handlers::recommendation::space_rows_by_author(merged);
        if let Some(tf) = tail_friend {
            merged.push(tf);
        }

        (merged, has_more_friends || has_more_discovers)
    };

    let base_posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &selected_rows).await?;
    let mut posts_with_location = Vec::with_capacity(base_posts.len());
    for (row, post) in selected_rows.iter().zip(base_posts.into_iter()) {
        let province: Option<String> = row.try_get("eff_province").ok().flatten();
        let distance_km: Option<f64> = row.try_get("distance_km").ok().flatten();
        let distance_label = crate::handlers::location::format_distance_label(distance_km);
        posts_with_location.push(FeedPostWithLocationDto {
            post,
            province: province.clone(),
            region_name: province,
            distance_km,
            distance_label,
        });
    }

    let (next_before_ts, next_before_id) = if has_more {
        posts_with_location
            .last()
            .map(|p| (Some(p.post.created_at), Some(p.post.id)))
            .unwrap_or((None, None))
    } else {
        (None, None)
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(FeedPageWithLocationResponse {
            posts: posts_with_location,
            next_before_ts,
            next_before_id,
            has_more,
            mode: normalized_mode.to_string(),
        })),
    ))
}

/// GET /api/v1/posts/{post_id} (và /api/posts/{post_id})
/// Trả về chi tiết một bài viết đầy đủ trường `created_at` (ISO 8601 UTC).
pub async fn get_post_detail(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<FeedPostDto>>)> {
    let _ = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let row = sqlx::query(
        "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM posts p \
         INNER JOIN users u ON u.id = p.author_id \
         WHERE p.id = $1 AND COALESCE(p.is_hidden, FALSE) = FALSE",
    )
    .bind(post_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Post not found".to_string()))?;

    let mut posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &[row]).await?;
    let post = posts
        .pop()
        .ok_or_else(|| AppError::NotFound("Post not found".to_string()))?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(post))))
}

pub(crate) async fn hydrate_feed_posts_from_rows(
    state: &AppState,
    viewer_id: Uuid,
    rows: &[PgRow],
) -> AppResult<Vec<FeedPostDto>> {
    let mut post_ids = Vec::with_capacity(rows.len());
    for row in rows {
        post_ids.push(row.try_get::<Uuid, _>("id")?);
    }

    let mut reactions_map: HashMap<Uuid, ReactionCountsDto> = HashMap::new();
    let mut my_reactions_map: HashMap<Uuid, ReactionType> = HashMap::new();
    let mut my_bookmarks_set: HashSet<Uuid> = HashSet::new();
    let mut comments_count_map: HashMap<Uuid, i64> = HashMap::new();

    if !post_ids.is_empty() {
        let reaction_rows = sqlx::query(
            "SELECT post_id, reaction_type, COUNT(*)::BIGINT AS cnt \
             FROM post_reactions \
             WHERE post_id = ANY($1) \
             GROUP BY post_id, reaction_type",
        )
        .bind(&post_ids)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in reaction_rows {
            let pid: Uuid = r.try_get("post_id")?;
            let rt_raw: String = r.try_get("reaction_type")?;
            let cnt: i64 = r.try_get("cnt")?;
            if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
                reactions_map.entry(pid).or_default().add_type(rt, cnt);
            }
        }

        let my_rows = sqlx::query(
            "SELECT post_id, reaction_type \
             FROM post_reactions \
             WHERE post_id = ANY($1) AND user_id = $2",
        )
        .bind(&post_ids)
        .bind(viewer_id)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in my_rows {
            let pid: Uuid = r.try_get("post_id")?;
            let rt_raw: String = r.try_get("reaction_type")?;
            if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
                my_reactions_map.insert(pid, rt);
            }
        }

        let bookmark_rows = sqlx::query(
            "SELECT post_id \
             FROM post_bookmarks \
             WHERE post_id = ANY($1) AND user_id = $2",
        )
        .bind(&post_ids)
        .bind(viewer_id)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in bookmark_rows {
            let pid: Uuid = r.try_get("post_id")?;
            my_bookmarks_set.insert(pid);
        }

        let comment_rows = sqlx::query(
            "SELECT post_id, COUNT(*)::BIGINT AS cnt \
             FROM post_comments \
             WHERE post_id = ANY($1) \
             GROUP BY post_id",
        )
        .bind(&post_ids)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in comment_rows {
            let pid: Uuid = r.try_get("post_id")?;
            let cnt: i64 = r.try_get("cnt")?;
            comments_count_map.insert(pid, cnt);
        }
    }

    let mut attached_products_map: HashMap<Uuid, AttachedProductSummaryDto> = HashMap::new();
    let attached_product_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Option<Uuid>, _>("attached_product_id").ok().flatten())
        .collect::<HashSet<_>>()
        .into_iter()
        .collect();
    if !attached_product_ids.is_empty() {
        let product_rows = sqlx::query(
            "SELECT id, title, price, media_urls \
             FROM market_items \
             WHERE id = ANY($1) AND COALESCE(status, 'active') <> 'deleted'",
        )
        .bind(&attached_product_ids)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for pr in product_rows {
            let pid: Uuid = pr.try_get("id")?;
            let media_urls: SqlxJson<Vec<String>> = pr.try_get("media_urls")?;
            let thumb = media_urls
                .0
                .into_iter()
                .find(|u| !u.trim().is_empty())
                .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u));
            attached_products_map.insert(
                pid,
                AttachedProductSummaryDto {
                    id: pid,
                    title: pr.try_get("title")?,
                    price: pr.try_get("price")?,
                    thumbnail_url: thumb,
                },
            );
        }
    }

    let author_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("author_id").ok())
        .collect();
    let live_hosts =
        crate::handlers::live::load_active_live_hosts_map(&state.db.pg_pool, &author_ids).await;
    let mut posts = Vec::with_capacity(rows.len());
    for row in rows {
        let id: Uuid = row.try_get("id")?;
        let vis_raw: String = row.try_get("visibility")?;
        let image_urls_json: SqlxJson<Vec<String>> = row.try_get("image_urls")?;
        let video_url: Option<String> = row.try_get("video_url").ok().flatten();
        let media_type: String = row
            .try_get::<String, _>("media_type")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| {
                if video_url.is_some() {
                    "video".to_string()
                } else if !image_urls_json.0.is_empty() {
                    "image".to_string()
                } else {
                    "text".to_string()
                }
            });

            let reaction_counts = reactions_map.remove(&id).unwrap_or_default();
            let my_react = my_reactions_map.remove(&id);
            let reactions_count = reaction_counts.as_map();
            let likes_count = reaction_counts.total;
            let is_liked = my_react.is_some();
            let user_reaction = my_react.map(|r| r.to_wire_key().to_string());
            let music_id: Option<String> = row
                .try_get::<Option<String>, _>("music_id")
                .ok()
                .flatten()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            let has_music = row.try_get::<bool, _>("has_music").unwrap_or(false) || music_id.is_some();
            let raw_allow_download = row.try_get::<bool, _>("allow_download").unwrap_or(true);
            let allow_download = if has_music { false } else { raw_allow_download };
            let signed_thumb = row
                .try_get::<Option<String>, _>("video_thumbnail_url")
                .ok()
                .flatten()
                .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u));
            let attached_product_id = row
                .try_get::<Option<Uuid>, _>("attached_product_id")
                .ok()
                .flatten();
            let attached_product = attached_product_id
                .and_then(|pid| attached_products_map.get(&pid).cloned());

            let f_author_id: Uuid = row.try_get("author_id")?;
            posts.push(FeedPostDto {
                id,
                author: PostAuthorDto {
                    id: f_author_id,
                    username: row.try_get("username")?,
                    display_name: row.try_get("display_name")?,
                    avatar_url: row.try_get("avatar_url")?,
                    is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                    is_live: live_hosts.contains_key(&f_author_id),
                    active_live_room_id: live_hosts.get(&f_author_id).copied(),
                },
                content: row.try_get("content")?,
                image_urls: image_urls_json
                    .0
                    .into_iter()
                    .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u))
                    .collect(),
                video_url: video_url
                    .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u)),
                video_thumbnail_url: signed_thumb.clone(),
                thumbnail_url: signed_thumb,
                media_type,
                post_kind: row
                    .try_get::<String, _>("post_kind")
                    .ok()
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or_else(|| "post".to_string()),
                visibility: PostVisibility::from_db_str(&vis_raw),
                reactions: reaction_counts,
                my_reaction: my_react,
                is_bookmarked: my_bookmarks_set.contains(&id),
                comments_count: comments_count_map.remove(&id).unwrap_or(0),
                likes_count,
                is_liked,
                reactions_count,
                user_reaction,
                allow_download,
                music_id,
                has_music,
                attached_product_id,
                attached_product,
                created_at: row.try_get("created_at")?,
            });
    }

    Ok(posts)
}

/// POST /api/posts/{post_id}/bookmark (và /api/v1/posts/{post_id}/bookmark)
/// Toggle lưu / bỏ lưu bài viết riêng tư. Tuyệt đối KHÔNG tạo thông báo cho chủ bài viết.
pub async fn toggle_post_bookmark(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<BookmarkPostResponse>>)> {
    let _ = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let deleted = sqlx::query("DELETE FROM post_bookmarks WHERE user_id = $1 AND post_id = $2")
        .bind(auth.user_id)
        .bind(post_id)
        .execute(&state.db.pg_pool)
        .await?;

    let is_bookmarked = if deleted.rows_affected() > 0 {
        false
    } else {
        sqlx::query(
            "INSERT INTO post_bookmarks (user_id, post_id) \
             VALUES ($1, $2) \
             ON CONFLICT (user_id, post_id) DO NOTHING",
        )
        .bind(auth.user_id)
        .bind(post_id)
        .execute(&state.db.pg_pool)
        .await?;
        true
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(BookmarkPostResponse {
            post_id,
            is_bookmarked,
        })),
    ))
}

/// GET /api/users/me/bookmarks (và /api/v1/users/me/bookmarks)
/// Danh sách bài viết/ảnh/video đã lưu (mới lưu nhất lên đầu).
pub async fn get_my_bookmarks(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<FeedPostDto>>>)> {
    let active_partner_id = find_active_partner_id(&state, auth.user_id).await?;

    let rows = sqlx::query(
        "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM post_bookmarks pb \
         INNER JOIN posts p ON p.id = pb.post_id \
         INNER JOIN users u ON u.id = p.author_id \
         WHERE pb.user_id = $1 \
           AND ( \
               p.visibility = 'PUBLIC' \
               OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
           ) \
           AND COALESCE(p.is_hidden, FALSE) = FALSE \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                  OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
           ) \
         ORDER BY pb.created_at DESC, p.id DESC \
         LIMIT 100",
    )
    .bind(auth.user_id)
    .bind(active_partner_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &rows).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(posts))))
}

/// GET /api/users/me/likes (và /api/v1/users/me/likes)
/// Danh sách bài viết/ảnh/video đã thả tim/thích (mới thích nhất lên đầu).
pub async fn get_my_likes(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<FeedPostDto>>>)> {
    let active_partner_id = find_active_partner_id(&state, auth.user_id).await?;

    let rows = sqlx::query(
        "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
         FROM post_reactions pr \
         INNER JOIN posts p ON p.id = pr.post_id \
         INNER JOIN users u ON u.id = p.author_id \
         WHERE pr.user_id = $1 \
           AND ( \
               p.visibility = 'PUBLIC' \
               OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
           ) \
           AND COALESCE(p.is_hidden, FALSE) = FALSE \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                  OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
           ) \
         ORDER BY pr.created_at DESC, p.id DESC \
         LIMIT 100",
    )
    .bind(auth.user_id)
    .bind(active_partner_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &rows).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(posts))))
}

fn default_reaction_type() -> String {
    "heart".to_string()
}

fn parse_requested_reaction(
    reaction_type: Option<&str>,
    reaction: Option<&str>,
) -> AppResult<ReactionType> {
    let raw_opt = reaction_type
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .or_else(|| reaction.map(str::trim).filter(|s| !s.is_empty()));

    let raw = raw_opt.unwrap_or("heart");
    ReactionType::from_wire_or_db(raw).ok_or_else(|| {
        AppError::BadRequest(
            "Invalid reaction_type. Supported: heart, love, like, haha, care, sad, angry, rage"
                .to_string(),
        )
    })
}

pub async fn react_post(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
    payload: Option<Json<ReactPostRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactPostResponse>>)> {
    let (author_id, visibility) = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let requested_rt = if let Some(Json(ref p)) = payload {
        parse_requested_reaction(p.reaction_type.as_deref(), p.reaction.as_deref())?
    } else {
        ReactionType::Love
    };

    let existing_row = sqlx::query(
        "SELECT reaction_type FROM post_reactions WHERE post_id = $1 AND user_id = $2",
    )
    .bind(post_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let final_rt = if let Some(r) = existing_row {
        let existing_raw: String = r.try_get("reaction_type")?;
        if ReactionType::from_db_str(&existing_raw) == Some(requested_rt) {
            sqlx::query("DELETE FROM post_reactions WHERE post_id = $1 AND user_id = $2")
                .bind(post_id)
                .bind(auth.user_id)
                .execute(&state.db.pg_pool)
                .await?;
            remove_post_like_notification(&state, author_id, auth.user_id, post_id).await;
            None
        } else {
            sqlx::query(
                "UPDATE post_reactions SET reaction_type = $3, created_at = NOW() \
                 WHERE post_id = $1 AND user_id = $2",
            )
            .bind(post_id)
            .bind(auth.user_id)
            .bind(requested_rt.as_db_str())
            .execute(&state.db.pg_pool)
            .await?;
            Some(requested_rt)
        }
    } else {
        sqlx::query(
            "INSERT INTO post_reactions (post_id, user_id, reaction_type) \
             VALUES ($1, $2, $3) \
             ON CONFLICT (post_id, user_id) DO UPDATE SET reaction_type = EXCLUDED.reaction_type, created_at = NOW()",
        )
        .bind(post_id)
        .bind(auth.user_id)
        .bind(requested_rt.as_db_str())
        .execute(&state.db.pg_pool)
        .await?;
        Some(requested_rt)
    };

    let reactions = fetch_reaction_counts_for_post(&state, post_id).await?;
    let likes_count = reactions.total;
    let is_liked = final_rt.is_some();
    let reactions_count = reactions.as_map();
    let user_reaction = final_rt.map(|r| r.to_wire_key().to_string());

    publish_post_updated(
        &state,
        post_id,
        author_id,
        visibility,
        PostUpdateAction::ReactionChanged,
    )
    .await;

    if final_rt.is_some() && author_id != auth.user_id {
        create_and_push_notification(
            &state,
            author_id,
            auth.user_id,
            NotificationKind::PostLike,
            Some(post_id),
            None,
            None,
            "",
        )
        .await;
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ReactPostResponse {
            post_id,
            reactions,
            my_reaction: final_rt,
            likes_count,
            is_liked,
            reactions_count,
            user_reaction,
        })),
    ))
}

pub async fn unreact_post(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactPostResponse>>)> {
    let (author_id, visibility) = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    sqlx::query("DELETE FROM post_reactions WHERE post_id = $1 AND user_id = $2")
        .bind(post_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    let reactions = fetch_reaction_counts_for_post(&state, post_id).await?;
    let likes_count = reactions.total;
    let is_liked = false;
    let reactions_count = reactions.as_map();
    let user_reaction = None;

    publish_post_updated(
        &state,
        post_id,
        author_id,
        visibility,
        PostUpdateAction::ReactionChanged,
    )
    .await;

    remove_post_like_notification(&state, author_id, auth.user_id, post_id).await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ReactPostResponse {
            post_id,
            reactions,
            my_reaction: None,
            likes_count,
            is_liked,
            reactions_count,
            user_reaction,
        })),
    ))
}

#[derive(Debug, Deserialize, Default)]
pub struct ReactCommentRequest {
    #[serde(default = "default_reaction_type")]
    pub reaction_type: String,
    #[serde(default)]
    pub reaction: Option<String>,
}

async fn fetch_reaction_counts_for_comment(
    state: &AppState,
    comment_id: Uuid,
) -> AppResult<ReactionCountsDto> {
    let rows = sqlx::query(
        "SELECT reaction_type, COUNT(*)::BIGINT AS cnt \
         FROM comment_reactions \
         WHERE comment_id = $1 \
         GROUP BY reaction_type",
    )
    .bind(comment_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut counts = ReactionCountsDto::default();
    for row in rows {
        let rt_raw: String = row.try_get("reaction_type")?;
        let cnt: i64 = row.try_get("cnt")?;
        if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
            counts.add_type(rt, cnt);
        }
    }
    Ok(counts)
}

pub async fn react_comment(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(comment_id): Path<Uuid>,
    payload: Option<Json<ReactCommentRequest>>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactCommentResponse>>)> {
    let comment_row = sqlx::query(
        "SELECT post_id, author_id FROM post_comments WHERE id = $1",
    )
    .bind(comment_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(comment_row) = comment_row else {
        return Err(AppError::NotFound("Comment not found".to_string()));
    };

    let post_id: Uuid = comment_row.try_get("post_id")?;
    let _ = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let requested_rt = if let Some(Json(ref p)) = payload {
        parse_requested_reaction(Some(&p.reaction_type), p.reaction.as_deref())?
    } else {
        ReactionType::Love
    };

    let existing_row = sqlx::query(
        "SELECT reaction_type FROM comment_reactions WHERE comment_id = $1 AND user_id = $2",
    )
    .bind(comment_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let final_rt = if let Some(r) = existing_row {
        let existing_raw: String = r.try_get("reaction_type")?;
        if ReactionType::from_db_str(&existing_raw) == Some(requested_rt) {
            sqlx::query("DELETE FROM comment_reactions WHERE comment_id = $1 AND user_id = $2")
                .bind(comment_id)
                .bind(auth.user_id)
                .execute(&state.db.pg_pool)
                .await?;
            None
        } else {
            sqlx::query(
                "UPDATE comment_reactions SET reaction_type = $3, created_at = NOW() \
                 WHERE comment_id = $1 AND user_id = $2",
            )
            .bind(comment_id)
            .bind(auth.user_id)
            .bind(requested_rt.as_db_str())
            .execute(&state.db.pg_pool)
            .await?;
            Some(requested_rt)
        }
    } else {
        sqlx::query(
            "INSERT INTO comment_reactions (comment_id, user_id, reaction_type) \
             VALUES ($1, $2, $3) \
             ON CONFLICT (comment_id, user_id) DO UPDATE SET reaction_type = EXCLUDED.reaction_type, created_at = NOW()",
        )
        .bind(comment_id)
        .bind(auth.user_id)
        .bind(requested_rt.as_db_str())
        .execute(&state.db.pg_pool)
        .await?;
        Some(requested_rt)
    };

    let counts = fetch_reaction_counts_for_comment(&state, comment_id).await?;
    let reactions_count = counts.as_map();
    let likes_count = counts.total;
    let is_liked = final_rt.is_some();
    let user_reaction = final_rt.map(|r| r.to_wire_key().to_string());

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ReactCommentResponse {
            comment_id,
            reactions_count,
            user_reaction,
            likes_count,
            is_liked,
        })),
    ))
}

pub async fn unreact_comment(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(comment_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<ReactCommentResponse>>)> {
    let comment_row = sqlx::query(
        "SELECT post_id FROM post_comments WHERE id = $1",
    )
    .bind(comment_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(comment_row) = comment_row else {
        return Err(AppError::NotFound("Comment not found".to_string()));
    };

    let post_id: Uuid = comment_row.try_get("post_id")?;
    let _ = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    sqlx::query("DELETE FROM comment_reactions WHERE comment_id = $1 AND user_id = $2")
        .bind(comment_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    let counts = fetch_reaction_counts_for_comment(&state, comment_id).await?;
    let reactions_count = counts.as_map();
    let likes_count = counts.total;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(ReactCommentResponse {
            comment_id,
            reactions_count,
            user_reaction: None,
            likes_count,
            is_liked: false,
        })),
    ))
}

pub async fn delete_comment(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(comment_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<serde_json::Value>>)> {
    let row = sqlx::query(
        "SELECT c.post_id, c.author_id, p.author_id AS post_author_id \
         FROM post_comments c \
         INNER JOIN posts p ON p.id = c.post_id \
         WHERE c.id = $1",
    )
    .bind(comment_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound("Comment not found".to_string()));
    };

    let post_id: Uuid = row.try_get("post_id")?;
    let comment_author_id: Uuid = row.try_get("author_id")?;
    let post_author_id: Uuid = row.try_get("post_author_id")?;

    if comment_author_id != auth.user_id && post_author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Bạn không có quyền xóa bình luận này.".to_string(),
        ));
    }

    let _ = sqlx::query(
        "DELETE FROM comment_reactions WHERE comment_id IN (SELECT id FROM post_comments WHERE id = $1 OR parent_id = $1)",
    )
    .bind(comment_id)
    .execute(&state.db.pg_pool)
    .await;

    let _ = sqlx::query(
        "DELETE FROM notifications WHERE comment_id IN (SELECT id FROM post_comments WHERE id = $1 OR parent_id = $1)",
    )
    .bind(comment_id)
    .execute(&state.db.pg_pool)
    .await;

    sqlx::query("DELETE FROM post_comments WHERE id = $1 OR parent_id = $1")
        .bind(comment_id)
        .execute(&state.db.pg_pool)
        .await?;

    let remaining_count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*)::BIGINT FROM post_comments WHERE post_id = $1",
    )
    .bind(post_id)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(0);

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(serde_json::json!({
            "comment_id": comment_id,
            "post_id": post_id,
            "comments_count": remaining_count,
        }))),
    ))
}

pub async fn list_comments(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<PostCommentDto>>>)> {
    let _ = ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let rows = sqlx::query(
        "SELECT id, post_id, author_id, content, parent_id, created_at, \
                username, display_name, avatar_url, is_verified_real_user \
         FROM ( \
             SELECT c.id, c.post_id, c.author_id, c.content, c.parent_id, c.created_at, \
                    u.username, u.display_name, u.avatar_url, u.is_verified_real_user \
             FROM post_comments c \
             INNER JOIN users u ON u.id = c.author_id \
             WHERE c.post_id = $1 \
             ORDER BY c.created_at DESC, c.id DESC \
             LIMIT 200 \
         ) sub \
         ORDER BY sub.created_at ASC, sub.id ASC",
    )
    .bind(post_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let comment_ids: Vec<Uuid> = rows
        .iter()
        .filter_map(|r| r.try_get::<Uuid, _>("id").ok())
        .collect();
    let mut counts_map: HashMap<Uuid, ReactionCountsDto> = HashMap::new();
    let mut my_reactions_map: HashMap<Uuid, ReactionType> = HashMap::new();

    if !comment_ids.is_empty() {
        let reaction_rows = sqlx::query(
            "SELECT comment_id, reaction_type, COUNT(*)::BIGINT AS cnt \
             FROM comment_reactions \
             WHERE comment_id = ANY($1) \
             GROUP BY comment_id, reaction_type",
        )
        .bind(&comment_ids)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in reaction_rows {
            let cid: Uuid = r.try_get("comment_id")?;
            let rt_raw: String = r.try_get("reaction_type")?;
            let cnt: i64 = r.try_get("cnt")?;
            if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
                counts_map.entry(cid).or_default().add_type(rt, cnt);
            }
        }

        let my_rows = sqlx::query(
            "SELECT comment_id, reaction_type \
             FROM comment_reactions \
             WHERE comment_id = ANY($1) AND user_id = $2",
        )
        .bind(&comment_ids)
        .bind(auth.user_id)
        .fetch_all(&state.db.pg_pool)
        .await?;

        for r in my_rows {
            let cid: Uuid = r.try_get("comment_id")?;
            let rt_raw: String = r.try_get("reaction_type")?;
            if let Some(rt) = ReactionType::from_db_str(&rt_raw) {
                my_reactions_map.insert(cid, rt);
            }
        }
    }

    let mut comments = Vec::with_capacity(rows.len());
    for row in rows {
        let cid: Uuid = row.try_get("id")?;
        let counts = counts_map.remove(&cid).unwrap_or_default();
        let my_react = my_reactions_map.remove(&cid);
        let reactions_count = counts.as_map();
        let likes_count = counts.total;
        let is_liked = my_react.is_some();
        let user_reaction = my_react.map(|r| r.to_wire_key().to_string());
        let parent_id: Option<Uuid> = row.try_get("parent_id").ok().flatten();

        comments.push(PostCommentDto {
            id: cid,
            post_id: row.try_get("post_id")?,
            author: PostAuthorDto {
                id: row.try_get("author_id")?,
                username: row.try_get("username")?,
                display_name: row.try_get("display_name")?,
                avatar_url: row.try_get("avatar_url")?,
                is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
                is_live: false,
                active_live_room_id: None,
            },
            content: row.try_get("content")?,
            parent_id,
            likes_count,
            is_liked,
            reactions_count,
            user_reaction,
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(comments))))
}

fn extract_mentioned_handles(content: &str) -> Vec<String> {
    let mut handles = Vec::new();
    let mut seen = HashSet::new();
    let bytes = content.as_bytes();
    let mut i = 0;

    while i < bytes.len() {
        if bytes[i] == b'@' {
            let prev_is_boundary = i == 0
                || !(bytes[i - 1].is_ascii_alphanumeric() || bytes[i - 1] == b'_');
            if prev_is_boundary {
                let start = i + 1;
                let mut end = start;
                while end < bytes.len()
                    && (bytes[end].is_ascii_alphanumeric() || bytes[end] == b'_')
                {
                    end += 1;
                }
                let len = end - start;
                if (3..=32).contains(&len) {
                    let handle = content[start..end].to_ascii_lowercase();
                    if seen.insert(handle.clone()) {
                        handles.push(handle);
                        if handles.len() >= 20 {
                            break;
                        }
                    }
                }
                i = end;
                continue;
            }
        }
        i += 1;
    }

    handles
}

pub async fn create_comment(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(post_id): Path<Uuid>,
    Json(payload): Json<CreateCommentRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<PostCommentDto>>)> {
    let content = payload.content.trim().to_string();
    if content.is_empty() || content.chars().count() > MAX_COMMENT_CHARS {
        return Err(AppError::BadRequest(
            "Comment must be between 1 and 1000 characters".to_string(),
        ));
    }

    let (post_author_id, visibility) =
        ensure_post_accessible(&state, post_id, auth.user_id).await?;

    let mut parent_comment_author_id: Option<Uuid> = None;
    if let Some(pid) = payload.parent_id {
        let parent_row = sqlx::query("SELECT author_id FROM post_comments WHERE id = $1 AND post_id = $2")
            .bind(pid)
            .bind(post_id)
            .fetch_optional(&state.db.pg_pool)
            .await?;
        let Some(row) = parent_row else {
            return Err(AppError::BadRequest("Parent comment not found".to_string()));
        };
        parent_comment_author_id = row.try_get("author_id").ok();
    }

    let comment_id = Uuid::now_v7();
    let inserted = sqlx::query(
        "INSERT INTO post_comments (id, post_id, author_id, content, parent_id) \
         VALUES ($1, $2, $3, $4, $5) \
         RETURNING created_at",
    )
    .bind(comment_id)
    .bind(post_id)
    .bind(auth.user_id)
    .bind(&content)
    .bind(payload.parent_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let created_at: DateTime<Utc> = inserted.try_get("created_at")?;

    let author_row = sqlx::query(
        "SELECT id, username, display_name, avatar_url, is_verified_real_user FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = PostCommentDto {
        id: comment_id,
        post_id,
        author: PostAuthorDto {
            id: author_row.try_get("id")?,
            username: author_row.try_get("username")?,
            display_name: author_row.try_get("display_name")?,
            avatar_url: author_row.try_get("avatar_url")?,
            is_verified_real_user: author_row.try_get("is_verified_real_user").unwrap_or(false),
            is_live: false,
            active_live_room_id: None,
        },
        content,
        parent_id: payload.parent_id,
        likes_count: 0,
        is_liked: false,
        reactions_count: HashMap::new(),
        user_reaction: None,
        created_at,
    };

    let comment_preview = dto.content.clone();

    publish_post_updated(
        &state,
        post_id,
        post_author_id,
        visibility,
        PostUpdateAction::CommentAdded,
    )
    .await;

    let mentioned_handles = extract_mentioned_handles(&comment_preview);
    let mut notified_mention_ids: HashSet<Uuid> = HashSet::new();
    if !mentioned_handles.is_empty() {
        let friend_ids: Vec<Uuid> = sqlx::query_scalar(
            "SELECT u.id \
             FROM users u \
             WHERE u.id <> $1 \
               AND ( \
                   LOWER(COALESCE(NULLIF(TRIM(u.handle), ''), u.username)) = ANY($2) \
                   OR LOWER(u.username) = ANY($2) \
               ) \
               AND EXISTS ( \
                   SELECT 1 FROM friendships f \
                   WHERE LOWER(f.status) = 'accepted' \
                     AND ( \
                         (f.requester_id = $1 AND f.addressee_id = u.id) \
                         OR (f.requester_id = u.id AND f.addressee_id = $1) \
                     ) \
               ) \
               AND NOT EXISTS ( \
                   SELECT 1 FROM user_blocks b \
                   WHERE (b.blocker_id = $1 AND b.blocked_id = u.id) \
                      OR (b.blocker_id = u.id AND b.blocked_id = $1) \
               )",
        )
        .bind(auth.user_id)
        .bind(&mentioned_handles)
        .fetch_all(&state.db.pg_pool)
        .await
        .unwrap_or_default();

        let couple_partner_id = if visibility == PostVisibility::Couple {
            find_active_partner_id(&state, post_author_id).await.ok().flatten()
        } else {
            None
        };

        for mentioned_id in friend_ids {
            if visibility == PostVisibility::Couple
                && mentioned_id != post_author_id
                && couple_partner_id != Some(mentioned_id)
            {
                continue;
            }
            if notified_mention_ids.insert(mentioned_id) {
                create_and_push_notification(
                    &state,
                    mentioned_id,
                    auth.user_id,
                    NotificationKind::Mention,
                    Some(post_id),
                    Some(comment_id),
                    None,
                    &comment_preview,
                )
                .await;
            }
        }
    }

    if let (Some(parent_id), Some(parent_author_id)) = (payload.parent_id, parent_comment_author_id)
        && parent_author_id != auth.user_id
        && notified_mention_ids.insert(parent_author_id)
    {
        create_and_push_notification(
            &state,
            parent_author_id,
            auth.user_id,
            NotificationKind::PostComment,
            Some(post_id),
            Some(comment_id),
            Some(parent_id),
            &comment_preview,
        )
        .await;
    }

    if !notified_mention_ids.contains(&post_author_id) {
        create_and_push_notification(
            &state,
            post_author_id,
            auth.user_id,
            NotificationKind::PostComment,
            Some(post_id),
            Some(comment_id),
            payload.parent_id,
            &comment_preview,
        )
        .await;
    }

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// DELETE /api/posts/{post_id} (và /api/v1/posts/{post_id})
/// Chỉ tác giả bài viết (`post.author_id == auth.user_id`) mới có quyền xóa.
/// Xóa bài viết, các lượt thích/bình luận liên quan (ON DELETE CASCADE) và dọn file ảnh/video đính kèm trên đĩa.
pub async fn delete_post(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Path(post_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<DeletePostResponse>>)> {
    let row = sqlx::query(
        "SELECT author_id, image_urls, video_url, video_thumbnail_url, visibility \
         FROM posts WHERE id = $1",
    )
    .bind(post_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy bài viết cần xóa".to_string()))?;

    let author_id: Uuid = row.try_get("author_id")?;
    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ tác giả bài viết mới có quyền xóa bài viết này".to_string(),
        ));
    }

    let image_urls: SqlxJson<Vec<String>> = row.try_get("image_urls")?;
    let video_url: Option<String> = row.try_get("video_url").ok().flatten();
    let video_thumbnail_url: Option<String> = row.try_get("video_thumbnail_url").ok().flatten();
    let vis_raw: String = row.try_get("visibility")?;
    let visibility = PostVisibility::from_db_str(&vis_raw);

    let result = sqlx::query("DELETE FROM posts WHERE id = $1 AND author_id = $2")
        .bind(post_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    if result.rows_affected() == 0 {
        return Err(AppError::NotFound(
            "Không tìm thấy bài viết cần xóa".to_string(),
        ));
    }

    for url in &image_urls.0 {
        cleanup_unreferenced_media_url(&state, url).await;
    }
    if let Some(ref v_url) = video_url {
        cleanup_unreferenced_media_url(&state, v_url).await;
    }
    if let Some(ref thumb) = video_thumbnail_url {
        cleanup_unreferenced_media_url(&state, thumb).await;
    }

    publish_post_updated(
        &state,
        post_id,
        author_id,
        visibility,
        PostUpdateAction::Deleted,
    )
    .await;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "DELETE_POST",
        serde_json::json!({ "post_id": post_id }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(DeletePostResponse {
            deleted: true,
            post_id,
        })),
    ))
}


const SEARCH_HISTORY_MAX_ITEMS: isize = 15;
const SEARCH_HISTORY_TTL_SECS: i64 = 30 * 24 * 3600;

fn normalize_post_type_filter(raw: Option<&str>) -> &'static str {
    match raw.map(|s| s.trim().to_ascii_lowercase()).as_deref() {
        Some("video") | Some("videos") | Some("clip") | Some("clips") => "video",
        Some("post") | Some("posts") | Some("feed") | Some("text") | Some("image") => "post",
        _ => "all",
    }
}

fn search_history_redis_key(user_id: Uuid) -> String {
    format!("user_search_keywords:{user_id}")
}

async fn record_user_search_keyword(state: &AppState, user_id: Uuid, raw_query: &str) {
    let normalized = normalize_for_search(raw_query);
    if normalized.chars().count() < 2 {
        return;
    }
    let key = search_history_redis_key(user_id);
    let now_ms = Utc::now().timestamp_millis() as f64;
    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("ZADD")
            .arg(&key)
            .arg(now_ms)
            .arg(&normalized)
            .query_async(&mut conn)
            .await;
        let _: Result<i64, _> = redis::cmd("ZREMRANGEBYRANK")
            .arg(&key)
            .arg(0)
            .arg(-(SEARCH_HISTORY_MAX_ITEMS + 1))
            .query_async(&mut conn)
            .await;
        let _: Result<i64, _> = redis::cmd("EXPIRE")
            .arg(&key)
            .arg(SEARCH_HISTORY_TTL_SECS)
            .query_async(&mut conn)
            .await;
    }
}

async fn load_user_search_keywords(state: &AppState, user_id: Uuid) -> Vec<String> {
    let key = search_history_redis_key(user_id);
    let mut conn = state.db.redis_conn.clone();
    if let Ok(items) = redis::cmd("ZREVRANGE")
        .arg(&key)
        .arg(0)
        .arg(9)
        .query_async::<Vec<String>>(&mut conn)
        .await
    {
        return items;
    }
    Vec::new()
}

#[derive(Debug, Deserialize)]
pub struct SearchPostsQuery {
    #[serde(default, alias = "query", alias = "keyword")]
    pub q: Option<String>,
    #[serde(default, rename = "type", alias = "media_type")]
    pub post_type: Option<String>,
    #[serde(default)]
    pub limit: Option<i64>,
    #[serde(default)]
    pub offset: Option<i64>,
}

#[derive(Debug, Serialize)]
pub struct SearchPostItemDto {
    #[serde(flatten)]
    pub post: FeedPostWithLocationDto,
    pub content_kind: String,
    pub relevance_score: f64,
    pub matched_fields: Vec<String>,
}

#[derive(Debug, Serialize)]
pub struct SearchPostsResponse {
    pub query: String,
    pub normalized_query: String,
    #[serde(rename = "type")]
    pub post_type: String,
    pub total: usize,
    pub has_more: bool,
    pub posts: Vec<SearchPostItemDto>,
    #[serde(default)]
    pub videos: Vec<SearchPostItemDto>,
    #[serde(default)]
    pub regular_posts: Vec<SearchPostItemDto>,
}

#[derive(Debug, Serialize)]
pub struct SearchHistoryResponse {
    pub keywords: Vec<String>,
}

/// GET /api/v1/posts/search?q=...&type=all|video|post&limit=20&offset=0
/// Tìm kiếm sâu song ngữ Việt (có dấu & không dấu) - Anh cho cả Video (Clips) và Bài viết (Feed),
/// chấm điểm độ khớp đa trường (caption, hashtag, tên hiển thị, @username) và lưu lịch sử từ khóa.
pub async fn search_posts(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<SearchPostsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<SearchPostsResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:feed:search_posts:{}", auth.user_id),
        30,
        60,
        "Bạn tìm kiếm quá nhanh. Vui lòng thử lại sau giây lát.",
    )
    .await?;

    let raw_q = query.q.as_deref().unwrap_or("").trim();
    let normalized_query = normalize_for_search(raw_q);
    let post_type = normalize_post_type_filter(query.post_type.as_deref());
    let limit_i64 = query.limit.unwrap_or(20).clamp(1, 50);
    let offset_i64 = query.offset.unwrap_or(0).max(0);
    let limit = usize::try_from(limit_i64).unwrap_or(20);
    let offset = usize::try_from(offset_i64).unwrap_or(0);

    if normalized_query.is_empty() {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(SearchPostsResponse {
                query: raw_q.to_string(),
                normalized_query,
                post_type: post_type.to_string(),
                total: 0,
                has_more: false,
                posts: Vec::new(),
                videos: Vec::new(),
                regular_posts: Vec::new(),
            })),
        ));
    }

    record_user_search_keyword(&state, auth.user_id, raw_q).await;
    let active_partner_id = find_active_partner_id(&state, auth.user_id).await?;
    let type_filter_param: Option<&str> = match post_type {
        "video" => Some("video"),
        "post" => Some("post"),
        _ => None,
    };

    let raw_lower = raw_q.to_lowercase();
    let like_raw = format!("%{}%", raw_lower.replace('%', "\\%").replace('_', "\\_"));
    let like_norm = format!(
        "%{}%",
        normalized_query.replace('%', "\\%").replace('_', "\\_")
    );

    // Query PostgreSQL directly using pg_trgm + tsvector GIN indexes (no 500-row RAM scan)
    let page_rows = sqlx::query(
        "SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, p.attached_product_id, \
                COALESCE(p.media_type, 'text') AS media_type, COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
                u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
                COALESCE(NULLIF(TRIM(p.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                NULL::DOUBLE PRECISION AS distance_km, \
                ( \
                    ts_rank(to_tsvector('simple', COALESCE(p.content, '')), plainto_tsquery('simple', $4)) * 3.0 \
                    + GREATEST( \
                        similarity(LOWER(COALESCE(p.content, '')), $5), \
                        similarity(LOWER(COALESCE(u.username, '')), $5), \
                        similarity(LOWER(COALESCE(u.display_name, '')), $5) \
                    ) * 2.0 \
                    + CASE WHEN LOWER(COALESCE(p.content, '')) LIKE $6 ESCAPE '\\' THEN 1.5 ELSE 0.0 END \
                    + CASE WHEN LOWER(COALESCE(u.username, '')) LIKE $6 ESCAPE '\\' THEN 1.2 ELSE 0.0 END \
                    + CASE WHEN LOWER(COALESCE(u.display_name, '')) LIKE $6 ESCAPE '\\' THEN 1.2 ELSE 0.0 END \
                )::DOUBLE PRECISION AS pg_relevance_score, \
                COUNT(*) OVER()::BIGINT AS total_matches \
         FROM posts p \
         INNER JOIN users u ON u.id = p.author_id \
         LEFT JOIN user_locations ul ON ul.user_id = p.author_id \
         WHERE ( \
             p.visibility = 'PUBLIC' \
             OR (p.visibility = 'COUPLE' AND (p.author_id = $1 OR p.author_id = $2)) \
         ) \
         AND NOT EXISTS ( \
             SELECT 1 FROM user_blocks b \
             WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id) \
                OR (b.blocked_id = $1 AND b.blocker_id = p.author_id) \
         ) \
         AND COALESCE(p.is_hidden, FALSE) = FALSE \
         AND ( \
             $3::TEXT IS NULL \
             OR ($3 = 'video' AND (NULLIF(TRIM(p.video_url), '') IS NOT NULL OR LOWER(COALESCE(p.media_type, '')) = 'video')) \
             OR ($3 = 'post' AND NULLIF(TRIM(p.video_url), '') IS NULL AND LOWER(COALESCE(p.media_type, 'text')) <> 'video') \
         ) \
         AND ( \
             to_tsvector('simple', COALESCE(p.content, '')) @@ plainto_tsquery('simple', $4) \
             OR LOWER(COALESCE(p.content, '')) LIKE $6 ESCAPE '\\' \
             OR LOWER(COALESCE(p.content, '')) LIKE $7 ESCAPE '\\' \
             OR LOWER(COALESCE(u.username, '')) LIKE $6 ESCAPE '\\' \
             OR LOWER(COALESCE(u.username, '')) LIKE $7 ESCAPE '\\' \
             OR LOWER(COALESCE(u.display_name, '')) LIKE $6 ESCAPE '\\' \
             OR LOWER(COALESCE(u.display_name, '')) LIKE $7 ESCAPE '\\' \
             OR similarity(LOWER(COALESCE(p.content, '')), $5) > 0.18 \
             OR similarity(LOWER(COALESCE(u.username, '')), $5) > 0.25 \
             OR similarity(LOWER(COALESCE(u.display_name, '')), $5) > 0.25 \
         ) \
         ORDER BY pg_relevance_score DESC, p.created_at DESC, p.id DESC \
         LIMIT $8 OFFSET $9",
    )
    .bind(auth.user_id)
    .bind(active_partner_id)
    .bind(type_filter_param)
    .bind(raw_q)
    .bind(&raw_lower)
    .bind(&like_raw)
    .bind(&like_norm)
    .bind(limit_i64)
    .bind(offset_i64)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let total: usize = page_rows
        .first()
        .and_then(|r| r.try_get::<i64, _>("total_matches").ok())
        .and_then(|v| usize::try_from(v.max(0)).ok())
        .unwrap_or(0);
    let has_more = offset.saturating_add(limit) < total;

    let now = Utc::now();
    let mut page_meta: Vec<(f64, Vec<String>, Option<String>)> = Vec::with_capacity(page_rows.len());
    for row in &page_rows {
        let content = row.try_get::<String, _>("content").unwrap_or_default();
        let display_name = row.try_get::<String, _>("display_name").unwrap_or_default();
        let username = row.try_get::<String, _>("username").unwrap_or_default();
        let created_at = row.try_get::<DateTime<Utc>, _>("created_at").unwrap_or(now);
        let age_hours = ((now - created_at).num_minutes().max(0) as f64) / 60.0;
        let pg_score = row
            .try_get::<f64, _>("pg_relevance_score")
            .unwrap_or(0.0);
        let rel = compute_post_relevance_score(
            raw_q,
            &content,
            &display_name,
            &username,
            0,
            0,
            age_hours,
        );
        let fields = if rel.matched_fields.is_empty() {
            vec!["content".to_string()]
        } else {
            rel.matched_fields.into_iter().map(str::to_string).collect()
        };
        let final_score = if rel.score > 0.0 {
            rel.score + pg_score
        } else {
            pg_score
        };
        let province: Option<String> = row.try_get("eff_province").ok().flatten();
        page_meta.push((final_score, fields, province));
    }

    let hydrated_posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &page_rows).await?;
    let mut posts = Vec::with_capacity(hydrated_posts.len());
    let mut videos = Vec::new();
    let mut regular_posts = Vec::new();

    for (post, (relevance_score, matched_fields, province)) in
        hydrated_posts.into_iter().zip(page_meta.into_iter())
    {
        let is_video = post.video_url.is_some() || post.media_type.eq_ignore_ascii_case("video");
        let content_kind = if is_video {
            "video".to_string()
        } else {
            "post".to_string()
        };
        let wrapped = FeedPostWithLocationDto {
            post,
            province: province.clone(),
            region_name: province,
            distance_km: None,
            distance_label: None,
        };
        if is_video {
            videos.push(SearchPostItemDto {
                post: FeedPostWithLocationDto {
                    post: wrapped.post.clone(),
                    province: wrapped.province.clone(),
                    region_name: wrapped.region_name.clone(),
                    distance_km: None,
                    distance_label: None,
                },
                content_kind: content_kind.clone(),
                relevance_score,
                matched_fields: matched_fields.clone(),
            });
        } else {
            regular_posts.push(SearchPostItemDto {
                post: FeedPostWithLocationDto {
                    post: wrapped.post.clone(),
                    province: wrapped.province.clone(),
                    region_name: wrapped.region_name.clone(),
                    distance_km: None,
                    distance_label: None,
                },
                content_kind: content_kind.clone(),
                relevance_score,
                matched_fields: matched_fields.clone(),
            });
        }
        posts.push(SearchPostItemDto {
            post: wrapped,
            content_kind,
            relevance_score,
            matched_fields,
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SearchPostsResponse {
            query: raw_q.to_string(),
            normalized_query,
            post_type: post_type.to_string(),
            total,
            has_more,
            posts,
            videos,
            regular_posts,
        })),
    ))
}

/// GET /api/v1/posts/search/history
/// Trả về danh sách từ khóa tìm kiếm gần đây của người dùng (dùng cho gợi ý & đề xuất).
pub async fn get_search_history(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<SearchHistoryResponse>>)> {
    let keywords = load_user_search_keywords(&state, auth.user_id).await;
    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SearchHistoryResponse { keywords })),
    ))
}

/// DELETE /api/v1/posts/search/history
/// Xóa lịch sử từ khóa tìm kiếm gần đây của người dùng.
pub async fn clear_search_history(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<SearchHistoryResponse>>)> {
    let key = search_history_redis_key(auth.user_id);
    {
        let mut conn = state.db.redis_conn.clone();
        let _: Result<i64, _> = redis::cmd("DEL").arg(&key).query_async(&mut conn).await;
    }
    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SearchHistoryResponse {
            keywords: Vec::new(),
        })),
    ))
}
