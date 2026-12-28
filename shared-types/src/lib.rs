use chrono::{DateTime, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

// ==========================================
// 1. UNIFIED HTTP RESPONSE ENVELOPE
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ApiResponse<T> {
    pub success: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub data: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error_code: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub message: Option<String>,
}

impl<T> ApiResponse<T> {
    pub fn ok(data: T) -> Self {
        Self {
            success: true,
            data: Some(data),
            error_code: None,
            message: None,
        }
    }

    pub fn ok_with_message(data: T, message: impl Into<String>) -> Self {
        Self {
            success: true,
            data: Some(data),
            error_code: None,
            message: Some(message.into()),
        }
    }

    pub fn err(error_code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            success: false,
            data: None,
            error_code: Some(error_code.into()),
            message: Some(message.into()),
        }
    }
}

// ==========================================
// 2. INFRASTRUCTURE HEALTH DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DependencyHealth {
    pub connected: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub latency_ms: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct HealthData {
    pub status: String,
    pub service: String,
    pub version: String,
    pub postgres: DependencyHealth,
    pub redis: DependencyHealth,
    pub timestamp: DateTime<Utc>,
}

// ==========================================
// 3. HARDWARE TELEMETRY & AUTHENTICATION DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeviceTelemetryRequest {
    pub device_id: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_id: Option<String>,
    pub manufacturer: String,
    pub model: String,
    #[serde(default)]
    pub brand: String,
    pub device_code: String,
    #[serde(default)]
    pub board: String,
    #[serde(default)]
    pub hardware: String,
    pub os_version: String,
    pub sdk_int: i32,
    #[serde(default)]
    pub security_patch: String,
    pub total_ram_mb: i64,
    #[serde(default)]
    pub cpu_cores: i32,
    pub cpu_abi: String,
    pub screen_info: String,
    pub is_emulator: bool,
    pub emulator_score: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeviceTelemetryResponse {
    pub recorded: bool,
    pub last_seen_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RegisterRequest {
    #[serde(alias = "login_username")]
    pub username: String,
    pub display_name: String,
    pub password: String,
    pub public_key_x25519: String,
    #[serde(default)]
    pub accepted_terms_version: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub device_id: Option<String>,
    #[serde(default, alias = "device_name", skip_serializing_if = "Option::is_none")]
    pub device_model: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LoginRequest {
    #[serde(alias = "login_username")]
    pub username: String,
    pub password: String,
    pub public_key_x25519: String,
    #[serde(default)]
    pub accepted_terms_version: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub device_id: Option<String>,
    #[serde(default, alias = "device_name", skip_serializing_if = "Option::is_none")]
    pub device_model: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VerifyOwnerRequest {
    #[serde(alias = "login_username")]
    pub username: String,
    pub password: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VerifyOwnerResponse {
    pub verified: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdateHandleRequest {
    pub new_handle: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdateHandleResponse {
    pub handle: String,
    pub handle_updated_at: DateTime<Utc>,
    pub next_available_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct HandleRateLimitErrorData {
    pub handle_updated_at: DateTime<Utc>,
    pub next_available_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UserProfile {
    pub id: Uuid,
    pub username: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub handle: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub handle_updated_at: Option<DateTime<Utc>>,
    pub display_name: String,
    pub public_key_x25519: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_url: Option<String>,
    #[serde(default)]
    pub bio: String,
    #[serde(default)]
    pub mood_status: String,
    #[serde(default)]
    pub nickname_for_partner: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub birthday: Option<NaiveDate>,
    #[serde(default)]
    pub gender: String,
    #[serde(default = "default_theme_color")]
    pub profile_theme: String,
    #[serde(default)]
    pub is_online: bool,
    #[serde(default)]
    pub is_verified_real_user: bool,
    #[serde(default)]
    pub is_private: bool,
    #[serde(default)]
    pub is_live: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_live_room_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub phone_number: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub email: Option<String>,
    pub last_seen_at: DateTime<Utc>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdatePrivacyRequest {
    pub is_private: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdatePrivacyResponse {
    pub is_private: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VerifyCccdRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub qr_payload: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cccd_number: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub birth_year: Option<i32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub full_name: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RevokeCccdRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub qr_payload: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub full_name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cccd_number: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VerifyCccdResponse {
    pub is_verified_real_user: bool,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PublicUserProfileDto {
    pub id: Uuid,
    pub display_name: String,
    pub username: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub handle: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_url: Option<String>,
    #[serde(default)]
    pub bio: String,
    #[serde(default)]
    pub is_verified: bool,
    #[serde(default)]
    pub is_private: bool,
    #[serde(default)]
    pub is_live: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_live_room_id: Option<Uuid>,
    #[serde(default)]
    pub is_online: bool,
    /// `"SELF"` | `"FRIEND"` | `"PARTNER"` | `"PENDING"` | `"NONE"`
    pub relation_status: String,
    /// `"PENDING_SENT"` | `"PENDING_RECEIVED"` khi `relation_status == "PENDING"`
    #[serde(skip_serializing_if = "Option::is_none")]
    pub pending_direction: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub friendship_id: Option<Uuid>,
    #[serde(default)]
    pub posts: Vec<FeedPostDto>,
}

fn default_theme_color() -> String {
    "indigo".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UserMoodDto {
    pub user_id: Uuid,
    pub emoji: String,
    pub status_text: String,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdateMoodRequest {
    pub emoji: String,
    pub status_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FriendMoodStatusDto {
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub emoji: String,
    pub status_text: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub updated_at: Option<DateTime<Utc>>,
    #[serde(default)]
    pub is_couple: bool,
    #[serde(default)]
    pub is_online: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct UpdateProfileRequest {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub display_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bio: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mood_status: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub nickname_for_partner: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub birthday: Option<NaiveDate>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub gender: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub profile_theme: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub public_key_x25519: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub phone_number: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub email: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ChangePasswordRequest {
    pub current_password: String,
    pub new_password: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UserSessionDto {
    pub id: Uuid,
    pub jti: Uuid,
    pub device_id: String,
    pub device_model: String,
    #[serde(default)]
    pub platform: String,
    #[serde(default)]
    pub ip_address: String,
    pub is_current: bool,
    pub created_at: DateTime<Utc>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_active_at: Option<DateTime<Utc>>,
    pub expires_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BlockedUserDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub blocked_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BlockUserRequest {
    pub target_user_id: Uuid,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeleteAccountRequest {
    pub password: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UploadedReportEvidenceResponse {
    pub url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateReportRequest {
    pub reported_user_id: Uuid,
    pub target_type: String,
    pub severity_level: String,
    pub reason: String,
    #[serde(default)]
    pub evidence_urls: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateReportResponse {
    pub report_id: Uuid,
    pub status: String,
    pub flagged: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeviceCheckRequest {
    #[serde(default)]
    pub device_fingerprint: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeviceCheckResponse {
    pub banned: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AuthResponse {
    pub access_token: String,
    pub refresh_token: String,
    pub access_expires_at: DateTime<Utc>,
    pub refresh_expires_at: DateTime<Utc>,
    pub user: UserProfile,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub is_locked_grace_period: Option<bool>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub grace_expires_at: Option<DateTime<Utc>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sensitive_change_locked_until: Option<DateTime<Utc>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RefreshTokenRequest {
    pub refresh_token: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub device_id: Option<String>,
    #[serde(default, alias = "device_name", skip_serializing_if = "Option::is_none")]
    pub device_model: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LogoutRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub refresh_token: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LogoutResponse {
    pub revoked: bool,
}

// ==========================================
// 4. CONTACTS & ENCRYPTED MESSAGE DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UserContactDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    pub public_key_x25519: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub is_online: bool,
    #[serde(default)]
    pub is_verified_real_user: bool,
    pub last_seen_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MessageReactionDto {
    pub user_id: Uuid,
    pub emoji: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub created_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ReactMessageRequest {
    #[serde(default)]
    pub emoji: Option<String>,
    #[serde(default, alias = "reaction")]
    pub reaction_type: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ReactMessageResponse {
    pub message_id: Uuid,
    pub conversation_id: String,
    #[serde(default)]
    pub reactions: Vec<MessageReactionDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UploadedChatFileResponse {
    pub url: String,
    pub file_url: String,
    pub file_name: String,
    pub file_size: u64,
    pub mime_type: String,
    pub message_type: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct EncryptedMessageDto {
    pub id: Uuid,
    pub sender_id: Uuid,
    pub receiver_id: Uuid,
    pub msg_type: MessageType,
    pub ciphertext: String,
    pub nonce: String,
    #[serde(default)]
    pub is_read: bool,
    #[serde(default)]
    pub is_recalled: bool,
    #[serde(default)]
    pub reactions: Vec<MessageReactionDto>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_size: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mime_type: Option<String>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ConversationKind {
    Direct,
    Group,
}

impl ConversationKind {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Direct => "DIRECT",
            Self::Group => "GROUP",
        }
    }

    pub fn from_db_str(raw: &str) -> Option<Self> {
        let trimmed = raw.trim();
        if trimmed.eq_ignore_ascii_case("DIRECT") {
            Some(Self::Direct)
        } else if trimmed.eq_ignore_ascii_case("GROUP") {
            Some(Self::Group)
        } else {
            None
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ConversationArchiveDto {
    pub conversation_type: ConversationKind,
    pub target_id: Uuid,
    pub is_archived: bool,
    pub archived_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SetConversationArchiveRequest {
    pub conversation_type: ConversationKind,
    pub target_id: Uuid,
    pub is_archived: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RecallMessageResponse {
    pub message_id: Uuid,
    pub conversation_type: ConversationKind,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub peer_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub group_id: Option<Uuid>,
    pub is_recalled: bool,
    pub recalled_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ClearConversationMessagesResponse {
    pub conversation_id: String,
    pub conversation_type: ConversationKind,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub target_id: Option<Uuid>,
    pub scope: String, // "self" | "everyone"
    pub cleared_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeletePostResponse {
    pub deleted: bool,
    pub post_id: Uuid,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MessageHistoryResponse {
    pub messages: Vec<EncryptedMessageDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before: Option<DateTime<Utc>>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MarkMessagesReadResponse {
    pub peer_id: Uuid,
    pub marked_count: u64,
    pub read_at: DateTime<Utc>,
}

// ==========================================
// 5. COUPLE MODE (INLOVE) & E2EE MEMORIES DTOs
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CoupleStateKind {
    None,
    Pending,
    Active,
    Married,
    BreakupPending,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CoupleMilestoneDto {
    pub milestone_days: i64,
    pub icon_key: String,
    pub title: String,
    pub emoji: String,
    pub unlocked: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub unlocked_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CoupleInfoDto {
    pub id: Uuid,
    pub invite_code: String,
    pub user_1_id: Uuid,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub user_2_id: Option<Uuid>,
    pub couple_title: String,
    pub anniversary_date: DateTime<Utc>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub love_start_date: Option<DateTime<Utc>>,
    pub status: CoupleStatus,
    pub created_at: DateTime<Utc>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub married_at: Option<DateTime<Utc>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub frozen_days: Option<i32>,
    #[serde(default)]
    pub marriage_confirmed_by: Vec<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub breakup_requested_at: Option<DateTime<Utc>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub breakup_requested_by: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub scheduled_delete_at: Option<DateTime<Utc>>,
    #[serde(default)]
    pub reunion_confirmed_by: Vec<Uuid>,
    #[serde(default)]
    pub total_love_days: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub next_milestone_days: Option<i64>,
    #[serde(default)]
    pub milestones: Vec<CoupleMilestoneDto>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub latest_unlocked_milestone_days: Option<i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub anniversary_years: Option<i32>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CoupleStatusResponse {
    pub state: CoupleStateKind,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub couple: Option<CoupleInfoDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub partner: Option<UserContactDto>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub status_message: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MarryCoupleRequest {
    #[serde(default)]
    pub password: Option<String>,
    #[serde(default)]
    pub pin_verified: bool,
    #[serde(default)]
    pub require_partner_confirm: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BreakupTerminateRequest {
    #[serde(default)]
    pub cancel: bool,
}

pub fn calculate_continuous_love_days(start: DateTime<Utc>, now: DateTime<Utc>) -> i64 {
    (now.date_naive() - start.date_naive()).num_days().max(0)
}

pub fn canonical_milestone_specs(total_days: i64) -> Vec<(i64, String, String, String)> {
    let mut specs: Vec<(i64, String, String, String)> = vec![
        (
            3,
            "spark_seed".to_string(),
            "Mầm Xanh Đầu Tiên".to_string(),
            "🌱".to_string(),
        ),
        (
            10,
            "ten_stars".to_string(),
            "Ngôi Sao Đôi".to_string(),
            "🌟".to_string(),
        ),
        (
            30,
            "first_moon".to_string(),
            "Trăng Tròn Đầu Tiên".to_string(),
            "🌙".to_string(),
        ),
        (
            100,
            "hundred_hearts".to_string(),
            "Bách Nhật Đồng Tâm".to_string(),
            "💯".to_string(),
        ),
        (
            200,
            "two_hundred_wings".to_string(),
            "Đôi Cánh Hòa Nhịp".to_string(),
            "🦋".to_string(),
        ),
        (
            300,
            "three_hundred_flame".to_string(),
            "Ngọn Lửa Vĩnh Cửu".to_string(),
            "🔥".to_string(),
        ),
        (
            365,
            "year_1_crown".to_string(),
            "Kỷ Niệm 1 Năm".to_string(),
            "👑".to_string(),
        ),
        (
            730,
            "year_2_diamond".to_string(),
            "Kim Cương 2 Năm".to_string(),
            "💎".to_string(),
        ),
        (
            1095,
            "year_3_eternity".to_string(),
            "Nhẫn Vĩnh Cửu 3 Năm".to_string(),
            "💍".to_string(),
        ),
    ];

    let max_year = ((total_days.max(0) / 365) + 1).max(3);
    for year in 4..=max_year {
        let days = year * 365;
        specs.push((
            days,
            format!("year_{year}_golden"),
            format!("Kỷ Niệm {year} Năm"),
            "🏆".to_string(),
        ));
    }

    specs
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateCoupleRequest {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub couple_title: Option<String>,
    pub anniversary_date: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct JoinCoupleRequest {
    pub invite_code: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdateCoupleSettingsRequest {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub couple_title: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub anniversary_date: Option<DateTime<Utc>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateCoupleMemoryRequest {
    pub title: String,
    pub encrypted_note: String,
    pub nonce: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub image_url: Option<String>,
    pub memory_date: NaiveDate,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CoupleMemoryDto {
    pub id: Uuid,
    pub couple_id: Uuid,
    pub author_id: Uuid,
    pub title: String,
    pub encrypted_note: String,
    pub nonce: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub image_url: Option<String>,
    pub memory_date: NaiveDate,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CoupleMemoriesResponse {
    pub memories: Vec<CoupleMemoryDto>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub next_before_date: Option<NaiveDate>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before: Option<DateTime<Utc>>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SharedMemoryDto {
    pub id: Uuid,
    pub couple_id: Uuid,
    pub author_id: Uuid,
    pub title: String,
    pub encrypted_content: String,
    #[serde(default)]
    pub nonce: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub image_url: Option<String>,
    pub memory_date: NaiveDate,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateSharedMemoryRequest {
    #[serde(default)]
    pub title: String,
    pub encrypted_content: String,
    #[serde(default)]
    pub nonce: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub image_url: Option<String>,
    pub memory_date: NaiveDate,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SharedMemoriesPage {
    pub memories: Vec<SharedMemoryDto>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub next_before_date: Option<NaiveDate>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before: Option<DateTime<Utc>>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UploadedMediaResponse {
    pub image_url: String,
    pub size_bytes: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UploadedVideoResponse {
    pub video_id: String,
    pub video_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub size_bytes: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoUploadInitRequest {
    pub file_name: String,
    pub total_size: u64,
    pub total_chunks: u32,
    pub mime_type: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub width: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub height: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub duration_ms: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chunk_size: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoUploadInitResponse {
    pub upload_id: String,
    pub chunk_size: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoChunkUploadResponse {
    pub upload_id: String,
    pub chunk_index: u32,
    pub received_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoUploadStatusRequest {
    pub upload_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoUploadStatusResponse {
    pub upload_id: String,
    pub total_size: u64,
    pub total_chunks: u32,
    pub chunk_size: u64,
    pub uploaded_chunks: Vec<u32>,
    pub next_chunk_index: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct VideoUploadCompleteResponse {
    pub url: String,
    pub video_id: String,
    pub video_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    pub width: u32,
    pub height: u32,
    pub duration_ms: u64,
    pub size_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AnniversaryDto {
    pub id: Uuid,
    pub couple_id: Uuid,
    pub title: String,
    pub event_date: DateTime<Utc>,
    pub is_recurring: bool,
    pub icon: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateAnniversaryRequest {
    pub title: String,
    pub event_date: DateTime<Utc>,
    #[serde(default = "default_true")]
    pub is_recurring: bool,
    #[serde(default = "default_heart_icon")]
    pub icon: String,
}

fn default_true() -> bool {
    true
}

fn default_heart_icon() -> String {
    "heart".to_string()
}

fn default_post_media_type() -> String {
    "text".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpdateAnniveDateRequest {
    pub love_start_date: DateTime<Utc>,
}

// ==========================================
// 5B. SOCIAL FEED (FACEBOOK STYLE) DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PostAuthorDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(default)]
    pub is_verified_real_user: bool,
    #[serde(default)]
    pub is_live: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_live_room_id: Option<Uuid>,
}

#[derive(Debug, Default, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ReactionCountsDto {
    #[serde(default)]
    pub like: i64,
    #[serde(default)]
    pub love: i64,
    #[serde(default)]
    pub haha: i64,
    #[serde(default)]
    pub care: i64,
    #[serde(default)]
    pub sad: i64,
    #[serde(default)]
    pub angry: i64,
    #[serde(default)]
    pub rage: i64,
    #[serde(default)]
    pub total: i64,
}

impl ReactionCountsDto {
    pub fn add_type(&mut self, reaction_type: ReactionType, count: i64) {
        match reaction_type {
            ReactionType::Like => self.like += count,
            ReactionType::Love => self.love += count,
            ReactionType::Haha => self.haha += count,
            ReactionType::Care => self.care += count,
            ReactionType::Sad => self.sad += count,
            ReactionType::Angry => self.angry += count,
            ReactionType::Rage => self.rage += count,
        }
        self.total += count;
    }

    pub fn as_map(&self) -> std::collections::HashMap<String, i64> {
        let mut map = std::collections::HashMap::new();
        if self.love > 0 {
            map.insert("heart".to_string(), self.love);
        }
        if self.like > 0 {
            map.insert("like".to_string(), self.like);
        }
        if self.haha > 0 {
            map.insert("haha".to_string(), self.haha);
        }
        if self.care > 0 {
            map.insert("care".to_string(), self.care);
        }
        if self.angry > 0 {
            map.insert("angry".to_string(), self.angry);
        }
        if self.rage > 0 {
            map.insert("rage".to_string(), self.rage);
        }
        if self.sad > 0 {
            map.insert("sad".to_string(), self.sad);
        }
        map
    }
}

fn default_post_kind() -> String {
    "post".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AttachedProductSummaryDto {
    pub id: Uuid,
    pub title: String,
    pub price: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FeedPostDto {
    pub id: Uuid,
    pub author: PostAuthorDto,
    pub content: String,
    #[serde(default)]
    pub image_urls: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_thumbnail_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    #[serde(default = "default_post_media_type")]
    pub media_type: String,
    #[serde(default = "default_post_kind")]
    pub post_kind: String,
    pub visibility: PostVisibility,
    pub reactions: ReactionCountsDto,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub my_reaction: Option<ReactionType>,
    #[serde(default)]
    pub is_bookmarked: bool,
    pub comments_count: i64,
    #[serde(default)]
    pub likes_count: i64,
    #[serde(default)]
    pub is_liked: bool,
    #[serde(default)]
    pub reactions_count: std::collections::HashMap<String, i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_reaction: Option<String>,
    #[serde(default = "default_true")]
    pub allow_download: bool,
    #[serde(
        default,
        alias = "music_track_id",
        skip_serializing_if = "Option::is_none"
    )]
    pub music_id: Option<String>,
    #[serde(default)]
    pub has_music: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub attached_product_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub attached_product: Option<AttachedProductSummaryDto>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FeedPageResponse {
    pub posts: Vec<FeedPostDto>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_ts: Option<DateTime<Utc>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub next_before_id: Option<Uuid>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreatePostRequest {
    pub content: String,
    pub image_urls: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_url: Option<String>,
    #[serde(default, alias = "thumbnail_url", skip_serializing_if = "Option::is_none")]
    pub video_thumbnail_url: Option<String>,
    #[serde(default = "default_post_media_type")]
    pub media_type: String,
    #[serde(default = "default_post_kind")]
    pub post_kind: String,
    pub visibility: PostVisibility,
    #[serde(default = "default_true")]
    pub allow_download: bool,
    #[serde(
        default,
        alias = "music_track_id",
        skip_serializing_if = "Option::is_none"
    )]
    pub music_id: Option<String>,
    #[serde(default)]
    pub has_music: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub attached_product_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ReactPostRequest {
    #[serde(default)]
    pub reaction_type: Option<String>,
    #[serde(default)]
    pub reaction: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ReactPostResponse {
    pub post_id: Uuid,
    pub reactions: ReactionCountsDto,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub my_reaction: Option<ReactionType>,
    #[serde(default)]
    pub likes_count: i64,
    #[serde(default)]
    pub is_liked: bool,
    #[serde(default)]
    pub reactions_count: std::collections::HashMap<String, i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_reaction: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BookmarkPostResponse {
    pub post_id: Uuid,
    pub is_bookmarked: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PostCommentDto {
    pub id: Uuid,
    pub post_id: Uuid,
    pub author: PostAuthorDto,
    pub content: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub parent_id: Option<Uuid>,
    #[serde(default)]
    pub likes_count: i64,
    #[serde(default)]
    pub is_liked: bool,
    #[serde(default)]
    pub reactions_count: std::collections::HashMap<String, i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_reaction: Option<String>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateCommentRequest {
    pub content: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub parent_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ReactCommentResponse {
    pub comment_id: Uuid,
    pub reactions_count: std::collections::HashMap<String, i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_reaction: Option<String>,
    pub likes_count: i64,
    pub is_liked: bool,
}

// ==========================================
// 5C. FRIENDSHIPS & PAIRING DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UserSearchResultDto {
    pub id: Uuid,
    pub username: String,
    pub display_name: String,
    pub public_key_x25519: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub bio: String,
    pub is_online: bool,
    #[serde(default)]
    pub is_verified_real_user: bool,
    #[serde(default)]
    pub is_private: bool,
    #[serde(default)]
    pub is_live: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_live_room_id: Option<Uuid>,
    pub relation_status: String, // "none" | "pending_sent" | "pending_received" | "accepted"
    #[serde(skip_serializing_if = "Option::is_none")]
    pub relation_type: Option<String>, // "friend" | "couple"
    pub mood_emoji: String,
    pub mood_text: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub friendship_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SendFriendRequestInput {
    pub target_user_id: Uuid,
    #[serde(default = "default_friend_relation")]
    pub relation_type: String, // "friend" | "couple"
}

fn default_friend_relation() -> String {
    "friend".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FriendRequestDto {
    pub id: Uuid,
    pub requester_id: Uuid,
    pub addressee_id: Uuid,
    pub status: String,
    pub relation_type: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FriendRequestItemDto {
    pub id: Uuid,
    pub user: UserContactDto,
    pub relation_type: String, // "friend" | "couple"
    pub created_at: DateTime<Utc>,
    #[serde(default)]
    pub bio: String,
    #[serde(default)]
    pub mood_emoji: String,
    #[serde(default)]
    pub mood_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FriendRequestsListDto {
    pub incoming: Vec<FriendRequestItemDto>,
    pub outgoing: Vec<FriendRequestItemDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RespondFriendRequestInput {
    pub request_id: Uuid,
    pub action: String, // "accept" | "reject"
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AcceptFriendRequestInput {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub request_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub requester_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub friend_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RespondFriendRequestResult {
    pub id: Uuid,
    pub status: String, // "accepted" | "rejected"
    pub relation_type: String,
    pub couple_paired: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub couple_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FriendItemDto {
    pub friendship_id: Uuid,
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    pub public_key_x25519: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub bio: String,
    pub relation_type: String, // "friend" | "couple"
    pub is_online: bool,
    #[serde(default)]
    pub is_verified_real_user: bool,
    pub mood_emoji: String,
    pub mood_text: String,
    pub last_seen_at: DateTime<Utc>,
    #[serde(default)]
    pub is_live: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_live_room_id: Option<Uuid>,
    pub since: DateTime<Utc>,
}

// ==========================================
// 5D. LOCATION SHARING & NEARBY FRIENDS DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UpdateLocationRequest {
    pub latitude: f64,
    pub longitude: f64,
    #[serde(default)]
    pub city_district: String,
    pub is_sharing_enabled: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UserLocationDto {
    pub user_id: Uuid,
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    pub is_sharing_enabled: bool,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct FriendLocationDto {
    pub friendship_id: Uuid,
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(default)]
    pub relation_type: String,
    pub is_online: bool,
    #[serde(default)]
    pub is_verified_real_user: bool,
    #[serde(default)]
    pub mood_emoji: String,
    #[serde(default)]
    pub mood_text: String,
    pub latitude: f64,
    pub longitude: f64,
    pub city_district: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_km: Option<f64>,
    pub is_sharing_enabled: bool,
    pub updated_at: DateTime<Utc>,
}

// ==========================================
// 5E. GROUPS (COMMUNITY & PRIVATE) DTOs
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum GroupType {
    Community,
    Private,
    Chat,
}

impl GroupType {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Community => "COMMUNITY",
            Self::Private => "PRIVATE",
            Self::Chat => "CHAT",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        let trimmed = raw.trim();
        if trimmed.eq_ignore_ascii_case("CHAT") {
            Self::Chat
        } else if trimmed.eq_ignore_ascii_case("PRIVATE") {
            Self::Private
        } else {
            Self::Community
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum GroupRole {
    Owner,
    Admin,
    Member,
}

impl GroupRole {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Owner => "OWNER",
            Self::Admin => "ADMIN",
            Self::Member => "MEMBER",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        match raw.trim().to_ascii_uppercase().as_str() {
            "OWNER" => Self::Owner,
            "ADMIN" => Self::Admin,
            _ => Self::Member,
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum GroupEntryKind {
    Post,
    Chat,
}

impl GroupEntryKind {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Post => "POST",
            Self::Chat => "CHAT",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        if raw.trim().eq_ignore_ascii_case("CHAT") {
            Self::Chat
        } else {
            Self::Post
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct GroupSummaryDto {
    pub id: Uuid,
    pub name: String,
    pub description: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub group_type: GroupType,
    pub invite_code: String,
    pub owner_id: Uuid,
    pub members_count: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub my_role: Option<GroupRole>,
    pub is_member: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_message_preview: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_message_at: Option<DateTime<Utc>>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateGroupRequest {
    pub name: String,
    #[serde(default)]
    pub description: String,
    pub group_type: GroupType,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(default)]
    pub member_ids: Vec<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct JoinGroupByInviteRequest {
    pub invite_code: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct InviteGroupMemberRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub target_user_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct GroupMemberDto {
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    #[serde(default)]
    pub is_verified_real_user: bool,
    pub is_online: bool,
    pub role: GroupRole,
    pub joined_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct GroupFeedEntryDto {
    pub id: Uuid,
    pub group_id: Uuid,
    pub author: PostAuthorDto,
    pub entry_kind: GroupEntryKind,
    pub content: String,
    pub image_urls: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_thumbnail_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_size: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mime_type: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_preview: Option<String>,
    #[serde(default)]
    pub is_recalled: bool,
    #[serde(default)]
    pub reactions: Vec<MessageReactionDto>,
    pub comments_count: i64,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateGroupFeedEntryRequest {
    #[serde(default = "default_group_entry_kind")]
    pub entry_kind: GroupEntryKind,
    #[serde(default)]
    pub content: String,
    #[serde(default)]
    pub image_urls: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub video_thumbnail_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_size: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mime_type: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_preview: Option<String>,
}

fn default_group_entry_kind() -> GroupEntryKind {
    GroupEntryKind::Post
}

// ==========================================
// 6. E2EE ENCRYPTED PACKET CONTRACT
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EncryptionAlgorithm {
    Aes256Gcm,
    ChaCha20Poly1305,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct EncryptedPacket {
    /// Base64-encoded AEAD ciphertext (server never receives plaintext).
    pub ciphertext: String,
    /// Per-packet unique AEAD nonce (hex or base64 encoded).
    pub nonce: String,
    /// Optional Base64-encoded X25519 sender/ephemeral public key.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub sender_public_key: Option<String>,
    pub algorithm: EncryptionAlgorithm,
}

// ==========================================
// 7. DOMAIN ENUMS (ALIGNED WITH SQL & API_SPEC)
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MessageType {
    Text,
    Image,
    Video,
    #[serde(alias = "file")]
    File,
    System,
    CallLog,
}

impl MessageType {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Text => "TEXT",
            Self::Image => "IMAGE",
            Self::Video => "VIDEO",
            Self::File => "FILE",
            Self::System => "SYSTEM",
            Self::CallLog => "CALL_LOG",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        match raw.trim().to_ascii_uppercase().as_str() {
            "IMAGE" => Self::Image,
            "VIDEO" => Self::Video,
            "FILE" => Self::File,
            "SYSTEM" => Self::System,
            "CALL_LOG" => Self::CallLog,
            _ => Self::Text,
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, PartialEq, Eq, Hash)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ReactionType {
    Like,
    Love,
    Haha,
    Care,
    Sad,
    Angry,
    Rage,
}

impl<'de> Deserialize<'de> for ReactionType {
    fn deserialize<D>(deserializer: D) -> Result<Self, D::Error>
    where
        D: serde::Deserializer<'de>,
    {
        let raw = String::deserialize(deserializer)?;
        Self::from_wire_or_db(&raw).ok_or_else(|| {
            serde::de::Error::custom(format!("unknown reaction type: {raw}"))
        })
    }
}

impl ReactionType {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Like => "LIKE",
            Self::Love => "LOVE",
            Self::Haha => "HAHA",
            Self::Care => "CARE",
            Self::Sad => "SAD",
            Self::Angry => "ANGRY",
            Self::Rage => "RAGE",
        }
    }

    pub fn to_wire_key(self) -> &'static str {
        match self {
            Self::Love => "heart",
            Self::Like => "like",
            Self::Haha => "haha",
            Self::Care => "care",
            Self::Sad => "sad",
            Self::Angry => "angry",
            Self::Rage => "rage",
        }
    }

    pub fn from_wire_or_db(raw: &str) -> Option<Self> {
        let trimmed = raw.trim();
        match trimmed.to_ascii_uppercase().as_str() {
            "LIKE" => Some(Self::Like),
            "LOVE" | "HEART" => Some(Self::Love),
            "HAHA" => Some(Self::Haha),
            "CARE" => Some(Self::Care),
            "SAD" => Some(Self::Sad),
            "ANGRY" => Some(Self::Angry),
            "RAGE" => Some(Self::Rage),
            _ => None,
        }
    }

    pub fn from_db_str(raw: &str) -> Option<Self> {
        Self::from_wire_or_db(raw)
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PostVisibility {
    Public,
    Friends,
    Couple,
    Private,
}

impl PostVisibility {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Public => "PUBLIC",
            Self::Friends => "FRIENDS",
            Self::Couple => "COUPLE",
            Self::Private => "PRIVATE",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        match raw.trim().to_ascii_uppercase().as_str() {
            "COUPLE" => Self::Couple,
            "FRIENDS" => Self::Friends,
            "PRIVATE" | "ONLY_ME" => Self::Private,
            _ => Self::Public,
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CoupleStatus {
    Pending,
    Active,
    Married,
    BreakupPending,
    Broken,
}

impl CoupleStatus {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Pending => "PENDING",
            Self::Active => "ACTIVE",
            Self::Married => "MARRIED",
            Self::BreakupPending => "BREAKUP_PENDING",
            Self::Broken => "BROKEN",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        match raw {
            "ACTIVE" => Self::Active,
            "MARRIED" => Self::Married,
            "BREAKUP_PENDING" => Self::BreakupPending,
            "BROKEN" => Self::Broken,
            _ => Self::Pending,
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PresenceStatus {
    Online,
    Offline,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PostUpdateAction {
    Created,
    Updated,
    Deleted,
    ReactionChanged,
    CommentAdded,
}

// ==========================================
// 8. WEBSOCKET EVENTS (CLIENT -> SERVER & SERVER -> CLIENT)
// ==========================================

pub fn direct_conversation_id(user_a: Uuid, user_b: Uuid) -> String {
    if user_a <= user_b {
        format!("direct:{user_a}_{user_b}")
    } else {
        format!("direct:{user_b}_{user_a}")
    }
}

pub fn group_conversation_id(group_id: Uuid) -> String {
    format!("group:{group_id}")
}

pub fn conversation_redis_channel(conversation_id: &str) -> String {
    format!("conversation:{}", conversation_id.trim())
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(
    tag = "action",
    content = "payload",
    rename_all = "SCREAMING_SNAKE_CASE"
)]
pub enum WsClientMessage {
    JoinConversation {
        conversation_id: String,
    },
    SendMessage {
        to_user_id: Uuid,
        msg_type: MessageType,
        ciphertext: String,
        nonce: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_url: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_name: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_size: Option<u64>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        mime_type: Option<String>,
    },
    ReactMessage {
        message_id: Uuid,
        #[serde(default)]
        emoji: Option<String>,
    },
    MessageDelivered {
        message_id: Uuid,
        sender_id: Uuid,
    },
    MarkRead {
        peer_id: Uuid,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        message_id: Option<Uuid>,
    },
    SendGroupMessage {
        group_id: Uuid,
        #[serde(default)]
        content: String,
        #[serde(default)]
        image_urls: Vec<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        video_url: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        video_thumbnail_url: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_url: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_name: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_size: Option<u64>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        mime_type: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        reply_to_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        reply_preview: Option<String>,
    },
    Typing {
        to_user_id: Uuid,
        is_typing: bool,
    },
    GroupTyping {
        group_id: Uuid,
        is_typing: bool,
    },
    UpdateMood {
        emoji: String,
        status_text: String,
    },
    CallInvite {
        target_user_id: Uuid,
        call_id: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        caller_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        caller_name: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        caller_avatar: Option<String>,
        is_video: bool,
        sdp_offer: String,
    },
    CallAnswer {
        target_user_id: Uuid,
        call_id: String,
        sdp_answer: String,
    },
    CallIceCandidate {
        target_user_id: Uuid,
        call_id: String,
        candidate: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    },
    CallIceRestart {
        target_user_id: Uuid,
        call_id: String,
        sdp_offer: String,
    },
    CallReject {
        target_user_id: Uuid,
        call_id: String,
        #[serde(default)]
        duration_sec: u64,
    },
    CallEnd {
        target_user_id: Uuid,
        call_id: String,
        #[serde(default)]
        duration_sec: u64,
    },
    CallBusy {
        target_user_id: Uuid,
        call_id: String,
        #[serde(default)]
        duration_sec: u64,
    },
    LiveJoin {
        room_id: Uuid,
    },
    LiveLeave {
        room_id: Uuid,
    },
    LiveChat {
        room_id: Uuid,
        text: String,
    },
    LiveHeart {
        room_id: Uuid,
    },
    LiveOffer {
        room_id: Uuid,
        target_user_id: Uuid,
        sdp: String,
    },
    LiveAnswer {
        room_id: Uuid,
        target_user_id: Uuid,
        sdp: String,
    },
    LiveIceCandidate {
        room_id: Uuid,
        target_user_id: Uuid,
        candidate: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    },
    Heartbeat,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(
    tag = "event",
    content = "payload",
    rename_all = "SCREAMING_SNAKE_CASE"
)]
pub enum WsEvent {
    NewMessage {
        id: Uuid,
        sender_id: Uuid,
        receiver_id: Uuid,
        msg_type: MessageType,
        packet: EncryptedPacket,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_url: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_name: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        file_size: Option<u64>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        mime_type: Option<String>,
        created_at: DateTime<Utc>,
    },
    Typing {
        sender_id: Uuid,
        receiver_id: Uuid,
        is_typing: bool,
    },
    PresenceUpdate {
        user_id: Uuid,
        status: PresenceStatus,
        last_seen_at: DateTime<Utc>,
    },
    CouplePaired {
        couple_id: Uuid,
        user_1_id: Uuid,
        user_2_id: Uuid,
        anniversary_date: DateTime<Utc>,
        status: CoupleStatus,
    },
    CoupleUpdated {
        couple_id: Uuid,
        couple_title: String,
        anniversary_date: DateTime<Utc>,
    },
    CoupleBroken {
        couple_id: Uuid,
        broken_by: Uuid,
        broken_at: DateTime<Utc>,
    },
    CoupleLifecycleUpdated {
        couple_id: Uuid,
        actor_id: Uuid,
        status: CoupleStatus,
        total_love_days: i64,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        message: Option<String>,
        updated_at: DateTime<Utc>,
    },
    PostUpdated {
        post_id: Uuid,
        author_id: Uuid,
        action: PostUpdateAction,
        updated_at: DateTime<Utc>,
    },
    MessagesRead {
        reader_id: Uuid,
        peer_id: Uuid,
        read_at: DateTime<Utc>,
    },
    MessageDelivered {
        message_id: Uuid,
        conversation_id: String,
        sender_id: Uuid,
        receiver_id: Uuid,
        delivered_at: DateTime<Utc>,
    },
    MessageRead {
        conversation_id: String,
        reader_id: Uuid,
        peer_id: Uuid,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        message_id: Option<Uuid>,
        read_at: DateTime<Utc>,
    },
    MoodUpdated {
        user_id: Uuid,
        emoji: String,
        status_text: String,
        updated_at: DateTime<Utc>,
    },
    FriendRequestReceived {
        request_id: Uuid,
        requester: UserContactDto,
        relation_type: String,
        created_at: DateTime<Utc>,
    },
    FriendRequestAccepted {
        friendship_id: Uuid,
        friend: UserContactDto,
        relation_type: String,
        accepted_at: DateTime<Utc>,
    },
    FriendLocationUpdated {
        user_id: Uuid,
        #[serde(skip_serializing_if = "Option::is_none")]
        latitude: Option<f64>,
        #[serde(skip_serializing_if = "Option::is_none")]
        longitude: Option<f64>,
        city_district: String,
        is_sharing_enabled: bool,
        updated_at: DateTime<Utc>,
    },
    NewGroupMessage {
        entry: GroupFeedEntryDto,
    },
    GroupTyping {
        group_id: Uuid,
        sender_id: Uuid,
        sender_name: String,
        is_typing: bool,
    },
    GroupCreatedOrUpdated {
        group: GroupSummaryDto,
    },
    MessageRecalled {
        message_id: Uuid,
        conversation_type: ConversationKind,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        peer_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        group_id: Option<Uuid>,
        sender_id: Uuid,
        recalled_at: DateTime<Utc>,
    },
    MessageReactionUpdated {
        conversation_id: String,
        message_id: Uuid,
        reactions: Vec<MessageReactionDto>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        actor_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        emoji: Option<String>,
        updated_at: DateTime<Utc>,
    },
    ConversationCleared {
        conversation_id: String,
        conversation_type: ConversationKind,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        peer_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        group_id: Option<Uuid>,
        cleared_by: Uuid,
        scope: String,
        cleared_at: DateTime<Utc>,
    },
    NotificationReceived {
        notification: NotificationItemDto,
    },
    SystemNotificationReceived {
        notification: SystemNotificationDto,
    },
    CallInvite {
        call_id: String,
        caller_id: Uuid,
        caller_name: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        caller_avatar: Option<String>,
        is_video: bool,
        sdp_offer: String,
    },
    CallAnswer {
        call_id: String,
        responder_id: Uuid,
        sdp_answer: String,
    },
    CallIceCandidate {
        call_id: String,
        sender_id: Uuid,
        candidate: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    },
    CallIceRestart {
        call_id: String,
        sender_id: Uuid,
        sdp_offer: String,
    },
    CallReject {
        call_id: String,
        sender_id: Uuid,
        #[serde(default)]
        duration_sec: u64,
    },
    CallEnd {
        call_id: String,
        sender_id: Uuid,
        #[serde(default)]
        duration_sec: u64,
    },
    CallBusy {
        call_id: String,
        sender_id: Uuid,
        #[serde(default)]
        duration_sec: u64,
    },
    SessionKickedNewDevice {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        target_device_id: Option<String>,
        new_device_id: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        new_device_model: Option<String>,
        kicked_at: DateTime<Utc>,
        reason: String,
    },
    LiveRoomUpdated {
        room_id: Uuid,
        viewer_count: i32,
        like_count: i64,
        is_active: bool,
    },
    LiveChatMessage {
        room_id: Uuid,
        sender_id: Uuid,
        sender_name: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        sender_avatar: Option<String>,
        text: String,
        created_at: DateTime<Utc>,
    },
    LiveHeartBurst {
        room_id: Uuid,
        sender_id: Uuid,
        like_count: i64,
    },
    LiveViewerJoined {
        room_id: Uuid,
        viewer_id: Uuid,
    },
    LiveOffer {
        room_id: Uuid,
        from_user_id: Uuid,
        sdp: String,
    },
    LiveAnswer {
        room_id: Uuid,
        from_user_id: Uuid,
        sdp: String,
    },
    LiveIceCandidate {
        room_id: Uuid,
        from_user_id: Uuid,
        candidate: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    },
    LiveRoomStarted {
        room: LiveRoomDto,
    },
    LiveRoomEnded {
        room_id: Uuid,
        host_user_id: Uuid,
    },
}

// ==========================================
// 5G. NOTIFICATIONS (STRICT PRIVACY ALLOWLIST)
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum NotificationKind {
    PostLike,
    PostComment,
    FriendRequest,
    CoupleRequest,
    Mention,
    PostModeration,
    AccountModeration,
}

impl NotificationKind {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::PostLike => "POST_LIKE",
            Self::PostComment => "POST_COMMENT",
            Self::FriendRequest => "FRIEND_REQUEST",
            Self::CoupleRequest => "COUPLE_REQUEST",
            Self::Mention => "MENTION",
            Self::PostModeration => "POST_MODERATION",
            Self::AccountModeration => "ACCOUNT_MODERATION",
        }
    }

    pub fn from_db_str(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_uppercase().as_str() {
            "POST_LIKE" => Some(Self::PostLike),
            "POST_COMMENT" => Some(Self::PostComment),
            "FRIEND_REQUEST" => Some(Self::FriendRequest),
            "COUPLE_REQUEST" => Some(Self::CoupleRequest),
            "MENTION" => Some(Self::Mention),
            "POST_MODERATION" => Some(Self::PostModeration),
            "ACCOUNT_MODERATION" => Some(Self::AccountModeration),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct NotificationItemDto {
    pub id: Uuid,
    pub notification_type: NotificationKind,
    pub actor: PostAuthorDto,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub post_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub comment_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reference_id: Option<Uuid>,
    #[serde(default)]
    pub preview_text: String,
    pub is_read: bool,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct NotificationsFeedResponse {
    pub notifications: Vec<NotificationItemDto>,
    pub unread_notifications_count: i64,
    pub unread_messages_count: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MarkNotificationsReadRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notification_id: Option<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MarkNotificationsReadResponse {
    pub marked_count: i64,
    pub unread_notifications_count: i64,
}

// ==========================================
// 5F. STORY & STORY ARCHIVE (24H AUTO-ARCHIVE) DTOs
// ==========================================

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum StoryMediaType {
    Photo,
    Video,
}

impl StoryMediaType {
    pub fn as_db_str(self) -> &'static str {
        match self {
            Self::Photo => "PHOTO",
            Self::Video => "VIDEO",
        }
    }

    pub fn from_db_str(raw: &str) -> Self {
        if raw.trim().eq_ignore_ascii_case("VIDEO") {
            Self::Video
        } else {
            Self::Photo
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct StoryDto {
    pub id: Uuid,
    pub author: PostAuthorDto,
    pub media_type: StoryMediaType,
    pub media_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub caption_color_argb: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub music_track_id: Option<String>,
    #[serde(default)]
    pub is_archived: bool,
    #[serde(default)]
    pub is_viewed: bool,
    #[serde(default)]
    pub is_expired: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_reaction: Option<String>,
    #[serde(default)]
    pub total_reactions: i64,
    pub created_at: DateTime<Utc>,
    pub expires_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct StoryAuthorBucketDto {
    pub author: PostAuthorDto,
    pub is_mine: bool,
    pub has_unviewed: bool,
    pub stories: Vec<StoryDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CreateStoryRequest {
    pub media_type: StoryMediaType,
    pub media_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub caption: String,
    #[serde(default = "default_story_caption_color")]
    pub caption_color_argb: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub music_track_id: Option<String>,
}

fn default_story_caption_color() -> i64 {
    -1 // 0xFFFFFFFF (trắng tinh)
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct StoryArchiveResponse {
    pub stories: Vec<StoryDto>,
    pub total_count: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MusicTrackDto {
    pub id: String,
    pub title: String,
    pub duration_sec: u32,
    pub stream_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MusicLibraryTrackDto {
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub artist: Option<String>,
    pub duration_ms: u64,
    pub size_bytes: u64,
    pub stream_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub artwork_url: Option<String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn friend_request_ws_events_serialization_roundtrip() {
        let req_id = Uuid::new_v4();
        let user_id = Uuid::new_v4();
        let event = WsEvent::FriendRequestReceived {
            request_id: req_id,
            requester: UserContactDto {
                id: user_id,
                username: "alice".to_string(),
                display_name: "Alice Wonderland".to_string(),
                public_key_x25519: "x25519key".to_string(),
                avatar_url: None,
                is_online: true,
                is_verified_real_user: false,
                last_seen_at: Utc::now(),
            },
            relation_type: "couple".to_string(),
            created_at: Utc::now(),
        };

        let json = serde_json::to_string(&event).expect("serialize event");
        assert!(json.contains("FRIEND_REQUEST_RECEIVED"));
        assert!(json.contains("couple"));

        let deserialized: WsEvent = serde_json::from_str(&json).expect("deserialize event");
        match deserialized {
            WsEvent::FriendRequestReceived {
                request_id,
                relation_type,
                ..
            } => {
                assert_eq!(request_id, req_id);
                assert_eq!(relation_type, "couple");
            }
            _ => panic!("unexpected event variant"),
        }
    }

    #[test]
    fn friend_location_ws_event_serialization_roundtrip() {
        let user_id = Uuid::new_v4();
        let event = WsEvent::FriendLocationUpdated {
            user_id,
            latitude: Some(10.7769),
            longitude: Some(106.7009),
            city_district: "Quận 1, TP.HCM".to_string(),
            is_sharing_enabled: true,
            updated_at: Utc::now(),
        };

        let json = serde_json::to_string(&event).expect("serialize location event");
        assert!(json.contains("FRIEND_LOCATION_UPDATED"));
        assert!(json.contains("Quận 1, TP.HCM"));

        let decoded: WsEvent = serde_json::from_str(&json).expect("deserialize location event");
        match decoded {
            WsEvent::FriendLocationUpdated {
                user_id: uid,
                city_district,
                is_sharing_enabled,
                ..
            } => {
                assert_eq!(uid, user_id);
                assert_eq!(city_district, "Quận 1, TP.HCM");
                assert!(is_sharing_enabled);
            }
            _ => panic!("unexpected event variant"),
        }
    }

    #[test]
    fn feed_post_dto_serializes_created_at_iso8601_utc() {
        let ts = DateTime::parse_from_rfc3339("2026-11-23T00:56:00Z")
            .expect("valid timestamp")
            .with_timezone(&Utc);
        let post = FeedPostDto {
            id: Uuid::new_v4(),
            author: PostAuthorDto {
                id: Uuid::new_v4(),
                username: "minh".to_string(),
                display_name: "Minh".to_string(),
                avatar_url: None,
                is_verified_real_user: false,
                is_live: false,
                active_live_room_id: None,
            },
            content: "Hello SoulLink".to_string(),
            image_urls: vec![],
            video_url: None,
            video_thumbnail_url: None,
            thumbnail_url: None,
            media_type: "text".to_string(),
            post_kind: "post".to_string(),
            visibility: PostVisibility::Couple,
            reactions: ReactionCountsDto::default(),
            my_reaction: None,
            is_bookmarked: false,
            comments_count: 0,
            likes_count: 0,
            is_liked: false,
            reactions_count: std::collections::HashMap::new(),
            user_reaction: None,
            allow_download: true,
            music_id: None,
            has_music: false,
            attached_product_id: None,
            attached_product: None,
            created_at: ts,
        };
        let json = serde_json::to_string(&post).expect("serialize post");
        assert!(json.contains("\"created_at\":\"2026-11-23T00:56:00Z\""));
        assert!(json.contains("\"visibility\":\"COUPLE\""));
        assert!(json.contains("\"allow_download\":true"));

        let req_minimal: CreatePostRequest =
            serde_json::from_str(r#"{"content":"Hi","image_urls":[],"visibility":"PUBLIC"}"#)
                .expect("deserialize legacy CreatePostRequest");
        assert!(req_minimal.allow_download);
        assert!(!req_minimal.has_music);
        assert!(req_minimal.music_id.is_none());
    }

    #[test]
    fn realtime_chat_events_and_conversation_id_roundtrip() {
        let u1 = Uuid::new_v4();
        let u2 = Uuid::new_v4();
        assert_eq!(
            direct_conversation_id(u1, u2),
            direct_conversation_id(u2, u1)
        );

        let msg_id = Uuid::new_v4();
        let conv_id = direct_conversation_id(u1, u2);
        let delivered = WsEvent::MessageDelivered {
            message_id: msg_id,
            conversation_id: conv_id.clone(),
            sender_id: u1,
            receiver_id: u2,
            delivered_at: Utc::now(),
        };
        let delivered_json = serde_json::to_string(&delivered).expect("serialize delivered");
        assert!(delivered_json.contains("\"event\":\"MESSAGE_DELIVERED\""));

        let read = WsEvent::MessageRead {
            conversation_id: conv_id,
            reader_id: u2,
            peer_id: u1,
            message_id: Some(msg_id),
            read_at: Utc::now(),
        };
        let read_json = serde_json::to_string(&read).expect("serialize read");
        assert!(read_json.contains("\"event\":\"MESSAGE_READ\""));
    }

    #[test]
    fn public_user_profile_dto_roundtrip() {
        let dto = PublicUserProfileDto {
            id: Uuid::new_v4(),
            display_name: "Minh Anh".to_string(),
            username: "minhanh".to_string(),
            handle: Some("minhanh_1a2b".to_string()),
            avatar_url: Some("/uploads/avatar.webp".to_string()),
            cover_url: Some("/uploads/cover.webp".to_string()),
            bio: "Yêu công nghệ".to_string(),
            is_verified: true,
            is_private: false,
            is_live: false,
            active_live_room_id: None,
            is_online: true,
            relation_status: "FRIEND".to_string(),
            pending_direction: None,
            friendship_id: Some(Uuid::new_v4()),
            posts: Vec::new(),
        };
        let serialized = serde_json::to_string(&dto).expect("serialize public profile");
        assert!(serialized.contains("\"relation_status\":\"FRIEND\""));
        assert!(serialized.contains("\"is_verified\":true"));
        let decoded: PublicUserProfileDto =
            serde_json::from_str(&serialized).expect("deserialize public profile");
        assert_eq!(decoded, dto);
    }

    #[test]
    fn conversation_cleared_event_and_response_roundtrip() {
        let u1 = Uuid::new_v4();
        let u2 = Uuid::new_v4();
        let conv_id = direct_conversation_id(u1, u2);
        let event = WsEvent::ConversationCleared {
            conversation_id: conv_id.clone(),
            conversation_type: ConversationKind::Direct,
            peer_id: Some(u2),
            group_id: None,
            cleared_by: u1,
            scope: "everyone".to_string(),
            cleared_at: Utc::now(),
        };
        let json = serde_json::to_string(&event).expect("serialize conversation_cleared");
        assert!(json.contains("\"event\":\"CONVERSATION_CLEARED\""));
        assert!(json.contains("\"scope\":\"everyone\""));

        let resp = ClearConversationMessagesResponse {
            conversation_id: conv_id,
            conversation_type: ConversationKind::Direct,
            target_id: Some(u2),
            scope: "self".to_string(),
            cleared_at: Utc::now(),
        };
        let resp_json = serde_json::to_string(&resp).expect("serialize clear response");
        assert!(resp_json.contains("\"scope\":\"self\""));
    }
}

// ==========================================
// BIOMETRIC AUTHENTICATION (ECDSA P-256) DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricRegisterRequest {
    pub device_id: String,
    pub device_name: String,
    pub public_key_spki: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricRegisterResponse {
    pub registered: bool,
    pub device_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricDeleteResponse {
    pub deleted: bool,
    pub device_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricChallengeResponse {
    pub challenge_id: Uuid,
    pub challenge: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricLoginRequest {
    pub username: String,
    pub device_id: String,
    pub challenge_id: Uuid,
    pub signature: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub public_key_x25519: Option<String>,
    #[serde(default, alias = "device_name", skip_serializing_if = "Option::is_none")]
    pub device_model: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricResetPasswordRequest {
    pub username: String,
    pub device_id: String,
    pub challenge_id: Uuid,
    pub signature: String,
    pub new_password: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct BiometricResetPasswordResponse {
    pub updated: bool,
    pub message: String,
}

// ==========================================
// 11. CLOUD BACKUP & LIFECYCLE DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CloudStatusResponse {
    pub enabled: bool,
    pub used_bytes: i64,
    pub quota_bytes: i64,
    pub has_chat_key: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active_device_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chat_key_salt: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chat_key_verifier: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct UpdateCloudSettingsRequest {
    #[serde(default)]
    pub cloud_backup_enabled: Option<bool>,
    #[serde(default)]
    pub chat_key_salt: Option<String>,
    #[serde(default)]
    pub chat_key_verifier: Option<String>,
    #[serde(default)]
    pub active_device_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CloudBackupSyncItem {
    #[serde(default)]
    pub message_id: Option<Uuid>,
    #[serde(default)]
    pub peer_id: Option<Uuid>,
    #[serde(default)]
    pub msg_type: Option<String>,
    pub encrypted_payload: String,
    #[serde(default)]
    pub nonce: Option<String>,
    #[serde(default)]
    pub created_at: Option<DateTime<Utc>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CloudBackupSyncRequest {
    pub items: Vec<CloudBackupSyncItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CloudBackupSyncResponse {
    pub synced_count: usize,
    pub used_bytes: i64,
    pub quota_bytes: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ChatBackupExportItem {
    pub id: Uuid,
    pub sender_id: Uuid,
    pub receiver_id: Uuid,
    pub msg_type: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub encrypted_payload: Option<String>,
    pub ciphertext: String,
    pub nonce: String,
    pub payload_size_bytes: i64,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ChatBackupExportResponse {
    pub items: Vec<ChatBackupExportItem>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub next_before: Option<DateTime<Utc>>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AckDeliveredRequest {
    pub message_ids: Vec<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AckDeliveredResponse {
    pub acknowledged_count: u64,
    pub deleted_from_server_count: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ReactivateAccountResponse {
    pub reactivated: bool,
    pub account_status: String,
}

// ==========================================
// 11. APP VERSION POLICY & FORCE UPDATE DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AppVersionPolicyResponse {
    pub latest_version_code: i32,
    pub min_supported_version_code: i32,
    pub update_url: String,
    pub force_update_message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct AppVersionOutdatedResponse {
    pub error: String,
    pub message: String,
    pub min_supported_version_code: i32,
    pub latest_version_code: i32,
    pub update_url: String,
}

// ==========================================
// 12. DEVICE ACCOUNTS LIMIT DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DeviceAccountDto {
    pub device_id: String,
    pub user_id: Uuid,
    pub username: String,
    pub display_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub avatar_url: Option<String>,
    pub last_login_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct RemoveDeviceAccountRequest {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_id: Option<Uuid>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub password: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RemoveDeviceAccountResponse {
    pub removed: bool,
    pub device_id: String,
    pub user_id: Uuid,
}

// ==========================================
// 13. STORY REPLY METADATA (E2EE / BACKWARD COMPAT)
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct StoryReplyMetadata {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_media_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_media_type: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_caption: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_thumbnail_url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_to_story_expires_at_ms: Option<i64>,
}

// ==========================================
// 14. ZERO-KNOWLEDGE E2EE KEY BACKUP DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct KeyBackupPayloadDto {
    pub ciphertext: String,
    pub nonce: String,
    pub salt: String,
    #[serde(default = "default_key_backup_version")]
    pub version: u32,
}

fn default_key_backup_version() -> u32 {
    1
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct KeyBackupAttemptRequest {
    pub success: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct KeyBackupAttemptResponse {
    pub failed_attempts: i32,
    pub max_attempts: i32,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub locked_until: Option<DateTime<Utc>>,
}

// ==========================================
// 15. SYSTEM SECURITY NOTIFICATIONS DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct SystemNotificationDto {
    pub id: Uuid,
    pub user_id: Uuid,
    pub category: String,
    pub title: String,
    pub body: String,
    #[serde(default)]
    pub metadata: String,
    pub is_read: bool,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct SystemNotificationsListResponse {
    pub notifications: Vec<SystemNotificationDto>,
    pub unread_count: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct MarkSystemNotificationsReadRequest {
    #[serde(default)]
    pub notification_ids: Vec<Uuid>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MarkSystemNotificationsReadResponse {
    pub marked_count: u64,
    pub unread_count: i64,
}

// ==========================================
// 16. LIVE STREAMING ROOMS DTOs
// ==========================================

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LiveRoomDto {
    pub id: Uuid,
    pub host_user_id: Uuid,
    pub host_username: String,
    pub host_display_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub host_avatar_url: Option<String>,
    #[serde(default)]
    pub host_is_verified_real_user: bool,
    pub title: String,
    #[serde(default)]
    pub viewer_count: i32,
    #[serde(default)]
    pub like_count: i64,
    pub started_at: DateTime<Utc>,
    #[serde(default)]
    pub is_active: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct StartLiveRoomRequest {
    pub title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LiveRoomsListResponse {
    pub rooms: Vec<LiveRoomDto>,
}
