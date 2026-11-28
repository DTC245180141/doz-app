package com.soullink.android.ui.theme.glass

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import com.soullink.android.ui.theme.IosDarkDivider
import com.soullink.android.ui.theme.IosDarkSurface
import com.soullink.android.ui.theme.IosDarkTextPrimary
import com.soullink.android.ui.theme.IosLightDivider
import com.soullink.android.ui.theme.IosLightSurface
import com.soullink.android.ui.theme.IosLightTextPrimary
import com.soullink.android.ui.theme.IosTextSecondary
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Mức độ nâng nổi (Surface Tier) chuẩn Material 3 Solid Surface:
 * - [STANDARD]: Bề mặt thẻ tiêu chuẩn (`surfaceContainerLow`), 100% đặc.
 * - [ELEVATED_OVERLAY]: Thành phần nổi như thanh điều hướng, TopAppBar, BottomSheet, Dialog
 *   (`surfaceContainerHigh` / `surfaceContainer`), 100% đặc.
 */
@Immutable
enum class LiquidGlassSurfaceTier {
    STANDARD,
    ELEVATED_OVERLAY,
}

/**
 * Bộ Token bề mặt đặc (Solid Surface) chuẩn Material 3 cho Dark Mode và Light Mode.
 * Loại bỏ hoàn toàn blur/xuyên thấu để tối ưu GPU và đảm bảo độ tương phản chữ cao.
 */
@Immutable
data class LiquidGlassTokens(
    val isDark: Boolean,
    val fillTint: Color,
    val fillTintElevated: Color,
    val standardBlurDp: Dp,
    val elevatedBlurDp: Dp,
    val borderWidth: Dp,
    val borderTopLeftColor: Color,
    val borderMidColor: Color,
    val borderBottomRightColor: Color,
    val ambientShadowElevation: Dp,
    val ambientShadowAlpha: Float,
    val contentColor: Color,
    val secondaryContentColor: Color,
) {
    fun blurDpFor(tier: LiquidGlassSurfaceTier): Dp = 0.dp

    fun fillTintFor(tier: LiquidGlassSurfaceTier): Color = when (tier) {
        LiquidGlassSurfaceTier.STANDARD -> fillTint
        LiquidGlassSurfaceTier.ELEVATED_OVERLAY -> fillTintElevated
    }

    fun createSpecularBorderBrush(widthPx: Float, heightPx: Float): Brush =
        SolidColor(borderTopLeftColor)

    fun createGlassFillBrush(
        widthPx: Float,
        heightPx: Float,
        tintOverride: Color = Color.Unspecified,
        tier: LiquidGlassSurfaceTier = LiquidGlassSurfaceTier.STANDARD,
    ): Brush = SolidColor(resolveEffectiveFillTint(tintOverride, tier))

    fun resolveEffectiveFillTint(
        tintOverride: Color,
        tier: LiquidGlassSurfaceTier = LiquidGlassSurfaceTier.STANDARD,
    ): Color {
        val baseSurface = fillTintFor(tier)
        if (tintOverride == Color.Unspecified) {
            return baseSurface
        }
        return if (tintOverride.alpha >= 0.99f) {
            tintOverride.copy(alpha = 1f)
        } else {
            // Pha trộn mượt trên nền đặc 100% để tuyệt đối không bao giờ xuyên thấu nội dung phía sau
            tintOverride.compositeOver(baseSurface).copy(alpha = 1f)
        }
    }
}

fun liquidGlassTokens(isDark: Boolean): LiquidGlassTokens {
    return if (isDark) {
        LiquidGlassTokens(
            isDark = true,
            fillTint = IosDarkSurface,
            fillTintElevated = IosDarkSurface,
            standardBlurDp = 0.dp,
            elevatedBlurDp = 0.dp,
            borderWidth = 0.5.dp,
            borderTopLeftColor = IosDarkDivider,
            borderMidColor = IosDarkDivider,
            borderBottomRightColor = IosDarkDivider,
            ambientShadowElevation = 0.dp,
            ambientShadowAlpha = 0f,
            contentColor = IosDarkTextPrimary,
            secondaryContentColor = IosTextSecondary,
        )
    } else {
        LiquidGlassTokens(
            isDark = false,
            fillTint = IosLightSurface,
            fillTintElevated = IosLightSurface,
            standardBlurDp = 0.dp,
            elevatedBlurDp = 0.dp,
            borderWidth = 0.5.dp,
            borderTopLeftColor = IosLightDivider,
            borderMidColor = IosLightDivider,
            borderBottomRightColor = IosLightDivider,
            ambientShadowElevation = 1.dp,
            ambientShadowAlpha = 0.04f,
            contentColor = IosLightTextPrimary,
            secondaryContentColor = IosTextSecondary,
        )
    }
}

val LocalLiquidGlassTokens = staticCompositionLocalOf<LiquidGlassTokens?> { null }

object LiquidGlassTheme {
    val tokens: LiquidGlassTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidGlassTokens.current
            ?: liquidGlassTokens(isDark = LocalLiquidGlassDarkTheme.current || isSystemInDarkTheme())
}

/**
 * Bóng đổ nhẹ chuẩn Material 3 trong Light Mode để tách thẻ đặc khỏi nền sáng.
 */
fun Modifier.liquidGlassShadow(
    shape: Shape,
    tokens: LiquidGlassTokens,
    enabled: Boolean = true,
): Modifier {
    if (!enabled || tokens.isDark || tokens.ambientShadowElevation <= 0.dp || tokens.ambientShadowAlpha <= 0f) {
        return this
    }
    return try {
        val shadowTint = Color.Black.copy(alpha = tokens.ambientShadowAlpha)
        this.shadow(
            elevation = tokens.ambientShadowElevation,
            shape = shape,
            clip = false,
            ambientColor = shadowTint,
            spotColor = shadowTint,
        )
    } catch (_: Throwable) {
        this
    }
}

/**
 * Bọc an toàn (try-catch) cho mọi hiệu ứng đồ họa nâng cao (AGSL RuntimeShader / RenderEffect).
 * Nếu GPU đời mới chưa tương thích shader thì tự động hạ về Modifier gốc (render cơ bản) thay vì crash.
 */
fun Modifier.safeAdvancedGraphicsEffect(
    effectBlock: (Modifier) -> Modifier,
): Modifier = try {
    effectBlock(this)
} catch (_: Throwable) {
    this
}

/**
 * Vô hiệu hóa hoàn toàn làm mờ cửa sổ Dialog/Sheet; giữ chữ ký hàm để tương thích lời gọi cũ.
 */
@Composable
fun EnableLiquidDialogWindowBlur(blurRadiusPx: Int = 0) = Unit
