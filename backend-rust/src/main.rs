use std::{
    collections::VecDeque,
    path::Path,
    process::ExitCode,
    sync::{atomic::AtomicBool, Arc},
};
use tokio::sync::RwLock;

use axum::{
    extract::{DefaultBodyLimit, State},
    http::StatusCode,
    middleware as axum_middleware,
    routing::{delete, get, patch, post, put},
    Json, Router,
};
use backend_rust::{
    config::AppConfig,
    db::DatabasePools,
    error::{AppError, AppResult},
    handlers::{
        admin, app_version, auth, biometric, cloud, couple, feed, friends, groups, keys, live, location,
        market, media, messages, moments, music, notifications, recommendation, reports, stories,
        system_notifications, telemetry, users,
    },
    middleware::{
        activity_lifecycle::track_activity_and_enforce_grace_period,
        admin_auth::require_admin_auth, app_version::require_supported_app_version,
        compression::compress_zstd_response, device_ban::require_unbanned_device,
        error_tracker::track_api_errors, jwt_auth::require_jwt_auth,
        zero_trust::verify_zero_trust,
    },
    state::AppState,
    storage::LocalStorage,
    ws,
};
use shared_types::{ApiResponse, HealthData};
use tower_http::services::ServeDir;
use tracing_subscriber::{layer::SubscriberExt, util::SubscriberInitExt};

fn load_dotenv() {
    let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
    if let Some(workspace_root) = manifest_dir.parent() {
        let root_env = workspace_root.join(".env");
        if root_env.exists() {
            let _ = dotenvy::from_path(&root_env);
        }
    }
    let crate_env = manifest_dir.join(".env");
    if crate_env.exists() {
        let _ = dotenvy::from_path(&crate_env);
    }
    let _ = dotenvy::dotenv();
}

#[tokio::main]
async fn main() -> ExitCode {
    load_dotenv();

    if let Err(err) = run().await {
        eprintln!("FATAL STARTUP ERROR: {err}");
        tracing::error!(error = %err, "Backend terminated with error");
        return ExitCode::FAILURE;
    }

    ExitCode::SUCCESS
}

async fn run() -> AppResult<()> {
    let config = Arc::new(AppConfig::from_env()?);

    tracing_subscriber::registry()
        .with(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| config.log_filter.clone().into()),
        )
        .with(tracing_subscriber::fmt::layer())
        .init();

    if config.admin_master_key_was_generated {
        println!("========================================================================");
        println!(" [ADMIN] Da tu dong sinh ADMIN_MASTER_KEY moi va ghi vao file .env:");
        println!(" ADMIN_MASTER_KEY={}", config.admin_master_key);
        println!("========================================================================");
        tracing::info!("Generated new ADMIN_MASTER_KEY and persisted it to .env");
    }
    tracing::info!(upload_dir = %config.upload_dir.display(), "Normalized upload storage directory");
    tracing::info!(media_music_dir = %config.media_music_dir.display(), "Normalized media music storage directory");

    let db = DatabasePools::connect(&config).await?;

    // Automatically apply all embedded SQL migrations (0001..latest) on startup
    sqlx::migrate!("./migrations")
        .run(&db.pg_pool)
        .await
        .map_err(|err| AppError::Internal(format!("database migration failed: {err}")))?;
    tracing::info!("Embedded PostgreSQL migrations applied successfully");

    // Idempotent migration guarantee for comment replies & reactions
    if let Err(err) = sqlx::raw_sql(
        "ALTER TABLE post_comments ADD COLUMN IF NOT EXISTS parent_id UUID REFERENCES post_comments(id) ON DELETE CASCADE; \
         CREATE INDEX IF NOT EXISTS idx_post_comments_parent_id ON post_comments(parent_id) WHERE parent_id IS NOT NULL; \
         CREATE TABLE IF NOT EXISTS comment_reactions ( \
             comment_id UUID NOT NULL REFERENCES post_comments(id) ON DELETE CASCADE, \
             user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             reaction_type VARCHAR(16) NOT NULL, \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             PRIMARY KEY (comment_id, user_id) \
         ); \
         CREATE INDEX IF NOT EXISTS idx_comment_reactions_comment_id ON comment_reactions(comment_id); \
         CREATE INDEX IF NOT EXISTS idx_comment_reactions_user_id ON comment_reactions(user_id); \
         ALTER TABLE post_reactions DROP CONSTRAINT IF EXISTS post_reactions_reaction_type_check; \
         ALTER TABLE post_reactions DROP CONSTRAINT IF EXISTS chk_post_reactions_type; \
         ALTER TABLE post_reactions ALTER COLUMN reaction_type TYPE VARCHAR(32) USING reaction_type::text; \
         ALTER TABLE comment_reactions DROP CONSTRAINT IF EXISTS comment_reactions_reaction_type_check; \
         ALTER TABLE comment_reactions ALTER COLUMN reaction_type TYPE VARCHAR(32) USING reaction_type::text; \
         CREATE TABLE IF NOT EXISTS story_reactions ( \
             id UUID PRIMARY KEY DEFAULT gen_random_uuid(), \
             story_id UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE, \
             user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             reaction_type VARCHAR(32) NOT NULL DEFAULT 'heart', \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             UNIQUE (story_id, user_id) \
         ); \
         CREATE INDEX IF NOT EXISTS idx_story_reactions_story_id ON story_reactions(story_id); \
         CREATE INDEX IF NOT EXISTS idx_story_reactions_user_id ON story_reactions(user_id); \
         CREATE TABLE IF NOT EXISTS moments ( \
             id UUID PRIMARY KEY, \
             author_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             image_url TEXT NOT NULL, \
             caption TEXT, \
             recipient_ids TEXT[] NOT NULL DEFAULT '{}', \
             captured_at TIMESTAMPTZ NOT NULL, \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW() \
         ); \
         CREATE INDEX IF NOT EXISTS idx_moments_author_captured ON moments(author_id, captured_at DESC); \
         CREATE INDEX IF NOT EXISTS idx_moments_captured_at ON moments(captured_at DESC); \
         CREATE TABLE IF NOT EXISTS moment_friends ( \
             user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             friend_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             PRIMARY KEY (user_id, friend_id), \
             CHECK (user_id <> friend_id) \
         ); \
         CREATE INDEX IF NOT EXISTS idx_moment_friends_user_created ON moment_friends(user_id, created_at DESC); \
         CREATE TABLE IF NOT EXISTS moment_reactions ( \
             moment_id UUID NOT NULL REFERENCES moments(id) ON DELETE CASCADE, \
             user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE, \
             reaction VARCHAR(32) NOT NULL, \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), \
             PRIMARY KEY (moment_id, user_id) \
         ); \
         CREATE INDEX IF NOT EXISTS idx_moment_reactions_moment_id ON moment_reactions(moment_id); \
         CREATE INDEX IF NOT EXISTS idx_moment_reactions_user_id ON moment_reactions(user_id); \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS cccd_identity_hash VARCHAR(64); \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS cccd_full_name_hash VARCHAR(64); \
         ALTER TABLE messages ADD COLUMN IF NOT EXISTS sender_delivered_local BOOLEAN NOT NULL DEFAULT FALSE; \
         ALTER TABLE messages ADD COLUMN IF NOT EXISTS receiver_delivered_local BOOLEAN NOT NULL DEFAULT FALSE; \
         CREATE UNIQUE INDEX IF NOT EXISTS idx_users_cccd_hash_unique ON users (cccd_hash) WHERE cccd_hash IS NOT NULL; \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS login_username VARCHAR(32); \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS handle VARCHAR(15); \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS handle_updated_at TIMESTAMPTZ; \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS phone_number VARCHAR(32) NULL; \
         ALTER TABLE users ADD COLUMN IF NOT EXISTS email VARCHAR(255) NULL; \
         CREATE INDEX IF NOT EXISTS idx_users_email_lower ON users (LOWER(email)) WHERE email IS NOT NULL; \
         UPDATE users SET login_username = LOWER(TRIM(username)) WHERE login_username IS NULL; \
         UPDATE users SET handle = LEFT(LOWER(REGEXP_REPLACE(TRIM(username), '[^a-zA-Z0-9_]', '_', 'g')), 15) WHERE handle IS NULL; \
         CREATE UNIQUE INDEX IF NOT EXISTS idx_users_login_username_unique ON users (LOWER(login_username)) WHERE login_username IS NOT NULL; \
         CREATE UNIQUE INDEX IF NOT EXISTS idx_users_handle_unique ON users (LOWER(handle)) WHERE handle IS NOT NULL; \
         CREATE TABLE IF NOT EXISTS conversation_backgrounds ( \
             conversation_id VARCHAR(128) PRIMARY KEY, \
             theme_type VARCHAR(24) NOT NULL DEFAULT 'SYSTEM', \
             image_url TEXT, \
             updated_by UUID REFERENCES users(id) ON DELETE SET NULL, \
             updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW() \
         ); \
         CREATE TABLE IF NOT EXISTS conversation_background_images ( \
             id UUID PRIMARY KEY DEFAULT gen_random_uuid(), \
             conversation_id VARCHAR(128) NOT NULL, \
             image_url TEXT NOT NULL, \
             file_path TEXT NOT NULL, \
             uploaded_by UUID REFERENCES users(id) ON DELETE SET NULL, \
             created_at TIMESTAMPTZ NOT NULL DEFAULT NOW() \
         ); \
         CREATE INDEX IF NOT EXISTS idx_conv_bg_images_conv_created ON conversation_background_images(conversation_id, created_at ASC);"
    )
    .execute(&db.pg_pool)
    .await
    {
        tracing::error!(error = %err, "Startup idempotent DDL statements failed");
    }

    let initial_health = db.check_health().await;
    tracing::info!(
        postgres_connected = initial_health.postgres.connected,
        redis_connected = initial_health.redis.connected,
        "Initial infrastructure health probe completed"
    );

    let mut initial_maintenance = false;
    let mut initial_maintenance_info = backend_rust::state::MaintenanceInfo::default();
    {
        let mut conn = db.redis_conn.clone();
        if let Ok(Some(raw_info)) = redis::cmd("GET")
            .arg("system:maintenance_info")
            .query_async::<Option<String>>(&mut conn)
            .await
            && let Ok(parsed) = serde_json::from_str::<backend_rust::state::MaintenanceInfo>(&raw_info)
        {
            initial_maintenance = parsed.enabled;
            initial_maintenance_info = parsed;
        } else if let Ok(Some(val)) = redis::cmd("GET")
            .arg("system:maintenance_mode")
            .query_async::<Option<String>>(&mut conn)
            .await
        {
            initial_maintenance = val == "1" || val.eq_ignore_ascii_case("true");
            initial_maintenance_info.enabled = initial_maintenance;
        }
    }

    let media_storage = Arc::new(LocalStorage::new(
        config.upload_dir.clone(),
        config.base_media_url.clone(),
        config.media_signing_secret.clone(),
    ));

    let state = AppState {
        config: Arc::clone(&config),
        db,
        media_storage,
        maintenance_mode: Arc::new(AtomicBool::new(initial_maintenance)),
        maintenance_info: Arc::new(RwLock::new(initial_maintenance_info)),
        recent_api_errors: Arc::new(RwLock::new(VecDeque::new())),
        music_library: Arc::new(RwLock::new(std::collections::HashMap::new())),
    };

    let indexed_music_count = music::refresh_music_library(&state).await;
    tracing::info!(
        indexed_music_count,
        music_import_dir = %config.music_import_dir.display(),
        media_music_dir = %config.media_music_dir.display(),
        "Initial music library scan completed"
    );

    // Protected routes requiring BOTH JWT Auth Middleware (inner) & Zero-Trust Middleware (outer)
    let jwt_protected_router = Router::new()
        // Auth session revocation & owner verification
        .route("/api/v1/auth/logout", post(auth::logout))
        .route("/api/v1/auth/verify-owner", post(auth::verify_owner))
        .route(
            "/api/v1/auth/device-accounts",
            get(auth::list_device_accounts).delete(auth::remove_my_device_account),
        )
        .route(
            "/api/v1/auth/device-accounts/{user_id}",
            delete(auth::remove_device_account_by_id),
        )
        .route(
            "/api/v1/auth/biometric/register",
            post(biometric::register_biometric_key),
        )
        .route(
            "/api/v1/auth/biometric/{device_id}",
            delete(biometric::delete_biometric_key),
        )
        // Users, E2EE Chat History, Read Receipts & WebSocket
        .route(
            "/api/v1/users/me",
            get(users::get_my_profile)
                .patch(users::update_my_profile)
                .put(users::update_my_profile),
        )
        .route("/api/users/me", get(users::get_my_profile))
        .route(
            "/api/v1/users/profile",
            patch(users::update_my_profile).put(users::update_my_profile),
        )
        .route(
            "/api/users/me/profile",
            put(users::update_my_profile).patch(users::update_my_profile),
        )
        .route("/api/v1/users/me/privacy", patch(users::update_privacy))
        .route(
            "/api/v1/users/me/handle",
            put(users::update_my_handle).patch(users::update_my_handle),
        )
        .route(
            "/api/users/me/handle",
            put(users::update_my_handle).patch(users::update_my_handle),
        )
        .route(
            "/api/v1/users/profile/{username_or_id}",
            get(users::get_profile_by_username_or_id),
        )
        .route("/api/v1/users/avatar", post(users::upload_avatar))
        .route("/api/users/me/avatar", post(users::upload_avatar))
        .route("/api/v1/users/cover", post(users::upload_cover))
        .route("/api/v1/users/me/cover", post(users::upload_cover))
        .route("/api/users/me/cover", post(users::upload_cover))
        .route(
            "/api/v1/users/change-password",
            post(users::change_password),
        )
        .route("/api/v1/users/sessions", get(users::list_sessions))
        .route(
            "/api/v1/users/sessions/{session_id}",
            delete(users::revoke_session),
        )
        .route(
            "/api/v1/users/blocks",
            get(users::list_blocked_users).post(users::block_user),
        )
        .route(
            "/api/v1/users/blocks/{target_user_id}",
            delete(users::unblock_user),
        )
        .route("/api/v1/users/delete-account", post(users::delete_account))
        .route("/api/account/verify-cccd", post(users::verify_cccd))
        .route("/api/v1/account/verify-cccd", post(users::verify_cccd))
        .route("/api/v1/users/verify-cccd/revoke", post(users::revoke_cccd))
        .route("/api/v1/account/verify-cccd/revoke", post(users::revoke_cccd))
        .route("/api/v1/users/search", get(users::search_users))
        .route(
            "/api/v1/users/{user_id}/profile",
            get(users::get_user_full_profile),
        )
        .route(
            "/api/users/{user_id}/profile",
            get(users::get_user_full_profile),
        )
        .route("/api/v1/users/{id}", get(users::get_user_profile))
        .route("/api/users/{id}", get(users::get_user_profile))
        .route(
            "/api/v1/users/mood",
            get(users::get_my_mood)
                .post(users::update_my_mood)
                .put(users::update_my_mood),
        )
        .route(
            "/api/v1/users/moods/friends",
            get(users::list_friends_moods),
        )
        .route(
            "/api/v1/friends/moods",
            get(users::list_friends_moods)
                .post(users::update_my_mood)
                .put(users::update_my_mood),
        )
        .route(
            "/api/v1/users/mood/{user_id}",
            get(users::get_target_user_mood),
        )
        .route(
            "/api/v1/user/mood",
            get(users::get_my_mood).post(users::update_my_mood),
        )
        .route(
            "/api/v1/user/mood/{user_id}",
            get(users::get_target_user_mood),
        )
        .route(
            "/api/user/mood",
            get(users::get_my_mood).post(users::update_my_mood),
        )
        .route("/api/user/mood/{user_id}", get(users::get_target_user_mood))
        .route("/api/v1/messages/{peer_id}", get(messages::get_messages))
        .route(
            "/api/v1/messages/{peer_id}/read",
            post(messages::mark_messages_read),
        )
        .route("/api/messages/{id}/recall", post(messages::recall_message))
        .route(
            "/api/v1/messages/{id}/recall",
            post(messages::recall_message),
        )
        .route(
            "/api/messages/{id}/reactions",
            post(messages::react_message).delete(messages::unreact_message),
        )
        .route(
            "/api/v1/messages/{id}/reactions",
            post(messages::react_message).delete(messages::unreact_message),
        )
        .route(
            "/api/conversations/archives",
            get(messages::list_archived_conversations)
                .put(messages::set_conversation_archive)
                .post(messages::set_conversation_archive),
        )
        .route(
            "/api/v1/conversations/archives",
            get(messages::list_archived_conversations)
                .put(messages::set_conversation_archive)
                .post(messages::set_conversation_archive),
        )
        .route(
            "/api/v1/conversations/archive",
            post(messages::set_conversation_archive),
        )
        .route(
            "/api/v1/conversations/{conversation_id}/messages",
            get(messages::get_conversation_messages)
                .delete(messages::clear_conversation_messages),
        )
        .route(
            "/api/conversations/{conversation_id}/messages",
            get(messages::get_conversation_messages)
                .delete(messages::clear_conversation_messages),
        )
        .route("/api/v1/ws", get(ws::ws_handler))
        .route("/api/v1/ws/chat", get(ws::ws_chat_handler))
        // Friends, Nearby Location & Couple Pairing
        .route("/api/v1/friends/search", get(friends::search_friends))
        .route("/api/v1/friends/request", post(friends::send_request))
        .route(
            "/api/v1/friends/request/{user_id}",
            delete(friends::cancel_request),
        )
        .route("/api/v1/friends/requests", get(friends::list_requests))
        .route("/api/v1/friends/respond", post(friends::respond_request))
        .route("/api/v1/friends/accept", post(friends::accept_request))
        .route("/api/v1/friends/nearby", get(friends::get_nearby_friends))
        .route("/api/v1/friends", get(friends::list_friends))
        .route(
            "/api/v1/friends/{friend_id}",
            delete(friends::delete_friend),
        )
        .route("/api/friends/search", get(friends::search_friends))
        .route("/api/friends/request", post(friends::send_request))
        .route(
            "/api/friends/request/{user_id}",
            delete(friends::cancel_request),
        )
        .route("/api/friends/requests", get(friends::list_requests))
        .route("/api/friends/respond", post(friends::respond_request))
        .route("/api/friends/accept", post(friends::accept_request))
        .route("/api/friends/nearby", get(friends::get_nearby_friends))
        .route("/api/friends", get(friends::list_friends))
        .route("/api/friends/{friend_id}", delete(friends::delete_friend))
        .route("/api/v1/location/update", post(location::update_location))
        .route("/api/location/update", post(location::update_location))
        .route(
            "/api/v1/users/me/location",
            post(location::update_location).put(location::update_location),
        )
        .route(
            "/api/users/me/location",
            post(location::update_location).put(location::update_location),
        )
        .route("/api/v1/users/nearby", get(friends::get_nearby_users))
        .route("/api/users/nearby", get(friends::get_nearby_users))
        // Couple Mode
        .route("/api/v1/couple/status", get(couple::get_status))
        .route("/api/v1/couple/create", post(couple::create_couple))
        .route("/api/v1/couple/join", post(couple::join_couple))
        .route("/api/v1/couple/settings", patch(couple::update_settings))
        .route(
            "/api/v1/couple/anniversaries",
            get(couple::list_anniversaries).post(couple::create_anniversary),
        )
        .route(
            "/api/v1/couple/anniversaries/{id}",
            delete(couple::delete_anniversary),
        )
        .route(
            "/api/v1/couple/annive-date",
            put(couple::update_annive_date),
        )
        .route(
            "/api/couple/anniversaries",
            get(couple::list_anniversaries).post(couple::create_anniversary),
        )
        .route(
            "/api/couple/anniversaries/{id}",
            delete(couple::delete_anniversary),
        )
        .route("/api/couple/annive-date", put(couple::update_annive_date))
        .route(
            "/api/v1/couple/memories",
            get(couple::list_memories).post(couple::create_memory),
        )
        .route(
            "/api/v1/couple/memories/upload",
            post(couple::upload_memory_image),
        )
        .route(
            "/api/memories",
            get(couple::get_shared_memories).post(couple::create_shared_memory),
        )
        .route("/api/memories/{id}", delete(couple::delete_shared_memory))
        .route(
            "/api/v1/memories",
            get(couple::get_shared_memories).post(couple::create_shared_memory),
        )
        .route(
            "/api/v1/memories/{id}",
            delete(couple::delete_shared_memory),
        )
        .route("/api/v1/couple/marry", post(couple::marry_couple))
        .route("/api/couple/marry", post(couple::marry_couple))
        .route("/api/v1/couple/breakup", post(couple::breakup))
        .route("/api/couple/breakup", post(couple::breakup))
        .route(
            "/api/v1/couple/breakup/terminate",
            post(couple::confirm_permanent_breakup),
        )
        .route(
            "/api/couple/breakup/terminate",
            post(couple::confirm_permanent_breakup),
        )
        .route("/api/v1/couple/reunite", post(couple::reunite_couple))
        .route("/api/couple/reunite", post(couple::reunite_couple))
        // Social Feed & Bilingual Search
        .route("/api/v1/posts/upload-image", post(feed::upload_post_image))
        .route("/api/v1/posts/search", get(feed::search_posts))
        .route("/api/posts/search", get(feed::search_posts))
        .route(
            "/api/v1/posts/search/history",
            get(feed::get_search_history).delete(feed::clear_search_history),
        )
        .route(
            "/api/posts/search/history",
            get(feed::get_search_history).delete(feed::clear_search_history),
        )
        .route(
            "/api/v1/posts",
            get(feed::get_feed).post(feed::create_post),
        )
        .route(
            "/api/posts",
            get(feed::get_feed).post(feed::create_post),
        )
        .route("/api/v1/posts/feed", get(feed::get_feed))
        .route("/api/v1/posts/clips", get(feed::get_clips))
        .route("/api/posts/clips", get(feed::get_clips))
        .route("/api/v1/clips", get(feed::get_clips))
        .route("/api/v1/feed", get(feed::get_feed))
        .route("/api/feed", get(feed::get_feed))
        .route(
            "/api/feed/events",
            post(recommendation::track_feed_events),
        )
        .route(
            "/api/v1/feed/events",
            post(recommendation::track_feed_events),
        )
        .route(
            "/api/feed/recommended",
            get(recommendation::get_recommended_feed),
        )
        .route(
            "/api/v1/feed/recommended",
            get(recommendation::get_recommended_feed),
        )
        .route(
            "/api/posts/{post_id}",
            get(feed::get_post_detail).delete(feed::delete_post),
        )
        .route(
            "/api/v1/posts/{post_id}",
            get(feed::get_post_detail).delete(feed::delete_post),
        )
        .route(
            "/api/v1/posts/{post_id}/react",
            post(feed::react_post).delete(feed::unreact_post),
        )
        .route(
            "/api/posts/{post_id}/react",
            post(feed::react_post).delete(feed::unreact_post),
        )
        .route(
            "/api/v1/posts/{post_id}/like",
            post(feed::react_post).delete(feed::unreact_post),
        )
        .route(
            "/api/posts/{post_id}/like",
            post(feed::react_post).delete(feed::unreact_post),
        )
        .route(
            "/api/v1/comments/{comment_id}",
            delete(feed::delete_comment),
        )
        .route(
            "/api/comments/{comment_id}",
            delete(feed::delete_comment),
        )
        .route(
            "/api/v1/comments/{comment_id}/react",
            post(feed::react_comment).delete(feed::unreact_comment),
        )
        .route(
            "/api/comments/{comment_id}/react",
            post(feed::react_comment).delete(feed::unreact_comment),
        )
        .route(
            "/api/posts/{post_id}/comments",
            get(feed::list_comments).post(feed::create_comment),
        )
        .route(
            "/api/posts/{post_id}/bookmark",
            post(feed::toggle_post_bookmark),
        )
        .route(
            "/api/v1/posts/{post_id}/bookmark",
            post(feed::toggle_post_bookmark),
        )
        .route("/api/users/me/bookmarks", get(feed::get_my_bookmarks))
        .route("/api/v1/users/me/bookmarks", get(feed::get_my_bookmarks))
        .route("/api/users/me/likes", get(feed::get_my_likes))
        .route("/api/v1/users/me/likes", get(feed::get_my_likes))
        .route(
            "/api/v1/posts/{post_id}/comments",
            get(feed::list_comments).post(feed::create_comment),
        )
        // Notifications (chỉ Like, Bình luận, Lời mời kết bạn/ghép đôi)
        .route(
            "/api/v1/notifications",
            get(notifications::list_notifications),
        )
        .route("/api/notifications", get(notifications::list_notifications))
        .route(
            "/api/v1/notifications/read",
            post(notifications::mark_notifications_read),
        )
        .route(
            "/api/notifications/read",
            post(notifications::mark_notifications_read),
        )
        // Stories & Kho lưu trữ Story (24h Auto-Archive)
        .route(
            "/api/stories",
            get(stories::list_active_stories).post(stories::create_story),
        )
        .route(
            "/api/v1/stories",
            get(stories::list_active_stories).post(stories::create_story),
        )
        .route("/api/stories/feed", get(stories::list_stories_feed))
        .route("/api/v1/stories/feed", get(stories::list_stories_feed))
        .route("/api/stories/archive", get(stories::list_archived_stories))
        .route(
            "/api/v1/stories/archive",
            get(stories::list_archived_stories),
        )
        .route(
            "/api/stories/{id}",
            get(stories::get_story_by_id).delete(stories::delete_story),
        )
        .route(
            "/api/v1/stories/{id}",
            get(stories::get_story_by_id).delete(stories::delete_story),
        )
        .route("/api/stories/{id}/view", post(stories::mark_story_viewed))
        .route(
            "/api/v1/stories/{id}/view",
            post(stories::mark_story_viewed),
        )
        .route("/api/stories/{id}/viewers", get(stories::list_story_viewers))
        .route(
            "/api/v1/stories/{id}/viewers",
            get(stories::list_story_viewers),
        )
        .route("/api/stories/{id}/repost", post(stories::repost_story))
        .route("/api/v1/stories/{id}/repost", post(stories::repost_story))
        .route("/api/stories/{id}/react", post(stories::react_story))
        .route("/api/v1/stories/{id}/react", post(stories::react_story))
        .route("/api/stories/{id}/reactions", get(stories::list_story_reactions))
        .route("/api/v1/stories/{id}/reactions", get(stories::list_story_reactions))
        // Moments (persistent photo calendar, dedicated friend circle, & reactions)
        .route(
            "/api/v1/moments/friends",
            get(moments::list_moment_friends).post(moments::add_moment_friend),
        )
        .route(
            "/api/v1/moments/friends/{friend_id}",
            delete(moments::remove_moment_friend),
        )
        .merge(
            Router::new()
                .route(
                    "/api/v1/moments",
                    get(moments::list_moments).post(moments::create_moment),
                )
                .route(
                    "/api/v1/moments/upload-json",
                    post(moments::create_moment_json),
                )
                .layer(DefaultBodyLimit::max(16 * 1024 * 1024)),
        )
        .route(
            "/api/v1/moments/{id}/reactions",
            post(moments::react_moment).delete(moments::unreact_moment),
        )
        .route("/api/v1/moments/{id}", delete(moments::delete_moment))
        .route("/uploads/moments/{filename}", get(moments::serve_moment_upload))
        .route("/media/moments/{filename}", get(moments::serve_moment_upload))
        // Groups (Community & Private)
        .route("/api/v1/groups", post(groups::create_group))
        .route("/api/v1/groups/my", get(groups::list_my_groups))
        .route(
            "/api/v1/groups/discover",
            get(groups::discover_community_groups),
        )
        .route(
            "/api/v1/groups/join-by-invite",
            post(groups::join_by_invite),
        )
        .route(
            "/api/v1/groups/{id}/join",
            post(groups::join_community_group),
        )
        .route("/api/v1/groups/{id}/members", get(groups::list_members))
        .route("/api/v1/groups/{id}/invite", post(groups::invite_member))
        .route("/api/v1/groups/{id}/leave", post(groups::leave_group))
        .route("/api/v1/groups/{id}", delete(groups::delete_group))
        // Conversation background / theme (Meyin)
        .route(
            "/api/v1/conversations/{conv_id}/background",
            get(messages::get_conversation_background).post(messages::set_conversation_background),
        )
        .merge(
            Router::new()
                .route(
                    "/api/v1/conversations/{conv_id}/background/upload",
                    post(messages::upload_conversation_background),
                )
                .route(
                    "/api/v1/conversations/{conv_id}/background/upload-json",
                    post(messages::upload_conversation_background_json),
                )
                .layer(DefaultBodyLimit::max(14 * 1024 * 1024)),
        )
        .route(
            "/uploads/backgrounds/{filename}",
            get(messages::serve_conversation_background),
        )
        .route(
            "/media/backgrounds/{filename}",
            get(messages::serve_conversation_background),
        )
        .route(
            "/api/v1/groups/{id}/feed",
            get(groups::list_group_feed).post(groups::create_group_feed_entry),
        )
        .route(
            "/api/v1/groups/{id}/feed/{entry_id}/comments",
            get(groups::list_group_entry_comments).post(groups::create_group_entry_comment),
        )
        // Market / Cửa hàng cộng đồng định danh CCCD
        .route(
            "/api/v1/market/items",
            get(market::list_market_items).post(market::create_market_item),
        )
        .route(
            "/api/v1/market/items/{id}",
            get(market::get_market_item_detail).delete(market::delete_market_item),
        )
        .route(
            "/api/v1/market/items/{id}/status",
            patch(market::update_market_item_status),
        )
        .route(
            "/api/v1/market/upload-image",
            post(market::upload_market_image),
        )
        .route(
            "/api/v1/market/pro-seller/apply",
            post(market::apply_pro_seller),
        )
        .route(
            "/api/v1/market/pro-seller/status",
            get(market::get_pro_seller_status),
        )
        .route(
            "/api/v1/market/sellers/{seller_id}/reviews",
            get(market::list_seller_reviews).post(market::create_seller_review),
        )
        .route("/uploads/market/{filename}", get(market::serve_market_upload))
        .route("/media/market/{filename}", get(market::serve_market_upload))
        .route("/api/v1/reports", post(reports::create_report))
        .merge(
            Router::new()
                .route(
                    "/api/v1/reports/upload-evidence",
                    post(reports::upload_evidence),
                )
                .layer(DefaultBodyLimit::max(50 * 1024 * 1024)),
        )
        // WebRTC Calls ICE/STUN/TURN Configuration
        .route("/api/calls/ice-servers", get(messages::get_ice_servers))
        .route("/api/v1/calls/ice-servers", get(messages::get_ice_servers))
        // Upload & Stream Video:
        // - Chunked Upload 2 MB (Zero Server Transcoding / Zero Full-File RAM):
        //   Init -> POST Chunk (2 MB, seek theo offset & stream thẳng xuống đĩa) -> Status/Resume -> Complete
        // - Đặt DefaultBodyLimit::max(5 MB) cho router chunked upload để nhận mượt chunk 2 MB và chặn request rác quá khổ.
        .merge(
            Router::new()
                .route(
                    "/api/v1/media/video/init",
                    post(media::init_chunked_video_upload),
                )
                .route(
                    "/api/v1/media/video/chunk/{upload_id}/{chunk_index}",
                    post(media::upload_video_chunk).put(media::upload_video_chunk),
                )
                .route(
                    "/api/media/upload/chunk",
                    post(media::upload_video_chunk_alias).put(media::upload_video_chunk_alias),
                )
                .route(
                    "/api/v1/media/video/status",
                    post(media::check_video_upload_status),
                )
                .route(
                    "/api/media/upload/status",
                    post(media::check_video_upload_status),
                )
                .route(
                    "/api/v1/media/video/complete/{upload_id}",
                    post(media::complete_chunked_video_upload),
                )
                .layer(DefaultBodyLimit::max(5 * 1024 * 1024)),
        )
        .merge(
            Router::new()
                .route("/api/v1/media/video", post(media::upload_video))
                .route("/api/media/upload", post(media::upload_video))
                .route("/api/v1/posts/upload-video", post(media::upload_video))
                .route("/api/v1/media/video/{filename}", get(media::stream_video))
                .route("/media/videos/{filename}", get(media::stream_video))
                .route("/uploads/videos/{filename}", get(media::stream_video))
                .layer(DefaultBodyLimit::disable()),
        )
        .merge(
            Router::new()
                .route("/api/v1/chat/upload", post(media::upload_chat_file))
                .route("/api/chat/upload", post(media::upload_chat_file))
                .route("/api/v1/media/upload", post(media::upload_chat_file))
                .route("/api/v1/media/files/{filename}", get(media::serve_chat_file))
                .route("/media/files/{filename}", get(media::serve_chat_file))
                .route("/uploads/files/{filename}", get(media::serve_chat_file))
                .route("/api/v1/media/refresh-url", get(media::refresh_signed_url))
                .layer(DefaultBodyLimit::max(
                    media::MAX_CHAT_FILE_UPLOAD_BYTES + 1024 * 1024,
                )),
        )
        // Protected Private Media & Post Uploads (strictly JWT + Zero-Trust guarded, Range-enabled)
        .route(
            "/media/couple/{couple_id}/{filename}",
            get(couple::serve_couple_media),
        )
        .route(
            "/uploads/couple/{couple_id}/{filename}",
            get(couple::serve_couple_media),
        )
        .route("/uploads/posts/{filename}", get(feed::serve_post_upload))
        .route("/media/posts/{filename}", get(feed::serve_post_upload))
        .route(
            "/uploads/avatars/{filename}",
            get(users::serve_avatar_upload),
        )
        .route(
            "/media/avatars/{filename}",
            get(users::serve_avatar_upload),
        )
        .route("/uploads/covers/{filename}", get(users::serve_cover_upload))
        .route("/media/covers/{filename}", get(users::serve_cover_upload))
        .merge(
            Router::new()
                .route(
                    "/api/v1/music/library/{id}/cover",
                    post(music::upload_music_cover),
                )
                .layer(DefaultBodyLimit::max(3 * 1024 * 1024)),
        )
        // Cloud Backup (1GB quota), 30-day delivery ack, & 7-day grace-period reactivation
        .route("/api/v1/cloud/status", get(cloud::get_cloud_status))
        .route("/api/v1/cloud/settings", post(cloud::update_cloud_settings))
        .merge(
            Router::new()
                .route("/api/v1/cloud/backup/sync", post(cloud::sync_cloud_backup))
                .layer(DefaultBodyLimit::max(20 * 1024 * 1024)),
        )
        .route("/api/v1/chat/backup/export", get(cloud::export_chat_backup))
        .route("/api/v1/chat/ack-delivered", post(cloud::ack_delivered))
        // Zero-Knowledge E2EE Private Key Backup (PIN 6 digits)
        .route(
            "/api/v1/keys/backup",
            post(keys::upsert_key_backup).get(keys::get_key_backup),
        )
        .route(
            "/api/v1/keys/backup/attempt",
            post(keys::record_key_backup_attempt),
        )
        .route("/api/v1/users/me/reactivate", post(cloud::reactivate_account))
        // System Security Notifications
        .route(
            "/api/v1/system-notifications",
            get(system_notifications::list_system_notifications),
        )
        .route(
            "/api/v1/system-notifications/read",
            post(system_notifications::mark_system_notifications_read),
        )
        // Live Streaming Rooms
        .route("/api/v1/live/active", get(live::list_active_live_rooms))
        .route("/api/v1/live/start", post(live::start_live_room))
        .route("/api/v1/live/{id}/end", post(live::end_live_room))
        .route(
            "/api/v1/telemetry/device",
            post(telemetry::upsert_authenticated_device_telemetry),
        )
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            track_activity_and_enforce_grace_period,
        ))
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            require_jwt_auth,
        ));

    let api_v1_router = Router::new()
        .route(
            "/api/telemetry/device/anonymous",
            post(telemetry::upsert_anonymous_device_telemetry),
        )
        .route(
            "/api/v1/telemetry/device/anonymous",
            post(telemetry::upsert_anonymous_device_telemetry),
        )
        .route(
            "/api/telemetry/device",
            post(telemetry::upsert_device_telemetry),
        )
        .route("/api/v1/auth/register", post(auth::register))
        .route("/api/v1/auth/login", post(auth::login))
        .route("/api/v1/auth/appeal", post(auth::submit_appeal))
        .route("/api/v1/auth/refresh", post(auth::refresh))
        .route(
            "/api/v1/auth/device-accounts/remove",
            post(auth::unlink_device_account),
        )
        .route(
            "/api/v1/auth/biometric/challenge",
            post(biometric::create_biometric_challenge),
        )
        .route(
            "/api/v1/auth/biometric/login",
            post(biometric::biometric_login),
        )
        .route(
            "/api/v1/auth/biometric/reset-password",
            post(biometric::biometric_reset_password),
        )
        .route(
            "/api/v1/auth/forgot-password/request",
            post(auth::forgot_password_request),
        )
        .route(
            "/api/v1/auth/forgot-password/verify-otp",
            post(auth::forgot_password_verify_otp),
        )
        .route(
            "/api/v1/auth/forgot-password/reset",
            post(auth::forgot_password_reset),
        )
        .route(
            "/api/v1/auth/forgot-password/confirm",
            post(auth::forgot_password_reset),
        )
        .merge(jwt_protected_router)
        // Kiểm tra thiết bị / tài khoản bị cấm trước khi đi vào mọi endpoint API
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            require_unbanned_device,
        ))
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            verify_zero_trust,
        ))
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            require_supported_app_version,
        ))
        .route_layer(axum_middleware::from_fn(compress_zstd_response))
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            track_api_errors,
        ));

    let cleanup_state = state.clone();
    reports::sync_banned_devices_to_redis(&state).await;
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(60));
        loop {
            interval.tick().await;
            backend_rust::lifecycle_cron::run_breakup_purge_tick(&cleanup_state).await;
        }
    });

    // Dọn dẹp các file `.part` bỏ dở quá 2 giờ trong `uploads/tmp` mỗi 1 giờ
    let tmp_cleanup_state = state.clone();
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(3600));
        loop {
            interval.tick().await;
            match media::purge_stale_video_upload_parts(&tmp_cleanup_state).await {
                Ok(purged) if purged > 0 => {
                    tracing::info!(purged, "Purged stale video upload .part/.json files");
                }
                Err(err) => {
                    tracing::warn!(error = %err, "Failed to purge stale video upload temp files");
                }
                _ => {}
            }
        }
    });

    // Cronjob mỗi 6 giờ: dọn tin nhắn tạm 30 ngày & xử lý vòng đời tài khoản không hoạt động
    let lifecycle_state = state.clone();
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(6 * 3600));
        loop {
            interval.tick().await;
            backend_rust::lifecycle_cron::run_lifecycle_and_cleanup_tick(&lifecycle_state).await;
        }
    });

    // Cronjob mỗi 1 giờ: quét và xóa sạch tài khoản LOCKED_VIOLATION quá 7 ngày chưa có đơn khiếu nại hợp lệ
    let violation_purge_state = state.clone();
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(3600));
        loop {
            interval.tick().await;
            backend_rust::lifecycle_cron::run_violation_account_purge_tick(&violation_purge_state)
                .await;
        }
    });

    // Nhóm API quản trị /api/admin/* được bảo vệ bởi middleware require_admin_auth (ADMIN_MASTER_KEY)
    let admin_api_router = Router::new()
        // Tab 1: Tổng quan & Thiết bị
        .route("/api/admin/overview", get(admin::get_admin_overview))
        .route("/api/admin/devices", get(admin::list_admin_devices))
        .route(
            "/api/admin/devices/{device_id}/ban",
            post(admin::toggle_ban_device),
        )
        .route(
            "/api/admin/devices/{device_id}/alias",
            patch(admin::update_device_alias),
        )
        .route("/api/admin/audit-logs", get(admin::list_admin_audit_logs))
        // Tab 2: Người dùng, Xác thực CCCD, Chặn IP Cloudflare & Phiên Redis
        .route("/api/admin/users", get(admin::list_admin_users))
        .route(
            "/api/admin/users/{user_id}/ban",
            post(admin::toggle_ban_user),
        )
        .route(
            "/api/admin/users/{user_id}/revoke-sessions",
            post(admin::revoke_user_sessions),
        )
        .route(
            "/api/admin/users/{user_id}/reset-password",
            post(admin::reset_user_password),
        )
        .route("/api/admin/ips/ban", post(admin::ban_cloudflare_ip))
        .route("/api/admin/ips/ban/{ip}", delete(admin::unban_cloudflare_ip))
        // Tab 3: Kiểm duyệt Nội dung & Media
        .route(
            "/api/admin/moderation/content",
            get(admin::list_moderation_content),
        )
        .route(
            "/api/admin/moderation/posts/{post_id}",
            delete(admin::admin_delete_post),
        )
        .route(
            "/api/admin/moderation/posts/{post_id}/flag",
            post(admin::admin_flag_post),
        )
        .route(
            "/api/admin/moderation/stories/{story_id}",
            delete(admin::admin_delete_story),
        )
        .route(
            "/api/admin/moderation/cleanup",
            post(admin::admin_cleanup_media),
        )
        // Tab 4: Giám sát Lỗi API & Hệ thống
        .route("/api/admin/system/status", get(admin::get_system_status))
        .route("/api/admin/system/errors", get(admin::list_recent_api_errors))
        .route(
            "/api/admin/system/maintenance",
            post(admin::toggle_maintenance_mode),
        )
        .route(
            "/api/admin/notifications/test",
            post(admin::send_test_notification),
        )
        // Tab 5: Quản lý Bán chuyên (Pro Shop)
        .route("/api/v1/admin/pro-sellers", get(admin::list_admin_pro_sellers))
        .route(
            "/api/v1/admin/pro-sellers/{application_id}/approve",
            post(admin::approve_pro_seller),
        )
        .route(
            "/api/v1/admin/pro-sellers/{application_id}/reject",
            post(admin::reject_pro_seller),
        )
        .route(
            "/api/v1/admin/pro-sellers/{user_id}/revoke",
            post(admin::revoke_pro_seller),
        )
        .route(
            "/api/admin/reports/evidence/{filename}",
            get(reports::serve_admin_evidence),
        )
        .route("/api/v1/admin/reports", get(reports::admin_list_reports))
        .route(
            "/api/v1/admin/reports/{id}/enforce",
            post(reports::admin_enforce_report),
        )
        .route(
            "/api/v1/admin/banned-devices",
            get(reports::admin_list_banned_devices),
        )
        .route(
            "/api/v1/admin/banned-devices/{fingerprint}",
            delete(reports::admin_unban_device),
        )
        .route(
            "/api/v1/admin/cccd-blacklist",
            get(reports::admin_list_cccd_blacklist),
        )
        .route(
            "/api/v1/admin/cccd-blacklist/{hash}",
            delete(reports::admin_remove_cccd_blacklist),
        )
        .route_layer(axum_middleware::from_fn_with_state(
            state.clone(),
            require_admin_auth,
        ));

    let media_music_dir = state.config.media_music_dir.clone();
    let app = Router::new()
        .route("/api/v1/system/status", get(admin::get_public_system_status))
        .route("/admin", get(admin::serve_admin_dashboard))
        .route("/admin/security", get(admin::serve_admin_dashboard))
        .route("/admin/users", get(admin::serve_admin_dashboard))
        .route("/health", get(health_check))
        .route("/api/v1/health", get(health_check))
        .route("/api/v1/device/check", post(reports::check_device))
        .route(
            "/api/v1/app/version-policy",
            get(app_version::get_version_policy),
        )
        .route("/api/v1/music", get(music::list_music))
        .route("/api/music", get(music::list_music))
        .route("/api/v1/music/library", get(music::list_music_library))
        .route("/api/music/library", get(music::list_music_library))
        .route("/api/v1/music/stream/{id}", get(music::stream_music_track))
        .route("/api/v1/music/cover/{id}", get(music::get_music_cover))
        .nest_service("/media/music", ServeDir::new(&media_music_dir))
        .route("/media/{*path}", get(media::serve_signed_media))
        .merge(admin_api_router)
        .merge(api_v1_router)
        .with_state(state);

    let addr = config.socket_addr()?;
    tracing::info!(address = %addr, "Backend server listening");

    let listener = tokio::net::TcpListener::bind(addr)
        .await
        .map_err(|err| AppError::Internal(format!("failed to bind {addr}: {err}")))?;

    axum::serve(
        listener,
        app.into_make_service_with_connect_info::<std::net::SocketAddr>(),
    )
    .await
    .map_err(|err| AppError::Internal(format!("axum server error: {err}")))?;

    Ok(())
}

async fn health_check(
    State(state): State<AppState>,
) -> (
    StatusCode,
    [(axum::http::header::HeaderName, axum::http::HeaderValue); 1],
    Json<ApiResponse<HealthData>>,
) {
    let health = state.db.check_health().await;
    let date_header = axum::http::HeaderValue::from_str(
        &chrono::Utc::now()
            .format("%a, %d %b %Y %H:%M:%S GMT")
            .to_string(),
    )
    .unwrap_or_else(|_| axum::http::HeaderValue::from_static("Thu, 01 Jan 1970 00:00:00 GMT"));
    let headers = [(axum::http::header::DATE, date_header)];
    if health.postgres.connected && health.redis.connected {
        (StatusCode::OK, headers, Json(ApiResponse::ok(health)))
    } else {
        (
            StatusCode::SERVICE_UNAVAILABLE,
            headers,
            Json(ApiResponse {
                success: false,
                data: Some(health),
                error_code: Some("ERR_SERVICE_UNAVAILABLE".to_string()),
                message: Some(
                    "One or more infrastructure dependencies are unavailable".to_string(),
                ),
            }),
        )
    }
}
