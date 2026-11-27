pub mod call_machine;
pub mod event_pipeline;
pub mod ws_client;

use std::sync::Arc;

use shared_types::WsClientMessage;

use crate::{
    domain::{chat::ChatDomainService, state_store::FeedStateStore},
    error::AppError,
    events::{CoreEventBus, WsConnectionState},
    network::client::CoreHttpContext,
    realtime::{
        call_machine::CallStateMachine,
        event_pipeline::{EventPipelineDeps, process_ws_event, serialize_ws_client_message},
        ws_client::{
        EventDispatchFn, InvalidateSessionFn, RefreshAuthFn, RefreshGateFn, SignHeadersFn,
        SnapshotAuthFn, SyncClockFn, WsClient, WsRecoveryHooks,
    },
    },
    storage::LocalCacheDb,
};

/// Unified Realtime Coordinator owning the WebSocket State Machine, Call State Machine,
/// and direct Rust event pipeline (zero Kotlin polling loop).
pub struct RealtimeCoordinator {
    ws_client: Arc<WsClient>,
    call_machine: Arc<CallStateMachine>,
    pipeline_deps: Arc<EventPipelineDeps>,
}

impl RealtimeCoordinator {
    pub fn new(
        chat_service: Arc<ChatDomainService>,
        feed_store: Arc<FeedStateStore>,
        http_ctx: Arc<CoreHttpContext>,
        local_cache: LocalCacheDb,
        event_bus: Arc<CoreEventBus>,
    ) -> Self {
        let ws_client = Arc::new(WsClient::new(Arc::clone(&event_bus)));
        let call_machine = Arc::new(CallStateMachine::new());
        let pipeline_deps = Arc::new(EventPipelineDeps {
            chat_service,
            feed_store,
            call_machine: Arc::clone(&call_machine),
            ws_client: Arc::clone(&ws_client),
            http_ctx,
            local_cache,
            event_bus,
        });
        Self {
            ws_client,
            call_machine,
            pipeline_deps,
        }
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
            let access_key = http_ctx_auth.current_access_key();
            let gate_token = http_ctx_auth.current_gate_token();
            (url, token, access_key, gate_token)
        });

        let http_ctx_sign = Arc::clone(&self.pipeline_deps.http_ctx);
        let sign_fn: SignHeadersFn =
            Arc::new(move |method, path, body| http_ctx_sign.sign_zero_trust_bytes(method, path, body));

        let http_ctx_refresh = Arc::clone(&self.pipeline_deps.http_ctx);
        let refresh_auth: RefreshAuthFn = Arc::new(move |stale_token| {
            let ctx = Arc::clone(&http_ctx_refresh);
            Box::pin(async move { ctx.try_refresh_access_token(stale_token.as_deref()).await })
        });

        let http_ctx_gate = Arc::clone(&self.pipeline_deps.http_ctx);
        let refresh_gate: RefreshGateFn = Arc::new(move || {
            let ctx = Arc::clone(&http_ctx_gate);
            Box::pin(async move { ctx.try_refresh_gate_token().await })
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
        let invalidate_kicked_session: InvalidateSessionFn = Arc::new(move |reason| {
            http_ctx_kicked.handle_session_kicked_new_device(reason, None, None);
        });

        let deps = Arc::clone(&self.pipeline_deps);
        let on_event: EventDispatchFn = Arc::new(move |ev| {
            let task_deps = Arc::clone(&deps);
            if let Ok(rt) = crate::runtime::core_runtime() {
                rt.spawn(async move {
                    process_ws_event(task_deps, ev).await;
                });
            }
        });

        self.ws_client.ensure_started(
            snapshot_auth,
            sign_fn,
            WsRecoveryHooks {
                refresh_auth: Some(refresh_auth),
                refresh_gate: Some(refresh_gate),
                sync_clock: Some(sync_clock),
                invalidate_session: Some(invalidate_session),
                invalidate_kicked_session: Some(invalidate_kicked_session),
                app_version_code: Some(Arc::clone(&self.pipeline_deps.http_ctx.app_version_code)),
            },
            on_event,
        );
    }

    pub fn disconnect(&self) {
        self.ws_client.stop();
        self.call_machine.reset();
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
    /// waiting briefly for an in-flight WebSocket reconnect instead of dropping immediately.
    pub fn send_call_signal_message(&self, msg: &WsClientMessage) -> Result<(), AppError> {
        let json = serialize_ws_client_message(msg)?;
        if self.ws_client.is_connected() || tokio::runtime::Handle::try_current().is_ok() {
            return self.ws_client.send_json(json);
        }
        let rt = crate::runtime::core_runtime()?;
        rt.block_on(
            self.ws_client
                .send_json_wait(json, std::time::Duration::from_secs(10)),
        )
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
