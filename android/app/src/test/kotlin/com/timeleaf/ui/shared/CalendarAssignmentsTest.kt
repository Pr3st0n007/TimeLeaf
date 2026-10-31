package com.timeleaf.ui.shared

import com.timeleaf.data.network.PersonDto
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarAssignmentsTest {
    private val people = listOf(
        PersonDto("creator-person", "creator-account", "Creator", false),
        PersonDto("managed-person", null, "Managed", true),
    )

    @Test
    fun `saved defaults select individual people for both calendar types`() {
        for (isGroup in listOf(false, true)) {
            assertEquals(listOf("creator-person"), defaultCalendarParticipantIds("creator", isGroup, "creator-account", people))
            assertEquals(listOf("creator-person", "managed-person"), defaultCalendarParticipantIds("all", isGroup, "creator-account", people))
            assertEquals(emptyList<String>(), defaultCalendarParticipantIds("none", isGroup, "creator-account", people))
        }
    }

    @Test
    fun `creator defaults never select a managed profile when account is unavailable`() {
        assertEquals(emptyList<String>(), defaultCalendarParticipantIds("creator", false, null, people))
        assertEquals(emptyList<String>(), defaultCalendarParticipantIds("creator", false, "outsider", people))
    }

    @Test
    fun `all is a snapshot without duplicate people`() {
        val roster = people.toMutableList()
        val selected = defaultCalendarParticipantIds("all", true, "creator-account", roster + roster)
        roster.clear()
        assertEquals(listOf("creator-person", "managed-person"), selected)
    }
}