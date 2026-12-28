use axum::{
    body::{Body, Bytes},
    extract::{Extension, Path, Query, State},
    http::{header, HeaderValue, StatusCode},
    response::Response,
    Json,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use shared_types::ApiResponse;
use sqlx::{types::Json as SqlxJson, Row};
use tokio_util::io::ReaderStream;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    middleware::jwt_auth::AuthenticatedUser,
    state::AppState,
};

const MAX_MARKET_TITLE_CHARS: usize = 150;
const MAX_MARKET_DESC_CHARS: usize = 5000;
const MAX_MARKET_LOCATION_CHARS: usize = 150;
const MAX_MARKET_MEDIA_ITEMS: usize = 5;
const MAX_MARKET_IMAGE_BYTES: usize = 1024 * 1024; // 1 MB max per WebP/JPEG/PNG product image
const DEFAULT_MARKET_LIMIT: i64 = 20;
const MAX_MARKET_LIMIT: i64 = 50;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MarketSellerDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(default)]
    pub is_verified: bool,
    #[serde(default = "default_seller_tier")]
    pub seller_tier: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shop_name: Option<String>,
    #[serde(default)]
    pub seller_rating_avg: f64,
    #[serde(default)]
    pub seller_rating_count: i32,
}

fn default_seller_tier() -> String {
    "personal".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MarketItemDto {
    pub id: Uuid,
    pub seller_id: Uuid,
    pub title: String,
    pub description: String,
    pub price: i64,
    #[serde(default)]
    pub category: String,
    #[serde(default)]
    pub condition_status: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub location_text: Option<String>,
    #[serde(default)]
    pub media_urls: Vec<String>,
    #[serde(default)]
    pub status: String,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
    pub seller: MarketSellerDto,
    #[serde(default)]
    pub is_mine: bool,
}

#[derive(Debug, Deserialize)]
pub struct ListMarketItemsQuery {
    #[serde(default)]
    pub search: Option<String>,
    #[serde(default)]
    pub category: Option<String>,
    #[serde(default)]
    pub mine: Option<bool>,
    #[serde(default)]
    pub status: Option<String>,
    #[serde(default)]
    pub limit: Option<i64>,
    #[serde(default)]
    pub before_ts: Option<DateTime<Utc>>,
    #[serde(default)]
    pub before_id: Option<Uuid>,
    /// Legacy query parameter kept for backward compatibility; cursor (`before_ts`/`before_id`) is preferred.
    #[serde(default)]
    pub offset: Option<i64>,
}

#[derive(Debug, Deserialize)]
pub struct CreateMarketItemRequest {
    pub title: String,
    pub description: String,
    #[serde(default)]
    pub price: i64,
    #[serde(default)]
    pub category: Option<String>,
    #[serde(default)]
    pub condition_status: Option<String>,
    #[serde(default)]
    pub location_text: Option<String>,
    #[serde(default)]
    pub media_urls: Vec<String>,
}

#[derive(Debug, Deserialize)]
pub struct UpdateMarketItemStatusRequest {
    pub status: String,
}

#[derive(Debug, Serialize)]
pub struct UploadedMarketImageResponse {
    pub url: String,
}

enum DetectedMarketImageType {
    Webp,
    Jpeg,
    Png,
}

impl DetectedMarketImageType {
    fn detect(bytes: &[u8]) -> Option<Self> {
        if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
            return Some(Self::Webp);
        }
        if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
            return Some(Self::Jpeg);
        }
        if bytes.len() >= 8 && &bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
            return Some(Self::Png);
        }
        None
    }

    fn extension(&self) -> &'static str {
        match self {
            Self::Webp => "webp",
            Self::Jpeg => "jpg",
            Self::Png => "png",
        }
    }
}

fn normalize_category(raw: Option<&str>) -> String {
    match raw.map(str::trim).unwrap_or("").to_lowercase().as_str() {
        "tech" | "công nghệ" | "đồ công nghệ" => "tech".to_string(),
        "fashion" | "thời trang" => "fashion".to_string(),
        "home" | "gia dụng" | "đồ gia dụng" => "home".to_string(),
        "other" | "khác" => "other".to_string(),
        "general" | "" => "general".to_string(),
        other => other.chars().take(50).collect(),
    }
}

fn normalize_condition(raw: Option<&str>) -> AppResult<String> {
    match raw.map(str::trim).unwrap_or("used").to_lowercase().as_str() {
        "new" | "mới" => Ok("new".to_string()),
        "like_new" | "như mới" => Ok("like_new".to_string()),
        "used" | "đã sử dụng" | "" => Ok("used".to_string()),
        _ => Err(AppError::BadRequest(
            "Tình trạng sản phẩm phải là 'new', 'like_new' hoặc 'used'".to_string(),
        )),
    }
}

fn normalize_status_filter(raw: Option<&str>) -> AppResult<Option<String>> {
    let Some(s) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    match s.to_lowercase().as_str() {
        "active" | "sold" | "hidden" => Ok(Some(s.to_lowercase())),
        "all" => Ok(None),
        _ => Err(AppError::BadRequest(
            "Trạng thái lọc phải là 'active', 'sold' hoặc 'hidden'".to_string(),
        )),
    }
}

fn map_market_row(row: &sqlx::postgres::PgRow, current_user_id: Uuid) -> AppResult<MarketItemDto> {
    let seller_id: Uuid = row.try_get("seller_id")?;
    let media_urls: SqlxJson<Vec<String>> = row.try_get("media_urls")?;
    Ok(MarketItemDto {
        id: row.try_get("id")?,
        seller_id,
        title: row.try_get("title")?,
        description: row.try_get("description")?,
        price: row.try_get("price")?,
        category: row.try_get("category")?,
        condition_status: row.try_get("condition_status")?,
        location_text: row.try_get("location_text").ok().flatten(),
        media_urls: media_urls.0,
        status: row.try_get("status")?,
        created_at: row.try_get("created_at")?,
        updated_at: row.try_get("updated_at")?,
        seller: MarketSellerDto {
            id: seller_id,
            username: row.try_get("seller_username")?,
            display_name: row.try_get("seller_display_name")?,
            avatar_url: row.try_get("seller_avatar_url").ok().flatten(),
            is_verified: row.try_get("seller_is_verified").unwrap_or(false),
            seller_tier: row
                .try_get::<String, _>("seller_tier")
                .unwrap_or_else(|_| "personal".to_string()),
            shop_name: row.try_get("seller_shop_name").ok().flatten(),
            seller_rating_avg: row.try_get("seller_rating_avg").unwrap_or(0.0),
            seller_rating_count: row.try_get("seller_rating_count").unwrap_or(0),
        },
        is_mine: seller_id == current_user_id,
    })
}

/// GET /api/v1/market/items -> Lấy danh sách sản phẩm đang bán (hoặc gian hàng của tôi nếu `mine=true`)
pub async fn list_market_items(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Query(query): Query<ListMarketItemsQuery>,
) -> AppResult<(StatusCode, Json<ApiResponse<Vec<MarketItemDto>>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:market:list:{}", auth.user_id),
        60,
        60,
        "Bạn tải danh sách chợ quá nhanh. Vui lòng thử lại sau giây lát.",
    )
    .await?;

    let limit = query
        .limit
        .unwrap_or(DEFAULT_MARKET_LIMIT)
        .clamp(1, MAX_MARKET_LIMIT);
    let _legacy_offset = query.offset;
    let only_mine = query.mine.unwrap_or(false);

    let search_pattern = query
        .search
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| format!("%{s}%"));

    let category_filter = query
        .category
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("all"))
        .map(|s| normalize_category(Some(s)));

    let status_filter = if only_mine {
        normalize_status_filter(query.status.as_deref())?
    } else {
        Some("active".to_string())
    };

    let rows = sqlx::query(
        "SELECT m.id, m.seller_id, m.title, m.description, m.price, m.category, \
                m.condition_status, m.location_text, m.media_urls, m.status, \
                m.created_at, m.updated_at, \
                u.username AS seller_username, \
                u.display_name AS seller_display_name, \
                u.avatar_url AS seller_avatar_url, \
                u.is_verified_real_user AS seller_is_verified, \
                COALESCE(u.seller_tier, 'personal') AS seller_tier, \
                u.shop_name AS seller_shop_name, \
                COALESCE(u.seller_rating_avg, 0.0) AS seller_rating_avg, \
                COALESCE(u.seller_rating_count, 0) AS seller_rating_count \
         FROM market_items m \
         INNER JOIN users u ON u.id = m.seller_id \
         WHERE ($1::uuid IS NULL OR m.seller_id = $1) \
           AND ($2::text IS NULL OR m.status = $2) \
           AND ($3::text IS NULL OR m.category = $3) \
           AND ($4::text IS NULL OR m.title ILIKE $4 OR m.description ILIKE $4 OR COALESCE(m.location_text, '') ILIKE $4) \
           AND ( \
               $5::timestamptz IS NULL \
               OR m.created_at < $5 \
               OR (m.created_at = $5 AND ($6::uuid IS NULL OR m.id < $6)) \
           ) \
         ORDER BY m.created_at DESC, m.id DESC \
         LIMIT $7",
    )
    .bind(if only_mine { Some(auth.user_id) } else { None })
    .bind(status_filter)
    .bind(category_filter)
    .bind(search_pattern)
    .bind(query.before_ts)
    .bind(query.before_id)
    .bind(limit)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut items = Vec::with_capacity(rows.len());
    for row in &rows {
        items.push(map_market_row(row, auth.user_id)?);
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(items))))
}

fn validate_market_image_filename(filename: &str) -> Option<&'static str> {
    let (stem, content_type) = if let Some(s) = filename.strip_suffix(".webp") {
        (s, "image/webp")
    } else if let Some(s) = filename.strip_suffix(".jpg") {
        (s, "image/jpeg")
    } else if let Some(s) = filename.strip_suffix(".jpeg") {
        (s, "image/jpeg")
    } else {
        let s = filename.strip_suffix(".png")?;
        (s, "image/png")
    };

    let is_single_uuid = Uuid::parse_str(stem).is_ok();
    let is_user_prefixed_uuid = stem.len() == 73
        && stem.as_bytes().get(36) == Some(&b'-')
        && Uuid::parse_str(&stem[..36]).is_ok()
        && Uuid::parse_str(&stem[37..]).is_ok();

    if is_single_uuid || is_user_prefixed_uuid {
        Some(content_type)
    } else {
        None
    }
}

fn validate_internal_market_media_url(raw: &str) -> AppResult<String> {
    let trimmed = raw.trim();
    let without_query = trimmed.split(['?', '#']).next().unwrap_or(trimmed).trim();
    let filename = without_query
        .strip_prefix("/uploads/market/")
        .or_else(|| without_query.strip_prefix("/media/market/"))
        .ok_or_else(|| {
            AppError::BadRequest(
                "Đường dẫn ảnh sản phẩm không hợp lệ (chỉ chấp nhận ảnh nội bộ /uploads/market/ hoặc /media/market/)".to_string(),
            )
        })?;

    if validate_market_image_filename(filename).is_none() {
        return Err(AppError::BadRequest(
            "Tên file ảnh sản phẩm không đúng định dạng UUID hợp lệ".to_string(),
        ));
    }

    Ok(format!("/uploads/market/{filename}"))
}

/// POST /api/v1/market/items -> Đăng bán sản phẩm mới (Bắt buộc đã xác thực CCCD)
pub async fn create_market_item(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<CreateMarketItemRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarketItemDto>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:market:create:{}", auth.user_id),
        10,
        300,
        "Bạn đăng tin bán quá nhanh. Vui lòng thử lại sau ít phút.",
    )
    .await?;

    let user_row = sqlx::query(
        "SELECT username, display_name, avatar_url, is_verified_real_user, \
                COALESCE(seller_tier, 'personal') AS seller_tier, shop_name, \
                COALESCE(seller_rating_avg, 0.0) AS seller_rating_avg, \
                COALESCE(seller_rating_count, 0) AS seller_rating_count \
         FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Tài khoản không tồn tại".to_string()))?;

    let is_verified: bool = user_row.try_get("is_verified_real_user").unwrap_or(false);
    if !is_verified {
        return Err(AppError::Forbidden(
            "Chỉ tài khoản đã xác thực CCCD (Người dùng thực) mới được đăng bán sản phẩm.".to_string(),
        ));
    }

    let title = payload.title.trim().to_string();
    if title.is_empty() || title.chars().count() > MAX_MARKET_TITLE_CHARS {
        return Err(AppError::BadRequest(
            "Tên sản phẩm phải từ 1 đến 150 ký tự".to_string(),
        ));
    }

    let description = payload.description.trim().to_string();
    if description.is_empty() || description.chars().count() > MAX_MARKET_DESC_CHARS {
        return Err(AppError::BadRequest(
            "Mô tả sản phẩm phải từ 1 đến 5000 ký tự".to_string(),
        ));
    }

    if payload.price < 0 {
        return Err(AppError::BadRequest(
            "Giá sản phẩm không được âm".to_string(),
        ));
    }

    let category = normalize_category(payload.category.as_deref());
    let condition_status = normalize_condition(payload.condition_status.as_deref())?;
    let location_text = payload
        .location_text
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(MAX_MARKET_LOCATION_CHARS).collect::<String>());

    let raw_media_urls: Vec<String> = payload
        .media_urls
        .into_iter()
        .map(|u| u.trim().to_string())
        .filter(|u| !u.is_empty())
        .take(MAX_MARKET_MEDIA_ITEMS)
        .collect();
    let mut media_urls = Vec::with_capacity(raw_media_urls.len());
    for url in &raw_media_urls {
        media_urls.push(validate_internal_market_media_url(url)?);
    }

    let item_id = Uuid::now_v7();
    let inserted = sqlx::query(
        "INSERT INTO market_items \
         (id, seller_id, title, description, price, category, condition_status, location_text, media_urls, status) \
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, 'active') \
         RETURNING created_at, updated_at",
    )
    .bind(item_id)
    .bind(auth.user_id)
    .bind(&title)
    .bind(&description)
    .bind(payload.price)
    .bind(&category)
    .bind(&condition_status)
    .bind(&location_text)
    .bind(SqlxJson(&media_urls))
    .fetch_one(&state.db.pg_pool)
    .await?;

    let dto = MarketItemDto {
        id: item_id,
        seller_id: auth.user_id,
        title,
        description,
        price: payload.price,
        category,
        condition_status,
        location_text,
        media_urls,
        status: "active".to_string(),
        created_at: inserted.try_get("created_at")?,
        updated_at: inserted.try_get("updated_at")?,
        seller: MarketSellerDto {
            id: auth.user_id,
            username: user_row.try_get("username")?,
            display_name: user_row.try_get("display_name")?,
            avatar_url: user_row.try_get("avatar_url").ok().flatten(),
            is_verified,
            seller_tier: user_row
                .try_get::<String, _>("seller_tier")
                .unwrap_or_else(|_| "personal".to_string()),
            shop_name: user_row.try_get("shop_name").ok().flatten(),
            seller_rating_avg: user_row.try_get("seller_rating_avg").unwrap_or(0.0),
            seller_rating_count: user_row.try_get("seller_rating_count").unwrap_or(0),
        },
        is_mine: true,
    };

    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// GET /api/v1/market/items/{id} -> Xem chi tiết 1 sản phẩm
pub async fn get_market_item_detail(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(item_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarketItemDto>>)> {
    let row = sqlx::query(
        "SELECT m.id, m.seller_id, m.title, m.description, m.price, m.category, \
                m.condition_status, m.location_text, m.media_urls, m.status, \
                m.created_at, m.updated_at, \
                u.username AS seller_username, \
                u.display_name AS seller_display_name, \
                u.avatar_url AS seller_avatar_url, \
                u.is_verified_real_user AS seller_is_verified, \
                COALESCE(u.seller_tier, 'personal') AS seller_tier, \
                u.shop_name AS seller_shop_name, \
                COALESCE(u.seller_rating_avg, 0.0) AS seller_rating_avg, \
                COALESCE(u.seller_rating_count, 0) AS seller_rating_count \
         FROM market_items m \
         INNER JOIN users u ON u.id = m.seller_id \
         WHERE m.id = $1",
    )
    .bind(item_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Sản phẩm không tồn tại".to_string()))?;

    let dto = map_market_row(&row, auth.user_id)?;
    if dto.status == "hidden" && !dto.is_mine {
        return Err(AppError::NotFound("Sản phẩm đã bị ẩn hoặc không tồn tại".to_string()));
    }

    Ok((StatusCode::OK, Json(ApiResponse::ok(dto))))
}

/// PATCH /api/v1/market/items/{id}/status -> Chính chủ cập nhật trạng thái ('active', 'sold', 'hidden')
pub async fn update_market_item_status(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(item_id): Path<Uuid>,
    Json(payload): Json<UpdateMarketItemStatusRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<MarketItemDto>>)> {
    let next_status = match payload.status.trim().to_lowercase().as_str() {
        "active" => "active",
        "sold" => "sold",
        "hidden" => "hidden",
        _ => {
            return Err(AppError::BadRequest(
                "Trạng thái phải là 'active', 'sold' hoặc 'hidden'".to_string(),
            ))
        }
    };

    let existing = sqlx::query("SELECT seller_id FROM market_items WHERE id = $1")
        .bind(item_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .ok_or_else(|| AppError::NotFound("Sản phẩm không tồn tại".to_string()))?;

    let seller_id: Uuid = existing.try_get("seller_id")?;
    if seller_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Bạn không có quyền cập nhật sản phẩm của người khác".to_string(),
        ));
    }

    sqlx::query("UPDATE market_items SET status = $2, updated_at = NOW() WHERE id = $1")
        .bind(item_id)
        .bind(next_status)
        .execute(&state.db.pg_pool)
        .await?;

    get_market_item_detail(State(state), Extension(auth), Path(item_id)).await
}

/// DELETE /api/v1/market/items/{id} -> Chính chủ xóa tin đăng bán
pub async fn delete_market_item(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(item_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<()>>)> {
    let existing = sqlx::query("SELECT seller_id FROM market_items WHERE id = $1")
        .bind(item_id)
        .fetch_optional(&state.db.pg_pool)
        .await?
        .ok_or_else(|| AppError::NotFound("Sản phẩm không tồn tại".to_string()))?;

    let seller_id: Uuid = existing.try_get("seller_id")?;
    if seller_id != auth.user_id {
        return Err(AppError::Forbidden(
            "Bạn không có quyền xóa tin đăng của người khác".to_string(),
        ));
    }

    sqlx::query("DELETE FROM market_items WHERE id = $1 AND seller_id = $2")
        .bind(item_id)
        .bind(auth.user_id)
        .execute(&state.db.pg_pool)
        .await?;

    Ok((StatusCode::OK, Json(ApiResponse::ok(()))))
}

/// POST /api/v1/market/upload-image -> Tải ảnh sản phẩm lên thư mục tĩnh `uploads/market/`
pub async fn upload_market_image(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    body: Bytes,
) -> AppResult<(StatusCode, Json<ApiResponse<UploadedMarketImageResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:market:upload_image:{}", auth.user_id),
        30,
        300,
        "Bạn tải lên ảnh sản phẩm quá nhanh. Vui lòng thử lại sau.",
    )
    .await?;

    let is_verified: bool = sqlx::query_scalar(
        "SELECT COALESCE(is_verified_real_user, FALSE) FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Tài khoản không tồn tại".to_string()))?;

    if !is_verified {
        return Err(AppError::Forbidden(
            "Chỉ tài khoản đã xác thực CCCD (Người dùng thực) mới được tải ảnh đăng bán sản phẩm."
                .to_string(),
        ));
    }

    if body.is_empty() {
        return Err(AppError::BadRequest("Dữ liệu ảnh trống".to_string()));
    }
    if body.len() > MAX_MARKET_IMAGE_BYTES {
        return Err(AppError::BadRequest(
            "Ảnh sản phẩm vượt quá giới hạn 1 MB".to_string(),
        ));
    }

    let img_type = DetectedMarketImageType::detect(&body).ok_or_else(|| {
        AppError::BadRequest("Định dạng ảnh không hợp lệ (chỉ hỗ trợ WebP, JPEG, PNG)".to_string())
    })?;

    let market_dir = state.config.upload_dir.join("market");
    tokio::fs::create_dir_all(&market_dir)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể tạo thư mục lưu ảnh chợ: {err}")))?;

    let filename = format!("{}-{}.{}", auth.user_id, Uuid::now_v7(), img_type.extension());
    let file_path = market_dir.join(&filename);
    tokio::fs::write(&file_path, &body)
        .await
        .map_err(|err| AppError::Internal(format!("Không thể lưu ảnh sản phẩm: {err}")))?;

    let url = format!("/uploads/market/{filename}");
    Ok((
        StatusCode::CREATED,
        Json(ApiResponse::ok(UploadedMarketImageResponse { url })),
    ))
}

/// GET /uploads/market/{filename} & /media/market/{filename}
pub async fn serve_market_upload(
    State(state): State<AppState>,
    Path(filename): Path<String>,
) -> AppResult<Response> {
    let Some(content_type) = validate_market_image_filename(&filename) else {
        return Err(AppError::BadRequest("Tên file không hợp lệ".to_string()));
    };

    let file_path = state.config.upload_dir.join("market").join(&filename);
    let file = match tokio::fs::File::open(&file_path).await {
        Ok(f) => f,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => {
            return Err(AppError::NotFound("Không tìm thấy ảnh sản phẩm".to_string()));
        }
        Err(err) => {
            return Err(AppError::Internal(format!("Không thể mở ảnh sản phẩm: {err}")));
        }
    };

    let content_len = file.metadata().await.map(|m| m.len()).ok();
    let stream = ReaderStream::new(file);
    let mut builder = Response::builder()
        .status(StatusCode::OK)
        .header(header::CONTENT_TYPE, HeaderValue::from_static(content_type))
        .header(
            header::CACHE_CONTROL,
            HeaderValue::from_static("private, max-age=86400"),
        );
    if let Some(len) = content_len
        && let Ok(len_val) = HeaderValue::from_str(&len.to_string())
    {
        builder = builder.header(header::CONTENT_LENGTH, len_val);
    }

    builder
        .body(Body::from_stream(stream))
        .map_err(|err| AppError::Internal(format!("Lỗi tạo stream ảnh sản phẩm: {err}")))
}

// =========================================================================
// PRO SELLER (BÁN CHUYÊN) & SELLER REVIEWS (ĐÁNH GIÁ 1-5 SAO)
// =========================================================================

#[derive(Debug, Deserialize)]
pub struct ApplyProSellerRequest {
    pub shop_name: String,
    pub shop_category: String,
    pub description: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProSellerStatusDto {
    #[serde(default = "default_seller_tier")]
    pub seller_tier: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shop_name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shop_category: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shop_description: Option<String>,
    #[serde(default)]
    pub is_verified: bool,
    #[serde(default)]
    pub seller_rating_avg: f64,
    #[serde(default)]
    pub seller_rating_count: i32,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub latest_application_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub latest_application_status: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub admin_note: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub created_at: Option<DateTime<Utc>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reviewed_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Deserialize)]
pub struct CreateSellerReviewRequest {
    #[serde(default)]
    pub item_id: Option<Uuid>,
    pub rating: i16,
    #[serde(default)]
    pub comment: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SellerReviewDto {
    pub id: Uuid,
    pub seller_id: Uuid,
    pub reviewer_id: Uuid,
    pub reviewer_username: String,
    pub reviewer_display_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reviewer_avatar_url: Option<String>,
    #[serde(default)]
    pub reviewer_is_verified: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub item_id: Option<Uuid>,
    pub rating: i16,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub comment: Option<String>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SellerReviewsResponse {
    pub seller_id: Uuid,
    #[serde(default)]
    pub seller_rating_avg: f64,
    #[serde(default)]
    pub seller_rating_count: i32,
    pub reviews: Vec<SellerReviewDto>,
}

async fn load_pro_seller_status(
    state: &AppState,
    user_id: Uuid,
) -> AppResult<ProSellerStatusDto> {
    let user_row = sqlx::query(
        "SELECT COALESCE(is_verified_real_user, FALSE) AS is_verified, \
                COALESCE(seller_tier, 'personal') AS seller_tier, \
                shop_name, shop_description, \
                COALESCE(seller_rating_avg, 0.0) AS seller_rating_avg, \
                COALESCE(seller_rating_count, 0) AS seller_rating_count \
         FROM users WHERE id = $1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Tài khoản không tồn tại".to_string()))?;

    let app_row = sqlx::query(
        "SELECT id, shop_name, shop_category, description, status, admin_note, created_at, reviewed_at \
         FROM pro_seller_applications \
         WHERE user_id = $1 \
         ORDER BY created_at DESC \
         LIMIT 1",
    )
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?;

    let user_shop_name: Option<String> = user_row.try_get("shop_name").ok().flatten();
    let user_shop_desc: Option<String> = user_row.try_get("shop_description").ok().flatten();

    let (latest_app_id, app_shop_name, app_category, app_desc, app_status, admin_note, created_at, reviewed_at) =
        if let Some(ar) = app_row {
            (
                ar.try_get("id").ok(),
                ar.try_get("shop_name").ok(),
                ar.try_get("shop_category").ok(),
                ar.try_get("description").ok(),
                ar.try_get("status").ok(),
                ar.try_get("admin_note").ok().flatten(),
                ar.try_get("created_at").ok(),
                ar.try_get("reviewed_at").ok().flatten(),
            )
        } else {
            (None, None, None, None, None, None, None, None)
        };

    Ok(ProSellerStatusDto {
        seller_tier: user_row
            .try_get::<String, _>("seller_tier")
            .unwrap_or_else(|_| "personal".to_string()),
        shop_name: user_shop_name.or(app_shop_name),
        shop_category: app_category,
        shop_description: user_shop_desc.or(app_desc),
        is_verified: user_row.try_get("is_verified").unwrap_or(false),
        seller_rating_avg: user_row.try_get("seller_rating_avg").unwrap_or(0.0),
        seller_rating_count: user_row.try_get("seller_rating_count").unwrap_or(0),
        latest_application_id: latest_app_id,
        latest_application_status: app_status,
        admin_note,
        created_at,
        reviewed_at,
    })
}

/// GET /api/v1/market/pro-seller/status
pub async fn get_pro_seller_status(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
) -> AppResult<(StatusCode, Json<ApiResponse<ProSellerStatusDto>>)> {
    let dto = load_pro_seller_status(&state, auth.user_id).await?;
    Ok((StatusCode::OK, Json(ApiResponse::ok(dto))))
}

/// POST /api/v1/market/pro-seller/apply
pub async fn apply_pro_seller(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Json(payload): Json<ApplyProSellerRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<ProSellerStatusDto>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:market:apply_pro:{}", auth.user_id),
        5,
        3600,
        "Bạn gửi yêu cầu nâng cấp bán chuyên quá nhiều lần. Vui lòng thử lại sau.",
    )
    .await?;

    let user_row = sqlx::query(
        "SELECT COALESCE(is_verified_real_user, FALSE) AS is_verified, \
                COALESCE(seller_tier, 'personal') AS seller_tier \
         FROM users WHERE id = $1",
    )
    .bind(auth.user_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::Unauthorized("Tài khoản không tồn tại".to_string()))?;

    let is_verified: bool = user_row.try_get("is_verified").unwrap_or(false);
    if !is_verified {
        return Err(AppError::Forbidden(
            "Bạn cần xác thực CCCD (Người dùng thực) trước khi đăng ký Bán chuyên.".to_string(),
        ));
    }

    let current_tier: String = user_row
        .try_get("seller_tier")
        .unwrap_or_else(|_| "personal".to_string());
    if current_tier == "pro" {
        return Err(AppError::BadRequest(
            "Tài khoản của bạn đã được kích hoạt Bán chuyên.".to_string(),
        ));
    }
    if current_tier == "pending_pro" {
        return Err(AppError::BadRequest(
            "Hồ sơ đăng ký Bán chuyên của bạn đang chờ Admin xét duyệt.".to_string(),
        ));
    }

    let shop_name = payload.shop_name.trim().to_string();
    if shop_name.is_empty() || shop_name.chars().count() > 100 {
        return Err(AppError::BadRequest(
            "Tên cửa hàng phải từ 1 đến 100 ký tự.".to_string(),
        ));
    }

    let shop_category = payload.shop_category.trim().to_string();
    if shop_category.is_empty() || shop_category.chars().count() > 60 {
        return Err(AppError::BadRequest(
            "Danh mục kinh doanh phải từ 1 đến 60 ký tự.".to_string(),
        ));
    }

    let description = payload.description.trim().to_string();
    if description.is_empty() || description.chars().count() > 2000 {
        return Err(AppError::BadRequest(
            "Mô tả cửa hàng phải từ 1 đến 2000 ký tự.".to_string(),
        ));
    }

    let mut tx = state.db.pg_pool.begin().await?;
    let app_id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO pro_seller_applications (id, user_id, shop_name, shop_category, description, status) \
         VALUES ($1, $2, $3, $4, $5, 'pending')",
    )
    .bind(app_id)
    .bind(auth.user_id)
    .bind(&shop_name)
    .bind(&shop_category)
    .bind(&description)
    .execute(&mut *tx)
    .await?;

    sqlx::query(
        "UPDATE users \
         SET seller_tier = 'pending_pro', shop_name = $2, shop_description = $3 \
         WHERE id = $1",
    )
    .bind(auth.user_id)
    .bind(&shop_name)
    .bind(&description)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;

    let dto = load_pro_seller_status(&state, auth.user_id).await?;
    Ok((StatusCode::CREATED, Json(ApiResponse::ok(dto))))
}

/// POST /api/v1/market/sellers/{seller_id}/reviews
pub async fn create_seller_review(
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    Path(seller_id): Path<Uuid>,
    Json(payload): Json<CreateSellerReviewRequest>,
) -> AppResult<(StatusCode, Json<ApiResponse<SellerReviewsResponse>>)> {
    crate::spam_guard::check_redis_rate_limit(
        &state,
        &format!("rl:market:review:{}", auth.user_id),
        10,
        3600,
        "Bạn đánh giá người bán quá nhiều lần trong thời gian ngắn.",
    )
    .await?;
    if seller_id == auth.user_id {
        return Err(AppError::BadRequest(
            "Không thể tự đánh giá chính mình.".to_string(),
        ));
    }

    if !(1..=5).contains(&payload.rating) {
        return Err(AppError::BadRequest(
            "Số sao đánh giá phải từ 1 đến 5.".to_string(),
        ));
    }

    let seller_exists: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM users WHERE id = $1")
            .bind(seller_id)
            .fetch_optional(&state.db.pg_pool)
            .await?;
    if seller_exists.is_none() {
        return Err(AppError::NotFound("Không tìm thấy người bán.".to_string()));
    }

    let clean_comment = payload
        .comment
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.chars().take(1000).collect::<String>());

    let mut tx = state.db.pg_pool.begin().await?;
    let review_id = Uuid::now_v7();

    let insert_res = sqlx::query(
        "INSERT INTO seller_reviews (id, seller_id, reviewer_id, item_id, rating, comment) \
         VALUES ($1, $2, $3, $4, $5, $6)",
    )
    .bind(review_id)
    .bind(seller_id)
    .bind(auth.user_id)
    .bind(payload.item_id)
    .bind(payload.rating)
    .bind(&clean_comment)
    .execute(&mut *tx)
    .await;

    if let Err(err) = insert_res {
        if let sqlx::Error::Database(db_err) = &err
            && db_err.code().as_deref() == Some("23505") {
                return Err(AppError::Conflict(
                    "Bạn đã đánh giá người bán này cho sản phẩm/giao dịch này rồi.".to_string(),
                ));
            }
        return Err(err.into());
    }

    let agg_row = sqlx::query(
        "SELECT COALESCE(AVG(rating)::DOUBLE PRECISION, 0.0) AS avg_rating, \
                COUNT(*)::INTEGER AS total_count \
         FROM seller_reviews WHERE seller_id = $1",
    )
    .bind(seller_id)
    .fetch_one(&mut *tx)
    .await?;

    let avg_rating: f64 = agg_row.try_get("avg_rating").unwrap_or(0.0);
    let total_count: i32 = agg_row.try_get("total_count").unwrap_or(0);

    sqlx::query(
        "UPDATE users SET seller_rating_avg = $2, seller_rating_count = $3 WHERE id = $1",
    )
    .bind(seller_id)
    .bind(avg_rating)
    .bind(total_count)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;

    let (_, Json(resp)) = list_seller_reviews(State(state), Extension(auth), Path(seller_id)).await?;
    Ok((StatusCode::CREATED, Json(resp)))
}

/// GET /api/v1/market/sellers/{seller_id}/reviews
pub async fn list_seller_reviews(
    State(state): State<AppState>,
    Extension(_auth): Extension<AuthenticatedUser>,
    Path(seller_id): Path<Uuid>,
) -> AppResult<(StatusCode, Json<ApiResponse<SellerReviewsResponse>>)> {
    let user_agg = sqlx::query(
        "SELECT COALESCE(seller_rating_avg, 0.0) AS seller_rating_avg, \
                COALESCE(seller_rating_count, 0) AS seller_rating_count \
         FROM users WHERE id = $1",
    )
    .bind(seller_id)
    .fetch_optional(&state.db.pg_pool)
    .await?
    .ok_or_else(|| AppError::NotFound("Không tìm thấy người bán.".to_string()))?;

    let rows = sqlx::query(
        "SELECT r.id, r.seller_id, r.reviewer_id, r.item_id, r.rating, r.comment, r.created_at, \
                u.username AS reviewer_username, \
                u.display_name AS reviewer_display_name, \
                u.avatar_url AS reviewer_avatar_url, \
                COALESCE(u.is_verified_real_user, FALSE) AS reviewer_is_verified \
         FROM seller_reviews r \
         INNER JOIN users u ON u.id = r.reviewer_id \
         WHERE r.seller_id = $1 \
         ORDER BY r.created_at DESC \
         LIMIT 50",
    )
    .bind(seller_id)
    .fetch_all(&state.db.pg_pool)
    .await?;

    let mut reviews = Vec::with_capacity(rows.len());
    for row in rows {
        reviews.push(SellerReviewDto {
            id: row.try_get("id")?,
            seller_id: row.try_get("seller_id")?,
            reviewer_id: row.try_get("reviewer_id")?,
            reviewer_username: row.try_get("reviewer_username")?,
            reviewer_display_name: row.try_get("reviewer_display_name")?,
            reviewer_avatar_url: row.try_get("reviewer_avatar_url").ok().flatten(),
            reviewer_is_verified: row.try_get("reviewer_is_verified").unwrap_or(false),
            item_id: row.try_get("item_id").ok().flatten(),
            rating: row.try_get("rating")?,
            comment: row.try_get("comment").ok().flatten(),
            created_at: row.try_get("created_at")?,
        });
    }

    Ok((
        StatusCode::OK,
        Json(ApiResponse::ok(SellerReviewsResponse {
            seller_id,
            seller_rating_avg: user_agg.try_get("seller_rating_avg").unwrap_or(0.0),
            seller_rating_count: user_agg.try_get("seller_rating_count").unwrap_or(0),
            reviews,
        })),
    ))
}
