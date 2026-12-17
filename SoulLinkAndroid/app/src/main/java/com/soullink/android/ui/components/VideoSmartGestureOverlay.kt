package com.soullink.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.exoplayer.ExoPlayer
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.VideoProcessor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

internal const val SMART_GESTURE_LONG_PRESS_MS = 250L
internal const val SMART_GESTURE_MULTI_TAP_WINDOW_MS = 280L
internal const val SMART_GESTURE_LOCK_THRESHOLD_DP = 40f
private const val BACKWARD_SEEK_TICK_MS = 120L
private const val BACKWARD_SEEK_STEP_MS = 300L
private const val MAX_CONCURRENT_HEARTS = 16

private enum class HorizontalGestureZone {
    LEFT,
    CENTER,
    RIGHT,
}

data class VideoLongPressSeekState(
    val isForward: Boolean,
    val isLocked: Boolean,
)

data class FloatingHeartBurst(
    val id: Long,
    val x: Float,
    val y: Float,
    val rotationDeg: Float,
)

/**
 * Lớp phủ cử chỉ cảm ứng thông minh (Smart Gesture Overlay) cho toàn bộ trình phát video:
 * - Chia ngang 3 vùng: Trái (1/3) — Giữa (1/3) — Phải (1/3).
 * - Nhấn giữ (> 250ms) ở 1/3 Trái hoặc 1/3 Phải để tua lùi (`<< 2x`) / tua tiến (`>> 2x`) liên tục.
 * - Vuốt xuống (> 40dp) khi đang nhấn giữ để Khóa tua (`Đã khóa tua`); chạm lại để hủy khóa.
 * - Vuốt lên (> 40dp) hoặc nhấc tay khi chưa khóa để dừng tua và trả về tốc độ `1x`.
 * - Chạm đơn (sau cửa sổ chờ multi-tap ~280ms) để đảo trạng thái Play/Pause.
 * - Chạm liên tục (nhịp cách nhau <= 280ms) để thả tim liên hoàn kiểu TikTok tại đúng tọa độ chạm.
 */
@Composable
fun BoxScope.SmartVideoGestureOverlay(
    player: ExoPlayer?,
    enabled: Boolean,
    durationMs: Long,
    onSingleTap: () -> Unit,
    onMultiTapLike: () -> Unit,
    modifier: Modifier = Modifier,
    heartSize: Dp = 84.dp,
    pillTopPadding: Dp = 12.dp,
    onSideSingleTap: (() -> Unit)? = null,
    onLongPressSeekActiveChanged: (Boolean) -> Unit = {},
    onSeekPositionUpdated: (Long) -> Unit = {},
) {
    val haptics = LocalSoulLinkHaptics.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val currentPlayer by rememberUpdatedState(player)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentDurationMs by rememberUpdatedState(durationMs)
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnSideSingleTap by rememberUpdatedState(onSideSingleTap)
    val currentOnMultiTapLike by rememberUpdatedState(onMultiTapLike)
    val currentOnSeekActiveChanged by rememberUpdatedState(onLongPressSeekActiveChanged)
    val currentOnSeekPosUpdated by rememberUpdatedState(onSeekPositionUpdated)

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var seekState by remember { mutableStateOf<VideoLongPressSeekState?>(null) }
    var seekDisplayPositionMs by remember { mutableLongStateOf(0L) }
    var wasPlayingBeforeSeek by remember { mutableStateOf(false) }

    val activeHearts = remember { mutableStateListOf<FloatingHeartBurst>() }
    var nextHeartId by remember { mutableLongStateOf(1L) }

    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var tapCountInWindow by remember { mutableIntStateOf(0) }
    var lastTapTimeMs by remember { mutableLongStateOf(0L) }

    fun spawnHeartAt(offset: Offset) {
        if (activeHearts.size >= MAX_CONCURRENT_HEARTS) {
            activeHearts.removeAt(0)
        }
        val rotation = Random.nextFloat() * 30f - 15f
        activeHearts.add(
            FloatingHeartBurst(
                id = nextHeartId++,
                x = offset.x,
                y = offset.y,
                rotationDeg = rotation,
            ),
        )
    }

    fun stopSeekAndRestore() {
        val active = seekState ?: return
        seekState = null
        currentOnSeekActiveChanged(false)
        val p = currentPlayer ?: return
        runCatching {
            p.setPlaybackSpeed(1f)
            if (active.isForward && !wasPlayingBeforeSeek && p.isPlaying) {
                p.pause()
            }
        }
    }

    // Dọn dẹp tốc độ phát 1x nếu player thay đổi hoặc overlay rời composition
    DisposableEffect(player) {
        onDispose {
            pendingTapJob?.cancel()
            runCatching { player?.setPlaybackSpeed(1f) }
        }
    }

    // Điều khiển tua nhanh 2x (tiến) hoặc tua lùi liên tục (-2x) khi seekState != null
    LaunchedEffect(seekState, player) {
        val state = seekState
        val p = currentPlayer
        if (state == null || p == null) {
            currentOnSeekActiveChanged(false)
            return@LaunchedEffect
        }
        currentOnSeekActiveChanged(true)
        if (state.isForward) {
            runCatching {
                p.setPlaybackSpeed(2f)
                if (!p.isPlaying) {
                    p.playWhenReady = true
                    p.play()
                }
            }
            while (seekState != null) {
                val pos = runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(seekDisplayPositionMs)
                seekDisplayPositionMs = pos
                currentOnSeekPosUpdated(pos)
                delay(100L)
            }
        } else {
            runCatching { p.setPlaybackSpeed(1f) }
            while (seekState != null) {
                val cur = runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(seekDisplayPositionMs)
                val target = (cur - BACKWARD_SEEK_STEP_MS).coerceAtLeast(0L)
                runCatching { p.seekTo(target) }
                seekDisplayPositionMs = target
                currentOnSeekPosUpdated(target)
                if (target <= 0L) {
                    delay(BACKWARD_SEEK_TICK_MS)
                } else {
                    delay(BACKWARD_SEEK_TICK_MS)
                }
            }
        }
    }

    val lockThresholdPx = with(density) { SMART_GESTURE_LOCK_THRESHOLD_DP.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    if (!currentEnabled) return@awaitEachGesture

                    // Nếu đang Khóa tua, chạm bất kỳ vào màn hình sẽ hủy khóa và dừng tua ngay
                    if (seekState?.isLocked == true) {
                        down.consume()
                        haptics.onSegmentTick()
                        stopSeekAndRestore()
                        // Chờ nhấc tay ra để không kích hoạt cử chỉ khác
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val active = event.changes.firstOrNull { it.id == down.id }
                            if (active == null || !active.pressed) break
                            active.consume()
                        }
                        return@awaitEachGesture
                    }

                    val downPos = down.position
                    val downTime = System.currentTimeMillis()
                    val touchSlop = viewConfiguration.touchSlop
                    val width = containerSize.width.coerceAtLeast(1).toFloat()
                    val zone = when {
                        downPos.x < width / 3f -> HorizontalGestureZone.LEFT
                        downPos.x > width * 2f / 3f -> HorizontalGestureZone.RIGHT
                        else -> HorizontalGestureZone.CENTER
                    }

                    var pointerUpBeforeLongPress = false
                    var movedBeforeLongPress = false

                    // Chờ trong cửa sổ 250ms để phân biệt Tap, Drag (cuộn trang/vuốt đóng) và Long-Press
                    val waitResult = withTimeoutOrNull(SMART_GESTURE_LONG_PRESS_MS) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change: PointerInputChange? = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                pointerUpBeforeLongPress = true
                                break
                            }
                            val dist = (change.position - downPos).getDistance()
                            if (dist > touchSlop) {
                                movedBeforeLongPress = true
                                break
                            }
                        }
                    }

                    if (movedBeforeLongPress) {
                        // Người dùng đang vuốt (Pager / Swipe-to-dismiss): nhường hoàn toàn cho cha
                        return@awaitEachGesture
                    }

                    if (pointerUpBeforeLongPress || waitResult != null) {
                        // Đây là Tap nhanh (< 250ms)
                        val now = System.currentTimeMillis()
                        if (now - downTime < SMART_GESTURE_LONG_PRESS_MS) {
                            pendingTapJob?.cancel()
                            val isWithinMultiTapWindow = (now - lastTapTimeMs) <= SMART_GESTURE_MULTI_TAP_WINDOW_MS
                            if (isWithinMultiTapWindow) {
                                tapCountInWindow += 1
                                lastTapTimeMs = now
                                haptics.onHeartReaction(true)
                                spawnHeartAt(downPos)
                                currentOnMultiTapLike()
                                pendingTapJob = scope.launch {
                                    delay(SMART_GESTURE_MULTI_TAP_WINDOW_MS)
                                    tapCountInWindow = 0
                                }
                            } else {
                                tapCountInWindow = 1
                                lastTapTimeMs = now
                                pendingTapJob = scope.launch {
                                    delay(SMART_GESTURE_MULTI_TAP_WINDOW_MS)
                                    if (tapCountInWindow == 1) {
                                        val sideCallback = currentOnSideSingleTap
                                        if (zone != HorizontalGestureZone.CENTER && sideCallback != null) {
                                            sideCallback()
                                        } else {
                                            currentOnSingleTap()
                                        }
                                    }
                                    tapCountInWindow = 0
                                }
                            }
                        }
                        return@awaitEachGesture
                    }

                    // Đã giữ > 250ms mà không di chuyển quá touchSlop:
                    // Nếu ở 1/3 Trái hoặc 1/3 Phải -> kích hoạt Long-Press Seek
                    if (zone == HorizontalGestureZone.LEFT || zone == HorizontalGestureZone.RIGHT) {
                        pendingTapJob?.cancel()
                        tapCountInWindow = 0

                        val isForward = zone == HorizontalGestureZone.RIGHT
                        val p = currentPlayer
                        if (p != null && (isForward || currentDurationMs > 0L || p.duration > 0L)) {
                            wasPlayingBeforeSeek = p.isPlaying
                            seekDisplayPositionMs = runCatching { p.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                            haptics.onSegmentTick()
                            seekState = VideoLongPressSeekState(
                                isForward = isForward,
                                isLocked = false,
                            )

                            var lockedByDrag = false
                            var cancelledByDragUp = false

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                change.consume()

                                val dy = change.position.y - downPos.y
                                if (dy >= lockThresholdPx) {
                                    if (!lockedByDrag) {
                                        lockedByDrag = true
                                        cancelledByDragUp = false
                                        haptics.onSegmentTick()
                                        seekState = VideoLongPressSeekState(
                                            isForward = isForward,
                                            isLocked = true,
                                        )
                                    }
                                } else if (dy <= -lockThresholdPx) {
                                    cancelledByDragUp = true
                                    lockedByDrag = false
                                    stopSeekAndRestore()
                                    break
                                } else if (lockedByDrag && abs(dy) < lockThresholdPx * 0.5f) {
                                    // Nếu kéo ngược lại vùng trung tâm trước khi nhấc tay thì bỏ khóa
                                    lockedByDrag = false
                                    seekState = VideoLongPressSeekState(
                                        isForward = isForward,
                                        isLocked = false,
                                    )
                                }
                            }

                            if (!lockedByDrag && !cancelledByDragUp) {
                                stopSeekAndRestore()
                            }
                        }
                    }
                }
            },
    ) {
        // Nhãn nổi tua nhanh (>> 2x / << 2x + mốc thời gian + trạng thái Đã khóa tua)
        val activeSeek = seekState
        AnimatedVisibility(
            visible = activeSeek != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = pillTopPadding)
                .zIndex(8f),
        ) {
            activeSeek?.let { state ->
                VideoLongPressSeekPill(
                    isForward = state.isForward,
                    isLocked = state.isLocked,
                    positionMs = seekDisplayPositionMs,
                )
            }
        }

        // Hiệu ứng tim bay liên hoàn kiểu TikTok tại đúng tọa độ (x, y)
        activeHearts.forEach { heart ->
            FloatingHeartItem(
                heart = heart,
                heartSize = heartSize,
                onFinished = { finishedId ->
                    activeHearts.removeAll { it.id == finishedId }
                },
            )
        }
    }
}

@Composable
private fun VideoLongPressSeekPill(
    isForward: Boolean,
    isLocked: Boolean,
    positionMs: Long,
) {
    val speedLabel = if (isForward) ">> 2x" else "<< 2x"
    val timeLabel = VideoProcessor.formatDurationMmSs(positionMs.coerceAtLeast(0L))
    Surface(
        color = Color(0xFF1C1C1E).copy(alpha = 0.92f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = speedLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.88f),
            )
            if (isLocked) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = Color(0xFFFF375F),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Đã khóa tua",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFF375F),
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingHeartItem(
    heart: FloatingHeartBurst,
    heartSize: Dp,
    onFinished: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val heartSizePx = with(density) { heartSize.toPx() }
    val scale = remember(heart.id) { Animatable(0.32f) }
    val offsetY = remember(heart.id) { Animatable(0f) }
    val alpha = remember(heart.id) { Animatable(1f) }

    LaunchedEffect(heart.id) {
        launch {
            scale.animateTo(
                targetValue = 1.15f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
        launch {
            offsetY.animateTo(
                targetValue = -130f,
                animationSpec = tween(durationMillis = 720),
            )
        }
        delay(340L)
        alpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 380),
        )
        onFinished(heart.id)
    }

    Icon(
        imageVector = Icons.Filled.Favorite,
        contentDescription = null,
        tint = Color(0xFFFF2D55),
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (heart.x - heartSizePx / 2f).roundToInt(),
                    y = (heart.y - heartSizePx / 2f + offsetY.value).roundToInt(),
                )
            }
            .size(heartSize)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = heart.rotationDeg
                this.alpha = alpha.value
            }
            .zIndex(9f),
    )
}
