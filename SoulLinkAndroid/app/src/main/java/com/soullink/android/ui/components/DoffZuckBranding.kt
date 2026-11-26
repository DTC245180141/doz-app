package com.soullink.android.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soullink.android.R

/**
 * Màn hình chào DoffZuck hiển thị 1.5s khi mở app,
 * kèm vệt sáng cyan/trắng chạy quanh cụm chữ DoffZuck và hào quang nhịp thở.
 */
@Composable
fun DoffZuckSplashOverlay(
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "doffzuck_splash")
    val sweepProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "splash_border_sweep",
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.70f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "splash_halo_breath",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.splash_doffzuck),
            contentDescription = "DoffZuck Splash",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val cyanGlow = Color(0xFF38BDF8)
            val whiteCore = Color.White

            // Vị trí cụm chữ "DoffZuck" ở nửa trên ảnh splash_doffzuck.png
            val boxWidth = size.width * 0.58f
            val boxHeight = size.height * 0.088f
            val left = (size.width - boxWidth) / 2f
            val top = size.height * 0.228f
            val right = left + boxWidth
            val bottom = top + boxHeight
            val center = Offset(size.width / 2f, top + boxHeight / 2f)

            // Hào quang nhẹ nhịp thở phía sau cụm chữ
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        cyanGlow.copy(alpha = breathAlpha * 0.34f),
                        cyanGlow.copy(alpha = breathAlpha * 0.12f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = boxWidth * 0.65f,
                ),
                radius = boxWidth * 0.65f,
                center = center,
            )

            val cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx())
            val borderPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(left, top, right, bottom),
                        cornerRadius = cornerRadius,
                    ),
                )
            }

            // Viền nền mờ cố định
            drawPath(
                path = borderPath,
                color = cyanGlow.copy(alpha = 0.18f),
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
            )

            // Vệt sáng cyan -> trắng chạy vòng quanh khung viền vùng chữ DoffZuck
            drawAnimatedPathStreak(
                path = borderPath,
                progress = sweepProgress,
                streakFraction = 0.28f,
                glowColor = cyanGlow,
                coreColor = whiteCore,
                glowWidth = 6.dp.toPx(),
                coreWidth = 2.4.dp.toPx(),
            )
        }
    }
}

/**
 * Biểu tượng chữ "DZ" phát sáng xanh cyan - trắng thay thế vòng xoay loading mặc định.
 */
@Composable
fun DoffZuckRefreshIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    tint: Color = Color(0xFF38BDF8),
) {
    val infiniteTransition = rememberInfiniteTransition(label = "doffzuck_dz_refresh")
    val sweepProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dz_stroke_sweep",
    )
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dz_pulse_scale",
    )

    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
            },
    ) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.12f

        // Nét chữ "D" cách điệu bên trái
        val dPath = Path().apply {
            val dLeft = pad
            val dTop = h * 0.18f
            val dBottom = h * 0.82f
            val dMidX = w * 0.28f
            val dRight = w * 0.44f

            moveTo(dLeft, dTop)
            lineTo(dLeft, dBottom)
            moveTo(dLeft, dTop)
            cubicTo(
                dRight, dTop,
                dRight, dBottom,
                dLeft, dBottom,
            )
            // Nối nhẹ đảm bảo PathMeasure chạy mượt
            moveTo(dMidX, dTop)
        }

        // Nét chữ "Z" cách điệu có gạch ngang giữa giống lá cờ DoffZuck
        val zPath = Path().apply {
            val zLeft = w * 0.52f
            val zRight = w - pad
            val zTop = h * 0.22f
            val zBottom = h * 0.78f
            val zMidY = h * 0.50f

            moveTo(zLeft, zTop)
            lineTo(zRight, zTop)
            lineTo(zLeft, zBottom)
            lineTo(zRight, zBottom)

            // Gạch chéo/ngang cách điệu ở thân chữ Z
            moveTo(zLeft + (zRight - zLeft) * 0.12f, zMidY + h * 0.04f)
            lineTo(zRight - (zRight - zLeft) * 0.08f, zMidY - h * 0.06f)
        }

        val glowWidth = (w * 0.16f).coerceAtLeast(2.5f)
        val baseWidth = (w * 0.085f).coerceAtLeast(1.5f)
        val coreWidth = (w * 0.07f).coerceAtLeast(1.2f)

        listOf(dPath, zPath).forEach { letterPath ->
            // Hào quang phát sáng ngoài
            drawPath(
                path = letterPath,
                color = tint.copy(alpha = 0.30f),
                style = Stroke(width = glowWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Nét cơ bản
            drawPath(
                path = letterPath,
                color = tint.copy(alpha = 0.75f),
                style = Stroke(width = baseWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Vệt sáng trắng/cyan chạy dọc nét chữ
            drawAnimatedPathStreak(
                path = letterPath,
                progress = sweepProgress,
                streakFraction = 0.38f,
                glowColor = tint,
                coreColor = Color.White,
                glowWidth = glowWidth,
                coreWidth = coreWidth,
            )
        }
    }
}

private fun DrawScope.drawAnimatedPathStreak(
    path: Path,
    progress: Float,
    streakFraction: Float,
    glowColor: Color,
    coreColor: Color,
    glowWidth: Float,
    coreWidth: Float,
) {
    val measure = PathMeasure().apply { setPath(path, false) }
    val totalLength = measure.length
    if (totalLength <= 0f) return

    val streakLength = totalLength * streakFraction
    val startDist = progress * totalLength
    val endDist = startDist + streakLength

    val segmentPath = Path()
    if (endDist <= totalLength) {
        measure.getSegment(startDist, endDist, segmentPath, true)
    } else {
        measure.getSegment(startDist, totalLength, segmentPath, true)
        measure.getSegment(0f, endDist - totalLength, segmentPath, true)
    }

    drawPath(
        path = segmentPath,
        color = glowColor.copy(alpha = 0.55f),
        style = Stroke(width = glowWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = segmentPath,
        color = coreColor.copy(alpha = 0.95f),
        style = Stroke(width = coreWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
