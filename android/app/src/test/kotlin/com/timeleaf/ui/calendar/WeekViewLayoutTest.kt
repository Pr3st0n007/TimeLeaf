package com.timeleaf.ui.calendar

import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.GermanPublicHoliday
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

    @Test
    fun `all-day dates and span remain fixed in every display timezone`() {
        val allDay = event("all-day", LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, allDay = true).copy(
            endAt = day.plusDays(1).atStartOfDay(zone).toInstant(),
        )
        for (displayZone in listOf("Europe/Berlin", "America/Los_Angeles", "Pacific/Kiritimati")) {
            val selectedZone = ZoneId.of(displayZone)
            assertTrue(isAllDayOnDay(allDay, day, selectedZone))
            assertTrue(!isAllDayOnDay(allDay, day.minusDays(1), selectedZone))
            assertTrue(!isAllDayOnDay(allDay, day.plusDays(1), selectedZone))
            val span = layoutCalendarSpans(listOf(allDay), day.minusDays(1), 7, selectedZone,
                Event::startAt, Event::endAt, allDay = Event::allDay).single()
            assertEquals(1, span.startDay)
            assertEquals(2, span.endDayExclusive)
        }
    }

    @Test
    fun `multi-day spans use exclusive ends and separate overlapping lanes`() {
        val start = day.atStartOfDay(zone).toInstant()
        val long = event("long", LocalTime.NOON, LocalTime.of(13, 0)).copy(
            startAt = start.minusSeconds(86400), endAt = start.plusSeconds(3 * 86400),
        )
        val overnight = long.copy(id = "overnight", startAt = start.plusSeconds(18 * 3600), endAt = start.plusSeconds(34 * 3600))
        val midnight = long.copy(id = "midnight", startAt = start, endAt = start.plusSeconds(86400))
        assertTrue(eventSpansDays(overnight.startAt, overnight.endAt, zone))
        assertTrue(!eventSpansDays(midnight.startAt, midnight.endAt, zone))
        val spans = layoutCalendarSpans(listOf(long, overnight), day, 2, zone, Event::startAt, Event::endAt)
        assertEquals(listOf(0, 1), spans.map { it.lane })
        assertEquals(0, spans.first().startDay)
        assertEquals(2, spans.first().endDayExclusive)
        assertTrue(spans.first().continuesBefore && spans.first().continuesAfter)
    }

    @Test
    fun `priority-sorted non-overlapping spans reuse the same lane`() {
        val monday = day.with(DayOfWeek.MONDAY)
        fun spanEvent(id: String, startDay: Int, endDay: Int, pinned: Boolean = false) = event(
            id,
            LocalTime.of(9, 0),
            LocalTime.of(10, 0),
        ).copy(
            startAt = monday.plusDays(startDay.toLong()).atTime(9, 0).atZone(zone).toInstant(),
            endAt = monday.plusDays(endDay.toLong()).atStartOfDay(zone).toInstant(),
            pinned = pinned,
        )
        val spans = layoutCalendarSpans(
            listOf(
                spanEvent("pinned-weekend", 4, 7, pinned = true),
                spanEvent("midweek", 2, 4),
                spanEvent("tuesday", 1, 2, pinned = true),
                spanEvent("monday", 0, 1),
            ),
            monday,
            7,
            zone,
            Event::startAt,
            Event::endAt,
            Event::pinned,
        )

        assertEquals(4, spans.size)
        assertTrue(spans.all { it.lane == 0 })
    }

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
        calendarId: String = "cal-1",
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
    fun `date spans follow local dates across daylight saving changes`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 10, 25)
        val start = date.atStartOfDay(berlin).toInstant()
        val end = date.plusDays(1).atStartOfDay(berlin).toInstant()
        assertEquals(25 * 3600, java.time.Duration.between(start, end).seconds.toInt())
        assertTrue(!eventSpansDays(start, end, berlin))
        val overnight = event("dst", LocalTime.NOON, LocalTime.of(13, 0)).copy(
            startAt = start.minusSeconds(3600), endAt = end,
        )
        val span = layoutCalendarSpans(listOf(overnight), date.minusDays(1), 7, berlin, Event::startAt, Event::endAt).single()
        assertEquals(0, span.startDay)
        assertEquals(2, span.endDayExclusive)
    }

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
    fun `event crossing midnight appears once above the hourly grid`() {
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
        assertTrue(laid.isEmpty())
        assertTrue(layoutDayEvents(listOf(ev), day.plusDays(1), zone).isEmpty())
        val span = layoutCalendarSpans(listOf(ev), day, 7, zone, Event::startAt, Event::endAt).single()
        assertEquals(0, span.startDay)
        assertEquals(2, span.endDayExclusive)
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
    fun `tasks use the highest free day rows without moving events or changing overflow`() {
        val holiday = GermanPublicHoliday(day, "Public holiday")
        val first = task("first", day)
        val second = task("second", day)

        val positioned = positionAllDayDayItems(
            eventLanes = setOf(1, 2),
            holidays = listOf(holiday),
            tasks = listOf(first, second),
            overflow = 4,
            overflowMinRow = 3,
        )

        assertEquals(listOf(0, 3, 4, 5), positioned.map { it.row })
        assertTrue(positioned[0].item is AllDayDayItem.Holiday)
        assertEquals(
            listOf(first, second),
            positioned.filter { it.item is AllDayDayItem.Task }
                .map { (it.item as AllDayDayItem.Task).task },
        )
        assertEquals(4, (positioned.last().item as AllDayDayItem.Overflow).count)
        assertTrue(positioned.none { it.row in setOf(1, 2) })
    }

    @Test
    fun `tasks can fill a row above an event on their own day`() {
        val positioned = positionAllDayDayItems(
            eventLanes = setOf(1),
            holidays = emptyList(),
            tasks = listOf(task("above-event", day)),
            overflow = 0,
            overflowMinRow = 2,
        )

        assertEquals(0, positioned.single().row)
        assertEquals("above-event", (positioned.single().item as AllDayDayItem.Task).task.id)

        val dayWithoutEvents = positionAllDayDayItems(
            eventLanes = emptySet(),
            holidays = emptyList(),
            tasks = listOf(task("independent-day", day.plusDays(1))),
            overflow = 0,
            overflowMinRow = 3,
        )
        assertEquals(0, dayWithoutEvents.single().row)
    }

    @Test
    fun `calendar task filtering respects hidden calendars`() {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        val tasks = listOf(
            task("hidden", day, calendarId = "cal-hidden"),
            task("visible", day, calendarId = "cal-visible"),
        )

        val result = calendarTasks(tasks, setOf("cal-hidden"), start, end, zone)

        assertEquals(listOf("visible"), result.map { it.id })
    }

    @Test
    fun `hiding tasks removes all calendar tasks without changing the source`() {
        val tasks = listOf(task("visible", day))
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        assertEquals(emptyList<Task>(), calendarTasks(tasks, emptySet(), start, end, zone, showTasks = false))
        assertEquals(tasks, calendarTasks(tasks, emptySet(), start, end, zone, showTasks = true))
    }
}
