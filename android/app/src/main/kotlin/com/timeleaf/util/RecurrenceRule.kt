package com.timeleaf.util

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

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
    val bySetPos: Int? = null,
    val byMonth: Int? = null,
    val count: Int? = null,
    val until: Instant? = null,
) {
    enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

    enum class Weekday(val token: String, val javaDay: java.time.DayOfWeek) {
        MO("MO", java.time.DayOfWeek.MONDAY),
        TU("TU", java.time.DayOfWeek.TUESDAY),
        WE("WE", java.time.DayOfWeek.WEDNESDAY),
        TH("TH", java.time.DayOfWeek.THURSDAY),
        FR("FR", java.time.DayOfWeek.FRIDAY),
        SA("SA", java.time.DayOfWeek.SATURDAY),
        SU("SU", java.time.DayOfWeek.SUNDAY);

        companion object {
            fun fromToken(token: String): Weekday? =
                entries.firstOrNull { it.token == token.uppercase() }
            
            fun fromJava(day: java.time.DayOfWeek): Weekday =
                entries.first { it.javaDay == day }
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
        if (bySetPos != null) require(bySetPos in -5..5 && bySetPos != 0) {
            "BYSETPOS must be between -5..-1 or 1..5"
        }
        if (byMonth != null) require(byMonth in 1..12) {
            "BYMONTH must be between 1 and 12"
        }
    }

    /**
     * Expands the rule into a list of start times between [rangeStart] and [rangeEnd].
     * [baseStart] is the start time of the first occurrence in the series.
     */
    fun expand(
        baseStart: Instant,
        rangeStart: Instant,
        rangeEnd: Instant,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<Instant> {
        val occurrences = mutableListOf<Instant>()
        var current = baseStart.atZone(zoneId)
        val untilLimit = until?.atZone(zoneId)
        var countRemaining = count ?: Int.MAX_VALUE

        // The first occurrence is always baseStart, regardless of BYDAY etc.
        // according to many implementations, but RFC 5545 says baseStart MUST 
        // match the rule. We'll assume it matches and check if it's in range.
        
        fun addIfInRange(time: ZonedDateTime): Boolean {
            val instant = time.toInstant()
            if (untilLimit != null && instant.isAfter(untilLimit.toInstant())) return false
            if (!instant.isBefore(rangeStart) && !instant.isAfter(rangeEnd)) {
                occurrences.add(instant)
            }
            countRemaining--
            return countRemaining > 0
        }

        // Fast-forward to the start of the range if possible to avoid huge loops
        // (especially for DAILY with long spans), but be careful with COUNT.
        // For simplicity and correctness with COUNT, we iterate from baseStart.
        
        var iter = current

        // Performance: for open-ended recurrences (no COUNT), jump close to the visible
        // query range instead of iterating from the original series start over years.
        if (count == null && iter.toInstant().isBefore(rangeStart)) {
            val rangeStartZdt = rangeStart.atZone(zoneId)
            iter = fastForwardToRangeStart(iter, rangeStartZdt)
        }

        while (countRemaining > 0) {
            val instant = iter.toInstant()
            if (untilLimit != null && instant.isAfter(untilLimit.toInstant())) break
            
            if (frequency == Frequency.WEEKLY && byDay.isNotEmpty()) {
                // Handle multiple days per week
                val weekStart = iter.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                val weekDays = byDay.map { it.javaDay }.sorted()
                for (day in weekDays) {
                    val occurrence = weekStart.with(TemporalAdjusters.nextOrSame(day))
                    if (occurrence.toInstant().isBefore(baseStart)) continue
                    if (untilLimit != null && occurrence.toInstant().isAfter(untilLimit.toInstant())) break
                    if (!addIfInRange(occurrence)) break
                }
                iter = iter.plusWeeks(interval.toLong())
            } else if (frequency == Frequency.MONTHLY && bySetPos != null && byDay.isNotEmpty()) {
                val candidate = nthWeekdayInMonth(
                    year = iter.year,
                    month = iter.monthValue,
                    weekday = byDay.first().javaDay,
                    setPos = bySetPos,
                    template = iter,
                )
                if (!addIfInRange(candidate)) break
                iter = iter.plusMonths(interval.toLong())
            } else if (frequency == Frequency.YEARLY && bySetPos != null && byDay.isNotEmpty() && byMonth != null) {
                val candidate = nthWeekdayInMonth(
                    year = iter.year,
                    month = byMonth,
                    weekday = byDay.first().javaDay,
                    setPos = bySetPos,
                    template = iter,
                )
                if (!addIfInRange(candidate)) break
                iter = iter.plusYears(interval.toLong())
            } else {
                if (!addIfInRange(iter)) break
                
                iter = when (frequency) {
                    Frequency.DAILY -> iter.plusDays(interval.toLong())
                    Frequency.WEEKLY -> iter.plusWeeks(interval.toLong())
                    Frequency.MONTHLY -> iter.plusMonths(interval.toLong())
                    Frequency.YEARLY -> iter.plusYears(interval.toLong())
                }
            }
            
            // Safety break if we're past the range and not counting
            if (count == null && iter.toInstant().isAfter(rangeEnd)) break
            // Safety break for extreme cases
            if (occurrences.size > 1000) break 
        }

        return occurrences
    }

    private fun fastForwardToRangeStart(iter: ZonedDateTime, rangeStart: ZonedDateTime): ZonedDateTime {
        if (!iter.toInstant().isBefore(rangeStart.toInstant())) return iter

        return when {
            frequency == Frequency.WEEKLY && byDay.isNotEmpty() -> {
                val baseWeekStart = iter.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toLocalDate()
                val targetWeekStart = rangeStart.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toLocalDate()
                val weeksBetween = ChronoUnit.WEEKS.between(baseWeekStart, targetWeekStart).coerceAtLeast(0)
                val intervalsToSkip = weeksBetween / interval
                if (intervalsToSkip > 0) iter.plusWeeks(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.MONTHLY && bySetPos != null && byDay.isNotEmpty() -> {
                val monthsBetween = ChronoUnit.MONTHS.between(YearMonth.from(iter), YearMonth.from(rangeStart)).coerceAtLeast(0)
                val intervalsToSkip = monthsBetween / interval
                if (intervalsToSkip > 0) iter.plusMonths(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.YEARLY && bySetPos != null && byDay.isNotEmpty() && byMonth != null -> {
                val yearsBetween = ChronoUnit.YEARS.between(iter.toLocalDate(), rangeStart.toLocalDate()).coerceAtLeast(0)
                val intervalsToSkip = yearsBetween / interval
                if (intervalsToSkip > 0) iter.plusYears(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.DAILY -> {
                val daysBetween = ChronoUnit.DAYS.between(iter.toLocalDate(), rangeStart.toLocalDate()).coerceAtLeast(0)
                val intervalsToSkip = daysBetween / interval
                if (intervalsToSkip > 0) iter.plusDays(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.WEEKLY -> {
                val weeksBetween = ChronoUnit.WEEKS.between(iter.toLocalDate(), rangeStart.toLocalDate()).coerceAtLeast(0)
                val intervalsToSkip = weeksBetween / interval
                if (intervalsToSkip > 0) iter.plusWeeks(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.MONTHLY -> {
                val monthsBetween = ChronoUnit.MONTHS.between(YearMonth.from(iter), YearMonth.from(rangeStart)).coerceAtLeast(0)
                val intervalsToSkip = monthsBetween / interval
                if (intervalsToSkip > 0) iter.plusMonths(intervalsToSkip * interval.toLong()) else iter
            }

            frequency == Frequency.YEARLY -> {
                val yearsBetween = ChronoUnit.YEARS.between(iter.toLocalDate(), rangeStart.toLocalDate()).coerceAtLeast(0)
                val intervalsToSkip = yearsBetween / interval
                if (intervalsToSkip > 0) iter.plusYears(intervalsToSkip * interval.toLong()) else iter
            }

            else -> iter
        }
    }

    /** Returns the canonical RFC 5545 representation, e.g. `FREQ=WEEKLY;BYDAY=MO,WE;COUNT=8`. */
    fun toRRuleString(): String {
        val parts = mutableListOf("FREQ=${frequency.name}")
        if (interval != 1) parts += "INTERVAL=$interval"
        if (byDay.isNotEmpty()) parts += "BYDAY=" + byDay.joinToString(",") { it.token }
        byMonthDay?.let { parts += "BYMONTHDAY=$it" }
        bySetPos?.let { parts += "BYSETPOS=$it" }
        byMonth?.let { parts += "BYMONTH=$it" }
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
            val ruleLine = rule.lineSequence().firstOrNull { it.startsWith("RRULE:") } ?: rule
            val parts = ruleLine.removePrefix("RRULE:").split(";")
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
            val bySetPos = parts["BYSETPOS"]?.toIntOrNull()
            val byMonth = parts["BYMONTH"]?.toIntOrNull()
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
            // BYSETPOS is only supported for monthly/yearly with BYDAY.
            if (bySetPos != null && (freq != Frequency.MONTHLY && freq != Frequency.YEARLY)) return null
            if (bySetPos != null && byDay.isEmpty()) return null
            if (byMonth != null && freq != Frequency.YEARLY) return null

            return RecurrenceRule(
                frequency = freq,
                interval = interval.coerceAtLeast(1),
                byDay = byDay,
                byMonthDay = byMonthDay,
                bySetPos = bySetPos,
                byMonth = byMonth,
                count = count,
                until = until,
            )
        }
    }
}

private fun nthWeekdayInMonth(
    year: Int,
    month: Int,
    weekday: java.time.DayOfWeek,
    setPos: Int,
    template: ZonedDateTime,
): ZonedDateTime {
    val firstOfMonth = ZonedDateTime.of(
        year,
        month,
        1,
        template.hour,
        template.minute,
        template.second,
        template.nano,
        template.zone,
    )

    val candidateDate = if (setPos > 0) {
        firstOfMonth.with(TemporalAdjusters.dayOfWeekInMonth(setPos, weekday)).toLocalDate()
    } else {
        val monthEnd = firstOfMonth.with(TemporalAdjusters.lastDayOfMonth()).toLocalDate()
        generateSequence(monthEnd) { prev -> prev.minusDays(1) }
            .filter { it.dayOfWeek == weekday }
            .drop((-setPos) - 1)
            .first()
    }

    return ZonedDateTime.of(
        candidateDate,
        template.toLocalTime(),
        template.zone,
    )
}
