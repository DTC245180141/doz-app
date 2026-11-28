package com.soullink.android.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.annotation.RawRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.R
import com.soullink.android.SoulLinkApplication
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.isSessionExpiredBanner
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.BackgroundMediaUploadRequest
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaCachePartition
import com.soullink.android.ui.media.MediaCropAspect
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.MusicCacheManager
import com.soullink.android.ui.media.NormalizedCropRect
import com.soullink.android.ui.media.PhotoEditSpec
import com.soullink.android.ui.media.PhotoTextOverlaySpec
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.TextOverlayItem
import com.soullink.android.ui.media.TextOverlayRenderer
import com.soullink.android.ui.media.TextOverlayStyle
import com.soullink.android.ui.media.VideoEditSpec
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.liquidGlassBackdropSource
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import com.soullink.android.ui.util.formatPostTimestamp
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.StoryAuthorBucketRecord
import uniffi.soullink_core.StoryRecord
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val STORY_LIFETIME_MS = 24L * 60L * 60L * 1000L
private const val PHOTO_STORY_DURATION_MS = 6000L
private const val VIDEO_STORY_MAX_DURATION_MS = 30000L

@OptIn(UnstableApi::class)
private fun createStoryMusicExoPlayer(
    context: Context,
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

@Immutable
data class RoyaltyFreeTrack(
    val id: String,
    val title: String,
    val genre: String,
    val durationLabel: String,
    val streamUrl: String = "",
    @RawRes val rawResId: Int = 0,
    val artist: String? = null,
    val sizeBytes: Long = 0L,
)

internal fun formatMusicDurationLabel(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(1L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", m, s)
}

internal fun formatMusicPositionLabel(positionMs: Long): String {
    val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", m, s)
}

internal fun formatMusicSizeLabel(sizeBytes: Long): String {
    if (sizeBytes <= 0L) return ""
    val mb = sizeBytes.toFloat() / (1024f * 1024f)
    return if (mb >= 1f) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        "${(sizeBytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

internal suspend fun fetchMusicLibraryFromServer(
    engine: SoulLinkEngine,
    query: String = "",
): List<RoyaltyFreeTrack> {
    val trimmedQuery = query.trim()
    val endpoint = if (trimmedQuery.isEmpty()) {
        "/api/v1/music/library"
    } else {
        val encoded = withContext(Dispatchers.IO) {
            URLEncoder.encode(trimmedQuery, "UTF-8")
        }
        "/api/v1/music/library?q=$encoded"
    }
    val jsonStr = try {
        val bytes = engine.fetchProtectedMediaBytes(endpoint)
        String(bytes, Charsets.UTF_8)
    } catch (_: Throwable) {
        withContext(Dispatchers.IO) {
            val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }
                .getOrDefault("https://api.duanlqd.tech")
                .trimEnd('/')
            val url = URL("$baseUrl$endpoint")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.inputStream.bufferedReader().use { it.readText() }
        }
    }
    val root = JSONObject(jsonStr)
    val dataArray = root.optJSONArray("data") ?: return emptyList()
    val parsed = buildList {
        for (i in 0 until dataArray.length()) {
            val obj = dataArray.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val title = obj.optString("title").ifBlank { "Nhạc nền #$i" }
            val artist = obj.optString("artist").takeIf { it.isNotBlank() && it != "null" }
            val durationMs = obj.optLong("duration_ms", 0L).let {
                if (it > 0L) it else obj.optInt("duration_sec", 15).toLong() * 1000L
            }
            val sizeBytes = obj.optLong("size_bytes", 0L)
            val rawStreamUrl = obj.optString("stream_url").trim()
            val streamUrl = if (rawStreamUrl.isNotEmpty()) {
                MusicCacheManager.resolveStreamUrl(rawStreamUrl, engine)
            } else {
                ""
            }
            add(
                RoyaltyFreeTrack(
                    id = id,
                    title = title,
                    genre = artist ?: "Nhạc nền",
                    durationLabel = formatMusicDurationLabel(durationMs),
                    streamUrl = streamUrl,
                    rawResId = 0,
                    artist = artist,
                    sizeBytes = sizeBytes,
                )
            )
        }
    }
    if (trimmedQuery.isEmpty() && parsed.isNotEmpty()) {
        RoyaltyFreeMusicCatalog.setRemoteTracks(parsed)
    }
    return parsed
}

@Immutable
sealed interface MusicCatalogUiState {
    data object Loading : MusicCatalogUiState
    data class Success(val tracks: ImmutableList<RoyaltyFreeTrack>) : MusicCatalogUiState
    data object Empty : MusicCatalogUiState
    data class Error(val message: String) : MusicCatalogUiState
}

object RoyaltyFreeMusicCatalog {
    val defaultTracks: ImmutableList<RoyaltyFreeTrack> = persistentListOf(
        RoyaltyFreeTrack(
            id = "lofi_chill",
            title = "Lofi Rainy Cafe",
            genre = "Lo-fi Chill · 72 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_lofi_chill,
        ),
        RoyaltyFreeTrack(
            id = "warm_piano",
            title = "Warm Felt Piano",
            genre = "Piano · 68 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_warm_piano,
        ),
        RoyaltyFreeTrack(
            id = "acoustic_breeze",
            title = "Morning Acoustic",
            genre = "Acoustic · 84 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_acoustic_breeze,
        ),
        RoyaltyFreeTrack(
            id = "sunset_dream",
            title = "Golden Sunset",
            genre = "Dreamy Chill · 78 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_sunset_dream,
        ),
        RoyaltyFreeTrack(
            id = "midnight_moon",
            title = "Midnight Moon",
            genre = "Ambient · 64 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_midnight_moon,
        ),
        RoyaltyFreeTrack(
            id = "sweet_couple",
            title = "Sweet Moments",
            genre = "Romantic · 80 BPM",
            durationLabel = "0:12",
            streamUrl = "",
            rawResId = R.raw.story_sweet_couple,
        ),
    )

    private val remoteTracks = java.util.concurrent.CopyOnWriteArrayList<RoyaltyFreeTrack>()

    val tracks: List<RoyaltyFreeTrack>
        get() = if (remoteTracks.isNotEmpty()) remoteTracks else defaultTracks

    fun setRemoteTracks(newTracks: List<RoyaltyFreeTrack>) {
        remoteTracks.clear()
        remoteTracks.addAll(newTracks)
    }

    fun findById(id: String?): RoyaltyFreeTrack? {
        if (id.isNullOrBlank()) return null
        val found = remoteTracks.firstOrNull { it.id == id }
            ?: defaultTracks.firstOrNull { it.id == id }
        if (found != null) return found

        if (id.startsWith("snaptik.vn_") || id.endsWith(".mp3")) {
            val filename = if (id.endsWith(".mp3")) id else "$id.mp3"
            val titleClean = id.removePrefix("snaptik.vn_").removeSuffix(".mp3").replace('_', ' ').trim()
            val isDigitsOnly = titleClean.isNotEmpty() && titleClean.none { ch -> !ch.isDigit() && !ch.isWhitespace() }
            val finalTitle = if (isDigitsOnly) {
                "Nhạc xu hướng #$titleClean"
            } else if (titleClean.isNotEmpty()) {
                titleClean
            } else {
                "Nhạc nền"
            }
            return RoyaltyFreeTrack(
                id = id,
                title = finalTitle,
                genre = "Nhạc xu hướng",
                durationLabel = "0:15",
                streamUrl = "https://api.duanlqd.tech/media/music/$filename",
                rawResId = 0,
            )
        }
        return null
    }
}

enum class StoryMediaType {
    PHOTO,
    VIDEO,
}

@Immutable
data class StoryItemUiModel(
    val id: String,
    val authorId: String,
    val authorName: String,
    val authorUsername: String,
    val authorAvatarUrl: String?,
    val mediaType: StoryMediaType,
    val localFilePath: String = "",
    val mediaUrl: String = "",
    val thumbnailUrl: String? = null,
    val caption: String,
    val captionColorArgb: Long,
    val musicTrackId: String?,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val isMine: Boolean,
    val isArchived: Boolean = true,
    val isExpired: Boolean = false,
    val userReaction: String? = null,
    val totalReactions: Long = 0L,
)

@Immutable
data class StoryUserBucketUiModel(
    val authorId: String,
    val authorName: String,
    val authorUsername: String,
    val authorAvatarUrl: String?,
    val isMine: Boolean,
    val stories: ImmutableList<StoryItemUiModel>,
    val hasUnviewed: Boolean,
)

@Immutable
data class StoryViewerUiModel(
    val userId: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val viewedAtIso: String,
    val reactionType: String? = null,
)

@Immutable
data class StoryViewersUiState(
    val totalViews: Int = 0,
    val viewers: ImmutableList<StoryViewerUiModel> = persistentListOf(),
    val totalReactions: Int = 0,
    val reactionsCount: Map<String, Long> = emptyMap(),
    val isLoading: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val error: AppDiagnosticError? = null,
)

private suspend fun fetchStoryViewersRemote(
    engine: SoulLinkEngine,
    storyId: String,
): StoryViewersUiState = withContext(Dispatchers.IO) {
    coroutineScope {
        val viewersDeferred = async {
            val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/stories/$storyId/viewers")
            JSONObject(rawBytes.toString(Charsets.UTF_8))
        }
        val reactionsDeferred = async {
            runCatching {
                val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/stories/$storyId/reactions")
                JSONObject(rawBytes.toString(Charsets.UTF_8))
            }.getOrNull()
        }

        val root = viewersDeferred.await()
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").ifBlank { "Không thể tải danh sách người đã xem" }
            throw IllegalStateException(msg)
        }
        val data = root.optJSONObject("data") ?: JSONObject()
        val totalViews = data.optInt("total_views", 0).coerceAtLeast(0)
        var totalReactions = data.optInt("total_reactions", 0).coerceAtLeast(0)
        val reactionsCountMap = mutableMapOf<String, Long>()
        data.optJSONObject("reactions_count")?.let { rcObj ->
            for (k in rcObj.keys()) {
                reactionsCountMap[k] = rcObj.optLong(k, 0L)
            }
        }

        val reactorMap = mutableMapOf<String, StoryViewerUiModel>()
        val reactionsRoot = reactionsDeferred.await()
        if (reactionsRoot != null && reactionsRoot.optBoolean("success", false)) {
            val rData = reactionsRoot.optJSONObject("data")
            if (rData != null) {
                totalReactions = maxOf(totalReactions, rData.optInt("total_reactions", 0).coerceAtLeast(0))
                rData.optJSONObject("reactions_count")?.let { rcObj ->
                    reactionsCountMap.clear()
                    for (k in rcObj.keys()) {
                        reactionsCountMap[k] = rcObj.optLong(k, 0L)
                    }
                }
                val rArray = rData.optJSONArray("reactions")
                if (rArray != null) {
                    for (i in 0 until rArray.length()) {
                        val item = rArray.optJSONObject(i) ?: continue
                        val uid = if (item.isNull("user_id")) "" else item.optString("user_id").trim()
                        if (uid.isEmpty()) continue
                        val rt = if (item.isNull("reaction_type")) null else item.optString("reaction_type").trim().takeIf { it.isNotEmpty() }
                        reactorMap[uid] = StoryViewerUiModel(
                            userId = uid,
                            displayName = if (item.isNull("display_name")) "" else item.optString("display_name").trim(),
                            username = if (item.isNull("username")) "" else item.optString("username").trim(),
                            avatarUrl = if (item.isNull("avatar_url")) null else item.optString("avatar_url").trim().takeIf { it.isNotEmpty() },
                            isVerified = item.optBoolean("is_verified", false),
                            viewedAtIso = if (item.isNull("created_at")) "" else item.optString("created_at").trim(),
                            reactionType = rt,
                        )
                    }
                }
            }
        }

        val mergedList = mutableListOf<StoryViewerUiModel>()
        val seenIds = mutableSetOf<String>()
        val viewersArray = data.optJSONArray("viewers")
        if (viewersArray != null) {
            for (i in 0 until viewersArray.length()) {
                val item = viewersArray.optJSONObject(i) ?: continue
                val userId = if (item.isNull("user_id")) "" else item.optString("user_id").trim()
                if (userId.isEmpty()) continue
                seenIds.add(userId)
                val displayName = if (item.isNull("display_name")) "" else item.optString("display_name").trim()
                val username = if (item.isNull("username")) "" else item.optString("username").trim()
                val avatarUrl = if (item.isNull("avatar_url")) null else item.optString("avatar_url").trim().takeIf { it.isNotEmpty() }
                val viewedAtIso = if (item.isNull("viewed_at")) "" else item.optString("viewed_at").trim()
                val viewerReaction = (if (item.isNull("reaction_type")) null else item.optString("reaction_type").trim().takeIf { it.isNotEmpty() })
                    ?: reactorMap[userId]?.reactionType
                mergedList.add(
                    StoryViewerUiModel(
                        userId = userId,
                        displayName = displayName,
                        username = username,
                        avatarUrl = avatarUrl,
                        isVerified = item.optBoolean("is_verified", false),
                        viewedAtIso = viewedAtIso,
                        reactionType = viewerReaction,
                    ),
                )
            }
        }
        // Bổ sung những người đã thả cảm xúc nhưng chưa kịp ghi vào story_views
        for ((uid, reactor) in reactorMap) {
            if (uid !in seenIds) {
                mergedList.add(reactor)
            }
        }

        StoryViewersUiState(
            totalViews = maxOf(totalViews, mergedList.size),
            viewers = mergedList.toImmutableList(),
            totalReactions = maxOf(totalReactions, reactorMap.size),
            reactionsCount = reactionsCountMap.toMap(),
            isLoading = false,
            hasLoadedOnce = true,
            error = null,
        )
    }
}

private suspend fun reactToStoryRemote(
    engine: SoulLinkEngine,
    storyId: String,
    reactionType: String,
): Pair<String, Long> = withContext(Dispatchers.IO) {
    val path = "/api/v1/stories/$storyId/react"
    val body = JSONObject()
        .put("reaction_type", reactionType)
        .put("reaction", reactionType)
        .toString()
    val auth = engine.getMediaAuthHeaders(path)
    val signed = engine.signZeroTrustRequest("POST", path, body)
    val conn = (URL(auth.fullUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 20000
        doOutput = true
        setRequestProperty("Authorization", auth.authorization)
        setRequestProperty("x-device-id", signed.deviceId)
        setRequestProperty("x-timestamp", signed.timestamp)
        setRequestProperty("x-nonce", signed.nonce)
        setRequestProperty("x-signature", signed.signature)
        setRequestProperty("x-app-version-code", com.soullink.android.BuildConfig.VERSION_CODE.toString())
        setRequestProperty("x-app-version", com.soullink.android.BuildConfig.VERSION_NAME)
        setRequestProperty("x-platform", "android")
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Accept", "application/json")
    }
    conn.outputStream.use { os -> os.write(body.toByteArray(Charsets.UTF_8)) }
    val statusCode = conn.responseCode
    val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
    val respText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    if (statusCode !in 200..299) {
        val msg = runCatching { JSONObject(respText).optString("message") }.getOrNull()
            ?: "HTTP $statusCode: $respText"
        throw IllegalStateException(msg)
    }
    val data = JSONObject(respText).optJSONObject("data") ?: JSONObject()
    val savedReaction = data.optString("user_reaction", reactionType).ifBlank { reactionType }
    val totalReactions = data.optLong("total_reactions", 1L)
    savedReaction to totalReactions
}

fun StoryRecord.toUiModel(): StoryItemUiModel = StoryItemUiModel(
    id = id,
    authorId = authorId,
    authorName = authorDisplayName.ifBlank { authorUsername },
    authorUsername = authorUsername,
    authorAvatarUrl = authorAvatarUrl,
    mediaType = if (mediaType.equals("VIDEO", ignoreCase = true)) {
        StoryMediaType.VIDEO
    } else {
        StoryMediaType.PHOTO
    },
    localFilePath = "",
    mediaUrl = mediaUrl,
    thumbnailUrl = thumbnailUrl,
    caption = caption,
    captionColorArgb = captionColorArgb,
    musicTrackId = musicTrackId,
    createdAtMs = createdAtMs,
    expiresAtMs = expiresAtMs,
    isMine = isMine,
    isArchived = isArchived,
    isExpired = isExpired,
    userReaction = userReaction,
    totalReactions = totalReactions,
)

fun StoryAuthorBucketRecord.toUiModel(): StoryUserBucketUiModel = StoryUserBucketUiModel(
    authorId = authorId,
    authorName = if (isMine) "Tin của bạn" else authorDisplayName.ifBlank { authorUsername.ifBlank { "Bạn bè" } },
    authorUsername = authorUsername,
    authorAvatarUrl = authorAvatarUrl,
    isMine = isMine,
    stories = stories.map { it.toUiModel() }.toImmutableList(),
    hasUnviewed = hasUnviewed,
)

private suspend fun publishStoryFromHardwareMedia(
    context: Context,
    engine: SoulLinkEngine,
    mediaType: StoryMediaType,
    sourceUri: Uri,
    caption: String,
    captionColorArgb: Long,
    musicTrackId: String?,
    isPreExportedMedia: Boolean = false,
    preparedVideoThumbBytes: ByteArray? = null,
    preparedVideoWidth: Int = 0,
    preparedVideoHeight: Int = 0,
    preparedVideoDurationMs: Long = 0L,
    videoDurationHintMs: Long = 0L,
    photoEditSpec: PhotoEditSpec? = null,
    onStatusChange: (String) -> Unit = {},
): StoryItemUiModel = withContext(Dispatchers.IO) {
    val (uploadedMediaUrl, uploadedThumbUrl) = when (mediaType) {
        StoryMediaType.PHOTO -> {
            onStatusChange("Đang nén ảnh...")
            val webpBytes = if (isPreExportedMedia && sourceUri.scheme == "file") {
                sourceUri.path?.let { File(it) }?.takeIf { it.exists() }?.readBytes()
            } else {
                null
            } ?: ImageFilterProcessor.renderEditedPhotoWebpBytes(
                context = context,
                uri = sourceUri,
                editSpec = photoEditSpec ?: PhotoEditSpec(),
            )
            onStatusChange("Đang tải lên...")
            val url = engine.uploadPostImageBytes(webpBytes)
            url to null
        }
        StoryMediaType.VIDEO -> {
            val exportedPath = if (isPreExportedMedia && sourceUri.scheme == "file") {
                sourceUri.path?.takeIf { File(it).exists() }
            } else {
                null
            }
            val (uploaded, _) = VideoProcessor.compressAndUploadVideo(
                context = context,
                engine = engine,
                sourceUri = sourceUri,
                videoFilter = SoulLinkFilterPreset.ORIGINAL,
                preExportedFilePath = exportedPath,
                preExportedThumbBytes = preparedVideoThumbBytes,
                preExportedWidth = preparedVideoWidth,
                preExportedHeight = preparedVideoHeight,
                preExportedDurationMs = preparedVideoDurationMs,
                durationHintMs = maxOf(videoDurationHintMs, preparedVideoDurationMs),
                onStageChange = onStatusChange,
                onProgress = { progress ->
                    val pct = (progress * 100f).toInt().coerceIn(0, 100)
                    onStatusChange("Đang nén video ($pct%)...")
                },
                onUploadProgress = { pct ->
                    onStatusChange("Đang tải lên ($pct%)...")
                },
            )
            uploaded.videoUrl to uploaded.thumbnailUrl
        }
    }

    onStatusChange("Đang lưu Story...")

    engine.createStoryRemote(
        mediaType = if (mediaType == StoryMediaType.VIDEO) "VIDEO" else "PHOTO",
        mediaUrl = uploadedMediaUrl,
        thumbnailUrl = uploadedThumbUrl,
        caption = caption.trim(),
        captionColorArgb = captionColorArgb,
        musicTrackId = musicTrackId,
    ).toUiModel()
}

/**
 * Horizontal Story strip placed right above the Feed posts list.
 * Always opens with the current user's "Tạo Story" button, followed by active 24h stories.
 */
@Composable
fun StoryHorizontalStrip(
    buckets: ImmutableList<StoryUserBucketUiModel>,
    myDisplayName: String,
    myAvatarUrl: String?,
    imageLoader: ImageLoader,
    motionState: LiquidGlassMotionState,
    onCreateStoryClick: () -> Unit,
    onOpenBucket: (Int) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenTextComposer: () -> Unit = {},
    onPickPostImage: () -> Unit = {},
    onPickPostVideo: () -> Unit = {},
    onOpenPostCamera: () -> Unit = {},
    storyUploadProgress: Float? = null,
    storyUploadStatusLabel: String? = null,
    onCancelStoryUpload: () -> Unit = {},
) {
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        motionState = motionState,
        pressScaleEnabled = false,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {

                item(key = "create_story_btn") {
                    var showUploadActionMenu by remember { mutableStateOf(false) }
                    val isUploadingStory = storyUploadProgress != null
                    val animatedUploadProgress by animateFloatAsState(
                        targetValue = (storyUploadProgress ?: 0f).coerceIn(0f, 1f),
                        label = "createStoryUploadRing",
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(62.dp)
                            .iosPress(
                                scaleDown = IosPressScale.ICON_OR_SMALL,
                                alphaDown = IosPressScale.ALPHA_DOWN,
                            ) {
                                haptics.onSegmentTick()
                                if (isUploadingStory) {
                                    showUploadActionMenu = true
                                } else {
                                    onCreateStoryClick()
                                }
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .padding(vertical = 2.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(54.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = myAvatarUrl,
                                    displayName = myDisplayName.ifBlank { "Bạn" },
                                    imageLoader = imageLoader,
                                    sizeDp = 48,
                                )
                            }
                            if (isUploadingStory) {
                                CircularProgressIndicator(
                                    progress = { animatedUploadProgress },
                                    modifier = Modifier.fillMaxSize(),
                                    color = Color(0xFF1E88E5),
                                    trackColor = Color(0xFF1E88E5).copy(alpha = 0.22f),
                                    strokeWidth = 2.5.dp,
                                )
                            } else {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Tạo Story",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }

                            androidx.compose.material3.DropdownMenu(
                                expanded = showUploadActionMenu && isUploadingStory,
                                onDismissRequest = { showUploadActionMenu = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = storyUploadStatusLabel ?: "Đang tải Story lên...",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    },
                                    enabled = false,
                                    onClick = {},
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Hủy tải lên",
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showUploadActionMenu = false
                                        onCancelStoryUpload()
                                    },
                                )
                            }
                        }
                        Text(
                            text = if (isUploadingStory) {
                                "${((storyUploadProgress ?: 0f) * 100).toInt().coerceIn(0, 100)}%"
                            } else {
                                "Tạo Story"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                itemsIndexed(
                    items = buckets,
                    key = { _, bucket -> bucket.authorId },
                    contentType = { _, _ -> "story_bucket" },
                ) { bucketIndex, bucket ->
                    val latest = bucket.stories.lastOrNull()
                    val hasMusic = !latest?.musicTrackId.isNullOrBlank()
                    val ringBrush = if (bucket.hasUnviewed) {
                        Brush.linearGradient(
                            colors = listOf(
                                palette.heartColor,
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.tertiary,
                            ),
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                            ),
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(62.dp)
                            .iosPress(
                                scaleDown = IosPressScale.ICON_OR_SMALL,
                                alphaDown = IosPressScale.ALPHA_DOWN,
                            ) {
                                haptics.onSegmentTick()
                                if (bucketIndex >= 0) onOpenBucket(bucketIndex)
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .padding(vertical = 2.dp),
                    ) {
                        Box(modifier = Modifier.size(54.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .border(width = 2.dp, brush = ringBrush, shape = CircleShape)
                                    .padding(2.5.dp),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = bucket.authorAvatarUrl,
                                    displayName = bucket.authorName,
                                    imageLoader = imageLoader,
                                    sizeDp = 48,
                                )
                            }
                            if (hasMusic) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(palette.heartColor)
                                        .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MusicNote,
                                        contentDescription = "Có nhạc nền",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = bucket.authorName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (bucket.hasUnviewed) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private val StoryCaptionColors: ImmutableList<Long> = persistentListOf(
    0xFFFFFFFFL,
    0xFFFFD166L,
    0xFFFF6B8BL,
    0xFF72EFDDL,
    0xFFA0C4FFL,
)

private val StoryPhotoEditSpecSaver: Saver<PhotoEditSpec?, Any> = listSaver(
    save = { spec ->
        if (spec == null) emptyList()
        else listOf(
            spec.rotationDegrees,
            spec.cropAspect.id,
            spec.cropRect.left,
            spec.cropRect.top,
            spec.cropRect.right,
            spec.cropRect.bottom,
            spec.filter.id,
            spec.textOverlay.text,
            spec.textOverlay.colorArgb,
            spec.textOverlay.offsetXFraction,
            spec.textOverlay.offsetYFraction,
        )
    },
    restore = { saved ->
        if (saved.size < 11) null
        else PhotoEditSpec(
            rotationDegrees = (saved[0] as? Int) ?: 0,
            cropAspect = MediaCropAspect.fromId(saved[1] as? String),
            cropRect = NormalizedCropRect(
                left = (saved[2] as? Float) ?: 0f,
                top = (saved[3] as? Float) ?: 0f,
                right = (saved[4] as? Float) ?: 1f,
                bottom = (saved[5] as? Float) ?: 1f,
            ),
            filter = SoulLinkFilterPreset.entries.firstOrNull { it.id == (saved[6] as? String) }
                ?: SoulLinkFilterPreset.ORIGINAL,
            textOverlay = PhotoTextOverlaySpec(
                text = (saved[7] as? String).orEmpty(),
                colorArgb = (saved[8] as? Long) ?: 0xFFFFFFFFL,
                offsetXFraction = (saved[9] as? Float) ?: 0.5f,
                offsetYFraction = (saved[10] as? Float) ?: 0.5f,
            ),
        )
    },
)

private val StoryVideoEditSpecSaver: Saver<VideoEditSpec?, Any> = listSaver(
    save = { spec ->
        if (spec == null) emptyList()
        else listOf(
            spec.trimStartMs,
            spec.trimEndMs,
            spec.muteOriginalAudio,
            spec.musicTrackRawResId ?: -1,
            spec.filter.id,
            spec.musicTrackUri.orEmpty(),
        )
    },
    restore = { saved ->
        if (saved.size < 5) null
        else {
            val rawRes = (saved[3] as? Int)?.takeIf { it > 0 }
            val musicUri = (saved.getOrNull(5) as? String)?.takeIf { it.isNotBlank() }
            VideoEditSpec(
                trimStartMs = (saved[0] as? Long) ?: 0L,
                trimEndMs = (saved[1] as? Long) ?: 0L,
                muteOriginalAudio = (saved[2] as? Boolean) ?: false,
                musicTrackRawResId = rawRes,
                musicTrackUri = musicUri,
                filter = SoulLinkFilterPreset.entries.firstOrNull { it.id == (saved[4] as? String) }
                    ?: SoulLinkFilterPreset.ORIGINAL,
            )
        }
    },
)

/**
 * Full-screen Story Creator:
 * - Pick photo or video from gallery, or record a short video with Camera.
 * - Add styled caption overlay text with color swatches.
 * - Attach royalty-free music from `res/raw/` with live ExoPlayer preview.
 */
@OptIn(UnstableApi::class)
@Composable
fun StoryCreatorDialog(
    engine: SoulLinkEngine,
    authorId: String,
    authorName: String,
    authorUsername: String,
    authorAvatarUrl: String?,
    onDismiss: () -> Unit,
    onStoryCreated: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val appMediaScope = remember(context) { SoulLinkApplication.getMediaScope(context) }

    var mediaUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var rawMediaUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var mediaType by rememberSaveable { mutableStateOf(StoryMediaType.PHOTO) }
    var isMediaPreExported by rememberSaveable { mutableStateOf(false) }
    var lastPhotoSpec by rememberSaveable(stateSaver = StoryPhotoEditSpecSaver) { mutableStateOf(null) }
    var lastVideoSpec by rememberSaveable(stateSaver = StoryVideoEditSpecSaver) { mutableStateOf(null) }
    var exportedVideoThumbBytes by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var exportedVideoWidth by rememberSaveable { mutableIntStateOf(0) }
    var exportedVideoHeight by rememberSaveable { mutableIntStateOf(0) }
    var exportedVideoDurationMs by rememberSaveable { mutableLongStateOf(0L) }
    var videoDurationHintMs by rememberSaveable { mutableLongStateOf(0L) }
    var exportedVideoFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var videoHasBakedMusic by rememberSaveable { mutableStateOf(false) }
    var editingDraft by rememberSaveable(stateSaver = MediaFilterDraftSaver) {
        mutableStateOf<MediaFilterDraft?>(null)
    }
    var caption by rememberSaveable { mutableStateOf("") }
    var captionColorArgb by rememberSaveable { mutableLongStateOf(0xFFFFFFFFL) }
    var showCaptionEditor by rememberSaveable { mutableStateOf(false) }
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedTrack = remember(selectedTrackId) { RoyaltyFreeMusicCatalog.findById(selectedTrackId) }
    var showMusicPicker by rememberSaveable { mutableStateOf(false) }

    val publishState by MediaTaskCoordinator.storyPublishState.collectAsState()
    val creatorScope = rememberCoroutineScope()
    var isRenderingPhotoWithMusic by remember { mutableStateOf(false) }
    var photoMusicRenderStage by remember { mutableStateOf<String?>(null) }
    val isPublishing = publishState.isPublishing || isRenderingPhotoWithMusic
    val publishButtonLabel = photoMusicRenderStage ?: publishState.publishButtonLabel
    var inspectDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    val diagnosticError = publishState.diagnosticError ?: inspectDiagnosticError
    var showInAppCamera by rememberSaveable { mutableStateOf(false) }

    val latestOnStoryCreated by rememberUpdatedState(onStoryCreated)
    LaunchedEffect(publishState.completedStory, publishState.resultConsumed) {
        val story = publishState.completedStory
        if (story != null && !publishState.resultConsumed) {
            MediaTaskCoordinator.consumeStoryPublishResult()
            MediaTaskCoordinator.resetStoryPublishFeedback()
            latestOnStoryCreated()
        }
    }

    fun handleStoryImageSelected(uri: Uri) {
        haptics.onSegmentTick()
        rawMediaUri = uri
        mediaUri = uri
        mediaType = StoryMediaType.PHOTO
        isMediaPreExported = false
        lastPhotoSpec = null
        lastVideoSpec = null
        exportedVideoThumbBytes = null
        exportedVideoWidth = 0
        exportedVideoHeight = 0
        exportedVideoDurationMs = 0L
        videoDurationHintMs = 0L
        exportedVideoFilePath?.let { VideoProcessor.cleanupTranscodeTempFile(File(it)) }
        exportedVideoFilePath = null
        videoHasBakedMusic = false
        inspectDiagnosticError = null
        MediaTaskCoordinator.resetStoryPublishFeedback()
        editingDraft = MediaFilterDraft.Photo(uri)
    }

    fun handleStoryVideoSelected(uri: Uri) {
        haptics.onSegmentTick()
        // Zero-copy: gán trực tiếp content:// hoặc file:// URI để mở trình chỉnh sửa/preview ngay lập tức
        rawMediaUri = uri
        mediaUri = uri
        mediaType = StoryMediaType.VIDEO
        isMediaPreExported = false
        lastPhotoSpec = null
        lastVideoSpec = null
        exportedVideoThumbBytes = null
        exportedVideoWidth = 0
        exportedVideoHeight = 0
        exportedVideoDurationMs = 0L
        videoDurationHintMs = 0L
        exportedVideoFilePath?.let { VideoProcessor.cleanupTranscodeTempFile(File(it)) }
        exportedVideoFilePath = null
        videoHasBakedMusic = false
        inspectDiagnosticError = null
        MediaTaskCoordinator.resetStoryPublishFeedback()
        editingDraft = MediaFilterDraft.Video(uri)

        appMediaScope.launch {
            runCatching {
                VideoProcessor.inspectVideoFast(context, uri)
            }.onSuccess { fastMeta ->
                if (rawMediaUri == uri) {
                    videoDurationHintMs = fastMeta.durationMs
                }
            }.onFailure { err ->
                if (rawMediaUri == uri) {
                    editingDraft = null
                    rawMediaUri = null
                    mediaUri = null
                    videoDurationHintMs = 0L
                    haptics.onPinUnlockError()
                    inspectDiagnosticError = err.toDiagnosticError(
                        featureName = "Upload_Video_Story",
                        endpointOrSource = "VideoProcessor.inspectVideoFast($uri)",
                    )
                }
            }
        }
    }

    // Tách riêng 2 launcher độc lập cho Ảnh và Video trong trình tạo Story -> mở ngay MediaEditorOverlay
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            handleStoryImageSelected(uri)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            handleStoryVideoSelected(uri)
        }
    }

    // Video preview ExoPlayer inside Creator: giải phóng buffer khi ON_STOP và khôi phục tại đúng vị trí khi ON_START
    var isCreatorStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var savedPreviewPosMs by rememberSaveable(mediaUri) { mutableLongStateOf(0L) }
    var previewPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var resolvedCreatorMusicUri by remember(selectedTrackId) { mutableStateOf<Uri?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> previewPlayer?.pause()
                Lifecycle.Event.ON_STOP -> {
                    savedPreviewPosMs = previewPlayer?.currentPosition?.coerceAtLeast(0L) ?: savedPreviewPosMs
                    isCreatorStopped = true
                }
                Lifecycle.Event.ON_START -> {
                    isCreatorStopped = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(mediaUri, mediaType, showMusicPicker, editingDraft, showInAppCamera, isCreatorStopped) {
        val uri = mediaUri
        if (uri == null || mediaType != StoryMediaType.VIDEO || showMusicPicker || editingDraft != null || showInAppCamera || isCreatorStopped) {
            previewPlayer?.let { active ->
                savedPreviewPosMs = active.currentPosition.coerceAtLeast(savedPreviewPosMs)
                active.stop()
                active.release()
            }
            previewPlayer = null
            return@DisposableEffect onDispose {}
        }
        val player = VideoProcessor.createLowRamExoPlayer(
            context = context,
            engine = engine,
            cachePartition = MediaCachePartition.NONE,
        ).apply {
            val videoAudioAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            setAudioAttributes(
                videoAudioAttrs,
                resolvedCreatorMusicUri == null && lastVideoSpec?.muteOriginalAudio != true,
            )
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (lastVideoSpec?.muteOriginalAudio == true) 0f else 1f
            setMediaItem(MediaItem.fromUri(uri))
            if (savedPreviewPosMs > 0L) {
                seekTo(savedPreviewPosMs)
            }
            prepare()
            playWhenReady = true
        }
        previewPlayer = player
        onDispose {
            savedPreviewPosMs = player.currentPosition.coerceAtLeast(0L)
            player.stop()
            player.release()
            if (previewPlayer === player) previewPlayer = null
        }
    }

    // Music preview ExoPlayer inside StoryCreatorDialog (cho cả Story Ảnh và Story Video chưa bake nhạc)
    LaunchedEffect(selectedTrackId) {
        val track = RoyaltyFreeMusicCatalog.findById(selectedTrackId)
        if (track == null) {
            resolvedCreatorMusicUri = null
            return@LaunchedEffect
        }
        MusicCacheManager.deleteCorruptCacheIfPresent(context, track.id)
        val cached = MusicCacheManager.getCachedUriIfPresent(context, track.id)
        resolvedCreatorMusicUri = when {
            cached != null -> cached
            track.streamUrl.isNotBlank() -> runCatching {
                MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
            }.onFailure { err ->
                Log.w("StoryCreatorMusic", "Không tải được nhạc nền ${track.id}: ${err.message}")
            }.getOrNull()
            track.rawResId != 0 -> RawResourceDataSource.buildRawResourceUri(track.rawResId)
            else -> null
        }
    }

    LaunchedEffect(previewPlayer, resolvedCreatorMusicUri, lastVideoSpec?.muteOriginalAudio) {
        previewPlayer?.let { player ->
            val videoAudioAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            player.setAudioAttributes(
                videoAudioAttrs,
                resolvedCreatorMusicUri == null && lastVideoSpec?.muteOriginalAudio != true,
            )
        }
    }

    DisposableEffect(
        mediaUri,
        mediaType,
        resolvedCreatorMusicUri,
        showMusicPicker,
        editingDraft,
        showInAppCamera,
        isCreatorStopped,
        videoHasBakedMusic,
    ) {
        val musicUri = resolvedCreatorMusicUri
        if (
            mediaUri == null ||
            musicUri == null ||
            showMusicPicker ||
            editingDraft != null ||
            showInAppCamera ||
            isCreatorStopped ||
            (mediaType == StoryMediaType.VIDEO && videoHasBakedMusic)
        ) {
            return@DisposableEffect onDispose {}
        }
        val mPlayer = createStoryMusicExoPlayer(context, handleAudioFocus = true).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1.0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("StoryCreatorMusic", "Lỗi phát nhạc Story [$musicUri] (${error.errorCodeName}): ${error.message}", error)
                }
            })
            setMediaItem(MediaItem.fromUri(musicUri))
            prepare()
            playWhenReady = true
            play()
        }
        onDispose {
            mPlayer.stop()
            mPlayer.release()
        }
    }

    fun launchPublishStory(
        targetType: StoryMediaType,
        targetUri: Uri,
        preExported: Boolean,
        musicTrackId: String?,
        thumbBytes: ByteArray?,
        width: Int,
        height: Int,
        durationMs: Long,
        durationHint: Long,
        photoSpec: PhotoEditSpec?,
        videoEditSpecOverride: VideoEditSpec? = null,
    ) {
        if (isPublishing) return
        inspectDiagnosticError = null
        if (targetType == StoryMediaType.VIDEO) {
            val track = musicTrackId?.let { RoyaltyFreeMusicCatalog.findById(it) }
            val resolvedTrackUri = track?.let {
                MusicCacheManager.getCachedUriIfPresent(context, it.id)?.toString()
                    ?: it.streamUrl.takeIf { url -> url.isNotBlank() }?.let { url ->
                        MusicCacheManager.resolveStreamUrl(url, engine)
                    }
            }
            val resolvedSpec = videoEditSpecOverride ?: lastVideoSpec ?: VideoEditSpec(
                filter = SoulLinkFilterPreset.ORIGINAL,
                musicTrackRawResId = track?.rawResId?.takeIf { it != 0 && resolvedTrackUri == null },
                musicTrackUri = resolvedTrackUri,
            )
            val effectiveSpec = resolvedSpec.copy(
                musicTrackRawResId = resolvedSpec.musicTrackRawResId
                    ?: track?.rawResId?.takeIf { it != 0 && resolvedSpec.musicTrackUri == null && resolvedTrackUri == null },
                musicTrackUri = resolvedSpec.musicTrackUri ?: resolvedTrackUri,
            )
            val validPreExportedPath = if (preExported) {
                exportedVideoFilePath?.takeIf { File(it).exists() }
            } else {
                null
            }
            val dedupKey = "story|$targetUri|${effectiveSpec.hashCode()}|${musicTrackId.orEmpty()}|${caption.hashCode()}"
            val taskId = UUID.randomUUID().toString()
            val enqueued = MediaTaskCoordinator.enqueueBackgroundVideoJob(
                context = context,
                request = BackgroundMediaUploadRequest(
                    taskId = taskId,
                    dedupKey = dedupKey,
                    uniqueWorkName = "soullink_bg_story_${dedupKey.hashCode()}",
                    kind = BackgroundMediaJobKind.STORY,
                    title = "Story video",
                    sourceUri = targetUri,
                    isVideo = true,
                    filter = effectiveSpec.filter,
                    isPreExported = validPreExportedPath != null,
                    preExportedFilePath = validPreExportedPath,
                    videoEditSpec = effectiveSpec,
                    thumbnailBytes = thumbBytes,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                    durationHintMs = maxOf(durationHint, durationMs),
                    storyCaption = caption,
                    storyCaptionColorArgb = captionColorArgb,
                    storyMusicTrackId = musicTrackId,
                ),
            )
            if (enqueued) {
                haptics.onPinUnlockSuccess()
                onDismiss()
            } else {
                haptics.onPinUnlockError()
                val msg = "Không thể xếp hàng tải lên Story video"
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                inspectDiagnosticError = IllegalStateException(msg).toDiagnosticError(
                    featureName = "Story_Video_Upload",
                    endpointOrSource = "MediaTaskCoordinator.enqueueBackgroundVideoJob",
                )
            }
            return
        }
        val chosenPhotoTrack = musicTrackId?.let { RoyaltyFreeMusicCatalog.findById(it) }
        if (targetType == StoryMediaType.PHOTO && chosenPhotoTrack != null) {
            isRenderingPhotoWithMusic = true
            photoMusicRenderStage = "Đang ghép nhạc vào Story ảnh..."
            creatorScope.launch {
                var tempPhotoFile: File? = null
                try {
                    val effectivePhotoSpec = photoSpec ?: PhotoEditSpec()
                    val renderedPhotoFile = withContext(Dispatchers.IO) {
                        val baseBmp = ImageFilterProcessor.loadPreviewBitmap(context, targetUri, maxDimension = 1440)
                            ?: error("Không thể đọc dữ liệu ảnh để ghép nhạc")
                        val transformed = ImageFilterProcessor.applyPhotoTransformForPreview(
                            source = baseBmp,
                            rotationDegrees = effectivePhotoSpec.rotationDegrees,
                            cropAspect = effectivePhotoSpec.cropAspect,
                            cropRect = effectivePhotoSpec.cropRect,
                        )
                        val filtered = if (effectivePhotoSpec.filter == SoulLinkFilterPreset.ORIGINAL) {
                            transformed
                        } else {
                            ImageFilterProcessor.applyColorMatrixToBitmap(transformed, effectivePhotoSpec.filter)
                        }
                        val mutableBmp = filtered.copy(Bitmap.Config.ARGB_8888, true)
                        if (effectivePhotoSpec.textOverlay.text.isNotBlank()) {
                            val canvas = android.graphics.Canvas(mutableBmp)
                            TextOverlayRenderer.drawOverlaysOnCanvas(
                                canvas = canvas,
                                targetWidth = mutableBmp.width,
                                targetHeight = mutableBmp.height,
                                overlays = listOf(
                                    TextOverlayItem(
                                        text = effectivePhotoSpec.textOverlay.text,
                                        normalizedX = effectivePhotoSpec.textOverlay.offsetXFraction,
                                        normalizedY = effectivePhotoSpec.textOverlay.offsetYFraction,
                                        colorArgb = effectivePhotoSpec.textOverlay.colorArgb,
                                        style = TextOverlayStyle.SHADOW,
                                    )
                                ),
                            )
                        }
                        val outDir = VideoProcessor.getTranscodeOutDir(context)
                        val jpgFile = File(outDir, "story_photo_${UUID.randomUUID()}.jpg")
                        jpgFile.outputStream().use { out ->
                            mutableBmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        }
                        if (mutableBmp !== filtered) mutableBmp.recycle()
                        if (filtered !== transformed) filtered.recycle()
                        if (transformed !== baseBmp) transformed.recycle()
                        baseBmp.recycle()
                        jpgFile
                    }
                    tempPhotoFile = renderedPhotoFile

                    val musicUri = MusicCacheManager.getCachedUriIfPresent(context, chosenPhotoTrack.id)
                        ?: if (chosenPhotoTrack.streamUrl.isNotBlank()) {
                            MusicCacheManager.getOrDownloadTrack(context, chosenPhotoTrack.id, chosenPhotoTrack.streamUrl, engine)
                        } else if (chosenPhotoTrack.rawResId != 0) {
                            RawResourceDataSource.buildRawResourceUri(chosenPhotoTrack.rawResId)
                        } else {
                            error("Không tìm thấy nguồn nhạc cho bài ${chosenPhotoTrack.title}")
                        }

                    val prepared = VideoProcessor.exportPhotoWithMusicToMp4(
                        context = context,
                        imageUri = Uri.fromFile(renderedPhotoFile),
                        musicUri = musicUri,
                        durationMs = 15_000L,
                        engine = engine,
                        onStageChange = { stage -> photoMusicRenderStage = stage },
                        onProgress = { p ->
                            val pct = (p * 100f).roundToInt().coerceIn(0, 100)
                            photoMusicRenderStage = "Đang xuất Story ($pct%)..."
                        },
                    )
                    isRenderingPhotoWithMusic = false
                    photoMusicRenderStage = null
                    MediaTaskCoordinator.startStoryPublish(
                        context = context,
                        engine = engine,
                        mediaType = StoryMediaType.VIDEO,
                        sourceUri = prepared.sourceUri,
                        caption = caption,
                        captionColorArgb = captionColorArgb,
                        musicTrackId = null,
                        isPreExportedMedia = true,
                        preparedVideoThumbBytes = prepared.thumbnailBytes,
                        preparedVideoWidth = prepared.width,
                        preparedVideoHeight = prepared.height,
                        preparedVideoDurationMs = prepared.durationMs,
                        videoDurationHintMs = prepared.durationMs,
                        photoEditSpec = null,
                        onCompletedHaptic = { haptics.onPinUnlockSuccess() },
                        onFailedHaptic = { haptics.onPinUnlockError() },
                    )
                } catch (err: Throwable) {
                    isRenderingPhotoWithMusic = false
                    photoMusicRenderStage = null
                    haptics.onPinUnlockError()
                    val reason = err.message?.takeIf { it.isNotBlank() }
                        ?: err.cause?.message
                        ?: "Lỗi xuất Story ảnh ghép nhạc"
                    android.widget.Toast.makeText(
                        context,
                        "Không thể đăng Story có nhạc: $reason",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                    inspectDiagnosticError = err.toDiagnosticError(
                        featureName = "Story_Photo_Music_Export",
                        endpointOrSource = "VideoProcessor.exportPhotoWithMusicToMp4",
                    )
                } finally {
                    VideoProcessor.cleanupTranscodeTempFile(tempPhotoFile)
                }
            }
            return
        }
        MediaTaskCoordinator.startStoryPublish(
            context = context,
            engine = engine,
            mediaType = targetType,
            sourceUri = targetUri,
            caption = caption,
            captionColorArgb = captionColorArgb,
            musicTrackId = musicTrackId,
            isPreExportedMedia = preExported,
            preparedVideoThumbBytes = thumbBytes,
            preparedVideoWidth = width,
            preparedVideoHeight = height,
            preparedVideoDurationMs = durationMs,
            videoDurationHintMs = durationHint,
            photoEditSpec = photoSpec,
            onCompletedHaptic = { haptics.onPinUnlockSuccess() },
            onFailedHaptic = { haptics.onPinUnlockError() },
        )
    }

    Dialog(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF000000),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Top action toolbar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = { if (!isPublishing) onDismiss() },
                        enabled = !isPublishing,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                            tint = Color.White,
                        )
                    }

                    Text(
                        text = "Tạo Story 24h",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (mediaUri != null) {
                            OutlinedButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    val baseUri = rawMediaUri ?: mediaUri ?: return@OutlinedButton
                                    editingDraft = if (mediaType == StoryMediaType.VIDEO) {
                                        MediaFilterDraft.Video(baseUri)
                                    } else {
                                        MediaFilterDraft.Photo(baseUri)
                                    }
                                },
                                enabled = !isPublishing,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sửa", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                haptics.onSegmentTick()
                                showCaptionEditor = !showCaptionEditor
                            },
                            border = BorderStroke(
                                1.5.dp,
                                if (showCaptionEditor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (showCaptionEditor) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (showCaptionEditor) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.TextFields,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Chèn chữ", style = MaterialTheme.typography.labelMedium)
                        }

                        OutlinedButton(
                            onClick = {
                                haptics.onSegmentTick()
                                showMusicPicker = true
                            },
                            border = BorderStroke(
                                1.5.dp,
                                if (selectedTrack != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selectedTrack != null) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (selectedTrack != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = selectedTrack?.title?.take(10) ?: "Thêm nhạc",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Story Preview Canvas
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF171A24)),
                    contentAlignment = Alignment.Center,
                ) {
                    val uri = mediaUri
                    if (uri == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = "Chọn ảnh, video hoặc quay khoảnh khắc 24h",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Bạn có thể thêm chữ chú thích và nhạc nền không bản quyền ngay bên trên.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else if (mediaType == StoryMediaType.PHOTO) {
                        AsyncImage(
                            model = uri,
                            imageLoader = imageLoader,
                            contentDescription = "Xem trước Story",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val player = previewPlayer
                        if (player != null) {
                            PlayerSurface(
                                player = player,
                                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // Music pill overlay
                    selectedTrack?.let { track ->
                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "${track.title} · Miễn phí bản quyền",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    // Caption overlay preview
                    if (caption.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.48f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 18.dp, vertical = 22.dp)
                                .clickable { showCaptionEditor = true },
                        ) {
                            Text(
                                text = caption,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(captionColorArgb),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showCaptionEditor) {
                    Surface(
                        color = Color(0xFF1A1E2B),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = caption,
                                onValueChange = { if (it.length <= 160) caption = it },
                                placeholder = { Text("Nhập chữ chú thích lên Story...") },
                                singleLine = false,
                                maxLines = 2,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Màu chữ:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.75f),
                                )
                                StoryCaptionColors.forEach { argb ->
                                    val selected = captionColorArgb == argb
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f),
                                                shape = CircleShape,
                                            )
                                            .clickable {
                                                haptics.onSegmentTick()
                                                captionColorArgb = argb
                                            },
                                    )
                                }
                            }
                        }
                    }
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Bottom media pickers + Publish Story button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            imagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isPublishing,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = "Chọn ảnh",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ảnh", style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            videoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        enabled = !isPublishing,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = "Chọn video",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Video", style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showInAppCamera = true
                        },
                        enabled = !isPublishing,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "Chụp ảnh hoặc quay video Story",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Camera", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = {
                            val chosenUri = mediaUri ?: return@Button
                            launchPublishStory(
                                targetType = mediaType,
                                targetUri = chosenUri,
                                preExported = isMediaPreExported,
                                musicTrackId = if (mediaType == StoryMediaType.VIDEO && videoHasBakedMusic) {
                                    null
                                } else {
                                    selectedTrack?.id
                                },
                                thumbBytes = exportedVideoThumbBytes,
                                width = exportedVideoWidth,
                                height = exportedVideoHeight,
                                durationMs = exportedVideoDurationMs,
                                durationHint = videoDurationHintMs,
                                photoSpec = lastPhotoSpec,
                            )
                        },
                        enabled = !isPublishing && mediaUri != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isPublishing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = publishButtonLabel ?: "Đang lưu...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Đăng Story")
                        }
                    }
                }
            }
        }
    }

    if (showInAppCamera) {
        InAppCameraScreen(
            initialMode = InAppCameraMode.PHOTO,
            onDismiss = { showInAppCamera = false },
            onMediaCaptured = { uri, isVideo ->
                showInAppCamera = false
                if (isVideo) {
                    handleStoryVideoSelected(uri)
                } else {
                    handleStoryImageSelected(uri)
                }
            },
        )
    }

    editingDraft?.let { draftToEdit ->
        MediaEditorOverlay(
            draft = draftToEdit,
            engine = engine,
            editorContext = MediaEditorContext.STORY,
            initialPhotoSpec = lastPhotoSpec,
            initialVideoSpec = lastVideoSpec,
            initialMusicTrackId = selectedTrackId,
            confirmLabel = "Đăng Story",
            onDismiss = { editingDraft = null },
            onConfirm = { result ->
                editingDraft = null
                when (result) {
                    is MediaEditorResult.Photo -> {
                        val effectiveMusicTrackId = result.musicTrackId ?: selectedTrackId
                        selectedTrackId = effectiveMusicTrackId
                        mediaUri = result.exportedUri
                        mediaType = StoryMediaType.PHOTO
                        isMediaPreExported = true
                        lastPhotoSpec = result.editSpec
                        launchPublishStory(
                            targetType = StoryMediaType.PHOTO,
                            targetUri = result.exportedUri,
                            preExported = true,
                            musicTrackId = effectiveMusicTrackId,
                            thumbBytes = null,
                            width = 0,
                            height = 0,
                            durationMs = 0L,
                            durationHint = 0L,
                            photoSpec = result.editSpec,
                        )
                    }
                    is MediaEditorResult.Video -> {
                        val nextPath = if (result.isDeferredBackgroundExport) {
                            null
                        } else {
                            result.exportedFile?.absolutePath
                        }
                        val prevPath = exportedVideoFilePath
                        if (prevPath != null && prevPath != nextPath) {
                            VideoProcessor.cleanupTranscodeTempFile(File(prevPath))
                        }
                        exportedVideoFilePath = nextPath
                        mediaUri = result.exportedUri
                        mediaType = StoryMediaType.VIDEO
                        val isPreExportedReady = !result.isDeferredBackgroundExport && nextPath != null
                        isMediaPreExported = isPreExportedReady
                        lastVideoSpec = result.editSpec
                        exportedVideoThumbBytes = result.thumbnailBytes
                        exportedVideoWidth = result.width
                        exportedVideoHeight = result.height
                        exportedVideoDurationMs = result.durationMs
                        selectedTrackId = result.musicTrackId
                        val bakedMusic = !result.isDeferredBackgroundExport && result.musicTrackId != null
                        videoHasBakedMusic = bakedMusic
                        launchPublishStory(
                            targetType = StoryMediaType.VIDEO,
                            targetUri = result.exportedUri,
                            preExported = isPreExportedReady,
                            musicTrackId = if (bakedMusic) null else result.musicTrackId,
                            thumbBytes = result.thumbnailBytes,
                            width = result.width,
                            height = result.height,
                            durationMs = result.durationMs,
                            durationHint = maxOf(videoDurationHintMs, result.durationMs),
                            photoSpec = null,
                            videoEditSpecOverride = result.editSpec,
                        )
                    }
                }
            },
        )
    }

    if (showMusicPicker) {
        StoryMusicPickerBottomSheet(
            engine = engine,
            selectedTrackId = selectedTrackId,
            onSelectTrack = { track ->
                selectedTrackId = track?.id
                showMusicPicker = false
            },
            onDismiss = { showMusicPicker = false },
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
private fun StoryMusicPickerBottomSheet(
    engine: SoulLinkEngine,
    selectedTrackId: String?,
    onSelectTrack: (RoyaltyFreeTrack?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var previewingTrackId by rememberSaveable { mutableStateOf(selectedTrackId) }
    var isPreviewPaused by rememberSaveable { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(0L) }
    var previewDurationMs by remember { mutableLongStateOf(0L) }
    var previewPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var resolvedPreviewUri by remember { mutableStateOf<Uri?>(null) }
    var downloadingTrackId by remember { mutableStateOf<String?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var cacheRefreshTick by remember { mutableIntStateOf(0) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val latestIsPreviewPaused by rememberUpdatedState(isPreviewPaused)

    var catalogState by remember {
        mutableStateOf<MusicCatalogUiState>(
            if (RoyaltyFreeMusicCatalog.tracks.isNotEmpty()) {
                MusicCatalogUiState.Success(RoyaltyFreeMusicCatalog.tracks.toImmutableList())
            } else {
                MusicCatalogUiState.Loading
            }
        )
    }
    var reloadTrigger by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(reloadTrigger, searchQuery) {
        if (searchQuery.isNotBlank()) {
            delay(220L)
        }
        catalogState = MusicCatalogUiState.Loading
        try {
            val parsed = fetchMusicLibraryFromServer(engine, searchQuery)
            catalogState = if (parsed.isEmpty()) {
                MusicCatalogUiState.Empty
            } else {
                MusicCatalogUiState.Success(parsed.toImmutableList())
            }
        } catch (e: Exception) {
            Log.w("StoryMusicPicker", "Lỗi tải kho nhạc: ${e.message}")
            if (searchQuery.isBlank() && RoyaltyFreeMusicCatalog.tracks.isNotEmpty()) {
                catalogState = MusicCatalogUiState.Success(RoyaltyFreeMusicCatalog.tracks.toImmutableList())
            } else {
                catalogState = MusicCatalogUiState.Error("Không thể kết nối máy chủ nhạc. Vui lòng thử lại!")
            }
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

    LaunchedEffect(previewingTrackId, catalogState, cacheRefreshTick) {
        val targetId = previewingTrackId
        if (targetId.isNullOrBlank()) {
            resolvedPreviewUri = null
            return@LaunchedEffect
        }
        val track = (catalogState as? MusicCatalogUiState.Success)
            ?.tracks
            ?.firstOrNull { it.id == targetId }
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
                downloadError = err.message ?: "Không thể tải bài hát"
            }
        } else if (track.rawResId != 0) {
            resolvedPreviewUri = RawResourceDataSource.buildRawResourceUri(track.rawResId)
        } else {
            resolvedPreviewUri = null
        }
    }

    // ExoPlayer nghe thử nhạc nền ưu tiên phát trực tiếp từ file cục bộ MusicCacheManager
    DisposableEffect(resolvedPreviewUri, isAppStopped) {
        val uri = resolvedPreviewUri
        if (isAppStopped || uri == null) {
            previewPositionMs = 0L
            previewDurationMs = 0L
            return@DisposableEffect onDispose {}
        }
        previewPositionMs = 0L
        previewDurationMs = 0L
        val player = createStoryMusicExoPlayer(context, handleAudioFocus = true).apply {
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
                    downloadError = "Không thể phát nhạc (${error.errorCodeName}): $detail"
                    if (uri.scheme == "file") {
                        uri.path?.let { path -> runCatching { File(path).delete() } }
                        resolvedPreviewUri = null
                        cacheRefreshTick++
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

    fun startTrackPreview(track: RoyaltyFreeTrack) {
        if (downloadingTrackId != null) return
        downloadError = null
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
            cacheRefreshTick++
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
                cacheRefreshTick++
            }.onFailure { err ->
                downloadingTrackId = null
                downloadError = err.message ?: "Không thể tải bài hát"
            }
        }
    }

    val activePreviewTrack = remember(previewingTrackId, catalogState) {
        (catalogState as? MusicCatalogUiState.Success)
            ?.tracks
            ?.firstOrNull { it.id == previewingTrackId }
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
                        text = "Thư viện nhạc DoffZuck",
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
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Xóa tìm kiếm",
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            downloadError?.let { errMsg ->
                Text(
                    text = errMsg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            when (val state = catalogState) {
                is MusicCatalogUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Đang tải danh sách bài hát từ máy chủ...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                is MusicCatalogUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                            OutlinedButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    reloadTrigger++
                                },
                            ) {
                                Text("Thử lại")
                            }
                        }
                    }
                }
                is MusicCatalogUiState.Empty -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "Không tìm thấy bài hát phù hợp"
                                } else {
                                    "Chưa có bài hát nào trên máy chủ"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { reloadTrigger++ }) {
                                Text("Tải lại")
                            }
                        }
                    }
                }
                is MusicCatalogUiState.Success -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(
                            items = state.tracks,
                            key = { it.id },
                        ) { track ->
                            val isSelected = track.id == selectedTrackId
                            val isPreviewing = track.id == previewingTrackId
                            val isDownloading = track.id == downloadingTrackId
                            val isCached = remember(track.id, cacheRefreshTick) {
                                MusicCacheManager.isTrackCached(context, track.id)
                            }
                            val sizeLabel = remember(track.sizeBytes) {
                                formatMusicSizeLabel(track.sizeBytes)
                            }
                            val subtitleText = buildList {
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
                                        startTrackPreview(track)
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
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    ) {
                                        if (isDownloading) {
                                            CircularProgressIndicator(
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
                                                contentDescription = if (isPreviewing && !isPreviewPaused) "Tạm dừng" else "Nghe thử",
                                                tint = MaterialTheme.colorScheme.primary,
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
                                            text = subtitleText,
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

                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Đã chọn",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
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
                                val durationText = if (previewDurationMs > 0L) {
                                    "${formatMusicPositionLabel(previewPositionMs)} / ${formatMusicDurationLabel(previewDurationMs)}"
                                } else {
                                    "${formatMusicPositionLabel(previewPositionMs)} / ${activePreviewTrack.durationLabel}"
                                }
                                Text(
                                    text = durationText,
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

/**
 * Full-screen Story Viewer:
 * - Multi-segment auto-advancing progress bar.
 * - Tap left/right to navigate previous/next story; long-press to pause.
 * - Plays attached royalty-free music via Media3 `ExoPlayer` and releases immediately on close/page change.
 * - Hỗ trợ chế độ Kho lưu trữ (`archiveMode = true`) với 2 nút hành động: "Đăng lại lên Story" & "Xóa vĩnh viễn".
 */
@OptIn(UnstableApi::class)
@Composable
fun StoryViewerDialog(
    buckets: ImmutableList<StoryUserBucketUiModel>,
    initialBucketIndex: Int,
    initialStoryIndex: Int = 0,
    engine: SoulLinkEngine,
    archiveMode: Boolean = false,
    onDismiss: () -> Unit,
    onStoryViewed: (String) -> Unit,
    onDeleteStory: (String) -> Unit,
    onRepostStory: ((StoryItemUiModel) -> Unit)? = null,
    onAuthorClick: ((String) -> Unit)? = null,
    onStoryReacted: ((storyId: String, reactionKey: String, totalReactions: Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current

    var bucketIndex by rememberSaveable(initialBucketIndex) {
        mutableIntStateOf(initialBucketIndex.coerceIn(0, (buckets.size - 1).coerceAtLeast(0)))
    }
    var storyIndex by rememberSaveable(initialBucketIndex, initialStoryIndex) {
        mutableIntStateOf(initialStoryIndex.coerceAtLeast(0))
    }
    var isHoldingPause by remember { mutableStateOf(false) }
    var isReactionDragging by remember { mutableStateOf(false) }
    var isReplyingToStory by remember { mutableStateOf(false) }
    var isLifecyclePaused by remember { mutableStateOf(false) }
    var confirmDeleteStoryId by remember { mutableStateOf<String?>(null) }
    var showViewersSheet by remember { mutableStateOf(false) }
    var isAppStopped by remember {
        mutableStateOf(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var isMuted by rememberSaveable { mutableStateOf(false) }
    var progress by rememberSaveable(initialBucketIndex, initialStoryIndex) { mutableFloatStateOf(0f) }

    val activeBucket = buckets.getOrNull(bucketIndex)
    val stories = activeBucket?.stories ?: persistentListOf()
    val safeStoryIndex = storyIndex.coerceIn(0, (stories.size - 1).coerceAtLeast(0))
    val activeStory = stories.getOrNull(safeStoryIndex)

    if (activeBucket == null || activeStory == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val isPaused = isHoldingPause ||
        isReactionDragging ||
        isReplyingToStory ||
        isLifecyclePaused ||
        isAppStopped ||
        confirmDeleteStoryId != null ||
        showViewersSheet
    val viewersScope = rememberCoroutineScope()
    val viewersStateByStoryId = remember { mutableStateMapOf<String, StoryViewersUiState>() }
    val reportedViewedStoryIds = remember { mutableSetOf<String>() }
    val localStoryReactions = remember { mutableStateMapOf<String, String>() }
    val localStoryReactionCounts = remember { mutableStateMapOf<String, Long>() }
    val floatingParticles = remember { mutableStateListOf<FloatingStoryReactionParticle>() }
    var nextParticleId by remember { mutableLongStateOf(1L) }

    var replyDraft by remember(activeStory.id) { mutableStateOf("") }
    var isSendingReply by remember(activeStory.id) { mutableStateOf(false) }
    var replyStatusFeedback by remember(activeStory.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeStory.id) {
        floatingParticles.clear()
        isReactionDragging = false
        isReplyingToStory = false
    }

    LaunchedEffect(replyStatusFeedback) {
        if (replyStatusFeedback != null) {
            delay(2000L)
            replyStatusFeedback = null
        }
    }

    fun triggerStoryReaction(reaction: FeedReaction) {
        val targetStoryId = activeStory.id
        haptics.onHeartReaction(true)

        val hadPreviousReaction = (localStoryReactions[targetStoryId] ?: activeStory.userReaction) != null
        val prevCount = localStoryReactionCounts[targetStoryId] ?: activeStory.totalReactions
        val optimisticCount = if (hadPreviousReaction) prevCount.coerceAtLeast(1L) else prevCount + 1L

        localStoryReactions[targetStoryId] = reaction.key
        localStoryReactionCounts[targetStoryId] = optimisticCount
        onStoryReacted?.invoke(targetStoryId, reaction.key, optimisticCount)

        // Bắn 6 hạt icon bay lượn hình sin từ dưới lên trên màn hình Story
        val burstCount = 6
        repeat(burstCount) { idx ->
            val pid = nextParticleId++
            floatingParticles.add(
                FloatingStoryReactionParticle(
                    id = pid,
                    emoji = reaction.emoji,
                    startXFraction = 0.22f + (idx.toFloat() / (burstCount - 1).coerceAtLeast(1)) * 0.56f +
                        (Random.nextFloat() - 0.5f) * 0.08f,
                    amplitudePx = 22f + Random.nextFloat() * 28f,
                    frequency = 1.4f + Random.nextFloat() * 1.2f,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    durationMs = 1150L + Random.nextLong(0L, 180L),
                ),
            )
        }

        viewersScope.launch {
            runCatching {
                reactToStoryRemote(engine, targetStoryId, reaction.key)
            }.onSuccess { (savedReaction, authoritativeTotal) ->
                localStoryReactions[targetStoryId] = savedReaction
                localStoryReactionCounts[targetStoryId] = authoritativeTotal
                onStoryReacted?.invoke(targetStoryId, savedReaction, authoritativeTotal)
            }
        }
    }

    fun sendStoryReply() {
        val trimmed = replyDraft.trim()
        if (trimmed.isEmpty() || isSendingReply || activeBucket.authorId.isBlank()) return
        isSendingReply = true
        val targetAuthorId = activeBucket.authorId
        val storySnippet = activeStory.caption.trim().take(60)
        val preview = if (storySnippet.isNotEmpty()) {
            "Đã trả lời Story: \"$storySnippet\""
        } else {
            "Đã trả lời Story của bạn"
        }
        viewersScope.launch(Dispatchers.IO) {
            val res = runCatching {
                engine.sendStoryReplyMessage(
                    peerId = targetAuthorId,
                    content = trimmed,
                    replyPreview = preview,
                    storyId = activeStory.id,
                    storyMediaUrl = activeStory.mediaUrl,
                    storyMediaType = if (activeStory.mediaType == StoryMediaType.VIDEO) "VIDEO" else "PHOTO",
                    storyCaption = activeStory.caption.trim(),
                    storyThumbnailUrl = activeStory.thumbnailUrl,
                    storyExpiresAtMs = activeStory.expiresAtMs,
                )
            }
            withContext(Dispatchers.Main) {
                isSendingReply = false
                if (res.isSuccess) {
                    haptics.onPinUnlockSuccess()
                    replyDraft = ""
                    isReplyingToStory = false
                    focusManager.clearFocus()
                    replyStatusFeedback = "Đã gửi tin nhắn trả lời Story"
                } else {
                    haptics.onPinUnlockError()
                    replyStatusFeedback = "Không gửi được tin nhắn"
                }
            }
        }
    }

    suspend fun loadViewersForStory(storyId: String) {
        val current = viewersStateByStoryId[storyId] ?: StoryViewersUiState()
        viewersStateByStoryId[storyId] = current.copy(isLoading = true, error = null)
        val res = runCatching { fetchStoryViewersRemote(engine, storyId) }
        res.onSuccess { loaded ->
            viewersStateByStoryId[storyId] = loaded
        }.onFailure { err ->
            if (err.isSessionExpiredError() || err.cause?.isSessionExpiredError() == true) {
                SoulLinkRealtimeHub.notifySessionExpired(context, err.message)
            }
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            val existing = viewersStateByStoryId[storyId] ?: StoryViewersUiState()
            viewersStateByStoryId[storyId] = existing.copy(
                isLoading = false,
                error = err.toDiagnosticError(
                    featureName = "Stories_Viewers",
                    endpointOrSource = "$baseUrl/api/v1/stories/$storyId/viewers",
                ),
            )
        }
    }

    fun openViewersSheet() {
        if (!activeStory.isMine) return
        haptics.onSegmentTick()
        showViewersSheet = true
        viewersScope.launch {
            loadViewersForStory(activeStory.id)
        }
    }

    fun goNext() {
        showViewersSheet = false
        if (safeStoryIndex + 1 < stories.size) {
            storyIndex = safeStoryIndex + 1
            progress = 0f
        } else if (bucketIndex + 1 < buckets.size) {
            bucketIndex += 1
            storyIndex = 0
            progress = 0f
        } else {
            onDismiss()
        }
    }

    fun goPrev() {
        showViewersSheet = false
        if (safeStoryIndex > 0) {
            storyIndex = safeStoryIndex - 1
            progress = 0f
        } else if (bucketIndex > 0) {
            bucketIndex -= 1
            storyIndex = 0
            progress = 0f
        } else {
            progress = 0f
        }
    }

    // Tự động ghi nhận lượt xem sau khi hiển thị Story của người khác tối thiểu 1 giây
    LaunchedEffect(activeStory.id, activeStory.isMine, archiveMode, isAppStopped) {
        if (!archiveMode && !activeStory.isMine && !isAppStopped && activeStory.id !in reportedViewedStoryIds) {
            delay(1000L)
            reportedViewedStoryIds.add(activeStory.id)
            onStoryViewed(activeStory.id)
        }
    }

    // Tự động tải số lượt xem & danh sách người đã xem cho Story của chính mình
    LaunchedEffect(activeStory.id, activeStory.isMine, isAppStopped) {
        if (activeStory.isMine && !isAppStopped) {
            loadViewersForStory(activeStory.id)
        }
    }

    var musicPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var videoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var savedMusicPosMs by rememberSaveable(activeStory.id) { mutableLongStateOf(0L) }
    var savedVideoPosMs by rememberSaveable(activeStory.id) { mutableLongStateOf(0L) }

    // Lắng nghe ON_STOP / ON_START để giải phóng hoàn toàn buffer ExoPlayer (nhạc & video Story)
    // khi app xuống nền và tự động khôi phục lại đúng vị trí đang phát khi quay lại.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> isLifecyclePaused = true
                Lifecycle.Event.ON_RESUME -> isLifecyclePaused = false
                Lifecycle.Event.ON_STOP -> {
                    savedMusicPosMs = musicPlayer?.currentPosition?.coerceAtLeast(0L) ?: savedMusicPosMs
                    savedVideoPosMs = videoPlayer?.currentPosition?.coerceAtLeast(0L) ?: savedVideoPosMs
                    isAppStopped = true
                }
                Lifecycle.Event.ON_START -> {
                    isAppStopped = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Tải & cache nhạc nền cho StoryViewer (kể cả khi catalog remote chưa load trước đó)
    var resolvedViewerMusicUri by remember(activeStory.id, activeStory.musicTrackId) {
        mutableStateOf<Uri?>(null)
    }
    LaunchedEffect(activeStory.id, activeStory.musicTrackId) {
        val rawId = activeStory.musicTrackId?.trim().orEmpty()
        if (rawId.isEmpty()) {
            resolvedViewerMusicUri = null
            return@LaunchedEffect
        }
        var track = RoyaltyFreeMusicCatalog.findById(rawId)
        if (track == null) {
            runCatching { fetchMusicLibraryFromServer(engine) }
            track = RoyaltyFreeMusicCatalog.findById(rawId)
        }
        resolvedViewerMusicUri = when {
            track != null -> {
                MusicCacheManager.deleteCorruptCacheIfPresent(context, track.id)
                val cached = MusicCacheManager.getCachedUriIfPresent(context, track.id)
                when {
                    cached != null -> cached
                    track.streamUrl.isNotBlank() -> runCatching {
                        MusicCacheManager.getOrDownloadTrack(context, track.id, track.streamUrl, engine)
                    }.onFailure { err ->
                        Log.w("StoryViewerMusic", "Không tải được nhạc Story ${track.id}: ${err.message}")
                    }.getOrNull()
                    track.rawResId != 0 -> RawResourceDataSource.buildRawResourceUri(track.rawResId)
                    else -> null
                }
            }
            rawId.startsWith("http://", ignoreCase = true) ||
                rawId.startsWith("https://", ignoreCase = true) ||
                rawId.startsWith("/") -> {
                runCatching {
                    val safeId = rawId.substringAfterLast('/').substringBefore('?').removeSuffix(".mp3")
                        .ifBlank { "story_music_${rawId.hashCode().toUInt()}" }
                    MusicCacheManager.deleteCorruptCacheIfPresent(context, safeId)
                    MusicCacheManager.getOrDownloadTrack(context, safeId, rawId, engine)
                }.onFailure { err ->
                    Log.w("StoryViewerMusic", "Không tải được nhạc Story [$rawId]: ${err.message}")
                }.getOrNull()
            }
            else -> null
        }
    }

    // Music ExoPlayer: giải phóng ngay khi ON_STOP hoặc đóng/chuyển Story, khôi phục khi ON_START
    DisposableEffect(activeStory.id, resolvedViewerMusicUri, isAppStopped) {
        val uri = resolvedViewerMusicUri
        if (isAppStopped || uri == null) {
            musicPlayer?.let { active ->
                savedMusicPosMs = active.currentPosition.coerceAtLeast(savedMusicPosMs)
                active.stop()
                active.release()
            }
            musicPlayer = null
            return@DisposableEffect onDispose {}
        }
        val isRemoteUri = uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)
        val player = if (isRemoteUri) {
            VideoProcessor.createLowRamExoPlayer(
                context = context,
                engine = engine,
                cachePartition = MediaCachePartition.SYSTEM,
            ).apply {
                val musicAttrs = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                setAudioAttributes(musicAttrs, !isMuted)
            }
        } else {
            createStoryMusicExoPlayer(context, handleAudioFocus = !isMuted)
        }.apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isMuted) 0f else 1.0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("StoryViewerMusic", "Lỗi phát nhạc Story [$uri] (${error.errorCodeName}): ${error.message}", error)
                }
            })
            setMediaItem(MediaItem.fromUri(uri))
            if (savedMusicPosMs > 0L) {
                seekTo(savedMusicPosMs)
            }
            prepare()
            playWhenReady = !isPaused
            if (!isPaused) {
                play()
            }
        }
        musicPlayer = player
        onDispose {
            savedMusicPosMs = player.currentPosition.coerceAtLeast(0L)
            player.stop()
            player.release()
            if (musicPlayer === player) musicPlayer = null
        }
    }

    LaunchedEffect(musicPlayer, isPaused, isMuted) {
        musicPlayer?.let { player ->
            val musicAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            player.setAudioAttributes(musicAttrs, !isMuted)
            player.volume = if (isMuted) 0f else 1.0f
            if (isPaused) player.pause() else player.play()
        }
    }

    val videoMediaUri: Uri? = remember(activeStory.localFilePath, activeStory.mediaUrl, engine) {
        val localFile = activeStory.localFilePath.takeIf { it.isNotBlank() }?.let(::File)
        when {
            localFile != null && localFile.exists() -> Uri.fromFile(localFile)
            activeStory.mediaUrl.isNotBlank() -> Uri.parse(engine.resolveServerUrl(activeStory.mediaUrl))
            else -> null
        }
    }

    var storyVideoErrorMessage by remember(activeStory.id, videoMediaUri) { mutableStateOf<String?>(null) }
    var preferSoftwareStoryDecoder by remember(activeStory.id, videoMediaUri) { mutableStateOf(false) }

    // Video ExoPlayer: hỗ trợ cả file nội bộ và luồng HTTP Range có ký Zero-Trust HMAC từ Backend,
    // tự động giải phóng buffer hoàn toàn khi ON_STOP và khôi phục mượt mà khi ON_START.
    DisposableEffect(activeStory.id, activeStory.mediaType, videoMediaUri, isAppStopped, preferSoftwareStoryDecoder) {
        storyVideoErrorMessage = null
        if (activeStory.mediaType != StoryMediaType.VIDEO || isAppStopped || videoMediaUri == null) {
            videoPlayer?.let { active ->
                savedVideoPosMs = active.currentPosition.coerceAtLeast(savedVideoPosMs)
                active.stop()
                active.release()
            }
            videoPlayer = null
            return@DisposableEffect onDispose {}
        }
        var audioFallbackAttempted = false
        var signedUrlRetryCount = 0
        var activeSignedUrl = videoMediaUri.toString()
        val player = VideoProcessor.createLowRamExoPlayer(
            context = context,
            engine = engine,
            cachePartition = MediaCachePartition.SYSTEM,
            preferSoftwareDecoders = preferSoftwareStoryDecoder,
        ).apply {
            val videoAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            setAudioAttributes(
                videoAttrs,
                !isMuted && (activeStory.musicTrackId == null || resolvedViewerMusicUri == null),
            )
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isMuted || (activeStory.musicTrackId != null && resolvedViewerMusicUri != null)) 0f else 1f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (!audioFallbackAttempted && VideoProcessor.isAudioDecodingError(error)) {
                        audioFallbackAttempted = true
                        if (
                            VideoProcessor.tryDisableAudioTrackAndReprepare(
                                player = this@apply,
                                logTag = "SoulLinkStoryVideo",
                                sourceLabel = videoMediaUri.toString(),
                                error = error,
                            )
                        ) {
                            storyVideoErrorMessage = null
                            return
                        }
                    }
                    if (!preferSoftwareStoryDecoder && VideoProcessor.isVideoDecodingError(error)) {
                        Log.w(
                            "SoulLinkStoryVideo",
                            "Hardware video decoder failed (${error.errorCodeName}) for Story [$videoMediaUri]; falling back to standard Android software decoder",
                            error,
                        )
                        savedVideoPosMs = runCatching { currentPosition.coerceAtLeast(0L) }.getOrDefault(savedVideoPosMs)
                        storyVideoErrorMessage = null
                        preferSoftwareStoryDecoder = true
                        return
                    }
                    if (MediaSignedUrlRefresher.isHttp403Error(error) &&
                        signedUrlRetryCount < MediaSignedUrlRefresher.MAX_SIGNED_URL_RETRIES
                    ) {
                        signedUrlRetryCount += 1
                        storyVideoErrorMessage = null
                        MediaSignedUrlRefresher.retryPlaybackWithRefreshedSignedUrl(
                            context = context,
                            engine = engine,
                            player = this@apply,
                            currentUrl = activeSignedUrl,
                            isStillActive = { videoPlayer === this@apply },
                            onRefreshed = { newUrl -> activeSignedUrl = newUrl },
                            onFailed = {
                                storyVideoErrorMessage = "Liên kết video Story đã hết hạn"
                            },
                        )
                        return
                    }
                    if (error.isSessionExpiredError() || error.cause?.isSessionExpiredError() == true) {
                        SoulLinkRealtimeHub.notifySessionExpired(context, error.message)
                        return
                    }
                    if (VideoProcessor.isVideoNotFoundError(error)) {
                        Log.w("SoulLinkStoryVideo", "Story video 404/410 [$videoMediaUri]: ${error.message}")
                        storyVideoErrorMessage = "Video Story này không còn tồn tại hoặc đã bị xóa"
                        return
                    }
                    Log.e(
                        "SoulLinkStoryVideo",
                        "Lỗi phát video Story [$videoMediaUri] (${error.errorCodeName}): ${error.message}",
                        error,
                    )
                    storyVideoErrorMessage = "Không thể phát video Story lúc này"
                }
            })
            setMediaItem(MediaItem.fromUri(videoMediaUri))
            if (savedVideoPosMs > 0L) {
                seekTo(savedVideoPosMs)
            }
            prepare()
            playWhenReady = !isPaused
        }
        videoPlayer = player
        onDispose {
            savedVideoPosMs = player.currentPosition.coerceAtLeast(0L)
            player.stop()
            player.release()
            if (videoPlayer === player) videoPlayer = null
        }
    }

    LaunchedEffect(videoPlayer, isPaused, isMuted, activeStory.musicTrackId, resolvedViewerMusicUri) {
        videoPlayer?.let { player ->
            val videoAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            player.setAudioAttributes(
                videoAttrs,
                !isMuted && (activeStory.musicTrackId == null || resolvedViewerMusicUri == null),
            )
            player.volume = if (isMuted || (activeStory.musicTrackId != null && resolvedViewerMusicUri != null)) 0f else 1f
            if (isPaused) player.pause() else player.play()
        }
    }

    // Auto-advance progress bar ticker
    LaunchedEffect(activeStory.id, isPaused) {
        val durationMs = if (activeStory.mediaType == StoryMediaType.VIDEO) {
            VIDEO_STORY_MAX_DURATION_MS
        } else {
            PHOTO_STORY_DURATION_MS
        }
        var lastTick = System.currentTimeMillis()
        while (isActive) {
            delay(32L)
            val now = System.currentTimeMillis()
            val dt = (now - lastTick).coerceAtLeast(0L)
            lastTick = now
            if (!isPaused) {
                val next = progress + dt.toFloat() / durationMs.toFloat()
                if (next >= 1f) {
                    progress = 1f
                    goNext()
                    break
                } else {
                    progress = next
                }
            }
        }
    }

    val attachedTrack = remember(activeStory.musicTrackId) {
        RoyaltyFreeMusicCatalog.findById(activeStory.musicTrackId)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            // Story media layer (ảnh WebP qua ProtectedRemoteImageModel hoặc video qua ExoPlayer)
            if (activeStory.mediaType == StoryMediaType.PHOTO) {
                val photoModel: Any = remember(activeStory.localFilePath, activeStory.mediaUrl) {
                    val localFile = activeStory.localFilePath.takeIf { it.isNotBlank() }?.let(::File)
                    if (localFile != null && localFile.exists()) {
                        localFile
                    } else {
                        ProtectedRemoteImageModel(activeStory.mediaUrl)
                    }
                }
                AsyncImage(
                    model = photoModel,
                    imageLoader = imageLoader,
                    contentDescription = activeStory.caption.ifBlank { "Story" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val player = videoPlayer
                if (player != null) {
                    PlayerSurface(
                        player = player,
                        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                val errMsg = storyVideoErrorMessage
                if (errMsg != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(24.dp),
                    ) {
                        Text(
                            text = errMsg,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Left / Right tap & hold-to-pause gesture layer
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(activeStory.id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downTime = System.currentTimeMillis()
                            isHoldingPause = true
                            val up = waitForUpOrCancellation()
                            isHoldingPause = false
                            if (up != null) {
                                val elapsed = System.currentTimeMillis() - downTime
                                if (elapsed < 220L) {
                                    haptics.onSegmentTick()
                                    if (down.position.x < size.width * 0.33f) {
                                        goPrev()
                                    } else {
                                        goNext()
                                    }
                                }
                            }
                        }
                    },
            )

            // Top gradient scrim for readability
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                        )
                    ),
            )

            // Progress bars + Author header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    stories.forEachIndexed { idx, _ ->
                        val segmentProgress = when {
                            idx < safeStoryIndex -> 1f
                            idx == safeStoryIndex -> progress
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.35f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(segmentProgress.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(Color.White),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .iosPress(
                                scaleDown = IosPressScale.BUTTON,
                                enabled = !activeStory.isMine &&
                                    onAuthorClick != null &&
                                    activeBucket.authorId.isNotBlank(),
                            ) {
                                haptics.onSegmentTick()
                                onDismiss()
                                onAuthorClick?.invoke(activeBucket.authorId)
                            }
                            .clip(RoundedCornerShape(10.dp)),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = activeBucket.authorAvatarUrl,
                            displayName = activeBucket.authorName,
                            imageLoader = imageLoader,
                            sizeDp = 38,
                        )
                        Column {
                            Text(
                                text = activeBucket.authorName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(
                                text = if (archiveMode) {
                                    val statusLabel = if (activeStory.isExpired) "Đã lưu" else "Đang hiện 24h"
                                    "${formatArchiveDateBadge(activeStory.createdAtMs)} · $statusLabel"
                                } else {
                                    formatStoryAge(activeStory.createdAtMs)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (attachedTrack != null || activeStory.mediaType == StoryMediaType.VIDEO) {
                            val muteInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    isMuted = !isMuted
                                },
                                interactionSource = muteInteraction,
                                modifier = Modifier.iosPressEffect(
                                    interactionSource = muteInteraction,
                                    scaleDown = IosPressScale.ICON_OR_SMALL,
                                ),
                            ) {
                                Icon(
                                    imageVector = if (isMuted) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    contentDescription = if (isMuted) "Bật âm thanh" else "Tắt âm thanh",
                                    tint = Color.White,
                                )
                            }
                        }

                        if (activeStory.isMine && !archiveMode) {
                            val deleteInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    confirmDeleteStoryId = activeStory.id
                                },
                                interactionSource = deleteInteraction,
                                modifier = Modifier.iosPressEffect(
                                    interactionSource = deleteInteraction,
                                    scaleDown = IosPressScale.ICON_OR_SMALL,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Xóa Story",
                                    tint = Color.White,
                                )
                            }
                        }

                        val closeInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onDismiss,
                            interactionSource = closeInteraction,
                            modifier = Modifier.iosPressEffect(
                                interactionSource = closeInteraction,
                                scaleDown = IosPressScale.ICON_OR_SMALL,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng Story",
                                tint = Color.White,
                            )
                        }
                    }
                }

                if (attachedTrack != null) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.50f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "${attachedTrack.title} · ${attachedTrack.genre}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Bottom gradient scrim + Caption + Viewers pill (own story) + Archive action bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                        )
                    ),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                ) {
                    if (activeStory.caption.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Text(
                                text = activeStory.caption,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(activeStory.captionColorArgb),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }

                    if (activeStory.isMine) {
                        val activeViewersState = viewersStateByStoryId[activeStory.id] ?: StoryViewersUiState()
                        val viewCountLabel = when {
                            activeViewersState.hasLoadedOnce -> "${activeViewersState.totalViews} người đã xem"
                            activeViewersState.isLoading -> "Đang tải lượt xem..."
                            else -> "0 người đã xem"
                        }
                        val topStoryReactionEmojis = remember(activeViewersState.reactionsCount) {
                            FeedReaction.topReactionEmojis(
                                reactionsCount = activeViewersState.reactionsCount,
                                maxCount = 3,
                            )
                        }
                        var dragDeltaY by remember(activeStory.id) { mutableFloatStateOf(0f) }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.58f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .pointerInput(activeStory.id) {
                                        detectVerticalDragGestures(
                                            onDragStart = { dragDeltaY = 0f },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragDeltaY += dragAmount
                                            },
                                            onDragEnd = {
                                                if (dragDeltaY < -36f) {
                                                    openViewersSheet()
                                                }
                                                dragDeltaY = 0f
                                            },
                                            onDragCancel = { dragDeltaY = 0f },
                                        )
                                    }
                                    .clickable { openViewersSheet() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Visibility,
                                        contentDescription = "Người đã xem",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = viewCountLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    if (activeViewersState.totalReactions > 0 && topStoryReactionEmojis.isNotEmpty()) {
                                        Text(
                                            text = "·",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.7f),
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy((-3).dp),
                                        ) {
                                            topStoryReactionEmojis.forEach { emoji ->
                                                Text(text = emoji, fontSize = 13.sp)
                                            }
                                        }
                                        Text(
                                            text = "${activeViewersState.totalReactions}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    } else if (!archiveMode) {
                        val activeUserReaction = localStoryReactions[activeStory.id] ?: activeStory.userReaction
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .imePadding(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (!replyStatusFeedback.isNullOrBlank()) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = replyStatusFeedback!!,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }

                            // Dải 6 icon cảm xúc nhanh hỗ trợ Tap & Long-press + Horizontal Drag (tạm dừng Story thông minh)
                            StoryQuickReactionStrip(
                                selectedReactionKey = activeUserReaction,
                                onInteractionChanged = { interacting -> isReactionDragging = interacting },
                                onReactionSelect = { rx -> triggerStoryReaction(rx) },
                            )

                            // Ô trả lời Story nhanh
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = replyDraft,
                                    onValueChange = { replyDraft = it },
                                    placeholder = {
                                        Text(
                                            text = "Gửi tin nhắn / trả lời story...",
                                            color = Color.White.copy(alpha = 0.72f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    singleLine = true,
                                    enabled = !isSendingReply,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(onSend = { sendStoryReply() }),
                                    shape = RoundedCornerShape(999.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        cursorColor = Color.White,
                                        focusedContainerColor = Color.Black.copy(alpha = 0.45f),
                                        unfocusedContainerColor = Color.Black.copy(alpha = 0.35f),
                                        focusedBorderColor = Color.White.copy(alpha = 0.65f),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.30f),
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .onFocusChanged { focusState ->
                                            isReplyingToStory = focusState.isFocused
                                        },
                                )

                                if (replyDraft.isNotBlank()) {
                                    Surface(
                                        onClick = { sendStoryReply() },
                                        enabled = !isSendingReply,
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(46.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isSendingReply) {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    color = Color.White,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                                    contentDescription = "Gửi trả lời Story",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (archiveMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (onRepostStory != null) {
                                Button(
                                    onClick = {
                                        haptics.onPinUnlockSuccess()
                                        onRepostStory(activeStory)
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Replay,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Đăng lại lên Story", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    confirmDeleteStoryId = activeStory.id
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFFF8A80),
                                ),
                                border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.7f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Xóa vĩnh viễn", maxLines = 1)
                            }
                        }
                    }
                }
            }
            // Lớp hiệu ứng hạt cảm xúc bay lượn hình sin (hủy sạch coroutine khi đổi Story)
            key(activeStory.id) {
                FloatingStoryReactionsOverlay(
                    particles = floatingParticles,
                    onParticleFinished = { pid ->
                        floatingParticles.removeAll { it.id == pid }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (showViewersSheet && activeStory.isMine) {
        val activeViewersState = viewersStateByStoryId[activeStory.id] ?: StoryViewersUiState(isLoading = true)
        StoryViewersBottomSheet(
            state = activeViewersState,
            imageLoader = imageLoader,
            onRefresh = {
                haptics.onSegmentTick()
                viewersScope.launch {
                    loadViewersForStory(activeStory.id)
                }
            },
            onDismiss = { showViewersSheet = false },
        )
    }

    confirmDeleteStoryId?.let { pendingId ->
        AlertDialog(
            onDismissRequest = { confirmDeleteStoryId = null },
            title = { Text("Xóa vĩnh viễn Story?") },
            text = {
                Text(
                    "Story này sẽ bị xóa hoàn toàn khỏi Kho lưu trữ và bảng tin. Hành động này không thể hoàn tác.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteStoryId = null
                        haptics.onSegmentTick()
                        onDeleteStory(pendingId)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Xóa vĩnh viễn")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteStoryId = null }) {
                    Text("Hủy")
                }
            },
        )
    }
}

@Immutable
private data class FloatingStoryReactionParticle(
    val id: Long,
    val emoji: String,
    val startXFraction: Float,
    val amplitudePx: Float,
    val frequency: Float,
    val phase: Float,
    val durationMs: Long = 1200L,
)

@Composable
private fun FloatingStoryReactionsOverlay(
    particles: List<FloatingStoryReactionParticle>,
    onParticleFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (particles.isEmpty()) return

    val density = LocalDensity.current
    val emojiHalfPx = with(density) { 18.dp.toPx() }
    val latestOnFinished by rememberUpdatedState(onParticleFinished)

    BoxWithConstraints(modifier = modifier) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val maxHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        particles.forEach { particle ->
            key(particle.id) {
                val progress = remember { Animatable(0f) }
                LaunchedEffect(particle.id) {
                    try {
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = particle.durationMs.toInt().coerceAtLeast(600),
                                easing = LinearOutSlowInEasing,
                            ),
                        )
                    } finally {
                        latestOnFinished(particle.id)
                    }
                }

                val p = progress.value
                val startY = maxHeightPx * 0.80f
                val travelY = maxHeightPx * 0.62f
                val currentY = startY - p * travelY
                val baseX = maxWidthPx * particle.startXFraction - emojiHalfPx
                val swayX = sin(p * 2f * PI.toFloat() * particle.frequency + particle.phase) *
                    particle.amplitudePx
                val scale = if (p < 0.35f) {
                    0.65f + (p / 0.35f) * 0.80f
                } else {
                    1.45f - ((p - 0.35f) / 0.65f) * 0.35f
                }
                val alpha = if (p < 0.65f) {
                    1f
                } else {
                    ((1f - p) / 0.35f).coerceIn(0f, 1f)
                }

                Text(
                    text = particle.emoji,
                    fontSize = 32.sp,
                    modifier = Modifier.graphicsLayer {
                        translationX = baseX + swayX
                        translationY = currentY
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    },
                )
            }
        }
    }
}

@Composable
private fun StoryQuickReactionStrip(
    selectedReactionKey: String?,
    onInteractionChanged: (Boolean) -> Unit,
    onReactionSelect: (FeedReaction) -> Unit,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latestOnInteraction by rememberUpdatedState(onInteractionChanged)
    val latestOnSelect by rememberUpdatedState(onReactionSelect)

    var hoveredReaction by remember { mutableStateOf<FeedReaction?>(null) }
    var rowWindowOffset by remember { mutableStateOf(Offset.Zero) }
    var rowWindowBounds by remember { mutableStateOf<Rect?>(null) }

    val selectedReaction = remember(selectedReactionKey) {
        FeedReaction.fromKey(selectedReactionKey)
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.48f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .onGloballyPositioned { coords ->
                    rowWindowOffset = coords.positionInWindow()
                    rowWindowBounds = coords.boundsInWindow()
                }
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop
                    val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                    val xPaddingPx = with(density) { 18.dp.toPx() }
                    val xCancelPaddingPx = with(density) { 52.dp.toPx() }
                    val yTopPaddingPx = with(density) { 96.dp.toPx() }
                    val yBottomPaddingPx = with(density) { 72.dp.toPx() }

                    fun resolveHovered(windowPos: Offset): FeedReaction? {
                        val bounds = rowWindowBounds ?: return null
                        if (windowPos.y < bounds.top - yTopPaddingPx || windowPos.y > bounds.bottom + yBottomPaddingPx) {
                            return null
                        }
                        if (windowPos.x < bounds.left - xCancelPaddingPx || windowPos.x > bounds.right + xCancelPaddingPx) {
                            return null
                        }
                        if (windowPos.x < bounds.left - xPaddingPx || windowPos.x > bounds.right + xPaddingPx) {
                            return null
                        }
                        val width = bounds.width.coerceAtLeast(1f)
                        val slotWidth = width / FeedReaction.entries.size.toFloat()
                        val idx = ((windowPos.x - bounds.left) / slotWidth)
                            .toInt()
                            .coerceIn(0, FeedReaction.entries.lastIndex)
                        return FeedReaction.entries[idx]
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        latestOnInteraction(true)

                        val downTime = System.currentTimeMillis()
                        val startPos = down.position
                        var dragMode = false
                        hoveredReaction = resolveHovered(rowWindowOffset + startPos)

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    change?.consume()
                                    break
                                }
                                change.consume()
                                val dist = (change.position - startPos).getDistance()
                                if (!dragMode && (dist > touchSlop || (System.currentTimeMillis() - downTime) >= longPressTimeout)) {
                                    dragMode = true
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                val nextHovered = resolveHovered(rowWindowOffset + change.position)
                                if (nextHovered != hoveredReaction) {
                                    hoveredReaction = nextHovered
                                    if (nextHovered != null && dragMode) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            val chosen = hoveredReaction
                            if (chosen != null) {
                                latestOnSelect(chosen)
                            }
                        } finally {
                            hoveredReaction = null
                            latestOnInteraction(false)
                        }
                    }
                },
        ) {
            FeedReaction.entries.forEach { reaction ->
                val isHovered = hoveredReaction == reaction
                val isSelected = selectedReaction == reaction
                val scale by animateFloatAsState(
                    targetValue = when {
                        isHovered -> 1.45f
                        hoveredReaction != null -> 0.88f
                        isSelected -> 1.12f
                        else -> 1.0f
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    label = "story_rx_scale_${reaction.key}",
                )
                val offsetY by animateFloatAsState(
                    targetValue = if (isHovered) -12f else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    label = "story_rx_offset_${reaction.key}",
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(38.dp),
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isHovered,
                        enter = fadeIn() + scaleIn(initialScale = 0.8f),
                        exit = fadeOut() + scaleOut(targetScale = 0.8f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset { IntOffset(0, with(density) { -38.dp.roundToPx() }) },
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.82f),
                        ) {
                            Text(
                                text = reaction.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) reaction.tintColor.copy(alpha = 0.28f) else Color.Transparent,
                            )
                            .then(
                                if (isSelected) {
                                    Modifier.border(1.dp, reaction.tintColor.copy(alpha = 0.85f), CircleShape)
                                } else {
                                    Modifier
                                },
                            )
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationY = with(density) { offsetY.dp.toPx() }
                            },
                    ) {
                        Text(
                            text = reaction.emoji,
                            fontSize = 21.sp,
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoryViewersBottomSheet(
    state: StoryViewersUiState,
    imageLoader: ImageLoader,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = if (state.totalReactions > 0) {
                            "Người đã xem (${state.totalViews}) · ${state.totalReactions} cảm xúc"
                        } else {
                            "Người đã xem (${state.totalViews})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isLoading,
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Làm mới danh sách người đã xem",
                    )
                }
            }

            if (state.reactionsCount.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val sortedSummary = state.reactionsCount.entries
                        .filter { it.value > 0L }
                        .sortedByDescending { it.value }
                    items(sortedSummary, key = { it.key }) { (rxKey, count) ->
                        val rx = FeedReaction.fromKey(rxKey)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = (rx?.tintColor ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.14f),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(text = rx?.emoji ?: FeedReaction.toEmoji(rxKey), fontSize = 14.sp)
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = rx?.tintColor ?: MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            IosDivider()

            if (state.error != null && !state.error.isSessionExpiredBanner()) {
                InlineErrorDiagnosticText(
                    error = state.error,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            when {
                state.isLoading && state.viewers.isEmpty() -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                    ) {
                        CircularProgressIndicator()
                    }
                }
                state.error != null && state.viewers.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                    ) {
                        Text(
                            text = "Không thể tải danh sách người đã xem.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        OutlinedButton(onClick = onRefresh) {
                            Text("Thử lại")
                        }
                    }
                }
                state.viewers.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = "Chưa có ai xem Story này",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                    ) {
                        items(
                            items = state.viewers,
                            key = { it.userId },
                        ) { viewer ->
                            val titleName = viewer.displayName.ifBlank {
                                viewer.username.ifBlank { "Người dùng DoffZuck" }
                            }
                            val relativeViewedAt = formatPostTimestamp(viewer.viewedAtIso).ifBlank { "Vừa xong" }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = viewer.avatarUrl,
                                    displayName = titleName,
                                    imageLoader = imageLoader,
                                    sizeDp = 42,
                                )

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = titleName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (viewer.isVerified) {
                                            VerifiedRealUserBadge(compact = true)
                                        }
                                    }

                                    Text(
                                        text = if (viewer.username.isNotBlank()) {
                                            "@${viewer.username} · $relativeViewedAt"
                                        } else {
                                            relativeViewedAt
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (!viewer.reactionType.isNullOrBlank()) {
                                    val rx = FeedReaction.fromKey(viewer.reactionType)
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = (rx?.tintColor ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.14f),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = rx?.emoji ?: FeedReaction.toEmoji(viewer.reactionType),
                                                fontSize = 15.sp,
                                            )
                                            if (rx != null) {
                                                Text(
                                                    text = rx.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = rx.tintColor,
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
        }
    }
}

/**
 * Màn hình con **"Kho lưu trữ Story"** nằm bên trong tab **Hồ sơ** (tuân thủ AGENTS.md - không thêm tab đáy):
 * - Tự động lưu mọi Story đã đăng (kể cả khi đã hết hạn hiển thị công khai sau 24 giờ trên bảng tin).
 * - Hiển thị dạng lưới 3 cột kiểu Instagram Archive kèm nhãn ngày đăng (`20 Th11`), biểu tượng nhạc/video.
 * - Chạm vào từng ô để mở toàn màn hình (`StoryViewerDialog`), phát lại đầy đủ ảnh/video + nhạc nền
 *   với 2 tùy chọn **"Đăng lại lên Story"** và **"Xóa vĩnh viễn"**.
 */
@Composable
fun StoryArchiveSubScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    onBack: () -> Unit,
    onStoryReposted: () -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val scope = rememberCoroutineScope()

    val backdropState = rememberLiquidGlassBackdropState()
    val motionState = rememberLiquidGlassMotionState()
    val scrollConnection = rememberLiquidGlassScrollConnection(motionState, scope)

    val archivedStories = stateViewModel.archivedStories
    var isLoading by remember { mutableStateOf(false) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var viewingIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    suspend fun refreshArchive() {
        isLoading = true
        val res = stateViewModel.refreshStoryArchive()
        res.onSuccess {
            diagnosticError = null
        }.onFailure { err ->
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
            }
            diagnosticError = err.toDiagnosticError(
                featureName = "Stories_Archive",
                endpointOrSource = "$baseUrl/api/v1/stories/archive",
            )
        }
        isLoading = false
    }

    LaunchedEffect(engine) {
        if (!stateViewModel.hasLoadedArchiveOnce || archivedStories.isEmpty()) {
            refreshArchive()
        }
    }

    BackHandler(enabled = viewingIndex == null) {
        haptics.onSegmentTick()
        onBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 84.dp,
                bottom = 32.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            if (diagnosticError != null && !diagnosticError!!.isSessionExpiredBanner()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                    InlineErrorDiagnosticText(
                        error = diagnosticError,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                    )
                }
            }
            if (feedbackMsg != null) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                    ) {
                        Text(
                            text = feedbackMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            if (isLoading && archivedStories.isEmpty()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (archivedStories.isEmpty()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        shape = RoundedCornerShape(22.dp),
                        motionState = motionState,
                        pressScaleEnabled = false,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "Chưa có Story trong kho lưu trữ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Mọi Story bạn đăng đều tự động lưu an toàn tại đây sau 24 giờ hiển thị công khai để bạn xem lại hoặc đăng lại bất cứ lúc nào.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = archivedStories,
                    key = { _, item -> item.id },
                ) { index, story ->
                    val coverPath = if (story.mediaType == StoryMediaType.VIDEO) {
                        story.thumbnailUrl?.takeIf { it.isNotBlank() } ?: story.mediaUrl
                    } else {
                        story.mediaUrl
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.62f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                haptics.onSegmentTick()
                                feedbackMsg = null
                                viewingIndex = index
                            },
                    ) {
                        AsyncImage(
                            model = ProtectedRemoteImageModel(coverPath),
                            imageLoader = imageLoader,
                            contentDescription = story.caption.ifBlank { "Story ngày ${formatArchiveDateBadge(story.createdAtMs)}" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )

                        // Scrim trên/dưới cho nhãn ngày & chú thích dễ đọc
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.42f),
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.56f),
                                        ),
                                    )
                                ),
                        )

                        // Nhãn ngày tháng đăng (ví dụ: 20 Th11)
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                        ) {
                            Text(
                                text = formatArchiveDateBadge(story.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }

                        // Biểu tượng trạng thái Video / Nhạc nền / Đang hiện 24h
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp),
                        ) {
                            if (!story.isExpired) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = "24h",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            if (story.mediaType == StoryMediaType.VIDEO) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.62f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Video",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                            if (!story.musicTrackId.isNullOrBlank()) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.62f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = "Có nhạc nền",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (story.caption.isNotBlank()) {
                            Text(
                                text = story.caption,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 7.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        // TopBar kính lỏng nổi phía trên màn hình con "Kho lưu trữ Story"
        ProvideLiquidGlassBackdrop(backdropState) {
            LiquidTopAppBar(
                modifier = Modifier.align(Alignment.TopCenter),
                applyStatusBarPadding = true,
                motionState = motionState,
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onBack()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại Hồ sơ",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Kho lưu trữ Story",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
                subtitle = {
                    Text(
                        text = "${archivedStories.size} kỷ niệm · Tự động lưu sau 24 giờ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            scope.launch { refreshArchive() }
                        },
                        enabled = !isLoading,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Làm mới kho lưu trữ",
                        )
                    }
                },
            )
        }
    }

    viewingIndex?.let { initialIdx ->
        if (archivedStories.isNotEmpty()) {
            val firstAuthor = archivedStories.firstOrNull()
            val archiveBucket = persistentListOf(
                StoryUserBucketUiModel(
                    authorId = firstAuthor?.authorId.orEmpty(),
                    authorName = "Kho lưu trữ Story",
                    authorUsername = firstAuthor?.authorUsername.orEmpty(),
                    authorAvatarUrl = firstAuthor?.authorAvatarUrl,
                    isMine = true,
                    stories = archivedStories,
                    hasUnviewed = false,
                )
            )
            StoryViewerDialog(
                buckets = archiveBucket,
                initialBucketIndex = 0,
                initialStoryIndex = initialIdx.coerceIn(0, archivedStories.lastIndex),
                engine = engine,
                archiveMode = true,
                onDismiss = { viewingIndex = null },
                onStoryViewed = {},
                onRepostStory = { target ->
                    scope.launch {
                        val res = stateViewModel.repostArchivedStory(target.id)
                        res.onSuccess {
                            haptics.onPinUnlockSuccess()
                            viewingIndex = null
                            diagnosticError = null
                            feedbackMsg = "Đã đăng lại Story lên bảng tin 24h!"
                            onStoryReposted()
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            viewingIndex = null
                            val baseUrl = withContext(Dispatchers.IO) {
                                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                            }
                            diagnosticError = err.toDiagnosticError(
                                featureName = "Stories_Repost",
                                endpointOrSource = "$baseUrl/api/v1/stories/${target.id}/repost",
                            )
                        }
                    }
                },
                onDeleteStory = { storyId ->
                    scope.launch {
                        val res = stateViewModel.deleteArchivedStory(storyId)
                        res.onSuccess {
                            haptics.onPinUnlockSuccess()
                            diagnosticError = null
                            feedbackMsg = "Đã xóa vĩnh viễn Story khỏi kho lưu trữ."
                            if (stateViewModel.archivedStories.isEmpty()) {
                                viewingIndex = null
                            } else {
                                viewingIndex = initialIdx.coerceAtMost(stateViewModel.archivedStories.lastIndex)
                            }
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            viewingIndex = null
                            val baseUrl = withContext(Dispatchers.IO) {
                                runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                            }
                            diagnosticError = err.toDiagnosticError(
                                featureName = "Stories_Delete",
                                endpointOrSource = "$baseUrl/api/v1/stories/$storyId",
                            )
                        }
                    }
                },
            )
        }
    }
}

private fun formatArchiveDateBadge(createdAtMs: Long): String {
    val formatter = SimpleDateFormat("d 'Th'M", Locale("vi", "VN"))
    return formatter.format(Date(createdAtMs))
}

private fun formatStoryAge(createdAtMs: Long): String {
    val diffSec = ((System.currentTimeMillis() - createdAtMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Vừa xong"
        diffSec < 3600L -> "${diffSec / 60L} phút trước"
        else -> "${diffSec / 3600L} giờ trước"
    }
}
