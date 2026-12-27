use std::{
    collections::HashSet,
    future::Future,
    pin::Pin,
    sync::{
        Arc, Mutex, RwLock,
        atomic::{AtomicBool, AtomicU64, Ordering},
    },
    time::Duration,
};

use futures_util::{SinkExt, StreamExt};
use obfstr::obfstr;
use rand::Rng;
use shared_types::{ApiResponse, WsClientMessage, WsEvent};
use tokio::sync::{mpsc, watch};
use tokio_tungstenite::{
    Connector, connect_async_tls_with_config,
    tungstenite::{
        Error as WsError, Message as WsMessage,
        client::IntoClientRequest,
        http::header::{AUTHORIZATION, HeaderName, HeaderValue},
    },
};

use crate::{
    SignedHeadersDto,
    error::{AppError, CoreDiagnosticError, DiagnosticScope},
    events::{CoreEvent, CoreEventBus, WsConnectionState},
    storage::LocalCacheDb,
};

const HEARTBEAT_INTERVAL: Duration = Duration::from_secs(25);
const HEARTBEAT_RX_TIMEOUT: Duration = Duration::from_secs(60);
const WS_CONNECT_TIMEOUT: Duration = Duration::from_secs(15);
const WS_IO_TIMEOUT: Duration = Duration::from_secs(10);
const INITIAL_BACKOFF_MS: u64 = 2_000;
const MAX_BACKOFF_MS: u64 = 30_000;
const MAX_JITTER_MS: u64 = 450;
const OUTBOX_MAX_RETRY_COUNT: i32 = 5;
const MAX_WS_MESSAGE_SIZE_BYTES: usize = 2 * 1024 * 1024; // 2 MiB
const MAX_WS_FRAME_SIZE_BYTES: usize = 1024 * 1024; // 1 MiB

fn build_ws_config() -> tokio_tungstenite::tungstenite::protocol::WebSocketConfig {
    let mut cfg = tokio_tungstenite::tungstenite::protocol::WebSocketConfig::default();
    cfg.max_message_size = Some(MAX_WS_MESSAGE_SIZE_BYTES);
    cfg.max_frame_size = Some(MAX_WS_FRAME_SIZE_BYTES);
    cfg
}

fn classify_ws_outbox_message(json_text: &str) -> Option<(String, String, String)> {
    if !json_text.contains("\"SEND_MESSAGE\"") && !json_text.contains("\"SEND_GROUP_MESSAGE\"") {
        return None;
    }
    match serde_json::from_str::<WsClientMessage>(json_text).ok()? {
        WsClientMessage::SendMessage {
            to_user_id, nonce, ..
        } => {
            let clean_nonce = nonce.trim().to_string();
            if clean_nonce.is_empty() {
                return None;
            }
            Some((
                format!("dm:{to_user_id}:{clean_nonce}"),
                to_user_id.to_string(),
                clean_nonce,
            ))
        }
        // SendGroupMessage in shared-types has no server-echoed client_msg_id yet, so persisting
        // it into pending_ws_outbox with an empty client_msg_id causes un-acked duplicate resends
        // on reconnect. Returning None still waits for live WS reconnect in send_json_wait without
        // retrying endlessly in SQLite.
        WsClientMessage::SendGroupMessage { .. } => None,
        _ => None,
    }
}

pub type SignHeadersFn =
    Arc<dyn Fn(&str, &str, &[u8]) -> Result<SignedHeadersDto, AppError> + Send + Sync>;
pub type SignHeadersRef<'a> =
    &'a (dyn Fn(&str, &str, &[u8]) -> Result<SignedHeadersDto, AppError> + Send + Sync);
/// Returns `(api_base_url, access_token, access_key, gate_token)` snapshot for each connect attempt.
pub type SnapshotAuthFn =
    Arc<dyn Fn() -> (String, Option<String>, Option<String>, Option<String>) + Send + Sync>;
pub type RefreshAuthFn = Arc<
    dyn Fn(Option<String>) -> Pin<Box<dyn Future<Output = Result<String, AppError>> + Send>>
        + Send
        + Sync,
>;
pub type SyncClockFn =
    Arc<dyn Fn(bool) -> Pin<Box<dyn Future<Output = Result<i64, AppError>> + Send>> + Send + Sync>;
pub type InvalidateSessionFn = Arc<dyn Fn(&str) + Send + Sync>;
pub type InvalidateKickedSessionFn = Arc<dyn Fn(&str, Option<&str>) + Send + Sync>;
pub type EventDispatchFn = Arc<dyn Fn(WsEvent) + Send + Sync>;

#[derive(Default, Clone)]
pub struct WsRecoveryHooks {
    pub refresh_auth: Option<RefreshAuthFn>,
    pub sync_clock: Option<SyncClockFn>,
    pub invalidate_session: Option<InvalidateSessionFn>,
    pub invalidate_kicked_session: Option<InvalidateKickedSessionFn>,
    pub on_device_banned: Option<InvalidateSessionFn>,
    pub app_version_code: Option<Arc<std::sync::atomic::AtomicI32>>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WsConnectFailure {
    pub http_status: Option<u16>,
    pub error_code: String,
    pub raw_detail: String,
    pub is_not_found: bool,
    pub is_timestamp_expired: bool,
    pub is_gate_expired: bool,
    pub is_device_banned: bool,
    pub is_session_kicked: bool,
    pub is_unrecoverable_forbidden: bool,
    pub is_auth_rejection: bool,
}

pub fn inspect_ws_connect_error(err: &WsError, endpoint: &str) -> WsConnectFailure {
    if let WsError::Http(resp) = err {
        let status = resp.status().as_u16();
        let reason_phrase = resp.status().canonical_reason().unwrap_or("HTTP Error");
        let body_text = resp
            .body()
            .as_deref()
            .map(|bytes| String::from_utf8_lossy(bytes).trim().to_string())
            .filter(|s| !s.is_empty());

        let mut parsed_code: Option<String> = None;
        let mut parsed_message: Option<String> = None;
        if let Some(ref raw) = body_text
            && raw.starts_with('{')
        {
            if let Ok(api_resp) = serde_json::from_str::<ApiResponse<serde_json::Value>>(raw) {
                parsed_code = api_resp
                    .error_code
                    .map(|c| c.trim().to_string())
                    .filter(|c| !c.is_empty());
                parsed_message = api_resp
                    .message
                    .map(|m| m.trim().to_string())
                    .filter(|m| !m.is_empty());
            }
            if (parsed_code.is_none() || parsed_message.is_none())
                && let Ok(val) = serde_json::from_str::<serde_json::Value>(raw)
            {
                if parsed_code.is_none() {
                    parsed_code = val
                        .get("error_code")
                        .or_else(|| val.get("error"))
                        .and_then(|v| v.as_str())
                        .map(|c| c.trim().to_string())
                        .filter(|c| !c.is_empty());
                }
                if parsed_message.is_none() {
                    parsed_message = val
                        .get("message")
                        .or_else(|| val.get("reason"))
                        .and_then(|v| v.as_str())
                        .map(|m| m.trim().to_string())
                        .filter(|m| !m.is_empty());
                }
            }
        }

        let body_summary = match (&parsed_code, &parsed_message, &body_text) {
            (Some(code), Some(msg), _) => format!("[{code}] {msg}"),
            (None, Some(msg), _) => msg.clone(),
            (Some(code), None, _) => code.clone(),
            (None, None, Some(raw)) => raw.chars().take(240).collect(),
            (None, None, None) => reason_phrase.to_string(),
        };

        let error_code = parsed_code
            .clone()
            .unwrap_or_else(|| format!("HTTP_{status}"));
        let raw_detail = format!("HTTP {status} {reason_phrase} tại {endpoint}: {body_summary}");

        let lower = body_summary.to_ascii_lowercase();
        let is_timestamp_expired = error_code.eq_ignore_ascii_case("ERR_TIMESTAMP_EXPIRED")
            || lower.contains("request expired")
            || lower.contains("x-timestamp");
        let is_gate_expired =
            error_code.eq_ignore_ascii_case("ERR_GATE_EXPIRED") || lower.contains("gate token");
        let is_device_banned = status == 403
            && (error_code.eq_ignore_ascii_case("DEVICE_BANNED")
                || body_summary.contains("DEVICE_BANNED"));
        let is_session_kicked = error_code.eq_ignore_ascii_case("ERR_SESSION_KICKED_NEW_DEVICE")
            || body_summary.contains("ERR_SESSION_KICKED_NEW_DEVICE");
        let is_unrecoverable_forbidden = status == 403 && !is_timestamp_expired && !is_gate_expired;
        let is_auth_rejection =
            status == 401 && !is_timestamp_expired && !is_gate_expired && !is_session_kicked;

        return WsConnectFailure {
            http_status: Some(status),
            error_code,
            raw_detail,
            is_not_found: status == 404,
            is_timestamp_expired,
            is_gate_expired,
            is_device_banned,
            is_session_kicked,
            is_unrecoverable_forbidden,
            is_auth_rejection,
        };
    }

    let raw_err = err.to_string();
    let lower = raw_err.to_ascii_lowercase();
    let error_code = if lower.contains("timed out") || lower.contains("timeout") {
        "ERR_TIMEOUT".to_string()
    } else if lower.contains("tls")
        || lower.contains("certificate")
        || lower.contains("ssl")
        || lower.contains("rustls")
    {
        "ERR_TLS_HANDSHAKE".to_string()
    } else if lower.contains("dns")
        || lower.contains("failed to lookup")
        || lower.contains("connection refused")
        || lower.contains("network is unreachable")
    {
        "ERR_CONNECT".to_string()
    } else {
        "ERR_NETWORK".to_string()
    };

    WsConnectFailure {
        http_status: None,
        error_code,
        raw_detail: format!("Handshake WebSocket thất bại tại {endpoint}: {raw_err}"),
        is_not_found: false,
        is_timestamp_expired: false,
        is_gate_expired: false,
        is_device_banned: false,
        is_session_kicked: false,
        is_unrecoverable_forbidden: false,
        is_auth_rejection: false,
    }
}

/// Computes exponential backoff with jitter (`2s -> 4s -> 8s -> 16s -> max 30s + [0..450ms]`).
pub fn compute_reconnect_backoff_ms(attempt: u32) -> u64 {
    let shift = attempt.saturating_sub(1).min(4);
    let base = INITIAL_BACKOFF_MS
        .saturating_mul(1_u64 << shift)
        .min(MAX_BACKOFF_MS);
    let jitter = rand::thread_rng().gen_range(0..=MAX_JITTER_MS);
    base.saturating_add(jitter)
}

/// Pure Rust WebSocket State Machine running on global `core_runtime()`.
/// Manages `Connecting` -> `Connected` -> `Reconnecting` (exp backoff + jitter) -> `Disconnected`,
/// Zero-Trust HMAC handshake, 25s/60s ping-pong heartbeat, and direct push onto `CoreEventBus`.
pub struct WsClient {
    outbound_tx: Mutex<Option<mpsc::Sender<String>>>,
    connected: Arc<AtomicBool>,
    connected_watch_tx: Arc<watch::Sender<bool>>,
    connected_watch_rx: watch::Receiver<bool>,
    state: Arc<RwLock<WsConnectionState>>,
    task_handle: Mutex<Option<tokio::task::AbortHandle>>,
    last_endpoint: Arc<Mutex<Option<String>>>,
    last_diagnostic: Arc<Mutex<Option<CoreDiagnosticError>>>,
    wake_backoff_notify: Arc<tokio::sync::Notify>,
    force_reconnect_notify: Arc<tokio::sync::Notify>,
    force_reconnect_epoch: Arc<AtomicU64>,
    tls_config: Option<Arc<rustls::ClientConfig>>,
    local_cache: Option<LocalCacheDb>,
    queued_outbox_ids: Arc<Mutex<HashSet<String>>>,
    event_bus: Arc<CoreEventBus>,
}

impl WsClient {
    pub fn new(event_bus: Arc<CoreEventBus>) -> Self {
        let default_tls = crate::network::tls_pinning::build_pinned_rustls_config(
            &crate::core_vault::DevMockVault,
        )
        .ok();
        Self::new_with_tls(event_bus, default_tls)
    }

    pub fn new_with_tls(
        event_bus: Arc<CoreEventBus>,
        tls_config: Option<Arc<rustls::ClientConfig>>,
    ) -> Self {
        Self::new_with_tls_and_cache(event_bus, tls_config, None)
    }

    pub fn new_with_tls_and_cache(
        event_bus: Arc<CoreEventBus>,
        tls_config: Option<Arc<rustls::ClientConfig>>,
        local_cache: Option<LocalCacheDb>,
    ) -> Self {
        let initial_state = WsConnectionState::Disconnected {
            endpoint: "/api/v1/ws/chat".to_string(),
            reason: String::new(),
        };
        let (connected_watch_tx, connected_watch_rx) = watch::channel(false);
        Self {
            outbound_tx: Mutex::new(None),
            connected: Arc::new(AtomicBool::new(false)),
            connected_watch_tx: Arc::new(connected_watch_tx),
            connected_watch_rx,
            state: Arc::new(RwLock::new(initial_state)),
            task_handle: Mutex::new(None),
            last_endpoint: Arc::new(Mutex::new(None)),
            last_diagnostic: Arc::new(Mutex::new(None)),
            wake_backoff_notify: Arc::new(tokio::sync::Notify::new()),
            force_reconnect_notify: Arc::new(tokio::sync::Notify::new()),
            force_reconnect_epoch: Arc::new(AtomicU64::new(0)),
            tls_config,
            local_cache,
            queued_outbox_ids: Arc::new(Mutex::new(HashSet::new())),
            event_bus,
        }
    }

    pub fn notify_network_changed(&self) {
        self.force_reconnect_epoch.fetch_add(1, Ordering::AcqRel);
        self.wake_backoff_notify.notify_one();
        self.force_reconnect_notify.notify_one();
    }

    pub fn is_connected(&self) -> bool {
        self.connected.load(Ordering::Relaxed)
    }

    pub fn connection_state(&self) -> WsConnectionState {
        self.state
            .read()
            .map(|g| g.clone())
            .unwrap_or_else(|_| WsConnectionState::Disconnected {
                endpoint: "/api/v1/ws/chat".to_string(),
                reason: String::new(),
            })
    }

    pub fn ensure_started(
        &self,
        snapshot_auth: SnapshotAuthFn,
        sign_fn: SignHeadersFn,
        hooks: WsRecoveryHooks,
        on_event: EventDispatchFn,
    ) {
        // Hold `task_handle` mutex until the spawned task's AbortHandle is recorded so
        // concurrent `ensure_started` calls cannot spawn duplicate WebSocket loops.
        let mut task_guard = self
            .task_handle
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        if let Some(handle) = task_guard.as_ref()
            && !handle.is_finished()
        {
            match self.connection_state() {
                WsConnectionState::Connected { .. } | WsConnectionState::Connecting { .. } => {
                    // Never disrupt an active or in-flight WebSocket handshake.
                }
                WsConnectionState::Reconnecting { .. } | WsConnectionState::Disconnected { .. } => {
                    self.wake_backoff_notify.notify_one();
                }
            }
            return;
        }

        let Some(rt_handle) = crate::runtime::core_runtime()
            .ok()
            .map(|rt| rt.handle().clone())
            .or_else(|| tokio::runtime::Handle::try_current().ok())
        else {
            drop(task_guard);
            tracing::error!("No Tokio runtime available for realtime WebSocket worker");
            let reason = "Không thể khởi tạo Tokio runtime cho WebSocket".to_string();
            let diag = CoreDiagnosticError::new(
                DiagnosticScope::WebSocket,
                None,
                "ERR_WS_RUNTIME",
                "/api/v1/ws/chat",
                "Không thể khởi tạo runtime WebSocket",
                reason.clone(),
            );
            Self::transition_state(
                &self.connected,
                &self.connected_watch_tx,
                &self.state,
                &self.last_diagnostic,
                &self.event_bus,
                WsConnectionState::Disconnected {
                    endpoint: "/api/v1/ws/chat".to_string(),
                    reason,
                },
                Some(diag),
            );
            return;
        };

        let (out_tx, mut out_rx) = mpsc::channel::<String>(128);
        if let Ok(mut guard) = self.outbound_tx.lock() {
            *guard = Some(out_tx);
        }

        let connected_flag = Arc::clone(&self.connected);
        let connected_watch_tx = Arc::clone(&self.connected_watch_tx);
        let state_ref = Arc::clone(&self.state);
        let last_endpoint_ref = Arc::clone(&self.last_endpoint);
        let last_diag_ref = Arc::clone(&self.last_diagnostic);
        let wake_backoff_notify = Arc::clone(&self.wake_backoff_notify);
        let force_reconnect_notify = Arc::clone(&self.force_reconnect_notify);
        let force_reconnect_epoch = Arc::clone(&self.force_reconnect_epoch);
        let tls_config = self.tls_config.clone();
        let local_cache = self.local_cache.clone();
        let queued_outbox_ids = Arc::clone(&self.queued_outbox_ids);
        let event_bus = Arc::clone(&self.event_bus);
        let refresh_auth = hooks.refresh_auth;
        let sync_clock = hooks.sync_clock;
        let invalidate_session = hooks.invalidate_session;
        let on_device_banned = hooks.on_device_banned;
        let app_version_code = hooks.app_version_code;

        let join_handle = rt_handle.spawn(async move {
            let mut attempt: u32 = 0;
            let mut use_legacy_ws_path = false;
            let mut retried_clock_sync = false;
            let mut retried_auth_refresh = false;
            let mut reported_exhausted_outbox: HashSet<String> = HashSet::new();

            loop {
                let active_path = if use_legacy_ws_path {
                    obfstr!("/api/v1/ws").to_string()
                } else {
                    obfstr!("/api/v1/ws/chat").to_string()
                };
                let (base_url, token_opt, _access_key_opt, _gate_token_opt) = snapshot_auth();
                let endpoint_guess = format_ws_endpoint_with_path(&base_url, &active_path);
                if let Ok(mut ep_guard) = last_endpoint_ref.lock() {
                    *ep_guard = Some(endpoint_guess.clone());
                }

                let Some(access_token) = token_opt.filter(|t| !t.trim().is_empty()) else {
                    attempt = 0;
                    retried_clock_sync = false;
                    retried_auth_refresh = false;
                    Self::transition_state(
                        &connected_flag,
                        &connected_watch_tx,
                        &state_ref,
                        &last_diag_ref,
                        &event_bus,
                        WsConnectionState::Disconnected {
                            endpoint: endpoint_guess,
                            reason: "Chưa đăng nhập phiên tài khoản".to_string(),
                        },
                        None,
                    );
                    tokio::select! {
                        _ = tokio::time::sleep(Duration::from_secs(2)) => {}
                        _ = wake_backoff_notify.notified() => {}
                        _ = force_reconnect_notify.notified() => {}
                    }
                    continue;
                };

                if let Some(ref sync_fn) = sync_clock {
                    let _ = sync_fn(false).await;
                }

                let connect_epoch = force_reconnect_epoch.load(Ordering::Acquire);
                Self::transition_state(
                    &connected_flag,
                    &connected_watch_tx,
                    &state_ref,
                    &last_diag_ref,
                    &event_bus,
                    WsConnectionState::Connecting {
                        endpoint: endpoint_guess.clone(),
                    },
                    None,
                );

                let ws_req = match build_ws_request_with_path(
                    &base_url,
                    &active_path,
                    &access_token,
                    &*sign_fn,
                ) {
                    Ok(mut req) => {
                        if let Some(ref vc_arc) = app_version_code {
                            let vc = vc_arc.load(Ordering::Relaxed);
                            if vc > 0
                                && let Ok(hv) = HeaderValue::from_str(&vc.to_string())
                            {
                                req.headers_mut()
                                    .insert(HeaderName::from_static("x-app-version-code"), hv);
                            }
                        }
                        req.headers_mut().insert(
                            HeaderName::from_static("x-platform"),
                            HeaderValue::from_static(
                                crate::network::client::client_platform_header_value(),
                            ),
                        );
                        req
                    }
                    Err(err) => {
                        attempt = attempt.saturating_add(1);
                        let backoff_ms = compute_reconnect_backoff_ms(attempt);
                        let reason = format!("Không thể ký yêu cầu WebSocket tại {endpoint_guess}: {err}");
                        let diag = CoreDiagnosticError::new(
                            DiagnosticScope::WebSocket,
                            None,
                            "ERR_WS_SIGN",
                            endpoint_guess.clone(),
                            "Không thể ký yêu cầu WebSocket",
                            reason.clone(),
                        );
                        Self::transition_state(
                            &connected_flag,
                            &connected_watch_tx,
                            &state_ref,
                            &last_diag_ref,
                            &event_bus,
                            WsConnectionState::Reconnecting {
                                endpoint: endpoint_guess,
                                attempt,
                                backoff_ms,
                                reason,
                            },
                            Some(diag),
                        );
                        tokio::select! {
                            _ = tokio::time::sleep(Duration::from_millis(backoff_ms)) => {}
                            _ = wake_backoff_notify.notified() => {
                                attempt = 0;
                            }
                            _ = force_reconnect_notify.notified() => {
                                attempt = 0;
                            }
                        }
                        continue;
                    }
                };

                let tls_connector = tls_config.as_ref().map(|cfg| Connector::Rustls(Arc::clone(cfg)));
                let ws_config = build_ws_config();
                let connect_result = tokio::time::timeout(
                    WS_CONNECT_TIMEOUT,
                    connect_async_tls_with_config(ws_req, Some(ws_config), false, tls_connector),
                )
                .await;
                let ws_stream = match connect_result {
                    Ok(Ok((mut stream, _))) => {
                        if force_reconnect_epoch.load(Ordering::Acquire) != connect_epoch {
                            let _ = tokio::time::timeout(WS_IO_TIMEOUT, stream.close(None)).await;
                            attempt = 0;
                            continue;
                        }
                        attempt = 0;
                        retried_clock_sync = false;
                        retried_auth_refresh = false;
                        Self::transition_state(
                            &connected_flag,
                            &connected_watch_tx,
                            &state_ref,
                            &last_diag_ref,
                            &event_bus,
                            WsConnectionState::Connected {
                                endpoint: endpoint_guess.clone(),
                            },
                            None,
                        );
                        event_bus.clear_diagnostic(DiagnosticScope::WebSocket);
                        if let Some(chat_diag) =
                            event_bus.active_diagnostic(DiagnosticScope::ChatDirect)
                            && (chat_diag.error_code == "ERR_WS_NOT_CONNECTED"
                                || (chat_diag.error_code == "ERR_NETWORK"
                                    && chat_diag.raw_detail.contains("WebSocket")))
                        {
                            event_bus.clear_diagnostic(DiagnosticScope::ChatDirect);
                        }
                        stream
                    }
                    Err(_elapsed) => {
                        attempt = attempt.saturating_add(1);
                        let backoff_ms = compute_reconnect_backoff_ms(attempt);
                        let raw_detail = format!(
                            "Handshake WebSocket quá thời gian chờ ({}s) tại {endpoint_guess}",
                            WS_CONNECT_TIMEOUT.as_secs()
                        );
                        let reason = format!(
                            "Kết nối WebSocket thất bại (lần {attempt}, thử lại sau {backoff_ms}ms): {raw_detail}"
                        );
                        tracing::warn!("{reason}");
                        let diag = CoreDiagnosticError::new(
                            DiagnosticScope::WebSocket,
                            None,
                            "ERR_TIMEOUT",
                            endpoint_guess.clone(),
                            "Kết nối WebSocket quá thời gian chờ",
                            raw_detail,
                        );
                        Self::transition_state(
                            &connected_flag,
                            &connected_watch_tx,
                            &state_ref,
                            &last_diag_ref,
                            &event_bus,
                            WsConnectionState::Reconnecting {
                                endpoint: endpoint_guess,
                                attempt,
                                backoff_ms,
                                reason,
                            },
                            Some(diag),
                        );
                        tokio::select! {
                            _ = tokio::time::sleep(Duration::from_millis(backoff_ms)) => {}
                            _ = wake_backoff_notify.notified() => {
                                attempt = 0;
                            }
                            _ = force_reconnect_notify.notified() => {
                                attempt = 0;
                            }
                        }
                        continue;
                    }
                    Ok(Err(err)) => {
                        let failure = inspect_ws_connect_error(&err, &endpoint_guess);
                        if failure.http_status == Some(426) {
                            let outdated = match &err {
                                WsError::Http(resp) => resp.body().as_deref().and_then(|bytes| {
                                    serde_json::from_slice::<shared_types::AppVersionOutdatedResponse>(
                                        bytes,
                                    )
                                    .ok()
                                }),
                                _ => None,
                            }
                            .unwrap_or_else(|| shared_types::AppVersionOutdatedResponse {
                                error: "APP_VERSION_OUTDATED".to_string(),
                                message: "Phiên bản ứng dụng của bạn đã quá cũ (cách hơn 5 bản cập nhật). Vui lòng cập nhật phiên bản mới nhất để tiếp tục sử dụng.".to_string(),
                                min_supported_version_code: 0,
                                latest_version_code: 0,
                                update_url: format!(
                                    "{}/download/SoulLink-Share.apk",
                                    base_url.trim_end_matches('/')
                                ),
                            });
                            if cfg!(target_os = "ios") {
                                tracing::warn!(
                                    min_supported_version_code = outdated.min_supported_version_code,
                                    latest_version_code = outdated.latest_version_code,
                                    endpoint = %endpoint_guess,
                                    "WebSocket nhận HTTP 426 trên iOS; bỏ qua sự kiện khóa màn hình AppVersionOutdated"
                                );
                            } else {
                                event_bus.emit(crate::events::CoreEvent::AppVersionOutdated {
                                    min_supported_version_code: outdated.min_supported_version_code,
                                    latest_version_code: outdated.latest_version_code,
                                    update_url: outdated.update_url,
                                    message: outdated.message.clone(),
                                });
                            }
                            Self::transition_state(
                                &connected_flag,
                                &connected_watch_tx,
                                &state_ref,
                                &last_diag_ref,
                                &event_bus,
                                WsConnectionState::Disconnected {
                                    endpoint: endpoint_guess,
                                    reason: outdated.message,
                                },
                                None,
                            );
                            return;
                        }
                        if failure.is_not_found && !use_legacy_ws_path {
                            tracing::warn!(
                                "WebSocket endpoint /api/v1/ws/chat trả về 404; tự động chuyển dự phòng sang /api/v1/ws"
                            );
                            use_legacy_ws_path = true;
                            attempt = 0;
                            continue;
                        }

                        if failure.is_timestamp_expired && !retried_clock_sync {
                            retried_clock_sync = true;
                            if let Some(ref sync_fn) = sync_clock {
                                tracing::warn!("WebSocket handshake bị từ chối (ERR_TIMESTAMP_EXPIRED); đồng bộ lại đồng hồ máy chủ...");
                                if sync_fn(true).await.is_ok() {
                                    attempt = 0;
                                    continue;
                                }
                            }
                        }

                        let mut detail_override: Option<String> = None;
                        if failure.is_device_banned {
                            tracing::error!(
                                "WebSocket nhận HTTP 403 DEVICE_BANNED tại {}; dừng kết nối lại",
                                endpoint_guess
                            );
                            if let Some(ref banned_fn) = on_device_banned {
                                banned_fn(&failure.raw_detail);
                            }
                            let diag = CoreDiagnosticError::new(
                                DiagnosticScope::WebSocket,
                                Some(403),
                                "DEVICE_BANNED",
                                endpoint_guess.clone(),
                                "Thiết bị đã bị khóa truy cập",
                                failure.raw_detail.clone(),
                            );
                            event_bus.emit(CoreEvent::DeviceBanned {
                                reason: failure.raw_detail.clone(),
                            });
                            Self::transition_state(
                                &connected_flag,
                                &connected_watch_tx,
                                &state_ref,
                                &last_diag_ref,
                                &event_bus,
                                WsConnectionState::Disconnected {
                                    endpoint: endpoint_guess,
                                    reason: failure.raw_detail,
                                },
                                Some(diag),
                            );
                            return;
                        }

                        if failure.is_session_kicked {
                            tracing::warn!(
                                "WebSocket bị từ chối do tài khoản đăng nhập trên thiết bị khác ({}); kiểm tra grace/token",
                                failure.raw_detail
                            );
                            if let Some(ref kicked_fn) = hooks.invalidate_kicked_session {
                                kicked_fn(&failure.raw_detail, Some(&access_token));
                            }
                            attempt = attempt.saturating_add(1);
                            let backoff_ms = compute_reconnect_backoff_ms(attempt);
                            let diag = CoreDiagnosticError::new(
                                DiagnosticScope::WebSocket,
                                failure.http_status,
                                failure.error_code,
                                endpoint_guess.clone(),
                                "Kết nối WebSocket bị từ chối",
                                failure.raw_detail.clone(),
                            );
                            Self::transition_state(
                                &connected_flag,
                                &connected_watch_tx,
                                &state_ref,
                                &last_diag_ref,
                                &event_bus,
                                WsConnectionState::Disconnected {
                                    endpoint: endpoint_guess,
                                    reason: failure.raw_detail,
                                },
                                Some(diag),
                            );
                            if snapshot_auth().1.is_none() {
                                return;
                            }
                            tokio::select! {
                                _ = tokio::time::sleep(Duration::from_millis(backoff_ms)) => {}
                                _ = wake_backoff_notify.notified() => {
                                    attempt = 0;
                                }
                                _ = force_reconnect_notify.notified() => {
                                    attempt = 0;
                                }
                            }
                            continue;
                        }

                        if failure.http_status == Some(403)
                            && (failure.is_unrecoverable_forbidden
                                || (failure.is_timestamp_expired && retried_clock_sync))
                        {
                            tracing::warn!(
                                "WebSocket nhận HTTP 403 không thể phục hồi ({}); dừng retry (không emit SessionExpired)",
                                failure.raw_detail
                            );
                            let diag = CoreDiagnosticError::new(
                                DiagnosticScope::WebSocket,
                                Some(403),
                                failure.error_code,
                                endpoint_guess.clone(),
                                "Kết nối WebSocket bị từ chối (403)",
                                failure.raw_detail.clone(),
                            );
                            Self::transition_state(
                                &connected_flag,
                                &connected_watch_tx,
                                &state_ref,
                                &last_diag_ref,
                                &event_bus,
                                WsConnectionState::Disconnected {
                                    endpoint: endpoint_guess,
                                    reason: failure.raw_detail,
                                },
                                Some(diag),
                            );
                            return;
                        }

                        if failure.is_auth_rejection {
                            if !retried_auth_refresh {
                                if let Some(ref refresh_fn) = refresh_auth {
                                    tracing::warn!(
                                        "WebSocket handshake bị từ chối ({}); thử làm mới access token...",
                                        failure.raw_detail
                                    );
                                    match refresh_fn(Some(access_token.clone())).await {
                                        Ok(_) => {
                                            retried_auth_refresh = true;
                                            attempt = 0;
                                            tokio::time::sleep(Duration::from_millis(150)).await;
                                            continue;
                                        }
                                        Err(refresh_err) => {
                                            let is_session_expired = matches!(
                                                &refresh_err,
                                                AppError::Api { code, .. } if code == "ERR_SESSION_EXPIRED"
                                            );
                                            if is_session_expired {
                                                Self::transition_state(
                                                    &connected_flag,
                                                    &connected_watch_tx,
                                                    &state_ref,
                                                    &last_diag_ref,
                                                    &event_bus,
                                                    WsConnectionState::Disconnected {
                                                        endpoint: endpoint_guess,
                                                        reason: "Phiên đăng nhập đã hết hạn".to_string(),
                                                    },
                                                    None,
                                                );
                                                return;
                                            }
                                            tracing::warn!(
                                                "Làm mới token cho WebSocket thất bại tạm thời: {refresh_err}"
                                            );
                                            detail_override = Some(format!(
                                                "{} (refresh lỗi: {refresh_err})",
                                                failure.raw_detail
                                            ));
                                        }
                                    }
                                } else {
                                    Self::transition_state(
                                        &connected_flag,
                                        &connected_watch_tx,
                                        &state_ref,
                                        &last_diag_ref,
                                        &event_bus,
                                        WsConnectionState::Disconnected {
                                            endpoint: endpoint_guess,
                                            reason: "Chưa đăng nhập phiên tài khoản".to_string(),
                                        },
                                        None,
                                    );
                                    return;
                                }
                            } else if failure.http_status == Some(401)
                                || matches!(
                                    failure.error_code.as_str(),
                                    "ERR_UNAUTHORIZED" | "ERR_TOKEN_EXPIRED" | "ERR_DEVICE_MISMATCH"
                                )
                            {
                                // Only /api/v1/auth/refresh may emit SessionExpired. Log and back off instead of wiping session.
                                tracing::warn!(
                                    "WebSocket vẫn bị từ chối ({}) sau khi vừa làm mới token; KHÔNG hủy phiên mà thử lại theo backoff",
                                    failure.raw_detail
                                );
                                let _ = &invalidate_session;
                                detail_override = Some(format!(
                                    "{} (giữ phiên, chờ kết nối lại)",
                                    failure.raw_detail
                                ));
                            }
                        }

                        retried_clock_sync = false;
                        retried_auth_refresh = false;

                        attempt = attempt.saturating_add(1);
                        let backoff_ms = compute_reconnect_backoff_ms(attempt);
                        let raw_detail = detail_override.unwrap_or_else(|| failure.raw_detail.clone());
                        let reason = format!(
                            "Kết nối WebSocket thất bại (lần {attempt}, thử lại sau {backoff_ms}ms): {raw_detail}"
                        );
                        tracing::warn!("{reason}");
                        let diag = CoreDiagnosticError::new(
                            DiagnosticScope::WebSocket,
                            failure.http_status,
                            failure.error_code,
                            endpoint_guess.clone(),
                            "Kết nối WebSocket bị gián đoạn",
                            raw_detail,
                        );
                        Self::transition_state(
                            &connected_flag,
                            &connected_watch_tx,
                            &state_ref,
                            &last_diag_ref,
                            &event_bus,
                            WsConnectionState::Reconnecting {
                                endpoint: endpoint_guess,
                                attempt,
                                backoff_ms,
                                reason,
                            },
                            Some(diag),
                        );
                        tokio::select! {
                            _ = tokio::time::sleep(Duration::from_millis(backoff_ms)) => {}
                            _ = wake_backoff_notify.notified() => {
                                attempt = 0;
                            }
                            _ = force_reconnect_notify.notified() => {
                                attempt = 0;
                            }
                        }
                        continue;
                    }
                };

                let (mut ws_sink, mut ws_reader) = ws_stream.split();
                // Drain any stale force-reconnect permit queued before this handshake succeeded.
                tokio::select! {
                    biased;
                    _ = force_reconnect_notify.notified() => {}
                    _ = std::future::ready(()) => {}
                }
                let mut heartbeat = tokio::time::interval(HEARTBEAT_INTERVAL);
                heartbeat.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
                heartbeat.tick().await;
                let mut last_rx_at = tokio::time::Instant::now();
                let mut disconnect_reason = String::new();
                let mut immediate_reconnect = false;
                let mut outbox_flush_failed = false;

                // Flush un-acked chat messages from SQLite `pending_ws_outbox` in FIFO order on connect/reconnect.
                // Do NOT silently purge exhausted rows: preserve them and surface a clear retry diagnostic to UI.
                if let Some(ref cache_db) = local_cache {
                    if let Ok(all_items) = cache_db.list_pending_ws_outbox(i32::MAX) {
                        let newly_exhausted: Vec<String> = all_items
                            .iter()
                            .filter(|item| {
                                item.retry_count >= OUTBOX_MAX_RETRY_COUNT
                                    && reported_exhausted_outbox.insert(item.outbox_id.clone())
                            })
                            .map(|item| item.outbox_id.clone())
                            .collect();
                        if !newly_exhausted.is_empty() {
                            tracing::error!(
                                count = newly_exhausted.len(),
                                max_retries = OUTBOX_MAX_RETRY_COUNT,
                                ids = ?newly_exhausted,
                                "WS outbox messages exceeded retry limit; keeping in SQLite and surfacing error to UI"
                            );
                            event_bus.raise_diagnostic(CoreDiagnosticError::new(
                                DiagnosticScope::ChatDirect,
                                None,
                                "ERR_OUTBOX_EXHAUSTED",
                                endpoint_guess.clone(),
                                format!(
                                    "Có {} tin nhắn chưa gửi được sau {} lần thử. Vui lòng kiểm tra kết nối và gửi lại.",
                                    newly_exhausted.len(),
                                    OUTBOX_MAX_RETRY_COUNT
                                ),
                                format!("Exhausted outbox IDs: {}", newly_exhausted.join(", ")),
                            ));
                        }
                    }
                    if let Ok(pending_items) = cache_db.list_pending_ws_outbox(OUTBOX_MAX_RETRY_COUNT) {
                        for item in pending_items {
                            let already_queued = queued_outbox_ids
                                .lock()
                                .ok()
                                .is_some_and(|g| g.contains(&item.outbox_id));
                            if already_queued {
                                continue;
                            }
                            match tokio::time::timeout(
                                WS_IO_TIMEOUT,
                                ws_sink.send(WsMessage::Text(item.payload_json.into())),
                            )
                            .await
                            {
                                Ok(Ok(())) => {}
                                Ok(Err(err)) => {
                                    disconnect_reason = format!("Lỗi gửi lại khung Outbox WebSocket: {err}");
                                    outbox_flush_failed = true;
                                    break;
                                }
                                Err(_) => {
                                    disconnect_reason = format!(
                                        "Quá thời gian gửi lại khung Outbox WebSocket ({}s)",
                                        WS_IO_TIMEOUT.as_secs()
                                    );
                                    outbox_flush_failed = true;
                                    break;
                                }
                            }
                            let _ = cache_db.mark_ws_outbox_sent_attempt(&item.outbox_id);
                        }
                    }
                }

                if !outbox_flush_failed {
                loop {
                    tokio::select! {
                        _ = force_reconnect_notify.notified() => {
                            if force_reconnect_epoch.load(Ordering::Acquire) != connect_epoch {
                                immediate_reconnect = true;
                                disconnect_reason = "Mạng thay đổi, đang kết nối lại WebSocket...".to_string();
                                let _ = tokio::time::timeout(WS_IO_TIMEOUT, ws_sink.close()).await;
                                break;
                            }
                        }
                        maybe_out = out_rx.recv() => {
                            match maybe_out {
                                Some(json_text) => {
                                    if let Some((outbox_id, _, _)) = classify_ws_outbox_message(&json_text)
                                        && let Ok(mut qguard) = queued_outbox_ids.lock()
                                    {
                                        qguard.remove(&outbox_id);
                                    }
                                    match tokio::time::timeout(
                                        WS_IO_TIMEOUT,
                                        ws_sink.send(WsMessage::Text(json_text.into())),
                                    )
                                    .await
                                    {
                                        Ok(Ok(())) => {}
                                        Ok(Err(err)) => {
                                            disconnect_reason = format!("Lỗi gửi khung WebSocket: {err}");
                                            break;
                                        }
                                        Err(_) => {
                                            disconnect_reason = format!(
                                                "Quá thời gian gửi khung WebSocket ({}s)",
                                                WS_IO_TIMEOUT.as_secs()
                                            );
                                            break;
                                        }
                                    }
                                }
                                None => {
                                    Self::transition_state(
                                        &connected_flag,
                                        &connected_watch_tx,
                                        &state_ref,
                                        &last_diag_ref,
                                        &event_bus,
                                        WsConnectionState::Disconnected {
                                            endpoint: endpoint_guess,
                                            reason: "Đã đóng kết nối WebSocket".to_string(),
                                        },
                                        None,
                                    );
                                    return;
                                }
                            }
                        }
                        _ = heartbeat.tick() => {
                            if last_rx_at.elapsed() >= HEARTBEAT_RX_TIMEOUT {
                                disconnect_reason = "WebSocket heartbeat pong timeout (60s)".to_string();
                                break;
                            }
                            match tokio::time::timeout(
                                WS_IO_TIMEOUT,
                                ws_sink.send(WsMessage::Ping(b"sl".to_vec().into())),
                            )
                            .await
                            {
                                Ok(Ok(())) => {}
                                Ok(Err(err)) => {
                                    disconnect_reason = format!("WebSocket heartbeat ping lỗi: {err}");
                                    break;
                                }
                                Err(_) => {
                                    disconnect_reason = format!(
                                        "WebSocket heartbeat ping quá thời gian ({}s)",
                                        WS_IO_TIMEOUT.as_secs()
                                    );
                                    break;
                                }
                            }
                        }
                        maybe_frame = ws_reader.next() => {
                            match maybe_frame {
                                Some(Ok(WsMessage::Text(text))) => {
                                    last_rx_at = tokio::time::Instant::now();
                                    match serde_json::from_str::<WsEvent>(text.as_str()) {
                                        Ok(ev) => {
                                            if let Some(ref cache_db) = local_cache
                                                && let WsEvent::NewMessage { ref packet, .. } = ev
                                            {
                                                let _ = cache_db.ack_ws_outbox_by_client_msg_id(&packet.nonce);
                                            }
                                            on_event(ev);
                                        }
                                        Err(parse_err) => {
                                            let preview: String = text.chars().take(180).collect();
                                            tracing::warn!("Ignoring unrecognized WS frame: {parse_err}");
                                            event_bus.raise_diagnostic(CoreDiagnosticError::new(
                                                DiagnosticScope::WebSocket,
                                                None,
                                                "ERR_WS_DECODE",
                                                endpoint_guess.clone(),
                                                format!("Không giải mã được khung WebSocket: {parse_err}"),
                                                preview,
                                            ));
                                        }
                                    }
                                }
                                Some(Ok(WsMessage::Ping(payload))) => {
                                    last_rx_at = tokio::time::Instant::now();
                                    match tokio::time::timeout(
                                        WS_IO_TIMEOUT,
                                        ws_sink.send(WsMessage::Pong(payload)),
                                    )
                                    .await
                                    {
                                        Ok(Ok(())) => {}
                                        Ok(Err(err)) => {
                                            disconnect_reason = format!("WebSocket pong lỗi: {err}");
                                            break;
                                        }
                                        Err(_) => {
                                            disconnect_reason = format!(
                                                "WebSocket pong quá thời gian ({}s)",
                                                WS_IO_TIMEOUT.as_secs()
                                            );
                                            break;
                                        }
                                    }
                                }
                                Some(Ok(WsMessage::Pong(_))) => {
                                    last_rx_at = tokio::time::Instant::now();
                                }
                                Some(Ok(WsMessage::Close(frame))) => {
                                    disconnect_reason = match frame {
                                        Some(f) => format!("WebSocket bị đóng ({:?}): {}", f.code, f.reason),
                                        None => "WebSocket bị đóng từ máy chủ".to_string(),
                                    };
                                    break;
                                }
                                None => {
                                    disconnect_reason = "Luồng WebSocket kết thúc (EOF)".to_string();
                                    break;
                                }
                                Some(Ok(_)) => {
                                    last_rx_at = tokio::time::Instant::now();
                                }
                                Some(Err(err)) => {
                                    tracing::warn!("WS read error: {err}");
                                    disconnect_reason = format!("Lỗi đọc WebSocket: {err}");
                                    break;
                                }
                            }
                        }
                    }
                }
                }

                if immediate_reconnect {
                    attempt = 0;
                    Self::transition_state(
                        &connected_flag,
                        &connected_watch_tx,
                        &state_ref,
                        &last_diag_ref,
                        &event_bus,
                        WsConnectionState::Connecting {
                            endpoint: endpoint_guess,
                        },
                        None,
                    );
                    tokio::time::sleep(Duration::from_millis(80)).await;
                } else {
                    attempt = attempt.saturating_add(1);
                    let backoff_ms = compute_reconnect_backoff_ms(attempt);
                    let diag = CoreDiagnosticError::new(
                        DiagnosticScope::WebSocket,
                        None,
                        "ERR_WS_DISCONNECTED",
                        endpoint_guess.clone(),
                        "Kết nối WebSocket bị gián đoạn",
                        disconnect_reason.clone(),
                    );
                    Self::transition_state(
                        &connected_flag,
                        &connected_watch_tx,
                        &state_ref,
                        &last_diag_ref,
                        &event_bus,
                        WsConnectionState::Reconnecting {
                            endpoint: endpoint_guess,
                            attempt,
                            backoff_ms,
                            reason: disconnect_reason,
                        },
                        Some(diag),
                    );
                    tokio::select! {
                        _ = tokio::time::sleep(Duration::from_millis(backoff_ms)) => {}
                        _ = wake_backoff_notify.notified() => {
                            attempt = 0;
                        }
                        _ = force_reconnect_notify.notified() => {
                            attempt = 0;
                        }
                    }
                }
            }
        });

        *task_guard = Some(join_handle.abort_handle());
    }

    pub fn stop(&self) {
        if let Ok(mut guard) = self.task_handle.lock()
            && let Some(handle) = guard.take()
        {
            handle.abort();
        }
        if let Ok(mut guard) = self.outbound_tx.lock() {
            *guard = None;
        }
        if let Ok(mut qguard) = self.queued_outbox_ids.lock() {
            qguard.clear();
        }
        let endpoint = self
            .last_endpoint
            .lock()
            .ok()
            .and_then(|g| g.clone())
            .unwrap_or_else(|| "/api/v1/ws/chat".to_string());
        Self::transition_state(
            &self.connected,
            &self.connected_watch_tx,
            &self.state,
            &self.last_diagnostic,
            &self.event_bus,
            WsConnectionState::Disconnected {
                endpoint,
                reason: "Đã ngắt kết nối WebSocket".to_string(),
            },
            None,
        );
    }

    fn current_endpoint_or_default(&self) -> String {
        self.last_endpoint
            .lock()
            .ok()
            .and_then(|g| g.clone())
            .unwrap_or_else(|| "/api/v1/ws/chat".to_string())
    }

    fn build_not_connected_error(&self, raise_ws_diagnostic: bool) -> AppError {
        let endpoint = self.current_endpoint_or_default();
        let existing_diag = self.last_diagnostic.lock().ok().and_then(|g| g.clone());
        let reason = match existing_diag.as_ref() {
            Some(diag) => format!(
                "WebSocket chưa kết nối tại {endpoint}: {} (đang thử kết nối lại)",
                diag.raw_detail
            ),
            None => format!("WebSocket chưa kết nối tại {endpoint}: đang thử kết nối lại"),
        };
        let err = AppError::Network { reason };
        if raise_ws_diagnostic && existing_diag.is_none() {
            self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                DiagnosticScope::WebSocket,
                None,
                "ERR_WS_NOT_CONNECTED",
                endpoint,
                "WebSocket chưa kết nối",
                err.to_string(),
            ));
        }
        err
    }

    fn try_send_outbound(&self, json_text: String) -> Result<(), (String, AppError)> {
        let endpoint = self.current_endpoint_or_default();
        let sender = match self.outbound_tx.lock().ok().and_then(|g| g.clone()) {
            Some(s) => s,
            None => {
                return Err((
                    json_text,
                    AppError::Network {
                        reason: format!("WebSocket outbound chưa sẵn sàng tại {endpoint}"),
                    },
                ));
            }
        };

        sender.try_send(json_text).map_err(|err| {
            let recovered = match err {
                mpsc::error::TrySendError::Full(v) | mpsc::error::TrySendError::Closed(v) => v,
            };
            let app_err = AppError::Network {
                reason: format!("Không thể gửi qua WebSocket tại {endpoint}"),
            };
            (recovered, app_err)
        })
    }

    pub fn send_json(&self, json_text: String) -> Result<(), AppError> {
        if !self.is_connected() {
            return Err(self.build_not_connected_error(true));
        }
        match self.try_send_outbound(json_text) {
            Ok(()) => Ok(()),
            Err((_json, app_err)) => {
                let endpoint = self.current_endpoint_or_default();
                self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                    DiagnosticScope::WebSocket,
                    None,
                    "ERR_WS_SEND_QUEUE",
                    endpoint,
                    "Hàng đợi gửi WebSocket bị đầy hoặc đã đóng",
                    app_err.to_string(),
                ));
                Err(app_err)
            }
        }
    }

    /// Sends a WebSocket JSON frame, waiting briefly (up to `wait_timeout`) when a handshake or
    /// reconnect is already in flight so outgoing chat messages never fail during transient transitions.
    /// Chat frames are persisted in SQLite `pending_ws_outbox` before enqueueing and removed only on server ACK.
    pub async fn send_json_wait(
        &self,
        mut json_text: String,
        wait_timeout: Duration,
    ) -> Result<(), AppError> {
        let deadline = tokio::time::Instant::now() + wait_timeout;
        let mut rx = self.connected_watch_rx.clone();

        let outbox_meta = classify_ws_outbox_message(&json_text);
        if let (Some(cache_db), Some((outbox_id, conv_id, client_msg_id))) =
            (self.local_cache.as_ref(), outbox_meta.as_ref())
        {
            let _ = cache_db.enqueue_ws_outbox(outbox_id, conv_id, client_msg_id, &json_text);
        }

        // Wake sleeping backoff/auth loop once upfront if not actively connected/handshaking.
        if !self.is_connected()
            && matches!(
                self.connection_state(),
                WsConnectionState::Reconnecting { .. } | WsConnectionState::Disconnected { .. }
            )
        {
            self.wake_backoff_notify.notify_one();
        }

        loop {
            // Drain any pending watch notification before observing `is_connected`/`outbound_tx`
            // so a state transition cannot be lost between check and await.
            let _ = rx.borrow_and_update();

            if self.is_connected() {
                let sender_opt = self.outbound_tx.lock().ok().and_then(|g| g.clone());
                if let Some(sender) = sender_opt {
                    let remaining = deadline.saturating_duration_since(tokio::time::Instant::now());
                    if remaining.is_zero() {
                        return Err(self.build_not_connected_error(true));
                    }
                    if let Some((ref outbox_id, _, _)) = outbox_meta
                        && let Ok(mut qguard) = self.queued_outbox_ids.lock()
                    {
                        qguard.insert(outbox_id.clone());
                    }
                    match tokio::time::timeout(remaining, sender.send(json_text)).await {
                        Ok(Ok(())) => return Ok(()),
                        Ok(Err(mpsc::error::SendError(recovered))) => {
                            // Outbound channel closed during reconnect swap; await next state change.
                            if let Some((ref outbox_id, _, _)) = outbox_meta
                                && let Ok(mut qguard) = self.queued_outbox_ids.lock()
                            {
                                qguard.remove(outbox_id);
                            }
                            json_text = recovered;
                        }
                        Err(_) => {
                            if let Some((ref outbox_id, _, _)) = outbox_meta
                                && let Ok(mut qguard) = self.queued_outbox_ids.lock()
                            {
                                qguard.remove(outbox_id);
                            }
                            return Err(self.build_not_connected_error(true));
                        }
                    }
                }
            } else if let WsConnectionState::Disconnected { reason, .. } = self.connection_state() {
                let lower = reason.to_ascii_lowercase();
                if lower.contains("chưa đăng nhập")
                    || lower.contains("hết hạn")
                    || lower.contains("http 403")
                    || lower.contains("device_banned")
                    || lower.contains("err_forbidden")
                    || lower.contains("err_device_mismatch")
                    || lower.contains("err_session_kicked_new_device")
                    || lower.contains("app_version_outdated")
                {
                    if let (Some(cache_db), Some((outbox_id, _, _))) =
                        (self.local_cache.as_ref(), outbox_meta.as_ref())
                    {
                        let _ = cache_db.delete_ws_outbox_item(outbox_id);
                    }
                    return Err(self.build_not_connected_error(true));
                }
            }

            let remaining = deadline.saturating_duration_since(tokio::time::Instant::now());
            if remaining.is_zero() {
                return Err(self.build_not_connected_error(true));
            }

            match tokio::time::timeout(remaining, rx.changed()).await {
                Ok(Ok(())) => continue,
                Ok(Err(_)) | Err(_) => return Err(self.build_not_connected_error(true)),
            }
        }
    }

    fn transition_state(
        connected_flag: &AtomicBool,
        connected_watch_tx: &watch::Sender<bool>,
        state_ref: &RwLock<WsConnectionState>,
        last_diag_ref: &Mutex<Option<CoreDiagnosticError>>,
        event_bus: &CoreEventBus,
        next: WsConnectionState,
        diagnostic: Option<CoreDiagnosticError>,
    ) {
        let is_conn = matches!(next, WsConnectionState::Connected { .. });
        connected_flag.store(is_conn, Ordering::Relaxed);
        let _ = connected_watch_tx.send(is_conn);
        if is_conn {
            if let Ok(mut d_guard) = last_diag_ref.lock() {
                *d_guard = None;
            }
        } else if let Some(ref diag) = diagnostic
            && let Ok(mut d_guard) = last_diag_ref.lock()
        {
            *d_guard = Some(diag.clone());
        }
        if let Ok(mut guard) = state_ref.write() {
            *guard = next.clone();
        }
        event_bus.emit(CoreEvent::WsConnectionChanged { state: next });

        if let Some(diag) = diagnostic {
            event_bus.raise_diagnostic(diag);
        }
    }
}

pub fn format_ws_endpoint(base_url: &str) -> String {
    let path = obfstr!("/api/v1/ws/chat").to_string();
    format_ws_endpoint_with_path(base_url, &path)
}

pub fn format_ws_endpoint_with_path(base_url: &str, path: &str) -> String {
    let trimmed = base_url.trim().trim_end_matches('/');
    if let Some(rest) = trimmed.strip_prefix("https://") {
        format!("wss://{rest}{path}")
    } else if let Some(rest) = trimmed.strip_prefix("http://") {
        format!("ws://{rest}{path}")
    } else {
        format!("{trimmed}{path}")
    }
}

pub fn build_ws_request(
    base_url: &str,
    access_token: &str,
    sign_fn: SignHeadersRef<'_>,
) -> Result<tokio_tungstenite::tungstenite::http::Request<()>, AppError> {
    let path = obfstr!("/api/v1/ws/chat").to_string();
    build_ws_request_with_path(base_url, &path, access_token, sign_fn)
}

pub fn build_ws_request_with_path(
    base_url: &str,
    path: &str,
    access_token: &str,
    sign_fn: SignHeadersRef<'_>,
) -> Result<tokio_tungstenite::tungstenite::http::Request<()>, AppError> {
    let trimmed = base_url.trim().trim_end_matches('/');
    let ws_base = if let Some(rest) = trimmed.strip_prefix("https://") {
        format!("wss://{rest}")
    } else if let Some(rest) = trimmed.strip_prefix("http://") {
        format!("ws://{rest}")
    } else {
        return Err(AppError::InvalidInput {
            reason: "API URL must start with http:// or https://".to_string(),
        });
    };

    let ws_url = format!("{ws_base}{path}");
    let mut request = ws_url
        .into_client_request()
        .map_err(|err| AppError::Network {
            reason: format!("Invalid WebSocket URL: {err}"),
        })?;

    let signed = sign_fn("GET", path, &[])?;
    let headers = request.headers_mut();
    headers.insert(
        AUTHORIZATION,
        HeaderValue::from_str(&format!("Bearer {access_token}")).map_err(|err| {
            AppError::InvalidInput {
                reason: err.to_string(),
            }
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-device-id"),
        HeaderValue::from_str(&signed.device_id).map_err(|err| AppError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-timestamp"),
        HeaderValue::from_str(&signed.timestamp).map_err(|err| AppError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-nonce"),
        HeaderValue::from_str(&signed.nonce).map_err(|err| AppError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-signature"),
        HeaderValue::from_str(&signed.signature).map_err(|err| AppError::InvalidInput {
            reason: err.to_string(),
        })?,
    );

    Ok(request)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reconnect_backoff_scales_exponentially_with_cap_and_jitter() {
        let b1 = compute_reconnect_backoff_ms(1);
        let b2 = compute_reconnect_backoff_ms(2);
        let b3 = compute_reconnect_backoff_ms(3);
        let b4 = compute_reconnect_backoff_ms(4);
        let b10 = compute_reconnect_backoff_ms(10);

        assert!((2_000..=2_450).contains(&b1), "b1={b1}");
        assert!((4_000..=4_450).contains(&b2), "b2={b2}");
        assert!((8_000..=8_450).contains(&b3), "b3={b3}");
        assert!((16_000..=16_450).contains(&b4), "b4={b4}");
        assert!((30_000..=30_450).contains(&b10), "b10={b10}");
    }

    #[test]
    fn inspect_ws_connect_error_extracts_http_status_and_body_detail() {
        let resp = tokio_tungstenite::tungstenite::http::Response::builder()
            .status(401)
            .body(Some(
                br#"{"success":false,"error_code":"ERR_GATE_EXPIRED","message":"Invalid or expired gate token"}"#
                    .to_vec(),
            ))
            .expect("build response");
        let err = WsError::Http(resp);
        let failure = inspect_ws_connect_error(&err, "wss://api.duanlqd.tech/api/v1/ws/chat");

        assert_eq!(failure.http_status, Some(401));
        assert_eq!(failure.error_code, "ERR_GATE_EXPIRED");
        assert!(failure.is_gate_expired);
        assert!(!failure.is_auth_rejection);
        assert!(failure.raw_detail.contains("HTTP 401"));
        assert!(failure.raw_detail.contains("ERR_GATE_EXPIRED"));
        assert!(failure.raw_detail.contains("Invalid or expired gate token"));
    }

    #[test]
    fn build_ws_request_attaches_bearer_and_zero_trust_headers() {
        let sign = |_m: &str, _p: &str, _b: &[u8]| {
            Ok(SignedHeadersDto {
                device_id: "android-dev-1".to_string(),
                timestamp: "1700000000".to_string(),
                nonce: "nonce123".to_string(),
                signature: "sig456".to_string(),
            })
        };
        let req = build_ws_request(
            "https://api.soullink.test/",
            "jwt-abc",
            &sign,
        )
        .expect("build ws request");
        assert_eq!(
            req.uri().to_string(),
            "wss://api.soullink.test/api/v1/ws/chat"
        );
        assert_eq!(
            req.headers()
                .get(AUTHORIZATION)
                .and_then(|v| v.to_str().ok()),
            Some("Bearer jwt-abc")
        );
        assert_eq!(
            req.headers()
                .get("x-device-id")
                .and_then(|v| v.to_str().ok()),
            Some("android-dev-1")
        );

        let fallback_req = build_ws_request_with_path(
            "https://api.soullink.test/",
            "/api/v1/ws",
            "jwt-abc",
            &sign,
        )
        .expect("build legacy fallback ws request");
        assert_eq!(
            fallback_req.uri().to_string(),
            "wss://api.soullink.test/api/v1/ws"
        );
    }

    #[tokio::test]
    async fn ensure_started_keeps_active_connection_and_send_json_wait_succeeds_during_handshake() {
        use std::sync::atomic::AtomicUsize;

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind local ws listener");
        let addr = listener.local_addr().expect("local addr");
        let accept_count = Arc::new(AtomicUsize::new(0));
        let received_frames = Arc::new(Mutex::new(Vec::<String>::new()));

        let accept_count_srv = Arc::clone(&accept_count);
        let received_srv = Arc::clone(&received_frames);
        let server_task = tokio::spawn(async move {
            loop {
                let Ok((tcp, _)) = listener.accept().await else {
                    break;
                };
                accept_count_srv.fetch_add(1, Ordering::SeqCst);
                let received_conn = Arc::clone(&received_srv);
                tokio::spawn(async move {
                    // Simulate realistic TLS/tunnel handshake latency (180ms)
                    tokio::time::sleep(Duration::from_millis(180)).await;
                    if let Ok(mut ws) = tokio_tungstenite::accept_async(tcp).await {
                        while let Some(Ok(frame)) = ws.next().await {
                            if let WsMessage::Text(txt) = frame {
                                if let Ok(mut guard) = received_conn.lock() {
                                    guard.push(txt.to_string());
                                }
                            } else if let WsMessage::Close(_) = frame {
                                break;
                            }
                        }
                    }
                });
            }
        });

        let bus = Arc::new(CoreEventBus::new());
        let client = WsClient::new(Arc::clone(&bus));
        let base_url = format!("http://{addr}");
        let snapshot_auth: SnapshotAuthFn =
            Arc::new(move || (base_url.clone(), Some("jwt-test".to_string()), None, None));
        let sign_fn: SignHeadersFn = Arc::new(|_m, _p, _b| {
            Ok(SignedHeadersDto {
                device_id: "dev-1".to_string(),
                timestamp: "1700000000".to_string(),
                nonce: "0123456789abcdef0123456789abcdef".to_string(),
                signature: "sig".to_string(),
            })
        });
        let on_event: EventDispatchFn = Arc::new(|_ev| {});

        // Start connecting (handshake takes ~180ms)
        client.ensure_started(
            Arc::clone(&snapshot_auth),
            Arc::clone(&sign_fn),
            WsRecoveryHooks::default(),
            Arc::clone(&on_event),
        );
        // Repeated ensure_started calls while Connecting must NOT queue a reconnect
        tokio::time::sleep(Duration::from_millis(30)).await;
        client.ensure_started(
            Arc::clone(&snapshot_auth),
            Arc::clone(&sign_fn),
            WsRecoveryHooks::default(),
            Arc::clone(&on_event),
        );

        // Sending while handshake is still in flight waits cleanly and delivers!
        client
            .send_json_wait(
                r#"{"type":"PING_FRAME_1"}"#.to_string(),
                Duration::from_secs(3),
            )
            .await
            .expect("send_json_wait should succeed once handshake completes");

        // Repeated ensure_started while Connected must NOT tear down the live connection!
        client.ensure_started(
            Arc::clone(&snapshot_auth),
            Arc::clone(&sign_fn),
            WsRecoveryHooks::default(),
            Arc::clone(&on_event),
        );
        tokio::time::sleep(Duration::from_millis(80)).await;
        assert!(client.is_connected(), "client should stay connected");

        client
            .send_json_wait(
                r#"{"type":"PING_FRAME_2"}"#.to_string(),
                Duration::from_secs(1),
            )
            .await
            .expect("second send should also succeed");

        tokio::time::sleep(Duration::from_millis(80)).await;
        assert_eq!(accept_count.load(Ordering::SeqCst), 1);
        let frames = received_frames.lock().expect("lock frames").clone();
        assert_eq!(frames.len(), 2);

        client.stop();
        server_task.abort();
    }

    #[tokio::test]
    async fn concurrent_ensure_started_spawns_single_ws_connection() {
        use std::sync::atomic::AtomicUsize;

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind local listener");
        let addr = listener.local_addr().expect("local addr");
        let accept_count = Arc::new(AtomicUsize::new(0));
        let accept_count_srv = Arc::clone(&accept_count);

        let server_task = tokio::spawn(async move {
            loop {
                let Ok((tcp, _)) = listener.accept().await else {
                    break;
                };
                accept_count_srv.fetch_add(1, Ordering::SeqCst);
                tokio::spawn(async move {
                    if let Ok(mut ws) = tokio_tungstenite::accept_async(tcp).await {
                        while let Some(Ok(frame)) = ws.next().await {
                            if matches!(frame, WsMessage::Close(_)) {
                                break;
                            }
                        }
                    }
                });
            }
        });

        let bus = Arc::new(CoreEventBus::new());
        let client = Arc::new(WsClient::new(bus));
        let base_url = format!("http://{addr}");
        let snapshot_auth: SnapshotAuthFn = Arc::new(move || {
            (
                base_url.clone(),
                Some("jwt-concurrent".to_string()),
                None,
                None,
            )
        });
        let sign_fn: SignHeadersFn = Arc::new(|_m, _p, _b| {
            Ok(SignedHeadersDto {
                device_id: "dev-c".to_string(),
                timestamp: "1700000000".to_string(),
                nonce: "0123456789abcdef0123456789abcdef".to_string(),
                signature: "sig".to_string(),
            })
        });
        let on_event: EventDispatchFn = Arc::new(|_ev| {});

        let mut handles = Vec::new();
        for _ in 0..8 {
            let c = Arc::clone(&client);
            let s = Arc::clone(&snapshot_auth);
            let sf = Arc::clone(&sign_fn);
            let oe = Arc::clone(&on_event);
            handles.push(std::thread::spawn(move || {
                c.ensure_started(s, sf, WsRecoveryHooks::default(), oe);
            }));
        }
        for h in handles {
            h.join().expect("thread join");
        }

        tokio::time::timeout(Duration::from_secs(3), async {
            while !client.is_connected() {
                tokio::time::sleep(Duration::from_millis(20)).await;
            }
        })
        .await
        .expect("client connected");
        tokio::time::sleep(Duration::from_millis(80)).await;

        assert_eq!(accept_count.load(Ordering::SeqCst), 1);

        client.stop();
        server_task.abort();
    }

    #[tokio::test]
    async fn send_json_wait_waits_for_channel_drain_without_spinning_when_full() {
        let bus = Arc::new(CoreEventBus::new());
        let client = Arc::new(WsClient::new(bus));
        let (tx, mut rx) = mpsc::channel::<String>(1);
        tx.try_send("pre-filled".to_string())
            .expect("fill channel to capacity 1");
        if let Ok(mut guard) = client.outbound_tx.lock() {
            *guard = Some(tx);
        }
        client.connected.store(true, Ordering::Relaxed);
        let _ = client.connected_watch_tx.send(true);

        let drain_task = tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(60)).await;
            let first = rx.recv().await.expect("first item");
            assert_eq!(first, "pre-filled");
            let second = rx.recv().await.expect("second item");
            assert_eq!(second, r#"{"type":"ASYNC_DRAINED"}"#);
        });

        client
            .send_json_wait(
                r#"{"type":"ASYNC_DRAINED"}"#.to_string(),
                Duration::from_secs(2),
            )
            .await
            .expect("send_json_wait should resume cleanly when channel drains");
        drain_task.await.expect("drain task");
    }

    #[tokio::test]
    async fn ws_stops_retrying_on_unrecoverable_403_and_device_banned() {
        use std::sync::atomic::AtomicUsize;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        async fn run_403_case(body_json: &'static str, expect_device_banned_event: bool) {
            let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
                .await
                .expect("bind 403 listener");
            let addr = listener.local_addr().expect("addr");
            let hits = Arc::new(AtomicUsize::new(0));
            let hits_srv = Arc::clone(&hits);

            let srv = tokio::spawn(async move {
                while let Ok((mut sock, _)) = listener.accept().await {
                    hits_srv.fetch_add(1, Ordering::SeqCst);
                    let mut buf = [0u8; 1024];
                    let _ = sock.read(&mut buf).await;
                    let resp = format!(
                        "HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        body_json.len(),
                        body_json
                    );
                    let _ = sock.write_all(resp.as_bytes()).await;
                    let _ = sock.shutdown().await;
                }
            });

            struct EventCap {
                banned: Arc<AtomicBool>,
            }
            impl crate::events::CoreEventListener for EventCap {
                fn on_core_event(&self, event: CoreEvent) {
                    if matches!(event, CoreEvent::DeviceBanned { .. }) {
                        self.banned.store(true, Ordering::SeqCst);
                    }
                }
            }

            let bus = Arc::new(CoreEventBus::new());
            let banned_flag = Arc::new(AtomicBool::new(false));
            let lid = bus.register_listener(Box::new(EventCap {
                banned: Arc::clone(&banned_flag),
            }));
            let client = WsClient::new(Arc::clone(&bus));
            let base_url = format!("http://{addr}");
            let snapshot_auth: SnapshotAuthFn =
                Arc::new(move || (base_url.clone(), Some("jwt-403".to_string()), None, None));
            let sign_fn: SignHeadersFn = Arc::new(|_m, _p, _b| {
                Ok(SignedHeadersDto {
                    device_id: "dev-403".to_string(),
                    timestamp: "1700000000".to_string(),
                    nonce: "0123456789abcdef0123456789abcdef".to_string(),
                    signature: "sig".to_string(),
                })
            });

            client.ensure_started(
                snapshot_auth,
                sign_fn,
                WsRecoveryHooks::default(),
                Arc::new(|_| {}),
            );

            // Wait until the worker terminates its loop on 403 (must NOT retry indefinitely)
            tokio::time::timeout(Duration::from_secs(3), async {
                loop {
                    let done = client
                        .task_handle
                        .lock()
                        .ok()
                        .and_then(|g| g.as_ref().map(|h| h.is_finished()))
                        .unwrap_or(false);
                    if done {
                        break;
                    }
                    tokio::time::sleep(Duration::from_millis(20)).await;
                }
            })
            .await
            .expect("WS task must stop on unrecoverable 403");

            tokio::time::sleep(Duration::from_millis(120)).await;
            assert_eq!(hits.load(Ordering::SeqCst), 1, "must stop after first 403");
            assert!(matches!(
                client.connection_state(),
                WsConnectionState::Disconnected { .. }
            ));
            bus.flush();
            assert_eq!(
                banned_flag.load(Ordering::SeqCst),
                expect_device_banned_event
            );

            bus.unregister_listener(lid);
            client.stop();
            srv.abort();
        }

        run_403_case(
            r#"{"success":false,"error_code":"ERR_FORBIDDEN","message":"Access denied"}"#,
            false,
        )
        .await;
        run_403_case(
            r#"{"success":false,"error_code":"DEVICE_BANNED","message":"Thiết bị bị khóa"}"#,
            true,
        )
        .await;
    }

    #[tokio::test]
    async fn pending_ws_outbox_persists_resends_on_reconnect_and_clears_on_ack() {
        use std::sync::atomic::AtomicUsize;

        let temp_dir = std::env::temp_dir().join(format!("sl_ws_outbox_{}", uuid::Uuid::new_v4()));
        let db = LocalCacheDb::open(&temp_dir).expect("open db");

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind outbox listener");
        let addr = listener.local_addr().expect("addr");
        let conn_idx = Arc::new(AtomicUsize::new(0));
        let received_payloads = Arc::new(Mutex::new(Vec::<String>::new()));

        let conn_idx_srv = Arc::clone(&conn_idx);
        let received_srv = Arc::clone(&received_payloads);
        let my_id = uuid::Uuid::new_v4();
        let peer_id = uuid::Uuid::new_v4();
        let srv = tokio::spawn(async move {
            loop {
                let Ok((tcp, _)) = listener.accept().await else {
                    break;
                };
                let idx = conn_idx_srv.fetch_add(1, Ordering::SeqCst);
                let rec = Arc::clone(&received_srv);
                tokio::spawn(async move {
                    if let Ok(mut ws) = tokio_tungstenite::accept_async(tcp).await {
                        while let Some(Ok(frame)) = ws.next().await {
                            if let WsMessage::Text(txt) = frame {
                                if let Ok(mut g) = rec.lock() {
                                    g.push(txt.to_string());
                                }
                                if idx == 0 {
                                    // First connection drops immediately BEFORE sending server ACK!
                                    let _ = ws.close(None).await;
                                    break;
                                }
                                // Second connection sends authoritative WsEvent::NewMessage ACK with matching nonce
                                if let Ok(WsClientMessage::SendMessage {
                                    to_user_id,
                                    msg_type,
                                    ciphertext,
                                    nonce,
                                    ..
                                }) = serde_json::from_str::<WsClientMessage>(&txt)
                                {
                                    let ack_ev = WsEvent::NewMessage {
                                        id: uuid::Uuid::new_v4(),
                                        sender_id: my_id,
                                        receiver_id: to_user_id,
                                        msg_type,
                                        packet: shared_types::EncryptedPacket {
                                            ciphertext,
                                            nonce,
                                            sender_public_key: None,
                                            algorithm: shared_types::EncryptionAlgorithm::ChaCha20Poly1305,
                                        },
                                        file_url: None,
                                        file_name: None,
                                        file_size: None,
                                        mime_type: None,
                                        created_at: chrono::Utc::now(),
                                    };
                                    if let Ok(encoded) = serde_json::to_string(&ack_ev) {
                                        let _ = ws.send(WsMessage::Text(encoded.into())).await;
                                    }
                                }
                            } else if matches!(frame, WsMessage::Close(_)) {
                                break;
                            }
                        }
                    }
                });
            }
        });

        let bus = Arc::new(CoreEventBus::new());
        let client = WsClient::new_with_tls_and_cache(Arc::clone(&bus), None, Some(db.clone()));
        let base_url = format!("http://{addr}");
        let snapshot_auth: SnapshotAuthFn =
            Arc::new(move || (base_url.clone(), Some("jwt-outbox".to_string()), None, None));
        let sign_fn: SignHeadersFn = Arc::new(|_m, _p, _b| {
            Ok(SignedHeadersDto {
                device_id: "dev-outbox".to_string(),
                timestamp: "1700000000".to_string(),
                nonce: "0123456789abcdef0123456789abcdef".to_string(),
                signature: "sig".to_string(),
            })
        });
        client.ensure_started(
            snapshot_auth,
            sign_fn,
            WsRecoveryHooks::default(),
            Arc::new(|_| {}),
        );

        tokio::time::timeout(Duration::from_secs(3), async {
            while !client.is_connected() {
                tokio::time::sleep(Duration::from_millis(15)).await;
            }
        })
        .await
        .expect("connected");

        let chat_frame = serde_json::to_string(&WsClientMessage::SendMessage {
            to_user_id: peer_id,
            msg_type: shared_types::MessageType::Text,
            ciphertext: "Y2lwaGVy".to_string(),
            nonce: "bm9uY2Utb3V0Ym94".to_string(),
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        })
        .expect("serialize SendMessage");

        client
            .send_json_wait(chat_frame, Duration::from_secs(2))
            .await
            .expect("enqueue outbox");

        // Wait for reconnect + ACK clearance
        tokio::time::timeout(Duration::from_secs(6), async {
            loop {
                if db
                    .list_pending_ws_outbox(OUTBOX_MAX_RETRY_COUNT)
                    .map(|v| v.is_empty())
                    .unwrap_or(false)
                    && conn_idx.load(Ordering::SeqCst) >= 2
                {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
        })
        .await
        .expect("outbox resent on reconnect and cleared on ACK");

        assert!(received_payloads.lock().expect("rec").len() >= 2);
        client.stop();
        srv.abort();
        let _ = std::fs::remove_dir_all(temp_dir);
    }
}
