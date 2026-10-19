package com.timeleaf.ui.calendar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class CalendarTaskFilterTest {
    private val date = LocalDate.of(2026, 10, 19)

    private fun task(
        id: String,
        assigneeIds: List<String> = emptyList(),
        personAssigneeIds: List<String> = emptyList(),
        calendarId: String = "calendar-1",
    ) = Task(
        id = id,
        calendarId = calendarId,
        createdBy = "creator",
        assignedTo = assigneeIds.firstOrNull(),
        assigneeIds = assigneeIds,
        personAssigneeIds = personAssigneeIds,
        title = id,
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = date,
        status = TaskStatus.OPEN,
        version = 1,
    )

    private fun event(id: String, calendarId: String) = Event(
        id = id,
        calendarId = calendarId,
        createdBy = "creator",
        title = id,
        description = null,
        startAt = Instant.parse("2026-10-19T10:00:00Z"),
        endAt = Instant.parse("2026-10-19T11:00:00Z"),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = EventStatus.CONFIRMED,
        version = 1,
        syncedAt = null,
        isDirty = false,
    )

    @Test
    fun `person events still obey hidden calendar filter`() {
        val allEvents = listOf(event("ordinary-visible", "visible"), event("ordinary-hidden", "hidden"))
        val personEvents = listOf(event("person-visible", "visible"), event("person-hidden", "hidden"))

        assertEquals(
            listOf("person-visible"),
            calendarEvents(allEvents, personEvents, setOf("person-one"), setOf("hidden")).map { it.id },
        )
        assertEquals(
            listOf("ordinary-visible"),
            calendarEvents(allEvents, personEvents, emptySet(), setOf("hidden")).map { it.id },
        )
    }

    @Test
    fun `person and calendar filters combine for tasks`() {
        val tasks = listOf(
            task("direct-person", personAssigneeIds = listOf("person-one"), calendarId = "visible"),
            task("linked-account", assigneeIds = listOf("user-one"), calendarId = "visible"),
            task("other-person", personAssigneeIds = listOf("person-two"), calendarId = "visible"),
            task("hidden-calendar", personAssigneeIds = listOf("person-one"), calendarId = "hidden"),
        )
        val start = date.atStartOfDay(ZoneId.of("UTC")).toInstant()
        val end = date.plusDays(1).atStartOfDay(ZoneId.of("UTC")).toInstant()

        assertEquals(
            listOf("direct-person", "linked-account"),
            calendarTasks(
                tasks,
                setOf("hidden"),
                start,
                end,
                ZoneId.of("UTC"),
                selectedUserIds = setOf("user-one"),
                selectedPersonIds = setOf("person-one"),
            ).map { it.id },
        )
    }

    @Test
    fun `selected people match any assignee while no selection shows all visible tasks`() {
        val tasks = listOf(
            task("assigned-to-one", listOf("one")),
            task("assigned-to-another", listOf("two")),
            task("assigned-to-both", listOf("one", "two")),
            task("unassigned"),
        )
        val start = date.atStartOfDay(ZoneId.of("UTC")).toInstant()
        val end = date.plusDays(1).atStartOfDay(ZoneId.of("UTC")).toInstant()

        assertEquals(
            listOf("assigned-to-one", "assigned-to-both"),
            calendarTasks(tasks, emptySet(), start, end, ZoneId.of("UTC"), selectedUserIds = setOf("one"))
                .map { it.id },
        )
        assertEquals(
            listOf("assigned-to-one", "assigned-to-another", "assigned-to-both", "unassigned"),
            calendarTasks(tasks, emptySet(), start, end, ZoneId.of("UTC")).map { it.id },
        )
        assertEquals(
            emptyList<String>(),
            calendarTasks(tasks, emptySet(), start, end, ZoneId.of("UTC"), selectedUserIds = emptySet())
                .map { it.id },
        )
    }

    @Test
    fun `selected people persist across preference reads`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("timeleaf_calendar_filter", Context.MODE_PRIVATE).edit().clear().commit()

        CalendarFilterPrefs.setSelectedPeople(context, setOf("person-one", "person-two"))

        assertEquals(setOf("person-one", "person-two"), CalendarFilterPrefs.getSelectedPeople(context))
    }
}
