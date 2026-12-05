package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.platform.testTag
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarWeekPagerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `prepared neighbouring entries are visible while swiping before the week settles`() {
        val zone = ZoneId.of("UTC")
        val currentWeek = LocalDate.of(2026, 10, 19)
        val selectedDate = mutableStateOf(currentWeek)
        val events = listOf(
            event("next-event", "Next week event", currentWeek.plusDays(8), zone),
            event("current-event", "Current week event", currentWeek.plusDays(1), zone),
        )
        val tasks = listOf(task(currentWeek.plusDays(9)))
        val settledWeeks = mutableListOf<LocalDate>()

        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().testTag("week-view")) {
                    WeekView(
                        currentDate = selectedDate.value,
                        eventsLoader = { weekStart ->
                            eventsOverlappingWeek(events, weekStart, zone)
                        },
                        tasks = tasks,
                        calendarsById = emptyMap(),
                        fallbackColor = MaterialTheme.colorScheme.primary,
                        onWeekChanged = {
                            settledWeeks += it
                            selectedDate.value = it
                        },
                        onEventClick = {},
                        onTaskClick = {},
                        onCreateAt = { _, _ -> },
                    )
                }
            }
        }

        compose.onNodeWithText("Current week event", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { settledWeeks.clear() }
        compose.onNodeWithTag("week-view").performTouchInput {
            down(Offset(width * 0.9f, center.y))
            moveBy(Offset(-width * 0.8f, 0f))
        }

        compose.onNodeWithText("Next week event", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("week-task-chip-next-task")
            .assertIsDisplayed().assert(hasText("Next week task", substring = true))
        compose.runOnIdle {
            assertEquals("The week has not settled yet", emptyList<LocalDate>(), settledWeeks)
        }

        compose.onNodeWithTag("week-view").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(currentWeek.plusWeeks(1)), settledWeeks) }
        compose.onNodeWithText("Next week event", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("week-task-chip-next-task")
            .assertIsDisplayed().assert(hasText("Next week task", substring = true))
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
        id = "next-task",
        calendarId = "family",
        createdBy = "alex",
        assignedTo = "alex",
        title = "Next week task",
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = date,
        status = TaskStatus.OPEN,
        version = 1,
    )
}
