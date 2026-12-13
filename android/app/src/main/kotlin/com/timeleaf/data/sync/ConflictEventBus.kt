package com.timeleaf.data.sync

import android.content.Context
import androidx.core.content.edit
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import dagger.hilt.android.qualifiers.ApplicationContext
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

/**
 * Keeps "your edit was discarded" notices until they were shown. The discarded local row
 * is gone by then, so unlike conflicts a notice cannot be rebuilt by the next sync and
 * would otherwise be lost when a background sync raises it and the process dies.
 */
private class DiscardedEditNoticeStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("discarded_edit_notices", Context.MODE_PRIVATE)

    private fun currentUserId(): String? = runCatching { SessionStore.userId(appContext) }.getOrNull()

    /** Notices of the signed-in account; those of another account are dropped. */
    fun load(): Map<String, EventTargetDeletedNotice> {
        val owner = currentUserId()
        if (owner == null || prefs.getString(OWNER_KEY, null) != owner) {
            clear()
            return emptyMap()
        }
        return prefs.all
            .filterKeys { it != OWNER_KEY }
            .mapNotNull { (eventId, title) -> (title as? String)?.let { eventId to EventTargetDeletedNotice(eventId, it) } }
            .toMap()
    }

    fun put(notice: EventTargetDeletedNotice) {
        val owner = currentUserId() ?: return
        prefs.edit {
            if (prefs.getString(OWNER_KEY, null) != owner) clear()
            putString(OWNER_KEY, owner)
            putString(notice.eventId, notice.title)
        }
    }

    fun remove(eventId: String) = prefs.edit { remove(eventId) }

    fun clear() = prefs.edit { clear() }

    private companion object {
        // Event ids are UUIDs, so this key cannot collide with one.
        const val OWNER_KEY = "owner_user_id"
    }
}

@Singleton
class ConflictEventBus private constructor(private val discardedEditNotices: DiscardedEditNoticeStore?) {
    @Inject constructor(@ApplicationContext context: Context) : this(DiscardedEditNoticeStore(context))

    /** In-memory only; for tests. */
    constructor() : this(null)

    private val _taskAssignmentErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val taskAssignmentErrors = _taskAssignmentErrors.asStateFlow()

    private val _eventPermissionErrors = MutableStateFlow<Map<String, EventPermissionError>>(emptyMap())
    val eventPermissionErrors = _eventPermissionErrors.asStateFlow()
    private val _eventTargetDeletedNotices = MutableStateFlow(discardedEditNotices?.load().orEmpty())
    val eventTargetDeletedNotices = _eventTargetDeletedNotices.asStateFlow()

    fun rejectEventPermission(eventId: String, title: String, generation: Long, localDraft: Boolean = false) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _eventPermissionErrors.update { it + (eventId to EventPermissionError(title, localDraft)) }
        }
    }

    fun clearEventPermissionError(eventId: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _eventPermissionErrors.update { it - eventId } }
    }

    fun clearEventPermissionError(eventId: String) {
        clearEventPermissionError(eventId, ConflictSessionBoundary.capture())
    }

    fun reportEventTargetDeleted(eventId: String, title: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            val notice = EventTargetDeletedNotice(eventId, title)
            discardedEditNotices?.put(notice)
            _eventTargetDeletedNotices.update { it + (eventId to notice) }
        }
    }

    fun clearEventTargetDeletedNotice(eventId: String, generation: Long = ConflictSessionBoundary.capture()) {
        ConflictSessionBoundary.ifCurrent(generation) {
            discardedEditNotices?.remove(eventId)
            _eventTargetDeletedNotices.update { it - eventId }
        }
    }

    fun rejectTaskAssignment(taskId: String, title: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _taskAssignmentErrors.update { it + (taskId to "Could not sync \"$title\". Calendar membership changed. Reopen the task and correct its people or calendar.") }
        }
    }

    fun clearTaskAssignmentError(taskId: String, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) { _taskAssignmentErrors.update { it - taskId } }
    }

    private val _taskConflicts = MutableStateFlow<Map<String, TaskConflictEvent>>(emptyMap())
    val taskConflicts = _taskConflicts.asStateFlow()
    private val _eventConflicts = MutableStateFlow<Map<String, EventConflictEvent>>(emptyMap())
    val eventConflicts = _eventConflicts.asStateFlow()

    init { ConflictSessionBoundary.register(this) }

    fun taskConflict(taskId: String): TaskConflictEvent? = _taskConflicts.value[taskId]

    fun emitTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (event.sessionGeneration == generation) _taskConflicts.update { it + (event.taskId to event) }
        }
    }

    fun clearTaskConflict(event: TaskConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _taskConflicts.update { if (it[event.taskId] == event) it - event.taskId else it }
        }
    }

    fun eventConflict(eventId: String): EventConflictEvent? = _eventConflicts.value[eventId]

    fun emitEventConflict(event: EventConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            if (event.sessionGeneration == generation) _eventConflicts.update { it + (event.eventId to event) }
        }
    }

    fun clearEventConflict(event: EventConflictEvent, generation: Long) {
        ConflictSessionBoundary.ifCurrent(generation) {
            _eventConflicts.update { if (it[event.eventId] == event) it - event.eventId else it }
        }
    }

    internal fun clearForSessionBoundary() {
        _taskConflicts.value = emptyMap()
        _eventConflicts.value = emptyMap()
        _taskAssignmentErrors.value = emptyMap()
        _eventPermissionErrors.value = emptyMap()
        _eventTargetDeletedNotices.value = emptyMap()
        discardedEditNotices?.clear()
    }
}
