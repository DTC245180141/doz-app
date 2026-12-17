package com.soullink.android.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.service.DozMediaPlaybackState
import com.soullink.android.service.DozMusicQueueItem
import com.soullink.android.ui.media.LocalMusicLibraryStore
import com.soullink.android.ui.media.MusicCacheManager
import com.soullink.android.ui.media.rememberPerformanceProfile
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import uniffi.soullink_core.SoulLinkEngine

private val OledPureBlack = Color(0xFF000000)
private val OledCardSurface = Color(0xFF0E0E0E)
private val OledBorder = Color(0xFF1F1F1F)
private val OledMutedText = Color(0xFF8E8E93)
private val OledSubtleChip = Color(0xFF161616)

@Composable
fun MusicScreen(
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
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
    var pendingEditorSource by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }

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

    BackHandler(enabled = pendingEditorSource == null) {
        onBack()
    }

    suspend fun loadLibrary() {
        catalogState = MusicCatalogUiState.Loading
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
                val combined = (localTracks + baseTracks).distinctBy { it.id }.toImmutableList()
                catalogState = if (combined.isEmpty()) {
                    MusicCatalogUiState.Empty
                } else {
                    MusicCatalogUiState.Success(combined)
                }
            },
            onFailure = { err ->
                val fallback = (localTracks + RoyaltyFreeMusicCatalog.tracks).distinctBy { it.id }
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
                artist = track.artist?.takeIf { it.isNotBlank() } ?: track.genre.ifBlank { "DoffZuck" },
                streamUrl = resolvedUrl,
                artworkUrl = null,
                formatLabel = fmt,
                estimatedBitrateKbps = estBitrate,
                durationMs = parseDurationLabelToMs(track.durationLabel),
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledPureBlack)
            .statusBarsPadding()
            .navigationBarsPadding(),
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
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Nghe nhạc",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "Media3 • Chuẩn tối đa 320kbps",
                    style = MaterialTheme.typography.labelSmall,
                    color = OledMutedText,
                )
            }
            Surface(
                color = OledSubtleChip,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(0.5.dp, OledBorder),
            ) {
                Text(
                    text = "≤ 320kbps",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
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
                        tint = Color.White,
                    )
                }
                DropdownMenu(
                    expanded = showStudioMenu,
                    onDismissRequest = { showStudioMenu = false },
                    containerColor = OledCardSurface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Tách nhạc từ video", color = Color.White) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = Color.White)
                        },
                        onClick = {
                            showStudioMenu = false
                            pickVideoLauncher.launch(arrayOf("video/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Cắt & chỉnh sửa âm thanh", color = Color.White) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = Color.White)
                        },
                        onClick = {
                            showStudioMenu = false
                            pickAudioLauncher.launch(arrayOf("audio/*"))
                        },
                    )
                }
            }
            IconButton(
                onClick = {
                    haptics.onSegmentTick()
                    scope.launch { loadLibrary() }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Làm mới",
                    tint = Color.White,
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = OledBorder)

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
                color = OledCardSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, OledBorder),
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
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Tách nhạc video",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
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
                color = OledCardSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, OledBorder),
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
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Cắt âm thanh",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Now Playing Card
        NowPlayingOledCard(
            state = mediaState,
            imageLoader = imageLoader,
            isLowEndDevice = perfProfile.isLowEndDevice,
            animateWaveform = perfProfile.allowFullWaveformAnimation && mediaState.isPlaying,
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

        // Search Bar
        Surface(
            color = OledCardSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(0.5.dp, OledBorder),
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
                    tint = OledMutedText,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Tìm bài hát, ca sĩ, định dạng...",
                            style = MaterialTheme.typography.bodySmall,
                            color = OledMutedText,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = MaterialTheme.typography.bodySmall.fontSize,
                        ),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Xóa tìm kiếm",
                        tint = OledMutedText,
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
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Đang tải kho nhạc...",
                            style = MaterialTheme.typography.bodySmall,
                            color = OledMutedText,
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
                            color = Color(0xFFFF6B6B),
                        )
                        Button(
                            onClick = { scope.launch { loadLibrary() } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black,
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
                        color = OledMutedText,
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
                            color = OledMutedText,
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
                            MusicTrackRow(
                                index = index + 1,
                                track = track,
                                formatLabel = formatLabel,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && mediaState.isPlaying,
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
private fun NowPlayingOledCard(
    state: DozMediaPlaybackState,
    imageLoader: ImageLoader,
    isLowEndDevice: Boolean,
    animateWaveform: Boolean,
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

    Surface(
        color = OledCardSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(0.5.dp, OledBorder),
        shadowElevation = if (isLowEndDevice) 0.dp else 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Rounded Album Artwork
                val cleanArtwork = state.artworkUrl?.takeIf { it.isNotBlank() }
                if (cleanArtwork != null) {
                    AsyncImage(
                        model = cleanArtwork,
                        imageLoader = imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(OledSubtleChip),
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(OledSubtleChip),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (state.isActive && state.title.isNotBlank()) state.title else "Chưa phát bài hát",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (state.isActive && state.artist.isNotBlank()) state.artist else "Chọn một bài bên dưới để phát",
                        style = MaterialTheme.typography.bodySmall,
                        color = OledMutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        color = OledSubtleChip,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, OledBorder),
                    ) {
                        Text(
                            text = if (state.isActive) qualityBadge else "Tối đa 320kbps",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD1D1D6),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                if (state.isActive) {
                    NowPlayingMiniBars(
                        isPlaying = state.isPlaying,
                        animate = animateWaveform,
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
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color(0xFF2C2C2E),
                        disabledThumbColor = Color(0xFF48484A),
                        disabledActiveTrackColor = Color(0xFF48484A),
                        disabledInactiveTrackColor = Color(0xFF1C1C1E),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatMusicPositionLabel(displayedPositionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = OledMutedText,
                    )
                    Text(
                        text = if (durationMs > 0L) formatMusicPositionLabel(durationMs) else "0:00",
                        style = MaterialTheme.typography.labelSmall,
                        color = OledMutedText,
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
                        tint = if (state.shuffleEnabled) Color.White else OledMutedText,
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
                        tint = if (state.isActive) Color.White else Color(0xFF48484A),
                        modifier = Modifier.size(30.dp),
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
                    color = Color.White,
                    modifier = Modifier.size(54.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Tạm dừng" else "Phát",
                            tint = Color.Black,
                            modifier = Modifier.size(30.dp),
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
                        tint = if (state.isActive) Color.White else Color(0xFF48484A),
                        modifier = Modifier.size(30.dp),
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
                        OledMutedText
                    } else {
                        Color.White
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
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val artistName = track.artist?.takeIf { it.isNotBlank() } ?: track.genre.ifBlank { "DoffZuck" }
    val sizeText = formatMusicSizeLabel(track.sizeBytes)
    val metaLine = listOfNotNull(
        artistName,
        formatLabel.takeIf { it.isNotBlank() },
        track.durationLabel.takeIf { it.isNotBlank() },
        sizeText.takeIf { it.isNotBlank() },
    ).joinToString(" • ")

    Surface(
        onClick = onClick,
        color = if (isCurrent) Color(0xFF151517) else OledCardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isCurrent) 0.8.dp else 0.5.dp,
            color = if (isCurrent) Color.White.copy(alpha = 0.45f) else OledBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isCurrent) Color.White else OledSubtleChip),
            ) {
                if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = index.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = OledMutedText,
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
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = OledMutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NowPlayingMiniBars(
    isPlaying: Boolean,
    animate: Boolean,
) {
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
                    .background(if (isPlaying) Color.White else OledMutedText),
            )
        }
    }
}

private fun inferTrackFormatLabel(track: RoyaltyFreeTrack): String {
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
