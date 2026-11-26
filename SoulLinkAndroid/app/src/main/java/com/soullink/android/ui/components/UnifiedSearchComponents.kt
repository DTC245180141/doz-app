package com.soullink.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.UserSearchUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

enum class UnifiedSearchMode(val label: String) {
    PEOPLE("Mọi người"),
    GROUPS("Nhóm"),
}

/**
 * Shared Unified Search Card used on both Trang chủ (`FeedTabContent`) and Bạn bè (`FriendsAreaScreen`).
 * Provides instant `Mọi người` (People) and `Nhóm` (Community Groups) filter tabs.
 * Tapping any community group opens [GroupDetailScreen] via [onOpenCommunityGroup].
 */
@Composable
fun UnifiedSearchBarCard(
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    onOpenCommunityGroup: (GroupSummaryUiModel) -> Unit,
    onUserQuickMessage: ((UserSearchUiModel) -> Unit)? = null,
    onOpenUserProfile: ((String) -> Unit)? = null,
    onOpenQrOrLinkScanner: (() -> Unit)? = null,
    onStatusFeedback: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val scope = rememberCoroutineScope()

    var searchMode by rememberSaveable { mutableStateOf(UnifiedSearchMode.PEOPLE) }
    var query by rememberSaveable { mutableStateOf("") }
    var peopleResults by remember { mutableStateOf<ImmutableList<UserSearchUiModel>>(persistentListOf()) }
    var groupResults by remember { mutableStateOf<ImmutableList<GroupSummaryUiModel>>(persistentListOf()) }
    var isSearching by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var sendingUserIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCreateGroupDialog by rememberSaveable { mutableStateOf(false) }
    var showJoinGroupQrDialog by rememberSaveable { mutableStateOf(false) }

    suspend fun runSearchNow(rawInput: String, mode: UnifiedSearchMode) {
        val cleaned = if (mode == UnifiedSearchMode.PEOPLE) {
            rawInput.trim().trimStart('@').trim()
        } else {
            rawInput.trim()
        }
        if (cleaned.isEmpty() && mode == UnifiedSearchMode.PEOPLE) {
            peopleResults = persistentListOf()
            isSearching = false
            diagnosticError = null
            return
        }
        isSearching = true
        diagnosticError = null
        when (mode) {
            UnifiedSearchMode.PEOPLE -> {
                val res = withContext(Dispatchers.IO) {
                    runCatching { engine.searchUsers(cleaned).map { it.toUiModel() }.toImmutableList() }
                }
                res.onSuccess {
                    peopleResults = it
                    diagnosticError = null
                }.onFailure { err ->
                    val baseUrl = withContext(Dispatchers.IO) {
                        runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                    }
                    diagnosticError = err.toDiagnosticError(
                        featureName = "Search_Users",
                        endpointOrSource = "$baseUrl/api/v1/friends/search",
                    )
                }
            }
            UnifiedSearchMode.GROUPS -> {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        engine.discoverCommunityGroups(cleaned).map { it.toUiModel() }.toImmutableList()
                    }
                }
                res.onSuccess {
                    groupResults = it
                    diagnosticError = null
                }.onFailure { err ->
                    val baseUrl = withContext(Dispatchers.IO) {
                        runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                    }
                    diagnosticError = err.toDiagnosticError(
                        featureName = "Search_Groups",
                        endpointOrSource = "$baseUrl/api/v1/groups/discover",
                    )
                }
            }
        }
        isSearching = false
    }

    LaunchedEffect(query, searchMode) {
        val cleaned = if (searchMode == UnifiedSearchMode.PEOPLE) {
            query.trim().trimStart('@').trim()
        } else {
            query.trim()
        }
        if (cleaned.isEmpty() && searchMode == UnifiedSearchMode.PEOPLE) {
            peopleResults = persistentListOf()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(320L)
        runSearchNow(cleaned, searchMode)
    }

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = if (searchMode == UnifiedSearchMode.PEOPLE) {
                                "Tìm tên hoặc @username..."
                            } else {
                                "Tìm nhóm cộng đồng..."
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else if (query.isNotEmpty()) {
                            IconButton(onClick = {
                                haptics.onSegmentTick()
                                query = ""
                            }) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        scope.launch { runSearchNow(query.trim(), searchMode) }
                    }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                )

                if (onOpenQrOrLinkScanner != null) {
                    FilledTonalIconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            if (searchMode == UnifiedSearchMode.GROUPS) {
                                showJoinGroupQrDialog = true
                            } else {
                                onOpenQrOrLinkScanner()
                            }
                        },
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = if (searchMode == UnifiedSearchMode.GROUPS) {
                                "Nhập mã / Quét QR nhóm"
                            } else {
                                "Quét QR / Nhập link tài khoản"
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnifiedSearchMode.entries.forEach { mode ->
                        FilterChip(
                            selected = searchMode == mode,
                            onClick = {
                                if (searchMode != mode) {
                                    haptics.onSegmentTick()
                                    searchMode = mode
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (mode == UnifiedSearchMode.PEOPLE) {
                                        Icons.Default.Person
                                    } else {
                                        Icons.Default.Groups
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(mode.label) },
                        )
                    }
                }

                if (searchMode == UnifiedSearchMode.GROUPS) {
                    TextButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showCreateGroupDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tạo nhóm", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            InlineErrorDiagnosticText(
                error = diagnosticError,
                modifier = Modifier.fillMaxWidth(),
            )

            val normalizedPeopleQuery = query.trim().trimStart('@').trim()
            val showDropdown = (searchMode == UnifiedSearchMode.PEOPLE && normalizedPeopleQuery.isNotEmpty()) ||
                (searchMode == UnifiedSearchMode.GROUPS && (query.isNotBlank() || groupResults.isNotEmpty()))

            AnimatedVisibility(visible = showDropdown) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (searchMode == UnifiedSearchMode.PEOPLE) {
                        if (peopleResults.isEmpty() && !isSearching) {
                            Text(
                                text = "Không tìm thấy người dùng khớp với \"${query.trim()}\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        } else {
                            peopleResults.forEachIndexed { idx, user ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    )
                                }
                                SearchUserResultRow(
                                    user = user,
                                    isSending = user.id in sendingUserIds,
                                    imageLoader = imageLoader,
                                    heartColor = palette.heartColor,
                                    onlineColor = palette.onlineBadgeColor,
                                    onQuickMessage = onUserQuickMessage?.let { cb ->
                                        { cb(user) }
                                    },
                                    onOpenProfile = onOpenUserProfile?.let { cb ->
                                        { cb(user.id) }
                                    },
                                    onSendRequest = { relationType ->
                                        haptics.onHeartReaction(liked = true)
                                        scope.launch {
                                            sendingUserIds = sendingUserIds + user.id
                                            val res = withContext(Dispatchers.IO) {
                                                runCatching { engine.sendFriendRequest(user.id, relationType) }
                                            }
                                            res.onSuccess {
                                                haptics.onPinUnlockSuccess()
                                                diagnosticError = null
                                                peopleResults = peopleResults.map { item ->
                                                    if (item.id == user.id) {
                                                        item.copy(
                                                            relationStatus = "pending_sent",
                                                            relationType = relationType,
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                }.toImmutableList()
                                                onStatusFeedback("Đã gửi lời mời tới @${user.username}")
                                            }.onFailure { err ->
                                                haptics.onPinUnlockError()
                                                val baseUrl = withContext(Dispatchers.IO) {
                                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                                }
                                                diagnosticError = err.toDiagnosticError(
                                                    featureName = "Friends_SendRequest",
                                                    endpointOrSource = "$baseUrl/api/v1/friends/request",
                                                )
                                            }
                                            sendingUserIds = sendingUserIds - user.id
                                        }
                                    },
                                )
                            }
                        }
                    } else {
                        if (groupResults.isEmpty() && !isSearching) {
                            Text(
                                text = if (query.isBlank()) {
                                    "Chưa có nhóm cộng đồng nào."
                                } else {
                                    "Không tìm thấy nhóm cộng đồng khớp với \"${query.trim()}\""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        } else {
                            groupResults.take(6).forEachIndexed { idx, group ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    )
                                }
                                SearchCommunityGroupRow(
                                    group = group,
                                    onClick = {
                                        haptics.onSegmentTick()
                                        onOpenCommunityGroup(group)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            engine = engine,
            onDismiss = { showCreateGroupDialog = false },
            onGroupCreated = { created ->
                showCreateGroupDialog = false
                onOpenCommunityGroup(created)
            },
        )
    }

    if (showJoinGroupQrDialog) {
        JoinGroupByInviteDialog(
            engine = engine,
            onDismiss = { showJoinGroupQrDialog = false },
            onJoined = { joined ->
                showJoinGroupQrDialog = false
                onOpenCommunityGroup(joined)
            },
        )
    }
}

@Composable
private fun SearchUserResultRow(
    user: UserSearchUiModel,
    isSending: Boolean,
    imageLoader: ImageLoader,
    heartColor: androidx.compose.ui.graphics.Color,
    onlineColor: androidx.compose.ui.graphics.Color,
    onQuickMessage: (() -> Unit)?,
    onOpenProfile: (() -> Unit)?,
    onSendRequest: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = if (onOpenProfile != null) {
                Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onOpenProfile)
            } else {
                Modifier
            },
        ) {
            FeedAuthorAvatar(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName.ifBlank { user.username },
                imageLoader = imageLoader,
                sizeDp = 42,
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .let { mod ->
                            if (onOpenProfile != null) mod.clickable(onClick = onOpenProfile) else mod
                        },
                )
                if (user.isVerifiedRealUser) {
                    VerifiedRealUserBadge(compact = true)
                }
            }
            Text(
                text = "@${user.username}" + if (user.moodEmoji.isNotBlank()) " · ${user.moodEmoji}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        when (user.relationStatus) {
            "self" -> {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "Đây là bạn",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            "accepted" -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = onlineColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = if (user.relationType == "couple") "Cặp đôi" else "Bạn bè",
                            style = MaterialTheme.typography.labelSmall,
                            color = onlineColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (onQuickMessage != null) {
                        OutlinedButton(
                            onClick = onQuickMessage,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Text("Nhắn tin", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            "pending_sent" -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "Đã gửi lời mời",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            "pending_received" -> {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "Chờ bạn duyệt",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onSendRequest("couple") },
                        enabled = !isSending,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = "Ghép đôi",
                            tint = heartColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ghép đôi", style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        onClick = { onSendRequest("friend") },
                        enabled = !isSending,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Kết bạn", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchCommunityGroupRow(
    group: GroupSummaryUiModel,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            Text(
                text = group.name.trim().take(1).uppercase().ifBlank { "G" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        Column(modifier = Modifier.weight(1f)) {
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
                GroupTypeBadge(isPrivate = group.isPrivateGroup)
            }
            Text(
                text = "${group.membersCount} thành viên" +
                    if (group.description.isNotBlank()) " · ${group.description}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Surface(
            color = if (group.isMember) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
            shape = RoundedCornerShape(999.dp),
        ) {
            Text(
                text = if (group.isMember) "Mở nhóm" else "Xem",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (group.isMember) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}
