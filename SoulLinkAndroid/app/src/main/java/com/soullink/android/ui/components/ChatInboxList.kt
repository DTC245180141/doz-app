package com.soullink.android.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import com.soullink.android.ui.model.UserSearchUiModel
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.onVisibilityChanged
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.call.CallActivity
import com.soullink.android.call.CallTriggerMode
import com.soullink.android.call.WebRtcCallManager
import com.soullink.android.call.rememberCallPermissionRequester
import com.soullink.android.location.LocationTracker
import com.soullink.android.service.CallForegroundService
import com.soullink.android.service.CallSessionStatus
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.VideoProcessor
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredBanner
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import kotlinx.coroutines.flow.collectLatest
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.SoulLinkHaptics
import com.soullink.android.ui.media.LocalChatImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.model.ActiveConversationTarget
import com.soullink.android.ui.model.ArchivedConversationUiModel
import com.soullink.android.ui.model.FriendMoodStatusUiModel
import com.soullink.android.ui.model.MoodUiModel
import com.soullink.android.ui.model.ChatMessageType
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.ConversationFilter
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.MessageDeliveryStatus
import com.soullink.android.ui.model.MessageUiModel
import com.soullink.android.ui.model.NotificationUiModel
import com.soullink.android.ui.model.StoryReplyQuoteUiModel
import com.soullink.android.ui.model.SystemNotificationUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.isSystemNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.CouplePalette
import com.soullink.android.ui.theme.IosBlue
import com.soullink.android.ui.theme.IosCardBg
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosGlassDarkBorder
import com.soullink.android.ui.theme.IosGlassLightBorder
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.IosSheetBg
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.liquidGlass
import com.soullink.android.ui.theme.glass.liquidGlassBackdropSource
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import uniffi.soullink_core.MessageReactionRecord
import uniffi.soullink_core.SoulLinkEngine



@Composable
internal fun UnifiedConversationPickerList(
    partners: List<ChatPartnerUiModel>,
    chatGroups: List<GroupSummaryUiModel>,
    notifications: List<NotificationUiModel>,
    systemNotifications: List<SystemNotificationUiModel> = emptyList(),
    unreadSystemNotificationsCount: Int = 0,
    activeLiveRooms: List<com.soullink.android.ui.model.LiveRoomUiModel> = emptyList(),
    onOpenLiveRoom: (com.soullink.android.ui.model.LiveRoomUiModel) -> Unit = {},
    friendsMoods: List<FriendMoodStatusUiModel>,
    myCurrentMood: MoodUiModel?,
    myDisplayName: String,
    myAvatarUrl: String?,
    onUpdateMyMood: (String, String) -> Unit,
    archivedCount: Int,
    selectedFilter: ConversationFilter,
    listState: LazyListState,
    palette: CouplePalette,
    haptics: SoulLinkHaptics,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    contentPadding: PaddingValues,
    onOpenNotificationFolder: (InboxNotificationFolder) -> Unit,
    onOpenMessageArchive: () -> Unit,
    onSelectFilter: (ConversationFilter) -> Unit,
    onSelectPartner: (ChatPartnerUiModel) -> Unit,
    onSelectGroup: (GroupSummaryUiModel) -> Unit,
    onArchivePartner: (ChatPartnerUiModel) -> Unit,
    onArchiveGroup: (GroupSummaryUiModel) -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onRequestClearConversation: (ActiveConversationTarget) -> Unit,
    onCreateGroupClick: () -> Unit,
    onFindFriendsClick: () -> Unit,
    onPairCoupleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val flatBgColor = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val flatTextColor = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
    val flatMutedColor = if (isDark) Color(0xFF8E8E93) else Color(0xFF6B7280)
    val flatDividerColor = if (isDark) Color(0xFF262629) else Color(0xFFE5E7EB)

    val interactionNotifications = remember(notifications) {
        notifications.filter {
            isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
        }
    }
    val systemModerationNotifications = remember(notifications) {
        notifications.filter { isSystemNotificationType(it.notificationType) }
    }
    val unreadInteractionCount = remember(interactionNotifications) {
        interactionNotifications.count { !it.isRead }
    }
    val unreadSystemCount: Int = remember(systemModerationNotifications, unreadSystemNotificationsCount) {
        systemModerationNotifications.count { !it.isRead } + unreadSystemNotificationsCount
    }
    val latestInteractionSummary = remember(interactionNotifications) {
        val latest = interactionNotifications.firstOrNull()
        if (latest == null) {
            "Lượt thích, bình luận & lời mời kết bạn"
        } else {
            val actor = latest.actorDisplayName.ifBlank { latest.actorUsername }
            val text = latest.previewText.ifBlank { "Có tương tác mới" }
            if (actor.isNotBlank()) "$actor: $text" else text
        }
    }
    val latestSystemSummary = remember(systemModerationNotifications, systemNotifications) {
        val sysFirst = systemNotifications.firstOrNull()
        if (sysFirst != null) {
            "${sysFirst.title} — ${sysFirst.body}"
        } else {
            val latest = systemModerationNotifications.firstOrNull()
            latest?.previewText?.takeIf { it.isNotBlank() }
                ?: "Cảnh báo quản trị Meyin, bảo mật & cập nhật"
        }
    }
    val rows = remember(partners, chatGroups, selectedFilter) {
        fun rowActivityMs(row: UnifiedConversationRow): Long = when (row) {
            is UnifiedConversationRow.DirectRow -> row.partner.lastMessageAtMs
            is UnifiedConversationRow.GroupRow -> row.group.lastMessageAtMs
        }
        fun rowUnread(row: UnifiedConversationRow): Int = when (row) {
            is UnifiedConversationRow.DirectRow -> row.partner.unreadCount
            is UnifiedConversationRow.GroupRow -> row.group.unreadCount
        }
        fun isCoupleDirect(row: UnifiedConversationRow): Boolean =
            row is UnifiedConversationRow.DirectRow &&
                row.partner.relationType.equals("couple", ignoreCase = true)

        val raw = when (selectedFilter) {
            ConversationFilter.ALL -> {
                partners.map { UnifiedConversationRow.DirectRow(it) } +
                    chatGroups.map { UnifiedConversationRow.GroupRow(it) }
            }
            ConversationFilter.DIRECT -> partners.map { UnifiedConversationRow.DirectRow(it) }
            ConversationFilter.GROUP -> chatGroups.map { UnifiedConversationRow.GroupRow(it) }
        }
        raw.sortedWith(
            compareByDescending<UnifiedConversationRow> { rowActivityMs(it) }
                .thenByDescending { rowUnread(it) > 0 }
                .thenByDescending { isCoupleDirect(it) },
        )
    }

    val onlineFriends = remember(partners) {
        partners
            .filter { partner ->
                partner.isOnline &&
                    (partner.relationType.equals("friend", ignoreCase = true) ||
                        partner.relationType.equals("couple", ignoreCase = true))
            }
            .distinctBy { it.userId.trim().lowercase() }
    }

    var showEditMyMoodDialog by remember { mutableStateOf(false) }

    if (showEditMyMoodDialog) {
        var selectedEmoji by remember { mutableStateOf(myCurrentMood?.emoji?.ifBlank { "✨" } ?: "✨") }
        var statusInput by remember { mutableStateOf(myCurrentMood?.statusText.orEmpty()) }
        val presets = remember { listOf("🥰", "✨", "☕", "😴", "💻", "🥺", "🔥", "🎧") }
        AlertDialog(
            onDismissRequest = { showEditMyMoodDialog = false },
            title = { Text("Trạng thái ghim của bạn") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            items = presets,
                            key = { it },
                            contentType = { "mood_emoji_preset" },
                        ) { emoji ->
                            val selected = selectedEmoji == emoji
                            Surface(
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.onSegmentTick()
                                        selectedEmoji = emoji
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = emoji, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = statusInput,
                        onValueChange = { if (it.length <= 60) statusInput = it },
                        label = { Text("Ghi chú ngắn (tối đa 60 ký tự)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        onUpdateMyMood(selectedEmoji, statusInput)
                        showEditMyMoodDialog = false
                    },
                ) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditMyMoodDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier.background(flatBgColor),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item(key = "friends_mood_status_bar", contentType = "mood_bar") {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .padding(vertical = 10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "my_mood_pill") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(68.dp)
                            .clickable {
                                haptics.onSegmentTick()
                                showEditMyMoodDialog = true
                            },
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            FeedAuthorAvatar(
                                avatarUrl = myAvatarUrl,
                                displayName = myDisplayName,
                                imageLoader = imageLoader,
                                sizeDp = 52,
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.5.dp, flatBgColor),
                            ) {
                                Text(
                                    text = myCurrentMood?.emoji?.ifBlank { "+" } ?: "+",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = myCurrentMood?.statusText?.ifBlank { "Ghim tâm trạng" } ?: "Ghim tâm trạng",
                            style = MaterialTheme.typography.labelSmall,
                            color = flatMutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                items(
                    items = friendsMoods,
                    key = { "mood-${it.userId}" },
                    contentType = { "friend_mood" },
                ) { moodItem ->
                    val matchedPartner = partners.firstOrNull {
                        it.userId.equals(moodItem.userId, ignoreCase = true)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(68.dp)
                            .clickable {
                                haptics.onSegmentTick()
                                if (matchedPartner != null) {
                                    onSelectPartner(matchedPartner)
                                } else {
                                    onSelectPartner(
                                        ChatPartnerUiModel(
                                            userId = moodItem.userId,
                                            username = moodItem.username,
                                            displayName = moodItem.displayName,
                                            avatarUrl = moodItem.avatarUrl,
                                            isOnline = moodItem.isOnline,
                                            isVerifiedRealUser = false,
                                            relationType = if (moodItem.isCouple) "couple" else "friend",
                                        ),
                                    )
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            FeedAuthorAvatar(
                                avatarUrl = moodItem.avatarUrl,
                                displayName = moodItem.displayName,
                                imageLoader = imageLoader,
                                sizeDp = 52,
                                showOnlineRing = moodItem.isOnline,
                                onlineRingColor = if (moodItem.isCouple) palette.heartColor else palette.onlineBadgeColor,
                            )
                            if (moodItem.emoji.isNotBlank()) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.5.dp, flatBgColor),
                                ) {
                                    Text(
                                        text = moodItem.emoji,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = moodItem.statusText.ifBlank { moodItem.displayName },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (moodItem.isCouple) palette.heartColor else flatTextColor,
                            fontWeight = if (moodItem.isCouple) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
        }

        // 1. Thư mục con cố định: Thông báo tương tác (TikTok Inbox style)
        item(key = "pinned_folder_notifications", contentType = "pinned_folder") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .clickable { onOpenNotificationFolder(InboxNotificationFolder.INTERACTION) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF2D55).copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = "Thông báo",
                            tint = Color(0xFFFF2D55),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Thông báo",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = flatTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = latestInteractionSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unreadInteractionCount > 0) flatTextColor else flatMutedColor,
                            fontWeight = if (unreadInteractionCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (unreadInteractionCount > 0) {
                        Badge(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = if (unreadInteractionCount > 99) "99+" else "$unreadInteractionCount",
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = flatMutedColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
            }
        }

        // 2. Mục ghim cố định duy nhất: Thông báo hệ thống (Admin DoffZuck & Bảo mật)
        item(key = "pinned_folder_system_notifications", contentType = "pinned_folder") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(flatBgColor)
                    .clickable { onOpenNotificationFolder(InboxNotificationFolder.SYSTEM) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = "Thông báo hệ thống",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Thông báo hệ thống",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = flatTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = latestSystemSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unreadSystemCount > 0) flatTextColor else flatMutedColor,
                            fontWeight = if (unreadSystemCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (unreadSystemCount > 0) {
                        Badge(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = if (unreadSystemCount > 99) "99+" else "$unreadSystemCount",
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = flatMutedColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
            }
        }

        item(key = "conv_filter_bar", contentType = "filter_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConversationFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        ConversationFilter.ALL -> partners.size + chatGroups.size
                        ConversationFilter.DIRECT -> partners.size
                        ConversationFilter.GROUP -> chatGroups.size
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text("${filter.label} ($count)") },
                    )
                }
            }
        }

        if (onlineFriends.isNotEmpty()) {
            item(key = "online_friends_strip", contentType = "online_friends_strip") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(
                        items = onlineFriends,
                        key = { "online-${it.userId}" },
                        contentType = { "online_friend" },
                    ) { partner ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .width(60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.onSegmentTick()
                                    onSelectPartner(partner)
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            val partnerLiveRoom = activeLiveRooms.firstOrNull {
                                it.hostUserId.equals(partner.userId, ignoreCase = true) && it.isActive
                            }
                            FeedAuthorAvatar(
                                avatarUrl = partner.avatarUrl,
                                displayName = partner.displayName,
                                imageLoader = imageLoader,
                                sizeDp = 50,
                                showOnlineRing = true,
                                onlineRingColor = palette.onlineBadgeColor,
                                isLive = partnerLiveRoom != null,
                                onLiveClick = partnerLiveRoom?.let { r -> { onOpenLiveRoom(r) } },
                            )
                            Text(
                                text = partner.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            item(key = "conv_filtered_empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    motionState = motionState,
                    pressScaleEnabled = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (selectedFilter == ConversationFilter.GROUP) {
                                Icons.Default.Groups
                            } else {
                                Icons.AutoMirrored.Filled.Chat
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = if (selectedFilter == ConversationFilter.GROUP) {
                                "Chưa có Nhóm Chat nào"
                            } else {
                                "Chưa có hội thoại cá nhân nào"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (selectedFilter == ConversationFilter.GROUP) {
                                "Nhấn nút (+) trên thanh tiêu đề hoặc bên dưới để chọn bạn bè và tạo Nhóm Chat nhanh."
                            } else {
                                "Tìm kiếm bạn bè hoặc ghép đôi để bắt đầu cuộc trò chuyện E2EE."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (selectedFilter == ConversationFilter.GROUP) {
                            Button(onClick = onCreateGroupClick) {
                                Icon(
                                    imageVector = Icons.Default.GroupAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tạo Nhóm Chat ngay")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onFindFriendsClick,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Explore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tìm bạn bè")
                                }
                                Button(
                                    onClick = onPairCoupleClick,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Ghép đôi")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = rows,
                key = { it.key },
                contentType = { row ->
                    when (row) {
                        is UnifiedConversationRow.DirectRow -> "conversation_partner_row"
                        is UnifiedConversationRow.GroupRow -> "conversation_group_row"
                    }
                },
            ) { row ->
                when (row) {
                    is UnifiedConversationRow.DirectRow -> {
                        val partner = row.partner
                        val isCouple = partner.relationType.equals("couple", ignoreCase = true)
                        val isUnread = partner.unreadCount > 0
                        SwipeToArchiveRow(
                            itemKey = row.key,
                            haptics = haptics,
                            onSwipeArchive = { onArchivePartner(partner) },
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(flatBgColor)
                                .combinedClickable(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectPartner(partner)
                                    },
                                    onLongClick = {
                                        haptics.onLongPress()
                                        onRequestClearConversation(ActiveConversationTarget.Direct(partner))
                                    },
                                ),
                        ) {
                            val hasChatHistory = !partner.lastMessagePreview.isNullOrBlank() ||
                                partner.lastMessageAtMs > 0L ||
                                !partner.lastMessageAt.isNullOrBlank() ||
                                partner.unreadCount > 0
                            val lastMessageTimeLabel = remember(partner.lastMessageAt) {
                                partner.lastMessageAt?.takeIf { it.isNotBlank() }?.let {
                                    uniffi.soullink_core.formatRelativeTimeViShared(it)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val isFriendOrCouple = partner.relationType.equals("friend", ignoreCase = true) ||
                                    partner.relationType.equals("couple", ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            haptics.onSegmentTick()
                                            onOpenUserProfile(partner.userId)
                                        },
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = partner.avatarUrl,
                                        displayName = partner.displayName,
                                        imageLoader = imageLoader,
                                        sizeDp = 50,
                                        showOnlineRing = partner.isOnline && isFriendOrCouple,
                                        onlineRingColor = palette.onlineBadgeColor,
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = partner.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (partner.isVerifiedRealUser) {
                                            VerifiedRealUserBadge(compact = true)
                                        }
                                        if (isCouple) {
                                            Surface(
                                                color = palette.heartColor.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = "Người thương",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.heartColor,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (partner.isOnline) {
                                        Text(
                                            text = "Đang hoạt động",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ONLINE_GREEN,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val previewLine = if (hasChatHistory) {
                                        partner.lastMessagePreview?.takeIf { it.isNotBlank() }
                                            ?.let { sanitizeChatSharePreview(it) }
                                            ?: "Nhấn để mở cuộc trò chuyện"
                                    } else {
                                        buildString {
                                            append("@${partner.username}")
                                            if (partner.moodSummary.isNotBlank()) {
                                                append(" · ${partner.moodSummary}")
                                            }
                                        }
                                    }
                                    Text(
                                        text = previewLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isUnread) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (hasChatHistory) {
                                    if (!lastMessageTimeLabel.isNullOrBlank() || isUnread) {
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (!lastMessageTimeLabel.isNullOrBlank()) {
                                                Text(
                                                    text = lastMessageTimeLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isUnread) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                            if (isUnread) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                                ) {
                                                    Text(
                                                        text = if (partner.unreadCount > 99) "99+" else "${partner.unreadCount}",
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onSelectPartner(partner)
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text("Nhắn tin", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
                        }
                        }
                    }

                    is UnifiedConversationRow.GroupRow -> {
                        val group = row.group
                        val isGroupUnread = group.unreadCount > 0
                        SwipeToArchiveRow(
                            itemKey = row.key,
                            haptics = haptics,
                            onSwipeArchive = { onArchiveGroup(group) },
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(flatBgColor)
                                .combinedClickable(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectGroup(group)
                                    },
                                    onLongClick = {
                                        haptics.onLongPress()
                                        onRequestClearConversation(ActiveConversationTarget.Group(group))
                                    },
                                ),
                        ) {
                            val groupTimeLabel = remember(group.lastMessageAt) {
                                group.lastMessageAt?.takeIf { it.isNotBlank() }?.let {
                                    uniffi.soullink_core.formatRelativeTimeViShared(it)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Groups,
                                        contentDescription = group.name,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = group.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "Nhóm · ${group.membersCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }

                                    val preview = group.lastMessagePreview?.takeIf { it.isNotBlank() }
                                        ?.let { sanitizeChatSharePreview(it) }
                                        ?: "Nhóm chat thời gian thực · Nhấn để nhắn tin"
                                    Text(
                                        text = preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isGroupUnread) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isGroupUnread) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (!groupTimeLabel.isNullOrBlank() || isGroupUnread) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (!groupTimeLabel.isNullOrBlank()) {
                                            Text(
                                                text = groupTimeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isGroupUnread) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isGroupUnread) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                            )
                                        }
                                        if (isGroupUnread) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) {
                                                Text(
                                                    text = if (group.unreadCount > 99) "99+" else "${group.unreadCount}",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = flatDividerColor)
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InboxNotificationsFolderScreen(
    folder: InboxNotificationFolder,
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenUserProfile: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    val isDark = LocalLiquidGlassDarkTheme.current
    val bgColor = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val textColor = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
    val mutedColor = if (isDark) Color(0xFF8E8E93) else Color(0xFF6B7280)
    val dividerColor = if (isDark) Color(0xFF262629) else Color(0xFFE5E7EB)

    val filteredNotifications = remember(stateViewModel.notifications, folder) {
        when (folder) {
            InboxNotificationFolder.INTERACTION -> stateViewModel.notifications.filter {
                isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
            }
            InboxNotificationFolder.SYSTEM -> stateViewModel.notifications.filter {
                isSystemNotificationType(it.notificationType)
            }
        }
    }

    LaunchedEffect(folder) {
        if (folder == InboxNotificationFolder.SYSTEM) {
            val sysFeed = withContext(Dispatchers.IO) {
                runCatching { engine.fetchSystemNotifications() }.getOrNull()
            }
            if (sysFeed != null) {
                stateViewModel.systemNotifications = sysFeed.notifications.map { it.toUiModel() }.toImmutableList()
                stateViewModel.unreadSystemNotificationsCount = sysFeed.unreadCount.toInt().coerceAtLeast(0)
                if (sysFeed.unreadCount > 0 || sysFeed.notifications.any { !it.isRead }) {
                    withContext(Dispatchers.IO) {
                        runCatching { engine.markSystemNotificationsRead(emptyList()) }
                    }
                    stateViewModel.systemNotifications = stateViewModel.systemNotifications
                        .map { it.copy(isRead = true) }
                        .toImmutableList()
                    stateViewModel.unreadSystemNotificationsCount = 0
                }
            }
        }
        val snapshot = withContext(Dispatchers.IO) { runCatching { engine.fetchNotifications() }.getOrNull() }
        if (snapshot != null) {
            stateViewModel.notifications = snapshot.notifications
                .filter { isAllowedNotificationType(it.notificationType) }
                .map { it.toUiModel() }
                .toImmutableList()
            stateViewModel.unreadNotificationsCount = snapshot.unreadNotificationsCount.toInt().coerceAtLeast(0)
        }
        val unreadIds = stateViewModel.notifications
            .filter {
                !it.isRead && when (folder) {
                    InboxNotificationFolder.INTERACTION ->
                        isAllowedNotificationType(it.notificationType) && !isSystemNotificationType(it.notificationType)
                    InboxNotificationFolder.SYSTEM ->
                        isSystemNotificationType(it.notificationType)
                }
            }
            .map { it.id }
        if (unreadIds.isNotEmpty()) {
            stateViewModel.notifications = stateViewModel.notifications.map { item ->
                if (item.id in unreadIds) item.copy(isRead = true) else item
            }.toImmutableList()
            stateViewModel.unreadNotificationsCount =
                (stateViewModel.unreadNotificationsCount - unreadIds.size).coerceAtLeast(0)
            withContext(Dispatchers.IO) {
                for (id in unreadIds) {
                    runCatching { engine.markNotificationsRead(id) }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                    tint = textColor,
                )
            }
            Text(
                text = if (folder == InboxNotificationFolder.INTERACTION) "Thông báo" else "Thông báo hệ thống",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (filteredNotifications.any { !it.isRead }) {
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        val ids = filteredNotifications.filter { !it.isRead }.map { it.id }
                        stateViewModel.notifications = stateViewModel.notifications.map {
                            if (it.id in ids) it.copy(isRead = true) else it
                        }.toImmutableList()
                        scope.launch(Dispatchers.IO) {
                            for (id in ids) {
                                runCatching { engine.markNotificationsRead(id) }
                            }
                        }
                    },
                ) {
                    Text("Đọc tất cả")
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

        val systemSecurityItems: List<SystemNotificationUiModel> = if (folder == InboxNotificationFolder.SYSTEM) {
            stateViewModel.systemNotifications
        } else {
            emptyList()
        }
        val isFolderEmpty = filteredNotifications.isEmpty() && systemSecurityItems.isEmpty()
        if (isFolderEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = contentPadding.calculateBottomPadding()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (folder == InboxNotificationFolder.INTERACTION) {
                        "Chưa có thông báo tương tác nào."
                    } else {
                        "Chưa có thông báo hệ thống nào từ Meyin."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = mutedColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                if (systemSecurityItems.isNotEmpty()) {
                    items(
                        items = systemSecurityItems,
                        key = { "sys_${it.id}" },
                        contentType = { "system_security_alert" },
                    ) { alert ->
                        SystemSecurityAlertCard(
                            alert = alert,
                            isDark = isDark,
                        )
                    }
                }
                items(
                    items = filteredNotifications,
                    key = { it.id },
                    contentType = { "chat_notification" },
                ) { notif ->
                    val matchedPost = remember(notif.postId, stateViewModel.feedPosts) {
                        val pid = notif.postId?.trim().orEmpty()
                        if (pid.isBlank()) null
                        else stateViewModel.feedPosts.firstOrNull { it.id.equals(pid, ignoreCase = true) }
                    }
                    val isVideoTarget = remember(matchedPost, notif.notificationType) {
                        val t = notif.notificationType.uppercase()
                        t.contains("VIDEO") || t.contains("CLIP") ||
                            matchedPost?.postKind.equals("clip", ignoreCase = true) ||
                            matchedPost?.mediaType.equals("video", ignoreCase = true) ||
                            !matchedPost?.videoUrl.isNullOrBlank()
                    }
                    val isStoryTarget = remember(notif.notificationType, notif.postId, notif.referenceId) {
                        val t = notif.notificationType.uppercase()
                        t.contains("STORY") || (notif.postId.isNullOrBlank() && !notif.referenceId.isNullOrBlank())
                    }
                    val displayMessage = remember(notif.id, notif.notificationType, notif.previewText, isVideoTarget, isStoryTarget) {
                        formatNotificationDisplayText(notif, isVideoTarget = isVideoTarget, isStoryTarget = isStoryTarget)
                    }
                    val isSocialProfileType = remember(notif.notificationType) {
                        val t = notif.notificationType.uppercase()
                        t.contains("FRIEND") || t.contains("COUPLE") || t.contains("FOLLOW")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = folder == InboxNotificationFolder.INTERACTION &&
                                    (isSocialProfileType || !notif.postId.isNullOrBlank() || !notif.referenceId.isNullOrBlank()),
                            ) {
                                when {
                                    isSocialProfileType -> {
                                        if (notif.actorId.isNotBlank()) onOpenUserProfile(notif.actorId)
                                    }
                                    isStoryTarget -> {
                                        Toast.makeText(
                                            context,
                                            "Story/Moment này đã hết hạn hoặc không còn khả dụng.",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    isVideoTarget && !notif.postId.isNullOrBlank() -> {
                                        stateViewModel.updateShowMessagesScreen(false)
                                        stateViewModel.selectTab(1)
                                    }
                                    !notif.postId.isNullOrBlank() -> {
                                        stateViewModel.updateShowMessagesScreen(false)
                                        stateViewModel.selectTab(0)
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (folder == InboxNotificationFolder.SYSTEM) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = notif.actorId.isNotBlank()) {
                                        onOpenUserProfile(notif.actorId)
                                    },
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = notif.actorAvatarUrl,
                                    displayName = notif.actorDisplayName.ifBlank { notif.actorUsername },
                                    imageLoader = imageLoader,
                                    sizeDp = 42,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (folder == InboxNotificationFolder.SYSTEM) {
                                    "Hệ thống Meyin"
                                } else {
                                    notif.actorDisplayName.ifBlank { notif.actorUsername }.ifBlank { "Thông báo" }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = displayMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }
        }
    }
}

@Composable
internal fun SwipeToArchiveRow(
    itemKey: String,
    haptics: SoulLinkHaptics,
    onSwipeArchive: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val maxSwipePx = remember(density) { with(density) { 104.dp.toPx() } }
    val thresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    val dragOffset = remember(itemKey) { Animatable(0f) }
    val latestOnArchive by rememberUpdatedState(onSwipeArchive)

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .graphicsLayer {
                    val progress = (-dragOffset.value / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    val s = 0.8f + 0.2f * progress
                    scaleX = s
                    scaleY = s
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Archive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Lưu trữ",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragOffset.value }
                .pointerInput(itemKey) {
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = { triggered = false },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (dragOffset.value + dragAmount).coerceIn(-maxSwipePx, 0f)
                            scope.launch { dragOffset.snapTo(next) }
                            if (!triggered && next <= -thresholdPx) {
                                triggered = true
                                haptics.onSwipeReplyThresholdReached()
                            }
                        },
                        onDragEnd = {
                            if (dragOffset.value <= -thresholdPx) {
                                haptics.onSwipeReplyCommitted()
                                latestOnArchive()
                            }
                            scope.launch {
                                dragOffset.animateTo(
                                    0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f) }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

private fun formatNotificationDisplayText(
    notif: NotificationUiModel,
    isVideoTarget: Boolean = false,
    isStoryTarget: Boolean = false,
): String {
    val rawPreview = notif.previewText.trim()
    val preview = if (rawPreview.equals("Có cập nhật mới", ignoreCase = true)) "" else rawPreview
    val type = notif.notificationType.trim().uppercase()
    val targetLabel = when {
        isStoryTarget -> "Story"
        isVideoTarget -> "video"
        else -> "bài viết"
    }
    return when {
        type.contains("REPLY") ->
            if (preview.isNotBlank()) "đã trả lời bình luận của bạn ở $targetLabel: \"$preview\""
            else "đã trả lời bình luận của bạn ở $targetLabel."
        type.contains("MENTION") ->
            if (preview.isNotBlank()) "đã nhắc đến bạn ở $targetLabel: \"$preview\""
            else "đã nhắc đến bạn ở $targetLabel."
        type.contains("COMMENT") ->
            if (preview.isNotBlank()) "đã bình luận về $targetLabel của bạn: \"$preview\""
            else "đã bình luận về $targetLabel của bạn."
        isStoryTarget && (type.contains("LIKE") || type.contains("REACT")) ->
            if (preview.isNotBlank()) "đã thả cảm xúc Story của bạn: \"$preview\""
            else "đã thả cảm xúc Story của bạn."
        isStoryTarget ->
            if (preview.isNotBlank()) "đã tương tác với Story của bạn: \"$preview\""
            else "đã tương tác với Story của bạn."
        type.contains("LIKE") || type.contains("REACT") ->
            "đã thả cảm xúc về $targetLabel của bạn."
        type.contains("FRIEND_REQUEST") -> "đã gửi lời mời kết bạn."
        type.contains("FRIEND_ACCEPT") -> "đã chấp nhận lời mời kết bạn."
        type.contains("COUPLE") -> "đã gửi tương tác cặp đôi."
        preview.isNotBlank() -> preview
        else -> "Có tương tác mới."
    }
}

