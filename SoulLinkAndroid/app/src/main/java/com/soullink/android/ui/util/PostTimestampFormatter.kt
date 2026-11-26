package com.soullink.android.ui.util

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.temporal.ChronoUnit

private val POST_TIME_HH_MM_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val POST_DAY_MONTH_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM 'lúc' HH:mm", Locale.ROOT)
private val POST_FULL_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

/**
 * Định dạng mốc thời gian ISO 8601 UTC của bài viết sang múi giờ thiết bị (`ZoneId.systemDefault()`):
 * - Dưới 1 phút: `"Vừa xong"`
 * - Dưới 60 phút: `"X phút trước"`
 * - Dưới 24 giờ: `"X giờ trước"`
 * - Hôm qua: `"Hôm qua lúc HH:mm"`
 * - Trong năm hiện tại: `"dd/MM lúc HH:mm"`
 * - Khác năm: `"dd/MM/yyyy"`
 */
fun formatPostTimestamp(isoString: String): String =
    formatPostTimestamp(
        isoString = isoString,
        now = Instant.now(),
        zoneId = ZoneId.systemDefault(),
    )

internal fun formatPostTimestamp(
    isoString: String,
    now: Instant,
    zoneId: ZoneId,
): String {
    val postInstant = parseIsoInstant(isoString) ?: return ""
    val diffSeconds = ChronoUnit.SECONDS.between(postInstant, now)
    if (diffSeconds in -300L..59L) {
        return "Vừa xong"
    }

    if (diffSeconds >= 60L) {
        val diffMinutes = diffSeconds / 60L
        if (diffMinutes < 60L) {
            return "$diffMinutes phút trước"
        }

        val diffHours = diffMinutes / 60L
        if (diffHours < 24L) {
            return "$diffHours giờ trước"
        }
    }

    val postZoned = postInstant.atZone(zoneId)
    val nowZoned = now.atZone(zoneId)
    val yesterday = nowZoned.toLocalDate().minusDays(1)

    return when {
        postZoned.toLocalDate() == yesterday ->
            "Hôm qua lúc ${postZoned.format(POST_TIME_HH_MM_FORMATTER)}"
        postZoned.year == nowZoned.year ->
            postZoned.format(POST_DAY_MONTH_TIME_FORMATTER)
        else ->
            postZoned.format(POST_FULL_DATE_FORMATTER)
    }
}

internal fun parseIsoInstant(isoString: String): Instant? {
    val trimmed = isoString.trim()
    if (trimmed.isEmpty()) return null

    val normalized = if (trimmed.length > 10 && trimmed[10] == ' ') {
        trimmed.substring(0, 10) + "T" + trimmed.substring(11)
    } else {
        trimmed
    }

    return runCatching { OffsetDateTime.parse(normalized).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(normalized) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC) }.getOrNull()
}
