package com.soullink.android.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.soullink.android.BuildConfig
import com.soullink.android.security.DeviceFingerprintProvider
import java.io.File
import java.time.Instant
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.soullink.android.ui.media.NormalizedCropRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import androidx.compose.material.icons.outlined.PlayArrow as OutlinedPlayArrow
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.video.VideoFrameDecoder
import coil3.video.videoFrameMillis
import com.soullink.android.security.BiometricAccountEntry
import com.soullink.android.security.BiometricAuthHelper
import com.soullink.android.security.BiometricKeyManager
import com.soullink.android.security.StrongBiometricStatus
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.CacheUsageSnapshot
import com.soullink.android.ui.media.DataQualityPreference
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.util.formatPostTimestamp
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.QrCodeGenerator
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import java.io.ByteArrayOutputStream
import com.soullink.android.ui.model.UserProfileUiModel
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.toUiModel
import kotlinx.collections.immutable.toImmutableList
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.ThemeMode
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.CoreStatusDto
import uniffi.soullink_core.PinAutoLockTimeout
import uniffi.soullink_core.SoulLinkEngine

@Composable
internal fun ProfilePostsAndVideosCarousels(
    posts: List<FeedPostUiModel>,
    isLoading: Boolean,
    emptyText: String,
    feedImageLoader: coil3.ImageLoader,
    onOpenPostDetail: (FeedPostUiModel) -> Unit,
    onOpenVideoReels: (clickedVideo: FeedPostUiModel, allVideos: List<FeedPostUiModel>) -> Unit,
) {
    val regularPosts = remember(posts) {
        posts.filter { resolvePostVideoPath(it).isNullOrBlank() }
    }
    val videoPosts = remember(posts) {
        posts.filter { !resolvePostVideoPath(it).isNullOrBlank() }
    }
    val context = androidx.compose.ui.platform.LocalContext.current

    when {
        isLoading -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center,
            ) {
                MeyinLoadingIndicator(strokeWidth = 2.dp)
            }
        }
        posts.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Khu vực 1 (Trên) - Bài đăng (Horizontal Carousel thẻ tối giản)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Bài đăng (${regularPosts.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (regularPosts.isEmpty()) {
                        Text(
                            text = "Chưa có bài đăng nào.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = regularPosts,
                                key = { "profile_post_${it.id}" },
                                contentType = { "profile_post_card" },
                            ) { post ->
                                val timeLabel = remember(post.createdAt) { formatPostTimestamp(post.createdAt) }
                                val titleLine = remember(post.content) {
                                    post.content.lineSequence()
                                        .firstOrNull { it.isNotBlank() }
                                        ?.trim()
                                        .orEmpty()
                                        .ifBlank { "Bài viết" }
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(168.dp)
                                        .height(80.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenPostDetail(post) },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = timeLabel.ifBlank { "Gần đây" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = titleLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Khu vực 2 (Dưới) - Video (Horizontal Carousel có thumbnail + mở thẳng Reels Player)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Video (${videoPosts.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (videoPosts.isEmpty()) {
                        Text(
                            text = "Chưa có video nào.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        val thumbDensity = androidx.compose.ui.platform.LocalDensity.current
                        val thumbWidthPx = remember(thumbDensity) {
                            with(thumbDensity) { 125.dp.roundToPx() }.coerceAtLeast(1)
                        }
                        val thumbHeightPx = remember(thumbDensity) {
                            with(thumbDensity) { 175.dp.roundToPx() }.coerceAtLeast(1)
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = videoPosts,
                                key = { "profile_video_${it.id}" },
                                contentType = { "profile_video_card" },
                            ) { videoPost ->
                                val thumbModel = remember(
                                    videoPost.id,
                                    videoPost.videoThumbnailUrl,
                                    videoPost.videoThumbnailMediaId,
                                    videoPost.imageUrls,
                                    videoPost.videoUrl,
                                    thumbWidthPx,
                                    thumbHeightPx,
                                ) {
                                    val thumbUrl = videoPost.videoThumbnailUrl?.trim()?.takeIf { it.isNotBlank() }
                                    val thumbMediaId = videoPost.videoThumbnailMediaId?.trim()?.takeIf { it.isNotBlank() }
                                    val fallbackImage = videoPost.imageUrls.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                                    val videoPath = resolvePostVideoPath(videoPost)
                                    val resolvedData: Any? = when {
                                        thumbUrl != null -> when {
                                            thumbUrl.startsWith("file://") || thumbUrl.startsWith("content://") ->
                                                android.net.Uri.parse(thumbUrl)
                                            !thumbUrl.startsWith("http") && java.io.File(thumbUrl).exists() ->
                                                java.io.File(thumbUrl)
                                            else -> ProtectedRemoteImageModel(thumbUrl)
                                        }
                                        thumbMediaId != null -> EncryptedMediaModel(thumbMediaId)
                                        fallbackImage != null -> when {
                                            fallbackImage.startsWith("file://") || fallbackImage.startsWith("content://") ->
                                                android.net.Uri.parse(fallbackImage)
                                            !fallbackImage.startsWith("http") && java.io.File(fallbackImage).exists() ->
                                                java.io.File(fallbackImage)
                                            fallbackImage.startsWith("http") || fallbackImage.startsWith("/") ->
                                                ProtectedRemoteImageModel(fallbackImage)
                                            else -> EncryptedMediaModel(fallbackImage)
                                        }
                                        !videoPath.isNullOrBlank() -> when {
                                            videoPath.startsWith("file://") || videoPath.startsWith("content://") ->
                                                android.net.Uri.parse(videoPath)
                                            !videoPath.startsWith("http") && java.io.File(videoPath).exists() ->
                                                java.io.File(videoPath)
                                            else -> ProtectedRemoteImageModel(videoPath)
                                        }
                                        else -> null
                                    }
                                    val isVideoFrameFallback = thumbUrl == null &&
                                        thumbMediaId == null &&
                                        fallbackImage == null &&
                                        resolvedData != null
                                    resolvedData?.let { data ->
                                        ImageRequest.Builder(context)
                                            .data(data)
                                            .size(thumbWidthPx, thumbHeightPx)
                                            .precision(coil3.size.Precision.INEXACT)
                                            .memoryCacheKey("profile_vid_thumb_${videoPost.id}")
                                            .diskCacheKey("profile_vid_thumb_${videoPost.id}")
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .apply {
                                                if (isVideoFrameFallback) {
                                                    decoderFactory(VideoFrameDecoder.Factory())
                                                    videoFrameMillis(1000)
                                                }
                                            }
                                            .build()
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(125.dp)
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenVideoReels(videoPost, videoPosts) },
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        if (thumbModel != null) {
                                            AsyncImage(
                                                model = thumbModel,
                                                imageLoader = feedImageLoader,
                                                contentDescription = videoPost.content.take(40),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        colors = listOf(
                                                            Color.Transparent,
                                                            Color.Black.copy(alpha = 0.72f),
                                                        ),
                                                    ),
                                                ),
                                        )
                                        val caption = videoPost.content.lineSequence()
                                            .firstOrNull { it.isNotBlank() }
                                            ?.trim()
                                        val compactViews = remember(videoPost.viewsCount) {
                                            formatCompactVideoViews(videoPost.viewsCount)
                                        }
                                        val textShadow = androidx.compose.ui.graphics.Shadow(
                                            color = Color.Black.copy(alpha = 0.75f),
                                            offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                                            blurRadius = 3f,
                                        )
                                        Column(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            if (!caption.isNullOrBlank()) {
                                                Text(
                                                    text = caption,
                                                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.OutlinedPlayArrow,
                                                    contentDescription = "Lượt xem",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Text(
                                                    text = compactViews,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        shadow = textShadow,
                                                    ),
                                                    color = Color.White,
                                                    maxLines = 1,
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

private fun formatCompactVideoViews(views: Long): String {
    val safe = views.coerceAtLeast(0L)
    return when {
        safe >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", safe / 1_000_000.0).replace(".0M", "M")
        safe >= 1_000L -> String.format(java.util.Locale.US, "%.1fK", safe / 1_000.0).replace(".0K", "K")
        else -> safe.toString()
    }
}

