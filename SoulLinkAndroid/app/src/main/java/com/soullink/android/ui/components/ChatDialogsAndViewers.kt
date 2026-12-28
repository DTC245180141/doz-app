package com.soullink.android.ui.components

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import com.soullink.android.ui.model.UserSearchUiModel
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.model.ActiveConversationTarget
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.IosDivider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uniffi.soullink_core.SoulLinkEngine


@Composable
internal fun ClearConversationDialog(
    target: ActiveConversationTarget,
    isClearing: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirmClear: (ConversationClearScope) -> Unit,
) {
    var selectedScope by remember(target) { mutableStateOf(ConversationClearScope.SELF) }
    val targetLabel = when (target) {
        is ActiveConversationTarget.Direct -> target.partner.displayName
        is ActiveConversationTarget.Group -> target.group.name
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Xóa đoạn chat",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Chọn phạm vi xóa lịch sử cuộc trò chuyện với $targetLabel:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                ConversationClearScope.entries.forEach { option ->
                    val selected = selectedScope == option
                    Surface(
                        color = if (selected) {
                            if (option == ConversationClearScope.EVERYONE) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            }
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !isClearing) { selectedScope = option },
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            RadioButton(
                                selected = selected,
                                enabled = !isClearing,
                                onClick = { selectedScope = option },
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (option == ConversationClearScope.EVERYONE) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isClearing,
                onClick = { onConfirmClear(selectedScope) },
            ) {
                if (isClearing) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isClearing) "Đang xóa..." else "Xóa",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isClearing,
                onClick = onDismiss,
            ) {
                Text("Hủy")
            }
        },
    )
}

@Immutable
internal sealed interface UnifiedConversationRow {
    val key: String

    @Immutable
    data class DirectRow(val partner: ChatPartnerUiModel) : UnifiedConversationRow {
        override val key: String get() = "direct-${partner.userId}"
    }

    @Immutable
    data class GroupRow(val group: GroupSummaryUiModel) : UnifiedConversationRow {
        override val key: String get() = "group-${group.id}"
    }
}


@Composable
internal fun CreateGroupChatDialog(
    partners: List<ChatPartnerUiModel>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onCreate: suspend (name: String, memberIds: List<String>) -> Result<GroupSummaryUiModel>,
    onCreated: (GroupSummaryUiModel) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var groupName by remember { mutableStateOf("") }
    var filterQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isCreating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val filteredFriends = remember(partners, filterQuery) {
        val kw = filterQuery.trim().lowercase()
        if (kw.isEmpty()) partners
        else partners.filter {
            it.displayName.lowercase().contains(kw) || it.username.lowercase().contains(kw)
        }
    }

    Dialog(
        onDismissRequest = { if (!isCreating) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.GroupAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Tạo Nhóm Chat mới",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isCreating) onDismiss() },
                        enabled = !isCreating,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                OutlinedTextField(
                    value = groupName,
                    onValueChange = { if (it.length <= 80) groupName = it },
                    label = { Text("Tên nhóm chat") },
                    placeholder = { Text("Ví dụ: Team cuối tuần (hoặc để trống tự đặt tên)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Lọc bạn bè nhanh...") },
                    leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Chọn bạn bè tham gia (${selectedIds.size} đã chọn)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                if (filteredFriends.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (partners.isEmpty()) {
                                "Bạn chưa có bạn bè nào. Hãy kết bạn trong tab Bạn bè trước, hoặc đặt tên để tạo phòng nhóm rồi mời sau."
                            } else {
                                "Không tìm thấy bạn bè khớp với \"$filterQuery\""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = filteredFriends,
                            key = { it.userId },
                            contentType = { "group_member_candidate" },
                        ) { friend ->
                            val isChecked = friend.userId in selectedIds
                            Surface(
                                color = if (isChecked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                },
                                border = if (isChecked) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isCreating) {
                                        haptics.onSegmentTick()
                                        selectedIds = if (isChecked) {
                                            selectedIds - friend.userId
                                        } else {
                                            selectedIds + friend.userId
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FeedAuthorAvatar(
                                        avatarUrl = friend.avatarUrl,
                                        displayName = friend.displayName,
                                        imageLoader = imageLoader,
                                        sizeDp = 36,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = friend.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${friend.username}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (!isCreating) {
                                                haptics.onSegmentTick()
                                                selectedIds = if (checked) {
                                                    selectedIds + friend.userId
                                                } else {
                                                    selectedIds - friend.userId
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                errorMsg?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isCreating,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val resolvedName = groupName.trim().ifEmpty {
                                val pickedNames = partners
                                    .filter { it.userId in selectedIds }
                                    .map { it.displayName.ifBlank { it.username } }
                                if (pickedNames.isEmpty()) "" else pickedNames.take(3).joinToString(", ")
                            }
                            if (resolvedName.isEmpty()) {
                                errorMsg = "Vui lòng nhập tên nhóm hoặc chọn ít nhất 1 bạn bè"
                                return@Button
                            }
                            scope.launch {
                                isCreating = true
                                errorMsg = null
                                val res = onCreate(resolvedName, selectedIds.toList())
                                isCreating = false
                                res.onSuccess { created ->
                                    haptics.onPinUnlockSuccess()
                                    onCreated(created)
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    errorMsg = err.message ?: "Không thể tạo nhóm chat"
                                }
                            }
                        },
                        enabled = !isCreating && (groupName.isNotBlank() || selectedIds.isNotEmpty()),
                    ) {
                        if (isCreating) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isCreating) "Đang tạo..." else "Tạo Nhóm Chat")
                    }
                }
            }
        }
    }
}

/**
 * Full-screen E2EE image viewer paired with `SharedTransitionLayout` and hardware pinch-to-zoom.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FullscreenEncryptedImageViewer(
    target: PreviewMediaTarget,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .safeDrawingPadding()
            .pointerInput(target.sharedKey) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                    zoomScale = nextScale
                    if (nextScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
    ) {
        val sharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
            with(sharedTransitionScope) {
                Modifier.sharedElement(
                    sharedContentState = rememberSharedContentState(key = target.sharedKey),
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        } else {
            Modifier
        }
        AsyncImage(
            model = resolveFeedImageModel(target.mediaId),
            imageLoader = imageLoader,
            contentDescription = target.caption,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .then(sharedModifier)
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = offsetX
                    translationY = offsetY
                },
        )

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Đóng ảnh",
                tint = Color.White,
            )
        }

        if (target.caption.isNotBlank()) {
            Text(
                text = target.caption,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.90f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            )
        }
    }
}

@Composable
internal fun SharedPostViewerDialog(
    payload: PostShareCardPayload,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onAuthorClick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resolvedVideoUrl = remember(payload.videoUrl, engine) {
        payload.videoUrl?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("http://") || raw.startsWith("https://")) raw
            else engine.resolveServerUrl(raw)
        }
    }
    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    if (!resolvedVideoUrl.isNullOrBlank()) {
        DisposableEffect(resolvedVideoUrl) {
            val player = VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                useFeedDiskCache = true,
            ).apply {
                setMediaItem(MediaItem.fromUri(resolvedVideoUrl))
                volume = 1.0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                prepare()
            }
            exoPlayer = player
            onDispose {
                exoPlayer = null
                runCatching {
                    player.stop()
                    player.release()
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = payload.authorId.isNotBlank()) {
                                onAuthorClick(payload.authorId)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = payload.authorAvatar,
                            displayName = payload.authorName,
                            imageLoader = imageLoader,
                            sizeDp = 36,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = payload.authorName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (payload.authorUsername.isNotBlank()) {
                                Text(
                                    text = "@${payload.authorUsername}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                        )
                    }
                }

                IosDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!resolvedVideoUrl.isNullOrBlank()) {
                        Surface(
                            color = Color.Black,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp),
                        ) {
                            val activePlayer = exoPlayer
                            if (activePlayer != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = true
                                            player = activePlayer
                                        }
                                    },
                                    update = { view ->
                                        if (view.player !== activePlayer) {
                                            view.player = activePlayer
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MeyinLoadingIndicator()
                                }
                            }
                        }
                    } else {
                        val images = payload.imageUrls.ifEmpty {
                            listOfNotNull(payload.thumbnailUrl)
                        }
                        images.forEach { rawImg ->
                            AsyncImage(
                                model = resolveFeedImageModel(rawImg),
                                imageLoader = imageLoader,
                                contentDescription = payload.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 360.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                    }

                    if (payload.title.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = payload.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun MessageUserSearchDialog(
    engine: SoulLinkEngine,
    currentUserId: String,
    suggestedPartners: List<ChatPartnerUiModel>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSelectPartner: (ChatPartnerUiModel) -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UserSearchUiModel>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val cleaned = query.trim().trimStart('@').trim()
        if (cleaned.isEmpty()) {
            results = emptyList()
            isSearching = false
            errorMessage = null
            return@LaunchedEffect
        }
        delay(280L)
        isSearching = true
        errorMessage = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                engine.searchUsers(cleaned)
                    .map { it.toUiModel() }
                    .filter { user ->
                        user.id.isNotBlank() && !user.id.equals(currentUserId, ignoreCase = true)
                    }
            }
        }
        isSearching = false
        res.onSuccess { list ->
            results = list
            errorMessage = null
        }.onFailure { err ->
            results = emptyList()
            errorMessage = err.message ?: "Không thể tìm kiếm người dùng. Vui lòng thử lại."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tìm người nhắn tin",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Nhập tên hoặc tên người dùng...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa từ khóa",
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                )

                val cleanedQuery = query.trim().trimStart('@').trim()
                when {
                    isSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                    errorMessage != null -> {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    cleanedQuery.isEmpty() -> {
                        if (suggestedPartners.isEmpty()) {
                            Text(
                                text = "Nhập tên hoặc tên người dùng để tìm mọi người trên Meyin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            Text(
                                text = "Liên hệ gần đây",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(
                                    items = suggestedPartners,
                                    key = { it.userId },
                                    contentType = { "recent_chat_partner" },
                                ) { partner ->
                                    MessageSearchPartnerRow(
                                        displayName = partner.displayName,
                                        username = partner.username,
                                        avatarUrl = partner.avatarUrl,
                                        isOnline = partner.isOnline,
                                        isVerified = partner.isVerifiedRealUser,
                                        imageLoader = imageLoader,
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onSelectPartner(partner)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    results.isEmpty() -> {
                        Text(
                            text = "Không tìm thấy người dùng phù hợp với \"$cleanedQuery\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(
                                items = results,
                                key = { it.id },
                                contentType = { "search_chat_user" },
                            ) { user ->
                                MessageSearchPartnerRow(
                                    displayName = user.displayName,
                                    username = user.username,
                                    avatarUrl = user.avatarUrl,
                                    isOnline = user.isOnline,
                                    isVerified = user.isVerifiedRealUser,
                                    imageLoader = imageLoader,
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onSelectPartner(
                                            ChatPartnerUiModel(
                                                userId = user.id,
                                                username = user.username,
                                                displayName = user.displayName,
                                                avatarUrl = user.avatarUrl,
                                                isOnline = user.isOnline,
                                                isVerifiedRealUser = user.isVerifiedRealUser,
                                                relationType = user.relationType ?: user.relationStatus,
                                                moodSummary = listOf(user.moodEmoji, user.moodText)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" "),
                                            )
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        },
    )
}

@Composable
internal fun MessageSearchPartnerRow(
    displayName: String,
    username: String,
    avatarUrl: String?,
    isOnline: Boolean,
    isVerified: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    imageLoader = imageLoader,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = displayName.take(1).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            if (isOnline) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(ONLINE_GREEN),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = displayName.ifBlank { username },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isVerified) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = "Đã xác thực",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (username.isNotBlank()) {
                Text(
                    text = "@${username.trimStart('@')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

