package com.soullink.android.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.theme.glass.LiquidGlassContainer
import com.soullink.android.ui.theme.glass.LiquidGlassSurfaceTier
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import uniffi.soullink_core.SoulLinkEngine

@Immutable
sealed interface MediaFilterDraft {
    val uri: Uri
    val isVideo: Boolean

    data class Photo(override val uri: Uri) : MediaFilterDraft {
        override val isVideo: Boolean = false
    }

    data class Video(override val uri: Uri) : MediaFilterDraft {
        override val isVideo: Boolean = true
    }
}

/**
 * Saver giúp giữ nguyên ảnh/video người dùng đã chọn trong trình soạn thảo ngay cả khi
 * Activity bị thu hồi hoặc chuyển sang app khác rồi quay lại.
 */
val MediaFilterDraftSaver: Saver<MediaFilterDraft?, Any> = listSaver(
    save = { draft ->
        if (draft == null) emptyList()
        else listOf(draft.isVideo, draft.uri.toString())
    },
    restore = { saved ->
        if (saved.size < 2) null
        else {
            val isVideo = saved[0] as? Boolean ?: false
            val uri = Uri.parse(saved[1] as String)
            if (isVideo) MediaFilterDraft.Video(uri) else MediaFilterDraft.Photo(uri)
        }
    },
)

private val FilterPresets: ImmutableList<SoulLinkFilterPreset> =
    SoulLinkFilterPreset.entries.toImmutableList()

/**
 * Real-time Photo & Video Color Filter Editor:
 * - Photo: zero-latency Jetpack Compose ColorMatrix live preview (`ColorFilter.colorMatrix`).
 * - Video: real-time OpenGL preview via Media3 `ExoPlayer.setVideoEffects` (`RgbFilter` / `RgbMatrix`)
 *   before exporting with Media3 `Transformer`.
 * - Bottom horizontal thumbnail filter strip with tactile haptic feedback (`SegmentTick`).
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaFilterEditorDialog(
    draft: MediaFilterDraft,
    engine: SoulLinkEngine,
    confirmLabel: String = "Áp dụng",
    initialFilter: SoulLinkFilterPreset = SoulLinkFilterPreset.ORIGINAL,
    onDismiss: () -> Unit,
    onConfirm: (SoulLinkFilterPreset) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedFilter by remember(draft.uri) { mutableStateOf(initialFilter) }
    var previewBitmap by remember(draft.uri) { mutableStateOf<Bitmap?>(null) }
    var videoAspectRatio by remember(draft.uri) { mutableStateOf(9f / 16f) }
    var isLoadingPreview by remember(draft.uri) { mutableStateOf(!draft.isVideo) }
    var isInspectingVideo by remember(draft.uri) { mutableStateOf(draft.isVideo) }
    var videoInspectError by remember(draft.uri) { mutableStateOf<String?>(null) }

    // Load preview bitmap (photo) or fast video metadata in background without blocking ExoPlayer
    LaunchedEffect(draft.uri) {
        if (draft.isVideo) {
            isLoadingPreview = false
            isInspectingVideo = true
            val metaRes = runCatching { VideoProcessor.inspectVideoFast(context, draft.uri) }
            metaRes.onSuccess { meta ->
                if (meta.width > 0 && meta.height > 0) {
                    videoAspectRatio = (meta.width.toFloat() / meta.height.toFloat()).coerceIn(0.56f, 1.8f)
                }
                videoInspectError = null
            }.onFailure { err ->
                videoInspectError = err.message ?: "Không thể đọc tệp video đã chọn"
            }
            isInspectingVideo = false
            if (metaRes.isSuccess) {
                previewBitmap = VideoProcessor.extractThumbnailBitmap(context, draft.uri)
            }
        } else {
            isLoadingPreview = true
            isInspectingVideo = false
            previewBitmap = ImageFilterProcessor.loadPreviewBitmap(context, draft.uri)
            isLoadingPreview = false
        }
    }

    DisposableEffect(draft.uri) {
        onDispose {
            previewBitmap?.recycle()
            previewBitmap = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF000000),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            ) {
                // Top Liquid Glass Bar
                LiquidTopAppBar(
                    applyStatusBarPadding = false,
                    tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    navigationIcon = {
                        IconButton(onClick = {
                            haptics.onSegmentTick()
                            onDismiss()
                        }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng trình chỉnh sửa",
                                tint = Color.White,
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (draft.isVideo) {
                                    "Bộ lọc Video · ${selectedFilter.label}"
                                } else {
                                    "Bộ lọc Ảnh · ${selectedFilter.label}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    },
                    actions = {
                        Button(
                            onClick = {
                                haptics.onPinUnlockSuccess()
                                onConfirm(selectedFilter)
                            },
                            enabled = !isInspectingVideo && videoInspectError == null,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(confirmLabel, style = MaterialTheme.typography.labelLarge)
                        }
                    },
                )

                videoInspectError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                // Live Preview Stage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when (draft) {
                        is MediaFilterDraft.Photo -> {
                            val bmp = previewBitmap
                            if (bmp != null) {
                                val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                                val colorFilter = remember(selectedFilter) {
                                    if (selectedFilter == SoulLinkFilterPreset.ORIGINAL) {
                                        null
                                    } else {
                                        ColorFilter.colorMatrix(selectedFilter.toComposeColorMatrix())
                                    }
                                }
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "Xem trước bộ lọc ảnh",
                                    colorFilter = colorFilter,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(20.dp)),
                                )
                            } else if (isLoadingPreview) {
                                CircularProgressIndicator(color = Color.White)
                            }
                        }

                        is MediaFilterDraft.Video -> {
                            VideoLiveFilterPreviewStage(
                                videoUri = draft.uri,
                                aspectRatio = videoAspectRatio,
                                selectedFilter = selectedFilter,
                                engine = engine,
                                lifecycleOwner = lifecycleOwner,
                            )
                        }
                    }
                }

                // Bottom Horizontal Filter Thumbnail Strip
                FilterSelectorStrip(
                    thumbnailBitmap = previewBitmap,
                    selectedFilter = selectedFilter,
                    onSelectFilter = { preset ->
                        if (selectedFilter != preset) {
                            haptics.onSegmentTick()
                            selectedFilter = preset
                        }
                    },
                    onScrollTick = { haptics.onSegmentTick() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp, top = 6.dp),
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoLiveFilterPreviewStage(
    videoUri: Uri,
    aspectRatio: Float,
    selectedFilter: SoulLinkFilterPreset,
    engine: SoulLinkEngine,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    var isPlaying by remember { mutableStateOf(true) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var savedPosMs by remember(videoUri) { mutableLongStateOf(0L) }
    var playerInstance by remember { mutableStateOf<ExoPlayer?>(null) }

    // Giải phóng toàn bộ ExoPlayer & buffer khi app vào nền (ON_STOP), tạo lại mượt mà khi quay lại (ON_START)
    DisposableEffect(videoUri, selectedFilter, isAppStopped) {
        if (isAppStopped) {
            playerInstance?.let { active ->
                savedPosMs = active.currentPosition.coerceAtLeast(savedPosMs)
                active.stop()
                active.release()
            }
            playerInstance = null
            return@DisposableEffect onDispose {}
        }

        val player = VideoProcessor.createLowRamExoPlayer(context, engine).apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        val effects = listOfNotNull(selectedFilter.toMedia3Effect())
        VideoProcessor.setVideoEffectsSafely(player, effects)
        player.setMediaItem(MediaItem.fromUri(videoUri))
        if (savedPosMs > 0L) {
            player.seekTo(savedPosMs)
        }
        player.prepare()
        player.playWhenReady = isPlaying
        playerInstance = player

        onDispose {
            savedPosMs = player.currentPosition.coerceAtLeast(0L)
            player.removeListener(listener)
            player.stop()
            player.release()
            if (playerInstance === player) {
                playerInstance = null
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> playerInstance?.pause()
                Lifecycle.Event.ON_STOP -> {
                    savedPosMs = playerInstance?.currentPosition?.coerceAtLeast(0L) ?: savedPosMs
                    isAppStopped = true
                }
                Lifecycle.Event.ON_START -> {
                    isAppStopped = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black)
            .clickable {
                haptics.onSegmentTick()
                val active = playerInstance ?: return@clickable
                if (active.isPlaying) {
                    active.pause()
                } else {
                    active.play()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val activePlayer = playerInstance
        if (activePlayer != null) {
            PlayerSurface(
                player = activePlayer,
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (!isPlaying) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Phát xem trước",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp),
                )
            }
        } else {
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Pause,
                    contentDescription = "Tạm dừng",
                    tint = Color.White,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(18.dp),
                )
            }
        }
    }
}

@Composable
fun FilterSelectorStrip(
    thumbnailBitmap: Bitmap?,
    selectedFilter: SoulLinkFilterPreset,
    onSelectFilter: (SoulLinkFilterPreset) -> Unit,
    onScrollTick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val thumbImageBitmap = remember(thumbnailBitmap) { thumbnailBitmap?.asImageBitmap() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val stripMotionState = rememberLiquidGlassMotionState()
    val stripScrollConnection = rememberLiquidGlassScrollConnection(stripMotionState, scope)

    // Subtle haptic tick when user swipes horizontally across thumbnail presets
    LaunchedEffect(listState) {
        var initialized = false
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect {
                if (initialized && listState.isScrollInProgress) {
                    onScrollTick()
                }
                initialized = true
            }
    }

    LiquidGlassContainer(
        shape = RoundedCornerShape(24.dp),
        surfaceTier = LiquidGlassSurfaceTier.ELEVATED_OVERLAY,
        tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        motionState = stripMotionState,
        useBackdropBlur = false,
        contentColor = Color.White,
        modifier = modifier.padding(horizontal = 10.dp),
    ) {
        LazyRow(
            state = listState,
            modifier = Modifier.liquidGlassScrollMotion(stripScrollConnection),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = FilterPresets,
                key = { it.id },
                contentType = { "filter_thumb" },
            ) { preset ->
                val isSelected = preset == selectedFilter
                val colorFilter = remember(preset) {
                    if (preset == SoulLinkFilterPreset.ORIGINAL) {
                        null
                    } else {
                        ColorFilter.colorMatrix(preset.toComposeColorMatrix())
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .width(66.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectFilter(preset) }
                        .padding(vertical = 2.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF121216))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.22f)
                                },
                                shape = RoundedCornerShape(14.dp),
                            ),
                    ) {
                        if (thumbImageBitmap != null) {
                            Image(
                                bitmap = thumbImageBitmap,
                                contentDescription = preset.label,
                                colorFilter = colorFilter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = preset.label,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.85f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
