package com.soullink.android.ui.components

import com.soullink.android.service.DozMediaPlaybackController
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.OledBg
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.meyinPressScale
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import kotlin.math.roundToInt

@Composable
internal fun QuickActionsHeaderButton(
    onOpenTextComposer: () -> Unit,
    onPickPostImage: () -> Unit,
    onPickPostVideo: () -> Unit,
    onOpenPostCamera: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    var isQuickActionMenuOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = { isQuickActionMenuOpen = true },
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Đăng bài",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        DropdownMenu(
            expanded = isQuickActionMenuOpen,
            onDismissRequest = { isQuickActionMenuOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(18.dp),
        ) {
            DropdownMenuItem(
                text = { Text("Đăng trạng thái / Văn bản", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onOpenTextComposer()
                },
            )
            DropdownMenuItem(
                text = { Text("Đăng Ảnh", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onPickPostImage()
                },
            )
            DropdownMenuItem(
                text = { Text("Đăng Video", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onPickPostVideo()
                },
            )
            DropdownMenuItem(
                text = { Text("Mở Camera", fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    isQuickActionMenuOpen = false
                    onOpenPostCamera()
                },
            )
        }
    }
}

@Composable
internal fun SearchHeaderButton(
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Tìm kiếm",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

internal enum class FeedDrawerFilter(val label: String) {
    RECOMMENDED("Đề xuất"),
    NEARBY("Khu vực"),
    FRIENDS("Bạn bè"),
}

@Composable
internal fun FeedMenuHeaderButton(
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier.iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = IosPressScale.ICON_OR_SMALL,
            alphaDown = IosPressScale.ALPHA_DOWN,
        ),
    ) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Mở menu Trang chủ",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

private val FEED_DRAWER_FILTER_LABELS: List<String> = FeedDrawerFilter.entries.map { it.label }

@Composable
internal fun FeedHomeDrawerOverlay(
    isOpen: Boolean,
    activeFeedMode: HomeFeedMode,
    filterFriendsOnly: Boolean,
    cacheSizeLabel: String? = null,
    onDismiss: () -> Unit,
    onOpenMusicPlayer: () -> Unit,
    onSelectFeedFilter: (FeedDrawerFilter) -> Unit,
    onOpenSavedPosts: () -> Unit,
    onOpenNearbyFriends: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenCoupleSubScreen: () -> Unit,
    onClearCoilImageCache: () -> Unit,
) {
    val reducedMotion = LocalMeyinReducedMotion.current
    val density = LocalDensity.current
    val dismissThresholdPx = remember(density) { with(density) { 72.dp.toPx() } }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    SideEffect(isOpen) {
        if (!isOpen) {
            dragOffsetPx = 0f
        }
    }

    BackHandler(enabled = isOpen) {
        onDismiss()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Lớp nền dim tối đều phủ toàn màn hình (kể cả trên thanh bottom bar)
        AnimatedVisibility(
            visible = isOpen,
            enter = fadeIn(
                animationSpec = MeyinMotion.drawerTween(reducedMotion = reducedMotion, opening = true),
            ),
            exit = fadeOut(
                animationSpec = MeyinMotion.drawerTween(reducedMotion = reducedMotion, opening = false),
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = isOpen,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = isOpen,
            enter = MeyinMotion.drawerEnterTransition(reducedMotion),
            exit = MeyinMotion.drawerExitTransition(reducedMotion),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            val dragState = rememberDraggableState { delta ->
                dragOffsetPx = (dragOffsetPx + delta).coerceAtMost(0f)
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Horizontal,
                        enabled = isOpen,
                        onDragStopped = { velocity ->
                            if (dragOffsetPx < -dismissThresholdPx || velocity < -900f) {
                                onDismiss()
                            }
                            dragOffsetPx = 0f
                        },
                    ),
            ) {
                FeedHomeNavigationDrawerSheet(
                    activeFeedMode = activeFeedMode,
                    filterFriendsOnly = filterFriendsOnly,
                    cacheSizeLabel = cacheSizeLabel,
                    onOpenMusicPlayer = onOpenMusicPlayer,
                    onSelectFeedFilter = onSelectFeedFilter,
                    onOpenSavedPosts = onOpenSavedPosts,
                    onOpenNearbyFriends = onOpenNearbyFriends,
                    onOpenStore = onOpenStore,
                    onOpenCoupleSubScreen = onOpenCoupleSubScreen,
                    onClearCoilImageCache = onClearCoilImageCache,
                )
            }
        }
    }
}

@Composable
internal fun FeedHomeNavigationDrawerSheet(
    activeFeedMode: HomeFeedMode,
    filterFriendsOnly: Boolean,
    bottomInsetPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onOpenMusicPlayer: () -> Unit,
    onSelectFeedFilter: (FeedDrawerFilter) -> Unit,
    onOpenSavedPosts: () -> Unit,
    onOpenNearbyFriends: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenCoupleSubScreen: () -> Unit,
    onClearCoilImageCache: () -> Unit,
    cacheSizeLabel: String? = null,
) {
    val haptics = LocalSoulLinkHaptics.current
    val mediaState by DozMediaPlaybackController.state.collectAsState()
    val isDarkDrawer = LocalLiquidGlassDarkTheme.current
    val drawerBg = if (isDarkDrawer) OledBg else MaterialTheme.colorScheme.background
    val drawerDivider = if (isDarkDrawer) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val drawerFg = MaterialTheme.colorScheme.onSurface
    val drawerSecondaryFg = MaterialTheme.colorScheme.onSurfaceVariant
    val sheetShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    val currentFilter = when {
        filterFriendsOnly -> FeedDrawerFilter.FRIENDS
        activeFeedMode == HomeFeedMode.NEARBY -> FeedDrawerFilter.NEARBY
        else -> FeedDrawerFilter.RECOMMENDED
    }

    Surface(
        color = drawerBg,
        contentColor = drawerFg,
        shape = sheetShape,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.84f)
            .widthIn(max = 320.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = bottomInsetPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Meyin",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = drawerFg,
                )
                Text(
                    text = "Menu Trang chủ",
                    style = MaterialTheme.typography.bodySmall,
                    color = drawerSecondaryFg,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.MusicNote,
                title = "Nghe nhạc",
                subtitle = if (mediaState.isActive && mediaState.title.isNotBlank()) {
                    "Đang phát: ${mediaState.title}"
                } else {
                    "Tối đa 320kbps • Phát nền"
                },
                onClick = {
                    haptics.onSegmentTick()
                    onOpenMusicPlayer()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = drawerFg,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Lọc bảng tin",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = drawerFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IosSegmentedControl(
                    options = FEED_DRAWER_FILTER_LABELS,
                    selectedIndex = FeedDrawerFilter.entries.indexOf(currentFilter).coerceAtLeast(0),
                    onSelect = { idx ->
                        val option = FeedDrawerFilter.entries.getOrNull(idx) ?: return@IosSegmentedControl
                        haptics.onSegmentTick()
                        onSelectFeedFilter(option)
                    },
                    height = 36.dp,
                    cornerRadius = 10.dp,
                    showBorder = false,
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Storefront,
                title = "Cửa hàng",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenStore()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Bookmark,
                title = "Bài viết đã lưu",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenSavedPosts()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Explore,
                title = "Tìm bạn quanh đây",
                onClick = {
                    haptics.onSegmentTick()
                    onOpenNearbyFriends()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.Favorite,
                title = "Couple & Hẹn hò",
                iconTint = Color(0xFFF43F5E),
                onClick = {
                    haptics.onSegmentTick()
                    onOpenCoupleSubScreen()
                },
            )

            HorizontalDivider(thickness = 0.5.dp, color = drawerDivider)

            FeedDrawerMenuRow(
                icon = Icons.Rounded.DeleteSweep,
                title = "Dọn bộ nhớ đệm",
                trailingText = cacheSizeLabel,
                onClick = {
                    haptics.onSegmentTick()
                    onClearCoilImageCache()
                },
            )
        }
    }
}

@Composable
internal fun FeedDrawerMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    val rowFg = MaterialTheme.colorScheme.onSurface
    val rowSubFg = MaterialTheme.colorScheme.onSurfaceVariant
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .meyinPressScale(interactionSource = interactionSource)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint ?: rowFg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = rowFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = rowSubFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = rowSubFg,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = Color(0xFF6E6E73),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Dòng trạng thái gọn nhẹ hiển thị trong ứng dụng (không dùng Notification hệ thống).
 * - Khi đang nén/tải video: chỉ hiển thị DUY NHẤT 1 dòng chữ nhỏ gọn.
 * - Khi hoàn tất (`Success`): tự động ẩn ngay.
 * - Khi lỗi (`Failed`): hiển thị thông báo lỗi kèm nút Thử lại / Hủy.
 */
@Composable
internal fun GlobalVideoUploadBanner(
    state: GlobalVideoUploadState,
    motionState: LiquidGlassMotionState,
    onRetry: () -> Unit,
    onCancelOrDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        GlobalVideoUploadState.Idle,
        is GlobalVideoUploadState.Success -> return

        is GlobalVideoUploadState.Compressing -> {
            val pct = state.progressPercent.coerceIn(0, 100)
            Text(
                text = "Đang xử lý & đăng video ($pct%)... Vui lòng không thoát ứng dụng",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            return
        }

        is GlobalVideoUploadState.Uploading -> {
            val pct = state.progressPercent.coerceIn(0, 100)
            Text(
                text = "Đang xử lý & đăng video ($pct%)... Vui lòng không thoát ứng dụng",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            return
        }

        is GlobalVideoUploadState.Failed -> {
            LiquidGlassCard(
                modifier = modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                tintColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f),
                motionState = motionState,
                pressScaleEnabled = false,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Không thể đăng ${state.kind.label}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.errorMsg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onCancelOrDismiss) {
                            Text("Hủy")
                        }
                        if (state.canRetry) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = onRetry,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Thử lại", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val POST_SHARE_MARKER = "\u200B__SL_POST_SHARE__:"

