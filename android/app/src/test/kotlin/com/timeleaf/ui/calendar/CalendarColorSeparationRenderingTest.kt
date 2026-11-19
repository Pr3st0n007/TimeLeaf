package com.timeleaf.ui.calendar

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.core.graphics.createBitmap
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.ui.theme.TimeLeafTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class CalendarColorSeparationRenderingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dayColors360Light() = verifyDayColors(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun dayColors360Dark() = verifyDayColors(true, 360, 800, 1f)

    @Test
    fun dayColors360LightLargeText() = verifyDayColors(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun dayColors360DarkLargeText() = verifyDayColors(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun dayColors480Light() = verifyDayColors(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun dayColors480Dark() = verifyDayColors(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun dayColors480LightLargeText() = verifyDayColors(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun dayColors480DarkLargeText() = verifyDayColors(true, 480, 900, 1.3f)

    @Test
    fun monthDayAgendaKeepsCalendarAndEventColorsSeparate() {
        val fixture = fixture()
        composeContent(false, 1f) {
            DayEventsSheet(
                date = fixture.date,
                events = fixture.events,
                tasks = emptyList(),
                calendarsById = fixture.calendars,
                fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                attendeeSummaries = emptyMap(),
                onDismiss = {},
                onEventClick = {},
                onEditEvent = {},
                onTaskClick = {},
                onAddEvent = {},
            )
        }

        assertSeparatedMarkers("custom")
        assertSeparatedMarkers("same")
        compose.onNodeWithContentDescription("Long custom-colour planning event, Family calendar")
            .assertIsDisplayed()
    }

    private fun verifyDayColors(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val fixture = fixture()
        composeContent(dark, fontScale) {
            DayView(
                currentDate = fixture.date,
                events = fixture.events,
                tasks = emptyList(),
                calendarsById = fixture.calendars,
                fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                onEventClick = {},
            )
        }

        assertSeparatedMarkers("custom")
        assertSeparatedMarkers("transparent")
        assertSeparatedMarkers("same")
        compose.onAllNodesWithTag("event-label-color-none").assertCountEquals(0)
        fixture.events.forEach { event ->
            compose.onNodeWithText(event.title, useUnmergedTree = true).assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Long custom-colour planning event, Family calendar")
            .assertIsDisplayed()
        screenshot("calendar-color-separation", dark, width, height, fontScale)
    }

    private fun assertSeparatedMarkers(eventId: String) {
        val calendar = compose.onNodeWithTag("event-calendar-color-$eventId", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        val label = compose.onNodeWithTag("event-label-color-$eventId", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        assertDpWidth("calendar marker", calendar)
        assertDpWidth("event marker", label)
        assertEquals("Marker gap", 2f, label.left - calendar.right, 0.2f)
        assertEquals("Markers share the same vertical span", calendar.top, label.top, 0.2f)
        assertEquals("Markers share the same height", calendar.height, label.height, 0.2f)
    }

    private fun assertDpWidth(name: String, bounds: Rect) {
        assertEquals("$name is 4dp wide", 4f, bounds.width, 0.2f)
    }

    private fun composeContent(dark: Boolean, fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                TimeLeafTheme(darkTheme = dark) {
                    Surface(modifier = Modifier.fillMaxSize().testTag("color-render-root")) {
                        content()
                    }
                }
            }
        }
    }

    private fun screenshot(surface: String, dark: Boolean, width: Int, height: Int, fontScale: Float) {
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            bitmap = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        assertEquals(width, bitmap.width)
        assertEquals(height, bitmap.height)
        val theme = if (dark) "dark" else "light"
        val output = File("build/reports/design/$surface-${width}x$height-$theme-font$fontScale.png")
        assertTrue(output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use { stream ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private fun fixture(): Fixture {
        val date = LocalDate.of(2026, 10, 17)
        val start = date.atTime(9, 0).atZone(ZoneId.of("UTC")).toInstant()
        fun event(id: String, title: String, color: String?, allDay: Boolean = false) = Event(
            id = id,
            calendarId = "family",
            createdBy = "alex",
            title = title,
            description = null,
            startAt = start,
            endAt = start.plusSeconds(3_600),
            allDay = allDay,
            location = null,
            labelColor = color,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
        val events = listOf(
            event("custom", "Long custom-colour planning event", "#E74C3C"),
            event("transparent", "Transparent colour", "#E74C3C00"),
            event("same", "Identical colours", "#368F6A", allDay = true),
            event("none", "Calendar colour only", null),
        )
        val calendar = CalendarEntity(
            "family",
            "alex",
            "Family calendar",
            "#368F6A",
            null,
            false,
            null,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
        return Fixture(date, events, mapOf(calendar.id to calendar))
    }

    private data class Fixture(
        val date: LocalDate,
        val events: List<Event>,
        val calendars: Map<String, CalendarEntity>,
    )
}
