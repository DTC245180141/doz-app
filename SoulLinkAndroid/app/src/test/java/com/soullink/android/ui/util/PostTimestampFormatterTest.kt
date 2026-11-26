package com.soullink.android.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class PostTimestampFormatterTest {

    private val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val nyZone: ZoneId = ZoneId.of("America/New_York")

    @Test
    fun underOneMinute_returnsVuaXong() {
        val now = Instant.parse("2026-11-23T07:56:30Z")
        assertEquals("Vừa xong", formatPostTimestamp("2026-11-23T07:56:00Z", now, vnZone))
        assertEquals("Vừa xong", formatPostTimestamp("2026-11-23T07:56:30.123456Z", now, vnZone))
        // Minor server clock skew ahead by 3 seconds
        assertEquals("Vừa xong", formatPostTimestamp("2026-11-23T07:56:33Z", now, vnZone))
    }

    @Test
    fun underSixtyMinutes_returnsMinutesAgo() {
        val now = Instant.parse("2026-11-23T08:30:00Z")
        assertEquals("1 phút trước", formatPostTimestamp("2026-11-23T08:29:00Z", now, vnZone))
        assertEquals("45 phút trước", formatPostTimestamp("2026-11-23T07:45:00Z", now, vnZone))
        assertEquals("59 phút trước", formatPostTimestamp("2026-11-23T07:31:00Z", now, vnZone))
    }

    @Test
    fun underTwentyFourHours_returnsHoursAgo() {
        val now = Instant.parse("2026-11-23T08:30:00Z")
        assertEquals("1 giờ trước", formatPostTimestamp("2026-11-23T07:30:00Z", now, vnZone))
        assertEquals("23 giờ trước", formatPostTimestamp("2026-11-22T09:30:00Z", now, vnZone))
    }

    @Test
    fun yesterday_returnsHomQuaLucHhMmInDeviceTimezone() {
        // 2026-11-23 19:00:00+07:00 = 2026-11-23T12:00:00Z
        val now = Instant.parse("2026-11-23T12:00:00Z")
        // Post: 2026-11-22T10:15:00Z -> 17:15 in Asia/Ho_Chi_Minh (25h 45m ago, yesterday)
        assertEquals(
            "Hôm qua lúc 17:15",
            formatPostTimestamp("2026-11-22T10:15:00Z", now, vnZone),
        )
        // Cross-midnight UTC -> VN (+07:00):
        // 2026-11-22T17:30:00Z = 2026-11-23 00:30+07:00 (today in VN, ~18.5h ago -> 18 giờ trước)
        assertEquals(
            "18 giờ trước",
            formatPostTimestamp("2026-11-22T17:30:00Z", now, vnZone),
        )
        // 2026-11-22T16:30:00Z = 2026-11-22 23:30+07:00 (yesterday in VN, 19.5h ago -> still <24h -> 19 giờ trước)
        // Whereas at 2026-11-23 23:45+07:00 (16:45Z), 2026-11-22T16:30:00Z is 24h15m ago & yesterday in VN -> Hôm qua lúc 23:30
        val lateNow = Instant.parse("2026-11-23T16:45:00Z")
        assertEquals(
            "Hôm qua lúc 23:30",
            formatPostTimestamp("2026-11-22T16:30:00Z", lateNow, vnZone),
        )
        // Same instant in America/New_York (UTC-5):
        // lateNow = 2026-11-23 11:45-05:00; post = 2026-11-22 11:30-05:00 -> Hôm qua lúc 11:30
        assertEquals(
            "Hôm qua lúc 11:30",
            formatPostTimestamp("2026-11-22T16:30:00Z", lateNow, nyZone),
        )
    }

    @Test
    fun sameYearOlderThanYesterday_returnsDdMmLucHhMm() {
        val now = Instant.parse("2026-11-23T08:00:00Z")
        // 2026-11-20T03:05:00Z = 2026-11-20 10:05+07:00
        assertEquals(
            "20/11 lúc 10:05",
            formatPostTimestamp("2026-11-20T03:05:00Z", now, vnZone),
        )
    }

    @Test
    fun differentYear_returnsDdMmYyyy() {
        val now = Instant.parse("2026-11-23T08:00:00Z")
        assertEquals(
            "31/12/2025",
            formatPostTimestamp("2025-12-31T15:40:00Z", now, vnZone),
        )
        // Cross-year boundary in VN timezone: 2025-12-31T18:00:00Z is 2026-01-01 01:00+07:00 (same year 2026!)
        assertEquals(
            "01/01 lúc 01:00",
            formatPostTimestamp("2025-12-31T18:00:00Z", now, vnZone),
        )
    }

    @Test
    fun handlesOffsetStringsAndInvalidInputsSafely() {
        val now = Instant.parse("2026-11-23T08:00:00Z")
        assertEquals(
            "20/11 lúc 10:05",
            formatPostTimestamp("2026-11-20T10:05:00+07:00", now, vnZone),
        )
        assertEquals("", formatPostTimestamp("", now, vnZone))
        assertEquals("", formatPostTimestamp("   ", now, vnZone))
        assertEquals("", formatPostTimestamp("not-a-timestamp", now, vnZone))
    }
}
