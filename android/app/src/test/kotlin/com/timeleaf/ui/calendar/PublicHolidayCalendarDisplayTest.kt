package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.data.db.entity.CalendarEntity
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class PublicHolidayCalendarDisplayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val holiday = GermanPublicHoliday(
        LocalDate.of(2026, 4, 3),
        "Karfreitag",
        GermanFederalStates.codes,
    )

    @Test
    fun `month view displays statutory holiday`() {
        compose.setContent {
            MaterialTheme {
                MonthView(
                    month = YearMonth.of(2026, 4),
                    events = emptyList(),
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = {},
                    modifier = Modifier.fillMaxSize(),
                    holidays = listOf(holiday),
                )
            }
        }

        compose.onNodeWithText("Karfreitag").assertIsDisplayed()
    }

    @Test
    fun `week view displays statutory holiday in its all day strip`() {
        compose.setContent {
            MaterialTheme {
                WeekView(
                    currentDate = holiday.date,
                    eventsLoader = { emptyList() },
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onWeekChanged = {},
                    onEventClick = {},
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    holidays = listOf(holiday),
                )
            }
        }

        compose.onNodeWithText("Karfreitag").assertIsDisplayed()
    }

    @Test
    fun `day view displays statutory holiday as a non-actionable all day entry`() {
        compose.setContent {
            MaterialTheme {
                DayView(
                    currentDate = holiday.date,
                    events = emptyList(),
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onEventClick = {},
                    holidays = listOf(holiday),
                )
            }
        }

        compose.onNodeWithText("Karfreitag").assertIsDisplayed()
    }

    @Test
    fun `day details show holidays and their full jurisdiction`() {
        compose.setContent {
            MaterialTheme {
                DayEventsSheet(
                    date = holiday.date,
                    events = emptyList(),
                    tasks = emptyList(),
                    calendarsById = emptyMap<String, CalendarEntity>(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    attendeeSummaries = emptyMap(),
                    holidays = listOf(holiday),
                    onDismiss = {},
                    onEventClick = {},
                    onEditEvent = {},
                    onTaskClick = {},
                    onAddEvent = {},
                )
            }
        }

        compose.onNodeWithText("Karfreitag").assertIsDisplayed()
        compose.onNodeWithText("Nationwide").assertIsDisplayed()
    }

    @Test
    fun `month chips keep equal heights for holiday event and task`() {
        val month = YearMonth.of(2026, 4)
        val day = holiday.date
        val event = Event(
            id = "event",
            calendarId = "family",
            createdBy = "alex",
            title = "Event",
            description = null,
            startAt = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant(),
            endAt = day.atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant(),
            allDay = false,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
        val task = Task(
            id = "task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = null,
            title = "Task",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = day,
            status = TaskStatus.OPEN,
            version = 1,
        )
        compose.setContent {
            MaterialTheme {
                MonthView(
                    month = month,
                    events = listOf(event),
                    tasks = listOf(task),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = {},
                    modifier = Modifier.fillMaxSize(),
                    holidays = listOf(holiday),
                )
            }
        }
        val holidayBounds = compose.onNodeWithTag("holiday-clip-${holiday.date}-${holiday.name}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val eventBounds = compose.onNodeWithTag("month-event-fill-${event.id}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val taskBounds = compose.onNodeWithTag("month-event-fill-task-${task.id}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs(holidayBounds.height.value - eventBounds.height.value) <= 0.5f)
        assertTrue(kotlin.math.abs(holidayBounds.height.value - taskBounds.height.value) <= 0.5f)
    }

    @Test
    fun `week all-day strip keeps equal heights for holiday and tasks`() {
        val day = holiday.date
        val event = Event(
            id = "all-day-week",
            calendarId = "family",
            createdBy = "alex",
            title = "All-day event",
            description = null,
            startAt = day.atStartOfDay(ZoneId.systemDefault()).toInstant(),
            endAt = day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant(),
            allDay = true,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
        val task = Task(
            id = "task-week",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = null,
            title = "Task week",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = day,
            status = TaskStatus.OPEN,
            version = 1,
        )
        compose.setContent {
            MaterialTheme {
                WeekView(
                    currentDate = day,
                    eventsLoader = { listOf(event) },
                    tasks = listOf(task),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onWeekChanged = {},
                    onEventClick = {},
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    holidays = listOf(holiday),
                )
            }
        }
        val holidayBounds = compose.onNodeWithTag("holiday-clip-${holiday.date}-${holiday.name}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val taskBounds = compose.onNodeWithTag("week-task-chip-${task.id}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val eventBounds = compose.onNodeWithTag("span-event-${event.id}", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs(holidayBounds.height.value - taskBounds.height.value) <= 0.5f)
        assertTrue(kotlin.math.abs(holidayBounds.height.value - eventBounds.height.value) <= 0.5f)
    }
}
