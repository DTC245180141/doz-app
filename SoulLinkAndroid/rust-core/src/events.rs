use std::{
    collections::HashMap,
    sync::{
        Arc, Mutex, RwLock,
        atomic::{AtomicU64, AtomicUsize, Ordering},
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

const EVENT_BUS_CAPACITY: usize = 512;

fn is_transient_event(event: &CoreEvent) -> bool {
    matches!(
        event,
        CoreEvent::TypingChanged { .. }
            | CoreEvent::PresenceUpdated { .. }
            | CoreEvent::LiveHeartReceived { .. }
            | CoreEvent::LiveRoomUpdated { .. }
            | CoreEvent::LiveChatReceived { .. }
            | CoreEvent::LiveViewerJoined { .. }
    )
}

fn decrement_saturating(counter: &AtomicUsize) {
    let mut cur = counter.load(Ordering::Acquire);
    while cur > 0 {
        match counter.compare_exchange_weak(
            cur,
            cur - 1,
            Ordering::AcqRel,
            Ordering::Acquire,
        ) {
            Ok(_) => break,
            Err(next) => cur = next,
        }
    }
}

fn lock_unpoisoned<T>(mutex: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|err| err.into_inner())
}

fn read_unpoisoned<T>(lock: &RwLock<T>) -> std::sync::RwLockReadGuard<'_, T> {
    lock.read().unwrap_or_else(|err| err.into_inner())
}

fn write_unpoisoned<T>(lock: &RwLock<T>) -> std::sync::RwLockWriteGuard<'_, T> {
    lock.write().unwrap_or_else(|err| err.into_inner())
}

/// Thread-safe, strictly FIFO non-blocking event bus that invokes FFI callbacks on a dedicated
/// background thread while never holding any Rust locks across the FFI boundary or blocking Tokio workers.
pub struct CoreEventBus {
    next_id: AtomicU64,
    dropped_transient_count: AtomicU64,
    pending_count: Arc<AtomicUsize>,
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
        let pending_count = Arc::new(AtomicUsize::new(0));
        let (tx, rx) = mpsc::channel::<DispatchCommand>();
        let worker_listeners = Arc::clone(&listeners);
        let worker_pending = Arc::clone(&pending_count);

        let worker = thread::Builder::new()
            .name("meyin-evt".to_string())
            .spawn(move || {
                while let Ok(cmd) = rx.recv() {
                    match cmd {
                        DispatchCommand::Event(event) => {
                            decrement_saturating(&worker_pending);
                            let snapshot: Vec<Arc<dyn CoreEventListener>> =
                                lock_unpoisoned(&worker_listeners)
                                    .iter()
                                    .map(|(_, cb)| Arc::clone(cb))
                                    .collect();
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
            dropped_transient_count: AtomicU64::new(0),
            pending_count,
            listeners,
            active_diagnostics: RwLock::new(HashMap::new()),
            tx: Mutex::new(Some(tx)),
            worker: Mutex::new(worker),
        }
    }

    pub fn register_listener(&self, listener: Box<dyn CoreEventListener>) -> u64 {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let shared: Arc<dyn CoreEventListener> = Arc::from(listener);
        lock_unpoisoned(&self.listeners).push((id, shared));
        id
    }

    pub fn unregister_listener(&self, listener_id: u64) {
        lock_unpoisoned(&self.listeners).retain(|(id, _)| *id != listener_id);
    }

    pub fn emit(&self, event: CoreEvent) {
        let transient = is_transient_event(&event);
        let current_pending = self.pending_count.load(Ordering::Acquire);
        if transient && current_pending >= EVENT_BUS_CAPACITY {
            let total = self.dropped_transient_count.fetch_add(1, Ordering::Relaxed) + 1;
            if total == 1 || total.is_multiple_of(50) {
                tracing::debug!(
                    dropped_total = total,
                    pending = current_pending,
                    "Meyin event bus saturated; dropped transient event without blocking"
                );
            }
            return;
        }
        let sender = lock_unpoisoned(&self.tx).clone();
        let Some(sender) = sender else {
            return;
        };
        let next_pending = self.pending_count.fetch_add(1, Ordering::AcqRel) + 1;
        if !transient && next_pending == EVENT_BUS_CAPACITY + 1 {
            tracing::warn!(
                pending = next_pending,
                "Meyin event bus queue exceeded soft capacity; enqueuing critical event non-blockingly"
            );
        }
        if sender
            .send(DispatchCommand::Event(Box::new(event)))
            .is_err()
        {
            decrement_saturating(&self.pending_count);
        }
    }

    pub fn raise_diagnostic(&self, error: CoreDiagnosticError) {
        write_unpoisoned(&self.active_diagnostics).insert(error.scope, error.clone());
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
        let removed = write_unpoisoned(&self.active_diagnostics)
            .remove(&scope)
            .is_some();
        if removed {
            self.emit(CoreEvent::DiagnosticErrorCleared { scope });
        }
    }

    pub fn clear_all_diagnostics(&self) {
        let scopes: Vec<DiagnosticScope> = write_unpoisoned(&self.active_diagnostics)
            .drain()
            .map(|(k, _)| k)
            .collect();
        for scope in scopes {
            self.emit(CoreEvent::DiagnosticErrorCleared { scope });
        }
    }

    pub fn active_diagnostic(&self, scope: DiagnosticScope) -> Option<CoreDiagnosticError> {
        read_unpoisoned(&self.active_diagnostics)
            .get(&scope)
            .cloned()
    }

    pub fn active_diagnostics(&self) -> Vec<CoreDiagnosticError> {
        let mut items: Vec<CoreDiagnosticError> = read_unpoisoned(&self.active_diagnostics)
            .values()
            .cloned()
            .collect();
        items.sort_by_key(|item| item.timestamp_ms);
        items
    }

    #[cfg(test)]
    pub fn flush(&self) {
        let (done_tx, done_rx) = mpsc::channel();
        if let Some(sender) = lock_unpoisoned(&self.tx).clone() {
            let _ = sender.send(DispatchCommand::Flush(done_tx));
        }
        let _ = done_rx.recv();
    }
}

impl Drop for CoreEventBus {
    fn drop(&mut self) {
        if let Some(sender) = lock_unpoisoned(&self.tx).take() {
            let _ = sender.send(DispatchCommand::Shutdown);
        }
        if let Some(handle) = lock_unpoisoned(&self.worker).take() {
            if handle.thread().id() == thread::current().id() {
                tracing::warn!("Prevented self-join in CoreEventBus::drop");
            } else {
                let _ = handle.join();
            }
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
