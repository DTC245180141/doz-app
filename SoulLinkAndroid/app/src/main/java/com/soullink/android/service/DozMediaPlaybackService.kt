package com.soullink.android.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.soullink.android.MainActivity
import com.soullink.android.ui.media.MediaCachePartition
import com.soullink.android.ui.media.MusicEqualizerManager
import com.soullink.android.ui.media.SoulLinkCacheManager

/**
 * Service phát nhạc & âm thanh nền chuẩn Media3 MediaSessionService.
 * Tự động đồng bộ MediaMetadata (title, artist, artworkUri) lên:
 * - Notification media player & Lock screen & Always-On Display (AOD)
 * - Các dạng "viên thuốc" hệ thống (Live Alerts, Origin Island, HyperIsland, Now Bar, Android 16 Live Updates).
 */
class DozMediaPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val appContext = applicationContext
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 12_000,
                /* bufferForPlaybackMs = */ 800,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val trackSelector = DefaultTrackSelector(appContext).apply {
            parameters = buildUponParameters()
                .setMaxAudioBitrate(320_000)
                .build()
        }

        val builder = ExoPlayer.Builder(appContext)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setLoadControl(loadControl)

        DozMediaPlaybackController.currentEngine?.let { engine ->
            val dataSourceFactory = SoulLinkCacheManager.buildVideoCacheDataSourceFactory(
                context = appContext,
                engine = engine,
                partition = MediaCachePartition.FEED,
            )
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        }

        val exoPlayer = builder.build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    MusicEqualizerManager.attachToAudioSession(appContext, audioSessionId)
                }
            })
        }
        MusicEqualizerManager.attachToAudioSession(appContext, exoPlayer.audioSessionId)
        player = exoPlayer

        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            appContext,
            2001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(appContext, exoPlayer)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        if (controllerInfo.packageName != packageName && controllerInfo.uid != android.os.Process.myUid()) {
            return null
        }
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val activePlayer = mediaSession?.player
        if (activePlayer == null || !activePlayer.playWhenReady || activePlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        MusicEqualizerManager.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        player = null
        super.onDestroy()
    }
}
