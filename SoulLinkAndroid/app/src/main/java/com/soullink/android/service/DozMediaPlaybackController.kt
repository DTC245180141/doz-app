package com.soullink.android.service

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.soullink.android.ui.preferences.SoulLinkPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class DozMusicQueueItem(
    val id: String,
    val title: String,
    val artist: String,
    val streamUrl: String,
    val artworkUrl: String? = null,
    val formatLabel: String = "",
    val estimatedBitrateKbps: Int = 0,
    val durationMs: Long = 0L,
)

data class DozMediaPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBackgroundAudioOnly: Boolean = false,
    val mediaId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlayingVideo: Boolean = false,
    val videoWidth: Int = 9,
    val videoHeight: Int = 16,
    val autoPipEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val shuffleEnabled: Boolean = false,
    val formatLabel: String = "",
    val bitrateKbps: Int = 0,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val sleepTimerEndMs: Long = 0L,
    val sleepTimerEndOfTrack: Boolean = false,
    val sleepTimerRemainingSeconds: Int = 0,
) {
    val isSleepTimerActive: Boolean
        get() = sleepTimerEndOfTrack || sleepTimerRemainingSeconds > 0
}

object DozMediaPlaybackController {
    const val MAX_AUDIO_BITRATE_KBPS = 320

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var currentEngine: SoulLinkEngine? = null
        private set

    private val _state = MutableStateFlow(DozMediaPlaybackState())
    val state: StateFlow<DozMediaPlaybackState> = _state.asStateFlow()

    /**
     * Tách riêng vị trí phát (cập nhật 500ms) và đồng hồ hẹn giờ (1000ms) khỏi [state]
     * để tránh làm recompose toàn bộ MusicScreen, DynamicMediaPill, Feed, Reels mỗi nửa giây.
     */
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _sleepTimerRemainingSeconds = MutableStateFlow(0)
    val sleepTimerRemainingSeconds: StateFlow<Int> = _sleepTimerRemainingSeconds.asStateFlow()

    private val _pipTogglePlayPauseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pipTogglePlayPauseEvents: SharedFlow<Unit> = _pipTogglePlayPauseEvents.asSharedFlow()

    private val _musicPlaybackStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val musicPlaybackStartedEvents: SharedFlow<Unit> = _musicPlaybackStartedEvents.asSharedFlow()

    private var activeQueue: List<DozMusicQueueItem> = emptyList()
    private var mediaController: MediaController? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var sessionGeneration: Long = 0L
    private var isConnecting = false
    private var positionTickerJob: Job? = null
    private var artworkFetchJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var appContextRef: Context? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startPositionTicker()
            } else {
                stopPositionTicker()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController ?: return
            if (playbackState == Player.STATE_ENDED && _state.value.sleepTimerEndOfTrack) {
                triggerSleepTimerPause()
                return
            }
            val dur = controller.duration.coerceAtLeast(0L)
            val pos = controller.currentPosition.coerceAtLeast(0L)
            _positionMs.value = pos
            _state.update {
                it.copy(
                    durationMs = if (dur > 0L) dur else it.durationMs,
                    positionMs = pos,
                    isActive = controller.mediaItemCount > 0 && playbackState != Player.STATE_IDLE,
                )
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && _state.value.sleepTimerEndOfTrack) {
                controller.pause()
                cancelSleepTimer()
                _state.update { it.copy(isPlaying = false) }
                return
            }
            val index = controller.currentMediaItemIndex
            val queueItem = activeQueue.getOrNull(index)
            val metadata = mediaItem?.mediaMetadata
            val nextTitle = queueItem?.title
                ?: metadata?.title?.toString()
                ?: _state.value.title
            val nextArtist = queueItem?.artist
                ?: metadata?.artist?.toString()
                ?: _state.value.artist
            val nextArtwork = queueItem?.artworkUrl
                ?: metadata?.artworkUri?.toString()
            val nextId = queueItem?.id ?: mediaItem?.mediaId.orEmpty()
            val dur = controller.duration.coerceAtLeast(0L).let {
                if (it > 0L) it else (queueItem?.durationMs ?: 0L)
            }
            val pos = controller.currentPosition.coerceAtLeast(0L)
            _positionMs.value = pos
            _state.update {
                it.copy(
                    mediaId = nextId,
                    title = nextTitle.ifBlank { "Meyin Audio" },
                    artist = nextArtist.ifBlank { "Meyin" },
                    artworkUrl = nextArtwork,
                    queueIndex = index,
                    queueSize = controller.mediaItemCount,
                    positionMs = pos,
                    durationMs = dur,
                    formatLabel = queueItem?.formatLabel?.takeIf { f -> f.isNotBlank() } ?: it.formatLabel,
                    bitrateKbps = queueItem?.estimatedBitrateKbps
                        ?.takeIf { b -> b > 0 }
                        ?.coerceAtMost(MAX_AUDIO_BITRATE_KBPS)
                        ?: it.bitrateKbps,
                )
            }
            if (!nextArtwork.isNullOrBlank() && index >= 0) {
                appContextRef?.let { ctx ->
                    syncArtworkBitmapToMediaItem(ctx, nextId, index, nextArtwork)
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            for (group in tracks.groups) {
                if (group.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && group.isSelected) {
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            val format = group.getTrackFormat(i)
                            val detectedBitrate = if (format.bitrate > 0) {
                                (format.bitrate / 1000).coerceIn(32, MAX_AUDIO_BITRATE_KBPS)
                            } else {
                                _state.value.bitrateKbps
                            }
                            val detectedFormat = inferAudioFormatLabel(
                                streamUrl = "",
                                mimeType = format.sampleMimeType,
                            ).ifBlank { _state.value.formatLabel }
                            _state.update {
                                it.copy(
                                    bitrateKbps = detectedBitrate,
                                    formatLabel = detectedFormat,
                                )
                            }
                            return
                        }
                    }
                }
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.update { it.copy(repeatMode = repeatMode) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
        }
    }

    fun attachEngine(engine: SoulLinkEngine) {
        currentEngine = engine
    }

    fun syncAutoPipPreference(context: Context) {
        val enabled = SoulLinkPreferences.isAutoPipEnabled(context)
        _state.update { it.copy(autoPipEnabled = enabled) }
    }

    fun setAutoPipEnabled(context: Context, enabled: Boolean) {
        SoulLinkPreferences.setAutoPipEnabled(context, enabled)
        _state.update { it.copy(autoPipEnabled = enabled) }
    }

    fun dispatchPipTogglePlayPause() {
        _pipTogglePlayPauseEvents.tryEmit(Unit)
    }

    fun updateVideoPipState(
        isPlayingVideo: Boolean,
        videoWidth: Int = 9,
        videoHeight: Int = 16,
    ) {
        _state.update { current ->
            current.copy(
                isPlayingVideo = isPlayingVideo,
                videoWidth = videoWidth.coerceAtLeast(1),
                videoHeight = videoHeight.coerceAtLeast(1),
            )
        }
    }

    fun appendMaxBitrateCap(streamUrl: String): String {
        val trimmed = streamUrl.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            if (trimmed.contains("max_bitrate=", ignoreCase = true)) return trimmed
            val separator = if (trimmed.contains('?')) '&' else '?'
            return "$trimmed${separator}max_bitrate=$MAX_AUDIO_BITRATE_KBPS"
        }
        return trimmed
    }

    fun inferAudioFormatLabel(streamUrl: String, mimeType: String? = null): String {
        val mime = mimeType?.lowercase().orEmpty()
        when {
            mime.contains("mpeg") || mime.contains("mp3") -> return "MP3"
            mime.contains("aac") -> return "AAC"
            mime.contains("mp4") || mime.contains("m4a") -> return "M4A"
            mime.contains("opus") -> return "OPUS"
            mime.contains("ogg") || mime.contains("vorbis") -> return "OGG"
            mime.contains("flac") -> return "FLAC"
            mime.contains("wav") || mime.contains("pcm") -> return "WAV"
        }
        val cleanPath = streamUrl.substringBefore('?').lowercase()
        return when {
            cleanPath.endsWith(".mp3") -> "MP3"
            cleanPath.endsWith(".m4a") -> "M4A"
            cleanPath.endsWith(".aac") -> "AAC"
            cleanPath.endsWith(".opus") -> "OPUS"
            cleanPath.endsWith(".ogg") -> "OGG"
            cleanPath.endsWith(".flac") -> "FLAC"
            cleanPath.endsWith(".wav") -> "WAV"
            else -> ""
        }
    }

    private fun buildMediaItem(
        mediaId: String,
        streamUrl: String,
        title: String,
        artist: String,
        artworkUrl: String?,
        artworkData: ByteArray? = null,
    ): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setArtist(artist)
            .setSubtitle(artist)

        artworkUrl?.takeIf { it.isNotBlank() }?.let { rawArt ->
            runCatching { Uri.parse(rawArt) }.getOrNull()?.let { uri ->
                metadataBuilder.setArtworkUri(uri)
            }
        }
        if (artworkData != null && artworkData.isNotEmpty()) {
            metadataBuilder.setArtworkData(artworkData, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(appendMaxBitrateCap(streamUrl))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun computeInSampleSize(srcWidth: Int, srcHeight: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = maxOf(srcWidth, srcHeight)
        while ((largest / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun decodeSampledBitmapFromBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun decodeSampledBitmapFromFile(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(path, opts)
    }

    private fun readStreamBounded(stream: java.io.InputStream, maxBytes: Int = 8 * 1024 * 1024): ByteArray? {
        val buffer = ByteArray(16 * 1024)
        var total = 0
        return ByteArrayOutputStream(32 * 1024).use { out ->
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private suspend fun loadArtworkJpegBytes(
        appContext: Context,
        artworkUrl: String,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val clean = artworkUrl.trim()
        if (clean.isEmpty()) return@withContext null
        val maxDim = 512
        val decoded = runCatching {
            when {
                clean.startsWith("content://", ignoreCase = true) ||
                    clean.startsWith("file://", ignoreCase = true) -> {
                    val rawBytes = appContext.contentResolver.openInputStream(Uri.parse(clean))?.use { stream ->
                        readStreamBounded(stream)
                    } ?: return@runCatching null
                    decodeSampledBitmapFromBytes(rawBytes, maxDim)
                }
                clean.startsWith("/") -> {
                    val engine = currentEngine
                    if (engine != null && (clean.startsWith("/uploads/") || clean.startsWith("/media/") || clean.startsWith("/api/"))) {
                        val bytes = engine.fetchProtectedMediaBytes(clean)
                        decodeSampledBitmapFromBytes(bytes, maxDim)
                    } else {
                        decodeSampledBitmapFromFile(clean, maxDim)
                    }
                }
                clean.startsWith("http://", ignoreCase = true) ||
                    clean.startsWith("https://", ignoreCase = true) -> {
                    val engine = currentEngine
                    if (engine != null && (clean.contains("/uploads/") || clean.contains("/media/"))) {
                        val bytes = engine.fetchProtectedMediaBytes(clean)
                        decodeSampledBitmapFromBytes(bytes, maxDim)
                    } else {
                        val conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8_000
                            readTimeout = 10_000
                            instanceFollowRedirects = true
                        }
                        try {
                            if (conn.responseCode in 200..299) {
                                val rawBytes = conn.inputStream.use { readStreamBounded(it) } ?: return@runCatching null
                                decodeSampledBitmapFromBytes(rawBytes, maxDim)
                            } else {
                                null
                            }
                        } finally {
                            conn.disconnect()
                        }
                    }
                }
                else -> null
            }
        }.getOrNull() ?: return@withContext null

        try {
            val w = decoded.width.coerceAtLeast(1)
            val h = decoded.height.coerceAtLeast(1)
            val scaled = if (w > maxDim || h > maxDim) {
                val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
                Bitmap.createScaledBitmap(decoded, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
            } else {
                decoded
            }
            try {
                ByteArrayOutputStream(32 * 1024).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
                    out.toByteArray()
                }
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    private fun syncArtworkBitmapToMediaItem(
        context: Context,
        mediaId: String,
        itemIndex: Int,
        artworkUrl: String,
    ) {
        val appContext = context.applicationContext
        artworkFetchJob?.cancel()
        artworkFetchJob = scope.launch {
            val jpegBytes = loadArtworkJpegBytes(appContext, artworkUrl) ?: return@launch
            val controller = mediaController ?: return@launch
            if (itemIndex !in 0 until controller.mediaItemCount) return@launch
            val existingItem = controller.getMediaItemAt(itemIndex)
            if (existingItem.mediaId != mediaId) return@launch
            val updatedMeta = existingItem.mediaMetadata.buildUpon()
                .setArtworkUri(Uri.parse(artworkUrl))
                .setArtworkData(jpegBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            val updatedItem = existingItem.buildUpon()
                .setMediaMetadata(updatedMeta)
                .build()
            controller.replaceMediaItem(itemIndex, updatedItem)
        }
    }

    fun updateTrackArtwork(
        context: Context,
        trackId: String,
        artworkUrl: String,
    ) {
        val cleanUrl = artworkUrl.trim()
        if (trackId.isBlank() || cleanUrl.isEmpty()) return
        val appContext = context.applicationContext
        appContextRef = appContext
        activeQueue = activeQueue.map { item ->
            if (item.id == trackId) item.copy(artworkUrl = cleanUrl) else item
        }
        val current = _state.value
        if (current.isActive && current.mediaId == trackId) {
            _state.update { it.copy(artworkUrl = cleanUrl) }
            val controller = mediaController
            if (controller != null) {
                val idx = controller.currentMediaItemIndex
                if (idx in 0 until controller.mediaItemCount) {
                    val existing = controller.getMediaItemAt(idx)
                    val nextMeta = existing.mediaMetadata.buildUpon()
                        .setArtworkUri(Uri.parse(cleanUrl))
                        .build()
                    controller.replaceMediaItem(idx, existing.buildUpon().setMediaMetadata(nextMeta).build())
                    syncArtworkBitmapToMediaItem(appContext, trackId, idx, cleanUrl)
                }
            }
        }
    }

    fun playBackgroundAudio(
        context: Context,
        engine: SoulLinkEngine?,
        mediaId: String,
        streamUrl: String,
        title: String,
        artist: String,
        artworkUrl: String?,
        startPositionMs: Long = 0L,
    ) {
        if (engine != null) currentEngine = engine
        val appContext = context.applicationContext
        appContextRef = appContext
        val cleanTitle = title.ifBlank { "Meyin Audio" }
        val cleanArtist = artist.ifBlank { "Meyin" }
        val formatLabel = inferAudioFormatLabel(streamUrl).ifBlank { "MP3" }
        activeQueue = listOf(
            DozMusicQueueItem(
                id = mediaId,
                title = cleanTitle,
                artist = cleanArtist,
                streamUrl = streamUrl,
                artworkUrl = artworkUrl,
                formatLabel = formatLabel,
                estimatedBitrateKbps = MAX_AUDIO_BITRATE_KBPS,
            )
        )

        _musicPlaybackStartedEvents.tryEmit(Unit)
        val safeStartPos = startPositionMs.coerceAtLeast(0L)
        _positionMs.value = safeStartPos
        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                isBackgroundAudioOnly = true,
                mediaId = mediaId,
                title = cleanTitle,
                artist = cleanArtist,
                artworkUrl = artworkUrl,
                positionMs = safeStartPos,
                formatLabel = formatLabel,
                bitrateKbps = MAX_AUDIO_BITRATE_KBPS,
                queueIndex = 0,
                queueSize = 1,
                repeatMode = Player.REPEAT_MODE_ONE,
            )
        }

        withController(appContext) { controller ->
            val mediaItem = buildMediaItem(
                mediaId = mediaId,
                streamUrl = streamUrl,
                title = cleanTitle,
                artist = cleanArtist,
                artworkUrl = artworkUrl,
            )
            controller.repeatMode = Player.REPEAT_MODE_ONE
            controller.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.play()
            if (!artworkUrl.isNullOrBlank()) {
                syncArtworkBitmapToMediaItem(appContext, mediaId, 0, artworkUrl)
            }
        }
    }

    fun playMusicQueue(
        context: Context,
        engine: SoulLinkEngine?,
        tracks: List<DozMusicQueueItem>,
        startIndex: Int = 0,
    ) {
        if (tracks.isEmpty()) return
        if (engine != null) currentEngine = engine
        val appContext = context.applicationContext
        appContextRef = appContext
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val normalizedQueue = tracks.map { item ->
            val fmt = item.formatLabel.ifBlank { inferAudioFormatLabel(item.streamUrl).ifBlank { "MP3" } }
            val bitrate = if (item.estimatedBitrateKbps > 0) {
                item.estimatedBitrateKbps.coerceIn(32, MAX_AUDIO_BITRATE_KBPS)
            } else {
                MAX_AUDIO_BITRATE_KBPS
            }
            item.copy(
                title = item.title.ifBlank { "Meyin Audio" },
                artist = item.artist.ifBlank { "Meyin" },
                formatLabel = fmt,
                estimatedBitrateKbps = bitrate,
            )
        }
        activeQueue = normalizedQueue
        val selected = normalizedQueue[safeIndex]
        val targetRepeatMode = _state.value.repeatMode

        _musicPlaybackStartedEvents.tryEmit(Unit)
        _positionMs.value = 0L
        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                isBackgroundAudioOnly = true,
                mediaId = selected.id,
                title = selected.title,
                artist = selected.artist,
                artworkUrl = selected.artworkUrl,
                positionMs = 0L,
                durationMs = selected.durationMs.coerceAtLeast(0L),
                formatLabel = selected.formatLabel,
                bitrateKbps = selected.estimatedBitrateKbps,
                queueIndex = safeIndex,
                queueSize = normalizedQueue.size,
            )
        }

        withController(appContext) { controller ->
            val mediaItems = normalizedQueue.map { item ->
                buildMediaItem(
                    mediaId = item.id,
                    streamUrl = item.streamUrl,
                    title = item.title,
                    artist = item.artist,
                    artworkUrl = item.artworkUrl,
                )
            }
            controller.repeatMode = targetRepeatMode
            controller.shuffleModeEnabled = _state.value.shuffleEnabled
            controller.setMediaItems(mediaItems, safeIndex, 0L)
            controller.prepare()
            controller.play()
            if (!selected.artworkUrl.isNullOrBlank()) {
                syncArtworkBitmapToMediaItem(appContext, selected.id, safeIndex, selected.artworkUrl)
            }
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            _musicPlaybackStartedEvents.tryEmit(Unit)
            controller.play()
        }
    }

    fun skipToNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            _musicPlaybackStartedEvents.tryEmit(Unit)
            controller.seekToNextMediaItem()
            if (!controller.isPlaying) controller.play()
        } else if (controller.mediaItemCount > 0) {
            _musicPlaybackStartedEvents.tryEmit(Unit)
            controller.seekTo(0, 0L)
            if (!controller.isPlaying) controller.play()
        }
    }

    fun skipToPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3_000L) {
            controller.seekTo(0L)
            return
        }
        if (controller.hasPreviousMediaItem()) {
            _musicPlaybackStartedEvents.tryEmit(Unit)
            controller.seekToPreviousMediaItem()
            if (!controller.isPlaying) controller.play()
        } else if (controller.mediaItemCount > 0) {
            _musicPlaybackStartedEvents.tryEmit(Unit)
            controller.seekTo(controller.mediaItemCount - 1, 0L)
            if (!controller.isPlaying) controller.play()
        }
    }

    fun cycleRepeatMode() {
        val nextMode = when (_state.value.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _state.update { it.copy(repeatMode = nextMode) }
        mediaController?.repeatMode = nextMode
    }

    fun toggleShuffle() {
        val nextShuffle = !_state.value.shuffleEnabled
        _state.update { it.copy(shuffleEnabled = nextShuffle) }
        mediaController?.shuffleModeEnabled = nextShuffle
    }

    /**
     * Tạm dừng trình phát nhạc nền khi có video có tiếng phát trong app,
     * giữ nguyên mediaItem và vị trí để người dùng có thể phát lại từ thông báo hoặc DynamicMediaPill.
     */
    fun pauseIfPlaying() {
        val controller = mediaController ?: return
        if (controller.isPlaying || controller.playWhenReady) {
            controller.pause()
            _state.update { it.copy(isPlaying = false) }
        }
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        mediaController?.seekTo(safePos)
        _positionMs.value = safePos
        _state.update { it.copy(positionMs = safePos) }
    }

    fun stopAndClear() {
        sessionGeneration += 1L
        stopPositionTicker()
        cancelSleepTimer()
        artworkFetchJob?.cancel()
        artworkFetchJob = null
        _positionMs.value = 0L
        activeQueue = emptyList()
        isConnecting = false
        val existingController = mediaController
        mediaController = null
        existingController?.let { controller ->
            runCatching {
                controller.removeListener(playerListener)
                controller.stop()
                controller.clearMediaItems()
            }
        }
        val futureToRelease = controllerFuture
        controllerFuture = null
        if (futureToRelease != null) {
            runCatching { MediaController.releaseFuture(futureToRelease) }
        }
        _state.update {
            it.copy(
                isActive = false,
                isPlaying = false,
                isBackgroundAudioOnly = false,
                mediaId = "",
                title = "",
                artist = "",
                artworkUrl = null,
                positionMs = 0L,
                durationMs = 0L,
                formatLabel = "",
                bitrateKbps = 0,
                queueIndex = -1,
                queueSize = 0,
            )
        }
    }

    private fun withController(
        appContext: Context,
        onReady: (MediaController) -> Unit,
    ) {
        val requestGeneration = sessionGeneration
        mediaController?.let { existing ->
            onReady(existing)
            return
        }
        if (isConnecting) {
            scope.launch {
                var attempts = 0
                while (mediaController == null && isConnecting && sessionGeneration == requestGeneration && attempts < 20) {
                    delay(100)
                    attempts++
                }
                if (sessionGeneration == requestGeneration) {
                    mediaController?.let(onReady)
                }
            }
            return
        }
        isConnecting = true
        val token = SessionToken(
            appContext,
            ComponentName(appContext, DozMediaPlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                if (controllerFuture !== future || sessionGeneration != requestGeneration) {
                    runCatching { MediaController.releaseFuture(future) }
                    return@addListener
                }
                isConnecting = false
                val controller = runCatching { future.get() }.getOrNull()
                if (controller == null) {
                    if (controllerFuture === future) {
                        controllerFuture = null
                    }
                    return@addListener
                }
                controller.addListener(playerListener)
                mediaController = controller
                onReady(controller)
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (true) {
                val controller = mediaController ?: break
                if (!controller.isPlaying) break
                val dur = controller.duration.coerceAtLeast(0L)
                val nextPos = controller.currentPosition.coerceAtLeast(0L)
                if (_positionMs.value != nextPos) {
                    _positionMs.value = nextPos
                }
                if (dur > 0L && _state.value.durationMs != dur) {
                    _state.update { it.copy(durationMs = dur) }
                }
                delay(500L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    fun setSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        sleepTimerJob?.cancel()
        val durationMs = minutes * 60_000L
        val endMs = System.currentTimeMillis() + durationMs
        val initialSec = minutes * 60
        _sleepTimerRemainingSeconds.value = initialSec
        _state.update {
            it.copy(
                sleepTimerEndMs = endMs,
                sleepTimerEndOfTrack = false,
                sleepTimerRemainingSeconds = initialSec,
            )
        }
        sleepTimerJob = scope.launch {
            while (true) {
                val remainingMs = endMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    triggerSleepTimerPause()
                    break
                }
                val remainingSec = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
                if (_sleepTimerRemainingSeconds.value != remainingSec) {
                    _sleepTimerRemainingSeconds.value = remainingSec
                }
                delay(1_000L)
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingSeconds.value = 0
        _state.update {
            it.copy(
                sleepTimerEndMs = 0L,
                sleepTimerEndOfTrack = true,
                sleepTimerRemainingSeconds = 0,
            )
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingSeconds.value = 0
        _state.update {
            it.copy(
                sleepTimerEndMs = 0L,
                sleepTimerEndOfTrack = false,
                sleepTimerRemainingSeconds = 0,
            )
        }
    }

    private fun triggerSleepTimerPause() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingSeconds.value = 0
        mediaController?.let { controller ->
            if (controller.isPlaying || controller.playWhenReady) {
                controller.pause()
            }
        }
        _state.update {
            it.copy(
                isPlaying = false,
                sleepTimerEndMs = 0L,
                sleepTimerEndOfTrack = false,
                sleepTimerRemainingSeconds = 0,
            )
        }
    }

    fun formatSleepTimerLabel(sleepTimerEndOfTrack: Boolean, remainingSeconds: Int): String? {
        if (sleepTimerEndOfTrack) return "Hết bài"
        if (remainingSeconds <= 0) return null
        val m = remainingSeconds / 60
        val s = remainingSeconds % 60
        return "%d:%02d".format(m, s)
    }

    fun formatSleepTimerLabel(state: DozMediaPlaybackState): String? =
        formatSleepTimerLabel(
            sleepTimerEndOfTrack = state.sleepTimerEndOfTrack,
            remainingSeconds = if (_sleepTimerRemainingSeconds.value > 0) {
                _sleepTimerRemainingSeconds.value
            } else {
                state.sleepTimerRemainingSeconds
            },
        )
}
