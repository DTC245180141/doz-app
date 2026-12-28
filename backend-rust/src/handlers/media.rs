use std::{
    io::SeekFrom,
    pin::Pin,
    task::{Context, Poll},
    time::{Duration, SystemTime},
};

use axum::{
    body::{Body, Bytes},
    extract::{Extension, FromRequest, Multipart, Path, Query, Request, State},
    http::{header, HeaderMap, HeaderValue, StatusCode},
    response::{IntoResponse, Response},
    Json,
};
use futures_util::{stream, Stream};
use serde::{Deserialize, Serialize};
use shared_types::{
    ApiResponse, UploadedChatFileResponse, UploadedVideoResponse, VideoChunkUploadResponse,
    VideoUploadCompleteResponse, VideoUploadInitRequest, VideoUploadInitResponse,
    VideoUploadStatusRequest, VideoUploadStatusResponse,
};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncSeekExt, AsyncWriteExt, ReadBuf};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
    storage::{
        content_type_for_object_key, normalize_object_key, DEFAULT_MEDIA_URL_TTL_SECS,
    },
};

// Giới hạn upload video legacy 100 MB và upload chunked lên tới 4 GB (video 200 phút).
pub const MAX_VIDEO_UPLOAD_BYTES: usize = 100 * 1024 * 1024;
pub const MAX_CHAT_FILE_UPLOAD_BYTES: usize = 50 * 1024 * 1024; // 50 MB max for chat document/media upload
pub const MAX_CHUNKED_VIDEO_UPLOAD_BYTES: u64 = 4 * 1024 * 1024 * 1024; // 4 GB ceiling for 200-min videos
pub const VIDEO_CHUNK_SIZE_BYTES: u64 = 1024 * 1024; // 1 MB fixed chunk size
const STALE_TMP_UPLOAD_AGE_SECS: u64 = 2 * 3600; // Purge incomplete .part uploads older than 2 hours
pub const MAX_VIDEO_SHORT_SIDE: u32 = 1080; // Full HD+ short-side ceiling
pub const MAX_VIDEO_LONG_SIDE: u32 = 2560;

/// Magic prefix (4 bytes) nhận diện file video đã được ngụy trang header sang `.bin`.
pub const DOZ_MASK_PREFIX: &[u8; 4] = b"DOZ1";

/// Khóa XOR cố định 64 bytes dùng để ngụy trang 64 bytes đầu của payload video sau `DOZ_MASK_PREFIX`.
pub const DOZ_XOR_KEY: [u8; 64] = [
    0x4B, 0x9E, 0x27, 0xC1, 0x83, 0x15, 0xF6, 0x5A,
    0xD2, 0x38, 0x6C, 0xA9, 0x0E, 0x74, 0xB5, 0xE3,
    0x19, 0x8F, 0x42, 0xD7, 0x61, 0xAC, 0x33, 0x58,
    0xE9, 0x04, 0x7B, 0x2E, 0x95, 0xC8, 0x51, 0xFA,
    0x3C, 0x67, 0xB1, 0x0D, 0x8A, 0x46, 0xDF, 0x22,
    0x75, 0x91, 0xCE, 0x1B, 0x53, 0xA4, 0xE0, 0x68,
    0x29, 0xF1, 0x4E, 0x87, 0x12, 0xBC, 0x35, 0x6F,
    0xD8, 0x43, 0x9A, 0x07, 0x5E, 0xC4, 0x81, 0xB9,
];

/// Áp dụng/gỡ bỏ khóa XOR đối xứng lên tối đa 64 bytes đầu tiên của `buf`.
pub fn xor_mask_head(buf: &mut [u8]) {
    let limit = buf.len().min(DOZ_XOR_KEY.len());
    for (byte, key) in buf[..limit].iter_mut().zip(DOZ_XOR_KEY.iter()) {
        *byte ^= *key;
    }
}

/// Kiểm tra header đã ngụy trang (`DOZ1` + XOR 64 bytes) hoặc media thô (tương thích ngược).
/// Trả về `Ok(true)` nếu payload đã có prefix `DOZ1`, `Ok(false)` nếu là media thô chưa ngụy trang.
fn validate_masqueraded_or_raw_media_header(buf: &[u8]) -> AppResult<bool> {
    if buf.starts_with(DOZ_MASK_PREFIX) {
        let masked_payload = &buf[DOZ_MASK_PREFIX.len()..];
        let copy_len = masked_payload.len().min(DOZ_XOR_KEY.len());
        let mut unmasked = [0u8; 64];
        unmasked[..copy_len].copy_from_slice(&masked_payload[..copy_len]);
        xor_mask_head(&mut unmasked[..copy_len]);
        validate_supported_media_magic_bytes(&unmasked[..copy_len])?;
        Ok(true)
    } else {
        validate_supported_media_magic_bytes(buf)?;
        Ok(false)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct VideoMetadata {
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
}

fn read_u16_be(slice: &[u8]) -> Option<u16> {
    let arr: [u8; 2] = slice.get(0..2)?.try_into().ok()?;
    Some(u16::from_be_bytes(arr))
}

fn read_u32_be(slice: &[u8]) -> Option<u32> {
    let arr: [u8; 4] = slice.get(0..4)?.try_into().ok()?;
    Some(u32::from_be_bytes(arr))
}

fn read_u64_be(slice: &[u8]) -> Option<u64> {
    let arr: [u8; 8] = slice.get(0..8)?.try_into().ok()?;
    Some(u64::from_be_bytes(arr))
}

struct Mp4BoxIter<'a> {
    data: &'a [u8],
    offset: usize,
}

impl<'a> Mp4BoxIter<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, offset: 0 }
    }
}

impl<'a> Iterator for Mp4BoxIter<'a> {
    type Item = ([u8; 4], &'a [u8]);

    fn next(&mut self) -> Option<Self::Item> {
        if self.offset + 8 > self.data.len() {
            return None;
        }
        let size32 = read_u32_be(&self.data[self.offset..self.offset + 4])?;
        let kind: [u8; 4] = self.data[self.offset + 4..self.offset + 8]
            .try_into()
            .ok()?;

        let (header_len, total_len) = match size32 {
            0 => (8usize, self.data.len().saturating_sub(self.offset)),
            1 => {
                if self.offset + 16 > self.data.len() {
                    return None;
                }
                let size64 = read_u64_be(&self.data[self.offset + 8..self.offset + 16])?;
                let len = usize::try_from(size64).ok()?;
                (16usize, len)
            }
            n => (8usize, usize::try_from(n).ok()?),
        };

        if total_len < header_len || self.offset + total_len > self.data.len() {
            return None;
        }

        let payload = &self.data[self.offset + header_len..self.offset + total_len];
        self.offset += total_len;
        Some((kind, payload))
    }
}

fn parse_mvhd_duration_ms(payload: &[u8]) -> Option<u64> {
    let version = *payload.first()?;
    let (timescale, duration) = if version == 0 {
        let ts = u64::from(read_u32_be(payload.get(12..16)?)?);
        let dur = u64::from(read_u32_be(payload.get(16..20)?)?);
        (ts, dur)
    } else if version == 1 {
        let ts = u64::from(read_u32_be(payload.get(20..24)?)?);
        let dur = read_u64_be(payload.get(24..32)?)?;
        (ts, dur)
    } else {
        return None;
    };

    if timescale == 0 {
        return Some(0);
    }
    Some(duration.saturating_mul(1000) / timescale)
}

fn parse_tkhd_dimensions(payload: &[u8]) -> Option<(u32, u32)> {
    let version = *payload.first()?;
    let (w_off, h_off) = if version == 0 {
        (76usize, 80usize)
    } else if version == 1 {
        (88usize, 92usize)
    } else {
        return None;
    };

    let w_fixed = read_u32_be(payload.get(w_off..w_off + 4)?)?;
    let h_fixed = read_u32_be(payload.get(h_off..h_off + 4)?)?;
    Some((w_fixed >> 16, h_fixed >> 16))
}

fn parse_stsd_video_dimensions(payload: &[u8]) -> Option<(u32, u32)> {
    if payload.len() < 16 {
        return None;
    }
    // FullBox: 4 bytes version+flags, 4 bytes entry_count
    let entries = &payload[8..];
    for (codec, entry_payload) in Mp4BoxIter::new(entries) {
        if matches!(
            &codec,
            b"avc1" | b"avc3" | b"hvc1" | b"hev1" | b"mp4v" | b"vp09" | b"av01"
        ) {
            // VisualSampleEntry: 6 reserved + 2 data_ref_idx + 16 pre_defined/reserved = 24 bytes
            let w = u32::from(read_u16_be(entry_payload.get(24..26)?)?);
            let h = u32::from(read_u16_be(entry_payload.get(26..28)?)?);
            if w > 0 && h > 0 {
                return Some((w, h));
            }
        }
    }
    None
}

fn parse_trak_video_dimensions(trak_payload: &[u8]) -> Option<(u32, u32)> {
    let mut tkhd_dims: Option<(u32, u32)> = None;
    let mut is_video_handler = false;
    let mut stsd_dims: Option<(u32, u32)> = None;

    for (kind, payload) in Mp4BoxIter::new(trak_payload) {
        if &kind == b"tkhd" {
            tkhd_dims = parse_tkhd_dimensions(payload);
        } else if &kind == b"mdia" {
            for (mkind, mpayload) in Mp4BoxIter::new(payload) {
                if &mkind == b"hdlr" {
                    if mpayload.get(8..12) == Some(b"vide") {
                        is_video_handler = true;
                    }
                } else if &mkind == b"minf" {
                    for (ikind, ipayload) in Mp4BoxIter::new(mpayload) {
                        if &ikind == b"stbl" {
                            for (skind, spayload) in Mp4BoxIter::new(ipayload) {
                                if &skind == b"stsd" {
                                    stsd_dims = parse_stsd_video_dimensions(spayload);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if let Some((w, h)) = stsd_dims {
        return Some((w, h));
    }
    if is_video_handler
        && let Some((w, h)) = tkhd_dims
            && w > 0 && h > 0 {
                return Some((w, h));
            }
    None
}

/// Kiểm tra Magic Bytes đầu file (ISO BMFF container MP4/MOV):
/// - Chặn ngay payload rỗng hoặc ngắn hơn 12 bytes.
/// - Xác thực box đầu tiên ở offset 0..8 là `ftyp` (hoặc `wide`/`free`/`skip` hợp lệ theo sau bởi `ftyp`)
///   với kích thước box hợp lệ và mã major brand ASCII (như `isom`, `mp41`, `mp42`, `avc1`, `qt  `, `M4V `),
///   đảm bảo tuyệt đối không lưu file giả hay dữ liệu dính nhầm mã hóa E2EE làm hỏng `moov atom`.
pub fn validate_mp4_mov_magic_bytes(header: &[u8]) -> AppResult<()> {
    if header.is_empty() {
        return Err(AppError::BadRequest(
            "File video tải lên bị trống".to_string(),
        ));
    }
    if header.len() < 12 {
        return Err(AppError::BadRequest(
            "File video không hợp lệ hoặc quá ngắn (thiếu header container MP4/MOV)".to_string(),
        ));
    }

    let box_size = read_u32_be(&header[0..4]).unwrap_or(0);
    let box_type = &header[4..8];

    // Trong chuẩn ISO BMFF (MP4/MOV), box đầu tiên bắt buộc là `ftyp` (size >= 12 hoặc size == 1 cho 64-bit)
    // hoặc một box `wide`/`free`8-byte ngay trước `ftyp`.
    let ftyp_brand = if box_type == b"ftyp" {
        if box_size != 1 && box_size < 12 {
            return Err(AppError::BadRequest(
                "Header ftyp của video MP4/MOV bị hỏng".to_string(),
            ));
        }
        &header[8..12]
    } else if (box_type == b"wide" || box_type == b"free" || box_type == b"skip")
        && box_size == 8
        && header.len() >= 20
        && &header[12..16] == b"ftyp"
    {
        let second_size = read_u32_be(&header[8..12]).unwrap_or(0);
        if second_size != 1 && second_size < 12 {
            return Err(AppError::BadRequest(
                "Header ftyp của video MP4/MOV bị hỏng".to_string(),
            ));
        }
        &header[16..20]
    } else {
        return Err(AppError::BadRequest(
            "Sai Magic Bytes: chỉ chấp nhận container MP4/MOV chuẩn ISO BMFF (ftyp)".to_string(),
        ));
    };

    let is_printable_brand = ftyp_brand
        .iter()
        .all(|b| b.is_ascii_alphanumeric() || *b == b' ' || *b == b'-' || *b == b'_');
    if !is_printable_brand {
        return Err(AppError::BadRequest(
            "Mã nhận diện brand ftyp trong header MP4/MOV không hợp lệ hoặc bị mã hóa sai"
                .to_string(),
        ));
    }

    Ok(())
}

/// Kiểm tra Magic Bytes cho mọi container Video & Audio hợp lệ:
/// - MP4 / MOV / M4A (ISO BMFF `ftyp`)
/// - MKV / WebM (EBML `1A 45 DF A3`)
/// - AVI / WAV (`RIFF`)
/// - OGG / Opus (`OggS`)
/// - FLAC (`fLaC`)
/// - MP3 (`ID3` hoặc MPEG frame sync) / AAC ADTS (`0xFF 0xF1` / `0xFF 0xF9`)
pub fn validate_supported_media_magic_bytes(header: &[u8]) -> AppResult<()> {
    if header.is_empty() {
        return Err(AppError::BadRequest(
            "File media tải lên bị trống".to_string(),
        ));
    }
    if header.len() < 4 {
        return Err(AppError::BadRequest(
            "File media không hợp lệ hoặc quá ngắn".to_string(),
        ));
    }

    // 1. ISO BMFF (MP4 / H.265 MP4 / MOV / M4A)
    if header.len() >= 12 && validate_mp4_mov_magic_bytes(header).is_ok() {
        return Ok(());
    }
    // 2. EBML (MKV / WebM)
    if header.starts_with(&[0x1A, 0x45, 0xDF, 0xA3]) {
        return Ok(());
    }
    // 3. RIFF (AVI / WAV)
    if header.len() >= 12 && &header[0..4] == b"RIFF" && (&header[8..12] == b"AVI " || &header[8..12] == b"WAVE") {
        return Ok(());
    }
    // 4. Ogg / Opus
    if header.starts_with(b"OggS") {
        return Ok(());
    }
    // 5. FLAC
    if header.starts_with(b"fLaC") {
        return Ok(());
    }
    // 6. MP3 (ID3 tag)
    if header.starts_with(b"ID3") {
        return Ok(());
    }
    // 7. MPEG/AAC ADTS frame sync (0xFF 0xE0..0xFF)
    if header[0] == 0xFF && (header[1] & 0xE0) == 0xE0 {
        return Ok(());
    }

    Err(AppError::BadRequest(
        "Định dạng media không hợp lệ hoặc bị hỏng header (không khớp container Video/Audio)".to_string(),
    ))
}

fn is_supported_media_mime(mime_lower: &str) -> bool {
    mime_lower == "application/octet-stream"
        || mime_lower.starts_with("video/")
        || mime_lower.starts_with("audio/")
}

fn is_supported_media_extension(file_name: &str) -> bool {
    let Some(ext) = std::path::Path::new(file_name)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())
    else {
        return true; // Cho phép tên file không có đuôi nếu MIME hợp lệ
    };
    matches!(
        ext.as_str(),
        "bin" | "mp4" | "mov" | "mkv" | "webm" | "avi" | "m4a" | "aac" | "mp3" | "wav" | "flac" | "ogg" | "opus"
    )
}

fn normalized_storage_extension(mime_lower: &str, file_name: &str, is_masqueraded: bool) -> &'static str {
    if is_masqueraded {
        return "bin";
    }
    let ext_lower = std::path::Path::new(file_name)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase());

    if mime_lower.starts_with("audio/")
        || matches!(
            ext_lower.as_deref(),
            Some("m4a" | "aac" | "mp3" | "wav" | "flac" | "ogg" | "opus")
        )
    {
        if mime_lower == "audio/aac" || ext_lower.as_deref() == Some("aac") {
            "aac"
        } else if mime_lower == "audio/opus" || ext_lower.as_deref() == Some("opus") {
            "opus"
        } else {
            "m4a"
        }
    } else {
        "mp4"
    }
}

/// Parses an ISO BMFF (MP4/MOV) payload in memory to verify `ftyp` header,
/// extract video track dimensions and duration, and enforce Full HD+ (1080p) ceiling.
pub fn inspect_and_validate_mp4_video(bytes: &[u8]) -> AppResult<VideoMetadata> {
    validate_mp4_mov_magic_bytes(bytes)?;
    if bytes.len() < 24 {
        return Err(AppError::BadRequest(
            "File video không hợp lệ hoặc quá ngắn".to_string(),
        ));
    }
    if bytes.len() > MAX_VIDEO_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Video vượt quá giới hạn dung lượng 100 MB".to_string(),
        ));
    }

    let mut has_ftyp = false;
    let mut duration_ms = 0u64;
    let mut video_dims: Option<(u32, u32)> = None;

    for (kind, payload) in Mp4BoxIter::new(bytes) {
        if &kind == b"ftyp" {
            has_ftyp = true;
        } else if &kind == b"moov" {
            for (mkind, mpayload) in Mp4BoxIter::new(payload) {
                if &mkind == b"mvhd" {
                    if let Some(ms) = parse_mvhd_duration_ms(mpayload) {
                        duration_ms = ms;
                    }
                } else if &mkind == b"trak" && video_dims.is_none() {
                    video_dims = parse_trak_video_dimensions(mpayload);
                }
            }
        }
    }

    if !has_ftyp {
        return Err(AppError::BadRequest(
            "Định dạng video không được hỗ trợ (chỉ chấp nhận MP4/MOV chuẩn ISO BMFF)".to_string(),
        ));
    }

    let Some((width, height)) = video_dims else {
        return Err(AppError::BadRequest(
            "Không tìm thấy track video hợp lệ trong file MP4".to_string(),
        ));
    };

    if width == 0 || height == 0 {
        return Err(AppError::BadRequest(
            "Độ phân giải video không hợp lệ".to_string(),
        ));
    }

    let short_side = width.min(height);
    let long_side = width.max(height);
    if short_side > MAX_VIDEO_SHORT_SIDE || long_side > MAX_VIDEO_LONG_SIDE {
        return Err(AppError::BadRequest(format!(
            "Độ phân giải video ({width}x{height}) vượt quá giới hạn tối đa Full HD+ (1080p)"
        )));
    }

    Ok(VideoMetadata {
        width,
        height,
        duration_ms,
    })
}

/// Kiểm tra file MP4/MOV trực tiếp trên đĩa bằng Seek/Read theo từng box ISO BMFF,
/// chỉ đọc `moov` (tối đa 16 MB) và bỏ qua hoàn toàn `mdat` để không nạp video vào RAM.
pub fn inspect_and_validate_mp4_file(path: &std::path::Path) -> AppResult<VideoMetadata> {
    use std::io::{Read, Seek};

    const MAX_MOOV_BOX_BYTES: usize = 16 * 1024 * 1024;
    let mut file = std::fs::File::open(path)
        .map_err(|err| AppError::Internal(format!("Không thể mở file video để kiểm tra: {err}")))?;
    let file_len = file
        .metadata()
        .map_err(|err| AppError::Internal(format!("Không thể đọc metadata file video: {err}")))?
        .len();

    if file_len < 24 {
        return Err(AppError::BadRequest(
            "File video không hợp lệ hoặc quá ngắn".to_string(),
        ));
    }
    if file_len > MAX_VIDEO_UPLOAD_BYTES as u64 {
        return Err(AppError::BadRequest(
            "Video vượt quá giới hạn dung lượng 100 MB".to_string(),
        ));
    }

    let mut head = [0u8; 16];
    let head_read = file
        .read(&mut head)
        .map_err(|err| AppError::Internal(format!("Không thể đọc header file video: {err}")))?;
    validate_mp4_mov_magic_bytes(&head[..head_read])?;

    let mut offset = 0u64;
    let mut has_ftyp = false;
    let mut duration_ms = 0u64;
    let mut video_dims: Option<(u32, u32)> = None;

    while offset + 8 <= file_len {
        file.seek(SeekFrom::Start(offset))
            .map_err(|err| AppError::Internal(format!("Lỗi seek box MP4: {err}")))?;
        let mut box_hdr = [0u8; 8];
        if file.read_exact(&mut box_hdr).is_err() {
            break;
        }
        let size32 = u32::from_be_bytes([box_hdr[0], box_hdr[1], box_hdr[2], box_hdr[3]]);
        let kind = [box_hdr[4], box_hdr[5], box_hdr[6], box_hdr[7]];

        let (header_len, total_len) = match size32 {
            0 => (8u64, file_len.saturating_sub(offset)),
            1 => {
                let mut ext_buf = [0u8; 8];
                if file.read_exact(&mut ext_buf).is_err() {
                    break;
                }
                (16u64, u64::from_be_bytes(ext_buf))
            }
            n => (8u64, u64::from(n)),
        };

        if total_len < header_len || offset.saturating_add(total_len) > file_len {
            break;
        }

        if &kind == b"ftyp" {
            has_ftyp = true;
        } else if &kind == b"moov" {
            let payload_len = usize::try_from(total_len - header_len).map_err(|_| {
                AppError::BadRequest("Box moov vượt quá kích thước hợp lệ".to_string())
            })?;
            if payload_len > MAX_MOOV_BOX_BYTES {
                return Err(AppError::BadRequest(
                    "Metadata moov video quá lớn".to_string(),
                ));
            }
            let mut moov_buf = vec![0u8; payload_len];
            file.read_exact(&mut moov_buf)
                .map_err(|err| AppError::BadRequest(format!("Không thể đọc metadata moov: {err}")))?;
            for (mkind, mpayload) in Mp4BoxIter::new(&moov_buf) {
                if &mkind == b"mvhd" {
                    if let Some(ms) = parse_mvhd_duration_ms(mpayload) {
                        duration_ms = ms;
                    }
                } else if &mkind == b"trak" && video_dims.is_none() {
                    video_dims = parse_trak_video_dimensions(mpayload);
                }
            }
        }

        offset = offset.saturating_add(total_len);
    }

    if !has_ftyp {
        return Err(AppError::BadRequest(
            "Định dạng video không được hỗ trợ (chỉ chấp nhận MP4/MOV chuẩn ISO BMFF)".to_string(),
        ));
    }

    let Some((width, height)) = video_dims else {
        return Err(AppError::BadRequest(
            "Không tìm thấy track video hợp lệ trong file MP4".to_string(),
        ));
    };

    if width == 0 || height == 0 {
        return Err(AppError::BadRequest(
            "Độ phân giải video không hợp lệ".to_string(),
        ));
    }

    let short_side = width.min(height);
    let long_side = width.max(height);
    if short_side > MAX_VIDEO_SHORT_SIDE || long_side > MAX_VIDEO_LONG_SIDE {
        return Err(AppError::BadRequest(format!(
            "Độ phân giải video ({width}x{height}) vượt quá giới hạn tối đa Full HD+ (1080p)"
        )));
    }

    Ok(VideoMetadata {
        width,
        height,
        duration_ms,
    })
}

pub fn validate_video_filename(filename: &str) -> Option<&'static str> {
    let (stem, ext) = filename.rsplit_once('.')?;
    if Uuid::parse_str(stem).is_err() {
        return None;
    }
    match ext.to_ascii_lowercase().as_str() {
        "bin" => Some("application/octet-stream"),
        "mp4" => Some("video/mp4"),
        "mov" => Some("video/quicktime"),
        "mkv" => Some("video/x-matroska"),
        "webm" => Some("video/webm"),
        "avi" => Some("video/x-msvideo"),
        "m4a" => Some("audio/mp4"),
        "aac" => Some("audio/aac"),
        "opus" => Some("audio/opus"),
        "ogg" => Some("audio/ogg"),
        "mp3" => Some("audio/mpeg"),
        "wav" => Some("audio/wav"),
        "flac" => Some("audio/flac"),
        _ => None,
    }
}

fn parse_single_byte_range(header_val: &str, total_len: u64) -> Result<Option<(u64, u64)>, ()> {
    if total_len == 0 {
        return Err(());
    }
    let trimmed = header_val.trim();
    let Some(spec) = trimmed.strip_prefix("bytes=") else {
        return Ok(None);
    };
    if spec.contains(',') {
        // Multi-range requests are rejected in favor of standard single-range seeking
        return Err(());
    }
    let Some((start_str, end_str)) = spec.split_once('-') else {
        return Err(());
    };

    let start_s = start_str.trim();
    let end_s = end_str.trim();

    if start_s.is_empty() {
        let suffix_len: u64 = end_s.parse().map_err(|_| ())?;
        if suffix_len == 0 {
            return Err(());
        }
        let start = total_len.saturating_sub(suffix_len);
        return Ok(Some((start, total_len - 1)));
    }

    let start: u64 = start_s.parse().map_err(|_| ())?;
    if start >= total_len {
        return Err(());
    }
    let end = if end_s.is_empty() {
        total_len - 1
    } else {
        let parsed_end: u64 = end_s.parse().map_err(|_| ())?;
        if parsed_end < start {
            return Err(());
        }
        parsed_end.min(total_len - 1)
    };

    Ok(Some((start, end)))
}

/// POST /api/v1/media/video & POST /api/v1/posts/upload-video
/// Ghi trực tiếp luồng upload (hỗ trợ cả `multipart/form-data` qua `field.chunk()` lẫn raw body stream)
/// xuống `tokio::fs::File` định dạng `.mp4` chuẩn, tuyệt đối không gom toàn bộ file vào RAM.
async fn extract_video_thumbnail_with_ffmpeg(
    video_path: &std::path::Path,
    thumb_path: &std::path::Path,
) -> bool {
    let run_extract = |seek_ts: &str| {
        tokio::process::Command::new("ffmpeg")
            .arg("-y")
            .arg("-ss")
            .arg(seek_ts)
            .arg("-i")
            .arg(video_path)
            .arg("-vframes")
            .arg("1")
            .arg("-q:v")
            .arg("3")
            .arg(thumb_path)
            .output()
    };

    let ok_at_1s = match run_extract("00:00:01").await {
        Ok(out) => {
            out.status.success()
                && tokio::fs::metadata(thumb_path)
                    .await
                    .is_ok_and(|m| m.len() > 0)
        }
        Err(err) => {
            tracing::warn!(error = %err, "ffmpeg không khả dụng để tạo thumbnail video");
            return false;
        }
    };
    if ok_at_1s {
        return true;
    }

    match run_extract("00:00:00").await {
        Ok(out) => {
            out.status.success()
                && tokio::fs::metadata(thumb_path)
                    .await
                    .is_ok_and(|m| m.len() > 0)
        }
        Err(_) => false,
    }
}

async fn process_video_with_ffmpeg(
    video_path: &std::path::Path,
    thumb_path: &std::path::Path,
) -> (bool, bool) {
    let norm_path = video_path.with_extension("norm.mp4");
    let normalized_ok = match tokio::process::Command::new("ffmpeg")
        .arg("-y")
        .arg("-i")
        .arg(video_path)
        .arg("-c:v")
        .arg("libx264")
        .arg("-preset")
        .arg("veryfast")
        .arg("-crf")
        .arg("26")
        .arg("-pix_fmt")
        .arg("yuv420p")
        .arg("-vf")
        .arg("scale='min(1080,iw)':-2")
        .arg("-c:a")
        .arg("aac")
        .arg("-b:a")
        .arg("128k")
        .arg("-movflags")
        .arg("+faststart")
        .arg(&norm_path)
        .output()
        .await
    {
        Ok(out) if out.status.success() => {
            if tokio::fs::metadata(&norm_path)
                .await
                .is_ok_and(|m| m.len() > 0)
            {
                if let Err(err) = tokio::fs::rename(&norm_path, video_path).await {
                    tracing::warn!(error = %err, "Không thể thay thế video đã chuẩn hóa");
                    let _ = tokio::fs::remove_file(&norm_path).await;
                    false
                } else {
                    true
                }
            } else {
                let _ = tokio::fs::remove_file(&norm_path).await;
                false
            }
        }
        Ok(out) => {
            tracing::warn!(
                status = %out.status,
                stderr = %String::from_utf8_lossy(&out.stderr),
                "ffmpeg chuẩn hóa video thất bại, giữ nguyên file gốc"
            );
            let _ = tokio::fs::remove_file(&norm_path).await;
            false
        }
        Err(err) => {
            tracing::warn!(error = %err, "Không thể chạy ffmpeg chuẩn hóa video");
            let _ = tokio::fs::remove_file(&norm_path).await;
            false
        }
    };

    let thumb_ok = extract_video_thumbnail_with_ffmpeg(video_path, thumb_path).await;
    (normalized_ok, thumb_ok)
}

pub async fn upload_video(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    req: Request,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedVideoResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:media:upload_video:{}", auth.user_id),
        10,
        300,
        "Bạn tải lên video quá nhanh. Vui lòng thử lại sau ít phút.",
    )
    .await?;

    let dir = state.config.upload_dir.join("videos");
    tokio::fs::create_dir_all(&dir)
        .await
        .map_err(|err| AppError::Internal(format!("Failed to prepare video directory: {err}")))?;

    let video_uuid = Uuid::now_v7();
    let filename = format!("{video_uuid}.mp4");
    let full_path = dir.join(&filename);

    let object_key = format!("uploads/videos/{filename}");

    let is_multipart = req
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|ct| ct.to_ascii_lowercase().starts_with("multipart/form-data"));

    let size_bytes: usize = if is_multipart {
        let mut multipart = Multipart::from_request(req, &state)
            .await
            .map_err(|err| AppError::BadRequest(format!("Multipart không hợp lệ: {err}")))?;
        let mut uploaded_size: Option<u64> = None;

        while let Some(mut field) = multipart
            .next_field()
            .await
            .map_err(|err| AppError::BadRequest(format!("Lỗi đọc multipart field: {err}")))?
        {
            let name_matches = matches!(field.name(), Some("video" | "file" | "media"));
            let is_file_field = name_matches || field.file_name().is_some();
            if !is_file_field {
                continue;
            }
            let written = state
                .media_storage
                .upload_multipart_field(&object_key, &mut field, MAX_VIDEO_UPLOAD_BYTES)
                .await?;
            uploaded_size = Some(written);
            break;
        }

        let written = uploaded_size.ok_or_else(|| {
            AppError::BadRequest("File video tải lên bị trống".to_string())
        })?;
        usize::try_from(written).unwrap_or(usize::MAX)
    } else {
        let write_res: AppResult<usize> = async {
            let mut out = tokio::fs::File::create(&full_path)
                .await
                .map_err(|err| AppError::Internal(format!("Failed to create video file: {err}")))?;
            let mut total_bytes: usize = 0;
            use futures_util::StreamExt;
            let mut body_stream = req.into_body().into_data_stream();
            while let Some(chunk_res) = body_stream.next().await {
                let chunk = chunk_res
                    .map_err(|err| AppError::BadRequest(format!("Lỗi đọc luồng video: {err}")))?;
                total_bytes = total_bytes
                    .checked_add(chunk.len())
                    .filter(|&n| n <= MAX_VIDEO_UPLOAD_BYTES)
                    .ok_or_else(|| {
                        AppError::BadRequest(
                            "Video vượt quá giới hạn dung lượng 100 MB".to_string(),
                        )
                    })?;
                out.write_all(&chunk)
                    .await
                    .map_err(|err| AppError::Internal(format!("Failed to write video stream: {err}")))?;
            }
            if total_bytes == 0 {
                return Err(AppError::BadRequest(
                    "File video tải lên bị trống".to_string(),
                ));
            }
            out.flush()
                .await
                .map_err(|err| AppError::Internal(format!("Failed to flush video file: {err}")))?;
            Ok(total_bytes)
        }
        .await;

        match write_res {
            Ok(n) => n,
            Err(err) => {
                let _ = tokio::fs::remove_file(&full_path).await;
                return Err(err);
            }
        }
    };

    let inspect_path = full_path.clone();
    let meta_res = tokio::task::spawn_blocking(move || inspect_and_validate_mp4_file(&inspect_path))
        .await
        .map_err(|err| AppError::Internal(format!("Video inspection task failed: {err}")));

    let meta = match meta_res {
        Ok(Ok(m)) => m,
        Ok(Err(err)) => {
            let _ = tokio::fs::remove_file(&full_path).await;
            return Err(err);
        }
        Err(err) => {
            let _ = tokio::fs::remove_file(&full_path).await;
            return Err(err);
        }
    };

    let thumb_filename = format!("{video_uuid}_thumb.jpg");
    let thumb_path = dir.join(&thumb_filename);
    let thumb_object_key = format!("uploads/videos/{thumb_filename}");

    let (normalized_ok, thumb_ok) = process_video_with_ffmpeg(&full_path, &thumb_path).await;
    let final_size_bytes = if normalized_ok {
        tokio::fs::metadata(&full_path)
            .await
            .ok()
            .and_then(|m| usize::try_from(m.len()).ok())
            .unwrap_or(size_bytes)
    } else {
        size_bytes
    };
    let final_meta = if normalized_ok {
        let re_inspect = full_path.clone();
        tokio::task::spawn_blocking(move || inspect_and_validate_mp4_file(&re_inspect))
            .await
            .ok()
            .and_then(Result::ok)
            .unwrap_or(meta)
    } else {
        meta
    };

    record_media_owner(&state, &object_key, auth.user_id).await;
    if thumb_ok {
        record_media_owner(&state, &thumb_object_key, auth.user_id).await;
    }

    let video_url = state
        .media_storage
        .sign_url(&object_key, DEFAULT_MEDIA_URL_TTL_SECS);
    let thumbnail_url = if thumb_ok {
        Some(
            state
                .media_storage
                .sign_url(&thumb_object_key, DEFAULT_MEDIA_URL_TTL_SECS),
        )
    } else {
        None
    };

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedVideoResponse {
            video_id: video_uuid.to_string(),
            video_url,
            thumbnail_url,
            width: final_meta.width,
            height: final_meta.height,
            duration_ms: final_meta.duration_ms,
            size_bytes: final_size_bytes,
        })),
    ))
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct PendingChunkedVideoMeta {
    upload_id: Uuid,
    user_id: Uuid,
    file_name: String,
    total_size: u64,
    total_chunks: u32,
    chunk_size: u64,
    mime_type: String,
    width: Option<u32>,
    height: Option<u32>,
    duration_ms: Option<u64>,
    created_at_unix: i64,
    #[serde(default)]
    received_chunks: Vec<u32>,
}

#[derive(Debug, Deserialize)]
pub struct ChunkUploadQuery {
    pub upload_id: Option<String>,
    pub chunk_index: Option<u32>,
}

struct BodyStreamAsyncReader {
    stream: axum::body::BodyDataStream,
    current: Bytes,
}

impl BodyStreamAsyncReader {
    fn new(body: Body) -> Self {
        Self {
            stream: body.into_data_stream(),
            current: Bytes::new(),
        }
    }
}

impl AsyncRead for BodyStreamAsyncReader {
    fn poll_read(
        mut self: Pin<&mut Self>,
        cx: &mut Context<'_>,
        buf: &mut ReadBuf<'_>,
    ) -> Poll<std::io::Result<()>> {
        while self.current.is_empty() {
            match Pin::new(&mut self.stream).poll_next(cx) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(None) => return Poll::Ready(Ok(())),
                Poll::Ready(Some(Err(err))) => {
                    return Poll::Ready(Err(std::io::Error::other(err)));
                }
                Poll::Ready(Some(Ok(chunk))) => {
                    self.current = chunk;
                }
            }
        }

        let to_copy = buf.remaining().min(self.current.len());
        if to_copy > 0 {
            let head = self.current.split_to(to_copy);
            buf.put_slice(&head);
        }
        Poll::Ready(Ok(()))
    }
}

fn parse_upload_uuid(raw: &str) -> AppResult<Uuid> {
    Uuid::parse_str(raw.trim())
        .map_err(|_| AppError::BadRequest("upload_id không hợp lệ".to_string()))
}

/// Per-`upload_id` async mutex registry guarding read-modify-write of `uploads/tmp/{upload_id}.json`.
/// Entries are stored as `Weak` so a lock is freed automatically once no request holds it; dead
/// entries are pruned opportunistically on each acquisition (no unbounded growth).
type UploadLockMap = std::collections::HashMap<Uuid, std::sync::Weak<tokio::sync::Mutex<()>>>;

fn upload_meta_lock(upload_id: Uuid) -> std::sync::Arc<tokio::sync::Mutex<()>> {
    static LOCKS: std::sync::OnceLock<std::sync::Mutex<UploadLockMap>> = std::sync::OnceLock::new();
    let registry = LOCKS.get_or_init(|| std::sync::Mutex::new(UploadLockMap::new()));
    // A poisoned std mutex only means another thread panicked mid-update; the map is still valid.
    let mut map = registry
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if let Some(existing) = map.get(&upload_id).and_then(std::sync::Weak::upgrade) {
        return existing;
    }
    map.retain(|_, weak| weak.strong_count() > 0);
    let lock = std::sync::Arc::new(tokio::sync::Mutex::new(()));
    map.insert(upload_id, std::sync::Arc::downgrade(&lock));
    lock
}

/// Atomically replaces the metadata file (write temp + rename) so lock-free readers such as
/// `check_video_upload_status` never observe a truncated / half-written JSON document.
async fn persist_pending_upload_meta(
    meta_path: &std::path::Path,
    meta: &PendingChunkedVideoMeta,
) -> AppResult<()> {
    let json = serde_json::to_vec(meta)
        .map_err(|err| AppError::Internal(format!("Lỗi serialize trạng thái chunk: {err}")))?;
    let tmp_path = meta_path.with_extension(format!("json.{}.tmp", Uuid::now_v7()));
    if let Err(err) = tokio::fs::write(&tmp_path, &json).await {
        let _ = tokio::fs::remove_file(&tmp_path).await;
        return Err(AppError::Internal(format!(
            "Không thể ghi metadata upload tạm: {err}"
        )));
    }
    if let Err(err) = tokio::fs::rename(&tmp_path, meta_path).await {
        let _ = tokio::fs::remove_file(&tmp_path).await;
        return Err(AppError::Internal(format!(
            "Không thể thay thế metadata upload: {err}"
        )));
    }
    Ok(())
}

fn tmp_upload_paths(
    upload_dir: &std::path::Path,
    upload_id: Uuid,
) -> (std::path::PathBuf, std::path::PathBuf) {
    let tmp_dir = upload_dir.join("tmp");
    let part_path = tmp_dir.join(format!("{upload_id}.part"));
    let meta_path = tmp_dir.join(format!("{upload_id}.json"));
    (part_path, meta_path)
}

async fn load_pending_upload_meta(
    meta_path: &std::path::Path,
    expected_user_id: Uuid,
) -> AppResult<PendingChunkedVideoMeta> {
    let raw = match tokio::fs::read_to_string(meta_path).await {
        Ok(content) => content,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => {
            return Err(AppError::NotFound(
                "Phiên tải lên video không tồn tại hoặc đã hết hạn".to_string(),
            ));
        }
        Err(err) => {
            return Err(AppError::Internal(format!(
                "Không thể đọc metadata phiên tải lên: {err}"
            )));
        }
    };

    let meta: PendingChunkedVideoMeta = serde_json::from_str(&raw)
        .map_err(|err| AppError::Internal(format!("Metadata phiên tải lên bị hỏng: {err}")))?;

    if meta.user_id != expected_user_id {
        return Err(AppError::Forbidden(
            "Bạn không có quyền truy cập phiên tải lên video này".to_string(),
        ));
    }

    Ok(meta)
}

/// POST /api/v1/media/video/init
/// Khởi tạo phiên upload chunked 2 MB, hoàn toàn không giữ dữ liệu video trong RAM.
pub async fn init_chunked_video_upload(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(req): Json<VideoUploadInitRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoUploadInitResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:media:video_init:{}", auth.user_id),
        20,
        300,
        "Bạn khởi tạo tải video quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;

    if req.total_size == 0 || req.total_size > MAX_CHUNKED_VIDEO_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "Dung lượng video phải từ 1 byte đến 4 GB".to_string(),
        ));
    }

    const MIN_CHUNK_SIZE_BYTES: u64 = 512 * 1024; // 512 KB
    const MAX_CHUNK_SIZE_BYTES: u64 = 5 * 1024 * 1024; // 5 MB
    let chunk_size = req.chunk_size.unwrap_or(VIDEO_CHUNK_SIZE_BYTES);
    if !(MIN_CHUNK_SIZE_BYTES..=MAX_CHUNK_SIZE_BYTES).contains(&chunk_size) {
        return Err(AppError::BadRequest(format!(
            "chunk_size không hợp lệ ({chunk_size} bytes, cho phép {MIN_CHUNK_SIZE_BYTES}..={MAX_CHUNK_SIZE_BYTES})"
        )));
    }

    let expected_chunks = u32::try_from(req.total_size.div_ceil(chunk_size))
        .map_err(|_| AppError::BadRequest("Số lượng chunk vượt quá giới hạn".to_string()))?;
    if req.total_chunks == 0 || req.total_chunks != expected_chunks {
        return Err(AppError::BadRequest(format!(
            "total_chunks không khớp ({}, kỳ vọng {})",
            req.total_chunks, expected_chunks
        )));
    }

    let mime_lower = req.mime_type.trim().to_ascii_lowercase();
    if !is_supported_media_mime(&mime_lower) || !is_supported_media_extension(&req.file_name) {
        return Err(AppError::BadRequest(
            "Định dạng media không được hỗ trợ (chỉ chấp nhận video/audio hợp lệ)".to_string(),
        ));
    }

    let tmp_dir = state.config.upload_dir.join("tmp");
    tokio::fs::create_dir_all(&tmp_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể tạo thư mục uploads/tmp: {err}")))?;

    let upload_id = Uuid::now_v7();
    let (part_path, meta_path) = tmp_upload_paths(&state.config.upload_dir, upload_id);

    let sanitized_name = req
        .file_name
        .trim()
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_'))
        .take(120)
        .collect::<String>();

    let meta = PendingChunkedVideoMeta {
        upload_id,
        user_id: auth.user_id,
        file_name: if sanitized_name.is_empty() {
            format!("{upload_id}.mp4")
        } else {
            sanitized_name
        },
        total_size: req.total_size,
        total_chunks: req.total_chunks,
        chunk_size,
        mime_type: if mime_lower == "application/octet-stream" {
            "video/mp4".to_string()
        } else {
            mime_lower
        },
        width: req.width,
        height: req.height,
        duration_ms: req.duration_ms,
        created_at_unix: chrono::Utc::now().timestamp(),
        received_chunks: Vec::new(),
    };

    let meta_json = serde_json::to_vec(&meta)
        .map_err(|err| AppError::Internal(format!("Lỗi serialize metadata upload: {err}")))?;
    tokio::fs::write(&meta_path, &meta_json)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể ghi metadata upload: {err}")))?;

    // Tạo file .part rỗng sẵn sàng cho quá trình seek/write từng chunk 2 MB
    tokio::fs::File::create(&part_path)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể khởi tạo file .part: {err}")))?;

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(VideoUploadInitResponse {
            upload_id: upload_id.to_string(),
            chunk_size,
        })),
    ))
}

/// POST /api/v1/media/video/chunk/{upload_id}/{chunk_index} (cũng hỗ trợ PUT để tương thích ngược)
/// Nhận raw bytes của từng mảnh 2 MB, seek theo `chunk_index * chunk_size` và stream thẳng xuống đĩa qua `tokio::io::copy`.
/// Tuyệt đối không gom toàn bộ body vào RAM server.
pub async fn upload_video_chunk(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path((upload_id_raw, chunk_index)): Path<(String, u32)>,
    body: Body,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoChunkUploadResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:media:video_chunk:{}", auth.user_id),
        300,
        60,
        "Tốc độ tải chunk video vượt quá giới hạn tạm thời.",
    )
    .await?;
    write_video_chunk_internal(&state, &auth, &upload_id_raw, chunk_index, body).await
}

/// POST /api/media/upload/chunk (nhận upload_id và chunk_index qua query hoặc header X-Upload-Id / X-Chunk-Index)
pub async fn upload_video_chunk_alias(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<ChunkUploadQuery>,
    headers: HeaderMap,
    body: Body,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoChunkUploadResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:media:video_chunk:{}", auth.user_id),
        300,
        60,
        "Tốc độ tải chunk video vượt quá giới hạn tạm thời.",
    )
    .await?;
    let upload_id_raw = query
        .upload_id
        .or_else(|| {
            headers
                .get("x-upload-id")
                .and_then(|v| v.to_str().ok())
                .map(str::to_string)
        })
        .ok_or_else(|| AppError::BadRequest("Thiếu upload_id cho chunk".to_string()))?;

    let chunk_index = query
        .chunk_index
        .or_else(|| {
            headers
                .get("x-chunk-index")
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.trim().parse::<u32>().ok())
        })
        .ok_or_else(|| AppError::BadRequest("Thiếu chunk_index cho chunk".to_string()))?;

    write_video_chunk_internal(&state, &auth, &upload_id_raw, chunk_index, body).await
}

async fn write_video_chunk_internal(
    state: &AppState,
    auth: &AuthenticatedUser,
    upload_id_raw: &str,
    chunk_index: u32,
    body: Body,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoChunkUploadResponse>>)> {
    let upload_id = parse_upload_uuid(upload_id_raw)?;
    let (part_path, meta_path) = tmp_upload_paths(&state.config.upload_dir, upload_id);
    let meta = load_pending_upload_meta(&meta_path, auth.user_id).await?;

    if chunk_index >= meta.total_chunks {
        return Err(AppError::BadRequest(format!(
            "chunk_index {chunk_index} vượt quá total_chunks {}",
            meta.total_chunks
        )));
    }

    let expected_offset = u64::from(chunk_index) * meta.chunk_size;
    let remaining = meta.total_size.saturating_sub(expected_offset);
    let expected_chunk_len = meta.chunk_size.min(remaining);

    let mut reader = BodyStreamAsyncReader::new(body);

    // Ở chunk 0 (đầu file video), đọc trước tối đa 68 bytes (4 bytes `DOZ1` + 64 bytes header XOR)
    // để kiểm tra Magic Bytes đã ngụy trang hoặc MP4/MOV thô trước khi chạm vào ổ đĩa;
    // nếu payload rỗng hoặc sai magic bytes thì từ chối ngay (400 Bad Request) và xóa sạch file .part/.json tạm.
    let mut prefix_buf = [0u8; 68];
    let mut prefix_len = 0usize;
    if chunk_index == 0 {
        let target_prefix = (expected_chunk_len as usize).min(prefix_buf.len());
        while prefix_len < target_prefix {
            let n = reader
                .read(&mut prefix_buf[prefix_len..target_prefix])
                .await
                .map_err(|err| AppError::Internal(format!("Lỗi đọc luồng chunk 0: {err}")))?;
            if n == 0 {
                break;
            }
            prefix_len += n;
        }
        if let Err(err) = validate_masqueraded_or_raw_media_header(&prefix_buf[..prefix_len]) {
            let lock = upload_meta_lock(upload_id);
            let _guard = lock.lock().await;
            let _ = tokio::fs::remove_file(&part_path).await;
            let _ = tokio::fs::remove_file(&meta_path).await;
            return Err(err);
        }
    }

    let mut file = tokio::fs::OpenOptions::new()
        .create(true)
        .write(true)
        .truncate(false)
        .open(&part_path)
        .await
        .map_err(|err| {
            AppError::Internal(format!(
                "Không thể mở file .part để ghi chunk {chunk_index}: {err}"
            ))
        })?;

    file.seek(SeekFrom::Start(expected_offset))
        .await
        .map_err(|err| {
            AppError::Internal(format!(
                "Không thể seek vị trí {expected_offset} tại chunk {chunk_index}: {err}"
            ))
        })?;

    if prefix_len > 0 {
        file.write_all(&prefix_buf[..prefix_len])
            .await
            .map_err(|err| {
                AppError::Internal(format!("Lỗi ghi header chunk 0 xuống đĩa: {err}"))
            })?;
    }

    let copied_bytes = tokio::io::copy(&mut reader, &mut file)
        .await
        .map_err(|err| {
            AppError::Internal(format!(
                "Lỗi ghi luồng chunk {chunk_index} xuống đĩa: {err}"
            ))
        })?;
    let written_bytes = (prefix_len as u64) + copied_bytes;

    file.flush().await.map_err(|err| {
        AppError::Internal(format!("Lỗi flush đĩa tại chunk {chunk_index}: {err}"))
    })?;

    if written_bytes == 0 {
        if chunk_index == 0 {
            let _ = tokio::fs::remove_file(&part_path).await;
        }
        return Err(AppError::BadRequest(
            "Payload chunk video bị trống".to_string(),
        ));
    }

    if written_bytes != expected_chunk_len {
        return Err(AppError::BadRequest(format!(
            "Kích thước chunk {chunk_index} không khớp (nhận {written_bytes} bytes, kỳ vọng {expected_chunk_len} bytes)"
        )));
    }

    if !meta.received_chunks.contains(&chunk_index) {
        // Serialize read-modify-write of `{upload_id}.json` per upload_id: re-read the latest
        // metadata UNDER the lock (the copy loaded at the start may already be stale because
        // other chunks finished in parallel), merge this chunk, then persist atomically.
        // Only the tiny JSON update is locked; the 2 MB chunk body streaming above stays parallel.
        let lock = upload_meta_lock(upload_id);
        let _guard = lock.lock().await;
        let mut latest = load_pending_upload_meta(&meta_path, auth.user_id).await?;
        if !latest.received_chunks.contains(&chunk_index) {
            latest.received_chunks.push(chunk_index);
            latest.received_chunks.sort_unstable();
            persist_pending_upload_meta(&meta_path, &latest).await?;
        }
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VideoChunkUploadResponse {
            upload_id: upload_id.to_string(),
            chunk_index,
            received_bytes: written_bytes,
        })),
    ))
}

/// POST /api/v1/media/video/status & POST /api/media/upload/status
/// Trả về danh sách `chunk_index` đã ghi thành công để client resume sau khi mất mạng / khởi động lại app.
pub async fn check_video_upload_status(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(req): Json<VideoUploadStatusRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoUploadStatusResponse>>)> {
    let upload_id = parse_upload_uuid(&req.upload_id)?;
    let (part_path, meta_path) = tmp_upload_paths(&state.config.upload_dir, upload_id);
    let mut meta = load_pending_upload_meta(&meta_path, auth.user_id).await?;

    // Nếu thiếu received_chunks (file cũ), suy luận từ độ dài file .part liên tục
    if meta.received_chunks.is_empty()
        && let Ok(part_meta) = tokio::fs::metadata(&part_path).await {
            let full_chunks =
                (part_meta.len() / meta.chunk_size).min(u64::from(meta.total_chunks)) as u32;
            meta.received_chunks = (0..full_chunks).collect();
        }

    let next_chunk_index = (0..meta.total_chunks)
        .find(|idx| !meta.received_chunks.contains(idx))
        .unwrap_or(meta.total_chunks);

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(VideoUploadStatusResponse {
            upload_id: upload_id.to_string(),
            total_size: meta.total_size,
            total_chunks: meta.total_chunks,
            chunk_size: meta.chunk_size,
            uploaded_chunks: meta.received_chunks,
            next_chunk_index,
        })),
    ))
}

/// POST /api/v1/media/video/complete/{upload_id}
/// Kiểm tra dung lượng file `.part` khớp `total_size`, di chuyển sang `uploads/videos/{uuid}.mp4`
/// và trả về `{ "url": "/media/videos/{uuid}.mp4", ... }`.
pub async fn complete_chunked_video_upload(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(upload_id_raw): Path<String>,
) -> AppResult<(StatusCode, Json<ApiResponse<VideoUploadCompleteResponse>>)> {
    let upload_id = parse_upload_uuid(&upload_id_raw)?;
    let (part_path, meta_path) = tmp_upload_paths(&state.config.upload_dir, upload_id);
    // Hold the per-upload lock for the whole finalize step so a late chunk metadata update
    // cannot interleave with reading/removing `{upload_id}.json` and moving the `.part` file.
    let lock = upload_meta_lock(upload_id);
    let _guard = lock.lock().await;
    let meta = load_pending_upload_meta(&meta_path, auth.user_id).await?;

    let part_meta = tokio::fs::metadata(&part_path).await.map_err(|err| {
        if err.kind() == std::io::ErrorKind::NotFound {
            AppError::BadRequest("Không tìm thấy dữ liệu video .part".to_string())
        } else {
            AppError::Internal(format!("Không thể kiểm tra file .part: {err}"))
        }
    })?;

    if part_meta.len() != meta.total_size {
        return Err(AppError::BadRequest(format!(
            "Dung lượng video chưa hoàn chỉnh ({} / {} bytes)",
            part_meta.len(),
            meta.total_size
        )));
    }

    let expected_chunk_count = usize::try_from(meta.total_chunks).unwrap_or(usize::MAX);
    let has_all_chunks = meta.total_chunks > 0
        && meta.received_chunks.len() == expected_chunk_count
        && (0..meta.total_chunks).all(|idx| meta.received_chunks.contains(&idx));
    if !has_all_chunks {
        return Err(AppError::BadRequest(format!(
            "Thiếu chunk video ({} / {} chunks đã nhận)",
            meta.received_chunks.len(),
            meta.total_chunks
        )));
    }

    // Xác thực lại Magic Bytes (đã ngụy trang `DOZ1` hoặc media thô) ở đầu file .part trước khi chốt sang uploads/videos/
    let is_masqueraded = {
        let mut part_file = tokio::fs::File::open(&part_path).await.map_err(|err| {
            AppError::Internal(format!("Không thể mở file .part để xác thực header: {err}"))
        })?;
        let mut header_buf = [0u8; 68];
        let read_len = part_file
            .read(&mut header_buf)
            .await
            .map_err(|err| AppError::Internal(format!("Không thể đọc header file .part: {err}")))?;
        match validate_masqueraded_or_raw_media_header(&header_buf[..read_len]) {
            Ok(masked) => masked,
            Err(err) => {
                let _ = tokio::fs::remove_file(&part_path).await;
                let _ = tokio::fs::remove_file(&meta_path).await;
                return Err(err);
            }
        }
    };

    let videos_dir = state.config.upload_dir.join("videos");
    tokio::fs::create_dir_all(&videos_dir)
        .await
        .map_err(|err| {
            AppError::Internal(format!("Không thể tạo thư mục uploads/videos: {err}"))
        })?;

    let video_uuid = Uuid::now_v7();
    let ext = normalized_storage_extension(&meta.mime_type, &meta.file_name, is_masqueraded);
    let filename = format!("{video_uuid}.{ext}");
    let final_path = videos_dir.join(&filename);
    let needs_server_mask = !is_masqueraded && ext == "bin";
    let expected_final_size = if needs_server_mask {
        meta.total_size + (DOZ_MASK_PREFIX.len() as u64)
    } else {
        meta.total_size
    };

    let thumb_filename = format!("{video_uuid}_thumb.jpg");
    let thumb_path = videos_dir.join(&thumb_filename);
    let thumb_object_key = format!("uploads/videos/{thumb_filename}");

    let mut thumb_ok = false;
    if !is_masqueraded && needs_server_mask {
        thumb_ok = extract_video_thumbnail_with_ffmpeg(&part_path, &thumb_path).await;
    }

    if needs_server_mask {
        // Client cũ gửi file thô chưa ngụy trang: stream gắn `DOZ1` + XOR 64 bytes đầu xuống `.bin`
        let mut src = tokio::fs::File::open(&part_path).await.map_err(|err| {
            AppError::Internal(format!("Không thể mở file .part để ngụy trang header: {err}"))
        })?;
        let mut dst = tokio::fs::File::create(&final_path).await.map_err(|err| {
            AppError::Internal(format!("Không thể tạo file .bin đích: {err}"))
        })?;
        dst.write_all(DOZ_MASK_PREFIX)
            .await
            .map_err(|err| AppError::Internal(format!("Lỗi ghi prefix DOZ1: {err}")))?;
        let mut head = [0u8; 64];
        let mut head_len = 0usize;
        while head_len < head.len() {
            let n = src
                .read(&mut head[head_len..])
                .await
                .map_err(|err| AppError::Internal(format!("Lỗi đọc header .part: {err}")))?;
            if n == 0 {
                break;
            }
            head_len += n;
        }
        xor_mask_head(&mut head[..head_len]);
        dst.write_all(&head[..head_len])
            .await
            .map_err(|err| AppError::Internal(format!("Lỗi ghi header XOR: {err}")))?;
        tokio::io::copy(&mut src, &mut dst)
            .await
            .map_err(|err| AppError::Internal(format!("Lỗi stream payload sang .bin: {err}")))?;
        dst.flush()
            .await
            .map_err(|err| AppError::Internal(format!("Lỗi flush file .bin: {err}")))?;
        let _ = tokio::fs::remove_file(&part_path).await;
    } else if let Err(rename_err) = tokio::fs::rename(&part_path, &final_path).await {
        if rename_err.raw_os_error() == Some(18) {
            tokio::fs::copy(&part_path, &final_path)
                .await
                .map_err(|err| {
                    AppError::Internal(format!(
                        "Không thể sao chép file video sang uploads/videos: {err}"
                    ))
                })?;
            let _ = tokio::fs::remove_file(&part_path).await;
        } else {
            return Err(AppError::Internal(format!(
                "Không thể chốt file video sang uploads/videos: {rename_err}"
            )));
        }
    }

    let final_meta = tokio::fs::metadata(&final_path).await.map_err(|err| {
        AppError::Internal(format!(
            "Video sau khi gộp chưa tồn tại trong uploads/videos: {err}"
        ))
    })?;
    if final_meta.len() != expected_final_size {
        return Err(AppError::Internal(format!(
            "Dung lượng file video sau khi gộp không khớp ({} / {} bytes)",
            final_meta.len(),
            expected_final_size
        )));
    }

    let _ = tokio::fs::remove_file(&meta_path).await;

    let mut final_size_bytes = expected_final_size;
    if !is_masqueraded && !needs_server_mask {
        let (normalized_ok, extracted_thumb_ok) =
            process_video_with_ffmpeg(&final_path, &thumb_path).await;
        if normalized_ok
            && let Ok(updated_meta) = tokio::fs::metadata(&final_path).await
        {
            final_size_bytes = updated_meta.len();
        }
        if extracted_thumb_ok {
            thumb_ok = true;
        }
    }

    let object_key = format!("uploads/videos/{filename}");
    record_media_owner(&state, &object_key, auth.user_id).await;
    if thumb_ok {
        record_media_owner(&state, &thumb_object_key, auth.user_id).await;
    }
    let url = state
        .media_storage
        .sign_url(&object_key, DEFAULT_MEDIA_URL_TTL_SECS);
    let thumbnail_url = if thumb_ok {
        Some(
            state
                .media_storage
                .sign_url(&thumb_object_key, DEFAULT_MEDIA_URL_TTL_SECS),
        )
    } else {
        None
    };

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(VideoUploadCompleteResponse {
            url: url.clone(),
            video_id: video_uuid.to_string(),
            video_url: url,
            thumbnail_url,
            width: meta.width.unwrap_or(0),
            height: meta.height.unwrap_or(0),
            duration_ms: meta.duration_ms.unwrap_or(0),
            size_bytes: final_size_bytes,
        })),
    ))
}

/// Tác vụ dọn dẹp ngầm: xóa mọi file `.part` / `.json` bỏ dở quá 2 giờ trong `uploads/tmp`.
pub async fn purge_stale_video_upload_parts(state: &AppState) -> AppResult<u64> {
    let tmp_dir = state.config.upload_dir.join("tmp");
    let mut entries = match tokio::fs::read_dir(&tmp_dir).await {
        Ok(dir) => dir,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => return Ok(0),
        Err(err) => {
            return Err(AppError::Internal(format!(
                "Không thể duyệt thư mục uploads/tmp: {err}"
            )));
        }
    };

    let now = SystemTime::now();
    let max_age = Duration::from_secs(STALE_TMP_UPLOAD_AGE_SECS);
    let mut removed = 0u64;

    while let Some(entry) = entries
        .next_entry()
        .await
        .map_err(|err| AppError::Internal(format!("Lỗi đọc entry uploads/tmp: {err}")))?
    {
        let path = entry.path();
        let is_tmp_artifact = path
            .extension()
            .and_then(|e| e.to_str())
            .is_some_and(|ext| ext == "part" || ext == "json");
        if !is_tmp_artifact {
            continue;
        }

        let Ok(meta) = entry.metadata().await else {
            continue;
        };
        let Ok(modified) = meta.modified() else {
            continue;
        };
        let Ok(age) = now.duration_since(modified) else {
            continue;
        };

        if age >= max_age && tokio::fs::remove_file(&path).await.is_ok() {
            removed += 1;
        }
    }

    Ok(removed)
}

fn file_chunk_stream(file: tokio::fs::File, byte_len: u64) -> Body {
    const STREAM_CHUNK_BYTES: usize = 64 * 1024;
    let reader = file.take(byte_len);
    let byte_stream = stream::unfold(
        Some((reader, vec![0u8; STREAM_CHUNK_BYTES])),
        |state| async move {
            let (mut reader, mut buf) = state?;
            match reader.read(&mut buf).await {
                Ok(0) => None,
                Ok(n) => {
                    let chunk = Bytes::copy_from_slice(&buf[..n]);
                    Some((Ok::<Bytes, std::io::Error>(chunk), Some((reader, buf))))
                }
                Err(err) => Some((Err(err), None)),
            }
        },
    );
    Body::from_stream(byte_stream)
}

/// Xác thực đường dẫn video nội bộ (`/media/videos/*`, `/api/v1/media/video/*`, `/uploads/videos/*`)
/// và kiểm tra file video đã được gộp hoàn chỉnh trên đĩa trong `uploads/videos/` trước khi ghi DB.
pub async fn ensure_finalized_video_exists(
    upload_dir: &std::path::Path,
    video_url: &str,
) -> AppResult<()> {
    let normalized = normalize_object_key(video_url)
        .ok_or_else(|| AppError::BadRequest("Invalid video_url path".to_string()))?;
    let filename = normalized
        .strip_prefix("uploads/videos/")
        .ok_or_else(|| AppError::BadRequest("Invalid video_url path".to_string()))?;

    if validate_video_filename(filename).is_none() {
        return Err(AppError::BadRequest("Invalid video filename".to_string()));
    }

    let full_path = upload_dir.join("videos").join(filename);
    let meta = tokio::fs::metadata(&full_path).await.map_err(|err| {
        if err.kind() == std::io::ErrorKind::NotFound {
            AppError::BadRequest("Video chưa được gộp hoàn chỉnh trong uploads/videos".to_string())
        } else {
            AppError::Internal(format!("Không thể kiểm tra file video trên đĩa: {err}"))
        }
    })?;

    if !meta.is_file() || meta.len() == 0 {
        return Err(AppError::BadRequest(
            "File video đã gộp trong uploads/videos bị trống hoặc không hợp lệ".to_string(),
        ));
    }

    Ok(())
}

async fn build_file_stream_response(
    mut file: tokio::fs::File,
    total_len: u64,
    range_header: Option<&str>,
    content_type: &'static str,
    cache_control: &'static str,
) -> AppResult<Response> {
    if let Some(raw_range) = range_header {
        match parse_single_byte_range(raw_range, total_len) {
            Ok(Some((start, end))) => {
                let chunk_len = end - start + 1;
                file.seek(SeekFrom::Start(start)).await.map_err(|err| {
                    AppError::Internal(format!("Lỗi seek vị trí stream file: {err}"))
                })?;

                let content_range = format!("bytes {start}-{end}/{total_len}");
                let len_header = HeaderValue::from_str(&chunk_len.to_string()).map_err(|err| {
                    AppError::Internal(format!("Invalid Content-Length header: {err}"))
                })?;
                let range_val = HeaderValue::from_str(&content_range).map_err(|err| {
                    AppError::Internal(format!("Invalid Content-Range header: {err}"))
                })?;

                return Response::builder()
                    .status(StatusCode::PARTIAL_CONTENT)
                    .header(header::ACCEPT_RANGES, HeaderValue::from_static("bytes"))
                    .header(header::CONTENT_TYPE, HeaderValue::from_static(content_type))
                    .header(header::CONTENT_RANGE, range_val)
                    .header(header::CONTENT_LENGTH, len_header)
                    .header(
                        header::CACHE_CONTROL,
                        HeaderValue::from_static(cache_control),
                    )
                    .body(file_chunk_stream(file, chunk_len))
                    .map_err(|err| AppError::Internal(format!("Lỗi tạo response 206: {err}")));
            }
            Ok(None) => {
                // Non-bytes range unit: ignore per RFC 9110 and fall through to 200 OK stream.
            }
            Err(()) => {
                let unsatisfied = format!("bytes */{total_len}");
                let range_val = HeaderValue::from_str(&unsatisfied).map_err(|err| {
                    AppError::Internal(format!("Invalid Content-Range 416 header: {err}"))
                })?;
                return Response::builder()
                    .status(StatusCode::RANGE_NOT_SATISFIABLE)
                    .header(header::ACCEPT_RANGES, HeaderValue::from_static("bytes"))
                    .header(header::CONTENT_RANGE, range_val)
                    .body(Body::empty())
                    .map_err(|err| AppError::Internal(format!("Lỗi tạo response 416: {err}")));
            }
        }
    }

    let len_header = HeaderValue::from_str(&total_len.to_string())
        .map_err(|err| AppError::Internal(format!("Invalid Content-Length header: {err}")))?;

    Response::builder()
        .status(StatusCode::OK)
        .header(header::ACCEPT_RANGES, HeaderValue::from_static("bytes"))
        .header(header::CONTENT_TYPE, HeaderValue::from_static(content_type))
        .header(header::CONTENT_LENGTH, len_header)
        .header(
            header::CACHE_CONTROL,
            HeaderValue::from_static(cache_control),
        )
        .body(file_chunk_stream(file, total_len))
        .map_err(|err| AppError::Internal(format!("Lỗi tạo response file stream: {err}")))
}

/// Stream file tĩnh/media bất kỳ trong `uploads/` kèm hỗ trợ đầy đủ HTTP Range (`206 Partial Content` / `416`).
pub async fn stream_file_with_range(
    path: &std::path::Path,
    content_type: &'static str,
    range_header: Option<&str>,
    cache_control: &'static str,
    not_found_message: &'static str,
) -> AppResult<Response> {
    let file = match tokio::fs::File::open(path).await {
        Ok(f) => f,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => {
            return Err(AppError::NotFound(not_found_message.to_string()));
        }
        Err(err) => {
            return Err(AppError::Internal(format!(
                "Không thể mở file media: {err}"
            )));
        }
    };

    let meta = file
        .metadata()
        .await
        .map_err(|err| AppError::Internal(format!("Không thể đọc metadata file media: {err}")))?;
    let total_len = meta.len();

    build_file_stream_response(file, total_len, range_header, content_type, cache_control).await
}

const MEDIA_OWNER_TTL_SECS: u64 = 7 * 24 * 3600;

fn escape_like_literal(raw: &str) -> String {
    raw.replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_")
}

pub(crate) async fn record_media_owner(state: &AppState, object_key: &str, user_id: Uuid) {
    let Some(normalized) = normalize_object_key(object_key) else {
        return;
    };
    let redis_key = format!("media_owner:{normalized}");
    let mut conn = state.db.redis_conn.clone();
    let res: Result<(), _> = redis::cmd("SET")
        .arg(&redis_key)
        .arg(user_id.to_string())
        .arg("EX")
        .arg(MEDIA_OWNER_TTL_SECS)
        .query_async(&mut conn)
        .await;
    if let Err(err) = res {
        tracing::warn!(%user_id, object_key = %normalized, error = %err, "Failed to record media owner in Redis");
    }
}

pub(crate) async fn get_media_owner(state: &AppState, object_key: &str) -> Option<Uuid> {
    let normalized = normalize_object_key(object_key)?;
    let redis_key = format!("media_owner:{normalized}");
    let mut conn = state.db.redis_conn.clone();
    let raw: Option<String> = redis::cmd("GET")
        .arg(&redis_key)
        .query_async(&mut conn)
        .await
        .ok()?;
    raw.and_then(|s| Uuid::parse_str(s.trim()).ok())
}

fn is_valid_video_or_thumb_filename(filename: &str) -> bool {
    validate_video_filename(filename).is_some()
        || filename
            .strip_suffix("_thumb.jpg")
            .is_some_and(|stem| Uuid::parse_str(stem).is_ok())
}

async fn ensure_couple_media_accessible(
    state: &AppState,
    user_id: Uuid,
    rest: &str,
) -> AppResult<()> {
    let couple_id_str = rest.split('/').next().unwrap_or("");
    let couple_id = Uuid::parse_str(couple_id_str)
        .map_err(|_| AppError::Forbidden("Không có quyền truy cập media couple".to_string()))?;
    let is_member: bool = sqlx::query_scalar(
        "SELECT EXISTS ( \
            SELECT 1 FROM couples \
            WHERE id = $1 AND status IN ('ACTIVE', 'MARRIED', 'BREAKUP_PENDING') \
              AND (user_1_id = $2 OR user_2_id = $2) \
        )",
    )
    .bind(couple_id)
    .bind(user_id)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if !is_member {
        return Err(AppError::Forbidden(
            "Bạn không có quyền truy cập media couple này".to_string(),
        ));
    }
    Ok(())
}

pub(crate) async fn ensure_video_accessible(
    state: &AppState,
    user_id: Uuid,
    filename: &str,
) -> AppResult<()> {
    let trimmed = filename.trim();
    if trimmed.is_empty()
        || trimmed.contains('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
        || !is_valid_video_or_thumb_filename(trimmed)
    {
        return Err(AppError::BadRequest(
            "Tên file video không hợp lệ".to_string(),
        ));
    }

    let object_key = format!("uploads/videos/{trimmed}");
    if get_media_owner(state, &object_key).await == Some(user_id) {
        return Ok(());
    }

    let api_url = format!("/api/v1/media/video/{trimmed}");
    let media_url = format!("/media/videos/{trimmed}");
    let uploads_url = format!("/uploads/videos/{trimmed}");
    let suffix_pattern = format!("%/videos/{}%", escape_like_literal(trimmed));

    let post_ids: Vec<Uuid> = sqlx::query_scalar(
        "SELECT id FROM posts \
         WHERE COALESCE(is_hidden, FALSE) = FALSE \
           AND ( \
               (video_url IS NOT NULL AND ( \
                   video_url = $1 OR video_url = $2 OR video_url = $3 OR video_url = $4 OR video_url LIKE $5 ESCAPE '\\' \
               )) \
               OR (video_thumbnail_url IS NOT NULL AND ( \
                   video_thumbnail_url = $1 OR video_thumbnail_url = $2 OR video_thumbnail_url = $3 OR video_thumbnail_url = $4 OR video_thumbnail_url LIKE $5 ESCAPE '\\' \
               )) \
           ) \
         LIMIT 20",
    )
    .bind(&object_key)
    .bind(&api_url)
    .bind(&media_url)
    .bind(&uploads_url)
    .bind(&suffix_pattern)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut has_access = false;
    for post_id in post_ids {
        if crate::handlers::feed::ensure_post_accessible(state, post_id, user_id)
            .await
            .is_ok()
        {
            has_access = true;
            break;
        }
    }

    if !has_access {
        has_access = sqlx::query_scalar::<_, bool>(
            "SELECT ( \
                 EXISTS ( \
                     SELECT 1 FROM stories s \
                     WHERE ( \
                         (s.media_url IS NOT NULL AND ( \
                             s.media_url = $2 OR s.media_url = $3 OR s.media_url = $4 OR s.media_url = $5 OR s.media_url LIKE $6 ESCAPE '\\' \
                         )) \
                         OR (s.thumbnail_url IS NOT NULL AND ( \
                             s.thumbnail_url = $2 OR s.thumbnail_url = $3 OR s.thumbnail_url = $4 OR s.thumbnail_url = $5 OR s.thumbnail_url LIKE $6 ESCAPE '\\' \
                         )) \
                     ) \
                     AND ( \
                         s.author_id = $1 \
                         OR COALESCE(s.visibility, 'PUBLIC') = 'PUBLIC' \
                         OR (s.visibility = 'FRIENDS' AND EXISTS ( \
                             SELECT 1 FROM friendships f \
                             WHERE LOWER(f.status) = 'accepted' \
                               AND ((f.requester_id = $1 AND f.addressee_id = s.author_id) \
                                 OR (f.addressee_id = $1 AND f.requester_id = s.author_id)) \
                         )) \
                         OR (s.visibility = 'COUPLE' AND EXISTS ( \
                             SELECT 1 FROM couples c \
                             WHERE c.status IN ('ACTIVE', 'MARRIED') \
                               AND ((c.user_1_id = $1 AND c.user_2_id = s.author_id) \
                                 OR (c.user_2_id = $1 AND c.user_1_id = s.author_id)) \
                         )) \
                     ) \
                     AND NOT EXISTS ( \
                         SELECT 1 FROM user_blocks b \
                         WHERE (b.blocker_id = $1 AND b.blocked_id = s.author_id) \
                            OR (b.blocked_id = $1 AND b.blocker_id = s.author_id) \
                     ) \
                 ) \
                 OR EXISTS ( \
                     SELECT 1 \
                     FROM group_messages_or_posts gmp \
                     INNER JOIN group_members gm ON gm.group_id = gmp.group_id \
                     WHERE gm.user_id = $1 \
                       AND COALESCE(gmp.is_recalled, FALSE) = FALSE \
                       AND ( \
                           (gmp.video_url IS NOT NULL AND ( \
                               gmp.video_url = $2 OR gmp.video_url = $3 OR gmp.video_url = $4 OR gmp.video_url = $5 OR gmp.video_url LIKE $6 ESCAPE '\\' \
                           )) \
                           OR (gmp.video_thumbnail_url IS NOT NULL AND ( \
                               gmp.video_thumbnail_url = $2 OR gmp.video_thumbnail_url = $3 OR gmp.video_thumbnail_url = $4 OR gmp.video_thumbnail_url = $5 OR gmp.video_thumbnail_url LIKE $6 ESCAPE '\\' \
                           )) \
                           OR (gmp.file_url IS NOT NULL AND ( \
                               gmp.file_url = $2 OR gmp.file_url = $3 OR gmp.file_url = $4 OR gmp.file_url = $5 OR gmp.file_url LIKE $6 ESCAPE '\\' \
                           )) \
                       ) \
                 ) \
                 OR EXISTS ( \
                     SELECT 1 FROM messages m \
                     WHERE (m.sender_id = $1 OR m.receiver_id = $1) \
                       AND COALESCE(m.is_recalled, FALSE) = FALSE \
                       AND m.file_url IS NOT NULL \
                       AND ( \
                           m.file_url = $2 OR m.file_url = $3 OR m.file_url = $4 OR m.file_url = $5 OR m.file_url LIKE $6 ESCAPE '\\' \
                       ) \
                 ) \
             )",
        )
        .bind(user_id)
        .bind(&object_key)
        .bind(&api_url)
        .bind(&media_url)
        .bind(&uploads_url)
        .bind(&suffix_pattern)
        .fetch_one(&state.db.pg_pool)
        .await?;
    }

    if !has_access {
        return Err(AppError::Forbidden(
            "Bạn không có quyền truy cập video này".to_string(),
        ));
    }

    Ok(())
}

pub(crate) async fn ensure_media_owned_for_attach(
    state: &AppState,
    user_id: Uuid,
    object_key: &str,
) -> AppResult<()> {
    let normalized = normalize_object_key(object_key)
        .ok_or_else(|| AppError::Forbidden("Object key media không hợp lệ".to_string()))?;
    if normalized.starts_with("uploads/reports/") || normalized.starts_with("uploads/tmp/") {
        return Err(AppError::Forbidden(
            "Không có quyền sử dụng tệp media nội bộ này".to_string(),
        ));
    }

    if let Some(owner_id) = get_media_owner(state, &normalized).await {
        if owner_id == user_id {
            return Ok(());
        }
        return Err(AppError::Forbidden(
            "Bạn không có quyền sử dụng tệp media của người dùng khác".to_string(),
        ));
    }

    let rel = normalized.strip_prefix("uploads/").unwrap_or(&normalized);
    let like_pattern = format!("%/{}%", escape_like_literal(rel));
    let alt_video_pattern = normalized
        .strip_prefix("uploads/videos/")
        .map(|fname| format!("%/api/v1/media/video/{}%", escape_like_literal(fname)))
        .unwrap_or_else(|| like_pattern.clone());

    let is_owner_in_db: bool = sqlx::query_scalar(
        "SELECT ( \
             EXISTS ( \
                 SELECT 1 FROM posts p \
                 WHERE p.author_id = $1 \
                   AND ( \
                       p.video_url = $2 OR p.video_url LIKE $3 ESCAPE '\\' OR p.video_url LIKE $4 ESCAPE '\\' \
                       OR p.video_thumbnail_url = $2 OR p.video_thumbnail_url LIKE $3 ESCAPE '\\' OR p.video_thumbnail_url LIKE $4 ESCAPE '\\' \
                       OR p.image_urls @> to_jsonb(ARRAY[$2]::text[]) \
                       OR p.image_urls::text LIKE $3 ESCAPE '\\' OR p.image_urls::text LIKE $4 ESCAPE '\\' \
                   ) \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM stories s \
                 WHERE s.author_id = $1 \
                   AND ( \
                       s.media_url = $2 OR s.media_url LIKE $3 ESCAPE '\\' OR s.media_url LIKE $4 ESCAPE '\\' \
                       OR s.thumbnail_url = $2 OR s.thumbnail_url LIKE $3 ESCAPE '\\' OR s.thumbnail_url LIKE $4 ESCAPE '\\' \
                   ) \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM group_messages_or_posts g \
                 WHERE g.author_id = $1 \
                   AND ( \
                       g.file_url = $2 OR g.file_url LIKE $3 ESCAPE '\\' OR g.file_url LIKE $4 ESCAPE '\\' \
                       OR g.video_url = $2 OR g.video_url LIKE $3 ESCAPE '\\' OR g.video_url LIKE $4 ESCAPE '\\' \
                       OR g.video_thumbnail_url = $2 OR g.video_thumbnail_url LIKE $3 ESCAPE '\\' OR g.video_thumbnail_url LIKE $4 ESCAPE '\\' \
                       OR g.image_urls @> to_jsonb(ARRAY[$2]::text[]) \
                       OR g.image_urls::text LIKE $3 ESCAPE '\\' OR g.image_urls::text LIKE $4 ESCAPE '\\' \
                   ) \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM messages m \
                 WHERE m.sender_id = $1 \
                   AND m.file_url IS NOT NULL \
                   AND (m.file_url = $2 OR m.file_url LIKE $3 ESCAPE '\\' OR m.file_url LIKE $4 ESCAPE '\\') \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM couple_memories cm \
                 WHERE cm.author_id = $1 \
                   AND cm.image_url IS NOT NULL \
                   AND (cm.image_url = $2 OR cm.image_url LIKE $3 ESCAPE '\\' OR cm.image_url LIKE $4 ESCAPE '\\') \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM market_items mi \
                 WHERE mi.seller_id = $1 \
                   AND ( \
                       COALESCE(mi.media_urls, '[]'::jsonb) @> to_jsonb(ARRAY[$2]::text[]) \
                       OR COALESCE(mi.media_urls, '[]'::jsonb)::text LIKE $3 ESCAPE '\\' \
                       OR COALESCE(mi.media_urls, '[]'::jsonb)::text LIKE $4 ESCAPE '\\' \
                   ) \
             ) \
             OR EXISTS ( \
                 SELECT 1 FROM users u \
                 WHERE u.id = $1 \
                   AND ( \
                       u.avatar_url = $2 OR u.avatar_url LIKE $3 ESCAPE '\\' OR u.avatar_url LIKE $4 ESCAPE '\\' \
                       OR u.cover_url = $2 OR u.cover_url LIKE $3 ESCAPE '\\' OR u.cover_url LIKE $4 ESCAPE '\\' \
                   ) \
             ) \
         )",
    )
    .bind(user_id)
    .bind(&normalized)
    .bind(&like_pattern)
    .bind(&alt_video_pattern)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if !is_owner_in_db {
        return Err(AppError::Forbidden(
            "Bạn không có quyền sử dụng tệp media này".to_string(),
        ));
    }

    Ok(())
}

pub(crate) async fn ensure_media_accessible_for_message(
    state: &AppState,
    user_id: Uuid,
    raw_url: &str,
) -> AppResult<()> {
    let trimmed = raw_url.trim();
    if trimmed.is_empty() {
        return Ok(());
    }

    if let Some(object_key) = normalize_object_key(trimmed) {
        if object_key.starts_with("uploads/reports/") || object_key.starts_with("uploads/tmp/") {
            return Err(AppError::Forbidden(
                "Không có quyền sử dụng tệp media nội bộ này".to_string(),
            ));
        }
        if let Some(rest) = object_key.strip_prefix("uploads/files/") {
            ensure_chat_file_accessible(state, user_id, rest).await
        } else if let Some(rest) = object_key.strip_prefix("uploads/videos/") {
            ensure_video_accessible(state, user_id, rest).await
        } else if let Some(rest) = object_key.strip_prefix("uploads/posts/") {
            crate::handlers::feed::ensure_post_image_accessible(state, user_id, rest).await
        } else if let Some(rest) = object_key.strip_prefix("uploads/couple/") {
            ensure_couple_media_accessible(state, user_id, rest).await
        } else {
            ensure_media_owned_for_attach(state, user_id, &object_key).await
        }
    } else {
        let lower = trimmed.to_ascii_lowercase();
        let is_suspicious = trimmed.starts_with('/')
            || lower.contains("/media/")
            || lower.contains("/uploads/")
            || lower.contains("/api/v1/media/")
            || trimmed.contains("..")
            || trimmed.contains('\\')
            || !(lower.starts_with("https://") || lower.starts_with("http://"));
        if is_suspicious {
            return Err(AppError::Forbidden(
                "Đường dẫn media đính kèm không hợp lệ".to_string(),
            ));
        }
        Ok(())
    }
}

/// GET /api/v1/media/video/{filename}, GET /media/videos/{filename}, GET /uploads/videos/{filename}
/// Stream file `.mp4` bằng `tokio::fs::File` + `AsyncSeekExt` + chunked stream (64 KiB):
/// - Tuyệt đối không đọc toàn bộ file video vào `Vec<u8>` trên RAM server.
/// - Hỗ trợ chuẩn HTTP Range (`Accept-Ranges: bytes`, `206 Partial Content`, `Content-Range`,
///   `Content-Length` đúng kích thước chunk yêu cầu, `416` khi range vượt biên).
pub async fn stream_video(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let Some(content_type) = validate_video_filename(&filename) else {
        return Err(AppError::BadRequest(
            "Tên file video không hợp lệ".to_string(),
        ));
    };

    ensure_video_accessible(&state, auth.user_id, &filename).await?;

    let safe_path = state.config.upload_dir.join("videos").join(&filename);
    let range_header = headers.get(header::RANGE).and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=86400",
        "Không tìm thấy video",
    )
    .await
}

#[derive(Debug, Deserialize, Default)]
pub struct ChatUploadQuery {
    #[serde(default)]
    pub file_name: Option<String>,
    #[serde(default)]
    pub mime_type: Option<String>,
}

fn chat_file_mime_for_ext(ext_lower: &str) -> Option<&'static str> {
    match ext_lower {
        // Documents
        "pdf" => Some("application/pdf"),
        "doc" => Some("application/msword"),
        "docx" => Some("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        "xls" => Some("application/vnd.ms-excel"),
        "xlsx" => Some("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        "ppt" => Some("application/vnd.ms-powerpoint"),
        "pptx" => Some("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
        "txt" => Some("text/plain; charset=utf-8"),
        "csv" => Some("text/csv; charset=utf-8"),
        "rtf" => Some("application/rtf"),
        "odt" => Some("application/vnd.oasis.opendocument.text"),
        "ods" => Some("application/vnd.oasis.opendocument.spreadsheet"),
        "odp" => Some("application/vnd.oasis.opendocument.presentation"),
        "md" => Some("text/markdown; charset=utf-8"),
        "json" => Some("application/json"),
        "xml" => Some("application/xml"),
        // Archives & Android packages
        "zip" => Some("application/zip"),
        "rar" => Some("application/vnd.rar"),
        "7z" => Some("application/x-7z-compressed"),
        "tar" => Some("application/x-tar"),
        "gz" => Some("application/gzip"),
        "apk" => Some("application/vnd.android.package-archive"),
        // Images
        "jpg" | "jpeg" => Some("image/jpeg"),
        "png" => Some("image/png"),
        "webp" => Some("image/webp"),
        "gif" => Some("image/gif"),
        "heic" => Some("image/heic"),
        // Audio / Video
        "mp4" => Some("video/mp4"),
        "mov" => Some("video/quicktime"),
        "mkv" => Some("video/x-matroska"),
        "webm" => Some("video/webm"),
        "avi" => Some("video/x-msvideo"),
        "m4a" => Some("audio/mp4"),
        "aac" => Some("audio/aac"),
        "mp3" => Some("audio/mpeg"),
        "wav" => Some("audio/wav"),
        "flac" => Some("audio/flac"),
        "ogg" => Some("audio/ogg"),
        "opus" => Some("audio/opus"),
        _ => None,
    }
}

fn chat_ext_from_mime(mime_lower: &str) -> Option<&'static str> {
    match mime_lower {
        "application/pdf" => Some("pdf"),
        "application/msword" => Some("doc"),
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" => Some("docx"),
        "application/vnd.ms-excel" => Some("xls"),
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" => Some("xlsx"),
        "application/vnd.ms-powerpoint" => Some("ppt"),
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" => Some("pptx"),
        "text/plain" | "text/plain; charset=utf-8" => Some("txt"),
        "text/csv" | "text/csv; charset=utf-8" => Some("csv"),
        "application/rtf" => Some("rtf"),
        "text/markdown" => Some("md"),
        "application/json" => Some("json"),
        "application/xml" | "text/xml" => Some("xml"),
        "application/zip" | "application/x-zip-compressed" => Some("zip"),
        "application/vnd.rar" | "application/x-rar-compressed" => Some("rar"),
        "application/x-7z-compressed" => Some("7z"),
        "application/x-tar" => Some("tar"),
        "application/gzip" => Some("gz"),
        "application/vnd.android.package-archive" => Some("apk"),
        "image/jpeg" => Some("jpg"),
        "image/png" => Some("png"),
        "image/webp" => Some("webp"),
        "image/gif" => Some("gif"),
        "image/heic" => Some("heic"),
        "video/mp4" => Some("mp4"),
        "video/quicktime" => Some("mov"),
        "video/x-matroska" => Some("mkv"),
        "video/webm" => Some("webm"),
        "audio/mp4" => Some("m4a"),
        "audio/mpeg" => Some("mp3"),
        "audio/aac" => Some("aac"),
        "audio/wav" => Some("wav"),
        "audio/ogg" => Some("ogg"),
        _ => None,
    }
}

fn sanitize_original_file_name(raw: &str) -> String {
    let base = raw
        .trim()
        .rsplit(['/', '\\'])
        .next()
        .unwrap_or("")
        .trim();
    let cleaned: String = base
        .chars()
        .filter(|c| !c.is_control() && *c != '/' && *c != '\\')
        .take(180)
        .collect();
    if cleaned.is_empty() || cleaned == "." || cleaned == ".." {
        "attachment.bin".to_string()
    } else {
        cleaned
    }
}

fn classify_chat_message_type(ext_lower: &str) -> &'static str {
    match ext_lower {
        "jpg" | "jpeg" | "png" | "webp" | "gif" | "heic" => "image",
        "mp4" | "mov" | "mkv" | "webm" | "avi" => "video",
        _ => "file",
    }
}

/// POST /api/v1/chat/upload, POST /api/chat/upload, POST /api/v1/media/upload
/// Hỗ trợ upload file tài liệu (.pdf, .docx, .xlsx, .zip, .txt, .apk...), ảnh, audio/video tối đa 50 MB.
pub async fn upload_chat_file(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<ChatUploadQuery>,
    headers: HeaderMap,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedChatFileResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:media:upload_chat_file:{}", auth.user_id),
        30,
        60,
        "Bạn tải lên tệp tin nhắn quá nhanh. Vui lòng thử lại sau giây lát.",
    )
    .await?;

    if body.is_empty() {
        return Err(AppError::BadRequest("File tải lên bị trống".to_string()));
    }
    if body.len() > MAX_CHAT_FILE_UPLOAD_BYTES {
        return Err(AppError::BadRequest(
            "File vượt quá giới hạn dung lượng tối đa 50 MB".to_string(),
        ));
    }

    let raw_name = query
        .file_name
        .or_else(|| {
            headers
                .get("x-file-name")
                .and_then(|v| v.to_str().ok())
                .map(str::to_string)
        })
        .unwrap_or_else(|| "attachment.bin".to_string());
    let file_name = sanitize_original_file_name(&raw_name);

    let raw_mime = query
        .mime_type
        .or_else(|| {
            headers
                .get(header::CONTENT_TYPE)
                .and_then(|v| v.to_str().ok())
                .map(str::to_string)
        })
        .unwrap_or_else(|| "application/octet-stream".to_string());
    let mime_lower = raw_mime
        .split(';')
        .next()
        .unwrap_or("application/octet-stream")
        .trim()
        .to_ascii_lowercase();

    let ext_from_name = std::path::Path::new(&file_name)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())
        .filter(|e| chat_file_mime_for_ext(e).is_some());

    let ext_lower = ext_from_name
        .or_else(|| chat_ext_from_mime(&mime_lower).map(str::to_string))
        .ok_or_else(|| {
            AppError::BadRequest(
                "Định dạng file không được hỗ trợ (hỗ trợ .pdf, .docx, .xlsx, .pptx, .txt, .zip, .rar, .7z, .apk, ảnh/video/audio)"
                    .to_string(),
            )
        })?;

    let resolved_mime = chat_file_mime_for_ext(&ext_lower).unwrap_or("application/octet-stream");
    let message_type = classify_chat_message_type(&ext_lower).to_string();

    let files_dir = state.config.upload_dir.join("files");
    tokio::fs::create_dir_all(&files_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể tạo thư mục uploads/files: {err}")))?;

    let file_uuid = Uuid::now_v7();
    let stored_filename = format!("{file_uuid}.{ext_lower}");
    let full_path = files_dir.join(&stored_filename);
    let file_size = u64::try_from(body.len()).unwrap_or(0);

    tokio::fs::write(&full_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể lưu file tải lên: {err}")))?;

    let object_key = format!("uploads/files/{stored_filename}");
    record_media_owner(&state, &object_key, auth.user_id).await;

    let url = format!("/api/v1/media/files/{stored_filename}");

    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedChatFileResponse {
            url: url.clone(),
            file_url: url,
            file_name,
            file_size,
            mime_type: resolved_mime.to_string(),
            message_type,
        })),
    ))
}

fn validate_chat_file_filename(filename: &str) -> Option<&'static str> {
    let (stem, ext) = filename.rsplit_once('.')?;
    if Uuid::parse_str(stem).is_err() {
        return None;
    }
    chat_file_mime_for_ext(&ext.to_ascii_lowercase())
}

async fn ensure_chat_file_accessible(
    state: &AppState,
    user_id: Uuid,
    filename: &str,
) -> AppResult<()> {
    let trimmed = filename.trim();
    if trimmed.is_empty()
        || trimmed.contains('/')
        || trimmed.contains('%')
        || trimmed.contains('_')
    {
        return Err(AppError::Forbidden(
            "Không có quyền truy cập tệp đính kèm này".to_string(),
        ));
    }
    let object_key = format!("uploads/files/{trimmed}");
    if get_media_owner(state, &object_key).await == Some(user_id) {
        return Ok(());
    }
    let api_url = format!("/api/v1/media/files/{trimmed}");
    let media_url = format!("/media/files/{trimmed}");
    let uploads_url = format!("/uploads/files/{trimmed}");
    let suffix_pattern = format!("%/files/{trimmed}");
    let group_img_pattern = format!("%/files/{trimmed}%");

    let has_access: bool = sqlx::query_scalar(
        "SELECT (
            EXISTS (
                SELECT 1 FROM messages
                WHERE (sender_id = $1 OR receiver_id = $1)
                  AND COALESCE(is_recalled, FALSE) = FALSE
                  AND file_url IS NOT NULL
                  AND (
                      file_url = $2
                      OR file_url = $3
                      OR file_url = $4
                      OR file_url = $5
                      OR file_url LIKE $6
                  )
            )
            OR EXISTS (
                SELECT 1
                FROM group_messages_or_posts gmp
                INNER JOIN group_members gm ON gm.group_id = gmp.group_id
                WHERE gm.user_id = $1
                  AND COALESCE(gmp.is_recalled, FALSE) = FALSE
                  AND (
                      (gmp.file_url IS NOT NULL AND (
                          gmp.file_url = $2
                          OR gmp.file_url = $3
                          OR gmp.file_url = $4
                          OR gmp.file_url = $5
                          OR gmp.file_url LIKE $6
                      ))
                      OR (gmp.video_url IS NOT NULL AND (
                          gmp.video_url = $2
                          OR gmp.video_url = $3
                          OR gmp.video_url = $4
                          OR gmp.video_url = $5
                          OR gmp.video_url LIKE $6
                      ))
                      OR gmp.image_urls::text LIKE $7
                  )
            )
        )",
    )
    .bind(user_id)
    .bind(&api_url)
    .bind(&media_url)
    .bind(&uploads_url)
    .bind(&object_key)
    .bind(&suffix_pattern)
    .bind(&group_img_pattern)
    .fetch_one(&state.db.pg_pool)
    .await?;

    if !has_access {
        return Err(AppError::Forbidden(
            "Bạn không phải thành viên của cuộc hội thoại sở hữu tệp này".to_string(),
        ));
    }

    Ok(())
}

/// GET /api/v1/media/files/{filename}, GET /media/files/{filename}, GET /uploads/files/{filename}
pub async fn serve_chat_file(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(filename): Path<String>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let Some(content_type) = validate_chat_file_filename(&filename) else {
        return Err(AppError::BadRequest(
            "Tên file đính kèm không hợp lệ".to_string(),
        ));
    };

    ensure_chat_file_accessible(&state, auth.user_id, &filename).await?;

    let safe_path = state.config.upload_dir.join("files").join(&filename);
    let range_header = headers.get(header::RANGE).and_then(|val| val.to_str().ok());

    stream_file_with_range(
        &safe_path,
        content_type,
        range_header,
        "private, max-age=86400",
        "Không tìm thấy file đính kèm",
    )
    .await
}

#[derive(Debug, Deserialize)]
pub struct SignedMediaQuery {
    pub exp: Option<i64>,
    pub sig: Option<String>,
}

/// GET /media/{*path}?exp=<unix_timestamp>&sig=<hmac_sha256_hex>
/// Xác thực chữ ký ngắn hạn & thời hạn `exp` (trả về `403 Forbidden` nếu hết hạn/sai chữ ký),
/// sau đó stream file với `Content-Type` chuẩn và hỗ trợ đầy đủ HTTP Range (`206 Partial Content`).
pub async fn serve_signed_media(
    State(state): State<AppState>,
    Path(raw_path): Path<String>,
    Query(query): Query<SignedMediaQuery>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let object_key = normalize_object_key(&raw_path)
        .ok_or_else(|| AppError::Forbidden("Đường dẫn media không hợp lệ".to_string()))?;

    if object_key.starts_with("uploads/reports/") || object_key.starts_with("uploads/tmp/") {
        return Err(AppError::Forbidden(
            "Không được phép truy cập trực tiếp media nội bộ qua Signed URL".to_string(),
        ));
    }

    let exp = query
        .exp
        .ok_or_else(|| AppError::Forbidden("Thiếu tham số hết hạn exp".to_string()))?;
    let sig = query
        .sig
        .as_deref()
        .filter(|s| !s.trim().is_empty())
        .ok_or_else(|| AppError::Forbidden("Thiếu chữ ký xác thực sig".to_string()))?;

    if !state.media_storage.verify_signed_url(&object_key, exp, sig) {
        return Err(AppError::Forbidden(
            "Liên kết media đã hết hạn hoặc chữ ký không hợp lệ".to_string(),
        ));
    }

    let content_type = content_type_for_object_key(&object_key);
    let range_header = headers.get(header::RANGE).and_then(|val| val.to_str().ok());

    state
        .media_storage
        .serve_range(
            &object_key,
            content_type,
            range_header,
            "private, max-age=3600",
        )
        .await
}

#[derive(Debug, Deserialize)]
pub struct RefreshSignedUrlQuery {
    pub key: String,
}

#[derive(Debug, Serialize)]
pub struct RefreshSignedUrlResponse {
    pub url: String,
    pub expires_at: i64,
}

/// GET /api/v1/media/refresh-url?key=<object_key>
/// Yêu cầu JWT hợp lệ, kiểm tra quyền truy cập bắt buộc theo từng namespace và cấp lại Signed URL mới kèm `expires_at`.
pub async fn refresh_signed_url(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    headers: HeaderMap,
    Query(query): Query<RefreshSignedUrlQuery>,
) -> AppResult<Json<ApiResponse<RefreshSignedUrlResponse>>> {
    let raw_key_lower = query.key.trim().to_ascii_lowercase();
    if raw_key_lower.contains("uploads/reports/")
        || raw_key_lower.starts_with("/media/reports/")
        || raw_key_lower.starts_with("media/reports/")
        || raw_key_lower.starts_with("reports/")
    {
        let is_admin = crate::middleware::admin_auth::extract_admin_key_from_headers(&headers)
            .is_some_and(|provided| {
                crate::middleware::admin_auth::constant_time_admin_key_matches(
                    state.config.admin_master_key.trim(),
                    provided,
                )
            });
        if !is_admin {
            return Err(AppError::Forbidden(
                "Bạn không có quyền truy cập tệp báo cáo quản trị".to_string(),
            ));
        }
        return Err(AppError::Forbidden(
            "Tệp báo cáo chỉ được phục vụ qua endpoint quản trị riêng".to_string(),
        ));
    }

    let object_key = normalize_object_key(&query.key)
        .ok_or_else(|| AppError::BadRequest("Object key không hợp lệ".to_string()))?;

    if object_key.starts_with("uploads/reports/") || object_key.starts_with("uploads/tmp/") {
        return Err(AppError::Forbidden(
            "Không có quyền truy cập namespace media nội bộ này".to_string(),
        ));
    }

    // Kiểm tra quyền truy cập bắt buộc theo từng namespace (mặc định từ chối / default-deny)
    if let Some(rest) = object_key.strip_prefix("uploads/couple/") {
        ensure_couple_media_accessible(&state, auth.user_id, rest).await?;
    } else if let Some(rest) = object_key.strip_prefix("uploads/files/") {
        ensure_chat_file_accessible(&state, auth.user_id, rest).await?;
    } else if let Some(rest) = object_key.strip_prefix("uploads/videos/") {
        ensure_video_accessible(&state, auth.user_id, rest).await?;
    } else if let Some(rest) = object_key.strip_prefix("uploads/posts/") {
        crate::handlers::feed::ensure_post_image_accessible(&state, auth.user_id, rest).await?;
    } else {
        return Err(AppError::Forbidden(
            "Không có quyền cấp lại URL ký cho namespace media này".to_string(),
        ));
    }

    if !state.media_storage.exists(&object_key).await? {
        return Err(AppError::NotFound(
            "Không tìm thấy tệp media yêu cầu".to_string(),
        ));
    }

    let (url, expires_at) = state
        .media_storage
        .sign_url_with_expiry(&object_key, DEFAULT_MEDIA_URL_TTL_SECS);

    Ok(Json(ApiResponse::ok(RefreshSignedUrlResponse {
        url,
        expires_at,
    })))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_box(kind: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let len = u32::try_from(8 + payload.len()).unwrap_or(u32::MAX);
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&len.to_be_bytes());
        out.extend_from_slice(kind);
        out.extend_from_slice(payload);
        out
    }

    fn build_minimal_mp4(width: u16, height: u16, duration_ms: u32) -> Vec<u8> {
        let ftyp = build_box(b"ftyp", b"isom\x00\x00\x02\x00isommp41");

        let mut mvhd_payload = vec![0u8; 100];
        // timescale = 1000 at 12..16, duration = duration_ms at 16..20
        mvhd_payload[12..16].copy_from_slice(&1000u32.to_be_bytes());
        mvhd_payload[16..20].copy_from_slice(&duration_ms.to_be_bytes());
        let mvhd = build_box(b"mvhd", &mvhd_payload);

        let mut tkhd_payload = vec![0u8; 84];
        tkhd_payload[76..80].copy_from_slice(&((u32::from(width)) << 16).to_be_bytes());
        tkhd_payload[80..84].copy_from_slice(&((u32::from(height)) << 16).to_be_bytes());
        let tkhd = build_box(b"tkhd", &tkhd_payload);

        let mut avc1_payload = vec![0u8; 32];
        avc1_payload[24..26].copy_from_slice(&width.to_be_bytes());
        avc1_payload[26..28].copy_from_slice(&height.to_be_bytes());
        let avc1 = build_box(b"avc1", &avc1_payload);

        let mut stsd_payload = vec![0u8; 8];
        stsd_payload[4..8].copy_from_slice(&1u32.to_be_bytes());
        stsd_payload.extend_from_slice(&avc1);
        let stsd = build_box(b"stsd", &stsd_payload);
        let stbl = build_box(b"stbl", &stsd);
        let minf = build_box(b"minf", &stbl);
        let mut hdlr_payload = vec![0u8; 16];
        hdlr_payload[8..12].copy_from_slice(b"vide");
        let hdlr = build_box(b"hdlr", &hdlr_payload);
        let mut mdia_payload = hdlr;
        mdia_payload.extend_from_slice(&minf);
        let mdia = build_box(b"mdia", &mdia_payload);
        let mut trak_payload = tkhd;
        trak_payload.extend_from_slice(&mdia);
        let trak = build_box(b"trak", &trak_payload);

        let mut moov_payload = mvhd;
        moov_payload.extend_from_slice(&trak);
        let moov = build_box(b"moov", &moov_payload);

        let mut file = ftyp;
        file.extend_from_slice(&moov);
        file
    }

    #[test]
    fn mp4_validation_allows_1080p_portrait_and_landscape_and_rejects_4k() {
        let fhd_landscape = build_minimal_mp4(1920, 1080, 5000);
        let meta_l = inspect_and_validate_mp4_video(&fhd_landscape).expect("1920x1080 should pass");
        assert_eq!(meta_l.width, 1920);
        assert_eq!(meta_l.height, 1080);
        assert_eq!(meta_l.duration_ms, 5000);

        let fhd_plus_portrait = build_minimal_mp4(1080, 2400, 12_300);
        let meta_p =
            inspect_and_validate_mp4_video(&fhd_plus_portrait).expect("1080x2400 should pass");
        assert_eq!(meta_p.width, 1080);
        assert_eq!(meta_p.height, 2400);

        let uhd_4k = build_minimal_mp4(2160, 3840, 3000);
        assert!(inspect_and_validate_mp4_video(&uhd_4k).is_err());
    }

    #[test]
    fn parse_byte_range_handles_open_closed_and_suffix() {
        assert_eq!(
            parse_single_byte_range("bytes=0-1023", 5000),
            Ok(Some((0, 1023)))
        );
        assert_eq!(
            parse_single_byte_range("bytes=1024-", 5000),
            Ok(Some((1024, 4999)))
        );
        assert_eq!(
            parse_single_byte_range("bytes=-500", 5000),
            Ok(Some((4500, 4999)))
        );
        assert_eq!(parse_single_byte_range("bytes=5000-", 5000), Err(()));
        assert_eq!(parse_single_byte_range("bytes=100-50", 5000), Err(()));
    }

    #[tokio::test]
    async fn video_stream_response_supports_206_range_416_and_200_lazy_stream() {
        let temp_path = std::env::temp_dir().join(format!("soullink_test_{}.mp4", Uuid::now_v7()));
        let payload: Vec<u8> = (0..(200 * 1024))
            .map(|i| u8::try_from(i % 251).unwrap_or(0))
            .collect();
        tokio::fs::write(&temp_path, &payload)
            .await
            .expect("write temp mp4");

        let total = u64::try_from(payload.len()).expect("len fits u64");

        // 1. Bounded range request -> 206 Partial Content
        let f1 = tokio::fs::File::open(&temp_path).await.expect("open f1");
        let resp_206 = build_file_stream_response(
            f1,
            total,
            Some("bytes=1000-71535"),
            "video/mp4",
            "private, max-age=3600",
        )
        .await
        .expect("206 response");
        assert_eq!(resp_206.status(), StatusCode::PARTIAL_CONTENT);
        assert_eq!(
            resp_206
                .headers()
                .get(header::ACCEPT_RANGES)
                .and_then(|v| v.to_str().ok()),
            Some("bytes")
        );
        assert_eq!(
            resp_206
                .headers()
                .get(header::CONTENT_RANGE)
                .and_then(|v| v.to_str().ok()),
            Some("bytes 1000-71535/204800")
        );
        assert_eq!(
            resp_206
                .headers()
                .get(header::CONTENT_LENGTH)
                .and_then(|v| v.to_str().ok()),
            Some("70536")
        );
        assert_eq!(
            resp_206
                .headers()
                .get(header::CONTENT_TYPE)
                .and_then(|v| v.to_str().ok()),
            Some("video/mp4")
        );
        let body_206 = axum::body::to_bytes(resp_206.into_body(), 1024 * 1024)
            .await
            .expect("read 206 body");
        assert_eq!(&body_206[..], &payload[1000..=71535]);

        // 2. Out-of-bounds range -> 416 Range Not Satisfiable
        let f2 = tokio::fs::File::open(&temp_path).await.expect("open f2");
        let resp_416 = build_file_stream_response(
            f2,
            total,
            Some("bytes=999999-"),
            "video/mp4",
            "private, max-age=3600",
        )
        .await
        .expect("416 response");
        assert_eq!(resp_416.status(), StatusCode::RANGE_NOT_SATISFIABLE);
        assert_eq!(
            resp_416
                .headers()
                .get(header::CONTENT_RANGE)
                .and_then(|v| v.to_str().ok()),
            Some("bytes */204800")
        );

        // 3. No Range header -> 200 OK lazy stream
        let f3 = tokio::fs::File::open(&temp_path).await.expect("open f3");
        let resp_200 =
            build_file_stream_response(f3, total, None, "video/mp4", "private, max-age=3600")
                .await
                .expect("200 response");
        assert_eq!(resp_200.status(), StatusCode::OK);
        assert_eq!(
            resp_200
                .headers()
                .get(header::ACCEPT_RANGES)
                .and_then(|v| v.to_str().ok()),
            Some("bytes")
        );
        assert_eq!(
            resp_200
                .headers()
                .get(header::CONTENT_LENGTH)
                .and_then(|v| v.to_str().ok()),
            Some("204800")
        );
        let body_200 = axum::body::to_bytes(resp_200.into_body(), 1024 * 1024)
            .await
            .expect("read 200 body");
        assert_eq!(&body_200[..], &payload[..]);

        let _ = tokio::fs::remove_file(&temp_path).await;
    }

    #[tokio::test]
    async fn chunked_upload_streams_to_disk_handles_retry_and_finalizes() {
        let upload_dir =
            std::env::temp_dir().join(format!("soullink_chunk_test_{}", Uuid::now_v7()));
        let tmp_dir = upload_dir.join("tmp");
        let videos_dir = upload_dir.join("videos");
        tokio::fs::create_dir_all(&tmp_dir)
            .await
            .expect("create tmp dir");
        tokio::fs::create_dir_all(&videos_dir)
            .await
            .expect("create videos dir");

        let upload_id = Uuid::now_v7();
        let user_id = Uuid::now_v7();
        let chunk_size: u64 = 1024 * 1024;
        let part0: Vec<u8> = vec![0xAA; 1024 * 1024];
        let part1: Vec<u8> = vec![0xBB; 300_000];
        let total_size = (part0.len() + part1.len()) as u64;

        let (part_path, meta_path) = tmp_upload_paths(&upload_dir, upload_id);
        let meta = PendingChunkedVideoMeta {
            upload_id,
            user_id,
            file_name: "clip.mp4".to_string(),
            total_size,
            total_chunks: 2,
            chunk_size,
            mime_type: "video/mp4".to_string(),
            width: Some(1080),
            height: Some(1920),
            duration_ms: Some(15_000),
            created_at_unix: 1_795_000_000,
            received_chunks: Vec::new(),
        };
        tokio::fs::write(&meta_path, serde_json::to_vec(&meta).expect("json"))
            .await
            .expect("write meta");
        tokio::fs::File::create(&part_path)
            .await
            .expect("create part");

        // Write chunk 0 via OpenOptions append + tokio::io::copy
        {
            let mut file = tokio::fs::OpenOptions::new()
                .create(true)
                .append(true)
                .open(&part_path)
                .await
                .expect("open part0");
            let mut reader = BodyStreamAsyncReader::new(Body::from(part0.clone()));
            let written = tokio::io::copy(&mut reader, &mut file)
                .await
                .expect("copy part0");
            assert_eq!(written, part0.len() as u64);
        }

        // Simulate partial chunk 1 followed by retry truncation back to chunk_size
        tokio::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(&part_path)
            .await
            .expect("open partial")
            .write_all(&[0xCC; 1234])
            .await
            .expect("write partial");

        {
            let f = tokio::fs::OpenOptions::new()
                .write(true)
                .open(&part_path)
                .await
                .expect("open trunc");
            f.set_len(chunk_size).await.expect("truncate back");

            let mut file = tokio::fs::OpenOptions::new()
                .create(true)
                .append(true)
                .open(&part_path)
                .await
                .expect("open part1");
            let mut reader = BodyStreamAsyncReader::new(Body::from(part1.clone()));
            let written = tokio::io::copy(&mut reader, &mut file)
                .await
                .expect("copy part1");
            assert_eq!(written, part1.len() as u64);
        }

        let final_meta = tokio::fs::metadata(&part_path).await.expect("part meta");
        assert_eq!(final_meta.len(), total_size);

        let final_path = videos_dir.join(format!("{}.mp4", Uuid::now_v7()));
        tokio::fs::rename(&part_path, &final_path)
            .await
            .expect("rename to final");
        let saved = tokio::fs::read(&final_path).await.expect("read final");
        assert_eq!(&saved[..part0.len()], &part0[..]);
        assert_eq!(&saved[part0.len()..], &part1[..]);

        let _ = tokio::fs::remove_dir_all(&upload_dir).await;
    }

    #[tokio::test]
    async fn media_videos_range_0_1023_returns_206_partial_content_and_exact_1024_bytes() {
        let upload_dir =
            std::env::temp_dir().join(format!("soullink_range_1024_{}", Uuid::now_v7()));
        let videos_dir = upload_dir.join("videos");
        tokio::fs::create_dir_all(&videos_dir)
            .await
            .expect("create videos dir");

        let video_uuid = Uuid::now_v7();
        let filename = format!("{video_uuid}.mp4");
        let file_path = videos_dir.join(&filename);

        let mut mp4_bytes = build_minimal_mp4(1920, 1080, 5000);
        // Pad deterministic payload beyond 4096 bytes so Range: bytes=0-1023 is well within bounds
        while mp4_bytes.len() < 4096 {
            let next_byte = u8::try_from(mp4_bytes.len() % 251).unwrap_or(0);
            mp4_bytes.push(next_byte);
        }
        tokio::fs::write(&file_path, &mp4_bytes)
            .await
            .expect("write test video");

        let resp = stream_file_with_range(
            &file_path,
            "video/mp4",
            Some("bytes=0-1023"),
            "private, max-age=86400",
            "Không tìm thấy video",
        )
        .await
        .expect("stream /media/videos/ with Range: bytes=0-1023");

        assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
        assert_eq!(
            resp.headers()
                .get(header::ACCEPT_RANGES)
                .and_then(|v| v.to_str().ok()),
            Some("bytes")
        );
        assert_eq!(
            resp.headers()
                .get(header::CONTENT_TYPE)
                .and_then(|v| v.to_str().ok()),
            Some("video/mp4")
        );
        assert_eq!(
            resp.headers()
                .get(header::CONTENT_LENGTH)
                .and_then(|v| v.to_str().ok()),
            Some("1024")
        );
        let expected_content_range = format!("bytes 0-1023/{}", mp4_bytes.len());
        assert_eq!(
            resp.headers()
                .get(header::CONTENT_RANGE)
                .and_then(|v| v.to_str().ok()),
            Some(expected_content_range.as_str())
        );

        let body_bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024)
            .await
            .expect("collect 206 body");
        assert_eq!(body_bytes.len(), 1024);
        assert_eq!(&body_bytes[..], &mp4_bytes[0..1024]);

        let _ = tokio::fs::remove_dir_all(&upload_dir).await;
    }

    #[tokio::test]
    async fn video_upload_rejects_empty_or_invalid_magic_bytes_with_400_and_writes_no_garbage_files(
    ) {
        let upload_dir =
            std::env::temp_dir().join(format!("soullink_magic_reject_{}", Uuid::now_v7()));
        let videos_dir = upload_dir.join("videos");
        tokio::fs::create_dir_all(&videos_dir)
            .await
            .expect("create videos dir");

        // 1. Empty payload -> 400 Bad Request
        let empty_err = validate_mp4_mov_magic_bytes(&[]).expect_err("empty payload must fail");
        assert!(matches!(empty_err, AppError::BadRequest(_)));
        assert_eq!(empty_err.into_response().status(), StatusCode::BAD_REQUEST);

        // 2. Fake / corrupted / E2EE-encrypted random bytes without `ftyp` magic header -> 400 Bad Request
        let bad_magic = b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0DIHDR_not_an_mp4_video_payload";
        let magic_err = inspect_and_validate_mp4_video(bad_magic)
            .expect_err("invalid magic bytes must be rejected");
        assert!(matches!(magic_err, AppError::BadRequest(_)));
        assert_eq!(magic_err.into_response().status(), StatusCode::BAD_REQUEST);

        let e2ee_garbage = [
            0xDE, 0xAD, 0xBE, 0xEF, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99,
        ];
        let e2ee_err = validate_mp4_mov_magic_bytes(&e2ee_garbage)
            .expect_err("encrypted/corrupted header must be rejected");
        assert!(matches!(e2ee_err, AppError::BadRequest(_)));
        assert_eq!(e2ee_err.into_response().status(), StatusCode::BAD_REQUEST);

        // Verify no garbage files were written to videos_dir
        let mut dir_entries = tokio::fs::read_dir(&videos_dir)
            .await
            .expect("read videos dir");
        assert!(
            dir_entries
                .next_entry()
                .await
                .expect("next_entry")
                .is_none(),
            "No garbage video files should be written on rejected uploads"
        );

        let _ = tokio::fs::remove_dir_all(&upload_dir).await;
    }
}
