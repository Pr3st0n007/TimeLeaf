package com.timeleaf.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.OfflineCacheSnapshotEntity
import com.timeleaf.data.db.entity.PendingAttendeeMutationEntity
import com.timeleaf.data.network.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OfflineCollaborationRepositoryTest {
    @get:Rule val session = SessionStoreTestRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dao = mockk<CollaborationDao>(relaxed = true)
    private val inviteeDao = mockk<CalendarInviteeDao>(relaxed = true)
    private val eventDao = mockk<EventDao>(relaxed = true)
    private val api = mockk<TimeLeafApi>()
    private lateinit var repository: OfflineCollaborationRepository

    @Before
    fun setUp() {
        SessionStore.saveSession(context, "token", "User", "user@example.test", "owner")
        repository = OfflineCollaborationRepository(context, dao, inviteeDao, eventDao, api)
    }

    @Test
    fun `successful empty people list remains distinguishable from never loaded data`() = runTest {
        val snapshots = mutableMapOf<String, OfflineCacheSnapshotEntity>()
        coEvery { dao.snapshot("owner", CollaborationDao.PEOPLE_KEY) } answers {
            snapshots[secondArg<String>()]
        }
        coEvery { dao.replacePeople("owner", emptyList(), any()) } answers {
            snapshots[CollaborationDao.PEOPLE_KEY] =
                OfflineCacheSnapshotEntity("owner", CollaborationDao.PEOPLE_KEY, thirdArg<Long>())
        }
        coEvery { dao.people("owner") } returns emptyList()
        coEvery { api.getPeople() } returns ApiResponse(emptyList(), null)

        assertThat(repository.people().isCached).isFalse()
        coEvery { api.getPeople() } throws IOException("offline")

        val offline = repository.people()
        assertThat(offline.values).isEmpty()
        assertThat(offline.isCached).isTrue()
    }

    @Test
    fun `never loaded data is not presented as an empty list`() = runTest {
        coEvery { dao.snapshot("owner", CollaborationDao.PEOPLE_KEY) } returns null
        coEvery { api.getPeople() } throws IOException("offline")

        val failure = runCatching { repository.people() }.exceptionOrNull()

        assertThat(failure).isInstanceOf(OfflineCacheUnavailableException::class.java)
    }

    @Test
    fun `cache owner key prevents another account from reading prior people`() = runTest {
        coEvery { dao.snapshot("other-owner", CollaborationDao.PEOPLE_KEY) } returns null
        coEvery { api.getPeople() } throws IOException("offline")
        SessionStore.saveSession(context, "token-2", "Other", "other@example.test", "other-owner")

        val failure = runCatching { repository.people() }.exceptionOrNull()

        assertThat(failure).isInstanceOf(OfflineCacheUnavailableException::class.java)
        coVerify(exactly = 0) { dao.people("owner") }
    }

    @Test
    fun `event-only preload batches do not erase successfully loaded metadata`() = runTest {
        repository.applySnapshot(
            OfflineCollaborationSnapshotDto(
                people = emptyList(),
                groups = emptyList(),
                personDetails = emptyList(),
                groupMembers = emptyList(),
                calendarInvitees = emptyList(),
                eventAttendees = emptyList(),
                unavailableEventIds = emptyList(),
            ),
            includeMetadata = false,
        )

        coVerify(exactly = 0) { dao.replacePeople(any(), any(), any()) }
        coVerify(exactly = 0) { dao.replaceGroups(any(), any(), any()) }
    }

    @Test
    fun `offline participant selection persists an immutable baseline and local intent`() = runTest {
        val base = EventAttendeeDto(
            id = "attendee-old",
            eventId = "event",
            userId = "old-person",
            responseStatus = "accepted",
            displayName = "Old person",
            isOptional = false,
        )
        val event = eventEntity()
        coEvery { dao.pendingAttendeeMutation("owner", "event") } returns null
        coEvery { dao.snapshot("owner", CollaborationDao.eventAttendeesKey("event")) } returns
            OfflineCacheSnapshotEntity("owner", CollaborationDao.eventAttendeesKey("event"), 10)
        coEvery { dao.eventAttendees("owner", "event") } returns emptyList()
        coEvery { api.getEventAttendees("event") } throws IOException("offline")
        coEvery { eventDao.getEventById("event") } returns event
        coEvery { eventDao.getEventByIdIncludingDeleted("event") } returns event
        coEvery { dao.eventAttendees("owner", "event") } returns listOf(base.let {
            com.timeleaf.data.db.entity.CachedEventAttendeeEntity(
                "owner", "event", it.id, it.userId, it.responseStatus, it.displayName, it.isOptional,
            )
        })
        val mutation = slot<PendingAttendeeMutationEntity>()
        coEvery { dao.upsertPendingAttendeeMutation(capture(mutation)) } returns Unit

        repository.stageParticipantSelection("event", setOf("new-person"), setOf("new-person"))

        assertThat(mutation.captured.expectedAttendeesJson).contains("old-person")
        assertThat(mutation.captured.baseAttendeesJson).contains("old-person")
        assertThat(mutation.captured.desiredAttendeesJson).contains("new-person")
        coVerify {
            eventDao.upsert(match {
                it.id == "event" && it.isDirty && it.attendeeSyncPending &&
                    it.participantIds == listOf("new-person")
            })
        }
    }

    @Test
    fun `keep mine request only applies the original local delta to a rebased roster`() {
        val a = EventAttendeeDto("a-row", "event", "a", "pending", "A", false)
        val b = EventAttendeeDto("b-row", "event", "b", "pending", "B", false)
        val c = EventAttendeeDto("c-row", "event", "c", "accepted", "C", false)
        val mutation = PendingAttendeeMutation(
            eventId = "event",
            baseAttendees = listOf(a, b),
            expectedAttendees = listOf(a, b, c),
            desiredAttendees = listOf(a),
            queuedAt = 1,
            attemptCount = 1,
            lastErrorCode = "CONFLICT",
            lastErrorMessage = "changed",
        )

        val request = repository.attendeeMutationRequestFor(mutation)

        assertThat(request.removals).containsExactly("b")
        assertThat(request.additions).isEmpty()
        assertThat(request.expectedAttendees.map { it.userId }).containsExactly("a", "b", "c")
    }

    private fun eventEntity() = EventEntity(
        id = "event",
        calendarId = "calendar",
        createdBy = "owner",
        title = "Event",
        description = null,
        startAt = Instant.parse("2026-01-01T10:00:00Z"),
        endAt = Instant.parse("2026-01-01T11:00:00Z"),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = "confirmed",
        version = 1,
        syncedAt = Instant.parse("2026-01-01T00:00:00Z"),
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        updatedAt = Instant.parse("2026-01-01T00:00:00Z"),
        canEdit = true,
        visibility = "full",
    )
}
