use rusqlite::Connection;

use crate::error::AppError;

pub const CURRENT_SCHEMA_VERSION: i32 = 9;

/// Applies WAL pragmas and idempotent `PRAGMA user_version` schema migrations.
pub fn configure_and_migrate(conn: &Connection) -> Result<(), AppError> {
    conn.execute_batch(
        "PRAGMA journal_mode = WAL;
         PRAGMA synchronous = NORMAL;
         PRAGMA foreign_keys = ON;
         PRAGMA temp_store = MEMORY;
         PRAGMA cache_size = -8000;
         PRAGMA busy_timeout = 5000;",
    )
    .map_err(|err| AppError::Storage {
        reason: format!("Failed to apply SQLite WAL pragmas: {err}"),
    })?;

    let current_version: i32 = conn
        .pragma_query_value(None, "user_version", |row| row.get(0))
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to read SQLite user_version: {err}"),
        })?;

    if current_version < 1 {
        migrate_to_v1(conn)?;
        conn.pragma_update(None, "user_version", 1)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=1: {err}"),
            })?;
    }

    if current_version < 2 {
        migrate_to_v2(conn)?;
        conn.pragma_update(None, "user_version", 2)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=2: {err}"),
            })?;
    }

    if current_version < 3 {
        migrate_to_v3(conn)?;
        conn.pragma_update(None, "user_version", 3)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=3: {err}"),
            })?;
    }

    if current_version < 4 {
        migrate_to_v4(conn)?;
        conn.pragma_update(None, "user_version", 4)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=4: {err}"),
            })?;
    }

    if current_version < 5 {
        migrate_to_v5(conn)?;
        conn.pragma_update(None, "user_version", 5)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=5: {err}"),
            })?;
    }

    if current_version < 6 {
        migrate_to_v6(conn)?;
        conn.pragma_update(None, "user_version", 6)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=6: {err}"),
            })?;
    }

    if current_version < 7 {
        migrate_to_v7(conn)?;
        conn.pragma_update(None, "user_version", 7)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=7: {err}"),
            })?;
    }

    if current_version < 8 {
        migrate_to_v8(conn)?;
        conn.pragma_update(None, "user_version", 8)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=8: {err}"),
            })?;
    }

    if current_version < 9 {
        migrate_to_v9(conn)?;
        conn.pragma_update(None, "user_version", CURRENT_SCHEMA_VERSION)
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to set SQLite user_version=9: {err}"),
            })?;
    }

    Ok(())
}

fn migrate_to_v1(conn: &Connection) -> Result<(), AppError> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS cached_friends (
             user_id               TEXT PRIMARY KEY,
             friendship_id         TEXT NOT NULL DEFAULT '',
             username              TEXT NOT NULL,
             display_name          TEXT NOT NULL,
             public_key_x25519     TEXT NOT NULL DEFAULT '',
             avatar_url            TEXT NULL,
             bio                   TEXT NOT NULL DEFAULT '',
             relation_type         TEXT NOT NULL DEFAULT 'friend',
             is_online             INTEGER NOT NULL DEFAULT 0,
             is_verified_real_user INTEGER NOT NULL DEFAULT 0,
             mood_emoji            TEXT NOT NULL DEFAULT '',
             mood_text             TEXT NOT NULL DEFAULT '',
             latitude              REAL NULL,
             longitude             REAL NULL,
             city_district         TEXT NOT NULL DEFAULT '',
             distance_km           REAL NULL,
             is_sharing_enabled    INTEGER NOT NULL DEFAULT 0,
             location_updated_at   TEXT NULL,
             last_seen_at          TEXT NOT NULL DEFAULT '',
             cached_at             TEXT NOT NULL
         );

         CREATE INDEX IF NOT EXISTS idx_cached_friends_area
             ON cached_friends (city_district, is_sharing_enabled);

         CREATE TABLE IF NOT EXISTS my_location_state (
             id                 INTEGER PRIMARY KEY CHECK (id = 1),
             latitude           REAL NOT NULL,
             longitude          REAL NOT NULL,
             city_district      TEXT NOT NULL DEFAULT '',
             is_sharing_enabled INTEGER NOT NULL DEFAULT 1,
             updated_at         TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS cached_couple_widget (
             id                  INTEGER PRIMARY KEY CHECK (id = 1),
             is_paired           INTEGER NOT NULL DEFAULT 0,
             couple_status       TEXT NOT NULL DEFAULT 'NONE',
             love_start_date     TEXT NULL,
             love_days_count     INTEGER NOT NULL DEFAULT 0,
             frozen_days         INTEGER NULL,
             my_display_name     TEXT NOT NULL DEFAULT '',
             partner_name        TEXT NULL,
             milestone_emoji     TEXT NULL,
             milestone_title     TEXT NULL,
             milestone_days      INTEGER NULL,
             next_milestone_days INTEGER NULL,
             updated_at          TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS conversations (
             conv_id              TEXT PRIMARY KEY,
             conv_type            TEXT NOT NULL,
             target_id            TEXT NOT NULL,
             title                TEXT NOT NULL DEFAULT '',
             subtitle             TEXT NOT NULL DEFAULT '',
             avatar_url           TEXT NULL,
             is_archived          INTEGER NOT NULL DEFAULT 0,
             archived_at          TEXT NULL,
             last_message_preview TEXT NULL,
             last_message_at      TEXT NULL,
             updated_at           TEXT NOT NULL
         );

         CREATE INDEX IF NOT EXISTS idx_conversations_archived
             ON conversations (is_archived, archived_at DESC);

         CREATE TABLE IF NOT EXISTS messages (
             id                       TEXT PRIMARY KEY,
             conv_id                  TEXT NOT NULL,
             conv_type                TEXT NOT NULL,
             target_id                TEXT NOT NULL,
             message_type             TEXT NOT NULL DEFAULT 'TEXT',
             sender_id                TEXT NOT NULL,
             sender_name              TEXT NOT NULL DEFAULT '',
             content                  TEXT NOT NULL DEFAULT '',
             content_lower            TEXT NOT NULL DEFAULT '',
             reply_to_id              TEXT NULL,
             reply_preview            TEXT NULL,
             image_media_ids_json     TEXT NOT NULL DEFAULT '[]',
             video_url                TEXT NULL,
             video_thumbnail_media_id TEXT NULL,
             is_mine                  INTEGER NOT NULL DEFAULT 0,
             is_liked                 INTEGER NOT NULL DEFAULT 0,
             is_recalled              INTEGER NOT NULL DEFAULT 0,
             is_encrypted             INTEGER NOT NULL DEFAULT 1,
             sent_at                  TEXT NOT NULL,
             created_at_iso           TEXT NOT NULL DEFAULT ''
         );

         CREATE INDEX IF NOT EXISTS idx_local_messages_conv
             ON messages (conv_id, created_at_iso DESC);

         CREATE INDEX IF NOT EXISTS idx_local_messages_search
             ON messages (conv_id, is_recalled, content_lower);

         CREATE TABLE IF NOT EXISTS deleted_message_tombstones (
             message_id TEXT PRIMARY KEY,
             deleted_at TEXT NOT NULL
         );",
    )
    .map_err(|err| AppError::Storage {
        reason: format!("Failed to initialize SQLite v1 schema: {err}"),
    })?;

    // Preserve legacy pre-user_version upgrade columns safely
    ensure_column_exists(
        conn,
        "cached_friends",
        "is_verified_real_user",
        "INTEGER NOT NULL DEFAULT 0",
    )?;
    ensure_column_exists(
        conn,
        "conversations",
        "is_archived",
        "INTEGER NOT NULL DEFAULT 0",
    )?;
    ensure_column_exists(conn, "conversations", "archived_at", "TEXT NULL")?;
    ensure_column_exists(conn, "messages", "is_recalled", "INTEGER NOT NULL DEFAULT 0")?;
    ensure_column_exists(
        conn,
        "messages",
        "content_lower",
        "TEXT NOT NULL DEFAULT ''",
    )?;
    ensure_column_exists(
        conn,
        "messages",
        "is_undecryptable",
        "INTEGER NOT NULL DEFAULT 0",
    )?;

    Ok(())
}

fn migrate_to_v2(conn: &Connection) -> Result<(), AppError> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS cached_feed_posts (
             id                           TEXT NOT NULL,
             bucket                       TEXT NOT NULL,
             author_id                    TEXT NOT NULL,
             author_username              TEXT NOT NULL DEFAULT '',
             author_display_name          TEXT NOT NULL DEFAULT '',
             author_avatar_url            TEXT NULL,
             author_is_verified_real_user INTEGER NOT NULL DEFAULT 0,
             content                      TEXT NOT NULL DEFAULT '',
             image_urls_json              TEXT NOT NULL DEFAULT '[]',
             video_url                    TEXT NULL,
             video_thumbnail_url          TEXT NULL,
             video_thumbnail_media_id     TEXT NULL,
             media_type                   TEXT NOT NULL DEFAULT 'text',
             post_kind                    TEXT NOT NULL DEFAULT 'post',
             likes_count                  INTEGER NOT NULL DEFAULT 0,
             comments_count               INTEGER NOT NULL DEFAULT 0,
             is_liked                     INTEGER NOT NULL DEFAULT 0,
             is_bookmarked                INTEGER NOT NULL DEFAULT 0,
             created_at                   TEXT NOT NULL,
             sort_order                   INTEGER NOT NULL DEFAULT 0,
             cached_at                    TEXT NOT NULL,
             PRIMARY KEY (id, bucket)
         );

         CREATE INDEX IF NOT EXISTS idx_cached_feed_posts_bucket_order
             ON cached_feed_posts (bucket, sort_order ASC, created_at DESC);

         CREATE TABLE IF NOT EXISTS cached_video_meta (
             video_url        TEXT PRIMARY KEY,
             video_id         TEXT NOT NULL DEFAULT '',
             thumb_media_id   TEXT NULL,
             width            INTEGER NOT NULL DEFAULT 0,
             height           INTEGER NOT NULL DEFAULT 0,
             duration_ms      INTEGER NOT NULL DEFAULT 0,
             size_bytes       INTEGER NOT NULL DEFAULT 0,
             partition        TEXT NOT NULL DEFAULT 'FEED',
             last_accessed_at TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS cached_couple_dashboard (
             id                             INTEGER PRIMARY KEY CHECK (id = 1),
             dashboard_json                 TEXT NOT NULL,
             last_celebrated_milestone_days INTEGER NOT NULL DEFAULT 0,
             updated_at                     TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS app_settings (
             key        TEXT PRIMARY KEY,
             value      TEXT NOT NULL,
             updated_at TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS viewed_stories (
             story_id  TEXT PRIMARY KEY,
             viewed_at TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS pending_video_uploads (
             resume_key           TEXT PRIMARY KEY,
             upload_id            TEXT NOT NULL,
             total_size           INTEGER NOT NULL,
             chunk_size           INTEGER NOT NULL,
             total_chunks         INTEGER NOT NULL,
             uploaded_chunks_json TEXT NOT NULL DEFAULT '[]',
             updated_at           TEXT NOT NULL
         );

         CREATE TABLE IF NOT EXISTS notifications_cache (
             id           TEXT PRIMARY KEY,
             payload_json TEXT NOT NULL,
             is_read      INTEGER NOT NULL DEFAULT 0,
             created_at   TEXT NOT NULL
         );

         CREATE INDEX IF NOT EXISTS idx_notifications_cache_created
             ON notifications_cache (created_at DESC);",
    )
    .map_err(|err| AppError::Storage {
        reason: format!("Failed to migrate SQLite schema to v2: {err}"),
    })
}

fn migrate_to_v3(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "visibility",
        "TEXT NOT NULL DEFAULT 'PUBLIC'",
    )
}

fn migrate_to_v4(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(
        conn,
        "messages",
        "delivery_status",
        "TEXT NOT NULL DEFAULT 'SENT'",
    )
}

fn migrate_to_v5(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(conn, "messages", "reply_to_story_json", "TEXT NULL")
}

fn migrate_to_v6(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "allow_download",
        "INTEGER NOT NULL DEFAULT 1",
    )?;
    ensure_column_exists(conn, "cached_feed_posts", "music_id", "TEXT NULL")?;
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "has_music",
        "INTEGER NOT NULL DEFAULT 0",
    )
}

fn migrate_to_v7(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(conn, "messages", "raw_ciphertext", "TEXT NULL")?;
    ensure_column_exists(conn, "messages", "raw_nonce", "TEXT NULL")?;
    ensure_column_exists(conn, "messages", "raw_sender_pub_key", "TEXT NULL")
}

fn migrate_to_v8(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "post_kind",
        "TEXT NOT NULL DEFAULT 'post'",
    )?;
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS pending_ws_outbox (
             outbox_id      TEXT PRIMARY KEY,
             conv_id        TEXT NOT NULL DEFAULT '',
             client_msg_id  TEXT NOT NULL DEFAULT '',
             payload_json   TEXT NOT NULL,
             created_at_ms  INTEGER NOT NULL,
             retry_count    INTEGER NOT NULL DEFAULT 0,
             last_sent_ms   INTEGER NOT NULL DEFAULT 0
         );

         CREATE INDEX IF NOT EXISTS idx_pending_ws_outbox_order
             ON pending_ws_outbox (created_at_ms ASC);",
    )
    .map_err(|err| AppError::Storage {
        reason: format!("Failed to migrate SQLite schema to v8: {err}"),
    })
}

fn migrate_to_v9(conn: &Connection) -> Result<(), AppError> {
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "attached_product_id",
        "TEXT NULL",
    )?;
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "attached_product_title",
        "TEXT NULL",
    )?;
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "attached_product_price",
        "INTEGER NULL",
    )?;
    ensure_column_exists(
        conn,
        "cached_feed_posts",
        "attached_product_thumbnail_url",
        "TEXT NULL",
    )?;
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS cached_friends_moods (
             user_id      TEXT PRIMARY KEY,
             username     TEXT NOT NULL DEFAULT '',
             display_name TEXT NOT NULL DEFAULT '',
             avatar_url   TEXT NULL,
             emoji        TEXT NOT NULL DEFAULT '',
             status_text  TEXT NOT NULL DEFAULT '',
             updated_at   TEXT NULL,
             is_couple    INTEGER NOT NULL DEFAULT 0,
             is_online    INTEGER NOT NULL DEFAULT 0,
             sort_order   INTEGER NOT NULL DEFAULT 0,
             cached_at    TEXT NOT NULL
         );",
    )
    .map_err(|err| AppError::Storage {
        reason: format!("Failed to migrate SQLite schema to v9: {err}"),
    })
}

fn ensure_column_exists(
    conn: &Connection,
    table: &str,
    column: &str,
    column_def: &str,
) -> Result<(), AppError> {
    let pragma_sql = format!("PRAGMA table_info({table})");
    let mut stmt = conn.prepare(&pragma_sql).map_err(|err| AppError::Storage {
        reason: format!("Failed to inspect table {table}: {err}"),
    })?;
    let mut exists = false;
    let rows = stmt
        .query_map([], |row| row.get::<_, String>(1))
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to query table_info({table}): {err}"),
        })?;
    for col in rows {
        if col.map_err(|err| AppError::Storage {
            reason: format!("Failed to read column name on {table}: {err}"),
        })? == column
        {
            exists = true;
            break;
        }
    }
    if !exists {
        let alter = format!("ALTER TABLE {table} ADD COLUMN {column} {column_def}");
        conn.execute(&alter, []).map_err(|err| AppError::Storage {
            reason: format!("Failed to add column {table}.{column}: {err}"),
        })?;
    }
    Ok(())
}
