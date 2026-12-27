@file:OptIn(ExperimentalMaterial3Api::class)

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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.LaunchedEffect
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
import com.soullink.android.ui.theme.OledBg
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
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
internal fun PostVisibilityPickerSheet(
    currentVisibility: PostVisibilityOption,
    onSelect: (PostVisibilityOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDarkTheme = LocalLiquidGlassDarkTheme.current
    val sheetBackground = if (isDarkTheme) Color(0xFF101014) else Color(0xFFFFFFFF)
    val itemSurface = if (isDarkTheme) Color(0xFF1A1A20) else Color(0xFFF3F4F6)
    val accentPink = Color(0xFFFF2D55)
    val primaryText = if (isDarkTheme) Color.White else Color(0xFF111827)
    val secondaryText = if (isDarkTheme) Color(0xFFA1A1AA) else Color(0xFF6B7280)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBackground,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Đổi quyền riêng tư",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = primaryText,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            PostVisibilityOption.entries.forEach { option ->
                val isSelected = option == currentVisibility
                Surface(
                    color = if (isSelected) accentPink.copy(alpha = if (isDarkTheme) 0.16f else 0.10f) else itemSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = if (isSelected) BorderStroke(1.2.dp, accentPink.copy(alpha = 0.65f)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelect(option) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) accentPink.copy(alpha = 0.22f)
                                    else if (isDarkTheme) Color(0xFF26262E) else Color(0xFFE5E7EB)
                                ),
                        ) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (isSelected) accentPink else primaryText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText,
                            )
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryText,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Đang chọn",
                                tint = accentPink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreatePostComposerSheet(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    currentUserName: String,
    currentUserAvatarUrl: String?,
    draftContent: String,
    selectedVisibility: PostVisibilityOption,
    selectedMedia: MediaFilterDraft?,
    selectedMediaType: String?,
    rawPickedDraft: MediaFilterDraft?,
    selectedImages: List<MediaFilterDraft.Photo>,
    selectedFilter: SoulLinkFilterPreset,
    selectedMusicTrackId: String?,
    cachedVideoSizeBytes: Long,
    cachedVideoDurationMs: Long,
    isPublishing: Boolean,
    publishProgress: Float?,
    publishButtonLabel: String?,
    statusMessage: String?,
    activeFeedError: AppDiagnosticError?,
    onDismiss: () -> Unit,
    onDraftChange: (String) -> Unit,
    onVisibilityChange: (PostVisibilityOption) -> Unit,
    onPickImages: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenCamera: () -> Unit,
    onMusicTrackSelected: (String?) -> Unit,
    onEditMedia: (MediaFilterDraft) -> Unit,
    onClearMedia: () -> Unit,
    onRemoveImage: (Uri) -> Unit,
    onDismissError: () -> Unit,
    onRetryError: () -> Unit,
    onPublish: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val isDarkTheme = LocalLiquidGlassDarkTheme.current
    val accentPink = Color(0xFFFF2D55)
    val sheetBackground = if (isDarkTheme) Color(0xFF000000) else Color(0xFFFFFFFF)
    val surfaceElevated = if (isDarkTheme) Color(0xFF141418) else Color(0xFFF3F4F6)
    val surfaceTool = if (isDarkTheme) Color(0xFF1C1C22) else Color(0xFFF1F3F5)
    val dividerColor = if (isDarkTheme) Color(0xFF232328) else Color(0xFFE5E7EB)
    val primaryText = if (isDarkTheme) Color.White else Color(0xFF111827)
    val secondaryText = if (isDarkTheme) Color(0xFFA1A1AA) else Color(0xFF6B7280)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var visibilityMenuExpanded by remember { mutableStateOf(false) }
    var showMusicSheet by remember { mutableStateOf(false) }
    var selectedTrackLabel by remember(selectedMusicTrackId) {
        mutableStateOf(
            selectedMusicTrackId?.let { id ->
                RoyaltyFreeMusicCatalog.tracks.firstOrNull { it.id == id }?.let { "${it.title} · ${it.artist}" }
                    ?: "Nhạc đã chọn"
            }
        )
    }

    val hasVideoDraft = selectedMedia is MediaFilterDraft.Video || selectedMediaType == "video"
    val totalPhotoCount = (
        selectedImages.size +
            if (selectedMedia is MediaFilterDraft.Photo && selectedImages.none { it.uri == selectedMedia.uri }) 1 else 0
        ).coerceAtMost(10)
    val hasPublishableContent = draftContent.isNotBlank() ||
        selectedMedia != null ||
        selectedImages.isNotEmpty() ||
        !selectedMusicTrackId.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        sheetState = sheetState,
        containerColor = sheetBackground,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isDarkTheme) Color(0xFF3A3A42) else Color(0xFFD1D5DB)),
            )
        },
        modifier = Modifier.fillMaxHeight(0.96f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(sheetBackground)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top Header: Left Hủy pill, Centered title "Tạo bài viết mới"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Surface(
                    color = surfaceElevated,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = !isPublishing) { onDismiss() },
                ) {
                    Text(
                        text = "Hủy",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPublishing) secondaryText else primaryText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                Text(
                    text = "Tạo bài viết mới",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = primaryText,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            HorizontalDivider(thickness = 0.75.dp, color = dividerColor)

            // Scrollable composer body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Author info + Privacy pill dropdown
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FeedAuthorAvatar(
                        avatarUrl = currentUserAvatarUrl,
                        displayName = currentUserName.ifBlank { "Bạn" },
                        imageLoader = imageLoader,
                        sizeDp = 44,
                        isLive = false,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = currentUserName.ifBlank { "Bạn" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Box {
                            Surface(
                                color = surfaceElevated,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, dividerColor),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !isPublishing) {
                                        visibilityMenuExpanded = true
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = selectedVisibility.icon,
                                        contentDescription = null,
                                        tint = accentPink,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = selectedVisibility.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = primaryText,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Chọn quyền riêng tư",
                                        tint = secondaryText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = visibilityMenuExpanded,
                                onDismissRequest = { visibilityMenuExpanded = false },
                                containerColor = if (isDarkTheme) Color(0xFF18181E) else Color(0xFFFFFFFF),
                            ) {
                                PostVisibilityOption.entries.forEach { option ->
                                    val isSelected = option == selectedVisibility
                                    DropdownMenuItem(
                                        text = {
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    text = option.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) accentPink else primaryText,
                                                )
                                                Text(
                                                    text = option.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = secondaryText,
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = option.icon,
                                                contentDescription = null,
                                                tint = if (isSelected) accentPink else secondaryText,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = accentPink,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            visibilityMenuExpanded = false
                                            onVisibilityChange(option)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Spacious multi-line content input
                OutlinedTextField(
                    value = draftContent,
                    onValueChange = onDraftChange,
                    enabled = !isPublishing,
                    placeholder = {
                        Text(
                            text = "Bạn đang nghĩ gì?",
                            style = MaterialTheme.typography.bodyLarge,
                            color = secondaryText,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = primaryText),
                    minLines = 6,
                    maxLines = 16,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedPlaceholderColor = secondaryText,
                        unfocusedPlaceholderColor = secondaryText,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        cursorColor = accentPink,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp),
                )

                // Selected music preview pill
                AnimatedVisibility(visible = !selectedMusicTrackId.isNullOrBlank()) {
                    Surface(
                        color = surfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accentPink.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accentPink.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = accentPink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = selectedTrackLabel ?: "Nhạc đã chọn",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    selectedTrackLabel = null
                                    onMusicTrackSelected(null)
                                },
                                enabled = !isPublishing,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Gỡ nhạc",
                                    tint = secondaryText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // Selected primary media (video/photo) preview card
                AnimatedVisibility(visible = selectedMedia != null) {
                    val activeMedia = selectedMedia
                    val isVideoDraft = selectedMediaType == "video" || activeMedia?.isVideo == true
                    val liveNetworkStatus by NetworkStateMonitor.networkStatus.collectAsState()
                    val liveEffectiveQuality by NetworkStateMonitor.effectiveQuality.collectAsState()
                    val selectedVideoQuality = stateViewModel.feedSelectedVideoQuality

                    LaunchedEffect(liveEffectiveQuality, isVideoDraft, activeMedia?.uri) {
                        if (isVideoDraft && !stateViewModel.feedHasManualVideoQualityOverride) {
                            val autoTarget = if (liveEffectiveQuality == EffectiveQuality.HIGH) {
                                VideoExportQuality.FHD_1080P
                            } else {
                                VideoExportQuality.HD_720P
                            }
                            if (stateViewModel.feedSelectedVideoQuality != autoTarget) {
                                stateViewModel.updateFeedVideoExportQuality(
                                    quality = autoTarget,
                                    isManualOverride = false,
                                )
                            }
                        }
                    }

                    val previewThumbBitmap by produceState<Bitmap?>(
                        initialValue = null,
                        key1 = activeMedia?.uri,
                        key2 = isVideoDraft,
                    ) {
                        val targetUri = activeMedia?.uri ?: return@produceState
                        value = if (isVideoDraft) {
                            VideoProcessor.extractThumbnailBitmap(context, targetUri)
                        } else {
                            ImageFilterProcessor.loadPreviewBitmap(context, targetUri)
                        }
                    }

                    Surface(
                        color = surfaceElevated,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, dividerColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black),
                                ) {
                                    val thumb = previewThumbBitmap
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = "Xem trước media",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isVideoDraft) {
                                                Icons.Default.VideoLibrary
                                            } else {
                                                Icons.Default.PhotoLibrary
                                            },
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.75f),
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                    if (isVideoDraft) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.72f)),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Video đã sẵn sàng",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = if (isVideoDraft) {
                                            val parts = buildList {
                                                if (cachedVideoSizeBytes > 0L) {
                                                    add(VideoProcessor.formatFileSizeLabel(cachedVideoSizeBytes))
                                                }
                                                if (cachedVideoDurationMs > 0L) {
                                                    add(VideoProcessor.formatDurationLabel(cachedVideoDurationMs))
                                                }
                                            }
                                            if (parts.isEmpty()) "Video đã chọn"
                                            else "Video (${parts.joinToString(" · ")})"
                                        } else {
                                            "Ảnh đã chọn"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Bộ lọc: ${selectedFilter.label}${if (isVideoDraft) " · Xuất ${selectedVideoQuality.badgeLabel} MP4" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        modifier = Modifier.padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            color = surfaceTool,
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable(enabled = !isPublishing && activeMedia != null) {
                                                    (rawPickedDraft ?: activeMedia)?.let(onEditMedia)
                                                },
                                        ) {
                                            Text(
                                                text = "Chỉnh sửa",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = primaryText,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            )
                                        }
                                        Surface(
                                            color = Color(0xFFFF3B30).copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable(enabled = !isPublishing) { onClearMedia() },
                                        ) {
                                            Text(
                                                text = "Gỡ",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFFF453A),
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            if (isVideoDraft) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Độ phân giải xuất:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = secondaryText,
                                    )
                                    Surface(
                                        color = sheetBackground,
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, dividerColor),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            listOf(
                                                VideoExportQuality.FHD_1080P,
                                                VideoExportQuality.HD_720P,
                                            ).forEach { option ->
                                                val isSelected = selectedVideoQuality == option
                                                Surface(
                                                    color = if (isSelected) accentPink else Color.Transparent,
                                                    shape = RoundedCornerShape(999.dp),
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .clickable(enabled = !isPublishing) {
                                                            haptics.onSegmentTick()
                                                            stateViewModel.updateFeedVideoExportQuality(
                                                                quality = option,
                                                                isManualOverride = true,
                                                            )
                                                        },
                                                ) {
                                                    Text(
                                                        text = option.chipLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isSelected) Color.White else secondaryText,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                val showCellularOrWeakWarning = selectedVideoQuality == VideoExportQuality.FHD_1080P && (
                                    liveNetworkStatus.connectionType == ConnectionType.CELLULAR ||
                                        liveNetworkStatus.speedTier == SpeedTier.WEAK ||
                                        liveNetworkStatus.connectionType == ConnectionType.OFFLINE
                                    )
                                AnimatedVisibility(visible = showCellularOrWeakWarning) {
                                    Text(
                                        text = "Đang dùng mạng di động/mạng yếu, chọn 720p sẽ đăng nhanh và tiết kiệm data hơn",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFE67E22),
                                    )
                                }
                            }
                        }
                    }
                }

                // Multi-photo preview row
                if (selectedImages.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        selectedImages.forEach { photoDraft ->
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(surfaceElevated),
                            ) {
                                AsyncImage(
                                    model = photoDraft.uri,
                                    imageLoader = imageLoader,
                                    contentDescription = "Ảnh đã chọn",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .clickable(enabled = !isPublishing) {
                                            onRemoveImage(photoDraft.uri)
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Xóa ảnh",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (isPublishing) {
                    val progressValue = publishProgress
                    if (progressValue != null) {
                        LinearProgressIndicator(
                            progress = { progressValue.coerceIn(0f, 1f) },
                            color = accentPink,
                            trackColor = surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = accentPink,
                            trackColor = surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    }
                }

                if (activeFeedError != null) {
                    InlineErrorDiagnosticText(
                        error = activeFeedError,
                        modifier = Modifier.fillMaxWidth(),
                        onDismiss = onDismissError,
                        onRetry = onRetryError,
                    )
                }

                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentPink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Bottom pinned section: media counter, rounded tool buttons, and full-width publish CTA
            HorizontalDivider(thickness = 0.75.dp, color = dividerColor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetBackground)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${if (hasVideoDraft) 1 else 0}/1 Video · $totalPhotoCount/10 Ảnh",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = secondaryText,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ComposerToolButton(
                        icon = Icons.Rounded.PhotoCamera,
                        label = "Camera",
                        enabled = !isPublishing,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFF38BDF8),
                        onClick = onOpenCamera,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Default.PhotoLibrary,
                        label = "Ảnh ($totalPhotoCount/10)",
                        enabled = !isPublishing && totalPhotoCount < 10,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFF34D399),
                        onClick = onPickImages,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Default.VideoLibrary,
                        label = "Video",
                        enabled = !isPublishing && !hasVideoDraft,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = Color(0xFFFBBF24),
                        onClick = onPickVideo,
                        modifier = Modifier.weight(1f),
                    )
                    ComposerToolButton(
                        icon = Icons.Rounded.MusicNote,
                        label = "Nhạc",
                        enabled = !isPublishing,
                        surfaceColor = surfaceTool,
                        contentColor = primaryText,
                        iconTint = accentPink,
                        onClick = { showMusicSheet = true },
                        modifier = Modifier.weight(1f),
                    )
                }

                Button(
                    onClick = onPublish,
                    enabled = !isPublishing && hasPublishableContent,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentPink,
                        contentColor = Color.White,
                        disabledContainerColor = accentPink.copy(alpha = if (isDarkTheme) 0.28f else 0.35f),
                        disabledContentColor = Color.White.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        text = if (isPublishing) "Đang đăng..." else "Đăng bài viết",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showMusicSheet) {
        EditorMusicLibrarySheet(
            engine = engine,
            selectedTrackId = selectedMusicTrackId,
            onSelectTrack = { track ->
                selectedTrackLabel = track?.let { "${it.title} · ${it.artist}" }
                onMusicTrackSelected(track?.id)
                showMusicSheet = false
            },
            onDismiss = { showMusicSheet = false },
        )
    }
}

@Composable
internal fun ComposerToolButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    surfaceColor: Color,
    contentColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = surfaceColor,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) iconTint else contentColor.copy(alpha = 0.3f),
                modifier = Modifier.size(21.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) contentColor else contentColor.copy(alpha = 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

