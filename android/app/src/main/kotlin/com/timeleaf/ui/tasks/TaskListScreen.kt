package com.timeleaf.ui.tasks

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.calendar.CreationEntryType
import com.timeleaf.ui.calendar.EventTaskCreationDialog
import com.timeleaf.ui.calendar.TaskCreationCallback
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.ui.conflict.ConflictDialog
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun TaskBoardScreen(
    viewModel: TaskListViewModel = hiltViewModel(),
    openTaskId: String? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingConflict by viewModel.pendingConflict.collectAsStateWithLifecycle()
    val hasDeferredConflict by viewModel.hasDeferredConflict.collectAsStateWithLifecycle()
    val resolvingConflict by viewModel.isResolvingConflict.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var searchOpen by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<Task?>(null) }
    var openedTask by remember(openTaskId) { mutableStateOf(false) }

    LaunchedEffect(openTaskId) {
        if (openTaskId != null) {
            // A widget may link to an in-progress task, outside the board's default open filter.
            viewModel.setFilter(emptySet())
            viewModel.setQuery("")
        }
    }
    LaunchedEffect(openTaskId, uiState.tasks) {
        if (!openedTask && openTaskId != null) {
            uiState.tasks.firstOrNull { it.id == openTaskId }?.let {
                editingTask = it
                showEditor = true
                openedTask = true
            }
        }
    }

    Scaffold(
        topBar = {
            CompactTopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.tasks_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!uiState.isLoading) {
                            Text(
                                uiState.tasks.size.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) viewModel.setQuery("")
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = stringResource(R.string.tasks_search_label),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingTask = null
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.tasks_create_action))
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            if (searchOpen) {
                OutlinedTextField(
                    value = uiState.query,
                    onValueChange = { viewModel.setQuery(it) },
                    placeholder = { Text(stringResource(R.string.tasks_search_placeholder)) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (uiState.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setQuery("") }) {
                                Icon(
                                    Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.tasks_clear_search),
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            TaskFilterRows(
                filter = uiState.filter,
                dueDateFilter = uiState.dueDateFilter,
                onStatusToggle = viewModel::toggleFilter,
                onDueDateFilterChange = viewModel::setDueDateFilter,
                customRange = uiState.customDueDateRange,
                onCustomRangeApply = viewModel::setCustomDueDateRange,
                priorityFilter = uiState.priorityFilter,
                onPriorityToggle = viewModel::togglePriorityFilter,
                calendars = uiState.calendars,
                calendarFilter = uiState.calendarFilter,
                onCalendarFilterChange = viewModel::setCalendarFilter,
                hasActiveFilters = uiState.hasActiveFilters,
                onClearFilters = viewModel::clearFilters,
            )

            HorizontalDivider()

            if (hasDeferredConflict) {
                TextButton(onClick = viewModel::showDeferredConflict) {
                    Text(stringResource(R.string.conflict_review))
                }
            }
            uiState.error?.let { err ->
                Text(
                    stringResource(err),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            }

            pendingConflict?.let { conflict ->
                ConflictDialog(
                    yourChanges = conflict.localChanges,
                    serverState = conflict.serverState,
                    onAcceptServer = { viewModel.resolveConflict(conflict, true) },
                    onKeepYours = { viewModel.resolveConflict(conflict, false) },
                    onDismiss = viewModel::clearPendingConflict,
                    isResolving = resolvingConflict,
                    canKeepYours = conflict.serverVersion != null && conflict.serverSnapshotAvailable,
                    error = uiState.error?.takeIf { it == R.string.conflict_retry_error },
                )
            }

            if (uiState.isLoading && uiState.tasks.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (uiState.tasks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 32.dp)
                            .padding(bottom = 88.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(
                                if (uiState.hasActiveFilters || uiState.filter.isNotEmpty())
                                    R.string.tasks_empty_with_filters
                                else R.string.tasks_empty_default
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = {
                            editingTask = null
                            showEditor = true
                        }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.tasks_create_action))
                        }
                        if (uiState.hasActiveFilters) {
                            TextButton(onClick = { viewModel.clearFilters() }) {
                                Text(stringResource(R.string.tasks_clear_filters))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(uiState.tasks, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onStatusChange = { newStatus -> viewModel.updateStatus(task.id, newStatus) },
                            onEdit = {
                                editingTask = task
                                showEditor = true
                            },
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 64.dp, end = 12.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        val task = editingTask
        val saveTask: TaskCreationCallback = { title, description, priority, status, dueDate, assigneeIds,
                                               assigneeGroupId, calendarId, recurrenceRule, editScope ->
            if (task == null) {
                val createdBy = SessionStore.userId(context)
                if (createdBy != null) {
                    viewModel.createTask(
                        calendarId = calendarId,
                        title = title,
                        description = description,
                        priority = priority,
                        status = status,
                        dueDate = dueDate,
                        assigneeIds = assigneeIds,
                        assigneeGroupId = assigneeGroupId,
                        createdBy = createdBy,
                        recurrenceRule = recurrenceRule,
                    )
                    showEditor = false
                } else {
                    scope.launch {
                        snackbarHostState.showSnackbar("User not authenticated. Please log in again.")
                    }
                }
            } else {
                viewModel.updateTask(
                    id = task.id,
                    title = title,
                    description = description,
                    priority = priority,
                    status = status,
                    dueDate = dueDate,
                    assigneeIds = assigneeIds,
                    assigneeGroupId = assigneeGroupId,
                    calendarId = calendarId,
                    recurrenceRule = recurrenceRule,
                    editScope = editScope,
                    occurrenceDueDate = task.occurrenceDueDate ?: task.dueDate?.toString(),
                )
                showEditor = false
            }
        }
        if (task == null) {
            EventTaskCreationDialog(
                initialDate = LocalDate.now(),
                initialType = CreationEntryType.TASK,
                onDismiss = { showEditor = false },
                onEventSaved = { showEditor = false },
                onTaskSave = saveTask,
            )
        } else {
            TaskEditorDialog(
                existingTask = task,
                onDismiss = { showEditor = false },
                onSave = saveTask,
                onDelete = { deleteScope ->
                    viewModel.deleteTask(task.id, deleteScope, task.occurrenceDueDate ?: task.dueDate?.toString())
                    showEditor = false
                },
            )
        }
    }
}

@Composable
internal fun TaskFilterRows(
    filter: Set<TaskStatus>,
    dueDateFilter: TaskDueDateFilter,
    onStatusToggle: (TaskStatus) -> Unit,
    onDueDateFilterChange: (TaskDueDateFilter) -> Unit,
    customRange: CustomDueDateRange = CustomDueDateRange(),
    onCustomRangeApply: (CustomDueDateRange) -> Unit = {},
    priorityFilter: Set<TaskPriority> = emptySet(),
    onPriorityToggle: (TaskPriority) -> Unit = {},
    calendars: List<TaskCalendarOption> = emptyList(),
    calendarFilter: String? = null,
    onCalendarFilterChange: (String?) -> Unit = {},
    hasActiveFilters: Boolean = false,
    onClearFilters: () -> Unit = {},
) {
    var showCustomDialog by remember { mutableStateOf(false) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    if (showCustomDialog) {
        CustomDueDateDialog(
            initial = customRange,
            onDismiss = { showCustomDialog = false },
            onApply = {
                onCustomRangeApply(it)
                showCustomDialog = false
            },
        )
    }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TaskStatus.entries.forEach { status ->
                val selected = status in filter
                FilterChip(
                    selected = selected,
                    onClick = { onStatusToggle(status) },
                    label = { Text(taskStatusLabel(status)) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TaskDueDateFilter.entries.forEach { dueDateFilterOption ->
                FilterChip(
                    selected = dueDateFilter == dueDateFilterOption,
                    onClick = {
                        if (dueDateFilterOption == TaskDueDateFilter.CUSTOM) {
                            showCustomDialog = true
                        } else {
                            onDueDateFilterChange(dueDateFilterOption)
                        }
                    },
                    label = {
                        Text(
                            if (dueDateFilterOption == TaskDueDateFilter.CUSTOM &&
                                dueDateFilter == TaskDueDateFilter.CUSTOM
                            ) customRangeSummary(customRange)
                            else taskDueDateFilterLabel(dueDateFilterOption)
                        )
                    },
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (calendars.size > 1) {
                val selectedCalendar = calendars.firstOrNull { it.id == calendarFilter }
                Box {
                    FilterChip(
                        selected = selectedCalendar != null,
                        onClick = { calendarMenuOpen = true },
                        label = { Text(selectedCalendar?.name ?: stringResource(R.string.tasks_filter_calendar_all)) },
                        leadingIcon = {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        trailingIcon = {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                    )
                    DropdownMenu(expanded = calendarMenuOpen, onDismissRequest = { calendarMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tasks_filter_calendar_all)) },
                            onClick = { onCalendarFilterChange(null); calendarMenuOpen = false },
                            trailingIcon = if (calendarFilter == null) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else null,
                        )
                        calendars.forEach { calendar ->
                            DropdownMenuItem(
                                text = { Text(calendar.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { onCalendarFilterChange(calendar.id); calendarMenuOpen = false },
                                trailingIcon = if (calendarFilter == calendar.id) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null,
                            )
                        }
                    }
                }
            }
            TaskPriority.entries.reversed().forEach { priority ->
                val selected = priority in priorityFilter
                FilterChip(
                    selected = selected,
                    onClick = { onPriorityToggle(priority) },
                    label = { Text(taskPriorityLabel(priority)) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else {
                        { Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    },
                )
            }
            if (hasActiveFilters) {
                TextButton(onClick = onClearFilters) {
                    Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.tasks_clear_filters))
                }
            }
        }
    }
}

@Composable
internal fun taskPriorityLabel(priority: TaskPriority): String = stringResource(
    when (priority) {
        TaskPriority.LOW -> R.string.tasks_priority_low
        TaskPriority.MEDIUM -> R.string.tasks_priority_medium
        TaskPriority.HIGH -> R.string.tasks_priority_high
        TaskPriority.URGENT -> R.string.tasks_priority_urgent
    },
)

@Composable
private fun taskDueDateFilterLabel(filter: TaskDueDateFilter): String = stringResource(
    when (filter) {
        TaskDueDateFilter.ALL -> R.string.tasks_due_filter_all
        TaskDueDateFilter.TODAY -> R.string.tasks_due_filter_today
        TaskDueDateFilter.NEXT_7_DAYS -> R.string.tasks_due_filter_next_7_days
        TaskDueDateFilter.OVERDUE -> R.string.tasks_due_filter_overdue
        TaskDueDateFilter.NO_DUE_DATE -> R.string.tasks_due_filter_no_due_date
        TaskDueDateFilter.CUSTOM -> R.string.tasks_due_filter_custom
    },
)

private val customDateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy")

@Composable
private fun customRangeSummary(range: CustomDueDateRange): String {
    val any = stringResource(R.string.tasks_due_custom_any)
    val from = range.from?.format(customDateFmt) ?: any
    val to = range.to?.format(customDateFmt) ?: any
    return stringResource(R.string.tasks_due_custom_summary, from, to)
}

@Composable
private fun CustomDueDateDialog(
    initial: CustomDueDateRange,
    onDismiss: () -> Unit,
    onApply: (CustomDueDateRange) -> Unit,
) {
    val context = LocalContext.current
    var from by remember { mutableStateOf(initial.from) }
    var to by remember { mutableStateOf(initial.to) }
    var includeNoDue by remember { mutableStateOf(initial.includeNoDueDate) }

    fun pick(current: LocalDate?, onPick: (LocalDate) -> Unit) {
        val d = current ?: LocalDate.now()
        android.app.DatePickerDialog(
            context,
            { _, y, m, day -> onPick(LocalDate.of(y, m + 1, day)) },
            d.year, d.monthValue - 1, d.dayOfMonth,
        ).show()
    }

    val invalid = from != null && to != null && from!! > to!!
    val any = stringResource(R.string.tasks_due_custom_any)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tasks_due_custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { pick(from) { from = it } },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.tasks_due_custom_from, from?.format(customDateFmt) ?: any))
                    }
                    if (from != null) {
                        IconButton(onClick = { from = null }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.tasks_due_custom_clear))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { pick(to ?: from) { to = it } },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.tasks_due_custom_to, to?.format(customDateFmt) ?: any))
                    }
                    if (to != null) {
                        IconButton(onClick = { to = null }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.tasks_due_custom_clear))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeNoDue, onCheckedChange = { includeNoDue = it })
                    Text(stringResource(R.string.tasks_due_custom_include_no_due))
                }
                if (invalid) {
                    Text(
                        stringResource(R.string.tasks_due_custom_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !invalid,
                onClick = { onApply(CustomDueDateRange(from, to, includeNoDue)) },
            ) { Text(stringResource(R.string.tasks_due_custom_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskCard(
    task: Task,
    onStatusChange: (TaskStatus) -> Unit,
    onEdit: () -> Unit,
) {
    var menuExpanded by remember(task.id) { mutableStateOf(false) }
    val statusLabel = taskStatusLabel(task.status)
    val editLabel = stringResource(R.string.tasks_edit)
    val statusFieldLabel = stringResource(R.string.tasks_field_status)
    val priorityLabel = taskPriorityLabel(task.priority)
    val priorityColor = when (task.priority) {
        TaskPriority.URGENT -> MaterialTheme.colorScheme.error
        TaskPriority.HIGH -> MaterialTheme.colorScheme.tertiary
        TaskPriority.MEDIUM -> MaterialTheme.colorScheme.primary
        TaskPriority.LOW -> MaterialTheme.colorScheme.secondary
    }

    Card(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Checkbox(
                checked = task.status == TaskStatus.DONE,
                enabled = task.canComplete || task.status == TaskStatus.DONE,
                onCheckedChange = { checked ->
                    onStatusChange(if (checked) TaskStatus.DONE else TaskStatus.OPEN)
                },
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = task.title },
            )

            Column(
                modifier = Modifier.weight(1f).padding(top = 10.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    task.title,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (task.status == TaskStatus.DONE || task.status == TaskStatus.CANCELLED)
                        MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                )
                if (task.isDirty) {
                    Text(
                        stringResource(R.string.event_pending),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                task.description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (task.status == TaskStatus.IN_PROGRESS)
                            MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Default.Flag,
                            contentDescription = stringResource(R.string.tasks_field_priority),
                            modifier = Modifier.size(16.dp),
                            tint = priorityColor,
                        )
                        Text(
                            priorityLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = priorityColor,
                        )
                    }
                    if (!task.recurrenceRule.isNullOrBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                Icons.Default.Repeat,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.tasks_field_repeat),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                task.dueDate?.let { date ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            stringResource(
                                R.string.tasks_due_prefix,
                                date.format(DateTimeFormatter.ISO_LOCAL_DATE),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Box {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text("$editLabel / $statusFieldLabel") } },
                    state = rememberTooltipState(),
                ) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "$editLabel / $statusFieldLabel: ${task.title}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(editLabel) },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        },
                    )
                    HorizontalDivider()
                    TaskStatus.entries.forEach { status ->
                        DropdownMenuItem(
                            text = { Text(taskStatusLabel(status)) },
                            leadingIcon = {
                                if (task.status == status) {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                } else {
                                    Spacer(Modifier.size(24.dp))
                                }
                            },
                            enabled = task.status != status && (status != TaskStatus.DONE || task.canComplete),
                            onClick = {
                                menuExpanded = false
                                onStatusChange(status)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun taskStatusLabel(status: TaskStatus): String = stringResource(
    when (status) {
        TaskStatus.OPEN -> R.string.tasks_filter_open
        TaskStatus.IN_PROGRESS -> R.string.tasks_filter_in_progress
        TaskStatus.DONE -> R.string.tasks_filter_done
        TaskStatus.CANCELLED -> R.string.tasks_filter_cancelled
    },
)
