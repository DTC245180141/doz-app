package com.soullink.android.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.soullink.android.hardware.LocalDeviceHardwareProfile
import com.soullink.android.hardware.rememberDeviceHardwareProfile
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.LocalLiquidGlassTokens
import com.soullink.android.ui.theme.glass.liquidGlassTokens

@Immutable
enum class ThemeMode(
    val id: String,
    val displayName: String,
    val subtitle: String,
) {
    DARK(
        id = "dark",
        displayName = "Nền tối (OLED)",
        subtitle = "Đen tuyền tiết kiệm pin",
    ),
    LIGHT(
        id = "light",
        displayName = "Nền sáng",
        subtitle = "Nền trắng sạch, tương phản cao",
    ),
    SYSTEM(
        id = "system",
        displayName = "Theo hệ thống",
        subtitle = "Tự động theo chế độ sáng/tối của máy",
    ),
    ;

    companion object {
        fun fromId(id: String?): ThemeMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SYSTEM
    }
}

@Immutable
enum class CoupleThemeAccent(
    val id: String,
    val displayName: String,
    val darkPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkSecondary: Color,
    val lightPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightSecondary: Color,
) {
    ROSE(
        id = "rose",
        displayName = "Hồng Ngọt Ngào",
        darkPrimary = Color(0xFFFB7185),
        darkPrimaryContainer = Color(0xFF4C0519),
        darkSecondary = Color(0xFFA78BFA),
        lightPrimary = Color(0xFFE11D48),
        lightPrimaryContainer = Color(0xFFFFE4E6),
        lightSecondary = Color(0xFF7C3AED),
    ),
    INDIGO(
        id = "indigo",
        displayName = "Chàm Huyền Bí",
        darkPrimary = Color(0xFF818CF8),
        darkPrimaryContainer = Color(0xFF312E81),
        darkSecondary = Color(0xFFF472B6),
        lightPrimary = Color(0xFF4F46E5),
        lightPrimaryContainer = Color(0xFFE0E7FF),
        lightSecondary = Color(0xFFDB2777),
    ),
    VIOLET(
        id = "violet",
        displayName = "Tím Mộng Mơ",
        darkPrimary = Color(0xFFA78BFA),
        darkPrimaryContainer = Color(0xFF4C1D95),
        darkSecondary = Color(0xFFFB7185),
        lightPrimary = Color(0xFF7C3AED),
        lightPrimaryContainer = Color(0xFFEDE9FE),
        lightSecondary = Color(0xFFE11D48),
    ),
    EMERALD(
        id = "emerald",
        displayName = "Xanh Lục Bảo",
        darkPrimary = Color(0xFF34D399),
        darkPrimaryContainer = Color(0xFF064E3B),
        darkSecondary = Color(0xFF38BDF8),
        lightPrimary = Color(0xFF059669),
        lightPrimaryContainer = Color(0xFFD1FAE5),
        lightSecondary = Color(0xFF0284C7),
    ),
    AMBER(
        id = "amber",
        displayName = "Hổ Phách Ấm",
        darkPrimary = Color(0xFFFBBF24),
        darkPrimaryContainer = Color(0xFF78350F),
        darkSecondary = Color(0xFFFB7185),
        lightPrimary = Color(0xFFD97706),
        lightPrimaryContainer = Color(0xFFFEF3C7),
        lightSecondary = Color(0xFFE11D48),
    ),
    CYAN(
        id = "cyan",
        displayName = "Xanh Biển Sâu",
        darkPrimary = Color(0xFF22D3EE),
        darkPrimaryContainer = Color(0xFF164E63),
        darkSecondary = Color(0xFF818CF8),
        lightPrimary = Color(0xFF0891B2),
        lightPrimaryContainer = Color(0xFFCFFAFE),
        lightSecondary = Color(0xFF4F46E5),
    ),
    BLUE(
        id = "blue",
        displayName = "Xanh Lam",
        darkPrimary = Color(0xFF60A5FA),
        darkPrimaryContainer = Color(0xFF1E3A8A),
        darkSecondary = Color(0xFFF472B6),
        lightPrimary = Color(0xFF2563EB),
        lightPrimaryContainer = Color(0xFFDBEAFE),
        lightSecondary = Color(0xFFDB2777),
    ),
    ;

    companion object {
        fun fromId(id: String?): CoupleThemeAccent =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ROSE
    }
}

@Immutable
data class CouplePalette(
    val accent: CoupleThemeAccent,
    val heartColor: Color,
    val onlineBadgeColor: Color,
    val encryptedBadgeColor: Color,
)

val LocalCouplePalette = staticCompositionLocalOf {
    CouplePalette(
        accent = CoupleThemeAccent.ROSE,
        heartColor = Color(0xFFF43F5E),
        onlineBadgeColor = Color(0xFF10B981),
        encryptedBadgeColor = Color(0xFF34D399),
    )
}

// iOS Minimalist Solid Surface & Container tokens (High-Contrast, 100% Opaque, OLED Dark)
val SoulLinkDarkBackground = IosDarkBackground
val SoulLinkDarkSurface = IosDarkSurface
val SoulLinkDarkSurfaceVariant = IosDarkSurfaceSecondary

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun meyinMotionScheme(reducedMotion: Boolean): MotionScheme = object : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.sheetTween(reducedMotion = reducedMotion, opening = true)

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.pressTween(reducedMotion = reducedMotion)

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.screenTween(reducedMotion = reducedMotion, durationMillis = MeyinMotion.SCREEN_ENTER_MS)

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.sheetTween(reducedMotion = reducedMotion, opening = true)

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.tabTween(reducedMotion = reducedMotion)

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> =
        MeyinMotion.screenTween(reducedMotion = reducedMotion, durationMillis = MeyinMotion.SCREEN_FADE_IN_MS)
}

private fun fallbackDarkScheme(accent: CoupleThemeAccent): ColorScheme = darkColorScheme(
    primary = accent.darkPrimary,
    onPrimary = Color(0xFF000000),
    primaryContainer = accent.darkPrimaryContainer,
    onPrimaryContainer = IosDarkTextPrimary,
    secondary = accent.darkSecondary,
    onSecondary = Color(0xFF000000),
    tertiary = IosGreen,
    error = IosRed,
    background = OledBg,
    onBackground = IosDarkTextPrimary,
    surface = IosCardBg,
    onSurface = IosDarkTextPrimary,
    surfaceVariant = IosSheetBg,
    onSurfaceVariant = IosLabelSecondary,
    surfaceDim = OledBg,
    surfaceBright = IosSegmentActive,
    surfaceContainerLowest = OledBg,
    surfaceContainerLow = IosCardBg,
    surfaceContainer = IosCardBg,
    surfaceContainerHigh = IosSheetBg,
    surfaceContainerHighest = IosSegmentActive,
    outline = IosDividerColor,
    outlineVariant = IosDividerColor,
)

private fun fallbackLightScheme(accent: CoupleThemeAccent): ColorScheme = lightColorScheme(
    primary = accent.lightPrimary,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = accent.lightPrimaryContainer,
    onPrimaryContainer = IosLightTextPrimary,
    secondary = accent.lightSecondary,
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF059669),
    background = IosLightBackground,
    onBackground = IosLightTextPrimary,
    surface = IosLightSurface,
    onSurface = IosLightTextPrimary,
    surfaceVariant = IosLightSurfaceSecondary,
    onSurfaceVariant = IosLightTextSecondary,
    surfaceDim = IosLightBackground,
    surfaceBright = IosLightSurface,
    surfaceContainerLowest = IosLightSurface,
    surfaceContainerLow = IosLightSurface,
    surfaceContainer = IosLightSurface,
    surfaceContainerHigh = IosLightSurface,
    surfaceContainerHighest = IosLightSurfaceSecondary,
    outline = IosLightDivider,
    outlineVariant = IosLightDivider,
)

/**
 * Dual Solid-Surface Theme:
 * - Dark Mode (OLED Pure Black — Default): `#000000` canvas, `#121212` cards/sheets, `#1C1C1E` inputs/secondary, `#262629` subtle borders.
 * - Light Mode (High-Contrast Clean White): `#F8F9FA` canvas, `#FFFFFF` cards/sheets, `#F3F4F6` inputs/secondary, `#E5E7EB` subtle borders.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SoulLinkTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    coupleAccent: CoupleThemeAccent = CoupleThemeAccent.ROSE,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemInDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemInDark
    }

    val colorScheme = remember(isDark, dynamicColor, coupleAccent, context) {
        if (isDark) {
            if (dynamicColor) {
                dynamicDarkColorScheme(context).copy(
                    primary = coupleAccent.darkPrimary,
                    onPrimary = Color(0xFF000000),
                    primaryContainer = coupleAccent.darkPrimaryContainer,
                    onPrimaryContainer = IosDarkTextPrimary,
                    secondary = coupleAccent.darkSecondary,
                    onSecondary = Color(0xFF000000),
                    background = OledBg,
                    onBackground = IosDarkTextPrimary,
                    surface = IosCardBg,
                    onSurface = IosDarkTextPrimary,
                    surfaceVariant = IosSheetBg,
                    onSurfaceVariant = IosLabelSecondary,
                    surfaceDim = OledBg,
                    surfaceBright = IosSegmentActive,
                    surfaceContainerLowest = OledBg,
                    surfaceContainerLow = IosCardBg,
                    surfaceContainer = IosCardBg,
                    surfaceContainerHigh = IosSheetBg,
                    surfaceContainerHighest = IosSegmentActive,
                    outline = IosDividerColor,
                    outlineVariant = IosDividerColor,
                    error = IosRed,
                )
            } else {
                fallbackDarkScheme(coupleAccent)
            }
        } else {
            if (dynamicColor) {
                dynamicLightColorScheme(context).copy(
                    primary = coupleAccent.lightPrimary,
                    onPrimary = Color(0xFFFFFFFF),
                    primaryContainer = coupleAccent.lightPrimaryContainer,
                    onPrimaryContainer = IosLightTextPrimary,
                    secondary = coupleAccent.lightSecondary,
                    onSecondary = Color(0xFFFFFFFF),
                    background = IosLightBackground,
                    onBackground = IosLightTextPrimary,
                    surface = IosLightSurface,
                    onSurface = IosLightTextPrimary,
                    surfaceVariant = IosLightSurfaceSecondary,
                    onSurfaceVariant = IosLightTextSecondary,
                    surfaceDim = IosLightBackground,
                    surfaceBright = IosLightSurface,
                    surfaceContainerLowest = IosLightSurface,
                    surfaceContainerLow = IosLightSurface,
                    surfaceContainer = IosLightSurface,
                    surfaceContainerHigh = IosLightSurface,
                    surfaceContainerHighest = IosLightSurfaceSecondary,
                    outline = IosLightDivider,
                    outlineVariant = IosLightDivider,
                )
            } else {
                fallbackLightScheme(coupleAccent)
            }
        }
    }

    val couplePalette = remember(isDark, coupleAccent) {
        CouplePalette(
            accent = coupleAccent,
            heartColor = if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48),
            onlineBadgeColor = if (isDark) IosGreen else Color(0xFF059669),
            encryptedBadgeColor = if (isDark) IosGreen else Color(0xFF059669),
        )
    }

    val hardwareProfile = rememberDeviceHardwareProfile()
    val reducedMotion = rememberMeyinReducedMotion()
    val motionScheme = remember(reducedMotion) { meyinMotionScheme(reducedMotion) }
    val glassTokens = remember(isDark) {
        liquidGlassTokens(isDark = isDark)
    }

    ProvideAppDimens {
        CompositionLocalProvider(
            LocalDeviceHardwareProfile provides hardwareProfile,
            LocalCouplePalette provides couplePalette,
            LocalLiquidGlassDarkTheme provides isDark,
            LocalLiquidGlassTokens provides glassTokens,
            LocalMeyinReducedMotion provides reducedMotion,
            LocalRippleConfiguration provides null,
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                motionScheme = motionScheme,
                typography = SoulLinkTypography,
                content = content,
            )
        }
    }
}
