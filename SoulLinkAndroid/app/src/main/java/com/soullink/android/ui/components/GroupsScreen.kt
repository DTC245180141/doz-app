package com.soullink.android.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.soullink.android.SoulLinkApplication
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.isSessionExpiredBanner
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.BackgroundMediaUploadRequest
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.QrCodeGenerator
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.VideoEditSpec
import com.soullink.android.ui.media.VideoProcessor
import java.util.UUID
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.GroupFeedEntryUiModel
import com.soullink.android.ui.model.GroupMemberUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
private data class GroupImageViewerTarget(
    val post: FeedPostUiModel,
    val initialIndex: Int,
)

@Composable
fun GroupsTabContent(
    engine: SoulLinkEngine,
    currentUserId: String,
    contentPadding: PaddingValues,
    pendingGroupInviteCode: String? = null,
    onConsumePendingGroupInviteCode: () -> Unit = {},
) {
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val scope = rememberCoroutineScope()

    var myGroups by remember(engine) {
        mutableStateOf<ImmutableList<GroupSummaryUiModel>>(persistentListOf())
    }
    var communityGroups by remember(engine) {
        mutableStateOf<ImmutableList<GroupSummaryUiModel>>(persistentListOf())
    }
    var discoverQuery by rememberSaveable { mutableStateOf("") }
    var isLoadingMy by remember { mutableStateOf(false) }
    var isSearchingCommunity by remember { mutableStateOf(false) }
    var joiningGroupIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showJoinInviteDialog by rememberSaveable { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf<GroupSummaryUiModel?>(null) }

    suspend fun refreshGroups(query: String = discoverQuery) {
        isLoadingMy = true
        val myRes = withContext(Dispatchers.IO) {
            runCatching { engine.fetchMyGroups().map { it.toUiModel() }.toImmutableList() }
        }
        myRes.onSuccess {
            myGroups = it
            if (diagnosticError?.featureName == "Groups_List") {
                diagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            diagnosticError = err.toDiagnosticError(
                featureName = "Groups_List",
                endpointOrSource = "$baseUrl/api/v1/groups",
            )
        }

        val commRes = withContext(Dispatchers.IO) {
            runCatching {
                engine.discoverCommunityGroups(query).map { it.toUiModel() }.toImmutableList()
            }
        }
        commRes.onSuccess {
            communityGroups = it
            if (diagnosticError?.featureName == "Groups_Discover") {
                diagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            diagnosticError = err.toDiagnosticError(
                featureName = "Groups_Discover",
                endpointOrSource = "$baseUrl/api/v1/groups/discover",
            )
        }
        isLoadingMy = false
    }

    LaunchedEffect(engine) {
        refreshGroups("")
    }

    LaunchedEffect(discoverQuery) {
        isSearchingCommunity = true
        delay(320L)
        val commRes = withContext(Dispatchers.IO) {
            runCatching {
                engine.discoverCommunityGroups(discoverQuery).map { it.toUiModel() }.toImmutableList()
            }
        }
        commRes.onSuccess {
            communityGroups = it
            if (diagnosticError?.featureName == "Groups_Discover") {
                diagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            diagnosticError = err.toDiagnosticError(
                featureName = "Groups_Discover",
                endpointOrSource = "$baseUrl/api/v1/groups/discover",
            )
        }
        isSearchingCommunity = false
    }

    LaunchedEffect(pendingGroupInviteCode) {
        val code = pendingGroupInviteCode?.trim()
        if (!code.isNullOrEmpty()) {
            onConsumePendingGroupInviteCode()
            val joined = withContext(Dispatchers.IO) {
                runCatching { engine.joinGroupByInvite(code).toUiModel() }
            }
            joined.onSuccess { g ->
                haptics.onPinUnlockSuccess()
                refreshGroups()
                selectedGroup = g
                diagnosticError = null
                statusBanner = "Đã tham gia nhóm \"${g.name}\""
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Groups_JoinByInvite",
                    endpointOrSource = "$baseUrl/api/v1/groups/join-invite",
                )
            }
        }
    }

    val activeGroup = selectedGroup
    if (activeGroup != null) {
        GroupDetailScreen(
            group = activeGroup,
            engine = engine,
            currentUserId = currentUserId,
            imageLoader = imageLoader,
            bottomBarClearance = contentPadding.calculateBottomPadding(),
            onBack = {
                selectedGroup = null
                scope.launch { refreshGroups() }
            },
            onGroupUpdated = { updated ->
                selectedGroup = updated
            },
        )
        return
    }

    val scrollMotionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(scrollMotionState, scope)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .liquidGlassScrollMotion(scrollConnection),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "groups_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nhóm DoffZuck",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Cộng đồng công khai & Nhóm cá nhân riêng tư",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            scope.launch { refreshGroups() }
                        },
                        enabled = !isLoadingMy,
                    ) {
                        if (isLoadingMy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Làm mới nhóm",
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showJoinInviteDialog = true
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = "Nhập mã / Quét QR vào nhóm riêng tư",
                        )
                    }

                    FilledIconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showCreateDialog = true
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Tạo nhóm mới",
                        )
                    }
                }
            }
        }

        diagnosticError?.takeIf { !it.isSessionExpiredBanner() }?.let { activeDiagErr ->
            item(key = "groups_diagnostic_error", contentType = "diagnostic_error") {
                InlineErrorDiagnosticText(
                    error = activeDiagErr,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        statusBanner?.takeIf { it.isNotBlank() }?.let { banner ->
            item(key = "groups_banner", contentType = "banner") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { statusBanner = null },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng thông báo",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Quick action card for Private Group Invite / QR
        item(key = "private_invite_banner", contentType = "invite_banner") {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                tintColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                motionState = scrollMotionState,
                onClick = {
                    haptics.onSegmentTick()
                    showJoinInviteDialog = true
                },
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
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nhập mã / Quét QR vào nhóm riêng tư",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Nhóm riêng tư ẩn khỏi tìm kiếm công khai · Dùng mã mời hoặc QR để vào nhóm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Section 1: Nhóm của tôi
        item(key = "my_groups_title", contentType = "section_title") {
            Text(
                text = "Nhóm của tôi (${myGroups.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (myGroups.isEmpty()) {
            item(key = "my_groups_empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    motionState = scrollMotionState,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = "Bạn chưa tham gia nhóm nào",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Nhấn nút (+) để tạo Nhóm Cộng đồng hoặc Nhóm Cá nhân Riêng tư, hoặc tham gia bên dưới.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(
                items = myGroups,
                key = { "my-${it.id}" },
                contentType = { "my_group_card" },
            ) { group ->
                GroupCard(
                    group = group,
                    isJoining = false,
                    motionState = scrollMotionState,
                    onClick = {
                        haptics.onSegmentTick()
                        selectedGroup = group
                    },
                    onJoinClick = {
                        haptics.onSegmentTick()
                        selectedGroup = group
                    },
                )
            }
        }

        // Section 2: Khám phá Nhóm Cộng đồng
        item(key = "discover_header", contentType = "section_title") {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Khám phá Nhóm Cộng đồng",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = discoverQuery,
                    onValueChange = { discoverQuery = it },
                    placeholder = { Text("Tìm kiếm nhóm cộng đồng công khai...") },
                    leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (isSearchingCommunity) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else if (discoverQuery.isNotEmpty()) {
                            IconButton(onClick = { discoverQuery = "" }) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Xóa")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (communityGroups.isEmpty() && !isSearchingCommunity) {
            item(key = "discover_empty", contentType = "empty") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (discoverQuery.isBlank()) {
                            "Chưa có nhóm cộng đồng nào. Hãy là người đầu tiên tạo một cộng đồng!"
                        } else {
                            "Không tìm thấy nhóm cộng đồng khớp với \"${discoverQuery.trim()}\""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        } else {
            items(
                items = communityGroups,
                key = { "discover-${it.id}" },
                contentType = { "discover_group_card" },
            ) { group ->
                GroupCard(
                    group = group,
                    isJoining = group.id in joiningGroupIds,
                    motionState = scrollMotionState,
                    onClick = {
                        if (group.isMember) {
                            haptics.onSegmentTick()
                            selectedGroup = group
                        }
                    },
                    onJoinClick = {
                        if (group.isMember) {
                            haptics.onSegmentTick()
                            selectedGroup = group
                        } else {
                            haptics.onSegmentTick()
                            scope.launch {
                                joiningGroupIds = joiningGroupIds + group.id
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { engine.joinCommunityGroup(group.id).toUiModel() }
                                }
                                res.onSuccess { joined ->
                                    haptics.onPinUnlockSuccess()
                                    statusBanner = "Đã tham gia nhóm cộng đồng \"${joined.name}\""
                                    refreshGroups()
                                    selectedGroup = joined
                                }.onFailure { err ->
                                    if (!err.isSessionExpiredError()) {
                                        haptics.onPinUnlockError()
                                        statusBanner = err.message ?: "Không thể tham gia nhóm"
                                    }
                                }
                                joiningGroupIds = joiningGroupIds - group.id
                            }
                        }
                    },
                )
            }
        }
    }

    if (showCreateDialog) {
        CreateGroupDialog(
            engine = engine,
            onDismiss = { showCreateDialog = false },
            onGroupCreated = { created ->
                showCreateDialog = false
                statusBanner = "Đã tạo nhóm \"${created.name}\""
                scope.launch { refreshGroups() }
                selectedGroup = created
            },
        )
    }

    if (showJoinInviteDialog) {
        JoinGroupByInviteDialog(
            engine = engine,
            onDismiss = { showJoinInviteDialog = false },
            onJoined = { joined ->
                showJoinInviteDialog = false
                statusBanner = "Đã tham gia nhóm \"${joined.name}\""
                scope.launch { refreshGroups() }
                selectedGroup = joined
            },
        )
    }
}

@Composable
internal fun GroupTypeBadge(
    isPrivate: Boolean,
    compact: Boolean = true,
) {
    val bg = if (isPrivate) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
    } else {
        Color(0xFF14B8A6).copy(alpha = 0.16f)
    }
    val fg = if (isPrivate) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        Color(0xFF0F766E)
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 3.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isPrivate) Icons.Default.Lock else Icons.Default.Public,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (isPrivate) "Riêng tư" else "Cộng đồng",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            )
        }
    }
}

@Composable
private fun GroupCard(
    group: GroupSummaryUiModel,
    isJoining: Boolean,
    motionState: LiquidGlassMotionState,
    onClick: () -> Unit,
    onJoinClick: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        tintColor = if (group.isPrivateGroup) {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        },
        motionState = motionState,
        onClick = if (group.isMember) onClick else null,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (group.isPrivateGroup) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                        ),
                ) {
                    Text(
                        text = group.name.trim().take(1).uppercase().ifBlank { "G" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (group.isPrivateGroup) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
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
                    val roleLabel = when (group.myRole?.uppercase()) {
                        "OWNER" -> " · Chủ nhóm"
                        "ADMIN" -> " · Quản trị"
                        "MEMBER" -> " · Đã tham gia"
                        else -> ""
                    }
                    Text(
                        text = "${group.membersCount} thành viên$roleLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (group.description.isNotBlank()) {
                Text(
                    text = group.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!group.isMember) {
                Button(
                    onClick = onJoinClick,
                    enabled = !isJoining,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isJoining) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isJoining) "Đang tham gia..." else "Tham gia ngay")
                }
            }
        }
    }
}

@Composable
internal fun CreateGroupDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onGroupCreated: (GroupSummaryUiModel) -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var groupType by remember { mutableStateOf("COMMUNITY") }
    var isSubmitting by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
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
                    Text(
                        text = "Tạo nhóm mới",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 80) name = it },
                    label = { Text("Tên nhóm") },
                    placeholder = { Text("Ví dụ: Hội Nhiếp Ảnh / Gia đình nhỏ") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 500) description = it },
                    label = { Text("Mô tả ngắn") },
                    placeholder = { Text("Giới thiệu mục đích hoạt động của nhóm...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Chọn loại nhóm",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GroupTypeOptionCard(
                        selected = groupType == "COMMUNITY",
                        title = "Nhóm Cộng đồng",
                        subtitle = "Hiển thị công khai để mọi người tìm kiếm & tham gia thảo luận.",
                        icon = Icons.Default.Public,
                        onClick = {
                            haptics.onSegmentTick()
                            groupType = "COMMUNITY"
                        },
                        modifier = Modifier.weight(1f),
                    )
                    GroupTypeOptionCard(
                        selected = groupType == "PRIVATE",
                        title = "Nhóm Riêng tư",
                        subtitle = "Ẩn khỏi tìm kiếm. Chỉ vào qua lời mời, link hoặc QR nhóm; hỗ trợ Chat & Kỷ niệm kín.",
                        icon = Icons.Default.Lock,
                        onClick = {
                            haptics.onSegmentTick()
                            groupType = "PRIVATE"
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            if (name.trim().isEmpty()) {
                                diagnosticError = com.soullink.android.ui.diagnostic.diagnosticError(
                                    featureName = "Groups_Create",
                                    reason = "ValidationError (Empty Name)",
                                    endpointOrSource = "CreateGroupDialog",
                                    rawDetail = "Vui lòng nhập tên nhóm",
                                )
                                return@Button
                            }
                            scope.launch {
                                isSubmitting = true
                                diagnosticError = null
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        engine.createGroup(
                                            name = name.trim(),
                                            description = description.trim(),
                                            groupType = groupType,
                                        ).toUiModel()
                                    }
                                }
                                isSubmitting = false
                                res.onSuccess { created ->
                                    haptics.onPinUnlockSuccess()
                                    onGroupCreated(created)
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    val baseUrl = withContext(Dispatchers.IO) {
                                        runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                    }
                                    diagnosticError = err.toDiagnosticError(
                                        featureName = "Groups_Create",
                                        endpointOrSource = "$baseUrl/api/v1/groups",
                                    )
                                }
                            }
                        },
                        enabled = !isSubmitting && name.isNotBlank(),
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isSubmitting) "Đang tạo..." else "Tạo nhóm")
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupTypeOptionCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class GroupInviteJoinMode {
    QR_SCAN,
    CODE_INPUT,
}

@Composable
internal fun JoinGroupByInviteDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onJoined: (GroupSummaryUiModel) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(GroupInviteJoinMode.CODE_INPUT) }
    var inviteInput by remember { mutableStateOf("") }
    var isJoining by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var scanAttemptCounter by remember { mutableIntStateOf(0) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    fun submitInvite(raw: String, onResetQrLock: () -> Unit = {}) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || isJoining) return
        scope.launch {
            isJoining = true
            diagnosticError = null
            val res = withContext(Dispatchers.IO) {
                runCatching { engine.joinGroupByInvite(cleaned).toUiModel() }
            }
            isJoining = false
            res.onSuccess { joined ->
                haptics.onPinUnlockSuccess()
                onJoined(joined)
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Groups_JoinByInvite",
                    endpointOrSource = "$baseUrl/api/v1/groups/join-invite",
                )
                onResetQrLock()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isJoining) onDismiss() },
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
                    Text(
                        text = "Vào nhóm bằng Mã mời / QR",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(
                        onClick = { if (!isJoining) onDismiss() },
                        enabled = !isJoining,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == GroupInviteJoinMode.CODE_INPUT,
                        onClick = {
                            if (!isJoining) {
                                haptics.onSegmentTick()
                                mode = GroupInviteJoinMode.CODE_INPUT
                                diagnosticError = null
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Nhập mã / Link") },
                    )
                    FilterChip(
                        selected = mode == GroupInviteJoinMode.QR_SCAN,
                        onClick = {
                            if (!isJoining) {
                                haptics.onSegmentTick()
                                mode = GroupInviteJoinMode.QR_SCAN
                                diagnosticError = null
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Quét QR nhóm") },
                    )
                }

                if (mode == GroupInviteJoinMode.QR_SCAN) {
                    if (!hasCameraPermission) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Cần quyền Camera để quét mã QR mời vào nhóm.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    } else {
                        GroupQrCameraPreview(
                            scanResetKey = scanAttemptCounter,
                            isPaused = isJoining,
                            onQrDetected = { rawQr ->
                                haptics.onSegmentTick()
                                submitInvite(rawQr) { scanAttemptCounter += 1 }
                            },
                            onCameraError = { msg ->
                                diagnosticError = com.soullink.android.ui.diagnostic.diagnosticError(
                                    featureName = "Groups_QrScanner",
                                    reason = "CameraX BarcodeException",
                                    endpointOrSource = "GroupQrCameraPreview",
                                    rawDetail = msg,
                                )
                            },
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = inviteInput,
                        onValueChange = { inviteInput = it },
                        label = { Text("Mã mời hoặc Link nhóm") },
                        placeholder = { Text("Ví dụ: AB7K9P2M hoặc soullink://group/join/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { submitInvite(inviteInput) },
                        enabled = !isJoining && inviteInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isJoining) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isJoining) "Đang tham gia..." else "Tham gia nhóm")
                    }
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private enum class GroupDetailSection {
    POSTS,
    CHAT,
}

@Composable
internal fun GroupDetailScreen(
    group: GroupSummaryUiModel,
    engine: SoulLinkEngine,
    currentUserId: String,
    imageLoader: ImageLoader,
    bottomBarClearance: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onGroupUpdated: (GroupSummaryUiModel) -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val appMediaScope = remember(context) { SoulLinkApplication.getMediaScope(context) }

    var section by rememberSaveable(group.id) {
        mutableStateOf(GroupDetailSection.POSTS)
    }
    var entries by remember(group.id) {
        mutableStateOf<ImmutableList<GroupFeedEntryUiModel>>(persistentListOf())
    }
    var isLoadingEntries by remember(group.id) { mutableStateOf(group.isMember) }
    var isJoiningGroup by remember(group.id) { mutableStateOf(false) }
    var draftContent by rememberSaveable(group.id) { mutableStateOf("") }
    var chatDraft by rememberSaveable(group.id) { mutableStateOf("") }
    var editingMedia by rememberSaveable(group.id, stateSaver = MediaFilterDraftSaver) {
        mutableStateOf<MediaFilterDraft?>(null)
    }
    var selectedMedia by rememberSaveable(group.id, stateSaver = MediaFilterDraftSaver) {
        mutableStateOf<MediaFilterDraft?>(null)
    }
    var selectedFilter by rememberSaveable(group.id) { mutableStateOf(SoulLinkFilterPreset.ORIGINAL) }
    val groupPublishState by MediaTaskCoordinator.groupPublishStateFlow(group.id).collectAsState()
    val globalUploadState by MediaTaskCoordinator.globalUploadState.collectAsState()
    val isPublishing = groupPublishState.isPublishing
    val publishButtonLabel = groupPublishState.publishButtonLabel
    val publishProgress = groupPublishState.publishProgress
    var localStatusMessage by remember { mutableStateOf<String?>(null) }
    val statusMessage = groupPublishState.statusMessage ?: localStatusMessage
    var isSendingChat by remember { mutableStateOf(false) }
    var localDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    val diagnosticError = groupPublishState.diagnosticError ?: localDiagnosticError

    LaunchedEffect(groupPublishState.createdEntry, groupPublishState.resultConsumed) {
        val created = groupPublishState.createdEntry
        if (created != null && !groupPublishState.resultConsumed) {
            MediaTaskCoordinator.consumeGroupPublishResult(group.id)
            entries = (listOf(created) + entries.filterNot { it.id == created.id }).toImmutableList()
            draftContent = ""
            selectedMedia = null
            selectedFilter = SoulLinkFilterPreset.ORIGINAL
            localStatusMessage = null
            localDiagnosticError = null
        }
    }

    LaunchedEffect(globalUploadState) {
        val current = globalUploadState
        if (current is GlobalVideoUploadState.Success &&
            current.kind == BackgroundMediaJobKind.GROUP_POST &&
            current.groupId == group.id
        ) {
            val created = current.createdGroupEntry
            if (created != null) {
                entries = (listOf(created) + entries.filterNot { it.id == created.id }).toImmutableList()
            }
            localStatusMessage = null
            localDiagnosticError = null
            haptics.onPinUnlockSuccess()
        }
    }

    var showShareInviteSheet by rememberSaveable(group.id) { mutableStateOf(false) }
    var showMembersDialog by rememberSaveable(group.id) { mutableStateOf(false) }
    var viewerTarget by remember { mutableStateOf<GroupImageViewerTarget?>(null) }
    var commentingEntry by remember { mutableStateOf<GroupFeedEntryUiModel?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            editingMedia = MediaFilterDraft.Photo(uri)
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            localStatusMessage = null
            localDiagnosticError = null
            editingMedia = MediaFilterDraft.Video(uri)
            appMediaScope.launch {
                runCatching {
                    VideoProcessor.inspectVideoFast(context, uri)
                }.onFailure { err ->
                    if (editingMedia?.uri == uri || selectedMedia?.uri == uri) {
                        editingMedia = null
                        selectedMedia = null
                        haptics.onPinUnlockError()
                        localDiagnosticError = err.toDiagnosticError(
                            featureName = "Upload_Video_Group",
                            endpointOrSource = "VideoProcessor.inspectVideoFast($uri)",
                        )
                    }
                }
            }
        }
    }

    suspend fun refreshGroupFeed(showSpinner: Boolean = false) {
        if (!group.isMember) {
            isLoadingEntries = false
            return
        }
        if (showSpinner) isLoadingEntries = true
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.fetchGroupFeed(group.id).map { it.toUiModel() }.toImmutableList() }
        }
        res.onSuccess {
            entries = it
            if (localDiagnosticError?.featureName == "Groups_Feed") {
                localDiagnosticError = null
            }
        }.onFailure { err ->
            if (showSpinner) {
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                localDiagnosticError = err.toDiagnosticError(
                    featureName = "Groups_Feed",
                    endpointOrSource = "$baseUrl/api/v1/groups/${group.id}/feed",
                )
            }
        }
        if (showSpinner) isLoadingEntries = false
    }

    LaunchedEffect(group.id, group.isMember) {
        if (!group.isMember) {
            isLoadingEntries = false
            return@LaunchedEffect
        }
        refreshGroupFeed(showSpinner = true)
        while (true) {
            delay(5000)
            if (!isPublishing && !isSendingChat) {
                refreshGroupFeed(showSpinner = false)
            }
        }
    }

    fun publishGroupPost() {
        val text = draftContent.trim()
        val media = selectedMedia
        if (text.isEmpty() && media == null) return
        localStatusMessage = null
        localDiagnosticError = null
        if (media is MediaFilterDraft.Video) {
            val chosenFilter = selectedFilter
            val dedupKey = "group|${group.id}|${media.uri}|${text.hashCode()}|${chosenFilter.id}"
            val taskId = UUID.randomUUID().toString()
            val enqueued = MediaTaskCoordinator.enqueueBackgroundVideoJob(
                context = context,
                request = BackgroundMediaUploadRequest(
                    taskId = taskId,
                    dedupKey = dedupKey,
                    uniqueWorkName = "soullink_bg_group_${dedupKey.hashCode()}",
                    kind = BackgroundMediaJobKind.GROUP_POST,
                    title = "video nhóm",
                    sourceUri = media.uri,
                    isVideo = true,
                    textContent = text,
                    filter = chosenFilter,
                    videoEditSpec = VideoEditSpec(filter = chosenFilter),
                    groupId = group.id,
                ),
            )
            draftContent = ""
            selectedMedia = null
            selectedFilter = SoulLinkFilterPreset.ORIGINAL
            editingMedia = null
            if (enqueued) {
                haptics.onPinUnlockSuccess()
            }
            return
        }
        MediaTaskCoordinator.startGroupPostPublish(
            context = context,
            engine = engine,
            groupId = group.id,
            text = text,
            media = media,
            filter = selectedFilter,
            onCompletedHaptic = { haptics.onPinUnlockSuccess() },
            onFailedHaptic = { haptics.onPinUnlockError() },
        )
    }

    fun sendGroupChatMessage() {
        val text = chatDraft.trim()
        if (text.isEmpty() || isSendingChat) return
        scope.launch {
            isSendingChat = true
            localStatusMessage = null
            localDiagnosticError = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    engine.createGroupEntry(
                        groupId = group.id,
                        entryKind = "CHAT",
                        content = text,
                        imageUrls = emptyList(),
                        videoUrl = null,
                        videoThumbnailUrl = null,
                    ).toUiModel()
                }
            }
            res.onSuccess { created ->
                entries = (listOf(created) + entries).toImmutableList()
                chatDraft = ""
                haptics.onPinUnlockSuccess()
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                localDiagnosticError = err.toDiagnosticError(
                    featureName = "Groups_Chat",
                    endpointOrSource = "$baseUrl/api/v1/groups/${group.id}/entries",
                )
            }
            isSendingChat = false
        }
    }

    val postEntries = remember(entries, group.isPrivateGroup) {
        if (group.isPrivateGroup) {
            entries.filter { !it.entryKind.equals("CHAT", ignoreCase = true) }.toImmutableList()
        } else {
            entries
        }
    }
    val chatEntries = remember(entries) {
        entries.filter { it.entryKind.equals("CHAT", ignoreCase = true) }.toImmutableList()
    }

    val motionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(motionState, scope)

    Column(modifier = Modifier.fillMaxSize()) {
        LiquidTopAppBar(
            applyStatusBarPadding = true,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại danh sách nhóm",
                    )
                }
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    GroupTypeBadge(isPrivate = group.isPrivateGroup)
                }
            },
            subtitle = {
                Text(
                    text = "${group.membersCount} thành viên",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            actions = {
                if (group.isMember) {
                    IconButton(onClick = {
                        haptics.onSegmentTick()
                        showMembersDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.Group,
                            contentDescription = "Thành viên nhóm",
                        )
                    }
                    IconButton(onClick = {
                        haptics.onSegmentTick()
                        showShareInviteSheet = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = "Mời thành viên / Chia sẻ QR nhóm",
                        )
                    }
                }
            },
        )

        if (diagnosticError != null && !diagnosticError.isSessionExpiredBanner() && group.isMember) {
            InlineErrorDiagnosticText(
                error = diagnosticError,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (!group.isMember) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    motionState = motionState,
                    pressScaleEnabled = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Groups,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        if (group.description.isNotBlank()) {
                            Text(
                                text = group.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Text(
                            text = "${group.membersCount} thành viên · Nhóm Cộng đồng",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        InlineErrorDiagnosticText(
                            error = diagnosticError,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!statusMessage.isNullOrBlank()) {
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Button(
                            onClick = {
                                if (isJoiningGroup) return@Button
                                scope.launch {
                                    isJoiningGroup = true
                                    localStatusMessage = null
                                    localDiagnosticError = null
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching { engine.joinCommunityGroup(group.id).toUiModel() }
                                    }
                                    res.onSuccess { joined ->
                                        haptics.onPinUnlockSuccess()
                                        onGroupUpdated(joined)
                                    }.onFailure { err ->
                                        haptics.onPinUnlockError()
                                        val baseUrl = withContext(Dispatchers.IO) {
                                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                        }
                                        localDiagnosticError = err.toDiagnosticError(
                                            featureName = "Groups_Join",
                                            endpointOrSource = "$baseUrl/api/v1/groups/${group.id}/join",
                                        )
                                    }
                                    isJoiningGroup = false
                                }
                            },
                            enabled = !isJoiningGroup,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isJoiningGroup) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (isJoiningGroup) "Đang tham gia..." else "Tham gia nhóm cộng đồng")
                        }
                    }
                }
            }
            return@Column
        }

        if (group.isPrivateGroup) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = section == GroupDetailSection.POSTS,
                    onClick = {
                        haptics.onSegmentTick()
                        section = GroupDetailSection.POSTS
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text("Bài viết & Kỷ niệm (${postEntries.size})") },
                )
                FilterChip(
                    selected = section == GroupDetailSection.CHAT,
                    onClick = {
                        haptics.onSegmentTick()
                        section = GroupDetailSection.CHAT
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text("Chat nhóm (${chatEntries.size})") },
                )
            }
        }

        if (group.isPrivateGroup && section == GroupDetailSection.CHAT) {
            // Private Group Chat space
            LazyColumn(
                reverseLayout = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = chatEntries,
                    key = { it.id },
                    contentType = { "group_chat_bubble" },
                ) { msg ->
                    val isMine = msg.authorId.equals(currentUserId, ignoreCase = true)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            color = if (isMine) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(0.82f),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (!isMine) {
                                    Text(
                                        text = msg.authorDisplayName.ifBlank { msg.authorUsername },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = uniffi.soullink_core.formatRelativeTimeViShared(msg.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = bottomBarClearance + 10.dp)
                    .imePadding(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = chatDraft,
                    onValueChange = { chatDraft = it },
                    placeholder = { Text("Nhắn tin vào nhóm riêng tư...") },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(
                    onClick = { sendGroupChatMessage() },
                    enabled = !isSendingChat && chatDraft.isNotBlank(),
                    modifier = Modifier.size(46.dp),
                ) {
                    if (isSendingChat) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Gửi tin nhắn nhóm",
                        )
                    }
                }
            }
        } else {
            // Group Feed / Discussion Posts
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .liquidGlassScrollMotion(scrollConnection),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = bottomBarClearance + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (globalUploadState !is GlobalVideoUploadState.Idle) {
                    item(key = "group_global_upload_banner", contentType = "global_upload_banner") {
                        GlobalVideoUploadBanner(
                            state = globalUploadState,
                            motionState = motionState,
                            onRetry = {
                                haptics.onSegmentTick()
                                MediaTaskCoordinator.retryFailedBackgroundJob(context)
                            },
                            onCancelOrDismiss = {
                                haptics.onSegmentTick()
                                MediaTaskCoordinator.cancelOrDismissGlobalUpload(context)
                            },
                        )
                    }
                }
                item(key = "group_composer", contentType = "composer") {
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        motionState = motionState,
                        pressScaleEnabled = false,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = draftContent,
                                onValueChange = { draftContent = it },
                                placeholder = {
                                    Text(
                                        if (group.isPrivateGroup) {
                                            "Chia sẻ kỷ niệm hoặc thảo luận nội bộ..."
                                        } else {
                                            "Đăng bài thảo luận cùng cộng đồng..."
                                        }
                                    )
                                },
                                maxLines = 4,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            AnimatedVisibility(visible = selectedMedia != null) {
                                val activeMedia = selectedMedia
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = if (activeMedia?.isVideo == true) {
                                                "Video · Bộ lọc: ${selectedFilter.label}"
                                            } else {
                                                "Ảnh · Bộ lọc: ${selectedFilter.label}"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = {
                                                selectedMedia = null
                                                selectedFilter = SoulLinkFilterPreset.ORIGINAL
                                            },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Gỡ media",
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            if (isPublishing) {
                                val progressValue = publishProgress
                                if (progressValue != null) {
                                    LinearProgressIndicator(
                                        progress = { progressValue.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                            if (!statusMessage.isNullOrBlank()) {
                                Text(
                                    text = statusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !isPublishing,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PhotoLibrary,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Ảnh", style = MaterialTheme.typography.labelMedium)
                                }

                                OutlinedButton(
                                    onClick = {
                                        videoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    enabled = !isPublishing,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VideoLibrary,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Video", style = MaterialTheme.typography.labelMedium)
                                }

                                Button(
                                    onClick = { publishGroupPost() },
                                    enabled = !isPublishing && (draftContent.isNotBlank() || selectedMedia != null),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isPublishing) (publishButtonLabel ?: "Đang đăng...") else "Đăng bài",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLoadingEntries) {
                    item(key = "group_loading", contentType = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (postEntries.isEmpty()) {
                    item(key = "group_empty", contentType = "empty") {
                        LiquidGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            motionState = motionState,
                        ) {
                            Text(
                                text = "Chưa có bài viết nào trong nhóm. Hãy đăng bài đầu tiên hoặc mời bạn bè tham gia!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                            )
                        }
                    }
                } else {
                    items(
                        items = postEntries,
                        key = { it.id },
                        contentType = { "group_post" },
                    ) { entry ->
                        GroupFeedPostCard(
                            entry = entry,
                            engine = engine,
                            imageLoader = imageLoader,
                            motionState = motionState,
                            onImageClick = { idx ->
                                haptics.onSegmentTick()
                                viewerTarget = GroupImageViewerTarget(
                                    post = entry.toFeedPostUiModel(),
                                    initialIndex = idx,
                                )
                            },
                            onOpenComments = {
                                haptics.onSegmentTick()
                                commentingEntry = entry
                            },
                            onAuthorClick = onOpenUserProfile,
                        )
                    }
                }
            }
        }
    }

    editingMedia?.let { draftToEdit ->
        MediaFilterEditorDialog(
            draft = draftToEdit,
            engine = engine,
            confirmLabel = "Chọn",
            initialFilter = if (selectedMedia?.uri == draftToEdit.uri) {
                selectedFilter
            } else {
                SoulLinkFilterPreset.ORIGINAL
            },
            onDismiss = { editingMedia = null },
            onConfirm = { chosenFilter ->
                selectedMedia = draftToEdit
                selectedFilter = chosenFilter
                editingMedia = null
            },
        )
    }

    viewerTarget?.let { target ->
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { viewerTarget = null },
        )
    }

    commentingEntry?.let { activeEntry ->
        CommentsBottomSheet(
            post = activeEntry.toFeedPostUiModel(),
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { commentingEntry = null },
            onAuthorClick = { uid ->
                commentingEntry = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                entries = entries.map { item ->
                    if (item.id == activeEntry.id) {
                        val updated = item.copy(commentsCount = item.commentsCount + 1)
                        commentingEntry = updated
                        updated
                    } else {
                        item
                    }
                }.toImmutableList()
            },
            onFetchComments = {
                engine.fetchGroupEntryComments(group.id, activeEntry.id)
                    .map { it.toUiModel() }
                    .toImmutableList()
            },
            onCreateComment = { text ->
                engine.createGroupEntryComment(group.id, activeEntry.id, text).toUiModel()
            },
        )
    }

    if (showShareInviteSheet) {
        ShareGroupInviteBottomSheet(
            group = group,
            onDismiss = { showShareInviteSheet = false },
        )
    }

    if (showMembersDialog) {
        GroupMembersDialog(
            group = group,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { showMembersDialog = false },
            onMemberInvited = {
                onGroupUpdated(group.copy(membersCount = group.membersCount + 1))
            },
        )
    }
}

@Composable
private fun GroupFeedPostCard(
    entry: GroupFeedEntryUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    onImageClick: (Int) -> Unit,
    onOpenComments: () -> Unit,
    onAuthorClick: (String) -> Unit = {},
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        motionState = motionState,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = entry.authorId.isNotBlank()) {
                            onAuthorClick(entry.authorId)
                        },
                ) {
                    FeedAuthorAvatar(
                        avatarUrl = entry.authorAvatarUrl,
                        displayName = entry.authorDisplayName.ifBlank { entry.authorUsername },
                        imageLoader = imageLoader,
                        sizeDp = 38,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = entry.authorDisplayName.ifBlank { entry.authorUsername },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(enabled = entry.authorId.isNotBlank()) {
                                    onAuthorClick(entry.authorId)
                                },
                        )
                        if (entry.authorIsVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                    }
                    Text(
                        text = "@${entry.authorUsername} · ${uniffi.soullink_core.formatRelativeTimeViShared(entry.createdAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (entry.content.isNotBlank()) {
                Text(
                    text = entry.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            when (entry.imageUrls.size) {
                0 -> Unit
                1 -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Image) { onImageClick(0) },
                    ) {
                        AsyncImage(
                            model = resolveFeedImageModel(entry.imageUrls[0]),
                            imageLoader = imageLoader,
                            contentDescription = "Ảnh bài viết nhóm",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                else -> {
                    val pagerState = rememberPagerState(pageCount = { entry.imageUrls.size })
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            AsyncImage(
                                model = resolveFeedImageModel(entry.imageUrls[page]),
                                imageLoader = imageLoader,
                                contentDescription = "Ảnh bài viết nhóm ${page + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(role = Role.Image) { onImageClick(page) },
                            )
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1}/${entry.imageUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (!entry.videoUrl.isNullOrBlank()) {
                SoulLinkVideoPlayerCard(
                    videoUrl = entry.videoUrl,
                    thumbnailMediaId = entry.videoThumbnailMediaId,
                    engine = engine,
                    cachePartition = com.soullink.android.ui.media.MediaCachePartition.FEED,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = onOpenComments)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = "Bình luận",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${entry.commentsCount} bình luận",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareGroupInviteBottomSheet(
    group: GroupSummaryUiModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    val inviteLink = "soullink://group/join/${group.inviteCode}"
    val qrBitmap by produceState<Bitmap?>(initialValue = null, inviteLink) {
        value = withContext(Dispatchers.Default) {
            runCatching { QrCodeGenerator.renderToBitmap(inviteLink, pixelSize = 720) }.getOrNull()
        }
    }
    var isSavingQr by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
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
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Mời vào nhóm qua QR / Link",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                }
            }

            Surface(
                color = Color.White,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val resolvedQrBitmap = qrBitmap
                    if (resolvedQrBitmap != null) {
                        Image(
                            bitmap = resolvedQrBitmap.asImageBitmap(),
                            contentDescription = "QR mời nhóm ${group.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(200.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier.size(200.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.dp)
                        }
                    }
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF111827),
                    )
                    Text(
                        text = "Mã mời: ${group.inviteCode}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4F46E5),
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    val bmp = qrBitmap ?: return@OutlinedButton
                    if (isSavingQr) return@OutlinedButton
                    haptics.onSegmentTick()
                    scope.launch {
                        isSavingQr = true
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                saveGroupQrToGallery(context, baos.toByteArray(), group.inviteCode)
                            }
                        }
                        saved.onSuccess {
                            haptics.onPinUnlockSuccess()
                            feedback = "Đã lưu mã QR nhóm vào Thư viện"
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            feedback = err.message ?: "Không thể lưu ảnh QR"
                        }
                        isSavingQr = false
                    }
                },
                enabled = qrBitmap != null && !isSavingQr,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isSavingQr) "Đang lưu QR..." else "Lưu ảnh QR nhóm")
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Link mời tham gia nhóm",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = inviteLink,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("DoffZuck Group Invite", inviteLink))
                        haptics.onPinUnlockSuccess()
                        feedback = "Đã sao chép link mời: $inviteLink"
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sao chép link")
                }
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_TEXT,
                                "Tham gia nhóm \"${group.name}\" trên DoffZuck: $inviteLink (Mã: ${group.inviteCode})",
                            )
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Mời tham gia nhóm DoffZuck"))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chia sẻ")
                }
            }

            feedback?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun GroupMembersDialog(
    group: GroupSummaryUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onMemberInvited: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var members by remember(group.id) {
        mutableStateOf<ImmutableList<GroupMemberUiModel>>(persistentListOf())
    }
    var isLoading by remember(group.id) { mutableStateOf(true) }
    var inviteUsername by remember { mutableStateOf("") }
    var isInviting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(group.id) {
        isLoading = true
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.fetchGroupMembers(group.id).map { it.toUiModel() }.toImmutableList() }
        }
        res.onSuccess { members = it }
            .onFailure { err ->
                if (!err.isSessionExpiredError()) {
                    feedback = err.message
                }
            }
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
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
                    Text(
                        text = "Thành viên (${members.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                // Direct member invite row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = inviteUsername,
                        onValueChange = { inviteUsername = it },
                        placeholder = { Text("Mời theo @username...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val target = inviteUsername.trim()
                            if (target.isEmpty() || isInviting) return@Button
                            scope.launch {
                                isInviting = true
                                feedback = null
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        engine.inviteGroupMember(group.id, target).toUiModel()
                                    }
                                }
                                isInviting = false
                                res.onSuccess { added ->
                                    haptics.onPinUnlockSuccess()
                                    if (members.none { it.userId == added.userId }) {
                                        members = (members + added).toImmutableList()
                                        onMemberInvited()
                                    }
                                    inviteUsername = ""
                                    feedback = "Đã thêm @${added.username} vào nhóm"
                                }.onFailure { err ->
                                    if (!err.isSessionExpiredError()) {
                                        haptics.onPinUnlockError()
                                        feedback = err.message ?: "Không thể mời thành viên"
                                    }
                                }
                            }
                        },
                        enabled = !isInviting && inviteUsername.isNotBlank(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Mời")
                    }
                }

                feedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                IosDivider()

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = members,
                            key = { it.userId },
                        ) { member ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = member.avatarUrl,
                                    displayName = member.displayName.ifBlank { member.username },
                                    imageLoader = imageLoader,
                                    sizeDp = 38,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = member.displayName.ifBlank { member.username },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (member.isVerifiedRealUser) {
                                            VerifiedRealUserBadge(compact = true)
                                        }
                                    }
                                    Text(
                                        text = "@${member.username}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val roleText = when (member.role.uppercase()) {
                                    "OWNER" -> "Chủ nhóm"
                                    "ADMIN" -> "Quản trị"
                                    else -> "Thành viên"
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = roleText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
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

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun GroupQrCameraPreview(
    scanResetKey: Int,
    isPaused: Boolean,
    onQrDetected: (String) -> Unit,
    onCameraError: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val handlingQr = remember(scanResetKey) { AtomicBoolean(false) }

    DisposableEffect(lifecycleOwner, scanResetKey) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val scannerOptions = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = BarcodeScanning.getClient(scannerOptions)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null

        cameraProviderFuture.addListener(
            {
                runCatching {
                    val cameraProvider = cameraProviderFuture.get()
                    boundProvider = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        val mediaImage = imageProxy.image
                        if (mediaImage == null || isPaused || handlingQr.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees,
                        )
                        scanner.process(inputImage)
                            .addOnSuccessListener { barcodes ->
                                val rawValue = barcodes
                                    .firstOrNull { !it.rawValue.isNullOrBlank() }
                                    ?.rawValue
                                    ?.trim()
                                if (!rawValue.isNullOrEmpty() && handlingQr.compareAndSet(false, true)) {
                                    mainExecutor.execute { onQrDetected(rawValue) }
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }

                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageAnalysis,
                    )
                }.onFailure { err ->
                    onCameraError("Không thể mở camera: ${err.message ?: "lỗi thiết bị"}")
                }
            },
            mainExecutor,
        )

        onDispose {
            runCatching { boundProvider?.unbindAll() }
            runCatching { scanner.close() }
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .size(164.dp)
                .border(
                    width = 2.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                ),
        )
    }
}

private fun saveGroupQrToGallery(context: Context, pngBytes: ByteArray, inviteCode: String) {
    val safeCode = inviteCode.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "group" }
    val filename = "SoulLink_Group_${safeCode}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SoulLink")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Không thể tạo tệp ảnh QR trong Thư viện")

    try {
        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(pngBytes)
            stream.flush()
        } ?: error("Không thể ghi dữ liệu ảnh QR")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
