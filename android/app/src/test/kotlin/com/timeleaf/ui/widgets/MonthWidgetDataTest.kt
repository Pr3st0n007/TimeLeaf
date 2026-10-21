package com.timeleaf.ui.widgets

import com.google.gson.Gson
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.ui.calendar.chipMetrics
import com.timeleaf.ui.calendar.monthVisibleCount
import com.timeleaf.ui.calendar.widgetSpanMetrics
import com.timeleaf.data.network.TaskDto
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MonthWidgetDataTest {
    @Test
    fun `compact fits more chips while overflow and large fonts consume real space`() {
        fun visible(density: MonthDensity, scale: Float, hiddenSpans: Int = 0, total: Int = 12): Int {
            val metrics = density.chipMetrics()
            return monthVisibleCount(total, 100f, metrics.height(scale), metrics.gap, 14f * scale, hiddenSpans)
        }
        assertEquals(4, visible(MonthDensity.STANDARD, 1f))
        assertEquals(5, visible(MonthDensity.COMPACT, 1f))
        assertEquals(3, visible(MonthDensity.STANDARD, 1.3f))
        assertEquals(4, visible(MonthDensity.COMPACT, 1.3f))
        assertEquals(5, visible(MonthDensity.STANDARD, 1f, total = 5))
        assertEquals(4, visible(MonthDensity.STANDARD, 1f, hiddenSpans = 2, total = 5))
        // Two hidden spans plus the omitted single event must all appear in +N.
        assertEquals(3, 5 - visible(MonthDensity.STANDARD, 1f, hiddenSpans = 2, total = 5) + 2)
        assertEquals(0, monthVisibleCount(12, 0f, 18f, 1.5f, 14f))
        assertEquals(0, monthVisibleCount(0, 100f, 18f, 1.5f, 14f, hiddenSpans = 4))
    }

    @Test
    fun `widget span pitch includes font scale padding and gaps`() {
        val standard = MonthDensity.STANDARD.widgetSpanMetrics()
        val compact = MonthDensity.COMPACT.widgetSpanMetrics()
        assertEquals(12f, standard.pitch(1f), 0.01f)
        assertEquals(10f, compact.pitch(1f), 0.01f)
        assertTrue(standard.pitch(1.3f) > standard.pitch(1f))
        assertEquals(1, (25.8f / standard.pitch(1.3f)).toInt())
        assertEquals(2, (25.8f / compact.pitch(1.3f)).toInt())
    }

    private val people = listOf(PersonDto("self", "account", "Alex", true), PersonDto("child", null, "Emma", true))
    private fun event(visibility: String = "full", start: String = "2026-10-17T10:00:00Z"): EventDto =
        Gson().fromJson("""{"id":"event","calendar_id":"calendar","created_by":"self","title":"Private title",
            "start_at":"$start","end_at":"2026-10-17T11:00:00Z","visibility":"$visibility",
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z",
            "status":"confirmed","label_color":"#ff0000","response_status":"pending"}""", EventDto::class.java)

    @Test
    fun `task projection follows widget assignments or calendars and calendar status semantics`() {
        val task = Gson().fromJson("""{"id":"task","calendar_id":"other","created_by":"self",
            "assigned_to":"child","title":"Homework","due_date":"2026-10-17T00:00:00Z",
            "status":"open","priority":"medium","version":1,
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", TaskDto::class.java)
        val gridStart = LocalDate.parse("2026-09-28")
        val zone = ZoneId.of("Europe/Berlin")
        val tasks = listOf(task, task, task.copy(id = "in-progress", status = "in_progress"),
            task.copy(id = "calendar-task", assigned_to = null, calendar_id = "chosen"),
            task.copy(id = "unassigned-authored", assigned_to = null),
            task.copy(id = "other-person", assigned_to = "stranger"),
            task.copy(id = "done", status = "done"), task.copy(id = "cancelled", status = "cancelled"),
            task.copy(id = "deleted", deleted_at = "2026-10-17T00:00:00Z"),
            task.copy(id = "undated", due_date = null), task.copy(id = "invalid", due_date = "bad"),
            task.copy(id = "before", due_date = gridStart.minusDays(1).toString()),
            task.copy(id = "after", due_date = gridStart.plusDays(42).toString()))
        val entries = projectMonthWidgetTasks(tasks, setOf("child"), setOf("chosen"), gridStart, zone)
        assertEquals(listOf("task", "in-progress", "calendar-task"), entries.map { it.id })
        assertTrue(entries.all { it.task && it.allDay && !it.busy && !it.pending })
        assertEquals("2026-10-16T22:00:00Z", entries.first().start)
        assertEquals("2026-10-17T22:00:00Z", entries.first().end)
        assertTrue(projectMonthWidgetTasks(tasks, emptySet(), emptySet(), gridStart, zone).isEmpty())
        val boundaries = projectMonthWidgetTasks(listOf(task.copy(due_date = gridStart.toString()),
            task.copy(due_date = gridStart.plusDays(41).toString())), setOf("child"), emptySet(), gridStart, zone)
        assertEquals(2, boundaries.size)
    }

    @Test
    fun `old snapshot entries remain events when task discriminator is absent`() {
        val old = Gson().fromJson("""{"id":"event","title":"Event","start":"2026-10-17T10:00:00Z",
            "end":"2026-10-17T11:00:00Z","allDay":false,"busy":false,"people":"","pending":false}""",
            MonthWidgetEntry::class.java)
        assertFalse(old.task)
    }

    @Test
    fun `busy projection cannot expose title color names or invitation status`() {
        val result = projectMonthWidgetEntries(listOf(event("busy")), people,
            mapOf("event" to listOf(EventAttendeeDto("attendance", "event", "child", "pending"))),
            mapOf("calendar" to "#00ff00")).single()
        assertEquals("Belegt", result.title)
        assertNull(result.color)
        assertEquals("", result.people)
        assertFalse(result.pending)
        assertTrue(result.busy)
    }

    @Test
    fun `unknown and hidden visibility produce no entries`() {
        assertTrue(projectMonthWidgetEntries(listOf(event("none"), event("unknown"), event().copy(visibility = null)),
            people, emptyMap(), emptyMap()).isEmpty())
    }

    @Test
    fun `shared events are deduplicated but recurring occurrences remain distinct`() {
        val result = projectMonthWidgetEntries(listOf(event(), event(), event(start = "2026-10-18T10:00:00Z")), people, emptyMap(), emptyMap())
        assertEquals(2, result.size)
    }

    @Test
    fun `mixed responses stay person specific and exclude declined or unselected people`() {
        val attendees = listOf(EventAttendeeDto("1", "event", "self", "accepted"),
            EventAttendeeDto("2", "event", "child", "pending"), EventAttendeeDto("3", "event", "stranger", "accepted"))
        val result = projectMonthWidgetEntries(listOf(event()), people, mapOf("event" to attendees), mapOf("calendar" to "#00ff00")).single()
        assertEquals("Alex · Emma (Offen)", result.people)
        assertFalse(result.pending)
        assertEquals("#00ff00", result.color)
        val declined = projectMonthWidgetEntries(listOf(event()), people,
            mapOf("event" to attendees.map { it.copy(response_status = "declined") }), emptyMap()).single()
        assertEquals("", declined.people)
        assertFalse(declined.pending)
    }

    @Test
    fun `union prefers the most detailed authorized projection in either order`() {
        for (events in listOf(listOf(event("busy"), event("full")), listOf(event("full"), event("busy")))) {
            val entry = projectMonthWidgetEntries(events, people, emptyMap(), mapOf("calendar" to "#00ff00")).single()
            assertEquals("Private title", entry.title)
            assertFalse(entry.busy)
            assertEquals("#00ff00", entry.color)
        }
        val title = projectMonthWidgetEntries(listOf(event("busy"), event("title")), people, emptyMap(), emptyMap()).single()
        assertEquals("Private title", title.title)
        assertNull(title.color)
    }

    @Test
    fun `recurring override uses parent attendance and normalized occurrence keys`() {
        val occurrence = event().copy(parent_event_id = "parent")
        val entry = projectMonthWidgetEntries(listOf(occurrence,
            occurrence.copy(start_at = "2026-10-17T12:00:00+02:00")), people,
            mapOf("event" to listOf(EventAttendeeDto("1", "parent", "child", "pending"))), emptyMap()).single()
        assertEquals("Emma (Offen)", entry.people)
        assertTrue(entry.pending)
    }

    @Test
    fun `assignment uses Person id never the linked account id`() {
        val task = Gson().fromJson("""{"id":"task","calendar_id":"other","created_by":"self",
            "assigned_to":"account","title":"Not assigned to this person","due_date":"2026-10-17","status":"open",
            "priority":"medium","created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""",
            TaskDto::class.java)
        assertTrue(projectMonthWidgetTasks(listOf(task), setOf("self"), emptySet(),
            LocalDate.parse("2026-09-28"), ZoneId.of("UTC")).isEmpty())
        assertEquals(1, projectMonthWidgetTasks(listOf(task.copy(assigned_to = "self")), setOf("self"), emptySet(),
            LocalDate.parse("2026-09-28"), ZoneId.of("UTC")).size)
    }

    @Test
    fun `pending status comes from authorized attendees not viewer status`() {
        val result = projectMonthWidgetEntries(listOf(event()), people, emptyMap(), emptyMap()).single()
        assertFalse(result.pending)
    }

    @Test
    fun `task projection matches any assignee and treats an explicit empty roster as unassigned`() {
        val day = LocalDate.of(2026, 10, 17)
        val zone = ZoneId.of("Europe/Berlin")
        val task = Gson().fromJson("""{"id":"multi","calendar_id":"other","created_by":"account",
            "assigned_to":"stranger","assignee_ids":["stranger","child"],
            "title":"Shared task","due_date":"$day","status":"open","priority":"medium",
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", TaskDto::class.java)
        val result = projectMonthWidgetTasks(listOf(task,
            task.copy(id = "cleared", assigned_to = "child", assignee_ids = emptyList())),
            setOf("child"), emptySet(), day, zone)
        assertEquals(listOf("multi"), result.map { it.id })
        assertEquals(day.atStartOfDay(zone).toInstant().toString(), result.single().start)
    }
}