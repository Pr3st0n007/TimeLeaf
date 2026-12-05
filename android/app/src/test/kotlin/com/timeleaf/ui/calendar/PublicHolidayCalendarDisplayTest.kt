package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
        assertTrue(
            kotlin.math.abs((holidayBounds.bottom - holidayBounds.top).value -
                (eventBounds.bottom - eventBounds.top).value) <= 0.5f,
        )
        assertTrue(
            kotlin.math.abs((holidayBounds.bottom - holidayBounds.top).value -
                (taskBounds.bottom - taskBounds.top).value) <= 0.5f,
        )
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
            startAt = day.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
            endAt = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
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
        val holidayBounds = compose.onNodeWithTag(
            "holiday-clip-${holiday.date}-${holiday.name}",
            useUnmergedTree = true,
        )
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val taskBounds = compose.onNodeWithTag("week-task-chip-${task.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val eventBounds = compose.onNodeWithTag("span-event-${event.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            kotlin.math.abs((holidayBounds.bottom - holidayBounds.top).value -
                (taskBounds.bottom - taskBounds.top).value) <= 0.5f,
        )
        assertTrue(
            kotlin.math.abs((holidayBounds.bottom - holidayBounds.top).value -
                (eventBounds.bottom - eventBounds.top).value) <= 0.5f,
        )
        assertTrue("holiday must move below the colliding event", holidayBounds.top >= eventBounds.bottom)
        assertTrue("task must remain below the holiday", taskBounds.top >= holidayBounds.bottom)
    }

    @Test
    fun `week holiday shares event row and centers its label when no event collides`() {
        val day = holiday.date
        val event = Event(
            id = "other-day-event",
            calendarId = "family",
            createdBy = "alex",
            title = "Monday event",
            description = null,
            startAt = day.minusDays(4).atStartOfDay(ZoneOffset.UTC).toInstant(),
            endAt = day.minusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant(),
            allDay = true,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
        compose.setContent {
            MaterialTheme {
                WeekView(
                    currentDate = day,
                    eventsLoader = { listOf(event) },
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

        val holidayBounds = compose.onNodeWithTag(
            "holiday-clip-${holiday.date}-${holiday.name}",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val eventBounds = compose.onNodeWithTag(
            "span-event-${event.id}",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val holidayText = compose.onNodeWithText(holiday.name, useUnmergedTree = true)
            .assertIsDisplayed()
        val textBounds = holidayText.getUnclippedBoundsInRoot()
        val layouts = mutableListOf<TextLayoutResult>()
        holidayText.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()

        assertEquals(holidayBounds.top, eventBounds.top)
        assertTrue(
            "holiday text must be vertically centered",
            kotlin.math.abs(
                ((textBounds.top + textBounds.bottom) / 2f - (holidayBounds.top + holidayBounds.bottom) / 2f).value,
            ) <= 0.5f,
        )
        assertTrue(
            "holiday text must be horizontally centered",
            kotlin.math.abs(
                ((textBounds.left + textBounds.right) / 2f - (holidayBounds.left + holidayBounds.right) / 2f).value,
            ) <= 0.5f,
        )
        assertEquals(TextAlign.Center, layout.layoutInput.style.textAlign)
        assertEquals(TextOverflow.Ellipsis, layout.layoutInput.overflow)
        assertEquals(1, layout.lineCount)
        assertEquals(false, layout.layoutInput.softWrap)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `week holiday keeps long label accessible and single line`() {
        val longHoliday = holiday.copy(
            name = "75. Jahrestag des Aufstandes vom 17. Juni 1953 mit einem sehr langen Zusatz",
        )
        compose.setContent {
            MaterialTheme {
                WeekView(
                    currentDate = longHoliday.date,
                    eventsLoader = { emptyList() },
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onWeekChanged = {},
                    onEventClick = {},
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    holidays = listOf(longHoliday),
                )
            }
        }

        val chip = compose.onNodeWithTag(
            "holiday-clip-${longHoliday.date}-${longHoliday.name}",
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            listOf(longHoliday.name),
            chip.fetchSemanticsNode().config[SemanticsProperties.ContentDescription],
        )
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(longHoliday.name, useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertEquals(TextOverflow.Ellipsis, layouts.single().layoutInput.overflow)
        assertTrue(
            "Long holiday label must be ellipsized: ${layouts.single()}",
            layouts.single().isLineEllipsized(0),
        )
    }
}
