package com.timeleaf.domain.usecase

import com.google.gson.Gson
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.TimeLeafApi
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CreateEventUseCaseTest {
    private val params = CreateEventParams("calendar", "Team game", null,
        Instant.parse("2026-10-17T10:00:00Z"), Instant.parse("2026-10-17T11:00:00Z"),
        participantIds = listOf("person", "person"))

    @Test
    fun `offline draft retains participants for replay`() = runTest {
        val dao = mockk<EventDao>()
        val api = mockk<TimeLeafApi>()
        val stored = slot<EventEntity>()
        coEvery { dao.upsert(capture(stored)) } returns Unit
        coEvery { api.createEvent(any()) } throws IOException("Offline")
        val localId = CreateEventUseCase(api, dao)(params)
        assertEquals(stored.captured.id, localId)
        assertEquals(listOf("person"), stored.captured.participantIds)
        assertTrue(stored.captured.isDirty)
    }

    @Test
    fun `explicit create errors remain visible instead of becoming pending success`() = runTest {
        val dao = mockk<EventDao>(relaxed = true)
        val api = mockk<TimeLeafApi>()
        coEvery { api.createEvent(any()) } returns ApiResponse(
            null,
            ApiError("FORBIDDEN", "Calendar is read-only", null),
        )

        val failure = runCatching { CreateEventUseCase(api, dao)(params) }.exceptionOrNull()

        assertTrue(failure is ApiFailureException)
        assertEquals("FORBIDDEN", (failure as ApiFailureException).errorCode)
    }

    @Test
    fun `creation sends participants and retains server-confirmed permissions`() = runTest {
        val dao = mockk<EventDao>(relaxed = true)
        val api = mockk<TimeLeafApi>()
        val payload = slot<Map<String, Any?>>()
        val stored = mutableListOf<EventEntity>()
        coEvery { dao.upsert(capture(stored)) } returns Unit
        val dto = Gson().fromJson("""{"id":"server","calendar_id":"calendar","created_by":"organizer","title":"Team game","start_at":"2026-10-17T10:00:00Z","end_at":"2026-10-17T11:00:00Z","created_at":"2026-10-17T09:00:00Z","updated_at":"2026-10-17T09:00:00Z","status":"confirmed","version":1,"visibility":"full","can_edit":true}""", EventDto::class.java)
        coEvery { api.createEvent(capture(payload)) } returns ApiResponse(dto, null)
        assertEquals("server", CreateEventUseCase(api, dao)(params))
        assertEquals(listOf("person"), payload.captured["participant_ids"])
        assertFalse(payload.captured.containsKey("participants_visible"))
        assertTrue(stored.last().canEdit)
        assertFalse(stored.last().isDirty)
    }

    @Test
    fun `creation sends an empty participant list when the event has no attendees`() = runTest {
        val dao = mockk<EventDao>(relaxed = true)
        val api = mockk<TimeLeafApi>()
        val payload = slot<Map<String, Any?>>()
        val stored = mutableListOf<EventEntity>()
        coEvery { dao.upsert(capture(stored)) } returns Unit
        val dto = Gson().fromJson("""{"id":"server","calendar_id":"calendar","created_by":"organizer","title":"Team game","start_at":"2026-10-17T10:00:00Z","end_at":"2026-10-17T11:00:00Z","created_at":"2026-10-17T09:00:00Z","updated_at":"2026-10-17T09:00:00Z","status":"confirmed","version":1,"visibility":"full","can_edit":true}""", EventDto::class.java)
        coEvery { api.createEvent(capture(payload)) } returns ApiResponse(dto, null)

        assertEquals("server", CreateEventUseCase(api, dao)(params.copy(participantIds = emptyList())))

        assertEquals(emptyList<String>(), payload.captured["participant_ids"])
        assertTrue(stored.all { it.participantIds.isEmpty() })
    }
}