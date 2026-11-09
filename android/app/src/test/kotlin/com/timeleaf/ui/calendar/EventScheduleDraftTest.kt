package com.timeleaf.ui.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventScheduleDraftTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val date = LocalDate.of(2026, 11, 15)

    @Test
    fun `moving start preserves elapsed duration and manual end changes next duration`() {
        var schedule = EventScheduleDraft.newTimed(date, LocalTime.NOON, date, LocalTime.of(13, 0), zone)

        schedule = schedule.selectStartTime(LocalTime.of(16, 30), zone)
        assertEquals(LocalTime.of(17, 30), schedule.endTime)
        assertEquals(Duration.ofHours(1), elapsed(schedule))

        schedule = schedule.selectEndTime(LocalTime.of(18, 30), zone)!!
            .selectStartTime(LocalTime.of(17, 0), zone)
        assertEquals(LocalTime.of(19, 0), schedule.endTime)
        assertEquals(Duration.ofHours(2), elapsed(schedule))
    }

    @Test
    fun `invalid manual end is rejected and invalid new range defaults to one hour`() {
        val valid = EventScheduleDraft.newTimed(date, LocalTime.of(16, 30), date, LocalTime.of(17, 30), zone)

        assertNull(valid.selectEndTime(LocalTime.of(16, 30), zone))
        assertNull(valid.selectEndTime(LocalTime.of(16, 0), zone))
        assertNull(valid.selectEndDate(date.minusDays(1), zone))
        assertEquals(LocalTime.of(17, 30), valid.endTime)

        val overnight = EventScheduleDraft.newTimed(date, LocalTime.of(23, 30), date, LocalTime.of(23, 0), zone)
        assertEquals(date.plusDays(1), overnight.endDate)
        assertEquals(LocalTime.of(0, 30), overnight.endTime)
    }

    @Test
    fun `all day ranges preserve inclusive day count`() {
        val start = LocalDate.of(2026, 6, 10)
        val schedule = EventScheduleDraft.allDay(start, start.plusDays(2))

        assertTrue(schedule.isValid)
        assertNull(schedule.selectEndDate(start.minusDays(1), zone))
        val moved = schedule.selectStartDate(start.plusDays(5), zone)
        assertEquals(start.plusDays(7), moved.endDate)
        assertEquals(start.plusDays(8).atStartOfDay(ZoneOffset.UTC).toInstant(), moved.endInstant)
        assertTrue(moved.selectEndDate(moved.startDate, zone)!!.isValid)
    }

    @Test
    fun `spring gap keeps valid start and elapsed duration while repeated fall time resolves after start`() {
        val beforeSpring = EventScheduleDraft.newTimed(
            LocalDate.of(2026, 3, 28), LocalTime.of(1, 30),
            LocalDate.of(2026, 3, 28), LocalTime.of(2, 30), zone,
        )
        val spring = beforeSpring.selectStartDate(LocalDate.of(2026, 3, 29), zone)

        assertEquals(LocalTime.of(1, 30), spring.startTime)
        assertEquals(LocalTime.of(3, 30), spring.endTime)
        assertEquals(Duration.ofHours(1), elapsed(spring))

        val fallStart = Instant.parse("2026-10-25T00:30:00Z")
        val fallEnd = Instant.parse("2026-10-25T01:30:00Z")
        val fall = EventScheduleDraft.timed(
            LocalDate.of(2026, 10, 25), LocalTime.of(2, 30),
            LocalDate.of(2026, 10, 25), LocalTime.of(2, 30), fallStart, fallEnd,
        )
        assertEquals(Duration.ofMinutes(60), elapsed(fall))
        val selected = fall.copy(endInstant = fallStart).selectEndTime(LocalTime.of(2, 30), zone)
        assertEquals(fallEnd, selected?.endInstant)
    }

    private fun elapsed(schedule: EventScheduleDraft): Duration =
        Duration.between(schedule.startInstant, schedule.endInstant)
}