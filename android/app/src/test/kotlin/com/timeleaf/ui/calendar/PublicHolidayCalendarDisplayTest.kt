package com.timeleaf.ui.calendar

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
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
import java.io.File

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

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `month task stack centers vertically without changing chip widths`() {
        val day = LocalDate.of(2026, 4, 20)
        val shortTask = task("month-short", "A", day)
        val secondTask = task("month-second", "B", day)
        val longTask = task(
            "month-long",
            "A task title that is much too long for one month day cell",
            day,
        )
        val event = Event(
            id = "month-event",
            calendarId = "family",
            createdBy = "alex",
            title = "Meeting",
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
        var selectedDate: LocalDate? = null
        compose.setContent {
            MaterialTheme {
                MonthView(
                    month = YearMonth.from(day),
                    events = listOf(event),
                    tasks = listOf(shortTask, secondTask, longTask),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = { selectedDate = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val eventBounds = compose.onNodeWithTag(
            "month-event-fill-${event.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        val shortBounds = compose.onNodeWithTag(
            "month-event-fill-task-${shortTask.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        val secondBounds = compose.onNodeWithTag(
            "month-event-fill-task-${secondTask.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        val longBounds = compose.onNodeWithTag(
            "month-event-fill-task-${longTask.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        val taskRegionBounds = compose.onNodeWithTag(
            "month-task-region-$day",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val taskStackBounds = compose.onNodeWithTag(
            "month-task-stack-$day",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        listOf(shortBounds, secondBounds, longBounds).forEach { bounds ->
            assertTrue(
                "Task chip stays within the event's cell width",
                bounds.right - bounds.left <= eventBounds.right - eventBounds.left,
            )
        }
        assertTrue(
            "Month task chips keep the existing full cell width",
            kotlin.math.abs(
                (shortBounds.right - shortBounds.left - (eventBounds.right - eventBounds.left)).value,
            ) <= 0.5f,
        )
        assertTrue(
            "Month task stack is vertically centered in the remaining cell area",
            kotlin.math.abs(
                (
                    (taskStackBounds.top + taskStackBounds.bottom) / 2f -
                        (taskRegionBounds.top + taskRegionBounds.bottom) / 2f
                    ).value,
            ) <= 0.5f,
        )
        assertTrue("Month tasks remain vertically stacked", shortBounds.bottom <= secondBounds.top)
        assertTrue("Month tasks remain vertically stacked", secondBounds.bottom <= longBounds.top)
        assertFalseEllipsized("\u2611 A")
        assertFalseEllipsized("\u2611 B")
        assertEllipsized("\u2611 ${longTask.title}")
        compose.onNodeWithTag(
            "month-event-fill-task-${shortTask.id}",
            useUnmergedTree = true,
        ).performClick()
        compose.runOnIdle { assertEquals(day, selectedDate) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `week task stack centers vertically and preserves clicks`() {
        val day = LocalDate.of(2026, 4, 20)
        val shortTask = task("week-short", "A", day)
        val longTask = task(
            "week-long",
            "A task title that is much too long for a narrow week column",
            day,
        )
        val otherDay = day.plusDays(1)
        val events = (1..3).map { index ->
            Event(
                id = "week-row-$index",
                calendarId = "family",
                createdBy = "alex",
                title = "Row $index",
                description = null,
                startAt = otherDay.atStartOfDay(ZoneOffset.UTC).toInstant(),
                endAt = otherDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                allDay = true,
                location = null,
                recurrenceRule = null,
                status = EventStatus.CONFIRMED,
                version = 1,
                syncedAt = null,
                isDirty = false,
            )
        }
        var clickedTask: Task? = null
        compose.setContent {
            MaterialTheme {
                WeekView(
                    currentDate = day,
                    eventsLoader = { events },
                    tasks = listOf(shortTask, longTask),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onWeekChanged = {},
                    onEventClick = {},
                    onTaskClick = { clickedTask = it },
                    onCreateAt = { _, _ -> },
                )
            }
        }

        val columnBounds = compose.onNodeWithTag(
            "week-all-day-column-$day",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val stackBounds = compose.onNodeWithTag(
            "week-task-stack-$day",
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val shortBounds = compose.onNodeWithTag(
            "week-task-chip-${shortTask.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        val longBounds = compose.onNodeWithTag(
            "week-task-chip-${longTask.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed().getUnclippedBoundsInRoot()
        listOf(shortBounds, longBounds).forEach { bounds ->
            assertTrue("Week task stays inside its day column", bounds.left >= columnBounds.left)
            assertTrue("Week task stays inside its day column", bounds.right <= columnBounds.right)
        }
        assertTrue(
            "Week task stack is vertically centered in its all-day column",
            kotlin.math.abs(
                (
                    (stackBounds.top + stackBounds.bottom) / 2f -
                        (columnBounds.top + columnBounds.bottom) / 2f
                    ).value,
            ) <= 0.5f,
        )
        assertTrue("Week tasks remain vertically stacked", shortBounds.bottom <= longBounds.top)
        assertFalseEllipsized("\u2611 A")
        assertEllipsized("\u2611 ${longTask.title}")

        compose.onNodeWithTag(
            "week-task-chip-${longTask.id}",
            useUnmergedTree = true,
        ).performClick()
        compose.runOnIdle { assertEquals(longTask, clickedTask) }
    }

    @Test
    fun `day view keeps full width task agenda card and click behavior`() {
        val task = task("day-task", "Agenda task", LocalDate.of(2026, 4, 20))
        var clickedTask: Task? = null
        compose.setContent {
            MaterialTheme {
                DayView(
                    currentDate = task.dueDate!!,
                    events = emptyList(),
                    tasks = listOf(task),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onEventClick = {},
                    onTaskClick = { clickedTask = it },
                )
            }
        }

        val card = compose.onNodeWithTag(
            "calendar-task-card-${task.id}",
            useUnmergedTree = true,
        ).assertIsDisplayed()
        val cardBounds = card.getUnclippedBoundsInRoot()
        assertTrue("Day agenda card remains full-width", (cardBounds.right - cardBounds.left).value >= 300f)
        card.performClick()
        compose.runOnIdle { assertEquals(task, clickedTask) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h1000dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `task chip layout renders on narrow viewport`() {
        renderTaskChipViewport("narrow", 360, 1000)
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h1000dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `task chip layout renders on wide viewport`() {
        renderTaskChipViewport("wide", 480, 1000)
    }

    private fun task(id: String, title: String, day: LocalDate) = Task(
        id = id,
        calendarId = "family",
        createdBy = "alex",
        assignedTo = null,
        title = title,
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = day,
        status = TaskStatus.OPEN,
        version = 1,
    )

    private fun assertFalseEllipsized(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertTrue("Normal task title is fully visible: $text", !layouts.single().isLineEllipsized(0))
    }

    private fun assertEllipsized(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertEquals(TextOverflow.Ellipsis, layouts.single().layoutInput.overflow)
        assertEquals(false, layouts.single().layoutInput.softWrap)
        assertTrue("Long task title is ellipsized: $text", layouts.single().isLineEllipsized(0))
    }

    private fun renderTaskChipViewport(label: String, width: Int, height: Int) {
        val day = LocalDate.of(2026, 4, 20)
        val tasks = listOf(
            task("viewport-short", "A", day),
            task("viewport-long", "A long task title that must stay inside its calendar column", day),
        )
        val otherDay = day.plusDays(1)
        val events = (1..3).map { index ->
            Event(
                id = "viewport-event-$index",
                calendarId = "family",
                createdBy = "alex",
                title = "Row $index",
                description = null,
                startAt = otherDay.atStartOfDay(ZoneOffset.UTC).toInstant(),
                endAt = otherDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                allDay = true,
                location = null,
                recurrenceRule = null,
                status = EventStatus.CONFIRMED,
                version = 1,
                syncedAt = null,
                isDirty = false,
            )
        }
        compose.setContent {
            MaterialTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxWidth().height(470.dp)) {
                        MonthView(
                            month = YearMonth.from(day),
                            events = emptyList(),
                            tasks = tasks,
                            calendarsById = emptyMap(),
                            fallbackColor = MaterialTheme.colorScheme.primary,
                            onDateClick = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(530.dp)) {
                        WeekView(
                            currentDate = day,
                            eventsLoader = { events },
                            tasks = tasks,
                            calendarsById = emptyMap(),
                            fallbackColor = MaterialTheme.colorScheme.primary,
                            onWeekChanged = {},
                            onEventClick = {},
                            onTaskClick = {},
                            onCreateAt = { _, _ -> },
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("month-event-fill-task-${tasks.first().id}", useUnmergedTree = true)
            .assertIsDisplayed()
        compose.onNodeWithTag("week-task-chip-${tasks.first().id}", useUnmergedTree = true)
            .assertIsDisplayed()
        captureScreenshot("task-chip-layout-$label", width, height)
    }

    private fun captureScreenshot(name: String, width: Int, height: Int) {
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        val activityView = compose.activity.findViewById<View>(android.R.id.content)
        compose.runOnIdle {
            bitmap = createBitmap(activityView.width, activityView.height, Bitmap.Config.ARGB_8888)
            activityView.draw(Canvas(bitmap))
        }
        assertEquals(width, bitmap.width)
        assertEquals(height, bitmap.height)
        val output = File("build/reports/design/$name-${width}x$height.png")
        assertTrue(output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
