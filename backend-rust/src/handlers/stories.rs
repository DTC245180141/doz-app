use std::{collections::HashMap, net::SocketAddr, path::PathBuf};

use axum::{
    extract::{ConnectInfo, Extension, Path, Query, State},
    http::{HeaderMap, StatusCode},
    Json,
};
use chrono::{DateTime, Duration, Utc};
use serde::{Deserialize, Serialize};
use shared_types::{
    ApiResponse, NotificationKind, PostAuthorDto, StoryArchiveResponse, StoryAuthorBucketDto,
    StoryDto, StoryMediaType,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        location::{resolve_author_publish_location, resolve_viewer_reference_location},
        media::ensure_finalized_video_exists,
        notifications::create_and_push_notification,
        telemetry::{extract_client_ip, record_audit_log},
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
    storage::{
        normalize_object_key, resolve_object_key_disk_path, sign_media_url_or_passthrough,
        MediaStorage,
    },
};

const MAX_STORY_CAPTION_CHARS: usize = 500;
const MAX_MUSIC_TRACK_ID_CHARS: usize = 64;

fn validate_internal_story_media_url(raw: &str) -> Option<String> {
    let normalized = normalize_object_key(raw)?;
    if normalized.starts_with("uploads/posts/") || normalized.starts_with("uploads/videos/") {
        Some(normalized)
    } else {
        None
    }
}

fn map_story_row(
    row: &sqlx::postgres::PgRow,
    now: DateTime<Utc>,
    media_storage: &dyn MediaStorage,
) -> Result<StoryDto, sqlx::Error> {
    let media_type_raw: String = row.try_get("media_type")?;
    let created_at: DateTime<Utc> = row.try_get("created_at")?;
    let expires_at: DateTime<Utc> = row.try_get("expires_at")?;
    let raw_media_url: String = row.try_get("media_url")?;
    let raw_thumbnail_url: Option<String> = row.try_get("thumbnail_url")?;
    Ok(StoryDto {
        id: row.try_get("id")?,
        author: PostAuthorDto {
            id: row.try_get("author_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url")?,
            is_verified_real_user: row.try_get("is_verified_real_user")?,
            is_live: false,
            active_live_room_id: None,
        },
        media_type: StoryMediaType::from_db_str(&media_type_raw),
        media_url: sign_media_url_or_passthrough(media_storage, &raw_media_url),
        thumbnail_url: raw_thumbnail_url
            .map(|u| sign_media_url_or_passthrough(media_storage, &u)),
        caption: row.try_get("caption")?,
        caption_color_argb: row.try_get("caption_color_argb")?,
        music_track_id: row.try_get("music_track_id")?,
        is_archived: row.try_get("is_archived")?,
        is_viewed: row.try_get("is_viewed")?,
        is_expired: expires_at <= now,
        user_reaction: row.try_get::<Option<String>, _>("user_reaction").ok().flatten(),
        total_reactions: row.try_get::<i64, _>("total_reactions").unwrap_or(0),
        created_at,
        expires_at,
    })
}

fn resolve_upload_disk_path(upload_dir: &std::path::Path, url: &str) -> Option<PathBuf> {
    resolve_object_key_disk_path(upload_dir, url)
}

async fn cleanup_unreferenced_story_media(state: &AppState, media_url: &str) {
    let ref_count: i64 = sqlx::query_scalar(
        "SELECT \
            (SELECT COUNT(*) FROM stories WHERE media_url = $1 OR thumbnail_url = $1) \
          + (SELECT COUNT(*) FROM posts WHERE video_url = $1 OR video_thumbnail_url = $1)",
    )
    .bind(media_url)
    .fetch_one(&state.db.pg_pool)
    .await
    .unwrap_or(1);

    if ref_count == 0
        && let Some(disk_path) = resolve_upload_disk_path(&state.config.upload_dir, media_url) {
            let _ = tokio::fs::remove_file(disk_path).await;
        }
}

#[derive(Debug, Deserialize)]
pub struct CreateStoryBody {
    pub media_type: StoryMediaType,
    pub media_url: String,
    #[serde(default)]
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub caption: String,
    #[serde(default = "default_story_caption_color")]
    pub caption_color_argb: i64,
    #[serde(default)]
    pub music_track_id: Option<String>,
    #[serde(default)]
    pub visibility: Option<String>,
    #[serde(default)]
    pub lat: Option<f64>,
    #[serde(default)]
    pub lng: Option<f64>,
    #[serde(default)]
    pub province: Option<String>,
}

fn default_story_caption_color() -> i64 {
    -1
}

#[derive(Debug, Deserialize)]
pub struct StoriesFeedQuery {
    pub mode: Option<String>,
    pub lat: Option<f64>,
    pub lng: Option<f64>,
    pub province: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct StoryAuthorBucketWithLocationDto {
    #[serde(flatten)]
    pub bucket: StoryAuthorBucketDto,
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
pub struct StoriesFeedWithLocationResponse {
    pub buckets: Vec<StoryAuthorBucketWithLocationDto>,
    pub mode: String,
}

fn normalize_story_visibility(raw: Option<&str>) -> &'static str {
    match raw.map(str::trim).unwrap_or("PUBLIC").to_ascii_uppercase().as_str() {
        "COUPLE" => "COUPLE",
        "FRIENDS" => "FRIENDS",
        _ => "PUBLIC",
    }
}

/// Tạo Story mới:
/// - Mặc định đặt chế độ hiển thị là `PUBLIC` (công khai cho toàn bộ cộng đồng Soul-Link),
///   kèm tọa độ/khu vực (`latitude`, `longitude`, `province`) từ thiết bị hoặc fallback từ `user_locations`.
/// - Tự động đặt `expires_at = NOW() + 24 hours` cho bảng tin công khai và bật `is_archived = TRUE`.
pub async fn create_story(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(req): Json<CreateStoryBody>,
) -> AppResult<(StatusCode, Json<ApiResponse<StoryDto>>)> {
    let media_url = validate_internal_story_media_url(&req.media_url).ok_or_else(|| {
        AppError::BadRequest("Đường dẫn media Story không hợp lệ".to_string())
    })?;

    if req.media_type == StoryMediaType::Video
        || media_url.starts_with("uploads/videos/")
        || media_url.starts_with("/media/videos/")
        || media_url.starts_with("/api/v1/media/video/")
        || media_url.starts_with("/uploads/videos/")
    {
        ensure_finalized_video_exists(&state.config.upload_dir, &media_url).await?;
    }

    let thumbnail_url = match req.thumbnail_url.as_deref() {
        Some(raw) if !raw.trim().is_empty() => {
            Some(validate_internal_story_media_url(raw).ok_or_else(|| {
                AppError::BadRequest("Đường dẫn ảnh thu nhỏ Story không hợp lệ".to_string())
            })?)
        }
        _ => None,
    };

    let caption = req.caption.trim().to_string();
    if caption.chars().count() > MAX_STORY_CAPTION_CHARS {
        return Err(AppError::BadRequest(format!(
            "Chú thích Story tối đa {MAX_STORY_CAPTION_CHARS} ký tự"
        )));
    }

    let music_track_id = req
        .music_track_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| {
            if s.chars().count() > MAX_MUSIC_TRACK_ID_CHARS {
                return Err(AppError::BadRequest(
                    "Mã nhạc nền Story không hợp lệ".to_string(),
                ));
            }
            Ok(s.to_string())
        })
        .transpose()?;

    let visibility = normalize_story_visibility(req.visibility.as_deref());
    let (story_lat, story_lng, story_province) = resolve_author_publish_location(
        &state,
        auth.user_id,
        req.lat,
        req.lng,
        req.province.as_deref(),
    )
    .await?;

    let story_id = Uuid::now_v7();
    let now = Utc::now();
    let expires_at = now + Duration::hours(24);

    sqlx::query(
        "INSERT INTO stories \
         (id, author_id, media_type, media_url, thumbnail_url, caption, caption_color_argb, music_track_id, visibility, latitude, longitude, province, is_archived, expires_at, created_at) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, TRUE, $13, $14)",
    )
    .bind(story_id)
    .bind(auth.user_id)
    .bind(req.media_type.as_db_str())
    .bind(&media_url)
    .bind(&thumbnail_url)
    .bind(&caption)
    .bind(req.caption_color_argb)
    .bind(&music_track_id)
    .bind(visibility)
    .bind(story_lat)
    .bind(story_lng)
    .bind(&story_province)
    .bind(expires_at)
    .bind(now)
    .execute(&state.db.pg_pool)
    .await?;

    let author_row = sqlx::query(
        "SELECT username, display_name, avatar_url, COALESCE(is_verified_real_user, FALSE) AS is_verified_real_user \
         FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy người dùng".to_string()))?;

    let story = StoryDto {
        id: story_id,
        author: PostAuthorDto {
            id: auth.user_id,
            username: author_row.try_get("username")?,
            display_name: author_row.try_get("display_name")?,
            avatar_url: author_row.try_get("avatar_url")?,
            is_verified_real_user: author_row.try_get("is_verified_real_user")?,
            is_live: false,
            active_live_room_id: None,
        },
        media_type: req.media_type,
        media_url: sign_media_url_or_passthrough(&*state.media_storage, &media_url),
        thumbnail_url: thumbnail_url
            .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u)),
        caption,
        caption_color_argb: req.caption_color_argb,
        music_track_id,
        is_archived: true,
        is_viewed: false,
        is_expired: false,
        user_reaction: None,
        total_reactions: 0,
        created_at: now,
        expires_at,
    };

    let ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "CREATE_STORY",
        serde_json::json!({ "story_id": story_id, "visibility": visibility }),
        &ip,
    )
    .await;

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(story))))
}

/// API bảng tin Story công khai (`GET /api/v1/stories/feed`, `GET /api/v1/stories`, `GET /api/stories`):
/// Trả về toàn bộ Story công khai còn hiệu lực trong 24h (`expires_at > NOW()`) của cộng đồng Soul-Link,
/// hỗ trợ chế độ `mode=recommended|nearby&lat=...&lng=...`, luôn ghim Story của bản thân lên đầu tiên.
pub async fn list_stories_feed(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<StoriesFeedQuery>,
) -> AppResult<Json<ApiResponse<StoriesFeedWithLocationResponse>>> {
    let now = Utc::now();
    let is_nearby = query
        .mode
        .as_deref()
        .is_some_and(|m| m.trim().eq_ignore_ascii_case("nearby"));
    let normalized_mode = if is_nearby { "nearby" } else { "recommended" };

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

    let rows = sqlx::query(
        "SELECT s.id, s.author_id, s.media_type, s.media_url, s.thumbnail_url, \
                s.caption, s.caption_color_argb, s.music_track_id, s.is_archived, \
                s.expires_at, s.created_at, \
                u.username, u.display_name, u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user, \
                EXISTS ( \
                    SELECT 1 FROM story_views sv \
                    WHERE sv.story_id = s.id AND sv.viewer_id = $1 \
                ) AS is_viewed, \
                ( \
                    SELECT sr.reaction_type FROM story_reactions sr \
                    WHERE sr.story_id = s.id AND sr.user_id = $1 \
                    LIMIT 1 \
                ) AS user_reaction, \
                ( \
                    SELECT COUNT(*)::BIGINT FROM story_reactions sr \
                    WHERE sr.story_id = s.id \
                ) AS total_reactions, \
                COALESCE(NULLIF(TRIM(s.province), ''), CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN NULLIF(TRIM(ul.city_district), '') ELSE NULL END) AS eff_province, \
                CASE \
                    WHEN $2::DOUBLE PRECISION IS NOT NULL AND $3::DOUBLE PRECISION IS NOT NULL \
                     AND COALESCE(s.latitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.latitude ELSE NULL END) IS NOT NULL \
                     AND COALESCE(s.longitude, CASE WHEN COALESCE(ul.is_sharing_enabled, FALSE) THEN ul.longitude ELSE NULL END) IS NOT NULL THEN \
                        6371.0 * 2.0 * ASIN(SQRT(LEAST(1.0, GREATEST(0.0, \
                            POWER(SIN(RADIANS(COALESCE(s.latitude, ul.latitude) - $2) / 2.0), 2) + \
                            COS(RADIANS($2)) * COS(RADIANS(COALESCE(s.latitude, ul.latitude))) * \
                            POWER(SIN(RADIANS(COALESCE(s.longitude, ul.longitude) - $3) / 2.0), 2) \
                        )))) \
                    ELSE NULL \
                END AS distance_km \
         FROM stories s \
         INNER JOIN users u ON u.id = s.author_id \
         LEFT JOIN user_locations ul ON ul.user_id = s.author_id \
         WHERE s.expires_at > NOW() \
           AND ( \
               s.author_id = $1 \
               OR COALESCE(s.visibility, 'PUBLIC') = 'PUBLIC' \
               OR (s.visibility = 'FRIENDS' AND EXISTS ( \
                   SELECT 1 FROM friendships f \
                   WHERE f.status = 'accepted' \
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
         ORDER BY (s.author_id = $1) DESC, s.created_at DESC \
         LIMIT 200",
    )
    .bind(auth.user_id)
    .bind(ref_lat)
    .bind(ref_lng)
    .fetch_all(&state.db.pg_pool)
    .await?;

    struct BucketAccumulator {
        bucket: StoryAuthorBucketDto,
        province: Option<String>,
        min_distance_km: Option<f64>,
        same_province: bool,
    }

    let province_token_lower = ref_province_token.as_deref().map(str::to_lowercase);
    let mut buckets_by_author: HashMap<Uuid, BucketAccumulator> = HashMap::new();
    let mut bucket_order: Vec<Uuid> = Vec::new();

    for row in &rows {
        let dto = map_story_row(row, now, &*state.media_storage)?;
        let author_id = dto.author.id;
        let is_mine = author_id == auth.user_id;
        let is_unviewed = !dto.is_viewed;
        let row_province: Option<String> = row.try_get("eff_province").ok().flatten();
        let row_distance_km: Option<f64> = row.try_get("distance_km").ok().flatten();
        let row_same_province = match (&row_province, &province_token_lower) {
            (Some(p), Some(tok)) => p.to_lowercase().contains(tok),
            _ => false,
        };

        if let Some(acc) = buckets_by_author.get_mut(&author_id) {
            if is_unviewed {
                acc.bucket.has_unviewed = true;
            }
            if acc.province.is_none() {
                acc.province = row_province;
            }
            if let Some(d) = row_distance_km {
                acc.min_distance_km = Some(match acc.min_distance_km {
                    Some(prev) => prev.min(d),
                    None => d,
                });
            }
            if row_same_province {
                acc.same_province = true;
            }
            acc.bucket.stories.push(dto);
        } else {
            bucket_order.push(author_id);
            buckets_by_author.insert(
                author_id,
                BucketAccumulator {
                    bucket: StoryAuthorBucketDto {
                        author: dto.author.clone(),
                        is_mine,
                        has_unviewed: is_unviewed,
                        stories: vec![dto],
                    },
                    province: row_province,
                    min_distance_km: row_distance_km,
                    same_province: row_same_province,
                },
            );
        }
    }

    let mut accs: Vec<BucketAccumulator> = bucket_order
        .into_iter()
        .filter_map(|id| buckets_by_author.remove(&id))
        .collect();
    for acc in &mut accs {
        acc.bucket.stories.sort_by_key(|s| s.created_at);
    }

    // Story của bản thân luôn ghim đầu tiên; sau đó sắp xếp theo chế độ Đề xuất hoặc Khu vực
    accs.sort_by(|a, b| {
        let mine_cmp = b.bucket.is_mine.cmp(&a.bucket.is_mine);
        if mine_cmp != std::cmp::Ordering::Equal {
            return mine_cmp;
        }
        if is_nearby {
            let tier_a = if a.min_distance_km.is_some() {
                0
            } else if a.same_province {
                1
            } else {
                2
            };
            let tier_b = if b.min_distance_km.is_some() {
                0
            } else if b.same_province {
                1
            } else {
                2
            };
            let tier_cmp = tier_a.cmp(&tier_b);
            if tier_cmp != std::cmp::Ordering::Equal {
                return tier_cmp;
            }
            let dist_a = a.min_distance_km.unwrap_or(f64::MAX);
            let dist_b = b.min_distance_km.unwrap_or(f64::MAX);
            let dist_cmp = dist_a
                .partial_cmp(&dist_b)
                .unwrap_or(std::cmp::Ordering::Equal);
            if dist_cmp != std::cmp::Ordering::Equal {
                return dist_cmp;
            }
        }
        b.bucket
            .has_unviewed
            .cmp(&a.bucket.has_unviewed)
            .then_with(|| {
                b.bucket
                    .author
                    .is_verified_real_user
                    .cmp(&a.bucket.author.is_verified_real_user)
            })
            .then_with(|| {
                let a_latest = a.bucket.stories.last().map(|s| s.created_at);
                let b_latest = b.bucket.stories.last().map(|s| s.created_at);
                b_latest.cmp(&a_latest)
            })
    });

    let buckets = accs
        .into_iter()
        .map(|acc| {
            let distance_label = crate::handlers::location::format_distance_label(acc.min_distance_km);
            StoryAuthorBucketWithLocationDto {
                bucket: acc.bucket,
                province: acc.province.clone(),
                region_name: acc.province,
                distance_km: acc.min_distance_km,
                distance_label,
            }
        })
        .collect();

    Ok(Json(ApiResponse::ok(StoriesFeedWithLocationResponse {
        buckets,
        mode: normalized_mode.to_string(),
    })))
}

pub async fn list_active_stories(
    state: State<AppState>,
    auth: Extension<AuthenticatedUser>,
    query: Query<StoriesFeedQuery>,
) -> AppResult<Json<ApiResponse<StoriesFeedWithLocationResponse>>> {
    list_stories_feed(state, auth, query).await
}

/// API Kho lưu trữ Story (`GET /api/stories/archive` và `GET /api/v1/stories/archive`):
/// Yêu cầu JWT hợp lệ, trả về toàn bộ Story từng đăng của chính người dùng đó
/// (bao gồm cả Story đang hiển thị trong 24h lẫn Story đã hết hạn), sắp xếp mới nhất -> cũ nhất.
pub async fn list_archived_stories(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<Json<ApiResponse<StoryArchiveResponse>>> {
    let now = Utc::now();
    let rows = sqlx::query(
        "SELECT s.id, s.author_id, s.media_type, s.media_url, s.thumbnail_url, \
                s.caption, s.caption_color_argb, s.music_track_id, s.is_archived, \
                s.expires_at, s.created_at, \
                u.username, u.display_name, u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user, \
                TRUE AS is_viewed, \
                ( \
                    SELECT sr.reaction_type FROM story_reactions sr \
                    WHERE sr.story_id = s.id AND sr.user_id = $1 \
                    LIMIT 1 \
                ) AS user_reaction, \
                ( \
                    SELECT COUNT(*)::BIGINT FROM story_reactions sr \
                    WHERE sr.story_id = s.id \
                ) AS total_reactions \
         FROM stories s \
         INNER JOIN users u ON u.id = s.author_id \
         WHERE s.author_id = $1 AND s.is_archived = TRUE \
         ORDER BY s.created_at DESC",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut stories = Vec::with_capacity(rows.len());
    for row in &rows {
        stories.push(map_story_row(row, now, &*state.media_storage)?);
    }
    let total_count = stories.len() as i64;

    Ok(Json(ApiResponse::ok(StoryArchiveResponse {
        stories,
        total_count,
    })))
}

#[derive(Debug, serde::Serialize)]
pub struct StoryViewerDto {
    pub user_id: Uuid,
    pub display_name: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub is_verified: bool,
    pub viewed_at: DateTime<Utc>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reaction_type: Option<String>,
}

#[derive(Debug, serde::Serialize)]
pub struct StoryViewersResponse {
    pub story_id: Uuid,
    pub total_views: i64,
    pub viewers: Vec<StoryViewerDto>,
    #[serde(default)]
    pub total_reactions: i64,
    #[serde(default)]
    pub reactions_count: HashMap<String, i64>,
}

#[derive(Debug, Deserialize, Default)]
pub struct ReactStoryRequest {
    #[serde(default)]
    pub reaction_type: Option<String>,
    #[serde(default)]
    pub reaction: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct ReactStoryResponse {
    pub story_id: Uuid,
    pub user_reaction: String,
    pub total_reactions: i64,
    pub reactions_count: HashMap<String, i64>,
}

#[derive(Debug, Serialize)]
pub struct StoryReactionItemDto {
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub is_verified: bool,
    pub reaction_type: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Serialize)]
pub struct StoryReactionsListResponse {
    pub story_id: Uuid,
    pub total_reactions: i64,
    pub reactions_count: HashMap<String, i64>,
    pub reactions: Vec<StoryReactionItemDto>,
}

fn normalize_story_reaction_type(
    reaction_type: Option<&str>,
    reaction: Option<&str>,
) -> AppResult<&'static str> {
    let raw = reaction_type
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .or_else(|| reaction.map(str::trim).filter(|s| !s.is_empty()))
        .unwrap_or("heart");

    match raw.to_ascii_lowercase().as_str() {
        "heart" => Ok("heart"),
        "like" => Ok("like"),
        "haha" => Ok("haha"),
        "love" | "care" => Ok("love"),
        "angry" => Ok("angry"),
        "rage" => Ok("rage"),
        _ => Err(AppError::BadRequest(
            "Invalid reaction_type. Supported: heart, like, haha, love, angry, rage".to_string(),
        )),
    }
}

fn story_reaction_notification_text(reaction_type: &str) -> &'static str {
    match reaction_type {
        "like" => "đã thả 👍 Thích vào Story của bạn",
        "haha" => "đã thả 😆 Haha vào Story của bạn",
        "love" => "đã thả 🥰 Thương thương vào Story của bạn",
        "angry" => "đã thả 😠 Phẫn nộ vào Story của bạn",
        "rage" => "đã thả 🤬 Cực kỳ phẫn nộ vào Story của bạn",
        _ => "đã thả ❤️ Yêu thích vào Story của bạn",
    }
}

async fn fetch_story_reaction_summary(
    state: &AppState,
    story_id: Uuid,
) -> AppResult<(i64, HashMap<String, i64>)> {
    let rows = sqlx::query(
        "SELECT reaction_type, COUNT(*)::BIGINT AS cnt \
         FROM story_reactions \
         WHERE story_id = $1 \
         GROUP BY reaction_type",
    )
    .bind(story_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut total: i64 = 0;
    let mut counts: HashMap<String, i64> = HashMap::new();
    for row in rows {
        let rt: String = row.try_get("reaction_type")?;
        let cnt: i64 = row.try_get("cnt")?;
        let norm = rt.trim().to_ascii_lowercase();
        *counts.entry(norm).or_insert(0) += cnt;
        total += cnt;
    }
    Ok((total, counts))
}

async fn ensure_story_accessible(
    state: &AppState,
    story_id: Uuid,
    viewer_id: Uuid,
) -> AppResult<Uuid> {
    let story_row = sqlx::query(
        "SELECT author_id, COALESCE(visibility, 'PUBLIC') AS visibility FROM stories WHERE id = $1",
    )
    .bind(story_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy Story".to_string()))?;

    let author_id: Uuid = story_row.try_get("author_id")?;
    if author_id == viewer_id {
        return Ok(author_id);
    }

    let visibility: String = story_row.try_get("visibility")?;

    let blocked: bool = sqlx::query_scalar(
        "SELECT EXISTS ( \
            SELECT 1 FROM user_blocks b \
            WHERE (b.blocker_id = $1 AND b.blocked_id = $2) \
               OR (b.blocked_id = $1 AND b.blocker_id = $2) \
        )",
    )
    .bind(viewer_id)
    .bind(author_id)
    .fetch_one(&state.db.pg_pool)
    .await?;
    if blocked {
        return Err(AppError::Forbidden(
            "Không thể tương tác với Story này".to_string(),
        ));
    }

    match visibility.trim().to_ascii_uppercase().as_str() {
        "COUPLE" => {
            let is_partner: bool = sqlx::query_scalar(
                "SELECT EXISTS ( \
                     SELECT 1 FROM couples c \
                     WHERE c.status IN ('ACTIVE', 'MARRIED') \
                       AND ((c.user_1_id = $1 AND c.user_2_id = $2) \
                         OR (c.user_2_id = $1 AND c.user_1_id = $2)) \
                 )",
            )
            .bind(viewer_id)
            .bind(author_id)
            .fetch_one(&state.db.pg_pool)
            .await?;
            if !is_partner {
                return Err(AppError::Forbidden(
                    "Bạn không có quyền truy cập Story cặp đôi này".to_string(),
                ));
            }
        }
        "FRIENDS" => {
            let is_friend: bool = sqlx::query_scalar(
                "SELECT EXISTS ( \
                     SELECT 1 FROM friendships f \
                     WHERE LOWER(f.status) = 'accepted' \
                       AND ((f.requester_id = $1 AND f.addressee_id = $2) \
                         OR (f.addressee_id = $1 AND f.requester_id = $2)) \
                 )",
            )
            .bind(viewer_id)
            .bind(author_id)
            .fetch_one(&state.db.pg_pool)
            .await?;
            if !is_friend {
                return Err(AppError::Forbidden(
                    "Bạn không có quyền truy cập Story bạn bè này".to_string(),
                ));
            }
        }
        _ => {}
    }

    Ok(author_id)
}

/// Thả cảm xúc vào Story (`POST /api/v1/stories/{story_id}/react`).
/// Hỗ trợ 6 loại: `heart`, `like`, `haha`, `love`, `angry`, `rage` (mặc định `"heart"`).
pub async fn react_story(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
    payload: Option<Json<ReactStoryRequest>>,
) -> AppResult<Json<ApiResponse<ReactStoryResponse>>> {
    let author_id = ensure_story_accessible(&state, story_id, auth.user_id).await?;

    let (rt_opt, r_opt) = match payload {
        Some(Json(p)) => (p.reaction_type, p.reaction),
        None => (None, None),
    };
    let reaction_type = normalize_story_reaction_type(rt_opt.as_deref(), r_opt.as_deref())?;

    sqlx::query(
        "INSERT INTO story_reactions (story_id, user_id, reaction_type, created_at, updated_at) \
         VALUES ($1, $2, $3, NOW(), NOW()) \
         ON CONFLICT (story_id, user_id) \
         DO UPDATE SET reaction_type = EXCLUDED.reaction_type, updated_at = NOW()",
    )
    .bind(story_id)
    .bind(auth.user_id)
    .bind(reaction_type)
    .execute(&state.db.pg_pool)
    .await?;

    let (total_reactions, reactions_count) =
        fetch_story_reaction_summary(&state, story_id).await?;

    if author_id != auth.user_id {
        create_and_push_notification(
            &state,
            author_id,
            auth.user_id,
            NotificationKind::PostLike,
            None,
            None,
            Some(story_id),
            story_reaction_notification_text(reaction_type),
        )
        .await;
    }

    Ok(Json(ApiResponse::ok(ReactStoryResponse {
        story_id,
        user_reaction: reaction_type.to_string(),
        total_reactions,
        reactions_count,
    })))
}

/// Lấy danh sách bạn bè đã thả cảm xúc vào Story (`GET /api/v1/stories/{story_id}/reactions`).
/// Chỉ chủ nhân Story (`author_id == current_user_id`) mới có quyền xem.
pub async fn list_story_reactions(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
) -> AppResult<Json<ApiResponse<StoryReactionsListResponse>>> {
    let author_id: Option<Uuid> = sqlx::query_scalar("SELECT author_id FROM stories WHERE id = $1")
        .bind(story_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(author_id) = author_id else {
        return Err(AppError::NotFound("Không tìm thấy Story".to_string()));
    };

    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ tác giả mới có quyền xem danh sách cảm xúc Story".to_string(),
        ));
    }

    let rows = sqlx::query(
        "SELECT sr.user_id, \
                u.username, \
                u.display_name, \
                u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified, \
                sr.reaction_type, \
                sr.updated_at AS created_at \
         FROM story_reactions sr \
         INNER JOIN users u ON u.id = sr.user_id \
         WHERE sr.story_id = $1 \
         ORDER BY sr.updated_at DESC",
    )
    .bind(story_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut reactions = Vec::with_capacity(rows.len());
    let mut reactions_count: HashMap<String, i64> = HashMap::new();
    for row in &rows {
        let rt: String = row.try_get("reaction_type")?;
        let norm_rt = rt.trim().to_ascii_lowercase();
        *reactions_count.entry(norm_rt.clone()).or_insert(0) += 1;
        reactions.push(StoryReactionItemDto {
            user_id: row.try_get("user_id")?,
            username: row.try_get("username")?,
            display_name: row.try_get("display_name")?,
            avatar_url: row.try_get("avatar_url")?,
            is_verified: row.try_get("is_verified")?,
            reaction_type: norm_rt,
            created_at: row.try_get("created_at")?,
        });
    }
    let total_reactions = reactions.len() as i64;

    Ok(Json(ApiResponse::ok(StoryReactionsListResponse {
        story_id,
        total_reactions,
        reactions_count,
        reactions,
    })))
}

/// Đánh dấu người dùng hiện tại đã xem một Story đang hiển thị.
/// Bỏ qua nếu chính tác giả đang xem Story của mình (`viewer_id == author_id`).
pub async fn mark_story_viewed(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
) -> AppResult<Json<ApiResponse<serde_json::Value>>> {
    let author_id = ensure_story_accessible(&state, story_id, auth.user_id).await?;

    if author_id == auth.user_id {
        return Ok(Json(ApiResponse::ok(serde_json::json!({
            "viewed": true,
            "ignored_self": true
        }))));
    }

    sqlx::query(
        "INSERT INTO story_views (story_id, viewer_id, viewed_at) \
         VALUES ($1, $2, NOW()) \
         ON CONFLICT (story_id, viewer_id) DO NOTHING",
    )
    .bind(story_id)
    .bind(auth.user_id)
    .execute(&state.db.pg_pool)
    .await?;

    Ok(Json(ApiResponse::ok(serde_json::json!({ "viewed": true }))))
}

/// Lấy tổng số lượt xem và danh sách người đã xem Story (`GET /api/v1/stories/{id}/viewers`).
/// Chỉ cho phép chính tác giả của Story (`author_id == current_user_id`) truy cập.
pub async fn list_story_viewers(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
) -> AppResult<Json<ApiResponse<StoryViewersResponse>>> {
    let author_id: Option<Uuid> = sqlx::query_scalar("SELECT author_id FROM stories WHERE id = $1")
        .bind(story_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    let Some(author_id) = author_id else {
        return Err(AppError::NotFound("Không tìm thấy Story".to_string()));
    };

    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ tác giả mới có quyền xem danh sách người đã xem Story".to_string(),
        ));
    }

    let rows = sqlx::query(
        "SELECT sv.viewer_id AS user_id, \
                u.display_name, \
                u.username, \
                u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified, \
                sv.viewed_at, \
                sr.reaction_type \
         FROM story_views sv \
         INNER JOIN users u ON u.id = sv.viewer_id \
         LEFT JOIN story_reactions sr ON sr.story_id = sv.story_id AND sr.user_id = sv.viewer_id \
         WHERE sv.story_id = $1 \
           AND sv.viewer_id <> $2 \
         ORDER BY sv.viewed_at DESC",
    )
    .bind(story_id)
    .bind(author_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut viewers = Vec::with_capacity(rows.len());
    for row in &rows {
        viewers.push(StoryViewerDto {
            user_id: row.try_get("user_id")?,
            display_name: row.try_get("display_name")?,
            username: row.try_get("username")?,
            avatar_url: row.try_get("avatar_url")?,
            is_verified: row.try_get("is_verified")?,
            viewed_at: row.try_get("viewed_at")?,
            reaction_type: row.try_get::<Option<String>, _>("reaction_type").ok().flatten(),
        });
    }
    let total_views = viewers.len() as i64;
    let (total_reactions, reactions_count) =
        fetch_story_reaction_summary(&state, story_id).await?;

    Ok(Json(ApiResponse::ok(StoryViewersResponse {
        story_id,
        total_views,
        viewers,
        total_reactions,
        reactions_count,
    })))
}

/// Đăng lại một Story từ Kho lưu trữ lên bảng tin 24h mới mà vẫn giữ nguyên bản gốc trong kho.
pub async fn repost_story(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<StoryDto>>)> {
    let existing = sqlx::query(
        "SELECT s.author_id, s.media_type, s.media_url, s.thumbnail_url, \
                s.caption, s.caption_color_argb, s.music_track_id, \
                COALESCE(s.visibility, 'PUBLIC') AS visibility, \
                u.username, u.display_name, u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user \
         FROM stories s \
         INNER JOIN users u ON u.id = s.author_id \
         WHERE s.id = $1",
    )
    .bind(story_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy Story để đăng lại".to_string()))?;

    let author_id: Uuid = existing.try_get("author_id")?;
    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ chủ sở hữu mới có quyền đăng lại Story này".to_string(),
        ));
    }

    let media_type_raw: String = existing.try_get("media_type")?;
    let media_type = StoryMediaType::from_db_str(&media_type_raw);
    let media_url: String = existing.try_get("media_url")?;
    let thumbnail_url: Option<String> = existing.try_get("thumbnail_url")?;
    let caption: String = existing.try_get("caption")?;
    let caption_color_argb: i64 = existing.try_get("caption_color_argb")?;
    let music_track_id: Option<String> = existing.try_get("music_track_id")?;
    let visibility_raw: String = existing.try_get("visibility")?;
    let visibility = normalize_story_visibility(Some(visibility_raw.as_str()));

    let new_story_id = Uuid::now_v7();
    let now = Utc::now();
    let expires_at = now + Duration::hours(24);

    sqlx::query(
        "INSERT INTO stories \
         (id, author_id, media_type, media_url, thumbnail_url, caption, caption_color_argb, music_track_id, visibility, is_archived, expires_at, created_at) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, TRUE, $10, $11)",
    )
    .bind(new_story_id)
    .bind(auth.user_id)
    .bind(media_type.as_db_str())
    .bind(&media_url)
    .bind(&thumbnail_url)
    .bind(&caption)
    .bind(caption_color_argb)
    .bind(&music_track_id)
    .bind(visibility)
    .bind(expires_at)
    .bind(now)
    .execute(&state.db.pg_pool)
    .await?;

    let story = StoryDto {
        id: new_story_id,
        author: PostAuthorDto {
            id: auth.user_id,
            username: existing.try_get("username")?,
            display_name: existing.try_get("display_name")?,
            avatar_url: existing.try_get("avatar_url")?,
            is_verified_real_user: existing.try_get("is_verified_real_user")?,
            is_live: false,
            active_live_room_id: None,
        },
        media_type,
        media_url: sign_media_url_or_passthrough(&*state.media_storage, &media_url),
        thumbnail_url: thumbnail_url
            .map(|u| sign_media_url_or_passthrough(&*state.media_storage, &u)),
        caption,
        caption_color_argb,
        music_track_id,
        is_archived: true,
        is_viewed: false,
        is_expired: false,
        user_reaction: None,
        total_reactions: 0,
        created_at: now,
        expires_at,
    };

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(story))))
}

/// Xóa vĩnh viễn một Story khỏi DB (chỉ chủ sở hữu mới có quyền),
/// đồng thời dọn tệp media trên đĩa nếu không còn Story/Post nào khác tham chiếu tới tệp đó.
pub async fn delete_story(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Path(story_id): Path<Uuid>,
) -> AppResult<Json<ApiResponse<serde_json::Value>>> {
    let row = sqlx::query(
        "SELECT author_id, media_url, thumbnail_url FROM stories WHERE id = $1",
    )
    .bind(story_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy Story cần xóa".to_string()))?;

    let author_id: Uuid = row.try_get("author_id")?;
    if author_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Chỉ chủ sở hữu mới có quyền xóa vĩnh viễn Story này".to_string(),
        ));
    }

    let media_url: String = row.try_get("media_url")?;
    let thumbnail_url: Option<String> = row.try_get("thumbnail_url")?;

    sqlx::query("DELETE FROM stories WHERE id = $1 AND author_id = $2")
        .bind(story_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    cleanup_unreferenced_story_media(&state, &media_url).await;
    if let Some(ref thumb) = thumbnail_url {
        cleanup_unreferenced_story_media(&state, thumb).await;
    }

    let ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "DELETE_STORY",
        serde_json::json!({ "story_id": story_id }),
        &ip,
    )
    .await;

    Ok(Json(ApiResponse::ok(serde_json::json!({
        "deleted": true,
        "story_id": story_id
    }))))
}

/// Lấy chi tiết một Story theo ID (`GET /api/v1/stories/{id}`).
/// Trả về 404 nếu Story không tồn tại / đã bị xóa / bị chặn; nếu đã quá hạn 24h vẫn trả về `StoryDto` với `is_expired = true`.
pub async fn get_story_by_id(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(story_id): Path<Uuid>,
) -> AppResult<Json<ApiResponse<StoryDto>>> {
    let now = Utc::now();
    let row = sqlx::query(
        "SELECT s.id, s.author_id, s.media_type, s.media_url, s.thumbnail_url, \
                s.caption, s.caption_color_argb, s.music_track_id, s.is_archived, \
                s.expires_at, s.created_at, \
                u.username, u.display_name, u.avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS is_verified_real_user, \
                EXISTS ( \
                    SELECT 1 FROM story_views sv \
                    WHERE sv.story_id = s.id AND sv.viewer_id = $1 \
                ) AS is_viewed, \
                ( \
                    SELECT sr.reaction_type FROM story_reactions sr \
                    WHERE sr.story_id = s.id AND sr.user_id = $1 \
                    LIMIT 1 \
                ) AS user_reaction, \
                ( \
                    SELECT COUNT(*)::BIGINT FROM story_reactions sr \
                    WHERE sr.story_id = s.id \
                ) AS total_reactions \
         FROM stories s \
         INNER JOIN users u ON u.id = s.author_id \
         WHERE s.id = $2 \
           AND ( \
               s.author_id = $1 \
               OR COALESCE(s.visibility, 'PUBLIC') = 'PUBLIC' \
               OR (s.visibility = 'FRIENDS' AND EXISTS ( \
                   SELECT 1 FROM friendships f \
                   WHERE f.status = 'accepted' \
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
           )",
    )
    .bind(auth.user_id)
    .bind(story_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Tin (Story) này không còn khả dụng".to_string()))?;

    let story = map_story_row(&row, now, &*state.media_storage)?;
    Ok(Json(ApiResponse::ok(story)))
}
