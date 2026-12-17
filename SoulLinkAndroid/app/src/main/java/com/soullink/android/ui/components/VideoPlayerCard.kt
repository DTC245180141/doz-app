package com.soullink.android.ui.components

import com.soullink.android.service.DozMediaPlaybackController
import android.util.Log
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaCachePartition
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private const val VIDEO_LOG_TAG = "SoulLinkVideoPlayer"
internal const val VIDEO_PROGRESS_POLL_INTERVAL_MS = 250L
internal const val VIDEO_CONTROLS_AUTO_HIDE_MS = 2500L

internal fun calculateScrubProgress(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.coerceAtLeast(0L).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

internal fun calculateSeekTargetMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    return (fraction.coerceIn(0f, 1f) * durationMs.toFloat()).toLong().coerceIn(0L, durationMs)
}

internal fun formatProgressFractionText(positionMs: Long, durationMs: Long): String {
    val safePos = positionMs.coerceAtLeast(0L)
    val safeDur = durationMs.coerceAtLeast(0L)
    return "${VideoProcessor.formatDurationMmSs(safePos)} / ${VideoProcessor.formatDurationMmSs(safeDur)}"
}

/**
 * Thẻ video tự động phát trên Feed dùng chung một [ExoPlayer] duy nhất ở cấp màn hình:
 * - Chỉ gắn `AndroidView(PlayerView)` (`useController = false`) khi `isActive == true`.
 * - Các item không đạt ngưỡng hiển thị >= 60% chỉ dựng ảnh Thumbnail tĩnh qua Coil 3
 *   kèm nhãn thời lượng và nút bật/tắt tiếng nhanh ở góc dưới phải để giữ 120Hz khi cuộn.
 */
@OptIn(UnstableApi::class)
@Composable
fun FeedAutoPlayVideoCard(
    videoUrl: String?,
    thumbnailMediaId: String?,
    engine: SoulLinkEngine,
    sharedPlayer: ExoPlayer?,
    isActive: Boolean,
    isMuted: Boolean,
    isBuffering: Boolean,
    isFirstFrameRendered: Boolean,
    isManuallyPaused: Boolean,
    playbackErrorMessage: String?,
    onToggleMute: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onTogglePlayPause: () -> Unit = {},
    onDoubleTapLike: (() -> Unit)? = null,
    videoThumbnailUrl: String? = null,
    aspectRatio: Float = 16f / 9f,
    durationMs: Long = 0L,
) {
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val activePlayer = if (isActive && playbackErrorMessage == null) sharedPlayer else null
    val canControlInline = activePlayer != null
    var showControls by remember(isActive, sharedPlayer) { mutableStateOf(false) }
    var detectedAspectRatio by remember(videoUrl, videoThumbnailUrl, thumbnailMediaId) {
        mutableStateOf<Float?>(null)
    }

    if (activePlayer != null) {
        DisposableEffect(activePlayer) {
            val initialSize = activePlayer.videoSize
            if (initialSize.width > 0 && initialSize.height > 0) {
                val ratio = (initialSize.width * initialSize.pixelWidthHeightRatio) / initialSize.height
                if (ratio > 0f) {
                    detectedAspectRatio = ratio
                }
            }
            val sizeListener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val ratio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height
                        if (ratio > 0f) {
                            detectedAspectRatio = ratio
                        }
                    }
                }
            }
            activePlayer.addListener(sizeListener)
            onDispose {
                activePlayer.removeListener(sizeListener)
            }
        }
    }

    val rawAspectRatio = detectedAspectRatio ?: aspectRatio
    val isVerticalVideo = rawAspectRatio < 1f
    val containerAspectRatio = rawAspectRatio.coerceIn(4f / 5f, 1.85f)
    val targetResizeMode = if (isVerticalVideo) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    val hasCachedThumb by produceState(initialValue = false, key1 = thumbnailMediaId, key2 = engine) {
        value = if (thumbnailMediaId.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { engine.hasCachedMedia(thumbnailMediaId) }
        }
    }
    val hasRemoteThumb = !videoThumbnailUrl.isNullOrBlank()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(containerAspectRatio)
            .iosPress(
                scaleDown = IosPressScale.CARD_OR_MEDIA,
                alphaDown = IosPressScale.ALPHA_DOWN,
                enabled = !videoUrl.isNullOrBlank(),
            ) {
                haptics.onSegmentTick()
                when {
                    playbackErrorMessage != null -> onRetry()
                    else -> onOpenFullScreen()
                }
            }
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF000000)),
        contentAlignment = Alignment.Center,
    ) {
        if (activePlayer != null) {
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
                        resizeMode = targetResizeMode
                        keepScreenOn = true
                        player = activePlayer
                    }
                },
                update = { pv ->
                    if (pv.resizeMode != targetResizeMode) {
                        pv.resizeMode = targetResizeMode
                    }
                    if (pv.player !== activePlayer) {
                        pv.player = activePlayer
                    }
                },
                onRelease = { pv ->
                    pv.player = null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Giữ ảnh Thumbnail tĩnh phủ trên SurfaceView cho tới khi khung hình đầu tiên render xong
        // hoặc khi video đang ở trạng thái chờ cuộn tới để tránh nháy đen và giữ cuộn 120Hz.
        if (!canControlInline || !isFirstFrameRendered) {
            VideoThumbnailBackdrop(
                hasCachedThumb = hasCachedThumb,
                thumbnailMediaId = thumbnailMediaId,
                hasRemoteThumb = hasRemoteThumb,
                videoThumbnailUrl = videoThumbnailUrl,
                imageLoader = imageLoader,
                onAspectRatioDetected = { ratio ->
                    if (detectedAspectRatio == null && ratio > 0f) {
                        detectedAspectRatio = ratio
                    }
                },
            )
        }

        when {
            playbackErrorMessage != null -> {
                VideoErrorOverlay(message = playbackErrorMessage)
            }
            isActive && isBuffering -> {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(32.dp),
                )
            }
            !canControlInline -> {
                VideoPlayIconBadge()
            }
        }

        VideoQualityDurationBadge(durationMs = durationMs)

        VideoMuteToggleButton(
            isMuted = isMuted,
            onToggle = {
                haptics.onSegmentTick()
                onToggleMute()
            },
        )
    }
}

private val DEFAULT_NO_OP_PLAY_PAUSE: () -> Unit = {}

@Composable
private fun BoxScope.ActiveFeedVideoControllerOverlay(
    player: ExoPlayer,
    isBuffering: Boolean,
    isManuallyPaused: Boolean,
    fallbackDurationMs: Long,
    showControls: Boolean,
    onShowControlsChange: (Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenFullScreen: (() -> Unit)? = null,
    onDoubleTapLike: (() -> Unit)? = null,
) {
    val haptics = LocalSoulLinkHaptics.current
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var durationMs by remember(player, fallbackDurationMs) {
        mutableLongStateOf(player.duration.takeIf { it > 0L } ?: fallbackDurationMs.coerceAtLeast(0L))
    }
    var currentPositionMs by remember(player) {
        mutableLongStateOf(player.currentPosition.coerceAtLeast(0L))
    }
    var isScrubbing by remember(player) { mutableStateOf(false) }
    var scrubPositionMs by remember(player) { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = player.duration
                if (dur > 0L) {
                    durationMs = dur
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    // Đồng bộ currentPosition & duration mỗi 250ms chỉ khi đang phát và người dùng không kéo tua.
    // Khi item cuộn khỏi màn hình, ActiveFeedVideoControllerOverlay rời khỏi composition và hủy coroutine ngay.
    LaunchedEffect(player, isPlaying, isScrubbing) {
        val dur = player.duration
        if (dur > 0L) {
            durationMs = dur
        }
        if (!isScrubbing) {
            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
        }
        while (isPlaying && !isScrubbing) {
            delay(VIDEO_PROGRESS_POLL_INTERVAL_MS)
            val updatedDur = player.duration
            if (updatedDur > 0L) {
                durationMs = updatedDur
            }
            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
        }
    }

    // Tự động ẩn bộ điều khiển sau 2.5 giây khi đang phát
    LaunchedEffect(showControls, isPlaying, isScrubbing) {
        if (showControls && isPlaying && !isScrubbing) {
            delay(VIDEO_CONTROLS_AUTO_HIDE_MS)
            onShowControlsChange(false)
        }
    }

    // Lớp phủ cử chỉ cảm ứng thông minh (nằm dưới nút Play/Pause, thanh tua và nút Loa)
    SmartVideoGestureOverlay(
        player = player,
        enabled = true,
        durationMs = durationMs.coerceAtLeast(0L),
        onSingleTap = {
            haptics.onSegmentTick()
            onTogglePlayPause()
        },
        onMultiTapLike = {
            onDoubleTapLike?.invoke()
        },
        heartSize = 68.dp,
        pillTopPadding = 10.dp,
        onSeekPositionUpdated = { pos ->
            if (!isScrubbing) {
                currentPositionMs = pos
            }
        },
        modifier = Modifier.zIndex(1f),
    )

    // Nếu người dùng vừa bấm Pause trên card, hiện rõ nút Play ở giữa nếu overlay đang ẩn
    val effectiveShowCenterPlay = !isBuffering && (showControls || isManuallyPaused || !isPlaying)
    AnimatedVisibility(
        visible = effectiveShowCenterPlay,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.Center)
            .zIndex(2f),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .iosPress(
                    scaleDown = IosPressScale.ICON_OR_SMALL,
                    alphaDown = IosPressScale.ALPHA_DOWN,
                ) {
                    haptics.onSegmentTick()
                    onTogglePlayPause()
                }
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.60f)),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Tạm dừng" else "Phát tiếp",
                tint = Color.White,
                modifier = Modifier.size(32.dp),
            )
        }
    }

    AnimatedVisibility(
        visible = showControls,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .zIndex(2.5f),
    ) {
        val displayPosMs = if (isScrubbing) scrubPositionMs else currentPositionMs
        val safeDurationMs = durationMs.coerceAtLeast(0L)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 6.dp),
        ) {
            VideoSeekSlider(
                displayPositionMs = displayPosMs,
                durationMs = safeDurationMs,
                onScrubbingChange = { nextPos ->
                    isScrubbing = true
                    scrubPositionMs = nextPos
                },
                onScrubFinished = {
                    if (safeDurationMs > 0L) {
                        player.seekTo(scrubPositionMs)
                        currentPositionMs = scrubPositionMs
                    }
                    isScrubbing = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(end = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatProgressFractionText(displayPosMs, safeDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )

                if (onOpenFullScreen != null) {
                    val fullscreenInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onOpenFullScreen()
                        },
                        interactionSource = fullscreenInteraction,
                        modifier = Modifier
                            .size(36.dp)
                            .iosPressEffect(
                                interactionSource = fullscreenInteraction,
                                scaleDown = IosPressScale.ICON_OR_SMALL,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = "Xem toàn màn hình",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoSeekSlider(
    displayPositionMs: Long,
    durationMs: Long,
    onScrubbingChange: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val sliderValue = calculateScrubProgress(displayPositionMs, safeDurationMs)
    Slider(
        value = sliderValue,
        onValueChange = { fraction ->
            if (safeDurationMs > 0L) {
                onScrubbingChange(calculateSeekTargetMs(fraction, safeDurationMs))
            }
        },
        onValueChangeFinished = onScrubFinished,
        enabled = safeDurationMs > 0L,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color.White.copy(alpha = 0.34f),
        ),
        modifier = modifier,
    )
}

/**
 * Trình phát Video nhúng chuẩn Media3 `ExoPlayer` + `PlayerView` cho Chat & Nhóm:
 * - Nối đầy đủ URL máy chủ (`BASE_URL + relativeMediaPath`) qua `engine.resolveServerUrl(...)`
 *   trước khi tạo `MediaItem` và truyền vào `ExoPlayer` kèm xác thực Zero-Trust HMAC + JWT.
 * - Hiển thị ảnh thumbnail nhẹ (`EncryptedMediaModel` hoặc `ProtectedRemoteImageModel`) trước khi
 *   người dùng bấm Play để không chiếm RAM bộ giải mã video hàng loạt khi cuộn.
 * - Tự động tạm dừng & giải phóng hoàn toàn buffer `ExoPlayer` khi cuộn ra khỏi màn hình
 *   (`onVisibilityChanged`) hoặc khi app vào nền (`Lifecycle.Event.ON_STOP`) để giữ RAM <= 150 MB.
 */
@OptIn(UnstableApi::class)
@Composable
fun SoulLinkVideoPlayerCard(
    videoUrl: String?,
    thumbnailMediaId: String?,
    engine: SoulLinkEngine,
    modifier: Modifier = Modifier,
    videoThumbnailUrl: String? = null,
    aspectRatio: Float = 16f / 9f,
    durationMs: Long = 0L,
    cachePartition: MediaCachePartition = MediaCachePartition.CHAT,
    onOpenFullScreen: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Nối đầy đủ BASE_URL + relativeMediaPath giống cách xử lý ảnh để ExoPlayer luôn có URL hợp lệ
    val resolvedVideoUrl = remember(videoUrl, engine) {
        val raw = videoUrl?.trim().orEmpty()
        if (raw.isEmpty()) null else engine.resolveServerUrl(raw)
    }

    var isVisibleInViewport by remember { mutableStateOf(true) }
    var playbackRequested by rememberSaveable(resolvedVideoUrl) { mutableStateOf(false) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var savedPositionMs by rememberSaveable(resolvedVideoUrl) { mutableLongStateOf(0L) }
    var resumeOnStart by rememberSaveable(resolvedVideoUrl) { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isMuted by rememberSaveable(resolvedVideoUrl) { mutableStateOf(true) }
    var preferSoftwareDecoder by remember(resolvedVideoUrl) { mutableStateOf(false) }
    var playbackErrorMessage by remember { mutableStateOf<String?>(null) }
    var playerInstance by remember { mutableStateOf<ExoPlayer?>(null) }
    var showFullScreenViewer by remember { mutableStateOf(false) }

    val hasCachedThumb by produceState(initialValue = false, key1 = thumbnailMediaId, key2 = engine) {
        value = if (thumbnailMediaId.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { engine.hasCachedMedia(thumbnailMediaId) }
        }
    }
    val hasRemoteThumb = !videoThumbnailUrl.isNullOrBlank()

    // Tự động dừng và giải phóng toàn bộ buffer ExoPlayer khi cuộn khỏi màn hình hoặc app xuống nền (ON_STOP)
    DisposableEffect(playbackRequested, isVisibleInViewport, isAppStopped, resolvedVideoUrl, preferSoftwareDecoder) {
        val targetUrl = resolvedVideoUrl?.takeIf { it.isNotBlank() }
        if (!playbackRequested || !isVisibleInViewport || isAppStopped || targetUrl == null) {
            playerInstance?.let { active ->
                savedPositionMs = active.currentPosition.coerceAtLeast(savedPositionMs)
                active.stop()
                active.release()
            }
            playerInstance = null
            isBuffering = false
            if (!isVisibleInViewport && playbackRequested) {
                playbackRequested = false
                resumeOnStart = false
                savedPositionMs = 0L
            }
            return@DisposableEffect onDispose {}
        }

        playbackErrorMessage = null
        val player = VideoProcessor.createLowRamExoPlayer(
            context = context,
            engine = engine,
            cachePartition = cachePartition,
            preferSoftwareDecoders = preferSoftwareDecoder,
        )
        var audioFallbackAttempted = false
        var signedUrlRetryCount = 0
        var activeSignedUrl: String = targetUrl
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) {
                    savedPositionMs = 0L
                    player.seekTo(0L)
                    player.pause()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!audioFallbackAttempted && VideoProcessor.isAudioDecodingError(error)) {
                    audioFallbackAttempted = true
                    if (VideoProcessor.tryDisableAudioTrackAndReprepare(player, VIDEO_LOG_TAG, targetUrl, error)) {
                        playbackErrorMessage = null
                        isBuffering = true
                        return
                    }
                }
                if (!preferSoftwareDecoder && VideoProcessor.isVideoDecodingError(error)) {
                    Log.w(
                        VIDEO_LOG_TAG,
                        "Hardware video decoder failed (${error.errorCodeName}) for [$targetUrl]; falling back to standard Android software decoder",
                        error,
                    )
                    savedPositionMs = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(savedPositionMs)
                    playbackErrorMessage = null
                    isBuffering = true
                    preferSoftwareDecoder = true
                    return
                }
                if (MediaSignedUrlRefresher.isHttp403Error(error) &&
                    signedUrlRetryCount < MediaSignedUrlRefresher.MAX_SIGNED_URL_RETRIES
                ) {
                    signedUrlRetryCount += 1
                    playbackErrorMessage = null
                    isBuffering = true
                    MediaSignedUrlRefresher.retryPlaybackWithRefreshedSignedUrl(
                        context = context,
                        engine = engine,
                        player = player,
                        currentUrl = activeSignedUrl,
                        isStillActive = { playerInstance === player },
                        onRefreshed = { newUrl -> activeSignedUrl = newUrl },
                        onFailed = {
                            isBuffering = false
                            playbackErrorMessage = "Liên kết video đã hết hạn. Bấm để thử lại."
                        },
                    )
                    return
                }
                if (VideoProcessor.isVideoNotFoundError(error)) {
                    Log.w(VIDEO_LOG_TAG, "Video trả về 404/410 [$targetUrl]: ${error.message}")
                    isBuffering = false
                    playbackErrorMessage = "Video này không còn tồn tại hoặc đã bị xóa"
                    return
                }
                Log.e(
                    VIDEO_LOG_TAG,
                    "Lỗi phát video [$targetUrl] (mã=${error.errorCodeName}): ${error.message}",
                    error,
                )
                isBuffering = false
                playbackErrorMessage = "Không thể phát video (${error.errorCodeName}). Bấm để thử lại."
            }
        }
        player.addListener(listener)
        VideoProcessor.applyVideoAudioFocus(player, isMuted = isMuted)
        player.setMediaItem(MediaItem.fromUri(targetUrl))
        if (savedPositionMs > 0L) {
            player.seekTo(savedPositionMs)
        }
        if (!isMuted) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
        player.prepare()
        player.playWhenReady = true
        playerInstance = player

        onDispose {
            savedPositionMs = player.currentPosition.coerceAtLeast(0L)
            player.removeListener(listener)
            player.stop()
            player.release()
            if (playerInstance === player) {
                playerInstance = null
            }
            isBuffering = false
        }
    }

    // Lắng nghe vòng đời ON_STOP / ON_START để giải phóng buffer ExoPlayer khi vào nền và khôi phục khi quay lại
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    playerInstance?.pause()
                }
                Lifecycle.Event.ON_STOP -> {
                    if (playbackRequested) {
                        savedPositionMs = playerInstance?.currentPosition?.coerceAtLeast(0L) ?: savedPositionMs
                        resumeOnStart = true
                    }
                    isAppStopped = true
                }
                Lifecycle.Event.ON_START -> {
                    isAppStopped = false
                    if (resumeOnStart && isVisibleInViewport) {
                        playbackRequested = true
                    }
                    resumeOnStart = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(playerInstance, isMuted) {
        val active = playerInstance ?: return@LaunchedEffect
        VideoProcessor.applyVideoAudioFocus(active, isMuted = isMuted)
        if (!isMuted && (active.isPlaying || active.playWhenReady)) {
            DozMediaPlaybackController.pauseIfPlaying()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.6f, 1.85f))
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF000000))
            .onVisibilityChanged(minFractionVisible = 0.05f) { visible ->
                isVisibleInViewport = visible
            },
        contentAlignment = Alignment.Center,
    ) {
        val activePlayer = playerInstance
        if (activePlayer != null && playbackErrorMessage == null) {
            var showChatVideoControls by remember(activePlayer) { mutableStateOf(true) }
            var isChatVideoManuallyPaused by remember(activePlayer) { mutableStateOf(false) }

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
                        player = activePlayer
                    }
                },
                update = { pv ->
                    if (pv.player !== activePlayer) {
                        pv.player = activePlayer
                    }
                },
                onRelease = { pv ->
                    pv.player = null
                },
                modifier = Modifier.fillMaxSize(),
            )

            ActiveFeedVideoControllerOverlay(
                player = activePlayer,
                isBuffering = isBuffering,
                isManuallyPaused = isChatVideoManuallyPaused,
                fallbackDurationMs = durationMs,
                showControls = showChatVideoControls,
                onShowControlsChange = { showChatVideoControls = it },
                onTogglePlayPause = {
                    showChatVideoControls = true
                    if (activePlayer.isPlaying) {
                        isChatVideoManuallyPaused = true
                        activePlayer.pause()
                    } else {
                        isChatVideoManuallyPaused = false
                        activePlayer.playWhenReady = true
                        activePlayer.play()
                    }
                },
                onOpenFullScreen = null,
                onDoubleTapLike = null,
            )
        } else {
            // Hiển thị ảnh xem trước và mở thẳng trình phát toàn màn hình kiểu TikTok khi bấm vào
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = !resolvedVideoUrl.isNullOrBlank()) {
                        haptics.onSegmentTick()
                        val url = resolvedVideoUrl ?: return@clickable
                        if (onOpenFullScreen != null) {
                            onOpenFullScreen(url)
                        } else {
                            showFullScreenViewer = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                VideoThumbnailBackdrop(
                    hasCachedThumb = hasCachedThumb,
                    thumbnailMediaId = thumbnailMediaId,
                    hasRemoteThumb = hasRemoteThumb,
                    videoThumbnailUrl = videoThumbnailUrl,
                    imageLoader = imageLoader,
                )

                val errMsg = playbackErrorMessage
                if (errMsg != null) {
                    VideoErrorOverlay(message = errMsg)
                } else {
                    VideoPlayIconBadge()
                }
            }
        }

        if (isBuffering && activePlayer != null && playbackErrorMessage == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(32.dp),
            )
        }

        VideoQualityDurationBadge(durationMs = durationMs)

        if (activePlayer != null && playbackErrorMessage == null) {
            VideoMuteToggleButton(
                isMuted = isMuted,
                onToggle = {
                    haptics.onSegmentTick()
                    isMuted = !isMuted
                },
            )
        }
    }

    val fullScreenUrl = resolvedVideoUrl
    if (showFullScreenViewer && fullScreenUrl != null) {
        val syntheticPost = remember(fullScreenUrl, thumbnailMediaId, videoThumbnailUrl) {
            FeedPostUiModel(
                id = "inline-video:${fullScreenUrl.hashCode()}",
                authorId = "",
                authorUsername = "",
                authorDisplayName = "Video",
                authorAvatarUrl = null,
                content = "",
                videoUrl = fullScreenUrl,
                videoThumbnailUrl = videoThumbnailUrl,
                videoThumbnailMediaId = thumbnailMediaId,
                mediaType = "video",
                likesCount = 0L,
                commentsCount = 0L,
                isLiked = false,
                createdAt = "",
            )
        }
        FullScreenVideoViewer(
            post = syntheticPost,
            videoUrl = fullScreenUrl,
            initialPositionMs = 0L,
            isOwnPost = false,
            isDeletingPost = false,
            engine = engine,
            imageLoader = imageLoader,
            onDeletePost = { Result.success(Unit) },
            onDismiss = { showFullScreenViewer = false },
        )
    }
}

@Composable
private fun VideoThumbnailBackdrop(
    hasCachedThumb: Boolean,
    thumbnailMediaId: String?,
    hasRemoteThumb: Boolean,
    videoThumbnailUrl: String?,
    imageLoader: ImageLoader,
    onAspectRatioDetected: (Float) -> Unit = {},
) {
    when {
        hasCachedThumb && !thumbnailMediaId.isNullOrBlank() -> {
            val request = rememberFeedCardImageRequest(
                model = EncryptedMediaModel(mediaId = thumbnailMediaId),
                heightDp = 210.dp,
            )
            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = "Ảnh xem trước video",
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) {
                        onAspectRatioDetected(size.width / size.height)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        hasRemoteThumb && !videoThumbnailUrl.isNullOrBlank() -> {
            val request = rememberFeedCardImageRequest(
                model = ProtectedRemoteImageModel(videoThumbnailUrl),
                heightDp = 210.dp,
            )
            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = "Ảnh xem trước video",
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) {
                        onAspectRatioDetected(size.width / size.height)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        else -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.38f),
                    modifier = Modifier.size(44.dp),
                )
            }
        }
    }
}

@Composable
private fun VideoPlayIconBadge() {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.60f)),
    ) {
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = "Phát video",
            tint = Color.White,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun VideoErrorOverlay(message: String) {
    Surface(
        color = Color.Black.copy(alpha = 0.78f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.padding(horizontal = 18.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = Color(0xFFFF8A80),
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun BoxScope.VideoQualityDurationBadge(durationMs: Long) {
    val activeQualityBadge by NetworkStateMonitor.lastExportedVideoQualityBadge.collectAsState()
    Row(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.58f),
            shape = RoundedCornerShape(999.dp),
        ) {
            val label = if (durationMs > 0L) {
                "$activeQualityBadge · ${VideoProcessor.formatDurationLabel(durationMs)}"
            } else {
                activeQualityBadge
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BoxScope.VideoMuteToggleButton(
    isMuted: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .zIndex(3f)
            .padding(4.dp)
            .size(48.dp)
            .iosPress(
                scaleDown = IosPressScale.ICON_OR_SMALL,
                alphaDown = IosPressScale.ALPHA_DOWN,
                onClick = onToggle,
            )
            .clip(CircleShape),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f)),
        ) {
            Icon(
                imageVector = if (isMuted) {
                    Icons.AutoMirrored.Filled.VolumeOff
                } else {
                    Icons.AutoMirrored.Filled.VolumeUp
                },
                contentDescription = if (isMuted) "Bật âm thanh" else "Tắt âm thanh",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
