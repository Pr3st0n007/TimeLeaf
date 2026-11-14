package com.timeleaf.data.sync

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.toEntity
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MutationQueue @Inject constructor(
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val notificationDao: NotificationDao,
    private val calendarDao: com.timeleaf.data.db.dao.CalendarDao,
    private val conflictResolver: ConflictResolver,
    private val conflictEventBus: ConflictEventBus,
) {
    suspend fun flush() {
        flushCalendars()
        flushEvents()
        flushTasks()
        flushNotifications()
    }

    /**
     * Mark a local task entity as dirty so it will be picked up on the next
     * sync flush. The entity is expected to already be persisted in the DB.
     */
    suspend fun enqueueTaskUpdate(task: TaskEntity) {
        if (!task.isDirty) {
            taskDao.upsert(task.copy(isDirty = true))
        }
        flushTasks()
    }

    suspend fun enqueueTaskDelete(id: String) {
        taskDao.softDelete(id)
        flushTasks()
    }

    /** Offline-first calendar creation. Stores locally first, then syncs. */
    suspend fun enqueueCalendarCreate(
        id: String,
        name: String,
        color: String,
        description: String?,
    ) {
        val entity = com.timeleaf.data.db.entity.CalendarEntity(
            id = id,
            ownerId = "", // Will be updated on sync
            name = name,
            color = color,
            description = description,
            isDefault = false,
            syncedAt = null, // Marks as locally-created
            isDirty = true,
            isDeleted = false,
            createdAt = java.time.Instant.now(),
            updatedAt = java.time.Instant.now(),
        )
        calendarDao.upsert(entity)
        flushCalendars()
    }

    suspend fun enqueueCalendarUpdate(calendar: com.timeleaf.data.db.entity.CalendarEntity) {
        if (!calendar.isDirty) {
            calendarDao.upsert(calendar.copy(isDirty = true))
        }
        flushCalendars()
    }

    suspend fun enqueueCalendarDelete(id: String) {
        calendarDao.softDelete(id)
        flushCalendars()
    }

    private suspend fun flushCalendars() {
        val dirty = calendarDao.getDirtyCalendars()
        for (calendar in dirty) {
            try {
                if (calendar.isDeleted) {
                    if (calendar.syncedAt != null) {
                        api.deleteCalendar(calendar.id)
                    }
                    calendarDao.delete(calendar.id)
                } else if (calendar.syncedAt == null) {
                    // Locally-created calendar — push as create.
                    val response = api.createCalendar(
                        mapOf(
                            "name" to calendar.name,
                            "color" to calendar.color,
                            "description" to calendar.description,
                        )
                    )
                    val created = response.data
                    if (created != null) {
                        calendarDao.delete(calendar.id)
                        calendarDao.upsert(
                            calendar.copy(
                                id = created.id,
                                ownerId = created.ownerId,
                                color = created.color,
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                createdAt = java.time.Instant.parse(created.createdAt),
                                updatedAt = java.time.Instant.parse(created.updatedAt),
                            )
                        )
                    }
                } else {
                    // Update existing calendar.
                    val response = api.updateCalendar(
                        calendar.id,
                        mapOf(
                            "name" to calendar.name,
                            "color" to calendar.color,
                            "description" to calendar.description,
                        )
                    )
                    if (response.data != null) {
                        calendarDao.upsert(
                            calendar.copy(
                                isDirty = false,
                                updatedAt = java.time.Instant.parse(response.data.updatedAt),
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }

    private suspend fun flushEvents() {
        val dirty = eventDao.getDirtyEvents()
        for (event in dirty) {
            try {
                if (event.isDeleted) {
                    if (event.syncedAt != null) {
                        val response = api.deleteEvent(
                            id = event.id,
                            scope = event.pendingScope,
                            occurrenceStart = event.pendingOccurrenceStart?.toString(),
                        )
                        if (response.error?.code == "FORBIDDEN") {
                            rejectEventPermission(event)
                            continue
                        }
                    }
                    eventDao.delete(event.id)
                    conflictEventBus.clearEventPermissionError(event.id)
                } else if (event.syncedAt == null) {
                    val response = api.createEvent(
                        mapOf(
                            "calendar_id" to event.calendarId,
                            "title" to event.title,
                            "description" to event.description,
                            "start_at" to event.startAt.toString(),
                            "end_at" to event.endAt.toString(),
                            "all_day" to event.allDay,
                            "location" to event.location,
                            "url" to event.url,
                            "label_color" to event.labelColor,
                            "recurrence_rule" to event.recurrenceRule,
                            "pinned" to event.pinned,
                            "participant_ids" to event.participantIds,
                            "optional_participant_ids" to event.optionalParticipantIds,
                            "attendee_group_id" to event.attendeeGroupId,
                        )
                    )
                    val created = response.data
                    if (created != null) {
                        eventDao.delete(event.id)
                        eventDao.upsert(
                            event.copy(
                                id = created.id,
                                createdBy = created.createdBy,
                                version = created.version,
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                createdAt = java.time.Instant.parse(created.createdAt),
                                updatedAt = java.time.Instant.parse(created.updatedAt),
                                attendeeGroupId = created.attendeeGroupId,
                            )
                        )
                        conflictEventBus.clearEventPermissionError(event.id)
                    } else if (response.error?.code == "FORBIDDEN") {
                        eventDao.delete(event.id)
                        conflictEventBus.rejectEventPermission(event.id, event.title)
                    }
                } else {
                    val response = api.updateEvent(
                        event.id,
                        scope = event.pendingScope,
                        occurrenceStart = event.pendingOccurrenceStart?.toString(),
                        changes = mapOf(
                            "title" to event.title,
                            "description" to event.description,
                            "start_at" to event.startAt.toString(),
                            "end_at" to event.endAt.toString(),
                            "all_day" to event.allDay,
                            "location" to event.location,
                            "url" to event.url,
                            "label_color" to event.labelColor,
                            "recurrence_rule" to event.recurrenceRule,
                            "recurrence_until" to event.recurrenceUntil?.toString(),
                            "reminder_offsets" to event.reminderOffsets,
                            "pinned" to event.pinned,
                            "status" to event.status,
                            "version" to event.version,
                        )
                    )
                    if (response.error?.code == "FORBIDDEN") {
                        rejectEventPermission(event)
                    } else if (response.error?.code == "CONFLICT") {
                        conflictResolver.resolveEventConflict(event, response.error.details)
                    } else if (response.data != null) {
                        eventDao.upsert(event.copy(
                            isDirty = false,
                            pendingScope = "this",
                            pendingOccurrenceStart = null,
                            version = response.data.version,
                        ))
                        conflictEventBus.clearEventPermissionError(event.id)
                    }
                }
            } catch (failure: HttpException) {
                if (failure.code() == 403) rejectEventPermission(event)
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }

    private suspend fun rejectEventPermission(event: com.timeleaf.data.db.entity.EventEntity) {
        val serverEvent = runCatching { api.getEvent(event.id).data }.getOrNull()
        if (serverEvent == null) eventDao.delete(event.id)
        else eventDao.upsert(serverEvent.toEntity(isDirty = false))
        conflictEventBus.rejectEventPermission(event.id, event.title)
    }

    private suspend fun flushTasks() {
        val dirty = taskDao.getDirtyTasks().toMutableList()
        var index = 0
        while (index < dirty.size) {
            val task = dirty[index++]
            try {
                when {
                    task.isDeleted && (task.syncedAt != null || task.pendingScope == "all") -> {
                        if (task.syncedAt != null) {
                            val response = api.deleteTask(
                                task.id, task.pendingScope, task.pendingOccurrenceDueDate, task.version,
                            )
                            if (response.error?.code == "CONFLICT") {
                                emitTaskDeletionConflict(task, response.error.details)
                                continue
                            }
                            if (response.error != null) continue
                            // A scoped delete changes the master rather than deleting it.
                            if (task.recurrenceRule != null && task.pendingScope != "all") {
                                val date = com.timeleaf.util.parseApiLocalDate(task.pendingOccurrenceDueDate)
                                // The mutation succeeded even if the following pull fails.
                                // Never retry it with the old version or overwrite unrelated
                                // locally queued work while refreshing the changed master.
                                taskDao.upsert(task.copy(isDirty = false, isDeleted = false, pendingTaskChanges = null,
                                    recurrenceExceptions = if (task.pendingScope == "this" && date != null)
                                        task.recurrenceExceptions + date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString()
                                        else task.recurrenceExceptions,
                                    recurrenceUntil = if (task.pendingScope == "this_and_future" && date != null)
                                        date.minusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC) else task.recurrenceUntil))
                                refreshTaskFamily(task)
                                continue
                            }
                        }
                        taskDao.delete(task.id)
                        if (task.recurrenceRule != null || task.parentTaskId != null || task.recurrenceSeriesId != null) {
                            refreshTaskFamily(task)
                        }
                        conflictEventBus.clearTaskAssignmentError(task.id)
                    }
                    task.syncedAt == null -> {
                        // Locally-created task — push as create.
                        val response = api.createTask(
                            mapOf(
                                "calendar_id" to task.calendarId,
                                "title" to task.title,
                                "description" to task.description,
                                "priority" to task.priority,
                                "status" to task.status,
                                "due_date" to task.dueDate,
                                "assigned_to" to task.assignedTo,
                                "assignee_ids" to task.assigneeIds,
                                "assignee_group_id" to task.assigneeGroupId,
                                "recurrence_rule" to task.recurrenceRule,
                                "recurrence_until" to task.recurrenceUntil?.toString(),
                                "reminder_offsets" to task.reminderOffsets.takeIf { it.isNotEmpty() },
                            )
                        )
                        val created = response.data
                        if (response.error?.code in setOf("FORBIDDEN", "VALIDATION_ERROR", "RESOURCE_NOT_FOUND")) {
                            conflictEventBus.rejectTaskAssignment(task.id, task.title)
                        } else if (created != null && response.error == null) {
                            conflictEventBus.clearTaskAssignmentError(task.id)
                            taskDao.delete(task.id)
                            val pendingMutation = task.pendingTaskChanges != null ||
                                (task.isDeleted && task.pendingScope != "all")
                            val syncedTask = task.copy(
                                    id = created.id,
                                    createdBy = created.createdBy,
                                    version = created.version,
                                    syncedAt = java.time.Instant.now(),
                                    isDirty = pendingMutation,
                                    createdAt = java.time.Instant.parse(created.createdAt),
                                    updatedAt = java.time.Instant.parse(created.updatedAt),
                                    recurrenceRule = created.recurrenceRule,
                                    recurrenceSeriesId = created.recurrenceSeriesId,
                                    occurrenceDueDate = com.timeleaf.util.normalizeApiLocalDate(if (created.recurrenceRule != null) created.dueDate else created.occurrenceDueDate),
                                    seriesOrderDate = com.timeleaf.util.normalizeApiLocalDate(created.seriesOrderDate ?: if (created.recurrenceRule != null) created.occurrenceDueDate else null),
                                    recurrenceExceptions = created.recurrenceExceptions ?: emptyList(),
                                    recurrenceUntil = created.recurrenceUntil?.let { java.time.Instant.parse(it) },
                                    reminderOffsets = created.reminderOffsets ?: emptyList(),
                                )
                            taskDao.upsert(syncedTask)
                            if (pendingMutation) dirty.add(syncedTask)
                        }
                    }
                    else -> {
                        val response = api.updateTask(
                            task.id,
                            scope = task.pendingScope,
                            occurrenceDueDate = task.pendingOccurrenceDueDate,
                            changes = mapOf(
                                "calendar_id" to task.calendarId,
                                "title" to task.title,
                                "scope" to task.pendingScope,
                                "occurrence_due_date" to task.pendingOccurrenceDueDate,
                                "description" to task.description,
                                "priority" to task.priority,
                                "status" to task.status,
                                "due_date" to task.dueDate,
                                "assigned_to" to task.assignedTo,
                                "assignee_ids" to task.assigneeIds,
                                "assignee_group_id" to task.assigneeGroupId,
                                "recurrence_rule" to task.recurrenceRule,
                                "recurrence_until" to task.recurrenceUntil?.toString(),
                                "parent_task_id" to task.parentTaskId,
                                "reminder_offsets" to task.reminderOffsets.takeIf { it.isNotEmpty() },
                                "version" to task.version,
                            ) + (task.pendingTaskChanges?.let { json ->
                                com.google.gson.Gson().fromJson<Map<String, Any?>>(json,
                                    object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type)
                            } ?: emptyMap())
                        )
                        if (response.error?.code in setOf("FORBIDDEN", "VALIDATION_ERROR", "RESOURCE_NOT_FOUND")) {
                            conflictEventBus.rejectTaskAssignment(task.id, task.title)
                        } else if (response.error?.code == "CONFLICT") {
                            val serverDetails = response.error.details
                            // The backend nests the winning row under
                            // `current_server_state`; the version we must adopt for
                            // a client-wins retry lives inside that map.
                            @Suppress("UNCHECKED_CAST")
                            val currentServerState =
                                serverDetails?.get("current_server_state") as? Map<String, Any?>
                            if (currentServerState == null) {
                                android.util.Log.w(
                                    "MutationQueue",
                                    "Task CONFLICT payload missing current_server_state; falling back to raw details",
                                )
                            }
                            val serverState = currentServerState ?: serverDetails ?: emptyMap()
                            conflictEventBus.emitTaskConflict(
                                TaskConflictEvent(
                                    localChanges = mapOf(
                                        "calendar_id" to task.calendarId,
                                        "title" to task.title,
                                        "status" to task.status,
                                        "priority" to task.priority,
                                        "due_date" to task.dueDate,
                                        "assigned_to" to task.assignedTo,
                                        "assignee_ids" to task.assigneeIds,
                                        "assignee_group_id" to task.assigneeGroupId,
                                        "description" to task.description,
                                    ),
                                    serverState = serverState,
                                    taskId = task.id,
                                    serverVersion = (serverState["version"] as? Double)?.toInt()
                                        ?: (serverState["version"] as? Int)
                                        ?: task.version,
                                )
                            )
                            // Keep task dirty — user resolves via ConflictDialog
                        } else if (response.data != null && response.error == null) {
                            conflictEventBus.clearTaskAssignmentError(task.id)
                            val saved = response.data
                            if (saved.id != task.id) {
                                taskDao.upsert(task.copy(isDirty = false, pendingTaskChanges = null))
                                refreshTaskFamily(task)
                            }
                            taskDao.upsert(task.copy(
                                id = saved.id,
                                title = saved.title,
                                description = saved.description,
                                priority = saved.priority,
                                status = saved.status,
                                dueDate = com.timeleaf.util.normalizeApiLocalDate(saved.dueDate),
                                assignedTo = saved.assignedTo,
                                assigneeIds = saved.assigneeIds ?: listOfNotNull(saved.assignedTo),
                                assigneeGroupId = saved.assigneeGroupId,
                                recurrenceRule = saved.recurrenceRule,
                                recurrenceSeriesId = saved.recurrenceSeriesId,
                                occurrenceDueDate = com.timeleaf.util.normalizeApiLocalDate(if (saved.recurrenceRule != null) saved.dueDate else saved.occurrenceDueDate),
                                seriesOrderDate = com.timeleaf.util.normalizeApiLocalDate(saved.seriesOrderDate ?: if (saved.recurrenceRule != null) saved.occurrenceDueDate else null),
                                recurrenceExceptions = saved.recurrenceExceptions ?: emptyList(),
                                recurrenceUntil = saved.recurrenceUntil?.let { java.time.Instant.parse(it) },
                                parentTaskId = saved.parentTaskId,
                                reminderOffsets = saved.reminderOffsets ?: emptyList(),
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                pendingScope = "this",
                                pendingOccurrenceDueDate = null,
                                pendingTaskChanges = null,
                                version = saved.version,
                            ))
                            saved.nextTask?.let { taskDao.upsert(it.toEntity()) }
                        }
                    }
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                if (task.isDeleted && failure is HttpException && failure.code() == 409) {
                    emitTaskDeletionConflict(task)
                }
                if (failure is HttpException && failure.code() in setOf(400, 403, 404)) {
                    conflictEventBus.rejectTaskAssignment(task.id, task.title)
                }
            }
        }
    }

    private suspend fun emitTaskDeletionConflict(
        task: TaskEntity,
        details: Map<String, Any?>? = null,
    ) {
        @Suppress("UNCHECKED_CAST")
        var state = details?.get("current_server_state") as? Map<String, Any?> ?: details ?: emptyMap()
        if (state["version"] == null) {
            val remote = try {
                api.getTasks().data?.firstOrNull { it.id == task.id }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                null
            }
            if (remote != null) {
                state = mapOf(
                    "id" to remote.id,
                    "calendar_id" to remote.calendarId,
                    "title" to remote.title,
                    "description" to remote.description,
                    "priority" to remote.priority,
                    "due_date" to remote.dueDate,
                    "status" to remote.status,
                    "version" to remote.version,
                )
            }
        }
        val serverVersion = (state["version"] as? Double)?.toInt()
            ?: (state["version"] as? Int)
            ?: task.version
        conflictEventBus.emitTaskConflict(
            TaskConflictEvent(
                localChanges = mapOf(
                    "delete" to true,
                    "scope" to task.pendingScope,
                    "occurrence_due_date" to task.pendingOccurrenceDueDate,
                ),
                serverState = state,
                taskId = task.id,
                serverVersion = serverVersion,
            )
        )
    }

    private suspend fun refreshTaskFamily(changed: TaskEntity) {
        try {
            val response = api.getTasks()
            val remote = response.data ?: return
            if (response.error != null) return
            val root = changed.parentTaskId ?: changed.id
            val seriesId = changed.recurrenceSeriesId ?: changed.parentTaskId ?: changed.id
            val family = remote.filter {
                it.id == root || it.parentTaskId == root || it.id == changed.id ||
                    it.recurrenceSeriesId == seriesId
            }
            val local = taskDao.getActiveTasks()
            for (task in family) {
                val cached = local.firstOrNull { it.id == task.id }
                if (cached?.isDirty != true || task.id == changed.id) taskDao.upsert(task.toEntity())
            }
            val present = family.map { it.id }.toSet()
            // Named fields avoid coupling this predicate to TaskEntity's positional column order.
            @Suppress("DestructuringDeclaration")
            for (task in local) {
                if ((task.id == root || task.parentTaskId == root || task.id == changed.id ||
                        task.recurrenceSeriesId == seriesId) &&
                    task.id !in present && (!task.isDirty || task.id == changed.id)) taskDao.delete(task.id)
            }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            // The successful mutation is already clean; regular sync will refresh it.
        }
    }

    private suspend fun flushNotifications() {
        val dirty = notificationDao.getDirty()
        // Only id and readAt matter; keep named fields instead of skipping intervening columns.
        @Suppress("DestructuringDeclaration")
        for (n in dirty) {
            try {
                if (n.readAt != null) {
                    api.markNotificationRead(n.id)
                }
                notificationDao.clearDirty(n.id)
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }
}
