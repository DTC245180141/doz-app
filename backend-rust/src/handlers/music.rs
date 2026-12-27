use std::{
    collections::{HashMap, HashSet},
    path::{Path, PathBuf},
    sync::OnceLock,
    time::{Duration, Instant},
};

use axum::{
    body::Bytes,
    extract::{Extension, Path as AxumPath, Query, State},
    http::{header, HeaderMap, StatusCode},
    response::IntoResponse,
    Json,
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use shared_types::{ApiResponse, MusicLibraryTrackDto, MusicTrackDto};
use tokio::sync::RwLock;

use crate::{
    error::{AppError, AppResult},
    handlers::media::stream_file_with_range,
    middleware::jwt_auth::AuthenticatedUser,
    state::{AppState, IndexedMusicTrack},
};

const VALID_AUDIO_EXTENSIONS: &[&str] = &["mp3", "m4a", "aac", "ogg", "opus", "wav", "flac"];
const MAX_SCAN_DEPTH: usize = 4;
const MUSIC_STREAM_CACHE_CONTROL: &str = "public, max-age=2592000, immutable";
const MUSIC_COVER_CACHE_CONTROL: &str = "public, max-age=86400";
const MUSIC_CACHE_TTL: Duration = Duration::from_secs(60);
const MUSIC_404_REFRESH_COOLDOWN: Duration = Duration::from_secs(30);
const MAX_MUSIC_COVER_UPLOAD_BYTES: usize = 2 * 1024 * 1024;

#[derive(Debug, Serialize)]
pub struct UploadMusicCoverResponse {
    pub track_id: String,
    pub artwork_url: String,
}

fn music_covers_dir(state: &AppState) -> PathBuf {
    state.config.upload_dir.join("music_covers")
}

fn validate_music_track_id(id: &str) -> AppResult<()> {
    if id.is_empty()
        || id.len() > 64
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    {
        return Err(AppError::BadRequest("ID bài nhạc không hợp lệ".to_string()));
    }
    Ok(())
}

fn detect_cover_image_ext(bytes: &[u8]) -> Option<(&'static str, &'static str)> {
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return Some(("webp", "image/webp"));
    }
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        return Some(("jpg", "image/jpeg"));
    }
    if bytes.len() >= 8 && &bytes[..8] == b"\x89PNG\r\n\x1a\n" {
        return Some(("png", "image/png"));
    }
    None
}

async fn find_cover_file_for_track(
    covers_dir: &Path,
    track_id: &str,
) -> Option<(PathBuf, &'static str, u128)> {
    for (ext, mime) in [
        ("webp", "image/webp"),
        ("jpg", "image/jpeg"),
        ("png", "image/png"),
    ] {
        let candidate = covers_dir.join(format!("{track_id}.{ext}"));
        if let Ok(meta) = tokio::fs::metadata(&candidate).await
            && meta.is_file()
            && meta.len() > 0
        {
            let version = meta
                .modified()
                .ok()
                .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                .map(|d| d.as_millis())
                .unwrap_or(0);
            return Some((candidate, mime, version));
        }
    }
    None
}

static LAST_MUSIC_SCAN: OnceLock<RwLock<Option<Instant>>> = OnceLock::new();
static LAST_MUSIC_404_REFRESH: OnceLock<RwLock<Option<Instant>>> = OnceLock::new();

fn last_music_scan_lock() -> &'static RwLock<Option<Instant>> {
    LAST_MUSIC_SCAN.get_or_init(|| RwLock::new(None))
}

fn last_music_404_refresh_lock() -> &'static RwLock<Option<Instant>> {
    LAST_MUSIC_404_REFRESH.get_or_init(|| RwLock::new(None))
}

async fn refresh_music_library_on_miss_throttled(state: &AppState) {
    {
        let mut guard = last_music_404_refresh_lock().write().await;
        if let Some(last) = *guard
            && last.elapsed() < MUSIC_404_REFRESH_COOLDOWN
        {
            return;
        }
        *guard = Some(Instant::now());
    }
    let _ = refresh_music_library(state).await;
}

#[derive(Debug, Deserialize, Default)]
pub struct MusicLibraryQuery {
    #[serde(default)]
    pub q: Option<String>,
}

/// Tạo ID ổn định (24 ký tự hex URL-safe) từ hash SHA-256 của tên file.
pub fn stable_track_id(filename: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(filename.as_bytes());
    let digest = hasher.finalize();
    hex::encode(&digest[..12])
}

/// Ánh xạ phần mở rộng âm thanh sang Content-Type chuẩn cho Media3 / OkHttp.
pub fn audio_content_type(path: &Path) -> &'static str {
    match path
        .extension()
        .and_then(|ext| ext.to_str())
        .map(|ext| ext.to_ascii_lowercase())
        .as_deref()
    {
        Some("mp3") => "audio/mpeg",
        Some("m4a") => "audio/mp4",
        Some("aac") => "audio/aac",
        Some("ogg") => "audio/ogg",
        Some("opus") => "audio/opus",
        Some("wav") => "audio/wav",
        Some("flac") => "audio/flac",
        _ => "application/octet-stream",
    }
}

fn is_valid_audio_file(path: &Path) -> bool {
    path.extension()
        .and_then(|ext| ext.to_str())
        .map(|ext| {
            let lower = ext.to_ascii_lowercase();
            VALID_AUDIO_EXTENSIONS.contains(&lower.as_str())
        })
        .unwrap_or(false)
}

fn clean_stem_segment(raw: &str) -> String {
    let mut s = raw.trim();
    if s.starts_with('.') {
        s = s.trim_start_matches('.');
    }
    for prefix in ["snaptik.vn_", "snaptik_", "snaptik.", "music_", "audio_"] {
        if let Some(rest) = s.strip_prefix(prefix) {
            s = rest;
        }
    }
    s.replace('_', " ").trim().to_string()
}

/// Làm sạch tên file bài hát thành tiêu đề hiển thị thân thiện trên UI.
pub fn format_music_title(filename: &str) -> String {
    let mut stem = Path::new(filename)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or(filename);

    if stem.starts_with('.') {
        stem = stem.trim_start_matches('.');
    }
    for ext in VALID_AUDIO_EXTENSIONS {
        if stem.eq_ignore_ascii_case(ext) {
            stem = "";
            break;
        }
    }

    let cleaned = stem
        .trim_start_matches("snaptik.vn_")
        .trim_start_matches("snaptik_")
        .trim_start_matches("snaptik.")
        .trim_start_matches("music_")
        .trim_start_matches("audio_")
        .replace(['_', '-'], " ")
        .trim()
        .to_string();

    if cleaned.is_empty() {
        "Nhạc nền".to_string()
    } else if cleaned.chars().all(|c| c.is_ascii_digit() || c.is_whitespace()) {
        format!("Nhạc xu hướng #{}", cleaned)
    } else {
        cleaned
    }
}

/// Tách `(title, artist)` từ tên file dạng `Artist - Title.mp3` nếu có, hoặc fallback về `format_music_title`.
pub fn parse_music_title_and_artist(filename: &str) -> (String, Option<String>) {
    let stem = Path::new(filename)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or(filename);

    if let Some((raw_artist, raw_title)) = stem.split_once(" - ") {
        let artist = clean_stem_segment(raw_artist);
        let title = clean_stem_segment(raw_title);
        if !artist.is_empty() && !title.is_empty() {
            return (title, Some(artist));
        }
    }

    (format_music_title(filename), None)
}

/// Ước tính thời lượng âm thanh (duration_sec) dựa trên dung lượng file (~128 kbps = 16 KB/s).
pub fn estimate_audio_duration_sec(file_size_bytes: u64) -> u32 {
    if file_size_bytes == 0 {
        return 15;
    }
    let est_sec = file_size_bytes / 16_000;
    (est_sec as u32).clamp(5, 300)
}

/// Ước tính thời lượng âm thanh (duration_ms) dựa trên dung lượng file (~128 kbps = 16 bytes/ms).
pub fn estimate_audio_duration_ms(file_size_bytes: u64) -> u64 {
    if file_size_bytes == 0 {
        return 15_000;
    }
    let est_ms = file_size_bytes / 16;
    est_ms.clamp(5_000, 600_000)
}

/// Quét toàn bộ file nhạc hợp lệ từ danh sách thư mục cấu hình (`music_import` & `media/music`).
pub async fn scan_music_directories(dirs: &[&Path]) -> HashMap<String, IndexedMusicTrack> {
    let owned_dirs: Vec<PathBuf> = dirs.iter().map(|d| d.to_path_buf()).collect();
    tokio::task::spawn_blocking(move || {
        let mut seen_dirs: HashSet<PathBuf> = HashSet::new();
        let mut stack: Vec<(PathBuf, usize)> = Vec::new();

        for dir in owned_dirs {
            if !dir.exists() {
                continue;
            }
            let canonical = std::fs::canonicalize(&dir).unwrap_or_else(|_| dir.clone());
            if seen_dirs.insert(canonical) {
                stack.push((dir, 0));
            }
        }

        let mut tracks: HashMap<String, IndexedMusicTrack> = HashMap::new();

        while let Some((current_dir, depth)) = stack.pop() {
            let Ok(entries) = std::fs::read_dir(&current_dir) else {
                continue;
            };

            for entry in entries.flatten() {
                let path = entry.path();
                let Ok(file_type) = entry.file_type() else {
                    continue;
                };

                if file_type.is_dir() {
                    if depth < MAX_SCAN_DEPTH {
                        let canonical =
                            std::fs::canonicalize(&path).unwrap_or_else(|_| path.clone());
                        if seen_dirs.insert(canonical) {
                            stack.push((path, depth + 1));
                        }
                    }
                    continue;
                }

                if !file_type.is_file() || !is_valid_audio_file(&path) {
                    continue;
                }

                let Some(filename) = path.file_name().and_then(|f| f.to_str()).map(str::to_string)
                else {
                    continue;
                };

                let id = stable_track_id(&filename);
                if tracks.contains_key(&id) {
                    continue;
                }

                let size_bytes = entry.metadata().map(|m| m.len()).unwrap_or(0);
                let duration_ms = estimate_audio_duration_ms(size_bytes);
                let (title, artist) = parse_music_title_and_artist(&filename);
                let content_type = audio_content_type(&path);

                tracks.insert(
                    id.clone(),
                    IndexedMusicTrack {
                        id,
                        title,
                        artist,
                        duration_ms,
                        size_bytes,
                        filename,
                        path,
                        content_type,
                        artwork_url: None,
                        owner_id: None,
                    },
                );
            }
        }

        tracks
    })
    .await
    .unwrap_or_default()
}

/// Quét lại kho nhạc từ `music_import_dir` và `media_music_dir`, đồng bộ vào `AppState.music_library`.
pub async fn refresh_music_library(state: &AppState) -> usize {
    let dirs = [
        state.config.music_import_dir.as_path(),
        state.config.media_music_dir.as_path(),
    ];
    let mut scanned = scan_music_directories(&dirs).await;
    let covers_dir = music_covers_dir(state);
    let base_media_url = state.config.base_media_url.trim_end_matches('/');
    for (id, track) in scanned.iter_mut() {
        if let Some((_, _, ver)) = find_cover_file_for_track(&covers_dir, id).await {
            track.artwork_url = Some(format!("{base_media_url}/api/v1/music/cover/{id}?v={ver}"));
        }
    }
    let count = scanned.len();
    {
        let mut guard = state.music_library.write().await;
        *guard = scanned;
    }
    let mut ts_guard = last_music_scan_lock().write().await;
    *ts_guard = Some(Instant::now());
    count
}

async fn ensure_music_library_fresh(state: &AppState) {
    {
        let ts_guard = last_music_scan_lock().read().await;
        if let Some(last) = *ts_guard
            && last.elapsed() < MUSIC_CACHE_TTL
        {
            return;
        }
    }
    let _ = refresh_music_library(state).await;
}

/// GET /api/v1/music & GET /api/music (Legacy endpoint giữ nguyên tương thích ngược, sử dụng cache TTL)
pub async fn list_music(
    State(state): State<AppState>,
) -> AppResult<Json<ApiResponse<Vec<MusicTrackDto>>>> {
    ensure_music_library_fresh(&state).await;

    let music_dir = &state.config.media_music_dir;
    let base_media_url = state.config.base_media_url.trim_end_matches('/');

    let guard = state.music_library.read().await;
    let mut tracks: Vec<MusicTrackDto> = guard
        .values()
        .filter(|track| track.path.starts_with(music_dir))
        .map(|track| {
            let id = track
                .path
                .file_stem()
                .and_then(|s| s.to_str())
                .unwrap_or(&track.filename)
                .to_string();
            let duration_sec = estimate_audio_duration_sec(track.size_bytes);
            let stream_url = format!("{base_media_url}/media/music/{}", track.filename);
            MusicTrackDto {
                id,
                title: track.title.clone(),
                duration_sec,
                stream_url,
            }
        })
        .collect();

    tracks.sort_by(|a, b| a.id.cmp(&b.id));

    Ok(Json(ApiResponse::ok(tracks)))
}

/// GET /api/v1/music/library?q=...
/// Lấy kho nhạc đã cache TTL từ `music_import` và `media/music`, hỗ trợ tìm kiếm theo tên/nghệ sĩ,
/// trả về `{ id, title, artist, duration_ms, size_bytes, stream_url }`.
pub async fn list_music_library(
    State(state): State<AppState>,
    Query(query): Query<MusicLibraryQuery>,
) -> AppResult<Json<ApiResponse<Vec<MusicLibraryTrackDto>>>> {
    ensure_music_library_fresh(&state).await;

    let base_media_url = state.config.base_media_url.trim_end_matches('/');
    let search_q = query
        .q
        .as_deref()
        .map(|q| q.trim().to_lowercase())
        .filter(|q| !q.is_empty());

    let guard = state.music_library.read().await;
    let mut items: Vec<MusicLibraryTrackDto> = guard
        .values()
        .filter(|track| {
            let Some(ref q) = search_q else {
                return true;
            };
            track.title.to_lowercase().contains(q)
                || track.filename.to_lowercase().contains(q)
                || track
                    .artist
                    .as_deref()
                    .map(|a| a.to_lowercase().contains(q))
                    .unwrap_or(false)
        })
        .map(|track| MusicLibraryTrackDto {
            id: track.id.clone(),
            title: track.title.clone(),
            artist: track.artist.clone(),
            duration_ms: track.duration_ms,
            size_bytes: track.size_bytes,
            stream_url: format!("{base_media_url}/api/v1/music/stream/{}", track.id),
            artwork_url: track.artwork_url.clone(),
        })
        .collect();

    items.sort_by(|a, b| {
        a.title
            .to_lowercase()
            .cmp(&b.title.to_lowercase())
            .then_with(|| a.id.cmp(&b.id))
    });

    Ok(Json(ApiResponse::ok(items)))
}

/// GET /api/v1/music/stream/{id}
/// Stream file âm thanh kèm `Cache-Control: public, max-age=2592000, immutable`
/// và hỗ trợ đầy đủ `Accept-Ranges: bytes` (`206 Partial Content` / `416`) cho Media3 / OkHttp.
pub async fn stream_music_track(
    State(state): State<AppState>,
    AxumPath(id): AxumPath<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    if id.is_empty()
        || id.len() > 64
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    {
        return Err(AppError::BadRequest("ID bài nhạc không hợp lệ".to_string()));
    }

    let mut track = {
        let guard = state.music_library.read().await;
        guard.get(&id).cloned()
    };

    if track.is_none() {
        refresh_music_library_on_miss_throttled(&state).await;
        let guard = state.music_library.read().await;
        track = guard.get(&id).cloned();
    }

    let Some(track) = track else {
        return Err(AppError::NotFound("Không tìm thấy bài nhạc".to_string()));
    };

    let range_header = headers.get(header::RANGE).and_then(|v| v.to_str().ok());

    stream_file_with_range(
        &track.path,
        track.content_type,
        range_header,
        MUSIC_STREAM_CACHE_CONTROL,
        "Không tìm thấy bài nhạc",
    )
    .await
}

/// GET /api/v1/music/cover/{id}
/// Phục vụ ảnh bìa bài nhạc công khai để Media3 / SystemUI / Dynamic Island và Coil tải trực tiếp.
pub async fn get_music_cover(
    State(state): State<AppState>,
    AxumPath(id): AxumPath<String>,
) -> AppResult<impl IntoResponse> {
    validate_music_track_id(&id)?;
    let covers_dir = music_covers_dir(&state);
    let Some((cover_path, content_type, _)) = find_cover_file_for_track(&covers_dir, &id).await
    else {
        return Err(AppError::NotFound("Bài nhạc chưa có ảnh bìa".to_string()));
    };
    let bytes = tokio::fs::read(&cover_path)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể đọc ảnh bìa nhạc: {err}")))?;
    Ok((
        StatusCode::OK,
        [
            (header::CONTENT_TYPE, content_type),
            (header::CACHE_CONTROL, MUSIC_COVER_CACHE_CONTROL),
        ],
        bytes,
    ))
}

/// POST /api/v1/music/library/{id}/cover
/// Tải lên hoặc cập nhật ảnh bìa cho một bài nhạc trong kho hệ thống (tối đa 2MB, WebP/JPEG/PNG).
pub async fn upload_music_cover(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    AxumPath(id): AxumPath<String>,
    body: Bytes,
) -> AppResult<Json<ApiResponse<UploadMusicCoverResponse>>> {
    validate_music_track_id(&id)?;
    if body.is_empty() {
        return Err(AppError::BadRequest("Ảnh bìa tải lên bị trống".to_string()));
    }
    if body.len() > MAX_MUSIC_COVER_UPLOAD_BYTES {
        return Err(AppError::BadRequest("Ảnh bìa vượt quá giới hạn 2MB".to_string()));
    }
    let Some((ext, _mime)) = detect_cover_image_ext(&body) else {
        return Err(AppError::BadRequest(
            "Định dạng ảnh không hợp lệ (hỗ trợ WebP, JPEG, PNG)".to_string(),
        ));
    };

    let track_owner = {
        let guard = state.music_library.read().await;
        guard.get(&id).map(|t| t.owner_id.clone())
    };
    let track_owner = match track_owner {
        Some(owner) => owner,
        None => {
            refresh_music_library_on_miss_throttled(&state).await;
            let guard = state.music_library.read().await;
            match guard.get(&id) {
                Some(t) => t.owner_id.clone(),
                None => return Err(AppError::NotFound("Không tìm thấy bài nhạc".to_string())),
            }
        }
    };
    let caller_id = auth.user_id.to_string();
    if track_owner.as_deref() != Some(caller_id.as_str()) {
        return Err(AppError::Forbidden(
            "Bạn không có quyền đổi ảnh bìa bài nhạc này".to_string(),
        ));
    }

    let covers_dir = music_covers_dir(&state);
    tokio::fs::create_dir_all(&covers_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể tạo thư mục ảnh bìa: {err}")))?;

    for old_ext in ["webp", "jpg", "png"] {
        if old_ext != ext {
            let old_path = covers_dir.join(format!("{id}.{old_ext}"));
            if tokio::fs::try_exists(&old_path).await.unwrap_or(false) {
                let _ = tokio::fs::remove_file(old_path).await;
            }
        }
    }

    let target_path = covers_dir.join(format!("{id}.{ext}"));
    tokio::fs::write(&target_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể lưu ảnh bìa nhạc: {err}")))?;

    let ver = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0);
    let base_media_url = state.config.base_media_url.trim_end_matches('/');
    let artwork_url = format!("{base_media_url}/api/v1/music/cover/{id}?v={ver}");

    {
        let mut guard = state.music_library.write().await;
        if let Some(track) = guard.get_mut(&id) {
            track.artwork_url = Some(artwork_url.clone());
        }
    }

    Ok(Json(ApiResponse::ok(UploadMusicCoverResponse {
        track_id: id,
        artwork_url,
    })))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_format_music_title() {
        assert_eq!(
            format_music_title("snaptik.vn_7679466735006698773.mp3"),
            "Nhạc xu hướng #7679466735006698773"
        );
        assert_eq!(
            format_music_title("lofi_relax_night.mp3"),
            "lofi relax night"
        );
        assert_eq!(format_music_title(".mp3"), "Nhạc nền");
    }

    #[test]
    fn test_parse_music_title_and_artist() {
        let (title, artist) = parse_music_title_and_artist("Son Tung MTP - Noi Nay Co Anh.mp3");
        assert_eq!(title, "Noi Nay Co Anh");
        assert_eq!(artist.as_deref(), Some("Son Tung MTP"));

        let (title2, artist2) = parse_music_title_and_artist("lofi_relax_night.mp3");
        assert_eq!(title2, "lofi relax night");
        assert_eq!(artist2, None);
    }

    #[test]
    fn test_stable_track_id_deterministic() {
        let id1 = stable_track_id("test_song.mp3");
        let id2 = stable_track_id("test_song.mp3");
        let id3 = stable_track_id("other_song.mp3");
        assert_eq!(id1, id2);
        assert_ne!(id1, id3);
        assert_eq!(id1.len(), 24);
    }

    #[test]
    fn test_estimate_audio_duration_sec_and_ms() {
        let dur = estimate_audio_duration_sec(237_445);
        assert!((10..=20).contains(&dur));
        assert_eq!(estimate_audio_duration_sec(0), 15);

        let dur_ms = estimate_audio_duration_ms(240_000);
        assert_eq!(dur_ms, 15_000);
        assert_eq!(estimate_audio_duration_ms(0), 15_000);
    }
}
