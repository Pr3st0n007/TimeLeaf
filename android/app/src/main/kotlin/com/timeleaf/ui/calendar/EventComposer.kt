package com.timeleaf.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.timeleaf.R

internal enum class CreationEntryType { EVENT, TASK }

@Composable
internal fun CreationTypeSelector(
    selected: CreationEntryType,
    onSelect: (CreationEntryType) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        SegmentedButton(
            selected = selected == CreationEntryType.EVENT,
            onClick = { onSelect(CreationEntryType.EVENT) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text(stringResource(R.string.creation_type_event)) }
        SegmentedButton(
            selected = selected == CreationEntryType.TASK,
            onClick = { onSelect(CreationEntryType.TASK) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text(stringResource(R.string.creation_type_task)) }
    }
}

/** Presentation only; the editor retains ownership of drafts, loading and mutations. */
@Composable
internal fun EventComposer(
    isEdit: Boolean,
    title: String,
    onTitleChange: (String) -> Unit,
    saveEnabled: Boolean,
    busy: Boolean,
    saveLabel: String,
    error: String?,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    onSwitchToTask: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, enabled = !busy) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.event_editor_close))
                }
                Text(
                    stringResource(if (isEdit) R.string.event_editor_title_edit else R.string.event_editor_title_new),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TextButton(onClick = onSave, enabled = saveEnabled, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(saveLabel)
                }
            }
            if (!isEdit && onSwitchToTask != null) {
                CreationTypeSelector(CreationEntryType.EVENT) {
                    if (it == CreationEntryType.TASK) onSwitchToTask()
                }
            }
            HorizontalDivider()
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp))
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextField(
                    value = title,
                    onValueChange = onTitleChange,
                    label = { Text(stringResource(R.string.event_title)) },
                    placeholder = { Text(stringResource(R.string.event_title_placeholder), style = MaterialTheme.typography.headlineLarge) },
                    textStyle = MaterialTheme.typography.headlineLarge,
                    colors = eventComposerFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                content()
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
internal fun eventComposerFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
    unfocusedIndicatorColor = MaterialTheme.colorScheme.outline,
)

@Composable
internal fun EventComposerRow(icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp).size(24.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp), content = content)
    }
}

@Composable
internal fun EventComposerSchedule(
    allDay: Boolean,
    onAllDayChange: (Boolean) -> Unit,
    startDate: String,
    startTime: String,
    endDate: String,
    endTime: String,
    onStartDate: () -> Unit,
    onStartTime: () -> Unit,
    onEndDate: () -> Unit,
    onEndTime: () -> Unit,
) {
    EventComposerRow(Icons.Default.Schedule) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            val allDayLabel = stringResource(R.string.event_all_day)
            Text(allDayLabel, modifier = Modifier.weight(1f))
            Switch(checked = allDay, onCheckedChange = onAllDayChange,
                modifier = Modifier.semantics { contentDescription = allDayLabel })
        }
    }
    EventComposerDateRow(stringResource(R.string.event_start), startDate, if (allDay) null else startTime, onStartDate, onStartTime)
    EventComposerDateRow(stringResource(R.string.event_end), endDate, if (allDay) null else endTime, onEndDate, onEndTime)
}

/** Date and time wrap instead of squeezing at large font sizes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventComposerDateRow(
    label: String,
    date: String,
    time: String?,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
) {
    EventComposerRow(Icons.Default.Schedule) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        val dateDescription = stringResource(R.string.event_editor_date_description, label, date)
        val timeDescription = stringResource(R.string.event_editor_time_description, label, time ?: "")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDateClick, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = dateDescription },
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(date, color = MaterialTheme.colorScheme.onSurface)
            }
            if (time != null) {
                TextButton(onClick = onTimeClick, modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = timeDescription }) {
                    Text(time, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
internal fun EventComposerDisclosure(
    icon: ImageVector,
    label: String,
    summary: String,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val expandedState = stringResource(R.string.event_editor_expanded)
    val collapsedState = stringResource(R.string.event_editor_collapsed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (expanded) expandedState else collapsedState }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventComposerDetails(
    locationVisible: Boolean,
    urlVisible: Boolean,
    descriptionVisible: Boolean,
    recurrenceVisible: Boolean,
    filesVisible: Boolean,
    onLocation: () -> Unit,
    onUrl: () -> Unit,
    onDescription: () -> Unit,
    onRecurrence: () -> Unit,
    onFiles: () -> Unit,
    remindersVisible: Boolean = true,
    colorVisible: Boolean = true,
    onReminders: () -> Unit = {},
    onColor: () -> Unit = {},
) {
    if (locationVisible && urlVisible && descriptionVisible && recurrenceVisible && filesVisible && remindersVisible && colorVisible) return
    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.event_editor_add_details), style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!locationVisible) AssistChip(onClick = onLocation, label = { Text(stringResource(R.string.event_location)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!urlVisible) AssistChip(onClick = onUrl, label = { Text(stringResource(R.string.event_url)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!descriptionVisible) AssistChip(onClick = onDescription, label = { Text(stringResource(R.string.event_description)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!recurrenceVisible) AssistChip(onClick = onRecurrence, label = { Text(stringResource(R.string.event_recurrence)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!remindersVisible) AssistChip(onClick = onReminders, label = { Text(stringResource(R.string.event_reminders)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!colorVisible) AssistChip(onClick = onColor, label = { Text(stringResource(R.string.event_editor_color_chip)) }, modifier = Modifier.heightIn(min = 48.dp))
        if (!filesVisible) AssistChip(onClick = onFiles, label = { Text(stringResource(R.string.event_files)) }, modifier = Modifier.heightIn(min = 48.dp))
    }
}
