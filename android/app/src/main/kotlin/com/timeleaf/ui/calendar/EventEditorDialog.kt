package com.timeleaf.ui.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.repository.EventDraft
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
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
import java.time.Instant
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

private enum class RecurrenceEndKind { NEVER, ON, AFTER }

private enum class ScopeDialogMode { SAVE, DELETE }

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
    endKind: RecurrenceEndKind,
    untilDate: LocalDate?,
    count: Int,
): String? {
    val frequency = mode.frequency ?: return null
    val normalizedInterval = interval.coerceAtLeast(1)
    val startWeekday = RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)
    val nth = ((startDate.dayOfMonth + 6) / 7).coerceAtMost(5)
    val setPos = if (nth >= 5) -1 else nth

    val normalizedDays = when (mode) {
        RecurrenceMode.WEEKLY -> {
        if (weeklyDays.isEmpty()) listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)) else weeklyDays
        }
        RecurrenceMode.MONTHLY, RecurrenceMode.YEARLY -> listOf(startWeekday)
        else -> emptyList()
    }

    val untilInstant = when (endKind) {
        RecurrenceEndKind.ON -> untilDate?.plusDays(1)
            ?.atStartOfDay(java.time.ZoneOffset.UTC)
            ?.toInstant()
            ?.minusSeconds(1)
        else -> null
    }
    val countValue = when (endKind) {
        RecurrenceEndKind.AFTER -> count.coerceAtLeast(1)
        else -> null
    }

    return RecurrenceRule(
        frequency = frequency,
        interval = normalizedInterval,
        byDay = normalizedDays,
        bySetPos = when (mode) {
            RecurrenceMode.MONTHLY, RecurrenceMode.YEARLY -> setPos
            else -> null
        },
        byMonth = if (mode == RecurrenceMode.YEARLY) startDate.monthValue else null,
        count = countValue,
        until = untilInstant,
    ).toRRuleString()
}

private fun recurrenceSummary(
    mode: RecurrenceMode,
    interval: Int,
    weeklyDays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
    locale: Locale,
    endKind: RecurrenceEndKind,
    untilDate: LocalDate?,
    count: Int,
): String {
    if (mode == RecurrenceMode.NONE) return "Does not repeat"
    val everyN = interval.coerceAtLeast(1)
    val core = when (mode) {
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

    val suffix = when (endKind) {
        RecurrenceEndKind.NEVER -> ""
        RecurrenceEndKind.ON -> untilDate?.let {
            ", until ${it.format(DateTimeFormatter.ofPattern("d. MMM yyyy", locale))}"
        } ?: ""
        RecurrenceEndKind.AFTER -> {
            val n = count.coerceAtLeast(1)
            ", $n time${if (n == 1) "" else "s"}"
        }
    }

    return core + suffix
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<CalendarDto?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    var recurrenceMenuOpen by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var invitees by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var currentUserId by remember { mutableStateOf<String?>(null) }
    var participantNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var participantIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var optionalParticipantIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var assignmentNotice by remember { mutableStateOf<String?>(null) }
    var participantSelectionTouched by remember { mutableStateOf(existingEvent != null) }
    var participantSearch by remember { mutableStateOf("") }
    var originalParticipantIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var originalOptionalParticipantIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var participantsLoaded by remember { mutableStateOf(existingEvent == null) }
    var loadingParticipants by remember { mutableStateOf(existingEvent != null) }
    var loadingInvitees by remember { mutableStateOf(false) }
    var inviteesLoaded by remember { mutableStateOf(false) }
    var participantError by remember { mutableStateOf<String?>(null) }

    suspend fun loadParticipants() {
        loadingParticipants = true
        participantError = null
        try {
            if (existingEvent != null) {
                val attendeeResponse = context.uiDeps().api().getEventAttendees(existingEvent.id)
                check(attendeeResponse.error == null) { attendeeResponse.error?.message.orEmpty() }
                val attendees = attendeeResponse.data.orEmpty()
                participantNames = attendees.mapNotNull { attendee -> attendee.display_name?.let { attendee.user_id to it } }.toMap()
                val selected = attendees.mapTo(mutableSetOf()) { it.user_id }
                participantIds = selected
                originalParticipantIds = selected
                val optional = attendees.filter { it.is_optional }.mapTo(mutableSetOf()) { it.user_id }
                optionalParticipantIds = optional
                originalOptionalParticipantIds = optional
            }
            participantsLoaded = true
        } catch (failure: Exception) {
            participantError = failure.message
        } finally {
            loadingParticipants = false
        }
    }
    LaunchedEffect(existingEvent?.id) { loadParticipants() }
    LaunchedEffect(selectedCalendar?.id, currentUserId) {
        invitees = emptyList()
        inviteesLoaded = false
        val calendar = selectedCalendar ?: return@LaunchedEffect
        var loadedInvitees = emptyList<PersonDto>()
        loadingInvitees = true
        try {
            val response = context.uiDeps().api().getEventInvitees(calendar.id)
            check(response.error == null) { response.error?.message.orEmpty() }
            loadedInvitees = response.data.orEmpty()
            invitees = loadedInvitees
            if (existingEvent == null) {
                val eligibleIds = loadedInvitees.mapTo(mutableSetOf()) { it.id }
                if (participantSelectionTouched) {
                    if (participantIds.any { it !in eligibleIds }) assignmentNotice = "People outside the selected calendar were removed."
                    participantIds = participantIds.intersect(eligibleIds)
                    optionalParticipantIds = optionalParticipantIds.intersect(eligibleIds)
                } else {
                    val selected = com.timeleaf.ui.shared.defaultCalendarParticipantIds(
                        calendar.default_event_assignment, calendar.group_id != null, currentUserId, loadedInvitees,
                    ).toSet()
                    participantIds = selected
                    optionalParticipantIds = emptySet()
                }
            }
            inviteesLoaded = true
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            participantError = failure.message
        }
        finally { loadingInvitees = false }
    }

    // Prefill from the existing event when editing; otherwise start blank.
    val initialStartDate: LocalDate
    val initialStartTime: LocalTime
    val initialEndDate: LocalDate
    val initialEndTime: LocalTime
    if (existingEvent != null) {
        val eventZone = if (existingEvent.allDay) java.time.ZoneOffset.UTC else zone
        val startZdt = existingEvent.startAt.atZone(eventZone)
        val endZdt = existingEvent.endAt.atZone(eventZone)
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
    var urlError by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf(existingEvent?.description ?: "") }
    var allDay by remember { mutableStateOf(existingEvent?.allDay ?: false) }
    var pinned by remember { mutableStateOf(existingEvent?.pinned ?: false) }
    var startDate by remember { mutableStateOf(initialStartDate) }
    var startTime by remember { mutableStateOf(initialStartTime) }
    var endDate by remember { mutableStateOf(initialEndDate) }
    var endTime by remember { mutableStateOf(initialEndTime) }
    val parsedRecurrence = remember(existingEvent?.recurrenceRule) {
        RecurrenceRule.parseOrNull(existingEvent?.recurrenceRule)
    }
    val isRecurringEdit = isEdit && (existingEvent.recurrenceRule != null || existingEvent.parentEventId != null)
    val isOverride = isEdit && existingEvent.parentEventId != null
    var recurrenceMode by remember {
        mutableStateOf(parsedRecurrence?.frequency?.toMode() ?: RecurrenceMode.NONE)
    }
    var recurrenceInterval by remember {
        mutableStateOf(parsedRecurrence?.interval ?: 1)
    }
    var recurrenceEndKind by remember {
        mutableStateOf(
            when {
                parsedRecurrence?.count != null -> RecurrenceEndKind.AFTER
                parsedRecurrence?.until != null -> RecurrenceEndKind.ON
                else -> RecurrenceEndKind.NEVER
            }
        )
    }
    var recurrenceUntilDate by remember {
        mutableStateOf(parsedRecurrence?.until?.atZone(java.time.ZoneOffset.UTC)?.toLocalDate())
    }
    var recurrenceCount by remember { mutableStateOf(parsedRecurrence?.count ?: 10) }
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
                endKind = recurrenceEndKind,
                untilDate = recurrenceUntilDate,
                count = recurrenceCount,
            )
        }
    }
    val recurrenceSummaryText by remember(recurrenceMode, recurrenceInterval, startDate, recurrenceEndKind, recurrenceUntilDate, recurrenceCount) {
        derivedStateOf {
            recurrenceSummary(
                mode = recurrenceMode,
                interval = recurrenceInterval,
                weeklyDays = weeklyDays.toList(),
                startDate = startDate,
                locale = Locale.getDefault(),
                endKind = recurrenceEndKind,
                untilDate = recurrenceUntilDate,
                count = recurrenceCount,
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

    var attendeesExpanded by remember { mutableStateOf(false) }
    var locationVisible by remember { mutableStateOf(!existingEvent?.location.isNullOrBlank()) }
    var urlVisible by remember { mutableStateOf(!existingEvent?.url.isNullOrBlank()) }
    var descriptionVisible by remember { mutableStateOf(!existingEvent?.description.isNullOrBlank()) }
    var recurrenceVisible by remember { mutableStateOf(isRecurringEdit) }
    var filesVisible by remember { mutableStateOf(false) }

    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var uploadingAttachments by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scopeDialog by remember { mutableStateOf<ScopeDialogMode?>(null) }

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
            val defaults = withContext(Dispatchers.IO) { context.uiDeps().api().getMe().data }
            currentUserId = defaults?.id
            calendars = list
            selectedCalendar = if (existingEvent != null) {
                list.firstOrNull { it.id == existingEvent.calendarId }
                    ?: list.firstOrNull { it.id == defaults?.default_event_calendar_id }
                    ?: list.firstOrNull { it.personal_user_id == defaults?.id }
                    ?: list.firstOrNull { it.is_default }
                    ?: list.firstOrNull()
            } else {
                list.firstOrNull { it.id == defaults?.default_event_calendar_id }
                    ?: list.firstOrNull { it.personal_user_id == defaults?.id }
                    ?: list.firstOrNull { it.is_default }
                    ?: list.firstOrNull()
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

    fun occurrenceAnchorFor(scope: EventEditScope): Instant? {
        if (scope == EventEditScope.ALL || existingEvent == null) return null
        return existingEvent.occurrenceStartAt ?: existingEvent.startAt
    }

    suspend fun runSave(scopeSelection: EventEditScope?) {
        val normalizedUrl = normalizeEventUrl(url)
        val cal = selectedCalendar ?: return
        val start = if (allDay) startDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
        else startDate.atTime(startTime).atZone(zone).toInstant()
        val end = if (allDay) endDate.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
        else endDate.atTime(endTime).atZone(zone).toInstant()

        if (!end.isAfter(start)) {
            throw IllegalStateException("End must be after start")
        }

        val effectiveScope = scopeSelection ?: EventEditScope.THIS
        val isRecurringRow = existingEvent != null &&
            (existingEvent.recurrenceRule != null || existingEvent.parentEventId != null)
        val participantsChanged = participantsLoaded &&
            participantIds.toSet() != originalParticipantIds.toSet()
        val optionalityChanged = participantsLoaded &&
            optionalParticipantIds.toSet() != originalOptionalParticipantIds.toSet()
        if (isRecurringRow && (participantsChanged || optionalityChanged) && effectiveScope != EventEditScope.ALL) {
            throw IllegalStateException("Participant changes can only be applied to the complete series")
        }
        val effectiveCalendarId = if (
            existingEvent != null &&
            isRecurringRow &&
            effectiveScope != EventEditScope.ALL
        ) {
            existingEvent.calendarId
        } else {
            cal.id
        }

        val savedEventId = if (existingEvent == null) {
            withContext(Dispatchers.IO) {
                context.uiDeps().createEvent()(
                    CreateEventParams(
                        calendarId = effectiveCalendarId,
                        title = title.trim(),
                        description = description.ifBlank { null },
                        startAt = start,
                        endAt = end,
                        allDay = allDay,
                        location = location.ifBlank { null },
                        url = normalizedUrl,
                        recurrenceRule = recurrenceRule,
                        pinned = pinned,
                        participantIds = participantIds.toList(),
                        optionalParticipantIds = optionalParticipantIds.toList(),
                        attendeeGroupId = null,
                    )
                )
            }
        } else {
            val draft = EventDraft(
                calendarId = effectiveCalendarId,
                title = title.trim(),
                description = description.ifBlank { null },
                startAt = start,
                endAt = end,
                allDay = allDay,
                location = location.ifBlank { null },
                url = normalizedUrl,
                labelColor = existingEvent.labelColor,
                recurrenceRule = recurrenceRule,
                recurrenceUntil = RecurrenceRule.parseOrNull(recurrenceRule)?.until,
                reminderOffsets = existingEvent.reminderOffsets,
                status = existingEvent.status,
                pinned = pinned,
            )
            val updatedEventId = withContext(Dispatchers.IO) {
                context.uiDeps().eventRepository().updateEvent(
                    eventId = existingEvent.id,
                    draft = draft,
                    scope = effectiveScope,
                    occurrenceStart = occurrenceAnchorFor(effectiveScope),
                )
            }
            if ((participantsChanged || optionalityChanged) && updatedEventId == null) {
                throw IllegalStateException("Participant changes could not be saved while offline. Reconnect and save again.")
            }
            if (updatedEventId != null && (participantsChanged || optionalityChanged)) {
                val api = context.uiDeps().api()
                for (personId in participantIds - originalParticipantIds) {
                    val response = withContext(Dispatchers.IO) {
                        api.inviteEventPerson(updatedEventId, mapOf("user_id" to personId))
                    }
                    check(response.error == null) { response.error?.message ?: "Failed to add participant" }
                }
                for (personId in originalParticipantIds - participantIds) {
                    val response = withContext(Dispatchers.IO) {
                        api.removeEventPerson(updatedEventId, personId)
                    }
                    check(response.error == null) { response.error?.message ?: "Failed to remove participant" }
                }
                val attendeeConfigurationChanged = optionalityChanged || participantsChanged
                if (attendeeConfigurationChanged) {
                    for (personId in participantIds) {
                        val response = withContext(Dispatchers.IO) {
                            api.respondEvent(updatedEventId, personId, mapOf("is_optional" to (personId in optionalParticipantIds)))
                        }
                        check(response.error == null) { response.error?.message ?: "Failed to update attendee optionality" }
                    }
                }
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
    }

    suspend fun runDelete(scopeSelection: EventEditScope) {
        val existing = existingEvent ?: return
        withContext(Dispatchers.IO) {
            context.uiDeps().eventRepository().deleteEvent(
                eventId = existing.id,
                scope = scopeSelection,
                occurrenceStart = occurrenceAnchorFor(scopeSelection),
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EventComposer(
            isEdit = isEdit,
            title = title,
            onTitleChange = { title = it },
            saveEnabled = !saving && !deleting && !uploadingAttachments &&
                (isEdit || (participantsLoaded && inviteesLoaded)) && title.isNotBlank() && selectedCalendar != null,
            busy = saving || deleting || uploadingAttachments,
            saveLabel = when {
                uploadingAttachments -> "Uploading files…"
                saving -> "Saving…"
                else -> "Save"
            },
            error = saveError,
            onDismiss = onDismiss,
            onSave = save@{
                try {
                    normalizeEventUrl(url)
                    urlError = null
                } catch (_: IllegalArgumentException) {
                    urlError = EVENT_URL_ERROR
                    urlVisible = true
                    return@save
                }
                if (isRecurringEdit) {
                    scopeDialog = ScopeDialogMode.SAVE
                    return@save
                }
                saving = true
                saveError = null
                scope.launch {
                    try {
                        runSave(null)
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
            loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            EventComposerRow(Icons.Default.CalendarToday) {
                ExposedDropdownMenuBox(
                    expanded = calendarMenuOpen,
                    onExpandedChange = { calendarMenuOpen = !calendarMenuOpen && calendars.isNotEmpty() },
                ) {
                    TextField(
                        value = selectedCalendar?.name ?: "—",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Calendar") },
                        colors = eventComposerFieldColors(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenuOpen) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = calendarMenuOpen, onDismissRequest = { calendarMenuOpen = false }) {
                        calendars.forEach { cal ->
                            DropdownMenuItem(text = { Text(cal.name) }, onClick = {
                                selectedCalendar = cal
                                calendarMenuOpen = false
                            })
                        }
                    }
                }
            }
            HorizontalDivider()
            EventComposerSchedule(
                allDay = allDay, onAllDayChange = { allDay = it },
                startDate = startDate.format(dateFmt), startTime = startTime.format(timeFmt),
                endDate = endDate.format(dateFmt), endTime = endTime.format(timeFmt),
                onStartDate = { showDate(startDate) { startDate = it } },
                onStartTime = { showTime(startTime) { startTime = it } },
                onEndDate = { showDate(endDate) { endDate = it } },
                onEndTime = { showTime(endTime) { endTime = it } },
            )
            HorizontalDivider()
            EventComposerDisclosure(
                icon = Icons.Default.People,
                label = "Attendees",
                summary = when {
                    loadingParticipants || loadingInvitees -> "Loading people…"
                    participantIds.isEmpty() -> "No attendees"
                    else -> "${participantIds.size - optionalParticipantIds.size} required · ${optionalParticipantIds.size} optional"
                },
                expanded = attendeesExpanded,
                onClick = { attendeesExpanded = !attendeesExpanded },
            )
            participantError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!participantsLoaded) {
                if (loadingParticipants) {
                    Text("Loading participants…", style = MaterialTheme.typography.bodySmall)
                } else {
                    TextButton(onClick = { scope.launch { loadParticipants() } }) { Text("Retry loading participants") }
                }
            }
            if (!attendeesExpanded) assignmentNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (attendeesExpanded) {
                TextButton(enabled = participantsLoaded && inviteesLoaded && !loadingInvitees, onClick = {
                    participantSelectionTouched = true
                    val selected = invitees.mapTo(mutableSetOf()) { it.id }
                    participantIds = selected
                    optionalParticipantIds = emptySet()
                }) {
                    Text(if (selectedCalendar?.group_id != null) "Add all current group members" else "Add all calendar members")
                }
                TextButton(enabled = participantsLoaded && inviteesLoaded && !loadingInvitees, onClick = {
                    participantSelectionTouched = true
                    participantIds = emptySet()
                    optionalParticipantIds = emptySet()
                }) {
                    Text("No attendees")
                }
                if (participantIds.isEmpty()) {
                    Text("No attendees selected. This event will only appear on its calendar.", style = MaterialTheme.typography.bodySmall)
                }
                assignmentNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (participantIds.isNotEmpty()) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        participantIds.forEach { personId ->
                            val name = participantNames[personId] ?: invitees.firstOrNull { it.id == personId }?.display_name ?: "Participant"
                            InputChip(
                                selected = true,
                                modifier = Modifier.heightIn(min = 48.dp),
                                enabled = inviteesLoaded && !loadingInvitees,
                                onClick = {
                                    participantSelectionTouched = true
                                    participantIds = participantIds - personId
                                    optionalParticipantIds = optionalParticipantIds - personId
                                },
                                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove $name") },
                            )
                        }
                    }
                }
                TextField(
                    colors = eventComposerFieldColors(),
                    value = participantSearch,
                    onValueChange = { participantSearch = it },
                    label = { Text("Find people") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (loadingInvitees) Text("Loading people…", style = MaterialTheme.typography.bodySmall)
                val matchingInvitees = invitees.filter { it.display_name.contains(participantSearch.trim(), ignoreCase = true) }
                matchingInvitees.forEach { person ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(modifier = Modifier.semantics { contentDescription = "Include ${person.display_name}" }, checked = person.id in participantIds, enabled = participantsLoaded && inviteesLoaded && !loadingInvitees, onCheckedChange = { checked ->
                            participantSelectionTouched = true
                            participantIds = if (checked) participantIds + person.id else participantIds - person.id
                            optionalParticipantIds = if (checked) optionalParticipantIds else optionalParticipantIds - person.id
                        })
                        Text(person.display_name, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (person.id in participantIds) {
                            Text("Optional", style = MaterialTheme.typography.bodySmall)
                            Checkbox(
                                modifier = Modifier.semantics { contentDescription = "${person.display_name} is optional" },
                                checked = person.id in optionalParticipantIds,
                                enabled = participantsLoaded && inviteesLoaded && !loadingInvitees,
                                onCheckedChange = { isOptional ->
                                    optionalParticipantIds = if (isOptional) optionalParticipantIds + person.id else optionalParticipantIds - person.id
                                },
                            )
                        }
                    }
                }
                if (!loadingInvitees && participantSearch.isNotBlank() && matchingInvitees.isEmpty()) {
                    Text("No matching people", style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            EventComposerRow(Icons.Default.PushPin) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Pin event", modifier = Modifier.weight(1f))
                    Switch(checked = pinned, onCheckedChange = { pinned = it },
                        modifier = Modifier.semantics { contentDescription = "Pin event" })
                }
            }
            EventComposerDetails(
                locationVisible, urlVisible, descriptionVisible, recurrenceVisible, filesVisible,
                onLocation = { locationVisible = true }, onUrl = { urlVisible = true },
                onDescription = { descriptionVisible = true }, onRecurrence = { recurrenceVisible = true },
                onFiles = { filesVisible = true },
            )
            if (locationVisible) EventComposerRow(Icons.Default.LocationOn) {
                TextField(value = location, onValueChange = { location = it }, label = { Text("Location") },
                    colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (urlVisible) EventComposerRow(Icons.Default.Link) {
                TextField(value = url, onValueChange = { url = it; urlError = null }, label = { Text("URL") },
                    isError = urlError != null,
                    supportingText = urlError?.let { message -> { Text(message) } },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                    colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (descriptionVisible) EventComposerRow(Icons.AutoMirrored.Filled.Notes) {
                TextField(value = description, onValueChange = { description = it }, label = { Text("Description") },
                    minLines = 2, colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (recurrenceVisible) EventComposerRow(Icons.Default.Repeat) {
                ExposedDropdownMenuBox(
                    expanded = recurrenceMenuOpen,
                    onExpandedChange = { recurrenceMenuOpen = !recurrenceMenuOpen },
                ) {
                    TextField(
                        colors = eventComposerFieldColors(),
                        value = recurrenceMode.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Recurrence") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = recurrenceMenuOpen) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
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

                if (isRecurringEdit) {
                    Text(
                        text = if (isOverride) "Single occurrence override" else "Part of a recurring series",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }

                if (recurrenceMode != RecurrenceMode.NONE) {
                    TextField(
                        colors = eventComposerFieldColors(),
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
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RecurrenceRule.Weekday.entries.forEach { day ->
                            FilterChip(
                                modifier = Modifier.heightIn(min = 48.dp),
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
                        text = recurrenceSummary(
                            mode = RecurrenceMode.MONTHLY,
                            interval = recurrenceInterval,
                            weeklyDays = weeklyDays,
                            startDate = startDate,
                            locale = Locale.getDefault(),
                            endKind = RecurrenceEndKind.NEVER,
                            untilDate = null,
                            count = 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (recurrenceMode == RecurrenceMode.YEARLY) {
                    Text(
                        text = recurrenceSummary(
                            mode = RecurrenceMode.YEARLY,
                            interval = recurrenceInterval,
                            weeklyDays = weeklyDays,
                            startDate = startDate,
                            locale = Locale.getDefault(),
                            endKind = RecurrenceEndKind.NEVER,
                            untilDate = null,
                            count = 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (recurrenceMode != RecurrenceMode.NONE) {
                    Text("Ends", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.NEVER,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.NEVER },
                            label = { Text("Never") },
                        )
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.ON,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.ON },
                            label = { Text("On") },
                        )
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.AFTER,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.AFTER },
                            label = { Text("After") },
                        )
                    }

                    if (recurrenceEndKind == RecurrenceEndKind.ON) {
                        OutlinedButton(
                            onClick = {
                                showDate(recurrenceUntilDate ?: startDate) { picked ->
                                    recurrenceUntilDate = picked
                                }
                            },
                        ) {
                            Text(
                                recurrenceUntilDate?.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy"))
                                    ?: "Select end date"
                            )
                        }
                    }

                    if (recurrenceEndKind == RecurrenceEndKind.AFTER) {
                        TextField(
                            colors = eventComposerFieldColors(),
                            value = recurrenceCount.toString(),
                            onValueChange = { input ->
                                recurrenceCount = input.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            },
                            label = { Text("Occurrences") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (recurrenceMode != RecurrenceMode.NONE) {
                    Text(
                        text = recurrenceSummaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

            }
            if (filesVisible || queuedAttachmentUris.isNotEmpty()) EventComposerRow(Icons.Default.AttachFile) {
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
                                TextButton(onClick = { queuedAttachmentUris.remove(uri) },
                                    modifier = Modifier.semantics { contentDescription = "Remove attachment ${displayNameFor(uri)}" }) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }

            }
            if (isEdit) {
                TextButton(
                    enabled = !saving && !deleting,
                    onClick = {
                        if (isRecurringEdit) {
                            scopeDialog = ScopeDialogMode.DELETE
                        } else {
                            confirmDelete = true
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(if (deleting) "Deleting…" else "Delete event") }
            }

        }
    }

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
                                    context.uiDeps().eventRepository().deleteEvent(existingEvent.id)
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

    if (scopeDialog != null && existingEvent != null) {
        ScopeSelectionDialog(
            mode = scopeDialog!!,
            occurrenceLabel = startDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.getDefault())),
            onCancel = { scopeDialog = null },
            onConfirm = { selectedScope ->
                val mode = scopeDialog
                scopeDialog = null
                when (mode) {
                    ScopeDialogMode.SAVE -> {
                        saving = true
                        saveError = null
                        scope.launch {
                            try {
                                runSave(selectedScope)
                                onSaved()
                            } catch (e: Exception) {
                                saveError = "Failed to update event: ${e.message ?: "unknown error"}"
                            } finally {
                                saving = false
                                uploadingAttachments = false
                            }
                        }
                    }
                    ScopeDialogMode.DELETE -> {
                        deleting = true
                        saveError = null
                        scope.launch {
                            try {
                                runDelete(selectedScope)
                                onSaved()
                            } catch (e: Exception) {
                                saveError = "Failed to delete: ${e.message ?: "unknown error"}"
                            } finally {
                                deleting = false
                            }
                        }
                    }
                    null -> Unit
                }
            },
        )
    }
}

@Composable
private fun ScopeSelectionDialog(
    mode: ScopeDialogMode,
    occurrenceLabel: String,
    onCancel: () -> Unit,
    onConfirm: (EventEditScope) -> Unit,
) {
    var selected by remember { mutableStateOf(EventEditScope.THIS) }
    val title = if (mode == ScopeDialogMode.DELETE) "Delete recurring event" else "Apply changes to"

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Occurrence: $occurrenceLabel", style = MaterialTheme.typography.bodySmall)
                ScopeOptionRow(
                    selected = selected == EventEditScope.THIS,
                    label = "Only this occurrence",
                    onClick = { selected = EventEditScope.THIS },
                )
                ScopeOptionRow(
                    selected = selected == EventEditScope.THIS_AND_FUTURE,
                    label = "This and future occurrences",
                    onClick = { selected = EventEditScope.THIS_AND_FUTURE },
                )
                ScopeOptionRow(
                    selected = selected == EventEditScope.ALL,
                    label = "Complete series",
                    onClick = { selected = EventEditScope.ALL },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text(if (mode == ScopeDialogMode.DELETE) "Delete" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
    )
}

@Composable
private fun ScopeOptionRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label)
    }
}
