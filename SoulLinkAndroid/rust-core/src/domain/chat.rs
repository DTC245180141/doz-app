use std::{
    collections::{HashMap, HashSet},
    path::{Path, PathBuf},
    sync::{
        Arc, RwLock,
        atomic::{AtomicI64, Ordering},
    },
};

use chrono::Utc;
use obfstr::obfstr;
use shared_types::{
    ConversationArchiveDto, ConversationKind, CreateGroupFeedEntryRequest, GroupEntryKind,
    GroupFeedEntryDto, MarkMessagesReadResponse, MessageHistoryResponse, MessageType,
    RecallMessageResponse, SetConversationArchiveRequest, StoryReplyMetadata, UserContactDto,
    WsClientMessage,
};
use uuid::Uuid;

pub const LEGACY_E2EE_UNDECRYPTABLE_TEXT: &str =
    "Tin nhắn được mã hóa bằng khóa thiết bị cũ, không thể giải mã trên thiết bị này";

use crate::{
    ArchivedConversationRecord, GroupFeedEntryRecord, MessageRecord,
    domain::crypto::{DirectE2eeEnvelope, IdentityKeyPair, is_valid_x25519_public_key_b64},
    error::{AppError, CoreDiagnosticError, DiagnosticScope},
    events::{CoreEvent, CoreEventBus},
    network::client::CoreHttpContext,
    storage::{LocalCacheDb, messages_repo::RawCiphertextMeta},
};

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

const MAX_CACHED_THREADS_IN_RAM: usize = 32;
const MAX_MESSAGES_PER_THREAD_IN_RAM: usize = 200;

/// Self-contained E2EE Chat & Message Lifecycle engine inside Rust Core.
/// Owns encryption/decryption, SQLite WAL persistence, optimistic reconciliation,
/// archive state, recall state, and CoreEvent pushing.
pub struct ChatDomainService {
    identity: Arc<IdentityKeyPair>,
    http_ctx: Arc<CoreHttpContext>,
    local_cache: LocalCacheDb,
    event_bus: Arc<CoreEventBus>,
    chat_media_dir: RwLock<PathBuf>,
    threads: RwLock<HashMap<String, Vec<ChatMessageItem>>>,
    thread_lru: RwLock<std::collections::VecDeque<String>>,
    typing: RwLock<HashMap<String, Option<String>>>,
    verified_peer_keys: RwLock<HashSet<String>>,
    unread_messages_count: AtomicI64,
}

impl ChatDomainService {
    pub fn new(
        identity: Arc<IdentityKeyPair>,
        http_ctx: Arc<CoreHttpContext>,
        local_cache: LocalCacheDb,
        event_bus: Arc<CoreEventBus>,
    ) -> Self {
        let default_chat_media_dir = http_ctx
            .session_file_path
            .parent()
            .filter(|p| !p.as_os_str().is_empty())
            .unwrap_or_else(|| Path::new("."))
            .join("chat_media");
        Self {
            identity,
            http_ctx,
            local_cache,
            event_bus,
            chat_media_dir: RwLock::new(default_chat_media_dir),
            threads: RwLock::new(HashMap::new()),
            thread_lru: RwLock::new(std::collections::VecDeque::new()),
            typing: RwLock::new(HashMap::new()),
            verified_peer_keys: RwLock::new(HashSet::new()),
            unread_messages_count: AtomicI64::new(0),
        }
    }

    pub fn set_chat_media_dir(&self, dir: PathBuf) {
        if let Ok(mut guard) = self.chat_media_dir.write() {
            *guard = dir;
        }
    }

    pub fn current_chat_media_dir(&self) -> PathBuf {
        self.chat_media_dir
            .read()
            .map(|g| g.clone())
            .unwrap_or_else(|e| e.into_inner().clone())
    }

    pub fn set_unread_messages_count(&self, count: i64) {
        self.unread_messages_count
            .store(count.max(0), Ordering::Relaxed);
    }

    pub fn unread_messages_count(&self) -> i64 {
        self.unread_messages_count.load(Ordering::Relaxed)
    }

    pub fn reset_on_logout(&self) {
        if let Ok(mut guard) = self.threads.write() {
            guard.clear();
        }
        if let Ok(mut guard) = self.typing.write() {
            guard.clear();
        }
        if let Ok(mut guard) = self.verified_peer_keys.write() {
            guard.clear();
        }
        let dir = self.current_chat_media_dir();
        if dir.is_dir() {
            let _ = std::fs::remove_dir_all(&dir);
        }
        self.unread_messages_count.store(0, Ordering::Relaxed);
    }

    pub fn clear_threads_cache(&self) {
        if let Ok(mut guard) = self.threads.write() {
            guard.clear();
        }
    }

    /// Re-decrypts all cached SQLite messages currently marked `is_undecryptable = 1` using the
    /// active identity + key ring, clears `threads` RAM cache, and emits updated thread states.
    pub fn redecrypt_undecryptable_messages(&self) -> usize {
        let rows = match self.local_cache.list_undecryptable_messages() {
            Ok(list) => list,
            Err(err) => {
                tracing::warn!(error = %err, "Failed to list undecryptable messages for re-decryption");
                return 0;
            }
        };

        let mut recovered = 0usize;
        let mut affected_threads: HashSet<(String, String)> = HashSet::new();

        for row in rows {
            let msg_type = match row.message_type.trim().to_ascii_uppercase().as_str() {
                "IMAGE" | "IMAGE_GROUP" => MessageType::Image,
                "VIDEO" => MessageType::Video,
                "SYSTEM_NOTICE" | "SYSTEM" => MessageType::System,
                "CALL_LOG" => MessageType::CallLog,
                "FILE" => MessageType::File,
                _ => MessageType::Text,
            };

            let mut candidate_keys: Vec<String> = Vec::new();
            if let Some(ref raw_pk) = row.raw_sender_pub_key {
                let clean = raw_pk.trim();
                if is_valid_x25519_public_key_b64(clean) {
                    candidate_keys.push(clean.to_string());
                }
            }
            if let Some((_, cached_pk)) = self.local_cache.get_friend_contact(&row.target_id) {
                let clean = cached_pk.trim();
                if is_valid_x25519_public_key_b64(clean) && !candidate_keys.iter().any(|k| k == clean)
                {
                    candidate_keys.push(clean.to_string());
                }
            }

            for peer_pk in candidate_keys {
                let mut decoded = self.decode_direct_message_record(
                    row.id.clone(),
                    row.sender_id.clone(),
                    row.sender_name.clone(),
                    msg_type,
                    &row.raw_ciphertext,
                    &row.raw_nonce,
                    &peer_pk,
                    row.is_mine,
                    false,
                    row.sent_at.clone(),
                );
                if decoded.decrypt_error.is_none() {
                    decoded.delivery_status = row.delivery_status.clone();
                    if self.local_cache.mark_message_redecrypted(&decoded).is_ok() {
                        recovered += 1;
                        affected_threads.insert((row.conv_type.clone(), row.target_id.clone()));
                    }
                    break;
                }
            }
        }

        self.clear_threads_cache();
        for (conv_type, target_id) in affected_threads {
            self.emit_thread_state(&conv_type, &target_id);
        }
        recovered
    }

    pub fn encrypt_message(
        &self,
        peer_public_key_b64: &str,
        plaintext: &str,
    ) -> Result<crate::EncryptedPayloadDto, AppError> {
        self.identity
            .encrypt_e2ee_text(peer_public_key_b64, plaintext)
    }

    pub fn decrypt_message(
        &self,
        peer_public_key_b64: &str,
        ciphertext_b64: &str,
        nonce_b64: &str,
    ) -> Result<String, AppError> {
        self.identity
            .decrypt_e2ee_text(peer_public_key_b64, ciphertext_b64, nonce_b64)
    }

    /// Fetches the peer's latest profile & X25519 public key directly from the server
    /// and updates the local SQLite `cached_friends` table when valid.
    pub async fn fetch_and_cache_peer_contact(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let path = format!("{}/{}", obfstr!("/api/v1/users"), peer_id.trim());
        let contact: UserContactDto = self
            .http_ctx
            .authenticated_request_scoped::<(), UserContactDto>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;
        let clean_pk = contact.public_key_x25519.trim().to_string();
        if is_valid_x25519_public_key_b64(&clean_pk) {
            self.local_cache.upsert_friend_public_key(
                &contact.id.to_string(),
                &contact.username,
                &contact.display_name,
                &clean_pk,
            );
            if let Ok(mut guard) = self.verified_peer_keys.write() {
                guard.insert(contact.id.to_string().to_lowercase());
            }
        }
        Ok(ResolvedPeerContact {
            display_name: contact.display_name,
            public_key_x25519: clean_pk,
        })
    }

    async fn resolve_peer_contact_with_source(
        &self,
        peer_id: &str,
    ) -> Result<(ResolvedPeerContact, bool), AppError> {
        if let Some((display_name, pk)) = self.local_cache.get_friend_contact(peer_id)
            && is_valid_x25519_public_key_b64(&pk)
        {
            return Ok((
                ResolvedPeerContact {
                    display_name,
                    public_key_x25519: pk,
                },
                true,
            ));
        }
        let fresh = self.fetch_and_cache_peer_contact(peer_id).await?;
        Ok((fresh, false))
    }

    pub async fn resolve_peer_contact(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let (contact, _) = self.resolve_peer_contact_with_source(peer_id).await?;
        Ok(contact)
    }

    /// Resolves the peer's X25519 public key before encrypting a new outgoing message.
    /// Ensures at least one fresh server check per session so key rotations/reinstalls on the
    /// peer's side never keep encrypting with a stale SQLite cached key.
    async fn resolve_peer_contact_for_send(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let already_verified = self
            .verified_peer_keys
            .read()
            .ok()
            .is_some_and(|g| g.contains(&peer_id.trim().to_lowercase()));
        if !already_verified {
            match self.fetch_and_cache_peer_contact(peer_id).await {
                Ok(fresh) if is_valid_x25519_public_key_b64(&fresh.public_key_x25519) => {
                    return Ok(fresh);
                }
                Ok(fresh) => {
                    tracing::warn!(
                        peer_id = %peer_id,
                        "Fetched peer contact has invalid/empty public_key_x25519; falling back to cache"
                    );
                    if let Some((display_name, pk)) = self.local_cache.get_friend_contact(peer_id)
                        && is_valid_x25519_public_key_b64(&pk)
                    {
                        return Ok(ResolvedPeerContact {
                            display_name,
                            public_key_x25519: pk,
                        });
                    }
                    return Ok(fresh);
                }
                Err(err) => {
                    tracing::warn!(
                        peer_id = %peer_id,
                        error = %err,
                        "Failed to refresh peer public key before send; falling back to local cache"
                    );
                }
            }
        }
        self.resolve_peer_contact(peer_id).await
    }

    #[allow(clippy::too_many_arguments)]
    pub fn decode_direct_message_record(
        &self,
        id: String,
        sender_id: String,
        sender_name: String,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        peer_public_key_b64: &str,
        is_mine: bool,
        is_recalled: bool,
        sent_at: String,
    ) -> MessageRecord {
        self.decode_direct_message_record_with_cid(
            id,
            sender_id,
            sender_name,
            msg_type,
            ciphertext,
            nonce,
            peer_public_key_b64,
            is_mine,
            is_recalled,
            sent_at,
        )
        .0
    }

    #[allow(clippy::too_many_arguments)]
    fn decode_direct_message_record_with_cid(
        &self,
        id: String,
        sender_id: String,
        sender_name: String,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        peer_public_key_b64: &str,
        is_mine: bool,
        is_recalled: bool,
        sent_at: String,
    ) -> (MessageRecord, Option<String>) {
        if is_recalled {
            return (
                MessageRecord {
                    id,
                    message_type: "TEXT".to_string(),
                    sender_id,
                    sender_name,
                    content: "Tin nhắn đã bị thu hồi".to_string(),
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids: Vec::new(),
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: true,
                    sent_at,
                    is_encrypted: true,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        if matches!(msg_type, MessageType::CallLog)
            || (matches!(msg_type, MessageType::System) && nonce == "CALL_LOG")
        {
            return (
                MessageRecord {
                    id,
                    message_type: "CALL_LOG".to_string(),
                    sender_id,
                    sender_name,
                    content: ciphertext.to_string(),
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids: Vec::new(),
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: false,
                    sent_at,
                    is_encrypted: false,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        let (decrypted, decrypt_err_msg) = if !peer_public_key_b64.trim().is_empty() {
            match self.decrypt_message(peer_public_key_b64, ciphertext, nonce) {
                Ok(plain) => (Some(plain), None),
                Err(err) => (
                    None,
                    Some(format!(
                        "{err} tại rust-core::domain::chat::decrypt_message"
                    )),
                ),
            }
        } else {
            (
                None,
                Some(
                    "Thiếu public_key_x25519 của đối phương tại rust-core::domain::chat::decode_direct_message_record"
                        .to_string(),
                ),
            )
        };

        let fallback_type = match msg_type {
            MessageType::Image => "IMAGE_GROUP",
            MessageType::Video => "VIDEO",
            MessageType::System => "SYSTEM_NOTICE",
            MessageType::CallLog => "CALL_LOG",
            MessageType::Text => "TEXT",
            MessageType::File => "FILE",
        };

        if let Some(plain) = decrypted {
            let chat_media_dir = self.current_chat_media_dir();
            if let Ok(env) = serde_json::from_str::<DirectE2eeEnvelope>(&plain) {
                let mut resolved_type = if env.t.trim().is_empty() {
                    fallback_type.to_string()
                } else {
                    env.t
                };
                let thumb_id = env.vthumb.or_else(|| {
                    env.vurl.as_deref().and_then(|url| {
                        url.rsplit('/')
                            .next()
                            .and_then(|fname| fname.strip_suffix(".mp4"))
                            .map(|vid| format!("vthumb-{vid}"))
                    })
                });
                let reply_to_story_json = env
                    .story_reply
                    .as_ref()
                    .and_then(|sr| serde_json::to_string(sr).ok());
                let client_msg_id = env
                    .cid
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());

                let img_count = env.imgs.len();
                let mut image_media_ids: Vec<String> = Vec::with_capacity(img_count);
                for (idx, raw_img) in env.imgs.into_iter().enumerate() {
                    let suffix = if img_count > 1 { Some(idx) } else { None };
                    match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                        &chat_media_dir,
                        &id,
                        suffix,
                        &raw_img,
                    ) {
                        Ok(Some(file_uri)) => image_media_ids.push(file_uri),
                        Ok(None) => image_media_ids.push(raw_img),
                        Err(err) => {
                            tracing::warn!(msg_id = %id, error = %err, "Failed to materialize inline chat image data URI");
                        }
                    }
                }

                let content = match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                    &chat_media_dir,
                    &id,
                    if image_media_ids.is_empty() {
                        None
                    } else {
                        Some(image_media_ids.len())
                    },
                    &env.c,
                ) {
                    Ok(Some(file_uri)) => {
                        image_media_ids.push(file_uri);
                        if resolved_type == "TEXT" {
                            resolved_type = "IMAGE_GROUP".to_string();
                        }
                        String::new()
                    }
                    Ok(None) => env.c,
                    Err(err) => {
                        tracing::warn!(msg_id = %id, error = %err, "Failed to materialize inline envelope content image data URI");
                        String::new()
                    }
                };

                return (
                    MessageRecord {
                        id,
                        message_type: resolved_type,
                        sender_id,
                        sender_name,
                        content,
                        reply_to_id: env.rid,
                        reply_preview: env.rp,
                        reply_to_story_json,
                        image_media_ids,
                        video_url: env.vurl,
                        video_thumbnail_media_id: thumb_id,
                        memory_title: None,
                        memory_date: None,
                        is_mine,
                        is_liked: false,
                        is_recalled: false,
                        sent_at,
                        is_encrypted: true,
                        decrypt_error: None,
                        delivery_status: "SENT".to_string(),
                    },
                    client_msg_id,
                );
            }

            let mut resolved_type = fallback_type.to_string();
            let mut image_media_ids = Vec::new();
            let content = match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                &chat_media_dir,
                &id,
                None,
                &plain,
            ) {
                Ok(Some(file_uri)) => {
                    resolved_type = "IMAGE_GROUP".to_string();
                    image_media_ids.push(file_uri);
                    String::new()
                }
                Ok(None) => plain,
                Err(err) => {
                    tracing::warn!(msg_id = %id, error = %err, "Failed to decode legacy MessageType::Image data URI");
                    String::new()
                }
            };

            return (
                MessageRecord {
                    id,
                    message_type: resolved_type,
                    sender_id,
                    sender_name,
                    content,
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids,
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: false,
                    sent_at,
                    is_encrypted: true,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        (
            MessageRecord {
                id,
                message_type: fallback_type.to_string(),
                sender_id,
                sender_name,
                content: LEGACY_E2EE_UNDECRYPTABLE_TEXT.to_string(),
                reply_to_id: None,
                reply_preview: None,
                reply_to_story_json: None,
                image_media_ids: Vec::new(),
                video_url: None,
                video_thumbnail_media_id: None,
                memory_title: None,
                memory_date: None,
                is_mine,
                is_liked: false,
                is_recalled: false,
                sent_at,
                is_encrypted: true,
                decrypt_error: decrypt_err_msg,
                delivery_status: "SENT".to_string(),
            },
            None,
        )
    }

    pub fn get_thread_state(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<ChatThreadState, AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let existing = self.threads.read().ok().and_then(|g| g.get(&key).cloned());

        let messages = match existing {
            Some(list) if !list.is_empty() => list,
            _ => {
                let cached = self
                    .local_cache
                    .get_cached_messages_for_conversation(&norm_type, &norm_target)?;
                let mapped: Vec<ChatMessageItem> = cached
                    .iter()
                    .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
                    .collect();
                if let Ok(mut guard) = self.threads.write() {
                    guard.insert(key.clone(), mapped.clone());
                }
                mapped
            }
        };

        Ok(self.compose_thread_state(&norm_type, &norm_target, messages))
    }

    fn compose_thread_state(
        &self,
        conv_type: &str,
        target_id: &str,
        messages: Vec<ChatMessageItem>,
    ) -> ChatThreadState {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        let is_archived = self
            .local_cache
            .is_conversation_archived(&norm_type, &norm_target)
            .unwrap_or(false);
        let typing_subtitle = self
            .typing
            .read()
            .ok()
            .and_then(|g| g.get(&key).cloned())
            .flatten();
        let (stored_preview, stored_at) = self
            .local_cache
            .get_conversation_preview(&norm_type, &norm_target)
            .unwrap_or((None, None));
        let last_message_preview = stored_preview.or_else(|| {
            messages.first().map(|m| {
                if m.is_recalled {
                    "Tin nhắn đã bị thu hồi".to_string()
                } else {
                    build_message_preview(
                        &m.message_type,
                        &m.content,
                        m.video_url.as_deref(),
                        !m.image_media_ids.is_empty(),
                    )
                }
            })
        });
        let last_message_at = stored_at.or_else(|| messages.first().map(|m| m.sent_at.clone()));

        ChatThreadState {
            conversation_type: norm_type,
            target_id: norm_target,
            messages,
            is_archived,
            typing_subtitle,
            unread_count: self.unread_messages_count(),
            last_message_preview,
            last_message_at,
        }
    }

    fn emit_thread_state(&self, conv_type: &str, target_id: &str) {
        if let Ok(thread) = self.get_thread_state(conv_type, target_id) {
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    fn replace_thread_items(&self, conv_type: &str, target_id: &str, items: Vec<ChatMessageItem>) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        if let Ok(mut guard) = self.threads.write() {
            guard.insert(key, items.clone());
        }
        let thread = self.compose_thread_state(&norm_type, &norm_target, items);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
    }

    /// Loads authoritative direct message history, decrypts inside Rust, persists to SQLite WAL,
    /// pushes ChatThreadUpdated + E2EE diagnostic if any message failed decryption.
    pub async fn fetch_direct_messages(
        &self,
        peer_id: &str,
    ) -> Result<Vec<MessageRecord>, AppError> {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let peer_str = parsed_peer.to_string();
        let my_id = self.http_ctx.current_user_id();
        let (mut peer_contact, from_cache) =
            self.resolve_peer_contact_with_source(&peer_str).await?;
        let _ = self.local_cache.upsert_conversation_meta(
            "DIRECT",
            &peer_str,
            &peer_contact.display_name,
            "",
            None,
            None,
            None,
        );

        let path = format!("{}/{parsed_peer}?limit=60", obfstr!("/api/v1/messages"));
        let resp: MessageHistoryResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), MessageHistoryResponse>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;

        let mut records = Vec::with_capacity(resp.messages.len());
        let mut used_peer_keys = Vec::with_capacity(resp.messages.len());
        for dto in &resp.messages {
            let is_mine = dto.sender_id.to_string().eq_ignore_ascii_case(&my_id);
            let sender_name = if is_mine {
                "Bạn".to_string()
            } else {
                peer_contact.display_name.clone()
            };
            let msg_id_str = dto.id.to_string();
            let mut record = self.decode_direct_message_record(
                msg_id_str,
                dto.sender_id.to_string(),
                sender_name,
                dto.msg_type,
                &dto.ciphertext,
                &dto.nonce,
                &peer_contact.public_key_x25519,
                is_mine,
                dto.is_recalled,
                dto.created_at.to_rfc3339(),
            );
            record.delivery_status = if dto.is_read {
                "READ".to_string()
            } else {
                "SENT".to_string()
            };
            records.push(record);
            used_peer_keys.push(peer_contact.public_key_x25519.clone());
        }

        // If any message failed decryption against a cached public key, the peer may have
        // rotated/restored their E2EE key: fetch the latest key from the server once and
        // re-decode only the failed messages (preserving older messages encrypted under the old key).
        if from_cache
            && records.iter().any(|r| r.decrypt_error.is_some())
            && let Ok(fresh_contact) = self.fetch_and_cache_peer_contact(&peer_str).await
            && is_valid_x25519_public_key_b64(&fresh_contact.public_key_x25519)
            && fresh_contact.public_key_x25519 != peer_contact.public_key_x25519
        {
            for (idx, dto) in resp.messages.iter().enumerate() {
                if records[idx].decrypt_error.is_none() {
                    continue;
                }
                let is_mine = dto.sender_id.to_string().eq_ignore_ascii_case(&my_id);
                let sender_name = if is_mine {
                    "Bạn".to_string()
                } else {
                    fresh_contact.display_name.clone()
                };
                let mut retried = self.decode_direct_message_record(
                    dto.id.to_string(),
                    dto.sender_id.to_string(),
                    sender_name,
                    dto.msg_type,
                    &dto.ciphertext,
                    &dto.nonce,
                    &fresh_contact.public_key_x25519,
                    is_mine,
                    dto.is_recalled,
                    dto.created_at.to_rfc3339(),
                );
                if retried.decrypt_error.is_none() {
                    retried.delivery_status = records[idx].delivery_status.clone();
                    records[idx] = retried;
                    used_peer_keys[idx] = fresh_contact.public_key_x25519.clone();
                }
            }
            peer_contact = fresh_contact;
            let _ = self.local_cache.upsert_conversation_meta(
                "DIRECT",
                &peer_str,
                &peer_contact.display_name,
                "",
                None,
                None,
                None,
            );
        }

        let first_decrypt_err = records.iter().find_map(|r| r.decrypt_error.clone());
        let failed_count = records.iter().filter(|r| r.decrypt_error.is_some()).count();
        let total_count = records.len();

        let upsert_items: Vec<(MessageRecord, Option<RawCiphertextMeta>)> = records
            .iter()
            .zip(resp.messages.iter().zip(used_peer_keys.iter()))
            .map(|(rec, (dto, pk))| {
                let meta = (!dto.is_recalled && !dto.ciphertext.trim().is_empty()).then(|| {
                    RawCiphertextMeta {
                        raw_ciphertext: Some(dto.ciphertext.clone()),
                        raw_nonce: Some(dto.nonce.clone()),
                        raw_sender_pub_key: (!pk.trim().is_empty()).then(|| pk.clone()),
                    }
                });
                (rec.clone(), meta)
            })
            .collect();

        let visible = self
            .local_cache
            .upsert_messages_with_raw("DIRECT", &peer_str, &upsert_items)
            .unwrap_or(records);

        if let Some(latest) = visible.first() {
            let preview = if latest.is_recalled {
                "Tin nhắn đã bị thu hồi".to_string()
            } else {
                build_message_preview(
                    &latest.message_type,
                    &latest.content,
                    latest.video_url.as_deref(),
                    !latest.image_media_ids.is_empty(),
                )
            };
            let _ = self.local_cache.update_conversation_preview(
                "DIRECT",
                &peer_str,
                &preview,
                Some(&latest.sent_at),
            );
        }

        if let Some(derr) = first_decrypt_err {
            let my_pk_prefix: String = self.identity.public_key_b64().chars().take(10).collect();
            let peer_pk_prefix: String = peer_contact.public_key_x25519.chars().take(10).collect();
            tracing::warn!(
                peer_id = %peer_str,
                failed_count,
                total_count,
                from_cache,
                my_pk_prefix = %my_pk_prefix,
                peer_pk_prefix = %peer_pk_prefix,
                error = %derr,
                "E2EE direct message history decryption failed (suppressed diagnostic dialog; rendered inline locked bubble)"
            );
        }
        self.event_bus.clear_diagnostic(DiagnosticScope::ChatDirect);

        let items: Vec<ChatMessageItem> = visible
            .iter()
            .map(|m| ChatMessageItem::from_record("DIRECT", &peer_str, m))
            .collect();
        self.replace_thread_items("DIRECT", &peer_str, items);
        Ok(visible)
    }

    pub async fn fetch_group_feed(
        &self,
        group_id: &str,
    ) -> Result<Vec<GroupFeedEntryRecord>, AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let group_str = parsed.to_string();
        let path = format!("{}/{parsed}/feed", obfstr!("/api/v1/groups"));
        let items: Vec<GroupFeedEntryDto> = self
            .http_ctx
            .authenticated_request_scoped::<(), Vec<GroupFeedEntryDto>>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatGroup),
            )
            .await?;
        let records: Vec<GroupFeedEntryRecord> =
            items.into_iter().map(group_entry_dto_to_record).collect();
        let my_id = self.http_ctx.current_user_id();
        let cache_msgs: Vec<MessageRecord> = records
            .iter()
            .filter(|e| e.entry_kind.eq_ignore_ascii_case("CHAT"))
            .map(|e| group_record_to_cache_message(e, &my_id))
            .collect();
        let visible_cache = self
            .local_cache
            .upsert_messages("GROUP", &group_str, &cache_msgs)
            .unwrap_or(cache_msgs);
        let visible_ids: HashSet<String> = visible_cache.iter().map(|m| m.id.clone()).collect();

        let thread_items: Vec<ChatMessageItem> = visible_cache
            .iter()
            .map(|m| ChatMessageItem::from_record("GROUP", &group_str, m))
            .collect();
        self.replace_thread_items("GROUP", &group_str, thread_items);

        Ok(records
            .into_iter()
            .filter(|r| !r.entry_kind.eq_ignore_ascii_case("CHAT") || visible_ids.contains(&r.id))
            .collect())
    }

    /// Encrypts a direct message inside Rust, records an optimistic local item in the thread store,
    /// pushes ChatThreadUpdated, and dispatches the encrypted frame over WebSocket.
    #[allow(clippy::too_many_arguments)]
    pub async fn send_direct_message<F, Fut>(
        &self,
        peer_id: &str,
        message_type: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_media_id: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
        send_ws_frame: F,
    ) -> Result<MessageRecord, AppError>
    where
        F: FnOnce(WsClientMessage) -> Fut,
        Fut: std::future::Future<Output = Result<(), AppError>>,
    {
        self.send_direct_message_with_story(
            peer_id,
            message_type,
            content,
            image_urls,
            video_url,
            video_thumbnail_media_id,
            reply_to_id,
            reply_preview,
            None,
            send_ws_frame,
        )
        .await
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_direct_message_with_story<F, Fut>(
        &self,
        peer_id: &str,
        message_type: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_media_id: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
        story_reply: Option<StoryReplyMetadata>,
        send_ws_frame: F,
    ) -> Result<MessageRecord, AppError>
    where
        F: FnOnce(WsClientMessage) -> Fut,
        Fut: std::future::Future<Output = Result<(), AppError>>,
    {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let peer_str = parsed_peer.to_string();
        let my_id = self.http_ctx.current_user_id();
        let my_name = self
            .http_ctx
            .current_display_name()
            .unwrap_or_else(|| "Bạn".to_string());

        if peer_str.eq_ignore_ascii_case(&my_id) {
            return Err(AppError::InvalidInput {
                reason: "Không thể tự nhắn tin cho chính mình".to_string(),
            });
        }

        let peer_contact = self.resolve_peer_contact_for_send(&peer_str).await?;
        let norm_msg_type = message_type.trim().to_uppercase();
        let wire_msg_type = match norm_msg_type.as_str() {
            "IMAGE" | "IMAGE_GROUP" => MessageType::Image,
            "VIDEO" => MessageType::Video,
            _ => MessageType::Text,
        };

        let reply_to_story_json = story_reply
            .as_ref()
            .and_then(|sr| serde_json::to_string(sr).ok());

        let client_msg_id = format!("local-{}", Uuid::new_v4());
        let envelope = DirectE2eeEnvelope {
            v: 1,
            t: norm_msg_type.clone(),
            c: content.clone(),
            imgs: image_urls.clone(),
            vurl: video_url.clone(),
            vthumb: video_thumbnail_media_id.clone(),
            rid: reply_to_id.clone(),
            rp: reply_preview.clone(),
            story_reply,
            cid: Some(client_msg_id.clone()),
        };
        let plaintext_json =
            serde_json::to_string(&envelope).map_err(|err| AppError::InvalidInput {
                reason: err.to_string(),
            })?;
        let encrypted = match self.encrypt_message(&peer_contact.public_key_x25519, &plaintext_json)
        {
            Ok(enc) => enc,
            Err(err) => {
                self.event_bus
                    .raise_diagnostic(CoreDiagnosticError::from_app_error(
                        DiagnosticScope::ChatDirect,
                        "rust-core::domain::chat::encrypt_message",
                        &err,
                    ));
                return Err(err);
            }
        };

        let outbox_id = format!("dm:{peer_str}:{}", encrypted.nonce_b64.trim());
        let ws_msg = WsClientMessage::SendMessage {
            to_user_id: parsed_peer,
            msg_type: wire_msg_type,
            ciphertext: encrypted.ciphertext_b64,
            nonce: encrypted.nonce_b64,
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        };

        let optimistic_record = MessageRecord {
            id: client_msg_id.clone(),
            message_type: norm_msg_type,
            sender_id: my_id,
            sender_name: my_name,
            content,
            reply_to_id,
            reply_preview,
            reply_to_story_json,
            image_media_ids: image_urls,
            video_url,
            video_thumbnail_media_id,
            memory_title: None,
            memory_date: None,
            is_mine: true,
            is_liked: false,
            is_recalled: false,
            sent_at: Utc::now().to_rfc3339(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENDING".to_string(),
        };

        // Insert optimistic message first so UI updates at 60fps immediately
        let optimistic_item = ChatMessageItem::from_record("DIRECT", &peer_str, &optimistic_record);
        self.prepend_message_in_ram("DIRECT", &peer_str, optimistic_item, false, None);

        if let Err(err) = send_ws_frame(ws_msg).await {
            // Remove from pending_ws_outbox so reconnect does not resend a message rolled back as failed
            let _ = self.local_cache.delete_ws_outbox_item(&outbox_id);
            self.rollback_optimistic_message_in_ram("DIRECT", &peer_str, &client_msg_id);
            let ws_endpoint = crate::realtime::ws_client::format_ws_endpoint(
                &self.http_ctx.full_endpoint_url(""),
            );
            self.event_bus
                .raise_diagnostic(CoreDiagnosticError::from_app_error(
                    DiagnosticScope::ChatDirect,
                    ws_endpoint,
                    &err,
                ));
            return Err(err);
        }

        self.event_bus.clear_diagnostic(DiagnosticScope::ChatDirect);
        Ok(optimistic_record)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_group_chat_message(
        &self,
        group_id: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
    ) -> Result<GroupFeedEntryRecord, AppError> {
        let parsed_group =
            Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "group_id phải là UUID hợp lệ".to_string(),
            })?;
        let parsed_reply = reply_to_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .and_then(|s| Uuid::parse_str(s).ok());
        let path = format!("{}/{parsed_group}/feed", obfstr!("/api/v1/groups"));
        let payload = CreateGroupFeedEntryRequest {
            entry_kind: GroupEntryKind::Chat,
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            reply_to_id: parsed_reply,
            reply_preview,
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        };
        let dto: GroupFeedEntryDto = self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                Some(DiagnosticScope::ChatGroup),
            )
            .await?;
        let record = group_entry_dto_to_record(dto);
        self.apply_group_entry_record(&record);
        Ok(record)
    }

    /// Processes an incoming realtime `WsEvent::NewMessage`:
    /// Decrypt E2EE -> persist to SQLite WAL -> reconcile optimistic `local-*` -> emit CoreEvent.
    #[allow(clippy::too_many_arguments)]
    pub async fn on_incoming_direct_message(
        &self,
        id: Uuid,
        sender_id: Uuid,
        receiver_id: Uuid,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        sender_public_key: Option<&str>,
        created_at_iso: String,
    ) {
        let my_id = self.http_ctx.current_user_id();
        let is_mine = !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id);
        let peer_uuid = if is_mine { receiver_id } else { sender_id };
        let peer_str = peer_uuid.to_string();

        // Only incoming messages from the peer carry the peer's own X25519 public key in
        // `sender_public_key`. For self-echoed outgoing messages, `sender_public_key` is ours.
        let valid_packet_pk = if !is_mine {
            sender_public_key
                .map(str::trim)
                .filter(|pk| is_valid_x25519_public_key_b64(pk))
        } else {
            None
        };

        let (peer_contact, from_cache, resolve_err) =
            match self.resolve_peer_contact_with_source(&peer_str).await {
                Ok((c, fc)) => (Some(c), fc, None),
                Err(err) => (None, false, Some(err.to_string())),
            };
        let cached_pk = peer_contact
            .as_ref()
            .map(|c| c.public_key_x25519.as_str())
            .unwrap_or("");
        let sender_name = if is_mine {
            "Bạn".to_string()
        } else {
            peer_contact
                .as_ref()
                .map(|c| c.display_name.clone())
                .unwrap_or_else(|| "Bạn bè".to_string())
        };

        let primary_pk = valid_packet_pk.unwrap_or(cached_pk);
        let (mut msg_record, mut client_msg_id) = self.decode_direct_message_record_with_cid(
            id.to_string(),
            sender_id.to_string(),
            sender_name.clone(),
            msg_type,
            ciphertext,
            nonce,
            primary_pk,
            is_mine,
            false,
            created_at_iso.clone(),
        );

        if let Some(packet_pk) = valid_packet_pk
            && msg_record.decrypt_error.is_some()
            && !cached_pk.is_empty()
            && cached_pk != packet_pk
        {
            // Fall back to cached/server key if the packet key did not match.
            // Do NOT trust `sender_public_key` from unauthenticated WS payloads to overwrite cached peer keys.
            let (fallback, fallback_cid) = self.decode_direct_message_record_with_cid(
                id.to_string(),
                sender_id.to_string(),
                sender_name.clone(),
                msg_type,
                ciphertext,
                nonce,
                cached_pk,
                is_mine,
                false,
                created_at_iso.clone(),
            );
            if fallback.decrypt_error.is_none() {
                msg_record = fallback;
                client_msg_id = fallback_cid;
            }
        }

        // If decryption still failed against a cached key, fetch the peer's latest key from the
        // server (in case they rotated/restored keys without sending `sender_public_key`).
        if msg_record.decrypt_error.is_some()
            && from_cache
            && let Ok(fresh_contact) = self.fetch_and_cache_peer_contact(&peer_str).await
            && is_valid_x25519_public_key_b64(&fresh_contact.public_key_x25519)
            && fresh_contact.public_key_x25519 != cached_pk
            && valid_packet_pk != Some(fresh_contact.public_key_x25519.as_str())
        {
            let fresh_sender_name = if is_mine {
                "Bạn".to_string()
            } else {
                fresh_contact.display_name.clone()
            };
            let (retried, retried_cid) = self.decode_direct_message_record_with_cid(
                id.to_string(),
                sender_id.to_string(),
                fresh_sender_name,
                msg_type,
                ciphertext,
                nonce,
                &fresh_contact.public_key_x25519,
                is_mine,
                false,
                created_at_iso.clone(),
            );
            if retried.decrypt_error.is_none() {
                msg_record = retried;
                client_msg_id = retried_cid;
            }
        }

        if msg_record.decrypt_error.is_some()
            && primary_pk.is_empty()
            && let Some(err_str) = resolve_err
        {
            msg_record.decrypt_error = Some(err_str);
        }

        if let Some(ref derr) = msg_record.decrypt_error {
            let my_pk_prefix: String = self.identity.public_key_b64().chars().take(10).collect();
            let peer_pk_prefix: String = primary_pk.chars().take(10).collect();
            tracing::warn!(
                peer_id = %peer_str,
                msg_id = %id,
                is_mine,
                from_cache,
                my_pk_prefix = %my_pk_prefix,
                peer_pk_prefix = %peer_pk_prefix,
                error = %derr,
                "E2EE incoming direct message decryption failed (suppressed diagnostic dialog; rendered inline locked bubble)"
            );
        }

        // Ensure thread cache is hydrated BEFORE SQLite upsert so deduplication accurately
        // detects genuinely new incoming messages even for unopened conversations.
        self.ensure_thread_hydrated("DIRECT", &peer_str);

        // SQLite-First atomic persistence before emitting to UI
        let effective_pk = if !primary_pk.trim().is_empty() {
            Some(primary_pk.to_string())
        } else {
            None
        };
        let raw_meta = (!ciphertext.trim().is_empty()).then(|| RawCiphertextMeta {
            raw_ciphertext: Some(ciphertext.to_string()),
            raw_nonce: Some(nonce.to_string()),
            raw_sender_pub_key: effective_pk,
        });
        let visible = match self
            .local_cache
            .upsert_messages_with_raw("DIRECT", &peer_str, &[(msg_record.clone(), raw_meta)])
        {
            Ok(rows) => rows,
            Err(err) => {
                tracing::error!(
                    peer_id = %peer_str,
                    message_id = %msg_record.id,
                    error = %err,
                    "Failed to persist incoming direct message to SQLite"
                );
                self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                    DiagnosticScope::ChatDirect,
                    None,
                    "ERR_SQLITE_WRITE",
                    "local://sqlite/messages",
                    "Không thể lưu tin nhắn vào bộ nhớ cục bộ",
                    err.to_string(),
                ));
                vec![msg_record.clone()]
            }
        };
        if visible.is_empty() {
            // Locally deleted tombstone — ignore silently
            return;
        }
        let msg_record = visible.into_iter().next().unwrap_or(msg_record);

        let preview = build_message_preview(
            &msg_record.message_type,
            &msg_record.content,
            msg_record.video_url.as_deref(),
            !msg_record.image_media_ids.is_empty(),
        );
        let _ = self.local_cache.update_conversation_preview(
            "DIRECT",
            &peer_str,
            &preview,
            Some(&created_at_iso),
        );

        let item = ChatMessageItem::from_record("DIRECT", &peer_str, &msg_record);
        let (reconciled_local_id, inserted_new) = self.prepend_message_in_ram(
            "DIRECT",
            &peer_str,
            item,
            is_mine,
            client_msg_id.as_deref(),
        );

        let unread = if !is_mine && inserted_new {
            self.unread_messages_count.fetch_add(1, Ordering::Relaxed) + 1
        } else {
            self.unread_messages_count()
        };

        if self
            .local_cache
            .is_conversation_archived("DIRECT", &peer_str)
            .unwrap_or(false)
            && let Ok(archived_list) = self.local_cache.list_archived_conversations()
        {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: archived_list,
                });
        }

        self.event_bus.emit(CoreEvent::DirectMessageReceived {
            peer_id: peer_str,
            message: msg_record,
            reconciled_local_id,
            unread_messages_count: unread,
        });
    }

    pub fn on_incoming_group_message(&self, dto: GroupFeedEntryDto) {
        let record = group_entry_dto_to_record(dto);
        self.apply_group_entry_record(&record);
        self.event_bus.emit(CoreEvent::GroupMessageReceived {
            group_id: record.group_id.clone(),
            entry: record,
            updated_group: None,
        });
    }

    fn apply_group_entry_record(&self, record: &GroupFeedEntryRecord) {
        if !record.entry_kind.eq_ignore_ascii_case("CHAT") {
            return;
        }
        self.ensure_thread_hydrated("GROUP", &record.group_id);
        let my_id = self.http_ctx.current_user_id();
        let cache_msg = group_record_to_cache_message(record, &my_id);
        let visible = match self
            .local_cache
            .upsert_messages("GROUP", &record.group_id, std::slice::from_ref(&cache_msg))
        {
            Ok(rows) => rows,
            Err(err) => {
                tracing::error!(
                    group_id = %record.group_id,
                    message_id = %cache_msg.id,
                    error = %err,
                    "Failed to persist incoming group message to SQLite"
                );
                self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                    DiagnosticScope::ChatGroup,
                    None,
                    "ERR_SQLITE_WRITE",
                    "local://sqlite/messages",
                    "Không thể lưu tin nhắn nhóm vào bộ nhớ cục bộ",
                    err.to_string(),
                ));
                vec![cache_msg.clone()]
            }
        };
        if visible.is_empty() {
            return;
        }

        let preview = build_message_preview(
            &cache_msg.message_type,
            &cache_msg.content,
            cache_msg.video_url.as_deref(),
            !cache_msg.image_media_ids.is_empty(),
        );
        let labeled_preview = format!("{}: {}", cache_msg.sender_name, preview);
        let _ = self.local_cache.update_conversation_preview(
            "GROUP",
            &record.group_id,
            &labeled_preview,
            Some(&record.created_at),
        );

        let item = ChatMessageItem::from_record("GROUP", &record.group_id, &cache_msg);
        let _ = self.prepend_message_in_ram("GROUP", &record.group_id, item, cache_msg.is_mine, None);

        if self
            .local_cache
            .is_conversation_archived("GROUP", &record.group_id)
            .unwrap_or(false)
            && let Ok(archived_list) = self.local_cache.list_archived_conversations()
        {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: archived_list,
                });
        }
    }

    fn touch_thread_lru_and_evict(&self, guard: &mut HashMap<String, Vec<ChatMessageItem>>, key: &str) {
        if let Ok(mut lru) = self.thread_lru.write() {
            if let Some(pos) = lru.iter().position(|k| k == key) {
                lru.remove(pos);
            }
            lru.push_back(key.to_string());
            while guard.len() > MAX_CACHED_THREADS_IN_RAM {
                if let Some(evict_key) = lru.pop_front() {
                    if evict_key != key {
                        guard.remove(&evict_key);
                    } else {
                        lru.push_back(evict_key);
                        break;
                    }
                } else {
                    break;
                }
            }
        }
    }

    fn ensure_thread_hydrated(&self, conv_type: &str, target_id: &str) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        if self
            .threads
            .read()
            .ok()
            .is_some_and(|g| g.contains_key(&key))
        {
            return;
        }
        let mut cached: Vec<ChatMessageItem> = self
            .local_cache
            .get_cached_messages_for_conversation(&norm_type, &norm_target)
            .unwrap_or_default()
            .iter()
            .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
            .collect();
        if cached.len() > MAX_MESSAGES_PER_THREAD_IN_RAM {
            cached.truncate(MAX_MESSAGES_PER_THREAD_IN_RAM);
        }
        if let Ok(mut guard) = self.threads.write() {
            guard.entry(key.clone()).or_insert(cached);
            self.touch_thread_lru_and_evict(&mut guard, &key);
        }
    }

    /// Removes a failed optimistic `local-*` message from RAM and notifies UI via `ChatThreadUpdated`.
    fn rollback_optimistic_message_in_ram(&self, conv_type: &str, target_id: &str, local_id: &str) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let updated_list = {
            let mut guard = match self.threads.write() {
                Ok(g) => g,
                Err(_) => return,
            };
            let Some(list) = guard.get_mut(&key) else {
                return;
            };
            let before = list.len();
            list.retain(|existing| existing.id != local_id);
            if list.len() == before {
                return;
            }
            list.clone()
        };

        let thread = self.compose_thread_state(&norm_type, &norm_target, updated_list);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
    }

    /// Inserts an item into the in-memory thread list (hydrating from SQLite first if empty),
    /// reconciles matching optimistic `local-*` placeholder when `reconcile_optimistic == true`
    /// (preferring exact `client_msg_id` match when present, falling back to `content + message_type`
    /// only for legacy messages without `cid`), emits `CoreEvent::ChatThreadUpdated`, and returns
    /// `(reconciled_local_id, inserted_new)`.
    fn prepend_message_in_ram(
        &self,
        conv_type: &str,
        target_id: &str,
        item: ChatMessageItem,
        reconcile_optimistic: bool,
        client_msg_id: Option<&str>,
    ) -> (Option<String>, bool) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let (updated_list, reconciled_local_id, inserted_new) = {
            let mut guard = match self.threads.write() {
                Ok(g) => g,
                Err(_) => return (None, false),
            };
            let list = guard.entry(key.clone()).or_insert_with(|| {
                self.local_cache
                    .get_cached_messages_for_conversation(&norm_type, &norm_target)
                    .unwrap_or_default()
                    .iter()
                    .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
                    .collect()
            });

            let mut reconciled: Option<String> = None;
            if reconcile_optimistic {
                let clean_cid = client_msg_id.map(str::trim).filter(|s| !s.is_empty());
                let pos = if let Some(cid) = clean_cid {
                    list.iter().position(|existing| {
                        existing.is_optimistic && existing.is_mine && existing.id == cid
                    })
                } else {
                    list.iter().position(|existing| {
                        existing.is_optimistic
                            && existing.is_mine
                            && existing.content == item.content
                            && existing.message_type == item.message_type
                    })
                };
                if let Some(pos) = pos {
                    reconciled = Some(list[pos].id.clone());
                    list.remove(pos);
                }
            }

            let inserted_new = if list.iter().any(|existing| existing.id == item.id) {
                false
            } else {
                list.insert(0, item);
                if list.len() > MAX_MESSAGES_PER_THREAD_IN_RAM {
                    list.truncate(MAX_MESSAGES_PER_THREAD_IN_RAM);
                }
                true
            };
            let snapshot = list.clone();
            self.touch_thread_lru_and_evict(&mut guard, &key);
            (snapshot, reconciled, inserted_new)
        };

        let thread = self.compose_thread_state(&norm_type, &norm_target, updated_list);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        (reconciled_local_id, inserted_new)
    }

    /// Calls server recall API, updates SQLite WAL, updates in-memory thread, and pushes CoreEvents.
    pub async fn recall_message(&self, message_id: &str) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(message_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "message_id phải là UUID hợp lệ".to_string(),
        })?;
        let msg_id_str = parsed.to_string();
        let path = format!("{}/{parsed}/recall", obfstr!("/api/messages"));
        let resp: RecallMessageResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), RecallMessageResponse>(
                reqwest::Method::POST,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;

        let (conv_type, target_id) = match resp.conversation_type {
            ConversationKind::Direct => (
                "DIRECT".to_string(),
                resp.peer_id.map(|id| id.to_string()).unwrap_or_default(),
            ),
            ConversationKind::Group => (
                "GROUP".to_string(),
                resp.group_id.map(|id| id.to_string()).unwrap_or_default(),
            ),
        };

        let resolved = if !target_id.is_empty() {
            Some((conv_type, target_id))
        } else {
            self.local_cache
                .find_message_conversation(&msg_id_str)
                .ok()
                .flatten()
        };

        let _ = self.local_cache.mark_message_recalled(&msg_id_str);
        self.apply_recall_in_ram(&msg_id_str, resolved);
        Ok(())
    }

    pub fn on_incoming_message_recalled(
        &self,
        message_id: Uuid,
        conversation_type: ConversationKind,
        peer_id: Option<Uuid>,
        group_id: Option<Uuid>,
        sender_id: Uuid,
    ) {
        let msg_id_str = message_id.to_string();
        let _ = self.local_cache.mark_message_recalled(&msg_id_str);

        let my_id = self.http_ctx.current_user_id();
        let is_mine = !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id);
        let hint = match conversation_type {
            ConversationKind::Direct => {
                let target = if is_mine {
                    peer_id.map(|id| id.to_string())
                } else {
                    Some(sender_id.to_string())
                };
                target.map(|t| ("DIRECT".to_string(), t))
            }
            ConversationKind::Group => group_id.map(|g| ("GROUP".to_string(), g.to_string())),
        }
        .or_else(|| {
            self.local_cache
                .find_message_conversation(&msg_id_str)
                .ok()
                .flatten()
        });

        self.apply_recall_in_ram(&msg_id_str, hint);
    }

    fn apply_recall_in_ram(&self, msg_id: &str, conv_hint: Option<(String, String)>) {
        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;

        if let Ok(mut guard) = self.threads.write() {
            if let Some((ref ctype, ref tid)) = conv_hint {
                let key = LocalCacheDb::make_conv_id(ctype, tid);
                if let Some(list) = guard.get_mut(&key) {
                    let mut changed = false;
                    for m in list.iter_mut() {
                        if m.id == msg_id {
                            mark_item_recalled(m);
                            changed = true;
                        }
                    }
                    if changed {
                        affected = Some((ctype.clone(), tid.clone(), list.clone()));
                    }
                }
            }

            if affected.is_none() {
                for list in guard.values_mut() {
                    let mut matched_meta: Option<(String, String)> = None;
                    for m in list.iter_mut() {
                        if m.id == msg_id {
                            mark_item_recalled(m);
                            matched_meta = Some((m.conversation_type.clone(), m.target_id.clone()));
                        }
                    }
                    if let Some((ctype, tid)) = matched_meta {
                        affected = Some((ctype, tid, list.clone()));
                        break;
                    }
                }
            }
        }

        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
            self.event_bus.emit(CoreEvent::MessageRecalled {
                conversation_type: ctype,
                target_id: tid,
                message_id: msg_id.to_string(),
            });
        } else if let Some((ctype, tid)) = conv_hint {
            self.emit_thread_state(&ctype, &tid);
            self.event_bus.emit(CoreEvent::MessageRecalled {
                conversation_type: ctype,
                target_id: tid,
                message_id: msg_id.to_string(),
            });
        }
    }

    pub fn delete_message_locally(&self, message_id: &str) -> Result<(), AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(());
        }
        let conv_hint = self
            .local_cache
            .find_message_conversation(clean_id)
            .ok()
            .flatten();
        self.local_cache.delete_message_locally(clean_id)?;

        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;
        if let Ok(mut guard) = self.threads.write() {
            for list in guard.values_mut() {
                if let Some(pos) = list.iter().position(|m| m.id == clean_id) {
                    let removed = list.remove(pos);
                    affected = Some((removed.conversation_type, removed.target_id, list.clone()));
                    break;
                }
            }
        }
        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        } else if let Some((ctype, tid)) = conv_hint {
            self.emit_thread_state(&ctype, &tid);
        }
        Ok(())
    }

    pub fn clear_conversation_locally(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<(), AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_lowercase();
        if norm_type.is_empty() || norm_target.is_empty() {
            return Ok(());
        }
        self.local_cache
            .clear_conversation_messages(&norm_type, &norm_target)?;
        self.replace_thread_items(&norm_type, &norm_target, Vec::new());
        Ok(())
    }

    pub fn on_incoming_conversation_cleared(
        &self,
        conversation_type: ConversationKind,
        peer_id: Option<Uuid>,
        group_id: Option<Uuid>,
        cleared_by: Uuid,
    ) {
        let my_id = self.http_ctx.current_user_id();
        let cleared_by_self =
            !my_id.is_empty() && cleared_by.to_string().eq_ignore_ascii_case(&my_id);
        let target: Option<(String, String)> = match conversation_type {
            ConversationKind::Direct => {
                let tid = if cleared_by_self {
                    peer_id.map(|id| id.to_string())
                } else {
                    Some(cleared_by.to_string())
                };
                tid.map(|id| ("DIRECT".to_string(), id))
            }
            ConversationKind::Group => group_id.map(|id| ("GROUP".to_string(), id.to_string())),
        };
        if let Some((ctype, tid)) = target {
            let _ = self.clear_conversation_locally(&ctype, &tid);
        }
    }

    pub fn toggle_message_like_locally(&self, message_id: &str) -> Result<bool, AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(false);
        }
        let db_res = self.local_cache.toggle_message_like(clean_id)?;
        let mut next_liked = db_res.as_ref().map(|(_, _, liked)| *liked).unwrap_or(false);

        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;
        if let Ok(mut guard) = self.threads.write() {
            for list in guard.values_mut() {
                if let Some(item) = list.iter_mut().find(|m| m.id == clean_id) {
                    if let Some((_, _, liked)) = db_res {
                        item.is_liked = liked;
                        next_liked = liked;
                    } else {
                        item.is_liked = !item.is_liked;
                        next_liked = item.is_liked;
                    }
                    affected = Some((
                        item.conversation_type.clone(),
                        item.target_id.clone(),
                        list.clone(),
                    ));
                    break;
                }
            }
        }

        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        } else if let Some((ctype, tid, _)) = db_res {
            self.emit_thread_state(&ctype, &tid);
        }

        Ok(next_liked)
    }

    pub async fn sync_archived_conversations(
        &self,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let path = obfstr!("/api/v1/conversations/archives").to_string();
        let archives: Vec<ConversationArchiveDto> = self
            .http_ctx
            .authenticated_request_scoped::<(), Vec<ConversationArchiveDto>>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatArchive),
            )
            .await?;
        let synced = self.local_cache.sync_archived_conversations(&archives)?;
        self.event_bus
            .emit(CoreEvent::ArchivedConversationsUpdated {
                conversations: synced.clone(),
            });
        Ok(synced)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn set_conversation_archived(
        &self,
        conversation_type: &str,
        target_id: &str,
        is_archived: bool,
        title: &str,
        subtitle: &str,
        avatar_url: Option<&str>,
        last_message_preview: Option<&str>,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let kind = ConversationKind::from_db_str(conversation_type).ok_or_else(|| {
            AppError::InvalidInput {
                reason: "conversation_type phải là DIRECT hoặc GROUP".to_string(),
            }
        })?;
        let parsed_target =
            Uuid::parse_str(target_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_id phải là UUID hợp lệ".to_string(),
            })?;
        let norm_type = kind.as_db_str();
        let target_str = parsed_target.to_string();

        // Optimistic SQLite WAL update + event push for instant UI response
        let fallback_preview = last_message_preview.map(ToString::to_string).or_else(|| {
            self.local_cache
                .get_conversation_preview(norm_type, &target_str)
                .ok()
                .and_then(|(p, _)| p)
        });
        let _ = self.local_cache.set_conversation_archived(
            norm_type,
            &target_str,
            is_archived,
            None,
            Some(title),
            Some(subtitle),
            avatar_url,
            fallback_preview.as_deref(),
        );
        if let Ok(optimistic_list) = self.local_cache.list_archived_conversations() {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: optimistic_list,
                });
        }

        let path = obfstr!("/api/v1/conversations/archives").to_string();
        let payload = SetConversationArchiveRequest {
            conversation_type: kind,
            target_id: parsed_target,
            is_archived,
        };
        let dto: ConversationArchiveDto = match self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::PUT,
                &path,
                Some(&payload),
                Some(DiagnosticScope::ChatArchive),
            )
            .await
        {
            Ok(d) => d,
            Err(err) => {
                // Rollback SQLite archive flag on server failure
                let _ = self.local_cache.set_conversation_archived(
                    norm_type,
                    &target_str,
                    !is_archived,
                    None,
                    Some(title),
                    Some(subtitle),
                    avatar_url,
                    fallback_preview.as_deref(),
                );
                if let Ok(rolled_back) = self.local_cache.list_archived_conversations() {
                    self.event_bus
                        .emit(CoreEvent::ArchivedConversationsUpdated {
                            conversations: rolled_back,
                        });
                }
                return Err(err);
            }
        };

        self.local_cache.set_conversation_archived(
            dto.conversation_type.as_db_str(),
            &dto.target_id.to_string(),
            dto.is_archived,
            Some(&dto.archived_at.to_rfc3339()),
            Some(title),
            Some(subtitle),
            avatar_url,
            fallback_preview.as_deref(),
        )?;

        let updated = self.local_cache.list_archived_conversations()?;
        self.event_bus
            .emit(CoreEvent::ArchivedConversationsUpdated {
                conversations: updated.clone(),
            });
        self.emit_thread_state(norm_type, &target_str);
        Ok(updated)
    }

    pub async fn mark_direct_messages_read(&self, peer_id: &str) -> Result<u64, AppError> {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed_peer}/read", obfstr!("/api/v1/messages"));
        let res: MarkMessagesReadResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), MarkMessagesReadResponse>(
                reqwest::Method::POST,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;
        if res.marked_count > 0 {
            let current = self.unread_messages_count();
            let next = (current - i64::try_from(res.marked_count).unwrap_or(0)).max(0);
            self.set_unread_messages_count(next);
        }
        Ok(res.marked_count)
    }

    pub fn on_message_delivered(&self, peer_id: &str, message_id: &str) {
        let clean_peer = peer_id.trim();
        let clean_msg = message_id.trim();
        if clean_peer.is_empty() || clean_msg.is_empty() {
            return;
        }
        let _ = self
            .local_cache
            .mark_messages_delivered("DIRECT", clean_peer, Some(clean_msg));
        let key = LocalCacheDb::make_conv_id("DIRECT", clean_peer);
        let updated_items = if let Ok(mut guard) = self.threads.write() {
            guard.get_mut(&key).and_then(|list| {
                let mut changed = false;
                for m in list.iter_mut() {
                    if m.id == clean_msg
                        && m.is_mine
                        && matches!(m.delivery_status.as_str(), "SENDING" | "SENT")
                    {
                        m.delivery_status = "DELIVERED".to_string();
                        changed = true;
                    }
                }
                if changed { Some(list.clone()) } else { None }
            })
        } else {
            None
        };
        if let Some(items) = updated_items {
            let thread = self.compose_thread_state("DIRECT", clean_peer, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    pub fn on_messages_read(&self, peer_id: &str) {
        let clean_peer = peer_id.trim();
        if clean_peer.is_empty() {
            return;
        }
        let _ = self
            .local_cache
            .mark_outgoing_messages_read("DIRECT", clean_peer);
        let key = LocalCacheDb::make_conv_id("DIRECT", clean_peer);
        let updated_items = if let Ok(mut guard) = self.threads.write() {
            guard.get_mut(&key).and_then(|list| {
                let mut changed = false;
                for m in list.iter_mut() {
                    if m.is_mine && m.delivery_status != "READ" {
                        m.delivery_status = "READ".to_string();
                        changed = true;
                    }
                }
                if changed { Some(list.clone()) } else { None }
            })
        } else {
            None
        };
        if let Some(items) = updated_items {
            let thread = self.compose_thread_state("DIRECT", clean_peer, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    pub fn on_message_reaction_updated(
        &self,
        conversation_id: &str,
        message_id: &str,
        has_reactions: bool,
    ) {
        let clean_msg = message_id.trim();
        if clean_msg.is_empty() {
            return;
        }
        let sql_target = self
            .local_cache
            .set_message_like_state(clean_msg, has_reactions)
            .ok()
            .flatten();

        let my_id = self.http_ctx.current_user_id();
        let resolved_conv = sql_target.or_else(|| {
            let trimmed = conversation_id.trim();
            if let Some(group_id) = trimmed.strip_prefix("group:") {
                let g = group_id.trim();
                if !g.is_empty() {
                    return Some(("GROUP".to_string(), g.to_string()));
                }
            } else if let Some(rest) = trimmed.strip_prefix("direct:") {
                let mut parts = rest.split('_').filter(|p| !p.trim().is_empty());
                if let (Some(a), Some(b)) = (parts.next(), parts.next()) {
                    let target = if !my_id.is_empty() && a.eq_ignore_ascii_case(&my_id) {
                        b.trim()
                    } else {
                        a.trim()
                    };
                    if !target.is_empty() {
                        return Some(("DIRECT".to_string(), target.to_string()));
                    }
                }
            }
            None
        });

        let mut threads_to_emit: Vec<(String, String, Vec<ChatMessageItem>)> = Vec::new();
        if let Ok(mut guard) = self.threads.write() {
            if let Some((ref conv_type, ref target_id)) = resolved_conv {
                let key = LocalCacheDb::make_conv_id(conv_type, target_id);
                if let Some(list) = guard.get_mut(&key) {
                    for m in list.iter_mut() {
                        if m.id.eq_ignore_ascii_case(clean_msg) {
                            m.is_liked = has_reactions;
                        }
                    }
                    threads_to_emit.push((conv_type.clone(), target_id.clone(), list.clone()));
                }
            } else {
                for (key, list) in guard.iter_mut() {
                    let mut changed = false;
                    for m in list.iter_mut() {
                        if m.id.eq_ignore_ascii_case(clean_msg) {
                            m.is_liked = has_reactions;
                            changed = true;
                        }
                    }
                    if changed && let Some((ct, tid)) = key.split_once(':') {
                        threads_to_emit.push((ct.to_string(), tid.to_string(), list.clone()));
                    }
                }
            }
        }

        if threads_to_emit.is_empty()
            && let Some((conv_type, target_id)) = resolved_conv
        {
            self.emit_thread_state(&conv_type, &target_id);
        } else {
            for (conv_type, target_id, items) in threads_to_emit {
                let thread = self.compose_thread_state(&conv_type, &target_id, items);
                self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
            }
        }
    }

    pub fn on_typing_changed(
        &self,
        conversation_type: &str,
        target_id: &str,
        sender_name: Option<String>,
        is_typing: bool,
    ) {
        let norm_type = conversation_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        let subtitle = if is_typing {
            let who = sender_name
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
                .or_else(|| {
                    self.local_cache
                        .get_friend_contact(&norm_target)
                        .map(|(name, _)| name)
                })
                .unwrap_or_else(|| "Ai đó".to_string());
            Some(format!("{who} đang nhập..."))
        } else {
            None
        };
        if let Ok(mut guard) = self.typing.write() {
            guard.insert(key, subtitle);
        }
        self.event_bus.emit(CoreEvent::TypingChanged {
            conversation_type: norm_type,
            target_id: norm_target,
            sender_name,
            is_typing,
        });
    }
}

fn mark_item_recalled(m: &mut ChatMessageItem) {
    m.message_type = "TEXT".to_string();
    m.content = "Tin nhắn đã bị thu hồi".to_string();
    m.reply_to_id = None;
    m.reply_preview = None;
    m.image_media_ids.clear();
    m.video_url = None;
    m.video_thumbnail_media_id = None;
    m.is_recalled = true;
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::PersistedSession;
    use crate::core_vault::build_vault;
    use crate::events::CoreEventListener;
    use std::sync::{
        Mutex,
        atomic::{AtomicBool, AtomicI64},
    };

    struct CapturingListener {
        events: Arc<Mutex<Vec<CoreEvent>>>,
    }

    impl CoreEventListener for CapturingListener {
        fn on_core_event(&self, event: CoreEvent) {
            if let Ok(mut guard) = self.events.lock() {
                guard.push(event);
            }
        }
    }

    fn make_test_chat_service(
        dir: &std::path::Path,
        my_user_id: Uuid,
    ) -> (
        Arc<IdentityKeyPair>,
        LocalCacheDb,
        Arc<CoreEventBus>,
        Arc<ChatDomainService>,
    ) {
        let identity = Arc::new(IdentityKeyPair::load_or_create(dir).expect("identity"));
        let db = LocalCacheDb::open(dir).expect("sqlite wal");
        let bus = Arc::new(CoreEventBus::new());
        let session = Arc::new(RwLock::new(PersistedSession {
            user_id: Some(my_user_id.to_string()),
            display_name: Some("Alice".to_string()),
            access_token: Some("test-jwt".to_string()),
            ..PersistedSession::default()
        }));
        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: identity.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session,
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_epoch_ms: Arc::new(AtomicI64::new(0)),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });
        let svc = Arc::new(ChatDomainService::new(
            Arc::clone(&identity),
            http_ctx,
            db.clone(),
            Arc::clone(&bus),
        ));
        (identity, db, bus, svc)
    }

    #[tokio::test]
    async fn e2ee_decrypt_persists_to_sqlite_wal_reconciles_optimistic_and_recalls() {
        let dir_alice = std::env::temp_dir().join(format!("sl_chat_a_{}", Uuid::new_v4()));
        let dir_bob = std::env::temp_dir().join(format!("sl_chat_b_{}", Uuid::new_v4()));
        let alice_id = Uuid::new_v4();
        let bob_id = Uuid::new_v4();

        let (alice_id_keys, alice_db, alice_bus, alice_chat) =
            make_test_chat_service(&dir_alice, alice_id);
        let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob keys");

        alice_db.upsert_friend_public_key(
            &bob_id.to_string(),
            "bob",
            "Bob",
            &bob_keys.public_key_b64(),
        );

        let captured = Arc::new(Mutex::new(Vec::new()));
        let listener_id = alice_bus.register_listener(Box::new(CapturingListener {
            events: Arc::clone(&captured),
        }));

        // 1. Alice sends direct E2EE message -> captures ciphertext sent to WS
        let sent_ws_payload = Arc::new(Mutex::new(None::<WsClientMessage>));
        let sent_ws_clone = Arc::clone(&sent_ws_payload);
        let optimistic = alice_chat
            .send_direct_message(
                &bob_id.to_string(),
                "TEXT",
                "Chào Bob từ Rust E2EE".to_string(),
                Vec::new(),
                None,
                None,
                None,
                None,
                move |ws_msg| {
                    let sent = Arc::clone(&sent_ws_clone);
                    async move {
                        if let Ok(mut guard) = sent.lock() {
                            *guard = Some(ws_msg);
                        }
                        Ok(())
                    }
                },
            )
            .await
            .expect("send direct message");
        assert!(optimistic.id.starts_with("local-"));

        // Verify Bob can decrypt the E2EE payload sent over WS
        let (ciphertext, nonce) = match sent_ws_payload
            .lock()
            .expect("lock ws")
            .clone()
            .expect("ws payload present")
        {
            WsClientMessage::SendMessage {
                ciphertext, nonce, ..
            } => (ciphertext, nonce),
            other => panic!("unexpected ws message: {other:?}"),
        };
        let bob_plain = bob_keys
            .decrypt_e2ee_text(&alice_id_keys.public_key_b64(), &ciphertext, &nonce)
            .expect("bob decrypt");
        assert!(bob_plain.contains("Chào Bob từ Rust E2EE"));

        // 2. Server echoes authoritative NewMessage -> reconciles local-* and writes SQLite WAL
        let server_msg_id = Uuid::new_v4();
        alice_chat
            .on_incoming_direct_message(
                server_msg_id,
                alice_id,
                bob_id,
                MessageType::Text,
                &ciphertext,
                &nonce,
                Some(&alice_id_keys.public_key_b64()),
                Utc::now().to_rfc3339(),
            )
            .await;

        let persisted = alice_db
            .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
            .expect("read sqlite messages");
        assert_eq!(persisted.len(), 1);
        assert_eq!(persisted[0].id, server_msg_id.to_string());
        assert_eq!(persisted[0].content, "Chào Bob từ Rust E2EE");

        let thread = alice_chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("thread state");
        assert_eq!(thread.messages.len(), 1);
        assert_eq!(thread.messages[0].id, server_msg_id.to_string());
        assert!(!thread.messages[0].is_optimistic);

        // 3. Incoming MESSAGE_RECALLED updates SQLite WAL + thread state + emits event
        alice_chat.on_incoming_message_recalled(
            server_msg_id,
            ConversationKind::Direct,
            Some(bob_id),
            None,
            alice_id,
        );
        let thread_after_recall = alice_chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("thread after recall");
        assert!(thread_after_recall.messages[0].is_recalled);
        assert_eq!(
            thread_after_recall.messages[0].content,
            "Tin nhắn đã bị thu hồi"
        );

        let sqlite_after_recall = alice_db
            .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
            .expect("sqlite after recall");
        assert!(sqlite_after_recall[0].is_recalled);

        // 4. Corrupted E2EE ciphertext suppresses diagnostic dialog and renders inline locked bubble
        let bad_id = Uuid::new_v4();
        alice_chat
            .on_incoming_direct_message(
                bad_id,
                bob_id,
                alice_id,
                MessageType::Text,
                "invalid-cipher",
                "invalid-nonce",
                None,
                Utc::now().to_rfc3339(),
            )
            .await;

        alice_bus.flush();
        alice_bus.unregister_listener(listener_id);

        let events = captured.lock().expect("lock events");
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::DirectMessageReceived {
                reconciled_local_id: Some(_),
                ..
            }
        )));
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::MessageRecalled { message_id, .. } if message_id == &server_msg_id.to_string()
        )));
        assert!(!events.iter().any(|e| matches!(
            e,
            CoreEvent::DiagnosticErrorRaised { error }
                if error.scope == DiagnosticScope::ChatDirect && error.error_code == "ERR_E2EE_DECRYPT"
        )));
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::DirectMessageReceived { message, .. }
                if message.id == bad_id.to_string() && message.decrypt_error.is_some()
        )));

        let _ = std::fs::remove_dir_all(dir_alice);
        let _ = std::fs::remove_dir_all(dir_bob);
    }

    #[tokio::test]
    async fn auto_refreshes_peer_public_key_from_server_on_decrypt_failure() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let dir_alice = std::env::temp_dir().join(format!("sl_chat_ref_a_{}", Uuid::new_v4()));
        let dir_bob_old = std::env::temp_dir().join(format!("sl_chat_ref_bo_{}", Uuid::new_v4()));
        let dir_bob_new = std::env::temp_dir().join(format!("sl_chat_ref_bn_{}", Uuid::new_v4()));
        let alice_id = Uuid::new_v4();
        let bob_id = Uuid::new_v4();

        let alice_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_alice).expect("alice"));
        let bob_old_keys = IdentityKeyPair::load_or_create(&dir_bob_old).expect("bob old");
        let bob_new_keys = IdentityKeyPair::load_or_create(&dir_bob_new).expect("bob new");

        let db = LocalCacheDb::open(&dir_alice).expect("db");
        db.upsert_friend_public_key(
            &bob_id.to_string(),
            "bob",
            "Bob",
            &bob_old_keys.public_key_b64(),
        );

        let enc_old = bob_old_keys
            .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin cũ trước khi đổi khóa")
            .expect("enc old");
        let enc_new_ws = bob_new_keys
            .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin mới sau khi đổi khóa")
            .expect("enc new ws");
        let enc_new_hist = bob_new_keys
            .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin mới trong lịch sử")
            .expect("enc new hist");

        let user_contact_json = serde_json::json!({
            "success": true,
            "data": {
                "id": bob_id,
                "username": "bob",
                "display_name": "Bob New",
                "public_key_x25519": bob_new_keys.public_key_b64(),
                "avatar_url": null,
                "is_online": true,
                "is_verified_real_user": false,
                "last_seen_at": Utc::now()
            },
            "error_code": null,
            "message": null
        })
        .to_string();

        let history_json = serde_json::json!({
            "success": true,
            "data": {
                "messages": [
                    {
                        "id": Uuid::new_v4(),
                        "sender_id": bob_id,
                        "receiver_id": alice_id,
                        "msg_type": "TEXT",
                        "ciphertext": enc_new_hist.ciphertext_b64,
                        "nonce": enc_new_hist.nonce_b64,
                        "is_read": false,
                        "is_recalled": false,
                        "reactions": [],
                        "created_at": Utc::now()
                    },
                    {
                        "id": Uuid::new_v4(),
                        "sender_id": bob_id,
                        "receiver_id": alice_id,
                        "msg_type": "TEXT",
                        "ciphertext": enc_old.ciphertext_b64,
                        "nonce": enc_old.nonce_b64,
                        "is_read": true,
                        "is_recalled": false,
                        "reactions": [],
                        "created_at": Utc::now()
                    }
                ],
                "has_more": false
            },
            "error_code": null,
            "message": null
        })
        .to_string();

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind");
        let addr = listener.local_addr().expect("addr");
        let user_path = format!("/api/v1/users/{bob_id}");
        tokio::spawn(async move {
            for _ in 0..4 {
                let Ok((mut stream, _)) = listener.accept().await else {
                    break;
                };
                let mut buf = [0u8; 4096];
                let n = stream.read(&mut buf).await.unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]);
                let body = if req.contains(&user_path) {
                    user_contact_json.as_str()
                } else {
                    history_json.as_str()
                };
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = stream.write_all(resp.as_bytes()).await;
            }
        });

        let bus = Arc::new(CoreEventBus::new());
        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir_alice.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: alice_keys.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(format!("http://{addr}"))),
            session: Arc::new(RwLock::new(PersistedSession {
                user_id: Some(alice_id.to_string()),
                display_name: Some("Alice".to_string()),
                access_token: Some("test-jwt".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_epoch_ms: Arc::new(AtomicI64::new(0)),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });
        let chat = ChatDomainService::new(alice_keys, http_ctx, db.clone(), bus);

        // 1. Incoming WS packet without sender_public_key fails on cached old key -> refreshes from server
        chat.on_incoming_direct_message(
            Uuid::new_v4(),
            bob_id,
            alice_id,
            MessageType::Text,
            &enc_new_ws.ciphertext_b64,
            &enc_new_ws.nonce_b64,
            None,
            Utc::now().to_rfc3339(),
        )
        .await;
        let thread = chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("thread");
        assert_eq!(thread.messages[0].content, "Tin mới sau khi đổi khóa");
        assert!(thread.messages[0].decrypt_error.is_none());

        // 2. Reset cache back to old key and verify fetch_direct_messages refreshes and decodes BOTH old & new
        db.upsert_friend_public_key(
            &bob_id.to_string(),
            "bob",
            "Bob",
            &bob_old_keys.public_key_b64(),
        );
        let fetched = chat
            .fetch_direct_messages(&bob_id.to_string())
            .await
            .expect("fetch direct");
        assert!(
            fetched
                .iter()
                .any(|m| m.content == "Tin mới trong lịch sử" && m.decrypt_error.is_none())
        );
        assert!(
            fetched
                .iter()
                .any(|m| m.content == "Tin cũ trước khi đổi khóa" && m.decrypt_error.is_none())
        );

        let _ = std::fs::remove_dir_all(dir_alice);
        let _ = std::fs::remove_dir_all(dir_bob_old);
        let _ = std::fs::remove_dir_all(dir_bob_new);
    }

    #[tokio::test]
    async fn send_direct_message_rolls_back_optimistic_item_and_reconciles_by_client_msg_id() {
        let dir_alice = std::env::temp_dir().join(format!("sl_cid_a_{}", Uuid::new_v4()));
        let dir_bob = std::env::temp_dir().join(format!("sl_cid_b_{}", Uuid::new_v4()));
        let alice_id = Uuid::new_v4();
        let bob_id = Uuid::new_v4();

        let (alice_keys, alice_db, _alice_bus, alice_chat) =
            make_test_chat_service(&dir_alice, alice_id);
        let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob identity");
        alice_db.upsert_friend_public_key(
            &bob_id.to_string(),
            "bob",
            "Bob",
            &bob_keys.public_key_b64(),
        );

        // 1. When WS send fails, optimistic message must be rolled back (not stuck in SENDING)
        let fail_res = alice_chat
            .send_direct_message(
                &bob_id.to_string(),
                "TEXT",
                "Tin nhắn bị rớt mạng".to_string(),
                Vec::new(),
                None,
                None,
                None,
                None,
                |_| async {
                    Err(AppError::Network {
                        reason: "WS disconnected".to_string(),
                    })
                },
            )
            .await;
        assert!(fail_res.is_err());
        let thread_after_fail = alice_chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("thread");
        assert!(
            thread_after_fail.messages.is_empty(),
            "failed optimistic message must be rolled back"
        );

        // 2. Sending two identical "ok" messages embeds distinct `cid` and reconciles each exact one
        let mut payloads = Vec::new();
        let mut opt_ids = Vec::new();
        for _ in 0..2 {
            let sent_box = std::sync::Arc::new(std::sync::Mutex::new(None));
            let sent_ref = std::sync::Arc::clone(&sent_box);
            let opt = alice_chat
                .send_direct_message(
                    &bob_id.to_string(),
                    "TEXT",
                    "ok".to_string(),
                    Vec::new(),
                    None,
                    None,
                    None,
                    None,
                    move |msg| {
                        *sent_ref.lock().expect("lock") = Some(msg);
                        async { Ok(()) }
                    },
                )
                .await
                .expect("send ok");
            opt_ids.push(opt.id);
            let ws_msg = sent_box.lock().expect("lock").take().expect("ws msg");
            if let WsClientMessage::SendMessage {
                ciphertext, nonce, ..
            } = ws_msg
            {
                payloads.push((ciphertext, nonce));
            }
        }
        assert_ne!(opt_ids[0], opt_ids[1]);

        // Echo the SECOND message first; client_msg_id must remove opt_ids[1] and keep opt_ids[0]
        let srv_2 = Uuid::new_v4();
        alice_chat
            .on_incoming_direct_message(
                srv_2,
                alice_id,
                bob_id,
                MessageType::Text,
                &payloads[1].0,
                &payloads[1].1,
                Some(&alice_keys.public_key_b64()),
                Utc::now().to_rfc3339(),
            )
            .await;
        let mid_thread = alice_chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("mid thread");
        assert!(mid_thread.messages.iter().any(|m| m.id == opt_ids[0]));
        assert!(!mid_thread.messages.iter().any(|m| m.id == opt_ids[1]));
        assert!(mid_thread.messages.iter().any(|m| m.id == srv_2.to_string()));

        // Echo the FIRST message; now opt_ids[0] is reconciled too
        let srv_1 = Uuid::new_v4();
        alice_chat
            .on_incoming_direct_message(
                srv_1,
                alice_id,
                bob_id,
                MessageType::Text,
                &payloads[0].0,
                &payloads[0].1,
                Some(&alice_keys.public_key_b64()),
                Utc::now().to_rfc3339(),
            )
            .await;
        let final_thread = alice_chat
            .get_thread_state("DIRECT", &bob_id.to_string())
            .expect("final thread");
        assert!(!final_thread.messages.iter().any(|m| m.is_optimistic));
        assert_eq!(final_thread.messages.len(), 2);

        let _ = std::fs::remove_dir_all(dir_alice);
        let _ = std::fs::remove_dir_all(dir_bob);
    }

    #[tokio::test]
    async fn e2ee_image_data_uri_is_written_to_chat_media_file_and_never_stored_as_base64() {
        use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
        use image::{ImageFormat, Rgba, RgbaImage};
        use std::io::Cursor;

        let dir_alice = std::env::temp_dir().join(format!("sl_img_a_{}", Uuid::new_v4()));
        let dir_bob = std::env::temp_dir().join(format!("sl_img_b_{}", Uuid::new_v4()));
        let alice_id = Uuid::new_v4();
        let bob_id = Uuid::new_v4();

        let (alice_keys, alice_db, _bus, alice_chat) = make_test_chat_service(&dir_alice, alice_id);
        let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob keys");
        alice_db.upsert_friend_public_key(
            &bob_id.to_string(),
            "bob",
            "Bob",
            &bob_keys.public_key_b64(),
        );

        let img = RgbaImage::from_pixel(4, 4, Rgba([10, 120, 220, 255]));
        let mut webp_buf = Cursor::new(Vec::new());
        image::DynamicImage::ImageRgba8(img)
            .write_to(&mut webp_buf, ImageFormat::WebP)
            .expect("encode webp");
        let webp_bytes = webp_buf.into_inner();
        let data_uri = format!(
            "data:image/webp;base64,{}",
            BASE64_STANDARD.encode(&webp_bytes)
        );

        let enc = bob_keys
            .encrypt_e2ee_text(&alice_keys.public_key_b64(), &data_uri)
            .expect("encrypt data uri");
        let msg_id = Uuid::new_v4();
        alice_chat
            .on_incoming_direct_message(
                msg_id,
                bob_id,
                alice_id,
                MessageType::Image,
                &enc.ciphertext_b64,
                &enc.nonce_b64,
                Some(&bob_keys.public_key_b64()),
                Utc::now().to_rfc3339(),
            )
            .await;

        let cached = alice_db
            .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
            .expect("read sqlite");
        assert_eq!(cached.len(), 1);
        assert!(cached[0].content.is_empty());
        assert_eq!(cached[0].image_media_ids.len(), 1);
        let file_uri = &cached[0].image_media_ids[0];
        assert!(file_uri.starts_with("file://"));
        assert!(!file_uri.contains("base64"));

        let expected_stem = crate::storage::media_cache::hashed_chat_media_stem(&msg_id.to_string());
        let expected_path = dir_alice.join("chat_media").join(format!("{expected_stem}.webp"));
        assert!(expected_path.is_file());
        assert_eq!(
            std::fs::read(&expected_path).expect("read cached webp"),
            webp_bytes
        );

        let _ = std::fs::remove_dir_all(dir_alice);
        let _ = std::fs::remove_dir_all(dir_bob);
    }
}
