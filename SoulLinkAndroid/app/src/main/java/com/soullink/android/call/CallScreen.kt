package com.soullink.android.call

import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Màn hình Nghe gọi WebRTC (`CallScreen.kt`) thiết kế theo phong cách Solid Material 3 sắc nét
 * (không dùng hiệu ứng kính lỏng):
 * - Chế độ Gọi đến: Hiển thị Avatar, Tên người gọi, nút Từ chối (đỏ) và Trả lời (xanh lá).
 * - Chế độ Đang gọi Video: Video đối phương toàn màn hình (`SurfaceViewRenderer`) và khung video bản thân
 *   thu nhỏ ở góc trên bên phải có thể kéo thả tự do.
 * - Chế độ Đang gọi Thoại: Avatar lớn ở giữa, trạng thái kết nối và bộ đếm thời gian (`00:00`).
 */
@Composable
fun CallScreen(
    peerName: String,
    peerAvatar: String?,
    isVideoCall: Boolean,
    isIncomingPending: Boolean,
    connectionStage: WebRtcConnectionStage,
    elapsedSec: Long,
    isMuted: Boolean,
    isSpeakerOn: Boolean,
    isCameraEnabled: Boolean,
    hasMicrophonePermission: Boolean,
    eglContext: EglBase.Context?,
    localVideoTrack: VideoTrack?,
    remoteVideoTrack: VideoTrack?,
    diagnosticError: AppDiagnosticError? = null,
    onDismissDiagnosticError: () -> Unit = {},
    onLocalPreviewReady: (EglBase.Context) -> Unit = {},
    onAcceptIncoming: () -> Unit,
    onRejectIncoming: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
) {
    val context = LocalContext.current
    val proximityWakeLock = remember(context) {
        val pm = context.getSystemService(PowerManager::class.java)
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            pm.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "Meyin:CallProximityWakeLock",
            ).apply {
                setReferenceCounted(false)
            }
        } else {
            null
        }
    }

    val isCallActiveOrRinging = !isIncomingPending && (
        connectionStage == WebRtcConnectionStage.RINGING_OUTGOING ||
            connectionStage == WebRtcConnectionStage.CONNECTING ||
            connectionStage == WebRtcConnectionStage.CONNECTED ||
            connectionStage == WebRtcConnectionStage.RECONNECTING
        )
    val shouldAcquireProximity = isCallActiveOrRinging && !isSpeakerOn && !isVideoCall && !isCameraEnabled

    DisposableEffect(proximityWakeLock, shouldAcquireProximity) {
        val wl = proximityWakeLock
        if (wl != null) {
            if (shouldAcquireProximity) {
                runCatching {
                    if (!wl.isHeld) {
                        wl.acquire(3L * 60L * 60L * 1000L)
                    }
                }
            } else {
                runCatching {
                    if (wl.isHeld) {
                        wl.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
                    }
                }
            }
        }
        onDispose {
            if (wl != null) {
                runCatching {
                    if (wl.isHeld) {
                        wl.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
                    }
                }
            }
        }
    }

    if (isIncomingPending) {
        IncomingSolidMaterialCallView(
            peerName = peerName,
            peerAvatar = peerAvatar,
            isVideoCall = isVideoCall,
            hasMicrophonePermission = hasMicrophonePermission,
            diagnosticError = diagnosticError,
            onDismissDiagnosticError = onDismissDiagnosticError,
            onAccept = onAcceptIncoming,
            onReject = onRejectIncoming,
        )
        return
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1117),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            val density = LocalDensity.current
            val pipWidthDp = 112.dp
            val pipHeightDp = 158.dp
            val marginDp = 16.dp

            val maxWidthPx = with(density) { maxWidth.toPx() }
            val maxHeightPx = with(density) { maxHeight.toPx() }
            val pipWidthPx = with(density) { pipWidthDp.toPx() }
            val pipHeightPx = with(density) { pipHeightDp.toPx() }
            val marginPx = with(density) { marginDp.toPx() }

            // Vị trí khởi tạo mặc định của khung video bản thân: góc trên bên phải
            var pipOffsetX by remember(maxWidthPx) {
                mutableFloatStateOf((maxWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx))
            }
            var pipOffsetY by remember {
                mutableFloatStateOf(with(density) { 72.dp.toPx() })
            }

            if (isVideoCall) {
                // Luồng video đối phương toàn màn hình (SurfaceViewRenderer)
                if (eglContext != null && remoteVideoTrack != null) {
                    WebRtcVideoRendererView(
                        eglContext = eglContext,
                        videoTrack = remoteVideoTrack,
                        mirror = false,
                        isMediaOverlay = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // Trạng thái chờ luồng video đối phương (Solid Material 3)
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        SolidCallAvatar(
                            name = peerName,
                            avatarUrl = peerAvatar,
                            sizeDp = 116,
                        )
                        Text(
                            text = peerName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = callStatusLabel(
                                stage = connectionStage,
                                isVideoCall = true,
                                elapsedSec = elapsedSec,
                                hasMicrophonePermission = hasMicrophonePermission,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFB8C1D1),
                        )
                    }
                }

                // Header tên & thời gian cuộc gọi video (Solid Material 3 pill)
                Surface(
                    color = Color(0xFF1A1F29),
                    shape = RoundedCornerShape(999.dp),
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 16.dp, top = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = Color(0xFF66BB6A),
                            modifier = Modifier.size(15.dp),
                        )
                        Column {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (elapsedSec > 0L) {
                                    WebRtcCallManager.formatDuration(elapsedSec)
                                } else {
                                    callStatusLabel(
                                        stage = connectionStage,
                                        isVideoCall = true,
                                        elapsedSec = 0L,
                                        hasMicrophonePermission = hasMicrophonePermission,
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFB8C1D1),
                            )
                        }
                    }
                }

                // Khung video bản thân thu nhỏ ở góc trên bên phải — kéo thả tự do
                if (isCameraEnabled && eglContext != null && localVideoTrack != null) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF181C24)),
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = pipOffsetX.roundToInt(),
                                    y = pipOffsetY.roundToInt(),
                                )
                            }
                            .size(width = pipWidthDp, height = pipHeightDp)
                            .border(
                                width = 1.5.dp,
                                color = Color.White.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .pointerInput(maxWidthPx, maxHeightPx) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val minX = marginPx
                                    val maxX = (maxWidthPx - pipWidthPx - marginPx).coerceAtLeast(minX)
                                    val minY = marginPx
                                    val maxY = (maxHeightPx - pipHeightPx - with(density) { 120.dp.toPx() })
                                        .coerceAtLeast(minY)
                                    pipOffsetX = (pipOffsetX + dragAmount.x).coerceIn(minX, maxX)
                                    pipOffsetY = (pipOffsetY + dragAmount.y).coerceIn(minY, maxY)
                                }
                            },
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            WebRtcVideoRendererView(
                                eglContext = eglContext,
                                videoTrack = localVideoTrack,
                                mirror = true,
                                isMediaOverlay = true,
                                onRendererInitialized = onLocalPreviewReady,
                                modifier = Modifier.fillMaxSize(),
                            )
                            FilledTonalIconButton(
                                onClick = onSwitchCamera,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .size(32.dp),
                                shape = CircleShape,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xCC1A1F29),
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cameraswitch,
                                    contentDescription = "Đổi camera trước/sau",
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                // Chế độ Gọi thoại: Avatar lớn ở giữa, trạng thái kết nối & bộ đếm 00:00
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 72.dp, start = 24.dp, end = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        color = Color(0xFF1B212C),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = Color(0xFF66BB6A),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Cuộc gọi thoại bảo mật",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    SolidCallAvatar(
                        name = peerName,
                        avatarUrl = peerAvatar,
                        sizeDp = 136,
                    )

                    Text(
                        text = peerName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = callStatusLabel(
                            stage = connectionStage,
                            isVideoCall = false,
                            elapsedSec = elapsedSec,
                            hasMicrophonePermission = hasMicrophonePermission,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (connectionStage == WebRtcConnectionStage.CONNECTED) {
                            Color(0xFF81C784)
                        } else {
                            Color(0xFFB8C1D1)
                        },
                    )
                }
            }

            InlineErrorDiagnosticText(
                error = diagnosticError,
                onDismiss = onDismissDiagnosticError,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 118.dp),
            )

            // Thanh điều khiển Solid Material 3 phía dưới gồm đúng 4 nút tròn rõ nét, nút đỏ Kết thúc ở giữa
            Surface(
                color = Color(0xFF1A1F29),
                shape = RoundedCornerShape(28.dp),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = onToggleMute,
                        modifier = Modifier.size(54.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isMuted) Color(0xFFD32F2F) else Color(0xFF2B3240),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = if (isMuted) "Bật micro" else "Tắt micro",
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onToggleSpeaker,
                        modifier = Modifier.size(54.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isSpeakerOn) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color(0xFF2B3240)
                            },
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isSpeakerOn) "Chuyển tai nghe" else "Bật loa ngoài",
                        )
                    }

                    FilledIconButton(
                        onClick = onEndCall,
                        modifier = Modifier.size(62.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = "Kết thúc cuộc gọi",
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onToggleCamera,
                        enabled = isVideoCall,
                        modifier = Modifier.size(54.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = when {
                                !isVideoCall -> Color(0xFF222834)
                                !isCameraEnabled -> Color(0xFFD32F2F)
                                else -> Color(0xFF2B3240)
                            },
                            contentColor = Color.White,
                            disabledContainerColor = Color(0xFF222834),
                            disabledContentColor = Color.White.copy(alpha = 0.38f),
                        ),
                    ) {
                        Icon(
                            imageVector = if (isVideoCall && isCameraEnabled) {
                                Icons.Rounded.Videocam
                            } else {
                                Icons.Rounded.VideocamOff
                            },
                            contentDescription = if (isVideoCall && isCameraEnabled) {
                                "Tắt camera"
                            } else {
                                "Bật camera"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IncomingSolidMaterialCallView(
    peerName: String,
    peerAvatar: String?,
    isVideoCall: Boolean,
    hasMicrophonePermission: Boolean,
    diagnosticError: AppDiagnosticError? = null,
    onDismissDiagnosticError: () -> Unit = {},
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1117),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
        ) {
            Surface(
                color = Color(0xFF1A1F29),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = Color(0xFF66BB6A),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (isVideoCall) "Cuộc gọi video đến · Bảo mật" else "Cuộc gọi thoại đến · Bảo mật",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 52.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SolidCallAvatar(
                    name = peerName,
                    avatarUrl = peerAvatar,
                    sizeDp = 136,
                )

                Text(
                    text = peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = if (hasMicrophonePermission) {
                        if (isVideoCall) "Đang mời bạn tham gia cuộc gọi video..." else "Đang gọi cho bạn..."
                    } else {
                        "Nhấn Trả lời để cấp quyền Micro & kết nối"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB8C1D1),
                )

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    onDismiss = onDismissDiagnosticError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledIconButton(
                        onClick = onReject,
                        modifier = Modifier.size(68.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = "Từ chối",
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Text(
                        text = "Từ chối",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledIconButton(
                        onClick = onAccept,
                        modifier = Modifier.size(68.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFF2E7D32),
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isVideoCall) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = "Trả lời",
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Text(
                        text = "Trả lời",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun SolidCallAvatar(
    name: String,
    avatarUrl: String?,
    sizeDp: Int,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarUrl.isNullOrBlank()) {
            val imageLoader = LocalSoulLinkImageLoader.current
            val imageModel = remember(avatarUrl) {
                val trimmed = avatarUrl.trim()
                if (trimmed.startsWith("file://") || trimmed.startsWith("content://")) {
                    android.net.Uri.parse(trimmed)
                } else {
                    ProtectedRemoteImageModel(trimmed)
                }
            }
            AsyncImage(
                model = imageModel,
                imageLoader = imageLoader,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
            )
        } else {
            Text(
                text = name.trim().firstOrNull()?.uppercase() ?: "S",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun WebRtcVideoRendererView(
    eglContext: EglBase.Context,
    videoTrack: VideoTrack,
    mirror: Boolean,
    isMediaOverlay: Boolean,
    modifier: Modifier = Modifier,
    onRendererInitialized: ((EglBase.Context) -> Unit)? = null,
) {
    key(videoTrack, eglContext) {
        var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
        val released = remember { AtomicBoolean(false) }

        fun releaseRendererOnce(target: SurfaceViewRenderer?) {
            val view = target ?: return
            if (released.compareAndSet(false, true)) {
                runCatching { view.clearImage() }
                runCatching { view.release() }
            }
        }

        DisposableEffect(videoTrack, eglContext) {
            onDispose {
                val view = rendererRef
                rendererRef = null
                if (view != null) {
                    WebRtcCallManager.detachVideoSink(videoTrack, view)
                    releaseRendererOnce(view)
                }
            }
        }

        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                SurfaceViewRenderer(ctx).apply {
                    init(eglContext, null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    setEnableHardwareScaler(true)
                    setMirror(mirror)
                    if (isMediaOverlay) {
                        setZOrderMediaOverlay(true)
                    }
                    val attached = WebRtcCallManager.attachVideoSink(
                        track = videoTrack,
                        sink = this,
                        onReleaseBeforeDispose = {
                            rendererRef = null
                            releaseRendererOnce(this)
                        },
                    )
                    if (attached) {
                        rendererRef = this
                        onRendererInitialized?.invoke(eglContext)
                    } else {
                        releaseRendererOnce(this)
                    }
                }
            },
            update = { view ->
                view.setMirror(mirror)
            },
        )
    }
}

private fun callStatusLabel(
    stage: WebRtcConnectionStage,
    isVideoCall: Boolean,
    elapsedSec: Long,
    hasMicrophonePermission: Boolean,
): String {
    if (!hasMicrophonePermission) {
        return "Đang chờ cấp quyền Micro..."
    }
    return when (stage) {
        WebRtcConnectionStage.CONNECTED -> WebRtcCallManager.formatDuration(elapsedSec)
        WebRtcConnectionStage.RECONNECTING -> "Đang kết nối lại..."
        WebRtcConnectionStage.RINGING_OUTGOING -> "Đang đổ chuông..."
        WebRtcConnectionStage.RINGING_INCOMING ->
            if (isVideoCall) "Cuộc gọi video đến..." else "Cuộc gọi thoại đến..."
        WebRtcConnectionStage.CONNECTING ->
            if (isVideoCall) "Đang kết nối video..." else "Đang kết nối..."
        WebRtcConnectionStage.ENDED -> "Đã kết thúc"
        WebRtcConnectionStage.IDLE -> WebRtcCallManager.formatDuration(elapsedSec)
    }
}
