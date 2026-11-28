package com.soullink.android.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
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
enum class CoupleThemeAccent(
    val id: String,
    val displayName: String,
    val darkPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkSecondary: Color,
) {
    ROSE(
        id = "rose",
        displayName = "Hồng Ngọt Ngào",
        darkPrimary = Color(0xFFFB7185),
        darkPrimaryContainer = Color(0xFF4C0519),
        darkSecondary = Color(0xFFA78BFA),
    ),
    INDIGO(
        id = "indigo",
        displayName = "Chàm Huyền Bí",
        darkPrimary = Color(0xFF818CF8),
        darkPrimaryContainer = Color(0xFF312E81),
        darkSecondary = Color(0xFFF472B6),
    ),
    VIOLET(
        id = "violet",
        displayName = "Tím Mộng Mơ",
        darkPrimary = Color(0xFFA78BFA),
        darkPrimaryContainer = Color(0xFF4C1D95),
        darkSecondary = Color(0xFFFB7185),
    ),
    EMERALD(
        id = "emerald",
        displayName = "Xanh Lục Bảo",
        darkPrimary = Color(0xFF34D399),
        darkPrimaryContainer = Color(0xFF064E3B),
        darkSecondary = Color(0xFF38BDF8),
    ),
    AMBER(
        id = "amber",
        displayName = "Hổ Phách Ấm",
        darkPrimary = Color(0xFFFBBF24),
        darkPrimaryContainer = Color(0xFF78350F),
        darkSecondary = Color(0xFFFB7185),
    ),
    CYAN(
        id = "cyan",
        displayName = "Xanh Biển Sâu",
        darkPrimary = Color(0xFF22D3EE),
        darkPrimaryContainer = Color(0xFF164E63),
        darkSecondary = Color(0xFF818CF8),
    ),
    BLUE(
        id = "blue",
        displayName = "Xanh Lam",
        darkPrimary = Color(0xFF60A5FA),
        darkPrimaryContainer = Color(0xFF1E3A8A),
        darkSecondary = Color(0xFFF472B6),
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
private val SoulLinkMotionScheme = object : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessLow,
    )

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.7f,
        stiffness = Spring.StiffnessMedium,
    )

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessLow,
    )

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessLow,
    )

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessMediumLow,
    )

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessLow,
    )
}

private fun fallbackDarkScheme(accent: CoupleThemeAccent): ColorScheme = darkColorScheme(
    primary = accent.darkPrimary,
    onPrimary = Color(0xFF000000),
    primaryContainer = accent.darkPrimaryContainer,
    onPrimaryContainer = IosDarkTextPrimary,
    secondary = accent.darkSecondary,
    onSecondary = Color(0xFF000000),
    tertiary = Color(0xFF34D399),
    background = IosDarkBackground,
    onBackground = IosDarkTextPrimary,
    surface = IosDarkSurface,
    onSurface = IosDarkTextPrimary,
    surfaceVariant = IosDarkSurfaceSecondary,
    onSurfaceVariant = IosTextSecondary,
    surfaceDim = IosDarkBackground,
    surfaceBright = IosDarkSurfaceSecondary,
    surfaceContainerLowest = IosDarkBackground,
    surfaceContainerLow = IosDarkSurface,
    surfaceContainer = IosDarkSurface,
    surfaceContainerHigh = IosDarkSurface,
    surfaceContainerHighest = IosDarkSurfaceSecondary,
    outline = IosDarkDivider,
    outlineVariant = IosDarkDivider,
)

/**
 * OLED Pure Black Solid Surface Theme (Dark Mode Only):
 * - `#000000` canvas, `#121212` cards/sheets, `#1C1C1E` inputs/secondary, `#262629` subtle borders.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SoulLinkTheme(
    dynamicColor: Boolean = false,
    coupleAccent: CoupleThemeAccent = CoupleThemeAccent.ROSE,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(dynamicColor, coupleAccent, context) {
        if (dynamicColor) {
            dynamicDarkColorScheme(context).copy(
                primary = coupleAccent.darkPrimary,
                onPrimary = Color(0xFF000000),
                primaryContainer = coupleAccent.darkPrimaryContainer,
                onPrimaryContainer = IosDarkTextPrimary,
                secondary = coupleAccent.darkSecondary,
                onSecondary = Color(0xFF000000),
                background = IosDarkBackground,
                onBackground = IosDarkTextPrimary,
                surface = IosDarkSurface,
                onSurface = IosDarkTextPrimary,
                surfaceVariant = IosDarkSurfaceSecondary,
                onSurfaceVariant = IosTextSecondary,
                surfaceDim = IosDarkBackground,
                surfaceBright = IosDarkSurfaceSecondary,
                surfaceContainerLowest = IosDarkBackground,
                surfaceContainerLow = IosDarkSurface,
                surfaceContainer = IosDarkSurface,
                surfaceContainerHigh = IosDarkSurface,
                surfaceContainerHighest = IosDarkSurfaceSecondary,
                outline = IosDarkDivider,
                outlineVariant = IosDarkDivider,
            )
        } else {
            fallbackDarkScheme(coupleAccent)
        }
    }

    val couplePalette = remember(coupleAccent) {
        CouplePalette(
            accent = coupleAccent,
            heartColor = Color(0xFFFB7185),
            onlineBadgeColor = Color(0xFF34D399),
            encryptedBadgeColor = Color(0xFF34D399),
        )
    }

    val hardwareProfile = rememberDeviceHardwareProfile()
    val glassTokens = remember {
        liquidGlassTokens(isDark = true)
    }

    ProvideAppDimens {
        CompositionLocalProvider(
            LocalDeviceHardwareProfile provides hardwareProfile,
            LocalCouplePalette provides couplePalette,
            LocalLiquidGlassDarkTheme provides true,
            LocalLiquidGlassTokens provides glassTokens,
            LocalRippleConfiguration provides null,
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                motionScheme = SoulLinkMotionScheme,
                typography = SoulLinkTypography,
                content = content,
            )
        }
    }
}
