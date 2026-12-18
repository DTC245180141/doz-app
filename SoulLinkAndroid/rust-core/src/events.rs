use std::{
    collections::HashMap,
    sync::{
        Arc, Mutex, RwLock,
        atomic::{AtomicU64, Ordering},
        mpsc,
    },
    thread,
};

use crate::{
    ArchivedConversationRecord, CallSignalRecord, ChatThreadState, CoupleDashboardRecord,
    FeedPostRecord, GroupFeedEntryRecord, GroupSummaryRecord, MessageRecord, NotificationRecord,
    error::{CoreDiagnosticError, DiagnosticScope},
};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SystemNotificationRecord {
    pub id: String,
    pub user_id: String,
    pub category: String,
    pub title: String,
    pub body: String,
    pub metadata_json: String,
    pub is_read: bool,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SystemNotificationsFeedRecord {
    pub notifications: Vec<SystemNotificationRecord>,
    pub unread_count: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LiveRoomRecord {
    pub id: String,
    pub host_user_id: String,
    pub host_username: String,
    pub host_display_name: String,
    pub host_avatar_url: Option<String>,
    pub host_is_verified_real_user: bool,
    pub title: String,
    pub viewer_count: i32,
    pub like_count: i64,
    pub started_at: String,
    pub is_active: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LiveChatMessageRecord {
    pub room_id: String,
    pub sender_id: String,
    pub sender_name: String,
    pub sender_avatar: Option<String>,
    pub text: String,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum WsConnectionState {
    Disconnected {
        endpoint: String,
        reason: String,
    },
    Connecting {
        endpoint: String,
    },
    Reconnecting {
        endpoint: String,
        attempt: u32,
        backoff_ms: u64,
        reason: String,
    },
    Connected {
        endpoint: String,
    },
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MilestoneCelebrationRecord {
    pub milestone_days: i64,
    pub emoji: String,
    pub title: String,
    pub anniversary_years: Option<i32>,
    pub headline: String,
    pub body: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FeedStateRecord {
    pub feed_posts: Vec<FeedPostRecord>,
    pub bookmarked_posts: Vec<FeedPostRecord>,
    pub liked_posts: Vec<FeedPostRecord>,
}

/// Strongly-typed push events emitted from Rust Core to Kotlin ViewModel / SwiftUI Observable.
#[derive(Debug, Clone, uniffi::Enum)]
pub enum CoreEvent {
    WsConnectionChanged {
        state: WsConnectionState,
    },
    DirectMessageReceived {
        peer_id: String,
        message: MessageRecord,
        reconciled_local_id: Option<String>,
        unread_messages_count: i64,
    },
    GroupMessageReceived {
        group_id: String,
        entry: GroupFeedEntryRecord,
        updated_group: Option<GroupSummaryRecord>,
    },
    ChatThreadUpdated {
        thread: ChatThreadState,
    },
    ArchivedConversationsUpdated {
        conversations: Vec<ArchivedConversationRecord>,
    },
    GroupSummaryUpdated {
        group: GroupSummaryRecord,
    },
    MessageRecalled {
        conversation_type: String,
        target_id: String,
        message_id: String,
    },
    TypingChanged {
        conversation_type: String,
        target_id: String,
        sender_name: Option<String>,
        is_typing: bool,
    },
    PresenceUpdated {
        user_id: String,
        is_online: bool,
    },
    CoupleDashboardUpdated {
        dashboard: CoupleDashboardRecord,
        pending_celebration: Option<MilestoneCelebrationRecord>,
    },
    CoupleLifecycleNotified {
        actor_id: Option<String>,
        message: Option<String>,
    },
    FeedSnapshotUpdated {
        snapshot: FeedStateRecord,
    },
    NotificationReceived {
        notification: NotificationRecord,
        unread_notifications_count: i64,
    },
    SystemNotificationReceived {
        notification: SystemNotificationRecord,
    },
    LiveRoomUpdated {
        room_id: String,
        viewer_count: i32,
        like_count: i64,
        is_active: bool,
    },
    LiveChatReceived {
        message: LiveChatMessageRecord,
    },
    LiveHeartReceived {
        room_id: String,
        sender_id: String,
        like_count: i64,
    },
    LiveViewerJoined {
        room_id: String,
        viewer_id: String,
    },
    LiveOfferReceived {
        room_id: String,
        from_user_id: String,
        sdp: String,
    },
    LiveAnswerReceived {
        room_id: String,
        from_user_id: String,
        sdp: String,
    },
    LiveIceCandidateReceived {
        room_id: String,
        from_user_id: String,
        candidate: String,
        sdp_mid: Option<String>,
        sdp_mline_index: i32,
    },
    LiveRoomStarted {
        room: LiveRoomRecord,
    },
    LiveRoomEnded {
        room_id: String,
        host_user_id: String,
    },
    CallSignalingReceived {
        signal: CallSignalRecord,
        auto_busy_sent: bool,
    },
    DiagnosticErrorRaised {
        error: CoreDiagnosticError,
    },
    DiagnosticErrorCleared {
        scope: DiagnosticScope,
    },
    SessionExpired {
        reason: String,
    },
    SessionKickedNewDevice {
        reason: String,
        new_device_model: Option<String>,
        kicked_at: Option<String>,
    },
    AppVersionOutdated {
        min_supported_version_code: i32,
        latest_version_code: i32,
        update_url: String,
        message: String,
    },
    DeviceBanned {
        reason: String,
    },
}

/// UniFFI callback interface implemented on Android (Kotlin) and iOS (Swift) to receive
/// push updates without polling loops.
#[uniffi::export(callback_interface)]
pub trait CoreEventListener: Send + Sync {
    fn on_core_event(&self, event: CoreEvent);
}

enum DispatchCommand {
    Event(Box<CoreEvent>),
    #[cfg(test)]
    Flush(mpsc::Sender<()>),
    Shutdown,
}

type ListenerEntry = (u64, Arc<dyn CoreEventListener>);

/// Thread-safe, strictly FIFO event bus that invokes FFI callbacks on a dedicated
/// background thread while never holding any Rust locks across the FFI boundary.
pub struct CoreEventBus {
    next_id: AtomicU64,
    listeners: Arc<Mutex<Vec<ListenerEntry>>>,
    active_diagnostics: RwLock<HashMap<DiagnosticScope, CoreDiagnosticError>>,
    tx: Mutex<Option<mpsc::Sender<DispatchCommand>>>,
    worker: Mutex<Option<thread::JoinHandle<()>>>,
}

impl Default for CoreEventBus {
    fn default() -> Self {
        Self::new()
    }
}

impl CoreEventBus {
    pub fn new() -> Self {
        let listeners: Arc<Mutex<Vec<ListenerEntry>>> = Arc::new(Mutex::new(Vec::new()));
        let (tx, rx) = mpsc::channel::<DispatchCommand>();
        let worker_listeners = Arc::clone(&listeners);

        let worker = thread::Builder::new()
            .name("soullink-evt".to_string())
            .spawn(move || {
                while let Ok(cmd) = rx.recv() {
                    match cmd {
                        DispatchCommand::Event(event) => {
                            let snapshot: Vec<Arc<dyn CoreEventListener>> =
                                match worker_listeners.lock() {
                                    Ok(guard) => {
                                        guard.iter().map(|(_, cb)| Arc::clone(cb)).collect()
                                    }
                                    Err(poisoned) => poisoned
                                        .into_inner()
                                        .iter()
                                        .map(|(_, cb)| Arc::clone(cb))
                                        .collect(),
                                };
                            for cb in snapshot {
                                cb.on_core_event((*event).clone());
                            }
                        }
                        #[cfg(test)]
                        DispatchCommand::Flush(done) => {
                            let _ = done.send(());
                        }
                        DispatchCommand::Shutdown => break,
                    }
                }
            })
            .ok();

        Self {
            next_id: AtomicU64::new(1),
            listeners,
            active_diagnostics: RwLock::new(HashMap::new()),
            tx: Mutex::new(Some(tx)),
            worker: Mutex::new(worker),
        }
    }

    pub fn register_listener(&self, listener: Box<dyn CoreEventListener>) -> u64 {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let shared: Arc<dyn CoreEventListener> = Arc::from(listener);
        if let Ok(mut guard) = self.listeners.lock() {
            guard.push((id, shared));
        }
        id
    }

    pub fn unregister_listener(&self, listener_id: u64) {
        if let Ok(mut guard) = self.listeners.lock() {
            guard.retain(|(id, _)| *id != listener_id);
        }
    }

    pub fn emit(&self, event: CoreEvent) {
        if let Ok(guard) = self.tx.lock()
            && let Some(sender) = guard.as_ref()
        {
            let _ = sender.send(DispatchCommand::Event(Box::new(event)));
        }
    }

    pub fn raise_diagnostic(&self, error: CoreDiagnosticError) {
        if let Ok(mut guard) = self.active_diagnostics.write() {
            guard.insert(error.scope, error.clone());
        }
        tracing::warn!(
            scope = ?error.scope,
            status = ?error.http_status,
            code = %error.error_code,
            endpoint = %error.endpoint_url,
            "Diagnostic error raised: {}",
            error.message
        );
        self.emit(CoreEvent::DiagnosticErrorRaised { error });
    }

    pub fn clear_diagnostic(&self, scope: DiagnosticScope) {
        let removed = self
            .active_diagnostics
            .write()
            .ok()
            .and_then(|mut guard| guard.remove(&scope))
            .is_some();
        if removed {
            self.emit(CoreEvent::DiagnosticErrorCleared { scope });
        }
    }

    pub fn clear_all_diagnostics(&self) {
        let scopes: Vec<DiagnosticScope> = self
            .active_diagnostics
            .write()
            .ok()
            .map(|mut guard| guard.drain().map(|(k, _)| k).collect())
            .unwrap_or_default();
        for scope in scopes {
            self.emit(CoreEvent::DiagnosticErrorCleared { scope });
        }
    }

    pub fn active_diagnostic(&self, scope: DiagnosticScope) -> Option<CoreDiagnosticError> {
        self.active_diagnostics
            .read()
            .ok()
            .and_then(|guard| guard.get(&scope).cloned())
    }

    pub fn active_diagnostics(&self) -> Vec<CoreDiagnosticError> {
        let mut items: Vec<CoreDiagnosticError> = self
            .active_diagnostics
            .read()
            .ok()
            .map(|guard| guard.values().cloned().collect())
            .unwrap_or_default();
        items.sort_by_key(|item| item.timestamp_ms);
        items
    }

    #[cfg(test)]
    pub fn flush(&self) {
        let (done_tx, done_rx) = mpsc::channel();
        if let Ok(guard) = self.tx.lock()
            && let Some(sender) = guard.as_ref()
        {
            let _ = sender.send(DispatchCommand::Flush(done_tx));
        }
        let _ = done_rx.recv();
    }
}

impl Drop for CoreEventBus {
    fn drop(&mut self) {
        if let Ok(mut guard) = self.tx.lock()
            && let Some(sender) = guard.take()
        {
            let _ = sender.send(DispatchCommand::Shutdown);
        }
        if let Ok(mut guard) = self.worker.lock()
            && let Some(handle) = guard.take()
        {
            let _ = handle.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    struct RecordingListener {
        events: Arc<Mutex<Vec<CoreEvent>>>,
    }

    impl CoreEventListener for RecordingListener {
        fn on_core_event(&self, event: CoreEvent) {
            if let Ok(mut guard) = self.events.lock() {
                guard.push(event);
            }
        }
    }

    #[test]
    fn event_bus_pushes_diagnostic_raise_and_clear_in_fifo_order() {
        let bus = CoreEventBus::new();
        let captured = Arc::new(Mutex::new(Vec::new()));
        let listener_id = bus.register_listener(Box::new(RecordingListener {
            events: Arc::clone(&captured),
        }));

        let err = CoreDiagnosticError::new(
            DiagnosticScope::Bookmarks,
            Some(404),
            "ERR_NOT_FOUND",
            "https://api.soullink.test/api/v1/users/me/bookmarks",
            "Endpoint bookmarks không tồn tại",
            "HTTP 404 Not Found",
        );

        bus.raise_diagnostic(err);
        assert_eq!(bus.active_diagnostics().len(), 1);
        bus.clear_diagnostic(DiagnosticScope::Bookmarks);
        assert!(bus.active_diagnostics().is_empty());

        bus.flush();
        bus.unregister_listener(listener_id);

        let guard = captured.lock().expect("lock captured");
        assert_eq!(guard.len(), 2);
        match &guard[0] {
            CoreEvent::DiagnosticErrorRaised { error } => {
                assert_eq!(error.scope, DiagnosticScope::Bookmarks);
                assert_eq!(error.http_status, Some(404));
                assert_eq!(error.error_code, "ERR_NOT_FOUND");
            }
            other => panic!("unexpected first event: {other:?}"),
        }
        assert!(matches!(
            &guard[1],
            CoreEvent::DiagnosticErrorCleared {
                scope: DiagnosticScope::Bookmarks
            }
        ));
    }
}
