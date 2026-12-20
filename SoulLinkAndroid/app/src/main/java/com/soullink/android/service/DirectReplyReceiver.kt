package com.soullink.android.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Xử lý hành động "Trả lời nhanh" (Direct Reply via RemoteInput) trực tiếp từ thanh thông báo Android
 * mà không cần mở ứng dụng.
 */
class DirectReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val safeIntent = intent ?: return
        val appContext = context.applicationContext
        val conversationType = safeIntent.getStringExtra(EXTRA_CONVERSATION_TYPE)?.trim()?.uppercase() ?: "DIRECT"
        val targetId = safeIntent.getStringExtra(EXTRA_TARGET_ID)?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val notificationId = safeIntent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (safeIntent.action == ACTION_MARK_READ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val engine = SoulLinkEngineProvider.get(appContext)
                    if (conversationType == "DIRECT") {
                        runCatching { engine.markDirectMessagesRead(targetId) }
                    }
                    if (notificationId >= 0) {
                        appContext.getSystemService(NotificationManager::class.java)?.cancel(notificationId)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val replyText = RemoteInput.getResultsFromIntent(safeIntent)
            ?.getCharSequence(SoulLinkNotificationHelper.KEY_TEXT_REPLY)
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return

        val senderTitle = safeIntent.getStringExtra(EXTRA_SENDER_TITLE)?.trim()?.takeIf { it.isNotEmpty() } ?: "Meyin"

        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engine = SoulLinkEngineProvider.get(appContext)
                if (conversationType == "GROUP") {
                    engine.sendGroupChatMessage(
                        groupId = targetId,
                        content = replyText,
                        imageUrls = emptyList(),
                        videoUrl = null,
                        videoThumbnailUrl = null,
                        replyToId = null,
                        replyPreview = null,
                    )
                } else {
                    engine.sendDirectMessage(
                        peerId = targetId,
                        messageType = "TEXT",
                        content = replyText,
                        imageUrls = emptyList(),
                        videoUrl = null,
                        videoThumbnailMediaId = null,
                        replyToId = null,
                        replyPreview = null,
                    )
                    runCatching { engine.markDirectMessagesRead(targetId) }
                }

                updateReplyConfirmationNotification(
                    appContext = appContext,
                    notificationId = notificationId,
                    title = senderTitle,
                    statusText = "Bạn: $replyText",
                )
            } catch (err: Throwable) {
                Log.w(TAG, "Direct reply failed for $conversationType:$targetId: ${err.message}")
                updateReplyConfirmationNotification(
                    appContext = appContext,
                    notificationId = notificationId,
                    title = senderTitle,
                    statusText = "Không gửi được trả lời nhanh. Nhấn để mở ứng dụng.",
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun updateReplyConfirmationNotification(
        appContext: Context,
        notificationId: Int,
        title: String,
        statusText: String,
    ) {
        if (notificationId < 0 || !SoulLinkNotificationHelper.hasPostNotificationsPermission(appContext)) return
        SoulLinkNotificationHelper.ensureNotificationChannels(appContext)
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val updated = NotificationCompat.Builder(appContext, SoulLinkNotificationHelper.CHANNEL_ID_MESSAGES)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(notificationId, updated) }
    }

    companion object {
        private const val TAG = "DirectReplyReceiver"
        const val ACTION_MARK_READ = "com.soullink.android.action.MARK_MESSAGE_READ"
        const val EXTRA_CONVERSATION_TYPE = "extra_reply_conv_type"
        const val EXTRA_TARGET_ID = "extra_reply_target_id"
        const val EXTRA_NOTIFICATION_ID = "extra_reply_notification_id"
        const val EXTRA_SENDER_TITLE = "extra_reply_sender_title"
    }
}
