package com.timeleaf.ui.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import com.timeleaf.domain.model.Event
import java.time.temporal.ChronoUnit

internal data class CalendarEventSpan<Value>(
    val item: Value,
    val startDay: Int,
    val endDayExclusive: Int,
    val lane: Int,
    val continuesBefore: Boolean,
    val continuesAfter: Boolean,
)

internal fun lastOccupiedDate(start: Instant, end: Instant, zone: ZoneId): LocalDate =
    (if (end.isAfter(start)) end.minusNanos(1) else start).atZone(zone).toLocalDate()

internal fun eventSpansDays(start: Instant, end: Instant, zone: ZoneId): Boolean =
    lastOccupiedDate(start, end, zone).isAfter(start.atZone(zone).toLocalDate())

internal fun Event.calendarZone(zone: ZoneId): ZoneId = if (allDay) ZoneOffset.UTC else zone

internal fun Event.occursOn(day: LocalDate, zone: ZoneId): Boolean {
    val eventZone = calendarZone(zone)
    return endAt.isAfter(day.atStartOfDay(eventZone).toInstant()) &&
        startAt.isBefore(day.plusDays(1).atStartOfDay(eventZone).toInstant())
}

internal fun <Value> layoutCalendarSpans(
    items: List<Value>,
    firstDate: LocalDate,
    dayCount: Int,
    zone: ZoneId,
    startOf: (Value) -> Instant,
    endOf: (Value) -> Instant,
    pinned: (Value) -> Boolean = { false },
    allDay: (Value) -> Boolean = { false },
    tieBreaker: Comparator<Value> = Comparator { _, _ -> 0 },
): List<CalendarEventSpan<Value>> {
    val laneRanges = mutableListOf<MutableList<Pair<Int, Int>>>()
    return items.sortedWith(
        compareByDescending<Value> { eventSpansDays(startOf(it), endOf(it), if (allDay(it)) ZoneOffset.UTC else zone) }
            .thenByDescending { pinned(it) }
            .thenBy { startOf(it) }
            .thenByDescending { endOf(it) }
            .then(tieBreaker),
    ).mapNotNull { item ->
        val eventZone = if (allDay(item)) ZoneOffset.UTC else zone
        val start = ChronoUnit.DAYS.between(firstDate, startOf(item).atZone(eventZone).toLocalDate()).toInt()
        val end = ChronoUnit.DAYS.between(firstDate, lastOccupiedDate(startOf(item), endOf(item), eventZone)).toInt() + 1
        if (start >= dayCount || end <= 0) return@mapNotNull null
        val clippedStart = start.coerceAtLeast(0)
        val clippedEnd = end.coerceAtMost(dayCount)
        val lane = laneRanges.indexOfFirst { ranges ->
            ranges.none { (occupiedStart, occupiedEnd) -> clippedStart < occupiedEnd && clippedEnd > occupiedStart }
        }.let { available ->
            if (available < 0) {
                laneRanges.add(mutableListOf(clippedStart to clippedEnd))
                laneRanges.lastIndex
            } else {
                laneRanges[available].add(clippedStart to clippedEnd)
                available
            }
        }
        CalendarEventSpan(item, clippedStart, clippedEnd, lane, start < 0, end > dayCount)
    }
}