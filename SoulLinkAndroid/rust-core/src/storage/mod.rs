pub mod couple_repo;
pub mod feed_repo;
pub mod friends_repo;
pub mod media_cache;
pub mod messages_repo;
pub mod migrations;
pub mod settings_repo;

use std::{fs, path::Path, sync::Mutex};

use rusqlite::Connection;

use crate::error::SoulLinkError;

pub use feed_repo::CachedVideoMetaRecord;
pub use friends_repo::haversine_km;
pub use settings_repo::PendingVideoUploadRow;

const LOCAL_CACHE_DB_FILE: &str = "soullink_local.db";

/// Process-wide SQLite WAL store for offline-first feed, bookmarks, E2EE chat,
/// couple dashboard, settings, story views, and resumable video uploads.
#[derive(Clone)]
pub struct LocalCacheDb {
    pub(crate) conn: std::sync::Arc<Mutex<Connection>>,
}

impl LocalCacheDb {
    pub fn open(data_dir: &Path) -> Result<Self, SoulLinkError> {
        fs::create_dir_all(data_dir).map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to create SQLite data directory: {err}"),
        })?;

        let db_path = data_dir.join(LOCAL_CACHE_DB_FILE);
        let conn = Connection::open(&db_path).map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to open local SQLite DB: {err}"),
        })?;

        migrations::configure_and_migrate(&conn)?;

        Ok(Self {
            conn: std::sync::Arc::new(Mutex::new(conn)),
        })
    }

    pub fn schema_version(&self) -> Result<i32, SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.pragma_query_value(None, "user_version", |row| row.get(0))
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query SQLite user_version: {err}"),
            })
    }

    pub fn journal_mode(&self) -> Result<String, SoulLinkError> {
        let conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.pragma_query_value(None, "journal_mode", |row| row.get(0))
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Failed to query SQLite journal_mode: {err}"),
            })
    }

    /// Xóa toàn bộ dữ liệu cache gắn với tài khoản người dùng khi logout hoặc hết phiên tự động,
    /// giữ lại cấu hình thiết bị (`auth.access_key`, `device.fingerprint`, PIN cục bộ).
    pub fn clear_user_cache_on_logout(&self) -> Result<(), SoulLinkError> {
        let mut conn = self.conn.lock().map_err(|_| SoulLinkError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to start SQLite logout cleanup transaction: {err}"),
        })?;
        tx.execute_batch(
            "DELETE FROM messages;
             DELETE FROM conversations;
             DELETE FROM deleted_message_tombstones;
             DELETE FROM cached_friends;
             DELETE FROM cached_friends_moods;
             DELETE FROM my_location_state;
             DELETE FROM cached_couple_widget;
             DELETE FROM cached_couple_dashboard;
             DELETE FROM cached_feed_posts;
             DELETE FROM cached_video_meta;
             DELETE FROM viewed_stories;
             DELETE FROM notifications_cache;
             DELETE FROM pending_video_uploads;
             DELETE FROM pending_ws_outbox;
             DELETE FROM app_settings
             WHERE key IN ('auth.access_token', 'auth.refresh_token', 'cache.current_mood', 'e2ee.needs_key_backup')
                OR key LIKE 'user_phone_%'
                OR key LIKE 'user_email_%';",
        )
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to clear user cache tables on logout: {err}"),
        })?;
        tx.commit().map_err(|err| SoulLinkError::Storage {
            reason: format!("Failed to commit SQLite logout cleanup: {err}"),
        })?;
        // Best-effort WAL truncate so deleted plaintext/cache pages do not linger on disk.
        let _ = conn.execute_batch("PRAGMA wal_checkpoint(TRUNCATE);");
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{CachedCoupleWidgetRecord, FeedPostRecord, MessageRecord};
    use chrono::Utc;
    use shared_types::FriendLocationDto;
    use uuid::Uuid;

    #[test]
    fn sqlite_wal_mode_and_v2_migration_preserve_existing_data() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_storage_v2_test_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");

        assert_eq!(db.schema_version().expect("version"), migrations::CURRENT_SCHEMA_VERSION);
        assert_eq!(db.journal_mode().expect("journal").to_lowercase(), "wal");

        // Verify new v2 settings, feed/bookmarks, video meta, viewed stories, and resume upload tables
        db.set_app_setting("theme_mode", "DARK")
            .expect("set setting");
        assert_eq!(
            db.get_app_setting("theme_mode").expect("get setting").as_deref(),
            Some("DARK")
        );
        db.remove_app_setting("theme_mode")
            .expect("remove setting");
        assert!(db.get_app_setting("theme_mode").expect("removed").is_none());

        let post = FeedPostRecord {
            id: Uuid::new_v4().to_string(),
            author_id: Uuid::new_v4().to_string(),
            author_username: "minh".to_string(),
            author_display_name: "Minh".to_string(),
            author_avatar_url: None,
            author_is_verified_real_user: true,
            content: "Kỷ niệm Đà Lạt".to_string(),
            image_urls: vec!["/uploads/posts/a.webp".to_string()],
            video_url: Some("/uploads/videos/v1.mp4".to_string()),
            video_thumbnail_url: Some("/uploads/posts/t1.webp".to_string()),
            thumbnail_url: Some("/uploads/posts/t1.webp".to_string()),
            video_thumbnail_media_id: Some("vthumb-1".to_string()),
            media_type: "video".to_string(),
            post_kind: "post".to_string(),
            visibility: "COUPLE".to_string(),
            likes_count: 5,
            comments_count: 2,
            is_liked: true,
            is_bookmarked: true,
            allow_download: true,
            music_id: None,
            has_music: false,
            attached_product_id: None,
            attached_product: None,
            created_at: Utc::now().to_rfc3339(),
        };
        db.replace_feed_bucket("BOOKMARK", std::slice::from_ref(&post))
            .expect("save bookmarks");
        let cached = db.get_feed_bucket("BOOKMARK").expect("read bookmarks");
        assert_eq!(cached.len(), 1);
        assert_eq!(cached[0].id, post.id);
        assert_eq!(cached[0].visibility, "COUPLE");
        assert!(cached[0].is_bookmarked);

        db.mark_story_viewed("story-123").expect("mark story");
        assert_eq!(
            db.list_viewed_story_ids().expect("list viewed"),
            vec!["story-123".to_string()]
        );

        db.upsert_pending_video_upload(&PendingVideoUploadRow {
            resume_key: "content://media/1|10485760".to_string(),
            upload_id: "up-abc".to_string(),
            total_size: 10_485_760,
            chunk_size: 2 * 1024 * 1024,
            total_chunks: 5,
            uploaded_chunks: vec![0, 1],
        })
        .expect("save upload resume");
        let resume = db
            .get_pending_video_upload("content://media/1|10485760")
            .expect("read resume")
            .expect("resume row exists");
        assert_eq!(resume.upload_id, "up-abc");
        assert_eq!(resume.uploaded_chunks, vec![0, 1]);

        let video_meta = db
            .get_cached_video_meta("/uploads/videos/v1.mp4")
            .expect("read video meta")
            .expect("video meta exists");
        assert_eq!(video_meta.thumb_media_id.as_deref(), Some("vthumb-1"));

        let notif = crate::NotificationRecord {
            id: "notif-1".to_string(),
            notification_type: "POST_LIKE".to_string(),
            actor_id: Uuid::new_v4().to_string(),
            actor_username: "lan".to_string(),
            actor_display_name: "Lan".to_string(),
            actor_avatar_url: None,
            actor_is_verified_real_user: true,
            post_id: Some(post.id.clone()),
            comment_id: None,
            reference_id: None,
            preview_text: "đã thích bài viết".to_string(),
            is_read: false,
            created_at: Utc::now().to_rfc3339(),
        };
        db.replace_notifications_cache(std::slice::from_ref(&notif))
            .expect("cache notifications");
        let cached_notifs = db.get_cached_notifications().expect("read notifications");
        assert_eq!(cached_notifs.len(), 1);
        assert_eq!(cached_notifs[0].id, "notif-1");

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn sqlite_cached_friends_area_filter_and_removal() {
        let tmp_dir = std::env::temp_dir().join(format!("soullink_cache_test_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");

        db.upsert_my_location(
            10.7725,
            106.6980,
            "Quận 1, TP.HCM",
            true,
            "2026-11-20T09:00:00Z",
        )
        .expect("upsert my location");

        let friend1 = Uuid::new_v4();
        let friend2 = Uuid::new_v4();
        let now = Utc::now();

        db.sync_friend_locations(
            &[
                FriendLocationDto {
                    friendship_id: Uuid::new_v4(),
                    user_id: friend1,
                    username: "an_nguyen".to_string(),
                    display_name: "An Nguyễn".to_string(),
                    avatar_url: None,
                    relation_type: "friend".to_string(),
                    is_online: true,
                    is_verified_real_user: false,
                    mood_emoji: "☕".to_string(),
                    mood_text: "Cà phê".to_string(),
                    latitude: 10.7769,
                    longitude: 106.7009,
                    city_district: "Phường Bến Nghé, Quận 1, TP.HCM".to_string(),
                    distance_km: Some(0.58),
                    is_sharing_enabled: true,
                    updated_at: now,
                },
                FriendLocationDto {
                    friendship_id: Uuid::new_v4(),
                    user_id: friend2,
                    username: "linh_tran".to_string(),
                    display_name: "Linh Trần".to_string(),
                    avatar_url: None,
                    relation_type: "couple".to_string(),
                    is_online: false,
                    is_verified_real_user: false,
                    mood_emoji: "💕".to_string(),
                    mood_text: "Nhớ".to_string(),
                    latitude: 10.8012,
                    longitude: 106.7145,
                    city_district: "Phường 25, Quận Bình Thạnh, TP.HCM".to_string(),
                    distance_km: Some(3.67),
                    is_sharing_enabled: true,
                    updated_at: now,
                },
            ],
            true,
        )
        .expect("sync friend locations");

        let all = db.query_friends_by_area(None).expect("query all");
        assert_eq!(all.len(), 2);
        assert_eq!(all[0].username, "an_nguyen");

        let q1 = db.query_friends_by_area(Some("Quận 1")).expect("query q1");
        assert_eq!(q1.len(), 1);
        assert_eq!(q1[0].user_id, friend1.to_string());

        db.remove_friend(&friend1.to_string())
            .expect("remove friend1");
        let after_del = db.query_friends_by_area(None).expect("query after delete");
        assert_eq!(after_del.len(), 1);
        assert_eq!(after_del[0].user_id, friend2.to_string());

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn sqlite_cached_couple_widget_offline_recomputes_days_and_milestone() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_widget_cache_test_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");

        let start = (Utc::now() - chrono::Duration::days(105)).to_rfc3339();
        let input = CachedCoupleWidgetRecord {
            is_paired: true,
            couple_status: "ACTIVE".to_string(),
            love_start_date: Some(start),
            love_days_count: 99,
            frozen_days: None,
            my_display_name: "Minh".to_string(),
            partner_name: Some("Lan".to_string()),
            milestone_emoji: Some("🌙".to_string()),
            milestone_title: Some("Trăng Tròn Đầu Tiên".to_string()),
            milestone_days: Some(30),
            next_milestone_days: Some(100),
            updated_at: Utc::now().to_rfc3339(),
        };
        db.upsert_couple_widget(&input).expect("upsert widget");

        let refreshed = db
            .get_couple_widget_recomputed()
            .expect("query widget")
            .expect("present");
        assert!(refreshed.love_days_count >= 105);
        assert_eq!(refreshed.milestone_days, Some(100));
        assert_eq!(refreshed.next_milestone_days, Some(200));

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn sqlite_archived_messages_search_recall_and_local_delete() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_archive_test_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");

        let peer_archived = Uuid::new_v4().to_string();
        let peer_active = Uuid::new_v4().to_string();

        db.upsert_conversation_meta(
            "DIRECT",
            &peer_archived,
            "Minh Anh",
            "@minhanh",
            None,
            None,
            None,
        )
        .expect("meta archived");
        db.upsert_conversation_meta(
            "DIRECT",
            &peer_active,
            "Hoàng Nam",
            "@hoangnam",
            None,
            None,
            None,
        )
        .expect("meta active");

        db.set_conversation_archived("DIRECT", &peer_archived, true, None, None, None, None, None)
            .expect("archive peer");

        let msg_hit = MessageRecord {
            id: "msg-1".to_string(),
            message_type: "TEXT".to_string(),
            sender_id: peer_archived.clone(),
            sender_name: "Minh Anh".to_string(),
            content: "Tối nay đi CÀ PHÊ sữa đá nhé".to_string(),
            reply_to_id: None,
            reply_preview: None,
            reply_to_story_json: None,
            image_media_ids: Vec::new(),
            video_url: None,
            video_thumbnail_media_id: None,
            memory_title: None,
            memory_date: None,
            is_mine: false,
            is_liked: false,
            is_recalled: false,
            sent_at: "2026-11-21T08:00:00Z".to_string(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENT".to_string(),
        };
        let msg_active = MessageRecord {
            id: "msg-2".to_string(),
            message_type: "TEXT".to_string(),
            sender_id: peer_active.clone(),
            sender_name: "Hoàng Nam".to_string(),
            content: "Cà phê ở cuộc trò chuyện chính".to_string(),
            reply_to_id: None,
            reply_preview: None,
            reply_to_story_json: None,
            image_media_ids: Vec::new(),
            video_url: None,
            video_thumbnail_media_id: None,
            memory_title: None,
            memory_date: None,
            is_mine: false,
            is_liked: false,
            is_recalled: false,
            sent_at: "2026-11-21T08:01:00Z".to_string(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENT".to_string(),
        };

        db.upsert_messages("DIRECT", &peer_archived, std::slice::from_ref(&msg_hit))
            .expect("upsert archived msg");
        db.upsert_messages("DIRECT", &peer_active, &[msg_active])
            .expect("upsert active msg");

        let hits = db
            .search_archived_messages("cà phê")
            .expect("search archive");
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].message_id, "msg-1");
        assert_eq!(hits[0].conversation_title, "Minh Anh");

        db.mark_message_recalled("msg-1").expect("recall");
        let hits_after_recall = db
            .search_archived_messages("cà phê")
            .expect("search after recall");
        assert!(hits_after_recall.is_empty());

        db.delete_message_locally("msg-1").expect("delete local");
        let after_del = db
            .get_cached_messages_for_conversation("DIRECT", &peer_archived)
            .expect("get cached");
        assert!(after_del.is_empty());
        let re_upserted = db
            .upsert_messages("DIRECT", &peer_archived, &[msg_hit])
            .expect("re-upsert blocked by tombstone");
        assert!(re_upserted.is_empty());

        let after_clear_other = db
            .get_cached_messages_for_conversation("DIRECT", &peer_active)
            .expect("peer_active untouched");
        assert_eq!(after_clear_other.len(), 1);
        db.clear_conversation_messages("DIRECT", &peer_active)
            .expect("clear peer_active");
        let after_clear = db
            .get_cached_messages_for_conversation("DIRECT", &peer_active)
            .expect("peer_active cleared");
        assert!(after_clear.is_empty());

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn sqlite_upsert_preserves_valid_plaintext_and_recovers_from_raw_ciphertext() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_e2ee_preserve_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");
        let peer_id = Uuid::new_v4().to_string();

        let valid_msg = MessageRecord {
            id: "msg-valid".to_string(),
            message_type: "TEXT".to_string(),
            sender_id: peer_id.clone(),
            sender_name: "Lan".to_string(),
            content: "Nội dung đã giải mã hợp lệ".to_string(),
            reply_to_id: None,
            reply_preview: None,
            reply_to_story_json: None,
            image_media_ids: Vec::new(),
            video_url: None,
            video_thumbnail_media_id: None,
            memory_title: None,
            memory_date: None,
            is_mine: false,
            is_liked: false,
            is_recalled: false,
            sent_at: "2026-11-29T01:00:00Z".to_string(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENT".to_string(),
        };

        db.upsert_messages_with_raw(
            "DIRECT",
            &peer_id,
            &[(
                valid_msg.clone(),
                Some(messages_repo::RawCiphertextMeta {
                    raw_ciphertext: Some("ct1".to_string()),
                    raw_nonce: Some("n1".to_string()),
                    raw_sender_pub_key: Some("pk1".to_string()),
                }),
            )],
        )
        .expect("insert valid msg");

        // Now simulate a failed re-sync returning LEGACY_E2EE_UNDECRYPTABLE_TEXT
        let undecryptable_overwrite = MessageRecord {
            content: crate::domain::chat::LEGACY_E2EE_UNDECRYPTABLE_TEXT.to_string(),
            decrypt_error: Some("LEGACY_E2EE_UNDECRYPTABLE".to_string()),
            delivery_status: "READ".to_string(),
            ..valid_msg.clone()
        };

        let visible = db
            .upsert_messages_with_raw(
                "DIRECT",
                &peer_id,
                &[(undecryptable_overwrite, None)],
            )
            .expect("upsert undecryptable over valid");

        assert_eq!(visible.len(), 1);
        assert_eq!(visible[0].content, "Nội dung đã giải mã hợp lệ");
        assert!(visible[0].decrypt_error.is_none());
        assert_eq!(visible[0].delivery_status, "READ");

        // Insert a locked message with raw_ciphertext and verify list + recovery
        let locked_msg = MessageRecord {
            id: "msg-locked".to_string(),
            content: crate::domain::chat::LEGACY_E2EE_UNDECRYPTABLE_TEXT.to_string(),
            decrypt_error: Some("LEGACY_E2EE_UNDECRYPTABLE".to_string()),
            ..valid_msg.clone()
        };
        db.upsert_messages_with_raw(
            "DIRECT",
            &peer_id,
            &[(
                locked_msg,
                Some(messages_repo::RawCiphertextMeta {
                    raw_ciphertext: Some("ct-locked".to_string()),
                    raw_nonce: Some("nonce-locked".to_string()),
                    raw_sender_pub_key: Some("pk-peer".to_string()),
                }),
            )],
        )
        .expect("insert locked");

        let locked_rows = db.list_undecryptable_messages().expect("list locked");
        assert_eq!(locked_rows.len(), 1);
        assert_eq!(locked_rows[0].id, "msg-locked");
        assert_eq!(locked_rows[0].raw_ciphertext, "ct-locked");

        let recovered_msg = MessageRecord {
            id: "msg-locked".to_string(),
            content: "Đã giải mã thành công sau Key Backup".to_string(),
            decrypt_error: None,
            ..valid_msg
        };
        db.mark_message_redecrypted(&recovered_msg)
            .expect("mark redecrypted");
        assert!(db.list_undecryptable_messages().expect("after recover").is_empty());

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn clear_user_cache_on_logout_wipes_moods_backup_flag_and_contact_metadata() {
        let tmp_dir =
            std::env::temp_dir().join(format!("soullink_logout_cleanup_{}", Uuid::new_v4()));
        let db = LocalCacheDb::open(&tmp_dir).expect("open local sqlite");

        db.set_app_setting("auth.access_key", "SL-DEVICE-KEEP")
            .expect("keep access key");
        db.set_app_setting("device.fingerprint", "fp-keep")
            .expect("keep fp");
        db.set_app_setting("auth.access_token", "tok")
            .expect("set access");
        db.set_app_setting("auth.refresh_token", "ref")
            .expect("set refresh");
        db.set_app_setting("e2ee.needs_key_backup", "1")
            .expect("set backup flag");
        db.set_app_setting("user_phone_u1", "0901234567")
            .expect("set phone");
        db.set_app_setting("user_email_u1", "a@b.com")
            .expect("set email");

        db.replace_friends_moods(&[crate::FriendMoodStatusRecord {
            user_id: Uuid::new_v4().to_string(),
            username: "lan".to_string(),
            display_name: "Lan".to_string(),
            avatar_url: None,
            emoji: "😊".to_string(),
            status_text: "Vui".to_string(),
            updated_at: Some(Utc::now().to_rfc3339()),
            is_couple: true,
            is_online: true,
        }])
        .expect("seed friend moods");
        assert_eq!(db.get_cached_friends_moods().expect("moods").len(), 1);

        db.clear_user_cache_on_logout().expect("logout cleanup");

        assert!(db.get_cached_friends_moods().expect("moods cleared").is_empty());
        assert!(db.get_app_setting("auth.access_token").expect("get").is_none());
        assert!(db.get_app_setting("auth.refresh_token").expect("get").is_none());
        assert!(db.get_app_setting("e2ee.needs_key_backup").expect("get").is_none());
        assert!(db.get_app_setting("user_phone_u1").expect("get").is_none());
        assert!(db.get_app_setting("user_email_u1").expect("get").is_none());
        assert_eq!(
            db.get_app_setting("auth.access_key").expect("get").as_deref(),
            Some("SL-DEVICE-KEEP")
        );
        assert_eq!(
            db.get_app_setting("device.fingerprint").expect("get").as_deref(),
            Some("fp-keep")
        );

        let _ = fs::remove_dir_all(&tmp_dir);
    }
}
