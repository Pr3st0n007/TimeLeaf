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
    private fun deletedConflictException(): HttpException = HttpException(Response.error<Any>(409,
        """{"error":{"code":"CONFLICT","details":{"current_server_state":{"id":"task","title":"Server","version":4,"deleted":true,"deleted_at":"2026-11-17T00:00:00Z"}}}}""".toResponseBody()))
    private fun deletedSnapshot() = com.timeleaf.data.network.SyncChanges(
        calendars = emptyList(),
        events = emptyList(),
        tasks = listOf(dto.copy(deletedAt = "2026-11-17T00:00:00Z")),
        notifications = emptyList(),
    )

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
    fun `task create retry after a lost response reuses its idempotency key`() = runTest {
        val requestId = "95e8a649-5cf2-4c0f-b8eb-894cc4a49a0e"
        local = local.copy(
            id = "local-$requestId", syncedAt = null, isDirty = true,
            pendingScope = "this", pendingOccurrenceDueDate = null, pendingTaskChanges = null,
        )
        setup()
        val serverTasks = mutableMapOf<String, TaskDto>()
        val requests = mutableListOf<Map<String, Any?>>()
        coEvery { api.createTask(any()) } coAnswers {
            val payload = firstArg<Map<String, Any?>>()
            requests += payload
            val key = payload["client_request_id"] as String
            val existing = serverTasks[key]
            if (existing != null) {
                ApiResponse(existing, null)
            } else {
                val created = dto.copy(id = "server-task", title = payload["title"] as String)
                serverTasks[key] = created
                throw java.io.IOException("Response lost after server commit")
            }
        }
        coEvery { dao.applySyncedCreate(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }

        queue.flushTasks()
        assertThat(local.id).isEqualTo("local-$requestId")
        assertThat(local.isDirty).isTrue()
        assertThat(serverTasks).hasSize(1)

        queue.flushTasks()

        assertThat(requests).hasSize(2)
        assertThat(requests.map { it["client_request_id"] }).containsExactly(requestId, requestId)
        assertThat(serverTasks).hasSize(1)
        assertThat(serverTasks[requestId]?.title).isEqualTo("Local")
        assertThat(local.id).isEqualTo("server-task")
        assertThat(local.title).isEqualTo("Local")
        assertThat(local.isDirty).isFalse()
    }

    @Test
    fun `server deletion conflict can be resolved by accepting the deletion`() = runTest {
        setup()
        coEvery { api.getTasks(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        coEvery { api.getChanges(any()) } returns ApiResponse(deletedSnapshot(), null)
        coEvery { api.updateTask(any(), any(), any(), any()) } throws deletedConflictException()
        var localExists = true
        coEvery { dao.deleteIfUnchanged(any()) } coAnswers {
            if (localExists && local == firstArg()) {
                localExists = false
                true
            } else false
        }

        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!

        assertThat(conflict.serverState["deleted"]).isEqualTo(true)
        assertThat(queue.resolveTaskConflict(conflict, serverWins = true)).isTrue()
        assertThat(localExists).isFalse()
        assertThat(bus.taskConflict("task")).isNull()
    }

    @Test
    fun `keep mine recreates locally edited task after verifying server deletion`() = runTest {
        setup()
        coEvery { api.getTasks(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        coEvery { api.getChanges(any()) } returns ApiResponse(deletedSnapshot(), null)
        coEvery { api.updateTask(any(), any(), any(), any()) } throws deletedConflictException()
        coEvery { api.createTask(any()) } coAnswers {
            val payload = firstArg<Map<String, Any?>>()
            ApiResponse(dto.copy(id = "recreated-task", title = payload["title"] as String), null)
        }
        coEvery { dao.replaceWithLocalCreateIfUnchanged(any(), any()) } coAnswers {
            if (local == firstArg()) {
                local = secondArg()
                true
            } else false
        }
        coEvery { dao.applySyncedCreate(any(), any()) } coAnswers {
            if (local == firstArg()) {
                local = secondArg()
                true
            } else false
        }

        queue.flushTasks()
        val conflict = bus.taskConflict("task")!!

        assertThat(queue.resolveTaskConflict(conflict, serverWins = false)).isTrue()
        assertThat(local.id).isEqualTo("recreated-task")
        assertThat(local.title).isEqualTo("Scoped edit")
        assertThat(local.isDirty).isFalse()
        assertThat(bus.taskConflict("task")).isNull()
        coVerify(exactly = 1) { api.createTask(match { it["client_request_id"] != null }) }
    }

    @Test
    fun `idempotent create retry preserves a server tombstone locally`() = runTest {
        val requestId = "95e8a649-5cf2-4c0f-b8eb-894cc4a49a0e"
        local = local.copy(
            id = "local-$requestId", syncedAt = null, isDirty = true,
            pendingScope = "this", pendingOccurrenceDueDate = null, pendingTaskChanges = null,
        )
        setup()
        val deleted = dto.copy(deletedAt = "2026-11-17T00:00:00Z")
        coEvery { api.createTask(any()) } returns ApiResponse(deleted, null)
        coEvery { dao.applySyncedCreate(any(), any()) } coAnswers {
            if (local != firstArg()) false else {
                local = secondArg()
                true
            }
        }

        queue.flushTasks()

        assertThat(local.id).isEqualTo("task")
        assertThat(local.isDeleted).isTrue()
        assertThat(local.isDirty).isFalse()
    }

    private var localRemoved = false

    private fun trackLocalRemoval() {
        coEvery { dao.deleteIfUnchanged(any()) } coAnswers {
            if (local != firstArg()) false else {
                local = local.copy(isDirty = false)
                localRemoved = true
                true
            }
        }
    }

    private fun plainLocal(title: String) = dto.toEntity().copy(title = title, version = 3, isDirty = true)

    @Test
    fun `repeated delete of a task the server no longer has is settled silently`() = runTest {
        local = plainLocal("Server").copy(isDeleted = true, pendingScope = "all")
        setup()
        trackLocalRemoval()
        coEvery { api.deleteTask(any(), any(), any(), any()) } throws
            HttpException(Response.error<Any>(404, "".toResponseBody()))

        queue.flushTasks()

        assertThat(localRemoved).isTrue()
        assertThat(bus.taskConflict("task")).isNull()
        assertThat(bus.taskAssignmentErrors.value).isEmpty()
    }

    @Test
    fun `task deleted on both sides is not a conflict`() = runTest {
        local = plainLocal("Server").copy(isDeleted = true, pendingScope = "all")
        setup()
        trackLocalRemoval()
        coEvery { api.getTasks(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        coEvery { api.deleteTask(any(), any(), any(), any()) } throws deletedConflictException()

        queue.flushTasks()

        assertThat(localRemoved).isTrue()
        assertThat(bus.taskConflict("task")).isNull()
    }

    @Test
    fun `identical task values on both sides adopt the server version without a conflict`() = runTest {
        local = plainLocal("Server")
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()

        queue.flushTasks()

        assertThat(bus.taskConflict("task")).isNull()
        assertThat(local.version).isEqualTo(4)
        assertThat(local.isDirty).isFalse()
    }

    @Test
    fun `different task values for the same field remain a conflict`() = runTest {
        local = plainLocal("Local")
        setup()
        coEvery { api.updateTask(any(), any(), any(), any()) } throws conflictException()

        queue.flushTasks()

        assertThat(bus.taskConflict("task")!!.localChanges["title"]).isEqualTo("Local")
        assertThat(local.version).isEqualTo(3)
        assertThat(local.isDirty).isTrue()
    }

    @Test
    fun `pending task deleted on both sides conflict is cleared silently by the next sync`() = runTest {
        local = plainLocal("Server").copy(isDeleted = true, pendingScope = "all")
        setup()
        trackLocalRemoval()
        bus.emitTaskConflict(
            TaskConflictEvent(
                localChanges = mapOf("delete" to true),
                serverState = mapOf("deleted" to true),
                taskId = "task",
                serverVersion = 4,
                localTask = local,
                serverSnapshotAvailable = true,
            ),
            ConflictSessionBoundary.capture(),
        )

        queue.flushTasks()

        assertThat(localRemoved).isTrue()
        assertThat(bus.taskConflict("task")).isNull()
        coVerify(exactly = 0) { api.deleteTask(any(), any(), any(), any()) }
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
