package com.timeleaf.data.sync

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.TimeLeafApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MutationQueue @Inject constructor(
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val notificationDao: NotificationDao,
    private val conflictResolver: ConflictResolver,
) {
    suspend fun flush() {
        flushEvents()
        flushTasks()
        flushNotifications()
    }

    private suspend fun flushEvents() {
        val dirty = eventDao.getDirtyEvents()
        for (event in dirty) {
            try {
                if (event.isDeleted) {
                    api.deleteEvent(event.id)
                    eventDao.delete(event.id)
                } else {
                    val response = api.updateEvent(
                        event.id,
                        scope = event.pendingScope,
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
                            "status" to event.status,
                            "version" to event.version,
                        )
                    )
                    if (response.error?.code == "CONFLICT") {
                        conflictResolver.resolveEventConflict(event, response.error.details)
                    } else if (response.data != null) {
                        eventDao.upsert(event.copy(
                            isDirty = false,
                            pendingScope = "this",
                            version = response.data.version,
                        ))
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

    private suspend fun flushNotifications() {
        val dirty = notificationDao.getDirty()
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
