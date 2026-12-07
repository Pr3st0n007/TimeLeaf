package com.timeleaf.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.requireEventSnapshot
import com.timeleaf.domain.model.EffectiveEventReminder
import com.timeleaf.domain.model.EventReminderRule
import com.timeleaf.domain.model.PersonalReminderOverride
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.sync.SseRemoteSink
import com.timeleaf.data.sync.SyncWorker
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.normalizeApiLocalDate
import com.timeleaf.util.RecurrenceRule
import dagger.hilt.android.qualifiers.ApplicationContext
import com.google.gson.Gson
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the on-device representation of the shared TimeLeaf state. Combines:
 *  - background WorkManager scheduling for the 15-minute fallback sync,
 *  - cursor-based incremental pulls via `/api/v1/sync/changes`,
 *  - real-time SSE upserts dispatched from [com.timeleaf.data.sync.SseSyncClient].
 */
@Singleton
class SyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TimeLeafApi,
    private val db: TimeLeafDatabase,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val calendarDao: CalendarDao,
    private val notificationDao: NotificationDao,
    private val reminderScheduler: ReminderScheduler,
    private val commentsRepository: CommentsRepository,
    private val reactionsRepository: ReactionsRepository,
    private val notificationRepository: NotificationRepository,
    private val offlineCollaborationRepository: OfflineCollaborationRepository? = null,
    private val mutationQueue: MutationQueue? = null,
) : SseRemoteSink {
    private val gson = Gson()
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val localStateMutex = Mutex()

    /**
     * Remote task rows must not land while a local create awaits its server reply:
     * the server row has a different id and would show next to the local one.
     */
    private suspend fun <T> awaitingTaskCreates(block: suspend () -> T): T =
        mutationQueue?.withTaskMutation(block) ?: block()

    fun schedulePeriodicSync() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            SyncWorker.periodicRequest(),
        )
    }

    fun cancelSync() {
        WorkManager.getInstance(context).cancelUniqueWork(SyncWorker.WORK_NAME)
        WorkManager.getInstance(context).cancelAllWorkByTag(SyncWorker.TAG)
    }

    /**
     * Clears all local persisted/singleton sync state when the backend base URL changes.
     * This prevents data from one environment from leaking into another in the UI.
     */
    suspend fun resetLocalStateForEnvironmentSwitch() {
        ConflictSessionBoundary.invalidate()
        localStateMutex.withLock {
            withContext(Dispatchers.IO) {
                // Alarms and tray notifications of this account must not outlive its data.
                runCatching { reminderScheduler.cancelAll() }
                db.clearAllTables()
                prefs.edit { clear() }
            }
        }
        commentsRepository.clearAll()
        reactionsRepository.clearAll()
    }

    /**
     * Fetch tasks modified after [updatedAfter] from the server and upsert
     * them into the local DB. Local dirty rows are skipped to avoid clobbering
     * pending offline edits.
     */
    suspend fun pullTasks(updatedAfter: Instant? = null) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val cutoff = updatedAfter ?: Instant.EPOCH
        val response = api.getChanges(cutoff.toString())
        val changes = response.data ?: return

        localStateMutex.withLock {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            val now = Instant.now()

            // Remove tasks deleted on the server (deleted_at set). Skip dirty rows
            // so pending offline edits are not clobbered.
            val entities = awaitingTaskCreates {
                changes.tasks
                    .filter { it.deletedAt != null }
                    .forEach { taskDao.deleteRemoteIfClean(it.id) }

                changes.tasks
                    .filter { it.deletedAt == null }
                    .map { dto -> dto.toEntity(syncedAt = now) }
                    .filter { taskDao.upsertRemoteIfClean(it) }
            }
            if (entities.isNotEmpty()) {
                // Schedule reminders for updated tasks
                reminderScheduler.scheduleTaskReminders(entities)
            }
        }
    }

    /**
     * Pulls all updates since the persisted cursor. When [force] is true, the
     * cursor is reset to the epoch so the next pull returns the full set —
     * used by pull-to-refresh in the UI.
     */
    override suspend fun pullAll(force: Boolean) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            val cursor = if (force) EPOCH else (prefs.getString(KEY_CURSOR, null) ?: EPOCH)
            val response = api.getChanges(cursor)
            response.error?.let { throw IllegalStateException(it.message) }
            val changes = response.data ?: throw IllegalStateException("Sync returned no data")
            changes.requireEventSnapshot()
            val calendarResponse = api.getCalendars()
            calendarResponse.error?.let { throw IllegalStateException(it.message) }
            val calendarSnapshot = calendarResponse.data
                ?: throw IllegalStateException("Calendar refresh returned no data")
            offlineCollaborationRepository?.markCalendarSnapshotLoaded()
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock

            if (changes.eventSnapshot) {
                val visibleIds = changes.events.filter { it.deletedAt == null }.map { it.id }.toSet()
                eventDao.getSyncedEvents().filter { !it.isDirty && it.id !in visibleIds }.forEach {
                    if (eventDao.deleteIfUnchanged(it)) {
                        reminderScheduler.cancel(it.id, it.reminderOffsets)
                    }
                }
            }

            reconcileCalendarSnapshot(calendarSnapshot, changes.events.filter { it.deletedAt == null }.map { it.id }.toSet())
            applyCalendarChanges(changes.calendars)

        // The /sync/changes endpoint returns soft-deleted rows too (deleted_at
        // set, updated_at bumped). Partition them so deletions are applied
        // locally instead of being re-inserted as visible rows.
            val (deletedEvents, activeEvents) = changes.events.partition { it.deletedAt != null }
            deletedEvents.forEach { eventDao.deleteRemoteIfClean(it.id) }
            val activeEntities = activeEvents.map { it.toEntity() }
            activeEntities.forEach { entity ->
                val previous = if (entity.visibility != "full") eventDao.getEventById(entity.id) else null
                if (eventDao.upsertRemoteIfClean(entity) && previous != null) {
                    reminderScheduler.cancel(previous.id, previous.reminderOffsets)
                }
            }

            val (deletedTasks, activeTasks) = changes.tasks.partition { it.deletedAt != null }
            val activeTaskEntities = awaitingTaskCreates {
                deletedTasks.forEach { taskDao.deleteRemoteIfClean(it.id) }
                activeTasks.map { it.toEntity() }.filter { taskDao.upsertRemoteIfClean(it) }
            }
            if (activeTaskEntities.isNotEmpty()) {
                // Schedule reminders for all pulled tasks
                reminderScheduler.scheduleTaskReminders(activeTaskEntities)
            }

            notificationRepository.sync()
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            primeOfflineCollaboration()
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            prefs.edit { putString(KEY_CURSOR, Instant.now().toString()) }

            // After every pull the upcoming-7-day window is re-armed so newly
            // synced events/tasks get their reminders even if the app was offline.
            reminderScheduler.rescheduleNext7Days()
            reminderScheduler.rescheduleTaskRemindersNext7Days()
            com.timeleaf.ui.widgets.MonthCalendarWidget.refreshAll(context)
        }

    }

    internal suspend fun primeOfflineCollaboration() {
        if (offlineCollaborationRepository == null) return
        val eventIds = eventDao.getSyncedEvents()
            .asSequence()
            .filterNot { it.isDeleted || it.visibility != "full" }
            .map { it.id }
            .distinct()
            .toList()
        if (eventIds.isEmpty()) {
            primeOfflineCollaborationChunk(emptyList(), includeMetadata = true)
            return
        }
        eventIds.chunked(OFFLINE_CACHE_EVENT_BATCH_SIZE).forEachIndexed { index, batch ->
            primeOfflineCollaborationChunk(batch, includeMetadata = index == 0)
        }
    }

    private suspend fun primeOfflineCollaborationChunk(eventIds: List<String>, includeMetadata: Boolean) {
        val response = api.getOfflineCollaborationCache(
            com.timeleaf.data.network.OfflineCacheRequest(eventIds, includeMetadata),
        )
        response.error?.let { throw IllegalStateException(it.message) }
        val snapshot = response.data ?: throw IllegalStateException("Offline collaboration sync returned no data")
        offlineCollaborationRepository?.applySnapshot(snapshot, includeMetadata)
    }

    private suspend fun applyCalendarChanges(calendars: List<CalendarDto>) {
        if (calendars.isEmpty()) return

        val dirtyIds = calendarDao.getDirtyCalendars().map { it.id }.toSet()
        calendars
            .filter { it.deletedAt != null && it.id !in dirtyIds }
            .forEach { calendarDao.delete(it.id) }

        val activeEntities = calendars
            .filter { it.deletedAt == null && it.id !in dirtyIds }
            .map { it.toEntity() }
        if (activeEntities.isNotEmpty()) {
            calendarDao.upsertAll(activeEntities)
        }
    }

    internal suspend fun reconcileCalendarSnapshot(calendars: List<CalendarDto>, visibleEventIds: Set<String>) {
        val dirtyIds = calendarDao.getDirtyCalendars().map { it.id }.toSet()
        val authoritativeIds = calendars.filter { it.deletedAt == null }.map { it.id }.toSet()

        calendarDao.getAllCalendarsOnce()
            .filter { !it.isDirty && it.id !in authoritativeIds }
            .forEach { calendar ->
                eventDao.getEventsForCalendar(calendar.id).filter { it.id !in visibleEventIds }.forEach { event ->
                    if (eventDao.deleteRemoteIfClean(event.id)) {
                        reminderScheduler.cancel(event.id, event.reminderOffsets)
                    }
                }
                taskDao.getTasksForCalendar(calendar.id).forEach { task ->
                    if (taskDao.deleteRemoteIfClean(task.id)) {
                        reminderScheduler.cancelTaskReminders(task.id, task.reminderOffsets)
                    }
                }
                commentsRepository.clearAll()
                reactionsRepository.clearAll()
                calendarDao.delete(calendar.id)
            }

        val activeEntities = calendars
            .filter { it.deletedAt == null && it.id !in dirtyIds }
            .map { it.toEntity() }
        if (activeEntities.isNotEmpty()) {
            calendarDao.upsertAll(activeEntities)
        }
    }

    override suspend fun applyRemoteEvent(dto: EventDto) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) eventDao.upsertRemoteIfClean(dto.toEntity())
        }
    }

    override suspend fun applyRemoteEventDelete(eventId: String) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) eventDao.deleteRemoteIfClean(eventId)
        }
    }

    override suspend fun applyRemoteTask(dto: TaskDto) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) awaitingTaskCreates { taskDao.upsertRemoteIfClean(dto.toEntity()) }
        }
    }

    override suspend fun applyRemoteTaskDelete(taskId: String) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) taskDao.deleteRemoteIfClean(taskId)
        }
    }

    override suspend fun applyRemoteCalendar(dto: CalendarDto) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) calendarDao.upsert(dto.toEntity())
        }
    }

    override suspend fun applyRemoteCalendarDelete(calendarId: String) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) calendarDao.delete(calendarId)
        }
    }

    override suspend fun applyRemoteNotification(dto: NotificationDto) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val ownerUserId = SessionStore.userId(context) ?: return
        if (dto.userId == ownerUserId) {
            localStateMutex.withLock {
                if (ConflictSessionBoundary.isCurrent(generation) && SessionStore.userId(context) == ownerUserId) {
                    val incoming = dto.toEntity(ownerUserId, gson)
                    val local = notificationDao.getById(dto.id, ownerUserId)
                    notificationDao.upsert(
                        if (local?.isDirty == true) incoming.copy(readAt = local.readAt, isDirty = true)
                        else incoming,
                    )
                }
            }
        }
    }

    /** Membership changes do not have a dedicated table yet; trigger an
     *  incremental pull so calendar/event visibility refreshes. */
    override suspend fun applyRemoteMembershipChange() {
        pullAll(force = false)
    }

    override suspend fun reloadEventDiscussion(eventId: String) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            commentsRepository.loadInitial(eventId)
            if (ConflictSessionBoundary.isCurrent(generation)) reactionsRepository.loadInitial(eventId)
        }
    }

    override suspend fun applyRemoteCommentUpsert(
        eventId: String,
        dto: com.timeleaf.data.network.EventCommentDto,
    ) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) commentsRepository.applyRemoteUpsert(eventId, dto)
        }
    }

    override suspend fun applyRemoteCommentDelete(eventId: String, commentId: String) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) commentsRepository.applyRemoteDelete(eventId, commentId)
        }
    }

    override suspend fun applyRemoteReactionChanged(
        eventId: String,
        aggregates: List<com.timeleaf.data.network.EventReactionAggregateDto>,
    ) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        localStateMutex.withLock {
            if (ConflictSessionBoundary.isCurrent(generation)) {
                reactionsRepository.applyRemoteAggregate(eventId, aggregates)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "timeleaf_sync"
        private const val KEY_CURSOR = "sync_cursor"
        const val EPOCH = "1970-01-01T00:00:00Z"
        private const val OFFLINE_CACHE_EVENT_BATCH_SIZE = 100
    }
}

internal fun EventDto.toEntity(syncedAt: Instant = Instant.now(), isDirty: Boolean = false): EventEntity {
    val disclosed = visibility?.takeIf { it in setOf("busy", "title", "full") } ?: "busy"
    return EventEntity(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        title = if (disclosed == "busy") "Busy" else title,
        description = if (disclosed == "full") description else null,
        startAt = parseInstant(startAt, syncedAt),
        endAt = parseInstant(endAt, syncedAt.plusSeconds(3600)),
        allDay = allDay,
        location = if (disclosed == "full") location else null,
        url = if (disclosed == "full") url else null,
        labelColor = if (disclosed == "full") labelColor else null,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = recurrenceUntil?.takeIf { it.isNotBlank() }?.let { parseInstant(it, syncedAt) }
            ?: RecurrenceRule.parseOrNull(recurrenceRule)?.until,
        parentEventId = parentEventId,
        recurrenceSeriesId = recurrenceSeriesId,
        occurrenceStart = occurrenceStart?.takeIf { it.isNotBlank() }?.let { parseInstant(it, syncedAt) },
        seriesVersion = seriesVersion,
        reminderOffsets = reminderOffsets ?: emptyList(),
        eventReminderDefault = eventReminderDefault?.toDomain(),
        personalReminderOverride = personalReminderOverride?.toDomain(),
        effectiveReminder = effectiveReminder?.toDomain(),
        pinned = pinned,
        status = status,
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        createdAt = parseInstant(createdAt, syncedAt),
        updatedAt = parseInstant(updatedAt, syncedAt),
        canEdit = canEdit && disclosed == "full",
        visibility = disclosed,
        filterPersonIds = filterPersonIds.orEmpty(),
        attendeeGroupId = attendeeGroupId,
        recurrenceExceptions = recurrenceExceptions.orEmpty(),
    )
}

internal fun com.timeleaf.data.network.EventReminderRuleDto.toDomain() = EventReminderRule(
    mode = mode,
    reminderOffsets = reminderOffsets,
    timeOfDay = timeOfDay,
    repeatMinutes = repeatMinutes,
)

internal fun com.timeleaf.data.network.PersonalReminderOverrideDto.toDomain() = PersonalReminderOverride(
    mode = mode,
    reminderOffsets = reminderOffsets,
    timeOfDay = timeOfDay,
    repeatMinutes = repeatMinutes,
)

internal fun com.timeleaf.data.network.EffectiveEventReminderDto.toDomain() = EffectiveEventReminder(
    mode = mode,
    reminderOffsets = reminderOffsets,
    timeOfDay = timeOfDay,
    repeatMinutes = repeatMinutes,
    subscriptionEnabled = subscriptionEnabled,
    timezone = timezone,
)

private fun parseInstant(value: String?, fallback: Instant): Instant {
    if (value.isNullOrBlank()) return fallback
    return runCatching { Instant.parse(value) }
        .getOrElse {
            runCatching {
                java.time.LocalDateTime.parse(value.replace(" ", "T"))
                    .toInstant(java.time.ZoneOffset.UTC)
            }.getOrDefault(fallback)
        }
}

internal fun TaskDto.toEntity(syncedAt: Instant = Instant.now(), isDirty: Boolean = false): TaskEntity {
    val now = Instant.now()
    return TaskEntity(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        assignedTo = assignedTo,
        assigneeIds = assigneeIds ?: listOfNotNull(assignedTo),
        assigneeGroupId = assigneeGroupId,
        title = title,
        description = description,
        priority = priority,
        dueDate = normalizeApiLocalDate(dueDate),
        status = status,
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        isDeleted = deletedAt != null,
        createdAt = parseInstant(createdAt, now),
        updatedAt = parseInstant(updatedAt, now),
        recurrenceRule = recurrenceRule,
        recurrenceSeriesId = recurrenceSeriesId,
        occurrenceDueDate = normalizeApiLocalDate(if (recurrenceRule != null) dueDate else occurrenceDueDate),
        seriesOrderDate = normalizeApiLocalDate(seriesOrderDate ?: if (recurrenceRule != null) occurrenceDueDate else null),
        recurrenceExceptions = recurrenceExceptions ?: emptyList(),
        recurrenceUntil = recurrenceUntil?.let { Instant.parse(it) },
        parentTaskId = parentTaskId,
        reminderOffsets = reminderOffsets ?: emptyList(),
    )
}

internal fun CalendarDto.toEntity(): CalendarEntity = CalendarEntity(
    id = id,
    ownerId = ownerId,
    name = name,
    color = color,
    description = description,
    isDefault = isDefault,
    syncedAt = Instant.now(),
    isDeleted = deletedAt != null,
    createdAt = Instant.parse(createdAt),
    updatedAt = Instant.parse(updatedAt),
    personalUserId = personalUserId,
    defaultEventDurationMinutes = defaultEventDurationMinutes,
    defaultEventStartHour = defaultEventStartHour,
    defaultEventAssignment = defaultEventAssignment,
    defaultTaskAssignment = defaultTaskAssignment,
    groupId = groupId,
    defaultVisibility = defaultVisibility,
    role = role,
)

internal fun NotificationDto.toEntity(
    ownerUserId: String = userId,
    gson: Gson = Gson(),
): NotificationEntity {
    val createdMs = Instant.parse(createdAt).toEpochMilli()
    val readMs = readAt?.let { Instant.parse(it).toEpochMilli() }
    val payloadMap = (payload ?: emptyMap()).toMutableMap().apply {
        if (targetUnavailable) put("_target_unavailable", true)
        invitationOutcome?.let { put("invitation_outcome", it) }
    }
    val payloadStr = gson.toJson(payloadMap)
    val eventId = if (referenceType == "event") referenceId else null
    val calendarId = if (referenceType == "calendar") referenceId else null
    return NotificationEntity(
        id = id,
        type = type,
        title = type,
        body = payloadStr,
        payloadJson = payloadStr,
        readAt = readMs,
        createdAt = createdMs,
        eventId = eventId,
        calendarId = calendarId,
        ownerUserId = ownerUserId,
        targetType = referenceType,
        targetId = referenceId,
        inviteId = payload?.get("member_id") as? String,
        occurrenceStart = payload?.get("occurrence_start") as? String ?: occurrenceStart,
    )
}
