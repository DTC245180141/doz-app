package com.soullink.android.ui.components

import android.graphics.Rect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.service.DozMediaPlaybackState
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.rememberPerformanceProfile
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import kotlin.math.abs

val LocalIsInPictureInPictureMode = compositionLocalOf { false }

/**
 * Kiểm tra DisplayCutout cạnh trên bằng WindowInsetsCompat.Type.displayCutout().
 * - Nếu có camera đục lỗ nằm giữa (|camCenterX - screenCenterX| <= 20px): trả về Rect của camera.
 * - Nếu camera lệch trái/phải hoặc không có đục lỗ (ví dụ Pixel 4): trả về null để fallback về Mini-Player.
 */
@Composable
fun rememberCenterCutoutRect(): Rect? {
    val view = LocalView.current
    val widthPx = view.width
    val heightPx = view.height
    return remember(view, widthPx, heightPx) {
        if (widthPx <= 0 || heightPx <= 0) return@remember null
        val insets = ViewCompat.getRootWindowInsets(view) ?: return@remember null
        val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
        val displayCutout = insets.displayCutout ?: return@remember null
        if (cutout.top <= 0 && displayCutout.boundingRects.isEmpty()) return@remember null

        val screenCenterX = widthPx / 2f
        val topQuarterY = heightPx / 4
        displayCutout.boundingRects.firstOrNull { rect ->
            rect.top <= 48 &&
                rect.bottom <= topQuarterY &&
                abs(rect.exactCenterX() - screenCenterX) <= 20f
        }
    }
}

@Composable
fun BoxScope.DynamicMediaPillHost(
    imageLoader: ImageLoader,
    isInPictureInPictureMode: Boolean,
    miniPlayerBottomPadding: Dp,
    hideOverlay: Boolean = false,
    onOpenMusicPlayer: (() -> Unit)? = null,
) {
    val mediaState by DozMediaPlaybackController.state.collectAsState()
    val perfProfile = rememberPerformanceProfile()
    val reducedMotion = LocalMeyinReducedMotion.current
    val centerCutoutRect = rememberCenterCutoutRect()

    val showOverlay = mediaState.isActive && !isInPictureInPictureMode && !hideOverlay

    // 1) Có camera đục lỗ chính giữa -> Dynamic Pill đen OLED ôm khít camera ở cạnh trên
    AnimatedVisibility(
        visible = showOverlay && centerCutoutRect != null,
        enter = MeyinMotion.topRevealEnterTransition(reducedMotion),
        exit = MeyinMotion.topRevealExitTransition(reducedMotion),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        centerCutoutRect?.let { cutout ->
            CenterCutoutDynamicPill(
                state = mediaState,
                cutoutRect = cutout,
                imageLoader = imageLoader,
                animateWaveform = perfProfile.allowFullWaveformAnimation && mediaState.isPlaying && !reducedMotion,
            )
        }
    }

    // 2) Không có camera đục lỗ chính giữa (như Pixel 4) hoặc camera lệch -> Mini-Player gọn trên Bottom Nav Bar
    AnimatedVisibility(
        visible = showOverlay && centerCutoutRect == null,
        enter = MeyinMotion.bottomRevealEnterTransition(reducedMotion),
        exit = MeyinMotion.bottomRevealExitTransition(reducedMotion),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 14.dp, end = 14.dp, bottom = miniPlayerBottomPadding),
    ) {
        MiniAudioPlayerBar(
            state = mediaState,
            imageLoader = imageLoader,
            isLowEndDevice = perfProfile.isLowEndDevice,
            animateWaveform = perfProfile.allowFullWaveformAnimation && mediaState.isPlaying && !reducedMotion,
            onOpenMusicPlayer = onOpenMusicPlayer,
        )
    }
}

@Composable
private fun CenterCutoutDynamicPill(
    state: DozMediaPlaybackState,
    cutoutRect: Rect,
    imageLoader: ImageLoader,
    animateWaveform: Boolean,
) {
    val density = LocalDensity.current
    val cutoutWidthDp = with(density) { cutoutRect.width().coerceAtLeast(24).toDp() }
    val cutoutHeightDp = with(density) { cutoutRect.height().coerceAtLeast(24).toDp() }
    val topOffsetDp = with(density) { cutoutRect.top.coerceAtLeast(6).toDp() }
    var expanded by remember { mutableStateOf(false) }

    val reducedMotion = LocalMeyinReducedMotion.current
    Surface(
        color = Color(0xFF000000),
        contentColor = Color.White,
        shape = RoundedCornerShape(if (expanded) 24.dp else 999.dp),
        border = BorderStroke(0.5.dp, Color(0xFF1F1F1F)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .padding(top = topOffsetDp)
            .animateContentSize(animationSpec = MeyinMotion.sheetTween(reducedMotion, opening = expanded))
            .clickable { expanded = !expanded },
    ) {
        if (!expanded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(cutoutHeightDp.coerceAtLeast(32.dp))
                    .padding(horizontal = 8.dp),
            ) {
                MediaArtworkThumb(
                    artworkUrl = state.artworkUrl,
                    imageLoader = imageLoader,
                    size = 20.dp,
                )
                Spacer(modifier = Modifier.width(cutoutWidthDp + 10.dp))
                AudioWaveformIndicator(
                    isPlaying = state.isPlaying,
                    animate = animateWaveform,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MediaArtworkThumb(
                        artworkUrl = state.artworkUrl,
                        imageLoader = imageLoader,
                        size = 42.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title.ifBlank { "Đang phát nền" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.artist.ifBlank { "Meyin" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF8E8E93),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { DozMediaPlaybackController.togglePlayPause() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = {
                            expanded = false
                            DozMediaPlaybackController.stopAndClear()
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tắt phát nền",
                            tint = Color(0xFF8E8E93),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniAudioPlayerBar(
    state: DozMediaPlaybackState,
    imageLoader: ImageLoader,
    isLowEndDevice: Boolean,
    animateWaveform: Boolean,
    onOpenMusicPlayer: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val pillShape = RoundedCornerShape(18.dp)
    Surface(
        color = colorScheme.surface.copy(alpha = if (isLowEndDevice) 0.98f else 0.95f),
        contentColor = colorScheme.onSurface,
        shape = pillShape,
        border = BorderStroke(0.7.dp, colorScheme.outlineVariant),
        shadowElevation = if (isLowEndDevice) 2.dp else 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .iosPressEffect(
                scaleDown = 0.97f,
                enabled = onOpenMusicPlayer != null,
                hapticOnTap = true,
                onClick = onOpenMusicPlayer,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MediaArtworkThumb(
                artworkUrl = state.artworkUrl,
                imageLoader = imageLoader,
                size = 38.dp,
                placeholderBg = colorScheme.surfaceVariant,
                placeholderTint = colorScheme.onSurfaceVariant,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { "Đang phát nền" },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.artist.ifBlank { "Meyin" },
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AudioWaveformIndicator(
                isPlaying = state.isPlaying,
                animate = animateWaveform,
                activeColor = MeyinHeartAccent,
                inactiveColor = colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
            Surface(
                onClick = { DozMediaPlaybackController.togglePlayPause() },
                shape = CircleShape,
                color = MeyinHeartAccent,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            IconButton(
                onClick = { DozMediaPlaybackController.stopAndClear() },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tắt phát nền",
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun MediaArtworkThumb(
    artworkUrl: String?,
    imageLoader: ImageLoader,
    size: Dp,
    placeholderBg: Color = Color(0xFF1A1A1A),
    placeholderTint: Color = Color.White,
) {
    val cleanUrl = artworkUrl?.takeIf { it.isNotBlank() }
    if (cleanUrl != null) {
        val model: Any = if (
            cleanUrl.startsWith("/uploads/") ||
            cleanUrl.startsWith("/media/") ||
            (cleanUrl.startsWith("http", ignoreCase = true) && cleanUrl.contains("/uploads/"))
        ) {
            ProtectedRemoteImageModel(path = cleanUrl)
        } else {
            cleanUrl
        }
        AsyncImage(
            model = model,
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(placeholderBg),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(placeholderBg),
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = placeholderTint,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}

@Composable
private fun AudioWaveformIndicator(
    isPlaying: Boolean,
    animate: Boolean,
    activeColor: Color = Color.White,
    inactiveColor: Color = Color(0xFF6E6E73),
) {
    if (!animate) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val heights = if (isPlaying) listOf(8.dp, 13.dp, 6.dp) else listOf(5.dp, 5.dp, 5.dp)
            heights.forEach { h ->
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(h)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isPlaying) activeColor else inactiveColor),
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "meyinWaveform")
    // Vẽ 3 cột sóng âm trực tiếp trong pha Draw (không recompose / relayout mỗi frame)
    val bar1 = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar1",
    )
    val bar2 = transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(540, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar2",
    )
    val bar3 = transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(480, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar3",
    )

    Box(
        modifier = Modifier
            .size(width = 11.5.dp, height = 14.dp)
            .drawBehind {
                val barWidth = 2.5.dp.toPx()
                val gap = 2.dp.toPx()
                val minHeight = 4.dp.toPx()
                val maxHeight = size.height
                val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
                val f1 = (maxHeight * bar1.value).coerceAtLeast(minHeight)
                val f2 = (maxHeight * bar2.value).coerceAtLeast(minHeight)
                val f3 = (maxHeight * bar3.value).coerceAtLeast(minHeight)
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(0f, (maxHeight - f1) / 2f),
                    size = Size(barWidth, f1),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(barWidth + gap, (maxHeight - f2) / 2f),
                    size = Size(barWidth, f2),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset((barWidth + gap) * 2f, (maxHeight - f3) / 2f),
                    size = Size(barWidth, f3),
                    cornerRadius = corner,
                )
            },
    )
}
