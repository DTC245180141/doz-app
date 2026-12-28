pub mod call_machine;
pub mod event_pipeline;
pub mod ws_client;

use std::{
    collections::HashMap,
    sync::{Arc, Mutex},
};

use shared_types::{
    ConversationKind, WsClientMessage, WsEvent, direct_conversation_id, group_conversation_id,
};
use tokio::sync::mpsc;

use crate::{
    domain::{chat::ChatDomainService, state_store::FeedStateStore},
    error::AppError,
    events::{CoreEventBus, WsConnectionState},
    network::client::CoreHttpContext,
    realtime::{
        call_machine::CallStateMachine,
        event_pipeline::{
            EventPipelineDeps, PostUpdateDebouncer, process_ws_event, serialize_ws_client_message,
        },
        ws_client::{
            EventDispatchFn, InvalidateKickedSessionFn, InvalidateSessionFn, RefreshAuthFn,
            SignHeadersFn, SnapshotAuthFn, SyncClockFn, WsClient, WsRecoveryHooks,
        },
    },
    storage::LocalCacheDb,
};

fn ws_event_lane_key(ev: &WsEvent) -> String {
    match ev {
        WsEvent::NewMessage {
            sender_id,
            receiver_id,
            ..
        }
        | WsEvent::Typing {
            sender_id,
            receiver_id,
            ..
        }
        | WsEvent::MessageDelivered {
            sender_id,
            receiver_id,
            ..
        } => direct_conversation_id(*sender_id, *receiver_id),
        WsEvent::MessageRead {
            reader_id, peer_id, ..
        }
        | WsEvent::MessagesRead {
            reader_id, peer_id, ..
        } => direct_conversation_id(*reader_id, *peer_id),
        WsEvent::MessageRecalled {
            conversation_type,
            peer_id,
            group_id,
            sender_id,
            ..
        } => match conversation_type {
            ConversationKind::Direct => match peer_id {
                Some(pid) => direct_conversation_id(*sender_id, *pid),
                None => format!("direct_recall:{sender_id}"),
            },
            ConversationKind::Group => group_id
                .map(group_conversation_id)
                .unwrap_or_else(|| "__group_misc__".to_string()),
        },
        WsEvent::NewGroupMessage { entry } => group_conversation_id(entry.group_id),
        WsEvent::GroupTyping { group_id, .. } => group_conversation_id(*group_id),
        WsEvent::GroupCreatedOrUpdated { group } => group_conversation_id(group.id),
        WsEvent::MessageReactionUpdated {
            conversation_id, ..
        } => {
            let trimmed = conversation_id.trim();
            if trimmed.is_empty() {
                "__chat_misc__".to_string()
            } else {
                trimmed.to_string()
            }
        }
        WsEvent::ConversationCleared {
            conversation_type,
            group_id,
            conversation_id,
            ..
        } => match conversation_type {
            ConversationKind::Group => group_id
                .map(group_conversation_id)
                .unwrap_or_else(|| conversation_id.trim().to_string()),
            ConversationKind::Direct => {
                let trimmed = conversation_id.trim();
                if trimmed.is_empty() {
                    "__chat_misc__".to_string()
                } else {
                    trimmed.to_string()
                }
            }
        },
        WsEvent::CallInvite { .. }
        | WsEvent::CallAnswer { .. }
        | WsEvent::CallIceCandidate { .. }
        | WsEvent::CallIceRestart { .. }
        | WsEvent::CallReject { .. }
        | WsEvent::CallEnd { .. }
        | WsEvent::CallBusy { .. } => "__call_signaling__".to_string(),
        _ => "__global_social__".to_string(),
    }
}

const EVENT_LANE_CAPACITY: usize = 256;
const MAX_ACTIVE_EVENT_LANES: usize = 64;
const OVERFLOW_EVENT_LANE_KEY: &str = "__overflow_social__";
const EVENT_LANE_IDLE_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(120);

fn is_transient_ws_event(ev: &WsEvent) -> bool {
    matches!(
        ev,
        WsEvent::Typing { .. }
            | WsEvent::GroupTyping { .. }
            | WsEvent::PresenceUpdate { .. }
            | WsEvent::LiveHeartBurst { .. }
            | WsEvent::LiveRoomUpdated { .. }
            | WsEvent::LiveChatMessage { .. }
            | WsEvent::LiveViewerJoined { .. }
    )
}

/// Unified Realtime Coordinator owning the WebSocket State Machine, Call State Machine,
/// and direct Rust event pipeline (zero Kotlin polling loop).
pub struct RealtimeCoordinator {
    ws_client: Arc<WsClient>,
    call_machine: Arc<CallStateMachine>,
    pipeline_deps: Arc<EventPipelineDeps>,
    event_lanes: Arc<Mutex<HashMap<String, mpsc::Sender<WsEvent>>>>,
}

impl RealtimeCoordinator {
    pub fn new(
        chat_service: Arc<ChatDomainService>,
        feed_store: Arc<FeedStateStore>,
        http_ctx: Arc<CoreHttpContext>,
        local_cache: LocalCacheDb,
        event_bus: Arc<CoreEventBus>,
    ) -> Result<Self, AppError> {
        let tls_config =
            crate::network::tls_pinning::build_pinned_rustls_config(&*http_ctx.vault)?;
        let ws_client = Arc::new(WsClient::new_with_tls_and_cache(
            Arc::clone(&event_bus),
            Some(tls_config),
            Some(local_cache.clone()),
        ));
        let call_machine = Arc::new(CallStateMachine::new());
        let pipeline_deps = Arc::new(EventPipelineDeps {
            chat_service,
            feed_store,
            call_machine: Arc::clone(&call_machine),
            ws_client: Arc::clone(&ws_client),
            http_ctx,
            local_cache,
            event_bus,
            post_debouncer: Arc::new(PostUpdateDebouncer::default()),
        });
        Ok(Self {
            ws_client,
            call_machine,
            pipeline_deps,
            event_lanes: Arc::new(Mutex::new(HashMap::new())),
        })
    }

    pub fn connect(&self) {
        let http_ctx_auth = Arc::clone(&self.pipeline_deps.http_ctx);
        let snapshot_auth: SnapshotAuthFn = Arc::new(move || {
            let url = http_ctx_auth
                .api_base_url
                .read()
                .map(|g| g.clone())
                .unwrap_or_else(|_| http_ctx_auth.vault.api_base_url());
            let token = http_ctx_auth.current_bearer_token();
            (url, token, None, None)
        });

        let http_ctx_sign = Arc::clone(&self.pipeline_deps.http_ctx);
        let sign_fn: SignHeadersFn =
            Arc::new(move |method, path, body| http_ctx_sign.sign_zero_trust_bytes(method, path, body));

        let http_ctx_refresh = Arc::clone(&self.pipeline_deps.http_ctx);
        let refresh_auth: RefreshAuthFn = Arc::new(move |stale_token| {
            let ctx = Arc::clone(&http_ctx_refresh);
            Box::pin(async move { ctx.try_refresh_access_token(stale_token.as_deref()).await })
        });

        let http_ctx_clock = Arc::clone(&self.pipeline_deps.http_ctx);
        let sync_clock: SyncClockFn = Arc::new(move |force| {
            let ctx = Arc::clone(&http_ctx_clock);
            Box::pin(async move {
                if !force && ctx.clock_synced.load(std::sync::atomic::Ordering::Relaxed) {
                    return Ok(ctx
                        .server_time_offset_secs
                        .load(std::sync::atomic::Ordering::Relaxed));
                }
                ctx.sync_server_time_offset().await
            })
        });

        let http_ctx_invalidate = Arc::clone(&self.pipeline_deps.http_ctx);
        let invalidate_session: InvalidateSessionFn = Arc::new(move |reason| {
            http_ctx_invalidate.clear_auth_tokens_and_emit_session_expired(reason);
        });

        let http_ctx_kicked = Arc::clone(&self.pipeline_deps.http_ctx);
        let invalidate_kicked_session: InvalidateKickedSessionFn = Arc::new(move |reason, req_token| {
            http_ctx_kicked.handle_session_kicked_new_device_for_token(reason, req_token, None, None);
        });

        let http_ctx_banned = Arc::clone(&self.pipeline_deps.http_ctx);
        let on_device_banned: InvalidateSessionFn = Arc::new(move |_reason| {
            http_ctx_banned.reset_login_grace_window();
            http_ctx_banned.clear_session_and_run_cleanup();
            let _ = http_ctx_banned
                .local_cache
                .remove_app_setting("e2ee.needs_key_backup");
        });

        let deps = Arc::clone(&self.pipeline_deps);
        let lanes = Arc::clone(&self.event_lanes);
        let on_event: EventDispatchFn = Arc::new(move |ev| {
            Self::dispatch_to_fifo_lane(&deps, &lanes, ev);
        });

        self.ws_client.ensure_started(
            snapshot_auth,
            sign_fn,
            WsRecoveryHooks {
                refresh_auth: Some(refresh_auth),
                sync_clock: Some(sync_clock),
                invalidate_session: Some(invalidate_session),
                invalidate_kicked_session: Some(invalidate_kicked_session),
                on_device_banned: Some(on_device_banned),
                app_version_code: Some(Arc::clone(&self.pipeline_deps.http_ctx.app_version_code)),
            },
            on_event,
        );
    }

    fn dispatch_to_fifo_lane(
        deps: &Arc<EventPipelineDeps>,
        lanes: &Arc<Mutex<HashMap<String, mpsc::Sender<WsEvent>>>>,
        ev: WsEvent,
    ) {
        let mut lane_key = ws_event_lane_key(&ev);
        let transient = is_transient_ws_event(&ev);
        let Ok(mut guard) = lanes.lock() else {
            return;
        };
        guard.retain(|_, tx| !tx.is_closed());
        if !guard.contains_key(&lane_key) && guard.len() >= MAX_ACTIVE_EVENT_LANES {
            lane_key = OVERFLOW_EVENT_LANE_KEY.to_string();
        }
        let mut pending_ev = ev;
        if let Some(tx) = guard.get(&lane_key) {
            match tx.try_send(pending_ev) {
                Ok(()) => return,
                Err(mpsc::error::TrySendError::Full(returned_ev)) => {
                    if transient {
                        tracing::debug!(lane = %lane_key, "Event lane full; dropped transient WS event");
                        return;
                    }
                    tracing::warn!(lane = %lane_key, "Event lane full; applying async backpressure for critical WS event");
                    let tx_clone = tx.clone();
                    drop(guard);
                    if let Ok(rt) = crate::runtime::core_runtime() {
                        rt.spawn(async move {
                            let _ = tx_clone.send(returned_ev).await;
                        });
                    }
                    return;
                }
                Err(mpsc::error::TrySendError::Closed(returned_ev)) => {
                    tracing::warn!(lane = %lane_key, "Event lane closed unexpectedly; recreating lane and retrying event");
                    guard.remove(&lane_key);
                    pending_ev = returned_ev;
                }
            }
        }
        let Ok(rt) = crate::runtime::core_runtime() else {
            return;
        };
        let (tx, mut rx) = mpsc::channel::<WsEvent>(EVENT_LANE_CAPACITY);
        let _ = tx.try_send(pending_ev);
        guard.insert(lane_key.clone(), tx);
        drop(guard);

        let worker_deps = Arc::clone(deps);
        let lanes_ref = Arc::clone(lanes);
        rt.spawn(async move {
            while let Ok(Some(next_ev)) =
                tokio::time::timeout(EVENT_LANE_IDLE_TIMEOUT, rx.recv()).await
            {
                process_ws_event(Arc::clone(&worker_deps), next_ev).await;
            }
            rx.close();
            while let Ok(rem_ev) = rx.try_recv() {
                process_ws_event(Arc::clone(&worker_deps), rem_ev).await;
            }
            if let Ok(mut g) = lanes_ref.lock()
                && g.get(&lane_key).is_some_and(mpsc::Sender::is_closed)
            {
                g.remove(&lane_key);
            }
        });
    }

    pub fn disconnect(&self) {
        self.ws_client.stop();
        self.call_machine.reset();
        if let Ok(mut guard) = self.event_lanes.lock() {
            guard.clear();
        }
    }

    pub fn notify_network_changed(&self) {
        self.ws_client.notify_network_changed();
    }

    pub fn is_connected(&self) -> bool {
        self.ws_client.is_connected()
    }

    pub fn connection_state(&self) -> WsConnectionState {
        self.ws_client.connection_state()
    }

    pub fn send_client_message(&self, msg: &WsClientMessage) -> Result<(), AppError> {
        let json = serialize_ws_client_message(msg)?;
        self.ws_client.send_json(json)
    }

    /// Sends call signaling (`CallInvite`/`CallAnswer`/`CallIceCandidate`/`CallEnd`...)
    /// without blocking the caller thread. If WebSocket is reconnecting, queues the wait-and-send
    /// asynchronously on the Tokio runtime to avoid ANRs across UniFFI.
    pub fn send_call_signal_message(&self, msg: &WsClientMessage) -> Result<(), AppError> {
        let json = serialize_ws_client_message(msg)?;
        if self.ws_client.is_connected() {
            return self.ws_client.send_json(json);
        }
        let ws_client = Arc::clone(&self.ws_client);
        let send_fut = async move {
            if let Err(err) = ws_client
                .send_json_wait(json, std::time::Duration::from_secs(10))
                .await
            {
                tracing::warn!("Failed to deliver deferred Meyin call signal over WS: {err}");
            }
        };
        if let Ok(handle) = tokio::runtime::Handle::try_current() {
            handle.spawn(send_fut);
            return Ok(());
        }
        let rt = crate::runtime::core_runtime()?;
        rt.spawn(send_fut);
        Ok(())
    }

    pub async fn send_client_message_wait(
        &self,
        msg: &WsClientMessage,
        wait_timeout: std::time::Duration,
    ) -> Result<(), AppError> {
        let json = serialize_ws_client_message(msg)?;
        self.ws_client.send_json_wait(json, wait_timeout).await
    }

    pub fn call_machine(&self) -> &CallStateMachine {
        &self.call_machine
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::Utc;
    use shared_types::{EncryptedPacket, EncryptionAlgorithm, MessageType};
    use uuid::Uuid;

    #[test]
    fn fifo_lane_key_groups_direct_message_recall_and_delivery_together() {
        let a = Uuid::new_v4();
        let b = Uuid::new_v4();
        let new_ev = WsEvent::NewMessage {
            id: Uuid::new_v4(),
            sender_id: a,
            receiver_id: b,
            msg_type: MessageType::Text,
            packet: EncryptedPacket {
                ciphertext: "ct".to_string(),
                nonce: "nn".to_string(),
                sender_public_key: None,
                algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
            },
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
            created_at: Utc::now(),
        };
        let deliv_ev = WsEvent::MessageDelivered {
            message_id: Uuid::new_v4(),
            conversation_id: direct_conversation_id(a, b),
            sender_id: a,
            receiver_id: b,
            delivered_at: Utc::now(),
        };
        let recall_ev = WsEvent::MessageRecalled {
            message_id: Uuid::new_v4(),
            conversation_type: ConversationKind::Direct,
            peer_id: Some(b),
            group_id: None,
            sender_id: a,
            recalled_at: Utc::now(),
        };
        let lane = direct_conversation_id(a, b);
        assert_eq!(ws_event_lane_key(&new_ev), lane);
        assert_eq!(ws_event_lane_key(&deliv_ev), lane);
        assert_eq!(ws_event_lane_key(&recall_ev), lane);
    }
}
