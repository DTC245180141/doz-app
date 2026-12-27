package com.soullink.android.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect
import android.media.ExifInterface
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.HdrOn
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberPerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

enum class InAppCameraMode(val label: String) {
    PHOTO("Ảnh"),
    VIDEO("Video"),
}

enum class InAppCameraFlashMode(val label: String) {
    AUTO("Tự động"),
    ON("Bật"),
    OFF("Tắt"),
    ;

    fun next(): InAppCameraFlashMode = when (this) {
        AUTO -> ON
        ON -> OFF
        OFF -> AUTO
    }

    fun toImageCaptureFlashMode(): Int = when (this) {
        AUTO -> ImageCapture.FLASH_MODE_AUTO
        ON -> ImageCapture.FLASH_MODE_ON
        OFF -> ImageCapture.FLASH_MODE_OFF
    }
}

enum class CameraColorPreset(val label: String) {
    NORMAL("Gốc"),
    VIVID("Sống động"),
    WARM("Ấm"),
    COOL("Lạnh"),
    BW("Đen trắng"),
    FILM("Film"),
}

enum class CameraTimerOption(val seconds: Int, val label: String) {
    OFF(0, "Tắt"),
    THREE(3, "3s"),
    TEN(10, "10s"),
    ;

    fun next(): CameraTimerOption = when (this) {
        OFF -> THREE
        THREE -> TEN
        TEN -> OFF
    }
}

private fun extensionModeShortLabel(mode: Int): String = when (mode) {
    ExtensionMode.HDR -> "HDR"
    ExtensionMode.NIGHT -> "Đêm"
    ExtensionMode.FACE_RETOUCH -> "Mịn"
    ExtensionMode.BOKEH -> "Xóa"
    else -> "Auto"
}

private fun extensionModeFullLabel(mode: Int): String = when (mode) {
    ExtensionMode.HDR -> "HDR phần cứng"
    ExtensionMode.NIGHT -> "Chụp đêm (Night)"
    ExtensionMode.FACE_RETOUCH -> "Làm mịn chân dung"
    ExtensionMode.BOKEH -> "Xóa phông (Bokeh)"
    else -> "Tự động"
}

private fun buildAndroidColorMatrix(
    preset: CameraColorPreset,
    brightness: Float,
    contrast: Float,
    saturation: Float,
): ColorMatrix {
    val result = ColorMatrix()

    // 1. Preset base
    val presetMatrix = when (preset) {
        CameraColorPreset.NORMAL -> ColorMatrix()
        CameraColorPreset.VIVID -> ColorMatrix().apply {
            setSaturation(1.32f)
            val c = ColorMatrix(
                floatArrayOf(
                    1.08f, 0f, 0f, 0f, -6f,
                    0f, 1.08f, 0f, 0f, -6f,
                    0f, 0f, 1.08f, 0f, -6f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            postConcat(c)
        }
        CameraColorPreset.WARM -> ColorMatrix(
            floatArrayOf(
                1.12f, 0f, 0f, 0f, 10f,
                0f, 1.03f, 0f, 0f, 4f,
                0f, 0f, 0.88f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        CameraColorPreset.COOL -> ColorMatrix(
            floatArrayOf(
                0.90f, 0f, 0f, 0f, -6f,
                0f, 1.02f, 0f, 0f, 2f,
                0f, 0f, 1.15f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        CameraColorPreset.BW -> ColorMatrix().apply {
            setSaturation(0f)
        }
        CameraColorPreset.FILM -> ColorMatrix().apply {
            setSaturation(0.84f)
            val filmTone = ColorMatrix(
                floatArrayOf(
                    1.06f, 0.04f, 0f, 0f, 8f,
                    0.02f, 1.02f, 0.02f, 0f, 4f,
                    0f, 0.02f, 0.90f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            postConcat(filmTone)
        }
    }
    result.postConcat(presetMatrix)

    // 2. User Saturation
    if (abs(saturation - 1f) > 0.01f && preset != CameraColorPreset.BW) {
        val satMatrix = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) }
        result.postConcat(satMatrix)
    }

    // 3. User Contrast & Brightness
    if (abs(contrast - 1f) > 0.01f || abs(brightness) > 0.01f) {
        val c = contrast.coerceIn(0.5f, 1.6f)
        val b = (brightness.coerceIn(-0.4f, 0.4f)) * 255f
        val translate = ((1f - c) * 128f) + b
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        result.postConcat(bcMatrix)
    }

    return result
}

private suspend fun applyColorMatrixToPhotoFile(
    file: File,
    colorMatrix: ColorMatrix,
) = withContext(Dispatchers.IO) {
    val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
    val orientation = exif?.getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
    ) ?: ExifInterface.ORIENTATION_NORMAL

    val maxDimensionPx = 2048
    val boundsOptions = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
    if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) return@withContext

    var sampleSize = 1
    while (boundsOptions.outWidth / sampleSize > maxDimensionPx ||
        boundsOptions.outHeight / sampleSize > maxDimensionPx
    ) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return@withContext
    var orientedBitmap: Bitmap? = null
    var filteredBitmap: Bitmap? = null
    try {
        val rotMatrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            }
        }
        orientedBitmap = if (!rotMatrix.isIdentity) {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, rotMatrix, true)
            if (rotated !== decoded) {
                decoded.recycle()
            }
            rotated
        } else {
            decoded
        }
        val source = orientedBitmap
        filteredBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(filteredBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(colorMatrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        FileOutputStream(file, false).use { out ->
            filteredBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
    } finally {
        if (orientedBitmap != null && orientedBitmap !== decoded && !orientedBitmap.isRecycled) {
            orientedBitmap.recycle()
        }
        if (!decoded.isRecycled) {
            decoded.recycle()
        }
        filteredBitmap?.takeIf { !it.isRecycled }?.recycle()
    }
}

private const val CAMERA_CAPTURES_SUBDIR = "camera_captures"
private const val HOLD_TO_RECORD_THRESHOLD_MS = 260L

/**
 * Màn hình Camera tích hợp trực tiếp bằng CameraX (`PreviewView`, `ImageCapture`, `VideoCapture` FHD):
 * - Tự động kiểm tra và xin quyền `CAMERA` và `RECORD_AUDIO`.
 * - Chạm nút tròn để chụp ảnh ngay lập tức (khi ở tab Ảnh).
 * - Nhấn giữ nút tròn (khi ở tab Ảnh) hoặc chuyển sang tab Video để quay video với bộ đếm thời gian đỏ.
 * - Hỗ trợ chuyển Camera trước/sau, bật/tắt/tự động đèn Flash, chạm lấy nét và chụm phóng to/thu nhỏ.
 */
@Composable
fun InAppCameraScreen(
    initialMode: InAppCameraMode = InAppCameraMode.PHOTO,
    maxVideoDurationMs: Long = VideoProcessor.MAX_VIDEO_DURATION_MS,
    onDismiss: () -> Unit,
    onMediaCaptured: (uri: Uri, isVideo: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val perfProfile = rememberPerformanceProfile()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasRequestedPermissionsOnce by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasCameraPermission = grants[Manifest.permission.CAMERA]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED)
        hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED)
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission || !hasAudioPermission) {
            hasRequestedPermissionsOnce = true
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO,
                )
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                hasAudioPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var captureMode by rememberSaveable { mutableStateOf(initialMode) }
    var flashMode by rememberSaveable { mutableStateOf(InAppCameraFlashMode.AUTO) }
    var lensFacing by rememberSaveable { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var canSwitchCamera by remember { mutableStateOf(true) }
    var hasFlashUnit by remember { mutableStateOf(true) }
    var tripleUseCaseSupported by remember { mutableStateOf(true) }

    var availableHardwareModes by remember { mutableStateOf<List<Int>>(listOf(ExtensionMode.NONE)) }
    var selectedExtensionMode by rememberSaveable { mutableIntStateOf(ExtensionMode.NONE) }

    var selectedColorPreset by rememberSaveable { mutableStateOf(CameraColorPreset.NORMAL) }
    var brightnessAdjust by rememberSaveable { mutableFloatStateOf(0f) }
    var contrastAdjust by rememberSaveable { mutableFloatStateOf(1f) }
    var saturationAdjust by rememberSaveable { mutableFloatStateOf(1f) }
    var isFilterPanelOpen by remember { mutableStateOf(false) }

    var timerOption by rememberSaveable { mutableStateOf(CameraTimerOption.OFF) }
    var countdownSecondsRemaining by remember { mutableIntStateOf(0) }

    val isIdentityColorFilter = selectedColorPreset == CameraColorPreset.NORMAL &&
        abs(brightnessAdjust) <= 0.01f &&
        abs(contrastAdjust - 1f) <= 0.01f &&
        abs(saturationAdjust - 1f) <= 0.01f

    val activeColorMatrix = remember(
        selectedColorPreset,
        brightnessAdjust,
        contrastAdjust,
        saturationAdjust,
    ) {
        buildAndroidColorMatrix(
            preset = selectedColorPreset,
            brightness = brightnessAdjust,
            contrast = contrastAdjust,
            saturation = saturationAdjust,
        )
    }

    var isCapturingPhoto by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingDurationMs by remember { mutableLongStateOf(0L) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isCancellingRecording by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var shutterFlashVisible by remember { mutableStateOf(false) }
    var focusIndicatorOffset by remember { mutableStateOf<Offset?>(null) }

    val latestOnMediaCaptured by rememberUpdatedState(onMediaCaptured)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(isIdentityColorFilter, activeColorMatrix) {
        if (isIdentityColorFilter) {
            previewView.setRenderEffect(null)
        } else {
            previewView.setRenderEffect(
                RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(activeColorMatrix))
            )
        }
    }

    val imageCapture = remember(lensFacing) {
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            .build()
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(resolutionSelector)
            .setFlashMode(flashMode.toImageCaptureFlashMode())
            .build()
    }

    val videoCapture = remember(lensFacing) {
        val qualitySelector = QualitySelector.from(
            Quality.FHD,
            FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD),
        )
        val recorder = Recorder.Builder()
            .setQualitySelector(qualitySelector)
            .build()
        VideoCapture.withOutput(recorder)
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(flashMode, imageCapture) {
        runCatching {
            imageCapture.flashMode = flashMode.toImageCaptureFlashMode()
        }
    }

    LaunchedEffect(shutterFlashVisible) {
        if (shutterFlashVisible) {
            delay(110L)
            shutterFlashVisible = false
        }
    }

    LaunchedEffect(focusIndicatorOffset) {
        if (focusIndicatorOffset != null) {
            delay(900L)
            focusIndicatorOffset = null
        }
    }

    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(3200L)
            statusMessage = null
        }
    }

    fun closeCameraSafely() {
        val active = activeRecording
        if (active != null) {
            isCancellingRecording = true
            runCatching { active.stop() }
        }
        latestOnDismiss()
    }

    BackHandler {
        closeCameraSafely()
    }

    DisposableEffect(
        lifecycleOwner,
        hasCameraPermission,
        lensFacing,
        selectedExtensionMode,
        if (tripleUseCaseSupported) InAppCameraMode.PHOTO else captureMode,
    ) {
        val grantedNow = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPermission || !grantedNow) {
            return@DisposableEffect onDispose {}
        }

        val mainExecutor = ContextCompat.getMainExecutor(context)
        var boundProvider: ProcessCameraProvider? = null
        var cancelled = false

        val providerFutureResult = runCatching {
            ProcessCameraProvider.getInstance(context)
        }
        val cameraProviderFuture = providerFutureResult.getOrNull()
        if (cameraProviderFuture == null) {
            diagnosticError = (providerFutureResult.exceptionOrNull()
                ?: IllegalStateException("Không thể khởi tạo CameraProvider")).toDiagnosticError(
                featureName = "CameraX_Init",
                endpointOrSource = "ProcessCameraProvider.getInstance",
            )
            return@DisposableEffect onDispose {}
        }

        fun bindWithResolvedSelector(
            provider: ProcessCameraProvider,
            baseSelector: CameraSelector,
            extensionsManager: ExtensionsManager?,
        ) {
            if (cancelled || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                return
            }
            val candidateModes = listOf(
                ExtensionMode.HDR,
                ExtensionMode.NIGHT,
                ExtensionMode.FACE_RETOUCH,
                ExtensionMode.BOKEH,
            )
            val supportedModes = buildList {
                add(ExtensionMode.NONE)
                if (extensionsManager != null) {
                    candidateModes.forEach { mode ->
                        val ok = runCatching {
                            extensionsManager.isExtensionAvailable(baseSelector, mode)
                        }.getOrDefault(false)
                        if (ok) add(mode)
                    }
                }
            }
            availableHardwareModes = supportedModes
            val effectiveMode = if (selectedExtensionMode in supportedModes) {
                selectedExtensionMode
            } else {
                selectedExtensionMode = ExtensionMode.NONE
                ExtensionMode.NONE
            }

            val useExtensionSelector = effectiveMode != ExtensionMode.NONE &&
                captureMode == InAppCameraMode.PHOTO &&
                extensionsManager != null
            val effectiveSelector = if (useExtensionSelector) {
                runCatching {
                    extensionsManager.getExtensionEnabledCameraSelector(baseSelector, effectiveMode)
                }.getOrElse { baseSelector }
            } else {
                baseSelector
            }

            val previewResSelector = if (perfProfile.isLowEndDevice) {
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                        )
                    )
                    .build()
            } else {
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
            }

            val preview = Preview.Builder()
                .setResolutionSelector(previewResSelector)
                .build()
                .also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

            runCatching { provider.unbindAll() }
            val camera = if (useExtensionSelector) {
                // CameraX Extensions (HDR/Night/Bokeh/FaceRetouch) ưu tiên Preview + ImageCapture
                runCatching {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        effectiveSelector,
                        preview,
                        imageCapture,
                    )
                }.getOrElse {
                    selectedExtensionMode = ExtensionMode.NONE
                    runCatching { provider.unbindAll() }
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        baseSelector,
                        preview,
                        imageCapture,
                    )
                }
            } else if (tripleUseCaseSupported) {
                runCatching {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        effectiveSelector,
                        preview,
                        imageCapture,
                        videoCapture,
                    )
                }.getOrElse {
                    tripleUseCaseSupported = false
                    runCatching { provider.unbindAll() }
                    val fallbackUseCase = if (captureMode == InAppCameraMode.VIDEO) {
                        videoCapture
                    } else {
                        imageCapture
                    }
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        effectiveSelector,
                        preview,
                        fallbackUseCase,
                    )
                }
            } else {
                val activeUseCase = if (captureMode == InAppCameraMode.VIDEO) {
                    videoCapture
                } else {
                    imageCapture
                }
                provider.bindToLifecycle(
                    lifecycleOwner,
                    effectiveSelector,
                    preview,
                    activeUseCase,
                )
            }

            boundCamera = camera
            hasFlashUnit = runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)
            diagnosticError = null
        }

        cameraProviderFuture.addListener(
            {
                if (cancelled || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                    return@addListener
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    hasCameraPermission = false
                    return@addListener
                }
                runCatching {
                    val provider = cameraProviderFuture.get()
                    boundProvider = provider

                    val hasBack = runCatching {
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                    }.getOrDefault(false)
                    val hasFront = runCatching {
                        provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    }.getOrDefault(false)
                    if (!hasBack && !hasFront) {
                        error("Thiết bị không có camera khả dụng.")
                    }
                    canSwitchCamera = hasBack && hasFront

                    val baseSelector = when {
                        lensFacing == CameraSelector.LENS_FACING_FRONT && hasFront ->
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                        else -> CameraSelector.DEFAULT_FRONT_CAMERA
                    }

                    val extFuture = runCatching {
                        ExtensionsManager.getInstanceAsync(context, provider)
                    }.getOrNull()
                    if (extFuture != null) {
                        extFuture.addListener(
                            {
                                val extMgr = runCatching { extFuture.get() }.getOrNull()
                                runCatching {
                                    bindWithResolvedSelector(provider, baseSelector, extMgr)
                                }.onFailure { err ->
                                    boundCamera = null
                                    diagnosticError = err.toDiagnosticError(
                                        featureName = "CameraX_Init",
                                        endpointOrSource = "ExtensionsManager.bindToLifecycle",
                                    )
                                }
                            },
                            mainExecutor,
                        )
                    } else {
                        bindWithResolvedSelector(provider, baseSelector, null)
                    }
                }.onFailure { err ->
                    boundCamera = null
                    diagnosticError = err.toDiagnosticError(
                        featureName = "CameraX_Init",
                        endpointOrSource = "ProcessCameraProvider.bindToLifecycle",
                    )
                }
            },
            mainExecutor,
        )

        onDispose {
            cancelled = true
            activeRecording?.let { rec ->
                isCancellingRecording = true
                runCatching { rec.stop() }
            }
            boundCamera = null
            runCatching { boundProvider?.unbindAll() }
        }
    }

    fun executeCapturePhotoNow() {
        val cameraGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!cameraGranted) {
            hasCameraPermission = false
            return
        }
        if (isCapturingPhoto || isRecording || !hasCameraPermission) return
        val captureDir = SoulLinkCacheManager.getSystemTempSubDir(context, CAMERA_CAPTURES_SUBDIR)
        val outFile = File(captureDir, "photo_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
        val mainExecutor = ContextCompat.getMainExecutor(context)

        isCapturingPhoto = true
        shutterFlashVisible = true
        diagnosticError = null
        haptics.onPinDigitTap()

        val shouldApplyFilter = !isIdentityColorFilter
        val matrixSnapshot = if (shouldApplyFilter) ColorMatrix(activeColorMatrix) else null

        runCatching {
            imageCapture.takePicture(
                outputOptions,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (matrixSnapshot != null) {
                            scope.launch {
                                runCatching {
                                    applyColorMatrixToPhotoFile(outFile, matrixSnapshot)
                                }
                                isCapturingPhoto = false
                                haptics.onPinUnlockSuccess()
                                latestOnMediaCaptured(Uri.fromFile(outFile), false)
                            }
                        } else {
                            isCapturingPhoto = false
                            haptics.onPinUnlockSuccess()
                            latestOnMediaCaptured(Uri.fromFile(outFile), false)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        isCapturingPhoto = false
                        runCatching { outFile.delete() }
                        haptics.onPinUnlockError()
                        diagnosticError = exception.toDiagnosticError(
                            featureName = "CameraX_Capture",
                            endpointOrSource = "ImageCapture.takePicture (code=${exception.imageCaptureError})",
                        )
                    }
                },
            )
        }.onFailure { err ->
            isCapturingPhoto = false
            shutterFlashVisible = false
            runCatching { outFile.delete() }
            haptics.onPinUnlockError()
            diagnosticError = err.toDiagnosticError(
                featureName = "CameraX_Capture",
                endpointOrSource = "ImageCapture.takePicture",
            )
        }
    }

    fun capturePhoto() {
        if (isCapturingPhoto || isRecording || countdownSecondsRemaining > 0) return
        if (timerOption == CameraTimerOption.OFF) {
            executeCapturePhotoNow()
        } else {
            scope.launch {
                for (sec in timerOption.seconds downTo 1) {
                    countdownSecondsRemaining = sec
                    haptics.onSegmentTick()
                    delay(1_000L)
                }
                countdownSecondsRemaining = 0
                executeCapturePhotoNow()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording() {
        val cameraGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!cameraGranted) {
            hasCameraPermission = false
            return
        }
        if (isRecording || activeRecording != null || isCapturingPhoto || !hasCameraPermission) return
        val captureDir = SoulLinkCacheManager.getSystemTempSubDir(context, CAMERA_CAPTURES_SUBDIR)
        val outFile = File(captureDir, "video_${System.currentTimeMillis()}.mp4")
        val outputOptionsBuilder = FileOutputOptions.Builder(outFile)
        if (maxVideoDurationMs > 0L) {
            outputOptionsBuilder.setDurationLimitMillis(maxVideoDurationMs)
        }
        val outputOptions = outputOptionsBuilder.build()
        val mainExecutor = ContextCompat.getMainExecutor(context)

        isCancellingRecording = false
        recordingDurationMs = 0L
        diagnosticError = null

        if (flashMode == InAppCameraFlashMode.ON && hasFlashUnit) {
            runCatching { boundCamera?.cameraControl?.enableTorch(true) }
        }

        val audioGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = audioGranted

        runCatching {
            // Recorder/PendingRecording dùng builder bất biến -> bắt buộc gán lại kết quả withAudioEnabled()
            var pending = videoCapture.output.prepareRecording(context, outputOptions)
            if (audioGranted) {
                pending = pending.withAudioEnabled()
            }

            activeRecording = pending.start(mainExecutor) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        isRecording = true
                        recordingDurationMs = 0L
                        haptics.onSegmentTick()
                    }
                    is VideoRecordEvent.Status -> {
                        recordingDurationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                    }
                    is VideoRecordEvent.Finalize -> {
                        isRecording = false
                        activeRecording = null
                        runCatching { boundCamera?.cameraControl?.enableTorch(false) }

                        if (isCancellingRecording) {
                            isCancellingRecording = false
                            runCatching { outFile.delete() }
                            return@start
                        }

                        val isAcceptableResult = (
                            !event.hasError() ||
                                event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                                event.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                            ) && outFile.exists() && outFile.length() > 0L

                        if (isAcceptableResult) {
                            haptics.onPinUnlockSuccess()
                            latestOnMediaCaptured(Uri.fromFile(outFile), true)
                        } else {
                            runCatching { outFile.delete() }
                            haptics.onPinUnlockError()
                            diagnosticError = diagnosticError(
                                featureName = "CameraX_Video",
                                reason = "VideoRecordEvent.Finalize (error=${event.error})",
                                endpointOrSource = "Recorder.start(${outFile.name})",
                                rawDetail = event.cause?.message ?: if (event.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA) {
                                    "Video quá ngắn, hãy giữ lâu hơn để quay"
                                } else {
                                    "Không thể lưu video vừa quay"
                                },
                            )
                        }
                    }
                }
            }
        }.onFailure { err ->
            isRecording = false
            activeRecording = null
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { outFile.delete() }
            haptics.onPinUnlockError()
            diagnosticError = err.toDiagnosticError(
                featureName = "CameraX_Video",
                endpointOrSource = "Recorder.prepareAndStart",
            )
        }
    }

    fun stopVideoRecording() {
        val current = activeRecording ?: return
        if (isRecording) {
            runCatching { current.stop() }
        } else {
            // Đang khởi tạo recorder -> dừng ngay khi có thể
            runCatching { current.stop() }
        }
    }

    Dialog(
        onDismissRequest = ::closeCameraSafely,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!hasCameraPermission) {
                    CameraPermissionPrompt(
                        hasRequestedBefore = hasRequestedPermissionsOnce,
                        onRequestPermission = {
                            hasRequestedPermissionsOnce = true
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO,
                                )
                            )
                        },
                        onOpenSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(intent)
                        },
                        onClose = ::closeCameraSafely,
                    )
                } else {
                    // Camera Preview + Tap-to-Focus + Pinch-to-Zoom
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(boundCamera) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    val cam = boundCamera ?: return@detectTransformGestures
                                    runCatching {
                                        val zoomState = cam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                                        val nextRatio = (zoomState.zoomRatio * zoom)
                                            .coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
                                        cam.cameraControl.setZoomRatio(nextRatio)
                                    }
                                }
                            },
                    ) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                            update = { view ->
                                view.setOnTouchListener { v, motionEvent ->
                                    if (motionEvent.action == MotionEvent.ACTION_UP) {
                                        val cam = boundCamera
                                        if (cam != null) {
                                            runCatching {
                                                val point = view.meteringPointFactory.createPoint(
                                                    motionEvent.x,
                                                    motionEvent.y,
                                                )
                                                val action = FocusMeteringAction.Builder(
                                                    point,
                                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                                )
                                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                                    .build()
                                                cam.cameraControl.startFocusAndMetering(action)
                                                focusIndicatorOffset = Offset(motionEvent.x, motionEvent.y)
                                            }
                                        }
                                        v.performClick()
                                    }
                                    true
                                }
                            },
                        )

                        focusIndicatorOffset?.let { offset ->
                            val density = LocalDensity.current
                            val halfBoxPx = with(density) { 32.dp.toPx() }
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (offset.x - halfBoxPx).roundToInt(),
                                            (offset.y - halfBoxPx).roundToInt(),
                                        )
                                    }
                                    .size(64.dp)
                                    .border(2.dp, Color(0xFFFFD166), CircleShape),
                            )
                        }
                    }

                    // Hiệu ứng chớp màn trập khi chụp ảnh
                    val flashAlpha by animateFloatAsState(
                        targetValue = if (shutterFlashVisible) 0.72f else 0f,
                        animationSpec = tween(durationMillis = 100),
                        label = "shutter_flash",
                    )
                    if (flashAlpha > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = flashAlpha)),
                        )
                    }

                    // Thanh điều khiển trên cùng: Đóng (X) - Bộ đếm quay đỏ / gợi ý
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                closeCameraSafely()
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                                .border(0.5.dp, Color(0xFF1F1F1F), CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng camera",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        // Giữa trên: Bộ đếm thời gian quay đỏ hoặc gợi ý thao tác
                        Box(contentAlignment = Alignment.Center) {
                            if (isRecording) {
                                RecordingTimerPill(
                                    elapsedMs = recordingDurationMs,
                                    maxDurationMs = maxVideoDurationMs,
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.44f),
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = if (captureMode == InAppCameraMode.PHOTO) {
                                                "Chạm để chụp · Giữ để quay"
                                            } else {
                                                "Chạm để quay video FHD"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.92f),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                    if (!hasAudioPermission) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.56f),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier.clickable {
                                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                            },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MicOff,
                                                    contentDescription = null,
                                                    tint = Color(0xFFFFD166),
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = "Chạm để bật quyền Micro",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFFFFD166),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Giữ cân đối bên phải trên cùng
                        Spacer(modifier = Modifier.size(40.dp))
                    }

                    // Cụm nút chức năng phụ gọn gàng sát cạnh phải màn hình
                    if (!isRecording) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // 1. Đổi camera trước / sau
                            CameraRightSideActionButton(
                                icon = Icons.Rounded.Cameraswitch,
                                contentDescription = "Đổi camera trước/sau",
                                enabled = canSwitchCamera && !isCapturingPhoto && countdownSecondsRemaining == 0,
                                onClick = {
                                    haptics.onSegmentTick()
                                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                                },
                            )

                            // 2. Đèn Flash
                            CameraRightSideActionButton(
                                icon = when (flashMode) {
                                    InAppCameraFlashMode.AUTO -> Icons.Rounded.FlashAuto
                                    InAppCameraFlashMode.ON -> Icons.Rounded.FlashOn
                                    InAppCameraFlashMode.OFF -> Icons.Rounded.FlashOff
                                },
                                contentDescription = "Đèn Flash: ${flashMode.label}",
                                tint = if (flashMode == InAppCameraFlashMode.ON) Color(0xFFFFD166) else Color.White,
                                enabled = hasFlashUnit || lensFacing == CameraSelector.LENS_FACING_BACK,
                                badgeLabel = when (flashMode) {
                                    InAppCameraFlashMode.AUTO -> "A"
                                    InAppCameraFlashMode.ON -> "Bật"
                                    InAppCameraFlashMode.OFF -> null
                                },
                                onClick = {
                                    haptics.onSegmentTick()
                                    flashMode = flashMode.next()
                                },
                            )

                            // 3. Chế độ phần cứng CameraX Extension (chỉ hiện nếu thiết bị hỗ trợ)
                            if (availableHardwareModes.size > 1 && captureMode == InAppCameraMode.PHOTO) {
                                val hwIcon = when (selectedExtensionMode) {
                                    ExtensionMode.HDR -> Icons.Rounded.HdrOn
                                    ExtensionMode.NIGHT -> Icons.Rounded.NightsStay
                                    ExtensionMode.FACE_RETOUCH -> Icons.Rounded.FaceRetouchingNatural
                                    ExtensionMode.BOKEH -> Icons.Rounded.BlurOn
                                    else -> Icons.Rounded.HdrOn
                                }
                                CameraRightSideActionButton(
                                    icon = hwIcon,
                                    contentDescription = "Chế độ phần cứng: ${extensionModeFullLabel(selectedExtensionMode)}",
                                    tint = if (selectedExtensionMode != ExtensionMode.NONE) Color(0xFFFFD166) else Color.White,
                                    badgeLabel = extensionModeShortLabel(selectedExtensionMode),
                                    onClick = {
                                        haptics.onSegmentTick()
                                        val idx = availableHardwareModes.indexOf(selectedExtensionMode)
                                        val nextIdx = (idx + 1) % availableHardwareModes.size
                                        val nextMode = availableHardwareModes[nextIdx]
                                        selectedExtensionMode = nextMode
                                        statusMessage = extensionModeFullLabel(nextMode)
                                    },
                                )
                            }

                            // 4. Mở thanh Filter màu & chỉnh sáng/tương phản/bão hòa
                            CameraRightSideActionButton(
                                icon = Icons.Rounded.AutoAwesome,
                                contentDescription = "Bộ lọc màu & chỉnh sáng",
                                tint = if (!isIdentityColorFilter || isFilterPanelOpen) Color(0xFFFFD166) else Color.White,
                                badgeLabel = if (selectedColorPreset != CameraColorPreset.NORMAL) {
                                    selectedColorPreset.label
                                } else {
                                    null
                                },
                                onClick = {
                                    haptics.onSegmentTick()
                                    isFilterPanelOpen = !isFilterPanelOpen
                                },
                            )

                            // 5. Hẹn giờ nhanh (Off / 3s / 10s)
                            if (captureMode == InAppCameraMode.PHOTO) {
                                CameraRightSideActionButton(
                                    icon = Icons.Rounded.Timer,
                                    contentDescription = "Hẹn giờ: ${timerOption.label}",
                                    tint = if (timerOption != CameraTimerOption.OFF) Color(0xFFFFD166) else Color.White,
                                    badgeLabel = if (timerOption != CameraTimerOption.OFF) timerOption.label else null,
                                    enabled = !isCapturingPhoto && countdownSecondsRemaining == 0,
                                    onClick = {
                                        haptics.onSegmentTick()
                                        timerOption = timerOption.next()
                                    },
                                )
                            }
                        }
                    }

                    // Đếm ngược hẹn giờ chụp ảnh
                    if (countdownSecondsRemaining > 0) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Color(0xFF1F1F1F)),
                                modifier = Modifier.size(96.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = countdownSecondsRemaining.toString(),
                                        style = MaterialTheme.typography.displayMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }

                    // Thông báo lỗi kỹ thuật hoặc trạng thái camera
                    if (diagnosticError != null) {
                        InlineErrorDiagnosticText(
                            error = diagnosticError,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 74.dp, start = 20.dp, end = 20.dp),
                        )
                    }

                    AnimatedVisibility(
                        visible = !statusMessage.isNullOrBlank() && diagnosticError == null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 74.dp, start = 24.dp, end = 24.dp),
                    ) {
                        Surface(
                            color = Color(0xCC1E1F26),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = statusMessage.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }

                    // Cụm điều khiển dưới cùng: Panel Filter (nếu mở) + Tab Ảnh/Video + Nút chụp/quay tròn lớn
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AnimatedVisibility(
                            visible = isFilterPanelOpen && !isRecording,
                            enter = fadeIn(tween(150)),
                            exit = fadeOut(tween(120)),
                        ) {
                            CameraColorFilterPanel(
                                selectedPreset = selectedColorPreset,
                                brightness = brightnessAdjust,
                                contrast = contrastAdjust,
                                saturation = saturationAdjust,
                                onSelectPreset = { preset ->
                                    haptics.onSegmentTick()
                                    selectedColorPreset = preset
                                },
                                onBrightnessChange = { brightnessAdjust = it },
                                onContrastChange = { contrastAdjust = it },
                                onSaturationChange = { saturationAdjust = it },
                                onReset = {
                                    haptics.onSegmentTick()
                                    selectedColorPreset = CameraColorPreset.NORMAL
                                    brightnessAdjust = 0f
                                    contrastAdjust = 1f
                                    saturationAdjust = 1f
                                },
                            )
                        }

                        // Thanh chuyển đổi chế độ Ảnh / Video
                        Surface(
                            color = Color.Black.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.5.dp, Color(0xFF1F1F1F)),
                        ) {
                            Row(
                                modifier = Modifier.padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                InAppCameraMode.entries.forEach { mode ->
                                    val selected = captureMode == mode
                                    Surface(
                                        color = if (selected) {
                                            Color.White.copy(alpha = 0.22f)
                                        } else {
                                            Color.Transparent
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable(enabled = !isRecording && !isCapturingPhoto) {
                                                if (captureMode != mode) {
                                                    haptics.onSegmentTick()
                                                    captureMode = mode
                                                }
                                            },
                                    ) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CameraShutterButton(
                                mode = captureMode,
                                isRecording = isRecording,
                                isCapturingPhoto = isCapturingPhoto,
                                onTapPhoto = ::capturePhoto,
                                onHoldStartVideo = ::startVideoRecording,
                                onHoldEndVideo = ::stopVideoRecording,
                                onToggleVideoRecording = {
                                    if (isRecording) {
                                        stopVideoRecording()
                                    } else {
                                        startVideoRecording()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingTimerPill(
    elapsedMs: Long,
    maxDurationMs: Long,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rec_dot_pulse")
    val dotAlphaState = infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rec_dot_alpha",
    )

    val timeLabel = remember(elapsedMs, maxDurationMs) {
        val elapsedStr = VideoProcessor.formatDurationMmSs(elapsedMs)
        if (maxDurationMs in 1L..300_000L) {
            "$elapsedStr / ${VideoProcessor.formatDurationMmSs(maxDurationMs)}"
        } else {
            elapsedStr
        }
    }

    Surface(
        color = Color(0xFFD32F2F),
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.semantics {
            contentDescription = "Đang quay video: $timeLabel"
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer { alpha = dotAlphaState.value }
                    .clip(CircleShape)
                    .background(Color.White),
            )
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun CameraShutterButton(
    mode: InAppCameraMode,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    onTapPhoto: () -> Unit,
    onHoldStartVideo: () -> Unit,
    onHoldEndVideo: () -> Unit,
    onToggleVideoRecording: () -> Unit,
) {
    val latestMode by rememberUpdatedState(mode)
    val latestIsRecording by rememberUpdatedState(isRecording)
    val latestIsCapturingPhoto by rememberUpdatedState(isCapturingPhoto)
    val latestOnTapPhoto by rememberUpdatedState(onTapPhoto)
    val latestOnHoldStartVideo by rememberUpdatedState(onHoldStartVideo)
    val latestOnHoldEndVideo by rememberUpdatedState(onHoldEndVideo)
    val latestOnToggleVideo by rememberUpdatedState(onToggleVideoRecording)

    var isPressed by remember { mutableStateOf(false) }

    val outerScaleState = animateFloatAsState(
        targetValue = when {
            isRecording -> 1.14f
            isPressed -> 0.94f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 140),
        label = "shutter_outer_scale",
    )

    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording && mode == InAppCameraMode.VIDEO -> 30.dp
            isRecording -> 54.dp
            else -> 62.dp
        },
        animationSpec = tween(durationMillis = 150),
        label = "shutter_inner_size",
    )

    val innerCorner by animateDpAsState(
        targetValue = if (isRecording && mode == InAppCameraMode.VIDEO) 8.dp else 32.dp,
        animationSpec = tween(durationMillis = 150),
        label = "shutter_inner_corner",
    )

    val innerColor = when {
        isRecording -> Color(0xFFE53935)
        mode == InAppCameraMode.VIDEO -> Color(0xFFE53935)
        else -> Color.White
    }

    val ringColor = if (isRecording) Color(0xFFE53935) else Color.White

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(82.dp)
            .graphicsLayer {
                val s = outerScaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .border(width = 4.dp, color = ringColor, shape = CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = when {
                    isRecording -> "Dừng quay video"
                    mode == InAppCameraMode.VIDEO -> "Bắt đầu quay video"
                    else -> "Chụp ảnh hoặc nhấn giữ để quay video"
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    try {
                        if (latestMode == InAppCameraMode.PHOTO) {
                            val earlyRelease = withTimeoutOrNull(HOLD_TO_RECORD_THRESHOLD_MS) {
                                waitForUpOrCancellation()
                            }
                            if (earlyRelease != null) {
                                if (!latestIsCapturingPhoto && !latestIsRecording) {
                                    latestOnTapPhoto()
                                }
                            } else {
                                // Nhấn giữ đủ lâu ở tab Ảnh -> tự động quay video tới khi nhả tay
                                latestOnHoldStartVideo()
                                waitForUpOrCancellation()
                                latestOnHoldEndVideo()
                            }
                        } else {
                            waitForUpOrCancellation()
                            latestOnToggleVideo()
                        }
                    } finally {
                        isPressed = false
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor),
        )
    }
}

@Composable
private fun CameraPermissionPrompt(
    hasRequestedBefore: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f)),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Đóng",
                tint = Color.White,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
            }

            Text(
                text = "Cấp quyền Camera & Micro",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "Meyin cần quyền Camera để chụp ảnh và quyền Micro để thu âm khi quay video trực tiếp.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Cấp quyền Camera & Micro")
            }

            if (hasRequestedBefore) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Mở Cài đặt ứng dụng", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun CameraRightSideActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    enabled: Boolean = true,
    badgeLabel: String? = null,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.52f))
                .border(0.5.dp, Color(0xFF1F1F1F), CircleShape)
                .alpha(if (enabled) 1f else 0.45f),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
        if (!badgeLabel.isNullOrBlank()) {
            Text(
                text = badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.9f),
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CameraColorFilterPanel(
    selectedPreset: CameraColorPreset,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    onSelectPreset: (CameraColorPreset) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onReset: () -> Unit,
) {
    Surface(
        color = Color(0xEB0E0E0E),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(0.5.dp, Color(0xFF1F1F1F)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Bộ lọc & Chỉnh màu",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "Đặt lại",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8E8E93),
                    modifier = Modifier.clickable { onReset() },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CameraColorPreset.entries.forEach { preset ->
                    val selected = preset == selectedPreset
                    Surface(
                        onClick = { onSelectPreset(preset) },
                        color = if (selected) Color.White else Color(0xFF161616),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.5.dp, if (selected) Color.White else Color(0xFF1F1F1F)),
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.Black else Color(0xFFD1D1D6),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            CameraCompactSliderRow(
                label = "Sáng",
                value = brightness,
                valueRange = -0.35f..0.35f,
                displayValue = "${if (brightness >= 0f) "+" else ""}${(brightness * 100).roundToInt()}",
                onValueChange = onBrightnessChange,
            )
            CameraCompactSliderRow(
                label = "Tương phản",
                value = contrast,
                valueRange = 0.6f..1.5f,
                displayValue = "${(contrast * 100).roundToInt()}%",
                onValueChange = onContrastChange,
            )
            CameraCompactSliderRow(
                label = "Bão hòa",
                value = saturation,
                valueRange = 0f..1.8f,
                displayValue = "${(saturation * 100).roundToInt()}%",
                onValueChange = onSaturationChange,
            )
        }
    }
}

@Composable
private fun CameraCompactSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF8E8E93),
            modifier = Modifier.width(68.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color(0xFF2C2C2E),
            ),
            modifier = Modifier
                .weight(1f)
                .height(24.dp),
        )
        Text(
            text = displayValue,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.width(38.dp),
            textAlign = TextAlign.End,
        )
    }
}
