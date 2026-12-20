package com.soullink.android.ui.theme

import androidx.compose.ui.graphics.Color

// =========================================================================
// Meyin iOS Layered OLED Surface System (Dark OLED / Clean Light)
// =========================================================================

// Surface 0..2 (Dark OLED Hierarchy)
val OledBg = Color(0xFF000000)
val IosCardBg = Color(0xFF1C1C1E)
val IosSheetBg = Color(0xFF2C2C2E)
val IosDividerColor = Color(0xFF38383A)
val IosLabelSecondary = Color(0xFF8E8E93)
val IosSegmentActive = Color(0xFF3A3A3C)
val IosSwitchOff = Color(0xFF39393D)

// iOS System Accent Colors
val IosBlue = Color(0xFF0A84FF)
val IosGreen = Color(0xFF34C759)
val IosRed = Color(0xFFFF453A)

// Border token (prevents unresolved oledBorder references across UI files)
val oledBorder = Color(0xFF2C2C2E)

// Glass Overlay Tokens
val IosGlassDarkFill = Color(0xFF1C1C1E).copy(alpha = 0.78f)
val IosGlassDarkBorder = Color.White.copy(alpha = 0.12f)
val IosGlassLightFill = Color(0xFFFFFFFF).copy(alpha = 0.84f)
val IosGlassLightBorder = Color.Black.copy(alpha = 0.08f)

// Centralized Meyin theme palette object (legacy identifier kept for compatibility)
object SoulLinkColors {
    val OledBg: Color = com.soullink.android.ui.theme.OledBg
    val IosCardBg: Color = com.soullink.android.ui.theme.IosCardBg
    val IosSheetBg: Color = com.soullink.android.ui.theme.IosSheetBg
    val IosDivider: Color = IosDividerColor
    val IosLabelSecondary: Color = com.soullink.android.ui.theme.IosLabelSecondary
    val IosSegmentActive: Color = com.soullink.android.ui.theme.IosSegmentActive
    val IosSwitchOff: Color = com.soullink.android.ui.theme.IosSwitchOff
    val IosBlue: Color = com.soullink.android.ui.theme.IosBlue
    val IosGreen: Color = com.soullink.android.ui.theme.IosGreen
    val IosRed: Color = com.soullink.android.ui.theme.IosRed
    val oledBorder: Color = com.soullink.android.ui.theme.oledBorder
    val oledBorderLight: Color = Color(0xFFE5E5EA)

    val LightCardBg: Color = Color(0xFFFFFFFF)
    val LightSheetBg: Color = Color(0xFFF2F2F7)
    val LightDivider: Color = Color(0xFFE5E5EA)
    val LightSegmentTrack: Color = Color(0xFFE5E5EA)
    val LightSwitchOff: Color = Color(0xFFE9E9EA)
}

// Dark Mode (OLED Pure Black — Default)
val IosDarkBackground = OledBg
val IosDarkSurface = IosCardBg
val IosDarkSurfaceSecondary = IosSheetBg
val IosDarkTextPrimary = Color(0xFFFFFFFF)
val IosDarkDivider = IosDividerColor

// Secondary / Metadata Text (iOS secondary label gray on OLED black)
val IosTextSecondary = IosLabelSecondary

// Light Mode (High-Contrast Clean iOS White)
val IosLightBackground = Color(0xFFF2F2F7)
val IosLightSurface = Color(0xFFFFFFFF)
val IosLightSurfaceSecondary = Color(0xFFE5E5EA)
val IosLightTextPrimary = Color(0xFF111827)
val IosLightTextSecondary = Color(0xFF6B7280)
val IosLightDivider = Color(0xFFE5E5EA)
