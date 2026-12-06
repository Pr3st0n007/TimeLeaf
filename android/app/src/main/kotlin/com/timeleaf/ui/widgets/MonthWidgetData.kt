package com.timeleaf.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.gson.Gson
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.CachedEventAttendeeEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.repository.toDomain
import com.timeleaf.data.repository.toEntity
import com.timeleaf.domain.model.Task
import com.timeleaf.util.RecurrenceRule
import com.timeleaf.util.expandTaskOccurrences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.Duration
import java.time.ZoneId
import java.time.ZoneOffset
import java.io.IOException
import java.util.concurrent.TimeUnit
import com.timeleaf.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import retrofit2.HttpException

internal const val MONTH_WIDGET_PROJECTION_VERSION = 3
private const val OFFLINE_CONNECTION_FAILURES = 3
internal const val MONTH_WIDGET_OFFLINE_DELAY_MS = 15_000L

internal enum class MonthWidgetSyncStatus { LOADING, RETRYING, FAILED }

internal data class MonthWidgetPerson(val id: String, val name: String, val userId: String? = null)

internal data class MonthWidgetEntry(
    val id: String,
    val title: String,
    val start: String,
    val end: String,
    val allDay: Boolean,
    val color: String?,
    val busy: Boolean,
    val people: String,
    val pending: Boolean,
    val pinned: Boolean = false,
    val task: Boolean = false,
    val labelColor: String? = null,
    val calendarName: String? = null,
)

internal data class MonthWidgetSnapshot(
    val owner: String,
    val month: String,
    val zone: String,
    val selectedPeople: List<String>,
    val people: List<MonthWidgetPerson>,
    val entries: List<MonthWidgetEntry>,
    val syncedAt: Long,
    // Nullable: snapshots persisted by older versions lack these fields.
    val selectedCalendars: List<String>? = emptyList(),
    val calendarNames: List<String>? = emptyList(),
    // Gson gives absent primitive fields 0: never render unversioned, broader projections.
    val projectionVersion: Int = MONTH_WIDGET_PROJECTION_VERSION,
)

internal object MonthWidgetStore {
    private val gson = Gson()
    private val mutex = Mutex()
    private fun preferences(context: Context) =
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)

    fun owner(context: Context): String? {
        if (!SessionStore.hasSession(context)) return null
        val userId = SessionStore.userId(context) ?: return null
        return SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL) + "|" + userId + "|" +
            preferences(context).getLong("generation", 0)
    }

    fun read(context: Context, widgetId: Int, month: LocalDate, zone: ZoneId = ZoneId.systemDefault()): MonthWidgetSnapshot? = runCatching {
        if (isProjectionBlocked(context, widgetId)) return null
        val snapshot = gson.fromJson(preferences(context).getString("snapshot_$widgetId", null), MonthWidgetSnapshot::class.java)
            ?: return null
        snapshot.takeIf {
            it.projectionVersion == MONTH_WIDGET_PROJECTION_VERSION &&
                it.owner == owner(context) && it.month == month.toString() &&
                ZoneId.of(it.zone).rules == zone.rules &&
                it.selectedPeople.toSet() == MonthWidgetPrefs.getPeople(context, widgetId) &&
                it.selectedCalendars.orEmpty().toSet() == MonthWidgetPrefs.getCalendars(context, widgetId)
        }
    }.getOrNull()

    fun readSelection(context: Context, widgetId: Int): MonthWidgetSnapshot? = runCatching {
        if (isProjectionBlocked(context, widgetId)) return null
        val snapshot = gson.fromJson(preferences(context).getString("snapshot_$widgetId", null), MonthWidgetSnapshot::class.java)
            ?: return null
        snapshot.takeIf {
            it.projectionVersion == MONTH_WIDGET_PROJECTION_VERSION &&
                it.owner == owner(context) &&
                it.selectedPeople.toSet() == MonthWidgetPrefs.getPeople(context, widgetId) &&
                it.selectedCalendars.orEmpty().toSet() == MonthWidgetPrefs.getCalendars(context, widgetId)
        }
    }.getOrNull()

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun clear(context: Context, widgetId: Int) {
        // Invalidate the persisted projection before a later render can read it.
        preferences(context).edit(commit = true) { remove("snapshot_$widgetId") }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun seedSelection(
        context: Context,
        widgetId: Int,
        selectedPeople: List<MonthWidgetPerson>,
        selectedCalendars: List<String>,
        selectedCalendarNames: List<String>,
        zone: ZoneId,
    ) {
        val owner = owner(context) ?: return
        val snapshot = MonthWidgetSnapshot(
            owner = owner,
            month = LocalDate.now(zone).withDayOfMonth(1).toString(),
            zone = zone.id,
            selectedPeople = selectedPeople.map { it.id },
            people = selectedPeople,
            entries = emptyList(),
            syncedAt = 0,
            selectedCalendars = selectedCalendars,
            calendarNames = selectedCalendarNames,
        )
        preferences(context).edit(commit = true) {
            putString("snapshot_$widgetId", gson.toJson(snapshot))
            remove(projectionBlockedKey(widgetId))
            remove(connectionFailuresKey(widgetId))
        }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun clearForDeletedWidget(context: Context, widgetId: Int) {
        preferences(context).edit(commit = true) {
            remove("snapshot_$widgetId")
            remove(projectionBlockedKey(widgetId))
            remove(connectionFailuresKey(widgetId))
        }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun recordConnectionFailure(context: Context, widgetId: Int, expectedVersion: Long, expectedOwner: String?) {
        synchronized(MonthWidgetPrefs) {
            if (owner(context) != expectedOwner || MonthWidgetPrefs.getSelectionVersion(context, widgetId) != expectedVersion) return
            val prefs = preferences(context)
            val failures = (prefs.getInt(connectionFailuresKey(widgetId), 0) + 1).coerceAtMost(OFFLINE_CONNECTION_FAILURES)
            prefs.edit(commit = true) { putInt(connectionFailuresKey(widgetId), failures) }
        }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun clearConnectionFailures(context: Context, widgetId: Int, expectedVersion: Long, expectedOwner: String?) {
        synchronized(MonthWidgetPrefs) {
            if (owner(context) != expectedOwner || MonthWidgetPrefs.getSelectionVersion(context, widgetId) != expectedVersion) return
            preferences(context).edit(commit = true) {
                remove(connectionFailuresKey(widgetId))
                remove("network_offline")
            }
        }
    }

    fun isOffline(context: Context, widgetId: Int): Boolean =
        preferences(context).let {
            it.getBoolean("network_offline", false) ||
                it.getInt(connectionFailuresKey(widgetId), 0) >= OFFLINE_CONNECTION_FAILURES
        }

    fun isNetworkOffline(context: Context): Boolean =
        preferences(context).getBoolean("network_offline", false)

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun noteNetworkState(context: Context, online: Boolean): Long? {
        val prefs = preferences(context)
        if (online) {
            prefs.edit(commit = true) { remove("offline_since") }
            return null
        }
        val now = SystemClock.elapsedRealtime()
        val stored = prefs.getLong("offline_since", -1L)
        val since = if (stored !in 0..now) now else stored
        if (since != stored) prefs.edit(commit = true) { putLong("offline_since", since) }
        return (MONTH_WIDGET_OFFLINE_DELAY_MS - (now - since)).coerceAtLeast(0)
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun confirmNetworkOffline(context: Context): Boolean {
        val prefs = preferences(context)
        val since = prefs.getLong("offline_since", -1L)
        val elapsed = SystemClock.elapsedRealtime() - since
        if (since < 0 || elapsed < MONTH_WIDGET_OFFLINE_DELAY_MS) return false
        prefs.edit(commit = true) { putBoolean("network_offline", true) }
        return true
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun blockProjectionAfterAuthorizationFailure(context: Context, widgetId: Int) {
        preferences(context).edit(commit = true) {
            remove("snapshot_$widgetId")
            putBoolean(projectionBlockedKey(widgetId), true)
        }
    }

    fun isProjectionBlocked(context: Context, widgetId: Int): Boolean =
        preferences(context).getBoolean(projectionBlockedKey(widgetId), false)

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun clearAll(context: Context) {
        val preferences = preferences(context)
        val nextGeneration = preferences.getLong("generation", 0) + 1
        // Persist the generation bump so a process restart cannot revive an old-session snapshot.
        preferences.edit(commit = true) {
            clear()
            putLong("generation", nextGeneration)
        }
    }

    suspend fun sync(context: Context, widgetId: Int): Boolean = mutex.withLock {
        val ownerAtStart = owner(context) ?: return false
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        val month = LocalDate.ofEpochDay(MonthWidgetDataSource.resolveWidgetState(context, widgetId).selectedEpochDay).withDayOfMonth(1)
        val zone = UserPreferencesRepository(context).prefsFlow.first().displayZone()
        val api = context.widgetDeps().api()
        val people = request(context, widgetId, version, ownerAtStart) { api.getPeople() }
        val requested = MonthWidgetPrefs.getPeople(context, widgetId)
            ?: people.filter { it.userId == SessionStore.userId(context) }.map { it.id }.toSet()
        val selected = people.filter { it.id in requested }
        val gridStart = month.minusDays((month.dayOfWeek.value - 1).toLong())
        // /events/people is an attendance query: candidateEventsForPeople counts non-declined
        // event_attendees on COALESCE(parent_event_id, id), not creators/calendar owners.
        // Its authorized result proves attendance even for busy/title or hidden rosters.
        // Do not intersect with /attendees: that endpoint may legitimately omit participants.
        // Never substitute an owned-calendar query for this people selection.
        val events = if (selected.isEmpty()) emptyList() else request(context, widgetId, version, ownerAtStart) { api.getPeopleEvents(
            selected.joinToString(",") { it.id },
            gridStart.atStartOfDay(zone).toInstant().toString(),
            gridStart.plusDays(42).atStartOfDay(zone).toInstant().toString(),
            "any",
        ) }
        val requestedCalendars = MonthWidgetPrefs.getCalendars(context, widgetId)
        val allCalendars = if (requestedCalendars.isNotEmpty() || events.any { it.visibility == "full" })
            request(context, widgetId, version, ownerAtStart) { api.getCalendars() }.filter { it.deletedAt == null } else emptyList()
        val calendars = allCalendars.associate { it.id to it.color }
        val calendarNames = allCalendars.associate { it.id to it.name }
        val attendees = mutableMapOf<String, List<EventAttendeeDto>>()
        for ((id) in events.filter { it.visibility == "full" || it.visibility == "title" }
            .distinctBy { it.id }) {
            // Optional display metadata only; this API enforces roster visibility itself.
            // Authorize via the returned event; the server resolves its parent attendance.
            // Keep results per event: sibling overrides may have different roster permissions.
            attendees[id] = request(context, widgetId, version, ownerAtStart) { api.getEventAttendees(id) }
        }
        val chosenCalendars = allCalendars.filter { it.id in requestedCalendars }
        val calendarEvents = chosenCalendars.flatMap { calendar ->
            request(context, widgetId, version, ownerAtStart) { api.getEvents(calendar.id, gridStart.atStartOfDay(zone).toInstant().toString(),
                gridStart.plusDays(42).atStartOfDay(zone).toInstant().toString()) }
        }
        // Union, not intersection. Both endpoints return per-event authorized projections;
        // calendar membership must never upgrade a busy event to a title/details entry.
        val entries = projectMonthWidgetEntries(events + calendarEvents, selected, attendees, calendars, calendarNames)
        // Read the authorized API projection, not Room's potentially stale membership cache.
        // Cache tasks even while hidden so toggling never needs a network request.
        val taskEntries = if (selected.isEmpty() && chosenCalendars.isEmpty()) emptyList() else
            projectMonthWidgetTasks(request(context, widgetId, version, ownerAtStart) { api.getTasks() }, selected.map { it.id }.toSet(),
                chosenCalendars.map { it.id }.toSet(), gridStart, zone)
        val snapshot = MonthWidgetSnapshot(ownerAtStart, month.toString(), zone.id, selected.map { it.id },
            selected.map { MonthWidgetPerson(it.id, it.displayName, it.userId) }, entries + taskEntries, System.currentTimeMillis(),
            chosenCalendars.map { it.id }, chosenCalendars.map { it.name })
        currentCoroutineContext().ensureActive()
        synchronized(this) {
            if (owner(context) != ownerAtStart || MonthWidgetPrefs.getSelectionVersion(context, widgetId) != version) return false
            if (MonthWidgetPrefs.getPeople(context, widgetId) != selected.map { it.id }.toSet() ||
                MonthWidgetPrefs.getCalendars(context, widgetId) != chosenCalendars.map { it.id }.toSet()) {
                MonthWidgetPrefs.setPeople(context, widgetId, selected.map { it.id }.toSet(), chosenCalendars.map { it.id }.toSet())
            }
            persistSnapshot(context, widgetId, snapshot)
        }
    }

    @SuppressLint("UseKtx")
    private fun persistSnapshot(context: Context, widgetId: Int, snapshot: MonthWidgetSnapshot): Boolean {
        // KTX edit returns Unit; sync must return the Boolean from commit().
        return preferences(context).edit()
            .putString("snapshot_$widgetId", gson.toJson(snapshot))
            .remove(projectionBlockedKey(widgetId))
            .remove(connectionFailuresKey(widgetId))
            .remove("network_offline")
            .commit()
    }

    private fun projectionBlockedKey(widgetId: Int) = "projection_blocked_$widgetId"
    private fun connectionFailuresKey(widgetId: Int) = "connection_failures_$widgetId"

    private suspend fun <Value> request(
        context: Context,
        widgetId: Int,
        version: Long,
        owner: String,
        call: suspend () -> ApiResponse<Value>,
    ): Value {
        val response = try {
            call()
        } catch (failure: IOException) {
            recordConnectionFailure(context, widgetId, version, owner)
            throw failure
        } catch (failure: HttpException) {
            clearConnectionFailures(context, widgetId, version, owner)
            throw failure
        }
        clearConnectionFailures(context, widgetId, version, owner)
        return response.requireData()
    }

    private fun <Value> ApiResponse<Value>.requireData(): Value {
        if (error != null) throw WidgetRequestException(error.code)
        return checkNotNull(data) { "Widget response missing" }
    }
}

internal fun projectMonthWidgetTasks(
    tasks: List<TaskDto>,
    selectedPeople: Set<String>,
    selectedCalendars: Set<String>,
    gridStart: LocalDate,
    zone: ZoneId,
): List<MonthWidgetEntry> {
    // Reuse the app's pure mappings, never read Room's membership/task cache.
    // API-completed masters are not queued offline completions: do not revive their previews.
    val activeTasks = tasks.filter { it.deletedAt == null && it.status !in setOf("done", "cancelled") }
        .map { it.toEntity().toDomain() }
    return projectMonthWidgetTaskModels(activeTasks, selectedPeople, selectedCalendars, gridStart, zone)
}

internal fun projectMonthWidgetRoomTasks(
    tasks: List<TaskEntity>,
    selectedPeople: Set<String>,
    selectedCalendars: Set<String>,
    gridStart: LocalDate,
    zone: ZoneId,
): List<MonthWidgetEntry> = projectMonthWidgetTaskModels(
    tasks.filter { !it.isDeleted && it.status !in setOf("done", "cancelled") }.map { it.toDomain() },
    selectedPeople,
    selectedCalendars,
    gridStart,
    zone,
)

private fun projectMonthWidgetTaskModels(
    activeTasks: List<Task>,
    selectedPeople: Set<String>,
    selectedCalendars: Set<String>,
    gridStart: LocalDate,
    zone: ZoneId,
): List<MonthWidgetEntry> {
    return expandTaskOccurrences(activeTasks, gridStart, gridStart.plusDays(41))
        // Expand before date filtering: the master cursor may precede the visible grid.
        // A person's tasks are their assignments; authorship alone is not assignment.
        .filter { task -> task.assigneeIds.any { it in selectedPeople } || task.calendarId in selectedCalendars }
        .mapNotNull { task ->
            val date = task.dueDate ?: return@mapNotNull null
            MonthWidgetEntry(task.id, task.title, date.atStartOfDay(zone).toInstant().toString(),
                date.plusDays(1).atStartOfDay(zone).toInstant().toString(), true, "#6B7280", false, "", task.isDirty, task = true)
        }.distinctBy { it.id to it.start }
}

internal fun projectMonthWidgetRoomEvents(
    events: List<EventEntity>,
    selectedPeople: Set<String>,
    selectedCalendars: Set<String>,
    people: List<MonthWidgetPerson>,
    calendarColors: Map<String, String>,
    from: Instant,
    to: Instant,
    calendarNames: Map<String, String> = emptyMap(),
    cachedAttendees: Map<String, List<CachedEventAttendeeEntity>> = emptyMap(),
): List<MonthWidgetEntry> {
    val overriddenStarts = events.filter { it.parentEventId != null }
        .groupBy { it.parentEventId }
        .mapValues { (_, rows) -> rows.map { it.startAt }.toSet() }

    return events.asSequence()
        .filter {
            (!it.isDeleted || it.isDirty && it.recurrenceRule != null && it.pendingScope != "all") &&
                it.status != "cancelled" && it.visibility in setOf("busy", "title", "full")
        }
        .filter { it.calendarId in selectedCalendars || it.filterPersonIds.any { id -> id in selectedPeople } }
        .flatMap { event ->
            val rule = RecurrenceRule.parseOrNull(event.recurrenceRule)
            val duration = Duration.between(event.startAt, event.endAt)
            val exceptions = event.recurrenceExceptions.mapNotNull { value ->
                runCatching { Instant.parse(value) }.getOrNull()
            }.toSet()
            val pendingException = if (event.isDeleted && event.pendingScope == "this") {
                event.pendingOccurrenceStart
            } else {
                null
            }
            val recurrenceEnd = if (event.isDeleted && event.pendingScope == "this_and_future") {
                event.pendingOccurrenceStart?.minusMillis(1) ?: event.recurrenceUntil
            } else {
                event.recurrenceUntil
            }
            val starts = if (rule == null) {
                listOf(event.startAt).filter { event.startAt < to && event.endAt >= from }
            } else {
                runCatching { rule.expand(event.startAt, from, to, ZoneOffset.UTC) }.getOrDefault(emptyList())
            }
            starts.asSequence()
                .filterNot { it in exceptions }
                .filterNot { it == pendingException }
                .filter { recurrenceEnd == null || it <= recurrenceEnd }
                .filterNot { it in overriddenStarts[event.id].orEmpty() }
                .map { start ->
                    val busy = event.visibility == "busy"
                    val matchedRoster = if (busy || event.visibility != "full") emptyList() else
                        event.filterPersonIds.filter { it in selectedPeople }.mapNotNull { id ->
                            val name = people.firstOrNull { it.id == id }?.name ?: return@mapNotNull null
                            val attendee = cachedAttendees[event.id].orEmpty().firstOrNull { it.userId == id }
                            name + if (attendee?.responseStatus == "pending") " (Offen)" else ""
                        }
                    MonthWidgetEntry(
                        id = event.id,
                        title = if (busy) "Belegt" else event.title,
                        start = start.toString(),
                        end = start.plus(duration).toString(),
                        allDay = event.allDay,
                        color = if (busy || event.visibility != "full") null
                            else calendarColors[event.calendarId],
                        busy = busy,
                        people = if (matchedRoster.size > 1) matchedRoster.joinToString(" · ") else "",
                        pending = event.isDirty ||
                            cachedAttendees[event.id].orEmpty().filter { it.userId in selectedPeople }
                                .takeIf { it.isNotEmpty() }?.all { it.responseStatus == "pending" } == true,
                        pinned = !busy && event.pinned,
                        labelColor = if (busy || event.visibility != "full") null else event.labelColor,
                        calendarName = if (event.calendarId in selectedCalendars && event.visibility == "full")
                            calendarNames[event.calendarId] else null,
                    )
                }
        }
        .distinctBy { it.id to it.start }
        .toList()
}

internal fun projectMonthWidgetEntries(
    events: List<EventDto>,
    selected: List<PersonDto>,
    attendees: Map<String, List<EventAttendeeDto>>,
    calendarColors: Map<String, String>,
    calendarNames: Map<String, String> = emptyMap(),
): List<MonthWidgetEntry> = events.asSequence()
    .filter { it.visibility in setOf("busy", "title", "full") && it.deletedAt == null && it.status != "cancelled" }
    // A people-side busy placeholder must not suppress authorized calendar details.
    // Only compare already-authorized API projections, never infer access from the calendar.
    .groupBy { it.id to Instant.parse(it.startAt) }
    .values.map { projections ->
        projections.maxBy { when (it.visibility) { "full" -> 2; "title" -> 1; else -> 0 } }
    }
    .map { event ->
        val busy = event.visibility == "busy"
        val visibleAttendees = if (busy) emptyList() else attendees[event.id].orEmpty()
            .filter { attendee -> attendee.responseStatus != "declined" && selected.any { it.id == attendee.userId } }
        val names = if (selected.size > 1) visibleAttendees.mapNotNull { attendee ->
            selected.firstOrNull { it.id == attendee.userId }?.let { person ->
                person.displayName + if (attendee.responseStatus == "pending") " (Offen)" else ""
            }
        }.joinToString(" · ") else ""
        MonthWidgetEntry(event.id, if (busy) "Belegt" else event.title,
            Instant.parse(event.startAt).toString(), Instant.parse(event.endAt).toString(), event.allDay,
            if (busy || event.visibility != "full") null else calendarColors[event.calendarId], busy, names,
            !busy && visibleAttendees.isNotEmpty() && visibleAttendees.all { it.responseStatus == "pending" },
            pinned = !busy && event.pinned,
            labelColor = if (busy || event.visibility != "full") null else event.labelColor,
            calendarName = if (event.visibility == "full") calendarNames[event.calendarId] else null)
    }.toList()

class MonthWidgetSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val widgetId = inputData.getInt("widget_id", -1)
        if (widgetId < 0) return Result.failure()
        val manager = android.appwidget.AppWidgetManager.getInstance(applicationContext)
        val provider = android.content.ComponentName(applicationContext, MonthCalendarWidget::class.java)
        if (manager.getAppWidgetInfo(widgetId)?.provider != provider) return Result.success()
        val versionAtStart = MonthWidgetPrefs.getSelectionVersion(applicationContext, widgetId)
        val ownerAtStart = MonthWidgetStore.owner(applicationContext)
        val networkOfflineAtStart = MonthWidgetStore.isNetworkOffline(applicationContext)
        return try {
            val synced = MonthWidgetStore.sync(applicationContext, widgetId)
            if (manager.getAppWidgetInfo(widgetId)?.provider != provider) {
                MonthWidgetStore.clearForDeletedWidget(applicationContext, widgetId)
                return Result.success()
            }
            val hasSession = MonthWidgetStore.owner(applicationContext) != null
            if (synced || !hasSession) {
                MonthWidgetPrefs.clearSyncStatus(applicationContext, widgetId, versionAtStart)
            } else if (MonthWidgetPrefs.getSelectionVersion(applicationContext, widgetId) == versionAtStart &&
                MonthWidgetStore.owner(applicationContext) == ownerAtStart) {
                MonthWidgetPrefs.setSyncStatus(applicationContext, widgetId, versionAtStart, MonthWidgetSyncStatus.RETRYING)
                MonthCalendarWidget.refreshSingle(applicationContext, widgetId, fetch = false)
                return Result.retry()
            }
            if (synced) MonthCalendarWidget.refreshAll(applicationContext, fetch = false)
            else MonthCalendarWidget.refreshSingle(applicationContext, widgetId, fetch = false)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val retryable = isRetryableWidgetFailure(failure)
            val isCurrentRequest = MonthWidgetPrefs.getSelectionVersion(applicationContext, widgetId) == versionAtStart &&
                MonthWidgetStore.owner(applicationContext) == ownerAtStart
            if (isCurrentRequest && ((failure is HttpException && failure.code() in listOf(401, 403, 404)) ||
                (failure is WidgetRequestException && failure.errorCode in setOf("UNAUTHORIZED", "FORBIDDEN", "RESOURCE_NOT_FOUND")))) {
                MonthWidgetStore.blockProjectionAfterAuthorizationFailure(applicationContext, widgetId)
            }
            if (isCurrentRequest) {
                MonthWidgetPrefs.setSyncStatus(applicationContext, widgetId, versionAtStart,
                    if (retryable) MonthWidgetSyncStatus.RETRYING else MonthWidgetSyncStatus.FAILED)
            }
            if (networkOfflineAtStart && !MonthWidgetStore.isNetworkOffline(applicationContext)) {
                MonthCalendarWidget.refreshAll(applicationContext, fetch = false)
            } else {
                MonthCalendarWidget.refreshSingle(applicationContext, widgetId, fetch = false)
            }
            if (retryable) Result.retry() else Result.failure()
        }
    }

    companion object {
        internal fun enqueue(context: Context, widgetId: Int) {
            WorkManager.getInstance(context).enqueueUniqueWork("month-widget-$widgetId", ExistingWorkPolicy.REPLACE,
                buildMonthWidgetSyncRequest(widgetId))
        }
    }
}

internal fun buildMonthWidgetSyncRequest(widgetId: Int, sdkInt: Int = Build.VERSION.SDK_INT) =
    OneTimeWorkRequestBuilder<MonthWidgetSyncWorker>()
        .setInputData(workDataOf("widget_id" to widgetId))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .apply {
            // Only expedited jobs with a network constraint bypass background network blocking; below API 31 they need a foreground notification.
            if (sdkInt >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        .build()

internal fun isRetryableWidgetFailure(failure: Throwable): Boolean = when (failure) {
    is IOException -> true
    is HttpException -> failure.code() == 408 || failure.code() == 429 || failure.code() in 500..599
    is WidgetRequestException -> failure.errorCode == "RATE_LIMITED"
    else -> false
}

internal class WidgetRequestException(val errorCode: String) : IllegalStateException("Widget request rejected")