use std::collections::HashSet;
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;

use obfstr::obfstr;
use sha2::{Digest, Sha256};
use shared_types::{
    UploadedMediaResponse, VideoUploadCompleteResponse, VideoUploadInitRequest,
    VideoUploadInitResponse, VideoUploadStatusRequest, VideoUploadStatusResponse,
};
use tokio::io::AsyncReadExt;

use crate::error::SoulLinkError;
use crate::network::client::CoreHttpContext;
use crate::storage::media_cache;
use crate::storage::settings_repo::PendingVideoUploadRow;
use crate::{UploadedVideoRecord, VideoUploadProgressListener};

pub const DEFAULT_CHUNK_SIZE_BYTES: u64 = 1024 * 1024; // 1 MB
pub const MAX_VIDEO_BYTES: u64 = 4 * 1024 * 1024 * 1024; // 4 GB

/// Magic prefix (4 bytes) đồng bộ với `backend-rust` để nhận diện video đã ngụy trang `.bin`.
pub const DOZ_MASK_PREFIX: &[u8; 4] = b"DOZ1";

/// Khóa XOR cố định 64 bytes đồng bộ với `backend-rust`.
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

/// Ngụy trang file video `.mp4` (H.265/HEVC) sang định dạng `.bin` trước khi upload:
/// - Ghi 4 byte `DOZ1` vào đầu `output_path`.
/// - XOR 64 byte đầu tiên của video gốc với `DOZ_XOR_KEY`.
/// - Stream phần dữ liệu còn lại bằng `BufReader` / `BufWriter` để tối ưu RAM.
#[uniffi::export]
pub fn mask_video_file(input_path: String, output_path: String) -> Result<(), SoulLinkError> {
    let trimmed_input = input_path.trim();
    let trimmed_output = output_path.trim();
    if trimmed_input.is_empty() || trimmed_output.is_empty() {
        return Err(SoulLinkError::InvalidInput {
            reason: "input_path và output_path không được để trống".to_string(),
        });
    }
    let in_path = Path::new(trimmed_input);
    let out_path = Path::new(trimmed_output);
    let same_literal = in_path == out_path;
    let same_canonical = match (std::fs::canonicalize(in_path), std::fs::canonicalize(out_path)) {
        (Ok(a), Ok(b)) => a == b,
        _ => false,
    };
    if same_literal || same_canonical {
        return Err(SoulLinkError::InvalidInput {
            reason: "input_path và output_path không được trùng nhau".to_string(),
        });
    }

    let src_file = std::fs::File::open(&input_path).map_err(|err| SoulLinkError::Storage {
        reason: format!("Không thể mở file video đầu vào '{input_path}': {err}"),
    })?;
    let mut reader = BufReader::with_capacity(64 * 1024, src_file);

    let mut head = [0u8; 64];
    let mut head_len = 0usize;
    while head_len < head.len() {
        let n = reader
            .read(&mut head[head_len..])
            .map_err(|err| SoulLinkError::Storage {
                reason: format!("Lỗi đọc header video '{input_path}': {err}"),
            })?;
        if n == 0 {
            break;
        }
        head_len += n;
    }

    if head_len == 0 {
        return Err(SoulLinkError::InvalidInput {
            reason: "File video đầu vào bị trống".to_string(),
        });
    }

    for (byte, key) in head[..head_len].iter_mut().zip(DOZ_XOR_KEY.iter()) {
        *byte ^= *key;
    }

    let out_file = std::fs::File::create(&output_path).map_err(|err| SoulLinkError::Storage {
        reason: format!("Không thể tạo file ngụy trang '{output_path}': {err}"),
    })?;
    let mut writer = BufWriter::with_capacity(64 * 1024, out_file);

    writer
        .write_all(DOZ_MASK_PREFIX)
        .and_then(|_| writer.write_all(&head[..head_len]))
        .and_then(|_| std::io::copy(&mut reader, &mut writer).map(|_| ()))
        .and_then(|_| writer.flush())
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Lỗi ghi file ngụy trang '{output_path}': {err}"),
        })?;

    Ok(())
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct VideoStreamChunkData {
    pub bytes: Vec<u8>,
    pub error_message: Option<String>,
}

/// Callback interface tối giản cho phép Android ContentResolver đọc đúng mảnh 2MB tại `offset`
/// mà không bao giờ nạp toàn bộ video vào RAM JVM.
#[uniffi::export(callback_interface)]
pub trait VideoChunkStreamReader: Send + Sync {
    fn read_chunk(&self, offset: u64, max_bytes: u32) -> VideoStreamChunkData;
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct VideoChunkPlan {
    pub total_size: u64,
    pub chunk_size: u64,
    pub total_chunks: u32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct VideoChunkStepMeta {
    pub chunk_index: u32,
    pub total_chunks: u32,
    pub byte_offset: u64,
    pub byte_len: u32,
    pub sha256_hex: String,
    pub uploaded_bytes: u64,
    pub total_bytes: u64,
    pub progress_fraction: f32,
}

pub fn compute_chunk_sha256_hex(chunk: &[u8]) -> String {
    hex::encode(Sha256::digest(chunk))
}

pub fn plan_video_chunks(
    total_size: u64,
    preferred_chunk_size: u64,
) -> Result<VideoChunkPlan, SoulLinkError> {
    if total_size == 0 || total_size > MAX_VIDEO_BYTES {
        return Err(SoulLinkError::InvalidInput {
            reason: "Dung lượng video phải lớn hơn 0 và tối đa 4 GB".to_string(),
        });
    }
    let chunk_size = if preferred_chunk_size == 0 || preferred_chunk_size > 5 * 1024 * 1024 {
        DEFAULT_CHUNK_SIZE_BYTES
    } else {
        preferred_chunk_size
    };
    let total_chunks = u32::try_from(total_size.div_ceil(chunk_size)).map_err(|_| {
        SoulLinkError::InvalidInput {
            reason: "Kích thước video quá lớn để chia chunk".to_string(),
        }
    })?;
    Ok(VideoChunkPlan {
        total_size,
        chunk_size,
        total_chunks,
    })
}

pub fn build_chunk_step_meta(
    chunk_index: u32,
    total_chunks: u32,
    byte_offset: u64,
    chunk_bytes: &[u8],
    uploaded_bytes: u64,
    total_bytes: u64,
) -> VideoChunkStepMeta {
    let progress_fraction = if total_bytes == 0 {
        0.0
    } else {
        (uploaded_bytes as f64 / total_bytes as f64).clamp(0.0, 1.0) as f32
    };
    VideoChunkStepMeta {
        chunk_index,
        total_chunks,
        byte_offset,
        byte_len: chunk_bytes.len() as u32,
        sha256_hex: compute_chunk_sha256_hex(chunk_bytes),
        uploaded_bytes,
        total_bytes,
        progress_fraction,
    }
}

async fn init_or_resume_upload_session(
    ctx: &CoreHttpContext,
    resume_key: &str,
    file_name: &str,
    total_size: u64,
    width: u32,
    height: u32,
    duration_ms: u64,
) -> Result<(String, u64, u32, HashSet<u32>), SoulLinkError> {
    let initial_plan = plan_video_chunks(total_size, DEFAULT_CHUNK_SIZE_BYTES)?;

    if !resume_key.trim().is_empty()
        && let Ok(Some(saved)) = ctx.local_cache.get_pending_video_upload(resume_key)
        && saved.total_size == total_size
        && saved.total_chunks > 0
    {
        let status_path = obfstr!("/api/v1/media/video/status").to_string();
        let req = VideoUploadStatusRequest {
            upload_id: saved.upload_id.clone(),
        };
        if let Ok(server_status) = ctx
            .authenticated_request::<VideoUploadStatusRequest, VideoUploadStatusResponse>(
                reqwest::Method::POST,
                &status_path,
                Some(&req),
            )
            .await
            && server_status.total_size == total_size
            && (1..=5 * 1024 * 1024).contains(&server_status.chunk_size)
            && u32::try_from(total_size.div_ceil(server_status.chunk_size)).ok()
                == Some(server_status.total_chunks)
        {
            let mut uploaded_set: HashSet<u32> = saved.uploaded_chunks.into_iter().collect();
            uploaded_set.extend(server_status.uploaded_chunks);
            return Ok((
                server_status.upload_id,
                server_status.chunk_size,
                server_status.total_chunks,
                uploaded_set,
            ));
        }
        let _ = ctx.local_cache.remove_pending_video_upload(resume_key);
    }

    let init_path = obfstr!("/api/v1/media/video/init").to_string();
    let clean_name = if file_name.trim().is_empty() {
        "video.mp4".to_string()
    } else {
        file_name.trim().to_string()
    };
    let init_req = VideoUploadInitRequest {
        file_name: clean_name,
        total_size,
        total_chunks: initial_plan.total_chunks,
        mime_type: "video/mp4".to_string(),
        width: (width > 0).then_some(width),
        height: (height > 0).then_some(height),
        duration_ms: (duration_ms > 0).then_some(duration_ms),
        chunk_size: Some(DEFAULT_CHUNK_SIZE_BYTES),
    };

    let init_res: VideoUploadInitResponse = ctx
        .authenticated_request(reqwest::Method::POST, &init_path, Some(&init_req))
        .await?;

    let resolved_chunk_size = if init_res.chunk_size > 0 && init_res.chunk_size <= 5 * 1024 * 1024 {
        init_res.chunk_size
    } else {
        DEFAULT_CHUNK_SIZE_BYTES
    };
    let resolved_plan = plan_video_chunks(total_size, resolved_chunk_size)?;

    if !resume_key.trim().is_empty() {
        let _ = ctx.local_cache.upsert_pending_video_upload(&PendingVideoUploadRow {
            resume_key: resume_key.to_string(),
            upload_id: init_res.upload_id.clone(),
            total_size,
            chunk_size: resolved_plan.chunk_size,
            total_chunks: resolved_plan.total_chunks,
            uploaded_chunks: Vec::new(),
        });
    }

    Ok((
        init_res.upload_id,
        resolved_plan.chunk_size,
        resolved_plan.total_chunks,
        HashSet::new(),
    ))
}

#[allow(clippy::too_many_arguments)]
pub async fn complete_video_upload(
    ctx: &CoreHttpContext,
    media_cache_dir: &Path,
    disk_cache_key: &[u8; 32],
    resume_key: &str,
    upload_id: &str,
    thumbnail_bytes: Vec<u8>,
    width: u32,
    height: u32,
    duration_ms: u64,
) -> Result<UploadedVideoRecord, SoulLinkError> {
    let complete_prefix = obfstr!("/api/v1/media/video/complete/").to_string();
    let complete_path = format!("{complete_prefix}{upload_id}");
    let complete_res: VideoUploadCompleteResponse = ctx
        .authenticated_binary_post(&complete_path, "application/json", Vec::new())
        .await?;

    let thumb_media_id = format!("vthumb-{}", complete_res.video_id);
    let mut uploaded_thumb_url: Option<String> = None;

    if !thumbnail_bytes.is_empty() {
        let cache_dir: PathBuf = media_cache_dir.to_path_buf();
        let key = *disk_cache_key;
        let media_id_clone = thumb_media_id.clone();
        let raw_thumb = thumbnail_bytes;
        let thumb_webp = tokio::task::spawn_blocking(move || {
            media_cache::cache_video_thumbnail_and_return_webp(
                &cache_dir,
                &key,
                &media_id_clone,
                &raw_thumb,
            )
            .map(|(_, webp)| webp)
        })
        .await
        .ok()
        .and_then(Result::ok);

        if let Some(compressed_thumb) = thumb_webp {
            let img_upload_path = obfstr!("/api/v1/posts/upload-image").to_string();
            if let Ok(resp) = ctx
                .authenticated_binary_post::<UploadedMediaResponse>(
                    &img_upload_path,
                    "image/webp",
                    compressed_thumb,
                )
                .await
            {
                uploaded_thumb_url = Some(resp.image_url);
            }
        }
    }

    if !resume_key.trim().is_empty() {
        let _ = ctx.local_cache.remove_pending_video_upload(resume_key);
    }

    let resolved_video_url = if complete_res.url.trim().is_empty() {
        complete_res.video_url
    } else {
        complete_res.url
    };

    Ok(UploadedVideoRecord {
        video_id: complete_res.video_id,
        video_url: resolved_video_url,
        thumbnail_media_id: thumb_media_id,
        thumbnail_url: uploaded_thumb_url,
        width: if complete_res.width > 0 {
            complete_res.width
        } else {
            width
        },
        height: if complete_res.height > 0 {
            complete_res.height
        } else {
            height
        },
        duration_ms: if complete_res.duration_ms > 0 {
            complete_res.duration_ms
        } else {
            duration_ms
        },
        size_bytes: complete_res.size_bytes,
    })
}

fn persist_uploaded_chunk_progress(
    ctx: &CoreHttpContext,
    resume_key: &str,
    upload_id: &str,
    total_size: u64,
    chunk_size: u64,
    total_chunks: u32,
    uploaded_set: &HashSet<u32>,
) {
    if resume_key.trim().is_empty() {
        return;
    }
    let mut chunks: Vec<u32> = uploaded_set.iter().copied().collect();
    chunks.sort_unstable();
    let _ = ctx.local_cache.upsert_pending_video_upload(&PendingVideoUploadRow {
        resume_key: resume_key.to_string(),
        upload_id: upload_id.to_string(),
        total_size,
        chunk_size,
        total_chunks,
        uploaded_chunks: chunks,
    });
}

/// Upload file video từ đường dẫn đĩa Android theo từng chunk 2MB + tính hash SHA-256 + tự resume qua SQLite WAL.
#[allow(clippy::too_many_arguments)]
pub async fn upload_video_file_chunked(
    ctx: &CoreHttpContext,
    media_cache_dir: &Path,
    disk_cache_key: &[u8; 32],
    file_path: String,
    thumbnail_bytes: Vec<u8>,
    width: u32,
    height: u32,
    duration_ms: u64,
    progress_listener: Option<&dyn VideoUploadProgressListener>,
) -> Result<UploadedVideoRecord, SoulLinkError> {
    let path_owned = file_path.trim().to_string();
    let mut file = tokio::fs::File::open(&path_owned)
        .await
        .map_err(|err| SoulLinkError::Storage {
            reason: format!("Không thể mở file video đã nén: {err}"),
        })?;
    let file_meta = file.metadata().await.map_err(|err| SoulLinkError::Storage {
        reason: format!("Không thể đọc thông tin file video: {err}"),
    })?;
    let total_size = file_meta.len();
    plan_video_chunks(total_size, DEFAULT_CHUNK_SIZE_BYTES)?;

    let file_name = Path::new(&path_owned)
        .file_name()
        .and_then(|n| n.to_str())
        .filter(|n| !n.trim().is_empty())
        .unwrap_or("video.mp4")
        .to_string();

    let resume_key = format!("file:{path_owned}:{total_size}");
    let (upload_id, chunk_size_u64, total_chunks, mut uploaded_set) =
        init_or_resume_upload_session(
            ctx,
            &resume_key,
            &file_name,
            total_size,
            width,
            height,
            duration_ms,
        )
        .await?;

    let chunk_size = usize::try_from(chunk_size_u64).unwrap_or(DEFAULT_CHUNK_SIZE_BYTES as usize);
    let mut buf = vec![0u8; chunk_size];
    let mut uploaded_bytes: u64 = 0;

    if let Some(cb) = progress_listener {
        cb.on_progress(0, total_size, 0, total_chunks);
    }

    for chunk_index in 0..total_chunks {
        let mut filled = 0usize;
        while filled < chunk_size {
            let n = file
                .read(&mut buf[filled..])
                .await
                .map_err(|err| SoulLinkError::Storage {
                    reason: format!("Lỗi đọc file video tại chunk {chunk_index}: {err}"),
                })?;
            if n == 0 {
                break;
            }
            filled += n;
        }
        if filled == 0 {
            return Err(SoulLinkError::Storage {
                reason: format!(
                    "Đọc thiếu dữ liệu file tại chunk {chunk_index}/{total_chunks} (đã đọc {uploaded_bytes}/{total_size})"
                ),
            });
        }

        let offset = u64::from(chunk_index)
            .checked_mul(chunk_size_u64)
            .ok_or_else(|| SoulLinkError::InvalidInput {
                reason: "Tràn số khi tính offset chunk video".to_string(),
            })?;
        if !uploaded_set.contains(&chunk_index) {
            let meta = build_chunk_step_meta(
                chunk_index,
                total_chunks,
                offset,
                &buf[..filled],
                uploaded_bytes + filled as u64,
                total_size,
            );
            tracing::debug!(
                upload_id = %upload_id,
                chunk = chunk_index,
                sha256 = %meta.sha256_hex,
                len = meta.byte_len,
                "Uploading 2MB video chunk"
            );
            ctx.send_signed_video_chunk(&upload_id, chunk_index, total_chunks, &buf[..filled])
                .await?;
            uploaded_set.insert(chunk_index);
            persist_uploaded_chunk_progress(
                ctx,
                &resume_key,
                &upload_id,
                total_size,
                chunk_size_u64,
                total_chunks,
                &uploaded_set,
            );
        }

        uploaded_bytes += filled as u64;
        if let Some(cb) = progress_listener {
            cb.on_progress(uploaded_bytes, total_size, chunk_index + 1, total_chunks);
        }
    }

    complete_video_upload(
        ctx,
        media_cache_dir,
        disk_cache_key,
        &resume_key,
        &upload_id,
        thumbnail_bytes,
        width,
        height,
        duration_ms,
    )
    .await
}

/// Upload video trực tiếp từ `content://` stream của Android bằng callback `VideoChunkStreamReader`,
/// Rust tự tính offset, hash SHA-256, resume qua SQLite và báo tiến độ qua `VideoUploadProgressListener`.
#[allow(clippy::too_many_arguments)]
pub async fn upload_video_from_stream_chunked(
    ctx: &CoreHttpContext,
    media_cache_dir: &Path,
    disk_cache_key: &[u8; 32],
    resume_key: String,
    file_name: String,
    total_size: u64,
    thumbnail_bytes: Vec<u8>,
    width: u32,
    height: u32,
    duration_ms: u64,
    stream_reader: Arc<dyn VideoChunkStreamReader>,
    progress_listener: Option<&dyn VideoUploadProgressListener>,
) -> Result<UploadedVideoRecord, SoulLinkError> {
    plan_video_chunks(total_size, DEFAULT_CHUNK_SIZE_BYTES)?;

    let (upload_id, chunk_size_u64, total_chunks, mut uploaded_set) =
        init_or_resume_upload_session(
            ctx,
            &resume_key,
            &file_name,
            total_size,
            width,
            height,
            duration_ms,
        )
        .await?;

    let mut uploaded_bytes: u64 = 0;
    if let Some(cb) = progress_listener {
        cb.on_progress(0, total_size, 0, total_chunks);
    }

    for chunk_index in 0..total_chunks {
        let offset = u64::from(chunk_index)
            .checked_mul(chunk_size_u64)
            .ok_or_else(|| SoulLinkError::InvalidInput {
                reason: "Tràn số khi tính offset chunk video".to_string(),
            })?;
        let expected_len = total_size.saturating_sub(offset).min(chunk_size_u64);
        if uploaded_set.contains(&chunk_index) {
            uploaded_bytes += expected_len;
            if let Some(cb) = progress_listener {
                cb.on_progress(uploaded_bytes, total_size, chunk_index + 1, total_chunks);
            }
            continue;
        }

        let expected_len_usize =
            usize::try_from(expected_len).map_err(|_| SoulLinkError::InvalidInput {
                reason: "Kích thước chunk video vượt giới hạn bộ nhớ".to_string(),
            })?;
        let mut chunk_bytes = Vec::with_capacity(expected_len_usize);
        while (chunk_bytes.len() as u64) < expected_len {
            let cur_offset = offset + chunk_bytes.len() as u64;
            let remaining = expected_len.saturating_sub(chunk_bytes.len() as u64);
            let max_bytes = u32::try_from(remaining).unwrap_or(DEFAULT_CHUNK_SIZE_BYTES as u32);
            let reader_clone = Arc::clone(&stream_reader);
            let read_data =
                tokio::task::spawn_blocking(move || reader_clone.read_chunk(cur_offset, max_bytes))
                    .await
                    .map_err(|err| SoulLinkError::Storage {
                        reason: format!(
                            "Luồng đọc chunk video bị gián đoạn tại chunk {chunk_index}: {err}"
                        ),
                    })?;
            if let Some(err_msg) = read_data.error_message.filter(|m| !m.trim().is_empty()) {
                return Err(SoulLinkError::Storage { reason: err_msg });
            }
            if read_data.bytes.is_empty() {
                return Err(SoulLinkError::Storage {
                    reason: format!(
                        "Stream video kết thúc sớm (EOF) tại chunk {chunk_index}/{total_chunks} (đã đọc {}/{} byte tại offset {offset})",
                        chunk_bytes.len(),
                        expected_len
                    ),
                });
            }
            let take_len = read_data.bytes.len().min(remaining as usize);
            chunk_bytes.extend_from_slice(&read_data.bytes[..take_len]);
        }

        let meta = build_chunk_step_meta(
            chunk_index,
            total_chunks,
            offset,
            &chunk_bytes,
            uploaded_bytes + chunk_bytes.len() as u64,
            total_size,
        );
        tracing::debug!(
            upload_id = %upload_id,
            chunk = chunk_index,
            sha256 = %meta.sha256_hex,
            len = meta.byte_len,
            "Uploading streamed 2MB video chunk"
        );

        ctx.send_signed_video_chunk(&upload_id, chunk_index, total_chunks, &chunk_bytes)
            .await?;

        uploaded_bytes += chunk_bytes.len() as u64;
        uploaded_set.insert(chunk_index);
        persist_uploaded_chunk_progress(
            ctx,
            &resume_key,
            &upload_id,
            total_size,
            chunk_size_u64,
            total_chunks,
            &uploaded_set,
        );

        if let Some(cb) = progress_listener {
            cb.on_progress(uploaded_bytes, total_size, chunk_index + 1, total_chunks);
        }
    }

    complete_video_upload(
        ctx,
        media_cache_dir,
        disk_cache_key,
        &resume_key,
        &upload_id,
        thumbnail_bytes,
        width,
        height,
        duration_ms,
    )
    .await
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn computes_exact_2mb_chunk_plan_and_sha256_metadata() {
        let size_5mb = 5 * 1024 * 1024 + 123;
        let plan = plan_video_chunks(size_5mb, DEFAULT_CHUNK_SIZE_BYTES).expect("plan");
        assert_eq!(plan.chunk_size, 1024 * 1024);
        assert_eq!(plan.total_chunks, 6);

        let chunk = vec![0xABu8; 64];
        let meta = build_chunk_step_meta(0, 6, 0, &chunk, 64, size_5mb);
        assert_eq!(meta.sha256_hex.len(), 64);
        assert_eq!(meta.byte_len, 64);
        assert!(meta.progress_fraction > 0.0 && meta.progress_fraction < 1.0);
    }
}
