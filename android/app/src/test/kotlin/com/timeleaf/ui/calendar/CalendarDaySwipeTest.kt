package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class CalendarDaySwipeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `left and right swipes move exactly one day and keep data and actions synchronized`() {
        val zone = ZoneId.of("UTC")
        val date = LocalDate.of(2026, 10, 17)
        val selected = mutableStateOf(date)
        val clickedEvents = mutableListOf<String>()
        val clickedTasks = mutableListOf<String>()
        val holiday = GermanPublicHoliday(date.plusDays(1), "Follow-up holiday", setOf("TH"))
        val events = (-1..2).flatMap { offset ->
            listOf(event("event-$offset", "Event ${date.plusDays(offset.toLong())}", date.plusDays(offset.toLong()), zone))
        }
        val task = task(date)

        compose.setContent {
            MaterialTheme {
                DayView(
                    currentDate = selected.value,
                    events = events,
                    tasks = listOf(task),
                    calendarsById = calendarMap(),
                    fallbackColor = Color.Blue,
                    onEventClick = { clickedEvents += it.id },
                    onTaskClick = { clickedTasks += it.id },
                    onDateChange = { selected.value = it },
                    holidays = listOf(holiday).filter { it.date == selected.value },
                )
            }
        }

        compose.onNodeWithTag("event-card-event-0").performClick()
        compose.onNodeWithText("Current task").performClick()
        compose.runOnIdle {
            assertEquals(listOf("event-0"), clickedEvents)
            assertEquals(listOf("task"), clickedTasks)
        }

        compose.onNodeWithTag("day-view-list").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(date.plusDays(1), selected.value) }
        compose.onNodeWithText("Event ${date.plusDays(1)}").assertIsDisplayed()
        compose.onNodeWithText("Follow-up holiday").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("A swipe must not trigger the event click action", listOf("event-0"), clickedEvents)
        }

        compose.onNodeWithTag("day-view-list").performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(date, selected.value) }
        compose.onNodeWithText("Event $date").assertIsDisplayed()
        compose.onNodeWithText("Current task").assertIsDisplayed()
    }

    @Test
    fun `empty day remains swipeable and vertical scrolling is not interpreted as date navigation`() {
        val date = LocalDate.of(2026, 10, 17)
        val selected = mutableStateOf(date)
        val events = (0..2).flatMap { offset ->
            (0 until 18).map { index ->
                event(
                    "day-$offset-event-$index",
                    "Day $offset event ${index.toString().padStart(2, '0')}",
                    date.plusDays(offset.toLong()),
                    ZoneId.of("UTC"),
                )
            }
        }
        lateinit var scrollPosition: () -> Pair<Int, Int>

        compose.setContent {
            var selectedDate by remember { selected }
            val listState = rememberLazyListState()
            scrollPosition = {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
            MaterialTheme {
                DayView(
                    currentDate = selectedDate,
                    events = events,
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = Color.Blue,
                    onEventClick = {},
                    onDateChange = { selected.value = it },
                    listState = listState,
                )
            }
        }

        compose.onNodeWithTag("day-view-list").performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertTrue("Vertical scrolling moves the agenda", scrollPosition().first > 0)
            assertEquals("Vertical scrolling does not change the date", date, selected.value)
        }
        var beforeDateChange = 0 to 0
        compose.runOnIdle { beforeDateChange = scrollPosition() }

        compose.onNodeWithTag("day-view-list").performTouchInput { swipeLeft() }
        compose.runOnIdle {
            assertEquals(date.plusDays(1), selected.value)
            assertEquals("Date changes carry the shared vertical scroll position", beforeDateChange, scrollPosition())
        }

        compose.onNodeWithTag("day-view-list").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(date.plusDays(2), selected.value) }
        compose.onNodeWithTag("day-view-list").performTouchInput { swipeLeft() }
        compose.runOnIdle {
            assertEquals(date.plusDays(3), selected.value)
        }
        compose.onNodeWithText("No events or tasks on this day").assertIsDisplayed()
        compose.onNodeWithTag("day-view-list").performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(date.plusDays(2), selected.value) }
    }

    @Test
    fun `swipes stop at representable date boundaries`() {
        assertNull(adjacentDayForHorizontalSwipe(LocalDate.MAX, -1f))
        assertNull(adjacentDayForHorizontalSwipe(LocalDate.MIN, 1f))

        val selected = mutableStateOf(LocalDate.MAX)
        compose.setContent {
            MaterialTheme {
                DayView(
                    currentDate = selected.value,
                    events = emptyList(),
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = Color.Blue,
                    onEventClick = {},
                    onDateChange = { selected.value = it },
                )
            }
        }
        compose.onNodeWithTag("day-view-list").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(LocalDate.MAX, selected.value) }
    }

    private fun event(id: String, title: String, date: LocalDate, zone: ZoneId): Event {
        val start = date.atTime(10, 0).atZone(zone).toInstant()
        return Event(
            id = id,
            calendarId = "family",
            createdBy = "alex",
            title = title,
            description = null,
            startAt = start,
            endAt = start.plusSeconds(3_600),
            allDay = false,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
    }

    private fun task(date: LocalDate) = Task(
        id = "task",
        calendarId = "family",
        createdBy = "alex",
        assignedTo = "alex",
        title = "Current task",
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = date,
        status = TaskStatus.OPEN,
        version = 1,
    )

    private fun calendarMap() = mapOf(
        "family" to CalendarEntity(
            "family",
            "alex",
            "Family",
            "#368F6A",
            null,
            false,
            null,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        ),
    )
}
