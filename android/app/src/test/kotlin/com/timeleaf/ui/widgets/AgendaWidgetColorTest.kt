package com.timeleaf.ui.widgets

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AgendaWidgetColorTest {
    @Test
    fun `agenda color provider preserves opaque and alpha colors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(0xFFE74C3C.toInt(), agendaEventColorProvider("#E74C3C").getColor(context).toArgb())
        assertEquals(0x80FF0000.toInt(), agendaEventColorProvider("#FF000080").getColor(context).toArgb())
        assertEquals(0x00FF0000, agendaEventColorProvider("#FF000000").getColor(context).toArgb())
    }

    @Test
    @Config(qualifiers = "night")
    fun `agenda color provider preserves opaque and alpha colors at night`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(0xFFE74C3C.toInt(), agendaEventColorProvider("#E74C3C").getColor(context).toArgb())
        assertEquals(0x80FF0000.toInt(), agendaEventColorProvider("#FF000080").getColor(context).toArgb())
    }

    @Test
    fun `agenda widget preserves separate colors and calendar visibility with session guard`() {
        val date = Instant.parse("2026-10-17T10:00:00Z").atZone(ZoneId.of("UTC"))
        val event = AgendaEvent(
            id = "event",
            title = "Family event",
            startAt = date,
            endAt = date.plusHours(1),
            location = null,
            calendarColor = "#00FF00",
            labelColor = "#FF000080",
            calendarName = "Family",
        )

        assertEquals(event, agendaEventsForSession(true, listOf(event)).single())
        assertTrue(agendaEventsForSession(false, listOf(event)).isEmpty())
    }
}