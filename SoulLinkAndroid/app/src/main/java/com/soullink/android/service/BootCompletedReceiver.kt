package com.soullink.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receiver tự động khôi phục [SoulLinkSyncService] sau khi thiết bị khởi động lại (`BOOT_COMPLETED`)
 * hoặc sau khi ứng dụng vừa cập nhật (`MY_PACKAGE_REPLACED`).
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engine = SoulLinkEngineProvider.get(appContext)
                val stage = runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE")
                if (stage == "MAIN") {
                    val started = SoulLinkSyncService.start(appContext)
                    if (!started) {
                        scheduleSyncBootstrapWorker(appContext)
                    }
                }
            } catch (err: Throwable) {
                Log.w(TAG, "BootCompletedReceiver failed to restore sync service: ${err.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun scheduleSyncBootstrapWorker(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncBootstrapWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_BOOT_WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }

    class SyncBootstrapWorker(
        appContext: Context,
        params: WorkerParameters,
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result {
            val engine = SoulLinkEngineProvider.get(applicationContext)
            if (runCatching { engine.getCoreStatus().stage }.getOrDefault("GATE") == "MAIN") {
                SoulLinkRealtimeHub.ensureStarted(applicationContext)
                SoulLinkSyncService.start(applicationContext)
            }
            return Result.success()
        }
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val UNIQUE_BOOT_WORK = "soullink_boot_sync_bootstrap"
    }
}
