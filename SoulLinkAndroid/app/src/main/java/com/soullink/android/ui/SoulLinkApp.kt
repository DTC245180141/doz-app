package com.soullink.android.ui

import com.soullink.android.ui.components.MeyinLoadingIndicator

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil3.compose.AsyncImage
import com.soullink.android.R
import com.soullink.android.call.CallSignalingClient
import com.soullink.android.security.BiometricAccountEntry
import com.soullink.android.security.BiometricKeyManager
import com.soullink.android.security.DeviceFingerprintProvider
import com.soullink.android.security.DeviceTelemetryCollector
import com.soullink.android.service.AuthState
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.service.SoulLinkSyncService
import com.soullink.android.ui.components.DynamicMediaPillHost
import com.soullink.android.ui.components.AlbumMemoriesTabContent
import com.soullink.android.ui.components.AppPinLockOverlay
import com.soullink.android.ui.components.CouplePairingDialog
import com.soullink.android.ui.components.CreateE2eePinBackupSheet
import com.soullink.android.ui.components.RestoreE2eePinBackupDialog
import com.soullink.android.ui.components.SavedAndLikedScreen
import com.soullink.android.ui.components.CoupleTabContent
import com.soullink.android.ui.components.DeviceBannedScreen
import com.soullink.android.ui.components.DoffZuckSplashOverlay
import com.soullink.android.ui.components.FeedDrawerFilter
import com.soullink.android.ui.components.FeedHomeDrawerOverlay
import com.soullink.android.ui.components.FeedTabContent
import com.soullink.android.ui.components.MeyinCacheManagerSheet
import com.soullink.android.ui.components.ForceUpdateBlockingScreen
import com.soullink.android.ui.components.GlobalVideoDownloadBarHost
import android.widget.Toast
import com.soullink.android.ui.components.CommentsBottomSheet
import com.soullink.android.ui.components.LocalOnRequestE2eeRestore
import com.soullink.android.ui.components.InAppNotificationBannerHost
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.components.FriendsAreaScreen
import com.soullink.android.ui.components.formatMeyinCacheSize
import com.soullink.android.ui.components.scanMeyinCacheSnapshot
import com.soullink.android.ui.legal.TermsContent
import com.soullink.android.ui.legal.TermsDetailBottomSheet
import com.soullink.android.ui.components.GracePeriodScreen
import com.soullink.android.ui.components.GroupDetailScreen
import com.soullink.android.ui.moment.MomentScreen
import com.soullink.android.ui.components.MarketScreen
import com.soullink.android.ui.components.MessagesScreen
import com.soullink.android.ui.components.MusicScreen
import com.soullink.android.ui.components.ProfileTabContent
import com.soullink.android.ui.components.ReelsTabContent
import com.soullink.android.ui.components.SavedAccountSlot
import com.soullink.android.ui.components.SavedAccountSlotsStore
import com.soullink.android.ui.components.ServerUrlConfigDialog
import com.soullink.android.ui.components.UserProfileScreen
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredBanner
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.isNetworkOrGatewayError
import com.soullink.android.ui.diagnostic.toAppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.ConnectionType
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalChatImageLoader
import com.soullink.android.ui.media.LocalEffectiveNetworkQuality
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalIsLowEndDevice
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.ManageImageMemoryLifecycle
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.PerformanceConfig
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.model.ActiveConversationTarget
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.model.MessageUiModel
import com.soullink.android.ui.model.MoodUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.isInteractionNotificationType
import com.soullink.android.ui.model.parseIsoTimestampMillisShared
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.model.toUiState
import com.soullink.android.ui.preferences.SoulLinkPreferences
import uniffi.soullink_core.PinAutoLockTimeout
import com.soullink.android.ui.theme.CoupleThemeAccent
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.ThemeMode
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.glass.LiquidFloatingNavBar
import com.soullink.android.ui.theme.glass.LiquidGlassGyroTracker
import com.soullink.android.ui.theme.glass.LiquidNavTabItem
import com.soullink.android.widget.pushCoupleWidgetState
import com.soullink.android.ui.theme.glass.LocalAppInForeground
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.CoreStatusDto
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.WsConnectionState

private val MainNavTabs: ImmutableList<LiquidNavTabItem> = persistentListOf(
    LiquidNavTabItem(
        label = "Trang chủ",
        icon = Icons.Outlined.Home,
        selectedIcon = Icons.Rounded.Home,
    ),
    LiquidNavTabItem(
        label = "Video",
        icon = Icons.Outlined.SmartDisplay,
        selectedIcon = Icons.Rounded.SmartDisplay,
    ),
    LiquidNavTabItem(
        label = "A",
        icon = Icons.Outlined.GridView,
        selectedIcon = Icons.Rounded.GridView,
    ),
    LiquidNavTabItem(
        label = "Meyc",
        icon = Icons.Outlined.PhotoCamera,
        selectedIcon = Icons.Rounded.PhotoCamera,
        iconResId = R.drawable.ic_meyc_logo,
    ),
    LiquidNavTabItem(
        label = "Hồ sơ",
        icon = Icons.Outlined.Person,
        selectedIcon = Icons.Rounded.Person,
    ),
)

@Composable
fun SoulLinkApp(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    dynamicColorEnabled: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    coupleAccent: CoupleThemeAccent,
    onCoupleAccentChange: (CoupleThemeAccent) -> Unit,
    incomingProfileLink: String? = null,
    onConsumeIncomingProfileLink: () -> Unit = {},
    incomingGroupInviteCode: String? = null,
    onConsumeIncomingGroupInviteCode: () -> Unit = {},
    incomingOpenCoupleTab: Boolean = false,
    onConsumeIncomingOpenCoupleTab: () -> Unit = {},
    incomingOpenFriendsTab: Boolean = false,
    onConsumeIncomingOpenFriendsTab: () -> Unit = {},
    incomingOpenTab: Int? = null,
    onConsumeIncomingOpenTab: () -> Unit = {},
    incomingOpenDirectPeerId: String? = null,
    onConsumeIncomingOpenDirectPeerId: () -> Unit = {},
    incomingOpenGroupId: String? = null,
    onConsumeIncomingOpenGroupId: () -> Unit = {},
    isInPictureInPictureMode: Boolean = false,
) {
    var status by remember { mutableStateOf<CoreStatusDto?>(null) }
    var showSplash by remember { mutableStateOf(true) }
    var sessionExpiredNotice by remember { mutableStateOf<String?>(null) }
    var isLockedGracePeriod by rememberSaveable { mutableStateOf(false) }
    var graceExpiresAtIso by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val appScope = rememberCoroutineScope()
    val forceUpdateState by SoulLinkRealtimeHub.forceUpdateState.collectAsState()
    val deviceBannedReason by SoulLinkRealtimeHub.deviceBannedReason.collectAsState()
    val sessionKickedNotice by SoulLinkRealtimeHub.sessionKickedNotice.collectAsState()

    LaunchedEffect(Unit) {
        delay(1500L)
        showSplash = false
    }

    LaunchedEffect(engine) {
        status = withContext(Dispatchers.IO) {
            runCatching {
                val preferredUrl = SoulLinkPreferences.getCustomServerUrl(context)
                val current = engine.getCoreStatus()
                if (current.apiBaseUrl != preferredUrl) {
                    runCatching { engine.setApiBaseUrl(preferredUrl) }
                    engine.getCoreStatus()
                } else {
                    current
                }
            }.getOrNull()
        }
    }

    LaunchedEffect(engine, context) {
        SoulLinkRealtimeHub.authStateEvents.collect { authState ->
            when (authState) {
                is AuthState.Authenticated -> {
                    sessionExpiredNotice = null
                    SoulLinkRealtimeHub.clearSessionKickedNotice()
                    status = withContext(Dispatchers.IO) {
                        runCatching { engine.getCoreStatus() }.getOrNull()
                    }
                }
                is AuthState.Unauthenticated -> {
                    stateViewModel.resetOnLogout()
                    sessionExpiredNotice = if (SoulLinkRealtimeHub.sessionKickedNotice.value != null) {
                        null
                    } else {
                        "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
                    }
                    status = withContext(Dispatchers.IO) {
                        runCatching { engine.getCoreStatus() }.getOrNull()
                    }
                }
            }
        }
    }

    fun refreshCoreStatusAsync() {
        appScope.launch {
            status = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus() }.getOrNull()
            }
        }
    }

    // Theo dõi trạng thái Foreground/Background (ON_START / ON_STOP) cho toàn cây Compose:
    // Tạm dừng shader kính lỏng, cảm biến nghiêng và bộ phát ExoPlayer khi thoát ra màn hình chính.
    var isAppInForeground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isAppInForeground = true
                    LiquidGlassGyroTracker.setAppInForeground(true, context)
                    val stageNow = status?.stage
                    if (stageNow != null && stageNow != "AUTH" && stageNow != "GATE") {
                        SoulLinkRealtimeHub.checkAppVersionPolicy(context)
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    LiquidGlassGyroTracker.setAppInForeground(false, context)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Chỉ thu thập thông số phần cứng & đồng bộ server khi đã đăng nhập (tránh gọi API thừa ở màn hình AUTH/GATE)
    val currentStatus = status
    LaunchedEffect(engine, currentStatus?.apiBaseUrl, currentStatus?.stage) {
        if (currentStatus == null || currentStatus.stage == "AUTH" || currentStatus.stage == "GATE") {
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            runCatching { engine.syncServerClock() }
            runCatching { engine.checkDeviceBanStatus() }
        }
        DeviceTelemetryCollector.collectAndSendInBackground(
            context = context,
            engine = engine,
        )
        SoulLinkRealtimeHub.checkAppVersionPolicy(context)
    }

    ManageImageMemoryLifecycle(
        routeKey = currentStatus?.stage ?: "LOADING",
        imageLoader = imageLoader,
    )

    val effectiveNetworkQuality by NetworkStateMonitor.effectiveQuality.collectAsStateWithLifecycle()
    val isLowEndDevice = remember(context) { PerformanceConfig.detect(context).isLowEndDevice }

    CompositionLocalProvider(
        LocalAppInForeground provides isAppInForeground,
        LocalEffectiveNetworkQuality provides effectiveNetworkQuality,
        LocalIsLowEndDevice provides isLowEndDevice,
        LocalOnRequestE2eeRestore provides { stateViewModel.requestOpenE2eeRestoreDialog() },
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            when (currentStatus?.stage) {
                null -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                )
                "AUTH", "GATE" -> AuthScreen(
                    engine = engine,
                    status = currentStatus,
                    sessionExpiredNotice = sessionExpiredNotice,
                    onServerUrlUpdated = { refreshCoreStatusAsync() },
                    onAuthenticated = { graceActive, graceExpires ->
                        sessionExpiredNotice = null
                        isLockedGracePeriod = graceActive
                        graceExpiresAtIso = graceExpires
                        SoulLinkRealtimeHub.notifyAuthenticated()
                        refreshCoreStatusAsync()
                    },
                )
                else -> if (isLockedGracePeriod) {
                    GracePeriodScreen(
                        engine = engine,
                        userId = stateViewModel.profile.id,
                        graceExpiresAtIso = graceExpiresAtIso,
                        onReactivated = {
                            isLockedGracePeriod = false
                            graceExpiresAtIso = null
                            refreshCoreStatusAsync()
                        },
                        onLogout = {
                            appScope.launch {
                                withContext(Dispatchers.IO) { runCatching { engine.logout() } }
                                isLockedGracePeriod = false
                                graceExpiresAtIso = null
                                SoulLinkSyncService.stop(context)
                                SoulLinkRealtimeHub.stopOnLogout(context)
                                stateViewModel.resetOnLogout()
                                status = withContext(Dispatchers.IO) { engine.getCoreStatus() }
                            }
                        },
                    )
                } else MainHomeScreen(
                    stateViewModel = stateViewModel,
                    engine = engine,
                    status = currentStatus,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    dynamicColorEnabled = dynamicColorEnabled,
                    onDynamicColorChange = onDynamicColorChange,
                    coupleAccent = coupleAccent,
                    onCoupleAccentChange = onCoupleAccentChange,
                    incomingProfileLink = incomingProfileLink,
                    onConsumeIncomingProfileLink = onConsumeIncomingProfileLink,
                    incomingGroupInviteCode = incomingGroupInviteCode,
                    onConsumeIncomingGroupInviteCode = onConsumeIncomingGroupInviteCode,
                    incomingOpenCoupleTab = incomingOpenCoupleTab,
                    onConsumeIncomingOpenCoupleTab = onConsumeIncomingOpenCoupleTab,
                    incomingOpenFriendsTab = incomingOpenFriendsTab,
                    onConsumeIncomingOpenFriendsTab = onConsumeIncomingOpenFriendsTab,
                    incomingOpenTab = incomingOpenTab,
                    onConsumeIncomingOpenTab = onConsumeIncomingOpenTab,
                    incomingOpenDirectPeerId = incomingOpenDirectPeerId,
                    onConsumeIncomingOpenDirectPeerId = onConsumeIncomingOpenDirectPeerId,
                    incomingOpenGroupId = incomingOpenGroupId,
                    onConsumeIncomingOpenGroupId = onConsumeIncomingOpenGroupId,
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    isDeviceBanned = deviceBannedReason != null,
                    onRefreshStatus = { refreshCoreStatusAsync() },
                    onLoggedOut = {
                        appScope.launch {
                            sessionExpiredNotice = null
                            SoulLinkSyncService.stop(context)
                            SoulLinkRealtimeHub.stopOnLogout(context)
                            stateViewModel.resetOnLogout()
                            status = withContext(Dispatchers.IO) { engine.getCoreStatus() }
                        }
                    },
                )
            }
            forceUpdateState?.let { activeForceUpdate ->
                ForceUpdateBlockingScreen(state = activeForceUpdate)
            }
            deviceBannedReason?.let { activeBanReason ->
                DeviceBannedScreen(reason = activeBanReason)
            }
            sessionKickedNotice?.let { kicked ->
                SessionKickedAlertDialog(
                    notice = kicked,
                    onDismiss = { SoulLinkRealtimeHub.clearSessionKickedNotice() },
                )
            }
            AnimatedVisibility(
                visible = showSplash,
                enter = EnterTransition.None,
                exit = fadeOut(animationSpec = tween(durationMillis = 400)),
            ) {
                DoffZuckSplashOverlay()
            }
        }
    }
}

private val SESSION_KICKED_TIME_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")
        .withZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))

@Composable
private fun SessionKickedAlertDialog(
    notice: SoulLinkRealtimeHub.SessionKickedNotice,
    onDismiss: () -> Unit,
) {
    val formattedTime = remember(notice.kickedAtIso) {
        notice.kickedAtIso?.let { iso ->
            runCatching {
                val instant = java.time.Instant.parse(iso)
                SESSION_KICKED_TIME_FORMATTER.format(instant)
            }.getOrNull()
        }
    }
    val bodyText = remember(notice, formattedTime) {
        val model = notice.newDeviceModel
        when {
            !model.isNullOrBlank() && !formattedTime.isNullOrBlank() ->
                "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác ($model) lúc $formattedTime, nên phiên trên thiết bị này đã bị đăng xuất."
            !model.isNullOrBlank() ->
                "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác ($model), nên phiên trên thiết bị này đã bị đăng xuất."
            !formattedTime.isNullOrBlank() ->
                "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác lúc $formattedTime, nên phiên trên thiết bị này đã bị đăng xuất."
            else -> notice.reason
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Tài khoản đã đăng nhập ở nơi khác",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Đã hiểu")
            }
        },
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun AuthScreen(
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    sessionExpiredNotice: String? = null,
    onServerUrlUpdated: () -> Unit,
    onAuthenticated: (Boolean, String?) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val isDark = LocalLiquidGlassDarkTheme.current
    val cardBgColor = if (isDark) Color(0xFF141418).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.94f)
    val cardBorderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val textPrimary = if (isDark) Color(0xFFFFFFFF) else Color(0xFF111111)
    val textSecondary = if (isDark) Color(0xFFE5E5E5) else Color(0xFF222222)
    val inputContainerBg = if (isDark) Color(0xFF1F1F24) else Color(0xFFF7F7F9)
    val inputBorderUnfocused = if (isDark) Color.White.copy(alpha = 0.34f) else Color(0xFF71717A)
    val inputBorderFocused = if (isDark) Color(0xFFFF5FA2) else Color(0xFF111111)
    val accountCardBg = if (isDark) Color(0xFF1C1C22) else Color(0xFFF4F4F6)
    val accountRowBg = if (isDark) Color(0xFF26262E) else Color.White
    val accountBorder = if (isDark) Color.White.copy(alpha = 0.18f) else Color(0xFFD4D4D8)
    val brandGradientBrush = remember {
        Brush.linearGradient(
            colors = listOf(Color(0xFF8B5CF6), Color(0xFFFF5FA2)),
        )
    }
    val authTextFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = textPrimary,
        unfocusedTextColor = textPrimary,
        focusedContainerColor = inputContainerBg,
        unfocusedContainerColor = inputContainerBg,
        focusedBorderColor = inputBorderFocused,
        unfocusedBorderColor = inputBorderUnfocused,
        focusedLabelColor = textPrimary,
        unfocusedLabelColor = textSecondary,
        focusedPlaceholderColor = textSecondary,
        unfocusedPlaceholderColor = textSecondary,
        focusedSupportingTextColor = textSecondary,
        unfocusedSupportingTextColor = textSecondary,
        cursorColor = inputBorderFocused,
    )
    var isRegister by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    val passwordState = rememberTextFieldState()
    var loading by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var showForgotPasswordDialog by rememberSaveable { mutableStateOf(false) }
    var biometricNotice by remember { mutableStateOf<String?>(null) }
    var quickLoginNotice by remember { mutableStateOf<String?>(null) }
    var savedBiometricAccounts by remember {
        mutableStateOf(BiometricKeyManager.getSavedAccounts(context))
    }
    var savedQuickAccounts by remember {
        mutableStateOf(
            SavedAccountSlotsStore.loadSlots(context).filter {
                it.handle.isNotBlank() || it.userId.isNotBlank()
            }
        )
    }
    var termsCheckLoaded by remember { mutableStateOf(false) }
    var hasAcceptedTermsBefore by remember { mutableStateOf(false) }
    var termsAcceptedChecked by rememberSaveable { mutableStateOf(false) }
    var showTermsSheet by rememberSaveable { mutableStateOf(false) }
    var tempLockedGeoInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var violationLockInfo by remember { mutableStateOf<ViolationLockUiInfo?>(null) }

    LaunchedEffect(Unit) {
        val accepted = SoulLinkPreferences.hasAcceptedCurrentTerms(
            context = context,
            currentVersion = TermsContent.CURRENT_TERMS_VERSION,
        )
        hasAcceptedTermsBefore = accepted
        if (accepted) {
            termsAcceptedChecked = true
        }
        termsCheckLoaded = true
    }

    fun triggerQuickTokenLogin(account: SavedAccountSlot) {
        if (loading) return
        val normalizedHandle = account.handle.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' }
        if (account.refreshToken.isBlank()) {
            username = normalizedHandle
            quickLoginNotice = "Phiên đăng nhập của @${account.handle} đã hết hạn. Vui lòng nhập lại mật khẩu."
            haptics.onPinUnlockError()
            return
        }
        scope.launch {
            loading = true
            diagnosticError = null
            quickLoginNotice = null
            try {
                val sessionDto = withContext(Dispatchers.IO) {
                    engine.loginWithSavedRefreshToken(account.refreshToken)
                }
                val rotatedRefresh = withContext(Dispatchers.IO) {
                    runCatching { engine.getCurrentRefreshToken().orEmpty() }.getOrDefault("")
                }
                savedQuickAccounts = SavedAccountSlotsStore.saveCurrentAccount(
                    context = context,
                    slot = account.copy(
                        userId = sessionDto.userId,
                        handle = sessionDto.username,
                        displayName = sessionDto.displayName.ifBlank { account.displayName },
                        token = sessionDto.accessToken,
                        refreshToken = rotatedRefresh.ifBlank { account.refreshToken },
                    ),
                )
                DeviceTelemetryCollector.collectAndSendInBackground(
                    context = context,
                    engine = engine,
                )
                haptics.onPinUnlockSuccess()
                onAuthenticated(sessionDto.isLockedGracePeriod, sessionDto.graceExpiresAt)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                haptics.onPinUnlockError()
                val rawErr = e.message.orEmpty()
                val isTokenExpiredOrRevoked = e.isSessionExpiredError() ||
                    rawErr.contains("ERR_SESSION_EXPIRED", ignoreCase = true) ||
                    rawErr.contains("ERR_TOKEN_EXPIRED", ignoreCase = true) ||
                    rawErr.contains("ERR_UNAUTHORIZED", ignoreCase = true) ||
                    rawErr.contains("HTTP_401", ignoreCase = true) ||
                    rawErr.contains("HTTP_403", ignoreCase = true) ||
                    rawErr.contains("expired", ignoreCase = true) ||
                    rawErr.contains("revoked", ignoreCase = true)
                if (isTokenExpiredOrRevoked) {
                    username = normalizedHandle
                    savedQuickAccounts = SavedAccountSlotsStore.saveCurrentAccount(
                        context = context,
                        slot = account.copy(token = "", refreshToken = ""),
                    )
                    quickLoginNotice = "Phiên đăng nhập của @${account.handle} đã hết hạn hoặc bị thu hồi. Vui lòng nhập lại mật khẩu."
                } else {
                    val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                    diagnosticError = e.toDiagnosticError(
                        featureName = "Quick_Token_Login",
                        endpointOrSource = "$baseUrl/api/v1/auth/refresh",
                    )
                }
            } finally {
                loading = false
            }
        }
    }

    fun triggerBiometricLogin(account: BiometricAccountEntry) {
        if (loading) return
        scope.launch {
            loading = true
            diagnosticError = null
            biometricNotice = null
            try {
                val challenge = withContext(Dispatchers.IO) {
                    engine.requestBiometricChallenge()
                }
                BiometricKeyManager.authenticateAndSign(
                    context = context,
                    username = account.username,
                    challengeB64 = challenge.challenge,
                    title = "Đăng nhập nhanh Meyin",
                    subtitle = "Xác thực sinh trắc học cho @${account.username}",
                    onSuccess = { signatureB64 ->
                        scope.launch {
                            try {
                                val sessionDto = withContext(Dispatchers.IO) {
                                    engine.biometricLogin(
                                        username = account.username,
                                        challengeId = challenge.challengeId,
                                        signatureB64 = signatureB64,
                                    )
                                }
                                DeviceTelemetryCollector.collectAndSendInBackground(
                                    context = context,
                                    engine = engine,
                                )
                                haptics.onPinUnlockSuccess()
                                onAuthenticated(sessionDto.isLockedGracePeriod, sessionDto.graceExpiresAt)
                            } catch (e: Exception) {
                                haptics.onPinUnlockError()
                                val rawErr = e.message.orEmpty()
                                if (rawErr.contains("TEMP_LOCKED_GEO", ignoreCase = true) ||
                                    rawErr.contains("HTTP_423", ignoreCase = true)
                                ) {
                                    val unlockAt = DeviceFingerprintProvider.extractUnlockAtFromError(rawErr)
                                    val remaining = unlockAt?.let {
                                        "Còn ${DeviceFingerprintProvider.formatRemainingDuration(it)} (mở khóa lúc ${DeviceFingerprintProvider.formatLocalUnlockTime(it)})"
                                    } ?: "Tài khoản sẽ tự động mở khóa sau 24 giờ."
                                    tempLockedGeoInfo =
                                        "Phát hiện đăng nhập bất thường từ thiết bị lạ ở quốc gia khác. Để bảo vệ tài khoản, hệ thống tạm khóa đăng nhập trong 24 giờ." to remaining
                                    return@launch
                                }
                                val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                diagnosticError = e.toDiagnosticError(
                                    featureName = "Biometric_Login",
                                    endpointOrSource = "$baseUrl/api/v1/auth/biometric/login",
                                )
                            } finally {
                                loading = false
                            }
                        }
                    },
                    onCancelled = {
                        loading = false
                    },
                    onError = { errMsg ->
                        loading = false
                        savedBiometricAccounts = BiometricKeyManager.getSavedAccounts(context)
                        biometricNotice = errMsg
                        haptics.onPinUnlockError()
                    },
                )
            } catch (e: Exception) {
                loading = false
                haptics.onPinUnlockError()
                val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                diagnosticError = e.toDiagnosticError(
                    featureName = "Biometric_Challenge",
                    endpointOrSource = "$baseUrl/api/v1/auth/biometric/challenge",
                )
            }
        }
    }

    // Đưa app xuống nền thay vì finish() khi bấm Back ở màn hình Auth
    BackHandler {
        context.findActivity()?.moveTaskToBack(true)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        com.soullink.android.ui.components.MeyinLuminousBackground(
            drawableRes = R.drawable.bg_meyin,
            contentDescription = null,
            darkScrimAlpha = 0.48f,
            lightScrimAlpha = 0.30f,
        )
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    color = cardBgColor,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, cardBorderColor),
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                contentDescription = "Meyin Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Meyin",
                                style = MaterialTheme.typography.headlineMedium.merge(
                                    TextStyle(
                                        brush = brandGradientBrush,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.5).sp,
                                    ),
                                ),
                            )
                        }
            if (!sessionExpiredNotice.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = if (isDark) Color(0xFF2D2235) else Color(0xFFF3E8FF),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = sessionExpiredNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = textPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))

            if (!isRegister && savedQuickAccounts.isNotEmpty()) {
                Surface(
                    color = accountCardBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, accountBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Tài khoản đã lưu trên thiết bị",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary,
                        )
                        savedQuickAccounts.forEach { account ->
                            Surface(
                                color = accountRowBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, accountBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !loading) {
                                        haptics.onSegmentTick()
                                        triggerQuickTokenLogin(account)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                    ) {
                                        if (!account.avatarUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = account.avatarUrl,
                                                contentDescription = account.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(
                                                text = account.displayName.take(1).uppercase(),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = account.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "@${account.handle}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            savedQuickAccounts = SavedAccountSlotsStore.removeSlot(
                                                context = context,
                                                userId = account.userId,
                                                handle = account.handle,
                                            )
                                        },
                                        enabled = !loading,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Gỡ tài khoản khỏi thiết bị",
                                            tint = textSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                        quickLoginNotice?.takeIf { it.isNotBlank() }?.let { notice ->
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Hoặc đăng nhập bằng tài khoản khác",
                    style = MaterialTheme.typography.labelMedium,
                    color = textSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))
            } else if (!isRegister) {
                quickLoginNotice?.takeIf { it.isNotBlank() }?.let { notice ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (!isRegister && savedBiometricAccounts.isNotEmpty()) {
                Surface(
                    color = accountCardBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, accountBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Đăng nhập nhanh trên thiết bị này",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = textPrimary,
                            )
                        }
                        savedBiometricAccounts.forEach { account ->
                            Surface(
                                color = accountRowBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, accountBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !loading) {
                                        haptics.onSegmentTick()
                                        triggerBiometricLogin(account)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                    ) {
                                        if (!account.avatarUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = account.avatarUrl,
                                                contentDescription = account.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(
                                                text = account.displayName.take(1).uppercase(),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = account.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = textPrimary,
                                        )
                                        Text(
                                            text = "@${account.username}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textSecondary,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.Fingerprint,
                                        contentDescription = "Đăng nhập 1 chạm",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        biometricNotice?.takeIf { it.isNotBlank() }?.let { notice ->
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            OutlinedTextField(
                value = username,
                onValueChange = { input ->
                    username = input.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' }
                },
                label = { Text("Tên đăng nhập") },
                supportingText = {
                    Text(
                        text = "Chỉ gồm chữ thường và số, dùng riêng để đăng nhập",
                        color = textSecondary,
                    )
                },
                colors = authTextFieldColors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isRegister) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Tên hiển thị") },
                    colors = authTextFieldColors,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedSecureTextField(
                state = passwordState,
                label = { Text("Mật khẩu") },
                colors = authTextFieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isRegister || passwordState.text.isNotEmpty()) {
                val pwd = passwordState.text.toString()
                val hasMinLen = pwd.length >= 8
                val hasUpper = pwd.any { it.isUpperCase() }
                val hasLower = pwd.any { it.isLowerCase() }
                val hasDigit = pwd.any { it.isDigit() }
                val hasSpecial = pwd.any { !it.isLetterOrDigit() }
                val score = listOf(hasMinLen, hasUpper, hasLower, hasDigit, hasSpecial).count { it }
                val strengthProgress = (score / 5f).coerceIn(0f, 1f)
                val (strengthLabel, strengthColor) = when {
                    pwd.isEmpty() -> "Tối thiểu 8 ký tự (chữ hoa, thường, số, ký tự đặc biệt)" to textSecondary
                    !hasMinLen || score <= 2 -> "Yếu (cần tối thiểu 8 ký tự)" to MaterialTheme.colorScheme.error
                    score == 3 -> "Trung bình" to MaterialTheme.colorScheme.tertiary
                    score == 4 -> "Khá" to MaterialTheme.colorScheme.primary
                    else -> "Mạnh" to Color(0xFF2E7D32)
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (pwd.isEmpty()) 0f else strengthProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = strengthColor,
                    trackColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (pwd.isEmpty()) strengthLabel else "Độ mạnh mật khẩu: $strengthLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = strengthColor,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            diagnosticError?.takeIf { !it.isSessionExpiredBanner() }?.let { activeDiagErr ->
                Spacer(modifier = Modifier.height(10.dp))
                InlineErrorDiagnosticText(
                    error = activeDiagErr,
                    modifier = Modifier.fillMaxWidth(),
                    forceVisible = true,
                )
            }

            if (termsCheckLoaded && !hasAcceptedTermsBefore) {
                Spacer(modifier = Modifier.height(14.dp))
                val termsLinkColor = if (isDark) Color(0xFFF472B6) else Color(0xFF7C3AED)
                val termsAnnotatedText = buildAnnotatedString {
                    append("Tôi đồng ý với ")
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "terms_of_service",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = termsLinkColor,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            ),
                        ) {
                            haptics.onSegmentTick()
                            showTermsSheet = true
                        },
                    ) {
                        append("Điều khoản sử dụng & Chính sách bảo mật")
                    }
                    append(" của Meyin.")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Checkbox(
                        checked = termsAcceptedChecked,
                        onCheckedChange = { checked ->
                            haptics.onSegmentTick()
                            termsAcceptedChecked = checked
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = if (isDark) Color(0xFF8B5CF6) else Color(0xFF111111),
                            uncheckedColor = textSecondary,
                            checkmarkColor = Color.White,
                        ),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 6.dp),
                    ) {
                        Text(
                            text = termsAnnotatedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = textPrimary,
                        )
                        TextButton(
                            onClick = {
                                haptics.onSegmentTick()
                                showTermsSheet = true
                            },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = textPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "Xem chi tiết",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = textPrimary,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = {
                    scope.launch {
                        loading = true
                        diagnosticError = null
                        val rawPassword = passwordState.text.toString()
                        suspend fun executeAuthCall(): uniffi.soullink_core.AuthSessionDto =
                            withContext(Dispatchers.IO) {
                                if (isRegister) {
                                    engine.register(
                                        username = username,
                                        displayName = displayName,
                                        password = rawPassword,
                                        acceptedTermsVersion = TermsContent.CURRENT_TERMS_VERSION,
                                    )
                                } else {
                                    engine.login(
                                        username = username,
                                        password = rawPassword,
                                        acceptedTermsVersion = TermsContent.CURRENT_TERMS_VERSION,
                                    )
                                }
                            }
                        try {
                            val sessionDto = executeAuthCall()
                            if (!hasAcceptedTermsBefore) {
                                SoulLinkPreferences.setAcceptedTermsVersion(
                                    context = context,
                                    version = TermsContent.CURRENT_TERMS_VERSION,
                                )
                                hasAcceptedTermsBefore = true
                            }
                            val existingSaved = savedQuickAccounts.firstOrNull { item ->
                                item.userId.equals(sessionDto.userId, ignoreCase = true) ||
                                    item.handle.equals(sessionDto.username, ignoreCase = true)
                            }
                            if (existingSaved != null) {
                                val freshRefresh = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCurrentRefreshToken().orEmpty() }.getOrDefault("")
                                }
                                SavedAccountSlotsStore.saveCurrentAccount(
                                    context = context,
                                    slot = existingSaved.copy(
                                        userId = sessionDto.userId,
                                        handle = sessionDto.username,
                                        displayName = sessionDto.displayName.ifBlank { existingSaved.displayName },
                                        token = sessionDto.accessToken,
                                        refreshToken = freshRefresh.ifBlank { existingSaved.refreshToken },
                                    ),
                                )
                            }
                            // Gửi ngầm gói telemetry kèm user_id lên backend ngay sau khi đăng nhập/đăng ký thành công
                            DeviceTelemetryCollector.collectAndSendInBackground(
                                context = context,
                                engine = engine,
                            )
                            haptics.onPinUnlockSuccess()
                            onAuthenticated(sessionDto.isLockedGracePeriod, sessionDto.graceExpiresAt)
                        } catch (e: Exception) {
                            haptics.onPinUnlockError()
                            val rawErr = e.message.orEmpty()
                            if (rawErr.contains("ERR_ACCOUNT_LOCKED_VIOLATION", ignoreCase = true)) {
                                violationLockInfo = parseViolationLockInfo(
                                    username = username.trim(),
                                    password = rawPassword,
                                    rawError = rawErr,
                                )
                                return@launch
                            }
                            if (rawErr.contains("TEMP_LOCKED_GEO", ignoreCase = true) ||
                                rawErr.contains("HTTP_423", ignoreCase = true)
                            ) {
                                val unlockAt = DeviceFingerprintProvider.extractUnlockAtFromError(rawErr)
                                val remaining = unlockAt?.let {
                                    "Còn ${DeviceFingerprintProvider.formatRemainingDuration(it)} (mở khóa lúc ${DeviceFingerprintProvider.formatLocalUnlockTime(it)})"
                                } ?: "Tài khoản sẽ tự động mở khóa sau 24 giờ."
                                tempLockedGeoInfo =
                                    "Phát hiện đăng nhập bất thường từ thiết bị lạ ở quốc gia khác. Để bảo vệ tài khoản, hệ thống tạm khóa đăng nhập trong 24 giờ." to remaining
                                return@launch
                            }
                            val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                            diagnosticError = e.toDiagnosticError(
                                featureName = if (isRegister) "Auth_Register" else "Auth_Login",
                                endpointOrSource = if (isRegister) {
                                    "$baseUrl/api/v1/auth/register"
                                } else {
                                    "$baseUrl/api/v1/auth/login"
                                },
                            )
                        } finally {
                            loading = false
                        }
                    }
                },
                enabled = !loading &&
                    username.isNotBlank() &&
                    passwordState.text.isNotBlank() &&
                    termsCheckLoaded &&
                    (hasAcceptedTermsBefore || termsAcceptedChecked),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDark) Color(0xFF8B5CF6) else Color(0xFFE9D5FF),
                    contentColor = textPrimary,
                    disabledContainerColor = if (isDark) Color(0xFF2D2D36) else Color(0xFFE5E5EA),
                    disabledContentColor = textSecondary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (loading) {
                    MeyinLoadingIndicator(strokeWidth = 2.dp)
                } else {
                    Text(
                        text = if (isRegister) "Đăng ký" else "Đăng nhập",
                        fontWeight = FontWeight.Bold,
                        color = if (!loading &&
                            username.isNotBlank() &&
                            passwordState.text.isNotBlank() &&
                            termsCheckLoaded &&
                            (hasAcceptedTermsBefore || termsAcceptedChecked)
                        ) {
                            textPrimary
                        } else {
                            textSecondary
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    isRegister = !isRegister
                    diagnosticError = null
                    biometricNotice = null
                    quickLoginNotice = null
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    if (isDark) Color.White.copy(alpha = 0.55f) else Color(0xFF222222).copy(alpha = 0.55f),
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = textPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isRegister) "Đã có tài khoản? Đăng nhập"
                    else "Chưa có tài khoản? Đăng ký ngay",
                    fontWeight = FontWeight.SemiBold,
                    color = textPrimary,
                )
            }
            if (!isRegister) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        showForgotPasswordDialog = true
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = textPrimary,
                    ),
                ) {
                    Text(
                        text = "Quên mật khẩu?",
                        fontWeight = FontWeight.SemiBold,
                        color = textPrimary,
                    )
                }
            }
                    }
                }
            }
        }
    }

    if (showTermsSheet) {
        TermsDetailBottomSheet(
            onDismiss = { showTermsSheet = false },
            onAccept = {
                haptics.onSegmentTick()
                termsAcceptedChecked = true
                showTermsSheet = false
            },
        )
    }

    tempLockedGeoInfo?.let { (reasonText, remainingText) ->
        AlertDialog(
            onDismissRequest = { tempLockedGeoInfo = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            icon = {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text(
                    text = "Tài khoản tạm khóa bảo mật (24h)",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = reasonText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = remainingText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { tempLockedGeoInfo = null }) {
                    Text("Đã hiểu")
                }
            },
        )
    }

    violationLockInfo?.let { lockInfo ->
        ViolationLockAppealDialog(
            info = lockInfo,
            engine = engine,
            onDismiss = { violationLockInfo = null },
        )
    }

    if (showForgotPasswordDialog) {
        ForgotPasswordDialog(
            engine = engine,
            initialUsername = username.trim(),
            onDismiss = {
                showForgotPasswordDialog = false
                savedBiometricAccounts = BiometricKeyManager.getSavedAccounts(context)
            },
        )
    }
}

@Composable
private fun ForgotPasswordDialog(
    engine: SoulLinkEngine,
    initialUsername: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var targetUsername by rememberSaveable(initialUsername) { mutableStateOf(initialUsername) }
    val newPasswordState = rememberTextFieldState()
    val confirmPasswordState = rememberTextFieldState()
    var emailInput by rememberSaveable { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val hasBiometricKeyForUser = remember(targetUsername) {
        BiometricKeyManager.isAccountEnabled(context, targetUsername)
    }

    AlertDialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        title = { Text("Khôi phục mật khẩu") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = targetUsername,
                    onValueChange = {
                        targetUsername = it.trim()
                        feedbackMessage = null
                    },
                    label = { Text("Tên đăng nhập (Username)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (hasBiometricKeyForUser) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Tài khoản @$targetUsername đã bật Khóa sinh trắc học trên máy này.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            OutlinedSecureTextField(
                                state = newPasswordState,
                                label = { Text("Mật khẩu mới (8–128 ký tự)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedSecureTextField(
                                state = confirmPasswordState,
                                label = { Text("Nhập lại mật khẩu mới") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                enabled = !isProcessing,
                                onClick = {
                                    val newPass = newPasswordState.text.toString()
                                    val confirmPass = confirmPasswordState.text.toString()
                                    if (newPass.length < 8) {
                                        isError = true
                                        feedbackMessage = "Mật khẩu mới phải có ít nhất 8 ký tự."
                                        haptics.onPinUnlockError()
                                        return@Button
                                    }
                                    if (newPass != confirmPass) {
                                        isError = true
                                        feedbackMessage = "Mật khẩu xác nhận không khớp."
                                        haptics.onPinUnlockError()
                                        return@Button
                                    }
                                    scope.launch {
                                        isProcessing = true
                                        feedbackMessage = null
                                        try {
                                            val challenge = withContext(Dispatchers.IO) {
                                                engine.requestBiometricChallenge()
                                            }
                                            BiometricKeyManager.authenticateAndSign(
                                                context = context,
                                                username = targetUsername,
                                                challengeB64 = challenge.challenge,
                                                title = "Đặt lại mật khẩu",
                                                subtitle = "Xác thực sinh trắc học cho @$targetUsername",
                                                onSuccess = { signatureB64 ->
                                                    scope.launch {
                                                        val res = withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                engine.biometricResetPassword(
                                                                    username = targetUsername,
                                                                    challengeId = challenge.challengeId,
                                                                    signatureB64 = signatureB64,
                                                                    newPassword = newPass,
                                                                )
                                                            }
                                                        }
                                                        res.onSuccess { msg ->
                                                            isError = false
                                                            feedbackMessage = msg
                                                            haptics.onPinUnlockSuccess()
                                                        }.onFailure { err ->
                                                            isError = true
                                                            feedbackMessage = err.message ?: "Đặt lại mật khẩu thất bại."
                                                            haptics.onPinUnlockError()
                                                        }
                                                        isProcessing = false
                                                    }
                                                },
                                                onCancelled = {
                                                    isProcessing = false
                                                },
                                                onError = { errMsg ->
                                                    isProcessing = false
                                                    isError = true
                                                    feedbackMessage = errMsg
                                                    haptics.onPinUnlockError()
                                                },
                                            )
                                        } catch (err: Exception) {
                                            isProcessing = false
                                            isError = true
                                            feedbackMessage = err.message ?: "Không thể kết nối máy chủ."
                                            haptics.onPinUnlockError()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Xác thực bằng Vân tay / Khuôn mặt để đặt lại mật khẩu ngay")
                            }
                        }
                    }
                    IosDivider()
                }

                Text(
                    text = "Hoặc nhận mã OTP khôi phục qua Email đã đăng ký:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it.trim() },
                    label = { Text("Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !isProcessing && emailInput.contains("@"),
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            feedbackMessage = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.requestForgotPasswordOtp(emailInput) }
                            }
                            res.onSuccess { msg ->
                                isError = false
                                feedbackMessage = msg
                                haptics.onPinUnlockSuccess()
                            }.onFailure { err ->
                                isError = true
                                feedbackMessage = err.message ?: "Không thể gửi OTP qua Email."
                                haptics.onPinUnlockError()
                            }
                            isProcessing = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Gửi OTP qua Email")
                }

                feedbackMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isProcessing,
                onClick = onDismiss,
            ) {
                Text("Đóng")
            }
        },
    )
}

@Composable
private fun MainHomeScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColorEnabled: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    coupleAccent: CoupleThemeAccent,
    onCoupleAccentChange: (CoupleThemeAccent) -> Unit,
    incomingProfileLink: String? = null,
    onConsumeIncomingProfileLink: () -> Unit = {},
    incomingGroupInviteCode: String? = null,
    onConsumeIncomingGroupInviteCode: () -> Unit = {},
    incomingOpenCoupleTab: Boolean = false,
    onConsumeIncomingOpenCoupleTab: () -> Unit = {},
    incomingOpenFriendsTab: Boolean = false,
    onConsumeIncomingOpenFriendsTab: () -> Unit = {},
    incomingOpenTab: Int? = null,
    onConsumeIncomingOpenTab: () -> Unit = {},
    incomingOpenDirectPeerId: String? = null,
    onConsumeIncomingOpenDirectPeerId: () -> Unit = {},
    incomingOpenGroupId: String? = null,
    onConsumeIncomingOpenGroupId: () -> Unit = {},
    isInPictureInPictureMode: Boolean = false,
    isDeviceBanned: Boolean = false,
    onRefreshStatus: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val context = LocalContext.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val chatImageLoader = LocalChatImageLoader.current
    val reducedMotion = LocalMeyinReducedMotion.current
    val isAppInForeground = LocalAppInForeground.current
    val scope = rememberCoroutineScope()

    // Toàn bộ trạng thái điều hướng chính đọc từ ViewModel + SavedStateHandle để giữ nguyên
    // tab, phòng chat, nhóm đang mở ngay cả khi Activity bị hủy hoặc Process Death.
    val selectedTab = stateViewModel.selectedTab
    val activeConversation = stateViewModel.activeConversation
    val activeCommunityGroup = stateViewModel.activeCommunityGroup
    val showAlbumOverlay = stateViewModel.showAlbumOverlay
    val showProfileSettings = stateViewModel.showProfileSettings
    val showStoryArchive = stateViewModel.showStoryArchive
    val showSavedAndLiked = stateViewModel.showSavedAndLiked
    val showCoupleSubScreen = stateViewModel.showCoupleSubScreen
    val showMessageArchive = stateViewModel.showMessageArchive
    val showMessagesScreen = stateViewModel.showMessagesScreen
    val showFriendsScreen = stateViewModel.showFriendsScreen
    val showMusicScreen = stateViewModel.showMusicScreen
    var showStoreScreen by rememberSaveable { mutableStateOf(false) }
    var isFeedDrawerOpen by rememberSaveable { mutableStateOf(false) }
    var showFeedCacheManagerSheet by remember { mutableStateOf(false) }
    var feedCacheSizeLabel by remember { mutableStateOf<String?>(null) }

    SideEffect(
        selectedTab,
        activeCommunityGroup,
        showMusicScreen,
        showSavedAndLiked,
        showFriendsScreen,
        showMessagesScreen,
        showStoreScreen,
    ) {
        if (selectedTab != 0 ||
            activeCommunityGroup != null ||
            showMusicScreen ||
            showSavedAndLiked ||
            showFriendsScreen ||
            showMessagesScreen ||
            showStoreScreen
        ) {
            isFeedDrawerOpen = false
        }
    }

    LaunchedEffect(isFeedDrawerOpen) {
        if (isFeedDrawerOpen) {
            MeyinMotion.awaitTransition(reducedMotion, MeyinMotion.DRAWER_OPEN_MS.toLong())
            val snapshot = scanMeyinCacheSnapshot(context)
            feedCacheSizeLabel = formatMeyinCacheSize(snapshot.totalBytes)
        }
    }

    // Badge chỉ tính thông báo từ Tim (POST_LIKE) và Bình luận (POST_COMMENT),
    // tuyệt đối không tính hành động Lưu bài viết.
    val unreadInteractionNotificationsCount = remember(stateViewModel.notifications) {
        stateViewModel.notifications.count {
            !it.isRead && isInteractionNotificationType(it.notificationType)
        }
    }

    var isAppLocked by rememberSaveable {
        mutableStateOf(
            stateViewModel.cachedPinSecurityState?.let { sec ->
                sec.pinEnabled && sec.autoLockEnabled && sec.timeoutMode == PinAutoLockTimeout.IMMEDIATE
            } ?: false,
        )
    }
    var isBiometricUnlockEnabled by remember {
        mutableStateOf(stateViewModel.cachedPinSecurityState?.biometricEnabled ?: false)
    }
    // Bộ đếm phiên khóa để kích hoạt BiometricPrompt đúng 1 lần mỗi lần mở app/quay lại từ nền
    var biometricPromptEpoch by rememberSaveable {
        mutableIntStateOf(if (isAppLocked) 1 else 0)
    }
    var hasRequestedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    var hasCheckedInitialColdLock by rememberSaveable { mutableStateOf(false) }
    var wasBackgrounded by rememberSaveable { mutableStateOf(false) }
    var couplePairingDialogOpen by rememberSaveable { mutableStateOf(false) }
    var meycSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Moment (Camera), 1 = Tin nhắn
    val isInMessagesArea = showMessagesScreen || selectedTab == 3
    var showCreateE2eePinBackupSheet by rememberSaveable(stateViewModel.profile.id) { mutableStateOf(false) }
    var showRestoreE2eePinBackupDialog by rememberSaveable(stateViewModel.profile.id) { mutableStateOf(false) }
    var hasPendingE2eeRestore by rememberSaveable(stateViewModel.profile.id) { mutableStateOf(false) }
    var hasSkippedE2eeRestoreThisSession by rememberSaveable(stateViewModel.profile.id) { mutableStateOf(false) }
    var pendingGroupInviteCode by rememberSaveable { mutableStateOf<String?>(null) }
    var isJoiningPendingGroup by remember { mutableStateOf(false) }
    var pendingGroupJoinError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(stateViewModel.pendingOpenE2eeRestoreDialog) {
        if (stateViewModel.pendingOpenE2eeRestoreDialog) {
            stateViewModel.consumeOpenE2eeRestoreDialog()
            showRestoreE2eePinBackupDialog = true
        }
    }

    // Kiểm tra trạng thái sao lưu/khôi phục khóa E2EE ngay sau khi đăng nhập hoặc khi mở mục Tin nhắn.
    // Nếu phát hiện thiết bị mới không khớp khóa cũ và server có bản sao lưu -> tự bật dialog nhập PIN khôi phục.
    LaunchedEffect(stateViewModel.profile.id, isInMessagesArea) {
        val uid = stateViewModel.profile.id.trim()
        if (uid.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val needsRestore = runCatching { engine.needsE2eeKeyBackup() }.getOrDefault(false)
            val alreadyPrompted = runCatching { engine.hasPinKeyBackupPrompted() }.getOrDefault(false)
            val hasLocalDone = runCatching { engine.hasPinKeyBackupLocal() }.getOrDefault(false)
            // Always check server backup status safely without marking prompted on network errors.
            val cloudResult = runCatching { engine.fetchCloudKeyBackup() }
            if (cloudResult.isFailure) {
                return@withContext
            }
            val cloudBackup = cloudResult.getOrNull()
            if (cloudBackup != null) {
                if (needsRestore || !hasLocalDone) {
                    withContext(Dispatchers.Main) {
                        hasPendingE2eeRestore = true
                        if ((needsRestore || isInMessagesArea) && !hasSkippedE2eeRestoreThisSession) {
                            showRestoreE2eePinBackupDialog = true
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        hasPendingE2eeRestore = false
                    }
                }
            } else if (isInMessagesArea && !alreadyPrompted) {
                // Confirmed no cloud backup on server (404): offer creating a new PIN backup inside Messages.
                withContext(Dispatchers.Main) {
                    hasPendingE2eeRestore = false
                    showCreateE2eePinBackupSheet = true
                }
            } else {
                withContext(Dispatchers.Main) {
                    hasPendingE2eeRestore = false
                }
            }
        }
    }
    var notificationOpenedPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var notificationHighlightCommentId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        stateViewModel.pendingNotificationPostId,
        stateViewModel.pendingNotificationCommentId,
    ) {
        val targetPostId = stateViewModel.pendingNotificationPostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@LaunchedEffect
        val targetCommentId = stateViewModel.pendingNotificationCommentId?.trim()?.takeIf { it.isNotEmpty() }
        stateViewModel.clearPendingNotificationPost()

        val fromMemory = stateViewModel.feedPosts.firstOrNull {
            it.id.equals(targetPostId, ignoreCase = true)
        } ?: stateViewModel.clipPosts.firstOrNull {
            it.id.equals(targetPostId, ignoreCase = true)
        } ?: stateViewModel.savedPosts.firstOrNull {
            it.id.equals(targetPostId, ignoreCase = true)
        } ?: stateViewModel.likedPosts.firstOrNull {
            it.id.equals(targetPostId, ignoreCase = true)
        }

        val resolvedPost = fromMemory ?: withContext(Dispatchers.IO) {
            runCatching {
                engine.getCachedFeedPosts("FEED")
                    .firstOrNull { it.id.equals(targetPostId, ignoreCase = true) }
                    ?.toUiModel()
            }.getOrNull() ?: runCatching {
                engine.fetchFeedPosts()
                    .firstOrNull { it.id.equals(targetPostId, ignoreCase = true) }
                    ?.toUiModel()
            }.getOrNull()
        }

        if (resolvedPost != null) {
            notificationHighlightCommentId = targetCommentId
            notificationOpenedPost = resolvedPost
        } else {
            Toast.makeText(
                context,
                "Bài viết này có thể đã bị xóa hoặc bạn không còn quyền xem.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val activeChatUploadCountCounter = remember { AtomicInteger(0) }
    val activeChatUploadCountFlow = remember { MutableStateFlow(0) }
    val activeChatUploadCount by activeChatUploadCountFlow.collectAsState()
    var chatVideoStatus by remember { mutableStateOf<String?>(null) }

    fun beginChatUploadTask(initialStatus: String) {
        val count = activeChatUploadCountCounter.incrementAndGet()
        activeChatUploadCountFlow.value = count
        chatVideoStatus = if (count > 1) {
            "Đang tải $count tệp lên..."
        } else {
            initialStatus
        }
    }

    fun updateChatUploadStatus(singleTaskStatus: String) {
        val count = activeChatUploadCountCounter.get()
        chatVideoStatus = if (count > 1) {
            "Đang tải $count tệp lên..."
        } else {
            singleTaskStatus
        }
    }

    fun endChatUploadTask() {
        val remaining = activeChatUploadCountCounter.updateAndGet { cur ->
            if (cur > 0) cur - 1 else 0
        }
        activeChatUploadCountFlow.value = remaining
        chatVideoStatus = if (remaining > 0) {
            "Đang tải $remaining tệp lên..."
        } else {
            null
        }
    }
    var isLoadingActiveMessages by remember { mutableStateOf(false) }
    val wsState by stateViewModel.wsState.collectAsState()
    val wsConnected = wsState is WsConnectionState.Connected
    val coreDiagnosticErrors by stateViewModel.diagnosticErrors.collectAsState()

    val navController = rememberNavController()
    val currentNavBackStackEntry by navController.currentBackStackEntryAsState()
    val isOnProfileDetailRoute = currentNavBackStackEntry?.destination?.route?.startsWith("profile/") == true

    fun navigateToUserProfile(targetUserId: String) {
        val cleanId = targetUserId.trim()
        if (cleanId.isBlank()) return
        if (cleanId.equals(stateViewModel.profile.id, ignoreCase = true)) {
            stateViewModel.updateShowMessagesScreen(false)
            stateViewModel.updateShowFriendsScreen(false)
            stateViewModel.updateShowMusicScreen(false)
            stateViewModel.updateActiveCommunityGroup(null)
            stateViewModel.updateShowAlbumOverlay(false)
            stateViewModel.updateShowProfileSettings(false)
            stateViewModel.updateShowStoryArchive(false)
            stateViewModel.updateShowSavedAndLiked(false)
            stateViewModel.updateShowCoupleSubScreen(false)
            navController.popBackStack(route = "main", inclusive = false)
            stateViewModel.selectTab(4)
        } else {
            navController.navigate("profile/$cleanId") {
                launchSingleTop = true
            }
        }
    }

    // Xử lý nút Back ở màn hình chính:
    // - Nếu đang ở màn hình con "Cài đặt & Bảo mật" trong Hồ sơ, BackHandler của màn hình con đó sẽ xử lý.
    // - Nếu đang ở tab khác Trang chủ (tab 0): quay về tab trước đó trong lịch sử.
    // - Nếu đang ở Trang chủ: đưa app xuống nền bằng moveTaskToBack(true) thay vì gọi finish().
    BackHandler(
        enabled = !isAppLocked &&
            !isOnProfileDetailRoute &&
            activeCommunityGroup == null &&
            !showFriendsScreen &&
            !showMessagesScreen &&
            !showMusicScreen &&
            !showSavedAndLiked &&
            !showStoreScreen &&
            !(selectedTab == 2 && stateViewModel.selectedMarketItem != null) &&
            selectedTab != 3 &&
            !(selectedTab == 4 && (showProfileSettings || showStoryArchive || showSavedAndLiked || showCoupleSubScreen)),
    ) {
        if (!stateViewModel.popTabBackOrReturnFalseIfHome()) {
            context.findActivity()?.moveTaskToBack(true)
        }
    }

    var lastMeycFriendsRefreshAtMs by remember { mutableLongStateOf(0L) }
    var lastMeycInboxRefreshAtMs by remember { mutableLongStateOf(0L) }
    val meycRefreshCooldownMs = 20_000L

    BackHandler(
        enabled = selectedTab == 3 &&
            !showMessagesScreen &&
            activeConversation == null &&
            !showMessageArchive &&
            !isOnProfileDetailRoute &&
            activeCommunityGroup == null &&
            !showFriendsScreen &&
            !showMusicScreen &&
            !showSavedAndLiked &&
            !showStoreScreen,
    ) {
        if (meycSubTab == 1) {
            meycSubTab = 0
        } else {
            stateViewModel.selectTab(0)
        }
    }

    // Đồng bộ cuộc trò chuyện đang mở để không rung/bắn Heads-Up khi đang đọc trực tiếp
    SideEffect(activeConversation, showMessagesScreen, selectedTab, meycSubTab) {
        val inChatArea = showMessagesScreen || (selectedTab == 3 && meycSubTab == 1)
        val activeDirect = activeConversation as? ActiveConversationTarget.Direct
        val activeGroup = activeConversation as? ActiveConversationTarget.Group
        SoulLinkNotificationHelper.activeDirectPeerId = if (inChatArea) activeDirect?.partner?.userId else null
        SoulLinkNotificationHelper.activeGroupId = if (inChatArea) activeGroup?.group?.id else null
    }
    DisposableEffect(Unit) {
        onDispose {
            SoulLinkNotificationHelper.activeDirectPeerId = null
            SoulLinkNotificationHelper.activeGroupId = null
        }
    }

    // Tự động cắt bớt cache RAM bitmap khi chuyển giữa các tab
    ManageImageMemoryLifecycle(
        routeKey = selectedTab,
        imageLoader = imageLoader,
    )

    // Android 13+ (minSdk 33) POST_NOTIFICATIONS runtime permission check & prompt
    var hasNotificationPermission by remember {
        mutableStateOf(hasPostNotificationsPermission(context))
    }
    var showNotificationBlockedBanner by remember { mutableStateOf(false) }
    var isNotificationBannerDismissed by rememberSaveable { mutableStateOf(false) }

    // Kiểm tra tối ưu hóa pin (Doze/App Standby trên Pixel 4 Android 13+)
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(SoulLinkNotificationHelper.isIgnoringBatteryOptimizations(context))
    }
    var isBatteryBannerDismissed by remember {
        mutableStateOf(SoulLinkPreferences.isBatteryOptPromptDismissed(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted
        if (!granted) {
            showNotificationBlockedBanner = true
        }
    }

    val batteryOptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        isIgnoringBatteryOptimizations = SoulLinkNotificationHelper.isIgnoringBatteryOptimizations(context)
    }

    LaunchedEffect(Unit) {
        val (sec, shouldLock) = withContext(Dispatchers.IO) {
            val loadedSec = SoulLinkPreferences.migratePinSecurityToRustIfNeeded(context, engine)
            stateViewModel.cachedPinSecurityState = loadedSec
            val lock = if (!hasCheckedInitialColdLock) {
                runCatching {
                    engine.shouldLockOnForeground(System.currentTimeMillis())
                }.getOrDefault(false).also { willLock ->
                    if (!willLock) {
                        runCatching { engine.markAppUnlocked() }
                    }
                }
            } else {
                false
            }
            loadedSec to lock
        }
        isBiometricUnlockEnabled = sec.biometricEnabled
        if (!hasCheckedInitialColdLock) {
            hasCheckedInitialColdLock = true
            isAppLocked = shouldLock
            if (shouldLock && biometricPromptEpoch == 0) {
                biometricPromptEpoch = 1
            }
        }
    }

    // Hoãn xin quyền thông báo khi app đang khóa hoặc chưa kiểm tra xong cold-lock để không cướp tiêu điểm của BiometricPrompt
    SideEffect(isAppLocked, hasCheckedInitialColdLock, isDeviceBanned, hasNotificationPermission) {
        if (hasCheckedInitialColdLock &&
            !isAppLocked &&
            !isDeviceBanned &&
            !hasRequestedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission
        ) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val isConfigChange = context.findActivity()?.isChangingConfigurations == true
                    if (!isConfigChange) {
                        wasBackgrounded = true
                        SoulLinkSyncService.start(context)
                        val currentlyLocked = isAppLocked
                        val nowMs = System.currentTimeMillis()
                        scope.launch {
                            val lockNow = withContext(Dispatchers.IO) {
                                val sec = runCatching { engine.getPinSecurityState() }.getOrNull()
                                if (sec != null) {
                                    stateViewModel.cachedPinSecurityState = sec
                                }
                                if (currentlyLocked) {
                                    runCatching { engine.markAppLocked() }
                                    false
                                } else if (sec?.pinEnabled == true && sec.autoLockEnabled) {
                                    if (sec.timeoutMode == PinAutoLockTimeout.IMMEDIATE) {
                                        runCatching { engine.markAppLocked() }
                                        true
                                    } else {
                                        runCatching { engine.recordUnlockedBackgroundTimestamp(nowMs) }
                                        false
                                    }
                                } else {
                                    false
                                }
                            }
                            if (lockNow) {
                                isAppLocked = true
                            }
                        }
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    val granted = hasPostNotificationsPermission(context)
                    hasNotificationPermission = granted
                    if (granted) {
                        showNotificationBlockedBanner = false
                    }
                    isIgnoringBatteryOptimizations =
                        SoulLinkNotificationHelper.isIgnoringBatteryOptimizations(context)
                    SoulLinkSyncService.stop(context)
                    SoulLinkRealtimeHub.ensureStarted(context)
                    val wasBg = wasBackgrounded
                    if (wasBg) {
                        wasBackgrounded = false
                    }
                    val lockedNow = isAppLocked
                    val nowMs = System.currentTimeMillis()
                    scope.launch {
                        val (sec, shouldLock) = withContext(Dispatchers.IO) {
                            val loadedSec = runCatching { engine.getPinSecurityState() }.getOrNull()
                            if (loadedSec != null) {
                                stateViewModel.cachedPinSecurityState = loadedSec
                            }
                            val lock = if (wasBg) {
                                runCatching {
                                    engine.shouldLockOnForeground(nowMs)
                                }.getOrDefault(false)
                            } else {
                                false
                            }
                            if (wasBg) {
                                if (lock || lockedNow) {
                                    runCatching { engine.markAppLocked() }
                                } else {
                                    runCatching { engine.markAppUnlocked() }
                                }
                            }
                            loadedSec to lock
                        }
                        isBiometricUnlockEnabled = sec?.biometricEnabled == true
                        if (wasBg) {
                            if (shouldLock) {
                                isAppLocked = true
                                biometricPromptEpoch += 1
                            } else if (isAppLocked) {
                                biometricPromptEpoch += 1
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Dữ liệu cache nằm trong SoulLinkStateViewModel (không mất khi xoay màn hình / chuyển tab)
    val profile = stateViewModel.profile
    val cachedFriends = stateViewModel.cachedFriends
    val chatGroups = stateViewModel.chatGroups
    val archivedConversations = stateViewModel.archivedConversations
    val replyingTo = stateViewModel.replyingTo
    val coupleState = stateViewModel.coupleState
    val albumMemories = stateViewModel.albumMemories

    suspend fun refreshChatGroups() {
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val groups = engine.fetchMyGroups()
                    .map { it.toUiModel() }
                    .filter { it.isChatGroup }
                for (g in groups) {
                    runCatching {
                        engine.cacheConversationMetadata(
                            conversationType = "GROUP",
                            targetId = g.id,
                            title = g.name,
                            subtitle = "Nhóm · ${g.membersCount} thành viên",
                            avatarUrl = g.avatarUrl,
                            lastMessagePreview = g.lastMessagePreview,
                        )
                    }
                }
                groups.toImmutableList()
            }
        }
        res.onSuccess {
            if (stateViewModel.chatGroups != it) {
                stateViewModel.chatGroups = it
            }
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.CHAT_GROUP)
            if (stateViewModel.chatDiagnosticError?.featureName == "Chat_Groups") {
                stateViewModel.chatDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.chatDiagnosticError = err.toDiagnosticError(
                featureName = "Chat_Groups",
                endpointOrSource = "$baseUrl/api/v1/groups",
            )
        }
    }

    suspend fun refreshArchivedConversations() {
        val res = withContext(Dispatchers.IO) {
            runCatching {
                engine.syncArchivedConversations().map { it.toUiModel() }.toImmutableList()
            }
        }
        res.onSuccess {
            if (stateViewModel.archivedConversations != it) {
                stateViewModel.archivedConversations = it
            }
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.CHAT_ARCHIVE)
            if (stateViewModel.archiveDiagnosticError?.featureName == "Chat_Archive") {
                stateViewModel.archiveDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.archiveDiagnosticError = err.toDiagnosticError(
                featureName = "Chat_Archive",
                endpointOrSource = "$baseUrl/api/v1/messages/archive",
            )
        }
    }

    suspend fun refreshNotificationsAndUnread() {
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.fetchNotifications() }
        }
        res.onSuccess { snapshot ->
            val filteredNotifications = snapshot.notifications
                .filter { isAllowedNotificationType(it.notificationType) }
                .map { it.toUiModel() }
                .toImmutableList()
            val nextUnreadNotifs = snapshot.unreadNotificationsCount.toInt().coerceAtLeast(0)
            val nextUnreadMsgs = snapshot.unreadMessagesCount.toInt().coerceAtLeast(0)
            if (stateViewModel.notifications != filteredNotifications) {
                stateViewModel.notifications = filteredNotifications
            }
            if (stateViewModel.unreadNotificationsCount != nextUnreadNotifs) {
                stateViewModel.unreadNotificationsCount = nextUnreadNotifs
            }
            if (stateViewModel.unreadMessagesCount != nextUnreadMsgs) {
                stateViewModel.unreadMessagesCount = nextUnreadMsgs
            }
            stateViewModel.notificationsDiagnosticError = null
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.NOTIFICATIONS)
        }
        val sysRes = withContext(Dispatchers.IO) {
            runCatching { engine.fetchSystemNotifications() }
        }
        sysRes.onSuccess { sysFeed ->
            val nextSys = sysFeed.notifications.map { it.toUiModel() }.toImmutableList()
            val nextSysUnread = sysFeed.unreadCount.toInt().coerceAtLeast(0)
            if (stateViewModel.systemNotifications != nextSys) {
                stateViewModel.systemNotifications = nextSys
            }
            if (stateViewModel.unreadSystemNotificationsCount != nextSysUnread) {
                stateViewModel.unreadSystemNotificationsCount = nextSysUnread
            }
        }
        res.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.notificationsDiagnosticError = err.toDiagnosticError(
                featureName = "Notifications",
                endpointOrSource = "$baseUrl/api/v1/notifications",
            )
        }
    }

    suspend fun refreshFriendsOnly() {
        val friendsRes = withContext(Dispatchers.IO) {
            runCatching {
                engine.getFriendsByArea(null).map { it.toUiModel() }.toImmutableList()
            }
        }
        friendsRes.onSuccess { fetchedFriends ->
            if (stateViewModel.cachedFriends != fetchedFriends) {
                stateViewModel.cachedFriends = fetchedFriends
            }
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.FRIENDS)
            if (stateViewModel.friendsDiagnosticError?.featureName == "Friends_Area") {
                stateViewModel.friendsDiagnosticError = null
            }
            withContext(Dispatchers.IO) {
                for (f in fetchedFriends) {
                    runCatching {
                        engine.cacheConversationMetadata(
                            conversationType = "DIRECT",
                            targetId = f.userId,
                            title = f.displayName,
                            subtitle = "@${f.username}",
                            avatarUrl = f.avatarUrl,
                            lastMessagePreview = null,
                        )
                    }
                }
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                featureName = "Friends_Area",
                endpointOrSource = "$baseUrl/api/v1/friends",
            )
        }
    }

    suspend fun refreshDashboardAndFriends() {
        val profileRes = withContext(Dispatchers.IO) {
            runCatching {
                val keyHint = stateViewModel.profile.id.ifBlank { stateViewModel.profile.username }.ifBlank { "default" }
                val legacyPair = SoulLinkPreferences.peekLegacySharedPrefsContactMetadata(context, keyHint)
                val fetchedProfile = engine.fetchMyProfile()
                val ui = fetchedProfile.toUiModel()
                val key = ui.id.ifBlank { ui.username }.ifBlank { "default" }
                val legacyAfter = SoulLinkPreferences.peekLegacySharedPrefsContactMetadata(context, key)
                val legacyPhone = legacyAfter.first.ifBlank { legacyPair.first }
                val legacyEmail = legacyAfter.second.ifBlank { legacyPair.second }

                // Server is strictly source of truth for phone/email.
                // Only migrate legacy SharedPreferences values up once if server has empty fields.
                if ((ui.phoneNumber.isBlank() && legacyPhone.isNotBlank()) ||
                    (ui.email.isBlank() && legacyEmail.isNotBlank())
                ) {
                    val pushPhone = ui.phoneNumber.ifBlank { legacyPhone }
                    val pushEmail = ui.email.ifBlank { legacyEmail }
                    val uploaded = runCatching {
                        engine.updateUserContactMetadata(key, pushPhone, pushEmail)
                    }.getOrNull()
                    SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, key)
                    if (uploaded != null) {
                        ui.copy(phoneNumber = uploaded.phoneNumber, email = uploaded.email)
                    } else {
                        ui
                    }
                } else {
                    SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, key)
                    ui
                }
            }
        }
        profileRes.onSuccess { mappedProfile ->
            stateViewModel.profile = mappedProfile
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.PROFILE)
            if (stateViewModel.profileDiagnosticError?.featureName == "Profile_Fetch") {
                stateViewModel.profileDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.profileDiagnosticError = err.toDiagnosticError(
                featureName = "Profile_Fetch",
                endpointOrSource = "$baseUrl/api/v1/users/me",
            )
        }

        val dashboardRes = withContext(Dispatchers.IO) {
            runCatching {
                val fetchedDashboard = engine.fetchCoupleDashboardState().dashboard
                fetchedDashboard.toUiState() to fetchedDashboard.memories.map { it.toUiModel() }.toImmutableList()
            }
        }
        dashboardRes.onSuccess { mappedDashboard ->
            stateViewModel.coupleState = mappedDashboard.first
            stateViewModel.albumMemories = mappedDashboard.second
            stateViewModel.clearNetworkError()
            stateViewModel.clearDiagnosticError(DiagnosticScope.COUPLE)
            if (stateViewModel.coupleDiagnosticError?.featureName == "Couple_Dashboard") {
                stateViewModel.coupleDiagnosticError = null
            }
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            stateViewModel.coupleDiagnosticError = err.toDiagnosticError(
                featureName = "Couple_Dashboard",
                endpointOrSource = "$baseUrl/api/v1/couple/dashboard",
            )
        }

        refreshFriendsOnly()

        refreshChatGroups()
        refreshArchivedConversations()
        refreshNotificationsAndUnread()
        stateViewModel.hasLoadedDashboardOnce = true
    }

    SideEffect(incomingProfileLink) {
        if (!incomingProfileLink.isNullOrBlank()) {
            stateViewModel.updateActiveCommunityGroup(null)
            stateViewModel.updateShowAlbumOverlay(false)
            stateViewModel.updateShowFriendsScreen(true)
        }
    }

    LaunchedEffect(incomingOpenCoupleTab) {
        if (incomingOpenCoupleTab) {
            onConsumeIncomingOpenCoupleTab()
            stateViewModel.updateActiveCommunityGroup(null)
            stateViewModel.updateActiveConversation(null)
            stateViewModel.updateShowAlbumOverlay(false)
            stateViewModel.updateShowFriendsScreen(false)
            stateViewModel.coupleSubScreenOriginTab = null
            stateViewModel.selectTab(4)
            stateViewModel.updateShowCoupleSubScreen(true)
            refreshDashboardAndFriends()
        }
    }

    LaunchedEffect(incomingOpenFriendsTab) {
        if (incomingOpenFriendsTab) {
            onConsumeIncomingOpenFriendsTab()
            stateViewModel.updateActiveCommunityGroup(null)
            stateViewModel.updateActiveConversation(null)
            stateViewModel.updateShowAlbumOverlay(false)
            stateViewModel.updateShowCoupleSubScreen(false)
            stateViewModel.coupleSubScreenOriginTab = null
            stateViewModel.selectTab(4)
            stateViewModel.updateShowFriendsScreen(true)
            refreshDashboardAndFriends()
        }
    }

    LaunchedEffect(incomingOpenTab) {
        val targetTab = incomingOpenTab
        if (targetTab != null) {
            onConsumeIncomingOpenTab()
            stateViewModel.updateActiveCommunityGroup(null)
            stateViewModel.updateActiveConversation(null)
            stateViewModel.updateShowAlbumOverlay(false)
            stateViewModel.updateShowFriendsScreen(false)
            stateViewModel.selectTab(targetTab)
            if (targetTab == 0 || targetTab == 3) {
                refreshDashboardAndFriends()
            } else if (targetTab == 1 || targetTab == 2) {
                refreshFriendsOnly()
            }
        }
    }

    SideEffect(incomingOpenDirectPeerId, stateViewModel.cachedFriends, coupleState.partnerId) {
        val targetPeerId = incomingOpenDirectPeerId?.trim()
        if (!targetPeerId.isNullOrEmpty()) {
            val partner = if (coupleState.isPaired && coupleState.partnerId.equals(targetPeerId, ignoreCase = true)) {
                ChatPartnerUiModel(
                    userId = targetPeerId,
                    username = coupleState.partnerUsername ?: "partner",
                    displayName = coupleState.partnerName ?: "Người thương",
                    avatarUrl = coupleState.partnerAvatarUrl,
                    isOnline = true,
                    isVerifiedRealUser = coupleState.partnerIsVerified,
                    relationType = "couple",
                )
            } else {
                stateViewModel.cachedFriends.firstOrNull {
                    it.userId.equals(targetPeerId, ignoreCase = true)
                }?.let { f ->
                    ChatPartnerUiModel(
                        userId = f.userId,
                        username = f.username,
                        displayName = f.displayName,
                        avatarUrl = f.avatarUrl,
                        isOnline = f.isOnline,
                        isVerifiedRealUser = f.isVerifiedRealUser,
                        relationType = f.relationType,
                    )
                }
            }
            if (partner != null) {
                onConsumeIncomingOpenDirectPeerId()
                stateViewModel.updateActiveCommunityGroup(null)
                stateViewModel.updateActiveConversation(ActiveConversationTarget.Direct(partner))
                stateViewModel.updateShowMessagesScreen(true)
            }
        }
    }

    SideEffect(incomingOpenGroupId, stateViewModel.chatGroups) {
        val targetGroupId = incomingOpenGroupId?.trim()
        if (!targetGroupId.isNullOrEmpty()) {
            val group = stateViewModel.chatGroups.firstOrNull { it.id.equals(targetGroupId, ignoreCase = true) }
            if (group != null) {
                onConsumeIncomingOpenGroupId()
                stateViewModel.updateActiveCommunityGroup(null)
                stateViewModel.updateActiveConversation(ActiveConversationTarget.Group(group))
                stateViewModel.updateShowMessagesScreen(true)
            }
        }
    }

    LaunchedEffect(coupleState, profile.displayName) {
        withContext(Dispatchers.IO) {
            runCatching {
                pushCoupleWidgetState(context, coupleState, profile.displayName)
            }
        }
    }

    SideEffect(incomingGroupInviteCode) {
        val code = incomingGroupInviteCode?.trim()
        if (!code.isNullOrEmpty()) {
            onConsumeIncomingGroupInviteCode()
            pendingGroupJoinError = null
            pendingGroupInviteCode = code
        }
    }

    LaunchedEffect(engine) {
        CallSignalingClient.registerEngine(engine, context)
        SoulLinkSyncService.start(context)
        SoulLinkRealtimeHub.ensureStarted(context)
        if (!stateViewModel.hasLoadedDashboardOnce) {
            refreshDashboardAndFriends()
        }
    }

    LaunchedEffect(wsConnected, activeConversation) {
        if (!wsConnected) return@LaunchedEffect
        when (val target = activeConversation) {
            is ActiveConversationTarget.Direct -> withContext(Dispatchers.IO) {
                runCatching { engine.joinWsConversation("DIRECT", target.partner.userId) }
            }
            is ActiveConversationTarget.Group -> withContext(Dispatchers.IO) {
                runCatching { engine.joinWsConversation("GROUP", target.group.id) }
            }
            null -> Unit
        }
    }

    // Load authoritative conversation history whenever active conversation changes
    // (Rust Core handles E2EE decrypt, SQLite WAL persistence, and emits CoreEvent.ChatThreadUpdated + CoreDiagnosticError)
    LaunchedEffect(activeConversation) {
        stateViewModel.replyingTo = null
        when (val target = activeConversation) {
            is ActiveConversationTarget.Direct -> {
                val cachedThread = withContext(Dispatchers.IO) {
                    runCatching { engine.joinWsConversation("DIRECT", target.partner.userId) }
                    runCatching { engine.getChatThreadState("DIRECT", target.partner.userId) }.getOrNull()
                }
                if (cachedThread != null && cachedThread.messages.isNotEmpty() &&
                    stateViewModel.directMessagesFlow.value[target.partner.userId].isNullOrEmpty()
                ) {
                    stateViewModel.seedConversationMessages(
                        conversationType = "DIRECT",
                        targetId = target.partner.userId,
                        messages = cachedThread.messages.map { it.toUiModel() }.toImmutableList(),
                    )
                }
                val hasCached = stateViewModel.directMessagesFlow.value[target.partner.userId]?.isNotEmpty() == true
                isLoadingActiveMessages = !hasCached
                val res = withContext(Dispatchers.IO) {
                    runCatching { engine.fetchDirectMessages(target.partner.userId) }
                }
                res.onSuccess {
                    val marked = withContext(Dispatchers.IO) {
                        runCatching { engine.markDirectMessagesRead(target.partner.userId) }.getOrDefault(0u)
                    }
                    if (marked > 0u) {
                        refreshNotificationsAndUnread()
                    }
                }
                isLoadingActiveMessages = false
            }
            is ActiveConversationTarget.Group -> {
                val cachedThread = withContext(Dispatchers.IO) {
                    runCatching { engine.joinWsConversation("GROUP", target.group.id) }
                    runCatching { engine.getChatThreadState("GROUP", target.group.id) }.getOrNull()
                }
                if (cachedThread != null && cachedThread.messages.isNotEmpty() &&
                    stateViewModel.groupMessagesFlow.value[target.group.id].isNullOrEmpty()
                ) {
                    stateViewModel.seedConversationMessages(
                        conversationType = "GROUP",
                        targetId = target.group.id,
                        messages = cachedThread.messages.map { it.toUiModel() }.toImmutableList(),
                    )
                }
                val hasCached = stateViewModel.groupMessagesFlow.value[target.group.id]?.isNotEmpty() == true
                isLoadingActiveMessages = !hasCached
                withContext(Dispatchers.IO) {
                    runCatching { engine.fetchGroupFeed(target.group.id) }
                }
                isLoadingActiveMessages = false
            }
            null -> isLoadingActiveMessages = false
        }
    }

    val backdropState = rememberLiquidGlassBackdropState()
    val navMotionState = rememberLiquidGlassMotionState()
    val isDark = LocalLiquidGlassDarkTheme.current
    val primaryAmbient = MaterialTheme.colorScheme.primary
    val secondaryAmbient = MaterialTheme.colorScheme.secondary
    val baseBg = MaterialTheme.colorScheme.background

    val appDimens = com.soullink.android.ui.theme.LocalAppDimens.current
    val statusTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var isBottomNavCurrentlyVisible by remember { mutableStateOf(false) }
    val innerPadding = PaddingValues(
        top = statusTopPadding,
        bottom = navBottomPadding + appDimens.feedBottomClearance,
    )
    // Used by tabs with top bar outside LazyColumn (MarketScreen)
    val contentPadding = PaddingValues(
        start = appDimens.screenHorizontalPadding,
        end = appDimens.screenHorizontalPadding,
        top = 12.dp,
        bottom = navBottomPadding + appDimens.feedBottomClearance + 20.dp,
    )
    // Edge-to-Edge contentPadding for full-bleed scrollable lists (Feed, Notifications)
    val feedEdgeToEdgePadding = PaddingValues(
        start = appDimens.screenHorizontalPadding,
        end = appDimens.screenHorizontalPadding,
        top = statusTopPadding + 12.dp,
        bottom = navBottomPadding + appDimens.feedBottomClearance + 20.dp,
    )

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = "main",
            enterTransition = { MeyinMotion.screenEnterTransition(reducedMotion) },
            exitTransition = { MeyinMotion.screenExitTransition(reducedMotion) },
            popEnterTransition = { MeyinMotion.screenPopEnterTransition(reducedMotion) },
            popExitTransition = { MeyinMotion.screenPopExitTransition(reducedMotion) },
            modifier = Modifier.fillMaxSize(),
        ) {
            composable(route = "main") {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Clean solid Material 3 background (zero GPU backdrop recording or blur)
                    val hasPushOverlay = activeCommunityGroup != null ||
                        showMusicScreen ||
                        showSavedAndLiked ||
                        showFriendsScreen ||
                        showMessagesScreen ||
                        showStoreScreen
                    val isHostOverlayActive = hasPushOverlay ||
                        isFeedDrawerOpen ||
                        isOnProfileDetailRoute ||
                        isAppLocked ||
                        isDeviceBanned
                    val baseDepthProgress by animateFloatAsState(
                        targetValue = if (hasPushOverlay) 1f else 0f,
                        animationSpec = MeyinMotion.screenTween(
                            reducedMotion = reducedMotion,
                            durationMillis = if (hasPushOverlay) MeyinMotion.SCREEN_ENTER_MS else MeyinMotion.SCREEN_EXIT_MS,
                        ),
                        label = "mainBaseDepthProgress",
                    )
                    val lastCommunityGroupRef = remember { LastGroupHolder(null) }
                    SideEffect(activeCommunityGroup) {
                        if (activeCommunityGroup != null) {
                            lastCommunityGroupRef.value = activeCommunityGroup
                        }
                    }
                    val renderedCommunityGroup = activeCommunityGroup ?: lastCommunityGroupRef.value

                    val lastMessagesWasPushRef = remember { BooleanRef(false) }
                    SideEffect(showMessagesScreen, selectedTab, meycSubTab) {
                        if (showMessagesScreen) {
                            lastMessagesWasPushRef.value = true
                        } else if (selectedTab == 3 && meycSubTab == 1) {
                            lastMessagesWasPushRef.value = false
                        }
                    }
                    val messagesUsePushTransition = when {
                        showMessagesScreen -> true
                        selectedTab == 3 && meycSubTab == 1 -> false
                        else -> lastMessagesWasPushRef.value
                    }
                    val isMessagesOverlayVisible = showMessagesScreen || (selectedTab == 3 && meycSubTab == 1)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(baseBg),
                    ) {
                        val tabSaveableStateHolder = rememberSaveableStateHolder()
                        val messagesInnerPadding = PaddingValues(
                            top = statusTopPadding,
                            bottom = navBottomPadding + 16.dp,
                        )
                        val inMeycSpace = activeCommunityGroup == null &&
                            !showMusicScreen &&
                            !showSavedAndLiked &&
                            !showFriendsScreen &&
                            !showMessagesScreen &&
                            selectedTab == 3
                        val isMomentCameraActive = inMeycSpace &&
                            meycSubTab == 0 &&
                            activeConversation == null &&
                            !showMessageArchive
                        val momentAlpha by animateFloatAsState(
                            targetValue = if (isMomentCameraActive) 1f else 0f,
                            animationSpec = MeyinMotion.tabTween(reducedMotion),
                            label = "momentCameraAlpha",
                        )

                        // Lớp nền chứa 5 tab chính: hơi dịch trái (-it/10) và mờ nhẹ khi có màn hình con đẩy đè lên
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = -size.width * 0.1f * baseDepthProgress
                                    alpha = 1f - (0.22f * baseDepthProgress)
                                },
                        ) {
                            Crossfade(
                                targetState = selectedTab,
                                animationSpec = MeyinMotion.tabTween(reducedMotion),
                                label = "mainTabCrossfade",
                            ) { currentTab ->
                                tabSaveableStateHolder.SaveableStateProvider(key = currentTab) {
                                    when (currentTab) {
                                        // Tab 0: Trang chủ (mặc định khi mở app)
                                        0 -> FeedTabContent(
                                            stateViewModel = stateViewModel,
                                            engine = engine,
                                            contentPadding = feedEdgeToEdgePadding,
                                            currentUserId = profile.id,
                                            currentUserName = profile.displayName,
                                            currentUserUsername = profile.username,
                                            currentUserAvatarUrl = profile.avatarUrl,
                                            isHostOverlayActive = isHostOverlayActive || selectedTab != 0,
                                            onOpenCommunityGroup = { group ->
                                                stateViewModel.updateActiveCommunityGroup(group)
                                            },
                                            onUserQuickMessage = { user ->
                                                if (!user.id.equals(profile.id, ignoreCase = true)) {
                                                    stateViewModel.updateActiveConversation(
                                                        ActiveConversationTarget.Direct(
                                                            ChatPartnerUiModel(
                                                                userId = user.id,
                                                                username = user.username,
                                                                displayName = user.displayName,
                                                                avatarUrl = user.avatarUrl,
                                                                isOnline = user.isOnline,
                                                                isVerifiedRealUser = user.isVerifiedRealUser,
                                                                relationType = user.relationType ?: "friend",
                                                                moodSummary = listOf(user.moodEmoji, user.moodText)
                                                                    .filter { it.isNotBlank() }
                                                                    .joinToString(" "),
                                                            )
                                                        )
                                                    )
                                                    stateViewModel.updateShowMessagesScreen(true)
                                                }
                                            },
                                            onOpenQrOrLinkScanner = {
                                                stateViewModel.updateShowFriendsScreen(true)
                                            },
                                            onOpenMessages = {
                                                stateViewModel.updateShowMessageArchive(false)
                                                stateViewModel.updateActiveConversation(null)
                                                stateViewModel.updateShowMessagesScreen(true)
                                                scope.launch { refreshDashboardAndFriends() }
                                            },
                                            onOpenFriendsTab = {
                                                stateViewModel.updateShowFriendsScreen(true)
                                                scope.launch { refreshDashboardAndFriends() }
                                            },
                                            onOpenStore = {
                                                showStoreScreen = true
                                            },
                                            onOpenCoupleTab = {
                                                stateViewModel.coupleSubScreenOriginTab = stateViewModel.selectedTab
                                                stateViewModel.selectTab(4)
                                                stateViewModel.updateShowCoupleSubScreen(true)
                                                scope.launch { refreshDashboardAndFriends() }
                                            },
                                            onOpenSavedPosts = {
                                                stateViewModel.updateShowSavedAndLiked(true)
                                            },
                                            onOpenMusicPlayer = {
                                                stateViewModel.updateShowMusicScreen(true)
                                            },
                                            onOpenFeedDrawer = {
                                                isFeedDrawerOpen = true
                                            },
                                            onOpenUserProfile = ::navigateToUserProfile,
                                            onInquireAttachedProduct = { post ->
                                                val product = post.attachedProduct
                                                if (product != null && !post.authorId.equals(profile.id, ignoreCase = true)) {
                                                    stateViewModel.updateActiveConversation(
                                                        ActiveConversationTarget.Direct(
                                                            ChatPartnerUiModel(
                                                                userId = post.authorId,
                                                                username = post.authorUsername,
                                                                displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                                                                avatarUrl = post.authorAvatarUrl,
                                                                isOnline = false,
                                                                isVerifiedRealUser = post.authorIsVerifiedRealUser,
                                                                relationType = "market",
                                                            ),
                                                        ),
                                                    )
                                                    stateViewModel.updateShowMessagesScreen(true)
                                                    stateViewModel.inquireAttachedProduct(
                                                        partnerId = post.authorId,
                                                        product = product,
                                                    )
                                                }
                                            },
                                        )

                                        // Tab 1: Video toàn màn hình kiểu TikTok
                                        1 -> ReelsTabContent(
                                            stateViewModel = stateViewModel,
                                            engine = engine,
                                            currentUserId = profile.id,
                                            currentUserUsername = profile.username,
                                            bottomBarClearance = navBottomPadding + 56.dp,
                                            isHostOverlayActive = isHostOverlayActive || selectedTab != 1,
                                            onOpenUserProfile = ::navigateToUserProfile,
                                            onInquireAttachedProduct = { post ->
                                                val product = post.attachedProduct
                                                if (product != null && !post.authorId.equals(profile.id, ignoreCase = true)) {
                                                    stateViewModel.updateActiveConversation(
                                                        ActiveConversationTarget.Direct(
                                                            ChatPartnerUiModel(
                                                                userId = post.authorId,
                                                                username = post.authorUsername,
                                                                displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                                                                avatarUrl = post.authorAvatarUrl,
                                                                isOnline = false,
                                                                isVerifiedRealUser = post.authorIsVerifiedRealUser,
                                                                relationType = "market",
                                                            ),
                                                        ),
                                                    )
                                                    stateViewModel.updateShowMessagesScreen(true)
                                                    stateViewModel.inquireAttachedProduct(
                                                        partnerId = post.authorId,
                                                        product = product,
                                                    )
                                                }
                                            },
                                        )

                                        // Tab 2: Ô giữa tạm thời "A" (bị khóa ở 5-tab bar; nếu lỡ điều hướng tới thì tự chuyển về Tab 0)
                                        2 -> Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "Đang phát triển",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }

                                        // Tab 3: Không gian Meyc (MomentScreen được giữ sống ở Box cha phía trên; Tin nhắn xử lý qua meycSubTab == 1)
                                        3 -> Unit

                                        // Tab 4: Hồ sơ (hiển thị tối giản), màn hình con "Cài đặt & Bảo mật" và "Kho lưu trữ Story"
                                        else -> ProfileTabContent(
                                            stateViewModel = stateViewModel,
                                            engine = engine,
                                            status = status,
                                            profile = profile,
                                            scaffoldInnerPadding = innerPadding,
                                            themeMode = themeMode,
                                            onThemeModeChange = onThemeModeChange,
                                            showSettingsSubScreen = showProfileSettings,
                                            onOpenSettingsSubScreen = {
                                                stateViewModel.updateShowProfileSettings(true)
                                            },
                                            onCloseSettingsSubScreen = {
                                                stateViewModel.updateShowProfileSettings(false)
                                            },
                                            showStoryArchiveSubScreen = showStoryArchive,
                                            onOpenStoryArchiveSubScreen = {
                                                stateViewModel.updateShowStoryArchive(true)
                                            },
                                            onCloseStoryArchiveSubScreen = {
                                                stateViewModel.updateShowStoryArchive(false)
                                            },
                                            showCoupleSubScreen = showCoupleSubScreen,
                                            onOpenCoupleSubScreen = {
                                                stateViewModel.coupleSubScreenOriginTab = null
                                                stateViewModel.updateShowCoupleSubScreen(true)
                                                scope.launch { refreshDashboardAndFriends() }
                                            },
                                            onCloseCoupleSubScreen = {
                                                stateViewModel.updateShowAlbumOverlay(false)
                                                stateViewModel.updateShowCoupleSubScreen(false)
                                                stateViewModel.coupleSubScreenOriginTab?.let { origin ->
                                                    stateViewModel.selectTab(origin)
                                                    stateViewModel.coupleSubScreenOriginTab = null
                                                }
                                            },
                                            coupleSubScreenContent = { couplePadding ->
                                                if (showAlbumOverlay) {
                                                    BackHandler { stateViewModel.updateShowAlbumOverlay(false) }
                                                    Box(modifier = Modifier.fillMaxSize()) {
                                                        AlbumMemoriesTabContent(
                                                            memories = albumMemories,
                                                            contentPadding = PaddingValues(
                                                                start = 16.dp,
                                                                end = 16.dp,
                                                                top = 56.dp,
                                                                bottom = navBottomPadding + 36.dp,
                                                            ),
                                                            onToggleFavorite = { memId ->
                                                                stateViewModel.albumMemories = stateViewModel.albumMemories.map { item ->
                                                                    if (item.id == memId) item.copy(isFavorite = !item.isFavorite) else item
                                                                }.toImmutableList()
                                                            },
                                                        )
                                                        IconButton(
                                                            onClick = { stateViewModel.updateShowAlbumOverlay(false) },
                                                            modifier = Modifier
                                                                .align(Alignment.TopStart)
                                                                .statusBarsPadding()
                                                                .padding(start = 8.dp, top = 4.dp),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                                contentDescription = "Quay lại Couple",
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    CoupleTabContent(
                                                        stateViewModel = stateViewModel,
                                                        dashboard = coupleState,
                                                        memories = albumMemories,
                                                        contentPadding = couplePadding,
                                                        coupleAccent = coupleAccent,
                                                        dynamicColorEnabled = dynamicColorEnabled,
                                                        onSelectMood = { preset ->
                                                            val current = stateViewModel.coupleState.currentMood
                                                            stateViewModel.coupleState = stateViewModel.coupleState.copy(
                                                                currentMood = current?.copy(
                                                                    emoji = preset.emoji,
                                                                    statusText = preset.label,
                                                                ) ?: MoodUiModel(
                                                                    userId = profile.id,
                                                                    emoji = preset.emoji,
                                                                    statusText = preset.label,
                                                                    updatedAt = "",
                                                                ),
                                                            )
                                                            stateViewModel.profile =
                                                                stateViewModel.profile.copy(moodStatus = "${preset.emoji} ${preset.label}")
                                                            scope.launch(Dispatchers.IO) {
                                                                runCatching { engine.updateMyMood(preset.emoji, preset.label) }
                                                                    .onSuccess {
                                                                        withContext(Dispatchers.Main) {
                                                                            if (stateViewModel.coupleDiagnosticError?.featureName == "Couple_Mood") {
                                                                                stateViewModel.coupleDiagnosticError = null
                                                                            }
                                                                        }
                                                                    }
                                                                    .onFailure { err ->
                                                                        val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                                                        withContext(Dispatchers.Main) {
                                                                            stateViewModel.coupleDiagnosticError = err.toDiagnosticError(
                                                                                featureName = "Couple_Mood",
                                                                                endpointOrSource = "$baseUrl/api/v1/couple/mood",
                                                                            )
                                                                        }
                                                                    }
                                                            }
                                                        },
                                                        onSelectAccent = { accent ->
                                                            onCoupleAccentChange(accent)
                                                            stateViewModel.profile =
                                                                stateViewModel.profile.copy(profileTheme = accent.id)
                                                        },
                                                        onToggleDynamicColor = onDynamicColorChange,
                                                        onOpenPairByCodeDialog = {
                                                            couplePairingDialogOpen = true
                                                        },
                                                        onFindInFriendsTab = {
                                                            stateViewModel.coupleSubScreenOriginTab = null
                                                            stateViewModel.updateShowCoupleSubScreen(false)
                                                            stateViewModel.updateShowFriendsScreen(true)
                                                        },
                                                        onOpenPartnerChat = {
                                                            val pid = coupleState.partnerId
                                                            if (!pid.isNullOrBlank() && !pid.equals(profile.id, ignoreCase = true)) {
                                                                stateViewModel.updateActiveConversation(
                                                                    ActiveConversationTarget.Direct(
                                                                        ChatPartnerUiModel(
                                                                            userId = pid,
                                                                            username = coupleState.partnerUsername ?: "partner",
                                                                            displayName = coupleState.partnerName ?: "Người thương",
                                                                            avatarUrl = coupleState.partnerAvatarUrl,
                                                                            isOnline = true,
                                                                            isVerifiedRealUser = coupleState.partnerIsVerified,
                                                                            relationType = "couple",
                                                                        )
                                                                    )
                                                                )
                                                                stateViewModel.updateShowMessagesScreen(true)
                                                            }
                                                        },
                                                        onOpenAlbumMemories = {
                                                            stateViewModel.updateShowAlbumOverlay(true)
                                                        },
                                                        currentUserId = profile.id,
                                                        onMarryCouple = { pwd, pinOk, requirePartner ->
                                                            withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val updated = engine.marryCouple(pwd, pinOk, requirePartner)
                                                                    stateViewModel.coupleState = updated.toUiState()
                                                                    stateViewModel.albumMemories =
                                                                        updated.memories.map { it.toUiModel() }.toImmutableList()
                                                                    updated.statusMessage
                                                                }
                                                            }
                                                        },
                                                        onRequestBreakup = {
                                                            withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val updated = engine.requestCoupleBreakup()
                                                                    stateViewModel.coupleState = updated.toUiState()
                                                                    stateViewModel.albumMemories =
                                                                        updated.memories.map { it.toUiModel() }.toImmutableList()
                                                                    updated.statusMessage
                                                                }
                                                            }
                                                        },
                                                        onConfirmPermanentBreakup = { cancel ->
                                                            withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val updated = engine.confirmPermanentBreakup(cancel)
                                                                    stateViewModel.coupleState = updated.toUiState()
                                                                    stateViewModel.albumMemories =
                                                                        updated.memories.map { it.toUiModel() }.toImmutableList()
                                                                    updated.statusMessage
                                                                }
                                                            }
                                                        },
                                                        onReuniteCouple = {
                                                            withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val updated = engine.reuniteCouple()
                                                                    stateViewModel.coupleState = updated.toUiState()
                                                                    stateViewModel.albumMemories =
                                                                        updated.memories.map { it.toUiModel() }.toImmutableList()
                                                                    updated.statusMessage
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            },
                                            onProfileUpdated = { updated -> stateViewModel.profile = updated },
                                            onServerUrlUpdated = {
                                                onRefreshStatus()
                                            },
                                            onLockAppNow = {
                                                scope.launch {
                                                    val sec = withContext(Dispatchers.IO) {
                                                        val loaded = runCatching { engine.getPinSecurityState() }.getOrNull()
                                                        if (loaded != null) {
                                                            stateViewModel.cachedPinSecurityState = loaded
                                                        }
                                                        runCatching { engine.markAppLocked() }
                                                        loaded
                                                    }
                                                    isBiometricUnlockEnabled = sec?.biometricEnabled == true
                                                    isAppLocked = true
                                                    biometricPromptEpoch += 1
                                                }
                                            },
                                            onLoggedOut = onLoggedOut,
                                            onOpenUserProfile = ::navigateToUserProfile,
                                        )
                                    }
                                }
                            }
                        }

                        // Giữ MomentScreen sống khi chuyển qua lại giữa Moment và Tin nhắn trong Meyc;
                        // CameraX sẽ thực sự unbind khi isActive == false (sau frame chuyển cảnh).
                        if (inMeycSpace) {
                            val meycAllFriends = remember(stateViewModel.friendsAreaList, stateViewModel.cachedFriends) {
                                (stateViewModel.friendsAreaList + stateViewModel.cachedFriends)
                                    .distinctBy { it.userId }
                            }
                            MomentScreen(
                                currentUserId = profile.id,
                                currentUserDisplayName = profile.displayName.ifBlank { profile.username },
                                currentUserAvatarUrl = profile.avatarUrl,
                                allFriends = meycAllFriends,
                                engine = engine,
                                contentPadding = contentPadding,
                                isActive = isMomentCameraActive,
                                onReplyToMoment = { entry, replyText ->
                                    val timeLabel = com.soullink.android.ui.moment.MomentStore.formatTimePill(entry.capturedAtMillis)
                                    val quote = if (entry.caption.isNotBlank()) {
                                        "📸 Moment ($timeLabel) \"${entry.caption}\": $replyText"
                                    } else {
                                        "📸 Moment ($timeLabel): $replyText"
                                    }
                                    stateViewModel.sendDirectTextMessage(
                                        partnerId = entry.authorId,
                                        text = quote,
                                        replyTo = null,
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(if (isMomentCameraActive) 1f else 0f)
                                    .graphicsLayer { alpha = momentAlpha },
                            )
                        }

                        AnimatedVisibility(
                            visible = isMessagesOverlayVisible,
                            enter = if (messagesUsePushTransition) {
                                MeyinMotion.screenEnterTransition(reducedMotion)
                            } else {
                                fadeIn(MeyinMotion.tabTween(reducedMotion))
                            },
                            exit = if (messagesUsePushTransition) {
                                MeyinMotion.screenPopExitTransition(reducedMotion)
                            } else {
                                fadeOut(MeyinMotion.tabTween(reducedMotion))
                            },
                            modifier = Modifier.zIndex(2f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(baseBg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                            // Cô lập các StateFlow tin nhắn/typing/reaction vào phạm vi màn hình Tin nhắn
                            // để các tab khác (Feed, Reels, Couple, Profile) không bị recompose khi có tin nhắn mới.
                            val typingByConversation by stateViewModel.typingByConversation.collectAsState()
                            val typingSubtitle = stateViewModel.typingSubtitleFor(activeConversation, typingByConversation)
                            val directMessagesByPeer by stateViewModel.directMessagesFlow.collectAsState()
                            val groupMessagesById by stateViewModel.groupMessagesFlow.collectAsState()
                            val conversationMeta by stateViewModel.conversationMeta.collectAsState()
                            val messageReactions by stateViewModel.messageReactions.collectAsState()

                            val activeMessages: ImmutableList<MessageUiModel> = remember(
                                activeConversation,
                                directMessagesByPeer,
                                groupMessagesById,
                                messageReactions,
                            ) {
                                val raw = when (val target = activeConversation) {
                                    is ActiveConversationTarget.Direct ->
                                        directMessagesByPeer[target.partner.userId] ?: persistentListOf()
                                    is ActiveConversationTarget.Group ->
                                        groupMessagesById[target.group.id] ?: persistentListOf()
                                    null -> persistentListOf()
                                }
                                if (messageReactions.isEmpty() || raw.isEmpty()) {
                                    raw
                                } else {
                                    raw.map { msg ->
                                        val emoji = messageReactions[msg.id]
                                        if (!emoji.isNullOrBlank()) {
                                            msg.copy(isLiked = true, reactionEmoji = emoji)
                                        } else {
                                            msg
                                        }
                                    }.toImmutableList()
                                }
                            }

                            val availableChatPartners = remember(
                                cachedFriends,
                                coupleState,
                                profile.id,
                                conversationMeta,
                                directMessagesByPeer,
                            ) {
                                val map = LinkedHashMap<String, ChatPartnerUiModel>()
                                val coupledId = coupleState.partnerId
                                if (coupleState.isPaired && !coupledId.isNullOrBlank() && !coupledId.equals(profile.id, ignoreCase = true)) {
                                    map[coupledId] = ChatPartnerUiModel(
                                        userId = coupledId,
                                        username = coupleState.partnerUsername ?: "partner",
                                        displayName = coupleState.partnerName ?: "Người thương",
                                        avatarUrl = coupleState.partnerAvatarUrl,
                                        isOnline = true,
                                        isVerifiedRealUser = coupleState.partnerIsVerified,
                                        relationType = "couple",
                                        moodSummary = coupleState.currentMood?.let { "${it.emoji} ${it.statusText}" }.orEmpty(),
                                    )
                                }
                                for (f in cachedFriends) {
                                    if (f.userId.isNotBlank() && !f.userId.equals(profile.id, ignoreCase = true)) {
                                        val mood = listOf(f.moodEmoji, f.moodText).filter { it.isNotBlank() }.joinToString(" ")
                                        val rel = if (coupledId != null && f.userId.equals(coupledId, ignoreCase = true)) {
                                            "couple"
                                        } else {
                                            f.relationType
                                        }
                                        map[f.userId] = ChatPartnerUiModel(
                                            userId = f.userId,
                                            username = f.username,
                                            displayName = f.displayName,
                                            avatarUrl = f.avatarUrl,
                                            isOnline = f.isOnline,
                                            isVerifiedRealUser = f.isVerifiedRealUser,
                                            relationType = rel,
                                            moodSummary = mood,
                                        )
                                    }
                                }
                                map.values
                                    .map { partner ->
                                        val meta = conversationMeta["DIRECT:${partner.userId.lowercase()}"]
                                        val fallbackMsg = directMessagesByPeer[partner.userId]?.firstOrNull()
                                        val preview = meta?.lastMessagePreview?.takeIf { it.isNotBlank() }
                                            ?: fallbackMsg?.let { if (it.isRecalled) "Tin nhắn đã bị thu hồi" else it.content.take(80) }
                                        val atIso = meta?.lastMessageAt?.takeIf { it.isNotBlank() }
                                            ?: fallbackMsg?.sentAt
                                        val atMs = meta?.lastMessageAtMs ?: parseIsoTimestampMillisShared(atIso)
                                        val unread = meta?.unreadCount ?: 0
                                        partner.copy(
                                            lastMessagePreview = preview,
                                            lastMessageAt = atIso,
                                            lastMessageAtMs = atMs,
                                            unreadCount = unread,
                                        )
                                    }
                                    .sortedWith(
                                        compareByDescending<ChatPartnerUiModel> { it.lastMessageAtMs }
                                            .thenByDescending { it.relationType.equals("couple", ignoreCase = true) },
                                    )
                                    .toImmutableList()
                            }

                            val enrichedChatGroups = remember(chatGroups, conversationMeta) {
                                chatGroups
                                    .map { group ->
                                        val meta = conversationMeta["GROUP:${group.id.lowercase()}"]
                                        if (meta == null) {
                                            group
                                        } else {
                                            group.copy(
                                                lastMessagePreview = meta.lastMessagePreview.ifBlank { group.lastMessagePreview },
                                                lastMessageAt = meta.lastMessageAt.ifBlank { group.lastMessageAt },
                                                lastMessageAtMs = maxOf(group.lastMessageAtMs, meta.lastMessageAtMs),
                                                unreadCount = meta.unreadCount,
                                            )
                                        }
                                    }
                                    .sortedByDescending { it.lastMessageAtMs }
                                    .toImmutableList()
                            }

                suspend fun dispatchChatPhotoBytes(
                    target: ActiveConversationTarget,
                    replyTarget: MessageUiModel?,
                    webpBytes: ByteArray,
                    caption: String,
                ) {
                    val uploadedRes = withContext(Dispatchers.IO) {
                        runCatching { engine.uploadPostImageBytes(webpBytes) }
                    }
                    val uploadedUrl = uploadedRes.getOrElse { err ->
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.chatDiagnosticError = err.toDiagnosticError(
                            featureName = "Chat_Upload_Photo",
                            endpointOrSource = "$baseUrl/api/v1/posts/upload-image",
                        )
                        throw err
                    }
                    val (convType, targetId) = when (target) {
                        is ActiveConversationTarget.Direct -> "DIRECT" to target.partner.userId
                        is ActiveConversationTarget.Group -> "GROUP" to target.group.id
                    }
                    val nowMs = System.currentTimeMillis()
                    val previousMeta = stateViewModel.snapshotConversationMeta(convType, targetId)
                    val previewText = if (caption.isNotBlank()) "📷 ${caption.take(70)}" else "📷 Đã gửi hình ảnh"
                    stateViewModel.updateConversationMeta(
                        conversationType = convType,
                        targetId = targetId,
                        preview = if (target is ActiveConversationTarget.Direct) "Bạn: $previewText" else previewText,
                        atIso = java.time.Instant.ofEpochMilli(nowMs).toString(),
                        atMs = nowMs,
                        unreadDelta = 0,
                        resetUnread = true,
                    )
                    try {
                        when (target) {
                            is ActiveConversationTarget.Direct -> {
                                withContext(Dispatchers.IO) {
                                    engine.sendDirectMessage(
                                        peerId = target.partner.userId,
                                        messageType = "IMAGE_GROUP",
                                        content = caption,
                                        imageUrls = listOf(uploadedUrl),
                                        videoUrl = null,
                                        videoThumbnailMediaId = null,
                                        replyToId = replyTarget?.id,
                                        replyPreview = replyTarget?.content,
                                    )
                                }
                            }
                            is ActiveConversationTarget.Group -> {
                                withContext(Dispatchers.IO) {
                                    engine.sendGroupChatMessage(
                                        groupId = target.group.id,
                                        content = caption,
                                        imageUrls = listOf(uploadedUrl),
                                        videoUrl = null,
                                        videoThumbnailUrl = null,
                                        replyToId = replyTarget?.id,
                                        replyPreview = replyTarget?.content,
                                    )
                                }
                            }
                        }
                    } catch (err: Exception) {
                        stateViewModel.restoreConversationMeta(
                            conversationType = convType,
                            targetId = targetId,
                            previousMeta = previousMeta,
                            expectedAtMs = nowMs,
                        )
                        throw err
                    }
                }

                suspend fun dispatchChatVideoRecord(
                    target: ActiveConversationTarget,
                    replyTarget: MessageUiModel?,
                    uploaded: uniffi.soullink_core.UploadedVideoRecord,
                    caption: String,
                ) {
                    val (convType, targetId) = when (target) {
                        is ActiveConversationTarget.Direct -> "DIRECT" to target.partner.userId
                        is ActiveConversationTarget.Group -> "GROUP" to target.group.id
                    }
                    val nowMs = System.currentTimeMillis()
                    val previousMeta = stateViewModel.snapshotConversationMeta(convType, targetId)
                    val previewText = if (caption.isNotBlank()) "🎬 ${caption.take(70)}" else "🎬 Đã gửi một video"
                    stateViewModel.updateConversationMeta(
                        conversationType = convType,
                        targetId = targetId,
                        preview = if (target is ActiveConversationTarget.Direct) "Bạn: $previewText" else previewText,
                        atIso = java.time.Instant.ofEpochMilli(nowMs).toString(),
                        atMs = nowMs,
                        unreadDelta = 0,
                        resetUnread = true,
                    )
                    try {
                        when (target) {
                            is ActiveConversationTarget.Direct -> {
                                withContext(Dispatchers.IO) {
                                    engine.sendDirectMessage(
                                        peerId = target.partner.userId,
                                        messageType = "VIDEO",
                                        content = caption,
                                        imageUrls = emptyList(),
                                        videoUrl = uploaded.videoUrl,
                                        videoThumbnailMediaId = uploaded.thumbnailMediaId,
                                        replyToId = replyTarget?.id,
                                        replyPreview = replyTarget?.content,
                                    )
                                }
                            }
                            is ActiveConversationTarget.Group -> {
                                withContext(Dispatchers.IO) {
                                    engine.sendGroupChatMessage(
                                        groupId = target.group.id,
                                        content = caption,
                                        imageUrls = emptyList(),
                                        videoUrl = uploaded.videoUrl,
                                        videoThumbnailUrl = uploaded.thumbnailUrl,
                                        replyToId = replyTarget?.id,
                                        replyPreview = replyTarget?.content,
                                    )
                                }
                            }
                        }
                    } catch (err: Exception) {
                        stateViewModel.restoreConversationMeta(
                            conversationType = convType,
                            targetId = targetId,
                            previousMeta = previousMeta,
                            expectedAtMs = nowMs,
                        )
                        throw err
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                MessagesScreen(
                    stateViewModel = stateViewModel,
                    engine = engine,
                    currentUserId = profile.id,
                    messages = activeMessages,
                    replyingTo = replyingTo,
                    scaffoldInnerPadding = if (!showMessagesScreen && selectedTab == 3 && activeConversation == null && !showMessageArchive) {
                        PaddingValues(
                            top = statusTopPadding,
                            bottom = navBottomPadding + 56.dp,
                        )
                    } else {
                        messagesInnerPadding
                    },
                    activeConversation = activeConversation,
                    availablePartners = availableChatPartners,
                    chatGroups = enrichedChatGroups,
                    archivedConversations = archivedConversations,
                    showMessageArchive = showMessageArchive,
                    scrollToMessageId = stateViewModel.pendingScrollToMessageId,
                    wsConnected = wsConnected,
                    typingSubtitle = typingSubtitle,
                    isLoadingMessages = isLoadingActiveMessages,
                    isUploadingVideo = activeChatUploadCount > 0,
                    videoUploadStatus = chatVideoStatus,
                    diagnosticError = stateViewModel.resolveChatDiagnosticError(coreDiagnosticErrors),
                    onSelectPartner = { partner ->
                        if (!partner.userId.equals(profile.id, ignoreCase = true)) {
                            stateViewModel.updateActiveConversation(
                                ActiveConversationTarget.Direct(partner)
                            )
                        }
                    },
                    onSelectGroup = { group ->
                        stateViewModel.updateActiveConversation(
                            ActiveConversationTarget.Group(group)
                        )
                    },
                    onClearActiveConversation = {
                        stateViewModel.updateActiveConversation(null)
                    },
                    onOpenMessageArchive = {
                        stateViewModel.updateShowMessageArchive(true)
                        stateViewModel.refreshArchivedConversations()
                    },
                    onCloseMessageArchive = {
                        stateViewModel.updateShowMessageArchive(false)
                    },
                    onArchiveDirectConversation = { partner ->
                        stateViewModel.setConversationArchived(
                            conversationType = "DIRECT",
                            targetId = partner.userId,
                            isArchived = true,
                            title = partner.displayName,
                            subtitle = "@${partner.username}",
                            avatarUrl = partner.avatarUrl,
                            lastMessagePreview = stateViewModel.directMessagesByPeer[partner.userId]
                                ?.firstOrNull()?.content,
                        )
                    },
                    onArchiveGroupConversation = { group ->
                        stateViewModel.setConversationArchived(
                            conversationType = "GROUP",
                            targetId = group.id,
                            isArchived = true,
                            title = group.name,
                            subtitle = "Nhóm · ${group.membersCount} thành viên",
                            avatarUrl = group.avatarUrl,
                            lastMessagePreview = group.lastMessagePreview,
                        )
                    },
                    onUnarchiveConversation = { conv ->
                        stateViewModel.setConversationArchived(
                            conversationType = conv.conversationType,
                            targetId = conv.targetId,
                            isArchived = false,
                            title = conv.title,
                            subtitle = conv.subtitle,
                            avatarUrl = conv.avatarUrl,
                            lastMessagePreview = conv.lastMessagePreview,
                        )
                    },
                    onOpenArchivedConversation = { convType, targetId, scrollMsgId ->
                        stateViewModel.pendingScrollToMessageId = scrollMsgId
                        if (convType.equals("DIRECT", ignoreCase = true)) {
                            val partner = availableChatPartners.firstOrNull {
                                it.userId.equals(targetId, ignoreCase = true)
                            } ?: archivedConversations.firstOrNull {
                                it.isDirect && it.targetId.equals(targetId, ignoreCase = true)
                            }?.let { arch ->
                                ChatPartnerUiModel(
                                    userId = arch.targetId,
                                    username = arch.subtitle.removePrefix("@"),
                                    displayName = arch.title,
                                    avatarUrl = arch.avatarUrl,
                                )
                            }
                            if (partner != null) {
                                stateViewModel.updateActiveConversation(
                                    ActiveConversationTarget.Direct(partner)
                                )
                            }
                        } else {
                            val group = chatGroups.firstOrNull {
                                it.id.equals(targetId, ignoreCase = true)
                            } ?: archivedConversations.firstOrNull {
                                !it.isDirect && it.targetId.equals(targetId, ignoreCase = true)
                            }?.let { arch ->
                                GroupSummaryUiModel(
                                    id = arch.targetId,
                                    name = arch.title,
                                    description = "",
                                    avatarUrl = arch.avatarUrl,
                                    groupType = "CHAT",
                                    inviteCode = "",
                                    ownerId = "",
                                    membersCount = 2L,
                                    myRole = null,
                                    isMember = true,
                                    lastMessagePreview = arch.lastMessagePreview,
                                    lastMessageAt = arch.archivedAt,
                                    createdAt = arch.archivedAt,
                                )
                            }
                            if (group != null) {
                                stateViewModel.updateActiveConversation(
                                    ActiveConversationTarget.Group(group)
                                )
                            }
                        }
                    },
                    onConsumeScrollToMessage = {
                        stateViewModel.pendingScrollToMessageId = null
                    },
                    onCreateGroupChat = { name, memberIds ->
                        val res = withContext(Dispatchers.IO) {
                            runCatching {
                                engine.createChatGroup(name, memberIds).toUiModel()
                            }
                        }
                        res.onSuccess { created ->
                            stateViewModel.chatGroups =
                                (listOf(created) + stateViewModel.chatGroups.filterNot { it.id == created.id })
                                    .toImmutableList()
                        }
                        res
                    },
                    onGroupUpdated = { updated ->
                        stateViewModel.chatGroups = stateViewModel.chatGroups.map { g ->
                            if (g.id == updated.id) updated else g
                        }.toImmutableList()
                        if ((stateViewModel.activeConversation as? ActiveConversationTarget.Group)?.group?.id == updated.id) {
                            stateViewModel.updateActiveConversation(
                                ActiveConversationTarget.Group(updated)
                            )
                        }
                    },
                    onFindFriendsClick = {
                        stateViewModel.updateShowFriendsScreen(true)
                    },
                    onPairCoupleClick = {
                        couplePairingDialogOpen = true
                    },
                    onSelectReply = { msg ->
                        stateViewModel.replyingTo = msg
                    },
                    onClearReply = {
                        stateViewModel.replyingTo = null
                    },
                    onToggleHeart = { msgId ->
                        stateViewModel.toggleMessageHeart(msgId)
                    },
                    onSetMessageReaction = { msgId, emoji ->
                        stateViewModel.setMessageReaction(msgId, emoji)
                    },
                    onDeleteMessageLocally = { msgId ->
                        stateViewModel.deleteMessageLocally(msgId)
                    },
                    onRecallMessage = { msgId ->
                        stateViewModel.recallMessage(
                            messageId = msgId,
                            onSuccess = { haptics.onPinUnlockSuccess() },
                            onFailure = { haptics.onPinUnlockError() },
                        )
                    },
                    onTypingChanged = { isTyping ->
                        stateViewModel.sendTypingStatus(activeConversation, isTyping)
                    },
                    onSendMessage = { text ->
                        val replyTarget = stateViewModel.replyingTo
                        stateViewModel.replyingTo = null
                        when (val target = activeConversation) {
                            is ActiveConversationTarget.Direct -> {
                                stateViewModel.sendDirectTextMessage(
                                    partnerId = target.partner.userId,
                                    text = text,
                                    replyTo = replyTarget,
                                )
                            }
                            is ActiveConversationTarget.Group -> {
                                stateViewModel.sendGroupTextMessage(
                                    groupId = target.group.id,
                                    text = text,
                                    replyTo = replyTarget,
                                    onFailure = { haptics.onPinUnlockError() },
                                )
                            }
                            null -> Unit
                        }
                    },
                    onSendFilteredPhoto = { uri, filter ->
                        val target = activeConversation ?: return@MessagesScreen
                        val replyTarget = stateViewModel.replyingTo
                        stateViewModel.replyingTo = null
                        scope.launch {
                            val initialStatus = if (filter == SoulLinkFilterPreset.ORIGINAL) {
                                "Đang nén ảnh WebP & tải lên..."
                            } else {
                                "Đang áp bộ lọc \"${filter.label}\" & tải lên..."
                            }
                            beginChatUploadTask(initialStatus)
                            try {
                                val webpBytes = ImageFilterProcessor.renderFilteredWebpBytes(
                                    context = context,
                                    uri = uri,
                                    filter = filter,
                                )
                                val caption = if (filter == SoulLinkFilterPreset.ORIGINAL) {
                                    ""
                                } else {
                                    "Bộ lọc màu: ${filter.label}"
                                }
                                dispatchChatPhotoBytes(target, replyTarget, webpBytes, caption)
                                haptics.onPinUnlockSuccess()
                            } catch (e: Exception) {
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.chatDiagnosticError = e.toDiagnosticError(
                                    featureName = "Chat_Upload_Photo",
                                    endpointOrSource = "$baseUrl/api/v1/posts/upload-image",
                                )
                            } finally {
                                endChatUploadTask()
                            }
                        }
                    },
                    onSendFilteredVideo = { uri, filter ->
                        val target = activeConversation ?: return@MessagesScreen
                        val replyTarget = stateViewModel.replyingTo
                        stateViewModel.replyingTo = null
                        scope.launch {
                            beginChatUploadTask("Đang xử lý video...")
                            try {
                                val (uploaded, wasDownscaled) = VideoProcessor.compressAndUploadVideo(
                                    context = context,
                                    engine = engine,
                                    sourceUri = uri,
                                    videoFilter = filter,
                                    onStageChange = { stage -> updateChatUploadStatus(stage) },
                                    onProgress = { progress ->
                                        val pct = (progress * 100f).toInt().coerceIn(0, 100)
                                        updateChatUploadStatus("Đang nén video ($pct%)...")
                                    },
                                    onUploadProgress = { pct ->
                                        updateChatUploadStatus("Đang tải lên ($pct%)...")
                                    },
                                )
                                val caption = when {
                                    filter != SoulLinkFilterPreset.ORIGINAL ->
                                        "Video ${uploaded.width}x${uploaded.height} · Bộ lọc: ${filter.label}"
                                    wasDownscaled ->
                                        "Video đã tối ưu về ${uploaded.width}x${uploaded.height}"
                                    else -> ""
                                }
                                dispatchChatVideoRecord(target, replyTarget, uploaded, caption)
                                haptics.onPinUnlockSuccess()
                            } catch (e: Exception) {
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.chatDiagnosticError = e.toDiagnosticError(
                                    featureName = "Upload_Video_Chat",
                                    endpointOrSource = "$baseUrl/api/v1/videos/upload",
                                )
                            } finally {
                                endChatUploadTask()
                            }
                        }
                    },
                    onSendEditedPhoto = { result ->
                        val target = activeConversation ?: return@MessagesScreen
                        val replyTarget = stateViewModel.replyingTo
                        stateViewModel.replyingTo = null
                        scope.launch {
                            beginChatUploadTask("Đang mã hóa & tải ảnh lên...")
                            try {
                                val webpBytes = withContext(Dispatchers.IO) {
                                    if (result.exportedFile.exists() && result.exportedFile.length() > 0L) {
                                        result.exportedFile.readBytes()
                                    } else {
                                        ImageFilterProcessor.renderEditedPhotoWebpBytes(
                                            context = context,
                                            uri = result.exportedUri,
                                            editSpec = result.editSpec,
                                        )
                                    }
                                }
                                val caption = if (result.editSpec.filter == SoulLinkFilterPreset.ORIGINAL) {
                                    ""
                                } else {
                                    "Bộ lọc màu: ${result.editSpec.filter.label}"
                                }
                                dispatchChatPhotoBytes(target, replyTarget, webpBytes, caption)
                                haptics.onPinUnlockSuccess()
                            } catch (e: Exception) {
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.chatDiagnosticError = e.toDiagnosticError(
                                    featureName = "Chat_Upload_Photo",
                                    endpointOrSource = "$baseUrl/api/v1/posts/upload-image",
                                )
                            } finally {
                                VideoProcessor.cleanupTranscodeTempFile(result.exportedFile)
                                endChatUploadTask()
                            }
                        }
                    },
                    onSendEditedVideo = { result ->
                        val target = activeConversation ?: return@MessagesScreen
                        val replyTarget = stateViewModel.replyingTo
                        stateViewModel.replyingTo = null
                        scope.launch {
                            beginChatUploadTask("Đang xử lý video...")
                            try {
                                val preExportedPath = result.exportedFile?.absolutePath
                                val (uploaded, wasDownscaled) = VideoProcessor.compressAndUploadVideo(
                                    context = context,
                                    engine = engine,
                                    sourceUri = result.exportedUri,
                                    videoFilter = if (preExportedPath != null) {
                                        SoulLinkFilterPreset.ORIGINAL
                                    } else {
                                        result.editSpec.filter
                                    },
                                    preExportedFilePath = preExportedPath,
                                    preExportedThumbBytes = result.thumbnailBytes,
                                    preExportedWidth = result.width,
                                    preExportedHeight = result.height,
                                    preExportedDurationMs = result.durationMs,
                                    durationHintMs = result.durationMs,
                                    onStageChange = { stage -> updateChatUploadStatus(stage) },
                                    onProgress = { progress ->
                                        val pct = (progress * 100f).toInt().coerceIn(0, 100)
                                        updateChatUploadStatus("Đang nén video ($pct%)...")
                                    },
                                    onUploadProgress = { pct ->
                                        updateChatUploadStatus("Đang tải lên ($pct%)...")
                                    },
                                )
                                val caption = when {
                                    result.editSpec.filter != SoulLinkFilterPreset.ORIGINAL ->
                                        "Video ${uploaded.width}x${uploaded.height} · Bộ lọc: ${result.editSpec.filter.label}"
                                    wasDownscaled ->
                                        "Video đã tối ưu về ${uploaded.width}x${uploaded.height}"
                                    else -> ""
                                }
                                dispatchChatVideoRecord(target, replyTarget, uploaded, caption)
                                haptics.onPinUnlockSuccess()
                            } catch (e: Exception) {
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.chatDiagnosticError = e.toDiagnosticError(
                                    featureName = "Upload_Video_Chat",
                                    endpointOrSource = "$baseUrl/api/v1/videos/upload",
                                )
                            } finally {
                                endChatUploadTask()
                            }
                        }
                    },
                    onOpenPinLock = {
                        scope.launch {
                            val sec = withContext(Dispatchers.IO) {
                                val loaded = runCatching { engine.getPinSecurityState() }.getOrNull()
                                if (loaded != null) {
                                    stateViewModel.cachedPinSecurityState = loaded
                                    if (loaded.pinEnabled) {
                                        runCatching { engine.markAppLocked() }
                                    }
                                }
                                loaded
                            }
                            if (sec?.pinEnabled == true) {
                                isBiometricUnlockEnabled = sec.biometricEnabled
                                isAppLocked = true
                                biometricPromptEpoch += 1
                            } else {
                                stateViewModel.selectTab(4)
                            }
                        }
                    },
                    onBackFromMessages = if (showMessagesScreen) {
                        { stateViewModel.updateShowMessagesScreen(false) }
                    } else {
                        null
                    },
                    onOpenUserProfile = ::navigateToUserProfile,
                    onClearConversation = { target, clearScope ->
                        val (convType, targetId) = when (target) {
                            is ActiveConversationTarget.Direct -> "DIRECT" to target.partner.userId
                            is ActiveConversationTarget.Group -> "GROUP" to target.group.id
                        }
                        withContext(Dispatchers.IO) {
                            runCatching {
                                engine.clearConversationMessages(convType, targetId, clearScope)
                                Unit
                            }
                        }.also { result ->
                            if (result.isSuccess) {
                                stateViewModel.updateActiveConversation(null)
                            }
                        }
                    },
                )
                if (hasPendingE2eeRestore && hasSkippedE2eeRestoreThisSession && activeConversation == null && !showMessageArchive) {
                    Surface(
                        onClick = { showRestoreE2eePinBackupDialog = true },
                        color = Color(0xFF18181B),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF6366F1).copy(alpha = 0.5f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = if (!showMessagesScreen && selectedTab == 3) {
                                    navBottomPadding + 68.dp
                                } else {
                                    navBottomPadding + 16.dp
                                },
                            )
                            .fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Color(0xFF818CF8),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Chưa khôi phục tin nhắn cũ. Chạm để nhập mã PIN.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE5E7EB),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Khôi phục",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF818CF8),
                            )
                        }
                    }
                }
                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showFriendsScreen,
                            enter = MeyinMotion.screenEnterTransition(reducedMotion),
                            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
                            modifier = Modifier.zIndex(3f),
                        ) {
                            BackHandler(enabled = showFriendsScreen) {
                                stateViewModel.updateShowFriendsScreen(false)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(baseBg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .consumeWindowInsets(WindowInsets.statusBars)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(onClick = { stateViewModel.updateShowFriendsScreen(false) }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Quay lại",
                                        )
                                    }
                                    Text(
                                        text = "Bạn bè & Tìm kiếm",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                FriendsAreaScreen(
                                    stateViewModel = stateViewModel,
                                    engine = engine,
                                    scaffoldInnerPadding = PaddingValues(
                                        top = 0.dp,
                                        bottom = navBottomPadding + 16.dp,
                                    ),
                                    pendingProfileLink = incomingProfileLink,
                                    onConsumePendingProfileLink = onConsumeIncomingProfileLink,
                                    onQuickMessage = { friend ->
                                        if (!friend.userId.equals(profile.id, ignoreCase = true)) {
                                            stateViewModel.updateShowFriendsScreen(false)
                                            stateViewModel.updateActiveConversation(
                                                ActiveConversationTarget.Direct(
                                                    ChatPartnerUiModel(
                                                        userId = friend.userId,
                                                        username = friend.username,
                                                        displayName = friend.displayName,
                                                        avatarUrl = friend.avatarUrl,
                                                        isOnline = friend.isOnline,
                                                        isVerifiedRealUser = friend.isVerifiedRealUser,
                                                        relationType = friend.relationType,
                                                        moodSummary = listOf(friend.moodEmoji, friend.moodText)
                                                            .filter { it.isNotBlank() }
                                                            .joinToString(" "),
                                                    )
                                                )
                                            )
                                            stateViewModel.updateShowMessagesScreen(true)
                                        }
                                    },
                                    onOpenCommunityGroup = { group ->
                                        stateViewModel.updateShowFriendsScreen(false)
                                        stateViewModel.updateActiveCommunityGroup(group)
                                    },
                                    onOpenUserProfile = ::navigateToUserProfile,
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showSavedAndLiked,
                            enter = MeyinMotion.screenEnterTransition(reducedMotion),
                            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
                            modifier = Modifier.zIndex(4f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(baseBg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                SavedAndLikedScreen(
                                    stateViewModel = stateViewModel,
                                    engine = engine,
                                    currentUserId = profile.id,
                                    currentUserUsername = profile.username,
                                    onBack = { stateViewModel.updateShowSavedAndLiked(false) },
                                    onOpenUserProfile = ::navigateToUserProfile,
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showMusicScreen,
                            enter = MeyinMotion.screenEnterTransition(reducedMotion),
                            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
                            modifier = Modifier.zIndex(5f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(baseBg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                MusicScreen(
                                    engine = engine,
                                    imageLoader = imageLoader,
                                    currentUserId = profile.id,
                                    onBack = { stateViewModel.updateShowMusicScreen(false) },
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = activeCommunityGroup != null,
                            enter = MeyinMotion.screenEnterTransition(reducedMotion),
                            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
                            modifier = Modifier.zIndex(6f),
                        ) {
                            DisposableEffect(Unit) {
                                onDispose {
                                    if (stateViewModel.activeCommunityGroup == null) {
                                        lastCommunityGroupRef.value = null
                                    }
                                }
                            }
                            renderedCommunityGroup?.let { group ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(baseBg)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {},
                                        ),
                                ) {
                                    GroupDetailScreen(
                                        group = group,
                                        engine = engine,
                                        currentUserId = profile.id,
                                        imageLoader = imageLoader,
                                        bottomBarClearance = navBottomPadding + 96.dp,
                                        onBack = { stateViewModel.updateActiveCommunityGroup(null) },
                                        onGroupUpdated = { updated -> stateViewModel.updateActiveCommunityGroup(updated) },
                                        onOpenUserProfile = ::navigateToUserProfile,
                                    )
                                }
                            }
                        }
        }

        val shouldShowBottomNav = !isInPictureInPictureMode &&
            !isAppLocked &&
            activeCommunityGroup == null &&
            !showFriendsScreen &&
            !showMessagesScreen &&
            !showMusicScreen &&
            !showSavedAndLiked &&
            !showStoreScreen &&
            !(selectedTab == 2 && stateViewModel.selectedMarketItem != null) &&
            selectedTab != 3 &&
            !(selectedTab == 4 && (showProfileSettings || showStoryArchive || showSavedAndLiked || showCoupleSubScreen))

        val shouldShowMeycSwitcher = !isInPictureInPictureMode &&
            !isAppLocked &&
            activeCommunityGroup == null &&
            !showFriendsScreen &&
            !showMessagesScreen &&
            !showMusicScreen &&
            !showSavedAndLiked &&
            !showStoreScreen &&
            selectedTab == 3 &&
            activeConversation == null &&
            !showMessageArchive

        DisposableEffect(shouldShowBottomNav) {
            isBottomNavCurrentlyVisible = shouldShowBottomNav
            onDispose { isBottomNavCurrentlyVisible = false }
        }

        AnimatedVisibility(
            visible = showStoreScreen,
            enter = MeyinMotion.screenEnterTransition(reducedMotion),
            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
        ) {
            BackHandler(enabled = showStoreScreen && stateViewModel.selectedMarketItem == null) {
                showStoreScreen = false
            }
            Surface(
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxSize(),
            ) {
                MarketScreen(
                    stateViewModel = stateViewModel,
                    profile = profile,
                    contentPadding = innerPadding,
                    onBack = { showStoreScreen = false },
                    onMessageSeller = { item ->
                        if (!item.seller.id.equals(profile.id, ignoreCase = true)) {
                            showStoreScreen = false
                            stateViewModel.updateActiveConversation(
                                ActiveConversationTarget.Direct(
                                    ChatPartnerUiModel(
                                        userId = item.seller.id,
                                        username = item.seller.username,
                                        displayName = item.seller.displayName.ifBlank { item.seller.username },
                                        avatarUrl = item.seller.avatarUrl,
                                        isOnline = false,
                                        isVerifiedRealUser = item.seller.isVerified,
                                        relationType = "market",
                                        sellerTier = item.seller.sellerTier,
                                    )
                                )
                            )
                            stateViewModel.updateShowMessagesScreen(true)
                            stateViewModel.sendDirectProductInquiryMessage(
                                partnerId = item.seller.id,
                                item = item,
                            )
                        }
                    },
                    onNavigateToCccdVerification = {
                        showStoreScreen = false
                        stateViewModel.pendingOpenCccdVerification = true
                        stateViewModel.selectTab(4)
                        stateViewModel.updateShowProfileSettings(true)
                    },
                )
            }
        }

        val liveNetworkStatus by NetworkStateMonitor.networkStatus.collectAsState()
        val liveDiagnosticErrors by stateViewModel.diagnosticErrors.collectAsState()
        val activeNetworkDiagnostic = liveDiagnosticErrors.values
            .map { it.toAppDiagnosticError() }
            .firstOrNull { it.isNetworkOrGatewayError() }
            ?: stateViewModel.networkError?.takeIf { it.isNetworkOrGatewayError() }

        val isDeviceOffline = liveNetworkStatus.connectionType == ConnectionType.OFFLINE
        val isHealthCheckFailed = liveNetworkStatus.lastHealthCheckOk == false
        val hasConnectionFailure = isDeviceOffline || isHealthCheckFailed || activeNetworkDiagnostic != null
        var isConnectionDialogDismissed by remember { mutableStateOf(false) }

        SideEffect(liveNetworkStatus.connectionType, liveNetworkStatus.lastHealthCheckOk) {
            if (liveNetworkStatus.connectionType != ConnectionType.OFFLINE &&
                liveNetworkStatus.lastHealthCheckOk == true
            ) {
                stateViewModel.clearNetworkError()
                stateViewModel.clearDiagnosticError(DiagnosticScope.WEB_SOCKET)
            }
        }

        SideEffect(hasConnectionFailure) {
            if (!hasConnectionFailure) {
                isConnectionDialogDismissed = false
            }
        }

        val activeGroupInvite = pendingGroupInviteCode
        val isSecurityOverlayBlocking = isAppLocked || isDeviceBanned || !hasCheckedInitialColdLock

        SideEffect(selectedTab) {
            if (selectedTab == 2) {
                stateViewModel.selectTab(0)
            }
        }

        if (!isSecurityOverlayBlocking && !activeGroupInvite.isNullOrBlank()) {
            val displayInviteCode = remember(activeGroupInvite) {
                val parsed = runCatching { android.net.Uri.parse(activeGroupInvite) }.getOrNull()
                parsed?.lastPathSegment?.trim()?.takeIf { it.isNotEmpty() }
                    ?: parsed?.getQueryParameter("code")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: parsed?.getQueryParameter("invite")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: activeGroupInvite
            }
            AlertDialog(
                onDismissRequest = {
                    if (!isJoiningPendingGroup) {
                        pendingGroupInviteCode = null
                        pendingGroupJoinError = null
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                title = {
                    Text(
                        text = "Xác nhận tham gia nhóm",
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Bạn có muốn tham gia nhóm từ liên kết mời này không?",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "Mã mời: $displayInviteCode",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        pendingGroupJoinError?.takeIf { it.isNotBlank() }?.let { errText ->
                            Text(
                                text = errText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !isJoiningPendingGroup,
                        onClick = {
                            haptics.onSegmentTick()
                            pendingGroupInviteCode = null
                            pendingGroupJoinError = null
                        },
                    ) {
                        Text("Hủy")
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !isJoiningPendingGroup,
                        onClick = {
                            haptics.onSegmentTick()
                            scope.launch {
                                isJoiningPendingGroup = true
                                pendingGroupJoinError = null
                                val joined = withContext(Dispatchers.IO) {
                                    runCatching { engine.joinGroupByInvite(activeGroupInvite).toUiModel() }
                                }
                                isJoiningPendingGroup = false
                                joined.onSuccess { g ->
                                    haptics.onPinUnlockSuccess()
                                    pendingGroupInviteCode = null
                                    pendingGroupJoinError = null
                                    if (g.isChatGroup) {
                                        refreshChatGroups()
                                        stateViewModel.updateActiveCommunityGroup(null)
                                        stateViewModel.updateActiveConversation(ActiveConversationTarget.Group(g))
                                        stateViewModel.updateShowMessagesScreen(true)
                                    } else {
                                        stateViewModel.updateActiveCommunityGroup(g)
                                    }
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    pendingGroupJoinError = err.message
                                        ?: "Không thể tham gia nhóm. Vui lòng thử lại."
                                }
                            }
                        },
                    ) {
                        Text(if (isJoiningPendingGroup) "Đang tham gia..." else "Tham gia")
                    }
                },
            )
        }

        if (!isSecurityOverlayBlocking && hasConnectionFailure && !isConnectionDialogDismissed) {
            AlertDialog(
                onDismissRequest = { isConnectionDialogDismissed = true },
                containerColor = MaterialTheme.colorScheme.surface,
                icon = {
                    Icon(
                        imageVector = if (isDeviceOffline) Icons.Default.WifiOff else Icons.Default.Refresh,
                        contentDescription = null,
                        tint = if (isDeviceOffline) MaterialTheme.colorScheme.error else Color(0xFFF59E0B),
                    )
                },
                title = {
                    Text(
                        text = if (isDeviceOffline) "Mất kết nối mạng" else "Mất kết nối máy chủ",
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Text(
                        text = if (isDeviceOffline) {
                            "Thiết bị đang mất kết nối Wi-Fi / 4G. Vui lòng kiểm tra mạng và thử lại."
                        } else {
                            "Kết nối tới máy chủ bị gián đoạn. Vui lòng kiểm tra mạng và thử lại."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            haptics.onSegmentTick()
                            isConnectionDialogDismissed = true
                            stateViewModel.clearNetworkError()
                            NetworkStateMonitor.triggerManualSpeedTest(context)
                            scope.launch(Dispatchers.IO) {
                                runCatching { engine.notifyNetworkChanged() }
                            }
                            onRefreshStatus()
                        },
                    ) {
                        Text("Thử lại")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            haptics.onSegmentTick()
                            isConnectionDialogDismissed = true
                        },
                    ) {
                        Text("Đóng")
                    }
                },
            )
        }

        if (showNotificationBlockedBanner && !hasNotificationPermission && !isNotificationBannerDismissed) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f),
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = navBottomPadding + if (shouldShowBottomNav) 92.dp else 16.dp,
                    )
                    .clickable {
                        haptics.onSegmentTick()
                        openAppNotificationSettings(context)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Thông báo đang bị tắt",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "Nhấn để mở Cài đặt thông báo của ứng dụng",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    IconButton(
                        onClick = { isNotificationBannerDismissed = true },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng nhắc nhở",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        } else if (!isSecurityOverlayBlocking &&
            hasNotificationPermission &&
            !isIgnoringBatteryOptimizations &&
            !isBatteryBannerDismissed
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f),
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = navBottomPadding + if (shouldShowBottomNav) 92.dp else 16.dp,
                    )
                    .clickable {
                        haptics.onSegmentTick()
                        runCatching {
                            batteryOptLauncher.launch(
                                SoulLinkNotificationHelper.buildIgnoreBatteryOptimizationIntent(context)
                            )
                        }.onFailure {
                            runCatching {
                                batteryOptLauncher.launch(
                                    SoulLinkNotificationHelper.buildBatteryOptimizationFallbackIntent()
                                )
                            }
                        }
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tắt tối ưu hóa pin để nhận tin nhắn nền",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "Nhấn để cho phép Meyin chạy nền không giới hạn khi tắt màn hình",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    IconButton(
                        onClick = {
                            isBatteryBannerDismissed = true
                            SoulLinkPreferences.setBatteryOptPromptDismissed(context, true)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng nhắc nhở pin",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        // Ẩn/hiện thanh menu đáy mượt bằng fade GPU, tránh hủy/dựng đồng loạt ngay frame bind/unbind CameraX
        AnimatedVisibility(
            visible = shouldShowBottomNav,
            enter = fadeIn(animationSpec = MeyinMotion.tabTween(reducedMotion)),
            exit = fadeOut(animationSpec = MeyinMotion.tabTween(reducedMotion)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            LiquidFloatingNavBar(
                tabs = MainNavTabs,
                selectedIndex = selectedTab,
                tabBadgeCount = { index ->
                    if (index == 3) {
                        stateViewModel.unreadMessagesCount + unreadInteractionNotificationsCount
                    } else {
                        0
                    }
                },
                onSelectTab = { index ->
                    haptics.onSegmentTick()
                    if (index == 2) {
                        android.widget.Toast.makeText(
                            context,
                            "Đang phát triển",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                        return@LiquidFloatingNavBar
                    }
                    if (selectedTab != index) {
                        stateViewModel.updateShowAlbumOverlay(false)
                        stateViewModel.updateShowProfileSettings(false)
                        stateViewModel.updateShowStoryArchive(false)
                        stateViewModel.updateShowSavedAndLiked(false)
                        stateViewModel.updateShowCoupleSubScreen(false)
                        stateViewModel.selectedMarketItem = null
                        stateViewModel.updateShowMessageArchive(false)
                        if (index == 3) {
                            meycSubTab = 0 // Mặc định mở thẳng Camera / Moment khi vào Meyc
                        }
                        stateViewModel.selectTab(index)
                        if (index == 3) {
                            val nowMs = SystemClock.elapsedRealtime()
                            if (nowMs - lastMeycFriendsRefreshAtMs >= meycRefreshCooldownMs) {
                                lastMeycFriendsRefreshAtMs = nowMs
                                scope.launch { refreshFriendsOnly() }
                            }
                        }
                    } else if (index == 0) {
                        // Đang ở Trang chủ và bấm lại tab Trang chủ -> cuộn lên đầu & làm mới bảng tin
                        stateViewModel.triggerHomeReselect()
                    } else if (index == 1) {
                        // Đang ở Video (hoặc bấm 2 lần liên tiếp) -> cuộn về đầu & làm mới danh sách Video
                        stateViewModel.triggerVideoReselect()
                    }
                },
                motionState = navMotionState,
            )
        }

        AnimatedVisibility(
            visible = shouldShowMeycSwitcher,
            enter = fadeIn(animationSpec = MeyinMotion.tabTween(reducedMotion)),
            exit = fadeOut(animationSpec = MeyinMotion.tabTween(reducedMotion)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MeycSwitcherBar(
                selectedSubTab = meycSubTab,
                unreadBadgeCount = stateViewModel.unreadMessagesCount + unreadInteractionNotificationsCount,
                onSelectMessages = {
                    haptics.onSegmentTick()
                    val switchingToMessages = meycSubTab != 1
                    meycSubTab = 1
                    val nowMs = SystemClock.elapsedRealtime()
                    if (switchingToMessages && nowMs - lastMeycInboxRefreshAtMs >= meycRefreshCooldownMs) {
                        lastMeycInboxRefreshAtMs = nowMs
                        scope.launch {
                            refreshChatGroups()
                            refreshNotificationsAndUnread()
                        }
                    }
                    if (switchingToMessages && nowMs - lastMeycFriendsRefreshAtMs >= meycRefreshCooldownMs) {
                        lastMeycFriendsRefreshAtMs = nowMs
                        scope.launch { refreshFriendsOnly() }
                    }
                },
                onSelectMoment = {
                    haptics.onSegmentTick()
                    meycSubTab = 0
                },
                onBackToHome = {
                    haptics.onSegmentTick()
                    stateViewModel.selectTab(0)
                },
            )
        }

        DynamicMediaPillHost(
            imageLoader = imageLoader,
            isInPictureInPictureMode = isInPictureInPictureMode,
            miniPlayerBottomPadding = navBottomPadding + if (shouldShowBottomNav) 70.dp else 14.dp,
            hideOverlay = showMusicScreen,
            onOpenMusicPlayer = { stateViewModel.updateShowMusicScreen(true) },
        )
                }
            }
            composable(
                route = "profile/{userId}",
                arguments = listOf(navArgument("userId") { type = NavType.StringType }),
            ) { backStackEntry ->
                val targetUserId = backStackEntry.arguments?.getString("userId").orEmpty()
                UserProfileScreen(
                    userId = targetUserId,
                    currentUserId = profile.id,
                    currentUserUsername = profile.username,
                    stateViewModel = stateViewModel,
                    engine = engine,
                    onBack = { navController.popBackStack() },
                    onOpenDirectChat = { partner ->
                        navController.popBackStack(route = "main", inclusive = false)
                        stateViewModel.updateActiveCommunityGroup(null)
                        stateViewModel.updateActiveConversation(ActiveConversationTarget.Direct(partner))
                        stateViewModel.updateShowMessagesScreen(true)
                    },
                    onNavigateToUserProfile = { nextUserId ->
                        navigateToUserProfile(nextUserId)
                    },
                )
            }
        }
        val isSecurityOverlayBlocking = isAppLocked || isDeviceBanned || !hasCheckedInitialColdLock
        if (!isSecurityOverlayBlocking) {
            GlobalVideoDownloadBarHost(
                bottomPadding = navBottomPadding + if (isBottomNavCurrentlyVisible) 84.dp else 14.dp,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            // Side drawer Trang chủ đặt ở tầng trên cùng (đè phủ full màn hình kể cả thanh bottom bar)
            FeedHomeDrawerOverlay(
                isOpen = isFeedDrawerOpen,
                activeFeedMode = stateViewModel.homeFeedMode,
                filterFriendsOnly = stateViewModel.feedFilterFriendsOnly,
                cacheSizeLabel = feedCacheSizeLabel,
                onDismiss = { isFeedDrawerOpen = false },
                onOpenMusicPlayer = {
                    isFeedDrawerOpen = false
                    stateViewModel.updateShowMusicScreen(true)
                },
                onSelectFeedFilter = { targetFilter ->
                    isFeedDrawerOpen = false
                    when (targetFilter) {
                        FeedDrawerFilter.RECOMMENDED -> {
                            stateViewModel.requestHomeFeedFilter(HomeFeedMode.RECOMMENDED, friendsOnly = false)
                        }
                        FeedDrawerFilter.NEARBY -> {
                            stateViewModel.requestHomeFeedFilter(HomeFeedMode.NEARBY, friendsOnly = false)
                        }
                        FeedDrawerFilter.FRIENDS -> {
                            stateViewModel.requestHomeFeedFilter(stateViewModel.homeFeedMode, friendsOnly = true)
                        }
                    }
                },
                onOpenSavedPosts = {
                    isFeedDrawerOpen = false
                    stateViewModel.updateShowSavedAndLiked(true)
                },
                onOpenNearbyFriends = {
                    isFeedDrawerOpen = false
                    stateViewModel.updateShowFriendsScreen(true)
                },
                onOpenStore = {
                    isFeedDrawerOpen = false
                    showStoreScreen = true
                },
                onOpenCoupleSubScreen = {
                    isFeedDrawerOpen = false
                    scope.launch {
                        MeyinMotion.awaitTransition(reducedMotion, 80L)
                        stateViewModel.coupleSubScreenOriginTab = stateViewModel.selectedTab
                        stateViewModel.selectTab(4)
                        stateViewModel.updateShowCoupleSubScreen(true)
                        refreshDashboardAndFriends()
                    }
                },
                onClearCoilImageCache = {
                    isFeedDrawerOpen = false
                    showFeedCacheManagerSheet = true
                },
            )
            if (showFeedCacheManagerSheet) {
                MeyinCacheManagerSheet(
                    imageLoaders = listOf(feedImageLoader, imageLoader, chatImageLoader),
                    onCacheUpdated = { totalBytes ->
                        feedCacheSizeLabel = formatMeyinCacheSize(totalBytes)
                    },
                    onDismiss = { showFeedCacheManagerSheet = false },
                )
            }
            InAppNotificationBannerHost(
                banner = stateViewModel.activeInAppBanner,
                imageLoader = imageLoader,
                onDismiss = { stateViewModel.dismissInAppBanner() },
                onBannerClick = { banner ->
                    when {
                        !banner.directPeerId.isNullOrBlank() -> {
                            val peer = banner.directPeerId
                            val friend = stateViewModel.cachedFriends.firstOrNull {
                                it.userId.equals(peer, ignoreCase = true)
                            }
                            stateViewModel.updateActiveConversation(
                                ActiveConversationTarget.Direct(
                                    ChatPartnerUiModel(
                                        userId = peer,
                                        username = friend?.username.orEmpty(),
                                        displayName = friend?.displayName?.ifBlank { banner.title } ?: banner.title,
                                        avatarUrl = friend?.avatarUrl ?: banner.avatarUrl,
                                        isOnline = friend?.isOnline ?: false,
                                        isVerifiedRealUser = friend?.isVerifiedRealUser ?: false,
                                        relationType = friend?.relationType ?: "friend",
                                    )
                                )
                            )
                            stateViewModel.updateShowMessageArchive(false)
                            stateViewModel.updateShowMessagesScreen(true)
                        }
                        !banner.groupId.isNullOrBlank() -> {
                            val targetGroup = stateViewModel.chatGroups.firstOrNull {
                                it.id.equals(banner.groupId, ignoreCase = true)
                            }
                            if (targetGroup != null) {
                                stateViewModel.updateActiveConversation(
                                    ActiveConversationTarget.Group(targetGroup)
                                )
                            }
                            stateViewModel.updateShowMessageArchive(false)
                            stateViewModel.updateShowMessagesScreen(true)
                        }
                        !banner.postId.isNullOrBlank() -> {
                            stateViewModel.openPostFromNotification(
                                postId = banner.postId,
                                commentId = banner.commentId,
                            )
                        }
                        banner.openCoupleSubScreen -> {
                            stateViewModel.selectTab(4)
                            stateViewModel.updateShowCoupleSubScreen(true)
                        }
                        banner.openFriendsSubScreen -> {
                            stateViewModel.updateShowFriendsScreen(true)
                        }
                        banner.targetTab != null -> {
                            stateViewModel.selectTab(banner.targetTab)
                        }
                    }
                },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        if (isAppLocked) {
            AppPinLockOverlay(
                backdropState = backdropState,
                biometricEnabled = isBiometricUnlockEnabled,
                biometricPromptEpoch = biometricPromptEpoch,
                engine = engine,
                onUnlocked = {
                    isAppLocked = false
                    wasBackgrounded = false
                    scope.launch(Dispatchers.IO) {
                        runCatching { engine.markAppUnlocked() }
                    }
                },
            )
        } else if (!hasCheckedInitialColdLock) {
            // Che UI nhạy cảm trong lúc cold start chờ kiểm tra trạng thái khóa PIN từ Rust Core
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            )
        }
    }

    val allowForegroundModals = !isAppLocked && !isDeviceBanned && hasCheckedInitialColdLock

    if (allowForegroundModals && couplePairingDialogOpen) {
        CouplePairingDialog(
            engine = engine,
            myUsername = profile.username,
            initialInviteCode = coupleState.inviteCode,
            onDismiss = { couplePairingDialogOpen = false },
            onPairedOrRequestSent = {
                scope.launch {
                    refreshDashboardAndFriends()
                }
            },
            onNavigateToFriendsTab = {
                couplePairingDialogOpen = false
                stateViewModel.updateShowFriendsScreen(true)
            },
        )
    }

    if (allowForegroundModals && isInMessagesArea && showCreateE2eePinBackupSheet) {
        CreateE2eePinBackupSheet(
            engine = engine,
            onDismiss = { showCreateE2eePinBackupSheet = false },
            onBackupSuccess = { showCreateE2eePinBackupSheet = false },
        )
    }

    if (allowForegroundModals && showRestoreE2eePinBackupDialog) {
        RestoreE2eePinBackupDialog(
            engine = engine,
            onDismissSkip = {
                showRestoreE2eePinBackupDialog = false
                hasSkippedE2eeRestoreThisSession = true
            },
            onRestored = {
                showRestoreE2eePinBackupDialog = false
                hasPendingE2eeRestore = false
                hasSkippedE2eeRestoreThisSession = false
                stateViewModel.bumpE2eeRestoreRevision()
                onRefreshStatus()
                scope.launch {
                    refreshDashboardAndFriends()
                }
            },
        )
    }

    val activeNotifPost = notificationOpenedPost
    if (allowForegroundModals && activeNotifPost != null) {
        CommentsBottomSheet(
            post = activeNotifPost,
            engine = engine,
            imageLoader = feedImageLoader,
            friends = stateViewModel.cachedFriends,
            currentUserId = stateViewModel.profile.id,
            highlightCommentId = notificationHighlightCommentId,
            onDismiss = {
                notificationOpenedPost = null
                notificationHighlightCommentId = null
            },
            onCommentAdded = {
                stateViewModel.incrementPostCommentCount(activeNotifPost.id)
            },
            onCommentsCountSynced = { syncedCount ->
                val updated = stateViewModel.setPostCommentCount(activeNotifPost.id, syncedCount)
                notificationOpenedPost = updated ?: activeNotifPost.copy(commentsCount = syncedCount)
            },
            onFetchComments = {
                stateViewModel.fetchCommentsDetailed(activeNotifPost.id)
                    .getOrNull()?.toImmutableList()
                    ?: engine.fetchPostComments(activeNotifPost.id).map { it.toUiModel() }.toImmutableList()
            },
            onCreateCommentWithParent = { content, parentId ->
                stateViewModel.createCommentDetailed(activeNotifPost.id, content, parentId)
                    .getOrNull()
                    ?: engine.createPostComment(activeNotifPost.id, content).toUiModel()
            },
            onAuthorClick = { uid ->
                notificationOpenedPost = null
                notificationHighlightCommentId = null
                navigateToUserProfile(uid)
            },
        )
    }
}

private class LastGroupHolder(var value: GroupSummaryUiModel?)

private class BooleanRef(var value: Boolean)

private fun hasPostNotificationsPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class ViolationLockUiInfo(
    val username: String,
    val password: String,
    val reason: String,
    val appealDeadlineIso: String?,
)

private fun parseViolationLockInfo(
    username: String,
    password: String,
    rawError: String,
): ViolationLockUiInfo {
    var reason = "Vi phạm quy định cộng đồng"
    var deadlineIso: String? = null
    val jsonStart = rawError.indexOf('{')
    if (jsonStart >= 0) {
        runCatching {
            val root = org.json.JSONObject(rawError.substring(jsonStart))
            val data = root.optJSONObject("data") ?: root
            data.optString("reason").trim().takeIf { it.isNotEmpty() }?.let { reason = it }
            data.optString("appeal_deadline").trim().takeIf { it.isNotEmpty() }?.let { deadlineIso = it }
        }
    }
    return ViolationLockUiInfo(
        username = username,
        password = password,
        reason = reason,
        appealDeadlineIso = deadlineIso,
    )
}

private fun formatAppealCountdown(deadlineIso: String?): String {
    val deadline = deadlineIso?.let {
        runCatching { java.time.Instant.parse(it.trim()) }.getOrNull()
    } ?: return "Còn trong thời hạn 7 ngày để gửi khiếu nại trước khi dữ liệu bị xóa vĩnh viễn."
    val remaining = java.time.Duration.between(java.time.Instant.now(), deadline)
    if (remaining.isNegative || remaining.isZero) {
        return "Đã hết thời hạn 7 ngày khiếu nại; tài khoản đang chờ hệ thống xóa dữ liệu."
    }
    val days = remaining.toDays()
    val hours = remaining.toHours() % 24
    val minutes = remaining.toMinutes() % 60
    return "Còn $days ngày $hours giờ $minutes phút trước khi toàn bộ dữ liệu và bài viết bị xóa vĩnh viễn."
}

@Composable
private fun ViolationLockAppealDialog(
    info: ViolationLockUiInfo,
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    var appealText by rememberSaveable(info.username) { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    var submittedSuccess by remember { mutableStateOf(false) }
    val countdownText = remember(info.appealDeadlineIso) {
        formatAppealCountdown(info.appealDeadlineIso)
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = Color(0xFFFF3B30),
            )
        },
        title = {
            Text(
                text = "Tài khoản bị khóa do vi phạm",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Lý do: ${info.reason}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    color = Color(0xFFFF3B30).copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = countdownText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFF3B30),
                        modifier = Modifier.padding(12.dp),
                    )
                }
                if (submittedSuccess) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Đã gửi đơn khiếu nại thành công. Quản trị viên sẽ xem xét và phản hồi sớm nhất.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = appealText,
                        onValueChange = {
                            appealText = it
                            submitError = null
                        },
                        enabled = !submitting,
                        label = { Text("Nội dung khiếu nại") },
                        placeholder = { Text("Trình bày lý do khiếu nại (tối thiểu 10 ký tự)...") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    submitError?.takeIf { it.isNotBlank() }?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (submittedSuccess) {
                Button(onClick = onDismiss) {
                    Text("Đóng")
                }
            } else {
                Button(
                    enabled = !submitting && appealText.trim().length >= 10,
                    onClick = {
                        scope.launch {
                            submitting = true
                            submitError = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    engine.submitAccountAppeal(
                                        username = info.username,
                                        password = info.password,
                                        reason = appealText.trim(),
                                    )
                                }
                            }
                            submitting = false
                            res.onSuccess {
                                haptics.onPinUnlockSuccess()
                                submittedSuccess = true
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                submitError = err.message ?: "Không thể gửi đơn khiếu nại"
                            }
                        }
                    },
                ) {
                    Text(if (submitting) "Đang gửi..." else "Gửi khiếu nại")
                }
            }
        },
        dismissButton = {
            if (!submittedSuccess) {
                TextButton(
                    enabled = !submitting,
                    onClick = onDismiss,
                ) {
                    Text("Đóng")
                }
            }
        },
    )
}

@Composable
private fun MeycSwitcherBar(
    selectedSubTab: Int,
    unreadBadgeCount: Int,
    onSelectMessages: () -> Unit,
    onSelectMoment: () -> Unit,
    onBackToHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val activeIconColor = if (isDark) Color(0xFFC084FC) else Color(0xFF8B5CF6)
    val inactiveIconColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val activeBgBrush = remember(isDark) {
        androidx.compose.ui.graphics.Brush.horizontalGradient(
            colors = if (isDark) {
                listOf(Color(0xFF8B5CF6).copy(alpha = 0.28f), Color(0xFFD946EF).copy(alpha = 0.24f))
            } else {
                listOf(Color(0xFFF3E8FF), Color(0xFFFCE7F3))
            },
        )
    }
    val inactiveBgBrush = remember {
        androidx.compose.ui.graphics.Brush.horizontalGradient(
            colors = listOf(Color.Transparent, Color.Transparent),
        )
    }
    val inactiveBorder = remember(isDark) {
        BorderStroke(
            width = 0.75.dp,
            color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
        )
    }

    Surface(
        modifier = modifier
            .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp)
            .padding(horizontal = 20.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconButton(
                onClick = onBackToHome,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại Trang chủ",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
                border = if (selectedSubTab == 0) null else inactiveBorder,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selectedSubTab == 0) activeBgBrush else inactiveBgBrush)
                    .clickable(onClick = onSelectMoment),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (selectedSubTab == 0) Icons.Rounded.PhotoCamera else Icons.Outlined.PhotoCamera,
                        contentDescription = "Moment",
                        tint = if (selectedSubTab == 0) activeIconColor else inactiveIconColor,
                        modifier = Modifier.size(23.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
                border = if (selectedSubTab == 1) null else inactiveBorder,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selectedSubTab == 1) activeBgBrush else inactiveBgBrush)
                    .clickable(onClick = onSelectMessages),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (selectedSubTab == 1) Icons.AutoMirrored.Rounded.Chat else Icons.AutoMirrored.Outlined.Chat,
                        contentDescription = "Tin nhắn",
                        tint = if (selectedSubTab == 1) activeIconColor else inactiveIconColor,
                        modifier = Modifier.size(23.dp),
                    )
                    if (unreadBadgeCount > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(if (unreadBadgeCount > 9) 16.dp else 14.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444)),
                        ) {
                            Text(
                                text = if (unreadBadgeCount > 99) "99+" else unreadBadgeCount.toString(),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
