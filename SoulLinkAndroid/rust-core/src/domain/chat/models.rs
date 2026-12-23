use crate::MessageRecord;

pub const LEGACY_E2EE_UNDECRYPTABLE_TEXT: &str =
    "Tin nhắn được mã hóa bằng khóa thiết bị cũ, không thể giải mã trên thiết bị này";

/// Pre-computed chat message item ready for direct rendering in Kotlin Compose / SwiftUI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ChatMessageItem {
    pub id: String,
    pub conversation_type: String,
    pub target_id: String,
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
    pub is_optimistic: bool,
    pub sent_at: String,
    pub is_encrypted: bool,
    pub decrypt_error: Option<String>,
    pub delivery_status: String,
}

/// Authoritative per-conversation thread state computed inside Rust Core and pushed via CoreEvent.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ChatThreadState {
    pub conversation_type: String,
    pub target_id: String,
    pub messages: Vec<ChatMessageItem>,
    pub is_archived: bool,
    pub typing_subtitle: Option<String>,
    pub unread_count: i64,
    pub last_message_preview: Option<String>,
    pub last_message_at: Option<String>,
}

#[derive(Debug, Clone)]
pub struct ResolvedPeerContact {
    pub display_name: String,
    pub public_key_x25519: String,
}

impl ChatMessageItem {
    pub fn from_record(conv_type: &str, target_id: &str, rec: &MessageRecord) -> Self {
        Self {
            id: rec.id.clone(),
            conversation_type: conv_type.trim().to_uppercase(),
            target_id: target_id.trim().to_string(),
            message_type: rec.message_type.clone(),
            sender_id: rec.sender_id.clone(),
            sender_name: rec.sender_name.clone(),
            content: rec.content.clone(),
            reply_to_id: rec.reply_to_id.clone(),
            reply_preview: rec.reply_preview.clone(),
            reply_to_story_json: rec.reply_to_story_json.clone(),
            image_media_ids: rec.image_media_ids.clone(),
            video_url: rec.video_url.clone(),
            video_thumbnail_media_id: rec.video_thumbnail_media_id.clone(),
            memory_title: rec.memory_title.clone(),
            memory_date: rec.memory_date.clone(),
            is_mine: rec.is_mine,
            is_liked: rec.is_liked,
            is_recalled: rec.is_recalled,
            is_optimistic: rec.id.starts_with("local-"),
            sent_at: rec.sent_at.clone(),
            is_encrypted: rec.is_encrypted,
            decrypt_error: rec.decrypt_error.clone(),
            delivery_status: rec.delivery_status.clone(),
        }
    }
}
