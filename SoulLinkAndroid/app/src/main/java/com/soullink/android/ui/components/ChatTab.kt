@file:OptIn(ExperimentalMaterial3Api::class)

package com.soullink.android.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import com.soullink.android.ui.preferences.SoulLinkPreferences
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
import androidx.compose.runtime.mutableLongStateOf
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
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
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

internal val MESSENGER_QUICK_REACTIONS = listOf("❤️", "😆", "😮", "😢", "😡", "👍")
internal val ONLINE_GREEN = Color(0xFF22C55E)
internal const val FILE_ATTACHMENT_MARKER = "[[SOULLINK_FILE]]"
internal const val MAX_CHAT_FILE_BYTES = 50L * 1024L * 1024L

@Composable
fun MessagesScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    currentUserId: String,
    messages: ImmutableList<MessageUiModel>,
    replyingTo: MessageUiModel?,
    scaffoldInnerPadding: PaddingValues,
    activeConversation: ActiveConversationTarget? = null,
    availablePartners: ImmutableList<ChatPartnerUiModel> = persistentListOf(),
    chatGroups: ImmutableList<GroupSummaryUiModel> = persistentListOf(),
    archivedConversations: ImmutableList<ArchivedConversationUiModel> = persistentListOf(),
    showMessageArchive: Boolean = false,
    scrollToMessageId: String? = null,
    wsConnected: Boolean = false,
    typingSubtitle: String? = null,
    isLoadingMessages: Boolean = false,
    isUploadingVideo: Boolean = false,
    videoUploadStatus: String? = null,
    diagnosticError: AppDiagnosticError? = null,
    onSelectPartner: (ChatPartnerUiModel) -> Unit = {},
    onSelectGroup: (GroupSummaryUiModel) -> Unit = {},
    onClearActiveConversation: () -> Unit = {},
    onOpenMessageArchive: () -> Unit = {},
    onCloseMessageArchive: () -> Unit = {},
    onArchiveDirectConversation: (ChatPartnerUiModel) -> Unit = {},
    onArchiveGroupConversation: (GroupSummaryUiModel) -> Unit = {},
    onUnarchiveConversation: (ArchivedConversationUiModel) -> Unit = {},
    onOpenArchivedConversation: (conversationType: String, targetId: String, scrollToMsgId: String?) -> Unit = { _, _, _ -> },
    onConsumeScrollToMessage: () -> Unit = {},
    onCreateGroupChat: suspend (name: String, memberIds: List<String>) -> Result<GroupSummaryUiModel> = { _, _ ->
        Result.failure(IllegalStateException("Chưa cấu hình tạo nhóm"))
    },
    onGroupUpdated: (GroupSummaryUiModel) -> Unit = {},
    onFindFriendsClick: () -> Unit = {},
    onPairCoupleClick: () -> Unit = {},
    onSelectReply: (MessageUiModel) -> Unit,
    onClearReply: () -> Unit,
    onToggleHeart: (String) -> Unit,
    onSetMessageReaction: (messageId: String, emoji: String?) -> Unit = { _, _ -> },
    onDeleteMessageLocally: (String) -> Unit = {},
    onRecallMessage: (String) -> Unit = {},
    onSendMessage: (String) -> Unit,
    onSendFilteredPhoto: (Uri, SoulLinkFilterPreset) -> Unit,
    onSendFilteredVideo: (Uri, SoulLinkFilterPreset) -> Unit,
    onSendEditedPhoto: (MediaEditorResult.Photo) -> Unit = { res ->
        onSendFilteredPhoto(res.exportedUri, SoulLinkFilterPreset.ORIGINAL)
    },
    onSendEditedVideo: (MediaEditorResult.Video) -> Unit = { res ->
        onSendFilteredVideo(res.exportedUri, SoulLinkFilterPreset.ORIGINAL)
    },
    onTypingChanged: (Boolean) -> Unit = {},
    onOpenPinLock: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
    onClearConversation: suspend (target: ActiveConversationTarget, scope: String) -> Result<Unit> = { _, _ ->
        Result.success(Unit)
    },
    onBackFromMessages: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val chatImageLoader = LocalChatImageLoader.current
    val callPermissionRequester = rememberCallPermissionRequester()

    val validActiveTarget = remember(activeConversation, currentUserId) {
        when (activeConversation) {
            is ActiveConversationTarget.Direct -> {
                if (activeConversation.partner.userId.isNotBlank() &&
                    !activeConversation.partner.userId.equals(currentUserId, ignoreCase = true)
                ) {
                    activeConversation
                } else {
                    null
                }
            }
            is ActiveConversationTarget.Group -> activeConversation
            null -> null
        }
    }

    fun startDirectCall(partner: ChatPartnerUiModel, isVideoCall: Boolean) {
        val triggerMode = if (isVideoCall) CallTriggerMode.VIDEO_CALL else CallTriggerMode.VOICE_CALL
        callPermissionRequester.ensurePermissions(triggerMode) { snapshot ->
            if (snapshot.canStartCall(triggerMode)) {
                val callId = java.util.UUID.randomUUID().toString()
                WebRtcCallManager.startOutgoingCall(
                    context = context,
                    callId = callId,
                    peerId = partner.userId,
                    peerName = partner.displayName,
                    peerAvatar = partner.avatarUrl,
                    isVideoCall = isVideoCall,
                )
                CallForegroundService.startCallService(
                    context = context,
                    callId = callId,
                    peerId = partner.userId,
                    peerName = partner.displayName,
                    peerAvatar = partner.avatarUrl,
                    isVideoCall = isVideoCall,
                    isIncoming = false,
                    status = CallSessionStatus.CONNECTING,
                )
                context.startActivity(
                    CallActivity.createIntent(
                        context = context,
                        callId = callId,
                        peerId = partner.userId,
                        peerName = partner.displayName,
                        peerAvatar = partner.avatarUrl,
                        isVideoCall = isVideoCall,
                        isIncoming = false,
                    ),
                )
            }
        }
    }

    if (validActiveTarget == null && showMessageArchive) {
        val coreDiagnosticMap by stateViewModel.diagnosticErrors.collectAsState()
        ArchivedMessagesScreen(
            engine = engine,
            imageLoader = imageLoader,
            archivedConversations = archivedConversations,
            scaffoldInnerPadding = scaffoldInnerPadding,
            diagnosticError = stateViewModel.resolveArchiveDiagnosticError(coreDiagnosticMap),
            onBack = onCloseMessageArchive,
            onOpenConversation = onOpenArchivedConversation,
            onUnarchiveConversation = onUnarchiveConversation,
        )
        return
    }

    // Khôi phục đúng bản nháp & vị trí cuộn của từng phòng chat qua SavedStateHandle
    val convKey = stateViewModel.conversationKey(validActiveTarget)
    val initialChatScroll = remember(convKey) { stateViewModel.getChatScroll(convKey) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialChatScroll.first,
        initialFirstVisibleItemScrollOffset = initialChatScroll.second,
    )
    LaunchedEffect(listState, convKey) {
        if (convKey.isNotBlank()) {
            var hadScrolled = false
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { isScrolling ->
                    if (isScrolling) {
                        hadScrolled = true
                    } else if (hadScrolled) {
                        stateViewModel.setChatScroll(
                            convKey,
                            listState.firstVisibleItemIndex,
                            listState.firstVisibleItemScrollOffset,
                        )
                    }
                }
        }
    }

    val pickerListState = rememberLazyListState(
        initialFirstVisibleItemIndex = stateViewModel.pickerScrollIndex,
        initialFirstVisibleItemScrollOffset = stateViewModel.pickerScrollOffset,
    )
    LaunchedEffect(pickerListState) {
        var hadScrolled = false
        snapshotFlow { pickerListState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { isScrolling ->
                if (isScrolling) {
                    hadScrolled = true
                } else if (hadScrolled) {
                    stateViewModel.updatePickerScroll(
                        pickerListState.firstVisibleItemIndex,
                        pickerListState.firstVisibleItemScrollOffset,
                    )
                }
            }
    }

    var draft by remember(convKey) { mutableStateOf(stateViewModel.getChatDraft(convKey)) }
    var selectedFilter by rememberSaveable { mutableStateOf(ConversationFilter.ALL) }
    var previewTarget by remember { mutableStateOf<PreviewMediaTarget?>(null) }
    var viewingSharedPost by remember { mutableStateOf<PostShareCardPayload?>(null) }
    var viewingReplyStory by remember { mutableStateOf<StoryItemUiModel?>(null) }
    var unavailableStoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingFilterDraft by rememberSaveable(stateSaver = MediaFilterDraftSaver) {
        mutableStateOf<MediaFilterDraft?>(null)
    }
    var showInAppCamera by rememberSaveable { mutableStateOf(false) }
    var showCreateGroupChatDialog by rememberSaveable { mutableStateOf(false) }
    var showSearchUsersDialog by rememberSaveable { mutableStateOf(false) }
    var showGroupMembersDialog by rememberSaveable { mutableStateOf(false) }
    var showActiveChatMenu by remember { mutableStateOf(false) }
    var showChatBgDialog by remember { mutableStateOf(false) }
    val chatBgPrefs = remember(context) {
        context.getSharedPreferences("meyin_chat_backgrounds", Context.MODE_PRIVATE)
    }
    var chatBgTheme by remember { mutableStateOf("SYSTEM") }
    var chatBgImageUri by remember { mutableStateOf<String?>(null) }
    var chatBgNotice by remember { mutableStateOf<String?>(null) }
    val chatBgKey = when (val t = validActiveTarget) {
        is ActiveConversationTarget.Direct -> "direct_${t.partner.userId}"
        is ActiveConversationTarget.Group -> "group_${t.group.id}"
        null -> ""
    }
    val canonicalConvId = remember(validActiveTarget, currentUserId) {
        when (val t = validActiveTarget) {
            is ActiveConversationTarget.Direct -> {
                val a = currentUserId.trim().lowercase()
                val b = t.partner.userId.trim().lowercase()
                if (a.isNotEmpty() && b.isNotEmpty()) {
                    if (a <= b) "direct:${a}_${b}" else "direct:${b}_${a}"
                } else {
                    ""
                }
            }
            is ActiveConversationTarget.Group -> {
                val gid = t.group.id.trim().lowercase()
                if (gid.isNotEmpty()) "group:$gid" else ""
            }
            null -> ""
        }
    }
    val apiBaseUrl = remember(context) { SoulLinkPreferences.getCustomServerUrl(context).trimEnd('/') }
    val screenScope = rememberCoroutineScope()

    fun resolveChatBgImageModel(rawUrlOrUri: String?): Any? {
        val clean = rawUrlOrUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            clean.startsWith("/uploads/") || clean.startsWith("/media/") ->
                ProtectedRemoteImageModel("$apiBaseUrl$clean")
            clean.startsWith("http://") || clean.startsWith("https://") ->
                if (clean.contains("/uploads/backgrounds/") || clean.contains("/media/backgrounds/")) {
                    ProtectedRemoteImageModel(clean)
                } else {
                    clean
                }
            else -> clean
        }
    }

    LaunchedEffect(chatBgKey, canonicalConvId, engine) {
        if (chatBgKey.isNotEmpty()) {
            // Instant local cache display while fetching server truth
            chatBgTheme = chatBgPrefs.getString("theme_$chatBgKey", "SYSTEM") ?: "SYSTEM"
            chatBgImageUri = chatBgPrefs.getString("img_$chatBgKey", null)
            chatBgNotice = chatBgPrefs.getString("notice_$chatBgKey", null)
        }
        if (canonicalConvId.isNotEmpty()) {
            val remote = withContext(Dispatchers.IO) {
                runCatching {
                    val respText = engine.sendSignedApiRequest(
                        "GET",
                        "/api/v1/conversations/$canonicalConvId/background",
                        null,
                    )
                    JSONObject(respText).optJSONObject("data")
                }.getOrNull()
            }
            if (remote != null) {
                val rTheme = remote.optString("theme_type", "SYSTEM").ifBlank { "SYSTEM" }
                val rImg = remote.optString("image_url").takeIf { it.isNotBlank() && it != "null" }
                val rNotice = remote.optString("notice_text").takeIf { it.isNotBlank() && it != "null" }
                chatBgTheme = rTheme
                chatBgImageUri = rImg
                chatBgNotice = rNotice
                chatBgPrefs.edit().apply {
                    putString("theme_$chatBgKey", rTheme)
                    if (rImg != null) putString("img_$chatBgKey", rImg) else remove("img_$chatBgKey")
                    if (rNotice != null) putString("notice_$chatBgKey", rNotice) else remove("notice_$chatBgKey")
                }.apply()
            }
        }
    }
    val chatBgImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null && chatBgKey.isNotEmpty() && canonicalConvId.isNotEmpty()) {
            screenScope.launch {
                val compressedBytes = withContext(Dispatchers.IO) {
                    runCatching {
                        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: return@runCatching null
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                        var sample = 1
                        val maxDim = 1080
                        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) {
                            sample *= 2
                        }
                        val decoded = BitmapFactory.decodeByteArray(
                            rawBytes,
                            0,
                            rawBytes.size,
                            BitmapFactory.Options().apply { inSampleSize = sample },
                        ) ?: return@runCatching null
                        val scale = minOf(1f, maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat())
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                decoded,
                                (decoded.width * scale).toInt().coerceAtLeast(1),
                                (decoded.height * scale).toInt().coerceAtLeast(1),
                                true,
                            ).also { if (it !== decoded) decoded.recycle() }
                        } else {
                            decoded
                        }
                        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION")
                            Bitmap.CompressFormat.WEBP
                        }
                        val out = ByteArrayOutputStream()
                        var quality = 82
                        scaled.compress(format, quality, out)
                        while (out.size() > 350 * 1024 && quality > 45) {
                            out.reset()
                            quality -= 10
                            scaled.compress(format, quality, out)
                        }
                        scaled.recycle()
                        out.toByteArray()
                    }.getOrNull()
                }
                if (compressedBytes == null || compressedBytes.isEmpty()) {
                    return@launch
                }
                val remote = withContext(Dispatchers.IO) {
                    runCatching {
                        val b64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
                        val body = JSONObject()
                            .put("image_base64", b64)
                            .put("content_type", "image/webp")
                            .toString()
                        val respText = engine.sendSignedApiRequest(
                            "POST",
                            "/api/v1/conversations/$canonicalConvId/background/upload-json",
                            body,
                        )
                        JSONObject(respText).optJSONObject("data")
                    }.getOrNull()
                }
                if (remote != null) {
                    val rImg = remote.optString("image_url").takeIf { it.isNotBlank() && it != "null" }
                    val rNotice = remote.optString("notice_text")
                        .takeIf { it.isNotBlank() && it != "null" }
                        ?: "Bạn đã thay đổi hình nền cuộc trò chuyện"
                    chatBgTheme = "IMAGE"
                    chatBgImageUri = rImg
                    chatBgNotice = rNotice
                    chatBgPrefs.edit().apply {
                        putString("theme_$chatBgKey", "IMAGE")
                        if (rImg != null) putString("img_$chatBgKey", rImg) else remove("img_$chatBgKey")
                        putString("notice_$chatBgKey", rNotice)
                    }.apply()
                }
            }
        }
    }
    var conversationPendingClear by remember { mutableStateOf<ActiveConversationTarget?>(null) }
    var reportDirectTarget by remember { mutableStateOf<ActiveConversationTarget.Direct?>(null) }
    var reportSuccessNotice by remember { mutableStateOf<String?>(null) }
    var isClearingConversation by remember { mutableStateOf(false) }
    var clearConversationError by remember { mutableStateOf<String?>(null) }
    var selectedActionMessage by remember { mutableStateOf<MessageUiModel?>(null) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    var highlightJob by remember { mutableStateOf<Job?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun scrollToAndHighlightMessage(targetId: String?) {
        val cleanId = targetId?.takeIf { it.isNotBlank() } ?: return
        val idx = messages.indexOfFirst { it.id == cleanId }
        if (idx < 0) return
        highlightJob?.cancel()
        highlightJob = screenScope.launch {
            listState.animateScrollToItem(idx)
            highlightedMessageId = cleanId
            delay(1500L)
            if (highlightedMessageId == cleanId) {
                highlightedMessageId = null
            }
        }
    }

    var hasMissingChatKey by remember { mutableStateOf(false) }
    var showUnlockChatKeyDialog by rememberSaveable { mutableStateOf(false) }
    var unlockKeyPassphrase by rememberSaveable { mutableStateOf("") }
    var unlockKeyError by remember { mutableStateOf<String?>(null) }
    var isUnlockingChatKey by remember { mutableStateOf(false) }

    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            val cloudStatus = withContext(Dispatchers.IO) {
                runCatching { engine.fetchCloudStatus() }.getOrNull()
            }
            val hasLocal = com.soullink.android.security.ChatBackupKeyManager.hasLocalKey(
                context = context,
                userId = currentUserId,
            )
            hasMissingChatKey = (cloudStatus?.hasChatKey == true) && !hasLocal
        }
    }

    val nonSelfPartners = remember(availablePartners, currentUserId) {
        availablePartners.filter {
            it.userId.isNotBlank() && !it.userId.equals(currentUserId, ignoreCase = true)
        }
    }

    val archivedDirectIds = remember(archivedConversations) {
        archivedConversations
            .filter { it.isDirect }
            .map { it.targetId.lowercase() }
            .toSet()
    }
    val archivedGroupIds = remember(archivedConversations) {
        archivedConversations
            .filterNot { it.isDirect }
            .map { it.targetId.lowercase() }
            .toSet()
    }
    val visiblePartners = remember(nonSelfPartners, archivedDirectIds) {
        nonSelfPartners.filterNot { it.userId.lowercase() in archivedDirectIds }
    }
    val visibleGroups = remember(chatGroups, archivedGroupIds) {
        chatGroups.filterNot { it.id.lowercase() in archivedGroupIds }
    }

    var activeNotificationFolder by remember { mutableStateOf<InboxNotificationFolder?>(null) }

    BackHandler(enabled = activeNotificationFolder != null && validActiveTarget == null && previewTarget == null) {
        activeNotificationFolder = null
    }

    BackHandler(enabled = validActiveTarget != null && previewTarget == null) {
        onClearActiveConversation()
    }

    BackHandler(
        enabled = validActiveTarget == null &&
            activeNotificationFolder == null &&
            !showMessageArchive &&
            previewTarget == null &&
            onBackFromMessages != null,
    ) {
        onBackFromMessages?.invoke()
    }

    var isSendingLocation by remember { mutableStateOf(false) }

    fun dispatchCurrentLocationToPartner(partnerId: String) {
        if (isSendingLocation) return
        screenScope.launch {
            isSendingLocation = true
            try {
                val coords = withContext(Dispatchers.IO) {
                    LocationTracker.resolveCurrentCoordinates(context)
                }
                if (coords != null) {
                    haptics.onPinUnlockSuccess()
                    stateViewModel.sendDirectLocationMessage(
                        partnerId = partnerId,
                        latitude = coords.latitude,
                        longitude = coords.longitude,
                        address = coords.areaName,
                    )
                } else {
                    haptics.onPinUnlockError()
                    snackbarHostState.showSnackbar("Không thể lấy vị trí GPS hiện tại. Vui lòng bật định vị và thử lại.")
                }
            } finally {
                isSendingLocation = false
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it } || LocationTracker.hasAnyLocationPermission(context)
        val partnerId = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner?.userId
        if (granted && !partnerId.isNullOrBlank()) {
            dispatchCurrentLocationToPartner(partnerId)
        } else if (!granted) {
            screenScope.launch {
                snackbarHostState.showSnackbar("Cần cấp quyền vị trí để gửi tọa độ hẹn gặp.")
            }
        }
    }

    var pendingMediaUris by remember(convKey) { mutableStateOf<List<Uri>>(emptyList()) }
    var isUploadingFile by remember { mutableStateOf(false) }
    val syncedReactions = remember(convKey) { mutableStateMapOf<String, List<MessageReactionRecord>>() }

    LaunchedEffect(validActiveTarget) {
        val active = validActiveTarget ?: return@LaunchedEffect
        val (convType, targetId) = when (active) {
            is ActiveConversationTarget.Direct -> "DIRECT" to active.partner.userId
            is ActiveConversationTarget.Group -> "GROUP" to active.group.id
        }
        while (true) {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { engine.fetchConversationReactions(convType, targetId) }.getOrNull()
            }
            if (fetched != null) {
                val activeIds = fetched.map { it.messageId }.toSet()
                val toRemove = syncedReactions.keys.filter { it !in activeIds }
                toRemove.forEach { syncedReactions.remove(it) }
                fetched.forEach { update ->
                    syncedReactions[update.messageId] = update.reactions
                }
            }
            delay(2000L)
        }
    }

    fun dispatchReaction(messageId: String, emoji: String?) {
        onSetMessageReaction(messageId, emoji)
        val currentList = syncedReactions[messageId].orEmpty().toMutableList()
        currentList.removeAll { it.userId.equals(currentUserId, ignoreCase = true) }
        if (!emoji.isNullOrBlank()) {
            currentList.add(
                MessageReactionRecord(
                    userId = currentUserId,
                    emoji = emoji,
                    createdAt = null,
                )
            )
        }
        if (currentList.isEmpty()) {
            syncedReactions.remove(messageId)
        } else {
            syncedReactions[messageId] = currentList
        }
        if (!messageId.startsWith("local-")) {
            screenScope.launch {
                val serverList = withContext(Dispatchers.IO) {
                    runCatching { engine.sendMessageReaction(messageId, emoji) }.getOrNull()
                }
                if (serverList != null) {
                    if (serverList.isEmpty()) {
                        syncedReactions.remove(messageId)
                    } else {
                        syncedReactions[messageId] = serverList
                    }
                }
            }
        }
    }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            haptics.onSegmentTick()
            pendingMediaUris = (pendingMediaUris + uris).distinct().take(10)
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            screenScope.launch {
                isUploadingFile = true
                var tempFile: java.io.File? = null
                try {
                    val (fileName, mimeType, copiedFile) = withContext(Dispatchers.IO) {
                        copyPickedFileToTempFile(context, uri)
                    }
                    tempFile = copiedFile
                    val targetPeerId = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner?.userId
                    val uploaded = withContext(Dispatchers.IO) {
                        engine.uploadChatFileFromPath(targetPeerId, fileName, mimeType, copiedFile.absolutePath)
                    }
                    val payloadJson = JSONObject().apply {
                        put("type", "file")
                        put("file_url", uploaded.fileUrl)
                        put("file_name", uploaded.fileName)
                        put("file_size", uploaded.fileSize)
                        put("mime_type", uploaded.mimeType)
                    }.toString()
                    onSendMessage("$FILE_ATTACHMENT_MARKER$payloadJson")
                    haptics.onPinUnlockSuccess()
                } catch (err: Throwable) {
                    haptics.onPinUnlockError()
                    snackbarHostState.showSnackbar(
                        err.message ?: "Không thể tải tệp tin lên máy chủ"
                    )
                } finally {
                    tempFile?.let { file -> runCatching { file.delete() } }
                    isUploadingFile = false
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingFilterDraft = MediaFilterDraft.Video(uri)
        }
    }

    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val latestImeBottomPx by rememberUpdatedState(imeBottomPx)
    val latestMessagesSize by rememberUpdatedState(messages.size)
    val latestScrollToMessageId by rememberUpdatedState(scrollToMessageId)
    var prevTopMessageId by remember(validActiveTarget) { mutableStateOf(messages.firstOrNull()?.id) }

    // Cuộn xuống tin nhắn mới nhất (index 0 trong reverseLayout) khi có tin nhắn mới gửi/nhận
    LaunchedEffect(validActiveTarget, messages.firstOrNull()?.id, messages.size) {
        val newestMsg = messages.firstOrNull() ?: return@LaunchedEffect
        val isNewTop = newestMsg.id != prevTopMessageId
        prevTopMessageId = newestMsg.id
        if (scrollToMessageId.isNullOrBlank() && isNewTop) {
            if (newestMsg.isMine || listState.firstVisibleItemIndex <= 2) {
                listState.animateScrollToItem(0)
            }
        }
    }

    // Tự động cuộn xuống tin nhắn mới nhất sau khi bàn phím mở hoàn tất
    LaunchedEffect(validActiveTarget, listState) {
        if (validActiveTarget == null) return@LaunchedEffect
        var wasImeOpen = latestImeBottomPx > 0
        snapshotFlow { latestImeBottomPx }
            .collectLatest { currentPx ->
                val isOpenNow = currentPx > 0
                if (isOpenNow && !wasImeOpen) {
                    delay(120L)
                    if (latestScrollToMessageId.isNullOrBlank() && latestMessagesSize > 0) {
                        listState.animateScrollToItem(0)
                    }
                    wasImeOpen = true
                } else if (!isOpenNow) {
                    wasImeOpen = false
                }
            }
    }

    // Tự động cuộn xuống cuối khung chat khi đối phương bắt đầu gõ ("Đang nhắn...")
    LaunchedEffect(validActiveTarget, typingSubtitle) {
        if (validActiveTarget != null && !typingSubtitle.isNullOrBlank() && messages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    // Nhảy thẳng tới vị trí tin nhắn tìm được từ Kho lưu trữ
    LaunchedEffect(messages, scrollToMessageId, validActiveTarget) {
        val targetId = scrollToMessageId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (validActiveTarget == null || messages.isEmpty()) return@LaunchedEffect
        val idx = messages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
            highlightedMessageId = targetId
            onConsumeScrollToMessage()
            delay(1500L)
            if (highlightedMessageId == targetId) {
                highlightedMessageId = null
            }
        }
    }

    // Bỏ SharedTransitionLayout bọc toàn bộ MessagesScreen khi previewTarget == null
    // để tránh Lookahead pass nặng khi cuộn danh sách hội thoại và khung chat.
    Box(modifier = Modifier.fillMaxSize()) {
        run {
            val scope = rememberCoroutineScope()
            val chatBackdropState = rememberLiquidGlassBackdropState()
            val chatMotionState = rememberLiquidGlassMotionState()
            val chatScrollConnection = rememberLiquidGlassScrollConnection(chatMotionState, scope)
            val bottomNavInset = WindowInsets(bottom = scaffoldInnerPadding.calculateBottomPadding())
            val composerBottomInsets = WindowInsets.ime.union(bottomNavInset)
            // TopBar có chiều cao cố định (statusBarsPadding + 12.dp + 56.dp + 12.dp + 8.dp gap = +88.dp)
            val listTopPadding = scaffoldInnerPadding.calculateTopPadding() + 88.dp
            val chatRoomListPadding = remember(density, listTopPadding) {
                DynamicChatPaddingValues(
                    density = density,
                    start = 12.dp,
                    end = 12.dp,
                    top = listTopPadding,
                )
            }
            val chatRoomStatePadding = remember(density, listTopPadding) {
                DynamicChatPaddingValues(
                    density = density,
                    start = 0.dp,
                    end = 0.dp,
                    top = listTopPadding,
                )
            }
            val isDarkChatTheme = LocalLiquidGlassDarkTheme.current
            val baseBgColor = if (isDarkChatTheme) Color(0xFF000000) else Color(0xFFF8F9FA)
            val effectiveBgColor = if (validActiveTarget != null) {
                when (chatBgTheme) {
                    "LOVE" -> if (isDarkChatTheme) Color(0xFF2A1019) else Color(0xFFFCE4EC)
                    "SKY" -> if (isDarkChatTheme) Color(0xFF0D1F2D) else Color(0xFFE3F2FD)
                    "BLACK" -> Color(0xFF000000)
                    else -> baseBgColor
                }
            } else {
                baseBgColor
            }
            var lastSendElapsedMs by remember(convKey) { mutableLongStateOf(0L) }

            ChatRoomOverlayLayout(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Horizontal)),
                onBottomOverlayMeasured = { bottomPx ->
                    if (chatRoomListPadding.measuredBottomPx != bottomPx) {
                        chatRoomListPadding.measuredBottomPx = bottomPx
                    }
                    if (chatRoomStatePadding.measuredBottomPx != bottomPx) {
                        chatRoomStatePadding.measuredBottomPx = bottomPx
                    }
                },
                content = {
                // Messages or Unified Conversation List scroll underneath the floating Liquid TopAppBar
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlassBackdropSource(chatBackdropState)
                        .background(effectiveBgColor),
                ) {
                    if (validActiveTarget != null && chatBgTheme == "IMAGE" && !chatBgImageUri.isNullOrBlank()) {
                        AsyncImage(
                            model = resolveChatBgImageModel(chatBgImageUri),
                            imageLoader = imageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    if (isDarkChatTheme) {
                                        Color.Black.copy(alpha = 0.35f)
                                    } else {
                                        Color.White.copy(alpha = 0.25f)
                                    },
                                ),
                        )
                    }
                    val selectedNotificationFolder = activeNotificationFolder
                    when {
                        validActiveTarget == null && selectedNotificationFolder != null -> {
                            InboxNotificationsFolderScreen(
                                folder = selectedNotificationFolder,
                                stateViewModel = stateViewModel,
                                engine = engine,
                                imageLoader = imageLoader,
                                contentPadding = PaddingValues(
                                    top = listTopPadding,
                                    bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                                ),
                                onBack = { activeNotificationFolder = null },
                                onOpenUserProfile = onOpenUserProfile,
                            )
                        }
                        validActiveTarget == null -> {
                            LaunchedEffect(Unit) {
                                stateViewModel.refreshFriendsMoods()
                            }
                            UnifiedConversationPickerList(
                                partners = visiblePartners,
                                chatGroups = visibleGroups,
                                notifications = stateViewModel.notifications,
                                systemNotifications = stateViewModel.systemNotifications,
                                unreadSystemNotificationsCount = stateViewModel.unreadSystemNotificationsCount,
                                activeLiveRooms = stateViewModel.activeLiveRooms,
                                onOpenLiveRoom = { room -> stateViewModel.openLiveRoom(room) },
                                friendsMoods = stateViewModel.friendsMoods,
                                myCurrentMood = stateViewModel.coupleState.currentMood,
                                myDisplayName = stateViewModel.profile.displayName.ifBlank { stateViewModel.profile.username.ifBlank { "Bạn" } },
                                myAvatarUrl = stateViewModel.profile.avatarUrl,
                                onUpdateMyMood = { emoji, statusText ->
                                    scope.launch {
                                        stateViewModel.updateMyMoodStatus(emoji, statusText)
                                    }
                                },
                                archivedCount = archivedConversations.size,
                                selectedFilter = selectedFilter,
                                listState = pickerListState,
                                palette = palette,
                                haptics = haptics,
                                imageLoader = imageLoader,
                                motionState = chatMotionState,
                                contentPadding = PaddingValues(
                                    top = listTopPadding,
                                    bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                                ),
                                onOpenNotificationFolder = { folder ->
                                    haptics.onSegmentTick()
                                    activeNotificationFolder = folder
                                },
                                onOpenMessageArchive = {
                                    haptics.onSegmentTick()
                                    onOpenMessageArchive()
                                },
                                onSelectFilter = { filter ->
                                    haptics.onSegmentTick()
                                    selectedFilter = filter
                                },
                                onSelectPartner = { chosen ->
                                    haptics.onSegmentTick()
                                    onSelectPartner(chosen)
                                },
                                onSelectGroup = { chosen ->
                                    haptics.onSegmentTick()
                                    onSelectGroup(chosen)
                                },
                                onArchivePartner = { partner ->
                                    onArchiveDirectConversation(partner)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Đã lưu trữ cuộc trò chuyện với ${partner.displayName}",
                                            actionLabel = "Hoàn tác",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            onUnarchiveConversation(
                                                ArchivedConversationUiModel(
                                                    conversationType = "DIRECT",
                                                    targetId = partner.userId,
                                                    title = partner.displayName,
                                                    subtitle = "@${partner.username}",
                                                    avatarUrl = partner.avatarUrl,
                                                    lastMessagePreview = null,
                                                    archivedAt = "",
                                                )
                                            )
                                        }
                                    }
                                },
                                onArchiveGroup = { group ->
                                    onArchiveGroupConversation(group)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Đã lưu trữ nhóm \"${group.name}\"",
                                            actionLabel = "Hoàn tác",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            onUnarchiveConversation(
                                                ArchivedConversationUiModel(
                                                    conversationType = "GROUP",
                                                    targetId = group.id,
                                                    title = group.name,
                                                    subtitle = "Nhóm Chat",
                                                    avatarUrl = group.avatarUrl,
                                                    lastMessagePreview = group.lastMessagePreview,
                                                    archivedAt = "",
                                                )
                                            )
                                        }
                                    }
                                },
                                onOpenUserProfile = onOpenUserProfile,
                                onRequestClearConversation = { target ->
                                    clearConversationError = null
                                    conversationPendingClear = target
                                },
                                onCreateGroupClick = {
                                    haptics.onSegmentTick()
                                    showCreateGroupChatDialog = true
                                },
                                onFindFriendsClick = {
                                    haptics.onSegmentTick()
                                    onFindFriendsClick()
                                },
                                onPairCoupleClick = {
                                    haptics.onSegmentTick()
                                    onPairCoupleClick()
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .liquidGlassScrollMotion(chatScrollConnection),
                            )
                        }
                        isLoadingMessages && messages.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .padding(chatRoomStatePadding),
                                contentAlignment = Alignment.Center,
                            ) {
                                MeyinLoadingIndicator()
                            }
                        }
                        messages.isEmpty() -> {
                            ChatRoomReadyEmptyState(
                                activeTarget = validActiveTarget,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .padding(chatRoomStatePadding),
                            )
                        }
                        else -> {
                            val isGroupRoom = validActiveTarget is ActiveConversationTarget.Group
                            ChatMessagesLazyList(
                                engine = engine,
                                messages = messages,
                                syncedReactions = syncedReactions,
                                unavailableStoryIds = unavailableStoryIds,
                                showSenderName = isGroupRoom,
                                highlightedMessageId = highlightedMessageId,
                                listState = listState,
                                haptics = haptics,
                                palette = palette,
                                imageLoader = chatImageLoader,
                                sharedTransitionScope = null,
                                animatedVisibilityScope = null,
                                motionState = chatMotionState,
                                contentPadding = chatRoomListPadding,
                                onSelectReply = onSelectReply,
                                onToggleHeart = { msgId ->
                                    val target = messages.firstOrNull { it.id == msgId }
                                    val nextEmoji = if (target?.isLiked == true || target?.reactionEmoji == "❤️") {
                                        null
                                    } else {
                                        "❤️"
                                    }
                                    onToggleHeart(msgId)
                                    dispatchReaction(msgId, nextEmoji)
                                },
                                onLongPressMessage = { msg -> selectedActionMessage = msg },
                                onClickReplyTarget = { replyId -> scrollToAndHighlightMessage(replyId) },
                                onOpenReplyStory = { quote ->
                                    val nowMs = System.currentTimeMillis()
                                    if (quote.storyId.isBlank() ||
                                        quote.storyId in unavailableStoryIds ||
                                        (quote.expiresAtMs > 0L && nowMs >= quote.expiresAtMs)
                                    ) {
                                        if (quote.storyId.isNotBlank()) {
                                            unavailableStoryIds = unavailableStoryIds + quote.storyId
                                        }
                                        screenScope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar("Tin (Story) này không còn khả dụng")
                                        }
                                    } else {
                                        screenScope.launch {
                                            val fetched = withContext(Dispatchers.IO) {
                                                runCatching { engine.fetchStoryById(quote.storyId).toUiModel() }
                                            }
                                            val story = fetched.getOrNull()
                                            if (story == null ||
                                                story.isExpired ||
                                                (story.expiresAtMs > 0L && System.currentTimeMillis() >= story.expiresAtMs)
                                            ) {
                                                unavailableStoryIds = unavailableStoryIds + quote.storyId
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar("Tin (Story) này không còn khả dụng")
                                            } else {
                                                viewingReplyStory = story
                                            }
                                        }
                                    }
                                },
                                onOpenSharedPost = { sharedPayload -> viewingSharedPost = sharedPayload },
                                onDownloadFile = { filePayload ->
                                    screenScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            message = "Đang tải ${filePayload.fileName} vào Download/Meyin...",
                                            duration = SnackbarDuration.Short,
                                        )
                                        val res = downloadAndOpenChatFile(context, engine, filePayload)
                                        res.onFailure { err ->
                                            snackbarHostState.showSnackbar(
                                                err.message ?: "Không thể tải hoặc mở tệp tin"
                                            )
                                        }
                                    }
                                },
                                onOpenImage = { target ->
                                    haptics.onSegmentTick()
                                    previewTarget = target
                                },
                                onCallBack = { isVideo ->
                                    val direct = validActiveTarget as? ActiveConversationTarget.Direct
                                    if (direct != null) {
                                        haptics.onSegmentTick()
                                        startDirectCall(direct.partner, isVideo)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .dismissKeyboardOnEmptyTap(focusManager, keyboardController)
                                    .liquidGlassScrollMotion(chatScrollConnection),
                            )
                        }
                    }
                    if (validActiveTarget == null && diagnosticError != null && !diagnosticError.isSessionExpiredBanner()) {
                        InlineErrorDiagnosticText(
                            error = diagnosticError,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(top = listTopPadding, start = 16.dp, end = 16.dp),
                        )
                    }
                    if (hasMissingChatKey) {
                        Card(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(top = listTopPadding, start = 16.dp, end = 16.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Tin nhắn đã được mã hóa đầu cuối",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "Nhập Mã khóa đoạn chat để giải mã & khôi phục lịch sử tin nhắn",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                Button(
                                    onClick = { showUnlockChatKeyDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Nhập Mã khóa đoạn chat")
                                }
                            }
                        }
                    }
                }

                },
                topOverlay = {
                ProvideLiquidGlassBackdrop(chatBackdropState) {
                    // TopBar với statusBarsPadding, khung viền 12dp đều 4 cạnh và căn giữa theo chiều dọc 56dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, Color(0xFF262626)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when {
                                    validActiveTarget != null -> {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onClearActiveConversation()
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Danh sách hội thoại",
                                            )
                                        }
                                    }
                                    onBackFromMessages != null -> {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onBackFromMessages()
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Quay lại",
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    val directPartner = (validActiveTarget as? ActiveConversationTarget.Direct)?.partner
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = if (directPartner != null) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    haptics.onSegmentTick()
                                                    onOpenUserProfile(directPartner.userId)
                                                }
                                                .padding(vertical = 2.dp, horizontal = 2.dp)
                                        } else {
                                            Modifier
                                        },
                                    ) {
                                        if (directPartner != null) {
                                            val isFriendOrCouple = directPartner.relationType.equals("friend", ignoreCase = true) ||
                                                directPartner.relationType.equals("couple", ignoreCase = true)
                                            FeedAuthorAvatar(
                                                avatarUrl = directPartner.avatarUrl,
                                                displayName = directPartner.displayName,
                                                imageLoader = imageLoader,
                                                sizeDp = 30,
                                                showOnlineRing = directPartner.isOnline && isFriendOrCouple,
                                                onlineRingColor = palette.onlineBadgeColor,
                                            )
                                        }
                                        Text(
                                            text = when (validActiveTarget) {
                                                is ActiveConversationTarget.Direct -> validActiveTarget.partner.displayName
                                                is ActiveConversationTarget.Group -> validActiveTarget.group.name
                                                null -> "Tin nhắn"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        when (validActiveTarget) {
                                            is ActiveConversationTarget.Direct -> {
                                                if (validActiveTarget.partner.isVerifiedRealUser) {
                                                    VerifiedRealUserBadge(compact = true)
                                                }
                                                if (validActiveTarget.partner.sellerTier.equals("pro", ignoreCase = true)) {
                                                    ProSellerBadge(compact = true)
                                                }
                                            }
                                            is ActiveConversationTarget.Group -> {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    shape = RoundedCornerShape(999.dp),
                                                ) {
                                                    Text(
                                                        text = "Nhóm · ${validActiveTarget.group.membersCount}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            null -> Unit
                                        }
                                    }
                                    if (validActiveTarget != null) {
                                        val isDirectOnline = (validActiveTarget as? ActiveConversationTarget.Direct)
                                            ?.partner?.isOnline == true
                                        val subText = when (validActiveTarget) {
                                            is ActiveConversationTarget.Direct -> {
                                                if (isDirectOnline) {
                                                    "● Đang hoạt động"
                                                } else {
                                                    "@${validActiveTarget.partner.username} · Vuốt để trả lời"
                                                }
                                            }
                                            is ActiveConversationTarget.Group -> {
                                                "Nhóm Chat · ${if (wsConnected) "Trực tuyến" else "Đang kết nối..."}"
                                            }
                                        }
                                        Text(
                                            text = subText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isDirectOnline) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isDirectOnline) {
                                                ONLINE_GREEN
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (validActiveTarget == null) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                onOpenMessageArchive()
                                            },
                                        ) {
                                            if (archivedConversations.isNotEmpty()) {
                                                BadgedBox(
                                                    badge = {
                                                        Badge {
                                                            Text("${archivedConversations.size}")
                                                        }
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Archive,
                                                        contentDescription = "Kho lưu trữ tin nhắn",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Archive,
                                                    contentDescription = "Kho lưu trữ tin nhắn",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showCreateGroupChatDialog = true
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = "Tạo Nhóm Chat",
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                    } else if (validActiveTarget is ActiveConversationTarget.Direct) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                startDirectCall(validActiveTarget.partner, isVideoCall = false)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Call,
                                                contentDescription = "Gọi thoại",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                startDirectCall(validActiveTarget.partner, isVideoCall = true)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Videocam,
                                                contentDescription = "Gọi video",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else if (validActiveTarget is ActiveConversationTarget.Group) {
                                        IconButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showGroupMembersDialog = true
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Group,
                                                contentDescription = "Thành viên nhóm chat",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (validActiveTarget == null) {
                                        IconButton(onClick = {
                                            haptics.onSegmentTick()
                                            showSearchUsersDialog = true
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Search,
                                                contentDescription = "Tìm kiếm người dùng để nhắn tin",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else if (validActiveTarget !is ActiveConversationTarget.Group) {
                                        IconButton(onClick = {
                                            haptics.onSegmentTick()
                                            onOpenPinLock()
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = "Mở khóa PIN",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (validActiveTarget != null) {
                                        Box {
                                            IconButton(
                                                onClick = {
                                                    haptics.onSegmentTick()
                                                    showActiveChatMenu = true
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MoreVert,
                                                    contentDescription = "Tùy chọn cuộc trò chuyện",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showActiveChatMenu,
                                                onDismissRequest = { showActiveChatMenu = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Đổi nền đoạn chat",
                                                            fontWeight = FontWeight.Medium,
                                                        )
                                                    },
                                                    onClick = {
                                                        showActiveChatMenu = false
                                                        showChatBgDialog = true
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Xóa đoạn chat",
                                                            color = MaterialTheme.colorScheme.error,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Default.DeleteOutline,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.error,
                                                        )
                                                    },
                                                    onClick = {
                                                        showActiveChatMenu = false
                                                        clearConversationError = null
                                                        conversationPendingClear = validActiveTarget
                                                    },
                                                )
                                                if (validActiveTarget is ActiveConversationTarget.Group) {
                                                    val grp = validActiveTarget.group
                                                    val canDeleteGroup = grp.membersCount <= 3 ||
                                                        grp.myRole.equals("OWNER", ignoreCase = true) ||
                                                        grp.myRole.equals("ADMIN", ignoreCase = true)
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = "Rời nhóm",
                                                                fontWeight = FontWeight.Medium,
                                                            )
                                                        },
                                                        onClick = {
                                                            showActiveChatMenu = false
                                                            screenScope.launch {
                                                                val res = withContext(Dispatchers.IO) {
                                                                    runCatching { engine.leaveGroup(grp.id) }
                                                                }
                                                                res.onSuccess {
                                                                    onClearActiveConversation()
                                                                    snackbarHostState.showSnackbar("Đã rời nhóm ${grp.name}")
                                                                }.onFailure { err ->
                                                                    snackbarHostState.showSnackbar(err.message ?: "Không thể rời nhóm")
                                                                }
                                                            }
                                                        },
                                                    )
                                                    if (canDeleteGroup) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = "Xóa nhóm",
                                                                    color = MaterialTheme.colorScheme.error,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                )
                                                            },
                                                            leadingIcon = {
                                                                Icon(
                                                                    imageVector = Icons.Default.DeleteOutline,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.error,
                                                                )
                                                            },
                                                            onClick = {
                                                                showActiveChatMenu = false
                                                                screenScope.launch {
                                                                    val res = withContext(Dispatchers.IO) {
                                                                        runCatching { engine.deleteGroup(grp.id) }
                                                                    }
                                                                    res.onSuccess {
                                                                        onClearActiveConversation()
                                                                        snackbarHostState.showSnackbar("Đã xóa vĩnh viễn nhóm ${grp.name}")
                                                                    }.onFailure { err ->
                                                                        snackbarHostState.showSnackbar(err.message ?: "Không thể xóa nhóm")
                                                                    }
                                                                }
                                                            },
                                                        )
                                                    }
                                                }
                                                if (validActiveTarget is ActiveConversationTarget.Direct) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = "Báo cáo vi phạm",
                                                                color = MaterialTheme.colorScheme.error,
                                                                fontWeight = FontWeight.SemiBold,
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Default.Flag,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.error,
                                                            )
                                                        },
                                                        onClick = {
                                                            showActiveChatMenu = false
                                                            reportDirectTarget = validActiveTarget
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                },
                bottomOverlay = {
                    // Render message composer when either a 1-1 partner or a Group Chat is active
                    if (validActiveTarget != null) {
                        ProvideLiquidGlassBackdrop(chatBackdropState) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(composerBottomInsets),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                            AnimatedVisibility(visible = diagnosticError != null && !diagnosticError.isSessionExpiredBanner()) {
                                InlineErrorDiagnosticText(
                                    error = diagnosticError,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            AnimatedVisibility(visible = !typingSubtitle.isNullOrBlank()) {
                                val typingLabel = if (validActiveTarget is ActiveConversationTarget.Group) {
                                    typingSubtitle.orEmpty().replace("đang nhập", "đang nhắn")
                                } else {
                                    "Đang nhắn..."
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Text(
                                            text = typingLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = isUploadingVideo || isUploadingFile || !videoUploadStatus.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val statusLabel = when {
                                            isUploadingFile -> "Đang tải tệp đính kèm lên..."
                                            !videoUploadStatus.isNullOrBlank() -> videoUploadStatus
                                            else -> null
                                        }
                                        if (!statusLabel.isNullOrBlank()) {
                                            Text(
                                                text = statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                        if (isUploadingVideo || isUploadingFile) {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = pendingMediaUris.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Đã chọn ${pendingMediaUris.size}/10 ảnh/video",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "Xóa tất cả",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.clickable {
                                                    pendingMediaUris = emptyList()
                                                },
                                            )
                                        }
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(
                                                items = pendingMediaUris,
                                                key = { it.toString() },
                                                contentType = { "pending_media_thumb" },
                                            ) { uri ->
                                                val isVideo = context.contentResolver
                                                    .getType(uri)
                                                    ?.startsWith("video/") == true
                                                Box(
                                                    modifier = Modifier
                                                        .size(72.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                ) {
                                                    AsyncImage(
                                                        model = uri,
                                                        imageLoader = imageLoader,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                    if (isVideo) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier
                                                                .align(Alignment.Center)
                                                                .size(26.dp)
                                                                .clip(CircleShape)
                                                                .background(Color.Black.copy(alpha = 0.6f)),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.PlayArrow,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        onClick = {
                                                            haptics.onSegmentTick()
                                                            pendingMediaUris = pendingMediaUris.filterNot { it == uri }
                                                        },
                                                        shape = CircleShape,
                                                        color = Color.Black.copy(alpha = 0.7f),
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(4.dp)
                                                            .size(20.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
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
                                    }
                                }
                            }

                            AnimatedVisibility(visible = replyingTo != null) {
                                replyingTo?.let { target ->
                                    ReplyPreviewBanner(
                                        target = target,
                                        motionState = chatMotionState,
                                        onClearReply = onClearReply,
                                    )
                                }
                            }

                            ChatMessageComposer(
                                draft = draft,
                                hasPendingMedia = pendingMediaUris.isNotEmpty(),
                                isUploadingVideo = isUploadingVideo || isUploadingFile,
                                motionState = chatMotionState,
                                onDraftChange = { next ->
                                    val wasEmpty = draft.isBlank()
                                    val nowEmpty = next.isBlank()
                                    draft = next
                                    stateViewModel.setChatDraft(convKey, next)
                                    if (wasEmpty != nowEmpty) {
                                        onTypingChanged(!nowEmpty)
                                    }
                                },
                                onPickPhoto = {
                                    haptics.onSegmentTick()
                                    multiMediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                onPickVideo = {
                                    haptics.onSegmentTick()
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onPickDocument = {
                                    haptics.onSegmentTick()
                                    documentPicker.launch(arrayOf("*/*"))
                                },
                                onOpenCamera = {
                                    haptics.onSegmentTick()
                                    showInAppCamera = true
                                },
                                onSendLocation = if (validActiveTarget is ActiveConversationTarget.Direct) {
                                    {
                                        haptics.onSegmentTick()
                                        val pid = validActiveTarget.partner.userId
                                        if (LocationTracker.hasAnyLocationPermission(context)) {
                                            dispatchCurrentLocationToPartner(pid)
                                        } else {
                                            LocationTracker.markPermissionRequested(context)
                                            locationPermissionLauncher.launch(LocationTracker.REQUIRED_PERMISSIONS)
                                        }
                                    }
                                } else {
                                    null
                                },
                                isSendingLocation = isSendingLocation,
                                onCommitContentUri = { uri ->
                                    haptics.onPinDigitTap()
                                    onSendFilteredPhoto(uri, SoulLinkFilterPreset.ORIGINAL)
                                },
                                onSend = {
                                    val nowMs = SystemClock.elapsedRealtime()
                                    if (nowMs - lastSendElapsedMs < 300L) return@ChatMessageComposer
                                    val trimmed = draft.trim()
                                    val mediaBatch = pendingMediaUris
                                    if (trimmed.isNotEmpty() || mediaBatch.isNotEmpty()) {
                                        lastSendElapsedMs = nowMs
                                        haptics.onPinDigitTap()
                                        if (trimmed.isNotEmpty()) {
                                            onSendMessage(trimmed)
                                            draft = ""
                                            stateViewModel.setChatDraft(convKey, "")
                                            onTypingChanged(false)
                                        }
                                        if (mediaBatch.isNotEmpty()) {
                                            pendingMediaUris = emptyList()
                                            mediaBatch.forEach { uri ->
                                                val isVideo = context.contentResolver
                                                    .getType(uri)
                                                    ?.startsWith("video/") == true
                                                if (isVideo) {
                                                    onSendFilteredVideo(uri, SoulLinkFilterPreset.ORIGINAL)
                                                } else {
                                                    onSendFilteredPhoto(uri, SoulLinkFilterPreset.ORIGINAL)
                                                }
                                            }
                                        }
                                    }
                                },
                            )
                            }
                        }
                        }
                    }
                },
                snackbarOverlay = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = scaffoldInnerPadding.calculateBottomPadding() + 12.dp,
                        ),
                )
                },
            )
        }

        val reducedMotion = LocalMeyinReducedMotion.current
        AnimatedVisibility(
            visible = previewTarget != null,
            enter = fadeIn(MeyinMotion.sheetTween(reducedMotion, opening = true)),
            exit = fadeOut(MeyinMotion.sheetTween(reducedMotion, opening = false)),
        ) {
            previewTarget?.let { target ->
                FullscreenEncryptedImageViewer(
                    target = target,
                    imageLoader = chatImageLoader,
                    sharedTransitionScope = null,
                    animatedVisibilityScope = null,
                    onClose = { previewTarget = null },
                )
            }
        }
    }

    if (showInAppCamera) {
        InAppCameraScreen(
            initialMode = InAppCameraMode.PHOTO,
            onDismiss = { showInAppCamera = false },
            onMediaCaptured = { uri, isVideo ->
                showInAppCamera = false
                pendingFilterDraft = if (isVideo) {
                    MediaFilterDraft.Video(uri)
                } else {
                    MediaFilterDraft.Photo(uri)
                }
            },
        )
    }

    pendingFilterDraft?.let { mediaDraft ->
        MediaEditorOverlay(
            draft = mediaDraft,
            engine = engine,
            editorContext = MediaEditorContext.CHAT,
            confirmLabel = "Gửi",
            onDismiss = { pendingFilterDraft = null },
            onConfirm = { result ->
                pendingFilterDraft = null
                when (result) {
                    is MediaEditorResult.Photo -> onSendEditedPhoto(result)
                    is MediaEditorResult.Video -> onSendEditedVideo(result)
                }
            },
        )
    }

    if (showCreateGroupChatDialog) {
        CreateGroupChatDialog(
            partners = nonSelfPartners,
            imageLoader = imageLoader,
            onDismiss = { showCreateGroupChatDialog = false },
            onCreate = onCreateGroupChat,
            onCreated = { created ->
                showCreateGroupChatDialog = false
                onSelectGroup(created)
            },
        )
    }

    if (showSearchUsersDialog) {
        MessageUserSearchDialog(
            engine = engine,
            currentUserId = currentUserId,
            suggestedPartners = nonSelfPartners,
            imageLoader = imageLoader,
            onDismiss = { showSearchUsersDialog = false },
            onSelectPartner = { partner ->
                showSearchUsersDialog = false
                onSelectPartner(partner)
            },
        )
    }

    val activeGroupTarget = validActiveTarget as? ActiveConversationTarget.Group
    if (showGroupMembersDialog && activeGroupTarget != null) {
        GroupMembersDialog(
            group = activeGroupTarget.group,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { showGroupMembersDialog = false },
            onMemberInvited = {
                onGroupUpdated(
                    activeGroupTarget.group.copy(
                        membersCount = activeGroupTarget.group.membersCount + 1,
                    )
                )
            },
        )
    }

    viewingSharedPost?.let { sharedPayload ->
        SharedPostViewerDialog(
            payload = sharedPayload,
            engine = engine,
            imageLoader = chatImageLoader,
            onAuthorClick = { uid ->
                viewingSharedPost = null
                onOpenUserProfile(uid)
            },
            onDismiss = { viewingSharedPost = null },
        )
    }

    viewingReplyStory?.let { storyItem ->
        val bucket = remember(storyItem) {
            StoryUserBucketUiModel(
                authorId = storyItem.authorId,
                authorName = if (storyItem.isMine) "Tin của bạn" else storyItem.authorName.ifBlank { storyItem.authorUsername },
                authorUsername = storyItem.authorUsername,
                authorAvatarUrl = storyItem.authorAvatarUrl,
                isMine = storyItem.isMine,
                stories = persistentListOf(storyItem),
                hasUnviewed = false,
            )
        }
        StoryViewerDialog(
            buckets = persistentListOf(bucket),
            initialBucketIndex = 0,
            initialStoryIndex = 0,
            engine = engine,
            archiveMode = false,
            onDismiss = { viewingReplyStory = null },
            onStoryViewed = { sid ->
                screenScope.launch(Dispatchers.IO) {
                    runCatching { engine.markStoryViewedRemote(sid) }
                }
            },
            onDeleteStory = { sid ->
                viewingReplyStory = null
                unavailableStoryIds = unavailableStoryIds + sid
                screenScope.launch(Dispatchers.IO) {
                    runCatching { engine.deleteArchivedStory(sid) }
                }
            },
            onAuthorClick = { uid ->
                viewingReplyStory = null
                onOpenUserProfile(uid)
            },
        )
    }

    selectedActionMessage?.let { targetMsg ->
        ModalBottomSheet(
            onDismissRequest = { selectedActionMessage = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!targetMsg.isRecalled) {
                    val activeEmoji = targetMsg.reactionEmoji
                        ?: if (targetMsg.isLiked) "❤️" else null
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MESSENGER_QUICK_REACTIONS.forEach { emoji ->
                                val isSelected = activeEmoji == emoji
                                val emojiInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = {
                                        haptics.onHeartReaction(!isSelected)
                                        dispatchReaction(
                                            targetMsg.id,
                                            if (isSelected) null else emoji,
                                        )
                                        selectedActionMessage = null
                                    },
                                    interactionSource = emojiInteraction,
                                    shape = CircleShape,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .iosPressEffect(
                                            interactionSource = emojiInteraction,
                                            scaleDown = IosPressScale.ICON_OR_SMALL,
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = emoji,
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = if (targetMsg.isRecalled) {
                        "Tin nhắn đã bị thu hồi"
                    } else {
                        sanitizeChatSharePreview(targetMsg.content).ifBlank {
                            when (targetMsg.type) {
                                ChatMessageType.VIDEO -> "🎬 Tin nhắn video"
                                ChatMessageType.IMAGE_GROUP -> "📷 Tin nhắn hình ảnh"
                                else -> "Tin nhắn"
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IosDivider()

                if (!targetMsg.isRecalled) {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.onSegmentTick()
                                selectedActionMessage = null
                                onSelectReply(targetMsg)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Trả lời",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.onSegmentTick()
                            selectedActionMessage = null
                            onDeleteMessageLocally(targetMsg.id)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Xóa ở phía tôi",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                val isSenderMe = targetMsg.isMine ||
                    (currentUserId.isNotBlank() && targetMsg.senderId.equals(currentUserId, ignoreCase = true))
                if (isSenderMe && !targetMsg.isRecalled && !targetMsg.id.startsWith("local-")) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.onSegmentTick()
                                selectedActionMessage = null
                                onRecallMessage(targetMsg.id)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Thu hồi với mọi người",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    reportDirectTarget?.let { target ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = target.partner.userId,
            reportedDisplayName = target.partner.displayName.ifBlank { target.partner.username },
            targetType = "private_chat",
            onDismiss = { reportDirectTarget = null },
            onSubmitted = { msg ->
                reportDirectTarget = null
                reportSuccessNotice = msg
            },
        )
    }

    reportSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reportSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reportSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    if (showChatBgDialog) {
        val bgOptions = listOf(
            Triple("SYSTEM", "Hệ thống hiện nay", null),
            Triple("LOVE", "Tình yêu", Color(0xFFFCE4EC)),
            Triple("SKY", "Xanh da trời dịu mắt", Color(0xFFE3F2FD)),
            Triple("BLACK", "Đoạn chat đen", Color(0xFF000000)),
            Triple("IMAGE", "Tự thêm ảnh tùy ý", null),
        )
        AlertDialog(
            onDismissRequest = { showChatBgDialog = false },
            title = {
                Text(
                    text = "Đổi nền đoạn chat",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bgOptions.forEach { (key, label, swatch) ->
                        val isSelected = chatBgTheme == key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    showChatBgDialog = false
                                    if (key == "IMAGE") {
                                        chatBgImagePicker.launch("image/*")
                                    } else if (chatBgKey.isNotEmpty()) {
                                        chatBgTheme = key
                                        chatBgImageUri = null
                                        val notice = "Bạn đã thay đổi hình nền cuộc trò chuyện"
                                        chatBgNotice = notice
                                        chatBgPrefs.edit()
                                            .putString("theme_$chatBgKey", key)
                                            .remove("img_$chatBgKey")
                                            .putString("notice_$chatBgKey", notice)
                                            .apply()
                                        if (canonicalConvId.isNotEmpty()) {
                                            screenScope.launch {
                                                val remote = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        val body = JSONObject().put("theme_type", key).toString()
                                                        val respText = engine.sendSignedApiRequest(
                                                            "POST",
                                                            "/api/v1/conversations/$canonicalConvId/background",
                                                            body,
                                                        )
                                                        JSONObject(respText).optJSONObject("data")
                                                    }.getOrNull()
                                                }
                                                if (remote != null) {
                                                    val rNotice = remote.optString("notice_text")
                                                        .takeIf { it.isNotBlank() && it != "null" }
                                                        ?: notice
                                                    chatBgNotice = rNotice
                                                    chatBgPrefs.edit()
                                                        .putString("notice_$chatBgKey", rNotice)
                                                        .apply()
                                                }
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (swatch != null) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChatBgDialog = false }) {
                    Text("Đóng")
                }
            },
        )
    }

    conversationPendingClear?.let { clearTarget ->
        ClearConversationDialog(
            target = clearTarget,
            isClearing = isClearingConversation,
            errorMessage = clearConversationError,
            onDismiss = {
                if (!isClearingConversation) {
                    conversationPendingClear = null
                    clearConversationError = null
                }
            },
            onConfirmClear = { selectedScope ->
                screenScope.launch {
                    isClearingConversation = true
                    clearConversationError = null
                    val res = onClearConversation(clearTarget, selectedScope.wireValue)
                    isClearingConversation = false
                    res.onSuccess {
                        haptics.onPinUnlockSuccess()
                        conversationPendingClear = null
                        val label = when (clearTarget) {
                            is ActiveConversationTarget.Direct -> clearTarget.partner.displayName
                            is ActiveConversationTarget.Group -> clearTarget.group.name
                        }
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            message = if (selectedScope == ConversationClearScope.EVERYONE) {
                                "Đã xóa toàn bộ đoạn chat với $label cho cả 2 bên"
                            } else {
                                "Đã xóa đoạn chat với $label ở phía bạn"
                            },
                            duration = SnackbarDuration.Short,
                        )
                    }.onFailure { err ->
                        haptics.onPinUnlockError()
                        clearConversationError = err.message ?: "Không thể xóa lịch sử cuộc trò chuyện"
                    }
                }
            },
        )
    }

    if (showUnlockChatKeyDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isUnlockingChatKey) showUnlockChatKeyDialog = false
            },
            title = { Text("Khôi phục lịch sử tin nhắn", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Nhập Mã khóa đoạn chat để giải mã & khôi phục lịch sử tin nhắn từ Cloud.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = unlockKeyPassphrase,
                        onValueChange = {
                            unlockKeyPassphrase = it
                            unlockKeyError = null
                        },
                        label = { Text("Mã khóa đoạn chat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (unlockKeyError != null) {
                        Text(
                            text = unlockKeyError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isUnlockingChatKey && unlockKeyPassphrase.isNotBlank(),
                    onClick = {
                        screenScope.launch {
                            isUnlockingChatKey = true
                            unlockKeyError = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    val status = engine.fetchCloudStatus()
                                    if (!status.hasChatKey) {
                                        throw IllegalStateException(
                                            "Tài khoản chưa thiết lập Mã khóa đoạn chat trên máy chủ."
                                        )
                                    }
                                    val serverSalt = status.chatKeySalt?.trim()?.takeIf { it.isNotEmpty() }
                                        ?: throw IllegalStateException(
                                            "Không lấy được salt khóa sao lưu từ máy chủ."
                                        )
                                    val serverVerifier = status.chatKeyVerifier?.trim()?.takeIf { it.isNotEmpty() }
                                        ?: throw IllegalStateException(
                                            "Không lấy được mã xác minh khóa sao lưu từ máy chủ."
                                        )
                                    val bundle = com.soullink.android.security.ChatBackupKeyManager
                                        .unlockWithPassphrase(
                                            context = context,
                                            userId = currentUserId,
                                            passphrase = unlockKeyPassphrase.trim(),
                                            saltB64 = serverSalt,
                                            expectedVerifierB64 = serverVerifier,
                                        )
                                        .getOrThrow()
                                    engine.updateCloudSettings(
                                        cloudBackupEnabled = status.enabled,
                                        chatKeySalt = null,
                                        chatKeyVerifier = null,
                                        activeDeviceId = engine.getCoreStatus().deviceId,
                                    )
                                    bundle
                                }
                            }
                            res.onSuccess {
                                hasMissingChatKey = false
                                showUnlockChatKeyDialog = false
                                unlockKeyPassphrase = ""
                                snackbarHostState.showSnackbar("Đã mở khóa Mã khóa đoạn chat thành công.")
                            }.onFailure { err ->
                                unlockKeyError = err.message ?: "Không thể mở khóa đoạn chat."
                            }
                            isUnlockingChatKey = false
                        }
                    },
                ) {
                    Text(if (isUnlockingChatKey) "Đang giải mã..." else "Xác nhận")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUnlockingChatKey,
                    onClick = { showUnlockChatKeyDialog = false },
                ) {
                    Text("Để sau")
                }
            },
        )
    }
}

private class DynamicChatPaddingValues(
    private val density: androidx.compose.ui.unit.Density,
    private val start: androidx.compose.ui.unit.Dp,
    private val end: androidx.compose.ui.unit.Dp,
    private val top: androidx.compose.ui.unit.Dp,
) : PaddingValues {
    var measuredBottomPx by mutableIntStateOf(0)

    override fun calculateLeftPadding(
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
    ): androidx.compose.ui.unit.Dp =
        if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) start else end

    override fun calculateTopPadding(): androidx.compose.ui.unit.Dp = top

    override fun calculateRightPadding(
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
    ): androidx.compose.ui.unit.Dp =
        if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) end else start

    override fun calculateBottomPadding(): androidx.compose.ui.unit.Dp =
        with(density) { measuredBottomPx.toDp() }
}

@Composable
private fun ChatRoomOverlayLayout(
    modifier: Modifier = Modifier,
    onBottomOverlayMeasured: (Int) -> Unit,
    content: @Composable () -> Unit,
    topOverlay: @Composable () -> Unit,
    bottomOverlay: @Composable () -> Unit,
    snackbarOverlay: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(
        modifier = modifier,
        contents = listOf(content, topOverlay, bottomOverlay, snackbarOverlay),
    ) { (contentMeasurables, topMeasurables, bottomMeasurables, snackbarMeasurables), constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val bottomPlaceables = bottomMeasurables.map { it.measure(looseConstraints) }
        val bottomHeightPx = bottomPlaceables.maxOfOrNull { it.height } ?: 0
        onBottomOverlayMeasured(bottomHeightPx)

        val contentPlaceables = contentMeasurables.map { it.measure(constraints) }
        val topPlaceables = topMeasurables.map { it.measure(looseConstraints) }
        val snackbarPlaceables = snackbarMeasurables.map { it.measure(looseConstraints) }

        val layoutWidth = constraints.maxWidth
        val layoutHeight = constraints.maxHeight
        layout(layoutWidth, layoutHeight) {
            contentPlaceables.forEach { it.placeRelative(0, 0) }
            topPlaceables.forEach { placeable ->
                val x = ((layoutWidth - placeable.width) / 2).coerceAtLeast(0)
                placeable.placeRelative(x, 0)
            }
            bottomPlaceables.forEach { placeable ->
                val x = ((layoutWidth - placeable.width) / 2).coerceAtLeast(0)
                val y = (layoutHeight - placeable.height).coerceAtLeast(0)
                placeable.placeRelative(x, y)
            }
            snackbarPlaceables.forEach { placeable ->
                val x = ((layoutWidth - placeable.width) / 2).coerceAtLeast(0)
                val y = (layoutHeight - placeable.height).coerceAtLeast(0)
                placeable.placeRelative(x, y)
            }
        }
    }
}

