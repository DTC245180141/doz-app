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
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.soullink.android.R

private val MeyinPink = Color(0xFFFF5FA2)
private val MeyinPurple = Color(0xFF8B5CF6)
private val MeyinWaveColors = listOf(
    Color.Transparent,
    MeyinPink.copy(alpha = 0.09f),
    Color.White.copy(alpha = 0.15f),
    MeyinPurple.copy(alpha = 0.10f),
    Color.Transparent,
)
private val MeyinRippleColors = listOf(
    Color.Transparent,
    MeyinPink.copy(alpha = 1f),
    Color.White.copy(alpha = 0.85f),
    Color.Transparent,
)
private val MeyinDefaultYColors = listOf(MeyinPink, MeyinPurple)
private val MeyinDefaultRingColors = listOf(
    Color.Transparent,
    MeyinPink.copy(alpha = 0.45f),
    MeyinPink,
    MeyinPurple,
    Color.White.copy(alpha = 0.9f),
    Color.Transparent,
)

/**
 * Nền dọc Meyin kèm hiệu ứng ánh sáng gợn sóng nhẹ (shimmer wave + radial ripple)
 * chạy mượt 60 FPS trên GPU và lớp phủ giảm chói tinh tế cho OLED Dark Mode.
 * Brush gradient được cache trong drawWithCache và ảnh nền decode bất đồng bộ qua Coil AsyncImage.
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

    val waveProgressState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "meyin_shimmer_wave",
    )
    val rippleProgressState = infiniteTransition.animateFloat(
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
        AsyncImage(
            model = drawableRes,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        // Hiệu ứng ánh sáng gợn sóng nhẹ (alpha 0.08f - 0.18f), đọc state trong pha Draw
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val center = Offset(w * 0.5f, h * 0.48f)
                    val span = w + h
                    val minRadius = w * 0.18f
                    val safeMaxRadius = (maxOf(w, h) * 0.68f).coerceAtLeast(1f)
                    val waveBrush = Brush.linearGradient(
                        colors = MeyinWaveColors,
                        start = Offset(-w * 0.45f, -h * 0.35f),
                        end = Offset(w * 0.35f, h * 0.45f),
                    )
                    val rippleBrush = Brush.radialGradient(
                        colors = MeyinRippleColors,
                        center = Offset.Zero,
                        radius = safeMaxRadius,
                    )
                    val rectTopLeft = Offset(-span, -span)
                    val rectSize = Size(span * 2f + w, span * 2f + h)

                    onDrawBehind {
                        // 1. Sóng ánh sáng chéo lướt chậm mượt mà (không cấp phát Brush mỗi frame)
                        val sweepShift = (waveProgressState.value * 2.2f - 0.6f) * span
                        translate(left = sweepShift, top = sweepShift * 0.55f) {
                            drawRect(
                                brush = waveBrush,
                                topLeft = rectTopLeft,
                                size = rectSize,
                            )
                        }

                        // 2. Vòng gợn sáng lan tỏa dịu mắt từ tâm logo
                        val rippleProgress = rippleProgressState.value
                        val currentRadius = minRadius + (safeMaxRadius - minRadius) * rippleProgress
                        val rippleScale = (currentRadius / safeMaxRadius).coerceAtLeast(0.01f)
                        val rippleAlpha = ((1f - rippleProgress) * 0.18f).coerceIn(0f, 0.16f)
                        translate(left = center.x, top = center.y) {
                            scale(scale = rippleScale, pivot = Offset.Zero) {
                                drawCircle(
                                    brush = rippleBrush,
                                    radius = safeMaxRadius,
                                    center = Offset.Zero,
                                    alpha = rippleAlpha,
                                )
                            }
                        }
                    }
                },
        )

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
 * Màn hình chào Meyin hiển thị khi mở app, dùng nền Meyin kèm sóng sáng nhẹ.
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
 * xoay 360° mượt 60 FPS — cache Brush và Path trong drawWithCache để không cấp phát lại mỗi frame.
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
    val rotationAngleState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "meyin_ring_rotation",
    )

    val ringAlphaState = animateFloatAsState(
        targetValue = if (isRefreshing) 0.95f else 0.24f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "meyin_ring_alpha",
    )
    val ringScaleState = animateFloatAsState(
        targetValue = if (isRefreshing) 1.0f else 0.86f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "meyin_ring_scale",
    )

    val useCustomTint = resolvedTint != MeyinPink && resolvedTint != Color(0xFF38BDF8)

    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val center = Offset(w / 2f, h / 2f)

                val yBrush = if (useCustomTint) {
                    Brush.linearGradient(listOf(resolvedTint, resolvedTint.copy(alpha = 0.85f)))
                } else {
                    Brush.linearGradient(MeyinDefaultYColors)
                }
                val ringColors = if (useCustomTint) {
                    listOf(
                        Color.Transparent,
                        resolvedTint.copy(alpha = 0.45f),
                        resolvedTint,
                        Color.White.copy(alpha = 0.85f),
                        Color.Transparent,
                    )
                } else {
                    MeyinDefaultRingColors
                }
                val ringSweepBrush = Brush.sweepGradient(colors = ringColors, center = center)
                val ringBaseColor = if (useCustomTint) resolvedTint else MeyinPurple
                val leftGlowColor = (if (useCustomTint) resolvedTint else MeyinPink).copy(alpha = 0.24f)
                val rightGlowColor = ringBaseColor.copy(alpha = 0.24f)

                val ringStrokeWidth = (w * 0.095f).coerceAtLeast(1.8f)
                val baseRingRadius = minOf(w, h) / 2f - ringStrokeWidth
                val arcTopLeft = Offset(center.x - baseRingRadius, center.y - baseRingRadius)
                val arcSize = Size(baseRingRadius * 2f, baseRingRadius * 2f)
                val baseCircleStroke = Stroke(width = ringStrokeWidth * 0.7f)
                val ringArcStroke = Stroke(width = ringStrokeWidth, cap = StrokeCap.Round)

                val yStrokeWidth = (w * 0.125f).coerceAtLeast(2.0f)
                val yGlowStroke = Stroke(width = yStrokeWidth * 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val yMainStroke = Stroke(width = yStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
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

                onDrawBehind {
                    val ringAlpha = ringAlphaState.value
                    val ringScale = ringScaleState.value
                    val rotationAngle = rotationAngleState.value

                    scale(scale = ringScale, pivot = center) {
                        // Vòng nền mờ cố định
                        drawCircle(
                            color = ringBaseColor.copy(alpha = ringAlpha * 0.16f),
                            radius = baseRingRadius,
                            center = center,
                            style = baseCircleStroke,
                        )

                        // Vệt sáng xoay 360° (hoặc theo progress nếu có)
                        val sweep = if (progress != null) {
                            (progress().coerceIn(0f, 1f) * 360f).coerceAtLeast(24f)
                        } else {
                            300f
                        }
                        rotate(degrees = if (isRefreshing) rotationAngle else 0f, pivot = center) {
                            drawArc(
                                brush = ringSweepBrush,
                                startAngle = 0f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                alpha = ringAlpha,
                                style = ringArcStroke,
                            )
                        }
                    }

                    // Hào quang nhẹ sau chữ Y
                    drawPath(path = yLeftWing, color = leftGlowColor, style = yGlowStroke)
                    drawPath(path = yRightWing, color = rightGlowColor, style = yGlowStroke)

                    // Nét chính gradient hồng–tím bo tròn
                    drawPath(path = yLeftWing, brush = yBrush, style = yMainStroke)
                    drawPath(path = yRightWing, brush = yBrush, style = yMainStroke)
                }
            },
    )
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
