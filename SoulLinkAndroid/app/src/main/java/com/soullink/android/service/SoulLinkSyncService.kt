package com.soullink.android.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Foreground Service duy trì kết nối WebSocket với Rust Axum khi ứng dụng chạy nền, tắt màn hình
 * hoặc người dùng vuốt thoát khỏi Recent Apps (`onTaskRemoved`), đảm bảo không bị mất sự kiện
 * `new_message`, `like`, `comment`, `pair_request` / `friend_request`, `call_invite`.
 */
class SoulLinkSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SoulLinkNotificationHelper.ensureNotificationChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!promoteToForeground()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val engine = SoulLinkEngineProvider.get(applicationContext)
        val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
        if (stage != "MAIN") {
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        SoulLinkRealtimeHub.ensureStarted(applicationContext)
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "SoulLinkSyncService timed out (startId=$startId, fgsType=$fgsType); stopping cleanly")
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val engine = SoulLinkEngineProvider.get(applicationContext)
        val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
        if (stage == "MAIN") {
            val pm = getSystemService(PowerManager::class.java)
            val wakeLock = runCatching {
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoulLink:TaskRemovedSync")?.apply {
                    setReferenceCounted(false)
                    acquire(3_000L)
                }
            }.getOrNull()
            try {
                SoulLinkRealtimeHub.ensureStarted(applicationContext)
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
            }
        }
    }

    private fun promoteToForeground(): Boolean {
        val notification = SoulLinkNotificationHelper.buildSyncForegroundNotification(this)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return try {
            startForeground(
                SoulLinkNotificationHelper.SYNC_NOTIFICATION_ID,
                notification,
                fgsType,
            )
            true
        } catch (err: Exception) {
            Log.w(TAG, "Failed to startForeground with type=$fgsType: ${err.message}")
            if (err is android.app.ForegroundServiceStartNotAllowedException) {
                return false
            }
            try {
                startForeground(
                    SoulLinkNotificationHelper.SYNC_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
                true
            } catch (fallbackErr: Exception) {
                Log.e(
                    TAG,
                    "Unable to promote SoulLinkSyncService to foreground: ${fallbackErr.message}",
                    fallbackErr,
                )
                false
            }
        }
    }

    private fun stopForegroundCompat() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    companion object {
        private const val TAG = "SoulLinkSyncService"
        private const val ACTION_START = "com.soullink.android.service.ACTION_START_SYNC"
        private const val ACTION_STOP = "com.soullink.android.service.ACTION_STOP_SYNC"

        fun start(context: Context): Boolean {
            val appContext = context.applicationContext
            SoulLinkNotificationHelper.ensureNotificationChannels(appContext)
            val intent = Intent(appContext, SoulLinkSyncService::class.java).apply {
                action = ACTION_START
            }
            return runCatching {
                ContextCompat.startForegroundService(appContext, intent)
                true
            }.getOrElse { err ->
                Log.w(TAG, "Cannot start SoulLinkSyncService from current state: ${err.message}")
                false
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            val stopIntent = Intent(appContext, SoulLinkSyncService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { appContext.stopService(stopIntent) }
        }
    }
}
