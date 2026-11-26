use std::collections::HashMap;

use axum::{
    extract::{Extension, State},
    http::StatusCode,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use shared_types::{ApiResponse, UserLocationDto, WsEvent};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

pub const REDIS_LOCATIONS_GEO_KEY: &str = "user_locations:geo";
const LOCATION_CACHE_TTL_SECS: i64 = 86_400; // 24h
const MAX_CITY_DISTRICT_CHARS: usize = 160;

#[derive(Debug, Clone)]
pub struct CachedLocation {
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    pub is_sharing_enabled: bool,
    pub updated_at: DateTime<Utc>,
}

pub fn redis_location_hash_key(user_id: Uuid) -> String {
    format!("user_location:{user_id}")
}

/// Computes the great-circle distance in kilometers between two WGS84 coordinates
/// using the Haversine formula.
pub fn haversine_km(lat1: f64, lon1: f64, lat2: f64, lon2: f64) -> f64 {
    const EARTH_RADIUS_KM: f64 = 6371.0;
    let d_lat = (lat2 - lat1).to_radians();
    let d_lon = (lon2 - lon1).to_radians();
    let lat1_rad = lat1.to_radians();
    let lat2_rad = lat2.to_radians();

    let a = (d_lat / 2.0).sin().powi(2)
        + lat1_rad.cos() * lat2_rad.cos() * (d_lon / 2.0).sin().powi(2);
    let c = 2.0 * a.sqrt().atan2((1.0 - a).max(0.0).sqrt());
    EARTH_RADIUS_KM * c
}

pub fn validate_coordinates(latitude: f64, longitude: f64) -> AppResult<()> {
    if !latitude.is_finite() || !(-90.0..=90.0).contains(&latitude) {
        return Err(AppError::BadRequest(
            "Vĩ độ (latitude) không hợp lệ, phải nằm trong [-90, 90]".to_string(),
        ));
    }
    if !longitude.is_finite() || !(-180.0..=180.0).contains(&longitude) {
        return Err(AppError::BadRequest(
            "Kinh độ (longitude) không hợp lệ, phải nằm trong [-180, 180]".to_string(),
        ));
    }
    Ok(())
}

pub fn normalize_province_label(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(MAX_CITY_DISTRICT_CHARS).collect())
}

pub fn extract_province_token(raw: Option<&str>) -> Option<String> {
    let clean = raw.map(str::trim).filter(|s| !s.is_empty())?;
    let segments: Vec<&str> = clean
        .split(',')
        .map(str::trim)
        .filter(|seg| !seg.is_empty())
        .collect();
    if segments.is_empty() {
        return None;
    }
    if segments.len() == 1 {
        return Some(segments[0].to_string());
    }
    let first_lower = segments[0].to_ascii_lowercase();
    let is_vn_sub_admin = first_lower.starts_with("tp.")
        || first_lower.starts_with("tp ")
        || first_lower.starts_with("quận ")
        || first_lower.starts_with("quan ")
        || first_lower.starts_with("huyện ")
        || first_lower.starts_with("huyen ")
        || first_lower.starts_with("thị xã ")
        || first_lower.starts_with("thi xa ")
        || first_lower.starts_with("phường ")
        || first_lower.starts_with("phuong ")
        || first_lower.starts_with("xã ")
        || first_lower.starts_with("xa ");
    if is_vn_sub_admin {
        Some(segments[1].to_string())
    } else {
        Some(segments[0].to_string())
    }
}

pub fn format_distance_label(distance_km: Option<f64>) -> Option<String> {
    let d = distance_km?;
    if !d.is_finite() || d < 0.0 {
        return None;
    }
    if d < 1.0 {
        let meters = (d * 1000.0).round().max(1.0) as i64;
        Some(format!("{meters} m"))
    } else if d < 10.0 {
        Some(format!("{d:.1} km"))
    } else {
        Some(format!("{} km", d.round() as i64))
    }
}

async fn load_user_saved_location(
    state: &AppState,
    user_id: Uuid,
    require_sharing_enabled: bool,
) -> AppResult<Option<(f64, f64, String)>> {
    if let Some(cached) = get_cached_user_location(state, user_id).await {
        if !require_sharing_enabled || cached.is_sharing_enabled {
            return Ok(Some((
                cached.latitude,
                cached.longitude,
                cached.city_district,
            )));
        }
        return Ok(None);
    }

    let row = sqlx::query(
        "SELECT latitude, longitude, city_district, is_sharing_enabled \
         FROM user_locations \
         WHERE user_id = $1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let Some(row) = row else {
        return Ok(None);
    };
    let is_sharing: bool = row.try_get("is_sharing_enabled")?;
    if require_sharing_enabled && !is_sharing {
        return Ok(None);
    }
    let lat: f64 = row.try_get("latitude")?;
    let lng: f64 = row.try_get("longitude")?;
    let city_district: String = row.try_get("city_district")?;
    Ok(Some((lat, lng, city_district)))
}

pub async fn resolve_author_publish_location(
    state: &AppState,
    user_id: Uuid,
    lat: Option<f64>,
    lng: Option<f64>,
    province: Option<&str>,
) -> AppResult<(Option<f64>, Option<f64>, Option<String>)> {
    let explicit_coords = match (lat, lng) {
        (Some(la), Some(ln)) => {
            validate_coordinates(la, ln)?;
            Some((la, ln))
        }
        (None, None) => None,
        _ => {
            return Err(AppError::BadRequest(
                "Cần truyền đầy đủ cả lat và lng hoặc bỏ trống cả hai".to_string(),
            ));
        }
    };

    let explicit_province = normalize_province_label(province);
    if explicit_coords.is_some() && explicit_province.is_some() {
        return Ok((
            explicit_coords.map(|c| c.0),
            explicit_coords.map(|c| c.1),
            explicit_province,
        ));
    }

    let saved = load_user_saved_location(state, user_id, true).await?;
    let (resolved_lat, resolved_lng) = match explicit_coords {
        Some((la, ln)) => (Some(la), Some(ln)),
        None => match saved {
            Some((la, ln, _)) => (Some(la), Some(ln)),
            None => (None, None),
        },
    };
    let resolved_province = explicit_province.or_else(|| {
        saved.and_then(|(_, _, area)| normalize_province_label(Some(area.as_str())))
    });

    Ok((resolved_lat, resolved_lng, resolved_province))
}

pub async fn resolve_viewer_reference_location(
    state: &AppState,
    user_id: Uuid,
    lat: Option<f64>,
    lng: Option<f64>,
    province: Option<&str>,
) -> AppResult<(Option<f64>, Option<f64>, Option<String>)> {
    let explicit_coords = match (lat, lng) {
        (Some(la), Some(ln)) => {
            validate_coordinates(la, ln)?;
            Some((la, ln))
        }
        (None, None) => None,
        _ => {
            return Err(AppError::BadRequest(
                "Cần truyền đầy đủ cả lat và lng hoặc bỏ trống cả hai".to_string(),
            ));
        }
    };

    let explicit_province = normalize_province_label(province);
    let saved = if explicit_coords.is_none() || explicit_province.is_none() {
        load_user_saved_location(state, user_id, false).await?
    } else {
        None
    };

    let (resolved_lat, resolved_lng) = match explicit_coords {
        Some((la, ln)) => (Some(la), Some(ln)),
        None => match saved {
            Some((la, ln, _)) => (Some(la), Some(ln)),
            None => (None, None),
        },
    };
    let resolved_province = explicit_province.or_else(|| {
        saved.and_then(|(_, _, area)| normalize_province_label(Some(area.as_str())))
    });
    let province_token = extract_province_token(resolved_province.as_deref());

    Ok((resolved_lat, resolved_lng, province_token))
}

pub async fn get_cached_user_location(state: &AppState, user_id: Uuid) -> Option<CachedLocation> {
    let mut conn = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
        .ok()?;

    let key = redis_location_hash_key(user_id);
    let fields: HashMap<String, String> = redis::cmd("HGETALL")
        .arg(&key)
        .query_async(&mut conn)
        .await
        .ok()?;

    if fields.is_empty() {
        return None;
    }

    let latitude = fields.get("lat")?.parse::<f64>().ok()?;
    let longitude = fields.get("lng")?.parse::<f64>().ok()?;
    let city_district = fields.get("city_district").cloned().unwrap_or_default();
    let is_sharing_enabled = fields
        .get("is_sharing")
        .map(|v| v == "1" || v.eq_ignore_ascii_case("true"))
        .unwrap_or(false);
    let updated_at = fields
        .get("updated_at")
        .and_then(|raw| DateTime::parse_from_rfc3339(raw).ok())
        .map(|dt| dt.with_timezone(&Utc))
        .unwrap_or_else(Utc::now);

    Some(CachedLocation {
        latitude,
        longitude,
        city_district,
        is_sharing_enabled,
        updated_at,
    })
}

pub async fn cache_user_location_in_redis(
    state: &AppState,
    user_id: Uuid,
    latitude: f64,
    longitude: f64,
    city_district: &str,
    is_sharing_enabled: bool,
    updated_at: DateTime<Utc>,
) {
    let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    else {
        return;
    };

    let hash_key = redis_location_hash_key(user_id);
    let updated_str = updated_at.to_rfc3339();
    let sharing_flag = if is_sharing_enabled { "1" } else { "0" };

    let _: Result<(), _> = redis::cmd("HSET")
        .arg(&hash_key)
        .arg("lat")
        .arg(latitude.to_string())
        .arg("lng")
        .arg(longitude.to_string())
        .arg("city_district")
        .arg(city_district)
        .arg("is_sharing")
        .arg(sharing_flag)
        .arg("updated_at")
        .arg(&updated_str)
        .query_async(&mut conn)
        .await;

    let _: Result<i64, _> = redis::cmd("EXPIRE")
        .arg(&hash_key)
        .arg(LOCATION_CACHE_TTL_SECS)
        .query_async(&mut conn)
        .await;

    if is_sharing_enabled {
        // Redis GEOADD expects longitude first, then latitude
        let _: Result<i64, _> = redis::cmd("GEOADD")
            .arg(REDIS_LOCATIONS_GEO_KEY)
            .arg(longitude)
            .arg(latitude)
            .arg(user_id.to_string())
            .query_async(&mut conn)
            .await;
    } else {
        let _: Result<i64, _> = redis::cmd("ZREM")
            .arg(REDIS_LOCATIONS_GEO_KEY)
            .arg(user_id.to_string())
            .query_async(&mut conn)
            .await;
    }
}

#[derive(Debug, Deserialize)]
pub struct UpdateLocationBody {
    #[serde(default, alias = "lat")]
    pub latitude: Option<f64>,
    #[serde(default, alias = "lng")]
    pub longitude: Option<f64>,
    #[serde(default)]
    pub city_district: Option<String>,
    #[serde(default)]
    pub region_name: Option<String>,
    #[serde(default)]
    pub country_code: Option<String>,
    #[serde(default = "default_location_sharing_enabled")]
    pub is_sharing_enabled: bool,
}

fn default_location_sharing_enabled() -> bool {
    true
}

#[derive(Debug, Serialize)]
pub struct UserLocationWithRegionDto {
    #[serde(flatten)]
    pub location: UserLocationDto,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub region_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub country_code: Option<String>,
}

/// POST /api/location/update (and /api/v1/location/update, /api/v1/users/me/location)
/// Updates the authenticated user's global WGS84 GPS coordinates, dynamic region_name/country_code,
/// & sharing flag in PostgreSQL and Redis GEO/Hash, then pushes `WsEvent::FriendLocationUpdated`.
pub async fn update_location(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<UpdateLocationBody>,
) -> AppResult<(StatusCode, Json<ApiResponse<UserLocationWithRegionDto>>)> {
    let latitude = payload.latitude.ok_or_else(|| {
        AppError::BadRequest("Thiếu trường latitude (lat) hợp lệ trong [-90, 90]".to_string())
    })?;
    let longitude = payload.longitude.ok_or_else(|| {
        AppError::BadRequest("Thiếu trường longitude (lng) hợp lệ trong [-180, 180]".to_string())
    })?;
    validate_coordinates(latitude, longitude)?;

    let region_name_opt = payload
        .region_name
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let city_district_opt = payload
        .city_district
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let city_district = region_name_opt
        .clone()
        .or(city_district_opt)
        .unwrap_or_default();

    if city_district.chars().count() > MAX_CITY_DISTRICT_CHARS {
        return Err(AppError::BadRequest(
            "Tên khu vực (region_name / city_district) tối đa 160 ký tự".to_string(),
        ));
    }

    let country_code = payload
        .country_code
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_ascii_uppercase().chars().take(8).collect::<String>());
    let stored_region = (!city_district.is_empty()).then(|| city_district.clone());

    let now = Utc::now();

    sqlx::query(
        "INSERT INTO user_locations (user_id, latitude, longitude, city_district, region_name, country_code, is_sharing_enabled, updated_at) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) \
         ON CONFLICT (user_id) DO UPDATE \
         SET latitude = EXCLUDED.latitude, \
             longitude = EXCLUDED.longitude, \
             city_district = EXCLUDED.city_district, \
             region_name = EXCLUDED.region_name, \
             country_code = EXCLUDED.country_code, \
             is_sharing_enabled = EXCLUDED.is_sharing_enabled, \
             updated_at = EXCLUDED.updated_at",
    )
    .bind(auth.user_id)
    .bind(latitude)
    .bind(longitude)
    .bind(&city_district)
    .bind(&stored_region)
    .bind(&country_code)
    .bind(payload.is_sharing_enabled)
    .bind(now)
    .execute(&state.db.pg_pool)
    .await?;

    // Sync fast cache on Redis Hash + GEO sorted set
    cache_user_location_in_redis(
        &state,
        auth.user_id,
        latitude,
        longitude,
        &city_district,
        payload.is_sharing_enabled,
        now,
    )
    .await;

    // Broadcast real-time location update only to accepted (and non-blocked) friends.
    // When sharing is disabled, strip coordinates from the WS payload for privacy.
    let friend_rows = sqlx::query(
        "SELECT CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END AS friend_id \
         FROM friendships f \
         WHERE (f.requester_id = $1 OR f.addressee_id = $1) \
           AND f.status = 'accepted' \
           AND NOT EXISTS ( \
               SELECT 1 FROM user_blocks b \
               WHERE (b.blocker_id = $1 AND b.blocked_id = CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END) \
                  OR (b.blocked_id = $1 AND b.blocker_id = CASE WHEN f.requester_id = $1 THEN f.addressee_id ELSE f.requester_id END) \
           )",
    )
    .bind(auth.user_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let (ws_lat, ws_lng) = if payload.is_sharing_enabled {
        (Some(latitude), Some(longitude))
    } else {
        (None, None)
    };

    let event = WsEvent::FriendLocationUpdated {
        user_id: auth.user_id,
        latitude: ws_lat,
        longitude: ws_lng,
        city_district: city_district.clone(),
        is_sharing_enabled: payload.is_sharing_enabled,
        updated_at: now,
    };

    if let Ok(encoded) = serde_json::to_string(&event) {
        if let Ok(mut conn) = state
            .db
            .redis_client
            .get_multiplexed_async_connection()
            .await
        {
            for row in friend_rows {
                if let Ok(friend_id) = row.try_get::<Uuid, _>("friend_id") {
                    let _: Result<i64, _> = redis::cmd("PUBLISH")
                        .arg(format!("user_channel:{friend_id}"))
                        .arg(&encoded)
                        .query_async(&mut conn)
                        .await;
                }
            }
            // Echo to user's own channel for multi-device sync
            let _: Result<i64, _> = redis::cmd("PUBLISH")
                .arg(format!("user_channel:{}", auth.user_id))
                .arg(&encoded)
                .query_async(&mut conn)
                .await;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(UserLocationWithRegionDto {
            location: UserLocationDto {
                user_id: auth.user_id,
                latitude,
                longitude,
                city_district,
                is_sharing_enabled: payload.is_sharing_enabled,
                updated_at: now,
            },
            region_name: stored_region,
            country_code,
        })),
    ))
}

#[cfg(test)]
mod tests {
    use super::{extract_province_token, format_distance_label, haversine_km, validate_coordinates};

    #[test]
    fn haversine_same_point_is_zero() {
        let d = haversine_km(10.7769, 106.7009, 10.7769, 106.7009);
        assert!(d.abs() < 1e-9);
    }

    #[test]
    fn haversine_hcmc_district1_to_tan_son_nhat_is_realistic() {
        // Ben Thanh Market (10.7725, 106.6980) -> Tan Son Nhat Airport (10.8185, 106.6588) ~ 6.7 km
        let d = haversine_km(10.7725, 106.6980, 10.8185, 106.6588);
        assert!(d > 6.0 && d < 7.5, "unexpected distance: {d}");
    }

    #[test]
    fn haversine_global_hemispheres_and_antimeridian() {
        // Tokyo (35.6762, 139.6503) -> New York (40.7128, -74.0060) ~ 10,848 km
        let tokyo_ny = haversine_km(35.6762, 139.6503, 40.7128, -74.0060);
        assert!(tokyo_ny > 10_700.0 && tokyo_ny < 11_000.0, "unexpected Tokyo-NY: {tokyo_ny}");

        // Southern + Western hemispheres: Sydney (-33.8688, 151.2093) -> Sao Paulo (-23.5505, -46.6333)
        let sydney_sp = haversine_km(-33.8688, 151.2093, -23.5505, -46.6333);
        assert!(sydney_sp > 13_000.0 && sydney_sp < 13_800.0, "unexpected Sydney-SP: {sydney_sp}");

        // Antimeridian crossing: (0.0, 179.0) -> (0.0, -179.0) ~ 222.4 km
        let dateline = haversine_km(0.0, 179.0, 0.0, -179.0);
        assert!(dateline > 215.0 && dateline < 230.0, "unexpected antimeridian: {dateline}");
    }

    #[test]
    fn validates_global_wgs84_bounds_and_formats_distance() {
        assert!(validate_coordinates(35.6762, 139.6503).is_ok());
        assert!(validate_coordinates(40.7128, -74.0060).is_ok());
        assert!(validate_coordinates(-90.0, -180.0).is_ok());
        assert!(validate_coordinates(90.0, 180.0).is_ok());
        assert!(validate_coordinates(90.1, 0.0).is_err());
        assert!(validate_coordinates(0.0, -180.1).is_err());
        assert!(validate_coordinates(f64::NAN, 0.0).is_err());

        assert_eq!(format_distance_label(Some(0.45)).as_deref(), Some("450 m"));
        assert_eq!(format_distance_label(Some(2.54)).as_deref(), Some("2.5 km"));
        assert_eq!(
            extract_province_token(Some("Tokyo, Nhật Bản")).as_deref(),
            Some("Tokyo")
        );
        assert_eq!(
            extract_province_token(Some("TP. Thái Nguyên, Thái Nguyên")).as_deref(),
            Some("Thái Nguyên")
        );
    }
}
