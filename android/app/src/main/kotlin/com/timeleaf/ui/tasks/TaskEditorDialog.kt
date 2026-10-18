package com.timeleaf.ui.tasks

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.timeleaf.R
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.CalendarMemberDto
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.uiDeps
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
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
        recurrenceRule: String?,
        editScope: String,
    ) -> Unit,
    onDelete: (() -> Unit)? = null,
    existingTask: Task? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = existingTask != null
    val noCalendarsWarning = stringResource(R.string.tasks_no_calendars_warning)
    
    val commentsViewModel: TaskCommentsViewModel = hiltViewModel()
    val subtaskRepository = context.uiDeps().subtaskRepository()

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    
    // STEP 20: Calendar members for assignee dropdown
    var members by remember { mutableStateOf<List<CalendarMemberDto>>(emptyList()) }
    var assigneeMenuOpen by remember { mutableStateOf(false) }

    var title by remember { mutableStateOf(existingTask?.title ?: "") }
    var description by remember { mutableStateOf(existingTask?.description ?: "") }
    var priority by remember { mutableStateOf(existingTask?.priority ?: TaskPriority.MEDIUM) }
    var status by remember { mutableStateOf(existingTask?.status ?: TaskStatus.OPEN) }
    var dueDate by remember { mutableStateOf(existingTask?.dueDate) }
    var assignedToUserId by remember { mutableStateOf(existingTask?.assignedTo) }
    var priorityMenuOpen by remember { mutableStateOf(false) }
    var statusMenuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    
    // STEP 21: Subtasks state
    var subtasks by remember { mutableStateOf<List<SubtaskEntity>>(emptyList()) }
    var newSubtaskTitle by remember { mutableStateOf("") }
    
    // STEP 22: Comments state
    val commentsState = commentsViewModel.state.collectAsState()
    var newCommentBody by remember { mutableStateOf("") }
    var editingCommentId by remember { mutableStateOf<String?>(null) }
    var editingCommentBody by remember { mutableStateOf("") }
    
    // STEP 23: Recurring tasks state
    var repeatEnabled by remember { mutableStateOf(existingTask?.recurrenceRule != null) }
    var recurrenceValue by remember { mutableStateOf(existingTask?.recurrenceRule) }
    var showRecurrenceDialog by remember { mutableStateOf(false) }
    var showScopeDialog by remember { mutableStateOf(false) }

    fun save(editScope: String) {
        onSave(
            title.trim(), description.ifBlank { null }, priority, status, dueDate,
            assignedToUserId?.ifBlank { null }, selectedCalendar?.id,
            if (repeatEnabled) recurrenceValue else null, editScope,
        )
    }

    LaunchedEffect(Unit) {
        scope.launch {
            try {
                val response = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars() }
                val list = response.data.orEmpty()
                val defaults = withContext(Dispatchers.IO) { context.uiDeps().api().getMe().data }
                calendars = list
                selectedCalendar = if (existingTask?.calendarId != null) {
                    list.firstOrNull { it.id == existingTask.calendarId }
                        ?: list.firstOrNull { it.id == defaults?.default_task_calendar_id }
                        ?: list.firstOrNull { it.personal_user_id == defaults?.id }
                        ?: list.firstOrNull { it.is_default }
                        ?: list.firstOrNull()
                } else {
                    list.firstOrNull { it.id == defaults?.default_task_calendar_id }
                        ?: list.firstOrNull { it.personal_user_id == defaults?.id }
                        ?: list.firstOrNull { it.is_default }
                        ?: list.firstOrNull()
                }
                if (list.isEmpty()) {
                    loadError = noCalendarsWarning
                }
            } catch (e: Exception) {
                loadError = "Failed to load calendars: ${e.message ?: "unknown error"}"
            }
        }
    }
    
    // STEP 20: Load calendar members when calendar is selected
    LaunchedEffect(selectedCalendar?.id) {
        selectedCalendar?.id?.let { calendarId ->
            scope.launch {
                runCatching {
                    val response = withContext(Dispatchers.IO) { 
                        context.uiDeps().api().getCalendarMembers(calendarId) 
                    }
                    members = response.data?.members.orEmpty()
                }.onFailure { e ->
                    members = emptyList()
                }
            }
        }
    }
    
    // STEP 21 & 22: Load subtasks and comments in edit mode
    LaunchedEffect(isEdit, existingTask?.id) {
        if (isEdit && existingTask?.id != null) {
            scope.launch {
                // Load subtasks
                subtaskRepository.fetchAndSync(existingTask.id)
                subtaskRepository.getSubtasks(existingTask.id).collect { updated ->
                    subtasks = updated
                }
            }
            // Load comments
            commentsViewModel.loadComments(existingTask.id)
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
        modifier = Modifier
            .padding(16.dp)
            .fillMaxHeight(0.95f),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        title = {
            Text(
                stringResource(if (isEdit) R.string.tasks_edit else R.string.tasks_new),
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    loadError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small)
                                .padding(12.dp),
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(R.string.tasks_field_title)) },
                        textStyle = MaterialTheme.typography.titleLarge,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(stringResource(R.string.tasks_field_description)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                }

                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text("Organization", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }

                item {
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
                }

                item {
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
                }

                item {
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
                }

                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text("Schedule", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }

                item {
                    Text(stringResource(R.string.tasks_field_due_date), style = MaterialTheme.typography.labelMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { showDate(dueDate ?: LocalDate.now()) { dueDate = it } },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(dueDate?.format(dateFmt) ?: stringResource(R.string.tasks_field_due_date), maxLines = 2)
                        }
                        if (dueDate != null && !repeatEnabled) {
                            IconButton(onClick = { dueDate = null }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.tasks_field_due_date_clear))
                            }
                        }
                    }
                }

                // STEP 20: Task assignment with user picker
                item {
                    if (selectedCalendar != null) {
                        ExposedDropdownMenuBox(
                            expanded = assigneeMenuOpen,
                            onExpandedChange = { assigneeMenuOpen = !assigneeMenuOpen },
                        ) {
                            val selectedMemberName = if (assignedToUserId != null) {
                                members.firstOrNull { it.user_id == assignedToUserId }?.display_name 
                                    ?: "(Unknown)"
                            } else {
                                stringResource(R.string.tasks_field_unassigned)
                            }
                            
                            OutlinedTextField(
                                value = selectedMemberName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.tasks_field_assignee)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = assigneeMenuOpen) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                expanded = assigneeMenuOpen,
                                onDismissRequest = { assigneeMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tasks_field_unassigned)) },
                                    onClick = {
                                        assignedToUserId = null
                                        assigneeMenuOpen = false
                                    },
                                )
                                members.forEach { member ->
                                    DropdownMenuItem(
                                        text = { 
                                            Text("${member.display_name} (${member.email})", 
                                                maxLines = 1, overflow = TextOverflow.Ellipsis) 
                                        },
                                        onClick = {
                                            assignedToUserId = member.user_id
                                            assigneeMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            stringResource(R.string.tasks_field_select_calendar_first),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                
                // STEP 23: Recurring tasks UI
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.tasks_field_repeat), style = MaterialTheme.typography.labelMedium)
                            Switch(
                                checked = repeatEnabled,
                                modifier = Modifier.semantics { contentDescription = "Repeat task" },
                                onCheckedChange = {
                                    repeatEnabled = it
                                    if (it && dueDate == null) dueDate = LocalDate.now()
                                    if (it && recurrenceValue == null) showRecurrenceDialog = true
                                }
                            )
                        }
                        if (repeatEnabled) {
                            OutlinedButton(
                                onClick = { showRecurrenceDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(recurrenceValue?.lineSequence()?.lastOrNull() ?: stringResource(R.string.tasks_field_configure_recurrence))
                            }
                        }
                    }
                }

                // STEP 21: Subtasks UI (edit mode only)
                if (isEdit && existingTask?.id != null) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val doneCnt = subtasks.count { it.isDone }
                                Text(
                                    text = "${stringResource(R.string.tasks_field_subtasks)} ($doneCnt/${subtasks.size})",
                                    style = MaterialTheme.typography.titleSmall
                                )

                                subtasks.forEach { subtask ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = subtask.isDone,
                                            modifier = Modifier.semantics { contentDescription = subtask.title },
                                            onCheckedChange = {
                                                scope.launch {
                                                    subtaskRepository.toggleDone(subtask)
                                                }
                                            }
                                        )
                                        Text(
                                            subtask.title,
                                            modifier = Modifier.weight(1f),
                                            style = if (subtask.isDone) MaterialTheme.typography.bodyMedium.copy(
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            ) else MaterialTheme.typography.bodyMedium
                                        )
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    subtaskRepository.deleteSubtask(subtask)
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete subtask: ${subtask.title}", modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = newSubtaskTitle,
                                        onValueChange = { newSubtaskTitle = it },
                                        label = { Text(stringResource(R.string.tasks_field_add_subtask)) },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                    )
                                    FilledIconButton(
                                        enabled = newSubtaskTitle.isNotBlank(),
                                        onClick = {
                                            if (newSubtaskTitle.isNotBlank() && existingTask.id != null) {
                                                scope.launch {
                                                    subtaskRepository.createSubtask(
                                                        existingTask.id,
                                                        newSubtaskTitle,
                                                        subtasks.size
                                                    )
                                                    newSubtaskTitle = ""
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.tasks_field_add_subtask))
                                    }
                                }
                            }
                        }
                    }
                }

                // STEP 22: Task comments UI (edit mode only)
                if (isEdit && existingTask?.id != null) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.tasks_field_comments),
                                    style = MaterialTheme.typography.titleSmall
                                )

                                if (commentsState.value.isLoading) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                commentsState.value.error?.let { error ->
                                    Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = { commentsViewModel.loadComments(existingTask.id) }) {
                                        Text("Retry")
                                    }
                                }

                                commentsState.value.comments.forEach { comment ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    comment.author_display_name ?: stringResource(R.string.tasks_field_unknown),
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                                Text(
                                                    formatRelativeTime(comment.created_at),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (comment.created_by == commentsState.value.currentUserId) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    IconButton(
                                                        onClick = {
                                                            editingCommentId = comment.id
                                                            editingCommentBody = comment.body
                                                        },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(Icons.Default.Edit, contentDescription = "Edit comment", modifier = Modifier.size(20.dp))
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            commentsViewModel.deleteComment(existingTask.id, comment.id)
                                                        },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Delete comment", modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                            }
                                        }

                                        if (editingCommentId == comment.id) {
                                            OutlinedTextField(
                                                value = editingCommentBody,
                                                onValueChange = { editingCommentBody = it },
                                                modifier = Modifier.fillMaxWidth(),
                                                minLines = 2,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(onClick = {
                                                    commentsViewModel.editComment(existingTask.id, comment.id, editingCommentBody)
                                                    editingCommentId = null
                                                    editingCommentBody = ""
                                                }, enabled = editingCommentBody.isNotBlank(), modifier = Modifier.weight(1f)) {
                                                    Text(stringResource(R.string.tasks_field_save))
                                                }
                                                TextButton(onClick = {
                                                    editingCommentId = null
                                                    editingCommentBody = ""
                                                }, modifier = Modifier.weight(1f)) {
                                                    Text(stringResource(R.string.tasks_field_cancel))
                                                }
                                            }
                                        } else {
                                            Text(comment.body, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = newCommentBody,
                                    onValueChange = { newCommentBody = it },
                                    label = { Text(stringResource(R.string.tasks_field_new_comment)) },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                )
                                Button(
                                    enabled = newCommentBody.isNotBlank() && !commentsState.value.isLoading,
                                    onClick = {
                                        commentsViewModel.postComment(existingTask.id, newCommentBody) {
                                            newCommentBody = ""
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.tasks_field_post))
                                }
                            }
                        }
                    }
                }

                item {
                    if (isEdit && onDelete != null) {
                        TextButton(
                            onClick = { confirmDelete = true },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) { Text(stringResource(R.string.tasks_delete_action)) }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedCalendar != null && title.isNotBlank() && (!repeatEnabled || (dueDate != null && recurrenceValue != null)),
                onClick = {
                    if (existingTask?.recurrenceRule != null && status != TaskStatus.DONE) {
                        showScopeDialog = true
                    } else save("this")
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
    
    // STEP 23: Recurrence picker dialog
    if (showRecurrenceDialog) {
        RecurrencePickerDialog(
            initialRule = RecurrenceRule.parseOrNull(recurrenceValue),
            startDate = dueDate ?: LocalDate.now(),
            onConfirm = { rule ->
                recurrenceValue = rule.toRRuleString()
                showRecurrenceDialog = false
            },
            onDismiss = { showRecurrenceDialog = false }
        )
    }
    if (showScopeDialog) {
        AlertDialog(
            onDismissRequest = { showScopeDialog = false },
            title = { Text("Edit recurring task") },
            text = {
                Column {
                    listOf(
                        "this" to "Just this task",
                        "this_and_future" to "This and future tasks",
                        "all" to "All tasks in the series",
                    ).forEach { (editScope, label) ->
                        TextButton(onClick = {
                            showScopeDialog = false
                            save(editScope)
                        }) { Text(label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showScopeDialog = false }) { Text(stringResource(R.string.tasks_cancel)) }
            },
        )
    }
}

/**
 * Minimal recurrence picker dialog for STEP 23.
 * Allows selection of frequency, interval, and termination (count/until).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurrencePickerDialog(
    initialRule: RecurrenceRule?,
    startDate: LocalDate,
    onConfirm: (RecurrenceRule) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var frequency by remember { 
        mutableStateOf(initialRule?.frequency ?: RecurrenceRule.Frequency.WEEKLY) 
    }
    var interval by remember { 
        mutableStateOf(initialRule?.interval ?: 1) 
    }
    var intervalStr by remember { mutableStateOf(interval.toString()) }
    var terminationType by remember { 
        mutableStateOf(if (initialRule?.count != null) "count" else if (initialRule?.until != null) "until" else "never")
    }
    var countStr by remember { mutableStateOf((initialRule?.count ?: 10).toString()) }
    var untilDate by remember { mutableStateOf(initialRule?.until?.let { formatInstantToDate(it) } ?: "") }
    var weekdays by remember { mutableStateOf(initialRule?.byDay?.toSet()?.takeIf { it.isNotEmpty() }
        ?: setOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek))) }
    val valid = (intervalStr.toIntOrNull() ?: 0) > 0 &&
        (terminationType != "count" || (countStr.toIntOrNull() ?: 0) > 0) &&
        (terminationType != "until" || runCatching { LocalDate.parse(untilDate) >= startDate }.getOrDefault(false)) &&
        (frequency != RecurrenceRule.Frequency.WEEKLY || weekdays.isNotEmpty())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure Recurrence") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                // Frequency selector
                var freqMenuOpen by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = freqMenuOpen,
                    onExpandedChange = { freqMenuOpen = !freqMenuOpen },
                ) {
                    OutlinedTextField(
                        value = frequency.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Frequency") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = freqMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = freqMenuOpen,
                        onDismissRequest = { freqMenuOpen = false },
                    ) {
                        RecurrenceRule.Frequency.entries.forEach { freq ->
                            DropdownMenuItem(
                                text = { Text(freq.name) },
                                onClick = {
                                    frequency = freq
                                    freqMenuOpen = false
                                },
                            )
                        }
                    }
                }

                if (frequency == RecurrenceRule.Frequency.WEEKLY) {
                    RecurrenceRule.Weekday.entries.forEach { weekday ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = weekday in weekdays,
                                onCheckedChange = { checked ->
                                    weekdays = if (checked) weekdays + weekday else weekdays - weekday
                                },
                            )
                            Text(weekday.javaDay.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()))
                        }
                    }
                }

                // Interval
                OutlinedTextField(
                    value = intervalStr,
                    onValueChange = { intervalStr = it; interval = it.toIntOrNull() ?: 1 },
                    label = { Text("Interval") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                // Termination type
                var termMenuOpen by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = termMenuOpen,
                    onExpandedChange = { termMenuOpen = !termMenuOpen },
                ) {
                    OutlinedTextField(
                        value = when (terminationType) { "count" -> "After X occurrences"; "until" -> "Until date"; else -> "Never" },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Ends") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = termMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = termMenuOpen,
                        onDismissRequest = { termMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("After X occurrences") },
                            onClick = {
                                terminationType = "count"
                                termMenuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Until date") },
                            onClick = {
                                terminationType = "until"
                                termMenuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Never") },
                            onClick = {
                                terminationType = "never"
                                termMenuOpen = false
                            },
                        )
                    }
                }

                // Termination value
                when (terminationType) {
                    "count" -> OutlinedTextField(
                        value = countStr,
                        onValueChange = { countStr = it },
                        label = { Text("Number of occurrences") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    "until" -> OutlinedTextField(
                        value = untilDate,
                        onValueChange = { untilDate = it },
                        label = { Text("Until date (YYYY-MM-DD)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val nthWeekday = frequency == RecurrenceRule.Frequency.MONTHLY || frequency == RecurrenceRule.Frequency.YEARLY
                val rule = RecurrenceRule(
                    frequency = frequency,
                    interval = interval,
                    byDay = if (frequency == RecurrenceRule.Frequency.WEEKLY) RecurrenceRule.Weekday.entries.filter { it in weekdays }
                        else if (nthWeekday) listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)) else emptyList(),
                    bySetPos = if (nthWeekday) ((startDate.dayOfMonth - 1) / 7 + 1).let { if (it == 5) -1 else it } else null,
                    byMonth = if (frequency == RecurrenceRule.Frequency.YEARLY) startDate.monthValue else null,
                    count = if (terminationType == "count") countStr.toIntOrNull() else null,
                    until = if (terminationType == "until") parseDate(untilDate) else null,
                )
                onConfirm(rule)
            }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun formatRelativeTime(isoString: String): String {
    return try {
        val parsed = java.time.Instant.parse(isoString)
        val now = java.time.Instant.now()
        val duration = java.time.Duration.between(parsed, now)
        
        when {
            duration.seconds < 60 -> "just now"
            duration.seconds < 3600 -> "${duration.seconds / 60}m ago"
            duration.seconds < 86400 -> "${duration.seconds / 3600}h ago"
            duration.seconds < 604800 -> "${duration.toDays()}d ago"
            else -> parsed.toString()
        }
    } catch (e: Exception) {
        isoString
    }
}

private fun formatInstantToDate(instant: Instant): String {
    return try {
        val zdt = instant.atZone(java.time.ZoneOffset.UTC)
        zdt.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
    } catch (e: Exception) {
        ""
    }
}

private fun parseDate(dateStr: String): Instant? {
    return try {
        val ld = java.time.LocalDate.parse(dateStr)
        ld.atTime(23, 59, 59).toInstant(java.time.ZoneOffset.UTC)
    } catch (e: Exception) {
        null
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

/**
 * Convert RecurrenceRule to RFC 5545 RRULE string format.
 */
fun RecurrenceRule.toRRuleString(): String {
    val parts = mutableListOf("FREQ=${frequency.name}")
    if (interval > 1) parts.add("INTERVAL=$interval")
    if (byDay.isNotEmpty()) parts.add("BYDAY=${byDay.joinToString(",") { it.token }}")
    if (byMonthDay != null) parts.add("BYMONTHDAY=$byMonthDay")
    if (bySetPos != null) parts.add("BYSETPOS=$bySetPos")
    if (byMonth != null) parts.add("BYMONTH=$byMonth")
    if (count != null) parts.add("COUNT=$count")
    if (until != null) {
        val untilStr = until.atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))
        parts.add("UNTIL=$untilStr")
    }
    return "RRULE:" + parts.joinToString(";")
}
