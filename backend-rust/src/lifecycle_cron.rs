use std::path::PathBuf;

use sqlx::Row;
use uuid::Uuid;

use crate::state::AppState;

fn resolve_any_upload_disk_path(upload_dir: &std::path::Path, url: &str) -> Option<PathBuf> {
    crate::storage::resolve_object_key_disk_path(upload_dir, url)
}

fn build_lifecycle_mailer(
    config: &crate::config::AppConfig,
) -> Result<(lettre::message::Mailbox, lettre::AsyncSmtpTransport<lettre::Tokio1Executor>), String> {
    use lettre::{
        message::Mailbox,
        transport::smtp::authentication::Credentials,
        AsyncSmtpTransport, Tokio1Executor,
    };

    if config.smtp_user.trim().is_empty() || config.smtp_pass.trim().is_empty() {
        return Err("SMTP_USER or SMTP_PASS is not configured".to_string());
    }

    let from_mailbox: Mailbox = format!("{} <{}>", config.smtp_from_name, config.smtp_user)
        .parse()
        .map_err(|err| format!("Invalid SMTP from address: {err}"))?;

    let creds = Credentials::new(config.smtp_user.clone(), config.smtp_pass.clone());
    let mailer = AsyncSmtpTransport::<Tokio1Executor>::starttls_relay(&config.smtp_host)
        .map_err(|err| format!("Failed to initialize SMTP relay: {err}"))?
        .port(config.smtp_port)
        .credentials(creds)
        .build();

    Ok((from_mailbox, mailer))
}

async fn send_lifecycle_email_with_mailer(
    mailer: &lettre::AsyncSmtpTransport<lettre::Tokio1Executor>,
    from_mailbox: &lettre::message::Mailbox,
    to_email: &str,
    subject: &str,
    body: String,
) -> Result<(), String> {
    use lettre::{message::Mailbox, AsyncTransport, Message};

    let to_mailbox: Mailbox = to_email
        .parse()
        .map_err(|err| format!("Invalid recipient email address: {err}"))?;

    let email = Message::builder()
        .from(from_mailbox.clone())
        .to(to_mailbox)
        .subject(subject)
        .body(body)
        .map_err(|err| format!("Failed to build email message: {err}"))?;

    mailer
        .send(email)
        .await
        .map_err(|err| format!("SMTP send failed: {err}"))?;

    Ok(())
}

/// Task A: Purge temporary 30-day messages (`expires_at <= NOW() AND is_encrypted_backup = FALSE`).
async fn purge_expired_temp_messages(state: &AppState) -> u64 {
    let mut total_deleted: u64 = 0;

    loop {
        let rows = match sqlx::query(
            "WITH expired AS ( \
                 SELECT id FROM messages \
                 WHERE expires_at <= NOW() AND is_encrypted_backup = FALSE \
                 LIMIT 500 \
             ) \
             DELETE FROM messages m \
             USING expired e \
             WHERE m.id = e.id \
             RETURNING m.ciphertext, m.encrypted_payload",
        )
        .fetch_all(&state.db.pg_pool)
        .await
        {
            Ok(rows) => rows,
            Err(err) => {
                tracing::warn!(error = %err, "Failed to purge expired temporary messages");
                break;
            }
        };

        if rows.is_empty() {
            break;
        }

        total_deleted += rows.len() as u64;
        for row in rows {
            let ciphertext: String = row.try_get("ciphertext").unwrap_or_default();
            let encrypted_payload: Option<String> = row.try_get("encrypted_payload").ok().flatten();
            for candidate in [Some(ciphertext.as_str()), encrypted_payload.as_deref()]
                .into_iter()
                .flatten()
            {
                if let Some(disk_path) =
                    resolve_any_upload_disk_path(&state.config.upload_dir, candidate)
                {
                    let _ = tokio::fs::remove_file(disk_path).await;
                }
            }
        }
    }

    total_deleted
}

/// Task B.1 & B.2: Warn inactive users (83d unverified / 173d verified) and lock at 90d / 180d.
async fn process_inactivity_warnings_and_locks(state: &AppState) {
    let shared_mailer = build_lifecycle_mailer(&state.config);

    // 1. Warnings (83 days unverified, 173 days verified)
    if let Ok(warn_rows) = sqlx::query(
        "SELECT id, username, email, is_verified_real_user \
         FROM users \
         WHERE account_status = 'active' \
           AND inactivity_warned_at IS NULL \
           AND ( \
               (is_verified_real_user = FALSE AND last_active_at <= NOW() - INTERVAL '83 days') \
               OR (is_verified_real_user = TRUE AND last_active_at <= NOW() - INTERVAL '173 days') \
           ) \
         LIMIT 200",
    )
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in warn_rows {
            let Ok(user_id) = row.try_get::<Uuid, _>("id") else {
                continue;
            };
            let username: String = row.try_get("username").unwrap_or_default();
            let email: Option<String> = row.try_get("email").ok().flatten();
            let is_verified: bool = row.try_get("is_verified_real_user").unwrap_or(false);
            let lock_days = if is_verified { 180 } else { 90 };

            if let Some(to_email) = email.as_deref().map(str::trim).filter(|e| !e.is_empty()) {
                match &shared_mailer {
                    Ok((from_mailbox, mailer)) => {
                        let body = format!(
                            "Xin chào {username},\n\n\
                            Tài khoản Meyin của bạn đã không hoạt động trong thời gian dài.\n\
                            Nếu không có hoạt động đăng nhập mới, tài khoản sẽ tự động chuyển sang trạng thái khóa tạm thời sau 7 ngày nữa (mốc {lock_days} ngày không hoạt động).\n\n\
                            Vui lòng mở ứng dụng Meyin và đăng nhập để duy trì tài khoản.\n\n\
                            Trân trọng,\n\
                            Đội ngũ Meyin"
                        );
                        if let Err(err) = send_lifecycle_email_with_mailer(
                            mailer,
                            from_mailbox,
                            to_email,
                            "[Meyin] Cảnh báo tài khoản sắp bị khóa do không hoạt động",
                            body,
                        )
                        .await
                        {
                            tracing::warn!(%user_id, error = %err, "Failed to send inactivity warning email");
                        }
                    }
                    Err(err) => {
                        tracing::warn!(%user_id, error = %err, "Skipping inactivity warning email: mailer unavailable");
                    }
                }
            }

            let _ = sqlx::query("UPDATE users SET inactivity_warned_at = NOW() WHERE id = $1")
                .bind(user_id)
                .execute(&state.db.pg_pool)
                .await;
        }
    }

    // 2. Locks (90 days unverified, 180 days verified) — bounded batch of 200 per pass
    if let Ok(lock_rows) = sqlx::query(
        "WITH candidates AS ( \
             SELECT id FROM users \
             WHERE account_status = 'active' \
               AND ( \
                   (is_verified_real_user = FALSE AND last_active_at <= NOW() - INTERVAL '90 days') \
                   OR (is_verified_real_user = TRUE AND last_active_at <= NOW() - INTERVAL '180 days') \
               ) \
             LIMIT 200 \
         ) \
         UPDATE users u \
         SET account_status = 'locked_inactive', locked_at = NOW() \
         FROM candidates c \
         WHERE u.id = c.id \
         RETURNING u.id, u.username, u.email",
    )
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in lock_rows {
            let Ok(user_id) = row.try_get::<Uuid, _>("id") else {
                continue;
            };
            let username: String = row.try_get("username").unwrap_or_default();
            let email: Option<String> = row.try_get("email").ok().flatten();

            if let Some(to_email) = email.as_deref().map(str::trim).filter(|e| !e.is_empty()) {
                match &shared_mailer {
                    Ok((from_mailbox, mailer)) => {
                        let body = format!(
                            "Xin chào {username},\n\n\
                            Tài khoản Meyin của bạn đã chuyển sang trạng thái khóa tạm thời do không hoạt động.\n\
                            Bạn có 7 ngày ân hạn để đăng nhập lại, tải về bản sao lưu tin nhắn/media hoặc kích hoạt lại tài khoản.\n\
                            Sau 7 ngày ân hạn, toàn bộ dữ liệu tài khoản sẽ bị xóa vĩnh viễn.\n\n\
                            Trân trọng,\n\
                            Đội ngũ Meyin"
                        );
                        if let Err(err) = send_lifecycle_email_with_mailer(
                            mailer,
                            from_mailbox,
                            to_email,
                            "[Meyin] Tài khoản đã bị khóa tạm thời - Thời gian ân hạn 7 ngày",
                            body,
                        )
                        .await
                        {
                            tracing::warn!(%user_id, error = %err, "Failed to send account locked grace-period email");
                        }
                    }
                    Err(err) => {
                        tracing::warn!(%user_id, error = %err, "Skipping account locked grace-period email: mailer unavailable");
                    }
                }
            }
        }
    }
}

async fn collect_user_media_paths(state: &AppState, user_id: Uuid) -> Vec<PathBuf> {
    let mut paths = Vec::new();
    let upload_dir = &state.config.upload_dir;

    if let Ok(Some(row)) = sqlx::query("SELECT avatar_url, cover_url FROM users WHERE id = $1")
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await
    {
        for col in ["avatar_url", "cover_url"] {
            if let Ok(Some(url)) = row.try_get::<Option<String>, _>(col)
                && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                    paths.push(p);
                }
        }
    }

    if let Ok(rows) = sqlx::query(
        "SELECT video_url, video_thumbnail_url, image_urls FROM posts WHERE author_id = $1",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            for col in ["video_url", "video_thumbnail_url"] {
                if let Ok(Some(url)) = row.try_get::<Option<String>, _>(col)
                    && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                        paths.push(p);
                    }
            }
            if let Ok(imgs) = row.try_get::<sqlx::types::Json<Vec<String>>, _>("image_urls") {
                for url in imgs.0 {
                    if let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                        paths.push(p);
                    }
                }
            }
        }
    }

    if let Ok(rows) =
        sqlx::query("SELECT media_url, thumbnail_url FROM stories WHERE author_id = $1")
            .bind(user_id)
            .fetch_all(&state.db.pg_pool)
            .await
    {
        for row in rows {
            for col in ["media_url", "thumbnail_url"] {
                if let Ok(Some(url)) = row.try_get::<Option<String>, _>(col)
                    && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                        paths.push(p);
                    }
            }
        }
    }

    if let Ok(rows) = sqlx::query(
        "SELECT image_urls, video_url, video_thumbnail_url, file_url \
         FROM group_messages_or_posts \
         WHERE author_id = $1",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            for col in ["video_url", "video_thumbnail_url", "file_url"] {
                if let Ok(Some(url)) = row.try_get::<Option<String>, _>(col)
                    && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url)
                {
                    paths.push(p);
                }
            }
            if let Ok(imgs) = row.try_get::<sqlx::types::Json<Vec<String>>, _>("image_urls") {
                for url in imgs.0 {
                    if let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                        paths.push(p);
                    }
                }
            }
        }
    }

    if let Ok(rows) =
        sqlx::query("SELECT media_urls FROM market_items WHERE seller_id = $1")
            .bind(user_id)
            .fetch_all(&state.db.pg_pool)
            .await
    {
        for row in rows {
            if let Ok(imgs) = row.try_get::<sqlx::types::Json<Vec<String>>, _>("media_urls") {
                for url in imgs.0 {
                    if let Some(p) = resolve_any_upload_disk_path(upload_dir, &url) {
                        paths.push(p);
                    }
                }
            }
        }
    }

    if let Ok(rows) = sqlx::query(
        "SELECT ciphertext, encrypted_payload FROM messages WHERE sender_id = $1 OR receiver_id = $1",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            let ciphertext: String = row.try_get("ciphertext").unwrap_or_default();
            let encrypted_payload: Option<String> = row.try_get("encrypted_payload").ok().flatten();
            for candidate in [Some(ciphertext.as_str()), encrypted_payload.as_deref()]
                .into_iter()
                .flatten()
            {
                if let Some(p) = resolve_any_upload_disk_path(upload_dir, candidate) {
                    paths.push(p);
                }
            }
        }
    }

    if let Ok(rows) =
        sqlx::query("SELECT image_url FROM moments WHERE author_id = $1")
            .bind(user_id)
            .fetch_all(&state.db.pg_pool)
            .await
    {
        for row in rows {
            if let Ok(url) = row.try_get::<String, _>("image_url")
                && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url)
            {
                paths.push(p);
            }
        }
    }

    if let Ok(rows) = sqlx::query(
        "SELECT image_url, file_path FROM conversation_background_images WHERE uploaded_by = $1",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            if let Ok(url) = row.try_get::<String, _>("image_url")
                && let Some(p) = resolve_any_upload_disk_path(upload_dir, &url)
            {
                paths.push(p);
            } else if let Ok(fp) = row.try_get::<String, _>("file_path") {
                let candidate = PathBuf::from(fp.trim());
                if candidate.starts_with(upload_dir) {
                    paths.push(candidate);
                }
            }
        }
    }

    paths
}

/// Task B.3: Hard delete ONLY `locked_violation` accounts whose 7-day appeal window has expired
/// without a pending/approved appeal. `locked_inactive` accounts are preserved.
async fn hard_delete_expired_violation_accounts(state: &AppState) -> u64 {
    let user_ids: Vec<Uuid> = match sqlx::query_scalar(
        "SELECT u.id FROM users u \
         WHERE LOWER(u.account_status) = 'locked_violation' \
           AND u.locked_at IS NOT NULL \
           AND u.locked_at <= NOW() - INTERVAL '7 days' \
           AND NOT EXISTS ( \
               SELECT 1 FROM account_appeals a \
               WHERE a.user_id = u.id \
                 AND a.status IN ('PENDING', 'APPROVED') \
           ) \
         LIMIT 100",
    )
    .fetch_all(&state.db.pg_pool)
    .await
    {
        Ok(ids) => ids,
        Err(err) => {
            tracing::warn!(error = %err, "Failed to query expired locked_violation accounts");
            return 0;
        }
    };

    let mut deleted_count: u64 = 0;

    for user_id in user_ids {
        let media_paths = collect_user_media_paths(state, user_id).await;

        let mut tx = match state.db.pg_pool.begin().await {
            Ok(tx) => tx,
            Err(err) => {
                tracing::error!(%user_id, error = %err, "Failed to begin hard delete transaction");
                continue;
            }
        };

        // Delete child records in dependency order before deleting from `users` (releases `cccd_hash`)
        let steps: &[&str] = &[
            "DELETE FROM notifications WHERE recipient_id = $1 OR actor_id = $1",
            "DELETE FROM post_bookmarks WHERE user_id = $1 OR post_id IN (SELECT id FROM posts WHERE author_id = $1)",
            "DELETE FROM account_appeals WHERE user_id = $1",
            "DELETE FROM story_views WHERE viewer_id = $1 OR story_id IN (SELECT id FROM stories WHERE author_id = $1)",
            "DELETE FROM story_reactions WHERE user_id = $1 OR story_id IN (SELECT id FROM stories WHERE author_id = $1)",
            "DELETE FROM moment_reactions WHERE user_id = $1 OR moment_id IN (SELECT id FROM moments WHERE author_id = $1)",
            "DELETE FROM moments WHERE author_id = $1",
            "DELETE FROM moment_friends WHERE user_id = $1 OR friend_id = $1",
            "DELETE FROM conversation_background_images WHERE uploaded_by = $1",
            "DELETE FROM comment_reactions WHERE user_id = $1 OR comment_id IN (SELECT id FROM post_comments WHERE author_id = $1)",
            "DELETE FROM post_reactions WHERE user_id = $1 OR post_id IN (SELECT id FROM posts WHERE author_id = $1)",
            "DELETE FROM post_comments WHERE author_id = $1 OR post_id IN (SELECT id FROM posts WHERE author_id = $1)",
            "DELETE FROM message_reactions WHERE user_id = $1 OR message_id IN (SELECT id FROM messages WHERE sender_id = $1 OR receiver_id = $1) OR message_id IN (SELECT id FROM group_messages_or_posts WHERE author_id = $1 OR group_id IN (SELECT id FROM groups WHERE owner_id = $1))",
            "DELETE FROM conversation_archives WHERE user_id = $1 OR (conversation_type = 'DIRECT' AND target_id = $1) OR (conversation_type = 'GROUP' AND target_id IN (SELECT id FROM groups WHERE owner_id = $1))",
            "DELETE FROM conversation_participants WHERE user_id = $1 OR (conversation_type = 'DIRECT' AND target_id = $1) OR (conversation_type = 'GROUP' AND target_id IN (SELECT id FROM groups WHERE owner_id = $1))",
            "DELETE FROM group_entry_comments WHERE author_id = $1 OR entry_id IN (SELECT id FROM group_messages_or_posts WHERE author_id = $1 OR group_id IN (SELECT id FROM groups WHERE owner_id = $1))",
            "DELETE FROM group_messages_or_posts WHERE author_id = $1 OR group_id IN (SELECT id FROM groups WHERE owner_id = $1)",
            "DELETE FROM group_members WHERE user_id = $1 OR group_id IN (SELECT id FROM groups WHERE owner_id = $1)",
            "DELETE FROM groups WHERE owner_id = $1",
            "DELETE FROM messages WHERE sender_id = $1 OR receiver_id = $1",
            "DELETE FROM stories WHERE author_id = $1",
            "DELETE FROM seller_reviews WHERE seller_id = $1 OR reviewer_id = $1",
            "DELETE FROM pro_seller_applications WHERE user_id = $1",
            "DELETE FROM market_items WHERE seller_id = $1",
            "DELETE FROM posts WHERE author_id = $1",
            "DELETE FROM friendships WHERE requester_id = $1 OR addressee_id = $1",
            "DELETE FROM couple_memories WHERE created_by = $1 OR couple_id IN (SELECT id FROM couples WHERE user_1_id = $1 OR user_2_id = $1)",
            "DELETE FROM couples WHERE user_1_id = $1 OR user_2_id = $1",
            "DELETE FROM user_reports WHERE reporter_id = $1 OR reported_user_id = $1",
            "DELETE FROM user_moods WHERE user_id = $1",
            "DELETE FROM user_locations WHERE user_id = $1",
            "DELETE FROM user_login_devices WHERE user_id = $1",
            "DELETE FROM user_biometric_keys WHERE user_id = $1",
            "DELETE FROM user_sessions WHERE user_id = $1",
            "DELETE FROM device_accounts WHERE user_id = $1",
            "DELETE FROM user_devices WHERE user_id = $1",
            "DELETE FROM user_blocks WHERE blocker_id = $1 OR blocked_id = $1",
            "DELETE FROM users WHERE id = $1",
        ];

        let mut tx_ok = true;
        for query_sql in steps {
            if let Err(err) = sqlx::query(query_sql).bind(user_id).execute(&mut *tx).await {
                tracing::error!(%user_id, query = %query_sql, error = %err, "Hard delete step failed");
                tx_ok = false;
                break;
            }
        }

        if tx_ok {
            if let Err(err) = tx.commit().await {
                tracing::error!(%user_id, error = %err, "Failed to commit hard delete transaction");
                continue;
            }
            deleted_count += 1;
            for path in media_paths {
                if let Err(err) = tokio::fs::remove_file(&path).await
                    && err.kind() != std::io::ErrorKind::NotFound
                {
                    tracing::warn!(%user_id, path = %path.display(), error = %err, "Failed to remove deleted user media file");
                }
            }
            let mut conn = state.db.redis_conn.clone();
            if let Err(err) = redis::cmd("DEL")
                .arg(format!("presence:{user_id}"))
                .arg(format!("user_activity_debounce:{user_id}"))
                .arg(format!("user_account_status:{user_id}"))
                .arg(format!("ban_check:user:{user_id}"))
                .query_async::<i64>(&mut conn)
                .await
            {
                tracing::warn!(%user_id, error = %err, "Failed to clear Redis keys after hard delete");
            }
            tracing::info!(%user_id, "Hard-deleted expired locked_violation account and media");
        } else if let Err(err) = tx.rollback().await {
            tracing::warn!(%user_id, error = %err, "Failed to rollback hard delete transaction");
        }
    }

    deleted_count
}

pub async fn run_breakup_purge_tick(state: &AppState) {
    match crate::handlers::couple::purge_expired_breakups(state).await {
        Ok(purged) if purged > 0 => {
            tracing::info!(purged, "Purged expired pending couple breakups");
        }
        Err(err) => {
            tracing::warn!(error = %err, "Failed to sweep expired couple breakups");
        }
        _ => {}
    }
}

pub async fn run_violation_account_purge_tick(state: &AppState) {
    let hard_deleted = hard_delete_expired_violation_accounts(state).await;
    if hard_deleted > 0 {
        tracing::info!(hard_deleted, "Hard-deleted expired locked_violation accounts (>7 days without appeal)");
    }
}

/// Task C: Purge expired biometric `auth_challenges` (`expires_at < NOW()`).
pub async fn purge_expired_auth_challenges(state: &AppState) -> u64 {
    match sqlx::query("DELETE FROM auth_challenges WHERE expires_at < NOW()")
        .execute(&state.db.pg_pool)
        .await
    {
        Ok(res) => res.rows_affected(),
        Err(err) => {
            tracing::warn!(error = %err, "Failed to purge expired auth_challenges");
            0
        }
    }
}

pub async fn run_lifecycle_and_cleanup_tick(state: &AppState) {
    let purged_msgs = purge_expired_temp_messages(state).await;
    if purged_msgs > 0 {
        tracing::info!(purged_msgs, "Purged expired 30-day temporary messages");
    }

    let purged_challenges = purge_expired_auth_challenges(state).await;
    if purged_challenges > 0 {
        tracing::info!(purged_challenges, "Purged expired auth_challenges");
    }

    process_inactivity_warnings_and_locks(state).await;
}

#[cfg(test)]
mod tests {
    use std::path::Path;
    use super::resolve_any_upload_disk_path;

    #[test]
    fn resolve_any_upload_disk_path_rejects_traversal_and_empty_inputs() {
        let base = Path::new("/tmp/meyin_uploads");
        assert!(resolve_any_upload_disk_path(base, "").is_none());
        assert!(resolve_any_upload_disk_path(base, "../../../etc/passwd").is_none());
    }
}
