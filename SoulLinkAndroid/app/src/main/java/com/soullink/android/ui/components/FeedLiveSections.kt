package com.soullink.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme

@Composable
internal fun FeedLivePromoCard(
    room: com.soullink.android.ui.model.LiveRoomUiModel,
    imageLoader: ImageLoader,
    onWatchLive: () -> Unit,
    onAuthorClick: () -> Unit,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val bg = if (isDark) Color(0xFF0E0E0E) else Color(0xFFF6F6F9)
    val border = if (isDark) Color(0xFF1F1F1F) else Color(0xFFE2E2E8)
    val fg = if (isDark) Color.White else Color.Black
    val muted = Color(0xFF8E8E93)

    Surface(
        onClick = onWatchLive,
        color = bg,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeedAuthorAvatar(
                    avatarUrl = room.hostAvatarUrl,
                    displayName = room.hostDisplayName.ifBlank { room.hostUsername },
                    imageLoader = imageLoader,
                    sizeDp = 42,
                    isLive = true,
                    onLiveClick = onWatchLive,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAuthorClick() },
                ) {
                    Text(
                        text = room.hostDisplayName.ifBlank { room.hostUsername },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "@${room.hostUsername} đang phát trực tiếp",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                    )
                }
                Surface(
                    color = Color(0xFFFF1744),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Text(
                            text = "• ${room.viewerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }

            Surface(
                color = if (isDark) Color(0xFF000000) else Color(0xFF141419),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = room.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${room.viewerCount} người đang xem",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9CA3AF),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = onWatchLive,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF1744)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("Xem trực tiếp", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable

internal fun FeedLiveRoomsTabSection(
    rooms: List<com.soullink.android.ui.model.LiveRoomUiModel>,
    isLoading: Boolean,
    imageLoader: ImageLoader,
    onRefresh: () -> Unit,
    onStartLiveClick: () -> Unit,
    onJoinRoom: (com.soullink.android.ui.model.LiveRoomUiModel) -> Unit,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val bgCard = if (isDark) Color(0xFF0E0E0E) else Color(0xFFF5F5F7)
    val borderColor = if (isDark) Color(0xFF1F1F1F) else Color(0xFFE2E2E8)
    val titleColor = if (isDark) Color.White else Color.Black
    val mutedColor = Color(0xFF8E8E93)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = bgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Phát video trực tiếp",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                    )
                    Text(
                        text = "Chia sẻ khoảnh khắc real-time với bạn bè",
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                    )
                }
                Button(
                    onClick = onStartLiveClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Bắt đầu phát Live", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (isLoading && rooms.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                MeyinLoadingIndicator(color = Color(0xFFFF3B30), strokeWidth = 2.dp)
            }
        } else if (rooms.isEmpty()) {
            Surface(
                color = bgCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color(0xFFFF3B30),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Hiện chưa có ai đang phát trực tiếp",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Hãy là người đầu tiên mở phòng Live ngay bây giờ!",
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onRefresh, border = BorderStroke(1.dp, borderColor)) {
                            Text("Làm mới", color = titleColor)
                        }
                        Button(
                            onClick = onStartLiveClick,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                        ) {
                            Text("Phát Live ngay", color = Color.White)
                        }
                    }
                }
            }
        } else {
            rooms.forEach { room ->
                Surface(
                    onClick = { onJoinRoom(room) },
                    color = bgCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = room.hostAvatarUrl,
                            displayName = room.hostDisplayName.ifBlank { room.hostUsername },
                            imageLoader = imageLoader,
                            sizeDp = 44,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    color = Color(0xFFFF3B30),
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = room.hostDisplayName.ifBlank { room.hostUsername },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = room.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = titleColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = mutedColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "${room.viewerCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = mutedColor,
                            )
                        }
                    }
                }
            }
        }
    }
}
