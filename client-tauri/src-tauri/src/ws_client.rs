use std::{
    sync::{
        Arc,
        atomic::{AtomicBool, AtomicU64, Ordering},
    },
    time::{Duration, Instant},
};

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use chrono::{DateTime, Utc};
use futures_util::{SinkExt, StreamExt};
use serde::Serialize;
use shared_types::{MessageType, PresenceStatus, WsClientMessage, WsEvent};
use tauri::{AppHandle, Emitter};
use tokio::sync::{Mutex, mpsc};
use tokio_tungstenite::{connect_async, tungstenite::Message as WsMessage};
use uuid::Uuid;

use crate::{
    ai_moderator::{AiModeratorState, ModerationResult},
    api_client::ApiClient,
    crypto_identity::{CryptoIdentity, SessionStore},
    e2ee_engine,
    local_db::{LocalDb, LocalMessage},
};

const HEARTBEAT_INTERVAL: Duration = Duration::from_secs(15);
const INITIAL_BACKOFF_SECS: u64 = 1;
const MAX_BACKOFF_SECS: u64 = 15;
const LATENCY_UNKNOWN: u64 = u64::MAX;

#[derive(Debug, Clone, Serialize)]
pub struct TypingUiEvent {
    pub sender_id: Uuid,
    pub is_typing: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct PresenceUiEvent {
    pub user_id: Uuid,
    pub is_online: bool,
    pub last_seen_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize)]
pub struct WsStatusUiEvent {
    pub connected: bool,
    /// `"ONLINE"`, `"RECONNECTING"`, or `"OFFLINE"`
    pub status: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub latency_ms: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub retry_in_secs: Option<u64>,
    pub outbox_pending: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct OutboxReconciledUiEvent {
    pub replaced_local_id: Uuid,
    pub message: LocalMessage,
}

#[derive(Debug, Clone, Serialize)]
pub struct MessagesReadUiEvent {
    pub reader_id: Uuid,
    pub peer_id: Uuid,
    pub read_at: DateTime<Utc>,
}

struct ActiveWsHandle {
    outbound_tx: mpsc::Sender<WsClientMessage>,
    abort_handle: tokio::task::AbortHandle,
}

pub struct WsManager {
    active: Mutex<Option<ActiveWsHandle>>,
    connected: Arc<AtomicBool>,
    reconnecting: Arc<AtomicBool>,
    latency_ms: Arc<AtomicU64>,
}

impl Default for WsManager {
    fn default() -> Self {
        Self::new()
    }
}

impl WsManager {
    pub fn new() -> Self {
        Self {
            active: Mutex::new(None),
            connected: Arc::new(AtomicBool::new(false)),
            reconnecting: Arc::new(AtomicBool::new(false)),
            latency_ms: Arc::new(AtomicU64::new(LATENCY_UNKNOWN)),
        }
    }

    pub fn is_connected(&self) -> bool {
        self.connected.load(Ordering::Relaxed)
    }

    pub fn last_latency_ms(&self) -> Option<u64> {
        let raw = self.latency_ms.load(Ordering::Relaxed);
        if raw == LATENCY_UNKNOWN {
            None
        } else {
            Some(raw)
        }
    }

    pub fn status_snapshot(&self, local_db: &LocalDb) -> WsStatusUiEvent {
        let connected = self.connected.load(Ordering::Relaxed);
        let reconnecting = self.reconnecting.load(Ordering::Relaxed);
        let status = if connected {
            "ONLINE"
        } else if reconnecting {
            "RECONNECTING"
        } else {
            "OFFLINE"
        };
        WsStatusUiEvent {
            connected,
            status: status.to_string(),
            latency_ms: self.last_latency_ms(),
            retry_in_secs: None,
            outbox_pending: local_db.count_outbox().unwrap_or(0),
        }
    }

    pub async fn connect(
        &self,
        app_handle: AppHandle,
        api: Arc<ApiClient>,
        identity: Arc<CryptoIdentity>,
        session: Arc<SessionStore>,
        local_db: Arc<LocalDb>,
        moderator: Arc<AiModeratorState>,
    ) -> bool {
        let mut guard = self.active.lock().await;
        if guard.is_some() {
            let snapshot = self.status_snapshot(&local_db);
            let _ = app_handle.emit("chat://ws-status", snapshot.clone());
            return snapshot.connected;
        }

        let (outbound_tx, outbound_rx) = mpsc::channel::<WsClientMessage>(64);
        let connected_flag = Arc::clone(&self.connected);
        let reconnecting_flag = Arc::clone(&self.reconnecting);
        let latency_atomic = Arc::clone(&self.latency_ms);
        reconnecting_flag.store(true, Ordering::Relaxed);

        let task = tokio::spawn(run_ws_loop(
            app_handle,
            api,
            identity,
            session,
            local_db,
            moderator,
            connected_flag,
            reconnecting_flag,
            latency_atomic,
            outbound_rx,
        ));

        *guard = Some(ActiveWsHandle {
            outbound_tx,
            abort_handle: task.abort_handle(),
        });

        self.connected.load(Ordering::Relaxed)
    }

    pub async fn disconnect(&self) {
        let mut guard = self.active.lock().await;
        if let Some(handle) = guard.take() {
            handle.abort_handle.abort();
        }
        self.connected.store(false, Ordering::Relaxed);
        self.reconnecting.store(false, Ordering::Relaxed);
        self.latency_ms.store(LATENCY_UNKNOWN, Ordering::Relaxed);
    }

    pub async fn send(&self, msg: WsClientMessage) -> Result<(), String> {
        if !self.is_connected() {
            return Err("WebSocket is currently disconnected".to_string());
        }

        let sender = {
            let guard = self.active.lock().await;
            guard.as_ref().map(|h| h.outbound_tx.clone())
        };

        let Some(tx) = sender else {
            return Err("WebSocket is not connected".to_string());
        };

        tx.send(msg)
            .await
            .map_err(|_| "WebSocket outbound channel closed".to_string())
    }
}

fn emit_ws_status(
    app_handle: &AppHandle,
    local_db: &LocalDb,
    connected: bool,
    status: &str,
    latency_ms: Option<u64>,
    retry_in_secs: Option<u64>,
) {
    let outbox_pending = local_db.count_outbox().unwrap_or(0);
    let _ = app_handle.emit(
        "chat://ws-status",
        WsStatusUiEvent {
            connected,
            status: status.to_string(),
            latency_ms,
            retry_in_secs,
            outbox_pending,
        },
    );
}

#[allow(clippy::too_many_arguments)]
async fn run_ws_loop(
    app_handle: AppHandle,
    api: Arc<ApiClient>,
    identity: Arc<CryptoIdentity>,
    session: Arc<SessionStore>,
    local_db: Arc<LocalDb>,
    moderator: Arc<AiModeratorState>,
    connected_flag: Arc<AtomicBool>,
    reconnecting_flag: Arc<AtomicBool>,
    latency_atomic: Arc<AtomicU64>,
    mut outbound_rx: mpsc::Receiver<WsClientMessage>,
) {
    let mut backoff_secs = INITIAL_BACKOFF_SECS;

    loop {
        let access_token = match api.ensure_fresh_access_token().await {
            Some(token) => token,
            None => {
                connected_flag.store(false, Ordering::Relaxed);
                reconnecting_flag.store(false, Ordering::Relaxed);
                latency_atomic.store(LATENCY_UNKNOWN, Ordering::Relaxed);
                emit_ws_status(&app_handle, &local_db, false, "OFFLINE", None, Some(3));
                tokio::time::sleep(Duration::from_secs(3)).await;
                continue;
            }
        };

        reconnecting_flag.store(true, Ordering::Relaxed);

        let ws_request = match api.build_signed_ws_request(&access_token) {
            Ok(req) => req,
            Err(err) => {
                log::warn!("Cannot build signed WS upgrade request: {err}");
                emit_ws_status(
                    &app_handle,
                    &local_db,
                    false,
                    "RECONNECTING",
                    None,
                    Some(backoff_secs),
                );
                tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
                backoff_secs = (backoff_secs * 2).min(MAX_BACKOFF_SECS);
                continue;
            }
        };

        let connect_started = Instant::now();
        let ws_stream = match connect_async(ws_request).await {
            Ok((stream, _)) => {
                let handshake_ms =
                    u64::try_from(connect_started.elapsed().as_millis()).unwrap_or(0);
                backoff_secs = INITIAL_BACKOFF_SECS;
                connected_flag.store(true, Ordering::Relaxed);
                reconnecting_flag.store(false, Ordering::Relaxed);
                latency_atomic.store(handshake_ms, Ordering::Relaxed);
                emit_ws_status(
                    &app_handle,
                    &local_db,
                    true,
                    "ONLINE",
                    Some(handshake_ms),
                    None,
                );
                stream
            }
            Err(err) => {
                log::warn!("WebSocket connection failed (retry in {backoff_secs}s): {err}");
                connected_flag.store(false, Ordering::Relaxed);
                reconnecting_flag.store(true, Ordering::Relaxed);
                latency_atomic.store(LATENCY_UNKNOWN, Ordering::Relaxed);
                emit_ws_status(
                    &app_handle,
                    &local_db,
                    false,
                    "RECONNECTING",
                    None,
                    Some(backoff_secs),
                );
                tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
                backoff_secs = (backoff_secs * 2).min(MAX_BACKOFF_SECS);
                continue;
            }
        };

        let (mut ws_sink, mut ws_reader) = ws_stream.split();

        // Flush Offline SQLite Outbox Queue immediately in strict FIFO order on reconnect
        let outbox_items = {
            let db_clone = Arc::clone(&local_db);
            tokio::task::spawn_blocking(move || db_clone.list_outbox())
                .await
                .ok()
                .and_then(Result::ok)
                .unwrap_or_default()
        };

        let mut flush_failed = false;
        for item in outbox_items {
            let ws_msg = WsClientMessage::SendMessage {
                to_user_id: item.peer_id,
                msg_type: item.msg_type,
                ciphertext: item.ciphertext,
                nonce: item.nonce,
                file_url: None,
                file_name: None,
                file_size: None,
                mime_type: None,
            };
            if let Ok(json) = serde_json::to_string(&ws_msg) {
                if ws_sink.send(WsMessage::Text(json.into())).await.is_err() {
                    let db_retry = Arc::clone(&local_db);
                    let lid = item.local_id;
                    let _ = tokio::task::spawn_blocking(move || {
                        let _ = db_retry.increment_outbox_retry(lid);
                    })
                    .await;
                    flush_failed = true;
                    break;
                }
                let db_done = Arc::clone(&local_db);
                let lid = item.local_id;
                let _ = tokio::task::spawn_blocking(move || {
                    let _ = db_done.mark_outbox_dispatched(lid);
                })
                .await;
            }
        }

        if flush_failed {
            connected_flag.store(false, Ordering::Relaxed);
            reconnecting_flag.store(true, Ordering::Relaxed);
            emit_ws_status(
                &app_handle,
                &local_db,
                false,
                "RECONNECTING",
                None,
                Some(backoff_secs),
            );
            tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
            backoff_secs = (backoff_secs * 2).min(MAX_BACKOFF_SECS);
            continue;
        }

        // Refresh UI outbox count after successful flush
        let current_rtt = latency_atomic.load(Ordering::Relaxed);
        emit_ws_status(
            &app_handle,
            &local_db,
            true,
            "ONLINE",
            (current_rtt != LATENCY_UNKNOWN).then_some(current_rtt),
            None,
        );

        let mut heartbeat = tokio::time::interval(HEARTBEAT_INTERVAL);
        heartbeat.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
        // Consume initial immediate tick so the first Ping fires after 15s (or trigger fast ping)
        heartbeat.tick().await;

        let mut last_ping_sent: Option<Instant> = None;
        let mut awaiting_pong = false;

        loop {
            tokio::select! {
                maybe_outbound = outbound_rx.recv() => {
                    match maybe_outbound {
                        Some(msg) => {
                            if let Ok(json) = serde_json::to_string(&msg)
                                && ws_sink.send(WsMessage::Text(json.into())).await.is_err()
                            {
                                break;
                            }
                        }
                        None => return,
                    }
                }
                _ = heartbeat.tick() => {
                    // If previous Ping never got a Pong within 15s, connection is silently dead
                    if awaiting_pong {
                        log::warn!("WebSocket Pong timeout (15s) - forcing reconnect");
                        break;
                    }

                    let ping_payload = Utc::now().timestamp_millis().to_be_bytes().to_vec();
                    if ws_sink.send(WsMessage::Ping(ping_payload.into())).await.is_err() {
                        break;
                    }
                    last_ping_sent = Some(Instant::now());
                    awaiting_pong = true;

                    if let Ok(json) = serde_json::to_string(&WsClientMessage::Heartbeat)
                        && ws_sink.send(WsMessage::Text(json.into())).await.is_err()
                    {
                        break;
                    }
                }
                maybe_frame = ws_reader.next() => {
                    match maybe_frame {
                        Some(Ok(WsMessage::Text(text))) => {
                            handle_incoming_event(
                                &app_handle,
                                &api,
                                &identity,
                                &session,
                                &local_db,
                                &moderator,
                                text.as_str(),
                            )
                            .await;
                        }
                        Some(Ok(WsMessage::Ping(payload))) => {
                            if ws_sink.send(WsMessage::Pong(payload)).await.is_err() {
                                break;
                            }
                        }
                        Some(Ok(WsMessage::Pong(_))) => {
                            awaiting_pong = false;
                            if let Some(sent_at) = last_ping_sent.take() {
                                let rtt = u64::try_from(sent_at.elapsed().as_millis()).unwrap_or(0);
                                latency_atomic.store(rtt, Ordering::Relaxed);
                                emit_ws_status(
                                    &app_handle,
                                    &local_db,
                                    true,
                                    "ONLINE",
                                    Some(rtt),
                                    None,
                                );
                            }
                        }
                        Some(Ok(WsMessage::Close(_))) | None => break,
                        Some(Err(err)) => {
                            log::warn!("WebSocket read error: {err}");
                            break;
                        }
                        _ => {}
                    }
                }
            }
        }

        connected_flag.store(false, Ordering::Relaxed);
        reconnecting_flag.store(true, Ordering::Relaxed);
        latency_atomic.store(LATENCY_UNKNOWN, Ordering::Relaxed);
        emit_ws_status(
            &app_handle,
            &local_db,
            false,
            "RECONNECTING",
            None,
            Some(backoff_secs),
        );
        tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
        backoff_secs = (backoff_secs * 2).min(MAX_BACKOFF_SECS);
    }
}

async fn handle_incoming_event(
    app_handle: &AppHandle,
    api: &Arc<ApiClient>,
    identity: &Arc<CryptoIdentity>,
    session: &Arc<SessionStore>,
    local_db: &Arc<LocalDb>,
    moderator: &Arc<AiModeratorState>,
    raw_json: &str,
) {
    let Ok(event) = serde_json::from_str::<WsEvent>(raw_json) else {
        log::debug!("Ignored unrecognized WS event frame");
        return;
    };

    match event {
        WsEvent::SessionKickedNewDevice { .. } => {
            // Legacy desktop client does not handle multi-device session kick events.
        }
        WsEvent::NewMessage {
            id,
            sender_id,
            receiver_id,
            msg_type,
            packet,
            created_at,
            ..
        } => {
            let Ok(Some(my_user_id)) = session.current_user_id() else {
                return;
            };
            let peer_id = if sender_id == my_user_id {
                receiver_id
            } else {
                sender_id
            };

            let peer_pub_key = match resolve_peer_public_key(api, session, local_db, peer_id).await
            {
                Some(pk) => pk,
                None => {
                    log::warn!("Unable to resolve X25519 public key for peer {peer_id}");
                    return;
                }
            };

            let identity_clone = Arc::clone(identity);
            let moderator_clone = Arc::clone(moderator);
            let db_clone = Arc::clone(local_db);
            let packet_nonce = packet.nonce.clone();

            let decrypted_result = tokio::task::spawn_blocking(move || {
                decrypt_and_moderate_message(
                    &identity_clone,
                    &moderator_clone,
                    &peer_pub_key,
                    id,
                    peer_id,
                    sender_id,
                    receiver_id,
                    msg_type,
                    &packet.ciphertext,
                    &packet.nonce,
                    false,
                    created_at,
                )
            })
            .await;

            let Ok(Ok(local_msg)) = decrypted_result else {
                log::warn!("Failed to decrypt incoming E2EE message {id}");
                return;
            };

            let msg_for_db = local_msg.clone();
            let replaced_local_id = tokio::task::spawn_blocking(move || {
                let replaced = db_clone
                    .reconcile_pending_by_nonce(&packet_nonce)
                    .ok()
                    .flatten();
                let _ = db_clone.upsert_message(&msg_for_db);
                replaced
            })
            .await
            .ok()
            .flatten();

            if let Some(local_id) = replaced_local_id {
                let _ = app_handle.emit(
                    "chat://outbox-reconciled",
                    OutboxReconciledUiEvent {
                        replaced_local_id: local_id,
                        message: local_msg,
                    },
                );
            } else {
                let _ = app_handle.emit("chat://new-message", local_msg);
            }
        }
        WsEvent::Typing {
            sender_id,
            is_typing,
            ..
        } => {
            let _ = app_handle.emit(
                "chat://typing",
                TypingUiEvent {
                    sender_id,
                    is_typing,
                },
            );
        }
        WsEvent::PresenceUpdate {
            user_id,
            status,
            last_seen_at,
        } => {
            let is_online = status == PresenceStatus::Online;
            let db_clone = Arc::clone(local_db);
            let _ = tokio::task::spawn_blocking(move || {
                db_clone.update_peer_presence(user_id, is_online, last_seen_at)
            })
            .await;

            let _ = app_handle.emit(
                "chat://presence",
                PresenceUiEvent {
                    user_id,
                    is_online,
                    last_seen_at,
                },
            );
        }
        WsEvent::CouplePaired {
            couple_id,
            user_1_id,
            user_2_id,
            anniversary_date,
            status,
        } => {
            let _ = app_handle.emit(
                "couple://paired",
                serde_json::json!({
                    "couple_id": couple_id,
                    "user_1_id": user_1_id,
                    "user_2_id": user_2_id,
                    "anniversary_date": anniversary_date,
                    "status": status,
                }),
            );
        }
        WsEvent::CoupleUpdated {
            couple_id,
            couple_title,
            anniversary_date,
        } => {
            let _ = app_handle.emit(
                "couple://updated",
                serde_json::json!({
                    "couple_id": couple_id,
                    "couple_title": couple_title,
                    "anniversary_date": anniversary_date,
                }),
            );
        }
        WsEvent::CoupleBroken {
            couple_id,
            broken_by,
            broken_at,
        } => {
            let _ = app_handle.emit(
                "couple://broken",
                serde_json::json!({
                    "couple_id": couple_id,
                    "broken_by": broken_by,
                    "broken_at": broken_at,
                }),
            );
        }
        WsEvent::PostUpdated {
            post_id,
            author_id,
            action,
            updated_at,
        } => {
            let _ = app_handle.emit(
                "feed://post-updated",
                serde_json::json!({
                    "post_id": post_id,
                    "author_id": author_id,
                    "action": action,
                    "updated_at": updated_at,
                }),
            );
        }
        WsEvent::MessagesRead {
            reader_id,
            peer_id,
            read_at,
        }
        | WsEvent::MessageRead {
            reader_id,
            peer_id,
            read_at,
            ..
        } => {
            if let Ok(Some(my_user_id)) = session.current_user_id() {
                let (conv_peer_id, msg_sender_id) = if my_user_id == peer_id {
                    // The other user (`reader_id`) read messages sent by me
                    (reader_id, my_user_id)
                } else {
                    // Multi-device sync: I read messages sent by `peer_id`
                    (peer_id, peer_id)
                };
                let db_clone = Arc::clone(local_db);
                let _ = tokio::task::spawn_blocking(move || {
                    let _ = db_clone.mark_messages_read(conv_peer_id, msg_sender_id);
                })
                .await;
            }

            let _ = app_handle.emit(
                "chat://messages-read",
                MessagesReadUiEvent {
                    reader_id,
                    peer_id,
                    read_at,
                },
            );
        }
        WsEvent::MoodUpdated {
            user_id,
            emoji,
            status_text,
            updated_at,
        } => {
            let _ = app_handle.emit(
                "user://mood-updated",
                serde_json::json!({
                    "user_id": user_id,
                    "emoji": emoji,
                    "status_text": status_text,
                    "updated_at": updated_at,
                }),
            );
        }
        WsEvent::FriendRequestReceived {
            request_id,
            requester,
            relation_type,
            created_at,
        } => {
            let _ = app_handle.emit(
                "friends://request-received",
                serde_json::json!({
                    "request_id": request_id,
                    "requester": requester,
                    "relation_type": relation_type,
                    "created_at": created_at,
                }),
            );
        }
        WsEvent::FriendRequestAccepted {
            friendship_id,
            friend,
            relation_type,
            accepted_at,
        } => {
            let _ = app_handle.emit(
                "friends://request-accepted",
                serde_json::json!({
                    "friendship_id": friendship_id,
                    "friend": friend,
                    "relation_type": relation_type,
                    "accepted_at": accepted_at,
                }),
            );
        }
        WsEvent::FriendLocationUpdated {
            user_id,
            latitude,
            longitude,
            city_district,
            is_sharing_enabled,
            updated_at,
        } => {
            let _ = app_handle.emit(
                "friends://location-updated",
                serde_json::json!({
                    "user_id": user_id,
                    "latitude": latitude,
                    "longitude": longitude,
                    "city_district": city_district,
                    "is_sharing_enabled": is_sharing_enabled,
                    "updated_at": updated_at,
                }),
            );
        }
        WsEvent::CoupleLifecycleUpdated {
            couple_id,
            actor_id,
            status,
            total_love_days,
            message,
            updated_at,
        } => {
            let _ = app_handle.emit(
                "couple://lifecycle-updated",
                serde_json::json!({
                    "couple_id": couple_id,
                    "actor_id": actor_id,
                    "status": status,
                    "total_love_days": total_love_days,
                    "message": message,
                    "updated_at": updated_at,
                }),
            );
        }
        WsEvent::NewGroupMessage { entry } => {
            let _ = app_handle.emit("groups://new-message", entry);
        }
        WsEvent::GroupTyping {
            group_id,
            sender_id,
            sender_name,
            is_typing,
        } => {
            let _ = app_handle.emit(
                "groups://typing",
                serde_json::json!({
                    "group_id": group_id,
                    "sender_id": sender_id,
                    "sender_name": sender_name,
                    "is_typing": is_typing,
                }),
            );
        }
        WsEvent::GroupCreatedOrUpdated { group } => {
            let _ = app_handle.emit("groups://updated", group);
        }
        WsEvent::MessageRecalled { .. }
        | WsEvent::MessageDelivered { .. }
        | WsEvent::ConversationCleared { .. } => {}
        WsEvent::NotificationReceived { notification } => {
            let _ = app_handle.emit("notifications://received", notification);
        }
        WsEvent::CallInvite {
            call_id,
            caller_id,
            caller_name,
            caller_avatar,
            is_video,
            sdp_offer,
        } => {
            let _ = app_handle.emit(
                "call://invite",
                serde_json::json!({
                    "call_id": call_id,
                    "caller_id": caller_id,
                    "caller_name": caller_name,
                    "caller_avatar": caller_avatar,
                    "is_video": is_video,
                    "sdp_offer": sdp_offer,
                }),
            );
        }
        WsEvent::CallAnswer {
            call_id,
            responder_id,
            sdp_answer,
        } => {
            let _ = app_handle.emit(
                "call://answer",
                serde_json::json!({
                    "call_id": call_id,
                    "responder_id": responder_id,
                    "sdp_answer": sdp_answer,
                }),
            );
        }
        WsEvent::CallIceCandidate {
            call_id,
            sender_id,
            candidate,
            sdp_mid,
            sdp_mline_index,
        } => {
            let _ = app_handle.emit(
                "call://ice-candidate",
                serde_json::json!({
                    "call_id": call_id,
                    "sender_id": sender_id,
                    "candidate": candidate,
                    "sdp_mid": sdp_mid,
                    "sdp_mline_index": sdp_mline_index,
                }),
            );
        }
        WsEvent::CallReject {
            call_id,
            sender_id,
            duration_sec,
        } => {
            let _ = app_handle.emit(
                "call://reject",
                serde_json::json!({
                    "call_id": call_id,
                    "sender_id": sender_id,
                    "duration_sec": duration_sec,
                }),
            );
        }
        WsEvent::CallEnd {
            call_id,
            sender_id,
            duration_sec,
        } => {
            let _ = app_handle.emit(
                "call://end",
                serde_json::json!({
                    "call_id": call_id,
                    "sender_id": sender_id,
                    "duration_sec": duration_sec,
                }),
            );
        }
        WsEvent::CallBusy {
            call_id,
            sender_id,
            duration_sec,
        } => {
            let _ = app_handle.emit(
                "call://busy",
                serde_json::json!({
                    "call_id": call_id,
                    "sender_id": sender_id,
                    "duration_sec": duration_sec,
                }),
            );
        }
        WsEvent::MessageReactionUpdated { .. } => {}
    }
}

pub async fn resolve_peer_public_key(
    api: &Arc<ApiClient>,
    _session: &Arc<SessionStore>,
    local_db: &Arc<LocalDb>,
    peer_id: Uuid,
) -> Option<String> {
    let db_lookup = Arc::clone(local_db);
    if let Ok(Ok(Some(peer))) =
        tokio::task::spawn_blocking(move || db_lookup.get_peer(peer_id)).await
    {
        return Some(peer.public_key_x25519);
    }

    let access_token = api.ensure_fresh_access_token().await?;
    let resp = api.get_user_contact(&access_token, peer_id).await;
    let peer = resp.data?;
    let pub_key = peer.public_key_x25519.clone();

    let db_save = Arc::clone(local_db);
    let _ = tokio::task::spawn_blocking(move || db_save.upsert_peer(&peer)).await;
    Some(pub_key)
}

#[allow(clippy::too_many_arguments)]
pub fn decrypt_and_moderate_message(
    identity: &CryptoIdentity,
    moderator: &AiModeratorState,
    peer_public_key_b64: &str,
    id: Uuid,
    peer_id: Uuid,
    sender_id: Uuid,
    receiver_id: Uuid,
    msg_type: MessageType,
    ciphertext_b64: &str,
    nonce_b64: &str,
    is_read: bool,
    created_at: DateTime<Utc>,
) -> Result<LocalMessage, String> {
    let (plaintext, moderation) = if matches!(msg_type, MessageType::CallLog)
        || (matches!(msg_type, MessageType::System) && nonce_b64 == "CALL_LOG")
    {
        (
            ciphertext_b64.to_string(),
            ModerationResult::safe("call_log", false),
        )
    } else {
        let shared_key = e2ee_engine::derive_shared_key(identity, peer_public_key_b64)
            .map_err(|err| err.to_string())?;

        match msg_type {
            MessageType::Image => {
                let webp_bytes = e2ee_engine::decrypt_bytes(&shared_key, ciphertext_b64, nonce_b64)
                    .map_err(|err| err.to_string())?;
                let moderation = moderator.scan_received_image_bytes(&webp_bytes);
                let data_uri = format!(
                    "data:image/webp;base64,{}",
                    BASE64_STANDARD.encode(&webp_bytes)
                );
                (data_uri, moderation)
            }
            MessageType::Text | MessageType::System | MessageType::Video | MessageType::File => {
                let text = e2ee_engine::decrypt_text(&shared_key, ciphertext_b64, nonce_b64)
                    .map_err(|err| err.to_string())?;
                let moderation = moderator.scan_text(&text);
                (text, moderation)
            }
            MessageType::CallLog => (
                ciphertext_b64.to_string(),
                ModerationResult::safe("call_log", false),
            ),
        }
    };

    Ok(LocalMessage {
        id,
        peer_id,
        sender_id,
        receiver_id,
        msg_type,
        plaintext,
        is_sensitive: moderation.is_sensitive,
        warning_reason: moderation.reason,
        is_read,
        delivery_status: "SENT".to_string(),
        created_at,
    })
}
