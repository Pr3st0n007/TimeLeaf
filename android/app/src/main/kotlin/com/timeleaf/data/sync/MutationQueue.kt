package com.timeleaf.data.sync

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.ExplicitJsonNull
import com.timeleaf.data.repository.toEntity
import com.timeleaf.data.repository.toDomain
import com.timeleaf.data.repository.restoredFromBase
import com.timeleaf.data.repository.acknowledgeSeriesEditFromOccurrence
import com.timeleaf.data.repository.isIndividuallyEditedOccurrence
import com.timeleaf.data.repository.OfflineCollaborationRepository
import com.timeleaf.data.repository.PendingAttendeeMutation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext

@Singleton
class MutationQueue @Inject constructor(
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val notificationDao: NotificationDao,
    private val calendarDao: com.timeleaf.data.db.dao.CalendarDao,
    private val conflictResolver: ConflictResolver,
    private val conflictEventBus: ConflictEventBus,
    private val offlineCollaborationRepository: OfflineCollaborationRepository? = null,
    @ApplicationContext private val context: Context? = null,
) {
    private val taskMutex = Mutex()
    private val eventMutex = Mutex()
    private val attendeeMutex = Mutex()

    internal suspend fun <T> withEventMutation(action: suspend () -> T): T =
        eventMutex.withLock { action() }

    internal suspend fun <T> withTaskMutation(action: suspend () -> T): T =
        taskMutex.withLock { action() }

    suspend fun flush() {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        flushCalendars(generation)
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        flushAttendeeMutations(generation)
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        flushEvents(generation)
        replayTasks(null, null, generation)
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        flushNotifications(generation)
    }

    suspend fun hasPendingChanges(): Boolean =
        calendarDao.getDirtyCalendars().isNotEmpty() ||
            eventDao.getDirtyEvents().isNotEmpty() ||
            offlineCollaborationRepository?.pendingAttendeeMutations()?.isNotEmpty() == true ||
            taskDao.getDirtyTasks().isNotEmpty() ||
            context?.let { appContext ->
                SessionStore.userId(appContext)?.let { notificationDao.getDirty(it).isNotEmpty() }
            } == true

    /**
     * Mark a local task entity as dirty so it will be picked up on the next
     * sync flush. The entity is expected to already be persisted in the DB.
     */
    suspend fun enqueueTaskUpdate(task: TaskEntity, generation: Long = ConflictSessionBoundary.capture()) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        if (!task.isDirty) {
            taskDao.upsert(task.copy(isDirty = true))
        }
        replayTasks(null, null, generation)
    }

    suspend fun enqueueTaskDelete(id: String, generation: Long = ConflictSessionBoundary.capture()) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        taskDao.softDelete(id)
        replayTasks(null, null, generation)
    }

    /** Offline-first calendar creation. Stores locally first, then syncs. */
    suspend fun enqueueCalendarCreate(
        id: String,
        name: String,
        color: String,
        description: String?,
    ) {
        val entity = com.timeleaf.data.db.entity.CalendarEntity(
            id = id,
            ownerId = "", // Will be updated on sync
            name = name,
            color = color,
            description = description,
            isDefault = false,
            syncedAt = null, // Marks as locally-created
            isDirty = true,
            isDeleted = false,
            createdAt = java.time.Instant.now(),
            updatedAt = java.time.Instant.now(),
        )
        calendarDao.upsert(entity)
        flushCalendars()
    }

    suspend fun enqueueCalendarDelete(id: String) {
        calendarDao.softDelete(id)
        flushCalendars()
    }

    private suspend fun flushCalendars(generation: Long = ConflictSessionBoundary.capture()) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val dirty = calendarDao.getDirtyCalendars()
        for (calendar in dirty) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return
            try {
                if (calendar.isDeleted) {
                    if (calendar.syncedAt != null) {
                        val response = api.deleteCalendar(calendar.id)
                        if (!response.isSuccessful || !ConflictSessionBoundary.isCurrent(generation)) continue
                    }
                    calendarDao.delete(calendar.id)
                } else if (calendar.syncedAt == null) {
                    // Locally-created calendar — push as create.
                    // The local id doubles as the idempotency key, so a retry after a lost
                    // response returns the calendar created first instead of a duplicate.
                    val requestId = runCatching { java.util.UUID.fromString(calendar.id).toString() }.getOrNull()
                    val response = api.createCalendar(
                        buildMap {
                            if (requestId != null) put("client_request_id", requestId)
                            put("name", calendar.name)
                            put("color", calendar.color)
                            put("description", calendar.description)
                        }
                    )
                    val created = response.data
                    if (response.error == null && created != null && ConflictSessionBoundary.isCurrent(generation)) {
                        calendarDao.delete(calendar.id)
                        calendarDao.upsert(
                            calendar.copy(
                                id = created.id,
                                ownerId = created.ownerId,
                                color = created.color,
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                createdAt = java.time.Instant.parse(created.createdAt),
                                updatedAt = java.time.Instant.parse(created.updatedAt),
                            )
                        )
                    }
                } else {
                    // Update existing calendar.
                    val response = api.updateCalendar(
                        calendar.id,
                        mapOf(
                            "name" to calendar.name,
                            "color" to calendar.color,
                            "description" to calendar.description,
                        )
                    )
                    if (response.error == null && response.data != null &&
                        ConflictSessionBoundary.isCurrent(generation)
                    ) {
                        calendarDao.upsert(
                            calendar.copy(
                                isDirty = false,
                                updatedAt = java.time.Instant.parse(response.data.updatedAt),
                            )
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }

    internal suspend fun flushEvents(
        generation: Long = ConflictSessionBoundary.capture(),
        eventId: String? = null,
        retryConflict: EventConflictEvent? = null,
    ) = eventMutex.withLock {
        val dirty = eventDao.getDirtyEvents().filter { eventId == null || it.id == eventId }
        for (event in dirty) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock
            if (event.permissionBlocked) continue
            if (event.attendeeSyncPending &&
                event.pendingEventBaseValues == null &&
                !event.isDeleted &&
                offlineCollaborationRepository?.pendingAttendeeMutation(event.id) != null
            ) continue
            val existingConflict = conflictEventBus.eventConflict(event.id)
            if (existingConflict != null && existingConflict != retryConflict) {
                if (event.isDeleted && existingConflict.serverDeleted) {
                    discardDeletedEventTarget(event, generation, targetItselfDeleted = true)
                }
                continue
            }
            try {
                if (event.isDeleted) {
                    if (event.syncedAt != null) {
                        val response = api.deleteEvent(
                            id = event.id,
                            scope = event.pendingScope,
                            occurrenceStart = event.pendingOccurrenceStart?.toString(),
                            version = event.version,
                        )
                        if (response.error?.code == "FORBIDDEN") {
                            rejectEventPermission(event, generation)
                            continue
                        }
                        if (response.error?.code == "CONFLICT") {
                            if (response.error.details?.get("reason") == "target_deleted") {
                                discardDeletedEventTarget(
                                    event, generation, isEventItselfDeleted(event, response.error?.details),
                                )
                            } else {
                                emitEventConflict(event, response.error.details, generation)
                            }
                            continue
                        }
                        if (response.error?.code in setOf("RESOURCE_NOT_FOUND", "NOT_FOUND")) {
                            emitEventConflict(event, response.error?.details, generation)
                            continue
                        }
                        if (response.error != null) continue
                    }
                    if (event.parentEventId != null && event.pendingScope != "all" && event.syncedAt != null) {
                        val occurrence = event.occurrenceStart ?: event.pendingOccurrenceStart ?: event.startAt
                        val master = eventDao.getEventByIdIncludingDeleted(event.parentEventId)
                        val acknowledged = if (master != null) {
                            eventDao.applySyncedOverrideDelete(
                                event,
                                master.copy(
                                    recurrenceExceptions = if (event.pendingScope == "this") {
                                        (master.recurrenceExceptions + occurrence.toString()).distinct()
                                    } else master.recurrenceExceptions,
                                    recurrenceUntil = if (event.pendingScope == "this_and_future") {
                                        occurrence.minusMillis(1)
                                    } else master.recurrenceUntil,
                                    version = if (event.pendingScope == "this_and_future") master.version + 1 else master.version,
                                    isDirty = false,
                                    isDeleted = false,
                                    pendingScope = "this",
                                    pendingOccurrenceStart = null,
                                    pendingEventBaseValues = null,
                                    syncedAt = java.time.Instant.now(),
                                ),
                            )
                        } else {
                            eventDao.deleteIfUnchanged(event)
                        }
                        if (acknowledged && retryConflict != null) {
                            conflictEventBus.clearEventConflict(retryConflict, generation)
                        }
                    } else if (event.recurrenceRule != null && event.pendingScope != "all" && event.syncedAt != null) {
                        val synced = event.copy(
                            isDeleted = false,
                            isDirty = false,
                            pendingScope = "this",
                            pendingOccurrenceStart = null,
                            recurrenceExceptions = if (event.pendingScope == "this") {
                                event.pendingOccurrenceStart?.let { (event.recurrenceExceptions + it.toString()).distinct() }
                                    ?: event.recurrenceExceptions
                            } else {
                                event.recurrenceExceptions
                            },
                            recurrenceUntil = if (event.pendingScope == "this_and_future") {
                                event.pendingOccurrenceStart?.minusMillis(1) ?: event.recurrenceUntil
                            } else {
                                event.recurrenceUntil
                            },
                            version = event.version + 1,
                            syncedAt = java.time.Instant.now(),
                        )
                        if (eventDao.replaceIfUnchanged(event, synced) && retryConflict != null) {
                            conflictEventBus.clearEventConflict(retryConflict, generation)
                        }
                    } else {
                        if (eventDao.deleteIfUnchanged(event) && retryConflict != null) {
                            conflictEventBus.clearEventConflict(retryConflict, generation)
                        }
                    }
                    conflictEventBus.clearEventPermissionError(event.id, generation)
                } else if (event.syncedAt == null) {
                    val response = api.createEvent(
                        mapOf(
                            "calendar_id" to event.calendarId,
                            "title" to event.title,
                            "description" to event.description,
                            "start_at" to event.startAt.toString(),
                            "end_at" to event.endAt.toString(),
                            "all_day" to event.allDay,
                            "location" to event.location,
                            "url" to event.url,
                            "label_color" to event.labelColor,
                            "recurrence_rule" to event.recurrenceRule,
                            "pinned" to event.pinned,
                            "participant_ids" to event.participantIds,
                            "optional_participant_ids" to event.optionalParticipantIds,
                            "attendee_group_id" to event.attendeeGroupId,
                            "client_request_id" to event.id,
                        ) + (event.eventReminderDefault?.let {
                            mapOf("event_reminder_default" to it.toApiValue())
                        } ?: emptyMap())
                    )
                    val created = response.data
                    if (created != null) {
                        val synced = event.copy(
                                id = created.id,
                                createdBy = created.createdBy,
                                version = created.version,
                                recurrenceSeriesId = created.recurrenceSeriesId ?: created.id,
                                seriesVersion = created.seriesVersion,
                                eventReminderDefault = created.eventReminderDefault?.toDomain()
                                    ?: event.eventReminderDefault,
                                personalReminderOverride = created.personalReminderOverride?.toDomain(),
                                effectiveReminder = created.effectiveReminder?.toDomain(),
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                createdAt = java.time.Instant.parse(created.createdAt),
                                updatedAt = java.time.Instant.parse(created.updatedAt),
                                attendeeGroupId = created.attendeeGroupId,
                            )
                        if (eventDao.applySyncedCreate(event, synced)) {
                            conflictEventBus.clearEventPermissionError(event.id, generation)
                        }
                    } else if (response.error?.code == "FORBIDDEN") {
                        rejectEventPermission(event, generation)
                    }
                } else {
                    val response = api.updateEvent(
                        event.id,
                        scope = event.pendingScope,
                        occurrenceStart = event.pendingOccurrenceStart?.toString(),
                        changes = linkedMapOf<String, Any?>(
                            "title" to event.title,
                            "description" to event.description,
                            "start_at" to event.startAt.toString(),
                            "end_at" to event.endAt.toString(),
                            "all_day" to event.allDay,
                            "location" to event.location,
                            "url" to event.url,
                            "label_color" to (event.labelColor ?: ExplicitJsonNull),
                            "recurrence_rule" to event.recurrenceRule,
                            "recurrence_until" to event.recurrenceUntil?.toString(),
                            "reminder_offsets" to event.reminderOffsets,
                            "pinned" to event.pinned,
                            "status" to event.status,
                            "attendee_group_id" to event.attendeeGroupId,
                            "version" to event.version,
                        ).also { changes ->
                            event.eventReminderDefault?.let {
                                changes.remove("reminder_offsets")
                                changes["event_reminder_default"] = it.toApiValue()
                            }
                            event.pendingEventBaseValues?.let(::decodeEventBaseValues)?.let {
                                changes["base_values"] = it
                            }
                        },
                    )
                    if (response.error?.code == "FORBIDDEN") {
                        rejectEventPermission(event, generation)
                    } else if (response.error?.details?.get("reason") == "target_deleted") {
                        discardDeletedEventTarget(
                            event, generation, isEventItselfDeleted(event, response.error?.details),
                        )
                    } else if (response.error?.code == "CONFLICT") {
                        emitEventConflict(event, response.error.details, generation)
                    } else if (response.error?.code in setOf("RESOURCE_NOT_FOUND", "NOT_FOUND")) {
                        emitEventConflict(event, response.error?.details, generation)
                    } else if (response.data != null) {
                        val synced = acknowledgeQueuedUpdate(event, response.data, generation)
                        if (synced) {
                            val saved = eventDao.getEventByIdIncludingDeleted(event.id)
                                ?: eventDao.getEventByIdIncludingDeleted(response.data.id)
                            if (saved?.attendeeSyncPending != true) {
                                if (retryConflict != null) conflictEventBus.clearEventConflict(retryConflict, generation)
                                conflictEventBus.clearEventPermissionError(event.id, generation)
                            }

                        } else if (retryConflict != null) {
                            eventDao.getEventByIdIncludingDeleted(event.id)?.let { latest ->
                                if (latest.isDirty && latest != retryConflict.localEvent) {
                                    conflictEventBus.emitEventConflict(
                                        retryConflict.copy(localEvent = latest, localChanges = eventChanges(latest)),
                                        generation,
                                    )
                                }
                            }

                        }
                        if (synced && event.attendeeSyncPending &&
                            offlineCollaborationRepository?.pendingAttendeeMutation(event.id) == null
                        ) {
                            val attendeeEvent = eventDao.getEventByIdIncludingDeleted(response.data.id)
                                ?: eventDao.getEventByIdIncludingDeleted(event.id)
                            if (attendeeEvent != null && syncEventAttendees(attendeeEvent, generation) && retryConflict != null) {
                                conflictEventBus.clearEventConflict(retryConflict, generation)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: HttpException) {
                if (failure.code() == 403) {
                    rejectEventPermission(event, generation)
                } else if (failure.code() == 409) {
                    val details = parseEventConflictDetails(failure)
                    if (details?.get("reason") == "target_deleted") {
                        discardDeletedEventTarget(event, generation, isEventItselfDeleted(event, details))
                    } else {
                        emitEventConflict(event, details, generation)
                    }
                } else if (failure.code() == 404) {
                    emitEventConflict(event, parseEventConflictDetails(failure), generation)
                }

            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }

    internal suspend fun reportEventConflict(
        eventId: String,
        details: Map<String, Any?>?,
        generation: Long = ConflictSessionBoundary.capture(),
    ) {
        val event = eventDao.getEventByIdIncludingDeleted(eventId) ?: return
        if (details?.get("reason") == "target_deleted") {
            discardDeletedEventTarget(event, generation, isEventItselfDeleted(event, details))
        } else {
            emitEventConflict(event, details, generation)
        }
    }

    /** True when the server reports the event row itself, rather than one of its occurrences, as deleted. */
    private fun isEventItselfDeleted(event: EventEntity, details: Map<String, Any?>?): Boolean {
        val state = details?.get("current_server_state") as? Map<*, *> ?: return false
        return state["id"] == event.id && state["deleted_at"] != null
    }

    private suspend fun discardDeletedEventTarget(
        event: EventEntity,
        generation: Long,
        targetItselfDeleted: Boolean = false,
    ) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        if (event.isDeleted) {
            // Deleted on both sides is the same outcome, not a sync conflict: settle it silently.
            val masterId = event.parentEventId
            val master = masterId?.let { eventDao.getEventByIdIncludingDeleted(it) }
            val occurrence = event.occurrenceStart ?: event.pendingOccurrenceStart ?: event.startAt
            val removed = if (master != null) {
                eventDao.applySyncedOverrideDelete(
                    event,
                    master.copy(
                        recurrenceExceptions = (master.recurrenceExceptions + occurrence.toString()).distinct(),
                        isDirty = false,
                        isDeleted = false,
                        pendingScope = "this",
                        pendingOccurrenceStart = null,
                        pendingEventBaseValues = null,
                        syncedAt = java.time.Instant.now(),
                    ),
                )
            } else if (event.recurrenceRule != null && event.pendingScope != "all" && !targetItselfDeleted) {
                eventDao.replaceIfUnchanged(
                    event,
                    event.restoredFromBase().copy(
                        recurrenceExceptions = (event.recurrenceExceptions + occurrence.toString()).distinct(),
                        isDirty = false,
                        isDeleted = false,
                        pendingScope = "this",
                        pendingOccurrenceStart = null,
                        pendingEventBaseValues = null,
                    ),
                )
            } else {
                eventDao.deleteIfUnchanged(event)
            }
            if (removed) {
                conflictEventBus.eventConflict(event.id)?.let { conflictEventBus.clearEventConflict(it, generation) }
                conflictEventBus.clearEventPermissionError(event.id, generation)
            }
            return
        }
        val remote = try {
            api.getEvent(event.id).data?.takeIf { it.deletedAt == null }?.toEntity(isDirty = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (remote == null && event.pendingOccurrenceStart == null) {
            if (eventDao.deleteIfUnchanged(event)) {
                conflictEventBus.reportEventTargetDeleted(event.id, event.title, generation)
            }
            return
        }
        val restored = remote ?: event.restoredFromBase().copy(
            recurrenceExceptions = event.pendingOccurrenceStart?.toString()?.let {
                (event.recurrenceExceptions + it).distinct()
            } ?: event.recurrenceExceptions,
        )
        if (eventDao.replaceIfUnchanged(event, restored.copy(
            pendingScope = "this",
            pendingOccurrenceStart = null,
            pendingEventBaseValues = null,
            isDirty = false,
            isDeleted = false,
        ))) {
            conflictEventBus.reportEventTargetDeleted(event.id, event.title, generation)
        }
    }

    private suspend fun acknowledgeQueuedUpdate(
        event: EventEntity,
        dto: com.timeleaf.data.network.EventDto,
        generation: Long,
    ): Boolean {
        if (!ConflictSessionBoundary.isCurrent(generation)) return false
        val dtoEntity = dto.toEntity(isDirty = false).copy(
            participantIds = event.participantIds,
            optionalParticipantIds = event.optionalParticipantIds,
            filterPersonIds = event.filterPersonIds,
            attendeesLoaded = event.attendeesLoaded,
            attendeeSyncPending = event.attendeeSyncPending,
            isDirty = event.attendeeSyncPending,
            pendingEventBaseValues = null,
            pendingScope = "this",
            pendingOccurrenceStart = null,
        )
        if (dto.id == event.id) return eventDao.replaceIfUnchanged(event, dtoEntity)
        if (event.pendingScope != "this" && event.isIndividuallyEditedOccurrence()) {
            return acknowledgeSeriesEditFromOccurrence(
                api, eventDao, event, dto, event.pendingScope, event.pendingOccurrenceStart, java.time.Instant.now(),
            )
        }
        val original = event.restoredFromBase()
        if (event.pendingScope == "this" && original.recurrenceRule != null &&
            event.pendingOccurrenceStart != null) {
            val authoritativeMaster = try {
                api.getEvent(original.id).data?.toEntity(isDirty = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val master = (authoritativeMaster ?: original).copy(
                recurrenceSeriesId = dto.recurrenceSeriesId ?: original.recurrenceSeriesId ?: original.id,
                version = dto.seriesVersion ?: original.version,
                recurrenceExceptions = (
                    (authoritativeMaster?.recurrenceExceptions ?: original.recurrenceExceptions) +
                        event.pendingOccurrenceStart.toString()
                ).distinct(),
                isDirty = false,
                isDeleted = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                pendingEventBaseValues = null,
                syncedAt = java.time.Instant.now(),
                participantIds = original.participantIds,
                optionalParticipantIds = original.optionalParticipantIds,
                filterPersonIds = original.filterPersonIds,
                attendeesLoaded = original.attendeesLoaded,
                attendeeSyncPending = original.attendeeSyncPending,
                attendeeGroupId = original.attendeeGroupId,
            )
            return eventDao.applySyncedOccurrenceUpdate(event, master, dtoEntity)
        }
        if (event.pendingScope == "this_and_future" && event.pendingOccurrenceStart != null) {
            val previous = original.copy(
                recurrenceUntil = event.pendingOccurrenceStart.minusMillis(1),
                version = original.version + 1,
                isDirty = false,
                isDeleted = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                pendingEventBaseValues = null,
                syncedAt = java.time.Instant.now(),
            )
            return eventDao.applySyncedSeriesSplit(event, previous, dtoEntity)
        }
        return eventDao.replaceIfUnchanged(event, dtoEntity)
    }

    private fun decodeEventBaseValues(json: String): Map<String, Any?> = runCatching {
        com.google.gson.Gson().fromJson<Map<String, Any?>>(
            json,
            object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type,
        )
    }.getOrDefault(emptyMap())

    private suspend fun emitEventConflict(
        event: EventEntity,
        details: Map<String, Any?>?,
        generation: Long,
    ) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val response = try {
            api.getEvent(event.id)
        } catch (failure: HttpException) {
            if (failure.code() == 404) null else throw failure
        }
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val remote = response?.data?.takeIf { response.error == null }
        @Suppress("UNCHECKED_CAST")
        val detailsState = details?.get("current_server_state") as? Map<String, Any?>
        val serverDeleted = response?.error?.code in setOf("RESOURCE_NOT_FOUND", "NOT_FOUND") ||
            (response == null && detailsState == null)
        val serverEvent = detailsState?.let(::eventFromServerState)
            ?: remote?.toEntity(isDirty = false)
        // Changes with the same outcome on both sides are not a sync conflict.
        if (event.isDeleted && serverDeleted) {
            discardDeletedEventTarget(event, generation, targetItselfDeleted = true)
            return
        }
        if (!event.isDeleted && remote != null && remote.deletedAt == null && remote.id == event.id &&
            event.pendingOccurrenceStart == null && event.hasSameValuesAs(remote.toEntity(isDirty = false))
        ) {
            if (acknowledgeQueuedUpdate(event, remote, generation) &&
                eventDao.getEventByIdIncludingDeleted(event.id)?.isDirty != true
            ) {
                conflictEventBus.eventConflict(event.id)?.let { conflictEventBus.clearEventConflict(it, generation) }
                conflictEventBus.clearEventPermissionError(event.id, generation)
            }
            return
        }
        conflictEventBus.emitEventConflict(
            EventConflictEvent(
                eventId = event.id,
                localEvent = event,
                serverEvent = serverEvent,
                serverVersion = (detailsState?.get("version") as? Number)?.toInt() ?: serverEvent?.version,
                serverDeleted = serverDeleted,
                localChanges = eventChanges(event),
                serverState = detailsState ?: serverEvent?.let(::eventState) ?: mapOf("deleted" to serverDeleted),
                serverSnapshotAvailable = serverEvent != null ||
                    (detailsState?.get("version") as? Number)?.toInt() != null || serverDeleted,
            ),
            generation,
        )
    }

    private fun EventEntity.hasSameValuesAs(server: EventEntity): Boolean =
        calendarId == server.calendarId && title == server.title && description == server.description &&
            startAt == server.startAt && endAt == server.endAt && allDay == server.allDay &&
            location == server.location && url == server.url && labelColor == server.labelColor &&
            recurrenceRule == server.recurrenceRule && recurrenceUntil == server.recurrenceUntil &&
            reminderOffsets == server.reminderOffsets && pinned == server.pinned && status == server.status &&
            attendeeGroupId == server.attendeeGroupId

    private suspend fun syncEventAttendees(event: EventEntity, generation: Long): Boolean {
        if (!event.attendeeSyncPending) return true
        if (event.attendeeGroupId != null) {
            val saved = event.copy(attendeeSyncPending = false, isDirty = false)
            return eventDao.replaceIfUnchanged(event, saved).also {
                if (it) conflictEventBus.clearEventPermissionError(event.id, generation)
            }
        }

        val rosterResponse = api.getEventAttendees(event.id)
        if (rosterResponse.error?.code == "FORBIDDEN") {
            rejectEventPermission(event, generation)
            return false
        }
        if (rosterResponse.error != null) return false
        val current = rosterResponse.data ?: return false
        val desired = event.participantIds.toSet()
        val optional = event.optionalParticipantIds.toSet()
        for ((_, _, userId, _, _, isOptional) in current) {
            if (userId !in desired) {
                val response = api.removeEventPerson(event.id, userId)
                if (response.error?.code == "FORBIDDEN") {
                    rejectEventPermission(event, generation)
                    return false
                }
                if (response.error != null) return false
            } else if (isOptional != (userId in optional)) {
                val response = api.respondEvent(
                    event.id,
                    userId,
                    mapOf("is_optional" to (userId in optional)),
                )
                if (response.error?.code == "FORBIDDEN") {
                    rejectEventPermission(event, generation)
                    return false
                }
                if (response.error != null) return false
            }
        }
        val currentIds = current.mapTo(mutableSetOf()) { it.userId }
        for (personId in desired - currentIds) {
            val response = api.inviteEventPerson(
                event.id,
                mapOf("user_id" to personId, "is_optional" to (personId in optional)),
            )
            if (response.error?.code == "FORBIDDEN") {
                rejectEventPermission(event, generation)
                return false
            }
            if (response.error != null) return false
        }
        val saved = event.copy(attendeeSyncPending = false, isDirty = false)
        return eventDao.replaceIfUnchanged(event, saved).also {
            if (it) conflictEventBus.clearEventPermissionError(event.id, generation)
        }
    }

    private fun eventChanges(event: EventEntity): Map<String, Any?> = mapOf(
        "delete" to event.isDeleted,
        "calendar_id" to event.calendarId,
        "title" to event.title,
        "description" to event.description,
        "start_at" to event.startAt.toString(),
        "end_at" to event.endAt.toString(),
        "all_day" to event.allDay,
        "location" to event.location,
        "url" to event.url,
        "label_color" to event.labelColor,
        "recurrence_rule" to event.recurrenceRule,
        "recurrence_until" to event.recurrenceUntil?.toString(),
        "participant_ids" to event.participantIds,
        "optional_participant_ids" to event.optionalParticipantIds,
        "attendee_group_id" to event.attendeeGroupId,
        "scope" to event.pendingScope,
        "occurrence_start" to event.pendingOccurrenceStart?.toString(),
    )

    private fun eventState(event: EventEntity): Map<String, Any?> = mapOf(
        "id" to event.id,
        "calendar_id" to event.calendarId,
        "title" to event.title,
        "description" to event.description,
        "start_at" to event.startAt.toString(),
        "end_at" to event.endAt.toString(),
        "all_day" to event.allDay,
        "location" to event.location,
        "url" to event.url,
        "label_color" to event.labelColor,
        "recurrence_rule" to event.recurrenceRule,
        "recurrence_until" to event.recurrenceUntil?.toString(),
        "version" to event.version,
        "deleted" to event.isDeleted,
    )

    private fun eventFromServerState(state: Map<String, Any?>): EventEntity? {
        fun text(name: String): String? = state[name] as? String
        fun instant(name: String): java.time.Instant? =
            text(name)?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
        val id = text("id") ?: return null
        val startAt = instant("start_at") ?: return null
        val createdAt = instant("created_at") ?: startAt
        return EventEntity(
            id = id,
            calendarId = text("calendar_id") ?: return null,
            createdBy = text("created_by") ?: "",
            title = text("title") ?: return null,
            description = text("description"),
            startAt = startAt,
            endAt = instant("end_at") ?: return null,
            allDay = state["all_day"] as? Boolean ?: false,
            location = text("location"),
            url = text("url"),
            labelColor = text("label_color"),
            recurrenceRule = text("recurrence_rule"),
            recurrenceUntil = instant("recurrence_until"),
            parentEventId = text("parent_event_id"),
            recurrenceSeriesId = text("recurrence_series_id"),
            occurrenceStart = instant("occurrence_start"),
            seriesVersion = (state["series_version"] as? Number)?.toInt(),
            reminderOffsets = (state["reminder_offsets"] as? List<*>)
                ?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList(),
            pinned = state["pinned"] as? Boolean ?: false,
            status = text("status") ?: "confirmed",
            version = (state["version"] as? Number)?.toInt() ?: return null,
            syncedAt = java.time.Instant.now(),
            isDeleted = state["deleted_at"] != null,
            createdAt = createdAt,
            updatedAt = instant("updated_at") ?: createdAt,
            canEdit = true,
            attendeeGroupId = text("attendee_group_id"),
            recurrenceExceptions = (state["recurrence_exceptions"] as? List<*>)
                ?.filterIsInstance<String>() ?: emptyList(),
        )
    }

    private fun parseEventConflictDetails(failure: HttpException): Map<String, Any?>? = runCatching {
        val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
        val envelope: Map<String, Any?> = com.google.gson.Gson().fromJson(
            failure.response()?.errorBody()?.string(), type,
        )
        @Suppress("UNCHECKED_CAST")
        (envelope["error"] as? Map<String, Any?>)?.get("details") as? Map<String, Any?>
    }.getOrNull()

    private fun parseEventErrorCode(failure: HttpException): String? = runCatching {
        val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
        val envelope: Map<String, Any?> = com.google.gson.Gson().fromJson(
            failure.response()?.errorBody()?.string(), type,
        )
        @Suppress("UNCHECKED_CAST")
        (envelope["error"] as? Map<String, Any?>)?.get("code") as? String
    }.getOrNull()

    internal suspend fun flushAttendeeMutations(
        generation: Long = ConflictSessionBoundary.capture(),
    ) = attendeeMutex.withLock {
        if (ConflictSessionBoundary.isCurrent(generation)) {
            val collaboration = offlineCollaborationRepository
            if (collaboration != null) {
                for (mutation in collaboration.pendingAttendeeMutations()) {
                    if (!ConflictSessionBoundary.isCurrent(generation)) break
                    if (conflictEventBus.eventConflict(mutation.eventId) == null) {
                        flushAttendeeMutation(mutation, generation)
                    }
                }
            }
        }
    }

    private suspend fun flushAttendeeMutation(
        mutation: PendingAttendeeMutation,
        generation: Long,
    ): Boolean {
        if (!ConflictSessionBoundary.isCurrent(generation)) return false
        val collaboration = offlineCollaborationRepository ?: return false
        val request = collaboration.attendeeMutationRequestFor(mutation)
        try {
            val response = api.mutateEventAttendees(mutation.eventId, request)
            if (!ConflictSessionBoundary.isCurrent(generation)) return false
            if (response.data != null && response.error == null) {
                collaboration.acknowledgeAttendeeMutation(mutation, response.data)
                conflictEventBus.eventConflict(mutation.eventId)?.let {
                    conflictEventBus.clearEventConflict(it, generation)
                }
                conflictEventBus.clearEventPermissionError(mutation.eventId, generation)
                return true
            }
            return handleAttendeeMutationError(
                mutation,
                response.error?.code ?: "UNKNOWN",
                response.error?.message,
                response.error?.details,
                generation,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: HttpException) {
            val details = if (failure.code() == 409) parseEventConflictDetails(failure) else null
            val code = if (failure.code() == 409) "CONFLICT" else {
                parseEventErrorCode(failure) ?: failure.code().toString()
            }
            return handleAttendeeMutationError(
                mutation,
                code,
                failure.message(),
                details,
                generation,
            )
        } catch (failure: Exception) {
            if (ConflictSessionBoundary.isCurrent(generation)) {
                collaboration.recordAttendeeMutationFailure(
                    mutation,
                    "RETRY",
                    failure.message,
                )
            }
            return false
        }
    }

    private suspend fun handleAttendeeMutationError(
        mutation: PendingAttendeeMutation,
        code: String,
        message: String?,
        details: Map<String, Any?>?,
        generation: Long,
    ): Boolean {
        if (!ConflictSessionBoundary.isCurrent(generation)) return false
        val collaboration = offlineCollaborationRepository ?: return false
        collaboration.recordAttendeeMutationFailure(mutation, code, message)
        when (code) {
            "CONFLICT" -> {
                val current = attendeeDtosFromConflict(details?.get("current_attendees"))
                if (current != null) emitAttendeeConflict(mutation, current, generation)
            }
            "403", "FORBIDDEN" -> {
                collaboration.retainAfterAuthorizationFailure(mutation.eventId)
                conflictEventBus.rejectEventPermission(mutation.eventId, mutation.eventId, generation)
            }
            "404", "RESOURCE_NOT_FOUND", "NOT_FOUND" -> {
                collaboration.retainAfterAuthorizationFailure(mutation.eventId)
                conflictEventBus.reportEventTargetDeleted(mutation.eventId, mutation.eventId, generation)
            }
        }
        return false
    }

    private suspend fun emitAttendeeConflict(
        mutation: PendingAttendeeMutation,
        current: List<com.timeleaf.data.network.EventAttendeeDto>,
        generation: Long,
    ) {
        val event = eventDao.getEventByIdIncludingDeleted(mutation.eventId)
        if (event == null) {
            offlineCollaborationRepository?.retainAfterAuthorizationFailure(mutation.eventId)
            conflictEventBus.reportEventTargetDeleted(mutation.eventId, mutation.eventId, generation)
            return
        }
        val expectedIds = mutation.expectedAttendees.mapTo(mutableSetOf()) { it.userId }
        val desiredIds = mutation.desiredAttendees.mapTo(mutableSetOf()) { it.userId }
        conflictEventBus.emitEventConflict(
            EventConflictEvent(
                eventId = mutation.eventId,
                localEvent = event,
                serverEvent = event.copy(
                    participantIds = current.map { it.userId },
                    optionalParticipantIds = current.filter { it.isOptional }.map { it.userId },
                    attendeesLoaded = true,
                ),
                serverVersion = event.version,
                serverDeleted = false,
                localChanges = mapOf(
                    "attendee_roster_additions" to (desiredIds - expectedIds).sorted(),
                    "attendee_roster_removals" to (expectedIds - desiredIds).sorted(),
                ),
                serverState = mapOf(
                    "attendee_roster_conflict" to true,
                    "current_attendees" to current,
                ),
                serverSnapshotAvailable = true,
            ),
            generation,
        )
    }

    private fun attendeeDtosFromConflict(value: Any?): List<com.timeleaf.data.network.EventAttendeeDto>? {
        if (value == null) return null
        return runCatching {
            val json = com.google.gson.Gson().toJson(value)
            com.google.gson.Gson().fromJson<List<com.timeleaf.data.network.EventAttendeeDto>>(
                json,
                object : com.google.gson.reflect.TypeToken<List<com.timeleaf.data.network.EventAttendeeDto>>() {}.type,
            )
        }.getOrNull()
    }

    suspend fun resolveEventConflict(event: EventConflictEvent, serverWins: Boolean): Boolean {
        if (event.serverState["attendee_roster_conflict"] == true) {
            val collaboration = offlineCollaborationRepository ?: return false
            val generation = ConflictSessionBoundary.capture()
            if (event.sessionGeneration != generation || conflictEventBus.eventConflict(event.eventId) != event) {
                return false
            }
            val mutation = collaboration.pendingAttendeeMutation(event.eventId) ?: return false
            val server = attendeeDtosFromConflict(event.serverState["current_attendees"]) ?: return false
            if (serverWins) {
                collaboration.acceptServerAttendeeConflict(mutation, server)
                conflictEventBus.clearEventConflict(event, generation)
                return true
            }
            collaboration.rebaseAttendeeMutation(mutation, server)
            conflictEventBus.clearEventConflict(event, generation)
            val rebased = collaboration.pendingAttendeeMutation(event.eventId) ?: return false
            return attendeeMutex.withLock { flushAttendeeMutation(rebased, generation) }
        }
        val generation = ConflictSessionBoundary.capture()
        var retryConflict: EventConflictEvent? = null
        var retryTargetId = event.eventId
        val resolved = eventMutex.withLock {
            if (!ConflictSessionBoundary.isCurrent(generation) || event.sessionGeneration != generation) {
                return@withLock false
            }
            if (conflictEventBus.eventConflict(event.eventId) != event) return@withLock false
            val local = eventDao.getEventByIdIncludingDeleted(event.eventId) ?: return@withLock false
            if (local != event.localEvent || !local.isDirty) {
                if (local.isDirty) {
                    emitEventConflict(local, null, generation)
                }
                return@withLock false
            }

            if (serverWins) {
                val targetId = event.serverEvent?.id ?: event.eventId
                val response = try {
                    api.getEvent(targetId)
                } catch (failure: HttpException) {
                    if (failure.code() == 404) null else throw failure
                }
                if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
                val remote = response?.data?.takeIf { response.error == null }
                if (remote != null) {
                    val latest = remote.toEntity(isDirty = false)
                    if (!event.serverSnapshotAvailable || event.serverDeleted || event.serverVersion != latest.version) {
                        conflictEventBus.emitEventConflict(
                            event.copy(
                                serverEvent = latest,
                                serverVersion = latest.version,
                                serverDeleted = false,
                                serverState = eventState(latest),
                                serverSnapshotAvailable = true,
                            ),
                            generation,
                        )
                        return@withLock false
                    }
                    if (latest.id == local.id) {
                        if (!eventDao.replaceIfUnchanged(local, latest)) return@withLock false
                    } else {
                        val masterResponse = try {
                            api.getEvent(event.eventId)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            return@withLock false
                        }
                        val master = masterResponse.data?.takeIf { it.deletedAt == null }
                            ?.toEntity(isDirty = false) ?: return@withLock false
                        val occurrence = local.pendingOccurrenceStart ?: latest.occurrenceStart
                        val cleanMaster = master.copy(
                            recurrenceExceptions = occurrence?.toString()?.let {
                                (master.recurrenceExceptions + it).distinct()
                            } ?: master.recurrenceExceptions,
                            isDirty = false,
                            pendingScope = "this",
                            pendingOccurrenceStart = null,
                            pendingEventBaseValues = null,
                        )
                        if (!eventDao.applySyncedOccurrenceUpdate(local, cleanMaster, latest)) return@withLock false
                    }
                } else if (response?.error?.code in setOf("RESOURCE_NOT_FOUND", "NOT_FOUND") || response == null) {
                    if (!event.serverSnapshotAvailable || !event.serverDeleted) {
                        conflictEventBus.emitEventConflict(
                            event.copy(
                                serverEvent = null,
                                serverVersion = null,
                                serverDeleted = true,
                                serverState = mapOf("deleted" to true),
                                serverSnapshotAvailable = true,
                            ),
                            generation,
                        )
                        return@withLock false
                    }
                    if (!eventDao.deleteIfUnchanged(local)) return@withLock false
                } else {
                    return@withLock false
                }
                conflictEventBus.clearEventConflict(event, generation)
                true
            } else {
                val server = event.serverEvent
                val version = event.serverVersion ?: server?.version ?: return@withLock false
                if (!event.serverSnapshotAvailable || event.serverDeleted) return@withLock false
                val rebased = local.copy(
                    id = server?.id ?: local.id,
                    parentEventId = server?.parentEventId ?: local.parentEventId,
                    recurrenceRule = if (server?.id != null && server.id != local.id) null else local.recurrenceRule,
                    recurrenceSeriesId = server?.recurrenceSeriesId ?: local.recurrenceSeriesId,
                    occurrenceStart = server?.occurrenceStart ?: local.pendingOccurrenceStart ?: local.occurrenceStart,
                    version = version,
                    isDirty = true,
                    pendingEventBaseValues = null,
                )
                if (rebased.id == local.id) {
                    if (!eventDao.replaceIfUnchanged(local, rebased)) return@withLock false
                } else {
                    val masterDto = try {
                        api.getEvent(event.eventId).data
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    } ?: return@withLock false
                    val master = masterDto.toEntity(isDirty = false).copy(
                        recurrenceExceptions = (local.pendingOccurrenceStart?.toString()?.let {
                            masterDto.recurrenceExceptions.orEmpty() + it
                        } ?: masterDto.recurrenceExceptions.orEmpty()).distinct(),
                    )
                    if (!eventDao.applySyncedOccurrenceUpdate(local, master, rebased)) return@withLock false
                }
                retryTargetId = rebased.id
                conflictEventBus.clearEventConflict(event, generation)
                retryConflict = event.copy(localEvent = rebased, localChanges = eventChanges(rebased))
                conflictEventBus.emitEventConflict(checkNotNull(retryConflict), generation)
                true
            }
        }
        if (!resolved) return false
        if (serverWins) return true
        val retry = retryConflict ?: return false
        flushEvents(generation, retryTargetId, retry)
        if (!ConflictSessionBoundary.isCurrent(generation)) return false
        val latest = eventDao.getEventByIdIncludingDeleted(retryTargetId) ?: return true
        if (!latest.isDirty) {
            conflictEventBus.clearEventConflict(retry, generation)
            return true
        }
        if (conflictEventBus.eventConflict(event.eventId) == retry && latest != retry.localEvent) {
            conflictEventBus.emitEventConflict(
                retry.copy(localEvent = latest, localChanges = eventChanges(latest)),
                generation,
            )
        }
        return false
    }

    private suspend fun rejectEventPermission(event: com.timeleaf.data.db.entity.EventEntity, generation: Long) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val local = eventDao.getEventByIdIncludingDeleted(event.id)
        if (local != null && local.syncedAt == null && local.isDirty && !local.isDeleted) {
            if (eventDao.replaceIfUnchanged(local, local.copy(permissionBlocked = true))) {
                conflictEventBus.rejectEventPermission(event.id, event.title, generation, localDraft = true)
            }
            return
        }
        val serverEvent = try {
            api.getEvent(event.id).data
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: HttpException) {
            if (failure.code() == 403 || failure.code() == 404) null else throw failure
        }
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        if (serverEvent == null) eventDao.delete(event.id)
        else eventDao.upsert(serverEvent.toEntity(isDirty = false))
        conflictEventBus.rejectEventPermission(event.id, event.title, generation)
    }

    suspend fun retryPermissionBlockedEvent(eventId: String): Boolean {
        val unblocked = eventMutex.withLock {
            val event = eventDao.getEventByIdIncludingDeleted(eventId) ?: return@withLock false
            if (event.syncedAt != null || !event.isDirty || event.isDeleted || !event.permissionBlocked) {
                return@withLock false
            }
            eventDao.replaceIfUnchanged(event, event.copy(permissionBlocked = false))
        }
        if (!unblocked) return false
        val generation = ConflictSessionBoundary.capture()
        conflictEventBus.clearEventPermissionError(eventId, generation)
        flushEvents(generation)
        return eventDao.getEventByIdIncludingDeleted(eventId) == null
    }

    suspend fun flushTasks(taskId: String? = null) {
        replayTasks(taskId, null, ConflictSessionBoundary.capture())
    }

    private suspend fun replayTasks(taskId: String?, retryConflict: TaskConflictEvent?, generation: Long): Boolean = taskMutex.withLock {
        if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
        val dirty = taskDao.getDirtyTasks().filter { taskId == null || it.id == taskId }.toMutableList()
        var retrySucceeded = false
        fun acknowledgeRetry(id: String) {
            if (retryConflict != null && retryConflict.taskId == id &&
                conflictEventBus.taskConflict(id) == retryConflict) {
                conflictEventBus.clearTaskConflict(retryConflict, generation)
                retrySucceeded = ConflictSessionBoundary.isCurrent(generation)
            }
        }
        var index = 0
        while (index < dirty.size) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
            val task = dirty[index++]
            val existingConflict = conflictEventBus.taskConflict(task.id)
            if (existingConflict != null && task.isDeleted && existingConflict.serverDeleted()) {
                discardTaskDeletedOnBothSides(task, generation)
                continue
            }
            if (existingConflict != null) {
                if (existingConflict.localTask != task) {
                    conflictEventBus.emitTaskConflict(existingConflict.copy(
                        localTask = task, localChanges = taskChanges(task),
                    ), generation)
                    continue
                }
                if (existingConflict != retryConflict) continue
            }
            if (retryConflict != null && existingConflict != retryConflict) continue
            try {
                when {
                    task.isDeleted && (task.syncedAt != null || task.pendingScope == "all") -> {
                        if (task.syncedAt != null) {
                            val response = api.deleteTask(
                                task.id, task.pendingScope, task.pendingOccurrenceDueDate, task.version,
                            )
                            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
                            if (response.error?.code == "CONFLICT") {
                                emitTaskDeletionConflict(task, response.error.details, generation)
                                continue
                            }
                            if (response.error?.code in setOf("RESOURCE_NOT_FOUND", "NOT_FOUND")) {
                                discardTaskDeletedOnBothSides(task, generation)
                                continue
                            }
                            if (response.error != null) continue
                            // A scoped delete changes the master rather than deleting it.
                            if (task.recurrenceRule != null && task.pendingScope != "all") {
                                val date = com.timeleaf.util.parseApiLocalDate(task.pendingOccurrenceDueDate)
                                // The mutation succeeded even if the following pull fails.
                                // Never retry it with the old version or overwrite unrelated
                                // locally queued work while refreshing the changed master.
                                val stored = task.copy(isDirty = false, isDeleted = false, pendingTaskChanges = null,
                                    recurrenceExceptions = if (task.pendingScope == "this" && date != null)
                                        task.recurrenceExceptions + date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString()
                                        else task.recurrenceExceptions,
                                    recurrenceUntil = if (task.pendingScope == "this_and_future" && date != null)
                                        date.minusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC) else task.recurrenceUntil)
                                if (taskDao.replaceIfUnchanged(task, stored)) {
                                    acknowledgeRetry(task.id)
                                    refreshTaskFamily(task)
                                }
                                continue
                            }
                        }
                        val deleted = taskDao.deleteIfUnchanged(task)
                        if (deleted) acknowledgeRetry(task.id)
                        if (deleted && (task.recurrenceRule != null || task.parentTaskId != null || task.recurrenceSeriesId != null)) {
                            refreshTaskFamily(task)
                        }
                        if (deleted) conflictEventBus.clearTaskAssignmentError(task.id, generation)
                    }
                    task.syncedAt == null -> {
                        // Locally-created task — push as create.
                        val response = api.createTask(
                            mapOf(
                                "calendar_id" to task.calendarId,
                                "title" to task.title,
                                "description" to task.description,
                                "priority" to task.priority,
                                "status" to task.status,
                                "due_date" to task.dueDate,
                                "assigned_to" to task.assignedTo,
                                "assignee_ids" to task.assigneeIds,
                                "assignee_group_id" to task.assigneeGroupId,
                                "recurrence_rule" to task.recurrenceRule,
                                "recurrence_until" to task.recurrenceUntil?.toString(),
                                "reminder_offsets" to task.reminderOffsets.takeIf { it.isNotEmpty() },
                                "client_request_id" to task.id.removePrefix("local-"),
                            )
                        )
                        val created = response.data
                        if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
                        if (response.error?.code in setOf("FORBIDDEN", "VALIDATION_ERROR", "RESOURCE_NOT_FOUND")) {
                            conflictEventBus.rejectTaskAssignment(task.id, task.title, generation)
                        } else if (created != null && response.error == null) {
                            conflictEventBus.clearTaskAssignmentError(task.id, generation)
                            val pendingMutation = task.pendingTaskChanges != null ||
                                (task.isDeleted && task.pendingScope != "all")
                            val syncedTask = task.copy(
                                    id = created.id,
                                    createdBy = created.createdBy,
                                    version = created.version,
                                    syncedAt = java.time.Instant.now(),
                                    isDirty = pendingMutation,
                                    isDeleted = task.isDeleted || created.deletedAt != null,
                                    createdAt = java.time.Instant.parse(created.createdAt),
                                    updatedAt = java.time.Instant.parse(created.updatedAt),
                                    recurrenceRule = created.recurrenceRule,
                                    recurrenceSeriesId = created.recurrenceSeriesId,
                                    occurrenceDueDate = com.timeleaf.util.normalizeApiLocalDate(if (created.recurrenceRule != null) created.dueDate else created.occurrenceDueDate),
                                    seriesOrderDate = com.timeleaf.util.normalizeApiLocalDate(created.seriesOrderDate ?: if (created.recurrenceRule != null) created.occurrenceDueDate else null),
                                    recurrenceExceptions = created.recurrenceExceptions ?: emptyList(),
                                    recurrenceUntil = created.recurrenceUntil?.let { java.time.Instant.parse(it) },
                                    reminderOffsets = created.reminderOffsets ?: emptyList(),
                                )
                            if (taskDao.applySyncedCreate(task, syncedTask) && pendingMutation) dirty.add(syncedTask)
                        }
                    }
                    else -> {
                        val response = api.updateTask(
                            task.id,
                            scope = task.pendingScope,
                            occurrenceDueDate = task.pendingOccurrenceDueDate,
                            changes = mapOf(
                                "calendar_id" to task.calendarId,
                                "title" to task.title,
                                "scope" to task.pendingScope,
                                "occurrence_due_date" to task.pendingOccurrenceDueDate,
                                "description" to task.description,
                                "priority" to task.priority,
                                "status" to task.status,
                                "due_date" to task.dueDate,
                                "assigned_to" to task.assignedTo,
                                "assignee_ids" to task.assigneeIds,
                                "assignee_group_id" to task.assigneeGroupId,
                                "recurrence_rule" to task.recurrenceRule,
                                "recurrence_until" to task.recurrenceUntil?.toString(),
                                "parent_task_id" to task.parentTaskId,
                                "reminder_offsets" to task.reminderOffsets.takeIf { it.isNotEmpty() },
                                "version" to task.version,
                            ) + (task.pendingTaskChanges?.let { json ->
                                com.google.gson.Gson().fromJson<Map<String, Any?>>(json,
                                    object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type)
                            } ?: emptyMap())
                        )
                        if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
                        if (response.error?.code in setOf("FORBIDDEN", "VALIDATION_ERROR", "RESOURCE_NOT_FOUND")) {
                            conflictEventBus.rejectTaskAssignment(task.id, task.title, generation)
                        } else if (response.error?.code == "CONFLICT") {
                            emitTaskConflict(task, response.error.details, generation)
                        } else if (response.data != null && response.error == null) {
                            conflictEventBus.clearTaskAssignmentError(task.id, generation)
                            val saved = response.data
                            val stored = task.copy(
                                id = saved.id,
                                title = saved.title,
                                description = saved.description,
                                priority = saved.priority,
                                status = saved.status,
                                dueDate = com.timeleaf.util.normalizeApiLocalDate(saved.dueDate),
                                assignedTo = saved.assignedTo,
                                assigneeIds = saved.assigneeIds ?: listOfNotNull(saved.assignedTo),
                                assigneeGroupId = saved.assigneeGroupId,
                                recurrenceRule = saved.recurrenceRule,
                                recurrenceSeriesId = saved.recurrenceSeriesId,
                                occurrenceDueDate = com.timeleaf.util.normalizeApiLocalDate(if (saved.recurrenceRule != null) saved.dueDate else saved.occurrenceDueDate),
                                seriesOrderDate = com.timeleaf.util.normalizeApiLocalDate(saved.seriesOrderDate ?: if (saved.recurrenceRule != null) saved.occurrenceDueDate else null),
                                recurrenceExceptions = saved.recurrenceExceptions ?: emptyList(),
                                recurrenceUntil = saved.recurrenceUntil?.let { java.time.Instant.parse(it) },
                                parentTaskId = saved.parentTaskId,
                                reminderOffsets = saved.reminderOffsets ?: emptyList(),
                                syncedAt = java.time.Instant.now(),
                                isDirty = false,
                                pendingScope = "this",
                                pendingOccurrenceDueDate = null,
                                pendingTaskChanges = null,
                                version = saved.version,
                            )
                            if (taskDao.applySyncedUpdate(task, stored, saved.nextTask?.toEntity())) {
                                acknowledgeRetry(task.id)
                                if (saved.id != task.id) refreshTaskFamily(task)
                            }
                        }
                    }
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                if (failure is HttpException && failure.code() == 409) {
                    val details = runCatching {
                        val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
                        val envelope: Map<String, Any?> = com.google.gson.Gson().fromJson(
                            failure.response()?.errorBody()?.string(), type,
                        )
                        @Suppress("UNCHECKED_CAST")
                        ((envelope["error"] as? Map<String, Any?>)?.get("details") as? Map<String, Any?>)
                    }.getOrNull()
                    emitTaskConflict(task, details, generation)
                }
                if (failure is HttpException && failure.code() == 404 && task.isDeleted && task.syncedAt != null) {
                    discardTaskDeletedOnBothSides(task, generation)
                } else if (failure is HttpException && failure.code() in setOf(400, 403, 404)) {
                    conflictEventBus.rejectTaskAssignment(task.id, task.title, generation)
                }
            }
        }
        retrySucceeded
    }

    private suspend fun emitTaskDeletionConflict(
        task: TaskEntity,
        details: Map<String, Any?>?,
        generation: Long,
    ) = emitTaskConflict(task, details, generation)

    private suspend fun emitTaskConflict(task: TaskEntity, details: Map<String, Any?>?, generation: Long) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        @Suppress("UNCHECKED_CAST")
        var state = details?.get("current_server_state") as? Map<String, Any?> ?: details ?: emptyMap()
        val remote = try {
            val response = api.getTasks()
            if (response.error == null) response.data?.firstOrNull { it.id == task.id } else null
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            null
        }
        if (remote != null) state = taskState(remote)
        val serverDeleted = state["deleted"] == true || state["deleted_at"] != null
        val serverVersion = if (state["id"] == null || state["id"] == task.id)
            (state["version"] as? Number)?.toInt()?.takeIf { it > 0 } else null
        // Changes with the same outcome on both sides are not a sync conflict.
        if (task.isDeleted && serverDeleted) {
            discardTaskDeletedOnBothSides(task, generation)
            return
        }
        if (!task.isDeleted && !serverDeleted && remote != null && remote.deletedAt == null &&
            task.pendingTaskChanges == null
        ) {
            val server = remote.toEntity()
            if (task.hasSameValuesAs(server)) {
                if (taskDao.replaceIfUnchanged(task, server)) {
                    conflictEventBus.taskConflict(task.id)?.let { conflictEventBus.clearTaskConflict(it, generation) }
                    conflictEventBus.clearTaskAssignmentError(task.id, generation)
                }
                return
            }
        }
        conflictEventBus.emitTaskConflict(
            TaskConflictEvent(
                localChanges = taskChanges(task),
                serverState = state,
                taskId = task.id,
                serverVersion = serverVersion,
                localTask = task,
                serverSnapshotAvailable = remote != null || serverDeleted,
            ),
            generation,
        )
    }

    private fun TaskConflictEvent.serverDeleted(): Boolean =
        serverState["deleted"] == true || serverState["deleted_at"] != null

    private fun TaskEntity.hasSameValuesAs(server: TaskEntity): Boolean =
        calendarId == server.calendarId && title == server.title && description == server.description &&
            priority == server.priority && status == server.status && dueDate == server.dueDate &&
            assigneeIds.toSet() == server.assigneeIds.toSet() && assigneeGroupId == server.assigneeGroupId &&
            recurrenceRule == server.recurrenceRule && recurrenceUntil == server.recurrenceUntil &&
            parentTaskId == server.parentTaskId &&
            (reminderOffsets.isEmpty() || reminderOffsets == server.reminderOffsets)

    /** Deleted on both sides is the same outcome, not a sync conflict: settle it silently. */
    private suspend fun discardTaskDeletedOnBothSides(task: TaskEntity, generation: Long) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        if (!taskDao.deleteIfUnchanged(task)) return
        conflictEventBus.taskConflict(task.id)?.let { conflictEventBus.clearTaskConflict(it, generation) }
        conflictEventBus.clearTaskAssignmentError(task.id, generation)
        if (task.recurrenceRule != null || task.parentTaskId != null || task.recurrenceSeriesId != null) {
            refreshTaskFamily(task)
        }
    }

    private suspend fun currentTaskSnapshot(taskId: String, generation: Long): com.timeleaf.data.network.TaskDto? {
        if (!ConflictSessionBoundary.isCurrent(generation)) return null
        val response = api.getChanges(java.time.Instant.EPOCH.toString())
        if (response.error != null || !ConflictSessionBoundary.isCurrent(generation)) return null
        return response.data?.tasks?.firstOrNull { it.id == taskId }
    }

    private fun taskForRecreation(task: TaskEntity): TaskEntity {
        val changes = task.pendingTaskChanges?.let { json ->
            runCatching {
                val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
                com.google.gson.Gson().fromJson<Map<String, Any?>>(json, type)
            }.getOrNull()
        } ?: emptyMap()
        val occurrence = com.timeleaf.util.parseApiLocalDate(task.pendingOccurrenceDueDate)
        val recurringOccurrence = task.recurrenceRule != null && task.pendingScope == "this"
        fun changedString(name: String, fallback: String?): String? =
            if (name in changes) changes[name] as? String else fallback
        val assignedTo = changedString("assigned_to", task.assignedTo)
        val assigneeIds = (changes["assignee_ids"] as? List<*>)
            ?.filterIsInstance<String>() ?: task.assigneeIds
        val dueDate = if (recurringOccurrence || task.pendingScope == "this_and_future" && task.recurrenceRule != null) {
            changedString("due_date", occurrence?.toString() ?: task.dueDate)
        } else {
            changedString("due_date", task.dueDate)
        }
        return task.copy(
            id = "local-${java.util.UUID.randomUUID()}",
            calendarId = changedString("calendar_id", task.calendarId) ?: task.calendarId,
            title = changedString("title", task.title) ?: task.title,
            description = if ("description" in changes) changes["description"] as? String else task.description,
            priority = changedString("priority", task.priority) ?: task.priority,
            status = changedString("status", task.status) ?: task.status,
            dueDate = dueDate,
            assignedTo = assignedTo,
            assigneeIds = assigneeIds,
            assigneeGroupId = if ("assignee_group_id" in changes) {
                changes["assignee_group_id"] as? String
            } else task.assigneeGroupId,
            recurrenceRule = if (recurringOccurrence) null else
                changedString("recurrence_rule", task.recurrenceRule),
            recurrenceSeriesId = null,
            occurrenceDueDate = null,
            seriesOrderDate = null,
            parentTaskId = null,
            recurrenceExceptions = if (recurringOccurrence || task.pendingScope == "this_and_future") {
                emptyList()
            } else task.recurrenceExceptions,
            syncedAt = null,
            isDirty = true,
            isDeleted = false,
            version = 1,
            pendingScope = "all",
            pendingOccurrenceDueDate = null,
            pendingTaskChanges = null,
            updatedAt = java.time.Instant.now(),
        )
    }

    private fun taskChanges(task: TaskEntity): Map<String, Any?> {
        val changes = if (task.isDeleted) mapOf("delete" to true, "title" to task.title) else mapOf(
            "title" to task.title, "description" to task.description, "priority" to task.priority,
            "status" to task.status, "due_date" to task.dueDate, "calendar_id" to task.calendarId,
            "assigned_to" to task.assignedTo, "assignee_ids" to task.assigneeIds,
            "assignee_group_id" to task.assigneeGroupId, "recurrence_rule" to task.recurrenceRule,
            "recurrence_until" to task.recurrenceUntil?.toString(), "reminder_offsets" to task.reminderOffsets,
            "parent_task_id" to task.parentTaskId,
        ) + (task.pendingTaskChanges?.let {
            runCatching {
                com.google.gson.Gson().fromJson<Map<String, Any?>>(it,
                    object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type)
            }.getOrNull()
        } ?: emptyMap())
        return changes + mapOf("scope" to task.pendingScope, "occurrence_due_date" to task.pendingOccurrenceDueDate)
    }

    /** Returns false if the displayed conflict became stale or a server snapshot is unavailable. */
    suspend fun resolveTaskConflict(event: TaskConflictEvent, serverWins: Boolean): Boolean {
        val generation = ConflictSessionBoundary.capture()
        var retry: TaskConflictEvent? = null
        var retryCreateId: String? = null
        val resolved = taskMutex.withLock {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
            if (event.sessionGeneration != generation) return@withLock false
            if (conflictEventBus.taskConflict(event.taskId) != event) return@withLock false
            val local = taskDao.getTaskByIdIncludingDeleted(event.taskId) ?: return@withLock false
            if (local != event.localTask || !local.isDirty) {
                if (local.isDirty) conflictEventBus.emitTaskConflict(event.copy(localTask = local, localChanges = taskChanges(local)), generation)
                return@withLock false
            }
            val serverDeleted = event.serverState["deleted"] == true || event.serverState["deleted_at"] != null
            if (serverDeleted) {
                if (!event.serverSnapshotAvailable) return@withLock false
                val remote = currentTaskSnapshot(event.taskId, generation) ?: return@withLock false
                if (remote.deletedAt == null || remote.version != event.serverVersion) {
                    conflictEventBus.emitTaskConflict(event.copy(
                        serverState = taskState(remote),
                        serverVersion = remote.version,
                        serverSnapshotAvailable = true,
                    ), generation)
                    return@withLock false
                }
                if (serverWins || local.isDeleted) {
                    if (!taskDao.deleteIfUnchanged(local)) return@withLock false
                    conflictEventBus.clearTaskConflict(event, generation)
                    conflictEventBus.clearTaskAssignmentError(event.taskId, generation)
                } else {
                    val replacement = taskForRecreation(local)
                    if (!taskDao.replaceWithLocalCreateIfUnchanged(local, replacement)) return@withLock false
                    conflictEventBus.clearTaskConflict(event, generation)
                    retryCreateId = replacement.id
                }
            } else if (serverWins) {
                val response = api.getTasks()
                if (!ConflictSessionBoundary.isCurrent(generation)) return@withLock false
                val remote = response.data?.firstOrNull { it.id == event.taskId }
                if (response.error != null || remote == null || remote.deletedAt != null) return@withLock false
                if (!event.serverSnapshotAvailable || event.serverVersion != remote.version) {
                    conflictEventBus.emitTaskConflict(event.copy(
                        serverState = taskState(remote), serverVersion = remote.version,
                        serverSnapshotAvailable = true,
                    ), generation)
                    return@withLock false
                }
                if (!taskDao.replaceIfUnchanged(local, remote.toEntity())) return@withLock false
                conflictEventBus.clearTaskConflict(event, generation)
            } else {
                if (!event.serverSnapshotAvailable) return@withLock false
                val version = event.serverVersion ?: return@withLock false
                val rebased = local.copy(version = version)
                if (!taskDao.replaceIfUnchanged(local, rebased)) return@withLock false
                val rebasedConflict = event.copy(localTask = rebased)
                retry = rebasedConflict
                conflictEventBus.emitTaskConflict(rebasedConflict, generation)
            }
            true
        }
        if (!resolved) return false
        if (retryCreateId != null) {
            replayTasks(checkNotNull(retryCreateId), null, generation)
            return true
        }
        return retry?.let { replayTasks(event.taskId, it, generation) } ?: true
    }

    private fun taskState(task: com.timeleaf.data.network.TaskDto): Map<String, Any?> = mapOf(
        "id" to task.id, "title" to task.title, "description" to task.description,
        "priority" to task.priority, "status" to task.status, "due_date" to task.dueDate,
        "calendar_id" to task.calendarId, "assigned_to" to task.assignedTo,
        "assignee_ids" to task.assigneeIds, "assignee_group_id" to task.assigneeGroupId,
        "recurrence_rule" to task.recurrenceRule, "recurrence_until" to task.recurrenceUntil,
        "parent_task_id" to task.parentTaskId, "reminder_offsets" to task.reminderOffsets,
        "recurrence_series_id" to task.recurrenceSeriesId, "occurrence_due_date" to task.occurrenceDueDate,
        "series_order_date" to task.seriesOrderDate, "recurrence_exceptions" to task.recurrenceExceptions,
        "deleted_at" to task.deletedAt, "deleted" to (task.deletedAt != null),
        "version" to task.version,
    )

    private suspend fun refreshTaskFamily(changed: TaskEntity) {
        try {
            val response = api.getTasks()
            val remote = response.data ?: return
            if (response.error != null) return
            val root = changed.parentTaskId ?: changed.id
            val seriesId = changed.recurrenceSeriesId ?: changed.parentTaskId ?: changed.id
            val family = remote.filter {
                it.id == root || it.parentTaskId == root || it.id == changed.id ||
                    it.recurrenceSeriesId == seriesId
            }
            val local = taskDao.getActiveTasks()
            for (task in family) {
                taskDao.upsertRemoteIfClean(task.toEntity())
            }
            val present = family.map { it.id }.toSet()
            // Named fields avoid coupling this predicate to TaskEntity's positional column order.
            @Suppress("DestructuringDeclaration")
            for (task in local) {
                if ((task.id == root || task.parentTaskId == root || task.id == changed.id ||
                        task.recurrenceSeriesId == seriesId) &&
                    task.id !in present && !task.isDirty) taskDao.deleteRemoteIfClean(task.id)
            }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            // The successful mutation is already clean; regular sync will refresh it.
        }
    }

    private suspend fun flushNotifications(generation: Long = ConflictSessionBoundary.capture()) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val context = context ?: return
        val ownerUserId = SessionStore.userId(context) ?: return
        val dirty = notificationDao.getDirty(ownerUserId)
        // Only id and readAt matter; keep named fields instead of skipping intervening columns.
        @Suppress("DestructuringDeclaration")
        for (n in dirty) {
            try {
                if (!ConflictSessionBoundary.isCurrent(generation) || SessionStore.userId(context) != ownerUserId) return
                if (n.readAt != null) {
                    val response = api.markNotificationRead(n.id)
                    if (response.error != null || !ConflictSessionBoundary.isCurrent(generation)) continue
                }
                notificationDao.clearDirty(n.id, ownerUserId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep in queue for next sync
            }
        }
    }
}

private fun com.timeleaf.domain.model.EventReminderRule.toApiValue(): Map<String, Any?> = mapOf(
    "mode" to mode,
    "reminder_offsets" to reminderOffsets,
    "time_of_day" to timeOfDay,
    "repeat_minutes" to repeatMinutes,
)
