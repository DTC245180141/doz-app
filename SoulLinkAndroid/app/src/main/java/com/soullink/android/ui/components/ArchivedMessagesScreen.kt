package com.soullink.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.SoulLinkHaptics
import com.soullink.android.ui.model.ArchivedConversationUiModel
import com.soullink.android.ui.model.ArchivedMessageSearchHitUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.liquidGlassBackdropSource
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.formatRelativeTimeViShared

/**
 * Màn hình Kho lưu trữ tin nhắn riêng biệt (chỉ lưu trữ tin nhắn / cuộc trò chuyện,
 * tuyệt đối không gộp Story hay Bài viết).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArchivedMessagesScreen(
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    archivedConversations: ImmutableList<ArchivedConversationUiModel>,
    scaffoldInnerPadding: PaddingValues,
    diagnosticError: AppDiagnosticError? = null,
    onBack: () -> Unit,
    onOpenConversation: (conversationType: String, targetId: String, scrollToMessageId: String?) -> Unit,
    onUnarchiveConversation: (ArchivedConversationUiModel) -> Unit,
) {
    BackHandler(onBack = onBack)

    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val backdropState = rememberLiquidGlassBackdropState()
    val motionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(motionState, scope)

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<ImmutableList<ArchivedMessageSearchHitUiModel>>(persistentListOf()) }
    var pendingUnarchiveConfirm by remember { mutableStateOf<ArchivedConversationUiModel?>(null) }
    var localDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    val activeDiagnosticError = diagnosticError ?: localDiagnosticError

    // Đảm bảo các cuộc trò chuyện đã lưu trữ đều có dữ liệu tin nhắn mới nhất trong SQLite để tìm kiếm tức thì
    LaunchedEffect(archivedConversations) {
        val syncFailure = withContext(Dispatchers.IO) {
            var firstErr: Pair<String, Throwable>? = null
            for (conv in archivedConversations) {
                val cachedRes = runCatching {
                    engine.getCachedConversationMessages(conv.conversationType, conv.targetId)
                }
                cachedRes.exceptionOrNull()?.let { err ->
                    if (firstErr == null) {
                        firstErr = "SQLite.getCachedConversationMessages(${conv.conversationType}:${conv.targetId})" to err
                    }
                }
                val cached = cachedRes.getOrDefault(emptyList())
                if (cached.isEmpty()) {
                    val remoteRes = if (conv.isDirect) {
                        runCatching { engine.fetchDirectMessages(conv.targetId) }
                    } else {
                        runCatching { engine.fetchGroupFeed(conv.targetId) }
                    }
                    remoteRes.exceptionOrNull()?.let { err ->
                        if (firstErr == null) {
                            val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                            val ep = if (conv.isDirect) {
                                "$baseUrl/api/v1/messages/${conv.targetId}"
                            } else {
                                "$baseUrl/api/v1/groups/${conv.targetId}/feed"
                            }
                            firstErr = ep to err
                        }
                    }
                }
            }
            firstErr
        }
        if (syncFailure != null) {
            localDiagnosticError = syncFailure.second.toDiagnosticError(
                featureName = "Chat_Archive",
                endpointOrSource = syncFailure.first,
            )
        }
    }

    LaunchedEffect(searchQuery, archivedConversations) {
        val clean = searchQuery.trim()
        if (clean.isEmpty()) {
            searchHits = persistentListOf()
            return@LaunchedEffect
        }
        delay(120L)
        val res = withContext(Dispatchers.IO) {
            runCatching {
                engine.searchArchivedMessages(clean).map { it.toUiModel() }.toImmutableList()
            }
        }
        res.onSuccess { hits ->
            searchHits = hits
            if (localDiagnosticError?.featureName == "Chat_Archive_Search") {
                localDiagnosticError = null
            }
        }.onFailure { err ->
            searchHits = persistentListOf()
            localDiagnosticError = err.toDiagnosticError(
                featureName = "Chat_Archive_Search",
                endpointOrSource = "SQLite.searchArchivedMessages($clean)",
            )
        }
    }

    val topPadding = scaffoldInnerPadding.calculateTopPadding() + 86.dp
    val bottomPadding = scaffoldInnerPadding.calculateBottomPadding() + 24.dp

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBackdropSource(backdropState)
                .background(MaterialTheme.colorScheme.background),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .liquidGlassScrollMotion(scrollConnection),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topPadding,
                    bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "archive_search_bar", contentType = "search_bar") {
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        motionState = motionState,
                        pressScaleEnabled = false,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Tìm nội dung trong Kho lưu trữ...") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Xóa từ khóa",
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Chỉ tìm kiếm tin nhắn thuộc các cuộc trò chuyện đã lưu trữ · Vuốt sang trái hoặc nhấn giữ để bỏ lưu trữ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (activeDiagnosticError != null) {
                    item(key = "archive_diagnostic_error", contentType = "diagnostic_error") {
                        InlineErrorDiagnosticText(
                            error = activeDiagnosticError,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (searchQuery.isNotBlank()) {
                    if (searchHits.isEmpty()) {
                        item(key = "archive_search_empty", contentType = "empty") {
                            ArchiveEmptyStateCard(
                                title = "Không tìm thấy tin nhắn khớp",
                                subtitle = "Không có tin nhắn nào trong Kho lưu trữ chứa từ khóa \"${searchQuery.trim()}\".",
                                motionState = motionState,
                            )
                        }
                    } else {
                        items(
                            items = searchHits,
                            key = { "hit-${it.messageId}" },
                            contentType = { "archive_search_hit" },
                        ) { hit ->
                            val highlightedSnippet = remember(hit.content, searchQuery) {
                                buildMatchedSnippet(hit.content, searchQuery)
                            }
                            LiquidGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                motionState = motionState,
                                onClick = {
                                    haptics.onSegmentTick()
                                    onOpenConversation(hit.conversationType, hit.targetId, hit.messageId)
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ArchiveConversationAvatar(
                                        isDirect = hit.conversationType.equals("DIRECT", ignoreCase = true),
                                        title = hit.conversationTitle,
                                        avatarUrl = hit.avatarUrl,
                                        imageLoader = imageLoader,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = hit.conversationTitle,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = formatRelativeTimeViShared(hit.sentAt),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "${hit.senderName}: ",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = highlightedSnippet,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (archivedConversations.isEmpty()) {
                    item(key = "archive_empty", contentType = "empty") {
                        ArchiveEmptyStateCard(
                            title = "Kho lưu trữ tin nhắn trống",
                            subtitle = "Vuốt ngang một cuộc trò chuyện ở danh sách Tin nhắn chính để lưu trữ gọn gàng tại đây.",
                            motionState = motionState,
                        )
                    }
                } else {
                    items(
                        items = archivedConversations,
                        key = { it.key },
                        contentType = { "archived_conversation" },
                    ) { conv ->
                        SwipeToUnarchiveRow(
                            itemKey = conv.key,
                            haptics = haptics,
                            onSwipeUnarchive = { onUnarchiveConversation(conv) },
                        ) {
                            LiquidGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onOpenConversation(conv.conversationType, conv.targetId, null)
                                        },
                                        onLongClick = {
                                            haptics.onLongPress()
                                            pendingUnarchiveConfirm = conv
                                        },
                                    ),
                                shape = RoundedCornerShape(20.dp),
                                motionState = motionState,
                                pressScaleEnabled = false,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ArchiveConversationAvatar(
                                        isDirect = conv.isDirect,
                                        title = conv.title,
                                        avatarUrl = conv.avatarUrl,
                                        imageLoader = imageLoader,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = conv.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (!conv.isDirect) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                    shape = RoundedCornerShape(999.dp),
                                                ) {
                                                    Text(
                                                        text = "Nhóm",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        val sub = conv.lastMessagePreview?.takeIf { it.isNotBlank() }
                                            ?: conv.subtitle.takeIf { it.isNotBlank() }
                                            ?: "Cuộc trò chuyện đã lưu trữ"
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            onUnarchiveConversation(conv)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Unarchive,
                                            contentDescription = "Bỏ lưu trữ",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ProvideLiquidGlassBackdrop(backdropState) {
            LiquidTopAppBar(
                modifier = Modifier.align(Alignment.TopCenter),
                motionState = motionState,
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onBack()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại Tin nhắn",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Kho lưu trữ tin nhắn",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = {
                    Text(
                        text = if (archivedConversations.isEmpty()) {
                            "Chỉ lưu trữ cuộc trò chuyện tin nhắn"
                        } else {
                            "${archivedConversations.size} cuộc trò chuyện · Chỉ lưu trữ tin nhắn"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }

    pendingUnarchiveConfirm?.let { conv ->
        AlertDialog(
            onDismissRequest = { pendingUnarchiveConfirm = null },
            title = { Text("Bỏ lưu trữ cuộc trò chuyện") },
            text = {
                Text("Đưa cuộc trò chuyện với \"${conv.title}\" trở lại danh sách Tin nhắn chính?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingUnarchiveConfirm = null
                        onUnarchiveConversation(conv)
                    },
                ) {
                    Text("Bỏ lưu trữ")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnarchiveConfirm = null }) {
                    Text("Hủy")
                }
            },
        )
    }
}

@Composable
private fun ArchiveConversationAvatar(
    isDirect: Boolean,
    title: String,
    avatarUrl: String?,
    imageLoader: ImageLoader,
) {
    if (isDirect) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = resolveFeedImageModel(avatarUrl),
                    imageLoader = imageLoader,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = title.trim().take(1).uppercase().ifBlank { "?" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Icon(
                imageVector = Icons.Default.Groups,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun ArchiveEmptyStateCard(
    title: String,
    subtitle: String,
    motionState: com.soullink.android.ui.theme.glass.LiquidGlassMotionState,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Archive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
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

@Composable
private fun SwipeToUnarchiveRow(
    itemKey: String,
    haptics: SoulLinkHaptics,
    onSwipeUnarchive: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxSwipePx = remember(density) { with(density) { 104.dp.toPx() } }
    val thresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    var isDragging by remember(itemKey) { mutableStateOf(false) }
    val rawDragOffset = remember(itemKey) { mutableFloatStateOf(0f) }
    val dragAnimatable = remember(itemKey) { Animatable(0f) }
    val latestOnUnarchive by rememberUpdatedState(onSwipeUnarchive)

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .graphicsLayer {
                    val currentOffset = if (isDragging) rawDragOffset.floatValue else dragAnimatable.value
                    val progress = (-currentOffset / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    val s = 0.8f + 0.2f * progress
                    scaleX = s
                    scaleY = s
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Unarchive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Bỏ lưu trữ",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = if (isDragging) rawDragOffset.floatValue else dragAnimatable.value
                }
                .pointerInput(itemKey) {
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            triggered = false
                            rawDragOffset.floatValue = dragAnimatable.value
                            isDragging = true
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (rawDragOffset.floatValue + dragAmount).coerceIn(-maxSwipePx, 0f)
                            rawDragOffset.floatValue = next
                            if (!triggered && next <= -thresholdPx) {
                                triggered = true
                                haptics.onSwipeReplyThresholdReached()
                            }
                        },
                        onDragEnd = {
                            val endOffset = rawDragOffset.floatValue
                            if (endOffset <= -thresholdPx) {
                                haptics.onSwipeReplyCommitted()
                                latestOnUnarchive()
                            }
                            scope.launch {
                                dragAnimatable.snapTo(endOffset)
                                isDragging = false
                                dragAnimatable.animateTo(
                                    0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                        onDragCancel = {
                            val endOffset = rawDragOffset.floatValue
                            scope.launch {
                                dragAnimatable.snapTo(endOffset)
                                isDragging = false
                                dragAnimatable.animateTo(0f)
                            }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

private fun buildMatchedSnippet(fullContent: String, query: String): AnnotatedString {
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty()) return AnnotatedString(fullContent)
    val idx = fullContent.indexOf(cleanQuery, ignoreCase = true)
    if (idx < 0) return AnnotatedString(fullContent)

    val start = (idx - 28).coerceAtLeast(0)
    val end = (idx + cleanQuery.length + 52).coerceAtMost(fullContent.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < fullContent.length) "…" else ""
    val slice = fullContent.substring(start, end)
    val relIdx = idx - start

    return buildAnnotatedString {
        append(prefix)
        append(slice.substring(0, relIdx))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(slice.substring(relIdx, (relIdx + cleanQuery.length).coerceAtMost(slice.length)))
        }
        if (relIdx + cleanQuery.length < slice.length) {
            append(slice.substring(relIdx + cleanQuery.length))
        }
        append(suffix)
    }
}
