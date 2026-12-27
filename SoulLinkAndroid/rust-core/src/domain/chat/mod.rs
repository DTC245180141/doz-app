mod crypto;
mod db;
mod helpers;
mod models;
mod sync;

pub use helpers::{build_message_preview, group_entry_dto_to_record, group_record_to_cache_message};
pub use models::*;
use helpers::mark_item_recalled;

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

use crate::{
    ArchivedConversationRecord, GroupFeedEntryRecord, MessageRecord,
    domain::crypto::{DirectE2eeEnvelope, IdentityKeyPair, is_valid_x25519_public_key_b64},
    error::{AppError, CoreDiagnosticError, DiagnosticScope},
    events::{CoreEvent, CoreEventBus},
    network::client::CoreHttpContext,
    storage::{LocalCacheDb, messages_repo::RawCiphertextMeta},
};

pub(super) const MAX_CACHED_THREADS_IN_RAM: usize = 32;
pub(super) const MAX_MESSAGES_PER_THREAD_IN_RAM: usize = 200;

/// Self-contained E2EE Chat & Message Lifecycle engine inside Rust Core.
/// Owns encryption/decryption, SQLite WAL persistence, optimistic reconciliation,
/// archive state, recall state, and CoreEvent pushing.
pub struct ChatDomainService {
    pub(super) identity: Arc<IdentityKeyPair>,
    pub(super) http_ctx: Arc<CoreHttpContext>,
    pub(super) local_cache: LocalCacheDb,
    pub(super) event_bus: Arc<CoreEventBus>,
    pub(super) chat_media_dir: RwLock<PathBuf>,
    pub(super) threads: RwLock<HashMap<String, Vec<ChatMessageItem>>>,
    pub(super) thread_lru: RwLock<std::collections::VecDeque<String>>,
    pub(super) typing: RwLock<HashMap<String, Option<String>>>,
    pub(super) verified_peer_keys: RwLock<HashSet<String>>,
    pub(super) unread_messages_count: AtomicI64,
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
        if let Ok(mut guard) = self.thread_lru.write() {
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
            if let Ok(handle) = tokio::runtime::Handle::try_current() {
                handle.spawn_blocking(move || {
                    let _ = std::fs::remove_dir_all(&dir);
                });
            } else {
                let _ = std::fs::remove_dir_all(&dir);
            }
        }
        self.unread_messages_count.store(0, Ordering::Relaxed);
    }

    pub fn clear_threads_cache(&self) {
        if let Ok(mut guard) = self.threads.write() {
            guard.clear();
        }
        if let Ok(mut guard) = self.thread_lru.write() {
            guard.clear();
        }
    }
}

#[cfg(test)]
mod tests;
