use std::{
    collections::{HashMap, VecDeque},
    path::PathBuf,
    sync::{
        atomic::AtomicBool,
        Arc,
    },
};

use chrono::{DateTime, Utc};
use serde::Serialize;
use tokio::sync::RwLock;
use uuid::Uuid;

use crate::{config::AppConfig, db::DatabasePools, storage::MediaStorage};

pub const MAX_RECENT_API_ERRORS: usize = 200;

#[derive(Debug, Clone)]
pub struct IndexedMusicTrack {
    pub id: String,
    pub title: String,
    pub artist: Option<String>,
    pub duration_ms: u64,
    pub size_bytes: u64,
    pub filename: String,
    pub path: PathBuf,
    pub content_type: &'static str,
    pub artwork_url: Option<String>,
    pub owner_id: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ApiErrorLogEntry {
    pub timestamp: DateTime<Utc>,
    pub method: String,
    pub path: String,
    pub status_code: u16,
    pub ip_address: String,
    pub device_id: Option<String>,
    pub user_id: Option<Uuid>,
    pub detail: String,
}

#[derive(Clone)]
pub struct AppState {
    pub config: Arc<AppConfig>,
    pub db: DatabasePools,
    pub media_storage: Arc<dyn MediaStorage>,
    pub maintenance_mode: Arc<AtomicBool>,
    pub recent_api_errors: Arc<RwLock<VecDeque<ApiErrorLogEntry>>>,
    pub music_library: Arc<RwLock<HashMap<String, IndexedMusicTrack>>>,
}
