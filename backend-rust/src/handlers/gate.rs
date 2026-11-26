use axum::{
    extract::{Extension, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use sha2::{Digest, Sha256};
use shared_types::{
    ApiResponse, HardwareTelemetry, PerformanceTier, TelemetryPingRequest, TelemetryPingResponse,
    VerifyKeyRequest, VerifyKeyResponse,
};
use sqlx::{types::Json as SqlxJson, Row};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    jwt::issue_gate_token,
    middleware::zero_trust::VerifiedDevice,
    state::AppState,
};

const MAX_TELEMETRY_STR_LEN: usize = 128;
const MAX_DIAGNOSTIC_NOTE_LEN: usize = 512;

fn sanitize_telemetry(raw: Option<HardwareTelemetry>) -> AppResult<HardwareTelemetry> {
    let Some(hw) = raw else {
        return Err(AppError::BadRequest(
            "Missing Hardware Telemetry".to_string(),
        ));
    };

    let device_model = hw.device_model.trim().to_string();
    let manufacturer = hw.manufacturer.trim().to_string();
    let cpu_arch = hw.cpu_arch.trim().to_string();
    let app_version = {
        let v = hw.app_version.trim();
        if v.is_empty() {
            "0.1.0".to_string()
        } else {
            v.chars().take(32).collect()
        }
    };

    if device_model.is_empty()
        || manufacturer.is_empty()
        || cpu_arch.is_empty()
        || hw.total_ram_mb <= 0
        || hw.available_ram_mb < 0
        || hw.cpu_cores <= 0
    {
        return Err(AppError::BadRequest(
            "Missing Hardware Telemetry".to_string(),
        ));
    }

    Ok(HardwareTelemetry {
        device_model: device_model.chars().take(MAX_TELEMETRY_STR_LEN).collect(),
        manufacturer: manufacturer.chars().take(MAX_TELEMETRY_STR_LEN).collect(),
        android_sdk: hw.android_sdk.max(0),
        total_ram_mb: hw.total_ram_mb,
        available_ram_mb: hw.available_ram_mb.min(hw.total_ram_mb),
        cpu_cores: hw.cpu_cores,
        cpu_arch: cpu_arch.chars().take(32).collect(),
        app_version,
    })
}

pub async fn verify_key(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    Json(payload): Json<VerifyKeyRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<VerifyKeyResponse>>)> {
    let access_key = payload.access_key.trim();
    let device_id = payload.device_id.trim();

    if access_key.is_empty() {
        return Err(AppError::BadRequest("access_key is required".to_string()));
    }
    if device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }
    if device_id != verified_device.device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: payload device_id does not match signed X-Device-Id".to_string(),
        ));
    }

    // Mandatory hardware telemetry validation before key verification
    let hw = sanitize_telemetry(payload.hardware_info)?;
    let tier = PerformanceTier::from_total_ram_mb(hw.total_ram_mb);
    let optimization = tier.optimization_config();

    let key_hash = hex::encode(Sha256::digest(access_key.as_bytes()));

    let mut tx = state.db.pg_pool.begin().await?;

    let row = sqlx::query(
        "SELECT id, bound_device_id, bound_device_ids, max_devices, is_active, expires_at \
         FROM access_keys \
         WHERE key_hash = $1 \
         FOR UPDATE",
    )
    .bind(&key_hash)
    .fetch_optional(&mut *tx)
    .await?;

    let Some(row) = row else {
        return Err(AppError::Unauthorized(
            "Invalid developer access key".to_string(),
        ));
    };

    let access_key_id: Uuid = row.try_get("id")?;
    let bound_device_id: Option<String> = row.try_get("bound_device_id")?;
    let bound_device_ids_json: SqlxJson<Vec<String>> = row.try_get("bound_device_ids")?;
    let max_devices_raw: i32 = row.try_get("max_devices")?;
    let is_active: bool = row.try_get("is_active")?;
    let expires_at: Option<DateTime<Utc>> = row.try_get("expires_at")?;

    if !is_active {
        return Err(AppError::Forbidden(
            "Developer access key is inactive".to_string(),
        ));
    }

    if let Some(expiry) = expires_at {
        if expiry <= Utc::now() {
            return Err(AppError::Forbidden(
                "Developer access key has expired".to_string(),
            ));
        }
    }

    let max_devices = usize::try_from(max_devices_raw.max(1)).unwrap_or(1);
    let mut bound_devices = bound_device_ids_json.0;
    if let Some(legacy_device) = bound_device_id.as_deref() {
        if !legacy_device.is_empty() && !bound_devices.iter().any(|d| d == legacy_device) {
            bound_devices.push(legacy_device.to_string());
        }
    }

    let already_bound = bound_devices.iter().any(|d| d == device_id);
    if !already_bound {
        if bound_devices.len() >= max_devices {
            return Err(AppError::DeviceMismatch(format!(
                "Device Mismatch: access key has reached its maximum limit of {max_devices} bound device(s)"
            )));
        }

        bound_devices.push(device_id.to_string());
        sqlx::query(
            "UPDATE access_keys \
             SET bound_device_ids = $1, \
                 bound_device_id = COALESCE(bound_device_id, $2) \
             WHERE id = $3",
        )
        .bind(SqlxJson(&bound_devices))
        .bind(device_id)
        .bind(access_key_id)
        .execute(&mut *tx)
        .await?;
    } else if bound_device_id.is_none() {
        sqlx::query(
            "UPDATE access_keys \
             SET bound_device_id = $1, bound_device_ids = $2 \
             WHERE id = $3",
        )
        .bind(device_id)
        .bind(SqlxJson(&bound_devices))
        .bind(access_key_id)
        .execute(&mut *tx)
        .await?;
    }

    sqlx::query(
        "INSERT INTO device_telemetries (
             device_id, access_key_id, device_model, manufacturer, android_sdk,
             total_ram_mb, available_ram_mb, cpu_cores, cpu_arch,
             performance_tier, app_version, last_ping_at
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, NOW())
         ON CONFLICT (device_id) DO UPDATE SET
             access_key_id = EXCLUDED.access_key_id,
             device_model = EXCLUDED.device_model,
             manufacturer = EXCLUDED.manufacturer,
             android_sdk = EXCLUDED.android_sdk,
             total_ram_mb = EXCLUDED.total_ram_mb,
             available_ram_mb = EXCLUDED.available_ram_mb,
             cpu_cores = EXCLUDED.cpu_cores,
             cpu_arch = EXCLUDED.cpu_arch,
             performance_tier = EXCLUDED.performance_tier,
             app_version = EXCLUDED.app_version,
             last_ping_at = NOW()",
    )
    .bind(device_id)
    .bind(access_key_id)
    .bind(&hw.device_model)
    .bind(&hw.manufacturer)
    .bind(hw.android_sdk)
    .bind(hw.total_ram_mb)
    .bind(hw.available_ram_mb)
    .bind(hw.cpu_cores)
    .bind(&hw.cpu_arch)
    .bind(tier.as_db_str())
    .bind(&hw.app_version)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;

    tracing::info!(
        device_id = %device_id,
        model = %hw.device_model,
        manufacturer = %hw.manufacturer,
        android_sdk = hw.android_sdk,
        total_ram_mb = hw.total_ram_mb,
        tier = tier.as_db_str(),
        "Gate verified with hardware telemetry"
    );

    let (gate_token, token_expires_at) =
        issue_gate_token(&state.config.jwt_secret, access_key_id, device_id)?;

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VerifyKeyResponse {
            gate_token,
            expires_at: token_expires_at,
            tier: optimization.tier,
            max_image_cache_mb: optimization.max_image_cache_mb,
            enable_animations: optimization.enable_animations,
        })),
    ))
}

/// Làm mới ngầm `gate_token` cho thiết bị đã được bind Access Key hợp lệ trước đó.
pub async fn refresh_gate_token(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
) -> AppResult<(StatusCode, Json<ApiResponse<VerifyKeyResponse>>)> {
    let device_id = verified_device.device_id.trim();
    if device_id.is_empty() {
        return Err(AppError::BadRequest("device_id is required".to_string()));
    }

    let telemetry_row = sqlx::query(
        "SELECT access_key_id, total_ram_mb FROM device_telemetries WHERE device_id = $1",
    )
    .bind(device_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let linked_key_id: Option<Uuid> = telemetry_row
        .as_ref()
        .and_then(|r| r.try_get::<Option<Uuid>, _>("access_key_id").ok().flatten());
    let total_ram_mb: i64 = telemetry_row
        .as_ref()
        .and_then(|r| r.try_get::<i64, _>("total_ram_mb").ok())
        .unwrap_or(6144);

    let key_rows = sqlx::query(
        "SELECT id, bound_device_id, bound_device_ids, is_active, expires_at \
         FROM access_keys \
         WHERE is_active = TRUE AND (expires_at IS NULL OR expires_at > NOW())",
    )
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut matched_key_id: Option<Uuid> = None;
    for row in key_rows {
        let key_id: Uuid = row.try_get("id")?;
        let bound_device_id: Option<String> = row.try_get("bound_device_id")?;
        let bound_device_ids_json: SqlxJson<Vec<String>> = row.try_get("bound_device_ids")?;
        let is_bound = bound_device_id.as_deref() == Some(device_id)
            || bound_device_ids_json.0.iter().any(|d| d == device_id);
        if !is_bound {
            continue;
        }
        if Some(key_id) == linked_key_id {
            matched_key_id = Some(key_id);
            break;
        }
        if matched_key_id.is_none() {
            matched_key_id = Some(key_id);
        }
    }

    let Some(access_key_id) = matched_key_id else {
        return Err(AppError::Unauthorized(
            "Device is not bound to an active developer access key".to_string(),
        ));
    };

    let _ = sqlx::query(
        "UPDATE device_telemetries \
         SET access_key_id = COALESCE(access_key_id, $2), last_ping_at = NOW() \
         WHERE device_id = $1",
    )
    .bind(device_id)
    .bind(access_key_id)
    .execute(&state.db.pg_pool)
    .await;

    let tier = PerformanceTier::from_total_ram_mb(total_ram_mb);
    let optimization = tier.optimization_config();
    let (gate_token, token_expires_at) =
        issue_gate_token(&state.config.jwt_secret, access_key_id, device_id)?;

    tracing::info!(device_id = %device_id, "Gate token refreshed silently for bound device");

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VerifyKeyResponse {
            gate_token,
            expires_at: token_expires_at,
            tier: optimization.tier,
            max_image_cache_mb: optimization.max_image_cache_mb,
            enable_animations: optimization.enable_animations,
        })),
    ))
}

pub async fn telemetry_ping(
    State(state): State<AppState>,
    Extension(verified_device): Extension<VerifiedDevice>,
    Json(payload): Json<TelemetryPingRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<TelemetryPingResponse>>)> {
    let hw = sanitize_telemetry(Some(payload.hardware_info))?;
    let tier = PerformanceTier::from_total_ram_mb(hw.total_ram_mb);
    let optimization = tier.optimization_config();

    let note_clean = payload
        .diagnostic_note
        .map(|n| n.trim().to_string())
        .filter(|n| !n.is_empty())
        .map(|n| {
            let trimmed: String = n.chars().take(MAX_DIAGNOSTIC_NOTE_LEN).collect();
            format!(
                "[ws={} ping={:?}ms outbox={} cache={}MB] {}",
                payload.ws_connected,
                payload.ws_latency_ms,
                payload.outbox_pending,
                payload.image_cache_mb,
                trimmed
            )
        });

    let recorded_at = Utc::now();

    sqlx::query(
        "INSERT INTO device_telemetries (
             device_id, device_model, manufacturer, android_sdk,
             total_ram_mb, available_ram_mb, cpu_cores, cpu_arch,
             performance_tier, app_version, last_diagnostic_note, last_ping_at
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12)
         ON CONFLICT (device_id) DO UPDATE SET
             device_model = EXCLUDED.device_model,
             manufacturer = EXCLUDED.manufacturer,
             android_sdk = EXCLUDED.android_sdk,
             total_ram_mb = EXCLUDED.total_ram_mb,
             available_ram_mb = EXCLUDED.available_ram_mb,
             cpu_cores = EXCLUDED.cpu_cores,
             cpu_arch = EXCLUDED.cpu_arch,
             performance_tier = EXCLUDED.performance_tier,
             app_version = EXCLUDED.app_version,
             last_diagnostic_note = COALESCE(EXCLUDED.last_diagnostic_note, device_telemetries.last_diagnostic_note),
             last_ping_at = EXCLUDED.last_ping_at",
    )
    .bind(&verified_device.device_id)
    .bind(&hw.device_model)
    .bind(&hw.manufacturer)
    .bind(hw.android_sdk)
    .bind(hw.total_ram_mb)
    .bind(hw.available_ram_mb)
    .bind(hw.cpu_cores)
    .bind(&hw.cpu_arch)
    .bind(tier.as_db_str())
    .bind(&hw.app_version)
    .bind(&note_clean)
    .bind(recorded_at)
    .execute(&state.db.pg_pool)
    .await?;

    if let Some(ref note) = note_clean {
        tracing::warn!(
            device_id = %verified_device.device_id,
            model = %hw.device_model,
            tier = tier.as_db_str(),
            available_ram_mb = hw.available_ram_mb,
            total_ram_mb = hw.total_ram_mb,
            diagnostic = %note,
            "Tester submitted device diagnostic report"
        );
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(TelemetryPingResponse {
            recorded_at,
            optimization,
        })),
    ))
}
