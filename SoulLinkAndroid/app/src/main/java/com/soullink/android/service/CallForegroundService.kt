package com.soullink.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.soullink.android.call.CallActivity
import com.soullink.android.call.CallSignalingClient
import com.soullink.android.call.WebRtcCallManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CallSessionStatus {
    IDLE,
    RINGING_INCOMING,
    CONNECTING,
    ACTIVE,
}

data class ActiveCallNotificationState(
    val callId: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val peerAvatar: String? = null,
    val isVideoCall: Boolean = false,
    val isIncoming: Boolean = false,
    val status: CallSessionStatus = CallSessionStatus.IDLE,
)

/**
 * Foreground Service chuyên dụng (`foregroundServiceType="microphone|camera"`) duy trì kết nối
 * WebRTC Voice/Video Call khi tắt màn hình hoặc chuyển sang ứng dụng khác, đồng thời phát thông báo
 * `IMPORTANCE_HIGH` + `FullScreenIntent` cho cuộc gọi đến và CallStyle Notification cho cuộc gọi đang diễn ra.
 */
class CallForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureCallNotificationChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DECLINE_CALL -> {
                handleCallAction(
                    context = applicationContext,
                    action = ACTION_DECLINE_CALL,
                    callIdExtra = intent.getStringExtra(EXTRA_CALL_ID),
                    peerIdExtra = intent.getStringExtra(EXTRA_PEER_ID),
                )
                clearSessionAndStop(startId)
                return START_NOT_STICKY
            }
            ACTION_END_CALL -> {
                handleCallAction(
                    context = applicationContext,
                    action = ACTION_END_CALL,
                    callIdExtra = intent.getStringExtra(EXTRA_CALL_ID),
                    peerIdExtra = intent.getStringExtra(EXTRA_PEER_ID),
                )
                clearSessionAndStop(startId)
                return START_NOT_STICKY
            }
            ACTION_START_CALL,
            ACTION_UPDATE_CALL,
            null,
            -> {
                val callId = intent?.getStringExtra(EXTRA_CALL_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?: _callState.value.callId.ifBlank { "call_${System.currentTimeMillis()}" }
                val peerId = intent?.getStringExtra(EXTRA_PEER_ID)
                    ?: _callState.value.peerId
                val peerName = intent?.getStringExtra(EXTRA_PEER_NAME)
                    ?.takeIf { it.isNotBlank() }
                    ?: _callState.value.peerName.ifBlank { "Cuộc gọi Meyin" }
                val peerAvatar = intent?.getStringExtra(EXTRA_PEER_AVATAR)
                    ?: _callState.value.peerAvatar
                val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, _callState.value.isVideoCall)
                    ?: _callState.value.isVideoCall
                val isIncoming = intent?.getBooleanExtra(EXTRA_IS_INCOMING, false) ?: false
                val allowCameraFgs = intent?.getBooleanExtra(EXTRA_ALLOW_CAMERA_FGS, true) ?: true
                val statusName = intent?.getStringExtra(EXTRA_CALL_STATUS)
                val status = statusName
                    ?.let { name -> runCatching { CallSessionStatus.valueOf(name) }.getOrNull() }
                    ?: if (isIncoming) CallSessionStatus.RINGING_INCOMING else CallSessionStatus.ACTIVE

                val nextState = ActiveCallNotificationState(
                    callId = callId,
                    peerId = peerId,
                    peerName = peerName,
                    peerAvatar = peerAvatar,
                    isVideoCall = isVideo,
                    isIncoming = isIncoming,
                    status = status,
                )

                val fgsType = resolveForegroundServiceType(this, isVideo, allowCameraFgs)
                if (fgsType == 0) {
                    Log.w(TAG, "Missing microphone/camera runtime permission for CallForegroundService; posting notification without FGS promotion")
                    getSystemService(NotificationManager::class.java)
                        ?.notify(NOTIFICATION_ID, buildCallNotification(this, nextState))
                    stopSelf()
                    return START_NOT_STICKY
                }

                _callState.value = nextState
                acquireCallWakeLock()

                val notification = buildCallNotification(this, nextState)
                try {
                    startForeground(NOTIFICATION_ID, notification, fgsType)
                } catch (err: Exception) {
                    Log.e(TAG, "Failed to promote CallForegroundService to foreground: ${err.message}", err)
                    // Fallback trên Android 14+: vẫn hiển thị Notification trực tiếp để không làm rớt cuộc gọi
                    runCatching {
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, notification)
                    }
                    releaseCallWakeLock()
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "CallForegroundService timed out (startId=$startId, fgsType=$fgsType); stopping cleanly")
        clearSessionAndStop(startId)
    }

    override fun onDestroy() {
        releaseCallWakeLock()
        _callState.value = ActiveCallNotificationState()
        super.onDestroy()
    }

    private fun clearSessionAndStop(startId: Int? = null) {
        _callState.value = ActiveCallNotificationState()
        releaseCallWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    /**
     * BroadcastReceiver xử lý nút Từ chối / Kết thúc cuộc gọi từ Notification mà không phải
     * gọi `PendingIntent.getService` từ nền (tránh `ForegroundServiceStartNotAllowedException`
     * trên Android 14/15/16).
     */
    class CallActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action != ACTION_DECLINE_CALL && action != ACTION_END_CALL) return
            val appContext = context.applicationContext
            handleCallAction(
                context = appContext,
                action = action,
                callIdExtra = intent.getStringExtra(EXTRA_CALL_ID),
                peerIdExtra = intent.getStringExtra(EXTRA_PEER_ID),
            )
            _callState.value = ActiveCallNotificationState()
            appContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
            runCatching {
                appContext.stopService(Intent(appContext, CallForegroundService::class.java))
            }
        }
    }

    private fun acquireCallWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        runCatching {
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Meyin:CallForegroundWakeLock",
            ).apply {
                setReferenceCounted(false)
                acquire(MAX_CALL_WAKELOCK_MS)
            }
        }
    }

    private fun releaseCallWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "CallForegroundService"
        private const val INCOMING_CHANNEL_ID = "soullink_calls"
        private const val LEGACY_INCOMING_CHANNEL_ID = "soullink_incoming_call"
        private const val ONGOING_CHANNEL_ID = "soullink_ongoing_call"
        private const val NOTIFICATION_ID = 4201
        private const val MAX_CALL_WAKELOCK_MS = 3L * 60L * 60L * 1000L // tối đa 3 giờ

        const val ACTION_START_CALL = "com.soullink.android.service.ACTION_START_CALL"
        const val ACTION_UPDATE_CALL = "com.soullink.android.service.ACTION_UPDATE_CALL"
        const val ACTION_END_CALL = "com.soullink.android.service.ACTION_END_CALL"
        const val ACTION_DECLINE_CALL = "com.soullink.android.service.ACTION_DECLINE_CALL"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_PEER_ID = "extra_peer_id"
        const val EXTRA_PEER_NAME = "extra_peer_name"
        const val EXTRA_PEER_AVATAR = "extra_peer_avatar"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_IS_INCOMING = "extra_is_incoming"
        const val EXTRA_CALL_STATUS = "extra_call_status"
        const val EXTRA_AUTO_ANSWER = "extra_auto_answer"
        const val EXTRA_ALLOW_CAMERA_FGS = "extra_allow_camera_fgs"

        private val _callState = MutableStateFlow(ActiveCallNotificationState())
        val callState: StateFlow<ActiveCallNotificationState> = _callState.asStateFlow()

        internal fun handleCallAction(
            context: Context,
            action: String,
            callIdExtra: String?,
            peerIdExtra: String?,
        ) {
            val activeWebRtc = WebRtcCallManager.callState.value
            val callId = callIdExtra.orEmpty()
                .ifBlank { _callState.value.callId.ifBlank { activeWebRtc.callId } }
            val peerId = peerIdExtra.orEmpty()
                .ifBlank { _callState.value.peerId.ifBlank { activeWebRtc.peerId } }
            when (action) {
                ACTION_DECLINE_CALL -> {
                    Log.i(TAG, "User declined incoming call $callId from notification")
                    WebRtcCallManager.endCall()
                    CallSignalingClient.declineIncomingCall(
                        context = context,
                        callId = callId,
                        peerId = peerId,
                        emitLocalEvent = true,
                    )
                }
                ACTION_END_CALL -> {
                    val durationSec = if (activeWebRtc.connectedAtMs > 0L) {
                        ((System.currentTimeMillis() - activeWebRtc.connectedAtMs) / 1000L).coerceAtLeast(1L)
                    } else {
                        0L
                    }
                    Log.i(TAG, "Received ACTION_END_CALL from notification or UI for $callId")
                    WebRtcCallManager.endCall()
                    CallSignalingClient.endCurrentCall(
                        context = context,
                        callId = callId,
                        peerId = peerId,
                        durationSec = durationSec,
                        emitLocalEvent = true,
                    )
                }
            }
        }

        /**
         * Tính toán động `foregroundServiceType` phù hợp với quyền Runtime hiện có trên Android 14+
         * để không gặp `SecurityException` khi người dùng chỉ cấp Micro cho cuộc gọi thoại hoặc khi
         * nhận cuộc gọi đến từ nền (chưa mở `CallActivity` lên foreground -> chỉ dùng `MICROPHONE`).
         */
        fun resolveForegroundServiceType(
            context: Context,
            isVideoCall: Boolean,
            allowCameraFgs: Boolean = true,
        ): Int {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            val hasCam = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            val hasManageOwnCalls = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.MANAGE_OWN_CALLS,
            ) == PackageManager.PERMISSION_GRANTED

            var type = 0
            if (hasMic) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (isVideoCall && allowCameraFgs && hasCam) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (hasManageOwnCalls) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            }
            Log.i(
                TAG,
                "MeyinCallFGS resolveType isVideo=$isVideoCall allowCam=$allowCameraFgs hasMic=$hasMic hasCam=$hasCam hasPhoneCall=$hasManageOwnCalls -> fgsType=$type",
            )
            return type
        }

        /**
         * Hiển thị Notification cuộc gọi đến ưu tiên cao (`IMPORTANCE_HIGH` + `FullScreenIntent`)
         * ngay khi nhận `call_invite`. Trên Android 14+, khi chạy từ nền sẽ chỉ dùng
         * `FOREGROUND_SERVICE_TYPE_MICROPHONE` (không gắn `CAMERA` từ nền); khi `CallActivity`
         * mở lên foreground và có đủ quyền `CAMERA`, dịch vụ sẽ được nâng cấp thêm `CAMERA`.
         */
        fun showIncomingCallNotification(
            context: Context,
            callId: String,
            peerId: String,
            peerName: String,
            peerAvatar: String?,
            isVideoCall: Boolean,
        ) {
            val appContext = context.applicationContext
            ensureCallNotificationChannels(appContext)
            val state = ActiveCallNotificationState(
                callId = callId,
                peerId = peerId,
                peerName = peerName,
                peerAvatar = peerAvatar,
                isVideoCall = isVideoCall,
                isIncoming = true,
                status = CallSessionStatus.RINGING_INCOMING,
            )
            _callState.value = state

            val isAppForeground = ProcessLifecycleOwner.get().lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)
            val startedAsFgs = if (
                isAppForeground &&
                resolveForegroundServiceType(appContext, isVideoCall, allowCameraFgs = false) != 0
            ) {
                startCallService(
                    context = appContext,
                    callId = callId,
                    peerId = peerId,
                    peerName = peerName,
                    peerAvatar = peerAvatar,
                    isVideoCall = isVideoCall,
                    isIncoming = true,
                    status = CallSessionStatus.RINGING_INCOMING,
                    allowCameraFgs = false,
                )
            } else {
                false
            }
            if (!startedAsFgs) {
                Log.i(TAG, "Posting incoming call FullScreenIntent CallStyle notification directly (foreground=$isAppForeground) for callId=$callId")
                appContext.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, buildCallNotification(appContext, state))
            }
        }

        fun startCallService(
            context: Context,
            callId: String,
            peerId: String,
            peerName: String,
            peerAvatar: String? = null,
            isVideoCall: Boolean,
            isIncoming: Boolean,
            status: CallSessionStatus = if (isIncoming) {
                CallSessionStatus.RINGING_INCOMING
            } else {
                CallSessionStatus.CONNECTING
            },
            allowCameraFgs: Boolean = true,
        ): Boolean {
            val appContext = context.applicationContext
            if (resolveForegroundServiceType(appContext, isVideoCall, allowCameraFgs) == 0) {
                return false
            }
            ensureCallNotificationChannels(appContext)
            val intent = Intent(appContext, CallForegroundService::class.java).apply {
                action = ACTION_START_CALL
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_PEER_ID, peerId)
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_PEER_AVATAR, peerAvatar)
                putExtra(EXTRA_IS_VIDEO, isVideoCall)
                putExtra(EXTRA_IS_INCOMING, isIncoming)
                putExtra(EXTRA_CALL_STATUS, status.name)
                putExtra(EXTRA_ALLOW_CAMERA_FGS, allowCameraFgs)
            }
            return runCatching {
                ContextCompat.startForegroundService(appContext, intent)
                true
            }.getOrElse { err ->
                Log.w(TAG, "Unable to start CallForegroundService: ${err.message}")
                false
            }
        }

        fun stopCallService(context: Context) {
            val appContext = context.applicationContext
            val stopIntent = Intent(appContext, CallForegroundService::class.java).apply {
                action = ACTION_END_CALL
            }
            runCatching { appContext.stopService(stopIntent) }
            appContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
            _callState.value = ActiveCallNotificationState()
        }

        fun ensureCallNotificationChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return

            if (nm.getNotificationChannel(LEGACY_INCOMING_CHANNEL_ID) != null) {
                runCatching { nm.deleteNotificationChannel(LEGACY_INCOMING_CHANNEL_ID) }
            }

            if (nm.getNotificationChannel(INCOMING_CHANNEL_ID) == null) {
                val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val audioAttr = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .build()
                val incomingChannel = NotificationChannel(
                    INCOMING_CHANNEL_ID,
                    "Cuộc gọi đến",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Nhạc chuông lặp lại và rung khi có cuộc gọi Meyin đến"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 600L, 400L, 600L)
                    setSound(ringtoneUri, audioAttr)
                }
                nm.createNotificationChannel(incomingChannel)
            }

            if (nm.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
                val ongoingChannel = NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    "Cuộc gọi đang diễn ra",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Duy trì cuộc gọi thoại và video chạy nền"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ongoingChannel)
            }
        }

        private fun buildCallNotification(
            context: Context,
            state: ActiveCallNotificationState,
        ): Notification {
            val openCallIntent = CallActivity.createIntent(
                context = context,
                callId = state.callId,
                peerId = state.peerId,
                peerName = state.peerName,
                peerAvatar = state.peerAvatar,
                isVideoCall = state.isVideoCall,
                isIncoming = state.isIncoming,
                autoAnswer = false,
            )
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                10,
                openCallIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val answerCallIntent = CallActivity.createIntent(
                context = context,
                callId = state.callId,
                peerId = state.peerId,
                peerName = state.peerName,
                peerAvatar = state.peerAvatar,
                isVideoCall = state.isVideoCall,
                isIncoming = state.isIncoming,
                autoAnswer = true,
            )
            val answerPendingIntent = PendingIntent.getActivity(
                context,
                12,
                answerCallIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val declineIntent = Intent(context, CallActionReceiver::class.java).apply {
                action = if (state.status == CallSessionStatus.RINGING_INCOMING) {
                    ACTION_DECLINE_CALL
                } else {
                    ACTION_END_CALL
                }
                putExtra(EXTRA_CALL_ID, state.callId)
                putExtra(EXTRA_PEER_ID, state.peerId)
            }
            val hangUpPendingIntent = PendingIntent.getBroadcast(
                context,
                11,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val caller = Person.Builder()
                .setName(state.peerName.ifBlank { "Người dùng Meyin" })
                .setImportant(true)
                .build()

            val isRinging = state.status == CallSessionStatus.RINGING_INCOMING
            val channelId = if (isRinging) INCOMING_CHANNEL_ID else ONGOING_CHANNEL_ID

            val callStyle = if (isRinging) {
                NotificationCompat.CallStyle.forIncomingCall(
                    caller,
                    hangUpPendingIntent,
                    answerPendingIntent,
                ).setIsVideo(state.isVideoCall)
            } else {
                NotificationCompat.CallStyle.forOngoingCall(
                    caller,
                    hangUpPendingIntent,
                ).setIsVideo(state.isVideoCall)
            }

            val statusSummary = when (state.status) {
                CallSessionStatus.RINGING_INCOMING ->
                    if (state.isVideoCall) "Cuộc gọi video đến..." else "Cuộc gọi thoại đến..."
                CallSessionStatus.CONNECTING ->
                    if (state.isVideoCall) "Đang kết nối cuộc gọi video..." else "Đang kết nối cuộc gọi thoại..."
                CallSessionStatus.ACTIVE,
                CallSessionStatus.IDLE,
                -> if (state.isVideoCall) "Đang gọi video" else "Đang gọi thoại"
            }

            return NotificationCompat.Builder(context, channelId)
                .setSmallIcon(
                    if (state.isVideoCall) {
                        android.R.drawable.presence_video_online
                    } else {
                        android.R.drawable.sym_action_call
                    },
                )
                .setContentTitle(state.peerName.ifBlank { "Cuộc gọi Meyin" })
                .setContentText(statusSummary)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(!isRinging)
                .setPriority(
                    if (isRinging) {
                        NotificationCompat.PRIORITY_MAX
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    },
                )
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(fullScreenPendingIntent)
                .apply {
                    if (isRinging) {
                        setFullScreenIntent(fullScreenPendingIntent, true)
                    }
                }
                .setStyle(callStyle)
                .build()
                .apply {
                    if (isRinging) {
                        flags = flags or Notification.FLAG_INSISTENT
                    }
                }
        }
    }
}
