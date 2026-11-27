use std::{
    fs,
    io::Cursor,
    path::{Path, PathBuf},
};

use chacha20poly1305::{
    ChaCha20Poly1305, Nonce,
    aead::{Aead, KeyInit},
};
use hkdf::Hkdf;
use image::{ImageFormat, imageops::FilterType};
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
    fs::write(&tmp_path, &envelope).map_err(|err| AppError::Storage {
        reason: format!("Failed to write encrypted media temp file: {err}"),
    })?;

    if target_path.exists() {
        let _ = fs::remove_file(&target_path);
    }
    if let Err(err) = fs::rename(&tmp_path, &target_path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(AppError::Storage {
            reason: format!("Failed to commit encrypted media cache file: {err}"),
        });
    }

    Ok(target_path)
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

    let decoded = image::load_from_memory(&plaintext).map_err(|err| AppError::InvalidInput {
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
/// and encrypts it on disk under `media_id` for instant preview before ExoPlayer buffers.
pub fn cache_video_thumbnail_from_bytes(
    cache_dir: &Path,
    key: &[u8; CHACHA_KEY_LEN],
    media_id: &str,
    raw_image_bytes: &[u8],
) -> Result<PathBuf, AppError> {
    if raw_image_bytes.is_empty() {
        return Err(AppError::InvalidInput {
            reason: "Empty video thumbnail payload".to_string(),
        });
    }
    let decoded =
        image::load_from_memory(raw_image_bytes).map_err(|err| AppError::InvalidInput {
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

    store_encrypted_blob(cache_dir, key, media_id, &webp_buf.into_inner())
}

/// Outcome counters of [`reencrypt_cache_dir`].
#[derive(Debug, Default, Clone, Copy, PartialEq, Eq)]
pub struct CacheRekeyStats {
    pub reencrypted: usize,
    pub already_current: usize,
    pub purged: usize,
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
                let _ = fs::remove_file(&path);
                stats.purged += 1;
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
}
