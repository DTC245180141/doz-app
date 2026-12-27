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
import androidx.compose.ui.draw.drawWithCache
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

internal enum class ProfileMediaActionTarget {
    AVATAR,
    COVER,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileMediaOptionsBottomSheet(
    target: ProfileMediaActionTarget,
    hasImage: Boolean,
    onViewImage: () -> Unit,
    onPickNewImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isAvatar = target == ProfileMediaActionTarget.AVATAR
    val viewLabel = if (isAvatar) "Xem ảnh đại diện" else "Xem ảnh bìa"
    val changeLabel = if (isAvatar) "Đổi ảnh đại diện" else "Đổi ảnh bìa"
    val emptyHint = if (isAvatar) "Bạn chưa cập nhật ảnh đại diện" else "Bạn chưa cập nhật ảnh bìa"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isAvatar) "Ảnh đại diện" else "Ảnh bìa cá nhân",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(enabled = hasImage) {
                        haptics.onSegmentTick()
                        onViewImage()
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = if (hasImage) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = viewLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasImage) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            },
                        )
                        if (!hasImage) {
                            Text(
                                text = emptyHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onPickNewImage()
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = changeLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProfileFullScreenImageViewerDialog(
    title: String,
    imageUrl: String,
    imageLoader: coil3.ImageLoader,
    onDismiss: () -> Unit,
) {
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offsetX by remember(imageUrl) { mutableFloatStateOf(0f) }
    var offsetY by remember(imageUrl) { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val model = remember(imageUrl) {
        when {
            imageUrl.startsWith("http") -> imageUrl
            imageUrl.startsWith("/uploads/") || imageUrl.startsWith("/media/") ->
                ProtectedRemoteImageModel(path = imageUrl)
            else -> EncryptedMediaModel(mediaId = imageUrl)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boxSize = it }
                    .pointerInput(imageUrl) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    scale = 2.5f
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            },
                        )
                    }
                    .pointerInput(imageUrl, boxSize) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            if (nextScale > 1.02f) {
                                val maxX = (boxSize.width * (nextScale - 1f)) / 2f
                                val maxY = (boxSize.height * (nextScale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                            } else {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
            ) {
                AsyncImage(
                    model = model,
                    imageLoader = imageLoader,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

private class CropViewportSizeHolder(var value: IntSize = IntSize.Zero)

@Composable
internal fun SquareImageCropAndPreviewDialog(
    uri: Uri,
    title: String,
    confirmButtonText: String,
    previewName: String = "",
    previewHandle: String = "",
    isCircularMask: Boolean = true,
    isUploading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NormalizedCropRect) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current

    val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = ImageFilterProcessor.loadPreviewBitmap(context, uri, maxDimension = 1600)
    }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }
    val boxSizeHolder = remember(uri) { CropViewportSizeHolder() }
    var isPreviewStep by remember(uri) { mutableStateOf(false) }
    var pendingCropRect by remember(uri) { mutableStateOf<NormalizedCropRect?>(null) }
    var croppedPreviewBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(uri) {
        onDispose {
            croppedPreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
            croppedPreviewBitmap = null
        }
    }

    fun applyClampedTransform(nextZoom: Float, nextX: Float, nextY: Float) {
        val clampedZoom = nextZoom.coerceIn(1f, 4f)
        val bmp = previewBitmap
        val curSize = boxSizeHolder.value
        if (bmp != null && curSize.width > 0 && curSize.height > 0) {
            val (maxX, maxY) = ImageFilterProcessor.computeViewportPanBounds(
                imageWidth = bmp.width,
                imageHeight = bmp.height,
                viewportWidth = curSize.width.toFloat(),
                viewportHeight = curSize.height.toFloat(),
                zoom = clampedZoom,
            )
            val clampedX = nextX.coerceIn(-maxX, maxX)
            val clampedY = nextY.coerceIn(-maxY, maxY)
            if (zoom != clampedZoom) zoom = clampedZoom
            if (offsetX != clampedX) offsetX = clampedX
            if (offsetY != clampedY) offsetY = clampedY
        } else {
            if (zoom != clampedZoom) zoom = clampedZoom
            if (offsetX != nextX) offsetX = nextX
            if (offsetY != nextY) offsetY = nextY
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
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
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (isPreviewStep) "Xem trước kết quả" else title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isUploading) onDismiss() },
                        enabled = !isUploading,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                if (!isPreviewStep) {
                    Text(
                        text = "Kéo hoặc chụm 2 ngón tay để phóng to và căn chỉnh vùng hiển thị chính xác.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clipToBounds()
                            .background(Color.Black)
                            .onSizeChanged { newSize ->
                                boxSizeHolder.value = newSize
                            }
                            .pointerInput(uri, previewBitmap) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                    applyClampedTransform(
                                        nextZoom = nextZoom,
                                        nextX = offsetX + pan.x,
                                        nextY = offsetY + pan.y,
                                    )
                                }
                            },
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Căn chỉnh vùng cắt",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = offsetX
                                        translationY = offsetY
                                    },
                            )
                            Spacer(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                    .drawWithCache {
                                        val scrimColor = Color.Black.copy(alpha = 0.56f)
                                        val borderColor = Color.White.copy(alpha = 0.9f)
                                        val stroke = Stroke(width = 1.5.dp.toPx())
                                        val radius = size.minDimension / 2f
                                        val pad = 8.dp.toPx()
                                        val side = (size.minDimension - pad * 2f).coerceAtLeast(1f)
                                        val rectTopLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f)
                                        val rectSize = androidx.compose.ui.geometry.Size(side, side)
                                        val corner = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx())
                                        onDrawBehind {
                                            drawRect(scrimColor)
                                            if (isCircularMask) {
                                                drawCircle(
                                                    color = Color.Transparent,
                                                    radius = radius,
                                                    center = center,
                                                    blendMode = BlendMode.Clear,
                                                )
                                                drawCircle(
                                                    color = borderColor,
                                                    radius = radius,
                                                    center = center,
                                                    style = stroke,
                                                )
                                            } else {
                                                drawRoundRect(
                                                    color = Color.Transparent,
                                                    topLeft = rectTopLeft,
                                                    size = rectSize,
                                                    cornerRadius = corner,
                                                    blendMode = BlendMode.Clear,
                                                )
                                                drawRoundRect(
                                                    color = borderColor,
                                                    topLeft = rectTopLeft,
                                                    size = rectSize,
                                                    cornerRadius = corner,
                                                    style = stroke,
                                                )
                                            }
                                        }
                                    },
                            )
                        } else {
                            DoffZuckRefreshIndicator(size = 36.dp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Thu phóng",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = zoom,
                            onValueChange = { nextZoom ->
                                applyClampedTransform(nextZoom, offsetX, offsetY)
                            },
                            valueRange = 1f..4f,
                            enabled = !isUploading && previewBitmap != null,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { applyClampedTransform(1f, 0f, 0f) },
                            enabled = !isUploading && (zoom > 1.01f || offsetX != 0f || offsetY != 0f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("Đặt lại", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isUploading,
                        ) {
                            Text("Hủy")
                        }
                        Button(
                            onClick = {
                                val bmp = previewBitmap ?: return@Button
                                val curSize = boxSizeHolder.value
                                if (curSize.width <= 0 || curSize.height <= 0) return@Button
                                haptics.onSegmentTick()
                                val rect = ImageFilterProcessor.computeViewportNormalizedCropRect(
                                    imageWidth = bmp.width,
                                    imageHeight = bmp.height,
                                    viewportWidth = curSize.width.coerceAtLeast(1).toFloat(),
                                    viewportHeight = curSize.height.coerceAtLeast(1).toFloat(),
                                    zoom = zoom,
                                    offsetX = offsetX,
                                    offsetY = offsetY,
                                )
                                val nextPreview = ImageFilterProcessor.cropBitmapByNormalizedRect(
                                    source = bmp,
                                    cropRect = rect,
                                    maxOutDimension = 720,
                                )
                                croppedPreviewBitmap?.let { old -> if (!old.isRecycled && old !== nextPreview) old.recycle() }
                                croppedPreviewBitmap = nextPreview
                                pendingCropRect = rect
                                isPreviewStep = true
                            },
                            enabled = !isUploading && previewBitmap != null,
                        ) {
                            Text("Xem trước")
                        }
                    }
                } else {
                    val previewOut = croppedPreviewBitmap
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (previewOut != null) {
                            Image(
                                bitmap = previewOut.asImageBitmap(),
                                contentDescription = "Ảnh sau khi cắt",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(if (isCircularMask) CircleShape else RoundedCornerShape(22.dp))
                                    .border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        if (isCircularMask) CircleShape else RoundedCornerShape(22.dp),
                                    ),
                            )
                            if (previewName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Image(
                                            bitmap = previewOut.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(if (isCircularMask) CircleShape else RoundedCornerShape(10.dp)),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = previewName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (previewHandle.isNotBlank()) {
                                                Text(
                                                    text = previewHandle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Ảnh lưu lên máy chủ sẽ khớp 100% khung xem trước này.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        OutlinedButton(
                            onClick = { isPreviewStep = false },
                            enabled = !isUploading,
                        ) {
                            Text("Chỉnh lại")
                        }
                        Button(
                            onClick = {
                                val rect = pendingCropRect ?: return@Button
                                haptics.onSegmentTick()
                                onConfirm(rect)
                            },
                            enabled = !isUploading && pendingCropRect != null,
                        ) {
                            if (isUploading) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (isUploading) "Đang lưu..." else confirmButtonText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CoverPhotoCropDialog(
    uri: Uri,
    isUploading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NormalizedCropRect) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current

    val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = ImageFilterProcessor.loadPreviewBitmap(context, uri, maxDimension = 1600)
    }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }
    val boxSizeHolder = remember(uri) { CropViewportSizeHolder() }

    fun applyClampedCoverTransform(nextZoom: Float, nextX: Float, nextY: Float) {
        val clampedZoom = nextZoom.coerceIn(1f, 3f)
        val bmp = previewBitmap
        val curSize = boxSizeHolder.value
        if (bmp != null && curSize.width > 0 && curSize.height > 0) {
            val (maxX, maxY) = ImageFilterProcessor.computeViewportPanBounds(
                imageWidth = bmp.width,
                imageHeight = bmp.height,
                viewportWidth = curSize.width.toFloat(),
                viewportHeight = curSize.height.toFloat(),
                zoom = clampedZoom,
            )
            val clampedX = nextX.coerceIn(-maxX, maxX)
            val clampedY = nextY.coerceIn(-maxY, maxY)
            if (zoom != clampedZoom) zoom = clampedZoom
            if (offsetX != clampedX) offsetX = clampedX
            if (offsetY != clampedY) offsetY = clampedY
        } else {
            if (zoom != clampedZoom) zoom = clampedZoom
            if (offsetX != nextX) offsetX = nextX
            if (offsetY != nextY) offsetY = nextY
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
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
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Cắt & Xem trước Ảnh bìa",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isUploading) onDismiss() },
                        enabled = !isUploading,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                Text(
                    text = "Kéo ảnh để căn khung 16:9 hoặc phóng to để chọn vùng hiển thị đẹp nhất.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp))
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(16.dp),
                        )
                        .onSizeChanged { newSize ->
                            boxSizeHolder.value = newSize
                        }
                        .pointerInput(uri, previewBitmap) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                applyClampedCoverTransform(
                                    nextZoom = (zoom * gestureZoom).coerceIn(1f, 3f),
                                    nextX = offsetX + pan.x,
                                    nextY = offsetY + pan.y,
                                )
                            }
                        },
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Xem trước ảnh bìa",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offsetX
                                    translationY = offsetY
                                },
                        )
                    } else {
                        DoffZuckRefreshIndicator(size = 36.dp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Thu phóng",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = zoom,
                        onValueChange = { nextZoom -> applyClampedCoverTransform(nextZoom, offsetX, offsetY) },
                        valueRange = 1f..3f,
                        enabled = !isUploading && previewBitmap != null,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${"%.1f".format(zoom)}x",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isUploading,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val bmp = previewBitmap ?: return@Button
                            val curSize = boxSizeHolder.value
                            if (curSize.width <= 0 || curSize.height <= 0) return@Button
                            haptics.onSegmentTick()
                            val rect = ImageFilterProcessor.computeViewportNormalizedCropRect(
                                imageWidth = bmp.width,
                                imageHeight = bmp.height,
                                viewportWidth = curSize.width.coerceAtLeast(1).toFloat(),
                                viewportHeight = curSize.height.coerceAtLeast(1).toFloat(),
                                zoom = zoom,
                                offsetX = offsetX,
                                offsetY = offsetY,
                            )
                            onConfirm(rect)
                        },
                        enabled = !isUploading && previewBitmap != null,
                    ) {
                        if (isUploading) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isUploading) "Đang tải lên..." else "Lưu ảnh bìa")
                    }
                }
            }
        }
    }
}

