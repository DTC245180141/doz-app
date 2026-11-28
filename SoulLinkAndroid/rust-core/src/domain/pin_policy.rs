use argon2::{
    Algorithm, Argon2, Params, PasswordHash, PasswordHasher, PasswordVerifier, Version,
    password_hash::SaltString,
};
use chrono::Utc;
use rand::{RngCore, rngs::OsRng};
use sha2::{Digest, Sha256};

use crate::error::SoulLinkError;
use crate::storage::LocalCacheDb;

const KEY_PIN_ENABLED: &str = "security.pin.enabled";
const KEY_PIN_HASH_V2: &str = "security.pin.hash_v2";
const KEY_PIN_LEGACY_HASH: &str = "security.pin.legacy_sha256_hex";
const KEY_BIOMETRIC_ENABLED: &str = "security.pin.biometric_enabled";
const KEY_AUTO_LOCK_ENABLED: &str = "security.pin.auto_lock_enabled";
const KEY_AUTO_LOCK_TIMEOUT_SECS: &str = "security.pin.timeout_secs";
const KEY_LOCK_REQUESTED: &str = "security.pin.lock_requested";
const KEY_LAST_BG_UNLOCKED_MS: &str = "security.pin.last_unlocked_bg_ms";
const KEY_MIGRATED_V1: &str = "security.pin.migrated_v1";
const KEY_FAILED_ATTEMPTS: &str = "security.pin.failed_attempts";
const KEY_LOCKOUT_UNTIL_MS: &str = "security.pin.lockout_until_ms";

const V2_DOMAIN_PREFIX: &str = "soullink:pin:v2:";
const MAX_PIN_FAILED_ATTEMPTS: i32 = 5;
const PIN_LOCKOUT_DURATION_MS: i64 = 60_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PinAutoLockTimeout {
    Immediate,
    OneMinute,
    FiveMinutes,
}

impl PinAutoLockTimeout {
    pub fn as_secs(self) -> i64 {
        match self {
            Self::Immediate => 0,
            Self::OneMinute => 60,
            Self::FiveMinutes => 300,
        }
    }

    pub fn from_secs(secs: i64) -> Self {
        match secs {
            0 => Self::Immediate,
            1..=60 => Self::OneMinute,
            _ => Self::FiveMinutes,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PinSecurityStateRecord {
    pub has_pin: bool,
    pub pin_enabled: bool,
    pub biometric_enabled: bool,
    pub auto_lock_enabled: bool,
    pub timeout_mode: PinAutoLockTimeout,
    pub timeout_secs: i64,
    pub is_locked: bool,
    pub last_unlocked_background_ms: i64,
    pub migrated_from_legacy: bool,
    pub failed_attempts: i32,
    pub lockout_until_ms: i64,
}

fn sha256_hex(raw: &str) -> String {
    hex::encode(Sha256::digest(raw.as_bytes()))
}

fn argon2id_engine() -> Result<Argon2<'static>, SoulLinkError> {
    let params = Params::new(19_456, 2, 1, Some(32)).map_err(|err| SoulLinkError::Crypto {
        reason: format!("Không thể khởi tạo tham số Argon2id: {err}"),
    })?;
    Ok(Argon2::new(Algorithm::Argon2id, Version::V0x13, params))
}

fn hash_pin_v2(pin: &str) -> Result<String, SoulLinkError> {
    let mut salt_bytes = [0_u8; 16];
    OsRng.fill_bytes(&mut salt_bytes);
    let salt = SaltString::encode_b64(&salt_bytes).map_err(|err| SoulLinkError::Crypto {
        reason: format!("Không thể mã hóa salt Argon2id: {err}"),
    })?;
    let engine = argon2id_engine()?;
    let phc = engine
        .hash_password(pin.trim().as_bytes(), &salt)
        .map_err(|err| SoulLinkError::Crypto {
            reason: format!("Không thể băm mã PIN bằng Argon2id: {err}"),
        })?;
    Ok(phc.to_string())
}

fn verify_pin_argon2id(pin: &str, phc_hash: &str) -> bool {
    let Ok(parsed) = PasswordHash::new(phc_hash.trim()) else {
        return false;
    };
    let Ok(engine) = argon2id_engine() else {
        return false;
    };
    engine
        .verify_password(pin.trim().as_bytes(), &parsed)
        .is_ok()
}

fn hash_pin_legacy_v2_sha256(pin: &str) -> String {
    sha256_hex(&format!("{V2_DOMAIN_PREFIX}{}", pin.trim()))
}

fn hash_pin_legacy(pin: &str) -> String {
    sha256_hex(pin.trim())
}

fn constant_time_str_eq(a: &str, b: &str) -> bool {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    let mut diff = ab.len() ^ bb.len();
    for (&x, &y) in ab.iter().zip(bb.iter()) {
        diff |= usize::from(x ^ y);
    }
    diff == 0
}

fn parse_bool_setting(db: &LocalCacheDb, key: &str, default_val: bool) -> bool {
    match db.get_app_setting(key) {
        Ok(Some(v)) => matches!(v.trim(), "1" | "true" | "TRUE" | "yes"),
        _ => default_val,
    }
}

fn parse_i64_setting(db: &LocalCacheDb, key: &str, default_val: i64) -> i64 {
    match db.get_app_setting(key) {
        Ok(Some(v)) => v.trim().parse::<i64>().unwrap_or(default_val),
        _ => default_val,
    }
}

fn validate_pin_format(pin: &str) -> Result<String, SoulLinkError> {
    let clean = pin.trim();
    if clean.len() < 4 || clean.len() > 8 || !clean.bytes().all(|b| b.is_ascii_digit()) {
        return Err(SoulLinkError::InvalidInput {
            reason: "Mã PIN phải gồm 4–8 chữ số".to_string(),
        });
    }
    Ok(clean.to_string())
}

pub fn get_pin_security_state(db: &LocalCacheDb) -> PinSecurityStateRecord {
    let v2_hash = db
        .get_app_setting(KEY_PIN_HASH_V2)
        .ok()
        .flatten()
        .filter(|s| !s.trim().is_empty());
    let legacy_hash = db
        .get_app_setting(KEY_PIN_LEGACY_HASH)
        .ok()
        .flatten()
        .filter(|s| !s.trim().is_empty());
    let has_pin = v2_hash.is_some() || legacy_hash.is_some();

    let pin_enabled = has_pin && parse_bool_setting(db, KEY_PIN_ENABLED, false);
    let biometric_enabled = pin_enabled && parse_bool_setting(db, KEY_BIOMETRIC_ENABLED, false);
    let auto_lock_enabled = parse_bool_setting(db, KEY_AUTO_LOCK_ENABLED, true);
    let raw_timeout = parse_i64_setting(db, KEY_AUTO_LOCK_TIMEOUT_SECS, 0);
    let timeout_mode = PinAutoLockTimeout::from_secs(raw_timeout);
    let is_locked = pin_enabled && parse_bool_setting(db, KEY_LOCK_REQUESTED, false);
    let last_unlocked_background_ms = parse_i64_setting(db, KEY_LAST_BG_UNLOCKED_MS, 0);
    let migrated_from_legacy = parse_bool_setting(db, KEY_MIGRATED_V1, false);
    let now_ms = Utc::now().timestamp_millis();
    let raw_lockout_until_ms = parse_i64_setting(db, KEY_LOCKOUT_UNTIL_MS, 0);
    let raw_failed = parse_i64_setting(db, KEY_FAILED_ATTEMPTS, 0)
        .clamp(0, i64::from(MAX_PIN_FAILED_ATTEMPTS)) as i32;
    let (failed_attempts, lockout_until_ms) = if raw_lockout_until_ms > now_ms {
        (raw_failed, raw_lockout_until_ms)
    } else if raw_lockout_until_ms > 0 {
        (0, 0)
    } else {
        (raw_failed, 0)
    };

    PinSecurityStateRecord {
        has_pin,
        pin_enabled,
        biometric_enabled,
        auto_lock_enabled,
        timeout_mode,
        timeout_secs: timeout_mode.as_secs(),
        is_locked,
        last_unlocked_background_ms,
        migrated_from_legacy,
        failed_attempts,
        lockout_until_ms,
    }
}

/// Di trú một lần cấu hình PIN/Biometric cũ từ Kotlin DataStore/KeyStore xuống SQLite `settings_repo`.
#[allow(clippy::too_many_arguments)]
pub fn migrate_legacy_pin_settings(
    db: &LocalCacheDb,
    legacy_pin_sha256_hex: Option<String>,
    pin_enabled: bool,
    biometric_enabled: bool,
    auto_lock_enabled: bool,
    timeout_secs: i64,
    last_unlocked_background_ms: i64,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    if parse_bool_setting(db, KEY_MIGRATED_V1, false) {
        return Ok(get_pin_security_state(db));
    }

    if let Some(hex_hash) = legacy_pin_sha256_hex
        .as_deref()
        .map(str::trim)
        .filter(|h| h.len() == 64 && h.bytes().all(|b| b.is_ascii_hexdigit()))
    {
        db.set_app_setting(KEY_PIN_LEGACY_HASH, &hex_hash.to_ascii_lowercase())?;
        db.set_app_setting(KEY_PIN_ENABLED, if pin_enabled { "true" } else { "false" })?;
        db.set_app_setting(
            KEY_BIOMETRIC_ENABLED,
            if pin_enabled && biometric_enabled {
                "true"
            } else {
                "false"
            },
        )?;
    } else {
        db.set_app_setting(KEY_PIN_ENABLED, "false")?;
        db.set_app_setting(KEY_BIOMETRIC_ENABLED, "false")?;
    }

    let timeout_mode = PinAutoLockTimeout::from_secs(timeout_secs);
    db.set_app_setting(
        KEY_AUTO_LOCK_ENABLED,
        if auto_lock_enabled { "true" } else { "false" },
    )?;
    db.set_app_setting(
        KEY_AUTO_LOCK_TIMEOUT_SECS,
        &timeout_mode.as_secs().to_string(),
    )?;
    if last_unlocked_background_ms > 0 {
        db.set_app_setting(
            KEY_LAST_BG_UNLOCKED_MS,
            &last_unlocked_background_ms.to_string(),
        )?;
    }
    db.set_app_setting(KEY_MIGRATED_V1, "true")?;

    Ok(get_pin_security_state(db))
}

pub fn save_new_pin(
    db: &LocalCacheDb,
    new_pin: &str,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    let clean = validate_pin_format(new_pin)?;
    let hash = hash_pin_v2(&clean)?;
    db.set_app_setting(KEY_PIN_HASH_V2, &hash)?;
    let _ = db.remove_app_setting(KEY_PIN_LEGACY_HASH);
    db.set_app_setting(KEY_PIN_ENABLED, "true")?;
    db.set_app_setting(KEY_LOCK_REQUESTED, "false")?;
    db.set_app_setting(KEY_MIGRATED_V1, "true")?;
    let _ = db.remove_app_setting(KEY_FAILED_ATTEMPTS);
    let _ = db.remove_app_setting(KEY_LOCKOUT_UNTIL_MS);
    Ok(get_pin_security_state(db))
}

fn clear_failed_attempts_state(db: &LocalCacheDb) {
    let _ = db.remove_app_setting(KEY_FAILED_ATTEMPTS);
    let _ = db.remove_app_setting(KEY_LOCKOUT_UNTIL_MS);
}

fn record_failed_pin_attempt(db: &LocalCacheDb, now_ms: i64, prev_lockout_until_ms: i64) {
    let prev_attempts = if prev_lockout_until_ms > 0 && now_ms >= prev_lockout_until_ms {
        0
    } else {
        parse_i64_setting(db, KEY_FAILED_ATTEMPTS, 0).clamp(0, i64::from(MAX_PIN_FAILED_ATTEMPTS))
            as i32
    };
    let next_attempts = (prev_attempts + 1).min(MAX_PIN_FAILED_ATTEMPTS);
    let _ = db.set_app_setting(KEY_FAILED_ATTEMPTS, &next_attempts.to_string());
    if next_attempts >= MAX_PIN_FAILED_ATTEMPTS {
        let lockout_until = now_ms + PIN_LOCKOUT_DURATION_MS;
        let _ = db.set_app_setting(KEY_LOCKOUT_UNTIL_MS, &lockout_until.to_string());
    } else {
        let _ = db.remove_app_setting(KEY_LOCKOUT_UNTIL_MS);
    }
}

pub fn verify_pin(db: &LocalCacheDb, input_pin: &str) -> Result<bool, SoulLinkError> {
    let clean = input_pin.trim();
    if clean.is_empty() {
        return Ok(false);
    }

    let now_ms = Utc::now().timestamp_millis();
    let prev_lockout_until_ms = parse_i64_setting(db, KEY_LOCKOUT_UNTIL_MS, 0);
    if prev_lockout_until_ms > now_ms {
        return Ok(false);
    }

    if let Some(expected_v2) = db
        .get_app_setting(KEY_PIN_HASH_V2)?
        .filter(|s| !s.trim().is_empty())
    {
        let trimmed_expected = expected_v2.trim();
        let (ok, needs_argon2_upgrade) = if trimmed_expected.starts_with("$argon2id$") {
            (verify_pin_argon2id(clean, trimmed_expected), false)
        } else {
            let candidate_legacy_v2 = hash_pin_legacy_v2_sha256(clean);
            (
                constant_time_str_eq(&candidate_legacy_v2, trimmed_expected),
                true,
            )
        };
        if ok {
            if needs_argon2_upgrade && let Ok(upgraded) = hash_pin_v2(clean) {
                let _ = db.set_app_setting(KEY_PIN_HASH_V2, &upgraded);
            }
            let _ = db.set_app_setting(KEY_LOCK_REQUESTED, "false");
            clear_failed_attempts_state(db);
        } else {
            record_failed_pin_attempt(db, now_ms, prev_lockout_until_ms);
        }
        return Ok(ok);
    }

    if let Some(expected_legacy) = db
        .get_app_setting(KEY_PIN_LEGACY_HASH)?
        .filter(|s| !s.trim().is_empty())
    {
        let candidate_legacy = hash_pin_legacy(clean);
        if constant_time_str_eq(&candidate_legacy, expected_legacy.trim()) {
            // Tự động nâng cấp hash legacy lên Argon2id kèm salt ngẫu nhiên 16 byte
            if let Ok(upgraded) = hash_pin_v2(clean) {
                let _ = db.set_app_setting(KEY_PIN_HASH_V2, &upgraded);
                let _ = db.remove_app_setting(KEY_PIN_LEGACY_HASH);
            }
            let _ = db.set_app_setting(KEY_LOCK_REQUESTED, "false");
            clear_failed_attempts_state(db);
            return Ok(true);
        }
        record_failed_pin_attempt(db, now_ms, prev_lockout_until_ms);
    }

    Ok(false)
}

pub fn clear_pin(db: &LocalCacheDb) -> Result<PinSecurityStateRecord, SoulLinkError> {
    let _ = db.remove_app_setting(KEY_PIN_HASH_V2);
    let _ = db.remove_app_setting(KEY_PIN_LEGACY_HASH);
    db.set_app_setting(KEY_PIN_ENABLED, "false")?;
    db.set_app_setting(KEY_BIOMETRIC_ENABLED, "false")?;
    db.set_app_setting(KEY_LOCK_REQUESTED, "false")?;
    let _ = db.remove_app_setting(KEY_LAST_BG_UNLOCKED_MS);
    clear_failed_attempts_state(db);
    Ok(get_pin_security_state(db))
}

pub fn set_biometric_unlock_enabled(
    db: &LocalCacheDb,
    enabled: bool,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    let state = get_pin_security_state(db);
    if enabled && !state.pin_enabled {
        return Err(SoulLinkError::InvalidInput {
            reason: "Cần bật khóa PIN trước khi kích hoạt mở khóa sinh trắc học".to_string(),
        });
    }
    db.set_app_setting(
        KEY_BIOMETRIC_ENABLED,
        if enabled { "true" } else { "false" },
    )?;
    Ok(get_pin_security_state(db))
}

pub fn set_auto_lock_enabled(
    db: &LocalCacheDb,
    enabled: bool,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    db.set_app_setting(
        KEY_AUTO_LOCK_ENABLED,
        if enabled { "true" } else { "false" },
    )?;
    Ok(get_pin_security_state(db))
}

pub fn set_auto_lock_timeout(
    db: &LocalCacheDb,
    mode: PinAutoLockTimeout,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    db.set_app_setting(KEY_AUTO_LOCK_TIMEOUT_SECS, &mode.as_secs().to_string())?;
    Ok(get_pin_security_state(db))
}

pub fn mark_app_locked(db: &LocalCacheDb) -> Result<PinSecurityStateRecord, SoulLinkError> {
    let state = get_pin_security_state(db);
    if state.pin_enabled {
        db.set_app_setting(KEY_LOCK_REQUESTED, "true")?;
    }
    Ok(get_pin_security_state(db))
}

pub fn mark_app_unlocked(db: &LocalCacheDb) -> Result<PinSecurityStateRecord, SoulLinkError> {
    db.set_app_setting(KEY_LOCK_REQUESTED, "false")?;
    let _ = db.remove_app_setting(KEY_LAST_BG_UNLOCKED_MS);
    clear_failed_attempts_state(db);
    Ok(get_pin_security_state(db))
}

pub fn record_background_while_unlocked(
    db: &LocalCacheDb,
    now_ms: i64,
) -> Result<PinSecurityStateRecord, SoulLinkError> {
    let ts = if now_ms > 0 {
        now_ms
    } else {
        Utc::now().timestamp_millis()
    };
    db.set_app_setting(KEY_LAST_BG_UNLOCKED_MS, &ts.to_string())?;
    Ok(get_pin_security_state(db))
}

/// Đánh giá liệu khi app quay lại Foreground ở `now_ms` có cần hiện màn khóa PIN/Sinh trắc học hay không.
pub fn evaluate_foreground_lock(db: &LocalCacheDb, now_ms: i64) -> Result<bool, SoulLinkError> {
    let state = get_pin_security_state(db);
    if !state.pin_enabled || !state.has_pin {
        return Ok(false);
    }
    if state.is_locked {
        return Ok(true);
    }
    if !state.auto_lock_enabled {
        return Ok(false);
    }
    if state.last_unlocked_background_ms <= 0 {
        return Ok(false);
    }

    let current = if now_ms > 0 {
        now_ms
    } else {
        Utc::now().timestamp_millis()
    };
    let elapsed_ms = current.saturating_sub(state.last_unlocked_background_ms);
    let threshold_ms = state.timeout_secs.saturating_mul(1000);
    let should_lock = state.timeout_secs == 0 || elapsed_ms >= threshold_ms;
    if should_lock {
        db.set_app_setting(KEY_LOCK_REQUESTED, "true")?;
    } else {
        let _ = db.remove_app_setting(KEY_LAST_BG_UNLOCKED_MS);
    }
    Ok(should_lock)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;
    use uuid::Uuid;

    fn temp_dir() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("soullink_pin_test_{}", Uuid::new_v4()));
        std::fs::create_dir_all(&dir).expect("create temp dir");
        dir
    }

    #[test]
    fn saves_verifies_and_locks_with_timeout_policy() {
        let dir = temp_dir();
        let db = LocalCacheDb::open(&dir).expect("open db");

        let s0 = save_new_pin(&db, "2580").expect("save pin");
        assert!(s0.pin_enabled);
        assert!(verify_pin(&db, "2580").expect("verify correct"));
        assert!(!verify_pin(&db, "0000").expect("reject wrong"));

        set_auto_lock_enabled(&db, true).expect("enable auto lock");
        set_auto_lock_timeout(&db, PinAutoLockTimeout::OneMinute).expect("set 1m timeout");

        record_background_while_unlocked(&db, 1_000_000).expect("bg ts");
        assert!(!evaluate_foreground_lock(&db, 1_030_000).expect("within 1m grace"));

        record_background_while_unlocked(&db, 1_000_000).expect("bg ts 2");
        assert!(evaluate_foreground_lock(&db, 1_065_000).expect("after 65s should lock"));

        let s1 = clear_pin(&db).expect("clear pin");
        assert!(!s1.pin_enabled);
        assert!(!s1.has_pin);
    }

    #[test]
    fn migrates_legacy_sha256_hash_and_upgrades_on_verify() {
        let dir = temp_dir();
        let db = LocalCacheDb::open(&dir).expect("open db");
        let legacy_hash = hash_pin_legacy("123456");

        let migrated =
            migrate_legacy_pin_settings(&db, Some(legacy_hash), true, true, true, 300, 0)
                .expect("migrate legacy");
        assert!(migrated.pin_enabled);
        assert!(migrated.biometric_enabled);
        assert_eq!(migrated.timeout_secs, 300);

        assert!(verify_pin(&db, "123456").expect("legacy verify works"));
        let upgraded = db
            .get_app_setting(KEY_PIN_HASH_V2)
            .expect("read v2 hash")
            .expect("v2 hash exists");
        assert!(upgraded.starts_with("$argon2id$"), "upgraded={upgraded}");
    }

    #[test]
    fn uses_salted_argon2id_with_unique_16_byte_salt_and_upgrades_v2_sha256() {
        use argon2::password_hash::PasswordHash;

        let dir = temp_dir();
        let db = LocalCacheDb::open(&dir).expect("open db");

        save_new_pin(&db, "654321").expect("save first");
        let h1 = db
            .get_app_setting(KEY_PIN_HASH_V2)
            .expect("read h1")
            .expect("h1");
        assert!(h1.starts_with("$argon2id$"));
        let parsed1 = PasswordHash::new(&h1).expect("valid phc 1");
        assert_eq!(parsed1.salt.expect("salt 1").as_str().len(), 22); // 16 bytes base64-nopad = 22 chars

        save_new_pin(&db, "654321").expect("save second");
        let h2 = db
            .get_app_setting(KEY_PIN_HASH_V2)
            .expect("read h2")
            .expect("h2");
        assert_ne!(
            h1, h2,
            "each save must generate a fresh random 16-byte salt"
        );
        assert!(verify_pin(&db, "654321").expect("verify argon2id"));

        // Legacy unsalted-domain-sha256 v2 format upgrades automatically on verify
        db.set_app_setting(KEY_PIN_HASH_V2, &hash_pin_legacy_v2_sha256("2468"))
            .expect("seed legacy v2 sha256");
        assert!(verify_pin(&db, "2468").expect("verify legacy v2 sha256"));
        let h3 = db
            .get_app_setting(KEY_PIN_HASH_V2)
            .expect("read h3")
            .expect("h3");
        assert!(h3.starts_with("$argon2id$"), "must upgrade to argon2id");
    }
}
