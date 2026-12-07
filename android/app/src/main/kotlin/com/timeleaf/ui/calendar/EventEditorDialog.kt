package com.timeleaf.ui.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.res.Resources
import com.timeleaf.R
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.RestoreOccurrencesRequest
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.util.userFacingErrorResource
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.shared.DateTimeFormats
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.CALENDAR_COLOR_PRESETS
import com.timeleaf.ui.shared.ColorPickerDialog
import com.timeleaf.ui.shared.parsePickerHex
import com.timeleaf.ui.shared.withPickerAlpha
import com.timeleaf.data.repository.EventDraft
import com.timeleaf.data.repository.EventDeleteResult
import com.timeleaf.data.repository.EventTargetDeletedException
import com.timeleaf.data.repository.toApiValues
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventReminderRule
import com.timeleaf.domain.usecase.CreateEventParams
import com.timeleaf.ui.uiDeps
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.format.TextStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class RecurrenceMode(val labelRes: Int, val frequency: RecurrenceRule.Frequency?) {
    NONE(R.string.event_editor_repeat_none, null),
    DAILY(R.string.event_recurrence_daily, RecurrenceRule.Frequency.DAILY),
    WEEKLY(R.string.event_recurrence_weekly, RecurrenceRule.Frequency.WEEKLY),
    MONTHLY(R.string.event_recurrence_monthly, RecurrenceRule.Frequency.MONTHLY),
    YEARLY(R.string.event_recurrence_yearly, RecurrenceRule.Frequency.YEARLY),
}

/** Reminder lead times offered in the editor, in minutes before the event (mirrors the web editor). */
internal val EVENT_REMINDER_OPTIONS = listOf(5, 15, 30, 60, 1440, 10080)

/** Label colors offered for custom event colors; the first one is the web default. */
internal val EVENT_LABEL_COLORS = CALENDAR_COLOR_PRESETS

internal fun reminderOffsetLabel(res: Resources, minutes: Int): String = when {
    minutes <= 0 -> res.getString(R.string.event_reminder_at_start)
    minutes % 10080 == 0 -> res.getQuantityString(R.plurals.event_reminder_weeks_before, minutes / 10080, minutes / 10080)
    minutes % 1440 == 0 -> res.getQuantityString(R.plurals.event_reminder_days_before_plural, minutes / 1440, minutes / 1440)
    minutes % 60 == 0 -> res.getQuantityString(R.plurals.event_reminder_hours_before_plural, minutes / 60, minutes / 60)
    else -> res.getString(R.string.event_reminder_minutes_before, minutes)
}

internal enum class RecurrenceEndKind { NEVER, ON, AFTER }

internal enum class ScopeDialogMode { SAVE, DELETE }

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
            weeklyDays.ifEmpty { listOf(RecurrenceRule.Weekday.fromJava(startDate.dayOfWeek)) }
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

private fun ordinalLabel(res: Resources, dayOfMonth: Int): String = res.getString(
    when ((dayOfMonth + 6) / 7) {
        1 -> R.string.event_recurrence_first
        2 -> R.string.event_recurrence_second
        3 -> R.string.event_recurrence_third
        4 -> R.string.event_recurrence_fourth
        else -> R.string.event_recurrence_last
    },
)

private fun recurrenceSummary(
    res: Resources,
    mode: RecurrenceMode,
    interval: Int,
    weeklyDays: List<RecurrenceRule.Weekday>,
    startDate: LocalDate,
    locale: Locale,
    endKind: RecurrenceEndKind,
    untilDate: LocalDate?,
    count: Int,
    dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d. MMM yyyy", locale),
): String {
    val everyN = interval.coerceAtLeast(1)
    val core = when (mode) {
        RecurrenceMode.DAILY -> {
            if (everyN == 1) res.getString(R.string.event_recurrence_daily)
            else res.getQuantityString(R.plurals.event_recurrence_days, everyN, everyN)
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
            if (everyN == 1) res.getString(R.string.event_editor_weekly_on, labels)
            else res.getQuantityString(R.plurals.event_editor_every_weeks_on, everyN, everyN, labels)
        }
        RecurrenceMode.MONTHLY -> {
            val weekday = startDate.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            val ordinal = ordinalLabel(res, startDate.dayOfMonth)
            if (everyN == 1) res.getString(R.string.event_editor_monthly_on, ordinal, weekday)
            else res.getQuantityString(R.plurals.event_editor_every_months_on, everyN, everyN, ordinal, weekday)
        }
        RecurrenceMode.YEARLY -> {
            val weekday = startDate.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            val ordinal = ordinalLabel(res, startDate.dayOfMonth)
            val month = startDate.month.getDisplayName(TextStyle.FULL, locale)
            if (everyN == 1) res.getString(R.string.event_editor_yearly_on, ordinal, weekday, month)
            else res.getQuantityString(R.plurals.event_editor_every_years_on, everyN, everyN, ordinal, weekday, month)
        }
        RecurrenceMode.NONE -> res.getString(R.string.event_editor_repeat_none)
    }

    val suffix = when (endKind) {
        RecurrenceEndKind.NEVER -> ""
        RecurrenceEndKind.ON -> untilDate?.let { res.getString(R.string.event_editor_until_suffix, it.format(dateFormatter)) } ?: ""
        RecurrenceEndKind.AFTER -> {
            val n = count.coerceAtLeast(1)
            res.getQuantityString(R.plurals.event_editor_times_suffix, n, n)
        }
    }

    return core + suffix
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onPermissionDenied: () -> Unit = onDismiss,
    onSaved: () -> Unit,
    onDeleted: ((EventDeleteResult) -> Unit)? = null,
    existingEvent: Event? = null,
    initialStartTime: LocalTime? = null,
    initialEndTime: LocalTime? = null,
    visible: Boolean = true,
    embeddedInDialog: Boolean = false,
    sharedDraft: CreationDraftState? = null,
    onSwitchToTask: ((LocalDate) -> Unit)? = null,
) {
    // Capture the optional pre-fill values so they don't collide with the
    // locally-declared `initialStartTime` / `initialEndTime` vals below.
    val prefilledStart = initialStartTime
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
    val scope = rememberCoroutineScope()
    val isEdit = existingEvent != null
    fun handlePermissionDenied(failure: Exception): Boolean {
        if (!isEdit || failure !is ApiFailureException || failure.errorCode != "FORBIDDEN") return false
        onPermissionDenied()
        return true
    }
    val prefs = LocalUserPreferences.current
    val zone = prefs.displayZone()
    val dateFmt = remember(prefs.dateFormat, locale) { DateTimeFormats.dateWithWeekday(prefs, locale) }
    val shortDateFmt = remember(prefs.dateFormat, locale) { DateTimeFormats.date(prefs, locale) }
    val timeFmt = remember(prefs.timeFormat, locale) { DateTimeFormats.time(prefs, locale) }
    val use24HourPicker = remember(prefs.timeFormat, locale) { DateTimeFormats.is24Hour(prefs, locale) }

    val initialSchedule = if (existingEvent != null) {
        val eventZone = if (existingEvent.allDay) java.time.ZoneOffset.UTC else zone
        val startZdt = existingEvent.startAt.atZone(eventZone)
        val endZdt = existingEvent.endAt.atZone(eventZone)
        val startDate = startZdt.toLocalDate()
        val startTime = startZdt.toLocalTime().withSecond(0).withNano(0)
        val endDate = if (existingEvent.allDay) endZdt.toLocalDate().minusDays(1) else endZdt.toLocalDate()
        val endTime = endZdt.toLocalTime().withSecond(0).withNano(0)
        if (existingEvent.allDay) {
            EventScheduleDraft(
                startDate = startDate,
                startTime = startTime,
                endDate = endDate,
                endTime = endTime,
                allDay = true,
                startInstant = existingEvent.startAt,
                endInstant = existingEvent.endAt,
            )
        } else {
            EventScheduleDraft.timed(startDate, startTime, endDate, endTime, existingEvent.startAt, existingEvent.endAt)
        }
    } else {
        EventScheduleDraft.newTimed(
            initialDate,
            prefilledStart ?: LocalTime.of(12, 0),
            initialDate,
            initialEndTime ?: LocalTime.of(13, 0),
            zone,
        )
    }
    val formState by rememberSaveable(existingEvent?.id, stateSaver = EventEditorDraftState.Saver) {
        mutableStateOf(
            createEventEditorDraftState(
                existingEvent = existingEvent,
                initialSchedule = initialSchedule,
                sharedDraft = sharedDraft,
            ),
        )
    }
    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var selectedCalendarId by formState.selectedCalendarId
    val selectedCalendar = calendars.firstOrNull { it.id == selectedCalendarId }
    var calendarMenuOpen by rememberSaveable { mutableStateOf(false) }
    var recurrenceMenuOpen by rememberSaveable { mutableStateOf(false) }
    var showLabelColorPicker by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var optionsAreCached by remember { mutableStateOf(false) }
    var invitees by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var currentUserId by remember { mutableStateOf<String?>(null) }
    var participantNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var participantIds by formState.participantIds
    var optionalParticipantIds by formState.optionalParticipantIds
    var assignmentNotice by remember { mutableStateOf<String?>(null) }
    var participantSelectionTouched by formState.participantSelectionTouched
    var participantSelectionLoaded by formState.participantSelectionLoaded
    var participantSearch by formState.participantSearch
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
                attendeeResponse.error?.let { throw ApiFailureException(it.code) }
                val attendees = attendeeResponse.data.orEmpty()
                context.uiDeps().eventRepository().cacheParticipantSelection(existingEvent.id, attendees)
                participantNames = attendees.mapNotNull { attendee -> attendee.displayName?.let { attendee.userId to it } }.toMap()
                val selected = attendees.mapTo(mutableSetOf()) { it.userId }
                if (!participantSelectionLoaded) participantIds = selected
                originalParticipantIds = selected
                val optional = attendees.filter { it.isOptional }.mapTo(mutableSetOf()) { it.userId }
                if (!participantSelectionLoaded) optionalParticipantIds = optional
                originalOptionalParticipantIds = optional
                participantSelectionLoaded = true
            }
            participantsLoaded = true
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            val cached = existingEvent?.let {
                context.uiDeps().eventRepository().cachedParticipantSelection(it.id)
            }
            if (cached != null) {
                participantIds = cached.participantIds
                optionalParticipantIds = cached.optionalParticipantIds
                originalParticipantIds = cached.participantIds
                originalOptionalParticipantIds = cached.optionalParticipantIds
                participantSelectionLoaded = true
                participantsLoaded = true
                optionsAreCached = true
            } else {
                // No saved roster: the other fields stay editable, attendees need one online load.
                participantError = resources.getString(
                    if (failure is java.io.IOException) R.string.event_editor_participants_offline
                    else userFacingErrorResource(failure),
                )
            }
        } finally {
            loadingParticipants = false
        }
    }
    LaunchedEffect(existingEvent?.id) { loadParticipants() }
    LaunchedEffect(selectedCalendar?.id, currentUserId) {
        invitees = emptyList()
        inviteesLoaded = false
        val calendar = selectedCalendar ?: return@LaunchedEffect
        loadingInvitees = true
        try {
            val result = context.uiDeps().calendarOptionsRepository().invitees(calendar.id)
            val loadedInvitees = result.values
            optionsAreCached = optionsAreCached || result.isCached
            invitees = loadedInvitees
            if (existingEvent == null) {
                val eligibleIds = loadedInvitees.mapTo(mutableSetOf()) { it.id }
                if (participantSelectionTouched) {
                    if (participantIds.any { it !in eligibleIds }) assignmentNotice = resources.getString(R.string.event_editor_participants_removed_notice)
                    participantIds = participantIds.intersect(eligibleIds)
                    optionalParticipantIds = optionalParticipantIds.intersect(eligibleIds)
                } else {
                    val selected = com.timeleaf.ui.shared.defaultCalendarParticipantIds(
                        calendar.defaultEventAssignment, calendar.groupId != null, currentUserId, loadedInvitees,
                    ).toSet()
                    participantIds = selected
                    optionalParticipantIds = emptySet()
                }
            }
            inviteesLoaded = true
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            participantError = resources.getString(userFacingErrorResource(failure))
        }
        finally { loadingInvitees = false }
    }

    var title by formState.title
    var location by formState.location
    var url by formState.url
    var description by formState.description
    var schedule by formState.schedule
    var rangeInvalidNotice by formState.rangeInvalidNotice
    var pinned by formState.pinned
    var reminderOffsets by formState.reminderOffsets
    var reminderMode by formState.reminderMode
    var reminderTime by formState.reminderTime
    var reminderRepeatMinutes by formState.reminderRepeatMinutes
    var useCustomColor by formState.useCustomColor
    var labelColor by formState.labelColor
    val startDate = schedule.startDate
    val startTime = schedule.startTime
    val endDate = schedule.endDate
    val endTime = schedule.endTime
    val allDay = schedule.allDay
    LaunchedEffect(visible, sharedDraft?.title, sharedDraft?.description) {
        if (visible && !isEdit && sharedDraft != null) {
            title = sharedDraft.title
            description = sharedDraft.description
        }
    }
    LaunchedEffect(visible) {
        if (visible && !isEdit && sharedDraft != null && !sharedDraft.eventFormInitialized) {
            schedule = schedule.selectStartDate(sharedDraft.eventDate ?: initialDate, zone)
            sharedDraft.eventDate = schedule.startDate
            sharedDraft.eventFormInitialized = true
        }
    }
    LaunchedEffect(startDate, visible) {
        if (visible && !isEdit && sharedDraft != null) sharedDraft.eventDate = startDate
    }
    val isRecurringEdit = isEdit && (existingEvent.recurrenceRule != null || existingEvent.parentEventId != null)
    val isOverride = isEdit && existingEvent.parentEventId != null
    var recurrenceMode by formState.recurrenceMode
    var recurrenceInterval by formState.recurrenceInterval
    var recurrenceEndKind by formState.recurrenceEndKind
    var recurrenceUntilDate by formState.recurrenceUntilDate
    var recurrenceCount by formState.recurrenceCount
    var weeklyDays by formState.weeklyDays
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
                res = resources,
                mode = recurrenceMode,
                interval = recurrenceInterval,
                weeklyDays = weeklyDays.toList(),
                startDate = startDate,
                locale = locale,
                endKind = recurrenceEndKind,
                untilDate = recurrenceUntilDate,
                count = recurrenceCount,
                dateFormatter = shortDateFmt,
            )
        }
    }
    var queuedAttachmentUris by formState.queuedAttachmentUris

    val pickAttachmentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val existing = queuedAttachmentUris.toSet()
        queuedAttachmentUris = queuedAttachmentUris + uris.filterNot { it in existing }
    }

    var attendeesExpanded by formState.attendeesExpanded
    var locationVisible by formState.locationVisible
    var urlVisible by formState.urlVisible
    var descriptionVisible by formState.descriptionVisible
    var recurrenceVisible by formState.recurrenceVisible
    var filesVisible by formState.filesVisible
    var remindersVisible by formState.remindersVisible
    var colorVisible by formState.colorVisible
    LaunchedEffect(visible, sharedDraft?.description) {
        if (visible && !isEdit && !sharedDraft?.description.isNullOrEmpty()) descriptionVisible = true
    }

    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var duplicating by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var showRestoreDialog by formState.showRestoreDialog
    var actionNotice by formState.actionNotice
    var uploadingAttachments by remember { mutableStateOf(false) }
    var saveError by formState.saveError
    var confirmDelete by formState.confirmDelete
    var scopeDialog by formState.scopeDialog
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val isDirty = title != existingEvent?.title.orEmpty() ||
        location != existingEvent?.location.orEmpty() ||
        url != existingEvent?.url.orEmpty() ||
        description != existingEvent?.description.orEmpty() ||
        schedule != initialSchedule ||
        pinned != (existingEvent?.pinned ?: false) ||
        reminderOffsets != existingEvent?.reminderOffsets?.toSet().orEmpty() ||
        isEventLabelColorDirty(useCustomColor, labelColor, existingEvent?.labelColor) ||
        selectedCalendarId != null && existingEvent != null && selectedCalendarId != existingEvent.calendarId ||
        participantIds != existingEvent?.participantIds?.toSet().orEmpty() && (existingEvent != null || participantSelectionTouched) ||
        optionalParticipantIds != originalOptionalParticipantIds && (existingEvent != null || participantSelectionTouched) ||
        recurrenceRule != existingEvent?.recurrenceRule ||
        queuedAttachmentUris.isNotEmpty()
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        if (visible) {
            unsavedChangesGuard.register(
                isDirty = isDirty,
                saving = saving || deleting || duplicating || restoring || uploadingAttachments,
                discard = onDismiss,
            )
        }
    }
    DisposableEffect(unsavedChangesGuard, existingEvent?.id, visible) {
        onDispose { if (visible) unsavedChangesGuard.unregister() }
    }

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
            } ?: throw IllegalStateException(resources.getString(R.string.event_editor_attachment_read_failed, fileName))
            val part = MultipartBody.Part.createFormData(
                "file",
                fileName,
                bytes.toRequestBody(mimeType.toMediaTypeOrNull()),
            )
            val res = context.uiDeps().api().uploadEventAttachment(eventId, part)
            if (res.error != null) {
                throw IllegalStateException(
                    resources.getString(
                        R.string.event_editor_attachment_upload_failed,
                        fileName,
                        resources.getString(apiErrorMessageResource(res.error.code)),
                    ),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val (result, defaults) = coroutineScope {
                val defaultsLoad = async { com.timeleaf.ui.shared.loadDefaultCalendarIds(context) }
                withContext(Dispatchers.IO) { context.uiDeps().calendarOptionsRepository().calendars() } to
                    defaultsLoad.await()
            }
            val allCalendars = result.values
            optionsAreCached = result.isCached
            val list = if (existingEvent == null) allCalendars.filter { it.role != "reader" } else allCalendars
            currentUserId = SessionStore.userId(context)
            calendars = list
            if (selectedCalendarId == null || list.none { it.id == selectedCalendarId }) {
                val defaultCalendar = if (existingEvent != null) {
                    list.firstOrNull { it.id == existingEvent.calendarId }
                        ?: list.firstOrNull { it.id == defaults.eventCalendarId }
                        ?: list.firstOrNull { it.personalUserId == currentUserId }
                        ?: list.firstOrNull { it.isDefault }
                        ?: list.firstOrNull()
                } else {
                    list.firstOrNull { it.id == defaults.eventCalendarId }
                        ?: list.firstOrNull { it.personalUserId == currentUserId }
                        ?: list.firstOrNull { it.isDefault }
                        ?: list.firstOrNull()
                }
                selectedCalendarId = defaultCalendar?.id
            }
            if (list.isEmpty()) {
                loadError = resources.getString(
                    if (existingEvent == null) R.string.event_editor_no_editable_calendars else R.string.tasks_no_calendars_warning,
                )
            }
        } catch (e: Exception) {
            loadError = resources.getString(
                R.string.event_editor_calendars_load_error,
                resources.getString(userFacingErrorResource(e)),
            )
        }
    }
    LaunchedEffect(visible, calendars, sharedDraft?.calendarId) {
        if (visible && !isEdit && sharedDraft != null && calendars.isNotEmpty()) {
            val sharedCalendar = sharedDraft.calendarId?.let { id -> calendars.firstOrNull { it.id == id } }
            if (sharedDraft.calendarId != null && sharedCalendar == null) sharedDraft.calendarFallback = true
            val selected = sharedCalendar ?: selectedCalendar ?: calendars.firstOrNull { it.isDefault } ?: calendars.firstOrNull()
            selectedCalendarId = selected?.id
            sharedDraft.calendarId = selected?.id
        }
    }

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
            current.hour, current.minute, use24HourPicker,
        ).show()
    }

    fun occurrenceAnchorFor(scope: EventEditScope): Instant? {
        if (scope == EventEditScope.ALL || existingEvent == null) return null
        return existingEvent.occurrenceStartAt ?: existingEvent.startAt
    }

    suspend fun runSave(scopeSelection: EventEditScope?) {
        val normalizedUrl = normalizeEventUrl(url)
        val cal = selectedCalendar ?: return
        val start = schedule.startInstant
        val end = schedule.endInstant

        if (!end.isAfter(start)) {
            throw IllegalStateException(resources.getString(R.string.event_editor_end_before_start))
        }
        if (reminderMode !in setOf("inherit", "off", "custom") ||
            reminderMode == "custom" && (reminderOffsets.isEmpty() || reminderOffsets.size > 3) ||
            !Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(reminderTime)
        ) {
            throw IllegalStateException(resources.getString(R.string.event_reminder_invalid))
        }

        val effectiveScope = scopeSelection ?: EventEditScope.THIS
        val isRecurringRow = existingEvent != null &&
            (existingEvent.recurrenceRule != null || existingEvent.parentEventId != null)
        val participantsChanged = participantsLoaded &&
            participantIds.toSet() != originalParticipantIds.toSet()
        val optionalityChanged = participantsLoaded &&
            optionalParticipantIds.toSet() != originalOptionalParticipantIds.toSet()
        if (isRecurringRow && (participantsChanged || optionalityChanged) && effectiveScope != EventEditScope.ALL) {
            throw IllegalStateException(resources.getString(R.string.event_editor_participants_series_only))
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
                        labelColor = effectiveEventLabelColor(useCustomColor, labelColor),
                        recurrenceRule = recurrenceRule,
                        reminderOffsets = reminderOffsets.sorted(),
                        eventReminderDefault = EventReminderRule(
                            mode = reminderMode,
                            reminderOffsets = if (reminderMode == "custom") reminderOffsets.sorted() else emptyList(),
                            timeOfDay = reminderTime,
                            repeatMinutes = reminderRepeatMinutes,
                        ),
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
                labelColor = effectiveEventLabelColor(useCustomColor, labelColor),
                recurrenceRule = recurrenceRule,
                recurrenceUntil = RecurrenceRule.parseOrNull(recurrenceRule)?.until,
                reminderOffsets = reminderOffsets.sorted(),
                eventReminderDefault = EventReminderRule(
                    mode = reminderMode,
                    reminderOffsets = if (reminderMode == "custom") reminderOffsets.sorted() else emptyList(),
                    timeOfDay = reminderTime,
                    repeatMinutes = reminderRepeatMinutes,
                ),
                status = existingEvent.status,
                pinned = pinned,
                participantIds = participantIds.toList(),
                optionalParticipantIds = optionalParticipantIds.toList(),
                attendeeSelectionLoaded = participantsLoaded,
                attendeeGroupId = existingEvent.attendeeGroupId,
                baseValues = existingEvent.toApiValues(),
            )
            val updatedEventId = withContext(Dispatchers.IO) {
                context.uiDeps().eventRepository().updateEvent(
                    eventId = existingEvent.id,
                    draft = draft,
                    scope = effectiveScope,
                    occurrenceStart = occurrenceAnchorFor(effectiveScope),
                )
            }
            if (participantsChanged || optionalityChanged) {
                optionsAreCached = optionsAreCached || updatedEventId == null
            }
            existingEvent.id
        }

        if (queuedAttachmentUris.isNotEmpty()) {
            uploadingAttachments = true
            withContext(Dispatchers.IO) {
                uploadQueuedAttachments(savedEventId)
            }
        }
        queuedAttachmentUris = emptyList()
    }

    suspend fun runDelete(scopeSelection: EventEditScope): EventDeleteResult {
        val existing = existingEvent ?: return EventDeleteResult.SERVER_CONFIRMED
        return withContext(Dispatchers.IO) {
            context.uiDeps().eventRepository().deleteEvent(
                eventId = existing.id,
                scope = scopeSelection,
                occurrenceStart = occurrenceAnchorFor(scopeSelection),
            )
        }
    }

    suspend fun refreshEventWindow(calendarId: String, from: Instant, to: Instant) {
        withContext(Dispatchers.IO) {
            context.uiDeps().eventRepository().refresh(
                calendarIds = listOf(calendarId),
                from = from.minusSeconds(86_400),
                to = to.plusSeconds(86_400),
            )
        }
    }

    suspend fun runDuplicate() {
        val existing = existingEvent ?: return
        val response = withContext(Dispatchers.IO) { context.uiDeps().api().duplicateEvent(existing.id) }
        val created = response.data ?: run {
            response.error?.let { throw ApiFailureException(it.code) }
            throw IllegalStateException(resources.getString(R.string.common_error_generic))
        }
        refreshEventWindow(created.calendarId, Instant.parse(created.startAt), Instant.parse(created.endAt))
    }

    suspend fun runRestore(from: Instant?, to: Instant?) {
        val existing = existingEvent ?: return
        val seriesId = existing.parentEventId ?: existing.id
        val response = withContext(Dispatchers.IO) {
            context.uiDeps().api().restoreEventOccurrences(seriesId, RestoreOccurrencesRequest(from?.toString(), to?.toString()))
        }
        val restored = response.data ?: run {
            response.error?.let { throw ApiFailureException(it.code) }
            throw IllegalStateException(resources.getString(R.string.common_error_generic))
        }
        val windowStart = from ?: Instant.parse(restored.startAt)
        val windowEnd = to ?: (from ?: Instant.parse(restored.startAt)).plusSeconds(365L * 86_400)
        refreshEventWindow(restored.calendarId, windowStart, windowEnd)
    }

    EditorDialogHost(visible, embeddedInDialog, requestDismiss) {
        EventComposer(
            isEdit = isEdit,
            title = title,
            onTitleChange = {
                title = it
                sharedDraft?.title = it
            },
            saveEnabled = !saving && !deleting && !duplicating && !restoring && !uploadingAttachments &&
                (isEdit || (participantsLoaded && inviteesLoaded)) && title.isNotBlank() &&
                selectedCalendar != null && schedule.isValid,
            busy = saving || deleting || duplicating || restoring || uploadingAttachments,
            saveLabel = when {
                uploadingAttachments -> stringResource(R.string.event_editor_uploading_files)
                saving -> stringResource(R.string.tasks_saving)
                else -> stringResource(R.string.event_save)
            },
            error = saveError,
            onDismiss = requestDismiss,
            onSwitchToTask = onSwitchToTask?.let { switch -> { switch(startDate) } },
            onSave = save@{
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
                        if (!handlePermissionDenied(e)) {
                            saveError = resources.getString(
                                if (isEdit) R.string.event_editor_update_failed else R.string.event_editor_create_failed,
                                resources.getString(userFacingErrorResource(e)),
                            )
                        }
                    } finally {
                        saving = false
                        uploadingAttachments = false
                    }
                }
            },
        ) {
            loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (optionsAreCached) {
                Text(stringResource(R.string.widget_sync_cached), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (sharedDraft?.calendarFallback == true) {
                Text(stringResource(R.string.creation_calendar_changed), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            EventComposerRow(Icons.Default.CalendarToday) {
                ExposedDropdownMenuBox(
                    expanded = calendarMenuOpen,
                    onExpandedChange = { calendarMenuOpen = !calendarMenuOpen && calendars.isNotEmpty() },
                ) {
                    TextField(
                        value = selectedCalendar?.name ?: "—",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.event_calendar)) },
                        colors = eventComposerFieldColors(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenuOpen) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = calendarMenuOpen, onDismissRequest = { calendarMenuOpen = false }) {
                        calendars.forEach { cal ->
                            DropdownMenuItem(text = { Text(cal.name) }, onClick = {
                                selectedCalendarId = cal.id
                                sharedDraft?.calendarId = cal.id
                                sharedDraft?.calendarFallback = false
                                calendarMenuOpen = false
                            })
                        }
                    }
                }
            }
            HorizontalDivider()
            EventComposerSchedule(
                allDay = allDay,
                onAllDayChange = { enabled ->
                    val updated = schedule.selectAllDay(enabled, zone)
                    if (updated == null) {
                        rangeInvalidNotice = true
                    } else {
                        schedule = updated
                        rangeInvalidNotice = !updated.isValid
                    }
                },
                startDate = startDate.format(dateFmt), startTime = startTime.format(timeFmt),
                endDate = endDate.format(dateFmt), endTime = endTime.format(timeFmt),
                onStartDate = {
                    showDate(startDate) { date ->
                        schedule = schedule.selectStartDate(date, zone)
                        rangeInvalidNotice = !schedule.isValid
                    }
                },
                onStartTime = {
                    showTime(startTime) { time ->
                        schedule = schedule.selectStartTime(time, zone)
                        rangeInvalidNotice = !schedule.isValid
                    }
                },
                onEndDate = {
                    showDate(endDate) { date ->
                        val updated = schedule.selectEndDate(date, zone)
                        if (updated == null) rangeInvalidNotice = true
                        else {
                            schedule = updated
                            rangeInvalidNotice = !updated.isValid
                        }
                    }
                },
                onEndTime = {
                    showTime(endTime) { time ->
                        val updated = schedule.selectEndTime(time, zone)
                        if (updated == null) rangeInvalidNotice = true
                        else {
                            schedule = updated
                            rangeInvalidNotice = !updated.isValid
                        }
                    }
                },
            )
            if (rangeInvalidNotice || !schedule.isValid) {
                Text(stringResource(R.string.event_editor_end_before_start), color = MaterialTheme.colorScheme.error)
            }
            HorizontalDivider()
            EventComposerDisclosure(
                icon = Icons.Default.People,
                label = stringResource(R.string.event_attendees),
                summary = when {
                    loadingParticipants || loadingInvitees -> stringResource(R.string.event_editor_loading_people)
                    participantIds.isEmpty() -> stringResource(R.string.event_editor_no_attendees)
                    else -> stringResource(R.string.event_editor_attendee_summary, participantIds.size - optionalParticipantIds.size, optionalParticipantIds.size)
                },
                expanded = attendeesExpanded,
                onClick = { attendeesExpanded = !attendeesExpanded },
            )
            participantError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!participantsLoaded) {
                if (loadingParticipants) {
                    Text(stringResource(R.string.event_editor_loading_participants), style = MaterialTheme.typography.bodySmall)
                } else {
                    TextButton(onClick = { scope.launch { loadParticipants() } }) { Text(stringResource(R.string.event_editor_retry_participants)) }
                }
            }
            if (!attendeesExpanded) assignmentNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (attendeesExpanded) {
                val selectionEnabled = participantsLoaded && inviteesLoaded && !loadingInvitees
                val selectedPeople = participantIds.map { personId ->
                    personId to (participantNames[personId]
                        ?: invitees.firstOrNull { it.id == personId }?.displayName
                        ?: stringResource(R.string.event_participant))
                }.sortedWith(compareBy({ it.second.lowercase(locale) }, { it.second }, { it.first }))
                if (participantIds.isNotEmpty()) {
                    Text(
                        stringResource(R.string.event_editor_selected_people, participantIds.size),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 192.dp).verticalScroll(rememberScrollState())
                            .testTag("event_editor_selected_participants"),
                    ) {
                        selectedPeople.forEach { (personId, name) ->
                            val optionalLabel = stringResource(R.string.event_editor_person_optional, name)
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(stringResource(R.string.event_optional), style = MaterialTheme.typography.bodySmall)
                                Checkbox(
                                    modifier = Modifier.semantics { contentDescription = optionalLabel },
                                    checked = personId in optionalParticipantIds,
                                    enabled = selectionEnabled,
                                    onCheckedChange = { isOptional ->
                                        participantSelectionTouched = true
                                        optionalParticipantIds = if (isOptional) optionalParticipantIds + personId else optionalParticipantIds - personId
                                    },
                                )
                                IconButton(
                                    onClick = {
                                        participantSelectionTouched = true
                                        participantIds = participantIds - personId
                                        optionalParticipantIds = optionalParticipantIds - personId
                                    },
                                    enabled = selectionEnabled,
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.event_invitee_remove, name))
                                }
                            }
                        }
                    }
                } else {
                    Text(stringResource(R.string.event_editor_no_attendees_hint), style = MaterialTheme.typography.bodySmall)
                }
                assignmentNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(enabled = selectionEnabled, onClick = {
                        participantSelectionTouched = true
                        participantIds = invitees.mapTo(mutableSetOf()) { it.id }
                        optionalParticipantIds = emptySet()
                    }) {
                        Text(stringResource(if (selectedCalendar?.groupId != null) R.string.event_editor_add_all_group_members else R.string.event_editor_add_all_calendar_members))
                    }
                    TextButton(enabled = selectionEnabled, onClick = {
                        participantSelectionTouched = true
                        participantIds = emptySet()
                        optionalParticipantIds = emptySet()
                    }) {
                        Text(stringResource(R.string.event_editor_no_attendees))
                    }
                }
                TextField(
                    colors = eventComposerFieldColors(),
                    value = participantSearch,
                    onValueChange = { participantSearch = it },
                    label = { Text(stringResource(R.string.event_editor_find_people)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (loadingInvitees) Text(stringResource(R.string.event_editor_loading_people), style = MaterialTheme.typography.bodySmall)
                val query = participantSearch.trim()
                val matchingInvitees = invitees
                    .filter { it.displayName.contains(query, ignoreCase = true) }
                    .sortedWith(compareBy<PersonDto>(
                        { it.displayName.lowercase(locale) },
                        { it.displayName },
                        { it.id },
                    ))
                val availableInvitees = matchingInvitees.filterNot { it.id in participantIds }
                val proposedInvitees = if (query.isEmpty()) availableInvitees.take(5) else availableInvitees
                if (proposedInvitees.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState())
                            .testTag("event_editor_participant_results"),
                    ) {
                        proposedInvitees.forEach { person ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val includeLabel = stringResource(R.string.event_editor_include_person, person.displayName)
                                Checkbox(
                                    modifier = Modifier.semantics { contentDescription = includeLabel },
                                    checked = false,
                                    enabled = selectionEnabled,
                                    onCheckedChange = {
                                        participantSelectionTouched = true
                                        participantIds = participantIds + person.id
                                        optionalParticipantIds = optionalParticipantIds - person.id
                                    },
                                )
                                Text(
                                    person.displayName,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else if (!loadingInvitees) {
                    Text(
                        stringResource(
                            if (matchingInvitees.isNotEmpty()) R.string.event_editor_all_matches_selected
                            else R.string.event_invite_empty,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            HorizontalDivider()
            EventComposerRow(Icons.Default.PushPin) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    val pinLabel = stringResource(R.string.event_editor_pin)
                    Text(pinLabel, modifier = Modifier.weight(1f))
                    Switch(checked = pinned, onCheckedChange = { pinned = it },
                        modifier = Modifier.semantics { contentDescription = pinLabel })
                }
            }
            EventComposerDetails(
                locationVisible, urlVisible, descriptionVisible, recurrenceVisible, filesVisible,
                onLocation = { locationVisible = true }, onUrl = { urlVisible = true },
                onDescription = { descriptionVisible = true }, onRecurrence = { recurrenceVisible = true },
                onFiles = { filesVisible = true },
                remindersVisible = remindersVisible, colorVisible = colorVisible,
                onReminders = { remindersVisible = true }, onColor = { colorVisible = true; useCustomColor = true },
            )
            if (remindersVisible) EventComposerRow(Icons.Default.Notifications) {
                Text(stringResource(R.string.event_reminders), style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp))
                Text(stringResource(R.string.event_editor_reminders_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        modifier = Modifier.heightIn(min = 48.dp),
                        selected = reminderMode == "inherit",
                        onClick = { reminderMode = "inherit" },
                        label = { Text(stringResource(R.string.reminder_inherit)) },
                    )
                    FilterChip(
                        modifier = Modifier.heightIn(min = 48.dp),
                        selected = reminderMode == "off",
                        onClick = { reminderMode = "off" },
                        label = { Text(stringResource(R.string.reminder_off)) },
                    )
                    FilterChip(
                        modifier = Modifier.heightIn(min = 48.dp),
                        selected = reminderMode == "custom",
                        onClick = {
                            reminderMode = "custom"
                            if (reminderOffsets.isEmpty()) reminderOffsets = setOf(1440)
                        },
                        label = { Text(stringResource(R.string.reminder_custom)) },
                    )
                }
                if (reminderMode == "custom") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EVENT_REMINDER_OPTIONS.forEach { minutes ->
                        val selected = minutes in reminderOffsets
                        val limitReached = reminderOffsets.size >= 3 && !selected
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = selected,
                            enabled = !limitReached,
                            onClick = {
                                reminderOffsets = if (selected) reminderOffsets - minutes
                                else reminderOffsets + minutes
                            },
                            label = { Text(reminderOffsetLabel(resources, minutes)) },
                        )
                    }
                    }
                    if (reminderOffsets.size >= 3) {
                        Text(stringResource(R.string.event_reminder_offset_limit), style = MaterialTheme.typography.bodySmall)
                    }
                    if (reminderOffsets.isEmpty()) {
                        Text(stringResource(R.string.event_reminder_custom_requires_offset),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = reminderTime,
                        onValueChange = { reminderTime = it },
                        label = { Text(stringResource(R.string.reminder_time)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null, 60, 1440, 10080).forEach { repeat ->
                            val label = when (repeat) {
                                null -> stringResource(R.string.reminder_once)
                                60 -> stringResource(R.string.reminder_hourly)
                                1440 -> stringResource(R.string.reminder_daily)
                                else -> stringResource(R.string.reminder_weekly)
                            }
                            FilterChip(
                                modifier = Modifier.heightIn(min = 48.dp),
                                selected = reminderRepeatMinutes == repeat,
                                onClick = { reminderRepeatMinutes = repeat },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            if (colorVisible) EventComposerRow(Icons.Default.Palette) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    val colorLabel = stringResource(R.string.event_editor_custom_color)
                    Column(Modifier.weight(1f)) {
                        Text(colorLabel)
                        Text(stringResource(R.string.event_editor_custom_color_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = useCustomColor, onCheckedChange = {
                        useCustomColor = it
                        if (!it) showLabelColorPicker = false
                    },
                        modifier = Modifier.semantics { contentDescription = colorLabel })
                }
                if (useCustomColor) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EVENT_LABEL_COLORS.forEach { hex ->
                            val swatch = parsePickerHex(hex) ?: MaterialTheme.colorScheme.primary
                            val isSelected = hex.equals(labelColor.take(7), ignoreCase = true)
                            val swatchLabel = stringResource(R.string.event_editor_color_swatch, hex)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    )
                                    .clickable(role = Role.RadioButton) { labelColor = withPickerAlpha(hex, labelColor) }
                                    .semantics { contentDescription = swatchLabel; selected = isSelected },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                            }
                        }
                    }
                    OutlinedButton(onClick = { showLabelColorPicker = true }) {
                        Icon(Icons.Default.Palette, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.color_picker_open))
                    }
                    if (showLabelColorPicker) {
                        ColorPickerDialog(
                            value = labelColor,
                            presets = EVENT_LABEL_COLORS,
                            onDismiss = { showLabelColorPicker = false },
                            onApply = {
                                labelColor = it
                                showLabelColorPicker = false
                            },
                        )
                    }
                }
            }
            if (locationVisible) EventComposerRow(Icons.Default.LocationOn) {
                TextField(value = location, onValueChange = { location = it }, label = { Text(stringResource(R.string.event_location)) },
                    colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (urlVisible) EventComposerRow(Icons.Default.Link) {
                TextField(value = url, onValueChange = { url = it }, label = { Text(stringResource(R.string.event_url)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                    colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (descriptionVisible) EventComposerRow(Icons.AutoMirrored.Filled.Notes) {
                TextField(value = description, onValueChange = {
                    description = it
                    sharedDraft?.description = it
                }, label = { Text(stringResource(R.string.event_description)) },
                    minLines = 2, colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (recurrenceVisible) EventComposerRow(Icons.Default.Repeat) {
                ExposedDropdownMenuBox(
                    expanded = recurrenceMenuOpen,
                    onExpandedChange = { recurrenceMenuOpen = !recurrenceMenuOpen },
                ) {
                    TextField(
                        colors = eventComposerFieldColors(),
                        value = stringResource(recurrenceMode.labelRes),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.event_recurrence)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = recurrenceMenuOpen) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = recurrenceMenuOpen,
                        onDismissRequest = { recurrenceMenuOpen = false },
                    ) {
                        RecurrenceMode.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(stringResource(option.labelRes)) },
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
                        text = stringResource(if (isOverride) R.string.event_editor_single_override else R.string.event_editor_part_of_series),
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
                                stringResource(
                                    when (recurrenceMode) {
                                        RecurrenceMode.DAILY -> R.string.event_editor_interval_days
                                        RecurrenceMode.WEEKLY -> R.string.event_editor_interval_weeks
                                        RecurrenceMode.MONTHLY -> R.string.event_editor_interval_months
                                        RecurrenceMode.YEARLY -> R.string.event_editor_interval_years
                                        RecurrenceMode.NONE -> R.string.event_editor_interval_generic
                                    }
                                )
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (recurrenceMode == RecurrenceMode.WEEKLY) {
                    Text(stringResource(R.string.event_editor_repeat_on), style = MaterialTheme.typography.labelMedium)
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
                                        if (weeklyDays.size > 1) weeklyDays = weeklyDays - day
                                    } else {
                                        weeklyDays = (weeklyDays + day).sortedBy { it.ordinal }
                                    }
                                },
                                label = {
                                    Text(day.javaDay.getDisplayName(TextStyle.SHORT, locale))
                                },
                            )
                        }
                    }
                }

                if (recurrenceMode == RecurrenceMode.MONTHLY) {
                    Text(
                        text = recurrenceSummary(
                            res = resources,
                            mode = RecurrenceMode.MONTHLY,
                            interval = recurrenceInterval,
                            weeklyDays = weeklyDays,
                            startDate = startDate,
                            locale = locale,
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
                            res = resources,
                            mode = RecurrenceMode.YEARLY,
                            interval = recurrenceInterval,
                            weeklyDays = weeklyDays,
                            startDate = startDate,
                            locale = locale,
                            endKind = RecurrenceEndKind.NEVER,
                            untilDate = null,
                            count = 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (recurrenceMode != RecurrenceMode.NONE) {
                    Text(stringResource(R.string.event_editor_ends), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.NEVER,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.NEVER },
                            label = { Text(stringResource(R.string.event_editor_ends_never)) },
                        )
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.ON,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.ON },
                            label = { Text(stringResource(R.string.event_editor_ends_on)) },
                        )
                        FilterChip(
                            modifier = Modifier.heightIn(min = 48.dp),
                            selected = recurrenceEndKind == RecurrenceEndKind.AFTER,
                            onClick = { recurrenceEndKind = RecurrenceEndKind.AFTER },
                            label = { Text(stringResource(R.string.event_editor_ends_after)) },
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
                                recurrenceUntilDate?.format(dateFmt)
                                    ?: stringResource(R.string.event_editor_select_end_date)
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
                            label = { Text(stringResource(R.string.event_editor_occurrences)) },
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
                    Text(stringResource(R.string.event_editor_attachments), style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (queuedAttachmentUris.isEmpty()) {
                            stringResource(R.string.event_editor_no_files_selected)
                        } else {
                            pluralStringResource(R.plurals.event_editor_files_selected, queuedAttachmentUris.size, queuedAttachmentUris.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        onClick = { pickAttachmentsLauncher.launch(arrayOf("*/*")) },
                        enabled = !saving && !deleting && !uploadingAttachments,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.event_editor_add_file))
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
                                val removeLabel = stringResource(R.string.event_editor_remove_attachment, displayNameFor(uri))
                                TextButton(onClick = { queuedAttachmentUris = queuedAttachmentUris - uri },
                                    modifier = Modifier.semantics { contentDescription = removeLabel }) {
                                    Text(stringResource(R.string.member_action_remove))
                                }
                            }
                        }
                    }
                }

            }
            if (isEdit) {
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                Text(stringResource(R.string.event_editor_more_actions), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                actionNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                if (isRecurringEdit) {
                    Text(stringResource(R.string.event_editor_series_restore_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        enabled = !saving && !deleting && !duplicating && !restoring,
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                            duplicating = true
                            saveError = null
                            actionNotice = null
                            scope.launch {
                                try {
                                    runDuplicate()
                                    actionNotice = resources.getString(R.string.event_editor_duplicated)
                                    onSaved()
                                } catch (e: Exception) {
                                    if (e is EventTargetDeletedException) {
                                        Toast.makeText(context, R.string.event_editor_target_deleted, Toast.LENGTH_LONG).show()
                                        onSaved()
                                    } else if (!handlePermissionDenied(e)) {
                                        saveError = resources.getString(R.string.event_editor_duplicate_failed, resources.getString(userFacingErrorResource(e)))
                                    }
                                } finally {
                                    duplicating = false
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (duplicating) R.string.event_editor_duplicating else R.string.event_editor_duplicate))
                    }
                    if (isRecurringEdit) {
                        OutlinedButton(
                            enabled = !saving && !deleting && !duplicating && !restoring,
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = { showRestoreDialog = true },
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (restoring) R.string.event_editor_restoring else R.string.event_editor_restore_occurrences))
                        }
                    }
                    TextButton(
                        enabled = !saving && !deleting && !duplicating && !restoring,
                        modifier = Modifier.heightIn(min = 48.dp),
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
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (deleting) R.string.tasks_deleting else R.string.event_delete))
                    }
                }
            }

        }
    }

    if (confirmDelete && existingEvent != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.event_editor_delete_title)) },
            text = { Text(stringResource(R.string.event_editor_delete_body, existingEvent.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        deleting = true
                        saveError = null
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    context.uiDeps().eventRepository().deleteEvent(existingEvent.id)
                                }
                                onDeleted?.invoke(result) ?: onSaved()
                            } catch (e: Exception) {
                                if (!handlePermissionDenied(e)) {
                                    saveError = resources.getString(R.string.event_editor_delete_failed, resources.getString(userFacingErrorResource(e)))
                                }
                            } finally {
                                deleting = false
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.tasks_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.event_cancel)) }
            },
        )
    }

    if (showRestoreDialog && existingEvent != null) {
        RestoreOccurrencesDialog(
            dateFormatter = shortDateFmt,
            initialDate = startDate,
            onCancel = { showRestoreDialog = false },
            onConfirm = { from, to ->
                showRestoreDialog = false
                restoring = true
                saveError = null
                actionNotice = null
                scope.launch {
                    try {
                        runRestore(
                            from = from?.atStartOfDay(zone)?.toInstant(),
                            to = to?.atTime(23, 59, 59)?.atZone(zone)?.toInstant(),
                        )
                        actionNotice = resources.getString(R.string.event_editor_restored)
                        onSaved()
                    } catch (e: Exception) {
                        if (!handlePermissionDenied(e)) {
                            saveError = resources.getString(R.string.event_editor_restore_failed, resources.getString(userFacingErrorResource(e)))
                        }
                    } finally {
                        restoring = false
                    }
                }
            },
            pickDate = { current, onPick -> showDate(current, onPick) },
        )
    }

    if (scopeDialog != null && existingEvent != null) {
        ScopeSelectionDialog(
            mode = scopeDialog!!,
            occurrenceLabel = startDate.format(shortDateFmt),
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
                                if (e is EventTargetDeletedException) {
                                    Toast.makeText(context, R.string.event_editor_target_deleted, Toast.LENGTH_LONG).show()
                                    onSaved()
                                } else if (!handlePermissionDenied(e)) {
                                    saveError = resources.getString(R.string.event_editor_update_failed, resources.getString(userFacingErrorResource(e)))
                                }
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
                                val result = runDelete(selectedScope)
                                onDeleted?.invoke(result) ?: onSaved()
                            } catch (e: Exception) {
                                if (!handlePermissionDenied(e)) {
                                    saveError = resources.getString(R.string.event_editor_delete_failed, resources.getString(userFacingErrorResource(e)))
                                }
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
    val title = stringResource(if (mode == ScopeDialogMode.DELETE) R.string.event_editor_scope_delete_title else R.string.event_editor_scope_save_title)

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.event_editor_scope_occurrence, occurrenceLabel), style = MaterialTheme.typography.bodySmall)
                ScopeOptionRow(
                    selected = selected == EventEditScope.THIS,
                    label = stringResource(R.string.event_editor_scope_only_this),
                    onClick = { selected = EventEditScope.THIS },
                )
                ScopeOptionRow(
                    selected = selected == EventEditScope.THIS_AND_FUTURE,
                    label = stringResource(R.string.event_editor_scope_this_and_future),
                    onClick = { selected = EventEditScope.THIS_AND_FUTURE },
                )
                ScopeOptionRow(
                    selected = selected == EventEditScope.ALL,
                    label = stringResource(R.string.event_editor_scope_complete_series),
                    onClick = { selected = EventEditScope.ALL },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text(stringResource(if (mode == ScopeDialogMode.DELETE) R.string.tasks_delete else R.string.event_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.event_cancel)) }
        },
    )
}

private enum class RestoreMode { ALL, SINGLE_DAY, RANGE }

/** Mirrors the web "Edit series" panel: bring back occurrences deleted earlier. */
@Composable
private fun RestoreOccurrencesDialog(
    dateFormatter: DateTimeFormatter,
    initialDate: LocalDate,
    onCancel: () -> Unit,
    onConfirm: (from: LocalDate?, to: LocalDate?) -> Unit,
    pickDate: (LocalDate, (LocalDate) -> Unit) -> Unit,
) {
    var mode by remember { mutableStateOf(RestoreMode.SINGLE_DAY) }
    var day by remember { mutableStateOf(initialDate) }
    var from by remember { mutableStateOf(initialDate) }
    var to by remember { mutableStateOf(initialDate.plusDays(7)) }
    val rangeInvalid = mode == RestoreMode.RANGE && from.isAfter(to)

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.event_editor_restore_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.event_editor_restore_body), style = MaterialTheme.typography.bodySmall)
                ScopeOptionRow(
                    selected = mode == RestoreMode.SINGLE_DAY,
                    label = stringResource(R.string.event_editor_restore_single_day),
                    onClick = { mode = RestoreMode.SINGLE_DAY },
                )
                if (mode == RestoreMode.SINGLE_DAY) {
                    OutlinedButton(onClick = { pickDate(day) { day = it } }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(day.format(dateFormatter))
                    }
                }
                ScopeOptionRow(
                    selected = mode == RestoreMode.RANGE,
                    label = stringResource(R.string.event_editor_restore_range),
                    onClick = { mode = RestoreMode.RANGE },
                )
                if (mode == RestoreMode.RANGE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pickDate(from) { from = it } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.tasks_due_custom_from, from.format(dateFormatter)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(onClick = { pickDate(to) { to = it } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.tasks_due_custom_to, to.format(dateFormatter)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (rangeInvalid) Text(stringResource(R.string.tasks_due_custom_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                ScopeOptionRow(
                    selected = mode == RestoreMode.ALL,
                    label = stringResource(R.string.event_editor_restore_all),
                    onClick = { mode = RestoreMode.ALL },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !rangeInvalid,
                onClick = {
                    when (mode) {
                        RestoreMode.ALL -> onConfirm(null, null)
                        RestoreMode.SINGLE_DAY -> onConfirm(day, day)
                        RestoreMode.RANGE -> onConfirm(from, to)
                    }
                },
            ) { Text(stringResource(R.string.event_editor_restore_action)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.event_cancel)) }
        },
    )
}

@Composable
private fun ScopeOptionRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(text = label)
    }
}
