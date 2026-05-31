package com.timeleaf.data.devicecal

import android.database.MatrixCursor
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.devicecal.DeviceCalendarImporter
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33]) // Robolectric ships no SDK 35 jar yet; pin to a supported level.
class DeviceCalendarImporterTest {

    private val importer = DeviceCalendarImporter(ApplicationProvider.getApplicationContext())

    // --- Calendar mapping -------------------------------------------------

    @Test
    fun `mapCursorToCalendars extracts id displayName account and color`() {
        val cursor = MatrixCursor(arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
        )).apply {
            addRow(arrayOf<Any?>(1L, "Familie", "anna@example.com", 0xFF2EBD6B.toInt()))
            addRow(arrayOf<Any?>(2L, "Arbeit", "anna@work.com", null))
            addRow(arrayOf<Any?>(3L, null, "anna@example.com", 0)) // null display name → skipped
        }

        val out = importer.mapCursorToCalendars(cursor)

        assertEquals(2, out.size)
        assertEquals("1", out[0].id)
        assertEquals("Familie", out[0].displayName)
        assertEquals("anna@example.com", out[0].accountName)
        assertEquals(0xFF2EBD6B.toInt(), out[0].color)
        assertEquals("2", out[1].id)
        assertEquals(0, out[1].color) // null color → 0
    }

    // --- Event mapping ----------------------------------------------------

    @Test
    fun `mapCursorToEvents maps BEGIN END title location and allDay`() {
        val begin = Instant.parse("2026-05-29T10:00:00Z").toEpochMilli()
        val end = Instant.parse("2026-05-29T11:00:00Z").toEpochMilli()
        val cursor = instanceCursor().apply {
            addRow(arrayOf<Any?>(42L, 1L, "Standup", "Berlin", begin, end, 0))
            addRow(arrayOf<Any?>(43L, 1L, "Geburtstag", null, begin, end + 86_400_000L, 1))
        }

        val out = importer.mapCursorToEvents(cursor)

        assertEquals(2, out.size)
        assertEquals(42L, out[0].eventId)
        assertEquals("1", out[0].calendarId)
        assertEquals("Standup", out[0].title)
        assertEquals("Berlin", out[0].location)
        assertEquals(Instant.ofEpochMilli(begin), out[0].startAt)
        assertEquals(Instant.ofEpochMilli(end), out[0].endAt)
        assertEquals(false, out[0].allDay)
        assertEquals(true, out[1].allDay)
        assertNull(out[1].location)
    }

    @Test
    fun `mapCursorToEvents skips rows whose END is before BEGIN`() {
        val begin = Instant.parse("2026-05-29T10:00:00Z").toEpochMilli()
        val cursor = instanceCursor().apply {
            addRow(arrayOf<Any?>(1L, 1L, "bad", null, begin, begin - 1000L, 0))
            addRow(arrayOf<Any?>(2L, 1L, "good", null, begin, begin + 1000L, 0))
        }

        val out = importer.mapCursorToEvents(cursor)
        assertEquals(1, out.size)
        assertEquals(2L, out[0].eventId)
    }

    @Test
    fun `mapCursorToEvents preserves events spanning a day boundary`() {
        // 23:30 → 01:30 next day
        val begin = Instant.parse("2026-05-29T23:30:00Z")
        val end = begin.plus(2, ChronoUnit.HOURS)
        val cursor = instanceCursor().apply {
            addRow(arrayOf<Any?>(7L, 5L, "Late meeting", null, begin.toEpochMilli(), end.toEpochMilli(), 0))
        }

        val out = importer.mapCursorToEvents(cursor)

        assertEquals(1, out.size)
        assertEquals(begin, out[0].startAt)
        assertEquals(end, out[0].endAt)
        assertTrue(
            "event must remain a single record across the day boundary",
            out[0].startAt.toEpochMilli() < out[0].endAt.toEpochMilli(),
        )
        // Sanity: it does cross the midnight UTC of 2026-05-30.
        val midnight = Instant.parse("2026-05-30T00:00:00Z")
        assertTrue(out[0].startAt.isBefore(midnight) && out[0].endAt.isAfter(midnight))
    }

    @Test
    fun `mapCursorToEvents handles event spanning a week boundary`() {
        // Sunday 23:00 UTC → Monday 02:00 UTC straddles Mon-week-start.
        val begin = Instant.parse("2026-05-31T23:00:00Z")
        val end = Instant.parse("2026-06-01T02:00:00Z")
        val cursor = instanceCursor().apply {
            addRow(arrayOf<Any?>(9L, 1L, "Cross-week", null, begin.toEpochMilli(), end.toEpochMilli(), 0))
        }

        val out = importer.mapCursorToEvents(cursor)

        assertEquals(1, out.size)
        assertEquals(begin, out[0].startAt)
        assertEquals(end, out[0].endAt)
    }

    // --- Filter logic (selection-aware loadEvents wrapper) ----------------

    @Test
    fun `loadEvents returns empty when no calendar ids selected`() {
        // Selection-empty short-circuits before any provider call. Verifies the
        // user-facing "no calendars enabled" path never hits the platform.
        val out = importer.loadEvents(
            window = Instant.parse("2026-05-29T00:00:00Z")..Instant.parse("2026-05-30T00:00:00Z"),
            enabledCalendarIds = emptySet(),
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun `loadEvents returns empty without permission`() {
        // Robolectric grants no runtime permissions by default → hasPermission() == false.
        val out = importer.loadEvents(
            window = Instant.parse("2026-05-29T00:00:00Z")..Instant.parse("2026-05-30T00:00:00Z"),
            enabledCalendarIds = setOf("1", "2"),
        )
        assertTrue(out.isEmpty())
    }

    // --- Helpers ----------------------------------------------------------

    private fun instanceCursor(): MatrixCursor = MatrixCursor(arrayOf(
        CalendarContract.Instances.EVENT_ID,
        CalendarContract.Instances.CALENDAR_ID,
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.EVENT_LOCATION,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
    ))
}
