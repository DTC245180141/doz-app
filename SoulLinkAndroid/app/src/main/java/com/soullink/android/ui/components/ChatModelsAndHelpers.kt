package com.soullink.android.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import com.soullink.android.ui.model.UserSearchUiModel
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.call.CallActivity
import com.soullink.android.call.CallTriggerMode
import com.soullink.android.call.WebRtcCallManager
import com.soullink.android.call.rememberCallPermissionRequester
import com.soullink.android.location.LocationTracker
import com.soullink.android.service.CallForegroundService
import com.soullink.android.service.CallSessionStatus
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.VideoProcessor
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredBanner
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import kotlinx.coroutines.flow.collectLatest
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.SoulLinkHaptics
import com.soullink.android.ui.media.LocalChatImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.model.ActiveConversationTarget
import com.soullink.android.ui.model.ArchivedConversationUiModel
import com.soullink.android.ui.model.FriendMoodStatusUiModel
import com.soullink.android.ui.model.MoodUiModel
import com.soullink.android.ui.model.ChatMessageType
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.ConversationFilter
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.MessageDeliveryStatus
import com.soullink.android.ui.model.MessageUiModel
import com.soullink.android.ui.model.NotificationUiModel
import com.soullink.android.ui.model.StoryReplyQuoteUiModel
import com.soullink.android.ui.model.SystemNotificationUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.isSystemNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.CouplePalette
import com.soullink.android.ui.theme.IosBlue
import com.soullink.android.ui.theme.IosCardBg
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosGlassDarkBorder
import com.soullink.android.ui.theme.IosGlassLightBorder
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.IosSheetBg
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.liquidGlass
import com.soullink.android.ui.theme.glass.liquidGlassBackdropSource
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import uniffi.soullink_core.MessageReactionRecord
import uniffi.soullink_core.SoulLinkEngine

private val MESSENGER_QUICK_REACTIONS = listOf("❤️", "😆", "😮", "😢", "😡", "👍")
private val ONLINE_GREEN = Color(0xFF22C55E)
private const val FILE_ATTACHMENT_MARKER = "[[SOULLINK_FILE]]"
private const val MAX_CHAT_FILE_BYTES = 50L * 1024L * 1024L

@Immutable

internal data class FileAttachmentPayload(
    val fileUrl: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
)

internal fun parseFileAttachmentCard(rawContent: String): FileAttachmentPayload? {
    val jsonStr = when {
        rawContent.contains(FILE_ATTACHMENT_MARKER) ->
            rawContent.substringAfter(FILE_ATTACHMENT_MARKER, "").trim()
        rawContent.trim().startsWith("{") && rawContent.contains("\"file_url\"") ->
            rawContent.trim()
        else -> ""
    }
    if (jsonStr.isBlank()) return null
    return runCatching {
        val obj = JSONObject(jsonStr)
        if (!obj.optString("type").equals("file", ignoreCase = true)) return null
        val fileUrl = obj.optString("file_url", "").trim()
        if (fileUrl.isEmpty()) return null
        FileAttachmentPayload(
            fileUrl = fileUrl,
            fileName = obj.optString("file_name", "Tệp đính kèm").trim().ifBlank { "Tệp đính kèm" },
            fileSize = obj.optLong("file_size", 0L).coerceAtLeast(0L),
            mimeType = obj.optString("mime_type", "application/octet-stream").trim()
                .ifBlank { "application/octet-stream" },
        )
    }.getOrNull()
}

internal fun formatFileSizeLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return String.format(Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
    }
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

internal fun copyPickedFileToTempFile(
    context: android.content.Context,
    uri: Uri,
): Triple<String, String, java.io.File> {
    val resolver = context.contentResolver
    var fileName = "attachment.bin"
    var fileSize = -1L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        fileName = it
                    }
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    fileSize = cursor.getLong(sizeIdx)
                }
            }
        }
    if (fileSize > MAX_CHAT_FILE_BYTES) {
        throw IllegalArgumentException("Tệp vượt quá giới hạn dung lượng 50 MB")
    }
    val mimeType = resolver.getType(uri)?.trim()?.takeIf { it.isNotEmpty() }
        ?: "application/octet-stream"
    val tempFile = java.io.File.createTempFile("chat_upload_", ".tmp", context.cacheDir)
    try {
        resolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                val chunk = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_CHAT_FILE_BYTES) {
                        throw IllegalArgumentException("Tệp vượt quá giới hạn dung lượng 50 MB")
                    }
                    output.write(chunk, 0, read)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("Không thể đọc nội dung tệp đã chọn")
        return Triple(fileName, mimeType, tempFile)
    } catch (t: Throwable) {
        runCatching { tempFile.delete() }
        throw t
    }
}

private suspend fun downloadAndOpenChatFile(
    context: android.content.Context,
    engine: SoulLinkEngine,
    payload: FileAttachmentPayload,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = engine.fetchProtectedMediaBytes(payload.fileUrl)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, payload.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, payload.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Meyin")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Không thể tạo tệp trong Download/Meyin")
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                out.write(bytes)
            } ?: throw IllegalStateException("Không thể ghi dữ liệu tệp")
            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, doneValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }

        withContext(Dispatchers.Main) {
            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(itemUri, payload.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(openIntent, "Mở tệp với").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(openIntent) }
                .onFailure { context.startActivity(chooser) }
            Unit
        }
    }
}

@Immutable
internal data class PostShareCardPayload(
    val postId: String,
    val title: String,
    val authorId: String,
    val authorName: String,
    val authorUsername: String,
    val authorAvatar: String?,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val mediaType: String,
    val imageUrls: List<String>,
) {
    val isVideo: Boolean
        get() = !videoUrl.isNullOrBlank() || mediaType.equals("video", ignoreCase = true)
}

internal fun parsePostShareCard(rawContent: String): PostShareCardPayload? {
    val jsonStr = when {
        rawContent.contains(POST_SHARE_MARKER) ->
            rawContent.substringAfter(POST_SHARE_MARKER, "").trim()
        rawContent.trim().startsWith("{") && rawContent.contains("\"post_share\"") ->
            rawContent.trim()
        else -> ""
    }
    if (jsonStr.isBlank()) return null
    return runCatching {
        val obj = JSONObject(jsonStr)
        if (!obj.optString("type").equals("post_share", ignoreCase = true)) return null
        val imgsArr = obj.optJSONArray("image_urls")
        val imgs = buildList {
            if (imgsArr != null) {
                for (i in 0 until imgsArr.length()) {
                    val item = imgsArr.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }
        PostShareCardPayload(
            postId = obj.optString("post_id", "").trim(),
            title = obj.optString("title", "").trim(),
            authorId = obj.optString("author_id", "").trim(),
            authorName = obj.optString("author_name", "Meyin").trim().ifBlank { "Meyin" },
            authorUsername = obj.optString("author_username", "").trim(),
            authorAvatar = obj.optString("author_avatar", "").trim().takeIf { it.isNotEmpty() },
            thumbnailUrl = obj.optString("thumbnail_url", "").trim().takeIf { it.isNotEmpty() },
            videoUrl = obj.optString("video_url", "").trim().takeIf { it.isNotEmpty() },
            mediaType = obj.optString("media_type", "text").trim(),
            imageUrls = imgs,
        )
    }.getOrNull()
}

internal fun sanitizeChatSharePreview(raw: String): String {
    parseFileAttachmentCard(raw)?.let { fileCard ->
        return "📎 ${fileCard.fileName}"
    }
    if (raw.contains(POST_SHARE_MARKER)) {
        return raw.substringBefore(POST_SHARE_MARKER).trim().ifBlank { "📝 Đã chia sẻ bài viết" }
    }
    val parsed = parsePostShareCard(raw)
    if (parsed != null) {
        return if (parsed.isVideo) {
            "🎬 Đã chia sẻ video: ${parsed.title.take(40)}"
        } else {
            "📝 Đã chia sẻ bài viết: ${parsed.title.take(40)}"
        }
    }
    return raw
}

@Immutable
internal data class PreviewMediaTarget(
    val sharedKey: String,
    val mediaId: String,
    val caption: String,
)

/**
 * Messenger-style unified MessagesScreen (1-1 E2EE Chat + Real-time Group Chat):
 * - Unified conversation list merging 1-1 Direct Chats and Group Chats with quick filters
 *   (`Tất cả`, `Cá nhân`, `Nhóm`).
 * - TopBar `+` action to create a Group Chat directly from the user's Friends list.
 * - `LazyColumn(reverseLayout = true)` with primitive `key` and distinct `contentType` per message type.
 * - Synchronized frame-by-frame soft keyboard sliding via `WindowInsets.ime`.
 * - GPU-only Swipe-to-Reply + `SharedTransitionLayout` fullscreen image viewer + Media3 1080p video.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable

internal enum class ConversationClearScope(
    val wireValue: String,
    val title: String,
    val description: String,
) {
    SELF(
        wireValue = "self",
        title = "Xóa ở phía tôi",
        description = "Chỉ xóa lịch sử trò chuyện trên thiết bị của bạn. Người kia vẫn thấy toàn bộ tin nhắn.",
    ),
    EVERYONE(
        wireValue = "everyone",
        title = "Xóa toàn bộ (Cả 2 bên)",
        description = "Xóa vĩnh viễn toàn bộ tin nhắn và file đính kèm trong cuộc trò chuyện này cho cả bạn và người kia.",
    ),
}

@Composable

internal enum class InboxNotificationFolder {
    INTERACTION,
    SYSTEM,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable

internal fun Modifier.dismissKeyboardOnEmptyTap(
    focusManager: FocusManager,
    keyboardController: SoftwareKeyboardController?,
): Modifier = pointerInput(focusManager, keyboardController) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downPos = down.position
        var dragged = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if ((change.position - downPos).getDistance() > viewConfiguration.touchSlop) {
                dragged = true
            }
            if (!change.pressed) {
                if (!dragged && !change.isConsumed) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                }
                break
            }
        }
    }
}

@Stable

