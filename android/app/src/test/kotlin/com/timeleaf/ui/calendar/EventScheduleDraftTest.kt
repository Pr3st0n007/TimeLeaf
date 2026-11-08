package com.timeleaf.ui.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventScheduleDraftTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 11, 15)

    @Test
    fun `moving start preserves elapsed duration and a manually selected end resets it`() {
        var schedule = EventScheduleDraft.newTimed(
            day, LocalTime.NOON, day, LocalTime.of(13, 0), zone,
        )

        schedule = schedule.selectStartTime(LocalTime.of(16, 30), zone)
        assertEquals(LocalTime.of(17, 30), schedule.endTime)
        assertEquals(Duration.ofHours(1), elapsed(schedule))

        schedule = schedule.selectEndTime(LocalTime.of(18, 30), zone)!!
        schedule = schedule.selectStartTime(LocalTime.of(17, 0), zone)
        assertEquals(LocalTime.of(19, 0), schedule.endTime)
        assertEquals(Duration.ofHours(2), elapsed(schedule))
    }

    @Test
    fun `moving start in either direction and across dates preserves duration`() {
        val schedule = EventScheduleDraft.newTimed(
            day, LocalTime.of(23, 30), day.plusDays(1), LocalTime.of(1, 0), zone,
        )

        val later = schedule.selectStartTime(LocalTime.of(23, 45), zone)
        assertEquals(day.plusDays(1), later.endDate)
        assertEquals(LocalTime.of(1, 15), later.endTime)
        assertEquals(elapsed(schedule), elapsed(later))

        val earlier = later.selectStartDate(day.minusDays(1), zone)
        assertEquals(day, earlier.endDate)
        assertEquals(elapsed(schedule), elapsed(earlier))
    }

    @Test
    fun `invalid manual end selections are rejected and a valid one is accepted`() {
        val schedule = EventScheduleDraft.newTimed(
            day, LocalTime.of(16, 30), day, LocalTime.of(17, 30), zone,
        )

        assertNull(schedule.selectEndTime(LocalTime.of(16, 30), zone))
        assertNull(schedule.selectEndTime(LocalTime.of(16, 0), zone))
        assertNull(schedule.selectEndDate(day.minusDays(1), zone))
        assertEquals(LocalTime.of(17, 30), schedule.endTime)
        assertTrue(schedule.selectEndTime(LocalTime.of(18, 0), zone)!!.isValid)
    }

    @Test
    fun `invalid new prefill becomes one hour and crosses midnight`() {
        val overnight = EventScheduleDraft.newTimed(
            day, LocalTime.of(23, 30), day, LocalTime.of(23, 0), zone,
        )
        assertEquals(day.plusDays(1), overnight.endDate)
        assertEquals(LocalTime.of(0, 30), overnight.endTime)

        val valid = EventScheduleDraft.newTimed(
            day, LocalTime.of(23, 30), day.plusDays(1), LocalTime.of(0, 30), zone,
        )
        assertEquals(LocalTime.of(0, 30), valid.endTime)
        assertEquals(Duration.ofHours(1), elapsed(valid))
    }

    @Test
    fun `spring DST gap resolves with existing zone policy and keeps elapsed duration`() {
        val beforeTransition = EventScheduleDraft.newTimed(
            LocalDate.of(2026, 3, 28), LocalTime.of(1, 30),
            LocalDate.of(2026, 3, 28), LocalTime.of(2, 30), zone,
        )

        val moved = beforeTransition.selectStartDate(LocalDate.of(2026, 3, 29), zone)

        assertEquals(LocalTime.of(3, 30), moved.startTime)
        assertEquals(LocalTime.of(4, 30), moved.endTime)
        assertEquals(Duration.ofHours(1), elapsed(moved))
    }

    @Test
    fun `fall DST repeated local time retains the later instant offset`() {
        val start = Instant.parse("2026-10-25T00:30:00Z")
        val end = Instant.parse("2026-10-25T01:30:00Z")
        val schedule = EventScheduleDraft(
            startDate = LocalDate.of(2026, 10, 25),
            startTime = LocalTime.of(2, 30),
            endDate = LocalDate.of(2026, 10, 25),
            endTime = LocalTime.of(2, 30),
            allDay = false,
            startInstant = start,
            endInstant = end,
        )

        assertTrue(schedule.isValid)
        assertEquals(Duration.ofMinutes(60), elapsed(schedule))
        val selected = schedule.copy(
            endInstant = start,
            endTime = LocalTime.of(2, 30),
        ).selectEndTime(LocalTime.of(2, 30), zone)
        assertEquals(end, selected?.endInstant)
        assertEquals(Duration.ofMinutes(60), elapsed(selected!!))
        val moved = schedule.selectStartDate(LocalDate.of(2026, 10, 26), zone)
        assertEquals(LocalTime.of(2, 30), moved.startTime)
        assertEquals(LocalTime.of(3, 30), moved.endTime)
        assertEquals(Duration.ofMinutes(60), elapsed(moved))
    }

    @Test
    fun `all day start moves preserve inclusive day count and reject earlier end dates`() {
        val startDate = LocalDate.of(2026, 6, 10)
        val schedule = EventScheduleDraft(
            startDate = startDate,
            startTime = LocalTime.MIDNIGHT,
            endDate = startDate.plusDays(2),
            endTime = LocalTime.MIDNIGHT,
            allDay = true,
            startInstant = startDate.atStartOfDay(ZoneOffset.UTC).toInstant(),
            endInstant = startDate.plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant(),
        )

        assertTrue(schedule.isValid)
        assertNull(schedule.selectEndDate(startDate.minusDays(1), zone))
        assertEquals(startDate, schedule.selectEndDate(startDate, zone)?.endDate)
        val moved = schedule.selectStartDate(startDate.plusDays(5), zone)
        assertEquals(startDate.plusDays(7), moved.endDate)
        assertEquals(
            startDate.plusDays(8).atStartOfDay(ZoneOffset.UTC).toInstant(),
            moved.endInstant,
        )
        assertEquals(startDate.plusDays(5), moved.selectEndDate(startDate.plusDays(5), zone)?.endDate)
    }

    @Test
    fun `switching to timed mode repairs invalid time pair but not all day date selections`() {
        val date = LocalDate.of(2026, 6, 10)
        val invalidAllDay = EventScheduleDraft(
            startDate = date,
            startTime = LocalTime.NOON,
            endDate = date,
            endTime = LocalTime.MIDNIGHT,
            allDay = true,
            startInstant = date.atStartOfDay(ZoneOffset.UTC).toInstant(),
            endInstant = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
        )

        val timed = invalidAllDay.selectAllDay(false, zone)
        assertNotNull(timed)
        assertTrue(timed!!.isValid)
        assertEquals(LocalTime.of(13, 0), timed.endTime)

        val invalidTimed = EventScheduleDraft(
            startDate = date.plusDays(1),
            startTime = LocalTime.NOON,
            endDate = date,
            endTime = LocalTime.of(13, 0),
            allDay = false,
            startInstant = date.plusDays(1).atTime(LocalTime.NOON).atZone(zone).toInstant(),
            endInstant = date.atTime(13, 0).atZone(zone).toInstant(),
        )
        assertNull(invalidTimed.selectAllDay(true, zone))
    }

    @Test
    fun `invalid stored timed range stays unchanged until a valid end is selected`() {
        val schedule = EventScheduleDraft(
            startDate = day,
            startTime = LocalTime.of(16, 30),
            endDate = day,
            endTime = LocalTime.of(13, 0),
            allDay = false,
            startInstant = day.atTime(16, 30).atZone(zone).toInstant(),
            endInstant = day.atTime(13, 0).atZone(zone).toInstant(),
        )

        assertFalse(schedule.isValid)
        assertEquals(LocalTime.of(13, 0), schedule.endTime)
        assertNull(schedule.selectEndTime(LocalTime.of(15, 0), zone))
        assertEquals(LocalTime.of(13, 0), schedule.endTime)
        assertEquals(LocalTime.of(17, 0), schedule.selectEndTime(LocalTime.of(17, 0), zone)?.endTime)
    }

    private fun elapsed(schedule: EventScheduleDraft): Duration =
        Duration.between(schedule.startInstant, schedule.endInstant)
}
