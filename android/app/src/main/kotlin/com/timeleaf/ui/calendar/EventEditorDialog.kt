package com.timeleaf.ui.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.usecase.CreateEventParams
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    existingEvent: Event? = null,
    initialStartTime: LocalTime? = null,
    initialEndTime: LocalTime? = null,
) {
    // Capture the optional pre-fill values so they don't collide with the
    // locally-declared `initialStartTime` / `initialEndTime` vals below.
    val prefilledStart = initialStartTime
    val prefilledEnd = initialEndTime
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = existingEvent != null
    val zone = remember { ZoneId.systemDefault() }

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    // Prefill from the existing event when editing; otherwise start blank.
    val initialStartDate: LocalDate
    val initialStartTime: LocalTime
    val initialEndDate: LocalDate
    val initialEndTime: LocalTime
    if (existingEvent != null) {
        val startZdt = existingEvent.startAt.atZone(zone)
        val endZdt = existingEvent.endAt.atZone(zone)
        initialStartDate = startZdt.toLocalDate()
        initialStartTime = startZdt.toLocalTime().withSecond(0).withNano(0)
        // For all-day events the API stores end as exclusive midnight of the next day.
        initialEndDate = if (existingEvent.allDay) endZdt.toLocalDate().minusDays(1) else endZdt.toLocalDate()
        initialEndTime = endZdt.toLocalTime().withSecond(0).withNano(0)
    } else {
        initialStartDate = initialDate
        initialStartTime = prefilledStart ?: LocalTime.of(12, 0)
        initialEndDate = initialDate
        initialEndTime = prefilledEnd ?: LocalTime.of(13, 0)
    }

    var title by remember { mutableStateOf(existingEvent?.title ?: "") }
    var location by remember { mutableStateOf(existingEvent?.location ?: "") }
    var description by remember { mutableStateOf(existingEvent?.description ?: "") }
    var allDay by remember { mutableStateOf(existingEvent?.allDay ?: false) }
    var startDate by remember { mutableStateOf(initialStartDate) }
    var startTime by remember { mutableStateOf(initialStartTime) }
    var endDate by remember { mutableStateOf(initialEndDate) }
    var endTime by remember { mutableStateOf(initialEndTime) }

    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val response = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars() }
            val list = response.data.orEmpty()
            calendars = list
            selectedCalendar = if (existingEvent != null) {
                list.firstOrNull { it.id == existingEvent.calendarId }
                    ?: list.firstOrNull { it.is_default }
                    ?: list.firstOrNull()
            } else {
                list.firstOrNull { it.is_default } ?: list.firstOrNull()
            }
            if (list.isEmpty()) {
                loadError = "No calendars available. Create one in Settings first."
            }
        } catch (e: Exception) {
            loadError = "Failed to load calendars: ${e.message ?: "unknown error"}"
        }
    }

    val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun showDate(current: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(
            context,
            { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
            current.year, current.monthValue - 1, current.dayOfMonth,
        ).show()
    }

    fun showTime(current: LocalTime, onPick: (LocalTime) -> Unit) {
        TimePickerDialog(
            context,
            { _, h, min -> onPick(LocalTime.of(h, min)) },
            current.hour, current.minute, true,
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(16.dp),
        title = { Text(if (isEdit) "Edit event" else "New event") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loadError != null) {
                    Text(loadError!!, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                ExposedDropdownMenuBox(
                    expanded = calendarMenuOpen,
                    onExpandedChange = { calendarMenuOpen = !calendarMenuOpen && calendars.isNotEmpty() },
                ) {
                    OutlinedTextField(
                        value = selectedCalendar?.name ?: "—",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Calendar") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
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
                                    calendarMenuOpen = false
                                },
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = allDay, onCheckedChange = { allDay = it })
                    Spacer(Modifier.width(8.dp))
                    Text("All-day")
                }

                Text("Start", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showDate(startDate) { startDate = it } }) {
                        Text(startDate.format(dateFmt))
                    }
                    if (!allDay) {
                        OutlinedButton(onClick = { showTime(startTime) { startTime = it } }) {
                            Text(startTime.format(timeFmt))
                        }
                    }
                }

                Text("End", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showDate(endDate) { endDate = it } }) {
                        Text(endDate.format(dateFmt))
                    }
                    if (!allDay) {
                        OutlinedButton(onClick = { showTime(endTime) { endTime = it } }) {
                            Text(endTime.format(timeFmt))
                        }
                    }
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )

                if (isEdit) {
                    TextButton(
                        enabled = !saving && !deleting,
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text(if (deleting) "Deleting…" else "Delete event") }
                }

                if (saveError != null) {
                    Text(saveError!!, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && !deleting && title.isNotBlank() && selectedCalendar != null,
                onClick = {
                    val cal = selectedCalendar ?: return@TextButton
                    saving = true
                    saveError = null
                    val start = if (allDay) startDate.atStartOfDay(zone).toInstant()
                                else startDate.atTime(startTime).atZone(zone).toInstant()
                    val end = if (allDay) endDate.plusDays(1).atStartOfDay(zone).toInstant()
                              else endDate.atTime(endTime).atZone(zone).toInstant()

                    if (!end.isAfter(start)) {
                        saving = false
                        saveError = "End must be after start"
                        return@TextButton
                    }

                    scope.launch {
                        try {
                            if (existingEvent == null) {
                                withContext(Dispatchers.IO) {
                                    context.uiDeps().createEvent()(
                                        CreateEventParams(
                                            calendarId = cal.id,
                                            title = title.trim(),
                                            description = description.ifBlank { null },
                                            startAt = start,
                                            endAt = end,
                                            allDay = allDay,
                                            location = location.ifBlank { null },
                                        )
                                    )
                                }
                            } else {
                                withContext(Dispatchers.IO) {
                                    context.uiDeps().eventRepository().saveEvent(
                                        existing = existingEvent,
                                        calendarId = cal.id,
                                        title = title.trim(),
                                        description = description.ifBlank { null },
                                        startAt = start,
                                        endAt = end,
                                        allDay = allDay,
                                        location = location.ifBlank { null },
                                    )
                                }
                            }
                            onSaved()
                        } catch (e: Exception) {
                            saveError = (if (isEdit) "Failed to update event: " else "Failed to create event: ") +
                                (e.message ?: "unknown error")
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(if (saving) "Saving…" else if (isEdit) "Save" else "Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving && !deleting) { Text("Cancel") }
        },
    )

    if (confirmDelete && existingEvent != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete event?") },
            text = { Text("This will remove \"${existingEvent.title}\" for everyone with access.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        deleting = true
                        saveError = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    context.uiDeps().eventRepository().deleteEvent(existingEvent)
                                }
                                onSaved()
                            } catch (e: Exception) {
                                saveError = "Failed to delete: ${e.message ?: "unknown error"}"
                            } finally {
                                deleting = false
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}
