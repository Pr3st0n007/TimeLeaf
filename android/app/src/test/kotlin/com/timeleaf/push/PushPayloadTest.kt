package com.timeleaf.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class PushPayloadTest {

    @Test
    fun `parses ntfy JSON envelope into Parsed`() {
        val json = """
            {"id":"abc123","time":1700000000,"event":"message","topic":"timeleaf-user-1",
             "title":"Calendar Invite","message":"You have been invited",
             "priority":3,
             "tags":["type:invite","calendar:cal-42","event:evt-9"]}
        """.trimIndent()
        val parsed = PushPayload.parse(json.toByteArray())
        assertEquals("abc123", parsed.id)
        assertEquals("Calendar Invite", parsed.title)
        assertEquals("You have been invited", parsed.body)
        assertEquals("invite", parsed.type)
        assertEquals("cal-42", parsed.calendarId)
        assertEquals("evt-9", parsed.eventId)
    }

    @Test
    fun `tags as comma-separated string are accepted`() {
        val json = """{"id":"x","title":"T","message":"M","tags":"type:reminder,event:evt-1"}"""
        val parsed = PushPayload.parse(json.toByteArray())
        assertEquals("reminder", parsed.type)
        assertEquals("evt-1", parsed.eventId)
        assertNull(parsed.calendarId)
    }

    @Test
    fun `falls back to defaults when fields are missing`() {
        val json = """{"event":"message","topic":"t"}"""
        val parsed = PushPayload.parse(json.toByteArray())
        assertEquals("TimeLeaf", parsed.title)
        assertEquals("push", parsed.type)
        assertTrue("expected synthetic id", parsed.id.startsWith("push-"))
    }

    @Test
    fun `plain-text body is wrapped into a parsed envelope`() {
        val parsed = PushPayload.parse("hello world".toByteArray())
        assertEquals("TimeLeaf", parsed.title)
        assertEquals("hello world", parsed.body)
        assertEquals("push", parsed.type)
        assertNotNull(parsed.id)
    }

    @Test
    fun `toEntity copies parsed fields into NotificationEntity`() {
        val parsed = PushPayload.Parsed(
            id = "n-1",
            title = "T",
            body = "B",
            type = "reminder",
            eventId = "e-1",
            calendarId = "c-1",
            payloadJson = "{}",
        )
        val entity = PushPayload.toEntity(parsed, nowMs = 1_700_000_000_000L)
        assertEquals("n-1", entity.id)
        assertEquals("reminder", entity.type)
        assertEquals("T", entity.title)
        assertEquals("B", entity.body)
        assertEquals("e-1", entity.eventId)
        assertEquals("c-1", entity.calendarId)
        assertEquals(1_700_000_000_000L, entity.createdAt)
        assertNull(entity.readAt)
        assertEquals(false, entity.isDirty)
    }
}
