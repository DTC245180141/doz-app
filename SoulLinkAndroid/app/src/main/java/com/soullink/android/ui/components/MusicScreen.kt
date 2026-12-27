package com.soullink.android.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.service.DozMediaPlaybackState
import com.soullink.android.service.DozMusicQueueItem
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalMusicLibraryStore
import com.soullink.android.ui.media.MusicCacheManager
import com.soullink.android.ui.media.NormalizedCropRect
import com.soullink.android.ui.media.PersonalMusicAlbum
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.rememberPerformanceProfile
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    currentUserId: String = "",
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val perfProfile = rememberPerformanceProfile()
    val mediaState by DozMediaPlaybackController.state.collectAsState()
    val reducedMotion = LocalMeyinReducedMotion.current
    val scope = rememberCoroutineScope()

    var catalogState by remember { mutableStateOf<MusicCatalogUiState>(MusicCatalogUiState.Loading) }
    var searchQuery by remember { mutableStateOf("") }
    var lastTrackTapMs by remember { mutableLongStateOf(0L) }
    var showStudioMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var selectedQuality by remember { mutableStateOf(MeyinAudioQualityPrefs.getSelectedQuality(context)) }
    var pendingEditorSource by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }
    var coverPickTargetTrack by remember { mutableStateOf<RoyaltyFreeTrack?>(null) }
    var pendingCoverCropPair by remember { mutableStateOf<Pair<RoyaltyFreeTrack, Uri>?>(null) }
    var isSavingTrackCover by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showFullPlayerSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var downloadingTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downloadedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedTab by remember { mutableStateOf(MusicLibraryTab.ALL) }
    var favoriteTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var personalAlbums by remember { mutableStateOf<List<PersonalMusicAlbum>>(emptyList()) }
    var selectedAlbumId by remember { mutableStateOf<String?>(null) }
    var showCreateAlbumDialog by remember { mutableStateOf(false) }
    var renamingAlbum by remember { mutableStateOf<PersonalMusicAlbum?>(null) }
    var deletingAlbum by remember { mutableStateOf<PersonalMusicAlbum?>(null) }
    var albumTargetTrack by remember { mutableStateOf<RoyaltyFreeTrack?>(null) }
    var pendingAlbumCoverUri by remember { mutableStateOf<Uri?>(null) }

    val pickAlbumCoverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingAlbumCoverUri = uri
        }
    }

    val pickVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingEditorSource = uri to true
        }
    }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingEditorSource = uri to false
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            scope.launch {
                MusicDownloadHelper.importAudioFromDevice(context, uri)
                    .onSuccess { importedTrack ->
                        val prevTracks = when (val s = catalogState) {
                            is MusicCatalogUiState.Success -> s.tracks
                            else -> emptyList()
                        }
                        val nextTracks = (listOf(importedTrack) + prevTracks).distinctBy { it.id }
                        catalogState = MusicCatalogUiState.Success(nextTracks.toImmutableList())
                        val queue = nextTracks.mapNotNull { track ->
                            val resolvedUrl = resolvePlayableTrackUrl(context = context, track = track, engine = engine)
                            if (resolvedUrl.isBlank()) return@mapNotNull null
                            DozMusicQueueItem(
                                id = track.id,
                                title = track.title,
                                artist = track.artist?.takeIf { it.isNotBlank() } ?: track.genre.ifBlank { "Meyin" },
                                streamUrl = resolvedUrl,
                                artworkUrl = track.artworkUrl,
                                formatLabel = inferTrackFormatLabel(track),
                                estimatedBitrateKbps = estimateTrackBitrateKbps(track),
                                durationMs = parseDurationLabelToMs(track.durationLabel),
                            )
                        }
                        val targetIdx = queue.indexOfFirst { it.id == importedTrack.id }.coerceAtLeast(0)
                        if (queue.isNotEmpty()) {
                            DozMediaPlaybackController.playMusicQueue(
                                context = context,
                                engine = engine,
                                tracks = queue,
                                startIndex = targetIdx,
                            )
                        }
                        Toast.makeText(context, "Đã thêm \"${importedTrack.title}\"", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            context,
                            err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Không thể thêm file nhạc",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
            }
        }
    }

    val pickMusicCoverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetTrack = coverPickTargetTrack
        coverPickTargetTrack = null
        if (uri != null && targetTrack != null) {
            haptics.onSegmentTick()
            pendingCoverCropPair = targetTrack to uri
        }
    }

    fun canEditTrackCover(track: RoyaltyFreeTrack?): Boolean {
        if (track == null || currentUserId.isBlank()) return false
        return track.ownerId == currentUserId
    }

    fun launchCoverPickerForTrack(track: RoyaltyFreeTrack) {
        if (!canEditTrackCover(track)) return
        haptics.onSegmentTick()
        coverPickTargetTrack = track
        pickMusicCoverLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    BackHandler(enabled = pendingEditorSource == null && pendingCoverCropPair == null) {
        if (selectedTab == MusicLibraryTab.ALBUMS && selectedAlbumId != null) {
            selectedAlbumId = null
        } else {
            onBack()
        }
    }

    suspend fun loadLibrary() {
        catalogState = MusicCatalogUiState.Loading
        val localOverrides = runCatching {
            LocalMusicLibraryStore.loadTrackCoverOverrides(context)
        }.getOrDefault(emptyMap())
        val localTracks = runCatching {
            LocalMusicLibraryStore.loadLocalTracks(context)
        }.getOrDefault(emptyList())
        val remoteResult = runCatching {
            fetchMusicLibraryFromServer(engine = engine, query = "")
        }
        remoteResult.fold(
            onSuccess = { remoteTracks ->
                val baseTracks = if (remoteTracks.isNotEmpty()) {
                    remoteTracks
                } else {
                    RoyaltyFreeMusicCatalog.tracks
                }
                val combined = (localTracks + baseTracks)
                    .distinctBy { it.id }
                    .map { track ->
                        val effectiveArt = track.artworkUrl?.takeIf { it.isNotBlank() }
                            ?: localOverrides[track.id]
                        if (effectiveArt != track.artworkUrl) track.copy(artworkUrl = effectiveArt) else track
                    }
                    .toImmutableList()
                catalogState = if (combined.isEmpty()) {
                    MusicCatalogUiState.Empty
                } else {
                    MusicCatalogUiState.Success(combined)
                }
            },
            onFailure = { err ->
                val fallback = (localTracks + RoyaltyFreeMusicCatalog.tracks)
                    .distinctBy { it.id }
                    .map { track ->
                        val effectiveArt = track.artworkUrl?.takeIf { it.isNotBlank() }
                            ?: localOverrides[track.id]
                        if (effectiveArt != track.artworkUrl) track.copy(artworkUrl = effectiveArt) else track
                    }
                catalogState = if (fallback.isNotEmpty()) {
                    MusicCatalogUiState.Success(fallback.toImmutableList())
                } else {
                    MusicCatalogUiState.Error(
                        err.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Không thể tải danh sách nhạc từ máy chủ."
                    )
                }
            },
        )
    }

    LaunchedEffect(Unit) {
        favoriteTrackIds = runCatching {
            LocalMusicLibraryStore.loadFavoriteTrackIds(context)
        }.getOrDefault(emptySet())
        personalAlbums = runCatching {
            LocalMusicLibraryStore.loadPersonalAlbums(context)
        }.getOrDefault(emptyList())
        // Trì hoãn nạp danh sách nhạc & cache để transition mở màn hình không bị khựng frame đầu
        MeyinMotion.awaitTransition(reducedMotion)
        loadLibrary()
    }

    val allTracks: ImmutableList<RoyaltyFreeTrack> = when (val s = catalogState) {
        is MusicCatalogUiState.Success -> s.tracks
        else -> emptyList<RoyaltyFreeTrack>().toImmutableList()
    }

    LaunchedEffect(allTracks) {
        if (allTracks.isNotEmpty()) {
            downloadedTrackIds = MusicDownloadHelper.findExistingDownloadedTrackIds(context, allTracks)
        }
    }

    val filteredTracks = remember(allTracks, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            allTracks
        } else {
            allTracks.filter { track ->
                val fmt = inferTrackFormatLabel(track)
                track.title.lowercase().contains(q) ||
                    (track.artist?.lowercase()?.contains(q) == true) ||
                    track.genre.lowercase().contains(q) ||
                    fmt.lowercase().contains(q)
            }.toImmutableList()
        }
    }

    fun toggleFavoriteTrack(trackId: String) {
        if (trackId.isBlank()) return
        haptics.onSegmentTick()
        val isCurrentlyLiked = trackId in favoriteTrackIds
        val next = if (isCurrentlyLiked) favoriteTrackIds - trackId else favoriteTrackIds + trackId
        favoriteTrackIds = next
        scope.launch {
            runCatching {
                LocalMusicLibraryStore.saveFavoriteTrackIds(context, next)
            }
        }
    }

    fun buildQueueItems(source: List<RoyaltyFreeTrack>): List<DozMusicQueueItem> {
        return source.mapNotNull { track ->
            val resolvedUrl = resolvePlayableTrackUrl(context = context, track = track, engine = engine)
            if (resolvedUrl.isBlank()) return@mapNotNull null
            val fmt = inferTrackFormatLabel(track)
            val estBitrate = estimateTrackBitrateKbps(track)
            DozMusicQueueItem(
                id = track.id,
                title = track.title,
                artist = track.artist?.takeIf { it.isNotBlank() } ?: track.genre.ifBlank { "Meyin" },
                streamUrl = resolvedUrl,
                artworkUrl = track.artworkUrl,
                formatLabel = fmt,
                estimatedBitrateKbps = estBitrate,
                durationMs = parseDurationLabelToMs(track.durationLabel),
            )
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val isSearching = isSearchFocused || searchQuery.isNotEmpty()
    val activeTrackInCatalog = remember(mediaState.mediaId, allTracks) {
        allTracks.firstOrNull { it.id == mediaState.mediaId } ?: allTracks.firstOrNull()
    }
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                    tint = colorScheme.onBackground,
                )
            }
            Text(
                text = "Nghe nhạc",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        showStudioMenu = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Tách nhạc & cắt âm thanh",
                        tint = colorScheme.onBackground,
                    )
                }
                DropdownMenu(
                    expanded = showStudioMenu,
                    onDismissRequest = { showStudioMenu = false },
                    containerColor = colorScheme.surface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Tách nhạc từ video", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showStudioMenu = false
                            pickVideoLauncher.launch(arrayOf("video/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Cắt & chỉnh sửa âm thanh", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showStudioMenu = false
                            pickAudioLauncher.launch(arrayOf("audio/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Tải nhạc lên", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Upload, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showStudioMenu = false
                            importAudioLauncher.launch(arrayOf("audio/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Tạo album mới", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Album, contentDescription = null, tint = MeyinHeartAccent)
                        },
                        onClick = {
                            showStudioMenu = false
                            pendingAlbumCoverUri = null
                            showCreateAlbumDialog = true
                        },
                    )
                }
            }
            Box {
                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        showMoreMenu = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Tùy chọn khác",
                        tint = colorScheme.onBackground,
                    )
                }
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false },
                    containerColor = colorScheme.surface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Bộ chỉnh âm (EQ)", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showMoreMenu = false
                            haptics.onSegmentTick()
                            showEqSheet = true
                        },
                    )
                    val sleepTimerActive = mediaState.isSleepTimerActive
                    DropdownMenuItem(
                        text = {
                            SleepTimerMenuText(
                                endOfTrack = mediaState.sleepTimerEndOfTrack,
                                isActive = sleepTimerActive,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = if (sleepTimerActive) MeyinHeartAccent else colorScheme.onSurface,
                            )
                        },
                        onClick = {
                            showMoreMenu = false
                            haptics.onSegmentTick()
                            showSleepTimerDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("Chất lượng âm thanh", color = colorScheme.onSurface)
                                Text(
                                    text = selectedQuality.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showMoreMenu = false
                            haptics.onSegmentTick()
                            showQualityDialog = true
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)
                    DropdownMenuItem(
                        text = { Text("Làm mới danh sách", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colorScheme.onSurface)
                        },
                        onClick = {
                            showMoreMenu = false
                            haptics.onSegmentTick()
                            scope.launch { loadLibrary() }
                        },
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)

        // Quick Studio Actions (Tách nhạc từ video / Cắt âm thanh)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = {
                    haptics.onSegmentTick()
                    pickVideoLauncher.launch(arrayOf("video/*"))
                },
                color = colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Tách nhạc video",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                onClick = {
                    haptics.onSegmentTick()
                    pickAudioLauncher.launch(arrayOf("audio/*"))
                },
                color = colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCut,
                        contentDescription = null,
                        tint = colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Cắt âm thanh",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Search Bar (pinned right below studio actions, above track list)
        Surface(
            color = colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Tìm bài hát, ca sĩ, định dạng...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colorScheme.onSurface,
                            fontSize = MaterialTheme.typography.bodySmall.fontSize,
                        ),
                        cursorBrush = SolidColor(colorScheme.onSurface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isSearchFocused = it.isFocused },
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Xóa tìm kiếm",
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            }
        }

        // Library Filter Tabs: Tất cả | Yêu thích | Album
        MusicLibraryTabRow(
            selectedTab = selectedTab,
            favoritesCount = favoriteTrackIds.size,
            albumsCount = personalAlbums.size,
            onSelectTab = { tab ->
                haptics.onSegmentTick()
                selectedTab = tab
                if (tab != MusicLibraryTab.ALBUMS) {
                    selectedAlbumId = null
                }
            },
        )

        // Track List States
        when (val state = catalogState) {
            MusicCatalogUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MeyinLoadingIndicator(
                            color = colorScheme.onBackground,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Đang tải kho nhạc...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            is MusicCatalogUiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.error,
                        )
                        Button(
                            onClick = { scope.launch { loadLibrary() } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.onBackground,
                                contentColor = colorScheme.background,
                            ),
                        ) {
                            Text("Thử lại", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            MusicCatalogUiState.Empty -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Chưa có bài hát nào trong kho nhạc.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            is MusicCatalogUiState.Success -> {
                fun playTrackList(source: List<RoyaltyFreeTrack>, startIndex: Int = 0, shuffle: Boolean = false) {
                    val ordered = if (shuffle) source.shuffled() else source
                    val queue = buildQueueItems(ordered)
                    if (queue.isNotEmpty()) {
                        val safeIndex = if (shuffle) 0 else startIndex.coerceIn(0, queue.lastIndex)
                        DozMediaPlaybackController.playMusicQueue(
                            context = context,
                            engine = engine,
                            tracks = queue,
                            startIndex = safeIndex,
                        )
                    }
                }

                when (selectedTab) {
                    MusicLibraryTab.ALL -> {
                        if (filteredTracks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Không tìm thấy bài hát phù hợp.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = 24.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(
                                    items = filteredTracks,
                                    key = { _, track -> track.id },
                                    contentType = { _, _ -> "track_row" },
                                ) { index, track ->
                                    val isCurrent = mediaState.isActive && mediaState.mediaId == track.id
                                    val formatLabel = inferTrackFormatLabel(track)
                                    val isDownloading = track.id in downloadingTrackIds
                                    val isDownloaded = track.id in downloadedTrackIds
                                    val isFavorite = track.id in favoriteTrackIds
                                    MusicTrackRow(
                                        index = index + 1,
                                        track = track,
                                        formatLabel = formatLabel,
                                        imageLoader = imageLoader,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && mediaState.isPlaying,
                                        isFavorite = isFavorite,
                                        canEditCover = canEditTrackCover(track),
                                        isDownloading = isDownloading,
                                        isDownloaded = isDownloaded,
                                        onToggleFavorite = { toggleFavoriteTrack(track.id) },
                                        onAddToAlbum = {
                                            haptics.onSegmentTick()
                                            albumTargetTrack = track
                                        },
                                        onRemoveFromAlbum = null,
                                        onDownloadClick = {
                                            if (isDownloading) return@MusicTrackRow
                                            if (isDownloaded) {
                                                Toast.makeText(context, "Đã có trong Music/Meyin", Toast.LENGTH_SHORT).show()
                                                return@MusicTrackRow
                                            }
                                            val resolvedUrl = resolvePlayableTrackUrl(context = context, track = track, engine = engine)
                                            if (resolvedUrl.isBlank()) {
                                                Toast.makeText(context, "Không tìm thấy đường dẫn nhạc", Toast.LENGTH_SHORT).show()
                                                return@MusicTrackRow
                                            }
                                            haptics.onSegmentTick()
                                            downloadingTrackIds = downloadingTrackIds + track.id
                                            scope.launch {
                                                MusicDownloadHelper.downloadTrackToMediaStore(context, track, resolvedUrl)
                                                    .onSuccess {
                                                        downloadedTrackIds = downloadedTrackIds + track.id
                                                        Toast.makeText(context, "Đã tải vào Music/Meyin", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .onFailure { err ->
                                                        Toast.makeText(
                                                            context,
                                                            err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Tải xuống thất bại",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                downloadingTrackIds = downloadingTrackIds - track.id
                                            }
                                        },
                                        onChangeCover = { launchCoverPickerForTrack(track) },
                                        onClick = {
                                            val now = System.currentTimeMillis()
                                            if (now - lastTrackTapMs < 350L) return@MusicTrackRow
                                            lastTrackTapMs = now
                                            haptics.onSegmentTick()

                                            if (isCurrent) {
                                                DozMediaPlaybackController.togglePlayPause()
                                            } else {
                                                val queue = buildQueueItems(filteredTracks)
                                                val targetIdx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                                DozMediaPlaybackController.playMusicQueue(
                                                    context = context,
                                                    engine = engine,
                                                    tracks = queue,
                                                    startIndex = targetIdx,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    MusicLibraryTab.FAVORITES -> {
                        val favoriteTracks = remember(filteredTracks, favoriteTrackIds) {
                            filteredTracks.filter { it.id in favoriteTrackIds }
                        }
                        Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            MusicCollectionActionHeader(
                                title = "Bộ nhạc yêu thích",
                                subtitle = "${favoriteTracks.size} bài hát đã thích",
                                enabled = favoriteTracks.isNotEmpty(),
                                onPlayAll = {
                                    haptics.onSegmentTick()
                                    playTrackList(favoriteTracks, startIndex = 0, shuffle = false)
                                },
                                onShufflePlay = {
                                    haptics.onSegmentTick()
                                    playTrackList(favoriteTracks, shuffle = true)
                                },
                            )
                            if (favoriteTracks.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FavoriteBorder,
                                            contentDescription = null,
                                            tint = MeyinHeartAccent,
                                            modifier = Modifier.size(36.dp),
                                        )
                                        Text(
                                            text = "Chưa có bài hát yêu thích nào.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Bấm biểu tượng trái tim trên bài hát để lưu vào đây.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 4.dp,
                                        bottom = 24.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    itemsIndexed(
                                        items = favoriteTracks,
                                        key = { _, track -> "fav_${track.id}" },
                                        contentType = { _, _ -> "track_row" },
                                    ) { index, track ->
                                        val isCurrent = mediaState.isActive && mediaState.mediaId == track.id
                                        MusicTrackRow(
                                            index = index + 1,
                                            track = track,
                                            formatLabel = inferTrackFormatLabel(track),
                                            imageLoader = imageLoader,
                                            isCurrent = isCurrent,
                                            isPlaying = isCurrent && mediaState.isPlaying,
                                            isFavorite = true,
                                            canEditCover = canEditTrackCover(track),
                                            isDownloading = track.id in downloadingTrackIds,
                                            isDownloaded = track.id in downloadedTrackIds,
                                            onToggleFavorite = { toggleFavoriteTrack(track.id) },
                                            onAddToAlbum = {
                                                haptics.onSegmentTick()
                                                albumTargetTrack = track
                                            },
                                            onRemoveFromAlbum = null,
                                            onDownloadClick = {
                                                val isDownloading = track.id in downloadingTrackIds
                                                val isDownloaded = track.id in downloadedTrackIds
                                                if (isDownloading) return@MusicTrackRow
                                                if (isDownloaded) {
                                                    Toast.makeText(context, "Đã có trong Music/Meyin", Toast.LENGTH_SHORT).show()
                                                    return@MusicTrackRow
                                                }
                                                val resolvedUrl = resolvePlayableTrackUrl(context = context, track = track, engine = engine)
                                                if (resolvedUrl.isBlank()) {
                                                    Toast.makeText(context, "Không tìm thấy đường dẫn nhạc", Toast.LENGTH_SHORT).show()
                                                    return@MusicTrackRow
                                                }
                                                haptics.onSegmentTick()
                                                downloadingTrackIds = downloadingTrackIds + track.id
                                                scope.launch {
                                                    MusicDownloadHelper.downloadTrackToMediaStore(context, track, resolvedUrl)
                                                        .onSuccess {
                                                            downloadedTrackIds = downloadedTrackIds + track.id
                                                            Toast.makeText(context, "Đã tải vào Music/Meyin", Toast.LENGTH_SHORT).show()
                                                        }
                                                        .onFailure { err ->
                                                            Toast.makeText(
                                                                context,
                                                                err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Tải xuống thất bại",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    downloadingTrackIds = downloadingTrackIds - track.id
                                                }
                                            },
                                            onChangeCover = { launchCoverPickerForTrack(track) },
                                            onClick = {
                                                val now = System.currentTimeMillis()
                                                if (now - lastTrackTapMs < 350L) return@MusicTrackRow
                                                lastTrackTapMs = now
                                                haptics.onSegmentTick()
                                                if (isCurrent) {
                                                    DozMediaPlaybackController.togglePlayPause()
                                                } else {
                                                    playTrackList(favoriteTracks, startIndex = index)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    MusicLibraryTab.ALBUMS -> {
                        val activeAlbum = personalAlbums.firstOrNull { it.id == selectedAlbumId }
                        if (activeAlbum != null) {
                            val albumTracks = remember(activeAlbum, allTracks, searchQuery) {
                                val trackMap = allTracks.associateBy { it.id }
                                val q = searchQuery.trim().lowercase()
                                activeAlbum.trackIds.mapNotNull { trackMap[it] }.filter { track ->
                                    q.isEmpty() ||
                                        track.title.lowercase().contains(q) ||
                                        (track.artist?.lowercase()?.contains(q) == true)
                                }
                            }
                            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                PersonalAlbumDetailHeader(
                                    album = activeAlbum,
                                    imageLoader = imageLoader,
                                    trackCount = albumTracks.size,
                                    onBack = { selectedAlbumId = null },
                                    onPlayAll = {
                                        haptics.onSegmentTick()
                                        playTrackList(albumTracks, startIndex = 0, shuffle = false)
                                    },
                                    onShufflePlay = {
                                        haptics.onSegmentTick()
                                        playTrackList(albumTracks, shuffle = true)
                                    },
                                    onRename = {
                                        pendingAlbumCoverUri = null
                                        renamingAlbum = activeAlbum
                                    },
                                    onDelete = { deletingAlbum = activeAlbum },
                                )
                                if (albumTracks.isEmpty()) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "Album này chưa có bài hát nào. Dùng menu ⋮ trên bài hát để thêm vào album.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        contentPadding = PaddingValues(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 4.dp,
                                            bottom = 24.dp,
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        itemsIndexed(
                                            items = albumTracks,
                                            key = { _, track -> "alb_${activeAlbum.id}_${track.id}" },
                                            contentType = { _, _ -> "track_row" },
                                        ) { index, track ->
                                            val isCurrent = mediaState.isActive && mediaState.mediaId == track.id
                                            MusicTrackRow(
                                                index = index + 1,
                                                track = track,
                                                formatLabel = inferTrackFormatLabel(track),
                                                imageLoader = imageLoader,
                                                isCurrent = isCurrent,
                                                isPlaying = isCurrent && mediaState.isPlaying,
                                                isFavorite = track.id in favoriteTrackIds,
                                                canEditCover = canEditTrackCover(track),
                                                isDownloading = track.id in downloadingTrackIds,
                                                isDownloaded = track.id in downloadedTrackIds,
                                                onToggleFavorite = { toggleFavoriteTrack(track.id) },
                                                onAddToAlbum = {
                                                    haptics.onSegmentTick()
                                                    albumTargetTrack = track
                                                },
                                                onRemoveFromAlbum = {
                                                    haptics.onSegmentTick()
                                                    val nextAlbums = personalAlbums.map { alb ->
                                                        if (alb.id == activeAlbum.id) {
                                                            alb.copy(trackIds = alb.trackIds.filterNot { it == track.id })
                                                        } else {
                                                            alb
                                                        }
                                                    }
                                                    personalAlbums = nextAlbums
                                                    scope.launch {
                                                        runCatching { LocalMusicLibraryStore.savePersonalAlbums(context, nextAlbums) }
                                                    }
                                                    Toast.makeText(context, "Đã xóa khỏi album \"${activeAlbum.name}\"", Toast.LENGTH_SHORT).show()
                                                },
                                                onDownloadClick = {
                                                    val isDownloading = track.id in downloadingTrackIds
                                                    val isDownloaded = track.id in downloadedTrackIds
                                                    if (isDownloading) return@MusicTrackRow
                                                    if (isDownloaded) {
                                                        Toast.makeText(context, "Đã có trong Music/Meyin", Toast.LENGTH_SHORT).show()
                                                        return@MusicTrackRow
                                                    }
                                                    val resolvedUrl = resolvePlayableTrackUrl(context = context, track = track, engine = engine)
                                                    if (resolvedUrl.isBlank()) return@MusicTrackRow
                                                    haptics.onSegmentTick()
                                                    downloadingTrackIds = downloadingTrackIds + track.id
                                                    scope.launch {
                                                        MusicDownloadHelper.downloadTrackToMediaStore(context, track, resolvedUrl)
                                                            .onSuccess {
                                                                downloadedTrackIds = downloadedTrackIds + track.id
                                                                Toast.makeText(context, "Đã tải vào Music/Meyin", Toast.LENGTH_SHORT).show()
                                                            }
                                                            .onFailure { err ->
                                                                Toast.makeText(
                                                                    context,
                                                                    err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Tải xuống thất bại",
                                                                    Toast.LENGTH_SHORT,
                                                                ).show()
                                                            }
                                                        downloadingTrackIds = downloadingTrackIds - track.id
                                                    }
                                                },
                                                onChangeCover = { launchCoverPickerForTrack(track) },
                                                onClick = {
                                                    val now = System.currentTimeMillis()
                                                    if (now - lastTrackTapMs < 350L) return@MusicTrackRow
                                                    lastTrackTapMs = now
                                                    haptics.onSegmentTick()
                                                    if (isCurrent) {
                                                        DozMediaPlaybackController.togglePlayPause()
                                                    } else {
                                                        playTrackList(albumTracks, startIndex = index)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = 24.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item(key = "create_album_cta") {
                                    Surface(
                                        onClick = {
                                            haptics.onSegmentTick()
                                            pendingAlbumCoverUri = null
                                            showCreateAlbumDialog = true
                                        },
                                        color = colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(0.8.dp, colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(MeyinHeartAccent.copy(alpha = 0.16f)),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Add,
                                                    contentDescription = null,
                                                    tint = MeyinHeartAccent,
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Tạo album mới",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = "Gom các bài hát yêu thích của riêng bạn",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (personalAlbums.isEmpty()) {
                                    item(key = "empty_albums") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 36.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "Bạn chưa tạo album cá nhân nào.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                } else {
                                    items(
                                        items = personalAlbums,
                                        key = { it.id },
                                        contentType = { "personal_album_card" },
                                    ) { album ->
                                        PersonalAlbumCard(
                                            album = album,
                                            imageLoader = imageLoader,
                                            onClick = {
                                                haptics.onSegmentTick()
                                                selectedAlbumId = album.id
                                            },
                                            onPlayAlbum = {
                                                haptics.onSegmentTick()
                                                val trackMap = allTracks.associateBy { it.id }
                                                val tracks = album.trackIds.mapNotNull { trackMap[it] }
                                                playTrackList(tracks, startIndex = 0)
                                            },
                                            onRename = {
                                                pendingAlbumCoverUri = null
                                                renamingAlbum = album
                                            },
                                            onDelete = { deletingAlbum = album },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Compact Mini Player pinned at the bottom (auto-hidden while searching/typing)
        AnimatedVisibility(
            visible = !isSearching,
            enter = MeyinMotion.bottomRevealEnterTransition(reducedMotion),
            exit = MeyinMotion.bottomRevealExitTransition(reducedMotion),
        ) {
            CompactNowPlayingCard(
                state = mediaState,
                imageLoader = imageLoader,
                onOpenFullPlayer = {
                    haptics.onSegmentTick()
                    showFullPlayerSheet = true
                },
                onOpenEq = {
                    haptics.onSegmentTick()
                    showEqSheet = true
                },
                onPlayDefaultFirst = {
                    val queue = buildQueueItems(filteredTracks.ifEmpty { allTracks })
                    if (queue.isNotEmpty()) {
                        DozMediaPlaybackController.playMusicQueue(
                            context = context,
                            engine = engine,
                            tracks = queue,
                            startIndex = 0,
                        )
                    }
                },
            )
        }
    }

    if (showFullPlayerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFullPlayerSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = colorScheme.background,
            contentColor = colorScheme.onBackground,
            scrimColor = Color.Black.copy(alpha = 0.56f),
        ) {
            NowPlayingOledCard(
                state = mediaState,
                imageLoader = imageLoader,
                isLowEndDevice = perfProfile.isLowEndDevice,
                animateWaveform = perfProfile.allowFullWaveformAnimation && mediaState.isPlaying,
                isFavorite = mediaState.mediaId.isNotBlank() && mediaState.mediaId in favoriteTrackIds,
                canEditCover = canEditTrackCover(activeTrackInCatalog),
                onToggleFavorite = {
                    if (mediaState.mediaId.isNotBlank()) {
                        toggleFavoriteTrack(mediaState.mediaId)
                    }
                },
                onAddToAlbum = {
                    activeTrackInCatalog?.let {
                        haptics.onSegmentTick()
                        albumTargetTrack = it
                    }
                },
                onChangeCover = {
                    activeTrackInCatalog?.let {
                        if (canEditTrackCover(it)) launchCoverPickerForTrack(it)
                    }
                },
                onOpenSleepTimer = {
                    haptics.onSegmentTick()
                    showSleepTimerDialog = true
                },
                onOpenEq = {
                    haptics.onSegmentTick()
                    showEqSheet = true
                },
                onPlayDefaultFirst = {
                    val queue = buildQueueItems(filteredTracks.ifEmpty { allTracks })
                    if (queue.isNotEmpty()) {
                        DozMediaPlaybackController.playMusicQueue(
                            context = context,
                            engine = engine,
                            tracks = queue,
                            startIndex = 0,
                        )
                    }
                },
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showEqSheet) {
        MusicEqualizerBottomSheet(onDismiss = { showEqSheet = false })
    }

    if (showSleepTimerDialog) {
        val timerRemainingSec by DozMediaPlaybackController.sleepTimerRemainingSeconds.collectAsState()
        val currentTimerLabel = DozMediaPlaybackController.formatSleepTimerLabel(
            sleepTimerEndOfTrack = mediaState.sleepTimerEndOfTrack,
            remainingSeconds = timerRemainingSec,
        )
        val presets = listOf(15, 30, 45, 60)
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MeyinHeartAccent,
                    )
                    Column {
                        Text(
                            text = "Hẹn giờ tắt nhạc",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (currentTimerLabel != null) {
                            Text(
                                text = "Đang hẹn: $currentTimerLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MeyinHeartAccent,
                            )
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { minutes ->
                        Surface(
                            onClick = {
                                haptics.onSegmentTick()
                                DozMediaPlaybackController.setSleepTimerMinutes(minutes)
                                showSleepTimerDialog = false
                                Toast.makeText(context, "Sẽ tắt nhạc sau $minutes phút", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "$minutes phút",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            haptics.onSegmentTick()
                            DozMediaPlaybackController.setSleepTimerEndOfTrack()
                            showSleepTimerDialog = false
                            Toast.makeText(context, "Sẽ tắt nhạc khi hết bài hiện tại", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (mediaState.sleepTimerEndOfTrack) MeyinHeartAccent.copy(alpha = 0.14f) else colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            0.6.dp,
                            if (mediaState.sleepTimerEndOfTrack) MeyinHeartAccent else colorScheme.outlineVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Hết bài hiện tại",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (mediaState.sleepTimerEndOfTrack) MeyinHeartAccent else colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                    if (mediaState.isSleepTimerActive) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            onClick = {
                                haptics.onSegmentTick()
                                DozMediaPlaybackController.cancelSleepTimer()
                                showSleepTimerDialog = false
                                Toast.makeText(context, "Đã tắt hẹn giờ tắt nhạc", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.errorContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Tắt hẹn giờ",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) {
                    Text("Đóng", color = colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    if (showCreateAlbumDialog) {
        CreateOrRenameAlbumDialog(
            title = "Tạo album mới",
            confirmLabel = "Tạo album",
            selectedCoverUri = pendingAlbumCoverUri,
            imageLoader = imageLoader,
            onPickCover = {
                pickAlbumCoverLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onDismiss = {
                showCreateAlbumDialog = false
                pendingAlbumCoverUri = null
            },
            onConfirm = { name ->
                val newId = "album_${UUID.randomUUID()}"
                val coverUri = pendingAlbumCoverUri
                showCreateAlbumDialog = false
                pendingAlbumCoverUri = null
                scope.launch {
                    val savedCoverUrl = if (coverUri != null) {
                        runCatching {
                            val bytes = ImageFilterProcessor.renderAvatarWebpBytes(
                                context = context,
                                uri = coverUri,
                                cropRect = NormalizedCropRect(0f, 0f, 1f, 1f),
                                maxDimension = 640,
                            )
                            LocalMusicLibraryStore.saveAlbumCover(context, newId, bytes)
                        }.getOrNull()
                    } else {
                        null
                    }
                    val targetTrack = albumTargetTrack
                    val newAlbum = PersonalMusicAlbum(
                        id = newId,
                        name = name,
                        trackIds = if (targetTrack != null) listOf(targetTrack.id) else emptyList(),
                        coverUrl = savedCoverUrl,
                        createdAtMs = System.currentTimeMillis(),
                    )
                    val nextAlbums = listOf(newAlbum) + personalAlbums
                    personalAlbums = nextAlbums
                    runCatching { LocalMusicLibraryStore.savePersonalAlbums(context, nextAlbums) }
                    Toast.makeText(context, "Đã tạo album \"$name\"", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    renamingAlbum?.let { album ->
        CreateOrRenameAlbumDialog(
            title = "Đổi tên album",
            initialName = album.name,
            confirmLabel = "Lưu",
            selectedCoverUri = pendingAlbumCoverUri,
            existingCoverUrl = album.coverUrl,
            imageLoader = imageLoader,
            onPickCover = {
                pickAlbumCoverLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onDismiss = {
                renamingAlbum = null
                pendingAlbumCoverUri = null
            },
            onConfirm = { newName ->
                val coverUri = pendingAlbumCoverUri
                renamingAlbum = null
                pendingAlbumCoverUri = null
                scope.launch {
                    val savedCoverUrl = if (coverUri != null) {
                        runCatching {
                            val bytes = ImageFilterProcessor.renderAvatarWebpBytes(
                                context = context,
                                uri = coverUri,
                                cropRect = NormalizedCropRect(0f, 0f, 1f, 1f),
                                maxDimension = 640,
                            )
                            LocalMusicLibraryStore.saveAlbumCover(context, album.id, bytes)
                        }.getOrNull()
                    } else {
                        album.coverUrl
                    }
                    val nextAlbums = personalAlbums.map { item ->
                        if (item.id == album.id) item.copy(name = newName, coverUrl = savedCoverUrl) else item
                    }
                    personalAlbums = nextAlbums
                    runCatching { LocalMusicLibraryStore.savePersonalAlbums(context, nextAlbums) }
                    Toast.makeText(context, "Đã cập nhật album \"$newName\"", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    deletingAlbum?.let { album ->
        AlertDialog(
            onDismissRequest = { deletingAlbum = null },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            title = { Text("Xóa album?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Bạn có chắc muốn xóa album \"${album.name}\"? Các bài hát gốc sẽ không bị xóa.",
                    color = colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deletingAlbum = null
                        val nextAlbums = personalAlbums.filterNot { it.id == album.id }
                        personalAlbums = nextAlbums
                        if (selectedAlbumId == album.id) selectedAlbumId = null
                        scope.launch {
                            runCatching { LocalMusicLibraryStore.savePersonalAlbums(context, nextAlbums) }
                        }
                        Toast.makeText(context, "Đã xóa album \"${album.name}\"", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error),
                ) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingAlbum = null }) {
                    Text("Hủy", color = colorScheme.onSurfaceVariant)
                }
            },
        )
    }

    albumTargetTrack?.let { target ->
        AddTrackToAlbumDialog(
            track = target,
            albums = personalAlbums,
            onDismiss = { albumTargetTrack = null },
            onCreateNewAlbum = {
                pendingAlbumCoverUri = null
                showCreateAlbumDialog = true
            },
            onSaveMembership = { selectedIds ->
                val nextAlbums = personalAlbums.map { album ->
                    val shouldContain = album.id in selectedIds
                    val nextTracks = if (shouldContain) {
                        if (target.id in album.trackIds) album.trackIds else album.trackIds + target.id
                    } else {
                        album.trackIds.filterNot { it == target.id }
                    }
                    album.copy(trackIds = nextTracks)
                }
                personalAlbums = nextAlbums
                albumTargetTrack = null
                scope.launch {
                    runCatching { LocalMusicLibraryStore.savePersonalAlbums(context, nextAlbums) }
                }
                Toast.makeText(context, "Đã cập nhật album cho \"${target.title}\"", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            title = {
                Text(
                    text = "Chất lượng âm thanh",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MeyinAudioQualityOption.entries.forEach { option ->
                        val isSelected = option == selectedQuality
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.onSegmentTick()
                                    selectedQuality = option
                                    MeyinAudioQualityPrefs.setSelectedQuality(context, option)
                                    showQualityDialog = false
                                    Toast.makeText(
                                        context,
                                        "Đã chọn chất lượng: ${option.label}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text("Đóng", color = colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    pendingCoverCropPair?.let { (targetTrack, pickedUri) ->
        SquareImageCropAndPreviewDialog(
            uri = pickedUri,
            title = "Gắn ảnh bìa bài nhạc",
            confirmButtonText = "Lưu ảnh bìa",
            previewName = targetTrack.title,
            previewHandle = targetTrack.artist?.takeIf { it.isNotBlank() } ?: targetTrack.genre.ifBlank { "Meyin" },
            isCircularMask = false,
            isUploading = isSavingTrackCover,
            onDismiss = {
                if (!isSavingTrackCover) {
                    pendingCoverCropPair = null
                }
            },
            onConfirm = { cropRect ->
                scope.launch {
                    isSavingTrackCover = true
                    try {
                        val webpBytes = ImageFilterProcessor.renderAvatarWebpBytes(
                            context = context,
                            uri = pickedUri,
                            cropRect = cropRect,
                            maxDimension = 1024,
                        )
                        val localUri = LocalMusicLibraryStore.saveTrackCoverOverride(
                            context = context,
                            trackId = targetTrack.id,
                            webpBytes = webpBytes,
                        )
                        val isRemoteTrack = !targetTrack.id.startsWith("local_") &&
                            targetTrack.rawResId == 0 &&
                            targetTrack.streamUrl.startsWith("http", ignoreCase = true)
                        val finalArtworkUrl = if (isRemoteTrack) {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    engine.uploadMusicCoverBytes(targetTrack.id, webpBytes)
                                }.getOrNull()?.takeIf { it.isNotBlank() }
                            } ?: localUri
                        } else {
                            localUri
                        }

                        val updatedList = allTracks.map { item ->
                            if (item.id == targetTrack.id) item.copy(artworkUrl = finalArtworkUrl) else item
                        }.toImmutableList()
                        catalogState = MusicCatalogUiState.Success(updatedList)
                        DozMediaPlaybackController.updateTrackArtwork(
                            context = context,
                            trackId = targetTrack.id,
                            artworkUrl = finalArtworkUrl,
                        )
                        pendingCoverCropPair = null
                        haptics.onPinUnlockSuccess()
                        android.widget.Toast.makeText(
                            context,
                            "Đã cập nhật ảnh bìa cho \"${targetTrack.title}\"",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    } catch (err: Exception) {
                        haptics.onPinUnlockError()
                        android.widget.Toast.makeText(
                            context,
                            err.message ?: "Không thể lưu ảnh bìa bài nhạc",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    } finally {
                        isSavingTrackCover = false
                    }
                }
            },
        )
    }

    pendingEditorSource?.let { (sourceUri, isFromVideo) ->
        AudioTrimEditOverlay(
            sourceUri = sourceUri,
            isFromVideo = isFromVideo,
            onDismiss = { pendingEditorSource = null },
            onSaved = { savedTrack ->
                pendingEditorSource = null
                val updatedList = (listOf(savedTrack) + allTracks.filterNot { it.id == savedTrack.id })
                    .toImmutableList()
                catalogState = MusicCatalogUiState.Success(updatedList)
                val queue = buildQueueItems(updatedList)
                if (queue.isNotEmpty()) {
                    DozMediaPlaybackController.playMusicQueue(
                        context = context,
                        engine = engine,
                        tracks = queue,
                        startIndex = 0,
                    )
                }
            },
        )
    }
    }
}

@Composable
private fun CompactNowPlayingCard(
    state: DozMediaPlaybackState,
    imageLoader: ImageLoader,
    onOpenFullPlayer: () -> Unit,
    onOpenEq: () -> Unit,
    onPlayDefaultFirst: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptics = LocalSoulLinkHaptics.current
    val durationMs = state.durationMs.coerceAtLeast(0L)
    val rawPositionMs by DozMediaPlaybackController.positionMs.collectAsState()
    val livePositionMs = rawPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    val progress = if (durationMs > 0L) {
        (livePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val subLine = if (state.isActive) {
        val pos = formatMusicPositionLabel(livePositionMs)
        val dur = if (durationMs > 0L) formatMusicPositionLabel(durationMs) else "0:00"
        "$pos / $dur"
    } else {
        "Chạm để mở trình phát"
    }

    Surface(
        onClick = onOpenFullPlayer,
        color = colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.8.dp, colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colorScheme.surfaceVariant)
                        .border(0.5.dp, colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                ) {
                    val cleanArtwork = state.artworkUrl?.takeIf { it.isNotBlank() }
                    if (cleanArtwork != null) {
                        AsyncImage(
                            model = resolveMusicArtworkModel(cleanArtwork),
                            imageLoader = imageLoader,
                            contentDescription = "Ảnh bìa bài hát",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (state.isActive && state.title.isNotBlank()) state.title else "Chưa phát bài hát",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onOpenEq,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Bộ chỉnh âm EQ",
                        tint = colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Surface(
                    onClick = {
                        haptics.onSegmentTick()
                        if (state.isActive) {
                            DozMediaPlaybackController.togglePlayPause()
                        } else {
                            onPlayDefaultFirst()
                        }
                    },
                    shape = CircleShape,
                    color = MeyinHeartAccent,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        DozMediaPlaybackController.skipToNext()
                    },
                    enabled = state.isActive,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Bài kế tiếp",
                        tint = if (state.isActive) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                color = MeyinHeartAccent,
                trackColor = colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
            )
        }
    }
}

@Composable
private fun NowPlayingOledCard(
    state: DozMediaPlaybackState,
    imageLoader: ImageLoader,
    isLowEndDevice: Boolean,
    animateWaveform: Boolean,
    isFavorite: Boolean,
    canEditCover: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToAlbum: () -> Unit,
    onChangeCover: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenSleepTimer: () -> Unit = {},
    onPlayDefaultFirst: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val durationMs = state.durationMs.coerceAtLeast(0L)
    val rawPositionMs by DozMediaPlaybackController.positionMs.collectAsState()
    val livePositionMs = rawPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val sliderFraction = if (isDraggingSeek) {
        dragFraction
    } else if (durationMs > 0L) {
        (livePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val displayedPositionMs = if (isDraggingSeek && durationMs > 0L) {
        (dragFraction * durationMs).toLong()
    } else {
        livePositionMs
    }

    val qualityBadge = buildString {
        val fmt = state.formatLabel.ifBlank { "AUDIO" }
        append(fmt)
        if (state.bitrateKbps in 1..DozMediaPlaybackController.MAX_AUDIO_BITRATE_KBPS) {
            append(" • ${state.bitrateKbps}kbps")
        } else {
            append(" • ≤ 320kbps")
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    Surface(
        color = colorScheme.surface,
        shape = RoundedCornerShape(26.dp),
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        shadowElevation = if (isLowEndDevice) 0.dp else 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            colorScheme.surfaceContainerHigh,
                            colorScheme.surface,
                            colorScheme.surface,
                        ),
                    ),
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Hero Rounded Album Artwork + Interactive Cover Badge
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(164.dp),
            ) {
                val cleanArtwork = state.artworkUrl?.takeIf { it.isNotBlank() }
                if (cleanArtwork != null) {
                    AsyncImage(
                        model = resolveMusicArtworkModel(cleanArtwork),
                        imageLoader = imageLoader,
                        contentDescription = "Ảnh bìa bài hát",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(24.dp)),
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        colorScheme.surfaceContainerHighest,
                                        colorScheme.surfaceContainerHigh,
                                        colorScheme.surfaceVariant,
                                    ),
                                ),
                            )
                            .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(24.dp)),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(colorScheme.onSurface.copy(alpha = 0.06f))
                                .border(1.dp, colorScheme.outlineVariant, CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = colorScheme.onSurface.copy(alpha = 0.85f),
                                modifier = Modifier.size(46.dp),
                            )
                        }
                    }
                }

            if (canEditCover) {
                    Surface(
                        onClick = onChangeCover,
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Gắn ảnh bìa",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Ảnh bìa",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Title, Artist & Audio Quality Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onAddToAlbum,
                    enabled = state.isActive,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Thêm vào album",
                        tint = if (state.isActive) colorScheme.onSurfaceVariant else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (state.isActive && state.title.isNotBlank()) state.title else "Chưa phát bài hát",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.isActive && state.artist.isNotBlank()) state.artist else "Chọn một bài bên dưới để thưởng thức",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    enabled = state.isActive,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFavorite) "Bỏ thích bài hát" else "Thích bài hát",
                        tint = when {
                            !state.isActive -> colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            isFavorite -> MeyinHeartAccent
                            else -> colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Surface(
                        color = colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = if (state.isActive) qualityBadge else "Tối đa 320kbps",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                    if (state.isActive) {
                        NowPlayingMiniBars(
                            isPlaying = state.isPlaying,
                            animate = animateWaveform,
                        )
                    }
                    Surface(
                        onClick = onOpenEq,
                        color = colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.6.dp, colorScheme.outlineVariant),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Bộ chỉnh âm EQ",
                                tint = colorScheme.onSurface,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "EQ",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                    SleepTimerChip(
                        endOfTrack = state.sleepTimerEndOfTrack,
                        onClick = onOpenSleepTimer,
                    )
                }
            }

            // Seek bar & timestamps
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Slider(
                    value = sliderFraction,
                    onValueChange = { next ->
                        isDraggingSeek = true
                        dragFraction = next
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            DozMediaPlaybackController.seekTo((dragFraction * durationMs).toLong())
                        }
                        isDraggingSeek = false
                    },
                    enabled = state.isActive && durationMs > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = colorScheme.onSurface,
                        activeTrackColor = colorScheme.onSurface,
                        inactiveTrackColor = colorScheme.surfaceVariant,
                        disabledThumbColor = colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        disabledActiveTrackColor = colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        disabledInactiveTrackColor = colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatMusicPositionLabel(displayedPositionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (durationMs > 0L) formatMusicPositionLabel(durationMs) else "0:00",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Playback Controls: Shuffle, Prev, Play/Pause, Next, Repeat
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        DozMediaPlaybackController.toggleShuffle()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Phát ngẫu nhiên",
                        tint = if (state.shuffleEnabled) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }

                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        DozMediaPlaybackController.skipToPrevious()
                    },
                    enabled = state.isActive,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Bài trước",
                        tint = if (state.isActive) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(32.dp),
                    )
                }

                Surface(
                    onClick = {
                        haptics.onSegmentTick()
                        if (state.isActive) {
                            DozMediaPlaybackController.togglePlayPause()
                        } else {
                            onPlayDefaultFirst()
                        }
                    },
                    shape = CircleShape,
                    color = MeyinHeartAccent,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        DozMediaPlaybackController.skipToNext()
                    },
                    enabled = state.isActive,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Bài kế tiếp",
                        tint = if (state.isActive) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(32.dp),
                    )
                }

                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        DozMediaPlaybackController.cycleRepeatMode()
                    },
                ) {
                    val repeatIcon = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    }
                    val repeatTint = if (state.repeatMode == Player.REPEAT_MODE_OFF) {
                        colorScheme.onSurfaceVariant
                    } else {
                        colorScheme.onSurface
                    }
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = "Lặp lại",
                        tint = repeatTint,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepTimerMenuText(
    endOfTrack: Boolean,
    isActive: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    val remainingSec by DozMediaPlaybackController.sleepTimerRemainingSeconds.collectAsState()
    val timerLabel = if (isActive) {
        DozMediaPlaybackController.formatSleepTimerLabel(endOfTrack, remainingSec)
    } else {
        null
    }
    Column {
        Text("Hẹn giờ tắt nhạc", color = colorScheme.onSurface)
        if (timerLabel != null) {
            Text(
                text = "Còn lại: $timerLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MeyinHeartAccent,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SleepTimerChip(
    endOfTrack: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val remainingSec by DozMediaPlaybackController.sleepTimerRemainingSeconds.collectAsState()
    val sleepTimerBadge = DozMediaPlaybackController.formatSleepTimerLabel(endOfTrack, remainingSec)
    Surface(
        onClick = onClick,
        color = if (sleepTimerBadge != null) MeyinHeartAccent.copy(alpha = 0.16f) else colorScheme.surfaceVariant,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            0.6.dp,
            if (sleepTimerBadge != null) MeyinHeartAccent else colorScheme.outlineVariant,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = "Hẹn giờ tắt nhạc",
                tint = if (sleepTimerBadge != null) MeyinHeartAccent else colorScheme.onSurface,
                modifier = Modifier.size(13.dp),
            )
            if (sleepTimerBadge != null) {
                Text(
                    text = sleepTimerBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MeyinHeartAccent,
                )
            }
        }
    }
}

@Composable
private fun MusicTrackRow(
    index: Int,
    track: RoyaltyFreeTrack,
    formatLabel: String,
    imageLoader: ImageLoader,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    canEditCover: Boolean,
    isDownloading: Boolean,
    isDownloaded: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToAlbum: () -> Unit,
    onRemoveFromAlbum: (() -> Unit)?,
    onDownloadClick: () -> Unit,
    onChangeCover: () -> Unit,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    var showTrackMenu by remember { mutableStateOf(false) }
    val artistName = track.artist?.takeIf { it.isNotBlank() } ?: track.genre.ifBlank { "Meyin" }
    val sizeText = formatMusicSizeLabel(track.sizeBytes)
    val metaLine = listOfNotNull(
        artistName,
        formatLabel.takeIf { it.isNotBlank() },
        track.durationLabel.takeIf { it.isNotBlank() },
        sizeText.takeIf { it.isNotBlank() },
    ).joinToString(" • ")

    Surface(
        onClick = onClick,
        color = if (isCurrent) colorScheme.surfaceContainerHigh else colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isCurrent) 1.dp else 0.5.dp,
            color = if (isCurrent) MeyinHeartAccent.copy(alpha = 0.7f) else colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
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
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isCurrent) {
                            MeyinHeartAccent
                        } else {
                            colorScheme.surfaceVariant
                        },
                    ),
            ) {
                val artUrl = track.artworkUrl?.takeIf { it.isNotBlank() }
                if (artUrl != null) {
                    AsyncImage(
                        model = resolveMusicArtworkModel(artUrl),
                        imageLoader = imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isCurrent) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.48f)),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                } else if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                } else {
                    Text(
                        text = index.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorite) "Bỏ thích" else "Thích bài hát",
                    tint = if (isFavorite) MeyinHeartAccent else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }

            IconButton(
                onClick = onDownloadClick,
                enabled = !isDownloading,
                modifier = Modifier.size(34.dp),
            ) {
                when {
                    isDownloading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colorScheme.primary,
                        )
                    }
                    isDownloaded -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Đã tải xuống",
                            tint = colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Tải xuống",
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { showTrackMenu = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Tùy chọn bài hát",
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = showTrackMenu,
                    onDismissRequest = { showTrackMenu = false },
                    containerColor = colorScheme.surface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Thêm vào album", color = colorScheme.onSurface) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = null,
                                tint = MeyinHeartAccent,
                            )
                        },
                        onClick = {
                            showTrackMenu = false
                            onAddToAlbum()
                        },
                    )
                    if (onRemoveFromAlbum != null) {
                        DropdownMenuItem(
                            text = { Text("Xóa khỏi album", color = colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = null,
                                    tint = colorScheme.error,
                                )
                            },
                            onClick = {
                                showTrackMenu = false
                                onRemoveFromAlbum()
                            },
                        )
                    }
                    if (canEditCover) {
                        DropdownMenuItem(
                            text = { Text("Đổi ảnh bìa bài nhạc", color = colorScheme.onSurface) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                showTrackMenu = false
                                onChangeCover()
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun resolveMusicArtworkModel(rawUrl: String): Any {
    val clean = rawUrl.trim()
    return if (
        clean.startsWith("/uploads/") ||
        clean.startsWith("/media/") ||
        (clean.startsWith("http", ignoreCase = true) && clean.contains("/uploads/"))
    ) {
        ProtectedRemoteImageModel(path = clean)
    } else {
        clean
    }
}

@Composable
private fun NowPlayingMiniBars(
    isPlaying: Boolean,
    animate: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val heights = if (isPlaying && animate) listOf(10.dp, 16.dp, 8.dp) else if (isPlaying) listOf(9.dp, 13.dp, 7.dp) else listOf(5.dp, 5.dp, 5.dp)
        heights.forEach { h ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isPlaying) colorScheme.onSurface else colorScheme.onSurfaceVariant),
            )
        }
    }
}

internal fun inferTrackFormatLabel(track: RoyaltyFreeTrack): String {
    val fromUrl = DozMediaPlaybackController.inferAudioFormatLabel(track.streamUrl)
    if (fromUrl.isNotBlank()) return fromUrl
    return "MP3"
}

private fun estimateTrackBitrateKbps(track: RoyaltyFreeTrack): Int {
    val durMs = parseDurationLabelToMs(track.durationLabel)
    if (track.sizeBytes > 0L && durMs > 0L) {
        val kbps = ((track.sizeBytes * 8L) / durMs).toInt()
        if (kbps > 0) return kbps.coerceIn(64, DozMediaPlaybackController.MAX_AUDIO_BITRATE_KBPS)
    }
    return DozMediaPlaybackController.MAX_AUDIO_BITRATE_KBPS
}

private fun parseDurationLabelToMs(label: String): Long {
    val parts = label.trim().split(":")
    if (parts.size != 2) return 0L
    val mins = parts[0].toLongOrNull() ?: return 0L
    val secs = parts[1].toLongOrNull() ?: return 0L
    return (mins * 60L + secs) * 1000L
}

private fun resolvePlayableTrackUrl(
    context: android.content.Context,
    track: RoyaltyFreeTrack,
    engine: SoulLinkEngine,
): String {
    if (track.rawResId != 0) {
        return "android.resource://${context.packageName}/${track.rawResId}"
    }
    return MusicCacheManager.resolveStreamUrl(track.streamUrl, engine)
}
