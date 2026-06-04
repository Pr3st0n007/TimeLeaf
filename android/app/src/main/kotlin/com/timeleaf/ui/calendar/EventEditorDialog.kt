package com.timeleaf.ui.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.usecase.CreateEventParams
import com.timeleaf.ui.uiDeps
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class RecurrenceMode(val label: String, val frequency: RecurrenceRule.Frequency?) {
    NONE("Does not repeat", null),
    DAILY("Daily", RecurrenceRule.Frequency.DAILY),
    WEEKLY("Weekly", RecurrenceRule.Frequency.WEEKLY),
    MONTHLY("Monthly", RecurrenceRule.Frequency.MONTHLY),
    YEARLY("Yearly", RecurrenceRule.Frequency.YEARLY),
}

private fun RecurrenceRule.Frequency.toMode(): RecurrenceMode = when (this) {
    RecurrenceRule.Frequency.DAILY -> RecurrenceMode.DAILY
    RecurrenceRule.Frequency.WEEKLY -> RecurrenceMode.WEEKLY
    RecurrenceRule.Frequency.MONTHLY -> RecurrenceMode.MONTHLY
    RecurrenceRule.Frequency.YEARLY -> RecurrenceMode.YEARLY
}

private fun buildRecurrenceRule(
    mode: RecurrenceMode,
    interval: Int,
    weeklyDays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
): String? {
    val frequency = mode.frequency ?: return null
    val normalizedInterval = interval.coerceAtLeast(1)
    val normalizedDays = if (mode == RecurrenceMode.WEEKLY) {
        if (weeklyDays.isEmpty()) listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)) else weeklyDays
    } else {
        emptyList()
    }

    return RecurrenceRule(
        frequency = frequency,
        interval = normalizedInterval,
        byDay = normalizedDays,
    ).toRRuleString()
}

private fun recurrenceSummary(
    mode: RecurrenceMode,
    interval: Int,
    weeklyDays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
    locale: Locale,
): String {
    if (mode == RecurrenceMode.NONE) return "Does not repeat"
    val everyN = interval.coerceAtLeast(1)
    return when (mode) {
        RecurrenceMode.DAILY -> {
            if (everyN == 1) "Daily" else "Every $everyN days"
        }
        RecurrenceMode.WEEKLY -> {
            val selected = if (weeklyDays.isEmpty()) {
                listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek))
            } else {
                weeklyDays.sortedBy { it.ordinal }
            }
            val labels = selected.joinToString(", ") {
                it.javaDay.getDisplayName(TextStyle.SHORT, locale)
            }
            if (everyN == 1) "Weekly on $labels" else "Every $everyN weeks on $labels"
        }
        RecurrenceMode.MONTHLY -> {
            val weekday = startDate.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            val ordinal = when ((startDate.dayOfMonth + 6) / 7) {
                1 -> "first"
                2 -> "second"
                3 -> "third"
                4 -> "fourth"
                else -> "last"
            }
            if (everyN == 1) {
                "Monthly on the $ordinal $weekday"
            } else {
                "Every $everyN months on the $ordinal $weekday"
            }
        }
        RecurrenceMode.YEARLY -> {
            val weekday = startDate.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            val ordinal = when ((startDate.dayOfMonth + 6) / 7) {
                1 -> "first"
                2 -> "second"
                3 -> "third"
                4 -> "fourth"
                else -> "last"
            }
            val month = startDate.month.getDisplayName(TextStyle.FULL, locale)
            if (everyN == 1) {
                "Yearly on the $ordinal $weekday of $month"
            } else {
                "Every $everyN years on the $ordinal $weekday of $month"
            }
        }
        RecurrenceMode.NONE -> "Does not repeat"
    }
}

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
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val isEdit = existingEvent != null
    val zone = remember { ZoneId.systemDefault() }
    val contentMaxHeight = remember(configuration.screenHeightDp) {
        (configuration.screenHeightDp.dp * 0.62f)
    }

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var recurrenceMenuOpen by remember { mutableStateOf(false) }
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
    var url by remember { mutableStateOf(existingEvent?.url ?: "") }
    var description by remember { mutableStateOf(existingEvent?.description ?: "") }
    var allDay by remember { mutableStateOf(existingEvent?.allDay ?: false) }
    var startDate by remember { mutableStateOf(initialStartDate) }
    var startTime by remember { mutableStateOf(initialStartTime) }
    var endDate by remember { mutableStateOf(initialEndDate) }
    var endTime by remember { mutableStateOf(initialEndTime) }
    val parsedRecurrence = remember(existingEvent?.recurrenceRule) {
        RecurrenceRule.parseOrNull(existingEvent?.recurrenceRule)
    }
    var recurrenceMode by remember {
        mutableStateOf(parsedRecurrence?.frequency?.toMode() ?: RecurrenceMode.NONE)
    }
    var recurrenceInterval by remember {
        mutableStateOf(parsedRecurrence?.interval ?: 1)
    }
    val weeklyDays = remember {
        mutableStateListOf<RecurrenceRule.Weekday>().apply {
            addAll(
                parsedRecurrence?.byDay?.ifEmpty {
                    listOf(RecurrenceRule.Weekday.fromJava(initialStartDate.dayOfWeek))
                }
                    ?: listOf(RecurrenceRule.Weekday.fromJava(initialStartDate.dayOfWeek))
            )
        }
    }
    val recurrenceRule by remember(recurrenceMode, recurrenceInterval, startDate) {
        derivedStateOf {
            buildRecurrenceRule(
                mode = recurrenceMode,
                interval = recurrenceInterval,
                weeklyDays = weeklyDays.toList(),
                startDate = startDate,
            )
        }
    }
    val recurrenceSummaryText by remember(recurrenceMode, recurrenceInterval, startDate) {
        derivedStateOf {
            recurrenceSummary(
                mode = recurrenceMode,
                interval = recurrenceInterval,
                weeklyDays = weeklyDays.toList(),
                startDate = startDate,
                locale = Locale.getDefault(),
            )
        }
    }
    val queuedAttachmentUris = remember { mutableStateListOf<Uri>() }

    val pickAttachmentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val existing = queuedAttachmentUris.toSet()
        queuedAttachmentUris.addAll(uris.filterNot { it in existing })
    }

    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var uploadingAttachments by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun displayNameFor(uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) cursor.getString(index) else null
                    } else {
                        null
                    }
                }
        }.getOrNull() ?: uri.lastPathSegment ?: "attachment"
    }

    suspend fun uploadQueuedAttachments(eventId: String) {
        if (queuedAttachmentUris.isEmpty()) return
        for (uri in queuedAttachmentUris.toList()) {
            val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val fileName = displayNameFor(uri)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            } ?: throw IllegalStateException("Unable to read attachment: $fileName")
            val part = MultipartBody.Part.createFormData(
                "file",
                fileName,
                bytes.toRequestBody(mimeType.toMediaTypeOrNull()),
            )
            val res = context.uiDeps().api().uploadEventAttachment(eventId, part)
            if (res.error != null) {
                throw IllegalStateException("Attachment upload failed for $fileName: ${res.error.message}")
            }
        }
    }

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
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = contentMaxHeight)
                    .verticalScroll(scrollState),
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
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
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

                ExposedDropdownMenuBox(
                    expanded = recurrenceMenuOpen,
                    onExpandedChange = { recurrenceMenuOpen = !recurrenceMenuOpen },
                ) {
                    OutlinedTextField(
                        value = recurrenceMode.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Recurrence") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = recurrenceMenuOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = recurrenceMenuOpen,
                        onDismissRequest = { recurrenceMenuOpen = false },
                    ) {
                        RecurrenceMode.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    recurrenceMode = option
                                    recurrenceMenuOpen = false
                                },
                            )
                        }
                    }
                }
                if (recurrenceMode != RecurrenceMode.NONE) {
                    OutlinedTextField(
                        value = recurrenceInterval.toString(),
                        onValueChange = { input ->
                            recurrenceInterval = input.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        },
                        label = {
                            Text(
                                when (recurrenceMode) {
                                    RecurrenceMode.DAILY -> "Repeat every N day(s)"
                                    RecurrenceMode.WEEKLY -> "Repeat every N week(s)"
                                    RecurrenceMode.MONTHLY -> "Repeat every N month(s)"
                                    RecurrenceMode.YEARLY -> "Repeat every N year(s)"
                                    RecurrenceMode.NONE -> "Repeat interval"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (recurrenceMode == RecurrenceMode.WEEKLY) {
                    Text("Repeat on", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RecurrenceRule.Weekday.entries.forEach { day ->
                            FilterChip(
                                selected = weeklyDays.contains(day),
                                onClick = {
                                    if (weeklyDays.contains(day)) {
                                        if (weeklyDays.size > 1) weeklyDays.remove(day)
                                    } else {
                                        weeklyDays.add(day)
                                        weeklyDays.sortBy { it.ordinal }
                                    }
                                },
                                label = {
                                    Text(day.javaDay.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
                                },
                            )
                        }
                    }
                }

                if (recurrenceMode == RecurrenceMode.MONTHLY) {
                    Text(
                        text = "Monthly on day ${startDate.dayOfMonth}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (recurrenceMode == RecurrenceMode.YEARLY) {
                    Text(
                        text = "Yearly on ${startDate.format(DateTimeFormatter.ofPattern("d. MMMM", Locale.getDefault()))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (recurrenceMode != RecurrenceMode.NONE) {
                    Text(
                        text = recurrenceSummaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Attachments", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (queuedAttachmentUris.isEmpty()) {
                            "No files selected"
                        } else {
                            "${queuedAttachmentUris.size} file(s) selected"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        onClick = { pickAttachmentsLauncher.launch(arrayOf("*/*")) },
                        enabled = !saving && !deleting && !uploadingAttachments,
                    ) {
                        Text("Add file")
                    }
                    if (queuedAttachmentUris.isNotEmpty()) {
                        queuedAttachmentUris.forEach { uri ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = displayNameFor(uri),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { queuedAttachmentUris.remove(uri) }) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }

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
                enabled = !saving && !deleting && !uploadingAttachments && title.isNotBlank() && selectedCalendar != null,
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
                            val savedEventId = if (existingEvent == null) {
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
                                            url = url.ifBlank { null },
                                            recurrenceRule = recurrenceRule,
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
                                        url = url.ifBlank { null },
                                        recurrenceRule = recurrenceRule,
                                    )
                                }
                                existingEvent.id
                            }

                            if (queuedAttachmentUris.isNotEmpty()) {
                                uploadingAttachments = true
                                withContext(Dispatchers.IO) {
                                    uploadQueuedAttachments(savedEventId)
                                }
                            }

                            queuedAttachmentUris.clear()
                            onSaved()
                        } catch (e: Exception) {
                            saveError = (if (isEdit) "Failed to update event: " else "Failed to create event: ") +
                                (e.message ?: "unknown error")
                        } finally {
                            saving = false
                            uploadingAttachments = false
                        }
                    }
                },
            ) {
                Text(
                    when {
                        uploadingAttachments -> "Uploading files…"
                        saving -> "Saving…"
                        isEdit -> "Save"
                        else -> "Create"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving && !deleting && !uploadingAttachments) { Text("Cancel") }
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
