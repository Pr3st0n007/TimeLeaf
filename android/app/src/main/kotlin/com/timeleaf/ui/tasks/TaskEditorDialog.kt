package com.timeleaf.ui.tasks

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorDialog(
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assignedTo: String?,
        calendarId: String?,
    ) -> Unit,
    onDelete: (() -> Unit)? = null,
    existingTask: Task? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = existingTask != null
    val noCalendarsWarning = stringResource(R.string.tasks_no_calendars_warning)

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var title by remember { mutableStateOf(existingTask?.title ?: "") }
    var description by remember { mutableStateOf(existingTask?.description ?: "") }
    var priority by remember { mutableStateOf(existingTask?.priority ?: TaskPriority.MEDIUM) }
    var status by remember { mutableStateOf(existingTask?.status ?: TaskStatus.OPEN) }
    var dueDate by remember { mutableStateOf(existingTask?.dueDate) }
    var assignedTo by remember { mutableStateOf(existingTask?.assignedTo ?: "") }
    var priorityMenuOpen by remember { mutableStateOf(false) }
    var statusMenuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        scope.launch {
            try {
                val response = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars() }
                val list = response.data.orEmpty()
                calendars = list
                selectedCalendar = if (existingTask?.calendarId != null) {
                    list.firstOrNull { it.id == existingTask.calendarId }
                        ?: list.firstOrNull { it.is_default }
                        ?: list.firstOrNull()
                } else {
                    list.firstOrNull { it.is_default } ?: list.firstOrNull()
                }
                if (list.isEmpty()) {
                    loadError = noCalendarsWarning
                }
            } catch (e: Exception) {
                loadError = "Failed to load calendars: ${e.message ?: "unknown error"}"
            }
        }
    }

    val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")

    fun showDate(current: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(
            context,
            { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
            current.year, current.monthValue - 1, current.dayOfMonth,
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(16.dp),
        title = { Text(stringResource(if (isEdit) R.string.tasks_edit else R.string.tasks_new)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.tasks_field_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.tasks_field_description)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )

                ExposedDropdownMenuBox(
                    expanded = calendarMenuOpen,
                    onExpandedChange = { calendarMenuOpen = !calendarMenuOpen },
                ) {
                    OutlinedTextField(
                        value = selectedCalendar?.name ?: stringResource(R.string.tasks_no_calendar),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.tasks_field_calendar)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = calendarMenuOpen,
                        onDismissRequest = { calendarMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tasks_no_calendar)) },
                            onClick = {
                                selectedCalendar = null
                                calendarMenuOpen = false
                            },
                        )
                        calendars.forEach { cal ->
                            DropdownMenuItem(
                                text = { Text(cal.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    selectedCalendar = cal
                                    calendarMenuOpen = false
                                },
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = priorityMenuOpen,
                    onExpandedChange = { priorityMenuOpen = !priorityMenuOpen },
                ) {
                    OutlinedTextField(
                        value = priority.label(context),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.tasks_field_priority)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = priorityMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = priorityMenuOpen,
                        onDismissRequest = { priorityMenuOpen = false },
                    ) {
                        TaskPriority.entries.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.label(context)) },
                                onClick = {
                                    priority = p
                                    priorityMenuOpen = false
                                },
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = statusMenuOpen,
                    onExpandedChange = { statusMenuOpen = !statusMenuOpen },
                ) {
                    OutlinedTextField(
                        value = status.label(context),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.tasks_field_status)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = statusMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = statusMenuOpen,
                        onDismissRequest = { statusMenuOpen = false },
                    ) {
                        TaskStatus.entries.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(s.label(context)) },
                                onClick = {
                                    status = s
                                    statusMenuOpen = false
                                },
                            )
                        }
                    }
                }

                Text(stringResource(R.string.tasks_field_due_date), style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { showDate(dueDate ?: LocalDate.now()) { dueDate = it } },
                    ) {
                        Text(dueDate?.format(dateFmt) ?: "—")
                    }
                    if (dueDate != null) {
                        TextButton(onClick = { dueDate = null }) {
                            Text(stringResource(R.string.tasks_field_due_date_clear))
                        }
                    }
                }

                OutlinedTextField(
                    value = assignedTo,
                    onValueChange = { assignedTo = it },
                    label = { Text(stringResource(R.string.tasks_field_assignee)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isEdit && onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text(stringResource(R.string.tasks_delete_action)) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = {
                    onSave(
                        title.trim(),
                        description.ifBlank { null },
                        priority,
                        status,
                        dueDate,
                        assignedTo.trim().ifBlank { null },
                        selectedCalendar?.id,
                    )
                },
            ) { Text(stringResource(if (isEdit) R.string.tasks_save else R.string.tasks_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tasks_cancel)) }
        },
    )

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.tasks_delete_confirm_title)) },
            text = { Text(stringResource(R.string.tasks_delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.tasks_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.tasks_cancel))
                }
            },
        )
    }
}

private fun TaskPriority.label(context: android.content.Context): String = when (this) {
    TaskPriority.LOW -> context.getString(R.string.tasks_priority_low)
    TaskPriority.MEDIUM -> context.getString(R.string.tasks_priority_medium)
    TaskPriority.HIGH -> context.getString(R.string.tasks_priority_high)
    TaskPriority.URGENT -> context.getString(R.string.tasks_priority_urgent)
}

private fun TaskStatus.label(context: android.content.Context): String = when (this) {
    TaskStatus.OPEN -> context.getString(R.string.tasks_filter_open)
    TaskStatus.IN_PROGRESS -> context.getString(R.string.tasks_filter_in_progress)
    TaskStatus.DONE -> context.getString(R.string.tasks_filter_done)
    TaskStatus.CANCELLED -> context.getString(R.string.tasks_filter_cancelled)
}
