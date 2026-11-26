package com.soullink.android.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Standardized haptic vocabulary for SoulLink Android using Compose LocalHapticFeedback.
 * Keeps tactile sensations uniform across PIN unlock, mood changes, swipe-to-reply, and hearts.
 */
@Stable
class SoulLinkHaptics(
    private val feedback: HapticFeedback,
) {
    /** Crisp key click when tapping a PIN keypad digit. */
    fun onPinDigitTap() {
        feedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
    }

    /** Positive confirmation pulse when PIN unlock or action succeeds. */
    fun onPinUnlockSuccess() {
        feedback.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    /** Sharp rejection feedback when PIN validation fails. */
    fun onPinUnlockError() {
        feedback.performHapticFeedback(HapticFeedbackType.Reject)
    }

    /** Smooth toggle pulse when changing personal mood status. */
    fun onMoodChanged() {
        feedback.performHapticFeedback(HapticFeedbackType.ToggleOn)
    }

    /** Tactile detent when a message swipe crosses the reply trigger threshold. */
    fun onSwipeReplyThresholdReached() {
        feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    /** Subtle release pulse when swipe-to-reply snaps back and activates reply state. */
    fun onSwipeReplyCommitted() {
        feedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
    }

    /** Affectionate confirmation feedback for hearting or un-hearting a message/post. */
    fun onHeartReaction(liked: Boolean) {
        feedback.performHapticFeedback(
            if (liked) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff
        )
    }

    /** Segment detent when selecting couple theme accents or bottom tabs. */
    fun onSegmentTick() {
        feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** Long-press context action feedback. */
    fun onLongPress() {
        feedback.performHapticFeedback(HapticFeedbackType.LongPress)
    }
}

val LocalSoulLinkHaptics = staticCompositionLocalOf<SoulLinkHaptics> {
    error("SoulLinkHaptics must be provided inside SoulLinkTheme / CompositionLocalProvider")
}

@Composable
fun rememberSoulLinkHaptics(): SoulLinkHaptics {
    val hapticFeedback = LocalHapticFeedback.current
    return remember(hapticFeedback) { SoulLinkHaptics(hapticFeedback) }
}
