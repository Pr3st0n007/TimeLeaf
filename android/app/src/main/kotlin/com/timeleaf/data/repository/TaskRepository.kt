package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.util.normalizeApiLocalDate
import com.timeleaf.util.parseApiLocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepository @Inject constructor(
    private val taskDao: TaskDao,
    private val api: TimeLeafApi,
    private val mutationQueue: MutationQueue,
) {
    fun getAllTasks(): Flow<List<Task>> {
        return taskDao.getAllTasks().map { entities -> entities.map { it.toDomain() } }
    }

    /**
     * Observe tasks filtered by status and a free-text query. When [statuses]
     * is empty all statuses are returned; when [query] is blank no text
     * filtering is applied. Matching is case-insensitive on title and
     * description.
     */
    fun observeTasks(statuses: Set<TaskStatus>, query: String): Flow<List<Task>> {
        val statusValues = statuses.map { it.toApi() }
        val normalizedQuery = query.trim().lowercase()
        return taskDao.observeAll(
            statuses = statusValues,
            statusesEmpty = if (statusValues.isEmpty()) 1 else 0,
            query = normalizedQuery,
            queryEmpty = if (normalizedQuery.isEmpty()) 1 else 0,
        ).map { entities -> entities.map { it.toDomain() } }
    }

    /**
     * Create a task locally and try to push it to the server. When the network
     * call fails the task remains in the local DB marked as dirty and will be
     * retried on the next sync flush via [MutationQueue].
     */
    suspend fun createTask(
        calendarId: String,
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assigneeIds: List<String>,
        personAssigneeIds: List<String> = emptyList(),
        createdBy: String,
        recurrenceRule: String? = null,
    ): Task {
        val now = Instant.now()
        val localId = "local-${UUID.randomUUID()}"
        val entity = TaskEntity(
            id = localId,
            calendarId = calendarId,
            createdBy = createdBy,
            assignedTo = assigneeIds.firstOrNull(),
            assigneeIds = assigneeIds,
            personAssigneeIds = personAssigneeIds,
            title = title,
            description = description,
            priority = priority.toApi(),
            dueDate = dueDate?.toString(),
            status = status.toApi(),
            version = 1,
            syncedAt = null,
            isDirty = true,
            isDeleted = false,
            createdAt = now,
            updatedAt = now,
            recurrenceRule = recurrenceRule,
        )
        taskDao.upsert(entity)

        runCatching {
            val response = api.createTask(
                mapOf(
                    "calendar_id" to calendarId,
                    "title" to title,
                    "description" to description,
                    "priority" to priority.toApi(),
                    "status" to status.toApi(),
                    "due_date" to dueDate?.toString(),
                    "assigned_to" to assigneeIds.firstOrNull(),
                    "assignee_ids" to assigneeIds,
                    "person_assignee_ids" to personAssigneeIds,
                    "recurrence_rule" to recurrenceRule,
                )
            )
            val dto = response.data
            if (dto != null) {
                taskDao.delete(localId)
                taskDao.upsert(dto.toEntity(syncedAt = Instant.now(), isDirty = false))
                return dto.toEntity(syncedAt = Instant.now(), isDirty = false).toDomain()
            }
        }
        // Offline / failed — leave in queue.
        return entity.toDomain()
    }

    /**
     * Update an existing task. Mutates the local entity immediately and
     * delegates the network round-trip to the [MutationQueue].
     */
    suspend fun updateTask(
        id: String,
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assigneeIds: List<String>,
        personAssigneeIds: List<String> = emptyList(),
        calendarId: String,
        recurrenceRule: String? = null,
        editScope: String = "this",
        occurrenceDueDate: String? = null,
    ) {
        val existing = taskDao.getTaskById(id) ?: return
        val updated = existing.copy(
            title = title,
            description = description,
            priority = priority.toApi(),
            status = status.toApi(),
            dueDate = dueDate?.toString(),
            assignedTo = assigneeIds.firstOrNull(),
            assigneeIds = assigneeIds,
            personAssigneeIds = personAssigneeIds,
            calendarId = calendarId,
            recurrenceRule = recurrenceRule,
            pendingScope = editScope,
            pendingOccurrenceDueDate = occurrenceDueDate,
            isDirty = true,
            updatedAt = Instant.now(),
        )
        taskDao.upsert(updated)
        mutationQueue.enqueueTaskUpdate(updated)
    }

    /** Status-only update, used by the inline checkbox / chip toggles. */
    suspend fun updateStatus(id: String, status: TaskStatus) {
        val existing = taskDao.getTaskById(id) ?: return
        val updated = existing.copy(
            status = status.toApi(),
            pendingScope = "this",
            pendingOccurrenceDueDate = existing.dueDate,
            isDirty = true,
            updatedAt = Instant.now(),
        )
        taskDao.upsert(updated)
        mutationQueue.enqueueTaskUpdate(updated)
    }

    suspend fun deleteTask(id: String) {
        val existing = taskDao.getTaskByIdIncludingDeleted(id) ?: return
        if (existing.syncedAt == null) {
            // Never synced — drop locally.
            taskDao.delete(id)
            return
        }
        taskDao.softDelete(id)
        mutationQueue.enqueueTaskDelete(id)
    }

    /** Get a task from the local database by ID. */
    suspend fun getTaskFromDb(id: String): TaskEntity? = taskDao.getTaskById(id)

    private fun TaskPriority.toApi(): String = when (this) {
        TaskPriority.LOW -> "low"
        TaskPriority.MEDIUM -> "medium"
        TaskPriority.HIGH -> "high"
        TaskPriority.URGENT -> "urgent"
    }

    private fun TaskStatus.toApi(): String = when (this) {
        TaskStatus.OPEN -> "open"
        TaskStatus.IN_PROGRESS -> "in_progress"
        TaskStatus.DONE -> "done"
        TaskStatus.CANCELLED -> "cancelled"
    }

    private fun TaskEntity.toDomain() = Task(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        assignedTo = assignedTo,
        assigneeIds = assigneeIds,
        personAssigneeIds = personAssigneeIds,
        title = title,
        description = description,
        priority = when (priority) {
            "low" -> TaskPriority.LOW
            "high" -> TaskPriority.HIGH
            "urgent" -> TaskPriority.URGENT
            else -> TaskPriority.MEDIUM
        },
        dueDate = parseApiLocalDate(dueDate),
        status = when (status) {
            "in_progress" -> TaskStatus.IN_PROGRESS
            "done" -> TaskStatus.DONE
            "cancelled" -> TaskStatus.CANCELLED
            else -> TaskStatus.OPEN
        },
        version = version,
        recurrenceRule = recurrenceRule,
        parentTaskId = parentTaskId,
    )
}
