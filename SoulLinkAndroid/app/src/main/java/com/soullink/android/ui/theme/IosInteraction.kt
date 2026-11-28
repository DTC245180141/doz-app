package com.soullink.android.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * Quy chuẩn tỉ lệ thu nhỏ & độ mờ khi chạm (iOS Touch Down feedback).
 */
object IosPressScale {
    const val ICON_OR_SMALL = 0.92f
    const val BUTTON = 0.95f
    const val CARD_OR_MEDIA = 0.98f
    const val ALPHA_DOWN = 0.85f
}

/**
 * Chuyển động lò xo mượt chuẩn iOS cho ModalBottomSheet (dampingRatio = 0.85f, stiffness = Low).
 */
val IosSheetSpringSpec: FiniteAnimationSpec<Float> = spring(
    dampingRatio = 0.85f,
    stiffness = Spring.StiffnessLow,
)

/**
 * Modifier phản hồi "Lún xuống" (Squish + Dim) chuẩn iOS:
 * - Tắt hoàn toàn Ripple của Material 3 (`indication = null`).
 * - Khi chạm xuống: thu nhỏ nhẹ về [scaleDown] và giảm opacity về [alphaDown],
 *   nảy lại mượt mà bằng lò xo `spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)`.
 */
@Composable
fun Modifier.iosPress(
    scaleDown: Float = IosPressScale.BUTTON,
    alphaDown: Float = IosPressScale.ALPHA_DOWN,
    enabled: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onClick: () -> Unit,
): Modifier = this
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

/**
 * Modifier chỉ gắn hiệu ứng đồ họa "Lún xuống" từ một [InteractionSource] có sẵn
 * (dành cho Material `Button`, `IconButton`, `Surface(onClick = ...)`, `selectable`, `combinedClickable`,
 * hoặc `pointerInput` tự quản lý `PressInteraction`).
 */
@Composable
fun Modifier.iosPressEffect(
    interactionSource: InteractionSource,
    scaleDown: Float = IosPressScale.BUTTON,
    alphaDown: Float = IosPressScale.ALPHA_DOWN,
    enabled: Boolean = true,
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) scaleDown else 1f,
        animationSpec = spring(
            dampingRatio = 0.7f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "iosPressScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (isPressed && enabled) alphaDown else 1f,
        animationSpec = spring(
            dampingRatio = 0.7f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "iosPressAlpha",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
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
