package com.timeleaf.ui.widgets

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test

class AgendaWidgetSessionTest {
    @Test
    fun `signed out agenda widget never renders cached account events`() {
        val event = AgendaEvent(
            id = "event",
            title = "Private event",
            startAt = Instant.parse("2026-11-17T10:00:00Z").atZone(ZoneOffset.UTC),
            endAt = Instant.parse("2026-11-17T11:00:00Z").atZone(ZoneOffset.UTC),
            location = null,
            calendarColor = "#3B8752",
        )

        assertThat(agendaEventsForSession(hasSession = false, events = listOf(event))).isEmpty()
        assertThat(agendaEventsForSession(hasSession = true, events = listOf(event))).containsExactly(event)
    }
}
