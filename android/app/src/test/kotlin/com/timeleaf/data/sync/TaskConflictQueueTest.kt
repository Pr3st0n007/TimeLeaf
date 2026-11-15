package com.timeleaf.data.sync

import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.toEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.Before
import retrofit2.HttpException
import retrofit2.Response

class TaskConflictQueueTest {
    @Before
    fun startSession() { ConflictSessionBoundary.activate() }
    private val dto = TaskDto(
        id = "task", calendarId = "cal", createdBy = "user", assignedTo = null,
        title = "Server", description = null, priority = "medium", dueDate = "2026-11-15",
        status = "open", version = 4, createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z",
    )
    private val dao = mockk<TaskDao>(relaxed = true)
    private val api = mockk<TimeLeafApi>(relaxed = true)
    private val bus = ConflictEventBus()
    private val queue = MutationQueue(api, mockk<EventDao>(relaxed = true), dao,
        mockk<NotificationDao>(relaxed = true), mockk<CalendarDao>(relaxed = true),
        mockk<ConflictResolver>(relaxed = true), bus)
    private var local = dto.toEntity().copy(
        title = "Local", version = 3, isDirty = true,
        pendingScope = "this_and_future", pendingOccurrenceDueDate = "2026-11-16",
        pendingTaskChanges = """{"title":"Scoped edit","description":null}""",
    )

    private fun setup() {
        coEvery { dao.getDirtyTasks() } coAnswers { if (local.isDirty) listOf(local) else emptyList() }
        coEvery { dao.getTaskByIdIncludingDeleted("task") } coAnswers { local }
        coEvery { dao.replaceIfUnchanged(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }
        coEvery { api.getTasks(any(), any(), any(), any()) } coAnswers { ApiResponse(listOf(dto), null) }
    }

    private fun conflictException(): HttpException = HttpException(Response.error<Any>(409,
        """{"error":{"code":"CONFLICT","details":{"current_server_state":{"id":"task","title":"Server","version":4}}}}""".toResponseBody()))

    @Test
    fun `http update conflict retains scoped changes and does not retry before decision`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        assertThat(conflict.serverVersion).isEqualTo(4)
        assertThat(conflict.localChanges["title"]).isEqualTo("Scoped edit")
        assertThat(conflict.localChanges["occurrence_due_date"]).isEqualTo("2026-11-16")
        assertThat(local.isDirty).isTrue()
        coVerify(exactly = 1) { api.updateTask(any(), any(), any(), any()) }
    }

    @Test
    fun `server choice restores deleted task only after matching full snapshot`() = runTest {
        local = local.copy(isDeleted = true)
        setup()
        coEvery { api.deleteTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        assertThat(conflict.localChanges["delete"]).isEqualTo(true)
        assertThat(queue.resolveTaskConflict(conflict, true)).isTrue()
        assertThat(local.isDeleted).isFalse()
        assertThat(local.isDirty).isFalse()
        assertThat(local.title).isEqualTo("Server")
        assertThat(bus.taskConflict("task")).isNull()
    }

    @Test
    fun `newer server or changed local state requires review without discarding changes`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        coEvery { api.getTasks(any(), any(), any(), any()) } returns ApiResponse(listOf(dto.copy(version = 5)), null)
        assertThat(queue.resolveTaskConflict(conflict, true)).isFalse()
        assertThat(bus.taskConflict("task")!!.serverVersion).isEqualTo(5)
        assertThat(local.isDirty).isTrue()
        local = local.copy(title = "New local edit")
        assertThat(queue.resolveTaskConflict(bus.taskConflict("task")!!, true)).isFalse()
        assertThat(bus.taskConflict("task")!!.localTask).isEqualTo(local)
    }

    @Test
    fun `keep mine rebases and retries while a new conflict stays visible`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        assertThat(queue.resolveTaskConflict(conflict, false)).isFalse()
        assertThat(local.version).isEqualTo(4)
        assertThat(local.pendingTaskChanges).isEqualTo(conflict.localTask!!.pendingTaskChanges)
        assertThat(local.isDirty).isTrue()
        assertThat(bus.taskConflict("task")).isNotNull()
        coVerify(exactly = 2) { api.updateTask(any(), any(), any(), any()) }
    }

    @Test
    fun `keeping a conflict does not flush unrelated pending creates`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        val pendingCreate = local.copy(id = "local-create", syncedAt = null)
        coEvery { dao.getDirtyTasks() } coAnswers { listOf(local, pendingCreate) }

        assertThat(queue.resolveTaskConflict(conflict, false)).isFalse()

        coVerify(exactly = 0) { api.createTask(any()) }
        assertThat(pendingCreate.isDirty).isTrue()
    }

    @Test
    fun `failed keep mine retry stays visible and can be retried successfully`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        coEvery { api.updateTask(any(), any(), any(), any()) } throws java.io.IOException("offline")

        assertThat(queue.resolveTaskConflict(conflict, false)).isFalse()

        val pending = bus.taskConflict("task")!!
        assertThat(pending.localTask).isEqualTo(local)
        assertThat(local.version).isEqualTo(4)
        assertThat(local.isDirty).isTrue()
        assertThat(local.pendingTaskChanges).isEqualTo(conflict.localTask!!.pendingTaskChanges)
        // Ordinary background flush must not silently retry or dismiss the conflict.
        queue.flushTasks()
        coVerify(exactly = 2) { api.updateTask(any(), any(), any(), any()) }

        coEvery { api.updateTask(any(), any(), any(), any()) } throws HttpException(
            Response.error<Any>(503, "unavailable".toResponseBody()),
        )
        assertThat(queue.resolveTaskConflict(pending, false)).isFalse()
        assertThat(bus.taskConflict("task")).isEqualTo(pending)
        assertThat(local.isDirty).isTrue()

        coEvery { api.updateTask(any(), any(), any(), any()) } returns ApiResponse(
            dto.copy(title = "Scoped edit", version = 5), null,
        )
        coEvery { dao.applySyncedUpdate(any(), any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }
        assertThat(queue.resolveTaskConflict(pending, false)).isTrue()
        assertThat(local.isDirty).isFalse()
        assertThat(local.title).isEqualTo("Scoped edit")
        assertThat(bus.taskConflict("task")).isNull()
    }

    @Test
    fun `successful retry cannot hide concurrent local edit when commit fails`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        coEvery { api.updateTask(any(), any(), any(), any()) } returns ApiResponse(dto.copy(version = 5), null)
        coEvery { dao.applySyncedUpdate(any(), any(), any()) } coAnswers {
            local = local.copy(title = "Newer local edit")
            false
        }

        assertThat(queue.resolveTaskConflict(conflict, false)).isFalse()
        assertThat(local.title).isEqualTo("Newer local edit")
        assertThat(local.isDirty).isTrue()
        assertThat(bus.taskConflict("task")).isNotNull()
        queue.flushTasks()
        assertThat(bus.taskConflict("task")!!.localTask).isEqualTo(local)
    }

    @Test
    fun `failed server fetch preserves conflict and dirty task`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        coEvery { api.getTasks(any(), any(), any(), any()) } throws java.io.IOException()
        try { queue.resolveTaskConflict(conflict, true) } catch (_: java.io.IOException) { }
        assertThat(bus.taskConflict("task")).isEqualTo(conflict)
        assertThat(local).isEqualTo(conflict.localTask)
    }

    @Test
    fun `missing server snapshot requires refresh and another explicit choice`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        coEvery { api.getTasks(any(), any(), any(), any()) } throws java.io.IOException()
        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!
        assertThat(conflict.serverSnapshotAvailable).isFalse()
        assertThat(queue.resolveTaskConflict(conflict, false)).isFalse()
        coEvery { api.getTasks(any(), any(), any(), any()) } returns ApiResponse(listOf(dto), null)
        assertThat(queue.resolveTaskConflict(conflict, true)).isFalse()
        assertThat(bus.taskConflict("task")!!.serverSnapshotAvailable).isTrue()
        assertThat(local.isDirty).isTrue()
        assertThat(queue.resolveTaskConflict(bus.taskConflict("task")!!, true)).isTrue()
        assertThat(local.isDirty).isFalse()
    }

    @Test
    fun `old in flight conflict cannot overwrite a new session conflict`() = runTest {
        setup()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        coEvery { api.getTasks(any(), any(), any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
            ApiResponse(listOf(dto), null)
        }
        val replay = async { queue.flushTasks() }
        started.await()
        ConflictSessionBoundary.invalidate()
        ConflictSessionBoundary.activate()
        val newEvent = TaskConflictEvent(mapOf("title" to "New user"), emptyMap(), "task", null)
        bus.emitTaskConflict(newEvent, ConflictSessionBoundary.capture())

        release.complete(Unit)
        replay.await()

        assertThat(bus.taskConflict("task")).isEqualTo(newEvent)
        assertThat(local.isDirty).isTrue()
    }

    @Test
    fun `old dialog cannot resolve an identical conflict in a new session`() = runTest {
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()
        queue.flushTasks()
        val old = bus.taskConflict("task")!!
        ConflictSessionBoundary.invalidate()
        ConflictSessionBoundary.activate()
        val current = old.copy(sessionGeneration = ConflictSessionBoundary.capture())
        bus.emitTaskConflict(current, ConflictSessionBoundary.capture())

        assertThat(queue.resolveTaskConflict(old, false)).isFalse()
        assertThat(bus.taskConflict("task")).isEqualTo(current)
        assertThat(local.version).isEqualTo(3)
    }
}
