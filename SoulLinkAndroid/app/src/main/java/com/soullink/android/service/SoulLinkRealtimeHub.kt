package com.soullink.android.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.soullink.android.BuildConfig
import com.soullink.android.call.CallSignalingClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.soullink_core.CoreEvent
import uniffi.soullink_core.CoreEventListener
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.WsConnectionState
import java.util.concurrent.atomic.AtomicBoolean

sealed interface AuthState {
    data object Authenticated : AuthState
    data class Unauthenticated(val reason: String? = null) : AuthState
    data class GateRequired(val reason: String? = null) : AuthState
}

data class ForceUpdateState(
    val minSupportedVersionCode: Int,
    val latestVersionCode: Int,
    val updateUrl: String,
    val message: String,
)

/**
 * Trung tâm điều phối sự kiện thời gian thực cấp tiến trình (Process-wide) theo mô hình Push (UniFFI CoreEventListener).
 * - Không còn vòng lặp polling `pollRealtimeEvent()`; toàn bộ WebSocket State Machine, Auto-Reconnect,
 *   giải mã E2EE, lưu SQLite WAL và WebRTC Signaling busy-check chạy khép kín trong Rust Core (`realtime/`).
 * - Khi ứng dụng đang ở nền hoặc tắt màn hình (`!isProcessStarted`), bắn ngay Heads-up Notification (`IMPORTANCE_HIGH`).
 * - Chuyển tiếp ngay tín hiệu cuộc gọi `CoreEvent.CallSignalingReceived` sang [CallSignalingClient].
 */
object SoulLinkRealtimeHub {

    private val hubScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _coreEvents = MutableSharedFlow<CoreEvent>(extraBufferCapacity = 128)
    val coreEvents: SharedFlow<CoreEvent> = _coreEvents.asSharedFlow()

    private val _authStateEvents = MutableSharedFlow<AuthState>(
        replay = 1,
        extraBufferCapacity = 16,
    )
    val authStateEvents: SharedFlow<AuthState> = _authStateEvents.asSharedFlow()

    private val _wsState = MutableStateFlow<WsConnectionState>(
        WsConnectionState.Disconnected(endpoint = "/api/v1/ws/chat", reason = ""),
    )
    val wsState: StateFlow<WsConnectionState> = _wsState.asStateFlow()

    private val _forceUpdateState = MutableStateFlow<ForceUpdateState?>(null)
    val forceUpdateState: StateFlow<ForceUpdateState?> = _forceUpdateState.asStateFlow()

    private val _deviceBannedReason = MutableStateFlow<String?>(null)
    val deviceBannedReason: StateFlow<String?> = _deviceBannedReason.asStateFlow()

    data class SessionKickedNotice(
        val reason: String,
        val newDeviceModel: String? = null,
        val kickedAtIso: String? = null,
    )

    private val _sessionKickedNotice = MutableStateFlow<SessionKickedNotice?>(null)
    val sessionKickedNotice: StateFlow<SessionKickedNotice?> = _sessionKickedNotice.asStateFlow()

    fun clearSessionKickedNotice() {
        _sessionKickedNotice.value = null
    }

    private val processObserverRegistered = AtomicBoolean(false)
    private val isProcessStarted = AtomicBoolean(false)
    private val listenerRegistered = AtomicBoolean(false)
    private val networkCallbackRegistered = AtomicBoolean(false)
    private val unauthenticatedEmitted = AtomicBoolean(false)

    @Volatile
    private var pendingLogoutJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var lastAuthenticatedAtMs: Long = 0L

    @Volatile
    private var listenerId: ULong? = null

    @Volatile
    private var activeNetworkHandle: Long? = null

    /**
     * Phải được gọi trên luồng Main (ví dụ trong `SoulLinkApplication.onCreate`).
     */
    fun registerProcessLifecycleObserver() {
        if (!processObserverRegistered.compareAndSet(false, true)) return
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        isProcessStarted.set(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> isProcessStarted.set(true)
                    Lifecycle.Event.ON_STOP -> isProcessStarted.set(false)
                    else -> Unit
                }
            },
        )
    }

    fun isAppInForegroundNow(): Boolean = isProcessStarted.get()

    fun checkAppVersionPolicy(context: Context) {
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        hubScope.launch {
            runCatching { engine.fetchAppVersionPolicy() }
                .onSuccess { policy ->
                    if (BuildConfig.VERSION_CODE < policy.minSupportedVersionCode) {
                        _forceUpdateState.value = ForceUpdateState(
                            minSupportedVersionCode = policy.minSupportedVersionCode,
                            latestVersionCode = policy.latestVersionCode,
                            updateUrl = policy.updateUrl,
                            message = policy.forceUpdateMessage,
                        )
                    }
                }
        }
    }

    fun ensureStarted(context: Context) {
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        CallSignalingClient.registerEngine(engine, appContext)

        if (listenerRegistered.compareAndSet(false, true)) {
            _wsState.value = runCatching { engine.getWsConnectionState() }
                .getOrElse { WsConnectionState.Disconnected(endpoint = "/api/v1/ws/chat", reason = "") }

            listenerId = runCatching {
                engine.registerEventListener(
                    object : CoreEventListener {
                        override fun onCoreEvent(event: CoreEvent) {
                            when (event) {
                                is CoreEvent.WsConnectionChanged -> {
                                    _wsState.value = event.state
                                    when (val st = event.state) {
                                        is WsConnectionState.Connected ->
                                            Log.i("SoulLinkWS", "Connected to ${st.endpoint}")
                                        is WsConnectionState.Connecting ->
                                            Log.d("SoulLinkWS", "Connecting to ${st.endpoint}")
                                        is WsConnectionState.Reconnecting ->
                                            Log.w("SoulLinkWS", "Reconnecting (${st.attempt}, ${st.backoffMs}ms) ${st.endpoint}: ${st.reason}")
                                        is WsConnectionState.Disconnected ->
                                            Log.w("SoulLinkWS", "Disconnected ${st.endpoint}: ${st.reason}")
                                    }
                                }
                                is CoreEvent.DiagnosticErrorRaised -> {
                                    if (event.error.scope == uniffi.soullink_core.DiagnosticScope.WEB_SOCKET) {
                                        Log.w(
                                            "SoulLinkWS",
                                            "WS Diagnostic [${event.error.errorCode}] status=${event.error.httpStatus} at ${event.error.endpointUrl}: ${event.error.rawDetail}",
                                        )
                                    }
                                }
                                is CoreEvent.CallSignalingReceived -> {
                                    CallSignalingClient.handleCoreCallSignal(
                                        context = appContext,
                                        engine = engine,
                                        signal = event.signal,
                                        autoBusySent = event.autoBusySent,
                                    )
                                }
                                is CoreEvent.DirectMessageReceived,
                                is CoreEvent.GroupMessageReceived,
                                is CoreEvent.NotificationReceived,
                                is CoreEvent.CoupleLifecycleNotified,
                                -> {
                                    if (!isProcessStarted.get()) {
                                        hubScope.launch {
                                            SoulLinkNotificationHelper.handleBackgroundCoreEvent(
                                                context = appContext,
                                                engine = engine,
                                                event = event,
                                            )
                                        }
                                    }
                                }
                                is CoreEvent.SessionExpired -> {
                                    notifySessionExpired(appContext, event.reason)
                                }
                                is CoreEvent.SessionKickedNewDevice -> {
                                    notifySessionKickedNewDevice(
                                        context = appContext,
                                        reason = event.reason,
                                        newDeviceModel = event.newDeviceModel,
                                        kickedAtIso = event.kickedAt,
                                    )
                                }
                                is CoreEvent.GateRequired -> {
                                    notifyGateRequired(appContext, event.reason)
                                }
                                is CoreEvent.AppVersionOutdated -> {
                                    _forceUpdateState.value = ForceUpdateState(
                                        minSupportedVersionCode = event.minSupportedVersionCode,
                                        latestVersionCode = event.latestVersionCode,
                                        updateUrl = event.updateUrl,
                                        message = event.message,
                                    )
                                }
                                is CoreEvent.DeviceBanned -> {
                                    _deviceBannedReason.value = event.reason
                                    hubScope.launch {
                                        runCatching { engine.logout() }
                                        SoulLinkSyncService.stop(appContext)
                                    }
                                }
                                else -> Unit
                            }
                            _coreEvents.tryEmit(event)
                        }
                    },
                )
            }.getOrNull()
        }

        registerNetworkCallbackIfNeeded(appContext, engine)

        hubScope.launch {
            val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
            if (stage == "MAIN") {
                unauthenticatedEmitted.set(false)
                runCatching { engine.connectRealtimeWs() }
            }
        }
    }

    private fun registerNetworkCallbackIfNeeded(appContext: Context, engine: SoulLinkEngine) {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var lastTransportSignature: String? = null

            private fun handleNetworkTransition(network: Network, onLostOrSwitch: Boolean) {
                val caps = cm.getNetworkCapabilities(network)
                val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                if (!hasInternet) return
                val signature = buildString {
                    append(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                    append(':')
                    append(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                    append(':')
                    append(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                }
                val handle = runCatching { network.networkHandle }.getOrNull()
                val isInitialCallback = activeNetworkHandle == null && lastTransportSignature == null
                val switched = (handle != null && activeNetworkHandle != null && activeNetworkHandle != handle) ||
                    (lastTransportSignature != null && lastTransportSignature != signature)
                activeNetworkHandle = handle ?: activeNetworkHandle
                lastTransportSignature = signature
                if (isInitialCallback) {
                    hubScope.launch {
                        val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
                        if (stage == "MAIN") {
                            runCatching { engine.connectRealtimeWs() }
                        }
                    }
                    return
                }
                val needsReconnect = switched || (onLostOrSwitch && !engine.isRealtimeWsConnected())
                if (!needsReconnect) return
                hubScope.launch {
                    val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
                    if (stage == "MAIN") {
                        if (switched) {
                            runCatching { engine.notifyNetworkChanged() }
                        } else {
                            runCatching { engine.connectRealtimeWs() }
                        }
                    }
                }
            }

            override fun onAvailable(network: Network) {
                handleNetworkTransition(network, onLostOrSwitch = true)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                handleNetworkTransition(network, onLostOrSwitch = false)
            }

            override fun onLost(network: Network) {
                val active = runCatching { cm.activeNetwork }.getOrNull()
                val activeCaps = active?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
                val hasValidated = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                    activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (active != null && hasValidated) {
                    handleNetworkTransition(active, onLostOrSwitch = true)
                } else {
                    activeNetworkHandle = null
                    lastTransportSignature = null
                    _wsState.value = WsConnectionState.Disconnected(
                        endpoint = "/api/v1/ws/chat",
                        reason = "Mất kết nối mạng",
                    )
                }
            }

            override fun onUnavailable() {
                activeNetworkHandle = null
                lastTransportSignature = null
                _wsState.value = WsConnectionState.Disconnected(
                    endpoint = "/api/v1/ws/chat",
                    reason = "Mất kết nối mạng",
                )
            }
        }
        val registered = runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
        if (!registered) {
            networkCallbackRegistered.set(false)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun notifyAuthenticated() {
        lastAuthenticatedAtMs = android.os.SystemClock.elapsedRealtime()
        pendingLogoutJob?.cancel()
        pendingLogoutJob = null
        unauthenticatedEmitted.set(false)
        _authStateEvents.resetReplayCache()
        _authStateEvents.tryEmit(AuthState.Authenticated)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun notifySessionExpired(context: Context, reason: String? = null) {
        val lastAuth = lastAuthenticatedAtMs
        if (lastAuth > 0L && (android.os.SystemClock.elapsedRealtime() - lastAuth) < 5_000L) {
            return
        }
        if (!unauthenticatedEmitted.compareAndSet(false, true)) {
            return
        }
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        pendingLogoutJob?.cancel()
        pendingLogoutJob = hubScope.launch {
            runCatching { engine.logout() }
            runCatching { engine.disconnectRealtimeWs() }
            SoulLinkSyncService.stop(appContext)
            _wsState.value = WsConnectionState.Disconnected(
                endpoint = "/api/v1/ws/chat",
                reason = "Phiên đăng nhập đã hết hạn",
            )
            if (isActive) {
                _authStateEvents.resetReplayCache()
                _authStateEvents.tryEmit(AuthState.Unauthenticated(reason = reason))
            }
        }
    }

    /**
     * Bị đăng xuất ngay lập tức do tài khoản vừa được đăng nhập trên thiết bị khác.
     * Tách biệt hoàn toàn với `notifySessionExpired`: bỏ qua grace window 5s, ngắt WS,
     * xóa session hiện tại (giữ nguyên danh sách tối đa 3 tài khoản đã lưu trên máy),
     * và phát trạng thái hiển thị hộp thoại thông báo cho người dùng.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun notifySessionKickedNewDevice(
        context: Context,
        reason: String,
        newDeviceModel: String? = null,
        kickedAtIso: String? = null,
    ) {
        val cleanReason = reason.trim().ifBlank {
            "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
        }
        _sessionKickedNotice.value = SessionKickedNotice(
            reason = cleanReason,
            newDeviceModel = newDeviceModel?.trim()?.takeIf { it.isNotEmpty() },
            kickedAtIso = kickedAtIso?.trim()?.takeIf { it.isNotEmpty() },
        )
        unauthenticatedEmitted.set(true)
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        pendingLogoutJob?.cancel()
        pendingLogoutJob = hubScope.launch {
            runCatching { engine.logout() }
            runCatching { engine.disconnectRealtimeWs() }
            SoulLinkSyncService.stop(appContext)
            _wsState.value = WsConnectionState.Disconnected(
                endpoint = "/api/v1/ws/chat",
                reason = cleanReason,
            )
            if (isActive) {
                _authStateEvents.resetReplayCache()
                _authStateEvents.tryEmit(AuthState.Unauthenticated(reason = cleanReason))
            }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun notifyGateRequired(context: Context, reason: String? = null) {
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        pendingLogoutJob?.cancel()
        pendingLogoutJob = hubScope.launch {
            runCatching { engine.clearGateSession() }
            SoulLinkSyncService.stop(appContext)
            _wsState.value = WsConnectionState.Disconnected(
                endpoint = "/api/v1/ws/chat",
                reason = "Cần xác thực lại Developer Gate",
            )
        }
        _authStateEvents.resetReplayCache()
        _authStateEvents.tryEmit(AuthState.GateRequired(reason = reason))
    }

    fun stopOnLogout(context: Context) {
        val appContext = context.applicationContext
        val engine = SoulLinkEngineProvider.get(appContext)
        hubScope.launch {
            runCatching { engine.disconnectRealtimeWs() }
            _wsState.value = WsConnectionState.Disconnected(
                endpoint = "/api/v1/ws/chat",
                reason = "Đã đăng xuất",
            )
        }
    }
}
