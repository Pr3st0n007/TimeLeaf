package com.timeleaf.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.timeleaf.data.db.TimeLeafDatabase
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
import com.timeleaf.data.sync.SseRemoteSink
import com.timeleaf.data.sync.SyncWorker
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.normalizeApiLocalDate
import com.timeleaf.util.RecurrenceRule
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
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
) : SseRemoteSink {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun schedulePeriodicSync() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            SyncWorker.periodicRequest(),
        )
    }

    fun cancelSync() {
        WorkManager.getInstance(context).cancelUniqueWork(SyncWorker.WORK_NAME)
    }

    /**
     * Clears all local persisted/singleton sync state when the backend base URL changes.
     * This prevents data from one environment from leaking into another in the UI.
     */
    suspend fun resetLocalStateForEnvironmentSwitch() {
        withContext(Dispatchers.IO) {
            db.clearAllTables()
            prefs.edit().clear().apply()
            commentsRepository.clearAll()
            reactionsRepository.clearAll()
        }
    }

    /**
     * Fetch tasks modified after [updatedAfter] from the server and upsert
     * them into the local DB. Local dirty rows are skipped to avoid clobbering
     * pending offline edits.
     */
    suspend fun pullTasks(updatedAfter: Instant? = null) {
        val cutoff = updatedAfter ?: Instant.EPOCH
        val response = api.getChanges(cutoff.toString())
        val changes = response.data ?: return
        val dirtyIds = taskDao.getDirtyTasks().map { it.id }.toSet()
        val now = Instant.now()

        // Remove tasks deleted on the server (deleted_at set). Skip dirty rows
        // so pending offline edits are not clobbered.
        changes.tasks
            .filter { it.deleted_at != null && it.id !in dirtyIds }
            .forEach { taskDao.delete(it.id) }

        val entities = changes.tasks
            .filter { it.deleted_at == null && it.id !in dirtyIds }
            .map { dto ->
                TaskEntity(
                    id = dto.id,
                    calendarId = dto.calendar_id,
                    createdBy = dto.created_by,
                    assignedTo = dto.assigned_to,
                    assigneeIds = dto.assignee_ids ?: listOfNotNull(dto.assigned_to),
                    assigneeGroupId = dto.assignee_group_id,
                    title = dto.title,
                    description = dto.description,
                    priority = dto.priority,
                    dueDate = normalizeApiLocalDate(dto.due_date),
                    status = dto.status,
                    version = dto.version,
                    syncedAt = now,
                    isDirty = false,
                    isDeleted = false,
                    createdAt = Instant.parse(dto.created_at),
                    updatedAt = Instant.parse(dto.updated_at),
                    recurrenceRule = dto.recurrence_rule,
                    recurrenceUntil = dto.recurrence_until?.let { Instant.parse(it) },
                    parentTaskId = dto.parent_task_id,
                    reminderOffsets = dto.reminder_offsets ?: emptyList(),
                )
            }
        if (entities.isNotEmpty()) {
            taskDao.upsertAll(entities)
            // Schedule reminders for updated tasks
            reminderScheduler.scheduleTaskReminders(entities)
        }
    }

    /**
     * Pulls all updates since the persisted cursor. When [force] is true, the
     * cursor is reset to the epoch so the next pull returns the full set —
     * used by pull-to-refresh in the UI.
     */
    override suspend fun pullAll(force: Boolean) {
        val cursor = if (force) EPOCH else (prefs.getString(KEY_CURSOR, null) ?: EPOCH)
        val response = api.getChanges(cursor)
        check(response.error == null) { response.error?.message.orEmpty() }
        val changes = response.data ?: throw IllegalStateException(response.error?.message ?: "Sync returned no data")
        changes.requireEventSnapshot()
        val calendarResponse = api.getCalendars()
        check(calendarResponse.error == null) { calendarResponse.error?.message.orEmpty() }
        val calendarSnapshot = calendarResponse.data
            ?: throw IllegalStateException(calendarResponse.error?.message ?: "Calendar refresh returned no data")

        if (changes.event_snapshot) {
            val visibleIds = changes.events.filter { it.deleted_at == null }.map { it.id }.toSet()
            eventDao.getSyncedEvents().filter { it.id !in visibleIds }.forEach {
                reminderScheduler.cancel(it.id, it.reminderOffsets)
                eventDao.delete(it.id)
            }
        }

        reconcileCalendarSnapshot(calendarSnapshot, changes.events.filter { it.deleted_at == null }.map { it.id }.toSet())
        applyCalendarChanges(changes.calendars)

        // The /sync/changes endpoint returns soft-deleted rows too (deleted_at
        // set, updated_at bumped). Partition them so deletions are applied
        // locally instead of being re-inserted as visible rows.
        val dirtyEventIds = eventDao.getDirtyEvents().map { it.id }.toSet()
        val (deletedEvents, activeEvents) = changes.events.partition { it.deleted_at != null }
        deletedEvents
            .filter { it.id !in dirtyEventIds }
            .forEach { eventDao.delete(it.id) }
        val activeEntities = activeEvents.filter { !it.can_edit || it.id !in dirtyEventIds }.map { it.toEntity() }
        activeEntities.filter { it.visibility != "full" }.forEach { redacted ->
            eventDao.getEventById(redacted.id)?.let { previous -> reminderScheduler.cancel(previous.id, previous.reminderOffsets) }
        }
        if (activeEntities.isNotEmpty()) {
            eventDao.upsertAll(activeEntities)
        }

        val dirtyTaskIds = taskDao.getDirtyTasks().map { it.id }.toSet()
        val (deletedTasks, activeTasks) = changes.tasks.partition { it.deleted_at != null }
        deletedTasks
            .filter { it.id !in dirtyTaskIds }
            .forEach { taskDao.delete(it.id) }
        val activeTaskEntities = activeTasks.filter { it.id !in dirtyTaskIds }.map { dto ->
            TaskEntity(
                id = dto.id,
                calendarId = dto.calendar_id,
                createdBy = dto.created_by,
                assignedTo = dto.assigned_to,
                assigneeIds = dto.assignee_ids ?: listOfNotNull(dto.assigned_to),
                assigneeGroupId = dto.assignee_group_id,
                title = dto.title,
                description = dto.description,
                priority = dto.priority,
                dueDate = normalizeApiLocalDate(dto.due_date),
                status = dto.status,
                version = dto.version,
                syncedAt = Instant.now(),
                isDirty = false,
                isDeleted = false,
                createdAt = Instant.parse(dto.created_at),
                updatedAt = Instant.parse(dto.updated_at),
                recurrenceRule = dto.recurrence_rule,
                recurrenceUntil = dto.recurrence_until?.let { Instant.parse(it) },
                parentTaskId = dto.parent_task_id,
                reminderOffsets = dto.reminder_offsets ?: emptyList(),
            )
        }
        if (activeTaskEntities.isNotEmpty()) {
            taskDao.upsertAll(activeTaskEntities)
            // Schedule reminders for all pulled tasks
            reminderScheduler.scheduleTaskReminders(activeTaskEntities)
        }

        notificationRepository.sync()
        prefs.edit().putString(KEY_CURSOR, Instant.now().toString()).apply()

        // After every pull the upcoming-7-day window is re-armed so newly
        // synced events/tasks get their reminders even if the app was offline.
        reminderScheduler.rescheduleNext7Days()
        reminderScheduler.rescheduleTaskRemindersNext7Days()
        com.timeleaf.ui.widgets.MonthCalendarWidget.refreshAll(context)
    }

    private suspend fun applyCalendarChanges(calendars: List<CalendarDto>) {
        if (calendars.isEmpty()) return

        val dirtyIds = calendarDao.getDirtyCalendars().map { it.id }.toSet()
        calendars
            .filter { it.deleted_at != null && it.id !in dirtyIds }
            .forEach { calendarDao.delete(it.id) }

        val activeEntities = calendars
            .filter { it.deleted_at == null && it.id !in dirtyIds }
            .map { it.toEntity() }
        if (activeEntities.isNotEmpty()) {
            calendarDao.upsertAll(activeEntities)
        }
    }

    internal suspend fun reconcileCalendarSnapshot(calendars: List<CalendarDto>, visibleEventIds: Set<String>) {
        val dirtyIds = calendarDao.getDirtyCalendars().map { it.id }.toSet()
        val authoritativeIds = calendars.filter { it.deleted_at == null }.map { it.id }.toSet()

        calendarDao.getAllCalendarsOnce()
            .filter { !it.isDirty && it.id !in authoritativeIds }
            .forEach { calendar ->
                eventDao.getEventsForCalendar(calendar.id).filter { it.id !in visibleEventIds }.forEach { event ->
                    reminderScheduler.cancel(event.id, event.reminderOffsets)
                    eventDao.delete(event.id)
                }
                taskDao.getTasksForCalendar(calendar.id).forEach { task ->
                    reminderScheduler.cancelTaskReminders(task.id, task.reminderOffsets)
                    taskDao.delete(task.id)
                }
                commentsRepository.clearAll()
                reactionsRepository.clearAll()
                calendarDao.delete(calendar.id)
            }

        val activeEntities = calendars
            .filter { it.deleted_at == null && it.id !in dirtyIds }
            .map { it.toEntity() }
        if (activeEntities.isNotEmpty()) {
            calendarDao.upsertAll(activeEntities)
        }
    }

    override suspend fun applyRemoteEvent(dto: EventDto) {
        eventDao.upsert(dto.toEntity())
    }

    override suspend fun applyRemoteEventDelete(eventId: String) {
        eventDao.delete(eventId)
    }

    override suspend fun applyRemoteTask(dto: TaskDto) {
        taskDao.upsert(dto.toEntity())
    }

    override suspend fun applyRemoteTaskDelete(taskId: String) {
        taskDao.softDelete(taskId)
    }

    override suspend fun applyRemoteCalendar(dto: CalendarDto) {
        calendarDao.upsert(dto.toEntity())
    }

    override suspend fun applyRemoteCalendarDelete(calendarId: String) {
        calendarDao.delete(calendarId)
    }

    override suspend fun applyRemoteNotification(dto: NotificationDto) {
        notificationDao.upsert(dto.toEntity())
    }

    /** Membership changes do not have a dedicated table yet; trigger an
     *  incremental pull so calendar/event visibility refreshes. */
    override suspend fun applyRemoteMembershipChange() {
        pullAll(force = false)
    }

    override suspend fun reloadEventDiscussion(eventId: String) {
        commentsRepository.loadInitial(eventId)
        reactionsRepository.loadInitial(eventId)
    }

    override suspend fun applyRemoteCommentUpsert(
        eventId: String,
        dto: com.timeleaf.data.network.EventCommentDto,
    ) {
        commentsRepository.applyRemoteUpsert(eventId, dto)
    }

    override suspend fun applyRemoteCommentDelete(eventId: String, commentId: String) {
        commentsRepository.applyRemoteDelete(eventId, commentId)
    }

    override suspend fun applyRemoteReactionChanged(
        eventId: String,
        aggregates: List<com.timeleaf.data.network.EventReactionAggregateDto>,
    ) {
        reactionsRepository.applyRemoteAggregate(eventId, aggregates)
    }

    companion object {
        private const val PREFS_NAME = "timeleaf_sync"
        private const val KEY_CURSOR = "sync_cursor"
        const val EPOCH = "1970-01-01T00:00:00Z"
    }
}

internal fun EventDto.toEntity(syncedAt: Instant = Instant.now(), isDirty: Boolean = false): EventEntity {
    val now = syncedAt
    val disclosed = visibility?.takeIf { it in setOf("busy", "title", "full") } ?: "busy"
    return EventEntity(
        id = id,
        calendarId = calendar_id,
        createdBy = created_by,
        title = if (disclosed == "busy") "Busy" else title,
        description = if (disclosed == "full") description else null,
        startAt = parseInstant(start_at, now),
        endAt = parseInstant(end_at, now.plusSeconds(3600)),
        allDay = all_day,
        location = if (disclosed == "full") location else null,
        url = if (disclosed == "full") url else null,
        labelColor = if (disclosed == "full") label_color else null,
        recurrenceRule = recurrence_rule,
        recurrenceSeriesId = recurrence_series_id,
        occurrenceDueDate = normalizeApiLocalDate(occurrence_due_date),
        recurrenceExceptions = recurrence_exceptions ?: emptyList(),
        recurrenceUntil = recurrence_until?.takeIf { it.isNotBlank() }?.let { parseInstant(it, now) }
            ?: RecurrenceRule.parseOrNull(recurrence_rule)?.until,
        parentEventId = parent_event_id,
        reminderOffsets = reminder_offsets ?: emptyList(),
        pinned = pinned,
        status = status,
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        createdAt = parseInstant(created_at, now),
        updatedAt = parseInstant(updated_at, now),
        canEdit = can_edit && disclosed == "full",
        visibility = disclosed,
        attendeeGroupId = attendee_group_id,
    )
}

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
        calendarId = calendar_id,
        createdBy = created_by,
        assignedTo = assigned_to,
        assigneeIds = assignee_ids ?: listOfNotNull(assigned_to),
        assigneeGroupId = assignee_group_id,
        title = title,
        description = description,
        priority = priority,
        dueDate = normalizeApiLocalDate(due_date),
        status = status,
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        createdAt = parseInstant(created_at, now),
        updatedAt = parseInstant(updated_at, now),
        recurrenceRule = recurrence_rule,
        recurrenceSeriesId = recurrence_series_id,
        occurrenceDueDate = normalizeApiLocalDate(occurrence_due_date),
        recurrenceExceptions = recurrence_exceptions ?: emptyList(),
        recurrenceUntil = recurrence_until?.let { Instant.parse(it) },
        parentTaskId = parent_task_id,
        reminderOffsets = reminder_offsets ?: emptyList(),
    )
}

internal fun CalendarDto.toEntity(): CalendarEntity = CalendarEntity(
    id = id,
    ownerId = owner_id,
    name = name,
    color = color,
    description = description,
    isDefault = is_default,
    syncedAt = Instant.now(),
    createdAt = Instant.parse(created_at),
    updatedAt = Instant.parse(updated_at),
)

internal fun NotificationDto.toEntity(): NotificationEntity {
    val createdMs = Instant.parse(created_at).toEpochMilli()
    val readMs = read_at?.let { Instant.parse(it).toEpochMilli() }
    val payloadStr = payload?.toString() ?: "{}"
    val eventId = if (reference_type == "event") reference_id else null
    val calendarId = if (reference_type == "calendar") reference_id else null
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
    )
}
