package com.timeleaf.ui.calendar

import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class CalendarEventOrderingTest {
    private val day = LocalDate.of(2026, 6, 15)
    private val start = day.atTime(9, 0).atZone(ZoneOffset.UTC).toInstant()
    private val end = day.atTime(10, 0).atZone(ZoneOffset.UTC).toInstant()

    @Test
    fun `list ordering applies every tie-breaker`() {
        val pinned = event("pinned", start.plusSeconds(7_200), end.plusSeconds(7_200), pinned = true, title = "Zulu")
        val earliest = event("earliest", start.minusSeconds(3_600), end.minusSeconds(3_600), title = "Zulu")
        val shortTitle = event("short-title", start, start.plusSeconds(1_800), title = "beta")
        val alphaSecondId = event("b-id", start, end, title = "Alpha")
        val alphaFirstId = event("a-id", start, end, title = "alpha")

        assertEquals(
            listOf("pinned", "earliest", "short-title", "a-id", "b-id"),
            orderCalendarEvents(
                listOf(alphaSecondId, earliest, pinned, alphaFirstId, shortTitle),
                Locale.ENGLISH,
            ).map { it.id },
        )
    }

    @Test
    fun `different input orders produce the same list`() {
        val events = listOf(
            event("c", start, end, title = "Same"),
            event("a", start, end, title = "same"),
            event("b", start, end, title = "SAME"),
        )
        val expected = listOf("a", "b", "c")
        val inputs = listOf(events, events.reversed(), listOf(events[1], events[2], events[0]))

        inputs.forEach { input ->
            assertEquals(expected, orderCalendarEvents(input, Locale.ENGLISH).map { it.id })
        }
    }

    @Test
    fun `recurring occurrence identity breaks otherwise exact ties`() {
        val earlyOccurrence = event(
            "series",
            start,
            end,
            title = "Moved occurrence",
            occurrenceStartAt = start.minusSeconds(86_400),
        )
        val lateOccurrence = earlyOccurrence.copy(
            occurrenceStartAt = start.minusSeconds(43_200),
        )

        assertEquals(
            listOf(
                calendarEventStableId(earlyOccurrence),
                calendarEventStableId(lateOccurrence),
            ),
            orderCalendarEvents(
                listOf(lateOccurrence, earlyOccurrence),
                Locale.ENGLISH,
            ).map(::calendarEventStableId),
        )
    }

    @Test
    fun `title ordering follows the app locale`() {
        val events = listOf(
            event("umlaut", start, end, title = "Äther"),
            event("z", start, end, title = "Zebra"),
        )

        assertEquals(
            listOf("umlaut", "z"),
            orderCalendarEvents(events, Locale.GERMAN).map { it.id },
        )
        assertEquals(
            listOf("z", "umlaut"),
            orderCalendarEvents(events, Locale.forLanguageTag("sv")).map { it.id },
        )
    }

    @Test
    fun `multi-day lists compare actual timestamps`() {
        val earlierStart = event(
            "earlier-start",
            day.minusDays(1).atTime(22, 0).atZone(ZoneOffset.UTC).toInstant(),
            day.atTime(8, 0).atZone(ZoneOffset.UTC).toInstant(),
        )
        val laterStart = event(
            "later-start",
            day.minusDays(1).atTime(23, 0).atZone(ZoneOffset.UTC).toInstant(),
            day.atTime(7, 0).atZone(ZoneOffset.UTC).toInstant(),
        )
        val sameStartLong = laterStart.copy(
            id = "same-start-long",
            endAt = day.plusDays(1).atTime(7, 0).atZone(ZoneOffset.UTC).toInstant(),
        )

        assertEquals(
            listOf("earlier-start", "later-start", "same-start-long"),
            orderCalendarEvents(listOf(sameStartLong, laterStart, earlierStart), Locale.ENGLISH).map { it.id },
        )
    }

    @Test
    fun `week columns are stable across input orders`() {
        val events = listOf(
            event("z-pinned", start, end, pinned = true, title = "Zulu"),
            event("same-b", start, end, title = "Same"),
            event("alpha", start, end, title = "Alpha"),
            event("same-a", start, end, title = "same"),
        )
        val inputs = listOf(events, events.reversed(), listOf(events[2], events[0], events[3], events[1]))
        val expected = listOf("z-pinned", "alpha", "same-a", "same-b")

        inputs.forEach { input ->
            val layout = layoutDayEvents(input, day, ZoneOffset.UTC, Locale.ENGLISH)
            assertEquals(expected, layout.map { it.event.id })
            assertEquals(listOf(0, 1, 2, 3), layout.map { it.column })
            assertEquals(setOf(4), layout.map { it.columnCount }.toSet())
        }
    }

    @Test
    fun `week span ties remain stable without changing span priority`() {
        val multiDay = event(
            "multi-day",
            day.minusDays(1).atTime(12, 0).atZone(ZoneOffset.UTC).toInstant(),
            day.plusDays(2).atTime(12, 0).atZone(ZoneOffset.UTC).toInstant(),
            title = "Zulu",
        )
        val sameSpanB = multiDay.copy(id = "span-b", pinned = true, title = "Beta")
        val sameSpanA = multiDay.copy(id = "span-a", pinned = true, title = "Alpha")
        val inputs = listOf(
            listOf(multiDay, sameSpanB, sameSpanA),
            listOf(sameSpanA, multiDay, sameSpanB),
        )

        inputs.forEach { input ->
            val spans = layoutCalendarSpans(
                input,
                day.minusDays(1),
                5,
                ZoneOffset.UTC,
                Event::startAt,
                Event::endAt,
                Event::pinned,
                tieBreaker = calendarEventTieComparator(Locale.ENGLISH),
            )
            assertEquals(listOf("span-a", "span-b", "multi-day"), spans.map { it.item.id })
            assertEquals(listOf(0, 1, 2), spans.map { it.lane })
        }
    }

    private fun event(
        id: String,
        startAt: Instant,
        endAt: Instant,
        pinned: Boolean = false,
        title: String = "Event $id",
        occurrenceStartAt: Instant? = null,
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
        occurrenceStartAt = occurrenceStartAt,
    )
}
