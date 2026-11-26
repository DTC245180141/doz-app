package com.soullink.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
enum class ScreenWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

@Immutable
data class AppDimens(
    val widthClass: ScreenWidthClass = ScreenWidthClass.MEDIUM,
    val screenWidthDp: Int = 400,
    val screenHeightDp: Int = 800,
    val densityDpi: Int = 440,
    val systemFontScale: Float = 1f,
    val isCompact: Boolean = false,
    val isExpanded: Boolean = false,
    val screenHorizontalPadding: Dp = 16.dp,
    val itemSpacing: Dp = 10.dp,
    val cardPadding: Dp = 14.dp,
    val sectionSpacing: Dp = 12.dp,
    val headlineTitleSize: TextUnit = 22.sp,
    val navBarHorizontalPadding: Dp = 12.dp,
    val navBarLabelFontSize: TextUnit = 10.sp,
    val compactActionFontScaleCap: Float = 1.12f,
    val marketGridColumns: Int = 2,
    val friendsGridColumns: Int = 1,
    val safeBottomVersionClearance: Dp = 18.dp,
) {
    companion object {
        fun from(
            screenWidthDp: Int,
            screenHeightDp: Int,
            densityDpi: Int,
            fontScale: Float,
        ): AppDimens {
            val isCompact = screenWidthDp <= 360 || fontScale >= 1.15f
            val isExpanded = !isCompact && screenWidthDp > 430
            val widthClass = when {
                isCompact -> ScreenWidthClass.COMPACT
                isExpanded -> ScreenWidthClass.EXPANDED
                else -> ScreenWidthClass.MEDIUM
            }
            return when (widthClass) {
                ScreenWidthClass.COMPACT -> AppDimens(
                    widthClass = widthClass,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    systemFontScale = fontScale,
                    isCompact = true,
                    isExpanded = false,
                    screenHorizontalPadding = 12.dp,
                    itemSpacing = 8.dp,
                    cardPadding = 12.dp,
                    sectionSpacing = 10.dp,
                    headlineTitleSize = 20.sp,
                    navBarHorizontalPadding = 8.dp,
                    navBarLabelFontSize = 9.sp,
                    compactActionFontScaleCap = 1.12f,
                    marketGridColumns = 2,
                    friendsGridColumns = 1,
                    safeBottomVersionClearance = 18.dp,
                )

                ScreenWidthClass.MEDIUM -> AppDimens(
                    widthClass = widthClass,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    systemFontScale = fontScale,
                    isCompact = false,
                    isExpanded = false,
                    screenHorizontalPadding = 16.dp,
                    itemSpacing = 10.dp,
                    cardPadding = 14.dp,
                    sectionSpacing = 12.dp,
                    headlineTitleSize = 22.sp,
                    navBarHorizontalPadding = 12.dp,
                    navBarLabelFontSize = 10.sp,
                    compactActionFontScaleCap = 1.12f,
                    marketGridColumns = 2,
                    friendsGridColumns = 1,
                    safeBottomVersionClearance = 18.dp,
                )

                ScreenWidthClass.EXPANDED -> AppDimens(
                    widthClass = widthClass,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    systemFontScale = fontScale,
                    isCompact = false,
                    isExpanded = true,
                    screenHorizontalPadding = 24.dp,
                    itemSpacing = 12.dp,
                    cardPadding = 16.dp,
                    sectionSpacing = 16.dp,
                    headlineTitleSize = 24.sp,
                    navBarHorizontalPadding = 16.dp,
                    navBarLabelFontSize = 10.5.sp,
                    compactActionFontScaleCap = 1.12f,
                    marketGridColumns = 2,
                    friendsGridColumns = 2,
                    safeBottomVersionClearance = 18.dp,
                )
            }
        }
    }
}

val LocalAppDimens = staticCompositionLocalOf { AppDimens() }

@Composable
fun ProvideAppDimens(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val dimens = remember(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.densityDpi,
        configuration.fontScale,
    ) {
        AppDimens.from(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp,
            densityDpi = configuration.densityDpi,
            fontScale = configuration.fontScale,
        )
    }
    CompositionLocalProvider(LocalAppDimens provides dimens) {
        content()
    }
}

/**
 * Giới hạn trần `fontScale` cho thanh điều hướng và các nút bấm nhỏ (mặc định tối đa `1.12f`)
 * để khi người dùng bật cỡ chữ hệ thống quá lớn không làm vỡ hoặc rớt dòng giao diện.
 */
@Composable
fun CompactScaledFontScope(
    maxFontScale: Float = LocalAppDimens.current.compactActionFontScaleCap,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val cappedScale = density.fontScale.coerceAtMost(maxFontScale)
    if (cappedScale == density.fontScale) {
        content()
    } else {
        CompositionLocalProvider(
            LocalDensity provides Density(density = density.density, fontScale = cappedScale),
            content = content,
        )
    }
}
