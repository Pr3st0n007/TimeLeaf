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
import com.timeleaf.util.taskCreationOrder
import com.timeleaf.util.withTaskCompletion
import com.timeleaf.util.expandTaskOccurrences
import com.timeleaf.util.parseApiLocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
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
        return taskDao.getAllTasks()
            .map { entities -> withTaskCompletion(entities.map { it.toDomain() }).sortedWith(taskCreationOrder) }
            .flowOn(Dispatchers.Default)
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
            withTaskCompletion(entities.map { it.toDomain() }).sortedWith(taskCreationOrder).filter { task ->
                (statuses.isEmpty() || task.status in statuses) &&
                    (normalizedQuery.isEmpty() || task.title.lowercase().contains(normalizedQuery) ||
                        task.description?.lowercase()?.contains(normalizedQuery) == true)
            }
        }.flowOn(Dispatchers.Default)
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
        val generation = ConflictSessionBoundary.capture()
        return mutationQueue.withTaskMutation {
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
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withTaskMutation entity.toDomain()
            taskDao.upsert(entity)

            val response = try {
                api.createTask(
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
                        "client_request_id" to localId.removePrefix("local-"),
                    )
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val dto = response?.data
            if (dto != null && response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                val synced = dto.toEntity(syncedAt = Instant.now(), isDirty = false)
                if (taskDao.applySyncedCreate(entity, synced)) synced.toDomain()
                else taskDao.getTaskByIdIncludingDeleted(localId)?.toDomain() ?: entity.toDomain()
            } else {
                taskDao.getTaskByIdIncludingDeleted(localId)?.toDomain() ?: entity.toDomain()
            }
        }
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
        val queued = mutationQueue.withTaskMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withTaskMutation null
            val existing = taskDao.getTaskById(id) ?: return@withTaskMutation null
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
            val staged = if (existing.recurrenceRule != null && editScope != "all" && status != TaskStatus.DONE) {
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
            taskDao.upsert(staged)
            staged
        } ?: return
        mutationQueue.enqueueTaskUpdate(queued, generation)
    }

    /** Status-only update, used by the inline checkbox / chip toggles. */
    suspend fun updateStatus(id: String, status: TaskStatus) {
        val generation = ConflictSessionBoundary.capture()
        val updated = mutationQueue.withTaskMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withTaskMutation null
            val existing = taskDao.getTaskById(id) ?: return@withTaskMutation null
            check(!(existing.isDirty && existing.pendingTaskChanges != null)) {
                "A scoped task change is already waiting to sync"
            }
            val selected = if (status == TaskStatus.DONE && existing.status != "done") requireCompletable(existing, null) else null
            val staged = existing.copy(
                status = status.toApi(),
                dueDate = if (selected != null && existing.recurrenceRule != null) selected.dueDate?.toString() else existing.dueDate,
                recurrenceRule = selected?.recurrenceRule ?: existing.recurrenceRule,
                pendingScope = "this",
                pendingTaskChanges = null,
                pendingOccurrenceDueDate = selected?.occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate,
                isDirty = true,
                updatedAt = Instant.now(),
            )
            taskDao.upsert(staged)
            staged
        } ?: return
        mutationQueue.enqueueTaskUpdate(updated, generation)
    }

    suspend fun deleteTask(id: String, scope: String = "all", occurrenceDueDate: String? = null) {
        val generation = ConflictSessionBoundary.capture()
        val shouldQueue = mutationQueue.withTaskMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withTaskMutation false
            val existing = taskDao.getTaskByIdIncludingDeleted(id) ?: return@withTaskMutation false
            check(!(existing.isDirty && existing.pendingTaskChanges != null)) {
                "A scoped task change is already waiting to sync"
            }
            if (existing.syncedAt == null && (scope == "all" || existing.recurrenceRule == null)) {
                // Never synced — drop locally.
                taskDao.delete(id)
                return@withTaskMutation false
            }
            taskDao.upsert(existing.copy(pendingScope = scope, pendingTaskChanges = null,
                pendingOccurrenceDueDate = occurrenceDueDate ?: existing.occurrenceDueDate ?: existing.dueDate))
            taskDao.softDelete(id)
            true
        }
        if (shouldQueue) mutationQueue.enqueueTaskDelete(id, generation)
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
    isDirty = isDirty,
    createdAt = createdAt,
)
