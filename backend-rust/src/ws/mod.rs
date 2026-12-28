use std::collections::{HashSet, VecDeque};
use std::net::SocketAddr;
use std::time::{Duration, Instant};

use axum::{
    extract::{
        ws::{Message, WebSocket, WebSocketUpgrade},
        ConnectInfo, Extension, Query, State,
    },
    http::HeaderMap,
    response::IntoResponse,
};
use chrono::{DateTime, Utc};
use futures_util::{SinkExt, StreamExt};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use shared_types::{
    conversation_redis_channel, direct_conversation_id, group_conversation_id,
    CreateGroupFeedEntryRequest, EncryptedPacket, EncryptionAlgorithm, GroupEntryKind, MessageType,
    PresenceStatus, WsClientMessage, WsEvent,
};
use sqlx::Row;
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    handlers::{
        groups::{
            persist_and_broadcast_group_entry, publish_event_to_group_members,
            require_group_membership,
        },
        telemetry::{
            extract_client_ip, resolve_device_model, touch_ws_device_activity,
            upsert_device_activity,
        },
    },
    middleware::{app_version::detect_client_platform, jwt_auth::AuthenticatedUser},
    state::AppState,
};

const PRESENCE_TTL_SECS: u64 = 120;
const WS_PING_INTERVAL_SECS: u64 = 20;
const FEED_BROADCAST_CHANNEL: &str = "feed_channel";
const MAX_CIPHERTEXT_LEN: usize = 600 * 1024; // Covers <300KB WebP base64 + AEAD overhead
const CALL_SESSION_TTL_SECS: u64 = 6 * 60 * 60;
pub const CALL_ICE_GATHERING_TIMEOUT_SECS: u64 = 30;
pub const CALL_HANDSHAKE_TIMEOUT_SECS: u64 = 30;
const CALL_LOG_DEDUP_TTL_SECS: u64 = 60 * 60;

#[derive(Debug, Clone, Serialize, Deserialize)]
struct CallSessionCache {
    caller_id: Uuid,
    callee_id: Uuid,
    is_video: bool,
    answered: bool,
    #[serde(default)]
    created_at_unix: i64,
}

fn call_session_key(call_id: &str) -> String {
    format!("call_session:{call_id}")
}

fn call_log_dedup_key(call_id: &str) -> String {
    format!("call_log_dedup:{call_id}")
}

fn user_channel(user_id: Uuid) -> String {
    format!("user_channel:{user_id}")
}

fn presence_key(user_id: Uuid) -> String {
    format!("presence:{user_id}")
}

fn presence_connections_key(user_id: Uuid) -> String {
    format!("ws_connections:{user_id}")
}

const WS_DISCONNECT_LUA: &str = r#"
redis.call('SREM', KEYS[1], ARGV[1])
local remaining = redis.call('SCARD', KEYS[1])
if remaining == 0 then
    redis.call('DEL', KEYS[1])
    redis.call('DEL', KEYS[2])
end
return remaining
"#;

fn ws_disconnect_script() -> &'static redis::Script {
    static SCRIPT: std::sync::OnceLock<redis::Script> = std::sync::OnceLock::new();
    SCRIPT.get_or_init(|| redis::Script::new(WS_DISCONNECT_LUA))
}

fn should_broadcast_offline_for_remaining(remaining_connections: i64) -> bool {
    remaining_connections <= 0
}

fn verify_call_session_peers(
    session: &CallSessionCache,
    sender_id: Uuid,
    target_user_id: Uuid,
) -> bool {
    (sender_id == session.caller_id && target_user_id == session.callee_id)
        || (sender_id == session.callee_id && target_user_id == session.caller_id)
}

#[derive(Debug, Default, Deserialize)]
pub struct WsChatQuery {
    pub conversation_id: Option<String>,
}

enum WriterCommand {
    Frame(Message),
    SubscribeConversation(String),
}

pub async fn ws_handler(
    ws: WebSocketUpgrade,
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> AppResult<impl IntoResponse> {
    let user_id = auth.user_id;
    let device_id = auth.device_id.clone();
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let platform = detect_client_platform(&headers).as_str().to_string();
    let device_model =
        resolve_device_model(&state.db.pg_pool, &device_id, &headers, None, &platform).await;
    upsert_device_activity(
        &state.db.pg_pool,
        &device_id,
        Some(user_id),
        &device_model,
        &platform,
        &client_ip,
    )
    .await;
    touch_ws_device_activity(&state.db.pg_pool, &device_id, user_id, Some(&client_ip)).await;
    tracing::info!(%user_id, device_id = %device_id, %platform, "Upgrading WebSocket connection on /api/v1/ws");
    Ok(ws.on_upgrade(move |socket| handle_socket(socket, state, user_id, device_id, None)))
}

pub async fn ws_chat_handler(
    ws: WebSocketUpgrade,
    State(state): State<AppState>,
    Extension(auth): Extension<AuthenticatedUser>,
    connect_info: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    Query(query): Query<WsChatQuery>,
) -> AppResult<impl IntoResponse> {
    let authorized_conv = match query
        .conversation_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
    {
        Some(raw_conv_id) => {
            if validate_conversation_access(&state, auth.user_id, raw_conv_id).await {
                Some(raw_conv_id.to_string())
            } else {
                tracing::warn!(
                    user_id = %auth.user_id,
                    device_id = %auth.device_id,
                    conversation_id = %raw_conv_id,
                    "WebSocket /api/v1/ws/chat handshake rejected: forbidden conversation"
                );
                return Err(AppError::Forbidden(
                    "Không có quyền truy cập phòng chat này".to_string(),
                ));
            }
        }
        None => None,
    };

    let user_id = auth.user_id;
    let device_id = auth.device_id.clone();
    let client_ip = extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci));
    let platform = detect_client_platform(&headers).as_str().to_string();
    let device_model =
        resolve_device_model(&state.db.pg_pool, &device_id, &headers, None, &platform).await;
    upsert_device_activity(
        &state.db.pg_pool,
        &device_id,
        Some(user_id),
        &device_model,
        &platform,
        &client_ip,
    )
    .await;
    touch_ws_device_activity(&state.db.pg_pool, &device_id, user_id, Some(&client_ip)).await;
    tracing::info!(
        %user_id,
        device_id = %device_id,
        %platform,
        conversation_id = ?authorized_conv,
        "Upgrading WebSocket connection on /api/v1/ws/chat"
    );
    Ok(ws.on_upgrade(move |socket| {
        handle_socket(socket, state, user_id, device_id, authorized_conv)
    }))
}

async fn validate_conversation_access(state: &AppState, user_id: Uuid, raw_conv_id: &str) -> bool {
    let trimmed = raw_conv_id.trim();
    if let Some(rest) = trimmed.strip_prefix("direct:") {
        let mut parts = rest.split('_');
        let (Some(a_raw), Some(b_raw), None) = (parts.next(), parts.next(), parts.next()) else {
            return false;
        };
        let (Ok(a), Ok(b)) = (Uuid::parse_str(a_raw), Uuid::parse_str(b_raw)) else {
            return false;
        };
        return a == user_id || b == user_id;
    }
    if let Some(rest) = trimmed.strip_prefix("group:") {
        let Ok(gid) = Uuid::parse_str(rest) else {
            return false;
        };
        return require_group_membership(state, gid, user_id).await.is_ok();
    }
    false
}

async fn load_user_conversation_channels(
    state: &AppState,
    user_id: Uuid,
    initial_conv_id: Option<&str>,
) -> Vec<String> {
    let mut channels = HashSet::new();
    if let Some(conv_id) = initial_conv_id {
        channels.insert(conversation_redis_channel(conv_id));
    }

    if let Ok(rows) = sqlx::query(
        "SELECT requester_id, addressee_id FROM friendships \
         WHERE status = 'accepted' AND (requester_id = $1 OR addressee_id = $1)",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            if let (Ok(r), Ok(a)) = (
                row.try_get::<Uuid, _>("requester_id"),
                row.try_get::<Uuid, _>("addressee_id"),
            ) {
                channels.insert(conversation_redis_channel(&direct_conversation_id(r, a)));
            }
        }
    }

    if let Ok(rows) = sqlx::query(
        "SELECT user_1_id, user_2_id FROM couples \
         WHERE status IN ('ACTIVE', 'MARRIED') AND (user_1_id = $1 OR user_2_id = $1)",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    {
        for row in rows {
            if let (Ok(u1), Ok(Some(u2))) = (
                row.try_get::<Uuid, _>("user_1_id"),
                row.try_get::<Option<Uuid>, _>("user_2_id"),
            ) {
                channels.insert(conversation_redis_channel(&direct_conversation_id(u1, u2)));
            }
        }
    }

    if let Ok(group_ids) =
        sqlx::query_scalar::<_, Uuid>("SELECT group_id FROM group_members WHERE user_id = $1")
            .bind(user_id)
            .fetch_all(&state.db.pg_pool)
            .await
    {
        for gid in group_ids {
            channels.insert(conversation_redis_channel(&group_conversation_id(gid)));
        }
    }

    channels.into_iter().collect()
}

async fn load_presence_audience_user_ids(state: &AppState, user_id: Uuid) -> Vec<Uuid> {
    sqlx::query_scalar::<_, Uuid>(
        "SELECT peer_id FROM ( \
             SELECT CASE WHEN requester_id = $1 THEN addressee_id ELSE requester_id END AS peer_id \
             FROM friendships \
             WHERE status = 'accepted' AND (requester_id = $1 OR addressee_id = $1) \
             UNION \
             SELECT CASE WHEN user_1_id = $1 THEN user_2_id ELSE user_1_id END AS peer_id \
             FROM couples \
             WHERE status IN ('ACTIVE', 'MARRIED') \
               AND (user_1_id = $1 OR user_2_id = $1) \
               AND user_2_id IS NOT NULL \
             UNION \
             SELECT DISTINCT gm2.user_id AS peer_id \
             FROM group_members gm1 \
             JOIN group_members gm2 ON gm1.group_id = gm2.group_id \
             WHERE gm1.user_id = $1 AND gm2.user_id <> $1 \
         ) audience \
         WHERE peer_id IS NOT NULL AND peer_id <> $1 \
         LIMIT 500",
    )
    .bind(user_id)
    .fetch_all(&state.db.pg_pool)
    .await
    .unwrap_or_default()
}

async fn publish_presence_event(
    state: &AppState,
    conn: &mut redis::aio::ConnectionManager,
    user_id: Uuid,
    event: &WsEvent,
) {
    let Ok(payload) = serde_json::to_string(event) else {
        return;
    };
    let mut audience = load_presence_audience_user_ids(state, user_id).await;
    audience.push(user_id);
    if audience.is_empty() {
        return;
    }
    let mut pipe = redis::pipe();
    for target_id in audience {
        pipe.cmd("PUBLISH")
            .arg(user_channel(target_id))
            .arg(&payload)
            .ignore();
    }
    let _: Result<(), _> = pipe.query_async(conn).await;
}

async fn set_presence_online(state: &AppState, user_id: Uuid, conn_id: &str) {
    crate::middleware::activity_lifecycle::touch_user_activity(state, user_id).await;
    let now = Utc::now();

    let mut conn = state.db.redis_conn.clone();
    let conns_key = presence_connections_key(user_id);
    let mut pipe = redis::pipe();
    pipe.cmd("SADD").arg(&conns_key).arg(conn_id).ignore();
    pipe.cmd("EXPIRE")
        .arg(&conns_key)
        .arg(PRESENCE_TTL_SECS * 2)
        .ignore();
    pipe.cmd("SET")
        .arg(presence_key(user_id))
        .arg("1")
        .arg("EX")
        .arg(PRESENCE_TTL_SECS)
        .ignore();
    let _: Result<(), _> = pipe.query_async(&mut conn).await;

    let event = WsEvent::PresenceUpdate {
        user_id,
        status: PresenceStatus::Online,
        last_seen_at: now,
    };
    publish_presence_event(state, &mut conn, user_id, &event).await;

    let _ = sqlx::query("UPDATE users SET last_seen_at = NOW() WHERE id = $1")
        .bind(user_id)
        .execute(&state.db.pg_pool)
        .await;
}

async fn refresh_presence_ttl(state: &AppState, user_id: Uuid, conn_id: &str) {
    let mut conn = state.db.redis_conn.clone();
    let conns_key = presence_connections_key(user_id);
    let mut pipe = redis::pipe();
    pipe.cmd("SADD").arg(&conns_key).arg(conn_id).ignore();
    pipe.cmd("EXPIRE")
        .arg(&conns_key)
        .arg(PRESENCE_TTL_SECS * 2)
        .ignore();
    pipe.cmd("SET")
        .arg(presence_key(user_id))
        .arg("1")
        .arg("EX")
        .arg(PRESENCE_TTL_SECS)
        .ignore();
    let _: Result<(), _> = pipe.query_async(&mut conn).await;
}

async fn set_presence_offline(state: &AppState, user_id: Uuid, conn_id: &str) {
    let now = Utc::now();
    let mut went_offline = false;

    let mut conn = state.db.redis_conn.clone();
    let conns_key = presence_connections_key(user_id);
    let p_key = presence_key(user_id);
    let remaining: i64 = ws_disconnect_script()
        .key(&conns_key)
        .key(&p_key)
        .arg(conn_id)
        .invoke_async(&mut conn)
        .await
        .unwrap_or(0);

    if should_broadcast_offline_for_remaining(remaining) {
        went_offline = true;
        let event = WsEvent::PresenceUpdate {
            user_id,
            status: PresenceStatus::Offline,
            last_seen_at: now,
        };
        publish_presence_event(state, &mut conn, user_id, &event).await;
    }

    if went_offline {
        let _ = sqlx::query("UPDATE users SET last_seen_at = NOW() WHERE id = $1")
            .bind(user_id)
            .execute(&state.db.pg_pool)
            .await;
    }
}

async fn is_user_blocked(pool: &sqlx::PgPool, user_a: Uuid, user_b: Uuid) -> bool {
    sqlx::query(
        "SELECT 1 FROM user_blocks \
         WHERE (blocker_id = $1 AND blocked_id = $2) \
            OR (blocker_id = $2 AND blocked_id = $1) \
         LIMIT 1",
    )
    .bind(user_a)
    .bind(user_b)
    .fetch_optional(pool)
    .await
    .ok()
    .flatten()
    .is_some()
}

async fn decrement_live_room_viewer(state: &AppState, room_id: Uuid, user_id: Uuid) {
    if let Ok(Some(row)) = sqlx::query(
        "UPDATE live_rooms \
         SET viewer_count = GREATEST(0, viewer_count - 1) \
         WHERE id = $1 AND host_user_id <> $2 AND is_active = TRUE \
         RETURNING viewer_count, like_count",
    )
    .bind(room_id)
    .bind(user_id)
    .fetch_optional(&state.db.pg_pool)
    .await
    {
        let viewer_count: i32 = row.try_get("viewer_count").unwrap_or(0);
        let like_count: i64 = row.try_get("like_count").unwrap_or(0);
        crate::handlers::live::publish_to_live_room(
            state,
            room_id,
            &WsEvent::LiveRoomUpdated {
                room_id,
                viewer_count,
                like_count,
                is_active: true,
            },
        )
        .await;
    }
}

struct WsConnectionGuard {
    metrics: std::sync::Arc<crate::middleware::observability::MetricsRegistry>,
}

impl WsConnectionGuard {
    fn enter(state: &AppState) -> Self {
        state.metrics.inc_ws_connections();
        Self {
            metrics: std::sync::Arc::clone(&state.metrics),
        }
    }
}

impl Drop for WsConnectionGuard {
    fn drop(&mut self) {
        self.metrics.dec_ws_connections();
    }
}

async fn handle_socket(
    socket: WebSocket,
    state: AppState,
    user_id: Uuid,
    device_id: String,
    initial_conv_id: Option<String>,
) {
    let _ws_metrics_guard = WsConnectionGuard::enter(&state);
    let conn_id = Uuid::now_v7().to_string();
    tracing::info!(%user_id, %conn_id, conversation_id = ?initial_conv_id, "WebSocket client connected");
    set_presence_online(&state, user_id, &conn_id).await;

    let (mut ws_sender, mut ws_receiver) = socket.split();
    let (ctrl_tx, mut ctrl_rx) = tokio::sync::mpsc::channel::<WriterCommand>(32);

    let initial_conv_channels =
        load_user_conversation_channels(&state, user_id, initial_conv_id.as_deref()).await;

    // Dedicated writer task: subscribes to Redis Pub/Sub channels (user + conversation_id)
    // and pushes deduplicated JSON frames + Pong replies to the WS client.
    let writer_state = state.clone();
    let writer_device_id = device_id.clone();
    let mut writer_task = tokio::spawn(async move {
        let mut pubsub = match writer_state.db.redis_client.get_async_pubsub().await {
            Ok(ps) => ps,
            Err(err) => {
                tracing::error!(%user_id, error = %err, "Failed to open Redis PubSub for WS writer");
                return;
            }
        };

        let device_ban_ch = format!("device_ban:{writer_device_id}");
        let mut initial_channels = Vec::with_capacity(4 + initial_conv_channels.len());
        initial_channels.push(user_channel(user_id));
        initial_channels.push(FEED_BROADCAST_CHANNEL.to_string());
        initial_channels.push(device_ban_ch.clone());
        initial_channels.push(crate::handlers::live::LIVE_GLOBAL_CHANNEL.to_string());
        initial_channels.extend(initial_conv_channels.iter().cloned());

        if let Err(err) = pubsub.subscribe(&initial_channels).await {
            tracing::error!(%user_id, error = %err, "Failed to batch-subscribe initial Redis PubSub channels");
            return;
        }

        let mut subscribed_conv_channels: HashSet<String> =
            initial_conv_channels.into_iter().collect();

        let mut recent_payload_hashes: VecDeque<(Instant, [u8; 32])> = VecDeque::with_capacity(64);
        let mut keepalive_interval =
            tokio::time::interval(Duration::from_secs(WS_PING_INTERVAL_SECS));
        keepalive_interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
        keepalive_interval.tick().await;

        loop {
            let pending_subscribe: Option<String>;
            {
                let mut pubsub_stream = pubsub.on_message();
                loop {
                    tokio::select! {
                        _ = keepalive_interval.tick() => {
                            if let Err(err) = ws_sender.send(Message::Ping(b"sl-ping".to_vec().into())).await {
                                tracing::debug!(%user_id, error = %err, "Failed to send WS keep-alive Ping");
                                return;
                            }
                        }
                        maybe_ctrl = ctrl_rx.recv() => {
                            match maybe_ctrl {
                                Some(WriterCommand::Frame(frame)) => {
                                    if ws_sender.send(frame).await.is_err() {
                                        return;
                                    }
                                }
                                Some(WriterCommand::SubscribeConversation(ch)) => {
                                    if !subscribed_conv_channels.contains(&ch) {
                                        pending_subscribe = Some(ch);
                                        break;
                                    }
                                }
                                None => return,
                            }
                        }
                        maybe_msg = pubsub_stream.next() => {
                            match maybe_msg {
                                Some(msg) => {
                                    if msg.get_channel_name() == device_ban_ch {
                                        tracing::warn!(%user_id, device_id = %writer_device_id, "Closing WebSocket immediately due to permanent device ban");
                                        let _ = ws_sender.send(Message::Close(None)).await;
                                        return;
                                    }
                                    let Ok(payload) = msg.get_payload::<String>() else {
                                        continue;
                                    };
                                    if (payload.contains("SESSION_KICKED_NEW_DEVICE")
                                        || payload.contains("SessionKickedNewDevice"))
                                        && let Ok(shared_types::WsEvent::SessionKickedNewDevice {
                                            new_device_id,
                                            ..
                                        }) = serde_json::from_str::<shared_types::WsEvent>(&payload)
                                    {
                                        if new_device_id == writer_device_id {
                                            continue;
                                        }
                                        tracing::warn!(
                                            %user_id,
                                            old_device_id = %writer_device_id,
                                            new_device_id = %new_device_id,
                                            "Closing WebSocket immediately: account logged in on new device"
                                        );
                                        let _ = ws_sender.send(Message::Text(payload.into())).await;
                                        let _ = ws_sender.send(Message::Close(None)).await;
                                        return;
                                    }
                                    let now = Instant::now();
                                    while let Some((ts, _)) = recent_payload_hashes.front() {
                                        if now.duration_since(*ts) >= Duration::from_millis(500) {
                                            recent_payload_hashes.pop_front();
                                        } else {
                                            break;
                                        }
                                    }
                                    let payload_hash: [u8; 32] = Sha256::digest(payload.as_bytes()).into();
                                    if recent_payload_hashes.iter().any(|(_, seen)| *seen == payload_hash) {
                                        continue;
                                    }
                                    if recent_payload_hashes.len() >= 64 {
                                        recent_payload_hashes.pop_front();
                                    }
                                    recent_payload_hashes.push_back((now, payload_hash));

                                    if ws_sender.send(Message::Text(payload.into())).await.is_err() {
                                        return;
                                    }
                                }
                                None => return,
                            }
                        }
                    }
                }
            }

            if let Some(ch) = pending_subscribe
                && pubsub.subscribe(&ch).await.is_ok() {
                    subscribed_conv_channels.insert(ch);
                }
        }
    });

    // Dedicated reader task: receives encrypted packets from WS client, persists & relays via Redis
    let joined_live_rooms = std::sync::Arc::new(tokio::sync::Mutex::new(HashSet::<Uuid>::new()));
    let reader_joined_live_rooms = std::sync::Arc::clone(&joined_live_rooms);
    let reader_state = state.clone();
    let reader_device_id = device_id.clone();
    let reader_conn_id = conn_id.clone();
    let reader_ctrl_tx = ctrl_tx.clone();
    let mut reader_task = tokio::spawn(async move {
        let mut last_activity_touch = Instant::now();
        while let Some(frame_res) = ws_receiver.next().await {
            let frame = match frame_res {
                Ok(frame) => frame,
                Err(err) => {
                    tracing::debug!(%user_id, error = %err, "WebSocket read stream closed");
                    break;
                }
            };

            match frame {
                Message::Text(text) => {
                    handle_client_text(
                        &reader_state,
                        user_id,
                        &reader_conn_id,
                        text.as_str(),
                        &reader_ctrl_tx,
                        &reader_joined_live_rooms,
                    )
                    .await;
                }
                Message::Ping(payload) => {
                    refresh_presence_ttl(&reader_state, user_id, &reader_conn_id).await;
                    if last_activity_touch.elapsed() >= Duration::from_secs(60) {
                        last_activity_touch = Instant::now();
                        touch_ws_device_activity(
                            &reader_state.db.pg_pool,
                            &reader_device_id,
                            user_id,
                            None,
                        )
                        .await;
                    }
                    if reader_ctrl_tx
                        .send(WriterCommand::Frame(Message::Pong(payload)))
                        .await
                        .is_err()
                    {
                        break;
                    }
                }
                Message::Pong(_) => {
                    refresh_presence_ttl(&reader_state, user_id, &reader_conn_id).await;
                    if last_activity_touch.elapsed() >= Duration::from_secs(60) {
                        last_activity_touch = Instant::now();
                        touch_ws_device_activity(
                            &reader_state.db.pg_pool,
                            &reader_device_id,
                            user_id,
                            None,
                        )
                        .await;
                    }
                }
                Message::Close(_) => break,
                Message::Binary(_) => {}
            }
        }
    });

    tokio::select! {
        _ = &mut writer_task => {
            reader_task.abort();
        }
        _ = &mut reader_task => {
            writer_task.abort();
        }
    }

    let remaining_rooms: Vec<Uuid> = {
        let mut guard = joined_live_rooms.lock().await;
        guard.drain().collect()
    };
    for room_id in remaining_rooms {
        decrement_live_room_viewer(&state, room_id, user_id).await;
    }

    set_presence_offline(&state, user_id, &conn_id).await;
    tracing::info!(%user_id, %conn_id, "WebSocket client disconnected");
}

async fn handle_client_text(
    state: &AppState,
    sender_id: Uuid,
    conn_id: &str,
    raw_json: &str,
    ctrl_tx: &tokio::sync::mpsc::Sender<WriterCommand>,
    joined_live_rooms: &tokio::sync::Mutex<HashSet<Uuid>>,
) {
    let Some(client_msg) = parse_ws_client_message(raw_json) else {
        tracing::warn!(%sender_id, "Ignored malformed WS client payload");
        return;
    };

    refresh_presence_ttl(state, sender_id, conn_id).await;

    match client_msg {
        WsClientMessage::JoinConversation { conversation_id } => {
            let clean_id = conversation_id.trim();
            if !clean_id.is_empty()
                && validate_conversation_access(state, sender_id, clean_id).await
            {
                let _ = tokio::time::timeout(
                    Duration::from_millis(200),
                    ctrl_tx.send(WriterCommand::SubscribeConversation(
                        conversation_redis_channel(clean_id),
                    )),
                )
                .await;
            }
        }
        WsClientMessage::SendMessage {
            to_user_id,
            msg_type,
            ciphertext,
            nonce,
            file_url,
            file_name,
            file_size,
            mime_type,
        } => {
            if to_user_id == sender_id
                || ciphertext.is_empty()
                || ciphertext.len() > MAX_CIPHERTEXT_LEN
                || nonce.is_empty()
                || nonce.len() > 64
            {
                tracing::warn!(%sender_id, %to_user_id, "Rejected invalid encrypted message packet");
                return;
            }

            let is_blocked = sqlx::query(
                "SELECT 1 FROM user_blocks \
                 WHERE (blocker_id = $1 AND blocked_id = $2) \
                    OR (blocker_id = $2 AND blocked_id = $1) \
                 LIMIT 1",
            )
            .bind(sender_id)
            .bind(to_user_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten()
            .is_some();
            if is_blocked {
                tracing::warn!(%sender_id, %to_user_id, "Blocked WS direct message due to user_blocks");
                return;
            }

            let spam_fingerprint = format!("{}:{}", msg_type.as_db_str(), ciphertext);
            if let Err(err) =
                crate::spam_guard::check_chat_spam(state, sender_id, &spam_fingerprint).await
            {
                let (_, error_code, message) = err.status_and_code();
                tracing::warn!(%sender_id, %to_user_id, %error_code, "Blocked WS direct message by anti-spam guard");
                let err_frame = serde_json::json!({
                    "event": "RATE_LIMITED",
                    "status": 429,
                    "error_code": error_code,
                    "message": message,
                });
                let _ = tokio::time::timeout(
                    Duration::from_millis(200),
                    ctrl_tx.send(WriterCommand::Frame(Message::Text(
                        err_frame.to_string().into(),
                    ))),
                )
                .await;
                return;
            }

            let conv_id = direct_conversation_id(sender_id, to_user_id);
            let conv_channel = conversation_redis_channel(&conv_id);
            let _ = tokio::time::timeout(
                Duration::from_millis(200),
                ctrl_tx.send(WriterCommand::SubscribeConversation(conv_channel.clone())),
            )
            .await;

            let clean_file_url = file_url
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string);
            if let Some(ref raw_file_url) = clean_file_url
                && let Err(err) = crate::handlers::media::ensure_media_accessible_for_message(
                    state,
                    sender_id,
                    raw_file_url,
                )
                .await
            {
                tracing::warn!(%sender_id, %to_user_id, error = %err, "Rejected WS direct message due to unauthorized media object key");
                return;
            }
            let clean_file_name = file_name
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(|s| s.chars().take(255).collect::<String>());
            let clean_file_size_i64 = file_size.and_then(|v| i64::try_from(v).ok());
            let clean_mime_type = mime_type
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(|s| s.chars().take(128).collect::<String>());

            let message_id = Uuid::now_v7();
            let inserted = sqlx::query(
                "INSERT INTO messages (id, sender_id, receiver_id, msg_type, ciphertext, nonce, file_url, file_name, file_size, mime_type) \
                 VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) \
                 RETURNING created_at",
            )
            .bind(message_id)
            .bind(sender_id)
            .bind(to_user_id)
            .bind(msg_type.as_db_str())
            .bind(&ciphertext)
            .bind(&nonce)
            .bind(&clean_file_url)
            .bind(&clean_file_name)
            .bind(clean_file_size_i64)
            .bind(&clean_mime_type)
            .fetch_one(&state.db.pg_pool)
            .await;

            let created_at: DateTime<Utc> = match inserted {
                Ok(row) => row.try_get("created_at").unwrap_or_else(|_| Utc::now()),
                Err(err) => {
                    tracing::error!(%sender_id, %to_user_id, error = %err, "Failed to persist encrypted message");
                    return;
                }
            };

            let event = WsEvent::NewMessage {
                id: message_id,
                sender_id,
                receiver_id: to_user_id,
                msg_type,
                packet: EncryptedPacket {
                    ciphertext,
                    nonce,
                    sender_public_key: None,
                    algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
                },
                file_url: clean_file_url,
                file_name: clean_file_name,
                file_size,
                mime_type: clean_mime_type,
                created_at,
            };

            let Ok(encoded) = serde_json::to_string(&event) else {
                return;
            };

            let mut conn = state.db.redis_conn.clone();
            let mut pipe = redis::pipe();
            pipe.cmd("PUBLISH").arg(&conv_channel).arg(&encoded).ignore();
            pipe.cmd("PUBLISH")
                .arg(user_channel(to_user_id))
                .arg(&encoded)
                .ignore();
            // Echo authoritative saved packet to sender's own channel for multi-device / instant confirmation
            pipe.cmd("PUBLISH")
                .arg(user_channel(sender_id))
                .arg(&encoded)
                .ignore();
            let _: Result<(), _> = pipe.query_async(&mut conn).await;

            if is_user_online(state, to_user_id).await {
                let delivered_event = WsEvent::MessageDelivered {
                    message_id,
                    conversation_id: conv_id,
                    sender_id,
                    receiver_id: to_user_id,
                    delivered_at: Utc::now(),
                };
                if let Ok(delivered_json) = serde_json::to_string(&delivered_event) {
                    let mut d_pipe = redis::pipe();
                    d_pipe
                        .cmd("PUBLISH")
                        .arg(&conv_channel)
                        .arg(&delivered_json)
                        .ignore();
                    d_pipe
                        .cmd("PUBLISH")
                        .arg(user_channel(sender_id))
                        .arg(&delivered_json)
                        .ignore();
                    let _: Result<(), _> = d_pipe.query_async(&mut conn).await;
                }
            }
        }
        WsClientMessage::ReactMessage { message_id, emoji } => {
            if let Err(err) = crate::handlers::messages::react_to_message_internal(
                state,
                sender_id,
                message_id,
                emoji.as_deref(),
            )
            .await
            {
                tracing::warn!(%sender_id, %message_id, error = %err, "Rejected WS message reaction");
            }
        }
        WsClientMessage::MessageDelivered {
            message_id,
            sender_id: original_sender_id,
        } => {
            if original_sender_id == sender_id {
                return;
            }
            let exists: Option<i32> = sqlx::query_scalar(
                "SELECT 1 FROM messages WHERE id = $1 AND sender_id = $2 AND receiver_id = $3",
            )
            .bind(message_id)
            .bind(original_sender_id)
            .bind(sender_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            .ok()
            .flatten();
            if exists.is_none() {
                return;
            }
            let conv_id = direct_conversation_id(original_sender_id, sender_id);
            let event = WsEvent::MessageDelivered {
                message_id,
                conversation_id: conv_id.clone(),
                sender_id: original_sender_id,
                receiver_id: sender_id,
                delivered_at: Utc::now(),
            };
            if let Ok(encoded) = serde_json::to_string(&event) {
                let mut conn = state.db.redis_conn.clone();
                let mut pipe = redis::pipe();
                pipe.cmd("PUBLISH")
                    .arg(conversation_redis_channel(&conv_id))
                    .arg(&encoded)
                    .ignore();
                pipe.cmd("PUBLISH")
                    .arg(user_channel(original_sender_id))
                    .arg(&encoded)
                    .ignore();
                let _: Result<(), _> = pipe.query_async(&mut conn).await;
            }
        }
        WsClientMessage::MarkRead {
            peer_id,
            message_id,
        } => {
            if peer_id == sender_id {
                return;
            }
            let result = sqlx::query(
                "UPDATE messages \
                 SET is_read = TRUE \
                 WHERE sender_id = $1 AND receiver_id = $2 AND is_read = FALSE",
            )
            .bind(peer_id)
            .bind(sender_id)
            .execute(&state.db.pg_pool)
            .await;

            if let Ok(res) = result
                && (res.rows_affected() > 0 || message_id.is_some()) {
                    let read_at = Utc::now();
                    let conv_id = direct_conversation_id(sender_id, peer_id);
                    let room_event = WsEvent::MessageRead {
                        conversation_id: conv_id.clone(),
                        reader_id: sender_id,
                        peer_id,
                        message_id,
                        read_at,
                    };
                    let legacy_event = WsEvent::MessagesRead {
                        reader_id: sender_id,
                        peer_id,
                        read_at,
                    };
                    let mut conn = state.db.redis_conn.clone();
                    let mut pipe = redis::pipe();
                    if let Ok(room_json) = serde_json::to_string(&room_event) {
                        pipe.cmd("PUBLISH")
                            .arg(conversation_redis_channel(&conv_id))
                            .arg(&room_json)
                            .ignore();
                    }
                    if let Ok(legacy_json) = serde_json::to_string(&legacy_event) {
                        for target in [peer_id, sender_id] {
                            pipe.cmd("PUBLISH")
                                .arg(user_channel(target))
                                .arg(&legacy_json)
                                .ignore();
                        }
                    }
                    let _: Result<(), _> = pipe.query_async(&mut conn).await;
                }
        }
        WsClientMessage::SendGroupMessage {
            group_id,
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            file_url,
            file_name,
            file_size,
            mime_type,
            reply_to_id,
            reply_preview,
        } => {
            let req = CreateGroupFeedEntryRequest {
                entry_kind: GroupEntryKind::Chat,
                content,
                image_urls,
                video_url,
                video_thumbnail_url,
                file_url,
                file_name,
                file_size,
                mime_type,
                reply_to_id,
                reply_preview,
            };
            if let Err(err) =
                persist_and_broadcast_group_entry(state, sender_id, group_id, req).await
            {
                tracing::warn!(%sender_id, %group_id, error = %err, "Rejected WS group message");
                if matches!(err, AppError::TooManyRequests(_)) {
                    let (_, error_code, message) = err.status_and_code();
                    let err_frame = serde_json::json!({
                        "event": "RATE_LIMITED",
                        "status": 429,
                        "error_code": error_code,
                        "message": message,
                    });
                    let _ = tokio::time::timeout(
                        Duration::from_millis(200),
                        ctrl_tx.send(WriterCommand::Frame(Message::Text(
                            err_frame.to_string().into(),
                        ))),
                    )
                    .await;
                }
            }
        }
        WsClientMessage::GroupTyping {
            group_id,
            is_typing,
        } => {
            if require_group_membership(state, group_id, sender_id)
                .await
                .is_err()
            {
                return;
            }
            let sender_name: String =
                sqlx::query_scalar("SELECT display_name FROM users WHERE id = $1")
                    .bind(sender_id)
                    .fetch_optional(&state.db.pg_pool)
                    .await
                    .ok()
                    .flatten()
                    .unwrap_or_else(|| "Thành viên".to_string());

            let event = WsEvent::GroupTyping {
                group_id,
                sender_id,
                sender_name,
                is_typing,
            };
            publish_event_to_group_members(state, group_id, Some(sender_id), &event).await;
        }
        WsClientMessage::Typing {
            to_user_id,
            is_typing,
        } => {
            if to_user_id == sender_id {
                return;
            }
            if is_user_blocked(&state.db.pg_pool, sender_id, to_user_id).await {
                return;
            }

            let conv_id = direct_conversation_id(sender_id, to_user_id);
            let event = WsEvent::Typing {
                sender_id,
                receiver_id: to_user_id,
                is_typing,
            };

            if let Ok(encoded) = serde_json::to_string(&event) {
                let mut conn = state.db.redis_conn.clone();
                let mut pipe = redis::pipe();
                pipe.cmd("PUBLISH")
                    .arg(conversation_redis_channel(&conv_id))
                    .arg(&encoded)
                    .ignore();
                pipe.cmd("PUBLISH")
                    .arg(user_channel(to_user_id))
                    .arg(&encoded)
                    .ignore();
                let _: Result<(), _> = pipe.query_async(&mut conn).await;
            }
        }
        WsClientMessage::UpdateMood { emoji, status_text } => {
            let _ = crate::handlers::users::save_and_broadcast_user_mood(
                state,
                sender_id,
                &emoji,
                &status_text,
            )
            .await;
        }
        WsClientMessage::CallInvite {
            target_user_id,
            call_id,
            caller_name,
            caller_avatar,
            is_video,
            sdp_offer,
            ..
        } => {
            handle_call_invite(
                state,
                sender_id,
                target_user_id,
                call_id,
                caller_name,
                caller_avatar,
                is_video,
                sdp_offer,
            )
            .await;
        }
        WsClientMessage::CallAnswer {
            target_user_id,
            call_id,
            sdp_answer,
        } => {
            handle_call_answer(state, sender_id, target_user_id, call_id, sdp_answer).await;
        }
        WsClientMessage::CallIceCandidate {
            target_user_id,
            call_id,
            candidate,
            sdp_mid,
            sdp_mline_index,
        } => {
            handle_call_ice_candidate(
                state,
                sender_id,
                target_user_id,
                call_id,
                candidate,
                sdp_mid,
                sdp_mline_index,
            )
            .await;
        }
        WsClientMessage::CallIceRestart {
            target_user_id,
            call_id,
            sdp_offer,
        } => {
            handle_call_ice_restart(state, sender_id, target_user_id, call_id, sdp_offer).await;
        }
        WsClientMessage::CallReject {
            target_user_id,
            call_id,
            duration_sec,
        } => {
            handle_call_termination(
                state,
                sender_id,
                target_user_id,
                call_id,
                duration_sec,
                CallTerminationKind::Reject,
            )
            .await;
        }
        WsClientMessage::CallEnd {
            target_user_id,
            call_id,
            duration_sec,
        } => {
            handle_call_termination(
                state,
                sender_id,
                target_user_id,
                call_id,
                duration_sec,
                CallTerminationKind::End,
            )
            .await;
        }
        WsClientMessage::CallBusy {
            target_user_id,
            call_id,
            duration_sec,
        } => {
            handle_call_termination(
                state,
                sender_id,
                target_user_id,
                call_id,
                duration_sec,
                CallTerminationKind::Busy,
            )
            .await;
        }
        WsClientMessage::LiveJoin { room_id } => {
            if let Ok(Some(row)) = sqlx::query(
                "SELECT host_user_id, viewer_count, like_count, is_active \
                 FROM live_rooms WHERE id = $1 LIMIT 1",
            )
            .bind(room_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            {
                let host_id: Uuid = row.try_get("host_user_id").unwrap_or(sender_id);
                let is_active: bool = row.try_get("is_active").unwrap_or(false);
                if host_id != sender_id && is_user_blocked(&state.db.pg_pool, sender_id, host_id).await {
                    return;
                }

                let _ = tokio::time::timeout(
                    Duration::from_millis(200),
                    ctrl_tx.send(WriterCommand::SubscribeConversation(
                        crate::handlers::live::live_room_redis_channel(room_id),
                    )),
                )
                .await;

                if is_active {
                    let newly_joined = if host_id != sender_id {
                        let mut guard = joined_live_rooms.lock().await;
                        guard.insert(room_id)
                    } else {
                        false
                    };

                    let (viewer_count, like_count) = if newly_joined {
                        if let Ok(upd) = sqlx::query(
                            "UPDATE live_rooms SET viewer_count = viewer_count + 1 \
                             WHERE id = $1 RETURNING viewer_count, like_count",
                        )
                        .bind(room_id)
                        .fetch_one(&state.db.pg_pool)
                        .await
                        {
                            (
                                upd.try_get("viewer_count").unwrap_or(1),
                                upd.try_get("like_count").unwrap_or(0),
                            )
                        } else {
                            (
                                row.try_get("viewer_count").unwrap_or(0),
                                row.try_get("like_count").unwrap_or(0),
                            )
                        }
                    } else {
                        (
                            row.try_get("viewer_count").unwrap_or(0),
                            row.try_get("like_count").unwrap_or(0),
                        )
                    };

                    crate::handlers::live::publish_to_live_room(
                        state,
                        room_id,
                        &WsEvent::LiveRoomUpdated {
                            room_id,
                            viewer_count,
                            like_count,
                            is_active: true,
                        },
                    )
                    .await;

                    if newly_joined {
                        publish_live_signal_to_user(
                            state,
                            host_id,
                            &WsEvent::LiveViewerJoined {
                                room_id,
                                viewer_id: sender_id,
                            },
                        )
                        .await;
                    }
                }
            }
        }
        WsClientMessage::LiveLeave { room_id } => {
            let was_joined = {
                let mut guard = joined_live_rooms.lock().await;
                guard.remove(&room_id)
            };
            if was_joined {
                decrement_live_room_viewer(state, room_id, sender_id).await;
            }
        }
        WsClientMessage::LiveChat { room_id, text } => {
            if crate::spam_guard::check_redis_rate_limit(
                state,
                &format!("rl:live_chat:user:{sender_id}"),
                20,
                10,
                "Bạn bình luận Live quá nhanh. Vui lòng chậm lại.",
            )
            .await
            .is_err()
            {
                return;
            }
            let clean: String = text.trim().chars().take(300).collect();
            if !clean.is_empty()
                && let Ok(Some(user_row)) = sqlx::query(
                    "SELECT display_name, COALESCE(NULLIF(TRIM(handle), ''), username) AS handle, avatar_url \
                     FROM users WHERE id = $1 LIMIT 1",
                )
                .bind(sender_id)
                .fetch_optional(&state.db.pg_pool)
                .await
            {
                let display_name: String = user_row.try_get("display_name").unwrap_or_default();
                let handle: String = user_row.try_get("handle").unwrap_or_default();
                let sender_name = if display_name.trim().is_empty() {
                    handle
                } else {
                    display_name
                };
                let sender_avatar: Option<String> = user_row.try_get("avatar_url").ok().flatten();
                crate::handlers::live::publish_to_live_room(
                    state,
                    room_id,
                    &WsEvent::LiveChatMessage {
                        room_id,
                        sender_id,
                        sender_name,
                        sender_avatar,
                        text: clean,
                        created_at: Utc::now(),
                    },
                )
                .await;
            }
        }
        WsClientMessage::LiveHeart { room_id } => {
            if crate::spam_guard::check_redis_rate_limit(
                state,
                &format!("rl:live_heart:user:{sender_id}"),
                30,
                10,
                "Bạn thả tim Live quá nhanh.",
            )
            .await
            .is_err()
            {
                return;
            }
            if let Ok(Some(row)) = sqlx::query(
                "UPDATE live_rooms SET like_count = like_count + 1 \
                 WHERE id = $1 AND is_active = TRUE \
                 RETURNING like_count",
            )
            .bind(room_id)
            .fetch_optional(&state.db.pg_pool)
            .await
            {
                let like_count: i64 = row.try_get("like_count").unwrap_or(1);
                crate::handlers::live::publish_to_live_room(
                    state,
                    room_id,
                    &WsEvent::LiveHeartBurst {
                        room_id,
                        sender_id,
                        like_count,
                    },
                )
                .await;
            }
        }
        WsClientMessage::LiveOffer {
            room_id,
            target_user_id,
            sdp,
        } => {
            if target_user_id == sender_id
                || is_user_blocked(&state.db.pg_pool, sender_id, target_user_id).await
            {
                return;
            }
            publish_live_signal_to_user(
                state,
                target_user_id,
                &WsEvent::LiveOffer {
                    room_id,
                    from_user_id: sender_id,
                    sdp,
                },
            )
            .await;
        }
        WsClientMessage::LiveAnswer {
            room_id,
            target_user_id,
            sdp,
        } => {
            if target_user_id == sender_id
                || is_user_blocked(&state.db.pg_pool, sender_id, target_user_id).await
            {
                return;
            }
            publish_live_signal_to_user(
                state,
                target_user_id,
                &WsEvent::LiveAnswer {
                    room_id,
                    from_user_id: sender_id,
                    sdp,
                },
            )
            .await;
        }
        WsClientMessage::LiveIceCandidate {
            room_id,
            target_user_id,
            candidate,
            sdp_mid,
            sdp_mline_index,
        } => {
            if target_user_id == sender_id
                || is_user_blocked(&state.db.pg_pool, sender_id, target_user_id).await
            {
                return;
            }
            publish_live_signal_to_user(
                state,
                target_user_id,
                &WsEvent::LiveIceCandidate {
                    room_id,
                    from_user_id: sender_id,
                    candidate,
                    sdp_mid,
                    sdp_mline_index,
                },
            )
            .await;
        }
        WsClientMessage::Heartbeat => {}
    }
}

async fn publish_live_signal_to_user(state: &AppState, target_user_id: Uuid, event: &WsEvent) {
    let Ok(encoded) = serde_json::to_string(event) else {
        return;
    };
    let mut conn = state.db.redis_conn.clone();
    let _: Result<i64, _> = redis::cmd("PUBLISH")
        .arg(format!("user_channel:{target_user_id}"))
        .arg(&encoded)
        .query_async(&mut conn)
        .await;
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum CallTerminationKind {
    Reject,
    End,
    Busy,
}

fn parse_ws_client_message(raw_json: &str) -> Option<WsClientMessage> {
    if let Ok(parsed) = serde_json::from_str::<WsClientMessage>(raw_json) {
        return Some(parsed);
    }

    // Fallback compatibility for lowercase or alias signaling envelopes (`call_offer`, `ice_candidate`, `hangup`, ...)
    let value: serde_json::Value = serde_json::from_str(raw_json).ok()?;
    let obj = value.as_object()?;
    let raw_tag = obj
        .get("action")
        .or_else(|| obj.get("event"))
        .or_else(|| obj.get("type"))
        .and_then(|v| v.as_str())?
        .trim()
        .to_ascii_uppercase();
    let normalized_tag = match raw_tag.as_str() {
        "CALL_OFFER" | "OFFER" => "CALL_INVITE",
        "ANSWER" => "CALL_ANSWER",
        "ICE_CANDIDATE" => "CALL_ICE_CANDIDATE",
        "ICE_RESTART" => "CALL_ICE_RESTART",
        "HANGUP" | "CALL_HANGUP" => "CALL_END",
        other => other,
    };

    let payload = obj
        .get("payload")
        .filter(|v| v.is_object())
        .cloned()
        .unwrap_or_else(|| value.clone());

    let normalized = serde_json::json!({
        "action": normalized_tag,
        "payload": payload,
    });
    serde_json::from_value::<WsClientMessage>(normalized).ok()
}

async fn is_user_online(state: &AppState, user_id: Uuid) -> bool {
    let mut conn = state.db.redis_conn.clone();
    let exists: i64 = redis::cmd("EXISTS")
        .arg(presence_key(user_id))
        .query_async(&mut conn)
        .await
        .unwrap_or(0);
    exists > 0
}

async fn publish_ws_event_to_user(state: &AppState, target_user_id: Uuid, event: &WsEvent) {
    let Ok(encoded) = serde_json::to_string(event) else {
        return;
    };
    let mut conn = state.db.redis_conn.clone();
    let _: Result<i64, _> = redis::cmd("PUBLISH")
        .arg(user_channel(target_user_id))
        .arg(encoded)
        .query_async(&mut conn)
        .await;
}

async fn save_call_session(state: &AppState, call_id: &str, session: &CallSessionCache) {
    let Ok(encoded) = serde_json::to_string(session) else {
        return;
    };
    let mut conn = state.db.redis_conn.clone();
    let _: Result<String, _> = redis::cmd("SET")
        .arg(call_session_key(call_id))
        .arg(encoded)
        .arg("EX")
        .arg(CALL_SESSION_TTL_SECS)
        .query_async(&mut conn)
        .await;
}

async fn load_call_session(state: &AppState, call_id: &str) -> Option<CallSessionCache> {
    let mut conn = state.db.redis_conn.clone();
    let raw: Option<String> = redis::cmd("GET")
        .arg(call_session_key(call_id))
        .query_async(&mut conn)
        .await
        .ok()?;
    raw.and_then(|json| serde_json::from_str::<CallSessionCache>(&json).ok())
}

#[allow(clippy::too_many_arguments)]
async fn handle_call_invite(
    state: &AppState,
    sender_id: Uuid,
    target_user_id: Uuid,
    call_id: String,
    fallback_caller_name: Option<String>,
    fallback_caller_avatar: Option<String>,
    is_video: bool,
    sdp_offer: String,
) {
    let trimmed_call_id = call_id.trim();
    if target_user_id == sender_id || trimmed_call_id.is_empty() || sdp_offer.trim().is_empty() {
        return;
    }

    let is_blocked = sqlx::query(
        "SELECT 1 FROM user_blocks \
         WHERE (blocker_id = $1 AND blocked_id = $2) \
            OR (blocker_id = $2 AND blocked_id = $1) \
         LIMIT 1",
    )
    .bind(sender_id)
    .bind(target_user_id)
    .fetch_optional(&state.db.pg_pool)
    .await
    .ok()
    .flatten()
    .is_some();
    if is_blocked {
        tracing::warn!(%sender_id, %target_user_id, "Blocked WS CallInvite due to user_blocks");
        return;
    }

    let caller_row = sqlx::query("SELECT display_name, avatar_url FROM users WHERE id = $1")
        .bind(sender_id)
        .fetch_optional(&state.db.pg_pool)
        .await
        .ok()
        .flatten();

    let resolved_name = caller_row
        .as_ref()
        .and_then(|r| r.try_get::<String, _>("display_name").ok())
        .filter(|s| !s.trim().is_empty())
        .or(fallback_caller_name)
        .unwrap_or_else(|| "Người dùng Meyin".to_string());
    let resolved_avatar = caller_row
        .as_ref()
        .and_then(|r| r.try_get::<Option<String>, _>("avatar_url").ok())
        .flatten()
        .or(fallback_caller_avatar);

    save_call_session(
        state,
        trimmed_call_id,
        &CallSessionCache {
            caller_id: sender_id,
            callee_id: target_user_id,
            is_video,
            answered: false,
            created_at_unix: Utc::now().timestamp(),
        },
    )
    .await;

    let target_online = is_user_online(state, target_user_id).await;
    tracing::info!(
        %sender_id,
        %target_user_id,
        call_id = %trimmed_call_id,
        is_video,
        target_online,
        ice_handshake_timeout_secs = CALL_ICE_GATHERING_TIMEOUT_SECS,
        "Handling CallInvite"
    );

    if target_online {
        let event = WsEvent::CallInvite {
            call_id: trimmed_call_id.to_string(),
            caller_id: sender_id,
            caller_name: resolved_name,
            caller_avatar: resolved_avatar,
            is_video,
            sdp_offer,
        };
        publish_ws_event_to_user(state, target_user_id, &event).await;
    } else {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            call_id = %trimmed_call_id,
            "Target user offline in Redis presence; returning CallEnd to caller"
        );
        // Target user is currently offline: notify caller and persist missed call log
        let end_event = WsEvent::CallEnd {
            call_id: trimmed_call_id.to_string(),
            sender_id: target_user_id,
            duration_sec: 0,
        };
        publish_ws_event_to_user(state, sender_id, &end_event).await;
        persist_and_broadcast_call_log(
            state,
            trimmed_call_id,
            sender_id,
            target_user_id,
            is_video,
            0,
            CallTerminationKind::End,
            false,
            sender_id,
        )
        .await;
    }
}

async fn handle_call_answer(
    state: &AppState,
    sender_id: Uuid,
    target_user_id: Uuid,
    call_id: String,
    sdp_answer: String,
) {
    let trimmed_call_id = call_id.trim();
    if target_user_id == sender_id || trimmed_call_id.is_empty() || sdp_answer.trim().is_empty() {
        return;
    }

    let Some(mut session) = load_call_session(state, trimmed_call_id).await else {
        tracing::warn!(%sender_id, %target_user_id, call_id = %trimmed_call_id, "Rejected CallAnswer: call_session not found on Redis");
        return;
    };
    if !verify_call_session_peers(&session, sender_id, target_user_id) {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            caller_id = %session.caller_id,
            callee_id = %session.callee_id,
            call_id = %trimmed_call_id,
            "Rejected CallAnswer: sender_id/target_user_id not in call_session"
        );
        return;
    }

    session.answered = true;
    save_call_session(state, trimmed_call_id, &session).await;

    let target_online = is_user_online(state, target_user_id).await;
    tracing::info!(
        %sender_id,
        %target_user_id,
        call_id = %trimmed_call_id,
        target_online,
        handshake_timeout_secs = CALL_HANDSHAKE_TIMEOUT_SECS,
        "Handling CallAnswer"
    );

    // Always relay CallAnswer through Redis Pub/Sub even if presence TTL flickered
    // during cross-border mobile network transitions.
    let event = WsEvent::CallAnswer {
        call_id: trimmed_call_id.to_string(),
        responder_id: sender_id,
        sdp_answer,
    };
    publish_ws_event_to_user(state, target_user_id, &event).await;
}

async fn handle_call_ice_candidate(
    state: &AppState,
    sender_id: Uuid,
    target_user_id: Uuid,
    call_id: String,
    candidate: String,
    sdp_mid: Option<String>,
    sdp_mline_index: i32,
) {
    let trimmed_call_id = call_id.trim();
    if target_user_id == sender_id || trimmed_call_id.is_empty() || candidate.trim().is_empty() {
        return;
    }

    let Some(session) = load_call_session(state, trimmed_call_id).await else {
        tracing::warn!(%sender_id, %target_user_id, call_id = %trimmed_call_id, "Rejected CallIceCandidate: call_session not found on Redis");
        return;
    };
    if !verify_call_session_peers(&session, sender_id, target_user_id) {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            caller_id = %session.caller_id,
            callee_id = %session.callee_id,
            call_id = %trimmed_call_id,
            "Rejected CallIceCandidate: sender_id/target_user_id not in call_session"
        );
        return;
    }

    let is_blocked = sqlx::query(
        "SELECT 1 FROM user_blocks \
         WHERE (blocker_id = $1 AND blocked_id = $2) \
            OR (blocker_id = $2 AND blocked_id = $1) \
         LIMIT 1",
    )
    .bind(sender_id)
    .bind(target_user_id)
    .fetch_optional(&state.db.pg_pool)
    .await
    .ok()
    .flatten()
    .is_some();
    if is_blocked {
        tracing::warn!(%sender_id, %target_user_id, call_id = %trimmed_call_id, "Blocked WS CallIceCandidate due to user_blocks");
        return;
    }

    // Refresh presence for both signaling peers during up to 30s+ international ICE gathering
    save_call_session(state, trimmed_call_id, &session).await;

    let target_online = is_user_online(state, target_user_id).await;
    tracing::debug!(
        %sender_id,
        %target_user_id,
        call_id = %trimmed_call_id,
        target_online,
        ice_gathering_timeout_secs = CALL_ICE_GATHERING_TIMEOUT_SECS,
        "Relaying CallIceCandidate"
    );

    // Always relay trickle ICE candidates without dropping on presence flicker
    let event = WsEvent::CallIceCandidate {
        call_id: trimmed_call_id.to_string(),
        sender_id,
        candidate,
        sdp_mid,
        sdp_mline_index,
    };
    publish_ws_event_to_user(state, target_user_id, &event).await;
}

async fn handle_call_ice_restart(
    state: &AppState,
    sender_id: Uuid,
    target_user_id: Uuid,
    call_id: String,
    sdp_offer: String,
) {
    let trimmed_call_id = call_id.trim();
    if target_user_id == sender_id || trimmed_call_id.is_empty() || sdp_offer.trim().is_empty() {
        return;
    }

    let Some(session) = load_call_session(state, trimmed_call_id).await else {
        tracing::warn!(%sender_id, %target_user_id, call_id = %trimmed_call_id, "Rejected CallIceRestart: call_session not found on Redis");
        return;
    };
    if !verify_call_session_peers(&session, sender_id, target_user_id) {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            caller_id = %session.caller_id,
            callee_id = %session.callee_id,
            call_id = %trimmed_call_id,
            "Rejected CallIceRestart: sender_id/target_user_id not in call_session"
        );
        return;
    }
    if is_user_blocked(&state.db.pg_pool, sender_id, target_user_id).await {
        tracing::warn!(%sender_id, %target_user_id, call_id = %trimmed_call_id, "Blocked WS CallIceRestart due to user_blocks");
        return;
    }

    save_call_session(state, trimmed_call_id, &session).await;
    tracing::info!(
        %sender_id,
        %target_user_id,
        call_id = %trimmed_call_id,
        "Relaying CallIceRestart offer between active call peers"
    );

    let event = WsEvent::CallIceRestart {
        call_id: trimmed_call_id.to_string(),
        sender_id,
        sdp_offer,
    };
    publish_ws_event_to_user(state, target_user_id, &event).await;
}

async fn handle_call_termination(
    state: &AppState,
    sender_id: Uuid,
    target_user_id: Uuid,
    call_id: String,
    duration_sec: u64,
    kind: CallTerminationKind,
) {
    let trimmed_call_id = call_id.trim();
    if target_user_id == sender_id || trimmed_call_id.is_empty() {
        return;
    }

    let Some(session) = load_call_session(state, trimmed_call_id).await else {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            call_id = %trimmed_call_id,
            ?kind,
            "Ignored call termination: call_session not found on Redis (skipping relay and fake CallLog)"
        );
        return;
    };
    if !verify_call_session_peers(&session, sender_id, target_user_id) {
        tracing::warn!(
            %sender_id,
            %target_user_id,
            caller_id = %session.caller_id,
            callee_id = %session.callee_id,
            call_id = %trimmed_call_id,
            ?kind,
            "Rejected call termination: sender_id/target_user_id not in call_session"
        );
        return;
    }

    let target_online = is_user_online(state, target_user_id).await;
    tracing::info!(
        %sender_id,
        %target_user_id,
        call_id = %trimmed_call_id,
        ?kind,
        duration_sec,
        target_online,
        "Handling call termination"
    );

    let relay_event = match kind {
        CallTerminationKind::Reject => WsEvent::CallReject {
            call_id: trimmed_call_id.to_string(),
            sender_id,
            duration_sec,
        },
        CallTerminationKind::End => WsEvent::CallEnd {
            call_id: trimmed_call_id.to_string(),
            sender_id,
            duration_sec,
        },
        CallTerminationKind::Busy => WsEvent::CallBusy {
            call_id: trimmed_call_id.to_string(),
            sender_id,
            duration_sec,
        },
    };
    publish_ws_event_to_user(state, target_user_id, &relay_event).await;

    persist_and_broadcast_call_log(
        state,
        trimmed_call_id,
        session.caller_id,
        session.callee_id,
        session.is_video,
        duration_sec,
        kind,
        session.answered,
        sender_id,
    )
    .await;
}

fn format_call_duration_vi(duration_sec: u64) -> String {
    let hours = duration_sec / 3600;
    let mins = (duration_sec % 3600) / 60;
    let secs = duration_sec % 60;
    if hours > 0 {
        format!("{hours:02}:{mins:02}:{secs:02}")
    } else {
        format!("{mins:02}:{secs:02}")
    }
}

#[allow(clippy::too_many_arguments)]
async fn persist_and_broadcast_call_log(
    state: &AppState,
    call_id: &str,
    caller_id: Uuid,
    callee_id: Uuid,
    is_video: bool,
    duration_sec: u64,
    kind: CallTerminationKind,
    was_answered: bool,
    actor_id: Uuid,
) {
    if caller_id == callee_id {
        return;
    }

    // Ensure at most one call_log row per call_id even if both peers send call_end simultaneously
    {
        let mut conn = state.db.redis_conn.clone();
        let acquired: Option<String> = redis::cmd("SET")
            .arg(call_log_dedup_key(call_id))
            .arg("1")
            .arg("NX")
            .arg("EX")
            .arg(CALL_LOG_DEDUP_TTL_SECS)
            .query_async(&mut conn)
            .await
            .ok()
            .flatten();
        if acquired.is_none() {
            return;
        }
        let _: Result<i64, _> = redis::cmd("DEL")
            .arg(call_session_key(call_id))
            .query_async(&mut conn)
            .await;
    }

    let call_prefix = if is_video {
        "Cuộc gọi video"
    } else {
        "Cuộc gọi thoại"
    };
    let log_text = match kind {
        CallTerminationKind::End if duration_sec > 0 => {
            format!("{call_prefix} • {}", format_call_duration_vi(duration_sec))
        }
        CallTerminationKind::End if was_answered => {
            format!("{call_prefix} • 00:00")
        }
        CallTerminationKind::Busy => {
            if is_video {
                "Cuộc gọi video nhỡ • Đang bận".to_string()
            } else {
                "Cuộc gọi nhỡ • Đang bận".to_string()
            }
        }
        CallTerminationKind::Reject => {
            if actor_id == callee_id {
                format!("{call_prefix} bị từ chối")
            } else if is_video {
                "Cuộc gọi video nhỡ".to_string()
            } else {
                "Cuộc gọi nhỡ".to_string()
            }
        }
        CallTerminationKind::End => {
            if is_video {
                "Cuộc gọi video nhỡ".to_string()
            } else {
                "Cuộc gọi nhỡ".to_string()
            }
        }
    };

    let message_id = Uuid::now_v7();
    let nonce = "CALL_LOG".to_string();
    let inserted = sqlx::query(
        "INSERT INTO messages (id, sender_id, receiver_id, msg_type, ciphertext, nonce) \
         VALUES ($1, $2, $3, $4, $5, $6) \
         RETURNING created_at",
    )
    .bind(message_id)
    .bind(caller_id)
    .bind(callee_id)
    .bind(MessageType::CallLog.as_db_str())
    .bind(&log_text)
    .bind(&nonce)
    .fetch_one(&state.db.pg_pool)
    .await;

    let created_at: DateTime<Utc> = match inserted {
        Ok(row) => row.try_get("created_at").unwrap_or_else(|_| Utc::now()),
        Err(err) => {
            tracing::error!(%caller_id, %callee_id, error = %err, "Failed to persist call_log message");
            return;
        }
    };

    let event = WsEvent::NewMessage {
        id: message_id,
        sender_id: caller_id,
        receiver_id: callee_id,
        msg_type: MessageType::CallLog,
        packet: EncryptedPacket {
            ciphertext: log_text,
            nonce,
            sender_public_key: None,
            algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
        },
        created_at,
        file_url: None,
        file_name: None,
        file_size: None,
        mime_type: None,
    };

    publish_ws_event_to_user(state, caller_id, &event).await;
    publish_ws_event_to_user(state, callee_id, &event).await;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verify_call_session_peers_requires_exact_caller_and_callee() {
        let caller = Uuid::new_v4();
        let callee = Uuid::new_v4();
        let intruder = Uuid::new_v4();
        let session = CallSessionCache {
            caller_id: caller,
            callee_id: callee,
            is_video: true,
            answered: false,
            created_at_unix: 1_700_000_000,
        };

        assert!(verify_call_session_peers(&session, caller, callee));
        assert!(verify_call_session_peers(&session, callee, caller));
        assert!(!verify_call_session_peers(&session, intruder, caller));
        assert!(!verify_call_session_peers(&session, caller, intruder));
    }

    #[test]
    fn presence_offline_broadcasts_only_when_no_connections_remain() {
        assert!(should_broadcast_offline_for_remaining(0));
        assert!(!should_broadcast_offline_for_remaining(1));
        assert!(!should_broadcast_offline_for_remaining(2));
    }
}
