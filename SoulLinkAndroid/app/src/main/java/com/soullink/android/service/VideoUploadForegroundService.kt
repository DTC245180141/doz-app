package com.soullink.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.soullink.android.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Callback cập nhật giai đoạn & tiến độ thực (0..100) lên Notification của Foreground Service.
 */
class VideoTaskProgressReporter internal constructor(
    private val onUpdate: (stage: String, progressPercent: Int) -> Unit,
) {
    fun report(stage: String, progressPercent: Int) {
        onUpdate(stage, progressPercent.coerceIn(0, 100))
    }
}

/**
 * Foreground Service (`foregroundServiceType="dataSync"`) bảo vệ các tác vụ nén & upload video dài
 * (đặc biệt video > 1 phút lên tới 200 phút) không bị Android OS thu hồi khi tắt màn hình hoặc
 * chuyển sang ứng dụng khác, đồng thời hiển thị tiến độ thật (0% -> 100%) kèm nút Hủy.
 */
class VideoUploadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
        activeServiceRef.set(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                Log.i(TAG, "User tapped Cancel on VideoUploadForegroundService notification")
                pendingStopAfterStart = false
                cancelActiveTask()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_OR_SYNC, null -> {
                val title = intent?.getStringExtra(EXTRA_STAGE_TITLE)
                    ?.takeIf { it.isNotBlank() }
                    ?: currentStageTitle
                val pct = intent?.getIntExtra(EXTRA_PROGRESS_PCT, currentProgressPct)
                    ?: currentProgressPct
                val promoted = try {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification(this, title, pct),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                    true
                } catch (err: Exception) {
                    Log.e(
                        TAG,
                        "Failed to promote VideoUploadForegroundService to foreground: ${err.message}",
                        err,
                    )
                    false
                }
                if (!promoted) {
                    hasStartedForeground = false
                    pendingStopAfterStart = false
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                hasStartedForeground = true
                if (pendingStopAfterStart && activeTaskJobs.isEmpty()) {
                    pendingStopAfterStart = false
                    stopForegroundCompat()
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(
            TAG,
            "VideoUploadForegroundService timed out (startId=$startId, fgsType=$fgsType); cancelling active task",
        )
        pendingStopAfterStart = false
        cancelActiveTask()
        hasStartedForeground = false
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        hasStartedForeground = false
        pendingStopAfterStart = false
        if (activeServiceRef.get() === this) {
            activeServiceRef.set(null)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    internal fun updateProgressNotification(stage: String, progressPercent: Int) {
        val now = SystemClock.elapsedRealtime()
        val pct = progressPercent.coerceIn(0, 100)
        val stageChanged = stage != currentStageTitle
        val isBoundary = pct == 0 || pct == 100
        if (!stageChanged && pct == currentProgressPct) {
            return
        }
        if (!stageChanged && !isBoundary && (now - lastNotifyElapsedMs) < 250L) {
            return
        }
        currentStageTitle = stage
        currentProgressPct = pct
        lastNotifyElapsedMs = now
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(this, stage, pct))
    }

    internal fun finishAndStop() {
        pendingStopAfterStart = false
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopForegroundCompat() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    companion object {
        private const val TAG = "VideoUploadFgService"
        private const val CHANNEL_ID = "soullink_video_processing"
        private const val CHANNEL_NAME = "Xử lý & tải video lên"
        private const val NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L // tối đa 4 giờ cho video 200 phút

        private const val ACTION_START_OR_SYNC = "com.soullink.android.service.ACTION_START_VIDEO_TASK"
        private const val ACTION_CANCEL = "com.soullink.android.service.ACTION_CANCEL_VIDEO_TASK"
        private const val EXTRA_STAGE_TITLE = "extra_stage_title"
        private const val EXTRA_PROGRESS_PCT = "extra_progress_pct"

        private val activeServiceRef = AtomicReference<VideoUploadForegroundService?>(null)
        private val activeTaskJobs = ConcurrentHashMap<String, Job>()

        @Volatile
        private var currentStageTitle: String = "Đang chuẩn bị xử lý video..."

        @Volatile
        private var currentProgressPct: Int = 0

        @Volatile
        private var lastNotifyElapsedMs: Long = 0L

        @Volatile
        private var hasStartedForeground: Boolean = false

        @Volatile
        private var pendingStopAfterStart: Boolean = false

        private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        fun cancelActiveTask() {
            val snapshot = activeTaskJobs.entries.toList()
            activeTaskJobs.clear()
            snapshot.forEach { (_, job) ->
                job.cancel(CancellationException("Người dùng đã hủy xử lý video"))
            }
        }

        /**
         * Thực thi tác vụ nén/tải video lên trong scope sống độc lập với UI Composable.
         * Khi [useForegroundService] là `true`, khởi chạy Foreground Service (`dataSync`) với
         * Notification tiến độ 0% -> 100%, nút Hủy và Partial WakeLock để chống OS kill nền.
         */
        suspend fun <T> runWithForegroundProtection(
            context: Context,
            initialStage: String,
            useForegroundService: Boolean,
            block: suspend (VideoTaskProgressReporter) -> T,
        ): T {
            val appContext = context.applicationContext
            if (!useForegroundService) {
                val noopReporter = VideoTaskProgressReporter { _, _ -> }
                return block(noopReporter)
            }

            ensureNotificationChannel(appContext)
            currentStageTitle = initialStage
            currentProgressPct = 0
            lastNotifyElapsedMs = 0L
            pendingStopAfterStart = false

            val startIntent = Intent(appContext, VideoUploadForegroundService::class.java).apply {
                action = ACTION_START_OR_SYNC
                putExtra(EXTRA_STAGE_TITLE, initialStage)
                putExtra(EXTRA_PROGRESS_PCT, 0)
            }
            val startedForeground = runCatching {
                ContextCompat.startForegroundService(appContext, startIntent)
                true
            }.getOrElse { err ->
                Log.w(TAG, "Fallback without foreground service start: ${err.message}")
                false
            }

            val powerManager = appContext.getSystemService(PowerManager::class.java)
            val wakeLock = runCatching {
                powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "SoulLink:VideoUploadWakeLock",
                )?.apply {
                    setReferenceCounted(false)
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
            }.getOrNull()

            val taskKey = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<T>()
            val job = backgroundScope.launch {
                val reporter = VideoTaskProgressReporter { stage, pct ->
                    if (startedForeground) {
                        val svc = activeServiceRef.get()
                        if (svc != null) {
                            svc.updateProgressNotification(stage, pct)
                        } else {
                            currentStageTitle = stage
                            currentProgressPct = pct
                        }
                    }
                }
                try {
                    val result = block(reporter)
                    deferred.complete(result)
                } catch (t: Throwable) {
                    deferred.completeExceptionally(t)
                } finally {
                    activeTaskJobs.remove(taskKey)
                    runCatching {
                        if (wakeLock?.isHeld == true) {
                            wakeLock.release()
                        }
                    }
                    if (startedForeground && activeTaskJobs.isEmpty()) {
                        val svc = activeServiceRef.get()
                        if (svc != null && hasStartedForeground) {
                            svc.finishAndStop()
                        } else {
                            // Tránh ForegroundServiceDidNotStartInTimeException nếu task xong trước khi onStartCommand chạy
                            pendingStopAfterStart = true
                        }
                    }
                }
            }

            activeTaskJobs[taskKey] = job

            return deferred.await()
        }

        private fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Hiển thị tiến độ nén và tải lên video chạy nền"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }

        private fun buildNotification(
            context: Context,
            stageTitle: String,
            progressPercent: Int,
        ): Notification {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val cancelIntent = Intent(context, VideoUploadForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPendingIntent = PendingIntent.getService(
                context,
                1,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val pct = progressPercent.coerceIn(0, 100)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(stageTitle)
                .setContentText("$pct%")
                .setProgress(100, pct, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(openPendingIntent)
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Hủy",
                    cancelPendingIntent,
                )
                .build()
        }
    }
}
