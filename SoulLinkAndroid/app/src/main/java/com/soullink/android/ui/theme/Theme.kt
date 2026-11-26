package com.soullink.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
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
enum class ThemeModePreference(val label: String) {
    SYSTEM("Hệ thống"),
    DARK("Tối"),
    LIGHT("Sáng"),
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
        lightSecondary = Color(0xFF6366F1),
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

// Material 3 Standard Solid Surface & Container tokens (High-Contrast, 100% Opaque)
val SoulLinkDarkBackground = Color(0xFF0F1115)
val SoulLinkDarkSurface = Color(0xFF1A1D24)
val SoulLinkDarkSurfaceVariant = Color(0xFF232730)

val SoulLinkLightBackground = Color(0xFFF7F8FA)
val SoulLinkLightSurface = Color(0xFFFFFFFF)
val SoulLinkLightSurfaceVariant = Color(0xFFECEEF2)

private fun fallbackDarkScheme(accent: CoupleThemeAccent): ColorScheme = darkColorScheme(
    primary = accent.darkPrimary,
    onPrimary = Color(0xFF000000),
    primaryContainer = accent.darkPrimaryContainer,
    onPrimaryContainer = Color(0xFFF8FAFC),
    secondary = accent.darkSecondary,
    onSecondary = Color(0xFF000000),
    tertiary = Color(0xFF34D399),
    background = SoulLinkDarkBackground,
    onBackground = Color(0xFFF8FAFC),
    surface = SoulLinkDarkSurface,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = SoulLinkDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFB4B8C4),
    surfaceDim = Color(0xFF0F1115),
    surfaceBright = Color(0xFF262A34),
    surfaceContainerLowest = Color(0xFF0F1115),
    surfaceContainerLow = Color(0xFF1A1D24),
    surfaceContainer = Color(0xFF1A1D24),
    surfaceContainerHigh = Color(0xFF21252E),
    surfaceContainerHighest = Color(0xFF2A2E37),
    outline = Color(0xFF2A2E37),
    outlineVariant = Color(0xFF2A2E37),
)

private fun fallbackLightScheme(accent: CoupleThemeAccent): ColorScheme = lightColorScheme(
    primary = accent.lightPrimary,
    onPrimary = Color.White,
    primaryContainer = accent.lightPrimaryContainer,
    onPrimaryContainer = Color(0xFF0F172A),
    secondary = accent.lightSecondary,
    onSecondary = Color.White,
    tertiary = Color(0xFF059669),
    background = SoulLinkLightBackground,
    onBackground = Color(0xFF0F172A),
    surface = SoulLinkLightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = SoulLinkLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF475569),
    surfaceDim = Color(0xFFECEEF2),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF1F3F6),
    outline = Color(0xFFE6E8EC),
    outlineVariant = Color(0xFFE6E8EC),
)

/**
 * Material 3 Standard Solid Surface Theme for SoulLink:
 * - Light mode: Clean `#F7F8FA` canvas with pure `#FFFFFF` cards/bars and crisp `1.dp` `#E6E8EC` borders.
 * - Dark mode: Deep `#0F1115` canvas with solid `#1A1D24` cards/bars and crisp `1.dp` `#2A2E37` borders.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoulLinkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    coupleAccent: CoupleThemeAccent = CoupleThemeAccent.ROSE,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, dynamicColor, coupleAccent, context) {
        if (dynamicColor) {
            val baseDynamic = if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            if (darkTheme) {
                baseDynamic.copy(
                    primary = coupleAccent.darkPrimary,
                    onPrimary = Color(0xFF000000),
                    primaryContainer = coupleAccent.darkPrimaryContainer,
                    onPrimaryContainer = Color(0xFFF8FAFC),
                    secondary = coupleAccent.darkSecondary,
                    onSecondary = Color(0xFF000000),
                    background = SoulLinkDarkBackground,
                    onBackground = Color(0xFFF8FAFC),
                    surface = SoulLinkDarkSurface,
                    onSurface = Color(0xFFF8FAFC),
                    surfaceVariant = SoulLinkDarkSurfaceVariant,
                    onSurfaceVariant = Color(0xFFB4B4C0),
                    surfaceDim = Color(0xFF0F1115),
                    surfaceBright = Color(0xFF262A34),
                    surfaceContainerLowest = Color(0xFF0F1115),
                    surfaceContainerLow = Color(0xFF1A1D24),
                    surfaceContainer = Color(0xFF1A1D24),
                    surfaceContainerHigh = Color(0xFF21252E),
                    surfaceContainerHighest = Color(0xFF2A2E37),
                    outline = Color(0xFF2A2E37),
                    outlineVariant = Color(0xFF2A2E37),
                )
            } else {
                baseDynamic.copy(
                    primary = coupleAccent.lightPrimary,
                    primaryContainer = coupleAccent.lightPrimaryContainer,
                    onPrimaryContainer = Color(0xFF0F172A),
                    secondary = coupleAccent.lightSecondary,
                    background = SoulLinkLightBackground,
                    onBackground = Color(0xFF0F172A),
                    surface = SoulLinkLightSurface,
                    onSurface = Color(0xFF0F172A),
                    surfaceVariant = SoulLinkLightSurfaceVariant,
                    onSurfaceVariant = Color(0xFF475569),
                    surfaceDim = Color(0xFFECEEF2),
                    surfaceBright = Color(0xFFFFFFFF),
                    surfaceContainerLowest = Color(0xFFFFFFFF),
                    surfaceContainerLow = Color(0xFFFFFFFF),
                    surfaceContainer = Color(0xFFFFFFFF),
                    surfaceContainerHigh = Color(0xFFFFFFFF),
                    surfaceContainerHighest = Color(0xFFF1F3F6),
                    outline = Color(0xFFE6E8EC),
                    outlineVariant = Color(0xFFE6E8EC),
                )
            }
        } else {
            if (darkTheme) fallbackDarkScheme(coupleAccent) else fallbackLightScheme(coupleAccent)
        }
    }

    val couplePalette = remember(darkTheme, coupleAccent) {
        CouplePalette(
            accent = coupleAccent,
            heartColor = if (darkTheme) Color(0xFFFB7185) else Color(0xFFE11D48),
            onlineBadgeColor = if (darkTheme) Color(0xFF34D399) else Color(0xFF059669),
            encryptedBadgeColor = if (darkTheme) Color(0xFF34D399) else Color(0xFF059669),
        )
    }

    val activeRippleConfig = if (darkTheme) null else LocalRippleConfiguration.current

    val hardwareProfile = rememberDeviceHardwareProfile()
    val glassTokens = remember(darkTheme) {
        liquidGlassTokens(isDark = darkTheme)
    }

    ProvideAppDimens {
        CompositionLocalProvider(
            LocalDeviceHardwareProfile provides hardwareProfile,
            LocalCouplePalette provides couplePalette,
            LocalLiquidGlassDarkTheme provides darkTheme,
            LocalLiquidGlassTokens provides glassTokens,
            LocalRippleConfiguration provides activeRippleConfig,
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                content = content,
            )
        }
    }
}
