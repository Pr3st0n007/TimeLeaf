package com.timeleaf.util

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Minimal RRULE (RFC 5545) builder/parser covering the presets exposed by
 * the TimeLeaf event editor: daily / weekly (with byday) / monthly / yearly,
 * plus interval and a terminating clause (count or until).
 *
 * The supported subset is intentionally narrow — anything more elaborate
 * round-trips as an opaque string via [parseOrNull].
 */
data class RecurrenceRule(
    val frequency: Frequency,
    val interval: Int = 1,
    val byDay: List<Weekday> = emptyList(),
    val byMonthDay: Int? = null,
    val count: Int? = null,
    val until: Instant? = null,
) {
    enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

    enum class Weekday(val token: String) {
        MO("MO"), TU("TU"), WE("WE"), TH("TH"), FR("FR"), SA("SA"), SU("SU");

        companion object {
            fun fromToken(token: String): Weekday? =
                entries.firstOrNull { it.token == token.uppercase() }
        }
    }

    init {
        require(interval >= 1) { "interval must be >= 1" }
        require(count == null || until == null) {
            "RRULE may not contain both COUNT and UNTIL"
        }
        if (count != null) require(count >= 1) { "COUNT must be >= 1" }
        if (byMonthDay != null) require(byMonthDay in 1..31) {
            "BYMONTHDAY must be between 1 and 31"
        }
    }

    /** Returns the canonical RFC 5545 representation, e.g. `FREQ=WEEKLY;BYDAY=MO,WE;COUNT=8`. */
    fun toRRuleString(): String {
        val parts = mutableListOf("FREQ=${frequency.name}")
        if (interval != 1) parts += "INTERVAL=$interval"
        if (byDay.isNotEmpty()) parts += "BYDAY=" + byDay.joinToString(",") { it.token }
        byMonthDay?.let { parts += "BYMONTHDAY=$it" }
        count?.let { parts += "COUNT=$it" }
        until?.let { parts += "UNTIL=" + UTC_BASIC.format(it.atOffset(ZoneOffset.UTC)) }
        return parts.joinToString(";")
    }

    companion object {
        // RFC 5545 UTC basic form: 20260514T100000Z
        private val UTC_BASIC: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

        /**
         * Parses an RRULE string into a [RecurrenceRule].
         * Returns `null` when the input uses unsupported parts so callers can
         * fall back to treating the rule as opaque.
         */
        fun parseOrNull(rule: String?): RecurrenceRule? {
            if (rule.isNullOrBlank()) return null
            val parts = rule.removePrefix("RRULE:").split(";")
                .mapNotNull { kv ->
                    val idx = kv.indexOf('=')
                    if (idx <= 0) null else kv.substring(0, idx).uppercase() to kv.substring(idx + 1)
                }.toMap()

            val freq = when (parts["FREQ"]?.uppercase()) {
                "DAILY" -> Frequency.DAILY
                "WEEKLY" -> Frequency.WEEKLY
                "MONTHLY" -> Frequency.MONTHLY
                "YEARLY" -> Frequency.YEARLY
                else -> return null
            }
            val interval = parts["INTERVAL"]?.toIntOrNull() ?: 1
            val byDay = parts["BYDAY"]?.split(",")
                ?.mapNotNull { Weekday.fromToken(it.trim()) }
                ?: emptyList()
            val byMonthDay = parts["BYMONTHDAY"]?.toIntOrNull()
            val count = parts["COUNT"]?.toIntOrNull()
            val until = parts["UNTIL"]?.let { runCatching {
                UTC_BASIC.parse(it).let { ta -> Instant.from(java.time.ZonedDateTime.of(
                    ta.get(java.time.temporal.ChronoField.YEAR),
                    ta.get(java.time.temporal.ChronoField.MONTH_OF_YEAR),
                    ta.get(java.time.temporal.ChronoField.DAY_OF_MONTH),
                    ta.get(java.time.temporal.ChronoField.HOUR_OF_DAY),
                    ta.get(java.time.temporal.ChronoField.MINUTE_OF_HOUR),
                    ta.get(java.time.temporal.ChronoField.SECOND_OF_MINUTE),
                    0,
                    ZoneOffset.UTC,
                )) }
            }.getOrNull() }

            // COUNT and UNTIL are mutually exclusive in RFC 5545.
            if (count != null && until != null) return null
            // BYMONTHDAY is only meaningful for monthly/yearly recurrences.
            if (byMonthDay != null && freq != Frequency.MONTHLY && freq != Frequency.YEARLY) return null

            return RecurrenceRule(
                frequency = freq,
                interval = interval.coerceAtLeast(1),
                byDay = byDay,
                byMonthDay = byMonthDay,
                count = count,
                until = until,
            )
        }
    }
}
