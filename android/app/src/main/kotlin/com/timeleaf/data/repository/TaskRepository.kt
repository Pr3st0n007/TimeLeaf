package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.sync.TaskConflictEvent
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.util.withTaskCompletion
import com.timeleaf.util.expandTaskOccurrences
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
        return taskDao.getAllTasks().map { entities -> withTaskCompletion(entities.map { it.toDomain() }) }
    }

    /**
     * Observe tasks filtered by status and a free-text query. When [statuses]
     * is empty all statuses are returned; when [query] is blank no text
     * filtering is applied. Matching is case-insensitive on title and
     * description.
     */
    fun observeTasks(statuses: Set<TaskStatus>, query: String): Flow<List<Task>> {
        val normalizedQuery = query.trim().lowercase()
        return taskDao.getAllTasks().map { entities ->
            withTaskCompletion(entities.map { it.toDomain() }).filter { task ->
                (statuses.isEmpty() || task.status in statuses) &&
                    (normalizedQuery.isEmpty() || task.title.lowercase().contains(normalizedQuery) ||
                        task.description?.lowercase()?.contains(normalizedQuery) == true)
            }
        }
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
        assigneeGroupId: String? = null,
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
            assigneeGroupId = assigneeGroupId,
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
                    "assignee_group_id" to assigneeGroupId,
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
        assigneeGroupId: String? = null,
        calendarId: String,
        recurrenceRule: String? = null,
        editScope: String = "this",
        occurrenceDueDate: String? = null,
    ) {
        val generation = ConflictSessionBoundary.capture()
        val existing = taskDao.getTaskById(id) ?: return
        if (existing.isDirty && existing.pendingTaskChanges != null) {
            error("A scoped task change is already waiting to sync")
        }
        if (status == TaskStatus.DONE && existing.status != "done") {
            requireCompletable(existing, occurrenceDueDate)
        }
        val updated = existing.copy(
            title = title,
            description = description,
            priority = priority.toApi(),
            status = status.toApi(),
            dueDate = dueDate?.toString(),
            assignedTo = assigneeIds.firstOrNull(),
            assigneeIds = assigneeIds,
            assigneeGroupId = assigneeGroupId,
            calendarId = calendarId,
            recurrenceRule = recurrenceRule,
            pendingTaskChanges = null,
            pendingScope = editScope,
            pendingOccurrenceDueDate = occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate,
            isDirty = true,
            updatedAt = Instant.now(),
        )
        val queued = if (existing.recurrenceRule != null && editScope != "all" && status != TaskStatus.DONE) {
            // Keep the master task's earliest cursor intact while a preview edit waits
            // offline. The queue sends these changes, not the displayed master.
            val changes = mapOf("calendar_id" to calendarId, "title" to title,
                "description" to description, "priority" to priority.toApi(), "status" to status.toApi(),
                "due_date" to dueDate?.toString(), "assignee_ids" to assigneeIds,
                "assigned_to" to assigneeIds.firstOrNull(), "assignee_group_id" to assigneeGroupId,
                "recurrence_rule" to recurrenceRule)
            existing.copy(isDirty = true, updatedAt = Instant.now(), pendingScope = editScope,
                pendingOccurrenceDueDate = occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate,
                pendingTaskChanges = com.google.gson.GsonBuilder().serializeNulls().create().toJson(changes))
        } else updated
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        taskDao.upsert(queued)
        mutationQueue.enqueueTaskUpdate(queued, generation)
    }

    /** Status-only update, used by the inline checkbox / chip toggles. */
    suspend fun updateStatus(id: String, status: TaskStatus) {
        val generation = ConflictSessionBoundary.capture()
        val existing = taskDao.getTaskById(id) ?: return
        check(!(existing.isDirty && existing.pendingTaskChanges != null)) {
            "A scoped task change is already waiting to sync"
        }
        val selected = if (status == TaskStatus.DONE && existing.status != "done") requireCompletable(existing, null) else null
        val updated = existing.copy(
            status = status.toApi(),
            dueDate = if (selected != null && existing.recurrenceRule != null) selected.dueDate?.toString() else existing.dueDate,
            recurrenceRule = selected?.recurrenceRule ?: existing.recurrenceRule,
            pendingScope = "this",
            pendingTaskChanges = null,
            pendingOccurrenceDueDate = selected?.occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate,
            isDirty = true,
            updatedAt = Instant.now(),
        )
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        taskDao.upsert(updated)
        mutationQueue.enqueueTaskUpdate(updated, generation)
    }

    suspend fun deleteTask(id: String, scope: String = "all", occurrenceDueDate: String? = null) {
        val generation = ConflictSessionBoundary.capture()
        val existing = taskDao.getTaskByIdIncludingDeleted(id) ?: return
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        check(!(existing.isDirty && existing.pendingTaskChanges != null)) {
            "A scoped task change is already waiting to sync"
        }
        if (existing.syncedAt == null && (scope == "all" || existing.recurrenceRule == null)) {
            // Never synced — drop locally.
            taskDao.delete(id)
            return
        }
        taskDao.upsert(existing.copy(pendingScope = scope, pendingTaskChanges = null,
            pendingOccurrenceDueDate = occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate))
        taskDao.softDelete(id)
        mutationQueue.enqueueTaskDelete(id, generation)
    }

    private suspend fun requireCompletable(existing: TaskEntity, occurrence: String?): Task {
        val all = taskDao.getActiveTasks().ifEmpty { listOf(existing) }.map { it.toDomain() }
        val candidate = withTaskCompletion(all).firstOrNull { it.id == existing.id }
        require(candidate?.canComplete == true) { "Only the earliest unfinished occurrence can be completed" }
        if (occurrence != null && existing.recurrenceRule != null) {
            val date = parseApiLocalDate(occurrence) ?: error("Invalid occurrence date")
            val preview = expandTaskOccurrences(all, date, date).firstOrNull { it.id == existing.id }
            require(preview?.canComplete == true) { "Only the earliest unfinished occurrence can be completed" }
        }
        return candidate
    }

    /** Get a task from the local database by ID. */
    suspend fun getTaskFromDb(id: String): TaskEntity? = taskDao.getTaskById(id)

    suspend fun resolveConflict(event: TaskConflictEvent, serverWins: Boolean): Boolean =
        mutationQueue.resolveTaskConflict(event, serverWins)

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
}

internal fun TaskEntity.toDomain() = Task(
    id = id,
    calendarId = calendarId,
    createdBy = createdBy,
    assignedTo = assignedTo,
    assigneeIds = assigneeIds,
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
    recurrenceSeriesId = recurrenceSeriesId,
    occurrenceDueDate = occurrenceDueDate,
    seriesOrderDate = seriesOrderDate,
    recurrenceExceptions = if (isDeleted && pendingScope == "this" && pendingOccurrenceDueDate != null)
        recurrenceExceptions + pendingOccurrenceDueDate else recurrenceExceptions,
    recurrenceUntil = if (isDeleted && pendingScope == "this_and_future")
        parseApiLocalDate(pendingOccurrenceDueDate)?.minusDays(1)?.atStartOfDay()?.toInstant(java.time.ZoneOffset.UTC)
        else recurrenceUntil,
    hasPendingScopedMutation = isDirty && (pendingTaskChanges != null || (isDeleted && pendingScope != "all")),
    assigneeGroupId = assigneeGroupId,
)
