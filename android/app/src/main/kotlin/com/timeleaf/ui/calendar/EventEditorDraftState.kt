package com.timeleaf.ui.calendar

import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import com.timeleaf.domain.model.Event
import com.timeleaf.util.RecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Stable
internal class EventEditorDraftState {
    val title = mutableStateOf("")
    val location = mutableStateOf("")
    val url = mutableStateOf("")
    val description = mutableStateOf("")
    val schedule = mutableStateOf(EventScheduleDraft.allDay(LocalDate.now(), LocalDate.now()))
    val rangeInvalidNotice = mutableStateOf(false)
    val pinned = mutableStateOf(false)
    val reminderOffsets = mutableStateOf<Set<Int>>(emptySet())
    val reminderMode = mutableStateOf("inherit")
    val reminderTime = mutableStateOf("09:00")
    val reminderRepeatMinutes = mutableStateOf<Int?>(null)
    val useCustomColor = mutableStateOf(false)
    val labelColor = mutableStateOf(EVENT_LABEL_COLORS.first())
    val selectedCalendarId = mutableStateOf<String?>(null)
    val participantIds = mutableStateOf<Set<String>>(emptySet())
    val optionalParticipantIds = mutableStateOf<Set<String>>(emptySet())
    val participantSelectionTouched = mutableStateOf(false)
    val participantSelectionLoaded = mutableStateOf(false)
    val participantSearch = mutableStateOf("")
    val recurrenceMode = mutableStateOf(RecurrenceMode.NONE)
    val recurrenceInterval = mutableIntStateOf(1)
    val recurrenceEndKind = mutableStateOf(RecurrenceEndKind.NEVER)
    val recurrenceUntilDate = mutableStateOf<LocalDate?>(null)
    val recurrenceCount = mutableIntStateOf(10)
    val weeklyDays = mutableStateOf(listOf(RecurrenceRule.Weekday.MO))
    val queuedAttachmentUris = mutableStateOf<List<Uri>>(emptyList())
    val attendeesExpanded = mutableStateOf(false)
    val locationVisible = mutableStateOf(false)
    val urlVisible = mutableStateOf(false)
    val descriptionVisible = mutableStateOf(false)
    val recurrenceVisible = mutableStateOf(false)
    val filesVisible = mutableStateOf(false)
    val remindersVisible = mutableStateOf(false)
    val colorVisible = mutableStateOf(false)
    val showRestoreDialog = mutableStateOf(false)
    val actionNotice = mutableStateOf<String?>(null)
    val saveError = mutableStateOf<String?>(null)
    val confirmDelete = mutableStateOf(false)
    val scopeDialog = mutableStateOf<ScopeDialogMode?>(null)

    companion object {
        val Saver: Saver<EventEditorDraftState, Bundle> = Saver(
            save = { state ->
                Bundle().apply {
                    putString("title", state.title.value)
                    putString("location", state.location.value)
                    putString("url", state.url.value)
                    putString("description", state.description.value)
                    state.schedule.value.let { schedule ->
                        putString("scheduleStartDate", schedule.startDate.toString())
                        putString("scheduleStartTime", schedule.startTime.toString())
                        putString("scheduleEndDate", schedule.endDate.toString())
                        putString("scheduleEndTime", schedule.endTime.toString())
                        putBoolean("scheduleAllDay", schedule.allDay)
                        putString("scheduleStartInstant", schedule.startInstant.toString())
                        putString("scheduleEndInstant", schedule.endInstant.toString())
                    }
                    putBoolean("rangeInvalidNotice", state.rangeInvalidNotice.value)
                    putBoolean("pinned", state.pinned.value)
                    putIntArray("reminderOffsets", state.reminderOffsets.value.toIntArray())
                    putString("reminderMode", state.reminderMode.value)
                    putString("reminderTime", state.reminderTime.value)
                    putInt("reminderRepeatMinutes", state.reminderRepeatMinutes.value ?: -1)
                    putBoolean("useCustomColor", state.useCustomColor.value)
                    putString("labelColor", state.labelColor.value)
                    putString("calendarId", state.selectedCalendarId.value)
                    putStringArrayList("participantIds", ArrayList(state.participantIds.value))
                    putStringArrayList("optionalParticipantIds", ArrayList(state.optionalParticipantIds.value))
                    putBoolean("participantSelectionTouched", state.participantSelectionTouched.value)
                    putBoolean("participantSelectionLoaded", state.participantSelectionLoaded.value)
                    putString("participantSearch", state.participantSearch.value)
                    putString("recurrenceMode", state.recurrenceMode.value.name)
                    putInt("recurrenceInterval", state.recurrenceInterval.intValue)
                    putString("recurrenceEndKind", state.recurrenceEndKind.value.name)
                    putString("recurrenceUntilDate", state.recurrenceUntilDate.value?.toString())
                    putInt("recurrenceCount", state.recurrenceCount.intValue)
                    putStringArrayList("weeklyDays", ArrayList(state.weeklyDays.value.map { it.name }))
                    putStringArrayList("attachmentUris", ArrayList(state.queuedAttachmentUris.value.map(Uri::toString)))
                    putBoolean("attendeesExpanded", state.attendeesExpanded.value)
                    putBoolean("locationVisible", state.locationVisible.value)
                    putBoolean("urlVisible", state.urlVisible.value)
                    putBoolean("descriptionVisible", state.descriptionVisible.value)
                    putBoolean("recurrenceVisible", state.recurrenceVisible.value)
                    putBoolean("filesVisible", state.filesVisible.value)
                    putBoolean("remindersVisible", state.remindersVisible.value)
                    putBoolean("colorVisible", state.colorVisible.value)
                    putBoolean("showRestoreDialog", state.showRestoreDialog.value)
                    putString("actionNotice", state.actionNotice.value)
                    putString("saveError", state.saveError.value)
                    putBoolean("confirmDelete", state.confirmDelete.value)
                    putString("scopeDialog", state.scopeDialog.value?.name)
                }
            },
            restore = { bundle ->
                EventEditorDraftState().apply {
                    title.value = bundle.getString("title").orEmpty()
                    location.value = bundle.getString("location").orEmpty()
                    url.value = bundle.getString("url").orEmpty()
                    description.value = bundle.getString("description").orEmpty()
                    pinned.value = bundle.getBoolean("pinned")
                    reminderOffsets.value = bundle.getIntArray("reminderOffsets")?.toSet().orEmpty()
                    reminderMode.value = bundle.getString("reminderMode") ?: "inherit"
                    reminderTime.value = bundle.getString("reminderTime") ?: "09:00"
                    reminderRepeatMinutes.value = bundle.getInt("reminderRepeatMinutes", -1).takeIf { it >= 0 }
                    useCustomColor.value = bundle.getBoolean("useCustomColor")
                    labelColor.value = bundle.getString("labelColor") ?: EVENT_LABEL_COLORS.first()
                    selectedCalendarId.value = bundle.getString("calendarId")
                    participantIds.value = bundle.getStringArrayList("participantIds")?.toSet().orEmpty()
                    optionalParticipantIds.value = bundle.getStringArrayList("optionalParticipantIds")?.toSet().orEmpty()
                    participantSelectionTouched.value = bundle.getBoolean("participantSelectionTouched")
                    participantSelectionLoaded.value = bundle.getBoolean("participantSelectionLoaded")
                    participantSearch.value = bundle.getString("participantSearch").orEmpty()
                    val scheduleStartDate = bundle.getString("scheduleStartDate")?.let(LocalDate::parse)
                    val scheduleEndDate = bundle.getString("scheduleEndDate")?.let(LocalDate::parse)
                    val scheduleStartTime = bundle.getString("scheduleStartTime")?.let(java.time.LocalTime::parse)
                    val scheduleEndTime = bundle.getString("scheduleEndTime")?.let(java.time.LocalTime::parse)
                    val scheduleStartInstant = bundle.getString("scheduleStartInstant")?.let(Instant::parse)
                    val scheduleEndInstant = bundle.getString("scheduleEndInstant")?.let(Instant::parse)
                    if (scheduleStartDate != null && scheduleEndDate != null && scheduleStartTime != null &&
                        scheduleEndTime != null && scheduleStartInstant != null && scheduleEndInstant != null
                    ) {
                        schedule.value = if (bundle.getBoolean("scheduleAllDay")) {
                            EventScheduleDraft(
                                startDate = scheduleStartDate,
                                startTime = scheduleStartTime,
                                endDate = scheduleEndDate,
                                endTime = scheduleEndTime,
                                allDay = true,
                                startInstant = scheduleStartInstant,
                                endInstant = scheduleEndInstant,
                            )
                        } else {
                            EventScheduleDraft.timed(
                                scheduleStartDate, scheduleStartTime, scheduleEndDate, scheduleEndTime,
                                scheduleStartInstant, scheduleEndInstant,
                            )
                        }
                    }
                    rangeInvalidNotice.value = bundle.getBoolean("rangeInvalidNotice")
                    recurrenceMode.value = bundle.getString("recurrenceMode")?.let(RecurrenceMode::valueOf) ?: RecurrenceMode.NONE
                    recurrenceInterval.intValue = bundle.getInt("recurrenceInterval", 1)
                    recurrenceEndKind.value = bundle.getString("recurrenceEndKind")?.let(RecurrenceEndKind::valueOf)
                        ?: RecurrenceEndKind.NEVER
                    recurrenceUntilDate.value = bundle.getString("recurrenceUntilDate")?.let(LocalDate::parse)
                    recurrenceCount.intValue = bundle.getInt("recurrenceCount", 10)
                    weeklyDays.value = bundle.getStringArrayList("weeklyDays")
                        ?.map { RecurrenceRule.Weekday.valueOf(it) }
                        ?: listOf(RecurrenceRule.Weekday.MO)
                    queuedAttachmentUris.value = bundle.getStringArrayList("attachmentUris")
                        ?.map(Uri::parse).orEmpty()
                    attendeesExpanded.value = bundle.getBoolean("attendeesExpanded")
                    locationVisible.value = bundle.getBoolean("locationVisible")
                    urlVisible.value = bundle.getBoolean("urlVisible")
                    descriptionVisible.value = bundle.getBoolean("descriptionVisible")
                    recurrenceVisible.value = bundle.getBoolean("recurrenceVisible")
                    filesVisible.value = bundle.getBoolean("filesVisible")
                    remindersVisible.value = bundle.getBoolean("remindersVisible")
                    colorVisible.value = bundle.getBoolean("colorVisible")
                    showRestoreDialog.value = bundle.getBoolean("showRestoreDialog")
                    actionNotice.value = bundle.getString("actionNotice")
                    saveError.value = bundle.getString("saveError")
                    confirmDelete.value = bundle.getBoolean("confirmDelete")
                    scopeDialog.value = bundle.getString("scopeDialog")?.let(ScopeDialogMode::valueOf)
                }
            },
        )
    }
}

internal fun createEventEditorDraftState(
    existingEvent: Event?,
    initialSchedule: EventScheduleDraft,
    sharedDraft: CreationDraftState?,
): EventEditorDraftState {
    val parsedRecurrence = RecurrenceRule.parseOrNull(existingEvent?.recurrenceRule)
    val isRecurringEdit = existingEvent != null &&
        (existingEvent.recurrenceRule != null || existingEvent.parentEventId != null)
    return EventEditorDraftState().apply {
        title.value = existingEvent?.title ?: sharedDraft?.title.orEmpty()
        location.value = existingEvent?.location.orEmpty()
        url.value = existingEvent?.url.orEmpty()
        description.value = existingEvent?.description ?: sharedDraft?.description.orEmpty()
        schedule.value = initialSchedule
        rangeInvalidNotice.value = !initialSchedule.isValid
        pinned.value = existingEvent?.pinned ?: false
        val reminderDefault = existingEvent?.eventReminderDefault
        reminderOffsets.value = reminderDefault?.reminderOffsets?.toSet().orEmpty()
        reminderMode.value = reminderDefault?.mode ?: "inherit"
        reminderTime.value = reminderDefault?.timeOfDay ?: "09:00"
        reminderRepeatMinutes.value = reminderDefault?.repeatMinutes
        useCustomColor.value = existingEvent?.labelColor != null
        labelColor.value = existingEvent?.labelColor ?: EVENT_LABEL_COLORS.first()
        selectedCalendarId.value = existingEvent?.calendarId ?: sharedDraft?.calendarId
        participantSelectionTouched.value = existingEvent != null
        recurrenceMode.value = when (parsedRecurrence?.frequency) {
            RecurrenceRule.Frequency.DAILY -> RecurrenceMode.DAILY
            RecurrenceRule.Frequency.WEEKLY -> RecurrenceMode.WEEKLY
            RecurrenceRule.Frequency.MONTHLY -> RecurrenceMode.MONTHLY
            RecurrenceRule.Frequency.YEARLY -> RecurrenceMode.YEARLY
            null -> RecurrenceMode.NONE
        }
        recurrenceInterval.intValue = parsedRecurrence?.interval ?: 1
        recurrenceEndKind.value = when {
            parsedRecurrence?.count != null -> RecurrenceEndKind.AFTER
            parsedRecurrence?.until != null -> RecurrenceEndKind.ON
            else -> RecurrenceEndKind.NEVER
        }
        recurrenceUntilDate.value = parsedRecurrence?.until?.atZone(ZoneOffset.UTC)?.toLocalDate()
        recurrenceCount.intValue = parsedRecurrence?.count ?: 10
        weeklyDays.value = parsedRecurrence?.byDay?.ifEmpty {
            listOf(RecurrenceRule.Weekday.fromJava(initialSchedule.startDate.dayOfWeek))
        } ?: listOf(RecurrenceRule.Weekday.fromJava(initialSchedule.startDate.dayOfWeek))
        locationVisible.value = !existingEvent?.location.isNullOrBlank()
        urlVisible.value = !existingEvent?.url.isNullOrBlank()
        descriptionVisible.value = !existingEvent?.description.isNullOrBlank()
        recurrenceVisible.value = isRecurringEdit
        remindersVisible.value = reminderDefault?.mode != null && reminderDefault.mode != "inherit"
        colorVisible.value = existingEvent?.labelColor != null
    }
}

internal fun effectiveEventLabelColor(useCustomColor: Boolean, labelColor: String): String? =
    labelColor.takeIf { useCustomColor }

internal fun isEventLabelColorDirty(
    useCustomColor: Boolean,
    labelColor: String,
    existingLabelColor: String?,
): Boolean = effectiveEventLabelColor(useCustomColor, labelColor) != existingLabelColor