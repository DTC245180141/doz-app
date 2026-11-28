use chrono::Utc;
use rusqlite::{OptionalExtension, params};
use shared_types::ConversationArchiveDto;

use crate::{
    ArchivedConversationRecord, ArchivedMessageSearchHitRecord, MessageRecord, error::AppError,
    storage::LocalCacheDb,
};

impl LocalCacheDb {
    pub fn make_conv_id(conv_type: &str, target_id: &str) -> String {
        format!(
            "{}:{}",
            conv_type.trim().to_uppercase(),
            target_id.trim().to_lowercase()
        )
    }

    #[allow(clippy::too_many_arguments)]
    pub fn upsert_conversation_meta(
        &self,
        conv_type: &str,
        target_id: &str,
        title: &str,
        subtitle: &str,
        avatar_url: Option<&str>,
        last_message_preview: Option<&str>,
        last_message_at: Option<&str>,
    ) -> Result<(), AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        if norm_target.is_empty() {
            return Ok(());
        }
        let conv_id = Self::make_conv_id(&norm_type, &norm_target);
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO conversations (
                 conv_id, conv_type, target_id, title, subtitle, avatar_url,
                 is_archived, archived_at, last_message_preview, last_message_at, updated_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, NULL, ?7, ?8, ?9)
             ON CONFLICT(conv_id) DO UPDATE SET
                 title = CASE WHEN excluded.title <> '' THEN excluded.title ELSE conversations.title END,
                 subtitle = CASE WHEN excluded.subtitle <> '' THEN excluded.subtitle ELSE conversations.subtitle END,
                 avatar_url = COALESCE(excluded.avatar_url, conversations.avatar_url),
                 last_message_preview = COALESCE(excluded.last_message_preview, conversations.last_message_preview),
                 last_message_at = COALESCE(excluded.last_message_at, conversations.last_message_at),
                 updated_at = excluded.updated_at",
            params![
                conv_id,
                norm_type,
                norm_target,
                title.trim(),
                subtitle.trim(),
                avatar_url,
                last_message_preview,
                last_message_at,
                now,
            ],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to upsert conversation meta: {err}"),
        })?;
        Ok(())
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_conversation_archived(
        &self,
        conv_type: &str,
        target_id: &str,
        is_archived: bool,
        archived_at: Option<&str>,
        title: Option<&str>,
        subtitle: Option<&str>,
        avatar_url: Option<&str>,
        last_message_preview: Option<&str>,
    ) -> Result<(), AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let conv_id = Self::make_conv_id(&norm_type, &norm_target);
        let now = Utc::now().to_rfc3339();
        let effective_archived_at = if is_archived {
            Some(archived_at.unwrap_or(&now).to_string())
        } else {
            None
        };
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO conversations (
                 conv_id, conv_type, target_id, title, subtitle, avatar_url,
                 is_archived, archived_at, last_message_preview, last_message_at, updated_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, NULL, ?10)
             ON CONFLICT(conv_id) DO UPDATE SET
                 title = CASE WHEN excluded.title <> '' THEN excluded.title ELSE conversations.title END,
                 subtitle = CASE WHEN excluded.subtitle <> '' THEN excluded.subtitle ELSE conversations.subtitle END,
                 avatar_url = COALESCE(excluded.avatar_url, conversations.avatar_url),
                 last_message_preview = COALESCE(excluded.last_message_preview, conversations.last_message_preview),
                 is_archived = excluded.is_archived,
                 archived_at = COALESCE(excluded.archived_at, conversations.archived_at),
                 updated_at = excluded.updated_at",
            params![
                conv_id,
                norm_type,
                norm_target,
                title.unwrap_or("").trim(),
                subtitle.unwrap_or("").trim(),
                avatar_url,
                i32::from(is_archived),
                effective_archived_at,
                last_message_preview,
                now,
            ],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update conversation archive state: {err}"),
        })?;
        Ok(())
    }

    pub fn sync_archived_conversations(
        &self,
        server_archives: &[ConversationArchiveDto],
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        let now = Utc::now().to_rfc3339();

        tx.execute("UPDATE conversations SET is_archived = 0", [])
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to reset archived flags: {err}"),
            })?;

        for item in server_archives {
            if !item.is_archived {
                continue;
            }
            let conv_type = item.conversation_type.as_db_str();
            let target_id = item.target_id.to_string();
            let conv_id = Self::make_conv_id(conv_type, &target_id);
            let archived_at = item.archived_at.to_rfc3339();

            tx.execute(
                "INSERT INTO conversations (
                     conv_id, conv_type, target_id, title, subtitle, avatar_url,
                     is_archived, archived_at, last_message_preview, last_message_at, updated_at
                 ) VALUES (?1, ?2, ?3, '', '', NULL, 1, ?4, NULL, NULL, ?5)
                 ON CONFLICT(conv_id) DO UPDATE SET
                     is_archived = 1,
                     archived_at = excluded.archived_at,
                     updated_at = excluded.updated_at",
                params![conv_id, conv_type, target_id, archived_at, now],
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to sync archived conversation: {err}"),
            })?;
        }

        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit archived conversations sync: {err}"),
        })?;
        drop(conn);
        self.list_archived_conversations()
    }

    pub fn list_archived_conversations(&self) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT c.conv_type, c.target_id, c.title, c.subtitle, c.avatar_url,
                        c.last_message_preview, COALESCE(c.archived_at, c.updated_at) AS archived_at,
                        cf.display_name AS friend_name, cf.username AS friend_username, cf.avatar_url AS friend_avatar
                 FROM conversations c
                 LEFT JOIN cached_friends cf
                   ON c.conv_type = 'DIRECT' AND LOWER(cf.user_id) = LOWER(c.target_id)
                 WHERE c.is_archived = 1
                 ORDER BY COALESCE(c.archived_at, c.updated_at) DESC",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare archived conversations query: {err}"),
            })?;

        let rows = stmt
            .query_map([], |row| {
                let stored_title: String = row.get(2)?;
                let friend_name: Option<String> = row.get(7)?;
                let friend_username: Option<String> = row.get(8)?;
                let stored_subtitle: String = row.get(3)?;
                let stored_avatar: Option<String> = row.get(4)?;
                let friend_avatar: Option<String> = row.get(9)?;

                let title = if !stored_title.trim().is_empty() {
                    stored_title
                } else {
                    friend_name.unwrap_or_else(|| "Cuộc trò chuyện".to_string())
                };
                let subtitle = if !stored_subtitle.trim().is_empty() {
                    stored_subtitle
                } else {
                    friend_username
                        .map(|u| format!("@{u}"))
                        .unwrap_or_default()
                };

                Ok(ArchivedConversationRecord {
                    conversation_type: row.get(0)?,
                    target_id: row.get(1)?,
                    title,
                    subtitle,
                    avatar_url: stored_avatar.or(friend_avatar),
                    last_message_preview: row.get(5)?,
                    archived_at: row.get(6)?,
                })
            })
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query archived conversations: {err}"),
            })?;

        let mut items = Vec::new();
        for r in rows {
            items.push(r.map_err(|err| AppError::Storage {
                reason: format!("Failed to read archived conversation row: {err}"),
            })?);
        }
        Ok(items)
    }

    pub fn upsert_messages(
        &self,
        conv_type: &str,
        target_id: &str,
        messages: &[MessageRecord],
    ) -> Result<Vec<MessageRecord>, AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let conv_id = Self::make_conv_id(&norm_type, &norm_target);
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;

        let mut visible = Vec::with_capacity(messages.len());
        for m in messages {
            let is_tombstoned: bool = tx
                .query_row(
                    "SELECT 1 FROM deleted_message_tombstones WHERE message_id = ?1 LIMIT 1",
                    params![m.id],
                    |_| Ok(true),
                )
                .optional()
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to check message tombstone: {err}"),
                })?
                .unwrap_or(false);

            if is_tombstoned {
                continue;
            }

            let images_json =
                serde_json::to_string(&m.image_media_ids).unwrap_or_else(|_| "[]".to_string());
            let content_lower = if m.is_recalled {
                String::new()
            } else {
                m.content.to_lowercase()
            };

            let delivery_status = match m.delivery_status.trim().to_uppercase().as_str() {
                "SENDING" => "SENDING",
                "DELIVERED" => "DELIVERED",
                "READ" => "READ",
                _ => "SENT",
            };
            let is_undecryptable = !m.is_recalled
                && (m.decrypt_error.is_some()
                    || m.content == crate::domain::chat::LEGACY_E2EE_UNDECRYPTABLE_TEXT);

            tx.execute(
                "INSERT INTO messages (
                     id, conv_id, conv_type, target_id, message_type, sender_id, sender_name,
                     content, content_lower, reply_to_id, reply_preview, reply_to_story_json,
                     image_media_ids_json, video_url, video_thumbnail_media_id, is_mine, is_liked,
                     is_recalled, is_encrypted, sent_at, created_at_iso, delivery_status,
                     is_undecryptable
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23)
                 ON CONFLICT(id) DO UPDATE SET
                     message_type = excluded.message_type,
                     sender_name = CASE WHEN excluded.sender_name <> '' THEN excluded.sender_name ELSE messages.sender_name END,
                     content = CASE WHEN excluded.is_recalled = 1 THEN 'Tin nhắn đã bị thu hồi' ELSE excluded.content END,
                     content_lower = CASE WHEN excluded.is_recalled = 1 THEN '' ELSE excluded.content_lower END,
                     reply_to_id = CASE WHEN excluded.is_recalled = 1 THEN NULL ELSE excluded.reply_to_id END,
                     reply_preview = CASE WHEN excluded.is_recalled = 1 THEN NULL ELSE excluded.reply_preview END,
                     reply_to_story_json = CASE WHEN excluded.is_recalled = 1 THEN NULL ELSE COALESCE(excluded.reply_to_story_json, messages.reply_to_story_json) END,
                     image_media_ids_json = CASE WHEN excluded.is_recalled = 1 THEN '[]' ELSE excluded.image_media_ids_json END,
                     video_url = CASE WHEN excluded.is_recalled = 1 THEN NULL ELSE excluded.video_url END,
                     video_thumbnail_media_id = CASE WHEN excluded.is_recalled = 1 THEN NULL ELSE excluded.video_thumbnail_media_id END,
                     is_recalled = CASE WHEN excluded.is_recalled = 1 THEN 1 ELSE messages.is_recalled END,
                     sent_at = excluded.sent_at,
                     is_undecryptable = CASE
                         WHEN excluded.is_recalled = 1 THEN 0
                         ELSE MAX(COALESCE(messages.is_undecryptable, 0), excluded.is_undecryptable)
                     END,
                     delivery_status = CASE
                         WHEN messages.delivery_status = 'READ' OR excluded.delivery_status = 'READ' THEN 'READ'
                         WHEN messages.delivery_status = 'DELIVERED' OR excluded.delivery_status = 'DELIVERED' THEN 'DELIVERED'
                         WHEN messages.delivery_status = 'SENT' OR excluded.delivery_status = 'SENT' THEN 'SENT'
                         ELSE 'SENDING'
                     END",
                params![
                    m.id,
                    conv_id,
                    norm_type,
                    norm_target,
                    m.message_type,
                    m.sender_id,
                    m.sender_name,
                    m.content,
                    content_lower,
                    m.reply_to_id,
                    m.reply_preview,
                    m.reply_to_story_json,
                    images_json,
                    m.video_url,
                    m.video_thumbnail_media_id,
                    i32::from(m.is_mine),
                    i32::from(m.is_liked),
                    i32::from(m.is_recalled),
                    i32::from(m.is_encrypted),
                    m.sent_at,
                    m.sent_at,
                    delivery_status,
                    i32::from(is_undecryptable),
                ],
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to cache message locally: {err}"),
            })?;
            visible.push(m.clone());
        }

        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit cached messages: {err}"),
        })?;
        Ok(visible)
    }

    pub fn get_undecryptable_message_ids(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<std::collections::HashSet<String>, AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT id FROM messages WHERE conv_id = ?1 AND COALESCE(is_undecryptable, 0) = 1",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare undecryptable ids query: {err}"),
            })?;
        let rows = stmt
            .query_map(params![conv_id], |row| row.get::<_, String>(0))
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query undecryptable ids: {err}"),
            })?;
        let mut ids = std::collections::HashSet::new();
        for r in rows {
            if let Ok(id) = r {
                ids.insert(id);
            }
        }
        Ok(ids)
    }

    pub fn get_cached_messages_for_conversation(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<Vec<MessageRecord>, AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT m.id, m.message_type, m.sender_id, m.sender_name, m.content,
                        m.reply_to_id, m.reply_preview, m.image_media_ids_json,
                        m.video_url, m.video_thumbnail_media_id, m.is_mine, m.is_liked,
                        m.is_recalled, m.sent_at, m.is_encrypted,
                        COALESCE(m.delivery_status, 'SENT') AS delivery_status,
                        m.reply_to_story_json,
                        COALESCE(m.is_undecryptable, 0) AS is_undecryptable
                 FROM messages m
                 WHERE m.conv_id = ?1
                   AND NOT EXISTS (
                       SELECT 1 FROM deleted_message_tombstones t WHERE t.message_id = m.id
                   )
                 ORDER BY m.created_at_iso DESC, m.rowid DESC
                 LIMIT 100",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare local messages query: {err}"),
            })?;

        let rows = stmt
            .query_map(params![conv_id], Self::decode_message_row)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query local messages: {err}"),
            })?;

        let mut items = Vec::new();
        for r in rows {
            items.push(r.map_err(|err| AppError::Storage {
                reason: format!("Failed to decode cached message row: {err}"),
            })?);
        }
        Ok(items)
    }

    pub fn get_all_cached_messages(&self) -> Result<Vec<MessageRecord>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT m.id, m.message_type, m.sender_id, m.sender_name, m.content,
                        m.reply_to_id, m.reply_preview, m.image_media_ids_json,
                        m.video_url, m.video_thumbnail_media_id, m.is_mine, m.is_liked,
                        m.is_recalled, m.sent_at, m.is_encrypted,
                        COALESCE(m.delivery_status, 'SENT') AS delivery_status,
                        m.reply_to_story_json,
                        COALESCE(m.is_undecryptable, 0) AS is_undecryptable
                 FROM messages m
                 WHERE NOT EXISTS (
                     SELECT 1 FROM deleted_message_tombstones t WHERE t.message_id = m.id
                 )
                 ORDER BY m.created_at_iso DESC, m.rowid DESC
                 LIMIT 200",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare cached messages query: {err}"),
            })?;

        let rows = stmt
            .query_map([], Self::decode_message_row)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query all cached messages: {err}"),
            })?;

        let mut items = Vec::new();
        for r in rows {
            items.push(r.map_err(|err| AppError::Storage {
                reason: format!("Failed to decode cached message row: {err}"),
            })?);
        }
        Ok(items)
    }

    fn decode_message_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<MessageRecord> {
        let imgs_raw: String = row.get(7)?;
        let image_media_ids: Vec<String> = serde_json::from_str(&imgs_raw).unwrap_or_default();
        let is_mine: i32 = row.get(10)?;
        let is_liked: i32 = row.get(11)?;
        let is_recalled: i32 = row.get(12)?;
        let is_encrypted: i32 = row.get(14)?;
        let delivery_status: String = row.get(15)?;
        let reply_to_story_json: Option<String> = row.get(16)?;
        let is_undecryptable: i32 = row.get(17).unwrap_or(0);
        let recalled = is_recalled != 0;
        let locked_legacy = !recalled && is_undecryptable != 0;

        Ok(MessageRecord {
            id: row.get(0)?,
            message_type: row.get(1)?,
            sender_id: row.get(2)?,
            sender_name: row.get(3)?,
            content: if locked_legacy {
                crate::domain::chat::LEGACY_E2EE_UNDECRYPTABLE_TEXT.to_string()
            } else {
                row.get(4)?
            },
            reply_to_id: row.get(5)?,
            reply_preview: row.get(6)?,
            reply_to_story_json,
            image_media_ids,
            video_url: row.get(8)?,
            video_thumbnail_media_id: row.get(9)?,
            memory_title: None,
            memory_date: None,
            is_mine: is_mine != 0,
            is_liked: is_liked != 0,
            is_recalled: recalled,
            sent_at: row.get(13)?,
            is_encrypted: is_encrypted != 0,
            decrypt_error: if locked_legacy {
                Some("LEGACY_E2EE_UNDECRYPTABLE".to_string())
            } else {
                None
            },
            delivery_status,
        })
    }

    pub fn delete_message_locally(&self, message_id: &str) -> Result<(), AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(());
        }
        let now = Utc::now().to_rfc3339();
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        tx.execute("DELETE FROM messages WHERE id = ?1", params![clean_id])
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to delete message locally: {err}"),
            })?;
        tx.execute(
            "INSERT INTO deleted_message_tombstones (message_id, deleted_at)
             VALUES (?1, ?2)
             ON CONFLICT(message_id) DO NOTHING",
            params![clean_id, now],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to record local deletion tombstone: {err}"),
        })?;
        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit local message deletion: {err}"),
        })?;
        Ok(())
    }

    pub fn clear_conversation_messages(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<(), AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        tx.execute("DELETE FROM messages WHERE conv_id = ?1", params![conv_id])
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to clear local conversation messages: {err}"),
            })?;
        tx.execute(
            "UPDATE conversations SET last_message_preview = '', last_message_at = NULL WHERE conv_id = ?1",
            params![conv_id],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to clear conversation preview: {err}"),
        })?;
        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit conversation clear: {err}"),
        })?;
        Ok(())
    }

    pub fn mark_messages_delivered(
        &self,
        conv_type: &str,
        target_id: &str,
        message_id: Option<&str>,
    ) -> Result<(), AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        if let Some(mid) = message_id.map(str::trim).filter(|s| !s.is_empty()) {
            conn.execute(
                "UPDATE messages
                 SET delivery_status = 'DELIVERED'
                 WHERE conv_id = ?1
                   AND id = ?2
                   AND is_mine = 1
                   AND delivery_status IN ('SENDING', 'SENT')",
                params![conv_id, mid],
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to mark message delivered: {err}"),
            })?;
        } else {
            conn.execute(
                "UPDATE messages
                 SET delivery_status = 'DELIVERED'
                 WHERE conv_id = ?1
                   AND is_mine = 1
                   AND delivery_status IN ('SENDING', 'SENT')",
                params![conv_id],
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to mark messages delivered: {err}"),
            })?;
        }
        Ok(())
    }

    pub fn mark_outgoing_messages_read(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<(), AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "UPDATE messages
             SET delivery_status = 'READ'
             WHERE conv_id = ?1
               AND is_mine = 1
               AND delivery_status <> 'READ'",
            params![conv_id],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to mark outgoing messages read: {err}"),
        })?;
        Ok(())
    }

    pub fn mark_message_recalled(&self, message_id: &str) -> Result<(), AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(());
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "UPDATE messages
             SET is_recalled = 1,
                 content = 'Tin nhắn đã bị thu hồi',
                 content_lower = '',
                 reply_to_id = NULL,
                 reply_preview = NULL,
                 reply_to_story_json = NULL,
                 image_media_ids_json = '[]',
                 video_url = NULL,
                 video_thumbnail_media_id = NULL
             WHERE id = ?1",
            params![clean_id],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to mark message recalled locally: {err}"),
        })?;
        Ok(())
    }

    pub fn search_archived_messages(
        &self,
        query: &str,
    ) -> Result<Vec<ArchivedMessageSearchHitRecord>, AppError> {
        let trimmed = query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let escaped = trimmed
            .to_lowercase()
            .replace('\\', "\\\\")
            .replace('%', "\\%")
            .replace('_', "\\_");
        let pattern = format!("%{escaped}%");

        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT m.id, m.conv_type, m.target_id,
                        COALESCE(NULLIF(c.title, ''), NULLIF(cf.display_name, ''), NULLIF(m.sender_name, ''), 'Cuộc trò chuyện') AS conv_title,
                        COALESCE(c.avatar_url, cf.avatar_url) AS avatar_url,
                        m.sender_id, m.sender_name, m.content, m.message_type, m.sent_at, m.created_at_iso
                 FROM messages m
                 INNER JOIN conversations c ON c.conv_id = m.conv_id
                 LEFT JOIN cached_friends cf ON c.conv_type = 'DIRECT' AND LOWER(cf.user_id) = LOWER(c.target_id)
                 WHERE c.is_archived = 1
                   AND m.is_recalled = 0
                   AND m.content <> ''
                   AND m.content_lower LIKE ?1 ESCAPE '\\'
                   AND NOT EXISTS (
                       SELECT 1 FROM deleted_message_tombstones t WHERE t.message_id = m.id
                   )
                 ORDER BY m.created_at_iso DESC, m.rowid DESC
                 LIMIT 80",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare archived message search: {err}"),
            })?;

        let rows = stmt
            .query_map(params![pattern], |row| {
                Ok(ArchivedMessageSearchHitRecord {
                    message_id: row.get(0)?,
                    conversation_type: row.get(1)?,
                    target_id: row.get(2)?,
                    conversation_title: row.get(3)?,
                    avatar_url: row.get(4)?,
                    sender_id: row.get(5)?,
                    sender_name: row.get(6)?,
                    content: row.get(7)?,
                    message_type: row.get(8)?,
                    sent_at: row.get(9)?,
                    created_at_iso: row.get(10)?,
                })
            })
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to search archived messages: {err}"),
            })?;

        let mut hits = Vec::new();
        for r in rows {
            hits.push(r.map_err(|err| AppError::Storage {
                reason: format!("Failed to decode archived search hit: {err}"),
            })?);
        }
        Ok(hits)
    }

    pub fn is_conversation_archived(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<bool, AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let archived: Option<i32> = conn
            .query_row(
                "SELECT is_archived FROM conversations WHERE conv_id = ?1 LIMIT 1",
                params![conv_id],
                |row| row.get(0),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to check conversation archive flag: {err}"),
            })?;
        Ok(archived.unwrap_or(0) != 0)
    }

    pub fn get_conversation_preview(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<(Option<String>, Option<String>), AppError> {
        let conv_id = Self::make_conv_id(conv_type, target_id);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let row: Option<(Option<String>, Option<String>)> = conn
            .query_row(
                "SELECT last_message_preview, last_message_at FROM conversations WHERE conv_id = ?1 LIMIT 1",
                params![conv_id],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query conversation preview: {err}"),
            })?;
        Ok(row.unwrap_or((None, None)))
    }

    pub fn update_conversation_preview(
        &self,
        conv_type: &str,
        target_id: &str,
        preview: &str,
        last_message_at: Option<&str>,
    ) -> Result<(), AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        if norm_target.is_empty() {
            return Ok(());
        }
        let conv_id = Self::make_conv_id(&norm_type, &norm_target);
        let now = Utc::now().to_rfc3339();
        let effective_at = last_message_at.unwrap_or(&now);
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO conversations (
                 conv_id, conv_type, target_id, title, subtitle, avatar_url,
                 is_archived, archived_at, last_message_preview, last_message_at, updated_at
             ) VALUES (?1, ?2, ?3, '', '', NULL, 0, NULL, ?4, ?5, ?6)
             ON CONFLICT(conv_id) DO UPDATE SET
                 last_message_preview = excluded.last_message_preview,
                 last_message_at = excluded.last_message_at,
                 updated_at = excluded.updated_at",
            params![conv_id, norm_type, norm_target, preview, effective_at, now],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update conversation preview: {err}"),
        })?;
        Ok(())
    }

    pub fn find_message_conversation(
        &self,
        message_id: &str,
    ) -> Result<Option<(String, String)>, AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(None);
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.query_row(
            "SELECT conv_type, target_id FROM messages WHERE id = ?1 LIMIT 1",
            params![clean_id],
            |row| Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?)),
        )
        .optional()
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to locate message conversation: {err}"),
        })
    }

    pub fn toggle_message_like(
        &self,
        message_id: &str,
    ) -> Result<Option<(String, String, bool)>, AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(None);
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let found: Option<(String, String, i32)> = conn
            .query_row(
                "SELECT conv_type, target_id, is_liked FROM messages WHERE id = ?1 LIMIT 1",
                params![clean_id],
                |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read message like state: {err}"),
            })?;

        let Some((conv_type, target_id, current_liked)) = found else {
            return Ok(None);
        };
        let next_liked = current_liked == 0;
        conn.execute(
            "UPDATE messages SET is_liked = ?1 WHERE id = ?2",
            params![i32::from(next_liked), clean_id],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to toggle message like state: {err}"),
        })?;
        Ok(Some((conv_type, target_id, next_liked)))
    }

    pub fn set_message_like_state(
        &self,
        message_id: &str,
        is_liked: bool,
    ) -> Result<Option<(String, String)>, AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(None);
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let found: Option<(String, String)> = conn
            .query_row(
                "SELECT conv_type, target_id FROM messages WHERE LOWER(id) = LOWER(?1) LIMIT 1",
                params![clean_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to find message for reaction update: {err}"),
            })?;

        conn.execute(
            "UPDATE messages SET is_liked = ?1 WHERE LOWER(id) = LOWER(?2)",
            params![i32::from(is_liked), clean_id],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update message reaction state: {err}"),
        })?;

        Ok(found)
    }
}
