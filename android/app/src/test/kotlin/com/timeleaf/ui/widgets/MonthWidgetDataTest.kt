package com.timeleaf.ui.widgets

import com.google.gson.Gson
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MonthWidgetDataTest {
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
    fun `task projection respects dates status people and calendar selections`() {
        val day = LocalDate.of(2026, 10, 17)
        val zone = ZoneId.of("Europe/Berlin")
        val personal = Task("personal", null, "account", null, "Personal task", null,
            TaskPriority.MEDIUM, day, TaskStatus.OPEN, 1)
        val tasks = listOf(
            personal,
            personal.copy(id = "assigned", createdBy = "other", assignedTo = "account"),
            personal.copy(id = "calendar", createdBy = "other", calendarId = "family"),
            personal.copy(id = "unselected", createdBy = "other", calendarId = "work"),
            personal.copy(id = "done", status = TaskStatus.DONE),
            personal.copy(id = "cancelled", status = TaskStatus.CANCELLED),
            personal.copy(id = "undated", dueDate = null),
            personal.copy(id = "outside", dueDate = day.plusDays(42)),
        )
        val result = projectMonthWidgetTasks(tasks, setOf("account"), setOf("family"), day, zone)
        assertEquals(listOf("personal", "assigned", "calendar"), result.map { it.id })
        assertTrue(result.all { it.isTask && it.allDay && !it.busy })
        assertEquals(day.atStartOfDay(zone).toInstant(), result.first().start)
        assertEquals(day.plusDays(1).atStartOfDay(zone).toInstant(), result.first().end)
        assertTrue(projectMonthWidgetTasks(tasks, emptySet(), emptySet(), day, zone).isEmpty())
        assertEquals(listOf("calendar"), projectMonthWidgetTasks(tasks, emptySet(), setOf("family"), day, zone).map { it.id })
    }
}