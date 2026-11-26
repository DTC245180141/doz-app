package com.soullink.android.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.TimeUnit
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
    val lifecycleOwner = LocalLifecycleOwner.current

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
        }
    }

    val imageCapture = remember(lensFacing) {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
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

                    val effectiveSelector = when {
                        lensFacing == CameraSelector.LENS_FACING_FRONT && hasFront ->
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                        else -> CameraSelector.DEFAULT_FRONT_CAMERA
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    runCatching { provider.unbindAll() }
                    val camera = if (tripleUseCaseSupported) {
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

    fun capturePhoto() {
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

        runCatching {
            imageCapture.takePicture(
                outputOptions,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        isCapturingPhoto = false
                        haptics.onPinUnlockSuccess()
                        latestOnMediaCaptured(Uri.fromFile(outFile), false)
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

                    // Thanh điều khiển trên cùng: Đóng (X) - Bộ đếm quay đỏ - Đèn Flash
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
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.48f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng camera",
                                tint = Color.White,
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

                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                flashMode = flashMode.next()
                            },
                            enabled = !isRecording,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.48f))
                                .alpha(if (hasFlashUnit || lensFacing == CameraSelector.LENS_FACING_BACK) 1f else 0.55f),
                        ) {
                            Icon(
                                imageVector = when (flashMode) {
                                    InAppCameraFlashMode.AUTO -> Icons.Rounded.FlashAuto
                                    InAppCameraFlashMode.ON -> Icons.Rounded.FlashOn
                                    InAppCameraFlashMode.OFF -> Icons.Rounded.FlashOff
                                },
                                contentDescription = "Đèn Flash: ${flashMode.label}",
                                tint = if (flashMode == InAppCameraFlashMode.ON) {
                                    Color(0xFFFFD166)
                                } else {
                                    Color.White
                                },
                            )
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

                    // Cụm điều khiển dưới cùng: Tab Ảnh / Video + Nút chụp/quay tròn lớn + Chuyển camera
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        // Thanh chuyển đổi chế độ Ảnh / Video
                        Surface(
                            color = Color.Black.copy(alpha = 0.50f),
                            shape = RoundedCornerShape(999.dp),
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Giữ cân đối 2 bên để nút chụp nằm chính giữa
                            Spacer(modifier = Modifier.size(50.dp))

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

                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                                },
                                enabled = canSwitchCamera && !isRecording && !isCapturingPhoto,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.48f))
                                    .alpha(if (canSwitchCamera && !isRecording) 1f else 0.42f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cameraswitch,
                                    contentDescription = "Chuyển Camera trước / sau",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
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
    val dotAlpha by infiniteTransition.animateFloat(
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
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = dotAlpha)),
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

    val outerScale by animateFloatAsState(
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
            .scale(outerScale)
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
                text = "DoffZuck cần quyền Camera để chụp ảnh và quyền Micro để thu âm khi quay video trực tiếp.",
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
