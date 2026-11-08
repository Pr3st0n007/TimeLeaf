package com.timeleaf.ui.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.Composable
import java.time.LocalDate

@Stable
class CreationDraftState internal constructor(initialDate: LocalDate, initialType: CreationEntryType) {
    internal var title by mutableStateOf("")
    internal var description by mutableStateOf("")
    internal var calendarId by mutableStateOf<String?>(null)
    internal var eventDate by mutableStateOf(if (initialType == CreationEntryType.EVENT) initialDate else null)
    internal var taskDueDate by mutableStateOf<LocalDate?>(null)
    internal var eventDatePrepared by mutableStateOf(initialType == CreationEntryType.EVENT)
    internal var taskDatePrepared by mutableStateOf(initialType == CreationEntryType.TASK)
    internal var eventFormInitialized by mutableStateOf(false)
    internal var taskFormInitialized by mutableStateOf(false)
    internal var calendarFallback by mutableStateOf(false)

    internal fun switchToTask(eventStartDate: LocalDate) {
        eventDate = eventStartDate
        if (!taskDatePrepared) {
            taskDueDate = eventStartDate
            taskDatePrepared = true
        }
        calendarFallback = false
    }

    internal fun switchToEvent(today: LocalDate, dueDate: LocalDate?) {
        if (!eventDatePrepared) {
            eventDate = dueDate ?: today
            eventDatePrepared = true
        }
        calendarFallback = false
    }
}

internal typealias TaskCreationCallback = (
    String,
    String?,
    com.timeleaf.domain.model.TaskPriority,
    com.timeleaf.domain.model.TaskStatus,
    LocalDate?,
    List<String>,
    String?,
    String,
    String?,
    String,
) -> Unit

@Composable
internal fun EventTaskCreationDialog(
    initialDate: LocalDate,
    initialType: CreationEntryType,
    onDismiss: () -> Unit,
    onEventSaved: () -> Unit,
    onTaskSave: TaskCreationCallback,
) {
    val draft = androidx.compose.runtime.remember(initialDate, initialType) {
        CreationDraftState(initialDate, initialType)
    }
    var activeType by androidx.compose.runtime.remember(initialType) {
        mutableStateOf(initialType)
    }

    EventEditorDialog(
        initialDate = draft.eventDate ?: initialDate,
        onDismiss = onDismiss,
        onSaved = onEventSaved,
        visible = activeType == CreationEntryType.EVENT,
        sharedDraft = draft,
        onSwitchToTask = { eventDate ->
            draft.switchToTask(eventDate)
            activeType = CreationEntryType.TASK
        },
    )
    com.timeleaf.ui.tasks.TaskEditorDialog(
        onDismiss = onDismiss,
        onSave = onTaskSave,
        visible = activeType == CreationEntryType.TASK,
        sharedDraft = draft,
        onSwitchToEvent = { dueDate ->
            draft.switchToEvent(LocalDate.now(), dueDate)
            activeType = CreationEntryType.EVENT
        },
    )
}