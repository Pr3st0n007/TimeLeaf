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
             "tags":["notification:10000000-0000-4000-8000-000000000001",
             "account:10000000-0000-4000-8000-000000000002","type:invite","target:calendar",
             "calendar:10000000-0000-4000-8000-000000000003","invite:10000000-0000-4000-8000-000000000004"]}
        """.trimIndent()
        val parsed = PushPayload.parse(json.toByteArray())
        assertEquals("10000000-0000-4000-8000-000000000001", parsed.id)
        assertEquals("Calendar Invite", parsed.title)
        assertEquals("You have been invited", parsed.body)
        assertEquals("invite", parsed.type)
        assertEquals("10000000-0000-4000-8000-000000000003", parsed.calendarId)
        assertNull(parsed.eventId)
        assertEquals("calendar", parsed.targetType)
        assertEquals("10000000-0000-4000-8000-000000000003", parsed.targetId)
        assertEquals("10000000-0000-4000-8000-000000000004", parsed.inviteId)
        assertEquals("10000000-0000-4000-8000-000000000002", parsed.ownerUserId)
    }

    @Test
    fun `tags as comma-separated string are accepted`() {
        val json = """{"id":"x","title":"T","message":"M","tags":"type:reminder,target:event,event:10000000-0000-4000-8000-000000000001"}"""
        val parsed = PushPayload.parse(json.toByteArray())
        assertEquals("reminder", parsed.type)
        assertEquals("10000000-0000-4000-8000-000000000001", parsed.eventId)
        assertEquals("event", parsed.targetType)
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
    fun `toEntity keeps targeting fields and drops the generic push text of known types`() {
        val parsed = PushPayload.Parsed(
            id = "n-1",
            title = "T",
            body = "B",
            type = "reminder",
            eventId = "e-1",
            calendarId = "c-1",
            targetType = "event",
            targetId = "e-1",
            inviteId = null,
            ownerUserId = "u-1",
            occurrenceStart = "2026-10-19T00:00:00Z",
            payloadJson = "{}",
        )
        val entity = PushPayload.toEntity(parsed, nowMs = 1_700_000_000_000L)
        assertEquals("n-1", entity.id)
        assertEquals("reminder", entity.type)
        assertEquals("", entity.title)
        assertEquals("", entity.body)
        assertEquals("e-1", entity.eventId)
        assertEquals("c-1", entity.calendarId)
        assertEquals("event", entity.targetType)
        assertEquals("e-1", entity.targetId)
        assertEquals("u-1", entity.ownerUserId)
        assertEquals("2026-10-19T00:00:00Z", entity.occurrenceStart)
        assertEquals(1_700_000_000_000L, entity.createdAt)
        assertNull(entity.readAt)
        assertEquals(false, entity.isDirty)
    }

    @Test
    fun `reminder trigger tag is parsed only for item reminders`() {
        val tags = "target:task,task:10000000-0000-4000-8000-000000000001,trigger:2026-11-17T09:25:00.000Z"
        val reminder = PushPayload.parse("""{"tags":"type:reminder,$tags"}""".toByteArray())
        val assignment = PushPayload.parse("""{"tags":"type:task_assignment,$tags"}""".toByteArray())

        assertEquals(java.time.Instant.parse("2026-11-17T09:25:00Z").toEpochMilli(), reminder.reminderTriggerAt)
        assertNull(assignment.reminderTriggerAt)
    }
}
