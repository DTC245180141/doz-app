package com.soullink.android.ui.theme.glass

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlin.math.abs

/**
 * Trạng thái vòng đời Foreground/Background của toàn ứng dụng (true khi >= ON_START,
 * false khi ON_STOP).
 */
val LocalAppInForeground = staticCompositionLocalOf { true }

/**
 * Stub tương thích ngược cho motion state: đã vô hiệu hóa vòng lặp shader & cảm biến
 * kính lỏng để đạt hiệu năng GPU tối đa trên bề mặt Material 3 đặc.
 */
@Stable
class LiquidGlassMotionState {
    internal val touchXState = mutableFloatStateOf(-1f)
    internal val touchYState = mutableFloatStateOf(-1f)
    internal val velocityScalarState = mutableFloatStateOf(0f)
    internal val swipeDirXState = mutableFloatStateOf(0.7071f)
    internal val swipeDirYState = mutableFloatStateOf(0.7071f)
    internal val ripplePhaseState = mutableFloatStateOf(0f)
    internal val timeSecondsState = mutableFloatStateOf(0f)

    fun setPaused(paused: Boolean, scope: CoroutineScope) = Unit

    fun onPointerTouch(localPos: Offset, delta: Offset, scope: CoroutineScope) = Unit

    fun onScrollDelta(dx: Float, dy: Float, scope: CoroutineScope) = Unit

    fun onFlingVelocity(velocityX: Float, velocityY: Float, scope: CoroutineScope) = Unit

    fun triggerRippleAt(localPos: Offset, scope: CoroutineScope) = Unit
}

@Composable
fun rememberLiquidGlassMotionState(): LiquidGlassMotionState = remember { LiquidGlassMotionState() }

@Composable
fun rememberLifecycleAwareLoopFloat(
    initialValue: Float,
    targetValue: Float,
    durationMillis: Int,
    easing: Easing,
    repeatMode: RepeatMode = RepeatMode.Reverse,
): State<Float> {
    val anim = remember { Animatable(initialValue) }
    val inForeground = LocalAppInForeground.current

    LaunchedEffect(inForeground, initialValue, targetValue, durationMillis, repeatMode) {
        if (!inForeground) return@LaunchedEffect
        val span = abs(targetValue - initialValue).coerceAtLeast(0.0001f)
        var forward = true
        while (isActive) {
            val dest = if (forward) targetValue else initialValue
            val remainingRatio = (abs(dest - anim.value) / span).coerceIn(0.05f, 1f)
            val stepMs = (durationMillis * remainingRatio).toInt().coerceAtLeast(16)
            anim.animateTo(
                targetValue = dest,
                animationSpec = tween(durationMillis = stepMs, easing = easing),
            )
            when (repeatMode) {
                RepeatMode.Reverse -> forward = !forward
                RepeatMode.Restart -> {
                    anim.snapTo(initialValue)
                    forward = true
                }
            }
        }
    }
    return anim.asState()
}

private object NoOpNestedScrollConnection : NestedScrollConnection

@Composable
fun rememberLiquidGlassScrollConnection(
    motionState: LiquidGlassMotionState,
    scope: CoroutineScope,
): NestedScrollConnection = NoOpNestedScrollConnection

fun Modifier.liquidGlassScrollMotion(
    connection: NestedScrollConnection,
): Modifier = this

internal object LiquidGlassGyroTracker {
    val tiltXState = mutableFloatStateOf(0f)
    val tiltYState = mutableFloatStateOf(0f)

    fun acquire(context: Context) = Unit
    fun release() = Unit
    fun setAppInForeground(inForeground: Boolean, context: Context) = Unit
}
