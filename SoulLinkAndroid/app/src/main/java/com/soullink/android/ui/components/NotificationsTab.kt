package com.soullink.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.NotificationUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.isInteractionNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.CompactScaledFontScope
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

/**
 * Màn hình Thông báo (Tab thứ 2 trên thanh điều hướng dưới cùng).
 * Hiển thị danh sách thông báo tương tác (Thả tim, Bình luận bài viết) và các thông báo hợp lệ khác,
 * tuyệt đối không hiển thị hoặc tính badge từ hành động Lưu bài viết.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsTabContent(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    contentPadding: PaddingValues,
    onRefreshNotifications: suspend () -> Unit,
    onOpenFriendsTab: () -> Unit = {},
    onOpenCoupleTab: () -> Unit = {},
    onOpenUserProfile: (String) -> Unit = {},
) {
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val dimens = LocalAppDimens.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val motionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(motionState, scope)

    var isRefreshing by remember { mutableStateOf(false) }
    var commentingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }

    val visibleNotifications = remember(stateViewModel.notifications) {
        stateViewModel.notifications
            .filter { isAllowedNotificationType(it.notificationType) }
            .toImmutableList()
    }
    val unreadInteractionCount = remember(visibleNotifications) {
        visibleNotifications.count { !it.isRead && isInteractionNotificationType(it.notificationType) }
    }
    val hasAnyUnread = remember(visibleNotifications) {
        visibleNotifications.any { !it.isRead }
    }

    LaunchedEffect(Unit) {
        isRefreshing = true
        onRefreshNotifications()
        isRefreshing = false
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .liquidGlassScrollMotion(scrollConnection),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(dimens.itemSpacing),
    ) {
        item(key = "notifications_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = palette.heartColor.copy(alpha = 0.14f),
                        shape = CircleShape,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = null,
                                tint = palette.heartColor,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Thông báo",
                            style = MaterialTheme.typography.headlineSmall,
                            fontSize = dimens.headlineTitleSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (unreadInteractionCount > 0) {
                                "$unreadInteractionCount thông báo tim & bình luận chưa đọc"
                            } else {
                                "Cập nhật tương tác tim & bình luận"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasAnyUnread) {
                        CompactScaledFontScope {
                            TextButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    stateViewModel.notifications = stateViewModel.notifications
                                        .map { it.copy(isRead = true) }
                                        .toImmutableList()
                                    stateViewModel.unreadNotificationsCount = 0
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { engine.markNotificationsRead(null) }
                                            .onFailure { err ->
                                                val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                                withContext(Dispatchers.Main) {
                                                    stateViewModel.notificationsDiagnosticError = err.toDiagnosticError(
                                                        featureName = "Notifications_MarkRead",
                                                        endpointOrSource = "$baseUrl/api/v1/notifications/read",
                                                    )
                                                }
                                            }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DoneAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Đọc tất cả",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    IconButton(
                        enabled = !isRefreshing,
                        onClick = {
                            haptics.onSegmentTick()
                            scope.launch {
                                isRefreshing = true
                                onRefreshNotifications()
                                isRefreshing = false
                            }
                        },
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Làm mới thông báo",
                            )
                        }
                    }
                }
            }
        }

        if (stateViewModel.notificationsDiagnosticError != null) {
            item(key = "notifications_diagnostic_error", contentType = "diagnostic_error") {
                InlineErrorDiagnosticText(
                    error = stateViewModel.notificationsDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (visibleNotifications.isEmpty()) {
            item(key = "notifications_empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    motionState = motionState,
                    pressScaleEnabled = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            color = palette.heartColor.copy(alpha = 0.12f),
                            shape = CircleShape,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Notifications,
                                    contentDescription = null,
                                    tint = palette.heartColor,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        Text(
                            text = "Chưa có thông báo mới",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Thông báo sẽ xuất hiện khi có người thả tim hoặc bình luận bài viết của bạn.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(
                items = visibleNotifications,
                key = { it.id },
                contentType = { it.notificationType },
            ) { notif ->
                NotificationTabRow(
                    notification = notif,
                    imageLoader = imageLoader,
                    heartColor = palette.heartColor,
                    onClick = {
                        haptics.onSegmentTick()
                        if (!notif.isRead) {
                            stateViewModel.notifications = stateViewModel.notifications.map { item ->
                                if (item.id == notif.id) item.copy(isRead = true) else item
                            }.toImmutableList()
                            stateViewModel.unreadNotificationsCount =
                                (stateViewModel.unreadNotificationsCount - 1).coerceAtLeast(0)
                            scope.launch(Dispatchers.IO) {
                                runCatching { engine.markNotificationsRead(notif.id) }
                                    .onFailure { err ->
                                        val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                        withContext(Dispatchers.Main) {
                                            stateViewModel.notificationsDiagnosticError = err.toDiagnosticError(
                                                featureName = "Notifications_MarkRead",
                                                endpointOrSource = "$baseUrl/api/v1/notifications/read",
                                            )
                                        }
                                    }
                            }
                        }
                        when (notif.notificationType.uppercase()) {
                            "POST_LIKE", "POST_COMMENT" -> {
                                val targetPostId = notif.postId ?: return@NotificationTabRow
                                val cachedPost = stateViewModel.feedPosts.firstOrNull { it.id == targetPostId }
                                if (cachedPost != null) {
                                    commentingPost = cachedPost
                                } else {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                engine.fetchFeedPosts().map { it.toUiModel() }.toImmutableList()
                                            }
                                        }
                                        res.onSuccess { fetched ->
                                            stateViewModel.feedPosts = fetched
                                            stateViewModel.hasLoadedFeedOnce = true
                                            commentingPost = fetched.firstOrNull { it.id == targetPostId }
                                        }.onFailure { err ->
                                            val baseUrl = withContext(Dispatchers.IO) {
                                                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                            }
                                            stateViewModel.notificationsDiagnosticError = err.toDiagnosticError(
                                                featureName = "Notifications_Post",
                                                endpointOrSource = "$baseUrl/api/v1/feed/posts",
                                            )
                                        }
                                    }
                                }
                            }
                            "FRIEND_REQUEST" -> onOpenFriendsTab()
                            "COUPLE_REQUEST" -> onOpenCoupleTab()
                        }
                    },
                )
            }
        }
    }

    commentingPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { commentingPost = null },
            onAuthorClick = { uid ->
                commentingPost = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                stateViewModel.feedPosts = stateViewModel.feedPosts.map { item ->
                    if (item.id == activePost.id) {
                        val updated = item.copy(commentsCount = item.commentsCount + 1)
                        commentingPost = updated
                        updated
                    } else {
                        item
                    }
                }.toImmutableList()
            },
        )
    }
}

@Composable
private fun NotificationTabRow(
    notification: NotificationUiModel,
    imageLoader: ImageLoader,
    heartColor: Color,
    onClick: () -> Unit,
) {
    val normalizedType = notification.notificationType.uppercase()
    val actionLabel = when (normalizedType) {
        "POST_LIKE" -> "đã thả tim bài viết của bạn"
        "POST_COMMENT" -> "đã bình luận bài viết của bạn"
        "FRIEND_REQUEST" -> "đã gửi cho bạn lời mời kết bạn"
        "COUPLE_REQUEST" -> "đã gửi cho bạn lời mời ghép đôi"
        "POST_MODERATION" -> "Thông báo kiểm duyệt bài viết"
        "ACCOUNT_MODERATION" -> "Thông báo trạng thái tài khoản"
        else -> return
    }
    val badgeIcon = when (normalizedType) {
        "POST_LIKE", "COUPLE_REQUEST" -> Icons.Rounded.Favorite
        "POST_COMMENT" -> Icons.Rounded.ChatBubble
        "FRIEND_REQUEST" -> Icons.Rounded.PersonAdd
        "POST_MODERATION" -> Icons.Rounded.Notifications
        "ACCOUNT_MODERATION" -> Icons.Rounded.Notifications
        else -> Icons.Rounded.Notifications
    }
    val badgeColor = when (normalizedType) {
        "POST_LIKE", "COUPLE_REQUEST" -> heartColor
        "POST_COMMENT" -> MaterialTheme.colorScheme.primary
        "POST_MODERATION" -> Color(0xFFFF3B30)
        "ACCOUNT_MODERATION" -> Color(0xFFFF9500)
        else -> MaterialTheme.colorScheme.secondary
    }
    val actorName = when (normalizedType) {
        "POST_MODERATION" -> "Quản trị viên DoffZuck"
        "ACCOUNT_MODERATION" -> "Hệ thống DoffZuck"
        else -> notification.actorDisplayName.ifBlank {
            notification.actorUsername.ifBlank { "Người dùng" }
        }
    }

    Surface(
        color = if (notification.isRead) {
            MaterialTheme.colorScheme.surface
        } else {
            heartColor.copy(alpha = 0.10f)
        },
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .iosPress(
                scaleDown = IosPressScale.CARD_OR_MEDIA,
                onClick = onClick,
            )
            .clip(RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(46.dp)) {
                FeedAuthorAvatar(
                    avatarUrl = notification.actorAvatarUrl,
                    displayName = actorName,
                    imageLoader = imageLoader,
                    sizeDp = 44,
                )
                Surface(
                    color = badgeColor,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = actorName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (notification.actorIsVerifiedRealUser) {
                        VerifiedRealUserBadge(compact = true)
                    }
                }
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (notification.previewText.isNotBlank()) {
                    Text(
                        text = "\"${notification.previewText}\"",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val timeLabel = notification.relativeTimeLabel.ifBlank {
                    remember(notification.createdAt) {
                        uniffi.soullink_core.formatRelativeTimeViShared(notification.createdAt)
                    }
                }
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!notification.isRead) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(heartColor),
                )
            }
        }
    }
}
