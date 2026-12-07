package com.timeleaf.domain.model

import java.time.Instant

data class EventReminderRule(
    val mode: String = "inherit",
    val reminderOffsets: List<Int> = emptyList(),
    val timeOfDay: String = "09:00",
    val repeatMinutes: Int? = null,
)

data class PersonalReminderOverride(
    val mode: String,
    val reminderOffsets: List<Int> = emptyList(),
    val timeOfDay: String = "09:00",
    val repeatMinutes: Int? = null,
)

data class EffectiveEventReminder(
    val mode: String,
    val reminderOffsets: List<Int> = emptyList(),
    val timeOfDay: String = "09:00",
    val repeatMinutes: Int? = null,
    val subscriptionEnabled: Boolean = false,
    val timezone: String? = null,
)

data class Event(
    val id: String,
    val calendarId: String,
    val createdBy: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean,
    val location: String?,
    val url: String? = null,
    val labelColor: String? = null,
    val recurrenceRule: String?,
    val recurrenceUntil: Instant? = null,
    val parentEventId: String? = null,
    val recurrenceSeriesId: String? = null,
    val seriesVersion: Int? = null,
    val reminderOffsets: List<Int> = emptyList(),
    val eventReminderDefault: EventReminderRule? = null,
    val personalReminderOverride: PersonalReminderOverride? = null,
    val effectiveReminder: EffectiveEventReminder? = null,
    /** Pinned events sort first in day cells and the day sheet (T-E1). */
    val pinned: Boolean = false,
    val status: EventStatus,
    val version: Int,
    val syncedAt: Instant?,
    val isDirty: Boolean,
    /**
     * For recurring events, the start time of this specific occurrence.
     * Matches the server's `occurrence_start` query param.
     */
    val occurrenceStartAt: Instant? = null,
    val canEdit: Boolean = false,
    val visibility: String = "full",
    val participantIds: List<String> = emptyList(),
    val attendeeGroupId: String? = null,
)

enum class EventStatus { CONFIRMED, TENTATIVE, CANCELLED }

/** Edit scope passed to PATCH/DELETE /events/:id. */
enum class EventEditScope(val apiValue: String) {
    THIS("this"),
    THIS_AND_FUTURE("this_and_future"),
    ALL("all"),
}
