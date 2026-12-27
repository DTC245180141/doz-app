package com.soullink.android.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Download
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
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.rememberPerformanceProfile
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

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
    var isSearchFocused by remember { mutableStateOf(false) }
    var downloadingTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downloadedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }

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
        onBack()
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
                        ) { index, track ->
                            val isCurrent = mediaState.isActive && mediaState.mediaId == track.id
                            val formatLabel = inferTrackFormatLabel(track)
                            val isDownloading = track.id in downloadingTrackIds
                            val isDownloaded = track.id in downloadedTrackIds
                            MusicTrackRow(
                                index = index + 1,
                                track = track,
                                formatLabel = formatLabel,
                                imageLoader = imageLoader,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && mediaState.isPlaying,
                                canEditCover = canEditTrackCover(track),
                                isDownloading = isDownloading,
                                isDownloaded = isDownloaded,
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
        }
        // Compact Mini Player pinned at the bottom (auto-hidden while searching/typing)
        if (!isSearching) {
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
        ) {
            NowPlayingOledCard(
                state = mediaState,
                imageLoader = imageLoader,
                isLowEndDevice = perfProfile.isLowEndDevice,
                animateWaveform = perfProfile.allowFullWaveformAnimation && mediaState.isPlaying,
                canEditCover = canEditTrackCover(activeTrackInCatalog),
                onChangeCover = {
                    activeTrackInCatalog?.let {
                        if (canEditTrackCover(it)) launchCoverPickerForTrack(it)
                    }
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
    val livePositionMs = state.positionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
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
                    color = colorScheme.onBackground,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = colorScheme.background,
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
                color = colorScheme.onBackground,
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
    canEditCover: Boolean,
    onChangeCover: () -> Unit,
    onOpenEq: () -> Unit,
    onPlayDefaultFirst: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val durationMs = state.durationMs.coerceAtLeast(0L)
    val livePositionMs = state.positionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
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
            Column(
                modifier = Modifier.fillMaxWidth(),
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
                    color = colorScheme.onBackground,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = colorScheme.background,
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
private fun MusicTrackRow(
    index: Int,
    track: RoyaltyFreeTrack,
    formatLabel: String,
    imageLoader: ImageLoader,
    isCurrent: Boolean,
    isPlaying: Boolean,
    canEditCover: Boolean,
    isDownloading: Boolean,
    isDownloaded: Boolean,
    onDownloadClick: () -> Unit,
    onChangeCover: () -> Unit,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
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
            width = if (isCurrent) 0.9.dp else 0.5.dp,
            color = if (isCurrent) colorScheme.onSurface.copy(alpha = 0.45f) else colorScheme.outlineVariant,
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
                            colorScheme.onBackground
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
                        tint = colorScheme.background,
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

            if (canEditCover) {
                IconButton(
                    onClick = onChangeCover,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = "Đổi ảnh bìa bài nhạc",
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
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
