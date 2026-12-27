package com.soullink.android.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.soullink.android.service.DozMediaPlaybackController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.FeedTracker
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.glass.LiquidGlassContainer
import com.soullink.android.ui.theme.glass.LiquidGlassSurfaceTier
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.LocalLiquidGlassTokens
import com.soullink.android.ui.theme.glass.liquidGlassTokens
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.roundToInt

private const val FULLSCREEN_VIDEO_TAG = "MeyinFullScreenVideo"
private const val SEEK_STEP_MS = 10_000L

/**
 * Trình xem video toàn màn hình Edge-to-Edge:
 * - Tận dụng lại `feed_media_cache` ([SimpleCache] + [CacheDataSource.Factory]) từ Trang chủ
 *   để phát ngay lập tức từ đúng giây [initialPositionMs] đang xem dở.
 * - Ẩn thanh trạng thái hệ thống qua [WindowInsetsControllerCompat] và hiển thị trọn khung hình (`RESIZE_MODE_FIT`).
 * - Hỗ trợ chạm 1 lần ẩn/hiện điều khiển, chạm đúp trái/phải tua -10s/+10s, Slider `mm:ss / mm:ss`,
 *   Play/Pause, Mute/Unmute, vuốt dọc xuống hoặc bấm X để thoát và đồng bộ giây về Feed,
 *   cùng nút Xóa trên TopBar cho bài viết chính chủ.
 */
@OptIn(UnstableApi::class)
@Composable
fun FullScreenVideoViewer(
    post: FeedPostUiModel,
    videoUrl: String,
    initialPositionMs: Long,
    isOwnPost: Boolean,
    isDeletingPost: Boolean,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onToggleLike: (() -> Unit)? = null,
    onToggleBookmark: (() -> Unit)? = null,
    onDeletePost: suspend () -> Result<Unit>,
    onDismiss: (lastPositionMs: Long) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playbackStateCode by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isIdleReleased by remember { mutableStateOf(false) }
    val inactivityTracker = rememberMeyinInactivityTracker()
    var isMuted by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    var isDownloadingVideo by remember(post.id) { mutableStateOf(false) }
    var downloadProgress by remember(post.id) { mutableStateOf<Float?>(null) }
    var downloadDiagnosticError by remember(post.id) { mutableStateOf<AppDiagnosticError?>(null) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var isLongPressSeeking by remember { mutableStateOf(false) }
    var localLiked by remember(post.id, post.isLiked) { mutableStateOf(post.isLiked) }
    var localLikesCount by remember(post.id, post.likesCount) { mutableLongStateOf(post.likesCount) }

    var dismissOffsetY by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    var preferSoftwareDecoder by remember(videoUrl) { mutableStateOf(false) }

    val player = remember(context, engine, videoUrl, preferSoftwareDecoder, isIdleReleased) {
        if (isIdleReleased) {
            null
        } else {
            VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                useFeedDiskCache = true,
                preferSoftwareDecoders = preferSoftwareDecoder,
            ).apply {
                repeatMode = Player.REPEAT_MODE_ONE
                VideoProcessor.applyVideoAudioFocus(this, isMuted = isMuted)
            }
        }
    }

    DisposableEffect(player) {
        onDispose {
            if (player != null) {
                runCatching { player.stop() }
                runCatching { player.release() }
            }
        }
    }

    fun dismissWithSync() {
        val pos = player?.let { p ->
            runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
        } ?: currentPositionMs
        onDismiss(pos)
    }

    // Ẩn system bars khi xem toàn màn hình, cho phép xoay ngang khi xem full-screen và khôi phục portrait khi thoát
    DisposableEffect(view) {
        val hostActivity = context.findHostActivity()
        val previousOrientation = hostActivity?.requestedOrientation
        hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR

        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        val targetWindow = dialogWindow ?: hostActivity?.window
        val controller = targetWindow?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.let {
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.let {
                it.show(WindowInsetsCompat.Type.systemBars())
                if (previousBehavior != null) {
                    it.systemBarsBehavior = previousBehavior
                }
            }
            if (hostActivity != null && previousOrientation != null) {
                hostActivity.requestedOrientation = previousOrientation
            }
        }
    }

    DisposableEffect(player, videoUrl) {
        val activePlayer = player ?: return@DisposableEffect onDispose {}
        var audioFallbackAttempted = false
        var signedUrlRetryCount = 0
        var activeSignedUrl = videoUrl
        var isDisposed = false
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                playbackStateCode = playbackState
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = activePlayer.duration
                if (dur > 0L) {
                    durationMs = dur
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && !isMuted) {
                    DozMediaPlaybackController.pauseIfPlaying()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!audioFallbackAttempted && VideoProcessor.isAudioDecodingError(error)) {
                    audioFallbackAttempted = true
                    if (VideoProcessor.tryDisableAudioTrackAndReprepare(activePlayer, FULLSCREEN_VIDEO_TAG, videoUrl, error)) {
                        playbackError = null
                        isBuffering = true
                        return
                    }
                }
                if (!preferSoftwareDecoder && VideoProcessor.isVideoDecodingError(error)) {
                    Log.w(
                        FULLSCREEN_VIDEO_TAG,
                        "Hardware video decoder failed (${error.errorCodeName}) in full-screen [${videoUrl.substringBefore('?')}]; falling back to standard Android software decoder",
                        error,
                    )
                    currentPositionMs = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
                    playbackError = null
                    isBuffering = true
                    preferSoftwareDecoder = true
                    return
                }
                if (MediaSignedUrlRefresher.isHttp403Error(error) &&
                    signedUrlRetryCount < MediaSignedUrlRefresher.MAX_SIGNED_URL_RETRIES
                ) {
                    signedUrlRetryCount += 1
                    playbackError = null
                    isBuffering = true
                    MediaSignedUrlRefresher.retryPlaybackWithRefreshedSignedUrl(
                        context = context,
                        engine = engine,
                        player = activePlayer,
                        currentUrl = activeSignedUrl,
                        isStillActive = { !isDisposed },
                        onRefreshed = { newUrl -> activeSignedUrl = newUrl },
                        onFailed = {
                            isBuffering = false
                            playbackError = "Liên kết video đã hết hạn. Chạm để thử lại."
                        },
                    )
                    return
                }
                if (VideoProcessor.isVideoNotFoundError(error)) {
                    Log.w(FULLSCREEN_VIDEO_TAG, "Video toàn màn hình trả về 404/410 [$videoUrl]: ${error.message}")
                    isBuffering = false
                    playbackError = "Video này không còn tồn tại hoặc đã bị xóa"
                    return
                }
                Log.e(
                    FULLSCREEN_VIDEO_TAG,
                    "Lỗi phát video toàn màn hình (mã=${error.errorCodeName}): ${error.message}",
                    error,
                )
                isBuffering = false
                playbackError = "Không thể phát video (${error.errorCodeName}). Chạm để thử lại."
            }
        }
        activePlayer.addListener(listener)
        activePlayer.setMediaItem(MediaItem.fromUri(videoUrl))
        val seekTargetMs = if (currentPositionMs > 0L) currentPositionMs else initialPositionMs
        if (seekTargetMs > 0L) {
            activePlayer.seekTo(seekTargetMs)
        }
        VideoProcessor.applyVideoAudioFocus(activePlayer, isMuted = isMuted)
        if (!isMuted) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
        activePlayer.prepare()
        activePlayer.playWhenReady = true

        onDispose {
            isDisposed = true
            activePlayer.removeListener(listener)
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                player?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(player, isMuted) {
        val activePlayer = player ?: return@LaunchedEffect
        VideoProcessor.applyVideoAudioFocus(activePlayer, isMuted = isMuted)
        if (!isMuted && (activePlayer.isPlaying || activePlayer.playWhenReady)) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
    }

    // Chỉ đồng bộ currentPosition & duration khi hiện controls hoặc đang kéo tua (tránh recompose toàn màn hình khi đang phát)
    LaunchedEffect(player, isPlaying, isScrubbing, showControls) {
        val activePlayer = player ?: return@LaunchedEffect
        val initialDur = activePlayer.duration
        if (initialDur > 0L) {
            durationMs = initialDur
        }
        if (!isScrubbing && (showControls || !isPlaying)) {
            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
        }
        while (isPlaying && !isScrubbing && showControls) {
            delay(VIDEO_PROGRESS_POLL_INTERVAL_MS)
            val dur = activePlayer.duration
            if (dur > 0L) {
                durationMs = dur
            }
            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
        }
    }

    MeyinVideoInactivityCheck(
        isScreenActive = true,
        isVideoVisible = !isIdleReleased,
        isVideoPlaying = isPlaying,
        isVideoPausedOrStopped = playbackStateCode == Player.STATE_ENDED ||
            playbackStateCode == Player.STATE_IDLE ||
            (!isPlaying && !isBuffering),
        tracker = inactivityTracker,
        onIdleRelease = {
            currentPositionMs = player?.let { p ->
                runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
            } ?: currentPositionMs
            isIdleReleased = true
            isPlaying = false
            playbackStateCode = Player.STATE_IDLE
            clearWindowKeepScreenOn(context)
        },
        onContinueWatching = {
            inactivityTracker.notifyInteraction()
        },
    )

    // Tự động ẩn thanh điều khiển sau 2.5 giây khi video đang phát
    LaunchedEffect(showControls, isPlaying, isScrubbing, showDeleteConfirm) {
        if (showControls && isPlaying && !isScrubbing && !showDeleteConfirm) {
            delay(VIDEO_CONTROLS_AUTO_HIDE_MS)
            showControls = false
        }
    }

    Dialog(
        onDismissRequest = { dismissWithSync() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
        val viewerMotionState = rememberLiquidGlassMotionState()
        val darkViewerTokens = remember { liquidGlassTokens(isDark = true) }
        CompositionLocalProvider(
            LocalLiquidGlassDarkTheme provides true,
            LocalLiquidGlassTokens provides darkViewerTokens,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onSizeChanged { containerSize = it }
                    .meyinInactivityTouchObserver(inactivityTracker),
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = dismissOffsetY
                        val dragFade = (dismissOffsetY / 720f).coerceIn(0f, 0.45f)
                        alpha = 1f - dragFade
                    }
                    .pointerInput(dismissThresholdPx) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { change, dragAmount ->
                                if (isLongPressSeeking) return@detectVerticalDragGestures
                                change.consume()
                                dismissOffsetY = (dismissOffsetY + dragAmount).coerceAtLeast(0f)
                            },
                            onDragEnd = {
                                if (isLongPressSeeking) return@detectVerticalDragGestures
                                if (dismissOffsetY >= dismissThresholdPx) {
                                    dismissWithSync()
                                } else {
                                    scope.launch {
                                        animate(
                                            initialValue = dismissOffsetY,
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        ) { value, _ ->
                                            dismissOffsetY = value
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    animate(
                                        initialValue = dismissOffsetY,
                                        targetValue = 0f,
                                    ) { value, _ ->
                                        dismissOffsetY = value
                                    }
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (player != null) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                useController = false
                                isClickable = false
                                isFocusable = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                keepScreenOn = !isIdleReleased
                                this.player = player
                            }
                        },
                        update = { pv ->
                            if (pv.player !== player) {
                                pv.player = player
                            }
                            pv.keepScreenOn = !isIdleReleased
                        },
                        onRelease = { pv ->
                            pv.keepScreenOn = false
                            pv.player = null
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    SmartVideoGestureOverlay(
                        player = player,
                        enabled = playbackError == null,
                        durationMs = durationMs.coerceAtLeast(0L),
                        onSingleTap = {
                            haptics.onSegmentTick()
                            inactivityTracker.notifyInteraction()
                            showControls = true
                            if (player.isPlaying) {
                                player.pause()
                            } else {
                                player.playWhenReady = true
                                player.play()
                            }
                        },
                        onMultiTapLike = {
                            inactivityTracker.notifyInteraction()
                            if (onToggleLike != null && !localLiked) {
                                localLiked = true
                                localLikesCount += 1
                                onToggleLike()
                            }
                        },
                        heartSize = 88.dp,
                        pillTopPadding = 84.dp,
                        onLongPressSeekActiveChanged = { active ->
                            isLongPressSeeking = active
                        },
                        onSeekPositionUpdated = { pos ->
                            if (!isScrubbing) {
                                currentPositionMs = pos
                            }
                        },
                        modifier = Modifier.zIndex(2f),
                    )
                }
            }

            // Trạng thái đang tải đệm hoặc lỗi nguồn phát
            val currentPlaybackError = playbackError
            if (currentPlaybackError != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(18.dp),
                    ) {
                        Text(
                            text = currentPlaybackError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                        TextButton(
                            onClick = {
                                inactivityTracker.notifyInteraction()
                                playbackError = null
                                isBuffering = true
                                if (isIdleReleased) {
                                    isIdleReleased = false
                                } else {
                                    player?.stop()
                                    player?.setMediaItem(MediaItem.fromUri(videoUrl))
                                    player?.prepare()
                                    player?.playWhenReady = true
                                }
                            },
                        ) {
                            Text("Thử lại", color = Color.White)
                        }
                    }
                }
            } else if (isBuffering) {
                MeyinLoadingIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(42.dp),
                )
            }

            // Nút Play / Pause ở chính giữa (Kính lỏng nổi)
            AnimatedVisibility(
                visible = (showControls || !isPlaying) && !isBuffering && playbackError == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .zIndex(4f),
            ) {
                LiquidGlassContainer(
                    shape = CircleShape,
                    surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
                    enableMirrorSwipe = false,
                    useBackdropBlur = true,
                    contentColor = Color.White,
                    modifier = Modifier.size(68.dp),
                ) {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            inactivityTracker.notifyInteraction()
                            val activePlayer = player
                            if (activePlayer == null) {
                                isIdleReleased = false
                                isBuffering = true
                            } else if (activePlayer.isPlaying) {
                                activePlayer.pause()
                            } else {
                                activePlayer.playWhenReady = true
                                activePlayer.play()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Tạm dừng" else "Phát tiếp",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }

            // Thanh TopBar kính lỏng: Thông tin tác giả + Nút Xóa (nếu chính chủ) + Nút Đóng (X)
            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .zIndex(5f),
            ) {
                LiquidGlassContainer(
                    shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                    surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
                    enableMirrorSwipe = false,
                    motionState = viewerMotionState,
                    useBackdropBlur = true,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            )
                        }

                        if (isOwnPost) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    player?.pause()
                                    deleteErrorMessage = null
                                    showDeleteConfirm = true
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .zIndex(6f),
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
                                        contentDescription = "Xóa video",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                dismissWithSync()
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Đóng trình xem video",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Thanh điều khiển phía dưới kính lỏng: Nội dung bài + Slider tua `mm:ss / mm:ss` + Mute/Unmute
            InlineErrorDiagnosticText(
                error = downloadDiagnosticError,
                onDismiss = { downloadDiagnosticError = null },
            )

            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .zIndex(5f),
            ) {
                LiquidGlassContainer(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
                    enableMirrorSwipe = false,
                    motionState = viewerMotionState,
                    useBackdropBlur = true,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                    if (post.content.isNotBlank()) {
                        Text(
                            text = post.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    val displayPosMs = if (isScrubbing) scrubPositionMs else currentPositionMs
                    val safeDurationMs = durationMs.coerceAtLeast(0L)

                    VideoSeekSlider(
                        displayPositionMs = displayPosMs,
                        durationMs = safeDurationMs,
                        onScrubbingChange = { nextPos ->
                            isScrubbing = true
                            scrubPositionMs = nextPos
                        },
                        onScrubFinished = {
                            inactivityTracker.notifyInteraction()
                            if (safeDurationMs > 0L) {
                                player?.seekTo(scrubPositionMs)
                                currentPositionMs = scrubPositionMs
                            }
                            isScrubbing = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatProgressFractionText(displayPosMs, safeDurationMs),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (onToggleLike != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            val prev = localLiked
                                            localLiked = !prev
                                            localLikesCount = if (prev) {
                                                (localLikesCount - 1).coerceAtLeast(0L)
                                            } else {
                                                localLikesCount + 1
                                            }
                                            onToggleLike()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (localLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = "Thả tim video",
                                        tint = if (localLiked) Color(0xFFF43F5E) else Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "$localLikesCount",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                    )
                                }
                            }

                            if (onToggleBookmark != null) {
                                var localBookmarked by remember(post.id, post.isBookmarked) {
                                    mutableStateOf(post.isBookmarked)
                                }
                                IconButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        localBookmarked = !localBookmarked
                                        onToggleBookmark()
                                    },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (localBookmarked) {
                                                    Color(0xFFF43F5E).copy(alpha = 0.28f)
                                                } else {
                                                    Color.White.copy(alpha = 0.16f)
                                                }
                                            ),
                                    ) {
                                        Icon(
                                            imageVector = if (localBookmarked) {
                                                Icons.Rounded.Bookmark
                                            } else {
                                                Icons.Rounded.BookmarkBorder
                                            },
                                            contentDescription = if (localBookmarked) "Bỏ lưu video" else "Lưu video",
                                            tint = if (localBookmarked) Color(0xFFF43F5E) else Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    isMuted = !isMuted
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.16f)),
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) {
                                            Icons.AutoMirrored.Filled.VolumeOff
                                        } else {
                                            Icons.AutoMirrored.Filled.VolumeUp
                                        },
                                        contentDescription = if (isMuted) "Bật âm thanh" else "Tắt âm thanh",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            if (showDeleteConfirm) {
                AlertDialog(
                    onDismissRequest = { if (!isDeletingPost) showDeleteConfirm = false },
                    title = { Text("Xóa bài viết") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Bạn có chắc muốn xóa video này không? Hành động này không thể hoàn tác.")
                            deleteErrorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                Text(
                                    text = errMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !isDeletingPost,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            onClick = {
                                scope.launch {
                                    deleteErrorMessage = null
                                    val res = onDeletePost()
                                    res.onSuccess {
                                        showDeleteConfirm = false
                                    }.onFailure { err ->
                                        deleteErrorMessage = err.message ?: "Không thể xóa bài viết"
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
        }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Trình phát Video dọc toàn màn hình kiểu TikTok / Reels (`VerticalVideoFeedScreen`):
 * - Sử dụng `VerticalPager` của Jetpack Compose hỗ trợ vuốt lên/xuống 120Hz mượt mà qua toàn bộ
 *   danh sách bài đăng có video trên hệ thống.
 * - Quản lý chặt chẽ 1 instance [androidx.media3.exoplayer.ExoPlayer] duy nhất kết nối với Singleton
 *   `SimpleCache` (250MB), kèm Pre-caching tự động 1.5MB đầu tiên của video `page + 1` và `page + 2`.
 * - Đầy đủ lớp phủ UI Liquid Glass: Tên tác giả + huy hiệu "Người dùng thực", mô tả bài đăng,
 *   cụm nút tương tác bên cạnh phải (6 icon cảm xúc nhấn giữ kéo thả, mở sheet Bình luận nhánh,
 *   Lưu bài viết, Tắt/Bật tiếng) và thanh tua tiến trình (Seekbar) mỏng sát đáy màn hình.
 */
@OptIn(UnstableApi::class)
@Composable
fun VerticalVideoFeedScreen(
    videoPosts: ImmutableList<FeedPostUiModel>,
    initialPostId: String,
    initialPositionMs: Long,
    currentUserId: String,
    currentUserUsername: String,
    isDeletingPost: Boolean,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onToggleLike: (FeedPostUiModel) -> Unit,
    onSelectReaction: (FeedPostUiModel, FeedReaction) -> Unit,
    onToggleBookmark: (FeedPostUiModel) -> Unit,
    onOpenComments: (FeedPostUiModel) -> Unit,
    onSharePost: ((FeedPostUiModel) -> Unit)? = null,
    onAuthorClick: (String) -> Unit = {},
    onInquireAttachedProduct: (FeedPostUiModel) -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    onToggleViewMode: (() -> Unit)? = null,
    onCreateClip: (() -> Unit)? = null,
    scrollToPostId: String? = null,
    scrollToTopTrigger: Int = 0,
    isRefreshing: Boolean = false,
    onDeletePost: suspend (FeedPostUiModel) -> Result<Unit>,
    onDismiss: (lastPostId: String, lastPositionMs: Long) -> Unit,
    embeddedInTab: Boolean = false,
    singlePostMode: Boolean = false,
    bottomBarClearance: Dp = 0.dp,
    isPlaybackPausedByHost: Boolean = false,
    feedTracker: FeedTracker? = null,
    onLoadMore: (() -> Unit)? = null,
    onActivePlaybackSnapshot: ((postId: String, positionMs: Long, isPlaying: Boolean, width: Int, height: Int) -> Unit)? = null,
) {
    if (videoPosts.isEmpty()) {
        LaunchedEffect(initialPostId, initialPositionMs) {
            onDismiss(initialPostId, initialPositionMs)
        }
        return
    }

    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val initialPageIndex = remember(initialPostId) {
        videoPosts.indexOfFirst { it.id == initialPostId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialPageIndex.coerceIn(0, videoPosts.lastIndex),
        pageCount = { videoPosts.size },
    )

    LaunchedEffect(scrollToPostId, videoPosts) {
        val targetId = scrollToPostId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val targetIdx = videoPosts.indexOfFirst { it.id == targetId }
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            pagerState.animateScrollToPage(targetIdx)
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0 && videoPosts.isNotEmpty() && pagerState.currentPage != 0) {
            pagerState.animateScrollToPage(0)
        }
    }

    val activePageIndex = pagerState.settledPage.coerceIn(0, videoPosts.lastIndex)
    val activePost = videoPosts[activePageIndex]

    LaunchedEffect(activePageIndex, videoPosts.size) {
        if (videoPosts.isNotEmpty() && activePageIndex >= (videoPosts.size - 4).coerceAtLeast(0)) {
            onLoadMore?.invoke()
        }
    }

    DisposableEffect(feedTracker) {
        onDispose {
            feedTracker?.flush()
        }
    }

    DisposableEffect(activePost.id, feedTracker) {
        val watchStartMs = SystemClock.elapsedRealtime()
        onDispose {
            val watchDurationMs = (SystemClock.elapsedRealtime() - watchStartMs).coerceAtLeast(0L)
            feedTracker?.trackWatchDuration(activePost.id, activePost.tags, watchDurationMs)
        }
    }

    val videoUrlsByPostId = remember(videoPosts, engine) {
        buildMap {
            for (item in videoPosts) {
                val path = resolvePostVideoPath(item) ?: continue
                put(item.id, engine.resolveServerUrl(path))
            }
        }
    }
    val activeVideoUrl = videoUrlsByPostId[activePost.id].orEmpty()

    var isMuted by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var isFirstFrameRendered by remember { mutableStateOf(false) }
    var isManuallyPaused by remember { mutableStateOf(false) }
    var playbackStateCode by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isIdleReleased by remember { mutableStateOf(false) }
    val reelsInactivityTracker = rememberMeyinInactivityTracker()
    var currentPositionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var showSeekbarOverlay by remember { mutableStateOf(false) }
    var showControlsOverlayOnly by remember { mutableStateOf(false) }
    var seekInteractionSeq by remember { mutableIntStateOf(0) }
    val isInPip = LocalIsInPictureInPictureMode.current

    LaunchedEffect(showControlsOverlayOnly, seekInteractionSeq) {
        if (showControlsOverlayOnly) {
            kotlinx.coroutines.delay(2500L)
            showControlsOverlayOnly = false
        }
    }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var videoPixelRatio by remember { mutableFloatStateOf(1f) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var softwareFallbackPostIds by remember { mutableStateOf(emptySet<String>()) }
    var consumedInitialSeek by remember { mutableStateOf(false) }

    var showDeleteConfirmForPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    var isSavingVideo by remember(activePost.id) { mutableStateOf(false) }

    val preferSoftware = activePost.id in softwareFallbackPostIds
    val player = remember(context, engine, preferSoftware, isIdleReleased) {
        if (isIdleReleased) {
            null
        } else {
            VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                useFeedDiskCache = true,
                preferSoftwareDecoders = preferSoftware,
            ).apply {
                repeatMode = Player.REPEAT_MODE_ONE
                VideoProcessor.applyVideoAudioFocus(this, isMuted = isMuted)
            }
        }
    }

    fun dismissAndSyncPosition() {
        val pos = player?.let { p ->
            runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
        } ?: currentPositionMs
        onDismiss(activePost.id, pos)
    }

    // Ẩn thanh trạng thái hệ thống khi ở chế độ Reels toàn màn hình dạng Dialog
    if (!embeddedInTab) {
        DisposableEffect(view) {
            val hostActivity = context.findHostActivity()
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val targetWindow = dialogWindow ?: hostActivity?.window
            val controller = targetWindow?.let { WindowCompat.getInsetsController(it, view) }
            val previousBehavior = controller?.systemBarsBehavior
            controller?.let {
                it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                controller?.let {
                    it.show(WindowInsetsCompat.Type.systemBars())
                    if (previousBehavior != null) {
                        it.systemBarsBehavior = previousBehavior
                    }
                }
            }
        }
    }

    // Giải phóng tuyệt đối ExoPlayer khi thoát màn hình Reels (không đóng Singleton SimpleCache)
    DisposableEffect(player) {
        onDispose {
            DozMediaPlaybackController.updateVideoPipState(isPlayingVideo = false)
            if (player != null) {
                runCatching { player.clearVideoSurface() }
                runCatching { player.stop() }
                runCatching { player.release() }
            }
        }
    }

    val dozMediaState by DozMediaPlaybackController.state.collectAsState()
    val isThisPostBackgroundAudio =
        dozMediaState.isBackgroundAudioOnly && dozMediaState.isActive && dozMediaState.mediaId == activePost.id
    val latestIsThisPostBackgroundAudio by androidx.compose.runtime.rememberUpdatedState(isThisPostBackgroundAudio)

    LaunchedEffect(activePost.id) {
        if (isIdleReleased) {
            isIdleReleased = false
        }
        reelsInactivityTracker.notifyInteraction()
    }

    LaunchedEffect(isThisPostBackgroundAudio) {
        if (isThisPostBackgroundAudio) {
            player?.let { p ->
                runCatching {
                    p.playWhenReady = false
                    p.pause()
                }
            }
        }
    }

    LaunchedEffect(player) {
        val activePlayer = player ?: return@LaunchedEffect
        DozMediaPlaybackController.pipTogglePlayPauseEvents.collect {
            reelsInactivityTracker.notifyInteraction()
            if (activePlayer.isPlaying) {
                isManuallyPaused = true
                activePlayer.pause()
            } else {
                isManuallyPaused = false
                activePlayer.playWhenReady = true
                activePlayer.play()
            }
        }
    }

    LaunchedEffect(
        activePost.id,
        isPlaying,
        currentPositionMs,
        videoWidth,
        videoHeight,
        isThisPostBackgroundAudio,
    ) {
        onActivePlaybackSnapshot?.invoke(
            activePost.id,
            currentPositionMs,
            isPlaying,
            videoWidth,
            videoHeight,
        )
        DozMediaPlaybackController.updateVideoPipState(
            isPlayingVideo = isPlaying && !isThisPostBackgroundAudio,
            videoWidth = if (videoWidth > 0) videoWidth else 9,
            videoHeight = if (videoHeight > 0) videoHeight else 16,
        )
    }

    // Chuẩn bị & phát video của trang hiện tại mỗi khi người dùng vuốt sang trang mới
    DisposableEffect(player, activePost.id, activeVideoUrl) {
        val activePlayer = player ?: return@DisposableEffect onDispose {}
        if (activeVideoUrl.isBlank()) {
            playbackError = "Không tìm thấy nguồn phát video"
            isBuffering = false
            return@DisposableEffect onDispose {}
        }

        playbackError = null
        isBuffering = true
        isFirstFrameRendered = false
        isManuallyPaused = false
        durationMs = 0L
        videoWidth = 0
        videoHeight = 0
        videoPixelRatio = 1f
        showSeekbarOverlay = false
        isScrubbing = false

        val startPosMs = if (!consumedInitialSeek && activePost.id == initialPostId) {
            consumedInitialSeek = true
            initialPositionMs.coerceAtLeast(0L)
        } else {
            0L
        }
        currentPositionMs = startPosMs
        scrubPositionMs = startPosMs

        var audioFallbackAttempted = false
        var signedUrlRetryCount = 0
        var activeSignedUrl = activeVideoUrl
        var isDisposed = false
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                playbackStateCode = playbackState
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = activePlayer.duration
                if (dur > 0L) {
                    durationMs = dur
                }
                if (playbackState == Player.STATE_ENDED) {
                    feedTracker?.trackAction(
                        postId = activePost.id,
                        tags = activePost.tags,
                        action = "loop",
                        watchDurationMs = dur.coerceAtLeast(0L),
                    )
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    val dur = activePlayer.duration.coerceAtLeast(0L)
                    feedTracker?.trackAction(
                        postId = activePost.id,
                        tags = activePost.tags,
                        action = "loop",
                        watchDurationMs = dur,
                    )
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && !isMuted && !latestIsThisPostBackgroundAudio) {
                    DozMediaPlaybackController.pauseIfPlaying()
                }
            }

            override fun onRenderedFirstFrame() {
                isFirstFrameRendered = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    videoPixelRatio = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!audioFallbackAttempted && VideoProcessor.isAudioDecodingError(error)) {
                    audioFallbackAttempted = true
                    if (VideoProcessor.tryDisableAudioTrackAndReprepare(activePlayer, FULLSCREEN_VIDEO_TAG, activeVideoUrl, error)) {
                        playbackError = null
                        isBuffering = true
                        return
                    }
                }
                if (!preferSoftware && VideoProcessor.isVideoDecodingError(error)) {
                    Log.w(
                        FULLSCREEN_VIDEO_TAG,
                        "Hardware decoder failed (${error.errorCodeName}) on Reels [$activeVideoUrl]; falling back to software decoder",
                        error,
                    )
                    playbackError = null
                    isBuffering = true
                    softwareFallbackPostIds = softwareFallbackPostIds + activePost.id
                    return
                }
                if (MediaSignedUrlRefresher.isHttp403Error(error) &&
                    signedUrlRetryCount < MediaSignedUrlRefresher.MAX_SIGNED_URL_RETRIES
                ) {
                    signedUrlRetryCount += 1
                    playbackError = null
                    isBuffering = true
                    MediaSignedUrlRefresher.retryPlaybackWithRefreshedSignedUrl(
                        context = context,
                        engine = engine,
                        player = activePlayer,
                        currentUrl = activeSignedUrl,
                        isStillActive = { !isDisposed },
                        onRefreshed = { newUrl -> activeSignedUrl = newUrl },
                        onFailed = {
                            isBuffering = false
                            playbackError = "Liên kết video đã hết hạn. Chạm để thử lại."
                        },
                    )
                    return
                }
                if (VideoProcessor.isVideoNotFoundError(error)) {
                    isBuffering = false
                    playbackError = "Video này không còn tồn tại hoặc đã bị xóa"
                    return
                }
                isBuffering = false
                playbackError = "Không thể phát video (${error.errorCodeName}). Chạm để thử lại."
            }
        }

        activePlayer.addListener(listener)
        activePlayer.stop()
        activePlayer.setMediaItem(MediaItem.fromUri(activeVideoUrl))
        if (startPosMs > 0L) {
            activePlayer.seekTo(startPosMs)
        }
        val shouldStartPlaying = !isPlaybackPausedByHost && !latestIsThisPostBackgroundAudio
        VideoProcessor.applyVideoAudioFocus(activePlayer, isMuted = isMuted || !shouldStartPlaying)
        if (shouldStartPlaying && !isMuted) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
        activePlayer.prepare()
        activePlayer.playWhenReady = shouldStartPlaying

        onDispose {
            isDisposed = true
            activePlayer.removeListener(listener)
            runCatching { activePlayer.stop() }
        }
    }

    // Pre-cache thông minh 1.5MB đầu tiên của video ở trang p + 1 và p + 2
    LaunchedEffect(activePageIndex, videoPosts, activeVideoUrl) {
        val nextUrls = buildList {
            videoPosts.getOrNull(activePageIndex + 1)?.let { p1 ->
                videoUrlsByPostId[p1.id]?.takeIf { it.isNotBlank() }?.let(::add)
            }
            videoPosts.getOrNull(activePageIndex + 2)?.let { p2 ->
                videoUrlsByPostId[p2.id]?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        if (nextUrls.isNotEmpty()) {
            VideoProcessor.precacheUpcomingVideos(
                context = context,
                engine = engine,
                videoUrls = nextUrls,
                currentlyPlayingUrl = activeVideoUrl,
            )
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                player?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(player, isMuted, isThisPostBackgroundAudio) {
        val activePlayer = player ?: return@LaunchedEffect
        if (isThisPostBackgroundAudio) {
            VideoProcessor.applyVideoAudioFocus(activePlayer, isMuted = true)
        } else {
            VideoProcessor.applyVideoAudioFocus(activePlayer, isMuted = isMuted)
            if (!isMuted && (activePlayer.isPlaying || activePlayer.playWhenReady)) {
                DozMediaPlaybackController.pauseIfPlaying()
            }
        }
    }

    LaunchedEffect(player, isPlaybackPausedByHost) {
        val activePlayer = player ?: return@LaunchedEffect
        if (isPlaybackPausedByHost) {
            runCatching { activePlayer.pause() }
        } else if (!isManuallyPaused && !isThisPostBackgroundAudio && playbackError == null) {
            runCatching {
                if (!isMuted) {
                    DozMediaPlaybackController.pauseIfPlaying()
                }
                activePlayer.playWhenReady = true
                activePlayer.play()
            }
        }
    }

    // Chỉ đồng bộ vị trí tua khi hiện seekbar hoặc đang kéo tua (tránh recompose ReelsFeedBody 8 lần/giây)
    LaunchedEffect(player, isPlaying, isScrubbing, activePost.id, showSeekbarOverlay) {
        val activePlayer = player ?: return@LaunchedEffect
        val initialDur = activePlayer.duration
        if (initialDur > 0L) {
            durationMs = initialDur
        }
        if (!isScrubbing && (showSeekbarOverlay || !isPlaying)) {
            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
        }
        while (isPlaying && !isScrubbing && showSeekbarOverlay) {
            delay(120L)
            val dur = activePlayer.duration
            if (dur > 0L) {
                durationMs = dur
            }
            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
        }
    }

    MeyinVideoInactivityCheck(
        isScreenActive = !isPlaybackPausedByHost && !isInPip && !isThisPostBackgroundAudio,
        isVideoVisible = !isIdleReleased && activeVideoUrl.isNotBlank(),
        isVideoPlaying = isPlaying,
        isVideoPausedOrStopped = isManuallyPaused ||
            playbackStateCode == Player.STATE_ENDED ||
            playbackStateCode == Player.STATE_IDLE ||
            (!isPlaying && !isBuffering),
        tracker = reelsInactivityTracker,
        onIdleRelease = {
            currentPositionMs = player?.let { p ->
                runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
            } ?: currentPositionMs
            isIdleReleased = true
            isPlaying = false
            isManuallyPaused = true
            playbackStateCode = Player.STATE_IDLE
            DozMediaPlaybackController.updateVideoPipState(isPlayingVideo = false)
            clearWindowKeepScreenOn(context)
        },
        onContinueWatching = {
            reelsInactivityTracker.notifyInteraction()
        },
    )

    // Tự động ẩn thanh tua và bộ đếm thời gian sau 2.5 giây khi không tác động
    LaunchedEffect(showSeekbarOverlay, isScrubbing, seekInteractionSeq) {
        if (showSeekbarOverlay && !isScrubbing) {
            delay(VIDEO_CONTROLS_AUTO_HIDE_MS)
            showSeekbarOverlay = false
        }
    }

    @Composable
    fun ReelsFeedBody() {
        val viewerMotionState = rememberLiquidGlassMotionState()
        val darkViewerTokens = remember { liquidGlassTokens(isDark = true) }

        CompositionLocalProvider(
            LocalLiquidGlassDarkTheme provides true,
            LocalLiquidGlassTokens provides darkViewerTokens,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onSizeChanged { containerSize = it }
                    .meyinInactivityTouchObserver(reelsInactivityTracker),
            ) {
                if (singlePostMode) {
                    val singlePost = activePost
                    val pageVideoUrl = videoUrlsByPostId[singlePost.id].orEmpty()
                    var verticalDragTotal by remember { mutableFloatStateOf(0f) }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(singlePost.id) {
                                detectVerticalDragGestures(
                                    onDragStart = { verticalDragTotal = 0f },
                                    onDragCancel = { verticalDragTotal = 0f },
                                    onDragEnd = {
                                        if (kotlin.math.abs(verticalDragTotal) > 140f) {
                                            dismissAndSyncPosition()
                                        }
                                        verticalDragTotal = 0f
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        verticalDragTotal += dragAmount
                                    },
                                )
                            },
                    ) {
                        ReelsVerticalVideoPage(
                            post = singlePost,
                            isSettledActivePage = true,
                            player = player,
                            engine = engine,
                            imageLoader = imageLoader,
                            isPlaying = isPlaying,
                            isBuffering = isBuffering,
                            isFirstFrameRendered = isFirstFrameRendered,
                            isManuallyPaused = isManuallyPaused,
                            isInPip = isInPip,
                            showControlsOverlay = showControlsOverlayOnly,
                            playbackError = playbackError,
                            durationMs = durationMs,
                            onSeekPositionUpdated = { pos ->
                                if (!isScrubbing) {
                                    currentPositionMs = pos
                                }
                            },
                            onTogglePlayPause = {
                                haptics.onSegmentTick()
                                reelsInactivityTracker.notifyInteraction()
                                showControlsOverlayOnly = false
                                showSeekbarOverlay = true
                                seekInteractionSeq += 1
                                val activePlayer = player
                                if (activePlayer == null) {
                                    isIdleReleased = false
                                    isManuallyPaused = false
                                    isBuffering = true
                                } else if (activePlayer.isPlaying) {
                                    isManuallyPaused = true
                                    activePlayer.pause()
                                } else {
                                    isManuallyPaused = false
                                    activePlayer.playWhenReady = true
                                    activePlayer.play()
                                }
                            },
                            onSideSingleTap = {
                                haptics.onSegmentTick()
                                showControlsOverlayOnly = !showControlsOverlayOnly
                                showSeekbarOverlay = showControlsOverlayOnly
                                seekInteractionSeq += 1
                            },
                            onDoubleTapLike = {
                                if (!singlePost.isLiked) {
                                    onToggleLike(singlePost)
                                } else {
                                    haptics.onHeartReaction(true)
                                }
                            },
                            onRetry = {
                                reelsInactivityTracker.notifyInteraction()
                                if (pageVideoUrl.isNotBlank()) {
                                    playbackError = null
                                    isBuffering = true
                                    if (isIdleReleased) {
                                        isIdleReleased = false
                                    } else {
                                        player?.stop()
                                        player?.setMediaItem(MediaItem.fromUri(pageVideoUrl))
                                        player?.prepare()
                                        player?.playWhenReady = true
                                    }
                                }
                            },
                        )
                    }
                } else {
                    VerticalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        key = { page -> videoPosts[page].id },
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIndex ->
                        val pagePost = videoPosts[pageIndex]
                        val isCurrentSettledPage = pageIndex == activePageIndex
                        val pageVideoUrl = videoUrlsByPostId[pagePost.id].orEmpty()

                        ReelsVerticalVideoPage(
                            post = pagePost,
                            isSettledActivePage = isCurrentSettledPage,
                            player = if (isCurrentSettledPage) player else null,
                            engine = engine,
                            imageLoader = imageLoader,
                            isPlaying = if (isCurrentSettledPage) isPlaying else false,
                            isBuffering = if (isCurrentSettledPage) isBuffering else false,
                            isFirstFrameRendered = if (isCurrentSettledPage) isFirstFrameRendered else false,
                            isManuallyPaused = if (isCurrentSettledPage) isManuallyPaused else false,
                            isInPip = isInPip,
                            showControlsOverlay = isCurrentSettledPage && showControlsOverlayOnly,
                            playbackError = if (isCurrentSettledPage) playbackError else null,
                            durationMs = if (isCurrentSettledPage) durationMs else 0L,
                            onSeekPositionUpdated = { pos ->
                                if (isCurrentSettledPage && !isScrubbing) {
                                    currentPositionMs = pos
                                }
                            },
                            onTogglePlayPause = {
                                if (isCurrentSettledPage) {
                                    haptics.onSegmentTick()
                                    reelsInactivityTracker.notifyInteraction()
                                    showControlsOverlayOnly = false
                                    showSeekbarOverlay = true
                                    seekInteractionSeq += 1
                                    val activePlayer = player
                                    if (activePlayer == null) {
                                        isIdleReleased = false
                                        isManuallyPaused = false
                                        isBuffering = true
                                    } else if (activePlayer.isPlaying) {
                                        isManuallyPaused = true
                                        activePlayer.pause()
                                    } else {
                                        isManuallyPaused = false
                                        activePlayer.playWhenReady = true
                                        activePlayer.play()
                                    }
                                }
                            },
                            onSideSingleTap = {
                                if (isCurrentSettledPage) {
                                    haptics.onSegmentTick()
                                    showControlsOverlayOnly = !showControlsOverlayOnly
                                    showSeekbarOverlay = showControlsOverlayOnly
                                    seekInteractionSeq += 1
                                }
                            },
                            onDoubleTapLike = {
                                if (!pagePost.isLiked) {
                                    onToggleLike(pagePost)
                                } else {
                                    haptics.onHeartReaction(true)
                                }
                            },
                            onRetry = {
                                if (isCurrentSettledPage && pageVideoUrl.isNotBlank()) {
                                    reelsInactivityTracker.notifyInteraction()
                                    playbackError = null
                                    isBuffering = true
                                    if (isIdleReleased) {
                                        isIdleReleased = false
                                    } else {
                                        player?.stop()
                                        player?.setMediaItem(MediaItem.fromUri(pageVideoUrl))
                                        player?.prepare()
                                        player?.playWhenReady = true
                                    }
                                }
                            },
                        )
                    }
                }

                // Top Bar Liquid Glass: Huy hiệu Reels HD 720p + Nút Xóa (nếu bài của mình) + Nút Đóng
                if (!isInPip) {
                val isOwnActivePost = remember(
                    activePost.id,
                    activePost.authorId,
                    activePost.authorUsername,
                    activePost.isMine,
                    currentUserId,
                    currentUserUsername,
                ) {
                    isOwnFeedPost(activePost, currentUserId, currentUserUsername)
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .zIndex(6f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    LiquidGlassContainer(
                        shape = RoundedCornerShape(999.dp),
                        surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
                        enableMirrorSwipe = false,
                        motionState = viewerMotionState,
                        useBackdropBlur = true,
                        contentColor = Color.White,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "Clips",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            AnimatedVisibility(visible = isRefreshing) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onCreateClip != null) {
                            val createClipInteraction = remember { MutableInteractionSource() }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .iosPressEffect(
                                        interactionSource = createClipInteraction,
                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                    )
                                    .clickable(
                                        interactionSource = createClipInteraction,
                                        indication = null,
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onCreateClip()
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Đăng Clip",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Đăng Clip",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                        }

                        if (onToggleViewMode != null) {
                            val toggleGridInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    onToggleViewMode()
                                },
                                interactionSource = toggleGridInteraction,
                                modifier = Modifier
                                    .size(42.dp)
                                    .iosPressEffect(
                                        interactionSource = toggleGridInteraction,
                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                    ),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GridView,
                                        contentDescription = "Chế độ lưới",
                                        tint = Color(0xFFE879F9),
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }

                        if (onOpenSearch != null) {
                            val searchReelInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    onOpenSearch()
                                },
                                interactionSource = searchReelInteraction,
                                modifier = Modifier
                                    .size(42.dp)
                                    .iosPressEffect(
                                        interactionSource = searchReelInteraction,
                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                    ),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = "Tìm kiếm",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        val activeVideoPath = resolvePostVideoPath(activePost)
                        val downloadEligibility = remember(activePost.id, activePost.allowDownload, activePost.hasMusic, activePost.musicId) {
                            com.soullink.android.ui.media.MediaDownloadManager.evaluatePostVideoDownload(activePost)
                        }
                        val canSaveVideo = !activeVideoPath.isNullOrBlank() &&
                            downloadEligibility != com.soullink.android.ui.media.VideoDownloadEligibility.BLOCKED_SYSTEM_MUSIC

                        if (isOwnActivePost || canSaveVideo) {
                            var authorMenuExpanded by remember(activePost.id) { mutableStateOf(false) }
                            val moreReelInteraction = remember { MutableInteractionSource() }
                            Box {
                                IconButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        authorMenuExpanded = true
                                    },
                                    interactionSource = moreReelInteraction,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .iosPressEffect(
                                            interactionSource = moreReelInteraction,
                                            scaleDown = IosPressScale.ICON_OR_SMALL,
                                        ),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.52f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "Tùy chọn clip",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = authorMenuExpanded,
                                    onDismissRequest = { authorMenuExpanded = false },
                                ) {
                                    if (canSaveVideo && !activeVideoPath.isNullOrBlank()) {
                                        val isDownloadAllowed = downloadEligibility == com.soullink.android.ui.media.VideoDownloadEligibility.ALLOWED
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = when {
                                                        isSavingVideo -> "Đang lưu video..."
                                                        isDownloadAllowed -> "Lưu video về máy"
                                                        else -> "Lưu video (Tác giả đã tắt)"
                                                    },
                                                    color = if (isDownloadAllowed || isSavingVideo) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    fontWeight = FontWeight.Medium,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Bookmark,
                                                    contentDescription = null,
                                                    tint = if (isDownloadAllowed) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                )
                                            },
                                            enabled = !isSavingVideo,
                                            onClick = {
                                                authorMenuExpanded = false
                                                haptics.onSegmentTick()
                                                if (!isDownloadAllowed) {
                                                    haptics.onPinUnlockError()
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        downloadEligibility.blockMessage ?: "Tác giả đã tắt tải xuống",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                } else {
                                                    com.soullink.android.ui.media.MediaDownloadManager.startBackgroundVideoDownload(
                                                        context = context,
                                                        engine = engine,
                                                        rawVideoPath = engine.resolveServerUrl(activeVideoPath),
                                                        post = activePost,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                    if (isOwnActivePost) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Xóa clip",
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
                                                authorMenuExpanded = false
                                                haptics.onSegmentTick()
                                                player?.pause()
                                                deleteErrorMessage = null
                                                showDeleteConfirmForPost = activePost
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (!embeddedInTab) {
                            val closeReelInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    dismissAndSyncPosition()
                                },
                                interactionSource = closeReelInteraction,
                                modifier = Modifier
                                    .size(42.dp)
                                    .iosPressEffect(
                                        interactionSource = closeReelInteraction,
                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                    ),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Đóng Reels",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Lớp phủ gradient tối nhẹ dưới đáy để nổi bật thông tin tác giả & nút tương tác
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.82f),
                                ),
                            ),
                        ),
                )

                // Cố định cụm tác giả (dưới trái), cột nút tương tác (dưới phải) và thanh tua tự ẩn
                // ở cùng một vị trí sát đáy màn hình cho cả video quay ngang (16:9) và quay dọc (9:16).
                val bottomTextShadow = androidx.compose.ui.graphics.Shadow(
                    color = Color.Black.copy(alpha = 0.72f),
                    offset = Offset(0f, 2f),
                    blurRadius = 6f,
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(if (embeddedInTab) Modifier else Modifier.navigationBarsPadding())
                        .padding(start = 14.dp, end = 10.dp, bottom = 10.dp + bottomBarClearance)
                        .zIndex(5f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val safeDurationMs = durationMs.coerceAtLeast(0L)
                    val isSeekbarVisible = (showSeekbarOverlay || isScrubbing) && safeDurationMs > 0L
                    val displayPosMs = if (isScrubbing) {
                        scrubPositionMs
                    } else if (isSeekbarVisible) {
                        currentPositionMs
                    } else {
                        0L
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Khối dưới trái: Avatar + Tên tác giả + @handle + thời gian/địa điểm + nội dung trực tiếp trên video (không khung nền)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp, bottom = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                modifier = Modifier.iosPress(
                                    scaleDown = IosPressScale.BUTTON,
                                    enabled = activePost.authorId.isNotBlank(),
                                ) {
                                    haptics.onSegmentTick()
                                    onAuthorClick(activePost.authorId)
                                },
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = activePost.authorAvatarUrl,
                                    displayName = activePost.authorDisplayName.ifBlank { activePost.authorUsername },
                                    imageLoader = imageLoader,
                                    sizeDp = 36,
                                )
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = activePost.authorDisplayName.ifBlank { activePost.authorUsername },
                                            style = MaterialTheme.typography.titleSmall.copy(shadow = bottomTextShadow),
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (activePost.authorIsVerifiedRealUser) {
                                            VerifiedRealUserBadge(compact = true)
                                        }
                                    }
                                    PostAuthorTimestampRow(
                                        authorUsername = activePost.authorUsername,
                                        createdAtIso = activePost.createdAt,
                                        visibility = activePost.visibility,
                                        locationLabel = formatPostLocationBadge(activePost.distanceKm, activePost.province),
                                        textColor = Color.White.copy(alpha = 0.88f),
                                    )
                                }
                            }

                            if (activePost.content.isNotBlank()) {
                                var captionExpanded by remember(activePost.id) { mutableStateOf(false) }
                                Text(
                                    text = activePost.content,
                                    style = MaterialTheme.typography.bodyMedium.copy(shadow = bottomTextShadow),
                                    color = Color.White.copy(alpha = 0.96f),
                                    maxLines = if (captionExpanded) Int.MAX_VALUE else 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { captionExpanded = !captionExpanded },
                                )
                            }

                            activePost.attachedProduct?.let { product ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Black.copy(alpha = 0.62f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier.fillMaxWidth(0.92f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val thumb = product.thumbnailUrl?.takeIf { it.isNotBlank() }
                                        if (thumb != null) {
                                            AsyncImage(
                                                model = ProtectedRemoteImageModel(thumb),
                                                imageLoader = imageLoader,
                                                contentDescription = product.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(1.dp),
                                        ) {
                                            Text(
                                                text = product.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${"%,d".format(product.price).replace(',', '.')} đ",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFFFD54F),
                                                maxLines = 1,
                                            )
                                        }
                                        if (!isOwnActivePost) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable {
                                                        haptics.onSegmentTick()
                                                        onInquireAttachedProduct(activePost)
                                                    },
                                            ) {
                                                Text(
                                                    text = "Hỏi mua",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Cột dọc sát cạnh phải: Tim, Bình luận, Chia sẻ, Lưu, Lượt xem, Loa
                        ReelsRightActionColumn(
                            post = activePost,
                            isMuted = isMuted,
                            onQuickLike = { onToggleLike(activePost) },
                            onSelectReaction = { rx -> onSelectReaction(activePost, rx) },
                            onOpenComments = { onOpenComments(activePost) },
                            onSharePost = onSharePost?.let { share -> { share(activePost) } },
                            onToggleBookmark = { onToggleBookmark(activePost) },
                            onToggleMute = {
                                haptics.onSegmentTick()
                                isMuted = !isMuted
                            },
                        )
                    }

                    // Thanh tua mỏng tự ẩn khi phát bình thường; hiện kèm mm:ss / mm:ss và thumbnail preview khi chạm/tua
                    ReelsBottomThinSeekbar(
                        post = activePost,
                        engine = engine,
                        imageLoader = imageLoader,
                        displayPositionMs = displayPosMs,
                        durationMs = safeDurationMs,
                        isVisible = isSeekbarVisible,
                        isScrubbing = isScrubbing,
                        scrubFraction = scrubFraction,
                        onScrubbingChange = { nextPos, fraction ->
                            isScrubbing = true
                            showSeekbarOverlay = true
                            scrubPositionMs = nextPos
                            scrubFraction = fraction
                        },
                        onScrubFinished = {
                            if (safeDurationMs > 0L) {
                                player?.seekTo(scrubPositionMs)
                                currentPositionMs = scrubPositionMs
                            }
                            isScrubbing = false
                            showSeekbarOverlay = true
                            seekInteractionSeq += 1
                        },
                    )
                }
                }

                showDeleteConfirmForPost?.let { targetToDelete ->
                    AlertDialog(
                        onDismissRequest = { if (!isDeletingPost) showDeleteConfirmForPost = null },
                        title = { Text("Xóa bài viết") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Bạn có chắc muốn xóa video này không? Hành động này không thể hoàn tác.")
                                deleteErrorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                    Text(
                                        text = errMsg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !isDeletingPost,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                onClick = {
                                    scope.launch {
                                        deleteErrorMessage = null
                                        val res = onDeletePost(targetToDelete)
                                        res.onSuccess {
                                            showDeleteConfirmForPost = null
                                        }.onFailure { err ->
                                            deleteErrorMessage = err.message ?: "Không thể xóa bài viết"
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
                                onClick = { showDeleteConfirmForPost = null },
                            ) {
                                Text("Hủy")
                            }
                        },
                    )
                }
            }
        }
    }

    if (embeddedInTab) {
        ReelsFeedBody()
    } else {
        Dialog(
            onDismissRequest = { dismissAndSyncPosition() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            ReelsFeedBody()
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelsVerticalVideoPage(
    post: FeedPostUiModel,
    isSettledActivePage: Boolean,
    player: androidx.media3.exoplayer.ExoPlayer?,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isFirstFrameRendered: Boolean,
    isManuallyPaused: Boolean,
    isInPip: Boolean = false,
    showControlsOverlay: Boolean = false,
    playbackError: String?,
    durationMs: Long,
    onSeekPositionUpdated: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSideSingleTap: (() -> Unit)? = null,
    onDoubleTapLike: () -> Unit,
    onRetry: () -> Unit,
) {
    val hasCachedThumb by produceState(initialValue = false, key1 = post.videoThumbnailMediaId, key2 = engine) {
        val mediaId = post.videoThumbnailMediaId
        value = if (mediaId.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { engine.hasCachedMedia(mediaId) }
        }
    }
    val hasRemoteThumb = !post.videoThumbnailUrl.isNullOrBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (isSettledActivePage && player != null && playbackError == null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        useController = false
                        isClickable = false
                        isFocusable = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = true
                        this.player = player
                    }
                },
                update = { pv ->
                    if (pv.player !== player) {
                        pv.player = player
                    }
                },
                onRelease = { pv ->
                    pv.keepScreenOn = false
                    pv.player = null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (isSettledActivePage && !isInPip && player != null && playbackError == null) {
            SmartVideoGestureOverlay(
                player = player,
                enabled = true,
                durationMs = durationMs.coerceAtLeast(0L),
                onSingleTap = onTogglePlayPause,
                onSideSingleTap = onSideSingleTap,
                onMultiTapLike = onDoubleTapLike,
                heartSize = 88.dp,
                pillTopPadding = 76.dp,
                onSeekPositionUpdated = onSeekPositionUpdated,
                modifier = Modifier.zIndex(2f),
            )
        }

        // Hiển thị ảnh Thumbnail trong lúc vuốt trang, khi ở trạng thái idle hoặc chờ frame đầu tiên để không nháy đen
        if (!isSettledActivePage || player == null || !isFirstFrameRendered || playbackError != null) {
            when {
                hasCachedThumb && !post.videoThumbnailMediaId.isNullOrBlank() -> {
                    val req = rememberFeedCardImageRequest(
                        model = EncryptedMediaModel(mediaId = post.videoThumbnailMediaId),
                        heightDp = 360.dp,
                    )
                    AsyncImage(
                        model = req,
                        imageLoader = imageLoader,
                        contentDescription = "Thumbnail video",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                hasRemoteThumb && !post.videoThumbnailUrl.isNullOrBlank() -> {
                    val req = rememberFeedCardImageRequest(
                        model = ProtectedRemoteImageModel(post.videoThumbnailUrl),
                        heightDp = 360.dp,
                    )
                    AsyncImage(
                        model = req,
                        imageLoader = imageLoader,
                        contentDescription = "Thumbnail video",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        when {
            playbackError != null -> {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(18.dp),
                    ) {
                        Text(
                            text = playbackError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                        TextButton(onClick = onRetry) {
                            Text("Thử lại", color = Color.White)
                        }
                    }
                }
            }
            isSettledActivePage && !isInPip && isBuffering -> {
                MeyinLoadingIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(42.dp),
                )
            }
            isSettledActivePage && !isInPip && (isManuallyPaused || !isPlaying || showControlsOverlay) -> {
                LiquidGlassContainer(
                    shape = CircleShape,
                    surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
                    enableMirrorSwipe = false,
                    useBackdropBlur = true,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(66.dp)
                        .zIndex(4f)
                        .clickable { onTogglePlayPause() },
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Tạm dừng" else "Phát tiếp",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReelsRightActionColumn(
    post: FeedPostUiModel,
    isMuted: Boolean,
    onQuickLike: () -> Unit,
    onSelectReaction: (FeedReaction) -> Unit,
    onOpenComments: () -> Unit,
    onSharePost: (() -> Unit)? = null,
    onToggleBookmark: () -> Unit,
    onToggleMute: () -> Unit,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current

    var showReactionDock by remember { mutableStateOf(false) }
    var hoveredReaction by remember { mutableStateOf<FeedReaction?>(null) }
    val buttonCoordsHandle = remember { OnDemandWindowCoordsHandle() }
    val dockBoundsHolder = remember { ReelsDockBoundsHolder() }

    var likeBounceStep by remember { mutableIntStateOf(0) }
    val likeScale by animateFloatAsState(
        targetValue = if (likeBounceStep % 2 == 1) 1.32f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "reelsLikeBounceScale",
    )
    LaunchedEffect(likeBounceStep) {
        if (likeBounceStep > 0 && likeBounceStep % 2 == 1) {
            delay(150L)
            likeBounceStep += 1
        }
    }

    val latestOnQuickLike by rememberUpdatedState(onQuickLike)
    val latestOnSelectReaction by rememberUpdatedState(onSelectReaction)

    val activeReaction = remember(post.isLiked, post.userReaction) {
        if (post.isLiked) FeedReaction.fromKey(post.userReaction) ?: FeedReaction.HEART else null
    }

    fun triggerLikeBounce() {
        likeBounceStep = if (likeBounceStep % 2 == 0) likeBounceStep + 1 else likeBounceStep
    }

    val whiteTextShadow = androidx.compose.ui.graphics.Shadow(
        color = Color.Black.copy(alpha = 0.72f),
        offset = Offset(0f, 2f),
        blurRadius = 6f,
    )

    @Composable
    fun ShadowedWhiteIcon(
        imageVector: androidx.compose.ui.graphics.vector.ImageVector,
        contentDescription: String?,
        sizeDp: Int,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = imageVector,
                contentDescription = null,
                tint = Color.Black.copy(alpha = 0.48f),
                modifier = Modifier
                    .offset(y = 1.dp)
                    .size(sizeDp.dp),
            )
            Icon(
                imageVector = imageVector,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(sizeDp.dp),
            )
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        // 1. Nút 6 icon cảm xúc (Chạm nhanh thả tim kèm animation nảy, Nhấn giữ + kéo thả chọn 6 cảm xúc)
        val likePressScope = rememberCoroutineScope()
        val likeInteractionSource = remember { MutableInteractionSource() }
        Box(contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .iosPressEffect(
                        interactionSource = likeInteractionSource,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                        alphaDown = IosPressScale.ALPHA_DOWN,
                    )
                    .onDemandWindowCoords(buttonCoordsHandle)
                    .pointerInput(post.id) {
                        val touchSlop = viewConfiguration.touchSlop
                        val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                        val xPaddingPx = with(density) { 24.dp.toPx() }
                        val xCancelPaddingPx = with(density) { 64.dp.toPx() }
                        val yTopPaddingPx = with(density) { 110.dp.toPx() }
                        val yBottomPaddingPx = with(density) { 140.dp.toPx() }

                        fun resolveHovered(windowPos: Offset): FeedReaction? {
                            val bounds = dockBoundsHolder.value ?: return null
                            if (windowPos.y < bounds.top - yTopPaddingPx || windowPos.y > bounds.bottom + yBottomPaddingPx) {
                                return null
                            }
                            if (windowPos.x < bounds.left - xCancelPaddingPx || windowPos.x > bounds.right + xCancelPaddingPx) {
                                return null
                            }
                            if (windowPos.x < bounds.left - xPaddingPx || windowPos.x > bounds.right + xPaddingPx) {
                                return null
                            }
                            val width = bounds.width.coerceAtLeast(1f)
                            val slotWidth = width / FeedReaction.entries.size.toFloat()
                            val index = ((windowPos.x - bounds.left) / slotWidth)
                                .toInt()
                                .coerceIn(0, FeedReaction.entries.lastIndex)
                            return FeedReaction.entries[index]
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startPos = down.position
                            val press = PressInteraction.Press(startPos)
                            likePressScope.launch { likeInteractionSource.emit(press) }
                            var releasedQuickly = false
                            var cancelledByMove = false

                            withTimeoutOrNull(longPressTimeout) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null || !change.pressed) {
                                        change?.consume()
                                        releasedQuickly = true
                                        break
                                    }
                                    if ((change.position - startPos).getDistance() > touchSlop) {
                                        cancelledByMove = true
                                        break
                                    }
                                }
                            }

                            if (cancelledByMove) {
                                likePressScope.launch { likeInteractionSource.emit(PressInteraction.Cancel(press)) }
                                return@awaitEachGesture
                            }
                            if (releasedQuickly) {
                                likePressScope.launch { likeInteractionSource.emit(PressInteraction.Release(press)) }
                                triggerLikeBounce()
                                latestOnQuickLike()
                                return@awaitEachGesture
                            }

                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            val buttonOriginInWindow = buttonCoordsHandle.positionInWindow()
                            hoveredReaction = null
                            showReactionDock = true

                            var maxDistanceFromStart = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    change?.consume()
                                    break
                                }
                                change.consume()
                                val dist = (change.position - startPos).getDistance()
                                if (dist > maxDistanceFromStart) {
                                    maxDistanceFromStart = dist
                                }
                                val nextHovered = resolveHovered(buttonOriginInWindow + change.position)
                                if (nextHovered != hoveredReaction) {
                                    hoveredReaction = nextHovered
                                    if (nextHovered != null) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }

                            likePressScope.launch { likeInteractionSource.emit(PressInteraction.Release(press)) }
                            val selected = hoveredReaction
                            hoveredReaction = null
                            if (selected != null) {
                                showReactionDock = false
                                triggerLikeBounce()
                                latestOnSelectReaction(selected)
                            } else if (maxDistanceFromStart <= touchSlop * 2f) {
                                showReactionDock = true
                            } else {
                                showReactionDock = false
                            }
                        }
                    },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer {
                            scaleX = likeScale
                            scaleY = likeScale
                        },
                ) {
                    if (activeReaction != null) {
                        Text(
                            text = activeReaction.emoji,
                            fontSize = 21.sp,
                        )
                    } else {
                        ShadowedWhiteIcon(
                            imageVector = Icons.Default.FavoriteBorder,
                            contentDescription = "Thả cảm xúc",
                            sizeDp = 24,
                        )
                    }
                }
                Text(
                    text = formatCompactViewCount(post.likesCount),
                    style = MaterialTheme.typography.labelSmall.copy(shadow = whiteTextShadow),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }

            ReactionPickerPopup(
                visible = showReactionDock,
                hoveredReaction = hoveredReaction,
                onDockBoundsChanged = { bounds -> dockBoundsHolder.value = bounds },
                onDismissRequest = {
                    hoveredReaction = null
                    showReactionDock = false
                },
                onReactionSelect = { rx ->
                    hoveredReaction = null
                    showReactionDock = false
                    triggerLikeBounce()
                    latestOnSelectReaction(rx)
                },
                offset = IntOffset(
                    x = with(density) { -136.dp.roundToPx() },
                    y = with(density) { -72.dp.roundToPx() },
                ),
            )
        }

        // 2. Nút Bình luận
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .iosPress(
                    scaleDown = IosPressScale.ICON_OR_SMALL,
                    onClick = onOpenComments,
                )
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            ShadowedWhiteIcon(
                imageVector = Icons.AutoMirrored.Filled.Chat,
                contentDescription = "Bình luận nhánh",
                sizeDp = 23,
            )
            Text(
                text = formatCompactViewCount(post.commentsCount),
                style = MaterialTheme.typography.labelSmall.copy(shadow = whiteTextShadow),
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }

        // 3. Nút Chia sẻ
        if (onSharePost != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .iosPress(
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                        onClick = onSharePost,
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                ShadowedWhiteIcon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Chia sẻ video",
                    sizeDp = 23,
                )
                Text(
                    text = "Chia sẻ",
                    style = MaterialTheme.typography.labelSmall.copy(shadow = whiteTextShadow),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        // 4. Nút Lưu
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .iosPress(
                    scaleDown = IosPressScale.ICON_OR_SMALL,
                    onClick = onToggleBookmark,
                )
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            ShadowedWhiteIcon(
                imageVector = if (post.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = if (post.isBookmarked) "Bỏ lưu bài viết" else "Lưu bài viết",
                sizeDp = 24,
            )
            Text(
                text = if (post.isBookmarked) "Đã lưu" else "Lưu",
                style = MaterialTheme.typography.labelSmall.copy(shadow = whiteTextShadow),
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }

        // 5. Nút Loa (Bật/Tắt tiếng) - trực tiếp màu trắng, không khung bọc
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .iosPress(
                    scaleDown = IosPressScale.ICON_OR_SMALL,
                    onClick = onToggleMute,
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            ShadowedWhiteIcon(
                imageVector = if (isMuted) {
                    Icons.AutoMirrored.Filled.VolumeOff
                } else {
                    Icons.AutoMirrored.Filled.VolumeUp
                },
                contentDescription = if (isMuted) "Bật tiếng" else "Tắt tiếng",
                sizeDp = 23,
            )
        }
    }
}

@Composable
private fun formatCompactViewCount(count: Long): String {
    val safe = count.coerceAtLeast(0L)
    return when {
        safe >= 1_000_000L -> {
            val m = safe / 1_000_000.0
            if (m >= 10.0 || safe % 1_000_000L == 0L) "${m.toLong()}M" else String.format(java.util.Locale.US, "%.1fM", m)
        }
        safe >= 1_000L -> {
            val k = safe / 1_000.0
            if (k >= 10.0 || safe % 1_000L == 0L) "${k.toLong()}K" else String.format(java.util.Locale.US, "%.1fK", k)
        }
        else -> safe.toString()
    }
}

private class ReelsDockBoundsHolder(var value: Rect? = null)
private class SeekbarWidthHolder(var widthPx: Int = 1)

@Composable
private fun ReelsBottomThinSeekbar(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    displayPositionMs: Long,
    durationMs: Long,
    isVisible: Boolean,
    isScrubbing: Boolean,
    scrubFraction: Float,
    onScrubbingChange: (Long, Float) -> Unit,
    onScrubFinished: () -> Unit,
) {
    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val progress = calculateScrubProgress(displayPositionMs, safeDurationMs).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val barWidthHolder = remember { SeekbarWidthHolder(1) }

    val hasCachedThumb by produceState(initialValue = false, key1 = post.videoThumbnailMediaId, key2 = engine) {
        val mediaId = post.videoThumbnailMediaId
        value = if (mediaId.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { engine.hasCachedMedia(mediaId) }
        }
    }
    val hasRemoteThumb = !post.videoThumbnailUrl.isNullOrBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = isVisible && safeDurationMs > 0L,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isScrubbing) {
                    val previewWidthDp = 64.dp
                    val previewWidthPx = with(density) { previewWidthDp.toPx() }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.offset {
                            val w = barWidthHolder.widthPx.coerceAtLeast(1)
                            val clampedOffsetPx = ((scrubFraction * w) - (previewWidthPx / 2f))
                                .coerceIn(0f, (w - previewWidthPx).coerceAtLeast(0f))
                            IntOffset(clampedOffsetPx.roundToInt(), 0)
                        },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = previewWidthDp, height = 92.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.85f))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(10.dp),
                                ),
                        ) {
                            when {
                                hasCachedThumb && !post.videoThumbnailMediaId.isNullOrBlank() -> {
                                    val req = rememberFeedCardImageRequest(
                                        model = EncryptedMediaModel(mediaId = post.videoThumbnailMediaId),
                                        heightDp = 120.dp,
                                    )
                                    AsyncImage(
                                        model = req,
                                        imageLoader = imageLoader,
                                        contentDescription = "Xem trước khung hình",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                hasRemoteThumb && !post.videoThumbnailUrl.isNullOrBlank() -> {
                                    val req = rememberFeedCardImageRequest(
                                        model = ProtectedRemoteImageModel(post.videoThumbnailUrl),
                                        heightDp = 120.dp,
                                    )
                                    AsyncImage(
                                        model = req,
                                        imageLoader = imageLoader,
                                        contentDescription = "Xem trước khung hình",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = formatProgressFractionText(displayPositionMs, safeDurationMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.68f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = formatProgressFractionText(displayPositionMs, safeDurationMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }

        // Vùng chạm luôn sẵn sàng ở sát đáy khung video; thanh tua vẽ trực tiếp trong Draw phase
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { barWidthHolder.widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(safeDurationMs) {
                    if (safeDurationMs <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val widthF = size.width.coerceAtLeast(1).toFloat()
                        val fraction = (offset.x / widthF).coerceIn(0f, 1f)
                        onScrubbingChange(calculateSeekTargetMs(fraction, safeDurationMs), fraction)
                        onScrubFinished()
                    }
                }
                .pointerInput(safeDurationMs) {
                    if (safeDurationMs <= 0L) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val widthF = size.width.coerceAtLeast(1).toFloat()
                            val fraction = (offset.x / widthF).coerceIn(0f, 1f)
                            onScrubbingChange(calculateSeekTargetMs(fraction, safeDurationMs), fraction)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val widthF = size.width.coerceAtLeast(1).toFloat()
                            val fraction = (change.position.x / widthF).coerceIn(0f, 1f)
                            onScrubbingChange(calculateSeekTargetMs(fraction, safeDurationMs), fraction)
                        },
                        onDragEnd = { onScrubFinished() },
                        onDragCancel = { onScrubFinished() },
                    )
                }
                .drawBehind {
                    if (isVisible && safeDurationMs > 0L) {
                        val trackHeightPx = (if (isScrubbing) 4.dp else 2.5.dp).toPx()
                        val trackCorner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)
                        val trackTop = (size.height - trackHeightPx) / 2f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.28f),
                            topLeft = Offset(0f, trackTop),
                            size = Size(size.width, trackHeightPx),
                            cornerRadius = trackCorner,
                        )
                        val filledWidth = (size.width * progress).coerceIn(0f, size.width)
                        if (filledWidth > 0f) {
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(0f, trackTop),
                                size = Size(filledWidth, trackHeightPx),
                                cornerRadius = trackCorner,
                            )
                        }
                        val thumbRadiusPx = (if (isScrubbing) 6.dp else 4.dp).toPx()
                        val maxCenterX = (size.width - thumbRadiusPx).coerceAtLeast(thumbRadiusPx)
                        val thumbCenterX = filledWidth.coerceIn(thumbRadiusPx, maxCenterX)
                        drawCircle(
                            color = Color.White,
                            radius = thumbRadiusPx,
                            center = Offset(thumbCenterX, size.height / 2f),
                        )
                    }
                },
        )
    }
}
