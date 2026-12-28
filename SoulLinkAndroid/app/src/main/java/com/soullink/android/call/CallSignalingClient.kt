package com.soullink.android.call

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.soullink.android.service.CallForegroundService
import com.soullink.android.service.CallSessionStatus
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.soullink_core.CallSignalRecord
import uniffi.soullink_core.SoulLinkEngine
import java.util.concurrent.atomic.AtomicReference

/**
 * Sự kiện WebRTC Signaling nhận từ WebSocket toàn cục của SoulLink.
 */
sealed interface CallSignalingEvent {
    val callId: String

    data class Invite(
        override val callId: String,
        val callerId: String,
        val callerName: String,
        val callerAvatar: String?,
        val isVideo: Boolean,
        val sdpOffer: String,
    ) : CallSignalingEvent

    data class Answer(
        override val callId: String,
        val responderId: String,
        val sdpAnswer: String,
    ) : CallSignalingEvent

    data class IceCandidate(
        override val callId: String,
        val senderId: String,
        val candidate: String,
        val sdpMid: String?,
        val sdpMlineIndex: Int,
    ) : CallSignalingEvent

    data class IceRestart(
        override val callId: String,
        val senderId: String,
        val sdpOffer: String,
    ) : CallSignalingEvent

    data class Reject(
        override val callId: String,
        val senderId: String,
        val durationSec: Long,
    ) : CallSignalingEvent

    data class End(
        override val callId: String,
        val senderId: String,
        val durationSec: Long,
    ) : CallSignalingEvent

    data class Busy(
        override val callId: String,
        val senderId: String,
        val durationSec: Long,
    ) : CallSignalingEvent
}

data class IncomingCallInvitation(
    val callId: String,
    val callerId: String,
    val callerName: String,
    val callerAvatar: String?,
    val isVideo: Boolean,
    val sdpOffer: String,
    val receivedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Bộ điều khiển nhạc chuông & rung khi có cuộc gọi đến (tôn trọng chế độ Chuông / Rung / Im lặng của máy).
 */
object CallRingtoneController {
    private const val TAG = "CallRingtoneCtrl"
    private val lock = Any()
    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null

    fun startRinging(context: Context) {
        val appContext = context.applicationContext
        stopRinging()

        val audioManager = appContext.getSystemService(AudioManager::class.java)
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) {
            return
        }

        synchronized(lock) {
            if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                runCatching {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    val ringtone = RingtoneManager.getRingtone(appContext, uri)
                    ringtone?.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    ringtone?.isLooping = true
                    ringtone?.play()
                    activeRingtone = ringtone
                }.onFailure { err ->
                    Log.w(TAG, "Unable to play call ringtone: ${err.message}")
                }
            }

            runCatching {
                val vibrator = appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
                if (vibrator?.hasVibrator() == true) {
                    val pattern = longArrayOf(0L, 700L, 500L)
                    val effect = VibrationEffect.createWaveform(pattern, 0)
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_RINGTONE)
                        .build()
                    vibrator.vibrate(effect, attrs)
                    activeVibrator = vibrator
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to vibrate for incoming call: ${err.message}")
            }
        }
    }

    fun stopRinging() {
        synchronized(lock) {
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
            runCatching { activeVibrator?.cancel() }
            activeVibrator = null
        }
    }
}

/**
 * Trung tâm nhận & gửi tín hiệu WebRTC Signaling (`call_invite`, `call_answer`,
 * `call_ice_candidate`, `call_reject`, `call_end`, `call_busy`) qua WebSocket toàn cục.
 */
object CallSignalingClient {
    private const val TAG = "CallSignalingClient"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineRef = AtomicReference<SoulLinkEngine?>(null)
    @Volatile
    private var appContextRef: Context? = null

    private val _signalingEvents = MutableSharedFlow<CallSignalingEvent>(extraBufferCapacity = 256)
    val signalingEvents: SharedFlow<CallSignalingEvent> = _signalingEvents.asSharedFlow()

    // Hàng đợi tuần tự không giới hạn đảm bảo không rơi gói Offer/Answer/ICE/Hangup
    private val signalingEmitQueue = Channel<CallSignalingEvent>(Channel.UNLIMITED).also { queue ->
        ioScope.launch {
            for (ev in queue) {
                _signalingEvents.emit(ev)
            }
        }
    }

    private fun enqueueSignalingEvent(event: CallSignalingEvent) {
        if (!signalingEmitQueue.trySend(event).isSuccess) {
            ioScope.launch {
                _signalingEvents.emit(event)
            }
        }
    }

    private val _incomingInvitation = MutableStateFlow<IncomingCallInvitation?>(null)
    val incomingInvitation: StateFlow<IncomingCallInvitation?> = _incomingInvitation.asStateFlow()

    private val _signalingDiagnosticError = MutableStateFlow<AppDiagnosticError?>(null)
    val signalingDiagnosticError: StateFlow<AppDiagnosticError?> = _signalingDiagnosticError.asStateFlow()

    fun clearDiagnosticError() {
        _signalingDiagnosticError.value = null
    }

    fun registerEngine(engine: SoulLinkEngine, context: Context? = null) {
        engineRef.set(engine)
        if (context != null) {
            appContextRef = context.applicationContext
        }
    }

    private fun resolveEngine(): SoulLinkEngine? {
        engineRef.get()?.let { return it }
        val ctx = appContextRef ?: return null
        return runCatching { SoulLinkEngineProvider.get(ctx) }
            .getOrNull()
            ?.also { engineRef.compareAndSet(null, it) }
    }

    fun setActiveCallId(callId: String?) {
        val normalized = callId?.takeIf { it.isNotBlank() }
        engineRef.get()?.let { eng ->
            runCatching { eng.setActiveCallId(normalized) }
        }
    }

    fun getActiveCallId(): String? =
        engineRef.get()?.let { eng -> runCatching { eng.getActiveCallId() }.getOrNull() }

    fun consumeIncomingOffer(callId: String): String {
        val fromRust = engineRef.get()?.let { eng ->
            runCatching { eng.consumeIncomingCallOffer(callId) }.getOrNull()
        }
        if (!fromRust.isNullOrBlank()) return fromRust
        val current = _incomingInvitation.value
        return if (current != null && current.callId == callId) {
            current.sdpOffer
        } else {
            ""
        }
    }

    /**
     * Xử lý sự kiện `CoreEvent.CallSignalingReceived` đẩy trực tiếp từ Rust `realtime::call_machine`.
     * Rust đã xử lý state machine `active_call_id` và tự động gửi `CALL_BUSY` nếu đang bận cuộc gọi khác.
     */
    fun handleCoreCallSignal(
        context: Context,
        engine: SoulLinkEngine,
        signal: CallSignalRecord,
        autoBusySent: Boolean,
    ) {
        val appContext = context.applicationContext
        registerEngine(engine, appContext)
        Log.i(
            TAG,
            "handleCoreCallSignal type=${signal.signalType} callId=${signal.callId} peerId=${signal.peerId} isVideo=${signal.isVideo} autoBusy=$autoBusySent",
        )

        when (signal.signalType.lowercase()) {
            "call_invite" -> {
                if (autoBusySent) {
                    Log.i(TAG, "Rust CallStateMachine auto-sent CALL_BUSY for call ${signal.callId}")
                    return
                }
                if (WebRtcCallManager.isCallActiveOrConnecting(signal.callId)) {
                    WebRtcCallManager.onRemoteOffer(
                        callId = signal.callId,
                        peerId = signal.peerId,
                        sdpOffer = signal.sdp.orEmpty(),
                    )
                    return
                }

                val callerName = signal.peerName?.takeIf { it.isNotBlank() }
                    ?: "Người dùng Meyin"
                val invitation = IncomingCallInvitation(
                    callId = signal.callId,
                    callerId = signal.peerId,
                    callerName = callerName,
                    callerAvatar = signal.peerAvatar,
                    isVideo = signal.isVideo,
                    sdpOffer = signal.sdp.orEmpty(),
                )
                _incomingInvitation.value = invitation

                CallRingtoneController.startRinging(appContext)
                CallForegroundService.showIncomingCallNotification(
                    context = appContext,
                    callId = invitation.callId,
                    peerId = invitation.callerId,
                    peerName = invitation.callerName,
                    peerAvatar = invitation.callerAvatar,
                    isVideoCall = invitation.isVideo,
                )

                // Mở giao diện Cuộc gọi đến (IncomingCallScreen bên trong CallActivity)
                val launchIntent = CallActivity.createIntent(
                    context = appContext,
                    callId = invitation.callId,
                    peerId = invitation.callerId,
                    peerName = invitation.callerName,
                    peerAvatar = invitation.callerAvatar,
                    isVideoCall = invitation.isVideo,
                    isIncoming = true,
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                runCatching { appContext.startActivity(launchIntent) }
                    .onFailure { err ->
                        Log.w(TAG, "Direct launch of CallActivity blocked by OS (FSI notification active): ${err.message}")
                        _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "CallActivity.startActivity")
                    }

                enqueueSignalingEvent(
                    CallSignalingEvent.Invite(
                        callId = invitation.callId,
                        callerId = invitation.callerId,
                        callerName = invitation.callerName,
                        callerAvatar = invitation.callerAvatar,
                        isVideo = invitation.isVideo,
                        sdpOffer = invitation.sdpOffer,
                    ),
                )
            }
            "call_answer" -> {
                CallRingtoneController.stopRinging()
                WebRtcCallManager.onRemoteAnswer(signal.callId, signal.sdp.orEmpty())
                enqueueSignalingEvent(
                    CallSignalingEvent.Answer(
                        callId = signal.callId,
                        responderId = signal.peerId,
                        sdpAnswer = signal.sdp.orEmpty(),
                    ),
                )
            }
            "call_ice_candidate" -> {
                WebRtcCallManager.onRemoteIceCandidate(
                    callId = signal.callId,
                    candidateSdp = signal.candidate.orEmpty(),
                    sdpMid = signal.sdpMid,
                    sdpMlineIndex = signal.sdpMlineIndex ?: 0,
                )
                enqueueSignalingEvent(
                    CallSignalingEvent.IceCandidate(
                        callId = signal.callId,
                        senderId = signal.peerId,
                        candidate = signal.candidate.orEmpty(),
                        sdpMid = signal.sdpMid,
                        sdpMlineIndex = signal.sdpMlineIndex ?: 0,
                    ),
                )
            }
            "call_ice_restart" -> {
                val restartOffer = signal.sdp.orEmpty()
                if (restartOffer.isNotBlank() && WebRtcCallManager.isCallActiveOrConnecting(signal.callId)) {
                    WebRtcCallManager.onRemoteOffer(
                        callId = signal.callId,
                        peerId = signal.peerId,
                        sdpOffer = restartOffer,
                    )
                }
                enqueueSignalingEvent(
                    CallSignalingEvent.IceRestart(
                        callId = signal.callId,
                        senderId = signal.peerId,
                        sdpOffer = restartOffer,
                    ),
                )
            }
            "call_reject" -> {
                if (!isTerminalSignalForCurrentCall(signal.callId)) {
                    Log.i(TAG, "Ignoring call_reject for non-active callId=${signal.callId}")
                    return
                }
                if (isWebRtcActiveForCall(signal.callId)) {
                    WebRtcCallManager.endCall()
                }
                clearSessionIfMatching(appContext, signal.callId)
                enqueueSignalingEvent(
                    CallSignalingEvent.Reject(
                        callId = signal.callId,
                        senderId = signal.peerId,
                        durationSec = signal.durationSec.toLong(),
                    ),
                )
            }
            "call_end" -> {
                if (!isTerminalSignalForCurrentCall(signal.callId)) {
                    Log.i(TAG, "Ignoring call_end for non-active callId=${signal.callId}")
                    return
                }
                if (isWebRtcActiveForCall(signal.callId)) {
                    WebRtcCallManager.endCall()
                }
                clearSessionIfMatching(appContext, signal.callId)
                enqueueSignalingEvent(
                    CallSignalingEvent.End(
                        callId = signal.callId,
                        senderId = signal.peerId,
                        durationSec = signal.durationSec.toLong(),
                    ),
                )
            }
            "call_busy" -> {
                if (!isTerminalSignalForCurrentCall(signal.callId)) {
                    Log.i(TAG, "Ignoring call_busy for non-active callId=${signal.callId}")
                    return
                }
                if (isWebRtcActiveForCall(signal.callId)) {
                    WebRtcCallManager.endCall()
                }
                clearSessionIfMatching(appContext, signal.callId)
                enqueueSignalingEvent(
                    CallSignalingEvent.Busy(
                        callId = signal.callId,
                        senderId = signal.peerId,
                        durationSec = signal.durationSec.toLong(),
                    ),
                )
            }
        }
    }

    fun markIncomingCallAnswered(
        context: Context,
        callId: String,
        peerId: String,
        peerName: String,
        isVideo: Boolean,
        allowCameraFgs: Boolean = true,
    ) {
        val appContext = context.applicationContext
        appContextRef = appContext
        Log.i(TAG, "MeyinWebRTC markIncomingCallAnswered callId=$callId peerId=$peerId isVideo=$isVideo allowCam=$allowCameraFgs")
        CallRingtoneController.stopRinging()
        setActiveCallId(callId)
        CallForegroundService.startCallService(
            context = appContext,
            callId = callId,
            peerId = peerId,
            peerName = peerName,
            isVideoCall = isVideo,
            isIncoming = false,
            status = CallSessionStatus.ACTIVE,
            allowCameraFgs = allowCameraFgs,
        )
    }

    fun declineIncomingCall(
        context: Context,
        callId: String,
        peerId: String,
        emitLocalEvent: Boolean = false,
    ) {
        if (peerId.isNotBlank() && callId.isNotBlank()) {
            sendCallReject(peerId, callId, 0L)
        }
        clearSessionIfMatching(context.applicationContext, callId)
        if (emitLocalEvent && callId.isNotBlank()) {
            enqueueSignalingEvent(
                CallSignalingEvent.Reject(
                    callId = callId,
                    senderId = peerId,
                    durationSec = 0L,
                ),
            )
        }
    }

    fun endCurrentCall(
        context: Context,
        callId: String,
        peerId: String,
        durationSec: Long,
        emitLocalEvent: Boolean = false,
    ) {
        if (peerId.isNotBlank() && callId.isNotBlank()) {
            sendCallEnd(peerId, callId, durationSec)
        }
        clearSessionIfMatching(context.applicationContext, callId)
        if (emitLocalEvent && callId.isNotBlank()) {
            enqueueSignalingEvent(
                CallSignalingEvent.End(
                    callId = callId,
                    senderId = peerId,
                    durationSec = durationSec,
                ),
            )
        }
    }

    fun sendCallInvite(
        targetUserId: String,
        callId: String,
        isVideo: Boolean,
        sdpOffer: String,
    ) {
        val engine = resolveEngine()
        if (engine == null) {
            Log.e(TAG, "sendCallInvite aborted: Meyin engine not initialized (callId=$callId)")
            return
        }
        ioScope.launch {
            Log.i(TAG, "Sending CallInvite callId=$callId target=$targetUserId isVideo=$isVideo sdpLen=${sdpOffer.length}")
            runCatching {
                engine.sendWsCallInvite(targetUserId, callId, isVideo, sdpOffer)
            }.onSuccess {
                Log.i(TAG, "Sent CallInvite OK callId=$callId")
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallInvite failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_invite")
            }
        }
    }

    fun sendCallAnswer(targetUserId: String, callId: String, sdpAnswer: String) {
        val engine = resolveEngine()
        if (engine == null) {
            Log.e(TAG, "sendCallAnswer aborted: Meyin engine not initialized (callId=$callId)")
            return
        }
        ioScope.launch {
            Log.i(TAG, "Sending CallAnswer callId=$callId target=$targetUserId sdpLen=${sdpAnswer.length}")
            runCatching {
                engine.sendWsCallAnswer(targetUserId, callId, sdpAnswer)
            }.onSuccess {
                Log.i(TAG, "Sent CallAnswer OK callId=$callId")
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallAnswer failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_answer")
            }
        }
    }

    fun sendCallIceCandidate(
        targetUserId: String,
        callId: String,
        candidate: String,
        sdpMid: String?,
        sdpMlineIndex: Int,
    ) {
        val engine = resolveEngine() ?: return
        ioScope.launch {
            Log.d(TAG, "Sending CallIceCandidate callId=$callId sdpMid=$sdpMid mline=$sdpMlineIndex")
            runCatching {
                engine.sendWsCallIceCandidate(targetUserId, callId, candidate, sdpMid, sdpMlineIndex)
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallIceCandidate failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_ice_candidate")
            }
        }
    }

    fun sendCallIceRestart(
        targetUserId: String,
        callId: String,
        sdpOffer: String,
    ) {
        val engine = resolveEngine()
        if (engine == null) {
            Log.e(TAG, "sendCallIceRestart aborted: Meyin engine not initialized (callId=$callId)")
            return
        }
        ioScope.launch {
            Log.i(TAG, "Sending CallIceRestart callId=$callId target=$targetUserId sdpLen=${sdpOffer.length}")
            runCatching {
                engine.sendWsCallIceRestart(targetUserId, callId, sdpOffer)
            }.onSuccess {
                Log.i(TAG, "Sent CallIceRestart OK callId=$callId")
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallIceRestart failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_ice_restart")
            }
        }
    }

    fun sendCallReject(targetUserId: String, callId: String, durationSec: Long = 0L) {
        val engine = resolveEngine() ?: return
        ioScope.launch {
            Log.i(TAG, "Sending CallReject callId=$callId target=$targetUserId")
            runCatching {
                engine.sendWsCallReject(targetUserId, callId, durationSec.coerceAtLeast(0L).toULong())
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallReject failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_reject")
            }
        }
    }

    fun sendCallEnd(targetUserId: String, callId: String, durationSec: Long) {
        val engine = resolveEngine() ?: return
        ioScope.launch {
            Log.i(TAG, "Sending CallEnd callId=$callId target=$targetUserId durationSec=$durationSec")
            runCatching {
                engine.sendWsCallEnd(targetUserId, callId, durationSec.coerceAtLeast(0L).toULong())
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallEnd failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_end")
            }
        }
    }

    fun sendCallBusy(targetUserId: String, callId: String, durationSec: Long = 0L) {
        val engine = resolveEngine() ?: return
        ioScope.launch {
            Log.i(TAG, "Sending CallBusy callId=$callId target=$targetUserId")
            runCatching {
                engine.sendWsCallBusy(targetUserId, callId, durationSec.coerceAtLeast(0L).toULong())
            }.onFailure { err ->
                Log.w(TAG, "sendWsCallBusy failed for callId=$callId: ${err.message}")
                _signalingDiagnosticError.value = err.toDiagnosticError("WebRTC_Call", "rust-core::send_ws_call_busy")
            }
        }
    }

    private fun isWebRtcActiveForCall(callId: String): Boolean {
        val cleanSignalId = callId.trim()
        if (cleanSignalId.isEmpty()) return false
        val rtcState = WebRtcCallManager.callState.value
        return rtcState.callId == cleanSignalId &&
            rtcState.stage != WebRtcConnectionStage.IDLE &&
            rtcState.stage != WebRtcConnectionStage.ENDED
    }

    private fun isTerminalSignalForCurrentCall(callId: String): Boolean {
        val cleanSignalId = callId.trim()
        if (cleanSignalId.isEmpty()) return false
        val rtcState = WebRtcCallManager.callState.value
        val activeRtcCallId = rtcState.callId.takeIf {
            it.isNotBlank() &&
                rtcState.stage != WebRtcConnectionStage.IDLE &&
                rtcState.stage != WebRtcConnectionStage.ENDED
        }
        val activeMachineCallId = getActiveCallId()?.takeIf { it.isNotBlank() }
        val pendingInviteCallId = _incomingInvitation.value?.callId?.takeIf { it.isNotBlank() }

        if (activeRtcCallId != null) {
            return activeRtcCallId == cleanSignalId
        }
        if (activeMachineCallId != null && activeMachineCallId != cleanSignalId) {
            return false
        }
        if (pendingInviteCallId != null) {
            return pendingInviteCallId == cleanSignalId
        }
        return true
    }

    private fun clearSessionIfMatching(context: Context, callId: String) {
        val active = getActiveCallId()
        if (active == null || active == callId) {
            setActiveCallId(null)
            _incomingInvitation.value = null
            CallRingtoneController.stopRinging()
            CallForegroundService.stopCallService(context)
        }
    }
}
