package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.ui.settings.LocalUserPreferences
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class CalendarMonthPagerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `neighbouring month shows its own entries while it is swiped in`() {
        val month = YearMonth.of(2026, 10)
        val nextMonth = month.plusMonths(1)
        // The first Monday sits in the leftmost column, which enters the screen first.
        val nextMonthDay = nextMonth.atDay(1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY))
        val settled = mutableListOf<YearMonth>()
        compose.setContent {
            val zone = LocalUserPreferences.current.displayZone()
            val events = remember(zone) {
                listOf(
                    event("october", "October lunch", month.atDay(20), zone),
                    event("november", "November lunch", nextMonthDay, zone),
                )
            }
            var selectedDate by remember { mutableStateOf(month.atDay(1)) }
            MaterialTheme {
                CalendarMonthPager(
                    selectedDate = selectedDate,
                    zone = zone,
                    events = events,
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onMonthSettled = {
                        settled += it
                        selectedDate = it.atDay(1)
                    },
                    onDateClick = {},
                    modifier = Modifier.fillMaxSize().testTag("month-pager"),
                )
            }
        }

        compose.onNodeWithText("October lunch", useUnmergedTree = true).assertIsDisplayed()
        // The neighboring month is composed with its own entries but is not yet visible.
        compose.onNodeWithText("November lunch", useUnmergedTree = true).assertIsNotDisplayed()

        compose.onNodeWithTag("month-pager").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.6f, 0f))
        }
        compose.onNodeWithText("November lunch", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertTrue("The month must not settle mid-swipe", settled.isEmpty()) }

        compose.onNodeWithTag("month-pager").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(nextMonth), settled) }
        compose.onNodeWithText("November lunch", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `weekly occurrences stay on their own grids across consecutive future months`() {
        val june = YearMonth.of(2026, 6)
        val july = june.plusMonths(1)
        val august = july.plusMonths(1)
        compose.setContent {
            val zone = LocalUserPreferences.current.displayZone()
            val events = remember(zone) {
                listOf(
                    event("weekly", "June weekly", june.atDay(11), zone),
                    event("weekly", "July weekly", july.atDay(9), zone),
                    event("weekly", "August weekly", august.atDay(13), zone),
                    event("single", "July single", july.atDay(15), zone),
                )
            }
            var selectedDate by remember { mutableStateOf(june.atDay(1)) }
            MaterialTheme {
                CalendarMonthPager(
                    selectedDate = selectedDate,
                    zone = zone,
                    events = events,
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onMonthSettled = { selectedDate = it.atDay(1) },
                    onDateClick = {},
                    modifier = Modifier.fillMaxSize().testTag("month-pager"),
                )
            }
        }

        compose.onNodeWithText("June weekly", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("month-pager").performTouchInput { swipeLeft() }
        compose.onNodeWithText("July weekly", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("July single", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("June weekly", useUnmergedTree = true).assertIsNotDisplayed()
        compose.onNodeWithTag("month-pager").performTouchInput { swipeLeft() }
        compose.onNodeWithText("August weekly", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("July weekly", useUnmergedTree = true).assertIsNotDisplayed()
    }

    private fun event(id: String, title: String, day: LocalDate, zone: ZoneId): Event {
        val start = day.atTime(12, 0).atZone(zone).toInstant()
        return Event(
            id = id, calendarId = "family", createdBy = "alex", title = title,
            description = null, startAt = start, endAt = start.plusSeconds(3600),
            allDay = false, location = null, recurrenceRule = null,
            status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false,
        )
    }
}
