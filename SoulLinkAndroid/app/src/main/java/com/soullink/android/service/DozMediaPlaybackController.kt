package com.soullink.android.service

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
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
)

object DozMediaPlaybackController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var currentEngine: SoulLinkEngine? = null
        private set

    private val _state = MutableStateFlow(DozMediaPlaybackState())
    val state: StateFlow<DozMediaPlaybackState> = _state.asStateFlow()

    private val _pipTogglePlayPauseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pipTogglePlayPauseEvents: SharedFlow<Unit> = _pipTogglePlayPauseEvents.asSharedFlow()

    private var mediaController: MediaController? = null
    private var isConnecting = false
    private var positionTickerJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPositionTicker() else stopPositionTicker()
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
            )
        }

        withController(appContext) { controller ->
            val metadataBuilder = MediaMetadata.Builder()
                .setTitle(cleanTitle)
                .setDisplayTitle(cleanTitle)
                .setArtist(cleanArtist)
                .setSubtitle(cleanArtist)

            artworkUrl?.takeIf { it.isNotBlank() }?.let { rawArt ->
                runCatching { Uri.parse(rawArt) }.getOrNull()?.let { uri ->
                    metadataBuilder.setArtworkUri(uri)
                }
            }

            val mediaItem = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(streamUrl)
                .setMediaMetadata(metadataBuilder.build())
                .build()

            controller.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.play()
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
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
