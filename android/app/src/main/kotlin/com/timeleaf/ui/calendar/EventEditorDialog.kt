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
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var title by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var allDay by remember { mutableStateOf(false) }
    var startDate by remember { mutableStateOf(initialDate) }
    var startTime by remember { mutableStateOf(LocalTime.of(12, 0)) }
    var endDate by remember { mutableStateOf(initialDate) }
    var endTime by remember { mutableStateOf(LocalTime.of(13, 0)) }

    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val response = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars() }
            val list = response.data.orEmpty()
            calendars = list
            selectedCalendar = list.firstOrNull { it.is_default } ?: list.firstOrNull()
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
        title = { Text("New event") },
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
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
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

                if (saveError != null) {
                    Text(saveError!!, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && title.isNotBlank() && selectedCalendar != null,
                onClick = {
                    val cal = selectedCalendar ?: return@TextButton
                    saving = true
                    saveError = null
                    val zone = ZoneId.systemDefault()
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
                            onSaved()
                        } catch (e: Exception) {
                            saveError = "Failed to create event: ${e.message ?: "unknown error"}"
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(if (saving) "Saving…" else "Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") }
        },
    )
}
