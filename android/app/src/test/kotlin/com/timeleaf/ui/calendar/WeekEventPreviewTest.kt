package com.timeleaf.ui.calendar

import android.app.Application
import android.app.Dialog
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.timeleaf.R
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class WeekEventPreviewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val day = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("UTC")
    private val calendar = CalendarEntity(
        id = "family",
        ownerId = "alex",
        name = "Family calendar",
        color = "#2E7D32",
        description = null,
        isDefault = false,
        syncedAt = null,
        isDeleted = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    @Test
    fun `long press previews one parallel event and stays within week bounds`() {
        val first = event(
            id = "first",
            title = "A very long planning discussion title that is truncated in its event block",
            start = LocalTime.of(1, 0),
            end = LocalTime.of(2, 0),
            location = "Conference room B",
        ).copy(labelColor = "#6D28D9")
        val second = first.copy(
            id = "second",
            title = "Another parallel event",
            startAt = day.atTime(1, 30).atZone(zone).toInstant(),
            endAt = day.atTime(2, 30).atZone(zone).toInstant(),
        )
        content(events = listOf(first, second))

        compose.onNodeWithTag("week-event-second", useUnmergedTree = true)
            .performTouchInput { longClick() }

        val preview = compose.onNodeWithTag("event-preview")
        preview.assertIsDisplayed()
        preview.assertTextContains("Another parallel event")
        compose.onAllNodesWithText(first.title, useUnmergedTree = true).assertCountEquals(1)
        preview.assertTextContains("Family calendar")
        preview.assertTextContains("Conference room B")
        compose.onNodeWithTag("event-preview-accent", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("event-preview-calendar-marker", useUnmergedTree = true).assertIsDisplayed()
        val previewBounds = preview.fetchSemanticsNode().boundsInRoot
        val weekBounds = compose.onNodeWithTag("preview-week-root").fetchSemanticsNode().boundsInRoot
        assertTrue(previewBounds.left >= weekBounds.left)
        assertTrue(previewBounds.top >= weekBounds.top)
        assertTrue(previewBounds.right <= weekBounds.right)
        assertTrue(previewBounds.bottom <= weekBounds.bottom)
    }

    @Test
    fun `event tap and preview tap keep their distinct destinations`() {
        val event = event("tap", "Tap target", LocalTime.of(1, 0), LocalTime.of(2, 0))
        var opened: Event? = null
        var created = 0
        content(events = listOf(event), onEventClick = { opened = it }, onCreateAt = { _, _ -> created++ })

        compose.onNodeWithTag("week-event-tap", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals("tap", opened?.id) }

        opened = null
        compose.onNodeWithTag("week-event-tap", useUnmergedTree = true)
            .performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(0, created)
            assertEquals(null, opened)
        }
        compose.onNodeWithTag("event-preview").performClick()
        compose.runOnIdle { assertEquals("tap", opened?.id) }
    }

    @Test
    fun `event long press does not create while empty grid long press does`() {
        val event = event("occupied", "Occupied", LocalTime.of(1, 0), LocalTime.of(2, 0))
        var creations = 0
        content(events = listOf(event), onCreateAt = { _, _ -> creations++ })

        compose.onNodeWithTag("week-event-occupied", useUnmergedTree = true)
            .performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(0, creations) }
        dismiss()

        compose.onNodeWithTag("week-day-column-$day", useUnmergedTree = true)
            .performTouchInput { longClick(Offset(center.x, 280f)) }
        compose.runOnIdle { assertEquals(1, creations) }
    }

    @Test
    fun `outside tap drag and back dismiss without opening details`() {
        val event = event("dismiss", "Dismiss me", LocalTime.of(1, 0), LocalTime.of(2, 0))
        var opens = 0
        content(events = listOf(event), onEventClick = { opens++ })
        val block = compose.onNodeWithTag("week-event-dismiss", useUnmergedTree = true)

        block.performTouchInput { longClick() }
        compose.onNodeWithTag("event-preview-scrim").performTouchInput { click(Offset(1f, 1f)) }
        compose.onNodeWithTag("event-preview").assertDoesNotExist()

        block.performTouchInput { longClick() }
        compose.onNodeWithTag("event-preview-scrim").performTouchInput {
            val start = Offset(1f, height - 1f)
            down(start)
            moveBy(Offset(0f, -height * 0.5f))
            up()
        }
        compose.onNodeWithTag("event-preview").assertDoesNotExist()

        block.performTouchInput { longClick() }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("event-preview").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, opens) }
    }

    @Test
    fun `all-day recurring occurrence uses its pressed dates and no recurrence rule`() {
        val allDay = event(
            id = "series-occurrence",
            title = "Two day workshop",
            start = LocalTime.MIDNIGHT,
            end = LocalTime.MIDNIGHT,
            allDay = true,
            recurrenceRule = "FREQ=WEEKLY",
        ).copy(endAt = day.plusDays(2).atStartOfDay(zone).toInstant())
        content(events = listOf(allDay))

        compose.onNodeWithTag("span-event-series-occurrence", useUnmergedTree = true)
            .performTouchInput { longClick() }

        val preview = compose.onNodeWithTag("event-preview")
        val expected = eventPreviewDateTimeLabel(
            allDay,
            zone,
            Locale.US,
            compose.activity.getString(R.string.event_all_day),
        )
        preview.assertTextContains(expected)
        compose.onNodeWithText("FREQ=WEEKLY", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `limited visibility and untitled events never disclose hidden details`() {
        val limited = event(
            id = "limited",
            title = "Secret title",
            start = LocalTime.of(1, 0),
            end = LocalTime.of(2, 0),
            location = "Secret room",
        ).copy(visibility = "busy")
        val untitled = limited.copy(
            id = "untitled",
            title = "",
            visibility = "full",
            startAt = day.atTime(2, 0).atZone(zone).toInstant(),
            endAt = day.atTime(3, 0).atZone(zone).toInstant(),
        )
        content(events = listOf(limited, untitled))

        compose.onNodeWithTag("week-event-limited", useUnmergedTree = true)
            .performTouchInput { longClick() }
        val busy = compose.activity.getString(R.string.event_visibility_busy)
        compose.onNodeWithTag("event-preview").assertTextContains(busy)
        compose.onNodeWithText("Secret title", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Secret room", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Family calendar", useUnmergedTree = true).assertDoesNotExist()
        dismiss()

        compose.onNodeWithTag("week-event-untitled", useUnmergedTree = true)
            .performTouchInput { longClick() }
        compose.onNodeWithTag("event-preview")
            .assertTextContains(compose.activity.getString(R.string.event_preview_untitled))
    }

    @Test
    fun `TalkBack preview action opens previews for every visible item type`() {
        val event = event("accessible", "Accessible event", LocalTime.of(1, 0), LocalTime.of(2, 0))
        val task = Task(
            id = "task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = "alex",
            title = "Task chip",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = day,
            status = TaskStatus.OPEN,
            version = 1,
        )
        val holiday = GermanPublicHoliday(day, "A public holiday", setOf("BE"))
        content(events = listOf(event), tasks = listOf(task), holidays = listOf(holiday))

        compose.onNodeWithTag("week-event-accessible", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("event-preview").assertIsDisplayed()
        dismiss()

        compose.onNodeWithTag("week-task-chip-task", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("task-preview").assertIsDisplayed()
        dismiss()

        compose.onNodeWithTag(
            "holiday-clip-${holiday.date}-${holiday.name}",
            useUnmergedTree = true,
        ).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("holiday-preview").assertIsDisplayed()
    }

    @Test
    fun `task preview shows localized fields and tap keeps editor destination`() {
        val task = Task(
            id = "preview-task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = "alex",
            title = "A task title that is longer than its chip",
            description = null,
            priority = TaskPriority.HIGH,
            dueDate = day,
            status = TaskStatus.IN_PROGRESS,
            version = 1,
        )
        var opened: Task? = null
        content(tasks = listOf(task), onTaskClick = { opened = it })

        compose.onNodeWithTag("week-task-chip-${task.id}", useUnmergedTree = true)
            .performClick()
        compose.runOnIdle { assertEquals(task, opened) }

        opened = null
        compose.onNodeWithTag("week-task-chip-${task.id}", useUnmergedTree = true)
            .performTouchInput { longClick() }
        val preview = compose.onNodeWithTag("task-preview")
        preview.assertIsDisplayed()
        preview.assertTextContains(task.title)
        val expectedDate = day.format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US),
        )
        preview.assertTextContains("${compose.activity.getString(R.string.tasks_field_due_date)}: $expectedDate")
        preview.assertTextContains(
            "${compose.activity.getString(R.string.tasks_field_status)}: " +
                compose.activity.getString(R.string.tasks_filter_in_progress),
        )
        preview.assertTextContains(
            "${compose.activity.getString(R.string.tasks_field_priority)}: " +
                compose.activity.getString(R.string.tasks_priority_high),
        )
        preview.performClick()
        compose.runOnIdle { assertEquals(task, opened) }
    }

    @Test
    fun `holiday preview shows name date and jurisdiction while taps stay non actionable`() {
        val holiday = GermanPublicHoliday(day, "A regional holiday", setOf("BE", "BB"))
        var eventOpens = 0
        var taskOpens = 0
        content(
            holidays = listOf(holiday),
            onEventClick = { eventOpens++ },
            onTaskClick = { taskOpens++ },
        )
        val label = compose.onNodeWithTag(
            "holiday-clip-${holiday.date}-${holiday.name}",
            useUnmergedTree = true,
        )
        label.performTouchInput { click() }
        compose.onNodeWithTag("holiday-preview").assertDoesNotExist()

        label.performTouchInput { longClick() }
        val expectedDate = day.format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US),
        )
        val preview = compose.onNodeWithTag("holiday-preview")
        listOf(
            holiday.name,
            expectedDate,
            compose.activity.getString(
                R.string.calendar_holiday_applies_in,
                "Berlin, Brandenburg",
            ),
        ).forEach { text ->
            compose.onNode(
                hasText(text) and hasAnyAncestor(hasTestTag("holiday-preview")),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        }
        preview.performTouchInput { click() }
        preview.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, eventOpens)
            assertEquals(0, taskOpens)
        }
    }

    @Test
    fun `overflow entries preview events tasks and holidays and dismiss in front of dialog`() {
        val event = event(
            id = "overflow-event",
            title = "Overflow event",
            start = LocalTime.MIDNIGHT,
            end = LocalTime.MIDNIGHT,
            allDay = true,
        ).copy(endAt = day.plusDays(1).atStartOfDay(zone).toInstant())
        val holiday = GermanPublicHoliday(day, "Overflow holiday", setOf("BE"))
        val hiddenHoliday = holiday.copy(name = "Second overflow holiday")
        val task = Task(
            id = "overflow-task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = "alex",
            title = "Overflow task",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = day,
            status = TaskStatus.OPEN,
            version = 1,
        )
        val hiddenTask = task.copy(id = "second-overflow-task", title = "Second overflow task")
        var eventOpens = 0
        var taskOpens = 0
        content(
            events = listOf(event),
            tasks = listOf(task, hiddenTask),
            holidays = listOf(holiday, hiddenHoliday),
            onEventClick = { eventOpens++ },
            onTaskClick = { taskOpens++ },
        )

        compose.onNodeWithText("+1 more", useUnmergedTree = true).performClick()
        val dialogTitle = compose.onNodeWithText(day.toString(), useUnmergedTree = true)
        dialogTitle.assertIsDisplayed()
        lateinit var overflowDialog: Dialog
        compose.runOnIdle {
            overflowDialog = requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(overflowDialog.isShowing)
        }

        listOf(
            "overflow-event-${event.id}" to "event-preview",
            "overflow-task-${task.id}" to "task-preview",
            "overflow-holiday-${holiday.date}-${holiday.name}" to "holiday-preview",
        ).forEach { (rowTag, previewTag) ->
            compose.onNodeWithTag(rowTag, useUnmergedTree = true)
                .performTouchInput { longClick() }
            compose.onNodeWithTag(previewTag).assertIsDisplayed()
            dismiss()
            compose.onNodeWithTag(previewTag).assertDoesNotExist()
            dialogTitle.assertIsDisplayed()
        }

        compose.onNodeWithTag(
            "overflow-holiday-${holiday.date}-${holiday.name}",
            useUnmergedTree = true,
        ).performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(0, eventOpens)
            assertEquals(0, taskOpens)
        }
        dialogTitle.assertIsDisplayed()

        compose.onNodeWithTag("overflow-event-${event.id}", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals(1, eventOpens) }
        dialogTitle.assertIsDisplayed()
        compose.onNodeWithTag("overflow-task-${task.id}", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals(1, taskOpens) }
        dialogTitle.assertIsDisplayed()

        compose.onNodeWithTag("overflow-task-${task.id}", useUnmergedTree = true)
            .performTouchInput { longClick() }
        compose.onNodeWithTag("task-preview").assertIsDisplayed()
        compose.runOnIdle {
            val previewDialog = requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(previewDialog !== overflowDialog)
            previewDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            previewDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        compose.onNodeWithTag("task-preview").assertDoesNotExist()
        dialogTitle.assertIsDisplayed()
        compose.runOnIdle {
            overflowDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            overflowDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        dialogTitle.assertDoesNotExist()
    }

    @Test
    fun `overflow entries expose distinct localized item type icons without visible labels`() {
        val event = event(
            id = "typed-event",
            title = "Typed event",
            start = LocalTime.MIDNIGHT,
            end = LocalTime.MIDNIGHT,
            allDay = true,
        ).copy(endAt = day.plusDays(1).atStartOfDay(zone).toInstant())
        val holiday = GermanPublicHoliday(day, "Typed holiday", setOf("BE"))
        val task = Task(
            id = "typed-task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = "alex",
            title = "Typed task",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = day,
            status = TaskStatus.OPEN,
            version = 1,
        )
        content(
            events = listOf(event),
            tasks = listOf(
                task,
                task.copy(id = "typed-task-2", title = "Second typed task"),
                task.copy(id = "typed-task-3", title = "Third typed task"),
            ),
            holidays = listOf(holiday),
        )

        compose.onNodeWithText("+1 more", useUnmergedTree = true).performClick()
        listOf(
            "overflow-event-${event.id}" to R.string.calendar_item_type_event,
            "overflow-holiday-${holiday.date}-${holiday.name}" to
                R.string.calendar_item_type_public_holiday,
            "overflow-task-${task.id}" to R.string.calendar_item_type_task,
        ).forEach { (tag, descriptionResource) ->
            val description = compose.activity.getString(descriptionResource)
            compose.onNodeWithTag("$tag-icon", useUnmergedTree = true)
                .assertIsDisplayed()
                .assertContentDescriptionEquals(description)
            compose.onAllNodesWithText(description, useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun `event detail return restores the overflow day and scroll position`() {
        val events = (1..10).map { index ->
            event(
                id = "navigation-event-$index",
                title = "Navigation event $index",
                start = LocalTime.MIDNIGHT,
                end = LocalTime.MIDNIGHT,
                allDay = true,
            ).copy(endAt = day.plusDays(1).atStartOfDay(zone).toInstant())
        }
        compose.setContent {
            MaterialTheme {
                val controller = rememberNavController()
                NavHost(controller, startDestination = "calendar") {
                    composable("calendar") {
                        WeekView(
                            currentDate = day,
                            eventsLoader = { events },
                            tasks = emptyList(),
                            calendarsById = mapOf("family" to calendar),
                            fallbackColor = MaterialTheme.colorScheme.primary,
                            onWeekChanged = {},
                            onEventClick = { controller.navigate("event-detail") },
                            onTaskClick = {},
                            onCreateAt = { _, _ -> },
                        )
                    }
                    composable("event-detail") {
                        TextButton(onClick = { controller.popBackStack() }) {
                            androidx.compose.material3.Text("Return from event details")
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("+7 more", useUnmergedTree = true).performClick()
        val target = compose.onNodeWithTag(
            "overflow-event-navigation-event-9",
            useUnmergedTree = true,
        )
        target.performScrollTo()
        val topBeforeNavigation = target.fetchSemanticsNode().boundsInRoot.top
        target.performClick()
        compose.onNodeWithText("Return from event details").performClick()

        compose.onNodeWithText(day.toString(), useUnmergedTree = true).assertIsDisplayed()
        target.assertIsDisplayed()
        assertTrue(
            "overflow scroll position should survive event navigation",
            kotlin.math.abs(target.fetchSemanticsNode().boundsInRoot.top - topBeforeNavigation) < 1f,
        )
    }

    @Test
    fun `task editor close paths restore the overflow day and scroll position`() {
        val tasks = (1..10).map { index ->
            Task(
                id = "navigation-task-$index",
                calendarId = "family",
                createdBy = "alex",
                assignedTo = "alex",
                title = "Navigation task $index",
                description = null,
                priority = TaskPriority.MEDIUM,
                dueDate = day,
                status = TaskStatus.OPEN,
                version = 1,
            )
        }
        compose.setContent {
            MaterialTheme {
                var editingTask by remember { mutableStateOf<Task?>(null) }
                Box(Modifier.fillMaxSize()) {
                    WeekView(
                        currentDate = day,
                        eventsLoader = { emptyList() },
                        tasks = tasks,
                        calendarsById = mapOf("family" to calendar),
                        fallbackColor = MaterialTheme.colorScheme.primary,
                        onWeekChanged = {},
                        onEventClick = {},
                        onTaskClick = { editingTask = it },
                        onCreateAt = { _, _ -> },
                    )
                    editingTask?.let {
                        AlertDialog(
                            onDismissRequest = { editingTask = null },
                            title = { androidx.compose.material3.Text("Task editor") },
                            confirmButton = {
                                TextButton(onClick = { editingTask = null }) {
                                    androidx.compose.material3.Text("Save task")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { editingTask = null }) {
                                    androidx.compose.material3.Text("Cancel task")
                                }
                            },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("+7 more", useUnmergedTree = true).performClick()
        val target = compose.onNodeWithTag(
            "overflow-task-navigation-task-9",
            useUnmergedTree = true,
        )
        target.performScrollTo()
        val initialTop = target.fetchSemanticsNode().boundsInRoot.top
        target.performClick()
        compose.onNodeWithText("Cancel task").performClick()
        assertOverflowScrollRestored(target, initialTop)

        target.performClick()
        compose.onNodeWithText("Save task").performClick()
        assertOverflowScrollRestored(target, initialTop)

        target.performClick()
        compose.runOnIdle {
            val taskDialog = requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(taskDialog.isShowing)
            taskDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            taskDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        compose.onNodeWithText("Task editor").assertDoesNotExist()
        assertOverflowScrollRestored(target, initialTop)
    }

    @Test
    fun `timed and all-day preview labels preserve the occurrence`() {
        val timed = event(
            "timed-label",
            "Timed",
            LocalTime.of(9, 15),
            LocalTime.of(10, 45),
        )
        val date = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US))
        assertEquals("$date, 09:15 – 10:45", eventPreviewDateTimeLabel(timed, zone, Locale.US, "All-day"))

        val allDay = timed.copy(
            id = "all-day-label",
            allDay = true,
            startAt = day.atStartOfDay(zone).toInstant(),
            endAt = day.plusDays(1).atStartOfDay(zone).toInstant(),
        )
        assertEquals("$date · All-day", eventPreviewDateTimeLabel(allDay, zone, Locale.US, "All-day"))
    }

    private fun content(
        events: List<Event> = emptyList(),
        tasks: List<Task> = emptyList(),
        holidays: List<GermanPublicHoliday> = emptyList(),
        onEventClick: (Event) -> Unit = {},
        onTaskClick: (Task) -> Unit = {},
        onCreateAt: (LocalDate, LocalTime) -> Unit = { _, _ -> },
    ) {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().testTag("preview-week-root")) {
                    WeekView(
                        currentDate = day,
                        eventsLoader = { events },
                        tasks = tasks,
                        calendarsById = mapOf("family" to calendar),
                        fallbackColor = MaterialTheme.colorScheme.primary,
                        onWeekChanged = {},
                        onEventClick = onEventClick,
                        onTaskClick = onTaskClick,
                        onCreateAt = onCreateAt,
                        holidays = holidays,
                    )
                }
            }
        }
    }

    private fun dismiss() {
        compose.onNodeWithTag("event-preview-scrim").performTouchInput { click(Offset(1f, 1f)) }
    }

    private fun assertOverflowScrollRestored(
        target: androidx.compose.ui.test.SemanticsNodeInteraction,
        expectedTop: Float,
    ) {
        compose.onNodeWithText(day.toString(), useUnmergedTree = true).assertIsDisplayed()
        target.assertIsDisplayed()
        assertTrue(
            "overflow scroll position should survive closing the task editor",
            kotlin.math.abs(target.fetchSemanticsNode().boundsInRoot.top - expectedTop) < 1f,
        )
    }

    private fun event(
        id: String,
        title: String,
        start: LocalTime,
        end: LocalTime,
        allDay: Boolean = false,
        location: String? = null,
        recurrenceRule: String? = null,
    ) = Event(
        id = id,
        calendarId = "family",
        createdBy = "alex",
        title = title,
        description = null,
        startAt = day.atTime(start).atZone(zone).toInstant(),
        endAt = day.atTime(end).atZone(zone).toInstant(),
        allDay = allDay,
        location = location,
        recurrenceRule = recurrenceRule,
        status = EventStatus.CONFIRMED,
        version = 1,
        syncedAt = null,
        isDirty = false,
    )
}
