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
import okhttp3.ResponseBody.Companion.toResponseBody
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
    private var localRemoved = false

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
    fun `offline update sends baseline and acknowledges merged independent fields`() = runTest {
        local = event(version = 2, title = "Local title", isDirty = true).copy(
            location = "Local room",
            pendingEventBaseValues = """{"title":"Original title","location":"Original room"}""",
        )
        val payload = io.mockk.slot<Map<String, Any?>>()
        coEvery { api.updateEvent(any(), any(), any(), capture(payload)) } returns ApiResponse(
            local.copy(title = "Local title", location = "Server room", version = 3).toDto(),
            null,
        )

        queue.flushEvents()

        assertThat((payload.captured["base_values"] as Map<*, *>)["title"]).isEqualTo("Original title")
        assertThat(local.title).isEqualTo("Local title")
        assertThat(local.location).isEqualTo("Server room")
        assertThat(local.version).isEqualTo(3)
        assertThat(local.isDirty).isFalse()
    }

    @Test
    fun `offline update preserves an explicitly removed label color`() = runTest {
        local = event(version = 2, isDirty = true).copy(labelColor = null)
        val payload = io.mockk.slot<Map<String, Any?>>()
        coEvery { api.updateEvent(any(), any(), any(), capture(payload)) } returns ApiResponse(
            local.copy(version = 3).toDto(),
            null,
        )

        queue.flushEvents()

        assertThat(payload.captured["label_color"]).isSameInstanceAs(com.timeleaf.data.network.ExplicitJsonNull)
        assertThat(com.google.gson.Gson().toJson(payload.captured)).contains("\"label_color\":null")
        assertThat(com.google.gson.Gson().toJson(payload.captured)).doesNotContain("\"description\":null")
    }

    @Test
    fun `same field conflict remains pending`() = runTest {
        local = event(version = 2, title = "Local title", isDirty = true).copy(
            pendingEventBaseValues = """{"title":"Original title"}""",
        )
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError(
                "CONFLICT",
                "Conflicting title",
                mapOf(
                    "reason" to "field_conflict",
                    "conflicting_fields" to listOf("title"),
                    "current_server_state" to mapOf(
                        "version" to 3,
                        "id" to "event",
                        "calendar_id" to "calendar",
                        "created_by" to "user",
                        "title" to "Server title",
                        "description" to null,
                        "start_at" to instant.toString(),
                        "end_at" to instant.plusSeconds(3600).toString(),
                        "all_day" to false,
                        "recurrence_rule" to null,
                        "created_at" to instant.toString(),
                        "updated_at" to instant.toString(),
                    ),
                ),
            ),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(event(version = 3, title = "Server title").toDto(), null)

        queue.flushEvents()

        assertThat(local.isDirty).isTrue()
        assertThat(bus.eventConflict("event")?.serverState?.get("title")).isEqualTo("Server title")
        coVerify(exactly = 1) { api.updateEvent(any(), any(), any(), any()) }
    }

    private fun notFound() = retrofit2.HttpException(
        retrofit2.Response.error<Any>(404, "".toResponseBody()),
    )

    private fun trackLocalRemoval() {
        coEvery { eventDao.deleteIfUnchanged(any()) } coAnswers {
            if (local != firstArg()) false else {
                local = local.copy(isDirty = false)
                localRemoved = true
                true
            }
        }
    }

    @Test
    fun `repeated delete of an event the server no longer has is settled silently`() = runTest {
        local = event(version = 3, isDirty = true).copy(isDeleted = true)
        trackLocalRemoval()
        coEvery { api.deleteEvent(any(), any(), any(), any()) } throws notFound()
        coEvery { api.getEvent("event") } throws notFound()

        queue.flushEvents()

        assertThat(localRemoved).isTrue()
        assertThat(bus.eventConflict("event")).isNull()
        assertThat(bus.eventTargetDeletedNotices.value).isEmpty()
    }

    @Test
    fun `repeated delete reported as target_deleted removes a scoped series deletion silently`() = runTest {
        local = event(version = 3, isDirty = true).copy(
            isDeleted = true,
            recurrenceRule = "FREQ=DAILY;COUNT=3",
            pendingScope = "this",
            pendingOccurrenceStart = instant.plusSeconds(86_400),
        )
        trackLocalRemoval()
        coEvery { api.deleteEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError(
                "CONFLICT",
                "Version conflict",
                mapOf(
                    "reason" to "target_deleted",
                    "current_server_state" to mapOf("id" to "event", "deleted_at" to instant.toString()),
                ),
            ),
        )

        queue.flushEvents()

        assertThat(localRemoved).isTrue()
        assertThat(bus.eventConflict("event")).isNull()
        assertThat(bus.eventTargetDeletedNotices.value).isEmpty()
    }

    @Test
    fun `identical values on both sides adopt the server version without a conflict`() = runTest {
        local = event(version = 3, title = "Same", isDirty = true)
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(event(version = 4, title = "Same").toDto(), null)

        queue.flushEvents()

        assertThat(bus.eventConflict("event")).isNull()
        assertThat(local.version).isEqualTo(4)
        assertThat(local.isDirty).isFalse()
    }

    @Test
    fun `local edit of an event deleted on the server remains a conflict`() = runTest {
        coEvery { api.updateEvent(any(), any(), any(), any()) } throws notFound()
        coEvery { api.getEvent("event") } throws notFound()

        queue.flushEvents()

        assertThat(bus.eventConflict("event")?.serverDeleted).isTrue()
        assertThat(local.isDirty).isTrue()
    }

    @Test
    fun `local delete of an event edited on the server remains a conflict`() = runTest {
        local = event(version = 3, isDirty = true).copy(isDeleted = true)
        trackLocalRemoval()
        coEvery { api.deleteEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError("CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 4))),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(event(version = 4, title = "Server").toDto(), null)

        queue.flushEvents()

        val conflict = bus.eventConflict("event")!!
        assertThat(conflict.serverDeleted).isFalse()
        assertThat(conflict.localChanges["delete"]).isEqualTo(true)
        assertThat(localRemoved).isFalse()
    }

    @Test
    fun `pending deleted on both sides conflict is cleared silently by the next sync`() = runTest {
        local = event(version = 3, isDirty = true).copy(isDeleted = true)
        trackLocalRemoval()
        val generation = ConflictSessionBoundary.capture()
        bus.emitEventConflict(
            EventConflictEvent(
                eventId = "event",
                localEvent = local,
                serverEvent = null,
                serverVersion = null,
                serverDeleted = true,
                localChanges = mapOf("delete" to true),
                serverState = mapOf("deleted" to true),
                serverSnapshotAvailable = true,
            ),
            generation,
        )

        queue.flushEvents()

        assertThat(localRemoved).isTrue()
        assertThat(bus.eventConflict("event")).isNull()
        coVerify(exactly = 0) { api.deleteEvent(any(), any(), any(), any()) }
    }

    @Test
    fun `deleted recurrence target is discarded without resurrection`() = runTest {
        val deletedOccurrence = instant.plusSeconds(86_400)
        local = event(version = 2, title = "Local title", isDirty = true).copy(
            recurrenceRule = "FREQ=DAILY;COUNT=3",
            pendingScope = "this",
            pendingOccurrenceStart = deletedOccurrence,
            pendingEventBaseValues = """{"title":"Original title"}""",
        )
        val originalMaster = local.restoredForTest()
        coEvery { api.updateEvent(any(), any(), any(), any()) } returns ApiResponse(
            null,
            ApiError(
                "CONFLICT",
                "Target deleted",
                mapOf(
                    "reason" to "target_deleted",
                    "occurrence_start" to deletedOccurrence.toString(),
                ),
            ),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(originalMaster.toDto().copy(
            recurrenceExceptions = listOf(deletedOccurrence.toString()),
            version = 3,
        ), null)

        queue.flushEvents()

        assertThat(local.isDirty).isFalse()
        assertThat(local.isDeleted).isFalse()
        assertThat(local.title).isEqualTo("Original title")
        assertThat(local.recurrenceExceptions).contains(deletedOccurrence.toString())
        assertThat(bus.eventConflict("event")).isNull()
        assertThat(bus.eventTargetDeletedNotices.value).containsKey("event")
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
    fun `attendee roster conflict retains durable mutation for explicit resolution`() = runTest {
        val collaboration = mockk<com.timeleaf.data.repository.OfflineCollaborationRepository>(relaxed = true)
        val expected = attendee("old", optional = false)
        val mutation = com.timeleaf.data.repository.PendingAttendeeMutation(
            eventId = "event",
            baseAttendees = listOf(expected),
            expectedAttendees = listOf(expected),
            desiredAttendees = emptyList(),
            queuedAt = 1,
            attemptCount = 0,
            lastErrorCode = null,
            lastErrorMessage = null,
        )
        val queue = MutationQueue(
            api,
            eventDao,
            mockk<TaskDao>(relaxed = true),
            mockk<NotificationDao>(relaxed = true),
            mockk<CalendarDao>(relaxed = true),
            mockk<ConflictResolver>(relaxed = true),
            bus,
            collaboration,
        )
        local = event(version = 2, isDirty = true).copy(
            participantIds = emptyList(),
            attendeesLoaded = true,
            attendeeSyncPending = true,
        )
        coEvery { collaboration.pendingAttendeeMutations() } returns listOf(mutation)
        coEvery { collaboration.attendeeMutationRequestFor(mutation) } returns
            com.timeleaf.data.network.EventAttendeeMutationRequest(
                expectedAttendees = listOf(
                    com.timeleaf.data.network.ExpectedEventAttendeeDto("old", "pending", false),
                ),
                additions = emptyList(),
                removals = listOf("old"),
            )
        coEvery { api.mutateEventAttendees("event", any()) } returns ApiResponse(
            null,
            ApiError(
                "CONFLICT",
                "Roster changed",
                mapOf(
                    "reason" to "attendee_roster_conflict",
                    "current_attendees" to listOf(expected.copy(responseStatus = "accepted")),
                ),
            ),
        )

        queue.flushAttendeeMutations()

        val conflict = bus.eventConflict("event")
        assertThat(conflict).isNotNull()
        assertThat(conflict?.serverState?.get("attendee_roster_conflict")).isEqualTo(true)
        assertThat(conflict?.localChanges?.get("attendee_roster_removals")).isEqualTo(listOf("old"))
        coVerify(exactly = 0) { collaboration.acknowledgeAttendeeMutation(any(), any()) }
        coVerify { collaboration.recordAttendeeMutationFailure(mutation, "CONFLICT", "Roster changed") }
    }

    @Test
    fun `permission revocation hides event data but retains attendee mutation intent`() = runTest {
        val collaboration = mockk<com.timeleaf.data.repository.OfflineCollaborationRepository>(relaxed = true)
        val mutation = com.timeleaf.data.repository.PendingAttendeeMutation(
            eventId = "event",
            baseAttendees = listOf(attendee("old", false)),
            expectedAttendees = listOf(attendee("old", false)),
            desiredAttendees = emptyList(),
            queuedAt = 1,
            attemptCount = 0,
            lastErrorCode = null,
            lastErrorMessage = null,
        )
        val queue = MutationQueue(
            api,
            eventDao,
            mockk<TaskDao>(relaxed = true),
            mockk<NotificationDao>(relaxed = true),
            mockk<CalendarDao>(relaxed = true),
            mockk<ConflictResolver>(relaxed = true),
            bus,
            collaboration,
        )
        coEvery { collaboration.pendingAttendeeMutations() } returns listOf(mutation)
        coEvery { collaboration.attendeeMutationRequestFor(mutation) } returns
            com.timeleaf.data.network.EventAttendeeMutationRequest(
                expectedAttendees = listOf(
                    com.timeleaf.data.network.ExpectedEventAttendeeDto("old", "pending", true),
                ),
                additions = emptyList(),
                removals = listOf("old"),
            )
        coEvery { api.mutateEventAttendees("event", any()) } returns ApiResponse(
            null,
            ApiError("FORBIDDEN", "Access revoked", null),
        )

        queue.flushAttendeeMutations()

        coVerify {
            collaboration.retainAfterAuthorizationFailure("event")
            collaboration.recordAttendeeMutationFailure(mutation, "FORBIDDEN", "Access revoked")
        }
        coVerify(exactly = 0) { collaboration.acknowledgeAttendeeMutation(any(), any()) }
        assertThat(bus.eventPermissionErrors.value).containsKey("event")
    }

    @Test
    fun `invalid queued person is an error without deleting the event`() = runTest {
        val collaboration = mockk<com.timeleaf.data.repository.OfflineCollaborationRepository>(relaxed = true)
        val mutation = pendingTestMutation()
        val queue = MutationQueue(
            api,
            eventDao,
            mockk<TaskDao>(relaxed = true),
            mockk<NotificationDao>(relaxed = true),
            mockk<CalendarDao>(relaxed = true),
            mockk<ConflictResolver>(relaxed = true),
            bus,
            collaboration,
        )
        coEvery { collaboration.pendingAttendeeMutations() } returns listOf(mutation)
        coEvery { collaboration.attendeeMutationRequestFor(mutation) } returns
            com.timeleaf.data.network.EventAttendeeMutationRequest(emptyList(), emptyList(), emptyList())
        coEvery { api.mutateEventAttendees("event", any()) } returns ApiResponse(
            null,
            ApiError("ATTENDEE_NOT_FOUND", "No longer inviteable", null),
        )

        queue.flushAttendeeMutations()

        coVerify(exactly = 0) { collaboration.retainAfterAuthorizationFailure(any()) }
        coVerify { collaboration.recordAttendeeMutationFailure(mutation, "ATTENDEE_NOT_FOUND", "No longer inviteable") }
    }

    private fun pendingTestMutation() = com.timeleaf.data.repository.PendingAttendeeMutation(
        eventId = "event",
        baseAttendees = emptyList(),
        expectedAttendees = emptyList(),
        desiredAttendees = listOf(attendee("new", false)),
        queuedAt = 1,
        attemptCount = 0,
        lastErrorCode = null,
        lastErrorMessage = null,
    )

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
        coEvery { eventDao.applySyncedCreate(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }

        assertThat(queue.retryPermissionBlockedEvent("event")).isTrue()

        assertThat(local.id).isEqualTo("server-event")
        assertThat(local.isDirty).isFalse()
        assertThat(local.permissionBlocked).isFalse()
        assertThat(payload.captured["recurrence_rule"]).isEqualTo("FREQ=DAILY;COUNT=3")
        assertThat(bus.eventPermissionErrors.value).doesNotContainKey("event")
        coVerify(exactly = 2) { api.createEvent(any()) }
    }

    @Test
    fun `offline series-wide edit from an edited occurrence settles that occurrence`() = runTest {
        local = event(version = 2, title = "Own title", isDirty = true).copy(
            parentEventId = "series",
            location = "Room B",
            pendingScope = "all",
            pendingOccurrenceStart = instant,
            pendingEventBaseValues = """{"location":null}""",
        )
        val payload = io.mockk.slot<Map<String, Any?>>()
        coEvery { api.updateEvent("event", "all", instant.toString(), capture(payload)) } returns ApiResponse(
            event(version = 4, title = "Series").copy(id = "series", recurrenceRule = "FREQ=DAILY;COUNT=5", location = "Room B").toDto(),
            null,
        )
        coEvery { api.getEvent("event") } returns ApiResponse(
            event(version = 3, title = "Own title").copy(location = "Room B").toDto().copy(parentEventId = "series"),
            null,
        )
        val stored = mutableMapOf<String, EventEntity>()
        coEvery { eventDao.applySyncedSeriesEdit(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                secondArg<List<EventEntity>>().forEach { stored[it.id] = it }
                local = stored.getValue("event")
                true
            }
        }

        queue.flushEvents()

        assertThat(payload.captured["location"]).isEqualTo("Room B")
        assertThat(local.isDirty).isFalse()
        assertThat(local.title).isEqualTo("Own title")
        assertThat(local.location).isEqualTo("Room B")
        assertThat(local.parentEventId).isEqualTo("series")
        assertThat(local.pendingScope).isEqualTo("this")
        assertThat(stored.getValue("series").location).isEqualTo("Room B")
        assertThat(stored.getValue("series").recurrenceRule).isEqualTo("FREQ=DAILY;COUNT=5")
        queue.flushEvents()
        coVerify(exactly = 1) { api.updateEvent(any(), any(), any(), any()) }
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

    private fun EventEntity.restoredForTest() = copy(title = "Original title", isDirty = false)

    private fun attendee(personId: String, optional: Boolean) = EventAttendeeDto(
        id = "attendee-$personId",
        eventId = "event",
        userId = personId,
        isOptional = optional,
    )
}
