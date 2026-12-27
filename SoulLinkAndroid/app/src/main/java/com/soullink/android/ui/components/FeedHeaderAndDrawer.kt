package com.soullink.android.ui.components

import com.soullink.android.service.DozMediaPlaybackController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.hardware.LocalDeviceHardwareProfile
import com.soullink.android.location.LocationPermissionDialog
import com.soullink.android.location.LocationTracker
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.SystemErrorPopupDialog
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.toAppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.ConnectionType
import com.soullink.android.ui.media.EffectiveQuality
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaDownloadManager
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.PerformanceConfig
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.SpeedTier
import com.soullink.android.ui.media.VideoDownloadEligibility
import com.soullink.android.ui.media.VideoExportQuality
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.media.rememberSizedImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.FriendLocationUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.model.PendingFriendRequestUiModel
import com.soullink.android.ui.model.PostCommentUiModel
import com.soullink.android.ui.model.UserSearchUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosCardBg
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosDividerColor
import com.soullink.android.ui.theme.IosGlassDarkBorder
import com.soullink.android.ui.theme.IosGlassDarkFill
import com.soullink.android.ui.theme.IosGlassLightBorder
import com.soullink.android.ui.theme.IosGlassLightFill
import com.soullink.android.ui.theme.IosLabelSecondary
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.OledBg
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.meyinPressScale
import com.soullink.android.ui.theme.oledBorder
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import com.soullink.android.ui.util.formatPostTimestamp
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.abs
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

