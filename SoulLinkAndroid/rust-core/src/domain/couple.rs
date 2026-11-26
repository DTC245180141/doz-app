use chrono::{DateTime, Datelike, NaiveDate, Utc};
use shared_types::{
    calculate_continuous_love_days, canonical_milestone_specs, AnniversaryDto, CoupleStateKind,
    CoupleStatusResponse, SharedMemoryDto, UserMoodDto,
};

use crate::events::MilestoneCelebrationRecord;
use crate::storage::LocalCacheDb;
use crate::{
    AnniversaryRecord, CachedCoupleWidgetRecord, CoupleDashboardRecord, CoupleMilestoneRecord,
    JournalMemoryRecord, MoodRecord,
};

/// Trạng thái bảng điều khiển Couple hợp nhất kèm snapshot Widget và thông báo ăn mừng cột mốc.
#[derive(Debug, Clone, uniffi::Record)]
pub struct CoupleDashboardState {
    pub dashboard: CoupleDashboardRecord,
    pub widget_snapshot: CoupleWidgetSnapshotRecord,
    pub pending_celebration: Option<MilestoneCelebrationRecord>,
}

/// Dữ liệu hiển thị sẵn cho Glance LoveCounterWidget (Android & iOS WidgetKit).
#[derive(Debug, Clone, uniffi::Record)]
pub struct CoupleWidgetSnapshotRecord {
    pub is_paired: bool,
    pub couple_status: String,
    pub love_start_date: Option<String>,
    pub love_days_count: i64,
    pub frozen_days: Option<i64>,
    pub my_display_name: String,
    pub partner_name: Option<String>,
    pub my_initials: String,
    pub partner_initials: String,
    pub display_headline: String,
    pub milestone_badge_text: Option<String>,
    pub milestone_emoji: Option<String>,
    pub milestone_title: Option<String>,
    pub milestone_days: Option<i64>,
    pub next_milestone_days: Option<i64>,
    pub days_to_next_milestone: Option<i64>,
    pub updated_at: String,
}

/// Rút gọn tên hiển thị thành 1–2 ký tự viết hoa cho avatar trên Widget & Couple Card.
pub fn extract_initials(raw_name: &str) -> String {
    let parts: Vec<&str> = raw_name
        .split_whitespace()
        .filter(|s| !s.is_empty())
        .collect();
    match parts.len() {
        0 => "SL".to_string(),
        1 => parts[0]
            .chars()
            .next()
            .map(|c| c.to_uppercase().to_string())
            .unwrap_or_else(|| "SL".to_string()),
        _ => {
            let first = parts
                .first()
                .and_then(|s| s.chars().next())
                .unwrap_or('S');
            let last = parts
                .last()
                .and_then(|s| s.chars().next())
                .unwrap_or('L');
            format!("{}{}", first.to_uppercase(), last.to_uppercase())
        }
    }
}

pub fn build_widget_snapshot(
    dashboard: &CoupleDashboardRecord,
    my_display_name: &str,
    love_start_date_iso: Option<String>,
    now_iso: String,
) -> CoupleWidgetSnapshotRecord {
    let my_name = if my_display_name.trim().is_empty() {
        "Bạn".to_string()
    } else {
        my_display_name.trim().to_string()
    };
    let latest_unlocked = dashboard
        .milestones
        .iter()
        .filter(|m| m.unlocked)
        .max_by_key(|m| m.milestone_days);

    let effective_days = dashboard
        .frozen_days
        .unwrap_or(dashboard.love_days_count)
        .max(0);
    let days_to_next = dashboard
        .next_milestone_days
        .map(|target| (target - effective_days).max(0));

    let display_headline = if !dashboard.is_paired {
        "Ghép đôi trên Soul-Link".to_string()
    } else if dashboard.couple_status == "BREAKUP_PENDING" {
        format!("Tạm đóng băng • {effective_days} ngày")
    } else if dashboard.couple_status == "MARRIED" {
        format!("Đã kết hôn • {effective_days} ngày")
    } else {
        format!("{effective_days} ngày bên nhau")
    };

    let milestone_badge_text = latest_unlocked.map(|m| format!("{} {}", m.emoji, m.title));

    CoupleWidgetSnapshotRecord {
        is_paired: dashboard.is_paired,
        couple_status: dashboard.couple_status.clone(),
        love_start_date: love_start_date_iso,
        love_days_count: dashboard.love_days_count.max(0),
        frozen_days: dashboard.frozen_days,
        my_initials: extract_initials(&my_name),
        partner_initials: extract_initials(dashboard.partner_name.as_deref().unwrap_or("")),
        my_display_name: my_name,
        partner_name: dashboard.partner_name.clone(),
        display_headline,
        milestone_badge_text,
        milestone_emoji: latest_unlocked.map(|m| m.emoji.clone()),
        milestone_title: latest_unlocked.map(|m| m.title.clone()),
        milestone_days: latest_unlocked.map(|m| m.milestone_days),
        next_milestone_days: dashboard.next_milestone_days,
        days_to_next_milestone: days_to_next,
        updated_at: now_iso,
    }
}

pub fn cached_widget_to_snapshot(cached: &CachedCoupleWidgetRecord) -> CoupleWidgetSnapshotRecord {
    let my_name = if cached.my_display_name.trim().is_empty() {
        "Bạn".to_string()
    } else {
        cached.my_display_name.trim().to_string()
    };
    let effective_days = cached.frozen_days.unwrap_or(cached.love_days_count).max(0);
    let days_to_next = cached
        .next_milestone_days
        .map(|target| (target - effective_days).max(0));
    let display_headline = if !cached.is_paired {
        "Ghép đôi trên Soul-Link".to_string()
    } else if cached.couple_status == "BREAKUP_PENDING" {
        format!("Tạm đóng băng • {effective_days} ngày")
    } else if cached.couple_status == "MARRIED" {
        format!("Đã kết hôn • {effective_days} ngày")
    } else {
        format!("{effective_days} ngày bên nhau")
    };
    let milestone_badge_text = match (
        cached.milestone_emoji.as_deref(),
        cached.milestone_title.as_deref(),
    ) {
        (Some(emoji), Some(title)) => Some(format!("{emoji} {title}")),
        _ => None,
    };

    CoupleWidgetSnapshotRecord {
        is_paired: cached.is_paired,
        couple_status: cached.couple_status.clone(),
        love_start_date: cached.love_start_date.clone(),
        love_days_count: cached.love_days_count.max(0),
        frozen_days: cached.frozen_days,
        my_initials: extract_initials(&my_name),
        partner_initials: extract_initials(cached.partner_name.as_deref().unwrap_or("")),
        my_display_name: my_name,
        partner_name: cached.partner_name.clone(),
        display_headline,
        milestone_badge_text,
        milestone_emoji: cached.milestone_emoji.clone(),
        milestone_title: cached.milestone_title.clone(),
        milestone_days: cached.milestone_days,
        next_milestone_days: cached.next_milestone_days,
        days_to_next_milestone: days_to_next,
        updated_at: cached.updated_at.clone(),
    }
}

pub fn snapshot_to_cached_widget(snapshot: &CoupleWidgetSnapshotRecord) -> CachedCoupleWidgetRecord {
    CachedCoupleWidgetRecord {
        is_paired: snapshot.is_paired,
        couple_status: snapshot.couple_status.clone(),
        love_start_date: snapshot.love_start_date.clone(),
        love_days_count: snapshot.love_days_count,
        frozen_days: snapshot.frozen_days,
        my_display_name: snapshot.my_display_name.clone(),
        partner_name: snapshot.partner_name.clone(),
        milestone_emoji: snapshot.milestone_emoji.clone(),
        milestone_title: snapshot.milestone_title.clone(),
        milestone_days: snapshot.milestone_days,
        next_milestone_days: snapshot.next_milestone_days,
        updated_at: snapshot.updated_at.clone(),
    }
}

pub fn evaluate_milestone_celebration(
    db: &LocalCacheDb,
    dashboard: &CoupleDashboardRecord,
) -> Option<MilestoneCelebrationRecord> {
    if !dashboard.is_paired {
        return None;
    }
    let latest_days = dashboard.latest_unlocked_milestone_days?;
    if latest_days <= 0 {
        return None;
    }
    let last_celebrated = db.get_last_celebrated_milestone_days().unwrap_or(0);
    if latest_days <= last_celebrated {
        return None;
    }

    let badge = dashboard
        .milestones
        .iter()
        .find(|m| m.milestone_days == latest_days);
    let emoji = badge
        .map(|b| b.emoji.clone())
        .unwrap_or_else(|| "💞".to_string());
    let title = badge
        .map(|b| b.title.clone())
        .unwrap_or_else(|| format!("{latest_days} ngày yêu"));

    let (headline, body) = if let Some(years) = dashboard.anniversary_years.filter(|&y| y > 0) {
        (
            format!("Chúc mừng kỷ niệm {years} năm bên nhau!"),
            format!("Hai bạn đã đạt cột mốc {emoji} {title} ({latest_days} ngày yêu)."),
        )
    } else {
        (
            "Cột mốc tình yêu mới!".to_string(),
            format!("Chúc mừng hai bạn đã chạm mốc {emoji} {title} ({latest_days} ngày)!"),
        )
    };

    Some(MilestoneCelebrationRecord {
        milestone_days: latest_days,
        emoji,
        title,
        anniversary_years: dashboard.anniversary_years,
        headline,
        body,
    })
}

pub fn assemble_couple_dashboard_state(
    db: &LocalCacheDb,
    status: CoupleStatusResponse,
    mood_dto: Option<UserMoodDto>,
    anniversaries_dtos: Vec<AnniversaryDto>,
    memories_dtos: Vec<SharedMemoryDto>,
    my_display_name: &str,
) -> CoupleDashboardState {
    let now = Utc::now();
    let couple_status_str = match status.state {
        CoupleStateKind::Active => "ACTIVE",
        CoupleStateKind::Married => "MARRIED",
        CoupleStateKind::BreakupPending => "BREAKUP_PENDING",
        CoupleStateKind::Pending => "PENDING",
        CoupleStateKind::None => "NONE",
    }
    .to_string();

    let is_paired = matches!(
        status.state,
        CoupleStateKind::Active | CoupleStateKind::Married | CoupleStateKind::BreakupPending
    ) && status.couple.is_some();

    let current_mood = mood_dto.map(|m| MoodRecord {
        user_id: m.user_id.to_string(),
        emoji: m.emoji,
        status_text: m.status_text,
        updated_at: m.updated_at.to_rfc3339(),
    });

    if !is_paired {
        let invite_code = status.couple.as_ref().map(|c| c.invite_code.clone());
        let dashboard = CoupleDashboardRecord {
            is_paired: false,
            couple_status: couple_status_str,
            love_days_count: 0,
            partner_id: None,
            partner_name: None,
            partner_username: None,
            partner_avatar_url: None,
            partner_is_verified: false,
            invite_code,
            married_at: None,
            frozen_days: None,
            marriage_confirmed_by: Vec::new(),
            breakup_requested_at: None,
            breakup_requested_by: None,
            scheduled_delete_at: None,
            reunion_confirmed_by: Vec::new(),
            next_milestone_days: None,
            latest_unlocked_milestone_days: None,
            anniversary_years: None,
            milestones: Vec::new(),
            status_message: status.status_message,
            current_mood,
            anniversaries: Vec::new(),
            memories: Vec::new(),
        };
        let widget_snapshot =
            build_widget_snapshot(&dashboard, my_display_name, None, now.to_rfc3339());
        let _ = db.upsert_couple_widget(&snapshot_to_cached_widget(&widget_snapshot));
        return CoupleDashboardState {
            dashboard,
            widget_snapshot,
            pending_celebration: None,
        };
    }

    let Some(couple) = status.couple else {
        let dashboard = CoupleDashboardRecord {
            is_paired: false,
            couple_status: "NONE".to_string(),
            love_days_count: 0,
            partner_id: None,
            partner_name: None,
            partner_username: None,
            partner_avatar_url: None,
            partner_is_verified: false,
            invite_code: None,
            married_at: None,
            frozen_days: None,
            marriage_confirmed_by: Vec::new(),
            breakup_requested_at: None,
            breakup_requested_by: None,
            scheduled_delete_at: None,
            reunion_confirmed_by: Vec::new(),
            next_milestone_days: None,
            latest_unlocked_milestone_days: None,
            anniversary_years: None,
            milestones: Vec::new(),
            status_message: status.status_message,
            current_mood,
            anniversaries: Vec::new(),
            memories: Vec::new(),
        };
        let widget_snapshot =
            build_widget_snapshot(&dashboard, my_display_name, None, now.to_rfc3339());
        return CoupleDashboardState {
            dashboard,
            widget_snapshot,
            pending_celebration: None,
        };
    };

    let start_date = couple.love_start_date.unwrap_or(couple.anniversary_date);
    let frozen_days = couple.frozen_days.map(i64::from);
    let fallback_days = calculate_continuous_love_days(start_date, now);
    let computed_days = if couple.total_love_days > 0 || matches!(status.state, CoupleStateKind::Married) {
        frozen_days
            .filter(|_| matches!(status.state, CoupleStateKind::Married))
            .unwrap_or_else(|| couple.total_love_days.max(fallback_days))
    } else if matches!(status.state, CoupleStateKind::BreakupPending) {
        frozen_days.unwrap_or(fallback_days).max(0)
    } else {
        fallback_days
    };

    let specs = canonical_milestone_specs(computed_days);
    let mut milestones: Vec<CoupleMilestoneRecord> = specs
        .into_iter()
        .map(|(days, icon_key, title, emoji)| {
            let existing = couple.milestones.iter().find(|m| m.milestone_days == days);
            let unlocked =
                computed_days >= days || existing.map(|m| m.unlocked).unwrap_or(false);
            let unlocked_at = existing
                .and_then(|m| m.unlocked_at.map(|ts| ts.to_rfc3339()))
                .or_else(|| {
                    if unlocked {
                        Some((start_date + chrono::Duration::days(days.saturating_sub(1))).to_rfc3339())
                    } else {
                        None
                    }
                });

            CoupleMilestoneRecord {
                milestone_days: days,
                icon_key,
                title,
                emoji,
                unlocked,
                unlocked_at,
            }
        })
        .collect();

    if milestones.is_empty() && !couple.milestones.is_empty() {
        milestones = couple
            .milestones
            .iter()
            .map(|m| CoupleMilestoneRecord {
                milestone_days: m.milestone_days,
                icon_key: m.icon_key.clone(),
                title: m.title.clone(),
                emoji: m.emoji.clone(),
                unlocked: m.unlocked,
                unlocked_at: m.unlocked_at.map(|ts| ts.to_rfc3339()),
            })
            .collect();
    }

    let next_milestone_days = milestones
        .iter()
        .find(|m| !m.unlocked && m.milestone_days > computed_days)
        .map(|m| m.milestone_days)
        .or(couple.next_milestone_days);

    let latest_unlocked_milestone_days = milestones
        .iter()
        .filter(|m| m.unlocked)
        .map(|m| m.milestone_days)
        .max()
        .or(couple.latest_unlocked_milestone_days);

    let anniversaries: Vec<AnniversaryRecord> = anniversaries_dtos
        .into_iter()
        .map(|item| {
            let days_remaining = compute_days_remaining(item.event_date, item.is_recurring, now);
            AnniversaryRecord {
                id: item.id.to_string(),
                couple_id: item.couple_id.to_string(),
                title: item.title,
                event_date: item.event_date.format("%Y-%m-%d").to_string(),
                is_recurring: item.is_recurring,
                icon: item.icon,
                days_remaining,
            }
        })
        .collect();

    let memories: Vec<JournalMemoryRecord> = memories_dtos
        .into_iter()
        .map(|m| JournalMemoryRecord {
            id: m.id.to_string(),
            title: m.title,
            note: m.encrypted_content,
            memory_date: m.memory_date.format("%d/%m/%Y").to_string(),
            media_id: m.image_url.unwrap_or_default(),
            aspect_ratio: 1.0,
            location: String::new(),
            is_favorite: false,
        })
        .collect();

    let partner_ref = status.partner.as_ref();
    let dashboard = CoupleDashboardRecord {
        is_paired: true,
        couple_status: couple_status_str,
        love_days_count: computed_days,
        partner_id: partner_ref.map(|p| p.id.to_string()),
        partner_name: partner_ref.map(|p| p.display_name.clone()),
        partner_username: partner_ref.map(|p| p.username.clone()),
        partner_avatar_url: partner_ref.and_then(|p| p.avatar_url.clone()),
        partner_is_verified: partner_ref.map(|p| p.is_verified_real_user).unwrap_or(false),
        invite_code: Some(couple.invite_code.clone()),
        married_at: couple.married_at.map(|ts| ts.to_rfc3339()),
        frozen_days,
        marriage_confirmed_by: couple
            .marriage_confirmed_by
            .iter()
            .map(ToString::to_string)
            .collect(),
        breakup_requested_at: couple.breakup_requested_at.map(|ts| ts.to_rfc3339()),
        breakup_requested_by: couple.breakup_requested_by.map(|id| id.to_string()),
        scheduled_delete_at: couple.scheduled_delete_at.map(|ts| ts.to_rfc3339()),
        reunion_confirmed_by: couple
            .reunion_confirmed_by
            .iter()
            .map(ToString::to_string)
            .collect(),
        next_milestone_days,
        latest_unlocked_milestone_days,
        anniversary_years: couple.anniversary_years,
        milestones,
        status_message: status.status_message,
        current_mood,
        anniversaries,
        memories,
    };

    let widget_snapshot = build_widget_snapshot(
        &dashboard,
        my_display_name,
        Some(start_date.to_rfc3339()),
        now.to_rfc3339(),
    );
    let _ = db.upsert_couple_widget(&snapshot_to_cached_widget(&widget_snapshot));

    let pending_celebration = evaluate_milestone_celebration(db, &dashboard);

    CoupleDashboardState {
        dashboard,
        widget_snapshot,
        pending_celebration,
    }
}

pub fn compute_days_remaining(
    event_date: DateTime<Utc>,
    is_recurring: bool,
    now: DateTime<Utc>,
) -> i64 {
    let today = now.date_naive();
    let event_naive = event_date.date_naive();
    if !is_recurring {
        return (event_naive - today).num_days().max(0);
    }

    let mut target_year = today.year();
    let month = event_naive.month();
    let day = event_naive.day();

    let next_occurrence = loop {
        let clamped_day = if month == 2 && day == 29 && !is_leap_year(target_year) {
            28
        } else {
            day
        };
        if let Some(candidate) = NaiveDate::from_ymd_opt(target_year, month, clamped_day)
            && candidate >= today
        {
            break candidate;
        }
        target_year += 1;
    };

    (next_occurrence - today).num_days()
}

fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
}

#[cfg(test)]
mod tests {
    use super::*;
    use shared_types::{CoupleInfoDto, CoupleStatus, UserContactDto};
    use uuid::Uuid;

    #[test]
    fn extract_initials_handles_multi_and_single_words() {
        assert_eq!(extract_initials("Nguyễn Minh An"), "NA");
        assert_eq!(extract_initials("Linh"), "L");
        assert_eq!(extract_initials("   "), "SL");
    }

    #[test]
    fn computes_love_days_widget_and_celebration_when_milestone_unlocked() {
        let dir = std::env::temp_dir().join(format!("soullink_couple_test_{}", Uuid::new_v4()));
        std::fs::create_dir_all(&dir).expect("create temp dir");
        let db = LocalCacheDb::open(&dir).expect("open db");

        let start = Utc::now() - chrono::Duration::days(105);
        let u1 = Uuid::new_v4();
        let u2 = Uuid::new_v4();
        let status = CoupleStatusResponse {
            state: CoupleStateKind::Active,
            couple: Some(CoupleInfoDto {
                id: Uuid::new_v4(),
                invite_code: "SL-LOVE01".to_string(),
                user_1_id: u1,
                user_2_id: Some(u2),
                couple_title: "An & Linh".to_string(),
                anniversary_date: start,
                love_start_date: Some(start),
                status: CoupleStatus::Active,
                created_at: start,
                married_at: None,
                frozen_days: None,
                marriage_confirmed_by: Vec::new(),
                breakup_requested_at: None,
                breakup_requested_by: None,
                scheduled_delete_at: None,
                reunion_confirmed_by: Vec::new(),
                total_love_days: 105,
                next_milestone_days: None,
                milestones: Vec::new(),
                latest_unlocked_milestone_days: None,
                anniversary_years: None,
            }),
            partner: Some(UserContactDto {
                id: u2,
                username: "linh".to_string(),
                display_name: "Thảo Linh".to_string(),
                public_key_x25519: "pk".to_string(),
                avatar_url: None,
                is_online: true,
                is_verified_real_user: true,
                last_seen_at: Utc::now(),
            }),
            status_message: None,
        };

        let state = assemble_couple_dashboard_state(&db, status, None, vec![], vec![], "Minh An");
        assert!(state.dashboard.is_paired);
        assert!(state.dashboard.love_days_count >= 100);
        assert_eq!(state.dashboard.latest_unlocked_milestone_days, Some(100));
        assert_eq!(state.widget_snapshot.my_initials, "MA");
        assert_eq!(state.widget_snapshot.partner_initials, "TL");
        let celebration = state.pending_celebration.expect("100-day celebration");
        assert_eq!(celebration.milestone_days, 100);

        db.set_last_celebrated_milestone_days(100)
            .expect("mark celebrated");
        assert!(evaluate_milestone_celebration(&db, &state.dashboard).is_none());
    }
}
