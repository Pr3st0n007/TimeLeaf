package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.ConflictResolver
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.domain.model.TaskStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.mockito.Mockito
import org.mockito.kotlin.any

class TaskRepositoryTest {
    @Before
    fun startSession() { com.timeleaf.data.sync.ConflictSessionBoundary.activate() }
    private fun taskDto() = TaskDto(
        id = "task-1", calendarId = "calendar-1", createdBy = "user-1", assignedTo = null,
        assigneeIds = listOf("person-1"),
        title = "Routine", description = null, priority = "medium", dueDate = "2026-10-17",
        status = "open", version = 3, createdAt = "2026-10-01T00:00:00Z", updatedAt = "2026-10-01T00:00:00Z",
        recurrenceRule = "DTSTART:20261001T000000Z\nRRULE:FREQ=DAILY;COUNT=30",
        recurrenceUntil = "2026-10-30T00:00:00Z", parentTaskId = "parent-1", reminderOffsets = listOf(15),
    )

    private suspend fun mutationQueue(dao: TaskDao, api: TimeLeafApi = Mockito.mock(TimeLeafApi::class.java)) =
        MutationQueue(
            api,
            Mockito.mock(EventDao::class.java),
            dao,
            Mockito.mock(NotificationDao::class.java),
            Mockito.mock(CalendarDao::class.java),
            Mockito.mock(ConflictResolver::class.java),
            ConflictEventBus(),
        ).also {
            Mockito.`when`(dao.getDirtyTasks()).thenReturn(emptyList())
        }

    @Test
    fun `online task create uses a stable request id and stores the acknowledged server task`() = runTest {
        val dao = mockk<TaskDao>(relaxed = true)
        val api = mockk<TimeLeafApi>()
        val response = taskDto().copy(id = "server-task", title = "Created task")
        val payload = slot<Map<String, Any?>>()
        coEvery { api.createTask(capture(payload)) } returns
            com.timeleaf.data.network.ApiResponse(response, null)
        coEvery { dao.applySyncedCreate(any(), any()) } returns true
        val queue = MutationQueue(
            api,
            mockk<EventDao>(relaxed = true),
            dao,
            mockk<NotificationDao>(relaxed = true),
            mockk<CalendarDao>(relaxed = true),
            mockk<ConflictResolver>(relaxed = true),
            ConflictEventBus(),
        )
        val repository = TaskRepository(dao, api, queue)

        val created = repository.createTask(
            calendarId = "calendar",
            title = "Created task",
            description = null,
            priority = com.timeleaf.domain.model.TaskPriority.MEDIUM,
            status = TaskStatus.OPEN,
            dueDate = null,
            assigneeIds = listOf("person"),
            createdBy = "user",
        )

        assertEquals("server-task", created.id)
        assertEquals("Created task", created.title)
        assertTrue((payload.captured["client_request_id"] as String).matches(
            Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
        ))
        coVerify(exactly = 1) { dao.applySyncedCreate(any(), match { it.id == "server-task" && !it.isDirty }) }
    }

    @Test
    fun `remote and observed tasks retain recurrence metadata`() = runTest {
        val dto = taskDto()
        val entity = dto.toEntity()
        assertEquals(dto.recurrenceRule, entity.recurrenceRule)
        assertEquals(dto.recurrenceUntil, entity.recurrenceUntil.toString())
        assertEquals(listOf(15), entity.reminderOffsets)
        val dao = Mockito.mock(TaskDao::class.java)
        Mockito.`when`(dao.getAllTasks()).thenReturn(flowOf(listOf(entity)))
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), Mockito.mock(MutationQueue::class.java))
        val task = repository.getAllTasks().first().single()
        assertEquals(dto.recurrenceRule, task.recurrenceRule)
        assertEquals(dto.parentTaskId, task.parentTaskId)
        assertEquals(dto.assigneeIds, task.assigneeIds)
    }

    @Test
    fun `task snapshots retain server deletion state`() {
        val entity = taskDto().copy(deletedAt = "2026-10-17T00:00:00Z").toEntity()
        assertTrue(entity.isDeleted)
    }

    @Test
    fun `checkbox completion queues just the selected occurrence`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().toEntity().copy(pendingScope = "all")
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        Mockito.`when`(dao.getActiveTasks()).thenReturn(emptyList())
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao))
        repository.updateStatus(existing.id, TaskStatus.DONE)
        val queued = Mockito.mockingDetails(dao).invocations.single { it.method.name == "upsert" }
            .arguments.first() as com.timeleaf.data.db.entity.TaskEntity
        assertEquals("done", queued.status)
        assertEquals("this", queued.pendingScope)
        assertEquals(existing.dueDate, queued.pendingOccurrenceDueDate)
        assertEquals(existing.recurrenceRule, queued.recurrenceRule)
        assertTrue(queued.isDirty)
    }

    @Test
    fun `membership rejection keeps offline tasks dirty until corrected`() = runTest {
        for (isCreate in listOf(false, true)) {
            val dao = Mockito.mock(TaskDao::class.java)
            val existing = taskDto().toEntity().copy(isDirty = true, syncedAt = if (isCreate) null else java.time.Instant.now())
            Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(existing))
            val bus = com.timeleaf.data.sync.ConflictEventBus()
            var rejected = true
            val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
                if (invocation.method.name in listOf("createTask", "updateTask")) {
                    if (rejected) com.timeleaf.data.network.ApiResponse<TaskDto>(null, com.timeleaf.data.network.ApiError("FORBIDDEN", "Membership changed", null))
                    else com.timeleaf.data.network.ApiResponse(taskDto(), null)
                } else Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
            val queue = MutationQueue(
                api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
                Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
                Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
                Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java), bus,
            )
            queue.enqueueTaskUpdate(existing)
            assertTrue(bus.taskAssignmentErrors.value[existing.id]!!.contains("Reopen the task"))
            assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name in listOf("upsert", "delete") })
            rejected = false
            queue.enqueueTaskUpdate(existing)
            assertTrue(bus.taskAssignmentErrors.value.isEmpty())
        }
    }

    @Test
    fun `sync sends occurrence scope in the body and saves the next task immediately`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val api = Mockito.mock(TimeLeafApi::class.java)
        val existing = taskDto().toEntity().copy(
            status = "done", isDirty = true, pendingOccurrenceDueDate = "2026-10-17",
        )
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(existing))
        val changes = mapOf(
            "calendar_id" to existing.calendarId,
            "title" to existing.title, "scope" to "this", "occurrence_due_date" to existing.pendingOccurrenceDueDate,
            "description" to existing.description, "priority" to existing.priority, "status" to "done",
            "due_date" to existing.dueDate, "assigned_to" to existing.assignedTo,
            "assignee_ids" to existing.assigneeIds,
            "assignee_group_id" to existing.assigneeGroupId,
            "recurrence_rule" to existing.recurrenceRule, "recurrence_until" to existing.recurrenceUntil.toString(),
            "parent_task_id" to existing.parentTaskId, "reminder_offsets" to existing.reminderOffsets, "version" to existing.version,
        )
        val following = taskDto().copy(id = "next-task", dueDate = "2026-10-18")
        val completed = taskDto().copy(status = "done", recurrenceRule = null, recurrenceUntil = null, nextTask = following)
        Mockito.`when`(api.updateTask(existing.id, "this", existing.pendingOccurrenceDueDate, changes))
            .thenReturn(com.timeleaf.data.network.ApiResponse(completed, null))
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java),
        )
        queue.enqueueTaskUpdate(existing)
        val commit = Mockito.mockingDetails(dao).invocations.single { it.method.name == "applySyncedUpdate" }
        val stored = listOf(commit.arguments[1], commit.arguments[2])
            .map { it as com.timeleaf.data.db.entity.TaskEntity }
        assertEquals(listOf(existing.id, "next-task"), stored.map { it.id })
        assertEquals("done", stored.first().status)
        assertEquals(null, stored.first().recurrenceRule)
        assertEquals("open", stored.last().status)
        assertEquals("2026-10-18", stored.last().dueDate)
        assertTrue(stored.none { it.isDirty })
    }
    @Test
    fun `future preview completion is rejected locally before changing the cached master`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().copy(parentTaskId = null, recurrenceSeriesId = "series").toEntity()
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        Mockito.`when`(dao.getActiveTasks()).thenReturn(listOf(existing))
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao))
        val failure = runCatching {
            repository.updateTask(existing.id, existing.title, existing.description,
                com.timeleaf.domain.model.TaskPriority.MEDIUM, TaskStatus.DONE,
                java.time.LocalDate.parse("2026-10-18"), existing.assigneeIds,
                calendarId = existing.calendarId, recurrenceRule = existing.recurrenceRule,
                occurrenceDueDate = "2026-10-18")
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name == "upsert" })
    }

    @Test
    fun `scoped offline deletion persists its selected occurrence in the queue`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().toEntity()
        Mockito.`when`(dao.getTaskByIdIncludingDeleted(existing.id)).thenReturn(existing)
        TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao))
            .deleteTask(existing.id, "this_and_future", "2026-10-20")
        val stored = Mockito.mockingDetails(dao).invocations.single { it.method.name == "upsert" }
            .arguments.first() as com.timeleaf.data.db.entity.TaskEntity
        assertEquals("this_and_future", stored.pendingScope)
        assertEquals("2026-10-20", stored.pendingOccurrenceDueDate)
    }

    @Test
    fun `offline future edit retains the earliest master cursor and persists a separate mutation payload`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().copy(parentTaskId = null).toEntity()
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao)).updateTask(
            existing.id, "Future title", existing.description, com.timeleaf.domain.model.TaskPriority.HIGH,
            TaskStatus.OPEN, java.time.LocalDate.parse("2026-10-20"), existing.assigneeIds,
            calendarId = existing.calendarId, recurrenceRule = existing.recurrenceRule,
            editScope = "this", occurrenceDueDate = "2026-10-20")
        val queued = Mockito.mockingDetails(dao).invocations.single { it.method.name == "upsert" }
            .arguments.first() as com.timeleaf.data.db.entity.TaskEntity
        assertEquals(existing.dueDate, queued.dueDate)
        assertEquals(existing.title, queued.title)
        assertEquals("2026-10-20", queued.pendingOccurrenceDueDate)
        assertTrue(queued.pendingTaskChanges!!.contains("Future title"))
    }

    @Test
    fun `second offline scoped edit is rejected while the first is pending`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().copy(parentTaskId = null).toEntity().copy(
            isDirty = true,
            pendingTaskChanges = """{"title":"First edit"}""",
        )
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        val result = runCatching {
            TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao)).updateTask(
                existing.id, "Second edit", existing.description, com.timeleaf.domain.model.TaskPriority.MEDIUM,
                TaskStatus.OPEN, com.timeleaf.util.parseApiLocalDate(existing.dueDate), existing.assigneeIds,
                calendarId = existing.calendarId,
                recurrenceRule = existing.recurrenceRule, editScope = "this",
                occurrenceDueDate = "2026-10-20",
            )
        }

        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name == "upsert" })
    }

    @Test
    fun `pending scoped edit cannot be silently replaced by status or delete`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().toEntity().copy(isDirty = true, pendingTaskChanges = """{"title":"First"}""")
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        Mockito.`when`(dao.getTaskByIdIncludingDeleted(existing.id)).thenReturn(existing)
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao))
        assertTrue(runCatching { repository.updateStatus(existing.id, TaskStatus.OPEN) }.isFailure)
        assertTrue(runCatching { repository.deleteTask(existing.id) }.isFailure)
        assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name in listOf("upsert", "softDelete", "delete") })
    }

    @Test
    fun `offline scoped delete of an unsynced series retains a queued deletion`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val existing = taskDto().copy(parentTaskId = null).toEntity().copy(
            syncedAt = null,
            isDirty = true,
        )
        Mockito.`when`(dao.getTaskByIdIncludingDeleted(existing.id)).thenReturn(existing)
        TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), mutationQueue(dao))
            .deleteTask(existing.id, "this", "2026-10-20")
        val stored = Mockito.mockingDetails(dao).invocations.single { it.method.name == "upsert" }
            .arguments.first() as com.timeleaf.data.db.entity.TaskEntity
        assertEquals("this", stored.pendingScope)
        assertEquals("2026-10-20", stored.pendingOccurrenceDueDate)
        assertTrue(Mockito.mockingDetails(dao).invocations.any { it.method.name == "softDelete" })
        assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name == "delete" })
    }

    @Test
    fun `offline recurring edit replays after creation with the server id and version`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val created = taskDto().copy(id = "server-task", version = 11, parentTaskId = null)
        val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
            when (invocation.method.name) {
                "createTask" -> com.timeleaf.data.network.ApiResponse(created, null)
                "updateTask" -> com.timeleaf.data.network.ApiResponse(created.copy(title = "Future title", version = 12), null)
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        val existing = taskDto().copy(parentTaskId = null).toEntity().copy(
            id = "local-task",
            syncedAt = null,
            isDirty = true,
            pendingScope = "this",
            pendingOccurrenceDueDate = "2026-10-20",
            pendingTaskChanges = """{"title":"Future title"}""",
        )
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(existing))
        Mockito.`when`(dao.applySyncedCreate(any(), any())).thenReturn(true)
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java),
        )

        queue.enqueueTaskUpdate(existing)

        val replay = Mockito.mockingDetails(api).invocations.single { it.method.name == "updateTask" }
        assertEquals("server-task", replay.arguments[0])
        assertEquals("this", replay.arguments[1])
        assertEquals("2026-10-20", replay.arguments[2])
        assertEquals(11, (replay.arguments[3] as Map<*, *>)["version"])
        val saved = Mockito.mockingDetails(dao).invocations.single { it.method.name == "applySyncedUpdate" }
            .arguments[1] as com.timeleaf.data.db.entity.TaskEntity
        assertTrue(saved.id == "server-task" && !saved.isDirty && saved.title == "Future title")
    }

    @Test
    fun `offline scoped delete replays after task creation with its server version`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val created = taskDto().copy(id = "server-task", version = 11, parentTaskId = null)
        val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
            when (invocation.method.name) {
                "createTask" -> com.timeleaf.data.network.ApiResponse(created, null)
                "deleteTask" -> com.timeleaf.data.network.ApiResponse(
                    mapOf("message" to "Task deleted"), null,
                )
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        val existing = taskDto().copy(parentTaskId = null).toEntity().copy(
            id = "local-task",
            syncedAt = null,
            isDirty = true,
            isDeleted = true,
            pendingScope = "this",
            pendingOccurrenceDueDate = "2026-10-20",
        )
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(existing))
        Mockito.`when`(dao.applySyncedCreate(any(), any())).thenReturn(true)
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java),
        )

        queue.enqueueTaskDelete(existing.id)

        val deletion = Mockito.mockingDetails(api).invocations.single { it.method.name == "deleteTask" }
        assertEquals("server-task", deletion.arguments[0])
        assertEquals("this", deletion.arguments[1])
        assertEquals("2026-10-20", deletion.arguments[2])
        assertEquals(11, deletion.arguments[3])
        val saved = Mockito.mockingDetails(dao).invocations.single { it.method.name == "replaceIfUnchanged" }
            .arguments[1] as com.timeleaf.data.db.entity.TaskEntity
        assertTrue(saved.id == "server-task" && !saved.isDeleted && !saved.isDirty)
    }

    @Test
    fun `delete replay sends cached version and surfaces a conflict`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val task = taskDto().toEntity().copy(isDeleted = true, isDirty = true)
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(task))
        val conflict = com.timeleaf.data.network.ApiError(
            "CONFLICT", "Version conflict", mapOf("current_server_state" to mapOf("version" to 9)),
        )
        val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
            if (invocation.method.name == "deleteTask") {
                com.timeleaf.data.network.ApiResponse<Map<String, String>>(null, conflict)
            } else Mockito.RETURNS_DEFAULTS.answer(invocation)
        }
        val conflictBus = Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java)
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java), conflictBus,
        )

        queue.enqueueTaskDelete(task.id)

        Mockito.verify(api).deleteTask(task.id, task.pendingScope, task.pendingOccurrenceDueDate, task.version)
        assertTrue(
            Mockito.mockingDetails(conflictBus).invocations.any { it.method.name == "emitTaskConflict" },
        )
        assertTrue(Mockito.mockingDetails(dao).invocations.none { it.method.name == "delete" })
    }

    @Test
    fun `series delete refresh removes cached detached segments`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val root = taskDto().copy(parentTaskId = null, recurrenceSeriesId = "series").toEntity().copy(
            id = "root-task",
            recurrenceSeriesId = "series",
            isDeleted = true,
            isDirty = true,
            pendingScope = "all",
        )
        val detached = root.copy(
            id = "detached-segment",
            isDeleted = false,
            isDirty = false,
        )
        val dirtyDetached = detached.copy(id = "dirty-segment", isDirty = true, title = "Offline edit")
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(root))
        Mockito.`when`(dao.getActiveTasks()).thenReturn(listOf(detached, dirtyDetached))
        Mockito.`when`(dao.deleteIfUnchanged(root)).thenReturn(true)
        val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
            when (invocation.method.name) {
                "deleteTask" -> com.timeleaf.data.network.ApiResponse<Map<String, String>>(emptyMap(), null)
                "getTasks" -> com.timeleaf.data.network.ApiResponse<List<TaskDto>>(emptyList(), null)
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java),
        )

        queue.enqueueTaskDelete(root.id)

        Mockito.verify(api).deleteTask(root.id, "all", null, root.version)
        Mockito.verify(dao).deleteIfUnchanged(root)
        Mockito.verify(dao).deleteRemoteIfClean(detached.id)
        Mockito.verify(dao, Mockito.never()).deleteRemoteIfClean(dirtyDetached.id)
    }

    @Test
    fun `scoped series delete refreshes only after unchanged master is restored`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val remote = taskDto().copy(id = "root-task", parentTaskId = null, recurrenceSeriesId = "series")
        val root = remote.toEntity().copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = "this",
            pendingOccurrenceDueDate = null,
        )
        val restored = root.copy(isDirty = false, isDeleted = false, pendingTaskChanges = null)
        val detached = root.copy(id = "detached", isDeleted = false, isDirty = false)
        Mockito.`when`(dao.getDirtyTasks()).thenReturn(listOf(root))
        Mockito.`when`(dao.getActiveTasks()).thenReturn(listOf(detached))
        Mockito.`when`(dao.replaceIfUnchanged(root, restored)).thenReturn(true)
        val api = Mockito.mock(TimeLeafApi::class.java) { invocation ->
            when (invocation.method.name) {
                "deleteTask" -> com.timeleaf.data.network.ApiResponse<Map<String, String>>(emptyMap(), null)
                "getTasks" -> com.timeleaf.data.network.ApiResponse(listOf(remote), null)
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        val queue = MutationQueue(
            api, Mockito.mock(com.timeleaf.data.db.dao.EventDao::class.java), dao,
            Mockito.mock(com.timeleaf.data.db.dao.NotificationDao::class.java),
            Mockito.mock(com.timeleaf.data.db.dao.CalendarDao::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictResolver::class.java),
            Mockito.mock(com.timeleaf.data.sync.ConflictEventBus::class.java),
        )

        queue.enqueueTaskDelete(root.id)

        Mockito.verify(api).deleteTask(root.id, "this", null, root.version)
        Mockito.verify(dao).replaceIfUnchanged(root, restored)
        Mockito.verify(dao, Mockito.never()).deleteIfUnchanged(root)
        Mockito.verify(dao).deleteRemoteIfClean(detached.id)

        // A newer local edit prevents the CAS; do not refresh over that edit.
        Mockito.`when`(dao.replaceIfUnchanged(root, restored)).thenReturn(false)
        queue.enqueueTaskDelete(root.id)
        Mockito.verify(api, Mockito.times(1)).getTasks(null, null, null, null)
        Mockito.verify(dao, Mockito.times(1)).deleteRemoteIfClean(detached.id)
    }

}
