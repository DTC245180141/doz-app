use chrono::Utc;
use rusqlite::{OptionalExtension, params};

use crate::{
    AttachedProductSummaryRecord, FeedPostRecord, error::SoulLinkError, storage::LocalCacheDb,
};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CachedVideoMetaRecord {
    pub video_url: String,
    pub video_id: String,
    pub thumb_media_id: Option<String>,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub size_bytes: u64,
    pub partition: String,
    pub last_accessed_at: String,
}

impl LocalCacheDb {
    fn normalize_bucket(bucket: &str) -> Result<&'static str, SoulLinkError> {
        match bucket.trim().to_uppercase().as_str() {
            "FEED" => Ok("FEED"),
            "BOOKMARK" | "BOOKMARKS" | "SAVED" => Ok("BOOKMARK"),
            "LIKED" | "LIKES" => Ok("LIKED"),
            other => Err(SoulLinkError::InvalidInput {
                reason: format!("Bucket feed không hợp lệ: {other}"),
            }),
        }
    }

    pub fn replace_feed_bucket(
        &self,
        bucket: &str,
        posts: &[FeedPostRecord],
    ) -> Result<(), SoulLinkError> {
        let norm_bucket = Self::normalize_bucket(bucket)?;
        let now = Utc::now().to_rfc3339();
        let mut conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| SoulLinkError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;

        tx.execute(
            "DELETE FROM cached_feed_posts WHERE bucket = ?1",
            params![norm_bucket],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to clear cached_feed_posts bucket {norm_bucket}: {err}"),
        })?;

        for (idx, post) in posts.iter().enumerate() {
            let images_json =
                serde_json::to_string(&post.image_urls).unwrap_or_else(|_| "[]".to_string());
            let sort_order = i64::try_from(idx).unwrap_or(i64::MAX);
            let visibility = if post.visibility.trim().eq_ignore_ascii_case("COUPLE") {
                "COUPLE"
            } else {
                "PUBLIC"
            };
            let post_kind = if post.post_kind.trim().is_empty() {
                "post"
            } else {
                post.post_kind.trim()
            };
            let effective_thumb = post
                .video_thumbnail_url
                .clone()
                .or_else(|| post.thumbnail_url.clone());
            let attached_title = post.attached_product.as_ref().map(|p| p.title.clone());
            let attached_price = post.attached_product.as_ref().map(|p| p.price);
            let attached_thumb = post
                .attached_product
                .as_ref()
                .and_then(|p| p.thumbnail_url.clone());
            tx.execute(
                "INSERT INTO cached_feed_posts (
                     id, bucket, author_id, author_username, author_display_name,
                     author_avatar_url, author_is_verified_real_user, content,
                     image_urls_json, video_url, video_thumbnail_url, video_thumbnail_media_id,
                     media_type, post_kind, visibility, likes_count, comments_count, is_liked, is_bookmarked,
                     allow_download, music_id, has_music, attached_product_id, attached_product_title,
                     attached_product_price, attached_product_thumbnail_url, created_at, sort_order, cached_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23, ?24, ?25, ?26, ?27, ?28, ?29)",
                params![
                    post.id,
                    norm_bucket,
                    post.author_id,
                    post.author_username,
                    post.author_display_name,
                    post.author_avatar_url,
                    i32::from(post.author_is_verified_real_user),
                    post.content,
                    images_json,
                    post.video_url,
                    effective_thumb,
                    post.video_thumbnail_media_id,
                    post.media_type,
                    post_kind,
                    visibility,
                    post.likes_count,
                    post.comments_count,
                    i32::from(post.is_liked),
                    i32::from(post.is_bookmarked),
                    i32::from(post.allow_download),
                    post.music_id,
                    i32::from(post.has_music),
                    post.attached_product_id,
                    attached_title,
                    attached_price,
                    attached_thumb,
                    post.created_at,
                    sort_order,
                    now,
                ],
            )
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to cache feed post in bucket {norm_bucket}: {err}"),
            })?;

            if let Some(video_url) = post.video_url.as_deref().filter(|v| !v.trim().is_empty()) {
                let _ = tx.execute(
                    "INSERT INTO cached_video_meta (
                         video_url, video_id, thumb_media_id, width, height, duration_ms,
                         size_bytes, partition, last_accessed_at
                     ) VALUES (?1, ?2, ?3, 0, 0, 0, 0, 'FEED', ?4)
                     ON CONFLICT(video_url) DO UPDATE SET
                         thumb_media_id = COALESCE(excluded.thumb_media_id, cached_video_meta.thumb_media_id),
                         last_accessed_at = excluded.last_accessed_at",
                    params![video_url, post.id, post.video_thumbnail_media_id, now],
                );
            }
        }

        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit cached_feed_posts bucket {norm_bucket}: {err}"),
        })?;
        Ok(())
    }

    pub fn get_feed_bucket(&self, bucket: &str) -> Result<Vec<FeedPostRecord>, SoulLinkError> {
        let norm_bucket = Self::normalize_bucket(bucket)?;
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT id, author_id, author_username, author_display_name,
                        author_avatar_url, author_is_verified_real_user, content,
                        image_urls_json, video_url, video_thumbnail_url, video_thumbnail_media_id,
                        media_type, COALESCE(NULLIF(post_kind, ''), 'post') AS post_kind,
                        visibility, likes_count, comments_count, is_liked, is_bookmarked,
                        allow_download, music_id, has_music,
                        attached_product_id, attached_product_title, attached_product_price,
                        attached_product_thumbnail_url, created_at
                 FROM cached_feed_posts
                 WHERE bucket = ?1
                 ORDER BY sort_order ASC, created_at DESC",
            )
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to prepare cached_feed_posts query: {err}"),
            })?;

        let rows = stmt
            .query_map(params![norm_bucket], |row| {
                let imgs_json: String = row.get(7)?;
                let image_urls: Vec<String> =
                    serde_json::from_str(&imgs_json).unwrap_or_default();
                let is_verified: i32 = row.get(5)?;
                let is_liked: i32 = row.get(16)?;
                let is_bookmarked: i32 = row.get(17)?;
                let allow_download: i32 = row.get(18)?;
                let has_music: i32 = row.get(20)?;
                let video_thumbnail_url: Option<String> = row.get(9)?;
                let attached_product_id: Option<String> = row.get(21)?;
                let attached_title: Option<String> = row.get(22)?;
                let attached_price: Option<i64> = row.get(23)?;
                let attached_thumb: Option<String> = row.get(24)?;
                let attached_product = match (attached_product_id.as_ref(), attached_title) {
                    (Some(pid), Some(title)) => Some(AttachedProductSummaryRecord {
                        id: pid.clone(),
                        title,
                        price: attached_price.unwrap_or(0),
                        thumbnail_url: attached_thumb,
                    }),
                    _ => None,
                };
                Ok(FeedPostRecord {
                    id: row.get(0)?,
                    author_id: row.get(1)?,
                    author_username: row.get(2)?,
                    author_display_name: row.get(3)?,
                    author_avatar_url: row.get(4)?,
                    author_is_verified_real_user: is_verified != 0,
                    content: row.get(6)?,
                    image_urls,
                    video_url: row.get(8)?,
                    video_thumbnail_url: video_thumbnail_url.clone(),
                    thumbnail_url: video_thumbnail_url,
                    video_thumbnail_media_id: row.get(10)?,
                    media_type: row.get(11)?,
                    post_kind: row.get(12)?,
                    visibility: row.get(13)?,
                    likes_count: row.get(14)?,
                    comments_count: row.get(15)?,
                    is_liked: is_liked != 0,
                    is_bookmarked: is_bookmarked != 0,
                    allow_download: allow_download != 0,
                    music_id: row.get(19)?,
                    has_music: has_music != 0,
                    attached_product_id,
                    attached_product,
                    created_at: row.get(25)?,
                })
            })
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query cached_feed_posts: {err}"),
            })?;

        let mut items = Vec::new();
        for r in rows {
            items.push(r.map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to decode cached_feed_posts row: {err}"),
            })?);
        }
        Ok(items)
    }

    pub fn update_cached_post_bookmark(
        &self,
        post_id: &str,
        is_bookmarked: bool,
    ) -> Result<(), SoulLinkError> {
        let mut conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| SoulLinkError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        tx.execute(
            "UPDATE cached_feed_posts SET is_bookmarked = ?2 WHERE id = ?1",
            params![post_id.trim(), i32::from(is_bookmarked)],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to update cached bookmark flag: {err}"),
        })?;
        if !is_bookmarked {
            tx.execute(
                "DELETE FROM cached_feed_posts WHERE id = ?1 AND bucket = 'BOOKMARK'",
                params![post_id.trim()],
            )
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to remove unbookmarked post from BOOKMARK cache: {err}"),
            })?;
        }
        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit bookmark cache update: {err}"),
        })?;
        Ok(())
    }

    pub fn update_cached_post_like(
        &self,
        post_id: &str,
        is_liked: bool,
        likes_count: i64,
    ) -> Result<(), SoulLinkError> {
        let mut conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| SoulLinkError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        tx.execute(
            "UPDATE cached_feed_posts SET is_liked = ?2, likes_count = ?3 WHERE id = ?1",
            params![post_id.trim(), i32::from(is_liked), likes_count.max(0)],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to update cached like flag: {err}"),
        })?;
        if !is_liked {
            tx.execute(
                "DELETE FROM cached_feed_posts WHERE id = ?1 AND bucket = 'LIKED'",
                params![post_id.trim()],
            )
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to remove unliked post from LIKED cache: {err}"),
            })?;
        }
        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit like cache update: {err}"),
        })?;
        Ok(())
    }

    pub fn has_cached_post(&self, post_id: &str) -> bool {
        let clean = post_id.trim();
        if clean.is_empty() {
            return false;
        }
        let Ok(conn) = self.conn.lock() else {
            return false;
        };
        conn.query_row(
            "SELECT 1 FROM cached_feed_posts WHERE LOWER(id) = LOWER(?1) LIMIT 1",
            params![clean],
            |_| Ok(true),
        )
        .optional()
        .ok()
        .flatten()
        .unwrap_or(false)
    }

    pub fn update_cached_post_counters(
        &self,
        post_id: &str,
        likes_count: i64,
        comments_count: i64,
    ) -> Result<(), SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "UPDATE cached_feed_posts
             SET likes_count = ?2, comments_count = ?3
             WHERE LOWER(id) = LOWER(?1)",
            params![post_id.trim(), likes_count.max(0), comments_count.max(0)],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to update cached post counters: {err}"),
        })?;
        Ok(())
    }

    pub fn remove_cached_post(&self, post_id: &str) -> Result<(), SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "DELETE FROM cached_feed_posts WHERE LOWER(id) = LOWER(?1)",
            params![post_id.trim()],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to delete cached feed post: {err}"),
        })?;
        Ok(())
    }

    pub fn mark_story_viewed(&self, story_id: &str) -> Result<(), SoulLinkError> {
        let clean = story_id.trim();
        if clean.is_empty() {
            return Ok(());
        }
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO viewed_stories (story_id, viewed_at)
             VALUES (?1, ?2)
             ON CONFLICT(story_id) DO UPDATE SET viewed_at = excluded.viewed_at",
            params![clean, now],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to mark story viewed locally: {err}"),
        })?;
        Ok(())
    }

    pub fn remove_viewed_story(&self, story_id: &str) -> Result<(), SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "DELETE FROM viewed_stories WHERE story_id = ?1",
            params![story_id.trim()],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to remove viewed story record: {err}"),
        })?;
        Ok(())
    }

    pub fn list_viewed_story_ids(&self) -> Result<Vec<String>, SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare("SELECT story_id FROM viewed_stories ORDER BY viewed_at DESC")
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to prepare viewed_stories query: {err}"),
            })?;
        let rows = stmt
            .query_map([], |row| row.get::<_, String>(0))
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query viewed_stories: {err}"),
            })?;
        let mut ids = Vec::new();
        for row in rows {
            ids.push(row.map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to decode viewed_stories row: {err}"),
            })?);
        }
        Ok(ids)
    }

    pub fn upsert_cached_video_meta(&self, meta: &CachedVideoMetaRecord) -> Result<(), SoulLinkError> {
        let clean_url = meta.video_url.trim();
        if clean_url.is_empty() {
            return Err(SoulLinkError::InvalidInput {
                reason: "video_url cannot be empty".to_string(),
            });
        }
        let now = if meta.last_accessed_at.trim().is_empty() {
            Utc::now().to_rfc3339()
        } else {
            meta.last_accessed_at.clone()
        };
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO cached_video_meta (
                 video_url, video_id, thumb_media_id, width, height, duration_ms,
                 size_bytes, partition, last_accessed_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
             ON CONFLICT(video_url) DO UPDATE SET
                 video_id = CASE WHEN excluded.video_id <> '' THEN excluded.video_id ELSE cached_video_meta.video_id END,
                 thumb_media_id = COALESCE(excluded.thumb_media_id, cached_video_meta.thumb_media_id),
                 width = CASE WHEN excluded.width > 0 THEN excluded.width ELSE cached_video_meta.width END,
                 height = CASE WHEN excluded.height > 0 THEN excluded.height ELSE cached_video_meta.height END,
                 duration_ms = CASE WHEN excluded.duration_ms > 0 THEN excluded.duration_ms ELSE cached_video_meta.duration_ms END,
                 size_bytes = CASE WHEN excluded.size_bytes > 0 THEN excluded.size_bytes ELSE cached_video_meta.size_bytes END,
                 partition = excluded.partition,
                 last_accessed_at = excluded.last_accessed_at",
            params![
                clean_url,
                meta.video_id,
                meta.thumb_media_id,
                i64::from(meta.width),
                i64::from(meta.height),
                i64::try_from(meta.duration_ms).unwrap_or(0),
                i64::try_from(meta.size_bytes).unwrap_or(0),
                meta.partition,
                now,
            ],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to upsert cached_video_meta: {err}"),
        })?;
        Ok(())
    }

    pub fn get_cached_video_meta(
        &self,
        video_url: &str,
    ) -> Result<Option<CachedVideoMetaRecord>, SoulLinkError> {
        let clean = video_url.trim();
        if clean.is_empty() {
            return Ok(None);
        }
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.query_row(
            "SELECT video_url, video_id, thumb_media_id, width, height, duration_ms,
                    size_bytes, partition, last_accessed_at
             FROM cached_video_meta
             WHERE video_url = ?1",
            params![clean],
            |row| {
                let width: i64 = row.get(3)?;
                let height: i64 = row.get(4)?;
                let duration_ms: i64 = row.get(5)?;
                let size_bytes: i64 = row.get(6)?;
                Ok(CachedVideoMetaRecord {
                    video_url: row.get(0)?,
                    video_id: row.get(1)?,
                    thumb_media_id: row.get(2)?,
                    width: u32::try_from(width).unwrap_or(0),
                    height: u32::try_from(height).unwrap_or(0),
                    duration_ms: u64::try_from(duration_ms).unwrap_or(0),
                    size_bytes: u64::try_from(size_bytes).unwrap_or(0),
                    partition: row.get(7)?,
                    last_accessed_at: row.get(8)?,
                })
            },
        )
        .optional()
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to read cached_video_meta: {err}"),
        })
    }
}
