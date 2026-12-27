package com.soullink.android.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.soullink.android.BuildConfig
import com.soullink.android.security.DeviceFingerprintProvider
import java.io.File
import java.time.Instant
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.soullink.android.ui.media.NormalizedCropRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import androidx.compose.material.icons.outlined.PlayArrow as OutlinedPlayArrow
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.video.VideoFrameDecoder
import coil3.video.videoFrameMillis
import com.soullink.android.security.BiometricAccountEntry
import com.soullink.android.security.BiometricAuthHelper
import com.soullink.android.security.BiometricKeyManager
import com.soullink.android.security.StrongBiometricStatus
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.CacheUsageSnapshot
import com.soullink.android.ui.media.DataQualityPreference
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.util.formatPostTimestamp
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.QrCodeGenerator
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import java.io.ByteArrayOutputStream
import com.soullink.android.ui.model.UserProfileUiModel
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.toUiModel
import kotlinx.collections.immutable.toImmutableList
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.ThemeMode
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.CoreStatusDto
import uniffi.soullink_core.PinAutoLockTimeout
import uniffi.soullink_core.SoulLinkEngine

/**
 * Kiến trúc điều hướng con của tab Hồ sơ (tuân thủ AGENTS.md - khóa cứng 5 tab đáy):
 *
 * 1. **Màn hình chính tab Hồ sơ (`showSettingsSubScreen == false`)** — Tối giản, chỉ hiển thị & chỉnh
 *    sửa thông tin công khai: Ảnh bìa parallax, Avatar (+ nút đổi ảnh), Tên hiển thị, `@username`
 *    kèm nút sao chép, Tiểu sử cá nhân, Biệt danh dành cho người thương, nút **"Lưu thông tin cá nhân"**
 *    và nút **"Chia sẻ trang cá nhân"** (mã QR / link cá nhân).
 * 2. **Nút Menu 3 gạch (`Icons.Rounded.Menu`)** đặt cố định tại góc trên cùng bên phải (bên trong
 *    `statusBarsPadding()` để không đè đồng hồ/pin), mở màn hình con **"Cài đặt & Bảo mật"**.
 * 3. **Màn hình con chuyên biệt `"Cài đặt & Bảo mật"` (`showSettingsSubScreen == true`)** — Ẩn thanh
 *    menu đáy, có nút Back quay lại Hồ sơ, chứa toàn bộ mục nhạy cảm & cấu hình hệ thống chia
 *    thành 3 nhóm thẻ rõ ràng (Liên hệ & Xác thực CCCD, Quyền riêng tư & Khóa ứng dụng, Hệ thống & Đăng xuất).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileTabContent(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    profile: UserProfileUiModel,
    scaffoldInnerPadding: PaddingValues,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    showSettingsSubScreen: Boolean = false,
    onOpenSettingsSubScreen: () -> Unit = {},
    onCloseSettingsSubScreen: () -> Unit = {},
    showStoryArchiveSubScreen: Boolean = false,
    onOpenStoryArchiveSubScreen: () -> Unit = {},
    onCloseStoryArchiveSubScreen: () -> Unit = {},
    showCoupleSubScreen: Boolean = false,
    onOpenCoupleSubScreen: () -> Unit = {},
    onCloseCoupleSubScreen: () -> Unit = {},
    coupleSubScreenContent: @Composable (PaddingValues) -> Unit = {},
    onProfileUpdated: (UserProfileUiModel) -> Unit = {},
    onServerUrlUpdated: (String) -> Unit = {},
    onLockAppNow: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val reducedMotion = LocalMeyinReducedMotion.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val userStorageKey = remember(profile.id, profile.username) {
        profile.id.ifBlank { profile.username }.ifBlank { "default" }
    }

    var displayNameInput by rememberSaveable(profile.displayName) { mutableStateOf(profile.displayName) }
    var bioInput by rememberSaveable(profile.bio) { mutableStateOf(profile.bio) }
    var phoneInput by rememberSaveable(userStorageKey) {
        mutableStateOf(
            profile.phoneNumber.ifBlank {
                SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey).phoneNumber
            }
        )
    }
    var emailInput by rememberSaveable(userStorageKey) {
        mutableStateOf(
            profile.email.ifBlank {
                SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey).email
            }
        )
    }

    var isSavingProfile by remember { mutableStateOf(false) }
    var isUploadingAvatar by remember { mutableStateOf(false) }
    var pendingAvatarUri by remember { mutableStateOf<Uri?>(null) }
    var isUploadingCover by remember { mutableStateOf(false) }
    var pendingCoverUri by remember { mutableStateOf<Uri?>(null) }
    var profileFeedback by remember { mutableStateOf<String?>(null) }
    var profileFeedbackIsError by remember { mutableStateOf(false) }

    var showEditProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showProfileMenuSheet by rememberSaveable { mutableStateOf(false) }
    var selectedContentTab by rememberSaveable { mutableIntStateOf(0) }
    var myProfilePosts by remember { mutableStateOf<List<FeedPostUiModel>>(emptyList()) }
    var isLoadingProfileTabs by remember { mutableStateOf(false) }
    var detailPostId by remember { mutableStateOf<String?>(null) }
    var reelsViewerIds by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var reelsCommentPostId by remember { mutableStateOf<String?>(null) }
    var reelsSharePost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reelsReportingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reelsReportSuccessNotice by remember { mutableStateOf<String?>(null) }

    val detailPost = remember(
        detailPostId,
        myProfilePosts,
        stateViewModel.feedPosts,
        stateViewModel.clipPosts,
        stateViewModel.savedPosts,
        stateViewModel.likedPosts,
    ) {
        val pid = detailPostId ?: return@remember null
        myProfilePosts.firstOrNull { it.id == pid }
            ?: stateViewModel.clipPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.feedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.savedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.likedPosts.firstOrNull { it.id == pid }
    }
    val reelsCommentPost = remember(
        reelsCommentPostId,
        myProfilePosts,
        stateViewModel.feedPosts,
        stateViewModel.clipPosts,
        stateViewModel.savedPosts,
        stateViewModel.likedPosts,
    ) {
        val pid = reelsCommentPostId ?: return@remember null
        myProfilePosts.firstOrNull { it.id == pid }
            ?: stateViewModel.clipPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.feedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.savedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.likedPosts.firstOrNull { it.id == pid }
    }
    fun updateMyProfilePost(postId: String, transform: (FeedPostUiModel) -> FeedPostUiModel) {
        myProfilePosts = myProfilePosts.map { item ->
            if (item.id == postId) transform(item) else item
        }
    }
    var viewerTarget by remember { mutableStateOf<FeedImageViewerTarget?>(null) }
    var showChangeHandleDialog by rememberSaveable { mutableStateOf(false) }
    var handleInput by rememberSaveable(profile.username) { mutableStateOf(profile.username) }
    var handleError by remember { mutableStateOf<String?>(null) }
    var isUpdatingHandle by remember { mutableStateOf(false) }
    var nextAvailableAtIso by rememberSaveable { mutableStateOf<String?>(null) }

    var showShareProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showAccountSwitcherSheet by rememberSaveable { mutableStateOf(false) }
    var showBugReportSheet by rememberSaveable { mutableStateOf(false) }
    var showAppInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showProSellerSheet by rememberSaveable { mutableStateOf(false) }
    var mediaActionTarget by remember { mutableStateOf<ProfileMediaActionTarget?>(null) }
    var fullScreenMediaViewerTarget by remember { mutableStateOf<ProfileMediaActionTarget?>(null) }

    LaunchedEffect(
        profile.id,
        profile.username,
        profile.displayName,
        profile.avatarUrl,
        profile.isVerifiedRealUser,
    ) {
        if (profile.id.isNotBlank() || profile.username.isNotBlank()) {
            val token = withContext(Dispatchers.IO) {
                runCatching {
                    engine.getMediaAuthHeaders("/api/v1/users/me")
                        .authorization
                        .removePrefix("Bearer ")
                        .trim()
                }.getOrDefault("")
            }
            val refreshToken = withContext(Dispatchers.IO) {
                runCatching { engine.getCurrentRefreshToken().orEmpty() }.getOrDefault("")
            }
            SavedAccountSlotsStore.saveCurrentAccount(
                context = context,
                slot = SavedAccountSlot(
                    userId = profile.id,
                    handle = profile.username,
                    displayName = profile.displayName.ifBlank { profile.username },
                    avatarUrl = profile.avatarUrl,
                    token = token,
                    refreshToken = refreshToken,
                    isVerifiedCccd = profile.isVerifiedRealUser,
                ),
            )
        }
    }

    LaunchedEffect(profile.id) {
        if (profile.id.isNotBlank()) {
            if (myProfilePosts.isEmpty()) {
                MeyinMotion.awaitTransition(reducedMotion, MeyinMotion.TAB_TRANSITION_MS.toLong())
            }
            stateViewModel.fetchProSellerStatus()
            isLoadingProfileTabs = true
            withContext(Dispatchers.IO) {
                runCatching { engine.getPublicUserProfile(profile.id).toUiModel() }
                    .onSuccess { detail ->
                        withContext(Dispatchers.Main) {
                            myProfilePosts = detail.posts
                            stateViewModel.syncPostsSnapshot(detail.posts)
                        }
                    }
                runCatching {
                    val saved = engine.fetchMyBookmarkedPosts().map { it.toUiModel() }.toImmutableList()
                    withContext(Dispatchers.Main) { stateViewModel.savedPosts = saved }
                }
                runCatching {
                    val liked = engine.fetchMyLikedPosts().map { it.toUiModel() }.toImmutableList()
                    withContext(Dispatchers.Main) { stateViewModel.likedPosts = liked }
                }
            }
            stateViewModel.fetchMarketItems(mine = true)
            isLoadingProfileTabs = false
        }
    }

    // Keep local phone/email inputs strictly synchronized with server-authoritative profile
    LaunchedEffect(profile.id, profile.phoneNumber, profile.email) {
        if (profile.phoneNumber != phoneInput) {
            phoneInput = profile.phoneNumber
        }
        if (profile.email != emailInput) {
            emailInput = profile.email
        }
    }

    // Sync local phone/email from Rust Core SQLite into profile UI model on initial composition
    LaunchedEffect(userStorageKey) {
        val saved = withContext(Dispatchers.IO) {
            SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey)
        }
        val mergedPhone = profile.phoneNumber.ifBlank { saved.phoneNumber }
        val mergedEmail = profile.email.ifBlank { saved.email }
        if (mergedPhone != profile.phoneNumber || mergedEmail != profile.email) {
            onProfileUpdated(profile.copy(phoneNumber = mergedPhone, email = mergedEmail))
        }
    }

    val hasProfileSubScreen = showCoupleSubScreen || showStoryArchiveSubScreen || showSettingsSubScreen
    val profileDepthProgress by animateFloatAsState(
        targetValue = if (hasProfileSubScreen) 1f else 0f,
        animationSpec = MeyinMotion.screenTween(
            reducedMotion = reducedMotion,
            durationMillis = if (hasProfileSubScreen) MeyinMotion.SCREEN_ENTER_MS else MeyinMotion.SCREEN_EXIT_MS,
        ),
        label = "profileSubDepthProgress",
    )

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingAvatarUri = uri
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingCoverUri = uri
        }
    }

    val scrollState = rememberScrollState(initial = stateViewModel.profileScrollOffset)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }
            .distinctUntilChanged()
            .collect { offset ->
                stateViewModel.updateProfileScroll(offset)
            }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val backgroundColor = MaterialTheme.colorScheme.background
    val coverHeight = 192.dp + scaffoldInnerPadding.calculateTopPadding()
    val avatarSize = 84.dp
    val avatarOverlap = avatarSize / 2

    val effectiveDisplayName = profile.displayName
        .ifBlank { profile.username }
        .ifBlank { "Tài khoản Meyin" }
    val avatarInitial = effectiveDisplayName.trim().take(1).uppercase().ifBlank { "?" }
    val handlePart = profile.username.takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty()
    val moodPart = profile.moodStatus.takeIf { it.isNotBlank() }.orEmpty()
    val headerSubtitle = listOf(handlePart, moodPart).filter { it.isNotBlank() }.joinToString(" · ")

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = -size.width * 0.1f * profileDepthProgress
                alpha = 1f - (0.22f * profileDepthProgress)
            }
            .verticalScroll(scrollState)
            .imePadding()
            .padding(bottom = scaffoldInnerPadding.calculateBottomPadding() + 36.dp),
    ) {
        // Khung Ảnh bìa tràn lề trên (Edge-to-Edge) + Avatar tròn nổi đè mép dưới bên trái
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(coverHeight)
                        .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
                        .clickable(enabled = !isUploadingCover) {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.COVER
                        },
                ) {
                    val coverUrl = profile.coverUrl?.takeIf { it.isNotBlank() }
                    if (coverUrl != null) {
                        val coverModel = remember(profile.id, coverUrl) {
                            val data: Any = when {
                                coverUrl.startsWith("http") -> coverUrl
                                coverUrl.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = coverUrl)
                                else -> EncryptedMediaModel(mediaId = coverUrl)
                            }
                            ImageRequest.Builder(context)
                                .data(data)
                                .memoryCacheKey("profile_cover_${profile.id}_$coverUrl")
                                .diskCacheKey("profile_cover_${profile.id}_$coverUrl")
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = coverModel,
                            imageLoader = imageLoader,
                            contentDescription = "Ảnh bìa cá nhân",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Lớp phủ tối nhẹ ở cạnh trên giúp icon thanh trạng thái và nút menu dễ nhìn
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.36f),
                                            Color.Transparent,
                                        )
                                    )
                                ),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            primaryColor.copy(alpha = 0.24f),
                                            palette.heartColor.copy(alpha = 0.16f),
                                            MaterialTheme.colorScheme.surfaceContainer,
                                        )
                                    )
                                ),
                        )
                    }

                    // Nút Lịch sử Story & Menu Cài đặt ở góc trên bên phải
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    onOpenStoryArchiveSubScreen()
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = "Kho lưu trữ Story",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    showProfileMenuSheet = true
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = "Mở menu tiện ích & cài đặt",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    // Nút "Đổi ảnh bìa" nhỏ gọn nền tối bán trong suốt ở góc dưới bên phải
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isUploadingCover) {
                                haptics.onSegmentTick()
                                coverPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isUploadingCover) {
                                DoffZuckRefreshIndicator(
                                    size = 16.dp,
                                    tint = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = "Đổi ảnh bìa",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = if (isUploadingCover) "Đang tải..." else "Đổi ảnh bìa",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }

                // Vùng tên & @username nằm ngay dưới phần Avatar nổi, bên dưới mép ảnh bìa
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp + avatarSize + 14.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 4.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = effectiveDisplayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (profile.isVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                        if (stateViewModel.proSellerStatus?.sellerTier.equals("pro", ignoreCase = true)) {
                            ProSellerBadge(compact = true)
                        }
                    }
                    if (headerSubtitle.isNotBlank()) {
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Avatar tròn nổi đè lên mép dưới bên trái của khung ảnh bìa — bấm trực tiếp để mở Sửa hồ sơ
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 16.dp, top = coverHeight - avatarOverlap)
                    .size(avatarSize)
                    .clickable(enabled = !isUploadingAvatar) {
                        haptics.onSegmentTick()
                        showEditProfileSheet = true
                    },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(3.dp, backgroundColor, CircleShape),
                ) {
                    val avatarUrl = profile.avatarUrl?.takeIf { it.isNotBlank() }
                    if (avatarUrl != null) {
                        val avatarModel = remember(profile.id, avatarUrl) {
                            val data: Any = when {
                                avatarUrl.startsWith("http") -> avatarUrl
                                avatarUrl.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = avatarUrl)
                                else -> EncryptedMediaModel(mediaId = avatarUrl)
                            }
                            ImageRequest.Builder(context)
                                .data(data)
                                .memoryCacheKey("profile_avatar_${profile.id}_$avatarUrl")
                                .diskCacheKey("profile_avatar_${profile.id}_$avatarUrl")
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = avatarModel,
                            imageLoader = imageLoader,
                            contentDescription = effectiveDisplayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = avatarInitial,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, backgroundColor, CircleShape),
                ) {
                    if (isUploadingAvatar) {
                        DoffZuckRefreshIndicator(
                            size = 15.dp,
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Đổi ảnh đại diện",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }

        val allMyPosts = remember(myProfilePosts, stateViewModel.feedPosts, profile.id) {
            if (myProfilePosts.isNotEmpty()) {
                myProfilePosts
            } else {
                stateViewModel.feedPosts.filter {
                    it.isMine || (profile.id.isNotBlank() && it.authorId == profile.id)
                }
            }
        }
        val publicPosts = remember(allMyPosts) {
            allMyPosts.filterNot {
                it.visibility.equals("PRIVATE", ignoreCase = true) ||
                    it.visibility.equals("ONLY_ME", ignoreCase = true)
            }
        }
        val privatePosts = remember(allMyPosts) {
            allMyPosts.filter {
                it.visibility.equals("PRIVATE", ignoreCase = true) ||
                    it.visibility.equals("ONLY_ME", ignoreCase = true)
            }
        }

        // Vùng tiểu sử + thống kê gọn gàng theo phong cách TikTok
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val bioText = profile.bio.trim()
            if (bioText.isNotBlank()) {
                Text(
                    text = bioText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${allMyPosts.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Bài đăng",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stateViewModel.cachedFriends.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Bạn bè",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stateViewModel.likedPosts.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Đã thích",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    showEditProfileSheet = true
                },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Chỉnh sửa hồ sơ",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Thanh Tab nội dung thu gọn chỉ hiển thị Icon kiểu TikTok
        val profileTabs = remember {
            listOf(
                Icons.Rounded.GridOn to "Bài đăng / Video",
                Icons.Rounded.ShoppingBag to "Cửa hàng / Sản phẩm",
                Icons.Rounded.Lock to "Nội dung riêng tư",
                Icons.Rounded.Bookmark to "Nội dung đã lưu",
                Icons.Rounded.FavoriteBorder to "Nội dung đã thích",
            )
        }
        TabRow(
            selectedTabIndex = selectedContentTab,
            containerColor = backgroundColor,
            contentColor = MaterialTheme.colorScheme.onBackground,
            indicator = { tabPositions ->
                if (selectedContentTab in tabPositions.indices) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedContentTab]),
                        height = 2.dp,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
            divider = {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp),
        ) {
            profileTabs.forEachIndexed { index, (icon, label) ->
                val selected = selectedContentTab == index
                Tab(
                    selected = selected,
                    onClick = {
                        haptics.onSegmentTick()
                        selectedContentTab = index
                    },
                    modifier = Modifier.height(42.dp),
                    icon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.size(21.dp),
                        )
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Nội dung tương ứng theo Tab đang chọn
        when (selectedContentTab) {
            0 -> ProfilePostsAndVideosCarousels(
                posts = publicPosts,
                isLoading = isLoadingProfileTabs && publicPosts.isEmpty(),
                emptyText = "Chưa có bài đăng hoặc video công khai nào.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            1 -> {
                val marketList = stateViewModel.myMarketItems
                if (isLoadingProfileTabs && marketList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MeyinLoadingIndicator(strokeWidth = 2.dp)
                    }
                } else if (marketList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Chưa có sản phẩm nào trong cửa hàng.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        marketList.forEach { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    val thumb = item.mediaUrls.firstOrNull()
                                    if (!thumb.isNullOrBlank()) {
                                        AsyncImage(
                                            model = when {
                                                thumb.startsWith("http") -> thumb
                                                thumb.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = thumb)
                                                else -> EncryptedMediaModel(mediaId = thumb)
                                            },
                                            imageLoader = imageLoader,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                        )
                                    } else {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ShoppingBag,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item.price} đ",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> ProfilePostsAndVideosCarousels(
                posts = privatePosts,
                isLoading = isLoadingProfileTabs && privatePosts.isEmpty(),
                emptyText = "Chưa có nội dung riêng tư nào.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            3 -> ProfilePostsAndVideosCarousels(
                posts = stateViewModel.savedPosts,
                isLoading = isLoadingProfileTabs && stateViewModel.savedPosts.isEmpty(),
                emptyText = "Chưa có nội dung đã lưu.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            else -> ProfilePostsAndVideosCarousels(
                posts = stateViewModel.likedPosts,
                isLoading = isLoadingProfileTabs && stateViewModel.likedPosts.isEmpty(),
                emptyText = "Chưa có nội dung đã thích.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
        }
    }

        AnimatedVisibility(
            visible = showCoupleSubScreen,
            enter = MeyinMotion.screenEnterTransition(reducedMotion),
            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
        ) {
            BackHandler(
                enabled = showCoupleSubScreen && !stateViewModel.showAlbumOverlay,
                onBack = onCloseCoupleSubScreen,
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                if (!stateViewModel.showAlbumOverlay) {
                    LiquidTopAppBar(
                        title = { Text("Không gian Couple & Hẹn hò", fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            IconButton(onClick = {
                                haptics.onSegmentTick()
                                onCloseCoupleSubScreen()
                            }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Quay lại Hồ sơ",
                                )
                            }
                        },
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    coupleSubScreenContent(
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                        )
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showStoryArchiveSubScreen,
            enter = MeyinMotion.screenEnterTransition(reducedMotion),
            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                StoryArchiveSubScreen(
                    stateViewModel = stateViewModel,
                    engine = engine,
                    onBack = onCloseStoryArchiveSubScreen,
                    onStoryReposted = {
                        stateViewModel.hasLoadedFeedOnce = false
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = showSettingsSubScreen,
            enter = MeyinMotion.screenEnterTransition(reducedMotion),
            exit = MeyinMotion.screenPopExitTransition(reducedMotion),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                ProfileSettingsSubScreen(
                    engine = engine,
                    status = status,
                    profile = profile,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    userStorageKey = userStorageKey,
                    phoneInput = phoneInput,
                    onPhoneInputChange = { phoneInput = it },
                    emailInput = emailInput,
                    onEmailInputChange = { emailInput = it },
                    onProfileUpdated = onProfileUpdated,
                    onServerUrlUpdated = onServerUrlUpdated,
                    onLockAppNow = onLockAppNow,
                    onLoggedOut = onLoggedOut,
                    openCccdOnStart = stateViewModel.pendingOpenCccdVerification,
                    onConsumedOpenCccd = { stateViewModel.pendingOpenCccdVerification = false },
                    onBack = onCloseSettingsSubScreen,
                )
            }
        }
    }

    // Dialog: Cắt 1:1 & Xem trước Ảnh đại diện trước khi tải lên
    pendingAvatarUri?.let { selectedAvatarUri ->
        SquareImageCropAndPreviewDialog(
            uri = selectedAvatarUri,
            title = "Cắt ảnh đại diện",
            confirmButtonText = "Xác nhận & Lưu",
            previewName = effectiveDisplayName,
            previewHandle = handlePart.ifBlank { "@user" },
            isCircularMask = true,
            isUploading = isUploadingAvatar,
            onDismiss = {
                if (!isUploadingAvatar) {
                    pendingAvatarUri = null
                }
            },
            onConfirm = { cropRect ->
                scope.launch {
                    isUploadingAvatar = true
                    profileFeedback = null
                    stateViewModel.profileDiagnosticError = null
                    try {
                        val webpBytes = ImageFilterProcessor.renderAvatarWebpBytes(
                            context = context,
                            uri = selectedAvatarUri,
                            cropRect = cropRect,
                        )
                        val localMediaId = "avatar-local-${System.currentTimeMillis()}"
                        withContext(Dispatchers.IO) {
                            engine.storeEncryptedMedia(localMediaId, webpBytes)
                        }
                        val remoteAvatarUrl = withContext(Dispatchers.IO) {
                            engine.uploadAvatarBytes(webpBytes)
                        }
                        onProfileUpdated(profile.copy(avatarUrl = remoteAvatarUrl))
                        pendingAvatarUri = null
                        haptics.onPinUnlockSuccess()
                        profileFeedback = "Đã cập nhật ảnh đại diện thành công!"
                        profileFeedbackIsError = false
                    } catch (e: Exception) {
                        haptics.onPinUnlockError()
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.profileDiagnosticError = e.toDiagnosticError(
                            featureName = "Profile_Avatar",
                            endpointOrSource = "$baseUrl/api/v1/users/avatar",
                        )
                        pendingAvatarUri = null
                    } finally {
                        isUploadingAvatar = false
                    }
                }
            },
        )
    }

    // Dialog: Cắt & xem trước Ảnh bìa 16:9 trước khi nén & tải lên
    pendingCoverUri?.let { selectedUri ->
        CoverPhotoCropDialog(
            uri = selectedUri,
            isUploading = isUploadingCover,
            onDismiss = {
                if (!isUploadingCover) {
                    pendingCoverUri = null
                }
            },
            onConfirm = { cropRect ->
                scope.launch {
                    isUploadingCover = true
                    profileFeedback = null
                    stateViewModel.profileDiagnosticError = null
                    try {
                        val coverBytes = ImageFilterProcessor.renderCoverPhotoBytes(
                            context = context,
                            uri = selectedUri,
                            cropRect = cropRect,
                        )
                        val localMediaId = "cover-local-${System.currentTimeMillis()}"
                        withContext(Dispatchers.IO) {
                            engine.storeEncryptedMedia(localMediaId, coverBytes)
                        }
                        val remoteCoverUrl = withContext(Dispatchers.IO) {
                            engine.uploadCoverBytes(coverBytes)
                        }
                        onProfileUpdated(profile.copy(coverUrl = remoteCoverUrl))
                        pendingCoverUri = null
                        haptics.onPinUnlockSuccess()
                        profileFeedback = "Đã cập nhật ảnh bìa thành công!"
                        profileFeedbackIsError = false
                    } catch (e: Exception) {
                        haptics.onPinUnlockError()
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.profileDiagnosticError = e.toDiagnosticError(
                            featureName = "Profile_Cover",
                            endpointOrSource = "$baseUrl/api/v1/users/cover",
                        )
                        pendingCoverUri = null
                    } finally {
                        isUploadingCover = false
                    }
                }
            },
        )
    }

    // BottomSheet: Chuyển đổi nhanh tối đa 3 tài khoản trên thiết bị
    if (showAccountSwitcherSheet) {
        AccountSwitcherModalBottomSheet(
            engine = engine,
            profile = profile,
            imageLoader = imageLoader,
            onDismiss = { showAccountSwitcherSheet = false },
            onSwitchSessionRequested = {
                showAccountSwitcherSheet = false
                engine.logout()
                onLoggedOut()
            },
        )
    }

    // BottomSheet: Chia sẻ trang cá nhân (Mã QR & Link tài khoản)
    if (showShareProfileSheet) {
        ShareProfileBottomSheet(
            profile = profile,
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            onOpenUserProfile = onOpenUserProfile,
            onDismiss = { showShareProfileSheet = false },
        )
    }

    // BottomSheet: Liên hệ nhà phát triển & Báo cáo sự cố
    if (showBugReportSheet) {
        BugReportModalBottomSheet(
            engine = engine,
            profile = profile,
            userStorageKey = userStorageKey,
            phoneInput = phoneInput,
            emailInput = emailInput,
            onEmailSaved = { savedEmail ->
                emailInput = savedEmail
                onProfileUpdated(profile.copy(email = savedEmail))
            },
            onDismiss = { showBugReportSheet = false },
        )
    }

    if (showProSellerSheet) {
        ProSellerApplyBottomSheet(
            stateViewModel = stateViewModel,
            onDismiss = { showProSellerSheet = false },
        )
    }

    if (showAppInfoDialog) {
        AppInfoDialog(
            engine = engine,
            onDismiss = { showAppInfoDialog = false },
        )
    }

    // BottomSheet: Sửa hồ sơ khi bấm trực tiếp vào Avatar
    if (showEditProfileSheet) {
        val editSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditProfileSheet = false },
            sheetState = editSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Sửa hồ sơ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.AVATAR
                        },
                        enabled = !isUploadingAvatar,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đổi Avatar", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.COVER
                        },
                        enabled = !isUploadingCover,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đổi ảnh bìa", maxLines = 1)
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Username định danh",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "@${profile.username.ifBlank { "meyin" }}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    handleInput = profile.username
                                    handleError = null
                                    showChangeHandleDialog = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Đổi tên người dùng",
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Đổi", style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Username", "@${profile.username}"))
                                    haptics.onPinUnlockSuccess()
                                    profileFeedback = "Đã sao chép @${profile.username}"
                                    profileFeedbackIsError = false
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép username",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = displayNameInput,
                    onValueChange = { displayNameInput = it },
                    label = { Text("Tên hiển thị") },
                    placeholder = { Text("Nhập tên hiển thị...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = bioInput,
                    onValueChange = { bioInput = it },
                    label = { Text("Tiểu sử cá nhân") },
                    placeholder = { Text("Giới thiệu ngắn về bạn...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                InlineErrorDiagnosticText(
                    error = stateViewModel.profileDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                profileFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (profileFeedbackIsError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }

                Button(
                    onClick = {
                        val cleanName = displayNameInput.trim()
                        if (cleanName.isEmpty()) {
                            haptics.onPinUnlockError()
                            stateViewModel.profileDiagnosticError = diagnosticError(
                                featureName = "Profile_Update",
                                reason = "ValidationError (Empty DisplayName)",
                                endpointOrSource = "ProfileTabContent",
                                rawDetail = "Tên hiển thị không được để trống.",
                            )
                            return@Button
                        }
                        scope.launch {
                            isSavingProfile = true
                            profileFeedback = null
                            stateViewModel.profileDiagnosticError = null
                            val updateRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    engine.updateMyProfile(
                                        displayName = cleanName,
                                        bio = bioInput.trim(),
                                        nicknameForPartner = profile.nicknameForPartner,
                                        profileTheme = profile.profileTheme,
                                    )
                                }
                            }
                            updateRes.onSuccess { updatedFromServer ->
                                val nextProfile = updatedFromServer.toUiModel().copy(
                                    phoneNumber = profile.phoneNumber,
                                    email = profile.email,
                                )
                                onProfileUpdated(nextProfile)
                                haptics.onPinUnlockSuccess()
                                profileFeedback = "Đã lưu thông tin cá nhân thành công!"
                                profileFeedbackIsError = false
                                showEditProfileSheet = false
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.profileDiagnosticError = err.toDiagnosticError(
                                    featureName = "Profile_Update",
                                    endpointOrSource = "$baseUrl/api/v1/users/me",
                                )
                            }
                            isSavingProfile = false
                        }
                    },
                    enabled = !isSavingProfile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isSavingProfile) {
                        DoffZuckRefreshIndicator(size = 18.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isSavingProfile) "Đang lưu..." else "Lưu thông tin cá nhân")
                }
            }
        }
    }

    if (showChangeHandleDialog) {
        val isCooldownActive = remember(nextAvailableAtIso) {
            nextAvailableAtIso?.let { iso ->
                runCatching {
                    java.time.OffsetDateTime.parse(iso).isAfter(java.time.OffsetDateTime.now())
                }.getOrDefault(false)
            } ?: false
        }
        val nextAvailableFormatted = remember(nextAvailableAtIso) {
            formatHandleCooldownVietnamTime(nextAvailableAtIso)
        }
        val isHandleValid = handleInput.length in 3..15 &&
            handleInput != profile.username &&
            !isCooldownActive

        AlertDialog(
            onDismissRequest = { if (!isUpdatingHandle) showChangeHandleDialog = false },
            title = { Text("Đổi tên người dùng") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = handleInput,
                        onValueChange = { raw ->
                            val filtered = raw.lowercase().filter { c ->
                                c in 'a'..'z' || c in '0'..'9' || c == '_'
                            }
                            if (filtered.length <= 15) {
                                handleInput = filtered
                                handleError = null
                            }
                        },
                        label = { Text("Tên người dùng mới") },
                        prefix = { Text("@") },
                        singleLine = true,
                        enabled = !isUpdatingHandle && !isCooldownActive,
                        supportingText = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Chỉ gồm a-z, 0-9, _ (3–15 ký tự)")
                                Text("${handleInput.length}/15")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Sau khi đổi, bạn cần chờ đủ 7 ngày mới có thể đổi lại lần tiếp theo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (nextAvailableFormatted != null) {
                        Text(
                            text = "Có thể đổi lại vào: $nextAvailableFormatted (giờ Việt Nam)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    handleError?.takeIf { it.isNotBlank() }?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        val targetHandle = handleInput.trim()
                        scope.launch {
                            isUpdatingHandle = true
                            handleError = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.updateMyHandle(targetHandle) }
                            }
                            res.onSuccess { updated ->
                                onProfileUpdated(profile.copy(username = updated.handle))
                                nextAvailableAtIso = updated.nextAvailableAtIso
                                showChangeHandleDialog = false
                                profileFeedback = "Đã đổi tên người dùng thành @${updated.handle}"
                                profileFeedbackIsError = false
                                haptics.onPinUnlockSuccess()
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                val (friendlyMsg, unlockIso) = parseHandleUpdateError(err)
                                if (!unlockIso.isNullOrBlank()) {
                                    nextAvailableAtIso = unlockIso
                                }
                                handleError = friendlyMsg
                            }
                            isUpdatingHandle = false
                        }
                    },
                    enabled = isHandleValid && !isUpdatingHandle,
                ) {
                    Text(if (isUpdatingHandle) "Đang lưu..." else "Lưu")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showChangeHandleDialog = false },
                    enabled = !isUpdatingHandle,
                ) {
                    Text("Hủy")
                }
            },
        )
    }

    // BottomSheet: Menu tiện ích & cài đặt khi bấm vào icon 3 gạch góc trên phải
    if (showProfileMenuSheet) {
        val menuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val proStatus = stateViewModel.proSellerStatus
        val sellerTier = proStatus?.sellerTier ?: "personal"
        val isPro = sellerTier.equals("pro", ignoreCase = true)
        val isPendingPro = sellerTier.equals("pending_pro", ignoreCase = true)

        ModalBottomSheet(
            onDismissRequest = { showProfileMenuSheet = false },
            sheetState = menuSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            scrimColor = Color.Black.copy(alpha = 0.56f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Menu & Tiện ích",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp),
                )

                ProfileMenuSheetRow(
                    icon = Icons.Default.QrCode2,
                    title = "Chia sẻ trang cá nhân",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        showShareProfileSheet = true
                    },
                )
                ProfileMenuSheetRow(
                    icon = Icons.Rounded.Storefront,
                    title = when {
                        isPro -> "Tài khoản Bán chuyên"
                        isPendingPro -> "Đang duyệt Bán chuyên"
                        else -> "Đăng ký Bán chuyên"
                    },
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        if (!profile.isVerifiedRealUser) {
                            stateViewModel.pendingOpenCccdVerification = true
                            onOpenSettingsSubScreen()
                        } else if (!isPro && !isPendingPro) {
                            showProSellerSheet = true
                        }
                    },
                )
                ProfileMenuSheetRow(
                    icon = Icons.Default.BugReport,
                    title = "Liên hệ & Báo cáo sự cố",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        showBugReportSheet = true
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                ProfileMenuSheetRow(
                    icon = Icons.Default.Security,
                    title = "Cài đặt & Bảo mật",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        onOpenSettingsSubScreen()
                    },
                )
            }
        }
    }

    mediaActionTarget?.let { target ->
        val isAvatarTarget = target == ProfileMediaActionTarget.AVATAR
        val currentImageUrl = if (isAvatarTarget) {
            profile.avatarUrl?.takeIf { it.isNotBlank() }
        } else {
            profile.coverUrl?.takeIf { it.isNotBlank() }
        }
        ProfileMediaOptionsBottomSheet(
            target = target,
            hasImage = currentImageUrl != null,
            onViewImage = {
                mediaActionTarget = null
                if (currentImageUrl != null) {
                    fullScreenMediaViewerTarget = target
                }
            },
            onPickNewImage = {
                mediaActionTarget = null
                val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                if (isAvatarTarget) {
                    avatarPicker.launch(request)
                } else {
                    coverPicker.launch(request)
                }
            },
            onDismiss = { mediaActionTarget = null },
        )
    }

    fullScreenMediaViewerTarget?.let { target ->
        val isAvatarTarget = target == ProfileMediaActionTarget.AVATAR
        val imageUrl = if (isAvatarTarget) profile.avatarUrl else profile.coverUrl
        if (!imageUrl.isNullOrBlank()) {
            ProfileFullScreenImageViewerDialog(
                title = if (isAvatarTarget) "Ảnh đại diện" else "Ảnh bìa",
                imageUrl = imageUrl,
                imageLoader = imageLoader,
                onDismiss = { fullScreenMediaViewerTarget = null },
            )
        } else {
            fullScreenMediaViewerTarget = null
        }
    }

    detailPost?.let { selectedPost ->
        Dialog(
            onDismissRequest = { detailPostId = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { detailPostId = null }
            Surface(
                color = MaterialTheme.colorScheme.background,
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
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { detailPostId = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Đóng chi tiết bài viết",
                            )
                        }
                        Text(
                            text = "Chi tiết bài đăng",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        FeedPostCard(
                            post = selectedPost,
                            isOwnPost = isOwnFeedPost(selectedPost, profile.id, profile.username),
                            engine = engine,
                            imageLoader = imageLoader,
                            feedImageLoader = feedImageLoader,
                            heartColor = palette.heartColor,
                            motionState = rememberLiquidGlassMotionState(),
                            sharedPlayer = null,
                            isActiveVideo = false,
                            isVideoMuted = true,
                            isVideoBuffering = false,
                            isVideoFirstFrameRendered = false,
                            isVideoManuallyPaused = false,
                            videoErrorMessage = null,
                            onToggleVideoMute = {},
                            onOpenVideoFullScreen = { _ ->
                                val vList = myProfilePosts.filter { !resolvePostVideoPath(it).isNullOrBlank() }
                                    .ifEmpty { listOf(selectedPost) }
                                detailPostId = null
                                reelsViewerIds = selectedPost.id to vList.map { it.id }
                            },
                            onRetryVideo = {},
                            onToggleLike = {
                                scope.launch {
                                    stateViewModel.reactToPost(selectedPost, if (selectedPost.isLiked) null else "heart")
                                        .onSuccess { authPost ->
                                            updateMyProfilePost(authPost.id) {
                                                it.copy(
                                                    isLiked = authPost.isLiked,
                                                    likesCount = authPost.likesCount,
                                                    userReaction = authPost.userReaction,
                                                    reactionsCount = authPost.reactionsCount,
                                                )
                                            }
                                        }
                                }
                            },
                            onToggleBookmark = {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { engine.togglePostBookmark(selectedPost.id) }.onSuccess { saved ->
                                        withContext(Dispatchers.Main) {
                                            updateMyProfilePost(selectedPost.id) { it.copy(isBookmarked = saved) }
                                            stateViewModel.applyPostBookmarkState(selectedPost, saved)
                                        }
                                    }
                                }
                            },
                            onImageClick = { idx ->
                                viewerTarget = FeedImageViewerTarget(post = selectedPost, initialIndex = idx)
                            },
                            onOpenComments = { reelsCommentPostId = selectedPost.id },
                            onSharePost = { reelsSharePost = selectedPost },
                            onRequestDeletePost = {},
                            onChangeVisibility = { option ->
                                updateMyProfilePost(selectedPost.id) {
                                    it.copy(visibility = option.apiValue.uppercase())
                                }
                                stateViewModel.applyPostVisibilityState(selectedPost.id, option.apiValue)
                            },
                            onAuthorClick = { uid ->
                                detailPostId = null
                                onOpenUserProfile(uid)
                            },
                        )
                    }
                }
            }
        }
    }

    viewerTarget?.let { target ->
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnFeedPost(target.post, profile.id, profile.username),
            isDeletingPost = false,
            onDeletePost = { Result.success(Unit) },
            onDismiss = { viewerTarget = null },
        )
    }

    reelsViewerIds?.let { (startVideoId, videoIds) ->
        val liveVideos = remember(
            videoIds,
            myProfilePosts,
            stateViewModel.clipPosts,
            stateViewModel.feedPosts,
            stateViewModel.savedPosts,
            stateViewModel.likedPosts,
        ) {
            val byId = (
                stateViewModel.savedPosts +
                    stateViewModel.likedPosts +
                    stateViewModel.feedPosts +
                    stateViewModel.clipPosts +
                    myProfilePosts
                ).associateBy { it.id }
            videoIds.mapNotNull { byId[it] }
        }
        if (liveVideos.isEmpty()) {
            reelsViewerIds = null
        } else {
        Dialog(
            onDismissRequest = { reelsViewerIds = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { reelsViewerIds = null }
            VerticalVideoFeedScreen(
                videoPosts = liveVideos.toImmutableList(),
                initialPostId = startVideoId,
                initialPositionMs = 0L,
                currentUserId = profile.id,
                currentUserUsername = profile.username,
                isDeletingPost = false,
                engine = engine,
                imageLoader = imageLoader,
                onToggleLike = { postItem ->
                    scope.launch {
                        stateViewModel.reactToPost(postItem, if (postItem.isLiked) null else "heart")
                            .onSuccess { authPost ->
                                updateMyProfilePost(authPost.id) {
                                    it.copy(
                                        isLiked = authPost.isLiked,
                                        likesCount = authPost.likesCount,
                                        userReaction = authPost.userReaction,
                                        reactionsCount = authPost.reactionsCount,
                                    )
                                }
                            }
                    }
                },
                onSelectReaction = { postItem, rx ->
                    scope.launch {
                        stateViewModel.reactToPost(postItem, rx.key).onSuccess { authPost ->
                            updateMyProfilePost(authPost.id) {
                                it.copy(
                                    isLiked = authPost.isLiked,
                                    likesCount = authPost.likesCount,
                                    userReaction = authPost.userReaction,
                                    reactionsCount = authPost.reactionsCount,
                                )
                            }
                        }
                    }
                },
                onToggleBookmark = { postItem ->
                    scope.launch(Dispatchers.IO) {
                        runCatching { engine.togglePostBookmark(postItem.id) }.onSuccess { saved ->
                            withContext(Dispatchers.Main) {
                                updateMyProfilePost(postItem.id) { it.copy(isBookmarked = saved) }
                                stateViewModel.applyPostBookmarkState(postItem, saved)
                            }
                        }
                    }
                },
                onOpenComments = { postItem -> reelsCommentPostId = postItem.id },
                onSharePost = { postItem -> reelsSharePost = postItem },
                onAuthorClick = { uid ->
                    reelsViewerIds = null
                    onOpenUserProfile(uid)
                },
                onDeletePost = { postItem ->
                    stateViewModel.deleteFeedPost(postItem, featureName = "Profile_Delete").onSuccess {
                        myProfilePosts = myProfilePosts.filterNot { it.id == postItem.id }
                    }
                },
                onDismiss = { _, _ -> reelsViewerIds = null },
            )
        }
        }
    }

    reelsCommentPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            friends = stateViewModel.cachedFriends,
            onDismiss = { reelsCommentPostId = null },
            onAuthorClick = { uid ->
                reelsCommentPostId = null
                reelsViewerIds = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                updateMyProfilePost(activePost.id) { it.copy(commentsCount = it.commentsCount + 1) }
                stateViewModel.incrementPostCommentCount(activePost.id)
            },
            onCommentsCountSynced = { syncedCount ->
                updateMyProfilePost(activePost.id) { it.copy(commentsCount = syncedCount) }
                stateViewModel.setPostCommentCount(activePost.id, syncedCount)
            },
            onFetchComments = {
                stateViewModel.fetchCommentsDetailed(activePost.id)
                    .getOrNull()?.toImmutableList()
                    ?: engine.fetchPostComments(activePost.id).map { it.toUiModel() }.toImmutableList()
            },
            onCreateCommentWithParent = { content, parentId ->
                stateViewModel.createCommentDetailed(activePost.id, content, parentId)
                    .getOrNull()
                    ?: engine.createPostComment(activePost.id, content).toUiModel()
            },
            onReactComment = { comment, rxKey ->
                stateViewModel.reactToComment(comment, rxKey).getOrNull() ?: comment
            },
        )
    }

    reelsSharePost?.let { targetPost ->
        val shareActionItems = rememberPostShareActionItems(
            post = targetPost,
            engine = engine,
            onDismiss = { reelsSharePost = null },
            onReportClick = { reelsReportingPost = targetPost },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = buildPostShareSummaryLine(targetPost),
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            actionItems = shareActionItems,
            onSendToFriend = { friend ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = buildPostShareMessagePayload(targetPost, engine)
                        engine.sendDirectMessage(
                            peerId = friend.userId,
                            messageType = "TEXT",
                            content = payload,
                            imageUrls = emptyList(),
                            videoUrl = null,
                            videoThumbnailMediaId = null,
                            replyToId = null,
                            replyPreview = null,
                        )
                        Unit
                    }
                }
            },
            onDismiss = { reelsSharePost = null },
        )
    }

    reelsReportingPost?.let { targetPost ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = targetPost.authorId,
            reportedDisplayName = targetPost.authorDisplayName.ifBlank { targetPost.authorUsername },
            targetType = if (!resolvePostVideoPath(targetPost).isNullOrBlank()) "public_video" else "public_post",
            onDismiss = { reelsReportingPost = null },
            onSubmitted = { msg ->
                reelsReportingPost = null
                reelsReportSuccessNotice = msg
            },
        )
    }

    reelsReportSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reelsReportSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reelsReportSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }
}

