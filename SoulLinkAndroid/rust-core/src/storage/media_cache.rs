use std::{
    fs,
    io::Cursor,
    path::{Path, PathBuf},
    sync::atomic::{AtomicU64, Ordering},
};

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chacha20poly1305::{
    ChaCha20Poly1305, Nonce,
    aead::{Aead, KeyInit},
};
use hkdf::Hkdf;
use image::{DynamicImage, ImageFormat, ImageReader, Limits, imageops::FilterType};
use rand::{RngCore, rngs::OsRng};
use sha2::{Digest, Sha256};

use crate::error::AppError;

const MEDIA_CACHE_KEY_SALT: &[u8] = b"soul-link-android-media-cache-v1";
const MEDIA_CACHE_KEY_INFO: &[u8] = b"chacha20poly1305-disk-media-key";
const CHACHA_NONCE_LEN: usize = 12;
const CHACHA_KEY_LEN: usize = 32;
const MAX_TARGET_DIMENSION: u32 = 2048;
const DEFAULT_TARGET_DIMENSION: u32 = 1080;
const VIDEO_THUMB_MAX_DIMENSION: u32 = 480;
const MAX_IMAGE_WIDTH: u32 = 8192;
const MAX_IMAGE_HEIGHT: u32 = 8192;
const MAX_IMAGE_ALLOC_BYTES: u64 = 128 * 1024 * 1024; // 128 MiB cap against decompression bombs
pub const MAX_MEDIA_CACHE_BYTES: u64 = 128 * 1024 * 1024; // 128 MiB LRU ceiling for encrypted media_cache
pub const TARGET_MEDIA_CACHE_BYTES: u64 = 96 * 1024 * 1024; // Prune down to 96 MiB (~75%)
pub const MAX_CHAT_MEDIA_CACHE_BYTES: u64 = 64 * 1024 * 1024; // 64 MiB LRU ceiling for chat_media/
pub const TARGET_CHAT_MEDIA_CACHE_BYTES: u64 = 48 * 1024 * 1024; // Prune down to 48 MiB (~75%)
const LRU_PRUNE_EVERY_N_WRITES: u64 = 8;
const LRU_PRUNE_BYTE_THRESHOLD: u64 = 8 * 1024 * 1024; // 8 MiB written since last prune

static MEDIA_CACHE_WRITE_COUNT: AtomicU64 = AtomicU64::new(0);
static MEDIA_CACHE_WRITTEN_BYTES: AtomicU64 = AtomicU64::new(0);
static CHAT_MEDIA_WRITE_COUNT: AtomicU64 = AtomicU64::new(0);
static CHAT_MEDIA_WRITTEN_BYTES: AtomicU64 = AtomicU64::new(0);

fn maybe_prune_cache_dir_lru(
    cache_dir: &Path,
    written_bytes: u64,
    write_counter: &AtomicU64,
    byte_counter: &AtomicU64,
    max_bytes: u64,
    target_bytes: u64,
) {
    let ops = write_counter.fetch_add(1, Ordering::Relaxed).wrapping_add(1);
    let pending_bytes = byte_counter
        .fetch_add(written_bytes, Ordering::Relaxed)
        .saturating_add(written_bytes);
    if ops.is_multiple_of(LRU_PRUNE_EVERY_N_WRITES) || pending_bytes >= LRU_PRUNE_BYTE_THRESHOLD {
        byte_counter.store(0, Ordering::Relaxed);
        prune_cache_dir_lru(cache_dir, max_bytes, target_bytes);
    }
}

fn decode_image_with_limits(bytes: &[u8]) -> Result<DynamicImage, image::ImageError> {
    let mut reader = ImageReader::new(Cursor::new(bytes)).with_guessed_format()?;
    let mut limits = Limits::default();
    limits.max_image_width = Some(MAX_IMAGE_WIDTH);
    limits.max_image_height = Some(MAX_IMAGE_HEIGHT);
    limits.max_alloc = Some(MAX_IMAGE_ALLOC_BYTES);
    reader.limits(limits);
    reader.decode()
}

pub fn derive_disk_cache_key(secret_bytes: &[u8; 32]) -> Result<[u8; CHACHA_KEY_LEN], AppError> {
    let hkdf = Hkdf::<Sha256>::new(Some(MEDIA_CACHE_KEY_SALT), secret_bytes);
    let mut key = [0_u8; CHACHA_KEY_LEN];
    hkdf.expand(MEDIA_CACHE_KEY_INFO, &mut key)
        .map_err(|_| AppError::Crypto {
            reason: "Failed to derive media cache encryption key".to_string(),
        })?;
    Ok(key)
}

pub fn cache_blob_path(cache_dir: &Path, media_id: &str) -> Result<PathBuf, AppError> {
    let clean = media_id.trim();
    if clean.is_empty() || clean.contains("..") {
        return Err(AppError::InvalidInput {
            reason: "Invalid media_id".to_string(),
        });
    }
    let hash = hex::encode(Sha256::digest(clean.as_bytes()));
    Ok(cache_dir.join(format!("{hash}.enc")))
}

pub fn store_encrypted_blob(
    cache_dir: &Path,
    key: &[u8; CHACHA_KEY_LEN],
    media_id: &str,
    plaintext_bytes: &[u8],
) -> Result<PathBuf, AppError> {
    if plaintext_bytes.is_empty() {
        return Err(AppError::InvalidInput {
            reason: "Cannot cache empty media payload".to_string(),
        });
    }
    fs::create_dir_all(cache_dir).map_err(|err| AppError::Storage {
        reason: format!("Failed to create media cache directory: {err}"),
    })?;

    let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
    OsRng.fill_bytes(&mut nonce_bytes);

    let cipher = ChaCha20Poly1305::new(key.into());
    let ciphertext = cipher
        .encrypt(Nonce::from_slice(&nonce_bytes), plaintext_bytes)
        .map_err(|_| AppError::Crypto {
            reason: "Media cache E2EE encryption failed".to_string(),
        })?;

    let mut envelope = Vec::with_capacity(CHACHA_NONCE_LEN + ciphertext.len());
    envelope.extend_from_slice(&nonce_bytes);
    envelope.extend_from_slice(&ciphertext);

    let target_path = cache_blob_path(cache_dir, media_id)?;
    let tmp_path = cache_dir.join(format!("{}.tmp", uuid::Uuid::new_v4()));
    if let Err(err) = fs::write(&tmp_path, &envelope) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Failed to write encrypted media temp file: {err}"),
        });
    }

    if let Err(err) = fs::rename(&tmp_path, &target_path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Failed to commit encrypted media cache file: {err}"),
        });
    }

    maybe_prune_cache_dir_lru(
        cache_dir,
        envelope.len() as u64,
        &MEDIA_CACHE_WRITE_COUNT,
        &MEDIA_CACHE_WRITTEN_BYTES,
        MAX_MEDIA_CACHE_BYTES,
        TARGET_MEDIA_CACHE_BYTES,
    );
    Ok(target_path)
}

/// Evicts oldest encrypted media blobs (LRU by access/modification timestamp)
/// when `cache_dir` exceeds `max_bytes`, shrinking down to `target_bytes`.
pub fn prune_cache_dir_lru(cache_dir: &Path, max_bytes: u64, target_bytes: u64) {
    let Ok(entries) = fs::read_dir(cache_dir) else {
        return;
    };
    let mut files: Vec<(PathBuf, u64, std::time::SystemTime)> = Vec::new();
    let mut total_bytes: u64 = 0;

    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let Ok(meta) = entry.metadata() else {
            continue;
        };
        let size = meta.len();
        let last_used = meta
            .accessed()
            .or_else(|_| meta.modified())
            .unwrap_or(std::time::UNIX_EPOCH);
        total_bytes = total_bytes.saturating_add(size);
        files.push((path, size, last_used));
    }

    if total_bytes <= max_bytes {
        return;
    }

    files.sort_by_key(|(_, _, ts)| *ts);
    let floor = target_bytes.min(max_bytes);
    for (path, size, _) in files {
        if total_bytes <= floor {
            break;
        }
        if fs::remove_file(&path).is_ok() {
            total_bytes = total_bytes.saturating_sub(size);
        }
    }
}

/// Decrypts an E2EE cached media blob from disk and downsamples it in Rust
/// before returning compact WebP bytes across UniFFI, cutting Kotlin Bitmap RAM 70-80%.
pub fn decrypt_and_downsample_from_disk(
    cache_dir: &Path,
    key: &[u8; CHACHA_KEY_LEN],
    media_id: &str,
    target_width: u32,
    target_height: u32,
) -> Result<Vec<u8>, AppError> {
    let blob_path = cache_blob_path(cache_dir, media_id)?;
    if !blob_path.exists() {
        return Err(AppError::Storage {
            reason: format!("Encrypted media not found in cache: {media_id}"),
        });
    }

    let encrypted_blob = fs::read(&blob_path).map_err(|err| AppError::Storage {
        reason: format!("Failed to read encrypted media cache: {err}"),
    })?;

    if encrypted_blob.len() <= CHACHA_NONCE_LEN {
        return Err(AppError::Crypto {
            reason: "Corrupted encrypted media cache envelope".to_string(),
        });
    }

    let (nonce_bytes, ciphertext) = encrypted_blob.split_at(CHACHA_NONCE_LEN);
    let cipher = ChaCha20Poly1305::new(key.into());
    let plaintext = cipher
        .decrypt(Nonce::from_slice(nonce_bytes), ciphertext)
        .map_err(|_| AppError::Crypto {
            reason: "Encrypted media authentication failed".to_string(),
        })?;
    drop(encrypted_blob);

    let req_w = if target_width == 0 {
        DEFAULT_TARGET_DIMENSION
    } else {
        target_width.clamp(1, MAX_TARGET_DIMENSION)
    };
    let req_h = if target_height == 0 {
        DEFAULT_TARGET_DIMENSION
    } else {
        target_height.clamp(1, MAX_TARGET_DIMENSION)
    };

    let decoded = decode_image_with_limits(&plaintext).map_err(|err| AppError::InvalidInput {
        reason: format!("Failed to decode decrypted image: {err}"),
    })?;
    drop(plaintext);

    let (orig_w, orig_h) = (decoded.width(), decoded.height());
    let output_image = if orig_w > req_w || orig_h > req_h {
        let filter = if req_w <= 720 && req_h <= 720 {
            FilterType::Lanczos3
        } else {
            FilterType::Triangle
        };
        decoded.resize(req_w, req_h, filter)
    } else {
        decoded
    };

    let mut out_cursor = Cursor::new(Vec::with_capacity(32 * 1024));
    output_image
        .write_to(&mut out_cursor, ImageFormat::WebP)
        .map_err(|err| AppError::InvalidInput {
            reason: format!("Failed to encode downsampled WebP: {err}"),
        })?;
    drop(output_image);

    Ok(out_cursor.into_inner())
}

/// Decodes a raw video frame/thumbnail, downsizes it to a lightweight <= 480px WebP,
/// encrypts it on disk under `media_id`, and returns the encoded WebP bytes directly
/// (avoiding a redundant decrypt -> decode -> re-encode pass when uploading the thumbnail).
pub fn cache_video_thumbnail_and_return_webp(
    cache_dir: &Path,
    key: &[u8; CHACHA_KEY_LEN],
    media_id: &str,
    raw_image_bytes: &[u8],
) -> Result<(PathBuf, Vec<u8>), AppError> {
    if raw_image_bytes.is_empty() {
        return Err(AppError::InvalidInput {
            reason: "Empty video thumbnail payload".to_string(),
        });
    }
    let decoded =
        decode_image_with_limits(raw_image_bytes).map_err(|err| AppError::InvalidInput {
            reason: format!("Failed to decode video thumbnail: {err}"),
        })?;

    let resized = if decoded.width() > VIDEO_THUMB_MAX_DIMENSION
        || decoded.height() > VIDEO_THUMB_MAX_DIMENSION
    {
        decoded.resize(
            VIDEO_THUMB_MAX_DIMENSION,
            VIDEO_THUMB_MAX_DIMENSION,
            FilterType::Triangle,
        )
    } else {
        decoded
    };

    let mut webp_buf = Cursor::new(Vec::with_capacity(16 * 1024));
    resized
        .write_to(&mut webp_buf, ImageFormat::WebP)
        .map_err(|err| AppError::InvalidInput {
            reason: format!("Failed to encode video thumbnail WebP: {err}"),
        })?;

    let webp_bytes = webp_buf.into_inner();
    let path = store_encrypted_blob(cache_dir, key, media_id, &webp_bytes)?;
    Ok((path, webp_bytes))
}

/// Decodes a raw video frame/thumbnail, downsizes it to a lightweight <= 480px WebP,
/// and encrypts it on disk under `media_id` for instant preview before ExoPlayer buffers.
pub fn cache_video_thumbnail_from_bytes(
    cache_dir: &Path,
    key: &[u8; CHACHA_KEY_LEN],
    media_id: &str,
    raw_image_bytes: &[u8],
) -> Result<PathBuf, AppError> {
    let (path, _) =
        cache_video_thumbnail_and_return_webp(cache_dir, key, media_id, raw_image_bytes)?;
    Ok(path)
}

/// Outcome counters of [`reencrypt_cache_dir`].
#[derive(Debug, Default, Clone, Copy, PartialEq, Eq)]
pub struct CacheRekeyStats {
    pub reencrypted: usize,
    pub already_current: usize,
    pub purged: usize,
}

pub(crate) fn hashed_chat_media_stem(raw_id: &str) -> String {
    hex::encode(&Sha256::digest(raw_id.trim().as_bytes())[..16])
}

fn path_to_file_uri(path: &Path) -> String {
    let normalized = path.to_string_lossy().replace('\\', "/");
    if normalized.starts_with('/') {
        format!("file://{normalized}")
    } else {
        format!("file:///{normalized}")
    }
}

fn is_webp_bytes(bytes: &[u8]) -> bool {
    bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP"
}

/// If `raw_payload` is an embedded `data:image/...;base64,...` URI, decodes it (converting to WebP
/// if needed), writes it atomically to `<chat_media_dir>/<msg_id>.webp`, and returns `Some("file://...")`.
/// Returns `Ok(None)` when `raw_payload` is not a Base64 image data URI.
pub fn save_data_uri_image_to_chat_cache(
    chat_media_dir: &Path,
    msg_id: &str,
    suffix_idx: Option<usize>,
    raw_payload: &str,
) -> Result<Option<String>, AppError> {
    let trimmed = raw_payload.trim();
    if !trimmed
        .as_bytes()
        .get(..11)
        .is_some_and(|p| p.eq_ignore_ascii_case(b"data:image/"))
    {
        return Ok(None);
    }
    let Some(marker_pos) = trimmed
        .as_bytes()
        .windows(8)
        .position(|w| w.eq_ignore_ascii_case(b";base64,"))
    else {
        return Ok(None);
    };
    let b64_raw = &trimmed[marker_pos + 8..];

    let stem = hashed_chat_media_stem(msg_id);
    let file_name = match suffix_idx {
        Some(idx) => format!("{stem}_{idx}.webp"),
        None => format!("{stem}.webp"),
    };
    let target_path = chat_media_dir.join(file_name);
    if target_path.is_file()
        && fs::metadata(&target_path)
            .map(|m| m.len() > 0)
            .unwrap_or(false)
    {
        return Ok(Some(path_to_file_uri(&target_path)));
    }

    let compact_b64: String = b64_raw
        .chars()
        .filter(|c| !c.is_ascii_whitespace())
        .collect();
    let decoded = BASE64_STANDARD
        .decode(compact_b64.as_bytes())
        .map_err(|err| AppError::InvalidInput {
            reason: format!("Invalid base64 image payload: {err}"),
        })?;
    if decoded.is_empty() {
        return Err(AppError::InvalidInput {
            reason: "Empty base64 image payload".to_string(),
        });
    }

    let webp_bytes = if is_webp_bytes(&decoded) {
        decoded
    } else {
        let img = decode_image_with_limits(&decoded).map_err(|err| AppError::InvalidInput {
            reason: format!("Failed to decode embedded chat image: {err}"),
        })?;
        drop(decoded);
        let mut out_cursor = Cursor::new(Vec::with_capacity(32 * 1024));
        img.write_to(&mut out_cursor, ImageFormat::WebP)
            .map_err(|err| AppError::InvalidInput {
                reason: format!("Failed to encode chat image WebP: {err}"),
            })?;
        out_cursor.into_inner()
    };

    fs::create_dir_all(chat_media_dir).map_err(|err| AppError::Storage {
        reason: format!("Failed to create chat_media cache dir: {err}"),
    })?;
    let tmp_path = chat_media_dir.join(format!("{}.tmp", uuid::Uuid::new_v4().simple()));
    if let Err(err) = fs::write(&tmp_path, &webp_bytes) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Failed to write chat_media temp file: {err}"),
        });
    }
    if let Err(err) = fs::rename(&tmp_path, &target_path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Failed to commit chat_media file: {err}"),
        });
    }

    maybe_prune_cache_dir_lru(
        chat_media_dir,
        webp_bytes.len() as u64,
        &CHAT_MEDIA_WRITE_COUNT,
        &CHAT_MEDIA_WRITTEN_BYTES,
        MAX_CHAT_MEDIA_CACHE_BYTES,
        TARGET_CHAT_MEDIA_CACHE_BYTES,
    );

    Ok(Some(path_to_file_uri(&target_path)))
}

fn decrypt_envelope(key: &[u8; CHACHA_KEY_LEN], envelope: &[u8]) -> Option<Vec<u8>> {
    if envelope.len() <= CHACHA_NONCE_LEN {
        return None;
    }
    let (nonce_bytes, ciphertext) = envelope.split_at(CHACHA_NONCE_LEN);
    ChaCha20Poly1305::new(key.into())
        .decrypt(Nonce::from_slice(nonce_bytes), ciphertext)
        .ok()
}

fn encrypt_envelope(key: &[u8; CHACHA_KEY_LEN], plaintext: &[u8]) -> Result<Vec<u8>, AppError> {
    let mut nonce_bytes = [0_u8; CHACHA_NONCE_LEN];
    OsRng.fill_bytes(&mut nonce_bytes);
    let ciphertext = ChaCha20Poly1305::new(key.into())
        .encrypt(Nonce::from_slice(&nonce_bytes), plaintext)
        .map_err(|_| AppError::Crypto {
            reason: "Media cache re-encryption failed".to_string(),
        })?;
    let mut envelope = Vec::with_capacity(CHACHA_NONCE_LEN + ciphertext.len());
    envelope.extend_from_slice(&nonce_bytes);
    envelope.extend_from_slice(&ciphertext);
    Ok(envelope)
}

/// Re-keys every `media_cache/*.enc` blob from `old_key` to `new_key` (used after an E2EE
/// identity import, since the disk cache key is HKDF-derived from the X25519 secret).
/// Each file is replaced atomically (temp + rename). Blobs already under `new_key` are kept;
/// blobs readable by neither key are unrecoverable cache garbage and are purged so the media
/// is transparently re-downloaded instead of failing to decrypt forever.
pub fn reencrypt_cache_dir(
    cache_dir: &Path,
    old_key: &[u8; CHACHA_KEY_LEN],
    new_key: &[u8; CHACHA_KEY_LEN],
) -> CacheRekeyStats {
    let mut stats = CacheRekeyStats::default();
    let Ok(entries) = fs::read_dir(cache_dir) else {
        return stats;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.extension().and_then(|e| e.to_str()) != Some("enc") || !path.is_file() {
            continue;
        }
        let Ok(envelope) = fs::read(&path) else {
            continue;
        };
        if let Some(plain) = decrypt_envelope(old_key, &envelope) {
            let rewritten = encrypt_envelope(new_key, &plain).and_then(|new_env| {
                let tmp_path = cache_dir.join(format!("{}.tmp", uuid::Uuid::new_v4()));
                if let Err(err) = fs::write(&tmp_path, &new_env) {
                    let _ = fs::remove_file(&tmp_path);
                    return Err(AppError::Storage {
                        reason: err.to_string(),
                    });
                }
                fs::rename(&tmp_path, &path).map_err(|err| {
                    let _ = fs::remove_file(&tmp_path);
                    AppError::Storage {
                        reason: err.to_string(),
                    }
                })
            });
            if rewritten.is_ok() {
                stats.reencrypted += 1;
            } else {
                // Keep the original blob intact if temp write/rename fails.
            }
        } else if decrypt_envelope(new_key, &envelope).is_some() {
            stats.already_current += 1;
        } else {
            let _ = fs::remove_file(&path);
            stats.purged += 1;
        }
    }
    stats
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{Rgba, RgbaImage};

    #[test]
    fn reencrypt_cache_dir_migrates_old_blobs_and_purges_garbage() {
        let dir = std::env::temp_dir().join(format!("soullink_rekey_{}", uuid::Uuid::new_v4()));
        let old_key = derive_disk_cache_key(&[1_u8; 32]).expect("old key");
        let new_key = derive_disk_cache_key(&[2_u8; 32]).expect("new key");
        store_encrypted_blob(&dir, &old_key, "old-blob", b"old-bytes").expect("store old");
        store_encrypted_blob(&dir, &new_key, "new-blob", b"new-bytes").expect("store new");
        fs::write(cache_blob_path(&dir, "junk").expect("path"), b"not-an-envelope-xxxxxxxx")
            .expect("write junk");

        let stats = reencrypt_cache_dir(&dir, &old_key, &new_key);
        assert_eq!(
            stats,
            CacheRekeyStats {
                reencrypted: 1,
                already_current: 1,
                purged: 1
            }
        );
        let migrated = fs::read(cache_blob_path(&dir, "old-blob").expect("path")).expect("read");
        assert_eq!(decrypt_envelope(&new_key, &migrated).as_deref(), Some(&b"old-bytes"[..]));
        assert!(!cache_blob_path(&dir, "junk").expect("path").exists());

        let _ = fs::remove_dir_all(&dir);
    }

    fn seed_test_encrypted_media(cache_dir: &Path, key: &[u8; CHACHA_KEY_LEN], media_id: &str) {
        let img = RgbaImage::from_fn(1080, 720, |x, y| {
            let r = ((220_u32 * x) / 1080).min(255) as u8;
            let g = (35 + (120_u32 * y) / 720).min(255) as u8;
            let b = 180_u8.saturating_sub(((70 * x) / 1080) as u8).max(40);
            Rgba([r, g, b, 255])
        });
        let mut webp_buf = Cursor::new(Vec::new());
        image::DynamicImage::ImageRgba8(img)
            .write_to(&mut webp_buf, ImageFormat::WebP)
            .expect("encode test WebP");
        store_encrypted_blob(cache_dir, key, media_id, &webp_buf.into_inner())
            .expect("store test encrypted media");
    }

    #[test]
    fn decrypt_and_downsample_reduces_dimensions_and_size() {
        let temp_dir =
            std::env::temp_dir().join(format!("soullink_media_test_{}", uuid::Uuid::new_v4()));
        let key = derive_disk_cache_key(&[7_u8; 32]).expect("key derivation should succeed");
        seed_test_encrypted_media(&temp_dir, &key, "test-photo");

        let full_bytes = decrypt_and_downsample_from_disk(&temp_dir, &key, "test-photo", 1080, 720)
            .expect("full decode should succeed");
        let thumb_bytes =
            decrypt_and_downsample_from_disk(&temp_dir, &key, "test-photo", 240, 160)
                .expect("thumbnail downsample should succeed");

        let decoded_thumb = image::load_from_memory(&thumb_bytes).expect("valid WebP output");
        assert!(decoded_thumb.width() <= 240);
        assert!(decoded_thumb.height() <= 160);
        assert!(thumb_bytes.len() < full_bytes.len());

        let _ = fs::remove_dir_all(&temp_dir);
    }

    #[test]
    fn save_data_uri_image_to_chat_cache_writes_webp_file_and_skips_plain_urls() {
        let dir =
            std::env::temp_dir().join(format!("soullink_chat_media_test_{}", uuid::Uuid::new_v4()));

        assert_eq!(
            save_data_uri_image_to_chat_cache(&dir, "m1", None, "/uploads/posts/pic.webp")
                .expect("plain path"),
            None
        );

        let img = RgbaImage::from_pixel(4, 4, Rgba([255, 80, 40, 255]));
        let mut png_buf = Cursor::new(Vec::new());
        image::DynamicImage::ImageRgba8(img)
            .write_to(&mut png_buf, ImageFormat::Png)
            .expect("encode png");
        let data_uri = format!(
            "data:image/png;base64,{}",
            BASE64_STANDARD.encode(png_buf.into_inner())
        );

        let uri = save_data_uri_image_to_chat_cache(&dir, "msg-42", None, &data_uri)
            .expect("save data uri")
            .expect("file uri");
        assert!(uri.starts_with("file://"));
        let expected_stem = hashed_chat_media_stem("msg-42");
        let disk_path = dir.join(format!("{expected_stem}.webp"));
        assert!(disk_path.is_file());
        assert!(!dir.join("msg-42.webp").exists());
        let saved = fs::read(&disk_path).expect("read webp");
        assert!(is_webp_bytes(&saved));

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn prune_cache_dir_lru_evicts_oldest_files_down_to_target() {
        let dir = std::env::temp_dir().join(format!("meyin_lru_test_{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&dir).expect("create dir");
        let p1 = dir.join("a.enc");
        let p2 = dir.join("b.enc");
        let p3 = dir.join("c.enc");
        fs::write(&p1, vec![1_u8; 64]).expect("write p1");
        std::thread::sleep(std::time::Duration::from_millis(15));
        fs::write(&p2, vec![2_u8; 64]).expect("write p2");
        std::thread::sleep(std::time::Duration::from_millis(15));
        fs::write(&p3, vec![3_u8; 64]).expect("write p3");

        prune_cache_dir_lru(&dir, 150, 128);
        assert!(!p1.exists(), "oldest entry should be evicted");
        assert!(p2.exists());
        assert!(p3.exists());

        let _ = fs::remove_dir_all(&dir);
    }
}
