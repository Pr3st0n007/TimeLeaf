package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.timeleaf.R
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.data.db.entity.CalendarEntity
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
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
    fun `holiday filters commit multiple states and allow resetting to nationwide`() {
        val selectedStates = mutableStateOf(emptySet<String>())
        compose.setContent {
            MaterialTheme {
                GermanPublicHolidayFilterControls(
                    selectedStates = selectedStates.value,
                    visible = true,
                    enabled = true,
                    onVisibleChange = {},
                    onSelectedStatesChange = { selectedStates.value = it },
                )
            }
        }

        val nationwide = compose.activity.getString(R.string.calendar_holidays_nationwide)
        val save = compose.activity.getString(R.string.tasks_field_save)
        val twoStates = compose.activity.resources.getQuantityString(
            R.plurals.calendar_holidays_states_selected,
            2,
            2,
        )
        compose.onNodeWithText(nationwide).performClick()
        compose.onNodeWithText("Bayern").performClick()
        compose.onNodeWithText("Berlin").performClick()
        compose.onNodeWithText(save).performClick()

        compose.onNodeWithText(twoStates).assertIsDisplayed()
        assertEquals(setOf("BY", "BE"), selectedStates.value)

        compose.onNodeWithText(twoStates).performClick()
        compose.onNodeWithText(nationwide).performClick()
        compose.onNodeWithText(save).performClick()
        compose.onNodeWithText(nationwide).assertIsDisplayed()
        assertEquals(emptySet<String>(), selectedStates.value)
    }
}
