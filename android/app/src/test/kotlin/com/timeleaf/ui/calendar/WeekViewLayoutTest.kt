package com.timeleaf.ui.calendar

import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class WeekViewLayoutTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val day: LocalDate = LocalDate.of(2026, 5, 28) // Thursday

    private fun event(
        id: String,
        start: LocalTime,
        end: LocalTime,
        allDay: Boolean = false,
    ): Event {
        val startInstant = day.atTime(start).atZone(zone).toInstant()
        val endInstant = day.atTime(end).atZone(zone).toInstant()
        return Event(
            id = id,
            calendarId = "cal-1",
            createdBy = "user-1",
            title = "Event $id",
            description = null,
            startAt = startInstant,
            endAt = endInstant,
            allDay = allDay,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
    }

    private fun task(
        id: String,
        dueDate: LocalDate?,
        status: TaskStatus = TaskStatus.OPEN,
        calendarId: String? = "cal-1",
    ) = Task(
        id = id,
        calendarId = calendarId,
        createdBy = "user-1",
        assignedTo = null,
        title = "Task $id",
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = dueDate,
        status = status,
        version = 1,
    )

    @Test
    fun `two overlapping events get two adjacent columns`() {
        val a = event("a", LocalTime.of(9, 0), LocalTime.of(10, 0))
        val b = event("b", LocalTime.of(9, 30), LocalTime.of(10, 30))
        val laid = layoutDayEvents(listOf(a, b), day, zone)
        assertEquals(2, laid.size)
        // Both events share the same cluster of width 2.
        assertTrue(laid.all { it.columnCount == 2 })
        // The columns assigned are 0 and 1 (in some order based on sort).
        val cols = laid.map { it.column }.toSet()
        assertEquals(setOf(0, 1), cols)
    }

    @Test
    fun `non-overlapping events each get a single column`() {
        val a = event("a", LocalTime.of(8, 0), LocalTime.of(9, 0))
        val b = event("b", LocalTime.of(10, 0), LocalTime.of(11, 0))
        val laid = layoutDayEvents(listOf(a, b), day, zone)
        assertEquals(2, laid.size)
        assertTrue(laid.all { it.columnCount == 1 })
        assertTrue(laid.all { it.column == 0 })
    }

    @Test
    fun `three-way overlap produces three columns`() {
        val a = event("a", LocalTime.of(9, 0), LocalTime.of(11, 0))
        val b = event("b", LocalTime.of(9, 30), LocalTime.of(10, 30))
        val c = event("c", LocalTime.of(10, 0), LocalTime.of(11, 30))
        val laid = layoutDayEvents(listOf(a, b, c), day, zone)
        assertEquals(3, laid.size)
        assertTrue(laid.all { it.columnCount == 3 })
    }

    @Test
    fun `all-day events are excluded from timed layout`() {
        val allDay = event("ad", LocalTime.MIDNIGHT, LocalTime.of(23, 59), allDay = true)
        val timed = event("t", LocalTime.of(9, 0), LocalTime.of(10, 0))
        val laid = layoutDayEvents(listOf(allDay, timed), day, zone)
        assertEquals(1, laid.size)
        assertEquals("t", laid.single().event.id)
    }

    @Test
    fun `all-day event card does not display timestamp hours`() {
        val allDay = event("ad", LocalTime.MIDNIGHT, LocalTime.of(23, 59), allDay = true)
        assertEquals("All day", eventTimeLabel(allDay, zone, "All day"))
    }

    @Test
    fun `event crossing midnight is clipped to the day boundary`() {
        // 23:00 today to 02:00 next day.
        val startInstant = day.atTime(LocalTime.of(23, 0)).atZone(zone).toInstant()
        val endInstant = day.plusDays(1).atTime(LocalTime.of(2, 0)).atZone(zone).toInstant()
        val ev = Event(
            id = "x", calendarId = "cal-1", createdBy = "u", title = "x",
            description = null, startAt = startInstant, endAt = endInstant,
            allDay = false, location = null, recurrenceRule = null,
            status = EventStatus.CONFIRMED, version = 1, syncedAt = null,
            isDirty = false,
        )
        val laid = layoutDayEvents(listOf(ev), day, zone)
        assertEquals(1, laid.size)
        assertEquals(23 * 60, laid.single().startMinutes)
        assertEquals(24 * 60, laid.single().endMinutes)
    }

    @Test
    fun `week index is monotonic and matches week boundaries`() {
        val monday = LocalDate.of(2026, 5, 25)
        val sunday = LocalDate.of(2026, 5, 31)
        val nextMonday = LocalDate.of(2026, 6, 1)
        val idxMon = weekIndexSinceEpoch(monday, DayOfWeek.MONDAY)
        val idxSun = weekIndexSinceEpoch(sunday, DayOfWeek.MONDAY)
        val idxNext = weekIndexSinceEpoch(nextMonday, DayOfWeek.MONDAY)
        assertEquals(idxMon, idxSun)
        assertEquals(idxMon + 1, idxNext)
    }

    @Test
    fun `calendar tasks include only active due tasks in visible window`() {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(7).atStartOfDay(zone).toInstant()
        val tasks = listOf(
            task("open", day),
            task("in-progress", day.plusDays(1), TaskStatus.IN_PROGRESS),
            task("done", day.plusDays(2), TaskStatus.DONE),
            task("cancelled", day.plusDays(3), TaskStatus.CANCELLED),
            task("no-date", null),
            task("outside", day.plusDays(7)),
        )

        val result = calendarTasks(tasks, emptySet(), start, end, zone)

        assertEquals(listOf("open", "in-progress"), result.map { it.id })
    }

    @Test
    fun `calendar task filtering respects hidden calendars but keeps unassigned tasks`() {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        val tasks = listOf(
            task("hidden", day, calendarId = "cal-hidden"),
            task("visible", day, calendarId = "cal-visible"),
            task("unassigned", day, calendarId = null),
        )

        val result = calendarTasks(tasks, setOf("cal-hidden"), start, end, zone)

        assertEquals(listOf("visible", "unassigned"), result.map { it.id })
    }

    @Test
    fun `hiding tasks removes all calendar tasks without changing the source`() {
        val tasks = listOf(task("visible", day), task("unassigned", day, calendarId = null))
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        assertEquals(emptyList<Task>(), calendarTasks(tasks, emptySet(), start, end, zone, showTasks = false))
        assertEquals(tasks, calendarTasks(tasks, emptySet(), start, end, zone, showTasks = true))
    }
}
