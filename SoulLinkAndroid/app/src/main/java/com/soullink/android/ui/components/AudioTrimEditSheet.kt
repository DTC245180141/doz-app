package com.soullink.android.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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

private val EditorOledBlack = Color(0xFF000000)
private val EditorOledCard = Color(0xFF0E0E0E)
private val EditorOledBorder = Color(0xFF1F1F1F)
private val EditorMutedText = Color(0xFF8E8E93)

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

    var isInspecting by remember { mutableStateOf(true) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var volumePercent by remember { mutableFloatStateOf(100f) }
    var fadeInOutEnabled by remember { mutableStateOf(false) }
    var titleInput by remember { mutableStateOf(initialTitle?.takeIf { it.isNotBlank() } ?: "") }
    var artistInput by remember { mutableStateOf(initialArtist?.takeIf { it.isNotBlank() } ?: "DoffZuck Studio") }

    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(0L) }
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
        previewPositionMs = 0L

        previewPlayer.setMediaItem(MediaItem.fromUri(sourceUri))
        previewPlayer.prepare()
        isInspecting = false
    }

    // Cập nhật vị trí nghe thử, dừng/lặp tại endMs và mô phỏng âm lượng + Fade In/Out
    LaunchedEffect(isPreviewPlaying, startMs, endMs, volumePercent, fadeInOutEnabled) {
        while (isActive && isPreviewPlaying) {
            val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
            previewPositionMs = pos
            if (endMs > startMs && pos >= endMs) {
                previewPlayer.pause()
                previewPlayer.seekTo(startMs)
                previewPositionMs = startMs
                isPreviewPlaying = false
                break
            }
            val baseVol = (volumePercent / 100f).coerceIn(0f, 1f)
            val clipDur = (endMs - startMs).coerceAtLeast(1L)
            val fadeDur = minOf(1_500L, clipDur / 3L)
            var env = baseVol
            if (fadeInOutEnabled && fadeDur > 0L) {
                val elapsed = (pos - startMs).coerceAtLeast(0L)
                val remaining = (endMs - pos).coerceAtLeast(0L)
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
            .background(EditorOledBlack)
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
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isFromVideo) "Tách nhạc từ video" else "Cắt & chỉnh sửa âm thanh",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Xuất M4A/AAC • Tối đa 320kbps",
                    style = MaterialTheme.typography.labelSmall,
                    color = EditorMutedText,
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = EditorOledBorder)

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
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                    Text(
                        text = "Đang phân tích track âm thanh...",
                        style = MaterialTheme.typography.bodySmall,
                        color = EditorMutedText,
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
                    color = EditorOledCard,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.5.dp, EditorOledBorder),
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
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Chọn đoạn cắt",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = "Thời lượng: ${formatMusicPositionLabel((endMs - startMs).coerceAtLeast(0L))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // Static / Lightweight Waveform Strip (an toàn cho máy yếu)
                        StaticAudioWaveformStrip(
                            startFraction = if (totalDurationMs > 0L) startMs.toFloat() / totalDurationMs else 0f,
                            endFraction = if (totalDurationMs > 0L) endMs.toFloat() / totalDurationMs else 1f,
                            playheadFraction = if (totalDurationMs > 0L) previewPositionMs.toFloat() / totalDurationMs else 0f,
                            barCount = if (perfProfile.isLowEndDevice) 28 else 42,
                        )

                        RangeSlider(
                            value = startMs.toFloat()..endMs.toFloat(),
                            onValueChange = { range ->
                                val minGap = 500f
                                val nextStart = range.start.coerceIn(0f, (totalDurationMs - minGap).coerceAtLeast(0f))
                                val nextEnd = range.endInclusive.coerceIn(nextStart + minGap, totalDurationMs.toFloat())
                                startMs = nextStart.toLong()
                                endMs = nextEnd.toLong()
                            },
                            onValueChangeFinished = {
                                previewPlayer.seekTo(startMs)
                                previewPositionMs = startMs
                            },
                            valueRange = 0f..totalDurationMs.toFloat().coerceAtLeast(1000f),
                            enabled = !isExporting,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White,
                                inactiveTrackColor = Color(0xFF2C2C2E),
                            ),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Bắt đầu: ${formatMusicPositionLabel(startMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EditorMutedText,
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
                                color = Color.White,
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
                                        tint = Color.Black,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (isPreviewPlaying) "Dừng nghe thử" else "Nghe thử",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
                                    )
                                }
                            }
                            Text(
                                text = "Kết thúc: ${formatMusicPositionLabel(endMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EditorMutedText,
                            )
                        }
                    }
                }

                // Volume & Fade Card
                Surface(
                    color = EditorOledCard,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.5.dp, EditorOledBorder),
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
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Âm lượng",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = "${volumePercent.roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        Slider(
                            value = volumePercent,
                            onValueChange = { volumePercent = it },
                            valueRange = 0f..200f,
                            enabled = !isExporting,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White,
                                inactiveTrackColor = Color(0xFF2C2C2E),
                            ),
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = EditorOledBorder)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Nhỏ dần đầu & cuối (Fade In / Out)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = "Mượt ~1.5 giây ở đầu và cuối đoạn cắt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EditorMutedText,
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
                                    checkedThumbColor = Color.Black,
                                    checkedTrackColor = Color.White,
                                    uncheckedThumbColor = EditorMutedText,
                                    uncheckedTrackColor = Color(0xFF1C1C1E),
                                ),
                            )
                        }
                    }
                }

                // Metadata Card
                Surface(
                    color = EditorOledCard,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.5.dp, EditorOledBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = EditorOledBorder,
                            focusedLabelColor = Color.White,
                            unfocusedLabelColor = EditorMutedText,
                            cursorColor = Color.White,
                        )
                        OutlinedTextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            label = { Text("Tên bài hát") },
                            singleLine = true,
                            enabled = !isExporting,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text("Nghệ sĩ") },
                            singleLine = true,
                            enabled = !isExporting,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (isExporting) {
                    Surface(
                        color = EditorOledCard,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.5.dp, EditorOledBorder),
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
                                    text = "Đang xử lý & xuất M4A (≤ 320kbps)...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                )
                                Text(
                                    text = "${(exportProgress * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { exportProgress.coerceIn(0f, 1f) },
                                color = Color.White,
                                trackColor = Color(0xFF2C2C2E),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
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
                                    targetBitrateBps = AudioProcessor.DEFAULT_EXPORT_BITRATE_BPS,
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
                                        err.localizedMessage?.takeIf { it.isNotBlank() }
                                            ?: "Không thể xuất tệp âm thanh.",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                },
                            )
                        }
                    },
                    enabled = !isExporting && (endMs > startMs),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                        disabledContainerColor = Color(0xFF2C2C2E),
                        disabledContentColor = EditorMutedText,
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
private fun StaticAudioWaveformStrip(
    startFraction: Float,
    endFraction: Float,
    playheadFraction: Float,
    barCount: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF070707))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until barCount) {
            val frac = i.toFloat() / (barCount - 1).coerceAtLeast(1)
            val inSelection = frac in startFraction..endFraction
            val nearPlayhead = abs(frac - playheadFraction) < (1.2f / barCount.coerceAtLeast(1))
            val amplitude = 0.28f + 0.72f * abs(sin(i * 0.65f))
            val barColor = when {
                nearPlayhead -> Color.White
                inSelection -> Color(0xFFD1D1D6)
                else -> Color(0xFF2C2C2E)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height((32f * amplitude).dp.coerceAtLeast(6.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor),
            )
        }
    }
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
