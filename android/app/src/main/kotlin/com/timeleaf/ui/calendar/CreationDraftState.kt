package com.timeleaf.ui.calendar

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Stable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import java.time.LocalDate

@Stable
class CreationDraftState internal constructor(
    internal val initialDate: LocalDate,
    internal val initialType: CreationEntryType,
) {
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

    internal companion object {
        val Saver: Saver<CreationDraftState, Bundle> = Saver(
            save = { state ->
                Bundle().apply {
                    putString("initialDate", state.initialDate.toString())
                    putString("initialType", state.initialType.name)
                    putString("title", state.title)
                    putString("description", state.description)
                    putString("calendarId", state.calendarId)
                    putString("eventDate", state.eventDate?.toString())
                    putString("taskDueDate", state.taskDueDate?.toString())
                    putBoolean("eventDatePrepared", state.eventDatePrepared)
                    putBoolean("taskDatePrepared", state.taskDatePrepared)
                    putBoolean("eventFormInitialized", state.eventFormInitialized)
                    putBoolean("taskFormInitialized", state.taskFormInitialized)
                    putBoolean("calendarFallback", state.calendarFallback)
                }
            },
            restore = { bundle ->
                CreationDraftState(
                    initialDate = LocalDate.parse(requireNotNull(bundle.getString("initialDate"))),
                    initialType = CreationEntryType.valueOf(requireNotNull(bundle.getString("initialType"))),
                ).apply {
                    title = bundle.getString("title").orEmpty()
                    description = bundle.getString("description").orEmpty()
                    calendarId = bundle.getString("calendarId")
                    eventDate = bundle.getString("eventDate")?.let(LocalDate::parse)
                    taskDueDate = bundle.getString("taskDueDate")?.let(LocalDate::parse)
                    eventDatePrepared = bundle.getBoolean("eventDatePrepared")
                    taskDatePrepared = bundle.getBoolean("taskDatePrepared")
                    eventFormInitialized = bundle.getBoolean("eventFormInitialized")
                    taskFormInitialized = bundle.getBoolean("taskFormInitialized")
                    calendarFallback = bundle.getBoolean("calendarFallback")
                }
            },
        )
    }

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

@Composable
internal fun EditorDialogHost(
    visible: Boolean,
    embeddedInDialog: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (visible) {
        if (embeddedInDialog) {
            content()
        } else {
            Dialog(
                onDismissRequest = onDismissRequest,
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                content()
            }
        }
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
    val draft by rememberSaveable(initialDate, initialType, stateSaver = CreationDraftState.Saver) {
        mutableStateOf(CreationDraftState(initialDate, initialType))
    }
    var activeType by rememberSaveable(initialType) {
        mutableStateOf(initialType)
    }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current

    Dialog(
        onDismissRequest = { unsavedChangesGuard.requestLeave(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EventEditorDialog(
            initialDate = draft.eventDate ?: initialDate,
            onDismiss = onDismiss,
            onSaved = onEventSaved,
            visible = activeType == CreationEntryType.EVENT,
            embeddedInDialog = true,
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
            embeddedInDialog = true,
            sharedDraft = draft,
            onSwitchToEvent = { dueDate ->
                draft.switchToEvent(LocalDate.now(), dueDate)
                activeType = CreationEntryType.EVENT
            },
        )
    }
}