package com.timeleaf.data.db.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.entity.TaskEntity
import kotlinx.coroutines.flow.first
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
class TaskDaoTest {

    private lateinit var db: TimeLeafDatabase
    private lateinit var dao: TaskDao

    private fun task(
        id: String,
        title: String = "Task $id",
        description: String? = null,
        status: String = "open",
        dueDate: String? = null,
        isDeleted: Boolean = false,
    ) = TaskEntity(
        id = id,
        calendarId = "calendar-1",
        createdBy = "user1",
        assignedTo = null,
        title = title,
        description = description,
        priority = "medium",
        dueDate = dueDate,
        status = status,
        version = 1,
        syncedAt = Instant.parse("2025-01-01T00:00:00Z"),
        isDirty = false,
        isDeleted = isDeleted,
        createdAt = Instant.parse("2025-01-01T00:00:00Z"),
        updatedAt = Instant.parse("2025-01-01T00:00:00Z"),
    )

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, TimeLeafDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.taskDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun observeAll_returnsAllNonDeletedWhenStatusesEmpty() = runTest {
        dao.upsert(task("a", status = "open"))
        dao.upsert(task("b", status = "done"))
        dao.upsert(task("c", status = "cancelled", isDeleted = true))

        val result = dao.observeAll(
            statuses = emptyList(),
            statusesEmpty = 1,
            query = "",
            queryEmpty = 1,
        ).first()

        assertThat(result.map { it.id }).containsExactly("a", "b")
    }

    @Test
    fun observeAll_filtersByStatuses() = runTest {
        dao.upsert(task("a", status = "open"))
        dao.upsert(task("b", status = "done"))
        dao.upsert(task("c", status = "in_progress"))

        val result = dao.observeAll(
            statuses = listOf("open", "in_progress"),
            statusesEmpty = 0,
            query = "",
            queryEmpty = 1,
        ).first()

        assertThat(result.map { it.id }).containsExactly("a", "c")
    }

    @Test
    fun observeAll_filtersByQueryCaseInsensitivelyOnTitleAndDescription() = runTest {
        dao.upsert(task("a", title = "Buy Milk"))
        dao.upsert(task("b", title = "Walk dog", description = "Remember the LEASH"))
        dao.upsert(task("c", title = "Other"))

        val result = dao.observeAll(
            statuses = emptyList(),
            statusesEmpty = 1,
            query = "leash",
            queryEmpty = 0,
        ).first()

        assertThat(result.map { it.id }).containsExactly("b")
    }

    @Test
    fun observeAll_excludesSoftDeleted() = runTest {
        dao.upsert(task("a", status = "open"))
        dao.upsert(task("b", status = "open", isDeleted = true))

        val result = dao.observeAll(
            statuses = listOf("open"),
            statusesEmpty = 0,
            query = "",
            queryEmpty = 1,
        ).first()

        assertThat(result.map { it.id }).containsExactly("a")
    }

    @Test
    fun delete_removesRow() = runTest {
        dao.upsert(task("a"))
        dao.delete("a")

        val result = dao.observeAll(
            statuses = emptyList(),
            statusesEmpty = 1,
            query = "",
            queryEmpty = 1,
        ).first()

        assertThat(result).isEmpty()
    }

    @Test
    fun conflictWritesDoNotReplaceNewerDirtyEdits() = runTest {
        val original = task("a").copy(isDirty = true)
        val edited = original.copy(title = "newer local edit")
        val server = original.copy(title = "server", version = 2, isDirty = false)
        dao.upsert(edited)
        assertThat(dao.replaceIfUnchanged(original, server)).isFalse()
        assertThat(dao.applySyncedUpdate(original, server, null)).isFalse()
        assertThat(dao.deleteIfUnchanged(original)).isFalse()
        assertThat(dao.getTaskByIdIncludingDeleted("a")).isEqualTo(edited)
    }

    @Test
    fun conflictWriteRestoresDirtyTombstone() = runTest {
        val deleted = task("a").copy(isDirty = true, isDeleted = true)
        val server = task("a").copy(title = "server", version = 2)
        dao.upsert(deleted)
        assertThat(dao.replaceIfUnchanged(deleted, server)).isTrue()
        assertThat(dao.getTaskByIdIncludingDeleted("a")).isEqualTo(server)
    }

    @Test
    fun remotePullAndDeleteCannotOverwriteDirtyTask() = runTest {
        val local = task("a").copy(isDirty = true, title = "offline")
        dao.upsert(local)
        assertThat(dao.upsertRemoteIfClean(task("a"))).isFalse()
        assertThat(dao.deleteRemoteIfClean("a")).isFalse()
        assertThat(dao.getTaskByIdIncludingDeleted("a")).isEqualTo(local)
    }
}
