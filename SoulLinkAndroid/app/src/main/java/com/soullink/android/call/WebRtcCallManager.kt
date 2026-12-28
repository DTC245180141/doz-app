package com.soullink.android.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class WebRtcConnectionStage {
    IDLE,
    RINGING_OUTGOING,
    RINGING_INCOMING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ENDED,
}

data class WebRtcCallUiState(
    val callId: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val peerAvatar: String? = null,
    val isVideoCall: Boolean = false,
    val isIncoming: Boolean = false,
    val stage: WebRtcConnectionStage = WebRtcConnectionStage.IDLE,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val eglContext: EglBase.Context? = null,
    val localVideoTrack: VideoTrack? = null,
    val remoteVideoTrack: VideoTrack? = null,
    val connectedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val diagnosticError: AppDiagnosticError? = null,
)

/**
 * Bộ quản lý định tuyến âm thanh cuộc gọi chuẩn Android 13+ (`minSdk = 33`) & âm báo trạng thái:
 * - Yêu cầu `AUDIOFOCUS_GAIN_TRANSIENT` và chuyển `AudioManager.MODE_IN_COMMUNICATION`.
 * - Định tuyến qua `AudioManager.setCommunicationDevice(...)` (`TYPE_BUILTIN_SPEAKER` / `TYPE_BUILTIN_EARPIECE`).
 * - Phát tiếng chờ (*bíp... bíp...*), tiếng xác nhận bắt máy (*bíp*) và tiếng ngắt máy (*bíp-bíp*) qua `ToneGenerator`.
 */
object CallAudioManager {
    private const val TAG = "CallAudioManager"
    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val toneLock = Any()

    private var activeFocusRequest: AudioFocusRequest? = null
    private var toneGenerator: ToneGenerator? = null
    private var waitingToneJob: Job? = null
    private var connectedBeepCallId: String? = null
    private var endToneCallId: String? = null

    fun startCallAudio(context: Context, speakerOn: Boolean) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (activeFocusRequest == null) {
                val focusAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(focusAttrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { }
                    .build()
                am.requestAudioFocus(req)
                activeFocusRequest = req
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerphoneOn(appContext, speakerOn)
        }.onFailure { err ->
            Log.w(TAG, "startCallAudio failed: ${err.message}")
        }
    }

    fun setSpeakerphoneOn(context: Context, speakerOn: Boolean) {
        val am = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val devices = am.availableCommunicationDevices
            val preferred = if (speakerOn) {
                devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            } else {
                devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                } ?: devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                } ?: devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
            }
            if (preferred != null) {
                am.setCommunicationDevice(preferred)
            } else {
                am.clearCommunicationDevice()
            }
        }.onFailure { err ->
            Log.w(TAG, "setSpeakerphoneOn($speakerOn) failed: ${err.message}")
        }
    }

    fun stopCallAudio(context: Context) {
        stopWaitingTone()
        val am = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
            activeFocusRequest?.let { req ->
                am.abandonAudioFocusRequest(req)
            }
            activeFocusRequest = null
        }.onFailure { err ->
            Log.w(TAG, "stopCallAudio failed: ${err.message}")
        }
    }

    private fun ensureToneGeneratorLocked(): ToneGenerator? {
        if (toneGenerator == null) {
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75)
            }.onFailure { err ->
                Log.w(TAG, "Unable to create ToneGenerator: ${err.message}")
            }.getOrNull()
        }
        return toneGenerator
    }

    fun startWaitingTone(callId: String) {
        if (callId.isBlank()) return
        synchronized(toneLock) {
            if (connectedBeepCallId == callId || endToneCallId == callId) return
            waitingToneJob?.cancel()
            waitingToneJob = audioScope.launch {
                while (isActive) {
                    synchronized(toneLock) {
                        ensureToneGeneratorLocked()?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1000)
                    }
                    delay(1050L)
                    synchronized(toneLock) {
                        runCatching { toneGenerator?.stopTone() }
                    }
                    delay(2150L)
                }
            }
        }
    }

    fun stopWaitingTone() {
        synchronized(toneLock) {
            waitingToneJob?.cancel()
            waitingToneJob = null
            runCatching { toneGenerator?.stopTone() }
        }
    }

    fun playConnectedBeep(callId: String) {
        if (callId.isBlank()) return
        synchronized(toneLock) {
            waitingToneJob?.cancel()
            waitingToneJob = null
            if (connectedBeepCallId == callId) return
            connectedBeepCallId = callId
            runCatching {
                ensureToneGeneratorLocked()?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            }
        }
    }

    fun playEndCallTone(callId: String) {
        synchronized(toneLock) {
            waitingToneJob?.cancel()
            waitingToneJob = null
            val key = callId.ifBlank { "last_call" }
            if (endToneCallId == key) return
            endToneCallId = key
            runCatching {
                ensureToneGeneratorLocked()?.startTone(ToneGenerator.TONE_PROP_PROMPT, 300)
            }
        }
    }

    fun resetCallToneSession(callId: String) {
        synchronized(toneLock) {
            waitingToneJob?.cancel()
            waitingToneJob = null
            if (connectedBeepCallId == callId) connectedBeepCallId = null
            if (endToneCallId == callId) endToneCallId = null
        }
    }

    fun releaseToneGenerator() {
        synchronized(toneLock) {
            waitingToneJob?.cancel()
            waitingToneJob = null
            runCatching { toneGenerator?.stopTone() }
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
    }
}

/**
 * Bộ quản lý WebRTC PeerConnection & Media Stream chuyên dụng cho SoulLink:
 * - Lấy cấu hình STUN + TURN từ `/api/v1/calls/ice-servers` (fallback STUN Google + OpenRelay TURN)
 * - Chạy toàn bộ khởi tạo PeerConnection / SDP / ICE / Camera Capture trên single-thread executor
 *   (tuyệt đối không chặn Main UI Thread 60/120fps)
 * - Hàng đợi `pendingIceCandidates` theo từng `callId` để không rơi ICE Candidate đến sớm trước `setRemoteDescription`
 * - Tối ưu tài nguyên cho Snapdragon 855 / RAM <= 150MB (video capture 960x540 @ 24fps, giải phóng sạch khi kết thúc).
 */
object WebRtcCallManager {
    private const val TAG = "WebRtcCallManager"
    private const val STUN_SERVER_PRIMARY = "stun:stun.l.google.com:19302"
    private const val STUN_SERVER_SECONDARY = "stun:stun1.l.google.com:19302"
    private const val STUN_SERVER_TERTIARY = "stun:stun2.l.google.com:19302"
    private const val STUN_SERVER_CLOUDFLARE = "stun:stun.cloudflare.com:3478"
    private const val ICE_CACHE_TTL_MS = 10L * 60L * 1000L
    private const val ICE_FETCH_TIMEOUT_MS = 8000L
    private const val ICE_FAILURE_GRACE_MS = 10_000L
    private const val CAPTURE_WIDTH = 960
    private const val CAPTURE_HEIGHT = 540
    private const val CAPTURE_FPS = 24

    private val rtcExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "meyin-webrtc").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val iceLock = Any()
    private val sinkLock = Any()
    private const val SIGNAL_TYPE_ICE_RESTART = "call_ice_restart"

    private data class RegisteredVideoSink(
        val sink: VideoSink,
        val onReleaseBeforeDispose: (() -> Unit)?,
    )

    private val activeVideoSinks = IdentityHashMap<VideoTrack, MutableList<RegisteredVideoSink>>()
    private val disposedVideoTracks: MutableSet<VideoTrack> = Collections.newSetFromMap(WeakHashMap())

    @Volatile
    private var isDisposingResources = false

    @Volatile
    private var isMakingIceRestartOffer = false

    @Volatile
    private var cachedSelfUserId: String = ""

    private var factoryInitialized = false
    private var eglBase: EglBase? = null
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoCapturer: VideoCapturer? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var localAudioTrack: AudioTrack? = null

    @Volatile
    private var remoteDescriptionSet = false
    @Volatile
    private var localPreviewRendererInitialized = false
    @Volatile
    private var isCameraCapturing = false
    private val pendingIceCandidates = ConcurrentHashMap<String, CopyOnWriteArrayList<IceCandidate>>()
    private var pendingRemoteAnswer: Pair<String, String>? = null
    private var iceRecoveryJob: Job? = null
    @Volatile
    private var stopCallAudioJob: Job? = null

    @Volatile
    private var latestIceState: PeerConnection.IceConnectionState? = null

    @Volatile
    private var latestPeerState: PeerConnection.PeerConnectionState? = null

    @Volatile
    private var cachedIceServers: List<PeerConnection.IceServer> = emptyList()
    @Volatile
    private var cachedIceFetchedAtMs: Long = 0L

    private var appContextRef: Context? = null

    private val _callState = MutableStateFlow(WebRtcCallUiState())
    val callState: StateFlow<WebRtcCallUiState> = _callState.asStateFlow()

    private fun defaultFallbackTurnServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80?transport=tcp")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
        PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
        PeerConnection.IceServer.builder("turns:openrelay.metered.ca:443?transport=tcp")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
    )

    private fun defaultFallbackIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder(STUN_SERVER_PRIMARY).createIceServer(),
        PeerConnection.IceServer.builder(STUN_SERVER_SECONDARY).createIceServer(),
        PeerConnection.IceServer.builder(STUN_SERVER_TERTIARY).createIceServer(),
        PeerConnection.IceServer.builder(STUN_SERVER_CLOUDFLARE).createIceServer(),
    ) + defaultFallbackTurnServers()

    private suspend fun resolveIceServers(appContext: Context): List<PeerConnection.IceServer> {
        val now = System.currentTimeMillis()
        val cached = cachedIceServers
        if (cached.isNotEmpty() && (now - cachedIceFetchedAtMs) < ICE_CACHE_TTL_MS) {
            return cached
        }

        val fetched = withTimeoutOrNull(ICE_FETCH_TIMEOUT_MS) {
            runCatching {
                val engine = SoulLinkEngineProvider.get(appContext)
                val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/calls/ice-servers")
                val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
                if (!root.optBoolean("success", false)) {
                    throw IllegalStateException("ice-servers returned success=false")
                }
                val data = root.optJSONObject("data") ?: JSONObject()
                val arr = data.optJSONArray("iceServers")
                val list = mutableListOf<PeerConnection.IceServer>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val entry = arr.optJSONObject(i) ?: continue
                        val username = if (entry.isNull("username")) null else entry.optString("username").trim().takeIf { it.isNotEmpty() }
                        val credential = if (entry.isNull("credential")) null else entry.optString("credential").trim().takeIf { it.isNotEmpty() }
                        val urlsArray = entry.optJSONArray("urls")
                        val urlStrings = mutableListOf<String>()
                        if (urlsArray != null) {
                            for (j in 0 until urlsArray.length()) {
                                val u = if (urlsArray.isNull(j)) null else urlsArray.optString(j).trim()
                                if (!u.isNullOrEmpty()) urlStrings.add(u)
                            }
                        } else if (!entry.isNull("urls")) {
                            val single = entry.optString("urls").trim()
                            if (single.isNotEmpty()) urlStrings.add(single)
                        }
                        for (url in urlStrings) {
                            val builder = PeerConnection.IceServer.builder(url)
                            if (username != null) builder.setUsername(username)
                            if (credential != null) builder.setPassword(credential)
                            list.add(builder.createIceServer())
                        }
                    }
                }
                list
            }.onFailure { err ->
                Log.w(TAG, "Unable to fetch /api/v1/calls/ice-servers, using fallback STUN/TURN: ${err.message}")
            }.getOrNull()
        }

        val resolved = if (!fetched.isNullOrEmpty()) {
            val existingUrls = fetched.flatMap { it.urls }.toSet()
            val guaranteedStun = listOf(STUN_SERVER_PRIMARY, STUN_SERVER_SECONDARY)
                .filterNot { it in existingUrls }
                .map { PeerConnection.IceServer.builder(it).createIceServer() }
            val hasTurn = existingUrls.any {
                it.startsWith("turn:", ignoreCase = true) ||
                    it.startsWith("turns:", ignoreCase = true)
            }
            val guaranteedTurn = if (hasTurn) emptyList() else defaultFallbackTurnServers()
            guaranteedStun + fetched + guaranteedTurn
        } else {
            defaultFallbackIceServers()
        }
        if (!fetched.isNullOrEmpty()) {
            cachedIceServers = resolved
            cachedIceFetchedAtMs = now
        }
        Log.i(TAG, "Resolved ${resolved.size} ICE servers (fromServer=${!fetched.isNullOrEmpty()}): ${resolved.flatMap { it.urls }}")
        return resolved
    }

    fun startOutgoingCall(
        context: Context,
        callId: String,
        peerId: String,
        peerName: String,
        peerAvatar: String?,
        isVideoCall: Boolean,
    ) {
        val appContext = context.applicationContext
        appContextRef = appContext
        val hasAudioPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPerm) {
            Log.w(TAG, "startOutgoingCall blocked: missing RECORD_AUDIO permission for callId=$callId")
            _callState.value = WebRtcCallUiState(
                callId = callId,
                peerId = peerId,
                peerName = peerName,
                peerAvatar = peerAvatar,
                isVideoCall = isVideoCall,
                isIncoming = false,
                stage = WebRtcConnectionStage.RINGING_OUTGOING,
                diagnosticError = diagnosticError(
                    featureName = "WebRTC_Call",
                    reason = "SecurityException (Missing RECORD_AUDIO)",
                    endpointOrSource = "Manifest.permission.RECORD_AUDIO",
                    rawDetail = "Ứng dụng chưa được cấp quyền Micro nên không thể bắt đầu cuộc gọi",
                ),
            )
            return
        }

        Log.i(TAG, "startOutgoingCall callId=$callId peerId=$peerId isVideo=$isVideoCall")
        stopCallAudioJob?.cancel()
        stopCallAudioJob = null
        resetIceRecoveryState()
        CallSignalingClient.setActiveCallId(callId)
        CallAudioManager.resetCallToneSession(callId)
        CallAudioManager.startCallAudio(appContext, speakerOn = isVideoCall)
        CallAudioManager.startWaitingTone(callId)

        _callState.value = WebRtcCallUiState(
            callId = callId,
            peerId = peerId,
            peerName = peerName,
            peerAvatar = peerAvatar,
            isVideoCall = isVideoCall,
            isIncoming = false,
            stage = WebRtcConnectionStage.RINGING_OUTGOING,
            isMuted = false,
            isSpeakerOn = isVideoCall,
            isCameraEnabled = isVideoCall,
        )

        scope.launch(Dispatchers.IO) {
            val iceServers = resolveIceServers(appContext)
            rtcExecutor.execute {
                val current = _callState.value
                if (current.callId != callId || current.stage == WebRtcConnectionStage.ENDED) {
                    Log.w(TAG, "startOutgoingCall aborted before createOffer: callId=$callId currentStage=${current.stage}")
                    return@execute
                }
                runCatching {
                    disposePeerResourcesOnly(preserveCallId = callId)
                    ensureFactoryInitialized(appContext)
                    CallAudioManager.startCallAudio(appContext, speakerOn = isVideoCall)

                    val pc = createPeerConnection(callId, peerId, iceServers)
                        ?: error("Không thể khởi tạo PeerConnection")
                    peerConnection = pc
                    // Khởi tạo AudioTrack & addTrack trước khi createOffer()
                    attachLocalMediaTracks(appContext, pc, isVideoCall)

                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(
                            MediaConstraints.KeyValuePair(
                                "OfferToReceiveVideo",
                                if (isVideoCall) "true" else "false",
                            ),
                        )
                    }

                    pc.createOffer(
                        object : SimpleSdpObserver("createOffer") {
                            override fun onCreateSuccess(desc: SessionDescription?) {
                                val rawOffer = desc ?: return
                                val offer = SessionDescription(
                                    rawOffer.type,
                                    preferWebRtcCodecs(rawOffer.description, isVideoCall),
                                )
                                Log.i(TAG, "createOffer success callId=$callId sdpLen=${offer.description.length}")
                                pc.setLocalDescription(
                                    object : SimpleSdpObserver("setLocalOffer") {
                                        override fun onSetSuccess() {
                                            Log.i(TAG, "MeyinWebRTC setLocalOffer success signaling=${pc.signalingState()} -> sending CallInvite callId=$callId")
                                            CallSignalingClient.sendCallInvite(
                                                targetUserId = peerId,
                                                callId = callId,
                                                isVideo = isVideoCall,
                                                sdpOffer = offer.description,
                                            )
                                            val bufferedAnswer = synchronized(iceLock) {
                                                val pending = pendingRemoteAnswer
                                                if (pending != null && pending.first == callId) {
                                                    pendingRemoteAnswer = null
                                                    pending.second
                                                } else {
                                                    null
                                                }
                                            }
                                            if (!bufferedAnswer.isNullOrBlank()) {
                                                Log.i(TAG, "MeyinWebRTC flushing buffered early CallAnswer callId=$callId")
                                                onRemoteAnswer(callId, bufferedAnswer)
                                            }
                                        }

                                        override fun onSetFailure(error: String?) {
                                            Log.e(TAG, "setLocalOffer failed: $error")
                                            _callState.update {
                                                it.copy(
                                                    errorMessage = error,
                                                    diagnosticError = diagnosticError(
                                                        featureName = "WebRTC_Call",
                                                        reason = "WebRTC setLocalOffer Failed",
                                                        endpointOrSource = "PeerConnection.setLocalDescription(OFFER)",
                                                        rawDetail = error,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    offer,
                                )
                            }

                            override fun onCreateFailure(error: String?) {
                                Log.e(TAG, "createOffer failed: $error")
                                _callState.update {
                                    it.copy(
                                        errorMessage = error,
                                        diagnosticError = diagnosticError(
                                            featureName = "WebRTC_Call",
                                            reason = "WebRTC createOffer Failed",
                                            endpointOrSource = "PeerConnection.createOffer",
                                            rawDetail = error,
                                        ),
                                    )
                                }
                            }
                        },
                        constraints,
                    )
                }.onFailure { err ->
                    Log.e(TAG, "startOutgoingCall failed: ${err.message}", err)
                    _callState.update {
                        it.copy(
                            errorMessage = err.message ?: "Lỗi khởi tạo WebRTC",
                            diagnosticError = err.toDiagnosticError("WebRTC_Call", "WebRtcCallManager.startOutgoingCall"),
                        )
                    }
                }
            }
        }
    }

    fun prepareIncomingCallUiState(
        callId: String,
        peerId: String,
        peerName: String,
        peerAvatar: String?,
        isVideoCall: Boolean,
    ) {
        val current = _callState.value
        if (current.callId == callId && current.stage != WebRtcConnectionStage.IDLE) {
            return
        }
        CallAudioManager.resetCallToneSession(callId)
        _callState.value = WebRtcCallUiState(
            callId = callId,
            peerId = peerId,
            peerName = peerName,
            peerAvatar = peerAvatar,
            isVideoCall = isVideoCall,
            isIncoming = true,
            stage = WebRtcConnectionStage.RINGING_INCOMING,
            isMuted = false,
            isSpeakerOn = isVideoCall,
            isCameraEnabled = isVideoCall,
        )
    }

    fun acceptIncomingCall(
        context: Context,
        callId: String,
        peerId: String,
        peerName: String,
        peerAvatar: String?,
        isVideoCall: Boolean,
        sdpOffer: String,
    ) {
        val appContext = context.applicationContext
        appContextRef = appContext
        val hasAudioPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPerm) {
            Log.w(TAG, "acceptIncomingCall blocked: missing RECORD_AUDIO permission for callId=$callId")
            _callState.update {
                it.copy(
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "SecurityException (Missing RECORD_AUDIO)",
                        endpointOrSource = "Manifest.permission.RECORD_AUDIO",
                        rawDetail = "Ứng dụng chưa được cấp quyền Micro nên không thể nhận cuộc gọi",
                    ),
                )
            }
            return
        }

        Log.i(TAG, "acceptIncomingCall callId=$callId peerId=$peerId isVideo=$isVideoCall sdpLen=${sdpOffer.length}")
        stopCallAudioJob?.cancel()
        stopCallAudioJob = null
        resetIceRecoveryState()
        CallSignalingClient.setActiveCallId(callId)
        CallAudioManager.startCallAudio(appContext, speakerOn = isVideoCall)

        _callState.update {
            it.copy(
                callId = callId,
                peerId = peerId,
                peerName = peerName,
                peerAvatar = peerAvatar,
                isVideoCall = isVideoCall,
                isIncoming = true,
                stage = WebRtcConnectionStage.CONNECTING,
                isSpeakerOn = isVideoCall,
                isCameraEnabled = isVideoCall,
            )
        }

        scope.launch(Dispatchers.IO) {
            val iceServers = resolveIceServers(appContext)
            rtcExecutor.execute {
                val current = _callState.value
                if (current.callId != callId || current.stage == WebRtcConnectionStage.ENDED) {
                    Log.w(TAG, "acceptIncomingCall aborted before setup: callId=$callId currentStage=${current.stage}")
                    return@execute
                }
                runCatching {
                    // Giữ lại các ICE Candidate đã đến sớm trong lúc chuông reo
                    disposePeerResourcesOnly(preserveCallId = callId)
                    ensureFactoryInitialized(appContext)
                    CallAudioManager.startCallAudio(appContext, speakerOn = isVideoCall)

                    val pc = createPeerConnection(callId, peerId, iceServers)
                        ?: error("Không thể khởi tạo PeerConnection")
                    peerConnection = pc
                    // Khởi tạo AudioTrack & addTrack trước khi createAnswer()
                    attachLocalMediaTracks(appContext, pc, isVideoCall)

                    if (sdpOffer.isBlank()) {
                        Log.w(TAG, "acceptIncomingCall called with empty sdpOffer for $callId")
                        _callState.update {
                            it.copy(
                                errorMessage = "SDP Offer rỗng",
                                diagnosticError = diagnosticError(
                                    featureName = "WebRTC_Call",
                                    reason = "EmptySdpOffer",
                                    endpointOrSource = "WebRtcCallManager.acceptIncomingCall",
                                    rawDetail = "Không nhận được SDP Offer cho cuộc gọi $callId",
                                ),
                            )
                        }
                        return@execute
                    }

                    val offerDesc = SessionDescription(
                        SessionDescription.Type.OFFER,
                        preferWebRtcCodecs(sdpOffer, isVideoCall),
                    )
                    pc.setRemoteDescription(
                        object : SimpleSdpObserver("setRemoteOffer") {
                            override fun onSetSuccess() {
                                Log.i(TAG, "setRemoteOffer success callId=$callId; flushing queued ICE")
                                val shouldFlush = synchronized(iceLock) {
                                    if (_callState.value.callId == callId && peerConnection === pc) {
                                        remoteDescriptionSet = true
                                        true
                                    } else {
                                        false
                                    }
                                }
                                if (shouldFlush) {
                                    rtcExecutor.execute {
                                        if (_callState.value.callId == callId && peerConnection === pc) {
                                            flushPendingIceCandidates(callId, pc)
                                        }
                                    }
                                }

                                val answerConstraints = MediaConstraints().apply {
                                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                                    mandatory.add(
                                        MediaConstraints.KeyValuePair(
                                            "OfferToReceiveVideo",
                                            if (isVideoCall) "true" else "false",
                                        ),
                                    )
                                }
                                pc.createAnswer(
                                    object : SimpleSdpObserver("createAnswer") {
                                        override fun onCreateSuccess(desc: SessionDescription?) {
                                            val rawAnswer = desc ?: return
                                            val answer = SessionDescription(
                                                rawAnswer.type,
                                                preferWebRtcCodecs(rawAnswer.description, isVideoCall),
                                            )
                                            Log.i(TAG, "createAnswer success callId=$callId sdpLen=${answer.description.length}")
                                            pc.setLocalDescription(
                                                object : SimpleSdpObserver("setLocalAnswer") {
                                                    override fun onSetSuccess() {
                                                        Log.i(TAG, "setLocalAnswer success -> sending CallAnswer callId=$callId")
                                                        CallSignalingClient.sendCallAnswer(
                                                            targetUserId = peerId,
                                                            callId = callId,
                                                            sdpAnswer = answer.description,
                                                        )
                                                    }

                                                    override fun onSetFailure(error: String?) {
                                                        super.onSetFailure(error)
                                                        _callState.update {
                                                            it.copy(
                                                                errorMessage = error,
                                                                diagnosticError = diagnosticError(
                                                                    featureName = "WebRTC_Call",
                                                                    reason = "WebRTC setLocalAnswer Failed",
                                                                    endpointOrSource = "PeerConnection.setLocalDescription(ANSWER)",
                                                                    rawDetail = error,
                                                                ),
                                                            )
                                                        }
                                                    }
                                                },
                                                answer,
                                            )
                                        }

                                        override fun onCreateFailure(error: String?) {
                                            super.onCreateFailure(error)
                                            _callState.update {
                                                it.copy(
                                                    errorMessage = error,
                                                    diagnosticError = diagnosticError(
                                                        featureName = "WebRTC_Call",
                                                        reason = "WebRTC createAnswer Failed",
                                                        endpointOrSource = "PeerConnection.createAnswer",
                                                        rawDetail = error,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    answerConstraints,
                                )
                            }

                            override fun onSetFailure(error: String?) {
                                super.onSetFailure(error)
                                _callState.update {
                                    it.copy(
                                        errorMessage = error,
                                        diagnosticError = diagnosticError(
                                            featureName = "WebRTC_Call",
                                            reason = "WebRTC setRemoteOffer Failed",
                                            endpointOrSource = "PeerConnection.setRemoteDescription(OFFER)",
                                            rawDetail = error,
                                        ),
                                    )
                                }
                            }
                        },
                        offerDesc,
                    )
                }.onFailure { err ->
                    Log.e(TAG, "acceptIncomingCall failed: ${err.message}", err)
                    _callState.update {
                        it.copy(
                            errorMessage = err.message ?: "Lỗi kết nối WebRTC",
                            diagnosticError = err.toDiagnosticError("WebRTC_Call", "WebRtcCallManager.acceptIncomingCall"),
                        )
                    }
                }
            }
        }
    }

    fun onRemoteAnswer(callId: String, sdpAnswer: String) {
        if (sdpAnswer.isBlank()) return
        Log.i(TAG, "MeyinWebRTC onRemoteAnswer received callId=$callId sdpLen=${sdpAnswer.length}")
        rtcExecutor.execute {
            if (_callState.value.callId != callId) {
                Log.w(TAG, "MeyinWebRTC onRemoteAnswer ignored: callId mismatch (${_callState.value.callId} != $callId)")
                return@execute
            }
            val pc = peerConnection
            val currentSignaling = pc?.signalingState()
            if (pc == null || currentSignaling != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                Log.i(
                    TAG,
                    "MeyinWebRTC buffering early CallAnswer callId=$callId pcReady=${pc != null} signalingState=$currentSignaling",
                )
                synchronized(iceLock) {
                    pendingRemoteAnswer = callId to sdpAnswer
                }
                return@execute
            }
            _callState.update { it.copy(stage = WebRtcConnectionStage.CONNECTING) }
            val answerDesc = SessionDescription(
                SessionDescription.Type.ANSWER,
                preferWebRtcCodecs(sdpAnswer, _callState.value.isVideoCall),
            )
            pc.setRemoteDescription(
                object : SimpleSdpObserver("setRemoteAnswer") {
                    override fun onSetSuccess() {
                        Log.i(TAG, "MeyinWebRTC setRemoteAnswer success callId=$callId signaling=${pc.signalingState()} ice=${pc.iceConnectionState()}; flushing queued ICE")
                        isMakingIceRestartOffer = false
                        val shouldFlush = synchronized(iceLock) {
                            if (_callState.value.callId == callId && peerConnection === pc) {
                                remoteDescriptionSet = true
                                true
                            } else {
                                false
                            }
                        }
                        if (shouldFlush) {
                            rtcExecutor.execute {
                                if (_callState.value.callId == callId && peerConnection === pc) {
                                    flushPendingIceCandidates(callId, pc)
                                }
                            }
                        }
                    }

                    override fun onSetFailure(error: String?) {
                        super.onSetFailure(error)
                        isMakingIceRestartOffer = false
                        Log.e(TAG, "MeyinWebRTC setRemoteAnswer failed callId=$callId signaling=${pc.signalingState()} err=$error")
                        _callState.update {
                            it.copy(
                                errorMessage = error,
                                diagnosticError = diagnosticError(
                                    featureName = "WebRTC_Call",
                                    reason = "WebRTC setRemoteAnswer Failed",
                                    endpointOrSource = "PeerConnection.setRemoteDescription(ANSWER)",
                                    rawDetail = error,
                                ),
                            )
                        }
                    }
                },
                answerDesc,
            )
        }
    }

    fun onRemoteIceCandidate(
        callId: String,
        candidateSdp: String,
        sdpMid: String?,
        sdpMlineIndex: Int,
    ) {
        if (candidateSdp.isBlank() || callId.isBlank()) return
        val ice = IceCandidate(sdpMid ?: "", sdpMlineIndex, candidateSdp)
        rtcExecutor.execute {
            val current = _callState.value
            if (current.callId == callId && current.stage == WebRtcConnectionStage.ENDED) {
                return@execute
            }
            val pc = peerConnection
            val canAddNow = synchronized(iceLock) {
                if (pc != null && current.callId == callId && remoteDescriptionSet) {
                    true
                } else {
                    pendingIceCandidates
                        .computeIfAbsent(callId) { CopyOnWriteArrayList() }
                        .add(ice)
                    false
                }
            }
            if (canAddNow && pc != null) {
                flushPendingIceCandidates(callId, pc)
                addRemoteIceCandidateSafely(pc, ice)
            }
        }
    }

    fun toggleMute(): Boolean {
        val nextMuted = !_callState.value.isMuted
        _callState.update { it.copy(isMuted = nextMuted) }
        rtcExecutor.execute {
            localAudioTrack?.setEnabled(!nextMuted)
        }
        return nextMuted
    }

    fun toggleSpeaker(context: Context): Boolean {
        val appContext = context.applicationContext
        val nextSpeaker = !_callState.value.isSpeakerOn
        _callState.update { it.copy(isSpeakerOn = nextSpeaker) }
        rtcExecutor.execute {
            CallAudioManager.setSpeakerphoneOn(appContext, speakerOn = nextSpeaker)
        }
        return nextSpeaker
    }

    fun clearDiagnosticError() {
        _callState.update { it.copy(diagnosticError = null, errorMessage = null) }
    }

    /**
     * Được gọi ngay sau khi `SurfaceViewRenderer` (local preview) hoàn tất `init(eglBaseContext, null)`.
     * Chỉ khi đã có quyền `CAMERA` và local renderer sẵn sàng mới kích hoạt `startCapture(...)`.
     */
    fun notifyLocalPreviewRendererReady(eglCtx: EglBase.Context?) {
        if (eglCtx == null || eglCtx != eglBase?.eglBaseContext) return
        localPreviewRendererInitialized = true
        val appContext = appContextRef ?: return
        rtcExecutor.execute {
            val state = _callState.value
            if (!state.isVideoCall || !state.isCameraEnabled || state.stage == WebRtcConnectionStage.ENDED) {
                return@execute
            }
            val hasCam = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasCam) return@execute
            val capturer = videoCapturer
            if (capturer != null && !isCameraCapturing) {
                startCaptureSafely(capturer, appContext)
            }
        }
    }

    /**
     * Đảm bảo local video track & camera capture được khởi tạo sau khi quyền `CAMERA` được cấp.
     */
    fun ensureLocalVideoCaptureStarted(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        val hasCam = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCam) {
            _callState.update {
                it.copy(
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "SecurityException (Missing CAMERA)",
                        endpointOrSource = "Manifest.permission.CAMERA",
                        rawDetail = "Ứng dụng chưa được cấp quyền Camera cho cuộc gọi video",
                    ),
                )
            }
            return
        }
        rtcExecutor.execute {
            val state = _callState.value
            if (!state.isVideoCall || state.stage == WebRtcConnectionStage.ENDED) return@execute
            val pc = peerConnection ?: return@execute
            if (localVideoTrack == null) {
                attachLocalVideoTrack(appContext, pc)
            } else {
                _callState.update { it.copy(isCameraEnabled = true) }
                localVideoTrack?.setEnabled(true)
                val capturer = videoCapturer
                if (capturer != null && localPreviewRendererInitialized && !isCameraCapturing) {
                    startCaptureSafely(capturer, appContext)
                }
            }
        }
    }

    fun toggleCamera(): Boolean {
        val nextEnabled = !_callState.value.isCameraEnabled
        _callState.update { it.copy(isCameraEnabled = nextEnabled) }
        val appContext = appContextRef
        rtcExecutor.execute {
            if (nextEnabled && localVideoTrack == null && appContext != null) {
                val pc = peerConnection
                if (pc != null) {
                    attachLocalVideoTrack(appContext, pc)
                }
                return@execute
            }
            localVideoTrack?.setEnabled(nextEnabled)
            val capturer = videoCapturer ?: return@execute
            if (nextEnabled) {
                if (localPreviewRendererInitialized && !isCameraCapturing) {
                    startCaptureSafely(capturer, appContext)
                }
            } else {
                runCatching {
                    capturer.stopCapture()
                    isCameraCapturing = false
                }.onFailure { err ->
                    isCameraCapturing = false
                    Log.w(TAG, "stopCapture failed: ${err.message}")
                }
            }
        }
        return nextEnabled
    }

    fun switchCamera() {
        rtcExecutor.execute {
            val camCapturer = videoCapturer as? CameraVideoCapturer
            if (camCapturer == null) {
                _callState.update {
                    it.copy(
                        diagnosticError = diagnosticError(
                            featureName = "WebRTC_Call",
                            reason = "CameraSwitchUnavailable",
                            endpointOrSource = "WebRtcCallManager.switchCamera",
                            rawDetail = "Camera chưa được khởi tạo để chuyển đổi trước/sau",
                        ),
                    )
                }
                return@execute
            }
            runCatching {
                camCapturer.switchCamera(
                    object : CameraVideoCapturer.CameraSwitchHandler {
                        override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                            Log.i(TAG, "Switched camera: isFrontCamera=$isFrontCamera")
                        }

                        override fun onCameraSwitchError(errorDescription: String?) {
                            Log.e(TAG, "switchCamera error: $errorDescription")
                            _callState.update {
                                it.copy(
                                    diagnosticError = diagnosticError(
                                        featureName = "WebRTC_Call",
                                        reason = "CameraSwitchFailed",
                                        endpointOrSource = "CameraVideoCapturer.switchCamera",
                                        rawDetail = errorDescription ?: "Không thể chuyển đổi camera trước/sau",
                                    ),
                                )
                            }
                        }
                    },
                )
            }.onFailure { err ->
                _callState.update {
                    it.copy(
                        diagnosticError = err.toDiagnosticError(
                            featureName = "WebRTC_Call",
                            endpointOrSource = "CameraVideoCapturer.switchCamera",
                        ),
                    )
                }
            }
        }
    }

    fun endCall(playEndTone: Boolean = true) {
        val appContext = appContextRef
        val current = _callState.value
        val wasActiveCall = current.stage != WebRtcConnectionStage.IDLE &&
            current.stage != WebRtcConnectionStage.ENDED
        val endedCallId = current.callId
        Log.i(TAG, "endCall callId=$endedCallId prevStage=${current.stage} wasActive=$wasActiveCall")

        resetIceRecoveryState()
        CallSignalingClient.setActiveCallId(null)
        CallAudioManager.stopWaitingTone()
        if (playEndTone && wasActiveCall) {
            CallAudioManager.playEndCallTone(endedCallId)
        }

        _callState.update {
            it.copy(
                stage = WebRtcConnectionStage.ENDED,
                localVideoTrack = null,
                remoteVideoTrack = null,
            )
        }

        rtcExecutor.execute {
            pendingIceCandidates.clear()
            disposePeerResourcesOnly(preserveCallId = null)
        }
        if (appContext != null) {
            stopCallAudioJob?.cancel()
            stopCallAudioJob = scope.launch {
                if (playEndTone && wasActiveCall) {
                    delay(450L)
                }
                CallAudioManager.stopCallAudio(appContext)
            }
        }
    }

    fun isCallActiveOrConnecting(callId: String): Boolean {
        val state = _callState.value
        return state.callId == callId && (
            state.stage == WebRtcConnectionStage.CONNECTING ||
                state.stage == WebRtcConnectionStage.CONNECTED ||
                state.stage == WebRtcConnectionStage.RECONNECTING
            )
    }

    fun attachVideoSink(
        track: VideoTrack,
        sink: VideoSink,
        onReleaseBeforeDispose: (() -> Unit)? = null,
    ): Boolean {
        synchronized(sinkLock) {
            if (isDisposingResources || disposedVideoTracks.contains(track)) {
                return false
            }
            val added = runCatching { track.addSink(sink) }.isSuccess
            if (!added) return false
            activeVideoSinks.getOrPut(track) { mutableListOf() }
                .add(RegisteredVideoSink(sink = sink, onReleaseBeforeDispose = onReleaseBeforeDispose))
            return true
        }
    }

    fun detachVideoSink(track: VideoTrack, sink: VideoSink) {
        synchronized(sinkLock) {
            val list = activeVideoSinks[track]
            list?.removeAll { it.sink === sink }
            if (list != null && list.isEmpty()) {
                activeVideoSinks.remove(track)
            }
            if (!disposedVideoTracks.contains(track)) {
                runCatching { track.removeSink(sink) }
            }
        }
    }

    private fun detachAllVideoSinksSynchronously(tracksToDispose: List<VideoTrack>) {
        val snapshot = synchronized(sinkLock) {
            tracksToDispose.forEach { disposedVideoTracks.add(it) }
            activeVideoSinks.keys.forEach { disposedVideoTracks.add(it) }
            val copied = activeVideoSinks.entries.map { (track, sinks) ->
                track to sinks.toList()
            }
            activeVideoSinks.clear()
            copied
        }
        if (snapshot.isEmpty()) return

        // Gỡ ngay sink khỏi native VideoTrack trước khi giải phóng SurfaceViewRenderer trên main thread
        snapshot.forEach { (track, sinks) ->
            sinks.forEach { entry ->
                runCatching { track.removeSink(entry.sink) }
            }
        }

        val releaseAction = {
            snapshot.forEach { (_, sinks) ->
                sinks.forEach { entry ->
                    runCatching { entry.onReleaseBeforeDispose?.invoke() }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseAction()
        } else {
            val latch = CountDownLatch(1)
            val posted = mainHandler.post {
                try {
                    releaseAction()
                } finally {
                    latch.countDown()
                }
            }
            if (posted) {
                runCatching { latch.await() }
            } else {
                releaseAction()
            }
        }
    }

    private fun resolveIsPolitePeer(peerId: String): Boolean {
        var selfId = cachedSelfUserId
        if (selfId.isBlank()) {
            val ctx = appContextRef
            if (ctx != null) {
                selfId = runCatching {
                    SoulLinkEngineProvider.get(ctx).getProfileSnapshot().id
                }.getOrNull().orEmpty()
                if (selfId.isNotBlank()) {
                    cachedSelfUserId = selfId
                }
            }
        }
        val normalizedPeerId = peerId.trim()
        val normalizedSelfId = selfId.trim()
        return if (normalizedSelfId.isNotBlank() && normalizedPeerId.isNotBlank() && normalizedSelfId != normalizedPeerId) {
            normalizedSelfId < normalizedPeerId
        } else {
            // Fallback xác định nếu chưa có user ID: người nhận cuộc gọi là polite peer
            _callState.value.isIncoming
        }
    }

    fun onRemoteOffer(callId: String, peerId: String, sdpOffer: String) {
        if (sdpOffer.isBlank()) return
        Log.i(TAG, "onRemoteOffer (ICE restart/renegotiation) callId=$callId sdpLen=${sdpOffer.length}")
        rtcExecutor.execute {
            val state = _callState.value
            if (state.callId != callId || state.stage == WebRtcConnectionStage.ENDED) return@execute
            val pc = peerConnection ?: return@execute
            val targetPeerId = peerId.ifBlank { state.peerId }
            val signalingState = pc.signalingState()
            val offerCollision = isMakingIceRestartOffer ||
                signalingState != PeerConnection.SignalingState.STABLE
            val isPolite = resolveIsPolitePeer(targetPeerId)

            if (offerCollision && !isPolite) {
                Log.w(
                    TAG,
                    "ICE restart glare ignored (impolite peer) callId=$callId signaling=$signalingState",
                )
                return@execute
            }

            if (offerCollision && isPolite) {
                Log.i(
                    TAG,
                    "ICE restart glare detected (polite peer) -> rolling back local offer callId=$callId signaling=$signalingState",
                )
                val rollbackDesc = SessionDescription(SessionDescription.Type.ROLLBACK, "")
                pc.setLocalDescription(
                    object : SimpleSdpObserver("rollbackLocalOffer") {
                        override fun onSetSuccess() {
                            isMakingIceRestartOffer = false
                            applyRemoteRestartOfferAndAnswer(
                                pc = pc,
                                callId = callId,
                                targetPeerId = targetPeerId,
                                isVideoCall = state.isVideoCall,
                                sdpOffer = sdpOffer,
                            )
                        }

                        override fun onSetFailure(error: String?) {
                            super.onSetFailure(error)
                            isMakingIceRestartOffer = false
                            _callState.update {
                                if (it.callId != callId) {
                                    it
                                } else {
                                    it.copy(
                                        errorMessage = error,
                                        diagnosticError = diagnosticError(
                                            featureName = "WebRTC_Call",
                                            reason = "WebRTC Rollback Failed",
                                            endpointOrSource = "PeerConnection.setLocalDescription(ROLLBACK)",
                                            rawDetail = error,
                                        ),
                                    )
                                }
                            }
                        }
                    },
                    rollbackDesc,
                )
                return@execute
            }

            applyRemoteRestartOfferAndAnswer(
                pc = pc,
                callId = callId,
                targetPeerId = targetPeerId,
                isVideoCall = state.isVideoCall,
                sdpOffer = sdpOffer,
            )
        }
    }

    private fun applyRemoteRestartOfferAndAnswer(
        pc: PeerConnection,
        callId: String,
        targetPeerId: String,
        isVideoCall: Boolean,
        sdpOffer: String,
    ) {
        if (_callState.value.callId != callId || peerConnection !== pc) return
        val offerDesc = SessionDescription(
            SessionDescription.Type.OFFER,
            preferWebRtcCodecs(sdpOffer, isVideoCall),
        )
        pc.setRemoteDescription(
            object : SimpleSdpObserver("setRemoteRestartOffer") {
                override fun onSetSuccess() {
                    val shouldFlush = synchronized(iceLock) {
                        if (_callState.value.callId == callId && peerConnection === pc) {
                            remoteDescriptionSet = true
                            true
                        } else {
                            false
                        }
                    }
                    if (shouldFlush) {
                        rtcExecutor.execute {
                            if (_callState.value.callId == callId && peerConnection === pc) {
                                flushPendingIceCandidates(callId, pc)
                            }
                        }
                    }
                    val answerConstraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(
                            MediaConstraints.KeyValuePair(
                                "OfferToReceiveVideo",
                                if (isVideoCall) "true" else "false",
                            ),
                        )
                    }
                    pc.createAnswer(
                        object : SimpleSdpObserver("createRestartAnswer") {
                            override fun onCreateSuccess(desc: SessionDescription?) {
                                val rawAnswer = desc ?: return
                                val answer = SessionDescription(
                                    rawAnswer.type,
                                    preferWebRtcCodecs(rawAnswer.description, isVideoCall),
                                )
                                pc.setLocalDescription(
                                    object : SimpleSdpObserver("setLocalRestartAnswer") {
                                        override fun onSetSuccess() {
                                            isMakingIceRestartOffer = false
                                            CallSignalingClient.sendCallAnswer(
                                                targetUserId = targetPeerId,
                                                callId = callId,
                                                sdpAnswer = answer.description,
                                            )
                                        }

                                        override fun onSetFailure(error: String?) {
                                            super.onSetFailure(error)
                                            isMakingIceRestartOffer = false
                                            Log.w(TAG, "setLocalRestartAnswer failed callId=$callId: $error")
                                        }
                                    },
                                    answer,
                                )
                            }

                            override fun onCreateFailure(error: String?) {
                                super.onCreateFailure(error)
                                isMakingIceRestartOffer = false
                                Log.w(TAG, "createRestartAnswer failed callId=$callId: $error")
                            }
                        },
                        answerConstraints,
                    )
                }

                override fun onSetFailure(error: String?) {
                    super.onSetFailure(error)
                    isMakingIceRestartOffer = false
                    _callState.update {
                        if (it.callId != callId) {
                            it
                        } else {
                            it.copy(
                                errorMessage = error,
                                diagnosticError = diagnosticError(
                                    featureName = "WebRTC_Call",
                                    reason = "WebRTC setRemoteRestartOffer Failed",
                                    endpointOrSource = "PeerConnection.setRemoteDescription(RESTART_OFFER)",
                                    rawDetail = error,
                                ),
                            )
                        }
                    }
                }
            },
            offerDesc,
        )
    }

    private fun ensureFactoryInitialized(appContext: Context) {
        if (!factoryInitialized) {
            val initOptions = PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)
            factoryInitialized = true
        }

        if (eglBase == null) {
            eglBase = EglBase.create()
        }
        val eglContext = eglBase?.eglBaseContext
        _callState.update { it.copy(eglContext = eglContext) }

        if (peerConnectionFactory == null && eglContext != null) {
            val adm = JavaAudioDeviceModule.builder(appContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()
            audioDeviceModule = adm

            peerConnectionFactory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglContext))
                .createPeerConnectionFactory()
        }
    }

    private fun createPeerConnection(
        callId: String,
        peerId: String,
        iceServers: List<PeerConnection.IceServer>,
    ): PeerConnection? {
        val factory = peerConnectionFactory ?: return null
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            iceCandidatePoolSize = 4
        }

        var createdPcRef: PeerConnection? = null
        val createdPc = factory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                private fun isCurrentPc(): Boolean =
                    createdPcRef != null && peerConnection === createdPcRef && _callState.value.callId == callId

                override fun onIceCandidate(candidate: IceCandidate?) {
                    val ice = candidate ?: return
                    if (!isCurrentPc()) return
                    Log.d(TAG, "MeyinWebRTC onIceCandidate callId=$callId sdpMid=${ice.sdpMid} mline=${ice.sdpMLineIndex}")
                    CallSignalingClient.sendCallIceCandidate(
                        targetUserId = peerId,
                        callId = callId,
                        candidate = ice.sdp,
                        sdpMid = ice.sdpMid,
                        sdpMlineIndex = ice.sdpMLineIndex,
                    )
                }

                override fun onTrack(transceiver: RtpTransceiver?) {
                    if (!isCurrentPc()) return
                    val track = transceiver?.receiver?.track()
                    Log.i(TAG, "MeyinWebRTC onTrack callId=$callId kind=${track?.kind()}")
                    if (track is VideoTrack) {
                        track.setEnabled(true)
                        _callState.update { it.copy(remoteVideoTrack = track) }
                    }
                }

                override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                    if (!isCurrentPc()) return
                    val track = receiver?.track()
                    if (track is VideoTrack) {
                        track.setEnabled(true)
                        _callState.update { it.copy(remoteVideoTrack = track) }
                    }
                }

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                    val current = isCurrentPc()
                    val sigState = runCatching { createdPcRef?.signalingState() }.getOrNull()
                    val iceState = runCatching { createdPcRef?.iceConnectionState() }.getOrNull()
                    Log.i(TAG, "MeyinWebRTC onConnectionChange callId=$callId currentPc=$current peerState=$newState iceState=$iceState signalingState=$sigState")
                    if (!current) return
                    latestPeerState = newState
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            cancelIceRecoveryJob()
                            CallAudioManager.playConnectedBeep(callId)
                            _callState.update { st ->
                                st.copy(
                                    stage = WebRtcConnectionStage.CONNECTED,
                                    connectedAtMs = if (st.connectedAtMs == 0L) {
                                        System.currentTimeMillis()
                                    } else {
                                        st.connectedAtMs
                                    },
                                    diagnosticError = null,
                                )
                            }
                        }
                        PeerConnection.PeerConnectionState.CONNECTING -> {
                            _callState.update { st ->
                                if (st.stage == WebRtcConnectionStage.CONNECTED ||
                                    st.stage == WebRtcConnectionStage.ENDED
                                ) {
                                    st
                                } else {
                                    st.copy(stage = WebRtcConnectionStage.CONNECTING)
                                }
                            }
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED -> {
                            // Không đóng PeerConnection khi chỉ tạm thời DISCONNECTED; chờ ICE phục hồi.
                            _callState.update { st ->
                                when (st.stage) {
                                    WebRtcConnectionStage.CONNECTED,
                                    WebRtcConnectionStage.RECONNECTING,
                                    -> st.copy(stage = WebRtcConnectionStage.RECONNECTING)
                                    WebRtcConnectionStage.ENDED -> st
                                    else -> st
                                }
                            }
                        }
                        PeerConnection.PeerConnectionState.FAILED -> {
                            triggerIceRecovery(
                                callId = callId,
                                source = "PeerConnection.onConnectionChange",
                                reason = "PeerConnectionState.FAILED",
                                rawDetail = "Kết nối PeerConnection thất bại (ICE/DTLS không phục hồi được sau 10s restartIce)",
                            )
                        }
                        PeerConnection.PeerConnectionState.CLOSED -> {
                            cancelIceRecoveryJob()
                            val activeStage = _callState.value.stage
                            if (activeStage != WebRtcConnectionStage.RINGING_OUTGOING &&
                                activeStage != WebRtcConnectionStage.RINGING_INCOMING
                            ) {
                                Log.w(TAG, "MeyinWebRTC PeerConnection CLOSED -> marking call ENDED callId=$callId prevStage=$activeStage")
                                _callState.update { it.copy(stage = WebRtcConnectionStage.ENDED) }
                            }
                        }
                        else -> Unit
                    }
                }

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                    val current = isCurrentPc()
                    val sigState = runCatching { createdPcRef?.signalingState() }.getOrNull()
                    Log.i(TAG, "MeyinWebRTC onIceConnectionChange callId=$callId currentPc=$current iceState=$newState signalingState=$sigState")
                    if (!current) return
                    latestIceState = newState
                    when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED,
                        -> {
                            cancelIceRecoveryJob()
                            CallAudioManager.playConnectedBeep(callId)
                            _callState.update { st ->
                                st.copy(
                                    stage = WebRtcConnectionStage.CONNECTED,
                                    connectedAtMs = if (st.connectedAtMs == 0L) {
                                        System.currentTimeMillis()
                                    } else {
                                        st.connectedAtMs
                                    },
                                    diagnosticError = null,
                                )
                            }
                        }
                        PeerConnection.IceConnectionState.CHECKING,
                        PeerConnection.IceConnectionState.DISCONNECTED,
                        -> {
                            // Không ngắt cuộc gọi khi ICE tạm thời CHECKING/DISCONNECTED (đặc biệt qua tuyến quốc tế VN <-> KR).
                            _callState.update { st ->
                                when (st.stage) {
                                    WebRtcConnectionStage.CONNECTED,
                                    WebRtcConnectionStage.RECONNECTING,
                                    -> st.copy(stage = WebRtcConnectionStage.RECONNECTING)
                                    WebRtcConnectionStage.ENDED -> st
                                    WebRtcConnectionStage.RINGING_OUTGOING,
                                    WebRtcConnectionStage.RINGING_INCOMING,
                                    -> st
                                    else -> st.copy(stage = WebRtcConnectionStage.CONNECTING)
                                }
                            }
                        }
                        PeerConnection.IceConnectionState.FAILED -> {
                            triggerIceRecovery(
                                callId = callId,
                                source = "PeerConnection.onIceConnectionChange",
                                reason = "IceConnectionState.FAILED",
                                rawDetail = "Kết nối ICE/TURN thất bại, không thể thiết lập kênh truyền media sau 10s restartIce",
                            )
                        }
                        PeerConnection.IceConnectionState.CLOSED -> {
                            cancelIceRecoveryJob()
                        }
                        else -> Unit
                    }
                }

                override fun onSignalingChange(newState: PeerConnection.SignalingState?) {
                    Log.i(TAG, "MeyinWebRTC onSignalingChange callId=$callId currentPc=${isCurrentPc()} signalingState=$newState")
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
                    Log.d(TAG, "MeyinWebRTC onIceGatheringChange callId=$callId gatheringState=$newState")
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) {
                    if (!isCurrentPc()) return
                    val video = stream?.videoTracks?.firstOrNull() ?: return
                    video.setEnabled(true)
                    _callState.update { it.copy(remoteVideoTrack = video) }
                }

                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(dataChannel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit
            },
        )
        createdPcRef = createdPc
        return createdPc
    }

    private fun attachLocalMediaTracks(
        appContext: Context,
        pc: PeerConnection,
        isVideoCall: Boolean,
    ) {
        val factory = peerConnectionFactory ?: return
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasAudioPermission) {
            runCatching {
                val audioConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                }
                val src = factory.createAudioSource(audioConstraints)
                audioSource = src
                val track = factory.createAudioTrack("SOULLINK_AUDIO_0", src)
                track.setEnabled(!_callState.value.isMuted)
                localAudioTrack = track
                pc.addTrack(track, listOf("SOULLINK_STREAM"))
            }.onFailure { err ->
                _callState.update {
                    it.copy(
                        diagnosticError = err.toDiagnosticError(
                            featureName = "WebRTC_Call",
                            endpointOrSource = "WebRtcCallManager.attachLocalAudioTrack",
                        ),
                    )
                }
            }
        } else {
            _callState.update {
                it.copy(
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "SecurityException (Missing RECORD_AUDIO)",
                        endpointOrSource = "Manifest.permission.RECORD_AUDIO",
                        rawDetail = "Ứng dụng chưa được cấp quyền Micro nên không thể thu âm cuộc gọi",
                    ),
                )
            }
        }

        if (isVideoCall) {
            attachLocalVideoTrack(appContext, pc)
        }
    }

    private fun attachLocalVideoTrack(appContext: Context, pc: PeerConnection) {
        val factory = peerConnectionFactory ?: return
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCameraPermission) {
            _callState.update {
                it.copy(
                    isCameraEnabled = false,
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "SecurityException (Missing CAMERA)",
                        endpointOrSource = "Manifest.permission.CAMERA",
                        rawDetail = "Ứng dụng chưa được cấp quyền Camera cho cuộc gọi video",
                    ),
                )
            }
            return
        }

        val eglCtx = eglBase?.eglBaseContext ?: run {
            _callState.update {
                it.copy(
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "IllegalStateException (EglBase null)",
                        endpointOrSource = "WebRtcCallManager.attachLocalVideoTrack",
                        rawDetail = "EglBaseContext chưa được khởi tạo để render luồng camera",
                    ),
                )
            }
            return
        }

        val (capturer, lastCreateError) = createCameraCapturerWithFallback(appContext)
        if (capturer == null) {
            _callState.update {
                it.copy(
                    isCameraEnabled = false,
                    diagnosticError = lastCreateError?.toDiagnosticError(
                        featureName = "WebRTC_Call",
                        endpointOrSource = "WebRtcCallManager.createCameraCapturerWithFallback",
                    ) ?: diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "CameraCapturerUnavailable",
                        endpointOrSource = "WebRtcCallManager.createCameraCapturerWithFallback",
                        rawDetail = "Không tìm thấy hoặc không mở được thiết bị camera (Camera2 & Camera1 đều thất bại)",
                    ),
                )
            }
            return
        }

        runCatching {
            videoCapturer = capturer
            val helper = SurfaceTextureHelper.create("MeyinCamThread", eglCtx)
            surfaceTextureHelper = helper
            val vSrc = factory.createVideoSource(capturer.isScreencast)
            videoSource = vSrc
            capturer.initialize(helper, appContext, vSrc.capturerObserver)
            val vTrack = factory.createVideoTrack("SOULLINK_VIDEO_0", vSrc)
            vTrack.setEnabled(true)
            localVideoTrack = vTrack
            pc.addTrack(vTrack, listOf("SOULLINK_STREAM"))
            _callState.update { it.copy(localVideoTrack = vTrack, isCameraEnabled = true) }

            // Chỉ gọi startCapture(...) sau khi SurfaceViewRenderer (local preview) đã init(eglBaseContext, null)
            if (localPreviewRendererInitialized) {
                startCaptureSafely(capturer, appContext)
            } else {
                Log.i(TAG, "Local video track ready; deferring startCapture until SurfaceViewRenderer.init completes")
            }
        }.onFailure { err ->
            isCameraCapturing = false
            _callState.update {
                it.copy(
                    isCameraEnabled = false,
                    diagnosticError = err.toDiagnosticError(
                        featureName = "WebRTC_Call",
                        endpointOrSource = "WebRtcCallManager.attachLocalVideoTrack",
                    ),
                )
            }
        }
    }

    private fun startCaptureSafely(capturer: VideoCapturer, appContext: Context?) {
        runCatching {
            capturer.startCapture(CAPTURE_WIDTH, CAPTURE_HEIGHT, CAPTURE_FPS)
            isCameraCapturing = true
        }.onFailure { primaryErr ->
            isCameraCapturing = false
            Log.w(TAG, "startCapture failed (${primaryErr.message}); attempting camera switch/fallback")
            val camCapturer = capturer as? CameraVideoCapturer
            if (camCapturer != null) {
                runCatching {
                    camCapturer.switchCamera(
                        object : CameraVideoCapturer.CameraSwitchHandler {
                            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                                runCatching {
                                    camCapturer.startCapture(CAPTURE_WIDTH, CAPTURE_HEIGHT, CAPTURE_FPS)
                                    isCameraCapturing = true
                                }.onFailure { retryErr ->
                                    isCameraCapturing = false
                                    reportCameraCaptureFailure(retryErr)
                                }
                            }

                            override fun onCameraSwitchError(errorDescription: String?) {
                                isCameraCapturing = false
                                fallbackToCamera1AfterFailure(appContext, primaryErr, errorDescription)
                            }
                        },
                    )
                }.onFailure {
                    fallbackToCamera1AfterFailure(appContext, primaryErr, it.message)
                }
            } else {
                reportCameraCaptureFailure(primaryErr)
            }
        }
    }

    private fun fallbackToCamera1AfterFailure(
        appContext: Context?,
        primaryErr: Throwable,
        switchError: String?,
    ) {
        val ctx = appContext ?: run {
            reportCameraCaptureFailure(primaryErr)
            return
        }
        val helper = surfaceTextureHelper
        val vSrc = videoSource
        if (helper == null || vSrc == null) {
            reportCameraCaptureFailure(primaryErr)
            return
        }
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        val (cam1Capturer, cam1Err) = createCamera1Capturer(ctx)
        if (cam1Capturer == null) {
            val detail = buildString {
                append(primaryErr.message ?: "Camera2 startCapture thất bại")
                if (!switchError.isNullOrBlank()) append(" | switchCamera: $switchError")
                if (cam1Err?.message != null) append(" | Camera1: ${cam1Err.message}")
            }
            _callState.update {
                it.copy(
                    isCameraEnabled = false,
                    diagnosticError = diagnosticError(
                        featureName = "WebRTC_Call",
                        reason = "CameraCaptureFailed",
                        endpointOrSource = "CameraVideoCapturer.startCapture",
                        rawDetail = detail,
                    ),
                )
            }
            return
        }
        runCatching {
            videoCapturer = cam1Capturer
            cam1Capturer.initialize(helper, ctx, vSrc.capturerObserver)
            cam1Capturer.startCapture(CAPTURE_WIDTH, CAPTURE_HEIGHT, CAPTURE_FPS)
            isCameraCapturing = true
            Log.i(TAG, "Recovered camera capture via Camera1Enumerator fallback")
        }.onFailure { fallbackErr ->
            isCameraCapturing = false
            reportCameraCaptureFailure(fallbackErr)
        }
    }

    private fun reportCameraCaptureFailure(err: Throwable) {
        _callState.update {
            it.copy(
                isCameraEnabled = false,
                diagnosticError = err.toDiagnosticError(
                    featureName = "WebRTC_Call",
                    endpointOrSource = "CameraVideoCapturer.startCapture",
                ),
            )
        }
    }

    private fun buildCameraEventsHandler(): CameraVideoCapturer.CameraEventsHandler =
        object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(errorDescription: String?) {
                isCameraCapturing = false
                Log.e(TAG, "CameraEventsHandler.onCameraError: $errorDescription")
                _callState.update {
                    it.copy(
                        diagnosticError = diagnosticError(
                            featureName = "WebRTC_Call",
                            reason = "CameraHardwareError",
                            endpointOrSource = "CameraVideoCapturer.onCameraError",
                            rawDetail = errorDescription ?: "Thiết bị camera gặp lỗi hoặc đang bị ứng dụng khác chiếm dụng",
                        ),
                    )
                }
            }

            override fun onCameraDisconnected() {
                isCameraCapturing = false
                Log.w(TAG, "CameraEventsHandler.onCameraDisconnected")
                _callState.update {
                    it.copy(
                        diagnosticError = diagnosticError(
                            featureName = "WebRTC_Call",
                            reason = "CameraDisconnected",
                            endpointOrSource = "CameraVideoCapturer.onCameraDisconnected",
                            rawDetail = "Kết nối camera bị ngắt đột ngột",
                        ),
                    )
                }
            }

            override fun onCameraFreezed(errorDescription: String?) {
                Log.w(TAG, "CameraEventsHandler.onCameraFreezed: $errorDescription")
                _callState.update {
                    it.copy(
                        diagnosticError = diagnosticError(
                            featureName = "WebRTC_Call",
                            reason = "CameraFreezed",
                            endpointOrSource = "CameraVideoCapturer.onCameraFreezed",
                            rawDetail = errorDescription ?: "Luồng hình ảnh camera bị đứng khung hình",
                        ),
                    )
                }
            }

            override fun onCameraOpening(cameraName: String?) {
                Log.i(TAG, "CameraEventsHandler.onCameraOpening: $cameraName")
            }

            override fun onFirstFrameAvailable() {
                Log.i(TAG, "CameraEventsHandler.onFirstFrameAvailable")
            }

            override fun onCameraClosed() {
                isCameraCapturing = false
                Log.i(TAG, "CameraEventsHandler.onCameraClosed")
            }
        }

    private fun tryCreateFromEnumerator(enumerator: CameraEnumerator): Pair<VideoCapturer?, Throwable?> {
        val eventsHandler = buildCameraEventsHandler()
        var lastError: Throwable? = null
        val names = runCatching { enumerator.deviceNames }.getOrElse { err ->
            return null to err
        }
        // Ưu tiên camera trước, nếu lỗi/bận thì tự động fallback sang camera sau
        for (name in names) {
            if (runCatching { enumerator.isFrontFacing(name) }.getOrDefault(false)) {
                runCatching { enumerator.createCapturer(name, eventsHandler) }
                    .onSuccess { if (it != null) return it to null }
                    .onFailure { lastError = it }
            }
        }
        for (name in names) {
            if (!runCatching { enumerator.isFrontFacing(name) }.getOrDefault(true)) {
                runCatching { enumerator.createCapturer(name, eventsHandler) }
                    .onSuccess { if (it != null) return it to null }
                    .onFailure { lastError = it }
            }
        }
        return null to lastError
    }

    private fun createCamera1Capturer(appContext: Context): Pair<VideoCapturer?, Throwable?> {
        val textureResult = runCatching { tryCreateFromEnumerator(Camera1Enumerator(true)) }
            .getOrElse { null to it }
        if (textureResult.first != null) return textureResult
        return runCatching { tryCreateFromEnumerator(Camera1Enumerator(false)) }
            .getOrElse { null to it }
    }

    private fun createCameraCapturerWithFallback(appContext: Context): Pair<VideoCapturer?, Throwable?> {
        var lastError: Throwable? = null
        val camera2Supported = runCatching { Camera2Enumerator.isSupported(appContext) }.getOrDefault(false)
        if (camera2Supported) {
            val cam2Result = runCatching { tryCreateFromEnumerator(Camera2Enumerator(appContext)) }
                .getOrElse { null to it }
            if (cam2Result.first != null) return cam2Result
            lastError = cam2Result.second
            Log.w(TAG, "Camera2Enumerator unavailable/failed (${lastError?.message}); falling back to Camera1Enumerator")
        }
        val cam1Result = createCamera1Capturer(appContext)
        return cam1Result.first to (cam1Result.second ?: lastError)
    }

    private fun cancelIceRecoveryJob() {
        synchronized(iceLock) {
            iceRecoveryJob?.cancel()
            iceRecoveryJob = null
        }
    }

    private fun resetIceRecoveryState() {
        isMakingIceRestartOffer = false
        synchronized(iceLock) {
            iceRecoveryJob?.cancel()
            iceRecoveryJob = null
            latestIceState = null
            latestPeerState = null
        }
    }

    private fun triggerIceRecovery(
        callId: String,
        source: String,
        reason: String,
        rawDetail: String,
    ) {
        val currentStage = _callState.value.stage
        if (_callState.value.callId != callId || currentStage == WebRtcConnectionStage.ENDED) {
            return
        }

        val shouldStartTimer = synchronized(iceLock) {
            if (iceRecoveryJob?.isActive == true) {
                false
            } else {
                iceRecoveryJob = scope.launch {
                    delay(ICE_FAILURE_GRACE_MS)
                    val latestState = _callState.value
                    val iceRecovered = latestIceState == PeerConnection.IceConnectionState.CONNECTED ||
                        latestIceState == PeerConnection.IceConnectionState.COMPLETED
                    val peerRecovered = latestPeerState == PeerConnection.PeerConnectionState.CONNECTED
                    if (latestState.callId == callId &&
                        latestState.stage != WebRtcConnectionStage.ENDED &&
                        !iceRecovered &&
                        !peerRecovered
                    ) {
                        Log.w(
                            TAG,
                            "ICE recovery timed out after ${ICE_FAILURE_GRACE_MS}ms callId=$callId ice=$latestIceState peer=$latestPeerState",
                        )
                        CallAudioManager.playEndCallTone(callId)
                        val appContext = appContextRef
                        rtcExecutor.execute {
                            pendingIceCandidates.clear()
                            disposePeerResourcesOnly(preserveCallId = null)
                            _callState.update {
                                if (it.callId != callId) {
                                    it
                                } else {
                                    it.copy(
                                        stage = WebRtcConnectionStage.ENDED,
                                        diagnosticError = diagnosticError(
                                            featureName = "WebRTC_Call",
                                            reason = reason,
                                            endpointOrSource = source,
                                            rawDetail = rawDetail,
                                        ),
                                    )
                                }
                            }
                        }
                        if (appContext != null) {
                            stopCallAudioJob?.cancel()
                            stopCallAudioJob = scope.launch {
                                delay(450L)
                                CallAudioManager.stopCallAudio(appContext)
                            }
                        }
                    }
                }
                true
            }
        }

        if (shouldStartTimer) {
            Log.w(TAG, "ICE entered FAILED ($source) for callId=$callId; calling restartIce() + IceRestart offer with ${ICE_FAILURE_GRACE_MS}ms grace")
            _callState.update {
                if (it.callId != callId || it.stage == WebRtcConnectionStage.ENDED) {
                    it
                } else {
                    it.copy(stage = WebRtcConnectionStage.RECONNECTING)
                }
            }
            rtcExecutor.execute {
                val pc = peerConnection
                val state = _callState.value
                if (pc != null && state.callId == callId && state.stage != WebRtcConnectionStage.ENDED) {
                    val signalingState = pc.signalingState()
                    if (isMakingIceRestartOffer || signalingState != PeerConnection.SignalingState.STABLE) {
                        Log.i(
                            TAG,
                            "Skipping ICE restart offer due to ongoing negotiation callId=$callId signaling=$signalingState makingOffer=$isMakingIceRestartOffer",
                        )
                        return@execute
                    }
                    isMakingIceRestartOffer = true
                    runCatching {
                        pc.restartIce()
                        val iceRestartConstraints = MediaConstraints().apply {
                            mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
                            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                            mandatory.add(
                                MediaConstraints.KeyValuePair(
                                    "OfferToReceiveVideo",
                                    if (state.isVideoCall) "true" else "false",
                                ),
                            )
                        }
                        pc.createOffer(
                            object : SimpleSdpObserver("createIceRestartOffer") {
                                override fun onCreateSuccess(desc: SessionDescription?) {
                                    val rawOffer = desc ?: run {
                                        isMakingIceRestartOffer = false
                                        return
                                    }
                                    val offer = SessionDescription(
                                        rawOffer.type,
                                        preferWebRtcCodecs(rawOffer.description, state.isVideoCall),
                                    )
                                    pc.setLocalDescription(
                                        object : SimpleSdpObserver("setLocalIceRestartOffer") {
                                            override fun onSetSuccess() {
                                                // TODO(webrtc-signaling): Cần bổ sung signal riêng `SIGNAL_TYPE_ICE_RESTART` ("call_ice_restart")
                                                // trong rust-core (send_ws_call_ice_restart), backend-rust và CallSignalingClient.kt
                                                // để tránh dùng chung đường truyền với sendCallInvite (khi chưa nằm trong phạm vi file được sửa).
                                                Log.i(TAG, "Sending $SIGNAL_TYPE_ICE_RESTART Offer for callId=$callId (fallback transport: active call_invite)")
                                                CallSignalingClient.sendCallInvite(
                                                    targetUserId = state.peerId,
                                                    callId = callId,
                                                    isVideo = state.isVideoCall,
                                                    sdpOffer = offer.description,
                                                )
                                            }

                                            override fun onSetFailure(error: String?) {
                                                super.onSetFailure(error)
                                                isMakingIceRestartOffer = false
                                                Log.w(TAG, "setLocalIceRestartOffer failed for callId=$callId: $error")
                                            }
                                        },
                                        offer,
                                    )
                                }

                                override fun onCreateFailure(error: String?) {
                                    super.onCreateFailure(error)
                                    isMakingIceRestartOffer = false
                                    Log.w(TAG, "createIceRestartOffer failed for callId=$callId: $error")
                                }
                            },
                            iceRestartConstraints,
                        )
                    }.onFailure { err ->
                        isMakingIceRestartOffer = false
                        Log.w(TAG, "restartIce failed for callId=$callId: ${err.message}")
                    }
                }
            }
        }
    }

    private fun addRemoteIceCandidateSafely(pc: PeerConnection, ice: IceCandidate) {
        runCatching {
            val added = pc.addIceCandidate(ice)
            if (!added) {
                Log.w(TAG, "PeerConnection skipped remote ICE candidate (mid=${ice.sdpMid}, mline=${ice.sdpMLineIndex})")
            }
        }.onFailure { err ->
            Log.w(TAG, "PeerConnection.addIceCandidate failed (mid=${ice.sdpMid}): ${err.message}")
        }
    }

    private fun flushPendingIceCandidates(callId: String, pc: PeerConnection) {
        while (true) {
            val queued = synchronized(iceLock) {
                if (!remoteDescriptionSet || _callState.value.callId != callId || peerConnection !== pc) {
                    null
                } else {
                    pendingIceCandidates.remove(callId)
                }
            } ?: break
            if (queued.isEmpty()) continue
            Log.i(TAG, "Flushing ${queued.size} buffered remote ICE candidates for callId=$callId")
            queued.forEach { ice ->
                addRemoteIceCandidateSafely(pc, ice)
            }
        }
    }

    private fun disposePeerResourcesOnly(preserveCallId: String? = null) {
        isDisposingResources = true
        isMakingIceRestartOffer = false
        try {
            synchronized(iceLock) {
                remoteDescriptionSet = false
                iceRecoveryJob?.cancel()
                iceRecoveryJob = null
                latestIceState = null
                latestPeerState = null
                if (preserveCallId == null) {
                    pendingIceCandidates.clear()
                    pendingRemoteAnswer = null
                } else {
                    pendingIceCandidates.keys.removeAll { it != preserveCallId }
                    if (pendingRemoteAnswer?.first != preserveCallId) {
                        pendingRemoteAnswer = null
                    }
                }
            }

            localPreviewRendererInitialized = false
            isCameraCapturing = false

            val tracksToDetach = buildList {
                localVideoTrack?.let(::add)
                _callState.value.remoteVideoTrack?.let(::add)
            }

            _callState.update {
                it.copy(
                    localVideoTrack = null,
                    remoteVideoTrack = null,
                )
            }

            // Gỡ toàn bộ VideoSink và giải phóng SurfaceViewRenderer trước khi dispose track / EglBase.
            detachAllVideoSinksSynchronously(tracksToDetach)

            runCatching { videoCapturer?.stopCapture() }
            runCatching { videoCapturer?.dispose() }
            videoCapturer = null

            runCatching { localVideoTrack?.setEnabled(false) }
            runCatching { localVideoTrack?.dispose() }
            localVideoTrack = null

            runCatching { localAudioTrack?.setEnabled(false) }
            runCatching { localAudioTrack?.dispose() }
            localAudioTrack = null

            runCatching { videoSource?.dispose() }
            videoSource = null

            runCatching { audioSource?.dispose() }
            audioSource = null

            runCatching { surfaceTextureHelper?.dispose() }
            surfaceTextureHelper = null

            runCatching { peerConnection?.close() }
            runCatching { peerConnection?.dispose() }
            peerConnection = null

            runCatching { audioDeviceModule?.release() }
            audioDeviceModule = null

            runCatching { peerConnectionFactory?.dispose() }
            peerConnectionFactory = null

            runCatching { eglBase?.release() }
            eglBase = null
            _callState.update { it.copy(eglContext = null) }
        } finally {
            isDisposingResources = false
        }
    }

    /**
     * Ưu tiên codec `opus` (bật DTX + FEC để tiết kiệm băng thông & chống giật) cho âm thanh,
     * và ưu tiên `H265` / `HEVC` (nếu PeerConnection hỗ trợ) cho luồng video cuộc gọi.
     */
    private fun preferWebRtcCodecs(sdp: String, isVideoCall: Boolean): String {
        if (sdp.isBlank()) return sdp
        val lineSep = if (sdp.contains("\r\n")) "\r\n" else "\n"
        val lines = sdp.split(Regex("\r?\n")).toMutableList()

        // 1. Ưu tiên Opus cho m=audio và bật DTX/FEC
        val opusPts = findCodecPayloadTypes(lines, "opus")
        if (opusPts.isNotEmpty()) {
            reorderMediaLine(lines, "audio", opusPts)
            for (pt in opusPts) {
                upsertFmtpParams(
                    lines = lines,
                    payloadType = pt,
                    params = mapOf(
                        "usedtx" to "1",
                        "useinbandfec" to "1",
                        "maxaveragebitrate" to "32000",
                    ),
                )
            }
        }

        // 2. Ưu tiên H265/HEVC cho m=video nếu có trong SDP
        if (isVideoCall) {
            val h265Pts = findCodecPayloadTypes(lines, "H265") + findCodecPayloadTypes(lines, "HEVC")
            if (h265Pts.isNotEmpty()) {
                val rtxPts = findAssociatedRtxPayloadTypes(lines, h265Pts)
                reorderMediaLine(lines, "video", (h265Pts + rtxPts).distinct())
            }
        }

        return lines.joinToString(lineSep)
    }

    private fun findCodecPayloadTypes(lines: List<String>, codecName: String): List<String> {
        val regex = Regex("^a=rtpmap:(\\d+)\\s+${Regex.escape(codecName)}/", RegexOption.IGNORE_CASE)
        return lines.mapNotNull { line -> regex.find(line)?.groupValues?.getOrNull(1) }
    }

    private fun findAssociatedRtxPayloadTypes(lines: List<String>, targetPts: List<String>): List<String> {
        val targetSet = targetPts.toSet()
        val regex = Regex("^a=fmtp:(\\d+)\\s+.*apt=(\\d+)", RegexOption.IGNORE_CASE)
        return lines.mapNotNull { line ->
            val m = regex.find(line) ?: return@mapNotNull null
            if (m.groupValues[2] in targetSet) m.groupValues[1] else null
        }
    }

    private fun reorderMediaLine(lines: MutableList<String>, mediaType: String, preferredPts: List<String>) {
        val prefix = "m=$mediaType "
        val idx = lines.indexOfFirst { it.startsWith(prefix) }
        if (idx < 0) return
        val parts = lines[idx].split(" ").filter { it.isNotEmpty() }
        if (parts.size <= 3) return
        val header = parts.take(3)
        val existingPts = parts.drop(3)
        val preferredInLine = preferredPts.filter { it in existingPts }
        if (preferredInLine.isEmpty()) return
        val remaining = existingPts.filterNot { it in preferredInLine }
        lines[idx] = (header + preferredInLine + remaining).joinToString(" ")
    }

    private fun upsertFmtpParams(
        lines: MutableList<String>,
        payloadType: String,
        params: Map<String, String>,
    ) {
        val fmtpPrefix = "a=fmtp:$payloadType "
        val idx = lines.indexOfFirst { it.startsWith(fmtpPrefix) }
        if (idx >= 0) {
            var updated = lines[idx]
            for ((k, v) in params) {
                val paramRegex = Regex("(^|[;\\s])$k=[^;\\s]+")
                updated = if (paramRegex.containsMatchIn(updated)) {
                    paramRegex.replace(updated, "$1$k=$v")
                } else {
                    if (updated.endsWith(";")) "$updated$k=$v" else "$updated;$k=$v"
                }
            }
            lines[idx] = updated
        } else {
            val rtpmapIdx = lines.indexOfFirst { it.startsWith("a=rtpmap:$payloadType ") }
            val joined = params.entries.joinToString(";") { "${it.key}=${it.value}" }
            val newLine = "a=fmtp:$payloadType $joined"
            if (rtpmapIdx >= 0) {
                lines.add(rtpmapIdx + 1, newLine)
            } else {
                lines.add(newLine)
            }
        }
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            "%02d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }
}

private open class SimpleSdpObserver(private val tagName: String) : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription?) = Unit
    override fun onSetSuccess() = Unit
    override fun onCreateFailure(error: String?) {
        Log.w("WebRtcSdp", "$tagName onCreateFailure: $error")
    }

    override fun onSetFailure(error: String?) {
        Log.w("WebRtcSdp", "$tagName onSetFailure: $error")
    }
}
