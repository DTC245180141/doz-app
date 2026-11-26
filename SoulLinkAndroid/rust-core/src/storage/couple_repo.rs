use chrono::{DateTime, Utc};
use rusqlite::{OptionalExtension, params};
use shared_types::{calculate_continuous_love_days, canonical_milestone_specs};

use crate::{CachedCoupleWidgetRecord, error::AppError, storage::LocalCacheDb};

impl LocalCacheDb {
    pub fn upsert_couple_widget(&self, record: &CachedCoupleWidgetRecord) -> Result<(), AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO cached_couple_widget (
                 id, is_paired, couple_status, love_start_date, love_days_count,
                 frozen_days, my_display_name, partner_name,
                 milestone_emoji, milestone_title, milestone_days, next_milestone_days, updated_at
             ) VALUES (1, ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
             ON CONFLICT(id) DO UPDATE SET
                 is_paired = excluded.is_paired,
                 couple_status = excluded.couple_status,
                 love_start_date = excluded.love_start_date,
                 love_days_count = excluded.love_days_count,
                 frozen_days = excluded.frozen_days,
                 my_display_name = excluded.my_display_name,
                 partner_name = excluded.partner_name,
                 milestone_emoji = excluded.milestone_emoji,
                 milestone_title = excluded.milestone_title,
                 milestone_days = excluded.milestone_days,
                 next_milestone_days = excluded.next_milestone_days,
                 updated_at = excluded.updated_at",
            params![
                i32::from(record.is_paired),
                record.couple_status,
                record.love_start_date,
                record.love_days_count,
                record.frozen_days,
                record.my_display_name,
                record.partner_name,
                record.milestone_emoji,
                record.milestone_title,
                record.milestone_days,
                record.next_milestone_days,
                record.updated_at,
            ],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to upsert cached_couple_widget: {err}"),
        })?;
        Ok(())
    }

    pub fn get_couple_widget_recomputed(
        &self,
    ) -> Result<Option<CachedCoupleWidgetRecord>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let mut stmt = conn
            .prepare(
                "SELECT is_paired, couple_status, love_start_date, love_days_count,
                        frozen_days, my_display_name, partner_name,
                        milestone_emoji, milestone_title, milestone_days, next_milestone_days, updated_at
                 FROM cached_couple_widget
                 WHERE id = 1",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare cached_couple_widget query: {err}"),
            })?;

        let row_opt = stmt
            .query_row([], |row| {
                let is_paired_int: i32 = row.get(0)?;
                Ok(CachedCoupleWidgetRecord {
                    is_paired: is_paired_int != 0,
                    couple_status: row.get(1)?,
                    love_start_date: row.get(2)?,
                    love_days_count: row.get(3)?,
                    frozen_days: row.get(4)?,
                    my_display_name: row.get(5)?,
                    partner_name: row.get(6)?,
                    milestone_emoji: row.get(7)?,
                    milestone_title: row.get(8)?,
                    milestone_days: row.get(9)?,
                    next_milestone_days: row.get(10)?,
                    updated_at: row.get(11)?,
                })
            })
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read cached_couple_widget: {err}"),
            })?;

        let Some(mut rec) = row_opt else {
            return Ok(None);
        };

        if rec.is_paired
            && rec.couple_status == "ACTIVE"
            && let Some(start_raw) = rec.love_start_date.as_deref()
            && let Ok(parsed_start) = DateTime::parse_from_rfc3339(start_raw)
        {
            let now = Utc::now();
            let days = calculate_continuous_love_days(parsed_start.with_timezone(&Utc), now);
            rec.love_days_count = days;
            let specs = canonical_milestone_specs(days);
            let mut highest: Option<(i64, String, String)> = None;
            let mut next_days: Option<i64> = None;
            for (m_days, _key, title, emoji) in specs {
                if days >= m_days {
                    highest = Some((m_days, title, emoji));
                } else if next_days.is_none() {
                    next_days = Some(m_days);
                }
            }
            if let Some((m_days, title, emoji)) = highest {
                rec.milestone_days = Some(m_days);
                rec.milestone_title = Some(title);
                rec.milestone_emoji = Some(emoji);
            }
            rec.next_milestone_days = next_days;
        }

        Ok(Some(rec))
    }

    pub fn upsert_couple_dashboard_json(&self, dashboard_json: &str) -> Result<(), AppError> {
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO cached_couple_dashboard (id, dashboard_json, last_celebrated_milestone_days, updated_at)
             VALUES (1, ?1, 0, ?2)
             ON CONFLICT(id) DO UPDATE SET
                 dashboard_json = excluded.dashboard_json,
                 updated_at = excluded.updated_at",
            params![dashboard_json, now],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to persist cached_couple_dashboard: {err}"),
        })?;
        Ok(())
    }

    pub fn get_couple_dashboard_json(&self) -> Result<Option<String>, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.query_row(
            "SELECT dashboard_json FROM cached_couple_dashboard WHERE id = 1",
            [],
            |row| row.get(0),
        )
        .optional()
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to read cached_couple_dashboard: {err}"),
        })
    }

    pub fn get_last_celebrated_milestone_days(&self) -> Result<i64, AppError> {
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        let val: Option<i64> = conn
            .query_row(
                "SELECT last_celebrated_milestone_days FROM cached_couple_dashboard WHERE id = 1",
                [],
                |row| row.get(0),
            )
            .optional()
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read last_celebrated_milestone_days: {err}"),
            })?;
        Ok(val.unwrap_or(0))
    }

    pub fn set_last_celebrated_milestone_days(&self, days: i64) -> Result<(), AppError> {
        let now = Utc::now().to_rfc3339();
        let conn = self.conn.lock().map_err(|_| AppError::Storage {
            reason: "SQLite mutex poisoned".to_string(),
        })?;
        conn.execute(
            "INSERT INTO cached_couple_dashboard (id, dashboard_json, last_celebrated_milestone_days, updated_at)
             VALUES (1, '{}', ?1, ?2)
             ON CONFLICT(id) DO UPDATE SET
                 last_celebrated_milestone_days = MAX(cached_couple_dashboard.last_celebrated_milestone_days, excluded.last_celebrated_milestone_days),
                 updated_at = excluded.updated_at",
            params![days, now],
        )
        .map_err(|err| AppError::Storage {
            reason: format!("Failed to update last_celebrated_milestone_days: {err}"),
        })?;
        Ok(())
    }
}
