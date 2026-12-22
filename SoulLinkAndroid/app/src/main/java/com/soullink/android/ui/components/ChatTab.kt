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
private data class FileAttachmentPayload(
    val fileUrl: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
)

private fun parseFileAttachmentCard(rawContent: String): FileAttachmentPayload? {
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

private fun formatFileSizeLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return String.format(Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
    }
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

private fun copyPickedFileToTempFile(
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
private data class PostShareCardPayload(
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

private fun parsePostShareCard(rawContent: String): PostShareCardPayload? {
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

private fun sanitizeChatSharePreview(raw: String): String {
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
private data class PreviewMediaTarget(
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
fun MessagesScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    currentUserId: String,
    messages: ImmutableList<MessageUiModel>,
    replyingTo: MessageUiModel?,
    scaffoldInnerPadding: PaddingValues,
    activeConversation: ActiveConversationTarget? = null,
    availablePartners: ImmutableList<ChatPartnerUiModel> = persistentListOf(),
    chatGroups: ImmutableList<GroupSummaryUiModel> = persistentListOf(),
    archivedConversations: ImmutableList<ArchivedConversationUiModel> = persistentListOf(),
    showMessageArchive: Boolean = false,
    scrollToMessageId: String? = null,
    wsConnected: Boolean = false,
    typingSubtitle: String? = null,
    isLoadingMessages: Boolean = false,
    isUploadingVideo: Boolean = false,
    videoUploadStatus: String? = null,
    diagnosticError: AppDiagnosticError? = null,
    onSelectPartner: (ChatPartnerUiModel) -> Unit = {},
    onSelectGroup: (GroupSummaryUiModel) -> Unit = {},
    onClearActiveConversation: () -> Unit = {},
    onOpenMessageArchive: () -> Unit = {},
    onCloseMessageArchive: () -> Unit = {},
    onArchiveDirectConversation: (ChatPartnerUiModel) -> Unit = {},
    onArchiveGroupConversation: (GroupSummaryUiModel) -> Unit = {},
    onUnarchiveConversation: (ArchivedConversationUiModel) -> Unit = {},
    onOpenArchivedConversation: (conversationType: String, targetId: String, scrollToMsgId: String?) -> Unit = { _, _, _ -> },
    onConsumeScrollToMessage: () -> Unit = {},
    onCreateGroupChat: suspend (name: String, memberIds: List<String>) -> Result<GroupSummaryUiModel> = { _, _ ->
        Result.failure(IllegalStateException("Chưa cấu hình tạo nhóm"))
    },
    onGroupUpdated: (GroupSummaryUiModel) -> Unit = {},
    onFindFriendsClick: () -> Unit = {},
    onPairCoupleClick: () -> Unit = {},
    onSelectReply: (MessageUiModel) -> Unit,
    onClearReply: () -> Unit,
    onToggleHeart: (String) -> Unit,
    onSetMessageReaction: (messageId: String, emoji: String?) -> Unit = { _, _ -> },
    onDeleteMessageLocally: (String) -> Unit = {},
    onRecallMessage: (String) -> Unit = {},
    onSendMessage: (String) -> Unit,
    onSendFilteredPhoto: (Uri, SoulLinkFilterPreset) -> Unit,
    onSendFilteredVideo: (Uri, SoulLinkFilterPreset) -> Unit,
    onSendEditedPhoto: (MediaEditorResult.Photo) -> Unit = { res ->
        onSendFilteredPhoto(res.exportedUri, SoulLinkFilterPreset.ORIGINAL)
    },
    onSendEditedVideo: (MediaEditorResult.Video) -> Unit = { res ->
        onSendFilteredVideo(res.exportedUri, SoulLinkFilterPreset.ORIGINAL)
    },
    onTypingChanged: (Boolean) -> Unit = {},
    onOpenPinLock: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
    onClearConversation: suspend (target: ActiveConversationTarget, scope: String) -> Result<Unit> = { _, _ ->
        Result.success(Unit)
    },
    onBackFromMessages: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val chatImageLoader = LocalChatImageLoader.current
    val callPermissionRequester = rememberCallPermissionRequester()

    val validActiveTarget = remember(activeConversation, currentUserId) {
        when (activeConversation) {
            is ActiveConversationTarget.Direct -> {
                if (activeConversation.partner.userId.isNotBlank() &&
                    !activeConversation.partner.userId.equals(currentUserId, ignoreCase = true)
                ) {
                    activeConversation
                } else {
                    null
                }
            }
            is ActiveConversationTarget.Group -> activeConversation
            null -> null
        }
    }

    fun startDirectCall(partner: ChatPartnerUiModel, isVideoCall: Boolean) {
        val triggerMode = if (isVideoCall) CallTriggerMode.VIDEO_CALL else CallTriggerMode.VOICE_CALL
        callPermissionRequester.ensurePermissions(triggerMode) { snapshot ->
            if (snapshot.canStartCall(triggerMode)) {
                val callId = java.util.UUID.randomUUID().toString()
                WebRtcCallManager.startOutgoingCall(
                    context = context,
                    callId = callId,
                    peerId = partner.userId,
                    peerName = partner.displayName,
                    peerAvatar = partner.avatarUrl,
                    isVideoCall = isVideoCall,
                )
                CallForegroundService.startCallService(
                    context = context,
                    callId = callId,
                    peerId = partner.userId,
                    peerName = partner.displayName,
                    peerAvatar = partner.avatarUrl,
                    isVideoCall = isVideoCall,
                    isIncoming = false,
                    status = CallSessionStatus.CONNECTING,
                )
                context.startActivity(
                    CallActivity.createIntent(
                        context = context,
                        callId = callId,
                        peerId = partner.userId,
                        peerName = partner.displayName,
                        peerAvatar = partner.avatarUrl,
                        isVideoCall = isVideoCall,
                        isIncoming = false,
                    ),
                )
            }
        }
    }

    if (validActiveTarget == null && showMessageArchive) {
        val coreDiagnosticMap by stateViewModel.diagnosticErrors.collectAsState()
        ArchivedMessagesScreen(
            engine = engine,
            imageLoader = imageLoader,
            archivedConversations = archivedConversations,
            scaffoldInnerPadding = scaffoldInnerPadding,
            diagnosticError = stateViewModel.resolveArchiveDiagnosticError(coreDiagnosticMap),
            onBack = onCloseMessageArchive,
            onOpenConversation = onOpenArchivedConversation,
            onUnarchiveConversation = onUnarchiveConversation,
        )
        return
    }

    // Khôi phục đúng bản nháp & vị trí cuộn của từng phòng chat qua SavedStateHandle
    val convKey = stateViewModel.conversationKey(validActiveTarget)
    val initialChatScroll = remember(convKey) { stateViewModel.getChatScroll(convKey) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialChatScroll.first,
        initialFirstVisibleItemScrollOffset = initialChatScroll.second,
    )
    LaunchedEffect(listState, convKey) {
        if (convKey.isNotBlank()) {
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
                .distinctUntilChanged()
                .collect { (idx, offset) ->
                    stateViewModel.setChatScroll(convKey, idx, offset)
                }
        }
    }

    val pickerListState = rememberLazyListState(
        initialFirstVisibleItemIndex = stateViewModel.pickerScrollIndex,
        initialFirstVisibleItemScrollOffset = stateViewModel.pickerScrollOffset,
    )
    LaunchedEffect(pickerListState) {
        snapshotFlow {
            pickerListState.firstVisibleItemIndex to pickerListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (idx, offset) ->
                stateViewModel.updatePickerScroll(idx, offset)
            }
    }

    var draft by remember(convKey) { mutableStateOf(stateViewModel.getChatDraft(convKey)) }
    var selectedFilter by rememberSaveable { mutableStateOf(ConversationFilter.ALL) }
    var previewTarget by remember { mutableStateOf<PreviewMediaTarget?>(null) }
    var viewingSharedPost by remember { mutableStateOf<PostShareCardPayload?>(null) }
    var viewingReplyStory by remember { mutableStateOf<StoryItemUiModel?>(null) }
    var unavailableStoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingFilterDraft by rememberSaveable(stateSaver = MediaFilterDraftSaver) {
        mutableStateOf<MediaFilterDraft?>(null)
    }
    var showInAppCamera by rememberSaveable { mutableStateOf(false) }
    var showCreateGroupChatDialog by rememberSaveable { mutableStateOf(false) }
    var showSearchUsersDialog by rememberSaveable { mutableStateOf(false) }
    var showGroupMembersDialog by rememberSaveable { mutableStateOf(false) }
    var showActiveChatMenu by remember { mutableStateOf(false) }
    var conversationPendingClear by remember { mutableStateOf<ActiveConversationTarget?>(null) }
    var reportDirectTarget by remember { mutableStateOf<ActiveConversationTarget.Direct?>(null) }
    var reportSuccessNotice by remember { mutableStateOf<String?>(null) }
    var isClearingConversation by remember { mutableStateOf(false) }
    var clearConversationError by remember { mutableStateOf<String?>(null) }
    var selectedActionMessage by remember { mutableStateOf<MessageUiModel?>(null) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    var highlightJob by remember { mutableStateOf<Job?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val screenScope = rememberCoroutineScope()

    fun scrollToAndHighlightMessage(targetId: String?) {
        val cleanId = targetId?.takeIf { it.isNotBlank() } ?: return
        val idx = messages.indexOfFirst { it.id == cleanId }
        if (idx < 0) return
        highlightJob?.cancel()
        highlightJob = screenScope.launch {
            listState.animateScrollToItem(idx)
            highlightedMessageId = cleanId
            delay(1500L)
            if (highlightedMessageId == cleanId) {
                highlightedMessageId = null
            }
        }
    }

    var hasMissingChatKey by remember { mutableStateOf(false) }
    var showUnlockChatKeyDialog by rememberSaveable { mutableStateOf(false) }
    var unlockKeyPassphrase by rememberSaveable { mutableStateOf("") }
    var unlockKeyError by remember { mutableStateOf<String?>(null) }
    var isUnlockingChatKey by remember { mutableStateOf(false) }

    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            val cloudStatus = withContext(Dispatchers.IO) {
                runCatching { engine.fetchCloudStatus() }.getOrNull()
            }
            val hasLocal = com.soullink.android.security.ChatBackupKeyManager.hasLocalKey(
                context = context,
                userId = currentUserId,
            )
            hasMissingChatKey = (cloudStatus?.hasChatKey == true) && !hasLocal
        }
    }

    val nonSelfPartners = remember(availablePartners, currentUserId) {
        availablePartners.filter {
            it.userId.isNotBlank() && !it.userId.equals(currentUserId, ignoreCase = true)
        }
    }

    val archivedDirectIds = remember(archivedConversations) {
        archivedConversations
            .filter { it.isDirect }
            .map { it.targetId.lowercase() }
            .toSet()
    }
    val archivedGroupIds = remember(archivedConversations) {
        archivedConversations
            .filterNot { it.isDirect }
            .map { it.targetId.lowercase() }
            .toSet()
    }
    val visiblePartners = remember(nonSelfPartners, archivedDirectIds) {
        nonSelfPartners.filterNot { it.userId.lowercase() in archivedDirectIds }
    }
    val visibleGroups = remember(chatGroups, archivedGroupIds) {
        chatGroups.filterNot { it.id.lowercase() in archivedGroupIds }
    }

    var activeNotificationFolder by remember { mutableStateOf<InboxNotificationFolder?>(null) }

    BackHandler(enabled = activeNotificationFolder != null && validActiveTarget == null && previewTarget == null) {
        activeNotificationFolder = null
    }

    BackHandler(enabled = validActiveTarget != null && previewTarget == null) {
        onClearActiveConversation()
    }

    BackHandler(
        enabled = validActiveTarget == null &&
            activeNotificationFolder == null &&
            !showMessageArchive &&
            previewTarget == null &&
            onBackFromMessages != null,
    ) {
        onBackFromMessages?.invoke()
    }

    var isSendingLocation by remember { mutableStateOf(false) }

    fun dispatchCurrentLocationToPartner(partnerId: String) {
        if (isSendingLocation) return
        screenScope.launch {
            isSendingLocation = true
            try {
                val coords = withContext(Dispatchers.IO) {
                    LocationTracker.resolveCurrentCoordinates(context)
                }
                if (coords != null) {
                    haptics.onPinUnlockSuccess()
                    stateViewModel.sendDirectLocationMessage(
                        partnerId = partnerId,
                        latitude = coords.latitude,
                        longitude = coords.longitude,
                        address = coords.areaName,
                    )
                } else {
                    haptics.onPinUnlockError()
                    snackbarHostState.showSnackbar("Không thể lấy vị trí GPS hiện tại. Vui lòng bật định vị và thử lại.")
                }
            } finally {
                isSendingLocation = false
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it } || LocationTracker.hasAnyLocationPermission(context)
        val partnerId = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner?.userId
        if (granted && !partnerId.isNullOrBlank()) {
            dispatchCurrentLocationToPartner(partnerId)
        } else if (!granted) {
            screenScope.launch {
                snackbarHostState.showSnackbar("Cần cấp quyền vị trí để gửi tọa độ hẹn gặp.")
            }
        }
    }

    var pendingMediaUris by remember(convKey) { mutableStateOf<List<Uri>>(emptyList()) }
    var isUploadingFile by remember { mutableStateOf(false) }
    val syncedReactions = remember(convKey) { mutableStateMapOf<String, List<MessageReactionRecord>>() }

    LaunchedEffect(validActiveTarget) {
        val active = validActiveTarget ?: return@LaunchedEffect
        val (convType, targetId) = when (active) {
            is ActiveConversationTarget.Direct -> "DIRECT" to active.partner.userId
            is ActiveConversationTarget.Group -> "GROUP" to active.group.id
        }
        while (true) {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { engine.fetchConversationReactions(convType, targetId) }.getOrNull()
            }
            if (fetched != null) {
                val activeIds = fetched.map { it.messageId }.toSet()
                val toRemove = syncedReactions.keys.filter { it !in activeIds }
                toRemove.forEach { syncedReactions.remove(it) }
                fetched.forEach { update ->
                    syncedReactions[update.messageId] = update.reactions
                }
            }
            delay(2000L)
        }
    }

    fun dispatchReaction(messageId: String, emoji: String?) {
        onSetMessageReaction(messageId, emoji)
        val currentList = syncedReactions[messageId].orEmpty().toMutableList()
        currentList.removeAll { it.userId.equals(currentUserId, ignoreCase = true) }
        if (!emoji.isNullOrBlank()) {
            currentList.add(
                MessageReactionRecord(
                    userId = currentUserId,
                    emoji = emoji,
                    createdAt = null,
                )
            )
        }
        if (currentList.isEmpty()) {
            syncedReactions.remove(messageId)
        } else {
            syncedReactions[messageId] = currentList
        }
        if (!messageId.startsWith("local-")) {
            screenScope.launch {
                val serverList = withContext(Dispatchers.IO) {
                    runCatching { engine.sendMessageReaction(messageId, emoji) }.getOrNull()
                }
                if (serverList != null) {
                    if (serverList.isEmpty()) {
                        syncedReactions.remove(messageId)
                    } else {
                        syncedReactions[messageId] = serverList
                    }
                }
            }
        }
    }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            haptics.onSegmentTick()
            pendingMediaUris = (pendingMediaUris + uris).distinct().take(10)
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            screenScope.launch {
                isUploadingFile = true
                var tempFile: java.io.File? = null
                try {
                    val (fileName, mimeType, copiedFile) = withContext(Dispatchers.IO) {
                        copyPickedFileToTempFile(context, uri)
                    }
                    tempFile = copiedFile
                    val targetPeerId = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner?.userId
                    val uploaded = withContext(Dispatchers.IO) {
                        engine.uploadChatFileFromPath(targetPeerId, fileName, mimeType, copiedFile.absolutePath)
                    }
                    val payloadJson = JSONObject().apply {
                        put("type", "file")
                        put("file_url", uploaded.fileUrl)
                        put("file_name", uploaded.fileName)
                        put("file_size", uploaded.fileSize)
                        put("mime_type", uploaded.mimeType)
                    }.toString()
                    onSendMessage("$FILE_ATTACHMENT_MARKER$payloadJson")
                    haptics.onPinUnlockSuccess()
                } catch (err: Throwable) {
                    haptics.onPinUnlockError()
                    snackbarHostState.showSnackbar(
                        err.message ?: "Không thể tải tệp tin lên máy chủ"
                    )
                } finally {
                    tempFile?.let { file -> runCatching { file.delete() } }
                    isUploadingFile = false
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingFilterDraft = MediaFilterDraft.Video(uri)
        }
    }

    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val latestImeBottomPx by rememberUpdatedState(imeBottomPx)
    val latestMessagesSize by rememberUpdatedState(messages.size)
    val latestScrollToMessageId by rememberUpdatedState(scrollToMessageId)
    var prevTopMessageId by remember(validActiveTarget) { mutableStateOf(messages.firstOrNull()?.id) }

    // Cuộn xuống tin nhắn mới nhất (index 0 trong reverseLayout) khi có tin nhắn mới gửi/nhận
    LaunchedEffect(validActiveTarget, messages.firstOrNull()?.id, messages.size) {
        val newestMsg = messages.firstOrNull() ?: return@LaunchedEffect
        val isNewTop = newestMsg.id != prevTopMessageId
        prevTopMessageId = newestMsg.id
        if (scrollToMessageId.isNullOrBlank() && isNewTop) {
            if (newestMsg.isMine || listState.firstVisibleItemIndex <= 2) {
                listState.animateScrollToItem(0)
            }
        }
    }

    // Tự động cuộn xuống tin nhắn mới nhất sau khi bàn phím mở hoàn tất
    LaunchedEffect(validActiveTarget, listState) {
        if (validActiveTarget == null) return@LaunchedEffect
        var wasImeOpen = latestImeBottomPx > 0
        snapshotFlow { latestImeBottomPx }
            .collectLatest { currentPx ->
                val isOpenNow = currentPx > 0
                if (isOpenNow && !wasImeOpen) {
                    delay(120L)
                    if (latestScrollToMessageId.isNullOrBlank() && latestMessagesSize > 0) {
                        listState.animateScrollToItem(0)
                    }
                    wasImeOpen = true
                } else if (!isOpenNow) {
                    wasImeOpen = false
                }
            }
    }

    // Tự động cuộn xuống cuối khung chat khi đối phương bắt đầu gõ ("Đang nhắn...")
    LaunchedEffect(validActiveTarget, typingSubtitle) {
        if (validActiveTarget != null && !typingSubtitle.isNullOrBlank() && messages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    // Nhảy thẳng tới vị trí tin nhắn tìm được từ Kho lưu trữ
    LaunchedEffect(messages, scrollToMessageId, validActiveTarget) {
        val targetId = scrollToMessageId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (validActiveTarget == null || messages.isEmpty()) return@LaunchedEffect
        val idx = messages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
            highlightedMessageId = targetId
            onConsumeScrollToMessage()
            delay(1500L)
            if (highlightedMessageId == targetId) {
                highlightedMessageId = null
            }
        }
    }

    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        val sharedScope = this

        AnimatedVisibility(
            visible = previewTarget == null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val animatedVisibilityScope = this
            val scope = rememberCoroutineScope()
            val chatBackdropState = rememberLiquidGlassBackdropState()
            val chatMotionState = rememberLiquidGlassMotionState()
            val chatScrollConnection = rememberLiquidGlassScrollConnection(chatMotionState, scope)
            val bottomNavInset = WindowInsets(bottom = scaffoldInnerPadding.calculateBottomPadding())
            val composerBottomInsets = WindowInsets.ime.union(bottomNavInset)
            var composerContentHeightPx by remember { mutableIntStateOf(0) }
            val composerClearanceDp = if (composerContentHeightPx > 0) {
                with(density) { composerContentHeightPx.toDp() }
            } else {
                96.dp
            }
            val navBottomInsetPx = with(density) { scaffoldInnerPadding.calculateBottomPadding().roundToPx() }
            val navClearingImeDp = with(density) { (navBottomInsetPx - imeBottomPx).coerceAtLeast(0).toDp() }
            var topBarHeightPx by remember { mutableIntStateOf(0) }
            val listTopPadding = if (topBarHeightPx > 0) {
                with(density) { topBarHeightPx.toDp() } + 8.dp
            } else {
                scaffoldInnerPadding.calculateTopPadding() + 92.dp
            }
            val listBottomPadding = navClearingImeDp + composerClearanceDp
            val isDarkChatTheme = LocalLiquidGlassDarkTheme.current
            val baseBgColor = if (isDarkChatTheme) Color(0xFF000000) else Color(0xFFF8F9FA)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Horizontal)),
            ) {
                // Messages or Unified Conversation List scroll underneath the floating Liquid TopAppBar
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlassBackdropSource(chatBackdropState)
                        .background(baseBgColor),
                ) {
                    val selectedNotificationFolder = activeNotificationFolder
                    when {
                        validActiveTarget == null && selectedNotificationFolder != null -> {
                            InboxNotificationsFolderScreen(
                                folder = selectedNotificationFolder,
                                stateViewModel = stateViewModel,
                                engine = engine,
                                imageLoader = imageLoader,
                                contentPadding = PaddingValues(
                                    top = listTopPadding,
                                    bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                                ),
                                onBack = { activeNotificationFolder = null },
                                onOpenUserProfile = onOpenUserProfile,
                            )
                        }
                        validActiveTarget == null -> {
                            LaunchedEffect(Unit) {
                                stateViewModel.refreshFriendsMoods()
                            }
                            UnifiedConversationPickerList(
                                partners = visiblePartners,
                                chatGroups = visibleGroups,
                                notifications = stateViewModel.notifications,
                                systemNotifications = stateViewModel.systemNotifications,
                                unreadSystemNotificationsCount = stateViewModel.unreadSystemNotificationsCount,
                                activeLiveRooms = stateViewModel.activeLiveRooms,
                                onOpenLiveRoom = { room -> stateViewModel.openLiveRoom(room) },
                                friendsMoods = stateViewModel.friendsMoods,
                                myCurrentMood = stateViewModel.coupleState.currentMood,
                                myDisplayName = stateViewModel.profile.displayName.ifBlank { stateViewModel.profile.username.ifBlank { "Bạn" } },
                                myAvatarUrl = stateViewModel.profile.avatarUrl,
                                onUpdateMyMood = { emoji, statusText ->
                                    scope.launch {
                                        stateViewModel.updateMyMoodStatus(emoji, statusText)
                                    }
                                },
                                archivedCount = archivedConversations.size,
                                selectedFilter = selectedFilter,
                                listState = pickerListState,
                                palette = palette,
                                haptics = haptics,
                                imageLoader = imageLoader,
                                motionState = chatMotionState,
                                contentPadding = PaddingValues(
                                    top = listTopPadding,
                                    bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                                ),
                                onOpenNotificationFolder = { folder ->
                                    haptics.onSegmentTick()
                                    activeNotificationFolder = folder
                                },
                                onOpenMessageArchive = {
                                    haptics.onSegmentTick()
                                    onOpenMessageArchive()
                                },
                                onSelectFilter = { filter ->
                                    haptics.onSegmentTick()
                                    selectedFilter = filter
                                },
                                onSelectPartner = { chosen ->
                                    haptics.onSegmentTick()
                                    onSelectPartner(chosen)
                                },
                                onSelectGroup = { chosen ->
                                    haptics.onSegmentTick()
                                    onSelectGroup(chosen)
                                },
                                onArchivePartner = { partner ->
                                    onArchiveDirectConversation(partner)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Đã lưu trữ cuộc trò chuyện với ${partner.displayName}",
                                            actionLabel = "Hoàn tác",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            onUnarchiveConversation(
                                                ArchivedConversationUiModel(
                                                    conversationType = "DIRECT",
                                                    targetId = partner.userId,
                                                    title = partner.displayName,
                                                    subtitle = "@${partner.username}",
                                                    avatarUrl = partner.avatarUrl,
                                                    lastMessagePreview = null,
                                                    archivedAt = "",
                                                )
                                            )
                                        }
                                    }
                                },
                                onArchiveGroup = { group ->
                                    onArchiveGroupConversation(group)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Đã lưu trữ nhóm \"${group.name}\"",
                                            actionLabel = "Hoàn tác",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            onUnarchiveConversation(
                                                ArchivedConversationUiModel(
                                                    conversationType = "GROUP",
                                                    targetId = group.id,
                                                    title = group.name,
                                                    subtitle = "Nhóm Chat",
                                                    avatarUrl = group.avatarUrl,
                                                    lastMessagePreview = group.lastMessagePreview,
                                                    archivedAt = "",
                                                )
                                            )
                                        }
                                    }
                                },
                                onOpenUserProfile = onOpenUserProfile,
                                onRequestClearConversation = { target ->
                                    clearConversationError = null
                                    conversationPendingClear = target
                                },
                                onCreateGroupClick = {
                                    haptics.onSegmentTick()
                                    showCreateGroupChatDialog = true
                                },
                                onFindFriendsClick = {
                                    haptics.onSegmentTick()
                                    onFindFriendsClick()
                                },
                                onPairCoupleClick = {
                                    haptics.onSegmentTick()
                                    onPairCoupleClick()
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .liquidGlassScrollMotion(chatScrollConnection),
                            )
                        }
                        isLoadingMessages && messages.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .padding(top = listTopPadding, bottom = listBottomPadding),
                                contentAlignment = Alignment.Center,
                            ) {
                                MeyinLoadingIndicator()
                            }
                        }
                        messages.isEmpty() -> {
                            ChatRoomReadyEmptyState(
                                activeTarget = validActiveTarget,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .padding(top = listTopPadding, bottom = listBottomPadding),
                            )
                        }
                        else -> {
                            val isGroupRoom = validActiveTarget is ActiveConversationTarget.Group
                            ChatMessagesLazyList(
                                engine = engine,
                                messages = messages,
                                syncedReactions = syncedReactions,
                                unavailableStoryIds = unavailableStoryIds,
                                showSenderName = isGroupRoom,
                                highlightedMessageId = highlightedMessageId,
                                listState = listState,
                                haptics = haptics,
                                palette = palette,
                                imageLoader = chatImageLoader,
                                sharedTransitionScope = sharedScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                motionState = chatMotionState,
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = listTopPadding,
                                    bottom = listBottomPadding,
                                ),
                                onSelectReply = onSelectReply,
                                onToggleHeart = { msgId ->
                                    val target = messages.firstOrNull { it.id == msgId }
                                    val nextEmoji = if (target?.isLiked == true || target?.reactionEmoji == "❤️") {
                                        null
                                    } else {
                                        "❤️"
                                    }
                                    onToggleHeart(msgId)
                                    dispatchReaction(msgId, nextEmoji)
                                },
                                onLongPressMessage = { msg -> selectedActionMessage = msg },
                                onClickReplyTarget = { replyId -> scrollToAndHighlightMessage(replyId) },
                                onOpenReplyStory = { quote ->
                                    val nowMs = System.currentTimeMillis()
                                    if (quote.storyId.isBlank() ||
                                        quote.storyId in unavailableStoryIds ||
                                        (quote.expiresAtMs > 0L && nowMs >= quote.expiresAtMs)
                                    ) {
                                        if (quote.storyId.isNotBlank()) {
                                            unavailableStoryIds = unavailableStoryIds + quote.storyId
                                        }
                                        screenScope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar("Tin (Story) này không còn khả dụng")
                                        }
                                    } else {
                                        screenScope.launch {
                                            val fetched = withContext(Dispatchers.IO) {
                                                runCatching { engine.fetchStoryById(quote.storyId).toUiModel() }
                                            }
                                            val story = fetched.getOrNull()
                                            if (story == null ||
                                                story.isExpired ||
                                                (story.expiresAtMs > 0L && System.currentTimeMillis() >= story.expiresAtMs)
                                            ) {
                                                unavailableStoryIds = unavailableStoryIds + quote.storyId
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar("Tin (Story) này không còn khả dụng")
                                            } else {
                                                viewingReplyStory = story
                                            }
                                        }
                                    }
                                },
                                onOpenSharedPost = { sharedPayload -> viewingSharedPost = sharedPayload },
                                onDownloadFile = { filePayload ->
                                    screenScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            message = "Đang tải ${filePayload.fileName} vào Download/Meyin...",
                                            duration = SnackbarDuration.Short,
                                        )
                                        val res = downloadAndOpenChatFile(context, engine, filePayload)
                                        res.onFailure { err ->
                                            snackbarHostState.showSnackbar(
                                                err.message ?: "Không thể tải hoặc mở tệp tin"
                                            )
                                        }
                                    }
                                },
                                onOpenImage = { target ->
                                    haptics.onSegmentTick()
                                    previewTarget = target
                                },
                                onCallBack = { isVideo ->
                                    val direct = validActiveTarget as? ActiveConversationTarget.Direct
                                    if (direct != null) {
                                        haptics.onSegmentTick()
                                        startDirectCall(direct.partner, isVideo)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .liquidGlassScrollMotion(chatScrollConnection),
                            )
                        }
                    }
                    if (validActiveTarget == null && diagnosticError != null && !diagnosticError.isSessionExpiredBanner()) {
                        InlineErrorDiagnosticText(
                            error = diagnosticError,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(top = listTopPadding, start = 16.dp, end = 16.dp),
                        )
                    }
                    if (hasMissingChatKey) {
                        Card(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(top = listTopPadding, start = 16.dp, end = 16.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Tin nhắn đã được mã hóa đầu cuối",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "Nhập Mã khóa đoạn chat để giải mã & khôi phục lịch sử tin nhắn",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                Button(
                                    onClick = { showUnlockChatKeyDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Nhập Mã khóa đoạn chat")
                                }
                            }
                        }
                    }
                }

                ProvideLiquidGlassBackdrop(chatBackdropState) {
                    // TopBar với statusBarsPadding, khung viền 12dp đều 4 cạnh và căn giữa theo chiều dọc 56dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .onSizeChanged { topBarHeightPx = it.height }
                            .statusBarsPadding()
                            .padding(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, Color(0xFF262626)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when {
                                    validActiveTarget != null -> {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onClearActiveConversation()
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Danh sách hội thoại",
                                            )
                                        }
                                    }
                                    onBackFromMessages != null -> {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onBackFromMessages()
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Quay lại",
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    val directPartner = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = if (directPartner != null) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    haptics.onSegmentTick()
                                                    onOpenUserProfile(directPartner.userId)
                                                }
                                                .padding(vertical = 2.dp, horizontal = 2.dp)
                                        } else {
                                            Modifier
                                        },
                                    ) {
                                        if (directPartner != null) {
                                            val isFriendOrCouple = directPartner.relationType.equals("friend", ignoreCase = true) ||
                                                directPartner.relationType.equals("couple", ignoreCase = true)
                                            FeedAuthorAvatar(
                                                avatarUrl = directPartner.avatarUrl,
                                                displayName = directPartner.displayName,
                                                imageLoader = imageLoader,
                                                sizeDp = 30,
                                                showOnlineRing = directPartner.isOnline && isFriendOrCouple,
                                                onlineRingColor = palette.onlineBadgeColor,
                                            )
                                        }
                                        Text(
                                            text = when (validActiveTarget) {
                                                is ActiveConversationTarget.Direct -> validActiveTarget.partner.displayName
                                                is ActiveConversationTarget.Group -> validActiveTarget.group.name
                                                null -> "Tin nhắn"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        when (validActiveTarget) {
                                            is ActiveConversationTarget.Direct -> {
                                                if (validActiveTarget.partner.isVerifiedRealUser) {
                                                    VerifiedRealUserBadge(compact = true)
                                                }
                                                if (validActiveTarget.partner.sellerTier.equals("pro", ignoreCase = true)) {
                                                    ProSellerBadge(compact = true)
                                                }
                                            }
                                            is ActiveConversationTarget.Group -> {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    shape = RoundedCornerShape(999.dp),
                                                ) {
                                                    Text(
                                                        text = "Nhóm · ${validActiveTarget.group.membersCount}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            null -> Unit
                                        }
                                    }
                                    if (validActiveTarget != null) {
                                        val isDirectOnline = (validActiveTarget as? ActiveConversationTarget.Direct)
                                            ?.partner?.isOnline == true
                                        val subText = when (validActiveTarget) {
                                            is ActiveConversationTarget.Direct -> {
                                                if (isDirectOnline) {
                                                    "● Đang hoạt động"
                                                } else {
                                                    "@${validActiveTarget.partner.username} · E2EE · Vuốt để trả lời"
                                                }
                                            }
                                            is ActiveConversationTarget.Group -> {
                                                "Nhóm Chat · ${if (wsConnected) "Trực tuyến" else "Đang kết nối..."}"
                                            }
                                        }
                                        Text(
                                            text = subText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isDirectOnline) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isDirectOnline) {
                                                ONLINE_GREEN
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (validActiveTarget == null) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onOpenMessageArchive()
                                            },
                                        ) {
                                            if (archivedConversations.isNotEmpty()) {
                                                BadgedBox(
                                                    badge = {
                                                        Badge {
                                                            Text("${archivedConversations.size}")
                                                        }
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Archive,
                                                        contentDescription = "Kho lưu trữ tin nhắn",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Archive,
                                                    contentDescription = "Kho lưu trữ tin nhắn",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showCreateGroupChatDialog = true
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = "Tạo Nhóm Chat",
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                    } else if (validActiveTarget is ActiveConversationTarget.Direct) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                startDirectCall(validActiveTarget.partner, isVideoCall = false)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Call,
                                                contentDescription = "Gọi thoại",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                startDirectCall(validActiveTarget.partner, isVideoCall = true)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Videocam,
                                                contentDescription = "Gọi video",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else if (validActiveTarget is ActiveConversationTarget.Group) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showGroupMembersDialog = true
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Group,
                                                contentDescription = "Thành viên nhóm chat",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (validActiveTarget == null) {
                                        IconButton(onClick = {
                                            haptics.onSegmentTick()
                                            showSearchUsersDialog = true
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Search,
                                                contentDescription = "Tìm kiếm người dùng để nhắn tin",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else {
                                        IconButton(onClick = {
                                            haptics.onSegmentTick()
                                            onOpenPinLock()
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = "Mở khóa PIN",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (validActiveTarget != null) {
                                        Box {
                                            IconButton(
                                                onClick = {
                                                    haptics.onSegmentTick()
                                                    showActiveChatMenu = true
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MoreVert,
                                                    contentDescription = "Tùy chọn cuộc trò chuyện",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showActiveChatMenu,
                                                onDismissRequest = { showActiveChatMenu = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Xóa đoạn chat",
                                                            color = MaterialTheme.colorScheme.error,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Default.DeleteOutline,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.error,
                                                        )
                                                    },
                                                    onClick = {
                                                        showActiveChatMenu = false
                                                        clearConversationError = null
                                                        conversationPendingClear = validActiveTarget
                                                    },
                                                )
                                                if (validActiveTarget is ActiveConversationTarget.Direct) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = "Báo cáo vi phạm",
                                                                color = MaterialTheme.colorScheme.error,
                                                                fontWeight = FontWeight.SemiBold,
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Default.Flag,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.error,
                                                            )
                                                        },
                                                        onClick = {
                                                            showActiveChatMenu = false
                                                            reportDirectTarget = validActiveTarget
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Render message composer when either a 1-1 partner or a Group Chat is active
                    if (validActiveTarget != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .windowInsetsPadding(composerBottomInsets),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { composerContentHeightPx = it.height }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                            AnimatedVisibility(visible = diagnosticError != null && !diagnosticError.isSessionExpiredBanner()) {
                                InlineErrorDiagnosticText(
                                    error = diagnosticError,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            AnimatedVisibility(visible = !typingSubtitle.isNullOrBlank()) {
                                val typingLabel = if (validActiveTarget is ActiveConversationTarget.Group) {
                                    typingSubtitle.orEmpty().replace("đang nhập", "đang nhắn")
                                } else {
                                    "Đang nhắn..."
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Text(
                                            text = typingLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = isUploadingVideo || isUploadingFile || !videoUploadStatus.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val statusLabel = when {
                                            isUploadingFile -> "Đang tải tệp đính kèm lên..."
                                            !videoUploadStatus.isNullOrBlank() -> videoUploadStatus
                                            else -> null
                                        }
                                        if (!statusLabel.isNullOrBlank()) {
                                            Text(
                                                text = statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                        if (isUploadingVideo || isUploadingFile) {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = pendingMediaUris.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Đã chọn ${pendingMediaUris.size}/10 ảnh/video",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "Xóa tất cả",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.clickable {
                                                    pendingMediaUris = emptyList()
                                                },
                                            )
                                        }
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(
                                                items = pendingMediaUris,
                                                key = { it.toString() },
                                                contentType = { "pending_media_thumb" },
                                            ) { uri ->
                                                val isVideo = context.contentResolver
                                                    .getType(uri)
                                                    ?.startsWith("video/") == true
                                                Box(
                                                    modifier = Modifier
                                                        .size(72.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                ) {
                                                    AsyncImage(
                                                        model = uri,
                                                        imageLoader = imageLoader,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                    if (isVideo) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier
                                                                .align(Alignment.Center)
                                                                .size(26.dp)
                                                                .clip(CircleShape)
                                                                .background(Color.Black.copy(alpha = 0.6f)),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.PlayArrow,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        onClick = {
                                                            haptics.onSegmentTick()
                                                            pendingMediaUris = pendingMediaUris.filterNot { it == uri }
                                                        },
                                                        shape = CircleShape,
                                                        color = Color.Black.copy(alpha = 0.7f),
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(4.dp)
                                                            .size(20.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = Icons.Default.Close,
                                                                contentDescription = "Xóa ảnh",
                                                                tint = Color.White,
                                                                modifier = Modifier.size(13.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = replyingTo != null) {
                                replyingTo?.let { target ->
                                    ReplyPreviewBanner(
                                        target = target,
                                        motionState = chatMotionState,
                                        onClearReply = onClearReply,
                                    )
                                }
                            }

                            ChatMessageComposer(
                                draft = draft,
                                hasPendingMedia = pendingMediaUris.isNotEmpty(),
                                isUploadingVideo = isUploadingVideo || isUploadingFile,
                                motionState = chatMotionState,
                                onDraftChange = { next ->
                                    val wasEmpty = draft.isBlank()
                                    val nowEmpty = next.isBlank()
                                    draft = next
                                    stateViewModel.setChatDraft(convKey, next)
                                    if (wasEmpty != nowEmpty) {
                                        onTypingChanged(!nowEmpty)
                                    }
                                },
                                onPickPhoto = {
                                    haptics.onSegmentTick()
                                    multiMediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                onPickVideo = {
                                    haptics.onSegmentTick()
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onPickDocument = {
                                    haptics.onSegmentTick()
                                    documentPicker.launch(arrayOf("*/*"))
                                },
                                onOpenCamera = {
                                    haptics.onSegmentTick()
                                    showInAppCamera = true
                                },
                                onSendLocation = if (validActiveTarget is ActiveConversationTarget.Direct) {
                                    {
                                        haptics.onSegmentTick()
                                        val pid = validActiveTarget.partner.userId
                                        if (LocationTracker.hasAnyLocationPermission(context)) {
                                            dispatchCurrentLocationToPartner(pid)
                                        } else {
                                            LocationTracker.markPermissionRequested(context)
                                            locationPermissionLauncher.launch(LocationTracker.REQUIRED_PERMISSIONS)
                                        }
                                    }
                                } else {
                                    null
                                },
                                isSendingLocation = isSendingLocation,
                                onCommitContentUri = { uri ->
                                    haptics.onPinDigitTap()
                                    onSendFilteredPhoto(uri, SoulLinkFilterPreset.ORIGINAL)
                                },
                                onSend = {
                                    val trimmed = draft.trim()
                                    val mediaBatch = pendingMediaUris
                                    if (trimmed.isNotEmpty() || mediaBatch.isNotEmpty()) {
                                        haptics.onPinDigitTap()
                                        if (trimmed.isNotEmpty()) {
                                            onSendMessage(trimmed)
                                            draft = ""
                                            stateViewModel.setChatDraft(convKey, "")
                                            onTypingChanged(false)
                                        }
                                        if (mediaBatch.isNotEmpty()) {
                                            pendingMediaUris = emptyList()
                                            mediaBatch.forEach { uri ->
                                                val isVideo = context.contentResolver
                                                    .getType(uri)
                                                    ?.startsWith("video/") == true
                                                if (isVideo) {
                                                    onSendFilteredVideo(uri, SoulLinkFilterPreset.ORIGINAL)
                                                } else {
                                                    onSendFilteredPhoto(uri, SoulLinkFilterPreset.ORIGINAL)
                                                }
                                            }
                                        }
                                    }
                                },
                            )
                            }
                        }
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = scaffoldInnerPadding.calculateBottomPadding() + 12.dp,
                        ),
                )
            }
        }

        AnimatedVisibility(
            visible = previewTarget != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val viewerScope = this
            previewTarget?.let { target ->
                FullscreenEncryptedImageViewer(
                    target = target,
                    imageLoader = chatImageLoader,
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = viewerScope,
                    onClose = { previewTarget = null },
                )
            }
        }
    }

    if (showInAppCamera) {
        InAppCameraScreen(
            initialMode = InAppCameraMode.PHOTO,
            onDismiss = { showInAppCamera = false },
            onMediaCaptured = { uri, isVideo ->
                showInAppCamera = false
                pendingFilterDraft = if (isVideo) {
                    MediaFilterDraft.Video(uri)
                } else {
                    MediaFilterDraft.Photo(uri)
                }
            },
        )
    }

    pendingFilterDraft?.let { mediaDraft ->
        MediaEditorOverlay(
            draft = mediaDraft,
            engine = engine,
            editorContext = MediaEditorContext.CHAT,
            confirmLabel = "Gửi",
            onDismiss = { pendingFilterDraft = null },
            onConfirm = { result ->
                pendingFilterDraft = null
                when (result) {
                    is MediaEditorResult.Photo -> onSendEditedPhoto(result)
                    is MediaEditorResult.Video -> onSendEditedVideo(result)
                }
            },
        )
    }

    if (showCreateGroupChatDialog) {
        CreateGroupChatDialog(
            partners = nonSelfPartners,
            imageLoader = imageLoader,
            onDismiss = { showCreateGroupChatDialog = false },
            onCreate = onCreateGroupChat,
            onCreated = { created ->
                showCreateGroupChatDialog = false
                onSelectGroup(created)
            },
        )
    }

    if (showSearchUsersDialog) {
        MessageUserSearchDialog(
            engine = engine,
            currentUserId = currentUserId,
            suggestedPartners = nonSelfPartners,
            imageLoader = imageLoader,
            onDismiss = { showSearchUsersDialog = false },
            onSelectPartner = { partner ->
                showSearchUsersDialog = false
                onSelectPartner(partner)
            },
        )
    }

    val activeGroupTarget = validActiveTarget as? ActiveConversationTarget.Group
    if (showGroupMembersDialog && activeGroupTarget != null) {
        GroupMembersDialog(
            group = activeGroupTarget.group,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { showGroupMembersDialog = false },
            onMemberInvited = {
                onGroupUpdated(
                    activeGroupTarget.group.copy(
                        membersCount = activeGroupTarget.group.membersCount + 1,
                    )
                )
            },
        )
    }

    viewingSharedPost?.let { sharedPayload ->
        SharedPostViewerDialog(
            payload = sharedPayload,
            engine = engine,
            imageLoader = chatImageLoader,
            onAuthorClick = { uid ->
                viewingSharedPost = null
                onOpenUserProfile(uid)
            },
            onDismiss = { viewingSharedPost = null },
        )
    }

    viewingReplyStory?.let { storyItem ->
        val bucket = remember(storyItem) {
            StoryUserBucketUiModel(
                authorId = storyItem.authorId,
                authorName = if (storyItem.isMine) "Tin của bạn" else storyItem.authorName.ifBlank { storyItem.authorUsername },
                authorUsername = storyItem.authorUsername,
                authorAvatarUrl = storyItem.authorAvatarUrl,
                isMine = storyItem.isMine,
                stories = persistentListOf(storyItem),
                hasUnviewed = false,
            )
        }
        StoryViewerDialog(
            buckets = persistentListOf(bucket),
            initialBucketIndex = 0,
            initialStoryIndex = 0,
            engine = engine,
            archiveMode = false,
            onDismiss = { viewingReplyStory = null },
            onStoryViewed = { sid ->
                screenScope.launch(Dispatchers.IO) {
                    runCatching { engine.markStoryViewedRemote(sid) }
                }
            },
            onDeleteStory = { sid ->
                viewingReplyStory = null
                unavailableStoryIds = unavailableStoryIds + sid
                screenScope.launch(Dispatchers.IO) {
                    runCatching { engine.deleteArchivedStory(sid) }
                }
            },
            onAuthorClick = { uid ->
                viewingReplyStory = null
                onOpenUserProfile(uid)
            },
        )
    }

    selectedActionMessage?.let { targetMsg ->
        ModalBottomSheet(
            onDismissRequest = { selectedActionMessage = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!targetMsg.isRecalled) {
                    val activeEmoji = targetMsg.reactionEmoji
                        ?: if (targetMsg.isLiked) "❤️" else null
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MESSENGER_QUICK_REACTIONS.forEach { emoji ->
                                val isSelected = activeEmoji == emoji
                                val emojiInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = {
                                        haptics.onHeartReaction(!isSelected)
                                        dispatchReaction(
                                            targetMsg.id,
                                            if (isSelected) null else emoji,
                                        )
                                        selectedActionMessage = null
                                    },
                                    interactionSource = emojiInteraction,
                                    shape = CircleShape,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .iosPressEffect(
                                            interactionSource = emojiInteraction,
                                            scaleDown = IosPressScale.ICON_OR_SMALL,
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = emoji,
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = if (targetMsg.isRecalled) {
                        "Tin nhắn đã bị thu hồi"
                    } else {
                        sanitizeChatSharePreview(targetMsg.content).ifBlank {
                            when (targetMsg.type) {
                                ChatMessageType.VIDEO -> "🎬 Tin nhắn video"
                                ChatMessageType.IMAGE_GROUP -> "📷 Tin nhắn hình ảnh"
                                else -> "Tin nhắn"
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IosDivider()

                if (!targetMsg.isRecalled) {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.onSegmentTick()
                                selectedActionMessage = null
                                onSelectReply(targetMsg)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Trả lời",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.onSegmentTick()
                            selectedActionMessage = null
                            onDeleteMessageLocally(targetMsg.id)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Xóa ở phía tôi",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                val isSenderMe = targetMsg.isMine ||
                    (currentUserId.isNotBlank() && targetMsg.senderId.equals(currentUserId, ignoreCase = true))
                if (isSenderMe && !targetMsg.isRecalled && !targetMsg.id.startsWith("local-")) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.onSegmentTick()
                                selectedActionMessage = null
                                onRecallMessage(targetMsg.id)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Thu hồi với mọi người",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    reportDirectTarget?.let { target ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = target.partner.userId,
            reportedDisplayName = target.partner.displayName.ifBlank { target.partner.username },
            targetType = "private_chat",
            onDismiss = { reportDirectTarget = null },
            onSubmitted = { msg ->
                reportDirectTarget = null
                reportSuccessNotice = msg
            },
        )
    }

    reportSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reportSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reportSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    conversationPendingClear?.let { clearTarget ->
        ClearConversationDialog(
            target = clearTarget,
            isClearing = isClearingConversation,
            errorMessage = clearConversationError,
            onDismiss = {
                if (!isClearingConversation) {
                    conversationPendingClear = null
                    clearConversationError = null
                }
            },
            onConfirmClear = { selectedScope ->
                screenScope.launch {
                    isClearingConversation = true
                    clearConversationError = null
                    val res = onClearConversation(clearTarget, selectedScope.wireValue)
                    isClearingConversation = false
                    res.onSuccess {
                        haptics.onPinUnlockSuccess()
                        conversationPendingClear = null
                        val label = when (clearTarget) {
                            is ActiveConversationTarget.Direct -> clearTarget.partner.displayName
                            is ActiveConversationTarget.Group -> clearTarget.group.name
                        }
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            message = if (selectedScope == ConversationClearScope.EVERYONE) {
                                "Đã xóa toàn bộ đoạn chat với $label cho cả 2 bên"
                            } else {
                                "Đã xóa đoạn chat với $label ở phía bạn"
                            },
                            duration = SnackbarDuration.Short,
                        )
                    }.onFailure { err ->
                        haptics.onPinUnlockError()
                        clearConversationError = err.message ?: "Không thể xóa lịch sử cuộc trò chuyện"
                    }
                }
            },
        )
    }

    if (showUnlockChatKeyDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isUnlockingChatKey) showUnlockChatKeyDialog = false
            },
            title = { Text("Khôi phục lịch sử tin nhắn", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Nhập Mã khóa đoạn chat để giải mã & khôi phục lịch sử tin nhắn từ Cloud.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = unlockKeyPassphrase,
                        onValueChange = {
                            unlockKeyPassphrase = it
                            unlockKeyError = null
                        },
                        label = { Text("Mã khóa đoạn chat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (unlockKeyError != null) {
                        Text(
                            text = unlockKeyError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isUnlockingChatKey && unlockKeyPassphrase.isNotBlank(),
                    onClick = {
                        screenScope.launch {
                            isUnlockingChatKey = true
                            unlockKeyError = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bundle = com.soullink.android.security.ChatBackupKeyManager.deriveAndSaveKey(
                                        context = context,
                                        userId = currentUserId,
                                        passphrase = unlockKeyPassphrase.trim(),
                                    )
                                    val status = engine.fetchCloudStatus()
                                    engine.updateCloudSettings(
                                        cloudBackupEnabled = status.enabled,
                                        chatKeySalt = null,
                                        chatKeyVerifier = null,
                                        activeDeviceId = engine.getCoreStatus().deviceId,
                                    )
                                    bundle
                                }
                            }
                            res.onSuccess {
                                hasMissingChatKey = false
                                showUnlockChatKeyDialog = false
                                unlockKeyPassphrase = ""
                                snackbarHostState.showSnackbar("Đã mở khóa Mã khóa đoạn chat thành công.")
                            }.onFailure { err ->
                                unlockKeyError = err.message ?: "Không thể mở khóa đoạn chat."
                            }
                            isUnlockingChatKey = false
                        }
                    },
                ) {
                    Text(if (isUnlockingChatKey) "Đang giải mã..." else "Xác nhận")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUnlockingChatKey,
                    onClick = { showUnlockChatKeyDialog = false },
                ) {
                    Text("Để sau")
                }
            },
        )
    }
}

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
private fun ClearConversationDialog(
    target: ActiveConversationTarget,
    isClearing: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirmClear: (ConversationClearScope) -> Unit,
) {
    var selectedScope by remember(target) { mutableStateOf(ConversationClearScope.SELF) }
    val targetLabel = when (target) {
        is ActiveConversationTarget.Direct -> target.partner.displayName
        is ActiveConversationTarget.Group -> target.group.name
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Xóa đoạn chat",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Chọn phạm vi xóa lịch sử cuộc trò chuyện với $targetLabel:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                ConversationClearScope.entries.forEach { option ->
                    val selected = selectedScope == option
                    Surface(
                        color = if (selected) {
                            if (option == ConversationClearScope.EVERYONE) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            }
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !isClearing) { selectedScope = option },
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            RadioButton(
                                selected = selected,
                                enabled = !isClearing,
                                onClick = { selectedScope = option },
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (option == ConversationClearScope.EVERYONE) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isClearing,
                onClick = { onConfirmClear(selectedScope) },
            ) {
                if (isClearing) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isClearing) "Đang xóa..." else "Xóa",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isClearing,
                onClick = onDismiss,
            ) {
                Text("Hủy")
            }
        },
    )
}

@Immutable
private sealed interface UnifiedConversationRow {
    val key: String

    @Immutable
    data class DirectRow(val partner: ChatPartnerUiModel) : UnifiedConversationRow {
        override val key: String get() = "direct-${partner.userId}"
    }

    @Immutable
    data class GroupRow(val group: GroupSummaryUiModel) : UnifiedConversationRow {
        override val key: String get() = "group-${group.id}"
    }
}

private enum class InboxNotificationFolder {
    INTERACTION,
    SYSTEM,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UnifiedConversationPickerList(
    partners: List<ChatPartnerUiModel>,
    chatGroups: List<GroupSummaryUiModel>,
    notifications: List<NotificationUiModel>,
    systemNotifications: List<SystemNotificationUiModel> = emptyList(),
    unreadSystemNotificationsCount: Int = 0,
    activeLiveRooms: List<com.soullink.android.ui.model.LiveRoomUiModel> = emptyList(),
    onOpenLiveRoom: (com.soullink.android.ui.model.LiveRoomUiModel) -> Unit = {},
    friendsMoods: List<FriendMoodStatusUiModel>,
    myCurrentMood: MoodUiModel?,
    myDisplayName: String,
    myAvatarUrl: String?,
    onUpdateMyMood: (String, String) -> Unit,
    archivedCount: Int,
    selectedFilter: ConversationFilter,
    listState: LazyListState,
    palette: CouplePalette,
    haptics: SoulLinkHaptics,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    contentPadding: PaddingValues,
    onOpenNotificationFolder: (InboxNotificationFolder) -> Unit,
    onOpenMessageArchive: () -> Unit,
    onSelectFilter: (ConversationFilter) -> Unit,
    onSelectPartner: (ChatPartnerUiModel) -> Unit,
    onSelectGroup: (GroupSummaryUiModel) -> Unit,
    onArchivePartner: (ChatPartnerUiModel) -> Unit,
    onArchiveGroup: (GroupSummaryUiModel) -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onRequestClearConversation: (ActiveConversationTarget) -> Unit,
    onCreateGroupClick: () -> Unit,
    onFindFriendsClick: () -> Unit,
    onPairCoupleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val flatBgColor = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val flatTextColor = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
    val flatMutedColor = if (isDark) Color(0xFF8E8E93) else Color(0xFF6B7280)
    val flatDividerColor = if (isDark) Color(0xFF262629) else Color(0xFFE5E7EB)

    val interactionNotifications = remember(notifications) {
        notifications.filter {
            isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
        }
    }
    val systemModerationNotifications = remember(notifications) {
        notifications.filter { isSystemNotificationType(it.notificationType) }
    }
    val unreadInteractionCount = remember(interactionNotifications) {
        interactionNotifications.count { !it.isRead }
    }
    val unreadSystemCount: Int = remember(systemModerationNotifications, unreadSystemNotificationsCount) {
        systemModerationNotifications.count { !it.isRead } + unreadSystemNotificationsCount
    }
    val latestInteractionSummary = remember(interactionNotifications) {
        val latest = interactionNotifications.firstOrNull()
        if (latest == null) {
            "Lượt thích, bình luận & lời mời kết bạn"
        } else {
            val actor = latest.actorDisplayName.ifBlank { latest.actorUsername }
            val text = latest.previewText.ifBlank { "Có tương tác mới" }
            if (actor.isNotBlank()) "$actor: $text" else text
        }
    }
    val latestSystemSummary = remember(systemModerationNotifications, systemNotifications) {
        val sysFirst = systemNotifications.firstOrNull()
        if (sysFirst != null) {
            "${sysFirst.title} — ${sysFirst.body}"
        } else {
            val latest = systemModerationNotifications.firstOrNull()
            latest?.previewText?.takeIf { it.isNotBlank() }
                ?: "Cảnh báo quản trị Meyin, bảo mật & cập nhật"
        }
    }
    val rows = remember(partners, chatGroups, selectedFilter) {
        fun rowActivityMs(row: UnifiedConversationRow): Long = when (row) {
            is UnifiedConversationRow.DirectRow -> row.partner.lastMessageAtMs
            is UnifiedConversationRow.GroupRow -> row.group.lastMessageAtMs
        }
        fun rowUnread(row: UnifiedConversationRow): Int = when (row) {
            is UnifiedConversationRow.DirectRow -> row.partner.unreadCount
            is UnifiedConversationRow.GroupRow -> row.group.unreadCount
        }
        fun isCoupleDirect(row: UnifiedConversationRow): Boolean =
            row is UnifiedConversationRow.DirectRow &&
                row.partner.relationType.equals("couple", ignoreCase = true)

        val raw = when (selectedFilter) {
            ConversationFilter.ALL -> {
                partners.map { UnifiedConversationRow.DirectRow(it) } +
                    chatGroups.map { UnifiedConversationRow.GroupRow(it) }
            }
            ConversationFilter.DIRECT -> partners.map { UnifiedConversationRow.DirectRow(it) }
            ConversationFilter.GROUP -> chatGroups.map { UnifiedConversationRow.GroupRow(it) }
        }
        raw.sortedWith(
            compareByDescending<UnifiedConversationRow> { rowActivityMs(it) }
                .thenByDescending { rowUnread(it) > 0 }
                .thenByDescending { isCoupleDirect(it) },
        )
    }

    val onlineFriends = remember(partners) {
        partners.filter { partner ->
            partner.isOnline &&
                (partner.relationType.equals("friend", ignoreCase = true) ||
                    partner.relationType.equals("couple", ignoreCase = true))
        }
    }

    var showEditMyMoodDialog by remember { mutableStateOf(false) }

    if (showEditMyMoodDialog) {
        var selectedEmoji by remember { mutableStateOf(myCurrentMood?.emoji?.ifBlank { "✨" } ?: "✨") }
        var statusInput by remember { mutableStateOf(myCurrentMood?.statusText.orEmpty()) }
        val presets = remember { listOf("🥰", "✨", "☕", "😴", "💻", "🥺", "🔥", "🎧") }
        AlertDialog(
            onDismissRequest = { showEditMyMoodDialog = false },
            title = { Text("Trạng thái ghim của bạn") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            items = presets,
                            key = { it },
                            contentType = { "mood_emoji_preset" },
                        ) { emoji ->
                            val selected = selectedEmoji == emoji
                            Surface(
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.onSegmentTick()
                                        selectedEmoji = emoji
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = emoji, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = statusInput,
                        onValueChange = { if (it.length <= 60) statusInput = it },
                        label = { Text("Ghi chú ngắn (tối đa 60 ký tự)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        onUpdateMyMood(selectedEmoji, statusInput)
                        showEditMyMoodDialog = false
                    },
                ) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditMyMoodDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier.background(flatBgColor),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item(key = "friends_mood_status_bar", contentType = "mood_bar") {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .padding(vertical = 10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "my_mood_pill") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(68.dp)
                            .clickable {
                                haptics.onSegmentTick()
                                showEditMyMoodDialog = true
                            },
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            FeedAuthorAvatar(
                                avatarUrl = myAvatarUrl,
                                displayName = myDisplayName,
                                imageLoader = imageLoader,
                                sizeDp = 52,
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.5.dp, flatBgColor),
                            ) {
                                Text(
                                    text = myCurrentMood?.emoji?.ifBlank { "+" } ?: "+",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = myCurrentMood?.statusText?.ifBlank { "Ghim tâm trạng" } ?: "Ghim tâm trạng",
                            style = MaterialTheme.typography.labelSmall,
                            color = flatMutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                items(
                    items = friendsMoods,
                    key = { "mood-${it.userId}" },
                    contentType = { "friend_mood" },
                ) { moodItem ->
                    val matchedPartner = partners.firstOrNull {
                        it.userId.equals(moodItem.userId, ignoreCase = true)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(68.dp)
                            .clickable {
                                haptics.onSegmentTick()
                                if (matchedPartner != null) {
                                    onSelectPartner(matchedPartner)
                                } else {
                                    onSelectPartner(
                                        ChatPartnerUiModel(
                                            userId = moodItem.userId,
                                            username = moodItem.username,
                                            displayName = moodItem.displayName,
                                            avatarUrl = moodItem.avatarUrl,
                                            isOnline = moodItem.isOnline,
                                            isVerifiedRealUser = false,
                                            relationType = if (moodItem.isCouple) "couple" else "friend",
                                        ),
                                    )
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            FeedAuthorAvatar(
                                avatarUrl = moodItem.avatarUrl,
                                displayName = moodItem.displayName,
                                imageLoader = imageLoader,
                                sizeDp = 52,
                                showOnlineRing = moodItem.isOnline,
                                onlineRingColor = if (moodItem.isCouple) palette.heartColor else palette.onlineBadgeColor,
                            )
                            if (moodItem.emoji.isNotBlank()) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.5.dp, flatBgColor),
                                ) {
                                    Text(
                                        text = moodItem.emoji,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = moodItem.statusText.ifBlank { moodItem.displayName },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (moodItem.isCouple) palette.heartColor else flatTextColor,
                            fontWeight = if (moodItem.isCouple) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
        }

        // 1. Thư mục con cố định: Thông báo tương tác (TikTok Inbox style)
        item(key = "pinned_folder_notifications", contentType = "pinned_folder") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .clickable { onOpenNotificationFolder(InboxNotificationFolder.INTERACTION) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF2D55).copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = "Thông báo",
                            tint = Color(0xFFFF2D55),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Thông báo",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = flatTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = latestInteractionSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unreadInteractionCount > 0) flatTextColor else flatMutedColor,
                            fontWeight = if (unreadInteractionCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (unreadInteractionCount > 0) {
                        Badge(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = if (unreadInteractionCount > 99) "99+" else "$unreadInteractionCount",
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = flatMutedColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
            }
        }

        // 2. Mục ghim cố định duy nhất: Thông báo hệ thống (Admin DoffZuck & Bảo mật)
        item(key = "pinned_folder_system_notifications", contentType = "pinned_folder") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .clickable { onOpenNotificationFolder(InboxNotificationFolder.SYSTEM) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = "Thông báo hệ thống",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Thông báo hệ thống",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = flatTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = latestSystemSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unreadSystemCount > 0) flatTextColor else flatMutedColor,
                            fontWeight = if (unreadSystemCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (unreadSystemCount > 0) {
                        Badge(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = if (unreadSystemCount > 99) "99+" else "$unreadSystemCount",
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = flatMutedColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
            }
        }

        item(key = "conv_filter_bar", contentType = "filter_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConversationFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        ConversationFilter.ALL -> partners.size + chatGroups.size
                        ConversationFilter.DIRECT -> partners.size
                        ConversationFilter.GROUP -> chatGroups.size
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text("${filter.label} ($count)") },
                    )
                }
            }
        }

        if (onlineFriends.isNotEmpty()) {
            item(key = "online_friends_strip", contentType = "online_friends_strip") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(
                        items = onlineFriends,
                        key = { "online-${it.userId}" },
                        contentType = { "online_friend" },
                    ) { partner ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .width(60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.onSegmentTick()
                                    onSelectPartner(partner)
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            val partnerLiveRoom = activeLiveRooms.firstOrNull {
                                it.hostUserId.equals(partner.userId, ignoreCase = true) && it.isActive
                            }
                            FeedAuthorAvatar(
                                avatarUrl = partner.avatarUrl,
                                displayName = partner.displayName,
                                imageLoader = imageLoader,
                                sizeDp = 50,
                                showOnlineRing = true,
                                onlineRingColor = palette.onlineBadgeColor,
                                isLive = partnerLiveRoom != null,
                                onLiveClick = partnerLiveRoom?.let { r -> { onOpenLiveRoom(r) } },
                            )
                            Text(
                                text = partner.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        if (archivedCount > 0) {
            item(key = "conv_archive_banner", contentType = "archive_banner") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    motionState = motionState,
                    onClick = onOpenMessageArchive,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Archive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Kho lưu trữ tin nhắn",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "$archivedCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            item(key = "conv_filtered_empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    motionState = motionState,
                    pressScaleEnabled = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (selectedFilter == ConversationFilter.GROUP) {
                                Icons.Default.Groups
                            } else {
                                Icons.AutoMirrored.Filled.Chat
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = if (selectedFilter == ConversationFilter.GROUP) {
                                "Chưa có Nhóm Chat nào"
                            } else {
                                "Chưa có hội thoại cá nhân nào"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (selectedFilter == ConversationFilter.GROUP) {
                                "Nhấn nút (+) trên thanh tiêu đề hoặc bên dưới để chọn bạn bè và tạo Nhóm Chat nhanh."
                            } else {
                                "Tìm kiếm bạn bè hoặc ghép đôi để bắt đầu cuộc trò chuyện E2EE."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (selectedFilter == ConversationFilter.GROUP) {
                            Button(onClick = onCreateGroupClick) {
                                Icon(
                                    imageVector = Icons.Default.GroupAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tạo Nhóm Chat ngay")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onFindFriendsClick,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Explore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tìm bạn bè")
                                }
                                Button(
                                    onClick = onPairCoupleClick,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Ghép đôi")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = rows,
                key = { it.key },
                contentType = { row ->
                    when (row) {
                        is UnifiedConversationRow.DirectRow -> "conversation_partner_row"
                        is UnifiedConversationRow.GroupRow -> "conversation_group_row"
                    }
                },
            ) { row ->
                when (row) {
                    is UnifiedConversationRow.DirectRow -> {
                        val partner = row.partner
                        val isCouple = partner.relationType.equals("couple", ignoreCase = true)
                        val isUnread = partner.unreadCount > 0
                        SwipeToArchiveRow(
                            itemKey = row.key,
                            haptics = haptics,
                            onSwipeArchive = { onArchivePartner(partner) },
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(flatBgColor)
                                .combinedClickable(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectPartner(partner)
                                    },
                                    onLongClick = {
                                        haptics.onLongPress()
                                        onRequestClearConversation(ActiveConversationTarget.Direct(partner))
                                    },
                                ),
                        ) {
                            val hasChatHistory = !partner.lastMessagePreview.isNullOrBlank() ||
                                partner.lastMessageAtMs > 0L ||
                                !partner.lastMessageAt.isNullOrBlank() ||
                                partner.unreadCount > 0
                            val lastMessageTimeLabel = remember(partner.lastMessageAt) {
                                partner.lastMessageAt?.takeIf { it.isNotBlank() }?.let {
                                    uniffi.soullink_core.formatRelativeTimeViShared(it)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val isFriendOrCouple = partner.relationType.equals("friend", ignoreCase = true) ||
                                    partner.relationType.equals("couple", ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            haptics.onSegmentTick()
                                            onOpenUserProfile(partner.userId)
                                        },
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = partner.avatarUrl,
                                        displayName = partner.displayName,
                                        imageLoader = imageLoader,
                                        sizeDp = 50,
                                        showOnlineRing = partner.isOnline && isFriendOrCouple,
                                        onlineRingColor = palette.onlineBadgeColor,
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = partner.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (partner.isVerifiedRealUser) {
                                            VerifiedRealUserBadge(compact = true)
                                        }
                                        if (isCouple) {
                                            Surface(
                                                color = palette.heartColor.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = "Người thương",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.heartColor,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (partner.isOnline) {
                                        Text(
                                            text = "Đang hoạt động",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ONLINE_GREEN,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val previewLine = if (hasChatHistory) {
                                        partner.lastMessagePreview?.takeIf { it.isNotBlank() }
                                            ?.let { sanitizeChatSharePreview(it) }
                                            ?: "Nhấn để mở cuộc trò chuyện"
                                    } else {
                                        buildString {
                                            append("@${partner.username}")
                                            if (partner.moodSummary.isNotBlank()) {
                                                append(" · ${partner.moodSummary}")
                                            }
                                        }
                                    }
                                    Text(
                                        text = previewLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isUnread) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (hasChatHistory) {
                                    if (!lastMessageTimeLabel.isNullOrBlank() || isUnread) {
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (!lastMessageTimeLabel.isNullOrBlank()) {
                                                Text(
                                                    text = lastMessageTimeLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isUnread) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                            if (isUnread) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                                ) {
                                                    Text(
                                                        text = if (partner.unreadCount > 99) "99+" else "${partner.unreadCount}",
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onSelectPartner(partner)
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text("Nhắn tin", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
                        }
                        }
                    }

                    is UnifiedConversationRow.GroupRow -> {
                        val group = row.group
                        val isGroupUnread = group.unreadCount > 0
                        SwipeToArchiveRow(
                            itemKey = row.key,
                            haptics = haptics,
                            onSwipeArchive = { onArchiveGroup(group) },
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(flatBgColor)
                                .combinedClickable(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectGroup(group)
                                    },
                                    onLongClick = {
                                        haptics.onLongPress()
                                        onRequestClearConversation(ActiveConversationTarget.Group(group))
                                    },
                                ),
                        ) {
                            val groupTimeLabel = remember(group.lastMessageAt) {
                                group.lastMessageAt?.takeIf { it.isNotBlank() }?.let {
                                    uniffi.soullink_core.formatRelativeTimeViShared(it)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Groups,
                                        contentDescription = group.name,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = group.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "Nhóm · ${group.membersCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }

                                    val preview = group.lastMessagePreview?.takeIf { it.isNotBlank() }
                                        ?.let { sanitizeChatSharePreview(it) }
                                        ?: "Nhóm chat thời gian thực · Nhấn để nhắn tin"
                                    Text(
                                        text = preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isGroupUnread) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isGroupUnread) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (!groupTimeLabel.isNullOrBlank() || isGroupUnread) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (!groupTimeLabel.isNullOrBlank()) {
                                            Text(
                                                text = groupTimeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isGroupUnread) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isGroupUnread) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                            )
                                        }
                                        if (isGroupUnread) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) {
                                                Text(
                                                    text = if (group.unreadCount > 99) "99+" else "${group.unreadCount}",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxNotificationsFolderScreen(
    folder: InboxNotificationFolder,
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenUserProfile: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    val isDark = LocalLiquidGlassDarkTheme.current
    val bgColor = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val textColor = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
    val mutedColor = if (isDark) Color(0xFF8E8E93) else Color(0xFF6B7280)
    val dividerColor = if (isDark) Color(0xFF262629) else Color(0xFFE5E7EB)

    val filteredNotifications = remember(stateViewModel.notifications, folder) {
        when (folder) {
            InboxNotificationFolder.INTERACTION -> stateViewModel.notifications.filter {
                isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
            }
            InboxNotificationFolder.SYSTEM -> stateViewModel.notifications.filter {
                isSystemNotificationType(it.notificationType)
            }
        }
    }

    LaunchedEffect(folder) {
        if (folder == InboxNotificationFolder.SYSTEM) {
            val sysFeed = withContext(Dispatchers.IO) {
                runCatching { engine.fetchSystemNotifications() }.getOrNull()
            }
            if (sysFeed != null) {
                stateViewModel.systemNotifications = sysFeed.notifications.map { it.toUiModel() }.toImmutableList()
                stateViewModel.unreadSystemNotificationsCount = sysFeed.unreadCount.toInt().coerceAtLeast(0)
                if (sysFeed.unreadCount > 0 || sysFeed.notifications.any { !it.isRead }) {
                    withContext(Dispatchers.IO) {
                        runCatching { engine.markSystemNotificationsRead(emptyList()) }
                    }
                    stateViewModel.systemNotifications = stateViewModel.systemNotifications
                        .map { it.copy(isRead = true) }
                        .toImmutableList()
                    stateViewModel.unreadSystemNotificationsCount = 0
                }
            }
        }
        val snapshot = withContext(Dispatchers.IO) { runCatching { engine.fetchNotifications() }.getOrNull() }
        if (snapshot != null) {
            stateViewModel.notifications = snapshot.notifications
                .filter { isAllowedNotificationType(it.notificationType) }
                .map { it.toUiModel() }
                .toImmutableList()
            stateViewModel.unreadNotificationsCount = snapshot.unreadNotificationsCount.toInt().coerceAtLeast(0)
        }
        val unreadIds = stateViewModel.notifications
            .filter {
                !it.isRead && when (folder) {
                    InboxNotificationFolder.INTERACTION ->
                        isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
                    InboxNotificationFolder.SYSTEM ->
                        isSystemNotificationType(it.notificationType)
                }
            }
            .map { it.id }
        if (unreadIds.isNotEmpty()) {
            stateViewModel.notifications = stateViewModel.notifications.map { item ->
                if (item.id in unreadIds) item.copy(isRead = true) else item
            }.toImmutableList()
            stateViewModel.unreadNotificationsCount =
                (stateViewModel.unreadNotificationsCount - unreadIds.size).coerceAtLeast(0)
            withContext(Dispatchers.IO) {
                for (id in unreadIds) {
                    runCatching { engine.markNotificationsRead(id) }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                    tint = textColor,
                )
            }
            Text(
                text = if (folder == InboxNotificationFolder.INTERACTION) "Thông báo" else "Thông báo hệ thống",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (filteredNotifications.any { !it.isRead }) {
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        val ids = filteredNotifications.filter { !it.isRead }.map { it.id }
                        stateViewModel.notifications = stateViewModel.notifications.map {
                            if (it.id in ids) it.copy(isRead = true) else it
                        }.toImmutableList()
                        scope.launch(Dispatchers.IO) {
                            for (id in ids) {
                                runCatching { engine.markNotificationsRead(id) }
                            }
                        }
                    },
                ) {
                    Text("Đọc tất cả")
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

        val systemSecurityItems: List<SystemNotificationUiModel> = if (folder == InboxNotificationFolder.SYSTEM) {
            stateViewModel.systemNotifications
        } else {
            emptyList()
        }
        val isFolderEmpty = filteredNotifications.isEmpty() && systemSecurityItems.isEmpty()
        if (isFolderEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = contentPadding.calculateBottomPadding()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (folder == InboxNotificationFolder.INTERACTION) {
                        "Chưa có thông báo tương tác nào."
                    } else {
                        "Chưa có thông báo hệ thống nào từ Meyin."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = mutedColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                if (systemSecurityItems.isNotEmpty()) {
                    items(
                        items = systemSecurityItems,
                        key = { "sys_${it.id}" },
                        contentType = { "system_security_alert" },
                    ) { alert ->
                        SystemSecurityAlertCard(
                            alert = alert,
                            isDark = isDark,
                        )
                    }
                }
                items(
                    items = filteredNotifications,
                    key = { it.id },
                    contentType = { "chat_notification" },
                ) { notif ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = notif.actorId.isNotBlank() && folder == InboxNotificationFolder.INTERACTION) {
                                onOpenUserProfile(notif.actorId)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (folder == InboxNotificationFolder.SYSTEM) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            FeedAuthorAvatar(
                                avatarUrl = notif.actorAvatarUrl,
                                displayName = notif.actorDisplayName.ifBlank { notif.actorUsername },
                                imageLoader = imageLoader,
                                sizeDp = 42,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (folder == InboxNotificationFolder.SYSTEM) {
                                    "Hệ thống Meyin"
                                } else {
                                    notif.actorDisplayName.ifBlank { notif.actorUsername }.ifBlank { "Thông báo" }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = notif.previewText.ifBlank { "Có cập nhật mới" },
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }
        }
    }
}

@Composable
private fun SwipeToArchiveRow(
    itemKey: String,
    haptics: SoulLinkHaptics,
    onSwipeArchive: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxSwipePx = remember(density) { with(density) { 104.dp.toPx() } }
    val thresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    val dragOffset = remember(itemKey) { Animatable(0f) }
    val latestOnArchive by rememberUpdatedState(onSwipeArchive)

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .graphicsLayer {
                    val progress = (-dragOffset.value / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    val s = 0.8f + 0.2f * progress
                    scaleX = s
                    scaleY = s
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Archive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Lưu trữ",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragOffset.value }
                .pointerInput(itemKey) {
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = { triggered = false },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (dragOffset.value + dragAmount).coerceIn(-maxSwipePx, 0f)
                            scope.launch { dragOffset.snapTo(next) }
                            if (!triggered && next <= -thresholdPx) {
                                triggered = true
                                haptics.onSwipeReplyThresholdReached()
                            }
                        },
                        onDragEnd = {
                            if (dragOffset.value <= -thresholdPx) {
                                haptics.onSwipeReplyCommitted()
                                latestOnArchive()
                            }
                            scope.launch {
                                dragOffset.animateTo(
                                    0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f) }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

@Composable
private fun CreateGroupChatDialog(
    partners: List<ChatPartnerUiModel>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onCreate: suspend (name: String, memberIds: List<String>) -> Result<GroupSummaryUiModel>,
    onCreated: (GroupSummaryUiModel) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var groupName by remember { mutableStateOf("") }
    var filterQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isCreating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val filteredFriends = remember(partners, filterQuery) {
        val kw = filterQuery.trim().lowercase()
        if (kw.isEmpty()) partners
        else partners.filter {
            it.displayName.lowercase().contains(kw) || it.username.lowercase().contains(kw)
        }
    }

    Dialog(
        onDismissRequest = { if (!isCreating) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.GroupAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Tạo Nhóm Chat mới",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isCreating) onDismiss() },
                        enabled = !isCreating,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                OutlinedTextField(
                    value = groupName,
                    onValueChange = { if (it.length <= 80) groupName = it },
                    label = { Text("Tên nhóm chat") },
                    placeholder = { Text("Ví dụ: Team cuối tuần (hoặc để trống tự đặt tên)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Lọc bạn bè nhanh...") },
                    leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Chọn bạn bè tham gia (${selectedIds.size} đã chọn)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                if (filteredFriends.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (partners.isEmpty()) {
                                "Bạn chưa có bạn bè nào. Hãy kết bạn trong tab Bạn bè trước, hoặc đặt tên để tạo phòng nhóm rồi mời sau."
                            } else {
                                "Không tìm thấy bạn bè khớp với \"$filterQuery\""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = filteredFriends,
                            key = { it.userId },
                            contentType = { "group_member_candidate" },
                        ) { friend ->
                            val isChecked = friend.userId in selectedIds
                            Surface(
                                color = if (isChecked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                },
                                border = if (isChecked) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isCreating) {
                                        haptics.onSegmentTick()
                                        selectedIds = if (isChecked) {
                                            selectedIds - friend.userId
                                        } else {
                                            selectedIds + friend.userId
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = friend.avatarUrl,
                                        displayName = friend.displayName,
                                        imageLoader = imageLoader,
                                        sizeDp = 36,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = friend.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${friend.username}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (!isCreating) {
                                                haptics.onSegmentTick()
                                                selectedIds = if (checked) {
                                                    selectedIds + friend.userId
                                                } else {
                                                    selectedIds - friend.userId
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                errorMsg?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isCreating,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val resolvedName = groupName.trim().ifEmpty {
                                val pickedNames = partners
                                    .filter { it.userId in selectedIds }
                                    .map { it.displayName.ifBlank { it.username } }
                                if (pickedNames.isEmpty()) "" else pickedNames.take(3).joinToString(", ")
                            }
                            if (resolvedName.isEmpty()) {
                                errorMsg = "Vui lòng nhập tên nhóm hoặc chọn ít nhất 1 bạn bè"
                                return@Button
                            }
                            scope.launch {
                                isCreating = true
                                errorMsg = null
                                val res = onCreate(resolvedName, selectedIds.toList())
                                isCreating = false
                                res.onSuccess { created ->
                                    haptics.onPinUnlockSuccess()
                                    onCreated(created)
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    errorMsg = err.message ?: "Không thể tạo nhóm chat"
                                }
                            }
                        },
                        enabled = !isCreating && (groupName.isNotBlank() || selectedIds.isNotEmpty()),
                    ) {
                        if (isCreating) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isCreating) "Đang tạo..." else "Tạo Nhóm Chat")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatRoomReadyEmptyState(
    activeTarget: ActiveConversationTarget,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle) = when (activeTarget) {
        is ActiveConversationTarget.Direct -> {
            "Phòng chat E2EE với ${activeTarget.partner.displayName}" to
                "Tin nhắn và hình ảnh gửi tới @${activeTarget.partner.username} được mã hóa đầu cuối X25519 trên thiết bị. Hãy gửi lời chào đầu tiên!"
        }
        is ActiveConversationTarget.Group -> {
            "Nhóm Chat: ${activeTarget.group.name}" to
                "Nhóm có ${activeTarget.group.membersCount} thành viên. Gửi tin nhắn, ảnh kèm bộ lọc màu hoặc video 1080p thời gian thực!"
        }
    }
    Box(
        modifier = modifier.padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = if (activeTarget is ActiveConversationTarget.Group) {
                        Icons.Default.Groups
                    } else {
                        Icons.Default.Shield
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ChatMessagesLazyList(
    engine: SoulLinkEngine,
    messages: ImmutableList<MessageUiModel>,
    syncedReactions: Map<String, List<MessageReactionRecord>> = emptyMap(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    highlightedMessageId: String?,
    listState: LazyListState,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    motionState: LiquidGlassMotionState,
    contentPadding: PaddingValues,
    onSelectReply: (MessageUiModel) -> Unit,
    onToggleHeart: (String) -> Unit,
    onLongPressMessage: (MessageUiModel) -> Unit,
    onClickReplyTarget: (String) -> Unit,
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onOpenSharedPost: (PostShareCardPayload) -> Unit = {},
    onDownloadFile: (FileAttachmentPayload) -> Unit = {},
    onOpenImage: (PreviewMediaTarget) -> Unit,
    onCallBack: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val latestOutgoingMessageId = remember(messages) {
        messages.firstOrNull {
            it.isMine &&
                it.type != ChatMessageType.SYSTEM_NOTICE &&
                it.type != ChatMessageType.CALL_LOG
        }?.id
    }
    val context = LocalContext.current
    val sharedVoicePlayer = remember(context) { SharedVoiceOpusPlayerState(context) }
    DisposableEffect(sharedVoicePlayer) {
        onDispose {
            sharedVoicePlayer.release()
        }
    }

    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = messages,
            key = { it.id },
            contentType = {
                when {
                    it.isRecalled -> "RECALLED"
                    !it.decryptError.isNullOrBlank() || it.content == LEGACY_E2EE_UNDECRYPTABLE_TEXT -> "LEGACY_E2EE_LOCKED"
                    else -> it.type
                }
            },
        ) { item ->
            val isHighlighted = item.id == highlightedMessageId
            val showDeliveryStatus = item.id == latestOutgoingMessageId
            val itemReactions = syncedReactions[item.id].orEmpty()
            val isLegacyLockedMessage = !item.isRecalled &&
                (!item.decryptError.isNullOrBlank() || item.content == LEGACY_E2EE_UNDECRYPTABLE_TEXT)
            Column(modifier = Modifier.fillMaxWidth()) {
                if (item.isRecalled) {
                    RecalledMessageBubble(
                        message = item,
                        showSenderName = showSenderName,
                        isHighlighted = isHighlighted,
                        haptics = haptics,
                        onLongPressMenu = { onLongPressMessage(item) },
                    )
                } else if (isLegacyLockedMessage) {
                    LegacyLockedMessageBubble(
                        message = item,
                        showSenderName = showSenderName,
                        isHighlighted = isHighlighted,
                        haptics = haptics,
                        onLongPressMenu = { onLongPressMessage(item) },
                    )
                } else {
                    when (item.type) {
                        ChatMessageType.SYSTEM_NOTICE -> {
                            SystemNoticeMessageRow(message = item)
                        }
                        ChatMessageType.CALL_LOG -> {
                            CallLogMessageRow(
                                message = item,
                                onCallBack = onCallBack,
                            )
                        }
                        ChatMessageType.MEMORY_CARD -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                MemoryCardMessageBubble(
                                    message = item,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    motionState = motionState,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onImageClick = { mediaId ->
                                        onOpenImage(
                                            PreviewMediaTarget(
                                                sharedKey = "chat-img-${item.id}-$mediaId",
                                                mediaId = mediaId,
                                                caption = item.memoryTitle ?: item.content,
                                            )
                                        )
                                    },
                                )
                            }
                        }
                        ChatMessageType.IMAGE_GROUP -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                ImageGroupMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                    onImageClick = { mediaId ->
                                        onOpenImage(
                                            PreviewMediaTarget(
                                                sharedKey = "chat-img-${item.id}-$mediaId",
                                                mediaId = mediaId,
                                                caption = item.content,
                                            )
                                        )
                                    },
                                )
                            }
                        }
                        ChatMessageType.VIDEO -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                VideoMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    engine = engine,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.LOCATION -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                LocationMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.PRODUCT_INQUIRY -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                ProductInquiryMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.VOICE_OPUS -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                VoiceOpusMessageBubble(
                                    message = item,
                                    isPlaying = sharedVoicePlayer.isMessagePlaying(item.id),
                                    onTogglePlay = { audioUrl ->
                                        sharedVoicePlayer.toggle(item.id, audioUrl)
                                    },
                                    showSenderName = showSenderName,
                                    palette = palette,
                                    haptics = haptics,
                                    onLongPressReply = { onLongPressMessage(item) },
                                )
                            }
                        }
                        ChatMessageType.TEXT -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                TextMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                    onOpenSharedPost = onOpenSharedPost,
                                    onDownloadFile = onDownloadFile,
                                )
                            }
                        }
                    }
                }
                if (showDeliveryStatus) {
                    OutgoingDeliveryStatusRow(status = item.deliveryStatus)
                }
            }
        }
    }
}

@Composable
private fun OutgoingDeliveryStatusRow(status: MessageDeliveryStatus) {
    val icon = when (status) {
        MessageDeliveryStatus.SENDING -> Icons.Default.Schedule
        MessageDeliveryStatus.SENT -> Icons.Default.Done
        MessageDeliveryStatus.DELIVERED,
        MessageDeliveryStatus.READ,
        -> Icons.Default.DoneAll
    }
    val tint = if (status == MessageDeliveryStatus.READ) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 3.dp, end = 6.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = status.labelVi,
            tint = tint,
            modifier = Modifier.size(12.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = status.labelVi,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}

/**
 * Zero-recomposition Swipe-to-Reply wrapper:
 * Reads horizontal drag offset solely inside `Modifier.graphicsLayer { translationX = ... }`.
 */
@Composable
private fun SwipeableMessageRow(
    messageId: String,
    haptics: SoulLinkHaptics,
    onSwipeReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxSwipePx = remember(density) { with(density) { 84.dp.toPx() } }
    val thresholdPx = remember(density) { with(density) { 52.dp.toPx() } }
    val dragOffset = remember { Animatable(0f) }
    val latestOnReply by rememberUpdatedState(onSwipeReply)

    Box(modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Reply,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp)
                .graphicsLayer {
                    val progress = (dragOffset.value / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    val scale = 0.72f + 0.28f * progress
                    scaleX = scale
                    scaleY = scale
                    translationX = (dragOffset.value * 0.18f)
                },
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    // Deferred to GPU RenderNode Draw phase: 0 recompositions while dragging at 120Hz
                    translationX = dragOffset.value
                }
                .pointerInput(messageId) {
                    var thresholdTriggered = false
                    detectHorizontalDragGestures(
                        onDragStart = { thresholdTriggered = false },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (dragOffset.value + dragAmount).coerceIn(0f, maxSwipePx)
                            scope.launch { dragOffset.snapTo(next) }
                            if (!thresholdTriggered && next >= thresholdPx) {
                                thresholdTriggered = true
                                haptics.onSwipeReplyThresholdReached()
                            }
                        },
                        onDragEnd = {
                            if (dragOffset.value >= thresholdPx) {
                                haptics.onSwipeReplyCommitted()
                                latestOnReply()
                            }
                            scope.launch {
                                dragOffset.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f) }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

@Composable
private fun CallLogMessageRow(
    message: MessageUiModel,
    onCallBack: (isVideo: Boolean) -> Unit,
) {
    val isMissedOrRejected = message.content.contains("nhỡ", ignoreCase = true) ||
        message.content.contains("từ chối", ignoreCase = true)
    val isVideo = message.content.contains("video", ignoreCase = true)
    val accentColor = if (isMissedOrRejected) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val directionIcon = when {
        isMissedOrRejected -> Icons.AutoMirrored.Rounded.CallMissed
        message.isMine -> Icons.AutoMirrored.Rounded.CallMade
        else -> Icons.AutoMirrored.Rounded.CallReceived
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = if (isMissedOrRejected) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.24f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = directionIcon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isVideo) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMissedOrRejected) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (message.isMine) "Cuộc gọi đi" else "Cuộc gọi đến")
                            append(" · ")
                            append(message.sentAt)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    color = accentColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onCallBack(isVideo) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = "Gọi lại",
                            tint = accentColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Gọi lại",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemNoticeMessageRow(message: MessageUiModel) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .liquidGlass(
                    shape = RoundedCornerShape(999.dp),
                    blurRadius = 24f,
                    tintColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                    enableMirrorSwipe = false,
                    useBackdropBlur = false,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val LEGACY_E2EE_UNDECRYPTABLE_TEXT =
    "Tin nhắn được mã hóa bằng khóa thiết bị cũ, không thể giải mã trên thiết bị này"

@Composable
private fun LegacyLockedMessageBubble(
    message: MessageUiModel,
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    onLongPressMenu: () -> Unit,
) {
    val latestOnMenu by rememberUpdatedState(onLongPressMenu)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(
                width = if (isHighlighted) 1.8.dp else 1.dp,
                color = if (isHighlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 280.dp)
                .pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnMenu()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.60f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = LEGACY_E2EE_UNDECRYPTABLE_TEXT,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecalledMessageBubble(
    message: MessageUiModel,
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    onLongPressMenu: () -> Unit,
) {
    val latestOnMenu by rememberUpdatedState(onLongPressMenu)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(
                width = if (isHighlighted) 1.8.dp else 1.dp,
                color = if (isHighlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 280.dp)
                .pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnMenu()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Tin nhắn đã bị thu hồi",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun LocationMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    val context = LocalContext.current
    val parsed = remember(message.content) {
        runCatching {
            val obj = JSONObject(message.content)
            Triple(
                obj.optDouble("latitude", 0.0),
                obj.optDouble("longitude", 0.0),
                obj.optString("address", "").trim(),
            )
        }.getOrNull()
    }
    val lat = parsed?.first ?: 0.0
    val lng = parsed?.second ?: 0.0
    val address = parsed?.third?.takeIf { it.isNotBlank() }
        ?: String.format(Locale.US, "%.5f, %.5f", lat, lng)

    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Vị trí điểm hẹn",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = address,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = String.format(Locale.US, "%.5f, %.5f", lat, lng),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        val navUri = Uri.parse("google.navigation:q=$lat,$lng")
                        val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val launched = runCatching {
                            context.startActivity(navIntent)
                            true
                        }.getOrDefault(false)
                        if (!launched) {
                            val encodedLabel = Uri.encode(address)
                            val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($encodedLabel)")
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, geoUri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Directions,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chỉ đường tới đây", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ProductInquiryMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    val parsed = remember(message.content) {
        runCatching {
            val obj = JSONObject(message.content)
            val title = obj.optString("title", "Sản phẩm Meyin")
            val price = obj.optLong("price", 0L)
            val thumb = obj.optString("thumbnail_url", "").trim().takeIf { it.isNotEmpty() }
            val note = obj.optString("note", "").trim()
            listOf(title, price, thumb, note)
        }.getOrNull()
    }
    val title = (parsed?.getOrNull(0) as? String) ?: "Sản phẩm Meyin"
    val price = (parsed?.getOrNull(1) as? Long) ?: 0L
    val thumbUrl = parsed?.getOrNull(2) as? String
    val note = (parsed?.getOrNull(3) as? String).orEmpty()
    val priceText = if (price <= 0L) {
        "Thỏa thuận"
    } else {
        "${NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(price)} đ"
    }

    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        if (thumbUrl != null) {
                            val model: Any = when {
                                thumbUrl.startsWith("http") -> thumbUrl
                                thumbUrl.startsWith("/uploads/") || thumbUrl.startsWith("/media/") ->
                                    ProtectedRemoteImageModel(path = thumbUrl)
                                else -> EncryptedMediaModel(mediaId = thumbUrl)
                            }
                            AsyncImage(
                                model = model,
                                imageLoader = imageLoader,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "Hỏi mua sản phẩm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = priceText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (note.isNotBlank()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun TextMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onOpenSharedPost: (PostShareCardPayload) -> Unit = {},
    onDownloadFile: (FileAttachmentPayload) -> Unit = {},
) {
    val fileAttachment = remember(message.content) { parseFileAttachmentCard(message.content) }
    val sharedPost = remember(message.content) { parsePostShareCard(message.content) }
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        if (fileAttachment != null) {
            val fileExt = fileAttachment.fileName.substringAfterLast('.', "").lowercase(Locale.US)
            val fileIcon = when (fileExt) {
                "pdf" -> Icons.Default.PictureAsPdf
                "zip", "rar", "7z", "tar", "gz" -> Icons.Default.FolderZip
                "doc", "docx", "txt", "md", "rtf", "xls", "xlsx", "csv", "ppt", "pptx" -> Icons.Default.Description
                else -> Icons.Default.InsertDriveFile
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onDownloadFile(fileAttachment)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = fileIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = fileAttachment.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatFileSizeLabel(fileAttachment.fileSize),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Tải xuống",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else if (sharedPost != null) {
            val previewModelPath = sharedPost.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: sharedPost.imageUrls.firstOrNull { !it.isNullOrBlank() }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onOpenSharedPost(sharedPost)
                    },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!previewModelPath.isNullOrBlank()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(148.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        ) {
                            AsyncImage(
                                model = resolveFeedImageModel(previewModelPath),
                                imageLoader = imageLoader,
                                contentDescription = sharedPost.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (sharedPost.isVideo) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Xem video",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FeedAuthorAvatar(
                                avatarUrl = sharedPost.authorAvatar,
                                displayName = sharedPost.authorName,
                                imageLoader = imageLoader,
                                sizeDp = 22,
                            )
                            Text(
                                text = if (sharedPost.authorUsername.isNotBlank()) {
                                    "${sharedPost.authorName} (@${sharedPost.authorUsername})"
                                } else {
                                    sharedPost.authorName
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (sharedPost.title.isNotBlank()) {
                            Text(
                                text = sharedPost.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (sharedPost.isVideo) {
                                "🎬 Nhấn để xem video"
                            } else {
                                "📝 Nhấn để xem bài viết"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        } else {
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun VideoMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    engine: SoulLinkEngine,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SoulLinkVideoPlayerCard(
                videoUrl = message.videoUrl,
                thumbnailMediaId = message.videoThumbnailMediaId,
                engine = engine,
                aspectRatio = message.videoAspectRatio,
                durationMs = message.videoDurationMs,
                modifier = Modifier.fillMaxWidth(),
            )
            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ImageGroupMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onImageClick: (String) -> Unit,
) {
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            message.imageMediaIds.forEach { mediaId ->
                SharedEncryptedThumbnail(
                    sharedKey = "chat-img-${message.id}-$mediaId",
                    mediaId = mediaId,
                    imageLoader = imageLoader,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    onClick = { onImageClick(mediaId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp),
                )
            }
            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MemoryCardMessageBubble(
    message: MessageUiModel,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    motionState: LiquidGlassMotionState,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onImageClick: (String) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        LiquidGlassCard(
            shape = RoundedCornerShape(22.dp),
            tintColor = palette.heartColor.copy(alpha = 0.16f),
            motionState = motionState,
            pressScaleEnabled = false,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .pointerInput(message.id, message.isLiked) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptics.onHeartReaction(!message.isLiked)
                            onToggleHeart()
                        },
                        onLongPress = {
                            haptics.onLongPress()
                            onLongPressReply()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = palette.heartColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = message.memoryTitle ?: "Kỷ niệm cặp đôi",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (message.memoryDate != null) {
                    Text(
                        text = message.memoryDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val firstImage = message.imageMediaIds.firstOrNull()
                if (firstImage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SharedEncryptedThumbnail(
                        sharedKey = "chat-img-${message.id}-$firstImage",
                        mediaId = firstImage,
                        imageLoader = imageLoader,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onClick = { onImageClick(firstImage) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(6.dp))
                BubbleFooterRow(
                    sentAt = message.sentAt,
                    isEncrypted = message.isEncrypted,
                    isLiked = message.isLiked,
                    reactionEmoji = message.reactionEmoji,
                    textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    heartColor = palette.heartColor,
                    onToggleHeart = {
                        haptics.onHeartReaction(!message.isLiked)
                        onToggleHeart()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedEncryptedThumbnail(
    sharedKey: String,
    mediaId: String,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Gate sharedElement tracking behind viewport visibility per Compose performance guide
    var isVisibleInViewport by remember { mutableStateOf(false) }

    with(sharedTransitionScope) {
        val sharedModifier = if (isVisibleInViewport) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = sharedKey),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        } else {
            Modifier
        }

        val imageRequest = rememberFeedCardImageRequest(
            model = resolveFeedImageModel(mediaId),
            heightDp = 172.dp,
            horizontalPaddingDp = 96.dp,
        )
        AsyncImage(
            model = imageRequest,
            imageLoader = imageLoader,
            contentDescription = "Ảnh mã hóa E2EE",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .onVisibilityChanged(minFractionVisible = 0.001f) { visible ->
                    isVisibleInViewport = visible
                }
                .then(sharedModifier)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
        )
    }
}

@Composable
private fun BubbleFrame(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean = false,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    body: @Composable (contentColor: Color) -> Unit,
) {
    val latestOnReply by rememberUpdatedState(onLongPressReply)
    val latestOnHeart by rememberUpdatedState(onToggleHeart)

    val containerColor = if (message.isMine) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (message.isMine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                containerColor
            },
            contentColor = contentColor,
            border = if (isHighlighted) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 304.dp)
                .pointerInput(message.id, message.isLiked) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptics.onHeartReaction(!message.isLiked)
                            latestOnHeart()
                        },
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnReply()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                }
                val storyQuote = message.replyToStory
                if (storyQuote != null) {
                    val isStoryUnavailable = storyQuote.storyId.isBlank() ||
                        storyQuote.storyId in unavailableStoryIds ||
                        (storyQuote.expiresAtMs > 0L && System.currentTimeMillis() >= storyQuote.expiresAtMs)
                    val storyHeaderLabel = if (message.isMine) {
                        "Bạn đã trả lời tin"
                    } else {
                        "Đã trả lời tin của bạn"
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = storyHeaderLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor.copy(alpha = 0.78f),
                        )
                        if (isStoryUnavailable) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Tin (Story) này không còn khả dụng",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        } else {
                            val thumbSource = storyQuote.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: storyQuote.mediaUrl
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        haptics.onSegmentTick()
                                        onOpenReplyStory(storyQuote)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .width(56.dp)
                                            .height(84.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    ) {
                                        if (thumbSource.isNotBlank()) {
                                            AsyncImage(
                                                model = ProtectedRemoteImageModel(thumbSource),
                                                imageLoader = imageLoader,
                                                contentDescription = "Story đã trả lời",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        if (storyQuote.isVideo) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = "Video Story",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = storyQuote.caption.ifBlank {
                                            if (storyQuote.isVideo) "Video Story" else "Ảnh Story"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                } else if (message.replyPreview != null) {
                    val replyId = message.replyToId
                    Text(
                        text = "↩ ${message.replyPreview}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.12f))
                            .then(
                                if (!replyId.isNullOrBlank()) {
                                    Modifier.clickable {
                                        haptics.onSegmentTick()
                                        onClickReplyTarget(replyId)
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                body(contentColor)

                Spacer(modifier = Modifier.height(4.dp))
                BubbleFooterRow(
                    sentAt = message.sentAt,
                    isEncrypted = message.isEncrypted,
                    isLiked = message.isLiked,
                    reactionEmoji = message.reactionEmoji,
                    reactions = reactions,
                    textColor = contentColor.copy(alpha = 0.65f),
                    heartColor = palette.heartColor,
                    onToggleHeart = {
                        haptics.onHeartReaction(!message.isLiked)
                        onToggleHeart()
                    },
                )
            }
        }
    }
}

@Composable
private fun BubbleFooterRow(
    sentAt: String,
    isEncrypted: Boolean,
    isLiked: Boolean,
    reactionEmoji: String? = null,
    reactions: List<MessageReactionRecord> = emptyList(),
    textColor: Color,
    heartColor: Color,
    onToggleHeart: () -> Unit,
) {
    val groupedReactions = remember(reactions) {
        reactions.groupBy { it.emoji }.mapValues { it.value.size }
    }
    val activeReaction = reactionEmoji?.takeIf { it.isNotBlank() }
        ?: if (isLiked) "❤️" else null
    val heartScale by animateFloatAsState(
        targetValue = if (activeReaction != null || groupedReactions.isNotEmpty()) 1.12f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "heart_pop",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (isEncrypted) "$sentAt · E2EE" else sentAt,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
        )
        if (groupedReactions.isNotEmpty()) {
            Surface(
                onClick = onToggleHeart,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .graphicsLayer {
                            scaleX = heartScale
                            scaleY = heartScale
                        },
                ) {
                    groupedReactions.forEach { (emoji, count) ->
                        Text(
                            text = if (count > 1) "$emoji $count" else emoji,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        } else if (activeReaction != null) {
            Surface(
                onClick = onToggleHeart,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = activeReaction,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .graphicsLayer {
                            scaleX = heartScale
                            scaleY = heartScale
                        },
                )
            }
        } else {
            IconButton(
                onClick = onToggleHeart,
                modifier = Modifier.size(22.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.FavoriteBorder,
                    contentDescription = "Thả cảm xúc",
                    tint = textColor,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun ReplyPreviewBanner(
    target: MessageUiModel,
    motionState: LiquidGlassMotionState,
    onClearReply: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Reply,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Đang trả lời ${target.senderName}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = sanitizeChatSharePreview(target.content),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClearReply) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Hủy trả lời",
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatMessageComposer(
    draft: String,
    hasPendingMedia: Boolean = false,
    isUploadingVideo: Boolean,
    motionState: LiquidGlassMotionState,
    onDraftChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onPickDocument: () -> Unit = {},
    onOpenCamera: () -> Unit,
    onSendLocation: (() -> Unit)? = null,
    isSendingLocation: Boolean = false,
    onCommitContentUri: ((Uri) -> Unit)? = null,
    onSend: () -> Unit,
) {
    var showAttachMenu by remember { mutableStateOf(false) }
    val canSend = draft.isNotBlank() || hasPendingMedia
    val receiveContentListener = remember(onCommitContentUri) {
        ReceiveContentListener { transferableContent ->
            if (onCommitContentUri == null || !transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null) {
                    onCommitContentUri(uri)
                    true
                } else {
                    false
                }
            }
        }
    }
    val isDarkChat = LocalLiquidGlassDarkTheme.current
    val composerShape = RoundedCornerShape(28.dp)
    val composerBg = if (isDarkChat) IosCardBg else Color.White
    val composerBorder = if (isDarkChat) IosGlassDarkBorder else IosGlassLightBorder
    val actionChipBg = if (isDarkChat) IosSheetBg else Color(0xFFF2F2F7)
    val actionChipTint = if (isDarkChat) Color.White else Color(0xFF111827)

    Surface(
        shape = composerShape,
        color = composerBg,
        border = BorderStroke(0.5.dp, composerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                val attachInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { showAttachMenu = true },
                    enabled = !isUploadingVideo,
                    interactionSource = attachInteraction,
                    shape = CircleShape,
                    color = actionChipBg,
                    contentColor = actionChipTint,
                    modifier = Modifier
                        .size(34.dp)
                        .iosPressEffect(
                            interactionSource = attachInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Đính kèm tệp, video hoặc vị trí",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showAttachMenu,
                    onDismissRequest = { showAttachMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Tệp tin / Tài liệu") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = null,
                                tint = IosBlue,
                            )
                        },
                        onClick = {
                            showAttachMenu = false
                            onPickDocument()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Video Full HD+") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                tint = IosBlue,
                            )
                        },
                        onClick = {
                            showAttachMenu = false
                            onPickVideo()
                        },
                    )
                    if (onSendLocation != null) {
                        DropdownMenuItem(
                            text = { Text("Vị trí hiện tại") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = IosBlue,
                                )
                            },
                            enabled = !isSendingLocation,
                            onClick = {
                                showAttachMenu = false
                                onSendLocation()
                            },
                        )
                    }
                }
            }
            val cameraInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onOpenCamera,
                enabled = !isUploadingVideo,
                interactionSource = cameraInteraction,
                shape = CircleShape,
                color = actionChipBg,
                contentColor = actionChipTint,
                modifier = Modifier
                    .size(34.dp)
                    .iosPressEffect(
                        interactionSource = cameraInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = "Chụp ảnh hoặc quay video trực tiếp",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            val galleryInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onPickPhoto,
                enabled = !isUploadingVideo,
                interactionSource = galleryInteraction,
                shape = CircleShape,
                color = actionChipBg,
                contentColor = actionChipTint,
                modifier = Modifier
                    .size(34.dp)
                    .iosPressEffect(
                        interactionSource = galleryInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "Chọn nhiều ảnh/video (tối đa 10)",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend) onSend()
                    },
                ),
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (onCommitContentUri != null) {
                            Modifier.contentReceiver(receiveContentListener)
                        } else {
                            Modifier
                        },
                    ),
            )
            Spacer(modifier = Modifier.width(2.dp))
            val sendInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSend,
                enabled = canSend,
                interactionSource = sendInteraction,
                modifier = Modifier
                    .size(38.dp)
                    .iosPressEffect(
                        interactionSource = sendInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                        enabled = canSend,
                    )
                    .clip(CircleShape)
                    .background(
                        if (canSend) {
                            IosBlue
                        } else {
                            actionChipBg
                        },
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Gửi tin nhắn",
                    tint = if (canSend) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Full-screen E2EE image viewer paired with `SharedTransitionLayout` and hardware pinch-to-zoom.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun FullscreenEncryptedImageViewer(
    target: PreviewMediaTarget,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .safeDrawingPadding()
            .pointerInput(target.sharedKey) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                    zoomScale = nextScale
                    if (nextScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
    ) {
        with(sharedTransitionScope) {
            AsyncImage(
                model = resolveFeedImageModel(target.mediaId),
                imageLoader = imageLoader,
                contentDescription = target.caption,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .sharedElement(
                        sharedContentState = rememberSharedContentState(key = target.sharedKey),
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = offsetX
                        translationY = offsetY
                    },
            )
        }

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Đóng ảnh",
                tint = Color.White,
            )
        }

        if (target.caption.isNotBlank()) {
            Text(
                text = target.caption,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.90f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            )
        }
    }
}

@Composable
private fun SharedPostViewerDialog(
    payload: PostShareCardPayload,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onAuthorClick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resolvedVideoUrl = remember(payload.videoUrl, engine) {
        payload.videoUrl?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("http://") || raw.startsWith("https://")) raw
            else engine.resolveServerUrl(raw)
        }
    }
    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    if (!resolvedVideoUrl.isNullOrBlank()) {
        DisposableEffect(resolvedVideoUrl) {
            val player = VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                useFeedDiskCache = true,
            ).apply {
                setMediaItem(MediaItem.fromUri(resolvedVideoUrl))
                volume = 1.0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                prepare()
            }
            exoPlayer = player
            onDispose {
                exoPlayer = null
                runCatching {
                    player.stop()
                    player.release()
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = payload.authorId.isNotBlank()) {
                                onAuthorClick(payload.authorId)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = payload.authorAvatar,
                            displayName = payload.authorName,
                            imageLoader = imageLoader,
                            sizeDp = 36,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = payload.authorName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (payload.authorUsername.isNotBlank()) {
                                Text(
                                    text = "@${payload.authorUsername}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                        )
                    }
                }

                IosDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!resolvedVideoUrl.isNullOrBlank()) {
                        Surface(
                            color = Color.Black,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp),
                        ) {
                            val activePlayer = exoPlayer
                            if (activePlayer != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = true
                                            player = activePlayer
                                        }
                                    },
                                    update = { view ->
                                        if (view.player !== activePlayer) {
                                            view.player = activePlayer
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MeyinLoadingIndicator()
                                }
                            }
                        }
                    } else {
                        val images = payload.imageUrls.ifEmpty {
                            listOfNotNull(payload.thumbnailUrl)
                        }
                        images.forEach { rawImg ->
                            AsyncImage(
                                model = resolveFeedImageModel(rawImg),
                                imageLoader = imageLoader,
                                contentDescription = payload.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 360.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                    }

                    if (payload.title.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = payload.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.dismissKeyboardOnEmptyTap(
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
private class SharedVoiceOpusPlayerState(
    context: Context,
) {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var listener: Player.Listener? = null

    var activeMessageId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val speechAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val created = VideoProcessor.createAudioPreviewExoPlayer(appContext).apply {
            setAudioAttributes(speechAttrs, /* handleAudioFocus = */ true)
        }
        val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    created.seekTo(0L)
                    created.pause()
                }
            }
        }
        created.addListener(playerListener)
        player = created
        listener = playerListener
        return created
    }

    fun isMessagePlaying(messageId: String): Boolean =
        activeMessageId == messageId && isPlaying

    fun toggle(messageId: String, audioUrl: String) {
        if (audioUrl.isBlank()) return
        val activePlayer = ensurePlayer()
        if (activeMessageId == messageId) {
            if (activePlayer.isPlaying) {
                activePlayer.pause()
            } else {
                if (activePlayer.playbackState == Player.STATE_ENDED) {
                    activePlayer.seekTo(0L)
                }
                activePlayer.play()
            }
            return
        }
        activeMessageId = messageId
        isPlaying = false
        activePlayer.stop()
        activePlayer.setMediaItem(MediaItem.fromUri(audioUrl))
        activePlayer.prepare()
        activePlayer.play()
    }

    fun release() {
        val currentPlayer = player
        val currentListener = listener
        if (currentPlayer != null) {
            if (currentListener != null) {
                currentPlayer.removeListener(currentListener)
            }
            currentPlayer.stop()
            currentPlayer.release()
        }
        player = null
        listener = null
        activeMessageId = null
        isPlaying = false
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VoiceOpusMessageBubble(
    message: MessageUiModel,
    isPlaying: Boolean,
    onTogglePlay: (String) -> Unit,
    showSenderName: Boolean,
    palette: CouplePalette,
    haptics: SoulLinkHaptics,
    onLongPressReply: () -> Unit,
) {
    val parsedMeta = remember(message.content) {
        runCatching { org.json.JSONObject(message.content) }.getOrNull()
    }
    val audioUrl = remember(parsedMeta, message.content) {
        parsedMeta?.optString("audio_url", "")?.trim().orEmpty()
    }
    val durationMs = remember(parsedMeta) {
        parsedMeta?.optLong("duration_ms", 0L)?.coerceAtLeast(0L) ?: 0L
    }

    val bubbleBg = if (message.isMine) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val bubbleFg = if (message.isMine) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val durationLabel = "%d:%02d".format(totalSec / 60L, totalSec % 60L)

    Column(
        horizontalAlignment = if (message.isMine) Alignment.End else Alignment.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
            Text(
                text = message.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
        }
        Surface(
            color = bubbleBg,
            contentColor = bubbleFg,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(min = 160.dp, max = 250.dp)
                .combinedClickable(
                    onClick = {
                        haptics.onSegmentTick()
                        onTogglePlay(audioUrl)
                    },
                    onLongClick = {
                        haptics.onLongPress()
                        onLongPressReply()
                    },
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Tạm dừng ghi âm" else "Phát ghi âm",
                    tint = bubbleFg,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tin nhắn thoại (Opus)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = bubbleFg,
                        maxLines = 1,
                    )
                    Text(
                        text = "$durationLabel · ${message.sentAt}",
                        style = MaterialTheme.typography.labelSmall,
                        color = bubbleFg.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemSecurityAlertCard(
    alert: SystemNotificationUiModel,
    isDark: Boolean,
) {
    val categoryUpper = alert.category.trim().uppercase()
    val (accentColor, icon) = when (categoryUpper) {
        "LOGIN_NEW_DEVICE" -> Color(0xFF38BDF8) to Icons.Default.Shield
        "SESSION_KICKED" -> Color(0xFFF59E0B) to Icons.Default.Warning
        "SUSPICIOUS_ACTIVITY" -> Color(0xFFEF4444) to Icons.Default.Warning
        "SECURITY_CHANGE" -> Color(0xFF10B981) to Icons.Default.Shield
        else -> Color(0xFF7C6BFF) to Icons.Default.Shield
    }
    val cardBg = if (isDark) Color(0xFF0E0E12) else Color(0xFFF5F5F7)
    val cardBorder = if (isDark) Color(0xFF1F1F27) else Color(0xFFE2E2E8)
    val titleColor = if (isDark) Color.White else Color.Black
    val bodyColor = if (isDark) Color(0xFFD1D5DB) else Color(0xFF374151)
    val timeText = remember(alert.createdAt) {
        runCatching {
            java.time.OffsetDateTime.parse(alert.createdAt)
                .atZoneSameInstant(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
        }.getOrDefault("")
    }

    Surface(
        color = cardBg,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (!alert.isRead) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }
                }
                Text(
                    text = alert.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor,
                )
                if (timeText.isNotBlank()) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8E8E93),
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageUserSearchDialog(
    engine: SoulLinkEngine,
    currentUserId: String,
    suggestedPartners: List<ChatPartnerUiModel>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSelectPartner: (ChatPartnerUiModel) -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UserSearchUiModel>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val cleaned = query.trim().trimStart('@').trim()
        if (cleaned.isEmpty()) {
            results = emptyList()
            isSearching = false
            errorMessage = null
            return@LaunchedEffect
        }
        delay(280L)
        isSearching = true
        errorMessage = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                engine.searchUsers(cleaned)
                    .map { it.toUiModel() }
                    .filter { user ->
                        user.id.isNotBlank() && !user.id.equals(currentUserId, ignoreCase = true)
                    }
            }
        }
        isSearching = false
        res.onSuccess { list ->
            results = list
            errorMessage = null
        }.onFailure { err ->
            results = emptyList()
            errorMessage = err.message ?: "Không thể tìm kiếm người dùng. Vui lòng thử lại."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tìm người nhắn tin",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Nhập tên, username hoặc @handle...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa từ khóa",
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                )

                val cleanedQuery = query.trim().trimStart('@').trim()
                when {
                    isSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                    errorMessage != null -> {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    cleanedQuery.isEmpty() -> {
                        if (suggestedPartners.isEmpty()) {
                            Text(
                                text = "Nhập tên, username hoặc @handle để tìm người dùng trên Meyin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            Text(
                                text = "Liên hệ gần đây",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(suggestedPartners, key = { it.userId }) { partner ->
                                    MessageSearchPartnerRow(
                                        displayName = partner.displayName,
                                        username = partner.username,
                                        avatarUrl = partner.avatarUrl,
                                        isOnline = partner.isOnline,
                                        isVerified = partner.isVerifiedRealUser,
                                        imageLoader = imageLoader,
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onSelectPartner(partner)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    results.isEmpty() -> {
                        Text(
                            text = "Không tìm thấy người dùng phù hợp với \"$cleanedQuery\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(results, key = { it.id }) { user ->
                                MessageSearchPartnerRow(
                                    displayName = user.displayName,
                                    username = user.username,
                                    avatarUrl = user.avatarUrl,
                                    isOnline = user.isOnline,
                                    isVerified = user.isVerifiedRealUser,
                                    imageLoader = imageLoader,
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectPartner(
                                            ChatPartnerUiModel(
                                                userId = user.id,
                                                username = user.username,
                                                displayName = user.displayName,
                                                avatarUrl = user.avatarUrl,
                                                isOnline = user.isOnline,
                                                isVerifiedRealUser = user.isVerifiedRealUser,
                                                relationType = user.relationType ?: user.relationStatus,
                                                moodSummary = listOf(user.moodEmoji, user.moodText)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" "),
                                            )
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        },
    )
}

@Composable
private fun MessageSearchPartnerRow(
    displayName: String,
    username: String,
    avatarUrl: String?,
    isOnline: Boolean,
    isVerified: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    imageLoader = imageLoader,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = displayName.take(1).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            if (isOnline) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(ONLINE_GREEN),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = displayName.ifBlank { username },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isVerified) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = "Đã xác thực",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (username.isNotBlank()) {
                Text(
                    text = "@${username.trimStart('@')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
