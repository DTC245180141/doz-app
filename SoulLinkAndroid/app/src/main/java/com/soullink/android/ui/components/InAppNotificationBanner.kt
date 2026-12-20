package com.soullink.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Immutable
enum class InAppBannerCategory {
    MESSAGE,
    INTERACTION,
    COUPLE,
    SECURITY,
}

@Immutable
data class InAppBannerNotification(
    val id: String,
    val title: String,
    val body: String,
    val category: InAppBannerCategory,
    val avatarUrl: String? = null,
    val directPeerId: String? = null,
    val groupId: String? = null,
    val targetTab: Int? = null,
    val openCoupleSubScreen: Boolean = false,
    val openFriendsSubScreen: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Banner thông báo trong ứng dụng (In-App Notification Banner) phong cách Material 3 phẳng:
 * - Nền đặc OLED `#1A1A1E`, viền mảnh `#2C2C32`, tuyệt đối KHÔNG dùng blur/kính lỏng.
 * - Animation trượt nhẹ từ cạnh trên tối ưu 120Hz.
 * - Tự động ẩn sau 3.5 giây, vuốt lên để đóng ngay, nhấn để mở đúng màn hình.
 */
@Composable
fun InAppNotificationBannerHost(
    banner: InAppBannerNotification?,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onBannerClick: (InAppBannerNotification) -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = 3_500L,
) {
    var dragOffsetY by remember(banner?.id) { mutableFloatStateOf(0f) }
    val animatedOffsetY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh,
        ),
        label = "inAppBannerDragY",
    )

    LaunchedEffect(banner?.id, banner?.createdAtMs) {
        if (banner != null) {
            delay(autoDismissMs)
            onDismiss()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = banner != null,
            enter = slideInVertically(
                initialOffsetY = { fullHeight -> -fullHeight - 24 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = slideOutVertically(
                targetOffsetY = { fullHeight -> -fullHeight - 24 },
                animationSpec = tween(durationMillis = 180),
            ) + fadeOut(animationSpec = tween(durationMillis = 140)),
        ) {
            val active = banner ?: return@AnimatedVisibility
            val accentColor = when (active.category) {
                InAppBannerCategory.MESSAGE -> Color(0xFFFF2D55)
                InAppBannerCategory.COUPLE -> Color(0xFFFB7185)
                InAppBannerCategory.SECURITY -> Color(0xFFFBBF24)
                InAppBannerCategory.INTERACTION -> Color(0xFF38BDF8)
            }
            val categoryIcon = when (active.category) {
                InAppBannerCategory.MESSAGE -> Icons.Rounded.ChatBubble
                InAppBannerCategory.COUPLE -> Icons.Rounded.Favorite
                InAppBannerCategory.SECURITY -> Icons.Rounded.Shield
                InAppBannerCategory.INTERACTION -> Icons.Rounded.Notifications
            }

            Surface(
                color = Color(0xFF1A1A1E),
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Color(0xFF2C2C32)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, animatedOffsetY.roundToInt()) }
                    .pointerInput(active.id) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY < -40f) {
                                    onDismiss()
                                } else {
                                    dragOffsetY = 0f
                                }
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragOffsetY = (dragOffsetY + dragAmount).coerceAtMost(0f)
                            },
                        )
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .clickable {
                        onBannerClick(active)
                        onDismiss()
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f)),
                        ) {
                            val avatar = active.avatarUrl?.takeIf { it.isNotBlank() }
                            if (avatar != null) {
                                AsyncImage(
                                    model = avatar,
                                    imageLoader = imageLoader,
                                    contentDescription = active.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    imageVector = categoryIcon,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = active.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = active.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB4B4BC),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }

                    // Thanh kéo nhỏ gợi ý vuốt lên để đóng
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(34.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF3A3A42)),
                    )
                }
            }
        }
    }
}
