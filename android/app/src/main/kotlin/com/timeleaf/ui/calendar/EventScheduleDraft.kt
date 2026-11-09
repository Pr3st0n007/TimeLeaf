package com.timeleaf.ui.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

internal data class EventScheduleDraft(
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime,
    val allDay: Boolean,
    val startInstant: Instant,
    val endInstant: Instant,
) {
    val isValid: Boolean
        get() = if (allDay) !endDate.isBefore(startDate) else endInstant.isAfter(startInstant)

    fun selectStartDate(date: LocalDate, zone: ZoneId): EventScheduleDraft =
        if (allDay) {
            val inclusiveDayOffset = ChronoUnit.DAYS.between(startDate, endDate)
            copy(
                startDate = date,
                endDate = date.plusDays(inclusiveDayOffset),
                startInstant = date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                endInstant = date.plusDays(inclusiveDayOffset + 1).atStartOfDay(ZoneOffset.UTC).toInstant(),
            )
        } else {
            moveTimedStart(date, startTime, zone)
        }

    fun selectStartTime(time: LocalTime, zone: ZoneId): EventScheduleDraft =
        moveTimedStart(startDate, time, zone)

    fun selectEndDate(date: LocalDate, zone: ZoneId): EventScheduleDraft? {
        if (allDay) {
            if (date.isBefore(startDate)) return null
            return copy(
                endDate = date,
                endInstant = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
            )
        }
        return selectTimedEnd(date, endTime, zone)
    }

    fun selectEndTime(time: LocalTime, zone: ZoneId): EventScheduleDraft? =
        if (allDay) this else selectTimedEnd(endDate, time, zone)

    fun selectAllDay(enabled: Boolean, zone: ZoneId): EventScheduleDraft? {
        if (enabled == allDay) return this
        if (enabled) {
            if (endDate.isBefore(startDate)) return null
            return copy(
                allDay = true,
                startInstant = startDate.atStartOfDay(ZoneOffset.UTC).toInstant(),
                endInstant = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
            )
        }

        val start = LocalDateTime.of(startDate, startTime).atZone(zone).toInstant()
        val requestedEnd = LocalDateTime.of(endDate, endTime).atZone(zone).toInstant()
        val end = if (requestedEnd.isAfter(start)) requestedEnd else start.plus(Duration.ofHours(1))
        return copy(
            allDay = false,
            startDate = start.atZone(zone).toLocalDate(),
            startTime = start.atZone(zone).toLocalTime(),
            endDate = end.atZone(zone).toLocalDate(),
            endTime = end.atZone(zone).toLocalTime(),
            startInstant = start,
            endInstant = end,
        )
    }

    private fun moveTimedStart(date: LocalDate, time: LocalTime, zone: ZoneId): EventScheduleDraft {
        val duration = Duration.between(startInstant, endInstant)
        val start = LocalDateTime.of(date, time).atZone(zone).toInstant()
        val end = start.plus(duration)
        return copy(
            startDate = start.atZone(zone).toLocalDate(),
            startTime = start.atZone(zone).toLocalTime(),
            endDate = end.atZone(zone).toLocalDate(),
            endTime = end.atZone(zone).toLocalTime(),
            startInstant = start,
            endInstant = end,
        )
    }

    private fun selectTimedEnd(date: LocalDate, time: LocalTime, zone: ZoneId): EventScheduleDraft? {
        val localEnd = LocalDateTime.of(date, time)
        val end = zone.rules.getValidOffsets(localEnd)
            .asSequence()
            .map { localEnd.atOffset(it).toInstant() }
            .filter { it.isAfter(startInstant) }
            .minOrNull()
            ?: localEnd.atZone(zone).toInstant()
        if (!end.isAfter(startInstant)) return null
        return copy(
            endDate = end.atZone(zone).toLocalDate(),
            endTime = end.atZone(zone).toLocalTime(),
            endInstant = end,
        )
    }

    companion object {
        fun newTimed(
            startDate: LocalDate,
            startTime: LocalTime,
            endDate: LocalDate,
            endTime: LocalTime,
            zone: ZoneId,
        ): EventScheduleDraft {
            val start = LocalDateTime.of(startDate, startTime).atZone(zone).toInstant()
            val requestedEnd = LocalDateTime.of(endDate, endTime).atZone(zone).toInstant()
            val end = if (requestedEnd.isAfter(start)) requestedEnd else start.plus(Duration.ofHours(1))
            return timed(
                startDate = start.atZone(zone).toLocalDate(),
                startTime = start.atZone(zone).toLocalTime(),
                endDate = end.atZone(zone).toLocalDate(),
                endTime = end.atZone(zone).toLocalTime(),
                startInstant = start,
                endInstant = end,
            )
        }

        fun allDay(startDate: LocalDate, endDate: LocalDate): EventScheduleDraft = EventScheduleDraft(
            startDate = startDate,
            startTime = LocalTime.MIDNIGHT,
            endDate = endDate,
            endTime = LocalTime.MIDNIGHT,
            allDay = true,
            startInstant = startDate.atStartOfDay(ZoneOffset.UTC).toInstant(),
            endInstant = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
        )

        fun timed(
            startDate: LocalDate,
            startTime: LocalTime,
            endDate: LocalDate,
            endTime: LocalTime,
            startInstant: Instant,
            endInstant: Instant,
        ): EventScheduleDraft = EventScheduleDraft(
            startDate = startDate,
            startTime = startTime,
            endDate = endDate,
            endTime = endTime,
            allDay = false,
            startInstant = startInstant,
            endInstant = endInstant,
        )
    }
}