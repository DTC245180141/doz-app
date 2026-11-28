package com.soullink.android.ui.theme

import androidx.compose.ui.graphics.Color

// =========================================================================
// iOS Minimalist Solid-Surface Color Hierarchy (Zero Blur, OLED Dark)
// =========================================================================

// Dark Mode (OLED)
val IosDarkBackground = Color(0xFF000000)
val IosDarkSurface = Color(0xFF1C1C1E)
val IosDarkSurfaceSecondary = Color(0xFF2C2C2E)
val IosDarkTextPrimary = Color(0xFFFFFFFF)
val IosDarkDivider = Color.White.copy(alpha = 0.08f)

// Light Mode (iOS Grouped)
val IosLightBackground = Color(0xFFF2F2F7)
val IosLightSurface = Color(0xFFFFFFFF)
val IosLightSurfaceSecondary = Color(0xFFE5E5EA)
val IosLightTextPrimary = Color(0xFF000000)
val IosLightDivider = Color.Black.copy(alpha = 0.08f)

// Shared Secondary / Metadata Text (timestamps, view counts, status)
val IosTextSecondary = Color(0xFF8E8E93)
