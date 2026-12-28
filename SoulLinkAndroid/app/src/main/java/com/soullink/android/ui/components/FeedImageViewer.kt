package com.soullink.android.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.hardware.LocalDeviceHardwareProfile
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.iosPressEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.abs

@Composable
internal fun FullScreenImageViewerDialog(
    post: FeedPostUiModel,
    initialIndex: Int,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    isOwnPost: Boolean = false,
    isDeletingPost: Boolean = false,
    onDeletePost: (suspend () -> Result<Unit>)? = null,
    onDismiss: () -> Unit,
) {
    val images = post.imageUrls
    if (images.isEmpty()) {
        onDismiss()
        return
    }

    val context = LocalContext.current
    val hardwareProfile = LocalDeviceHardwareProfile.current
    val dimens = LocalAppDimens.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })

    var isZoomed by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var dismissOffsetY by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }

    LaunchedEffect(saveFeedback) {
        if (saveFeedback != null) {
            delay(2500)
            saveFeedback = null
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        isZoomed = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val dragProgress = (dismissOffsetY / 700f).coerceIn(0f, 0.55f)
                        alpha = 1f - dragProgress
                    }
                    .background(Color.Black),
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !isZoomed && images.size > 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val imagePath = images[page]
                    ZoomableFeedImagePage(
                        imagePath = imagePath,
                        imageLoader = imageLoader,
                        dismissOffsetYProvider = { dismissOffsetY },
                        onDismissOffsetChange = { nextY -> dismissOffsetY = nextY },
                        dismissThresholdPx = dismissThresholdPx,
                        onZoomChanged = { zoomed ->
                            if (page == pagerState.currentPage) {
                                isZoomed = zoomed
                            }
                        },
                        onDismiss = onDismiss,
                    )
                }
            }

            // Top overlay: author info + time + Download + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeedAuthorAvatar(
                    avatarUrl = post.authorAvatarUrl,
                    displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                    imageLoader = imageLoader,
                    sizeDp = 36,
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = post.authorDisplayName.ifBlank { post.authorUsername },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (post.authorIsVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                    }
                    PostAuthorTimestampRow(
                        authorUsername = post.authorUsername,
                        createdAtIso = post.createdAt,
                        visibility = post.visibility,
                        textColor = Color.White.copy(alpha = 0.78f),
                        showUsername = false,
                    )
                }

                val downloadImgInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        if (isSaving) return@IconButton
                        haptics.onSegmentTick()
                        val currentPath = images[pagerState.currentPage]
                        scope.launch {
                            isSaving = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bytes = loadFeedImageBytesForSave(context, engine, currentPath)
                                    saveImageBytesToGallery(context, bytes)
                                }
                            }
                            result.onSuccess {
                                haptics.onPinUnlockSuccess()
                                saveFeedback = "Đã lưu ảnh vào Thư viện"
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                saveFeedback = err.message ?: "Không thể lưu ảnh"
                            }
                            isSaving = false
                        }
                    },
                    enabled = !isSaving,
                    interactionSource = downloadImgInteraction,
                    modifier = Modifier
                        .size(40.dp)
                        .iosPressEffect(
                            interactionSource = downloadImgInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            enabled = !isSaving,
                        )
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    if (isSaving) {
                        MeyinLoadingIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Tải ảnh về máy",
                            tint = Color.White,
                        )
                    }
                }

                if (isOwnPost && onDeletePost != null) {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showDeleteConfirm = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .zIndex(5f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFD32F2F).copy(alpha = 0.82f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Xóa bài viết",
                                tint = Color.White,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng trình xem ảnh",
                        tint = Color.White,
                    )
                }
            }

            if (showDeleteConfirm && onDeletePost != null) {
                AlertDialog(
                    onDismissRequest = { if (!isDeletingPost) showDeleteConfirm = false },
                    title = { Text("Xóa bài viết") },
                    text = {
                        Text("Bạn có chắc muốn xóa bài viết này không? Hành động này không thể hoàn tác.")
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !isDeletingPost,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            onClick = {
                                scope.launch {
                                    val res = onDeletePost()
                                    showDeleteConfirm = false
                                    res.onFailure { err ->
                                        if (!err.isSessionExpiredError()) {
                                            saveFeedback = err.message ?: "Không thể xóa bài viết"
                                        }
                                    }
                                }
                            },
                        ) {
                            Text(if (isDeletingPost) "Đang xóa..." else "Xóa")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !isDeletingPost,
                            onClick = { showDeleteConfirm = false },
                        ) {
                            Text("Hủy")
                        }
                    },
                )
            }

            // Bottom overlay: page indicator (1/N) and download feedback
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp, start = 16.dp, end = 16.dp),
            ) {
                saveFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }

                if (images.size > 1) {
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1}/${images.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ZoomableFeedImagePage(
    imagePath: String,
    imageLoader: ImageLoader,
    dismissOffsetYProvider: () -> Float,
    onDismissOffsetChange: (Float) -> Unit,
    dismissThresholdPx: Float,
    onZoomChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomScale by remember(imagePath) { mutableFloatStateOf(1f) }
    var offsetX by remember(imagePath) { mutableFloatStateOf(0f) }
    var offsetY by remember(imagePath) { mutableFloatStateOf(0f) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(imagePath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.05f) {
                            zoomScale = 1f
                            offsetX = 0f
                            offsetY = 0f
                            onZoomChanged(false)
                        } else {
                            zoomScale = 2.5f
                            offsetX = 0f
                            offsetY = 0f
                            onZoomChanged(true)
                        }
                    },
                )
            }
            .pointerInput(imagePath, containerSize) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalPanX = 0f
                    var totalPanY = 0f
                    var isVerticalDismiss = false
                    var isHorizontalSwipe = false

                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val pan = event.calculatePan()

                        if (pressedCount >= 2 || zoomScale > 1.02f || abs(zoomChange - 1f) > 0.005f) {
                            val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                            zoomScale = nextScale
                            if (nextScale > 1.02f) {
                                val maxOffsetX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxOffsetY = (containerSize.height * (nextScale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxOffsetX, maxOffsetX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                onZoomChanged(true)
                            } else {
                                zoomScale = 1f
                                offsetX = 0f
                                offsetY = 0f
                                onZoomChanged(false)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (!isHorizontalSwipe && pressedCount == 1) {
                            totalPanX += pan.x
                            totalPanY += pan.y

                            if (!isVerticalDismiss && (abs(totalPanX) > touchSlop || abs(totalPanY) > touchSlop)) {
                                if (abs(totalPanY) > abs(totalPanX) && totalPanY > 0f) {
                                    isVerticalDismiss = true
                                } else {
                                    isHorizontalSwipe = true
                                }
                            }

                            if (isVerticalDismiss) {
                                val nextY = (dismissOffsetYProvider() + pan.y).coerceAtLeast(0f)
                                onDismissOffsetChange(nextY)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (isVerticalDismiss) {
                        val currentDragY = dismissOffsetYProvider()
                        if (currentDragY >= dismissThresholdPx) {
                            onDismiss()
                        } else {
                            scope.launch {
                                animate(
                                    initialValue = currentDragY,
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                ) { value, _ ->
                                    onDismissOffsetChange(value)
                                }
                            }
                        }
                    }
                }
            },
    ) {
        AsyncImage(
            model = resolveFeedImageModel(imagePath),
            imageLoader = imageLoader,
            contentDescription = "Ảnh toàn màn hình",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = offsetX
                    translationY = offsetY + dismissOffsetYProvider()
                },
        )
    }
}
