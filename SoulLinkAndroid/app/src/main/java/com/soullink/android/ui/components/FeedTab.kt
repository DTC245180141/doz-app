@file:OptIn(ExperimentalMaterial3Api::class)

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
    var isFeedVideoPlaying by remember { mutableStateOf(false) }
    var feedVideoPlaybackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isFeedVideoIdleReleased by remember { mutableStateOf(false) }
    var feedInteractionNonce by remember { mutableIntStateOf(0) }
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
        isFeedVideoPlaying = false
        feedVideoPlaybackState = Player.STATE_IDLE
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

    LaunchedEffect(activeVideoPostId) {
        if (isFeedVideoIdleReleased) {
            isFeedVideoIdleReleased = false
        }
        feedInteractionNonce += 1
    }

    MeyinVideoInactivityCheck(
        isScreenActive = isLifecycleActive && !isModalOverlayOpen && !showLiveTab,
        isVideoVisible = activeVideoPostId != null && !isFeedVideoIdleReleased,
        isVideoPlaying = isFeedVideoPlaying,
        isVideoPausedOrStopped = isFeedVideoManuallyPaused ||
            feedVideoPlaybackState == Player.STATE_ENDED ||
            feedVideoPlaybackState == Player.STATE_IDLE ||
            (!isFeedVideoPlaying && !isFeedVideoBuffering),
        interactionResetKey = Triple(
            activeVideoPostId,
            feedListState.firstVisibleItemIndex,
            feedInteractionNonce,
        ),
        onIdleRelease = {
            isFeedVideoIdleReleased = true
            isFeedVideoPlaying = false
            isFeedVideoManuallyPaused = true
            releaseActiveFeedExoPlayer(savePosition = true)
            clearWindowKeepScreenOn(context)
        },
        onContinueWatching = {
            feedInteractionNonce += 1
        },
    )

    LaunchedEffect(activeVideoPostId, videoUrlsByPostId, isPlaybackSuppressed, feedVideoRetryNonce, isFeedVideoIdleReleased) {
        val targetId = activeVideoPostId
        val targetUrl = targetId?.let { videoUrlsByPostId[it] }

        if (targetId == null || targetUrl.isNullOrBlank()) {
            isFeedVideoManuallyPaused = false
            feedVideoErrorMessage = null
            releaseActiveFeedExoPlayer(savePosition = false)
            return@LaunchedEffect
        }

        if (isPlaybackSuppressed || isFeedVideoIdleReleased) {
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
                    feedVideoPlaybackState = playbackState
                    isFeedVideoBuffering = playbackState == Player.STATE_BUFFERING
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    if (activeFeedExoPlayer !== player) return
                    isFeedVideoPlaying = playing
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
                                logTag = "MeyinFeedVideo",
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
                            "MeyinFeedVideo",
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
                            "MeyinFeedVideo",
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
                        "MeyinFeedVideo",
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

    var lastPublishClickElapsedMs by remember { mutableStateOf(0L) }
    fun publishPost() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastPublishClickElapsedMs < 600L) return
        if (stateViewModel.isPublishingFeedPost || MediaTaskCoordinator.isVideoUploadInProgress()) return
        lastPublishClickElapsedMs = now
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

    val postUploadProgressPercent: Int? = when (val st = globalUploadState) {
        is GlobalVideoUploadState.Compressing ->
            if (st.kind == BackgroundMediaJobKind.FEED_POST) st.progressPercent.coerceIn(0, 100) else null
        is GlobalVideoUploadState.Uploading ->
            if (st.kind == BackgroundMediaJobKind.FEED_POST) st.progressPercent.coerceIn(0, 100) else null
        else -> null
    }
    val postUploadProgress: Float? = postUploadProgressPercent?.let { it / 100f }
    val isPostUploadingOrPublishing = isPublishing || postUploadProgress != null
    val compactUploadStatusLine: String? = when (val st = globalUploadState) {
        is GlobalVideoUploadState.Compressing ->
            "Đang xử lý & đăng video (${st.progressPercent.coerceIn(0, 100)}%)... Vui lòng không thoát ứng dụng"
        is GlobalVideoUploadState.Uploading ->
            "Đang xử lý & đăng video (${st.progressPercent.coerceIn(0, 100)}%)... Vui lòng không thoát ứng dụng"
        else -> null
    }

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
                    MediaTaskCoordinator.dismissSuccessBannerIfMatching(current.taskId)
                }
                BackgroundMediaJobKind.STORY -> {
                    stateViewModel.hasLoadedArchiveOnce = false
                    haptics.onPinUnlockSuccess()
                    refreshStories()
                    MediaTaskCoordinator.dismissSuccessBannerIfMatching(current.taskId)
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
    val feedHeaderBgColorState = animateColorAsState(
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
    val feedHeaderBorderColorState = animateColorAsState(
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
    var showCacheManagerSheet by remember { mutableStateOf(false) }
    var cacheSizeLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(feedDrawerState.currentValue, feedDrawerState.isAnimationRunning) {
        if (feedDrawerState.currentValue == DrawerValue.Open && !feedDrawerState.isAnimationRunning) {
            val snapshot = scanMeyinCacheSnapshot(context)
            cacheSizeLabel = formatMeyinCacheSize(snapshot.totalBytes)
        }
    }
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
                cacheSizeLabel = cacheSizeLabel,
                onClearCoilImageCache = {
                    scope.launch {
                        feedDrawerState.close()
                        showCacheManagerSheet = true
                    }
                },
            )
        },
    ) {
        if (showCacheManagerSheet) {
            MeyinCacheManagerSheet(
                imageLoaders = listOf(feedImageLoader, imageLoader),
                onCacheUpdated = { totalBytes ->
                    cacheSizeLabel = formatMeyinCacheSize(totalBytes)
                },
                onDismiss = { showCacheManagerSheet = false },
            )
        }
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
            .background(feedBgColor)
            .meyinInactivityTouchObserver { feedInteractionNonce += 1 },
    ) {
        // Compact iOS OLED header that smoothly transitions to frosted glass when scrolled
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind { drawRect(color = feedHeaderBgColorState.value) }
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

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .drawBehind { drawRect(color = feedHeaderBorderColorState.value) },
            )

            if (!compactUploadStatusLine.isNullOrBlank()) {
                Text(
                    text = compactUploadStatusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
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
                        feedInteractionNonce += 1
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
                            } else if (isFeedVideoIdleReleased) {
                                isFeedVideoIdleReleased = false
                                isFeedVideoManuallyPaused = false
                                feedVideoRetryNonce += 1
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
                        feedInteractionNonce += 1
                        if (isActiveVideo) {
                            isFeedVideoIdleReleased = false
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
            isPublishing = isPostUploadingOrPublishing,
            publishProgress = postUploadProgress ?: publishProgress,
            publishButtonLabel = compactUploadStatusLine ?: publishButtonLabel,
            statusMessage = compactUploadStatusLine ?: statusMessage,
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

