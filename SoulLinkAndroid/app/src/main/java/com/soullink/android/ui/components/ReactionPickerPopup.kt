package com.soullink.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.iosPressEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
enum class FeedReaction(
    val key: String,
    val emoji: String,
    val label: String,
    val tintColor: Color,
) {
    HEART("heart", "❤️", "Yêu thích", Color(0xFFE91E63)),
    LIKE("like", "👍", "Thích", Color(0xFF1877F2)),
    HAHA("haha", "😆", "Haha", Color(0xFFF7B125)),
    LOVE("love", "🥰", "Thương thương", Color(0xFFFF6B81)),
    ANGRY("angry", "😠", "Phẫn nộ", Color(0xFFE9710F)),
    RAGE("rage", "🤬", "Cực kỳ phẫn nộ", Color(0xFFD32F2F));

    companion object {
        fun fromKey(key: String?): FeedReaction? {
            val normalized = key?.trim()?.lowercase() ?: return null
            if (normalized == "care") return LOVE
            return entries.find { it.key == normalized }
        }

        fun toEmoji(key: String?): String =
            fromKey(key)?.emoji ?: "❤️"

        fun topReactionEmojis(
            reactionsCount: Map<String, Long>,
            fallbackReaction: String? = null,
            maxCount: Int = 3,
        ): List<String> {
            val sorted = reactionsCount.entries
                .filter { it.value > 0L }
                .sortedByDescending { it.value }
                .take(maxCount)
                .map { toEmoji(it.key) }
            if (sorted.isNotEmpty()) return sorted
            return fallbackReaction?.takeIf { it.isNotBlank() }?.let { listOf(toEmoji(it)) } ?: emptyList()
        }
    }
}

/**
 * Handle truy vấn tọa độ window theo yêu cầu (on-demand) qua [Modifier.Node.requireLayoutCoordinates],
 * loại bỏ hoàn toàn listener [onGloballyPositioned] chạy trên từng khung hình cuộn LazyColumn/Pager.
 */
internal class OnDemandWindowCoordsHandle {
    internal var node: OnDemandCoordsNode? = null

    fun positionInWindow(): Offset {
        val current = node ?: return Offset.Zero
        if (!current.isAttached) return Offset.Zero
        val coords = current.requireLayoutCoordinates()
        return if (coords.isAttached) coords.positionInWindow() else Offset.Zero
    }

    fun boundsInWindow(): Rect? {
        val current = node ?: return null
        if (!current.isAttached) return null
        val coords = current.requireLayoutCoordinates()
        return if (coords.isAttached) coords.boundsInWindow() else null
    }
}

internal fun Modifier.onDemandWindowCoords(handle: OnDemandWindowCoordsHandle): Modifier =
    this then OnDemandCoordsElement(handle)

private data class OnDemandCoordsElement(
    val handle: OnDemandWindowCoordsHandle,
) : ModifierNodeElement<OnDemandCoordsNode>() {
    override fun create(): OnDemandCoordsNode = OnDemandCoordsNode(handle)

    override fun update(node: OnDemandCoordsNode) {
        if (node.handle !== handle) {
            if (node.handle.node === node) {
                node.handle.node = null
            }
            node.handle = handle
            if (node.isAttached) {
                handle.node = node
            }
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "onDemandWindowCoords"
    }
}

internal class OnDemandCoordsNode(
    var handle: OnDemandWindowCoordsHandle,
) : Modifier.Node() {
    override fun onAttach() {
        handle.node = this
    }

    override fun onDetach() {
        if (handle.node === this) {
            handle.node = null
        }
    }
}

private class DockBoundsHolder(var value: Rect? = null)

/**
 * Nút thả cảm xúc dùng chung cho Bài viết (PostCard) & Bình luận (CommentItem):
 * - Tap nhanh: Thả "heart" nếu chưa thả, hoặc gỡ cảm xúc hiện tại nếu đã thả.
 * - Nhấn giữ + kéo ngang (Long-Press + Drag): Mở dock 6 cảm xúc, phóng to 1.45x + dịch lên -12.dp
 *   kèm nhãn tên cảm xúc & rung phản hồi xúc giác mỗi lần chuyển icon.
 */
@Composable
fun ReactionButton(
    reactionKey: String?,
    isReacted: Boolean,
    reactionsCount: Map<String, Long>,
    totalCount: Long,
    defaultHeartColor: Color,
    onQuickTap: () -> Unit,
    onReactionSelect: (FeedReaction) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showSummaryCluster: Boolean = !compact,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val pressScope = rememberCoroutineScope()
    val pressInteractionSource = remember { MutableInteractionSource() }

    var showDock by remember { mutableStateOf(false) }
    var hoveredReaction by remember { mutableStateOf<FeedReaction?>(null) }
    val buttonCoordsHandle = remember { OnDemandWindowCoordsHandle() }
    val dockBoundsHolder = remember { DockBoundsHolder() }

    val latestOnQuickTap by rememberUpdatedState(onQuickTap)
    val latestOnReactionSelect by rememberUpdatedState(onReactionSelect)

    val activeReaction = remember(isReacted, reactionKey) {
        if (isReacted) FeedReaction.fromKey(reactionKey) ?: FeedReaction.HEART else null
    }
    val activeTint = activeReaction?.tintColor ?: defaultHeartColor

    // Hiệu ứng nảy spring nhẹ khi người dùng đổi hoặc thả cảm xúc (không chạy coroutine thừa trên từng item cuộn)
    var bounceTrigger by remember { mutableStateOf(false) }
    var previousReacted by remember { mutableStateOf(isReacted) }
    var previousReactionKey by remember { mutableStateOf(activeReaction?.key) }
    SideEffect(activeReaction?.key, isReacted) {
        val currentKey = activeReaction?.key
        if (isReacted && (!previousReacted || previousReactionKey != currentKey)) {
            bounceTrigger = true
        }
        previousReacted = isReacted
        previousReactionKey = currentKey
    }
    val iconScaleState = animateFloatAsState(
        targetValue = if (bounceTrigger) 1.18f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        finishedListener = { bounceTrigger = false },
        label = "reaction_btn_bounce",
    )

    val topEmojis = remember(reactionsCount, reactionKey, isReacted, showSummaryCluster) {
        if (showSummaryCluster) {
            FeedReaction.topReactionEmojis(
                reactionsCount = reactionsCount,
                fallbackReaction = if (isReacted) reactionKey else null,
                maxCount = 3,
            )
        } else {
            emptyList()
        }
    }

    Box(modifier = modifier) {
        val pillBackground = if (!compact && activeReaction != null) {
            activeTint.copy(alpha = 0.12f)
        } else {
            Color.Transparent
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .iosPressEffect(
                    interactionSource = pressInteractionSource,
                    scaleDown = IosPressScale.ICON_OR_SMALL,
                    alphaDown = IosPressScale.ALPHA_DOWN,
                )
                .clip(RoundedCornerShape(999.dp))
                .background(pillBackground)
                .onDemandWindowCoords(buttonCoordsHandle)
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop
                    val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                    val xPaddingPx = with(density) { 20.dp.toPx() }
                    val xCancelPaddingPx = with(density) { 56.dp.toPx() }
                    val yTopPaddingPx = with(density) { 96.dp.toPx() }
                    val yBottomPaddingPx = with(density) { 120.dp.toPx() }

                    fun resolveHovered(windowPos: Offset): FeedReaction? {
                        val bounds = dockBoundsHolder.value ?: return null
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
                        val index = ((windowPos.x - bounds.left) / slotWidth)
                            .toInt()
                            .coerceIn(0, FeedReaction.entries.lastIndex)
                        return FeedReaction.entries[index]
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        val pressInteraction = PressInteraction.Press(startPos)
                        pressScope.launch { pressInteractionSource.emit(pressInteraction) }
                        var releasedQuickly = false
                        var cancelledByMove = false

                        withTimeoutOrNull(longPressTimeout) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    change?.consume()
                                    releasedQuickly = true
                                    break
                                }
                                if ((change.position - startPos).getDistance() > touchSlop) {
                                    cancelledByMove = true
                                    break
                                }
                            }
                        }

                        if (cancelledByMove) {
                            pressScope.launch { pressInteractionSource.emit(PressInteraction.Cancel(pressInteraction)) }
                            return@awaitEachGesture
                        }

                        if (releasedQuickly) {
                            pressScope.launch { pressInteractionSource.emit(PressInteraction.Release(pressInteraction)) }
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnQuickTap()
                            return@awaitEachGesture
                        }

                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        val buttonOriginInWindow = buttonCoordsHandle.positionInWindow()
                        hoveredReaction = null
                        showDock = true

                        var maxDistanceFromStart = 0f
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
                            if (dist > maxDistanceFromStart) {
                                maxDistanceFromStart = dist
                            }
                            val nextHovered = resolveHovered(buttonOriginInWindow + change.position)
                            if (nextHovered != hoveredReaction) {
                                hoveredReaction = nextHovered
                                if (nextHovered != null) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }

                        pressScope.launch { pressInteractionSource.emit(PressInteraction.Release(pressInteraction)) }
                        val selected = hoveredReaction
                        hoveredReaction = null
                        if (selected != null) {
                            showDock = false
                            latestOnReactionSelect(selected)
                        } else if (maxDistanceFromStart <= touchSlop * 2f) {
                            // Nhả tay tại chỗ -> giữ dock mở để người dùng tap chọn trực tiếp
                            showDock = true
                        } else {
                            // Kéo ra xa ngoài vùng dock -> hủy thao tác
                            showDock = false
                        }
                    }
                }
                .padding(
                    horizontal = if (compact) 6.dp else 10.dp,
                    vertical = if (compact) 3.dp else 6.dp,
                ),
        ) {
            if (activeReaction != null) {
                Text(
                    text = activeReaction.emoji,
                    fontSize = if (compact) 13.sp else 18.sp,
                    modifier = Modifier.graphicsLayer {
                        val s = iconScaleState.value
                        scaleX = s
                        scaleY = s
                    },
                )
                if (compact) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = activeReaction.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = activeTint,
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.FavoriteBorder,
                    contentDescription = if (compact) "Thích bình luận" else "Thả cảm xúc",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(if (compact) 13.dp else 20.dp),
                )
                if (compact) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Thích",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!compact) {
                if (topEmojis.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((-4).dp),
                    ) {
                        topEmojis.forEach { emoji ->
                            Text(text = emoji, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$totalCount",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (activeReaction != null) FontWeight.Bold else FontWeight.Medium,
                    color = if (activeReaction != null) activeTint else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val popupOffsetY = with(density) { if (compact) -148.dp.roundToPx() else -160.dp.roundToPx() }
        ReactionPickerPopup(
            visible = showDock,
            hoveredReaction = hoveredReaction,
            onDockBoundsChanged = { bounds -> dockBoundsHolder.value = bounds },
            onDismissRequest = {
                hoveredReaction = null
                showDock = false
            },
            onReactionSelect = { rx ->
                hoveredReaction = null
                showDock = false
                latestOnReactionSelect(rx)
            },
            offset = IntOffset(0, popupOffsetY),
        )
    }
}

/**
 * Floating 6-reaction dock popup (Facebook-style).
 * Hỗ trợ cả kéo trượt ngón tay (hover magnification 1.45x + nhãn tên cảm xúc) lẫn tap trực tiếp.
 */
@Composable
fun ReactionPickerPopup(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    onReactionSelect: (FeedReaction) -> Unit,
    modifier: Modifier = Modifier,
    offset: IntOffset = IntOffset(0, -150),
    hoveredReaction: FeedReaction? = null,
    onDockBoundsChanged: ((Rect) -> Unit)? = null,
) {
    if (!visible) return

    Popup(
        alignment = Alignment.TopCenter,
        offset = offset,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        // Khoảng đệm phía trên để icon phóng to (1.45x, -12.dp) và nhãn tên không bị cắt bởi bounds Popup
        Box(
            modifier = modifier.padding(top = 42.dp, bottom = 6.dp, start = 8.dp, end = 8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 4.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .onPlaced { coords ->
                        onDockBoundsChanged?.invoke(coords.boundsInWindow())
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FeedReaction.entries.forEach { reaction ->
                        ReactionIconItem(
                            reaction = reaction,
                            isHovered = hoveredReaction == reaction,
                            hasAnyHovered = hoveredReaction != null,
                            onClick = {
                                onReactionSelect(reaction)
                                onDismissRequest()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionIconItem(
    reaction: FeedReaction,
    isHovered: Boolean,
    hasAnyHovered: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = when {
            isHovered -> 1.45f
            hasAnyHovered -> 0.88f
            else -> 1.0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "reaction_scale_${reaction.key}",
    )
    val offsetY by animateFloatAsState(
        targetValue = if (isHovered) -12f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "reaction_offset_${reaction.key}",
    )
    val density = LocalDensity.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(40.dp),
    ) {
        AnimatedVisibility(
            visible = isHovered,
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, with(density) { -38.dp.roundToPx() }) },
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF1A1D24),
                shadowElevation = 2.dp,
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
                .size(40.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = with(density) { offsetY.dp.toPx() }
                },
        ) {
            Text(
                text = reaction.emoji,
                fontSize = 24.sp,
            )
        }
    }
}
