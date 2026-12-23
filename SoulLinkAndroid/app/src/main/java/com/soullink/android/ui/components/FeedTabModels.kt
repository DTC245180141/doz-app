package com.soullink.android.ui.components

import com.soullink.android.service.DozMediaPlaybackController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.hardware.LocalDeviceHardwareProfile
import com.soullink.android.location.LocationPermissionDialog
import com.soullink.android.location.LocationTracker
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.SystemErrorPopupDialog
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.toAppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.ConnectionType
import com.soullink.android.ui.media.EffectiveQuality
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaDownloadManager
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.PerformanceConfig
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.SpeedTier
import com.soullink.android.ui.media.VideoDownloadEligibility
import com.soullink.android.ui.media.VideoExportQuality
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.media.rememberSizedImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.FriendLocationUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.model.PendingFriendRequestUiModel
import com.soullink.android.ui.model.PostCommentUiModel
import com.soullink.android.ui.model.UserSearchUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosCardBg
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosDividerColor
import com.soullink.android.ui.theme.IosGlassDarkBorder
import com.soullink.android.ui.theme.IosGlassDarkFill
import com.soullink.android.ui.theme.IosGlassLightBorder
import com.soullink.android.ui.theme.IosGlassLightFill
import com.soullink.android.ui.theme.IosLabelSecondary
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.OledBg
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.oledBorder
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import com.soullink.android.ui.util.formatPostTimestamp
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable

internal data class FeedImageViewerTarget(
    val post: FeedPostUiModel,
    val initialIndex: Int,
)

@Immutable
internal data class FeedVideoViewerTarget(
    val post: FeedPostUiModel,
    val videoUrl: String,
    val initialPositionMs: Long,
)

internal fun isOwnFeedPost(
    post: FeedPostUiModel,
    currentUserId: String,
    currentUserUsername: String,
): Boolean {
    if (post.isMine) return true
    val normalizedCurrentId = currentUserId.trim()
    val normalizedAuthorId = post.authorId.trim()
    if (normalizedCurrentId.isNotEmpty() &&
        normalizedAuthorId.isNotEmpty() &&
        normalizedAuthorId.equals(normalizedCurrentId, ignoreCase = true)
    ) {
        return true
    }
    val normalizedCurrentUsername = currentUserUsername.trim().removePrefix("@")
    val normalizedAuthorUsername = post.authorUsername.trim().removePrefix("@")
    return normalizedCurrentUsername.isNotEmpty() &&
        normalizedAuthorUsername.isNotEmpty() &&
        normalizedAuthorUsername.equals(normalizedCurrentUsername, ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable

internal enum class PostVisibilityOption(
    val apiValue: String,
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    PUBLIC("public", "Công khai", "Mọi người đều có thể xem", Icons.Rounded.Public),
    FRIENDS("friends", "Bạn bè", "Chỉ bạn bè của bạn xem được", Icons.Rounded.Group),
    COUPLE("couple", "Couple", "Chỉ bạn và người yêu xem được", Icons.Rounded.Favorite),
    PRIVATE("private", "Chỉ mình tôi", "Chỉ riêng bạn nhìn thấy bài viết", Icons.Rounded.Lock);

    companion object {
        fun fromRaw(raw: String): PostVisibilityOption =
            when (raw.trim().lowercase()) {
                "friends" -> FRIENDS
                "couple" -> COUPLE
                "private", "only_me" -> PRIVATE
                else -> PUBLIC
            }
    }
}

internal fun postPrivacyIconAndLabel(visibility: String): Pair<ImageVector, String> {
    val option = PostVisibilityOption.fromRaw(visibility)
    return option.icon to option.label
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable

internal fun formatPostLocationBadge(distanceKm: Double?, province: String?): String? {
    if (distanceKm != null && distanceKm.isFinite() && distanceKm >= 0.0) {
        return when {
            distanceKm < 1.0 -> {
                val meters = (distanceKm * 1000.0).roundToInt().coerceAtLeast(1)
                "Cách $meters m"
            }
            distanceKm < 10.0 -> String.format(Locale.US, "Cách %.1f km", distanceKm)
            else -> "Cách ${distanceKm.roundToInt()} km"
        }
    }
    return province?.trim()?.takeIf { it.isNotEmpty() }
}

@Composable

internal fun resolveFeedImageModel(rawPath: String): Any {
    val trimmed = rawPath.trim()
    return when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
            if (trimmed.contains("/uploads/") || trimmed.contains("/media/") || trimmed.contains("/api/")) {
                ProtectedRemoteImageModel(path = trimmed)
            } else {
                trimmed
            }
        }
        trimmed.startsWith("content://") || trimmed.startsWith("file://") -> trimmed
        trimmed.startsWith("/") -> ProtectedRemoteImageModel(path = trimmed)
        else -> EncryptedMediaModel(mediaId = trimmed)
    }
}

internal fun isVideoMediaUrl(rawUrl: String): Boolean {
    val clean = rawUrl.trim().substringBefore('?').substringBefore('#').lowercase()
    return clean.endsWith(".mp4") || clean.endsWith(".mov") || clean.endsWith(".webm")
}

internal fun resolvePostVideoPath(post: FeedPostUiModel): String? {
    val explicitVideo = post.videoUrl?.trim().takeIf { !it.isNullOrBlank() }
    val candidate = explicitVideo ?: post.imageUrls.firstOrNull { isVideoMediaUrl(it) }
    val hasVideo = post.mediaType.equals("video", ignoreCase = true) || !candidate.isNullOrBlank()
    return if (hasVideo) candidate else null
}

internal fun feedPostContentType(post: FeedPostUiModel): String {
    val resolvedVideo = resolvePostVideoPath(post)
    return when {
        !resolvedVideo.isNullOrBlank() -> "feed_post_video"
        post.imageUrls.isNotEmpty() -> "feed_post_image"
        else -> "feed_post_text"
    }
}

/**
 * Thuật toán phát hiện bài viết video nằm rõ nhất trong vùng nhìn thấy của `LazyColumn`:
 * - Tính chiều cao thực tế lọt trong `[viewportStartOffset, viewportEndOffset]`.
 * - Chỉ chọn 1 `postId` có tỷ lệ hiển thị >= 60% lớn nhất (ưu tiên gần tâm màn hình khi ngang nhau).
 * - Trả về `null` nếu không có bài viết video nào đạt ngưỡng >= 60%.
 */
internal fun findMostVisibleVideoPostId(
    layoutInfo: LazyListLayoutInfo,
    videoPostIds: Set<String>,
): String? {
    if (videoPostIds.isEmpty()) return null
    val visibleItems = layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return null

    val viewportStart = layoutInfo.viewportStartOffset
    val viewportEnd = layoutInfo.viewportEndOffset
    if (viewportEnd <= viewportStart) return null
    val viewportCenter = (viewportStart + viewportEnd) / 2f

    var bestPostId: String? = null
    var bestVisibleRatio = 0f
    var bestCenterDistance = Float.MAX_VALUE

    for (item in visibleItems) {
        val postId = item.key as? String ?: continue
        if (postId !in videoPostIds || item.size <= 0) continue

        val itemTop = item.offset
        val itemBottom = item.offset + item.size
        val visibleTop = maxOf(itemTop, viewportStart)
        val visibleBottom = minOf(itemBottom, viewportEnd)
        val visibleHeight = (visibleBottom - visibleTop).coerceAtLeast(0)
        val visibleRatio = visibleHeight.toFloat() / item.size.toFloat()
        if (visibleRatio < 0.60f) continue

        val itemCenter = (itemTop + itemBottom) / 2f
        val centerDistance = abs(itemCenter - viewportCenter)

        val isBetterRatio = visibleRatio > bestVisibleRatio + 0.01f
        val isTiedCloserToCenter =
            abs(visibleRatio - bestVisibleRatio) <= 0.01f && centerDistance < bestCenterDistance
        if (bestPostId == null || isBetterRatio || isTiedCloserToCenter) {
            bestPostId = postId
            bestVisibleRatio = visibleRatio
            bestCenterDistance = centerDistance
        }
    }
    return bestPostId
}

private suspend fun loadFeedImageBytesForSave(
    context: Context,
    engine: SoulLinkEngine,
    rawPath: String,
): ByteArray {
    val trimmed = rawPath.trim()
    return when {
        trimmed.startsWith("content://") || trimmed.startsWith("file://") -> {
            context.contentResolver.openInputStream(Uri.parse(trimmed))?.use { it.readBytes() }
                ?: error("Không thể đọc ảnh từ thiết bị")
        }
        trimmed.startsWith("http://") ||
            trimmed.startsWith("https://") ||
            trimmed.startsWith("/") -> engine.fetchExternalOrProtectedBytes(trimmed)
        else -> engine.decryptAndDownsampleImage(
            mediaId = trimmed,
            targetWidth = 2048u,
            targetHeight = 2048u,
        )
    }
}

internal fun saveImageBytesToGallery(context: Context, bytes: ByteArray) {
    if (bytes.isEmpty()) error("Dữ liệu ảnh trống")
    val (mimeType, ext) = when {
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte() -> "image/webp" to "webp"
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> "image/jpeg" to "jpg"
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() -> "image/png" to "png"
        else -> "image/webp" to "webp"
    }

    val filename = "SoulLink_${System.currentTimeMillis()}.$ext"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, mimeType)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Meyin")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Không thể tạo tệp ảnh trong Thư viện")

    try {
        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
            stream.flush()
        } ?: error("Không thể ghi dữ liệu ảnh")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

@Composable

internal fun buildPostShareSummaryLine(post: FeedPostUiModel): String {
    val hasVideo = !resolvePostVideoPath(post).isNullOrBlank()
    val author = post.authorDisplayName.ifBlank { post.authorUsername }.ifBlank { "Meyin" }
    val snippet = post.content.trim().replace('\n', ' ').take(48)
    return when {
        hasVideo && snippet.isNotBlank() -> "🎬 Video từ $author · $snippet"
        hasVideo -> "🎬 Video từ $author"
        snippet.isNotBlank() -> "📝 Bài viết của $author · $snippet"
        else -> "📝 Bài viết của $author"
    }
}

internal fun buildPostShareMessagePayload(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
): String {
    val resolvedVideo = resolvePostVideoPath(post)
    val fullVideoUrl = resolvedVideo?.let { engine.resolveServerUrl(it) }.orEmpty()
    val thumbRaw = post.videoThumbnailUrl?.takeIf { it.isNotBlank() }
        ?: post.videoThumbnailMediaId?.takeIf { it.isNotBlank() }
        ?: post.imageUrls.firstOrNull { !isVideoMediaUrl(it) }.orEmpty()
    val authorName = post.authorDisplayName.ifBlank { post.authorUsername }.ifBlank { "Meyin" }
    val titleText = post.content.trim().ifBlank {
        if (fullVideoUrl.isNotBlank()) "Video của $authorName" else "Bài viết của $authorName"
    }
    val shortTitle = titleText.replace('\n', ' ').take(44)
    val prefix = if (fullVideoUrl.isNotBlank()) {
        "🎬 Đã chia sẻ video: $shortTitle"
    } else {
        "📝 Đã chia sẻ bài viết: $shortTitle"
    }
    val json = JSONObject().apply {
        put("type", "post_share")
        put("post_id", post.id)
        put("title", titleText.take(240))
        put("author_id", post.authorId)
        put("author_name", authorName)
        put("author_username", post.authorUsername)
        put("author_avatar", post.authorAvatarUrl.orEmpty())
        put("thumbnail_url", thumbRaw)
        put("video_url", fullVideoUrl)
        put("media_type", if (fullVideoUrl.isNotBlank()) "video" else post.mediaType)
        put(
            "image_urls",
            JSONArray().apply {
                post.imageUrls.filterNot { isVideoMediaUrl(it) }.take(4).forEach { put(it) }
            },
        )
    }.toString()
    return "$prefix\n$POST_SHARE_MARKER$json"
}

@Composable
