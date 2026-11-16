package com.timeleaf.ui.tasks

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.timeleaf.R
import com.timeleaf.ui.calendar.CreationDraftState
import com.timeleaf.ui.calendar.CreationEntryType
import com.timeleaf.ui.calendar.CreationTypeSelector
import com.timeleaf.ui.calendar.EditorDialogHost
import com.timeleaf.ui.calendar.EventComposerRow
import com.timeleaf.ui.calendar.eventComposerFieldColors
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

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
        assigneeIds: List<String>,
        assigneeGroupId: String?,
        calendarId: String,
        recurrenceRule: String?,
        editScope: String,
    ) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    existingTask: Task? = null,
    visible: Boolean = true,
    embeddedInDialog: Boolean = false,
    sharedDraft: CreationDraftState? = null,
    onSwitchToEvent: ((LocalDate?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val isEdit = existingTask != null
    val noCalendarsWarning = stringResource(R.string.tasks_no_calendars_warning)
    
    val commentsViewModel: TaskCommentsViewModel? = if (isEdit) hiltViewModel() else null
    val subtaskRepository = context.uiDeps().subtaskRepository()

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var optionsAreCached by remember { mutableStateOf(false) }
    
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var currentUserId by remember { mutableStateOf<String?>(null) }

    var title by remember { mutableStateOf(existingTask?.title ?: sharedDraft?.title.orEmpty()) }
    var description by remember { mutableStateOf(existingTask?.description ?: sharedDraft?.description.orEmpty()) }
    var descriptionVisible by remember { mutableStateOf(description.isNotEmpty()) }
    var priority by remember { mutableStateOf(existingTask?.priority ?: TaskPriority.MEDIUM) }
    var status by remember { mutableStateOf(existingTask?.status ?: TaskStatus.OPEN) }
    var dueDate by remember { mutableStateOf(existingTask?.dueDate ?: sharedDraft?.taskDueDate) }
    var selectedAssigneeIds by remember {
        mutableStateOf(existingTask?.assigneeIds ?: listOfNotNull(existingTask?.assignedTo))
    }
    var assignmentNotice by remember { mutableStateOf<String?>(null) }
    var inviteesLoading by remember { mutableStateOf(true) }
    var inviteesLoaded by remember { mutableStateOf(false) }
    var inviteesError by remember { mutableStateOf<String?>(null) }
    var assignmentInitialized by remember { mutableStateOf(false) }
    var assignmentTouched by remember { mutableStateOf(existingTask != null) }
    var priorityMenuOpen by remember { mutableStateOf(false) }
    var statusMenuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    
    // STEP 21: Subtasks state
    var subtasks by remember { mutableStateOf<List<SubtaskEntity>>(emptyList()) }
    var newSubtaskTitle by remember { mutableStateOf("") }
    
    // STEP 22: Comments state
    val commentsState = commentsViewModel?.state?.collectAsState()
    var newCommentBody by remember { mutableStateOf("") }
    var editingCommentId by remember { mutableStateOf<String?>(null) }
    var editingCommentBody by remember { mutableStateOf("") }
    
    // STEP 23: Recurring tasks state
    var repeatEnabled by remember { mutableStateOf(existingTask?.recurrenceRule != null) }
    var recurrenceValue by remember { mutableStateOf(existingTask?.recurrenceRule) }
    var showScopeDialog by remember { mutableStateOf(false) }
    var deleteScopePrompt by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val recurring = existingTask?.let { it.recurrenceRule != null || it.parentTaskId != null } == true

    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val isDirty = if (existingTask != null) {
        title != existingTask.title || description != existingTask.description.orEmpty() ||
            priority != existingTask.priority || status != existingTask.status || dueDate != existingTask.dueDate ||
            selectedAssigneeIds != (existingTask.assigneeIds.ifEmpty { listOfNotNull(existingTask.assignedTo) }) ||
            selectedCalendar?.id != existingTask.calendarId ||
            (if (repeatEnabled) recurrenceValue else null) != existingTask.recurrenceRule
    } else {
        title.isNotBlank() || description.isNotBlank() || dueDate != null ||
                assignmentTouched || (repeatEnabled && recurrenceValue != null)
    }
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        if (visible) unsavedChangesGuard.register(isDirty, saving, onDismiss)
    }
    DisposableEffect(unsavedChangesGuard, existingTask?.id, visible) {
        onDispose { if (visible) unsavedChangesGuard.unregister() }
    }

    LaunchedEffect(visible, sharedDraft?.title, sharedDraft?.description) {
        if (visible && !isEdit && sharedDraft != null) {
            title = sharedDraft.title
            description = sharedDraft.description
            if (description.isNotEmpty()) descriptionVisible = true
        }
    }
    LaunchedEffect(visible) {
        if (visible && !isEdit && sharedDraft != null && !sharedDraft.taskFormInitialized) {
            dueDate = if (sharedDraft.taskDatePrepared) sharedDraft.taskDueDate else sharedDraft.eventDate
            sharedDraft.taskDatePrepared = true
            sharedDraft.taskFormInitialized = true
        }
    }
    LaunchedEffect(dueDate, visible) {
        if (visible && !isEdit && sharedDraft != null) sharedDraft.taskDueDate = dueDate
    }

    fun save(editScope: String) {
        if (status == TaskStatus.DONE && existingTask?.canComplete == false && existingTask.status != TaskStatus.DONE) return
        val requiredCalendarId = selectedCalendar?.id ?: return
        saving = true
        onSave(
            title.trim(), description.ifBlank { null }, priority, status, dueDate,
            selectedAssigneeIds, if (inviteesLoaded) null else existingTask?.assigneeGroupId, requiredCalendarId,
            if (repeatEnabled) recurrenceValue else null, editScope,
        )
    }

    LaunchedEffect(Unit) {
        scope.launch {
            try {
                val (result, defaults) = coroutineScope {
                    val defaultsLoad = async { com.timeleaf.ui.shared.loadDefaultCalendarIds(context) }
                    withContext(Dispatchers.IO) { context.uiDeps().calendarOptionsRepository().calendars() } to
                        defaultsLoad.await()
                }
                val list = result.values
                optionsAreCached = result.isCached
                currentUserId = SessionStore.userId(context)
                calendars = list
                selectedCalendar = if (existingTask?.calendarId != null) {
                    list.firstOrNull { it.id == existingTask.calendarId }
                        ?: list.firstOrNull { it.id == defaults.taskCalendarId }
                        ?: list.firstOrNull { it.personalUserId == currentUserId }
                        ?: list.firstOrNull { it.isDefault }
                        ?: list.firstOrNull()
                } else {
                    list.firstOrNull { it.id == defaults.taskCalendarId }
                        ?: list.firstOrNull { it.personalUserId == currentUserId }
                        ?: list.firstOrNull { it.isDefault }
                        ?: list.firstOrNull()
                }
                if (list.isEmpty()) {
                    loadError = noCalendarsWarning
                }
            } catch (e: Exception) {
                loadError = context.userFacingErrorMessage(e)
            }
        }
    }
    LaunchedEffect(visible, calendars, sharedDraft?.calendarId) {
        if (visible && !isEdit && sharedDraft != null && calendars.isNotEmpty()) {
            val sharedCalendar = sharedDraft.calendarId?.let { id -> calendars.firstOrNull { it.id == id } }
            if (sharedDraft.calendarId != null && sharedCalendar == null) sharedDraft.calendarFallback = true
            val selected = sharedCalendar ?: selectedCalendar ?: calendars.firstOrNull { it.isDefault } ?: calendars.firstOrNull()
            selectedCalendar = selected
            sharedDraft.calendarId = selected?.id
        }
    }
    
    // Task assignments share the calendar-scoped person roster used by events.
    LaunchedEffect(selectedCalendar?.id, currentUserId) {
        inviteesLoaded = false
        inviteesLoading = true
        inviteesError = null
        people = emptyList()
        selectedCalendar?.id?.let { calendarId ->
                runCatching {
                    val result = withContext(Dispatchers.IO) {
                        context.uiDeps().calendarOptionsRepository().invitees(calendarId)
                    }
                    val invitees = result.values
                    optionsAreCached = optionsAreCached || result.isCached
                    people = invitees
                    val eligibleIds = invitees.mapTo(mutableSetOf()) { it.id }
                    if (!assignmentTouched) {
                        selectedAssigneeIds = com.timeleaf.ui.shared.defaultCalendarParticipantIds(
                            selectedCalendar?.defaultTaskAssignment, selectedCalendar?.groupId != null, currentUserId, invitees,
                        )
                    } else {
                        if (!assignmentInitialized && existingTask?.assigneeGroupId != null && existingTask.assigneeGroupId == selectedCalendar?.groupId) selectedAssigneeIds = invitees.map { it.id }
                        if (selectedAssigneeIds.any { it !in eligibleIds }) assignmentNotice = "People outside the selected calendar were removed."
                        selectedAssigneeIds = selectedAssigneeIds.filter(eligibleIds::contains)
                    }
                    assignmentInitialized = true
                    inviteesLoaded = true
                }.onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    inviteesError = context.userFacingErrorMessage(failure)
                    people = emptyList()
                }
        } ?: run {
            people = emptyList()
        }
        inviteesLoading = false
    }
    
    // STEP 21 & 22: Load subtasks and comments in edit mode
    LaunchedEffect(isEdit, existingTask?.id) {
        if (isEdit) {
            scope.launch {
                // Load subtasks
                subtaskRepository.fetchAndSync(existingTask.id)
                subtaskRepository.getSubtasks(existingTask.id).collect { updated ->
                    subtasks = updated
                }
            }
            // Load comments
            commentsViewModel?.loadComments(existingTask.id)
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

    EditorDialogHost(visible, embeddedInDialog, requestDismiss) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (isEdit) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.tasks_edit),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = requestDismiss) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.tasks_cancel))
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = requestDismiss, enabled = !saving) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.event_editor_close))
                        }
                        Text(
                            stringResource(R.string.tasks_new),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        TextButton(
                            onClick = { save("this") },
                            enabled = selectedCalendar != null && title.isNotBlank() && inviteesLoaded && !inviteesLoading &&
                                (!repeatEnabled || (dueDate != null && recurrenceValue != null)) && !saving,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(if (saving) R.string.tasks_saving else R.string.event_save))
                        }
                    }
                }
                if (isEdit) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                if (!isEdit && onSwitchToEvent != null) {
                    CreationTypeSelector(CreationEntryType.TASK) {
                        if (it == CreationEntryType.EVENT) onSwitchToEvent(dueDate)
                    }
                }
                if (!isEdit) HorizontalDivider()
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = if (isEdit) PaddingValues(horizontal = 24.dp, vertical = 20.dp)
                    else PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (isEdit) 12.dp else 8.dp),
            ) {
                if (isEdit || loadError != null || optionsAreCached || sharedDraft?.calendarFallback == true) item {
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
                    if (optionsAreCached) {
                        Text(
                            stringResource(R.string.widget_sync_cached),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    if (sharedDraft?.calendarFallback == true) {
                        Text(
                            stringResource(R.string.creation_calendar_changed),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item {
                    val onTitleChange: (String) -> Unit = {
                        title = it
                        sharedDraft?.title = it
                    }
                    if (isEdit) OutlinedTextField(
                        value = title, onValueChange = onTitleChange,
                        label = { Text(stringResource(R.string.tasks_field_title)) },
                        textStyle = MaterialTheme.typography.titleLarge, maxLines = 3, modifier = Modifier.fillMaxWidth(),
                    ) else TextField(
                        value = title, onValueChange = onTitleChange,
                        label = { Text(stringResource(R.string.event_title)) },
                        placeholder = { Text(stringResource(R.string.event_title_placeholder), style = MaterialTheme.typography.headlineLarge) },
                        textStyle = MaterialTheme.typography.headlineLarge,
                        colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (isEdit) item {
                    OutlinedTextField(
                        value = description,
                        onValueChange = {
                            description = it
                            sharedDraft?.description = it
                        },
                        label = { Text(stringResource(R.string.tasks_field_description)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                }

                if (isEdit) item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(stringResource(R.string.tasks_section_organization), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }

                item {
                    val calendarField: @Composable () -> Unit = {
                        ExposedDropdownMenuBox(
                            expanded = calendarMenuOpen,
                            onExpandedChange = { calendarMenuOpen = !calendarMenuOpen && (isEdit || calendars.isNotEmpty()) },
                        ) {
                            TaskEditorSelectionField(
                                isEdit = isEdit,
                                value = selectedCalendar?.name ?: if (isEdit) stringResource(R.string.tasks_field_select_calendar_first) else "—",
                                label = stringResource(if (isEdit) R.string.tasks_field_calendar else R.string.event_calendar),
                                expanded = calendarMenuOpen,
                                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                expanded = calendarMenuOpen,
                                onDismissRequest = { calendarMenuOpen = false },
                            ) {
                                calendars.forEach { cal ->
                                    DropdownMenuItem(
                                        text = { Text(cal.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        onClick = {
                                            selectedCalendar = cal
                                            sharedDraft?.calendarId = cal.id
                                            sharedDraft?.calendarFallback = false
                                            calendarMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (isEdit) calendarField() else EventComposerRow(Icons.Default.CalendarToday) { calendarField() }
                }

                if (!isEdit) item {
                    HorizontalDivider()
                }
                if (!isEdit && !descriptionVisible) item {
                    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                    Text(stringResource(R.string.event_editor_add_details), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    AssistChip(onClick = { descriptionVisible = true },
                        label = { Text(stringResource(R.string.event_description)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                if (!isEdit && descriptionVisible) item {
                    EventComposerRow(Icons.AutoMirrored.Filled.Notes) {
                        TextField(value = description, onValueChange = {
                            description = it
                            sharedDraft?.description = it
                        }, label = { Text(stringResource(R.string.event_description)) },
                            minLines = 2, colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    ExposedDropdownMenuBox(
                        expanded = priorityMenuOpen,
                        onExpandedChange = { priorityMenuOpen = !priorityMenuOpen },
                    ) {
                        TaskEditorSelectionField(
                            isEdit = isEdit,
                            value = priority.label(context),
                            label = stringResource(R.string.tasks_field_priority),
                            expanded = priorityMenuOpen,
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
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
                        TaskEditorSelectionField(
                            isEdit = isEdit,
                            value = status.label(context),
                            label = stringResource(R.string.tasks_field_status),
                            expanded = statusMenuOpen,
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = statusMenuOpen,
                            onDismissRequest = { statusMenuOpen = false },
                        ) {
                            TaskStatus.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.label(context)) },
                                    enabled = s != TaskStatus.DONE || existingTask?.canComplete != false || existingTask.status == TaskStatus.DONE,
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
                    Text(stringResource(R.string.tasks_section_schedule), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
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

                // A task assignment is a person profile, with or without a login.
                item {
                    if (selectedCalendar != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.tasks_field_assignee), style = MaterialTheme.typography.labelMedium)
                            TextButton(enabled = inviteesLoaded && !inviteesLoading, onClick = {
                                assignmentTouched = true
                                selectedAssigneeIds = people.map { it.id }
                            }) {
                                Text(stringResource(if (selectedCalendar?.groupId != null) R.string.tasks_add_all_group_members else R.string.tasks_add_all_calendar_members))
                            }
                            assignmentNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            inviteesError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            if (inviteesLoading) Text(stringResource(R.string.tasks_loading_people), style = MaterialTheme.typography.bodySmall)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                if (people.isEmpty()) Text(
                                    stringResource(R.string.tasks_assignee_no_people),
                                    modifier = Modifier.padding(12.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                people.forEach { person ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = person.id in selectedAssigneeIds,
                                            enabled = inviteesLoaded && !inviteesLoading,
                                            onCheckedChange = { checked ->
                                                assignmentTouched = true
                                                selectedAssigneeIds = if (checked) {
                                                    (selectedAssigneeIds + person.id).distinct()
                                                } else {
                                                    selectedAssigneeIds.filterNot { it == person.id }
                                                }
                                            },
                                        )
                                        Text(person.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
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
                                modifier = Modifier.semantics { contentDescription = resources.getString(R.string.tasks_repeat_description) },
                                onCheckedChange = {
                                    repeatEnabled = it
                                    if (it && dueDate == null) dueDate = LocalDate.now()
                                }
                            )
                        }
                        if (repeatEnabled) {
                            TaskRecurrenceFields(
                                startDate = dueDate ?: LocalDate.now(),
                                initialRule = recurrenceValue,
                                onRuleChange = { recurrenceValue = it },
                            )
                        }
                    }
                }

                // STEP 21: Subtasks UI (edit mode only)
                if (isEdit) {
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
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.task_editor_delete_subtask, subtask.title), modifier = Modifier.size(20.dp))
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
                                            if (newSubtaskTitle.isNotBlank()) {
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
                if (isEdit) {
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

                                if (commentsState?.value?.isLoading == true) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                commentsState?.value?.error?.let { error ->
                                    Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = { commentsViewModel.loadComments(existingTask.id) }) {
                                        Text(stringResource(R.string.tasks_retry))
                                    }
                                }

                                commentsState?.value?.comments.orEmpty().forEach { comment ->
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
                                                    comment.authorDisplayName ?: stringResource(R.string.tasks_field_unknown),
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                                Text(
                                                    formatRelativeTime(comment.createdAt),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (comment.createdBy == commentsState?.value?.currentUserId) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    IconButton(
                                                        onClick = {
                                                            editingCommentId = comment.id
                                                            editingCommentBody = comment.body
                                                        },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.tasks_edit_comment), modifier = Modifier.size(20.dp))
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            commentsViewModel.deleteComment(existingTask.id, comment.id)
                                                        },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.tasks_delete_comment), modifier = Modifier.size(20.dp))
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
                                                    commentsViewModel?.editComment(existingTask.id, comment.id, editingCommentBody)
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
                                    enabled = newCommentBody.isNotBlank() && commentsState?.value?.isLoading != true,
                                    onClick = {
                                        commentsViewModel?.postComment(existingTask.id, newCommentBody) {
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

            }
                if (isEdit) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onDelete != null) {
                            TextButton(
                                onClick = { if (recurring) { deleteScopePrompt = true; showScopeDialog = true } else confirmDelete = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) { Text(stringResource(R.string.tasks_delete_action)) }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = requestDismiss) { Text(stringResource(R.string.tasks_cancel)) }
                        Button(
                            enabled = selectedCalendar != null && title.isNotBlank() && !inviteesLoading &&
                                (!repeatEnabled || (dueDate != null && recurrenceValue != null)),
                            onClick = {
                                if (recurring && status != TaskStatus.DONE) {
                                    deleteScopePrompt = false
                                    showScopeDialog = true
                                } else save("this")
                            },
                        ) { Text(stringResource(R.string.tasks_save)) }
                    }
                }
            }
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.tasks_delete_confirm_title)) },
            text = { Text(stringResource(R.string.tasks_delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete("all")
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
    
    if (showScopeDialog) {
        AlertDialog(
            onDismissRequest = { showScopeDialog = false },
            title = { Text(stringResource(if (deleteScopePrompt) R.string.tasks_delete_recurring_title else R.string.tasks_edit_recurring_title)) },
            text = {
                Column {
                    listOf(
                        "this" to stringResource(R.string.tasks_scope_this),
                        "this_and_future" to stringResource(R.string.tasks_scope_this_and_future),
                        "all" to stringResource(R.string.tasks_scope_all),
                    ).forEach { (editScope, label) ->
                        TextButton(onClick = {
                            showScopeDialog = false
                            if (deleteScopePrompt) onDelete?.invoke(editScope) else save(editScope)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskEditorSelectionField(
    isEdit: Boolean,
    value: String,
    label: String,
    expanded: Boolean,
    modifier: Modifier,
) {
    if (isEdit) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = modifier,
        )
    } else {
        TextField(
            value = value, onValueChange = {}, readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = eventComposerFieldColors(), modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskRecurrenceFields(
    startDate: LocalDate,
    initialRule: String?,
    onRuleChange: (String?) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
    // Parent callbacks feed the edited rule back in; only initialize once per editor.
    val originalRule = remember { initialRule }
    val parsedRule = remember { RecurrenceRule.parseOrNull(originalRule) }
    val isUnsupportedRule = originalRule != null && parsedRule == null
    var frequency by remember {
        mutableStateOf(TaskRecurrenceFrequency.from(parsedRule?.frequency))
    }
    var intervalText by remember { mutableStateOf((parsedRule?.interval ?: 1).toString()) }
    var endKind by remember {
        mutableStateOf(
            when {
                parsedRule?.count != null -> TaskRecurrenceEnd.AFTER
                parsedRule?.until != null -> TaskRecurrenceEnd.ON
                else -> TaskRecurrenceEnd.NEVER
            },
        )
    }
    var countText by remember { mutableStateOf((parsedRule?.count ?: 10).toString()) }
    var untilDate by remember {
        mutableStateOf(parsedRule?.until?.atZone(ZoneId.systemDefault())?.toLocalDate())
    }
    val weekdays = remember {
        mutableStateListOf<RecurrenceRule.Weekday>().apply {
            addAll(
                parsedRule?.byDay?.ifEmpty {
                    listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek))
                } ?: listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)),
            )
        }
    }
    var frequencyMenuOpen by remember { mutableStateOf(false) }
    var hasEditedRecurrence by remember { mutableStateOf(false) }

    val interval = intervalText.toIntOrNull()?.takeIf { it in 1..999 }
    val count = countText.toIntOrNull()?.takeIf { it in 1..9999 }
    val recurrenceRule by remember(startDate) {
        derivedStateOf {
            val currentInterval = intervalText.toIntOrNull()?.takeIf { it in 1..999 }
            val currentCount = countText.toIntOrNull()?.takeIf { it in 1..9999 }
            val currentUntilDate = untilDate
            val currentEndKind = endKind
            if (currentInterval == null ||
                (currentEndKind == TaskRecurrenceEnd.AFTER && currentCount == null) ||
                (currentEndKind == TaskRecurrenceEnd.ON &&
                    (currentUntilDate == null || currentUntilDate < startDate))
            ) {
                null
            } else {
                buildTaskRecurrenceRule(
                    frequency = frequency,
                    interval = currentInterval,
                    weekdays = weekdays.toList(),
                    startDate = startDate,
                    endKind = currentEndKind,
                    untilDate = currentUntilDate,
                    count = currentCount ?: 10,
                )
            }
        }
    }
    val summary = recurrenceRule?.let {
        summarizeTaskRecurrence(
            resources = resources,
            frequency = frequency,
            interval = interval ?: 1,
            weekdays = weekdays.toList(),
            startDate = startDate,
            endKind = endKind,
            untilDate = untilDate,
            count = count ?: 10,
        )
    }
    LaunchedEffect(recurrenceRule) {
        if (!isUnsupportedRule && (originalRule == null || hasEditedRecurrence)) {
            onRuleChange(recurrenceRule)
        }
    }

    if (isUnsupportedRule) {
        Text(
            stringResource(R.string.tasks_recurrence_unsupported),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        ExposedDropdownMenuBox(
            expanded = frequencyMenuOpen,
            onExpandedChange = { frequencyMenuOpen = !frequencyMenuOpen },
        ) {
            OutlinedTextField(
                value = stringResource(frequency.labelRes),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.tasks_field_repeat)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = frequencyMenuOpen) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = frequencyMenuOpen,
                onDismissRequest = { frequencyMenuOpen = false },
            ) {
                TaskRecurrenceFrequency.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(option.labelRes)) },
                        onClick = {
                            frequency = option
                            hasEditedRecurrence = true
                            frequencyMenuOpen = false
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = intervalText,
            onValueChange = { input ->
                if (input.length <= 3 && input.all(Char::isDigit)) {
                    intervalText = input
                    hasEditedRecurrence = true
                }
            },
            label = { Text(stringResource(R.string.tasks_recurrence_interval_label, stringResource(frequency.unitRes))) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            isError = interval == null,
            modifier = Modifier.fillMaxWidth(),
        )

        if (frequency == TaskRecurrenceFrequency.WEEKLY) {
            Text(stringResource(R.string.event_editor_repeat_on), style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RecurrenceRule.Weekday.entries.forEach { day ->
                    FilterChip(
                        selected = day in weekdays,
                        onClick = {
                            if (day in weekdays) {
                                if (weekdays.size > 1) {
                                    weekdays.remove(day)
                                    hasEditedRecurrence = true
                                }
                            } else {
                                weekdays.add(day)
                                weekdays.sortBy { it.ordinal }
                                hasEditedRecurrence = true
                            }
                        },
                        label = {
                            Text(day.javaDay.getDisplayName(TextStyle.SHORT, locale))
                        },
                    )
                }
            }
        }

        if (frequency == TaskRecurrenceFrequency.MONTHLY || frequency == TaskRecurrenceFrequency.YEARLY) {
            Text(
                text = summarizeTaskRecurrence(
                    resources = resources,
                    frequency = frequency,
                    interval = interval ?: 1,
                    weekdays = weekdays.toList(),
                    startDate = startDate,
                    endKind = TaskRecurrenceEnd.NEVER,
                    untilDate = null,
                    count = 0,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Text(stringResource(R.string.event_editor_ends), style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TaskRecurrenceEnd.entries.forEach { option ->
                FilterChip(
                    selected = endKind == option,
                    onClick = {
                        endKind = option
                        hasEditedRecurrence = true
                    },
                    label = { Text(stringResource(option.labelRes)) },
                )
            }
        }

        when (endKind) {
            TaskRecurrenceEnd.NEVER -> Unit
            TaskRecurrenceEnd.ON -> {
                OutlinedButton(
                    onClick = {
                        val initialDate = untilDate ?: startDate
                        DatePickerDialog(
                            context,
                            { _, year, month, day ->
                                untilDate = LocalDate.of(year, month + 1, day)
                                hasEditedRecurrence = true
                            },
                            initialDate.year,
                            initialDate.monthValue - 1,
                            initialDate.dayOfMonth,
                        ).apply {
                            datePicker.minDate = startDate.atStartOfDay(ZoneId.systemDefault())
                                .toInstant().toEpochMilli()
                        }.show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        untilDate?.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy"))
                            ?: stringResource(R.string.tasks_recurrence_select_end_date),
                    )
                }
            }
            TaskRecurrenceEnd.AFTER -> {
                OutlinedTextField(
                    value = countText,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all(Char::isDigit)) {
                            countText = input
                            hasEditedRecurrence = true
                        }
                    },
                    label = { Text(stringResource(R.string.event_editor_occurrences)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = count == null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        summary?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private enum class TaskRecurrenceFrequency(val labelRes: Int, val unitRes: Int) {
    DAILY(R.string.event_recurrence_daily, R.string.tasks_recurrence_days),
    WEEKLY(R.string.event_recurrence_weekly, R.string.tasks_recurrence_weeks),
    MONTHLY(R.string.event_recurrence_monthly, R.string.tasks_recurrence_months),
    YEARLY(R.string.event_recurrence_yearly, R.string.tasks_recurrence_years);

    companion object {
        fun from(frequency: RecurrenceRule.Frequency?): TaskRecurrenceFrequency = when (frequency) {
            RecurrenceRule.Frequency.DAILY -> DAILY
            RecurrenceRule.Frequency.WEEKLY -> WEEKLY
            RecurrenceRule.Frequency.MONTHLY -> MONTHLY
            RecurrenceRule.Frequency.YEARLY -> YEARLY
            null -> WEEKLY
        }
    }
}

private enum class TaskRecurrenceEnd(val labelRes: Int) {
    NEVER(R.string.event_editor_ends_never),
    ON(R.string.event_editor_ends_on),
    AFTER(R.string.event_editor_ends_after),
}

private fun buildTaskRecurrenceRule(
    frequency: TaskRecurrenceFrequency,
    interval: Int,
    weekdays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
    endKind: TaskRecurrenceEnd,
    untilDate: LocalDate?,
    count: Int,
): String {
    val weekday = RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)
    val usesNthWeekday = frequency == TaskRecurrenceFrequency.MONTHLY ||
        frequency == TaskRecurrenceFrequency.YEARLY
    val nth = ((startDate.dayOfMonth + 6) / 7).coerceAtMost(5)
    val until = if (endKind == TaskRecurrenceEnd.ON) {
        untilDate?.plusDays(1)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.minusSeconds(1)
    } else {
        null
    }
    return RecurrenceRule(
        frequency = RecurrenceRule.Frequency.valueOf(frequency.name),
        interval = interval,
        byDay = when (frequency) {
            TaskRecurrenceFrequency.WEEKLY -> weekdays.ifEmpty { listOf(weekday) }
            TaskRecurrenceFrequency.MONTHLY, TaskRecurrenceFrequency.YEARLY -> listOf(weekday)
            else -> emptyList()
        },
        bySetPos = if (usesNthWeekday) if (nth == 5) -1 else nth else null,
        byMonth = if (frequency == TaskRecurrenceFrequency.YEARLY) startDate.monthValue else null,
        count = if (endKind == TaskRecurrenceEnd.AFTER) count else null,
        until = until,
    ).toRRuleString()
}

private fun summarizeTaskRecurrence(
    resources: android.content.res.Resources,
    frequency: TaskRecurrenceFrequency,
    interval: Int,
    weekdays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
    endKind: TaskRecurrenceEnd,
    untilDate: LocalDate?,
    count: Int,
): String {
    val core = when (frequency) {
        TaskRecurrenceFrequency.DAILY -> if (interval == 1) resources.getString(R.string.event_recurrence_daily)
            else resources.getQuantityString(R.plurals.event_recurrence_days, interval, interval)
        TaskRecurrenceFrequency.WEEKLY -> {
            val days = weekdays.ifEmpty {
                listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek))
            }.sortedBy { it.ordinal }.joinToString(", ") {
                it.javaDay.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            }
            if (interval == 1) resources.getString(R.string.tasks_recurrence_weekly_on, days)
            else resources.getQuantityString(
                R.plurals.tasks_recurrence_every_weeks_on,
                interval,
                interval,
                days,
            )
        }
        TaskRecurrenceFrequency.MONTHLY, TaskRecurrenceFrequency.YEARLY -> {
            val ordinal = resources.getString(when ((startDate.dayOfMonth + 6) / 7) {
                1 -> R.string.tasks_recurrence_first
                2 -> R.string.tasks_recurrence_second
                3 -> R.string.tasks_recurrence_third
                4 -> R.string.tasks_recurrence_fourth
                else -> R.string.tasks_recurrence_last
            })
            val weekday = startDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            if (frequency == TaskRecurrenceFrequency.MONTHLY) {
                if (interval == 1) resources.getString(R.string.tasks_recurrence_monthly_on, ordinal, weekday)
                else resources.getQuantityString(
                    R.plurals.tasks_recurrence_every_months_on,
                    interval,
                    interval,
                    ordinal,
                    weekday,
                )
            } else {
                val month = startDate.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                if (interval == 1) resources.getString(R.string.tasks_recurrence_yearly_on, ordinal, weekday, month)
                else resources.getQuantityString(
                    R.plurals.tasks_recurrence_every_years_on,
                    interval,
                    interval,
                    ordinal,
                    weekday,
                    month,
                )
            }
        }
    }
    val suffix = when (endKind) {
        TaskRecurrenceEnd.NEVER -> ""
        TaskRecurrenceEnd.ON -> untilDate?.let {
            ", " + resources.getString(R.string.tasks_recurrence_until, it.format(DateTimeFormatter.ofPattern("d. MMM yyyy", Locale.getDefault())))
        } ?: ""
        TaskRecurrenceEnd.AFTER -> ", " + resources.getQuantityString(R.plurals.tasks_recurrence_times, count, count)
    }
    return core + suffix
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
