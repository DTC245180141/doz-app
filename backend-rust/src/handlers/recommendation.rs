use axum::{
    extract::{Extension, Query, State},
    http::StatusCode,
    Json,
};
use serde::{Deserialize, Serialize};
use shared_types::ApiResponse;
use sqlx::{postgres::PgRow, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::feed::{
        hydrate_feed_posts_from_rows, FeedPageWithLocationResponse, FeedPostWithLocationDto,
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const DEFAULT_RECOMMENDED_LIMIT: i64 = 20;
const MAX_RECOMMENDED_LIMIT: i64 = 50;
const MAX_EVENT_BATCH_SIZE: usize = 200;
const USER_INTEREST_TTL_SECS: i64 = 2_592_000; // 30 days
const USER_INTEREST_MAX_TAGS: isize = 200;

#[derive(Debug, Deserialize)]
pub struct FeedEventItem {
    pub post_id: Uuid,
    #[serde(default)]
    pub tags: Vec<String>,
    pub action: String,
    #[serde(default)]
    pub watch_duration_ms: u64,
}

#[derive(Debug, Deserialize)]
pub struct TrackFeedEventsRequest {
    #[serde(default)]
    pub events: Vec<FeedEventItem>,
}

#[derive(Debug, Serialize)]
pub struct TrackFeedEventsResponse {
    pub processed: usize,
}

#[derive(Debug, Deserialize)]
pub struct RecommendedFeedQuery {
    #[serde(default)]
    pub limit: Option<i64>,
    #[serde(default)]
    pub before_ts: Option<chrono::DateTime<chrono::Utc>>,
    #[serde(default)]
    pub before_id: Option<Uuid>,
    /// Legacy parameter kept for backward compatibility; cursor (`before_ts`/`before_id`) is preferred.
    #[serde(default)]
    pub offset: Option<i64>,
}

fn compute_event_delta(action: &str, watch_duration_ms: u64) -> f64 {
    match action.trim().to_ascii_lowercase().as_str() {
        "comment" | "share" => 8.0,
        "like" => 5.0,
        "loop" => 4.0,
        "skip" => -1.0,
        "view" => {
            if watch_duration_ms < 1500 {
                -1.0
            } else if watch_duration_ms >= 5000 {
                2.0
            } else {
                0.0
            }
        }
        _ => {
            if watch_duration_ms < 1500 {
                -1.0
            } else {
                0.0
            }
        }
    }
}

pub(crate) fn space_rows_by_author(rows: Vec<PgRow>) -> Vec<PgRow> {
    if rows.len() <= 2 {
        return rows;
    }

    let mut remaining: std::collections::VecDeque<PgRow> = rows.into_iter().collect();
    let mut result: Vec<PgRow> = Vec::with_capacity(remaining.len());
    let mut last_author: Option<Uuid> = None;

    while !remaining.is_empty() {
        // Prefer the earliest remaining post (already ordered unseen-first, then score/recency)
        // whose author differs from the previous post's author.
        let pick_idx = if let Some(prev_author) = last_author {
            remaining
                .iter()
                .position(|r| r.try_get::<Uuid, _>("author_id").ok() != Some(prev_author))
                .unwrap_or(0)
        } else {
            0
        };

        if let Some(picked) = remaining.remove(pick_idx) {
            last_author = picked.try_get::<Uuid, _>("author_id").ok();
            result.push(picked);
        }
    }

    result
}

/// `POST /api/feed/events`
/// Receives batched user interaction events, updates Redis user interest ZSET,
/// increments `posts.engagement_score` when `delta > 0`, and records `user_seen_posts`.
pub async fn track_feed_events(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<TrackFeedEventsRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<TrackFeedEventsResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:feed_events:user:{}", auth.user_id),
        60,
        60,
        "Bạn gửi quá nhiều sự kiện tương tác trong thời gian ngắn. Vui lòng thử lại sau.",
    )
    .await?;

    if payload.events.len() > MAX_EVENT_BATCH_SIZE {
        return Err(AppError::BadRequest(format!(
            "Tối đa {MAX_EVENT_BATCH_SIZE} sự kiện mỗi batch"
        )));
    }

    if payload.events.is_empty() {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(TrackFeedEventsResponse { processed: 0 })),
        ));
    }

    let processed = payload.events.len();
    let mut tag_deltas: std::collections::HashMap<String, f64> = std::collections::HashMap::new();
    let mut post_deltas: std::collections::HashMap<Uuid, f64> = std::collections::HashMap::new();
    let mut seen_post_ids_set: std::collections::HashSet<Uuid> =
        std::collections::HashSet::with_capacity(processed);

    for event in &payload.events {
        let delta = compute_event_delta(&event.action, event.watch_duration_ms);
        if delta != 0.0 {
            for raw_tag in &event.tags {
                let tag = raw_tag.trim().to_ascii_lowercase();
                if !tag.is_empty() {
                    *tag_deltas.entry(tag).or_insert(0.0) += delta;
                }
            }
        }
        if delta > 0.0 {
            *post_deltas.entry(event.post_id).or_insert(0.0) += delta;
        }
        seen_post_ids_set.insert(event.post_id);
    }

    // 1. Pipeline Redis ZINCRBY + trim top 200 tags + 30-day EXPIRE
    if !tag_deltas.is_empty() {
        let redis_key = format!("user:interest:{}", auth.user_id);
        let mut conn = state.db.redis_conn.clone();
        let mut pipe = redis::pipe();
        for (tag, delta) in &tag_deltas {
            if *delta != 0.0 {
                pipe.cmd("ZINCRBY")
                    .arg(&redis_key)
                    .arg(*delta)
                    .arg(tag)
                    .ignore();
            }
        }
        pipe.cmd("ZREMRANGEBYRANK")
            .arg(&redis_key)
            .arg(0)
            .arg(-(USER_INTEREST_MAX_TAGS + 1))
            .ignore();
        pipe.cmd("EXPIRE")
            .arg(&redis_key)
            .arg(USER_INTEREST_TTL_SECS)
            .ignore();
        if let Err(err) = pipe.query_async::<()>(&mut conn).await {
            tracing::warn!(error = %err, user_id = %auth.user_id, "Failed to pipeline user interest update");
        }
    }

    // 2. Bulk-update post engagement_score in PostgreSQL via UNNEST
    if !post_deltas.is_empty() {
        let mut ids = Vec::with_capacity(post_deltas.len());
        let mut deltas = Vec::with_capacity(post_deltas.len());
        for (pid, d) in post_deltas {
            ids.push(pid);
            deltas.push(d);
        }
        sqlx::query(
            "UPDATE posts AS p \
             SET engagement_score = p.engagement_score + v.delta \
             FROM UNNEST($1::uuid[], $2::double precision[]) AS v(id, delta) \
             WHERE p.id = v.id",
        )
        .bind(&ids)
        .bind(&deltas)
        .execute(&state.db.pg_pool)
        .await?;
    }

    // 3. Bulk-insert user_seen_posts via UNNEST
    let seen_post_ids: Vec<Uuid> = seen_post_ids_set.into_iter().collect();
    if !seen_post_ids.is_empty() {
        sqlx::query(
            "INSERT INTO user_seen_posts (user_id, post_id) \
             SELECT $1, p.id \
             FROM UNNEST($2::uuid[]) AS v(post_id) \
             INNER JOIN posts p ON p.id = v.post_id \
             ON CONFLICT (user_id, post_id) DO NOTHING",
        )
        .bind(auth.user_id)
        .bind(&seen_post_ids)
        .execute(&state.db.pg_pool)
        .await?;
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(TrackFeedEventsResponse { processed })),
    ))
}

const RECOMMENDED_POST_SELECT: &str = "\
    SELECT p.id, p.author_id, p.content, p.image_urls, p.video_url, p.video_thumbnail_url, \
           p.attached_product_id, COALESCE(p.media_type, 'text') AS media_type, \
           COALESCE(p.post_kind, 'post') AS post_kind, p.visibility, \
           COALESCE(p.allow_download, TRUE) AS allow_download, p.music_id, \
           COALESCE(p.has_music, FALSE) AS has_music, p.created_at, \
           u.username, u.display_name, u.avatar_url, u.is_verified_real_user, \
           COALESCE(NULLIF(TRIM(p.province), ''), NULLIF(TRIM(p.region_name), '')) AS eff_province, \
           NULL::DOUBLE PRECISION AS distance_km, \
           EXISTS ( \
               SELECT 1 FROM user_seen_posts usp \
               WHERE usp.user_id = $1 AND usp.post_id = p.id \
           ) AS is_seen, \
           (p.engagement_score / POWER(GREATEST(0.0, EXTRACT(EPOCH FROM (NOW() - p.created_at)) / 3600.0) + 2.0, 1.5)) AS rank_score \
    FROM posts p \
    INNER JOIN users u ON u.id = p.author_id \
    WHERE (
          p.visibility = 'PUBLIC'
          OR p.author_id = $1
          OR (p.visibility = 'FRIENDS' AND EXISTS (
              SELECT 1 FROM friendships f
              WHERE LOWER(f.status) = 'accepted'
                AND ((f.requester_id = $1 AND f.addressee_id = p.author_id)
                  OR (f.requester_id = p.author_id AND f.addressee_id = $1))
          ))
      )
      AND COALESCE(p.is_hidden, FALSE) = FALSE
      AND NOT EXISTS (
          SELECT 1 FROM user_blocks b
          WHERE (b.blocker_id = $1 AND b.blocked_id = p.author_id)
             OR (b.blocked_id = $1 AND b.blocker_id = p.author_id)
      )";

/// `GET /api/feed/recommended?limit=20`
/// Returns a mix of 70% tag-matched posts, 20% top-ranked global posts,
/// and 10% newest posts, prioritizing unseen posts and spacing consecutive authors
/// without ever hiding or dropping seen posts.
pub async fn get_recommended_feed(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<RecommendedFeedQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<FeedPageWithLocationResponse>>)> {
    let limit = query
        .limit
        .unwrap_or(DEFAULT_RECOMMENDED_LIMIT)
        .clamp(1, MAX_RECOMMENDED_LIMIT);
    let _legacy_offset = query.offset;

    // 1. Fetch top 5 user interest tags from Redis
    let redis_key = format!("user:interest:{}", auth.user_id);
    let mut conn = state.db.redis_conn.clone();
    let top_tags: Vec<String> = match redis::cmd("ZREVRANGE")
        .arg(&redis_key)
        .arg(0)
        .arg(4)
        .query_async::<Vec<String>>(&mut conn)
        .await
    {
        Ok(tags) => tags,
        Err(err) => {
            tracing::warn!(error = %err, user_id = %auth.user_id, "Redis unavailable when fetching user interest tags");
            Vec::new()
        }
    };

    let mut combined_rows = if let Some(before_ts) = query.before_ts {
        let sql = format!(
            "{RECOMMENDED_POST_SELECT} \
               AND ( \
                   p.created_at < $2 \
                   OR (p.created_at = $2 AND ($3::uuid IS NULL OR p.id < $3)) \
               ) \
             ORDER BY is_seen ASC, rank_score DESC, p.created_at DESC, p.id DESC \
             LIMIT $4"
        );
        sqlx::query(&sql)
            .bind(auth.user_id)
            .bind(before_ts)
            .bind(query.before_id)
            .bind(limit)
            .fetch_all(&state.db.pg_pool)
            .await?
    } else {
        // 2. Compute 70% / 20% / 10% quotas (for limit=20 -> 14 / 4 / 2)
        let group1_quota = ((limit as f64) * 0.70).round() as i64;
        let group2_quota = ((limit as f64) * 0.20).round() as i64;

        // Group 1 (70%): tag-matched (or top rank_score if user has no tags yet), unseen first
        let group1_rows: Vec<PgRow> = if top_tags.is_empty() {
            let sql = format!(
                "{RECOMMENDED_POST_SELECT} \
                 ORDER BY is_seen ASC, rank_score DESC, p.created_at DESC, p.id DESC \
                 LIMIT $2"
            );
            sqlx::query(&sql)
                .bind(auth.user_id)
                .bind(group1_quota)
                .fetch_all(&state.db.pg_pool)
                .await?
        } else {
            let sql = format!(
                "{RECOMMENDED_POST_SELECT} \
                   AND p.tags && $2 \
                 ORDER BY is_seen ASC, rank_score DESC, p.created_at DESC, p.id DESC \
                 LIMIT $3"
            );
            sqlx::query(&sql)
                .bind(auth.user_id)
                .bind(&top_tags)
                .bind(group1_quota)
                .fetch_all(&state.db.pg_pool)
                .await?
        };

        let mut excluded_ids: Vec<Uuid> = group1_rows
            .iter()
            .filter_map(|r| r.try_get::<Uuid, _>("id").ok())
            .collect();

        // Group 2 (20% + any shortfall from Group 1): highest rank_score system-wide, unseen first
        let group2_limit = group2_quota + (group1_quota - group1_rows.len() as i64).max(0);
        let group2_rows: Vec<PgRow> = if group2_limit > 0 {
            let sql = format!(
                "{RECOMMENDED_POST_SELECT} \
                   AND NOT (p.id = ANY($2)) \
                 ORDER BY is_seen ASC, rank_score DESC, p.created_at DESC, p.id DESC \
                 LIMIT $3"
            );
            sqlx::query(&sql)
                .bind(auth.user_id)
                .bind(&excluded_ids)
                .bind(group2_limit)
                .fetch_all(&state.db.pg_pool)
                .await?
        } else {
            Vec::new()
        };

        excluded_ids.extend(
            group2_rows
                .iter()
                .filter_map(|r| r.try_get::<Uuid, _>("id").ok()),
        );

        // Group 3 (remaining 10% + any shortfall): newest posts, unseen first
        let group3_limit = (limit - group1_rows.len() as i64 - group2_rows.len() as i64).max(0);
        let group3_rows: Vec<PgRow> = if group3_limit > 0 {
            let sql = format!(
                "{RECOMMENDED_POST_SELECT} \
                   AND NOT (p.id = ANY($2)) \
                 ORDER BY is_seen ASC, p.created_at DESC, p.id DESC \
                 LIMIT $3"
            );
            sqlx::query(&sql)
                .bind(auth.user_id)
                .bind(&excluded_ids)
                .bind(group3_limit)
                .fetch_all(&state.db.pg_pool)
                .await?
        } else {
            Vec::new()
        };

        let mut combined =
            Vec::with_capacity(group1_rows.len() + group2_rows.len() + group3_rows.len());
        combined.extend(group1_rows);
        combined.extend(group2_rows);
        combined.extend(group3_rows);
        combined
    };

    // Keep unseen posts prioritized first, then space authors so consecutive same-author posts are minimized
    combined_rows.sort_by_key(|r| r.try_get::<bool, _>("is_seen").unwrap_or(false));
    let combined_rows = space_rows_by_author(combined_rows);

    let has_more = (combined_rows.len() as i64) >= limit;
    let base_posts = hydrate_feed_posts_from_rows(&state, auth.user_id, &combined_rows).await?;
    let mut posts_with_location = Vec::with_capacity(base_posts.len());
    for (row, post) in combined_rows.iter().zip(base_posts) {
        let province: Option<String> = row.try_get("eff_province").ok().flatten();
        posts_with_location.push(FeedPostWithLocationDto {
            post,
            province: province.clone(),
            region_name: province,
            distance_km: None,
            distance_label: None,
        });
    }

    let next_before_ts = combined_rows
        .iter()
        .filter_map(|r| r.try_get::<chrono::DateTime<chrono::Utc>, _>("created_at").ok())
        .min();
    let next_before_id = combined_rows
        .last()
        .and_then(|r| r.try_get::<Uuid, _>("id").ok());

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(FeedPageWithLocationResponse {
            posts: posts_with_location,
            next_before_ts,
            next_before_id,
            has_more,
            mode: "recommended".to_string(),
        })),
    ))
}

#[cfg(test)]
mod tests {
    use super::compute_event_delta;

    #[test]
    fn compute_event_delta_scores_actions_consistently() {
        assert_eq!(compute_event_delta("comment", 0), 8.0);
        assert_eq!(compute_event_delta("share", 0), 8.0);
        assert_eq!(compute_event_delta("like", 0), 5.0);
        assert_eq!(compute_event_delta("loop", 0), 4.0);
        assert_eq!(compute_event_delta("skip", 0), -1.0);
        assert_eq!(compute_event_delta("view", 500), -1.0);
        assert_eq!(compute_event_delta("view", 3000), 0.0);
        assert_eq!(compute_event_delta("view", 6000), 2.0);
    }
}
