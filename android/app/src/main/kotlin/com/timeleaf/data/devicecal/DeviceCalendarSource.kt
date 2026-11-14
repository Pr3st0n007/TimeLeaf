package com.timeleaf.data.devicecal

import java.time.Instant

/**
 * Read-only descriptor of a system calendar exposed by
 * `CalendarContract.Calendars`.
 *
 * SECURITY (T-C5): instances of this type are produced exclusively by
 * [DeviceCalendarImporter] and consumed by the calendar UI overlay. They are
 * **never** persisted in Room and **never** sent to the TimeLeaf backend.
 */
data class DeviceSystemCalendar(
    /** Stable platform identifier (`CalendarContract.Calendars._ID`). Stored as String to keep it opaque. */
    val id: String,
    val displayName: String,
    val accountName: String,
    /** ARGB color provided by the platform; may be 0 if the OEM did not assign one. */
    val color: Int,
)

/**
 * Read-only event sourced from the device calendar provider. Distinct from
 * [com.timeleaf.domain.model.Event] so that it is structurally impossible to
 * pass a device event into [com.timeleaf.data.repository.EventRepository.createEvent]
 * or any sync path.
 */
data class DeviceCalendarEvent(
    /** Provider `Events._ID`. Opaque on the wire — never echoed to the backend. */
    val eventId: Long,
    val calendarId: String,
    val title: String,
    val location: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean,
)
