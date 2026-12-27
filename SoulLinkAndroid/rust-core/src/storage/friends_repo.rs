use std::cmp::Ordering;

use chrono::{DateTime, Utc};
use rusqlite::{OptionalExtension, params};
use shared_types::{FriendItemDto, FriendLocationDto, UserContactDto};

use crate::{FriendLocationInfo, error::AppError, storage::LocalCacheDb};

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

impl LocalCacheDb {
    pub fn upsert_friend_items(&self, friends: &[FriendItemDto]) -> Result<(), AppError> {
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        let now = Utc::now().to_rfc3339();

        {
            let mut stmt = tx
                .prepare_cached(
                    "INSERT INTO cached_friends (
                         user_id, friendship_id, username, display_name, public_key_x25519,
                         avatar_url, bio, relation_type, is_online, is_verified_real_user,
                         mood_emoji, mood_text, last_seen_at, cached_at
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14)
                     ON CONFLICT(user_id) DO UPDATE SET
                         friendship_id = excluded.friendship_id,
                         username = excluded.username,
                         display_name = excluded.display_name,
                         public_key_x25519 = CASE WHEN excluded.public_key_x25519 <> '' THEN excluded.public_key_x25519 ELSE cached_friends.public_key_x25519 END,
                         avatar_url = excluded.avatar_url,
                         bio = excluded.bio,
                         relation_type = excluded.relation_type,
                         is_online = excluded.is_online,
                         is_verified_real_user = excluded.is_verified_real_user,
                         mood_emoji = excluded.mood_emoji,
                         mood_text = excluded.mood_text,
                         last_seen_at = excluded.last_seen_at,
                         cached_at = excluded.cached_at",
                )
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to prepare cached_friends upsert: {err}"),
                })?;
            for f in friends {
                stmt.execute(params![
                    f.user_id.to_string(),
                    f.friendship_id.to_string(),
                    f.username,
                    f.display_name,
                    f.public_key_x25519,
                    f.avatar_url,
                    f.bio,
                    f.relation_type,
                    i32::from(f.is_online),
                    i32::from(f.is_verified_real_user),
                    f.mood_emoji,
                    f.mood_text,
                    f.last_seen_at.to_rfc3339(),
                    now,
                ])
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to upsert cached friend: {err}"),
                })?;
            }
        }

        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit cached_friends transaction: {err}"),
        })?;
        Ok(())
    }

    pub fn sync_friend_locations(
        &self,
        locations: &[FriendLocationDto],
        is_full_snapshot: bool,
    ) -> Result<(), AppError> {
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;
        let now = Utc::now().to_rfc3339();

        if is_full_snapshot {
            tx.execute(
                "UPDATE cached_friends
                 SET is_sharing_enabled = 0,
                     distance_km = NULL,
                     latitude = NULL,
                     longitude = NULL,
                     city_district = ''",
                [],
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to reset sharing state in cache: {err}"),
            })?;
        }

        {
            let mut stmt = tx
                .prepare_cached(
                    "INSERT INTO cached_friends (
                         user_id, friendship_id, username, display_name, avatar_url,
                         relation_type, is_online, is_verified_real_user, mood_emoji, mood_text,
                         latitude, longitude, city_district, distance_km,
                         is_sharing_enabled, location_updated_at, cached_at
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17)
                     ON CONFLICT(user_id) DO UPDATE SET
                         friendship_id = excluded.friendship_id,
                         username = excluded.username,
                         display_name = excluded.display_name,
                         avatar_url = excluded.avatar_url,
                         relation_type = excluded.relation_type,
                         is_online = excluded.is_online,
                         is_verified_real_user = excluded.is_verified_real_user,
                         mood_emoji = excluded.mood_emoji,
                         mood_text = excluded.mood_text,
                         latitude = excluded.latitude,
                         longitude = excluded.longitude,
                         city_district = excluded.city_district,
                         distance_km = excluded.distance_km,
                         is_sharing_enabled = excluded.is_sharing_enabled,
                         location_updated_at = excluded.location_updated_at,
                         cached_at = excluded.cached_at",
                )
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to prepare friend location upsert: {err}"),
                })?;
            for item in locations {
                let eff_lat = if item.is_sharing_enabled {
                    Some(item.latitude)
                } else {
                    None
                };
                let eff_lng = if item.is_sharing_enabled {
                    Some(item.longitude)
                } else {
                    None
                };
                let eff_city = if item.is_sharing_enabled {
                    item.city_district.as_str()
                } else {
                    ""
                };
                let eff_distance = if item.is_sharing_enabled {
                    item.distance_km
                } else {
                    None
                };
                stmt.execute(params![
                    item.user_id.to_string(),
                    item.friendship_id.to_string(),
                    item.username,
                    item.display_name,
                    item.avatar_url,
                    item.relation_type,
                    i32::from(item.is_online),
                    i32::from(item.is_verified_real_user),
                    item.mood_emoji,
                    item.mood_text,
                    eff_lat,
                    eff_lng,
                    eff_city,
                    eff_distance,
                    i32::from(item.is_sharing_enabled),
                    item.updated_at.to_rfc3339(),
                    now,
                ])
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to cache friend location: {err}"),
                })?;
            }
        }

        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit friend locations: {err}"),
        })?;
        Ok(())
    }

    pub fn remove_friend(&self, id_or_user_id: &str) -> Result<(), AppError> {
        let clean = id_or_user_id.trim();
        if clean.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "ID bạn bè không được để trống".to_string(),
            });
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "DELETE FROM cached_friends WHERE user_id = ?1 OR friendship_id = ?1",
            params![clean],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to remove friend from cache: {err}"),
        })?;
        Ok(())
    }

    pub fn upsert_my_location(
        &self,
        lat: f64,
        lng: f64,
        city_district: &str,
        is_sharing: bool,
        updated_at: &str,
    ) -> Result<(), AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO my_location_state (id, latitude, longitude, city_district, is_sharing_enabled, updated_at)
             VALUES (1, ?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(id) DO UPDATE SET
                 latitude = excluded.latitude,
                 longitude = excluded.longitude,
                 city_district = excluded.city_district,
                 is_sharing_enabled = excluded.is_sharing_enabled,
                 updated_at = excluded.updated_at",
            params![lat, lng, city_district, i32::from(is_sharing), updated_at],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to persist local location state: {err}"),
        })?;
        Ok(())
    }

    pub fn get_my_location(&self) -> Option<(f64, f64, String, bool)> {
        let (lat, lng, city, sharing, _) = self.get_my_location_with_updated_at()?;
        Some((lat, lng, city, sharing))
    }

    pub fn get_my_location_with_updated_at(&self) -> Option<(f64, f64, String, bool, String)> {
        let conn = self.conn.lock().ok()?;
        conn.query_row(
            "SELECT latitude, longitude, city_district, is_sharing_enabled, updated_at FROM my_location_state WHERE id = 1",
            [],
            |row| {
                let lat: f64 = row.get(0)?;
                let lng: f64 = row.get(1)?;
                let city: String = row.get(2)?;
                let sharing: i32 = row.get(3)?;
                let updated_at: String = row.get(4)?;
                Ok((lat, lng, city, sharing != 0, updated_at))
            },
        )
        .optional()
        .ok()
        .flatten()
    }

    pub fn query_friends_by_area(
        &self,
        area_filter: Option<&str>,
    ) -> Result<Vec<FriendLocationInfo>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;

        let my_coords: Option<(f64, f64)> = conn
            .query_row(
                "SELECT latitude, longitude FROM my_location_state WHERE id = 1",
                [],
                |row| Ok((row.get::<_, f64>(0)?, row.get::<_, f64>(1)?)),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read my_location_state: {err}"),
            })?;

        let filter_kw = area_filter
            .map(|s| s.trim().to_lowercase())
            .filter(|s| !s.is_empty());

        let mut stmt = conn
            .prepare(
                "SELECT user_id, friendship_id, username, display_name, avatar_url,
                        relation_type, is_online, is_verified_real_user, mood_emoji, mood_text,
                        latitude, longitude, city_district, distance_km,
                        is_sharing_enabled, location_updated_at, last_seen_at
                 FROM cached_friends",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare cached_friends query: {err}"),
            })?;

        let rows = stmt
            .query_map([], |row| {
                let is_online_int: i32 = row.get(6)?;
                let is_verified_int: i32 = row.get(7)?;
                let is_sharing_int: i32 = row.get(14)?;
                let is_sharing = is_sharing_int != 0;
                let lat_opt: Option<f64> = row.get(10)?;
                let lng_opt: Option<f64> = row.get(11)?;
                let stored_distance: Option<f64> = row.get(13)?;
                let distance_km = if is_sharing {
                    match (stored_distance, my_coords, lat_opt, lng_opt) {
                        (Some(d), _, _, _) => Some(d),
                        (None, Some((my_lat, my_lng)), Some(lat), Some(lng)) => {
                            Some(haversine_km(my_lat, my_lng, lat, lng))
                        }
                        _ => None,
                    }
                } else {
                    None
                };
                let updated_at: Option<String> = row.get(15)?;
                let last_seen_at: Option<String> = row.get(16)?;

                Ok(FriendLocationInfo {
                    user_id: row.get(0)?,
                    friendship_id: row.get(1)?,
                    username: row.get(2)?,
                    display_name: row.get(3)?,
                    avatar_url: row.get(4)?,
                    relation_type: row.get(5)?,
                    is_online: is_online_int != 0,
                    is_verified_real_user: is_verified_int != 0,
                    mood_emoji: row.get(8)?,
                    mood_text: row.get(9)?,
                    latitude: lat_opt.unwrap_or(0.0),
                    longitude: lng_opt.unwrap_or(0.0),
                    city_district: row.get(12)?,
                    distance_km,
                    is_sharing_enabled: is_sharing,
                    updated_at: updated_at.or(last_seen_at).unwrap_or_default(),
                })
            })
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query cached_friends: {err}"),
            })?;

        let mut items = Vec::new();
        for row_res in rows {
            let item = row_res.map_err(|err| AppError::Storage {
                reason: format!("Failed to decode cached_friends row: {err}"),
            })?;
            if let Some(ref kw) = filter_kw
                && (!item.is_sharing_enabled || !item.city_district.to_lowercase().contains(kw))
            {
                continue;
            }
            items.push(item);
        }

        items.sort_by(|a, b| {
            b.is_verified_real_user
                .cmp(&a.is_verified_real_user)
                .then_with(|| match (a.distance_km, b.distance_km) {
                    (Some(da), Some(db)) => da
                        .partial_cmp(&db)
                        .unwrap_or(Ordering::Equal)
                        .then_with(|| a.display_name.cmp(&b.display_name)),
                    (Some(_), None) => Ordering::Less,
                    (None, Some(_)) => Ordering::Greater,
                    (None, None) => a.display_name.cmp(&b.display_name),
                })
        });

        Ok(items)
    }

    pub fn get_friend_contact(&self, user_id: &str) -> Option<(String, String)> {
        let conn = self.conn.lock().ok()?;
        let row: Option<(String, String)> = conn
            .query_row(
                "SELECT display_name, public_key_x25519 FROM cached_friends WHERE LOWER(user_id) = LOWER(?1) LIMIT 1",
                params![user_id.trim()],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .ok()
            .flatten();
        row.and_then(|(name, pk)| {
            let clean_pk = pk.trim().to_string();
            if clean_pk.is_empty() {
                None
            } else {
                let clean_name = if name.trim().is_empty() {
                    "Bạn bè".to_string()
                } else {
                    name
                };
                Some((clean_name, clean_pk))
            }
        })
    }

    pub fn update_friend_presence(&self, user_id: &str, is_online: bool) -> Result<(), AppError> {
        let clean = user_id.trim();
        if clean.is_empty() {
            return Ok(());
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let now = Utc::now().to_rfc3339();
        conn.execute(
            "UPDATE cached_friends SET is_online = ?1, last_seen_at = ?2 WHERE LOWER(user_id) = LOWER(?3)",
            params![i32::from(is_online), now, clean],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update cached friend presence: {err}"),
        })?;
        Ok(())
    }

    pub fn upsert_friend_from_contact(
        &self,
        friendship_id: &str,
        contact: &UserContactDto,
        relation_type: &str,
        accepted_at: DateTime<Utc>,
    ) -> Result<(), AppError> {
        let now = accepted_at.to_rfc3339();
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO cached_friends (
                 user_id, friendship_id, username, display_name, public_key_x25519,
                 avatar_url, bio, relation_type, is_online, is_verified_real_user,
                 mood_emoji, mood_text, last_seen_at, cached_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, '', ?7, ?8, ?9, '', '', ?10, ?11)
             ON CONFLICT(user_id) DO UPDATE SET
                 friendship_id = CASE WHEN excluded.friendship_id <> '' THEN excluded.friendship_id ELSE cached_friends.friendship_id END,
                 username = CASE WHEN excluded.username <> '' THEN excluded.username ELSE cached_friends.username END,
                 display_name = CASE WHEN excluded.display_name <> '' THEN excluded.display_name ELSE cached_friends.display_name END,
                 public_key_x25519 = CASE WHEN excluded.public_key_x25519 <> '' THEN excluded.public_key_x25519 ELSE cached_friends.public_key_x25519 END,
                 avatar_url = COALESCE(excluded.avatar_url, cached_friends.avatar_url),
                 relation_type = CASE WHEN excluded.relation_type <> '' THEN excluded.relation_type ELSE cached_friends.relation_type END,
                 is_online = excluded.is_online,
                 is_verified_real_user = excluded.is_verified_real_user,
                 last_seen_at = excluded.last_seen_at,
                 cached_at = excluded.cached_at",
            params![
                contact.id.to_string(),
                friendship_id.trim(),
                contact.username,
                contact.display_name,
                contact.public_key_x25519,
                contact.avatar_url,
                relation_type,
                i32::from(contact.is_online),
                i32::from(contact.is_verified_real_user),
                contact.last_seen_at.to_rfc3339(),
                now,
            ],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to upsert accepted friend contact: {err}"),
        })?;
        Ok(())
    }

    pub fn update_friend_location_by_user(
        &self,
        user_id: &str,
        latitude: Option<f64>,
        longitude: Option<f64>,
        city_district: &str,
        is_sharing_enabled: bool,
        updated_at: DateTime<Utc>,
    ) -> Result<(), AppError> {
        let clean = user_id.trim();
        if clean.is_empty() {
            return Ok(());
        }
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let my_coords: Option<(f64, f64)> = conn
            .query_row(
                "SELECT latitude, longitude FROM my_location_state WHERE id = 1",
                [],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read my_location_state for distance calc: {err}"),
            })?;
        let distance_km = if is_sharing_enabled {
            match (my_coords, latitude, longitude) {
                (Some((my_lat, my_lng)), Some(lat), Some(lng)) => {
                    Some(haversine_km(my_lat, my_lng, lat, lng))
                }
                _ => None,
            }
        } else {
            None
        };
        let eff_lat = if is_sharing_enabled { latitude } else { None };
        let eff_lng = if is_sharing_enabled { longitude } else { None };
        let eff_city = if is_sharing_enabled {
            city_district
        } else {
            ""
        };
        conn.execute(
            "UPDATE cached_friends
             SET latitude = ?1,
                 longitude = ?2,
                 city_district = ?3,
                 distance_km = ?4,
                 is_sharing_enabled = ?5,
                 location_updated_at = ?6,
                 cached_at = ?7
             WHERE LOWER(user_id) = LOWER(?8)",
            params![
                eff_lat,
                eff_lng,
                eff_city,
                distance_km,
                i32::from(is_sharing_enabled),
                updated_at.to_rfc3339(),
                Utc::now().to_rfc3339(),
                clean,
            ],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update cached friend location: {err}"),
        })?;
        Ok(())
    }

    pub fn upsert_friend_public_key(
        &self,
        user_id: &str,
        username: &str,
        display_name: &str,
        public_key: &str,
    ) {
        if public_key.trim().is_empty() {
            return;
        }
        let Ok(conn) = self.conn.lock() else {
            return;
        };
        let now = Utc::now().to_rfc3339();
        let _ = conn.execute(
            "INSERT INTO cached_friends (user_id, username, display_name, public_key_x25519, cached_at)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(user_id) DO UPDATE SET
                 public_key_x25519 = excluded.public_key_x25519,
                 cached_at = excluded.cached_at",
            params![user_id.trim(), username, display_name, public_key.trim(), now],
        );
    }

    pub fn replace_friends_moods(
        &self,
        items: &[crate::FriendMoodStatusRecord],
    ) -> Result<(), AppError> {
        let now = Utc::now().to_rfc3339();
        let mut conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let tx = conn.transaction().map_err(|err| AppError::Storage {
            reason: format!("SQLite transaction error: {err}"),
        })?;

        tx.execute("DELETE FROM cached_friends_moods", [])
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to clear cached_friends_moods: {err}"),
            })?;

        {
            let mut stmt = tx
                .prepare_cached(
                    "INSERT INTO cached_friends_moods (
                         user_id, username, display_name, avatar_url, emoji, status_text,
                         updated_at, is_couple, is_online, sort_order, cached_at
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
                )
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to prepare cached_friends_moods insert: {err}"),
                })?;
            for (idx, item) in items.iter().enumerate() {
                let sort_order = i64::try_from(idx).unwrap_or(i64::MAX);
                stmt.execute(params![
                    item.user_id,
                    item.username,
                    item.display_name,
                    item.avatar_url,
                    item.emoji,
                    item.status_text,
                    item.updated_at,
                    i32::from(item.is_couple),
                    i32::from(item.is_online),
                    sort_order,
                    now,
                ])
                .map_err(|err| AppError::Storage {
                    reason: format!("Failed to insert cached_friends_moods: {err}"),
                })?;
            }
        }

        tx.commit().map_err(|err| AppError::Storage {
            reason: format!("Failed to commit cached_friends_moods: {err}"),
        })?;
        Ok(())
    }

    pub fn get_cached_friends_moods(&self) -> Result<Vec<crate::FriendMoodStatusRecord>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT user_id, username, display_name, avatar_url, emoji, status_text,
                        updated_at, is_couple, is_online
                 FROM cached_friends_moods
                 ORDER BY sort_order ASC",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare cached_friends_moods query: {err}"),
            })?;

        let rows = stmt
            .query_map([], |row| {
                let is_couple: i32 = row.get(7)?;
                let is_online: i32 = row.get(8)?;
                Ok(crate::FriendMoodStatusRecord {
                    user_id: row.get(0)?,
                    username: row.get(1)?,
                    display_name: row.get(2)?,
                    avatar_url: row.get(3)?,
                    emoji: row.get(4)?,
                    status_text: row.get(5)?,
                    updated_at: row.get(6)?,
                    is_couple: is_couple != 0,
                    is_online: is_online != 0,
                })
            })
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to query cached_friends_moods: {err}"),
            })?;

        let mut out = Vec::new();
        for r in rows {
            out.push(r.map_err(|err| AppError::Storage {
                reason: format!("Failed to decode cached_friends_moods row: {err}"),
            })?);
        }
        Ok(out)
    }
}
