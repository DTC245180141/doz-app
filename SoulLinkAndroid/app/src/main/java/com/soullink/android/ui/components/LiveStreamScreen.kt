package com.soullink.android.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ImageLoader
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.LocalIsLowEndDevice
import com.soullink.android.ui.model.LiveRoomUiModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.JavaI420Buffer
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import uniffi.soullink_core.CoreEvent
import uniffi.soullink_core.SoulLinkEngine
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Dialog nhập tiêu đề để bắt đầu phiên phát trực tiếp mới (Pure OLED Dark Mode).
 */
@Composable
fun StartLiveTitleDialog(
    isStarting: Boolean,
    onDismiss: () -> Unit,
    onStart: (title: String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!isStarting) onDismiss() },
        containerColor = Color(0xFF0E0E12),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFD1D5DB),
        title = { Text("Bắt đầu phát Live", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Đặt tiêu đề ngắn gọn cho buổi phát trực tiếp của bạn:",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 120) title = it },
                    placeholder = { Text("Hôm nay thế nào?...") },
                    singleLine = true,
                    enabled = !isStarting,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFFFF3B30),
                        unfocusedBorderColor = Color(0xFF272732),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onStart(title.trim().ifEmpty { "Phát trực tiếp trên Meyin" }) },
                enabled = !isStarting,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
            ) {
                Text(if (isStarting) "Đang mở..." else "Phát Live ngay", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isStarting) {
                Text("Hủy", color = Color(0xFF9CA3AF))
            }
        },
    )
}

/**
 * Màn hình phát & xem Live toàn màn hình (Pure OLED Dark Mode).
 * - Host: CameraX preview toàn màn hình, đổi cam trước/sau, tắt/bật mic, WebRTC gửi video/audio tới viewer, kết thúc live.
 * - Viewer: WebRTC video toàn màn hình, Audio Focus (tạm dừng nhạc nền + app nhạc ngoài), chat live & thả tim.
 */
@Composable
fun LiveStreamScreen(
    room: LiveRoomUiModel,
    isHost: Boolean,
    engine: SoulLinkEngine,
    stateViewModel: SoulLinkStateViewModel,
    imageLoader: ImageLoader,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val isLowEnd = LocalIsLowEndDevice.current

    var hasCamAudioPerms by remember {
        mutableStateOf(
            !isHost || (
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                ),
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasCamAudioPerms = grants.values.all { it }
    }

    LaunchedEffect(isHost) {
        if (isHost && !hasCamAudioPerms) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    // Audio Focus: tạm dừng nhạc nền Meyin & app nhạc ngoài khi xem/phát Live
    DisposableEffect(room.id) {
        DozMediaPlaybackController.pauseIfPlaying()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .build()
        audioManager?.requestAudioFocus(focusRequest)
        onDispose {
            audioManager?.abandonAudioFocusRequest(focusRequest)
        }
    }

    val liveReplayFile = remember(room.id) {
        File(context.cacheDir, "live_replay_${room.id}.mp4")
    }
    val replaySegments = remember(room.id) {
        Collections.synchronizedList(mutableListOf<File>())
    }
    val segmentSeq = remember(room.id) { AtomicInteger(0) }
    val hasEndedLiveRef = remember(room.id) { AtomicBoolean(false) }
    var isEndingLive by remember(room.id) { mutableStateOf(false) }
    var activeRecording by remember(room.id) { mutableStateOf<Recording?>(null) }
    var recordingFinalized by remember(room.id) { mutableStateOf<CompletableDeferred<File?>?>(null) }

    suspend fun finalizeReplaySegments(): File? {
        val snapshot = synchronized(replaySegments) { replaySegments.toList() }
        val validSegments = snapshot.filter { it.exists() && it.length() > 10_240L }
        val invalidSegments = snapshot.filter { it !in validSegments }
        invalidSegments.forEach { runCatching { it.delete() } }

        if (validSegments.isEmpty()) {
            return liveReplayFile.takeIf { it.exists() && it.length() > 10_240L }
        }
        if (validSegments.size == 1) {
            val single = validSegments.first()
            if (single.absolutePath != liveReplayFile.absolutePath) {
                runCatching { liveReplayFile.delete() }
                if (!single.renameTo(liveReplayFile)) {
                    runCatching {
                        single.copyTo(liveReplayFile, overwrite = true)
                        single.delete()
                    }
                }
            }
            return liveReplayFile.takeIf { it.exists() && it.length() > 10_240L }
        }

        val mergedOk = mergeReplaySegmentsWithTransformer(
            context = context.applicationContext,
            segments = validSegments,
            outputFile = liveReplayFile,
        )
        if (mergedOk && liveReplayFile.exists() && liveReplayFile.length() > 10_240L) {
            validSegments.forEach { seg ->
                if (seg.absolutePath != liveReplayFile.absolutePath) {
                    runCatching { seg.delete() }
                }
            }
            return liveReplayFile
        }

        val largest = validSegments.maxByOrNull { it.length() }
        validSegments.forEach { seg ->
            if (seg !== largest && seg.absolutePath != liveReplayFile.absolutePath) {
                runCatching { seg.delete() }
            }
        }
        if (largest != null && largest.absolutePath != liveReplayFile.absolutePath) {
            runCatching { liveReplayFile.delete() }
            if (!largest.renameTo(liveReplayFile)) {
                runCatching {
                    largest.copyTo(liveReplayFile, overwrite = true)
                    largest.delete()
                }
            }
        }
        return liveReplayFile.takeIf { it.exists() && it.length() > 10_240L }
    }

    fun finishHostLiveAndClose() {
        if (!isHost) {
            onClose()
            return
        }
        if (!hasEndedLiveRef.compareAndSet(false, true)) return
        isEndingLive = true
        val rec = activeRecording
        val finalizedDeferred = recordingFinalized
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { rec?.stop() }
            if (finalizedDeferred != null) {
                withTimeoutOrNull(1800L) { finalizedDeferred.await() }
            }
            val readyFile = finalizeReplaySegments()
            stateViewModel.endLiveRoomAndClear(
                context = context,
                engine = engine,
                roomId = room.id,
                recordedVideoFile = readyFile,
                liveTitle = stateViewModel.activeLiveRoom?.title ?: room.title,
            )
            withContext(Dispatchers.Main) {
                onClose()
            }
        }
    }

    // Join/Leave WS Live room (offloaded off Main thread)
    DisposableEffect(room.id) {
        scope.launch(Dispatchers.IO) {
            runCatching { engine.joinLiveRoom(room.id) }
        }
        onDispose {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { engine.leaveLiveRoom(room.id) }
            }
            if (isHost && hasEndedLiveRef.compareAndSet(false, true)) {
                val rec = activeRecording
                runCatching { rec?.stop() }
                val snapshot = synchronized(replaySegments) { replaySegments.toList() }
                val validSegments = snapshot.filter { it.exists() && it.length() > 10_240L }
                val fallbackBest = validSegments.maxByOrNull { it.length() }
                    ?: liveReplayFile.takeIf { it.exists() && it.length() > 10_240L }
                snapshot.forEach { seg ->
                    if (seg !== fallbackBest) {
                        runCatching { seg.delete() }
                    }
                }
                stateViewModel.endLiveRoomAndClear(
                    context = context,
                    engine = engine,
                    roomId = room.id,
                    recordedVideoFile = fallbackBest,
                    liveTitle = stateViewModel.activeLiveRoom?.title ?: room.title,
                )
            }
        }
    }

    var useFrontCamera by remember { mutableStateOf(true) }
    var micMuted by remember { mutableStateOf(false) }
    var chatInput by remember { mutableStateOf("") }
    var lastLiveChatSendAtMs by remember { mutableLongStateOf(0L) }
    var lastLiveHeartSendAtMs by remember { mutableLongStateOf(0L) }
    var remoteVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }
    val floatingHearts = remember { mutableStateListOf<Long>() }

    // WebRTC Factory & PeerConnections offloaded onto a dedicated single-thread executor
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val rtcExecutor = remember(room.id) {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "MeyinLiveRtc").apply { isDaemon = true }
        }
    }
    val rtcDisposed = remember(room.id) { AtomicBoolean(false) }
    var rtcSession by remember(room.id) { mutableStateOf<LiveWebRtcSession?>(null) }
    val peerConnections = remember(room.id) { ConcurrentHashMap<String, PeerConnection>() }
    var activeRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    fun releaseRendererSafely(renderer: SurfaceViewRenderer?) {
        renderer ?: return
        val binding = renderer.tag as? RendererTrackBinding
        runCatching { binding?.track?.removeSink(renderer) }
        binding?.track = null
        if (binding == null || binding.released.compareAndSet(false, true)) {
            runCatching { renderer.clearImage() }
            runCatching { renderer.release() }
        }
    }

    DisposableEffect(room.id, isHost) {
        val appContext = context.applicationContext
        rtcExecutor.execute {
            if (rtcDisposed.get()) return@execute
            val created = runCatching {
                val egl = EglBase.create()
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(appContext)
                        .createInitializationOptions(),
                )
                val factory = PeerConnectionFactory.builder()
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                    .createPeerConnectionFactory()
                val videoSource = if (isHost) factory.createVideoSource(false) else null
                val audioSource = if (isHost) factory.createAudioSource(MediaConstraints()) else null
                val videoTrack = videoSource?.let { factory.createVideoTrack("LIVE_V_${room.id}", it) }
                val audioTrack = audioSource?.let { factory.createAudioTrack("LIVE_A_${room.id}", it) }
                LiveWebRtcSession(
                    eglBase = egl,
                    peerFactory = factory,
                    hostVideoSource = videoSource,
                    hostAudioSource = audioSource,
                    hostVideoTrack = videoTrack,
                    hostAudioTrack = audioTrack,
                )
            }.getOrNull() ?: return@execute

            if (rtcDisposed.get()) {
                created.disposeAll()
                return@execute
            }
            mainExecutor.execute {
                if (rtcDisposed.get()) {
                    rtcExecutor.execute { created.disposeAll() }
                } else {
                    rtcSession = created
                }
            }
        }
        onDispose {
            rtcDisposed.set(true)
            releaseRendererSafely(activeRenderer)
            activeRenderer = null
            remoteVideoTrack = null
            val sessionToDispose = rtcSession
            rtcSession = null
            runCatching {
                rtcExecutor.execute {
                    val snapshot = peerConnections.values.toList()
                    peerConnections.clear()
                    snapshot.forEach { pc ->
                        runCatching {
                            pc.senders.forEach { sender -> runCatching { sender.setTrack(null, false) } }
                        }
                        runCatching { pc.close() }
                        runCatching { pc.dispose() }
                    }
                    sessionToDispose?.disposeAll()
                }
            }
            runCatching { rtcExecutor.shutdown() }
        }
    }

    LaunchedEffect(micMuted, rtcSession) {
        val audioTrack = rtcSession?.hostAudioTrack ?: return@LaunchedEffect
        if (!rtcDisposed.get()) {
            runCatching {
                rtcExecutor.execute {
                    if (!rtcDisposed.get()) {
                        runCatching { audioTrack.setEnabled(!micMuted) }
                    }
                }
            }
        }
    }

    fun closeAndDisposePeerConnectionLocked(remoteUserId: String, expected: PeerConnection? = null) {
        val target = if (expected != null) {
            if (peerConnections.remove(remoteUserId, expected)) expected else null
        } else {
            peerConnections.remove(remoteUserId)
        }
        if (target != null) {
            runCatching {
                target.senders.forEach { sender -> runCatching { sender.setTrack(null, false) } }
            }
            runCatching { target.close() }
            runCatching { target.dispose() }
        }
        if (!isHost && peerConnections.isEmpty() && !rtcDisposed.get()) {
            mainExecutor.execute {
                if (!rtcDisposed.get()) {
                    remoteVideoTrack = null
                }
            }
        }
    }

    fun createLivePeerConnectionOnRtcThread(
        session: LiveWebRtcSession,
        remoteUserId: String,
    ): PeerConnection? {
        if (rtcDisposed.get()) return null
        closeAndDisposePeerConnectionLocked(remoteUserId)
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        var createdRef: PeerConnection? = null
        val pc = session.peerFactory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate?) {
                    candidate ?: return
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            engine.sendLiveIceCandidate(
                                roomId = room.id,
                                targetUserId = remoteUserId,
                                candidate = candidate.sdp,
                                sdpMid = candidate.sdpMid,
                                sdpMlineIndex = candidate.sdpMLineIndex,
                            )
                        }
                    }
                }
                override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack && !rtcDisposed.get()) {
                        mainExecutor.execute {
                            if (!rtcDisposed.get()) {
                                remoteVideoTrack = track
                            }
                        }
                    }
                }
                override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (state == PeerConnection.IceConnectionState.DISCONNECTED ||
                        state == PeerConnection.IceConnectionState.FAILED ||
                        state == PeerConnection.IceConnectionState.CLOSED
                    ) {
                        val ref = createdRef
                        if (!rtcDisposed.get()) {
                            runCatching {
                                rtcExecutor.execute {
                                    closeAndDisposePeerConnectionLocked(remoteUserId, expected = ref)
                                }
                            }
                        }
                    }
                }
                override fun onIceConnectionReceivingChange(b: Boolean) {}
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
                override fun onAddStream(ms: MediaStream?) {}
                override fun onRemoveStream(ms: MediaStream?) {}
                override fun onDataChannel(dc: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
            },
        ) ?: return null
        createdRef = pc
        peerConnections[remoteUserId] = pc
        return pc
    }

    // WebRTC Signaling Listener (executes PeerConnection ops on rtcExecutor, FFI sends on Dispatchers.IO)
    LaunchedEffect(room.id, rtcSession) {
        val session = rtcSession ?: return@LaunchedEffect
        stateViewModel.liveSignalEvents.collect { event ->
            if (rtcDisposed.get()) return@collect
            when (event) {
                is CoreEvent.LiveViewerJoined -> if (isHost && event.roomId == room.id) {
                    runCatching {
                        rtcExecutor.execute {
                            val pc = createLivePeerConnectionOnRtcThread(session, event.viewerId) ?: return@execute
                            session.hostVideoTrack?.let { pc.addTrack(it, listOf("LIVE_STREAM")) }
                            session.hostAudioTrack?.let { pc.addTrack(it, listOf("LIVE_STREAM")) }
                            pc.createOffer(
                                object : SimpleSdpObserver() {
                                    override fun onCreateSuccess(desc: SessionDescription?) {
                                        desc ?: return
                                        runCatching {
                                            rtcExecutor.execute {
                                                if (!rtcDisposed.get() && peerConnections[event.viewerId] === pc) {
                                                    pc.setLocalDescription(SimpleSdpObserver(), desc)
                                                }
                                            }
                                        }
                                        scope.launch(Dispatchers.IO) {
                                            runCatching {
                                                engine.sendLiveOffer(room.id, event.viewerId, desc.description)
                                            }
                                        }
                                    }
                                },
                                MediaConstraints(),
                            )
                        }
                    }
                }
                is CoreEvent.LiveOfferReceived -> if (!isHost && event.roomId == room.id) {
                    runCatching {
                        rtcExecutor.execute {
                            val pc = peerConnections[event.fromUserId]
                                ?: createLivePeerConnectionOnRtcThread(session, event.fromUserId)
                                ?: return@execute
                            val offer = SessionDescription(SessionDescription.Type.OFFER, event.sdp)
                            pc.setRemoteDescription(
                                object : SimpleSdpObserver() {
                                    override fun onSetSuccess() {
                                        runCatching {
                                            rtcExecutor.execute {
                                                if (rtcDisposed.get() || peerConnections[event.fromUserId] !== pc) return@execute
                                                pc.createAnswer(
                                                    object : SimpleSdpObserver() {
                                                        override fun onCreateSuccess(desc: SessionDescription?) {
                                                            desc ?: return
                                                            runCatching {
                                                                rtcExecutor.execute {
                                                                    if (!rtcDisposed.get() && peerConnections[event.fromUserId] === pc) {
                                                                        pc.setLocalDescription(SimpleSdpObserver(), desc)
                                                                    }
                                                                }
                                                            }
                                                            scope.launch(Dispatchers.IO) {
                                                                runCatching {
                                                                    engine.sendLiveAnswer(room.id, event.fromUserId, desc.description)
                                                                }
                                                            }
                                                        }
                                                    },
                                                    MediaConstraints(),
                                                )
                                            }
                                        }
                                    }
                                },
                                offer,
                            )
                        }
                    }
                }
                is CoreEvent.LiveAnswerReceived -> if (isHost && event.roomId == room.id) {
                    runCatching {
                        rtcExecutor.execute {
                            if (rtcDisposed.get()) return@execute
                            val pc = peerConnections[event.fromUserId] ?: return@execute
                            val ans = SessionDescription(SessionDescription.Type.ANSWER, event.sdp)
                            pc.setRemoteDescription(SimpleSdpObserver(), ans)
                        }
                    }
                }
                is CoreEvent.LiveIceCandidateReceived -> if (event.roomId == room.id) {
                    runCatching {
                        rtcExecutor.execute {
                            if (rtcDisposed.get()) return@execute
                            val pc = peerConnections[event.fromUserId] ?: return@execute
                            pc.addIceCandidate(IceCandidate(event.sdpMid, event.sdpMlineIndex, event.candidate))
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    LaunchedEffect(stateViewModel.liveHeartBurstCount) {
        if (!isLowEnd && stateViewModel.liveHeartBurstCount > 0) {
            floatingHearts.add(System.nanoTime())
            if (floatingHearts.size > 10) {
                floatingHearts.removeAt(0)
            }
        }
    }

    val liveState = stateViewModel.activeLiveRoom ?: room
    val chatListState = rememberLazyListState()
    LaunchedEffect(stateViewModel.liveChatMessages.size) {
        if (stateViewModel.liveChatMessages.isNotEmpty()) {
            chatListState.animateScrollToItem(stateViewModel.liveChatMessages.lastIndex)
        }
    }

    Dialog(
        onDismissRequest = { if (!isEndingLive) finishHostLiveAndClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(enabled = !isEndingLive) { finishHostLiveAndClose() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (isHost) {
                if (hasCamAudioPerms) {
                    HostCameraXLivePreview(
                        lifecycleOwner = lifecycleOwner,
                        roomId = room.id,
                        useFrontCamera = useFrontCamera,
                        videoSource = rtcSession?.hostVideoSource,
                        replaySegments = replaySegments,
                        segmentSeq = segmentSeq,
                        onRecordingChanged = { rec, deferred ->
                            activeRecording = rec
                            recordingFinalized = deferred
                        },
                    )
                } else {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Cần quyền Camera và Micro để phát Live", color = Color.White)
                        Button(
                            onClick = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                        ) { Text("Cấp quyền", color = Color.White) }
                    }
                }
            } else {
                val activeRtcSession = rtcSession
                if (!liveState.isActive) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Phiên Live đã kết thúc", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        OutlinedButton(onClick = onClose, border = BorderStroke(1.dp, Color(0xFF272732))) {
                            Text("Quay lại", color = Color.White)
                        }
                    }
                } else if (remoteVideoTrack != null && activeRtcSession != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            SurfaceViewRenderer(ctx).apply {
                                init(activeRtcSession.eglBase.eglBaseContext, null)
                                setMirror(false)
                                setEnableHardwareScaler(true)
                                val track = remoteVideoTrack
                                track?.addSink(this)
                                tag = RendererTrackBinding(track)
                                activeRenderer = this
                            }
                        },
                        update = { view ->
                            activeRenderer = view
                            val binding = (view.tag as? RendererTrackBinding)
                                ?: RendererTrackBinding(null).also { view.tag = it }
                            val currentTrack = remoteVideoTrack
                            if (binding.track !== currentTrack) {
                                runCatching { binding.track?.removeSink(view) }
                                if (!binding.released.get()) {
                                    currentTrack?.addSink(view)
                                }
                                binding.track = currentTrack
                            }
                        },
                        onRelease = { view ->
                            releaseRendererSafely(view)
                            if (activeRenderer === view) {
                                activeRenderer = null
                            }
                        },
                    )
                } else {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MeyinLoadingIndicator(color = Color(0xFFFF3B30))
                        Text("Đang kết nối luồng Live...", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // Gradient phủ nhẹ trên & dưới để chữ luôn rõ trên Pure OLED
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
            )

            // Header trên cùng: Host info + LIVE badge + Viewer count + Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = liveState.hostAvatarUrl,
                            displayName = liveState.hostDisplayName.ifBlank { liveState.hostUsername },
                            imageLoader = imageLoader,
                            sizeDp = 30,
                        )
                        Column {
                            Text(
                                text = liveState.hostDisplayName.ifBlank { liveState.hostUsername },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = liveState.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD1D5DB),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Surface(
                    color = Color(0xFFFF3B30),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "LIVE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${liveState.viewerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (isHost) {
                    Button(
                        enabled = !isEndingLive,
                        onClick = {
                            haptics.onSegmentTick()
                            finishHostLiveAndClose()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (isEndingLive) "Đang kết thúc..." else "Kết thúc Live",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White)
                    }
                }
            }

            // Floating heart animations (reduced on low-end devices)
            if (!isLowEnd) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 24.dp, bottom = 96.dp)
                        .size(width = 64.dp, height = 200.dp),
                ) {
                    floatingHearts.forEach { keyId ->
                        key(keyId) {
                            FloatingLiveHeart(
                                keyId = keyId,
                                onFinished = { finishedId -> floatingHearts.remove(finishedId) },
                            )
                        }
                    }
                }
            }

            // Bottom area: Live chat list + Input + Host/Viewer action buttons
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LazyColumn(
                    state = chatListState,
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(
                        items = stateViewModel.liveChatMessages,
                        key = { msg -> msg.id },
                        contentType = { "live_chat_msg" },
                    ) { msg ->
                        Surface(
                            color = Color.Black.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = "${msg.senderName}: ${msg.text}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { if (it.length <= 250) chatInput = it },
                        placeholder = { Text("Bình luận trực tiếp...", color = Color(0xFF9CA3AF)) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF3A3A44),
                            unfocusedBorderColor = Color(0xFF272732),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color.Black.copy(alpha = 0.6f),
                            unfocusedContainerColor = Color.Black.copy(alpha = 0.6f),
                        ),
                        shape = RoundedCornerShape(24.dp),
                        trailingIcon = {
                            if (chatInput.isNotBlank()) {
                                IconButton(
                                    onClick = {
                                        val now = SystemClock.elapsedRealtime()
                                        val clean = chatInput.trim()
                                        if (clean.isNotEmpty() && now - lastLiveChatSendAtMs >= 400L) {
                                            lastLiveChatSendAtMs = now
                                            chatInput = ""
                                            scope.launch(Dispatchers.IO) {
                                                runCatching { engine.sendLiveChat(room.id, clean) }
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi", tint = Color.White)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )

                    if (isHost) {
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                useFrontCamera = !useFrontCamera
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF141419)),
                        ) {
                            Icon(Icons.Rounded.Cameraswitch, contentDescription = "Đổi camera", tint = Color.White)
                        }
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                micMuted = !micMuted
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (micMuted) Color(0xFFFF3B30) else Color(0xFF141419)),
                        ) {
                            Icon(
                                imageVector = if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                contentDescription = "Bật/tắt mic",
                                tint = Color.White,
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastLiveHeartSendAtMs >= 250L) {
                                    lastLiveHeartSendAtMs = now
                                    haptics.onSegmentTick()
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { engine.sendLiveHeart(room.id) }
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF3B30).copy(alpha = 0.2f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Thả tim",
                                tint = Color(0xFFFF3B30),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingLiveHeart(
    keyId: Long,
    onFinished: (Long) -> Unit,
) {
    val progress = remember(keyId) { Animatable(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(keyId) {
        progress.animateTo(1f, animationSpec = tween(durationMillis = 1200))
        currentOnFinished(keyId)
    }
    Icon(
        imageVector = Icons.Rounded.Favorite,
        contentDescription = null,
        tint = Color(0xFFFF3B30),
        modifier = Modifier
            .size(26.dp)
            .graphicsLayer {
                val p = progress.value
                translationY = -170f * p
                alpha = (1f - p).coerceIn(0f, 1f)
            },
    )
}

@SuppressLint("MissingPermission")
@Composable
private fun HostCameraXLivePreview(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    roomId: String,
    useFrontCamera: Boolean,
    videoSource: VideoSource?,
    replaySegments: MutableList<File>,
    segmentSeq: AtomicInteger,
    onRecordingChanged: (Recording?, CompletableDeferred<File?>?) -> Unit,
) {
    val context = LocalContext.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val planeCopyScratch = remember { PlaneCopyScratch() }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    var currentRecording by remember { mutableStateOf<Recording?>(null) }
    var currentFinalizedDeferred by remember { mutableStateOf<CompletableDeferred<File?>?>(null) }
    var boundCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { currentRecording?.stop() }
            runCatching { boundAnalysis?.clearAnalyzer() }
            runCatching { boundCameraProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    LaunchedEffect(useFrontCamera) {
        val prevRec = currentRecording
        val prevDeferred = currentFinalizedDeferred
        if (prevRec != null) {
            runCatching { prevRec.stop() }
            currentRecording = null
            if (prevDeferred != null) {
                withTimeoutOrNull(1500L) { prevDeferred.await() }
            }
        }

        val cameraProvider = withContext(Dispatchers.IO) {
            runCatching { ProcessCameraProvider.getInstance(context).get() }.getOrNull()
        } ?: return@LaunchedEffect
        boundCameraProvider = cameraProvider

        val selector = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        val preview = Preview.Builder().build().apply {
            surfaceProvider = previewView.surfaceProvider
        }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        boundAnalysis = analysis

        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
            runCatching {
                val observer = videoSource?.capturerObserver
                if (observer != null && imageProxy.planes.size >= 3) {
                    val w = imageProxy.width
                    val h = imageProxy.height
                    val yPlane = imageProxy.planes[0]
                    val uPlane = imageProxy.planes[1]
                    val vPlane = imageProxy.planes[2]
                    val buffer = JavaI420Buffer.allocate(w, h)
                    copyPlane(
                        src = yPlane.buffer,
                        srcRowStride = yPlane.rowStride,
                        srcPixelStride = yPlane.pixelStride,
                        dst = buffer.dataY,
                        dstStride = buffer.strideY,
                        width = w,
                        height = h,
                        scratch = planeCopyScratch,
                    )
                    copyPlane(
                        src = uPlane.buffer,
                        srcRowStride = uPlane.rowStride,
                        srcPixelStride = uPlane.pixelStride,
                        dst = buffer.dataU,
                        dstStride = buffer.strideU,
                        width = (w + 1) / 2,
                        height = (h + 1) / 2,
                        scratch = planeCopyScratch,
                    )
                    copyPlane(
                        src = vPlane.buffer,
                        srcRowStride = vPlane.rowStride,
                        srcPixelStride = vPlane.pixelStride,
                        dst = buffer.dataV,
                        dstStride = buffer.strideV,
                        width = (w + 1) / 2,
                        height = (h + 1) / 2,
                        scratch = planeCopyScratch,
                    )
                    val frame = VideoFrame(buffer, imageProxy.imageInfo.rotationDegrees, SystemClock.elapsedRealtimeNanos())
                    observer.onFrameCaptured(frame)
                    frame.release()
                }
            }
            imageProxy.close()
        }

        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.SD))
            .build()
        val videoCapture = VideoCapture.withOutput(recorder)

        runCatching {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, videoCapture)

            val segFile = File(
                context.cacheDir,
                "live_replay_${roomId}_seg_${segmentSeq.getAndIncrement()}.mp4",
            )
            synchronized(replaySegments) { replaySegments.add(segFile) }
            val outputOptions = FileOutputOptions.Builder(segFile).build()
            val finalizedDeferred = CompletableDeferred<File?>()
            currentFinalizedDeferred = finalizedDeferred
            val startedRecording = videoCapture.output
                .prepareRecording(context, outputOptions)
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(context)) { event ->
                    if (event is VideoRecordEvent.Finalize) {
                        if (event.hasError() && (!segFile.exists() || segFile.length() <= 10_240L)) {
                            finalizedDeferred.complete(null)
                        } else {
                            finalizedDeferred.complete(segFile)
                        }
                    }
                }
            currentRecording = startedRecording
            onRecordingChanged(startedRecording, finalizedDeferred)
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { previewView },
    )
}

private class LiveWebRtcSession(
    val eglBase: EglBase,
    val peerFactory: PeerConnectionFactory,
    val hostVideoSource: VideoSource?,
    val hostAudioSource: AudioSource?,
    val hostVideoTrack: VideoTrack?,
    val hostAudioTrack: AudioTrack?,
) {
    fun disposeAll() {
        runCatching { hostVideoTrack?.dispose() }
        runCatching { hostAudioTrack?.dispose() }
        runCatching { hostVideoSource?.dispose() }
        runCatching { hostAudioSource?.dispose() }
        runCatching { peerFactory.dispose() }
        runCatching { eglBase.release() }
    }
}

private class RendererTrackBinding(
    var track: VideoTrack?,
    val released: AtomicBoolean = AtomicBoolean(false),
)

@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun mergeReplaySegmentsWithTransformer(
    context: Context,
    segments: List<File>,
    outputFile: File,
): Boolean = withContext(Dispatchers.Main) {
    runCatching { outputFile.delete() }
    val editedItems = segments.map { file ->
        EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(file))).build()
    }
    val sequence = EditedMediaItemSequence.Builder(
        setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO),
    ).apply {
        editedItems.forEach { addItem(it) }
    }.build()
    val composition = Composition.Builder(sequence).build()
    suspendCancellableCoroutine { cont ->
        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    if (cont.isActive) cont.resume(false)
                }
            })
            .build()
        cont.invokeOnCancellation {
            runCatching { transformer.cancel() }
        }
        runCatching {
            transformer.start(composition, outputFile.absolutePath)
        }.onFailure {
            if (cont.isActive) cont.resume(false)
        }
    }
}

private class PlaneCopyScratch {
    var srcRowBytes: ByteArray = ByteArray(0)
    var dstRowBytes: ByteArray = ByteArray(0)

    fun ensureSrc(size: Int): ByteArray {
        if (srcRowBytes.size < size) {
            srcRowBytes = ByteArray(size)
        }
        return srcRowBytes
    }

    fun ensureDst(size: Int): ByteArray {
        if (dstRowBytes.size < size) {
            dstRowBytes = ByteArray(size)
        }
        return dstRowBytes
    }
}

private fun copyPlane(
    src: ByteBuffer,
    srcRowStride: Int,
    srcPixelStride: Int,
    dst: ByteBuffer,
    dstStride: Int,
    width: Int,
    height: Int,
    scratch: PlaneCopyScratch,
) {
    if (width <= 0 || height <= 0 || srcPixelStride <= 0 || srcRowStride <= 0 || dstStride <= 0) return
    val srcBuf = src.duplicate()
    val dstBuf = dst.duplicate()
    val srcLimit = srcBuf.limit()
    val dstLimit = dstBuf.limit()

    if (srcPixelStride == 1) {
        val rowBytes = scratch.ensureDst(width)
        for (row in 0 until height) {
            val srcPos = row * srcRowStride
            val dstPos = row * dstStride
            if (srcPos >= srcLimit || dstPos >= dstLimit) break
            val srcAvailable = srcLimit - srcPos
            val dstAvailable = dstLimit - dstPos
            val copyLen = minOf(width, srcAvailable, dstAvailable)
            if (copyLen <= 0) continue
            srcBuf.position(srcPos)
            srcBuf.get(rowBytes, 0, copyLen)
            dstBuf.position(dstPos)
            dstBuf.put(rowBytes, 0, copyLen)
        }
    } else {
        // Hỗ trợ cả NV12/NV21 (pixelStride == 2) và các định dạng stride > 1 tổng quát.
        val requiredRowSpan = (width - 1) * srcPixelStride + 1
        val srcRow = scratch.ensureSrc(requiredRowSpan)
        val dstRow = scratch.ensureDst(width)
        for (row in 0 until height) {
            val srcPos = row * srcRowStride
            val dstPos = row * dstStride
            if (srcPos >= srcLimit || dstPos >= dstLimit) break
            val srcAvailable = (srcLimit - srcPos).coerceAtMost(requiredRowSpan)
            val dstAvailable = dstLimit - dstPos
            if (srcAvailable <= 0 || dstAvailable <= 0) continue
            srcBuf.position(srcPos)
            srcBuf.get(srcRow, 0, srcAvailable)
            val maxCols = minOf(width, dstAvailable, (srcAvailable - 1) / srcPixelStride + 1)
            for (col in 0 until maxCols) {
                dstRow[col] = srcRow[col * srcPixelStride]
            }
            dstBuf.position(dstPos)
            dstBuf.put(dstRow, 0, maxCols)
        }
    }
}

private open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(err: String?) {}
    override fun onSetFailure(err: String?) {}
}
