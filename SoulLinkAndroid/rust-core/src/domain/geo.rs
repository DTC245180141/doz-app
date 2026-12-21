use std::collections::HashSet;

use chrono::{DateTime, Local, Utc};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AreaFilterKind {
    All,
    Nearby5km,
    Area,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AreaFilterChipRecord {
    pub id: String,
    pub label: String,
    pub kind: AreaFilterKind,
    pub area_keyword: Option<String>,
    pub count: i32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct FriendGeoInput {
    pub user_id: String,
    pub city_district: String,
    pub latitude: f64,
    pub longitude: f64,
    pub distance_km: Option<f64>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RadarBlipRecord {
    pub user_id: String,
    pub bearing_deg: f32,
    pub normalized_radius: f32,
}

pub fn calculate_bearing_degrees(from_lat: f64, from_lng: f64, to_lat: f64, to_lng: f64) -> f32 {
    let lat1 = from_lat.to_radians();
    let lat2 = to_lat.to_radians();
    let d_lng = (to_lng - from_lng).to_radians();
    let y = d_lng.sin() * lat2.cos();
    let x = lat1.cos() * lat2.sin() - lat1.sin() * lat2.cos() * d_lng.cos();
    let deg = (y.atan2(x).to_degrees() + 360.0) % 360.0;
    deg as f32
}

pub fn bearing_to_vietnamese_cardinal(bearing_deg: f32) -> String {
    let normalized = ((bearing_deg % 360.0) + 360.0) % 360.0;
    let label = if !(22.5..337.5).contains(&normalized) {
        "Bắc"
    } else if normalized < 67.5 {
        "Đông Bắc"
    } else if normalized < 112.5 {
        "Đông"
    } else if normalized < 157.5 {
        "Đông Nam"
    } else if normalized < 202.5 {
        "Nam"
    } else if normalized < 247.5 {
        "Tây Nam"
    } else if normalized < 292.5 {
        "Tây"
    } else {
        "Tây Bắc"
    };
    label.to_string()
}

pub fn format_distance_label(distance_km: Option<f64>) -> String {
    let Some(dist) = distance_km else {
        return "Chưa rõ khoảng cách".to_string();
    };
    if !dist.is_finite() {
        return "Chưa rõ khoảng cách".to_string();
    }
    if dist < 1.0 {
        let meters = (dist * 1000.0).round() as i64;
        let clamped = meters.max(10);
        format!("Cách bạn {clamped} m")
    } else {
        let rounded = (dist * 10.0).round() / 10.0;
        format!("Cách bạn {rounded} km")
    }
}

pub fn format_relative_time_vi(iso_timestamp: &str) -> String {
    let trimmed = iso_timestamp.trim();
    if trimmed.is_empty() {
        return "Vừa xong".to_string();
    }
    let Ok(parsed) = DateTime::parse_from_rfc3339(trimmed) else {
        return "Vừa xong".to_string();
    };
    let minutes = Utc::now()
        .signed_duration_since(parsed.with_timezone(&Utc))
        .num_minutes()
        .max(0);
    if minutes < 1 {
        "Vừa xong".to_string()
    } else if minutes < 60 {
        format!("{minutes} phút trước")
    } else if minutes < 24 * 60 {
        format!("{} giờ trước", minutes / 60)
    } else if minutes < 48 * 60 {
        "Hôm qua".to_string()
    } else {
        format!("{} ngày trước", minutes / (24 * 60))
    }
}

fn is_hidden_incognito_area_label(label: &str) -> bool {
    let normalized = label.trim().to_lowercase();
    normalized.is_empty() || normalized == "chế độ ẩn danh"
}

pub fn build_area_filter_chips(
    friends: &[FriendGeoInput],
    my_area: &str,
) -> Vec<AreaFilterChipRecord> {
    let nearby_count = friends
        .iter()
        .filter(|f| f.distance_km.is_some_and(|d| d <= 5.0))
        .count() as i32;

    let mut chips = vec![
        AreaFilterChipRecord {
            id: "all".to_string(),
            label: "Tất cả".to_string(),
            kind: AreaFilterKind::All,
            area_keyword: None,
            count: friends.len() as i32,
        },
        AreaFilterChipRecord {
            id: "nearby_5km".to_string(),
            label: "Gần tôi < 5km".to_string(),
            kind: AreaFilterKind::Nearby5km,
            area_keyword: None,
            count: nearby_count,
        },
    ];

    let mut area_counts: Vec<(String, i32)> = Vec::new();
    if !my_area.trim().is_empty()
        && let Some(city_token) = my_area
            .split(',')
            .map(str::trim)
            .rfind(|t| !is_hidden_incognito_area_label(t))
    {
        area_counts.push((city_token.to_string(), 0));
    }

    for friend in friends {
        let mut seen_for_friend = HashSet::new();
        for token in friend
            .city_district
            .split(',')
            .map(str::trim)
            .filter(|t| !is_hidden_incognito_area_label(t))
        {
            let lower = token.to_lowercase();
            if !seen_for_friend.insert(lower.clone()) {
                continue;
            }
            if let Some((_, count)) = area_counts
                .iter_mut()
                .find(|(k, _)| k.eq_ignore_ascii_case(token) || k.to_lowercase() == lower)
            {
                *count += 1;
            } else {
                area_counts.push((token.to_string(), 1));
            }
        }
    }

    area_counts.sort_by_key(|a| std::cmp::Reverse(a.1));
    for (area_name, count) in area_counts.into_iter().take(10) {
        chips.push(AreaFilterChipRecord {
            id: format!("area:{}", area_name.to_lowercase()),
            label: area_name.clone(),
            kind: AreaFilterKind::Area,
            area_keyword: Some(area_name),
            count,
        });
    }

    chips
}

pub fn compute_radar_blips(
    friends: &[FriendGeoInput],
    my_lat: f64,
    my_lng: f64,
) -> Vec<RadarBlipRecord> {
    if friends.is_empty() {
        return Vec::new();
    }
    let has_ref = my_lat != 0.0 || my_lng != 0.0;
    let max_dist_km = friends
        .iter()
        .filter_map(|f| f.distance_km)
        .fold(5.0_f64, f64::max)
        .max(5.0);

    friends
        .iter()
        .enumerate()
        .map(|(idx, friend)| {
            let bearing_deg = if has_ref {
                calculate_bearing_degrees(my_lat, my_lng, friend.latitude, friend.longitude)
            } else {
                ((idx * 67) % 360) as f32
            };
            let dist = friend.distance_km.unwrap_or((idx + 1) as f64 * 1.2);
            let normalized_radius = ((dist / max_dist_km) as f32).clamp(0.18, 0.92);
            RadarBlipRecord {
                user_id: friend.user_id.clone(),
                bearing_deg,
                normalized_radius,
            }
        })
        .collect()
}

#[uniffi::export]
pub fn calculate_bearing_degrees_shared(
    from_lat: f64,
    from_lng: f64,
    to_lat: f64,
    to_lng: f64,
) -> f32 {
    calculate_bearing_degrees(from_lat, from_lng, to_lat, to_lng)
}

#[uniffi::export]
pub fn bearing_to_vietnamese_cardinal_shared(bearing_deg: f32) -> String {
    bearing_to_vietnamese_cardinal(bearing_deg)
}

#[uniffi::export]
pub fn format_distance_label_shared(distance_km: Option<f64>) -> String {
    format_distance_label(distance_km)
}

#[uniffi::export]
pub fn format_relative_time_vi_shared(iso_timestamp: String) -> String {
    format_relative_time_vi(&iso_timestamp)
}

/// Format an ISO-8601 / RFC-3339 timestamp into readable local `HH:mm` for chat bubbles.
pub fn format_chat_time_hh_mm(iso_timestamp: &str) -> String {
    let trimmed = iso_timestamp.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if let Ok(parsed) = DateTime::parse_from_rfc3339(trimmed) {
        return parsed.with_timezone(&Local).format("%H:%M").to_string();
    }
    if trimmed.len() == 5
        && trimmed.as_bytes().get(2) == Some(&b':')
        && trimmed[..2].bytes().all(|b| b.is_ascii_digit())
        && trimmed[3..].bytes().all(|b| b.is_ascii_digit())
    {
        return trimmed.to_string();
    }
    if let Some((_, time_part)) = trimmed.split_once('T')
        && let Some(hhmm) = time_part.get(..5)
    {
        let bytes = hhmm.as_bytes();
        if bytes.get(2) == Some(&b':')
            && bytes[..2].iter().all(|b| b.is_ascii_digit())
            && bytes[3..].iter().all(|b| b.is_ascii_digit())
        {
            let hour = (bytes[0] - b'0') * 10 + (bytes[1] - b'0');
            let minute = (bytes[3] - b'0') * 10 + (bytes[4] - b'0');
            if hour < 24 && minute < 60 {
                return hhmm.to_string();
            }
        }
    }
    trimmed.to_string()
}

#[uniffi::export]
pub fn format_chat_time_hh_mm_shared(iso_timestamp: String) -> String {
    format_chat_time_hh_mm(&iso_timestamp)
}

#[uniffi::export]
pub fn build_area_filter_chips_shared(
    friends: Vec<FriendGeoInput>,
    my_area: String,
) -> Vec<AreaFilterChipRecord> {
    build_area_filter_chips(&friends, &my_area)
}

#[uniffi::export]
pub fn compute_radar_blips_shared(
    friends: Vec<FriendGeoInput>,
    my_lat: f64,
    my_lng: f64,
) -> Vec<RadarBlipRecord> {
    compute_radar_blips(&friends, my_lat, my_lng)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bearing_and_cardinal_directions_are_accurate() {
        let north = calculate_bearing_degrees(21.0, 105.8, 22.0, 105.8);
        assert!(north < 1.0 || north > 359.0);
        assert_eq!(bearing_to_vietnamese_cardinal(north), "Bắc");

        let east = calculate_bearing_degrees(0.0, 0.0, 0.0, 1.0);
        assert!((east - 90.0).abs() < 0.5);
        assert_eq!(bearing_to_vietnamese_cardinal(east), "Đông");
        assert_eq!(bearing_to_vietnamese_cardinal(225.0), "Tây Nam");
    }

    #[test]
    fn distance_and_relative_time_formatting() {
        assert_eq!(format_distance_label(None), "Chưa rõ khoảng cách");
        assert_eq!(format_distance_label(Some(0.002)), "Cách bạn 10 m");
        assert_eq!(format_distance_label(Some(0.45)), "Cách bạn 450 m");
        assert_eq!(format_distance_label(Some(3.26)), "Cách bạn 3.3 km");
        assert_eq!(format_relative_time_vi(""), "Vừa xong");
        assert_eq!(format_relative_time_vi("invalid"), "Vừa xong");
    }

    #[test]
    fn chat_time_formats_to_local_hh_mm() {
        let formatted = format_chat_time_hh_mm("2026-11-22T18:20:00Z");
        assert_eq!(formatted.len(), 5);
        assert_eq!(formatted.as_bytes().get(2), Some(&b':'));
        assert!(formatted[..2].bytes().all(|b| b.is_ascii_digit()));
        assert!(formatted[3..].bytes().all(|b| b.is_ascii_digit()));
        assert_eq!(format_chat_time_hh_mm("09:45"), "09:45");
        assert_eq!(format_chat_time_hh_mm("  "), "");
    }

    #[test]
    fn area_filter_chips_and_radar_blips_work() {
        let friends = vec![
            FriendGeoInput {
                user_id: "u1".to_string(),
                city_district: "Cầu Giấy, Hà Nội".to_string(),
                latitude: 21.03,
                longitude: 105.79,
                distance_km: Some(2.4),
            },
            FriendGeoInput {
                user_id: "u2".to_string(),
                city_district: "Chế độ ẩn danh".to_string(),
                latitude: 21.04,
                longitude: 105.80,
                distance_km: Some(8.0),
            },
        ];

        let chips = build_area_filter_chips(&friends, "Đống Đa, Hà Nội");
        assert_eq!(chips[0].id, "all");
        assert_eq!(chips[0].count, 2);
        assert_eq!(chips[1].id, "nearby_5km");
        assert_eq!(chips[1].count, 1);
        assert!(chips.iter().any(|c| c.label == "Hà Nội" && c.count == 1));
        assert!(!chips.iter().any(|c| c.label == "Chế độ ẩn danh"));

        let blips = compute_radar_blips(&friends, 21.02, 105.81);
        assert_eq!(blips.len(), 2);
        assert!((0.18..=0.92).contains(&blips[0].normalized_radius));
    }
}
