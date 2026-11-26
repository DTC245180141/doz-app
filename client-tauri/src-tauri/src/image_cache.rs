use std::{
    fs,
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicU64, Ordering},
        Mutex,
    },
};

use chrono::Utc;
use rusqlite::{params, Connection, OptionalExtension};
use serde::Serialize;
use sha2::{Digest, Sha256};
use thiserror::Error;

use crate::api_client::ApiClient;

const CACHE_INDEX_DB: &str = "cache_index.db";
const BYTES_PER_MIB: u64 = 1024 * 1024;
const MAX_SINGLE_CACHED_IMAGE_BYTES: usize = 5 * 1024 * 1024;

#[derive(Debug, Error)]
pub enum ImageCacheError {
    #[error("cache I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("cache SQLite error: {0}")]
    Sqlite(#[from] rusqlite::Error),

    #[error("cache lock poisoned")]
    LockPoisoned,

    #[error("network fetch error: {0}")]
    Fetch(String),
}

#[derive(Debug, Clone, Serialize)]
pub struct ImageCacheStats {
    pub used_bytes: u64,
    pub used_mb: u32,
    pub max_bytes: u64,
    pub max_mb: u32,
    pub entry_count: u64,
}

/// Native Disk Image Cache stored in `app_cache_dir/img_cache/` with SQLite LRU eviction.
/// Keeps raw image bytes off WebView RAM and enforces 50MB cap on `LOW_END` or 150MB on normal devices.
pub struct DiskImageCache {
    cache_dir: PathBuf,
    conn: Mutex<Connection>,
    max_bytes: AtomicU64,
}

impl DiskImageCache {
    pub fn open(cache_dir: &Path, initial_max_mb: u32) -> Result<Self, ImageCacheError> {
        fs::create_dir_all(cache_dir)?;
        let index_path = cache_dir.join(CACHE_INDEX_DB);
        let conn = Connection::open(&index_path)?;

        conn.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA synchronous = NORMAL;

             CREATE TABLE IF NOT EXISTS cached_images (
                 url_hash         TEXT PRIMARY KEY,
                 file_name        TEXT NOT NULL,
                 content_type     TEXT NOT NULL,
                 size_bytes       INTEGER NOT NULL,
                 last_accessed_ms INTEGER NOT NULL
             );

             CREATE INDEX IF NOT EXISTS idx_cached_images_lru
                 ON cached_images (last_accessed_ms ASC);",
        )?;

        let max_bytes = u64::from(initial_max_mb.clamp(16, 512)) * BYTES_PER_MIB;
        let cache = Self {
            cache_dir: cache_dir.to_path_buf(),
            conn: Mutex::new(conn),
            max_bytes: AtomicU64::new(max_bytes),
        };
        let _ = cache.evict_lru_if_needed();
        Ok(cache)
    }

    pub fn set_max_cache_mb(&self, max_mb: u32) {
        let clamped = u64::from(max_mb.clamp(16, 512)) * BYTES_PER_MIB;
        self.max_bytes.store(clamped, Ordering::Relaxed);
        let _ = self.evict_lru_if_needed();
    }

    pub fn stats(&self) -> ImageCacheStats {
        let max_bytes = self.max_bytes.load(Ordering::Relaxed);
        let max_mb = u32::try_from(max_bytes / BYTES_PER_MIB).unwrap_or(50);

        let Ok(conn) = self.conn.lock() else {
            return ImageCacheStats {
                used_bytes: 0,
                used_mb: 0,
                max_bytes,
                max_mb,
                entry_count: 0,
            };
        };

        let row = conn.query_row(
            "SELECT COALESCE(SUM(size_bytes), 0), COUNT(*) FROM cached_images",
            [],
            |r| Ok((r.get::<_, i64>(0)?, r.get::<_, i64>(1)?)),
        );

        let (used_i64, count_i64) = row.unwrap_or((0, 0));
        let used_bytes = u64::try_from(used_i64.max(0)).unwrap_or(0);
        let entry_count = u64::try_from(count_i64.max(0)).unwrap_or(0);
        let used_mb = u32::try_from((used_bytes + BYTES_PER_MIB / 2) / BYTES_PER_MIB).unwrap_or(0);

        ImageCacheStats {
            used_bytes,
            used_mb,
            max_bytes,
            max_mb,
            entry_count,
        }
    }

    pub fn clear(&self) -> Result<(), ImageCacheError> {
        let conn = self.conn.lock().map_err(|_| ImageCacheError::LockPoisoned)?;
        let mut stmt = conn.prepare("SELECT file_name FROM cached_images")?;
        let file_names: Vec<String> = stmt
            .query_map([], |row| row.get::<_, String>(0))?
            .filter_map(Result::ok)
            .collect();
        drop(stmt);

        conn.execute("DELETE FROM cached_images", [])?;
        drop(conn);

        for name in file_names {
            let _ = fs::remove_file(self.cache_dir.join(name));
        }
        Ok(())
    }

    /// Reads an image from disk cache if present (updating LRU timestamp), or returns None on miss.
    pub fn get_cached(&self, cache_key: &str) -> Option<(Vec<u8>, String)> {
        let url_hash = hash_key(cache_key);
        let now_ms = Utc::now().timestamp_millis();

        let (file_name, content_type) = {
            let conn = self.conn.lock().ok()?;
            let entry: Option<(String, String)> = conn
                .query_row(
                    "SELECT file_name, content_type FROM cached_images WHERE url_hash = ?1",
                    params![&url_hash],
                    |row| Ok((row.get(0)?, row.get(1)?)),
                )
                .optional()
                .ok()?;
            let (fname, ctype) = entry?;
            let _ = conn.execute(
                "UPDATE cached_images SET last_accessed_ms = ?1 WHERE url_hash = ?2",
                params![now_ms, &url_hash],
            );
            (fname, ctype)
        };

        let full_path = self.cache_dir.join(&file_name);
        match fs::read(&full_path) {
            Ok(bytes) if !bytes.is_empty() => Some((bytes, content_type)),
            _ => {
                // Stale index record (file evicted by OS cache cleaner)
                if let Ok(conn) = self.conn.lock() {
                    let _ = conn.execute(
                        "DELETE FROM cached_images WHERE url_hash = ?1",
                        params![&url_hash],
                    );
                }
                None
            }
        }
    }

    /// Stores image bytes atomically on disk and runs LRU eviction if total cache exceeds budget.
    pub fn put_cached(
        &self,
        cache_key: &str,
        content_type: &str,
        bytes: &[u8],
    ) -> Result<(), ImageCacheError> {
        if bytes.is_empty() || bytes.len() > MAX_SINGLE_CACHED_IMAGE_BYTES {
            return Ok(());
        }

        let url_hash = hash_key(cache_key);
        let ext = extension_for_content_type(content_type);
        let file_name = format!("{url_hash}.{ext}");
        let file_path = self.cache_dir.join(&file_name);
        let tmp_path = self
            .cache_dir
            .join(format!("{url_hash}.{}.tmp", uuid::Uuid::new_v4()));

        fs::write(&tmp_path, bytes)?;
        if file_path.exists() {
            let _ = fs::remove_file(&file_path);
        }
        if let Err(err) = fs::rename(&tmp_path, &file_path) {
            let _ = fs::remove_file(&tmp_path);
            return Err(err.into());
        }

        let size_i64 = i64::try_from(bytes.len()).unwrap_or(0);
        let now_ms = Utc::now().timestamp_millis();

        {
            let conn = self.conn.lock().map_err(|_| ImageCacheError::LockPoisoned)?;
            conn.execute(
                "INSERT INTO cached_images (url_hash, file_name, content_type, size_bytes, last_accessed_ms)
                 VALUES (?1, ?2, ?3, ?4, ?5)
                 ON CONFLICT(url_hash) DO UPDATE SET
                     file_name = excluded.file_name,
                     content_type = excluded.content_type,
                     size_bytes = excluded.size_bytes,
                     last_accessed_ms = excluded.last_accessed_ms",
                params![url_hash, file_name, content_type, size_i64, now_ms],
            )?;
        }

        self.evict_lru_if_needed()?;
        Ok(())
    }

    /// Fetches an image from disk cache or downloads from the JWT + Zero-Trust protected server
    /// via `ApiClient::fetch_signed_media` and caches it natively on disk.
    pub async fn get_or_fetch_signed(
        self: &std::sync::Arc<Self>,
        relative_path: &str,
        api: &ApiClient,
    ) -> Result<(Vec<u8>, String), ImageCacheError> {
        let normalized_path = if relative_path.starts_with('/') {
            relative_path.to_string()
        } else {
            format!("/{relative_path}")
        };

        let cache_self = std::sync::Arc::clone(self);
        let key_for_read = normalized_path.clone();
        if let Ok(Some(hit)) =
            tokio::task::spawn_blocking(move || cache_self.get_cached(&key_for_read)).await
        {
            return Ok(hit);
        }

        let (bytes, content_type) = api
            .fetch_signed_media(&normalized_path)
            .await
            .map_err(ImageCacheError::Fetch)?;

        let cache_write = std::sync::Arc::clone(self);
        let key_for_write = normalized_path;
        let ct_for_write = content_type.clone();
        let bytes_for_write = bytes.clone();
        let _ = tokio::task::spawn_blocking(move || {
            if let Err(err) =
                cache_write.put_cached(&key_for_write, &ct_for_write, &bytes_for_write)
            {
                log::warn!("Disk image cache write failed: {err}");
            }
        })
        .await;

        Ok((bytes, content_type))
    }

    fn evict_lru_if_needed(&self) -> Result<(), ImageCacheError> {
        let max_bytes = i64::try_from(self.max_bytes.load(Ordering::Relaxed)).unwrap_or(i64::MAX);
        let mut files_to_delete: Vec<String> = Vec::new();

        {
            let conn = self.conn.lock().map_err(|_| ImageCacheError::LockPoisoned)?;
            let mut total_bytes: i64 = conn
                .query_row(
                    "SELECT COALESCE(SUM(size_bytes), 0) FROM cached_images",
                    [],
                    |row| row.get(0),
                )
                .unwrap_or(0);

            if total_bytes <= max_bytes {
                return Ok(());
            }

            let mut stmt = conn.prepare(
                "SELECT url_hash, file_name, size_bytes
                 FROM cached_images
                 ORDER BY last_accessed_ms ASC",
            )?;

            let candidates: Vec<(String, String, i64)> = stmt
                .query_map([], |row| {
                    Ok((
                        row.get::<_, String>(0)?,
                        row.get::<_, String>(1)?,
                        row.get::<_, i64>(2)?,
                    ))
                })?
                .filter_map(Result::ok)
                .collect();
            drop(stmt);

            let mut hashes_to_remove = Vec::new();
            for (url_hash, file_name, size_bytes) in candidates {
                if total_bytes <= max_bytes {
                    break;
                }
                total_bytes = total_bytes.saturating_sub(size_bytes);
                hashes_to_remove.push(url_hash);
                files_to_delete.push(file_name);
            }

            for url_hash in hashes_to_remove {
                let _ = conn.execute(
                    "DELETE FROM cached_images WHERE url_hash = ?1",
                    params![url_hash],
                );
            }
        }

        for file_name in files_to_delete {
            let _ = fs::remove_file(self.cache_dir.join(file_name));
        }

        Ok(())
    }
}

fn hash_key(key: &str) -> String {
    hex::encode(Sha256::digest(key.as_bytes()))
}

fn extension_for_content_type(ct: &str) -> &'static str {
    if ct.contains("webp") {
        "webp"
    } else if ct.contains("png") {
        "png"
    } else if ct.contains("jpeg") || ct.contains("jpg") {
        "jpg"
    } else {
        "bin"
    }
}
