package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.domain.model.TaskStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

class TaskRepositoryTest {
    private fun taskDto() = TaskDto(
        id = "task-1", calendar_id = "calendar-1", created_by = "user-1", assigned_to = null,
        assignee_ids = listOf("person-1"),
        title = "Routine", description = null, priority = "medium", due_date = "2026-10-17",
        status = "open", version = 3, created_at = "2026-10-01T00:00:00Z", updated_at = "2026-10-01T00:00:00Z",
        recurrence_rule = "DTSTART:20261001T000000Z\nRRULE:FREQ=DAILY;COUNT=30",
        recurrence_until = "2026-10-30T00:00:00Z", parent_task_id = "parent-1", reminder_offsets = listOf(15),
    )

    @Test
    fun `remote and observed tasks retain recurrence metadata`() = runTest {
        val dto = taskDto()
        val entity = dto.toEntity()
        assertEquals(dto.recurrence_rule, entity.recurrenceRule)
        assertEquals(dto.recurrence_until, entity.recurrenceUntil.toString())
        assertEquals(listOf(15), entity.reminderOffsets)
        val dao = Mockito.mock(TaskDao::class.java)
        Mockito.`when`(dao.getAllTasks()).thenReturn(flowOf(listOf(entity)))
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), Mockito.mock(MutationQueue::class.java))
        val task = repository.getAllTasks().first().single()
        assertEquals(dto.recurrence_rule, task.recurrenceRule)
        assertEquals(dto.parent_task_id, task.parentTaskId)
        assertEquals(dto.assignee_ids, task.assigneeIds)
    }

    @Test
    fun `checkbox completion queues just the selected occurrence`() = runTest {
        val dao = Mockito.mock(TaskDao::class.java)
        val queue = Mockito.mock(MutationQueue::class.java)
        val existing = taskDto().toEntity().copy(pendingScope = "all")
        Mockito.`when`(dao.getTaskById(existing.id)).thenReturn(existing)
        val repository = TaskRepository(dao, Mockito.mock(TimeLeafApi::class.java), queue)
        repository.updateStatus(existing.id, TaskStatus.DONE)
        val queued = Mockito.mockingDetails(queue).invocations.single { it.method.name == "enqueueTaskUpdate" }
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
        val following = taskDto().copy(id = "next-task", due_date = "2026-10-18")
        val completed = taskDto().copy(status = "done", recurrence_rule = null, recurrence_until = null, next_task = following)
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
        val stored = Mockito.mockingDetails(dao).invocations.filter { it.method.name == "upsert" }
            .map { it.arguments.first() as com.timeleaf.data.db.entity.TaskEntity }
        assertEquals(listOf(existing.id, "next-task"), stored.map { it.id })
        assertEquals("done", stored.first().status)
        assertEquals(null, stored.first().recurrenceRule)
        assertEquals("open", stored.last().status)
        assertEquals("2026-10-18", stored.last().dueDate)
        assertTrue(stored.none { it.isDirty })
    }
}