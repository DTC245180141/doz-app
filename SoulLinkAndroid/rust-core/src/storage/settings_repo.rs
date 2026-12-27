use std::collections::HashMap;

use chrono::Utc;
use rusqlite::{OptionalExtension, params, params_from_iter};

use crate::{NotificationRecord, error::SoulLinkError, storage::LocalCacheDb};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PendingVideoUploadRow {
    pub resume_key: String,
    pub upload_id: String,
    pub total_size: u64,
    pub chunk_size: u64,
    pub total_chunks: u32,
    pub uploaded_chunks: Vec<u32>,
}

impl LocalCacheDb {
    pub fn get_app_setting(&self, key: &str) -> Result<Option<String>, SoulLinkError> {
        let clean = key.trim();
        if clean.is_empty() {
            return Ok(None);
        }
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.query_row(
            "SELECT value FROM app_settings WHERE key = ?1",
            params![clean],
            |row| row.get(0),
        )
        .optional()
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to read app_setting '{clean}': {err}"),
        })
    }

    pub fn set_app_setting(&self, key: &str, value: &str) -> Result<(), SoulLinkError> {
        let clean = key.trim();
        if clean.is_empty() {
            return Err(SoulLinkError::InvalidInput {
                reason: "Setting key cannot be empty".to_string(),
            });
        }
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO app_settings (key, value, updated_at)
             VALUES (?1, ?2, ?3)
             ON CONFLICT(key) DO UPDATE SET
                 value = excluded.value,
                 updated_at = excluded.updated_at",
            params![clean, value, now],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to write app_setting '{clean}': {err}"),
        })?;
        Ok(())
    }

    pub fn remove_app_setting(&self, key: &str) -> Result<(), SoulLinkError> {
        let clean = key.trim();
        if clean.is_empty() {
            return Ok(());
        }
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute("DELETE FROM app_settings WHERE key = ?1", params![clean])
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to remove app_setting '{clean}': {err}"),
            })?;
        Ok(())
    }

    pub fn get_app_settings_batch(
        &self,
        keys: &[&str],
    ) -> Result<HashMap<String, String>, SoulLinkError> {
        let clean_keys: Vec<&str> = keys
            .iter()
            .map(|k| k.trim())
            .filter(|k| !k.is_empty())
            .collect();
        if clean_keys.is_empty() {
            return Ok(HashMap::new());
        }
        let placeholders = vec!["?"; clean_keys.len()].join(", ");
        let sql = format!("SELECT key, value FROM app_settings WHERE key IN ({placeholders})");
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn.prepare(&sql).map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to prepare batch app_settings query: {err}"),
        })?;
        let rows = stmt
            .query_map(params_from_iter(clean_keys.iter().copied()), |row| {
                Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
            })
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query batch app_settings: {err}"),
            })?;
        let mut out = HashMap::with_capacity(clean_keys.len());
        for row in rows {
            let (k, v) = row.map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to decode batch app_settings row: {err}"),
            })?;
            out.insert(k, v);
        }
        Ok(out)
    }

    pub fn apply_app_settings_batch(
        &self,
        sets: &[(&str, &str)],
        removes: &[&str],
    ) -> Result<(), SoulLinkError> {
        if sets.is_empty() && removes.is_empty() {
            return Ok(());
        }
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn
            .unchecked_transaction()
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to begin app_settings batch transaction: {err}"),
            })?;
        {
            if !sets.is_empty() {
                let mut upsert_stmt = tx
                    .prepare_cached(
                        "INSERT INTO app_settings (key, value, updated_at)
                         VALUES (?1, ?2, ?3)
                         ON CONFLICT(key) DO UPDATE SET
                             value = excluded.value,
                             updated_at = excluded.updated_at",
                    )
                    .map_err(|err| SoulLinkError::Storage {
                        reason: format!("Failed to prepare app_settings batch upsert: {err}"),
                    })?;
                for &(key, value) in sets {
                    let clean = key.trim();
                    if clean.is_empty() {
                        continue;
                    }
                    upsert_stmt
                        .execute(params![clean, value, now])
                        .map_err(|err| SoulLinkError::Storage {
                            reason: format!("Failed to write app_setting '{clean}': {err}"),
                        })?;
                }
            }
            if !removes.is_empty() {
                let mut del_stmt = tx
                    .prepare_cached("DELETE FROM app_settings WHERE key = ?1")
                    .map_err(|err| SoulLinkError::Storage {
                        reason: format!("Failed to prepare app_settings batch delete: {err}"),
                    })?;
                for &key in removes {
                    let clean = key.trim();
                    if clean.is_empty() {
                        continue;
                    }
                    del_stmt
                        .execute(params![clean])
                        .map_err(|err| SoulLinkError::Storage {
                            reason: format!("Failed to remove app_setting '{clean}': {err}"),
                        })?;
                }
            }
        }
        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit app_settings batch transaction: {err}"),
        })?;
        Ok(())
    }

    pub fn upsert_pending_video_upload(&self, row: &PendingVideoUploadRow) -> Result<(), SoulLinkError> {
        let now = Utc::now().to_rfc3339();
        let chunks_json =
            serde_json::to_string(&row.uploaded_chunks).unwrap_or_else(|_| "[]".to_string());
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO pending_video_uploads (
                 resume_key, upload_id, total_size, chunk_size, total_chunks, uploaded_chunks_json, updated_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(resume_key) DO UPDATE SET
                 upload_id = excluded.upload_id,
                 total_size = excluded.total_size,
                 chunk_size = excluded.chunk_size,
                 total_chunks = excluded.total_chunks,
                 uploaded_chunks_json = excluded.uploaded_chunks_json,
                 updated_at = excluded.updated_at",
            params![
                row.resume_key,
                row.upload_id,
                i64::try_from(row.total_size).unwrap_or(0),
                i64::try_from(row.chunk_size).unwrap_or(2 * 1024 * 1024),
                i64::from(row.total_chunks),
                chunks_json,
                now,
            ],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to upsert pending_video_uploads: {err}"),
        })?;
        Ok(())
    }

    pub fn get_pending_video_upload(
        &self,
        resume_key: &str,
    ) -> Result<Option<PendingVideoUploadRow>, SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.query_row(
            "SELECT resume_key, upload_id, total_size, chunk_size, total_chunks, uploaded_chunks_json
             FROM pending_video_uploads
             WHERE resume_key = ?1",
            params![resume_key],
            |row| {
                let total_size: i64 = row.get(2)?;
                let chunk_size: i64 = row.get(3)?;
                let total_chunks: i64 = row.get(4)?;
                let chunks_raw: String = row.get(5)?;
                let uploaded_chunks: Vec<u32> =
                    serde_json::from_str(&chunks_raw).unwrap_or_default();
                Ok(PendingVideoUploadRow {
                    resume_key: row.get(0)?,
                    upload_id: row.get(1)?,
                    total_size: u64::try_from(total_size).unwrap_or(0),
                    chunk_size: u64::try_from(chunk_size).unwrap_or(2 * 1024 * 1024),
                    total_chunks: u32::try_from(total_chunks).unwrap_or(0),
                    uploaded_chunks,
                })
            },
        )
        .optional()
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to read pending_video_uploads: {err}"),
        })
    }

    pub fn remove_pending_video_upload(&self, resume_key: &str) -> Result<(), SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "DELETE FROM pending_video_uploads WHERE resume_key = ?1",
            params![resume_key],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to delete pending_video_uploads: {err}"),
        })?;
        Ok(())
    }

    pub fn replace_notifications_cache(
        &self,
        items: &[NotificationRecord],
    ) -> Result<(), SoulLinkError> {
        let mut conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| SoulLinkError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        tx.execute("DELETE FROM notifications_cache", [])
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to clear notifications_cache: {err}"),
            })?;
        {
            let mut insert_stmt = tx
                .prepare_cached(
                    "INSERT INTO notifications_cache (id, payload_json, is_read, created_at)
                     VALUES (?1, ?2, ?3, ?4)",
                )
                .map_err(|err| SoulLinkError::Storage {
                    reason: format!("Failed to prepare notifications_cache insert: {err}"),
                })?;
            for item in items {
                let payload_json =
                    serde_json::to_string(item).map_err(|err| SoulLinkError::Storage {
                        reason: format!("Failed to serialize NotificationRecord: {err}"),
                    })?;
                insert_stmt
                    .execute(params![
                        item.id,
                        payload_json,
                        i32::from(item.is_read),
                        item.created_at
                    ])
                    .map_err(|err| SoulLinkError::Storage {
                        reason: format!("Failed to insert notifications_cache: {err}"),
                    })?;
            }
        }
        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit notifications_cache: {err}"),
        })?;
        Ok(())
    }

    pub fn get_cached_notifications(&self) -> Result<Vec<NotificationRecord>, SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare("SELECT payload_json FROM notifications_cache ORDER BY created_at DESC LIMIT 100")
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to prepare notifications_cache query: {err}"),
            })?;
        let rows = stmt
            .query_map([], |row| row.get::<_, String>(0))
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query notifications_cache: {err}"),
            })?;
        let mut out = Vec::new();
        for row in rows {
            let raw = row.map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to decode notifications_cache row: {err}"),
            })?;
            if let Ok(rec) = serde_json::from_str::<NotificationRecord>(&raw) {
                out.push(rec);
            }
        }
        Ok(out)
    }

    pub fn upsert_notification_cache(&self, item: &NotificationRecord) -> Result<i64, SoulLinkError> {
        let payload_json = serde_json::to_string(item).map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to serialize NotificationRecord: {err}"),
        })?;
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO notifications_cache (id, payload_json, is_read, created_at)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(id) DO UPDATE SET
                 payload_json = excluded.payload_json,
                 is_read = excluded.is_read,
                 created_at = excluded.created_at",
            params![item.id, payload_json, i32::from(item.is_read), item.created_at],
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to upsert notifications_cache: {err}"),
        })?;
        let unread_count: i64 = conn
            .query_row(
                "SELECT COUNT(*) FROM notifications_cache WHERE is_read = 0",
                [],
                |row| row.get(0),
            )
            .unwrap_or(0);
        Ok(unread_count.max(0))
    }
}
