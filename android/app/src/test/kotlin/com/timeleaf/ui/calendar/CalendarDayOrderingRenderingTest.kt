package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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
class CalendarDayOrderingRenderingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val date = LocalDate.of(2026, 6, 15)

    @Test
    fun `month day sheet keeps deterministic event order across input permutations`() {
        val displayedEvents = mutableStateOf(orderingCases().first())

        compose.setContent {
            MaterialTheme {
                DayEventsSheet(
                    date = date,
                    events = displayedEvents.value,
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = Color.Blue,
                    attendeeSummaries = emptyMap(),
                    onDismiss = {},
                    onEventClick = {},
                    onEditEvent = {},
                    onTaskClick = {},
                    onAddEvent = {},
                )
            }
        }

        assertEveryPermutation(displayedEvents)
    }

    @Test
    fun `standalone day view keeps deterministic event order across input permutations`() {
        val displayedEvents = mutableStateOf(orderingCases().first())

        compose.setContent {
            MaterialTheme {
                DayView(
                    currentDate = date,
                    events = displayedEvents.value,
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = Color.Blue,
                    onEventClick = {},
                )
            }
        }

        assertEveryPermutation(displayedEvents)
    }

    private fun assertEveryPermutation(displayedEvents: MutableState<List<Event>>) {
        orderingCases().forEach { permutation ->
            compose.runOnIdle { displayedEvents.value = permutation }
            val renderedIds = expectedOrderIds.sortedBy { eventId ->
                compose.onNodeWithTag("event-card-$eventId", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .top
            }
            assertEquals(expectedOrderIds, renderedIds)
        }
    }

    private fun orderingCases(): List<List<Event>> {
        val pinned = event("pinned", startAt = time(11, 0), endAt = time(12, 0), pinned = true, title = "Zulu")
        val earliest = event("earliest", startAt = time(8, 0), endAt = time(9, 0), title = "Zulu")
        val shorter = event("shorter", startAt = time(9, 0), endAt = time(9, 30), title = "Zulu")
        val alphaA = event("a-id", startAt = time(9, 0), endAt = time(10, 0), title = "alpha")
        val alphaB = event("b-id", startAt = time(9, 0), endAt = time(10, 0), title = "Alpha")
        val events = listOf(pinned, earliest, shorter, alphaA, alphaB)
        return listOf(
            events,
            events.reversed(),
            listOf(alphaB, shorter, pinned, earliest, alphaA),
        )
    }

    private fun event(
        id: String,
        startAt: Instant,
        endAt: Instant,
        pinned: Boolean = false,
        title: String,
    ) = Event(
        id = id,
        calendarId = "calendar",
        createdBy = "user",
        title = title,
        description = null,
        startAt = startAt,
        endAt = endAt,
        allDay = false,
        location = null,
        recurrenceRule = null,
        pinned = pinned,
        status = EventStatus.CONFIRMED,
        version = 1,
        syncedAt = null,
        isDirty = false,
    )

    private fun time(hour: Int, minute: Int): Instant =
        date.atTime(hour, minute).atZone(ZoneOffset.UTC).toInstant()

    private companion object {
        val expectedOrderIds = listOf("pinned", "earliest", "shorter", "a-id", "b-id")
    }
}
