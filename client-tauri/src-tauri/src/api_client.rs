use std::{
    io::Read,
    sync::{Arc, RwLock},
    time::Duration,
};

use chrono::{DateTime, NaiveDate, Utc};
use hmac::{Hmac, Mac};
use obfstr::obfstr;
use rand::{RngCore, rngs::OsRng};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use serde::{Serialize, de::DeserializeOwned};
use sha2::{Digest, Sha256};
use shared_types::{
    AnniversaryDto, ApiResponse, AuthResponse, BlockUserRequest, BlockedUserDto, ChangePasswordRequest,
    CoupleInfoDto, CoupleMemoriesResponse, CoupleMemoryDto, CoupleStatusResponse,
    CreateAnniversaryRequest, CreateCommentRequest, CreateCoupleMemoryRequest, CreateCoupleRequest,
    CreatePostRequest, CreateSharedMemoryRequest, DeleteAccountRequest, FeedPageResponse,
    FeedPostDto, FriendItemDto, FriendRequestDto, FriendRequestsListDto,
    JoinCoupleRequest, LoginRequest, LogoutRequest, LogoutResponse,
    MarkMessagesReadResponse, MessageHistoryResponse, PostCommentDto, ReactPostRequest,
    ReactPostResponse, RefreshTokenRequest, RegisterRequest, RespondFriendRequestInput,
    RespondFriendRequestResult, SendFriendRequestInput, SharedMemoriesPage, SharedMemoryDto,
    UpdateAnniveDateRequest,
    UpdateCoupleSettingsRequest, UpdateMoodRequest, UpdateProfileRequest, UploadedMediaResponse,
    UserContactDto, UserMoodDto, UserProfile, UserSearchResultDto, UserSessionDto,
};
use crate::device_profiler::{
    HardwareTelemetry, TelemetryPingRequest, TelemetryPingResponse, VerifyKeyRequest,
    VerifyKeyResponse,
};
use thiserror::Error;
use tokio::sync::Mutex as AsyncMutex;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::http::Request as WsHttpRequest;
use uuid::Uuid;

use crate::{
    core_vault::SharedVault,
    crypto_identity::{CryptoIdentity, SessionStore},
};

type HmacSha256 = Hmac<Sha256>;

const ZSTD_COMPRESSION_LEVEL: i32 = 3;
const ZSTD_MIN_REQUEST_BYTES: usize = 1024;
const ZSTD_MAX_DECOMPRESSED_RESPONSE_BYTES: usize = 8 * 1024 * 1024;

#[derive(Debug, Error)]
pub enum ApiClientError {
    #[error("HTTP client build error: {0}")]
    ClientInit(#[from] reqwest::Error),

    #[error("payload serialization failed: {0}")]
    Serialization(#[from] serde_json::Error),

    #[error("HMAC signing error: {0}")]
    Signing(String),

    #[error("invalid HTTP header: {0}")]
    InvalidHeader(String),

    #[error("invalid WebSocket URL: {0}")]
    InvalidWsUrl(String),
}

#[derive(Clone, Copy)]
enum AuthBearer<'a> {
    None,
    Gate(&'a str),
    Access(&'a str),
}

impl<'a> AuthBearer<'a> {
    fn as_str(self) -> Option<&'a str> {
        match self {
            Self::None => None,
            Self::Gate(tok) | Self::Access(tok) => Some(tok),
        }
    }

    fn access_token(self) -> Option<&'a str> {
        match self {
            Self::Access(tok) => Some(tok),
            Self::None | Self::Gate(_) => None,
        }
    }
}

pub struct ApiClient {
    http: reqwest::Client,
    vault: SharedVault,
    identity: Arc<CryptoIdentity>,
    session: Arc<SessionStore>,
    refresh_lock: AsyncMutex<()>,
    custom_base_url: RwLock<Option<String>>,
}

impl ApiClient {
    pub fn new(
        vault: SharedVault,
        identity: Arc<CryptoIdentity>,
        session: Arc<SessionStore>,
    ) -> Result<Self, ApiClientError> {
        let http = reqwest::Client::builder()
            .use_rustls_tls()
            .connect_timeout(Duration::from_secs(10))
            .timeout(Duration::from_secs(20))
            .build()?;

        Ok(Self {
            http,
            vault,
            identity,
            session,
            refresh_lock: AsyncMutex::new(()),
            custom_base_url: RwLock::new(None),
        })
    }

    pub fn set_custom_server_url(&self, url: Option<String>) {
        if let Ok(mut lock) = self.custom_base_url.write() {
            *lock = url
                .map(|u| u.trim().trim_end_matches('/').to_string())
                .filter(|u| !u.is_empty());
        }
    }

    pub fn api_base_url(&self) -> String {
        if let Some(custom) = self.custom_base_url.read().ok().as_deref().and_then(|l| l.as_ref()) {
            return custom.clone();
        }
        self.vault.api_base_url().trim_end_matches('/').to_string()
    }

    /// Returns a currently valid access token, transparently exchanging the stored
    /// refresh token via `POST /api/v1/auth/refresh` if the access token has expired.
    pub async fn ensure_fresh_access_token(&self) -> Option<String> {
        if let Ok(Some(token)) = self.session.active_access_token() {
            return Some(token);
        }
        self.try_refresh_after_401("").await
    }

    pub async fn refresh_tokens(&self, refresh_token: String) -> ApiResponse<AuthResponse> {
        let path = obfstr!("/api/v1/auth/refresh").to_string();
        let payload = RefreshTokenRequest {
            refresh_token,
            device_id: Some(self.identity.device_id().to_string()),
            device_model: None,
        };
        self.send_signed_json_once(reqwest::Method::POST, &path, None, &payload)
            .await
            .1
    }

    pub async fn logout(
        &self,
        access_token: &str,
        refresh_token: Option<String>,
    ) -> ApiResponse<LogoutResponse> {
        let path = obfstr!("/api/v1/auth/logout").to_string();
        let payload = LogoutRequest { refresh_token };
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            &payload,
        )
        .await
    }

    async fn try_refresh_after_401(&self, expired_access_token: &str) -> Option<String> {
        let _guard = self.refresh_lock.lock().await;

        // If a concurrent task already refreshed the access token, reuse it immediately.
        if let Ok(Some(current)) = self.session.active_access_token()
            && !expired_access_token.is_empty()
            && current != expired_access_token
        {
            return Some(current);
        }

        let refresh_token = self.session.active_refresh_token().ok().flatten()?;
        let resp = self.refresh_tokens(refresh_token).await;

        if resp.success
            && let Some(auth_data) = resp.data
        {
            let new_access = auth_data.access_token.clone();
            let session_save = Arc::clone(&self.session);
            let save_res =
                tokio::task::spawn_blocking(move || session_save.save_auth(&auth_data)).await;
            if let Ok(Ok(())) = save_res {
                return Some(new_access);
            }
            log::error!("Failed to persist refreshed auth tokens");
            return None;
        }

        let err_code = resp.error_code.as_deref().unwrap_or("");
        if err_code == "ERR_UNAUTHORIZED" || err_code == "ERR_DEVICE_MISMATCH" {
            log::warn!("Refresh token rejected ({err_code}); clearing local auth session");
            let session_clear = Arc::clone(&self.session);
            let _ = tokio::task::spawn_blocking(move || session_clear.clear_auth()).await;
        }

        None
    }

    pub async fn verify_access_key(
        &self,
        access_key: String,
        hardware_info: HardwareTelemetry,
    ) -> ApiResponse<VerifyKeyResponse> {
        let path = obfstr!("/api/v1/gate/verify-key").to_string();
        let payload = VerifyKeyRequest {
            access_key,
            device_id: self.identity.device_id().to_string(),
            hardware_info: Some(hardware_info),
        };

        self.send_signed_json(reqwest::Method::POST, &path, AuthBearer::None, &payload)
            .await
    }

    pub async fn send_telemetry_ping(
        &self,
        payload: &TelemetryPingRequest,
    ) -> ApiResponse<TelemetryPingResponse> {
        let path = obfstr!("/api/v1/gate/telemetry-ping").to_string();
        self.send_signed_json(reqwest::Method::POST, &path, AuthBearer::None, payload)
            .await
    }

    pub async fn register(
        &self,
        gate_token: &str,
        username: String,
        display_name: String,
        password: String,
    ) -> ApiResponse<AuthResponse> {
        let path = obfstr!("/api/v1/auth/register").to_string();
        let payload = RegisterRequest {
            username,
            display_name,
            password,
            public_key_x25519: self.identity.public_key_x25519_b64(),
            accepted_terms_version: None,
            device_id: Some(self.identity.device_id().to_string()),
            device_model: None,
        };

        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Gate(gate_token),
            &payload,
        )
        .await
    }

    pub async fn login(
        &self,
        gate_token: &str,
        username: String,
        password: String,
    ) -> ApiResponse<AuthResponse> {
        let path = obfstr!("/api/v1/auth/login").to_string();
        let payload = LoginRequest {
            username,
            password,
            public_key_x25519: self.identity.public_key_x25519_b64(),
            accepted_terms_version: None,
            device_id: Some(self.identity.device_id().to_string()),
            device_model: None,
        };

        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Gate(gate_token),
            &payload,
        )
        .await
    }

    pub async fn search_users(
        &self,
        access_token: &str,
        query: &str,
    ) -> ApiResponse<Vec<UserContactDto>> {
        let encoded_q = {
            url::form_urlencoded::Serializer::new(String::new())
                .append_pair("q", query.trim())
                .finish()
        };
        let path = format!("{}?{encoded_q}", obfstr!("/api/v1/users/search"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn get_user_contact(
        &self,
        access_token: &str,
        user_id: Uuid,
    ) -> ApiResponse<UserContactDto> {
        let path = format!("{}/{user_id}", obfstr!("/api/v1/users"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn get_user_mood(
        &self,
        access_token: &str,
        user_id: Option<Uuid>,
    ) -> ApiResponse<Option<UserMoodDto>> {
        let path = match user_id {
            Some(uid) => format!("{}/{}", obfstr!("/api/v1/user/mood"), uid),
            None => obfstr!("/api/v1/user/mood").to_string(),
        };
        self.get_signed_json(&path, access_token).await
    }

    pub async fn update_user_mood(
        &self,
        access_token: &str,
        payload: &UpdateMoodRequest,
    ) -> ApiResponse<UserMoodDto> {
        let path = obfstr!("/api/v1/user/mood").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn get_messages(
        &self,
        access_token: &str,
        peer_id: Uuid,
        before: Option<DateTime<Utc>>,
        limit: usize,
    ) -> ApiResponse<MessageHistoryResponse> {
        let qs = {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair("limit", &limit.clamp(1, 100).to_string());
            if let Some(before_ts) = before {
                serializer.append_pair("before", &before_ts.to_rfc3339());
            }
            serializer.finish()
        };
        let path = format!("{}/{peer_id}?{qs}", obfstr!("/api/v1/messages"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn mark_messages_read(
        &self,
        access_token: &str,
        peer_id: Uuid,
    ) -> ApiResponse<MarkMessagesReadResponse> {
        let path = format!(
            "{}/{peer_id}{}",
            obfstr!("/api/v1/messages"),
            obfstr!("/read")
        );
        self.post_signed_bytes(&path, access_token, obfstr!("application/json"), Vec::new())
            .await
    }

    /// Downloads protected media (`/media/couple/...` or `/uploads/posts/...`) using full
    /// Zero-Trust HMAC signing + JWT Bearer auth with automatic 401 token refresh retry.
    pub async fn fetch_signed_media(
        &self,
        relative_path: &str,
    ) -> Result<(Vec<u8>, String), String> {
        let normalized_path = if relative_path.starts_with('/') {
            relative_path.to_string()
        } else {
            format!("/{relative_path}")
        };

        let mut token = self
            .ensure_fresh_access_token()
            .await
            .ok_or_else(|| "Missing active authentication session".to_string())?;

        for attempt in 0..2 {
            let headers = self
                .build_zero_trust_headers(obfstr!("GET"), &normalized_path, &[], Some(&token), None)
                .map_err(|err| err.to_string())?;

            let url = format!("{}{}", self.api_base_url(), normalized_path);
            let response = self
                .http
                .get(&url)
                .headers(headers)
                .send()
                .await
                .map_err(|err| err.to_string())?;

            if response.status() == reqwest::StatusCode::UNAUTHORIZED
                && attempt == 0
                && let Some(refreshed) = self.try_refresh_after_401(&token).await
            {
                token = refreshed;
                continue;
            }

            if !response.status().is_success() {
                return Err(format!("HTTP {}", response.status().as_u16()));
            }

            let content_type = response
                .headers()
                .get(reqwest::header::CONTENT_TYPE)
                .and_then(|v| v.to_str().ok())
                .map(|s| {
                    s.split(';')
                        .next()
                        .unwrap_or("image/webp")
                        .trim()
                        .to_string()
                })
                .unwrap_or_else(|| "image/webp".to_string());

            let bytes = response
                .bytes()
                .await
                .map_err(|err| err.to_string())?
                .to_vec();

            return Ok((bytes, content_type));
        }

        Err("HTTP 401".to_string())
    }

    // ==========================================
    // COUPLE MODE (INLOVE) API METHODS
    // ==========================================

    pub async fn get_couple_status(&self, access_token: &str) -> ApiResponse<CoupleStatusResponse> {
        let path = obfstr!("/api/v1/couple/status").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn create_couple(
        &self,
        access_token: &str,
        payload: &CreateCoupleRequest,
    ) -> ApiResponse<CoupleStatusResponse> {
        let path = obfstr!("/api/v1/couple/create").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn join_couple(
        &self,
        access_token: &str,
        payload: &JoinCoupleRequest,
    ) -> ApiResponse<CoupleStatusResponse> {
        let path = obfstr!("/api/v1/couple/join").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn update_couple_settings(
        &self,
        access_token: &str,
        payload: &UpdateCoupleSettingsRequest,
    ) -> ApiResponse<CoupleInfoDto> {
        let path = obfstr!("/api/v1/couple/settings").to_string();
        self.send_signed_json(
            reqwest::Method::PATCH,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn list_anniversaries(
        &self,
        access_token: &str,
    ) -> ApiResponse<Vec<AnniversaryDto>> {
        let path = obfstr!("/api/v1/couple/anniversaries").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn create_anniversary(
        &self,
        access_token: &str,
        payload: &CreateAnniversaryRequest,
    ) -> ApiResponse<AnniversaryDto> {
        let path = obfstr!("/api/v1/couple/anniversaries").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn update_annive_date(
        &self,
        access_token: &str,
        payload: &UpdateAnniveDateRequest,
    ) -> ApiResponse<CoupleInfoDto> {
        let path = obfstr!("/api/v1/couple/annive-date").to_string();
        self.send_signed_json(
            reqwest::Method::PUT,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn delete_anniversary(
        &self,
        access_token: &str,
        id: Uuid,
    ) -> ApiResponse<bool> {
        let path = format!("{}/{}", obfstr!("/api/v1/couple/anniversaries"), id);
        self.send_signed_json(
            reqwest::Method::DELETE,
            &path,
            AuthBearer::Access(access_token),
            &serde_json::Value::Null,
        )
        .await
    }

    pub async fn upload_couple_memory_image(
        &self,
        access_token: &str,
        webp_bytes: Vec<u8>,
    ) -> ApiResponse<UploadedMediaResponse> {
        let path = obfstr!("/api/v1/couple/memories/upload").to_string();
        self.post_signed_bytes(&path, access_token, obfstr!("image/webp"), webp_bytes)
            .await
    }

    pub async fn create_couple_memory(
        &self,
        access_token: &str,
        payload: &CreateCoupleMemoryRequest,
    ) -> ApiResponse<CoupleMemoryDto> {
        let path = obfstr!("/api/v1/couple/memories").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn get_couple_memories(
        &self,
        access_token: &str,
        before_date: Option<NaiveDate>,
        before: Option<DateTime<Utc>>,
        limit: usize,
    ) -> ApiResponse<CoupleMemoriesResponse> {
        let qs = {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair("limit", &limit.clamp(1, 100).to_string());
            if let Some(d) = before_date {
                serializer.append_pair("before_date", &d.to_string());
            }
            if let Some(before_ts) = before {
                serializer.append_pair("before", &before_ts.to_rfc3339());
            }
            serializer.finish()
        };
        let path = format!("{}?{qs}", obfstr!("/api/v1/couple/memories"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn get_shared_memories(
        &self,
        access_token: &str,
        before_date: Option<NaiveDate>,
        before: Option<DateTime<Utc>>,
        limit: usize,
    ) -> ApiResponse<SharedMemoriesPage> {
        let qs = {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair("limit", &limit.clamp(1, 100).to_string());
            if let Some(d) = before_date {
                serializer.append_pair("before_date", &d.to_string());
            }
            if let Some(before_ts) = before {
                serializer.append_pair("before", &before_ts.to_rfc3339());
            }
            serializer.finish()
        };
        let path = format!("{}?{qs}", obfstr!("/api/v1/memories"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn create_shared_memory(
        &self,
        access_token: &str,
        payload: &CreateSharedMemoryRequest,
    ) -> ApiResponse<SharedMemoryDto> {
        let path = obfstr!("/api/v1/memories").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn delete_shared_memory(
        &self,
        access_token: &str,
        id: Uuid,
    ) -> ApiResponse<bool> {
        let path = format!("{}/{}", obfstr!("/api/v1/memories"), id);
        self.send_signed_json(
            reqwest::Method::DELETE,
            &path,
            AuthBearer::Access(access_token),
            &serde_json::Value::Null,
        )
        .await
    }

    pub async fn breakup_couple(&self, access_token: &str) -> ApiResponse<CoupleStatusResponse> {
        let path = obfstr!("/api/v1/couple/breakup").to_string();
        self.post_signed_bytes(&path, access_token, obfstr!("application/json"), Vec::new())
            .await
    }

    // ==========================================
    // SOCIAL FEED API METHODS
    // ==========================================

    pub async fn upload_post_image(
        &self,
        access_token: &str,
        webp_bytes: Vec<u8>,
    ) -> ApiResponse<UploadedMediaResponse> {
        let path = obfstr!("/api/v1/posts/upload-image").to_string();
        self.post_signed_bytes(&path, access_token, obfstr!("image/webp"), webp_bytes)
            .await
    }

    pub async fn create_post(
        &self,
        access_token: &str,
        payload: &CreatePostRequest,
    ) -> ApiResponse<FeedPostDto> {
        let path = obfstr!("/api/v1/posts").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn get_feed(
        &self,
        access_token: &str,
        before_ts: Option<DateTime<Utc>>,
        before_id: Option<Uuid>,
        limit: usize,
    ) -> ApiResponse<FeedPageResponse> {
        let qs = {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair("limit", &limit.clamp(1, 50).to_string());
            if let (Some(ts), Some(id)) = (before_ts, before_id) {
                serializer.append_pair("before_ts", &ts.to_rfc3339());
                serializer.append_pair("before_id", &id.to_string());
            }
            serializer.finish()
        };
        let path = format!("{}?{qs}", obfstr!("/api/v1/posts/feed"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn get_user_posts(
        &self,
        access_token: &str,
        author_id: Uuid,
        before_ts: Option<DateTime<Utc>>,
        before_id: Option<Uuid>,
        limit: usize,
    ) -> ApiResponse<FeedPageResponse> {
        let qs = {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair("limit", &limit.clamp(1, 50).to_string());
            serializer.append_pair("author_id", &author_id.to_string());
            if let (Some(ts), Some(id)) = (before_ts, before_id) {
                serializer.append_pair("before_ts", &ts.to_rfc3339());
                serializer.append_pair("before_id", &id.to_string());
            }
            serializer.finish()
        };
        let path = format!("{}?{qs}", obfstr!("/api/v1/posts/feed"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn react_post(
        &self,
        access_token: &str,
        post_id: Uuid,
        payload: &ReactPostRequest,
    ) -> ApiResponse<ReactPostResponse> {
        let path = format!(
            "{}/{post_id}{}",
            obfstr!("/api/v1/posts"),
            obfstr!("/react")
        );
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn unreact_post(
        &self,
        access_token: &str,
        post_id: Uuid,
    ) -> ApiResponse<ReactPostResponse> {
        let path = format!(
            "{}/{post_id}{}",
            obfstr!("/api/v1/posts"),
            obfstr!("/react")
        );
        self.delete_signed_json(&path, access_token).await
    }

    pub async fn get_post_comments(
        &self,
        access_token: &str,
        post_id: Uuid,
    ) -> ApiResponse<Vec<PostCommentDto>> {
        let path = format!(
            "{}/{post_id}{}",
            obfstr!("/api/v1/posts"),
            obfstr!("/comments")
        );
        self.get_signed_json(&path, access_token).await
    }

    pub async fn create_post_comment(
        &self,
        access_token: &str,
        post_id: Uuid,
        payload: &CreateCommentRequest,
    ) -> ApiResponse<PostCommentDto> {
        let path = format!(
            "{}/{post_id}{}",
            obfstr!("/api/v1/posts"),
            obfstr!("/comments")
        );
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    // ==========================================
    // USER PROFILE, SESSIONS & SECURITY METHODS
    // ==========================================

    pub async fn get_my_profile(&self, access_token: &str) -> ApiResponse<UserProfile> {
        let path = obfstr!("/api/v1/users/me").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn get_user_profile(
        &self,
        access_token: &str,
        user_id: Uuid,
    ) -> ApiResponse<UserProfile> {
        let path = format!("{}/{}", obfstr!("/api/v1/users"), user_id);
        self.get_signed_json(&path, access_token).await
    }

    pub async fn update_my_profile(
        &self,
        access_token: &str,
        payload: &UpdateProfileRequest,
    ) -> ApiResponse<UserProfile> {
        let path = obfstr!("/api/v1/users/profile").to_string();
        self.send_signed_json(
            reqwest::Method::PATCH,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn upload_avatar(
        &self,
        access_token: &str,
        image_bytes: Vec<u8>,
    ) -> ApiResponse<UploadedMediaResponse> {
        let path = obfstr!("/api/v1/users/avatar").to_string();
        self.post_signed_bytes(&path, access_token, obfstr!("image/webp"), image_bytes)
            .await
    }

    pub async fn upload_cover(
        &self,
        access_token: &str,
        image_bytes: Vec<u8>,
    ) -> ApiResponse<UploadedMediaResponse> {
        let path = obfstr!("/api/v1/users/cover").to_string();
        self.post_signed_bytes(&path, access_token, obfstr!("image/webp"), image_bytes)
            .await
    }

    pub async fn change_password(
        &self,
        access_token: &str,
        payload: &ChangePasswordRequest,
    ) -> ApiResponse<bool> {
        let path = obfstr!("/api/v1/users/change-password").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    pub async fn list_sessions(&self, access_token: &str) -> ApiResponse<Vec<UserSessionDto>> {
        let path = obfstr!("/api/v1/users/sessions").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn revoke_session(&self, access_token: &str, session_id: Uuid) -> ApiResponse<bool> {
        let path = format!("{}/{session_id}", obfstr!("/api/v1/users/sessions"));
        self.delete_signed_json(&path, access_token).await
    }

    pub async fn list_blocked_users(&self, access_token: &str) -> ApiResponse<Vec<BlockedUserDto>> {
        let path = obfstr!("/api/v1/users/blocks").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn block_user(
        &self,
        access_token: &str,
        target_user_id: Uuid,
    ) -> ApiResponse<bool> {
        let path = obfstr!("/api/v1/users/blocks").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            &BlockUserRequest { target_user_id },
        )
        .await
    }

    pub async fn unblock_user(
        &self,
        access_token: &str,
        target_user_id: Uuid,
    ) -> ApiResponse<bool> {
        let path = format!("{}/{target_user_id}", obfstr!("/api/v1/users/blocks"));
        self.delete_signed_json(&path, access_token).await
    }

    pub async fn delete_account(
        &self,
        access_token: &str,
        payload: &DeleteAccountRequest,
    ) -> ApiResponse<bool> {
        let path = obfstr!("/api/v1/users/delete-account").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            payload,
        )
        .await
    }

    // ==========================================
    // FRIENDSHIP & PAIRING APIs
    // ==========================================

    pub async fn search_friends(
        &self,
        access_token: &str,
        query: &str,
    ) -> ApiResponse<Vec<UserSearchResultDto>> {
        let encoded_q = {
            url::form_urlencoded::Serializer::new(String::new())
                .append_pair("q", query.trim())
                .finish()
        };
        let path = format!("{}?{encoded_q}", obfstr!("/api/v1/friends/search"));
        self.get_signed_json(&path, access_token).await
    }

    pub async fn send_friend_request(
        &self,
        access_token: &str,
        target_user_id: Uuid,
        relation_type: Option<String>,
    ) -> ApiResponse<FriendRequestDto> {
        let payload = SendFriendRequestInput {
            target_user_id,
            relation_type: relation_type.unwrap_or_else(|| "friend".to_string()),
        };
        let path = obfstr!("/api/v1/friends/request").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            &payload,
        )
        .await
    }

    pub async fn list_friend_requests(
        &self,
        access_token: &str,
    ) -> ApiResponse<FriendRequestsListDto> {
        let path = obfstr!("/api/v1/friends/requests").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn respond_friend_request(
        &self,
        access_token: &str,
        request_id: Uuid,
        action: &str,
    ) -> ApiResponse<RespondFriendRequestResult> {
        let payload = RespondFriendRequestInput {
            request_id,
            action: action.to_string(),
        };
        let path = obfstr!("/api/v1/friends/respond").to_string();
        self.send_signed_json(
            reqwest::Method::POST,
            &path,
            AuthBearer::Access(access_token),
            &payload,
        )
        .await
    }

    pub async fn list_friends(&self, access_token: &str) -> ApiResponse<Vec<FriendItemDto>> {
        let path = obfstr!("/api/v1/friends").to_string();
        self.get_signed_json(&path, access_token).await
    }

    pub async fn delete_friend(&self, access_token: &str, friend_id: &str) -> ApiResponse<bool> {
        let path = format!("{}/{friend_id}", obfstr!("/api/v1/friends"));
        self.delete_signed_json(&path, access_token).await
    }

    pub fn build_signed_ws_request(
        &self,
        access_token: &str,
    ) -> Result<WsHttpRequest<()>, ApiClientError> {
        let path = obfstr!("/api/v1/ws").to_string();
        let trimmed = self.api_base_url();

        let ws_base = if let Some(rest) = trimmed.strip_prefix("https://") {
            format!("wss://{rest}")
        } else if let Some(rest) = trimmed.strip_prefix("http://") {
            format!("ws://{rest}")
        } else {
            return Err(ApiClientError::InvalidWsUrl(
                "api_base_url must start with http:// or https://".to_string(),
            ));
        };

        let ws_url = format!("{ws_base}{path}");
        let mut request = ws_url
            .into_client_request()
            .map_err(|err| ApiClientError::InvalidWsUrl(err.to_string()))?;

        let signed = self.sign_headers(obfstr!("GET"), &path, &[], Some(access_token))?;
        let req_headers = request.headers_mut();

        for (k, v) in signed {
            let name =
                tokio_tungstenite::tungstenite::http::header::HeaderName::from_bytes(k.as_bytes())
                    .map_err(|err| ApiClientError::InvalidHeader(err.to_string()))?;
            let value = tokio_tungstenite::tungstenite::http::header::HeaderValue::from_str(&v)
                .map_err(|err| ApiClientError::InvalidHeader(err.to_string()))?;
            req_headers.insert(name, value);
        }

        Ok(request)
    }

    async fn delete_signed_json<Resp>(&self, path: &str, bearer_token: &str) -> ApiResponse<Resp>
    where
        Resp: DeserializeOwned,
    {
        let mut current_token = bearer_token.to_string();
        for attempt in 0..2 {
            let headers = match self.build_zero_trust_headers(
                obfstr!("DELETE"),
                path,
                &[],
                Some(&current_token),
                None,
            ) {
                Ok(h) => h,
                Err(err) => {
                    log::error!("Failed to sign Zero-Trust DELETE request: {err}");
                    return ApiResponse::err(
                        "ERR_CLIENT_SIGNING",
                        "Failed to sign request headers",
                    );
                }
            };

            let url = format!("{}{}", self.api_base_url(), path);
            let response = match self.http.delete(&url).headers(headers).send().await {
                Ok(resp) => resp,
                Err(err) => {
                    log::warn!("Network DELETE request failed for {path}: {err}");
                    return ApiResponse::err(
                        "ERR_NETWORK",
                        "Cannot reach server. Please check your connection.",
                    );
                }
            };

            let status = response.status();
            let parsed = decode_api_response(path, response).await;
            if attempt == 0
                && is_token_expired_response(status, &parsed)
                && let Some(fresh) = self.try_refresh_after_401(&current_token).await
            {
                current_token = fresh;
                continue;
            }
            return parsed;
        }

        ApiResponse::err("ERR_UNAUTHORIZED", "Authentication session expired")
    }

    async fn get_signed_json<Resp>(&self, path: &str, bearer_token: &str) -> ApiResponse<Resp>
    where
        Resp: DeserializeOwned,
    {
        let mut current_token = bearer_token.to_string();
        for attempt in 0..2 {
            let headers = match self.build_zero_trust_headers(
                obfstr!("GET"),
                path,
                &[],
                Some(&current_token),
                None,
            ) {
                Ok(h) => h,
                Err(err) => {
                    log::error!("Failed to sign Zero-Trust GET request: {err}");
                    return ApiResponse::err(
                        "ERR_CLIENT_SIGNING",
                        "Failed to sign request headers",
                    );
                }
            };

            let url = format!("{}{}", self.api_base_url(), path);
            let response = match self.http.get(&url).headers(headers).send().await {
                Ok(resp) => resp,
                Err(err) => {
                    log::warn!("Network GET request failed for {path}: {err}");
                    return ApiResponse::err(
                        "ERR_NETWORK",
                        "Cannot reach server. Please check your connection.",
                    );
                }
            };

            let status = response.status();
            let parsed = decode_api_response(path, response).await;
            if attempt == 0
                && is_token_expired_response(status, &parsed)
                && let Some(fresh) = self.try_refresh_after_401(&current_token).await
            {
                current_token = fresh;
                continue;
            }
            return parsed;
        }

        ApiResponse::err("ERR_UNAUTHORIZED", "Authentication session expired")
    }

    async fn send_signed_json_once<Req, Resp>(
        &self,
        method: reqwest::Method,
        path: &str,
        bearer_token: Option<&str>,
        payload: &Req,
    ) -> (reqwest::StatusCode, ApiResponse<Resp>)
    where
        Req: Serialize,
        Resp: DeserializeOwned,
    {
        let raw_body_bytes = match serde_json::to_vec(payload) {
            Ok(bytes) => bytes,
            Err(err) => {
                log::error!("Failed to serialize request payload: {err}");
                return (
                    reqwest::StatusCode::BAD_REQUEST,
                    ApiResponse::err("ERR_CLIENT_SERIALIZE", "Failed to encode request payload"),
                );
            }
        };

        // Zstd level 3 compression for large outgoing JSON payloads to save 4G bandwidth
        let (body_bytes, used_zstd) = if raw_body_bytes.len() >= ZSTD_MIN_REQUEST_BYTES {
            match zstd::bulk::compress(&raw_body_bytes, ZSTD_COMPRESSION_LEVEL) {
                Ok(compressed) if compressed.len() < raw_body_bytes.len() => (compressed, true),
                _ => (raw_body_bytes, false),
            }
        } else {
            (raw_body_bytes, false)
        };

        let mut headers = match self.build_zero_trust_headers(
            method.as_str(),
            path,
            &body_bytes,
            bearer_token,
            Some(obfstr!("application/json")),
        ) {
            Ok(h) => h,
            Err(err) => {
                log::error!("Failed to sign Zero-Trust request: {err}");
                return (
                    reqwest::StatusCode::INTERNAL_SERVER_ERROR,
                    ApiResponse::err("ERR_CLIENT_SIGNING", "Failed to sign request headers"),
                );
            }
        };

        if used_zstd
            && let Err(err) = insert_header(&mut headers, obfstr!("content-encoding"), "zstd")
        {
            log::error!("Failed to attach content-encoding header: {err}");
            return (
                reqwest::StatusCode::INTERNAL_SERVER_ERROR,
                ApiResponse::err("ERR_CLIENT_SIGNING", "Failed to build request headers"),
            );
        }

        let url = format!("{}{}", self.api_base_url(), path);
        let response = match self
            .http
            .request(method, &url)
            .headers(headers)
            .body(body_bytes)
            .send()
            .await
        {
            Ok(resp) => resp,
            Err(err) => {
                log::warn!("Network request failed for {path}: {err}");
                return (
                    reqwest::StatusCode::SERVICE_UNAVAILABLE,
                    ApiResponse::err(
                        "ERR_NETWORK",
                        "Cannot reach server. Please check your connection.",
                    ),
                );
            }
        };

        let status = response.status();
        let parsed = decode_api_response(path, response).await;
        (status, parsed)
    }

    async fn send_signed_json<Req, Resp>(
        &self,
        method: reqwest::Method,
        path: &str,
        bearer: AuthBearer<'_>,
        payload: &Req,
    ) -> ApiResponse<Resp>
    where
        Req: Serialize,
        Resp: DeserializeOwned,
    {
        let (status, parsed) = self
            .send_signed_json_once(method.clone(), path, bearer.as_str(), payload)
            .await;

        if let Some(used_access_token) = bearer.access_token()
            && is_token_expired_response(status, &parsed)
            && let Some(fresh) = self.try_refresh_after_401(used_access_token).await
        {
            let (_, retried) = self
                .send_signed_json_once(method, path, Some(&fresh), payload)
                .await;
            return retried;
        }

        parsed
    }

    async fn post_signed_bytes<Resp>(
        &self,
        path: &str,
        bearer_token: &str,
        content_type: &str,
        body_bytes: Vec<u8>,
    ) -> ApiResponse<Resp>
    where
        Resp: DeserializeOwned,
    {
        let mut current_token = bearer_token.to_string();
        for attempt in 0..2 {
            let headers = match self.build_zero_trust_headers(
                obfstr!("POST"),
                path,
                &body_bytes,
                Some(&current_token),
                Some(content_type),
            ) {
                Ok(h) => h,
                Err(err) => {
                    log::error!("Failed to sign Zero-Trust binary request: {err}");
                    return ApiResponse::err(
                        "ERR_CLIENT_SIGNING",
                        "Failed to sign request headers",
                    );
                }
            };

            let url = format!("{}{}", self.api_base_url(), path);
            let response = match self
                .http
                .post(&url)
                .headers(headers)
                .body(body_bytes.clone())
                .send()
                .await
            {
                Ok(resp) => resp,
                Err(err) => {
                    log::warn!("Network binary POST failed for {path}: {err}");
                    return ApiResponse::err(
                        "ERR_NETWORK",
                        "Cannot reach server. Please check your connection.",
                    );
                }
            };

            let status = response.status();
            let parsed = decode_api_response(path, response).await;
            if attempt == 0
                && is_token_expired_response(status, &parsed)
                && let Some(fresh) = self.try_refresh_after_401(&current_token).await
            {
                current_token = fresh;
                continue;
            }
            return parsed;
        }

        ApiResponse::err("ERR_UNAUTHORIZED", "Authentication session expired")
    }

    fn sign_headers(
        &self,
        method: &str,
        path: &str,
        body_bytes: &[u8],
        bearer_token: Option<&str>,
    ) -> Result<Vec<(String, String)>, ApiClientError> {
        let timestamp = Utc::now().timestamp().to_string();

        let mut nonce_raw = [0_u8; 16];
        OsRng.fill_bytes(&mut nonce_raw);
        let nonce = hex::encode(nonce_raw);

        let body_sha256 = hex::encode(Sha256::digest(body_bytes));
        let canonical = format!("{method}\n{path}\n{timestamp}\n{nonce}\n{body_sha256}");

        let secret = self.vault.hmac_secret();
        let mut mac = HmacSha256::new_from_slice(secret.as_bytes())
            .map_err(|err| ApiClientError::Signing(err.to_string()))?;
        mac.update(canonical.as_bytes());
        let signature = hex::encode(mac.finalize().into_bytes());

        let mut pairs = vec![
            (
                obfstr!("x-device-id").to_string(),
                self.identity.device_id().to_string(),
            ),
            (obfstr!("x-timestamp").to_string(), timestamp),
            (obfstr!("x-nonce").to_string(), nonce),
            (obfstr!("x-signature").to_string(), signature),
        ];

        if let Some(token) = bearer_token {
            let auth_val = format!("{} {}", obfstr!("Bearer"), token);
            pairs.push((obfstr!("authorization").to_string(), auth_val));
        }

        Ok(pairs)
    }

    fn build_zero_trust_headers(
        &self,
        method: &str,
        path: &str,
        body_bytes: &[u8],
        bearer_token: Option<&str>,
        content_type: Option<&str>,
    ) -> Result<HeaderMap, ApiClientError> {
        let pairs = self.sign_headers(method, path, body_bytes, bearer_token)?;
        let mut headers = HeaderMap::new();

        for (k, v) in pairs {
            insert_header(&mut headers, &k, &v)?;
        }

        if let Some(ct) = content_type {
            insert_header(&mut headers, obfstr!("content-type"), ct)?;
        }

        // Request Zstd level 3 compressed JSON payloads from backend (Feed, Chat History, etc.)
        insert_header(&mut headers, obfstr!("accept-encoding"), "zstd")?;

        Ok(headers)
    }
}

async fn decode_api_response<Resp: DeserializeOwned>(
    path: &str,
    response: reqwest::Response,
) -> ApiResponse<Resp> {
    let status = response.status();
    let is_zstd = response
        .headers()
        .get(reqwest::header::CONTENT_ENCODING)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|enc| enc.trim().eq_ignore_ascii_case("zstd"));

    let response_bytes = match response.bytes().await {
        Ok(bytes) => bytes,
        Err(err) => {
            log::warn!("Failed to read HTTP response body: {err}");
            return ApiResponse::err("ERR_NETWORK_READ", "Failed to read server response");
        }
    };

    let decoded_bytes = if is_zstd && !response_bytes.is_empty() {
        let compressed = response_bytes.to_vec();
        let decompress_res = tokio::task::spawn_blocking(move || -> Result<Vec<u8>, String> {
            let decoder = zstd::stream::read::Decoder::new(compressed.as_slice())
                .map_err(|err| err.to_string())?;
            let mut limited = decoder.take((ZSTD_MAX_DECOMPRESSED_RESPONSE_BYTES + 1) as u64);
            let mut out = Vec::new();
            limited
                .read_to_end(&mut out)
                .map_err(|err| err.to_string())?;
            if out.len() > ZSTD_MAX_DECOMPRESSED_RESPONSE_BYTES {
                return Err("decompressed payload exceeded limit".to_string());
            }
            Ok(out)
        })
        .await;

        match decompress_res {
            Ok(Ok(bytes)) => bytes,
            Ok(Err(err)) => {
                log::warn!("Failed to decompress zstd response from {path}: {err}");
                return ApiResponse::err("ERR_DECOMPRESS", "Failed to decompress server response");
            }
            Err(err) => {
                log::warn!("Zstd decompression task failed for {path}: {err}");
                return ApiResponse::err("ERR_DECOMPRESS", "Failed to decompress server response");
            }
        }
    } else {
        response_bytes.to_vec()
    };

    match serde_json::from_slice::<ApiResponse<Resp>>(&decoded_bytes) {
        Ok(parsed) => parsed,
        Err(err) => {
            log::warn!(
                "Non-standard response (HTTP {}) from {}: {}",
                status.as_u16(),
                path,
                err
            );
            ApiResponse::err(
                "ERR_INVALID_RESPONSE",
                format!("Unexpected server response (HTTP {})", status.as_u16()),
            )
        }
    }
}

fn is_token_expired_response<T>(status: reqwest::StatusCode, resp: &ApiResponse<T>) -> bool {
    if status != reqwest::StatusCode::UNAUTHORIZED || resp.success {
        return false;
    }
    if resp.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED") {
        return true;
    }
    resp.error_code.as_deref() == Some("ERR_UNAUTHORIZED")
        && resp
            .message
            .as_deref()
            .is_some_and(|msg| msg.to_ascii_lowercase().contains("expired"))
}

fn insert_header(headers: &mut HeaderMap, name: &str, value: &str) -> Result<(), ApiClientError> {
    let header_name = HeaderName::from_bytes(name.as_bytes())
        .map_err(|err| ApiClientError::InvalidHeader(err.to_string()))?;
    let header_value = HeaderValue::from_str(value)
        .map_err(|err| ApiClientError::InvalidHeader(err.to_string()))?;
    headers.insert(header_name, header_value);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core_vault::build_vault;

    #[test]
    fn client_zero_trust_headers_match_canonical_hmac_formula() {
        let vault = build_vault();
        let identity = Arc::new(CryptoIdentity::generate_ephemeral());
        let tmp_dir = std::env::temp_dir().join(format!("soullink_api_test_{}", Uuid::new_v4()));
        let session_res = SessionStore::load_or_default(&tmp_dir);
        assert!(session_res.is_ok());

        if let Ok(session) = session_res {
            let client_res =
                ApiClient::new(Arc::clone(&vault), Arc::clone(&identity), Arc::new(session));
            assert!(client_res.is_ok());

            if let Ok(client) = client_res {
                let body = br#"{"hello":"world"}"#;
                let signed_res =
                    client.sign_headers("POST", "/api/v1/posts", body, Some("jwt-abc"));
                assert!(signed_res.is_ok());

                if let Ok(pairs) = signed_res {
                    let find = |k: &str| {
                        pairs
                            .iter()
                            .find(|(key, _)| key == k)
                            .map(|(_, val)| val.clone())
                    };
                    let dev = find("x-device-id");
                    let ts = find("x-timestamp");
                    let nonce = find("x-nonce");
                    let sig = find("x-signature");
                    let auth = find("authorization");

                    assert_eq!(dev.as_deref(), Some(identity.device_id().as_str()));
                    assert_eq!(auth.as_deref(), Some("Bearer jwt-abc"));
                    assert!(ts.is_some());
                    assert_eq!(nonce.as_ref().map(String::len), Some(32));
                    assert_eq!(sig.as_ref().map(String::len), Some(64));

                    if let (Some(ts_val), Some(nonce_val), Some(sig_val)) = (ts, nonce, sig) {
                        let body_hash = hex::encode(Sha256::digest(body));
                        let canonical =
                            format!("POST\n/api/v1/posts\n{ts_val}\n{nonce_val}\n{body_hash}");
                        let secret = vault.hmac_secret();
                        let mac_res = HmacSha256::new_from_slice(secret.as_bytes());
                        assert!(mac_res.is_ok());
                        if let Ok(mut mac) = mac_res {
                            mac.update(canonical.as_bytes());
                            let expected = hex::encode(mac.finalize().into_bytes());
                            assert_eq!(sig_val, expected);
                        }
                    }
                }
            }
            let _ = std::fs::remove_dir_all(&tmp_dir);
        }
    }
}
