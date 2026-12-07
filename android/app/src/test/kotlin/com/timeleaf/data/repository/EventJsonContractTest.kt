package com.timeleaf.data.repository

import com.google.gson.Gson
import com.timeleaf.data.network.EventDto
import com.timeleaf.domain.model.EventReminderRule
import com.timeleaf.domain.model.EventStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class EventJsonContractTest {
    private val gson = Gson()
    private val eventJson = """{
      "id":"event", "calendar_id":"calendar", "created_by":"person",
      "title":"Private appointment", "description":"Private details", "location":"Clinic",
      "start_at":"2026-10-17T10:00:00Z", "end_at":"2026-10-17T11:00:00Z",
      "all_day":false, "status":"confirmed", "version":1,
      "created_at":"2026-10-17T09:00:00Z", "updated_at":"2026-10-17T09:00:00Z"
    }"""

    @Test
    fun `missing permission metadata from legacy JSON never crashes or grants editing`() {
        val dto = gson.fromJson(eventJson, EventDto::class.java)
        val entity = dto.toEntity()
        assertNull(dto.visibility)
        assertEquals("busy", entity.visibility)
        assertEquals("Busy", entity.title)
        assertNull(entity.description)
        assertFalse(entity.canEdit)
    }

    @Test
    fun `explicit null and unknown visibility fail closed`() {
        for (value in listOf("null", "\"unexpected\"")) {
            val json = eventJson.dropLast(1) + ",\"visibility\":$value,\"can_edit\":true}"
            val entity = gson.fromJson(json, EventDto::class.java).toEntity()
            assertEquals("busy", entity.visibility)
            assertFalse(entity.canEdit)
        }
    }

    @Test
    fun `explicit modern permissions preserve allowed event details`() {
        val json = eventJson.dropLast(1) + ",\"visibility\":\"full\",\"can_edit\":false}"
        val entity = gson.fromJson(json, EventDto::class.java).toEntity()
        assertEquals("full", entity.visibility)
        assertEquals("Private details", entity.description)
        assertFalse(entity.canEdit)
    }

    @Test
    fun `recurrence response keeps override and series versions distinct`() {
        val json = eventJson.dropLast(1) + """,
          "parent_event_id":"series",
          "recurrence_series_id":"series",
          "occurrence_start":"2026-10-18T10:00:00Z",
          "series_version":4,
          "visibility":"full",
          "can_edit":true
        }""".replaceIndent()

        val entity = gson.fromJson(json, EventDto::class.java).toEntity()

        assertEquals(1, entity.version)
        assertEquals(4, entity.seriesVersion)
        assertEquals("series", entity.recurrenceSeriesId)
        assertEquals("2026-10-18T10:00:00Z", entity.occurrenceStart.toString())
    }

    @Test
    fun `event response preserves shared and effective reminder rules`() {
        val json = eventJson.dropLast(1) + """,
          "visibility":"full",
          "event_reminder_default":{"mode":"custom","reminder_offsets":[15,1440],"time_of_day":"09:00","repeat_minutes":60},
          "personal_reminder_override":null,
          "effective_reminder":{"mode":"custom","reminder_offsets":[15,1440],"time_of_day":"09:00","repeat_minutes":60,"subscription_enabled":true}
        }""".replaceIndent()

        val entity = gson.fromJson(json, EventDto::class.java).toEntity()

        assertEquals(listOf(15, 1440), entity.eventReminderDefault?.reminderOffsets)
        assertEquals(60, entity.effectiveReminder?.repeatMinutes)
        assertTrue(entity.effectiveReminder?.subscriptionEnabled == true)
    }

    @Test
    fun `shared reminder rules use the new API field instead of the legacy override field`() {
        val rule = EventReminderRule("custom", listOf(15, 1440), "09:00", 60)
        val payload = EventDraft(
            calendarId = "calendar",
            title = "Planning",
            description = null,
            startAt = Instant.parse("2026-10-17T10:00:00Z"),
            endAt = Instant.parse("2026-10-17T11:00:00Z"),
            allDay = false,
            location = null,
            url = null,
            labelColor = null,
            recurrenceRule = null,
            recurrenceUntil = null,
            reminderOffsets = rule.reminderOffsets,
            status = EventStatus.CONFIRMED,
            eventReminderDefault = rule,
        ).toApiPayload()

        assertFalse("reminder_offsets" in payload)
        assertEquals(
            mapOf(
                "mode" to "custom",
                "reminder_offsets" to listOf(15, 1440),
                "time_of_day" to "09:00",
                "repeat_minutes" to 60,
            ),
            payload["event_reminder_default"],
        )
    }
}