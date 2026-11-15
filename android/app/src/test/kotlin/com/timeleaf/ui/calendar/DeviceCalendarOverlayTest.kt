package com.timeleaf.ui.calendar

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.R
import com.timeleaf.data.devicecal.DeviceCalendarEvent
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.theme.TimeLeafTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DeviceCalendarOverlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `device event pill identifies read-only source and formats an all-day date`() {
        val event = DeviceCalendarEvent(
            eventId = 12L,
            calendarId = "calendar-3",
            title = "Family celebration",
            location = null,
            startAt = Instant.parse("2026-03-10T00:00:00Z"),
            endAt = Instant.parse("2026-03-11T00:00:00Z"),
            allDay = true,
        )
        val locale = compose.activity.resources.configuration.locales[0]
        val date = event.startAt.atZone(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        val allDayLabel = ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(R.string.event_all_day)

        compose.setContent {
            TimeLeafTheme { DeviceEventPill(event) }
        }

        compose.onNodeWithText("Family celebration").assertIsDisplayed()
        compose.onNodeWithText(
            ApplicationProvider.getApplicationContext<android.content.Context>()
                .getString(R.string.device_cal_event_badge),
        ).assertIsDisplayed()
        compose.onNodeWithText("$date · $allDayLabel").assertIsDisplayed()
        compose.onNodeWithContentDescription(
            ApplicationProvider.getApplicationContext<android.content.Context>()
                .getString(R.string.device_cal_event_badge_cd),
        ).assertIsDisplayed()
    }

    @Test
    fun `all-day date stays in UTC when display timezone is west of UTC`() {
        val event = DeviceCalendarEvent(
            eventId = 13L,
            calendarId = "calendar-3",
            title = "All-day appointment",
            location = null,
            startAt = Instant.parse("2026-03-10T00:00:00Z"),
            endAt = Instant.parse("2026-03-11T00:00:00Z"),
            allDay = true,
        )
        val locale = compose.activity.resources.configuration.locales[0]
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val utcDate = event.startAt.atZone(ZoneId.of("UTC")).format(formatter)
        val previousDate = event.startAt.atZone(ZoneId.of("America/Los_Angeles")).format(formatter)
        val allDayLabel = compose.activity.getString(R.string.event_all_day)

        compose.setContent {
            CompositionLocalProvider(
                LocalUserPreferences provides UserFormatPrefs.DEFAULT.copy(
                    timezone = "America/Los_Angeles",
                    useDeviceTimezone = false,
                ),
            ) {
                TimeLeafTheme { DeviceEventPill(event) }
            }
        }

        compose.onNodeWithText("$utcDate · $allDayLabel").assertIsDisplayed()
        compose.onNodeWithText("$previousDate · $allDayLabel").assertDoesNotExist()
    }
}
