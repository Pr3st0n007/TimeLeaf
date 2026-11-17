package com.timeleaf.data.db.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.entity.EventEntity
import kotlinx.coroutines.test.runTest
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
}
