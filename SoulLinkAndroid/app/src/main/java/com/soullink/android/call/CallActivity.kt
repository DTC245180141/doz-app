package com.soullink.android.call

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.soullink.android.service.CallForegroundService
import com.soullink.android.service.CallSessionStatus
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.createSoulLinkImageLoader
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.SoulLinkTheme
import kotlinx.coroutines.delay

/**
 * Activity toàn màn hình chuyên dụng cho Voice/Video Call, hỗ trợ bật sáng màn hình
 * và hiển thị trực tiếp trên màn hình khóa (`showWhenLocked="true"`, `turnScreenOn="true"`).
 */
class CallActivity : ComponentActivity() {

    private var callIdState by mutableStateOf("")
    private var peerIdState by mutableStateOf("")
    private var peerNameState by mutableStateOf("Cuộc gọi Meyin")
    private var peerAvatarState by mutableStateOf<String?>(null)
    private var isVideoCallState by mutableStateOf(false)
    private var isIncomingState by mutableStateOf(false)
    private var autoAnswerState by mutableStateOf(false)
    private var hasAnsweredCallForCleanup = false
    private var hasCleanedUpCall = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenPresentation()
        applyCallExtras(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        setContent {
            val coupleAccent = remember { SoulLinkPreferences.getCoupleAccent(applicationContext) }
            val permissionRequester = rememberCallPermissionRequester()
            val webRtcState by WebRtcCallManager.callState.collectAsState()
            val signalingDiagnosticError by CallSignalingClient.signalingDiagnosticError.collectAsState()
            val callDiagnosticError: AppDiagnosticError? =
                webRtcState.diagnosticError ?: signalingDiagnosticError

            var hasAnswered by remember(callIdState, isIncomingState) { mutableStateOf(!isIncomingState) }
            var isClosingCallScreen by remember(callIdState) { mutableStateOf(false) }
            hasAnsweredCallForCleanup = hasAnswered

            LaunchedEffect(isClosingCallScreen) {
                if (isClosingCallScreen) {
                    delay(1000L)
                    CallAudioManager.releaseToneGenerator()
                    finishAndRemoveTask()
                }
            }

            fun scheduleCloseCallScreen() {
                if (!isClosingCallScreen) {
                    isClosingCallScreen = true
                }
            }

            BackHandler(enabled = true) {
                if (isIncomingState && !hasAnswered) {
                    hasCleanedUpCall = true
                    WebRtcCallManager.endCall()
                    CallSignalingClient.declineIncomingCall(
                        context = applicationContext,
                        callId = callIdState,
                        peerId = peerIdState,
                    )
                    scheduleCloseCallScreen()
                } else {
                    moveTaskToBack(true)
                }
            }
            var elapsedSec by remember(callIdState) { mutableLongStateOf(0L) }
            var permissionSnapshot by remember {
                mutableStateOf(CallPermissionManager.checkPermissions(applicationContext))
            }

            LaunchedEffect(callIdState, isIncomingState) {
                CallSignalingClient.setActiveCallId(callIdState)
                if (isIncomingState && !hasAnswered) {
                    WebRtcCallManager.prepareIncomingCallUiState(
                        callId = callIdState,
                        peerId = peerIdState,
                        peerName = peerNameState,
                        peerAvatar = peerAvatarState,
                        isVideoCall = isVideoCallState,
                    )
                }
            }

            // Tự động đóng màn hình gọi sau 1 giây khi WebRTC chuyển sang ENDED (ví dụ FAILED hoặc Closed)
            LaunchedEffect(webRtcState.callId, webRtcState.stage) {
                Log.i("CallActivity", "WebRTC state observed callId=${webRtcState.callId} (ui=$callIdState) stage=${webRtcState.stage}")
                if (webRtcState.callId == callIdState &&
                    webRtcState.stage == WebRtcConnectionStage.ENDED &&
                    !isClosingCallScreen
                ) {
                    Log.w("CallActivity", "Closing CallActivity because WebRTC reached ENDED for callId=$callIdState err=${webRtcState.diagnosticError?.reason}")
                    hasCleanedUpCall = true
                    CallRingtoneController.stopRinging()
                    CallForegroundService.stopCallService(applicationContext)
                    scheduleCloseCallScreen()
                }
            }

            // Lắng nghe tín hiệu kết thúc/từ chối/bận để phát âm báo kết thúc & đóng sau 1 giây
            LaunchedEffect(callIdState) {
                CallSignalingClient.signalingEvents.collect { ev ->
                    if (ev.callId != callIdState) return@collect
                    Log.i("CallActivity", "Received signaling event=${ev::class.simpleName} callId=${ev.callId}")
                    when (ev) {
                        is CallSignalingEvent.Answer -> {
                            CallRingtoneController.stopRinging()
                            CallForegroundService.startCallService(
                                context = applicationContext,
                                callId = callIdState,
                                peerId = peerIdState,
                                peerName = peerNameState,
                                peerAvatar = peerAvatarState,
                                isVideoCall = isVideoCallState,
                                isIncoming = false,
                                status = CallSessionStatus.ACTIVE,
                            )
                        }
                        is CallSignalingEvent.Reject,
                        is CallSignalingEvent.End,
                        is CallSignalingEvent.Busy,
                        -> {
                            hasCleanedUpCall = true
                            WebRtcCallManager.endCall()
                            CallRingtoneController.stopRinging()
                            CallForegroundService.stopCallService(applicationContext)
                            scheduleCloseCallScreen()
                        }
                        is CallSignalingEvent.Invite,
                        is CallSignalingEvent.IceCandidate,
                        is CallSignalingEvent.IceRestart,
                        -> Unit
                    }
                }
            }

            // Bộ đếm thời gian cuộc gọi 00:00 khi WebRTC đã CONNECTED
            LaunchedEffect(webRtcState.stage, webRtcState.connectedAtMs) {
                if (webRtcState.stage == WebRtcConnectionStage.CONNECTED && webRtcState.connectedAtMs > 0L) {
                    while (true) {
                        elapsedSec = ((System.currentTimeMillis() - webRtcState.connectedAtMs) / 1000L)
                            .coerceAtLeast(0L)
                        delay(1000L)
                    }
                }
            }

            fun performAnswerCall() {
                if (hasAnswered) {
                    Log.d("CallActivity", "performAnswerCall ignored: already answered callId=$callIdState")
                    return
                }
                val mode = if (isVideoCallState) {
                    CallTriggerMode.VIDEO_CALL
                } else {
                    CallTriggerMode.INCOMING_CALL
                }
                permissionRequester.ensurePermissions(mode) { snap ->
                    permissionSnapshot = snap
                    if (snap.canStartCall(mode) && !hasAnswered) {
                        dismissKeyguardIfNeeded()
                        val offerSdp = CallSignalingClient.consumeIncomingOffer(callIdState)
                        Log.i("CallActivity", "Answering incoming callId=$callIdState hasOffer=${offerSdp.isNotBlank()}")
                        hasAnswered = true
                        CallForegroundService.startCallService(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                            peerName = peerNameState,
                            peerAvatar = peerAvatarState,
                            isVideoCall = isVideoCallState,
                            isIncoming = true,
                            status = CallSessionStatus.ACTIVE,
                            allowCameraFgs = isVideoCallState && snap.hasCamera,
                        )
                        CallSignalingClient.markIncomingCallAnswered(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                            peerName = peerNameState,
                            isVideo = isVideoCallState,
                            allowCameraFgs = isVideoCallState && snap.hasCamera,
                        )
                        WebRtcCallManager.acceptIncomingCall(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                            peerName = peerNameState,
                            peerAvatar = peerAvatarState,
                            isVideoCall = isVideoCallState,
                            sdpOffer = offerSdp,
                        )
                    }
                }
            }

            LaunchedEffect(callIdState, isVideoCallState, isIncomingState, autoAnswerState) {
                val triggerMode = when {
                    isVideoCallState -> CallTriggerMode.VIDEO_CALL
                    isIncomingState -> CallTriggerMode.INCOMING_CALL
                    else -> CallTriggerMode.VOICE_CALL
                }
                permissionRequester.ensurePermissions(triggerMode) { snapshot ->
                    permissionSnapshot = snapshot
                    if (autoAnswerState && isIncomingState && !hasAnswered && snapshot.canStartCall(triggerMode)) {
                        performAnswerCall()
                    } else if (!isIncomingState && snapshot.canStartCall(triggerMode)) {
                        CallForegroundService.startCallService(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                            peerName = peerNameState,
                            peerAvatar = peerAvatarState,
                            isVideoCall = isVideoCallState,
                            isIncoming = false,
                            status = CallSessionStatus.CONNECTING,
                            allowCameraFgs = isVideoCallState && snapshot.hasCamera,
                        )
                        if (isVideoCallState && snapshot.hasCamera) {
                            WebRtcCallManager.ensureLocalVideoCaptureStarted(applicationContext)
                        }
                    }
                }
            }

            val callImageLoader = remember(applicationContext) {
                createSoulLinkImageLoader(
                    applicationContext,
                    SoulLinkEngineProvider.get(applicationContext),
                )
            }

            SoulLinkTheme(
                dynamicColor = false,
                coupleAccent = coupleAccent,
            ) {
                CompositionLocalProvider(
                    LocalSoulLinkImageLoader provides callImageLoader,
                ) {
                    CallScreen(
                    peerName = peerNameState,
                    peerAvatar = peerAvatarState,
                    isVideoCall = isVideoCallState,
                    isIncomingPending = isIncomingState && !hasAnswered,
                    connectionStage = webRtcState.stage,
                    elapsedSec = elapsedSec,
                    isMuted = webRtcState.isMuted,
                    isSpeakerOn = webRtcState.isSpeakerOn,
                    isCameraEnabled = webRtcState.isCameraEnabled && permissionSnapshot.hasCamera,
                    hasMicrophonePermission = permissionSnapshot.hasRecordAudio,
                    eglContext = webRtcState.eglContext,
                    localVideoTrack = webRtcState.localVideoTrack,
                    remoteVideoTrack = webRtcState.remoteVideoTrack,
                    diagnosticError = callDiagnosticError,
                    onDismissDiagnosticError = { WebRtcCallManager.clearDiagnosticError() },
                    onLocalPreviewReady = { eglCtx -> WebRtcCallManager.notifyLocalPreviewRendererReady(eglCtx) },
                    onAcceptIncoming = { performAnswerCall() },
                    onRejectIncoming = {
                        hasCleanedUpCall = true
                        WebRtcCallManager.endCall()
                        CallSignalingClient.declineIncomingCall(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                        )
                        scheduleCloseCallScreen()
                    },
                    onToggleMute = { WebRtcCallManager.toggleMute() },
                    onToggleSpeaker = { WebRtcCallManager.toggleSpeaker(applicationContext) },
                    onToggleCamera = {
                        if (!permissionSnapshot.hasCamera) {
                            permissionRequester.ensurePermissions(CallTriggerMode.VIDEO_CALL) { snap ->
                                permissionSnapshot = snap
                                if (snap.hasCamera) {
                                    CallForegroundService.startCallService(
                                        context = applicationContext,
                                        callId = callIdState,
                                        peerId = peerIdState,
                                        peerName = peerNameState,
                                        peerAvatar = peerAvatarState,
                                        isVideoCall = isVideoCallState,
                                        isIncoming = isIncomingState,
                                        status = CallSessionStatus.ACTIVE,
                                        allowCameraFgs = true,
                                    )
                                    WebRtcCallManager.ensureLocalVideoCaptureStarted(applicationContext)
                                }
                            }
                        } else {
                            WebRtcCallManager.toggleCamera()
                        }
                    },
                    onSwitchCamera = { WebRtcCallManager.switchCamera() },
                    onEndCall = {
                        hasCleanedUpCall = true
                        val duration = if (webRtcState.connectedAtMs > 0L) {
                            ((System.currentTimeMillis() - webRtcState.connectedAtMs) / 1000L).coerceAtLeast(1L)
                        } else {
                            0L
                        }
                        WebRtcCallManager.endCall()
                        CallSignalingClient.endCurrentCall(
                            context = applicationContext,
                            callId = callIdState,
                            peerId = peerIdState,
                            durationSec = duration,
                        )
                        scheduleCloseCallScreen()
                    },
                )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        hasCleanedUpCall = false
        applyCallExtras(intent)
    }

    override fun onDestroy() {
        CallRingtoneController.stopRinging()
        if (isFinishing && !isChangingConfigurations && !hasCleanedUpCall) {
            val activeState = WebRtcCallManager.callState.value
            val isSameCallActive = CallSignalingClient.getActiveCallId() == callIdState ||
                (activeState.callId == callIdState &&
                    activeState.stage != WebRtcConnectionStage.IDLE &&
                    activeState.stage != WebRtcConnectionStage.ENDED)
            if (isSameCallActive) {
                hasCleanedUpCall = true
                val duration = if (activeState.connectedAtMs > 0L) {
                    ((System.currentTimeMillis() - activeState.connectedAtMs) / 1000L).coerceAtLeast(1L)
                } else {
                    0L
                }
                WebRtcCallManager.endCall()
                if (isIncomingState && !hasAnsweredCallForCleanup) {
                    CallSignalingClient.declineIncomingCall(
                        context = applicationContext,
                        callId = callIdState,
                        peerId = peerIdState,
                    )
                } else {
                    CallSignalingClient.endCurrentCall(
                        context = applicationContext,
                        callId = callIdState,
                        peerId = peerIdState,
                        durationSec = duration,
                    )
                }
                CallForegroundService.stopCallService(applicationContext)
            }
        }
        if (isFinishing && !isChangingConfigurations) {
            CallAudioManager.releaseToneGenerator()
        }
        super.onDestroy()
    }

    private fun configureLockScreenPresentation() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun dismissKeyguardIfNeeded() {
        val km = getSystemService(KeyguardManager::class.java) ?: return
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, null)
        }
    }

    private fun applyCallExtras(intent: Intent?) {
        callIdState = intent?.getStringExtra(CallForegroundService.EXTRA_CALL_ID)
            ?.takeIf { it.isNotBlank() }
            ?: "call_${System.currentTimeMillis()}"
        peerIdState = intent?.getStringExtra(CallForegroundService.EXTRA_PEER_ID).orEmpty()
        peerNameState = intent?.getStringExtra(CallForegroundService.EXTRA_PEER_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: "Cuộc gọi Meyin"
        peerAvatarState = intent?.getStringExtra(CallForegroundService.EXTRA_PEER_AVATAR)
        isVideoCallState = intent?.getBooleanExtra(CallForegroundService.EXTRA_IS_VIDEO, false) ?: false
        isIncomingState = intent?.getBooleanExtra(CallForegroundService.EXTRA_IS_INCOMING, false) ?: false
        autoAnswerState = intent?.getBooleanExtra(CallForegroundService.EXTRA_AUTO_ANSWER, false) ?: false
    }

    companion object {
        fun createIntent(
            context: Context,
            callId: String,
            peerId: String,
            peerName: String,
            peerAvatar: String? = null,
            isVideoCall: Boolean,
            isIncoming: Boolean,
            autoAnswer: Boolean = false,
        ): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(CallForegroundService.EXTRA_CALL_ID, callId)
            putExtra(CallForegroundService.EXTRA_PEER_ID, peerId)
            putExtra(CallForegroundService.EXTRA_PEER_NAME, peerName)
            putExtra(CallForegroundService.EXTRA_PEER_AVATAR, peerAvatar)
            putExtra(CallForegroundService.EXTRA_IS_VIDEO, isVideoCall)
            putExtra(CallForegroundService.EXTRA_IS_INCOMING, isIncoming)
            putExtra(CallForegroundService.EXTRA_AUTO_ANSWER, autoAnswer)
        }
    }
}
