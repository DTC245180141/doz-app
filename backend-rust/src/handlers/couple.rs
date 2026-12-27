use std::{collections::HashMap, net::SocketAddr};

use argon2::password_hash::rand_core::{OsRng, RngCore};
use axum::{
    body::Bytes,
    extract::{ConnectInfo, Extension, Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use chrono::{DateTime, Duration, NaiveDate, Utc};
use serde::Deserialize;
use shared_types::{
    AnniversaryDto, ApiResponse, BreakupTerminateRequest, CoupleInfoDto, CoupleMemoriesResponse,
    CoupleMemoryDto, CoupleMilestoneDto, CoupleStateKind, CoupleStatus, CoupleStatusResponse,
    CreateAnniversaryRequest, CreateCoupleMemoryRequest, CreateCoupleRequest,
    CreateSharedMemoryRequest, JoinCoupleRequest, MarryCoupleRequest, SharedMemoriesPage,
    SharedMemoryDto, UpdateAnniveDateRequest, UpdateCoupleSettingsRequest, UploadedMediaResponse,
    UserContactDto, WsEvent, calculate_continuous_love_days, canonical_milestone_specs,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        media::stream_file_with_range,
        telemetry::{extract_client_ip, record_audit_log},
    },
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

/// Unambiguous alphabet excluding 0, O, I, 1 for human-friendly 6-char invite codes.
const INVITE_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const INVITE_CODE_LEN: usize = 6;
const MAX_UPLOAD_BYTES: usize = 500 * 1024; // 500KB hard limit (client compresses WebP < 300KB)
const MAX_ENCRYPTED_NOTE_LEN: usize = 128 * 1024;
const MAX_NONCE_LEN: usize = 64;
const DEFAULT_MEMORIES_LIMIT: i64 = 30;
const MAX_MEMORIES_LIMIT: i64 = 100;
const PG_UNIQUE_VIOLATION_CODE: &str = "23505";
const BREAKUP_TERMINATION_DAYS: i64 = 3;
const BREAKUP_RECOVERY_WINDOW_DAYS: i64 = 30;
const COUPLE_SELECT_COLUMNS: &str = "id, invite_code, user_1_id, user_2_id, couple_title, anniversary_date, love_start_date, status, created_at, married_at, frozen_days, marriage_confirmed_by, breakup_requested_at, breakup_requested_by, scheduled_delete_at, reunion_confirmed_by";

#[derive(Debug, Deserialize)]
pub struct MemoriesQuery {
    pub before_date: Option<NaiveDate>,
    pub before: Option<DateTime<Utc>>,
    pub limit: Option<i64>,
}

fn generate_invite_code() -> String {
    let mut raw = [0_u8; INVITE_CODE_LEN];
    OsRng.fill_bytes(&mut raw);
    let mut code = String::with_capacity(INVITE_CODE_LEN);
    for byte in raw {
        let idx = usize::from(byte) % INVITE_ALPHABET.len();
        let ch = INVITE_ALPHABET.get(idx).copied().unwrap_or(b'A');
        code.push(char::from(ch));
    }
    code
}

fn is_valid_couple_media_filename(filename: &str) -> bool {
    let Some(stem) = filename.strip_suffix(".webp") else {
        return false;
    };
    Uuid::parse_str(stem).is_ok()
}

fn is_valid_webp(bytes: &[u8]) -> bool {
    bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP"
}

fn parse_uuid_array_col(row: &sqlx::postgres::PgRow, col: &str) -> Vec<Uuid> {
    let raw: serde_json::Value = row
        .try_get(col)
        .unwrap_or_else(|_| serde_json::Value::Array(Vec::new()));
    serde_json::from_value::<Vec<Uuid>>(raw).unwrap_or_default()
}

pub(crate) fn compute_effective_love_days(couple: &CoupleInfoDto, now: DateTime<Utc>) -> i64 {
    match couple.status {
        CoupleStatus::Married => {
            if let Some(frozen) = couple.frozen_days {
                i64::from(frozen).max(0)
            } else {
                let start = couple.love_start_date.unwrap_or(couple.anniversary_date);
                let end = couple.married_at.unwrap_or(now);
                calculate_continuous_love_days(start, end)
            }
        }
        CoupleStatus::Active | CoupleStatus::BreakupPending => {
            if let Some(frozen) = couple.frozen_days.filter(|_| couple.married_at.is_some()) {
                i64::from(frozen).max(0)
            } else {
                let start = couple.love_start_date.unwrap_or(couple.anniversary_date);
                calculate_continuous_love_days(start, now)
            }
        }
        CoupleStatus::Pending | CoupleStatus::Broken => 0,
    }
}

pub(crate) fn compute_termination_schedule(
    breakup_requested_at: DateTime<Utc>,
    now: DateTime<Utc>,
) -> DateTime<Utc> {
    let anchor = if now > breakup_requested_at {
        now
    } else {
        breakup_requested_at
    };
    let hard_cap = breakup_requested_at + Duration::days(BREAKUP_RECOVERY_WINDOW_DAYS);
    (anchor + Duration::days(BREAKUP_TERMINATION_DAYS)).min(hard_cap)
}

pub(crate) fn build_milestone_dtos(
    total_days: i64,
    unlocked_map: &HashMap<i64, DateTime<Utc>>,
    now: DateTime<Utc>,
) -> (Vec<CoupleMilestoneDto>, Option<i64>, Option<i64>) {
    let specs = canonical_milestone_specs(total_days);
    let mut result = Vec::with_capacity(specs.len());
    let mut next_milestone_days: Option<i64> = None;
    let mut latest_unlocked_days: Option<i64> = None;

    for (days, icon_key, title, emoji) in specs {
        let unlocked = total_days >= days || unlocked_map.contains_key(&days);
        let unlocked_at = if unlocked {
            latest_unlocked_days = Some(days);
            Some(unlocked_map.get(&days).copied().unwrap_or(now))
        } else {
            if next_milestone_days.is_none() {
                next_milestone_days = Some(days);
            }
            None
        };

        result.push(CoupleMilestoneDto {
            milestone_days: days,
            icon_key,
            title,
            emoji,
            unlocked,
            unlocked_at,
        });
    }

    (result, next_milestone_days, latest_unlocked_days)
}

fn row_to_couple_info(row: &sqlx::postgres::PgRow) -> AppResult<CoupleInfoDto> {
    let status_raw: String = row.try_get("status")?;
    let anniversary_date: DateTime<Utc> = row.try_get("anniversary_date")?;
    let love_start_date: Option<DateTime<Utc>> = row
        .try_get("love_start_date")
        .ok()
        .or(Some(anniversary_date));
    let married_at: Option<DateTime<Utc>> = row.try_get("married_at").ok().flatten();
    let frozen_days: Option<i32> = row.try_get("frozen_days").ok().flatten();
    let breakup_requested_at: Option<DateTime<Utc>> =
        row.try_get("breakup_requested_at").ok().flatten();
    let breakup_requested_by: Option<Uuid> = row.try_get("breakup_requested_by").ok().flatten();
    let scheduled_delete_at: Option<DateTime<Utc>> =
        row.try_get("scheduled_delete_at").ok().flatten();

    let mut dto = CoupleInfoDto {
        id: row.try_get("id")?,
        invite_code: row.try_get("invite_code")?,
        user_1_id: row.try_get("user_1_id")?,
        user_2_id: row.try_get("user_2_id")?,
        couple_title: row.try_get("couple_title")?,
        anniversary_date,
        love_start_date,
        status: CoupleStatus::from_db_str(&status_raw),
        created_at: row.try_get("created_at")?,
        married_at,
        frozen_days,
        marriage_confirmed_by: parse_uuid_array_col(row, "marriage_confirmed_by"),
        breakup_requested_at,
        breakup_requested_by,
        scheduled_delete_at,
        reunion_confirmed_by: parse_uuid_array_col(row, "reunion_confirmed_by"),
        total_love_days: 0,
        next_milestone_days: None,
        milestones: Vec::new(),
        latest_unlocked_milestone_days: None,
        anniversary_years: None,
    };
    let days = compute_effective_love_days(&dto, Utc::now());
    dto.total_love_days = days;
    dto.anniversary_years = if days >= 365 && days % 365 == 0 {
        i32::try_from(days / 365).ok()
    } else {
        None
    };
    Ok(dto)
}

async fn enrich_couple_with_milestones(
    state: &AppState,
    mut couple: CoupleInfoDto,
    sync_unlocks: bool,
) -> AppResult<CoupleInfoDto> {
    let now = Utc::now();
    let total_days = compute_effective_love_days(&couple, now);
    couple.total_love_days = total_days;
    couple.anniversary_years = if total_days >= 365 && total_days % 365 == 0 {
        i32::try_from(total_days / 365).ok()
    } else {
        None
    };

    let existing_rows = sqlx::query(
        "SELECT milestone_days, unlocked_at FROM couple_milestones WHERE couple_id = $1",
    )
    .bind(couple.id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut unlocked_map = HashMap::with_capacity(existing_rows.len());
    for row in existing_rows {
        let days_i32: i32 = row.try_get("milestone_days")?;
        let unlocked_at: DateTime<Utc> = row.try_get("unlocked_at")?;
        unlocked_map.insert(i64::from(days_i32), unlocked_at);
    }

    if sync_unlocks && matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married) {
        let mut missing_days: Vec<i32> = Vec::new();
        let mut missing_icons: Vec<String> = Vec::new();
        let mut missing_titles: Vec<String> = Vec::new();

        for (days, icon_key, title, _emoji) in canonical_milestone_specs(total_days) {
            if total_days >= days && !unlocked_map.contains_key(&days) {
                missing_days.push(i32::try_from(days).unwrap_or(i32::MAX));
                missing_icons.push(icon_key);
                missing_titles.push(title);
            }
        }

        if !missing_days.is_empty() {
            let inserted_rows = sqlx::query(
                "INSERT INTO couple_milestones (couple_id, milestone_days, icon_key, title, unlocked_at) \
                 SELECT $1, v.days, v.icon_key, v.title, NOW() \
                 FROM UNNEST($2::integer[], $3::text[], $4::text[]) AS v(days, icon_key, title) \
                 ON CONFLICT (couple_id, milestone_days) DO NOTHING \
                 RETURNING milestone_days, unlocked_at",
            )
            .bind(couple.id)
            .bind(&missing_days)
            .bind(&missing_icons)
            .bind(&missing_titles)
            .fetch_all(&state.db.pg_pool)
            .await?;

            for row in inserted_rows {
                let days_i32: i32 = row.try_get("milestone_days")?;
                let unlocked_at: DateTime<Utc> = row.try_get("unlocked_at")?;
                unlocked_map.insert(i64::from(days_i32), unlocked_at);
            }
        }
    }

    let (milestones, next_milestone_days, latest_unlocked) =
        build_milestone_dtos(total_days, &unlocked_map, now);
    couple.milestones = milestones;
    couple.next_milestone_days = next_milestone_days;
    couple.latest_unlocked_milestone_days = latest_unlocked;

    Ok(couple)
}

fn row_to_anniversary_dto(row: &sqlx::postgres::PgRow) -> AppResult<AnniversaryDto> {
    Ok(AnniversaryDto {
        id: row.try_get("id")?,
        couple_id: row.try_get("couple_id")?,
        title: row.try_get("title")?,
        event_date: row.try_get("event_date")?,
        is_recurring: row.try_get("is_recurring")?,
        icon: row.try_get("icon")?,
        created_at: row.try_get("created_at")?,
    })
}

fn row_to_memory_dto(row: &sqlx::postgres::PgRow) -> AppResult<CoupleMemoryDto> {
    Ok(CoupleMemoryDto {
        id: row.try_get("id")?,
        couple_id: row.try_get("couple_id")?,
        author_id: row.try_get("author_id")?,
        title: row.try_get("title")?,
        encrypted_note: row.try_get("encrypted_note")?,
        nonce: row.try_get("nonce")?,
        image_url: row.try_get("image_url")?,
        memory_date: row.try_get::<NaiveDate, _>("memory_date")?,
        created_at: row.try_get("created_at")?,
    })
}

fn row_to_shared_memory_dto(row: &sqlx::postgres::PgRow) -> AppResult<SharedMemoryDto> {
    Ok(SharedMemoryDto {
        id: row.try_get("id")?,
        couple_id: row.try_get("couple_id")?,
        author_id: row.try_get("author_id")?,
        title: row.try_get("title").unwrap_or_default(),
        encrypted_content: row.try_get("encrypted_content")?,
        nonce: row.try_get("nonce").unwrap_or_default(),
        image_url: row.try_get("image_url")?,
        memory_date: row.try_get::<NaiveDate, _>("memory_date")?,
        created_at: row.try_get("created_at")?,
    })
}

async fn fetch_partner_contact(
    state: &AppState,
    partner_id: Uuid,
) -> AppResult<Option<UserContactDto>> {
    let row = sqlx::query(
        "SELECT id, username, display_name, public_key_x25519, avatar_url, is_verified_real_user, last_seen_at \
         FROM users \
         WHERE id = $1",
    )
    .bind(partner_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Ok(None);
    };

    let mut conn = state.db.redis_conn.clone();
    let key = format!("presence:{partner_id}");
    let is_online = redis::cmd("EXISTS")
        .arg(&key)
        .query_async::<i32>(&mut conn)
        .await
        .map(|exists| exists > 0)
        .unwrap_or(false);

    Ok(Some(UserContactDto {
        id: row.try_get("id")?,
        username: row.try_get("username")?,
        display_name: row.try_get("display_name")?,
        public_key_x25519: row.try_get("public_key_x25519")?,
        avatar_url: row.try_get("avatar_url")?,
        is_online,
        is_verified_real_user: row.try_get("is_verified_real_user").unwrap_or(false),
        last_seen_at: row.try_get("last_seen_at")?,
    }))
}

async fn publish_ws_event_to_users(state: &AppState, user_ids: &[Uuid], event: &WsEvent) {
    let Ok(payload) = serde_json::to_string(event) else {
        return;
    };
    if user_ids.is_empty() {
        return;
    }
    let mut conn = state.db.redis_conn.clone();
    let mut pipe = redis::pipe();
    for user_id in user_ids {
        pipe.cmd("PUBLISH")
            .arg(format!("user_channel:{user_id}"))
            .arg(&payload)
            .ignore();
    }
    let _: Result<(), _> = pipe.query_async(&mut conn).await;
}

pub async fn purge_expired_breakups(state: &AppState) -> AppResult<u64> {
    let expired_ids: Vec<Uuid> = sqlx::query_scalar(
        "SELECT id FROM couples \
         WHERE status = 'BREAKUP_PENDING' \
           AND ( \
               (scheduled_delete_at IS NOT NULL AND scheduled_delete_at <= NOW()) \
               OR (breakup_requested_at IS NOT NULL AND breakup_requested_at + INTERVAL '30 days' <= NOW()) \
           )",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut purged_count: u64 = 0;

    for couple_id in expired_ids {
        let mut tx = state.db.pg_pool.begin().await?;
        let locked = sqlx::query(
            "SELECT user_1_id, user_2_id, status, scheduled_delete_at, breakup_requested_at \
             FROM couples \
             WHERE id = $1 \
               AND status = 'BREAKUP_PENDING' \
               AND ( \
                   (scheduled_delete_at IS NOT NULL AND scheduled_delete_at <= NOW()) \
                   OR (breakup_requested_at IS NOT NULL AND breakup_requested_at + INTERVAL '30 days' <= NOW()) \
               ) \
             FOR UPDATE",
        )
        .bind(couple_id)
        .fetch_optional(&mut *tx)
        .await?;

        let Some(row) = locked else {
            tx.rollback().await?;
            continue;
        };

        let user_1_id: Uuid = row.try_get("user_1_id")?;
        let user_2_id: Option<Uuid> = row.try_get("user_2_id")?;
        let actor_id = user_2_id.unwrap_or(user_1_id);

        sqlx::query("DELETE FROM couple_milestones WHERE couple_id = $1")
            .bind(couple_id)
            .execute(&mut *tx)
            .await?;
        sqlx::query("DELETE FROM shared_memories WHERE couple_id = $1")
            .bind(couple_id)
            .execute(&mut *tx)
            .await?;
        sqlx::query("DELETE FROM couple_memories WHERE couple_id = $1")
            .bind(couple_id)
            .execute(&mut *tx)
            .await?;
        sqlx::query("DELETE FROM anniversaries WHERE couple_id = $1")
            .bind(couple_id)
            .execute(&mut *tx)
            .await?;

        if let Some(u2) = user_2_id {
            sqlx::query(
                "DELETE FROM friendships \
                 WHERE ((requester_id = $1 AND addressee_id = $2) OR (requester_id = $2 AND addressee_id = $1)) \
                   AND relation_type = 'couple'",
            )
            .bind(user_1_id)
            .bind(u2)
            .execute(&mut *tx)
            .await?;
        }

        sqlx::query(
            "UPDATE couples \
             SET status = 'BROKEN', \
                 married_at = NULL, \
                 frozen_days = NULL, \
                 marriage_confirmed_by = '[]'::jsonb, \
                 breakup_requested_at = NULL, \
                 breakup_requested_by = NULL, \
                 scheduled_delete_at = NULL, \
                 reunion_confirmed_by = '[]'::jsonb \
             WHERE id = $1",
        )
        .bind(couple_id)
        .execute(&mut *tx)
        .await?;

        tx.commit().await?;
        purged_count += 1;

        let media_dir = state
            .config
            .upload_dir
            .join("couple")
            .join(couple_id.to_string());
        let _ = tokio::fs::remove_dir_all(&media_dir).await;

        let mut targets = vec![user_1_id];
        if let Some(u2) = user_2_id {
            targets.push(u2);
        }
        let broken_event = WsEvent::CoupleBroken {
            couple_id,
            broken_by: actor_id,
            broken_at: Utc::now(),
        };
        publish_ws_event_to_users(state, &targets, &broken_event).await;
    }

    Ok(purged_count)
}

async fn build_couple_status_response(
    state: &AppState,
    couple: CoupleInfoDto,
    auth_user_id: Uuid,
    sync_milestones: bool,
    status_message: Option<String>,
) -> AppResult<CoupleStatusResponse> {
    let enriched = enrich_couple_with_milestones(state, couple, sync_milestones).await?;
    let partner_id = if enriched.user_1_id == auth_user_id {
        enriched.user_2_id
    } else {
        Some(enriched.user_1_id)
    };

    let (state_kind, partner) = match enriched.status {
        CoupleStatus::Active => {
            let p = match partner_id {
                Some(pid) => fetch_partner_contact(state, pid).await?,
                None => None,
            };
            (CoupleStateKind::Active, p)
        }
        CoupleStatus::Married => {
            let p = match partner_id {
                Some(pid) => fetch_partner_contact(state, pid).await?,
                None => None,
            };
            (CoupleStateKind::Married, p)
        }
        CoupleStatus::BreakupPending => {
            let p = match partner_id {
                Some(pid) => fetch_partner_contact(state, pid).await?,
                None => None,
            };
            (CoupleStateKind::BreakupPending, p)
        }
        CoupleStatus::Pending => (CoupleStateKind::Pending, None),
        CoupleStatus::Broken => (CoupleStateKind::None, None),
    };

    Ok(CoupleStatusResponse {
        state: state_kind,
        couple: if state_kind == CoupleStateKind::None {
            None
        } else {
            Some(enriched)
        },
        partner,
        status_message,
    })
}

async fn fetch_live_couple_for_user(
    state: &AppState,
    user_id: Uuid,
) -> AppResult<Option<CoupleInfoDto>> {
    let sql = format!(
        "SELECT {COUPLE_SELECT_COLUMNS} \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
           AND NOT ( \
               status = 'BREAKUP_PENDING' \
               AND ( \
                   (scheduled_delete_at IS NOT NULL AND scheduled_delete_at <= NOW()) \
                   OR (breakup_requested_at IS NOT NULL AND breakup_requested_at + INTERVAL '30 days' <= NOW()) \
               ) \
           ) \
         LIMIT 1"
    );
    let row = sqlx::query(&sql)
        .bind(user_id)
        .fetch_optional(&state.db.pg_pool)
        .await?;

    match row {
        Some(r) => Ok(Some(row_to_couple_info(&r)?)),
        None => Ok(None),
    }
}

pub async fn get_status(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(CoupleStatusResponse {
                state: CoupleStateKind::None,
                couple: None,
                partner: None,
                status_message: None,
            })),
        ));
    };

    let sync_unlocks = matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married);
    let resp = build_couple_status_response(&state, couple, auth.user_id, sync_unlocks, None).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

pub async fn create_couple(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateCoupleRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let couple_title = payload
        .couple_title
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("Bên nhau")
        .to_string();

    if couple_title.chars().count() > 64 {
        return Err(AppError::BadRequest(
            "couple_title must not exceed 64 characters".to_string(),
        ));
    }

    let mut tx = state.db.pg_pool.begin().await?;

    let existing = sqlx::query_scalar::<_, Uuid>(
        "SELECT id FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
         FOR UPDATE",
    )
    .bind(auth.user_id)
    .fetch_optional(&mut *tx)
    .await?;

    if existing.is_some() {
        return Err(AppError::Conflict(
            "You already have a pending or active couple room".to_string(),
        ));
    }

    let couple_id = Uuid::now_v7();
    let mut created_row = None;

    for _ in 0..5 {
        let code = generate_invite_code();
        let insert_sql = format!(
            "INSERT INTO couples (id, invite_code, user_1_id, couple_title, anniversary_date, love_start_date, status) \
             VALUES ($1, $2, $3, $4, $5, $5, 'PENDING') \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        let attempt = sqlx::query(&insert_sql)
            .bind(couple_id)
            .bind(&code)
            .bind(auth.user_id)
            .bind(&couple_title)
            .bind(payload.anniversary_date)
            .fetch_one(&mut *tx)
            .await;

        match attempt {
            Ok(row) => {
                created_row = Some(row);
                break;
            }
            Err(sqlx::Error::Database(db_err))
                if db_err.code().as_deref() == Some(PG_UNIQUE_VIOLATION_CODE) =>
            {
                if db_err.constraint() == Some("couples_invite_code_key") {
                    continue;
                }
                return Err(AppError::Conflict(
                    "You already have a pending or active couple room".to_string(),
                ));
            }
            Err(err) => return Err(AppError::Database(err)),
        }
    }

    let row = created_row.ok_or_else(|| {
        AppError::Internal("Failed to allocate unique couple invite code".to_string())
    })?;

    tx.commit().await?;

    let couple = row_to_couple_info(&row)?;
    let resp = build_couple_status_response(&state, couple, auth.user_id, false, None).await?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(resp))))
}

pub async fn join_couple(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Json(payload): Json<JoinCoupleRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let normalized_code = payload.invite_code.trim().to_ascii_uppercase();
    if normalized_code.len() != INVITE_CODE_LEN {
        return Err(AppError::BadRequest(
            "Invite code must be exactly 6 characters".to_string(),
        ));
    }

    let mut tx = state.db.pg_pool.begin().await?;

    let already_live = sqlx::query_scalar::<_, Uuid>(
        "SELECT id FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
         FOR UPDATE",
    )
    .bind(auth.user_id)
    .fetch_optional(&mut *tx)
    .await?;

    if already_live.is_some() {
        return Err(AppError::Conflict(
            "You already belong to a pending or active couple room".to_string(),
        ));
    }

    let room_row = sqlx::query(
        "SELECT id, user_1_id \
         FROM couples \
         WHERE invite_code = $1 AND status = 'PENDING' \
         FOR UPDATE",
    )
    .bind(&normalized_code)
    .fetch_optional(&mut *tx)
    .await?;

    let Some(room_row) = room_row else {
        return Err(AppError::NotFound(
            "Invite code not found or already paired".to_string(),
        ));
    };

    let couple_id: Uuid = room_row.try_get("id")?;
    let user_1_id: Uuid = room_row.try_get("user_1_id")?;

    if user_1_id == auth.user_id {
        return Err(AppError::BadRequest(
            "You cannot pair with your own invite code".to_string(),
        ));
    }

    let join_sql = format!(
        "UPDATE couples \
         SET user_2_id = $1, status = 'ACTIVE' \
         WHERE id = $2 \
         RETURNING {COUPLE_SELECT_COLUMNS}"
    );
    let updated_row = sqlx::query(&join_sql)
        .bind(auth.user_id)
        .bind(couple_id)
        .fetch_one(&mut *tx)
        .await?;

    tx.commit().await?;

    let couple = enrich_couple_with_milestones(&state, row_to_couple_info(&updated_row)?, true).await?;
    let partner = fetch_partner_contact(&state, user_1_id).await?;

    let paired_event = WsEvent::CouplePaired {
        couple_id: couple.id,
        user_1_id,
        user_2_id: auth.user_id,
        anniversary_date: couple.anniversary_date,
        status: CoupleStatus::Active,
    };
    publish_ws_event_to_users(&state, &[user_1_id, auth.user_id], &paired_event).await;

    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    record_audit_log(
        &state,
        Some(auth.user_id),
        Some(&auth.device_id),
        "PAIR_COUPLE",
        serde_json::json!({
            "couple_id": couple.id,
            "partner_id": user_1_id
        }),
        &client_ip,
    )
    .await;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(CoupleStatusResponse {
            state: CoupleStateKind::Active,
            couple: Some(couple),
            partner,
            status_message: None,
        })),
    ))
}

pub async fn update_settings(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateCoupleSettingsRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleInfoDto>>)> {
    let new_title = payload
        .couple_title
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);

    if let Some(title) = &new_title
        && title.chars().count() > 64 {
            return Err(AppError::BadRequest(
                "couple_title must not exceed 64 characters".to_string(),
            ));
        }

    if new_title.is_none() && payload.anniversary_date.is_none() {
        return Err(AppError::BadRequest(
            "Provide couple_title or anniversary_date to update".to_string(),
        ));
    }

    let Some(current) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::NotFound(
            "No active or pending couple found".to_string(),
        ));
    };

    let final_title = new_title.unwrap_or(current.couple_title);
    let final_anniversary = payload.anniversary_date.unwrap_or(current.anniversary_date);

    let update_sql = format!(
        "UPDATE couples \
         SET couple_title = $1, anniversary_date = $2 \
         WHERE id = $3 \
         RETURNING {COUPLE_SELECT_COLUMNS}"
    );
    let updated_row = sqlx::query(&update_sql)
        .bind(&final_title)
        .bind(final_anniversary)
        .bind(current.id)
        .fetch_one(&state.db.pg_pool)
        .await?;

    let updated = enrich_couple_with_milestones(&state, row_to_couple_info(&updated_row)?, true).await?;

    let mut targets = vec![updated.user_1_id];
    if let Some(u2) = updated.user_2_id {
        targets.push(u2);
    }

    let event = WsEvent::CoupleUpdated {
        couple_id: updated.id,
        couple_title: updated.couple_title.clone(),
        anniversary_date: updated.anniversary_date,
    };
    publish_ws_event_to_users(&state, &targets, &event).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(updated))))
}

pub async fn upload_memory_image(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedMediaResponse>>)> {
    if body.is_empty() {
        return Err(AppError::BadRequest("Uploaded image is empty".to_string()));
    }
    if body.len() > MAX_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Image exceeds 500KB upload limit".to_string(),
        ));
    }
    if !is_valid_webp(&body) {
        return Err(AppError::BadRequest(
            "Only compressed WebP images are accepted".to_string(),
        ));
    }

    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::Forbidden(
            "Active couple required to upload memory media".to_string(),
        ));
    };

    if !matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married) {
        return Err(AppError::Forbidden(
            "Couple must be ACTIVE or MARRIED to upload memories".to_string(),
        ));
    }

    let file_id = Uuid::now_v7();
    let dir = state
        .config
        .upload_dir
        .join("couple")
        .join(couple.id.to_string());
    tokio::fs::create_dir_all(&dir)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to prepare upload directory: {err}")))?;

    let filename = format!("{file_id}.webp");
    let full_path = dir.join(&filename);
    let size_bytes = body.len();

    tokio::fs::write(&full_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to persist uploaded media: {err}")))?;

    let image_url = format!("/media/couple/{}/{filename}", couple.id);

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedMediaResponse {
            image_url,
            size_bytes,
        })),
    ))
}

pub async fn serve_couple_media(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path((couple_id, filename)): Path<(Uuid, String)>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    if !is_valid_couple_media_filename(&filename) {
        return Err(AppError::BadRequest("Invalid media filename".to_string()));
    }

    // Strict private authorization: user MUST be a member of this couple_id
    let is_member: Option<i32> = sqlx::query_scalar(
        "SELECT 1 FROM couples \
         WHERE id = $1 AND (user_1_id = $2 OR user_2_id = $2) \
         LIMIT 1",
    )
    .bind(couple_id)
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    if is_member.is_none() {
        return Err(AppError::Forbidden(
            "You do not have permission to access this couple's private media".to_string(),
        ));
    }

    let path = state
        .config
        .upload_dir
        .join("couple")
        .join(couple_id.to_string())
        .join(&filename);

    let range_header = headers
        .get(axum::http::header::RANGE)
        .and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &path,
        "image/webp",
        range_header,
        "private, max-age=31536000, immutable",
        "Media file not found",
    )
    .await
}

pub async fn create_memory(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateCoupleMemoryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleMemoryDto>>)> {
    let title = payload.title.trim();
    let encrypted_note = payload.encrypted_note.trim();
    let nonce = payload.nonce.trim();

    if title.is_empty() || title.chars().count() > 120 {
        return Err(AppError::BadRequest(
            "Memory title must be between 1 and 120 characters".to_string(),
        ));
    }
    if encrypted_note.is_empty()
        || encrypted_note.len() > MAX_ENCRYPTED_NOTE_LEN
        || nonce.is_empty()
        || nonce.len() > MAX_NONCE_LEN
    {
        return Err(AppError::BadRequest(
            "Valid encrypted_note and nonce are required".to_string(),
        ));
    }

    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::Forbidden(
            "Active couple required to create a memory".to_string(),
        ));
    };

    if !matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married) {
        return Err(AppError::Forbidden(
            "Couple must be ACTIVE or MARRIED to create memories".to_string(),
        ));
    }

    let expected_prefix = format!("/media/couple/{}/", couple.id);
    let sanitized_image_url = match payload
        .image_url
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        Some(url) => {
            let Some(filename) = url.strip_prefix(&expected_prefix) else {
                return Err(AppError::BadRequest(
                    "Invalid couple memory image_url".to_string(),
                ));
            };
            if !is_valid_couple_media_filename(filename) {
                return Err(AppError::BadRequest(
                    "Invalid couple memory image filename".to_string(),
                ));
            }
            Some(url)
        }
        None => None,
    };

    let memory_id = Uuid::now_v7();
    let row = sqlx::query(
        "INSERT INTO couple_memories \
             (id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) \
         RETURNING id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date, created_at",
    )
    .bind(memory_id)
    .bind(couple.id)
    .bind(auth.user_id)
    .bind(title)
    .bind(encrypted_note)
    .bind(nonce)
    .bind(sanitized_image_url)
    .bind(payload.memory_date)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = row_to_memory_dto(&row)?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

pub async fn list_memories(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<MemoriesQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleMemoriesResponse>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::NotFound(
            "No active couple found for memories".to_string(),
        ));
    };

    if !matches!(
        couple.status,
        CoupleStatus::Active | CoupleStatus::Married | CoupleStatus::BreakupPending
    ) {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(CoupleMemoriesResponse {
                memories: Vec::new(),
                next_before_date: None,
                next_before: None,
                has_more: false,
            })),
        ));
    }

    let limit = query
        .limit
        .unwrap_or(DEFAULT_MEMORIES_LIMIT)
        .clamp(1, MAX_MEMORIES_LIMIT);
    let fetch_limit = limit + 1;

    let rows = if let (Some(before_date), Some(before_ts)) = (query.before_date, query.before) {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date, created_at \
             FROM couple_memories \
             WHERE couple_id = $1 AND (memory_date, created_at) < ($2, $3) \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $4",
        )
        .bind(couple.id)
        .bind(before_date)
        .bind(before_ts)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else if let Some(before_ts) = query.before {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date, created_at \
             FROM couple_memories \
             WHERE couple_id = $1 AND created_at < $2 \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $3",
        )
        .bind(couple.id)
        .bind(before_ts)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_note, nonce, image_url, memory_date, created_at \
             FROM couple_memories \
             WHERE couple_id = $1 \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $2",
        )
        .bind(couple.id)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    };

    let limit_usize = usize::try_from(limit).unwrap_or(30);
    let has_more = rows.len() > limit_usize;
    let take_count = rows.len().min(limit_usize);

    let mut memories = Vec::with_capacity(take_count);
    for row in rows.iter().take(take_count) {
        memories.push(row_to_memory_dto(row)?);
    }

    let (next_before_date, next_before) = if has_more {
        memories
            .last()
            .map(|m| (Some(m.memory_date), Some(m.created_at)))
            .unwrap_or((None, None))
    } else {
        (None, None)
    };

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(CoupleMemoriesResponse {
            memories,
            next_before_date,
            next_before,
            has_more,
        })),
    ))
}

fn extract_required_marriage_password(payload: &MarryCoupleRequest) -> AppResult<&str> {
    let _ = (payload.pin_verified, payload.require_partner_confirm);
    payload
        .password
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| {
            AppError::Unauthorized(
                "Vui lòng nhập mật khẩu tài khoản để xác nhận kết hôn (server không chấp nhận bỏ qua xác thực bằng cờ PIN từ client)."
                    .to_string(),
            )
        })
}

fn should_finalize_marriage(confirmed: &[Uuid], user_1_id: Uuid, user_2_id: Uuid) -> bool {
    confirmed.contains(&user_1_id) && confirmed.contains(&user_2_id)
}

/// POST /api/v1/couple/marry -> Transition ACTIVE couple into permanent MARRIED keepsake mode
pub async fn marry_couple(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<MarryCoupleRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {

    // Bảo mật: không tin cờ `pin_verified` hay `require_partner_confirm = false` từ client.
    // Bắt buộc xác thực mật khẩu tài khoản trên server và luôn yêu cầu cả hai người xác nhận.
    let pwd = extract_required_marriage_password(&payload)?;

    let stored_hash: Option<String> =
        sqlx::query_scalar("SELECT password_hash FROM users WHERE id = $1")
            .bind(auth.user_id)
            .fetch_optional(&state.db.pg_pool)
            .await?;
    let Some(hash) = stored_hash else {
        return Err(AppError::Unauthorized("Tài khoản không tồn tại".to_string()));
    };
    let valid = crate::handlers::auth::verify_password_argon2(pwd.to_string(), hash).await?;
    if !valid {
        return Err(AppError::Unauthorized(
            "Mật khẩu tài khoản không chính xác".to_string(),
        ));
    }

    let mut tx = state.db.pg_pool.begin().await?;
    let lock_sql = format!(
        "SELECT {COUPLE_SELECT_COLUMNS} \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('ACTIVE', 'MARRIED') \
         FOR UPDATE"
    );
    let row = sqlx::query(&lock_sql)
        .bind(auth.user_id)
        .fetch_optional(&mut *tx)
        .await?;

    let Some(row) = row else {
        return Err(AppError::BadRequest(
            "Cần có kết nối cặp đôi đang hoạt động để cập nhật Đã Kết Hôn".to_string(),
        ));
    };

    let current = row_to_couple_info(&row)?;
    if current.status == CoupleStatus::Married {
        tx.commit().await?;
        let resp = build_couple_status_response(
            &state,
            current,
            auth.user_id,
            true,
            Some("Cặp đôi đã ở chế độ kỷ vật Vợ Chồng.".to_string()),
        )
        .await?;
        return Ok((StatusCode::OK, Json(ApiResponse::ok(resp))));
    }

    let Some(user_2_id) = current.user_2_id else {
        return Err(AppError::BadRequest(
            "Cần ghép đôi đầy đủ cả hai người trước khi kết hôn".to_string(),
        ));
    };

    let mut confirmed = current.marriage_confirmed_by.clone();
    if !confirmed.contains(&auth.user_id) {
        confirmed.push(auth.user_id);
    }
    let both_confirmed = should_finalize_marriage(&confirmed, current.user_1_id, user_2_id);
    let finalize_now = both_confirmed;
    let confirmed_json = serde_json::to_value(&confirmed)
        .map_err(|e| AppError::Internal(format!("Serialize marriage_confirmed_by failed: {e}")))?;

    let now = Utc::now();
    let total_days = compute_effective_love_days(&current, now);
    let frozen_days_i32 = i32::try_from(total_days).unwrap_or(i32::MAX);

    let updated_row = if finalize_now {
        let sql = format!(
            "UPDATE couples \
             SET status = 'MARRIED', \
                 married_at = COALESCE(married_at, $1), \
                 frozen_days = $2, \
                 marriage_confirmed_by = $3 \
             WHERE id = $4 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        sqlx::query(&sql)
            .bind(now)
            .bind(frozen_days_i32)
            .bind(&confirmed_json)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?
    } else {
        let sql = format!(
            "UPDATE couples \
             SET marriage_confirmed_by = $1 \
             WHERE id = $2 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        sqlx::query(&sql)
            .bind(&confirmed_json)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?
    };

    tx.commit().await?;

    let updated = row_to_couple_info(&updated_row)?;
    let msg = if finalize_now {
        format!(
            "Thời gian đếm đã ngừng — Chúc mừng hạnh phúc trăm năm! (Đã cùng nhau đi qua {frozen_days_i32} ngày yêu)"
        )
    } else {
        "Đã ghi nhận xác nhận kết hôn của bạn — đang chờ người thương đồng ý.".to_string()
    };

    let resp = build_couple_status_response(&state, updated.clone(), auth.user_id, true, Some(msg.clone())).await?;
    let event = WsEvent::CoupleLifecycleUpdated {
        couple_id: updated.id,
        actor_id: auth.user_id,
        status: updated.status,
        total_love_days: resp
            .couple
            .as_ref()
            .map(|c| c.total_love_days)
            .unwrap_or(total_days),
        message: Some(msg),
        updated_at: now,
    };
    publish_ws_event_to_users(&state, &[current.user_1_id, user_2_id], &event).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

pub async fn breakup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let mut tx = state.db.pg_pool.begin().await?;

    let lock_sql = format!(
        "SELECT {COUPLE_SELECT_COLUMNS} \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status IN ('PENDING', 'ACTIVE', 'MARRIED') \
         FOR UPDATE"
    );
    let row = sqlx::query(&lock_sql)
        .bind(auth.user_id)
        .fetch_optional(&mut *tx)
        .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Không tìm thấy không gian cặp đôi để thực hiện chia tay".to_string(),
        ));
    };

    let current = row_to_couple_info(&row)?;
    if current.status == CoupleStatus::Pending || current.user_2_id.is_none() {
        sqlx::query("UPDATE couples SET status = 'BROKEN' WHERE id = $1")
            .bind(current.id)
            .execute(&mut *tx)
            .await?;
        tx.commit().await?;

        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(CoupleStatusResponse {
                state: CoupleStateKind::None,
                couple: None,
                partner: None,
                status_message: Some("Đã hủy phòng chờ ghép đôi.".to_string()),
            })),
        ));
    }

    let now = Utc::now();
    let update_sql = format!(
        "UPDATE couples \
         SET status = 'BREAKUP_PENDING', \
             breakup_requested_at = $1, \
             breakup_requested_by = $2, \
             scheduled_delete_at = NULL, \
             reunion_confirmed_by = '[]'::jsonb \
         WHERE id = $3 \
         RETURNING {COUPLE_SELECT_COLUMNS}"
    );
    let updated_row = sqlx::query(&update_sql)
        .bind(now)
        .bind(auth.user_id)
        .bind(current.id)
        .fetch_one(&mut *tx)
        .await?;

    tx.commit().await?;

    let updated = row_to_couple_info(&updated_row)?;
    let msg = "Cặp đôi đang ở trạng thái tạm dừng (chờ xử lý trong 30 ngày). Bạn có thể chấm dứt sau 3 ngày hoặc chọn quay lại với nhau.".to_string();
    let resp = build_couple_status_response(&state, updated.clone(), auth.user_id, false, Some(msg.clone())).await?;

    let mut targets = vec![current.user_1_id];
    if let Some(u2) = current.user_2_id {
        targets.push(u2);
    }

    let event = WsEvent::CoupleLifecycleUpdated {
        couple_id: updated.id,
        actor_id: auth.user_id,
        status: CoupleStatus::BreakupPending,
        total_love_days: resp
            .couple
            .as_ref()
            .map(|c| c.total_love_days)
            .unwrap_or(0),
        message: Some(msg),
        updated_at: now,
    };
    publish_ws_event_to_users(&state, &targets, &event).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// POST /api/v1/couple/breakup/terminate -> Option 1: Confirm permanent termination (3-day countdown) or cancel countdown
pub async fn confirm_permanent_breakup(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<BreakupTerminateRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let mut tx = state.db.pg_pool.begin().await?;

    let lock_sql = format!(
        "SELECT {COUPLE_SELECT_COLUMNS} \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status = 'BREAKUP_PENDING' \
         FOR UPDATE"
    );
    let row = sqlx::query(&lock_sql)
        .bind(auth.user_id)
        .fetch_optional(&mut *tx)
        .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Không có yêu cầu chia tay đang chờ xử lý".to_string(),
        ));
    };

    let current = row_to_couple_info(&row)?;
    let now = Utc::now();
    let breakup_at = current.breakup_requested_at.unwrap_or(now);

    let (updated_row, msg) = if payload.cancel {
        let sql = format!(
            "UPDATE couples \
             SET scheduled_delete_at = NULL \
             WHERE id = $1 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        let row = sqlx::query(&sql)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?;
        (
            row,
            "Đã hủy lịch xóa 3 ngày. Hai bạn vẫn còn trong thời hạn 30 ngày để quay lại với nhau.".to_string(),
        )
    } else {
        let scheduled_at = compute_termination_schedule(breakup_at, now);
        let sql = format!(
            "UPDATE couples \
             SET scheduled_delete_at = $1, reunion_confirmed_by = '[]'::jsonb \
             WHERE id = $2 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        let row = sqlx::query(&sql)
            .bind(scheduled_at)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?;
        (
            row,
            "Đã đặt lịch chấm dứt hoàn toàn sau 3 ngày (72 giờ). Hết hạn mà không hủy bỏ, mọi dữ liệu ghép đôi sẽ bị xóa sạch.".to_string(),
        )
    };

    tx.commit().await?;

    let updated = row_to_couple_info(&updated_row)?;
    let resp = build_couple_status_response(&state, updated.clone(), auth.user_id, false, Some(msg.clone())).await?;

    let mut targets = vec![current.user_1_id];
    if let Some(u2) = current.user_2_id {
        targets.push(u2);
    }
    let event = WsEvent::CoupleLifecycleUpdated {
        couple_id: updated.id,
        actor_id: auth.user_id,
        status: CoupleStatus::BreakupPending,
        total_love_days: resp
            .couple
            .as_ref()
            .map(|c| c.total_love_days)
            .unwrap_or(0),
        message: Some(msg),
        updated_at: now,
    };
    publish_ws_event_to_users(&state, &targets, &event).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// POST /api/v1/couple/reunite -> Option 2: Reunite within 30 days (both partners confirm to restore continuously)
pub async fn reunite_couple(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleStatusResponse>>)> {
    let mut tx = state.db.pg_pool.begin().await?;

    let lock_sql = format!(
        "SELECT {COUPLE_SELECT_COLUMNS} \
         FROM couples \
         WHERE (user_1_id = $1 OR user_2_id = $1) \
           AND status = 'BREAKUP_PENDING' \
         FOR UPDATE"
    );
    let row = sqlx::query(&lock_sql)
        .bind(auth.user_id)
        .fetch_optional(&mut *tx)
        .await?;

    let Some(row) = row else {
        return Err(AppError::NotFound(
            "Không có trạng thái tạm chia tay trong thời hạn 30 ngày".to_string(),
        ));
    };

    let current = row_to_couple_info(&row)?;
    if current.scheduled_delete_at.is_some() {
        return Err(AppError::BadRequest(
            "Đang có lịch xóa vĩnh viễn 3 ngày. Hãy hủy lịch xóa trước khi xác nhận quay lại.".to_string(),
        ));
    }

    let now = Utc::now();
    if let Some(requested_at) = current.breakup_requested_at
        && now >= requested_at + Duration::days(BREAKUP_RECOVERY_WINDOW_DAYS) {
            return Err(AppError::BadRequest(
                "Đã quá thời hạn 30 ngày khôi phục cặp đôi".to_string(),
            ));
        }

    let Some(user_2_id) = current.user_2_id else {
        return Err(AppError::BadRequest(
            "Không tìm thấy người thương trong liên kết cặp đôi".to_string(),
        ));
    };

    let mut confirmed = current.reunion_confirmed_by.clone();
    if !confirmed.contains(&auth.user_id) {
        confirmed.push(auth.user_id);
    }

    let both_confirmed =
        confirmed.contains(&current.user_1_id) && confirmed.contains(&user_2_id);
    let confirmed_json = serde_json::to_value(&confirmed)
        .map_err(|e| AppError::Internal(format!("Serialize reunion_confirmed_by failed: {e}")))?;

    let updated_row = if both_confirmed {
        let target_status = if current.married_at.is_some() {
            "MARRIED"
        } else {
            "ACTIVE"
        };
        let sql = format!(
            "UPDATE couples \
             SET status = $1, \
                 breakup_requested_at = NULL, \
                 breakup_requested_by = NULL, \
                 scheduled_delete_at = NULL, \
                 reunion_confirmed_by = '[]'::jsonb \
             WHERE id = $2 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        sqlx::query(&sql)
            .bind(target_status)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?
    } else {
        let sql = format!(
            "UPDATE couples \
             SET reunion_confirmed_by = $1 \
             WHERE id = $2 \
             RETURNING {COUPLE_SELECT_COLUMNS}"
        );
        sqlx::query(&sql)
            .bind(&confirmed_json)
            .bind(current.id)
            .fetch_one(&mut *tx)
            .await?
    };

    tx.commit().await?;

    let updated = row_to_couple_info(&updated_row)?;
    let sync_unlocks = both_confirmed;
    let pre_enriched = enrich_couple_with_milestones(&state, updated.clone(), sync_unlocks).await?;
    let total_days = pre_enriched.total_love_days;
    let msg = if both_confirmed {
        format!(
            "Mừng hai bạn đã tìm lại được nhau! Mọi kỷ niệm và {total_days} ngày yêu vẫn luôn ở đây."
        )
    } else {
        "Đã ghi nhận mong muốn quay lại của bạn — đang chờ người thương xác nhận.".to_string()
    };

    let resp = build_couple_status_response(&state, updated.clone(), auth.user_id, sync_unlocks, Some(msg.clone())).await?;
    let event = WsEvent::CoupleLifecycleUpdated {
        couple_id: updated.id,
        actor_id: auth.user_id,
        status: updated.status,
        total_love_days: total_days,
        message: Some(msg),
        updated_at: now,
    };
    publish_ws_event_to_users(&state, &[current.user_1_id, user_2_id], &event).await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(resp))))
}

/// GET /api/couple/anniversaries & GET /api/v1/couple/anniversaries
pub async fn list_anniversaries(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<AnniversaryDto>>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::BadRequest("Bạn chưa có không gian cặp đôi".to_string()));
    };

    if !matches!(
        couple.status,
        CoupleStatus::Active | CoupleStatus::Married | CoupleStatus::BreakupPending
    ) {
        return Err(AppError::BadRequest("Ghép đôi chưa hoàn tất".to_string()));
    }

    let rows = sqlx::query(
        "SELECT id, couple_id, title, event_date, is_recurring, icon, created_at \
         FROM anniversaries \
         WHERE couple_id = $1 \
         ORDER BY event_date ASC",
    )
    .bind(couple.id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let dtos = rows
        .iter()
        .map(row_to_anniversary_dto)
        .collect::<Result<Vec<_>, _>>()?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(dtos))))
}

/// POST /api/couple/anniversaries & POST /api/v1/couple/anniversaries
pub async fn create_anniversary(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateAnniversaryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<AnniversaryDto>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::BadRequest("Bạn chưa có không gian cặp đôi".to_string()));
    };

    if !matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married) {
        return Err(AppError::BadRequest("Ghép đôi chưa hoàn tất".to_string()));
    }

    let title = payload.title.trim();
    if title.is_empty() || title.chars().count() > 128 {
        return Err(AppError::BadRequest(
            "Tiêu đề ngày kỷ niệm phải từ 1 đến 128 ký tự".to_string(),
        ));
    }

    let icon = payload.icon.trim();
    let safe_icon = if icon.is_empty() || icon.len() > 32 {
        "heart"
    } else {
        icon
    };

    let row = sqlx::query(
        "INSERT INTO anniversaries (id, couple_id, title, event_date, is_recurring, icon, created_at) \
         VALUES (gen_random_uuid(), $1, $2, $3, $4, $5, NOW()) \
         RETURNING id, couple_id, title, event_date, is_recurring, icon, created_at",
    )
    .bind(couple.id)
    .bind(title)
    .bind(payload.event_date)
    .bind(payload.is_recurring)
    .bind(safe_icon)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = row_to_anniversary_dto(&row)?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// PUT /api/couple/annive-date & PUT /api/v1/couple/annive-date
pub async fn update_annive_date(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateAnniveDateRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<CoupleInfoDto>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::BadRequest("Bạn chưa có không gian cặp đôi".to_string()));
    };

    let anniv_sql = format!(
        "UPDATE couples \
         SET anniversary_date = $1, love_start_date = $1 \
         WHERE id = $2 \
         RETURNING {COUPLE_SELECT_COLUMNS}"
    );
    let row = sqlx::query(&anniv_sql)
        .bind(payload.love_start_date)
        .bind(couple.id)
        .fetch_one(&state.db.pg_pool)
        .await?;

    let updated = enrich_couple_with_milestones(&state, row_to_couple_info(&row)?, true).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(updated))))
}

/// DELETE /api/couple/anniversaries/{id} & DELETE /api/v1/couple/anniversaries/{id}
pub async fn delete_anniversary(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::BadRequest("Bạn chưa có không gian cặp đôi".to_string()));
    };

    let result = sqlx::query(
        "DELETE FROM anniversaries \
         WHERE id = $1 AND couple_id = $2",
    )
    .bind(id)
    .bind(couple.id)
    .execute(&state.db.pg_pool)
    .await?;

    if result.rows_affected() == 0 {
        return Err(AppError::NotFound("Không tìm thấy ngày kỷ niệm để xóa".to_string()));
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

// ==========================================
// SHARED MEMORIES & E2EE JOURNAL API
// ==========================================

/// POST /api/memories -> Create a shared E2EE memory
pub async fn create_shared_memory(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateSharedMemoryRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<SharedMemoryDto>>)> {
    let title = payload.title.trim();
    let encrypted_content = payload.encrypted_content.trim();
    let nonce = payload.nonce.trim();

    if encrypted_content.is_empty() || encrypted_content.len() > MAX_ENCRYPTED_NOTE_LEN {
        return Err(AppError::BadRequest(
            "Valid encrypted_content is required".to_string(),
        ));
    }

    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::Forbidden(
            "Active couple required to create a memory".to_string(),
        ));
    };

    if !matches!(couple.status, CoupleStatus::Active | CoupleStatus::Married) {
        return Err(AppError::Forbidden(
            "Couple must be ACTIVE or MARRIED to create memories".to_string(),
        ));
    }

    let expected_prefix = format!("/media/couple/{}/", couple.id);
    let sanitized_image_url = match payload
        .image_url
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        Some(url) => {
            let Some(filename) = url.strip_prefix(&expected_prefix) else {
                return Err(AppError::BadRequest(
                    "Invalid couple memory image_url".to_string(),
                ));
            };
            if !is_valid_couple_media_filename(filename) {
                return Err(AppError::BadRequest(
                    "Invalid couple memory image filename".to_string(),
                ));
            }
            Some(url)
        }
        None => None,
    };

    let memory_id = Uuid::now_v7();
    let row = sqlx::query(
        "INSERT INTO shared_memories \
             (id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) \
         RETURNING id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date, created_at",
    )
    .bind(memory_id)
    .bind(couple.id)
    .bind(auth.user_id)
    .bind(title)
    .bind(encrypted_content)
    .bind(nonce)
    .bind(sanitized_image_url)
    .bind(payload.memory_date)
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = row_to_shared_memory_dto(&row)?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// GET /api/memories -> List shared memories with pagination
pub async fn get_shared_memories(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<MemoriesQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<SharedMemoriesPage>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::NotFound(
            "No active couple found for memories".to_string(),
        ));
    };

    if !matches!(
        couple.status,
        CoupleStatus::Active | CoupleStatus::Married | CoupleStatus::BreakupPending
    ) {
        return Ok((
            StatusCode::OK,
            Json(ApiResponse::ok(SharedMemoriesPage {
                memories: Vec::new(),
                next_before_date: None,
                next_before: None,
                has_more: false,
            })),
        ));
    }

    let limit = query
        .limit
        .unwrap_or(DEFAULT_MEMORIES_LIMIT)
        .clamp(1, MAX_MEMORIES_LIMIT);
    let fetch_limit = limit + 1;

    let rows = if let (Some(before_date), Some(before_ts)) = (query.before_date, query.before) {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date, created_at \
             FROM shared_memories \
             WHERE couple_id = $1 AND (memory_date, created_at) < ($2, $3) \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $4",
        )
        .bind(couple.id)
        .bind(before_date)
        .bind(before_ts)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else if let Some(before_ts) = query.before {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date, created_at \
             FROM shared_memories \
             WHERE couple_id = $1 AND created_at < $2 \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $3",
        )
        .bind(couple.id)
        .bind(before_ts)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    } else {
        sqlx::query(
            "SELECT id, couple_id, author_id, title, encrypted_content, nonce, image_url, memory_date, created_at \
             FROM shared_memories \
             WHERE couple_id = $1 \
             ORDER BY memory_date DESC, created_at DESC \
             LIMIT $2",
        )
        .bind(couple.id)
        .bind(fetch_limit)
        .fetch_all(&state.db.pg_pool)
        .await?
    };

    let limit_usize = usize::try_from(limit).unwrap_or(30);
    let mut memories = Vec::with_capacity(rows.len().min(limit_usize));
    let mut has_more = false;
    let mut next_before_date = None;
    let mut next_before = None;

    for (idx, row) in rows.into_iter().enumerate() {
        if idx < limit_usize {
            let dto = row_to_shared_memory_dto(&row)?;
            next_before_date = Some(dto.memory_date);
            next_before = Some(dto.created_at);
            memories.push(dto);
        } else {
            has_more = true;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SharedMemoriesPage {
            memories,
            next_before_date,
            next_before,
            has_more,
        })),
    ))
}

/// DELETE /api/memories/:id -> Delete a shared memory
pub async fn delete_shared_memory(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<bool>>)> {
    let Some(couple) = fetch_live_couple_for_user(&state, auth.user_id).await? else {
        return Err(AppError::Forbidden(
            "Active couple required to delete memories".to_string(),
        ));
    };

    let result = sqlx::query(
        "DELETE FROM shared_memories WHERE id = $1 AND couple_id = $2",
    )
    .bind(id)
    .bind(couple.id)
    .execute(&state.db.pg_pool)
    .await?;

    if result.rows_affected() == 0 {
        return Err(AppError::NotFound("Kỷ niệm không tồn tại hoặc đã bị xóa".to_string()));
    }

    // Best-effort delete from legacy couple_memories if present
    let _ = sqlx::query("DELETE FROM couple_memories WHERE id = $1 AND couple_id = $2")
        .bind(id)
        .bind(couple.id)
        .execute(&state.db.pg_pool)
        .await;

    Ok((StatusCode::OK, Json(ApiResponse::ok(true))))
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;

    fn sample_couple(status: CoupleStatus, start: DateTime<Utc>) -> CoupleInfoDto {
        CoupleInfoDto {
            id: Uuid::nil(),
            invite_code: "TEST99".to_string(),
            user_1_id: Uuid::from_u128(1),
            user_2_id: Some(Uuid::from_u128(2)),
            couple_title: "Test Couple".to_string(),
            anniversary_date: start,
            love_start_date: Some(start),
            status,
            created_at: start,
            married_at: None,
            frozen_days: None,
            marriage_confirmed_by: Vec::new(),
            breakup_requested_at: None,
            breakup_requested_by: None,
            scheduled_delete_at: None,
            reunion_confirmed_by: Vec::new(),
            total_love_days: 0,
            next_milestone_days: None,
            milestones: Vec::new(),
            latest_unlocked_milestone_days: None,
            anniversary_years: None,
        }
    }

    #[test]
    fn continuous_love_days_and_milestones_unlock_accurately() {
        let start = Utc.with_ymd_and_hms(2025, 1, 1, 0, 0, 0).unwrap();
        let now = Utc.with_ymd_and_hms(2026, 1, 1, 12, 0, 0).unwrap();
        let couple = sample_couple(CoupleStatus::Active, start);

        let days = compute_effective_love_days(&couple, now);
        assert_eq!(days, 365);

        let unlocked_map = HashMap::new();
        let (milestones, next_days, latest_days) = build_milestone_dtos(days, &unlocked_map, now);

        assert_eq!(latest_days, Some(365));
        assert_eq!(next_days, Some(730));
        let reached: Vec<i64> = milestones
            .iter()
            .filter(|m| m.unlocked)
            .map(|m| m.milestone_days)
            .collect();
        assert_eq!(reached, vec![3, 10, 30, 100, 200, 300, 365]);
    }

    #[test]
    fn married_status_freezes_counter_at_frozen_days() {
        let start = Utc.with_ymd_and_hms(2024, 1, 1, 0, 0, 0).unwrap();
        let later = Utc.with_ymd_and_hms(2026, 11, 20, 0, 0, 0).unwrap();
        let mut couple = sample_couple(CoupleStatus::Married, start);
        couple.married_at = Some(Utc.with_ymd_and_hms(2025, 6, 1, 0, 0, 0).unwrap());
        couple.frozen_days = Some(517);

        let days = compute_effective_love_days(&couple, later);
        assert_eq!(days, 517);
    }

    #[test]
    fn breakup_termination_schedules_three_days_within_thirty_day_cap() {
        let breakup_at = Utc.with_ymd_and_hms(2026, 11, 1, 10, 0, 0).unwrap();
        let confirm_immediate = Utc.with_ymd_and_hms(2026, 11, 1, 10, 5, 0).unwrap();
        let sched1 = compute_termination_schedule(breakup_at, confirm_immediate);
        assert_eq!(sched1, confirm_immediate + Duration::days(3));

        let late_confirm = Utc.with_ymd_and_hms(2026, 11, 29, 10, 0, 0).unwrap();
        let sched2 = compute_termination_schedule(breakup_at, late_confirm);
        assert_eq!(sched2, breakup_at + Duration::days(30));
    }

    #[test]
    fn marry_couple_rejects_client_pin_bypass_and_requires_both_partners() {
        let bypass_req = MarryCoupleRequest {
            password: None,
            pin_verified: true,
            require_partner_confirm: false,
        };
        assert!(extract_required_marriage_password(&bypass_req).is_err());

        let blank_pwd_req = MarryCoupleRequest {
            password: Some("   ".to_string()),
            pin_verified: true,
            require_partner_confirm: false,
        };
        assert!(extract_required_marriage_password(&blank_pwd_req).is_err());

        let valid_pwd_req = MarryCoupleRequest {
            password: Some("SecretPass1!".to_string()),
            pin_verified: false,
            require_partner_confirm: false,
        };
        assert_eq!(
            extract_required_marriage_password(&valid_pwd_req).ok(),
            Some("SecretPass1!")
        );

        let u1 = Uuid::from_u128(1);
        let u2 = Uuid::from_u128(2);
        assert!(!should_finalize_marriage(&[u1], u1, u2));
        assert!(should_finalize_marriage(&[u1, u2], u1, u2));
    }
}
