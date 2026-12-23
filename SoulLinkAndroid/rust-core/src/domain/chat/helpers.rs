use shared_types::GroupFeedEntryDto;
use crate::{GroupFeedEntryRecord, MessageRecord};
use super::ChatMessageItem;

pub fn build_message_preview(
    msg_type: &str,
    content: &str,
    video_url: Option<&str>,
    has_images: bool,
) -> String {
    let upper = msg_type.trim().to_uppercase();
    if upper == "VOICE_OPUS" {
        return "🎤 Tin nhắn thoại".to_string();
    }
    if upper == "LOCATION" {
        if let Ok(v) = serde_json::from_str::<serde_json::Value>(content)
            && let Some(addr) = v
                .get("address")
                .and_then(|a| a.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
        {
            return format!("📍 Vị trí: {addr}").chars().take(80).collect();
        }
        return "📍 Vị trí đã chia sẻ".to_string();
    }
    if upper == "PRODUCT_INQUIRY" {
        if let Ok(v) = serde_json::from_str::<serde_json::Value>(content)
            && let Some(title) = v
                .get("title")
                .and_then(|t| t.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
        {
            return format!("🛍️ Hỏi mua: {title}").chars().take(80).collect();
        }
        return "🛍️ Quan tâm sản phẩm".to_string();
    }
    let trimmed = content.trim();
    if !trimmed.is_empty() {
        return trimmed.chars().take(80).collect();
    }
    if upper == "VIDEO" || video_url.is_some_and(|v| !v.trim().is_empty()) {
        "🎬 Video".to_string()
    } else if upper == "IMAGE_GROUP" || upper == "IMAGE" || has_images {
        "📷 Hình ảnh".to_string()
    } else if upper == "MEMORY_CARD" {
        "💝 Kỷ niệm".to_string()
    } else {
        "Tin nhắn mới".to_string()
    }
}

pub fn group_entry_dto_to_record(dto: GroupFeedEntryDto) -> GroupFeedEntryRecord {
    let thumb_media_id = dto.video_url.as_deref().and_then(|url| {
        url.rsplit('/')
            .next()
            .and_then(|fname| fname.strip_suffix(".mp4"))
            .map(|id| format!("vthumb-{id}"))
    });

    GroupFeedEntryRecord {
        id: dto.id.to_string(),
        group_id: dto.group_id.to_string(),
        author_id: dto.author.id.to_string(),
        author_username: dto.author.username,
        author_display_name: dto.author.display_name,
        author_avatar_url: dto.author.avatar_url,
        author_is_verified_real_user: dto.author.is_verified_real_user,
        entry_kind: dto.entry_kind.as_db_str().to_string(),
        content: dto.content,
        image_urls: dto.image_urls,
        video_url: dto.video_url,
        video_thumbnail_url: dto.video_thumbnail_url,
        video_thumbnail_media_id: thumb_media_id,
        reply_to_id: dto.reply_to_id.map(|id| id.to_string()),
        reply_preview: dto.reply_preview,
        is_recalled: dto.is_recalled,
        comments_count: dto.comments_count,
        created_at: dto.created_at.to_rfc3339(),
    }
}

pub fn group_record_to_cache_message(e: &GroupFeedEntryRecord, my_id: &str) -> MessageRecord {
    let msg_type = if e.video_url.is_some() {
        "VIDEO".to_string()
    } else if !e.image_urls.is_empty() {
        "IMAGE_GROUP".to_string()
    } else {
        "TEXT".to_string()
    };
    MessageRecord {
        id: e.id.clone(),
        message_type: msg_type,
        sender_id: e.author_id.clone(),
        sender_name: if e.author_display_name.is_empty() {
            e.author_username.clone()
        } else {
            e.author_display_name.clone()
        },
        content: if e.is_recalled {
            "Tin nhắn đã bị thu hồi".to_string()
        } else {
            e.content.clone()
        },
        reply_to_id: if e.is_recalled {
            None
        } else {
            e.reply_to_id.clone()
        },
        reply_preview: if e.is_recalled {
            None
        } else {
            e.reply_preview.clone()
        },
        reply_to_story_json: None,
        image_media_ids: if e.is_recalled {
            Vec::new()
        } else {
            e.image_urls.clone()
        },
        video_url: if e.is_recalled {
            None
        } else {
            e.video_url.clone()
        },
        video_thumbnail_media_id: if e.is_recalled {
            None
        } else {
            e.video_thumbnail_media_id.clone()
        },
        memory_title: None,
        memory_date: None,
        is_mine: !my_id.is_empty() && e.author_id.eq_ignore_ascii_case(my_id),
        is_liked: false,
        is_recalled: e.is_recalled,
        sent_at: e.created_at.clone(),
        is_encrypted: false,
        decrypt_error: None,
        delivery_status: "SENT".to_string(),
    }
}


pub(super) fn mark_item_recalled(m: &mut ChatMessageItem) {
    m.message_type = "TEXT".to_string();
    m.content = "Tin nhắn đã bị thu hồi".to_string();
    m.reply_to_id = None;
    m.reply_preview = None;
    m.image_media_ids.clear();
    m.video_url = None;
    m.video_thumbnail_media_id = None;
    m.is_recalled = true;
}
