package com.timeleaf.data.db.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.EventDraft
import com.timeleaf.data.repository.EventRepository
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import org.mockito.Mockito
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EventDaoTest {
    private lateinit var db: TimeLeafDatabase
    private lateinit var dao: EventDao
    private val now = Instant.parse("2026-05-14T10:00:00Z")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            TimeLeafDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = db.eventDao()
    }

    @After
    fun tearDown() = db.close()

    private fun event(id: String) = EventEntity(
        id = id,
        calendarId = "calendar",
        createdBy = "user",
        title = "Original",
        description = null,
        startAt = now,
        endAt = now.plusSeconds(3600),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = "confirmed",
        version = 1,
        syncedAt = now,
        createdAt = now,
        updatedAt = now,
        canEdit = true,
    )

    @Test
    fun remoteUpsertPreservesPendingDelete() = runTest {
        val pending = event("event").copy(isDirty = true, isDeleted = true)
        dao.upsert(pending)

        assertThat(dao.upsertRemoteIfClean(event("event").copy(title = "Server"))).isFalse()
        assertThat(dao.getEventByIdIncludingDeleted("event")).isEqualTo(pending)
    }

    @Test
    fun remoteDeletePreservesPendingEventChanges() = runTest {
        val pending = event("event").copy(title = "Local", isDirty = true)
        dao.upsert(pending)

        assertThat(dao.deleteRemoteIfClean("event")).isFalse()
        assertThat(dao.getEventByIdIncludingDeleted("event")).isEqualTo(pending)
    }

    @Test
    fun syncedCreateDoesNotReplaceAChangedLocalDraft() = runTest {
        val original = event("local").copy(syncedAt = null, isDirty = true)
        val edited = original.copy(title = "Newer local edit")
        val server = original.copy(id = "server", syncedAt = now, isDirty = false)
        dao.upsert(original)
        dao.upsert(edited)

        assertThat(dao.applySyncedCreate(original, server)).isFalse()
        assertThat(dao.getEventByIdIncludingDeleted("local")).isEqualTo(edited)
        assertThat(dao.getEventByIdIncludingDeleted("server")).isNull()
    }

    @Test
    fun reconciliationDoesNotDeleteRowsDirtiedAfterSelection() = runTest {
        dao.upsert(event("event"))
        val selected = dao.getReconcilableIdsInRange("calendar", now.minusSeconds(1), now.plusSeconds(7200), now)
        dao.upsert(event("event").copy(title = "Local", isDirty = true))

        dao.deleteCleanByIds(selected, now)

        assertThat(dao.getEventById("event")?.title).isEqualTo("Local")
    }

    @Test
    fun successfulOnlineUpdateIsAcknowledgedAfterRoomInstantRoundTripAndNotFlushedAgain() = runTest {
        ConflictSessionBoundary.activate()
        val existing = event("event").copy(
            recurrenceRule = "FREQ=DAILY;COUNT=3",
            version = 7,
            updatedAt = Instant.parse("2026-05-13T12:00:00.123456789Z"),
        )
        dao.upsert(existing)
        val api = Mockito.mock(TimeLeafApi::class.java)
        val response = dto().copy(
            parentEventId = "event",
            recurrenceSeriesId = "event",
            occurrenceStart = "2026-05-15T10:00:00.000Z",
            seriesVersion = 8,
            startAt = "2026-05-15T16:00:00Z",
            endAt = "2026-05-15T17:00:00Z",
        )
        Mockito.`when`(api.updateEvent(
            Mockito.anyString(),
            Mockito.anyString(),
            Mockito.anyString(),
            Mockito.anyMap(),
        )).thenReturn(ApiResponse(response, null))
        val bus = com.timeleaf.data.sync.ConflictEventBus()
        val queue = com.timeleaf.data.sync.MutationQueue(
            api,
            dao,
            Mockito.mock(com.timeleaf.data.db.dao.TaskDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            bus,
        )
        val repository = EventRepository(
            dao,
            api,
            Mockito.mock(ReminderScheduler::class.java),
            queue,
        )

        repository.updateEvent(
            "event",
            EventDraft(
                calendarId = "calendar",
                title = "Changed",
                description = null,
                startAt = Instant.parse("2026-05-15T10:00:00Z"),
                endAt = Instant.parse("2026-05-15T11:00:00Z"),
                allDay = false,
                location = null,
                url = null,
                labelColor = null,
                recurrenceRule = existing.recurrenceRule,
                recurrenceUntil = null,
                reminderOffsets = emptyList(),
                status = EventStatus.CONFIRMED,
            ),
            occurrenceStart = Instant.parse("2026-05-15T10:00:00Z"),
        )
        queue.flushEvents()

        assertThat(dao.getDirtyEvents()).isEmpty()
        Mockito.verify(api, Mockito.times(1)).updateEvent(
            Mockito.anyString(),
            Mockito.anyString(),
            Mockito.anyString(),
            Mockito.anyMap(),
        )
        assertThat(dao.getEventByIdIncludingDeleted("event")?.version).isEqualTo(8)
        assertThat(dao.getEventByIdIncludingDeleted("event")?.title).isEqualTo("Original")
        assertThat(dao.getEventByIdIncludingDeleted("override")?.version).isEqualTo(1)
        assertThat(dao.getEventByIdIncludingDeleted("override")?.occurrenceStart.toString())
            .isEqualTo("2026-05-15T10:00:00Z")
        val occurrences = repository.getEventsInRange(
            Instant.parse("2026-05-15T00:00:00Z"),
            Instant.parse("2026-05-16T00:00:00Z"),
        ).first()
        assertThat(occurrences.map { it.startAt }).containsExactly(
            Instant.parse("2026-05-15T16:00:00Z"),
        )
    }

    @Test
    fun successfulOnlineDeleteIsAcknowledgedAfterRoomInstantRoundTripAndNotFlushedAgain() = runTest {
        ConflictSessionBoundary.activate()
        dao.upsert(event("event"))
        val api = Mockito.mock(TimeLeafApi::class.java)
        Mockito.`when`(api.deleteEvent("event", "this", null, 1))
            .thenReturn(ApiResponse(mapOf("message" to "Event deleted"), null))
        val bus = com.timeleaf.data.sync.ConflictEventBus()
        val queue = com.timeleaf.data.sync.MutationQueue(
            api,
            dao,
            Mockito.mock(com.timeleaf.data.db.dao.TaskDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            bus,
        )
        val repository = EventRepository(dao, api, Mockito.mock(ReminderScheduler::class.java), queue)

        val result = repository.deleteEvent("event")
        queue.flushEvents()

        assertThat(result).isEqualTo(com.timeleaf.data.repository.EventDeleteResult.SERVER_CONFIRMED)
        assertThat(dao.getEventByIdIncludingDeleted("event")).isNull()
        assertThat(bus.eventConflicts.value).isEmpty()
        Mockito.verify(api, Mockito.times(1)).deleteEvent("event", "this", null, 1)
    }

    private fun dto() = EventDto(
        id = "override",
        calendarId = "calendar",
        createdBy = "user",
        title = "Changed",
        description = null,
        startAt = "2026-05-15T10:00:00Z",
        endAt = "2026-05-15T11:00:00Z",
        allDay = false,
        location = null,
        url = null,
        labelColor = null,
        recurrenceRule = null,
        recurrenceUntil = null,
        parentEventId = null,
        reminderOffsets = emptyList(),
        status = "confirmed",
        version = 1,
        createdAt = "2026-05-13T00:00:00Z",
        updatedAt = "2026-05-13T00:00:00Z",
        canEdit = true,
        visibility = "full",
    )
}
