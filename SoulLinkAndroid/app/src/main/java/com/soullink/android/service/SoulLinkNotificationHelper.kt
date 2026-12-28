package com.soullink.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.soullink.android.MainActivity
import com.soullink.android.R
import org.json.JSONObject
import uniffi.soullink_core.CoreEvent
import uniffi.soullink_core.SoulLinkEngine

/**
 * Quản lý tập trung toàn bộ NotificationChannel chuẩn Heads-up (`IMPORTANCE_HIGH`),
 * thông báo ForegroundService tối giản (`IMPORTANCE_MIN`), và bắn pop-up thông báo kèm
 * `RemoteInput` (Trả lời nhanh trực tiếp trên thanh thông báo) khi có tin nhắn mới.
 */
object SoulLinkNotificationHelper {

    const val CHANNEL_ID_SYNC = "soullink_background_sync"
    const val CHANNEL_ID_MESSAGES = "soullink_messages"
    const val CHANNEL_ID_INTERACTIONS = "soullink_interactions_headsup_v1"
    const val CHANNEL_ID_SECURITY = "soullink_security_alerts_v1"
    private const val LEGACY_CHANNEL_ID_MESSAGES = "soullink_messages_headsup_v1"

    /**
     * Theo dõi cuộc trò chuyện người dùng đang mở trực tiếp ở foreground
     * để không rung/bắn Heads-Up làm phiền khi đang đọc chính đoạn chat đó.
     */
    @Volatile
    var activeDirectPeerId: String? = null

    @Volatile
    var activeGroupId: String? = null

    const val KEY_TEXT_REPLY = "key_soullink_direct_reply"

    const val SYNC_NOTIFICATION_ID = 4301

    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val EXTRA_OPEN_DIRECT_PEER_ID = "extra_open_direct_peer_id"
    const val EXTRA_OPEN_GROUP_ID = "extra_open_group_id"
    const val EXTRA_OPEN_COUPLE_SUBSCREEN = "extra_open_couple_subscreen"
    const val EXTRA_OPEN_FRIENDS_SUBSCREEN = "extra_open_friends_subscreen"

    private const val MAX_DEDUP_KEYS = 64
    private val recentNotifiedKeys = LinkedHashSet<String>()

    @Volatile
    private var cachedLauncherIconBitmap: Bitmap? = null

    private fun getCachedLauncherIcon(appContext: Context): Bitmap? {
        cachedLauncherIconBitmap?.takeIf { !it.isRecycled }?.let { return it }
        return synchronized(this) {
            cachedLauncherIconBitmap?.takeIf { !it.isRecycled }
                ?: runCatching {
                    BitmapFactory.decodeResource(appContext.resources, R.mipmap.ic_launcher)
                }.getOrNull()?.also { cachedLauncherIconBitmap = it }
        }
    }

    fun ensureNotificationChannels(context: Context) {
        val nm = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return

        if (nm.getNotificationChannel(LEGACY_CHANNEL_ID_MESSAGES) != null) {
            runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID_MESSAGES) }
        }

        val existingSync = nm.getNotificationChannel(CHANNEL_ID_SYNC)
        if (existingSync == null) {
            val syncChannel = NotificationChannel(
                CHANNEL_ID_SYNC,
                "Đồng bộ nền",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = ""
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(syncChannel)
        }

        val messageSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val soundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        if (nm.getNotificationChannel(CHANNEL_ID_MESSAGES) == null) {
            val msgChannel = NotificationChannel(
                CHANNEL_ID_MESSAGES,
                "Tin nhắn mới",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Chuông ngắn và trả lời nhanh khi có tin nhắn mới"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 180L, 80L, 180L)
                enableLights(true)
                setShowBadge(true)
                setSound(messageSoundUri, soundAttrs)
            }
            nm.createNotificationChannel(msgChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_ID_INTERACTIONS) == null) {
            val interactionChannel = NotificationChannel(
                CHANNEL_ID_INTERACTIONS,
                "Tương tác & Ghép đôi",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Thông báo nổi khi có lượt thích, bình luận, lời mời kết bạn hoặc ghép đôi"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 200L, 100L, 200L)
                enableLights(true)
                setShowBadge(true)
                setSound(messageSoundUri, soundAttrs)
            }
            nm.createNotificationChannel(interactionChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_ID_SECURITY) == null) {
            val securityChannel = NotificationChannel(
                CHANNEL_ID_SECURITY,
                "Hệ thống & Bảo mật",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Cảnh báo bảo mật tài khoản, đăng nhập thiết bị mới và thông báo hệ thống quan trọng"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 120L, 60L, 120L, 60L, 240L)
                enableLights(true)
                setShowBadge(true)
                setSound(messageSoundUri, soundAttrs)
            }
            nm.createNotificationChannel(securityChannel)
        }
    }

    fun hasPostNotificationsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildIgnoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun buildBatteryOptimizationFallbackIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun buildSyncForegroundNotification(context: Context): Notification {
        ensureNotificationChannels(context)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            SYNC_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_ID_SYNC)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Meyin")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(openPendingIntent)
            .build()
    }

    fun handleBackgroundCoreEvent(
        context: Context,
        engine: SoulLinkEngine,
        event: CoreEvent,
    ) {
        val appContext = context.applicationContext
        if (!hasPostNotificationsPermission(appContext)) return

        val myUserId = runCatching { engine.getProfileSnapshot().id }.getOrDefault("")

        when (event) {
            is CoreEvent.DirectMessageReceived -> {
                val msg = event.message
                if (msg.isMine || msg.senderId.equals(myUserId, ignoreCase = true)) return
                if (msg.messageType.equals("CALL_LOG", ignoreCase = true)) return
                if (!markEventKeyIfNew("MSG:${msg.id}")) return

                val title = msg.senderName.ifBlank { "Tin nhắn mới" }
                val body = when (msg.messageType.trim().uppercase()) {
                    "VIDEO" -> if (msg.content.isNotBlank()) "🎬 ${msg.content}" else "🎬 Đã gửi một video"
                    "IMAGE_GROUP" -> if (msg.content.isNotBlank()) "📷 ${msg.content}" else "📷 Đã gửi hình ảnh"
                    "MEMORY_CARD" -> "💝 Đã chia sẻ một kỷ niệm"
                    "VOICE_OPUS" -> "🎤 Tin nhắn thoại"
                    "LOCATION" -> runCatching {
                        JSONObject(msg.content).optString("address").trim()
                            .takeIf { it.isNotEmpty() }
                            ?.let { "📍 Vị trí: $it" }
                    }.getOrNull() ?: "📍 Đã chia sẻ vị trí"
                    "PRODUCT_INQUIRY" -> runCatching {
                        JSONObject(msg.content).optString("title").trim()
                            .takeIf { it.isNotEmpty() }
                            ?.let { "🛍️ Hỏi mua: $it" }
                    }.getOrNull() ?: "🛍️ Quan tâm sản phẩm"
                    else -> msg.content.ifBlank { "Đã gửi cho bạn một tin nhắn mới" }
                }
                val peerId = event.peerId.takeIf { it.isNotBlank() } ?: msg.senderId
                // Không làm phiền khi người dùng đang mở đúng cuộc trò chuyện này
                if (activeDirectPeerId?.equals(peerId, ignoreCase = true) == true) return
                val notifId = 10_000 + (peerId.hashCode() and 0x7FFF)
                showHeadsUpNotification(
                    context = appContext,
                    channelId = CHANNEL_ID_MESSAGES,
                    notificationId = notifId,
                    title = title,
                    body = body,
                    openTab = null,
                    openDirectPeerId = peerId,
                    openGroupId = null,
                )
            }

            is CoreEvent.GroupMessageReceived -> {
                val entry = event.entry
                if (entry.authorId.equals(myUserId, ignoreCase = true)) return
                if (!markEventKeyIfNew("GRP:${entry.id}")) return

                val sender = entry.authorDisplayName.ifBlank { entry.authorUsername }.ifBlank { "Thành viên nhóm" }
                val title = if (entry.entryKind.equals("POST", ignoreCase = true)) {
                    "$sender · Bài viết nhóm mới"
                } else {
                    "$sender (Nhóm)"
                }
                val body = when {
                    entry.content.isNotBlank() -> entry.content
                    !entry.videoUrl.isNullOrBlank() -> "🎬 Đã gửi một video"
                    entry.imageUrls.isNotEmpty() -> "📷 Đã gửi một ảnh"
                    else -> "Đã gửi một tin nhắn mới trong nhóm"
                }
                // Không làm phiền khi người dùng đang mở đúng nhóm này
                if (activeGroupId?.equals(entry.groupId, ignoreCase = true) == true) return
                val notifId = 20_000 + (entry.groupId.hashCode() and 0x7FFF)
                showHeadsUpNotification(
                    context = appContext,
                    channelId = CHANNEL_ID_MESSAGES,
                    notificationId = notifId,
                    title = title,
                    body = body,
                    openTab = null,
                    openDirectPeerId = null,
                    openGroupId = entry.groupId,
                )
            }

            is CoreEvent.NotificationReceived -> {
                val notif = event.notification
                if (notif.isRead) return
                if (notif.actorId.equals(myUserId, ignoreCase = true)) return
                if (!markEventKeyIfNew("NOTIF:${notif.id}")) return

                val actorName = notif.actorDisplayName.ifBlank { notif.actorUsername }.ifBlank { "Meyin" }
                val notifType = notif.notificationType.trim().uppercase()
                val (title, body, targetTab) = when (notifType) {
                    "POST_LIKE", "POST_REACTION" -> Triple(
                        "$actorName đã thích bài viết của bạn ❤️",
                        notif.previewText.ifBlank { "Nhấn để xem tương tác mới trên bảng tin." },
                        0,
                    )
                    "POST_COMMENT" -> Triple(
                        "$actorName đã bình luận bài viết 💬",
                        notif.previewText.ifBlank { "Đã để lại một bình luận mới." },
                        0,
                    )
                    "COMMENT_REPLY" -> Triple(
                        "$actorName đã trả lời bình luận của bạn 💬",
                        notif.previewText.ifBlank { "Nhấn để xem câu trả lời mới." },
                        0,
                    )
                    "MENTION", "POST_MENTION" -> Triple(
                        "$actorName đã nhắc đến bạn",
                        notif.previewText.ifBlank { "Nhấn để xem bình luận có nhắc đến bạn." },
                        0,
                    )
                    "FRIEND_REQUEST" -> Triple(
                        "Lời mời kết bạn mới",
                        "$actorName đã gửi cho bạn một lời mời kết bạn.",
                        4,
                    )
                    "COUPLE_REQUEST" -> Triple(
                        "Lời mời ghép đôi ❤️",
                        "$actorName muốn ghép đôi cùng bạn trên Meyin!",
                        4,
                    )
                    else -> return
                }
                val notifId = 30_000 + (notif.id.hashCode() and 0x7FFF)
                showHeadsUpNotification(
                    context = appContext,
                    channelId = CHANNEL_ID_INTERACTIONS,
                    notificationId = notifId,
                    title = title,
                    body = body,
                    openTab = targetTab,
                    openDirectPeerId = null,
                    openGroupId = null,
                    openCoupleSubScreen = notifType == "COUPLE_REQUEST",
                    openFriendsSubScreen = notifType == "FRIEND_REQUEST",
                )
            }

            is CoreEvent.CoupleLifecycleNotified -> {
                val msg = event.message?.takeIf { it.isNotBlank() } ?: return
                if (!event.actorId.isNullOrBlank() && event.actorId.equals(myUserId, ignoreCase = true)) {
                    return
                }
                val dedupKey = "COUPLE:${event.actorId.orEmpty()}:$msg"
                if (!markEventKeyIfNew(dedupKey)) return
                showHeadsUpNotification(
                    context = appContext,
                    channelId = CHANNEL_ID_INTERACTIONS,
                    notificationId = 40_001,
                    title = "Cập nhật Couple ❤️",
                    body = msg,
                    openTab = 4,
                    openDirectPeerId = null,
                    openGroupId = null,
                    openCoupleSubScreen = true,
                )
            }

            is CoreEvent.SystemNotificationReceived -> {
                val sys = event.notification
                if (sys.isRead) return
                if (!markEventKeyIfNew("SYS:${sys.id}")) return
                val notifId = 50_000 + (sys.id.hashCode() and 0x7FFF)
                showHeadsUpNotification(
                    context = appContext,
                    channelId = CHANNEL_ID_SECURITY,
                    notificationId = notifId,
                    title = sys.title.ifBlank { "Cảnh báo hệ thống Meyin" },
                    body = sys.body.ifBlank { "Có cập nhật bảo mật hoặc thông báo hệ thống mới." },
                    openTab = 4,
                    openDirectPeerId = null,
                    openGroupId = null,
                )
            }

            else -> Unit
        }
    }

    fun showHeadsUpNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        openTab: Int?,
        openDirectPeerId: String?,
        openGroupId: String?,
        openCoupleSubScreen: Boolean = false,
        openFriendsSubScreen: Boolean = false,
        largeIconBitmap: Bitmap? = null,
    ) {
        val appContext = context.applicationContext
        if (!hasPostNotificationsPermission(appContext)) return
        ensureNotificationChannels(appContext)

        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openTab != null) {
                putExtra(EXTRA_OPEN_TAB, openTab)
            }
            if (!openDirectPeerId.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_DIRECT_PEER_ID, openDirectPeerId)
            }
            if (!openGroupId.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_GROUP_ID, openGroupId)
            }
            if (openCoupleSubScreen) {
                putExtra(EXTRA_OPEN_COUPLE_SUBSCREEN, true)
            }
            if (openFriendsSubScreen) {
                putExtra(EXTRA_OPEN_FRIENDS_SUBSCREEN, true)
            }
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val resolvedLargeIcon = largeIconBitmap?.let { toCircularBitmap(it) }
            ?: getCachedLauncherIcon(appContext)

        val category = when (channelId) {
            CHANNEL_ID_MESSAGES -> NotificationCompat.CATEGORY_MESSAGE
            CHANNEL_ID_SECURITY -> NotificationCompat.CATEGORY_STATUS
            else -> NotificationCompat.CATEGORY_SOCIAL
        }

        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setColor(0xFFFF2D55.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(category)
            .setVisibility(
                if (channelId == CHANNEL_ID_SECURITY || channelId == CHANNEL_ID_MESSAGES) {
                    NotificationCompat.VISIBILITY_PRIVATE
                } else {
                    NotificationCompat.VISIBILITY_PUBLIC
                }
            )
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS or NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(contentPendingIntent)

        if (resolvedLargeIcon != null) {
            builder.setLargeIcon(resolvedLargeIcon)
        }

        val replyTarget = when {
            channelId == CHANNEL_ID_MESSAGES && !openDirectPeerId.isNullOrBlank() ->
                "DIRECT" to openDirectPeerId
            channelId == CHANNEL_ID_MESSAGES && !openGroupId.isNullOrBlank() ->
                "GROUP" to openGroupId
            else -> null
        }
        if (replyTarget != null) {
            val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
                .setLabel("Trả lời nhanh...")
                .build()
            val replyIntent = Intent(appContext, DirectReplyReceiver::class.java).apply {
                putExtra(DirectReplyReceiver.EXTRA_CONVERSATION_TYPE, replyTarget.first)
                putExtra(DirectReplyReceiver.EXTRA_TARGET_ID, replyTarget.second)
                putExtra(DirectReplyReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(DirectReplyReceiver.EXTRA_SENDER_TITLE, title)
            }
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPendingIntent = PendingIntent.getBroadcast(
                appContext,
                notificationId,
                replyIntent,
                replyFlags,
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Trả lời",
                replyPendingIntent,
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(true)
                .build()
            builder.addAction(replyAction)

            // Nút "Đánh dấu đã đọc" nhanh cho tin nhắn trực tiếp
            if (replyTarget.first == "DIRECT") {
                val markReadIntent = Intent(appContext, DirectReplyReceiver::class.java).apply {
                    action = DirectReplyReceiver.ACTION_MARK_READ
                    putExtra(DirectReplyReceiver.EXTRA_CONVERSATION_TYPE, replyTarget.first)
                    putExtra(DirectReplyReceiver.EXTRA_TARGET_ID, replyTarget.second)
                    putExtra(DirectReplyReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                }
                val markReadPendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    notificationId + 100_000,
                    markReadIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val markReadAction = NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_view,
                    "Đã đọc",
                    markReadPendingIntent,
                ).build()
                builder.addAction(markReadAction)
            }
        }

        val notification = builder.build()

        // Giữ CPU tỉnh ngắn (tối đa 4 giây) để đảm bảo Pixel 4 rung/phát âm/nổ Heads-up khi tắt màn hình
        val pm = appContext.getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Meyin:HeadsUpNotifyLock")?.apply {
                setReferenceCounted(false)
                acquire(4_000L)
            }
        }.getOrNull()

        try {
            nm.notify(notificationId, notification)
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            }
        }
    }

    private fun toCircularBitmap(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height).coerceAtLeast(1)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val left = ((source.width - size) / 2).coerceAtLeast(0)
        val top = ((source.height - size) / 2).coerceAtLeast(0)
        canvas.drawBitmap(
            source,
            android.graphics.Rect(left, top, left + size, top + size),
            android.graphics.Rect(0, 0, size, size),
            paint,
        )
        return output
    }

    private fun markEventKeyIfNew(key: String): Boolean {
        synchronized(recentNotifiedKeys) {
            if (recentNotifiedKeys.contains(key)) return false
            if (recentNotifiedKeys.size >= MAX_DEDUP_KEYS) {
                val first = recentNotifiedKeys.iterator().next()
                recentNotifiedKeys.remove(first)
            }
            recentNotifiedKeys.add(key)
            return true
        }
    }
}
