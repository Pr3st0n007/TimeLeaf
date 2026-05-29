package com.timeleaf.data.devicecal

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read-only adapter over the platform [CalendarContract] provider.
 *
 * Lifecycle:
 *  * Singleton — shared between Settings (calendar list) and the calendar
 *    overlay rendering path.
 *  * Maintains an in-memory cache of the most recent event query keyed by
 *    (window, enabled-calendar-id set). [invalidate] clears it; callers must
 *    invoke it whenever the permission or the user's selection changes.
 *
 * SECURITY (T-C5): never writes to the provider, never persists to Room, and
 * never hands its output to the backend `EventRepository` / `SyncRepository`.
 */
@Singleton
open class DeviceCalendarImporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Internal cache key. */
    private data class CacheKey(val from: Instant, val to: Instant, val ids: Set<String>)

    private val cache = mutableMapOf<CacheKey, List<DeviceCalendarEvent>>()

    /** True iff [Manifest.permission.READ_CALENDAR] is currently granted. */
    open fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED

    /** Drop the in-memory cache. Call after permission or selection changes. */
    @Synchronized
    open fun invalidate() {
        cache.clear()
    }

    /**
     * Returns the system calendars visible to the app. Empty list if permission
     * is missing (callers must request it via the permission launcher first).
     */
    open fun loadCalendars(): List<DeviceSystemCalendar> {
        if (!hasPermission()) return emptyList()
        val resolver = context.contentResolver
        val cursor = resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            CALENDAR_PROJECTION,
            null,
            null,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME + " ASC",
        ) ?: return emptyList()
        return cursor.use(::mapCursorToCalendars)
    }

    /**
     * Returns device events whose `[startAt, endAt)` overlaps [window], limited
     * to [enabledCalendarIds]. Result is cached until [invalidate] is called.
     *
     * Implementation note: queries [CalendarContract.Instances] via its
     * `CONTENT_URI` so recurring events are expanded into individual instances
     * within the window.
     */
    open fun loadEvents(
        window: ClosedRange<Instant>,
        enabledCalendarIds: Set<String>,
    ): List<DeviceCalendarEvent> {
        if (!hasPermission() || enabledCalendarIds.isEmpty()) return emptyList()
        val key = CacheKey(window.start, window.endInclusive, enabledCalendarIds)
        cache[key]?.let { return it }

        val resolver = context.contentResolver
        val uri = buildInstancesUri(window.start, window.endInclusive)
        val selection = buildCalendarIdSelection(enabledCalendarIds.size)
        val selectionArgs = enabledCalendarIds.toTypedArray()
        val cursor = resolver.query(
            uri,
            INSTANCES_PROJECTION,
            selection,
            selectionArgs,
            CalendarContract.Instances.BEGIN + " ASC",
        ) ?: return emptyList()
        val events = cursor.use(::mapCursorToEvents)
        synchronized(this) { cache[key] = events }
        return events
    }

    // --- Internal helpers (testable without Android framework) ------------

    internal fun mapCursorToCalendars(cursor: Cursor): List<DeviceSystemCalendar> {
        val idx = CalendarColumns(cursor)
        val out = ArrayList<DeviceSystemCalendar>(cursor.count)
        while (cursor.moveToNext()) {
            val displayName = cursor.getStringSafe(idx.displayName) ?: continue
            out += DeviceSystemCalendar(
                id = cursor.getLong(idx.id).toString(),
                displayName = displayName,
                accountName = cursor.getStringSafe(idx.accountName).orEmpty(),
                color = if (idx.color >= 0 && !cursor.isNull(idx.color)) cursor.getInt(idx.color) else 0,
            )
        }
        return out
    }

    internal fun mapCursorToEvents(cursor: Cursor): List<DeviceCalendarEvent> {
        val idx = InstanceColumns(cursor)
        val out = ArrayList<DeviceCalendarEvent>(cursor.count)
        while (cursor.moveToNext()) {
            val begin = cursor.getLong(idx.begin)
            val end = cursor.getLong(idx.end)
            // Provider may yield zero-length anchor rows for some edge cases; skip them.
            if (end < begin) continue
            out += DeviceCalendarEvent(
                eventId = cursor.getLong(idx.eventId),
                calendarId = cursor.getLong(idx.calendarId).toString(),
                title = cursor.getStringSafe(idx.title).orEmpty(),
                location = cursor.getStringSafe(idx.location),
                startAt = Instant.ofEpochMilli(begin),
                endAt = Instant.ofEpochMilli(end),
                allDay = idx.allDay >= 0 && cursor.getInt(idx.allDay) == 1,
            )
        }
        return out
    }

    private fun buildInstancesUri(from: Instant, to: Instant): Uri =
        CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, from.toEpochMilli())
            ContentUris.appendId(this, to.toEpochMilli())
        }.build()

    private fun buildCalendarIdSelection(count: Int): String {
        val placeholders = (0 until count).joinToString(",") { "?" }
        return CalendarContract.Instances.CALENDAR_ID + " IN (" + placeholders + ")"
    }

    /** Indexed column lookup; -1 signals "absent from this cursor". */
    private class CalendarColumns(cursor: Cursor) {
        val id = cursor.getColumnIndex(CalendarContract.Calendars._ID)
        val displayName = cursor.getColumnIndex(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
        val accountName = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
        val color = cursor.getColumnIndex(CalendarContract.Calendars.CALENDAR_COLOR)
    }

    private class InstanceColumns(cursor: Cursor) {
        val eventId = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
        val calendarId = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_ID)
        val title = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
        val location = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
        val begin = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
        val end = cursor.getColumnIndex(CalendarContract.Instances.END)
        val allDay = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
    }

    private fun Cursor.getStringSafe(index: Int): String? =
        if (index < 0 || isNull(index)) null else getString(index)

    @Suppress("unused")
    private fun ignoredResolver(): ContentResolver = context.contentResolver

    companion object {
        private val CALENDAR_PROJECTION = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
        )

        private val INSTANCES_PROJECTION = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
        )
    }
}
