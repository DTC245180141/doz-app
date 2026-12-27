use std::path::{Path, PathBuf};

use axum::{extract::multipart::Field, response::Response};
use chrono::Utc;
use futures_util::future::BoxFuture;
use hmac::{Hmac, Mac};
use sha2::Sha256;
use tokio::io::AsyncWriteExt;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::media::stream_file_with_range,
};

type HmacSha256 = Hmac<Sha256>;

/// Thời hạn mặc định cho Signed URL ngắn hạn trả về trong Feed/Reels/Story (1 giờ).
pub const DEFAULT_MEDIA_URL_TTL_SECS: u64 = 3600;

/// Chuẩn hóa đường dẫn/URL media (kể cả dữ liệu cũ chứa full URL hoặc prefix `/media/...`)
/// về dạng `object_key` tương đối chuẩn: `uploads/<category>/<...>` (ví dụ `uploads/videos/<uuid>.mp4`).
/// Trả về `None` nếu input rỗng, chứa ký tự path traversal (`..`, `\`), hoặc là URL domain ngoài.
pub fn normalize_object_key(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.len() > 2048 || trimmed.contains('\\') || trimmed.contains('\0')
    {
        return None;
    }

    // Bỏ query string (?exp=...&sig=...) và fragment (#...) nếu có
    let without_query = trimmed
        .split(['?', '#'])
        .next()
        .unwrap_or("")
        .trim();
    if without_query.is_empty() {
        return None;
    }

    // Nếu là full URL (http://... hoặc https://...), chỉ nhận diện nếu path thuộc route nội bộ của Soul-Link
    let path_only = if let Some(rest) = without_query
        .strip_prefix("https://")
        .or_else(|| without_query.strip_prefix("http://"))
    {
        let slash_idx = rest.find('/')?;
        let path_part = &rest[slash_idx..];
        if !(path_part.starts_with("/media/")
            || path_part.starts_with("/uploads/")
            || path_part.starts_with("/api/v1/media/"))
        {
            return None;
        }
        path_part
    } else {
        without_query
    };

    let normalized = if let Some(rest) = path_only
        .strip_prefix("/media/uploads/")
        .or_else(|| path_only.strip_prefix("media/uploads/"))
    {
        format!("uploads/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/uploads/")
        .or_else(|| path_only.strip_prefix("uploads/"))
    {
        format!("uploads/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/api/v1/media/video/")
        .or_else(|| path_only.strip_prefix("/media/videos/"))
        .or_else(|| path_only.strip_prefix("media/videos/"))
    {
        format!("uploads/videos/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/api/v1/media/files/")
        .or_else(|| path_only.strip_prefix("/media/files/"))
        .or_else(|| path_only.strip_prefix("media/files/"))
    {
        format!("uploads/files/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/media/posts/")
        .or_else(|| path_only.strip_prefix("media/posts/"))
    {
        format!("uploads/posts/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/media/avatars/")
        .or_else(|| path_only.strip_prefix("media/avatars/"))
    {
        format!("uploads/avatars/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/media/covers/")
        .or_else(|| path_only.strip_prefix("media/covers/"))
    {
        format!("uploads/covers/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/media/market/")
        .or_else(|| path_only.strip_prefix("media/market/"))
    {
        format!("uploads/market/{}", rest.trim_start_matches('/'))
    } else if let Some(rest) = path_only
        .strip_prefix("/media/couple/")
        .or_else(|| path_only.strip_prefix("media/couple/"))
    {
        format!("uploads/couple/{}", rest.trim_start_matches('/'))
    } else {
        let rest = path_only
        .strip_prefix("/media/")
        .or_else(|| path_only.strip_prefix("media/"))?;
        format!("uploads/{}", rest.trim_start_matches('/'))
    };

    validate_safe_object_key(&normalized).then_some(normalized)
}

/// Kiểm tra `object_key` an toàn (không path traversal, không segment rỗng, không ký tự điều khiển).
pub fn validate_safe_object_key(object_key: &str) -> bool {
    let trimmed = object_key.trim();
    if trimmed.is_empty()
        || trimmed.starts_with('/')
        || trimmed.ends_with('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
        || trimmed.chars().any(char::is_control)
    {
        return false;
    }

    let mut segments = trimmed.split('/');
    let Some(first) = segments.next() else {
        return false;
    };
    if first != "uploads" {
        return false;
    }

    let mut count = 1usize;
    let mut second_segment: Option<&str> = None;
    for seg in segments {
        if seg.is_empty() || seg.starts_with('.') || seg.contains(':') {
            return false;
        }
        if second_segment.is_none() {
            second_segment = Some(seg);
        }
        count += 1;
    }

    // Chặn tuyệt đối các namespace nội bộ/admin-only không bao giờ được cấp Signed URL công khai
    if let Some(category) = second_segment
        && (category.eq_ignore_ascii_case("reports") || category.eq_ignore_ascii_case("tmp"))
    {
        return false;
    }

    // Ít nhất `uploads/<category>/<filename>` hoặc `uploads/<filename>`
    count >= 2
}

/// Quy đổi `object_key` (hoặc URL legacy) sang đường dẫn vật lý bên trong `upload_dir`.
pub fn resolve_object_key_disk_path(upload_dir: &Path, raw: &str) -> Option<PathBuf> {
    let key = normalize_object_key(raw)?;
    let rel = key.strip_prefix("uploads/")?;
    let mut path = upload_dir.to_path_buf();
    for segment in rel.split('/') {
        path.push(segment);
    }
    Some(path)
}

/// Suy đoán `Content-Type` chuẩn từ phần mở rộng của `object_key`.
pub fn content_type_for_object_key(object_key: &str) -> &'static str {
    let ext = Path::new(object_key)
        .extension()
        .and_then(|e| e.to_str())
        .map(str::to_ascii_lowercase)
        .unwrap_or_default();

    match ext.as_str() {
        "mp4" | "bin" => "video/mp4",
        "mov" => "video/quicktime",
        "mkv" => "video/x-matroska",
        "webm" => "video/webm",
        "avi" => "video/x-msvideo",
        "m4a" => "audio/mp4",
        "aac" => "audio/aac",
        "mp3" => "audio/mpeg",
        "wav" => "audio/wav",
        "flac" => "audio/flac",
        "ogg" => "audio/ogg",
        "opus" => "audio/opus",
        "webp" => "image/webp",
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "gif" => "image/gif",
        "heic" => "image/heic",
        "pdf" => "application/pdf",
        "json" => "application/json",
        "txt" => "text/plain; charset=utf-8",
        "zip" => "application/zip",
        "apk" => "application/vnd.android.package-archive",
        _ => "application/octet-stream",
    }
}

/// Lớp trừu tượng lưu trữ media (hỗ trợ `LocalStorage` hiện tại và sẵn sàng chuyển sang Cloudflare R2 sau này).
pub trait MediaStorage: Send + Sync {
    /// Upload file dạng streaming trực tiếp từ Axum `Multipart` Field xuống backend lưu trữ
    /// (`while let Some(chunk) = field.chunk().await?`), tuyệt đối không gom cả file vào RAM.
    fn upload_multipart_field<'a>(
        &'a self,
        object_key: &'a str,
        field: &'a mut Field<'a>,
        max_bytes: usize,
    ) -> BoxFuture<'a, AppResult<u64>>;

    /// Lưu trực tiếp buffer nhỏ (vd ảnh đã validate) vào `object_key`.
    fn put_bytes<'a>(
        &'a self,
        object_key: &'a str,
        bytes: &'a [u8],
    ) -> BoxFuture<'a, AppResult<()>>;

    /// Xóa object theo `object_key` (bỏ qua nếu không tồn tại).
    fn delete<'a>(&'a self, object_key: &'a str) -> BoxFuture<'a, AppResult<()>>;

    /// Kiểm tra object có tồn tại trên storage hay không.
    fn exists<'a>(&'a self, object_key: &'a str) -> BoxFuture<'a, AppResult<bool>>;

    /// Phục vụ stream file theo `object_key` với `Content-Type` chuẩn và HTTP Range (`206 Partial Content`).
    fn serve_range<'a>(
        &'a self,
        object_key: &'a str,
        content_type: &'static str,
        range_header: Option<&'a str>,
        cache_control: &'static str,
    ) -> BoxFuture<'a, AppResult<Response>>;

    /// Tạo Signed URL ngắn hạn dạng:
    /// `https://api.duanlqd.tech/media/<object_key>?exp=<unix_timestamp>&sig=<hmac_sha256_hex>`.
    fn sign_url(&self, object_key: &str, expires_in_secs: u64) -> String {
        self.sign_url_with_expiry(object_key, expires_in_secs).0
    }

    /// Tạo Signed URL ngắn hạn kèm `expires_at` (Unix timestamp giây).
    fn sign_url_with_expiry(&self, object_key: &str, expires_in_secs: u64) -> (String, i64);

    /// Xác thực chữ ký `sig` (HMAC-SHA256) và thời hạn `exp` của Signed URL.
    fn verify_signed_url(&self, object_key: &str, exp: i64, sig: &str) -> bool;
}

/// Backend lưu trữ trên ổ cứng local (`UPLOAD_DIR`), có thể thay thế bằng `CloudflareR2Storage`
/// mà không cần sửa client hay handler nghiệp vụ.
#[derive(Debug, Clone)]
pub struct LocalStorage {
    upload_dir: PathBuf,
    base_media_url: String,
    signing_secret: String,
}

impl LocalStorage {
    pub fn new(upload_dir: PathBuf, base_media_url: String, signing_secret: String) -> Self {
        Self {
            upload_dir,
            base_media_url: base_media_url.trim_end_matches('/').to_string(),
            signing_secret,
        }
    }

    fn resolve_disk_path(&self, object_key: &str) -> AppResult<PathBuf> {
        resolve_object_key_disk_path(&self.upload_dir, object_key)
            .ok_or_else(|| AppError::BadRequest("Object key không hợp lệ".to_string()))
    }

    fn compute_hmac_bytes(&self, object_key: &str, exp: i64) -> Option<Vec<u8>> {
        let mut mac = HmacSha256::new_from_slice(self.signing_secret.as_bytes()).ok()?;
        let payload = format!("{object_key}:{exp}");
        mac.update(payload.as_bytes());
        Some(mac.finalize().into_bytes().to_vec())
    }
}

impl MediaStorage for LocalStorage {
    fn upload_multipart_field<'a>(
        &'a self,
        object_key: &'a str,
        field: &'a mut Field<'a>,
        max_bytes: usize,
    ) -> BoxFuture<'a, AppResult<u64>> {
        Box::pin(async move {
            let final_path = self.resolve_disk_path(object_key)?;
            if let Some(parent) = final_path.parent() {
                tokio::fs::create_dir_all(parent).await.map_err(|err| {
                    AppError::Internal(format!("Không thể tạo thư mục lưu trữ media: {err}"))
                })?;
            }

            let tmp_path = final_path.with_extension(format!("part.{}", Uuid::now_v7()));
            let mut file = tokio::fs::File::create(&tmp_path).await.map_err(|err| {
                AppError::Internal(format!("Không thể tạo file tạm upload media: {err}"))
            })?;

            let mut total_bytes: usize = 0;
            let write_result: AppResult<()> = async {
                while let Some(chunk) = field
                    .chunk()
                    .await
                    .map_err(|err| AppError::BadRequest(format!("Lỗi đọc chunk multipart: {err}")))?
                {
                    total_bytes = total_bytes
                        .checked_add(chunk.len())
                        .filter(|&n| n <= max_bytes)
                        .ok_or_else(|| {
                            AppError::BadRequest(format!(
                                "File vượt quá giới hạn dung lượng tối đa {} bytes",
                                max_bytes
                            ))
                        })?;
                    file.write_all(&chunk).await.map_err(|err| {
                        AppError::Internal(format!("Lỗi ghi chunk media xuống đĩa: {err}"))
                    })?;
                }
                file.flush().await.map_err(|err| {
                    AppError::Internal(format!("Lỗi flush file media xuống đĩa: {err}"))
                })?;
                Ok(())
            }
            .await;

            if let Err(err) = write_result {
                drop(file);
                let _ = tokio::fs::remove_file(&tmp_path).await;
                return Err(err);
            }

            if total_bytes == 0 {
                drop(file);
                let _ = tokio::fs::remove_file(&tmp_path).await;
                return Err(AppError::BadRequest(
                    "File media tải lên bị trống".to_string(),
                ));
            }

            drop(file);
            if let Err(err) = tokio::fs::rename(&tmp_path, &final_path).await {
                let _ = tokio::fs::remove_file(&tmp_path).await;
                return Err(AppError::Internal(format!(
                    "Không thể chốt file media vào thư mục đích: {err}"
                )));
            }

            Ok(u64::try_from(total_bytes).unwrap_or(u64::MAX))
        })
    }

    fn put_bytes<'a>(
        &'a self,
        object_key: &'a str,
        bytes: &'a [u8],
    ) -> BoxFuture<'a, AppResult<()>> {
        Box::pin(async move {
            let final_path = self.resolve_disk_path(object_key)?;
            if let Some(parent) = final_path.parent() {
                tokio::fs::create_dir_all(parent).await.map_err(|err| {
                    AppError::Internal(format!("Không thể tạo thư mục lưu trữ media: {err}"))
                })?;
            }
            tokio::fs::write(&final_path, bytes).await.map_err(|err| {
                AppError::Internal(format!("Không thể ghi file media xuống đĩa: {err}"))
            })
        })
    }

    fn delete<'a>(&'a self, object_key: &'a str) -> BoxFuture<'a, AppResult<()>> {
        Box::pin(async move {
            let path = self.resolve_disk_path(object_key)?;
            match tokio::fs::remove_file(&path).await {
                Ok(()) => Ok(()),
                Err(err) if err.kind() == std::io::ErrorKind::NotFound => Ok(()),
                Err(err) => Err(AppError::Internal(format!(
                    "Không thể xóa file media: {err}"
                ))),
            }
        })
    }

    fn exists<'a>(&'a self, object_key: &'a str) -> BoxFuture<'a, AppResult<bool>> {
        Box::pin(async move {
            let path = self.resolve_disk_path(object_key)?;
            match tokio::fs::metadata(&path).await {
                Ok(meta) => Ok(meta.is_file()),
                Err(err) if err.kind() == std::io::ErrorKind::NotFound => Ok(false),
                Err(err) => Err(AppError::Internal(format!(
                    "Không thể kiểm tra file media: {err}"
                ))),
            }
        })
    }

    fn serve_range<'a>(
        &'a self,
        object_key: &'a str,
        content_type: &'static str,
        range_header: Option<&'a str>,
        cache_control: &'static str,
    ) -> BoxFuture<'a, AppResult<Response>> {
        Box::pin(async move {
            let path = self.resolve_disk_path(object_key)?;
            stream_file_with_range(
                &path,
                content_type,
                range_header,
                cache_control,
                "Không tìm thấy tệp media",
            )
            .await
        })
    }

    fn sign_url_with_expiry(&self, object_key: &str, expires_in_secs: u64) -> (String, i64) {
        let normalized_key = normalize_object_key(object_key)
            .unwrap_or_else(|| object_key.trim().trim_start_matches('/').to_string());
        let ttl = i64::try_from(expires_in_secs).unwrap_or(i64::MAX);
        let exp = Utc::now().timestamp().saturating_add(ttl.max(1));
        let sig = self
            .compute_hmac_bytes(&normalized_key, exp)
            .map(hex::encode)
            .unwrap_or_default();
        let url = format!(
            "{}/media/{}?exp={}&sig={}",
            self.base_media_url, normalized_key, exp, sig
        );
        (url, exp)
    }

    fn verify_signed_url(&self, object_key: &str, exp: i64, sig: &str) -> bool {
        let Some(normalized_key) = normalize_object_key(object_key) else {
            return false;
        };
        let now = Utc::now().timestamp();
        if now > exp {
            return false;
        }
        let Ok(sig_bytes) = hex::decode(sig.trim()) else {
            return false;
        };
        let Ok(mut mac) = HmacSha256::new_from_slice(self.signing_secret.as_bytes()) else {
            return false;
        };
        let payload = format!("{normalized_key}:{exp}");
        mac.update(payload.as_bytes());
        mac.verify_slice(&sig_bytes).is_ok()
    }
}

/// Bọc URL/object_key qua `sign_url(...)` nếu là media nội bộ; giữ nguyên nếu là URL ngoài.
pub fn sign_media_url_or_passthrough(storage: &dyn MediaStorage, raw: &str) -> String {
    match normalize_object_key(raw) {
        Some(object_key) => storage.sign_url(&object_key, DEFAULT_MEDIA_URL_TTL_SECS),
        None => raw.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalize_handles_object_keys_and_legacy_urls() {
        assert_eq!(
            normalize_object_key("uploads/videos/01950000-0000-7000-8000-000000000001.mp4"),
            Some("uploads/videos/01950000-0000-7000-8000-000000000001.mp4".to_string())
        );
        assert_eq!(
            normalize_object_key("/media/videos/01950000-0000-7000-8000-000000000001.mp4"),
            Some("uploads/videos/01950000-0000-7000-8000-000000000001.mp4".to_string())
        );
        assert_eq!(
            normalize_object_key(
                "https://api.duanlqd.tech/media/uploads/posts/abc.webp?exp=123&sig=deadbeef"
            ),
            Some("uploads/posts/abc.webp".to_string())
        );
        assert_eq!(
            normalize_object_key("https://api.duanlqd.tech/media/posts/abc.webp"),
            Some("uploads/posts/abc.webp".to_string())
        );
        assert_eq!(
            normalize_object_key("https://example.com/public/avatar.png"),
            None
        );
        assert_eq!(normalize_object_key("uploads/videos/../secret.mp4"), None);
        assert_eq!(normalize_object_key("uploads/.tmp_zero_trust/zt_1.bin"), None);
        assert_eq!(normalize_object_key("uploads/posts/.hidden.png"), None);
    }

    #[test]
    fn sign_and_verify_signed_url_lifecycle() {
        let storage = LocalStorage::new(
            PathBuf::from("./uploads"),
            "https://api.duanlqd.tech".to_string(),
            "test-secret-key".to_string(),
        );
        let key = "uploads/videos/01950000-0000-7000-8000-000000000001.mp4";
        let (url, exp) = storage.sign_url_with_expiry(key, 300);
        assert!(url.starts_with("https://api.duanlqd.tech/media/uploads/videos/"));

        let sig = url
            .split("sig=")
            .nth(1)
            .expect("signed url must include sig");
        assert!(storage.verify_signed_url(key, exp, sig));
        assert!(!storage.verify_signed_url("uploads/videos/other.mp4", exp, sig));
        assert!(!storage.verify_signed_url(key, exp - 10000, sig));
        assert!(!storage.verify_signed_url(key, exp, "0000"));
    }
}
