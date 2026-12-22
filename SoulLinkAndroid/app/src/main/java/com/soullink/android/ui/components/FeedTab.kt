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
fun FeedTabContent(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    contentPadding: PaddingValues,
    currentUserId: String = "",
    currentUserName: String = "Bạn",
    currentUserUsername: String = "",
    currentUserAvatarUrl: String? = null,
    onOpenCommunityGroup: (GroupSummaryUiModel) -> Unit = {},
    onUserQuickMessage: ((UserSearchUiModel) -> Unit)? = null,
    onOpenQrOrLinkScanner: (() -> Unit)? = null,
    onOpenMessages: () -> Unit = {},
    onOpenFriendsTab: () -> Unit = {},
    onOpenStore: () -> Unit = {},
    onOpenCoupleTab: () -> Unit = {},
    onOpenSavedPosts: () -> Unit = {},
    onOpenUserProfile: (String) -> Unit = {},
    onInquireAttachedProduct: (FeedPostUiModel) -> Unit = {},
    onOpenMusicPlayer: () -> Unit = {},
) {
    val context = LocalContext.current
    val hardwareProfile = LocalDeviceHardwareProfile.current
    val dimens = LocalAppDimens.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    // Giữ danh sách bài viết & Story trong ViewModel để không tải lại khi chuyển tab hay thoát Home
    val posts = stateViewModel.feedPosts
    val storyBuckets = stateViewModel.storyBuckets
    var filterFriendsOnly by rememberSaveable { mutableStateOf(false) }
    var showLiveTab by rememberSaveable { mutableStateOf(false) }
    var showStartLiveDialog by rememberSaveable { mutableStateOf(false) }
    var isStartingLive by remember { mutableStateOf(false) }
    var isLoadingLiveRooms by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val rooms = withContext(Dispatchers.IO) {
            runCatching { engine.fetchActiveLiveRooms().map { it.toUiModel() } }.getOrNull()
        }
        if (rooms != null) {
            stateViewModel.activeLiveRooms = rooms.toImmutableList()
        }
    }
    val friendIds = remember(stateViewModel.cachedFriends, stateViewModel.friendsAreaList) {
        (stateViewModel.cachedFriends.asSequence() + stateViewModel.friendsAreaList.asSequence())
            .map { it.userId.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toHashSet()
    }
    var displayedPosts by remember { mutableStateOf<ImmutableList<FeedPostUiModel>>(posts) }
    LaunchedEffect(posts, filterFriendsOnly, friendIds) {
        val computed = withContext(Dispatchers.Default) {
            stateViewModel.buildHomeDisplayedPosts(
                posts = posts,
                filterFriendsOnly = filterFriendsOnly,
                friendIds = friendIds,
            )
        }
        displayedPosts = computed
    }
    var videoPosts by remember { mutableStateOf<ImmutableList<FeedPostUiModel>>(persistentListOf()) }
    LaunchedEffect(posts, filterFriendsOnly, friendIds) {
        val computed = withContext(Dispatchers.Default) {
            val clips = posts.filter { post ->
                val hasVideo = !resolvePostVideoPath(post).isNullOrBlank()
                val isClip = post.postKind.equals("clip", ignoreCase = true)
                hasVideo && isClip
            }
            if (!filterFriendsOnly) {
                clips.toImmutableList()
            } else {
                val friendClips = clips.filter { post ->
                    post.authorId.trim().lowercase() in friendIds ||
                        post.visibility.equals("FRIENDS", ignoreCase = true) ||
                        post.isMine
                }
                (if (friendClips.isNotEmpty()) friendClips else clips).toImmutableList()
            }
        }
        videoPosts = computed
    }
    var isReelsTabOpen by rememberSaveable { mutableStateOf(false) }

    var isLoadingFeed by rememberSaveable { mutableStateOf(false) }
    val draftContent = stateViewModel.feedDraftContent
    val editingMedia = stateViewModel.feedEditingMedia
    val rawPickedDraft = stateViewModel.feedRawPickedDraft
    val selectedImages = stateViewModel.feedSelectedImages
    val selectedMedia = stateViewModel.feedSelectedMedia
    val selectedFilter = stateViewModel.feedSelectedFilter
    val cachedMediaFilePath = stateViewModel.feedCachedMediaFilePath
    val selectedMediaType = stateViewModel.feedSelectedMediaType
    val cachedVideoSizeBytes = stateViewModel.feedCachedVideoSizeBytes
    val cachedVideoDurationMs = stateViewModel.feedCachedVideoDurationMs
    val isPublishing = stateViewModel.isPublishingFeedPost
    val publishButtonLabel = stateViewModel.feedPublishButtonLabel
    val publishProgress = stateViewModel.feedPublishProgress
    val statusMessage = stateViewModel.feedPublishStatusMessage
    val showStoryCreator = stateViewModel.feedShowStoryCreator
    val showInAppCamera = stateViewModel.feedShowInAppCamera
    var viewerTarget by remember { mutableStateOf<FeedImageViewerTarget?>(null) }
    var fullScreenVideoTarget by remember { mutableStateOf<FeedVideoViewerTarget?>(null) }
    var commentingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var sharingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var postPendingDelete by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var isDeletingPost by rememberSaveable { mutableStateOf(false) }
    var isSearchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isPeopleSearchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isComposerDialogOpen by rememberSaveable { mutableStateOf(false) }
    var viewingStoryBucketIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var reactingPostIds by remember { mutableStateOf(emptySet<String>()) }

    val feedListState = rememberLazyListState(
        initialFirstVisibleItemIndex = stateViewModel.feedScrollIndex,
        initialFirstVisibleItemScrollOffset = stateViewModel.feedScrollOffset,
    )
    LaunchedEffect(feedListState) {
        snapshotFlow {
            feedListState.firstVisibleItemIndex to feedListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (idx, offset) ->
                stateViewModel.updateFeedScroll(idx, offset)
            }
    }

    // Chỉ giữ tối đa 1 ExoPlayer active trên Feed tại một thời điểm;
    // stop() + release() dứt điểm khi cuộn ra khỏi viewport, chuyển video, mở overlay hoặc vào nền.
    var activeFeedExoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var activeFeedPlayerListener by remember { mutableStateOf<Player.Listener?>(null) }
    var isFeedVideoMuted by rememberSaveable { mutableStateOf(true) }
    var currentPreparedPostId by remember { mutableStateOf<String?>(null) }
    var currentPreparedVideoUrl by remember { mutableStateOf<String?>(null) }
    var pendingRestoreVideoPosition by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var isFeedVideoBuffering by remember { mutableStateOf(false) }
    var isFeedVideoFirstFrameRendered by remember { mutableStateOf(false) }
    var isFeedVideoManuallyPaused by remember { mutableStateOf(false) }
    var feedVideoErrorMessage by remember { mutableStateOf<String?>(null) }
    var feedVideoRetryNonce by remember { mutableIntStateOf(0) }
    var handledFeedRetryNonce by remember { mutableIntStateOf(0) }
    var feedSoftwareFallbackPostIds by remember { mutableStateOf(emptySet<String>()) }
    var isLifecycleActive by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    fun releaseActiveFeedExoPlayer(savePosition: Boolean) {
        val existing = activeFeedExoPlayer
        if (existing != null) {
            if (savePosition) {
                val preparedId = currentPreparedPostId
                val posMs = runCatching { existing.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                if (preparedId != null && posMs > 0L) {
                    pendingRestoreVideoPosition = preparedId to posMs
                }
            }
            activeFeedPlayerListener?.let { listener ->
                runCatching { existing.removeListener(listener) }
            }
            runCatching { existing.clearVideoSurface() }
            runCatching { existing.stop() }
            runCatching { existing.release() }
        }
        activeFeedPlayerListener = null
        activeFeedExoPlayer = null
        currentPreparedPostId = null
        currentPreparedVideoUrl = null
        isFeedVideoBuffering = false
        isFeedVideoFirstFrameRendered = false
    }

    var videoUrlsByPostId by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(posts, engine) {
        videoUrlsByPostId = withContext(Dispatchers.IO) {
            buildMap {
                for (post in posts) {
                    val path = resolvePostVideoPath(post) ?: continue
                    put(post.id, engine.resolveServerUrl(path))
                }
            }
        }
    }

    val isModalOverlayOpen = editingMedia != null ||
        showInAppCamera ||
        viewerTarget != null ||
        fullScreenVideoTarget != null ||
        isReelsTabOpen ||
        commentingPost != null ||
        isSearchSheetOpen ||
        isComposerDialogOpen ||
        showStoryCreator ||
        viewingStoryBucketIndex != null
    val isPlaybackSuppressed = !isLifecycleActive || isModalOverlayOpen

    LaunchedEffect(activeFeedExoPlayer, isFeedVideoMuted) {
        val player = activeFeedExoPlayer ?: return@LaunchedEffect
        VideoProcessor.applyVideoAudioFocus(player, isMuted = isFeedVideoMuted)
        if (!isFeedVideoMuted && (player.isPlaying || player.playWhenReady)) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
    }

    LaunchedEffect(Unit) {
        DozMediaPlaybackController.musicPlaybackStartedEvents.collect {
            val player = activeFeedExoPlayer ?: return@collect
            if (!isFeedVideoMuted && (player.isPlaying || player.playWhenReady)) {
                isFeedVideoManuallyPaused = true
                player.pause()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleActive = false
                    activeFeedExoPlayer?.pause()
                }
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleActive = false
                    releaseActiveFeedExoPlayer(savePosition = true)
                }
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleActive = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            releaseActiveFeedExoPlayer(savePosition = false)
        }
    }

    val activeVideoPostId by remember(feedListState, videoUrlsByPostId) {
        derivedStateOf {
            if (videoUrlsByPostId.isEmpty()) {
                null
            } else {
                // Theo dõi firstVisibleItemIndex & layoutInfo trong derivedStateOf để chỉ tính & phát tín hiệu
                // khi bài viết video đạt ngưỡng >= 60% hiển thị thực sự thay đổi, tránh recompose theo từng pixel cuộn
                val firstIdx = feedListState.firstVisibleItemIndex
                if (firstIdx < 0) null
                else findMostVisibleVideoPostId(
                    layoutInfo = feedListState.layoutInfo,
                    videoPostIds = videoUrlsByPostId.keys,
                )
            }
        }
    }

    val postsById = remember(displayedPosts) {
        displayedPosts.associateBy { it.id }
    }
    val postIndexById = remember(posts) {
        posts.withIndex().associate { (i, post) -> post.id to i }
    }

    // Pre-caching thông minh: Khi người dùng đang xem bài viết số i trên Feed,
    // tự động chạy coroutine tải trước 1.5MB đầu tiên (~3–4 giây đầu) của video ở bài viết i + 1 và i + 2
    // (cùng 2 bài video kế tiếp) vào Singleton SimpleCache bằng CacheWriter để phát tức thì 0ms độ trễ.
    val currentViewingPostIndex by remember(feedListState, postIndexById, activeVideoPostId) {
        derivedStateOf {
            if (postIndexById.isEmpty()) return@derivedStateOf -1
            val activeIdx = activeVideoPostId?.let { postIndexById[it] } ?: -1
            if (activeIdx >= 0) return@derivedStateOf activeIdx
            val visibleKeys = feedListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            for (k in visibleKeys) {
                val idx = postIndexById[k]
                if (idx != null) return@derivedStateOf idx
            }
            -1
        }
    }

    // Chỉ stream/tải video của bài đang hiển thị và tối đa 1 bài video kế tiếp ngay sát viewport
    // để chống ngốn RAM/băng thông cho lô 10 bài viết.
    LaunchedEffect(currentViewingPostIndex, posts, videoUrlsByPostId, currentPreparedVideoUrl) {
        val idx = currentViewingPostIndex
        if (idx < 0 || videoUrlsByPostId.isEmpty()) return@LaunchedEffect
        val immediateNextVideo = posts.getOrNull(idx + 1)?.id
            ?.let { videoUrlsByPostId[it] }
            ?.takeIf { it.isNotBlank() }
        if (immediateNextVideo != null) {
            VideoProcessor.precacheUpcomingVideos(
                context = context,
                engine = engine,
                videoUrls = listOf(immediateNextVideo),
                currentlyPlayingUrl = currentPreparedVideoUrl,
            )
        }
    }

    // Theo dõi thời gian xem bài viết chính trên Home Feed (skip < 1500ms, view >= 5000ms) và flush khi rời màn hình
    val primaryVisibleFeedPost by remember(postsById) {
        derivedStateOf {
            val layoutInfo = feedListState.layoutInfo
            val viewportStart = layoutInfo.viewportStartOffset
            val viewportEnd = layoutInfo.viewportEndOffset
            val visibleItems = layoutInfo.visibleItemsInfo
            var bestPost: FeedPostUiModel? = null
            var bestVisiblePx = 0
            for (info in visibleItems) {
                val keyStr = info.key as? String ?: continue
                val post = postsById[keyStr] ?: continue
                val top = maxOf(info.offset, viewportStart)
                val bottom = minOf(info.offset + info.size, viewportEnd)
                val visiblePx = (bottom - top).coerceAtLeast(0)
                if (visiblePx > bestVisiblePx) {
                    bestVisiblePx = visiblePx
                    bestPost = post
                }
            }
            bestPost
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stateViewModel.feedTracker.flush()
        }
    }

    DisposableEffect(primaryVisibleFeedPost?.id) {
        val trackedPost = primaryVisibleFeedPost
        val watchStartMs = SystemClock.elapsedRealtime()
        onDispose {
            if (trackedPost != null) {
                val watchDurationMs = (SystemClock.elapsedRealtime() - watchStartMs).coerceAtLeast(0L)
                stateViewModel.feedTracker.trackWatchDuration(
                    postId = trackedPost.id,
                    tags = trackedPost.tags,
                    watchDurationMs = watchDurationMs,
                )
            }
        }
    }

    // Tự động tải ngầm lô 10 bài tiếp theo ở mốc 70% (chạm tới bài thứ 7/10 hoặc còn <= 3 bài cuối)
    LaunchedEffect(
        feedListState,
        displayedPosts,
        stateViewModel.hasMoreFeedPosts,
        stateViewModel.isLoadingMoreFeed,
        stateViewModel.feedLoadMoreError,
    ) {
        if (displayedPosts.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            feedListState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val keyStr = info.key as? String ?: return@mapNotNull null
                displayedPosts.indexOfFirst { it.id == keyStr }.takeIf { it >= 0 }
            }.maxOrNull() ?: -1
        }
            .distinctUntilChanged()
            .collect { lastVisiblePostIdx ->
                if (lastVisiblePostIdx < 0) return@collect
                val preloadThreshold = (displayedPosts.size - 4).coerceAtLeast(0)
                if (lastVisiblePostIdx >= preloadThreshold &&
                    stateViewModel.hasMoreFeedPosts &&
                    !stateViewModel.isLoadingMoreFeed &&
                    stateViewModel.feedLoadMoreError == null
                ) {
                    stateViewModel.loadMoreHomeFeed(
                        mode = stateViewModel.homeFeedMode,
                        lat = stateViewModel.homeLocationCoords?.first,
                        lng = stateViewModel.homeLocationCoords?.second,
                        province = stateViewModel.homeLocationAreaLabel
                            ?: stateViewModel.myLocationState.cityDistrict.takeIf { it.isNotBlank() },
                    )
                }
            }
    }

    LaunchedEffect(activeVideoPostId, videoUrlsByPostId, isPlaybackSuppressed, feedVideoRetryNonce) {
        val targetId = activeVideoPostId
        val targetUrl = targetId?.let { videoUrlsByPostId[it] }

        if (targetId == null || targetUrl.isNullOrBlank()) {
            isFeedVideoManuallyPaused = false
            feedVideoErrorMessage = null
            releaseActiveFeedExoPlayer(savePosition = false)
            return@LaunchedEffect
        }

        if (isPlaybackSuppressed) {
            releaseActiveFeedExoPlayer(savePosition = fullScreenVideoTarget == null)
            return@LaunchedEffect
        }

        val isRetryRequested = handledFeedRetryNonce != feedVideoRetryNonce
        val needsNewPlayer = activeFeedExoPlayer == null ||
            currentPreparedPostId != targetId ||
            currentPreparedVideoUrl != targetUrl ||
            isRetryRequested

        if (needsNewPlayer) {
            handledFeedRetryNonce = feedVideoRetryNonce
            // Giải phóng dứt điểm player cũ trước khi chờ debounce hoặc tạo player mới
            releaseActiveFeedExoPlayer(savePosition = false)
            if (!isRetryRequested) {
                // Debounce ngắn 80ms khi lướt nhanh qua các video để tránh mở HTTP Range request & codec thừa
                delay(80L)
            }
            val restorePosMs = pendingRestoreVideoPosition?.takeIf { it.first == targetId }?.second ?: 0L
            if (pendingRestoreVideoPosition?.first == targetId) {
                pendingRestoreVideoPosition = null
            }

            isFeedVideoManuallyPaused = false
            feedVideoErrorMessage = null
            isFeedVideoFirstFrameRendered = false
            isFeedVideoBuffering = true

            val preferSoftware = targetId in feedSoftwareFallbackPostIds
            val player = VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                useFeedDiskCache = true,
                preferSoftwareDecoders = preferSoftware,
            ).apply {
                VideoProcessor.applyVideoAudioFocus(this, isMuted = isFeedVideoMuted)
                repeatMode = Player.REPEAT_MODE_ONE
            }

            var audioFallbackAttempted = false
            var signedUrlRetryCount = 0
            var activeSignedUrl: String = targetUrl
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (activeFeedExoPlayer !== player) return
                    isFeedVideoBuffering = playbackState == Player.STATE_BUFFERING
                }

                override fun onRenderedFirstFrame() {
                    if (activeFeedExoPlayer !== player) return
                    isFeedVideoFirstFrameRendered = true
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (activeFeedExoPlayer !== player) return
                    if (!audioFallbackAttempted && VideoProcessor.isAudioDecodingError(error)) {
                        audioFallbackAttempted = true
                        if (
                            VideoProcessor.tryDisableAudioTrackAndReprepare(
                                player = player,
                                logTag = "SoulLinkFeedVideo",
                                sourceLabel = targetUrl,
                                error = error,
                            )
                        ) {
                            feedVideoErrorMessage = null
                            isFeedVideoBuffering = true
                            if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Video_Player") {
                                stateViewModel.feedDiagnosticError = null
                            }
                            return
                        }
                    }
                    if (!preferSoftware && VideoProcessor.isVideoDecodingError(error)) {
                        Log.w(
                            "SoulLinkFeedVideo",
                            "Hardware video decoder failed (${error.errorCodeName}) on Feed [${targetUrl.substringBefore('?')}]; falling back to standard Android software decoder",
                            error,
                        )
                        val resumePos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                        if (resumePos > 0L) {
                            pendingRestoreVideoPosition = targetId to resumePos
                        }
                        feedSoftwareFallbackPostIds = feedSoftwareFallbackPostIds + targetId
                        feedVideoErrorMessage = null
                        if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Video_Player") {
                            stateViewModel.feedDiagnosticError = null
                        }
                        feedVideoRetryNonce += 1
                        return
                    }
                    if (MediaSignedUrlRefresher.isHttp403Error(error) &&
                        signedUrlRetryCount < MediaSignedUrlRefresher.MAX_SIGNED_URL_RETRIES
                    ) {
                        signedUrlRetryCount += 1
                        feedVideoErrorMessage = null
                        isFeedVideoBuffering = true
                        MediaSignedUrlRefresher.retryPlaybackWithRefreshedSignedUrl(
                            context = context,
                            engine = engine,
                            player = player,
                            currentUrl = activeSignedUrl,
                            isStillActive = { activeFeedExoPlayer === player },
                            onRefreshed = { newUrl -> activeSignedUrl = newUrl },
                            onFailed = {
                                isFeedVideoBuffering = false
                                feedVideoErrorMessage = "Liên kết video đã hết hạn. Bấm để thử lại."
                            },
                        )
                        return
                    }
                    if (VideoProcessor.isVideoNotFoundError(error)) {
                        Log.w(
                            "SoulLinkFeedVideo",
                            "Video trên Feed trả về 404/410 [$targetUrl]: ${error.message}",
                        )
                        isFeedVideoBuffering = false
                        feedVideoErrorMessage = "Video này không còn tồn tại hoặc đã bị xóa"
                        if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Video_Player") {
                            stateViewModel.feedDiagnosticError = null
                        }
                        return
                    }
                    Log.e(
                        "SoulLinkFeedVideo",
                        "Lỗi phát video trên Feed (mã=${error.errorCodeName}): ${error.message}",
                        error,
                    )
                    isFeedVideoBuffering = false
                    feedVideoErrorMessage = "Không thể phát video (${error.errorCodeName}). Bấm để thử lại."
                    stateViewModel.feedDiagnosticError = diagnosticError(
                        featureName = "Feed_Video_Player",
                        reason = "Media3 PlaybackException (${error.errorCodeName})",
                        endpointOrSource = targetUrl,
                        rawDetail = error.cause?.message ?: error.message,
                    )
                }
            }

            player.addListener(listener)
            activeFeedPlayerListener = listener
            activeFeedExoPlayer = player
            currentPreparedPostId = targetId
            currentPreparedVideoUrl = targetUrl

            player.setMediaItem(MediaItem.fromUri(targetUrl))
            if (restorePosMs > 0L) {
                player.seekTo(restorePosMs)
            }
            if (!isFeedVideoMuted) {
                DozMediaPlaybackController.pauseIfPlaying()
            }
            player.prepare()
            player.playWhenReady = true
        } else if (!isFeedVideoManuallyPaused && feedVideoErrorMessage == null) {
            val existing = activeFeedExoPlayer ?: return@LaunchedEffect
            val restorePosMs = pendingRestoreVideoPosition?.takeIf { it.first == targetId }?.second
            if (restorePosMs != null) {
                pendingRestoreVideoPosition = null
                existing.seekTo(restorePosMs)
            }
            VideoProcessor.applyVideoAudioFocus(existing, isMuted = isFeedVideoMuted)
            if (!isFeedVideoMuted) {
                DozMediaPlaybackController.pauseIfPlaying()
            }
            existing.playWhenReady = true
            existing.play()
        }
    }

    val activeFeedMode = stateViewModel.homeFeedMode
    var hasLocationPermission by remember {
        mutableStateOf(LocationTracker.hasAnyLocationPermission(context))
    }
    var showLocationPermissionBanner by remember { mutableStateOf(false) }
    var showLocationPermissionDialog by remember { mutableStateOf(false) }
    var isLocationPermanentlyDenied by remember { mutableStateOf(false) }
    var isSyncingLocationForNearby by remember { mutableStateOf(false) }

    suspend fun syncCoordinatesForNearby() {
        val granted = LocationTracker.hasAnyLocationPermission(context)
        hasLocationPermission = granted
        if (!granted) {
            showLocationPermissionBanner = true
            return
        }
        showLocationPermissionBanner = false
        isSyncingLocationForNearby = true
        val coords = LocationTracker.resolveCurrentCoordinates(context)
        if (coords != null) {
            stateViewModel.homeLocationCoords = coords.latitude to coords.longitude
            stateViewModel.homeLocationAreaLabel = coords.areaName
            if (stateViewModel.myLocationState.isSharingEnabled) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        val updated = engine.updateMyLocation(
                            lat = coords.latitude,
                            lng = coords.longitude,
                            cityDistrict = coords.areaName,
                            isSharing = true,
                        )
                        withContext(Dispatchers.Main) {
                            stateViewModel.myLocationState = updated.toUiModel()
                        }
                    }
                }
            }
        }
        isSyncingLocationForNearby = false
    }

    suspend fun refreshStories() {
        val storiesRes = stateViewModel.refreshStoryBuckets(
            mode = stateViewModel.homeFeedMode,
            lat = stateViewModel.homeLocationCoords?.first,
            lng = stateViewModel.homeLocationCoords?.second,
            province = stateViewModel.homeLocationAreaLabel
                ?: stateViewModel.myLocationState.cityDistrict.takeIf { it.isNotBlank() },
        )
        storiesRes.onSuccess {
            if (stateViewModel.feedDiagnosticError?.featureName == "Stories") {
                stateViewModel.feedDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.feedDiagnosticError = err.toDiagnosticError(
                featureName = "Stories",
                endpointOrSource = "$baseUrl/api/v1/stories/feed",
            )
        }
    }

    suspend fun refreshNotifications() {
        val snapRes = withContext(Dispatchers.IO) {
            runCatching {
                val snap = engine.fetchNotifications()
                val list = snap.notifications
                    .filter { isAllowedNotificationType(it.notificationType) }
                    .map { it.toUiModel() }
                    .toImmutableList()
                Triple(
                    list,
                    snap.unreadNotificationsCount.toInt().coerceAtLeast(0),
                    snap.unreadMessagesCount.toInt().coerceAtLeast(0),
                )
            }
        }
        snapRes.onSuccess { mapped ->
            stateViewModel.notifications = mapped.first
            stateViewModel.unreadNotificationsCount = mapped.second
            stateViewModel.unreadMessagesCount = mapped.third
            stateViewModel.notificationsDiagnosticError = null
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.notificationsDiagnosticError = err.toDiagnosticError(
                featureName = "Notifications",
                endpointOrSource = "$baseUrl/api/v1/notifications",
            )
        }
    }

    suspend fun refreshFeed() {
        isLoadingFeed = true
        if (stateViewModel.feedPosts.isEmpty() && stateViewModel.homeFeedMode == HomeFeedMode.RECOMMENDED) {
            val cachedFeed = withContext(Dispatchers.IO) {
                runCatching { engine.getCachedFeedPosts("FEED").map { it.toUiModel() }.toImmutableList() }.getOrNull()
            }
            if (!cachedFeed.isNullOrEmpty()) {
                stateViewModel.feedPosts = cachedFeed
            }
        }
        if (stateViewModel.homeFeedMode == HomeFeedMode.NEARBY) {
            syncCoordinatesForNearby()
        }
        val fetched = stateViewModel.refreshHomeFeed(
            mode = stateViewModel.homeFeedMode,
            lat = stateViewModel.homeLocationCoords?.first,
            lng = stateViewModel.homeLocationCoords?.second,
            province = stateViewModel.homeLocationAreaLabel
                ?: stateViewModel.myLocationState.cityDistrict.takeIf { it.isNotBlank() },
        )
        fetched.onSuccess {
            if (stateViewModel.feedDiagnosticError?.featureName == "Feed_List") {
                stateViewModel.feedDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.feedDiagnosticError = err.toDiagnosticError(
                featureName = "Feed_List",
                endpointOrSource = "$baseUrl/api/v1/feed",
            )
        }
        refreshStories()
        refreshNotifications()
        isLoadingFeed = false
    }

    fun openLocationPermissionPrompt() {
        isLocationPermanentlyDenied = LocationTracker.isLocationPermissionPermanentlyDenied(context)
        showLocationPermissionDialog = true
    }

    fun switchHomeFeedMode(targetMode: HomeFeedMode) {
        if (stateViewModel.homeFeedMode == targetMode) return
        haptics.onSegmentTick()
        stateViewModel.homeFeedMode = targetMode
        if (targetMode != HomeFeedMode.NEARBY) {
            showLocationPermissionBanner = false
            showLocationPermissionDialog = false
        } else if (!LocationTracker.hasAnyLocationPermission(context)) {
            openLocationPermissionPrompt()
        }
        scope.launch {
            refreshFeed()
        }
    }

    val homeLocationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it }
        hasLocationPermission = granted
        if (granted) {
            haptics.onPinUnlockSuccess()
            showLocationPermissionBanner = false
            showLocationPermissionDialog = false
            scope.launch {
                refreshFeed()
            }
        } else {
            haptics.onPinUnlockError()
            showLocationPermissionBanner = true
            if (LocationTracker.isLocationPermissionPermanentlyDenied(context)) {
                isLocationPermanentlyDenied = true
                showLocationPermissionDialog = true
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = LocationTracker.hasAnyLocationPermission(context)
                if (nowGranted && !hasLocationPermission) {
                    hasLocationPermission = true
                    showLocationPermissionBanner = false
                    showLocationPermissionDialog = false
                    if (stateViewModel.homeFeedMode == HomeFeedMode.NEARBY) {
                        scope.launch { refreshFeed() }
                    }
                } else {
                    hasLocationPermission = nowGranted
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(engine) {
        if (!stateViewModel.hasLoadedFeedOnce) {
            refreshFeed()
        }
    }

    LaunchedEffect(stateViewModel.homeReselectTrigger) {
        if (stateViewModel.homeReselectTrigger > 0) {
            feedListState.animateScrollToItem(0)
            refreshFeed()
        }
    }

    fun handleFeedImageSelected(uri: Uri) {
        haptics.onSegmentTick()
        stateViewModel.selectFeedImage(uri)
    }

    fun handleFeedVideoSelected(uri: Uri) {
        haptics.onSegmentTick()
        stateViewModel.selectFeedVideo(
            uri = uri,
            onInspectFailureHaptic = { haptics.onPinUnlockError() },
        )
    }

    // Tách riêng 2 launcher độc lập cho Ảnh và Video -> mở ngay MediaEditorOverlay để chỉnh sửa trước khi đăng bài
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            stateViewModel.updateFeedDraftPostKind("post")
            stateViewModel.addFeedImages(uris)
            isComposerDialogOpen = true
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            if (isComposerDialogOpen || stateViewModel.feedSelectedImages.isNotEmpty()) {
                stateViewModel.updateFeedDraftPostKind("post")
            }
            handleFeedVideoSelected(uri)
        }
    }

    fun publishPost() {
        val effectivePostKind = if (stateViewModel.feedSelectedImages.isNotEmpty()) {
            "post"
        } else {
            stateViewModel.feedDraftPostKind
        }
        stateViewModel.publishFeedPost(
            postKind = effectivePostKind,
            visibility = stateViewModel.feedDraftVisibility,
            onSyncLocationForNearby = { syncCoordinatesForNearby() },
            onCompletedHaptic = { haptics.onPinUnlockSuccess() },
            onFailedHaptic = { haptics.onPinUnlockError() },
        )
    }

    var wasPublishingPost by remember { mutableStateOf(false) }
    LaunchedEffect(isPublishing, draftContent, selectedMedia) {
        if (wasPublishingPost && !isPublishing && draftContent.isBlank() && selectedMedia == null) {
            isComposerDialogOpen = false
        }
        wasPublishingPost = isPublishing
    }

    fun buildOptimisticReactionsMap(
        currentMap: Map<String, Long>,
        prevReaction: String?,
        nextReaction: String?,
    ): Map<String, Long> {
        val next = currentMap.toMutableMap()
        if (!prevReaction.isNullOrBlank()) {
            val prevKey = FeedReaction.fromKey(prevReaction)?.key ?: prevReaction.lowercase()
            val cur = next[prevKey] ?: 0L
            if (cur <= 1L) next.remove(prevKey) else next[prevKey] = cur - 1L
        }
        if (!nextReaction.isNullOrBlank()) {
            val nextKey = FeedReaction.fromKey(nextReaction)?.key ?: nextReaction.lowercase()
            next[nextKey] = (next[nextKey] ?: 0L) + 1L
        }
        return next
    }

    fun toggleFeedPostLike(post: FeedPostUiModel) {
        if (post.id in reactingPostIds) return
        reactingPostIds = reactingPostIds + post.id

        val prevLiked = post.isLiked
        val prevLikesCount = post.likesCount
        val prevUserReaction = post.userReaction
        val prevReactionsCount = post.reactionsCount

        val nextLiked = !prevLiked
        val nextCount = if (prevLiked) (prevLikesCount - 1).coerceAtLeast(0L) else prevLikesCount + 1
        val nextUserReaction = if (nextLiked) "heart" else null
        val nextReactionsCount = buildOptimisticReactionsMap(
            currentMap = prevReactionsCount,
            prevReaction = if (prevLiked) (prevUserReaction ?: "heart") else null,
            nextReaction = nextUserReaction,
        )

        haptics.onHeartReaction(nextLiked)
        if (nextLiked) {
            stateViewModel.feedTracker.trackAction(post.id, post.tags, "like")
        }
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextReactionsCount,
        )
        scope.launch {
            try {
                val reactionArg = if (prevLiked) null else "heart"
                stateViewModel.reactToPost(post, reactionArg)
                    .onSuccess {
                        if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Like") {
                            stateViewModel.feedDiagnosticError = null
                        }
                    }
                    .onFailure { err ->
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.applyPostLikeState(
                            post = post,
                            nextLiked = prevLiked,
                            nextLikesCount = prevLikesCount,
                            nextUserReaction = prevUserReaction,
                            nextReactionsCount = prevReactionsCount,
                        )
                        stateViewModel.feedDiagnosticError = err.toDiagnosticError(
                            featureName = "Feed_Like",
                            endpointOrSource = "$baseUrl/api/v1/posts/${post.id}/react",
                        )
                    }
            } finally {
                reactingPostIds = reactingPostIds - post.id
            }
        }
    }

    fun selectFeedPostReaction(post: FeedPostUiModel, reaction: FeedReaction) {
        if (post.id in reactingPostIds) return
        reactingPostIds = reactingPostIds + post.id

        val prevLiked = post.isLiked
        val prevLikesCount = post.likesCount
        val prevUserReaction = post.userReaction
        val prevReactionsCount = post.reactionsCount

        val isSameReaction = prevLiked && (FeedReaction.fromKey(prevUserReaction) == reaction)
        val nextLiked = !isSameReaction
        val nextCount = when {
            isSameReaction -> (prevLikesCount - 1).coerceAtLeast(0L)
            prevLiked -> prevLikesCount
            else -> prevLikesCount + 1
        }
        val nextUserReaction = if (isSameReaction) null else reaction.key
        val nextReactionsCount = buildOptimisticReactionsMap(
            currentMap = prevReactionsCount,
            prevReaction = if (prevLiked) (prevUserReaction ?: "heart") else null,
            nextReaction = nextUserReaction,
        )

        haptics.onHeartReaction(nextLiked)
        if (nextLiked) {
            stateViewModel.feedTracker.trackAction(post.id, post.tags, "like")
        }
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextReactionsCount,
        )
        scope.launch {
            try {
                stateViewModel.reactToPost(post, nextUserReaction)
                    .onSuccess {
                        if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Like") {
                            stateViewModel.feedDiagnosticError = null
                        }
                    }
                    .onFailure { err ->
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.applyPostLikeState(
                            post = post,
                            nextLiked = prevLiked,
                            nextLikesCount = prevLikesCount,
                            nextUserReaction = prevUserReaction,
                            nextReactionsCount = prevReactionsCount,
                        )
                        stateViewModel.feedDiagnosticError = err.toDiagnosticError(
                            featureName = "Feed_Like",
                            endpointOrSource = "$baseUrl/api/v1/posts/${post.id}/react",
                        )
                    }
            } finally {
                reactingPostIds = reactingPostIds - post.id
            }
        }
    }

    fun toggleFeedPostBookmark(post: FeedPostUiModel) {
        val prevBookmarked = post.isBookmarked
        val nextBookmarked = !prevBookmarked
        haptics.onSegmentTick()
        stateViewModel.applyPostBookmarkState(post, nextBookmarked)
        scope.launch(Dispatchers.IO) {
            runCatching { engine.togglePostBookmark(post.id) }
                .onSuccess { authoritative ->
                    withContext(Dispatchers.Main) {
                        stateViewModel.applyPostBookmarkState(post, authoritative)
                        if (stateViewModel.feedDiagnosticError?.featureName == "Feed_Bookmark") {
                            stateViewModel.feedDiagnosticError = null
                        }
                    }
                }
                .onFailure { err ->
                    val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                    withContext(Dispatchers.Main) {
                        stateViewModel.applyPostBookmarkState(post, prevBookmarked)
                        stateViewModel.feedDiagnosticError = err.toDiagnosticError(
                            featureName = "Feed_Bookmark",
                            endpointOrSource = "$baseUrl/api/v1/feed/posts/${post.id}/bookmark",
                        )
                    }
                }
        }
    }

    suspend fun deletePost(targetPost: FeedPostUiModel): Result<Unit> {
        if (isDeletingPost) return Result.failure(IllegalStateException("Đang xóa bài viết"))
        isDeletingPost = true
        val res = stateViewModel.deleteFeedPost(targetPost, featureName = "Feed_Delete")
        isDeletingPost = false
        res.onSuccess {
            haptics.onPinUnlockSuccess()
            if (currentPreparedPostId == targetPost.id) {
                releaseActiveFeedExoPlayer(savePosition = false)
            }
            if (pendingRestoreVideoPosition?.first == targetPost.id) {
                pendingRestoreVideoPosition = null
            }
            postPendingDelete = null
            stateViewModel.feedPublishStatusMessage = "Đã xóa bài viết"
        }.onFailure {
            haptics.onPinUnlockError()
            postPendingDelete = null
        }
        return res
    }

    val globalUploadState by stateViewModel.globalUploadState.collectAsState()

    val storyUploadProgress: Float? = when (val st = globalUploadState) {
        is GlobalVideoUploadState.Compressing ->
            if (st.kind == BackgroundMediaJobKind.STORY) st.progressPercent.coerceIn(0, 100) / 100f else null
        is GlobalVideoUploadState.Uploading ->
            if (st.kind == BackgroundMediaJobKind.STORY) st.progressPercent.coerceIn(0, 100) / 100f else null
        else -> null
    }
    val storyUploadStatusLabel: String? = when (val st = globalUploadState) {
        is GlobalVideoUploadState.Compressing ->
            if (st.kind == BackgroundMediaJobKind.STORY) "Đang nén Story (${st.progressPercent}%)..." else null
        is GlobalVideoUploadState.Uploading ->
            if (st.kind == BackgroundMediaJobKind.STORY) "Đang tải Story lên (${st.progressPercent}%)..." else null
        else -> null
    }

    val postUploadProgress: Float? = when (val st = globalUploadState) {
        is GlobalVideoUploadState.Compressing ->
            if (st.kind == BackgroundMediaJobKind.FEED_POST) st.progressPercent.coerceIn(0, 100) / 100f else null
        is GlobalVideoUploadState.Uploading ->
            if (st.kind == BackgroundMediaJobKind.FEED_POST) st.progressPercent.coerceIn(0, 100) / 100f else null
        else -> null
    }
    val isPostUploadingOrPublishing = isPublishing || postUploadProgress != null

    LaunchedEffect(globalUploadState) {
        val current = globalUploadState
        if (current is GlobalVideoUploadState.Success) {
            when (current.kind) {
                BackgroundMediaJobKind.FEED_POST -> {
                    current.createdFeedPost?.let { post ->
                        stateViewModel.applyBackgroundFeedPostSuccess(post)
                    }
                    haptics.onPinUnlockSuccess()
                    refreshFeed()
                }
                BackgroundMediaJobKind.STORY -> {
                    stateViewModel.hasLoadedArchiveOnce = false
                    haptics.onPinUnlockSuccess()
                    refreshStories()
                }
                BackgroundMediaJobKind.GROUP_POST -> Unit
            }
        }
    }

    val failedUploadState = globalUploadState as? GlobalVideoUploadState.Failed
    if (failedUploadState != null) {
        SystemErrorPopupDialog(
            title = "Không thể đăng ${failedUploadState.kind.label}",
            message = failedUploadState.errorMsg.ifBlank { "Quá trình tải lên bị gián đoạn. Vui lòng thử lại." },
            technicalDetail = "taskId=${failedUploadState.taskId}\nkind=${failedUploadState.kind.name}\nerror=${failedUploadState.errorMsg}",
            onDismiss = {
                haptics.onSegmentTick()
                MediaTaskCoordinator.cancelOrDismissGlobalUpload(context)
            },
            onRetry = if (failedUploadState.canRetry) {
                {
                    haptics.onSegmentTick()
                    MediaTaskCoordinator.retryFailedBackgroundJob(context)
                }
            } else {
                null
            },
        )
    }

    var friendsManageSheetTab by remember { mutableStateOf<FriendsManageTab?>(null) }

    val feedMotionState = rememberLiquidGlassMotionState()
    val feedScrollConnection = rememberLiquidGlassScrollConnection(feedMotionState, scope)
    val isDarkFeedTheme = LocalLiquidGlassDarkTheme.current
    val feedBgColor = if (isDarkFeedTheme) OledBg else Color(0xFFF2F2F7)
    val feedTextColor = if (isDarkFeedTheme) Color(0xFFFFFFFF) else Color(0xFF111827)
    val feedUnselectedTabColor = if (isDarkFeedTheme) IosLabelSecondary else Color(0xFF6B7280)
    val feedDividerColor = if (isDarkFeedTheme) IosDividerColor else Color(0xFFE5E5EA)
    val isFeedScrolled by remember {
        derivedStateOf {
            feedListState.firstVisibleItemIndex > 0 || feedListState.firstVisibleItemScrollOffset > 12
        }
    }
    val feedHeaderBgColor by animateColorAsState(
        targetValue = when {
            isFeedScrolled && isDarkFeedTheme -> IosGlassDarkFill
            isFeedScrolled && !isDarkFeedTheme -> IosGlassLightFill
            else -> feedBgColor
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "feedHeaderGlassBg",
    )
    val feedHeaderBorderColor by animateColorAsState(
        targetValue = when {
            isFeedScrolled && isDarkFeedTheme -> IosGlassDarkBorder
            isFeedScrolled && !isDarkFeedTheme -> IosGlassLightBorder
            else -> feedDividerColor
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "feedHeaderGlassBorder",
    )

    val feedDrawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    BackHandler(enabled = feedDrawerState.isOpen) {
        scope.launch { feedDrawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = feedDrawerState,
        gesturesEnabled = feedDrawerState.isOpen,
        scrimColor = Color.Black.copy(alpha = 0.68f),
        drawerContent = {
            FeedHomeNavigationDrawerSheet(
                activeFeedMode = activeFeedMode,
                filterFriendsOnly = filterFriendsOnly,
                bottomInsetPadding = contentPadding.calculateBottomPadding(),
                onOpenMusicPlayer = {
                    scope.launch { feedDrawerState.close() }
                    onOpenMusicPlayer()
                },
                onSelectFeedFilter = { targetFilter ->
                    when (targetFilter) {
                        FeedDrawerFilter.RECOMMENDED -> {
                            filterFriendsOnly = false
                            switchHomeFeedMode(HomeFeedMode.RECOMMENDED)
                        }
                        FeedDrawerFilter.NEARBY -> {
                            filterFriendsOnly = false
                            switchHomeFeedMode(HomeFeedMode.NEARBY)
                        }
                        FeedDrawerFilter.FRIENDS -> {
                            haptics.onSegmentTick()
                            filterFriendsOnly = true
                        }
                    }
                    scope.launch {
                        feedDrawerState.close()
                        feedListState.animateScrollToItem(0)
                    }
                },
                onOpenSavedPosts = {
                    scope.launch { feedDrawerState.close() }
                    onOpenSavedPosts()
                },
                onOpenNearbyFriends = {
                    scope.launch { feedDrawerState.close() }
                    onOpenFriendsTab()
                },
                onOpenStore = {
                    scope.launch {
                        feedDrawerState.close()
                        onOpenStore()
                    }
                },
                onOpenCoupleSubScreen = {
                    scope.launch {
                        feedDrawerState.close()
                        delay(40)
                        onOpenCoupleTab()
                    }
                },
                onClearCoilImageCache = {
                    scope.launch {
                        feedDrawerState.close()
                        runCatching { feedImageLoader.memoryCache?.clear() }
                        runCatching { imageLoader.memoryCache?.clear() }
                        SoulLinkCacheManager.trimSharedMemoryCache(fractionKeep = null)
                        withContext(Dispatchers.IO) {
                            runCatching { feedImageLoader.diskCache?.clear() }
                            runCatching { imageLoader.diskCache?.clear() }
                        }
                        android.widget.Toast.makeText(
                            context,
                            "Đã dọn bộ nhớ đệm ảnh tạm Coil",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        },
    ) {
    val layoutDirection = LocalLayoutDirection.current
    val feedListContentPadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDirection),
        end = contentPadding.calculateEndPadding(layoutDirection),
        top = 0.dp,
        bottom = contentPadding.calculateBottomPadding(),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(feedBgColor),
    ) {
        // Compact iOS OLED header that smoothly transitions to frosted glass when scrolled
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(feedHeaderBgColor)
                .statusBarsPadding()
                .padding(top = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FeedMenuHeaderButton(
                            onClick = {
                                haptics.onSegmentTick()
                                scope.launch { feedDrawerState.open() }
                            },
                        )
                        Text(
                            text = remember {
                                buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = Color(0xFFA78BFA),
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                    ) {
                                        append("Me")
                                    }
                                    withStyle(
                                        SpanStyle(
                                            color = Color(0xFFFF5FA2),
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                    ) {
                                        append("yin")
                                    }
                                }
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(
                                letterSpacing = (-0.6).sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isLoadingFeed) {
                            DoffZuckRefreshIndicator(
                                size = 22.dp,
                            )
                        }
                    }
                    if (isPostUploadingOrPublishing) {
                        if (postUploadProgress != null) {
                            val animatedPostProgress by animateFloatAsState(
                                targetValue = postUploadProgress.coerceIn(0f, 1f),
                                label = "feedPostUploadProgress",
                            )
                            LinearProgressIndicator(
                                progress = { animatedPostProgress },
                                modifier = Modifier
                                    .width(110.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .width(110.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickActionsHeaderButton(
                        onOpenTextComposer = {
                            haptics.onSegmentTick()
                            stateViewModel.updateFeedDraftPostKind("post")
                            isComposerDialogOpen = true
                        },
                        onPickPostImage = {
                            haptics.onSegmentTick()
                            stateViewModel.updateFeedDraftPostKind("post")
                            imagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onPickPostVideo = {
                            haptics.onSegmentTick()
                            stateViewModel.updateFeedDraftPostKind("clip")
                            videoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        onOpenPostCamera = {
                            haptics.onSegmentTick()
                            stateViewModel.updateFeedShowInAppCamera(true)
                        },
                    )
                    SearchHeaderButton(
                        onClick = {
                            haptics.onSegmentTick()
                            isSearchSheetOpen = true
                        },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                val tabs = listOf(
                    Triple("Đề xuất", !showLiveTab && activeFeedMode == HomeFeedMode.RECOMMENDED && !filterFriendsOnly) {
                        showLiveTab = false
                        filterFriendsOnly = false
                        switchHomeFeedMode(HomeFeedMode.RECOMMENDED)
                    },
                    Triple("Khu vực", !showLiveTab && activeFeedMode == HomeFeedMode.NEARBY && !filterFriendsOnly) {
                        showLiveTab = false
                        filterFriendsOnly = false
                        switchHomeFeedMode(HomeFeedMode.NEARBY)
                    },
                    Triple("Bạn bè", !showLiveTab && filterFriendsOnly) {
                        haptics.onSegmentTick()
                        showLiveTab = false
                        filterFriendsOnly = true
                    },
                    Triple("Live", showLiveTab) {
                        haptics.onSegmentTick()
                        showLiveTab = true
                        scope.launch {
                            isLoadingLiveRooms = true
                            val rooms = withContext(Dispatchers.IO) {
                                runCatching { engine.fetchActiveLiveRooms().map { it.toUiModel() } }.getOrNull()
                            }
                            if (rooms != null) {
                                stateViewModel.activeLiveRooms = rooms.filter { it.isActive }.toImmutableList()
                            }
                            isLoadingLiveRooms = false
                        }
                    },
                )
                val hasActiveLive = stateViewModel.activeLiveRooms.any { it.isActive }
                tabs.forEach { (label, selected, onClick) ->
                    Column(
                        modifier = Modifier
                            .iosPress(scaleDown = IosPressScale.BUTTON) { onClick() }
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = label,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) feedTextColor else feedUnselectedTabColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (label == "Live" && hasActiveLive) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF3B30)),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) feedTextColor else Color.Transparent),
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (activeFeedMode == HomeFeedMode.NEARBY && !filterFriendsOnly) {
                    val areaText = stateViewModel.homeLocationAreaLabel
                        ?: stateViewModel.myLocationState.cityDistrict.takeIf { it.isNotBlank() }
                    if (isSyncingLocationForNearby) {
                        DoffZuckRefreshIndicator(
                            size = 18.dp,
                        )
                    } else if (!areaText.isNullOrBlank()) {
                        Text(
                            text = areaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = feedHeaderBorderColor,
            )
        }

        LazyColumn(
            state = feedListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(feedBgColor)
                .liquidGlassScrollMotion(feedScrollConnection),
            contentPadding = feedListContentPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (filterFriendsOnly || (activeFeedMode == HomeFeedMode.NEARBY && showLocationPermissionBanner && !hasLocationPermission)) {
            item(key = "feed_sub_header_banners", contentType = "sub_header_banners") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                ) {

                if (filterFriendsOnly) {
                    val incomingRequestsCount = stateViewModel.incomingFriendRequests.size
                    val friendsCount = stateViewModel.cachedFriends.size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 46.dp)
                                .iosPress(scaleDown = IosPressScale.BUTTON) {
                                    haptics.onSegmentTick()
                                    friendsManageSheetTab = FriendsManageTab.REQUESTS
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                tint = feedTextColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Lời mời",
                                style = MaterialTheme.typography.labelLarge,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = feedTextColor,
                            )
                            if (incomingRequestsCount > 0) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFE53935))
                                        .padding(horizontal = 5.dp),
                                ) {
                                    Text(
                                        text = if (incomingRequestsCount > 99) "99+" else incomingRequestsCount.toString(),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 46.dp)
                                .iosPress(scaleDown = IosPressScale.BUTTON) {
                                    haptics.onSegmentTick()
                                    friendsManageSheetTab = FriendsManageTab.FRIENDS
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Group,
                                contentDescription = null,
                                tint = feedTextColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Bạn bè ($friendsCount)",
                                style = MaterialTheme.typography.labelLarge,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = feedTextColor,
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 46.dp)
                                .iosPress(scaleDown = IosPressScale.BUTTON) {
                                    haptics.onSegmentTick()
                                    friendsManageSheetTab = FriendsManageTab.DISCOVER
                                }
                                .padding(vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = feedUnselectedTabColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Tìm bạn",
                                style = MaterialTheme.typography.labelLarge,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = feedUnselectedTabColor,
                            )
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = feedDividerColor,
                    )
                }

                AnimatedVisibility(visible = activeFeedMode == HomeFeedMode.NEARBY && showLocationPermissionBanner && !hasLocationPermission) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Cấp quyền vị trí để xem bài đăng và Story gần bạn hơn.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    openLocationPermissionPrompt()
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (LocationTracker.isLocationPermissionPermanentlyDenied(context)) {
                                        "Mở Cài đặt"
                                    } else {
                                        "Cấp quyền"
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        if (showLiveTab) {
            item(key = "feed_live_tab", contentType = "live_tab") {
                FeedLiveRoomsTabSection(
                    rooms = stateViewModel.activeLiveRooms.filter { it.isActive },
                    isLoading = isLoadingLiveRooms,
                    imageLoader = imageLoader,
                    onRefresh = {
                        scope.launch {
                            isLoadingLiveRooms = true
                            val rooms = withContext(Dispatchers.IO) {
                                runCatching { engine.fetchActiveLiveRooms().map { it.toUiModel() } }.getOrNull()
                            }
                            if (rooms != null) {
                                stateViewModel.activeLiveRooms = rooms.filter { it.isActive }.toImmutableList()
                            }
                            isLoadingLiveRooms = false
                        }
                    },
                    onStartLiveClick = { showStartLiveDialog = true },
                    onJoinRoom = { room ->
                        stateViewModel.liveChatMessages = persistentListOf()
                        stateViewModel.liveHeartBurstCount = 0
                        stateViewModel.activeLiveRoom = room
                    },
                )
            }
        } else {
        item(key = "feed_stories", contentType = "stories") {
            Spacer(modifier = Modifier.height(10.dp))
            StoryHorizontalStrip(
                buckets = storyBuckets,
                myDisplayName = currentUserName,
                myAvatarUrl = currentUserAvatarUrl,
                imageLoader = imageLoader,
                motionState = feedMotionState,
                onCreateStoryClick = {
                    if (stateViewModel.homeLocationCoords == null &&
                        LocationTracker.hasAnyLocationPermission(context) &&
                        stateViewModel.myLocationState.isSharingEnabled
                    ) {
                        scope.launch { runCatching { syncCoordinatesForNearby() } }
                    }
                    stateViewModel.updateFeedShowStoryCreator(true)
                },
                onOpenBucket = { idx -> viewingStoryBucketIndex = idx },
                storyUploadProgress = storyUploadProgress,
                storyUploadStatusLabel = storyUploadStatusLabel,
                onCancelStoryUpload = {
                    haptics.onSegmentTick()
                    MediaTaskCoordinator.cancelOrDismissGlobalUpload(context)
                },
            )
        }

        if (displayedPosts.isEmpty()) {
            item(key = "feed_empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    motionState = feedMotionState,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DynamicFeed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Text(
                            text = "Chưa có bài viết nào",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Hãy chia sẻ dòng trạng thái hoặc video đầu tiên (tự động chuẩn hóa HD 720p nét cao) lên bảng tin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            val activeLiveRooms = stateViewModel.activeLiveRooms.filter { it.isActive }
            val eligibleLiveRooms = when {
                filterFriendsOnly -> activeLiveRooms.filter {
                    it.hostUserId in friendIds || it.hostUserId.equals(currentUserId, ignoreCase = true)
                }
                activeFeedMode == HomeFeedMode.NEARBY -> activeLiveRooms.sortedByDescending {
                    if (it.hostUserId in friendIds) 1 else 0
                }
                else -> activeLiveRooms.sortedByDescending { it.viewerCount }
            }

            eligibleLiveRooms.firstOrNull()?.let { leadLive ->
                item(key = "feed_live_promo_${leadLive.id}", contentType = "live_promo") {
                    FeedLivePromoCard(
                        room = leadLive,
                        imageLoader = imageLoader,
                        onWatchLive = { stateViewModel.openLiveRoom(leadLive) },
                        onAuthorClick = { onOpenUserProfile(leadLive.hostUserId) },
                    )
                }
            }

            itemsIndexed(
                items = displayedPosts,
                key = { _, post -> post.id },
                contentType = { _, post -> feedPostContentType(post) },
            ) { index, post ->
                if (index == 4 && eligibleLiveRooms.size > 1) {
                    val secondLive = eligibleLiveRooms[1]
                    FeedLivePromoCard(
                        room = secondLive,
                        imageLoader = imageLoader,
                        onWatchLive = { stateViewModel.openLiveRoom(secondLive) },
                        onAuthorClick = { onOpenUserProfile(secondLive.hostUserId) },
                    )
                }
                val isFirstPost = index == 0
                val isLastPost = index == displayedPosts.lastIndex
                val feedBlockShape: Shape = RectangleShape
                val isActiveVideo = post.id == activeVideoPostId
                val isOwnPost = remember(
                    post.id,
                    post.authorId,
                    post.authorUsername,
                    post.isMine,
                    currentUserId,
                    currentUserUsername,
                ) {
                    isOwnFeedPost(
                        post = post,
                        currentUserId = currentUserId,
                        currentUserUsername = currentUserUsername,
                    )
                }
                val authorLiveRoom = stateViewModel.findActiveLiveRoomForUser(post.authorId)
                FeedPostCard(
                    post = post,
                    authorLiveRoom = authorLiveRoom,
                    onWatchLive = { r -> stateViewModel.openLiveRoom(r) },
                    preResolvedVideoUrl = videoUrlsByPostId[post.id],
                    isOwnPost = isOwnPost,
                    engine = engine,
                    imageLoader = imageLoader,
                    feedImageLoader = feedImageLoader,
                    heartColor = palette.heartColor,
                    motionState = feedMotionState,
                    sharedPlayer = if (isActiveVideo) activeFeedExoPlayer else null,
                    isActiveVideo = isActiveVideo,
                    isVideoMuted = isFeedVideoMuted,
                    isVideoBuffering = if (isActiveVideo) isFeedVideoBuffering else false,
                    isVideoFirstFrameRendered = if (isActiveVideo) isFeedVideoFirstFrameRendered else false,
                    isVideoManuallyPaused = if (isActiveVideo) isFeedVideoManuallyPaused else false,
                    videoErrorMessage = if (isActiveVideo) feedVideoErrorMessage else null,
                    onToggleVideoMute = { isFeedVideoMuted = !isFeedVideoMuted },
                    onToggleVideoPlayPause = {
                        if (isActiveVideo) {
                            val player = activeFeedExoPlayer
                            if (player != null) {
                                if (player.isPlaying) {
                                    player.pause()
                                    isFeedVideoManuallyPaused = true
                                } else {
                                    isFeedVideoManuallyPaused = false
                                    VideoProcessor.applyVideoAudioFocus(player, isMuted = isFeedVideoMuted)
                                    if (!isFeedVideoMuted) {
                                        DozMediaPlaybackController.pauseIfPlaying()
                                    }
                                    player.playWhenReady = true
                                    player.play()
                                }
                            }
                        }
                    },
                    onOpenVideoFullScreen = { fullVideoUrl ->
                        val startPosMs = if (currentPreparedPostId == post.id || isActiveVideo) {
                            runCatching { activeFeedExoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L }
                                .getOrDefault(0L)
                        } else {
                            0L
                        }
                        releaseActiveFeedExoPlayer(savePosition = false)
                        fullScreenVideoTarget = FeedVideoViewerTarget(
                            post = post,
                            videoUrl = fullVideoUrl,
                            initialPositionMs = startPosMs,
                        )
                    },
                    onRetryVideo = {
                        if (isActiveVideo) {
                            feedVideoErrorMessage = null
                            feedVideoRetryNonce += 1
                        }
                    },
                    onToggleLike = { toggleFeedPostLike(post) },
                    onSelectReaction = { rx -> selectFeedPostReaction(post, rx) },
                    onToggleBookmark = { toggleFeedPostBookmark(post) },
                    onImageClick = { imageIndex ->
                        haptics.onSegmentTick()
                        viewerTarget = FeedImageViewerTarget(
                            post = post,
                            initialIndex = imageIndex,
                        )
                    },
                    onOpenComments = {
                        haptics.onSegmentTick()
                        commentingPost = post
                    },
                    onSharePost = {
                        haptics.onSegmentTick()
                        stateViewModel.feedTracker.trackAction(post.id, post.tags, "share")
                        sharingPost = post
                    },
                    onRequestDeletePost = {
                        haptics.onSegmentTick()
                        postPendingDelete = post
                    },
                    onChangeVisibility = { option ->
                        haptics.onSegmentTick()
                        stateViewModel.applyPostVisibilityState(post.id, option.apiValue)
                    },
                    onReportDiagnosticError = { err ->
                        stateViewModel.feedDiagnosticError = err
                    },
                    onInquireAttachedProduct = { onInquireAttachedProduct(post) },
                    onAuthorClick = onOpenUserProfile,
                    containerShape = feedBlockShape,
                    showBottomDivider = !isLastPost,
                )
            }

            // 30% dự phòng: hiển thị loading hoặc nút thử lại ở chân danh sách nếu tải ngầm chưa xong/lỗi mạng
            if (stateViewModel.isLoadingMoreFeed) {
                item(key = "feed_load_more_spinner") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    ) {
                        MeyinLoadingIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.4.dp)
                    }
                }
            } else if (stateViewModel.feedLoadMoreError != null && stateViewModel.hasMoreFeedPosts) {
                item(key = "feed_load_more_retry") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    ) {
                        Text(
                            text = "Chưa tải được thêm bài viết",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                scope.launch {
                                    stateViewModel.loadMoreHomeFeed(
                                        mode = stateViewModel.homeFeedMode,
                                        lat = stateViewModel.homeLocationCoords?.first,
                                        lng = stateViewModel.homeLocationCoords?.second,
                                        province = stateViewModel.homeLocationAreaLabel
                                            ?: stateViewModel.myLocationState.cityDistrict.takeIf { it.isNotBlank() },
                                    )
                                }
                            },
                        ) {
                            Text("Thử lại")
                        }
                    }
                }
            }
        }
        }
    }
    }
    }

    if (showInAppCamera) {
        InAppCameraScreen(
            initialMode = InAppCameraMode.PHOTO,
            onDismiss = { stateViewModel.updateFeedShowInAppCamera(false) },
            onMediaCaptured = { uri, isVideo ->
                stateViewModel.updateFeedShowInAppCamera(false)
                if (isVideo) {
                    handleFeedVideoSelected(uri)
                } else {
                    handleFeedImageSelected(uri)
                }
            },
        )
    }

    editingMedia?.let { draftToEdit ->
        MediaEditorOverlay(
            draft = draftToEdit,
            engine = engine,
            editorContext = MediaEditorContext.POST,
            initialPhotoSpec = stateViewModel.feedLastPhotoSpec,
            initialVideoSpec = stateViewModel.feedLastVideoSpec,
            initialMusicTrackId = stateViewModel.feedSelectedMusicTrackId,
            initialPostKind = stateViewModel.feedDraftPostKind,
            initialCaption = draftContent,
            onCaptionChange = { stateViewModel.updateFeedDraft(it) },
            confirmLabel = "Xong",
            onDismiss = { stateViewModel.openFeedMediaEditor(null) },
            onConfirm = { result ->
                stateViewModel.applyFeedMediaEditorResult(result)
                isComposerDialogOpen = true
            },
        )
    }

    if (isComposerDialogOpen) {
        val rustDiagnostics by stateViewModel.diagnosticErrors.collectAsState()
        val activeFeedRustDiag = rustDiagnostics[DiagnosticScope.FEED]
            ?: rustDiagnostics[DiagnosticScope.BOOKMARKS]
            ?: rustDiagnostics[DiagnosticScope.LIKES]
        val activeFeedError = stateViewModel.networkError
            ?: activeFeedRustDiag?.toAppDiagnosticError()
            ?: stateViewModel.feedDiagnosticError

        CreatePostComposerSheet(
            stateViewModel = stateViewModel,
            engine = engine,
            imageLoader = imageLoader,
            currentUserName = currentUserName,
            currentUserAvatarUrl = currentUserAvatarUrl,
            draftContent = draftContent,
            selectedVisibility = PostVisibilityOption.fromRaw(stateViewModel.feedDraftVisibility),
            selectedMedia = selectedMedia,
            selectedMediaType = selectedMediaType,
            rawPickedDraft = rawPickedDraft,
            selectedImages = selectedImages,
            selectedFilter = selectedFilter,
            selectedMusicTrackId = stateViewModel.feedSelectedMusicTrackId,
            cachedVideoSizeBytes = cachedVideoSizeBytes,
            cachedVideoDurationMs = cachedVideoDurationMs,
            isPublishing = isPublishing,
            publishProgress = publishProgress,
            publishButtonLabel = publishButtonLabel,
            statusMessage = statusMessage,
            activeFeedError = activeFeedError,
            onDismiss = { if (!isPublishing) isComposerDialogOpen = false },
            onDraftChange = { next ->
                stateViewModel.updateFeedDraft(next)
                if (stateViewModel.feedDiagnosticError != null) {
                    stateViewModel.feedDiagnosticError = null
                }
                if (stateViewModel.networkError != null) {
                    stateViewModel.networkError = null
                }
            },
            onVisibilityChange = { option ->
                haptics.onSegmentTick()
                stateViewModel.updateFeedDraftVisibility(option.apiValue)
            },
            onPickImages = {
                haptics.onSegmentTick()
                imagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onPickVideo = {
                haptics.onSegmentTick()
                videoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            },
            onOpenCamera = {
                haptics.onSegmentTick()
                stateViewModel.updateFeedShowInAppCamera(true)
            },
            onMusicTrackSelected = { trackId ->
                haptics.onSegmentTick()
                stateViewModel.updateFeedMusicTrackId(trackId)
            },
            onEditMedia = { draft ->
                stateViewModel.openFeedMediaEditor(draft)
            },
            onClearMedia = {
                stateViewModel.clearFeedMediaDraft(deleteCachedTempFile = true)
            },
            onRemoveImage = { uri ->
                stateViewModel.removeFeedImage(uri)
            },
            onDismissError = {
                stateViewModel.networkError = null
                stateViewModel.feedDiagnosticError = null
                stateViewModel.clearDiagnosticError(DiagnosticScope.FEED)
                stateViewModel.clearDiagnosticError(DiagnosticScope.BOOKMARKS)
                stateViewModel.clearDiagnosticError(DiagnosticScope.LIKES)
            },
            onRetryError = {
                scope.launch { refreshFeed() }
            },
            onPublish = {
                publishPost()
                if (!stateViewModel.isPublishingFeedPost &&
                    stateViewModel.feedDraftContent.isBlank() &&
                    stateViewModel.feedSelectedMedia == null &&
                    stateViewModel.feedSelectedImages.isEmpty()
                ) {
                    isComposerDialogOpen = false
                }
            },
        )
    }

    viewerTarget?.let { target ->
        val isOwnTargetPost = isOwnFeedPost(
            post = target.post,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
        )
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnTargetPost,
            isDeletingPost = isDeletingPost,
            onDeletePost = {
                val res = deletePost(target.post)
                if (res.isSuccess) {
                    viewerTarget = null
                }
                res
            },
            onDismiss = { viewerTarget = null },
        )
    }

    fullScreenVideoTarget?.let { target ->
        VerticalVideoFeedScreen(
            videoPosts = persistentListOf(target.post),
            initialPostId = target.post.id,
            initialPositionMs = target.initialPositionMs,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
            isDeletingPost = isDeletingPost,
            engine = engine,
            imageLoader = imageLoader,
            onToggleLike = { postItem -> toggleFeedPostLike(postItem) },
            onSelectReaction = { postItem, rx -> selectFeedPostReaction(postItem, rx) },
            onToggleBookmark = { postItem -> toggleFeedPostBookmark(postItem) },
            onOpenComments = { postItem ->
                haptics.onSegmentTick()
                commentingPost = postItem
            },
            onSharePost = { postItem ->
                haptics.onSegmentTick()
                sharingPost = postItem
            },
            onAuthorClick = { uid ->
                fullScreenVideoTarget = null
                onOpenUserProfile(uid)
            },
            onDeletePost = { postItem ->
                val res = deletePost(postItem)
                if (res.isSuccess) {
                    fullScreenVideoTarget = null
                }
                res
            },
            singlePostMode = true,
            onDismiss = { lastPostId, lastPositionMs ->
                val safePos = lastPositionMs.coerceAtLeast(0L)
                pendingRestoreVideoPosition = lastPostId to safePos
                if (currentPreparedPostId == lastPostId) {
                    activeFeedExoPlayer?.seekTo(safePos)
                    isFeedVideoManuallyPaused = false
                }
                fullScreenVideoTarget = null
            },
        )
    }

    if (isReelsTabOpen) {
        ReelsTabScreen(
            videoPosts = videoPosts.toImmutableList(),
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
            isDeletingPost = isDeletingPost,
            engine = engine,
            imageLoader = imageLoader,
            onToggleLike = { postItem -> toggleFeedPostLike(postItem) },
            onSelectReaction = { postItem, rx -> selectFeedPostReaction(postItem, rx) },
            onToggleBookmark = { postItem -> toggleFeedPostBookmark(postItem) },
            onOpenComments = { postItem ->
                haptics.onSegmentTick()
                commentingPost = postItem
            },
            onSharePost = { postItem ->
                haptics.onSegmentTick()
                sharingPost = postItem
            },
            onAuthorClick = { uid ->
                isReelsTabOpen = false
                onOpenUserProfile(uid)
            },
            onDeletePost = { postItem ->
                deletePost(postItem)
            },
            onDismiss = {
                isReelsTabOpen = false
            },
        )
    }

    commentingPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            friends = stateViewModel.cachedFriends,
            onDismiss = { commentingPost = null },
            onAuthorClick = { uid ->
                commentingPost = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                stateViewModel.feedTracker.trackAction(activePost.id, activePost.tags, "comment")
                val updated = stateViewModel.incrementPostCommentCount(activePost.id)
                commentingPost = updated ?: activePost.copy(commentsCount = activePost.commentsCount + 1)
            },
            onCommentsCountSynced = { syncedCount ->
                val updated = stateViewModel.setPostCommentCount(activePost.id, syncedCount)
                commentingPost = updated ?: activePost.copy(commentsCount = syncedCount)
            },
            onFetchComments = {
                stateViewModel.fetchCommentsDetailed(activePost.id)
                    .getOrNull()?.toImmutableList()
                    ?: engine.fetchPostComments(activePost.id).map { it.toUiModel() }.toImmutableList()
            },
            onCreateCommentWithParent = { content, parentId ->
                stateViewModel.createCommentDetailed(activePost.id, content, parentId)
                    .getOrNull()
                    ?: engine.createPostComment(activePost.id, content).toUiModel()
            },
            onReactComment = { comment, rxKey ->
                stateViewModel.reactToComment(comment, rxKey).getOrNull() ?: comment
            },
        )
    }

    var reportingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reportSuccessNotice by remember { mutableStateOf<String?>(null) }
    sharingPost?.let { targetPost ->
        val sharePreview = buildPostShareSummaryLine(targetPost)
        val shareActionItems = rememberPostShareActionItems(
            post = targetPost,
            engine = engine,
            onDismiss = { sharingPost = null },
            onReportClick = { reportingPost = targetPost },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = sharePreview,
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            actionItems = shareActionItems,
            onSendToFriend = { friend ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = buildPostShareMessagePayload(targetPost, engine)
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
            onDismiss = { sharingPost = null },
        )
    }

    reportingPost?.let { targetPost ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = targetPost.authorId,
            reportedDisplayName = targetPost.authorDisplayName.ifBlank { targetPost.authorUsername },
            targetType = if (!resolvePostVideoPath(targetPost).isNullOrBlank()) "public_video" else "public_post",
            onDismiss = { reportingPost = null },
            onSubmitted = { msg ->
                reportingPost = null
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

    if (showStartLiveDialog) {
        StartLiveTitleDialog(
            isStarting = isStartingLive,
            onDismiss = { showStartLiveDialog = false },
            onStart = { title ->
                scope.launch {
                    isStartingLive = true
                    val res = withContext(Dispatchers.IO) {
                        runCatching { engine.startLiveRoom(title).toUiModel() }
                    }
                    isStartingLive = false
                    res.onSuccess { created ->
                        showStartLiveDialog = false
                        stateViewModel.liveChatMessages = persistentListOf()
                        stateViewModel.liveHeartBurstCount = 0
                        stateViewModel.activeLiveRooms = (listOf(created) + stateViewModel.activeLiveRooms.filterNot { it.id == created.id }).toImmutableList()
                        stateViewModel.activeLiveRoom = created
                    }
                }
            },
        )
    }

    stateViewModel.activeLiveRoom?.let { activeRoom ->
        val isHost = activeRoom.hostUserId.equals(currentUserId, ignoreCase = true)
        LiveStreamScreen(
            room = activeRoom,
            isHost = isHost,
            engine = engine,
            stateViewModel = stateViewModel,
            imageLoader = imageLoader,
            onClose = {
                stateViewModel.activeLiveRoom = null
                if (isHost) {
                    stateViewModel.activeLiveRooms = stateViewModel.activeLiveRooms
                        .filterNot { it.id == activeRoom.id }
                        .toImmutableList()
                }
            },
        )
    }

    friendsManageSheetTab?.let { activeManageTab ->
        FriendsManagementBottomSheet(
            initialTab = activeManageTab,
            stateViewModel = stateViewModel,
            engine = engine,
            imageLoader = imageLoader,
            currentUserId = currentUserId,
            onDismiss = { friendsManageSheetTab = null },
            onOpenUserProfile = { uid ->
                friendsManageSheetTab = null
                onOpenUserProfile(uid)
            },
            onQuickMessage = { friend ->
                friendsManageSheetTab = null
                onUserQuickMessage?.invoke(
                    UserSearchUiModel(
                        id = friend.userId,
                        username = friend.username,
                        displayName = friend.displayName,
                        avatarUrl = friend.avatarUrl,
                        bio = "",
                        isOnline = friend.isOnline,
                        isVerifiedRealUser = friend.isVerifiedRealUser,
                        relationStatus = "accepted",
                        relationType = friend.relationType,
                        moodEmoji = friend.moodEmoji,
                        moodText = friend.moodText,
                        friendshipId = null,
                    )
                )
            },
        )
    }

    postPendingDelete?.let { targetPost ->
        AlertDialog(
            onDismissRequest = { if (!isDeletingPost) postPendingDelete = null },
            title = { Text("Xóa bài viết") },
            text = {
                Text("Bạn có chắc muốn xóa bài viết này không? Hành động này không thể hoàn tác.")
            },
            confirmButton = {
                TextButton(
                    enabled = !isDeletingPost,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    onClick = {
                        scope.launch {
                            deletePost(targetPost)
                        }
                    },
                ) {
                    Text(if (isDeletingPost) "Đang xóa..." else "Xóa")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingPost,
                    onClick = { postPendingDelete = null },
                ) {
                    Text("Hủy")
                }
            },
        )
    }

    if (isSearchSheetOpen) {
        PostSearchBottomSheet(
            stateViewModel = stateViewModel,
            engine = engine,
            imageLoader = imageLoader,
            initialTab = PostSearchTab.POST,
            onOpenVideo = { videoPost, _ ->
                isSearchSheetOpen = false
                val rawPath = resolvePostVideoPath(videoPost).orEmpty()
                if (rawPath.isNotBlank()) {
                    fullScreenVideoTarget = FeedVideoViewerTarget(
                        post = videoPost,
                        videoUrl = engine.resolveServerUrl(rawPath),
                        initialPositionMs = 0L,
                    )
                }
            },
            onOpenPost = { postItem ->
                isSearchSheetOpen = false
                commentingPost = postItem
            },
            onOpenPeopleSearch = {
                isSearchSheetOpen = false
                isPeopleSearchSheetOpen = true
            },
            onDismiss = { isSearchSheetOpen = false },
        )
    }

    if (isPeopleSearchSheetOpen) {
        val searchSheetState = rememberBottomSheetState(
            SheetValue.Hidden,
            setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            onDismissRequest = { isPeopleSearchSheetOpen = false },
            sheetState = searchSheetState,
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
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
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Tìm kiếm Mọi người & Nhóm",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = { isPeopleSearchSheetOpen = false }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng tìm kiếm",
                        )
                    }
                }

                UnifiedSearchBarCard(
                    engine = engine,
                    imageLoader = imageLoader,
                    motionState = feedMotionState,
                    onOpenCommunityGroup = { group ->
                        isPeopleSearchSheetOpen = false
                        onOpenCommunityGroup(group)
                    },
                    onUserQuickMessage = onUserQuickMessage?.let { callback ->
                        { user ->
                            isPeopleSearchSheetOpen = false
                            callback(user)
                        }
                    },
                    onOpenUserProfile = { uid ->
                        isPeopleSearchSheetOpen = false
                        onOpenUserProfile(uid)
                    },
                    onOpenQrOrLinkScanner = onOpenQrOrLinkScanner?.let { callback ->
                        {
                            isPeopleSearchSheetOpen = false
                            callback()
                        }
                    },
                    onStatusFeedback = { msg -> stateViewModel.feedPublishStatusMessage = msg },
                )
            }
        }
    }

    if (showStoryCreator) {
        StoryCreatorDialog(
            engine = engine,
            authorId = currentUserId,
            authorName = currentUserName,
            authorUsername = currentUserUsername,
            authorAvatarUrl = currentUserAvatarUrl,
            onDismiss = { stateViewModel.updateFeedShowStoryCreator(false) },
            onStoryCreated = {
                stateViewModel.updateFeedShowStoryCreator(false)
                stateViewModel.hasLoadedArchiveOnce = false
                scope.launch { refreshStories() }
            },
        )
    }

    LocationPermissionDialog(
        visible = showLocationPermissionDialog,
        isPermanentlyDenied = isLocationPermanentlyDenied,
        onConfirm = {
            haptics.onSegmentTick()
            showLocationPermissionDialog = false
            if (isLocationPermanentlyDenied) {
                LocationTracker.openAppLocationSettings(context)
            } else {
                LocationTracker.markPermissionRequested(context)
                homeLocationPermissionLauncher.launch(LocationTracker.REQUIRED_PERMISSIONS)
            }
        },
        onDismiss = { showLocationPermissionDialog = false },
    )

    viewingStoryBucketIndex?.let { initialIdx ->
        if (storyBuckets.isNotEmpty()) {
            StoryViewerDialog(
                buckets = storyBuckets,
                initialBucketIndex = initialIdx,
                engine = engine,
                onDismiss = {
                    viewingStoryBucketIndex = null
                    scope.launch { refreshStories() }
                },
                onStoryViewed = { storyId ->
                    stateViewModel.markStoryViewed(storyId)
                },
                onStoryReacted = { storyId, reactionKey, total ->
                    stateViewModel.updateStoryReactionInMemory(storyId, reactionKey, total)
                },
                onDeleteStory = { storyId ->
                    scope.launch {
                        stateViewModel.deleteArchivedStory(storyId)
                        if (stateViewModel.storyBuckets.isEmpty()) {
                            viewingStoryBucketIndex = null
                        }
                    }
                },
                onAuthorClick = onOpenUserProfile,
            )
        }
    }
}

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

            if (shouldRenderVideo && !resolvedVideoPath.isNullOrBlank()) {
                val fullVideoUrl = preResolvedVideoUrl ?: remember(resolvedVideoPath, engine) {
                    engine.resolveServerUrl(resolvedVideoPath)
                }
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
private fun PostVisibilityPickerSheet(
    currentVisibility: PostVisibilityOption,
    onSelect: (PostVisibilityOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDarkTheme = LocalLiquidGlassDarkTheme.current
    val sheetBackground = if (isDarkTheme) Color(0xFF101014) else Color(0xFFFFFFFF)
    val itemSurface = if (isDarkTheme) Color(0xFF1A1A20) else Color(0xFFF3F4F6)
    val accentPink = Color(0xFFFF2D55)
    val primaryText = if (isDarkTheme) Color.White else Color(0xFF111827)
    val secondaryText = if (isDarkTheme) Color(0xFFA1A1AA) else Color(0xFF6B7280)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBackground,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Đổi quyền riêng tư",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = primaryText,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            PostVisibilityOption.entries.forEach { option ->
                val isSelected = option == currentVisibility
                Surface(
                    color = if (isSelected) accentPink.copy(alpha = if (isDarkTheme) 0.16f else 0.10f) else itemSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = if (isSelected) BorderStroke(1.2.dp, accentPink.copy(alpha = 0.65f)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelect(option) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) accentPink.copy(alpha = 0.22f)
                                    else if (isDarkTheme) Color(0xFF26262E) else Color(0xFFE5E7EB)
                                ),
                        ) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (isSelected) accentPink else primaryText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText,
                            )
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryText,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Đang chọn",
                                tint = accentPink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreatePostComposerSheet(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    currentUserName: String,
    currentUserAvatarUrl: String?,
    draftContent: String,
    selectedVisibility: PostVisibilityOption,
    selectedMedia: MediaFilterDraft?,
    selectedMediaType: String?,
    rawPickedDraft: MediaFilterDraft?,
    selectedImages: List<MediaFilterDraft.Photo>,
    selectedFilter: SoulLinkFilterPreset,
    selectedMusicTrackId: String?,
    cachedVideoSizeBytes: Long,
    cachedVideoDurationMs: Long,
    isPublishing: Boolean,
    publishProgress: Float?,
    publishButtonLabel: String?,
    statusMessage: String?,
    activeFeedError: AppDiagnosticError?,
    onDismiss: () -> Unit,
    onDraftChange: (String) -> Unit,
    onVisibilityChange: (PostVisibilityOption) -> Unit,
    onPickImages: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenCamera: () -> Unit,
    onMusicTrackSelected: (String?) -> Unit,
    onEditMedia: (MediaFilterDraft) -> Unit,
    onClearMedia: () -> Unit,
    onRemoveImage: (Uri) -> Unit,
    onDismissError: () -> Unit,
    onRetryError: () -> Unit,
    onPublish: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val isDarkTheme = LocalLiquidGlassDarkTheme.current
    val accentPink = Color(0xFFFF2D55)
    val sheetBackground = if (isDarkTheme) Color(0xFF000000) else Color(0xFFFFFFFF)
    val surfaceElevated = if (isDarkTheme) Color(0xFF141418) else Color(0xFFF3F4F6)
    val surfaceTool = if (isDarkTheme) Color(0xFF1C1C22) else Color(0xFFF1F3F5)
    val dividerColor = if (isDarkTheme) Color(0xFF232328) else Color(0xFFE5E7EB)
    val primaryText = if (isDarkTheme) Color.White else Color(0xFF111827)
    val secondaryText = if (isDarkTheme) Color(0xFFA1A1AA) else Color(0xFF6B7280)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var visibilityMenuExpanded by remember { mutableStateOf(false) }
    var showMusicSheet by remember { mutableStateOf(false) }
    var selectedTrackLabel by remember(selectedMusicTrackId) {
        mutableStateOf(
            selectedMusicTrackId?.let { id ->
                RoyaltyFreeMusicCatalog.tracks.firstOrNull { it.id == id }?.let { "${it.title} · ${it.artist}" }
                    ?: "Nhạc đã chọn"
            }
        )
    }

    val hasVideoDraft = selectedMedia is MediaFilterDraft.Video || selectedMediaType == "video"
    val totalPhotoCount = (
        selectedImages.size +
            if (selectedMedia is MediaFilterDraft.Photo && selectedImages.none { it.uri == selectedMedia.uri }) 1 else 0
        ).coerceAtMost(10)
    val hasPublishableContent = draftContent.isNotBlank() ||
        selectedMedia != null ||
        selectedImages.isNotEmpty() ||
        !selectedMusicTrackId.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        sheetState = sheetState,
        containerColor = sheetBackground,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isDarkTheme) Color(0xFF3A3A42) else Color(0xFFD1D5DB)),
            )
        },
        modifier = Modifier.fillMaxHeight(0.96f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(sheetBackground)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top Header: Left Hủy pill, Centered title "Tạo bài viết mới"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Surface(
                    color = surfaceElevated,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = !isPublishing) { onDismiss() },
                ) {
                    Text(
                        text = "Hủy",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPublishing) secondaryText else primaryText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                Text(
                    text = "Tạo bài viết mới",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = primaryText,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            HorizontalDivider(thickness = 0.75.dp, color = dividerColor)

            // Scrollable composer body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Author info + Privacy pill dropdown
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FeedAuthorAvatar(
                        avatarUrl = currentUserAvatarUrl,
                        displayName = currentUserName.ifBlank { "Bạn" },
                        imageLoader = imageLoader,
                        sizeDp = 44,
                        isLive = false,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = currentUserName.ifBlank { "Bạn" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Box {
                            Surface(
                                color = surfaceElevated,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, dividerColor),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !isPublishing) {
                                        visibilityMenuExpanded = true
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = selectedVisibility.icon,
                                        contentDescription = null,
                                        tint = accentPink,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = selectedVisibility.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = primaryText,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Chọn quyền riêng tư",
                                        tint = secondaryText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = visibilityMenuExpanded,
                                onDismissRequest = { visibilityMenuExpanded = false },
                                containerColor = if (isDarkTheme) Color(0xFF18181E) else Color(0xFFFFFFFF),
                            ) {
                                PostVisibilityOption.entries.forEach { option ->
                                    val isSelected = option == selectedVisibility
                                    DropdownMenuItem(
                                        text = {
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    text = option.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) accentPink else primaryText,
                                                )
                                                Text(
                                                    text = option.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = secondaryText,
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = option.icon,
                                                contentDescription = null,
                                                tint = if (isSelected) accentPink else secondaryText,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = accentPink,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            visibilityMenuExpanded = false
                                            onVisibilityChange(option)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Spacious multi-line content input
                OutlinedTextField(
                    value = draftContent,
                    onValueChange = onDraftChange,
                    enabled = !isPublishing,
                    placeholder = {
                        Text(
                            text = "Bạn đang nghĩ gì?",
                            style = MaterialTheme.typography.bodyLarge,
                            color = secondaryText,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = primaryText),
                    minLines = 6,
                    maxLines = 16,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedPlaceholderColor = secondaryText,
                        unfocusedPlaceholderColor = secondaryText,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        cursorColor = accentPink,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp),
                )

                // Selected music preview pill
                AnimatedVisibility(visible = !selectedMusicTrackId.isNullOrBlank()) {
                    Surface(
                        color = surfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accentPink.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accentPink.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = accentPink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = selectedTrackLabel ?: "Nhạc đã chọn",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    selectedTrackLabel = null
                                    onMusicTrackSelected(null)
                                },
                                enabled = !isPublishing,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Gỡ nhạc",
                                    tint = secondaryText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // Selected primary media (video/photo) preview card
                AnimatedVisibility(visible = selectedMedia != null) {
                    val activeMedia = selectedMedia
                    val isVideoDraft = selectedMediaType == "video" || activeMedia?.isVideo == true
                    val liveNetworkStatus by NetworkStateMonitor.networkStatus.collectAsState()
                    val liveEffectiveQuality by NetworkStateMonitor.effectiveQuality.collectAsState()
                    val selectedVideoQuality = stateViewModel.feedSelectedVideoQuality

                    LaunchedEffect(liveEffectiveQuality, isVideoDraft, activeMedia?.uri) {
                        if (isVideoDraft && !stateViewModel.feedHasManualVideoQualityOverride) {
                            val autoTarget = if (liveEffectiveQuality == EffectiveQuality.HIGH) {
                                VideoExportQuality.FHD_1080P
                            } else {
                                VideoExportQuality.HD_720P
                            }
                            if (stateViewModel.feedSelectedVideoQuality != autoTarget) {
                                stateViewModel.updateFeedVideoExportQuality(
                                    quality = autoTarget,
                                    isManualOverride = false,
                                )
                            }
                        }
                    }

                    val previewThumbBitmap by produceState<Bitmap?>(
                        initialValue = null,
                        key1 = activeMedia?.uri,
                        key2 = isVideoDraft,
                    ) {
                        val targetUri = activeMedia?.uri ?: return@produceState
                        value = if (isVideoDraft) {
                            VideoProcessor.extractThumbnailBitmap(context, targetUri)
                        } else {
                            ImageFilterProcessor.loadPreviewBitmap(context, targetUri)
                        }
                    }

                    Surface(
                        color = surfaceElevated,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, dividerColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black),
                                ) {
                                    val thumb = previewThumbBitmap
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = "Xem trước media",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isVideoDraft) {
                                                Icons.Default.VideoLibrary
                                            } else {
                                                Icons.Default.PhotoLibrary
                                            },
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.75f),
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                    if (isVideoDraft) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.72f)),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Video đã sẵn sàng",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = if (isVideoDraft) {
                                            val parts = buildList {
                                                if (cachedVideoSizeBytes > 0L) {
                                                    add(VideoProcessor.formatFileSizeLabel(cachedVideoSizeBytes))
                                                }
                                                if (cachedVideoDurationMs > 0L) {
                                                    add(VideoProcessor.formatDurationLabel(cachedVideoDurationMs))
                                                }
                                            }
                                            if (parts.isEmpty()) "Video đã chọn"
                                            else "Video (${parts.joinToString(" · ")})"
                                        } else {
                                            "Ảnh đã chọn"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Bộ lọc: ${selectedFilter.label}${if (isVideoDraft) " · Xuất ${selectedVideoQuality.badgeLabel} MP4" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        modifier = Modifier.padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            color = surfaceTool,
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable(enabled = !isPublishing && activeMedia != null) {
                                                    onEditMedia(rawPickedDraft ?: activeMedia!!)
                                                },
                                        ) {
                                            Text(
                                                text = "Chỉnh sửa",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = primaryText,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            )
                                        }
                                        Surface(
                                            color = Color(0xFFFF3B30).copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable(enabled = !isPublishing) { onClearMedia() },
                                        ) {
                                            Text(
                                                text = "Gỡ",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFFF453A),
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            if (isVideoDraft) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Độ phân giải xuất:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = secondaryText,
                                    )
                                    Surface(
                                        color = sheetBackground,
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, dividerColor),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            listOf(
                                                VideoExportQuality.FHD_1080P,
                                                VideoExportQuality.HD_720P,
                                            ).forEach { option ->
                                                val isSelected = selectedVideoQuality == option
                                                Surface(
                                                    color = if (isSelected) accentPink else Color.Transparent,
                                                    shape = RoundedCornerShape(999.dp),
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .clickable(enabled = !isPublishing) {
                                                            haptics.onSegmentTick()
                                                            stateViewModel.updateFeedVideoExportQuality(
                                                                quality = option,
                                                                isManualOverride = true,
                                                            )
                                                        },
                                                ) {
                                                    Text(
                                                        text = option.chipLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isSelected) Color.White else secondaryText,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                val showCellularOrWeakWarning = selectedVideoQuality == VideoExportQuality.FHD_1080P && (
                                    liveNetworkStatus.connectionType == ConnectionType.CELLULAR ||
                                        liveNetworkStatus.speedTier == SpeedTier.WEAK ||
                                        liveNetworkStatus.connectionType == ConnectionType.OFFLINE
                                    )
                                AnimatedVisibility(visible = showCellularOrWeakWarning) {
                                    Text(
                                        text = "Đang dùng mạng di động/mạng yếu, chọn 720p sẽ đăng nhanh và tiết kiệm data hơn",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFE67E22),
                                    )
                                }
                            }
                        }
                    }
                }

                // Multi-photo preview row
                if (selectedImages.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        selectedImages.forEach { photoDraft ->
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(surfaceElevated),
                            ) {
                                AsyncImage(
                                    model = photoDraft.uri,
                                    imageLoader = imageLoader,
                                    contentDescription = "Ảnh đã chọn",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .clickable(enabled = !isPublishing) {
                                            onRemoveImage(photoDraft.uri)
                                        },
                                ) {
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

                if (isPublishing) {
                    val progressValue = publishProgress
                    if (progressValue != null) {
                        LinearProgressIndicator(
                            progress = { progressValue.coerceIn(0f, 1f) },
                            color = accentPink,
                            trackColor = surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = accentPink,
                            trackColor = surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    }
                }

                if (activeFeedError != null) {
                    InlineErrorDiagnosticText(
                        error = activeFeedError,
                        modifier = Modifier.fillMaxWidth(),
                        onDismiss = onDismissError,
                        onRetry = onRetryError,
                    )
                }

                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentPink,
                    )
                }
            }

            // Bottom pinned section: media counter, rounded tool buttons, and full-width publish CTA
            HorizontalDivider(thickness = 0.75.dp, color = dividerColor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetBackground)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${if (hasVideoDraft) 1 else 0}/1 Video · $totalPhotoCount/10 Ảnh",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = secondaryText,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ComposerToolButton(
                        icon = Icons.Rounded.PhotoCamera,
                        label = "Camera",
                        enabled = !isPublishing,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFF38BDF8),
                        onClick = onOpenCamera,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Default.PhotoLibrary,
                        label = "Ảnh ($totalPhotoCount/10)",
                        enabled = !isPublishing && totalPhotoCount < 10,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFF34D399),
                        onClick = onPickImages,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Default.VideoLibrary,
                        label = "Video",
                        enabled = !isPublishing && !hasVideoDraft,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFFFBBF24),
                        onClick = onPickVideo,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Rounded.MusicNote,
                        label = "Nhạc",
                        enabled = !isPublishing,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = accentPink,
                        onClick = { showMusicSheet = true },
                        modifier = Modifier.weight(1f),
                    )
                }

                Button(
                    onClick = onPublish,
                    enabled = !isPublishing && hasPublishableContent,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentPink,
                        contentColor = Color.White,
                        disabledContainerColor = accentPink.copy(alpha = if (isDarkTheme) 0.28f else 0.35f),
                        disabledContentColor = Color.White.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        text = if (isPublishing) (publishButtonLabel ?: "Đang đăng bài...") else "Đăng bài viết",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showMusicSheet) {
        EditorMusicLibrarySheet(
            engine = engine,
            selectedTrackId = selectedMusicTrackId,
            onSelectTrack = { track ->
                selectedTrackLabel = track?.let { "${it.title} · ${it.artist}" }
                onMusicTrackSelected(track?.id)
                showMusicSheet = false
            },
            onDismiss = { showMusicSheet = false },
        )
    }
}

@Composable
private fun ComposerToolButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    surfaceColor: Color,
    contentColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) iconTint else contentColor.copy(alpha = 0.3f),
                modifier = Modifier.size(21.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) contentColor else contentColor.copy(alpha = 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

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
internal fun FeedAuthorAvatar(
    avatarUrl: String?,
    displayName: String,
    imageLoader: ImageLoader,
    sizeDp: Int,
    showOnlineRing: Boolean = false,
    onlineRingColor: Color = LocalCouplePalette.current.onlineBadgeColor,
    isLive: Boolean = false,
    onLiveClick: (() -> Unit)? = null,
) {
    val cleanUrl = avatarUrl?.trim().takeIf { !it.isNullOrBlank() }
    val avatarPx = with(LocalDensity.current) { sizeDp.dp.roundToPx() }.coerceAtLeast(32)
    val ringWidth = if (sizeDp >= 44) 2.5.dp else 2.dp
    val ringInset = if (sizeDp >= 44) 3.5.dp else 2.5.dp
    val liveRed = Color(0xFFFF1744)
    val context = LocalContext.current
    val isLowEnd = remember(context) { PerformanceConfig.detect(context).isLowEndDevice }
    val pulseAlpha = if (isLive && !isLowEnd) {
        val transition = rememberInfiniteTransition(label = "live_ring_pulse")
        transition.animateFloat(
            initialValue = 0.6f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "live_ring_alpha",
        ).value
    } else {
        1.0f
    }

    val effectiveHasRing = isLive || showOnlineRing
    val effectiveRingColor = if (isLive) liveRed.copy(alpha = pulseAlpha) else onlineRingColor
    val outerModifier = if (effectiveHasRing) {
        Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(width = ringWidth, color = effectiveRingColor, shape = CircleShape)
            .padding(ringInset)
    } else {
        Modifier.size(sizeDp.dp)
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

@Composable
private fun FeedLivePromoCard(
    room: com.soullink.android.ui.model.LiveRoomUiModel,
    imageLoader: ImageLoader,
    onWatchLive: () -> Unit,
    onAuthorClick: () -> Unit,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val bg = if (isDark) Color(0xFF0E0E0E) else Color(0xFFF6F6F9)
    val border = if (isDark) Color(0xFF1F1F1F) else Color(0xFFE2E2E8)
    val fg = if (isDark) Color.White else Color.Black
    val muted = Color(0xFF8E8E93)

    Surface(
        onClick = onWatchLive,
        color = bg,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeedAuthorAvatar(
                    avatarUrl = room.hostAvatarUrl,
                    displayName = room.hostDisplayName.ifBlank { room.hostUsername },
                    imageLoader = imageLoader,
                    sizeDp = 42,
                    isLive = true,
                    onLiveClick = onWatchLive,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAuthorClick() },
                ) {
                    Text(
                        text = room.hostDisplayName.ifBlank { room.hostUsername },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "@${room.hostUsername} đang phát trực tiếp",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                    )
                }
                Surface(
                    color = Color(0xFFFF1744),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Text(
                            text = "• ${room.viewerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }

            Surface(
                color = if (isDark) Color(0xFF000000) else Color(0xFF141419),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = room.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${room.viewerCount} người đang xem",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9CA3AF),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = onWatchLive,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF1744)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("Xem trực tiếp", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun FullScreenImageViewerDialog(
    post: FeedPostUiModel,
    initialIndex: Int,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    isOwnPost: Boolean = false,
    isDeletingPost: Boolean = false,
    onDeletePost: (suspend () -> Result<Unit>)? = null,
    onDismiss: () -> Unit,
) {
    val images = post.imageUrls
    if (images.isEmpty()) {
        onDismiss()
        return
    }

    val context = LocalContext.current
    val hardwareProfile = LocalDeviceHardwareProfile.current
    val dimens = LocalAppDimens.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })

    var isZoomed by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var dismissOffsetY by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }

    LaunchedEffect(saveFeedback) {
        if (saveFeedback != null) {
            delay(2500)
            saveFeedback = null
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        isZoomed = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val dragProgress = (dismissOffsetY / 700f).coerceIn(0f, 0.55f)
                        alpha = 1f - dragProgress
                    }
                    .background(Color.Black),
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !isZoomed && images.size > 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val imagePath = images[page]
                    ZoomableFeedImagePage(
                        imagePath = imagePath,
                        imageLoader = imageLoader,
                        dismissOffsetYProvider = { dismissOffsetY },
                        onDismissOffsetChange = { nextY -> dismissOffsetY = nextY },
                        dismissThresholdPx = dismissThresholdPx,
                        onZoomChanged = { zoomed ->
                            if (page == pagerState.currentPage) {
                                isZoomed = zoomed
                            }
                        },
                        onDismiss = onDismiss,
                    )
                }
            }

            // Top overlay: author info + time + Download + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeedAuthorAvatar(
                    avatarUrl = post.authorAvatarUrl,
                    displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                    imageLoader = imageLoader,
                    sizeDp = 36,
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = post.authorDisplayName.ifBlank { post.authorUsername },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (post.authorIsVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                    }
                    PostAuthorTimestampRow(
                        authorUsername = post.authorUsername,
                        createdAtIso = post.createdAt,
                        visibility = post.visibility,
                        textColor = Color.White.copy(alpha = 0.78f),
                        showUsername = false,
                    )
                }

                val downloadImgInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        if (isSaving) return@IconButton
                        haptics.onSegmentTick()
                        val currentPath = images[pagerState.currentPage]
                        scope.launch {
                            isSaving = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bytes = loadFeedImageBytesForSave(context, engine, currentPath)
                                    saveImageBytesToGallery(context, bytes)
                                }
                            }
                            result.onSuccess {
                                haptics.onPinUnlockSuccess()
                                saveFeedback = "Đã lưu ảnh vào Thư viện"
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                saveFeedback = err.message ?: "Không thể lưu ảnh"
                            }
                            isSaving = false
                        }
                    },
                    enabled = !isSaving,
                    interactionSource = downloadImgInteraction,
                    modifier = Modifier
                        .size(40.dp)
                        .iosPressEffect(
                            interactionSource = downloadImgInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            enabled = !isSaving,
                        )
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    if (isSaving) {
                        MeyinLoadingIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Tải ảnh về máy",
                            tint = Color.White,
                        )
                    }
                }

                if (isOwnPost && onDeletePost != null) {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showDeleteConfirm = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .zIndex(5f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFD32F2F).copy(alpha = 0.82f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Xóa bài viết",
                                tint = Color.White,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng trình xem ảnh",
                        tint = Color.White,
                    )
                }
            }

            if (showDeleteConfirm && onDeletePost != null) {
                AlertDialog(
                    onDismissRequest = { if (!isDeletingPost) showDeleteConfirm = false },
                    title = { Text("Xóa bài viết") },
                    text = {
                        Text("Bạn có chắc muốn xóa bài viết này không? Hành động này không thể hoàn tác.")
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !isDeletingPost,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            onClick = {
                                scope.launch {
                                    val res = onDeletePost()
                                    showDeleteConfirm = false
                                    res.onFailure { err ->
                                        if (!err.isSessionExpiredError()) {
                                            saveFeedback = err.message ?: "Không thể xóa bài viết"
                                        }
                                    }
                                }
                            },
                        ) {
                            Text(if (isDeletingPost) "Đang xóa..." else "Xóa")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !isDeletingPost,
                            onClick = { showDeleteConfirm = false },
                        ) {
                            Text("Hủy")
                        }
                    },
                )
            }

            // Bottom overlay: page indicator (1/N) and download feedback
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp, start = 16.dp, end = 16.dp),
            ) {
                saveFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }

                if (images.size > 1) {
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1}/${images.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableFeedImagePage(
    imagePath: String,
    imageLoader: ImageLoader,
    dismissOffsetYProvider: () -> Float,
    onDismissOffsetChange: (Float) -> Unit,
    dismissThresholdPx: Float,
    onZoomChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomScale by remember(imagePath) { mutableFloatStateOf(1f) }
    var offsetX by remember(imagePath) { mutableFloatStateOf(0f) }
    var offsetY by remember(imagePath) { mutableFloatStateOf(0f) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(imagePath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.05f) {
                            zoomScale = 1f
                            offsetX = 0f
                            offsetY = 0f
                            onZoomChanged(false)
                        } else {
                            zoomScale = 2.5f
                            offsetX = 0f
                            offsetY = 0f
                            onZoomChanged(true)
                        }
                    },
                )
            }
            .pointerInput(imagePath, containerSize) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalPanX = 0f
                    var totalPanY = 0f
                    var isVerticalDismiss = false
                    var isHorizontalSwipe = false

                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val pan = event.calculatePan()

                        if (pressedCount >= 2 || zoomScale > 1.02f || abs(zoomChange - 1f) > 0.005f) {
                            val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                            zoomScale = nextScale
                            if (nextScale > 1.02f) {
                                val maxOffsetX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxOffsetY = (containerSize.height * (nextScale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxOffsetX, maxOffsetX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                onZoomChanged(true)
                            } else {
                                zoomScale = 1f
                                offsetX = 0f
                                offsetY = 0f
                                onZoomChanged(false)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (!isHorizontalSwipe && pressedCount == 1) {
                            totalPanX += pan.x
                            totalPanY += pan.y

                            if (!isVerticalDismiss && (abs(totalPanX) > touchSlop || abs(totalPanY) > touchSlop)) {
                                if (abs(totalPanY) > abs(totalPanX) && totalPanY > 0f) {
                                    isVerticalDismiss = true
                                } else {
                                    isHorizontalSwipe = true
                                }
                            }

                            if (isVerticalDismiss) {
                                val nextY = (dismissOffsetYProvider() + pan.y).coerceAtLeast(0f)
                                onDismissOffsetChange(nextY)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (isVerticalDismiss) {
                        val currentDragY = dismissOffsetYProvider()
                        if (currentDragY >= dismissThresholdPx) {
                            onDismiss()
                        } else {
                            scope.launch {
                                animate(
                                    initialValue = currentDragY,
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                ) { value, _ ->
                                    onDismissOffsetChange(value)
                                }
                            }
                        }
                    }
                }
            },
    ) {
        AsyncImage(
            model = resolveFeedImageModel(imagePath),
            imageLoader = imageLoader,
            contentDescription = "Ảnh toàn màn hình",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = offsetX
                    translationY = offsetY + dismissOffsetYProvider()
                },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun CommentsBottomSheet(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    friends: List<FriendLocationUiModel> = emptyList(),
    onDismiss: () -> Unit,
    onCommentAdded: () -> Unit,
    onCommentsCountSynced: ((Long) -> Unit)? = null,
    onFetchComments: (suspend () -> ImmutableList<PostCommentUiModel>)? = null,
    onCreateComment: (suspend (String) -> PostCommentUiModel)? = null,
    onCreateCommentWithParent: (suspend (String, String?) -> PostCommentUiModel)? = null,
    onReactComment: (suspend (PostCommentUiModel, String?) -> PostCommentUiModel?)? = null,
    onAuthorClick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var comments by remember(post.id) {
        mutableStateOf<ImmutableList<PostCommentUiModel>>(persistentListOf())
    }
    var replyingToComment by remember(post.id) { mutableStateOf<PostCommentUiModel?>(null) }
    var isLoading by remember(post.id) { mutableStateOf(true) }
    var isSending by remember(post.id) { mutableStateOf(false) }
    var diagnosticError by remember(post.id) { mutableStateOf<AppDiagnosticError?>(null) }
    var commentDraftField by remember(post.id) { mutableStateOf(TextFieldValue("")) }
    var loadedFriends by remember(friends) { mutableStateOf(friends) }

    LaunchedEffect(friends, engine) {
        if (friends.isNotEmpty()) {
            loadedFriends = friends
        } else {
            val cached = withContext(Dispatchers.IO) {
                runCatching { engine.getCachedFriendsByArea(null).map { it.toUiModel() } }
                    .getOrDefault(emptyList())
            }
            if (cached.isNotEmpty()) {
                loadedFriends = cached
            }
        }
    }

    val activeMentionRangeAndQuery = remember(commentDraftField) {
        val text = commentDraftField.text
        val cursor = commentDraftField.selection.start.coerceIn(0, text.length)
        val prefix = text.substring(0, cursor)
        val match = Regex("(?:^|\\s)@([A-Za-z0-9_]*)$").find(prefix)
        if (match != null) {
            val atIndex = prefix.lastIndexOf('@')
            val query = match.groupValues.getOrNull(1).orEmpty()
            atIndex to query
        } else {
            null
        }
    }

    val mentionSuggestions = remember(activeMentionRangeAndQuery, loadedFriends) {
        val (_, query) = activeMentionRangeAndQuery ?: return@remember emptyList()
        loadedFriends
            .filter { friend ->
                val handle = friend.username.trim().removePrefix("@")
                handle.isNotBlank() && (
                    query.isBlank() ||
                        handle.contains(query, ignoreCase = true) ||
                        friend.displayName.contains(query, ignoreCase = true)
                    )
            }
            .take(8)
    }

    suspend fun loadComments(showSpinner: Boolean) {
        if (showSpinner) isLoading = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                onFetchComments?.invoke()
                    ?: engine.fetchPostComments(post.id).map { it.toUiModel() }.toImmutableList()
            }
        }
        fetched.onSuccess { loaded ->
            comments = loaded
            diagnosticError = null
            val syncedCount = if (loaded.size < 200) {
                loaded.size.toLong()
            } else {
                maxOf(post.commentsCount, loaded.size.toLong())
            }
            if (syncedCount != post.commentsCount) {
                onCommentsCountSynced?.invoke(syncedCount)
            }
        }.onFailure { err ->
            if (showSpinner) {
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments",
                    endpointOrSource = "$baseUrl/api/v1/feed/posts/${post.id}/comments",
                )
            }
        }
        if (showSpinner) isLoading = false
    }

    LaunchedEffect(post.id) {
        loadComments(showSpinner = true)
        while (true) {
            delay(5000)
            if (!isSending) {
                loadComments(showSpinner = false)
            }
        }
    }

    fun submitComment() {
        val text = commentDraftField.text.trim()
        if (text.isEmpty() || isSending) return
        val parentId = replyingToComment?.id
        scope.launch {
            isSending = true
            diagnosticError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    onCreateCommentWithParent?.invoke(text, parentId)
                        ?: onCreateComment?.invoke(text)
                        ?: engine.createPostComment(post.id, text).toUiModel()
                }
            }
            result.onSuccess { created ->
                comments = (comments + created).toImmutableList()
                commentDraftField = TextFieldValue("")
                replyingToComment = null
                onCommentAdded()
                haptics.onPinUnlockSuccess()
                if (comments.isNotEmpty()) {
                    listState.animateScrollToItem(comments.lastIndex)
                }
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments_Send",
                    endpointOrSource = "$baseUrl/api/v1/feed/posts/${post.id}/comments",
                )
            }
            isSending = false
        }
    }

    fun submitCommentMedia(uri: Uri) {
        if (isSending) return
        val parentId = replyingToComment?.id
        scope.launch {
            isSending = true
            diagnosticError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val webpBytes = ImageFilterProcessor.renderFilteredWebpBytes(
                        context = context,
                        uri = uri,
                        filter = SoulLinkFilterPreset.ORIGINAL,
                    )
                    val uploadedUrl = engine.uploadPostImageBytes(webpBytes)
                    val payload = "[img]$uploadedUrl"
                    onCreateCommentWithParent?.invoke(payload, parentId)
                        ?: onCreateComment?.invoke(payload)
                        ?: engine.createPostComment(post.id, payload).toUiModel()
                }
            }
            result.onSuccess { created ->
                comments = (comments + created).toImmutableList()
                replyingToComment = null
                onCommentAdded()
                haptics.onPinUnlockSuccess()
                if (comments.isNotEmpty()) {
                    listState.animateScrollToItem(comments.lastIndex)
                }
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments_Send_Media",
                    endpointOrSource = "$baseUrl/api/v1/posts/upload-image",
                )
            }
            isSending = false
        }
    }

    fun buildCommentReactionsMap(
        currentMap: Map<String, Long>,
        prevReaction: String?,
        nextReaction: String?,
    ): Map<String, Long> {
        val next = currentMap.toMutableMap()
        if (!prevReaction.isNullOrBlank()) {
            val prevKey = FeedReaction.fromKey(prevReaction)?.key ?: prevReaction.lowercase()
            val cur = next[prevKey] ?: 0L
            if (cur <= 1L) next.remove(prevKey) else next[prevKey] = cur - 1L
        }
        if (!nextReaction.isNullOrBlank()) {
            val nextKey = FeedReaction.fromKey(nextReaction)?.key ?: nextReaction.lowercase()
            next[nextKey] = (next[nextKey] ?: 0L) + 1L
        }
        return next
    }

    fun onToggleCommentLike(comment: PostCommentUiModel) {
        val prevLiked = comment.isLiked
        val nextLiked = !prevLiked
        val nextCount = if (prevLiked) (comment.likesCount - 1).coerceAtLeast(0L) else comment.likesCount + 1
        val nextReaction = if (nextLiked) "heart" else null
        val nextMap = buildCommentReactionsMap(
            currentMap = comment.reactionsCount,
            prevReaction = if (prevLiked) (comment.userReaction ?: "heart") else null,
            nextReaction = nextReaction,
        )
        haptics.onHeartReaction(nextLiked)
        comments = comments.map {
            if (it.id == comment.id) {
                it.copy(
                    isLiked = nextLiked,
                    likesCount = nextCount,
                    userReaction = nextReaction,
                    reactionsCount = nextMap,
                )
            } else it
        }.toImmutableList()

        scope.launch(Dispatchers.IO) {
            val res = onReactComment?.invoke(comment, nextReaction)
            withContext(Dispatchers.Main) {
                comments = comments.map {
                    if (it.id == comment.id) (res ?: comment) else it
                }.toImmutableList()
            }
        }
    }

    fun onSelectCommentReaction(comment: PostCommentUiModel, reaction: FeedReaction) {
        val prevLiked = comment.isLiked
        val isSameReaction = prevLiked && (FeedReaction.fromKey(comment.userReaction) == reaction)
        val nextLiked = !isSameReaction
        val nextCount = when {
            isSameReaction -> (comment.likesCount - 1).coerceAtLeast(0L)
            prevLiked -> comment.likesCount
            else -> comment.likesCount + 1
        }
        val nextReaction = if (isSameReaction) null else reaction.key
        val nextMap = buildCommentReactionsMap(
            currentMap = comment.reactionsCount,
            prevReaction = if (prevLiked) (comment.userReaction ?: "heart") else null,
            nextReaction = nextReaction,
        )
        haptics.onHeartReaction(nextLiked)
        comments = comments.map {
            if (it.id == comment.id) {
                it.copy(
                    isLiked = nextLiked,
                    likesCount = nextCount,
                    userReaction = nextReaction,
                    reactionsCount = nextMap,
                )
            } else it
        }.toImmutableList()

        scope.launch(Dispatchers.IO) {
            val res = onReactComment?.invoke(comment, reaction.key)
            withContext(Dispatchers.Main) {
                comments = comments.map {
                    if (it.id == comment.id) (res ?: comment) else it
                }.toImmutableList()
            }
        }
    }

    val displayItems = remember(comments) {
        val result = mutableListOf<Pair<PostCommentUiModel, Int>>()
        val rootComments = comments.filter { it.parentId.isNullOrBlank() || comments.none { c -> c.id == it.parentId } }
        val childCommentsByParent = comments
            .mapNotNull { comment ->
                val pid = comment.parentId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                pid to comment
            }
            .groupBy({ it.first }, { it.second })

        fun addChildren(parentId: String, currentDepth: Int) {
            val children = childCommentsByParent[parentId] ?: return
            for (child in children) {
                result.add(child to currentDepth)
                addChildren(child.id, currentDepth + 1)
            }
        }

        for (root in rootComments) {
            result.add(root to 0)
            addChildren(root.id, 1)
        }
        result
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
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bình luận (${maxOf(post.commentsCount.toInt(), comments.size)})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Bài viết của ${post.authorDisplayName.ifBlank { post.authorUsername }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val closeCommentsInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onDismiss,
                    interactionSource = closeCommentsInteraction,
                    modifier = Modifier.iosPressEffect(
                        interactionSource = closeCommentsInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng bình luận",
                    )
                }
            }

            IosDivider()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 180.dp, max = 380.dp),
            ) {
                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DoffZuckRefreshIndicator(size = 36.dp)
                        }
                    }
                    comments.isEmpty() && diagnosticError != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InlineErrorDiagnosticText(
                                error = diagnosticError,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(onClick = { scope.launch { loadComments(showSpinner = true) } }) {
                                Text("Thử lại")
                            }
                        }
                    }
                    comments.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Chưa có bình luận nào. Hãy gửi lời nhắn đầu tiên!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = displayItems,
                                key = { it.first.id },
                                contentType = { "post_comment" },
                            ) { (comment, depth) ->
                                val startIndent = if (depth > 0) 32.dp else 0.dp

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = startIndent),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .iosPress(
                                                scaleDown = IosPressScale.BUTTON,
                                                enabled = comment.authorId.isNotBlank(),
                                            ) {
                                                haptics.onSegmentTick()
                                                onAuthorClick(comment.authorId)
                                            }
                                            .clip(CircleShape),
                                    ) {
                                        FeedAuthorAvatar(
                                            avatarUrl = comment.authorAvatarUrl,
                                            displayName = comment.authorDisplayName.ifBlank { comment.authorUsername },
                                            imageLoader = imageLoader,
                                            sizeDp = if (depth > 0) 28 else 34,
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = comment.authorDisplayName.ifBlank { comment.authorUsername },
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f, fill = false)
                                                            .iosPress(
                                                                scaleDown = IosPressScale.BUTTON,
                                                                enabled = comment.authorId.isNotBlank(),
                                                            ) {
                                                                haptics.onSegmentTick()
                                                                onAuthorClick(comment.authorId)
                                                            },
                                                    )
                                                    if (comment.authorIsVerifiedRealUser) {
                                                        VerifiedRealUserBadge(compact = true)
                                                    }
                                                }
                                                val trimmedContent = comment.content.trim()
                                                if (trimmedContent.startsWith("[img]")) {
                                                    val mediaPath = trimmedContent.removePrefix("[img]").trim()
                                                    AsyncImage(
                                                        model = resolveFeedImageModel(mediaPath),
                                                        imageLoader = imageLoader,
                                                        contentDescription = "Ảnh / GIF bình luận",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(max = 220.dp)
                                                            .clip(RoundedCornerShape(12.dp)),
                                                    )
                                                } else {
                                                    Text(
                                                        text = comment.content,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                                val commentTimeLabel = comment.relativeTimeLabel.ifBlank {
                                                    remember(comment.createdAt) {
                                                        uniffi.soullink_core.formatRelativeTimeViShared(comment.createdAt)
                                                    }
                                                }
                                                Text(
                                                    text = "@${comment.authorUsername} · $commentTimeLabel",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        // Actions row: Thích (tap/long-press + drag) + Trả lời + Reaction count badge
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(start = 6.dp),
                                        ) {
                                            ReactionButton(
                                                reactionKey = comment.userReaction,
                                                isReacted = comment.isLiked,
                                                reactionsCount = comment.reactionsCount,
                                                totalCount = comment.likesCount,
                                                defaultHeartColor = MaterialTheme.colorScheme.primary,
                                                onQuickTap = { onToggleCommentLike(comment) },
                                                onReactionSelect = { reaction ->
                                                    onSelectCommentReaction(comment, reaction)
                                                },
                                                compact = true,
                                                showSummaryCluster = false,
                                            )

                                            Text(
                                                text = "Trả lời",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .iosPress(
                                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                                    ) {
                                                        haptics.onSegmentTick()
                                                        replyingToComment = comment
                                                    }
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )

                                            if (comment.likesCount > 0) {
                                                val topCommentEmojis = remember(comment.reactionsCount, comment.userReaction) {
                                                    FeedReaction.topReactionEmojis(
                                                        reactionsCount = comment.reactionsCount,
                                                        fallbackReaction = comment.userReaction,
                                                        maxCount = 3,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.weight(1f))
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    modifier = Modifier.padding(end = 4.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy((-3).dp),
                                                        ) {
                                                            topCommentEmojis.forEach { emoji ->
                                                                Text(text = emoji, fontSize = 11.sp)
                                                            }
                                                        }
                                                        Text(
                                                            text = "${comment.likesCount}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (diagnosticError != null && comments.isNotEmpty()) {
                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            IosDivider()

            AnimatedVisibility(visible = replyingToComment != null) {
                replyingToComment?.let { target ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Đang trả lời @${target.authorDisplayName.ifBlank { target.authorUsername }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { replyingToComment = null },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Hủy trả lời",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = activeMentionRangeAndQuery != null && mentionSuggestions.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                    ) {
                        items(
                            items = mentionSuggestions,
                            key = { "mention_${it.userId}" },
                        ) { friend ->
                            val cleanHandle = friend.username.trim().removePrefix("@")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.onSegmentTick()
                                        val atPos = activeMentionRangeAndQuery?.first ?: return@clickable
                                        val curText = commentDraftField.text
                                        val cursor = commentDraftField.selection.start.coerceIn(0, curText.length)
                                        val safeAt = atPos.coerceIn(0, cursor)
                                        val inserted = "@$cleanHandle "
                                        val nextText = curText.substring(0, safeAt) +
                                            inserted +
                                            curText.substring(cursor)
                                        val nextCursor = safeAt + inserted.length
                                        commentDraftField = TextFieldValue(
                                            text = nextText,
                                            selection = TextRange(nextCursor),
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = friend.avatarUrl,
                                    displayName = friend.displayName,
                                    imageLoader = imageLoader,
                                    sizeDp = 32,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = friend.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "@$cleanHandle",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val commentReceiveContentListener = remember(isSending) {
                ReceiveContentListener { transferableContent ->
                    if (!transferableContent.hasMediaType(MediaType.Image)) {
                        return@ReceiveContentListener transferableContent
                    }
                    transferableContent.consume { item ->
                        val uri = item.uri
                        if (uri != null) {
                            submitCommentMedia(uri)
                            true
                        } else {
                            false
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = commentDraftField,
                    onValueChange = { commentDraftField = it },
                    placeholder = {
                        val replyTarget = replyingToComment
                        Text(
                            if (replyTarget != null) {
                                "Trả lời @${replyTarget.authorDisplayName.ifBlank { replyTarget.authorUsername }}..."
                            } else {
                                "Viết bình luận... (gõ @ để nhắc bạn bè)"
                            }
                        )
                    },
                    enabled = !isSending,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (!isSending && commentDraftField.text.isNotBlank()) {
                                submitComment()
                            }
                        },
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .contentReceiver(commentReceiveContentListener),
                )
                val sendCommentInteraction = remember { MutableInteractionSource() }
                FilledIconButton(
                    onClick = { submitComment() },
                    enabled = !isSending && commentDraftField.text.isNotBlank(),
                    interactionSource = sendCommentInteraction,
                    modifier = Modifier
                        .size(46.dp)
                        .iosPressEffect(
                            interactionSource = sendCommentInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            enabled = !isSending && commentDraftField.text.isNotBlank(),
                        ),
                ) {
                    if (isSending) {
                        MeyinLoadingIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Gửi bình luận",
                        )
                    }
                }
            }
        }
    }
}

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
private fun findMostVisibleVideoPostId(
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

private fun saveImageBytesToGallery(context: Context, bytes: ByteArray) {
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
private fun QuickActionsHeaderButton(
    onOpenTextComposer: () -> Unit,
    onPickPostImage: () -> Unit,
    onPickPostVideo: () -> Unit,
    onOpenPostCamera: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    var isQuickActionMenuOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = { isQuickActionMenuOpen = true },
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Đăng bài",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        DropdownMenu(
            expanded = isQuickActionMenuOpen,
            onDismissRequest = { isQuickActionMenuOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(18.dp),
        ) {
            DropdownMenuItem(
                text = { Text("Đăng trạng thái / Văn bản", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onOpenTextComposer()
                },
            )
            DropdownMenuItem(
                text = { Text("Đăng Ảnh", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onPickPostImage()
                },
            )
            DropdownMenuItem(
                text = { Text("Đăng Video", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onPickPostVideo()
                },
            )
            DropdownMenuItem(
                text = { Text("Mở Camera", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onOpenPostCamera()
                },
            )
        }
    }
}

@Composable
private fun SearchHeaderButton(
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Tìm kiếm",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

private enum class FeedDrawerFilter(val label: String) {
    RECOMMENDED("Đề xuất"),
    NEARBY("Khu vực"),
    FRIENDS("Bạn bè"),
}

@Composable
private fun FeedMenuHeaderButton(
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Mở menu Trang chủ",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun FeedHomeNavigationDrawerSheet(
    activeFeedMode: HomeFeedMode,
    filterFriendsOnly: Boolean,
    bottomInsetPadding: androidx.compose.ui.unit.Dp,
    onOpenMusicPlayer: () -> Unit,
    onSelectFeedFilter: (FeedDrawerFilter) -> Unit,
    onOpenSavedPosts: () -> Unit,
    onOpenNearbyFriends: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenCoupleSubScreen: () -> Unit,
    onClearCoilImageCache: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val mediaState by DozMediaPlaybackController.state.collectAsState()
    val isDarkDrawer = LocalLiquidGlassDarkTheme.current
    val drawerBg = if (isDarkDrawer) OledBg else MaterialTheme.colorScheme.background
    val drawerCard = if (isDarkDrawer) IosCardBg else MaterialTheme.colorScheme.surface
    val drawerBorder = if (isDarkDrawer) oledBorder else MaterialTheme.colorScheme.outlineVariant
    val drawerFg = MaterialTheme.colorScheme.onSurface
    val drawerSecondaryFg = MaterialTheme.colorScheme.onSurfaceVariant
    val currentFilter = when {
        filterFriendsOnly -> FeedDrawerFilter.FRIENDS
        activeFeedMode == HomeFeedMode.NEARBY -> FeedDrawerFilter.NEARBY
        else -> FeedDrawerFilter.RECOMMENDED
    }

    ModalDrawerSheet(
        drawerContainerColor = drawerBg,
        drawerContentColor = drawerFg,
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
        modifier = Modifier
            .width(304.dp)
            .border(
                width = 0.5.dp,
                color = drawerBorder,
                shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .padding(bottom = bottomInsetPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Meyin",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = drawerFg,
                )
                Text(
                    text = "Menu Trang chủ",
                    style = MaterialTheme.typography.bodySmall,
                    color = drawerSecondaryFg,
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = drawerBorder)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.MusicNote,
                title = "Nghe nhạc",
                subtitle = if (mediaState.isActive && mediaState.title.isNotBlank()) {
                    "Đang phát: ${mediaState.title}"
                } else {
                    "Tối đa 320kbps • Phát nền"
                },
                onClick = {
                    haptics.onSegmentTick()
                    onOpenMusicPlayer()
                },
            )

            Surface(
                color = drawerCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(0.5.dp, drawerBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = drawerFg,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Lọc bảng tin",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = drawerFg,
                        )
                    }
                    IosSegmentedControl(
                        options = FeedDrawerFilter.entries.map { it.label },
                        selectedIndex = FeedDrawerFilter.entries.indexOf(currentFilter).coerceAtLeast(0),
                        onSelect = { idx ->
                            val option = FeedDrawerFilter.entries.getOrNull(idx) ?: return@IosSegmentedControl
                            haptics.onSegmentTick()
                            onSelectFeedFilter(option)
                        },
                        height = 36.dp,
                        cornerRadius = 10.dp,
                    )
                }
            }

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Storefront,
                title = "Cửa hàng",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenStore()
                },
            )

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Bookmark,
                title = "Bài viết đã lưu",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenSavedPosts()
                },
            )

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Explore,
                title = "Tìm bạn quanh đây",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenNearbyFriends()
                },
            )

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Favorite,
                title = "Couple & Hẹn hò",
                iconTint = Color(0xFFF43F5E),
                onClick = {
                    haptics.onSegmentTick()
                    onOpenCoupleSubScreen()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerBorder)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.DeleteSweep,
                title = "Dọn bộ nhớ đệm",
                subtitle = "Giải phóng cache ảnh tạm Coil",
                onClick = {
                    haptics.onSegmentTick()
                    onClearCoilImageCache()
                },
            )
        }
    }
}

@Composable
private fun FeedDrawerMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    val isDarkDrawer = LocalLiquidGlassDarkTheme.current
    val rowBg = if (isDarkDrawer) IosCardBg else MaterialTheme.colorScheme.surface
    val rowBorder = if (isDarkDrawer) oledBorder else MaterialTheme.colorScheme.outlineVariant
    val rowFg = MaterialTheme.colorScheme.onSurface
    val rowSubFg = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = rowBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.5.dp, rowBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint ?: rowFg,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = rowFg,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = rowSubFg,
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF6E6E73),
            )
        }
    }
}

/**
 * Thẻ tiến trình nổi toàn cục (Global Upload Banner) hiển thị ngay dưới header Trang chủ (và trong Nhóm),
 * cho phép người dùng tự do lướt Feed, xem Story hay nhắn tin trong khi video đang nén & tải lên ở nền.
 */
@Composable
internal fun GlobalVideoUploadBanner(
    state: GlobalVideoUploadState,
    motionState: LiquidGlassMotionState,
    onRetry: () -> Unit,
    onCancelOrDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is GlobalVideoUploadState.Idle) return

    val isError = state is GlobalVideoUploadState.Failed
    val isSuccess = state is GlobalVideoUploadState.Success
    val tint = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f)
        isSuccess -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    }

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        tintColor = tint,
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (state) {
                is GlobalVideoUploadState.Compressing -> {
                    val pct = state.progressPercent.coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Đang xuất & nén ${state.title} ($pct%)...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Bạn có thể tiếp tục lướt bảng tin hoặc nhắn tin bình thường",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = onCancelOrDismiss,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Hủy", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }

                is GlobalVideoUploadState.Uploading -> {
                    val pct = state.progressPercent.coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Đang tải ${state.title} lên ($pct%)...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Tiến trình nền đang chạy — có thể chuyển tab tự do",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = onCancelOrDismiss,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Hủy", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }

                is GlobalVideoUploadState.Success -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Đã đăng ${state.kind.label} thành công!",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = onCancelOrDismiss,
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng thông báo",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                is GlobalVideoUploadState.Failed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Không thể đăng ${state.kind.label}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.errorMsg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onCancelOrDismiss) {
                            Text("Hủy")
                        }
                        if (state.canRetry) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = onRetry,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Thử lại", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                GlobalVideoUploadState.Idle -> Unit
            }
        }
    }
}

internal const val POST_SHARE_MARKER = "\u200B__SL_POST_SHARE__:"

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
                placeholder = { Text("Tìm bạn bè theo tên hoặc @handle...") },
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

private enum class FriendsManageTab(val label: String) {
    REQUESTS("Lời mời"),
    FRIENDS("Bạn bè"),
    DISCOVER("Tìm bạn mới"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendsManagementBottomSheet(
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
                        placeholder = { Text("Lọc bạn bè theo tên hoặc @handle...") },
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
                            placeholder = { Text("Tìm bạn mới theo tên hoặc @handle...") },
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

@Composable
private fun FeedLiveRoomsTabSection(
    rooms: List<com.soullink.android.ui.model.LiveRoomUiModel>,
    isLoading: Boolean,
    imageLoader: ImageLoader,
    onRefresh: () -> Unit,
    onStartLiveClick: () -> Unit,
    onJoinRoom: (com.soullink.android.ui.model.LiveRoomUiModel) -> Unit,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val bgCard = if (isDark) Color(0xFF0E0E0E) else Color(0xFFF5F5F7)
    val borderColor = if (isDark) Color(0xFF1F1F1F) else Color(0xFFE2E2E8)
    val titleColor = if (isDark) Color.White else Color.Black
    val mutedColor = Color(0xFF8E8E93)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = bgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Phát video trực tiếp",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                    )
                    Text(
                        text = "Chia sẻ khoảnh khắc real-time với bạn bè",
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                    )
                }
                Button(
                    onClick = onStartLiveClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Bắt đầu phát Live", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (isLoading && rooms.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                MeyinLoadingIndicator(color = Color(0xFFFF3B30), strokeWidth = 2.dp)
            }
        } else if (rooms.isEmpty()) {
            Surface(
                color = bgCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color(0xFFFF3B30),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Hiện chưa có ai đang phát trực tiếp",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Hãy là người đầu tiên mở phòng Live ngay bây giờ!",
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onRefresh, border = BorderStroke(1.dp, borderColor)) {
                            Text("Làm mới", color = titleColor)
                        }
                        Button(
                            onClick = onStartLiveClick,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                        ) {
                            Text("Phát Live ngay", color = Color.White)
                        }
                    }
                }
            }
        } else {
            rooms.forEach { room ->
                Surface(
                    onClick = { onJoinRoom(room) },
                    color = bgCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = room.hostAvatarUrl,
                            displayName = room.hostDisplayName.ifBlank { room.hostUsername },
                            imageLoader = imageLoader,
                            sizeDp = 44,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    color = Color(0xFFFF3B30),
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = room.hostDisplayName.ifBlank { room.hostUsername },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = room.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = titleColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = mutedColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "${room.viewerCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = mutedColor,
                            )
                        }
                    }
                }
            }
        }
    }
}
