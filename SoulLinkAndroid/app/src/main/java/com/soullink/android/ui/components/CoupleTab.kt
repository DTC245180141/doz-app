package com.soullink.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.model.AnniversaryUiModel
import com.soullink.android.ui.model.CoupleDashboardUiState
import com.soullink.android.ui.model.CoupleMilestoneUiModel
import com.soullink.android.ui.model.JournalMemoryUiModel
import com.soullink.android.ui.model.MoodPresetUiModel
import com.soullink.android.ui.model.MoodUiModel
import com.soullink.android.ui.model.toUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.soullink.android.ui.theme.CouplePalette
import com.soullink.android.ui.theme.CoupleThemeAccent
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.ThemeModePreference
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLifecycleAwareLoopFloat
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import com.soullink.android.widget.requestPinLoveCounterWidget
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

private val AccentOptions: ImmutableList<CoupleThemeAccent> =
    CoupleThemeAccent.entries.toImmutableList()

private val ThemeModes: ImmutableList<ThemeModePreference> =
    ThemeModePreference.entries.toImmutableList()

/**
 * 120 FPS Couple Mode dashboard:
 * - Zero Modifier.blur() anywhere in scrollable containers.
 * - Heartbeat, live mood presence halo, and orbital wave are evaluated strictly in the Draw phase
 *   via `Modifier.graphicsLayer { ... }` and `Modifier.drawWithCache { ... }` to skip Composition.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoupleTabContent(
    stateViewModel: SoulLinkStateViewModel,
    dashboard: CoupleDashboardUiState,
    contentPadding: PaddingValues,
    coupleAccent: CoupleThemeAccent,
    themeMode: ThemeModePreference,
    dynamicColorEnabled: Boolean,
    onSelectMood: (MoodPresetUiModel) -> Unit,
    onSelectAccent: (CoupleThemeAccent) -> Unit,
    onSelectThemeMode: (ThemeModePreference) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onOpenPairByCodeDialog: () -> Unit = {},
    onFindInFriendsTab: () -> Unit = {},
    onOpenPartnerChat: () -> Unit = {},
    onOpenAlbumMemories: () -> Unit = {},
    memories: ImmutableList<JournalMemoryUiModel> = persistentListOf(),
    currentUserId: String = "",
    onMarryCouple: suspend (password: String?, pinVerified: Boolean, requirePartnerConfirm: Boolean) -> Result<String?> = { _, _, _ -> Result.success(null) },
    onRequestBreakup: suspend () -> Result<String?> = { Result.success(null) },
    onConfirmPermanentBreakup: suspend (cancel: Boolean) -> Result<String?> = { Result.success(null) },
    onReuniteCouple: suspend () -> Result<String?> = { Result.success(null) },
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val scope = rememberCoroutineScope()
    val scrollMotionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(scrollMotionState, scope)

    val coupleListState = rememberLazyListState(
        initialFirstVisibleItemIndex = stateViewModel.coupleScrollIndex,
        initialFirstVisibleItemScrollOffset = stateViewModel.coupleScrollOffset,
    )
    LaunchedEffect(coupleListState) {
        snapshotFlow {
            coupleListState.firstVisibleItemIndex to coupleListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (idx, offset) ->
                stateViewModel.updateCoupleScroll(idx, offset)
            }
    }

    var showMarryDialog by rememberSaveable { mutableStateOf(false) }
    var showBreakupConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showTerminateConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var celebrationTitle by remember { mutableStateOf<String?>(null) }
    var celebrationBody by remember { mutableStateOf<String?>(null) }
    var lifecycleBusy by remember { mutableStateOf(false) }
    var lifecycleDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    // Cột mốc vừa mở khóa do Rust Core tính toán & đánh dấu hiển thị một lần
    val pendingCelebration by stateViewModel.pendingCelebration.collectAsStateWithLifecycle()

    // Sử dụng animation nhận biết vòng đời ON_STOP/ON_START và đọc State<Float> chỉ trong pha Draw (0 recomposition)
    val heartPulse = rememberLifecycleAwareLoopFloat(
        initialValue = 1f,
        targetValue = 1.16f,
        durationMillis = 720,
        easing = FastOutSlowInEasing,
        repeatMode = RepeatMode.Reverse,
    )
    val auraPhase = rememberLifecycleAwareLoopFloat(
        initialValue = 0f,
        targetValue = 1f,
        durationMillis = 1800,
        easing = FastOutSlowInEasing,
        repeatMode = RepeatMode.Reverse,
    )

    LazyColumn(
        state = coupleListState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .liquidGlassScrollMotion(scrollConnection),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (stateViewModel.coupleDiagnosticError != null) {
            item(key = "couple_diagnostic_error", contentType = "diagnostic_error") {
                InlineErrorDiagnosticText(
                    error = stateViewModel.coupleDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "love_counter_hero", contentType = "love_counter_hero") {
            LoveCounterHeroCard(
                dashboard = dashboard,
                palette = palette,
                heartPulse = heartPulse,
                auraPhase = auraPhase,
                motionState = scrollMotionState,
                onTapHeart = { haptics.onHeartReaction(liked = true) },
                onPairByCodeOrId = {
                    haptics.onSegmentTick()
                    onOpenPairByCodeDialog()
                },
                onFindInFriends = {
                    haptics.onSegmentTick()
                    onFindInFriendsTab()
                },
                onOpenPartnerChat = {
                    haptics.onSegmentTick()
                    onOpenPartnerChat()
                },
            )
        }

        if (dashboard.isPaired && dashboard.coupleStatus == "BREAKUP_PENDING") {
            item(key = "breakup_recovery_panel", contentType = "breakup_recovery_panel") {
                BreakupRecoveryPanel(
                    dashboard = dashboard,
                    currentUserId = currentUserId,
                    busy = lifecycleBusy,
                    errorText = null,
                    diagnosticError = lifecycleDiagnosticError,
                    motionState = scrollMotionState,
                    onChoosePermanentTerminate = {
                        lifecycleDiagnosticError = null
                        showTerminateConfirmDialog = true
                    },
                    onCancelPermanentTerminate = {
                        scope.launch {
                            lifecycleBusy = true
                            lifecycleDiagnosticError = null
                            val res = onConfirmPermanentBreakup(true)
                            lifecycleBusy = false
                            res.onFailure {
                                lifecycleDiagnosticError = it.toDiagnosticError(
                                    featureName = "Couple_BreakupCancel",
                                    endpointOrSource = "/api/v1/couple/breakup/confirm-delete",
                                )
                            }.onSuccess { msg ->
                                if (!msg.isNullOrBlank()) {
                                    celebrationTitle = "Đã hủy lịch chấm dứt"
                                    celebrationBody = msg
                                }
                            }
                        }
                    },
                    onReuniteClick = {
                        scope.launch {
                            lifecycleBusy = true
                            lifecycleDiagnosticError = null
                            val res = onReuniteCouple()
                            lifecycleBusy = false
                            res.onFailure {
                                lifecycleDiagnosticError = it.toDiagnosticError(
                                    featureName = "Couple_Reunite",
                                    endpointOrSource = "/api/v1/couple/reunite",
                                )
                            }.onSuccess { msg ->
                                if (!msg.isNullOrBlank()) {
                                    celebrationTitle = "💞 Khôi phục Couple"
                                    celebrationBody = msg
                                }
                            }
                        }
                    },
                )
            }
        }

        if (dashboard.isPaired && dashboard.milestones.isNotEmpty()) {
            item(key = "couple_milestones_card", contentType = "milestones_card") {
                CoupleMilestonesCard(
                    dashboard = dashboard,
                    palette = palette,
                    motionState = scrollMotionState,
                )
            }
        }

        item(key = "partner_nickname_card", contentType = "partner_nickname_card") {
            val currentProfile = stateViewModel.profile
            var nicknameInput by rememberSaveable(currentProfile.nicknameForPartner) {
                mutableStateOf(currentProfile.nicknameForPartner)
            }
            var isSavingNickname by remember { mutableStateOf(false) }
            var nicknameFeedback by remember { mutableStateOf<String?>(null) }
            var nicknameFeedbackIsError by remember { mutableStateOf(false) }

            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                motionState = scrollMotionState,
                pressScaleEnabled = false,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = null,
                            tint = palette.heartColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Biệt danh dành cho người thương",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    OutlinedTextField(
                        value = nicknameInput,
                        onValueChange = { nicknameInput = it },
                        label = { Text("Biệt danh dành cho người thương") },
                        placeholder = { Text("Ví dụ: Em yêu, Anh bạn thân...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!nicknameFeedback.isNullOrBlank()) {
                        Text(
                            text = nicknameFeedback.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (nicknameFeedbackIsError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                isSavingNickname = true
                                nicknameFeedback = null
                                val engine = SoulLinkEngineProvider.get(context)
                                val updateRes = withContext(Dispatchers.IO) {
                                    runCatching {
                                        engine.updateMyProfile(
                                            displayName = currentProfile.displayName.ifBlank { currentProfile.username },
                                            bio = currentProfile.bio,
                                            nicknameForPartner = nicknameInput.trim(),
                                            profileTheme = currentProfile.profileTheme,
                                        )
                                    }
                                }
                                updateRes.onSuccess { updatedFromServer ->
                                    stateViewModel.profile = updatedFromServer.toUiModel().copy(
                                        phoneNumber = currentProfile.phoneNumber,
                                        email = currentProfile.email,
                                    )
                                    haptics.onPinUnlockSuccess()
                                    nicknameFeedback = "Đã lưu biệt danh thành công!"
                                    nicknameFeedbackIsError = false
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    nicknameFeedback = err.message ?: "Không thể lưu biệt danh."
                                    nicknameFeedbackIsError = true
                                }
                                isSavingNickname = false
                            }
                        },
                        enabled = !isSavingNickname,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isSavingNickname) "Đang lưu..." else "Lưu biệt danh")
                    }
                }
            }
        }

        item(key = "home_widget_pin_card", contentType = "home_widget_pin_card") {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                motionState = scrollMotionState,
                pressScaleEnabled = false,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Widgets,
                            contentDescription = null,
                            tint = palette.heartColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Widget Đếm ngày yêu trên Màn hình chính",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            val (ok, feedback) = requestPinLoveCounterWidget(context)
                            celebrationTitle = if (ok) "📌 Ghim Widget DoffZuck" else "Hướng dẫn thêm Widget"
                            celebrationBody = feedback
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Widgets,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Thêm Widget ra màn hình chính")
                    }
                }
            }
        }

        item(key = "couple_memories_carousel", contentType = "memories_carousel") {
            SwipeableCoupleMemoryCarousel(
                memories = memories,
                palette = palette,
                onOpenAlbumMemories = onOpenAlbumMemories,
            )
        }

        item(key = "mood_card", contentType = "mood_card") {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                motionState = scrollMotionState,
                pressScaleEnabled = false,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Trạng thái cảm xúc (Mood)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        RealtimeMoodStatusBadge(
                            mood = dashboard.currentMood,
                            onlineColor = palette.onlineBadgeColor,
                            pulseState = auraPhase,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (preset in dashboard.moodPresets) {
                            val selected = dashboard.currentMood?.statusText == preset.label
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptics.onMoodChanged()
                                    onSelectMood(preset)
                                },
                                label = { Text("${preset.emoji} ${preset.label}") },
                            )
                        }
                    }
                }
            }
        }

        item(key = "theme_card", contentType = "theme_card") {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                tintColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f),
                motionState = scrollMotionState,
                pressScaleEnabled = false,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Dynamic Color & Bảng màu Cặp đôi",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Material You Dynamic Color",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Switch(
                            checked = dynamicColorEnabled,
                            onCheckedChange = {
                                haptics.onMoodChanged()
                                onToggleDynamicColor(it)
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Chế độ hiển thị",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mode in ThemeModes) {
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = {
                                    haptics.onSegmentTick()
                                    onSelectThemeMode(mode)
                                },
                                label = { Text(mode.label) },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Màu chủ đạo cặp đôi: ${coupleAccent.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (accent in AccentOptions) {
                            val selected = accent == coupleAccent
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accent.darkPrimary)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        haptics.onSegmentTick()
                                        onSelectAccent(accent)
                                    },
                            )
                        }
                    }
                }
            }
        }

        item(key = "anniv_header", contentType = "section_header") {
            Text(
                text = "Cột mốc & Ngày kỷ niệm",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (dashboard.anniversaries.isEmpty()) {
            item(key = "anniv_empty", contentType = "empty") {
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
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = "Chưa có ngày kỷ niệm nào",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = if (dashboard.isPaired) {
                                "Các cột mốc và ngày đặc biệt từ máy chủ sẽ hiển thị tại đây."
                            } else {
                                "Hãy ghép đôi để cùng nhau lưu giữ và đếm ngược những ngày kỷ niệm."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(
                items = dashboard.anniversaries,
                key = { it.id },
                contentType = { "anniversary_row" },
            ) { anniv ->
                AnniversaryRowCard(item = anniv, motionState = scrollMotionState)
            }
        }

        if (dashboard.isPaired && dashboard.coupleStatus != "BREAKUP_PENDING") {
            item(key = "couple_lifecycle_settings", contentType = "couple_lifecycle_settings") {
                CoupleLifecycleSettingsCard(
                    dashboard = dashboard,
                    currentUserId = currentUserId,
                    busy = lifecycleBusy,
                    motionState = scrollMotionState,
                    onClickMarry = {
                        lifecycleDiagnosticError = null
                        showMarryDialog = true
                    },
                    onClickBreakup = {
                        lifecycleDiagnosticError = null
                        showBreakupConfirmDialog = true
                    },
                )
            }
        }
    }

    if (showMarryDialog) {
        MarryConfirmationDialog(
            busy = lifecycleBusy,
            initialError = null,
            initialDiagnosticError = lifecycleDiagnosticError,
            alreadyConfirmedByMe = dashboard.marriageConfirmedBy.any {
                it.equals(currentUserId, ignoreCase = true)
            },
            onDismiss = { if (!lifecycleBusy) showMarryDialog = false },
            onConfirm = { password, pinVerified, requirePartnerConfirm ->
                scope.launch {
                    lifecycleBusy = true
                    lifecycleDiagnosticError = null
                    val res = onMarryCouple(password, pinVerified, requirePartnerConfirm)
                    lifecycleBusy = false
                    res.onSuccess { msg ->
                        showMarryDialog = false
                        celebrationTitle = "💍 Chúc mừng hạnh phúc trăm năm!"
                        celebrationBody = msg
                            ?: "Thời gian đếm đã ngừng — Toàn bộ lịch sử, album và cột mốc đã được lưu trữ sang chế độ kỷ vật Vợ Chồng."
                    }.onFailure { err ->
                        lifecycleDiagnosticError = err.toDiagnosticError(
                            featureName = "Couple_Marry",
                            endpointOrSource = "/api/v1/couple/marry",
                        )
                    }
                }
            },
        )
    }

    if (showBreakupConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!lifecycleBusy) showBreakupConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.HeartBroken,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Xác nhận chuyển sang Chia tay?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Cặp đôi sẽ chuyển sang trạng thái tạm dừng trong 30 ngày. Sau đó bạn có thể chọn " +
                            "\"Chấm dứt hoàn toàn (xóa sau 3 ngày)\" hoặc \"Quay lại với nhau\" để khôi phục nguyên vẹn toàn bộ ngày yêu và huy hiệu.",
                    )
                    InlineErrorDiagnosticText(
                        error = lifecycleDiagnosticError,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !lifecycleBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                    onClick = {
                        scope.launch {
                            lifecycleBusy = true
                            lifecycleDiagnosticError = null
                            val res = onRequestBreakup()
                            lifecycleBusy = false
                            res.onSuccess { showBreakupConfirmDialog = false }
                                .onFailure { err ->
                                    lifecycleDiagnosticError = err.toDiagnosticError(
                                        featureName = "Couple_Breakup",
                                        endpointOrSource = "/api/v1/couple/breakup",
                                    )
                                }
                        }
                    },
                ) {
                    Text(if (lifecycleBusy) "Đang xử lý..." else "Tạm dừng / Chia tay")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !lifecycleBusy,
                    onClick = { showBreakupConfirmDialog = false },
                ) {
                    Text("Giữ lại")
                }
            },
        )
    }

    if (showTerminateConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!lifecycleBusy) showTerminateConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.HeartBroken,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Chấm dứt hoàn toàn (Xóa sau 3 ngày)?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Nếu xác nhận, hệ thống sẽ đếm ngược 72 giờ (3 ngày). Hết 3 ngày mà không hủy bỏ, " +
                            "toàn bộ số ngày đếm, chuỗi mốc icon, album kỷ niệm và liên kết cặp đôi sẽ bị xóa vĩnh viễn.",
                    )
                    InlineErrorDiagnosticText(
                        error = lifecycleDiagnosticError,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !lifecycleBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                    onClick = {
                        scope.launch {
                            lifecycleBusy = true
                            lifecycleDiagnosticError = null
                            val res = onConfirmPermanentBreakup(false)
                            lifecycleBusy = false
                            res.onSuccess { showTerminateConfirmDialog = false }
                                .onFailure { err ->
                                    lifecycleDiagnosticError = err.toDiagnosticError(
                                        featureName = "Couple_BreakupConfirmDelete",
                                        endpointOrSource = "/api/v1/couple/breakup/confirm-delete",
                                    )
                                }
                        }
                    },
                ) {
                    Text(if (lifecycleBusy) "Đang đặt lịch..." else "Xác nhận xóa sau 3 ngày")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !lifecycleBusy,
                    onClick = { showTerminateConfirmDialog = false },
                ) {
                    Text("Quay lại")
                }
            },
        )
    }

    val activeMilestoneCelebration = pendingCelebration
    val activeAlertTitle = activeMilestoneCelebration?.headline ?: celebrationTitle
    val activeAlertBody = activeMilestoneCelebration?.body ?: celebrationBody
    if (!activeAlertTitle.isNullOrBlank() && !activeAlertBody.isNullOrBlank()) {
        val dismissCelebration = {
            if (activeMilestoneCelebration != null) {
                stateViewModel.dismissMilestoneCelebration(activeMilestoneCelebration.milestoneDays)
            } else {
                celebrationTitle = null
                celebrationBody = null
            }
        }
        AlertDialog(
            onDismissRequest = dismissCelebration,
            icon = {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = palette.heartColor,
                )
            },
            title = { Text(activeAlertTitle, fontWeight = FontWeight.Bold) },
            text = { Text(activeAlertBody) },
            confirmButton = {
                Button(onClick = dismissCelebration) {
                    Text("Tuyệt vời")
                }
            },
        )
    }
}

@Composable
private fun LoveCounterHeroCard(
    dashboard: CoupleDashboardUiState,
    palette: CouplePalette,
    heartPulse: State<Float>,
    auraPhase: State<Float>,
    motionState: LiquidGlassMotionState,
    onTapHeart: () -> Unit,
    onPairByCodeOrId: () -> Unit,
    onFindInFriends: () -> Unit,
    onOpenPartnerChat: () -> Unit,
) {
    val isPaired = dashboard.isPaired
    val daysCount = dashboard.loveDaysCount
    val partnerName = dashboard.partnerName
    val currentMood = dashboard.currentMood
    val isMarried = dashboard.coupleStatus == "MARRIED"
    val isBreakupPending = dashboard.coupleStatus == "BREAKUP_PENDING"
    val frozenShown = dashboard.frozenDays ?: daysCount

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val heartColor = palette.heartColor

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        tintColor = heartColor.copy(alpha = if (isMarried) 0.14f else 0.08f),
        enableGyroTilt = true,
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithCache {
                    // Cache gradient & decorative wave Path per layout size change (no Draw-loop allocations)
                    val glowBrush = Brush.radialGradient(
                        colors = listOf(
                            heartColor.copy(alpha = 0.14f),
                            primaryColor.copy(alpha = 0.05f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.maxDimension * 0.62f,
                    )
                    val wavePath = Path().apply {
                        val baseY = size.height * 0.72f
                        moveTo(0f, baseY)
                        cubicTo(
                            size.width * 0.28f, baseY - 22f,
                            size.width * 0.68f, baseY + 22f,
                            size.width, baseY - 8f,
                        )
                    }
                    val waveStroke = Stroke(width = 3.0f, cap = StrokeCap.Round)
                    val waveColor = secondaryColor.copy(alpha = 0.25f)

                    onDrawBehind {
                        val phase = auraPhase.value
                        drawRect(brush = glowBrush, alpha = 0.50f + 0.40f * phase)
                        drawCircle(
                            color = heartColor.copy(alpha = 0.18f * (1f - phase)),
                            radius = (size.minDimension * 0.20f) + (size.minDimension * 0.12f * phase),
                            center = Offset(size.width * 0.5f, size.height * 0.28f),
                            style = waveStroke,
                        )
                        drawPath(path = wavePath, color = waveColor, style = waveStroke)
                    }
                }
                .padding(horizontal = 20.dp, vertical = 22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(heartColor.copy(alpha = 0.14f))
                        .clickable(onClick = onTapHeart),
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = "Nhịp tim cặp đôi",
                        tint = heartColor,
                        modifier = Modifier
                            .size(34.dp)
                            .graphicsLayer {
                                val s = heartPulse.value
                                scaleX = s
                                scaleY = s
                            },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (isPaired) {
                    if (isMarried) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.heartColor.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "💍 Vợ Chồng · Chế độ Kỷ vật Vĩnh viễn",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = palette.heartColor,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Thời gian đếm đã ngừng — Chúc mừng hạnh phúc trăm năm! (Đã cùng nhau đi qua $frozenShown ngày yêu)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!partnerName.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Mãi chung nhà cùng $partnerName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (isBreakupPending) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "💔 Đang tạm dừng · Chờ xử lý",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        AnimatedLoveDaysReadout(targetDays = daysCount)
                        Text(
                            text = if (!partnerName.isNullOrBlank()) {
                                "ngày bên $partnerName (đang bảo lưu)"
                            } else {
                                "ngày bên nhau (đang bảo lưu)"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                    } else {
                        AnimatedLoveDaysReadout(targetDays = daysCount)

                        Text(
                            text = if (!partnerName.isNullOrBlank()) {
                                "ngày bên $partnerName"
                            } else {
                                "ngày bên nhau"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )

                        dashboard.anniversaryYears?.let { years ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = primaryColor.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    text = "🎉 Hôm nay tròn $years năm yêu nhau!",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    if (currentMood != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${currentMood.emoji} ${currentMood.statusText}",
                            style = MaterialTheme.typography.labelLarge,
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onOpenPartnerChat,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (!partnerName.isNullOrBlank()) {
                                "Nhắn tin E2EE với $partnerName"
                            } else {
                                "Mở phòng Chat Cặp đôi E2EE"
                            },
                        )
                    }
                } else {
                    Text(
                        text = "Chưa ghép đôi",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Kết nối với người thương bằng mã mời / ID hoặc chọn từ danh sách bạn bè để bắt đầu đếm ngày yêu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (currentMood != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${currentMood.emoji} ${currentMood.statusText}",
                            style = MaterialTheme.typography.labelLarge,
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onPairByCodeOrId,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Ghép đôi bằng mã / ID",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            onClick = onFindInFriends,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Explore,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Tìm trong Bạn bè",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Isolated leaf composable so count-up ticks never invalidate the surrounding card or LazyColumn.
 */
@Composable
private fun AnimatedLoveDaysReadout(targetDays: Int) {
    val counter = remember { Animatable(0f) }

    LaunchedEffect(targetDays) {
        counter.animateTo(
            targetValue = targetDays.toFloat(),
            animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        )
    }

    Text(
        text = "${counter.value.roundToInt()} Ngày",
        style = MaterialTheme.typography.displaySmall,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun RealtimeMoodStatusBadge(
    mood: MoodUiModel?,
    onlineColor: Color,
    pulseState: State<Float>,
) {
    Surface(
        color = onlineColor.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .drawWithCache {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val haloBrush = Brush.radialGradient(
                            colors = listOf(
                                onlineColor.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = size.minDimension * 0.5f,
                        )
                        onDrawBehind {
                            val p = pulseState.value
                            drawCircle(
                                brush = haloBrush,
                                radius = size.minDimension * (0.35f + 0.25f * p),
                                center = center,
                            )
                            drawCircle(
                                color = onlineColor,
                                radius = size.minDimension * 0.28f,
                                center = center,
                            )
                        }
                    },
            )
            Text(
                text = mood?.let { "${it.emoji} Live" } ?: "Chưa cập nhật",
                style = MaterialTheme.typography.labelSmall,
                color = onlineColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AnniversaryRowCard(
    item: AnniversaryUiModel,
    motionState: LiquidGlassMotionState,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        motionState = motionState,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${item.eventDate} · ${if (item.isRecurring) "Hằng năm" else "Một lần"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Còn ${item.daysRemaining} ngày",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Swipeable Couple Memories Pager:
 * Swiping horizontally between cards triggers a sweeping specular mirror glare across
 * each Liquid Glass card surface at 120Hz with 0 recompositions.
 */
@Composable
private fun SwipeableCoupleMemoryCarousel(
    memories: ImmutableList<JournalMemoryUiModel>,
    palette: CouplePalette,
    onOpenAlbumMemories: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val imageLoader = LocalSoulLinkImageLoader.current
    val pagerMotionState = rememberLiquidGlassMotionState()
    val pagerScrollConnection = rememberLiquidGlassScrollConnection(pagerMotionState, scope)

    val pagerState = rememberPagerState(pageCount = { memories.size.coerceAtLeast(1) })

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = palette.heartColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Thẻ Kỷ Niệm Tráng Gương",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            TextButton(
                onClick = onOpenAlbumMemories,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Mở Album",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        if (memories.isNotEmpty()) {
            HorizontalPager(
                state = pagerState,
                pageSpacing = 12.dp,
                contentPadding = PaddingValues(end = 24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassScrollMotion(pagerScrollConnection),
            ) { page ->
                val memory = memories[page]
                LiquidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                            val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                            val scale = 1f - 0.035f * absOffset
                            scaleX = scale
                            scaleY = scale
                            rotationY = (-pageOffset * 4f).coerceIn(-6f, 6f)
                        },
                    shape = RoundedCornerShape(22.dp),
                    tintColor = if (page % 2 == 0) {
                        palette.heartColor.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    },
                    enableGyroTilt = true,
                    motionState = pagerMotionState,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (memory.mediaId.isNotBlank()) {
                            AsyncImage(
                                model = EncryptedMediaModel(mediaId = memory.mediaId),
                                imageLoader = imageLoader,
                                contentDescription = memory.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = memory.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = memory.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (memory.location.isNotBlank()) {
                                    "${memory.memoryDate} · ${memory.location}"
                                } else {
                                    memory.memoryDate
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoupleMilestonesCard(
    dashboard: CoupleDashboardUiState,
    palette: CouplePalette,
    motionState: LiquidGlassMotionState,
) {
    val unlockedCount = dashboard.milestones.count { it.unlocked }
    val nextDays = dashboard.nextMilestoneDays
    val isMarried = dashboard.coupleStatus == "MARRIED"
    val effectiveDays = if (isMarried) (dashboard.frozenDays ?: dashboard.loveDaysCount) else dashboard.loveDaysCount

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        tintColor = palette.heartColor.copy(alpha = 0.10f),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = palette.heartColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Bộ sưu tập Mốc Icon Độc quyền",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = "$unlockedCount/${dashboard.milestones.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (nextDays != null && !isMarried) {
                val progress = (effectiveDays.toFloat() / nextDays.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Tiến độ mốc tiếp theo ($nextDays ngày)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "$effectiveDays / $nextDays ngày",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = palette.heartColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in dashboard.milestones) {
                    MilestoneBadgeChip(
                        item = item,
                        currentDays = effectiveDays.toLong(),
                        palette = palette,
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestoneBadgeChip(
    item: CoupleMilestoneUiModel,
    currentDays: Long,
    palette: CouplePalette,
) {
    val bgColor = if (item.unlocked) {
        palette.heartColor.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }
    val borderColor = if (item.unlocked) {
        palette.heartColor.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = Modifier.border(1.dp, borderColor, RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = item.emoji,
                style = MaterialTheme.typography.titleMedium,
            )
            Column {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (item.unlocked) FontWeight.Bold else FontWeight.Medium,
                    color = if (item.unlocked) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = if (item.unlocked) {
                        "${item.milestoneDays} ngày · Đã mở khóa"
                    } else {
                        val remaining = (item.milestoneDays - currentDays).coerceAtLeast(1L)
                        "${item.milestoneDays} ngày · Còn $remaining ngày"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.unlocked) {
                        palette.onlineBadgeColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Icon(
                imageVector = if (item.unlocked) Icons.Default.CheckCircle else Icons.Default.Lock,
                contentDescription = null,
                tint = if (item.unlocked) palette.onlineBadgeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun BreakupRecoveryPanel(
    dashboard: CoupleDashboardUiState,
    currentUserId: String,
    busy: Boolean,
    errorText: String?,
    diagnosticError: AppDiagnosticError? = null,
    motionState: LiquidGlassMotionState,
    onChoosePermanentTerminate: () -> Unit,
    onCancelPermanentTerminate: () -> Unit,
    onReuniteClick: () -> Unit,
) {
    val myConfirmed = dashboard.reunionConfirmedBy.any { it.equals(currentUserId, ignoreCase = true) }
    val partnerConfirmed = dashboard.partnerId?.let { pid ->
        dashboard.reunionConfirmedBy.any { it.equals(pid, ignoreCase = true) }
    } ?: false
    val hasTerminationSchedule = !dashboard.scheduledDeleteAt.isNullOrBlank()
    val deleteCountdownText = formatRemainingUntilIso(dashboard.scheduledDeleteAt)
    val window30dText = formatRemainingWindow30d(dashboard.breakupRequestedAt)

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        tintColor = MaterialTheme.colorScheme.error.copy(alpha = 0.11f),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.HeartBroken,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = "Không gian đang tạm dừng (Chia tay)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!window30dText.isNullOrBlank()) {
                        Text(
                            text = "Thời hạn giữ dữ liệu tự động: còn $window30dText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            InlineErrorDiagnosticText(
                error = diagnosticError,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!errorText.isNullOrBlank() && diagnosticError == null) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (hasTerminationSchedule) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Tùy chọn 1 đang kích hoạt: Sẽ xóa sạch sau 3 ngày (${deleteCountdownText ?: "đang đếm ngược"})",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "Hết hạn mà không hủy bỏ, toàn bộ số ngày đếm, mốc icon, album và liên kết cặp đôi sẽ bị xóa.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            enabled = !busy,
                            onClick = onCancelPermanentTerminate,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Hủy lịch xóa 3 ngày")
                        }
                    }
                }
            } else {
                Text(
                    text = "Hãy chọn 1 trong 2 hướng xử lý cho dữ liệu và ngày yêu của hai bạn:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Tùy chọn 2 — Quay lại với nhau (Khôi phục trong 30 ngày)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = when {
                                partnerConfirmed && !myConfirmed ->
                                    "💞 ${dashboard.partnerName ?: "Người thương"} đã xác nhận quay lại! Bấm xác nhận để khôi phục nguyên vẹn toàn bộ ngày yêu và huy hiệu."
                                myConfirmed && !partnerConfirmed ->
                                    "⏳ Bạn đã gửi xác nhận quay lại — đang chờ người thương đồng ý."
                                else ->
                                    "Khi cả hai xác nhận, toàn bộ số ngày đếm cộng dồn liên tục và mốc icon sẽ được khôi phục nguyên vẹn."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            enabled = !busy && !myConfirmed,
                            onClick = onReuniteClick,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (myConfirmed) {
                                    "Đã xác nhận — Chờ người thương"
                                } else {
                                    "Quay lại với nhau"
                                },
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Tùy chọn 1 — Chấm dứt hoàn toàn (Xóa sau 3 ngày)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "Đặt lịch đếm ngược 72 giờ. Hết 3 ngày không hủy sẽ xóa sạch số ngày, mốc icon và gỡ liên kết Couple.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            enabled = !busy,
                            onClick = onChoosePermanentTerminate,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Chấm dứt hoàn toàn (Xóa dữ liệu sau 3 ngày)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoupleLifecycleSettingsCard(
    dashboard: CoupleDashboardUiState,
    currentUserId: String,
    busy: Boolean,
    motionState: LiquidGlassMotionState,
    onClickMarry: () -> Unit,
    onClickBreakup: () -> Unit,
) {
    val isMarried = dashboard.coupleStatus == "MARRIED"
    val partnerWaitingConfirm = !isMarried &&
        dashboard.marriageConfirmedBy.isNotEmpty() &&
        dashboard.marriageConfirmedBy.none { it.equals(currentUserId, ignoreCase = true) }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        tintColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.16f),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Cài đặt Trạng thái Cặp đôi",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (isMarried) {
                Text(
                    text = "Hai bạn đã chính thức chuyển lên chế độ Kỷ vật Vợ Chồng vĩnh viễn. Toàn bộ lịch sử, album và cột mốc đã được lưu trữ trọn đời.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (partnerWaitingConfirm) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "💍 Người thương đã xác nhận kết hôn và đang chờ bạn cùng xác nhận!",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                Button(
                    enabled = !busy,
                    onClick = onClickMarry,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("💍 Cập nhật trạng thái: Đã Kết Hôn (Vợ Chồng)")
                }
            }

            OutlinedButton(
                enabled = !busy,
                onClick = onClickBreakup,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.HeartBroken,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Chia tay")
            }
        }
    }
}

@Composable
private fun MarryConfirmationDialog(
    busy: Boolean,
    initialError: String?,
    initialDiagnosticError: AppDiagnosticError? = null,
    alreadyConfirmedByMe: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (password: String?, pinVerified: Boolean, requirePartnerConfirm: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var usePinMode by remember { mutableStateOf(true) }
    var credentialInput by remember { mutableStateOf("") }
    var requirePartnerConfirm by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf(initialError) }
    var localDiagnosticError by remember { mutableStateOf(initialDiagnosticError) }

    LaunchedEffect(initialError, initialDiagnosticError) {
        if (!initialError.isNullOrBlank()) {
            localError = initialError
        }
        if (initialDiagnosticError != null) {
            localDiagnosticError = initialDiagnosticError
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Verified,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Xác nhận Đã Kết Hôn (Vợ Chồng)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Bộ đếm ngày yêu sẽ dừng vĩnh viễn tại số ngày hiện tại và lưu trữ toàn bộ album, cột mốc sang chế độ kỷ vật Vợ Chồng.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = usePinMode,
                        onClick = {
                            usePinMode = true
                            localError = null
                            localDiagnosticError = null
                        },
                        label = { Text("Mã PIN") },
                    )
                    FilterChip(
                        selected = !usePinMode,
                        onClick = {
                            usePinMode = false
                            localError = null
                            localDiagnosticError = null
                        },
                        label = { Text("Mật khẩu") },
                    )
                }

                OutlinedTextField(
                    value = credentialInput,
                    onValueChange = {
                        credentialInput = it
                        localError = null
                        localDiagnosticError = null
                    },
                    label = {
                        Text(if (usePinMode) "Nhập mã PIN DoffZuck" else "Nhập mật khẩu tài khoản")
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (alreadyConfirmedByMe) {
                            "Đang chờ người thương xác nhận"
                        } else {
                            "Chờ thêm xác nhận từ người thương"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = requirePartnerConfirm,
                        onCheckedChange = { requirePartnerConfirm = it },
                    )
                }

                InlineErrorDiagnosticText(
                    error = localDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!localError.isNullOrBlank() && localDiagnosticError == null) {
                    Text(
                        text = localError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    val trimmed = credentialInput.trim()
                    if (trimmed.isEmpty()) {
                        localError = if (usePinMode) {
                            "Vui lòng nhập mã PIN để xác nhận"
                        } else {
                            "Vui lòng nhập mật khẩu để xác nhận"
                        }
                        return@Button
                    }
                    if (usePinMode) {
                        val eng = SoulLinkEngineProvider.get(context)
                        val pinState = runCatching { eng.getPinSecurityState() }.getOrNull()
                        val pinOk = if (pinState?.hasPin == true) {
                            runCatching { eng.verifyPin(trimmed) }.getOrDefault(false)
                        } else {
                            trimmed == "1234"
                        }
                        if (!pinOk) {
                            localError = "Mã PIN không chính xác (mặc định nếu chưa đổi là 1234)"
                            return@Button
                        }
                        onConfirm(null, true, requirePartnerConfirm)
                    } else {
                        onConfirm(trimmed, false, requirePartnerConfirm)
                    }
                },
            ) {
                Text(if (busy) "Đang lưu..." else "Xác nhận Kết Hôn")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Hủy")
            }
        },
    )
}

private fun formatRemainingUntilIso(isoTimestamp: String?): String? {
    val raw = isoTimestamp?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        val target = Instant.parse(raw)
        val diff = Duration.between(Instant.now(), target)
        if (diff.isNegative || diff.isZero) return "Sắp xử lý"
        val days = diff.toDays()
        val hours = diff.toHours() % 24
        val minutes = diff.toMinutes() % 60
        when {
            days > 0 -> "$days ngày $hours giờ"
            hours > 0 -> "$hours giờ $minutes phút"
            else -> "$minutes phút"
        }
    }.getOrNull()
}

private fun formatRemainingWindow30d(breakupRequestedIso: String?): String? {
    val raw = breakupRequestedIso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        val expiry = Instant.parse(raw).plus(Duration.ofDays(30))
        val diff = Duration.between(Instant.now(), expiry)
        if (diff.isNegative || diff.isZero) return "hết hạn"
        val days = diff.toDays()
        val hours = diff.toHours() % 24
        "$days ngày $hours giờ"
    }.getOrNull()
}
