package com.soullink.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoControllerHelpersTest {

    @Test
    fun calculatesScrubProgressSeekTargetsAndMmSsLabelsCorrectly() {
        assertEquals(0f, calculateScrubProgress(5_000L, 0L), 0.0001f)
        assertEquals(0f, calculateScrubProgress(-100L, 10_000L), 0.0001f)
        assertEquals(0.5f, calculateScrubProgress(30_000L, 60_000L), 0.0001f)
        assertEquals(1f, calculateScrubProgress(90_000L, 60_000L), 0.0001f)

        assertEquals(0L, calculateSeekTargetMs(0.5f, 0L))
        assertEquals(15_000L, calculateSeekTargetMs(0.25f, 60_000L))
        assertEquals(60_000L, calculateSeekTargetMs(1.4f, 60_000L))

        assertEquals("00:00 / 00:00", formatProgressFractionText(-500L, 0L))
        assertEquals("01:05 / 03:20", formatProgressFractionText(65_000L, 200_000L))
        assertEquals(250L, VIDEO_PROGRESS_POLL_INTERVAL_MS)
        assertEquals(3000L, VIDEO_CONTROLS_AUTO_HIDE_MS)
    }
}
