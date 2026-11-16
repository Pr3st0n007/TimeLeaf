package com.timeleaf.data.repository

import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.dao.SubtaskDao
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.SubtaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.ConflictSessionBoundary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class SubtaskRepositoryTest {
    private val dao = mockk<SubtaskDao>(relaxed = true)
    private val api = mockk<TimeLeafApi>()
    private val repository = SubtaskRepository(dao, api)

    @Before
    fun startSession() {
        ConflictSessionBoundary.activate()
    }

    @Test
    fun `offline create remains queued when pending changes are flushed`() = runTest {
        val pending = SubtaskEntity(
            id = "local-subtask",
            taskId = "task",
            createdBy = "",
            title = "Offline subtask",
            position = 1,
            createdAt = Instant.parse("2026-11-16T00:00:00Z"),
            updatedAt = Instant.parse("2026-11-16T00:00:00Z"),
            isDirty = true,
        )
        coEvery { dao.getAllDirtySubtasks() } returns listOf(pending)
        coEvery { api.createSubtask(any(), any()) } throws IOException("offline")

        assertThat(repository.hasPendingChanges()).isTrue()
        repository.flushPendingChanges()

        coVerify(exactly = 0) { dao.replaceIfUnchanged(any(), any()) }
        coVerify(exactly = 0) { dao.delete(pending.id) }
    }

    @Test
    fun `pending create is replaced with clean server row after reconnect`() = runTest {
        val pending = SubtaskEntity(
            id = "local-subtask",
            taskId = "task",
            createdBy = "",
            title = "Offline subtask",
            position = 1,
            createdAt = Instant.parse("2026-11-16T00:00:00Z"),
            updatedAt = Instant.parse("2026-11-16T00:00:00Z"),
            isDirty = true,
        )
        val remote = SubtaskDto(
            id = "server-subtask",
            taskId = "task",
            title = pending.title,
            isDone = false,
            position = pending.position,
            createdBy = "user",
            createdAt = "2026-11-16T00:00:00Z",
            updatedAt = "2026-11-16T00:00:00Z",
        )
        coEvery { dao.getAllDirtySubtasks() } returns listOf(pending)
        coEvery { api.createSubtask(any(), any()) } returns ApiResponse(remote, null)

        repository.flushPendingChanges()

        coVerify {
            dao.replaceIfUnchanged(
                pending,
                match { it.id == remote.id && !it.isDirty && it.syncedAt != null },
            )
        }
    }
}
