pub mod ai_moderator;
pub mod api_client;
pub mod core_vault;
pub mod crypto_identity;
pub mod device_profiler;
pub mod e2ee_engine;
pub mod image_cache;
pub mod local_db;
pub mod ws_client;

use std::sync::Arc;

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chrono::{DateTime, NaiveDate, Utc};
use serde::Serialize;
use shared_types::{
    AnniversaryDto, ApiResponse, BlockedUserDto, ChangePasswordRequest, CoupleInfoDto,
    CoupleStateKind, CreateAnniversaryRequest, CreateCommentRequest, CreateCoupleRequest,
    CreatePostRequest, CreateSharedMemoryRequest, DeleteAccountRequest,
    FeedPostDto, FriendItemDto, FriendRequestDto, FriendRequestsListDto, JoinCoupleRequest,
    MarkMessagesReadResponse, MessageType, PostCommentDto, PostVisibility, ReactPostRequest,
    ReactPostResponse, ReactionType, RespondFriendRequestResult,
    UpdateAnniveDateRequest, UpdateCoupleSettingsRequest, UpdateMoodRequest,
    UpdateProfileRequest, UploadedMediaResponse, UserContactDto, UserMoodDto, UserProfile,
    UserSearchResultDto, UserSessionDto, WsClientMessage,
};
use crate::device_profiler::{DeviceOptimizationConfig, TelemetryPingRequest, TelemetryPingResponse};
use tauri::{AppHandle, Emitter, Manager, State};
use uuid::Uuid;

use crate::{
    ai_moderator::{AiModeratorState, ModerationResult},
    api_client::ApiClient,
    crypto_identity::{
        ClientSessionSnapshot, CryptoIdentity, ExportedIdentityBundle, SessionStore,
    },
    device_profiler::{
        DeviceProfilerState, DeviceTelemetrySnapshot, LiveMemorySnapshot,
        collect_live_memory_snapshot,
    },
    image_cache::{DiskImageCache, ImageCacheStats},
    local_db::{ConversationSummary, LocalDb, LocalMessage, OutboxItem},
    ws_client::{
        WsManager, WsStatusUiEvent, decrypt_and_moderate_message, resolve_peer_public_key,
    },
};

struct AppCoreState {
    identity: Arc<CryptoIdentity>,
    session: Arc<SessionStore>,
    api: Arc<ApiClient>,
    local_db: Arc<LocalDb>,
    moderator: Arc<AiModeratorState>,
    profiler: Arc<DeviceProfilerState>,
    image_cache: Arc<DiskImageCache>,
    ws: WsManager,
}

#[derive(Debug, Clone, Serialize)]
pub struct SendMessageOutcome {
    pub sent: bool,
    pub queued_offline: bool,
    pub requires_confirmation: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub moderation: Option<ModerationResult>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub compressed_bytes: Option<usize>,
}

#[derive(Debug, Clone, Serialize)]
pub struct DiagnosticsSnapshot {
    pub ws: WsStatusUiEvent,
    pub memory: LiveMemorySnapshot,
    pub optimization: DeviceOptimizationConfig,
    pub image_cache: ImageCacheStats,
    pub api_base_url: String,
    pub device_id: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct ClientCoupleStatus {
    pub state: CoupleStateKind,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub couple: Option<CoupleInfoDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub partner: Option<UserContactDto>,
    pub api_base_url: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct DecryptedCoupleMemory {
    pub id: Uuid,
    pub couple_id: Uuid,
    pub author_id: Uuid,
    pub title: String,
    pub note: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub image_url: Option<String>,
    pub memory_date: NaiveDate,
    pub created_at: DateTime<Utc>,
    pub is_sensitive: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub warning_reason: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct DecryptedCoupleMemoriesPage {
    pub memories: Vec<DecryptedCoupleMemory>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_date: Option<NaiveDate>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before: Option<DateTime<Utc>>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct CreateMemoryOutcome {
    pub created: bool,
    pub requires_confirmation: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub moderation: Option<ModerationResult>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub memory: Option<DecryptedCoupleMemory>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ClientFeedPage {
    pub posts: Vec<FeedPostDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_ts: Option<DateTime<Utc>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_id: Option<Uuid>,
    pub has_more: bool,
    pub api_base_url: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct CreatePostOutcome {
    pub created: bool,
    pub requires_confirmation: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub moderation: Option<ModerationResult>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub post: Option<FeedPostDto>,
}

#[derive(Debug, Clone, Serialize)]
pub struct CreateCommentOutcome {
    pub created: bool,
    pub requires_confirmation: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub moderation: Option<ModerationResult>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub comment: Option<PostCommentDto>,
}

#[derive(Debug, Clone, Serialize)]
struct FeedUploadProgressEvent {
    stage: String,
    current: usize,
    total: usize,
}

fn build_session_snapshot(state: &AppCoreState) -> ApiResponse<ClientSessionSnapshot> {
    match state.session.snapshot(
        &state.identity,
        state.profiler.optimization(),
        state.api.api_base_url(),
    ) {
        Ok(snapshot) => ApiResponse::ok(snapshot),
        Err(err) => {
            log::error!("Failed to read session snapshot: {err}");
            ApiResponse::err("ERR_SESSION_STATE", "Failed to load local session")
        }
    }
}

#[tauri::command]
fn get_session_state(state: State<'_, AppCoreState>) -> ApiResponse<ClientSessionSnapshot> {
    build_session_snapshot(&state)
}

#[tauri::command]
async fn scan_device_telemetry(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<DeviceTelemetrySnapshot>, String> {
    let profiler = Arc::clone(&state.profiler);
    match tokio::task::spawn_blocking(move || profiler.refresh_telemetry()).await {
        Ok(snapshot) => Ok(ApiResponse::ok(snapshot)),
        Err(err) => {
            log::error!("Hardware telemetry scan task failed: {err}");
            Ok(ApiResponse::err(
                "ERR_TELEMETRY",
                "Failed to scan device hardware telemetry",
            ))
        }
    }
}

#[tauri::command]
async fn verify_gate_with_telemetry(
    access_key: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientSessionSnapshot>, String> {
    let trimmed = access_key.trim().to_string();
    if trimmed.is_empty() {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Please enter a Developer Access Key",
        ));
    }

    let profiler = Arc::clone(&state.profiler);
    let hardware_info =
        match tokio::task::spawn_blocking(move || profiler.cached_or_fresh_hardware()).await {
            Ok(hw) => hw,
            Err(err) => {
                log::error!("Failed to collect hardware telemetry: {err}");
                return Ok(ApiResponse::err(
                    "ERR_TELEMETRY",
                    "Failed to collect device hardware telemetry",
                ));
            }
        };

    let response = state.api.verify_access_key(trimmed, hardware_info).await;
    if !response.success {
        return Ok(ApiResponse::err(
            response
                .error_code
                .unwrap_or_else(|| "ERR_GATE_FAILED".to_string()),
            response
                .message
                .unwrap_or_else(|| "Access key verification failed".to_string()),
        ));
    }

    let Some(gate_data) = response.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing gate token in server response",
        ));
    };

    let opt_config = DeviceOptimizationConfig {
        tier: gate_data.tier,
        max_image_cache_mb: gate_data.max_image_cache_mb,
        enable_animations: gate_data.enable_animations,
    };
    state.profiler.set_optimization(opt_config.clone());

    let cache_clone = Arc::clone(&state.image_cache);
    let max_cache_mb = opt_config.max_image_cache_mb;
    let _ = tokio::task::spawn_blocking(move || cache_clone.set_max_cache_mb(max_cache_mb)).await;

    let session_save = Arc::clone(&state.session);
    match tokio::task::spawn_blocking(move || session_save.save_gate(&gate_data)).await {
        Ok(Ok(())) => {}
        Ok(Err(err)) => {
            log::error!("Failed to persist gate token: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to save device gate session",
            ));
        }
        Err(err) => {
            log::error!("Gate persistence task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to save device gate session",
            ));
        }
    }

    Ok(build_session_snapshot(&state))
}

#[tauri::command]
async fn get_diagnostics_snapshot(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<DiagnosticsSnapshot>, String> {
    let ws_snapshot = state.ws.status_snapshot(&state.local_db);
    let optimization = state.profiler.optimization();
    let api_base_url = state.api.api_base_url();
    let device_id = state.identity.device_id().to_string();
    let cache = Arc::clone(&state.image_cache);

    let (memory, image_cache) =
        match tokio::task::spawn_blocking(move || (collect_live_memory_snapshot(), cache.stats()))
            .await
        {
            Ok(pair) => pair,
            Err(err) => {
                log::error!("Diagnostics collection task failed: {err}");
                return Ok(ApiResponse::err(
                    "ERR_DIAGNOSTICS",
                    "Failed to read live device diagnostics",
                ));
            }
        };

    Ok(ApiResponse::ok(DiagnosticsSnapshot {
        ws: ws_snapshot,
        memory,
        optimization,
        image_cache,
        api_base_url,
        device_id,
    }))
}

#[tauri::command]
async fn send_device_diagnostic_report(
    note: Option<String>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<TelemetryPingResponse>, String> {
    let profiler = Arc::clone(&state.profiler);
    let cache = Arc::clone(&state.image_cache);
    let db = Arc::clone(&state.local_db);

    let collected = tokio::task::spawn_blocking(move || {
        let hw = profiler.cached_or_fresh_hardware();
        let cache_stats = cache.stats();
        let outbox = db.count_outbox().unwrap_or(0);
        (hw, cache_stats.used_mb, outbox)
    })
    .await;

    let (hardware_info, image_cache_mb, outbox_pending) = match collected {
        Ok(triple) => triple,
        Err(err) => {
            log::error!("Failed to collect telemetry report: {err}");
            return Ok(ApiResponse::err(
                "ERR_TELEMETRY",
                "Failed to collect device telemetry",
            ));
        }
    };

    let req = TelemetryPingRequest {
        hardware_info,
        diagnostic_note: note,
        ws_latency_ms: state.ws.last_latency_ms(),
        ws_connected: state.ws.is_connected(),
        outbox_pending: u32::try_from(outbox_pending).unwrap_or(u32::MAX),
        image_cache_mb,
    };

    Ok(state.api.send_telemetry_ping(&req).await)
}

#[tauri::command]
fn set_custom_server_url(
    url: Option<String>,
    state: State<'_, AppCoreState>,
) -> ApiResponse<String> {
    state.api.set_custom_server_url(url);
    ApiResponse::ok(state.api.api_base_url())
}

#[tauri::command]
async fn clear_image_cache(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ImageCacheStats>, String> {
    let cache = Arc::clone(&state.image_cache);
    match tokio::task::spawn_blocking(move || {
        cache.clear()?;
        Ok::<_, crate::image_cache::ImageCacheError>(cache.stats())
    })
    .await
    {
        Ok(Ok(stats)) => Ok(ApiResponse::ok(stats)),
        Ok(Err(err)) => {
            log::warn!("Failed to clear image cache: {err}");
            Ok(ApiResponse::err("ERR_CACHE", "Failed to clear image cache"))
        }
        Err(err) => {
            log::error!("Cache clear task failed: {err}");
            Ok(ApiResponse::err("ERR_CACHE", "Failed to clear image cache"))
        }
    }
}

#[tauri::command]
async fn register_account(
    username: String,
    display_name: String,
    password: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientSessionSnapshot>, String> {
    let gate_token = match state.session.active_gate_token() {
        Ok(Some(token)) => token,
        Ok(None) => {
            return Ok(ApiResponse::err(
                "ERR_GATE_EXPIRED",
                "Device gate session expired. Please verify your Access Key again.",
            ));
        }
        Err(err) => {
            log::error!("Failed to read gate token: {err}");
            return Ok(ApiResponse::err(
                "ERR_SESSION_STATE",
                "Failed to read local gate session",
            ));
        }
    };

    let response = state
        .api
        .register(&gate_token, username, display_name, password)
        .await;

    if !response.success {
        let code = response
            .error_code
            .unwrap_or_else(|| "ERR_REGISTER_FAILED".to_string());
        if code == "ERR_GATE_EXPIRED" || code == "ERR_DEVICE_MISMATCH" {
            let session_clear = Arc::clone(&state.session);
            let _ = tokio::task::spawn_blocking(move || session_clear.clear_gate()).await;
        }
        return Ok(ApiResponse::err(
            code,
            response
                .message
                .unwrap_or_else(|| "Registration failed".to_string()),
        ));
    }

    let Some(auth_data) = response.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing authentication payload in server response",
        ));
    };

    let session_save = Arc::clone(&state.session);
    match tokio::task::spawn_blocking(move || session_save.save_auth(&auth_data)).await {
        Ok(Ok(())) => {}
        Ok(Err(err)) => {
            log::error!("Failed to persist auth session: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to persist authentication session",
            ));
        }
        Err(err) => {
            log::error!("Auth persistence task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to persist authentication session",
            ));
        }
    }

    Ok(build_session_snapshot(&state))
}

#[tauri::command]
async fn login_account(
    username: String,
    password: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientSessionSnapshot>, String> {
    let gate_token = match state.session.active_gate_token() {
        Ok(Some(token)) => token,
        Ok(None) => {
            return Ok(ApiResponse::err(
                "ERR_GATE_EXPIRED",
                "Device gate session expired. Please verify your Access Key again.",
            ));
        }
        Err(err) => {
            log::error!("Failed to read gate token: {err}");
            return Ok(ApiResponse::err(
                "ERR_SESSION_STATE",
                "Failed to read local gate session",
            ));
        }
    };

    let response = state.api.login(&gate_token, username, password).await;

    if !response.success {
        let code = response
            .error_code
            .unwrap_or_else(|| "ERR_LOGIN_FAILED".to_string());
        if code == "ERR_GATE_EXPIRED" || code == "ERR_DEVICE_MISMATCH" {
            let session_clear = Arc::clone(&state.session);
            let _ = tokio::task::spawn_blocking(move || session_clear.clear_gate()).await;
        }
        return Ok(ApiResponse::err(
            code,
            response
                .message
                .unwrap_or_else(|| "Login failed".to_string()),
        ));
    }

    let Some(auth_data) = response.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing authentication payload in server response",
        ));
    };

    let session_save = Arc::clone(&state.session);
    match tokio::task::spawn_blocking(move || session_save.save_auth(&auth_data)).await {
        Ok(Ok(())) => {}
        Ok(Err(err)) => {
            log::error!("Failed to persist auth session: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to persist authentication session",
            ));
        }
        Err(err) => {
            log::error!("Auth persistence task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_STORAGE",
                "Failed to persist authentication session",
            ));
        }
    }

    Ok(build_session_snapshot(&state))
}

#[tauri::command]
async fn logout_session(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientSessionSnapshot>, String> {
    // Best-effort server-side refresh_token revocation in Redis before clearing local state
    if let Some(access_token) = state.api.ensure_fresh_access_token().await {
        let refresh_token = state.session.active_refresh_token().ok().flatten();
        let _ = state.api.logout(&access_token, refresh_token).await;
    }

    state.ws.disconnect().await;

    let session_clear = Arc::clone(&state.session);
    match tokio::task::spawn_blocking(move || session_clear.clear_auth()).await {
        Ok(Ok(())) => {}
        Ok(Err(err)) => {
            log::error!("Failed to clear auth session: {err}");
            return Ok(ApiResponse::err("ERR_STORAGE", "Failed to clear session"));
        }
        Err(err) => {
            log::error!("Session clear task failed: {err}");
            return Ok(ApiResponse::err("ERR_STORAGE", "Failed to clear session"));
        }
    }

    Ok(build_session_snapshot(&state))
}

#[tauri::command]
async fn get_my_profile(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UserProfile>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.get_my_profile(&access_token).await)
}

#[tauri::command]
async fn update_my_profile(
    payload: UpdateProfileRequest,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UserProfile>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    let response = state.api.update_my_profile(&access_token, &payload).await;
    if let Some(user) = &response.data {
        // Also update local session cache
        let session = Arc::clone(&state.session);
        let user_clone = user.clone();
        let _ = tokio::task::spawn_blocking(move || {
            let _ = session.update_user_profile(user_clone);
        })
        .await;
    }
    Ok(response)
}

#[tauri::command]
async fn get_user_profile(
    user_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UserProfile>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    Ok(state.api.get_user_profile(&token, user_id).await)
}

#[tauri::command]
async fn upload_avatar(
    image_bytes: Vec<u8>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UploadedMediaResponse>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    let response = state.api.upload_avatar(&token, image_bytes).await;
    if let Some(media) = &response.data {
        let update_req = UpdateProfileRequest {
            avatar_url: Some(media.image_url.clone()),
            ..Default::default()
        };
        let profile_res = state.api.update_my_profile(&token, &update_req).await;
        if let Some(user) = profile_res.data {
            let session = Arc::clone(&state.session);
            let _ = tokio::task::spawn_blocking(move || {
                let _ = session.update_user_profile(user);
            })
            .await;
        }
    }
    Ok(response)
}

#[tauri::command]
async fn upload_cover(
    image_bytes: Vec<u8>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UploadedMediaResponse>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    let response = state.api.upload_cover(&token, image_bytes).await;
    if let Some(media) = &response.data {
        let update_req = UpdateProfileRequest {
            cover_url: Some(media.image_url.clone()),
            ..Default::default()
        };
        let profile_res = state.api.update_my_profile(&token, &update_req).await;
        if let Some(user) = profile_res.data {
            let session = Arc::clone(&state.session);
            let _ = tokio::task::spawn_blocking(move || {
                let _ = session.update_user_profile(user);
            })
            .await;
        }
    }
    Ok(response)
}

#[tauri::command]
async fn get_user_posts(
    author_id: Uuid,
    before_ts: Option<DateTime<Utc>>,
    before_id: Option<Uuid>,
    limit: Option<usize>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientFeedPage>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let resp = state
        .api
        .get_user_posts(&token, author_id, before_ts, before_id, limit.unwrap_or(15))
        .await;

    if !resp.success {
        return Ok(ApiResponse::err(
            resp.error_code
                .unwrap_or_else(|| "ERR_FEED_FETCH".to_string()),
            resp.message
                .unwrap_or_else(|| "Failed to load user posts".to_string()),
        ));
    }

    let Some(page) = resp.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing feed payload",
        ));
    };

    Ok(ApiResponse::ok(ClientFeedPage {
        posts: page.posts,
        next_before_ts: page.next_before_ts,
        next_before_id: page.next_before_id,
        has_more: page.has_more,
        api_base_url: state.api.api_base_url(),
    }))
}

#[tauri::command]
async fn get_user_mood(
    user_id: Option<Uuid>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Option<UserMoodDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.get_user_mood(&access_token, user_id).await)
}

#[tauri::command]
async fn update_user_mood(
    emoji: String,
    status_text: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<UserMoodDto>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    let req = UpdateMoodRequest {
        emoji: emoji.clone(),
        status_text: status_text.clone(),
    };
    let response = state.api.update_user_mood(&access_token, &req).await;
    // Also send via WebSocket for ultra low latency if connected
    if response.success {
        let _ = state
            .ws
            .send(WsClientMessage::UpdateMood { emoji, status_text })
            .await;
    }
    Ok(response)
}

#[tauri::command]
async fn export_e2ee_identity(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ExportedIdentityBundle>, String> {
    match state.identity.export_identity_bundle() {
        Ok(bundle) => Ok(ApiResponse::ok(bundle)),
        Err(err) => {
            log::error!("Failed to export E2EE identity: {err}");
            Ok(ApiResponse::err("ERR_E2EE_EXPORT", err.to_string()))
        }
    }
}

#[tauri::command]
async fn restore_e2ee_identity(
    private_key_b64: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientSessionSnapshot>, String> {
    let bundle = match state.identity.restore_identity(&private_key_b64, None) {
        Ok(b) => b,
        Err(err) => {
            log::error!("Failed to restore E2EE identity: {err}");
            return Ok(ApiResponse::err("ERR_E2EE_RESTORE", err.to_string()));
        }
    };

    // Update session store with the new public key
    let new_public_key = bundle.public_key_x25519.clone();
    let session_clone = Arc::clone(&state.session);
    let _ = tokio::task::spawn_blocking(move || {
        let _ = session_clone.update_user_public_key(new_public_key);
    })
    .await;

    // If logged in, also sync the updated public key with the backend
    if let Ok(Some(token)) = state.session.active_access_token() {
        let api_clone = Arc::clone(&state.api);
        let pub_key_clone = bundle.public_key_x25519.clone();
        tokio::spawn(async move {
            let req = UpdateProfileRequest {
                public_key_x25519: Some(pub_key_clone),
                ..Default::default()
            };
            let _ = api_clone.update_my_profile(&token, &req).await;
        });
    }

    Ok(build_session_snapshot(&state))
}

#[tauri::command]
async fn change_password(
    payload: ChangePasswordRequest,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.change_password(&access_token, &payload).await)
}

#[tauri::command]
async fn list_sessions(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<UserSessionDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.list_sessions(&access_token).await)
}

#[tauri::command]
async fn revoke_session(
    session_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.revoke_session(&access_token, session_id).await)
}

#[tauri::command]
async fn list_blocked_users(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<BlockedUserDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.list_blocked_users(&access_token).await)
}

#[tauri::command]
async fn block_user(
    target_user_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.block_user(&access_token, target_user_id).await)
}

#[tauri::command]
async fn unblock_user(
    target_user_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    Ok(state.api.unblock_user(&access_token, target_user_id).await)
}

#[tauri::command]
async fn delete_account(
    payload: DeleteAccountRequest,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Phiên đăng nhập đã hết hạn",
        ));
    };
    let response = state.api.delete_account(&access_token, &payload).await;
    if response.success {
        state.ws.disconnect().await;
        let session_clear = Arc::clone(&state.session);
        let _ = tokio::task::spawn_blocking(move || session_clear.clear_auth()).await;
    }
    Ok(response)
}

#[tauri::command]
async fn connect_chat_ws(
    app_handle: AppHandle,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let connected = state
        .ws
        .connect(
            app_handle,
            Arc::clone(&state.api),
            Arc::clone(&state.identity),
            Arc::clone(&state.session),
            Arc::clone(&state.local_db),
            Arc::clone(&state.moderator),
        )
        .await;
    Ok(ApiResponse::ok(connected))
}

#[tauri::command]
async fn search_users(
    query: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<UserContactDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let response = state.api.search_users(&access_token, &query).await;
    if let Some(contacts) = &response.data {
        let contacts_to_cache = contacts.clone();
        let db_clone = Arc::clone(&state.local_db);
        let _ = tokio::task::spawn_blocking(move || {
            for contact in &contacts_to_cache {
                let _ = db_clone.upsert_peer(contact);
            }
        })
        .await;
    }

    Ok(response)
}

#[tauri::command]
async fn search_friends(
    query: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<UserSearchResultDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let response = state.api.search_friends(&access_token, &query).await;
    Ok(response)
}

#[tauri::command]
async fn send_friend_request(
    target_user_id: String,
    relation_type: Option<String>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<FriendRequestDto>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let target_uuid = match Uuid::parse_str(&target_user_id) {
        Ok(u) => u,
        Err(_) => {
            return Ok(ApiResponse::err(
                "ERR_INVALID_ID",
                "ID người dùng không hợp lệ",
            ));
        }
    };

    let response = state
        .api
        .send_friend_request(&access_token, target_uuid, relation_type)
        .await;
    Ok(response)
}

#[tauri::command]
async fn list_friend_requests(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<FriendRequestsListDto>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let response = state.api.list_friend_requests(&access_token).await;
    Ok(response)
}

#[tauri::command]
async fn respond_friend_request(
    request_id: String,
    action: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<RespondFriendRequestResult>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let req_uuid = match Uuid::parse_str(&request_id) {
        Ok(u) => u,
        Err(_) => {
            return Ok(ApiResponse::err(
                "ERR_INVALID_ID",
                "ID lời mời không hợp lệ",
            ));
        }
    };

    let response = state
        .api
        .respond_friend_request(&access_token, req_uuid, &action)
        .await;
    Ok(response)
}

#[tauri::command]
async fn list_friends(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<FriendItemDto>>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let response = state.api.list_friends(&access_token).await;
    if let Some(friends) = &response.data {
        let friends_to_cache = friends.clone();
        let db_clone = Arc::clone(&state.local_db);
        let _ = tokio::task::spawn_blocking(move || {
            for f in &friends_to_cache {
                let contact = UserContactDto {
                    id: f.user_id,
                    username: f.username.clone(),
                    display_name: f.display_name.clone(),
                    public_key_x25519: f.public_key_x25519.clone(),
                    avatar_url: f.avatar_url.clone(),
                    is_online: f.is_online,
                    is_verified_real_user: f.is_verified_real_user,
                    last_seen_at: f.last_seen_at,
                };
                let _ = db_clone.upsert_peer(&contact);
            }
        })
        .await;
    }

    Ok(response)
}

#[tauri::command]
async fn delete_friend(
    friend_id: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let Some(access_token) = state.api.ensure_fresh_access_token().await else {
        return Ok(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        ));
    };

    let response = state.api.delete_friend(&access_token, &friend_id).await;
    Ok(response)
}

#[tauri::command]
async fn list_conversations(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<ConversationSummary>>, String> {
    let db_clone = Arc::clone(&state.local_db);
    let result = tokio::task::spawn_blocking(move || db_clone.list_conversations()).await;

    match result {
        Ok(Ok(conversations)) => Ok(ApiResponse::ok(conversations)),
        Ok(Err(err)) => {
            log::error!("Failed to query local conversations: {err}");
            Ok(ApiResponse::err(
                "ERR_LOCAL_DB",
                "Failed to load local conversations",
            ))
        }
        Err(err) => {
            log::error!("Local DB task failed: {err}");
            Ok(ApiResponse::err(
                "ERR_INTERNAL",
                "Conversation query task failed",
            ))
        }
    }
}

#[tauri::command]
async fn open_conversation(
    peer: UserContactDto,
    sync_remote: bool,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<LocalMessage>>, String> {
    let peer_id = peer.id;
    let peer_pub_key = peer.public_key_x25519.clone();

    let db_upsert = Arc::clone(&state.local_db);
    let peer_clone = peer.clone();
    let _ = tokio::task::spawn_blocking(move || db_upsert.upsert_peer(&peer_clone)).await;

    if sync_remote
        && let (Some(access_token), Ok(Some(my_user_id))) = (
            state.api.ensure_fresh_access_token().await,
            state.session.current_user_id(),
        )
    {
        let remote = state
            .api
            .get_messages(&access_token, peer_id, None, 50)
            .await;
        if let Some(history) = remote.data {
            let identity_clone = Arc::clone(&state.identity);
            let moderator_clone = Arc::clone(&state.moderator);
            let db_clone = Arc::clone(&state.local_db);

            let _ = tokio::task::spawn_blocking(move || {
                for enc_msg in history.messages {
                    if db_clone.has_message(enc_msg.id).unwrap_or(false) {
                        continue;
                    }
                    let computed_peer = if enc_msg.sender_id == my_user_id {
                        enc_msg.receiver_id
                    } else {
                        enc_msg.sender_id
                    };
                    if let Ok(local_msg) = decrypt_and_moderate_message(
                        &identity_clone,
                        &moderator_clone,
                        &peer_pub_key,
                        enc_msg.id,
                        computed_peer,
                        enc_msg.sender_id,
                        enc_msg.receiver_id,
                        enc_msg.msg_type,
                        &enc_msg.ciphertext,
                        &enc_msg.nonce,
                        enc_msg.is_read,
                        enc_msg.created_at,
                    ) {
                        let _ = db_clone.upsert_message(&local_msg);
                    }
                }
            })
            .await;
        }

        // Automatically mark incoming messages from this peer as read
        let _ = state.api.mark_messages_read(&access_token, peer_id).await;
        let db_read_mark = Arc::clone(&state.local_db);
        let _ = tokio::task::spawn_blocking(move || {
            let _ = db_read_mark.mark_messages_read(peer_id, peer_id);
        })
        .await;
    }

    let db_read = Arc::clone(&state.local_db);
    let loaded = tokio::task::spawn_blocking(move || db_read.list_messages(peer_id, 200)).await;

    match loaded {
        Ok(Ok(messages)) => Ok(ApiResponse::ok(messages)),
        Ok(Err(err)) => {
            log::error!("Failed to load local chat messages: {err}");
            Ok(ApiResponse::err(
                "ERR_LOCAL_DB",
                "Failed to load local chat history",
            ))
        }
        Err(err) => {
            log::error!("Local message load task failed: {err}");
            Ok(ApiResponse::err("ERR_INTERNAL", "Message load task failed"))
        }
    }
}

#[tauri::command]
async fn send_text_message(
    peer_id: Uuid,
    text: String,
    force_send: bool,
    app_handle: AppHandle,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<SendMessageOutcome>, String> {
    let trimmed = text.trim().to_string();
    if trimmed.is_empty() {
        return Ok(ApiResponse::err("ERR_BAD_REQUEST", "Message is empty"));
    }

    let moderator_clone = Arc::clone(&state.moderator);
    let scan_input = trimmed.clone();
    let moderation =
        match tokio::task::spawn_blocking(move || moderator_clone.scan_text(&scan_input)).await {
            Ok(result) => result,
            Err(err) => {
                log::error!("Text moderation task failed: {err}");
                return Ok(ApiResponse::err(
                    "ERR_MODERATION",
                    "Failed to run local content check",
                ));
            }
        };

    if moderation.is_sensitive && !force_send {
        return Ok(ApiResponse::ok(SendMessageOutcome {
            sent: false,
            queued_offline: false,
            requires_confirmation: true,
            moderation: Some(moderation),
            compressed_bytes: None,
        }));
    }

    let Some(peer_pub_key) =
        resolve_peer_public_key(&state.api, &state.session, &state.local_db, peer_id).await
    else {
        return Ok(ApiResponse::err(
            "ERR_PEER_KEY",
            "Unable to retrieve recipient E2EE public key",
        ));
    };

    let identity_clone = Arc::clone(&state.identity);
    let plaintext_for_encrypt = trimmed.clone();
    let encrypted = tokio::task::spawn_blocking(move || {
        let shared = e2ee_engine::derive_shared_key(&identity_clone, &peer_pub_key)?;
        e2ee_engine::encrypt_text(&shared, &plaintext_for_encrypt)
    })
    .await;

    let payload = match encrypted {
        Ok(Ok(enc)) => enc,
        Ok(Err(err)) => {
            log::error!("E2EE text encryption failed: {err}");
            return Ok(ApiResponse::err("ERR_E2EE", "Failed to encrypt message"));
        }
        Err(err) => {
            log::error!("E2EE encryption task failed: {err}");
            return Ok(ApiResponse::err("ERR_INTERNAL", "Encryption task failed"));
        }
    };

    let ws_send_res = state
        .ws
        .send(WsClientMessage::SendMessage {
            to_user_id: peer_id,
            msg_type: MessageType::Text,
            ciphertext: payload.ciphertext_b64.clone(),
            nonce: payload.nonce_b64.clone(),
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        })
        .await;

    if ws_send_res.is_err() {
        // Offline survival: persist encrypted message to SQLite outbox_queue and display pending bubble
        let Ok(Some(my_user_id)) = state.session.current_user_id() else {
            return Ok(ApiResponse::err(
                "ERR_UNAUTHORIZED",
                "Authentication session expired",
            ));
        };

        let local_id = Uuid::new_v4();
        let now = Utc::now();
        let outbox_item = OutboxItem {
            local_id,
            peer_id,
            msg_type: MessageType::Text,
            ciphertext: payload.ciphertext_b64,
            nonce: payload.nonce_b64,
            created_at: now,
            retry_count: 0,
        };
        let pending_msg = LocalMessage {
            id: local_id,
            peer_id,
            sender_id: my_user_id,
            receiver_id: peer_id,
            msg_type: MessageType::Text,
            plaintext: trimmed,
            is_sensitive: moderation.is_sensitive,
            warning_reason: moderation.reason.clone(),
            is_read: false,
            delivery_status: "PENDING".to_string(),
            created_at: now,
        };

        let db_clone = Arc::clone(&state.local_db);
        let msg_for_db = pending_msg.clone();
        match tokio::task::spawn_blocking(move || {
            db_clone.enqueue_outbox(&outbox_item, &msg_for_db)
        })
        .await
        {
            Ok(Ok(())) => {
                let _ = app_handle.emit("chat://new-message", pending_msg);
                let _ = app_handle.emit(
                    "chat://ws-status",
                    state.ws.status_snapshot(&state.local_db),
                );
                return Ok(ApiResponse::ok(SendMessageOutcome {
                    sent: true,
                    queued_offline: true,
                    requires_confirmation: false,
                    moderation: Some(moderation),
                    compressed_bytes: None,
                }));
            }
            Ok(Err(err)) => {
                log::error!("Failed to queue offline text message: {err}");
                return Ok(ApiResponse::err(
                    "ERR_LOCAL_DB",
                    "Failed to save offline message queue",
                ));
            }
            Err(err) => {
                log::error!("Outbox queue task failed: {err}");
                return Ok(ApiResponse::err(
                    "ERR_INTERNAL",
                    "Offline outbox task failed",
                ));
            }
        }
    }

    Ok(ApiResponse::ok(SendMessageOutcome {
        sent: true,
        queued_offline: false,
        requires_confirmation: false,
        moderation: Some(moderation),
        compressed_bytes: None,
    }))
}

#[tauri::command]
async fn send_image_message(
    peer_id: Uuid,
    image_bytes: Vec<u8>,
    force_send: bool,
    app_handle: AppHandle,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<SendMessageOutcome>, String> {
    if image_bytes.is_empty() {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Image payload is empty",
        ));
    }

    let moderator_clone = Arc::clone(&state.moderator);
    let processed = tokio::task::spawn_blocking(move || {
        moderator_clone.scan_and_compress_image_bytes(&image_bytes)
    })
    .await;

    let (webp_bytes, moderation) = match processed {
        Ok(Ok(pair)) => pair,
        Ok(Err(err)) => {
            log::warn!("Image compression/moderation failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_IMAGE_PROCESS",
                format!("Failed to process image: {err}"),
            ));
        }
        Err(err) => {
            log::error!("Image moderation task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_INTERNAL",
                "Image processing task failed",
            ));
        }
    };

    let compressed_len = webp_bytes.len();

    if moderation.is_sensitive && !force_send {
        return Ok(ApiResponse::ok(SendMessageOutcome {
            sent: false,
            queued_offline: false,
            requires_confirmation: true,
            moderation: Some(moderation),
            compressed_bytes: Some(compressed_len),
        }));
    }

    let Some(peer_pub_key) =
        resolve_peer_public_key(&state.api, &state.session, &state.local_db, peer_id).await
    else {
        return Ok(ApiResponse::err(
            "ERR_PEER_KEY",
            "Unable to retrieve recipient E2EE public key",
        ));
    };

    let identity_clone = Arc::clone(&state.identity);
    let webp_for_encrypt = webp_bytes.clone();
    let encrypted = tokio::task::spawn_blocking(move || {
        let shared = e2ee_engine::derive_shared_key(&identity_clone, &peer_pub_key)?;
        e2ee_engine::encrypt_bytes(&shared, &webp_for_encrypt)
    })
    .await;

    let payload = match encrypted {
        Ok(Ok(enc)) => enc,
        Ok(Err(err)) => {
            log::error!("E2EE image encryption failed: {err}");
            return Ok(ApiResponse::err("ERR_E2EE", "Failed to encrypt image"));
        }
        Err(err) => {
            log::error!("E2EE image encryption task failed: {err}");
            return Ok(ApiResponse::err("ERR_INTERNAL", "Encryption task failed"));
        }
    };

    let ws_send_res = state
        .ws
        .send(WsClientMessage::SendMessage {
            to_user_id: peer_id,
            msg_type: MessageType::Image,
            ciphertext: payload.ciphertext_b64.clone(),
            nonce: payload.nonce_b64.clone(),
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        })
        .await;

    if ws_send_res.is_err() {
        let Ok(Some(my_user_id)) = state.session.current_user_id() else {
            return Ok(ApiResponse::err(
                "ERR_UNAUTHORIZED",
                "Authentication session expired",
            ));
        };

        let local_id = Uuid::new_v4();
        let now = Utc::now();
        let data_uri = format!(
            "data:image/webp;base64,{}",
            BASE64_STANDARD.encode(&webp_bytes)
        );
        let outbox_item = OutboxItem {
            local_id,
            peer_id,
            msg_type: MessageType::Image,
            ciphertext: payload.ciphertext_b64,
            nonce: payload.nonce_b64,
            created_at: now,
            retry_count: 0,
        };
        let pending_msg = LocalMessage {
            id: local_id,
            peer_id,
            sender_id: my_user_id,
            receiver_id: peer_id,
            msg_type: MessageType::Image,
            plaintext: data_uri,
            is_sensitive: moderation.is_sensitive,
            warning_reason: moderation.reason.clone(),
            is_read: false,
            delivery_status: "PENDING".to_string(),
            created_at: now,
        };

        let db_clone = Arc::clone(&state.local_db);
        let msg_for_db = pending_msg.clone();
        match tokio::task::spawn_blocking(move || {
            db_clone.enqueue_outbox(&outbox_item, &msg_for_db)
        })
        .await
        {
            Ok(Ok(())) => {
                let _ = app_handle.emit("chat://new-message", pending_msg);
                let _ = app_handle.emit(
                    "chat://ws-status",
                    state.ws.status_snapshot(&state.local_db),
                );
                return Ok(ApiResponse::ok(SendMessageOutcome {
                    sent: true,
                    queued_offline: true,
                    requires_confirmation: false,
                    moderation: Some(moderation),
                    compressed_bytes: Some(compressed_len),
                }));
            }
            Ok(Err(err)) => {
                log::error!("Failed to queue offline image message: {err}");
                return Ok(ApiResponse::err(
                    "ERR_LOCAL_DB",
                    "Failed to save offline image queue",
                ));
            }
            Err(err) => {
                log::error!("Outbox image queue task failed: {err}");
                return Ok(ApiResponse::err(
                    "ERR_INTERNAL",
                    "Offline outbox task failed",
                ));
            }
        }
    }

    Ok(ApiResponse::ok(SendMessageOutcome {
        sent: true,
        queued_offline: false,
        requires_confirmation: false,
        moderation: Some(moderation),
        compressed_bytes: Some(compressed_len),
    }))
}

#[tauri::command]
async fn send_typing(
    peer_id: Uuid,
    is_typing: bool,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    match state
        .ws
        .send(WsClientMessage::Typing {
            to_user_id: peer_id,
            is_typing,
        })
        .await
    {
        Ok(()) => Ok(ApiResponse::ok(true)),
        Err(err) => Ok(ApiResponse::err("ERR_WS_DISCONNECTED", err)),
    }
}

#[tauri::command]
async fn mark_messages_read(
    peer_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<MarkMessagesReadResponse>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let resp = state.api.mark_messages_read(&token, peer_id).await;
    if resp.success {
        let db_clone = Arc::clone(&state.local_db);
        let _ = tokio::task::spawn_blocking(move || {
            let _ = db_clone.mark_messages_read(peer_id, peer_id);
        })
        .await;
    }

    Ok(resp)
}

// ==========================================
// COUPLE MODE (INLOVE) TAURI COMMANDS
// ==========================================

async fn require_active_access_token(state: &AppCoreState) -> Result<String, ApiResponse<()>> {
    match state.api.ensure_fresh_access_token().await {
        Some(token) => Ok(token),
        None => Err(ApiResponse::err(
            "ERR_UNAUTHORIZED",
            "Authentication session expired",
        )),
    }
}

async fn wrap_couple_status(
    state: &AppCoreState,
    resp: ApiResponse<shared_types::CoupleStatusResponse>,
) -> ApiResponse<ClientCoupleStatus> {
    if !resp.success {
        return ApiResponse::err(
            resp.error_code
                .unwrap_or_else(|| "ERR_COUPLE_FAILED".to_string()),
            resp.message
                .unwrap_or_else(|| "Couple request failed".to_string()),
        );
    }

    let Some(data) = resp.data else {
        return ApiResponse::err("ERR_INVALID_RESPONSE", "Missing couple payload");
    };

    if let Some(partner) = &data.partner {
        let partner_clone = partner.clone();
        let db_clone = Arc::clone(&state.local_db);
        let _ = tokio::task::spawn_blocking(move || db_clone.upsert_peer(&partner_clone)).await;
    }

    ApiResponse::ok(ClientCoupleStatus {
        state: data.state,
        couple: data.couple,
        partner: data.partner,
        api_base_url: state.api.api_base_url(),
    })
}

#[tauri::command]
async fn get_couple_status(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientCoupleStatus>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let resp = state.api.get_couple_status(&token).await;
    Ok(wrap_couple_status(&state, resp).await)
}

#[tauri::command]
async fn create_couple(
    couple_title: Option<String>,
    anniversary_date: DateTime<Utc>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientCoupleStatus>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let req = CreateCoupleRequest {
        couple_title,
        anniversary_date,
    };
    let resp = state.api.create_couple(&token, &req).await;
    Ok(wrap_couple_status(&state, resp).await)
}

#[tauri::command]
async fn join_couple(
    invite_code: String,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientCoupleStatus>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let req = JoinCoupleRequest { invite_code };
    let resp = state.api.join_couple(&token, &req).await;
    Ok(wrap_couple_status(&state, resp).await)
}

#[tauri::command]
async fn update_couple_settings(
    couple_title: Option<String>,
    anniversary_date: Option<DateTime<Utc>>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<CoupleInfoDto>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let req = UpdateCoupleSettingsRequest {
        couple_title,
        anniversary_date,
    };
    Ok(state.api.update_couple_settings(&token, &req).await)
}

#[tauri::command]
async fn breakup_couple(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientCoupleStatus>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let resp = state.api.breakup_couple(&token).await;
    Ok(wrap_couple_status(&state, resp).await)
}

#[tauri::command]
async fn list_couple_anniversaries(
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<AnniversaryDto>>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    Ok(state.api.list_anniversaries(&token).await)
}

#[tauri::command]
async fn create_couple_anniversary(
    title: String,
    event_date: DateTime<Utc>,
    is_recurring: Option<bool>,
    icon: Option<String>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<AnniversaryDto>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    let req = CreateAnniversaryRequest {
        title,
        event_date,
        is_recurring: is_recurring.unwrap_or(true),
        icon: icon.unwrap_or_else(|| "heart".to_string()),
    };
    Ok(state.api.create_anniversary(&token, &req).await)
}

#[tauri::command]
async fn update_couple_annive_date(
    love_start_date: DateTime<Utc>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<CoupleInfoDto>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    let req = UpdateAnniveDateRequest { love_start_date };
    Ok(state.api.update_annive_date(&token, &req).await)
}

#[tauri::command]
async fn delete_couple_anniversary(
    id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    Ok(state.api.delete_anniversary(&token, id).await)
}

#[allow(clippy::too_many_arguments)]
#[tauri::command]
async fn create_couple_memory(
    partner_public_key_x25519: String,
    title: String,
    note: String,
    memory_date: NaiveDate,
    image_bytes: Option<Vec<u8>>,
    force_send: bool,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<CreateMemoryOutcome>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let clean_title = title.trim().to_string();
    let clean_note = note.trim().to_string();
    if clean_title.is_empty() || clean_note.is_empty() {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Title and memory note are required",
        ));
    }

    // Step 1: Local AI moderation + WebP < 300KB compression off the UI thread
    let moderator_clone = Arc::clone(&state.moderator);
    let combined_text = format!("{clean_title}\n{clean_note}");
    let scan_result = tokio::task::spawn_blocking(move || {
        let text_mod = moderator_clone.scan_text(&combined_text);
        let compressed_image = match image_bytes {
            Some(raw) if !raw.is_empty() => {
                let (webp, img_mod) = moderator_clone.scan_and_compress_image_bytes(&raw)?;
                Some((webp, img_mod))
            }
            _ => None,
        };
        Ok::<_, crate::ai_moderator::ModerationError>((text_mod, compressed_image))
    })
    .await;

    let (text_mod, image_processed) = match scan_result {
        Ok(Ok(pair)) => pair,
        Ok(Err(err)) => {
            return Ok(ApiResponse::err(
                "ERR_IMAGE_PROCESS",
                format!("Failed to process memory photo: {err}"),
            ));
        }
        Err(err) => {
            log::error!("Memory moderation task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_INTERNAL",
                "Local moderation task failed",
            ));
        }
    };

    let combined_moderation = if text_mod.is_sensitive {
        text_mod
    } else if let Some((_, ref img_mod)) = image_processed
        && img_mod.is_sensitive
    {
        img_mod.clone()
    } else {
        text_mod
    };

    if combined_moderation.is_sensitive && !force_send {
        return Ok(ApiResponse::ok(CreateMemoryOutcome {
            created: false,
            requires_confirmation: true,
            moderation: Some(combined_moderation),
            memory: None,
        }));
    }

    // Step 2: Upload compressed WebP image if attached
    let uploaded_image_url = if let Some((webp_bytes, _)) = image_processed {
        let upload_resp = state
            .api
            .upload_couple_memory_image(&token, webp_bytes)
            .await;
        if !upload_resp.success {
            return Ok(ApiResponse::err(
                upload_resp
                    .error_code
                    .unwrap_or_else(|| "ERR_UPLOAD_FAILED".to_string()),
                upload_resp
                    .message
                    .unwrap_or_else(|| "Failed to upload memory image".to_string()),
            ));
        }
        upload_resp.data.map(|d| d.image_url)
    } else {
        None
    };

    // Step 3: Encrypt memory note using Couple X25519 shared key off the UI thread
    let identity_clone = Arc::clone(&state.identity);
    let note_for_encrypt = clean_note.clone();
    let encrypted = tokio::task::spawn_blocking(move || {
        let shared = e2ee_engine::derive_shared_key(&identity_clone, &partner_public_key_x25519)?;
        e2ee_engine::encrypt_text(&shared, &note_for_encrypt)
    })
    .await;

    let enc_payload = match encrypted {
        Ok(Ok(enc)) => enc,
        Ok(Err(err)) => {
            log::error!("Couple memory E2EE encryption failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_E2EE",
                "Failed to encrypt memory note",
            ));
        }
        Err(err) => {
            log::error!("Couple memory E2EE task failed: {err}");
            return Ok(ApiResponse::err("ERR_INTERNAL", "Encryption task failed"));
        }
    };

    let req = CreateSharedMemoryRequest {
        title: clean_title,
        encrypted_content: enc_payload.ciphertext_b64,
        nonce: enc_payload.nonce_b64,
        image_url: uploaded_image_url,
        memory_date,
    };

    let api_resp = state.api.create_shared_memory(&token, &req).await;
    if !api_resp.success {
        return Ok(ApiResponse::err(
            api_resp
                .error_code
                .unwrap_or_else(|| "ERR_MEMORY_CREATE".to_string()),
            api_resp
                .message
                .unwrap_or_else(|| "Failed to save memory".to_string()),
        ));
    }

    let Some(saved) = api_resp.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing saved memory in response",
        ));
    };

    let decrypted = DecryptedCoupleMemory {
        id: saved.id,
        couple_id: saved.couple_id,
        author_id: saved.author_id,
        title: saved.title,
        note: clean_note,
        image_url: saved.image_url,
        memory_date: saved.memory_date,
        created_at: saved.created_at,
        is_sensitive: combined_moderation.is_sensitive,
        warning_reason: combined_moderation.reason.clone(),
    };

    Ok(ApiResponse::ok(CreateMemoryOutcome {
        created: true,
        requires_confirmation: false,
        moderation: Some(combined_moderation),
        memory: Some(decrypted),
    }))
}

#[tauri::command]
async fn list_couple_memories(
    partner_public_key_x25519: String,
    before_date: Option<NaiveDate>,
    before: Option<DateTime<Utc>>,
    limit: Option<usize>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<DecryptedCoupleMemoriesPage>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let remote = state
        .api
        .get_shared_memories(&token, before_date, before, limit.unwrap_or(30))
        .await;

    if !remote.success {
        return Ok(ApiResponse::err(
            remote
                .error_code
                .unwrap_or_else(|| "ERR_MEMORIES_FETCH".to_string()),
            remote
                .message
                .unwrap_or_else(|| "Failed to fetch couple memories".to_string()),
        ));
    }

    let Some(page) = remote.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing memories payload",
        ));
    };

    let identity_clone = Arc::clone(&state.identity);
    let moderator_clone = Arc::clone(&state.moderator);

    let decrypted_task = tokio::task::spawn_blocking(move || {
        let shared_key =
            e2ee_engine::derive_shared_key(&identity_clone, &partner_public_key_x25519).ok();

        let mut decrypted_list = Vec::with_capacity(page.memories.len());
        for item in page.memories {
            let note = match &shared_key {
                Some(key) => e2ee_engine::decrypt_text(key, &item.encrypted_content, &item.nonce)
                    .unwrap_or_else(|_| "[Không thể giải mã nội dung kỷ niệm]".to_string()),
                None => "[Thiếu khóa E2EE của cặp đôi]".to_string(),
            };

            let mod_res = moderator_clone.scan_text(&note);
            decrypted_list.push(DecryptedCoupleMemory {
                id: item.id,
                couple_id: item.couple_id,
                author_id: item.author_id,
                title: item.title,
                note,
                image_url: item.image_url,
                memory_date: item.memory_date,
                created_at: item.created_at,
                is_sensitive: mod_res.is_sensitive,
                warning_reason: mod_res.reason,
            });
        }

        DecryptedCoupleMemoriesPage {
            memories: decrypted_list,
            next_before_date: page.next_before_date,
            next_before: page.next_before,
            has_more: page.has_more,
        }
    })
    .await;

    match decrypted_task {
        Ok(decrypted_page) => Ok(ApiResponse::ok(decrypted_page)),
        Err(err) => {
            log::error!("Couple memories decrypt task failed: {err}");
            Ok(ApiResponse::err(
                "ERR_INTERNAL",
                "Failed to decrypt couple memories",
            ))
        }
    }
}

#[tauri::command]
async fn delete_shared_memory(
    id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<bool>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };
    Ok(state.api.delete_shared_memory(&token, id).await)
}

// ==========================================
// SOCIAL FEED TAURI COMMANDS
// ==========================================

#[tauri::command]
async fn get_feed_posts(
    before_ts: Option<DateTime<Utc>>,
    before_id: Option<Uuid>,
    limit: Option<usize>,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ClientFeedPage>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let resp = state
        .api
        .get_feed(&token, before_ts, before_id, limit.unwrap_or(15))
        .await;

    if !resp.success {
        return Ok(ApiResponse::err(
            resp.error_code
                .unwrap_or_else(|| "ERR_FEED_FETCH".to_string()),
            resp.message
                .unwrap_or_else(|| "Failed to load feed".to_string()),
        ));
    }

    let Some(page) = resp.data else {
        return Ok(ApiResponse::err(
            "ERR_INVALID_RESPONSE",
            "Missing feed payload",
        ));
    };

    Ok(ApiResponse::ok(ClientFeedPage {
        posts: page.posts,
        next_before_ts: page.next_before_ts,
        next_before_id: page.next_before_id,
        has_more: page.has_more,
        api_base_url: state.api.api_base_url(),
    }))
}

#[tauri::command]
async fn create_feed_post(
    content: String,
    images: Vec<Vec<u8>>,
    visibility: PostVisibility,
    force_send: bool,
    app_handle: AppHandle,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<CreatePostOutcome>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let clean_content = content.trim().to_string();
    if clean_content.is_empty() && images.is_empty() {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Post must contain text or at least 1 image",
        ));
    }
    if images.len() > 4 {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Maximum 4 images allowed per post",
        ));
    }

    let total_images = images.len();
    if total_images > 0 {
        let _ = app_handle.emit(
            "feed://upload-progress",
            FeedUploadProgressEvent {
                stage: "compressing".to_string(),
                current: 0,
                total: total_images,
            },
        );
    }

    // Run local AI text + image moderation & WebP < 300KB compression off the UI thread
    let moderator_clone = Arc::clone(&state.moderator);
    let text_to_scan = clean_content.clone();
    let processed = tokio::task::spawn_blocking(move || {
        let text_mod = if text_to_scan.is_empty() {
            ModerationResult::safe("tier1_skipped_empty", false)
        } else {
            moderator_clone.scan_text(&text_to_scan)
        };

        let mut compressed_list = Vec::with_capacity(images.len());
        let mut sensitive_image_mod: Option<ModerationResult> = None;

        for raw in images {
            if raw.is_empty() {
                continue;
            }
            let (webp, img_mod) = moderator_clone.scan_and_compress_image_bytes(&raw)?;
            if img_mod.is_sensitive && sensitive_image_mod.is_none() {
                sensitive_image_mod = Some(img_mod);
            }
            compressed_list.push(webp);
        }

        Ok::<_, crate::ai_moderator::ModerationError>((
            text_mod,
            sensitive_image_mod,
            compressed_list,
        ))
    })
    .await;

    let (text_mod, sensitive_img_mod, compressed_images) = match processed {
        Ok(Ok(triple)) => triple,
        Ok(Err(err)) => {
            return Ok(ApiResponse::err(
                "ERR_IMAGE_PROCESS",
                format!("Failed to compress post image: {err}"),
            ));
        }
        Err(err) => {
            log::error!("Post moderation/compression task failed: {err}");
            return Ok(ApiResponse::err(
                "ERR_INTERNAL",
                "Local content processing failed",
            ));
        }
    };

    let flagged = if text_mod.is_sensitive {
        Some(text_mod)
    } else {
        sensitive_img_mod
    };

    if let Some(mod_res) = flagged
        && !force_send
    {
        return Ok(ApiResponse::ok(CreatePostOutcome {
            created: false,
            requires_confirmation: true,
            moderation: Some(mod_res),
            post: None,
        }));
    }

    let mut uploaded_urls = Vec::with_capacity(compressed_images.len());
    for (idx, webp_bytes) in compressed_images.into_iter().enumerate() {
        let _ = app_handle.emit(
            "feed://upload-progress",
            FeedUploadProgressEvent {
                stage: "uploading".to_string(),
                current: idx + 1,
                total: total_images,
            },
        );
        let up_resp = state.api.upload_post_image(&token, webp_bytes).await;
        if !up_resp.success {
            return Ok(ApiResponse::err(
                up_resp
                    .error_code
                    .unwrap_or_else(|| "ERR_UPLOAD_FAILED".to_string()),
                up_resp
                    .message
                    .unwrap_or_else(|| "Failed to upload post image".to_string()),
            ));
        }
        if let Some(media) = up_resp.data {
            uploaded_urls.push(media.image_url);
        }
    }

    let media_type = if uploaded_urls.is_empty() {
        "text".to_string()
    } else {
        "image".to_string()
    };
    let req = CreatePostRequest {
        content: clean_content,
        image_urls: uploaded_urls,
        video_url: None,
        video_thumbnail_url: None,
        media_type,
        post_kind: "post".to_string(),
        visibility,
        allow_download: false,
        music_id: None,
        has_music: false,
    };
    let post_resp = state.api.create_post(&token, &req).await;
    if !post_resp.success {
        return Ok(ApiResponse::err(
            post_resp
                .error_code
                .unwrap_or_else(|| "ERR_POST_CREATE".to_string()),
            post_resp
                .message
                .unwrap_or_else(|| "Failed to publish post".to_string()),
        ));
    }

    Ok(ApiResponse::ok(CreatePostOutcome {
        created: true,
        requires_confirmation: false,
        moderation: None,
        post: post_resp.data,
    }))
}

#[tauri::command]
async fn react_feed_post(
    post_id: Uuid,
    reaction_type: ReactionType,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ReactPostResponse>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    Ok(state
        .api
        .react_post(
            &token,
            post_id,
            &ReactPostRequest {
                reaction: Some(reaction_type.to_wire_key().to_string()),
                reaction_type: Some(reaction_type.to_wire_key().to_string()),
            },
        )
        .await)
}

#[tauri::command]
async fn unreact_feed_post(
    post_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<ReactPostResponse>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    Ok(state.api.unreact_post(&token, post_id).await)
}

#[tauri::command]
async fn list_post_comments(
    post_id: Uuid,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<Vec<PostCommentDto>>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    Ok(state.api.get_post_comments(&token, post_id).await)
}

#[tauri::command]
async fn create_post_comment(
    post_id: Uuid,
    content: String,
    force_send: bool,
    state: State<'_, AppCoreState>,
) -> Result<ApiResponse<CreateCommentOutcome>, String> {
    let token = match require_active_access_token(&state).await {
        Ok(t) => t,
        Err(err) => {
            return Ok(ApiResponse::err(
                err.error_code.unwrap_or_default(),
                err.message.unwrap_or_default(),
            ));
        }
    };

    let clean_content = content.trim().to_string();
    if clean_content.is_empty() {
        return Ok(ApiResponse::err(
            "ERR_BAD_REQUEST",
            "Comment cannot be empty",
        ));
    }

    let moderator_clone = Arc::clone(&state.moderator);
    let scan_text = clean_content.clone();
    let moderation =
        match tokio::task::spawn_blocking(move || moderator_clone.scan_text(&scan_text)).await {
            Ok(res) => res,
            Err(err) => {
                log::error!("Comment moderation task failed: {err}");
                return Ok(ApiResponse::err(
                    "ERR_MODERATION",
                    "Failed to run local comment moderation",
                ));
            }
        };

    if moderation.is_sensitive && !force_send {
        return Ok(ApiResponse::ok(CreateCommentOutcome {
            created: false,
            requires_confirmation: true,
            moderation: Some(moderation),
            comment: None,
        }));
    }

    let resp = state
        .api
        .create_post_comment(
            &token,
            post_id,
            &CreateCommentRequest {
                content: clean_content,
                parent_id: None,
            },
        )
        .await;

    if !resp.success {
        return Ok(ApiResponse::err(
            resp.error_code
                .unwrap_or_else(|| "ERR_COMMENT_CREATE".to_string()),
            resp.message
                .unwrap_or_else(|| "Failed to submit comment".to_string()),
        ));
    }

    Ok(ApiResponse::ok(CreateCommentOutcome {
        created: true,
        requires_confirmation: false,
        moderation: Some(moderation),
        comment: resp.data,
    }))
}

fn decode_imgcache_request_path(raw_path: &str) -> Option<String> {
    let mut bytes = Vec::with_capacity(raw_path.len());
    let raw_bytes = raw_path.as_bytes();
    let mut idx = 0;
    while idx < raw_bytes.len() {
        if raw_bytes[idx] == b'%' && idx + 2 < raw_bytes.len() {
            let hex_pair = &raw_path[idx + 1..idx + 3];
            if let Ok(decoded) = u8::from_str_radix(hex_pair, 16) {
                bytes.push(decoded);
                idx += 3;
                continue;
            }
        }
        bytes.push(raw_bytes[idx]);
        idx += 1;
    }

    let decoded = String::from_utf8(bytes).ok()?;
    let trimmed = decoded.trim_start_matches('/');
    let normalized = format!("/{trimmed}");

    // Strict allowlist: only serve backend media paths (prevents SSRF / path traversal)
    if (normalized.starts_with("/uploads/posts/")
        || normalized.starts_with("/uploads/avatars/")
        || normalized.starts_with("/uploads/covers/")
        || normalized.starts_with("/media/couple/"))
        && !normalized.contains("..")
    {
        Some(normalized)
    } else {
        None
    }
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let result = tauri::Builder::default()
        .register_asynchronous_uri_scheme_protocol("imgcache", |ctx, request, responder| {
            let app_handle = ctx.app_handle().clone();
            let raw_path = request.uri().path().to_string();

            tauri::async_runtime::spawn(async move {
                let build_error_response = |status: u16, msg: &'static str| {
                    tauri::http::Response::builder()
                        .status(status)
                        .header("content-type", "text/plain")
                        .body(msg.as_bytes().to_vec())
                };

                let Some(rel_path) = decode_imgcache_request_path(&raw_path) else {
                    if let Ok(resp) = build_error_response(400, "Invalid media cache path") {
                        responder.respond(resp);
                    }
                    return;
                };

                let state = app_handle.state::<AppCoreState>();
                let cache = Arc::clone(&state.image_cache);
                let api = Arc::clone(&state.api);

                match cache.get_or_fetch_signed(&rel_path, &api).await {
                    Ok((bytes, content_type)) => {
                        if let Ok(resp) = tauri::http::Response::builder()
                            .status(200)
                            .header("content-type", content_type)
                            .header("cache-control", "private, max-age=31536000, immutable")
                            .body(bytes)
                        {
                            responder.respond(resp);
                        }
                    }
                    Err(err) => {
                        log::debug!("imgcache miss/fetch failed for {rel_path}: {err}");
                        if let Ok(resp) = build_error_response(404, "Media not found") {
                            responder.respond(resp);
                        }
                    }
                }
            });
        })
        .setup(|app| {
            if cfg!(debug_assertions) {
                app.handle().plugin(
                    tauri_plugin_log::Builder::default()
                        .level(log::LevelFilter::Info)
                        .build(),
                )?;
            }

            let data_dir = app.path().app_local_data_dir()?;
            let cache_root = app
                .path()
                .app_cache_dir()
                .unwrap_or_else(|_| data_dir.clone());
            let img_cache_dir = cache_root.join("img_cache");
            let models_dir = data_dir.join("models");

            let vault = core_vault::build_vault();
            let identity = Arc::new(CryptoIdentity::load_or_generate(&data_dir)?);
            let session = Arc::new(SessionStore::load_or_default(&data_dir)?);
            let profiler = Arc::new(DeviceProfilerState::new(session.saved_optimization()));
            let initial_cache_mb = profiler.optimization().max_image_cache_mb;
            let image_cache = Arc::new(DiskImageCache::open(&img_cache_dir, initial_cache_mb)?);
            let api = Arc::new(ApiClient::new(
                vault,
                Arc::clone(&identity),
                Arc::clone(&session),
            )?);
            let local_db = Arc::new(LocalDb::open(&data_dir)?);
            let moderator = Arc::new(AiModeratorState::new(&models_dir)?);

            app.manage(AppCoreState {
                identity,
                session,
                api,
                local_db,
                moderator,
                profiler,
                image_cache,
                ws: WsManager::new(),
            });

            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            set_custom_server_url,
            get_session_state,
            scan_device_telemetry,
            verify_gate_with_telemetry,
            get_diagnostics_snapshot,
            send_device_diagnostic_report,
            clear_image_cache,
            register_account,
            login_account,
            logout_session,
            get_my_profile,
            get_user_profile,
            update_my_profile,
            upload_avatar,
            upload_cover,
            get_user_mood,
            update_user_mood,
            export_e2ee_identity,
            restore_e2ee_identity,
            change_password,
            list_sessions,
            revoke_session,
            list_blocked_users,
            block_user,
            unblock_user,
            delete_account,
            connect_chat_ws,
            search_users,
            search_friends,
            send_friend_request,
            list_friend_requests,
            respond_friend_request,
            list_friends,
            delete_friend,
            list_conversations,
            open_conversation,
            send_text_message,
            send_image_message,
            send_typing,
            mark_messages_read,
            get_couple_status,
            create_couple,
            join_couple,
            update_couple_settings,
            breakup_couple,
            list_couple_anniversaries,
            create_couple_anniversary,
            update_couple_annive_date,
            delete_couple_anniversary,
            create_couple_memory,
            list_couple_memories,
            delete_shared_memory,
            get_feed_posts,
            get_user_posts,
            create_feed_post,
            react_feed_post,
            unreact_feed_post,
            list_post_comments,
            create_post_comment,
        ])
        .run(tauri::generate_context!());

    if let Err(err) = result {
        log::error!("Error while running Tauri application: {err}");
    }
}
