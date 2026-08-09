package com.timeleaf.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun parseApiLocalDate(value: String?): LocalDate? {
    if (value.isNullOrBlank()) return null
    val dateValue = value.take(10)
    return runCatching { LocalDate.parse(dateValue) }.getOrNull()
}

fun normalizeApiLocalDate(value: String?): String? = parseApiLocalDate(value)?.toString()

/**
 * Returns the next full hour at or after [now] in [zone].
 *
 * If [now] already sits exactly on a full hour boundary (minute/second/nano
 * all zero in the given zone), the next hour is returned — quick-add should
 * always land on a *future* slot so it is never ambiguous to the user.
 */
fun computeNextFullHour(
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): Instant {
    val zoned = now.atZone(zone)
    val truncated = zoned
        .withMinute(0)
        .withSecond(0)
        .withNano(0)
    return truncated.plusHours(1).toInstant()
}
