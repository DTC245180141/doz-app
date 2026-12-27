package com.soullink.android.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Quy chuẩn tỉ lệ thu nhỏ & độ mờ khi chạm (iOS Touch Down feedback).
 */
object IosPressScale {
    const val ICON_OR_SMALL = 0.94f
    const val BUTTON = MeyinMotion.PRESS_SCALE
    const val CARD_OR_MEDIA = 0.98f
    const val ALPHA_DOWN = 0.88f
}

/**
 * Spec chuyển động dùng chung cho ModalBottomSheet (mượt, không nảy quá lâu).
 */
val IosSheetSpringSpec: FiniteAnimationSpec<Float> = MeyinMotion.sheetTween(opening = true)

/**
 * Modifier phản hồi nhấn lún cực nhẹ (scale về [scaleDown] trong 100ms),
 * cài đặt thuần bằng [Modifier.Node] để loại bỏ overhead `@Composable` modifier factory:
 * - Tắt hoàn toàn Ripple của Material 3 (`indication = null`).
 * - Tôn trọng cài đặt giảm chuyển động của hệ thống ([LocalMeyinReducedMotion]).
 */
fun Modifier.iosPress(
    scaleDown: Float = IosPressScale.BUTTON,
    alphaDown: Float = IosPressScale.ALPHA_DOWN,
    enabled: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier = if (interactionSource != null) {
    this
        .iosPressEffect(
            interactionSource = interactionSource,
            scaleDown = scaleDown,
            alphaDown = alphaDown,
            enabled = enabled,
        )
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
} else {
    this then IosPressClickableElement(
        scaleDown = scaleDown,
        alphaDown = alphaDown,
        enabled = enabled,
        role = role,
        onClick = onClick,
    )
}

/**
 * Modifier chỉ gắn hiệu ứng đồ họa nhấn lún từ một [InteractionSource] có sẵn
 * (dành cho Material `Button`, `IconButton`, `Surface(onClick = ...)`, `selectable`, `combinedClickable`,
 * hoặc `pointerInput` tự quản lý `PressInteraction`).
 */
fun Modifier.iosPressEffect(
    interactionSource: InteractionSource,
    scaleDown: Float = IosPressScale.BUTTON,
    alphaDown: Float = IosPressScale.ALPHA_DOWN,
    enabled: Boolean = true,
): Modifier = this then IosPressEffectElement(
    interactionSource = interactionSource,
    scaleDown = scaleDown,
    alphaDown = alphaDown,
    enabled = enabled,
)

private data class IosPressEffectElement(
    val interactionSource: InteractionSource,
    val scaleDown: Float,
    val alphaDown: Float,
    val enabled: Boolean,
) : ModifierNodeElement<IosPressEffectNode>() {
    override fun create(): IosPressEffectNode = IosPressEffectNode(
        interactionSource = interactionSource,
        scaleDown = scaleDown,
        alphaDown = alphaDown,
        enabled = enabled,
    )

    override fun update(node: IosPressEffectNode) {
        node.updateParams(
            interactionSource = interactionSource,
            scaleDown = scaleDown,
            alphaDown = alphaDown,
            enabled = enabled,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "iosPressEffect"
        properties["scaleDown"] = scaleDown
        properties["alphaDown"] = alphaDown
        properties["enabled"] = enabled
    }
}

private class IosPressEffectNode(
    private var interactionSource: InteractionSource,
    private var scaleDown: Float,
    private var alphaDown: Float,
    private var enabled: Boolean,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    override val shouldAutoInvalidate: Boolean = false

    private val scaleAnim = Animatable(1f)
    private val alphaAnim = Animatable(1f)
    private var collectJob: Job? = null
    private var animJob: Job? = null
    private var isPressed: Boolean = false

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
        isPressed = false
    }

    override fun onReset() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
        isPressed = false
        if (isAttached) {
            coroutineScope.launch {
                scaleAnim.snapTo(1f)
                alphaAnim.snapTo(1f)
            }
        }
    }

    fun updateParams(
        interactionSource: InteractionSource,
        scaleDown: Float,
        alphaDown: Float,
        enabled: Boolean,
    ) {
        val sourceChanged = this.interactionSource != interactionSource
        val paramsChanged =
            this.scaleDown != scaleDown || this.alphaDown != alphaDown || this.enabled != enabled
        this.interactionSource = interactionSource
        this.scaleDown = scaleDown
        this.alphaDown = alphaDown
        this.enabled = enabled
        if (sourceChanged && isAttached) {
            isPressed = false
            startCollecting()
            animateToCurrentState()
        } else if (paramsChanged && isAttached) {
            animateToCurrentState()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        val source = interactionSource
        collectJob = coroutineScope.launch {
            var pressCount = 0
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release,
                    is PressInteraction.Cancel,
                    -> pressCount = (pressCount - 1).coerceAtLeast(0)
                }
                val nextPressed = pressCount > 0
                if (nextPressed != isPressed) {
                    isPressed = nextPressed
                    animateToCurrentState()
                }
            }
        }
    }

    private fun animateToCurrentState() {
        val reducedMotion = currentValueOf(LocalMeyinReducedMotion)
        val targetScale = if (isPressed && enabled && !reducedMotion) scaleDown else 1f
        val targetAlpha = if (isPressed && enabled) alphaDown else 1f
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (reducedMotion) {
                scaleAnim.snapTo(targetScale)
                alphaAnim.snapTo(targetAlpha)
            } else {
                val spec = MeyinMotion.pressTween<Float>(false)
                launch { scaleAnim.animateTo(targetScale, spec) }
                launch { alphaAnim.animateTo(targetAlpha, spec) }
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
                alpha = alphaAnim.value
            }
        }
    }
}

private data class IosPressClickableElement(
    val scaleDown: Float,
    val alphaDown: Float,
    val enabled: Boolean,
    val role: Role?,
    val onClick: () -> Unit,
) : ModifierNodeElement<IosPressClickableNode>() {
    override fun create(): IosPressClickableNode = IosPressClickableNode(
        scaleDown = scaleDown,
        alphaDown = alphaDown,
        enabled = enabled,
        role = role,
        onClick = onClick,
    )

    override fun update(node: IosPressClickableNode) {
        node.updateParams(
            scaleDown = scaleDown,
            alphaDown = alphaDown,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "iosPress"
        properties["scaleDown"] = scaleDown
        properties["alphaDown"] = alphaDown
        properties["enabled"] = enabled
        properties["role"] = role
    }
}

private class IosPressClickableNode(
    private var scaleDown: Float,
    private var alphaDown: Float,
    private var enabled: Boolean,
    private var role: Role?,
    private var onClick: () -> Unit,
) : DelegatingNode(), LayoutModifierNode, SemanticsModifierNode, CompositionLocalConsumerModifierNode {
    override val shouldAutoInvalidate: Boolean = false

    private val scaleAnim = Animatable(1f)
    private val alphaAnim = Animatable(1f)
    private var animJob: Job? = null
    private var isPressed: Boolean = false

    private val pointerInputNode = delegate(
        SuspendingPointerInputModifierNode {
            detectTapGestures(
                onPress = {
                    if (!enabled) return@detectTapGestures
                    setPressed(true)
                    try {
                        tryAwaitRelease()
                    } finally {
                        setPressed(false)
                    }
                },
                onTap = {
                    if (enabled) {
                        onClick()
                    }
                },
            )
        },
    )

    override fun onDetach() {
        animJob?.cancel()
        animJob = null
        isPressed = false
    }

    override fun onReset() {
        animJob?.cancel()
        animJob = null
        isPressed = false
        if (isAttached) {
            coroutineScope.launch {
                scaleAnim.snapTo(1f)
                alphaAnim.snapTo(1f)
            }
        }
    }

    fun updateParams(
        scaleDown: Float,
        alphaDown: Float,
        enabled: Boolean,
        role: Role?,
        onClick: () -> Unit,
    ) {
        val semanticsChanged = this.enabled != enabled || this.role != role
        val animParamsChanged =
            this.scaleDown != scaleDown || this.alphaDown != alphaDown || this.enabled != enabled
        this.scaleDown = scaleDown
        this.alphaDown = alphaDown
        this.enabled = enabled
        this.role = role
        this.onClick = onClick
        if (!enabled && isPressed) {
            isPressed = false
        }
        if (animParamsChanged && isAttached) {
            animateToCurrentState()
        }
        if (semanticsChanged) {
            invalidateSemantics()
        }
    }

    private fun setPressed(pressed: Boolean) {
        if (isPressed == pressed) return
        isPressed = pressed
        if (isAttached) {
            animateToCurrentState()
        }
    }

    private fun animateToCurrentState() {
        val reducedMotion = currentValueOf(LocalMeyinReducedMotion)
        val targetScale = if (isPressed && enabled && !reducedMotion) scaleDown else 1f
        val targetAlpha = if (isPressed && enabled) alphaDown else 1f
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (reducedMotion) {
                scaleAnim.snapTo(targetScale)
                alphaAnim.snapTo(targetAlpha)
            } else {
                val spec = MeyinMotion.pressTween<Float>(false)
                launch { scaleAnim.animateTo(targetScale, spec) }
                launch { alphaAnim.animateTo(targetAlpha, spec) }
            }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        this@IosPressClickableNode.role?.let { this.role = it }
        if (!enabled) {
            disabled()
        }
        onClick {
            if (enabled) {
                onClick()
                true
            } else {
                false
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
                alpha = alphaAnim.value
            }
        }
    }
}

/**
 * Đường kẻ phân cách siêu mảnh 0.5.dp chuẩn iOS (`Color.White/Black.copy(alpha = 0.08f)`).
 */
@Composable
fun IosDivider(
    modifier: Modifier = Modifier,
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/**
 * Đảm bảo cửa sổ `Dialog` (Story, Reels, FullScreen Image/Video) luôn tràn viền Edge-to-Edge
 * với Status Bar và Navigation Bar trong suốt liền mạch, không bị Android ép scrim mờ.
 */
@Composable
fun ConfigureEdgeToEdgeDialogWindow(
    isDarkBackground: Boolean = true,
) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = AndroidColor.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = AndroidColor.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !isDarkBackground
        controller.isAppearanceLightNavigationBars = !isDarkBackground
    }
}
