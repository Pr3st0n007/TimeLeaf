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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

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
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, enabled = !busy) {
                    Icon(Icons.Default.Close, contentDescription = "Close event editor")
                }
                Text(
                    if (isEdit) "Edit event" else "New event",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TextButton(onClick = onSave, enabled = saveEnabled, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(saveLabel)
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
                    label = { Text("Title") },
                    placeholder = { Text("Event title", style = MaterialTheme.typography.headlineLarge) },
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
            Text("All-day", modifier = Modifier.weight(1f))
            Switch(checked = allDay, onCheckedChange = onAllDayChange,
                modifier = Modifier.semantics { contentDescription = "All-day" })
        }
    }
    EventComposerDateRow("Start", startDate, if (allDay) null else startTime, onStartDate, onStartTime)
    EventComposerDateRow("End", endDate, if (allDay) null else endTime, onEndDate, onEndTime)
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDateClick, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = "$label date: $date" },
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(date, color = MaterialTheme.colorScheme.onSurface)
            }
            if (time != null) {
                TextButton(onClick = onTimeClick, modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = "$label time: $time" }) {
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
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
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
) {
    if (locationVisible && urlVisible && descriptionVisible && recurrenceVisible && filesVisible) return
    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    Text("Add details", style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!locationVisible) AssistChip(onClick = onLocation, label = { Text("Location") }, modifier = Modifier.heightIn(min = 48.dp))
        if (!urlVisible) AssistChip(onClick = onUrl, label = { Text("URL") }, modifier = Modifier.heightIn(min = 48.dp))
        if (!descriptionVisible) AssistChip(onClick = onDescription, label = { Text("Description") }, modifier = Modifier.heightIn(min = 48.dp))
        if (!recurrenceVisible) AssistChip(onClick = onRecurrence, label = { Text("Recurrence") }, modifier = Modifier.heightIn(min = 48.dp))
        if (!filesVisible) AssistChip(onClick = onFiles, label = { Text("Files") }, modifier = Modifier.heightIn(min = 48.dp))
    }
}
