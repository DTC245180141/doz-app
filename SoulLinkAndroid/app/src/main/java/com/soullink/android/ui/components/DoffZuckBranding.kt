package com.soullink.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soullink.android.R

private val MeyinPink = Color(0xFFFF5FA2)
private val MeyinPurple = Color(0xFF8B5CF6)

/**
 * Nền dọc Meyin kèm hiệu ứng ánh sáng gợn sóng nhẹ (shimmer wave + radial ripple)
 * chạy mượt 60 FPS trên GPU và lớp phủ giảm chói tinh tế cho OLED Dark Mode.
 */
@Composable
fun MeyinLuminousBackground(
    @DrawableRes drawableRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    darkScrimAlpha: Float = 0.24f,
    lightScrimAlpha: Float = 0.06f,
) {
    val isDark = isSystemInDarkTheme()
    val infiniteTransition = rememberInfiniteTransition(label = "meyin_luminous_bg")

    val waveProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "meyin_shimmer_wave",
    )
    val rippleProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "meyin_radial_ripple",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        // Hiệu ứng ánh sáng gợn sóng nhẹ (alpha 0.08f - 0.18f) không che mờ logo trung tâm
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Auto },
        ) {
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.5f, h * 0.48f)

            // 1. Sóng ánh sáng chéo lướt chậm mượt mà
            val sweepShift = (waveProgress * 2.2f - 0.6f) * (w + h)
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        MeyinPink.copy(alpha = 0.09f),
                        Color.White.copy(alpha = 0.15f),
                        MeyinPurple.copy(alpha = 0.10f),
                        Color.Transparent,
                    ),
                    start = Offset(sweepShift - w * 0.45f, sweepShift * 0.55f - h * 0.35f),
                    end = Offset(sweepShift + w * 0.35f, sweepShift * 0.55f + h * 0.45f),
                ),
            )

            // 2. Vòng gợn sáng lan tỏa dịu mắt từ tâm logo
            val minRadius = w * 0.18f
            val maxRadius = maxOf(w, h) * 0.68f
            val currentRadius = minRadius + (maxRadius - minRadius) * rippleProgress
            val rippleAlpha = (1f - rippleProgress) * 0.14f + 0.04f * (1f - rippleProgress)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        MeyinPink.copy(alpha = rippleAlpha.coerceIn(0f, 0.16f)),
                        Color.White.copy(alpha = (rippleAlpha * 0.85f).coerceIn(0f, 0.14f)),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = currentRadius,
                ),
                radius = currentRadius,
                center = center,
            )
        }

        // Lớp scrim tinh tế giảm chói trên màn hình OLED Dark Mode
        val scrimAlpha = if (isDark) darkScrimAlpha else lightScrimAlpha
        if (scrimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha)),
            )
        }
    }
}

/**
 * Màn hình chào Meyin hiển thị khi mở app, dùng nền Meyin1 với sóng sáng nhẹ.
 */
@Composable
fun DoffZuckSplashOverlay(
    modifier: Modifier = Modifier,
) {
    MeyinLuminousBackground(
        drawableRes = R.drawable.splash_meyin,
        contentDescription = "Meyin Splash",
        modifier = modifier,
        darkScrimAlpha = 0.22f,
        lightScrimAlpha = 0.04f,
    )
}

/**
 * Biểu tượng chữ "Y" gradient hồng–tím mềm mại đồng bộ thương hiệu Meyin kèm vòng tròn vệt sáng
 * xoay 360° mượt 60 FPS — dùng chung thay cho MeyinLoadingIndicator trên toàn ứng dụng.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun MeyinLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    tint: Color = MeyinPink,
    color: Color = Color.Unspecified,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = 0.dp,
    isRefreshing: Boolean = true,
    progress: (() -> Float)? = null,
) {
    val resolvedTint = if (color != Color.Unspecified) color else tint
    val infiniteTransition = rememberInfiniteTransition(label = "meyin_y_refresh")
    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "meyin_ring_rotation",
    )

    val ringAlpha by animateFloatAsState(
        targetValue = if (isRefreshing) 0.95f else 0.24f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "meyin_ring_alpha",
    )
    val ringScale by animateFloatAsState(
        targetValue = if (isRefreshing) 1.0f else 0.86f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "meyin_ring_scale",
    )

    val useCustomTint = resolvedTint != MeyinPink && resolvedTint != Color(0xFF38BDF8)
    val yBrush = if (useCustomTint) {
        Brush.linearGradient(listOf(resolvedTint, resolvedTint.copy(alpha = 0.85f)))
    } else {
        Brush.linearGradient(listOf(MeyinPink, MeyinPurple))
    }

    val ringColors = if (useCustomTint) {
        listOf(
            Color.Transparent,
            resolvedTint.copy(alpha = ringAlpha * 0.45f),
            resolvedTint.copy(alpha = ringAlpha),
            Color.White.copy(alpha = ringAlpha * 0.85f),
            Color.Transparent,
        )
    } else {
        listOf(
            Color.Transparent,
            MeyinPink.copy(alpha = ringAlpha * 0.45f),
            MeyinPink.copy(alpha = ringAlpha),
            MeyinPurple.copy(alpha = ringAlpha),
            Color.White.copy(alpha = ringAlpha * 0.9f),
            Color.Transparent,
        )
    }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h / 2f)

        // 1. Vòng tròn tiến trình / vệt sáng xoay 360° xung quanh chữ Y
        val ringStrokeWidth = (w * 0.095f).coerceAtLeast(1.8f)
        val ringRadius = (minOf(w, h) / 2f - ringStrokeWidth) * ringScale
        val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
        val arcSize = Size(ringRadius * 2f, ringRadius * 2f)

        // Vòng nền mờ cố định
        drawCircle(
            color = (if (useCustomTint) resolvedTint else MeyinPurple).copy(alpha = ringAlpha * 0.16f),
            radius = ringRadius,
            center = center,
            style = Stroke(width = ringStrokeWidth * 0.7f),
        )

        // Vệt sáng xoay 360° (hoặc theo progress nếu có)
        val sweep = if (progress != null) {
            (progress().coerceIn(0f, 1f) * 360f).coerceAtLeast(24f)
        } else {
            300f
        }
        rotate(degrees = if (isRefreshing) rotationAngle else 0f, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(colors = ringColors, center = center),
                startAngle = 0f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = ringStrokeWidth, cap = StrokeCap.Round),
            )
        }

        // 2. Chữ "Y" mềm mại bo tròn nét ở trung tâm
        val yStrokeWidth = (w * 0.125f).coerceAtLeast(2.0f)
        val yTop = h * 0.28f
        val yMid = h * 0.53f
        val yBottom = h * 0.74f
        val yLeft = w * 0.30f
        val yRight = w * 0.70f

        val yLeftWing = Path().apply {
            moveTo(yLeft, yTop)
            quadraticTo(w * 0.36f, h * 0.45f, center.x, yMid)
            lineTo(center.x, yBottom)
        }
        val yRightWing = Path().apply {
            moveTo(yRight, yTop)
            quadraticTo(w * 0.64f, h * 0.45f, center.x, yMid)
        }

        // Hào quang nhẹ sau chữ Y
        drawPath(
            path = yLeftWing,
            color = (if (useCustomTint) resolvedTint else MeyinPink).copy(alpha = 0.24f),
            style = Stroke(width = yStrokeWidth * 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = yRightWing,
            color = (if (useCustomTint) resolvedTint else MeyinPurple).copy(alpha = 0.24f),
            style = Stroke(width = yStrokeWidth * 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Nét chính gradient hồng–tím bo tròn
        drawPath(
            path = yLeftWing,
            brush = yBrush,
            style = Stroke(width = yStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = yRightWing,
            brush = yBrush,
            style = Stroke(width = yStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * Alias tương thích ngược cho `MeyinLoadingIndicator`.
 */
@Composable
fun DoffZuckRefreshIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    tint: Color = MeyinPink,
    isRefreshing: Boolean = true,
) {
    MeyinLoadingIndicator(
        modifier = modifier,
        size = size,
        tint = tint,
        isRefreshing = isRefreshing,
    )
}

/**
 * Indicator kéo-để-làm-mới (Pull-to-Refresh) chuẩn thương hiệu Meyin cho PullToRefreshBox.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeyinPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    val fraction = state.distanceFraction.coerceIn(0f, 1.3f)
    if (isRefreshing || fraction > 0.04f) {
        Surface(
            modifier = modifier
                .padding(top = 12.dp)
                .graphicsLayer {
                    val scale = if (isRefreshing) 1f else fraction.coerceIn(0.45f, 1f)
                    scaleX = scale
                    scaleY = scale
                    alpha = if (isRefreshing) 1f else fraction.coerceIn(0f, 1f)
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
        ) {
            MeyinLoadingIndicator(
                modifier = Modifier.padding(7.dp),
                size = 26.dp,
                isRefreshing = isRefreshing,
                progress = if (isRefreshing) null else ({ fraction.coerceIn(0f, 1f) }),
            )
        }
    }
}
