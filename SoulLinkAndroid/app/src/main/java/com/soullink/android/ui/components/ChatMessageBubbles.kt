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
import androidx.compose.ui.unit.sp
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
internal fun ChatRoomReadyEmptyState(
    activeTarget: ActiveConversationTarget,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle) = when (activeTarget) {
        is ActiveConversationTarget.Direct -> {
            "Trò chuyện với ${activeTarget.partner.displayName}" to
                "Tin nhắn và hình ảnh gửi tới @${activeTarget.partner.username} được bảo mật riêng tư. Hãy gửi lời chào đầu tiên!"
        }
        is ActiveConversationTarget.Group -> {
            "Nhóm Chat: ${activeTarget.group.name}" to
                "Nhóm có ${activeTarget.group.membersCount} thành viên. Gửi tin nhắn, ảnh kèm bộ lọc màu hoặc video 1080p thời gian thực!"
        }
    }
    Box(
        modifier = modifier.padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = if (activeTarget is ActiveConversationTarget.Group) {
                        Icons.Default.Groups
                    } else {
                        Icons.Default.Shield
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ChatMessagesLazyList(
    engine: SoulLinkEngine,
    messages: ImmutableList<MessageUiModel>,
    syncedReactions: Map<String, List<MessageReactionRecord>> = emptyMap(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    highlightedMessageId: String?,
    listState: LazyListState,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    motionState: LiquidGlassMotionState,
    contentPadding: PaddingValues,
    onSelectReply: (MessageUiModel) -> Unit,
    onToggleHeart: (String) -> Unit,
    onLongPressMessage: (MessageUiModel) -> Unit,
    onClickReplyTarget: (String) -> Unit,
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onOpenSharedPost: (PostShareCardPayload) -> Unit = {},
    onDownloadFile: (FileAttachmentPayload) -> Unit = {},
    onOpenImage: (PreviewMediaTarget) -> Unit,
    onCallBack: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val latestOutgoingMessageId = remember(messages) {
        messages.firstOrNull {
            it.isMine &&
                it.type != ChatMessageType.SYSTEM_NOTICE &&
                it.type != ChatMessageType.CALL_LOG
        }?.id
    }
    val context = LocalContext.current
    val sharedVoicePlayer = remember(context) { SharedVoiceOpusPlayerState(context) }
    DisposableEffect(sharedVoicePlayer) {
        onDispose {
            sharedVoicePlayer.release()
        }
    }

    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = messages,
            key = { it.id },
            contentType = {
                when {
                    it.isRecalled -> "RECALLED"
                    !it.decryptError.isNullOrBlank() || it.content == LEGACY_E2EE_UNDECRYPTABLE_TEXT -> "LEGACY_E2EE_LOCKED"
                    else -> it.type
                }
            },
        ) { item ->
            val isHighlighted = item.id == highlightedMessageId
            val showDeliveryStatus = item.id == latestOutgoingMessageId
            val itemReactions = syncedReactions[item.id].orEmpty()
            val isLegacyLockedMessage = !item.isRecalled &&
                (!item.decryptError.isNullOrBlank() || item.content == LEGACY_E2EE_UNDECRYPTABLE_TEXT)
            Column(modifier = Modifier.fillMaxWidth()) {
                if (item.isRecalled) {
                    RecalledMessageBubble(
                        message = item,
                        showSenderName = showSenderName,
                        isHighlighted = isHighlighted,
                        haptics = haptics,
                        onLongPressMenu = { onLongPressMessage(item) },
                    )
                } else if (isLegacyLockedMessage) {
                    LegacyLockedMessageBubble(
                        message = item,
                        showSenderName = showSenderName,
                        isHighlighted = isHighlighted,
                        haptics = haptics,
                        onLongPressMenu = { onLongPressMessage(item) },
                    )
                } else {
                    when (item.type) {
                        ChatMessageType.SYSTEM_NOTICE -> {
                            SystemNoticeMessageRow(message = item)
                        }
                        ChatMessageType.CALL_LOG -> {
                            CallLogMessageRow(
                                message = item,
                                onCallBack = onCallBack,
                            )
                        }
                        ChatMessageType.MEMORY_CARD -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                MemoryCardMessageBubble(
                                    message = item,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    motionState = motionState,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onImageClick = { mediaId ->
                                        onOpenImage(
                                            PreviewMediaTarget(
                                                sharedKey = "chat-img-${item.id}-$mediaId",
                                                mediaId = mediaId,
                                                caption = item.memoryTitle ?: item.content,
                                            )
                                        )
                                    },
                                )
                            }
                        }
                        ChatMessageType.IMAGE_GROUP -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                ImageGroupMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                    onImageClick = { mediaId ->
                                        onOpenImage(
                                            PreviewMediaTarget(
                                                sharedKey = "chat-img-${item.id}-$mediaId",
                                                mediaId = mediaId,
                                                caption = item.content,
                                            )
                                        )
                                    },
                                )
                            }
                        }
                        ChatMessageType.VIDEO -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                VideoMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    engine = engine,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.LOCATION -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                LocationMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.PRODUCT_INQUIRY -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                ProductInquiryMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                )
                            }
                        }
                        ChatMessageType.VOICE_OPUS -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                VoiceOpusMessageBubble(
                                    message = item,
                                    isPlaying = sharedVoicePlayer.isMessagePlaying(item.id),
                                    onTogglePlay = { audioUrl ->
                                        sharedVoicePlayer.toggle(item.id, audioUrl)
                                    },
                                    showSenderName = showSenderName,
                                    palette = palette,
                                    haptics = haptics,
                                    onLongPressReply = { onLongPressMessage(item) },
                                )
                            }
                        }
                        ChatMessageType.TEXT -> {
                            SwipeableMessageRow(
                                messageId = item.id,
                                haptics = haptics,
                                onSwipeReply = { onSelectReply(item) },
                            ) {
                                TextMessageBubble(
                                    message = item,
                                    reactions = itemReactions,
                                    unavailableStoryIds = unavailableStoryIds,
                                    showSenderName = showSenderName,
                                    isHighlighted = isHighlighted,
                                    haptics = haptics,
                                    palette = palette,
                                    imageLoader = imageLoader,
                                    onLongPressReply = { onLongPressMessage(item) },
                                    onToggleHeart = { onToggleHeart(item.id) },
                                    onClickReplyTarget = onClickReplyTarget,
                                    onOpenReplyStory = onOpenReplyStory,
                                    onOpenSharedPost = onOpenSharedPost,
                                    onDownloadFile = onDownloadFile,
                                )
                            }
                        }
                    }
                }
                if (showDeliveryStatus) {
                    OutgoingDeliveryStatusRow(status = item.deliveryStatus)
                }
            }
        }
    }
}

@Composable
internal fun OutgoingDeliveryStatusRow(status: MessageDeliveryStatus) {
    val icon = when (status) {
        MessageDeliveryStatus.SENDING -> Icons.Default.Schedule
        MessageDeliveryStatus.SENT -> Icons.Default.Done
        MessageDeliveryStatus.DELIVERED,
        MessageDeliveryStatus.READ,
        -> Icons.Default.DoneAll
    }
    val tint = if (status == MessageDeliveryStatus.READ) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 3.dp, end = 6.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = status.labelVi,
            tint = tint,
            modifier = Modifier.size(12.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = status.labelVi,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}

/**
 * Zero-recomposition Swipe-to-Reply wrapper:
 * Reads horizontal drag offset solely inside `Modifier.graphicsLayer { translationX = ... }`.
 */
@Composable
internal fun SwipeableMessageRow(
    messageId: String,
    haptics: SoulLinkHaptics,
    onSwipeReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxSwipePx = remember(density) { with(density) { 84.dp.toPx() } }
    val thresholdPx = remember(density) { with(density) { 52.dp.toPx() } }
    val dragOffset = remember { Animatable(0f) }
    val latestOnReply by rememberUpdatedState(onSwipeReply)

    Box(modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Reply,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp)
                .graphicsLayer {
                    val progress = (dragOffset.value / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    val scale = 0.72f + 0.28f * progress
                    scaleX = scale
                    scaleY = scale
                    translationX = (dragOffset.value * 0.18f)
                },
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    // Deferred to GPU RenderNode Draw phase: 0 recompositions while dragging at 120Hz
                    translationX = dragOffset.value
                }
                .pointerInput(messageId) {
                    var thresholdTriggered = false
                    detectHorizontalDragGestures(
                        onDragStart = { thresholdTriggered = false },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (dragOffset.value + dragAmount).coerceIn(0f, maxSwipePx)
                            scope.launch { dragOffset.snapTo(next) }
                            if (!thresholdTriggered && next >= thresholdPx) {
                                thresholdTriggered = true
                                haptics.onSwipeReplyThresholdReached()
                            }
                        },
                        onDragEnd = {
                            if (dragOffset.value >= thresholdPx) {
                                haptics.onSwipeReplyCommitted()
                                latestOnReply()
                            }
                            scope.launch {
                                dragOffset.animateTo(
                                    targetValue = 0f,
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

@Composable
internal fun CallLogMessageRow(
    message: MessageUiModel,
    onCallBack: (isVideo: Boolean) -> Unit,
) {
    val isMissedOrRejected = message.content.contains("nhỡ", ignoreCase = true) ||
        message.content.contains("từ chối", ignoreCase = true)
    val isVideo = message.content.contains("video", ignoreCase = true)
    val accentColor = if (isMissedOrRejected) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val directionIcon = when {
        isMissedOrRejected -> Icons.AutoMirrored.Rounded.CallMissed
        message.isMine -> Icons.AutoMirrored.Rounded.CallMade
        else -> Icons.AutoMirrored.Rounded.CallReceived
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = if (isMissedOrRejected) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.24f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = directionIcon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isVideo) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMissedOrRejected) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (message.isMine) "Cuộc gọi đi" else "Cuộc gọi đến")
                            append(" · ")
                            append(message.sentAt)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    color = accentColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onCallBack(isVideo) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = "Gọi lại",
                            tint = accentColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Gọi lại",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SystemNoticeMessageRow(message: MessageUiModel) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .liquidGlass(
                    shape = RoundedCornerShape(999.dp),
                    blurRadius = 24f,
                    tintColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                    enableMirrorSwipe = false,
                    useBackdropBlur = false,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

internal const val LEGACY_E2EE_UNDECRYPTABLE_TEXT =
    "Tin nhắn được mã hóa bằng khóa thiết bị cũ, không thể giải mã trên thiết bị này"

internal val LocalOnRequestE2eeRestore = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun LegacyLockedMessageBubble(
    message: MessageUiModel,
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    onLongPressMenu: () -> Unit,
) {
    val latestOnMenu by rememberUpdatedState(onLongPressMenu)
    val onRequestRestore = LocalOnRequestE2eeRestore.current
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(
                width = if (isHighlighted) 1.8.dp else 1.dp,
                color = if (isHighlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 280.dp)
                .pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnMenu()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.60f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = LEGACY_E2EE_UNDECRYPTABLE_TEXT,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
                if (onRequestRestore != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        onClick = {
                            haptics.onSegmentTick()
                            onRequestRestore()
                        },
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        contentColor = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "Khôi phục tin nhắn cũ",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecalledMessageBubble(
    message: MessageUiModel,
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    onLongPressMenu: () -> Unit,
) {
    val latestOnMenu by rememberUpdatedState(onLongPressMenu)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(
                width = if (isHighlighted) 1.8.dp else 1.dp,
                color = if (isHighlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 280.dp)
                .pointerInput(message.id) {
                    detectTapGestures(
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnMenu()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Tin nhắn đã bị thu hồi",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun LocationMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    val context = LocalContext.current
    val parsed = remember(message.content) {
        runCatching {
            val obj = JSONObject(message.content)
            Triple(
                obj.optDouble("latitude", 0.0),
                obj.optDouble("longitude", 0.0),
                obj.optString("address", "").trim(),
            )
        }.getOrNull()
    }
    val lat = parsed?.first ?: 0.0
    val lng = parsed?.second ?: 0.0
    val address = parsed?.third?.takeIf { it.isNotBlank() }
        ?: String.format(Locale.US, "%.5f, %.5f", lat, lng)

    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Vị trí điểm hẹn",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = address,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = String.format(Locale.US, "%.5f, %.5f", lat, lng),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        val navUri = Uri.parse("google.navigation:q=$lat,$lng")
                        val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val launched = runCatching {
                            context.startActivity(navIntent)
                            true
                        }.getOrDefault(false)
                        if (!launched) {
                            val encodedLabel = Uri.encode(address)
                            val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($encodedLabel)")
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, geoUri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Directions,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chỉ đường tới đây", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun ProductInquiryMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    val parsed = remember(message.content) {
        runCatching {
            val obj = JSONObject(message.content)
            val title = obj.optString("title", "Sản phẩm Meyin")
            val price = obj.optLong("price", 0L)
            val thumb = obj.optString("thumbnail_url", "").trim().takeIf { it.isNotEmpty() }
            val note = obj.optString("note", "").trim()
            listOf(title, price, thumb, note)
        }.getOrNull()
    }
    val title = (parsed?.getOrNull(0) as? String) ?: "Sản phẩm Meyin"
    val price = (parsed?.getOrNull(1) as? Long) ?: 0L
    val thumbUrl = parsed?.getOrNull(2) as? String
    val note = (parsed?.getOrNull(3) as? String).orEmpty()
    val priceText = if (price <= 0L) {
        "Thỏa thuận"
    } else {
        "${NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(price)} đ"
    }

    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        if (thumbUrl != null) {
                            val model: Any = when {
                                thumbUrl.startsWith("http") -> thumbUrl
                                thumbUrl.startsWith("/uploads/") || thumbUrl.startsWith("/media/") ->
                                    ProtectedRemoteImageModel(path = thumbUrl)
                                else -> EncryptedMediaModel(mediaId = thumbUrl)
                            }
                            AsyncImage(
                                model = model,
                                imageLoader = imageLoader,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "Hỏi mua sản phẩm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = priceText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (note.isNotBlank()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
internal fun TextMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onOpenSharedPost: (PostShareCardPayload) -> Unit = {},
    onDownloadFile: (FileAttachmentPayload) -> Unit = {},
) {
    val fileAttachment = remember(message.content) { parseFileAttachmentCard(message.content) }
    val sharedPost = remember(message.content) { parsePostShareCard(message.content) }
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        if (fileAttachment != null) {
            val fileExt = fileAttachment.fileName.substringAfterLast('.', "").lowercase(Locale.US)
            val fileIcon = when (fileExt) {
                "pdf" -> Icons.Default.PictureAsPdf
                "zip", "rar", "7z", "tar", "gz" -> Icons.Default.FolderZip
                "doc", "docx", "txt", "md", "rtf", "xls", "xlsx", "csv", "ppt", "pptx" -> Icons.Default.Description
                else -> Icons.Default.InsertDriveFile
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onDownloadFile(fileAttachment)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = fileIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = fileAttachment.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatFileSizeLabel(fileAttachment.fileSize),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Tải xuống",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else if (sharedPost != null) {
            val previewModelPath = sharedPost.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: sharedPost.imageUrls.firstOrNull { !it.isNullOrBlank() }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onOpenSharedPost(sharedPost)
                    },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!previewModelPath.isNullOrBlank()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(148.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        ) {
                            AsyncImage(
                                model = resolveFeedImageModel(previewModelPath),
                                imageLoader = imageLoader,
                                contentDescription = sharedPost.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (sharedPost.isVideo) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Xem video",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FeedAuthorAvatar(
                                avatarUrl = sharedPost.authorAvatar,
                                displayName = sharedPost.authorName,
                                imageLoader = imageLoader,
                                sizeDp = 22,
                            )
                            Text(
                                text = if (sharedPost.authorUsername.isNotBlank()) {
                                    "${sharedPost.authorName} (@${sharedPost.authorUsername})"
                                } else {
                                    sharedPost.authorName
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (sharedPost.title.isNotBlank()) {
                            Text(
                                text = sharedPost.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (sharedPost.isVideo) {
                                "🎬 Nhấn để xem video"
                            } else {
                                "📝 Nhấn để xem bài viết"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        } else {
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
        }
    }
}

@Composable
internal fun VideoMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    engine: SoulLinkEngine,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
) {
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SoulLinkVideoPlayerCard(
                videoUrl = message.videoUrl,
                thumbnailMediaId = message.videoThumbnailMediaId,
                engine = engine,
                aspectRatio = message.videoAspectRatio,
                durationMs = message.videoDurationMs,
                modifier = Modifier.fillMaxWidth(),
            )
            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ImageGroupMessageBubble(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    onImageClick: (String) -> Unit,
) {
    BubbleFrame(
        message = message,
        reactions = reactions,
        unavailableStoryIds = unavailableStoryIds,
        showSenderName = showSenderName,
        isHighlighted = isHighlighted,
        haptics = haptics,
        palette = palette,
        imageLoader = imageLoader,
        onLongPressReply = onLongPressReply,
        onToggleHeart = onToggleHeart,
        onClickReplyTarget = onClickReplyTarget,
        onOpenReplyStory = onOpenReplyStory,
    ) { contentColor ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            message.imageMediaIds.forEach { mediaId ->
                SharedEncryptedThumbnail(
                    sharedKey = "chat-img-${message.id}-$mediaId",
                    mediaId = mediaId,
                    imageLoader = imageLoader,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    onClick = { onImageClick(mediaId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp),
                )
            }
            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MemoryCardMessageBubble(
    message: MessageUiModel,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    motionState: LiquidGlassMotionState,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onImageClick: (String) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        LiquidGlassCard(
            shape = RoundedCornerShape(22.dp),
            tintColor = palette.heartColor.copy(alpha = 0.16f),
            motionState = motionState,
            pressScaleEnabled = false,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .pointerInput(message.id, message.isLiked) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptics.onHeartReaction(!message.isLiked)
                            onToggleHeart()
                        },
                        onLongPress = {
                            haptics.onLongPress()
                            onLongPressReply()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = palette.heartColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = message.memoryTitle ?: "Kỷ niệm cặp đôi",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (message.memoryDate != null) {
                    Text(
                        text = message.memoryDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val firstImage = message.imageMediaIds.firstOrNull()
                if (firstImage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SharedEncryptedThumbnail(
                        sharedKey = "chat-img-${message.id}-$firstImage",
                        mediaId = firstImage,
                        imageLoader = imageLoader,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onClick = { onImageClick(firstImage) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(6.dp))
                BubbleFooterRow(
                    sentAt = message.sentAt,
                    isEncrypted = message.isEncrypted,
                    isLiked = message.isLiked,
                    reactionEmoji = message.reactionEmoji,
                    textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    heartColor = palette.heartColor,
                    onToggleHeart = {
                        haptics.onHeartReaction(!message.isLiked)
                        onToggleHeart()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedEncryptedThumbnail(
    sharedKey: String,
    mediaId: String,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Gate sharedElement tracking behind viewport visibility per Compose performance guide
    var isVisibleInViewport by remember { mutableStateOf(false) }

    val hasSharedScope = sharedTransitionScope != null && animatedVisibilityScope != null
    val visibilityModifier = if (hasSharedScope) {
        Modifier.onVisibilityChanged(minFractionVisible = 0.001f) { visible ->
            isVisibleInViewport = visible
        }
    } else {
        Modifier
    }
    val sharedModifier = if (isVisibleInViewport && sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = sharedKey),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }

    val imageRequest = rememberFeedCardImageRequest(
        model = resolveFeedImageModel(mediaId),
        heightDp = 172.dp,
        horizontalPaddingDp = 96.dp,
    )
    AsyncImage(
        model = imageRequest,
        imageLoader = imageLoader,
        contentDescription = "Ảnh bảo mật",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .then(visibilityModifier)
            .then(sharedModifier)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    )
}

@Composable
internal fun BubbleFrame(
    message: MessageUiModel,
    reactions: List<MessageReactionRecord> = emptyList(),
    unavailableStoryIds: Set<String> = emptySet(),
    showSenderName: Boolean,
    isHighlighted: Boolean = false,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onLongPressReply: () -> Unit,
    onToggleHeart: () -> Unit,
    onClickReplyTarget: (String) -> Unit = {},
    onOpenReplyStory: (StoryReplyQuoteUiModel) -> Unit = {},
    body: @Composable (contentColor: Color) -> Unit,
) {
    val latestOnReply by rememberUpdatedState(onLongPressReply)
    val latestOnHeart by rememberUpdatedState(onToggleHeart)

    val containerColor = if (message.isMine) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (message.isMine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                containerColor
            },
            contentColor = contentColor,
            border = if (isHighlighted) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 304.dp)
                .pointerInput(message.id, message.isLiked) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptics.onHeartReaction(!message.isLiked)
                            latestOnHeart()
                        },
                        onLongPress = {
                            haptics.onLongPress()
                            latestOnReply()
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                }
                val storyQuote = message.replyToStory
                if (storyQuote != null) {
                    val isStoryUnavailable = storyQuote.storyId.isBlank() ||
                        storyQuote.storyId in unavailableStoryIds ||
                        (storyQuote.expiresAtMs > 0L && System.currentTimeMillis() >= storyQuote.expiresAtMs)
                    val storyHeaderLabel = if (message.isMine) {
                        "Bạn đã trả lời tin"
                    } else {
                        "Đã trả lời tin của bạn"
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = storyHeaderLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor.copy(alpha = 0.78f),
                        )
                        if (isStoryUnavailable) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Tin (Story) này không còn khả dụng",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        } else {
                            val thumbSource = storyQuote.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: storyQuote.mediaUrl
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        haptics.onSegmentTick()
                                        onOpenReplyStory(storyQuote)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .width(56.dp)
                                            .height(84.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    ) {
                                        if (thumbSource.isNotBlank()) {
                                            AsyncImage(
                                                model = ProtectedRemoteImageModel(thumbSource),
                                                imageLoader = imageLoader,
                                                contentDescription = "Story đã trả lời",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        if (storyQuote.isVideo) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = "Video Story",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = storyQuote.caption.ifBlank {
                                            if (storyQuote.isVideo) "Video Story" else "Ảnh Story"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                } else if (message.replyPreview != null) {
                    val replyId = message.replyToId
                    Text(
                        text = "↩ ${message.replyPreview}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.12f))
                            .then(
                                if (!replyId.isNullOrBlank()) {
                                    Modifier.clickable {
                                        haptics.onSegmentTick()
                                        onClickReplyTarget(replyId)
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                body(contentColor)

                Spacer(modifier = Modifier.height(4.dp))
                BubbleFooterRow(
                    sentAt = message.sentAt,
                    isEncrypted = message.isEncrypted,
                    isLiked = message.isLiked,
                    reactionEmoji = message.reactionEmoji,
                    reactions = reactions,
                    textColor = contentColor.copy(alpha = 0.65f),
                    heartColor = palette.heartColor,
                    onToggleHeart = {
                        haptics.onHeartReaction(!message.isLiked)
                        onToggleHeart()
                    },
                )
            }
        }
    }
}

@Composable
internal fun BubbleFooterRow(
    sentAt: String,
    isEncrypted: Boolean,
    isLiked: Boolean,
    reactionEmoji: String? = null,
    reactions: List<MessageReactionRecord> = emptyList(),
    textColor: Color,
    heartColor: Color,
    onToggleHeart: () -> Unit,
) {
    val groupedReactions = remember(reactions) {
        reactions.groupBy { it.emoji }.mapValues { it.value.size }
    }
    val activeReaction = reactionEmoji?.takeIf { it.isNotBlank() }
        ?: if (isLiked) "❤️" else null
    val heartScale by animateFloatAsState(
        targetValue = if (activeReaction != null || groupedReactions.isNotEmpty()) 1.12f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "heart_pop",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = sentAt,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
        )
        if (groupedReactions.isNotEmpty()) {
            Surface(
                onClick = onToggleHeart,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .graphicsLayer {
                            scaleX = heartScale
                            scaleY = heartScale
                        },
                ) {
                    groupedReactions.forEach { (emoji, count) ->
                        Text(
                            text = if (count > 1) "$emoji $count" else emoji,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        } else if (activeReaction != null) {
            Surface(
                onClick = onToggleHeart,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = activeReaction,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .graphicsLayer {
                            scaleX = heartScale
                            scaleY = heartScale
                        },
                )
            }
        } else {
            IconButton(
                onClick = onToggleHeart,
                modifier = Modifier.size(22.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.FavoriteBorder,
                    contentDescription = "Thả cảm xúc",
                    tint = textColor,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReplyPreviewBanner(
    target: MessageUiModel,
    motionState: LiquidGlassMotionState,
    onClearReply: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Reply,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Đang trả lời ${target.senderName}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = sanitizeChatSharePreview(target.content),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClearReply) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Hủy trả lời",
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatMessageComposer(
    draft: String,
    hasPendingMedia: Boolean = false,
    isUploadingVideo: Boolean,
    motionState: LiquidGlassMotionState,
    onDraftChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onPickDocument: () -> Unit = {},
    onOpenCamera: () -> Unit,
    onSendLocation: (() -> Unit)? = null,
    isSendingLocation: Boolean = false,
    onCommitContentUri: ((Uri) -> Unit)? = null,
    onSend: () -> Unit,
) {
    var showAttachMenu by remember { mutableStateOf(false) }
    val canSend = draft.isNotBlank() || hasPendingMedia
    val receiveContentListener = remember(onCommitContentUri) {
        ReceiveContentListener { transferableContent ->
            if (onCommitContentUri == null || !transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null) {
                    onCommitContentUri(uri)
                    true
                } else {
                    false
                }
            }
        }
    }
    val isDarkChat = LocalLiquidGlassDarkTheme.current
    val composerShape = RoundedCornerShape(28.dp)
    val composerBg = if (isDarkChat) IosCardBg else Color.White
    val composerBorder = if (isDarkChat) IosGlassDarkBorder else IosGlassLightBorder
    val actionChipBg = if (isDarkChat) IosSheetBg else Color(0xFFF2F2F7)
    val actionChipTint = if (isDarkChat) Color.White else Color(0xFF111827)

    Surface(
        shape = composerShape,
        color = composerBg,
        border = BorderStroke(0.5.dp, composerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                val attachInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { showAttachMenu = true },
                    enabled = !isUploadingVideo,
                    interactionSource = attachInteraction,
                    shape = CircleShape,
                    color = actionChipBg,
                    contentColor = actionChipTint,
                    modifier = Modifier
                        .size(34.dp)
                        .iosPressEffect(
                            interactionSource = attachInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Đính kèm tệp, video hoặc vị trí",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showAttachMenu,
                    onDismissRequest = { showAttachMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Tệp tin / Tài liệu") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = null,
                                tint = IosBlue,
                            )
                        },
                        onClick = {
                            showAttachMenu = false
                            onPickDocument()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Video Full HD+") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                tint = IosBlue,
                            )
                        },
                        onClick = {
                            showAttachMenu = false
                            onPickVideo()
                        },
                    )
                    if (onSendLocation != null) {
                        DropdownMenuItem(
                            text = { Text("Vị trí hiện tại") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = IosBlue,
                                )
                            },
                            enabled = !isSendingLocation,
                            onClick = {
                                showAttachMenu = false
                                onSendLocation()
                            },
                        )
                    }
                }
            }
            val cameraInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onOpenCamera,
                enabled = !isUploadingVideo,
                interactionSource = cameraInteraction,
                shape = CircleShape,
                color = actionChipBg,
                contentColor = actionChipTint,
                modifier = Modifier
                    .size(34.dp)
                    .iosPressEffect(
                        interactionSource = cameraInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = "Chụp ảnh hoặc quay video trực tiếp",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            val galleryInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onPickPhoto,
                enabled = !isUploadingVideo,
                interactionSource = galleryInteraction,
                shape = CircleShape,
                color = actionChipBg,
                contentColor = actionChipTint,
                modifier = Modifier
                    .size(34.dp)
                    .iosPressEffect(
                        interactionSource = galleryInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "Chọn nhiều ảnh/video (tối đa 10)",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend) onSend()
                    },
                ),
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (onCommitContentUri != null) {
                            Modifier.contentReceiver(receiveContentListener)
                        } else {
                            Modifier
                        },
                    ),
            )
            Spacer(modifier = Modifier.width(2.dp))
            val sendInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSend,
                enabled = canSend,
                interactionSource = sendInteraction,
                modifier = Modifier
                    .size(38.dp)
                    .iosPressEffect(
                        interactionSource = sendInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                        enabled = canSend,
                    )
                    .clip(CircleShape)
                    .background(
                        if (canSend) {
                            IosBlue
                        } else {
                            actionChipBg
                        },
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Gửi tin nhắn",
                    tint = if (canSend) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

internal class SharedVoiceOpusPlayerState(
    context: Context,
) {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var listener: Player.Listener? = null

    var activeMessageId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val speechAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val created = VideoProcessor.createAudioPreviewExoPlayer(appContext).apply {
            setAudioAttributes(speechAttrs, /* handleAudioFocus = */ true)
        }
        val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    created.seekTo(0L)
                    created.pause()
                }
            }
        }
        created.addListener(playerListener)
        player = created
        listener = playerListener
        return created
    }

    fun isMessagePlaying(messageId: String): Boolean =
        activeMessageId == messageId && isPlaying

    fun toggle(messageId: String, audioUrl: String) {
        if (audioUrl.isBlank()) return
        val activePlayer = ensurePlayer()
        if (activeMessageId == messageId) {
            if (activePlayer.isPlaying) {
                activePlayer.pause()
            } else {
                if (activePlayer.playbackState == Player.STATE_ENDED) {
                    activePlayer.seekTo(0L)
                }
                activePlayer.play()
            }
            return
        }
        activeMessageId = messageId
        isPlaying = false
        activePlayer.stop()
        activePlayer.setMediaItem(MediaItem.fromUri(audioUrl))
        activePlayer.prepare()
        activePlayer.play()
    }

    fun release() {
        val currentPlayer = player
        val currentListener = listener
        if (currentPlayer != null) {
            if (currentListener != null) {
                currentPlayer.removeListener(currentListener)
            }
            currentPlayer.stop()
            currentPlayer.release()
        }
        player = null
        listener = null
        activeMessageId = null
        isPlaying = false
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VoiceOpusMessageBubble(
    message: MessageUiModel,
    isPlaying: Boolean,
    onTogglePlay: (String) -> Unit,
    showSenderName: Boolean,
    palette: CouplePalette,
    haptics: SoulLinkHaptics,
    onLongPressReply: () -> Unit,
) {
    val parsedMeta = remember(message.content) {
        runCatching { org.json.JSONObject(message.content) }.getOrNull()
    }
    val audioUrl = remember(parsedMeta, message.content) {
        parsedMeta?.optString("audio_url", "")?.trim().orEmpty()
    }
    val durationMs = remember(parsedMeta) {
        parsedMeta?.optLong("duration_ms", 0L)?.coerceAtLeast(0L) ?: 0L
    }

    val bubbleBg = if (message.isMine) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val bubbleFg = if (message.isMine) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val durationLabel = "%d:%02d".format(totalSec / 60L, totalSec % 60L)

    Column(
        horizontalAlignment = if (message.isMine) Alignment.End else Alignment.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (showSenderName && !message.isMine && message.senderName.isNotBlank()) {
            Text(
                text = message.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
        }
        Surface(
            color = bubbleBg,
            contentColor = bubbleFg,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(min = 160.dp, max = 250.dp)
                .combinedClickable(
                    onClick = {
                        haptics.onSegmentTick()
                        onTogglePlay(audioUrl)
                    },
                    onLongClick = {
                        haptics.onLongPress()
                        onLongPressReply()
                    },
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Tạm dừng ghi âm" else "Phát ghi âm",
                    tint = bubbleFg,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tin nhắn thoại (Opus)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = bubbleFg,
                        maxLines = 1,
                    )
                    Text(
                        text = "$durationLabel · ${message.sentAt}",
                        style = MaterialTheme.typography.labelSmall,
                        color = bubbleFg.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SystemSecurityAlertCard(
    alert: SystemNotificationUiModel,
    isDark: Boolean,
) {
    val categoryUpper = alert.category.trim().uppercase()
    val (accentColor, icon) = when (categoryUpper) {
        "LOGIN_NEW_DEVICE" -> Color(0xFF38BDF8) to Icons.Default.Shield
        "SESSION_KICKED" -> Color(0xFFF59E0B) to Icons.Default.Warning
        "SUSPICIOUS_ACTIVITY" -> Color(0xFFEF4444) to Icons.Default.Warning
        "SECURITY_CHANGE" -> Color(0xFF10B981) to Icons.Default.Shield
        else -> Color(0xFF7C6BFF) to Icons.Default.Shield
    }
    val cardBg = if (isDark) Color(0xFF0E0E12) else Color(0xFFF5F5F7)
    val cardBorder = if (isDark) Color(0xFF1F1F27) else Color(0xFFE2E2E8)
    val titleColor = if (isDark) Color.White else Color.Black
    val bodyColor = if (isDark) Color(0xFFD1D5DB) else Color(0xFF374151)
    val timeText = remember(alert.createdAt) {
        runCatching {
            java.time.OffsetDateTime.parse(alert.createdAt)
                .atZoneSameInstant(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
        }.getOrDefault("")
    }

    Surface(
        color = cardBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.5.dp, cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (timeText.isNotBlank()) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                            ),
                            color = Color(0xFF8E8E93),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (!alert.isRead) {
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }
                }
                Text(
                    text = alert.body,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                    ),
                    color = bodyColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

