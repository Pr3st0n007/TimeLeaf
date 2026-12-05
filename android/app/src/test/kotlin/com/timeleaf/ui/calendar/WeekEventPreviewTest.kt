package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import com.timeleaf.R
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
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
    fun `TalkBack preview action opens preview and task chips do not support it`() {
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
        content(events = listOf(event), tasks = listOf(task))

        compose.onNodeWithTag("week-event-accessible", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("event-preview").assertIsDisplayed()
        dismiss()

        compose.onNodeWithTag("week-task-chip-task", useUnmergedTree = true)
            .performTouchInput { longClick() }
        compose.onNodeWithTag("event-preview").assertDoesNotExist()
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
        events: List<Event>,
        tasks: List<Task> = emptyList(),
        onEventClick: (Event) -> Unit = {},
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
                        onTaskClick = {},
                        onCreateAt = onCreateAt,
                    )
                }
            }
        }
    }

    private fun dismiss() {
        compose.onNodeWithTag("event-preview-scrim").performTouchInput { click(Offset(1f, 1f)) }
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
