use std::{
    collections::{HashMap, VecDeque},
    sync::OnceLock,
};

use chrono::{DateTime, Duration, Utc};
use sha2::{Digest, Sha256};
use tokio::sync::RwLock;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    state::AppState,
};

pub const SPAM_RATE_LIMIT_MAX: usize = 30;
pub const SPAM_RATE_WINDOW_SECS: i64 = 60;
pub const SPAM_MAX_CONSECUTIVE_DUPLICATES: usize = 5;
pub const SPAM_BAN_DURATION_SECS: i64 = 300;
const DUP_TRACK_TTL_SECS: i64 = 600;
const IN_MEMORY_PRUNE_THRESHOLD: usize = 4096;

#[derive(Debug, Default)]
struct InMemorySpamEntry {
    banned_until: Option<i64>,
    timestamps: VecDeque<i64>,
    last_hash: Option<String>,
    duplicate_streak: usize,
}

#[derive(Debug, Default)]
struct InMemoryRateBucket {
    timestamps: VecDeque<i64>,
    expires_at: i64,
}

static IN_MEMORY_SPAM_TRACKER: OnceLock<RwLock<HashMap<Uuid, InMemorySpamEntry>>> = OnceLock::new();
static IN_MEMORY_RATE_LIMITS: OnceLock<RwLock<HashMap<String, InMemoryRateBucket>>> =
    OnceLock::new();

fn memory_tracker() -> &'static RwLock<HashMap<Uuid, InMemorySpamEntry>> {
    IN_MEMORY_SPAM_TRACKER.get_or_init(|| RwLock::new(HashMap::new()))
}

fn memory_rate_limits() -> &'static RwLock<HashMap<String, InMemoryRateBucket>> {
    IN_MEMORY_RATE_LIMITS.get_or_init(|| RwLock::new(HashMap::new()))
}

const RATE_LIMIT_LUA: &str = r#"
local c = redis.call('INCR', KEYS[1])
if c == 1 then
    redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
else
    local ttl = redis.call('TTL', KEYS[1])
    if ttl < 0 then
        redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
    end
end
return c
"#;

fn rate_limit_script() -> &'static redis::Script {
    static SCRIPT: OnceLock<redis::Script> = OnceLock::new();
    SCRIPT.get_or_init(|| redis::Script::new(RATE_LIMIT_LUA))
}

/// Sliding/fixed-window Redis rate limiter with in-memory fallback when Redis is unavailable.
pub async fn check_redis_rate_limit(
    state: &AppState,
    bucket_key: &str,
    max_requests: i64,
    window_secs: i64,
    error_message: &str,
) -> AppResult<()> {
    let max_req = max_requests.max(1);
    let win_secs = window_secs.max(1);

    let mut conn = state.db.redis_conn.clone();
    if let Ok(count) = rate_limit_script()
        .key(bucket_key)
        .arg(win_secs)
        .invoke_async::<i64>(&mut conn)
        .await
    {
        if count > max_req {
            return Err(AppError::TooManyRequests(error_message.to_string()));
        }
        return Ok(());
    }

    let now_ts = Utc::now().timestamp();
    let cutoff = now_ts - win_secs;
    let mut guard = memory_rate_limits().write().await;
    if guard.len() > IN_MEMORY_PRUNE_THRESHOLD {
        guard.retain(|_, bucket| bucket.expires_at > now_ts);
    }
    let entry = guard.entry(bucket_key.to_string()).or_default();
    while let Some(&front) = entry.timestamps.front() {
        if front <= cutoff {
            entry.timestamps.pop_front();
        } else {
            break;
        }
    }
    if i64::try_from(entry.timestamps.len()).unwrap_or(i64::MAX) >= max_req {
        return Err(AppError::TooManyRequests(error_message.to_string()));
    }
    entry.timestamps.push_back(now_ts);
    let candidate_expiry = now_ts.saturating_add(win_secs);
    if candidate_expiry > entry.expires_at {
        entry.expires_at = candidate_expiry;
    }
    Ok(())
}

fn format_ban_message(unlock_ts: i64, now_ts: i64) -> String {
    let remaining_secs = (unlock_ts - now_ts).max(1);
    let unlock_utc = DateTime::<Utc>::from_timestamp(unlock_ts, 0).unwrap_or_else(Utc::now);
    let unlock_vn = unlock_utc + Duration::hours(7);
    format!(
        "Bạn đã gửi tin nhắn quá nhanh hoặc lặp lại nội dung giống nhau quá nhiều lần. Quyền gửi tin nhắn bị khóa trong 5 phút (mở khóa lúc {} UTC+7, còn {} giây).",
        unlock_vn.format("%H:%M:%S %d/%m/%Y"),
        remaining_secs
    )
}

fn hash_content_fingerprint(fingerprint: &str) -> String {
    hex::encode(Sha256::digest(fingerprint.trim().as_bytes()))
}

async fn check_chat_spam_in_memory(
    user_id: Uuid,
    content_hash: Option<&str>,
    now_ts: i64,
) -> AppResult<()> {
    let mut guard = memory_tracker().write().await;

    if guard.len() > IN_MEMORY_PRUNE_THRESHOLD {
        let cutoff = now_ts - DUP_TRACK_TTL_SECS;
        guard.retain(|_, entry| {
            entry.banned_until.is_some_and(|u| u > now_ts)
                || entry.timestamps.back().is_some_and(|t| *t >= cutoff)
        });
    }

    let entry = guard.entry(user_id).or_default();

    if let Some(unlock_ts) = entry.banned_until {
        if unlock_ts > now_ts {
            return Err(AppError::TooManyRequests(format_ban_message(
                unlock_ts, now_ts,
            )));
        }
        entry.banned_until = None;
    }

    let window_start = now_ts - SPAM_RATE_WINDOW_SECS;
    while let Some(&front) = entry.timestamps.front() {
        if front <= window_start {
            entry.timestamps.pop_front();
        } else {
            break;
        }
    }
    entry.timestamps.push_back(now_ts);

    if entry.timestamps.len() >= SPAM_RATE_LIMIT_MAX {
        let unlock_ts = now_ts + SPAM_BAN_DURATION_SECS;
        entry.banned_until = Some(unlock_ts);
        entry.timestamps.clear();
        entry.last_hash = None;
        entry.duplicate_streak = 0;
        return Err(AppError::TooManyRequests(format_ban_message(
            unlock_ts, now_ts,
        )));
    }

    if let Some(hash) = content_hash {
        if entry.last_hash.as_deref() == Some(hash) {
            entry.duplicate_streak += 1;
        } else {
            entry.last_hash = Some(hash.to_string());
            entry.duplicate_streak = 1;
        }

        if entry.duplicate_streak > SPAM_MAX_CONSECUTIVE_DUPLICATES {
            let unlock_ts = now_ts + SPAM_BAN_DURATION_SECS;
            entry.banned_until = Some(unlock_ts);
            entry.timestamps.clear();
            entry.last_hash = None;
            entry.duplicate_streak = 0;
            return Err(AppError::TooManyRequests(format_ban_message(
                unlock_ts, now_ts,
            )));
        }
    }

    Ok(())
}

const CHAT_SPAM_LUA: &str = r#"
local ban_key = KEYS[1]
local rate_key = KEYS[2]
local dup_key = KEYS[3]
local now_ts = tonumber(ARGV[1])
local rate_max = tonumber(ARGV[2])
local rate_window = tonumber(ARGV[3])
local dup_max = tonumber(ARGV[4])
local ban_secs = tonumber(ARGV[5])
local dup_ttl = tonumber(ARGV[6])
local content_hash = ARGV[7]

local banned_raw = redis.call('GET', ban_key)
if banned_raw then
    local unlock_ts = tonumber(banned_raw)
    if unlock_ts and unlock_ts > now_ts then
        return unlock_ts
    end
end

local count = redis.call('INCR', rate_key)
if count == 1 then
    redis.call('EXPIRE', rate_key, rate_window)
else
    local ttl = redis.call('TTL', rate_key)
    if ttl < 0 then
        redis.call('EXPIRE', rate_key, rate_window)
    end
end

if count >= rate_max then
    local unlock_ts = now_ts + ban_secs
    redis.call('SET', ban_key, tostring(unlock_ts), 'EX', ban_secs)
    redis.call('DEL', rate_key, dup_key)
    return unlock_ts
end

if content_hash ~= '' then
    local prev_raw = redis.call('GET', dup_key)
    local next_streak = 1
    if prev_raw then
        local sep = string.find(prev_raw, ':', 1, true)
        if sep then
            local prev_hash = string.sub(prev_raw, 1, sep - 1)
            local prev_streak = tonumber(string.sub(prev_raw, sep + 1)) or 1
            if prev_hash == content_hash then
                next_streak = prev_streak + 1
            end
        end
    end

    if next_streak > dup_max then
        local unlock_ts = now_ts + ban_secs
        redis.call('SET', ban_key, tostring(unlock_ts), 'EX', ban_secs)
        redis.call('DEL', rate_key, dup_key)
        return unlock_ts
    end

    redis.call('SET', dup_key, content_hash .. ':' .. tostring(next_streak), 'EX', dup_ttl)
end

return 0
"#;

fn chat_spam_script() -> &'static redis::Script {
    static SCRIPT: OnceLock<redis::Script> = OnceLock::new();
    SCRIPT.get_or_init(|| redis::Script::new(CHAT_SPAM_LUA))
}

async fn check_chat_spam_redis(
    state: &AppState,
    user_id: Uuid,
    content_hash: Option<&str>,
    now_ts: i64,
) -> Result<AppResult<()>, redis::RedisError> {
    let mut conn = state.db.redis_conn.clone();

    let ban_key = format!("chat_spam:ban:{user_id}");
    let rate_key = format!("chat_spam:rate:{user_id}");
    let dup_key = format!("chat_spam:dup:{user_id}");

    let unlock_ts: i64 = chat_spam_script()
        .key(&ban_key)
        .key(&rate_key)
        .key(&dup_key)
        .arg(now_ts)
        .arg(i64::try_from(SPAM_RATE_LIMIT_MAX).unwrap_or(30))
        .arg(SPAM_RATE_WINDOW_SECS)
        .arg(i64::try_from(SPAM_MAX_CONSECUTIVE_DUPLICATES).unwrap_or(5))
        .arg(SPAM_BAN_DURATION_SECS)
        .arg(DUP_TRACK_TTL_SECS)
        .arg(content_hash.unwrap_or(""))
        .invoke_async(&mut conn)
        .await?;

    if unlock_ts > 0 {
        return Ok(Err(AppError::TooManyRequests(format_ban_message(
            unlock_ts, now_ts,
        ))));
    }

    Ok(Ok(()))
}

/// Enforces chat anti-spam rules per `user_id` (Redis primary with in-memory fallback):
/// - >= 30 messages within 60 seconds -> 5-minute lock (HTTP 429)
/// - > 5 consecutive identical messages -> 5-minute lock (HTTP 429)
pub async fn check_chat_spam(
    state: &AppState,
    user_id: Uuid,
    content_fingerprint: &str,
) -> AppResult<()> {
    let now_ts = Utc::now().timestamp();
    let trimmed = content_fingerprint.trim();
    let content_hash = if trimmed.is_empty() {
        None
    } else {
        Some(hash_content_fingerprint(trimmed))
    };

    match check_chat_spam_redis(state, user_id, content_hash.as_deref(), now_ts).await {
        Ok(res) => res,
        Err(err) => {
            tracing::warn!(%user_id, error = %err, "Redis spam guard unavailable; falling back to in-memory tracker");
            check_chat_spam_in_memory(user_id, content_hash.as_deref(), now_ts).await
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn memory_spam_guard_blocks_after_5_consecutive_duplicates() {
        let uid = Uuid::new_v4();
        let hash = hash_content_fingerprint("hello spam");
        let base_ts = 1_800_000_000_i64;

        for i in 0..5 {
            assert!(
                check_chat_spam_in_memory(uid, Some(&hash), base_ts + i)
                    .await
                    .is_ok(),
                "message {i} should be allowed"
            );
        }

        let err = check_chat_spam_in_memory(uid, Some(&hash), base_ts + 5)
            .await
            .expect_err("6th consecutive identical message must be blocked");
        assert!(matches!(err, AppError::TooManyRequests(_)));

        // Still locked even with a different message within 5 minutes
        let different_hash = hash_content_fingerprint("different");
        let still_locked = check_chat_spam_in_memory(uid, Some(&different_hash), base_ts + 60)
            .await
            .expect_err("user should remain locked for 5 minutes");
        assert!(matches!(still_locked, AppError::TooManyRequests(_)));

        // Unlocked after 300 seconds
        assert!(
            check_chat_spam_in_memory(uid, Some(&different_hash), base_ts + 306)
                .await
                .is_ok()
        );
    }

    #[tokio::test]
    async fn memory_spam_guard_blocks_30_messages_in_60_seconds() {
        let uid = Uuid::new_v4();
        let base_ts = 1_800_001_000_i64;

        for i in 0..29 {
            let h = hash_content_fingerprint(&format!("msg-{i}"));
            assert!(
                check_chat_spam_in_memory(uid, Some(&h), base_ts + 1)
                    .await
                    .is_ok(),
                "message {i} should be allowed"
            );
        }

        let h30 = hash_content_fingerprint("msg-29");
        let err = check_chat_spam_in_memory(uid, Some(&h30), base_ts + 1)
            .await
            .expect_err("30th message within 60 seconds must trigger 5-minute lock");
        assert!(matches!(err, AppError::TooManyRequests(_)));
    }
}
