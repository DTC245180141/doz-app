use std::{fs, path::Path, sync::Mutex};

use chrono::{DateTime, Utc};
use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use shared_types::{MessageType, UserContactDto};
use thiserror::Error;
use uuid::Uuid;

const LOCAL_DB_FILE: &str = "chat_local.db";

#[derive(Debug, Error)]
pub enum LocalDbError {
    #[error("storage I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("SQLite error: {0}")]
    Sqlite(#[from] rusqlite::Error),

    #[error("database lock poisoned")]
    LockPoisoned,

    #[error("corrupted record data: {0}")]
    Corrupted(String),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LocalMessage {
    pub id: Uuid,
    pub peer_id: Uuid,
    pub sender_id: Uuid,
    pub receiver_id: Uuid,
    pub msg_type: MessageType,
    /// Decrypted UTF-8 text (for TEXT/SYSTEM) or `data:image/webp;base64,...` (for IMAGE).
    pub plaintext: String,
    pub is_sensitive: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub warning_reason: Option<String>,
    pub is_read: bool,
    /// `"SENT"` for server-confirmed messages, `"PENDING"` for offline queued messages.
    pub delivery_status: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone)]
pub struct OutboxItem {
    pub local_id: Uuid,
    pub peer_id: Uuid,
    pub msg_type: MessageType,
    pub ciphertext: String,
    pub nonce: String,
    pub created_at: DateTime<Utc>,
    pub retry_count: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ConversationSummary {
    pub peer: UserContactDto,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_message_preview: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_message_type: Option<MessageType>,
    pub last_message_sensitive: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_message_at: Option<DateTime<Utc>>,
}

pub struct LocalDb {
    conn: Mutex<Connection>,
}

impl LocalDb {
    pub fn open(data_dir: &Path) -> Result<Self, LocalDbError> {
        fs::create_dir_all(data_dir)?;
        let db_path = data_dir.join(LOCAL_DB_FILE);
        let conn = Connection::open(&db_path)?;

        conn.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA synchronous = NORMAL;
             PRAGMA foreign_keys = ON;

             CREATE TABLE IF NOT EXISTS peers (
                 user_id               TEXT PRIMARY KEY,
                 username              TEXT NOT NULL,
                 display_name          TEXT NOT NULL,
                 public_key_x25519     TEXT NOT NULL,
                 avatar_url            TEXT NULL,
                 is_online             INTEGER NOT NULL DEFAULT 0,
                 is_verified_real_user INTEGER NOT NULL DEFAULT 0,
                 last_seen_at          TEXT NOT NULL,
                 updated_at            TEXT NOT NULL
             );

             CREATE TABLE IF NOT EXISTS local_messages (
                 id              TEXT PRIMARY KEY,
                 peer_id         TEXT NOT NULL,
                 sender_id       TEXT NOT NULL,
                 receiver_id     TEXT NOT NULL,
                 msg_type        TEXT NOT NULL,
                 plaintext       TEXT NOT NULL,
                 is_sensitive    INTEGER NOT NULL DEFAULT 0,
                 warning_reason  TEXT NULL,
                 is_read         INTEGER NOT NULL DEFAULT 0,
                 delivery_status TEXT NOT NULL DEFAULT 'SENT',
                 client_nonce    TEXT NULL,
                 created_at      TEXT NOT NULL
             );

             CREATE INDEX IF NOT EXISTS idx_local_messages_peer_time
                 ON local_messages (peer_id, created_at ASC, id ASC);

             CREATE TABLE IF NOT EXISTS outbox_queue (
                 local_id     TEXT PRIMARY KEY,
                 peer_id      TEXT NOT NULL,
                 msg_type     TEXT NOT NULL,
                 ciphertext   TEXT NOT NULL,
                 nonce        TEXT NOT NULL,
                 created_at   TEXT NOT NULL,
                 retry_count  INTEGER NOT NULL DEFAULT 0
             );

             CREATE INDEX IF NOT EXISTS idx_outbox_queue_created
                 ON outbox_queue (created_at ASC, local_id ASC);",
        )?;

        // Idempotent migration for pre-existing local_messages and peers databases
        let _ = conn.execute(
            "ALTER TABLE peers ADD COLUMN is_verified_real_user INTEGER NOT NULL DEFAULT 0",
            [],
        );
        let _ = conn.execute(
            "ALTER TABLE local_messages ADD COLUMN delivery_status TEXT NOT NULL DEFAULT 'SENT'",
            [],
        );
        let _ = conn.execute(
            "ALTER TABLE local_messages ADD COLUMN client_nonce TEXT NULL",
            [],
        );
        let _ = conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_local_messages_client_nonce ON local_messages (client_nonce)",
            [],
        );

        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn upsert_peer(&self, peer: &UserContactDto) -> Result<(), LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let now = Utc::now().to_rfc3339();

        conn.execute(
            "INSERT INTO peers (
                 user_id, username, display_name, public_key_x25519,
                 avatar_url, is_online, is_verified_real_user, last_seen_at, updated_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
             ON CONFLICT(user_id) DO UPDATE SET
                 username = excluded.username,
                 display_name = excluded.display_name,
                 public_key_x25519 = excluded.public_key_x25519,
                 avatar_url = excluded.avatar_url,
                 is_online = excluded.is_online,
                 is_verified_real_user = excluded.is_verified_real_user,
                 last_seen_at = excluded.last_seen_at,
                 updated_at = excluded.updated_at",
            params![
                peer.id.to_string(),
                peer.username,
                peer.display_name,
                peer.public_key_x25519,
                peer.avatar_url,
                i32::from(peer.is_online),
                i32::from(peer.is_verified_real_user),
                peer.last_seen_at.to_rfc3339(),
                now,
            ],
        )?;

        Ok(())
    }

    pub fn update_peer_presence(
        &self,
        user_id: Uuid,
        is_online: bool,
        last_seen_at: DateTime<Utc>,
    ) -> Result<(), LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        conn.execute(
            "UPDATE peers SET is_online = ?1, last_seen_at = ?2, updated_at = ?3 WHERE user_id = ?4",
            params![
                i32::from(is_online),
                last_seen_at.to_rfc3339(),
                Utc::now().to_rfc3339(),
                user_id.to_string(),
            ],
        )?;
        Ok(())
    }

    pub fn get_peer(&self, user_id: Uuid) -> Result<Option<UserContactDto>, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let row = conn
            .query_row(
                "SELECT user_id, username, display_name, public_key_x25519, avatar_url, is_online, is_verified_real_user, last_seen_at
                 FROM peers
                 WHERE user_id = ?1",
                params![user_id.to_string()],
                |row| {
                    Ok((
                        row.get::<_, String>(0)?,
                        row.get::<_, String>(1)?,
                        row.get::<_, String>(2)?,
                        row.get::<_, String>(3)?,
                        row.get::<_, Option<String>>(4)?,
                        row.get::<_, i32>(5)?,
                        row.get::<_, i32>(6)?,
                        row.get::<_, String>(7)?,
                    ))
                },
            )
            .optional()?;

        let Some((
            id_str,
            username,
            display_name,
            public_key_x25519,
            avatar_url,
            is_online,
            is_verified_real_user,
            last_seen_str,
        )) = row
        else {
            return Ok(None);
        };

        let id = Uuid::parse_str(&id_str)
            .map_err(|err| LocalDbError::Corrupted(format!("invalid peer uuid: {err}")))?;
        let last_seen_at = DateTime::parse_from_rfc3339(&last_seen_str)
            .map(|dt| dt.with_timezone(&Utc))
            .unwrap_or_else(|_| Utc::now());

        Ok(Some(UserContactDto {
            id,
            username,
            display_name,
            public_key_x25519,
            avatar_url,
            is_online: is_online != 0,
            is_verified_real_user: is_verified_real_user != 0,
            last_seen_at,
        }))
    }

    pub fn has_message(&self, msg_id: Uuid) -> Result<bool, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let exists: Option<i32> = conn
            .query_row(
                "SELECT 1 FROM local_messages WHERE id = ?1",
                params![msg_id.to_string()],
                |row| row.get(0),
            )
            .optional()?;
        Ok(exists.is_some())
    }

    pub fn upsert_message(&self, msg: &LocalMessage) -> Result<(), LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        conn.execute(
            "INSERT INTO local_messages (
                 id, peer_id, sender_id, receiver_id, msg_type,
                 plaintext, is_sensitive, warning_reason, is_read, delivery_status, created_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)
             ON CONFLICT(id) DO UPDATE SET
                 is_read = excluded.is_read,
                 delivery_status = excluded.delivery_status",
            params![
                msg.id.to_string(),
                msg.peer_id.to_string(),
                msg.sender_id.to_string(),
                msg.receiver_id.to_string(),
                msg.msg_type.as_db_str(),
                msg.plaintext,
                i32::from(msg.is_sensitive),
                msg.warning_reason,
                i32::from(msg.is_read),
                msg.delivery_status,
                msg.created_at.to_rfc3339(),
            ],
        )?;
        Ok(())
    }

    pub fn mark_messages_read(
        &self,
        peer_id: Uuid,
        sender_id: Uuid,
    ) -> Result<usize, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let updated = conn.execute(
            "UPDATE local_messages
             SET is_read = 1
             WHERE peer_id = ?1 AND sender_id = ?2 AND is_read = 0",
            params![peer_id.to_string(), sender_id.to_string()],
        )?;
        Ok(updated)
    }

    /// Atomically queues an encrypted message into `outbox_queue` AND inserts a `PENDING`
    /// local preview row into `local_messages` so the UI immediately displays "Đang chờ mạng...".
    pub fn enqueue_outbox(
        &self,
        item: &OutboxItem,
        pending_msg: &LocalMessage,
    ) -> Result<(), LocalDbError> {
        let mut conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let tx = conn.transaction()?;

        tx.execute(
            "INSERT OR REPLACE INTO outbox_queue (
                 local_id, peer_id, msg_type, ciphertext, nonce, created_at, retry_count
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
            params![
                item.local_id.to_string(),
                item.peer_id.to_string(),
                item.msg_type.as_db_str(),
                item.ciphertext,
                item.nonce,
                item.created_at.to_rfc3339(),
                item.retry_count,
            ],
        )?;

        tx.execute(
            "INSERT OR REPLACE INTO local_messages (
                 id, peer_id, sender_id, receiver_id, msg_type,
                 plaintext, is_sensitive, warning_reason, is_read,
                 delivery_status, client_nonce, created_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 'PENDING', ?10, ?11)",
            params![
                pending_msg.id.to_string(),
                pending_msg.peer_id.to_string(),
                pending_msg.sender_id.to_string(),
                pending_msg.receiver_id.to_string(),
                pending_msg.msg_type.as_db_str(),
                pending_msg.plaintext,
                i32::from(pending_msg.is_sensitive),
                pending_msg.warning_reason,
                i32::from(pending_msg.is_read),
                item.nonce,
                pending_msg.created_at.to_rfc3339(),
            ],
        )?;

        tx.commit()?;
        Ok(())
    }

    pub fn list_outbox(&self) -> Result<Vec<OutboxItem>, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let mut stmt = conn.prepare(
            "SELECT local_id, peer_id, msg_type, ciphertext, nonce, created_at, retry_count
             FROM outbox_queue
             ORDER BY created_at ASC, local_id ASC",
        )?;

        let rows = stmt.query_map([], |row| {
            Ok((
                row.get::<_, String>(0)?,
                row.get::<_, String>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, String>(3)?,
                row.get::<_, String>(4)?,
                row.get::<_, String>(5)?,
                row.get::<_, i32>(6)?,
            ))
        })?;

        let mut items = Vec::new();
        for row_res in rows {
            let (id_s, peer_s, type_s, ciphertext, nonce, created_s, retry_count) = row_res?;
            let local_id = Uuid::parse_str(&id_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid outbox uuid: {err}")))?;
            let peer_id = Uuid::parse_str(&peer_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid peer uuid: {err}")))?;
            let created_at = DateTime::parse_from_rfc3339(&created_s)
                .map(|dt| dt.with_timezone(&Utc))
                .unwrap_or_else(|_| Utc::now());

            items.push(OutboxItem {
                local_id,
                peer_id,
                msg_type: MessageType::from_db_str(&type_s),
                ciphertext,
                nonce,
                created_at,
                retry_count,
            });
        }

        Ok(items)
    }

    pub fn count_outbox(&self) -> Result<usize, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let cnt: i64 = conn.query_row("SELECT COUNT(*) FROM outbox_queue", [], |r| r.get(0))?;
        Ok(usize::try_from(cnt.max(0)).unwrap_or(0))
    }

    pub fn mark_outbox_dispatched(&self, local_id: Uuid) -> Result<(), LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        conn.execute(
            "DELETE FROM outbox_queue WHERE local_id = ?1",
            params![local_id.to_string()],
        )?;
        Ok(())
    }

    pub fn increment_outbox_retry(&self, local_id: Uuid) -> Result<(), LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        conn.execute(
            "UPDATE outbox_queue SET retry_count = retry_count + 1 WHERE local_id = ?1",
            params![local_id.to_string()],
        )?;
        Ok(())
    }

    /// Removes the temporary `PENDING` local bubble once the authoritative server echo
    /// arrives with the matching E2EE `nonce`. Returns the replaced `local_id` if found.
    pub fn reconcile_pending_by_nonce(&self, nonce: &str) -> Result<Option<Uuid>, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let pending_id_str: Option<String> = conn
            .query_row(
                "SELECT id FROM local_messages WHERE client_nonce = ?1 LIMIT 1",
                params![nonce],
                |row| row.get(0),
            )
            .optional()?;

        let Some(id_str) = pending_id_str else {
            return Ok(None);
        };

        conn.execute(
            "DELETE FROM local_messages WHERE id = ?1",
            params![&id_str],
        )?;
        let _ = conn.execute(
            "DELETE FROM outbox_queue WHERE local_id = ?1",
            params![&id_str],
        );

        Ok(Uuid::parse_str(&id_str).ok())
    }

    pub fn list_messages(
        &self,
        peer_id: Uuid,
        limit: usize,
    ) -> Result<Vec<LocalMessage>, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let limit_i64 = i64::try_from(limit.clamp(1, 500)).unwrap_or(100);

        let mut stmt = conn.prepare(
            "SELECT id, peer_id, sender_id, receiver_id, msg_type,
                    plaintext, is_sensitive, warning_reason, is_read, delivery_status, created_at
             FROM (
                 SELECT id, peer_id, sender_id, receiver_id, msg_type,
                        plaintext, is_sensitive, warning_reason, is_read, delivery_status, created_at
                 FROM local_messages
                 WHERE peer_id = ?1
                 ORDER BY created_at DESC, id DESC
                 LIMIT ?2
             )
             ORDER BY created_at ASC, id ASC",
        )?;

        let rows = stmt.query_map(params![peer_id.to_string(), limit_i64], |row| {
            Ok((
                row.get::<_, String>(0)?,
                row.get::<_, String>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, String>(3)?,
                row.get::<_, String>(4)?,
                row.get::<_, String>(5)?,
                row.get::<_, i32>(6)?,
                row.get::<_, Option<String>>(7)?,
                row.get::<_, i32>(8)?,
                row.get::<_, String>(9)?,
                row.get::<_, String>(10)?,
            ))
        })?;

        let mut messages = Vec::new();
        for row_res in rows {
            let (
                id_s,
                peer_s,
                sender_s,
                receiver_s,
                msg_type_s,
                plaintext,
                is_sensitive,
                warning_reason,
                is_read,
                delivery_status,
                created_s,
            ) = row_res?;

            let id = Uuid::parse_str(&id_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid msg uuid: {err}")))?;
            let peer_uuid = Uuid::parse_str(&peer_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid peer uuid: {err}")))?;
            let sender_id = Uuid::parse_str(&sender_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid sender uuid: {err}")))?;
            let receiver_id = Uuid::parse_str(&receiver_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid receiver uuid: {err}")))?;
            let created_at = DateTime::parse_from_rfc3339(&created_s)
                .map(|dt| dt.with_timezone(&Utc))
                .unwrap_or_else(|_| Utc::now());

            messages.push(LocalMessage {
                id,
                peer_id: peer_uuid,
                sender_id,
                receiver_id,
                msg_type: MessageType::from_db_str(&msg_type_s),
                plaintext,
                is_sensitive: is_sensitive != 0,
                warning_reason,
                is_read: is_read != 0,
                delivery_status,
                created_at,
            });
        }

        Ok(messages)
    }

    pub fn list_conversations(&self) -> Result<Vec<ConversationSummary>, LocalDbError> {
        let conn = self.conn.lock().map_err(|_| LocalDbError::LockPoisoned)?;
        let mut stmt = conn.prepare(
            "SELECT
                 p.user_id, p.username, p.display_name, p.public_key_x25519,
                 p.avatar_url, p.is_online, p.is_verified_real_user, p.last_seen_at,
                 m.msg_type, m.plaintext, m.is_sensitive, m.created_at
             FROM peers p
             LEFT JOIN local_messages m ON m.id = (
                 SELECT lm.id
                 FROM local_messages lm
                 WHERE lm.peer_id = p.user_id
                 ORDER BY lm.created_at DESC, lm.id DESC
                 LIMIT 1
             )
             ORDER BY COALESCE(m.created_at, p.updated_at) DESC",
        )?;

        let rows = stmt.query_map([], |row| {
            Ok((
                row.get::<_, String>(0)?,
                row.get::<_, String>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, String>(3)?,
                row.get::<_, Option<String>>(4)?,
                row.get::<_, i32>(5)?,
                row.get::<_, i32>(6)?,
                row.get::<_, String>(7)?,
                row.get::<_, Option<String>>(8)?,
                row.get::<_, Option<String>>(9)?,
                row.get::<_, Option<i32>>(10)?,
                row.get::<_, Option<String>>(11)?,
            ))
        })?;

        let mut result = Vec::new();
        for row_res in rows {
            let (
                id_s,
                username,
                display_name,
                public_key_x25519,
                avatar_url,
                is_online,
                is_verified_real_user,
                last_seen_s,
                last_type_s,
                last_plaintext,
                last_sensitive,
                last_created_s,
            ) = row_res?;

            let id = Uuid::parse_str(&id_s)
                .map_err(|err| LocalDbError::Corrupted(format!("invalid peer uuid: {err}")))?;
            let last_seen_at = DateTime::parse_from_rfc3339(&last_seen_s)
                .map(|dt| dt.with_timezone(&Utc))
                .unwrap_or_else(|_| Utc::now());

            let last_message_type = last_type_s.as_deref().map(MessageType::from_db_str);
            let last_message_sensitive = last_sensitive.unwrap_or(0) != 0;
            let last_message_preview =
                match (last_message_type, last_plaintext, last_message_sensitive) {
                    (_, _, true) => Some("[Nội dung nhạy cảm]".to_string()),
                    (Some(MessageType::Image), Some(_), false) => Some("[Hình ảnh]".to_string()),
                    (Some(MessageType::Video), Some(_), false) => Some("[Video]".to_string()),
                    (_, Some(text), false) => {
                        let preview: String = text.chars().take(60).collect();
                        Some(preview)
                    }
                    _ => None,
                };

            let last_message_at = last_created_s.and_then(|s| {
                DateTime::parse_from_rfc3339(&s)
                    .ok()
                    .map(|dt| dt.with_timezone(&Utc))
            });

            result.push(ConversationSummary {
                peer: UserContactDto {
                    id,
                    username,
                    display_name,
                    public_key_x25519,
                    avatar_url,
                    is_online: is_online != 0,
                    is_verified_real_user: is_verified_real_user != 0,
                    last_seen_at,
                },
                last_message_preview,
                last_message_type,
                last_message_sensitive,
                last_message_at,
            });
        }

        Ok(result)
    }
}
