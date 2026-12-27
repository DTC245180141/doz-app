package com.soullink.android.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.media.AudioProcessor
import com.soullink.android.ui.media.LocalMusicLibraryStore
import com.soullink.android.ui.media.rememberPerformanceProfile
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class MeyinAudioQualityOption(
    val id: String,
    val label: String,
    val description: String,
    val bitrateBps: Int,
) {
    LOW("128k", "Tiết kiệm (128 kbps)", "Dung lượng nhỏ, phù hợp nghe di động", 128_000),
    MEDIUM("192k", "Cân bằng (192 kbps)", "Chất lượng tốt, dung lượng vừa phải", 192_000),
    HIGH("256k", "Cao (256 kbps)", "Âm thanh sắc nét, khuyến nghị", 256_000),
    MAX("320k", "Tối đa (320 kbps)", "Chi tiết cao nhất khi tách & xuất nhạc", 320_000),
    ;

    companion object {
        fun fromId(id: String?): MeyinAudioQualityOption =
            entries.firstOrNull { it.id == id } ?: HIGH
    }
}

internal object MeyinAudioQualityPrefs {
    private const val PREFS_NAME = "meyin_music_prefs"
    private const val KEY_QUALITY_ID = "audio_quality_id"

    fun getSelectedQuality(context: Context): MeyinAudioQualityOption {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return MeyinAudioQualityOption.fromId(prefs.getString(KEY_QUALITY_ID, MeyinAudioQualityOption.HIGH.id))
    }

    fun setSelectedQuality(context: Context, option: MeyinAudioQualityOption) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_QUALITY_ID, option.id).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTrimEditOverlay(
    sourceUri: Uri,
    isFromVideo: Boolean,
    initialTitle: String? = null,
    initialArtist: String? = null,
    onDismiss: () -> Unit,
    onSaved: (RoyaltyFreeTrack) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val perfProfile = rememberPerformanceProfile()
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val selectedQuality = remember { MeyinAudioQualityPrefs.getSelectedQuality(context) }

    var isInspecting by remember { mutableStateOf(true) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var volumePercent by remember { mutableFloatStateOf(100f) }
    var fadeInOutEnabled by remember { mutableStateOf(false) }
    var titleInput by remember { mutableStateOf(initialTitle?.takeIf { it.isNotBlank() } ?: "") }
    var artistInput by remember { mutableStateOf(initialArtist?.takeIf { it.isNotBlank() } ?: "Meyin Studio") }

    var isPreviewPlaying by remember { mutableStateOf(false) }
    val previewPositionMsState = remember { mutableLongStateOf(0L) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = !isExporting) {
        onDismiss()
    }

    val previewPlayer = remember {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            val attrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            setAudioAttributes(attrs, true)
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPreviewPlaying = isPlaying
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            runCatching {
                previewPlayer.stop()
                previewPlayer.release()
            }
        }
    }

    LaunchedEffect(sourceUri) {
        isInspecting = true
        val inspectedRes = runCatching {
            AudioProcessor.inspectAudioSource(context, sourceUri)
        }
        val inspected = inspectedRes.getOrNull()
        if (inspected == null || !inspected.hasAudioTrack) {
            Toast.makeText(
                context,
                if (isFromVideo) "Video này không có track âm thanh hợp lệ." else "Không thể đọc tệp âm thanh đã chọn.",
                Toast.LENGTH_SHORT,
            ).show()
            onDismiss()
            return@LaunchedEffect
        }

        val resolvedName = withContext(Dispatchers.IO) {
            resolveDisplayNameWithoutExt(context, sourceUri)
        }
        if (titleInput.isBlank()) {
            titleInput = resolvedName.ifBlank {
                if (isFromVideo) "Nhạc tách từ video" else "Đoạn nhạc đã cắt"
            }
        }

        val dur = inspected.durationMs.coerceAtLeast(1_000L)
        totalDurationMs = dur
        startMs = 0L
        endMs = dur
        previewPositionMsState.longValue = 0L

        previewPlayer.setMediaItem(MediaItem.fromUri(sourceUri))
        previewPlayer.prepare()
        isInspecting = false
    }

    val latestStartMs by rememberUpdatedState(startMs)
    val latestEndMs by rememberUpdatedState(endMs)
    val latestVolumePercent by rememberUpdatedState(volumePercent)
    val latestFadeInOutEnabled by rememberUpdatedState(fadeInOutEnabled)

    // Cập nhật vị trí nghe thử, dừng/lặp tại endMs và mô phỏng âm lượng + Fade In/Out (không hủy coroutine khi kéo slider)
    LaunchedEffect(isPreviewPlaying) {
        while (isActive && isPreviewPlaying) {
            val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
            previewPositionMsState.longValue = pos
            val curStart = latestStartMs
            val curEnd = latestEndMs
            if (curEnd > curStart && pos >= curEnd) {
                previewPlayer.pause()
                previewPlayer.seekTo(curStart)
                previewPositionMsState.longValue = curStart
                isPreviewPlaying = false
                break
            }
            val baseVol = (latestVolumePercent / 100f).coerceIn(0f, 1f)
            val clipDur = (curEnd - curStart).coerceAtLeast(1L)
            val fadeDur = minOf(1_500L, clipDur / 3L)
            var env = baseVol
            if (latestFadeInOutEnabled && fadeDur > 0L) {
                val elapsed = (pos - curStart).coerceAtLeast(0L)
                val remaining = (curEnd - pos).coerceAtLeast(0L)
                if (elapsed < fadeDur) {
                    env *= (elapsed.toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f)
                } else if (remaining < fadeDur) {
                    env *= (remaining.toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f)
                }
            }
            previewPlayer.volume = env
            delay(60L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { if (!isExporting) onDismiss() },
                enabled = !isExporting,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Đóng",
                    tint = colorScheme.onBackground,
                )
            }
            Text(
                text = if (isFromVideo) "Tách nhạc từ video" else "Cắt & chỉnh sửa âm thanh",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)

        if (isInspecting) {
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
                    MeyinLoadingIndicator(color = colorScheme.onBackground, strokeWidth = 2.dp)
                    Text(
                        text = "Đang phân tích track âm thanh...",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Trim Range Card
                Surface(
                    color = colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.6.dp, colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = null,
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Chọn đoạn cắt",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = "Thời lượng: ${formatMusicPositionLabel((endMs - startMs).coerceAtLeast(0L))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // Static / Lightweight Waveform Strip vẽ thẳng trong pha Draw (không tạo 42 Box / không recompose khi nghe thử)
                        val barCount = if (perfProfile.isLowEndDevice) 28 else 42
                        StaticAudioWaveformStrip(
                            startFraction = if (totalDurationMs > 0L) startMs.toFloat() / totalDurationMs else 0f,
                            endFraction = if (totalDurationMs > 0L) endMs.toFloat() / totalDurationMs else 1f,
                            playheadFractionProvider = {
                                if (totalDurationMs > 0L) {
                                    previewPositionMsState.longValue.toFloat() / totalDurationMs
                                } else {
                                    0f
                                }
                            },
                            barCount = barCount,
                        )

                        val activeTrackColor = colorScheme.onSurface
                        val inactiveTrackColor = colorScheme.outlineVariant
                        val thumbColor = colorScheme.onSurface
                        val trackRangeMax = totalDurationMs.toFloat().coerceAtLeast(1000f)

                        SlimTrimRangeSlider(
                            startValue = startMs.toFloat().coerceIn(0f, trackRangeMax),
                            endValue = endMs.toFloat().coerceIn(0f, trackRangeMax),
                            maxValue = trackRangeMax,
                            minGap = 500f,
                            enabled = !isExporting,
                            activeTrackColor = activeTrackColor,
                            inactiveTrackColor = inactiveTrackColor,
                            thumbColor = thumbColor,
                            onRangeChange = { nextStart, nextEnd ->
                                startMs = nextStart.toLong()
                                endMs = nextEnd.toLong()
                            },
                            onChangeFinished = {
                                previewPlayer.seekTo(startMs)
                                previewPositionMsState.longValue = startMs
                            },
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Bắt đầu: ${formatMusicPositionLabel(startMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                onClick = {
                                    haptics.onSegmentTick()
                                    if (isPreviewPlaying) {
                                        previewPlayer.pause()
                                    } else {
                                        DozMediaPlaybackController.pauseIfPlaying()
                                        if (previewPlayer.currentPosition < startMs || previewPlayer.currentPosition >= endMs) {
                                            previewPlayer.seekTo(startMs)
                                        }
                                        previewPlayer.play()
                                    }
                                },
                                shape = CircleShape,
                                color = colorScheme.onBackground,
                                enabled = !isExporting,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = colorScheme.background,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (isPreviewPlaying) "Dừng nghe thử" else "Nghe thử",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.background,
                                    )
                                }
                            }
                            Text(
                                text = "Kết thúc: ${formatMusicPositionLabel(endMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Volume & Fade Card
                Surface(
                    color = colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.6.dp, colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                    imageVector = Icons.Rounded.VolumeUp,
                                    contentDescription = null,
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Âm lượng",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = "${volumePercent.roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface,
                            )
                        }

                        val volActiveColor = colorScheme.onSurface
                        val volInactiveColor = colorScheme.outlineVariant
                        SlimVolumeSlider(
                            value = volumePercent.coerceIn(0f, 200f),
                            maxValue = 200f,
                            enabled = !isExporting,
                            activeColor = volActiveColor,
                            inactiveColor = volInactiveColor,
                            onValueChange = { volumePercent = it },
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    text = "Nhỏ dần đầu & cuối (Fade In / Out)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = "Mượt ~1.5 giây ở đầu và cuối đoạn cắt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = fadeInOutEnabled,
                                onCheckedChange = {
                                    haptics.onSegmentTick()
                                    fadeInOutEnabled = it
                                },
                                enabled = !isExporting,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colorScheme.background,
                                    checkedTrackColor = colorScheme.onBackground,
                                    uncheckedThumbColor = colorScheme.onSurfaceVariant,
                                    uncheckedTrackColor = colorScheme.surfaceVariant,
                                    uncheckedBorderColor = colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.scale(0.82f),
                            )
                        }
                    }
                }

                // Metadata Card
                Surface(
                    color = colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.6.dp, colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface,
                            focusedBorderColor = colorScheme.onSurface,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedLabelColor = colorScheme.onSurface,
                            unfocusedLabelColor = colorScheme.onSurfaceVariant,
                            cursorColor = colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            label = { Text("Tên bài hát") },
                            singleLine = true,
                            enabled = !isExporting,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text("Nghệ sĩ") },
                            singleLine = true,
                            enabled = !isExporting,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (isExporting) {
                    Surface(
                        color = colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.6.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Đang xử lý âm thanh...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = "${(exportProgress * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { exportProgress.coerceIn(0f, 1f) },
                                color = colorScheme.onBackground,
                                trackColor = colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        if (isExporting) return@Button
                        previewPlayer.pause()
                        isPreviewPlaying = false
                        isExporting = true
                        exportProgress = 0.05f

                        scope.launch {
                            val trackId = "local_${UUID.randomUUID()}"
                            val outFile = LocalMusicLibraryStore.createTargetOutputFile(context, trackId)
                            val result = runCatching {
                                AudioProcessor.extractAndEditAudioToM4a(
                                    context = context,
                                    inputUri = sourceUri,
                                    outputFile = outFile,
                                    startMs = startMs,
                                    endMs = endMs,
                                    volumeGain = volumePercent / 100f,
                                    fadeInOutEnabled = fadeInOutEnabled,
                                    targetBitrateBps = selectedQuality.bitrateBps,
                                    onProgress = { p -> exportProgress = p },
                                )
                                LocalMusicLibraryStore.saveLocalTrack(
                                    context = context,
                                    id = trackId,
                                    title = titleInput,
                                    artist = artistInput,
                                    audioFile = outFile,
                                    durationMs = (endMs - startMs).coerceAtLeast(1_000L),
                                )
                            }
                            isExporting = false
                            result.fold(
                                onSuccess = { saved ->
                                    haptics.onPinUnlockSuccess()
                                    Toast.makeText(
                                        context,
                                        "Đã lưu \"${saved.title}\" vào thư viện nhạc",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    onSaved(saved)
                                },
                                onFailure = { err ->
                                    haptics.onPinUnlockError()
                                    Toast.makeText(
                                        context,
                                        AudioProcessor.toFriendlyAudioErrorMessage(err),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                },
                            )
                        }
                    },
                    enabled = !isExporting && (endMs > startMs),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.onBackground,
                        contentColor = colorScheme.background,
                        disabledContainerColor = colorScheme.surfaceVariant,
                        disabledContentColor = colorScheme.onSurfaceVariant,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "Lưu vào thư viện nhạc",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlimTrimRangeSlider(
    startValue: Float,
    endValue: Float,
    maxValue: Float,
    minGap: Float,
    enabled: Boolean,
    activeTrackColor: androidx.compose.ui.graphics.Color,
    inactiveTrackColor: androidx.compose.ui.graphics.Color,
    thumbColor: androidx.compose.ui.graphics.Color,
    onRangeChange: (Float, Float) -> Unit,
    onChangeFinished: () -> Unit,
) {
    val currentStart by rememberUpdatedState(startValue)
    val currentEnd by rememberUpdatedState(endValue)
    val currentOnRangeChange by rememberUpdatedState(onRangeChange)
    val currentOnFinished by rememberUpdatedState(onChangeFinished)
    val density = LocalDensity.current
    val thumbWidthPx = remember(density) { with(density) { 4.dp.toPx() } }
    val thumbHeightPx = remember(density) { with(density) { 18.dp.toPx() } }
    val widthPxState = remember { mutableFloatStateOf(0f) }

    val gestureModifier = if (enabled) {
        Modifier.pointerInput(maxValue, minGap, thumbWidthPx) {
            var draggingStart = true
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    val w = widthPxState.floatValue.coerceAtLeast(1f)
                    val usable = (w - thumbWidthPx).coerceAtLeast(1f)
                    val sX = (thumbWidthPx / 2f) + usable * (currentStart / maxValue.coerceAtLeast(1f))
                    val eX = (thumbWidthPx / 2f) + usable * (currentEnd / maxValue.coerceAtLeast(1f))
                    draggingStart = abs(offset.x - sX) <= abs(offset.x - eX)
                },
                onDragEnd = { currentOnFinished() },
                onDragCancel = { currentOnFinished() },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    val w = widthPxState.floatValue.coerceAtLeast(1f)
                    val usable = (w - thumbWidthPx).coerceAtLeast(1f)
                    val frac = ((change.position.x - thumbWidthPx / 2f) / usable).coerceIn(0f, 1f)
                    val mapped = frac * maxValue
                    if (draggingStart) {
                        val clamped = mapped.coerceIn(0f, (currentEnd - minGap).coerceAtLeast(0f))
                        currentOnRangeChange(clamped, currentEnd)
                    } else {
                        val clamped = mapped.coerceIn((currentStart + minGap).coerceAtMost(maxValue), maxValue)
                        currentOnRangeChange(currentStart, clamped)
                    }
                },
            )
        }
    } else {
        Modifier
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPxState.floatValue = it.width.toFloat() }
            .then(gestureModifier),
    ) {
        val usableWidthPx = (size.width - thumbWidthPx).coerceAtLeast(1f)
        val startFrac = (startValue / maxValue.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val endFrac = (endValue / maxValue.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val startCenterX = (thumbWidthPx / 2f) + usableWidthPx * startFrac
        val endCenterX = (thumbWidthPx / 2f) + usableWidthPx * endFrac
        val y = size.height / 2f
        val trackStroke = 3.dp.toPx()
        drawLine(
            color = inactiveTrackColor,
            start = Offset(thumbWidthPx / 2f, y),
            end = Offset(size.width - thumbWidthPx / 2f, y),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = activeTrackColor,
            start = Offset(startCenterX, y),
            end = Offset(endCenterX, y),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        val halfThumbW = thumbWidthPx / 2f
        val halfThumbH = thumbHeightPx / 2f
        val corner = CornerRadius(halfThumbW, halfThumbW)
        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(startCenterX - halfThumbW, y - halfThumbH),
            size = Size(thumbWidthPx, thumbHeightPx),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(endCenterX - halfThumbW, y - halfThumbH),
            size = Size(thumbWidthPx, thumbHeightPx),
            cornerRadius = corner,
        )
    }
}

@Composable
private fun SlimVolumeSlider(
    value: Float,
    maxValue: Float,
    enabled: Boolean,
    activeColor: androidx.compose.ui.graphics.Color,
    inactiveColor: androidx.compose.ui.graphics.Color,
    onValueChange: (Float) -> Unit,
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val density = LocalDensity.current
    val thumbRadiusPx = remember(density) { with(density) { 6.5.dp.toPx() } }
    val widthPxState = remember { mutableFloatStateOf(0f) }

    val gestureModifier = if (enabled) {
        Modifier
            .pointerInput(maxValue, thumbRadiusPx) {
                detectTapGestures { offset ->
                    val w = widthPxState.floatValue.coerceAtLeast(1f)
                    val usable = (w - thumbRadiusPx * 2f).coerceAtLeast(1f)
                    val nextFrac = ((offset.x - thumbRadiusPx) / usable).coerceIn(0f, 1f)
                    currentOnValueChange(nextFrac * maxValue)
                }
            }
            .pointerInput(maxValue, thumbRadiusPx) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val w = widthPxState.floatValue.coerceAtLeast(1f)
                    val usable = (w - thumbRadiusPx * 2f).coerceAtLeast(1f)
                    val nextFrac = ((change.position.x - thumbRadiusPx) / usable).coerceIn(0f, 1f)
                    currentOnValueChange(nextFrac * maxValue)
                }
            }
    } else {
        Modifier
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPxState.floatValue = it.width.toFloat() }
            .then(gestureModifier),
    ) {
        val usableWidthPx = (size.width - thumbRadiusPx * 2f).coerceAtLeast(1f)
        val frac = (value / maxValue.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val thumbCenterX = thumbRadiusPx + usableWidthPx * frac
        val y = size.height / 2f
        val trackStroke = 3.dp.toPx()
        drawLine(
            color = inactiveColor,
            start = Offset(thumbRadiusPx, y),
            end = Offset(size.width - thumbRadiusPx, y),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = activeColor,
            start = Offset(thumbRadiusPx, y),
            end = Offset(thumbCenterX, y),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = activeColor,
            radius = thumbRadiusPx,
            center = Offset(thumbCenterX, y),
        )
    }
}

@Composable
private fun StaticAudioWaveformStrip(
    startFraction: Float,
    endFraction: Float,
    playheadFractionProvider: () -> Float,
    barCount: Int,
) {
    val colorScheme = MaterialTheme.colorScheme
    val safeCount = barCount.coerceAtLeast(1)
    val amplitudes = remember(safeCount) {
        FloatArray(safeCount) { i -> 0.28f + 0.72f * abs(sin(i * 0.65f)) }
    }
    val playheadColor = colorScheme.onBackground
    val activeBarColor = colorScheme.onSurface.copy(alpha = 0.78f)
    val inactiveBarColor = colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val denom = (safeCount - 1).coerceAtLeast(1).toFloat()
    val playheadThreshold = 1.2f / safeCount.toFloat()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .drawBehind {
                val playheadFraction = playheadFractionProvider()
                val gap = 3.dp.toPx()
                val totalGap = gap * (safeCount - 1)
                val barW = ((size.width - totalGap) / safeCount).coerceAtLeast(1f)
                val minBarH = 6.dp.toPx()
                val corner = CornerRadius(barW / 2f, barW / 2f)
                val step = barW + gap
                for (i in 0 until safeCount) {
                    val frac = i / denom
                    val barH = (size.height * amplitudes[i]).coerceAtLeast(minBarH)
                    val color = when {
                        abs(frac - playheadFraction) < playheadThreshold -> playheadColor
                        frac in startFraction..endFraction -> activeBarColor
                        else -> inactiveBarColor
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(i * step, (size.height - barH) / 2f),
                        size = Size(barW, barH),
                        cornerRadius = corner,
                    )
                }
            },
    )
}

private fun resolveDisplayNameWithoutExt(context: Context, uri: Uri): String {
    val raw = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    return raw.substringBeforeLast('.').replace('_', ' ').trim()
}
