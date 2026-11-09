package com.timeleaf.ui.calendar

import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import com.timeleaf.domain.model.Event
import com.timeleaf.util.RecurrenceRule
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@Stable
internal class EventEditorDraftState {
    val title = mutableStateOf("")
    val location = mutableStateOf("")
    val url = mutableStateOf("")
    val description = mutableStateOf("")
    val allDay = mutableStateOf(false)
    val pinned = mutableStateOf(false)
    val reminderOffsets = mutableStateOf<Set<Int>>(emptySet())
    val useCustomColor = mutableStateOf(false)
    val labelColor = mutableStateOf(EVENT_LABEL_COLORS.first())
    val selectedCalendarId = mutableStateOf<String?>(null)
    val participantIds = mutableStateOf<Set<String>>(emptySet())
    val optionalParticipantIds = mutableStateOf<Set<String>>(emptySet())
    val participantSelectionTouched = mutableStateOf(false)
    val participantSelectionLoaded = mutableStateOf(false)
    val participantSearch = mutableStateOf("")
    val startDate = mutableStateOf(LocalDate.now())
    val startTime = mutableStateOf(LocalTime.NOON)
    val endDate = mutableStateOf(LocalDate.now())
    val endTime = mutableStateOf(LocalTime.NOON.plusHours(1))
    val recurrenceMode = mutableStateOf(RecurrenceMode.NONE)
    val recurrenceInterval = mutableStateOf(1)
    val recurrenceEndKind = mutableStateOf(RecurrenceEndKind.NEVER)
    val recurrenceUntilDate = mutableStateOf<LocalDate?>(null)
    val recurrenceCount = mutableStateOf(10)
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
                    putBoolean("allDay", state.allDay.value)
                    putBoolean("pinned", state.pinned.value)
                    putIntArray("reminderOffsets", state.reminderOffsets.value.toIntArray())
                    putBoolean("useCustomColor", state.useCustomColor.value)
                    putString("labelColor", state.labelColor.value)
                    putString("calendarId", state.selectedCalendarId.value)
                    putStringArrayList("participantIds", ArrayList(state.participantIds.value))
                    putStringArrayList("optionalParticipantIds", ArrayList(state.optionalParticipantIds.value))
                    putBoolean("participantSelectionTouched", state.participantSelectionTouched.value)
                    putBoolean("participantSelectionLoaded", state.participantSelectionLoaded.value)
                    putString("participantSearch", state.participantSearch.value)
                    putString("startDate", state.startDate.value.toString())
                    putString("startTime", state.startTime.value.toString())
                    putString("endDate", state.endDate.value.toString())
                    putString("endTime", state.endTime.value.toString())
                    putString("recurrenceMode", state.recurrenceMode.value.name)
                    putInt("recurrenceInterval", state.recurrenceInterval.value)
                    putString("recurrenceEndKind", state.recurrenceEndKind.value.name)
                    putString("recurrenceUntilDate", state.recurrenceUntilDate.value?.toString())
                    putInt("recurrenceCount", state.recurrenceCount.value)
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
                    allDay.value = bundle.getBoolean("allDay")
                    pinned.value = bundle.getBoolean("pinned")
                    reminderOffsets.value = bundle.getIntArray("reminderOffsets")?.toSet().orEmpty()
                    useCustomColor.value = bundle.getBoolean("useCustomColor")
                    labelColor.value = bundle.getString("labelColor") ?: EVENT_LABEL_COLORS.first()
                    selectedCalendarId.value = bundle.getString("calendarId")
                    participantIds.value = bundle.getStringArrayList("participantIds")?.toSet().orEmpty()
                    optionalParticipantIds.value = bundle.getStringArrayList("optionalParticipantIds")?.toSet().orEmpty()
                    participantSelectionTouched.value = bundle.getBoolean("participantSelectionTouched")
                    participantSelectionLoaded.value = bundle.getBoolean("participantSelectionLoaded")
                    participantSearch.value = bundle.getString("participantSearch").orEmpty()
                    startDate.value = bundle.getString("startDate")?.let(LocalDate::parse) ?: startDate.value
                    startTime.value = bundle.getString("startTime")?.let(LocalTime::parse) ?: startTime.value
                    endDate.value = bundle.getString("endDate")?.let(LocalDate::parse) ?: endDate.value
                    endTime.value = bundle.getString("endTime")?.let(LocalTime::parse) ?: endTime.value
                    recurrenceMode.value = bundle.getString("recurrenceMode")?.let(RecurrenceMode::valueOf) ?: RecurrenceMode.NONE
                    recurrenceInterval.value = bundle.getInt("recurrenceInterval", 1)
                    recurrenceEndKind.value = bundle.getString("recurrenceEndKind")?.let(RecurrenceEndKind::valueOf)
                        ?: RecurrenceEndKind.NEVER
                    recurrenceUntilDate.value = bundle.getString("recurrenceUntilDate")?.let(LocalDate::parse)
                    recurrenceCount.value = bundle.getInt("recurrenceCount", 10)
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
    initialStartDate: LocalDate,
    initialStartTime: LocalTime,
    initialEndDate: LocalDate,
    initialEndTime: LocalTime,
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
        allDay.value = existingEvent?.allDay ?: false
        pinned.value = existingEvent?.pinned ?: false
        reminderOffsets.value = existingEvent?.reminderOffsets?.toSet().orEmpty()
        useCustomColor.value = existingEvent?.labelColor != null
        labelColor.value = existingEvent?.labelColor ?: EVENT_LABEL_COLORS.first()
        selectedCalendarId.value = existingEvent?.calendarId ?: sharedDraft?.calendarId
        participantSelectionTouched.value = existingEvent != null
        startDate.value = initialStartDate
        startTime.value = initialStartTime
        endDate.value = initialEndDate
        endTime.value = initialEndTime
        recurrenceMode.value = when (parsedRecurrence?.frequency) {
            RecurrenceRule.Frequency.DAILY -> RecurrenceMode.DAILY
            RecurrenceRule.Frequency.WEEKLY -> RecurrenceMode.WEEKLY
            RecurrenceRule.Frequency.MONTHLY -> RecurrenceMode.MONTHLY
            RecurrenceRule.Frequency.YEARLY -> RecurrenceMode.YEARLY
            null -> RecurrenceMode.NONE
        }
        recurrenceInterval.value = parsedRecurrence?.interval ?: 1
        recurrenceEndKind.value = when {
            parsedRecurrence?.count != null -> RecurrenceEndKind.AFTER
            parsedRecurrence?.until != null -> RecurrenceEndKind.ON
            else -> RecurrenceEndKind.NEVER
        }
        recurrenceUntilDate.value = parsedRecurrence?.until?.atZone(ZoneOffset.UTC)?.toLocalDate()
        recurrenceCount.value = parsedRecurrence?.count ?: 10
        weeklyDays.value = parsedRecurrence?.byDay?.ifEmpty {
            listOf(RecurrenceRule.Weekday.fromJava(initialStartDate.dayOfWeek))
        } ?: listOf(RecurrenceRule.Weekday.fromJava(initialStartDate.dayOfWeek))
        locationVisible.value = !existingEvent?.location.isNullOrBlank()
        urlVisible.value = !existingEvent?.url.isNullOrBlank()
        descriptionVisible.value = !existingEvent?.description.isNullOrBlank()
        recurrenceVisible.value = isRecurringEdit
        remindersVisible.value = !existingEvent?.reminderOffsets.isNullOrEmpty()
        colorVisible.value = existingEvent?.labelColor != null
    }
}