package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey
import com.timeleaf.domain.model.EffectiveEventReminder
import com.timeleaf.domain.model.EventReminderRule
import com.timeleaf.domain.model.PersonalReminderOverride
import java.time.Instant

@Entity(tableName = "events", indices = [Index("startAt"), Index("calendarId")])
data class EventEntity(
    @PrimaryKey val id: String,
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
    /** RFC 5545 RRULE string. */
    val recurrenceRule: String?,
    /** Optional series end derived from UNTIL; cached for range queries. */
    val recurrenceUntil: Instant? = null,
    /** Set for single-occurrence overrides spawned from a recurring series. */
    val parentEventId: String? = null,
    /** Stable identity shared by every series segment and occurrence override. */
    val recurrenceSeriesId: String? = null,
    /** Immutable recurrence slot for an override, distinct from a moved startAt. */
    val occurrenceStart: Instant? = null,
    /** Current master version for override rows. */
    val seriesVersion: Int? = null,
    /** Minute offsets at which a reminder should fire before [startAt]. */
    val reminderOffsets: List<Int> = emptyList(),
    val eventReminderDefault: EventReminderRule? = null,
    val personalReminderOverride: PersonalReminderOverride? = null,
    val effectiveReminder: EffectiveEventReminder? = null,
    /** Pinned events sort first in day cells and the day sheet (T-E1). */
    val pinned: Boolean = false,
    val status: String,
    val version: Int,
    val syncedAt: Instant?,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    /**
     * When the event is dirty and represents a recurring instance, this
     * captures the edit scope the user picked so the
     * [com.timeleaf.data.sync.MutationQueue] can forward it to the backend.
     * One of `this`, `this_and_future`, `all`.
     */
    val pendingScope: String = "this",
    /** Original occurrence date used for recurring partial-scope edits/deletes. */
    val pendingOccurrenceStart: Instant? = null,
    /** JSON object containing the pre-edit values used for field-level merging. */
    val pendingEventBaseValues: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
    val canEdit: Boolean = false,
    val visibility: String = "full",
    @ColumnInfo(defaultValue = "'[]'") val participantIds: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "'[]'") val optionalParticipantIds: List<String> = emptyList(),
    val attendeeGroupId: String? = null,
    @ColumnInfo(defaultValue = "'[]'") val filterPersonIds: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "'[]'") val recurrenceExceptions: List<String> = emptyList(),
    val attendeesLoaded: Boolean = false,
    val attendeeSyncPending: Boolean = false,
    @ColumnInfo(defaultValue = "0") val permissionBlocked: Boolean = false,
)
