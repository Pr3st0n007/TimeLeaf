package com.timeleaf.data.sync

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

@Singleton
class ConflictEventBus @Inject constructor() {
    private val _taskAssignmentErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val taskAssignmentErrors = _taskAssignmentErrors.asStateFlow()

    private val _eventPermissionErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val eventPermissionErrors = _eventPermissionErrors.asStateFlow()

    fun rejectEventPermission(eventId: String, title: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _eventPermissionErrors.value += eventId to title }
    }

    fun clearEventPermissionError(eventId: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _eventPermissionErrors.value -= eventId }
    }

    fun clearEventPermissionError(eventId: String) {
        clearEventPermissionError(eventId, ConflictSessionBoundary.capture())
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

    init { ConflictSessionBoundary.register(this) }

    fun taskConflict(taskId: String): TaskConflictEvent? = _taskConflicts.value[taskId]

    suspend fun emitTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (event.sessionGeneration == generation) _taskConflicts.value += event.taskId to event
        }
    }

    fun clearTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (_taskConflicts.value[event.taskId] == event) _taskConflicts.value -= event.taskId
        }
    }

    internal fun clearForSessionBoundary() {
        _taskConflicts.value = emptyMap()
        _taskAssignmentErrors.value = emptyMap()
        _eventPermissionErrors.value = emptyMap()
    }
}
