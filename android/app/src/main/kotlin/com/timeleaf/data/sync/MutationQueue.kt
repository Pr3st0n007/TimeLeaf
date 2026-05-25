package com.timeleaf.data.sync

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.TimeLeafApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MutationQueue @Inject constructor(
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val conflictResolver: ConflictResolver,
) {
    suspend fun flush() {
        flushEvents()
        flushTasks()
    }

    private suspend fun flushEvents() {
        val dirty = eventDao.getDirtyEvents()
        for (event in dirty) {
            try {
                if (event.isDeleted) {
                    if (event.syncedAt != null) {
                        api.deleteEvent(event.id)
                    }
                    eventDao.delete(event.id)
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
                            "recurrence_rule" to event.recurrenceRule,
                        )
                    )
                    val created = response.data
                    if (created != null) {
                        eventDao.delete(event.id)
                        eventDao.upsert(
                            event.copy(
                                id = created.id,
                                createdBy = created.created_by,
                                version = created.version,
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                createdAt = java.time.Instant.parse(created.created_at),
                                updatedAt = java.time.Instant.parse(created.updated_at),
                            )
                        )
                    }
                } else {
                    val response = api.updateEvent(
                        event.id,
                        changes = mapOf(
                            "title" to event.title,
                            "description" to event.description,
                            "start_at" to event.startAt.toString(),
                            "end_at" to event.endAt.toString(),
                            "version" to event.version,
                        )
                    )
                    if (response.error?.code == "CONFLICT") {
                        conflictResolver.resolveEventConflict(event, response.error.details)
                    } else if (response.data != null) {
                        eventDao.upsert(event.copy(isDirty = false))
                    }
                }
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }

    private suspend fun flushTasks() {
        val dirty = taskDao.getDirtyTasks()
        for (task in dirty) {
            try {
                if (task.isDeleted) {
                    api.deleteTask(task.id)
                } else {
                    val response = api.updateTask(
                        task.id,
                        changes = mapOf(
                            "title" to task.title,
                            "description" to task.description,
                            "priority" to task.priority,
                            "status" to task.status,
                            "version" to task.version,
                        )
                    )
                    if (response.error?.code == "CONFLICT") {
                        conflictResolver.resolveTaskConflict(task, response.error.details)
                    } else if (response.data != null) {
                        taskDao.upsert(task.copy(isDirty = false))
                    }
                }
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }
}
