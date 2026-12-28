pub mod core_vault;
pub mod domain;
pub mod error;
pub mod events;
pub mod network;
pub mod realtime;
pub mod runtime;
pub mod storage;

pub use crate::domain::chat::{ChatMessageItem, ChatThreadState};
pub use crate::domain::couple::{CoupleDashboardState, CoupleWidgetSnapshotRecord};
pub use crate::domain::crypto::{BackupError, KeyBackupPayload};
pub use crate::domain::geo::{
    AreaFilterChipRecord, AreaFilterKind, FriendGeoInput, RadarBlipRecord,
};
pub use crate::domain::pin_policy::{PinAutoLockTimeout, PinSecurityStateRecord};
pub use crate::domain::qr::{ParsedCccdQr, QrMatrixRecord};
pub use crate::domain::video_chunker::{
    DOZ_MASK_PREFIX, DOZ_XOR_KEY, VideoChunkPlan, VideoChunkStepMeta, VideoChunkStreamReader,
    VideoStreamChunkData, mask_video_file,
};
pub use crate::error::{AppError, CoreDiagnosticError, DiagnosticScope, SoulLinkError};
pub use crate::events::{
    CoreEvent, CoreEventListener, FeedStateRecord, LiveChatMessageRecord, LiveRoomRecord,
    MilestoneCelebrationRecord, SystemNotificationRecord, SystemNotificationsFeedRecord,
    WsConnectionState,
};
pub use crate::network::client::{DeviceTelemetryInput, DeviceTelemetrySubmitResult};
pub use crate::network::signing::{
    SignedApiOutcome, extract_api_data, format_reqwest_error, parse_api_json_response,
};
pub use crate::storage as local_cache;
pub use crate::storage::CachedVideoMetaRecord;
pub use crate::storage::media_cache;

use std::{
    fs,
    path::PathBuf,
    sync::{
        Arc, RwLock,
        atomic::{AtomicBool, AtomicI32, AtomicI64, Ordering},
    },
    time::Duration,
};

use aho_corasick::AhoCorasick;
use chrono::Utc;
use obfstr::obfstr;
use serde::{Deserialize, Serialize};
use shared_types::{
    AcceptFriendRequestInput, ApiResponse,
    AppVersionPolicyResponse, AuthResponse, BiometricChallengeResponse, BiometricDeleteResponse,
    BiometricLoginRequest, BiometricRegisterRequest, BiometricRegisterResponse,
    BiometricResetPasswordRequest, BiometricResetPasswordResponse, BreakupTerminateRequest,
    ChangePasswordRequest, ChatBackupExportResponse, ClearConversationMessagesResponse,
    CloudBackupSyncItem, CloudBackupSyncRequest, CloudBackupSyncResponse, CloudStatusResponse,
    CoupleStatusResponse, CreateCommentRequest, CreateCoupleRequest, CreateGroupFeedEntryRequest,
    CreateGroupRequest, CreatePostRequest, CreateReportRequest, CreateReportResponse,
    DeviceCheckRequest, FeedPostDto, FriendItemDto, FriendLocationDto, FriendMoodStatusDto,
    FriendRequestDto,
    FriendRequestsListDto, GroupEntryKind, GroupFeedEntryDto, GroupMemberDto, GroupSummaryDto,
    GroupType, InviteGroupMemberRequest, JoinCoupleRequest,
    JoinGroupByInviteRequest, KeyBackupAttemptRequest, KeyBackupAttemptResponse,
    KeyBackupPayloadDto, LiveRoomDto, LiveRoomsListResponse, LoginRequest, MarkNotificationsReadRequest,
    MarkNotificationsReadResponse, MarkSystemNotificationsReadRequest,
    MarkSystemNotificationsReadResponse, MarryCoupleRequest, MessageHistoryResponse, MessageReactionDto,
    NotificationItemDto, PostCommentDto, PostVisibility, PublicUserProfileDto, ReactMessageRequest,
    ReactMessageResponse, ReactivateAccountResponse, RefreshTokenRequest, RegisterRequest,
    RespondFriendRequestInput, RespondFriendRequestResult, RevokeCccdRequest,
    SendFriendRequestInput, StartLiveRoomRequest, StoryAuthorBucketDto, StoryDto, StoryReplyMetadata,
    SystemNotificationDto, SystemNotificationsListResponse,
    UpdateCloudSettingsRequest, UpdateHandleRequest, UpdateHandleResponse, UpdateLocationRequest,
    UpdateMoodRequest, UpdatePrivacyRequest,
    UpdatePrivacyResponse, UpdateProfileRequest, UploadedChatFileResponse, UploadedMediaResponse,
    UploadedReportEvidenceResponse, UserLocationDto, UserMoodDto, UserProfile, UserSearchResultDto,
    UserSessionDto, VerifyCccdRequest, VerifyCccdResponse,
    VerifyOwnerRequest, VerifyOwnerResponse, WsClientMessage, direct_conversation_id,
    group_conversation_id,
};
use uuid::Uuid;

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use crate::core_vault::{SharedVault, build_vault};
use crate::domain::chat::group_entry_dto_to_record;
use crate::domain::crypto::{
    IdentityKeyPair, decrypt_private_key_backup as core_decrypt_private_key_backup,
    encrypt_private_key_backup as core_encrypt_private_key_backup,
};

uniffi::setup_scaffolding!();

#[uniffi::export]
pub fn encrypt_private_key_backup(
    private_key_bytes: Vec<u8>,
    pin_6_digits: String,
) -> Result<KeyBackupPayload, BackupError> {
    core_encrypt_private_key_backup(private_key_bytes, pin_6_digits)
}

#[uniffi::export]
pub fn decrypt_private_key_backup(
    backup_payload: KeyBackupPayload,
    pin_6_digits: String,
) -> Result<Vec<u8>, BackupError> {
    core_decrypt_private_key_backup(backup_payload, pin_6_digits)
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CoreStatusDto {
    pub device_id: String,
    pub public_key_x25519: String,
    pub api_base_url: String,
    pub stage: String,
    pub core_version: String,
    pub page_size_16kb_ready: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AppVersionPolicyDto {
    pub latest_version_code: i32,
    pub min_supported_version_code: i32,
    pub update_url: String,
    pub force_update_message: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct TelemetryAuthContextDto {
    pub device_id: String,
    pub api_base_url: String,
    pub user_id: Option<String>,
    pub access_token: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct EncryptedPayloadDto {
    pub ciphertext_b64: String,
    pub nonce_b64: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ModerationCheckDto {
    pub flagged: bool,
    pub reason: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct SignedHeadersDto {
    pub device_id: String,
    pub timestamp: String,
    pub nonce: String,
    pub signature: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AuthSessionDto {
    pub user_id: String,
    pub username: String,
    pub display_name: String,
    pub access_token: String,
    pub is_locked_grace_period: bool,
    pub grace_expires_at: Option<String>,
    pub sensitive_change_locked_until: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ActiveSessionItemDto {
    pub id: String,
    pub device_id: String,
    pub device_model: String,
    pub platform: String,
    pub ip_address: String,
    pub is_current: bool,
    pub created_at: String,
    pub last_active_at: String,
    pub expires_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CloudStatusRecord {
    pub enabled: bool,
    pub used_bytes: i64,
    pub quota_bytes: i64,
    pub has_chat_key: bool,
    pub active_device_id: Option<String>,
    pub chat_key_salt: Option<String>,
    pub chat_key_verifier: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CloudBackupSyncItemInput {
    pub message_id: Option<String>,
    pub peer_id: Option<String>,
    pub msg_type: Option<String>,
    pub encrypted_payload: String,
    pub nonce: Option<String>,
    pub created_at: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CloudBackupSyncRecord {
    pub synced_count: u64,
    pub used_bytes: i64,
    pub quota_bytes: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ChatBackupExportItemRecord {
    pub id: String,
    pub sender_id: String,
    pub receiver_id: String,
    pub msg_type: String,
    pub encrypted_payload: Option<String>,
    pub ciphertext: String,
    pub nonce: String,
    pub payload_size_bytes: i64,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ChatBackupExportRecord {
    pub items: Vec<ChatBackupExportItemRecord>,
    pub next_before: Option<String>,
    pub has_more: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ReactivateAccountRecord {
    pub reactivated: bool,
    pub account_status: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct BiometricChallengeDto {
    pub challenge_id: String,
    pub challenge: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UpdateHandleRecord {
    pub handle: String,
    pub handle_updated_at_iso: String,
    pub next_available_at_iso: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UserProfileRecord {
    pub id: String,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub cover_url: Option<String>,
    pub bio: String,
    pub mood_status: String,
    pub nickname_for_partner: String,
    pub birthday: Option<String>,
    pub gender: String,
    pub profile_theme: String,
    pub is_online: bool,
    pub is_verified_real_user: bool,
    pub is_private: bool,
    pub phone_number: Option<String>,
    pub email: Option<String>,
    pub last_seen_at: String,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MessageRecord {
    pub id: String,
    pub message_type: String,
    pub sender_id: String,
    pub sender_name: String,
    pub content: String,
    pub reply_to_id: Option<String>,
    pub reply_preview: Option<String>,
    pub reply_to_story_json: Option<String>,
    pub image_media_ids: Vec<String>,
    pub video_url: Option<String>,
    pub video_thumbnail_media_id: Option<String>,
    pub memory_title: Option<String>,
    pub memory_date: Option<String>,
    pub is_mine: bool,
    pub is_liked: bool,
    pub is_recalled: bool,
    pub sent_at: String,
    pub is_encrypted: bool,
    pub decrypt_error: Option<String>,
    pub delivery_status: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ArchivedConversationRecord {
    pub conversation_type: String,
    pub target_id: String,
    pub title: String,
    pub subtitle: String,
    pub avatar_url: Option<String>,
    pub last_message_preview: Option<String>,
    pub archived_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ArchivedMessageSearchHitRecord {
    pub message_id: String,
    pub conversation_type: String,
    pub target_id: String,
    pub conversation_title: String,
    pub avatar_url: Option<String>,
    pub sender_id: String,
    pub sender_name: String,
    pub content: String,
    pub message_type: String,
    pub sent_at: String,
    pub created_at_iso: String,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct AnniversaryRecord {
    pub id: String,
    pub couple_id: String,
    pub title: String,
    pub event_date: String,
    pub is_recurring: bool,
    pub icon: String,
    pub days_remaining: i64,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct MoodRecord {
    pub user_id: String,
    pub emoji: String,
    pub status_text: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct JournalMemoryRecord {
    pub id: String,
    pub title: String,
    pub note: String,
    pub memory_date: String,
    pub media_id: String,
    pub aspect_ratio: f32,
    pub location: String,
    pub is_favorite: bool,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct CoupleMilestoneRecord {
    pub milestone_days: i64,
    pub icon_key: String,
    pub title: String,
    pub emoji: String,
    pub unlocked: bool,
    pub unlocked_at: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CachedCoupleWidgetRecord {
    pub is_paired: bool,
    pub couple_status: String,
    pub love_start_date: Option<String>,
    pub love_days_count: i64,
    pub frozen_days: Option<i64>,
    pub my_display_name: String,
    pub partner_name: Option<String>,
    pub milestone_emoji: Option<String>,
    pub milestone_title: Option<String>,
    pub milestone_days: Option<i64>,
    pub next_milestone_days: Option<i64>,
    pub updated_at: String,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct CoupleDashboardRecord {
    pub is_paired: bool,
    pub couple_status: String,
    pub love_days_count: i64,
    pub partner_id: Option<String>,
    pub partner_name: Option<String>,
    pub partner_username: Option<String>,
    pub partner_avatar_url: Option<String>,
    pub partner_is_verified: bool,
    pub invite_code: Option<String>,
    pub married_at: Option<String>,
    pub frozen_days: Option<i64>,
    pub marriage_confirmed_by: Vec<String>,
    pub breakup_requested_at: Option<String>,
    pub breakup_requested_by: Option<String>,
    pub scheduled_delete_at: Option<String>,
    pub reunion_confirmed_by: Vec<String>,
    pub next_milestone_days: Option<i64>,
    pub latest_unlocked_milestone_days: Option<i64>,
    pub anniversary_years: Option<i32>,
    pub milestones: Vec<CoupleMilestoneRecord>,
    pub status_message: Option<String>,
    pub current_mood: Option<MoodRecord>,
    pub anniversaries: Vec<AnniversaryRecord>,
    pub memories: Vec<JournalMemoryRecord>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UploadedChatFileRecord {
    pub url: String,
    pub file_url: String,
    pub file_name: String,
    pub file_size: u64,
    pub mime_type: String,
    pub message_type: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MessageReactionRecord {
    pub user_id: String,
    pub emoji: String,
    pub created_at: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MessageReactionUpdateRecord {
    pub conversation_id: String,
    pub message_id: String,
    pub reactions: Vec<MessageReactionRecord>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UploadedVideoRecord {
    pub video_id: String,
    pub video_url: String,
    pub thumbnail_media_id: String,
    pub thumbnail_url: Option<String>,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub size_bytes: u64,
}

#[uniffi::export(callback_interface)]
pub trait VideoUploadProgressListener: Send + Sync {
    fn on_progress(
        &self,
        uploaded_bytes: u64,
        total_bytes: u64,
        chunk_index: u32,
        total_chunks: u32,
    );
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MediaAuthHeadersDto {
    pub full_url: String,
    pub authorization: String,
    pub device_id: String,
    pub timestamp: String,
    pub nonce: String,
    pub signature: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ProtectedMediaRangeResult {
    pub status_code: u16,
    pub content_range: Option<String>,
    pub content_type: Option<String>,
    pub bytes: Vec<u8>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct HealthProbeResult {
    pub status_code: u16,
    pub rtt_ms: u64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FriendMoodStatusRecord {
    pub user_id: String,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub emoji: String,
    pub status_text: String,
    pub updated_at: Option<String>,
    pub is_couple: bool,
    pub is_online: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AttachedProductSummaryRecord {
    pub id: String,
    pub title: String,
    pub price: i64,
    pub thumbnail_url: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FeedPostRecord {
    pub id: String,
    pub author_id: String,
    pub author_username: String,
    pub author_display_name: String,
    pub author_avatar_url: Option<String>,
    pub author_is_verified_real_user: bool,
    pub content: String,
    pub image_urls: Vec<String>,
    pub video_url: Option<String>,
    pub video_thumbnail_url: Option<String>,
    pub thumbnail_url: Option<String>,
    pub video_thumbnail_media_id: Option<String>,
    pub media_type: String,
    pub post_kind: String,
    pub visibility: String,
    pub likes_count: i64,
    pub comments_count: i64,
    pub is_liked: bool,
    pub is_bookmarked: bool,
    pub allow_download: bool,
    pub music_id: Option<String>,
    pub has_music: bool,
    pub attached_product_id: Option<String>,
    pub attached_product: Option<AttachedProductSummaryRecord>,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PublicUserProfileRecord {
    pub id: String,
    pub display_name: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub cover_url: Option<String>,
    pub bio: String,
    pub is_verified: bool,
    pub is_private: bool,
    pub is_online: bool,
    pub relation_status: String,
    pub pending_direction: Option<String>,
    pub friendship_id: Option<String>,
    pub posts: Vec<FeedPostRecord>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PostCommentRecord {
    pub id: String,
    pub post_id: String,
    pub author_id: String,
    pub author_username: String,
    pub author_display_name: String,
    pub author_avatar_url: Option<String>,
    pub author_is_verified_real_user: bool,
    pub content: String,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupSummaryRecord {
    pub id: String,
    pub name: String,
    pub description: String,
    pub avatar_url: Option<String>,
    pub group_type: String,
    pub invite_code: String,
    pub owner_id: String,
    pub members_count: i64,
    pub my_role: Option<String>,
    pub is_member: bool,
    pub last_message_preview: Option<String>,
    pub last_message_at: Option<String>,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupMemberRecord {
    pub user_id: String,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub is_verified_real_user: bool,
    pub is_online: bool,
    pub role: String,
    pub joined_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupFeedEntryRecord {
    pub id: String,
    pub group_id: String,
    pub author_id: String,
    pub author_username: String,
    pub author_display_name: String,
    pub author_avatar_url: Option<String>,
    pub author_is_verified_real_user: bool,
    pub entry_kind: String,
    pub content: String,
    pub image_urls: Vec<String>,
    pub video_url: Option<String>,
    pub video_thumbnail_url: Option<String>,
    pub video_thumbnail_media_id: Option<String>,
    pub reply_to_id: Option<String>,
    pub reply_preview: Option<String>,
    pub is_recalled: bool,
    pub comments_count: i64,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct NotificationRecord {
    pub id: String,
    pub notification_type: String,
    pub actor_id: String,
    pub actor_username: String,
    pub actor_display_name: String,
    pub actor_avatar_url: Option<String>,
    pub actor_is_verified_real_user: bool,
    pub post_id: Option<String>,
    pub comment_id: Option<String>,
    pub reference_id: Option<String>,
    pub preview_text: String,
    pub is_read: bool,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NotificationsSnapshotRecord {
    pub notifications: Vec<NotificationRecord>,
    pub unread_notifications_count: i64,
    pub unread_messages_count: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CallSignalRecord {
    pub signal_type: String,
    pub call_id: String,
    pub peer_id: String,
    pub peer_name: Option<String>,
    pub peer_avatar: Option<String>,
    pub is_video: bool,
    pub sdp: Option<String>,
    pub candidate: Option<String>,
    pub sdp_mid: Option<String>,
    pub sdp_mline_index: Option<i32>,
    pub duration_sec: u64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UserContactMetadataRecord {
    pub phone_number: String,
    pub email: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UserSearchRecord {
    pub id: String,
    pub username: String,
    pub display_name: String,
    pub public_key_x25519: String,
    pub avatar_url: Option<String>,
    pub bio: String,
    pub is_online: bool,
    pub is_verified_real_user: bool,
    pub is_private: bool,
    pub relation_status: String,
    pub relation_type: Option<String>,
    pub mood_emoji: String,
    pub mood_text: String,
    pub friendship_id: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FriendRequestRecord {
    pub id: String,
    pub requester_id: String,
    pub addressee_id: String,
    pub status: String,
    pub relation_type: String,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AcceptFriendResultRecord {
    pub id: String,
    pub status: String,
    pub relation_type: String,
    pub couple_paired: bool,
    pub couple_id: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PendingFriendRequestRecord {
    pub id: String,
    pub user_id: String,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub is_online: bool,
    pub is_verified_real_user: bool,
    pub relation_type: String,
    pub bio: String,
    pub mood_emoji: String,
    pub mood_text: String,
    pub created_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FriendRequestsSnapshotRecord {
    pub incoming: Vec<PendingFriendRequestRecord>,
    pub outgoing: Vec<PendingFriendRequestRecord>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UserLocationRecord {
    pub user_id: String,
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    pub is_sharing_enabled: bool,
    pub updated_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FriendLocationInfo {
    pub user_id: String,
    pub friendship_id: String,
    pub username: String,
    pub display_name: String,
    pub avatar_url: Option<String>,
    pub relation_type: String,
    pub is_online: bool,
    pub is_verified_real_user: bool,
    pub mood_emoji: String,
    pub mood_text: String,
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    pub distance_km: Option<f64>,
    pub is_sharing_enabled: bool,
    pub updated_at: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryRecord {
    pub id: String,
    pub author_id: String,
    pub author_username: String,
    pub author_display_name: String,
    pub author_avatar_url: Option<String>,
    pub media_type: String,
    pub media_url: String,
    pub thumbnail_url: Option<String>,
    pub caption: String,
    pub caption_color_argb: i64,
    pub music_track_id: Option<String>,
    pub is_archived: bool,
    pub is_viewed: bool,
    pub is_expired: bool,
    pub is_mine: bool,
    pub user_reaction: Option<String>,
    pub total_reactions: i64,
    pub created_at_ms: i64,
    pub expires_at_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryAuthorBucketRecord {
    pub author_id: String,
    pub author_username: String,
    pub author_display_name: String,
    pub author_avatar_url: Option<String>,
    pub is_mine: bool,
    pub has_unviewed: bool,
    pub stories: Vec<StoryRecord>,
}

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
pub(crate) struct PersistedSession {
    pub(crate) access_token: Option<String>,
    pub(crate) refresh_token: Option<String>,
    pub(crate) user_id: Option<String>,
    pub(crate) username: Option<String>,
    pub(crate) display_name: Option<String>,
    #[serde(default)]
    pub(crate) sensitive_change_locked_until: Option<String>,
}

#[derive(uniffi::Object)]
pub struct SoulLinkEngine {
    data_dir: PathBuf,
    media_cache_dir: PathBuf,
    disk_cache_key: Arc<RwLock<[u8; 32]>>,
    local_cache: local_cache::LocalCacheDb,
    vault: SharedVault,
    api_base_url: Arc<RwLock<String>>,
    identity: Arc<IdentityKeyPair>,
    session: Arc<RwLock<PersistedSession>>,
    http: reqwest::Client,
    server_time_offset_secs: Arc<AtomicI64>,
    clock_synced: Arc<AtomicBool>,
    text_filter: AhoCorasick,
    event_bus: Arc<events::CoreEventBus>,
    http_ctx: Arc<network::client::CoreHttpContext>,
    feed_store: Arc<domain::state_store::FeedStateStore>,
    chat_service: Arc<domain::chat::ChatDomainService>,
    realtime: Arc<realtime::RealtimeCoordinator>,
}

#[uniffi::export(async_runtime = "tokio")]
impl SoulLinkEngine {
    #[uniffi::constructor]
    pub fn new(data_dir: String, api_base_url: String) -> Result<Arc<Self>, AppError> {
        let _ = runtime::core_runtime()?;
        let dir = PathBuf::from(data_dir.trim());
        let media_cache_dir = dir.join("media_cache");
        let session_path = dir.join("session.json");
        let session = if session_path.exists() {
            fs::read_to_string(&session_path)
                .ok()
                .and_then(|raw| serde_json::from_str::<PersistedSession>(&raw).ok())
                .unwrap_or_default()
        } else {
            PersistedSession::default()
        };
        let identity = Arc::new(IdentityKeyPair::load_or_create_for_user(
            &dir,
            session.user_id.as_deref(),
        )?);
        let local_cache = local_cache::LocalCacheDb::open(&dir)?;
        let disk_cache_key = Arc::new(RwLock::new(media_cache::derive_disk_cache_key(
            &identity.secret_key_bytes(),
        )?));
        let vault = build_vault();
        let resolved_url = if api_base_url.trim().is_empty() {
            vault.api_base_url()
        } else {
            api_base_url.trim().trim_end_matches('/').to_string()
        };

        let tls_config = network::tls_pinning::build_pinned_rustls_config(&*vault)?;
        let http = reqwest::Client::builder()
            .use_preconfigured_tls((*tls_config).clone())
            .redirect(reqwest::redirect::Policy::none())
            .connect_timeout(Duration::from_secs(15))
            .timeout(Duration::from_secs(30))
            .tcp_keepalive(Duration::from_secs(30))
            .pool_idle_timeout(Duration::from_secs(60))
            .pool_max_idle_per_host(8)
            .tcp_nodelay(true)
            .build()
            .map_err(|err| AppError::Network {
                reason: format!("Không thể khởi tạo HTTP client: {err}"),
            })?;

        // Fast < 1ms on-device keyword filter (zero-server-knowledge moderation layer 1)
        let patterns = [
            "scam-link",
            "phishing",
            "chuyen khoan gap",
            "otp cua ban",
            "hack tai khoan",
        ];
        let text_filter = AhoCorasick::builder()
            .ascii_case_insensitive(true)
            .build(patterns)
            .map_err(|err| AppError::InvalidInput {
                reason: format!("Failed to build moderation automaton: {err}"),
            })?;

        let api_base_url_arc = Arc::new(RwLock::new(resolved_url));
        let session_arc = Arc::new(RwLock::new(session));
        let server_time_offset_secs = Arc::new(AtomicI64::new(0));
        let clock_synced = Arc::new(AtomicBool::new(false));
        let event_bus = Arc::new(events::CoreEventBus::new());
        let persisted_fp = local_cache
            .get_app_setting(network::client::SETTING_KEY_DEVICE_FINGERPRINT)
            .ok()
            .flatten()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let device_fingerprint = Arc::new(RwLock::new(persisted_fp));
        let http_ctx = Arc::new(network::client::CoreHttpContext {
            session_file_path: session_path,
            http: http.clone(),
            vault: vault.clone(),
            local_cache: local_cache.clone(),
            event_bus: event_bus.clone(),
            device_id: identity.device_id.clone(),
            device_fingerprint,
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: api_base_url_arc.clone(),
            session: session_arc.clone(),
            server_time_offset_secs: server_time_offset_secs.clone(),
            clock_synced: clock_synced.clone(),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(AtomicI32::new(0)),
            app_version_name: Arc::new(RwLock::new(String::new())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(std::sync::OnceLock::new()),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });
        http_ctx.reconcile_session_device_mismatch();
        let feed_store = Arc::new(domain::state_store::FeedStateStore::new(
            &local_cache,
            event_bus.clone(),
        ));
        let chat_service = Arc::new(domain::chat::ChatDomainService::new(
            identity.clone(),
            http_ctx.clone(),
            local_cache.clone(),
            event_bus.clone(),
        ));
        let realtime = Arc::new(realtime::RealtimeCoordinator::new(
            chat_service.clone(),
            feed_store.clone(),
            http_ctx.clone(),
            local_cache.clone(),
            event_bus.clone(),
        )?);
        let weak_realtime = Arc::downgrade(&realtime);
        let weak_chat = Arc::downgrade(&chat_service);
        let weak_feed = Arc::downgrade(&feed_store);
        let media_cache_root = media_cache_dir.clone();
        http_ctx.set_session_cleanup_hook(Arc::new(move || {
            if let Some(rt) = weak_realtime.upgrade() {
                rt.disconnect();
            }
            if let Some(chat) = weak_chat.upgrade() {
                chat.reset_on_logout();
            }
            if let Some(feed) = weak_feed.upgrade() {
                feed.reset_on_logout();
            }
            if media_cache_root.is_dir() {
                let dir_to_remove = media_cache_root.clone();
                if let Ok(handle) = tokio::runtime::Handle::try_current() {
                    handle.spawn_blocking(move || {
                        let _ = fs::remove_dir_all(&dir_to_remove);
                    });
                } else {
                    let _ = fs::remove_dir_all(&dir_to_remove);
                }
            }
        }));

        Ok(Arc::new(Self {
            data_dir: dir,
            media_cache_dir,
            disk_cache_key,
            local_cache,
            vault,
            api_base_url: api_base_url_arc,
            identity,
            session: session_arc,
            http,
            server_time_offset_secs,
            clock_synced,
            text_filter,
            event_bus,
            http_ctx,
            feed_store,
            chat_service,
            realtime,
        }))
    }

    pub fn set_device_fingerprint(&self, fingerprint: String) {
        let trimmed = fingerprint.trim().to_string();
        if trimmed.is_empty() {
            return;
        }
        let effective = if let Ok(Some(existing)) = self
            .local_cache
            .get_app_setting(network::client::SETTING_KEY_DEVICE_FINGERPRINT)
            && !existing.trim().is_empty()
        {
            existing.trim().to_string()
        } else {
            let _ = self
                .local_cache
                .set_app_setting(network::client::SETTING_KEY_DEVICE_FINGERPRINT, &trimmed);
            trimmed
        };
        if let Ok(mut guard) = self.http_ctx.device_fingerprint.write() {
            *guard = Some(effective);
        }
        self.http_ctx.reconcile_session_device_mismatch();
    }

    pub fn set_device_model(&self, device_model: String) {
        let clean = device_model.trim().chars().take(128).collect::<String>();
        if clean.is_empty() {
            return;
        }
        if let Ok(mut guard) = self.http_ctx.device_model.write() {
            *guard = clean;
        }
    }

    pub async fn check_device_ban_status(&self) -> Result<Option<String>, AppError> {
        let endpoint = self.http_ctx.full_endpoint_url("/api/v1/device/check");
        let payload = DeviceCheckRequest {
            device_fingerprint: self.http_ctx.effective_device_id(),
        };
        let resp = self
            .http
            .post(&endpoint)
            .json(&payload)
            .send()
            .await
            .map_err(|err| AppError::Network {
                reason: format!("Không thể kiểm tra trạng thái thiết bị: {err}"),
            })?;

        if resp.status() == reqwest::StatusCode::FORBIDDEN {
            let raw = resp.text().await.unwrap_or_default();
            if raw.contains("DEVICE_BANNED") {
                let reason = serde_json::from_str::<serde_json::Value>(&raw)
                    .ok()
                    .and_then(|v| {
                        v.get("reason")
                            .or_else(|| v.get("message"))
                            .and_then(|r| r.as_str())
                            .map(ToString::to_string)
                    })
                    .unwrap_or_else(|| {
                        "Thiết bị này đã bị khóa vĩnh viễn do vi phạm nghiêm trọng chính sách của Meyin.".to_string()
                    });
                let _ = self.logout();
                self.event_bus.emit(events::CoreEvent::DeviceBanned {
                    reason: reason.clone(),
                });
                return Ok(Some(reason));
            }
        }
        Ok(None)
    }

    pub fn get_sensitive_change_locked_until(&self) -> Option<String> {
        self.session
            .read()
            .ok()
            .and_then(|s| s.sensitive_change_locked_until.clone())
    }

    pub fn register_event_listener(&self, listener: Box<dyn CoreEventListener>) -> u64 {
        self.event_bus.register_listener(listener)
    }

    pub fn unregister_event_listener(&self, listener_id: u64) {
        self.event_bus.unregister_listener(listener_id);
    }

    pub fn get_active_diagnostic_errors(&self) -> Vec<CoreDiagnosticError> {
        self.event_bus.active_diagnostics()
    }

    pub fn clear_diagnostic_error(&self, scope: DiagnosticScope) {
        self.event_bus.clear_diagnostic(scope);
    }

    pub fn get_app_setting(&self, key: String) -> Option<String> {
        self.local_cache.get_app_setting(&key).ok().flatten()
    }

    pub fn set_app_setting(&self, key: String, value: String) -> Result<(), AppError> {
        self.local_cache.set_app_setting(&key, &value)
    }

    pub fn set_app_version(&self, version_code: i32, version_name: String) {
        self.http_ctx
            .app_version_code
            .store(version_code, Ordering::Relaxed);
        if let Ok(mut guard) = self.http_ctx.app_version_name.write() {
            *guard = version_name.trim().to_string();
        }
    }

    pub async fn fetch_app_version_policy(&self) -> Result<AppVersionPolicyDto, AppError> {
        let url = self
            .http_ctx
            .full_endpoint_url("/api/v1/app/version-policy");
        let version_code = self.http_ctx.app_version_code.load(Ordering::Relaxed);
        let http = self.http.clone();

        let mut req = http
            .get(&url)
            .timeout(Duration::from_secs(10))
            .header(
                "x-platform",
                network::client::client_platform_header_value(),
            );
        if version_code > 0 {
            req = req.header("x-app-version-code", version_code.to_string());
        }
        let resp = req.send().await.map_err(|err| AppError::Network {
            reason: format!("Không thể kiểm tra chính sách phiên bản tại {url}: {err}"),
        })?;
        let status = resp.status();
        let raw_body = resp.text().await.map_err(|err| AppError::Network {
            reason: format!("Không đọc được phản hồi chính sách phiên bản từ {url}: {err}"),
        })?;
        if !status.is_success() {
            return Err(AppError::Api {
                code: format!("HTTP_{}", status.as_u16()),
                detail: format!("HTTP {status} tại {url}: {raw_body}"),
            });
        }
        let parsed =
            serde_json::from_str::<AppVersionPolicyResponse>(&raw_body).map_err(|err| {
                AppError::Api {
                    code: "JSON_DECODE_ERROR".to_string(),
                    detail: format!("Lỗi giải mã chính sách phiên bản từ {url}: {err}"),
                }
            })?;
        Ok(AppVersionPolicyDto {
            latest_version_code: parsed.latest_version_code,
            min_supported_version_code: parsed.min_supported_version_code,
            update_url: parsed.update_url,
            force_update_message: parsed.force_update_message,
        })
    }

    pub fn remove_app_setting(&self, key: String) -> Result<(), AppError> {
        self.local_cache.remove_app_setting(&key)
    }

    pub fn get_cached_feed_posts(
        &self,
        bucket: String,
    ) -> Result<Vec<FeedPostRecord>, SoulLinkError> {
        self.local_cache.get_feed_bucket(&bucket)
    }

    pub fn get_cached_video_meta(
        &self,
        video_url: String,
    ) -> Result<Option<CachedVideoMetaRecord>, SoulLinkError> {
        self.local_cache.get_cached_video_meta(&video_url)
    }

    pub fn get_cached_notifications(&self) -> Result<Vec<NotificationRecord>, SoulLinkError> {
        self.local_cache.get_cached_notifications()
    }

    pub fn get_viewed_story_ids(&self) -> Result<Vec<String>, SoulLinkError> {
        self.local_cache.list_viewed_story_ids()
    }

    pub fn mark_story_viewed_local(&self, story_id: String) -> Result<(), SoulLinkError> {
        self.local_cache.mark_story_viewed(&story_id)
    }

    // =========================================================================
    // PHASE 2 CROSS-PLATFORM DOMAIN & NETWORK ENGINE APIS (FEED, COUPLE, VIDEO, QR, PIN, TELEMETRY)
    // =========================================================================

    pub fn get_feed_state_snapshot(&self) -> FeedStateRecord {
        self.feed_store.snapshot()
    }

    pub async fn fetch_couple_dashboard_state(&self) -> Result<CoupleDashboardState, AppError> {
        let my_name = self.get_profile_snapshot().display_name;
        network::endpoints::fetch_couple_dashboard_state(&self.http_ctx, &my_name).await
    }

    pub fn get_couple_widget_snapshot(&self) -> Option<CoupleWidgetSnapshotRecord> {
        self.local_cache
            .get_couple_widget_recomputed()
            .ok()
            .flatten()
            .map(|rec| domain::couple::cached_widget_to_snapshot(&rec))
    }

    pub fn mark_milestone_celebrated(&self, milestone_days: i64) -> Result<(), SoulLinkError> {
        if milestone_days > 0 {
            self.local_cache
                .set_last_celebrated_milestone_days(milestone_days)?;
        }
        Ok(())
    }

    pub fn extract_display_initials(&self, name: String) -> String {
        domain::couple::extract_initials(&name)
    }

    pub fn plan_video_chunks(
        &self,
        total_size: u64,
        chunk_size: u64,
    ) -> Result<VideoChunkPlan, SoulLinkError> {
        domain::video_chunker::plan_video_chunks(total_size, chunk_size)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn upload_video_from_stream(
        &self,
        resume_key: String,
        file_name: String,
        total_size: u64,
        thumbnail_bytes: Vec<u8>,
        width: u32,
        height: u32,
        duration_ms: u64,
        stream_reader: Box<dyn VideoChunkStreamReader>,
        progress_listener: Box<dyn VideoUploadProgressListener>,
    ) -> Result<UploadedVideoRecord, SoulLinkError> {
        domain::video_chunker::upload_video_from_stream_chunked(
            &self.http_ctx,
            &self.active_media_cache_dir(),
            &self.current_disk_cache_key(),
            resume_key,
            file_name,
            total_size,
            thumbnail_bytes,
            width,
            height,
            duration_ms,
            Arc::from(stream_reader),
            Some(progress_listener.as_ref()),
        )
        .await
    }

    pub async fn refresh_session_token(&self) -> Result<String, AppError> {
        self.try_refresh_access_token().await
    }

    pub fn parse_cccd_qr(&self, raw_qr: String) -> Result<ParsedCccdQr, SoulLinkError> {
        domain::qr::parse_cccd_qr(&raw_qr)
    }

    pub fn validate_manual_cccd(
        &self,
        cccd_number: String,
        birth_year: Option<i32>,
    ) -> Result<ParsedCccdQr, SoulLinkError> {
        domain::qr::validate_manual_cccd(&cccd_number, birth_year)
    }

    pub fn generate_qr_matrix(&self, text: String) -> Result<QrMatrixRecord, SoulLinkError> {
        domain::qr::generate_qr_matrix(&text)
    }

    pub fn get_pin_security_state(&self) -> PinSecurityStateRecord {
        domain::pin_policy::get_pin_security_state(&self.local_cache)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn migrate_legacy_pin_settings(
        &self,
        legacy_pin_sha256_hex: Option<String>,
        pin_enabled: bool,
        biometric_enabled: bool,
        auto_lock_enabled: bool,
        timeout_secs: i64,
        last_unlocked_background_ms: i64,
    ) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::migrate_legacy_pin_settings(
            &self.local_cache,
            legacy_pin_sha256_hex,
            pin_enabled,
            biometric_enabled,
            auto_lock_enabled,
            timeout_secs,
            last_unlocked_background_ms,
        )
    }

    pub fn save_new_pin(&self, new_pin: String) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::save_new_pin(&self.local_cache, &new_pin)
    }

    pub fn verify_pin(&self, input_pin: String) -> Result<bool, SoulLinkError> {
        domain::pin_policy::verify_pin(&self.local_cache, &input_pin)
    }

    pub fn clear_pin(&self) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::clear_pin(&self.local_cache)
    }

    pub fn set_biometric_unlock_enabled(
        &self,
        enabled: bool,
    ) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::set_biometric_unlock_enabled(&self.local_cache, enabled)
    }

    pub fn set_auto_lock_enabled(
        &self,
        enabled: bool,
    ) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::set_auto_lock_enabled(&self.local_cache, enabled)
    }

    pub fn set_auto_lock_timeout(
        &self,
        mode: PinAutoLockTimeout,
    ) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::set_auto_lock_timeout(&self.local_cache, mode)
    }

    pub fn mark_app_locked(&self) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::mark_app_locked(&self.local_cache)
    }

    pub fn mark_app_unlocked(&self) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::mark_app_unlocked(&self.local_cache)
    }

    pub fn record_unlocked_background_timestamp(
        &self,
        now_ms: i64,
    ) -> Result<PinSecurityStateRecord, SoulLinkError> {
        domain::pin_policy::record_background_while_unlocked(&self.local_cache, now_ms)
    }

    pub fn should_lock_on_foreground(&self, now_ms: i64) -> Result<bool, SoulLinkError> {
        domain::pin_policy::evaluate_foreground_lock(&self.local_cache, now_ms)
    }

    pub async fn submit_device_telemetry(
        &self,
        input: DeviceTelemetryInput,
    ) -> Result<DeviceTelemetrySubmitResult, SoulLinkError> {
        self.http_ctx.submit_device_telemetry(input).await
    }

    pub async fn fetch_external_or_protected_bytes(
        &self,
        url_or_path: String,
    ) -> Result<Vec<u8>, SoulLinkError> {
        self.http_ctx
            .fetch_external_or_protected_bytes(&url_or_path)
            .await
    }

    pub async fn fetch_external_or_protected_to_file(
        &self,
        url_or_path: String,
        dest_path: String,
    ) -> Result<u64, SoulLinkError> {
        self.http_ctx
            .fetch_external_or_protected_to_file(&url_or_path, std::path::Path::new(dest_path.trim()))
            .await
    }

    pub async fn fetch_protected_media_range(
        &self,
        url_or_path: String,
        start_byte: u64,
        end_byte: u64,
    ) -> Result<Vec<u8>, AppError> {
        let (clean_url, _) = split_e2ee_fragment(url_or_path.trim());
        self.http_ctx
            .fetch_external_or_protected_range(clean_url, start_byte, end_byte)
            .await
    }

    pub async fn fetch_protected_media_range_with_meta(
        &self,
        url_or_path: String,
        start_byte: u64,
        end_byte: Option<u64>,
    ) -> Result<ProtectedMediaRangeResult, AppError> {
        let (clean_url, _) = split_e2ee_fragment(url_or_path.trim());
        self.http_ctx
            .fetch_external_or_protected_range_with_meta(clean_url, start_byte, end_byte)
            .await
    }

    pub async fn send_signed_api_request(
        &self,
        method: String,
        path: String,
        json_body: Option<String>,
    ) -> Result<String, AppError> {
        self.http_ctx
            .send_signed_api_request(&method, &path, json_body.as_deref())
            .await
    }

    pub async fn probe_health_latency(&self) -> Result<HealthProbeResult, AppError> {
        self.http_ctx.probe_health_latency().await
    }

    pub fn get_core_status(&self) -> CoreStatusDto {
        let api_url = self
            .api_base_url
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let stage = self
            .session
            .read()
            .map(|s| {
                if s.access_token.is_some() {
                    "MAIN".to_string()
                } else {
                    "AUTH".to_string()
                }
            })
            .unwrap_or_else(|_| "AUTH".to_string());

        CoreStatusDto {
            device_id: self.http_ctx.effective_device_id(),
            public_key_x25519: self.identity.public_key_b64(),
            api_base_url: api_url,
            stage,
            core_version: env!("CARGO_PKG_VERSION").to_string(),
            page_size_16kb_ready: true,
        }
    }

    pub fn get_telemetry_auth_context(&self) -> TelemetryAuthContextDto {
        let api_url = self
            .api_base_url
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let (user_id, access_token) = self
            .session
            .read()
            .map(|s| (s.user_id.clone(), s.access_token.clone()))
            .unwrap_or((None, None));

        TelemetryAuthContextDto {
            device_id: self.http_ctx.effective_device_id(),
            api_base_url: api_url,
            user_id,
            access_token,
        }
    }

    pub fn set_api_base_url(&self, url: String) -> Result<(), AppError> {
        let clean = url.trim().trim_end_matches('/').to_string();
        if !clean.starts_with("http://") && !clean.starts_with("https://") {
            return Err(AppError::InvalidInput {
                reason: "API URL must start with http:// or https://".to_string(),
            });
        }
        if let Ok(mut guard) = self.api_base_url.write() {
            *guard = clean;
        }
        self.server_time_offset_secs.store(0, Ordering::Relaxed);
        self.clock_synced.store(false, Ordering::Relaxed);
        self.realtime.notify_network_changed();
        Ok(())
    }

    pub async fn sync_server_clock(&self) -> Result<i64, AppError> {
        self.sync_server_time_offset_internal().await
    }

    pub fn get_user_contact_metadata(
        &self,
        user_key: String,
    ) -> Result<UserContactMetadataRecord, AppError> {
        let key = if user_key.trim().is_empty() {
            "default"
        } else {
            user_key.trim()
        };
        let phone = self
            .local_cache
            .get_app_setting(&format!("user_phone_{key}"))?
            .unwrap_or_default();
        let email = self
            .local_cache
            .get_app_setting(&format!("user_email_{key}"))?
            .unwrap_or_default();
        Ok(UserContactMetadataRecord {
            phone_number: phone,
            email,
        })
    }

    pub async fn update_user_contact_metadata(
        &self,
        user_key: String,
        phone_number: String,
        email: String,
    ) -> Result<UserContactMetadataRecord, AppError> {
        let normalized_phone = domain::validators::normalize_phone(&phone_number);
        if !domain::validators::is_valid_phone_number(&normalized_phone) {
            return Err(AppError::InvalidInput {
                reason:
                    "Số điện thoại không hợp lệ (hỗ trợ đầu số 0... hoặc +84..., 10–11 chữ số)."
                        .to_string(),
            });
        }
        let trimmed_email = email.trim().to_lowercase();
        if !domain::validators::is_valid_email(&trimmed_email) {
            return Err(AppError::InvalidInput {
                reason: "Định dạng Email không hợp lệ.".to_string(),
            });
        }

        let payload = UpdateProfileRequest {
            display_name: None,
            bio: None,
            mood_status: None,
            avatar_url: None,
            cover_url: None,
            nickname_for_partner: None,
            birthday: None,
            gender: None,
            profile_theme: None,
            public_key_x25519: None,
            phone_number: Some(normalized_phone.clone()),
            email: Some(trimmed_email.clone()),
        };

        let path = obfstr!("/api/v1/users/profile").to_string();
        let profile: UserProfile = self
            .authenticated_request(reqwest::Method::PATCH, &path, Some(&payload))
            .await?;

        let saved_phone = profile.phone_number.unwrap_or_default();
        let saved_email = profile.email.unwrap_or_default();
        let key = if user_key.trim().is_empty() {
            profile.id.to_string()
        } else {
            user_key.trim().to_string()
        };
        let _ = self
            .local_cache
            .set_app_setting(&format!("user_phone_{key}"), &saved_phone);
        let _ = self
            .local_cache
            .set_app_setting(&format!("user_email_{key}"), &saved_email);
        Ok(UserContactMetadataRecord {
            phone_number: saved_phone,
            email: saved_email,
        })
    }

    pub fn set_user_contact_metadata(
        &self,
        user_key: String,
        phone_number: String,
        email: String,
    ) -> Result<UserContactMetadataRecord, AppError> {
        let normalized_phone = domain::validators::normalize_phone(&phone_number);
        if !domain::validators::is_valid_phone_number(&normalized_phone) {
            return Err(AppError::InvalidInput {
                reason:
                    "Số điện thoại không hợp lệ (hỗ trợ đầu số 0... hoặc +84..., 10–11 chữ số)."
                        .to_string(),
            });
        }
        let trimmed_email = email.trim().to_string();
        if !domain::validators::is_valid_email(&trimmed_email) {
            return Err(AppError::InvalidInput {
                reason: "Định dạng Email không hợp lệ.".to_string(),
            });
        }
        let key = if user_key.trim().is_empty() {
            "default"
        } else {
            user_key.trim()
        };
        self.local_cache
            .set_app_setting(&format!("user_phone_{key}"), &normalized_phone)?;
        self.local_cache
            .set_app_setting(&format!("user_email_{key}"), &trimmed_email)?;
        Ok(UserContactMetadataRecord {
            phone_number: normalized_phone,
            email: trimmed_email,
        })
    }

    pub fn sign_zero_trust_request(
        &self,
        method: String,
        path: String,
        body: String,
    ) -> Result<SignedHeadersDto, AppError> {
        self.sign_zero_trust_bytes(&method, &path, body.as_bytes())
    }

    pub fn encrypt_message(
        &self,
        peer_public_key_b64: String,
        plaintext: String,
    ) -> Result<EncryptedPayloadDto, AppError> {
        self.chat_service
            .encrypt_message(&peer_public_key_b64, &plaintext)
    }

    pub fn decrypt_message(
        &self,
        peer_public_key_b64: String,
        ciphertext_b64: String,
        nonce_b64: String,
    ) -> Result<String, AppError> {
        self.chat_service
            .decrypt_message(&peer_public_key_b64, &ciphertext_b64, &nonce_b64)
    }

    pub fn moderate_text(&self, text: String) -> ModerationCheckDto {
        if let Some(mat) = self.text_filter.find(&text) {
            let matched = &text[mat.start()..mat.end()];
            ModerationCheckDto {
                flagged: true,
                reason: format!("Phát hiện từ khóa nhạy cảm cục bộ: '{matched}'"),
            }
        } else {
            ModerationCheckDto {
                flagged: false,
                reason: String::new(),
            }
        }
    }

    pub async fn login(
        &self,
        username: String,
        password: String,
        accepted_terms_version: Option<String>,
    ) -> Result<AuthSessionDto, AppError> {
        let payload = LoginRequest {
            username: username.trim().to_string(),
            password,
            public_key_x25519: self.identity.public_key_b64(),
            accepted_terms_version: accepted_terms_version
                .map(|v| v.trim().to_string())
                .filter(|v| !v.is_empty()),
            device_id: Some(self.http_ctx.effective_device_id()),
            device_model: self.http_ctx.effective_device_model(),
        };

        let path = obfstr!("/api/v1/auth/login").to_string();
        let outcome: SignedApiOutcome<AuthResponse> =
            self.post_signed(&path, &payload, None).await?;
        let auth = extract_api_data(outcome, "ERR_LOGIN", "Đăng nhập thất bại")?;

        let sensitive_lock_iso = auth.sensitive_change_locked_until.map(|ts| ts.to_rfc3339());
        self.http_ctx.mark_login_grace_window();
        self.update_session_async(|s| {
            s.access_token = Some(auth.access_token.clone());
            s.refresh_token = Some(auth.refresh_token.clone());
            s.user_id = Some(auth.user.id.to_string());
            s.username = Some(auth.user.username.clone());
            s.display_name = Some(auth.user.display_name.clone());
            s.sensitive_change_locked_until = sensitive_lock_iso.clone();
        })
        .await?;
        self.reconcile_identity_after_auth(&auth.user.id.to_string(), &auth.user.public_key_x25519)
            .await;
        self.realtime.notify_network_changed();

        Ok(AuthSessionDto {
            user_id: auth.user.id.to_string(),
            username: auth.user.username,
            display_name: auth.user.display_name,
            access_token: auth.access_token,
            is_locked_grace_period: auth.is_locked_grace_period.unwrap_or(false),
            grace_expires_at: auth.grace_expires_at.map(|ts| ts.to_rfc3339()),
            sensitive_change_locked_until: sensitive_lock_iso,
        })
    }

    pub async fn submit_account_appeal(
        &self,
        username: String,
        password: String,
        reason: String,
    ) -> Result<String, AppError> {
        #[derive(serde::Serialize)]
        struct AppealPayload {
            username: String,
            password: String,
            reason: String,
        }
        #[derive(serde::Deserialize)]
        struct AppealData {
            appeal_id: String,
        }

        let payload = AppealPayload {
            username: username.trim().to_string(),
            password,
            reason: reason.trim().to_string(),
        };
        let path = obfstr!("/api/v1/auth/appeal").to_string();
        let outcome: SignedApiOutcome<AppealData> = self
            .post_signed(&path, &payload, None)
            .await?;
        let data = extract_api_data(outcome, "ERR_APPEAL", "Không thể gửi đơn khiếu nại")?;
        Ok(data.appeal_id)
    }

    pub async fn register(
        &self,
        username: String,
        display_name: String,
        password: String,
        accepted_terms_version: Option<String>,
    ) -> Result<AuthSessionDto, AppError> {
        let (pending_secret, pending_pub_b64) = self.identity.generate_pending_keypair();
        let payload = RegisterRequest {
            username: username.trim().to_string(),
            display_name: display_name.trim().to_string(),
            password,
            public_key_x25519: pending_pub_b64,
            accepted_terms_version: accepted_terms_version
                .map(|v| v.trim().to_string())
                .filter(|v| !v.is_empty()),
            device_id: Some(self.http_ctx.effective_device_id()),
            device_model: self.http_ctx.effective_device_model(),
        };

        let path = obfstr!("/api/v1/auth/register").to_string();
        let outcome: SignedApiOutcome<AuthResponse> =
            self.post_signed(&path, &payload, None).await?;
        let auth = extract_api_data(outcome, "ERR_REGISTER", "Đăng ký thất bại")?;

        let (old_secret, new_secret) = self
            .identity
            .install_registered_key_for_user(
                &self.data_dir,
                &auth.user.id.to_string(),
                pending_secret,
            )
            .map_err(|err| {
                tracing::error!(
                    user_id = %auth.user.id,
                    error = ?err,
                    "Meyin: không thể lưu khóa E2EE mới khi đăng ký tài khoản"
                );
                err
            })?;

        let sensitive_lock_iso = auth.sensitive_change_locked_until.map(|ts| ts.to_rfc3339());
        self.http_ctx.mark_login_grace_window();
        self.update_session_async(|s| {
            s.access_token = Some(auth.access_token.clone());
            s.refresh_token = Some(auth.refresh_token.clone());
            s.user_id = Some(auth.user.id.to_string());
            s.username = Some(auth.user.username.clone());
            s.display_name = Some(auth.user.display_name.clone());
            s.sensitive_change_locked_until = sensitive_lock_iso.clone();
        })
        .await?;
        self.rekey_media_cache_if_needed(old_secret, new_secret)
            .await;
        let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
        self.reconcile_identity_after_auth(&auth.user.id.to_string(), &auth.user.public_key_x25519)
            .await;
        self.realtime.notify_network_changed();

        Ok(AuthSessionDto {
            user_id: auth.user.id.to_string(),
            username: auth.user.username,
            display_name: auth.user.display_name,
            access_token: auth.access_token,
            is_locked_grace_period: auth.is_locked_grace_period.unwrap_or(false),
            grace_expires_at: auth.grace_expires_at.map(|ts| ts.to_rfc3339()),
            sensitive_change_locked_until: sensitive_lock_iso,
        })
    }

    pub fn get_current_refresh_token(&self) -> Option<String> {
        self.session
            .read()
            .ok()
            .and_then(|s| s.refresh_token.clone())
            .map(|t| t.trim().to_string())
            .filter(|t| !t.is_empty())
    }

    pub async fn login_with_saved_refresh_token(
        &self,
        refresh_token: String,
    ) -> Result<AuthSessionDto, AppError> {
        let clean_refresh = refresh_token.trim().to_string();
        if clean_refresh.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Token đăng nhập đã lưu không hợp lệ".to_string(),
            });
        }

        let payload = RefreshTokenRequest {
            refresh_token: clean_refresh,
            device_id: Some(self.http_ctx.effective_device_id()),
            device_model: self.http_ctx.effective_device_model(),
        };
        let path = obfstr!("/api/v1/auth/refresh").to_string();
        let outcome: SignedApiOutcome<AuthResponse> =
            self.post_signed(&path, &payload, None).await?;
        let auth = extract_api_data(outcome, "ERR_SESSION_EXPIRED", "Phiên đăng nhập đã hết hạn")?;

        let sensitive_lock_iso = auth.sensitive_change_locked_until.map(|ts| ts.to_rfc3339());
        self.http_ctx.mark_login_grace_window();
        self.update_session_async(|s| {
            s.access_token = Some(auth.access_token.clone());
            s.refresh_token = Some(auth.refresh_token.clone());
            s.user_id = Some(auth.user.id.to_string());
            s.username = Some(auth.user.username.clone());
            s.display_name = Some(auth.user.display_name.clone());
            s.sensitive_change_locked_until = sensitive_lock_iso.clone();
        })
        .await?;
        self.reconcile_identity_after_auth(&auth.user.id.to_string(), &auth.user.public_key_x25519)
            .await;
        self.realtime.notify_network_changed();

        Ok(AuthSessionDto {
            user_id: auth.user.id.to_string(),
            username: auth.user.username,
            display_name: auth.user.display_name,
            access_token: auth.access_token,
            is_locked_grace_period: auth.is_locked_grace_period.unwrap_or(false),
            grace_expires_at: auth.grace_expires_at.map(|ts| ts.to_rfc3339()),
            sensitive_change_locked_until: sensitive_lock_iso,
        })
    }

    pub fn logout(&self) -> Result<(), AppError> {
        let previous_user_id = self.session.read().ok().and_then(|s| s.user_id.clone());
        // Clear in-memory + persisted session and bump generation FIRST so concurrent tasks
        // immediately observe the logged-out state and cannot overwrite or emit stale events.
        self.http_ctx.bump_session_generation();
        self.http_ctx.reset_login_grace_window();
        let clear_session_res = self.update_session(|s| {
            s.access_token = None;
            s.refresh_token = None;
            s.user_id = None;
            s.username = None;
            s.display_name = None;
            s.sensitive_change_locked_until = None;
        });
        self.realtime.disconnect();
        self.chat_service.reset_on_logout();
        self.feed_store.reset_on_logout();
        let _ = self.local_cache.clear_user_cache_on_logout();
        let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
        self.clear_media_cache_for_user(previous_user_id.as_deref());
        self.identity.reset_to_device_identity(&self.data_dir);
        self.event_bus.clear_all_diagnostics();
        clear_session_res
    }

    pub async fn register_biometric_key(
        &self,
        device_name: String,
        public_key_spki: String,
    ) -> Result<bool, AppError> {
        let payload = BiometricRegisterRequest {
            device_id: self.http_ctx.effective_device_id(),
            device_name: device_name.trim().chars().take(100).collect(),
            public_key_spki: public_key_spki.trim().to_string(),
        };
        let path = obfstr!("/api/v1/auth/biometric/register").to_string();
        let resp: BiometricRegisterResponse = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(resp.registered)
    }

    pub async fn delete_biometric_key(&self) -> Result<bool, AppError> {
        let path = format!("/api/v1/auth/biometric/{}", self.http_ctx.effective_device_id());
        let resp: BiometricDeleteResponse = self
            .authenticated_request::<(), BiometricDeleteResponse>(
                reqwest::Method::DELETE,
                &path,
                None,
            )
            .await?;
        Ok(resp.deleted)
    }

    pub async fn list_sessions(&self) -> Result<Vec<ActiveSessionItemDto>, AppError> {
        let path = obfstr!("/api/v1/users/sessions").to_string();
        let items: Vec<UserSessionDto> = self
            .authenticated_request::<(), Vec<UserSessionDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items
            .into_iter()
            .map(|s| ActiveSessionItemDto {
                id: s.id.to_string(),
                device_id: s.device_id,
                device_model: s.device_model,
                platform: if s.platform.trim().is_empty() {
                    "android".to_string()
                } else {
                    s.platform
                },
                ip_address: s.ip_address,
                is_current: s.is_current,
                created_at: s.created_at.to_rfc3339(),
                last_active_at: s
                    .last_active_at
                    .unwrap_or(s.created_at)
                    .to_rfc3339(),
                expires_at: s.expires_at.to_rfc3339(),
            })
            .collect())
    }

    pub async fn revoke_session(&self, session_id: String) -> Result<bool, AppError> {
        let clean_id = session_id.trim();
        if clean_id.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "session_id không được để trống".to_string(),
            });
        }
        let path = format!("/api/v1/users/sessions/{clean_id}");
        self.authenticated_request::<(), bool>(reqwest::Method::DELETE, &path, None)
            .await
    }

    pub async fn request_biometric_challenge(&self) -> Result<BiometricChallengeDto, AppError> {
        let path = obfstr!("/api/v1/auth/biometric/challenge").to_string();
        let empty = serde_json::json!({});
        let outcome: SignedApiOutcome<BiometricChallengeResponse> =
            self.post_signed(&path, &empty, None).await?;
        let data = extract_api_data(
            outcome,
            "ERR_BIOMETRIC_CHALLENGE",
            "Không thể khởi tạo thử thách sinh trắc học",
        )?;
        Ok(BiometricChallengeDto {
            challenge_id: data.challenge_id.to_string(),
            challenge: data.challenge,
        })
    }

    pub async fn biometric_login(
        &self,
        username: String,
        challenge_id: String,
        signature_b64: String,
    ) -> Result<AuthSessionDto, AppError> {
        let parsed_challenge_id =
            Uuid::parse_str(challenge_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "challenge_id không hợp lệ".to_string(),
            })?;

        let payload = BiometricLoginRequest {
            username: username.trim().to_string(),
            device_id: self.http_ctx.effective_device_id(),
            challenge_id: parsed_challenge_id,
            signature: signature_b64.trim().to_string(),
            public_key_x25519: Some(self.identity.public_key_b64()),
            device_model: self.http_ctx.effective_device_model(),
        };

        let path = obfstr!("/api/v1/auth/biometric/login").to_string();
        let outcome: SignedApiOutcome<AuthResponse> =
            self.post_signed(&path, &payload, None).await?;
        let auth = extract_api_data(
            outcome,
            "ERR_BIOMETRIC_LOGIN",
            "Đăng nhập sinh trắc học thất bại",
        )?;

        let sensitive_lock_iso = auth.sensitive_change_locked_until.map(|ts| ts.to_rfc3339());
        self.http_ctx.mark_login_grace_window();
        self.update_session_async(|s| {
            s.access_token = Some(auth.access_token.clone());
            s.refresh_token = Some(auth.refresh_token.clone());
            s.user_id = Some(auth.user.id.to_string());
            s.username = Some(auth.user.username.clone());
            s.display_name = Some(auth.user.display_name.clone());
            s.sensitive_change_locked_until = sensitive_lock_iso.clone();
        })
        .await?;
        self.reconcile_identity_after_auth(&auth.user.id.to_string(), &auth.user.public_key_x25519)
            .await;
        self.realtime.notify_network_changed();

        Ok(AuthSessionDto {
            user_id: auth.user.id.to_string(),
            username: auth.user.username,
            display_name: auth.user.display_name,
            access_token: auth.access_token,
            is_locked_grace_period: auth.is_locked_grace_period.unwrap_or(false),
            grace_expires_at: auth.grace_expires_at.map(|ts| ts.to_rfc3339()),
            sensitive_change_locked_until: sensitive_lock_iso,
        })
    }

    pub async fn biometric_reset_password(
        &self,
        username: String,
        challenge_id: String,
        signature_b64: String,
        new_password: String,
    ) -> Result<String, AppError> {
        let parsed_challenge_id =
            Uuid::parse_str(challenge_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "challenge_id không hợp lệ".to_string(),
            })?;

        let payload = BiometricResetPasswordRequest {
            username: username.trim().to_string(),
            device_id: self.http_ctx.effective_device_id(),
            challenge_id: parsed_challenge_id,
            signature: signature_b64.trim().to_string(),
            new_password,
        };

        let path = obfstr!("/api/v1/auth/biometric/reset-password").to_string();
        let outcome: SignedApiOutcome<BiometricResetPasswordResponse> =
            self.post_signed(&path, &payload, None).await?;
        let resp = extract_api_data(
            outcome,
            "ERR_BIOMETRIC_RESET_PASSWORD",
            "Đặt lại mật khẩu bằng sinh trắc học thất bại",
        )?;
        Ok(resp.message)
    }

    pub async fn request_forgot_password_otp(&self, email: String) -> Result<String, AppError> {
        #[derive(Serialize)]
        struct Req {
            email: String,
        }
        #[derive(Deserialize)]
        struct Resp {
            message: String,
        }
        let path = obfstr!("/api/v1/auth/forgot-password/request").to_string();
        let payload = Req {
            email: email.trim().to_string(),
        };
        let outcome: SignedApiOutcome<Resp> = self.post_signed(&path, &payload, None).await?;
        let resp = extract_api_data(
            outcome,
            "ERR_FORGOT_PASSWORD",
            "Không thể gửi yêu cầu khôi phục mật khẩu",
        )?;
        Ok(resp.message)
    }

    pub async fn verify_owner(&self, username: String, password: String) -> Result<bool, AppError> {
        let clean_username = username
            .trim()
            .trim_start_matches('@')
            .trim()
            .to_lowercase();
        if clean_username.is_empty() || password.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.".to_string(),
            });
        }

        let token = match self.http_ctx.current_bearer_token() {
            Some(t) => t,
            None => {
                let has_refresh = self
                    .session
                    .read()
                    .ok()
                    .and_then(|s| s.refresh_token.clone())
                    .is_some_and(|t| !t.trim().is_empty());
                if !has_refresh {
                    return Err(AppError::Api {
                        code: "ERR_NOT_AUTHENTICATED".to_string(),
                        detail: "Chưa đăng nhập phiên tài khoản hợp lệ.".to_string(),
                    });
                }
                self.http_ctx.try_refresh_access_token(None).await?
            }
        };

        let path = obfstr!("/api/v1/auth/verify-owner").to_string();
        let payload = VerifyOwnerRequest {
            username: clean_username,
            password,
        };

        let outcome = self
            .http_ctx
            .send_signed::<VerifyOwnerRequest, VerifyOwnerResponse>(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                Some(&token),
            )
            .await?;

        let final_outcome = if outcome.status == reqwest::StatusCode::UNAUTHORIZED
            && outcome.response.data.is_none()
            && outcome.response.error_code.as_deref() == Some("ERR_TOKEN_EXPIRED")
        {
            let new_token = self.http_ctx.try_refresh_access_token(Some(&token)).await?;
            self.http_ctx
                .send_signed::<VerifyOwnerRequest, VerifyOwnerResponse>(
                    reqwest::Method::POST,
                    &path,
                    Some(&payload),
                    Some(&new_token),
                )
                .await?
        } else {
            outcome
        };

        if !final_outcome.status.is_success() {
            let server_msg = final_outcome
                .response
                .message
                .as_deref()
                .map(str::trim)
                .filter(|m| !m.is_empty())
                .unwrap_or("Xác minh tài khoản thất bại.")
                .to_string();
            let code = if final_outcome.status == reqwest::StatusCode::FORBIDDEN {
                "ERR_OWNER_MISMATCH".to_string()
            } else if final_outcome.status == reqwest::StatusCode::UNAUTHORIZED {
                "ERR_WRONG_PASSWORD".to_string()
            } else {
                final_outcome
                    .response
                    .error_code
                    .unwrap_or_else(|| format!("HTTP_{}", final_outcome.status.as_u16()))
            };
            return Err(AppError::Api {
                code,
                detail: server_msg,
            });
        }

        let data = extract_api_data(
            final_outcome,
            "ERR_VERIFY_OWNER",
            "Xác minh tài khoản thất bại.",
        )?;
        if !data.verified {
            return Err(AppError::Api {
                code: "ERR_VERIFY_OWNER".to_string(),
                detail: "Xác minh tài khoản thất bại.".to_string(),
            });
        }
        Ok(true)
    }

    pub fn get_profile_snapshot(&self) -> UserProfileRecord {
        let now = Utc::now().to_rfc3339();
        let (user_id, username, display_name) = self
            .session
            .read()
            .map(|s| {
                (
                    s.user_id
                        .clone()
                        .unwrap_or_else(|| self.identity.device_id.clone()),
                    s.username.clone().unwrap_or_default(),
                    s.display_name.clone().unwrap_or_default(),
                )
            })
            .unwrap_or_else(|_| {
                (
                    self.identity.device_id.clone(),
                    String::new(),
                    String::new(),
                )
            });

        UserProfileRecord {
            id: user_id,
            username,
            display_name,
            avatar_url: None,
            cover_url: None,
            bio: String::new(),
            mood_status: String::new(),
            nickname_for_partner: String::new(),
            birthday: None,
            gender: String::new(),
            profile_theme: "rose".to_string(),
            is_online: true,
            is_verified_real_user: false,
            is_private: false,
            phone_number: None,
            email: None,
            last_seen_at: now.clone(),
            created_at: now,
        }
    }

    pub async fn fetch_my_profile(&self) -> Result<UserProfileRecord, AppError> {
        let path = obfstr!("/api/v1/users/me").to_string();
        let profile: UserProfile = self
            .authenticated_request::<(), UserProfile>(reqwest::Method::GET, &path, None)
            .await?;

        let user_id_str = profile.id.to_string();
        let _ = self
            .update_session_async(|s| {
                s.user_id = Some(user_id_str.clone());
                s.username = Some(profile.username.clone());
                s.display_name = Some(profile.display_name.clone());
            })
            .await;

        let saved_phone = profile.phone_number.clone().unwrap_or_default();
        let saved_email = profile.email.clone().unwrap_or_default();
        let _ = self
            .local_cache
            .set_app_setting(&format!("user_phone_{user_id_str}"), &saved_phone);
        let _ = self
            .local_cache
            .set_app_setting(&format!("user_email_{user_id_str}"), &saved_email);

        self.reconcile_identity_after_auth(&user_id_str, &profile.public_key_x25519)
            .await;

        Ok(UserProfileRecord {
            id: user_id_str,
            username: profile.username,
            display_name: profile.display_name,
            avatar_url: profile.avatar_url,
            cover_url: profile.cover_url,
            bio: profile.bio,
            mood_status: profile.mood_status,
            nickname_for_partner: profile.nickname_for_partner,
            birthday: profile.birthday.map(|d| d.format("%Y-%m-%d").to_string()),
            gender: profile.gender,
            profile_theme: profile.profile_theme,
            is_online: profile.is_online,
            is_verified_real_user: profile.is_verified_real_user,
            is_private: profile.is_private,
            phone_number: profile.phone_number,
            email: profile.email,
            last_seen_at: profile.last_seen_at.to_rfc3339(),
            created_at: profile.created_at.to_rfc3339(),
        })
    }

    pub async fn update_my_profile(
        &self,
        display_name: Option<String>,
        bio: Option<String>,
        nickname_for_partner: Option<String>,
        profile_theme: Option<String>,
    ) -> Result<UserProfileRecord, AppError> {
        let payload = UpdateProfileRequest {
            display_name: display_name
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty()),
            bio: bio.map(|s| s.trim().to_string()),
            mood_status: None,
            avatar_url: None,
            cover_url: None,
            nickname_for_partner: nickname_for_partner.map(|s| s.trim().to_string()),
            birthday: None,
            gender: None,
            profile_theme: profile_theme
                .map(|s| s.trim().to_lowercase())
                .filter(|s| !s.is_empty()),
            public_key_x25519: None,
            phone_number: None,
            email: None,
        };

        let path = obfstr!("/api/v1/users/profile").to_string();
        let profile: UserProfile = self
            .authenticated_request(reqwest::Method::PATCH, &path, Some(&payload))
            .await?;

        let _ = self
            .update_session_async(|s| {
                s.display_name = Some(profile.display_name.clone());
            })
            .await;

        Ok(UserProfileRecord {
            id: profile.id.to_string(),
            username: profile.username,
            display_name: profile.display_name,
            avatar_url: profile.avatar_url,
            cover_url: profile.cover_url,
            bio: profile.bio,
            mood_status: profile.mood_status,
            nickname_for_partner: profile.nickname_for_partner,
            birthday: profile.birthday.map(|d| d.format("%Y-%m-%d").to_string()),
            gender: profile.gender,
            profile_theme: profile.profile_theme,
            is_online: profile.is_online,
            is_verified_real_user: profile.is_verified_real_user,
            is_private: profile.is_private,
            phone_number: profile.phone_number,
            email: profile.email,
            last_seen_at: profile.last_seen_at.to_rfc3339(),
            created_at: profile.created_at.to_rfc3339(),
        })
    }

    pub async fn update_privacy(&self, is_private: bool) -> Result<bool, AppError> {
        let path = obfstr!("/api/v1/users/me/privacy").to_string();
        let payload = UpdatePrivacyRequest { is_private };
        let resp: UpdatePrivacyResponse = self
            .authenticated_request(reqwest::Method::PATCH, &path, Some(&payload))
            .await?;
        Ok(resp.is_private)
    }

    pub async fn update_my_handle(&self, new_handle: String) -> Result<UpdateHandleRecord, AppError> {
        let clean = new_handle.trim().trim_start_matches('@').to_lowercase();
        if clean.len() < 3 || clean.len() > 15 || !clean.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_') {
            return Err(AppError::InvalidInput {
                reason: "Handle chỉ được gồm a-z, 0-9, _ và dài 3–15 ký tự.".to_string(),
            });
        }
        let path = obfstr!("/api/v1/users/me/handle").to_string();
        let payload = UpdateHandleRequest { new_handle: clean };
        let resp: UpdateHandleResponse = self
            .authenticated_request(reqwest::Method::PUT, &path, Some(&payload))
            .await?;

        let _ = self
            .update_session_async(|s| {
                s.username = Some(resp.handle.clone());
            })
            .await;

        Ok(UpdateHandleRecord {
            handle: resp.handle,
            handle_updated_at_iso: resp.handle_updated_at.to_rfc3339(),
            next_available_at_iso: resp.next_available_at.to_rfc3339(),
        })
    }

    pub async fn upload_avatar_bytes(&self, image_bytes: Vec<u8>) -> Result<String, AppError> {
        if image_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Ảnh đại diện tải lên bị trống".to_string(),
            });
        }
        let path = obfstr!("/api/v1/users/avatar").to_string();
        let resp: UploadedMediaResponse = self
            .authenticated_binary_post(&path, "image/webp", image_bytes)
            .await?;
        Ok(resp.image_url)
    }

    pub async fn upload_cover_bytes(&self, image_bytes: Vec<u8>) -> Result<String, AppError> {
        if image_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Ảnh bìa tải lên bị trống".to_string(),
            });
        }
        if image_bytes.len() > 2 * 1024 * 1024 {
            return Err(AppError::InvalidInput {
                reason: "Ảnh bìa vượt quá giới hạn 2MB".to_string(),
            });
        }
        let content_type = if image_bytes.len() >= 12
            && &image_bytes[0..4] == b"RIFF"
            && &image_bytes[8..12] == b"WEBP"
        {
            "image/webp"
        } else if image_bytes.len() >= 3
            && image_bytes[0] == 0xFF
            && image_bytes[1] == 0xD8
            && image_bytes[2] == 0xFF
        {
            "image/jpeg"
        } else if image_bytes.len() >= 8 && &image_bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
            "image/png"
        } else {
            return Err(AppError::InvalidInput {
                reason: "Định dạng ảnh bìa không hợp lệ (hỗ trợ WebP, JPEG, PNG)".to_string(),
            });
        };

        let path = obfstr!("/api/v1/users/me/cover").to_string();
        let resp: UploadedMediaResponse = self
            .authenticated_binary_post(&path, content_type, image_bytes)
            .await?;
        Ok(resp.image_url)
    }

    pub async fn upload_music_cover_bytes(
        &self,
        track_id: String,
        image_bytes: Vec<u8>,
    ) -> Result<String, AppError> {
        let clean_id = track_id.trim();
        if clean_id.is_empty()
            || clean_id.len() > 64
            || !clean_id
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
        {
            return Err(AppError::InvalidInput {
                reason: "ID bài nhạc không hợp lệ".to_string(),
            });
        }
        if image_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Ảnh bìa tải lên bị trống".to_string(),
            });
        }
        if image_bytes.len() > 2 * 1024 * 1024 {
            return Err(AppError::InvalidInput {
                reason: "Ảnh bìa vượt quá giới hạn 2MB".to_string(),
            });
        }
        let content_type = if image_bytes.len() >= 12
            && &image_bytes[0..4] == b"RIFF"
            && &image_bytes[8..12] == b"WEBP"
        {
            "image/webp"
        } else if image_bytes.len() >= 3
            && image_bytes[0] == 0xFF
            && image_bytes[1] == 0xD8
            && image_bytes[2] == 0xFF
        {
            "image/jpeg"
        } else if image_bytes.len() >= 8 && &image_bytes[0..8] == b"\x89PNG\r\n\x1a\n" {
            "image/png"
        } else {
            return Err(AppError::InvalidInput {
                reason: "Định dạng ảnh bìa không hợp lệ (hỗ trợ WebP, JPEG, PNG)".to_string(),
            });
        };

        #[derive(serde::Deserialize)]
        struct MusicCoverResp {
            artwork_url: String,
        }

        let path = format!("/api/v1/music/library/{clean_id}/cover");
        let resp: MusicCoverResp = self
            .authenticated_binary_post(&path, content_type, image_bytes)
            .await?;
        Ok(resp.artwork_url)
    }

    pub async fn change_password(
        &self,
        current_password: String,
        new_password: String,
    ) -> Result<bool, AppError> {
        if current_password.trim().is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng nhập mật khẩu hiện tại".to_string(),
            });
        }
        if new_password.len() < 8 {
            return Err(AppError::InvalidInput {
                reason: "Mật khẩu mới phải có tối thiểu 8 ký tự".to_string(),
            });
        }
        let payload = ChangePasswordRequest {
            current_password,
            new_password,
        };
        let path = obfstr!("/api/v1/users/change-password").to_string();
        let changed: bool = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(changed)
    }

    pub fn get_e2ee_key_fingerprint(&self) -> String {
        self.identity.fingerprint()
    }

    pub fn export_e2ee_key_backup(&self) -> Result<String, AppError> {
        self.identity.export_key_backup(&self.data_dir)
    }

    pub fn needs_e2ee_key_backup(&self) -> bool {
        if self.identity.needs_key_backup() {
            return true;
        }
        self.local_cache
            .get_app_setting("e2ee.needs_key_backup")
            .ok()
            .flatten()
            .is_some_and(|v| v == "1")
    }

    pub fn import_e2ee_key_backup(&self, backup_b64: String) -> Result<String, AppError> {
        let active_dir = self.active_media_cache_dir();
        let public_key_b64 = import_e2ee_key_backup_blocking(
            self.disk_cache_key.clone(),
            self.identity.clone(),
            self.data_dir.clone(),
            active_dir,
            self.local_cache.clone(),
            self.chat_service.clone(),
            backup_b64,
        )?;

        // If the user is currently logged in, record `needs_pubkey_sync` and publish the restored
        // X25519 public key asynchronously so we never block the UI thread via `rt.block_on`.
        let has_session = self
            .session
            .read()
            .ok()
            .and_then(|s| s.access_token.as_ref().map(|t| !t.is_empty()))
            .unwrap_or(false);
        if has_session {
            let _ = self
                .local_cache
                .set_app_setting("e2ee.needs_pubkey_sync", "1");
            let http_ctx = self.http_ctx.clone();
            let local_cache = self.local_cache.clone();
            let new_pub = public_key_b64.clone();
            let sync_fut = async move {
                let payload = UpdateProfileRequest {
                    display_name: None,
                    bio: None,
                    mood_status: None,
                    avatar_url: None,
                    cover_url: None,
                    nickname_for_partner: None,
                    birthday: None,
                    gender: None,
                    profile_theme: None,
                    public_key_x25519: Some(new_pub),
                    phone_number: None,
                    email: None,
                };
                let path = obfstr!("/api/v1/users/profile").to_string();
                match http_ctx
                    .authenticated_request::<UpdateProfileRequest, UserProfile>(
                        reqwest::Method::PATCH,
                        &path,
                        Some(&payload),
                    )
                    .await
                {
                    Ok(_) => {
                        let _ = local_cache.remove_app_setting("e2ee.needs_pubkey_sync");
                        tracing::info!("Published imported E2EE public key to server");
                    }
                    Err(err) => {
                        tracing::warn!(
                            "Deferred Meyin E2EE public key sync after backup import (will retry): {err}"
                        );
                    }
                }
            };
            if let Ok(handle) = tokio::runtime::Handle::try_current() {
                handle.spawn(sync_fut);
            } else if let Ok(rt) = runtime::core_runtime() {
                rt.spawn(sync_fut);
            }
        }

        Ok(public_key_b64)
    }

    pub async fn sync_e2ee_public_key(&self) -> Result<(), AppError> {
        self.sync_e2ee_public_key_to_server().await
    }

    pub async fn fetch_system_notifications(&self) -> Result<SystemNotificationsFeedRecord, AppError> {
        let path = obfstr!("/api/v1/system-notifications").to_string();
        let resp: SystemNotificationsListResponse = self
            .authenticated_request(reqwest::Method::GET, &path, None::<&()>)
            .await?;
        let notifications = resp
            .notifications
            .into_iter()
            .map(|n: SystemNotificationDto| SystemNotificationRecord {
                id: n.id.to_string(),
                user_id: n.user_id.to_string(),
                category: n.category,
                title: n.title,
                body: n.body,
                metadata_json: n.metadata,
                is_read: n.is_read,
                created_at: n.created_at.to_rfc3339(),
            })
            .collect();
        Ok(SystemNotificationsFeedRecord {
            notifications,
            unread_count: resp.unread_count,
        })
    }

    pub async fn mark_system_notifications_read(
        &self,
        notification_ids: Vec<String>,
    ) -> Result<i64, AppError> {
        let parsed_ids: Vec<Uuid> = notification_ids
            .into_iter()
            .filter_map(|raw| Uuid::parse_str(raw.trim()).ok())
            .collect();
        let path = obfstr!("/api/v1/system-notifications/read").to_string();
        let payload = MarkSystemNotificationsReadRequest {
            notification_ids: parsed_ids,
        };
        let resp: MarkSystemNotificationsReadResponse = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(resp.unread_count)
    }

    pub async fn fetch_active_live_rooms(&self) -> Result<Vec<LiveRoomRecord>, AppError> {
        let path = obfstr!("/api/v1/live/active").to_string();
        let resp: LiveRoomsListResponse = self
            .authenticated_request(reqwest::Method::GET, &path, None::<&()>)
            .await?;
        Ok(resp
            .rooms
            .into_iter()
            .map(live_room_dto_to_record)
            .collect())
    }

    pub async fn start_live_room(&self, title: String) -> Result<LiveRoomRecord, AppError> {
        let path = obfstr!("/api/v1/live/start").to_string();
        let payload = StartLiveRoomRequest { title };
        let dto: LiveRoomDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(live_room_dto_to_record(dto))
    }

    pub async fn end_live_room(&self, room_id: String) -> Result<bool, AppError> {
        let parsed = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        let path = format!("{}/{}/end", obfstr!("/api/v1/live"), parsed);
        self.authenticated_request(reqwest::Method::POST, &path, None::<&()>)
            .await
    }

    pub fn join_live_room(&self, room_id: String) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        self.realtime
            .send_client_message(&WsClientMessage::LiveJoin { room_id: parsed })
    }

    pub fn leave_live_room(&self, room_id: String) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        self.realtime
            .send_client_message(&WsClientMessage::LiveLeave { room_id: parsed })
    }

    pub fn send_live_chat(&self, room_id: String, text: String) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        self.realtime.send_client_message(&WsClientMessage::LiveChat {
            room_id: parsed,
            text,
        })
    }

    pub fn send_live_heart(&self, room_id: String) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        self.realtime
            .send_client_message(&WsClientMessage::LiveHeart { room_id: parsed })
    }

    pub fn send_live_offer(
        &self,
        room_id: String,
        target_user_id: String,
        sdp: String,
    ) -> Result<(), AppError> {
        let parsed_room = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id không hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::LiveOffer {
                room_id: parsed_room,
                target_user_id: parsed_target,
                sdp,
            })
    }

    pub fn send_live_answer(
        &self,
        room_id: String,
        target_user_id: String,
        sdp: String,
    ) -> Result<(), AppError> {
        let parsed_room = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id không hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::LiveAnswer {
                room_id: parsed_room,
                target_user_id: parsed_target,
                sdp,
            })
    }

    pub fn send_live_ice_candidate(
        &self,
        room_id: String,
        target_user_id: String,
        candidate: String,
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    ) -> Result<(), AppError> {
        let parsed_room = Uuid::parse_str(room_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "room_id không hợp lệ".to_string(),
        })?;
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id không hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::LiveIceCandidate {
                room_id: parsed_room,
                target_user_id: parsed_target,
                candidate,
                sdp_mid,
                sdp_mline_index,
            })
    }

    fn current_user_backup_setting_key(&self, suffix: &str) -> Option<String> {
        let uid = self.identity.active_user_id()?;
        Some(format!("e2ee.{suffix}.{uid}"))
    }

    pub fn has_pin_key_backup_local(&self) -> bool {
        let Some(key) = self.current_user_backup_setting_key("pin_backup_done") else {
            return false;
        };
        self.local_cache
            .get_app_setting(&key)
            .ok()
            .flatten()
            .is_some_and(|v| v == "1")
    }

    pub fn has_pin_key_backup_prompted(&self) -> bool {
        let Some(key) = self.current_user_backup_setting_key("pin_backup_prompted") else {
            return false;
        };
        self.local_cache
            .get_app_setting(&key)
            .ok()
            .flatten()
            .is_some_and(|v| v == "1")
    }

    pub fn mark_pin_key_backup_prompted(&self) {
        if let Some(key) = self.current_user_backup_setting_key("pin_backup_prompted") {
            let _ = self.local_cache.set_app_setting(&key, "1");
        }
    }

    pub async fn create_pin_key_backup(&self, pin_6_digits: String) -> Result<(), AppError> {
        let secret_bytes = self.identity.secret_key_bytes().to_vec();
        let encrypted = tokio::task::spawn_blocking(move || {
            core_encrypt_private_key_backup(secret_bytes, pin_6_digits)
        })
        .await
        .map_err(|err| AppError::Crypto {
            reason: format!("Tác vụ mã hóa bản sao lưu PIN bị gián đoạn: {err}"),
        })?
        .map_err(|e| match e {
            BackupError::InvalidPinFormat => AppError::InvalidInput {
                reason: e.to_string(),
            },
            other => AppError::Crypto {
                reason: other.to_string(),
            },
        })?;

        let dto = KeyBackupPayloadDto {
            ciphertext: encrypted.ciphertext,
            nonce: encrypted.nonce,
            salt: encrypted.salt,
            version: encrypted.version,
        };
        let path = obfstr!("/api/v1/keys/backup").to_string();
        let _: KeyBackupPayloadDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&dto))
            .await?;

        if let Some(done_key) = self.current_user_backup_setting_key("pin_backup_done") {
            let _ = self.local_cache.set_app_setting(&done_key, "1");
        }
        self.mark_pin_key_backup_prompted();
        let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
        Ok(())
    }

    pub async fn fetch_cloud_key_backup(&self) -> Result<Option<KeyBackupPayload>, AppError> {
        let path = obfstr!("/api/v1/keys/backup").to_string();
        match self
            .authenticated_request::<(), KeyBackupPayloadDto>(reqwest::Method::GET, &path, None)
            .await
        {
            Ok(dto) => Ok(Some(KeyBackupPayload {
                ciphertext: dto.ciphertext,
                nonce: dto.nonce,
                salt: dto.salt,
                version: dto.version,
            })),
            Err(AppError::Api { code, detail })
                if code == "ERR_NOT_FOUND" || detail.contains("404") =>
            {
                Ok(None)
            }
            Err(err) => Err(err),
        }
    }

    pub async fn restore_pin_key_backup(&self, pin_6_digits: String) -> Result<String, AppError> {
        let Some(payload) = self.fetch_cloud_key_backup().await? else {
            return Err(AppError::Api {
                code: "ERR_NOT_FOUND".to_string(),
                detail: "Chưa có bản sao lưu khóa E2EE nào trên máy chủ".to_string(),
            });
        };

        let decrypt_result = tokio::task::spawn_blocking(move || {
            core_decrypt_private_key_backup(payload, pin_6_digits)
        })
        .await
        .map_err(|err| AppError::Crypto {
            reason: format!("Tác vụ giải mã bản sao lưu PIN bị gián đoạn: {err}"),
        })?;

        let mut decrypted = match decrypt_result {
            Ok(bytes) => bytes,
            Err(BackupError::InvalidPinFormat) => {
                return Err(AppError::InvalidInput {
                    reason: BackupError::InvalidPinFormat.to_string(),
                });
            }
            Err(BackupError::WrongPinOrCorrupted) => {
                let attempt_path = obfstr!("/api/v1/keys/backup/attempt").to_string();
                let attempt_req = KeyBackupAttemptRequest { success: false };
                match self
                    .authenticated_request::<KeyBackupAttemptRequest, KeyBackupAttemptResponse>(
                        reqwest::Method::POST,
                        &attempt_path,
                        Some(&attempt_req),
                    )
                    .await
                {
                    Ok(resp) => {
                        let remaining = resp.max_attempts.saturating_sub(resp.failed_attempts).max(0);
                        return Err(AppError::Crypto {
                            reason: format!(
                                "Mã PIN 6 số không đúng. Còn {remaining} lần thử trước khi tạm khóa."
                            ),
                        });
                    }
                    Err(err) => {
                        if let AppError::Api { ref code, ref detail } = err
                            && (code == "ERR_RATE_LIMIT"
                                || code == "ERR_TOO_MANY_REQUESTS"
                                || detail.contains("429"))
                        {
                            return Err(err);
                        }
                        return Err(AppError::Crypto {
                            reason: BackupError::WrongPinOrCorrupted.to_string(),
                        });
                    }
                }
            }
            Err(other) => {
                return Err(AppError::Crypto {
                    reason: other.to_string(),
                });
            }
        };

        let restored_b64 = BASE64_STANDARD.encode(&decrypted);
        domain::crypto::zeroize_buf(&mut decrypted);
        let disk_cache_key = self.disk_cache_key.clone();
        let identity = self.identity.clone();
        let data_dir = self.data_dir.clone();
        let active_dir = self.active_media_cache_dir();
        let local_cache = self.local_cache.clone();
        let chat_service = self.chat_service.clone();
        let pub_key = tokio::task::spawn_blocking(move || {
            let mut restored_b64_buf = restored_b64;
            let res = import_e2ee_key_backup_blocking(
                disk_cache_key,
                identity,
                data_dir,
                active_dir,
                local_cache,
                chat_service,
                restored_b64_buf.clone(),
            );
            let mut b64_bytes = std::mem::take(&mut restored_b64_buf).into_bytes();
            domain::crypto::zeroize_buf(&mut b64_bytes);
            res
        })
        .await
        .map_err(|err| AppError::Storage {
            reason: format!("Tác vụ khôi phục tin nhắn bị gián đoạn: {err}"),
        })??;

        let has_session = self
            .session
            .read()
            .ok()
            .and_then(|s| s.access_token.as_ref().map(|t| !t.is_empty()))
            .unwrap_or(false);
        if has_session {
            self.sync_e2ee_public_key_to_server().await?;
        }

        let attempt_path = obfstr!("/api/v1/keys/backup/attempt").to_string();
        let attempt_req = KeyBackupAttemptRequest { success: true };
        let _ = self
            .authenticated_request::<KeyBackupAttemptRequest, KeyBackupAttemptResponse>(
                reqwest::Method::POST,
                &attempt_path,
                Some(&attempt_req),
            )
            .await;

        if let Some(done_key) = self.current_user_backup_setting_key("pin_backup_done") {
            let _ = self.local_cache.set_app_setting(&done_key, "1");
        }
        self.mark_pin_key_backup_prompted();
        Ok(pub_key)
    }

    async fn sync_e2ee_public_key_to_server(&self) -> Result<(), AppError> {
        let payload = UpdateProfileRequest {
            display_name: None,
            bio: None,
            mood_status: None,
            avatar_url: None,
            cover_url: None,
            nickname_for_partner: None,
            birthday: None,
            gender: None,
            profile_theme: None,
            public_key_x25519: Some(self.identity.public_key_b64()),
            phone_number: None,
            email: None,
        };
        let path = obfstr!("/api/v1/users/profile").to_string();
        let _: UserProfile = self
            .authenticated_request(reqwest::Method::PATCH, &path, Some(&payload))
            .await?;
        let _ = self.local_cache.remove_app_setting("e2ee.needs_pubkey_sync");
        Ok(())
    }

    pub async fn verify_cccd(
        &self,
        qr_payload: Option<String>,
        cccd_number: Option<String>,
        birth_year: Option<i32>,
    ) -> Result<String, AppError> {
        let clean_qr = qr_payload
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let clean_num = cccd_number
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());

        let extracted_full_name = if let Some(ref qr) = clean_qr {
            let parsed = domain::qr::parse_cccd_qr(qr)?;
            parsed.full_name
        } else if let Some(ref num) = clean_num {
            let _ = domain::qr::validate_manual_cccd(num, birth_year)?;
            None
        } else {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng quét mã QR CCCD hoặc nhập số CCCD 12 chữ số".to_string(),
            });
        };

        let payload = VerifyCccdRequest {
            qr_payload: clean_qr,
            cccd_number: clean_num,
            birth_year,
            full_name: extracted_full_name,
        };
        let path = obfstr!("/api/v1/account/verify-cccd").to_string();
        let resp: VerifyCccdResponse = self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                Some(DiagnosticScope::CccdVerify),
            )
            .await?;
        if !resp.is_verified_real_user {
            return Err(AppError::InvalidInput {
                reason: resp.message,
            });
        }
        Ok(resp.message)
    }

    pub async fn revoke_cccd(
        &self,
        qr_payload: Option<String>,
        full_name: Option<String>,
        cccd_number: Option<String>,
    ) -> Result<String, AppError> {
        let clean_qr = qr_payload
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let clean_name = full_name
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let clean_num = cccd_number
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());

        if let Some(ref qr) = clean_qr {
            let _ = domain::qr::parse_cccd_qr(qr)?;
        } else {
            if clean_name.is_none() || clean_num.is_none() {
                return Err(AppError::InvalidInput {
                    reason: "Vui lòng quét mã QR CCCD cũ hoặc nhập đầy đủ Họ tên và Số CCCD cũ."
                        .to_string(),
                });
            }
            if let Some(ref num) = clean_num
                && (num.len() != 12 || !num.bytes().all(|b| b.is_ascii_digit()))
            {
                return Err(AppError::InvalidInput {
                    reason: "Số CCCD cũ phải gồm đúng 12 chữ số.".to_string(),
                });
            }
        }

        let payload = RevokeCccdRequest {
            qr_payload: clean_qr,
            full_name: clean_name,
            cccd_number: clean_num,
        };
        let path = obfstr!("/api/v1/users/verify-cccd/revoke").to_string();
        let resp: VerifyCccdResponse = self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                Some(DiagnosticScope::CccdVerify),
            )
            .await?;
        Ok(resp.message)
    }

    pub fn get_current_mood(&self) -> Option<MoodRecord> {
        self.local_cache.get_current_mood().ok().flatten()
    }

    pub async fn update_my_mood(
        &self,
        emoji: String,
        status_text: String,
    ) -> Result<MoodRecord, AppError> {
        let payload = UpdateMoodRequest {
            emoji: emoji.trim().to_string(),
            status_text: status_text.trim().to_string(),
        };
        let path = obfstr!("/api/v1/users/mood").to_string();
        let dto: UserMoodDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        let record = MoodRecord {
            user_id: dto.user_id.to_string(),
            emoji: dto.emoji,
            status_text: dto.status_text,
            updated_at: dto.updated_at.to_rfc3339(),
        };
        let _ = self.local_cache.upsert_current_mood(&record);
        Ok(record)
    }

    pub fn get_cached_friends_moods(&self) -> Vec<FriendMoodStatusRecord> {
        self.local_cache
            .get_cached_friends_moods()
            .unwrap_or_default()
    }

    pub async fn fetch_friends_moods(&self) -> Result<Vec<FriendMoodStatusRecord>, AppError> {
        let path = obfstr!("/api/v1/users/moods/friends").to_string();
        let items: Vec<FriendMoodStatusDto> = self
            .http_ctx
            .authenticated_request(reqwest::Method::GET, &path, None::<&()>)
            .await?;
        let records: Vec<FriendMoodStatusRecord> = items
            .into_iter()
            .map(|m| FriendMoodStatusRecord {
                user_id: m.user_id.to_string(),
                username: m.username,
                display_name: m.display_name,
                avatar_url: m.avatar_url,
                emoji: m.emoji,
                status_text: m.status_text,
                updated_at: m.updated_at.map(|dt| dt.to_rfc3339()),
                is_couple: m.is_couple,
                is_online: m.is_online,
            })
            .collect();
        let _ = self.local_cache.replace_friends_moods(&records);
        Ok(records)
    }

    /// Returns cached messages ordered newest-first for `LazyColumn(reverseLayout = true)`.
    pub fn get_cached_messages(&self) -> Vec<MessageRecord> {
        self.local_cache
            .get_all_cached_messages()
            .unwrap_or_default()
    }

    pub async fn store_encrypted_media(
        &self,
        media_id: String,
        plaintext_image_bytes: Vec<u8>,
    ) -> Result<(), AppError> {
        let cache_dir = self.active_media_cache_dir();
        let key_lock = Arc::clone(&self.disk_cache_key);
        tokio::task::spawn_blocking(move || {
            // Read lock held for the whole IO so an E2EE key import cannot re-key the cache mid-write.
            let key = key_lock.read().unwrap_or_else(std::sync::PoisonError::into_inner);
            media_cache::store_encrypted_blob(&cache_dir, &key, &media_id, &plaintext_image_bytes)?;
            Ok(())
        })
        .await
        .map_err(|err| AppError::Storage {
            reason: format!("Media cache worker panicked: {err}"),
        })?
    }

    pub async fn decrypt_and_downsample_image(
        &self,
        media_id: String,
        target_width: u32,
        target_height: u32,
    ) -> Result<Vec<u8>, AppError> {
        let cache_dir = self.active_media_cache_dir();
        let key_lock = Arc::clone(&self.disk_cache_key);
        tokio::task::spawn_blocking(move || {
            let key = key_lock.read().unwrap_or_else(std::sync::PoisonError::into_inner);
            media_cache::decrypt_and_downsample_from_disk(
                &cache_dir,
                &key,
                &media_id,
                target_width,
                target_height,
            )
        })
        .await
        .map_err(|err| AppError::Storage {
            reason: format!("Image downsample worker panicked: {err}"),
        })?
    }

    pub fn get_cached_anniversaries(&self) -> Vec<AnniversaryRecord> {
        self.local_cache
            .get_cached_anniversaries_recomputed()
            .unwrap_or_default()
    }

    pub fn get_cached_journal_memories(&self) -> Vec<JournalMemoryRecord> {
        self.local_cache
            .get_cached_journal_memories()
            .unwrap_or_default()
    }

    pub async fn marry_couple(
        &self,
        password: Option<String>,
        pin_verified: bool,
        require_partner_confirm: bool,
    ) -> Result<CoupleDashboardRecord, AppError> {
        let marry_path = obfstr!("/api/v1/couple/marry").to_string();
        let req = MarryCoupleRequest {
            password: password
                .map(|p| p.trim().to_string())
                .filter(|p| !p.is_empty()),
            pin_verified,
            require_partner_confirm,
        };
        let status: CoupleStatusResponse = self
            .authenticated_request(reqwest::Method::POST, &marry_path, Some(&req))
            .await?;
        self.build_couple_dashboard_from_status(status).await
    }

    pub async fn request_couple_breakup(&self) -> Result<CoupleDashboardRecord, AppError> {
        let breakup_path = obfstr!("/api/v1/couple/breakup").to_string();
        let status: CoupleStatusResponse = self
            .authenticated_request::<(), CoupleStatusResponse>(
                reqwest::Method::POST,
                &breakup_path,
                None,
            )
            .await?;
        self.build_couple_dashboard_from_status(status).await
    }

    pub async fn confirm_permanent_breakup(
        &self,
        cancel: bool,
    ) -> Result<CoupleDashboardRecord, AppError> {
        let terminate_path = obfstr!("/api/v1/couple/breakup/terminate").to_string();
        let req = BreakupTerminateRequest { cancel };
        let status: CoupleStatusResponse = self
            .authenticated_request(reqwest::Method::POST, &terminate_path, Some(&req))
            .await?;
        self.build_couple_dashboard_from_status(status).await
    }

    pub async fn reunite_couple(&self) -> Result<CoupleDashboardRecord, AppError> {
        let reunite_path = obfstr!("/api/v1/couple/reunite").to_string();
        let status: CoupleStatusResponse = self
            .authenticated_request::<(), CoupleStatusResponse>(
                reqwest::Method::POST,
                &reunite_path,
                None,
            )
            .await?;
        self.build_couple_dashboard_from_status(status).await
    }

    pub async fn get_or_create_couple_invite_code(&self) -> Result<String, AppError> {
        let status_path = obfstr!("/api/v1/couple/status").to_string();
        if let Ok(status) = self
            .authenticated_request::<(), CoupleStatusResponse>(
                reqwest::Method::GET,
                &status_path,
                None,
            )
            .await
            && let Some(couple) = status.couple
        {
            return Ok(couple.invite_code);
        }

        let create_path = obfstr!("/api/v1/couple/create").to_string();
        let req = CreateCoupleRequest {
            couple_title: Some("Bên nhau".to_string()),
            anniversary_date: Utc::now(),
        };
        let created: CoupleStatusResponse = self
            .authenticated_request(reqwest::Method::POST, &create_path, Some(&req))
            .await?;
        created
            .couple
            .map(|c| c.invite_code)
            .ok_or_else(|| AppError::Api {
                code: "ERR_COUPLE_CREATE".to_string(),
                detail: "Không thể tạo mã ghép đôi".to_string(),
            })
    }

    pub async fn pair_couple_by_code_or_id(&self, raw_input: String) -> Result<String, AppError> {
        let cleaned = raw_input.trim().trim_start_matches('@').trim();
        if cleaned.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng nhập mã ghép đôi (6 ký tự), Username hoặc ID người thương"
                    .to_string(),
            });
        }

        // 1. If 6-character alphanumeric invite code, try joining directly via /api/v1/couple/join
        let upper = cleaned.to_ascii_uppercase();
        if upper.len() == 6 && upper.bytes().all(|b| b.is_ascii_alphanumeric()) {
            let join_path = obfstr!("/api/v1/couple/join").to_string();
            let join_req = JoinCoupleRequest {
                invite_code: upper.clone(),
            };
            if let Ok(joined) = self
                .authenticated_request::<JoinCoupleRequest, CoupleStatusResponse>(
                    reqwest::Method::POST,
                    &join_path,
                    Some(&join_req),
                )
                .await
            {
                let partner_label = joined
                    .partner
                    .map(|p| p.display_name)
                    .unwrap_or_else(|| "người thương".to_string());
                return Ok(format!("Đã ghép đôi thành công cùng {partner_label}!"));
            }
        }

        // 2. If valid UUID, send couple request directly
        if let Ok(target_uuid) = Uuid::parse_str(cleaned) {
            self.send_friend_request(target_uuid.to_string(), Some("couple".to_string()))
                .await?;
            return Ok(
                "Đã gửi lời mời ghép đôi thành công! Chờ người thương xác nhận.".to_string(),
            );
        }

        // 3. Otherwise search by username / display name / ID prefix and send a couple request
        let found = self.search_users(cleaned.to_string()).await?;
        let target = found
            .iter()
            .find(|u| {
                u.username.eq_ignore_ascii_case(cleaned) || u.id.eq_ignore_ascii_case(cleaned)
            })
            .or_else(|| found.first())
            .ok_or_else(|| AppError::InvalidInput {
                reason: format!("Không tìm thấy mã mời hoặc người dùng \"{cleaned}\""),
            })?;

        self.send_friend_request(target.id.clone(), Some("couple".to_string()))
            .await?;
        Ok(format!(
            "Đã gửi lời mời ghép đôi tới {} (@{})",
            target.display_name, target.username
        ))
    }

    pub fn has_cached_media(&self, media_id: String) -> bool {
        media_cache::cache_blob_path(&self.active_media_cache_dir(), &media_id)
            .map(|p| p.exists())
            .unwrap_or(false)
    }

    /// Chuẩn hóa đường dẫn media tương đối thành URL đầy đủ (`BASE_URL + relativeMediaPath`)
    /// giúp ExoPlayer & trình phát media không bị lỗi thiếu host khi nhận đường dẫn từ API.
    pub fn resolve_server_url(&self, path_or_url: String) -> String {
        let trimmed = path_or_url.trim();
        if trimmed.is_empty() {
            return String::new();
        }
        if trimmed.starts_with("http://")
            || trimmed.starts_with("https://")
            || trimmed.starts_with("content://")
            || trimmed.starts_with("file://")
        {
            return trimmed.to_string();
        }
        let base_url = self
            .api_base_url
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let clean_base = base_url.trim_end_matches('/');
        let clean_path = if trimmed.starts_with('/') {
            trimmed.to_string()
        } else {
            format!("/{trimmed}")
        };
        format!("{clean_base}{clean_path}")
    }

    pub fn get_media_auth_headers(
        &self,
        path_or_url: String,
    ) -> Result<MediaAuthHeadersDto, AppError> {
        let trimmed_input = path_or_url.trim();
        if trimmed_input.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "URL media trống".to_string(),
            });
        }

        let base_url = self
            .api_base_url
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_else(|_| self.vault.api_base_url());
        let clean_base = base_url.trim_end_matches('/');
        let parsed_base =
            reqwest::Url::parse(clean_base).map_err(|err| AppError::InvalidInput {
                reason: format!("Base URL không hợp lệ ({clean_base}): {err}"),
            })?;

        let has_http_scheme = trimmed_input
            .get(..7)
            .is_some_and(|p| p.eq_ignore_ascii_case("http://"))
            || trimmed_input
                .get(..8)
                .is_some_and(|p| p.eq_ignore_ascii_case("https://"));

        let parsed_target = if has_http_scheme {
            reqwest::Url::parse(trimmed_input).map_err(|err| AppError::InvalidInput {
                reason: format!("URL media không hợp lệ ({trimmed_input}): {err}"),
            })?
        } else {
            if let Ok(other_scheme) = reqwest::Url::parse(trimmed_input) {
                return Err(AppError::InvalidInput {
                    reason: format!(
                        "Scheme URL media không được hỗ trợ: {}",
                        other_scheme.scheme()
                    ),
                });
            }
            let rel_path = if trimmed_input.starts_with('/') {
                trimmed_input.to_string()
            } else {
                format!("/{trimmed_input}")
            };
            let joined = format!("{clean_base}{rel_path}");
            reqwest::Url::parse(&joined).map_err(|err| AppError::InvalidInput {
                reason: format!("Đường dẫn media không hợp lệ ({trimmed_input}): {err}"),
            })?
        };

        // Never attach Bearer token or Zero-Trust HMAC signatures to external hosts.
        if !network::client::CoreHttpContext::url_matches_base_origin(&parsed_base, &parsed_target) {
            return Ok(MediaAuthHeadersDto {
                full_url: parsed_target.to_string(),
                authorization: String::new(),
                device_id: String::new(),
                timestamp: String::new(),
                nonce: String::new(),
                signature: String::new(),
            });
        }

        let access_token = self
            .session
            .read()
            .ok()
            .and_then(|s| s.access_token.clone())
            .filter(|t| !t.trim().is_empty())
            .ok_or_else(|| AppError::Api {
                code: "ERR_NOT_AUTHENTICATED".to_string(),
                detail: "Cần đăng nhập để phát media".to_string(),
            })?;

        let sign_path =
            network::client::CoreHttpContext::canonical_sign_path_from_url(&parsed_target);
        let signed = self.sign_zero_trust_bytes("GET", &sign_path, &[])?;
        Ok(MediaAuthHeadersDto {
            full_url: format!("{clean_base}{sign_path}"),
            authorization: format!("Bearer {access_token}"),
            device_id: signed.device_id,
            timestamp: signed.timestamp,
            nonce: signed.nonce,
            signature: signed.signature,
        })
    }

    pub async fn upload_video_file_with_progress(
        &self,
        file_path: String,
        thumbnail_bytes: Vec<u8>,
        width: u32,
        height: u32,
        duration_ms: u64,
        progress_listener: Box<dyn VideoUploadProgressListener>,
    ) -> Result<UploadedVideoRecord, AppError> {
        self.upload_video_file_internal(
            file_path,
            thumbnail_bytes,
            width,
            height,
            duration_ms,
            Some(progress_listener.as_ref()),
        )
        .await
    }

    pub async fn upload_post_image_bytes(&self, image_bytes: Vec<u8>) -> Result<String, AppError> {
        if image_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Ảnh tải lên bị trống".to_string(),
            });
        }
        let img_upload_path = obfstr!("/api/v1/posts/upload-image").to_string();
        let resp: UploadedMediaResponse = self
            .authenticated_binary_post(&img_upload_path, "image/webp", image_bytes)
            .await?;
        Ok(resp.image_url)
    }

    pub async fn upload_chat_file_from_path(
        &self,
        peer_id: Option<String>,
        file_name: String,
        mime_type: String,
        file_path: String,
    ) -> Result<UploadedChatFileRecord, AppError> {
        const MAX_CHAT_FILE_BYTES: u64 = 50 * 1024 * 1024;
        let clean_path = file_path.trim();
        if clean_path.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Đường dẫn tệp tải lên trống".to_string(),
            });
        }
        let meta = tokio::fs::metadata(clean_path).await.map_err(|err| AppError::Storage {
            reason: format!("Không thể đọc thông tin tệp {clean_path}: {err}"),
        })?;
        let orig_len = meta.len();
        if orig_len == 0 {
            return Err(AppError::InvalidInput {
                reason: "Tệp tải lên bị trống".to_string(),
            });
        }
        if orig_len > MAX_CHAT_FILE_BYTES {
            return Err(AppError::InvalidInput {
                reason: "Tệp vượt quá giới hạn dung lượng 50 MB".to_string(),
            });
        }

        let peer_pk_opt = match peer_id.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            Some(pid) => Some(self.chat_service.resolve_peer_contact(pid).await?.public_key_x25519),
            None => None,
        };

        let src_path = PathBuf::from(clean_path);
        let tmp_dir = self.active_media_cache_dir();
        let tmp_enc_path = tmp_dir.join(format!("upload_enc_{}.tmp", Uuid::new_v4().simple()));
        let tmp_write_path = tmp_enc_path.clone();
        let identity_ref = Arc::clone(&self.identity);

        let eph_secret_opt = tokio::task::spawn_blocking(move || -> Result<Option<String>, AppError> {
            fs::create_dir_all(&tmp_dir).map_err(|err| AppError::Storage {
                reason: format!("Không thể tạo thư mục tạm mã hóa: {err}"),
            })?;
            let plain = fs::read(&src_path).map_err(|err| AppError::Storage {
                reason: format!("Không thể đọc tệp {}: {err}", src_path.display()),
            })?;
            let (encrypted, eph_sec) = if let Some(ref peer_pk) = peer_pk_opt {
                (identity_ref.encrypt_e2ee_bytes(peer_pk, &plain)?, None)
            } else {
                let (enc, sec) = domain::crypto::IdentityKeyPair::encrypt_ephemeral_e2ee_bytes(&plain)?;
                (enc, Some(sec))
            };
            drop(plain);
            fs::write(&tmp_write_path, &encrypted).map_err(|err| AppError::Storage {
                reason: format!("Không thể ghi tệp tạm đã mã hóa: {err}"),
            })?;
            Ok(eph_sec)
        })
        .await
        .map_err(|err| AppError::Storage {
            reason: format!("Luồng mã hóa tệp chat gặp sự cố: {err}"),
        })??;

        let clean_name = file_name.trim();
        let resolved_name = if clean_name.is_empty() {
            "attachment.bin"
        } else {
            clean_name
        };
        let clean_mime = mime_type.trim();
        let resolved_mime = if clean_mime.is_empty() {
            "application/octet-stream"
        } else {
            clean_mime
        };
        let path = format!(
            "{}?file_name={}&mime_type={}",
            obfstr!("/api/v1/chat/upload"),
            percent_encode_query_value(resolved_name),
            percent_encode_query_value(resolved_mime)
        );
        let upload_res: Result<UploadedChatFileResponse, AppError> = self
            .http_ctx
            .authenticated_binary_post_file(&path, resolved_mime, &tmp_enc_path)
            .await;
        let _ = tokio::fs::remove_file(&tmp_enc_path).await;
        let resp = upload_res?;

        let (url, file_url) = match eph_secret_opt {
            Some(ref sec) => (
                attach_e2ee_fragment(&resp.url, sec),
                attach_e2ee_fragment(&resp.file_url, sec),
            ),
            None => (resp.url, resp.file_url),
        };
        Ok(UploadedChatFileRecord {
            url,
            file_url,
            file_name: resp.file_name,
            file_size: orig_len,
            mime_type: resp.mime_type,
            message_type: resp.message_type,
        })
    }

    pub async fn send_message_reaction(
        &self,
        message_id: String,
        emoji: Option<String>,
    ) -> Result<Vec<MessageReactionRecord>, AppError> {
        let parsed_id = Uuid::parse_str(message_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "message_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed_id}/reactions", obfstr!("/api/v1/messages"));
        let clean_emoji = emoji
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(ToString::to_string);
        let resp: ReactMessageResponse = if let Some(ref e) = clean_emoji {
            let payload = ReactMessageRequest {
                emoji: Some(e.clone()),
                reaction_type: None,
            };
            self.authenticated_request(reqwest::Method::POST, &path, Some(&payload))
                .await?
        } else {
            self.authenticated_request::<(), ReactMessageResponse>(
                reqwest::Method::DELETE,
                &path,
                None,
            )
            .await?
        };
        Ok(resp
            .reactions
            .into_iter()
            .map(message_reaction_dto_to_record)
            .collect())
    }

    pub async fn fetch_conversation_reactions(
        &self,
        conversation_type: String,
        target_id: String,
    ) -> Result<Vec<MessageReactionUpdateRecord>, AppError> {
        let parsed_target =
            Uuid::parse_str(target_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_id phải là UUID hợp lệ".to_string(),
            })?;
        let conv_id = if conversation_type.trim().eq_ignore_ascii_case("GROUP") {
            group_conversation_id(parsed_target)
        } else {
            let my_id_raw = self.http_ctx.current_user_id();
            let my_id = Uuid::parse_str(my_id_raw.trim()).map_err(|_| AppError::InvalidInput {
                reason: "Chưa đăng nhập phiên tài khoản".to_string(),
            })?;
            direct_conversation_id(my_id, parsed_target)
        };
        let path = format!(
            "{}/{conv_id}/messages?limit=100",
            obfstr!("/api/v1/conversations")
        );
        let history: MessageHistoryResponse = self
            .authenticated_request::<(), MessageHistoryResponse>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(history
            .messages
            .into_iter()
            .filter(|m| !m.reactions.is_empty())
            .map(|m| MessageReactionUpdateRecord {
                conversation_id: conv_id.clone(),
                message_id: m.id.to_string(),
                reactions: m
                    .reactions
                    .into_iter()
                    .map(message_reaction_dto_to_record)
                    .collect(),
            })
            .collect())
    }

    pub async fn upload_market_image_bytes(
        &self,
        image_bytes: Vec<u8>,
    ) -> Result<String, AppError> {
        if image_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Ảnh sản phẩm tải lên bị trống".to_string(),
            });
        }
        #[derive(serde::Deserialize)]
        struct UploadedMarketImageCompat {
            url: String,
        }
        let img_upload_path = obfstr!("/api/v1/market/upload-image").to_string();
        let resp: UploadedMarketImageCompat = self
            .authenticated_binary_post(&img_upload_path, "image/webp", image_bytes)
            .await?;
        Ok(resp.url)
    }

    pub async fn upload_report_evidence_bytes(
        &self,
        file_name: String,
        mime_type: String,
        file_bytes: Vec<u8>,
    ) -> Result<String, AppError> {
        const MAX_REPORT_EVIDENCE_BYTES: usize = 50 * 1024 * 1024;
        if file_bytes.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Tệp bằng chứng bị trống".to_string(),
            });
        }
        if file_bytes.len() > MAX_REPORT_EVIDENCE_BYTES {
            return Err(AppError::InvalidInput {
                reason: "Tệp bằng chứng vượt quá giới hạn 50 MB".to_string(),
            });
        }
        let clean_name = file_name.trim();
        let resolved_name = if clean_name.is_empty() {
            "evidence.bin"
        } else {
            clean_name
        };
        let clean_mime = mime_type.trim();
        let resolved_mime = if clean_mime.is_empty() {
            "application/octet-stream"
        } else {
            clean_mime
        };
        let path = format!(
            "{}?file_name={}&mime_type={}",
            obfstr!("/api/v1/reports/upload-evidence"),
            percent_encode_query_value(resolved_name),
            percent_encode_query_value(resolved_mime)
        );
        let resp: UploadedReportEvidenceResponse = self
            .authenticated_binary_post(&path, resolved_mime, file_bytes)
            .await?;
        Ok(resp.url)
    }

    pub async fn submit_user_report(
        &self,
        reported_user_id: String,
        target_type: String,
        severity_level: String,
        reason: String,
        evidence_urls: Vec<String>,
    ) -> Result<String, AppError> {
        let parsed_id =
            Uuid::parse_str(reported_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "ID người dùng bị báo cáo không hợp lệ".to_string(),
            })?;
        let payload = CreateReportRequest {
            reported_user_id: parsed_id,
            target_type: target_type.trim().to_string(),
            severity_level: severity_level.trim().to_string(),
            reason: reason.trim().to_string(),
            evidence_urls,
        };
        let path = obfstr!("/api/v1/reports").to_string();
        let resp: CreateReportResponse = self
            .http_ctx
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(resp.report_id.to_string())
    }

    pub async fn fetch_protected_media_bytes(
        &self,
        path_or_url: String,
    ) -> Result<Vec<u8>, AppError> {
        let (clean_url, eph_secret_opt) = split_e2ee_fragment(path_or_url.trim());
        let bytes = self
            .http_ctx
            .fetch_external_or_protected_bytes(clean_url)
            .await?;
        self.decrypt_fetched_media_bytes(clean_url, eph_secret_opt, bytes)
            .await
    }

    pub async fn track_feed_events(&self, events_json: String) -> Result<u32, AppError> {
        #[derive(Debug, Deserialize, Serialize)]
        struct FeedEventItemPayload {
            post_id: String,
            tags: Vec<String>,
            action: String,
            watch_duration_ms: u64,
        }

        #[derive(Debug, Serialize)]
        struct TrackFeedEventsPayload {
            events: Vec<FeedEventItemPayload>,
        }

        #[derive(Debug, Deserialize)]
        struct TrackFeedEventsResult {
            processed: usize,
        }

        let events: Vec<FeedEventItemPayload> =
            serde_json::from_str(events_json.trim()).map_err(|err| AppError::InvalidInput {
                reason: format!("Payload sự kiện feed không hợp lệ: {err}"),
            })?;
        if events.is_empty() {
            return Ok(0);
        }
        let payload = TrackFeedEventsPayload { events };
        let path = obfstr!("/api/feed/events").to_string();
        let resp: TrackFeedEventsResult = self
            .http_ctx
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(u32::try_from(resp.processed).unwrap_or(u32::MAX))
    }

    pub async fn fetch_feed_posts(&self) -> Result<Vec<FeedPostRecord>, AppError> {
        network::endpoints::fetch_feed_posts(&self.http_ctx, &self.feed_store).await
    }

    pub async fn create_feed_post(
        &self,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
        post_kind: Option<String>,
    ) -> Result<FeedPostRecord, AppError> {
        self.create_feed_post_with_product(
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            post_kind,
            None,
        )
        .await
    }

    pub async fn create_feed_post_with_product(
        &self,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
        post_kind: Option<String>,
        attached_product_id: Option<String>,
    ) -> Result<FeedPostRecord, AppError> {
        let normalized_kind = match post_kind.as_deref().map(str::trim) {
            Some("clip") | Some("clips") | Some("reel") | Some("reels") => "clip".to_string(),
            _ => "post".to_string(),
        };
        let media_type = if video_url.is_some() {
            "video".to_string()
        } else if !image_urls.is_empty() {
            "image".to_string()
        } else {
            "text".to_string()
        };
        let parsed_product_id = attached_product_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|raw| {
                Uuid::parse_str(raw).map_err(|_| AppError::InvalidInput {
                    reason: "attached_product_id không hợp lệ".to_string(),
                })
            })
            .transpose()?;
        let payload = CreatePostRequest {
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            media_type,
            post_kind: normalized_kind,
            visibility: PostVisibility::Public,
            allow_download: true,
            music_id: None,
            has_music: false,
            attached_product_id: parsed_product_id,
        };
        let path = obfstr!("/api/v1/posts").to_string();
        let dto: FeedPostDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        Ok(feed_dto_to_record(dto))
    }

    pub async fn delete_feed_post(&self, post_id: String) -> Result<(), AppError> {
        network::endpoints::delete_feed_post(&self.http_ctx, &self.feed_store, &post_id).await
    }

    pub async fn toggle_post_like(
        &self,
        post_id: String,
        currently_liked: bool,
    ) -> Result<i64, AppError> {
        network::endpoints::toggle_post_like(
            &self.http_ctx,
            &self.feed_store,
            &post_id,
            currently_liked,
        )
        .await
    }

    pub async fn toggle_post_bookmark(&self, post_id: String) -> Result<bool, AppError> {
        network::endpoints::toggle_post_bookmark(&self.http_ctx, &self.feed_store, &post_id).await
    }

    pub async fn fetch_my_bookmarked_posts(&self) -> Result<Vec<FeedPostRecord>, AppError> {
        network::endpoints::fetch_my_bookmarked_posts(&self.http_ctx, &self.feed_store).await
    }

    pub async fn fetch_my_liked_posts(&self) -> Result<Vec<FeedPostRecord>, AppError> {
        network::endpoints::fetch_my_liked_posts(&self.http_ctx, &self.feed_store).await
    }

    pub async fn fetch_notifications(&self) -> Result<NotificationsSnapshotRecord, SoulLinkError> {
        let snapshot = network::endpoints::fetch_notifications(&self.http_ctx).await?;
        self.chat_service
            .set_unread_messages_count(snapshot.unread_messages_count);
        Ok(snapshot)
    }

    pub async fn mark_notifications_read(
        &self,
        notification_id: Option<String>,
    ) -> Result<i64, AppError> {
        let parsed_id = notification_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(Uuid::parse_str)
            .transpose()
            .map_err(|_| AppError::InvalidInput {
                reason: "notification_id phải là UUID hợp lệ".to_string(),
            })?;

        let path = obfstr!("/api/v1/notifications/read").to_string();
        let req = MarkNotificationsReadRequest {
            notification_id: parsed_id,
        };
        let res: MarkNotificationsReadResponse = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&req))
            .await?;
        Ok(res.unread_notifications_count.max(0))
    }

    pub async fn mark_direct_messages_read(&self, peer_id: String) -> Result<u64, AppError> {
        if self.realtime.is_connected()
            && let Ok(parsed_peer) = Uuid::parse_str(peer_id.trim())
        {
            let _ = self
                .realtime
                .send_client_message(&WsClientMessage::MarkRead {
                    peer_id: parsed_peer,
                    message_id: None,
                });
        }
        self.chat_service.mark_direct_messages_read(&peer_id).await
    }

    pub async fn fetch_post_comments(
        &self,
        post_id: String,
    ) -> Result<Vec<PostCommentRecord>, AppError> {
        let parsed = Uuid::parse_str(post_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "post_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}/comments", obfstr!("/api/v1/posts"));
        let items: Vec<PostCommentDto> = self
            .authenticated_request::<(), Vec<PostCommentDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items.into_iter().map(comment_dto_to_record).collect())
    }

    pub async fn create_post_comment(
        &self,
        post_id: String,
        content: String,
    ) -> Result<PostCommentRecord, AppError> {
        let trimmed = content.trim();
        if trimmed.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Nội dung bình luận không được để trống".to_string(),
            });
        }
        if trimmed.chars().count() > 1000 {
            return Err(AppError::InvalidInput {
                reason: "Bình luận tối đa 1000 ký tự".to_string(),
            });
        }
        let parsed = Uuid::parse_str(post_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "post_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}/comments", obfstr!("/api/v1/posts"));
        let payload = CreateCommentRequest {
            content: trimmed.to_string(),
            parent_id: None,
        };
        let dto: PostCommentDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(comment_dto_to_record(dto))
    }

    pub async fn search_users(&self, query: String) -> Result<Vec<UserSearchRecord>, AppError> {
        let trimmed = query.trim().trim_start_matches('@').trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }

        let path = format!(
            "{}?q={}",
            obfstr!("/api/v1/friends/search"),
            percent_encode_query_value(trimmed)
        );
        let items: Vec<UserSearchResultDto> = self
            .authenticated_request::<(), Vec<UserSearchResultDto>>(
                reqwest::Method::GET,
                &path,
                None,
            )
            .await?;

        Ok(items.into_iter().map(user_search_dto_to_record).collect())
    }

    pub async fn fetch_profile_by_link_or_qr(
        &self,
        raw_input: String,
    ) -> Result<UserSearchRecord, AppError> {
        let identifier = extract_profile_lookup_identifier(&raw_input);
        if identifier.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Link hoặc mã QR tài khoản không hợp lệ".to_string(),
            });
        }
        let path = format!(
            "{}/{}",
            obfstr!("/api/v1/users/profile"),
            percent_encode_query_value(&identifier)
        );
        let dto: UserSearchResultDto = self
            .authenticated_request::<(), UserSearchResultDto>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(user_search_dto_to_record(dto))
    }

    pub async fn get_public_user_profile(
        &self,
        user_id: String,
    ) -> Result<PublicUserProfileRecord, AppError> {
        let parsed = Uuid::parse_str(user_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "user_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{}/profile", obfstr!("/api/v1/users"), parsed);
        let dto: PublicUserProfileDto = self
            .authenticated_request::<(), PublicUserProfileDto>(reqwest::Method::GET, &path, None)
            .await?;

        Ok(PublicUserProfileRecord {
            id: dto.id.to_string(),
            display_name: dto.display_name,
            username: dto.username,
            avatar_url: dto.avatar_url,
            cover_url: dto.cover_url,
            bio: dto.bio,
            is_verified: dto.is_verified,
            is_private: dto.is_private,
            is_online: dto.is_online,
            relation_status: dto.relation_status,
            pending_direction: dto.pending_direction,
            friendship_id: dto.friendship_id.map(|id| id.to_string()),
            posts: dto.posts.into_iter().map(feed_dto_to_record).collect(),
        })
    }

    pub async fn send_friend_request(
        &self,
        target_user_id: String,
        relation_type: Option<String>,
    ) -> Result<FriendRequestRecord, AppError> {
        let target_uuid =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;

        let rel = relation_type
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("friend")
            .to_string();

        let payload = SendFriendRequestInput {
            target_user_id: target_uuid,
            relation_type: rel,
        };
        let path = obfstr!("/api/v1/friends/request").to_string();
        let dto: FriendRequestDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        Ok(FriendRequestRecord {
            id: dto.id.to_string(),
            requester_id: dto.requester_id.to_string(),
            addressee_id: dto.addressee_id.to_string(),
            status: dto.status,
            relation_type: dto.relation_type,
            created_at: dto.created_at.to_rfc3339(),
        })
    }

    pub async fn get_friend_requests(&self) -> Result<FriendRequestsSnapshotRecord, AppError> {
        let path = obfstr!("/api/v1/friends/requests").to_string();
        let dto: FriendRequestsListDto = self
            .authenticated_request::<(), FriendRequestsListDto>(reqwest::Method::GET, &path, None)
            .await?;

        let map_item = |item: shared_types::FriendRequestItemDto| PendingFriendRequestRecord {
            id: item.id.to_string(),
            user_id: item.user.id.to_string(),
            username: item.user.username,
            display_name: item.user.display_name,
            avatar_url: item.user.avatar_url,
            is_online: item.user.is_online,
            is_verified_real_user: item.user.is_verified_real_user,
            relation_type: item.relation_type,
            bio: item.bio,
            mood_emoji: item.mood_emoji,
            mood_text: item.mood_text,
            created_at: item.created_at.to_rfc3339(),
        };

        Ok(FriendRequestsSnapshotRecord {
            incoming: dto.incoming.into_iter().map(map_item).collect(),
            outgoing: dto.outgoing.into_iter().map(map_item).collect(),
        })
    }

    pub async fn accept_friend_request(
        &self,
        request_id: String,
    ) -> Result<AcceptFriendResultRecord, AppError> {
        let parsed_uuid =
            Uuid::parse_str(request_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "request_id phải là UUID hợp lệ".to_string(),
            })?;

        let payload = AcceptFriendRequestInput {
            request_id: Some(parsed_uuid),
            requester_id: Some(parsed_uuid),
            friend_id: None,
        };
        let path = obfstr!("/api/v1/friends/accept").to_string();
        let res: RespondFriendRequestResult = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        // Best-effort refresh of cached_friends SQLite table after accepting
        let friends_path = obfstr!("/api/v1/friends").to_string();
        if let Ok(friends) = self
            .authenticated_request::<(), Vec<FriendItemDto>>(
                reqwest::Method::GET,
                &friends_path,
                None,
            )
            .await
        {
            let _ = self.local_cache.upsert_friend_items(&friends);
        }

        Ok(AcceptFriendResultRecord {
            id: res.id.to_string(),
            status: res.status,
            relation_type: res.relation_type,
            couple_paired: res.couple_paired,
            couple_id: res.couple_id.map(|id| id.to_string()),
        })
    }

    pub async fn reject_friend_request(
        &self,
        request_id: String,
    ) -> Result<AcceptFriendResultRecord, AppError> {
        let parsed_uuid =
            Uuid::parse_str(request_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "request_id phải là UUID hợp lệ".to_string(),
            })?;

        let payload = RespondFriendRequestInput {
            request_id: parsed_uuid,
            action: "reject".to_string(),
        };
        let path = obfstr!("/api/v1/friends/respond").to_string();
        let res: RespondFriendRequestResult = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        Ok(AcceptFriendResultRecord {
            id: res.id.to_string(),
            status: res.status,
            relation_type: res.relation_type,
            couple_paired: res.couple_paired,
            couple_id: res.couple_id.map(|id| id.to_string()),
        })
    }

    pub async fn remove_friend(&self, friend_id: String) -> Result<bool, AppError> {
        let parsed_uuid =
            Uuid::parse_str(friend_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "friend_id phải là UUID hợp lệ".to_string(),
            })?;

        let path = format!("{}/{}", obfstr!("/api/v1/friends"), parsed_uuid);
        let removed: bool = self
            .authenticated_request::<(), bool>(reqwest::Method::DELETE, &path, None)
            .await?;

        if removed {
            self.local_cache.remove_friend(&parsed_uuid.to_string())?;
        }
        Ok(removed)
    }

    pub async fn cancel_friend_request(&self, target_user_id: String) -> Result<bool, AppError> {
        let parsed_uuid =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;

        let path = format!("{}/{}", obfstr!("/api/v1/friends/request"), parsed_uuid);
        let cancelled: bool = self
            .authenticated_request::<(), bool>(reqwest::Method::DELETE, &path, None)
            .await?;
        Ok(cancelled)
    }

    pub async fn update_my_location(
        &self,
        lat: f64,
        lng: f64,
        city_district: String,
        is_sharing: bool,
    ) -> Result<UserLocationRecord, AppError> {
        if !lat.is_finite() || !(-90.0..=90.0).contains(&lat) {
            return Err(AppError::InvalidInput {
                reason: "Vĩ độ (lat) phải nằm trong [-90, 90]".to_string(),
            });
        }
        if !lng.is_finite() || !(-180.0..=180.0).contains(&lng) {
            return Err(AppError::InvalidInput {
                reason: "Kinh độ (lng) phải nằm trong [-180, 180]".to_string(),
            });
        }

        let payload = UpdateLocationRequest {
            latitude: lat,
            longitude: lng,
            city_district: city_district.trim().to_string(),
            is_sharing_enabled: is_sharing,
        };
        let path = obfstr!("/api/v1/location/update").to_string();
        let dto: UserLocationDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;

        let updated_str = dto.updated_at.to_rfc3339();
        self.local_cache.upsert_my_location(
            dto.latitude,
            dto.longitude,
            &dto.city_district,
            dto.is_sharing_enabled,
            &updated_str,
        )?;

        Ok(UserLocationRecord {
            user_id: dto.user_id.to_string(),
            latitude: dto.latitude,
            longitude: dto.longitude,
            city_district: dto.city_district,
            is_sharing_enabled: dto.is_sharing_enabled,
            updated_at: updated_str,
        })
    }

    pub async fn sync_nearby_friends(
        &self,
        lat: Option<f64>,
        lng: Option<f64>,
        radius_km: Option<f64>,
        area_filter: Option<String>,
    ) -> Result<Vec<FriendLocationInfo>, AppError> {
        let coords = match (lat, lng) {
            (Some(la), Some(ln)) => Some((la, ln)),
            (None, None) => self
                .local_cache
                .get_my_location()
                .map(|(la, ln, _, _)| (la, ln)),
            _ => {
                return Err(AppError::InvalidInput {
                    reason: "Cần truyền đầy đủ cả lat và lng".to_string(),
                });
            }
        };

        let clean_area = area_filter
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());

        let mut query_parts = Vec::new();
        if let Some((la, ln)) = coords {
            query_parts.push(format!("lat={la}"));
            query_parts.push(format!("lng={ln}"));
        }
        if let Some(radius) = radius_km {
            query_parts.push(format!("radius_km={radius}"));
        }
        if let Some(area) = clean_area {
            query_parts.push(format!("area={}", percent_encode_query_value(area)));
        }

        let base_path = obfstr!("/api/v1/friends/nearby").to_string();
        let path = if query_parts.is_empty() {
            base_path
        } else {
            format!("{base_path}?{}", query_parts.join("&"))
        };

        let remote: Vec<FriendLocationDto> = self
            .authenticated_request::<(), Vec<FriendLocationDto>>(reqwest::Method::GET, &path, None)
            .await?;

        let is_full_snapshot = clean_area.is_none() && radius_km.is_none();
        self.local_cache
            .sync_friend_locations(&remote, is_full_snapshot)?;

        self.local_cache.query_friends_by_area(clean_area)
    }

    /// Syncs nearby friends from backend into local SQLite `cached_friends` when online,
    /// falling back seamlessly to cached SQLite rows when offline, filtered by `area_filter`.
    pub async fn get_friends_by_area(
        &self,
        area_filter: Option<String>,
    ) -> Vec<FriendLocationInfo> {
        let has_session = self
            .session
            .read()
            .ok()
            .and_then(|s| s.access_token.as_ref().map(|t| !t.is_empty()))
            .unwrap_or(false);

        if has_session {
            let friends_path = obfstr!("/api/v1/friends").to_string();
            if let Ok(all_friends) = self
                .authenticated_request::<(), Vec<FriendItemDto>>(
                    reqwest::Method::GET,
                    &friends_path,
                    None,
                )
                .await
            {
                let _ = self.local_cache.upsert_friend_items(&all_friends);
            }

            if let Err(err) = self
                .sync_nearby_friends(None, None, None, area_filter.clone())
                .await
            {
                tracing::warn!(
                    "Offline or sync error in get_friends_by_area, using SQLite cache: {err}"
                );
            }
        }

        self.local_cache
            .query_friends_by_area(area_filter.as_deref())
            .unwrap_or_default()
    }

    /// Synchronous 0ms read from local SQLite `cached_friends` without network I/O.
    pub fn get_cached_friends_by_area(
        &self,
        area_filter: Option<String>,
    ) -> Vec<FriendLocationInfo> {
        self.local_cache
            .query_friends_by_area(area_filter.as_deref())
            .unwrap_or_default()
    }

    /// Synchronous read of the user's persisted GPS coordinates and privacy sharing toggle.
    pub fn get_my_location_state(&self) -> Option<UserLocationRecord> {
        let (latitude, longitude, city_district, is_sharing_enabled, updated_at) =
            self.local_cache.get_my_location_with_updated_at()?;
        let user_id = self
            .session
            .read()
            .ok()
            .and_then(|s| s.user_id.clone())
            .unwrap_or_else(|| self.identity.device_id.clone());

        Some(UserLocationRecord {
            user_id,
            latitude,
            longitude,
            city_district,
            is_sharing_enabled,
            updated_at,
        })
    }

    // -------------------------------------------------------------------------
    // STORIES & KHO LƯU TRỮ STORY (24H AUTO-ARCHIVE)
    // -------------------------------------------------------------------------

    /// Tạo Story mới trên máy chủ (tự động hết hạn bảng tin sau 24h nhưng luôn lưu vào Kho lưu trữ).
    #[allow(clippy::too_many_arguments)]
    pub async fn create_story_remote(
        &self,
        media_type: String,
        media_url: String,
        thumbnail_url: Option<String>,
        caption: String,
        caption_color_argb: i64,
        music_track_id: Option<String>,
    ) -> Result<StoryRecord, AppError> {
        network::endpoints::create_story(
            &self.http_ctx,
            media_type,
            media_url,
            thumbnail_url,
            caption,
            caption_color_argb,
            music_track_id,
        )
        .await
    }

    /// Lấy danh sách Story công khai còn hiệu lực trong 24h (`expires_at > NOW()`) kèm hợp nhất đã xem từ SQLite WAL.
    pub async fn fetch_active_stories(&self) -> Result<Vec<StoryAuthorBucketRecord>, AppError> {
        network::endpoints::fetch_active_stories(&self.http_ctx).await
    }

    /// Lấy toàn bộ Story trong Kho lưu trữ cá nhân của người dùng (cả còn hạn 24h lẫn đã hết hạn).
    pub async fn fetch_archived_stories(&self) -> Result<Vec<StoryRecord>, AppError> {
        network::endpoints::fetch_archived_stories(&self.http_ctx).await
    }

    /// Ghi nhận người dùng đã xem Story (lưu ngay vào SQLite WAL + đồng bộ server).
    pub async fn mark_story_viewed_remote(&self, story_id: String) -> Result<(), AppError> {
        network::endpoints::mark_story_viewed(&self.http_ctx, &story_id).await
    }

    /// Đăng lại Story từ Kho lưu trữ lên bảng tin 24h mới.
    pub async fn repost_archived_story(&self, story_id: String) -> Result<StoryRecord, AppError> {
        network::endpoints::repost_archived_story(&self.http_ctx, &story_id).await
    }

    /// Xóa vĩnh viễn một Story khỏi Kho lưu trữ & cơ sở dữ liệu.
    pub async fn delete_archived_story(&self, story_id: String) -> Result<(), AppError> {
        network::endpoints::delete_archived_story(&self.http_ctx, &story_id).await
    }

    /// Lấy chi tiết một Story theo ID để kiểm tra còn hiệu lực 24h hay đã bị xóa khi mở từ Chat.
    pub async fn fetch_story_by_id(&self, story_id: String) -> Result<StoryRecord, AppError> {
        let parsed = Uuid::parse_str(story_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "story_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}", obfstr!("/api/v1/stories"));
        let dto: StoryDto = self
            .authenticated_request::<(), StoryDto>(reqwest::Method::GET, &path, None)
            .await?;
        let my_id = self.http_ctx.current_user_id();
        Ok(story_dto_to_record(dto, &my_id))
    }

    pub async fn create_chat_group(
        &self,
        name: String,
        member_ids: Vec<String>,
    ) -> Result<GroupSummaryRecord, AppError> {
        let trimmed_name = name.trim();
        if trimmed_name.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Tên nhóm chat không được để trống".to_string(),
            });
        }
        let mut parsed_members = Vec::with_capacity(member_ids.len());
        for raw_id in member_ids {
            let clean = raw_id.trim();
            if clean.is_empty() {
                continue;
            }
            let uid = Uuid::parse_str(clean).map_err(|_| AppError::InvalidInput {
                reason: format!("ID thành viên không hợp lệ: {clean}"),
            })?;
            if !parsed_members.contains(&uid) {
                parsed_members.push(uid);
            }
        }
        let payload = CreateGroupRequest {
            name: trimmed_name.to_string(),
            description: String::new(),
            group_type: GroupType::Chat,
            avatar_url: None,
            member_ids: parsed_members,
        };
        let path = obfstr!("/api/v1/groups").to_string();
        let dto: GroupSummaryDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(group_summary_dto_to_record(dto))
    }

    pub async fn create_group(
        &self,
        name: String,
        description: String,
        group_type: String,
    ) -> Result<GroupSummaryRecord, AppError> {
        let trimmed_name = name.trim();
        if trimmed_name.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Tên nhóm không được để trống".to_string(),
            });
        }
        let g_type = GroupType::from_db_str(&group_type);
        let payload = CreateGroupRequest {
            name: trimmed_name.to_string(),
            description: description.trim().to_string(),
            group_type: g_type,
            avatar_url: None,
            member_ids: Vec::new(),
        };
        let path = obfstr!("/api/v1/groups").to_string();
        let dto: GroupSummaryDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(group_summary_dto_to_record(dto))
    }

    pub async fn fetch_my_groups(&self) -> Result<Vec<GroupSummaryRecord>, AppError> {
        let path = obfstr!("/api/v1/groups/my").to_string();
        let items: Vec<GroupSummaryDto> = self
            .authenticated_request::<(), Vec<GroupSummaryDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items.into_iter().map(group_summary_dto_to_record).collect())
    }

    pub async fn discover_community_groups(
        &self,
        query: String,
    ) -> Result<Vec<GroupSummaryRecord>, AppError> {
        let trimmed = query.trim();
        let base_path = obfstr!("/api/v1/groups/discover").to_string();
        let path = if trimmed.is_empty() {
            base_path
        } else {
            format!("{base_path}?q={}", percent_encode_query_value(trimmed))
        };
        let items: Vec<GroupSummaryDto> = self
            .authenticated_request::<(), Vec<GroupSummaryDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items.into_iter().map(group_summary_dto_to_record).collect())
    }

    pub async fn join_community_group(
        &self,
        group_id: String,
    ) -> Result<GroupSummaryRecord, AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}/join", obfstr!("/api/v1/groups"));
        let dto: GroupSummaryDto = self
            .authenticated_request::<(), GroupSummaryDto>(reqwest::Method::POST, &path, None)
            .await?;
        Ok(group_summary_dto_to_record(dto))
    }

    pub async fn join_group_by_invite(
        &self,
        raw_code_or_link: String,
    ) -> Result<GroupSummaryRecord, AppError> {
        let cleaned = raw_code_or_link.trim();
        if cleaned.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng nhập mã mời hoặc quét mã QR nhóm".to_string(),
            });
        }
        let path = obfstr!("/api/v1/groups/join-by-invite").to_string();
        let payload = JoinGroupByInviteRequest {
            invite_code: cleaned.to_string(),
        };
        let dto: GroupSummaryDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(group_summary_dto_to_record(dto))
    }

    pub async fn fetch_group_members(
        &self,
        group_id: String,
    ) -> Result<Vec<GroupMemberRecord>, AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}/members", obfstr!("/api/v1/groups"));
        let items: Vec<GroupMemberDto> = self
            .authenticated_request::<(), Vec<GroupMemberDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items.into_iter().map(group_member_dto_to_record).collect())
    }

    pub async fn invite_group_member(
        &self,
        group_id: String,
        username_or_id: String,
    ) -> Result<GroupMemberRecord, AppError> {
        let parsed_group =
            Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "group_id phải là UUID hợp lệ".to_string(),
            })?;
        let cleaned = username_or_id.trim().trim_start_matches('@').trim();
        if cleaned.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Vui lòng nhập @username hoặc ID người dùng".to_string(),
            });
        }
        let payload = if let Ok(uid) = Uuid::parse_str(cleaned) {
            InviteGroupMemberRequest {
                target_user_id: Some(uid),
                username: None,
            }
        } else {
            InviteGroupMemberRequest {
                target_user_id: None,
                username: Some(cleaned.to_string()),
            }
        };
        let path = format!("{}/{parsed_group}/invite", obfstr!("/api/v1/groups"));
        let dto: GroupMemberDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(group_member_dto_to_record(dto))
    }

    pub async fn fetch_group_feed(
        &self,
        group_id: String,
    ) -> Result<Vec<GroupFeedEntryRecord>, AppError> {
        self.chat_service.fetch_group_feed(&group_id).await
    }

    pub async fn create_group_entry(
        &self,
        group_id: String,
        entry_kind: String,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
    ) -> Result<GroupFeedEntryRecord, AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed}/feed", obfstr!("/api/v1/groups"));
        let payload = CreateGroupFeedEntryRequest {
            entry_kind: GroupEntryKind::from_db_str(&entry_kind),
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            reply_to_id: None,
            reply_preview: None,
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        };
        let dto: GroupFeedEntryDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(group_entry_dto_to_record(dto))
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_group_chat_message(
        &self,
        group_id: String,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
    ) -> Result<GroupFeedEntryRecord, AppError> {
        self.chat_service
            .send_group_chat_message(
                &group_id,
                content,
                image_urls,
                video_url,
                video_thumbnail_url,
                reply_to_id,
                reply_preview,
            )
            .await
    }

    // =========================================================================
    // PHASE 3 REALTIME WEBSOCKET, E2EE CHAT LIFECYCLE & WEBRTC CALL STATE MACHINE
    // =========================================================================

    pub fn connect_realtime_ws(&self) {
        self.realtime.connect();
    }

    pub fn disconnect_realtime_ws(&self) {
        self.realtime.disconnect();
    }

    pub fn notify_network_changed(&self) {
        self.realtime.notify_network_changed();
    }

    pub fn join_ws_conversation(
        &self,
        conversation_type: String,
        target_id: String,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_id phải là UUID hợp lệ".to_string(),
            })?;
        let norm_type = conversation_type.trim().to_uppercase();
        let conversation_id = if norm_type == "GROUP" {
            group_conversation_id(parsed_target)
        } else {
            let my_id_raw = self.http_ctx.current_user_id();
            let my_id = Uuid::parse_str(my_id_raw.trim()).map_err(|_| AppError::InvalidInput {
                reason: "Chưa đăng nhập phiên tài khoản".to_string(),
            })?;
            direct_conversation_id(my_id, parsed_target)
        };
        if !self.realtime.is_connected() {
            return Ok(());
        }
        self.realtime
            .send_client_message(&WsClientMessage::JoinConversation { conversation_id })
    }

    pub fn is_realtime_ws_connected(&self) -> bool {
        self.realtime.is_connected()
    }

    pub fn get_ws_connection_state(&self) -> WsConnectionState {
        self.realtime.connection_state()
    }

    pub fn get_chat_thread_state(
        &self,
        conversation_type: String,
        target_id: String,
    ) -> Result<ChatThreadState, AppError> {
        self.chat_service
            .get_thread_state(&conversation_type, &target_id)
    }

    pub fn toggle_message_like_locally(&self, message_id: String) -> Result<bool, AppError> {
        self.chat_service.toggle_message_like_locally(&message_id)
    }

    pub fn set_unread_messages_count(&self, count: i64) {
        self.chat_service.set_unread_messages_count(count);
    }

    pub fn set_active_call_id(&self, call_id: Option<String>) {
        self.realtime.call_machine().set_active_call_id(call_id);
    }

    pub fn get_active_call_id(&self) -> Option<String> {
        self.realtime.call_machine().get_active_call_id()
    }

    pub fn consume_incoming_call_offer(&self, call_id: String) -> Option<String> {
        self.realtime
            .call_machine()
            .consume_incoming_offer(&call_id)
    }

    pub fn send_ws_typing(&self, to_user_id: String, is_typing: bool) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(to_user_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "to_user_id phải là UUID hợp lệ".to_string(),
        })?;
        if !self.realtime.is_connected() {
            return Ok(());
        }
        self.realtime.send_client_message(&WsClientMessage::Typing {
            to_user_id: parsed,
            is_typing,
        })
    }

    pub fn send_ws_group_typing(&self, group_id: String, is_typing: bool) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        if !self.realtime.is_connected() {
            return Ok(());
        }
        self.realtime
            .send_client_message(&WsClientMessage::GroupTyping {
                group_id: parsed,
                is_typing,
            })
    }

    pub fn send_ws_call_invite(
        &self,
        target_user_id: String,
        call_id: String,
        is_video: bool,
        sdp_offer: String,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        let (caller_id, caller_name) = self
            .session
            .read()
            .ok()
            .map(|s| {
                (
                    s.user_id.as_deref().and_then(|id| Uuid::parse_str(id).ok()),
                    s.display_name.clone(),
                )
            })
            .unwrap_or((None, None));

        self.realtime.call_machine().on_outgoing_invite(&call_id);
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallInvite {
                target_user_id: parsed_target,
                call_id,
                caller_id,
                caller_name,
                caller_avatar: None,
                is_video,
                sdp_offer,
            })
    }

    pub fn send_ws_call_answer(
        &self,
        target_user_id: String,
        call_id: String,
        sdp_answer: String,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime
            .call_machine()
            .set_active_call_id(Some(call_id.clone()));
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallAnswer {
                target_user_id: parsed_target,
                call_id,
                sdp_answer,
            })
    }

    pub fn send_ws_call_ice_candidate(
        &self,
        target_user_id: String,
        call_id: String,
        candidate: String,
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallIceCandidate {
                target_user_id: parsed_target,
                call_id,
                candidate,
                sdp_mid,
                sdp_mline_index,
            })
    }

    pub fn send_ws_call_ice_restart(
        &self,
        target_user_id: String,
        call_id: String,
        sdp_offer: String,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallIceRestart {
                target_user_id: parsed_target,
                call_id,
                sdp_offer,
            })
    }

    pub fn send_ws_call_reject(
        &self,
        target_user_id: String,
        call_id: String,
        duration_sec: u64,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime.call_machine().on_outgoing_terminal(&call_id);
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallReject {
                target_user_id: parsed_target,
                call_id,
                duration_sec,
            })
    }

    pub fn send_ws_call_end(
        &self,
        target_user_id: String,
        call_id: String,
        duration_sec: u64,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime.call_machine().on_outgoing_terminal(&call_id);
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallEnd {
                target_user_id: parsed_target,
                call_id,
                duration_sec,
            })
    }

    pub fn send_ws_call_busy(
        &self,
        target_user_id: String,
        call_id: String,
        duration_sec: u64,
    ) -> Result<(), AppError> {
        let parsed_target =
            Uuid::parse_str(target_user_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_user_id phải là UUID hợp lệ".to_string(),
            })?;
        self.realtime
            .send_call_signal_message(&WsClientMessage::CallBusy {
                target_user_id: parsed_target,
                call_id,
                duration_sec,
            })
    }

    pub async fn fetch_direct_messages(
        &self,
        peer_id: String,
    ) -> Result<Vec<MessageRecord>, AppError> {
        self.chat_service.fetch_direct_messages(&peer_id).await
    }

    pub fn get_cached_conversation_messages(
        &self,
        conversation_type: String,
        target_id: String,
    ) -> Result<Vec<MessageRecord>, AppError> {
        self.local_cache
            .get_cached_messages_for_conversation(&conversation_type, &target_id)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn cache_conversation_metadata(
        &self,
        conversation_type: String,
        target_id: String,
        title: String,
        subtitle: String,
        avatar_url: Option<String>,
        last_message_preview: Option<String>,
    ) -> Result<(), AppError> {
        self.local_cache.upsert_conversation_meta(
            &conversation_type,
            &target_id,
            &title,
            &subtitle,
            avatar_url.as_deref(),
            last_message_preview.as_deref(),
            None,
        )
    }

    pub async fn sync_archived_conversations(
        &self,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        self.chat_service.sync_archived_conversations().await
    }

    pub fn get_cached_archived_conversations(
        &self,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        self.local_cache.list_archived_conversations()
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn set_conversation_archived(
        &self,
        conversation_type: String,
        target_id: String,
        is_archived: bool,
        title: String,
        subtitle: String,
        avatar_url: Option<String>,
        last_message_preview: Option<String>,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        self.chat_service
            .set_conversation_archived(
                &conversation_type,
                &target_id,
                is_archived,
                &title,
                &subtitle,
                avatar_url.as_deref(),
                last_message_preview.as_deref(),
            )
            .await
    }

    pub fn search_archived_messages(
        &self,
        query: String,
    ) -> Result<Vec<ArchivedMessageSearchHitRecord>, AppError> {
        self.local_cache.search_archived_messages(&query)
    }

    pub fn delete_message_locally(&self, message_id: String) -> Result<(), AppError> {
        self.chat_service.delete_message_locally(&message_id)
    }

    pub async fn recall_message(&self, message_id: String) -> Result<(), AppError> {
        self.chat_service.recall_message(&message_id).await
    }

    pub async fn clear_conversation_messages(
        &self,
        conversation_type: String,
        target_id: String,
        scope: String,
    ) -> Result<bool, AppError> {
        let parsed_target =
            Uuid::parse_str(target_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_id phải là UUID hợp lệ".to_string(),
            })?;
        let norm_type = if conversation_type.trim().eq_ignore_ascii_case("GROUP") {
            "GROUP"
        } else {
            "DIRECT"
        };
        let norm_scope = if scope.trim().eq_ignore_ascii_case("everyone") {
            "everyone"
        } else {
            "self"
        };
        let conv_id = if norm_type == "GROUP" {
            group_conversation_id(parsed_target)
        } else {
            let my_id_raw = self.http_ctx.current_user_id();
            let my_id = Uuid::parse_str(my_id_raw.trim()).map_err(|_| AppError::InvalidInput {
                reason: "Chưa đăng nhập phiên tài khoản".to_string(),
            })?;
            direct_conversation_id(my_id, parsed_target)
        };
        let path = format!(
            "{}/{}/messages?scope={}",
            obfstr!("/api/v1/conversations"),
            conv_id,
            norm_scope
        );
        let _: ClearConversationMessagesResponse = self
            .http_ctx
            .authenticated_request::<(), ClearConversationMessagesResponse>(
                reqwest::Method::DELETE,
                &path,
                None,
            )
            .await?;

        self.chat_service
            .clear_conversation_locally(norm_type, &parsed_target.to_string())?;
        Ok(true)
    }

    pub async fn leave_group(&self, group_id: String) -> Result<bool, AppError> {
        let parsed_id = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{}/leave", obfstr!("/api/v1/groups"), parsed_id);
        let _: serde_json::Value = self
            .http_ctx
            .authenticated_request::<(), serde_json::Value>(reqwest::Method::POST, &path, None)
            .await?;
        let _ = self
            .chat_service
            .clear_conversation_locally("GROUP", &parsed_id.to_string());
        Ok(true)
    }

    pub async fn delete_group(&self, group_id: String) -> Result<bool, AppError> {
        let parsed_id = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{}", obfstr!("/api/v1/groups"), parsed_id);
        let _: serde_json::Value = self
            .http_ctx
            .authenticated_request::<(), serde_json::Value>(reqwest::Method::DELETE, &path, None)
            .await?;
        let _ = self
            .chat_service
            .clear_conversation_locally("GROUP", &parsed_id.to_string());
        Ok(true)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_story_reply_message(
        &self,
        peer_id: String,
        content: String,
        reply_preview: Option<String>,
        story_id: String,
        story_media_url: String,
        story_media_type: String,
        story_caption: String,
        story_thumbnail_url: Option<String>,
        story_expires_at_ms: i64,
    ) -> Result<MessageRecord, AppError> {
        self.realtime.connect();
        let meta = StoryReplyMetadata {
            reply_to_story_id: Some(story_id.trim().to_string()).filter(|s| !s.is_empty()),
            reply_to_story_media_url: Some(story_media_url.trim().to_string())
                .filter(|s| !s.is_empty()),
            reply_to_story_media_type: Some(story_media_type.trim().to_string())
                .filter(|s| !s.is_empty()),
            reply_to_story_caption: Some(story_caption.trim().to_string())
                .filter(|s| !s.is_empty()),
            reply_to_story_thumbnail_url: story_thumbnail_url
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty()),
            reply_to_story_expires_at_ms: (story_expires_at_ms > 0).then_some(story_expires_at_ms),
        };
        self.chat_service
            .send_direct_message_with_story(
                &peer_id,
                "TEXT",
                content,
                Vec::new(),
                None,
                None,
                None,
                reply_preview,
                Some(meta),
                |ws_msg| async move {
                    self.realtime
                        .send_client_message_wait(&ws_msg, Duration::from_secs(6))
                        .await
                },
            )
            .await
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_direct_message(
        &self,
        peer_id: String,
        message_type: String,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_media_id: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
    ) -> Result<MessageRecord, AppError> {
        self.realtime.connect();
        self.chat_service
            .send_direct_message(
                &peer_id,
                &message_type,
                content,
                image_urls,
                video_url,
                video_thumbnail_media_id,
                reply_to_id,
                reply_preview,
                |ws_msg| async move {
                    self.realtime
                        .send_client_message_wait(&ws_msg, Duration::from_secs(6))
                        .await
                },
            )
            .await
    }

    pub async fn fetch_group_entry_comments(
        &self,
        group_id: String,
        entry_id: String,
    ) -> Result<Vec<PostCommentRecord>, AppError> {
        let parsed_group =
            Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "group_id phải là UUID hợp lệ".to_string(),
            })?;
        let parsed_entry =
            Uuid::parse_str(entry_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "entry_id phải là UUID hợp lệ".to_string(),
            })?;
        let path = format!(
            "{}/{parsed_group}/feed/{parsed_entry}/comments",
            obfstr!("/api/v1/groups")
        );
        let items: Vec<PostCommentDto> = self
            .authenticated_request::<(), Vec<PostCommentDto>>(reqwest::Method::GET, &path, None)
            .await?;
        Ok(items.into_iter().map(comment_dto_to_record).collect())
    }

    pub async fn create_group_entry_comment(
        &self,
        group_id: String,
        entry_id: String,
        content: String,
    ) -> Result<PostCommentRecord, AppError> {
        let trimmed = content.trim();
        if trimmed.is_empty() {
            return Err(AppError::InvalidInput {
                reason: "Nội dung bình luận không được để trống".to_string(),
            });
        }
        let parsed_group =
            Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "group_id phải là UUID hợp lệ".to_string(),
            })?;
        let parsed_entry =
            Uuid::parse_str(entry_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "entry_id phải là UUID hợp lệ".to_string(),
            })?;
        let path = format!(
            "{}/{parsed_group}/feed/{parsed_entry}/comments",
            obfstr!("/api/v1/groups")
        );
        let payload = CreateCommentRequest {
            content: trimmed.to_string(),
            parent_id: None,
        };
        let dto: PostCommentDto = self
            .authenticated_request(reqwest::Method::POST, &path, Some(&payload))
            .await?;
        Ok(comment_dto_to_record(dto))
    }
}

pub(crate) fn group_summary_dto_to_record(dto: GroupSummaryDto) -> GroupSummaryRecord {
    GroupSummaryRecord {
        id: dto.id.to_string(),
        name: dto.name,
        description: dto.description,
        avatar_url: dto.avatar_url,
        group_type: dto.group_type.as_db_str().to_string(),
        invite_code: dto.invite_code,
        owner_id: dto.owner_id.to_string(),
        members_count: dto.members_count,
        my_role: dto.my_role.map(|r| r.as_db_str().to_string()),
        is_member: dto.is_member,
        last_message_preview: dto.last_message_preview,
        last_message_at: dto.last_message_at.map(|dt| dt.to_rfc3339()),
        created_at: dto.created_at.to_rfc3339(),
    }
}

fn group_member_dto_to_record(dto: GroupMemberDto) -> GroupMemberRecord {
    GroupMemberRecord {
        user_id: dto.user_id.to_string(),
        username: dto.username,
        display_name: dto.display_name,
        avatar_url: dto.avatar_url,
        is_verified_real_user: dto.is_verified_real_user,
        is_online: dto.is_online,
        role: dto.role.as_db_str().to_string(),
        joined_at: dto.joined_at.to_rfc3339(),
    }
}

fn story_dto_to_record(dto: StoryDto, my_user_id: &str) -> StoryRecord {
    let author_id = dto.author.id.to_string();
    let is_mine =
        !my_user_id.trim().is_empty() && author_id.eq_ignore_ascii_case(my_user_id.trim());
    StoryRecord {
        id: dto.id.to_string(),
        author_id,
        author_username: dto.author.username,
        author_display_name: dto.author.display_name,
        author_avatar_url: dto.author.avatar_url,
        media_type: dto.media_type.as_db_str().to_string(),
        media_url: dto.media_url,
        thumbnail_url: dto.thumbnail_url,
        caption: dto.caption,
        caption_color_argb: dto.caption_color_argb,
        music_track_id: dto.music_track_id,
        is_archived: dto.is_archived,
        is_viewed: dto.is_viewed,
        is_expired: dto.is_expired,
        is_mine,
        user_reaction: dto.user_reaction,
        total_reactions: dto.total_reactions,
        created_at_ms: dto.created_at.timestamp_millis(),
        expires_at_ms: dto.expires_at.timestamp_millis(),
    }
}

fn story_bucket_dto_to_record(
    dto: StoryAuthorBucketDto,
    my_user_id: &str,
) -> StoryAuthorBucketRecord {
    StoryAuthorBucketRecord {
        author_id: dto.author.id.to_string(),
        author_username: dto.author.username,
        author_display_name: dto.author.display_name,
        author_avatar_url: dto.author.avatar_url,
        is_mine: dto.is_mine,
        has_unviewed: dto.has_unviewed,
        stories: dto
            .stories
            .into_iter()
            .map(|s| story_dto_to_record(s, my_user_id))
            .collect(),
    }
}

fn feed_dto_to_record(dto: FeedPostDto) -> FeedPostRecord {
    let thumb_media_id = dto.video_url.as_deref().and_then(|url| {
        url.rsplit('/')
            .next()
            .and_then(|fname| fname.strip_suffix(".mp4"))
            .map(|id| format!("vthumb-{id}"))
    });
    let effective_thumb = dto.video_thumbnail_url.or(dto.thumbnail_url);

    FeedPostRecord {
        id: dto.id.to_string(),
        author_id: dto.author.id.to_string(),
        author_username: dto.author.username,
        author_display_name: dto.author.display_name,
        author_avatar_url: dto.author.avatar_url,
        author_is_verified_real_user: dto.author.is_verified_real_user,
        content: dto.content,
        image_urls: dto.image_urls,
        video_url: dto.video_url,
        video_thumbnail_url: effective_thumb.clone(),
        thumbnail_url: effective_thumb,
        video_thumbnail_media_id: thumb_media_id,
        media_type: dto.media_type,
        post_kind: dto.post_kind,
        visibility: dto.visibility.as_db_str().to_string(),
        likes_count: dto.reactions.total,
        comments_count: dto.comments_count,
        is_liked: dto.my_reaction.is_some(),
        is_bookmarked: dto.is_bookmarked,
        allow_download: dto.allow_download,
        music_id: dto.music_id,
        has_music: dto.has_music,
        attached_product_id: dto.attached_product_id.map(|id| id.to_string()),
        attached_product: dto.attached_product.map(|p| AttachedProductSummaryRecord {
            id: p.id.to_string(),
            title: p.title,
            price: p.price,
            thumbnail_url: p.thumbnail_url,
        }),
        created_at: dto.created_at.to_rfc3339(),
    }
}

fn comment_dto_to_record(dto: PostCommentDto) -> PostCommentRecord {
    PostCommentRecord {
        id: dto.id.to_string(),
        post_id: dto.post_id.to_string(),
        author_id: dto.author.id.to_string(),
        author_username: dto.author.username,
        author_display_name: dto.author.display_name,
        author_avatar_url: dto.author.avatar_url,
        author_is_verified_real_user: dto.author.is_verified_real_user,
        content: dto.content,
        created_at: dto.created_at.to_rfc3339(),
    }
}

pub(crate) fn notification_dto_to_record(dto: NotificationItemDto) -> NotificationRecord {
    NotificationRecord {
        id: dto.id.to_string(),
        notification_type: dto.notification_type.as_db_str().to_string(),
        actor_id: dto.actor.id.to_string(),
        actor_username: dto.actor.username,
        actor_display_name: dto.actor.display_name,
        actor_avatar_url: dto.actor.avatar_url,
        actor_is_verified_real_user: dto.actor.is_verified_real_user,
        post_id: dto.post_id.map(|id| id.to_string()),
        comment_id: dto.comment_id.map(|id| id.to_string()),
        reference_id: dto.reference_id.map(|id| id.to_string()),
        preview_text: dto.preview_text,
        is_read: dto.is_read,
        created_at: dto.created_at.to_rfc3339(),
    }
}

fn message_reaction_dto_to_record(r: MessageReactionDto) -> MessageReactionRecord {
    MessageReactionRecord {
        user_id: r.user_id.to_string(),
        emoji: r.emoji,
        created_at: r.created_at.map(|dt| dt.to_rfc3339()),
    }
}

fn user_search_dto_to_record(u: UserSearchResultDto) -> UserSearchRecord {
    UserSearchRecord {
        id: u.id.to_string(),
        username: u.username,
        display_name: u.display_name,
        public_key_x25519: u.public_key_x25519,
        avatar_url: u.avatar_url,
        bio: u.bio,
        is_online: u.is_online,
        is_verified_real_user: u.is_verified_real_user,
        is_private: u.is_private,
        relation_status: u.relation_status,
        relation_type: u.relation_type,
        mood_emoji: u.mood_emoji,
        mood_text: u.mood_text,
        friendship_id: u.friendship_id.map(|id| id.to_string()),
    }
}

fn import_e2ee_key_backup_blocking(
    disk_cache_key: Arc<RwLock<[u8; 32]>>,
    identity: Arc<IdentityKeyPair>,
    data_dir: PathBuf,
    active_media_cache_dir: PathBuf,
    local_cache: local_cache::LocalCacheDb,
    chat_service: Arc<domain::chat::ChatDomainService>,
    backup_b64: String,
) -> Result<String, AppError> {
    // Hold the cache-key write lock for the whole import: no media blob can be written or
    // read with a stale key while identity_{user_id}.json, the RAM keypair and media_cache/*.enc
    // are being switched over. Readers simply wait for the (rare, user-initiated) import.
    let mut cache_key_guard = disk_cache_key
        .write()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    let imported = identity.import_key_backup(&data_dir, &backup_b64)?;
    let old_cache_key = media_cache::derive_disk_cache_key(&imported.previous_secret)?;
    let new_cache_key = media_cache::derive_disk_cache_key(&imported.new_secret)?;
    if old_cache_key != new_cache_key {
        let stats = media_cache::reencrypt_cache_dir(
            &active_media_cache_dir,
            &old_cache_key,
            &new_cache_key,
        );
        tracing::info!(
            reencrypted = stats.reencrypted,
            already_current = stats.already_current,
            purged = stats.purged,
            "Re-keyed encrypted media cache after E2EE key import"
        );
    }
    *cache_key_guard = new_cache_key;
    drop(cache_key_guard);

    let _ = local_cache.remove_app_setting("e2ee.needs_key_backup");

    // Re-decrypt all cached messages previously marked is_undecryptable = 1 from raw_ciphertext,
    // reset is_undecryptable = 0, and clear chat_service.threads cache.
    let recovered = chat_service.redecrypt_undecryptable_messages();
    if recovered > 0 {
        tracing::info!(
            recovered,
            "Re-decrypted previously locked E2EE messages after Key Backup import"
        );
    }

    Ok(imported.public_key_b64)
}

impl SoulLinkEngine {
    fn sanitize_media_user_segment(user_id: &str) -> Option<String> {
        let cleaned: String = user_id
            .trim()
            .chars()
            .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
            .take(64)
            .collect();
        if cleaned.is_empty() {
            None
        } else {
            Some(cleaned)
        }
    }

    fn active_media_cache_dir(&self) -> PathBuf {
        let user_segment = self
            .session
            .read()
            .ok()
            .and_then(|s| s.user_id.clone())
            .and_then(|uid| Self::sanitize_media_user_segment(&uid));
        match user_segment {
            Some(seg) => self.media_cache_dir.join(seg),
            None => self.media_cache_dir.clone(),
        }
    }

    fn clear_media_cache_for_user(&self, user_id: Option<&str>) {
        let mut dirs_to_remove = Vec::with_capacity(2);
        if let Some(seg) = user_id.and_then(Self::sanitize_media_user_segment) {
            let user_dir = self.media_cache_dir.join(seg);
            if user_dir.is_dir() {
                dirs_to_remove.push(user_dir);
            }
        }
        // Also wipe any legacy/unscoped cache directory contents on logout.
        if self.media_cache_dir.is_dir() {
            dirs_to_remove.push(self.media_cache_dir.clone());
        }
        if dirs_to_remove.is_empty() {
            return;
        }
        if let Ok(handle) = tokio::runtime::Handle::try_current() {
            handle.spawn_blocking(move || {
                for dir in dirs_to_remove {
                    let _ = fs::remove_dir_all(&dir);
                }
            });
        } else {
            for dir in dirs_to_remove {
                let _ = fs::remove_dir_all(&dir);
            }
        }
    }

    async fn rekey_media_cache_if_needed(&self, old_secret: [u8; 32], new_secret: [u8; 32]) {
        if old_secret == new_secret {
            return;
        }
        let Ok(old_cache_key) = media_cache::derive_disk_cache_key(&old_secret) else {
            return;
        };
        let Ok(new_cache_key) = media_cache::derive_disk_cache_key(&new_secret) else {
            return;
        };
        if old_cache_key != new_cache_key {
            let disk_cache_key = Arc::clone(&self.disk_cache_key);
            let active_dir = self.active_media_cache_dir();
            let _ = tokio::task::spawn_blocking(move || {
                let mut guard = disk_cache_key
                    .write()
                    .unwrap_or_else(std::sync::PoisonError::into_inner);
                let _ = media_cache::reencrypt_cache_dir(
                    &active_dir,
                    &old_cache_key,
                    &new_cache_key,
                );
                *guard = new_cache_key;
            })
            .await;
        }
    }

    async fn decrypt_fetched_media_bytes(
        &self,
        clean_url: &str,
        eph_secret_opt: Option<&str>,
        bytes: Vec<u8>,
    ) -> Result<Vec<u8>, AppError> {
        if bytes.starts_with(domain::crypto::CHAT_FILE_MAGIC_EPH)
            || bytes.starts_with(domain::crypto::CHAT_FILE_MAGIC_EPH_V2)
        {
            let Some(eph_sec) = eph_secret_opt else {
                return Err(AppError::Crypto {
                    reason: "Thiếu khóa giải mã ephemeral (#k=) cho tệp đính kèm E2EE".to_string(),
                });
            };
            let eph_sec_owned = eph_sec.to_string();
            return tokio::task::spawn_blocking(move || {
                IdentityKeyPair::decrypt_ephemeral_e2ee_bytes(&eph_sec_owned, &bytes)
            })
            .await
            .map_err(|err| AppError::Crypto {
                reason: format!("Luồng giải mã tệp E2EE gặp sự cố: {err}"),
            })?;
        }
        if bytes.starts_with(domain::crypto::CHAT_FILE_MAGIC_PEER)
            || bytes.starts_with(domain::crypto::CHAT_FILE_MAGIC_PEER_V2)
        {
            return self.decrypt_peer_e2ee_media_bytes(clean_url, bytes).await;
        }
        Ok(bytes)
    }

    async fn decrypt_peer_e2ee_media_bytes(
        &self,
        clean_url: &str,
        bytes: Vec<u8>,
    ) -> Result<Vec<u8>, AppError> {
        let bytes_arc = Arc::new(bytes);
        let mut tried_pks = std::collections::HashSet::new();

        for pid in self.collect_direct_peer_ids_for_media_url(clean_url) {
            if let Some((_, cached_pk)) = self.local_cache.get_friend_contact(&pid)
                && domain::crypto::is_valid_x25519_public_key_b64(&cached_pk)
                && tried_pks.insert(cached_pk.clone())
                && let Ok(plain) = Self::try_decrypt_peer_e2ee_blocking(
                    Arc::clone(&self.identity),
                    cached_pk,
                    Arc::clone(&bytes_arc),
                )
                .await
            {
                return Ok(plain);
            }

            if let Ok(fresh) = self.chat_service.fetch_and_cache_peer_contact(&pid).await
                && domain::crypto::is_valid_x25519_public_key_b64(&fresh.public_key_x25519)
                && tried_pks.insert(fresh.public_key_x25519.clone())
                && let Ok(plain) = Self::try_decrypt_peer_e2ee_blocking(
                    Arc::clone(&self.identity),
                    fresh.public_key_x25519,
                    Arc::clone(&bytes_arc),
                )
                .await
            {
                return Ok(plain);
            }
        }

        let mut fallback_pks = self.collect_cached_friend_public_keys();
        fallback_pks.push(self.identity.public_key_b64());
        for pk in fallback_pks {
            if domain::crypto::is_valid_x25519_public_key_b64(&pk)
                && tried_pks.insert(pk.clone())
                && let Ok(plain) = Self::try_decrypt_peer_e2ee_blocking(
                    Arc::clone(&self.identity),
                    pk,
                    Arc::clone(&bytes_arc),
                )
                .await
            {
                return Ok(plain);
            }
        }

        Err(AppError::Crypto {
            reason: "Không thể giải mã tệp đính kèm E2EE (khóa không khớp hoặc thiếu ngữ cảnh người gửi)".to_string(),
        })
    }

    async fn try_decrypt_peer_e2ee_blocking(
        identity: Arc<IdentityKeyPair>,
        peer_pk: String,
        bytes: Arc<Vec<u8>>,
    ) -> Result<Vec<u8>, AppError> {
        tokio::task::spawn_blocking(move || identity.decrypt_e2ee_bytes(&peer_pk, &bytes))
            .await
            .map_err(|err| AppError::Crypto {
                reason: format!("Luồng giải mã tệp E2EE gặp sự cố: {err}"),
            })?
    }

    fn collect_direct_peer_ids_for_media_url(&self, clean_url: &str) -> Vec<String> {
        let needle = extract_media_lookup_needle(clean_url);
        if needle.is_empty() {
            return Vec::new();
        }
        let pattern = format!("%{}%", escape_sqlite_like(&needle));
        let my_id = self.http_ctx.current_user_id();
        let Ok(conn) = self.local_cache.conn.lock() else {
            return Vec::new();
        };
        let Ok(mut stmt) = conn.prepare(
            "SELECT target_id, sender_id
             FROM messages
             WHERE UPPER(conv_type) = 'DIRECT'
               AND (
                   content LIKE ?1 ESCAPE '\\'
                   OR COALESCE(video_url, '') LIKE ?1 ESCAPE '\\'
                   OR image_media_ids_json LIKE ?1 ESCAPE '\\'
               )
             ORDER BY sent_at DESC
             LIMIT 8",
        ) else {
            return Vec::new();
        };
        let Ok(rows) = stmt.query_map(rusqlite::params![pattern], |row| {
            Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
        }) else {
            return Vec::new();
        };

        let mut peer_ids = Vec::new();
        let mut seen = std::collections::HashSet::new();
        for (target_id, sender_id) in rows.flatten() {
            for candidate in [target_id, sender_id] {
                let clean = candidate.trim().to_string();
                if clean.is_empty()
                    || (!my_id.trim().is_empty() && clean.eq_ignore_ascii_case(my_id.trim()))
                {
                    continue;
                }
                let dedup_key = clean.to_lowercase();
                if seen.insert(dedup_key) {
                    peer_ids.push(clean);
                }
            }
        }
        peer_ids
    }

    fn collect_cached_friend_public_keys(&self) -> Vec<String> {
        let Ok(conn) = self.local_cache.conn.lock() else {
            return Vec::new();
        };
        let Ok(mut stmt) = conn.prepare(
            "SELECT DISTINCT TRIM(public_key_x25519)
             FROM cached_friends
             WHERE TRIM(public_key_x25519) <> ''",
        ) else {
            return Vec::new();
        };
        let Ok(rows) = stmt.query_map([], |row| row.get::<_, String>(0)) else {
            return Vec::new();
        };
        rows.flatten().collect()
    }

    async fn reconcile_identity_after_auth(&self, user_id: &str, server_public_key_x25519: &str) {
        use crate::domain::crypto::ReconcileIdentityStatus;
        match self.identity.switch_or_reconcile_for_user(
            &self.data_dir,
            user_id,
            server_public_key_x25519,
        ) {
            Ok(outcome) => {
                self.rekey_media_cache_if_needed(outcome.previous_secret, outcome.new_secret)
                    .await;
                match outcome.status {
                    ReconcileIdentityStatus::Matched
                    | ReconcileIdentityStatus::MigratedFromLegacy => {
                        let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
                        let chat_service = Arc::clone(&self.chat_service);
                        let recovered = tokio::task::spawn_blocking(move || {
                            chat_service.redecrypt_undecryptable_messages()
                        })
                        .await
                        .unwrap_or(0);
                        if recovered > 0 {
                            tracing::info!(recovered, "Re-decrypted cached E2EE messages after identity reconciliation");
                        }
                    }
                    ReconcileIdentityStatus::ServerMissingKey => {
                        let _ = self.local_cache.remove_app_setting("e2ee.needs_key_backup");
                        if let Err(err) = self.sync_e2ee_public_key_to_server().await {
                            tracing::warn!(error = %err, "Failed to sync initial E2EE public key to server");
                        }
                    }
                    ReconcileIdentityStatus::NeedsKeyBackup => {
                        let _ = self.local_cache.set_app_setting("e2ee.needs_key_backup", "1");
                        let server_pk_prefix: String =
                            server_public_key_x25519.trim().chars().take(10).collect();
                        let local_pk_prefix: String =
                            self.identity.public_key_b64().chars().take(10).collect();
                        tracing::warn!(
                            user_id = %user_id,
                            server_pk_prefix = %server_pk_prefix,
                            local_pk_prefix = %local_pk_prefix,
                            "E2EE server key mismatch: preserving server key and marking account as needing Key Backup import"
                        );
                    }
                }
            }
            Err(err) => {
                tracing::warn!(user_id = %user_id, error = %err, "Failed to reconcile per-user E2EE identity");
            }
        }
    }

    async fn build_couple_dashboard_from_status(
        &self,
        status: CoupleStatusResponse,
    ) -> Result<CoupleDashboardRecord, AppError> {
        let my_display_name = self.get_profile_snapshot().display_name;
        network::endpoints::build_couple_dashboard_state_from_status(
            &self.http_ctx,
            status,
            &my_display_name,
        )
        .await
        .map(|state| state.dashboard)
    }
}

fn extract_profile_lookup_identifier(raw: &str) -> String {
    let trimmed = raw.trim();
    let without_query = trimmed
        .split(['?', '#'])
        .next()
        .unwrap_or(trimmed)
        .trim()
        .trim_end_matches('/');

    let extracted = if let Some(rest) = without_query
        .strip_prefix("soullink://user/")
        .or_else(|| without_query.strip_prefix("SOULLINK://user/"))
        .or_else(|| without_query.strip_prefix("soullink://u/"))
    {
        rest
    } else if let Some(idx) = without_query.find("/u/") {
        &without_query[idx + 3..]
    } else if let Some(idx) = without_query.find("/user/") {
        &without_query[idx + 6..]
    } else {
        without_query
    };

    extracted
        .split('/')
        .next()
        .unwrap_or(extracted)
        .trim()
        .trim_start_matches('@')
        .trim()
        .to_string()
}

fn split_e2ee_fragment(url_or_path: &str) -> (&str, Option<&str>) {
    if let Some((base, frag)) = url_or_path.split_once('#')
        && let Some(key) = frag.strip_prefix("k=")
    {
        let clean_key = key.trim();
        if !clean_key.is_empty() {
            return (base, Some(clean_key));
        }
    }
    (url_or_path, None)
}

fn attach_e2ee_fragment(url: &str, eph_secret_b64: &str) -> String {
    let base = url.split('#').next().unwrap_or(url);
    format!("{base}#k={eph_secret_b64}")
}

fn extract_media_lookup_needle(url_or_path: &str) -> String {
    let without_query = url_or_path
        .split(['?', '#'])
        .next()
        .unwrap_or(url_or_path)
        .trim();
    if let Some(after_scheme) = without_query
        .strip_prefix("https://")
        .or_else(|| without_query.strip_prefix("http://"))
        && let Some(slash_idx) = after_scheme.find('/')
    {
        return after_scheme[slash_idx..].to_string();
    }
    without_query.to_string()
}

fn escape_sqlite_like(raw: &str) -> String {
    raw.replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_")
}

fn percent_encode_query_value(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for byte in input.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(char::from(byte));
            }
            _ => {
                out.push_str(&format!("%{byte:02X}"));
            }
        }
    }
    out
}

impl SoulLinkEngine {
    async fn sync_server_time_offset_internal(&self) -> Result<i64, AppError> {
        self.http_ctx.sync_server_time_offset().await
    }

    fn sign_zero_trust_bytes(
        &self,
        method: &str,
        path: &str,
        body_bytes: &[u8],
    ) -> Result<SignedHeadersDto, AppError> {
        self.http_ctx
            .sign_zero_trust_bytes(method, path, body_bytes)
    }

    async fn authenticated_binary_post<Res>(
        &self,
        path: &str,
        content_type: &str,
        body_bytes: Vec<u8>,
    ) -> Result<Res, AppError>
    where
        Res: for<'de> Deserialize<'de>,
    {
        self.http_ctx
            .authenticated_binary_post(path, content_type, body_bytes)
            .await
    }

    fn update_session<F>(&self, updater: F) -> Result<(), AppError>
    where
        F: FnOnce(&mut PersistedSession),
    {
        self.http_ctx.update_session(updater)
    }

    async fn update_session_async<F>(&self, updater: F) -> Result<(), AppError>
    where
        F: FnOnce(&mut PersistedSession),
    {
        self.http_ctx.update_session_async(updater).await
    }

    async fn post_signed<Req, Res>(
        &self,
        path: &str,
        payload: &Req,
        bearer: Option<&str>,
    ) -> Result<SignedApiOutcome<Res>, AppError>
    where
        Req: Serialize,
        Res: for<'de> Deserialize<'de>,
    {
        self.send_signed(reqwest::Method::POST, path, Some(payload), bearer)
            .await
    }

    async fn send_signed<Req, Res>(
        &self,
        method: reqwest::Method,
        path: &str,
        payload: Option<&Req>,
        bearer: Option<&str>,
    ) -> Result<SignedApiOutcome<Res>, AppError>
    where
        Req: Serialize,
        Res: for<'de> Deserialize<'de>,
    {
        self.http_ctx
            .send_signed(method, path, payload, bearer)
            .await
    }

    async fn try_refresh_access_token(&self) -> Result<String, AppError> {
        let current = self.http_ctx.current_bearer_token();
        self.http_ctx
            .try_refresh_access_token(current.as_deref())
            .await
    }

    async fn authenticated_request<Req, Res>(
        &self,
        method: reqwest::Method,
        path: &str,
        payload: Option<&Req>,
    ) -> Result<Res, AppError>
    where
        Req: Serialize,
        Res: for<'de> Deserialize<'de>,
    {
        self.http_ctx
            .authenticated_request(method, path, payload)
            .await
    }

    fn current_disk_cache_key(&self) -> [u8; 32] {
        *self
            .disk_cache_key
            .read()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }

    async fn upload_video_file_internal(
        &self,
        file_path: String,
        thumbnail_bytes: Vec<u8>,
        width: u32,
        height: u32,
        duration_ms: u64,
        progress_listener: Option<&dyn VideoUploadProgressListener>,
    ) -> Result<UploadedVideoRecord, AppError> {
        domain::video_chunker::upload_video_file_chunked(
            &self.http_ctx,
            &self.active_media_cache_dir(),
            &self.current_disk_cache_key(),
            file_path,
            thumbnail_bytes,
            width,
            height,
            duration_ms,
            progress_listener,
        )
        .await
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CloudBackupMessageSource {
    pub id: String,
    pub peer_id: String,
    pub msg_type: String,
    pub plaintext: String,
    pub created_at: String,
}

#[uniffi::export(async_runtime = "tokio")]
impl SoulLinkEngine {
    pub fn get_local_messages_for_cloud_backup(
        &self,
    ) -> Result<Vec<CloudBackupMessageSource>, AppError> {
        let conn = self
            .local_cache
            .conn
            .lock()
            .map_err(|_| AppError::Storage {
                reason: "SQLite mutex poisoned".to_string(),
            })?;
        let mut stmt = conn
            .prepare(
                "SELECT id, target_id, message_type, content, image_media_ids_json, video_url, video_thumbnail_media_id, sent_at, created_at_iso \
                 FROM messages \
                 WHERE conv_type = 'DIRECT' \
                   AND is_recalled = 0 \
                   AND COALESCE(is_undecryptable, 0) = 0 \
                   AND ( \
                       (content IS NOT NULL AND TRIM(content) != '') \
                       OR (image_media_ids_json IS NOT NULL AND TRIM(image_media_ids_json) != '' AND TRIM(image_media_ids_json) != '[]') \
                       OR (video_url IS NOT NULL AND TRIM(video_url) != '') \
                   ) \
                   AND NOT EXISTS ( \
                       SELECT 1 FROM deleted_message_tombstones t WHERE t.message_id = messages.id \
                   ) \
                 ORDER BY COALESCE(NULLIF(created_at_iso, ''), sent_at) ASC, rowid ASC \
                 LIMIT 2000",
            )
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to prepare local backup query: {err}"),
            })?;
        let rows = stmt
            .query_map([], |row| {
                let message_type: String = row.get(2)?;
                let content: String = row.get(3)?;
                let image_media_ids_json: String = row.get(4)?;
                let video_url: Option<String> = row.get(5)?;
                let video_thumbnail_media_id: Option<String> = row.get(6)?;
                let sent_at: String = row.get(7)?;
                let created_at_iso: String = row.get(8)?;
                let created_at = if created_at_iso.trim().is_empty() {
                    sent_at
                } else {
                    created_at_iso
                };
                let plaintext = if !content.trim().is_empty() {
                    content
                } else {
                    let image_urls: Vec<String> =
                        serde_json::from_str(&image_media_ids_json).unwrap_or_default();
                    serde_json::json!({
                        "t": message_type,
                        "c": "",
                        "imgs": image_urls,
                        "vurl": video_url,
                        "vthumb": video_thumbnail_media_id,
                    })
                    .to_string()
                };
                Ok(CloudBackupMessageSource {
                    id: row.get(0)?,
                    peer_id: row.get(1)?,
                    msg_type: message_type,
                    plaintext,
                    created_at,
                })
            })
            .map_err(|err| AppError::Storage {
                reason: format!("Failed to read local messages for backup: {err}"),
            })?;

        let mut out = Vec::new();
        for item in rows.flatten() {
            out.push(item);
        }
        Ok(out)
    }

    pub async fn fetch_cloud_status(&self) -> Result<CloudStatusRecord, AppError> {
        let resp: CloudStatusResponse = self
            .authenticated_request::<(), CloudStatusResponse>(
                reqwest::Method::GET,
                "/api/v1/cloud/status",
                None,
            )
            .await?;
        Ok(CloudStatusRecord {
            enabled: resp.enabled,
            used_bytes: resp.used_bytes,
            quota_bytes: resp.quota_bytes,
            has_chat_key: resp.has_chat_key,
            active_device_id: resp.active_device_id,
            chat_key_salt: resp.chat_key_salt,
            chat_key_verifier: resp.chat_key_verifier,
        })
    }

    pub async fn update_cloud_settings(
        &self,
        cloud_backup_enabled: Option<bool>,
        chat_key_salt: Option<String>,
        chat_key_verifier: Option<String>,
        active_device_id: Option<String>,
    ) -> Result<CloudStatusRecord, AppError> {
        let payload = UpdateCloudSettingsRequest {
            cloud_backup_enabled,
            chat_key_salt,
            chat_key_verifier,
            active_device_id,
        };
        let resp: CloudStatusResponse = self
            .authenticated_request(
                reqwest::Method::POST,
                "/api/v1/cloud/settings",
                Some(&payload),
            )
            .await?;
        Ok(CloudStatusRecord {
            enabled: resp.enabled,
            used_bytes: resp.used_bytes,
            quota_bytes: resp.quota_bytes,
            has_chat_key: resp.has_chat_key,
            active_device_id: resp.active_device_id,
            chat_key_salt: resp.chat_key_salt,
            chat_key_verifier: resp.chat_key_verifier,
        })
    }

    pub async fn sync_cloud_backup_batch(
        &self,
        items: Vec<CloudBackupSyncItemInput>,
    ) -> Result<CloudBackupSyncRecord, AppError> {
        let mapped: Vec<CloudBackupSyncItem> = items
            .into_iter()
            .map(|item| CloudBackupSyncItem {
                message_id: item
                    .message_id
                    .as_deref()
                    .and_then(|s| Uuid::parse_str(s).ok()),
                peer_id: item
                    .peer_id
                    .as_deref()
                    .and_then(|s| Uuid::parse_str(s).ok()),
                msg_type: item.msg_type,
                encrypted_payload: item.encrypted_payload,
                nonce: item.nonce,
                created_at: item.created_at.as_deref().and_then(|s| {
                    chrono::DateTime::parse_from_rfc3339(s)
                        .ok()
                        .map(|dt| dt.with_timezone(&Utc))
                }),
            })
            .collect();
        let payload = CloudBackupSyncRequest { items: mapped };
        let resp: CloudBackupSyncResponse = self
            .authenticated_request(
                reqwest::Method::POST,
                "/api/v1/cloud/backup/sync",
                Some(&payload),
            )
            .await?;
        Ok(CloudBackupSyncRecord {
            synced_count: resp.synced_count as u64,
            used_bytes: resp.used_bytes,
            quota_bytes: resp.quota_bytes,
        })
    }

    pub async fn export_chat_backup(
        &self,
        before: Option<String>,
        limit: Option<i64>,
    ) -> Result<ChatBackupExportRecord, AppError> {
        let mut path = "/api/v1/chat/backup/export".to_string();
        let mut params = Vec::new();
        if let Some(b) = before.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            params.push(format!("before={}", percent_encode_query_value(b)));
        }
        if let Some(l) = limit {
            params.push(format!("limit={l}"));
        }
        if !params.is_empty() {
            path.push('?');
            path.push_str(&params.join("&"));
        }
        let resp: ChatBackupExportResponse = self
            .authenticated_request::<(), ChatBackupExportResponse>(
                reqwest::Method::GET,
                &path,
                None,
            )
            .await?;
        Ok(ChatBackupExportRecord {
            items: resp
                .items
                .into_iter()
                .map(|i| ChatBackupExportItemRecord {
                    id: i.id.to_string(),
                    sender_id: i.sender_id.to_string(),
                    receiver_id: i.receiver_id.to_string(),
                    msg_type: i.msg_type,
                    encrypted_payload: i.encrypted_payload,
                    ciphertext: i.ciphertext,
                    nonce: i.nonce,
                    payload_size_bytes: i.payload_size_bytes,
                    created_at: i.created_at.to_rfc3339(),
                })
                .collect(),
            next_before: resp.next_before.map(|ts| ts.to_rfc3339()),
            has_more: resp.has_more,
        })
    }

    pub async fn reactivate_account(&self) -> Result<ReactivateAccountRecord, AppError> {
        let empty = serde_json::json!({});
        let resp: ReactivateAccountResponse = self
            .authenticated_request(
                reqwest::Method::POST,
                "/api/v1/users/me/reactivate",
                Some(&empty),
            )
            .await?;
        Ok(ReactivateAccountRecord {
            reactivated: resp.reactivated,
            account_status: resp.account_status,
        })
    }
}

pub(crate) fn live_room_dto_to_record(dto: LiveRoomDto) -> LiveRoomRecord {
    LiveRoomRecord {
        id: dto.id.to_string(),
        host_user_id: dto.host_user_id.to_string(),
        host_username: dto.host_username,
        host_display_name: dto.host_display_name,
        host_avatar_url: dto.host_avatar_url,
        host_is_verified_real_user: dto.host_is_verified_real_user,
        title: dto.title,
        viewer_count: dto.viewer_count,
        like_count: dto.like_count,
        started_at: dto.started_at.to_rfc3339(),
        is_active: dto.is_active,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use shared_types::VideoChunkUploadResponse;

    #[test]
    fn http_date_parsing_supports_gmt_and_offset() {
        use crate::network::client::CoreHttpContext;
        let gmt_ts = CoreHttpContext::parse_http_date_unix_secs("Sat, 21 Nov 2026 02:23:16 GMT");
        assert!(gmt_ts.is_some());
        let offset_ts =
            CoreHttpContext::parse_http_date_unix_secs("Sat, 21 Nov 2026 02:23:16 +0000");
        assert_eq!(gmt_ts, offset_ts);
        assert_eq!(
            CoreHttpContext::parse_http_date_unix_secs("not-a-date"),
            None
        );
    }

    #[test]
    fn clock_offset_shifts_signed_timestamp() {
        let temp_dir = std::env::temp_dir().join(format!("sl_core_test_{}", Uuid::new_v4()));
        let engine = SoulLinkEngine::new(
            temp_dir.to_string_lossy().to_string(),
            "https://api.duanlqd.tech".to_string(),
        )
        .expect("engine init");

        engine
            .server_time_offset_secs
            .store(3600, Ordering::Relaxed);
        let signed = engine
            .sign_zero_trust_bytes("POST", "/api/v1/media/video", b"abc")
            .expect("sign");
        let parsed_ts: i64 = signed.timestamp.parse().expect("numeric ts");
        let local_now = Utc::now().timestamp();
        assert!((parsed_ts - (local_now + 3600)).abs() <= 2);

        let _ = fs::remove_dir_all(temp_dir);
    }

    #[test]
    fn parse_api_json_response_handles_http_errors_without_eof_json_error() {
        let url = "https://api.example.com/api/v1/media/video/chunk/123/0";

        let err_empty = parse_api_json_response::<VideoChunkUploadResponse>(
            reqwest::StatusCode::METHOD_NOT_ALLOWED,
            "",
            url,
        )
        .expect_err("405 empty body must return error");
        let err_empty_msg = err_empty.to_string();
        assert!(err_empty_msg.contains("405"), "got: {err_empty_msg}");
        assert!(err_empty_msg.contains(url), "got: {err_empty_msg}");
        assert!(
            !err_empty_msg.contains("EOF while parsing"),
            "unexpected EOF JSON error: {err_empty_msg}"
        );

        let err_text = parse_api_json_response::<VideoChunkUploadResponse>(
            reqwest::StatusCode::METHOD_NOT_ALLOWED,
            "Method Not Allowed",
            url,
        )
        .expect_err("405 text body must return error");
        let err_text_msg = err_text.to_string();
        assert!(err_text_msg.contains("405"), "got: {err_text_msg}");
        assert!(
            err_text_msg.contains("Method Not Allowed"),
            "got: {err_text_msg}"
        );

        let ok_401_json = parse_api_json_response::<VideoChunkUploadResponse>(
            reqwest::StatusCode::UNAUTHORIZED,
            r#"{"success":false,"data":null,"error_code":"ERR_TOKEN_EXPIRED","message":"Expired"}"#,
            url,
        )
        .expect("structured 401 ApiResponse should still parse for token refresh");
        assert_eq!(ok_401_json.error_code.as_deref(), Some("ERR_TOKEN_EXPIRED"));

        let err_200_empty = parse_api_json_response::<VideoChunkUploadResponse>(
            reqwest::StatusCode::OK,
            "   ",
            url,
        )
        .expect_err("200 empty body must return clear error");
        assert!(!err_200_empty.to_string().contains("EOF while parsing"));
    }

    #[tokio::test]
    async fn import_e2ee_key_backup_updates_ram_identity_and_rekeys_media_cache_across_restarts() {
        let dir_backup =
            std::env::temp_dir().join(format!("sl_engine_bkp_src_{}", Uuid::new_v4()));
        let dir_app = std::env::temp_dir().join(format!("sl_engine_app_{}", Uuid::new_v4()));

        let backup_source = IdentityKeyPair::load_or_create(&dir_backup).expect("source");
        let backup_b64 = backup_source.export_key_backup(&dir_backup).expect("export");
        let expected_pub = backup_source.public_key_b64();
        let expected_fp = backup_source.fingerprint();

        // Tiny valid 1x1 PNG image bytes
        let mut png_bytes = std::io::Cursor::new(Vec::new());
        image::DynamicImage::ImageRgba8(image::RgbaImage::from_pixel(
            2,
            2,
            image::Rgba([255, 0, 128, 255]),
        ))
        .write_to(&mut png_bytes, image::ImageFormat::Png)
        .expect("encode png");
        let png_bytes = png_bytes.into_inner();

        {
            let engine = SoulLinkEngine::new(
                dir_app.to_string_lossy().to_string(),
                "https://api.duanlqd.tech".to_string(),
            )
            .expect("engine1");
            assert_ne!(engine.identity.public_key_b64(), expected_pub);

            engine
                .store_encrypted_media("avatar-1".to_string(), png_bytes.clone())
                .await
                .expect("store media before import");

            let imported_pub = engine
                .import_e2ee_key_backup(backup_b64.clone())
                .expect("import backup");
            assert_eq!(imported_pub, expected_pub);
            assert_eq!(engine.identity.public_key_b64(), expected_pub);
            assert_eq!(engine.get_e2ee_key_fingerprint(), expected_fp);

            // Same-session decryption must succeed after key import
            let decoded = engine
                .decrypt_and_downsample_image("avatar-1".to_string(), 64, 64)
                .await
                .expect("same-session decrypt after import");
            assert!(!decoded.is_empty());
        }

        // Simulated restart: open a brand new SoulLinkEngine on the same data_dir
        let restarted = SoulLinkEngine::new(
            dir_app.to_string_lossy().to_string(),
            "https://api.duanlqd.tech".to_string(),
        )
        .expect("engine2");
        assert_eq!(restarted.identity.public_key_b64(), expected_pub);
        assert_eq!(restarted.get_e2ee_key_fingerprint(), expected_fp);
        let decoded_after_restart = restarted
            .decrypt_and_downsample_image("avatar-1".to_string(), 64, 64)
            .await
            .expect("post-restart decrypt after import");
        assert!(!decoded_after_restart.is_empty());

        let _ = fs::remove_dir_all(dir_backup);
        let _ = fs::remove_dir_all(dir_app);
    }

    #[test]
    fn get_media_auth_headers_attaches_bearer_and_hmac_only_for_server_origin() {
        let temp_dir = std::env::temp_dir().join(format!("sl_media_hdr_{}", Uuid::new_v4()));
        let engine = SoulLinkEngine::new(
            temp_dir.to_string_lossy().to_string(),
            "https://api.duanlqd.tech".to_string(),
        )
        .expect("engine init");
        engine
            .http_ctx
            .update_session(|s| {
                s.access_token = Some("jwt-secret-token".to_string());
            })
            .expect("set session");

        let rel = engine
            .get_media_auth_headers("/media/videos/clip.mp4?q=1#frag".to_string())
            .expect("relative path");
        assert_eq!(
            rel.full_url,
            "https://api.duanlqd.tech/media/videos/clip.mp4?q=1"
        );
        assert_eq!(rel.authorization, "Bearer jwt-secret-token");
        assert!(!rel.device_id.is_empty());
        assert!(!rel.timestamp.is_empty());
        assert!(!rel.nonce.is_empty());
        assert!(!rel.signature.is_empty());

        let same_host = engine
            .get_media_auth_headers("https://API.DUANLQD.TECH:443/api/v1/users/me".to_string())
            .expect("same origin with uppercase & explicit port");
        assert_eq!(same_host.authorization, "Bearer jwt-secret-token");
        assert!(!same_host.signature.is_empty());

        for external in [
            "https://cdn.example.com/media/clip.mp4",
            "https://api.duanlqd.tech.evil.com/media/clip.mp4",
            "http://api.duanlqd.tech/media/clip.mp4",
        ] {
            let ext = engine
                .get_media_auth_headers(external.to_string())
                .expect("external url");
            assert_eq!(ext.full_url, external);
            assert!(
                ext.authorization.is_empty(),
                "Bearer leaked for {external}"
            );
            assert!(ext.device_id.is_empty());
            assert!(ext.timestamp.is_empty());
            assert!(ext.nonce.is_empty());
            assert!(ext.signature.is_empty());
        }

        let _ = fs::remove_dir_all(temp_dir);
    }

    #[test]
    fn cloud_backup_query_and_cache_getters_use_real_sqlite_schema() {
        let temp_dir = std::env::temp_dir().join(format!("sl_cache_getters_{}", Uuid::new_v4()));
        let engine = SoulLinkEngine::new(
            temp_dir.to_string_lossy().to_string(),
            "https://api.duanlqd.tech".to_string(),
        )
        .expect("engine init");

        let peer_id = Uuid::new_v4().to_string();
        let msg_1 = MessageRecord {
            id: Uuid::new_v4().to_string(),
            message_type: "TEXT".to_string(),
            sender_id: peer_id.clone(),
            sender_name: "Lan".to_string(),
            content: "Tin nhắn 1".to_string(),
            reply_to_id: None,
            reply_preview: None,
            reply_to_story_json: None,
            image_media_ids: Vec::new(),
            video_url: None,
            video_thumbnail_media_id: None,
            memory_title: None,
            memory_date: None,
            is_mine: false,
            is_liked: false,
            is_recalled: false,
            sent_at: "2026-01-01T10:00:00Z".to_string(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENT".to_string(),
        };
        let msg_recalled = MessageRecord {
            id: Uuid::new_v4().to_string(),
            is_recalled: true,
            content: "Tin nhắn đã bị thu hồi".to_string(),
            sent_at: "2026-01-01T10:01:00Z".to_string(),
            ..msg_1.clone()
        };
        engine
            .local_cache
            .upsert_messages("DIRECT", &peer_id, &[msg_1.clone(), msg_recalled.clone()])
            .expect("upsert direct messages");

        let group_msg = MessageRecord {
            id: Uuid::new_v4().to_string(),
            content: "Tin nhóm".to_string(),
            sent_at: "2026-01-01T10:02:00Z".to_string(),
            ..msg_1.clone()
        };
        engine
            .local_cache
            .upsert_messages("GROUP", &Uuid::new_v4().to_string(), &[group_msg])
            .expect("upsert group message");

        let backup_rows = engine
            .get_local_messages_for_cloud_backup()
            .expect("cloud backup query");
        assert_eq!(backup_rows.len(), 1);
        assert_eq!(backup_rows[0].id, msg_1.id);
        assert_eq!(backup_rows[0].peer_id, peer_id);
        assert_eq!(backup_rows[0].msg_type, "TEXT");
        assert_eq!(backup_rows[0].plaintext, "Tin nhắn 1");
        assert!(!backup_rows[0].created_at.is_empty());

        // Media-only message (empty content + image/video) must be included, while undecryptable is excluded
        let media_only_msg = MessageRecord {
            id: Uuid::new_v4().to_string(),
            message_type: "IMAGE_GROUP".to_string(),
            content: String::new(),
            image_media_ids: vec!["/api/v1/media/files/sample.webp".to_string()],
            sent_at: "2026-01-01T10:03:00Z".to_string(),
            ..msg_1.clone()
        };
        let undecryptable_msg = MessageRecord {
            id: Uuid::new_v4().to_string(),
            content: "locked".to_string(),
            decrypt_error: Some("bad key".to_string()),
            sent_at: "2026-01-01T10:04:00Z".to_string(),
            ..msg_1.clone()
        };
        engine
            .local_cache
            .upsert_messages("DIRECT", &peer_id, &[media_only_msg.clone(), undecryptable_msg])
            .expect("upsert media & undecryptable");
        let backup_rows_2 = engine
            .get_local_messages_for_cloud_backup()
            .expect("cloud backup query 2");
        assert_eq!(backup_rows_2.len(), 2);
        assert!(backup_rows_2.iter().any(|r| r.id == media_only_msg.id));

        let cached_messages = engine.get_cached_messages();
        assert_eq!(cached_messages.len(), 5);

        let mood = MoodRecord {
            user_id: Uuid::new_v4().to_string(),
            emoji: "✨".to_string(),
            status_text: "Yêu đời".to_string(),
            updated_at: chrono::Utc::now().to_rfc3339(),
        };
        engine
            .local_cache
            .upsert_current_mood(&mood)
            .expect("upsert mood");
        let cached_mood = engine.get_current_mood().expect("cached mood");
        assert_eq!(cached_mood.emoji, "✨");
        assert_eq!(cached_mood.status_text, "Yêu đời");

        let future_event = (chrono::Utc::now() + chrono::Duration::days(15)).to_rfc3339();
        let dashboard = CoupleDashboardRecord {
            is_paired: true,
            couple_status: "ACTIVE".to_string(),
            love_days_count: 100,
            partner_id: Some(peer_id),
            partner_name: Some("Lan".to_string()),
            partner_username: Some("lan".to_string()),
            partner_avatar_url: None,
            partner_is_verified: true,
            invite_code: Some("ABCDEF".to_string()),
            married_at: None,
            frozen_days: None,
            marriage_confirmed_by: Vec::new(),
            breakup_requested_at: None,
            breakup_requested_by: None,
            scheduled_delete_at: None,
            reunion_confirmed_by: Vec::new(),
            next_milestone_days: Some(200),
            latest_unlocked_milestone_days: Some(100),
            anniversary_years: None,
            milestones: Vec::new(),
            status_message: None,
            current_mood: Some(mood),
            anniversaries: vec![AnniversaryRecord {
                id: Uuid::new_v4().to_string(),
                couple_id: Uuid::new_v4().to_string(),
                title: "Kỷ niệm".to_string(),
                event_date: future_event,
                is_recurring: false,
                icon: "💖".to_string(),
                days_remaining: 999,
            }],
            memories: vec![JournalMemoryRecord {
                id: Uuid::new_v4().to_string(),
                title: "Chuyến đi Đà Lạt".to_string(),
                note: "Trời lạnh".to_string(),
                memory_date: "14/02/2026".to_string(),
                media_id: "mem-1".to_string(),
                aspect_ratio: 1.0,
                location: "Đà Lạt".to_string(),
                is_favorite: true,
            }],
        };
        engine
            .local_cache
            .upsert_couple_dashboard_record(&dashboard)
            .expect("upsert couple dashboard");

        let anniversaries = engine.get_cached_anniversaries();
        assert_eq!(anniversaries.len(), 1);
        assert_eq!(anniversaries[0].title, "Kỷ niệm");
        assert!((14..=15).contains(&anniversaries[0].days_remaining));

        let memories = engine.get_cached_journal_memories();
        assert_eq!(memories.len(), 1);
        assert_eq!(memories[0].title, "Chuyến đi Đà Lạt");

        let _ = fs::remove_dir_all(temp_dir);
    }

    #[tokio::test]
    async fn decrypt_fetched_media_bytes_supports_peer_and_ephemeral_v1_v2_and_fails_closed() {
        let temp_dir =
            std::env::temp_dir().join(format!("sl_media_decrypt_{}", Uuid::new_v4()));
        let engine = SoulLinkEngine::new(
            temp_dir.to_string_lossy().to_string(),
            "https://api.duanlqd.tech".to_string(),
        )
        .expect("engine init");

        let peer_dir = temp_dir.join("peer");
        let stranger_dir = temp_dir.join("stranger");
        let peer_id = Uuid::new_v4().to_string();
        let peer_keys = IdentityKeyPair::load_or_create(&peer_dir).expect("peer identity");
        let sample_url = "/api/v1/media/files/sample-doc.pdf";
        let plaintext = b"%PDF-1.7 Meyin E2EE media payload".to_vec();

        // Cache peer public key and a DIRECT message referencing the attachment
        engine.local_cache.upsert_friend_public_key(
            &peer_id,
            "peer_user",
            "Peer User",
            &peer_keys.public_key_b64(),
        );
        let msg = MessageRecord {
            id: Uuid::new_v4().to_string(),
            message_type: "TEXT".to_string(),
            sender_id: peer_id.clone(),
            sender_name: "Peer User".to_string(),
            content: format!("[[SOULLINK_FILE]]{{\"type\":\"file\",\"file_url\":\"{sample_url}\"}}"),
            reply_to_id: None,
            reply_preview: None,
            reply_to_story_json: None,
            image_media_ids: Vec::new(),
            video_url: None,
            video_thumbnail_media_id: None,
            memory_title: None,
            memory_date: None,
            is_mine: false,
            is_liked: false,
            is_recalled: false,
            sent_at: "2026-01-01T10:00:00Z".to_string(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENT".to_string(),
        };
        engine
            .local_cache
            .upsert_messages("DIRECT", &peer_id, &[msg])
            .expect("upsert direct message");

        // 1. Peer v2 (SLE2EE3\0) encrypted by peer for engine's public key
        let enc_peer_v2 = peer_keys
            .encrypt_e2ee_bytes(&engine.identity.public_key_b64(), &plaintext)
            .expect("encrypt peer v2");
        assert!(enc_peer_v2.starts_with(domain::crypto::CHAT_FILE_MAGIC_PEER_V2));
        let dec_peer_v2 = engine
            .decrypt_fetched_media_bytes(
                "https://api.duanlqd.tech/api/v1/media/files/sample-doc.pdf?exp=123",
                None,
                enc_peer_v2,
            )
            .await
            .expect("decrypt peer v2");
        assert_eq!(dec_peer_v2, plaintext);

        // 2. Ephemeral v2 (SLE2EE4\0)
        let (enc_eph_v2, eph_sec) =
            IdentityKeyPair::encrypt_ephemeral_e2ee_bytes(&plaintext).expect("encrypt eph v2");
        assert!(enc_eph_v2.starts_with(domain::crypto::CHAT_FILE_MAGIC_EPH_V2));
        let dec_eph_v2 = engine
            .decrypt_fetched_media_bytes(sample_url, Some(&eph_sec), enc_eph_v2.clone())
            .await
            .expect("decrypt eph v2");
        assert_eq!(dec_eph_v2, plaintext);

        // Missing fragment key for ephemeral blob must fail closed
        assert!(
            engine
                .decrypt_fetched_media_bytes(sample_url, None, enc_eph_v2)
                .await
                .is_err()
        );

        // 3. Peer blob from unknown sender key must fail closed (never return raw ciphertext)
        let stranger_keys = IdentityKeyPair::load_or_create(&stranger_dir).expect("stranger identity");
        let enc_stranger = stranger_keys
            .encrypt_e2ee_bytes(&engine.identity.public_key_b64(), &plaintext)
            .expect("encrypt stranger");
        assert!(
            engine
                .decrypt_fetched_media_bytes("/api/v1/media/files/unknown.pdf", None, enc_stranger)
                .await
                .is_err()
        );

        // 4. Plain non-E2EE bytes pass through unchanged
        let plain_json = br#"{"ok":true}"#.to_vec();
        let passthrough = engine
            .decrypt_fetched_media_bytes("/api/v1/calls/ice-servers", None, plain_json.clone())
            .await
            .expect("plain passthrough");
        assert_eq!(passthrough, plain_json);

        let _ = fs::remove_dir_all(temp_dir);
    }
}
