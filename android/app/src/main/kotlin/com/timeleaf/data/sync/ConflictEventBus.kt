package com.timeleaf.data.sync

import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class TaskConflictEvent(
    val localChanges: Map<String, Any?>,
    val serverState: Map<String, Any?>,
    val taskId: String,
    val serverVersion: Int?,
    val localTask: TaskEntity? = null,
    val serverSnapshotAvailable: Boolean = false,
    val sessionGeneration: Long = ConflictSessionBoundary.capture(),
)

data class EventConflictEvent(
    val eventId: String,
    val localEvent: EventEntity,
    val serverEvent: EventEntity?,
    val serverVersion: Int?,
    val serverDeleted: Boolean,
    val localChanges: Map<String, Any?>,
    val serverState: Map<String, Any?>,
    val serverSnapshotAvailable: Boolean,
    val sessionGeneration: Long = ConflictSessionBoundary.capture(),
)

data class EventPermissionError(
    val title: String,
    val localDraft: Boolean,
)

data class EventTargetDeletedNotice(val eventId: String, val title: String)

@Singleton
class ConflictEventBus @Inject constructor() {
    private val _taskAssignmentErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val taskAssignmentErrors = _taskAssignmentErrors.asStateFlow()

    private val _eventPermissionErrors = MutableStateFlow<Map<String, EventPermissionError>>(emptyMap())
    val eventPermissionErrors = _eventPermissionErrors.asStateFlow()
    private val _eventTargetDeletedNotices = MutableStateFlow<Map<String, EventTargetDeletedNotice>>(emptyMap())
    val eventTargetDeletedNotices = _eventTargetDeletedNotices.asStateFlow()

    fun rejectEventPermission(eventId: String, title: String, generation: Long, localDraft: Boolean = false) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _eventPermissionErrors.value += eventId to EventPermissionError(title, localDraft)
        }
    }

    fun clearEventPermissionError(eventId: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _eventPermissionErrors.value -= eventId }
    }

    fun clearEventPermissionError(eventId: String) {
        clearEventPermissionError(eventId, ConflictSessionBoundary.capture())
    }

    fun reportEventTargetDeleted(eventId: String, title: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _eventTargetDeletedNotices.value += eventId to EventTargetDeletedNotice(eventId, title)
        }
    }

    fun clearEventTargetDeletedNotice(eventId: String, generation: Long = ConflictSessionBoundary.capture()) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _eventTargetDeletedNotices.value -= eventId
        }
    }

    fun rejectTaskAssignment(taskId: String, title: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _taskAssignmentErrors.value += taskId to "Could not sync \"$title\". Calendar membership changed. Reopen the task and correct its people or calendar."
        }
    }

    fun clearTaskAssignmentError(taskId: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _taskAssignmentErrors.value -= taskId }
    }

    private val _taskConflicts = MutableStateFlow<Map<String, TaskConflictEvent>>(emptyMap())
    val taskConflicts = _taskConflicts.asStateFlow()
    private val _eventConflicts = MutableStateFlow<Map<String, EventConflictEvent>>(emptyMap())
    val eventConflicts = _eventConflicts.asStateFlow()

    init { ConflictSessionBoundary.register(this) }

    fun taskConflict(taskId: String): TaskConflictEvent? = _taskConflicts.value[taskId]

    fun emitTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (event.sessionGeneration == generation) _taskConflicts.value += event.taskId to event
        }
    }

    fun clearTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (_taskConflicts.value[event.taskId] == event) _taskConflicts.value -= event.taskId
        }
    }

    fun eventConflict(eventId: String): EventConflictEvent? = _eventConflicts.value[eventId]

    fun emitEventConflict(event: EventConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (event.sessionGeneration == generation) _eventConflicts.value += event.eventId to event
        }
    }

    fun clearEventConflict(event: EventConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (_eventConflicts.value[event.eventId] == event) _eventConflicts.value -= event.eventId
        }
    }

    internal fun clearForSessionBoundary() {
        _taskConflicts.value = emptyMap()
        _eventConflicts.value = emptyMap()
        _taskAssignmentErrors.value = emptyMap()
        _eventPermissionErrors.value = emptyMap()
        _eventTargetDeletedNotices.value = emptyMap()
    }
}
