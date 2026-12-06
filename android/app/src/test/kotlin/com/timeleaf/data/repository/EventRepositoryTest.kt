package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.PushDeviceDto
import com.timeleaf.data.network.PushDeviceUpsertRequest
import com.timeleaf.data.network.SyncChanges
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.TokenResponse
import com.timeleaf.data.network.UnreadCountDto
import com.timeleaf.data.network.AuthResponse
import com.timeleaf.data.network.LoginRequest
import com.timeleaf.data.network.RegisterRequest
import com.timeleaf.data.network.UserDto
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant
import java.io.IOException

class EventRepositoryTest {

    private lateinit var dao: FakeEventDao
    private lateinit var api: FakeEventApi
    private lateinit var scheduler: ReminderScheduler
    private lateinit var repo: EventRepository

    @Before
    fun setUp() {
        com.timeleaf.data.sync.ConflictSessionBoundary.activate()
        dao = FakeEventDao()
        api = FakeEventApi()
        scheduler = Mockito.mock(ReminderScheduler::class.java)
        repo = newRepository(dao, api)
    }

    private fun newRepository(eventDao: EventDao, eventApi: com.timeleaf.data.network.TimeLeafApi) =
        EventRepository(
            eventDao,
            eventApi,
            scheduler,
            com.timeleaf.data.sync.MutationQueue(
                eventApi,
                eventDao,
                Mockito.mock(com.timeleaf.data.db.dao.TaskDao::class.java),
                Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
                Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
                Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
                com.timeleaf.data.sync.ConflictEventBus(),
            ),
        )

    @Test
    fun `refresh propagates cancellation without fetching remaining calendars`() = runTest {
        val cancellingApi = Mockito.mock(TimeLeafApi::class.java)
        val from = Instant.parse("2026-05-01T00:00:00Z")
        val to = Instant.parse("2026-06-01T00:00:00Z")
        val cancellation = CancellationException("Calendar left composition")
        Mockito.`when`(cancellingApi.getEvents("cal-1", from.toString(), to.toString()))
            .thenThrow(cancellation)
        val repository = newRepository(dao, cancellingApi)

        val failure = runCatching {
            repository.refresh(listOf("cal-1", "cal-2"), from, to)
        }.exceptionOrNull()

        assertSame(cancellation, failure)
        Mockito.verify(cancellingApi).getEvents("cal-1", from.toString(), to.toString())
        Mockito.verifyNoMoreInteractions(cancellingApi)
        assertTrue(dao.storage.isEmpty())
    }

    @Test
    fun `refresh preserves pending editable events including deleted rows`() = runTest {
        val from = Instant.parse("2026-05-01T00:00:00Z")
        val to = Instant.parse("2026-06-01T00:00:00Z")
        val localEdit = entity("edited").copy(title = "Local edit", isDirty = true)
        val localDelete = entity("deleted").copy(isDirty = true, isDeleted = true)
        dao.upsert(localEdit)
        dao.upsert(localDelete)
        val remote = listOf("edited", "deleted", "new").map {
            eventDto(it, "Server", 2).copy(canEdit = true, visibility = "full")
        }
        val remoteApi = Mockito.mock(TimeLeafApi::class.java)
        Mockito.`when`(remoteApi.getEvents("cal-1", from.toString(), to.toString()))
            .thenReturn(ApiResponse(remote, null))

        newRepository(dao, remoteApi).refresh(listOf("cal-1"), from, to)

        assertEquals(localEdit, dao.storage["edited"])
        assertEquals(localDelete, dao.storage["deleted"])
        assertEquals("Server", dao.storage["new"]?.title)
    }

    @Test
    fun `refresh applies restricted server projection even to a dirty event`() = runTest {
        val from = Instant.parse("2026-05-01T00:00:00Z")
        val to = Instant.parse("2026-06-01T00:00:00Z")
        dao.upsert(entity("restricted").copy(title = "Private", isDirty = true))
        val remoteApi = Mockito.mock(TimeLeafApi::class.java)
        Mockito.`when`(remoteApi.getEvents("cal-1", from.toString(), to.toString()))
            .thenReturn(ApiResponse(listOf(eventDto("restricted", "Busy", 2).copy(visibility = "busy")), null))

        newRepository(dao, remoteApi).refresh(listOf("cal-1"), from, to)

        assertEquals("Busy", dao.storage["restricted"]?.title)
        assertFalse(dao.storage["restricted"]!!.isDirty)
    }

    @Test
    fun `future range refresh keeps canonical weekly series and ordinary events`() = runTest {
        val rule = "FREQ=WEEKLY;COUNT=16"
        val master = eventDto("weekly", "Weekly", 1).copy(
            recurrenceRule = rule, canEdit = true, visibility = "full",
        )
        val juneFrom = Instant.parse("2026-06-01T00:00:00Z")
        val julyFrom = Instant.parse("2026-07-01T00:00:00Z")
        val augustFrom = Instant.parse("2026-08-01T00:00:00Z")
        val septemberFrom = Instant.parse("2026-09-01T00:00:00Z")
        val ordinary = eventDto("single", "Single", 1).copy(
            startAt = "2026-07-15T10:00:00Z", endAt = "2026-07-15T11:00:00Z",
            canEdit = true,
        )
        dao.upsert(entity("weekly", recurrenceRule = rule))
        api.events = { _, _, _ ->
            ApiResponse(listOf(
                master.copy(startAt = "2026-07-02T10:00:00Z", endAt = "2026-07-02T11:00:00Z"),
                master.copy(startAt = "2026-07-09T10:00:00Z", endAt = "2026-07-09T11:00:00Z"),
                ordinary,
            ), null)
        }
        val masterRequested = CompletableDeferred<Unit>()
        val masterResponse = CompletableDeferred<ApiResponse<EventDto>>()
        api.event = {
            masterRequested.complete(Unit)
            masterResponse.await()
        }
        val juneBefore = repo.getEventsInRange(juneFrom, julyFrom).first()
        val julyBefore = repo.getEventsInRange(julyFrom, augustFrom).first()

        val refresh = async { repo.refresh(listOf("cal-1"), julyFrom, augustFrom) }
        masterRequested.await()
        assertEquals(juneBefore, repo.getEventsInRange(juneFrom, julyFrom).first())
        assertEquals(julyBefore, repo.getEventsInRange(julyFrom, augustFrom).first())
        masterResponse.complete(ApiResponse(master, null))
        assertEquals(setOf("cal-1"), refresh.await().refreshedCalendarIds)

        val juneAfter = repo.getEventsInRange(juneFrom, julyFrom).first()
        val julyAfter = repo.getEventsInRange(julyFrom, augustFrom).first()
        assertEquals(juneBefore.map { it.startAt }, juneAfter.filter { it.id == "weekly" }.map { it.startAt })
        assertEquals(listOf(2, 9, 16, 23, 30), julyAfter.filter { it.id == "weekly" }
            .map { it.startAt.toString().substring(8, 10).toInt() })
        assertEquals(master.startAt, dao.storage["weekly"]?.startAt.toString())
        assertEquals(1, julyAfter.count { it.id == "single" })

        api.events = { _, _, _ ->
            ApiResponse(listOf(master.copy(
                startAt = "2026-08-06T10:00:00Z", endAt = "2026-08-06T11:00:00Z",
            )), null)
        }
        assertEquals(setOf("cal-1"), repo.refresh(listOf("cal-1"), augustFrom, septemberFrom).refreshedCalendarIds)
        assertEquals(julyAfter.map { it.id to it.startAt }, repo.getEventsInRange(julyFrom, augustFrom).first()
            .map { it.id to it.startAt })
        val august = repo.getEventsInRange(augustFrom, septemberFrom).first()
        assertEquals(listOf(6, 13, 20, 27), august.map { it.startAt.toString().substring(8, 10).toInt() })
        assertEquals(master.startAt, dao.storage["weekly"]?.startAt.toString())

        api.events = { _, _, _ -> ApiResponse(emptyList(), null) }
        repo.refresh(listOf("cal-1"), septemberFrom, septemberFrom.plusSeconds(86400 * 30))
        assertEquals(master.startAt, dao.storage["weekly"]?.startAt.toString())
    }

    @Test
    fun `failed master fetch or offline refresh leaves cached weekly occurrences intact`() = runTest {
        val from = Instant.parse("2026-06-01T00:00:00Z")
        val to = Instant.parse("2026-07-01T00:00:00Z")
        val series = entity("weekly", recurrenceRule = "FREQ=WEEKLY;COUNT=16")
        dao.upsert(series)
        val before = repo.getEventsInRange(from, to).first()
        api.events = { _, _, _ ->
            ApiResponse(listOf(eventDto("weekly", "Weekly", 1).copy(
                recurrenceRule = series.recurrenceRule,
                startAt = "2026-06-04T10:00:00Z",
                endAt = "2026-06-04T11:00:00Z",
            )), null)
        }
        api.event = { throw IOException("offline") }

        assertEquals(setOf("cal-1"), repo.refresh(listOf("cal-1"), from, to).failedCalendarIds)
        assertEquals(series, dao.storage["weekly"])
        assertEquals(before, repo.getEventsInRange(from, to).first())

        api.events = { _, _, _ -> throw IOException("offline") }
        assertEquals(setOf("cal-1"), repo.refresh(listOf("cal-1"), from, to).failedCalendarIds)
        assertEquals(series, dao.storage["weekly"])
        assertEquals(before, repo.getEventsInRange(from, to).first())
    }

    @Test
    fun `event flow expands recurring events away from the collector thread`() = runTest {
        val from = Instant.parse("2026-05-14T00:00:00Z")
        val to = Instant.parse("2026-05-17T00:00:00Z")
        val collectorThread = Thread.currentThread()
        var upstreamThread: Thread? = null
        val eventDao = Mockito.mock(EventDao::class.java)
        Mockito.`when`(eventDao.getEventsInRange(from, to)).thenReturn(flow {
            upstreamThread = Thread.currentThread()
            emit(listOf(entity("daily", recurrenceRule = "FREQ=DAILY;COUNT=3")))
        })
        val repository = newRepository(eventDao, api)

        val events = repository.getEventsInRange(from, to).first()

        assertEquals(listOf(
            Instant.parse("2026-05-14T10:00:00Z"),
            Instant.parse("2026-05-15T10:00:00Z"),
            Instant.parse("2026-05-16T10:00:00Z"),
        ), events.map { it.startAt })
        assertTrue(upstreamThread != null && upstreamThread !== collectorThread)
    }

    @Test
    fun `event flow hides only the locally deleted recurring occurrence`() = runTest {
        val from = Instant.parse("2026-05-14T00:00:00Z")
        val to = Instant.parse("2026-05-17T00:00:00Z")
        val occurrence = Instant.parse("2026-05-15T10:00:00Z")
        val eventDao = Mockito.mock(EventDao::class.java)
        Mockito.`when`(eventDao.getEventsInRange(from, to)).thenReturn(flowOf(listOf(
            entity("daily", recurrenceRule = "FREQ=DAILY;COUNT=3").copy(
                isDeleted = true,
                isDirty = true,
                pendingScope = "this",
                pendingOccurrenceStart = occurrence,
            ),
        )))
        val repository = newRepository(eventDao, api)

        val events = repository.getEventsInRange(from, to).first()

        assertEquals(
            listOf(
                Instant.parse("2026-05-14T10:00:00Z"),
                Instant.parse("2026-05-16T10:00:00Z"),
            ),
            events.map { it.startAt },
        )
        assertTrue(events.all { it.isDirty })
    }

    @Test
    fun `people filter keeps every occurrence and leaves the stored series untouched`() = runTest {
        val from = Instant.parse("2026-05-14T00:00:00Z")
        val to = Instant.parse("2026-05-17T00:00:00Z")
        val series = entity("daily", recurrenceRule = "FREQ=DAILY;COUNT=3")
        dao.storage["daily"] = series
        api.peopleEvents = {
            ApiResponse(listOf(0L, 1L, 2L).map { day ->
                eventDto("daily", "T", 1).copy(
                    startAt = series.startAt.plusSeconds(day * 86_400).toString(),
                    endAt = series.endAt.plusSeconds(day * 86_400).toString(),
                    recurrenceRule = "FREQ=DAILY;COUNT=3",
                )
            }, null)
        }

        val result = repo.eventsForPeople(setOf("p1"), from, to, "any")

        assertFalse(result.isCached)
        assertEquals(listOf(
            Instant.parse("2026-05-14T10:00:00Z"),
            Instant.parse("2026-05-15T10:00:00Z"),
            Instant.parse("2026-05-16T10:00:00Z"),
        ), result.events.map { it.startAt })
        assertEquals(mapOf("daily" to series), dao.storage)
    }

    @Test
    fun `people filter shows pending local work instead of the server row`() = runTest {
        val from = Instant.parse("2026-05-14T00:00:00Z")
        val to = Instant.parse("2026-05-17T00:00:00Z")
        dao.storage["edited"] = entity("edited").copy(title = "Local", isDirty = true)
        dao.storage["deleted"] = entity("deleted").copy(isDirty = true, isDeleted = true)
        dao.storage["created"] = entity("created").copy(
            title = "New", isDirty = true, syncedAt = null, filterPersonIds = listOf("p1"),
        )
        api.peopleEvents = {
            ApiResponse(listOf("edited", "deleted", "other").map {
                eventDto(it, "Server", 2).copy(canEdit = true, visibility = "full")
            }, null)
        }

        val result = repo.eventsForPeople(setOf("p1"), from, to, "any")

        assertEquals(setOf("Local", "New", "Server"), result.events.map { it.title }.toSet())
        assertEquals(setOf("edited", "created", "other"), result.events.map { it.id }.toSet())
    }

    @Test
    fun `people filter uses expanded saved rows only while the server is unreachable`() = runTest {
        val from = Instant.parse("2026-05-14T00:00:00Z")
        val to = Instant.parse("2026-05-17T00:00:00Z")
        dao.storage["daily"] = entity("daily", recurrenceRule = "FREQ=DAILY;COUNT=3")
            .copy(filterPersonIds = listOf("p1"))
        dao.storage["other"] = entity("other").copy(filterPersonIds = listOf("p2"))
        api.peopleEvents = { throw IOException("offline") }

        val offline = repo.eventsForPeople(setOf("p1"), from, to, "any")

        assertTrue(offline.isCached)
        assertEquals(listOf("daily", "daily", "daily"), offline.events.map { it.id })
        assertEquals(3, offline.events.map { it.startAt }.distinct().size)

        api.peopleEvents = { ApiResponse(null, ApiError("FORBIDDEN", "Person not visible", null)) }
        val rejection = runCatching { repo.eventsForPeople(setOf("p1"), from, to, "any") }.exceptionOrNull()
        assertTrue(rejection is ApiFailureException)
    }

    @Test
    fun `createEvent stages dirty row and replaces id on api success`() = runTest {
        api.createResponse = ApiResponse(
            data = eventDto("server-1", title = "Standup", version = 1),
            error = null,
        )
        val id = repo.createEvent(draft(title = "Standup").copy(
            participantIds = listOf("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"),
            optionalParticipantIds = listOf("22222222-2222-4222-8222-222222222222"),
            attendeeSelectionLoaded = true,
        ))
        assertEquals("server-1", id)
        assertEquals(1, dao.storage.size)
        val stored = dao.storage.values.first()
        assertEquals("server-1", stored.id)
        assertEquals(false, stored.isDirty)
        assertEquals(listOf("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"), stored.participantIds)
        assertEquals(listOf("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"), api.lastCreatePayload?.get("participant_ids"))
        assertEquals(listOf("22222222-2222-4222-8222-222222222222"), api.lastCreatePayload?.get("optional_participant_ids"))
    }

    @Test
    fun `local recurrence uses server UTC instants across a device clock change`() = runTest {
        val previousZone = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
            val from = Instant.parse("2026-10-24T00:00:00Z")
            val to = Instant.parse("2026-10-27T00:00:00Z")
            val eventDao = Mockito.mock(EventDao::class.java)
            Mockito.`when`(eventDao.getEventsInRange(from, to)).thenReturn(flowOf(listOf(
                entity("daily", recurrenceRule = "FREQ=DAILY;COUNT=3").copy(
                    startAt = Instant.parse("2026-10-24T10:00:00Z"),
                    endAt = Instant.parse("2026-10-24T11:00:00Z"),
                ),
            )))
            val repository = newRepository(eventDao, api)
            assertEquals(listOf(
                Instant.parse("2026-10-24T10:00:00Z"),
                Instant.parse("2026-10-25T10:00:00Z"),
                Instant.parse("2026-10-26T10:00:00Z"),
            ), repository.getEventsInRange(from, to).first().map { it.startAt })
        } finally {
            java.util.TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun `createEvent keeps local row dirty when api fails`() = runTest {
        api.failCreate = true
        val id = repo.createEvent(draft(title = "Offline"))
        // Returned temporary id stays in store with isDirty=true.
        assertEquals(1, dao.storage.size)
        val stored = dao.storage[id]!!
        assertTrue(stored.isDirty)
    }

    @Test
    fun `updateEvent forwards selected scope and clears dirty on success`() = runTest {
        dao.storage["e1"] = entity("e1", version = 3)
        api.updateResponse = ApiResponse(eventDto("future-series", title = "Edited", version = 4), null)

        val savedId = repo.updateEvent(
            eventId = "e1",
            draft = draft(title = "Edited"),
            scope = EventEditScope.THIS_AND_FUTURE,
            occurrenceStart = Instant.parse("2026-05-14T10:00:00Z"),
        )

        assertEquals("future-series", savedId)
        assertEquals("this_and_future", api.lastUpdateScope)
        assertEquals(3, api.lastUpdatePayload?.get("version"))
        assertEquals("T", (api.lastUpdatePayload?.get("base_values") as? Map<*, *>)?.get("title"))
    assertEquals("2026-05-14T10:00:00Z", api.lastUpdateOccurrenceStart)
    assertEquals(null, api.lastUpdatePayload?.get("occurrence_start"))
        val stored = dao.storage["e1"]!!
        assertEquals(4, stored.version)
        assertEquals(false, stored.isDirty)
        assertEquals("this", stored.pendingScope)
    assertEquals(null, stored.pendingOccurrenceStart)
    }

    @Test
    fun `updateEvent records pendingScope when api fails so MutationQueue can retry`() = runTest {
        dao.storage["e1"] = entity("e1", version = 1)
        api.failUpdate = true

        val savedId = repo.updateEvent("e1", draft(title = "Try"), scope = EventEditScope.ALL)

        assertNull(savedId)
        val stored = dao.storage["e1"]!!
        assertTrue(stored.isDirty)
        assertEquals("all", stored.pendingScope)
    }

    @Test
    fun `updateEvent serializes removed label color for every recurrence scope`() = runTest {
        api.update = { _, _, _, _ -> throw RuntimeException("network") }
        listOf(
            EventEditScope.THIS,
            EventEditScope.THIS_AND_FUTURE,
            EventEditScope.ALL,
        ).forEachIndexed { index, scope ->
            val id = "colored-$index"
            dao.storage[id] = entity(id, recurrenceRule = "FREQ=WEEKLY;COUNT=4")
                .copy(labelColor = "#FF0000")

            repo.updateEvent(
                eventId = id,
                draft = draft(title = "Keep calendar color"),
                scope = scope,
                occurrenceStart = Instant.parse("2026-05-21T10:00:00Z"),
            )

            assertEquals(scope.apiValue, api.lastUpdateScope)
            assertSame(com.timeleaf.data.network.ExplicitJsonNull, api.lastUpdatePayload?.get("label_color"))
            assertTrue(com.google.gson.Gson().toJson(api.lastUpdatePayload).contains("\"label_color\":null"))
            assertFalse(com.google.gson.Gson().toJson(api.lastUpdatePayload).contains("\"description\":null"))
            assertNull(dao.storage[id]?.labelColor)
            assertTrue(dao.storage[id]!!.isDirty)
        }
    }

    @Test
    fun `online event update is not replayed concurrently by the mutation queue`() = runTest {
        com.timeleaf.data.sync.ConflictSessionBoundary.activate()
        dao.upsert(entity("e1", version = 3))
        var server = eventDto("e1", "Original", 3)
        var requests = 0
        val requestStarted = CompletableDeferred<Unit>()
        val releaseRequest = CompletableDeferred<Unit>()
        api.update = { _, _, _, changes ->
            requests++
            if (requests > 1) {
                ApiResponse(null, ApiError(
                    "CONFLICT",
                    "Version conflict",
                    mapOf("current_server_state" to mapOf("version" to server.version)),
                ))
            } else {
                requestStarted.complete(Unit)
                releaseRequest.await()
                if (changes["version"] != server.version) {
                    ApiResponse(null, ApiError(
                        "CONFLICT",
                        "Version conflict",
                        mapOf("current_server_state" to mapOf("version" to server.version)),
                    ))
                } else {
                    server = server.copy(title = changes["title"] as String, version = server.version + 1)
                    ApiResponse(server, null)
                }
            }
        }
        api.event = { ApiResponse(server, null) }
        val conflictBus = com.timeleaf.data.sync.ConflictEventBus()
        val queue = com.timeleaf.data.sync.MutationQueue(
            api,
            dao,
            Mockito.mock(com.timeleaf.data.db.dao.TaskDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            conflictBus,
        )
        val concurrentRepository = EventRepository(dao, api, scheduler, queue)
        val directUpdate = async { concurrentRepository.updateEvent("e1", draft(title = "Final title")) }
        requestStarted.await()
        val backgroundSync = async { queue.flushEvents() }
        runCurrent()
        releaseRequest.complete(Unit)
        directUpdate.await()
        backgroundSync.await()

        assertEquals(1, requests)
        assertEquals("Final title", server.title)
        assertEquals(4, server.version)
        assertEquals("Final title", dao.storage["e1"]?.title)
        assertEquals(4, dao.storage["e1"]?.version)
        assertEquals(false, dao.storage["e1"]?.isDirty)
        assertEquals(null, conflictBus.eventConflict("e1"))
    }

    @Test
    fun `updateEvent is no-op when event id unknown`() = runTest {
        repo.updateEvent("missing", draft(title = "Nope"))
        assertTrue(dao.storage.isEmpty())
        assertNull(api.lastUpdateScope)
    }

    @Test
    fun `deleteEvent stages local soft delete then removes on api success`() = runTest {
        dao.storage["e1"] = entity("e1")
        val result = repo.deleteEvent(
            "e1",
            scope = EventEditScope.THIS,
            occurrenceStart = Instant.parse("2026-05-14T10:00:00Z"),
        )
        assertEquals(EventDeleteResult.SERVER_CONFIRMED, result)
        assertTrue(dao.storage.isEmpty()) // hard delete after successful api call
        assertEquals("e1", api.lastDeleteId)
        assertEquals("this", api.lastDeleteScope)
        assertEquals("2026-05-14T10:00:00Z", api.lastDeleteOccurrenceStart)
        assertEquals(1, api.lastDeleteVersion)
    }

    @Test
    fun `deleteEvent preserves a recurring master after deleting one occurrence`() = runTest {
        val occurrence = Instant.parse("2026-05-15T10:00:00Z")
        dao.storage["e1"] = entity("e1", recurrenceRule = "FREQ=DAILY;COUNT=3")

        val result = repo.deleteEvent("e1", EventEditScope.THIS, occurrence)

        val stored = dao.storage["e1"]!!
        assertEquals(EventDeleteResult.SERVER_CONFIRMED, result)
        assertFalse(stored.isDeleted)
        assertFalse(stored.isDirty)
        assertEquals(listOf(occurrence.toString()), stored.recurrenceExceptions)
        assertEquals(2, stored.version)
    }

    @Test
    fun `deleteEvent removes moved override without resurrecting original occurrence`() = runTest {
        val occurrence = Instant.parse("2026-05-15T10:00:00Z")
        val master = entity("series", recurrenceRule = "FREQ=DAILY;COUNT=3").copy(version = 6)
        val override = entity("override", version = 2, parentEventId = "series").copy(
            startAt = Instant.parse("2026-05-16T16:00:00Z"),
            endAt = Instant.parse("2026-05-16T17:00:00Z"),
            recurrenceSeriesId = "series",
            occurrenceStart = occurrence,
            seriesVersion = 6,
        )
        dao.storage["series"] = master
        dao.storage["override"] = override

        repo.deleteEvent("override", EventEditScope.THIS, occurrence)

        assertNull(dao.storage["override"])
        assertEquals(listOf(occurrence.toString()), dao.storage["series"]?.recurrenceExceptions)
        assertEquals(6, dao.storage["series"]?.version)
    }

    @Test
    fun `deleteEvent keeps local deletion pending on version conflict`() = runTest {
        val existing = entity("e1", version = 3)
        dao.storage["e1"] = existing
        api.deleteResponse = ApiResponse(null, ApiError("CONFLICT", "Version conflict", null))

        val result = repo.deleteEvent("e1")

        assertEquals(EventDeleteResult.PENDING_SYNC, result)
        assertEquals(3, api.lastDeleteVersion)
        assertTrue(dao.storage["e1"]!!.isDeleted)
        assertTrue(dao.storage["e1"]!!.isDirty)
    }

    @Test
    fun `deleteEvent treats an event the server no longer has as deleted`() = runTest {
        dao.storage["e1"] = entity("e1")
        val notFound = HttpException(
            Response.error<Map<String, String>>(404, "".toResponseBody("text/plain".toMediaType())),
        )
        api.deleteFailure = notFound
        api.event = { throw notFound }

        val result = repo.deleteEvent("e1")

        assertEquals(EventDeleteResult.SERVER_CONFIRMED, result)
        assertNull(dao.storage["e1"])
    }

    @Test
    fun `deleteEvent leaves dirty soft-deleted row when api fails`() = runTest {
        dao.storage["e1"] = entity("e1")
        api.failDelete = true

        val result = repo.deleteEvent("e1", scope = EventEditScope.THIS_AND_FUTURE)

        val stored = dao.storage["e1"]!!
        assertEquals(EventDeleteResult.PENDING_SYNC, result)
        assertTrue(stored.isDeleted)
        assertTrue(stored.isDirty)
        assertEquals("this_and_future", stored.pendingScope)
    }

    @Test
    fun `deleteEvent restores event when api explicitly rejects deletion`() = runTest {
        val existing = entity("e1")
        dao.storage["e1"] = existing
        api.deleteResponse = ApiResponse(null, ApiError("FORBIDDEN", "Event cannot be deleted", null))

        val failure = runCatching { repo.deleteEvent("e1") }.exceptionOrNull()

        assertTrue(failure is ApiFailureException)
        assertFalse(dao.storage["e1"]!!.isDirty)
        assertFalse(dao.storage["e1"]!!.canEdit)
    }

    @Test
    fun `deleteEvent restores event on http rejection`() = runTest {
        val existing = entity("e1")
        dao.storage["e1"] = existing
        api.deleteFailure = HttpException(
            Response.error<Map<String, String>>(403, "Forbidden".toResponseBody("text/plain".toMediaType())),
        )

        val failure = runCatching { repo.deleteEvent("e1") }.exceptionOrNull()

        assertTrue(failure is ApiFailureException)
        assertFalse(dao.storage["e1"]!!.isDirty)
        assertFalse(dao.storage["e1"]!!.canEdit)
    }

    @Test
    fun `updateEvent preserves override parent id and stores pending occurrence for retry`() = runTest {
        dao.storage["e-override"] = entity(
            id = "e-override",
            version = 2,
            parentEventId = "series-1",
            recurrenceRule = null,
        )
        api.failUpdate = true

        repo.updateEvent(
            eventId = "e-override",
            draft = draft(title = "Edited override"),
            scope = EventEditScope.THIS,
            occurrenceStart = Instant.parse("2026-05-21T10:00:00Z"),
        )

        val stored = dao.storage["e-override"]!!
        assertEquals("series-1", stored.parentEventId)
        assertEquals("this", stored.pendingScope)
        assertEquals(Instant.parse("2026-05-21T10:00:00Z"), stored.pendingOccurrenceStart)
    }

    @Test
    fun `series-wide edit from an edited occurrence refreshes that occurrence and keeps its own fields`() = runTest {
        dao.storage["series"] = entity("series", version = 3, recurrenceRule = "FREQ=WEEKLY;COUNT=6")
        dao.storage["ov"] = entity("ov", version = 2, parentEventId = "series").copy(title = "Own title")
        api.updateResponse = ApiResponse(
            eventDto("series", "T", 4).copy(recurrenceRule = "FREQ=WEEKLY;COUNT=6", location = "Room B"),
            null,
        )
        api.event = { id ->
            assertEquals("ov", id)
            ApiResponse(eventDto("ov", "Own title", 3).copy(parentEventId = "series", location = "Room B"), null)
        }

        repo.updateEvent(
            "ov",
            draft("Own title").copy(location = "Room B"),
            EventEditScope.ALL,
            Instant.parse("2026-05-14T10:00:00Z"),
        )

        val occurrence = dao.storage["ov"]!!
        assertFalse(occurrence.isDirty)
        assertEquals("Own title", occurrence.title)
        assertEquals("Room B", occurrence.location)
        assertEquals("series", occurrence.parentEventId)
        assertEquals("this", occurrence.pendingScope)
        assertEquals("Room B", dao.storage["series"]!!.location)
        assertEquals("FREQ=WEEKLY;COUNT=6", dao.storage["series"]!!.recurrenceRule)
    }

    @Test
    fun `future edit from an edited occurrence keeps the earlier segment unchanged`() = runTest {
        val occurrence = Instant.parse("2026-05-28T10:00:00Z")
        dao.storage["series"] = entity("series", version = 3, recurrenceRule = "FREQ=WEEKLY;COUNT=6")
        dao.storage["ov"] = entity("ov", version = 2, parentEventId = "series").copy(
            startAt = occurrence,
            endAt = occurrence.plusSeconds(3600),
        )
        api.updateResponse = ApiResponse(
            eventDto("future", "T", 1).copy(recurrenceRule = "FREQ=WEEKLY;COUNT=4", url = "https://new.example"),
            null,
        )
        api.event = { id ->
            when (id) {
                "ov" -> ApiResponse(
                    eventDto("ov", "T", 3).copy(parentEventId = "future", url = "https://new.example"),
                    null,
                )
                "series" -> ApiResponse(
                    eventDto("series", "T", 4).copy(
                        recurrenceRule = "FREQ=WEEKLY;COUNT=2",
                        recurrenceUntil = "2026-05-28T09:59:59.999Z",
                    ),
                    null,
                )
                else -> error("Unexpected event $id")
            }
        }

        repo.updateEvent(
            "ov",
            draft("T").copy(url = "https://new.example"),
            EventEditScope.THIS_AND_FUTURE,
            occurrence,
        )

        assertFalse(dao.storage["ov"]!!.isDirty)
        assertEquals("https://new.example", dao.storage["ov"]!!.url)
        assertEquals("future", dao.storage["ov"]!!.parentEventId)
        assertEquals("https://new.example", dao.storage["future"]!!.url)
        val earlier = dao.storage["series"]!!
        assertNull(earlier.url)
        assertEquals(Instant.parse("2026-05-28T09:59:59.999Z"), earlier.recurrenceUntil)
    }

    @Test
    fun `series-wide edit opened on a later occurrence keeps the series start`() = runTest {
        val master = entity("series", recurrenceRule = "FREQ=WEEKLY;COUNT=6")
        dao.storage["series"] = master
        api.failUpdate = true
        val shown = Instant.parse("2026-05-28T10:00:00Z")
        val shownValues = master.copy(startAt = shown, endAt = shown.plusSeconds(3600)).toApiValues()

        repo.updateEvent(
            "series",
            draft("T").copy(
                startAt = shown,
                endAt = shown.plusSeconds(3600),
                location = "Room B",
                recurrenceRule = master.recurrenceRule,
                baseValues = shownValues,
            ),
            EventEditScope.ALL,
            shown,
        )

        val stored = dao.storage["series"]!!
        assertEquals(master.startAt, stored.startAt)
        assertEquals(master.endAt, stored.endAt)
        assertEquals("Room B", stored.location)
        assertTrue(stored.isDirty)
    }

    @Test
    fun `rejected event update restores the row and reports the failure`() = runTest {
        val existing = entity("e1", recurrenceRule = "FREQ=WEEKLY;COUNT=6")
        dao.storage["e1"] = existing
        api.update = { _, _, _, _ ->
            throw HttpException(
                Response.error<EventDto>(
                    400,
                    """{"error":{"code":"VALIDATION_ERROR","message":"bad"}}""".toResponseBody("application/json".toMediaType()),
                ),
            )
        }

        val failure = runCatching {
            repo.updateEvent("e1", draft("T").copy(url = "not a url"), EventEditScope.ALL)
        }.exceptionOrNull()

        assertTrue(failure is HttpException)
        assertEquals(existing, dao.storage["e1"])
    }

    @Test
    fun `updateEvent populates recurrenceUntil from rule when not explicit`() = runTest {
        dao.storage["e1"] = entity("e1")
        api.failUpdate = true

        repo.updateEvent(
            "e1",
            draft(title = "Rec", recurrenceRule = "FREQ=DAILY;UNTIL=20270101T000000Z"),
        )

        val stored = dao.storage["e1"]!!
        assertEquals(
            Instant.parse("2027-01-01T00:00:00Z"),
            stored.recurrenceUntil,
        )
    }

    @Test
    fun `online deleted occurrence is discarded instead of queued for resurrection`() = runTest {
        val occurrence = Instant.parse("2026-05-15T10:00:00Z")
        val master = entity("e1", recurrenceRule = "FREQ=DAILY;COUNT=3")
        dao.storage["e1"] = master
        api.updateResponse = ApiResponse(
            null,
            ApiError(
                "CONFLICT",
                "Occurrence deleted",
                mapOf("reason" to "target_deleted", "occurrence_start" to occurrence.toString()),
            ),
        )
        api.event = {
            ApiResponse(
                eventDto("e1", master.title, 4).copy(
                    recurrenceRule = master.recurrenceRule,
                    recurrenceExceptions = listOf(occurrence.toString()),
                ),
                null,
            )
        }

        val failure = runCatching {
            repo.updateEvent(
                "e1",
                draft("Discard this"),
                EventEditScope.THIS,
                occurrence,
            )
        }.exceptionOrNull()

        assertTrue(failure is EventTargetDeletedException)
        val stored = dao.storage["e1"]!!
        assertFalse(stored.isDirty)
        assertFalse(stored.isDeleted)
        assertEquals(master.title, stored.title)
        assertEquals(listOf(occurrence.toString()), stored.recurrenceExceptions)
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------
    private fun draft(
        title: String,
        recurrenceRule: String? = null,
    ) = EventDraft(
        calendarId = "cal-1",
        title = title,
        description = null,
        startAt = Instant.parse("2026-05-14T10:00:00Z"),
        endAt = Instant.parse("2026-05-14T11:00:00Z"),
        allDay = false,
        location = null,
        url = null,
        labelColor = null,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = null,
        reminderOffsets = emptyList(),
        status = EventStatus.CONFIRMED,
    )

    @Test
    fun `read-only events cannot be staged for editing or deletion`() = runTest {
        val readOnly = entity("readonly").copy(canEdit = false, visibility = "busy")
        dao.storage[readOnly.id] = readOnly
        assertTrue(runCatching { repo.updateEvent(readOnly.id, draft(title = "Forbidden")) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { repo.deleteEvent(readOnly.id) }.exceptionOrNull() is IllegalStateException)
        assertEquals(readOnly, dao.storage[readOnly.id])
    }

    private fun entity(
        id: String,
        version: Int = 1,
        parentEventId: String? = null,
        recurrenceRule: String? = null,
    ) = EventEntity(
        id = id,
        calendarId = "cal-1",
        createdBy = "user-1",
        title = "T",
        description = null,
        startAt = Instant.parse("2026-05-14T10:00:00Z"),
        endAt = Instant.parse("2026-05-14T11:00:00Z"),
        allDay = false,
        location = null,
        url = null,
        labelColor = null,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = null,
        parentEventId = parentEventId,
        reminderOffsets = emptyList(),
        status = "confirmed",
        version = version,
        syncedAt = Instant.parse("2026-05-13T00:00:00Z"),
        isDirty = false,
        isDeleted = false,
        pendingScope = "this",
        pendingOccurrenceStart = null,
        createdAt = Instant.parse("2026-05-13T00:00:00Z"),
        updatedAt = Instant.parse("2026-05-13T00:00:00Z"),
        canEdit = true,
    )

    private fun eventDto(id: String, title: String, version: Int) = EventDto(
        id = id,
        calendarId = "cal-1",
        createdBy = "user-1",
        title = title,
        description = null,
        startAt = "2026-05-14T10:00:00Z",
        endAt = "2026-05-14T11:00:00Z",
        allDay = false,
        location = null,
        url = null,
        labelColor = null,
        recurrenceRule = null,
        recurrenceUntil = null,
        parentEventId = null,
        reminderOffsets = emptyList(),
        status = "confirmed",
        version = version,
        createdAt = "2026-05-13T00:00:00Z",
        updatedAt = "2026-05-13T00:00:00Z",
        canEdit = true,
        visibility = "full",
    )
}

// ---------------------------------------------------------------------------
// Fakes
// ---------------------------------------------------------------------------
private class FakeEventDao : EventDao {
    val storage = mutableMapOf<String, EventEntity>()

    override fun getEventsInRange(from: Instant, to: Instant): Flow<List<EventEntity>> =
        flowOf(storage.values.filter {
            !it.isDeleted && it.startAt < to &&
                if (it.recurrenceRule == null) it.endAt >= from
                else it.recurrenceUntil == null || it.recurrenceUntil >= from
        })

    override suspend fun getEventsBetween(from: Instant, to: Instant): List<EventEntity> =
        storage.values.filter { !it.isDeleted && it.startAt >= from && it.startAt <= to }

    override suspend fun getEventsBetween(from: Instant, to: Instant, limit: Int): List<EventEntity> =
        storage.values
            .filter { !it.isDeleted && it.startAt < to && it.endAt >= from }
            .sortedBy { it.startAt }
            .take(limit)

    override suspend fun getEventById(id: String): EventEntity? =
        storage[id]?.takeUnless { it.isDeleted }

    override suspend fun getEventByIdIncludingDeleted(id: String): EventEntity? = storage[id]

    override fun observeEvent(id: String): Flow<EventEntity?> = flowOf(storage[id]?.takeUnless { it.isDeleted })

    override suspend fun getSyncedEvents(): List<EventEntity> = storage.values.filter { it.syncedAt != null }

    override suspend fun getEventsForCalendar(calendarId: String): List<EventEntity> = storage.values.filter { it.calendarId == calendarId }

    override suspend fun getDirtyEvents(): List<EventEntity> = storage.values.filter { it.isDirty }

    override suspend fun upsert(event: EventEntity) { storage[event.id] = event }
    override suspend fun upsertAll(events: List<EventEntity>) { events.forEach { storage[it.id] = it } }
    override suspend fun softDelete(id: String) { storage[id]?.let { storage[id] = it.copy(isDeleted = true, isDirty = true) } }
    override suspend fun delete(id: String) { storage.remove(id) }
    override suspend fun getReconcilableIdsInRange(calendarId: String, from: Instant, to: Instant, cutoff: Instant): List<String> =
        storage.values
            .filter {
                !it.isDirty && !it.isDeleted && it.recurrenceRule == null && it.calendarId == calendarId &&
                    it.startAt < to && it.endAt >= from && (it.syncedAt?.let { s -> s <= cutoff } ?: false)
            }
            .map { it.id }

    override suspend fun deleteByIds(ids: List<String>) { ids.forEach { storage.remove(it) } }

    override suspend fun deleteCleanByIds(ids: List<String>, cutoff: Instant) {
        ids.forEach { id ->
            val event = storage[id]
            if (event != null && !event.isDirty && event.syncedAt?.let { it <= cutoff } == true) storage.remove(id)
        }
    }
}

// The fake retains API parameters even when a test does not inspect them.
@Suppress("unused", "RedundantSuppression")
private class FakeEventApi : com.timeleaf.data.network.TimeLeafApiStub() {
    var createResponse: ApiResponse<EventDto> = ApiResponse(null, ApiError("X", "x", null))
    var updateResponse: ApiResponse<EventDto> = ApiResponse(null, ApiError("X", "x", null))
    var deleteResponse: ApiResponse<Map<String, String>> = ApiResponse(emptyMap(), null)
    var failCreate = false
    var failUpdate = false
    var failDelete = false
    var deleteFailure: Exception? = null
    var peopleEvents: () -> ApiResponse<List<EventDto>> = { error("Unexpected people events request") }
    var events: (String, String, String) -> ApiResponse<List<EventDto>> = { _, _, _ -> ApiResponse(emptyList(), null) }
    var event: suspend (String) -> ApiResponse<EventDto> = { error("Unexpected event request") }
    var update: suspend (String, String, String?, Map<String, Any?>) -> ApiResponse<EventDto> =
        { _, _, _, _ -> updateResponse }
    var lastCreatePayload: Map<String, Any?>? = null

    override suspend fun getPeopleEvents(personIds: String, start: String, end: String, match: String) = peopleEvents()

    var lastUpdateScope: String? = null
    var lastUpdateOccurrenceStart: String? = null
    var lastUpdatePayload: Map<String, Any?>? = null
    var lastDeleteId: String? = null
    var lastDeleteScope: String? = null
    var lastDeleteOccurrenceStart: String? = null
    var lastDeleteVersion: Int? = null

    override suspend fun register(request: RegisterRequest): ApiResponse<AuthResponse> = unsupported()
    override suspend fun login(request: LoginRequest): ApiResponse<AuthResponse> = unsupported()
    override suspend fun refresh(request: com.timeleaf.data.network.RefreshRequest): ApiResponse<TokenResponse> = unsupported()
    override suspend fun logout(request: com.timeleaf.data.network.LogoutRequest): ApiResponse<Map<String, String>> = unsupported()
    override suspend fun getMe(): ApiResponse<UserDto> = unsupported()
    override suspend fun getUsersMe(): ApiResponse<UserDto> = unsupported()
    override suspend fun updateMe(changes: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<UserDto> = unsupported()
    override suspend fun updateMe(changes: com.timeleaf.data.network.UpdateUserRequest): ApiResponse<UserDto> = unsupported()
    override suspend fun getCalendars(): ApiResponse<List<CalendarDto>> = unsupported()
    override suspend fun createCalendar(calendar: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<CalendarDto> = unsupported()
    override suspend fun updateCalendar(id: String, changes: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<CalendarDto> = unsupported()
    override suspend fun deleteCalendar(id: String): Response<Unit> = Response.success(null)

    override suspend fun getEvents(calendarId: String, start: String, end: String): ApiResponse<List<EventDto>> =
        events(calendarId, start, end)

    override suspend fun getEvent(id: String): ApiResponse<EventDto> = event(id)

    override suspend fun searchEvents(query: String, limit: Int): ApiResponse<List<EventDto>> =
        ApiResponse(emptyList(), null)

    override suspend fun createEvent(event: Map<String, Any?>): ApiResponse<EventDto> {
        if (failCreate) throw IOException("network")
        lastCreatePayload = event
        return createResponse
    }

    override suspend fun updateEvent(
        id: String,
        scope: String,
        occurrenceStart: String?,
        changes: Map<String, Any?>,
    ): ApiResponse<EventDto> {
        if (failUpdate) throw RuntimeException("network")
        lastUpdateScope = scope
        lastUpdateOccurrenceStart = occurrenceStart
        lastUpdatePayload = changes
        return update(id, scope, occurrenceStart, changes)
    }

    override suspend fun deleteEvent(id: String, scope: String, occurrenceStart: String?, version: Int?): ApiResponse<Map<String, String>> {
        if (failDelete) throw RuntimeException("network")
        deleteFailure?.let { throw it }
        lastDeleteId = id
        lastDeleteScope = scope
        lastDeleteOccurrenceStart = occurrenceStart
        lastDeleteVersion = version
        return deleteResponse
    }

    override suspend fun downloadEventAttachment(eventId: String, attachmentId: String) = error("not used")
    override suspend fun deleteEventAttachment(eventId: String, attachmentId: String) = error("not used")
    override suspend fun uploadEventAttachment(id: String, file: okhttp3.MultipartBody.Part): ApiResponse<com.timeleaf.data.network.EventAttachmentDto> =
        unsupported()

    override suspend fun getEventAttachments(eventId: String): ApiResponse<List<com.timeleaf.data.network.EventAttachmentDto>> =
        unsupported()

    override suspend fun getTasks(status: String?, assignee: String?, calendarId: String?, due: String?) = ApiResponse(emptyList<TaskDto>(), null)
    override suspend fun createTask(task: Map<String, Any?>): ApiResponse<TaskDto> = unsupported()
    override suspend fun updateTask(
        id: String,
        scope: String,
        occurrenceDueDate: String?,
        changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<TaskDto> = unsupported()
    override suspend fun deleteTask(id: String, scope: String, occurrenceDueDate: String?, version: Int?): ApiResponse<Map<String, String>> = unsupported()
    override suspend fun getSubtasks(taskId: String): ApiResponse<com.timeleaf.data.network.SubtasksResponse> = unsupported()
    override suspend fun createSubtask(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<com.timeleaf.data.network.SubtaskDto> = unsupported()
    override suspend fun updateSubtask(taskId: String, subId: String, body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<com.timeleaf.data.network.SubtaskDto> = unsupported()
    override suspend fun deleteSubtask(taskId: String, subId: String): ApiResponse<Map<String, String>> = unsupported()
    override suspend fun getTaskComments(taskId: String, limit: Int, offset: Int): ApiResponse<com.timeleaf.data.network.TaskCommentsResponse> = unsupported()
    override suspend fun createTaskComment(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<com.timeleaf.data.network.TaskCommentDto> = unsupported()
    override suspend fun updateTaskComment(taskId: String, commentId: String, body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<com.timeleaf.data.network.TaskCommentDto> = unsupported()
    override suspend fun deleteTaskComment(taskId: String, commentId: String): ApiResponse<Map<String, String>> = unsupported()
    override suspend fun getChanges(updatedAfter: String): ApiResponse<SyncChanges> = unsupported()
    override suspend fun getCalendarMembers(id: String): ApiResponse<com.timeleaf.data.network.MembersResponse> = unsupported()
    override suspend fun updateMemberRole(id: String, memberId: String, body: Map<String, String>): ApiResponse<com.timeleaf.data.network.CalendarMemberDto> = unsupported()
    override suspend fun removeMember(id: String, memberId: String): Response<Unit> = Response.success(null)
    override suspend fun inviteUser(id: String, body: Map<String, String>): ApiResponse<com.timeleaf.data.network.CalendarMemberDto> = unsupported()
    override suspend fun getPendingInvites(): ApiResponse<com.timeleaf.data.network.PendingInvitesResponse> = unsupported()
    override suspend fun respondToInvite(id: String, inviteId: String, body: Map<String, String>): ApiResponse<com.timeleaf.data.network.CalendarMemberDto> = unsupported()
    override suspend fun getNotifications(cursor: String?, limit: Int): ApiResponse<com.timeleaf.data.network.NotificationPageDto> =
        ApiResponse(com.timeleaf.data.network.NotificationPageDto(emptyList(), null), null)
    override suspend fun markNotificationRead(id: String): ApiResponse<NotificationDto> = unsupported()
    override suspend fun markAllNotificationsRead(): ApiResponse<Map<String, Any?>> = unsupported()
    override suspend fun getUnreadNotificationCount(): ApiResponse<UnreadCountDto> = unsupported()
    override suspend fun putPushDevice(request: PushDeviceUpsertRequest): ApiResponse<PushDeviceDto> = unsupported()
    override suspend fun deletePushDevice(instanceId: String): Response<Unit> = Response.success(null)
    override suspend fun getEventComments(eventId: String, cursor: String?, limit: Int?): ApiResponse<com.timeleaf.data.network.EventCommentPageDto> = unsupported()
    override suspend fun createEventComment(eventId: String, request: com.timeleaf.data.network.CreateEventCommentRequest): ApiResponse<com.timeleaf.data.network.EventCommentDto> = unsupported()
    override suspend fun updateEventComment(eventId: String, commentId: String, request: com.timeleaf.data.network.UpdateEventCommentRequest): ApiResponse<com.timeleaf.data.network.EventCommentDto> = unsupported()
    override suspend fun deleteEventComment(eventId: String, commentId: String): ApiResponse<Map<String, String>> = unsupported()
    override suspend fun getEventReactions(eventId: String): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> = unsupported()
    override suspend fun addEventReaction(eventId: String, request: com.timeleaf.data.network.AddReactionRequest): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> = unsupported()
    override suspend fun removeEventReaction(eventId: String, emoji: String): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> = unsupported()
    override suspend fun getMemos(calendarId: String): ApiResponse<List<com.timeleaf.data.network.MemoDto>> = unsupported()
    override suspend fun createMemo(calendarId: String, request: com.timeleaf.data.network.CreateMemoRequest): ApiResponse<com.timeleaf.data.network.MemoDto> = unsupported()
    override suspend fun updateMemo(id: String, request: com.timeleaf.data.network.UpdateMemoRequest): ApiResponse<com.timeleaf.data.network.MemoDto> = unsupported()
    override suspend fun deleteMemo(id: String): Response<Unit> = Response.success(null)

    private fun <T> unsupported(): ApiResponse<T> = throw UnsupportedOperationException("not used in tests")
}
