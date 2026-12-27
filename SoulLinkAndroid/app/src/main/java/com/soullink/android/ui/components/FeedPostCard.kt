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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.soullink.android.ui.media.LocalIsLowEndDevice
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
internal fun FeedPostCard(
    post: FeedPostUiModel,
    authorLiveRoom: com.soullink.android.ui.model.LiveRoomUiModel? = null,
    onWatchLive: (com.soullink.android.ui.model.LiveRoomUiModel) -> Unit = {},
    preResolvedVideoUrl: String? = null,
    isOwnPost: Boolean,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    feedImageLoader: ImageLoader,
    heartColor: Color,
    motionState: LiquidGlassMotionState,
    sharedPlayer: ExoPlayer?,
    isActiveVideo: Boolean,
    isVideoMuted: Boolean,
    isVideoBuffering: Boolean,
    isVideoFirstFrameRendered: Boolean,
    isVideoManuallyPaused: Boolean,
    videoErrorMessage: String?,
    onToggleVideoMute: () -> Unit,
    onToggleVideoPlayPause: () -> Unit = {},
    onOpenVideoFullScreen: (String) -> Unit,
    onRetryVideo: () -> Unit,
    onToggleLike: () -> Unit,
    onSelectReaction: ((FeedReaction) -> Unit)? = null,
    onToggleBookmark: () -> Unit,
    onImageClick: (Int) -> Unit,
    onOpenComments: () -> Unit,
    onSharePost: (() -> Unit)? = null,
    onRequestDeletePost: () -> Unit,
    onChangeVisibility: ((PostVisibilityOption) -> Unit)? = null,
    onReportDiagnosticError: (AppDiagnosticError) -> Unit = {},
    onAuthorClick: (String) -> Unit = {},
    onInquireAttachedProduct: () -> Unit = {},
    containerShape: Shape = RectangleShape,
    showBottomDivider: Boolean = true,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showVisibilityPickerSheet by remember { mutableStateOf(false) }
    var showLocalShareSheet by remember { mutableStateOf(false) }
    var showReportPostSheet by remember { mutableStateOf(false) }
    var reportPostSuccessNotice by remember { mutableStateOf<String?>(null) }
    var isDownloadingVideo by remember(post.id) { mutableStateOf(false) }
    var videoDownloadProgress by remember(post.id) { mutableStateOf<Float?>(null) }
    val cardContext = LocalContext.current
    val cardScope = rememberCoroutineScope()
    val localHaptics = LocalSoulLinkHaptics.current

    val resolvedVideoPath = remember(post.videoUrl, post.imageUrls, post.mediaType) {
        resolvePostVideoPath(post)
    }
    val photoUrls = remember(post.imageUrls, resolvedVideoPath) {
        post.imageUrls.filterNot { isVideoMediaUrl(it) || it == resolvedVideoPath }
    }
    val shouldRenderVideo = !resolvedVideoPath.isNullOrBlank()

    val isDarkTheme = LocalLiquidGlassDarkTheme.current
    val cardBackgroundColor = if (isDarkTheme) OledBg else Color(0xFFFFFFFF)
    val xDividerColor = if (isDarkTheme) IosDividerColor else Color(0xFFE5E5EA)
    val cleanUsername = remember(post.authorUsername) { post.authorUsername.trim().removePrefix("@") }
    val timeLabel = remember(post.createdAt) { formatPostTimestamp(post.createdAt) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(containerShape),
        shape = containerShape,
        color = cardBackgroundColor,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .iosPress(
                            scaleDown = IosPressScale.BUTTON,
                            enabled = post.authorId.isNotBlank(),
                        ) {
                            onAuthorClick(post.authorId)
                        }
                        .clip(CircleShape),
                ) {
                    FeedAuthorAvatar(
                        avatarUrl = post.authorAvatarUrl,
                        displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                        imageLoader = imageLoader,
                        sizeDp = 40,
                        isLive = authorLiveRoom != null,
                        onLiveClick = authorLiveRoom?.let { r -> { onWatchLive(r) } },
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = post.authorDisplayName.ifBlank { post.authorUsername },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isDarkTheme) Color(0xFFFFFFFF) else Color(0xFF000000),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1.3f, fill = false)
                                    .iosPress(
                                        scaleDown = IosPressScale.BUTTON,
                                        enabled = post.authorId.isNotBlank(),
                                    ) {
                                        onAuthorClick(post.authorId)
                                    },
                            )
                            if (post.authorIsVerifiedRealUser) {
                                VerifiedRealUserBadge(compact = true)
                            }
                            if (cleanUsername.isNotBlank()) {
                                Text(
                                    text = "@$cleanUsername",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            if (timeLabel.isNotBlank()) {
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    text = timeLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        Box(modifier = Modifier.zIndex(10f)) {
                            val moreInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = { menuExpanded = true },
                                interactionSource = moreInteraction,
                                modifier = Modifier
                                    .size(28.dp)
                                    .iosPressEffect(
                                        interactionSource = moreInteraction,
                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                    )
                                    .zIndex(10f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Tùy chọn bài viết",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                        val downloadEligibility = MediaDownloadManager.evaluatePostVideoDownload(post)
                        if (
                            shouldRenderVideo &&
                            !resolvedVideoPath.isNullOrBlank() &&
                            downloadEligibility != VideoDownloadEligibility.BLOCKED_SYSTEM_MUSIC
                        ) {
                            val isDownloadAllowed = downloadEligibility == VideoDownloadEligibility.ALLOWED
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isDownloadingVideo) "Đang tải video..." else "Tải video về máy",
                                        color = if (isDownloadAllowed || isDownloadingVideo) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                leadingIcon = {
                                    if (isDownloadingVideo) {
                                        MeyinLoadingIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null,
                                            tint = if (isDownloadAllowed) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                },
                                enabled = !isDownloadingVideo,
                                onClick = {
                                    menuExpanded = false
                                    localHaptics.onSegmentTick()
                                    when (downloadEligibility) {
                                        VideoDownloadEligibility.BLOCKED_SYSTEM_MUSIC -> {
                                            localHaptics.onPinUnlockError()
                                            onReportDiagnosticError(
                                                diagnosticError(
                                                    featureName = "Feed_Video_Download",
                                                    reason = "Bản quyền âm thanh",
                                                    endpointOrSource = "post:${post.id}",
                                                    rawDetail = downloadEligibility.blockMessage,
                                                ),
                                            )
                                        }
                                        VideoDownloadEligibility.BLOCKED_AUTHOR_DISABLED -> {
                                            localHaptics.onPinUnlockError()
                                            onReportDiagnosticError(
                                                diagnosticError(
                                                    featureName = "Feed_Video_Download",
                                                    reason = "Tải xuống bị tắt",
                                                    endpointOrSource = "post:${post.id}",
                                                    rawDetail = downloadEligibility.blockMessage,
                                                ),
                                            )
                                        }
                                        VideoDownloadEligibility.ALLOWED -> {
                                            MediaDownloadManager.startBackgroundVideoDownload(
                                                context = cardContext,
                                                engine = engine,
                                                rawVideoPath = resolvedVideoPath,
                                                post = post,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        if (isOwnPost) {
                            val currentPostVisibility = PostVisibilityOption.fromRaw(post.visibility)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Đổi quyền riêng tư",
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = currentPostVisibility.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    showVisibilityPickerSheet = true
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Xóa bài viết",
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRequestDeletePost()
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Báo cáo bài viết / video",
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Flag,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    showReportPostSheet = true
                                },
                            )
                        }
                    }
                }
            }

            if (isDownloadingVideo) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val progress = videoDownloadProgress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.weight(1f))
                    }
                    Text(
                        text = "Đang tải video...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (showVisibilityPickerSheet) {
                PostVisibilityPickerSheet(
                    currentVisibility = PostVisibilityOption.fromRaw(post.visibility),
                    onSelect = { selectedOption ->
                        showVisibilityPickerSheet = false
                        onChangeVisibility?.invoke(selectedOption)
                    },
                    onDismiss = { showVisibilityPickerSheet = false },
                )
            }

            val isLiveReplayPost = post.content.startsWith("[Đã phát trực tiếp]")
            val displayContent = if (isLiveReplayPost) {
                post.content.removePrefix("[Đã phát trực tiếp]").trim()
            } else {
                post.content
            }
            if (isLiveReplayPost) {
                Surface(
                    color = Color(0xFFFF3B30).copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFFFF3B30).copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF3B30)),
                        )
                        Text(
                            text = "Đã phát trực tiếp",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFF3B30),
                        )
                    }
                }
            }
            if (displayContent.isNotBlank()) {
                Text(
                    text = displayContent,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            when (photoUrls.size) {
                0 -> Unit
                1 -> {
                    val imagePath = photoUrls[0]
                    val imageRequest = rememberFeedCardImageRequest(
                        model = resolveFeedImageModel(imagePath),
                        heightDp = 220.dp,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .iosPress(
                                scaleDown = IosPressScale.CARD_OR_MEDIA,
                                role = Role.Image,
                            ) { onImageClick(0) }
                            .clip(RoundedCornerShape(16.dp)),
                    ) {
                        AsyncImage(
                            model = imageRequest,
                            imageLoader = feedImageLoader,
                            contentDescription = "Ảnh bài viết",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                else -> {
                    val pagerState = rememberPagerState(pageCount = { photoUrls.size })
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            val imagePath = photoUrls[page]
                            val pageRequest = rememberFeedCardImageRequest(
                                model = resolveFeedImageModel(imagePath),
                                heightDp = 230.dp,
                            )
                            AsyncImage(
                                model = pageRequest,
                                imageLoader = feedImageLoader,
                                contentDescription = "Ảnh bài viết ${page + 1}/${photoUrls.size}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .iosPress(
                                        scaleDown = IosPressScale.CARD_OR_MEDIA,
                                        role = Role.Image,
                                    ) { onImageClick(page) },
                            )
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1}/${photoUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            val fallbackVideoUrl = remember(resolvedVideoPath, engine) {
                resolvedVideoPath?.let { engine.resolveServerUrl(it) } ?: ""
            }
            if (shouldRenderVideo && !resolvedVideoPath.isNullOrBlank()) {
                val fullVideoUrl = preResolvedVideoUrl ?: fallbackVideoUrl
                FeedAutoPlayVideoCard(
                    videoUrl = fullVideoUrl,
                    thumbnailMediaId = post.videoThumbnailMediaId,
                    videoThumbnailUrl = post.videoThumbnailUrl,
                    engine = engine,
                    sharedPlayer = sharedPlayer,
                    isActive = isActiveVideo,
                    isMuted = isVideoMuted,
                    isBuffering = isVideoBuffering,
                    isFirstFrameRendered = isVideoFirstFrameRendered,
                    isManuallyPaused = isVideoManuallyPaused,
                    playbackErrorMessage = videoErrorMessage,
                    onToggleMute = onToggleVideoMute,
                    onTogglePlayPause = onToggleVideoPlayPause,
                    onDoubleTapLike = {
                        if (!post.isLiked) {
                            onToggleLike()
                        }
                    },
                    onOpenFullScreen = { onOpenVideoFullScreen(fullVideoUrl) },
                    onRetry = onRetryVideo,
                )
            }

            post.attachedProduct?.let { product ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val thumb = product.thumbnailUrl?.takeIf { it.isNotBlank() }
                        if (thumb != null) {
                            AsyncImage(
                                model = ProtectedRemoteImageModel(thumb),
                                imageLoader = feedImageLoader,
                                contentDescription = product.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ShoppingBag,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = product.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${"%,d".format(product.price).replace(',', '.')} đ",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                        if (!isOwnPost) {
                            Button(
                                onClick = {
                                    localHaptics.onSegmentTick()
                                    onInquireAttachedProduct()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(
                                    text = "Hỏi mua",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReactionButton(
                    reactionKey = post.userReaction,
                    isReacted = post.isLiked,
                    reactionsCount = post.reactionsCount,
                    totalCount = post.likesCount,
                    defaultHeartColor = heartColor,
                    onQuickTap = onToggleLike,
                    onReactionSelect = { rx ->
                        if (onSelectReaction != null) {
                            onSelectReaction(rx)
                        } else {
                            onToggleLike()
                        }
                    },
                    compact = true,
                    showSummaryCluster = true,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .iosPress(
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            role = Role.Button,
                            onClick = onOpenComments,
                        )
                        .clip(RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "Bình luận bài viết",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${post.commentsCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .iosPress(
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            role = Role.Button,
                        ) {
                            if (onSharePost != null) {
                                onSharePost()
                            } else {
                                localHaptics.onSegmentTick()
                                showLocalShareSheet = true
                            }
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Chia sẻ bài viết",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Chia sẻ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                val bookmarkInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onToggleBookmark,
                    interactionSource = bookmarkInteraction,
                    modifier = Modifier
                        .size(30.dp)
                        .iosPressEffect(
                            interactionSource = bookmarkInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                        ),
                ) {
                    Icon(
                        imageVector = if (post.isBookmarked) {
                            Icons.Rounded.Bookmark
                        } else {
                            Icons.Rounded.BookmarkBorder
                        },
                        contentDescription = if (post.isBookmarked) "Bỏ lưu bài viết" else "Lưu bài viết",
                        tint = if (post.isBookmarked) heartColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
                }
            }
            if (showBottomDivider) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = xDividerColor,
                )
            }
        }
    }

    if (showReportPostSheet) {
        ReportBottomSheet(
            engine = engine,
            reportedUserId = post.authorId,
            reportedDisplayName = post.authorDisplayName.ifBlank { post.authorUsername },
            targetType = if (!resolvePostVideoPath(post).isNullOrBlank()) "public_video" else "public_post",
            onDismiss = { showReportPostSheet = false },
            onSubmitted = { msg ->
                showReportPostSheet = false
                reportPostSuccessNotice = msg
            },
        )
    }

    reportPostSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reportPostSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reportPostSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    if (showLocalShareSheet) {
        val localShareActions = rememberPostShareActionItems(
            post = post,
            engine = engine,
            onDismiss = { showLocalShareSheet = false },
            onReportClick = { showReportPostSheet = true },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = buildPostShareSummaryLine(post),
            engine = engine,
            imageLoader = imageLoader,
            actionItems = localShareActions,
            onSendToFriend = { friend ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = buildPostShareMessagePayload(post, engine)
                        engine.sendDirectMessage(
                            peerId = friend.userId,
                            messageType = "TEXT",
                            content = payload,
                            imageUrls = emptyList(),
                            videoUrl = null,
                            videoThumbnailMediaId = null,
                            replyToId = null,
                            replyPreview = null,
                        )
                        Unit
                    }
                }
            },
            onDismiss = { showLocalShareSheet = false },
        )
    }
}



@Composable
internal fun PostAuthorTimestampRow(
    authorUsername: String,
    createdAtIso: String,
    visibility: String,
    modifier: Modifier = Modifier,
    locationLabel: String? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    showUsername: Boolean = true,
) {
    val timeLabel = remember(createdAtIso) { formatPostTimestamp(createdAtIso) }
    val (privacyIcon, privacyDescription) = remember(visibility) {
        postPrivacyIconAndLabel(visibility)
    }
    val cleanUsername = authorUsername.trim().removePrefix("@")
    val cleanLocation = locationLabel?.trim()?.takeIf { it.isNotEmpty() }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showUsername && cleanUsername.isNotBlank()) {
            Text(
                text = "@$cleanUsername",
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
            )
        }
        if (timeLabel.isNotBlank()) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
            )
        }
        if (cleanLocation != null) {
            Text(
                text = cleanLocation,
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = privacyIcon,
            contentDescription = privacyDescription,
            tint = textColor,
            modifier = Modifier.size(13.dp),
        )
    }
}

@Composable
private fun LivePulseRingOverlay(
    color: Color,
    ringWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "live_ring_pulse")
    val pulseAlphaState = transition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_ring_alpha",
    )
    Box(
        modifier = modifier.drawBehind {
            val strokePx = ringWidth.toPx()
            drawCircle(
                color = color.copy(alpha = pulseAlphaState.value),
                radius = ((size.minDimension - strokePx) / 2f).coerceAtLeast(0f),
                style = Stroke(width = strokePx),
            )
        },
    )
}

@Composable
internal fun FeedAuthorAvatar(
    avatarUrl: String?,
    displayName: String,
    imageLoader: ImageLoader,
    sizeDp: Int,
    showOnlineRing: Boolean = false,
    onlineRingColor: Color = LocalCouplePalette.current.onlineBadgeColor,
    isLive: Boolean = false,
    onLiveClick: (() -> Unit)? = null,
    isLowEnd: Boolean = LocalIsLowEndDevice.current,
) {
    val cleanUrl = avatarUrl?.trim().takeIf { !it.isNullOrBlank() }
    val avatarPx = with(LocalDensity.current) { sizeDp.dp.roundToPx() }.coerceAtLeast(32)
    val ringWidth = if (sizeDp >= 44) 2.5.dp else 2.dp
    val ringInset = if (sizeDp >= 44) 3.5.dp else 2.5.dp
    val liveRed = Color(0xFFFF1744)
    val animateLiveRing = isLive && !isLowEnd

    val outerModifier = when {
        animateLiveRing -> Modifier
            .size(sizeDp.dp)
            .padding(ringInset)
        isLive -> Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(width = ringWidth, color = liveRed, shape = CircleShape)
            .padding(ringInset)
        showOnlineRing -> Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(width = ringWidth, color = onlineRingColor, shape = CircleShape)
            .padding(ringInset)
        else -> Modifier.size(sizeDp.dp)
    }
    val clickModifier = if (isLive && onLiveClick != null) {
        Modifier.clickable { onLiveClick() }
    } else {
        Modifier
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = clickModifier.then(Modifier.size(sizeDp.dp)),
    ) {
        if (animateLiveRing) {
            LivePulseRingOverlay(
                color = liveRed,
                ringWidth = ringWidth,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = outerModifier,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Text(
                    text = displayName.trim().take(1).uppercase().ifBlank { "?" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (cleanUrl != null) {
                    val request = rememberSizedImageRequest(
                        model = resolveFeedImageModel(cleanUrl),
                        widthPx = avatarPx,
                        heightPx = avatarPx,
                    )
                    AsyncImage(
                        model = request,
                        imageLoader = imageLoader,
                        contentDescription = displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (isLive && sizeDp >= 36) {
            Surface(
                color = liveRed,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 2.dp),
            ) {
                Text(
                    text = "LIVE",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp),
                )
            }
        }
    }
}
