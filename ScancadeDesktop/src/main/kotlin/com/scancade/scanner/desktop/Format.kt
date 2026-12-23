package com.scancade.scanner.desktop

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

fun formatSize(bytes: Long): String = when {
    bytes < 1_000 -> if (bytes == 1L) "1 byte" else "$bytes bytes"
    bytes < 1_000_000 -> "%.0f KB".format(Locale.ROOT, bytes / 1_000.0)
    bytes < 1_000_000_000 -> "%.1f MB".format(Locale.ROOT, bytes / 1_000_000.0)
    else -> "%.2f GB".format(Locale.ROOT, bytes / 1_000_000_000.0)
}

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "Today 14:05", "Yesterday 09:12", "18 Dec 14:05", or "18 Dec 2025" for an older year. */
fun formatWhen(at: Instant, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = at.atZone(zone).toLocalDateTime()
    val days = ChronoUnit.DAYS.between(time.toLocalDate(), now.toLocalDate())
    return when {
        days == 0L -> "Today ${clock.format(time)}"
        days == 1L -> "Yesterday ${clock.format(time)}"
        time.year == now.year -> "${dayMonth.format(time)} ${clock.format(time)}"
        else -> dayMonthYear.format(time)
    }
}

fun isSameDay(at: Instant, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    at.atZone(zone).toLocalDate() == now.toLocalDate()

fun plural(count: Int, one: String, many: String = one + "s") = if (count == 1) "1 $one" else "$count $many"
