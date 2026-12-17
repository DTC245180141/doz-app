package com.soullink.android.service

import android.content.ComponentName
import android.content.Context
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
import uniffi.soullink_core.SoulLinkEngine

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
)

object DozMediaPlaybackController {
    const val MAX_AUDIO_BITRATE_KBPS = 320

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var currentEngine: SoulLinkEngine? = null
        private set

    private val _state = MutableStateFlow(DozMediaPlaybackState())
    val state: StateFlow<DozMediaPlaybackState> = _state.asStateFlow()

    private val _pipTogglePlayPauseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pipTogglePlayPauseEvents: SharedFlow<Unit> = _pipTogglePlayPauseEvents.asSharedFlow()

    private val _musicPlaybackStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val musicPlaybackStartedEvents: SharedFlow<Unit> = _musicPlaybackStartedEvents.asSharedFlow()

    private var activeQueue: List<DozMusicQueueItem> = emptyList()
    private var mediaController: MediaController? = null
    private var isConnecting = false
    private var positionTickerJob: Job? = null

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
            val dur = controller.duration.coerceAtLeast(0L)
            val pos = controller.currentPosition.coerceAtLeast(0L)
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
            _state.update {
                it.copy(
                    mediaId = nextId,
                    title = nextTitle.ifBlank { "DoffZuck Audio" },
                    artist = nextArtist.ifBlank { "DoffZuck" },
                    artworkUrl = nextArtwork,
                    queueIndex = index,
                    queueSize = controller.mediaItemCount,
                    positionMs = controller.currentPosition.coerceAtLeast(0L),
                    durationMs = dur,
                    formatLabel = queueItem?.formatLabel?.takeIf { f -> f.isNotBlank() } ?: it.formatLabel,
                    bitrateKbps = queueItem?.estimatedBitrateKbps
                        ?.takeIf { b -> b > 0 }
                        ?.coerceAtMost(MAX_AUDIO_BITRATE_KBPS)
                        ?: it.bitrateKbps,
                )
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

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(appendMaxBitrateCap(streamUrl))
            .setMediaMetadata(metadataBuilder.build())
            .build()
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
        val cleanTitle = title.ifBlank { "DoffZuck Audio" }
        val cleanArtist = artist.ifBlank { "DoffZuck" }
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
        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                isBackgroundAudioOnly = true,
                mediaId = mediaId,
                title = cleanTitle,
                artist = cleanArtist,
                artworkUrl = artworkUrl,
                positionMs = startPositionMs.coerceAtLeast(0L),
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
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val normalizedQueue = tracks.map { item ->
            val fmt = item.formatLabel.ifBlank { inferAudioFormatLabel(item.streamUrl).ifBlank { "MP3" } }
            val bitrate = if (item.estimatedBitrateKbps > 0) {
                item.estimatedBitrateKbps.coerceIn(32, MAX_AUDIO_BITRATE_KBPS)
            } else {
                MAX_AUDIO_BITRATE_KBPS
            }
            item.copy(
                title = item.title.ifBlank { "DoffZuck Audio" },
                artist = item.artist.ifBlank { "DoffZuck" },
                formatLabel = fmt,
                estimatedBitrateKbps = bitrate,
            )
        }
        activeQueue = normalizedQueue
        val selected = normalizedQueue[safeIndex]
        val targetRepeatMode = _state.value.repeatMode

        _musicPlaybackStartedEvents.tryEmit(Unit)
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
        mediaController?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun stopAndClear() {
        stopPositionTicker()
        activeQueue = emptyList()
        mediaController?.let { controller ->
            runCatching {
                controller.stop()
                controller.clearMediaItems()
            }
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
        mediaController?.let { existing ->
            onReady(existing)
            return
        }
        if (isConnecting) {
            scope.launch {
                var attempts = 0
                while (mediaController == null && attempts < 20) {
                    delay(100)
                    attempts++
                }
                mediaController?.let(onReady)
            }
            return
        }
        isConnecting = true
        val token = SessionToken(
            appContext,
            ComponentName(appContext, DozMediaPlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        future.addListener(
            {
                isConnecting = false
                val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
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
                _state.update {
                    it.copy(
                        positionMs = controller.currentPosition.coerceAtLeast(0L),
                        durationMs = if (dur > 0L) dur else it.durationMs,
                    )
                }
                delay(500L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }
}
