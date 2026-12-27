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

@Composable
internal fun rememberPostShareActionItems(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onReportClick: (() -> Unit)? = null,
    isBackgroundPlaying: Boolean = false,
    onBackgroundPlayClick: (() -> Unit)? = null,
): List<ShareActionItem> {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    var isDownloading by remember(post.id) { mutableStateOf(false) }

    val videoPath = remember(post.id, post.videoUrl) { resolvePostVideoPath(post) }
    val canShowDownload = !com.soullink.android.ui.media.MediaDownloadManager.isSystemMusicBlocked(post)
    val downloadEligibility = remember(post.id, post.allowDownload, post.hasMusic, post.musicId) {
        com.soullink.android.ui.media.MediaDownloadManager.evaluatePostVideoDownload(post)
    }

    return buildList {
        if (!videoPath.isNullOrBlank() && canShowDownload) {
            val isAllowed = downloadEligibility == com.soullink.android.ui.media.VideoDownloadEligibility.ALLOWED
            add(
                ShareActionItem(
                    id = "download_video",
                    label = if (isAllowed) "Tải xuống" else "Tải xuống (Đã tắt)",
                    icon = Icons.Rounded.Download,
                    enabled = isAllowed && !isDownloading,
                    isLoading = isDownloading,
                    subtitle = if (isAllowed) "Lưu video" else "Tác giả đã tắt",
                    onClick = {
                        if (!isAllowed) return@ShareActionItem
                        haptics.onSegmentTick()
                        onDismiss()
                        com.soullink.android.ui.media.MediaDownloadManager.startBackgroundVideoDownload(
                            context = context,
                            engine = engine,
                            rawVideoPath = engine.resolveServerUrl(videoPath),
                            post = post,
                        )
                    },
                )
            )
        }

        if (onBackgroundPlayClick != null && !videoPath.isNullOrBlank()) {
            add(
                ShareActionItem(
                    id = "background_play",
                    label = if (isBackgroundPlaying) "Đang phát nền" else "Nghe nền",
                    icon = Icons.Rounded.Headphones,
                    isSelected = isBackgroundPlaying,
                    onClick = {
                        haptics.onSegmentTick()
                        onBackgroundPlayClick()
                        onDismiss()
                    },
                )
            )
        }

        add(
            ShareActionItem(
                id = "system_share",
                label = "Ứng dụng khác",
                icon = Icons.Default.Share,
                onClick = {
                    haptics.onSegmentTick()
                    val shareBody = buildString {
                        append(post.authorDisplayName.ifBlank { post.authorUsername })
                        if (post.content.isNotBlank()) {
                            append(": ")
                            append(post.content.take(220))
                        }
                        append("\nhttps://api.duanlqd.tech/posts/${post.id}")
                    }
                    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, shareBody)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(sendIntent, "Chia sẻ qua ứng dụng khác")
                    )
                    onDismiss()
                },
            )
        )

        add(
            ShareActionItem(
                id = "copy_link",
                label = "Sao chép",
                icon = Icons.Rounded.ContentCopy,
                onClick = {
                    haptics.onSegmentTick()
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as? android.content.ClipboardManager
                    val textToCopy = post.content.ifBlank { "https://api.duanlqd.tech/posts/${post.id}" }
                    clipboard?.setPrimaryClip(
                        android.content.ClipData.newPlainText("Meyin Post", textToCopy)
                    )
                    android.widget.Toast.makeText(
                        context,
                        "Đã sao chép nội dung",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    onDismiss()
                },
            )
        )

        if (onReportClick != null) {
            add(
                ShareActionItem(
                    id = "report_post",
                    label = "Báo cáo",
                    icon = Icons.Rounded.Flag,
                    onClick = {
                        haptics.onSegmentTick()
                        onDismiss()
                        onReportClick()
                    },
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharePostToFriendsBottomSheet(
    titleText: String = "Chia sẻ qua tin nhắn",
    previewLabel: String,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    cachedFriends: List<FriendLocationUiModel> = emptyList(),
    actionItems: List<ShareActionItem> = emptyList(),
    onSendToFriend: suspend (FriendLocationUiModel) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var searchQuery by remember { mutableStateOf("") }
    var friends by remember(cachedFriends) { mutableStateOf(cachedFriends) }
    var isLoadingFriends by remember { mutableStateOf(cachedFriends.isEmpty()) }
    var sendingUserIds by remember { mutableStateOf(emptySet<String>()) }
    var sentUserIds by remember { mutableStateOf(emptySet<String>()) }
    var sendError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(engine, cachedFriends) {
        if (cachedFriends.isNotEmpty()) {
            friends = cachedFriends
            isLoadingFriends = false
        } else {
            isLoadingFriends = true
            val cached = withContext(Dispatchers.IO) {
                runCatching { engine.getCachedFriendsByArea(null).map { it.toUiModel() } }
                    .getOrDefault(emptyList())
            }
            friends = cached
            isLoadingFriends = false
        }
    }

    val filteredFriends = remember(friends, searchQuery) {
        val q = searchQuery.trim()
        friends.filter { f ->
            f.userId.isNotBlank() && (
                q.isEmpty() ||
                    f.displayName.contains(q, ignoreCase = true) ||
                    f.username.contains(q, ignoreCase = true)
                )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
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
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = previewLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm bạn bè theo tên hoặc tên người dùng...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            sendError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Box(
                modifier = Modifier.fillMaxWidth(),
            ) {
                when {
                    isLoadingFriends -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MeyinLoadingIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                    filteredFriends.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (friends.isEmpty()) {
                                    "Chưa có bạn bè nào trong danh sách."
                                } else {
                                    "Không tìm thấy bạn bè phù hợp."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    else -> {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = filteredFriends,
                                key = { "share_friend_${it.userId}" },
                                contentType = { "share_friend_chip" },
                            ) { friend ->
                                val isSendingFriend = friend.userId in sendingUserIds
                                val isSentFriend = friend.userId in sentUserIds
                                val friendInteraction = remember { MutableInteractionSource() }
                                val shortName = friend.displayName.ifBlank { friend.username }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .width(68.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .iosPressEffect(
                                            interactionSource = friendInteraction,
                                            scaleDown = IosPressScale.BUTTON,
                                            enabled = !isSendingFriend && !isSentFriend,
                                        )
                                        .clickable(
                                            interactionSource = friendInteraction,
                                            indication = null,
                                            enabled = !isSendingFriend && !isSentFriend,
                                        ) {
                                            haptics.onSegmentTick()
                                            sendError = null
                                            sendingUserIds = sendingUserIds + friend.userId
                                            scope.launch {
                                                val res = onSendToFriend(friend)
                                                sendingUserIds = sendingUserIds - friend.userId
                                                res.onSuccess {
                                                    haptics.onPinUnlockSuccess()
                                                    sentUserIds = sentUserIds + friend.userId
                                                }.onFailure { err ->
                                                    haptics.onPinUnlockError()
                                                    sendError = err.message ?: "Không thể gửi tới $shortName"
                                                }
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.size(56.dp),
                                    ) {
                                        FeedAuthorAvatar(
                                            avatarUrl = friend.avatarUrl,
                                            displayName = shortName,
                                            imageLoader = imageLoader,
                                            sizeDp = 54,
                                        )
                                        if (isSendingFriend) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(54.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.45f)),
                                            ) {
                                                MeyinLoadingIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    strokeWidth = 2.dp,
                                                    color = Color.White,
                                                )
                                            }
                                        } else if (isSentFriend) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Đã gửi",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (isSentFriend) "Đã gửi" else shortName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSentFriend) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (actionItems.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    actionItems.forEach { action ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .width(84.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = action.enabled && !action.isLoading) {
                                    action.onClick()
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = when {
                                    action.isSelected -> MaterialTheme.colorScheme.primary
                                    action.enabled -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                                },
                                modifier = Modifier.size(46.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (action.isLoading) {
                                        MeyinLoadingIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = action.icon,
                                            contentDescription = action.label,
                                            tint = when {
                                                action.isSelected -> MaterialTheme.colorScheme.onPrimary
                                                action.enabled -> MaterialTheme.colorScheme.onSecondaryContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                            },
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    action.isSelected -> MaterialTheme.colorScheme.primary
                                    action.enabled -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                },
                                fontWeight = if (action.isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal enum class FriendsManageTab(val label: String) {
    REQUESTS("Lời mời"),
    FRIENDS("Bạn bè"),
    DISCOVER("Tìm bạn mới"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FriendsManagementBottomSheet(
    initialTab: FriendsManageTab,
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    currentUserId: String,
    onDismiss: () -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onQuickMessage: (FriendLocationUiModel) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    val isDark = LocalLiquidGlassDarkTheme.current
    val sheetBg = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val sheetText = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
    val sheetMuted = if (isDark) Color(0xFF8E8E93) else Color(0xFF6B7280)
    val sheetDivider = if (isDark) Color(0xFF262629) else Color(0xFFE5E7EB)

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var isRefreshing by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var processingRequestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var removingFriendIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var friendPendingUnfriend by remember { mutableStateOf<FriendLocationUiModel?>(null) }

    var friendsFilterQuery by remember { mutableStateOf("") }
    var discoverQuery by remember { mutableStateOf("") }
    var discoverResults by remember { mutableStateOf<List<UserSearchUiModel>>(emptyList()) }
    var isSearchingUsers by remember { mutableStateOf(false) }
    var sendingRequestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sentRequestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showQrScanner by remember { mutableStateOf(false) }

    suspend fun refreshFriendsData() {
        isRefreshing = true
        val friendsRes = withContext(Dispatchers.IO) {
            runCatching { engine.getFriendsByArea(null).map { it.toUiModel() }.toImmutableList() }
        }
        friendsRes.onSuccess { loaded ->
            stateViewModel.cachedFriends = loaded
        }
        val reqRes = withContext(Dispatchers.IO) {
            runCatching { engine.getFriendRequests().incoming.map { it.toUiModel() }.toImmutableList() }
        }
        reqRes.onSuccess { loaded ->
            stateViewModel.incomingFriendRequests = loaded
        }
        isRefreshing = false
    }

    suspend fun runUserSearch(rawQuery: String) {
        isSearchingUsers = true
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.searchUsers(rawQuery.trim()).map { it.toUiModel() } }
        }
        res.onSuccess { list ->
            discoverResults = list.filterNot { it.id.equals(currentUserId, ignoreCase = true) }
        }
        isSearchingUsers = false
    }

    LaunchedEffect(Unit) {
        refreshFriendsData()
        runUserSearch("")
    }

    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Expanded)
    val incomingRequests = stateViewModel.incomingFriendRequests
    val friends = stateViewModel.cachedFriends
    val filteredFriends = remember(friends, friendsFilterQuery) {
        val q = friendsFilterQuery.trim().lowercase()
        if (q.isEmpty()) {
            friends
        } else {
            friends.filter {
                it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = sheetText,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 380.dp, max = 640.dp)
                .background(sheetBg),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                FriendsManageTab.entries.forEach { tab ->
                    val isSelected = selectedTab == tab
                    val title = when (tab) {
                        FriendsManageTab.REQUESTS ->
                            if (incomingRequests.isNotEmpty()) "${tab.label} (${incomingRequests.size})" else tab.label
                        FriendsManageTab.FRIENDS -> "${tab.label} (${friends.size})"
                        FriendsManageTab.DISCOVER -> tab.label
                    }
                    Column(
                        modifier = Modifier
                            .iosPress(scaleDown = IosPressScale.BUTTON) {
                                haptics.onSegmentTick()
                                selectedTab = tab
                            }
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = title,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) sheetText else sheetMuted,
                            maxLines = 1,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isSelected) sheetText else Color.Transparent),
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (isRefreshing) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = sheetText,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)

            statusNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
            }

            when (selectedTab) {
                FriendsManageTab.REQUESTS -> {
                    if (incomingRequests.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Không có lời mời kết bạn nào đang chờ.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = sheetMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            items(
                                items = incomingRequests,
                                key = { it.id },
                                contentType = { "incoming_friend_request" },
                            ) { req: PendingFriendRequestUiModel ->
                                val isBusy = req.id in processingRequestIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenUserProfile(req.userId) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = req.avatarUrl,
                                        displayName = req.displayName,
                                        imageLoader = imageLoader,
                                        sizeDp = 42,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = req.displayName.ifBlank { req.username },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = sheetText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${req.username.removePrefix("@")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = sheetMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    TextButton(
                                        enabled = !isBusy,
                                        onClick = {
                                            haptics.onPinUnlockError()
                                            scope.launch {
                                                processingRequestIds = processingRequestIds + req.id
                                                val res = withContext(Dispatchers.IO) {
                                                    runCatching { engine.rejectFriendRequest(req.id) }
                                                }
                                                res.onSuccess {
                                                    stateViewModel.incomingFriendRequests = stateViewModel.incomingFriendRequests
                                                        .filterNot { it.id == req.id }
                                                        .toImmutableList()
                                                    statusNotice = "Đã từ chối lời mời của ${req.displayName}"
                                                }.onFailure { err ->
                                                    statusNotice = err.message ?: "Không thể từ chối lời mời"
                                                }
                                                processingRequestIds = processingRequestIds - req.id
                                            }
                                        },
                                    ) {
                                        Text("Từ chối", color = sheetMuted)
                                    }
                                    Button(
                                        enabled = !isBusy,
                                        onClick = {
                                            haptics.onPinUnlockSuccess()
                                            scope.launch {
                                                processingRequestIds = processingRequestIds + req.id
                                                val res = withContext(Dispatchers.IO) {
                                                    runCatching { engine.acceptFriendRequest(req.id) }
                                                }
                                                res.onSuccess {
                                                    stateViewModel.incomingFriendRequests = stateViewModel.incomingFriendRequests
                                                        .filterNot { it.id == req.id }
                                                        .toImmutableList()
                                                    statusNotice = "Đã trở thành bạn bè với ${req.displayName}"
                                                    refreshFriendsData()
                                                }.onFailure { err ->
                                                    statusNotice = err.message ?: "Không thể chấp nhận lời mời"
                                                }
                                                processingRequestIds = processingRequestIds - req.id
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    ) {
                                        if (isBusy) {
                                            MeyinLoadingIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        } else {
                                            Text("Chấp nhận")
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
                            }
                        }
                    }
                }

                FriendsManageTab.FRIENDS -> {
                    OutlinedTextField(
                        value = friendsFilterQuery,
                        onValueChange = { friendsFilterQuery = it },
                        singleLine = true,
                        placeholder = { Text("Lọc bạn bè theo tên hoặc tên người dùng...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
                    if (filteredFriends.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (friends.isEmpty()) "Chưa có bạn bè nào." else "Không tìm thấy bạn bè phù hợp.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = sheetMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            items(
                                items = filteredFriends,
                                key = { it.userId },
                                contentType = { "friend_row" },
                            ) { friend ->
                                val isRemoving = friend.userId in removingFriendIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenUserProfile(friend.userId) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box {
                                        FeedAuthorAvatar(
                                            avatarUrl = friend.avatarUrl,
                                            displayName = friend.displayName,
                                            imageLoader = imageLoader,
                                            sizeDp = 42,
                                        )
                                        if (friend.isOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .size(11.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF34C759))
                                                    .border(1.5.dp, sheetBg, CircleShape),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = friend.displayName.ifBlank { friend.username },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = sheetText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${friend.username.removePrefix("@")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = sheetMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onQuickMessage(friend) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Chat,
                                            contentDescription = "Nhắn tin",
                                            tint = sheetText,
                                        )
                                    }
                                    IconButton(
                                        enabled = !isRemoving,
                                        onClick = { friendPendingUnfriend = friend },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PersonRemove,
                                            contentDescription = "Hủy kết bạn",
                                            tint = sheetMuted,
                                        )
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
                            }
                        }
                    }
                }

                FriendsManageTab.DISCOVER -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = discoverQuery,
                            onValueChange = { next ->
                                discoverQuery = next
                                scope.launch { runUserSearch(next) }
                            },
                            singleLine = true,
                            placeholder = { Text("Tìm bạn mới theo tên hoặc tên người dùng...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        showQrScanner = true
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.QrCodeScanner,
                                        contentDescription = "Quét mã QR tìm bạn",
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
                    if (isSearchingUsers) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            MeyinLoadingIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else if (discoverResults.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Không tìm thấy người dùng phù hợp.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = sheetMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        val existingFriendIds = remember(friends) { friends.map { it.userId }.toSet() }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            items(
                                items = discoverResults,
                                key = { it.id },
                                contentType = { "discover_user_row" },
                            ) { user ->
                                val isFriend = user.id in existingFriendIds || !user.relationType.isNullOrBlank()
                                val isSending = user.id in sendingRequestIds
                                val isSent = user.id in sentRequestIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenUserProfile(user.id) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = user.avatarUrl,
                                        displayName = user.displayName.ifBlank { user.username },
                                        imageLoader = imageLoader,
                                        sizeDp = 42,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = user.displayName.ifBlank { user.username },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = sheetText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${user.username.removePrefix("@")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = sheetMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    when {
                                        isFriend -> {
                                            Text(
                                                text = "Bạn bè",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = sheetMuted,
                                            )
                                        }
                                        isSent -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = "Đã gửi",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        else -> {
                                            Button(
                                                enabled = !isSending,
                                                onClick = {
                                                    haptics.onSegmentTick()
                                                    scope.launch {
                                                        sendingRequestIds = sendingRequestIds + user.id
                                                        val res = withContext(Dispatchers.IO) {
                                                            runCatching { engine.sendFriendRequest(user.id, "friend") }
                                                        }
                                                        res.onSuccess {
                                                            sentRequestIds = sentRequestIds + user.id
                                                            statusNotice = "Đã gửi lời mời kết bạn tới ${user.displayName}"
                                                        }.onFailure { err ->
                                                            statusNotice = err.message ?: "Không thể gửi lời mời"
                                                        }
                                                        sendingRequestIds = sendingRequestIds - user.id
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                            ) {
                                                if (isSending) {
                                                    MeyinLoadingIndicator(
                                                        modifier = Modifier.size(14.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.onPrimary,
                                                    )
                                                } else {
                                                    Text("Kết bạn")
                                                }
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = sheetDivider)
                            }
                        }
                    }
                }
            }
        }
    }

    friendPendingUnfriend?.let { target ->
        AlertDialog(
            onDismissRequest = { friendPendingUnfriend = null },
            title = { Text("Hủy kết bạn") },
            text = { Text("Bạn có chắc muốn hủy kết bạn với ${target.displayName} không?") },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        friendPendingUnfriend = null
                        scope.launch {
                            removingFriendIds = removingFriendIds + target.userId
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.removeFriend(target.userId) }
                            }
                            res.onSuccess {
                                stateViewModel.cachedFriends = stateViewModel.cachedFriends
                                    .filterNot { it.userId.equals(target.userId, ignoreCase = true) }
                                    .toImmutableList()
                                statusNotice = "Đã hủy kết bạn với ${target.displayName}"
                            }.onFailure { err ->
                                statusNotice = err.message ?: "Không thể hủy kết bạn"
                            }
                            removingFriendIds = removingFriendIds - target.userId
                        }
                    },
                ) {
                    Text("Hủy kết bạn")
                }
            },
            dismissButton = {
                TextButton(onClick = { friendPendingUnfriend = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            engine = engine,
            onDismiss = { showQrScanner = false },
            onUserResolved = { resolvedUserId ->
                showQrScanner = false
                onDismiss()
                onOpenUserProfile(resolvedUserId)
            },
        )
    }
}
