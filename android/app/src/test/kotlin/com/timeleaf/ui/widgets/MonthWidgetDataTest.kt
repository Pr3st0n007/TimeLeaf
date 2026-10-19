package com.timeleaf.ui.widgets

import com.google.gson.Gson
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.ui.calendar.chipMetrics
import com.timeleaf.ui.calendar.monthVisibleCount
import com.timeleaf.ui.calendar.widgetSpanMetrics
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
        Gson().fromJson("""{"id":"event","calendar_id":"calendar","title":"Private title",
            "start_at":"$start","end_at":"2026-10-17T11:00:00Z","visibility":"$visibility",
            "status":"confirmed","label_color":"#ff0000","response_status":"pending"}""", EventDto::class.java)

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
        assertTrue(projectMonthWidgetEntries(listOf(event("none"), event("unknown")), people, emptyMap(), emptyMap()).isEmpty())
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
    fun `pending status comes from authorized attendees not viewer status`() {
        val result = projectMonthWidgetEntries(listOf(event()), people, emptyMap(), emptyMap()).single()
        assertFalse(result.pending)
    }

    @Test
    fun `task projection respects dates status and any selected assignee`() {
        val day = LocalDate.of(2026, 10, 17)
        val zone = ZoneId.of("Europe/Berlin")
        val personal = Task("personal", "personal-calendar", "account", null, emptyList(), "Personal task", null,
            TaskPriority.MEDIUM, day, TaskStatus.OPEN, 1)
        val tasks = listOf(
            personal,
            personal.copy(id = "assigned", createdBy = "other", assignedTo = "account", assigneeIds = listOf("account")),
            personal.copy(id = "multi", createdBy = "other", assignedTo = "account", assigneeIds = listOf("account", "other")),
            personal.copy(id = "other-assignee", createdBy = "other", assignedTo = "other", assigneeIds = listOf("other")),
            personal.copy(id = "calendar", createdBy = "other", calendarId = "family"),
            personal.copy(id = "unselected", createdBy = "other", calendarId = "work"),
            personal.copy(id = "done", status = TaskStatus.DONE),
            personal.copy(id = "cancelled", status = TaskStatus.CANCELLED),
            personal.copy(id = "undated", dueDate = null),
            personal.copy(id = "outside", dueDate = day.plusDays(42)),
        )
        val result = projectMonthWidgetTasks(tasks, setOf("account"), day, zone)
        assertEquals(listOf("assigned", "multi"), result.map { it.id })
        assertTrue(result.all { it.isTask && it.allDay && !it.busy })
        assertEquals(day.atStartOfDay(zone).toInstant(), result.first().start)
        assertEquals(day.plusDays(1).atStartOfDay(zone).toInstant(), result.first().end)
        assertTrue(projectMonthWidgetTasks(tasks, emptySet(), day, zone).isEmpty())
        assertEquals(listOf("personal", "assigned", "multi", "other-assignee", "calendar", "unselected"),
            projectMonthWidgetTasks(tasks, null, day, zone).map { it.id })
    }
}