package com.timeleaf.data.sync

import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.TimeLeafApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import java.time.Instant
import org.junit.Before
import org.junit.Test

class EventMutationQueueTest {
    private val eventDao = mockk<EventDao>(relaxed = true)
    private val api = mockk<TimeLeafApi>(relaxed = true)
    private val bus = ConflictEventBus()
    private val queue = MutationQueue(
        api,
        eventDao,
        mockk<TaskDao>(relaxed = true),
        mockk<NotificationDao>(relaxed = true),
        mockk<CalendarDao>(relaxed = true),
        mockk<ConflictResolver>(relaxed = true),
        bus,
    )
    private val instant = Instant.parse("2026-01-01T10:00:00Z")
    private var local = event(version = 3, isDirty = true)

    @Before
    fun startSession() {
        ConflictSessionBoundary.activate()
        coEvery { eventDao.getDirtyEvents() } coAnswers {
            if (local.isDirty) listOf(local) else emptyList()
        }
        coEvery { eventDao.getEventByIdIncludingDeleted(any()) } coAnswers {
            if (firstArg<String>() == local.id) local else null
        }
        coEvery { eventDao.replaceIfUnchanged(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }
    }

    @Test
    fun `version conflict remains pending until user chooses keep mine`() = runTest {
        val server = event(version = 4, title = "Server")
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(server.toDto(), null)

        queue.flushEvents()

        val conflict = bus.eventConflict("event")!!
        assertThat(local.isDirty).isTrue()
        assertThat(conflict.localChanges["title"]).isEqualTo("Local")
        assertThat(conflict.serverVersion).isEqualTo(4)
        queue.flushEvents()
        coVerify(exactly = 1) { api.updateEvent(any(), any(), any(), any()) }

        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            server.copy(title = "Local", version = 5).toDto(),
            null,
        )

        assertThat(queue.resolveEventConflict(conflict, serverWins = false)).isTrue()
        assertThat(local.version).isEqualTo(5)
        assertThat(local.isDirty).isFalse()
        assertThat(bus.eventConflict("event")).isNull()
        coVerify(exactly = 2) { api.updateEvent(any(), any(), any(), any()) }
    }

    @Test
    fun `server choice applies the currently verified server event`() = runTest {
        val server = event(version = 4, title = "Server")
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(server.toDto(), null)

        queue.flushEvents()
        val conflict = bus.eventConflict("event")!!

        assertThat(queue.resolveEventConflict(conflict, serverWins = true)).isTrue()
        assertThat(local.title).isEqualTo("Server")
        assertThat(local.version).isEqualTo(4)
        assertThat(local.isDirty).isFalse()
        assertThat(bus.eventConflict("event")).isNull()
    }

    @Test
    fun `server choice requires another decision when the server changed since conflict`() = runTest {
        val server = event(version = 4, title = "Server")
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
        )
        coEvery { api.getEvent("event") } returnsMany listOf(
            ApiResponse(server.toDto(), null),
            ApiResponse(server.copy(version = 5, title = "Newer server").toDto(), null),
        )

        queue.flushEvents()
        val conflict = bus.eventConflict("event")!!

        assertThat(queue.resolveEventConflict(conflict, serverWins = true)).isFalse()
        assertThat(local.title).isEqualTo("Local")
        assertThat(local.isDirty).isTrue()
        assertThat(bus.eventConflict("event")?.serverVersion).isEqualTo(5)
        assertThat(bus.eventConflict("event")?.serverState?.get("title")).isEqualTo("Newer server")
    }

    @Test
    fun `failed keep mine retry retains the conflict and local changes`() = runTest {
        val server = event(version = 4, title = "Server")
        coEvery { api.updateEvent(any(), any(), any(), any()) } returnsMany listOf(
            ApiResponse(
                null,
                ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
            ),
            ApiResponse(null, ApiError("UNAVAILABLE", "Retry later", null)),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(server.toDto(), null)

        queue.flushEvents()
        val conflict = bus.eventConflict("event")!!

        assertThat(queue.resolveEventConflict(conflict, serverWins = false)).isFalse()
        assertThat(local.title).isEqualTo("Local")
        assertThat(local.version).isEqualTo(4)
        assertThat(local.isDirty).isTrue()
        assertThat(bus.eventConflict("event")?.localEvent).isEqualTo(local)
    }

    @Test
    fun `participant additions and removals replay before clearing pending state`() = runTest {
        local = event(version = 2, isDirty = true).copy(
            participantIds = listOf("wanted"),
            optionalParticipantIds = listOf("wanted"),
            attendeeSyncPending = true,
        )
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            local.copy(version = 3).toDto(),
            null,
        )
        coEvery { api.getEventAttendees("event") } returns ApiResponse(
            listOf(attendee("old", optional = false)),
            null,
        )
        coEvery { api.removeEventPerson("event", "old") } returns ApiResponse(mapOf("deleted" to true), null)
        coEvery { api.inviteEventPerson("event", any()) } returns ApiResponse(attendee("wanted", optional = true), null)

        queue.flushEvents()

        assertThat(local.isDirty).isFalse()
        assertThat(local.attendeeSyncPending).isFalse()
        coVerify(exactly = 1) { api.removeEventPerson("event", "old") }
        coVerify(exactly = 1) {
            api.inviteEventPerson("event", match { it["user_id"] == "wanted" && it["is_optional"] == true })
        }
    }

    @Test
    fun `scoped recurring deletion replay preserves the series and records the exception`() = runTest {
        val occurrence = instant.plusSeconds(86_400)
        local = event(version = 3, isDirty = true).copy(
            recurrenceRule = "FREQ=DAILY;COUNT=3",
            isDeleted = true,
            pendingScope = "this",
            pendingOccurrenceStart = occurrence,
        )
        coEvery { api.deleteEvent("event", "this", occurrence.toString(), 3) } returns
            ApiResponse(mapOf("deleted" to "true"), null)

        queue.flushEvents()

        assertThat(local.isDeleted).isFalse()
        assertThat(local.isDirty).isFalse()
        assertThat(local.version).isEqualTo(4)
        assertThat(local.recurrenceExceptions).contains(occurrence.toString())
        coVerify(exactly = 1) { api.deleteEvent("event", "this", occurrence.toString(), 3) }
    }

    @Test
    fun `permission denied local create is retained until explicit retry`() = runTest {
        local = event(version = 1, isDirty = true).copy(
            syncedAt = null,
            recurrenceRule = "FREQ=DAILY;COUNT=3",
        )
        val payload = io.mockk.slot<Map<String, Any?>>()
        coEvery { api.createEvent(capture(payload)) } returns ApiResponse(
            null,
            ApiError("FORBIDDEN", "Calendar is read-only", null),
        )

        queue.flushEvents()

        assertThat(local.syncedAt).isNull()
        assertThat(local.permissionBlocked).isTrue()
        assertThat(bus.eventPermissionErrors.value["event"]?.localDraft).isEqualTo(true)
        queue.flushEvents()
        coVerify(exactly = 1) { api.createEvent(any()) }

        coEvery { api.createEvent(capture(payload)) } returns ApiResponse(
            local.copy(id = "server-event", syncedAt = instant, isDirty = false).toDto(),
            null,
        )
        coEvery { eventDao.delete("event") } coAnswers {
            local = local.copy(id = "server-event", syncedAt = instant, isDirty = false)
        }
        coEvery { eventDao.upsert(any()) } coAnswers {
            local = firstArg()
        }

        assertThat(queue.retryPermissionBlockedEvent("event")).isTrue()

        assertThat(local.id).isEqualTo("server-event")
        assertThat(local.isDirty).isFalse()
        assertThat(local.permissionBlocked).isFalse()
        assertThat(payload.captured["recurrence_rule"]).isEqualTo("FREQ=DAILY;COUNT=3")
        assertThat(bus.eventPermissionErrors.value).doesNotContainKey("event")
        coVerify(exactly = 2) { api.createEvent(any()) }
    }

    private fun event(
        version: Int,
        title: String = "Local",
        isDirty: Boolean = false,
    ) = EventEntity(
        id = "event",
        calendarId = "calendar",
        createdBy = "user",
        title = title,
        description = null,
        startAt = instant,
        endAt = instant.plusSeconds(3600),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = "confirmed",
        version = version,
        syncedAt = instant,
        isDirty = isDirty,
        createdAt = instant,
        updatedAt = instant,
        canEdit = true,
        attendeesLoaded = true,
    )

    private fun EventEntity.toDto() = EventDto(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        title = title,
        description = description,
        startAt = startAt.toString(),
        endAt = endAt.toString(),
        allDay = allDay,
        location = location,
        url = url,
        labelColor = labelColor,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = recurrenceUntil?.toString(),
        reminderOffsets = reminderOffsets,
        pinned = pinned,
        status = status,
        version = version,
        createdAt = createdAt.toString(),
        updatedAt = updatedAt.toString(),
        canEdit = true,
        visibility = "full",
    )

    private fun attendee(personId: String, optional: Boolean) = EventAttendeeDto(
        id = "attendee-$personId",
        eventId = "event",
        userId = personId,
        isOptional = optional,
    )
}
