package com.soullink.android.ui.theme.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalLiquidGlassDarkTheme = staticCompositionLocalOf { false }

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Stub giữ tương thích API sau khi loại bỏ hiệu ứng kính lỏng & GraphicsLayer blur.
 */
@Stable
class LiquidGlassBackdropState internal constructor()

@Composable
fun rememberLiquidGlassBackdropState(): LiquidGlassBackdropState =
    remember { LiquidGlassBackdropState() }

/**
 * Vô hiệu hóa ghi offscreen backdrop layer (no-op) để tối ưu GPU.
 */
fun Modifier.liquidGlassBackdropSource(
    state: LiquidGlassBackdropState,
): Modifier = this

@Composable
fun ProvideLiquidGlassBackdrop(
    state: LiquidGlassBackdropState?,
    content: @Composable () -> Unit,
) {
    content()
}

/**
 * Thay thế hoàn toàn hiệu ứng Kính lỏng (Liquid Glass / AGSL RuntimeShader / RenderEffect blur)
 * bằng bề mặt đặc Material 3 (100% opaque Solid Surface + viền mỏng 1.dp sắc nét).
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    blurRadius: Float = Float.NaN,
    blurRadiusDp: Dp = Dp.Unspecified,
    surfaceTier: LiquidGlassSurfaceTier = LiquidGlassSurfaceTier.STANDARD,
    tintColor: Color = Color.Unspecified,
    refractionStrength: Float = 0.035f,
    enableMirrorSwipe: Boolean = true,
    enableGyroTilt: Boolean = false,
    motionState: LiquidGlassMotionState? = null,
    useBackdropBlur: Boolean = false,
    useShaderSurface: Boolean = false,
): Modifier {
    val tokens = LiquidGlassTheme.tokens
    val solidSurfaceColor = tokens.resolveEffectiveFillTint(tintColor, surfaceTier)
    val borderColor = tokens.borderTopLeftColor
    return this
        .clip(shape)
        .background(color = solidSurfaceColor, shape = shape)
        .border(border = BorderStroke(tokens.borderWidth, borderColor), shape = shape)
}
