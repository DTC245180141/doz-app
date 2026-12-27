package com.soullink.android.ui.components

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.MediaCropAspect
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.MusicCacheManager
import com.soullink.android.ui.media.NormalizedCropRect
import com.soullink.android.ui.media.PhotoEditSpec
import com.soullink.android.ui.media.PhotoTextOverlaySpec
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.TextOverlayAlignment
import com.soullink.android.ui.media.TextOverlayFont
import com.soullink.android.ui.media.TextOverlayItem
import com.soullink.android.ui.media.TextOverlayRenderer
import com.soullink.android.ui.media.TextOverlayStyle
import com.soullink.android.ui.media.VideoEditSpec
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.LocalLiquidGlassTokens
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.liquidGlassBackdropSource
import com.soullink.android.ui.theme.glass.liquidGlassTokens
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.soullink_core.SoulLinkEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val STORY_VIDEO_MAX_TRIM_MS = 30_000L
private const val MIN_VIDEO_TRIM_MS = 1_000L

@OptIn(UnstableApi::class)
private fun createMusicPreviewExoPlayer(
    context: android.content.Context,
    handleAudioFocus: Boolean = true,
): ExoPlayer {
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()
    return ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(audioAttributes, handleAudioFocus)
    }
}

enum class MediaEditorContext {
    STORY,
    POST,
    CHAT,
}

@Immutable
sealed interface MediaEditorResult {
    data class Photo(
        val exportedFile: File,
        val exportedUri: Uri,
        val editSpec: PhotoEditSpec,
        val musicTrackId: String? = null,
        val allowDownload: Boolean = true,
    ) : MediaEditorResult

    data class Video(
        val exportedFile: File?,
        val exportedUri: Uri,
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val sizeBytes: Long,
        val thumbnailBytes: ByteArray,
        val editSpec: VideoEditSpec,
        val musicTrackId: String?,
        val isDeferredBackgroundExport: Boolean = false,
        val allowDownload: Boolean = true,
        val postKind: String = "post",
    ) : MediaEditorResult
}

private enum class PhotoToolTab(val label: String) {
    CROP_ROTATE("Xoay & Cắt"),
    FILTERS("Bộ lọc"),
    TEXT("Chèn chữ"),
}

private val NormalizedCropRectSaver: Saver<NormalizedCropRect, Any> = listSaver(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { saved ->
        if (saved.size < 4) NormalizedCropRect()
        else NormalizedCropRect(
            left = saved[0],
            top = saved[1],
            right = saved[2],
            bottom = saved[3],
        )
    },
)

private val EditorTextColors: ImmutableList<Long> = persistentListOf(
    0xFFFFFFFFL, // Trắng
    0xFF111318L, // Đen
    0xFFFF3B30L, // Đỏ
    0xFFFF6B8BL, // Hồng
    0xFFFF9500L, // Cam
    0xFFFFD166L, // Vàng
    0xFF34C759L, // Xanh lá
    0xFF2EC4B6L, // Xanh ngọc
    0xFF3A86FFL, // Xanh dương
    0xFFA0C4FFL, // Xanh nhạt
    0xFF9B5DE5L, // Tím
    0xFF8D6E63L, // Nâu
)

private val TextOverlayListSaver: Saver<List<TextOverlayItem>, Any> = listSaver(
    save = { items ->
        items.flatMap { item ->
            listOf(
                item.id,
                item.text,
                item.normalizedX,
                item.normalizedY,
                item.scale,
                item.rotationDegrees,
                item.colorArgb,
                item.font.name,
                item.style.name,
                item.alignment.name,
            )
        }
    },
    restore = { saved ->
        saved.chunked(10).mapNotNull { chunk ->
            if (chunk.size < 10) return@mapNotNull null
            TextOverlayItem(
                id = chunk[0] as? String ?: return@mapNotNull null,
                text = chunk[1] as? String ?: "",
                normalizedX = (chunk[2] as? Number)?.toFloat() ?: 0.5f,
                normalizedY = (chunk[3] as? Number)?.toFloat() ?: 0.5f,
                scale = (chunk[4] as? Number)?.toFloat() ?: 1.0f,
                rotationDegrees = (chunk[5] as? Number)?.toFloat() ?: 0f,
                colorArgb = (chunk[6] as? Number)?.toLong() ?: 0xFFFFFFFFL,
                font = runCatching { TextOverlayFont.valueOf(chunk[7] as String) }.getOrDefault(TextOverlayFont.DEFAULT),
                style = runCatching { TextOverlayStyle.valueOf(chunk[8] as String) }.getOrDefault(TextOverlayStyle.TRANSLUCENT_BOX),
                alignment = runCatching { TextOverlayAlignment.valueOf(chunk[9] as String) }.getOrDefault(TextOverlayAlignment.CENTER),
            )
        }
    },
)

private val QuickPhotoFilters: ImmutableList<SoulLinkFilterPreset> = persistentListOf(
    SoulLinkFilterPreset.ORIGINAL,
    SoulLinkFilterPreset.WARM,
    SoulLinkFilterPreset.VINTAGE,
    SoulLinkFilterPreset.BW,
    SoulLinkFilterPreset.VIVID,
    SoulLinkFilterPreset.PASTEL,
)

/**
 * Trình chỉnh sửa phương tiện (Media Editor Overlay) mượt 120Hz trước khi đăng Story / Bài viết:
 * - Ảnh: Xoay 90°, Cắt khung hình (9:16 cho Story, Gốc/1:1/4:5 cho Bài viết), Bộ lọc màu nhanh
 *   (Gốc, Ấm áp, Phim cổ điển, Đen trắng...), và Chèn chữ kéo thả vị trí tự do.
 * - Video: RangeSlider cắt đoạn (giới hạn tối đa 30s cho Story), Tắt tiếng gốc (Mute original audio),
 *   chọn Nhạc nền không bản quyền trực tiếp, bộ lọc màu nhanh, và xuất file qua Media3 Transformer phần cứng.
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaEditorOverlay(
    draft: MediaFilterDraft,
    engine: SoulLinkEngine,
    editorContext: MediaEditorContext,
    initialPhotoSpec: PhotoEditSpec? = null,
    initialVideoSpec: VideoEditSpec? = null,
    initialMusicTrackId: String? = null,
    initialAllowDownload: Boolean = true,
    initialPostKind: String = "post",
    initialCaption: String = "",
    onCaptionChange: (String) -> Unit = {},
    confirmLabel: String = when (editorContext) {
        MediaEditorContext.STORY -> "Đăng Story"
        MediaEditorContext.CHAT -> "Gửi"
        MediaEditorContext.POST -> "Xong"
    },
    onDismiss: () -> Unit,
    onConfirm: (MediaEditorResult) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val editorKey = remember(editorContext, draft.uri) {
        "${editorContext.name}:${draft.uri}"
    }
    val exportState by MediaTaskCoordinator.editorStateFlow(editorKey).collectAsState()
    var isExportingPhotoWithMusic by remember { mutableStateOf(false) }
    var photoWithMusicProgress by remember { mutableFloatStateOf(0f) }
    var photoWithMusicStage by remember { mutableStateOf<String?>(null) }
    val isExporting = exportState.isExporting || isExportingPhotoWithMusic
    val exportStage = if (isExportingPhotoWithMusic) photoWithMusicStage else exportState.exportStage
    val exportProgress = if (isExportingPhotoWithMusic) photoWithMusicProgress else exportState.exportProgress
    var inspectDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    val diagnosticError = exportState.diagnosticError ?: inspectDiagnosticError

    val latestOnConfirm by rememberUpdatedState(onConfirm)

    // Photo states: mặc định mở chế độ Cắt tự do (aspectRatio = null), bảo toàn qua rememberSaveable
    val defaultCrop = remember(initialPhotoSpec) {
        initialPhotoSpec?.cropAspect ?: MediaCropAspect.FREE
    }
    var rotationDegrees by rememberSaveable(draft.uri) {
        mutableIntStateOf(initialPhotoSpec?.rotationDegrees ?: 0)
    }
    var cropAspect by rememberSaveable(draft.uri) { mutableStateOf(defaultCrop) }
    var cropRect by rememberSaveable(draft.uri, stateSaver = NormalizedCropRectSaver) {
        mutableStateOf(initialPhotoSpec?.cropRect ?: NormalizedCropRect())
    }
    var selectedFilter by rememberSaveable(draft.uri) {
        mutableStateOf(
            if (draft.isVideo) {
                initialVideoSpec?.filter ?: SoulLinkFilterPreset.ORIGINAL
            } else {
                initialPhotoSpec?.filter ?: SoulLinkFilterPreset.ORIGINAL
            }
        )
    }
    var textOverlays by rememberSaveable(draft.uri, stateSaver = TextOverlayListSaver) {
        val initial = if (draft.isVideo) {
            initialVideoSpec?.textOverlays.orEmpty()
        } else {
            val legacy = initialPhotoSpec?.textOverlay
            if (legacy != null && legacy.text.isNotBlank()) {
                listOf(
                    TextOverlayItem(
                        text = legacy.text,
                        normalizedX = legacy.offsetXFraction,
                        normalizedY = legacy.offsetYFraction,
                        colorArgb = legacy.colorArgb,
                    )
                )
            } else {
                emptyList()
            }
        }
        mutableStateOf(initial)
    }
    var activeTextId by rememberSaveable(draft.uri) {
        mutableStateOf(textOverlays.firstOrNull()?.id)
    }
    var activePhotoTab by rememberSaveable(draft.uri) { mutableStateOf(PhotoToolTab.CROP_ROTATE) }
    var showVideoTextControls by rememberSaveable(draft.uri) { mutableStateOf(false) }

    var sourcePhotoBitmap by remember(draft.uri) { mutableStateOf<Bitmap?>(null) }
    var rotatedPhotoBitmap by remember(draft.uri) { mutableStateOf<Bitmap?>(null) }
    var transformedPhotoBitmap by remember(draft.uri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingMedia by remember(draft.uri) { mutableStateOf(!draft.isVideo) }

    // Video states (bảo toàn thông số qua rememberSaveable khi xoay/recompose)
    var isInspectingVideo by rememberSaveable(draft.uri) { mutableStateOf(draft.isVideo) }
    var videoDurationMs by rememberSaveable(draft.uri) { mutableLongStateOf(0L) }
    var videoFileSizeBytes by rememberSaveable(draft.uri) { mutableLongStateOf(0L) }
    var videoAspectRatio by rememberSaveable(draft.uri) { mutableFloatStateOf(9f / 16f) }
    var videoThumbBitmap by remember(draft.uri) { mutableStateOf<Bitmap?>(null) }
    var trimStartMs by rememberSaveable(draft.uri) {
        mutableLongStateOf(initialVideoSpec?.trimStartMs ?: 0L)
    }
    var trimEndMs by rememberSaveable(draft.uri) {
        mutableLongStateOf(initialVideoSpec?.trimEndMs ?: 0L)
    }
    var muteOriginalAudio by rememberSaveable(draft.uri) {
        mutableStateOf(initialVideoSpec?.muteOriginalAudio ?: false)
    }
    var originalVolume by rememberSaveable(draft.uri) {
        mutableFloatStateOf(
            if (initialVideoSpec?.muteOriginalAudio == true) 0f
            else (initialVideoSpec?.originalVolume ?: 1f).coerceIn(0f, 1f),
        )
    }
    var lastNonZeroOriginalVolume by rememberSaveable(draft.uri) {
        mutableFloatStateOf(
            (initialVideoSpec?.originalVolume ?: 1f).takeIf { it > 0.01f } ?: 1f,
        )
    }
    var musicVolume by rememberSaveable(draft.uri) {
        mutableFloatStateOf((initialVideoSpec?.musicVolume ?: 0.8f).coerceIn(0f, 1f))
    }
    var selectedMusicTrackId by rememberSaveable(draft.uri) {
        mutableStateOf(initialMusicTrackId)
    }
    var allowDownloadDraft by rememberSaveable(draft.uri) {
        mutableStateOf(initialAllowDownload && initialMusicTrackId.isNullOrBlank())
    }
    val hasSelectedMusic = !selectedMusicTrackId.isNullOrBlank()
    val effectiveAllowDownload = allowDownloadDraft && !hasSelectedMusic
    LaunchedEffect(hasSelectedMusic) {
        if (hasSelectedMusic) {
            allowDownloadDraft = false
        }
    }
    var showPhotoMusicSheet by rememberSaveable(draft.uri) { mutableStateOf(false) }
    var showVideoMusicSheet by rememberSaveable(draft.uri) { mutableStateOf(false) }
    var videoCaption by rememberSaveable(draft.uri) { mutableStateOf(initialCaption) }
    var isVideoPanelCollapsed by rememberSaveable(draft.uri) { mutableStateOf(false) }
    var videoPanelHeightPx by remember(draft.uri) { mutableIntStateOf(0) }
    var panelDragOffsetPx by remember(draft.uri) { mutableFloatStateOf(0f) }
    val editorScope = rememberCoroutineScope()

    LaunchedEffect(exportState.completedResult, exportState.resultConsumed) {
        val result = exportState.completedResult
        if (result != null && !exportState.resultConsumed) {
            MediaTaskCoordinator.consumeEditorExportResult(editorKey)
            val finalResult = when (result) {
                is MediaEditorResult.Photo -> {
                    val resolvedMusicId = result.musicTrackId ?: selectedMusicTrackId
                    result.copy(
                        musicTrackId = resolvedMusicId,
                        allowDownload = if (!resolvedMusicId.isNullOrBlank()) false else effectiveAllowDownload,
                    )
                }
                is MediaEditorResult.Video -> {
                    val resolvedMusicId = result.musicTrackId ?: selectedMusicTrackId
                    result.copy(
                        musicTrackId = resolvedMusicId,
                        allowDownload = if (!resolvedMusicId.isNullOrBlank()) false else effectiveAllowDownload,
                    )
                }
            }
            latestOnConfirm(finalResult)
        }
    }

    LaunchedEffect(draft.uri, draft.isVideo) {
        if (draft.isVideo) {
            // Zero-copy: mở preview ExoPlayer ngay lập tức, chạy inspectVideoFast bất đồng bộ ở background
            isLoadingMedia = false
            isInspectingVideo = true
            runCatching {
                VideoProcessor.inspectVideoFast(context, draft.uri)
            }.onSuccess { meta ->
                if (meta.width > 0 && meta.height > 0) {
                    videoAspectRatio = (meta.width.toFloat() / meta.height.toFloat()).coerceIn(0.45f, 1.85f)
                }
                val totalMs = meta.durationMs.coerceAtLeast(0L)
                videoDurationMs = totalMs
                videoFileSizeBytes = meta.fileSizeBytes
                val maxAllowed = if (editorContext == MediaEditorContext.STORY && totalMs > STORY_VIDEO_MAX_TRIM_MS) {
                    STORY_VIDEO_MAX_TRIM_MS
                } else {
                    totalMs
                }
                if (trimEndMs <= trimStartMs || trimEndMs > totalMs) {
                    trimStartMs = 0L
                    trimEndMs = maxAllowed
                } else if (editorContext == MediaEditorContext.STORY && (trimEndMs - trimStartMs) > STORY_VIDEO_MAX_TRIM_MS) {
                    trimEndMs = (trimStartMs + STORY_VIDEO_MAX_TRIM_MS).coerceAtMost(totalMs)
                }
                inspectDiagnosticError = null
            }.onFailure { err ->
                inspectDiagnosticError = err.toDiagnosticError(
                    featureName = "Media_Editor",
                    endpointOrSource = "VideoProcessor.inspectVideoFast",
                )
            }
            isInspectingVideo = false
        } else {
            isLoadingMedia = true
            sourcePhotoBitmap = ImageFilterProcessor.loadPreviewBitmap(context, draft.uri, maxDimension = 1280)
            isLoadingMedia = false
        }
    }

    // Cập nhật bitmap đã xoay cho khung cắt trực tiếp
    LaunchedEffect(sourcePhotoBitmap, rotationDegrees) {
        val src = sourcePhotoBitmap ?: return@LaunchedEffect
        val prevRot = rotatedPhotoBitmap
        val nextRot = ImageFilterProcessor.rotatePhotoForPreview(
            source = src,
            rotationDegrees = rotationDegrees,
        )
        rotatedPhotoBitmap = nextRot
        if (prevRot != null && prevRot !== src && prevRot !== nextRot && prevRot !== transformedPhotoBitmap) {
            prevRot.recycle()
        }
    }

    // Recompute transformed preview bitmap (sau khi cắt) khi chuyển sang tab Bộ lọc / Chèn chữ hoặc đổi tham số
    LaunchedEffect(sourcePhotoBitmap, rotationDegrees, cropAspect, cropRect, activePhotoTab) {
        if (activePhotoTab == PhotoToolTab.CROP_ROTATE && transformedPhotoBitmap != null) {
            return@LaunchedEffect
        }
        val src = sourcePhotoBitmap ?: return@LaunchedEffect
        val prev = transformedPhotoBitmap
        val next = ImageFilterProcessor.applyPhotoTransformForPreview(
            source = src,
            rotationDegrees = rotationDegrees,
            cropAspect = cropAspect,
            cropRect = cropRect,
        )
        transformedPhotoBitmap = next
        if (prev != null && prev !== src && prev !== next && prev !== rotatedPhotoBitmap) {
            prev.recycle()
        }
    }

    DisposableEffect(draft.uri) {
        onDispose {
            val src = sourcePhotoBitmap
            val rot = rotatedPhotoBitmap
            val trans = transformedPhotoBitmap
            if (trans != null && trans !== src && trans !== rot) trans.recycle()
            if (rot != null && rot !== src) rot.recycle()
            src?.recycle()
            videoThumbBitmap?.recycle()
            sourcePhotoBitmap = null
            rotatedPhotoBitmap = null
            transformedPhotoBitmap = null
            videoThumbBitmap = null
        }
    }

    // Live Music preview player khi chỉnh sửa Ảnh có chọn nhạc nền (Story Ảnh / Chỉnh sửa Ảnh)
    var photoPreviewStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner, draft.isVideo) {
        if (draft.isVideo) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> photoPreviewStopped = true
                Lifecycle.Event.ON_START -> photoPreviewStopped = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var resolvedPhotoMusicUri by remember(selectedMusicTrackId, draft.isVideo) {
        mutableStateOf<Uri?>(null)
    }
    LaunchedEffect(selectedMusicTrackId, draft.isVideo) {
        if (draft.isVideo) {
            resolvedPhotoMusicUri = null
            return@LaunchedEffect
        }
        val track = RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)
        if (track == null) {
            resolvedPhotoMusicUri = null
            return@LaunchedEffect
        }
        MusicCacheManager.deleteCorruptCacheIfPresent(context, track.id)
        val cached = MusicCacheManager.getCachedUriIfPresent(context, track.id)
        resolvedPhotoMusicUri = when {
            cached != null -> cached
            track.streamUrl.isNotBlank() -> runCatching {
                MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
            }.onFailure { err ->
                Log.w("MediaEditorMusic", "Không tải được nhạc nền ${track.id}: ${err.message}")
            }.getOrNull()
            track.rawResId != 0 -> RawResourceDataSource.buildRawResourceUri(track.rawResId)
            else -> null
        }
    }

    DisposableEffect(draft.isVideo, resolvedPhotoMusicUri, photoPreviewStopped, isExporting, showPhotoMusicSheet) {
        val uri = resolvedPhotoMusicUri
        if (draft.isVideo || uri == null || photoPreviewStopped || isExporting || showPhotoMusicSheet) {
            return@DisposableEffect onDispose {}
        }
        val player = createMusicPreviewExoPlayer(context, handleAudioFocus = true).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1.0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("MediaEditorMusic", "Lỗi phát nhạc nền [${uri.toString().substringBefore('?')}] (${error.errorCodeName}): ${error.message}", error)
                }
            })
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
            play()
        }
        onDispose {
            player.stop()
            player.release()
        }
    }

    fun addOrSelectEmptyTextOverlay() {
        val existingEmpty = textOverlays.firstOrNull { it.text.isBlank() }
        if (existingEmpty != null) {
            activeTextId = existingEmpty.id
        } else {
            val next = TextOverlayItem(
                normalizedX = 0.5f,
                normalizedY = (0.5f + (textOverlays.size % 3 - 1) * 0.1f).coerceIn(0.15f, 0.85f),
            )
            textOverlays = textOverlays + next
            activeTextId = next.id
        }
    }

    fun updateTextOverlay(id: String, transform: (TextOverlayItem) -> TextOverlayItem) {
        textOverlays = textOverlays.map { item -> if (item.id == id) transform(item) else item }
    }

    fun removeTextOverlay(id: String) {
        val nextList = textOverlays.filterNot { it.id == id }
        textOverlays = nextList
        if (activeTextId == id) {
            activeTextId = nextList.lastOrNull()?.id
        }
    }

    var lastConfirmClickElapsedMs by remember { mutableStateOf(0L) }
    fun confirmAndExport() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastConfirmClickElapsedMs < 600L) return
        if (isExporting) return
        lastConfirmClickElapsedMs = now
        inspectDiagnosticError = null
        val activeTextOverlays = textOverlays.filter { it.text.isNotBlank() }
        if (!draft.isVideo) {
            val firstText = activeTextOverlays.firstOrNull()
            val spec = PhotoEditSpec(
                rotationDegrees = rotationDegrees,
                cropAspect = cropAspect,
                cropRect = cropRect,
                filter = selectedFilter,
                textOverlay = if (firstText != null) {
                    PhotoTextOverlaySpec(
                        text = firstText.text.trim(),
                        colorArgb = firstText.colorArgb,
                        offsetXFraction = firstText.normalizedX,
                        offsetYFraction = firstText.normalizedY,
                    )
                } else {
                    PhotoTextOverlaySpec()
                },
            )
            val chosenTrack = RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)
            if ((editorContext == MediaEditorContext.POST || editorContext == MediaEditorContext.STORY) && chosenTrack != null) {
                isExportingPhotoWithMusic = true
                photoWithMusicProgress = 0f
                photoWithMusicStage = "Đang chuẩn bị ảnh & nhạc..."
                editorScope.launch {
                    val appContext = context.applicationContext
                    var tempPhotoFile: File? = null
                    try {
                        val renderedFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val baseBmp = ImageFilterProcessor.loadPreviewBitmap(appContext, draft.uri, maxDimension = 1440)
                                ?.takeIf { !it.isRecycled }
                                ?: error("Không thể đọc dữ liệu ảnh để ghép nhạc")
                            var transformed: Bitmap? = null
                            var filtered: Bitmap? = null
                            var mutableBmp: Bitmap? = null
                            try {
                                transformed = ImageFilterProcessor.applyPhotoTransformForPreview(
                                    source = baseBmp,
                                    rotationDegrees = spec.rotationDegrees,
                                    cropAspect = spec.cropAspect,
                                    cropRect = spec.cropRect,
                                )
                                filtered = if (spec.filter == SoulLinkFilterPreset.ORIGINAL) {
                                    transformed
                                } else {
                                    ImageFilterProcessor.applyColorMatrixToBitmap(transformed, spec.filter)
                                }
                                mutableBmp = filtered.copy(Bitmap.Config.ARGB_8888, true)
                                if (activeTextOverlays.isNotEmpty()) {
                                    val canvas = android.graphics.Canvas(mutableBmp)
                                    TextOverlayRenderer.drawOverlaysOnCanvas(
                                        canvas = canvas,
                                        targetWidth = mutableBmp.width,
                                        targetHeight = mutableBmp.height,
                                        overlays = activeTextOverlays,
                                    )
                                }
                                val outDir = VideoProcessor.getTranscodeOutDir(appContext)
                                val jpgFile = File(outDir, "edited_photo_${java.util.UUID.randomUUID()}.jpg")
                                tempPhotoFile = jpgFile
                                jpgFile.outputStream().use { out ->
                                    mutableBmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                }
                                jpgFile
                            } finally {
                                if (mutableBmp != null && mutableBmp !== filtered && !mutableBmp.isRecycled) mutableBmp.recycle()
                                if (filtered != null && filtered !== transformed && !filtered.isRecycled) filtered.recycle()
                                if (transformed != null && transformed !== baseBmp && !transformed.isRecycled) transformed.recycle()
                                if (!baseBmp.isRecycled) baseBmp.recycle()
                            }
                        }
                        tempPhotoFile = renderedFile

                        val musicUri = MusicCacheManager.getCachedUriIfPresent(context, chosenTrack.id)
                            ?: if (chosenTrack.streamUrl.isNotBlank()) {
                                MusicCacheManager.getOrDownloadTrack(context, chosenTrack.id, chosenTrack.streamUrl, engine)
                            } else if (chosenTrack.rawResId != 0) {
                                RawResourceDataSource.buildRawResourceUri(chosenTrack.rawResId)
                            } else {
                                error("Không tìm thấy nguồn nhạc cho bài ${chosenTrack.title}")
                            }

                        val prepared = VideoProcessor.exportPhotoWithMusicToMp4(
                            context = context,
                            imageUri = Uri.fromFile(renderedFile),
                            musicUri = musicUri,
                            durationMs = 15_000L,
                            engine = engine,
                            onStageChange = { stage -> photoWithMusicStage = stage },
                            onProgress = { p -> photoWithMusicProgress = p },
                        )
                        isExportingPhotoWithMusic = false
                        haptics.onPinUnlockSuccess()
                        latestOnConfirm(
                            MediaEditorResult.Video(
                                exportedFile = prepared.file,
                                exportedUri = prepared.sourceUri,
                                width = prepared.width,
                                height = prepared.height,
                                durationMs = prepared.durationMs,
                                sizeBytes = prepared.sizeBytes,
                                thumbnailBytes = prepared.thumbnailBytes,
                                editSpec = VideoEditSpec(
                                    musicTrackRawResId = chosenTrack.rawResId.takeIf { it != 0 },
                                    musicTrackUri = musicUri.toString(),
                                    filter = spec.filter,
                                ),
                                musicTrackId = chosenTrack.id,
                                isDeferredBackgroundExport = false,
                                allowDownload = false,
                            )
                        )
                    } catch (err: Throwable) {
                        isExportingPhotoWithMusic = false
                        haptics.onPinUnlockError()
                        val reason = err.message?.takeIf { it.isNotBlank() }
                            ?: err.cause?.message
                            ?: "Lỗi xuất video từ ảnh & nhạc"
                        android.widget.Toast.makeText(
                            context,
                            "Không thể xuất ảnh ghép nhạc: $reason",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                        inspectDiagnosticError = err.toDiagnosticError(
                            featureName = "Photo_Music_Export",
                            endpointOrSource = "VideoProcessor.exportPhotoWithMusicToMp4",
                        )
                    } finally {
                        VideoProcessor.cleanupTranscodeTempFile(tempPhotoFile)
                    }
                }
                return
            }

            if (activeTextOverlays.isNotEmpty()) {
                isExportingPhotoWithMusic = true
                photoWithMusicProgress = 0f
                photoWithMusicStage = "Đang lưu lớp chữ lên ảnh..."
                editorScope.launch {
                    val appContext = context.applicationContext
                    var tempPhotoFile: File? = null
                    var handedOffToExport = false
                    try {
                        val renderedFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val baseBmp = ImageFilterProcessor.loadPreviewBitmap(appContext, draft.uri, maxDimension = 1440)
                                ?.takeIf { !it.isRecycled }
                                ?: error("Không thể đọc dữ liệu ảnh")
                            var transformed: Bitmap? = null
                            var filtered: Bitmap? = null
                            var mutableBmp: Bitmap? = null
                            try {
                                transformed = ImageFilterProcessor.applyPhotoTransformForPreview(
                                    source = baseBmp,
                                    rotationDegrees = spec.rotationDegrees,
                                    cropAspect = spec.cropAspect,
                                    cropRect = spec.cropRect,
                                )
                                filtered = if (spec.filter == SoulLinkFilterPreset.ORIGINAL) {
                                    transformed
                                } else {
                                    ImageFilterProcessor.applyColorMatrixToBitmap(transformed, spec.filter)
                                }
                                mutableBmp = filtered.copy(Bitmap.Config.ARGB_8888, true)
                                val canvas = android.graphics.Canvas(mutableBmp)
                                TextOverlayRenderer.drawOverlaysOnCanvas(
                                    canvas = canvas,
                                    targetWidth = mutableBmp.width,
                                    targetHeight = mutableBmp.height,
                                    overlays = activeTextOverlays,
                                )
                                val outDir = VideoProcessor.getTranscodeOutDir(appContext)
                                val jpgFile = File(outDir, "edited_photo_${java.util.UUID.randomUUID()}.jpg")
                                tempPhotoFile = jpgFile
                                jpgFile.outputStream().use { out ->
                                    mutableBmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                }
                                jpgFile
                            } finally {
                                if (mutableBmp != null && mutableBmp !== filtered && !mutableBmp.isRecycled) mutableBmp.recycle()
                                if (filtered != null && filtered !== transformed && !filtered.isRecycled) filtered.recycle()
                                if (transformed != null && transformed !== baseBmp && !transformed.isRecycled) transformed.recycle()
                                if (!baseBmp.isRecycled) baseBmp.recycle()
                            }
                        }
                        tempPhotoFile = renderedFile
                        isExportingPhotoWithMusic = false
                        handedOffToExport = true
                        MediaTaskCoordinator.startEditorExport(
                            context = appContext,
                            editorKey = editorKey,
                            isVideo = false,
                            sourceUri = Uri.fromFile(renderedFile),
                            photoSpec = PhotoEditSpec(),
                            videoSpec = null,
                            musicTrackId = chosenTrack?.id,
                            onCompletedHaptic = {
                                VideoProcessor.cleanupTranscodeTempFile(renderedFile)
                                haptics.onPinUnlockSuccess()
                            },
                            onFailedHaptic = {
                                VideoProcessor.cleanupTranscodeTempFile(renderedFile)
                                haptics.onPinUnlockError()
                            },
                        )
                    } catch (err: Throwable) {
                        isExportingPhotoWithMusic = false
                        haptics.onPinUnlockError()
                        inspectDiagnosticError = err.toDiagnosticError(
                            featureName = "Photo_Text_Export",
                            endpointOrSource = "TextOverlayRenderer",
                        )
                    } finally {
                        if (!handedOffToExport) {
                            VideoProcessor.cleanupTranscodeTempFile(tempPhotoFile)
                        }
                    }
                }
            } else {
                MediaTaskCoordinator.startEditorExport(
                    context = context,
                    editorKey = editorKey,
                    isVideo = false,
                    sourceUri = draft.uri,
                    photoSpec = spec,
                    videoSpec = null,
                    musicTrackId = chosenTrack?.id,
                    onCompletedHaptic = { haptics.onPinUnlockSuccess() },
                    onFailedHaptic = { haptics.onPinUnlockError() },
                )
            }
        } else {
            val track = RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)
            val cachedMusicUri = track?.let {
                MusicCacheManager.getCachedUriIfPresent(context, it.id)?.toString()
                    ?: it.streamUrl.takeIf { url -> url.isNotBlank() }?.let { url ->
                        MusicCacheManager.resolveStreamUrl(url, engine)
                    }
            }
            val spec = VideoEditSpec(
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                muteOriginalAudio = muteOriginalAudio,
                musicTrackRawResId = track?.rawResId?.takeIf { it != 0 && cachedMusicUri == null },
                musicTrackUri = cachedMusicUri,
                filter = selectedFilter,
                textOverlays = activeTextOverlays,
            )
            if (editorContext != MediaEditorContext.CHAT) {
                val trimmedDurationMs = if (trimEndMs > trimStartMs) {
                    (trimEndMs - trimStartMs).coerceAtLeast(1L)
                } else {
                    videoDurationMs
                }
                haptics.onPinUnlockSuccess()
                latestOnConfirm(
                    MediaEditorResult.Video(
                        exportedFile = null,
                        exportedUri = draft.uri,
                        width = 0,
                        height = 0,
                        durationMs = trimmedDurationMs,
                        sizeBytes = videoFileSizeBytes,
                        thumbnailBytes = ByteArray(0),
                        editSpec = spec,
                        musicTrackId = track?.id,
                        isDeferredBackgroundExport = true,
                        allowDownload = effectiveAllowDownload,
                        postKind = initialPostKind,
                    )
                )
            } else {
                MediaTaskCoordinator.startEditorExport(
                    context = context,
                    editorKey = editorKey,
                    isVideo = true,
                    sourceUri = draft.uri,
                    photoSpec = null,
                    videoSpec = spec,
                    musicTrackId = track?.id,
                    onCompletedHaptic = { haptics.onPinUnlockSuccess() },
                    onFailedHaptic = { haptics.onPinUnlockError() },
                )
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!isExporting) {
                MediaTaskCoordinator.clearEditorExportState(editorKey)
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val editorBackdropState = rememberLiquidGlassBackdropState()
        val editorMotionState = rememberLiquidGlassMotionState()
        val darkEditorTokens = remember { liquidGlassTokens(isDark = true) }

        CompositionLocalProvider(
            LocalLiquidGlassDarkTheme provides true,
            LocalLiquidGlassTokens provides darkEditorTokens,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF090B10),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Stage làm nguồn backdrop cho TopBar & BottomBar kính lỏng (26.dp blur)
                    val density = LocalDensity.current
                    val measuredVideoPanelDp = if (videoPanelHeightPx > 0) {
                        with(density) { videoPanelHeightPx.toDp() }
                    } else {
                        280.dp
                    }
                    val dragReductionDp = with(density) { panelDragOffsetPx.coerceAtLeast(0f).toDp() }
                    val targetStageBottomPadding = if (draft.isVideo) {
                        if (isVideoPanelCollapsed) {
                            72.dp
                        } else {
                            (measuredVideoPanelDp - dragReductionDp + 8.dp).coerceAtLeast(72.dp)
                        }
                    } else {
                        148.dp
                    }
                    val stageBottomPadding by animateDpAsState(
                        targetValue = targetStageBottomPadding,
                        animationSpec = tween(durationMillis = if (panelDragOffsetPx > 0f) 0 else 280),
                        label = "stageBottomPadding",
                    )
                    val stageClickModifier = if (draft.isVideo) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.onSegmentTick()
                            isVideoPanelCollapsed = !isVideoPanelCollapsed
                        }
                    } else {
                        Modifier
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlassBackdropSource(editorBackdropState)
                            .background(Color(0xFF090B10))
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .imePadding()
                            .then(stageClickModifier)
                            .padding(top = 68.dp, bottom = stageBottomPadding, start = 14.dp, end = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isLoadingMedia) {
                            MeyinLoadingIndicator(color = Color.White)
                        } else if (!draft.isVideo) {
                            PhotoEditorCanvasStage(
                                isCropMode = activePhotoTab == PhotoToolTab.CROP_ROTATE,
                                rotatedBitmap = rotatedPhotoBitmap,
                                transformedBitmap = transformedPhotoBitmap,
                                cropAspect = cropAspect,
                                cropRect = cropRect,
                                onCropRectChange = { cropRect = it },
                                filter = selectedFilter,
                                textOverlays = textOverlays,
                                activeTextId = activeTextId,
                                isTextEditingActive = activePhotoTab == PhotoToolTab.TEXT,
                                onSelectText = { id ->
                                    activeTextId = id
                                    activePhotoTab = PhotoToolTab.TEXT
                                },
                                onTransformText = { id, nx, ny, nextScale, nextRot ->
                                    updateTextOverlay(id) { item ->
                                        item.copy(
                                            normalizedX = nx,
                                            normalizedY = ny,
                                            scale = nextScale,
                                            rotationDegrees = nextRot,
                                        )
                                    }
                                },
                            )
                        } else {
                            VideoEditorPreviewStage(
                                videoUri = draft.uri,
                                aspectRatio = videoAspectRatio,
                                selectedFilter = selectedFilter,
                                trimStartMs = trimStartMs,
                                trimEndMs = trimEndMs,
                                muteOriginalAudio = muteOriginalAudio,
                                originalVolume = originalVolume,
                                musicVolume = musicVolume,
                                selectedMusicTrackId = selectedMusicTrackId,
                                isExporting = isExporting,
                                isMusicSheetOpen = showVideoMusicSheet,
                                engine = engine,
                                lifecycleOwner = lifecycleOwner,
                                textOverlays = textOverlays,
                                activeTextId = activeTextId,
                                isTextEditingActive = showVideoTextControls,
                                onSelectText = { id ->
                                    activeTextId = id
                                    showVideoTextControls = true
                                },
                                onTransformText = { id, nx, ny, nextScale, nextRot ->
                                    updateTextOverlay(id) { item ->
                                        item.copy(
                                            normalizedX = nx,
                                            normalizedY = ny,
                                            scale = nextScale,
                                            rotationDegrees = nextRot,
                                        )
                                    }
                                },
                            )
                        }
                    }

                    ProvideLiquidGlassBackdrop(editorBackdropState) {
                        // Top Action Bar phẳng Material 3 nổi cố định ở trên cùng
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth(),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier.clickable(enabled = !isExporting) {
                                            haptics.onSegmentTick()
                                            MediaTaskCoordinator.clearEditorExportState(editorKey)
                                            onDismiss()
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                                contentDescription = "Quay lại",
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = "Quay lại",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }

                                    Text(
                                        text = when {
                                            draft.isVideo && editorContext == MediaEditorContext.STORY -> "Story Video"
                                            draft.isVideo -> "Chỉnh sửa Video"
                                            editorContext == MediaEditorContext.STORY -> "Story Ảnh"
                                            else -> "Chỉnh sửa Ảnh"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                    )

                                    val primaryAccent = LocalCouplePalette.current.heartColor
                                    Button(
                                        onClick = ::confirmAndExport,
                                        enabled = !isExporting && !isLoadingMedia && !isInspectingVideo && diagnosticError == null,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = primaryAccent,
                                            contentColor = Color.White,
                                            disabledContainerColor = primaryAccent.copy(alpha = 0.40f),
                                            disabledContentColor = Color.White.copy(alpha = 0.68f),
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                    ) {
                                        if (isExporting) {
                                            MeyinLoadingIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Đang xuất...",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (editorContext == MediaEditorContext.STORY) {
                                                    Icons.AutoMirrored.Filled.Send
                                                } else {
                                                    Icons.Default.Check
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = confirmLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            if (isExporting) {
                                val pct = (exportProgress * 100f).roundToInt().coerceIn(0, 100)
                                val label = if (draft.isVideo || isExportingPhotoWithMusic) {
                                    "Đang xử lý video ($pct%)... Vui lòng không thoát ứng dụng"
                                } else {
                                    exportStage ?: "Đang xử lý... Vui lòng không thoát ứng dụng"
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }

                            InlineErrorDiagnosticText(
                                error = diagnosticError,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }

                        // Bottom Tool Controls phẳng Material 3 tương phản cao Light/Dark
                        if (!draft.isVideo) {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .imePadding(),
                        ) {
                                PhotoEditorControlsPanel(
                                    activeTab = activePhotoTab,
                                    onSelectTab = { tab ->
                                        haptics.onSegmentTick()
                                        activePhotoTab = tab
                                        if (tab == PhotoToolTab.TEXT && textOverlays.isEmpty()) {
                                            addOrSelectEmptyTextOverlay()
                                        }
                                    },
                                    cropAspect = cropAspect,
                                    isCropped = !cropRect.isFullImage,
                                    onRotate90 = {
                                        haptics.onSegmentTick()
                                        rotationDegrees = (rotationDegrees + 90) % 360
                                        cropRect = ImageFilterProcessor.rotateNormalizedCropRectCw90(cropRect)
                                    },
                                    onSelectCrop = { aspect ->
                                        haptics.onSegmentTick()
                                        cropAspect = aspect
                                        if (aspect.ratio != null) {
                                            val rotBmp = rotatedPhotoBitmap
                                            if (rotBmp != null) {
                                                cropRect = ImageFilterProcessor.computeInitialCropRectForAspect(
                                                    imageWidth = rotBmp.width,
                                                    imageHeight = rotBmp.height,
                                                    cropAspect = aspect,
                                                )
                                            }
                                        }
                                    },
                                    onResetCrop = {
                                        haptics.onSegmentTick()
                                        cropAspect = MediaCropAspect.FREE
                                        cropRect = NormalizedCropRect()
                                    },
                                    thumbnailBitmap = transformedPhotoBitmap ?: rotatedPhotoBitmap ?: sourcePhotoBitmap,
                                    selectedFilter = selectedFilter,
                                    onSelectFilter = { preset ->
                                        haptics.onSegmentTick()
                                        selectedFilter = preset
                                    },
                                    textOverlays = textOverlays,
                                    activeTextId = activeTextId,
                                    onSelectTextId = { activeTextId = it },
                                    onAddTextOverlay = {
                                        haptics.onSegmentTick()
                                        addOrSelectEmptyTextOverlay()
                                    },
                                    onUpdateTextOverlay = ::updateTextOverlay,
                                    onRemoveTextOverlay = { id ->
                                        haptics.onSegmentTick()
                                        removeTextOverlay(id)
                                    },
                                    onScrollTick = { haptics.onSegmentTick() },
                                    showMusicButton = editorContext == MediaEditorContext.STORY || editorContext == MediaEditorContext.POST,
                                    selectedMusicTrackTitle = RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)?.title,
                                    onOpenMusicPicker = {
                                        haptics.onSegmentTick()
                                        showPhotoMusicSheet = true
                                    },
                                    showAllowDownloadSwitch = editorContext == MediaEditorContext.POST,
                                    allowDownload = effectiveAllowDownload,
                                    hasSelectedMusic = hasSelectedMusic,
                                    onToggleAllowDownload = { next ->
                                        haptics.onSegmentTick()
                                        allowDownloadDraft = next
                                    },
                                )
                        }
                        } else {
                            val collapseThresholdPx = with(density) { 80.dp.toPx() }
                            val expandThresholdPx = with(density) { 28.dp.toPx() }
                            AnimatedVisibility(
                                visible = !isVideoPanelCollapsed,
                                enter = slideInVertically(tween(280)) { it } + fadeIn(tween(220)),
                                exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(180)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .imePadding(),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onSizeChanged { size ->
                                            if (size.height > 0 && !isVideoPanelCollapsed) {
                                                videoPanelHeightPx = size.height
                                            }
                                        }
                                        .graphicsLayer {
                                            translationY = panelDragOffsetPx.coerceAtLeast(0f)
                                        },
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        // Thanh kéo & nút thu gọn bảng điều khiển video (hỗ trợ cả vuốt xuống lẫn bấm)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .pointerInput(Unit) {
                                                    detectVerticalDragGestures(
                                                        onDragEnd = {
                                                            if (panelDragOffsetPx > collapseThresholdPx) {
                                                                haptics.onSegmentTick()
                                                                isVideoPanelCollapsed = true
                                                            }
                                                            panelDragOffsetPx = 0f
                                                        },
                                                        onDragCancel = {
                                                            panelDragOffsetPx = 0f
                                                        },
                                                        onVerticalDrag = { change, dragAmount ->
                                                            change.consume()
                                                            panelDragOffsetPx = (panelDragOffsetPx + dragAmount).coerceAtLeast(0f)
                                                        },
                                                    )
                                                }
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) {
                                                    haptics.onSegmentTick()
                                                    panelDragOffsetPx = 0f
                                                    isVideoPanelCollapsed = true
                                                }
                                                .padding(top = 10.dp, bottom = 6.dp, start = 14.dp, end = 14.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .width(40.dp)
                                                    .height(4.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                                    ),
                                            )
                                            Icon(
                                                imageVector = Icons.Default.KeyboardArrowDown,
                                                contentDescription = "Thu gọn bảng chỉnh sửa",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .align(Alignment.CenterEnd)
                                                    .size(20.dp),
                                            )
                                        }
                                        VideoEditorControlsPanel(
                                    engine = engine,
                                    editorContext = editorContext,
                                    videoCaption = videoCaption,
                                    onVideoCaptionChange = { next ->
                                        videoCaption = next
                                        onCaptionChange(next)
                                    },
                                    durationMs = videoDurationMs,
                                    fileSizeBytes = videoFileSizeBytes,
                                    isInspecting = isInspectingVideo,
                                    trimStartMs = trimStartMs,
                                    trimEndMs = trimEndMs,
                                    onTrimChanged = { nextStart, nextEnd ->
                                        trimStartMs = nextStart
                                        trimEndMs = nextEnd
                                    },
                                    muteOriginalAudio = muteOriginalAudio,
                                    onToggleMuteOriginal = {
                                        haptics.onSegmentTick()
                                        val nextMuted = !muteOriginalAudio
                                        muteOriginalAudio = nextMuted
                                        if (nextMuted) {
                                            if (originalVolume > 0.01f) {
                                                lastNonZeroOriginalVolume = originalVolume
                                            }
                                            originalVolume = 0f
                                        } else {
                                            originalVolume = lastNonZeroOriginalVolume.coerceIn(0.1f, 1f)
                                        }
                                    },
                                    originalVolume = originalVolume,
                                    onOriginalVolumeChange = { vol ->
                                        val clamped = vol.coerceIn(0f, 1f)
                                        originalVolume = clamped
                                        if (clamped > 0.01f) {
                                            lastNonZeroOriginalVolume = clamped
                                            if (muteOriginalAudio) muteOriginalAudio = false
                                        } else {
                                            if (!muteOriginalAudio) muteOriginalAudio = true
                                        }
                                    },
                                    musicVolume = musicVolume,
                                    onMusicVolumeChange = { vol ->
                                        musicVolume = vol.coerceIn(0f, 1f)
                                    },
                                    selectedMusicTrackId = selectedMusicTrackId,
                                    onSelectMusicTrack = { trackId ->
                                        haptics.onSegmentTick()
                                        selectedMusicTrackId = trackId
                                    },
                                    selectedFilter = selectedFilter,
                                    onSelectFilter = { preset ->
                                        haptics.onSegmentTick()
                                        selectedFilter = preset
                                    },
                                    showTextControls = showVideoTextControls,
                                    onToggleTextControls = {
                                        haptics.onSegmentTick()
                                        showVideoTextControls = !showVideoTextControls
                                        if (showVideoTextControls && textOverlays.isEmpty()) {
                                            addOrSelectEmptyTextOverlay()
                                        }
                                    },
                                    textOverlays = textOverlays,
                                    activeTextId = activeTextId,
                                    onSelectTextId = { activeTextId = it },
                                    onAddTextOverlay = {
                                        haptics.onSegmentTick()
                                        addOrSelectEmptyTextOverlay()
                                    },
                                    onUpdateTextOverlay = ::updateTextOverlay,
                                    onRemoveTextOverlay = { id ->
                                        haptics.onSegmentTick()
                                        removeTextOverlay(id)
                                    },
                                    onOpenMusicLibrarySheet = {
                                        haptics.onSegmentTick()
                                        showVideoMusicSheet = true
                                    },
                                    showAllowDownloadSwitch = editorContext == MediaEditorContext.POST,
                                    allowDownload = effectiveAllowDownload,
                                    onToggleAllowDownload = { next ->
                                        haptics.onSegmentTick()
                                        allowDownloadDraft = next
                                    },
                                    enabled = !isExporting,
                                )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isVideoPanelCollapsed,
                                enter = slideInVertically(tween(240)) { it } + fadeIn(tween(200)),
                                exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(150)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 14.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shadowElevation = 6.dp,
                                    modifier = Modifier
                                        .pointerInput(Unit) {
                                            var totalUpDrag = 0f
                                            detectVerticalDragGestures(
                                                onDragStart = { totalUpDrag = 0f },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    if (dragAmount < 0f) {
                                                        totalUpDrag += -dragAmount
                                                        if (totalUpDrag > expandThresholdPx) {
                                                            haptics.onSegmentTick()
                                                            panelDragOffsetPx = 0f
                                                            isVideoPanelCollapsed = false
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                        .clickable {
                                            haptics.onSegmentTick()
                                            panelDragOffsetPx = 0f
                                            isVideoPanelCollapsed = false
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "Chỉnh sửa",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = "Mở bảng chỉnh sửa",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

    if ((showPhotoMusicSheet && !draft.isVideo) || (showVideoMusicSheet && draft.isVideo)) {
        EditorMusicLibrarySheet(
            engine = engine,
            selectedTrackId = selectedMusicTrackId,
            onSelectTrack = { track ->
                selectedMusicTrackId = track?.id
                showPhotoMusicSheet = false
                showVideoMusicSheet = false
            },
            onDismiss = {
                showPhotoMusicSheet = false
                showVideoMusicSheet = false
            },
        )
    }
}

private enum class CropDragTarget {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    MOVE,
}

@Composable
private fun PhotoEditorCanvasStage(
    isCropMode: Boolean,
    rotatedBitmap: Bitmap?,
    transformedBitmap: Bitmap?,
    cropAspect: MediaCropAspect,
    cropRect: NormalizedCropRect,
    onCropRectChange: (NormalizedCropRect) -> Unit,
    filter: SoulLinkFilterPreset,
    textOverlays: List<TextOverlayItem>,
    activeTextId: String?,
    isTextEditingActive: Boolean,
    onSelectText: (String) -> Unit,
    onTransformText: (id: String, normalizedX: Float, normalizedY: Float, scale: Float, rotationDegrees: Float) -> Unit,
) {
    if (isCropMode) {
        val rotBmp = rotatedBitmap ?: return
        FreeformCropPhotoStage(
            bitmap = rotBmp,
            cropAspect = cropAspect,
            cropRect = cropRect,
            onCropRectChange = onCropRectChange,
            filter = filter,
        )
        return
    }

    val bitmap = transformedBitmap ?: rotatedBitmap ?: return
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val colorFilter = remember(filter) {
        if (filter == SoulLinkFilterPreset.ORIGINAL) {
            null
        } else {
            ColorFilter.colorMatrix(filter.toComposeColorMatrix())
        }
    }
    val bmpW = bitmap.width.coerceAtLeast(1).toFloat()
    val bmpH = bitmap.height.coerceAtLeast(1).toFloat()

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val availW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val availH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val fitScale = minOf(availW / bmpW, availH / bmpH)
        val stageW = (bmpW * fitScale).coerceAtLeast(1f)
        val stageH = (bmpH * fitScale).coerceAtLeast(1f)
        val stageWDp = with(density) { stageW.toDp() }
        val stageHDp = with(density) { stageH.toDp() }

        Box(
            modifier = Modifier
                .size(stageWDp, stageHDp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Xem trước chỉnh sửa ảnh",
                colorFilter = colorFilter,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )

            InteractiveTextOverlayLayer(
                stageWidthPx = stageW,
                stageHeightPx = stageH,
                textOverlays = textOverlays,
                activeTextId = activeTextId,
                isTextEditingActive = isTextEditingActive,
                onSelectText = onSelectText,
                onTransformText = onTransformText,
            )
        }
    }
}

private fun TextOverlayFont.toComposeFontFamily(): FontFamily = when (this) {
    TextOverlayFont.DEFAULT -> FontFamily.Default
    TextOverlayFont.MODERN_BOLD -> FontFamily.SansSerif
    TextOverlayFont.CURSIVE -> FontFamily.Cursive
    TextOverlayFont.SERIF -> FontFamily.Serif
    TextOverlayFont.MONOSPACE -> FontFamily.Monospace
    TextOverlayFont.CONDENSED -> FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD))
}

private fun TextOverlayFont.toComposeFontWeight(): FontWeight = when (this) {
    TextOverlayFont.MODERN_BOLD -> FontWeight.Black
    TextOverlayFont.CURSIVE -> FontWeight.SemiBold
    else -> FontWeight.Bold
}

private fun TextOverlayAlignment.toComposeTextAlign(): TextAlign = when (this) {
    TextOverlayAlignment.START -> TextAlign.Start
    TextOverlayAlignment.CENTER -> TextAlign.Center
    TextOverlayAlignment.END -> TextAlign.End
}

@Composable
private fun InteractiveTextOverlayLayer(
    stageWidthPx: Float,
    stageHeightPx: Float,
    textOverlays: List<TextOverlayItem>,
    activeTextId: String?,
    isTextEditingActive: Boolean,
    onSelectText: (String) -> Unit,
    onTransformText: (id: String, normalizedX: Float, normalizedY: Float, scale: Float, rotationDegrees: Float) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalSoulLinkHaptics.current
    var showVerticalGuide by remember { mutableStateOf(false) }
    var showHorizontalGuide by remember { mutableStateOf(false) }

    val baseFontSizePx = (stageWidthPx * TextOverlayRenderer.BASE_FONT_WIDTH_RATIO).coerceAtLeast(14f)
    val baseFontSizeSp = with(density) { baseFontSizePx.toSp() }
    val padHDp = with(density) { (baseFontSizePx * 0.55f).toDp() }
    val padVDp = with(density) { (baseFontSizePx * 0.34f).toDp() }
    val cornerDp = with(density) { (baseFontSizePx * 0.45f).toDp() }
    val maxBoxWidthDp = with(density) { (stageWidthPx * 0.86f).toDp() }

    Box(modifier = Modifier.fillMaxSize()) {
        // Đường gióng từ tính (Smart Snap Guides) khi kéo gần tâm ngang / tâm dọc
        if (showVerticalGuide || showHorizontalGuide) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val guideColor = Color(0xFF3A86FF).copy(alpha = 0.90f)
                val strokePx = 1.2.dp.toPx()
                if (showVerticalGuide) {
                    drawLine(
                        color = guideColor,
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = strokePx,
                    )
                }
                if (showHorizontalGuide) {
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = strokePx,
                    )
                }
            }
        }

        textOverlays.forEach { item ->
            val trimmedText = item.text.trim()
            if (trimmedText.isEmpty()) return@forEach

            val latestItem by rememberUpdatedState(item)
            val isSelected = isTextEditingActive && activeTextId == item.id

            val centerPxX = item.normalizedX.coerceIn(0f, 1f) * stageWidthPx
            val centerPxY = item.normalizedY.coerceIn(0f, 1f) * stageHeightPx

            val fontFamily = item.font.toComposeFontFamily()
            val fontWeight = item.font.toComposeFontWeight()
            val textAlign = item.alignment.toComposeTextAlign()
            val fillTextColor = when (item.style) {
                TextOverlayStyle.SOLID_BOX -> Color(TextOverlayRenderer.resolveContrastingColor(item.colorArgb))
                else -> Color(item.colorArgb)
            }
            val bgColor = when (item.style) {
                TextOverlayStyle.SOLID_BOX -> Color(item.colorArgb)
                TextOverlayStyle.TRANSLUCENT_BOX -> Color(0xA60C0E16) // 65% opacity
                TextOverlayStyle.SHADOW, TextOverlayStyle.OUTLINE -> Color.Transparent
            }
            val selectionBorderModifier = if (isSelected) {
                Modifier.border(
                    width = 1.2.dp,
                    color = Color.White.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(cornerDp),
                )
            } else {
                Modifier
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val x = (centerPxX - placeable.width / 2f).roundToInt()
                        val y = (centerPxY - placeable.height / 2f).roundToInt()
                        layout(placeable.width, placeable.height) {
                            placeable.place(x, y)
                        }
                    }
                    .pointerInput(item.id, stageWidthPx, stageHeightPx) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            onSelectText(latestItem.id)
                            var rawX = latestItem.normalizedX
                            var rawY = latestItem.normalizedY
                            var curScale = latestItem.scale
                            var curRot = latestItem.rotationDegrees
                            var wasSnappedX = abs(rawX - 0.5f) < 0.001f
                            var wasSnappedY = abs(rawY - 0.5f) < 0.001f
                            val snapThreshold = 0.025f

                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    val canceled = event.changes.any { it.isConsumed }
                                    if (!canceled) {
                                        val zoomChange = event.calculateZoom()
                                        val rotChange = event.calculateRotation()
                                        val panChange = event.calculatePan()

                                        if (zoomChange != 1f || rotChange != 0f || panChange != Offset.Zero) {
                                            rawX = (rawX + panChange.x / stageWidthPx).coerceIn(0.05f, 0.95f)
                                            rawY = (rawY + panChange.y / stageHeightPx).coerceIn(0.05f, 0.95f)
                                            curScale = (curScale * zoomChange).coerceIn(0.5f, 4.0f)
                                            curRot = (curRot + rotChange) % 360f

                                            val snapX = abs(rawX - 0.5f) < snapThreshold
                                            val snapY = abs(rawY - 0.5f) < snapThreshold
                                            if ((snapX && !wasSnappedX) || (snapY && !wasSnappedY)) {
                                                haptics.onSegmentTick()
                                            }
                                            wasSnappedX = snapX
                                            wasSnappedY = snapY
                                            showVerticalGuide = snapX
                                            showHorizontalGuide = snapY

                                            val outX = if (snapX) 0.5f else rawX
                                            val outY = if (snapY) 0.5f else rawY
                                            onTransformText(latestItem.id, outX, outY, curScale, curRot)

                                            event.changes.forEach { ch ->
                                                if (ch.positionChanged()) ch.consume()
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            } finally {
                                showVerticalGuide = false
                                showHorizontalGuide = false
                            }
                        }
                    }
                    .graphicsLayer {
                        scaleX = item.scale.coerceIn(0.5f, 4.0f)
                        scaleY = item.scale.coerceIn(0.5f, 4.0f)
                        rotationZ = item.rotationDegrees
                        transformOrigin = TransformOrigin.Center
                    }
                    .then(selectionBorderModifier)
                    .background(color = bgColor, shape = RoundedCornerShape(cornerDp))
                    .widthIn(max = maxBoxWidthDp)
                    .padding(horizontal = padHDp, vertical = padVDp),
                contentAlignment = Alignment.Center,
            ) {
                val baseTextStyle = TextStyle(
                    fontSize = baseFontSizeSp,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    textAlign = textAlign,
                )
                if (item.style == TextOverlayStyle.OUTLINE) {
                    Text(
                        text = trimmedText,
                        style = baseTextStyle.copy(
                            color = Color(TextOverlayRenderer.resolveContrastingColor(item.colorArgb)),
                            drawStyle = Stroke(
                                width = (baseFontSizePx * 0.14f).coerceAtLeast(3f),
                                join = StrokeJoin.Round,
                            ),
                        ),
                    )
                }
                Text(
                    text = trimmedText,
                    style = if (item.style == TextOverlayStyle.SHADOW) {
                        baseTextStyle.copy(
                            color = fillTextColor,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.80f),
                                offset = Offset(0f, baseFontSizePx * 0.06f),
                                blurRadius = baseFontSizePx * 0.16f,
                            ),
                        )
                    } else {
                        baseTextStyle.copy(color = fillTextColor)
                    },
                    modifier = Modifier.padding(0.dp),
                )
            }
        }
    }
}

@Composable
private fun FreeformCropPhotoStage(
    bitmap: Bitmap,
    cropAspect: MediaCropAspect,
    cropRect: NormalizedCropRect,
    onCropRectChange: (NormalizedCropRect) -> Unit,
    filter: SoulLinkFilterPreset,
) {
    val haptics = LocalSoulLinkHaptics.current
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val colorFilter = remember(filter) {
        if (filter == SoulLinkFilterPreset.ORIGINAL) {
            null
        } else {
            ColorFilter.colorMatrix(filter.toComposeColorMatrix())
        }
    }

    var activeDragTarget by remember { mutableStateOf<CropDragTarget?>(null) }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val stageW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val stageH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val stagePadPx = with(density) { 14.dp.toPx() }
        val availW = (stageW - stagePadPx * 2f).coerceAtLeast(1f)
        val availH = (stageH - stagePadPx * 2f).coerceAtLeast(1f)

        val bmpW = bitmap.width.coerceAtLeast(1).toFloat()
        val bmpH = bitmap.height.coerceAtLeast(1).toFloat()
        val fitScale = minOf(availW / bmpW, availH / bmpH)
        val imgW = (bmpW * fitScale).coerceAtLeast(1f)
        val imgH = (bmpH * fitScale).coerceAtLeast(1f)
        val imgLeft = (stageW - imgW) / 2f
        val imgTop = (stageH - imgH) / 2f
        val imgRight = imgLeft + imgW
        val imgBottom = imgTop + imgH

        val imgWidthDp = with(density) { imgW.toDp() }
        val imgHeightDp = with(density) { imgH.toDp() }

        val minCropPx = with(density) { 64.dp.toPx() }
        val handleTouchRadiusPx = with(density) { 22.dp.toPx() } // Touch target >= 44.dp (>= 32.dp)

        val latestCropRect by rememberUpdatedState(cropRect)
        val latestCropAspect by rememberUpdatedState(cropAspect)
        val latestOnCropRectChange by rememberUpdatedState(onCropRectChange)

        // Ảnh gốc đã xoay nằm chính xác tại vùng (imgLeft..imgRight, imgTop..imgBottom)
        Image(
            bitmap = imageBitmap,
            contentDescription = "Cắt ảnh tự do",
            colorFilter = colorFilter,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .size(imgWidthDp, imgHeightDp)
                .clip(RoundedCornerShape(6.dp)),
        )

        // Khung lưới cắt + 4 tay cầm góc hình chữ L + 4 thanh kéo trung điểm cạnh
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(imgLeft, imgTop, imgW, imgH) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val cur = latestCropRect
                        val curL = imgLeft + cur.left * imgW
                        val curT = imgTop + cur.top * imgH
                        val curR = imgLeft + cur.right * imgW
                        val curB = imgTop + cur.bottom * imgH

                        val target = hitTestCropTarget(
                            touch = down.position,
                            left = curL,
                            top = curT,
                            right = curR,
                            bottom = curB,
                            touchRadiusPx = handleTouchRadiusPx,
                        ) ?: return@awaitEachGesture

                        down.consume()
                        activeDragTarget = target
                        haptics.onSegmentTick()

                        var dragL = curL
                        var dragT = curT
                        var dragR = curR
                        var dragB = curB

                        try {
                            drag(down.id) { change ->
                                change.consume()
                                val delta = change.position - change.previousPosition
                                val effMinW = minOf(minCropPx, imgW * 0.85f)
                                val effMinH = minOf(minCropPx, imgH * 0.85f)
                                val lockedRatio = latestCropAspect.ratio

                                if (lockedRatio == null) {
                                    // Chế độ Tự do (Freeform): kéo từng góc / từng cạnh độc lập
                                    when (target) {
                                        CropDragTarget.TOP -> {
                                            dragT = (dragT + delta.y).coerceIn(imgTop, dragB - effMinH)
                                        }
                                        CropDragTarget.BOTTOM -> {
                                            dragB = (dragB + delta.y).coerceIn(dragT + effMinH, imgBottom)
                                        }
                                        CropDragTarget.LEFT -> {
                                            dragL = (dragL + delta.x).coerceIn(imgLeft, dragR - effMinW)
                                        }
                                        CropDragTarget.RIGHT -> {
                                            dragR = (dragR + delta.x).coerceIn(dragL + effMinW, imgRight)
                                        }
                                        CropDragTarget.TOP_LEFT -> {
                                            dragL = (dragL + delta.x).coerceIn(imgLeft, dragR - effMinW)
                                            dragT = (dragT + delta.y).coerceIn(imgTop, dragB - effMinH)
                                        }
                                        CropDragTarget.TOP_RIGHT -> {
                                            dragR = (dragR + delta.x).coerceIn(dragL + effMinW, imgRight)
                                            dragT = (dragT + delta.y).coerceIn(imgTop, dragB - effMinH)
                                        }
                                        CropDragTarget.BOTTOM_LEFT -> {
                                            dragL = (dragL + delta.x).coerceIn(imgLeft, dragR - effMinW)
                                            dragB = (dragB + delta.y).coerceIn(dragT + effMinH, imgBottom)
                                        }
                                        CropDragTarget.BOTTOM_RIGHT -> {
                                            dragR = (dragR + delta.x).coerceIn(dragL + effMinW, imgRight)
                                            dragB = (dragB + delta.y).coerceIn(dragT + effMinH, imgBottom)
                                        }
                                        CropDragTarget.MOVE -> {
                                            val w = dragR - dragL
                                            val h = dragB - dragT
                                            dragL = (dragL + delta.x).coerceIn(imgLeft, (imgRight - w).coerceAtLeast(imgLeft))
                                            dragT = (dragT + delta.y).coerceIn(imgTop, (imgBottom - h).coerceAtLeast(imgTop))
                                            dragR = dragL + w
                                            dragB = dragT + h
                                        }
                                    }
                                } else {
                                    // Chế độ khóa tỷ lệ (1:1, 4:5, 16:9, 9:16)
                                    val updated = applyAspectLockedCropDelta(
                                        target = target,
                                        delta = delta,
                                        left = dragL,
                                        top = dragT,
                                        right = dragR,
                                        bottom = dragB,
                                        imgLeft = imgLeft,
                                        imgTop = imgTop,
                                        imgRight = imgRight,
                                        imgBottom = imgBottom,
                                        minW = effMinW,
                                        minH = effMinH,
                                        ratio = lockedRatio,
                                    )
                                    dragL = updated[0]
                                    dragT = updated[1]
                                    dragR = updated[2]
                                    dragB = updated[3]
                                }

                                latestOnCropRectChange(
                                    NormalizedCropRect(
                                        left = ((dragL - imgLeft) / imgW).coerceIn(0f, 1f),
                                        top = ((dragT - imgTop) / imgH).coerceIn(0f, 1f),
                                        right = ((dragR - imgLeft) / imgW).coerceIn(0f, 1f),
                                        bottom = ((dragB - imgTop) / imgH).coerceIn(0f, 1f),
                                    )
                                )
                            }
                        } finally {
                            activeDragTarget = null
                        }
                    }
                },
        ) {
            val cropL = imgLeft + cropRect.left * imgW
            val cropT = imgTop + cropRect.top * imgH
            val cropR = imgLeft + cropRect.right * imgW
            val cropB = imgTop + cropRect.bottom * imgH
            val cropW = (cropR - cropL).coerceAtLeast(1f)
            val cropH = (cropB - cropT).coerceAtLeast(1f)

            // 1. Phủ tối 4 vùng bên ngoài khung cắt (giới hạn trong biên ảnh)
            val maskColor = Color.Black.copy(alpha = 0.58f)
            if (cropT > imgTop) {
                drawRect(
                    color = maskColor,
                    topLeft = Offset(imgLeft, imgTop),
                    size = Size(imgW, cropT - imgTop),
                )
            }
            if (cropB < imgBottom) {
                drawRect(
                    color = maskColor,
                    topLeft = Offset(imgLeft, cropB),
                    size = Size(imgW, imgBottom - cropB),
                )
            }
            if (cropL > imgLeft) {
                drawRect(
                    color = maskColor,
                    topLeft = Offset(imgLeft, cropT),
                    size = Size(cropL - imgLeft, cropH),
                )
            }
            if (cropR < imgRight) {
                drawRect(
                    color = maskColor,
                    topLeft = Offset(cropR, cropT),
                    size = Size(imgRight - cropR, cropH),
                )
            }

            // 2. Viền khung cắt
            val borderStrokePx = 1.5.dp.toPx()
            drawRect(
                color = Color.White.copy(alpha = 0.94f),
                topLeft = Offset(cropL, cropT),
                size = Size(cropW, cropH),
                style = Stroke(width = borderStrokePx),
            )

            // 3. Lưới chia 1/3 (Rule of thirds)
            val gridAlpha = if (activeDragTarget != null) 0.55f else 0.30f
            val gridColor = Color.White.copy(alpha = gridAlpha)
            val gridStrokePx = 0.85.dp.toPx()
            for (i in 1..2) {
                val x = cropL + (cropW * i / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(x, cropT),
                    end = Offset(x, cropB),
                    strokeWidth = gridStrokePx,
                )
                val y = cropT + (cropH * i / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(cropL, y),
                    end = Offset(cropR, y),
                    strokeWidth = gridStrokePx,
                )
            }

            // 4. Tay cầm 4 góc chữ L (L-shaped corner handles)
            val handleStrokePx = 3.5.dp.toPx()
            val cornerArmPx = minOf(20.dp.toPx(), cropW * 0.32f, cropH * 0.32f)
            val handleColor = Color.White

            // Top-Left L
            drawLine(handleColor, Offset(cropL, cropT), Offset(cropL + cornerArmPx, cropT), handleStrokePx, StrokeCap.Square)
            drawLine(handleColor, Offset(cropL, cropT), Offset(cropL, cropT + cornerArmPx), handleStrokePx, StrokeCap.Square)
            // Top-Right L
            drawLine(handleColor, Offset(cropR - cornerArmPx, cropT), Offset(cropR, cropT), handleStrokePx, StrokeCap.Square)
            drawLine(handleColor, Offset(cropR, cropT), Offset(cropR, cropT + cornerArmPx), handleStrokePx, StrokeCap.Square)
            // Bottom-Left L
            drawLine(handleColor, Offset(cropL, cropB - cornerArmPx), Offset(cropL, cropB), handleStrokePx, StrokeCap.Square)
            drawLine(handleColor, Offset(cropL, cropB), Offset(cropL + cornerArmPx, cropB), handleStrokePx, StrokeCap.Square)
            // Bottom-Right L
            drawLine(handleColor, Offset(cropR - cornerArmPx, cropB), Offset(cropR, cropB), handleStrokePx, StrokeCap.Square)
            drawLine(handleColor, Offset(cropR, cropB - cornerArmPx), Offset(cropR, cropB), handleStrokePx, StrokeCap.Square)

            // 5. Thanh kéo trung điểm 4 cạnh (Top, Bottom, Left, Right)
            val edgeBarHalfW = minOf(12.dp.toPx(), cropW * 0.22f)
            val edgeBarHalfH = minOf(12.dp.toPx(), cropH * 0.22f)
            val midX = (cropL + cropR) / 2f
            val midY = (cropT + cropB) / 2f

            // Top & Bottom bars
            drawLine(handleColor, Offset(midX - edgeBarHalfW, cropT), Offset(midX + edgeBarHalfW, cropT), handleStrokePx, StrokeCap.Round)
            drawLine(handleColor, Offset(midX - edgeBarHalfW, cropB), Offset(midX + edgeBarHalfW, cropB), handleStrokePx, StrokeCap.Round)
            // Left & Right bars
            drawLine(handleColor, Offset(cropL, midY - edgeBarHalfH), Offset(cropL, midY + edgeBarHalfH), handleStrokePx, StrokeCap.Round)
            drawLine(handleColor, Offset(cropR, midY - edgeBarHalfH), Offset(cropR, midY + edgeBarHalfH), handleStrokePx, StrokeCap.Round)
        }
    }
}

private fun hitTestCropTarget(
    touch: Offset,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    touchRadiusPx: Float,
): CropDragTarget? {
    val corners = listOf(
        CropDragTarget.TOP_LEFT to Offset(left, top),
        CropDragTarget.TOP_RIGHT to Offset(right, top),
        CropDragTarget.BOTTOM_LEFT to Offset(left, bottom),
        CropDragTarget.BOTTOM_RIGHT to Offset(right, bottom),
    )
    val bestCorner = corners
        .map { (target, pt) -> target to hypot(touch.x - pt.x, touch.y - pt.y) }
        .filter { it.second <= touchRadiusPx }
        .minByOrNull { it.second }
    if (bestCorner != null) {
        return bestCorner.first
    }

    val withinHorizSpan = touch.x in (left - touchRadiusPx)..(right + touchRadiusPx)
    val withinVertSpan = touch.y in (top - touchRadiusPx)..(bottom + touchRadiusPx)

    val edgeCandidates = buildList {
        if (withinHorizSpan) {
            val dTop = abs(touch.y - top)
            if (dTop <= touchRadiusPx) add(CropDragTarget.TOP to dTop)
            val dBottom = abs(touch.y - bottom)
            if (dBottom <= touchRadiusPx) add(CropDragTarget.BOTTOM to dBottom)
        }
        if (withinVertSpan) {
            val dLeft = abs(touch.x - left)
            if (dLeft <= touchRadiusPx) add(CropDragTarget.LEFT to dLeft)
            val dRight = abs(touch.x - right)
            if (dRight <= touchRadiusPx) add(CropDragTarget.RIGHT to dRight)
        }
    }
    val bestEdge = edgeCandidates.minByOrNull { it.second }
    if (bestEdge != null) {
        return bestEdge.first
    }

    return if (touch.x in left..right && touch.y in top..bottom) {
        CropDragTarget.MOVE
    } else {
        null
    }
}

private fun applyAspectLockedCropDelta(
    target: CropDragTarget,
    delta: Offset,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    imgLeft: Float,
    imgTop: Float,
    imgRight: Float,
    imgBottom: Float,
    minW: Float,
    minH: Float,
    ratio: Float,
): FloatArray {
    if (target == CropDragTarget.MOVE) {
        val w = right - left
        val h = bottom - top
        val nl = (left + delta.x).coerceIn(imgLeft, (imgRight - w).coerceAtLeast(imgLeft))
        val nt = (top + delta.y).coerceIn(imgTop, (imgBottom - h).coerceAtLeast(imgTop))
        return floatArrayOf(nl, nt, nl + w, nt + h)
    }

    val effMinW = maxOf(minW, minH * ratio)
    val effMinH = effMinW / ratio

    fun fitCorner(
        candW: Float,
        candH: Float,
        maxW: Float,
        maxH: Float,
        preferWidth: Boolean,
    ): Pair<Float, Float> {
        val maxFitW = minOf(maxW, maxH * ratio)
        if (maxFitW < effMinW) {
            val w = maxFitW.coerceAtLeast(1f)
            return w to (w / ratio).coerceAtLeast(1f)
        }
        val desiredW = if (preferWidth) candW else candH * ratio
        val w = desiredW.coerceIn(effMinW, maxFitW)
        return w to (w / ratio)
    }

    return when (target) {
        CropDragTarget.TOP_LEFT -> {
            val (w, h) = fitCorner(
                candW = right - (left + delta.x),
                candH = bottom - (top + delta.y),
                maxW = right - imgLeft,
                maxH = bottom - imgTop,
                preferWidth = abs(delta.x) >= abs(delta.y),
            )
            floatArrayOf(right - w, bottom - h, right, bottom)
        }
        CropDragTarget.TOP_RIGHT -> {
            val (w, h) = fitCorner(
                candW = (right + delta.x) - left,
                candH = bottom - (top + delta.y),
                maxW = imgRight - left,
                maxH = bottom - imgTop,
                preferWidth = abs(delta.x) >= abs(delta.y),
            )
            floatArrayOf(left, bottom - h, left + w, bottom)
        }
        CropDragTarget.BOTTOM_LEFT -> {
            val (w, h) = fitCorner(
                candW = right - (left + delta.x),
                candH = (bottom + delta.y) - top,
                maxW = right - imgLeft,
                maxH = imgBottom - top,
                preferWidth = abs(delta.x) >= abs(delta.y),
            )
            floatArrayOf(right - w, top, right, top + h)
        }
        CropDragTarget.BOTTOM_RIGHT -> {
            val (w, h) = fitCorner(
                candW = (right + delta.x) - left,
                candH = (bottom + delta.y) - top,
                maxW = imgRight - left,
                maxH = imgBottom - top,
                preferWidth = abs(delta.x) >= abs(delta.y),
            )
            floatArrayOf(left, top, left + w, top + h)
        }
        CropDragTarget.LEFT, CropDragTarget.RIGHT -> {
            val candW = if (target == CropDragTarget.LEFT) right - (left + delta.x) else (right + delta.x) - left
            val maxAvailW = if (target == CropDragTarget.LEFT) right - imgLeft else imgRight - left
            val maxFitW = minOf(maxAvailW, (imgBottom - imgTop) * ratio)
            val w = candW.coerceIn(minOf(effMinW, maxFitW), maxFitW)
            val h = w / ratio
            val centerY = (top + bottom) / 2f
            val nt = (centerY - h / 2f).coerceIn(imgTop, (imgBottom - h).coerceAtLeast(imgTop))
            val nl = if (target == CropDragTarget.LEFT) right - w else left
            floatArrayOf(nl, nt, nl + w, nt + h)
        }
        CropDragTarget.TOP, CropDragTarget.BOTTOM -> {
            val candH = if (target == CropDragTarget.TOP) bottom - (top + delta.y) else (bottom + delta.y) - top
            val maxAvailH = if (target == CropDragTarget.TOP) bottom - imgTop else imgBottom - top
            val maxFitH = minOf(maxAvailH, (imgRight - imgLeft) / ratio)
            val h = candH.coerceIn(minOf(effMinH, maxFitH), maxFitH)
            val w = h * ratio
            val centerX = (left + right) / 2f
            val nl = (centerX - w / 2f).coerceIn(imgLeft, (imgRight - w).coerceAtLeast(imgLeft))
            val nt = if (target == CropDragTarget.TOP) bottom - h else top
            floatArrayOf(nl, nt, nl + w, nt + h)
        }
        CropDragTarget.MOVE -> floatArrayOf(left, top, right, bottom)
    }
}

@Composable
private fun PhotoEditorControlsPanel(
    activeTab: PhotoToolTab,
    onSelectTab: (PhotoToolTab) -> Unit,
    cropAspect: MediaCropAspect,
    isCropped: Boolean,
    onRotate90: () -> Unit,
    onSelectCrop: (MediaCropAspect) -> Unit,
    onResetCrop: () -> Unit,
    thumbnailBitmap: Bitmap?,
    selectedFilter: SoulLinkFilterPreset,
    onSelectFilter: (SoulLinkFilterPreset) -> Unit,
    textOverlays: List<TextOverlayItem>,
    activeTextId: String?,
    onSelectTextId: (String) -> Unit,
    onAddTextOverlay: () -> Unit,
    onUpdateTextOverlay: (String, (TextOverlayItem) -> TextOverlayItem) -> Unit,
    onRemoveTextOverlay: (String) -> Unit,
    onScrollTick: () -> Unit,
    showMusicButton: Boolean = false,
    selectedMusicTrackTitle: String? = null,
    onOpenMusicPicker: () -> Unit = {},
    showAllowDownloadSwitch: Boolean = false,
    allowDownload: Boolean = true,
    hasSelectedMusic: Boolean = false,
    onToggleAllowDownload: (Boolean) -> Unit = {},
) {
    val cropOptions = remember {
        listOf(
            MediaCropAspect.FREE,
            MediaCropAspect.SQUARE_1_1,
            MediaCropAspect.PORTRAIT_4_5,
            MediaCropAspect.LANDSCAPE_16_9,
            MediaCropAspect.STORY_9_16,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(PhotoToolTab.entries, key = { it.name }, contentType = { "photo_tool_tab" }) { tab ->
                val selected = activeTab == tab
                FilterChip(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    leadingIcon = {
                        Icon(
                            imageVector = when (tab) {
                                PhotoToolTab.CROP_ROTATE -> Icons.Default.Crop
                                PhotoToolTab.FILTERS -> Icons.Default.AutoAwesome
                                PhotoToolTab.TEXT -> Icons.Default.TextFields
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.5.dp,
                        selectedBorderWidth = 1.5.dp,
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        iconColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
            if (showMusicButton) {
                item(key = "add_music_chip") {
                    val hasMusic = !selectedMusicTrackTitle.isNullOrBlank()
                    FilterChip(
                        selected = hasMusic,
                        onClick = onOpenMusicPicker,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = selectedMusicTrackTitle ?: "Thêm nhạc",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = hasMusic,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                            borderWidth = 1.5.dp,
                            selectedBorderWidth = 1.5.dp,
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            iconColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        }

        when (activeTab) {
            PhotoToolTab.CROP_ROTATE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onRotate90),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                contentDescription = "Xoay 90 độ",
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Xoay 90°",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(cropOptions, key = { it.id }, contentType = { "crop_aspect_chip" }) { aspect ->
                            val isSelectedAspect = cropAspect == aspect
                            FilterChip(
                                selected = isSelectedAspect,
                                onClick = { onSelectCrop(aspect) },
                                label = { Text(aspect.label) },
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelectedAspect,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                                    borderWidth = 1.5.dp,
                                    selectedBorderWidth = 1.5.dp,
                                ),
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            )
                        }
                        if (isCropped) {
                            item(key = "reset_crop") {
                                FilterChip(
                                    selected = false,
                                    onClick = onResetCrop,
                                    label = { Text("Đặt lại") },
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = false,
                                        borderColor = MaterialTheme.colorScheme.outline,
                                        borderWidth = 1.5.dp,
                                    ),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        labelColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            PhotoToolTab.FILTERS -> {
                FilterSelectorStrip(
                    thumbnailBitmap = thumbnailBitmap,
                    selectedFilter = selectedFilter,
                    onSelectFilter = onSelectFilter,
                    onScrollTick = onScrollTick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            PhotoToolTab.TEXT -> {
                TextOverlayEditorPanel(
                    textOverlays = textOverlays,
                    activeTextId = activeTextId,
                    onSelectTextId = onSelectTextId,
                    onAddTextOverlay = onAddTextOverlay,
                    onUpdateTextOverlay = onUpdateTextOverlay,
                    onRemoveTextOverlay = onRemoveTextOverlay,
                    onHapticTick = onScrollTick,
                )
            }
        }

        if (showAllowDownloadSwitch) {
            AllowDownloadSettingRow(
                allowDownload = allowDownload,
                hasSelectedMusic = hasSelectedMusic,
                enabled = true,
                onToggle = onToggleAllowDownload,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }
    }
}

@Composable
private fun TextOverlayEditorPanel(
    textOverlays: List<TextOverlayItem>,
    activeTextId: String?,
    onSelectTextId: (String) -> Unit,
    onAddTextOverlay: () -> Unit,
    onUpdateTextOverlay: (String, (TextOverlayItem) -> TextOverlayItem) -> Unit,
    onRemoveTextOverlay: (String) -> Unit,
    onHapticTick: () -> Unit,
) {
    val activeItem = remember(textOverlays, activeTextId) {
        textOverlays.firstOrNull { it.id == activeTextId } ?: textOverlays.lastOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Dải chọn lớp chữ + nút Thêm chữ mới
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "add_text_layer") {
                FilterChip(
                    selected = false,
                    onClick = onAddTextOverlay,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text("Thêm chữ", style = MaterialTheme.typography.labelSmall) },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = false,
                        borderColor = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.5.dp,
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.primary,
                        iconColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
            items(textOverlays, key = { it.id }, contentType = { "text_layer_chip" }) { item ->
                val selected = activeItem?.id == item.id
                val chipLabel = item.text.trim().ifBlank { "Chữ mới" }.take(12)
                FilterChip(
                    selected = selected,
                    onClick = {
                        onHapticTick()
                        onSelectTextId(item.id)
                    },
                    label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.dp,
                        selectedBorderWidth = 1.5.dp,
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        if (activeItem != null) {
            // 2. Ô nhập nội dung + nút Xóa lớp chữ
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = activeItem.text,
                    onValueChange = { nextText ->
                        if (nextText.length <= 120) {
                            onUpdateTextOverlay(activeItem.id) { it.copy(text = nextText) }
                        }
                    },
                    placeholder = { Text("Nhập chữ (kéo / chụm 2 ngón tay trên ảnh)...") },
                    singleLine = false,
                    maxLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onRemoveTextOverlay(activeItem.id) }) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Xóa lớp chữ",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 3. Thanh trượt cỡ chữ (0.5x .. 4.0x)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Cỡ chữ (${String.format(java.util.Locale.US, "%.1fx", activeItem.scale)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = activeItem.scale.coerceIn(0.5f, 4.0f),
                    onValueChange = { nextScale ->
                        onUpdateTextOverlay(activeItem.id) { it.copy(scale = nextScale) }
                    },
                    valueRange = 0.5f..4.0f,
                    modifier = Modifier.weight(1f),
                )
            }

            // 4. Chọn Phông chữ (6 kiểu)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(TextOverlayFont.entries, key = { it.name }, contentType = { "text_font_chip" }) { font ->
                    val selected = activeItem.font == font
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onHapticTick()
                            onUpdateTextOverlay(activeItem.id) { it.copy(font = font) }
                        },
                        label = {
                            Text(
                                text = font.label,
                                fontFamily = font.toComposeFontFamily(),
                                fontWeight = font.toComposeFontWeight(),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                            borderWidth = 1.dp,
                            selectedBorderWidth = 1.5.dp,
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }

            // 5. Kiểu nền & Viền chữ (4 chế độ) + Căn lề (Trái / Giữa / Phải)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(TextOverlayStyle.entries, key = { it.name }, contentType = { "text_style_chip" }) { style ->
                        val selected = activeItem.style == style
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onHapticTick()
                                onUpdateTextOverlay(activeItem.id) { it.copy(style = style) }
                            },
                            label = { Text(style.label, style = MaterialTheme.typography.labelSmall) },
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = MaterialTheme.colorScheme.outline,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                                borderWidth = 1.dp,
                                selectedBorderWidth = 1.5.dp,
                            ),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextOverlayAlignment.entries.forEach { align ->
                        val selected = activeItem.alignment == align
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onHapticTick()
                                    onUpdateTextOverlay(activeItem.id) { it.copy(alignment = align) }
                                },
                        ) {
                            Icon(
                                imageVector = when (align) {
                                    TextOverlayAlignment.START -> Icons.AutoMirrored.Filled.FormatAlignLeft
                                    TextOverlayAlignment.CENTER -> Icons.Default.FormatAlignCenter
                                    TextOverlayAlignment.END -> Icons.AutoMirrored.Filled.FormatAlignRight
                                },
                                contentDescription = align.label,
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(18.dp),
                            )
                        }
                    }
                }
            }

            // 6. Dải 12 màu sắc cơ bản
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(EditorTextColors, key = { it }, contentType = { "text_color_swatch" }) { argb ->
                    val selected = activeItem.colorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape,
                            )
                            .clickable {
                                onHapticTick()
                                onUpdateTextOverlay(activeItem.id) { it.copy(colorArgb = argb) }
                            },
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoEditorPreviewStage(
    videoUri: Uri,
    aspectRatio: Float,
    selectedFilter: SoulLinkFilterPreset,
    trimStartMs: Long,
    trimEndMs: Long,
    muteOriginalAudio: Boolean,
    originalVolume: Float = 1f,
    musicVolume: Float = 0.8f,
    selectedMusicTrackId: String?,
    isExporting: Boolean,
    isMusicSheetOpen: Boolean = false,
    engine: SoulLinkEngine,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    textOverlays: List<TextOverlayItem> = emptyList(),
    activeTextId: String? = null,
    isTextEditingActive: Boolean = false,
    onSelectText: (String) -> Unit = {},
    onTransformText: (id: String, normalizedX: Float, normalizedY: Float, scale: Float, rotationDegrees: Float) -> Unit = { _, _, _, _, _ -> },
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    var isPlaying by remember { mutableStateOf(true) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var videoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var musicPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    videoPlayer?.pause()
                    musicPlayer?.pause()
                }
                Lifecycle.Event.ON_STOP -> isAppStopped = true
                Lifecycle.Event.ON_START -> isAppStopped = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Video ExoPlayer preview (released during export or ON_STOP)
    DisposableEffect(videoUri, selectedFilter, isAppStopped, isExporting) {
        if (isAppStopped || isExporting) {
            videoPlayer?.let {
                it.stop()
                it.release()
            }
            videoPlayer = null
            return@DisposableEffect onDispose {}
        }

        val player = VideoProcessor.createLowRamExoPlayer(context, engine).apply {
            val videoAudioAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            setAudioAttributes(videoAudioAttrs, selectedMusicTrackId == null && !muteOriginalAudio)
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (muteOriginalAudio) 0f else 1f
            VideoProcessor.setVideoEffectsSafely(this, listOfNotNull(selectedFilter.toMedia3Effect()))
            setMediaItem(MediaItem.fromUri(videoUri))
            if (trimStartMs > 0L) {
                seekTo(trimStartMs)
            }
            prepare()
            playWhenReady = isPlaying
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        videoPlayer = player

        onDispose {
            player.removeListener(listener)
            player.stop()
            player.release()
            if (videoPlayer === player) videoPlayer = null
        }
    }

    // Background Music preview player (ưu tiên phát trực tiếp từ MusicCacheManager cục bộ)
    var resolvedMusicUri by remember(selectedMusicTrackId) {
        mutableStateOf<Uri?>(
            RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)?.let { track ->
                MusicCacheManager.getCachedUriIfPresent(context, track.id)
            }
        )
    }

    LaunchedEffect(selectedMusicTrackId) {
        val track = RoyaltyFreeMusicCatalog.findById(selectedMusicTrackId)
        if (track == null) {
            resolvedMusicUri = null
            return@LaunchedEffect
        }
        MusicCacheManager.deleteCorruptCacheIfPresent(context, track.id)
        val cached = MusicCacheManager.getCachedUriIfPresent(context, track.id)
        if (cached != null) {
            resolvedMusicUri = cached
        } else if (track.streamUrl.isNotBlank()) {
            resolvedMusicUri = runCatching {
                MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
            }.onFailure { err ->
                Log.w("VideoEditorMusic", "Không tải được nhạc ghép video ${track.id}: ${err.message}")
            }.getOrNull()
        } else if (track.rawResId != 0) {
            resolvedMusicUri = RawResourceDataSource.buildRawResourceUri(track.rawResId)
        }
    }

    DisposableEffect(resolvedMusicUri, isAppStopped, isExporting) {
        val uri = resolvedMusicUri
        if (uri == null || isAppStopped || isExporting) {
            musicPlayer?.let {
                it.stop()
                it.release()
            }
            musicPlayer = null
            return@DisposableEffect onDispose {}
        }

        val mPlayer = createMusicPreviewExoPlayer(context, handleAudioFocus = true).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1.0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("VideoEditorMusic", "Lỗi phát nhạc ghép video [$uri] (${error.errorCodeName}): ${error.message}", error)
                }
            })
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = isPlaying && !isMusicSheetOpen
            if (isPlaying && !isMusicSheetOpen) {
                play()
            }
        }
        musicPlayer = mPlayer
        onDispose {
            mPlayer.stop()
            mPlayer.release()
            if (musicPlayer === mPlayer) musicPlayer = null
        }
    }

    LaunchedEffect(videoPlayer, muteOriginalAudio, originalVolume, selectedMusicTrackId) {
        videoPlayer?.let { player ->
            val videoAudioAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            player.setAudioAttributes(videoAudioAttrs, selectedMusicTrackId == null && !muteOriginalAudio)
            player.volume = if (muteOriginalAudio) 0f else originalVolume.coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(musicPlayer, musicVolume) {
        musicPlayer?.volume = musicVolume.coerceIn(0f, 1f)
    }

    LaunchedEffect(videoPlayer, musicPlayer, isPlaying, isMusicSheetOpen) {
        if (isPlaying && !isMusicSheetOpen) {
            videoPlayer?.play()
            musicPlayer?.let { mPlayer ->
                mPlayer.volume = musicVolume.coerceIn(0f, 1f)
                mPlayer.play()
            }
        } else {
            videoPlayer?.pause()
            musicPlayer?.pause()
        }
    }

    // Loop playback strictly within [trimStartMs, trimEndMs]
    LaunchedEffect(videoPlayer, trimStartMs, trimEndMs, isPlaying) {
        val active = videoPlayer ?: return@LaunchedEffect
        if (active.currentPosition < trimStartMs || (trimEndMs > trimStartMs && active.currentPosition > trimEndMs)) {
            active.seekTo(trimStartMs)
        }
        while (isActive) {
            delay(80L)
            if (isPlaying && trimEndMs > trimStartMs) {
                val pos = active.currentPosition
                if (pos >= trimEndMs || pos < trimStartMs) {
                    active.seekTo(trimStartMs)
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val availW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val availH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val safeRatio = aspectRatio.coerceIn(0.35f, 2.4f)
        val fitScale = minOf(availW / safeRatio, availH / 1f)
        val stageW = (safeRatio * fitScale).coerceAtLeast(1f)
        val stageH = (1f * fitScale).coerceAtLeast(1f)

        Box(
            modifier = Modifier
                .size(with(density) { stageW.toDp() }, with(density) { stageH.toDp() })
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black)
                .clickable(enabled = !isExporting) {
                    haptics.onSegmentTick()
                    isPlaying = !isPlaying
                },
            contentAlignment = Alignment.Center,
        ) {
            val activePlayer = videoPlayer
            if (activePlayer != null) {
                PlayerSurface(
                    player = activePlayer,
                    surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            InteractiveTextOverlayLayer(
                stageWidthPx = stageW,
                stageHeightPx = stageH,
                textOverlays = textOverlays,
                activeTextId = activeTextId,
                isTextEditingActive = isTextEditingActive,
                onSelectText = onSelectText,
                onTransformText = onTransformText,
            )

            if (!isPlaying && !isExporting) {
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
        } else if (!isExporting) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoEditorControlsPanel(
    engine: SoulLinkEngine,
    editorContext: MediaEditorContext,
    durationMs: Long,
    fileSizeBytes: Long,
    isInspecting: Boolean,
    trimStartMs: Long,
    trimEndMs: Long,
    onTrimChanged: (Long, Long) -> Unit,
    muteOriginalAudio: Boolean,
    onToggleMuteOriginal: () -> Unit,
    originalVolume: Float = 1f,
    onOriginalVolumeChange: (Float) -> Unit = {},
    musicVolume: Float = 0.8f,
    onMusicVolumeChange: (Float) -> Unit = {},
    selectedMusicTrackId: String?,
    onSelectMusicTrack: (String?) -> Unit,
    selectedFilter: SoulLinkFilterPreset,
    onSelectFilter: (SoulLinkFilterPreset) -> Unit,
    showTextControls: Boolean = false,
    onToggleTextControls: () -> Unit = {},
    textOverlays: List<TextOverlayItem> = emptyList(),
    activeTextId: String? = null,
    onSelectTextId: (String) -> Unit = {},
    onAddTextOverlay: () -> Unit = {},
    onUpdateTextOverlay: (String, (TextOverlayItem) -> TextOverlayItem) -> Unit = { _, _ -> },
    onRemoveTextOverlay: (String) -> Unit = {},
    onOpenMusicLibrarySheet: () -> Unit,
    showAllowDownloadSwitch: Boolean = false,
    allowDownload: Boolean = true,
    onToggleAllowDownload: (Boolean) -> Unit = {},
    videoCaption: String = "",
    onVideoCaptionChange: (String) -> Unit = {},
    enabled: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serverTracks by remember { mutableStateOf(RoyaltyFreeMusicCatalog.tracks) }
    var downloadingInlineTrackId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(engine) {
        runCatching { fetchMusicLibraryFromServer(engine) }
            .onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    serverTracks = fetched
                }
            }
    }

    val safeDurationMs = durationMs.coerceAtLeast(1_000L)
    val maxClipMs = if (editorContext == MediaEditorContext.STORY) {
        minOf(safeDurationMs, STORY_VIDEO_MAX_TRIM_MS)
    } else {
        safeDurationMs
    }
    val minClipMs = minOf(MIN_VIDEO_TRIM_MS, safeDurationMs)
    val selectedSpanMs = (trimEndMs - trimStartMs).coerceAtLeast(0L)
    val estimatedOutBytes = VideoProcessor.estimateTranscodedVideoBytes(selectedSpanMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (editorContext == MediaEditorContext.POST) {
            OutlinedTextField(
                value = videoCaption,
                onValueChange = onVideoCaptionChange,
                enabled = enabled,
                placeholder = {
                    Text(
                        text = "Viết nội dung hoặc mô tả...",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                maxLines = 3,
                singleLine = false,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 1. Video Trim Bar (CapCut / iOS minimalist pill style, max 30s for Story)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (editorContext == MediaEditorContext.STORY) {
                        "Cắt đoạn (Tối đa 30s cho Story)"
                    } else {
                        "Cắt đoạn video"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (isInspecting) {
                        "Đang đọc thông số..."
                    } else {
                        "${VideoProcessor.formatDurationLabel(trimStartMs)} – ${VideoProcessor.formatDurationLabel(trimEndMs)} (${VideoProcessor.formatDurationLabel(selectedSpanMs)})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                )
            }

            if (!isInspecting && (fileSizeBytes > 0L || estimatedOutBytes > 0L)) {
                val infoParts = buildList {
                    if (fileSizeBytes > 0L) {
                        add("Gốc: ${VideoProcessor.formatFileSizeLabel(fileSizeBytes)}")
                    }
                    if (estimatedOutBytes > 0L) {
                        add("Ước tính nén: ~${VideoProcessor.formatFileSizeLabel(estimatedOutBytes)}")
                    }
                }
                Text(
                    text = infoParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.68f),
                )
            }

            val trimGradient = remember {
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFF9D7BFF), Color(0xFFF43F5E)),
                )
            }
            val currentTrimStart by rememberUpdatedState(trimStartMs)
            val currentTrimEnd by rememberUpdatedState(trimEndMs)
            val trimEnabled = enabled && durationMs > minClipMs
            var draggingStartHandle by remember { mutableStateOf(true) }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .pointerInput(trimEnabled, safeDurationMs, minClipMs, maxClipMs) {
                        if (!trimEnabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                val startX = (currentTrimStart.toFloat() / safeDurationMs.toFloat()) * widthPx
                                val endX = (currentTrimEnd.toFloat() / safeDurationMs.toFloat()) * widthPx
                                draggingStartHandle = kotlin.math.abs(offset.x - startX) <= kotlin.math.abs(offset.x - endX)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                                val targetMs = (frac * safeDurationMs.toFloat()).toLong()
                                if (draggingStartHandle) {
                                    val nextStart = targetMs.coerceIn(0L, (currentTrimEnd - minClipMs).coerceAtLeast(0L))
                                    val nextEnd = if (currentTrimEnd - nextStart > maxClipMs) {
                                        (nextStart + maxClipMs).coerceAtMost(safeDurationMs)
                                    } else {
                                        currentTrimEnd
                                    }
                                    onTrimChanged(nextStart, nextEnd)
                                } else {
                                    val nextEnd = targetMs.coerceIn((currentTrimStart + minClipMs).coerceAtMost(safeDurationMs), safeDurationMs)
                                    val nextStart = if (nextEnd - currentTrimStart > maxClipMs) {
                                        (nextEnd - maxClipMs).coerceAtLeast(0L)
                                    } else {
                                        currentTrimStart
                                    }
                                    onTrimChanged(nextStart, nextEnd)
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                val startFrac = (trimStartMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
                val endFrac = (trimEndMs.coerceAtLeast(trimStartMs).toFloat() / safeDurationMs.toFloat()).coerceIn(startFrac, 1f)
                val handleWidthDp = 12.dp
                val startOffsetDp = (maxWidth * startFrac).coerceIn(0.dp, (maxWidth - handleWidthDp).coerceAtLeast(0.dp))
                val activeWidthDp = (maxWidth * (endFrac - startFrac)).coerceAtLeast(handleWidthDp * 2)
                val endOffsetDp = (maxWidth * endFrac - handleWidthDp).coerceIn(0.dp, (maxWidth - handleWidthDp).coerceAtLeast(0.dp))

                // Full track background pill
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)),
                )
                // Active selected trim window with subtle gradient tint + border
                Box(
                    modifier = Modifier
                        .padding(start = startOffsetDp)
                        .width(activeWidthDp.coerceAtMost((maxWidth - startOffsetDp).coerceAtLeast(handleWidthDp)))
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFF9D7BFF).copy(alpha = 0.28f),
                                    Color(0xFFF43F5E).copy(alpha = 0.28f),
                                ),
                            ),
                        )
                        .border(
                            width = 2.dp,
                            brush = trimGradient,
                            shape = RoundedCornerShape(10.dp),
                        ),
                )
                // Left rounded pill handle
                Box(
                    modifier = Modifier
                        .padding(start = startOffsetDp)
                        .width(handleWidthDp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 4.dp, bottomEnd = 4.dp))
                        .background(trimGradient),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.92f)),
                    )
                }
                // Right rounded pill handle
                Box(
                    modifier = Modifier
                        .padding(start = endOffsetDp)
                        .width(handleWidthDp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp))
                        .background(trimGradient),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.92f)),
                    )
                }
            }
        }

        // 2. Mute Original Audio + Quick Filters row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = muteOriginalAudio,
                onClick = onToggleMuteOriginal,
                enabled = enabled,
                label = { Text(if (muteOriginalAudio) "Đã tắt âm gốc" else "Tắt âm gốc") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    iconColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Âm thanh gốc",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(88.dp),
                )
                Slider(
                    value = if (muteOriginalAudio) 0f else originalVolume.coerceIn(0f, 1f),
                    onValueChange = onOriginalVolumeChange,
                    valueRange = 0f..1f,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${((if (muteOriginalAudio) 0f else originalVolume).coerceIn(0f, 1f) * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(36.dp),
                )
            }
            if (!selectedMusicTrackId.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Nhạc thêm vào",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(88.dp),
                    )
                    Slider(
                        value = musicVolume.coerceIn(0f, 1f),
                        onValueChange = onMusicVolumeChange,
                        valueRange = 0f..1f,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(musicVolume.coerceIn(0f, 1f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(36.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = muteOriginalAudio,
                onClick = onToggleMuteOriginal,
                enabled = enabled,
                leadingIcon = {
                    Icon(
                        imageVector = if (muteOriginalAudio) {
                            Icons.AutoMirrored.Filled.VolumeOff
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = if (muteOriginalAudio) "Đã tắt tiếng gốc" else "Tắt tiếng gốc",
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                border = FilterChipDefaults.filterChipBorder(
                    enabled = enabled,
                    selected = muteOriginalAudio,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                    borderWidth = 1.5.dp,
                    selectedBorderWidth = 1.5.dp,
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    iconColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )

            FilterChip(
                selected = showTextControls,
                onClick = onToggleTextControls,
                enabled = enabled,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.TextFields,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = if (textOverlays.any { it.text.isNotBlank() }) "Chữ (${textOverlays.count { it.text.isNotBlank() }})" else "Chèn chữ",
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                border = FilterChipDefaults.filterChipBorder(
                    enabled = enabled,
                    selected = showTextControls,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                    borderWidth = 1.5.dp,
                    selectedBorderWidth = 1.5.dp,
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    iconColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )

            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(QuickPhotoFilters, key = { it.id }, contentType = { "quick_filter_chip" }) { preset ->
                    val isPresetSelected = selectedFilter == preset
                    FilterChip(
                        selected = isPresetSelected,
                        onClick = { onSelectFilter(preset) },
                        enabled = enabled,
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = enabled,
                            selected = isPresetSelected,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                            borderWidth = 1.5.dp,
                            selectedBorderWidth = 1.5.dp,
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        }

        if (showTextControls) {
            TextOverlayEditorPanel(
                textOverlays = textOverlays,
                activeTextId = activeTextId,
                onSelectTextId = onSelectTextId,
                onAddTextOverlay = onAddTextOverlay,
                onUpdateTextOverlay = onUpdateTextOverlay,
                onRemoveTextOverlay = onRemoveTextOverlay,
                onHapticTick = {},
            )
        }

        // 3. Inline Background Music Strip + Full Server Music Library Picker
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Nhạc nền thư viện",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                OutlinedButton(
                    onClick = onOpenMusicLibrarySheet,
                    enabled = enabled,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Thêm nhạc",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "no_music") {
                    val selected = selectedMusicTrackId == null
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = enabled) { onSelectMusicTrack(null) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Không nhạc",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                items(serverTracks, key = { it.id }, contentType = { "inline_music_track" }) { track ->
                    val selected = selectedMusicTrackId == track.id
                    val isDownloading = downloadingInlineTrackId == track.id
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = enabled && downloadingInlineTrackId == null) {
                                if (MusicCacheManager.isTrackCached(context, track.id) || track.streamUrl.isBlank()) {
                                    onSelectMusicTrack(track.id)
                                } else {
                                    downloadingInlineTrackId = track.id
                                    scope.launch {
                                        runCatching {
                                            MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
                                        }.onSuccess {
                                            downloadingInlineTrackId = null
                                            onSelectMusicTrack(track.id)
                                        }.onFailure {
                                            downloadingInlineTrackId = null
                                        }
                                    }
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isDownloading) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (showAllowDownloadSwitch) {
            AllowDownloadSettingRow(
                allowDownload = allowDownload,
                hasSelectedMusic = !selectedMusicTrackId.isNullOrBlank(),
                enabled = enabled,
                onToggle = onToggleAllowDownload,
            )
        }
    }
}

@Composable
private fun AllowDownloadSettingRow(
    allowDownload: Boolean,
    hasSelectedMusic: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveChecked = allowDownload && !hasSelectedMusic
    val effectiveEnabled = enabled && !hasSelectedMusic
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Cho phép mọi người tải ảnh/video về máy",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when {
                        hasSelectedMusic -> "Bài viết có nhạc nền hệ thống sẽ tự động khóa tải về"
                        effectiveChecked -> "Người xem có thể lưu về thư viện máy"
                        else -> "Đã tắt quyền tải về đối với bài viết này"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = effectiveChecked,
                onCheckedChange = onToggle,
                enabled = effectiveEnabled,
            )
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
internal fun EditorMusicLibrarySheet(
    engine: SoulLinkEngine,
    selectedTrackId: String?,
    onSelectTrack: (RoyaltyFreeTrack?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var tracks by remember { mutableStateOf<ImmutableList<RoyaltyFreeTrack>>(RoyaltyFreeMusicCatalog.tracks.toImmutableList()) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var downloadingTrackId by remember { mutableStateOf<String?>(null) }
    var previewingTrackId by rememberSaveable { mutableStateOf(selectedTrackId) }
    var isPreviewPaused by rememberSaveable { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(0L) }
    var previewDurationMs by remember { mutableLongStateOf(0L) }
    var previewPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var resolvedPreviewUri by remember { mutableStateOf<Uri?>(null) }
    var cacheTick by remember { mutableIntStateOf(0) }
    var reloadTrigger by rememberSaveable { mutableIntStateOf(0) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val latestIsPreviewPaused by rememberUpdatedState(isPreviewPaused)

    LaunchedEffect(searchQuery, reloadTrigger) {
        if (searchQuery.isNotBlank()) delay(220L)
        isLoading = true
        loadError = null
        runCatching {
            fetchMusicLibraryFromServer(engine, searchQuery)
        }.onSuccess { fetched ->
            tracks = fetched.toImmutableList()
            isLoading = false
        }.onFailure { err ->
            isLoading = false
            loadError = err.message ?: "Không thể tải danh sách nhạc từ máy chủ"
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> isAppStopped = true
                Lifecycle.Event.ON_START -> isAppStopped = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(previewingTrackId, tracks, cacheTick) {
        val targetId = previewingTrackId
        if (targetId.isNullOrBlank()) {
            resolvedPreviewUri = null
            return@LaunchedEffect
        }
        val track = tracks.firstOrNull { it.id == targetId }
            ?: RoyaltyFreeMusicCatalog.findById(targetId)
        if (track == null) {
            resolvedPreviewUri = null
            return@LaunchedEffect
        }
        val cachedFile = MusicCacheManager.getCachedFile(context, track.id)
        if (cachedFile.exists() && cachedFile.length() < 4096L) {
            runCatching { cachedFile.delete() }
        }
        val cachedUri = MusicCacheManager.getCachedUriIfPresent(context, track.id)
        if (cachedUri != null) {
            resolvedPreviewUri = cachedUri
        } else if (track.streamUrl.isNotBlank()) {
            resolvedPreviewUri = null
            downloadingTrackId = track.id
            runCatching {
                MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
            }.onSuccess { localUri ->
                downloadingTrackId = null
                resolvedPreviewUri = localUri
            }.onFailure { err ->
                downloadingTrackId = null
                loadError = err.message ?: "Tải nhạc thất bại"
            }
        } else if (track.rawResId != 0) {
            resolvedPreviewUri = RawResourceDataSource.buildRawResourceUri(track.rawResId)
        } else {
            resolvedPreviewUri = null
        }
    }

    DisposableEffect(resolvedPreviewUri, isAppStopped) {
        val uri = resolvedPreviewUri
        if (isAppStopped || uri == null) {
            previewPositionMs = 0L
            previewDurationMs = 0L
            return@DisposableEffect onDispose {}
        }
        previewPositionMs = 0L
        previewDurationMs = 0L
        val player = createMusicPreviewExoPlayer(context, handleAudioFocus = true).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1.0f
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        previewDurationMs = duration.takeIf { it > 0L } ?: 0L
                        previewPositionMs = currentPosition.coerceAtLeast(0L)
                        if (!latestIsPreviewPaused) {
                            play()
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    previewPositionMs = currentPosition.coerceAtLeast(0L)
                    val dur = duration
                    if (dur > 0L) previewDurationMs = dur
                }

                override fun onPlayerError(error: PlaybackException) {
                    val detail = error.cause?.localizedMessage ?: error.localizedMessage ?: "Lỗi giải mã âm thanh"
                    loadError = "Không thể phát nhạc (${error.errorCodeName}): $detail"
                    if (uri.scheme == "file") {
                        uri.path?.let { path -> runCatching { File(path).delete() } }
                        resolvedPreviewUri = null
                        cacheTick++
                    }
                }
            })
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = !latestIsPreviewPaused
            if (!latestIsPreviewPaused) {
                play()
            }
        }
        previewPlayer = player
        onDispose {
            player.stop()
            player.release()
            if (previewPlayer === player) previewPlayer = null
        }
    }

    LaunchedEffect(previewPlayer, isPreviewPaused) {
        val active = previewPlayer ?: return@LaunchedEffect
        active.volume = 1.0f
        if (isPreviewPaused) active.pause() else active.play()
        while (isActive) {
            previewPositionMs = active.currentPosition.coerceAtLeast(0L)
            previewDurationMs = active.duration.takeIf { it > 0L } ?: 0L
            delay(200L)
        }
    }

    fun startPreview(track: RoyaltyFreeTrack) {
        if (downloadingTrackId != null) return
        loadError = null
        if (previewingTrackId == track.id && resolvedPreviewUri != null) {
            isPreviewPaused = !isPreviewPaused
            return
        }
        val cachedFile = MusicCacheManager.getCachedFile(context, track.id)
        if (cachedFile.exists() && cachedFile.length() < 4096L) {
            runCatching { cachedFile.delete() }
        }
        val isCached = MusicCacheManager.isTrackCached(context, track.id)
        if (isCached || track.streamUrl.isBlank()) {
            isPreviewPaused = false
            previewingTrackId = track.id
            cacheTick++
            return
        }
        downloadingTrackId = track.id
        scope.launch {
            runCatching {
                MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
            }.onSuccess { localUri ->
                downloadingTrackId = null
                isPreviewPaused = false
                previewingTrackId = track.id
                resolvedPreviewUri = localUri
                cacheTick++
            }.onFailure { err ->
                downloadingTrackId = null
                loadError = err.message ?: "Tải nhạc thất bại"
            }
        }
    }

    val activePreviewTrack = remember(previewingTrackId, tracks) {
        tracks.firstOrNull { it.id == previewingTrackId }
            ?: RoyaltyFreeMusicCatalog.findById(previewingTrackId)
    }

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
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Thư viện nhạc Meyin",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Bấm vào bài hát để nghe trước rồi nhấn Áp dụng",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selectedTrackId != null || previewingTrackId != null) {
                    TextButton(onClick = { onSelectTrack(null) }) {
                        Text("Bỏ nhạc")
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm kiếm bài hát hoặc nghệ sĩ...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            loadError?.let { err ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { reloadTrigger++ }) {
                        Text("Thử lại")
                    }
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MeyinLoadingIndicator(modifier = Modifier.size(32.dp))
                }
            } else if (tracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Không có bài hát nào phù hợp",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    items(tracks, key = { it.id }, contentType = { "music_library_track" }) { track ->
                        val isPreviewing = track.id == previewingTrackId
                        val isDownloading = track.id == downloadingTrackId
                        val isCached = remember(track.id, cacheTick) {
                            MusicCacheManager.isTrackCached(context, track.id)
                        }
                        val sizeLabel = remember(track.sizeBytes) {
                            formatMusicSizeLabel(track.sizeBytes)
                        }
                        val subtitle = buildList {
                            add(track.genre)
                            add(track.durationLabel)
                            if (sizeLabel.isNotEmpty()) add(sizeLabel)
                        }.joinToString(" · ")

                        Surface(
                            color = if (isPreviewing) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(enabled = downloadingTrackId == null || isDownloading) {
                                    haptics.onSegmentTick()
                                    startPreview(track)
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                ) {
                                    if (isDownloading) {
                                        MeyinLoadingIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isPreviewing && !isPreviewPaused) {
                                                Icons.Default.Pause
                                            } else {
                                                Icons.Default.PlayArrow
                                            },
                                            contentDescription = if (isPreviewing && !isPreviewPaused) "Tạm dừng" else "Nghe trước",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Icon(
                                    imageVector = if (isCached) Icons.Default.CheckCircle else Icons.Default.Download,
                                    contentDescription = if (isCached) "Đã lưu trên máy" else "Tải xuống",
                                    tint = if (isCached) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp),
                                )

                                if (track.id == selectedTrackId) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Đang dùng",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (activePreviewTrack != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    isPreviewPaused = !isPreviewPaused
                                },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            ) {
                                Icon(
                                    imageVector = if (isPreviewPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = if (isPreviewPaused) "Phát tiếp" else "Tạm dừng",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activePreviewTrack.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val durationLabel = if (previewDurationMs > 0L) {
                                    "${formatMusicPositionLabel(previewPositionMs)} / ${formatMusicDurationLabel(previewDurationMs)}"
                                } else {
                                    "${formatMusicPositionLabel(previewPositionMs)} / ${activePreviewTrack.durationLabel}"
                                }
                                Text(
                                    text = durationLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(
                                onClick = {
                                    haptics.onPinUnlockSuccess()
                                    onSelectTrack(activePreviewTrack)
                                },
                                enabled = downloadingTrackId == null,
                            ) {
                                Text("Áp dụng")
                            }
                        }
                        if (previewDurationMs > 0L) {
                            Slider(
                                value = previewPositionMs.coerceIn(0L, previewDurationMs).toFloat(),
                                onValueChange = { targetPos ->
                                    val seekMs = targetPos.toLong()
                                    previewPositionMs = seekMs
                                    previewPlayer?.seekTo(seekMs)
                                },
                                valueRange = 0f..previewDurationMs.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
