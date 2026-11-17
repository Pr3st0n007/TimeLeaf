package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.timeleaf.domain.model.GermanPublicHoliday
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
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

    private val holiday = GermanPublicHoliday(LocalDate.of(2026, 4, 3), "Karfreitag")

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
}
