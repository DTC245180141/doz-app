package com.soullink.android.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.soullink.android.location.LocationPermissionDialog
import com.soullink.android.location.LocationSyncOutcome
import com.soullink.android.location.LocationTracker
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.SoulLinkHaptics
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.model.FriendLocationUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.MyLocationUiModel
import com.soullink.android.ui.model.PendingFriendRequestUiModel
import com.soullink.android.ui.model.UserSearchUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.CompactScaledFontScope
import com.soullink.android.ui.theme.CouplePalette
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.glass.LiquidBottomSheet
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLifecycleAwareLoopFloat
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.AreaFilterKind
import uniffi.soullink_core.FriendGeoInput
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.bearingToVietnameseCardinalShared
import uniffi.soullink_core.buildAreaFilterChipsShared
import uniffi.soullink_core.calculateBearingDegreesShared
import uniffi.soullink_core.computeRadarBlipsShared
import uniffi.soullink_core.formatDistanceLabelShared
import uniffi.soullink_core.formatRelativeTimeViShared
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
private data class RadarBlipUiModel(
    val friend: FriendLocationUiModel,
    val bearingDeg: Float,
    val normalizedRadius: Float,
)

/**
 * 120Hz Friends Discovery, Area Filter, Pending Requests & Privacy-First Location Screen.
 *
 * Performance & architecture guarantees:
 * - Zero network/GPS/SQLite work on the main thread (all Rust UniFFI & Geocoder calls run on `Dispatchers.IO`).
 * - Radar sweep animation reads `State<Float>` exclusively inside `Modifier.drawWithCache` (0 recompositions/frame).
 * - All list models are `@Immutable` with `ImmutableList` and explicit `LazyColumn` keys & contentTypes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsAreaScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    scaffoldInnerPadding: PaddingValues,
    pendingProfileLink: String? = null,
    onConsumePendingProfileLink: () -> Unit = {},
    onQuickMessage: (FriendLocationUiModel) -> Unit,
    onOpenCommunityGroup: (GroupSummaryUiModel) -> Unit = {},
    onOpenUserProfile: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val scope = rememberCoroutineScope()

    var hasLocationPermission by remember {
        mutableStateOf(LocationTracker.hasAnyLocationPermission(context))
    }
    // Giữ danh sách bạn bè, lời mời & vị trí trong ViewModel để không tải lại khi quay về từ nền
    val myLocation = stateViewModel.myLocationState
    val friends = stateViewModel.friendsAreaList
    val incomingRequests = stateViewModel.incomingFriendRequests

    var isSyncingLocation by remember { mutableStateOf(false) }
    var isLoadingData by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var selectedFilterId by rememberSaveable { mutableStateOf("all") }
    var showRadar by rememberSaveable { mutableStateOf(true) }
    val isLocationHeaderEnabled = remember { false }
    val isRadarEnabled = remember { false }
    var inspectingFriend by remember { mutableStateOf<FriendLocationUiModel?>(null) }
    var processingRequestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sendingRequestUserIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showQrOrLinkDialog by rememberSaveable { mutableStateOf(false) }
    var directLookupUser by remember { mutableStateOf<UserSearchUiModel?>(null) }
    var isResolvingDirectLink by remember { mutableStateOf(false) }

    val friendsListState = rememberLazyListState(
        initialFirstVisibleItemIndex = stateViewModel.friendsScrollIndex,
        initialFirstVisibleItemScrollOffset = stateViewModel.friendsScrollOffset,
    )
    LaunchedEffect(friendsListState) {
        snapshotFlow {
            friendsListState.firstVisibleItemIndex to friendsListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (idx, offset) ->
                stateViewModel.updateFriendsScroll(idx, offset)
            }
    }

    suspend fun refreshFriendsAndRequests() {
        isLoadingData = true
        try {
            val friendsRes = withContext(Dispatchers.IO) {
                runCatching { engine.getFriendsByArea(null).map { it.toUiModel() }.toImmutableList() }
            }
            friendsRes.onSuccess { loadedFriends ->
                stateViewModel.friendsAreaList = loadedFriends
                if (stateViewModel.friendsDiagnosticError?.featureName == "Friends_Area") {
                    stateViewModel.friendsDiagnosticError = null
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
            val requestsRes = withContext(Dispatchers.IO) {
                runCatching {
                    engine.getFriendRequests().incoming.map { it.toUiModel() }.toImmutableList()
                }
            }
            requestsRes.onSuccess { loadedRequests ->
                stateViewModel.incomingFriendRequests = loadedRequests
                if (stateViewModel.friendsDiagnosticError?.featureName == "Friends_Requests") {
                    stateViewModel.friendsDiagnosticError = null
                }
            }.onFailure { err ->
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                    featureName = "Friends_Requests",
                    endpointOrSource = "$baseUrl/api/v1/friends/requests",
                )
            }
        } finally {
            isLoadingData = false
        }
    }

    suspend fun performGpsSync(sharingEnabled: Boolean) {
        isSyncingLocation = true
        statusBanner = null
        when (val outcome = LocationTracker.syncCurrentLocation(context, engine, sharingEnabled)) {
            is LocationSyncOutcome.Success -> {
                stateViewModel.myLocationState = outcome.location.toUiModel()
                if (stateViewModel.friendsDiagnosticError?.featureName == "Location_GPS") {
                    stateViewModel.friendsDiagnosticError = null
                }
                refreshFriendsAndRequests()
            }
            LocationSyncOutcome.PermissionDenied -> {
                hasLocationPermission = false
                stateViewModel.friendsDiagnosticError = diagnosticError(
                    featureName = "Location_GPS",
                    reason = "SecurityException (Missing ACCESS_FINE_LOCATION)",
                    endpointOrSource = "LocationTracker.syncCurrentLocation",
                    rawDetail = "Cần cấp quyền vị trí để xác định khu vực và khoảng cách bạn bè.",
                )
            }
            LocationSyncOutcome.LocationUnavailable -> {
                stateViewModel.friendsDiagnosticError = diagnosticError(
                    featureName = "Location_GPS",
                    reason = "LocationUnavailable",
                    endpointOrSource = "FusedLocationProviderClient",
                    rawDetail = "Chưa lấy được tín hiệu GPS. Vui lòng bật Dịch vụ Vị trí trên máy.",
                )
            }
            is LocationSyncOutcome.Error -> {
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                stateViewModel.friendsDiagnosticError = diagnosticError(
                    featureName = "Location_GPS",
                    reason = "LocationSyncError",
                    endpointOrSource = "$baseUrl/api/v1/friends/location",
                    rawDetail = outcome.message,
                )
            }
        }
        isSyncingLocation = false
    }

    var showLocationPermissionDialog by remember { mutableStateOf(false) }
    var isLocationPermanentlyDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it }
        hasLocationPermission = granted
        if (granted) {
            haptics.onPinUnlockSuccess()
            showLocationPermissionDialog = false
            scope.launch {
                performGpsSync(sharingEnabled = true)
            }
        } else {
            haptics.onPinUnlockError()
            if (LocationTracker.isLocationPermissionPermanentlyDenied(context)) {
                isLocationPermanentlyDenied = true
                showLocationPermissionDialog = true
            }
            stateViewModel.friendsDiagnosticError = diagnosticError(
                featureName = "Location_GPS",
                reason = "PermissionDenied (ACCESS_FINE_LOCATION)",
                endpointOrSource = "Manifest.permission.ACCESS_FINE_LOCATION",
                rawDetail = "Bạn đã từ chối quyền vị trí. Bật quyền trong Cài đặt để dùng định vị khoảng cách.",
            )
        }
    }

    fun requestFriendsLocationPermission() {
        isLocationPermanentlyDenied = LocationTracker.isLocationPermissionPermanentlyDenied(context)
        showLocationPermissionDialog = true
    }

    LocationPermissionDialog(
        visible = showLocationPermissionDialog,
        isPermanentlyDenied = isLocationPermanentlyDenied,
        onConfirm = {
            haptics.onSegmentTick()
            showLocationPermissionDialog = false
            if (isLocationPermanentlyDenied) {
                LocationTracker.openAppLocationSettings(context)
            } else {
                LocationTracker.markPermissionRequested(context)
                permissionLauncher.launch(LocationTracker.REQUIRED_PERMISSIONS)
            }
        },
        onDismiss = { showLocationPermissionDialog = false },
    )

    // Tải lần đầu; khi chuyển tab hoặc quay lại từ màn hình chính sẽ giữ nguyên cache ViewModel
    LaunchedEffect(engine) {
        if (!stateViewModel.hasLoadedFriendsOnce) {
            refreshFriendsAndRequests()
            stateViewModel.hasLoadedFriendsOnce = true
            if (LocationTracker.hasAnyLocationPermission(context)) {
                performGpsSync(sharingEnabled = true)
            }
        }
    }

    LaunchedEffect(pendingProfileLink) {
        val link = pendingProfileLink?.trim()
        if (!link.isNullOrEmpty()) {
            onConsumePendingProfileLink()
            isResolvingDirectLink = true
            val res = withContext(Dispatchers.IO) {
                runCatching { engine.fetchProfileByLinkOrQr(link).toUiModel() }
            }
            isResolvingDirectLink = false
            res.onSuccess { found ->
                directLookupUser = found
                if (stateViewModel.friendsDiagnosticError?.featureName == "Friends_ResolveLink") {
                    stateViewModel.friendsDiagnosticError = null
                }
            }.onFailure { err ->
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                    featureName = "Friends_ResolveLink",
                    endpointOrSource = "$baseUrl/api/v1/users/lookup",
                )
            }
        }
    }

    // Build dynamic filter chips ("Tất cả", "Gần tôi < 5km", plus Province/City/District groups) via Rust Core
    val filterChips by remember(friends, myLocation.cityDistrict) {
        derivedStateOf {
            val geoInputs = friends.map {
                FriendGeoInput(
                    userId = it.userId,
                    cityDistrict = it.cityDistrict,
                    latitude = it.latitude,
                    longitude = it.longitude,
                    distanceKm = it.distanceKm,
                )
            }
            buildAreaFilterChipsShared(geoInputs, myLocation.cityDistrict).toImmutableList()
        }
    }

    val activeFilter by remember(filterChips, selectedFilterId) {
        derivedStateOf {
            filterChips.firstOrNull { it.id == selectedFilterId } ?: filterChips.first()
        }
    }

    val filteredFriends by remember(friends, activeFilter) {
        derivedStateOf {
            when (activeFilter.kind) {
                AreaFilterKind.ALL -> friends
                AreaFilterKind.NEARBY5KM -> friends.filter {
                    it.distanceKm != null && it.distanceKm <= 5.0
                }.toImmutableList()
                AreaFilterKind.AREA -> {
                    val kw = activeFilter.areaKeyword?.lowercase().orEmpty()
                    if (kw.isBlank()) friends
                    else friends.filter {
                        it.cityDistrict.lowercase().contains(kw)
                    }.toImmutableList()
                }
            }
        }
    }

    val radarBlips by remember(filteredFriends, myLocation) {
        derivedStateOf {
            if (filteredFriends.isEmpty()) {
                persistentListOf()
            } else {
                val byId = filteredFriends.associateBy { it.userId }
                val geoInputs = filteredFriends.map {
                    FriendGeoInput(
                        userId = it.userId,
                        cityDistrict = it.cityDistrict,
                        latitude = it.latitude,
                        longitude = it.longitude,
                        distanceKm = it.distanceKm,
                    )
                }
                computeRadarBlipsShared(geoInputs, myLocation.latitude, myLocation.longitude)
                    .mapNotNull { blip ->
                        byId[blip.userId]?.let { friend ->
                            RadarBlipUiModel(
                                friend = friend,
                                bearingDeg = blip.bearingDeg,
                                normalizedRadius = blip.normalizedRadius,
                            )
                        }
                    }
                    .toImmutableList()
            }
        }
    }

    val dimens = LocalAppDimens.current
    val listContentPadding = PaddingValues(
        start = dimens.screenHorizontalPadding,
        end = dimens.screenHorizontalPadding,
        top = 12.dp,
        bottom = scaffoldInnerPadding.calculateBottomPadding() + 32.dp,
    )
    val scrollMotionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(scrollMotionState, scope)

    LazyColumn(
        state = friendsListState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .liquidGlassScrollMotion(scrollConnection),
        contentPadding = listContentPadding,
        verticalArrangement = Arrangement.spacedBy(dimens.sectionSpacing),
    ) {
        // 1. Unified Search Bar (Mọi người & Nhóm Cộng đồng) + QR / Link Scanner (Top-most element)
        item(key = "search-bar", contentType = "search") {
            UnifiedSearchBarCard(
                engine = engine,
                imageLoader = imageLoader,
                motionState = scrollMotionState,
                onOpenCommunityGroup = onOpenCommunityGroup,
                onOpenUserProfile = onOpenUserProfile,
                onOpenQrOrLinkScanner = {
                    haptics.onSegmentTick()
                    showQrOrLinkDialog = true
                },
                onStatusFeedback = { msg -> statusBanner = msg },
            )
        }

        // Optional GPS Header Card (preserved & gated off while radar/location header is hidden)
        if (isLocationHeaderEnabled) {
            item(key = "location-area-header", contentType = "header") {
                LocationAreaHeaderCard(
                    myLocation = myLocation,
                    hasPermission = hasLocationPermission,
                    isSyncing = isSyncingLocation,
                    haptics = haptics,
                    palette = palette,
                    motionState = scrollMotionState,
                    onRequestPermission = {
                        haptics.onSegmentTick()
                        requestFriendsLocationPermission()
                    },
                    onRefreshGps = {
                        haptics.onSegmentTick()
                        if (!hasLocationPermission) {
                            requestFriendsLocationPermission()
                        } else {
                            scope.launch { performGpsSync(sharingEnabled = true) }
                        }
                    },
                )
            }
        }

        if (stateViewModel.friendsDiagnosticError != null) {
            item(key = "friends_diagnostic_error", contentType = "diagnostic_error") {
                InlineErrorDiagnosticText(
                    error = stateViewModel.friendsDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Optional status / error feedback banner
        if (statusBanner != null) {
            item(key = "status-banner", contentType = "banner") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = statusBanner!!,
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

        // 3. Pending Friend Requests Notification Card (Accept / Reject with Haptics)
        if (incomingRequests.isNotEmpty()) {
            item(key = "pending-requests", contentType = "requests") {
                PendingFriendRequestsCard(
                    requests = incomingRequests,
                    processingIds = processingRequestIds,
                    haptics = haptics,
                    palette = palette,
                    imageLoader = imageLoader,
                    motionState = scrollMotionState,
                    onAccept = { req ->
                        haptics.onPinUnlockSuccess()
                        scope.launch {
                            processingRequestIds = processingRequestIds + req.id
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.acceptFriendRequest(req.id) }
                            }
                            res.onSuccess { accepted ->
                                stateViewModel.incomingFriendRequests = stateViewModel.incomingFriendRequests
                                    .filterNot { it.id == req.id }
                                    .toImmutableList()
                                statusBanner = if (accepted.couplePaired) {
                                    "Đã ghép đôi thành công cùng ${req.displayName}!"
                                } else {
                                    "Đã trở thành bạn bè với ${req.displayName}"
                                }
                                if (stateViewModel.friendsDiagnosticError?.featureName == "Friends_Accept") {
                                    stateViewModel.friendsDiagnosticError = null
                                }
                                refreshFriendsAndRequests()
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                                    featureName = "Friends_Accept",
                                    endpointOrSource = "$baseUrl/api/v1/friends/requests/${req.id}/accept",
                                )
                            }
                            processingRequestIds = processingRequestIds - req.id
                        }
                    },
                    onReject = { req ->
                        haptics.onPinUnlockError()
                        scope.launch {
                            processingRequestIds = processingRequestIds + req.id
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.rejectFriendRequest(req.id) }
                            }
                            res.onSuccess {
                                stateViewModel.incomingFriendRequests = stateViewModel.incomingFriendRequests
                                    .filterNot { it.id == req.id }
                                    .toImmutableList()
                                statusBanner = "Đã từ chối lời mời của ${req.displayName}"
                            }.onFailure { err ->
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                                    featureName = "Friends_Reject",
                                    endpointOrSource = "$baseUrl/api/v1/friends/requests/${req.id}/reject",
                                )
                            }
                            processingRequestIds = processingRequestIds - req.id
                        }
                    },
                )
            }
        }

        // 4. Area & Distance Filter Chips
        item(key = "area-filter-chips", contentType = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Bạn bè theo khu vực (${filteredFriends.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isRadarEnabled) {
                            TextButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    showRadar = !showRadar
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (showRadar) "Ẩn Radar" else "Hiện Radar")
                            }
                        }
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                scope.launch { refreshFriendsAndRequests() }
                            },
                        ) {
                            if (isLoadingData) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Làm mới danh sách",
                                )
                            }
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = filterChips,
                        key = { it.id },
                    ) { chip ->
                        FilterChip(
                            selected = chip.id == activeFilter.id,
                            onClick = {
                                haptics.onSegmentTick()
                                selectedFilterId = chip.id
                            },
                            label = {
                                val text = if (chip.count > 0) "${chip.label} (${chip.count})" else chip.label
                                Text(text)
                            },
                        )
                    }
                }
            }
        }

        // 5. 120Hz Interactive Visual Radar Card (preserved & gated off by isRadarEnabled)
        if (isRadarEnabled && showRadar) {
            item(key = "visual-radar", contentType = "radar") {
                FriendsRadarCard(
                    myLocation = myLocation,
                    blips = radarBlips,
                    palette = palette,
                    motionState = scrollMotionState,
                    onInspectFirstOrNearest = {
                        filteredFriends.firstOrNull()?.let { nearest ->
                            haptics.onSegmentTick()
                            inspectingFriend = nearest
                        }
                    },
                )
            }
        }

        // 6. Friends List (or clean Empty State)
        if (filteredFriends.isEmpty()) {
            item(key = "friends-empty", contentType = "empty") {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    motionState = scrollMotionState,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = if (friends.isEmpty()) {
                                "Chưa có bạn bè nào trong danh sách"
                            } else {
                                "Không có bạn bè trong bộ lọc \"${activeFilter.label}\""
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Hãy tìm kiếm theo @handle (vd: @doanhabc1) hoặc tên hiển thị ở trên để kết bạn.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(
                items = filteredFriends,
                key = { it.userId },
                contentType = { "friend_location_card" },
            ) { friend ->
                FriendLocationCard(
                    friend = friend,
                    palette = palette,
                    haptics = haptics,
                    imageLoader = imageLoader,
                    motionState = scrollMotionState,
                    onQuickMessage = { onQuickMessage(friend) },
                    onOpenProfile = { onOpenUserProfile(friend.userId) },
                    onViewDirection = {
                        haptics.onSegmentTick()
                        inspectingFriend = friend
                    },
                )
            }
        }
    }

    // In-app Direction & Compass Liquid Glass Bottom Sheet
    inspectingFriend?.let { target ->
        LiquidBottomSheet(
            onDismissRequest = { inspectingFriend = null },
        ) {
            FriendDirectionSheetContent(
                friend = target,
                myLocation = myLocation,
                haptics = haptics,
                onOpenMaps = {
                    haptics.onSegmentTick()
                    LocationTracker.openDirectionInMaps(
                        context = context,
                        latitude = target.latitude,
                        longitude = target.longitude,
                        label = target.displayName,
                    )
                },
                onQuickMessage = {
                    haptics.onSegmentTick()
                    inspectingFriend = null
                    onQuickMessage(target)
                },
            )
        }
    }

    if (showQrOrLinkDialog) {
        ScanProfileQrOrLinkDialog(
            engine = engine,
            onDismiss = { showQrOrLinkDialog = false },
            onUserResolved = { resolved ->
                showQrOrLinkDialog = false
                directLookupUser = resolved
            },
        )
    }

    directLookupUser?.let { targetUser ->
        val isSending = targetUser.id in sendingRequestUserIds
        DirectUserProfileDialog(
            user = targetUser,
            isSending = isSending,
            palette = palette,
            imageLoader = imageLoader,
            onDismiss = { directLookupUser = null },
            onSendRequest = { relationType ->
                haptics.onHeartReaction(liked = true)
                scope.launch {
                    sendingRequestUserIds = sendingRequestUserIds + targetUser.id
                    val res = withContext(Dispatchers.IO) {
                        runCatching { engine.sendFriendRequest(targetUser.id, relationType) }
                    }
                    res.onSuccess {
                        haptics.onPinUnlockSuccess()
                        directLookupUser = targetUser.copy(
                            relationStatus = "pending_sent",
                            relationType = relationType,
                        )
                        statusBanner = "Đã gửi lời mời tới @${targetUser.username}"
                    }.onFailure { err ->
                        haptics.onPinUnlockError()
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.friendsDiagnosticError = err.toDiagnosticError(
                            featureName = "Friends_SendRequest",
                            endpointOrSource = "$baseUrl/api/v1/friends/request",
                        )
                    }
                    sendingRequestUserIds = sendingRequestUserIds - targetUser.id
                }
            },
        )
    }

    if (isResolvingDirectLink) {
        Dialog(onDismissRequest = {}) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Đang mở trang cá nhân...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun LocationAreaHeaderCard(
    myLocation: MyLocationUiModel,
    hasPermission: Boolean,
    isSyncing: Boolean,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    motionState: LiquidGlassMotionState,
    onRequestPermission: () -> Unit,
    onRefreshGps: () -> Unit,
) {
    val areaLabel = when {
        myLocation.cityDistrict.isNotBlank() -> myLocation.cityDistrict
        hasPermission -> "Đang xác định khu vực GPS..."
        else -> "Chưa cấp quyền vị trí"
    }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        tintColor = if (hasPermission) {
            palette.onlineBadgeColor.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        },
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (hasPermission) {
                                palette.onlineBadgeColor.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = if (hasPermission) palette.onlineBadgeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasPermission) "Định vị khu vực & Khoảng cách" else "Chưa bật quyền vị trí",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = areaLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onRefreshGps,
                    enabled = !isSyncing,
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = "Cập nhật vị trí GPS hiện tại",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (!hasPermission) {
                OutlinedButton(
                    onClick = {
                        haptics.onSegmentTick()
                        onRequestPermission()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cấp quyền GPS (Fine / Coarse Location)")
                }
            }
        }
    }
}

@Composable
private fun PendingFriendRequestsCard(
    requests: ImmutableList<PendingFriendRequestUiModel>,
    processingIds: Set<String>,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    onAccept: (PendingFriendRequestUiModel) -> Unit,
    onReject: (PendingFriendRequestUiModel) -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
        motionState = motionState,
        pressScaleEnabled = false,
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
                    imageVector = Icons.Default.PersonAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Lời mời kết bạn đang chờ (${requests.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            requests.forEach { req ->
                val busy = req.id in processingIds
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FriendAvatarBadge(
                                displayName = req.displayName,
                                avatarUrl = req.avatarUrl,
                                isOnline = req.isOnline,
                                onlineColor = palette.onlineBadgeColor,
                                imageLoader = imageLoader,
                                sizeDp = 44,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = req.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (req.isVerifiedRealUser) {
                                        VerifiedRealUserBadge(compact = true)
                                    }
                                    if (req.relationType.equals("couple", ignoreCase = true)) {
                                        Surface(
                                            color = palette.heartColor.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "Ghép đôi",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.heartColor,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "@${req.username} · ${formatRelativeTimeViShared(req.createdAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    haptics.onPinUnlockSuccess()
                                    onAccept(req)
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Chấp nhận")
                            }
                            OutlinedButton(
                                onClick = {
                                    haptics.onPinUnlockError()
                                    onReject(req)
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.secondary,
                                ),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Từ chối")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 120Hz Draw-phase Radar plotting nearby friends by real bearing and distance.
 * Sweep angle State<Float> is read strictly inside `drawWithCache` to guarantee 0 recompositions/frame.
 */
@Composable
private fun FriendsRadarCard(
    myLocation: MyLocationUiModel,
    blips: ImmutableList<RadarBlipUiModel>,
    palette: CouplePalette,
    motionState: LiquidGlassMotionState,
    onInspectFirstOrNearest: () -> Unit,
) {
    // Vòng quét Radar tự động dừng khi app xuống nền (ON_STOP) và chạy tiếp mượt mà khi ON_START
    val sweepAngle: State<Float> = rememberLifecycleAwareLoopFloat(
        initialValue = 0f,
        targetValue = 360f,
        durationMillis = 3600,
        easing = LinearEasing,
        repeatMode = RepeatMode.Restart,
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val ringColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val friendDotColor = palette.onlineBadgeColor
    val coupleDotColor = palette.heartColor

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        tintColor = primaryColor.copy(alpha = 0.13f),
        enableGyroTilt = true,
        motionState = motionState,
        onClick = if (blips.isNotEmpty()) onInspectFirstOrNearest else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(118.dp)
                    .drawWithCache {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = size.minDimension / 2f - 4.dp.toPx()
                        val ringStroke = Stroke(width = 1.2.dp.toPx())
                        val sweepBrush = Brush.radialGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.22f),
                                primaryColor.copy(alpha = 0.03f),
                            ),
                            center = center,
                            radius = maxRadius,
                        )
                        onDrawBehind {
                            drawCircle(brush = sweepBrush, radius = maxRadius, center = center)
                            drawCircle(color = ringColor, radius = maxRadius, center = center, style = ringStroke)
                            drawCircle(color = ringColor, radius = maxRadius * 0.66f, center = center, style = ringStroke)
                            drawCircle(color = ringColor, radius = maxRadius * 0.33f, center = center, style = ringStroke)

                            if (myLocation.isSharingEnabled) {
                                val rad = Math.toRadians(sweepAngle.value.toDouble() - 90.0)
                                val edge = Offset(
                                    x = center.x + (cos(rad) * maxRadius).toFloat(),
                                    y = center.y + (sin(rad) * maxRadius).toFloat(),
                                )
                                drawLine(
                                    color = primaryColor.copy(alpha = 0.72f),
                                    start = center,
                                    end = edge,
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }

                            // Center user beacon
                            drawCircle(
                                color = primaryColor,
                                radius = 5.dp.toPx(),
                                center = center,
                            )

                            // Friend position blips
                            blips.forEach { blip ->
                                val angleRad = Math.toRadians(blip.bearingDeg.toDouble() - 90.0)
                                val r = maxRadius * blip.normalizedRadius
                                val pt = Offset(
                                    x = center.x + (cos(angleRad) * r).toFloat(),
                                    y = center.y + (sin(angleRad) * r).toFloat(),
                                )
                                val dotColor = if (blip.friend.relationType == "couple") {
                                    coupleDotColor
                                } else {
                                    friendDotColor
                                }
                                drawCircle(
                                    color = dotColor.copy(alpha = 0.28f),
                                    radius = 8.dp.toPx(),
                                    center = pt,
                                )
                                drawCircle(
                                    color = dotColor,
                                    radius = 4.dp.toPx(),
                                    center = pt,
                                )
                            }
                        }
                    },
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Radar Khu Vực Trực Quan",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (blips.isEmpty()) {
                        "Chưa có bạn bè đang chia sẻ vị trí trong phạm vi lọc."
                    } else {
                        val nearest = blips.first().friend
                        "Gần nhất: ${nearest.displayName} (${formatDistanceLabelShared(nearest.distanceKm)})"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (blips.isNotEmpty()) {
                    Text(
                        text = "Chạm vào Radar hoặc nút Hướng để xem la bàn chi tiết",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendLocationCard(
    friend: FriendLocationUiModel,
    palette: CouplePalette,
    haptics: SoulLinkHaptics,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    onQuickMessage: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onViewDirection: () -> Unit,
) {
    val isCouple = friend.relationType.equals("couple", ignoreCase = true)
    val distanceLabel = remember(friend.distanceKm, friend.isSharingEnabled) {
        if (!friend.isSharingEnabled) {
            "Đang ẩn vị trí"
        } else {
            formatDistanceLabelShared(friend.distanceKm)
        }
    }
    val updatedLabel = remember(friend.updatedAt) {
        formatRelativeTimeViShared(friend.updatedAt)
    }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        tintColor = if (isCouple) {
            palette.heartColor.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        },
        motionState = motionState,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        haptics.onSegmentTick()
                        onOpenProfile()
                    },
            ) {
                FriendAvatarBadge(
                    displayName = friend.displayName,
                    avatarUrl = friend.avatarUrl,
                    isOnline = friend.isOnline,
                    onlineColor = palette.onlineBadgeColor,
                    imageLoader = imageLoader,
                    sizeDp = 46,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = friend.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable {
                                haptics.onSegmentTick()
                                onOpenProfile()
                            },
                    )
                    if (friend.isVerifiedRealUser) {
                        VerifiedRealUserBadge(compact = true)
                    }
                    if (isCouple) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = "Người thương",
                            tint = palette.heartColor,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = distanceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "${friend.cityDistrict.ifBlank { "Chưa xác định" }} · $updatedLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            CompactScaledFontScope {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = {
                            haptics.onSegmentTick()
                            onQuickMessage()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Nhắn",
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 12.sp,
                        )
                    }

                    OutlinedButton(
                        onClick = onViewDirection,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Xem",
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendAvatarBadge(
    displayName: String,
    avatarUrl: String?,
    isOnline: Boolean,
    onlineColor: Color,
    imageLoader: ImageLoader,
    sizeDp: Int,
) {
    Box(modifier = Modifier.size(sizeDp.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            if (!avatarUrl.isNullOrBlank()) {
                val model = if (avatarUrl.startsWith("/")) {
                    ProtectedRemoteImageModel(path = avatarUrl)
                } else {
                    avatarUrl
                }
                AsyncImage(
                    model = model,
                    imageLoader = imageLoader,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = displayName.trim().take(1).uppercase().ifBlank { "?" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(13.dp)
                .clip(CircleShape)
                .background(if (isOnline) onlineColor else MaterialTheme.colorScheme.outline)
                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
}

@Composable
private fun FriendDirectionSheetContent(
    friend: FriendLocationUiModel,
    myLocation: MyLocationUiModel,
    haptics: SoulLinkHaptics,
    onOpenMaps: () -> Unit,
    onQuickMessage: () -> Unit,
) {
    val bearingDeg = remember(myLocation.latitude, myLocation.longitude, friend.latitude, friend.longitude) {
        if (myLocation.latitude == 0.0 && myLocation.longitude == 0.0) {
            0f
        } else {
            calculateBearingDegreesShared(
                fromLat = myLocation.latitude,
                fromLng = myLocation.longitude,
                toLat = friend.latitude,
                toLng = friend.longitude,
            )
        }
    }
    val cardinal = remember(bearingDeg) {
        bearingToVietnameseCardinalShared(bearingDeg)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Hướng tới ${friend.displayName}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "${friend.cityDistrict} · ${formatDistanceLabelShared(friend.distanceKm)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(108.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
        ) {
            Icon(
                imageVector = Icons.Default.Navigation,
                contentDescription = "Hướng $cardinal",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer {
                        rotationZ = bearingDeg
                    },
            )
        }

        Text(
            text = "Hướng $cardinal (${bearingDeg.roundToInt()}°) · Cập nhật ${formatRelativeTimeViShared(friend.updatedAt)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    onQuickMessage()
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Nhắn tin")
            }

            Button(
                onClick = onOpenMaps,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Default.Explore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Mở bản đồ")
            }
        }
    }
}

private enum class QrOrLinkLookupMode {
    QR_SCAN,
    LINK_INPUT,
}

@Composable
private fun ScanProfileQrOrLinkDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onUserResolved: (UserSearchUiModel) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(QrOrLinkLookupMode.QR_SCAN) }
    var linkInput by remember { mutableStateOf("") }
    var isResolving by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var scanAttemptCounter by remember { mutableIntStateOf(0) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedCameraOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted || (
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            )
    }

    LaunchedEffect(mode, hasCameraPermission) {
        if (mode == QrOrLinkLookupMode.QR_SCAN && !hasCameraPermission && !hasRequestedCameraOnce) {
            hasRequestedCameraOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun resolveLinkOrQr(rawValue: String, onResetQrLock: () -> Unit = {}) {
        val cleaned = rawValue.trim()
        if (cleaned.isEmpty() || isResolving) return
        isResolving = true
        diagnosticError = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { engine.fetchProfileByLinkOrQr(cleaned).toUiModel() }
            }
            isResolving = false
            res.onSuccess { user ->
                haptics.onPinUnlockSuccess()
                onUserResolved(user)
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Friends_QrLookup",
                    endpointOrSource = "$baseUrl/api/v1/users/lookup",
                )
                onResetQrLock()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isResolving) onDismiss() },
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
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Quét QR / Nhập link tài khoản",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isResolving) onDismiss() },
                        enabled = !isResolving,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == QrOrLinkLookupMode.QR_SCAN,
                        onClick = {
                            if (!isResolving) {
                                haptics.onSegmentTick()
                                mode = QrOrLinkLookupMode.QR_SCAN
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
                        label = { Text("Quét mã QR") },
                    )
                    FilterChip(
                        selected = mode == QrOrLinkLookupMode.LINK_INPUT,
                        onClick = {
                            if (!isResolving) {
                                haptics.onSegmentTick()
                                mode = QrOrLinkLookupMode.LINK_INPUT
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
                        label = { Text("Dán link / @username") },
                    )
                }

                if (mode == QrOrLinkLookupMode.QR_SCAN) {
                    if (!hasCameraPermission) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = "Cần quyền Camera để quét mã QR cá nhân của bạn bè (kể cả trang cá nhân riêng tư).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                ) {
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    } else {
                        ProfileQrCameraPreview(
                            scanResetKey = scanAttemptCounter,
                            isPaused = isResolving,
                            onQrDetected = { rawQr ->
                                haptics.onSegmentTick()
                                resolveLinkOrQr(
                                    rawValue = rawQr,
                                    onResetQrLock = { scanAttemptCounter += 1 },
                                )
                            },
                            onCameraError = { msg ->
                                diagnosticError = diagnosticError(
                                    featureName = "Friends_QrCamera",
                                    reason = "CameraX BarcodeException",
                                    endpointOrSource = "ProfileQrCameraPreview",
                                    rawDetail = msg,
                                )
                            },
                        )
                        Text(
                            text = "Hướng camera vào mã QR cá nhân DoffZuck để mở thẳng trang cá nhân.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = linkInput,
                        onValueChange = { linkInput = it },
                        label = { Text("Link tài khoản hoặc @username") },
                        placeholder = { Text("Ví dụ: soullink://user/alice hoặc https://.../u/alice") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { resolveLinkOrQr(linkInput) },
                        enabled = !isResolving && linkInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isResolving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isResolving) "Đang tìm..." else "Mở trang cá nhân")
                    }
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { if (!isResolving) onDismiss() },
                        enabled = !isResolving,
                    ) {
                        Text("Đóng")
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun ProfileQrCameraPreview(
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
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onCameraError("Ứng dụng chưa có quyền Camera.")
            return@DisposableEffect onDispose {}
        }

        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val scannerOptions = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = runCatching { BarcodeScanning.getClient(scannerOptions) }.getOrNull()
        val cameraProviderFuture = runCatching { ProcessCameraProvider.getInstance(context) }.getOrNull()
        if (scanner == null || cameraProviderFuture == null) {
            runCatching { scanner?.close() }
            runCatching { analysisExecutor.shutdown() }
            onCameraError("Không thể khởi tạo trình quét QR CameraX trên thiết bị.")
            return@DisposableEffect onDispose {}
        }

        var boundProvider: ProcessCameraProvider? = null
        var cancelled = false

        cameraProviderFuture.addListener(
            {
                if (cancelled || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                    return@addListener
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    onCameraError("Quyền Camera đã bị từ chối.")
                    return@addListener
                }
                runCatching {
                    val cameraProvider = cameraProviderFuture.get()
                    boundProvider = cameraProvider

                    val hasBack = runCatching {
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                    }.getOrDefault(false)
                    val hasFront = runCatching {
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    }.getOrDefault(false)
                    val selector = when {
                        hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                        hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> error("Thiết bị không có camera khả dụng.")
                    }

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
                        if (cancelled || mediaImage == null || isPaused || handlingQr.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        runCatching {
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
                                    if (!cancelled && !rawValue.isNullOrEmpty() && handlingQr.compareAndSet(false, true)) {
                                        mainExecutor.execute { onQrDetected(rawValue) }
                                    }
                                }
                                .addOnCompleteListener {
                                    imageProxy.close()
                                }
                        }.onFailure {
                            imageProxy.close()
                        }
                    }

                    runCatching { cameraProvider.unbindAll() }
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        imageAnalysis,
                    )
                }.onFailure { err ->
                    onCameraError("Không thể khởi động camera quét QR: ${err.message ?: "lỗi thiết bị"}")
                }
            },
            mainExecutor,
        )

        onDispose {
            cancelled = true
            runCatching { boundProvider?.unbindAll() }
            runCatching { scanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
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
                .size(168.dp)
                .border(
                    width = 2.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                ),
        )
    }
}

@Composable
private fun DirectUserProfileDialog(
    user: UserSearchUiModel,
    isSending: Boolean,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSendRequest: (String) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (user.isPrivate) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "Trang riêng tư",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                FriendAvatarBadge(
                    displayName = user.displayName,
                    avatarUrl = user.avatarUrl,
                    isOnline = user.isOnline,
                    onlineColor = palette.onlineBadgeColor,
                    imageLoader = imageLoader,
                    sizeDp = 72,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = user.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (user.isVerifiedRealUser) {
                        VerifiedRealUserBadge(compact = true)
                    }
                }

                Text(
                    text = "@${user.username}" + if (user.moodEmoji.isNotBlank()) " · ${user.moodEmoji} ${user.moodText}".trimEnd() else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (user.bio.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = user.bio,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                when (user.relationStatus) {
                    "self" -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "Đây là tài khoản của bạn",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                    "accepted" -> {
                        Surface(
                            color = palette.onlineBadgeColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (user.relationType == "couple") "Đã ghép đôi" else "Đã là bạn bè",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.onlineBadgeColor,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                    "pending_sent" -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "Đã gửi lời mời kết nối",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                    "pending_received" -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "Người này đang chờ bạn chấp nhận",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSendRequest("couple") },
                                enabled = !isSending,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = null,
                                    tint = palette.heartColor,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ghép đôi")
                            }
                            Button(
                                onClick = { onSendRequest("friend") },
                                enabled = !isSending,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (isSending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PersonAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Kết bạn")
                            }
                        }
                    }
                }
            }
        }
    }
}
