package com.timeleaf.data.db.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.entity.CachedPersonEntity
import com.timeleaf.data.db.entity.PendingAttendeeMutationEntity
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CollaborationDaoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `people and pending attendee intent survive a database reopen`() = runTest {
        val name = "collaboration-reopen.db"
        context.deleteDatabase(name)
        val first = Room.databaseBuilder(context, TimeLeafDatabase::class.java, name).build()
        val dao = first.collaborationDao()
        dao.replacePeople(
            "owner",
            listOf(CachedPersonEntity("owner", "person", "user", "Person", true, false)),
            10,
        )
        dao.upsertPendingAttendeeMutation(
            PendingAttendeeMutationEntity(
                ownerUserId = "owner",
                eventId = "event",
                baseAttendeesJson = "[]",
                expectedAttendeesJson = "[]",
                desiredAttendeesJson = "[]",
                queuedAt = 20,
                attemptCount = 2,
                lastErrorCode = "RETRY",
                lastErrorMessage = "offline",
            ),
        )
        first.close()

        val reopened = Room.databaseBuilder(context, TimeLeafDatabase::class.java, name).build()
        val reloaded = reopened.collaborationDao()
        assertThat(reloaded.people("owner").map { it.id }).containsExactly("person")
        assertThat(reloaded.people("other-owner")).isEmpty()
        assertThat(reloaded.snapshot("owner", CollaborationDao.PEOPLE_KEY)?.loadedAt).isEqualTo(10)
        assertThat(reloaded.pendingAttendeeMutation("owner", "event")?.attemptCount).isEqualTo(2)
        reopened.close()
        context.deleteDatabase(name)
    }
}
