package com.soullink.android

import android.app.ActivityManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Bundle
import android.util.Rational
import androidx.core.content.ContextCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.ui.SoulLinkApp
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.components.LocalIsInPictureInPictureMode
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.rememberSoulLinkHaptics
import com.soullink.android.ui.media.LocalChatImageLoader
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.createChatImageLoader
import com.soullink.android.ui.media.createFeedImageLoader
import com.soullink.android.ui.media.createSoulLinkImageLoader
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.SoulLinkTheme
import com.soullink.android.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Kế thừa FragmentActivity (lớp con của ComponentActivity) để tương thích với androidx.biometric.BiometricPrompt
// khi hiển thị hộp thoại xác thực Khuôn mặt 3D / Vân tay trên Android.
// Sử dụng SoulLinkStateViewModel + SavedStateHandle để bảo toàn trạng thái qua xoay màn hình & Process Death.
class MainActivity : FragmentActivity() {
    private val stateViewModel: SoulLinkStateViewModel by lazy {
        ViewModelProvider(this)[SoulLinkStateViewModel::class.java]
    }
    private var incomingProfileLinkState by mutableStateOf<String?>(null)
    private var incomingGroupInviteState by mutableStateOf<String?>(null)
    private var incomingOpenCoupleTabState by mutableStateOf(false)
    private var incomingOpenFriendsTabState by mutableStateOf(false)
    private var incomingOpenTabState by mutableStateOf<Int?>(null)
    private var incomingOpenPeerIdState by mutableStateOf<String?>(null)
    private var incomingOpenGroupIdState by mutableStateOf<String?>(null)
    private var isInPictureInPictureModeState by mutableStateOf(false)

    private val pipControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_PIP_TOGGLE_PLAY_PAUSE) {
                DozMediaPlaybackController.dispatchPipTogglePlayPause()
            }
        }
    }

    companion object {
        private const val ACTION_PIP_TOGGLE_PLAY_PAUSE = "com.soullink.android.PIP_TOGGLE_PLAY_PAUSE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            incomingProfileLinkState = extractIncomingProfileLink(intent)
            incomingGroupInviteState = extractIncomingGroupInvite(intent)
            incomingOpenCoupleTabState = isIncomingCoupleLink(intent)
            consumeNotificationIntentExtras(intent)
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = AndroidColor.TRANSPARENT,
                darkScrim = AndroidColor.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = AndroidColor.TRANSPARENT,
                darkScrim = AndroidColor.TRANSPARENT,
            ),
        )
        window.isNavigationBarContrastEnforced = false
        lockMaxRefreshRate()

        val activityManager = getSystemService(ActivityManager::class.java)
        val isLowRamDevice = SoulLinkApplication.isLowRamDeviceDetected ||
            activityManager?.isLowRamDevice == true
        if (isLowRamDevice) {
            setContent {
                SoulLinkTheme(dynamicColor = false) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0C0E14))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xFF171A24),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = "Thiết bị không đủ cấu hình tối thiểu",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Meyin yêu cầu thiết bị Android 13+ (64-bit arm64-v8a) với bộ nhớ RAM tiêu chuẩn (không phải Android Go / Low-RAM) để vận hành mã hóa E2EE và giải mã video ổn định.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.80f),
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(18.dp))
                                Button(onClick = { finish() }) {
                                    Text("Đóng ứng dụng")
                                }
                            }
                        }
                    }
                }
            }
            return
        }

        val engine = stateViewModel.engine
        DozMediaPlaybackController.attachEngine(engine)
        DozMediaPlaybackController.syncAutoPipPreference(applicationContext)
        ContextCompat.registerReceiver(
            this,
            pipControlReceiver,
            IntentFilter(ACTION_PIP_TOGGLE_PLAY_PAUSE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DozMediaPlaybackController.state
                    .map { mediaState ->
                        Triple(
                            mediaState.isPlayingVideo && !mediaState.isBackgroundAudioOnly,
                            mediaState.autoPipEnabled,
                            mediaState.videoWidth.coerceAtLeast(1) to mediaState.videoHeight.coerceAtLeast(1),
                        )
                    }
                    .distinctUntilChanged()
                    .collectLatest { (isVideoActiveForPip, autoPipEnabled, dimensions) ->
                        val (w, h) = dimensions
                        val aspectRatio = Rational(w, h)
                        val togglePendingIntent = PendingIntent.getBroadcast(
                            this@MainActivity,
                            3001,
                            Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(packageName),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        val playPauseAction = RemoteAction(
                            AndroidIcon.createWithResource(
                                this@MainActivity,
                                if (isVideoActiveForPip) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                            ),
                            if (isVideoActiveForPip) "Tạm dừng" else "Phát tiếp",
                            if (isVideoActiveForPip) "Tạm dừng video" else "Phát tiếp video",
                            togglePendingIntent,
                        )
                        val params = PictureInPictureParams.Builder()
                            .setAspectRatio(aspectRatio)
                            .setAutoEnterEnabled(autoPipEnabled && isVideoActiveForPip)
                            .setSeamlessResizeEnabled(true)
                            .setActions(listOf(playPauseAction))
                            .build()
                        runCatching { setPictureInPictureParams(params) }
                    }
            }
        }
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                SoulLinkPreferences.migratePinSecurityToRustIfNeeded(applicationContext, engine)
            }
            SoulLinkCacheManager.enforceGlobalCacheCeiling(applicationContext)
        }

        setContent {
            var themeMode by remember {
                mutableStateOf(SoulLinkPreferences.getThemeMode(applicationContext))
            }
            var dynamicColorEnabled by remember {
                mutableStateOf(SoulLinkPreferences.isDynamicColorEnabled(applicationContext))
            }
            var coupleAccent by remember {
                mutableStateOf(SoulLinkPreferences.getCoupleAccent(applicationContext))
            }

            val systemInDark = isSystemInDarkTheme()
            val isDarkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemInDark
            }

            // Reactively update Status Bar & Navigation Bar appearance for OLED Dark / Light Mode
            DisposableEffect(isDarkTheme) {
                val barColor = if (isDarkTheme) AndroidColor.BLACK else 0xFFF8F9FA.toInt()
                val barStyle = if (isDarkTheme) {
                    SystemBarStyle.dark(barColor)
                } else {
                    SystemBarStyle.light(barColor, barColor)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                @Suppress("DEPRECATION")
                window.statusBarColor = barColor
                @Suppress("DEPRECATION")
                window.navigationBarColor = barColor
                window.isNavigationBarContrastEnforced = false
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
                lockMaxRefreshRate()
                onDispose {}
            }

            val haptics = rememberSoulLinkHaptics()
            val systemImageLoader = remember(engine) {
                createSoulLinkImageLoader(applicationContext, engine)
            }
            val feedImageLoader = remember(engine) {
                createFeedImageLoader(applicationContext, engine)
            }
            val chatImageLoader = remember(engine) {
                createChatImageLoader(applicationContext, engine)
            }

            SoulLinkTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColorEnabled,
                coupleAccent = coupleAccent,
            ) {
                CompositionLocalProvider(
                    LocalSoulLinkHaptics provides haptics,
                    LocalSoulLinkImageLoader provides systemImageLoader,
                    LocalFeedImageLoader provides feedImageLoader,
                    LocalChatImageLoader provides chatImageLoader,
                    LocalIsInPictureInPictureMode provides isInPictureInPictureModeState,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        SoulLinkApp(
                            stateViewModel = stateViewModel,
                            engine = engine,
                            themeMode = themeMode,
                            onThemeModeChange = { nextMode ->
                                themeMode = nextMode
                                SoulLinkPreferences.setThemeMode(applicationContext, nextMode)
                            },
                            dynamicColorEnabled = dynamicColorEnabled,
                            onDynamicColorChange = { enabled ->
                                dynamicColorEnabled = enabled
                                SoulLinkPreferences.setDynamicColorEnabled(applicationContext, enabled)
                            },
                            coupleAccent = coupleAccent,
                            onCoupleAccentChange = { nextAccent ->
                                coupleAccent = nextAccent
                                SoulLinkPreferences.setCoupleAccent(applicationContext, nextAccent)
                            },
                            incomingProfileLink = incomingProfileLinkState,
                            onConsumeIncomingProfileLink = { incomingProfileLinkState = null },
                            incomingGroupInviteCode = incomingGroupInviteState,
                            onConsumeIncomingGroupInviteCode = { incomingGroupInviteState = null },
                            incomingOpenCoupleTab = incomingOpenCoupleTabState,
                            onConsumeIncomingOpenCoupleTab = { incomingOpenCoupleTabState = false },
                            incomingOpenFriendsTab = incomingOpenFriendsTabState,
                            onConsumeIncomingOpenFriendsTab = { incomingOpenFriendsTabState = false },
                            incomingOpenTab = incomingOpenTabState,
                            onConsumeIncomingOpenTab = { incomingOpenTabState = null },
                            incomingOpenDirectPeerId = incomingOpenPeerIdState,
                            onConsumeIncomingOpenDirectPeerId = { incomingOpenPeerIdState = null },
                            incomingOpenGroupId = incomingOpenGroupIdState,
                            onConsumeIncomingOpenGroupId = { incomingOpenGroupIdState = null },
                            isInPictureInPictureMode = isInPictureInPictureModeState,
                        )
                    }
                }
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPictureInPictureModeState = isInPictureInPictureMode
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipControlReceiver) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        lockMaxRefreshRate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncomingProfileLink(intent)?.let { link ->
            incomingProfileLinkState = link
        }
        extractIncomingGroupInvite(intent)?.let { invite ->
            incomingGroupInviteState = invite
        }
        if (isIncomingCoupleLink(intent)) {
            incomingOpenCoupleTabState = true
        }
        consumeNotificationIntentExtras(intent)
    }

    private fun consumeNotificationIntentExtras(intent: Intent?) {
        if (intent == null) return
        val openCouple = intent.getBooleanExtra(SoulLinkNotificationHelper.EXTRA_OPEN_COUPLE_SUBSCREEN, false)
        if (openCouple) {
            incomingOpenCoupleTabState = true
            intent.removeExtra(SoulLinkNotificationHelper.EXTRA_OPEN_COUPLE_SUBSCREEN)
        }
        val openFriends = intent.getBooleanExtra(SoulLinkNotificationHelper.EXTRA_OPEN_FRIENDS_SUBSCREEN, false)
        if (openFriends) {
            incomingOpenFriendsTabState = true
            intent.removeExtra(SoulLinkNotificationHelper.EXTRA_OPEN_FRIENDS_SUBSCREEN)
        }
        if (intent.hasExtra(SoulLinkNotificationHelper.EXTRA_OPEN_TAB)) {
            val tab = intent.getIntExtra(SoulLinkNotificationHelper.EXTRA_OPEN_TAB, -1)
            if (tab in 0..4 && !openCouple && !openFriends) {
                incomingOpenTabState = tab
            }
            intent.removeExtra(SoulLinkNotificationHelper.EXTRA_OPEN_TAB)
        }
        val peerId = intent.getStringExtra(SoulLinkNotificationHelper.EXTRA_OPEN_DIRECT_PEER_ID)
        if (!peerId.isNullOrBlank()) {
            incomingOpenPeerIdState = peerId
            intent.removeExtra(SoulLinkNotificationHelper.EXTRA_OPEN_DIRECT_PEER_ID)
        }
        val groupId = intent.getStringExtra(SoulLinkNotificationHelper.EXTRA_OPEN_GROUP_ID)
        if (!groupId.isNullOrBlank()) {
            incomingOpenGroupIdState = groupId
            intent.removeExtra(SoulLinkNotificationHelper.EXTRA_OPEN_GROUP_ID)
        }
    }

    private fun lockMaxRefreshRate() {
        runCatching {
            val activeDisplay = display ?: return
            val currentMode = activeDisplay.mode
            val supportedModes = activeDisplay.supportedModes
            if (supportedModes.isEmpty()) return

            // Chọn mode có refreshRate cao nhất (ưu tiên cùng độ phân giải vật lý hiện tại)
            val sameResolutionMax = supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
            val bestMode = sameResolutionMax
                ?: supportedModes.maxByOrNull { it.refreshRate }
                ?: return

            val lp = window.attributes
            if (lp.preferredDisplayModeId != bestMode.modeId ||
                lp.preferredRefreshRate != bestMode.refreshRate
            ) {
                lp.preferredDisplayModeId = bestMode.modeId
                lp.preferredRefreshRate = bestMode.refreshRate
                window.attributes = lp
            }
        }
    }

    private fun isIncomingCoupleLink(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        return data.scheme.equals("soullink", ignoreCase = true) &&
            data.host.equals("couple", ignoreCase = true)
    }

    private fun extractIncomingProfileLink(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return if (data.scheme.equals("soullink", ignoreCase = true) &&
            data.host.equals("user", ignoreCase = true)
        ) {
            data.toString()
        } else {
            null
        }
    }

    private fun extractIncomingGroupInvite(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (!data.scheme.equals("soullink", ignoreCase = true) ||
            !data.host.equals("group", ignoreCase = true)
        ) {
            return null
        }
        val hasCode = data.pathSegments.any { it.isNotBlank() } ||
            !data.getQueryParameter("code").isNullOrBlank() ||
            !data.getQueryParameter("invite").isNullOrBlank()
        // Chỉ chuyển tiếp URI hợp lệ để SoulLinkApp hiển thị hộp thoại xác nhận trước khi gọi join.
        return if (hasCode) data.toString().trim() else null
    }
}
