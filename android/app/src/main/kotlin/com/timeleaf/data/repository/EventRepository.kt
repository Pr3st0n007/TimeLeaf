package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.ExplicitJsonNull
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventReminderRule
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.RecurrenceRule
import retrofit2.HttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.util.UUID
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val eventJson = com.google.gson.Gson()

/**
 * Captures all editable fields of an event. Used by both create and
 * update flows so the editor screen has a single payload type.
 */
data class EventDraft(
    val calendarId: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean,
    val location: String?,
    val url: String?,
    val labelColor: String?,
    val recurrenceRule: String?,
    val recurrenceUntil: Instant?,
    val reminderOffsets: List<Int>,
    val status: EventStatus,
    val pinned: Boolean = false,
    val participantIds: List<String> = emptyList(),
    val optionalParticipantIds: List<String> = emptyList(),
    val attendeeSelectionLoaded: Boolean = false,
    val attendeeGroupId: String? = null,
    val baseValues: Map<String, Any?>? = null,
    val eventReminderDefault: EventReminderRule? = null,
)

enum class EventDeleteResult { SERVER_CONFIRMED, PENDING_SYNC }
class EventTargetDeletedException : RuntimeException()
data class EventParticipantSelection(val participantIds: Set<String>, val optionalParticipantIds: Set<String>)
private const val MAX_PARALLEL_REFRESH_REQUESTS = 4

data class EventRangeRefreshResult(val refreshedCalendarIds: Set<String>, val failedCalendarIds: Set<String>)
data class PeopleEventsResult(val events: List<Event>, val isCached: Boolean)

@Singleton
class EventRepository @Inject constructor(
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
    private val reminderScheduler: ReminderScheduler,
    private val mutationQueue: MutationQueue,
    private val offlineCollaborationRepository: OfflineCollaborationRepository? = null,
) {
    suspend fun cachedParticipantSelection(eventId: String): EventParticipantSelection? {
        val entity = eventDao.getEventByIdIncludingDeleted(eventId) ?: return null
        if (!entity.attendeesLoaded) return null
        return EventParticipantSelection(entity.participantIds.toSet(), entity.optionalParticipantIds.toSet())
    }

    suspend fun cacheParticipantSelection(eventId: String, attendees: List<EventAttendeeDto>) {
        val entity = eventDao.getEventByIdIncludingDeleted(eventId) ?: return
        // A queued roster change is the user's intent; the server roster must not replace it.
        if (entity.attendeeSyncPending) return
        val participantIds = attendees.map { it.userId }.distinct()
        val optionalParticipantIds = attendees.filter { it.isOptional }.map { it.userId }.distinct()
        // filterPersonIds stays as synced: unlike this roster it excludes people who declined.
        eventDao.upsert(entity.copy(
            participantIds = participantIds,
            optionalParticipantIds = optionalParticipantIds,
            attendeesLoaded = true,
        ))
        offlineCollaborationRepository?.cacheEventAttendees(eventId, attendees)
    }

    fun getEventsInRange(from: Instant, to: Instant): Flow<List<Event>> {
        return eventDao.getEventsInRange(from, to).map { entities ->
            entities.flatMap { it.occurrencesIn(from, to) }
        }.flowOn(Dispatchers.Default)
    }

    /** Expands a stored row into its visible occurrences, accounting for pending scoped deletions. */
    private fun EventEntity.occurrencesIn(from: Instant, to: Instant): List<Event> {
        val master = toDomain()
        val rule = RecurrenceRule.parseOrNull(recurrenceRule) ?: return listOf(master)
        val duration = java.time.Duration.between(startAt, endAt)
        val exceptions = recurrenceExceptions.mapNotNull {
            runCatching { Instant.parse(it) }.getOrNull()
        }.toMutableSet()
        if (isDeleted && pendingScope == "this") {
            pendingOccurrenceStart?.let(exceptions::add)
        }
        val seriesEnd = if (isDeleted && pendingScope == "this_and_future") {
            pendingOccurrenceStart?.minusMillis(1) ?: recurrenceUntil
        } else {
            recurrenceUntil
        }
        return rule.expand(startAt, from, to, zoneId = java.time.ZoneOffset.UTC).asSequence()
            .filter { occurrenceStart -> occurrenceStart !in exceptions }
            .filter { occurrenceStart -> seriesEnd == null || occurrenceStart <= seriesEnd }
            .map { occurrenceStart ->
                master.copy(
                    startAt = occurrenceStart,
                    endAt = occurrenceStart.plus(duration),
                    occurrenceStartAt = occurrenceStart
                )
            }.toList()
    }

    /**
     * Refreshes events for the given calendars in [from, to] by fetching from the API
     * and reconciling the local DB against the authoritative server response.
     *
     * The server's list endpoint only returns non-deleted events, so any local
     * single (non-recurring) event in the window that the server no longer
     * returns has been deleted remotely and is removed. This prevents events
     * that were resurrected by an in-flight refresh (whose upsert landed after a
     * deletion) from lingering forever in the UI. Local dirty events and
     * recurring masters are never touched; events synced after this refresh
     * started (e.g. via SSE) are excluded from deletion to avoid a
     * creation/refresh race removing a freshly created event.
     */
    suspend fun refresh(calendarIds: List<String>, from: Instant, to: Instant): EventRangeRefreshResult {
        if (calendarIds.isEmpty()) return EventRangeRefreshResult(emptySet(), emptySet())
        val now = Instant.now()
        // Calendars and their series masters are fetched concurrently, bounded across the whole refresh.
        val requests = Semaphore(MAX_PARALLEL_REFRESH_REQUESTS)
        val results = coroutineScope {
            calendarIds.distinct()
                .map { calendarId -> async { calendarId to refreshCalendar(calendarId, from, to, now, requests) } }
                .awaitAll()
        }
        return EventRangeRefreshResult(
            refreshedCalendarIds = results.filter { it.second }.mapTo(mutableSetOf()) { it.first },
            failedCalendarIds = results.filterNot { it.second }.mapTo(mutableSetOf()) { it.first },
        )
    }

    /** Refreshes one calendar's window; false when the calendar or one of its series could not be fetched. */
    private suspend fun refreshCalendar(
        calendarId: String,
        from: Instant,
        to: Instant,
        now: Instant,
        requests: Semaphore,
    ): Boolean {
        val response = try {
            requests.withPermit { api.getEvents(calendarId, from.toString(), to.toString()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId", e)
            return false
        }
        if (response.error != null) {
            android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: ${response.error.message}")
            return false
        }
        val responseEvents = response.data
        if (responseEvents == null) {
            android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: response data missing")
            return false
        }
        val dtos = coroutineScope {
            responseEvents.distinctBy { it.id }.map { row ->
                async {
                    // List rows are occurrences, not series masters. Their dates cannot be used as DTSTART.
                    if (row.recurrenceRule.isNullOrBlank()) {
                        row
                    } else {
                        val master = try {
                            val result = requests.withPermit { api.getEvent(row.id) }
                            result.data.takeIf { result.error == null }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        master?.takeIf { it.id == row.id && it.calendarId == calendarId }
                    }
                }
            }.awaitAll()
        }
        for (dto in dtos.filterNotNull()) {
            val entity = dto.toEntity(syncedAt = now)
            if (entity.canEdit) eventDao.upsertRemoteIfClean(entity)
            else eventDao.upsert(entity)
        }

        // Reconcile remote deletions: drop local non-recurring, non-dirty
        // events in this window that the server no longer returns.
        val serverIds = responseEvents.mapTo(HashSet()) { it.id }
        val staleIds = eventDao.getReconcilableIdsInRange(calendarId, from, to, now)
            .filter { it !in serverIds }
        if (staleIds.isNotEmpty()) {
            eventDao.deleteCleanByIds(staleIds, now)
        }
        return dtos.none { it == null }
    }

    /**
     * Events attended by the given people. The server projection is authoritative while online and
     * is never written to the local store: it is expanded per occurrence and may be restricted, so
     * storing it would replace series masters and leak filter-only rows into the unfiltered views.
     * Pending local work replaces the server row of the same event so offline changes stay visible.
     */
    suspend fun eventsForPeople(
        personIds: Set<String>,
        from: Instant,
        to: Instant,
        match: String,
    ): PeopleEventsResult {
        val local = eventDao.getEventsInRange(from, to).first()
        // filterPersonIds mirrors the server filter (declined people excluded) and is set for local drafts.
        fun EventEntity.matchesPeople(): Boolean =
            if (match == "all") personIds.all { it in filterPersonIds } else personIds.any { it in filterPersonIds }
        val remote = try {
            val response = api.getPeopleEvents(personIds.sorted().joinToString(","), from.toString(), to.toString(), match)
            response.error?.let { throw ApiFailureException(it.code) }
            checkNotNull(response.data) { "People events response missing" }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (!failure.isConnectivityFailure() || local.isEmpty()) throw failure
            return PeopleEventsResult(
                local.filter { it.matchesPeople() }.flatMap { it.occurrencesIn(from, to) },
                true,
            )
        }
        val pendingIds = eventDao.getDirtyEvents().mapTo(HashSet()) { it.id }
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val now = Instant.now()
        val pending = local.filter { entity ->
            entity.isDirty && (entity.matchesPeople() || (!entity.attendeeSyncPending && entity.id in remoteIds))
        }.flatMap { it.occurrencesIn(from, to) }
        val synced = remote.filter { it.id !in pendingIds }.map { it.toEntity(now, false).toDomain() }
        return PeopleEventsResult(synced + pending, false)
    }

    private fun Throwable.isConnectivityFailure(): Boolean = when (this) {
        is IOException -> true
        is HttpException -> code() == 408 || code() == 429 || code() >= 500
        else -> false
    }

    /**
     * Offline-first create. Writes the event with `isDirty=true` locally,
     * then attempts the API call. On success the local row is replaced
     * with the server id/version and cleared of the dirty flag.
     */
    suspend fun createEvent(draft: EventDraft, createdBy: String = ""): String {
        val tempId = UUID.randomUUID().toString()
        val generation = ConflictSessionBoundary.capture()
        return mutationQueue.withEventMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation tempId
            val now = Instant.now()
            val entity = EventEntity(
                id = tempId,
                calendarId = draft.calendarId,
                createdBy = createdBy,
                title = draft.title,
                description = draft.description,
                startAt = draft.startAt,
                endAt = draft.endAt,
                allDay = draft.allDay,
                location = draft.location,
                url = draft.url,
                labelColor = draft.labelColor,
                recurrenceRule = draft.recurrenceRule,
                recurrenceUntil = draft.recurrenceUntil
                    ?: RecurrenceRule.parseOrNull(draft.recurrenceRule)?.until,
                parentEventId = null,
                reminderOffsets = draft.reminderOffsets,
                eventReminderDefault = draft.eventReminderDefault,
                pinned = draft.pinned,
                status = draft.status.apiValue(),
                version = 1,
                syncedAt = null,
                isDirty = true,
                createdAt = now,
                updatedAt = now,
                canEdit = true,
                participantIds = draft.participantIds.distinct(),
                optionalParticipantIds = draft.optionalParticipantIds.distinct(),
                attendeeGroupId = draft.attendeeGroupId,
                filterPersonIds = draft.participantIds.distinct(),
                attendeesLoaded = draft.attendeeSelectionLoaded,
            )
            eventDao.upsert(entity)
            reminderScheduler.schedule(entity, now)

            val response = try {
                api.createEvent(draft.toApiPayload() + mapOf(
                    "client_request_id" to tempId,
                    "participant_ids" to draft.participantIds.distinct(),
                    "optional_participant_ids" to draft.optionalParticipantIds.distinct(),
                ))
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: HttpException) {
                if (failure.code() < 500) throw failure
                return@withEventMutation tempId
            } catch (failure: IOException) {
                return@withEventMutation tempId
            }
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation tempId
            response.error?.let { throw ApiFailureException(it.code) }
            val dto = checkNotNull(response.data) { "Event create response missing" }
            val synced = entity.copy(
                id = dto.id,
                createdBy = dto.createdBy,
                version = dto.version,
                recurrenceSeriesId = dto.recurrenceSeriesId ?: dto.id,
                seriesVersion = dto.seriesVersion,
                isDirty = false,
                syncedAt = now,
            )
            if (eventDao.applySyncedCreate(entity, synced)) {
                reminderScheduler.cancel(tempId, draft.reminderOffsets)
                reminderScheduler.schedule(synced, now)
                dto.id
            } else {
                tempId
            }
        }
    }

    /**
     * Offline-first update. Stages the change locally (with the edit scope
     * the user picked) and triggers the API call. On a successful response
     * the row is updated to the server version and cleared.
     */
    suspend fun updateEvent(
        eventId: String,
        draft: EventDraft,
        scope: EventEditScope = EventEditScope.THIS,
        occurrenceStart: Instant? = null,
    ): String? {
        val generation = ConflictSessionBoundary.capture()
        return mutationQueue.withEventMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation null
        val existing = eventDao.getEventById(eventId) ?: return@withEventMutation null
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        val now = Instant.now()
        val baseValues = draft.baseValues ?: existing.toApiValues()
        val participantChanged = draft.attendeeSelectionLoaded &&
            (draft.participantIds.toSet() != existing.participantIds.toSet() ||
                draft.optionalParticipantIds.toSet() != existing.optionalParticipantIds.toSet())
        val participantMutationQueued = if (
            participantChanged && existing.syncedAt != null && offlineCollaborationRepository != null
        ) {
            offlineCollaborationRepository.stageParticipantSelection(
                eventId,
                draft.participantIds.toSet(),
                draft.optionalParticipantIds.toSet(),
            )
        } else false
        val participantState = if (participantMutationQueued) {
            eventDao.getEventByIdIncludingDeleted(eventId) ?: existing
        } else existing
        val eventFieldsChanged = existing.hasEditableChanges(draft)
        // The editor shows an occurrence; an unchanged time must not re-anchor the whole series there.
        val keepsSeriesTiming = scope == EventEditScope.ALL && existing.recurrenceRule != null &&
            baseValues["start_at"]?.toString()?.let { runCatching { Instant.parse(it) }.getOrNull() } == draft.startAt &&
            baseValues["end_at"]?.toString()?.let { runCatching { Instant.parse(it) }.getOrNull() } == draft.endAt
        val stagedBaseValues = if (keepsSeriesTiming) {
            baseValues + mapOf("start_at" to existing.startAt.toString(), "end_at" to existing.endAt.toString())
        } else baseValues
        val staged = participantState.copy(
            calendarId = draft.calendarId,
            title = draft.title,
            description = draft.description,
            startAt = if (keepsSeriesTiming) existing.startAt else draft.startAt,
            endAt = if (keepsSeriesTiming) existing.endAt else draft.endAt,
            allDay = draft.allDay,
            location = draft.location,
            url = draft.url,
            labelColor = draft.labelColor,
            recurrenceRule = draft.recurrenceRule,
            recurrenceUntil = draft.recurrenceUntil
                ?: RecurrenceRule.parseOrNull(draft.recurrenceRule)?.until,
            reminderOffsets = draft.reminderOffsets,
            eventReminderDefault = draft.eventReminderDefault ?: existing.eventReminderDefault,
            effectiveReminder = if (
                draft.eventReminderDefault != null &&
                draft.eventReminderDefault != existing.eventReminderDefault
            ) null else participantState.effectiveReminder,
            pinned = draft.pinned,
            status = draft.status.apiValue(),
            participantIds = if (draft.attendeeSelectionLoaded) draft.participantIds.distinct() else existing.participantIds,
            optionalParticipantIds = if (draft.attendeeSelectionLoaded) {
                draft.optionalParticipantIds.distinct()
            } else existing.optionalParticipantIds,
            filterPersonIds = if (draft.attendeeSelectionLoaded) {
                draft.participantIds.distinct()
            } else existing.filterPersonIds,
            attendeesLoaded = existing.attendeesLoaded || draft.attendeeSelectionLoaded,
            attendeeGroupId = if (draft.attendeeSelectionLoaded) draft.attendeeGroupId else existing.attendeeGroupId,
            attendeeSyncPending = participantState.attendeeSyncPending ||
                participantChanged && existing.syncedAt == null ||
                draft.attendeeSelectionLoaded && draft.attendeeGroupId != existing.attendeeGroupId,
            isDirty = existing.isDirty || eventFieldsChanged ||
                participantChanged && (!participantMutationQueued || participantState.attendeeSyncPending),
            pendingScope = if (eventFieldsChanged) scope.apiValue else existing.pendingScope,
            pendingOccurrenceStart = if (eventFieldsChanged) occurrenceStart else existing.pendingOccurrenceStart,
            pendingEventBaseValues = if (eventFieldsChanged) eventJson.toJson(stagedBaseValues) else existing.pendingEventBaseValues,
            updatedAt = now,
        )
        if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation null
        eventDao.upsert(staged)
        reminderScheduler.schedule(staged, now)
        if (!eventFieldsChanged && participantMutationQueued) {
            mutationQueue.flushAttendeeMutations(generation)
            return@withEventMutation eventId
        }

        suspend fun restoreAfterPermissionDenial() {
            val readOnly = existing.copy(isDirty = false, canEdit = false)
            eventDao.upsert(readOnly)
            reminderScheduler.schedule(readOnly, now)
        }

        return@withEventMutation try {
            val response = api.updateEvent(
                id = eventId,
                scope = scope.apiValue,
                occurrenceStart = occurrenceStart?.toString(),
                changes = draft.toApiPayload(version = existing.version, baseValues = baseValues),
            )
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation null
            if (response.error?.code == "FORBIDDEN") {
                restoreAfterPermissionDenial()
                throw ApiFailureException("FORBIDDEN")
            }
            if (response.error?.details?.get("reason") == "target_deleted") {
                discardDeletedTarget(staged, generation)
                throw EventTargetDeletedException()
            }
            val updatedId = response.data?.let { dto ->
                val persisted = eventDao.getEventByIdIncludingDeleted(staged.id) ?: return@withEventMutation null
                if (!acknowledgeUpdate(persisted, existing, dto, scope, occurrenceStart, now)) {
                    return@withEventMutation null
                }
                if (participantMutationQueued) mutationQueue.flushAttendeeMutations(generation)
                dto.id
            }
            if (response.error != null) {
                mutationQueue.reportEventConflict(eventId, response.error.details, generation)
            }
            updatedId
        } catch (failure: ApiFailureException) {
            throw failure
        } catch (failure: EventTargetDeletedException) {
            throw failure
        } catch (failure: HttpException) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation null
            if (failure.code() == 403) {
                restoreAfterPermissionDenial()
                throw ApiFailureException("FORBIDDEN")
            }
            val details = parseApiErrorDetails(failure)
            if (details?.get("reason") == "target_deleted") {
                discardDeletedTarget(
                    eventDao.getEventByIdIncludingDeleted(staged.id) ?: staged,
                    generation,
                )
                throw EventTargetDeletedException()
            }
            if (failure.code() == 409) {
                mutationQueue.reportEventConflict(eventId, details, generation)
            }
            if (failure.code() == 400 || failure.code() == 422) {
                // A rejected edit can never succeed on retry: restore and let the editor report it.
                if (eventDao.replaceIfUnchanged(staged, participantState)) {
                    reminderScheduler.schedule(participantState, now)
                }
                throw failure
            }
            null
        } catch (_: Exception) {
            // Stay dirty for retry by MutationQueue.
            null
        }
        }
    }

    private suspend fun discardDeletedTarget(
        staged: EventEntity,
        generation: Long,
    ) {
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val current = eventDao.getEventByIdIncludingDeleted(staged.id) ?: return
        val remote = try {
            api.getEvent(current.id).data
                ?.takeIf { remote -> remote.deletedAt == null }
                ?.toEntity(isDirty = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (remote == null && current.pendingOccurrenceStart == null) {
            eventDao.deleteIfUnchanged(current)
            return
        }
        val restored = (remote ?: current.restoredFromBase()).let { clean ->
            val occurrence = current.pendingOccurrenceStart
            if (occurrence != null) clean.copy(
                recurrenceExceptions = (clean.recurrenceExceptions + occurrence.toString()).distinct(),
            ) else clean
        }
        eventDao.replaceIfUnchanged(current, restored.copy(
            pendingScope = "this",
            pendingOccurrenceStart = null,
            pendingEventBaseValues = null,
            isDirty = false,
            isDeleted = false,
        ))
    }

    private suspend fun acknowledgeUpdate(
        persisted: EventEntity,
        original: EventEntity,
        dto: EventDto,
        scope: EventEditScope,
        occurrenceStart: Instant?,
        syncedAt: Instant,
    ): Boolean {
        val dtoEntity = dto.toEntity(syncedAt, isDirty = false).copy(
            participantIds = persisted.participantIds,
            optionalParticipantIds = persisted.optionalParticipantIds,
            filterPersonIds = persisted.filterPersonIds,
            attendeesLoaded = persisted.attendeesLoaded,
            attendeeSyncPending = persisted.attendeeSyncPending,
            isDirty = persisted.attendeeSyncPending,
            pendingEventBaseValues = null,
        )
        if (dto.id == persisted.id) {
            return eventDao.replaceIfUnchanged(
                persisted,
                dtoEntity.copy(
                    recurrenceSeriesId = dtoEntity.recurrenceSeriesId ?: persisted.recurrenceSeriesId,
                    seriesVersion = dtoEntity.seriesVersion ?: persisted.seriesVersion,
                    pendingScope = "this",
                    pendingOccurrenceStart = null,
                ),
            )
        }
        if (scope != EventEditScope.THIS && original.isIndividuallyEditedOccurrence()) {
            return acknowledgeSeriesEditFromOccurrence(
                api, eventDao, persisted, dto, scope.apiValue, occurrenceStart, syncedAt,
            )
        }
        if (scope == EventEditScope.THIS && original.recurrenceRule != null && occurrenceStart != null) {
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
                        occurrenceStart.toString()
                ).distinct(),
                isDirty = false,
                isDeleted = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                pendingEventBaseValues = null,
                syncedAt = syncedAt,
                participantIds = original.participantIds,
                optionalParticipantIds = original.optionalParticipantIds,
                filterPersonIds = original.filterPersonIds,
                attendeesLoaded = original.attendeesLoaded,
                attendeeSyncPending = original.attendeeSyncPending,
                attendeeGroupId = original.attendeeGroupId,
            )
            return eventDao.applySyncedOccurrenceUpdate(persisted, master, dtoEntity)
        }
        if (scope == EventEditScope.THIS_AND_FUTURE && occurrenceStart != null) {
            val previous = original.copy(
                recurrenceUntil = occurrenceStart.minusMillis(1),
                isDirty = false,
                isDeleted = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                pendingEventBaseValues = null,
                version = original.version + 1,
                syncedAt = syncedAt,
            )
            return eventDao.applySyncedSeriesSplit(persisted, previous, dtoEntity)
        }
        return eventDao.replaceIfUnchanged(persisted, dtoEntity)
    }

    /**
     * Offline-first delete. Locally marks the row deleted (and, for a
     * recurring instance, records the user's scope choice). The API call
     * is best-effort; the MutationQueue retries on failure.
     */
    suspend fun deleteEvent(
        eventId: String,
        scope: EventEditScope = EventEditScope.THIS,
        occurrenceStart: Instant? = null,
    ): EventDeleteResult {
        val generation = ConflictSessionBoundary.capture()
        return mutationQueue.withEventMutation {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation EventDeleteResult.PENDING_SYNC
        val existing = eventDao.getEventById(eventId)
            ?: return@withEventMutation EventDeleteResult.SERVER_CONFIRMED
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        val staged = existing.copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = scope.apiValue,
            pendingOccurrenceStart = occurrenceStart,
            updatedAt = Instant.now(),
        )
        if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation EventDeleteResult.PENDING_SYNC
        eventDao.upsert(staged)
        // Room stores timestamps with millisecond precision, so acknowledge against the stored row.
        val persisted = eventDao.getEventByIdIncludingDeleted(eventId) ?: staged
        reminderScheduler.cancel(eventId, existing.reminderOffsets)
        suspend fun restoreAfterRejection(permissionDenied: Boolean = false) {
            val restored = if (permissionDenied) existing.copy(isDirty = false, canEdit = false) else existing
            eventDao.upsert(restored)
            reminderScheduler.schedule(restored, Instant.now())
        }
        // A rejected delete is either a same-outcome deletion, settled silently, or a sync conflict.
        suspend fun reconcileRejectedDelete(details: Map<String, Any?>?): EventDeleteResult {
            try {
                mutationQueue.reportEventConflict(eventId, details, generation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // MutationQueue will retry.
            }
            return if (eventDao.getEventByIdIncludingDeleted(eventId)?.isDirty == true) {
                EventDeleteResult.PENDING_SYNC
            } else EventDeleteResult.SERVER_CONFIRMED
        }

        val response = try {
            api.deleteEvent(
                id = eventId,
                scope = scope.apiValue,
                occurrenceStart = occurrenceStart?.toString(),
                version = existing.version,
            )
        } catch (failure: HttpException) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation EventDeleteResult.PENDING_SYNC
            if (failure.code() == 403) {
                restoreAfterRejection(permissionDenied = true)
                throw ApiFailureException("FORBIDDEN")
            }
            if (failure.code() == 409) {
                return@withEventMutation reconcileRejectedDelete(parseApiErrorDetails(failure))
            }
            if (failure.code() == 404) return@withEventMutation reconcileRejectedDelete(null)
            restoreAfterRejection()
            throw IllegalStateException(failure.message(), failure)
        } catch (_: Exception) {
            // MutationQueue will retry.
            return@withEventMutation EventDeleteResult.PENDING_SYNC
        }
        if (!ConflictSessionBoundary.isCurrent(generation)) return@withEventMutation EventDeleteResult.PENDING_SYNC
        response.error?.let { error ->
            if (error.code in setOf("CONFLICT", "RESOURCE_NOT_FOUND", "NOT_FOUND")) {
                return@withEventMutation reconcileRejectedDelete(error.details)
            }
            restoreAfterRejection(permissionDenied = error.code == "FORBIDDEN")
            throw ApiFailureException(error.code)
        }
        if (existing.parentEventId != null && scope != EventEditScope.ALL) {
            val occurrence = existing.occurrenceStart ?: occurrenceStart ?: existing.startAt
            val master = eventDao.getEventByIdIncludingDeleted(existing.parentEventId)
            if (master != null) {
                eventDao.applySyncedOverrideDelete(
                    persisted,
                    master.copy(
                        recurrenceExceptions = if (scope == EventEditScope.THIS) {
                            (master.recurrenceExceptions + occurrence.toString()).distinct()
                        } else master.recurrenceExceptions,
                        recurrenceUntil = if (scope == EventEditScope.THIS_AND_FUTURE) {
                            occurrence.minusMillis(1)
                        } else master.recurrenceUntil,
                        version = if (scope == EventEditScope.THIS_AND_FUTURE) master.version + 1 else master.version,
                        isDirty = false,
                        isDeleted = false,
                        pendingScope = "this",
                        pendingOccurrenceStart = null,
                        pendingEventBaseValues = null,
                        syncedAt = Instant.now(),
                    ),
                )
            } else {
                eventDao.deleteIfUnchanged(persisted)
            }
        } else if (existing.recurrenceRule != null && scope != EventEditScope.ALL) {
            val synced = persisted.copy(
                isDeleted = false,
                isDirty = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                recurrenceExceptions = if (scope == EventEditScope.THIS && occurrenceStart != null) {
                    (existing.recurrenceExceptions + occurrenceStart.toString()).distinct()
                } else {
                    existing.recurrenceExceptions
                },
                recurrenceUntil = if (scope == EventEditScope.THIS_AND_FUTURE && occurrenceStart != null) {
                    occurrenceStart.minusMillis(1)
                } else {
                    existing.recurrenceUntil
                },
                version = existing.version + 1,
                syncedAt = Instant.now(),
            )
            if (eventDao.replaceIfUnchanged(persisted, synced)) {
                reminderScheduler.schedule(synced, Instant.now())
            }
        } else {
            eventDao.deleteIfUnchanged(persisted)
        }
        EventDeleteResult.SERVER_CONFIRMED
        }
    }

    private fun EventEntity.toDomain() = Event(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        title = title,
        description = description,
        startAt = startAt,
        endAt = endAt,
        allDay = allDay,
        location = location,
        url = url,
        labelColor = labelColor,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = recurrenceUntil,
        parentEventId = parentEventId,
        recurrenceSeriesId = recurrenceSeriesId,
        seriesVersion = seriesVersion,
        reminderOffsets = reminderOffsets,
        eventReminderDefault = eventReminderDefault,
        personalReminderOverride = personalReminderOverride,
        effectiveReminder = effectiveReminder,
        pinned = pinned,
        status = when (status) {
            "tentative" -> EventStatus.TENTATIVE
            "cancelled" -> EventStatus.CANCELLED
            else -> EventStatus.CONFIRMED
        },
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        occurrenceStartAt = occurrenceStart,
        canEdit = canEdit,
        visibility = visibility,
        participantIds = participantIds,
        attendeeGroupId = attendeeGroupId,
    )

    private fun EventStatus.apiValue(): String = when (this) {
        EventStatus.CONFIRMED -> "confirmed"
        EventStatus.TENTATIVE -> "tentative"
        EventStatus.CANCELLED -> "cancelled"
    }
}

/**
 * Builds the JSON payload sent to `POST /events` and `PATCH /events/:id`.
 * The exact field names mirror the Zod schema in `packages/shared`.
 */
internal fun EventDraft.toApiPayload(
    version: Int? = null,
    baseValues: Map<String, Any?>? = null,
): Map<String, Any?> {
    val payload = linkedMapOf(
        "calendar_id" to calendarId,
        "title" to title,
        "description" to description,
        "start_at" to startAt.toString(),
        "end_at" to endAt.toString(),
        "all_day" to allDay,
        "location" to location,
        "url" to url,
        "label_color" to (labelColor ?: ExplicitJsonNull),
        "recurrence_rule" to recurrenceRule,
        "recurrence_until" to recurrenceUntil?.toString(),
        "reminder_offsets" to reminderOffsets,
        "pinned" to pinned,
        "status" to when (status) {
            EventStatus.CONFIRMED -> "confirmed"
            EventStatus.TENTATIVE -> "tentative"
            EventStatus.CANCELLED -> "cancelled"
        },
        "attendee_group_id" to attendeeGroupId,
    )
    eventReminderDefault?.let {
        payload.remove("reminder_offsets")
        payload["event_reminder_default"] = it.toApiValue()
    }
    if (version != null) payload["version"] = version
    if (baseValues != null) payload["base_values"] = baseValues
    return payload
}

internal fun EventEntity.toApiValues(): Map<String, Any?> = linkedMapOf(
    "calendar_id" to calendarId,
    "title" to title,
    "description" to description,
    "start_at" to startAt.toString(),
    "end_at" to endAt.toString(),
    "all_day" to allDay,
    "location" to location,
    "url" to url,
    "label_color" to labelColor,
    "recurrence_rule" to recurrenceRule,
    "recurrence_until" to recurrenceUntil?.toString(),
    "reminder_offsets" to reminderOffsets,
    "pinned" to pinned,
    "status" to status,
    "attendee_group_id" to attendeeGroupId,
).apply {
    eventReminderDefault?.let { this["event_reminder_default"] = it.toApiValue() }
}

private fun EventReminderRule.toApiValue(): Map<String, Any?> = mapOf(
    "mode" to mode,
    "reminder_offsets" to reminderOffsets,
    "time_of_day" to timeOfDay,
    "repeat_minutes" to repeatMinutes,
)

private fun EventEntity.hasEditableChanges(draft: EventDraft): Boolean {
    val status = when (draft.status) {
        EventStatus.CONFIRMED -> "confirmed"
        EventStatus.TENTATIVE -> "tentative"
        EventStatus.CANCELLED -> "cancelled"
    }
    return calendarId != draft.calendarId ||
        (draft.eventReminderDefault != null && eventReminderDefault != draft.eventReminderDefault) ||
        title != draft.title ||
        description != draft.description ||
        startAt != draft.startAt ||
        endAt != draft.endAt ||
        allDay != draft.allDay ||
        location != draft.location ||
        url != draft.url ||
        labelColor != draft.labelColor ||
        recurrenceRule != draft.recurrenceRule ||
        recurrenceUntil != (draft.recurrenceUntil ?: RecurrenceRule.parseOrNull(draft.recurrenceRule)?.until) ||
        reminderOffsets != draft.reminderOffsets ||
        this.status != status ||
        pinned != draft.pinned ||
        draft.attendeeSelectionLoaded && attendeeGroupId != draft.attendeeGroupId
}

internal fun EventEntity.restoredFromBase(): EventEntity {
    val base = pendingEventBaseValues?.let {
        runCatching {
            val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
            eventJson.fromJson<Map<String, Any?>>(it, type)
        }.getOrNull()
    } ?: return this
    fun string(name: String, fallback: String?) =
        if (name in base) base[name] as? String else fallback
    fun bool(name: String, fallback: Boolean) = (base[name] as? Boolean) ?: fallback
    fun instant(name: String, fallback: Instant) =
        string(name, null)?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: fallback
    return copy(
        calendarId = string("calendar_id", calendarId) ?: calendarId,
        title = string("title", title) ?: title,
        description = if ("description" in base) string("description", description) else description,
        startAt = instant("start_at", startAt),
        endAt = instant("end_at", endAt),
        allDay = bool("all_day", allDay),
        location = if ("location" in base) string("location", location) else location,
        url = if ("url" in base) string("url", url) else url,
        labelColor = if ("label_color" in base) string("label_color", labelColor) else labelColor,
        recurrenceRule = if ("recurrence_rule" in base) string("recurrence_rule", recurrenceRule) else recurrenceRule,
        recurrenceUntil = if ("recurrence_until" in base) {
            string("recurrence_until", null)?.let(Instant::parse)
        } else recurrenceUntil,
        reminderOffsets = (base["reminder_offsets"] as? List<*>)?.mapNotNull {
            (it as? Number)?.toInt()
        } ?: reminderOffsets,
        pinned = bool("pinned", pinned),
        status = string("status", status) ?: status,
        attendeeGroupId = if ("attendee_group_id" in base) string("attendee_group_id", attendeeGroupId) else attendeeGroupId,
    )
}

internal fun EventEntity.isIndividuallyEditedOccurrence(): Boolean =
    parentEventId != null && recurrenceRule == null

/**
 * The server applies a series-scoped edit opened from an individually edited occurrence to the
 * series and returns a series row. The occurrence keeps its own row, so it is replaced with its
 * server state (or merely cleared when that is unavailable) rather than with the series row.
 */
internal suspend fun acknowledgeSeriesEditFromOccurrence(
    api: TimeLeafApi,
    eventDao: EventDao,
    persisted: EventEntity,
    dto: EventDto,
    scope: String,
    occurrenceStart: Instant?,
    syncedAt: Instant,
): Boolean {
    suspend fun remote(id: String): EventEntity? = try {
        api.getEvent(id).data
            ?.takeIf { it.id == id && it.deletedAt == null }
            ?.toEntity(syncedAt, isDirty = false)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    fun EventEntity.withLocalParticipation(local: EventEntity?) = if (local == null) this else copy(
        participantIds = local.participantIds,
        optionalParticipantIds = local.optionalParticipantIds,
        filterPersonIds = local.filterPersonIds,
        attendeesLoaded = local.attendeesLoaded,
        attendeeSyncPending = local.attendeeSyncPending,
        isDirty = local.attendeeSyncPending,
    )

    val occurrence = (remote(persisted.id) ?: persisted.copy(syncedAt = syncedAt))
        .withLocalParticipation(persisted)
        .copy(isDeleted = false, pendingScope = "this", pendingOccurrenceStart = null, pendingEventBaseValues = null)
    val series = dto.toEntity(syncedAt, isDirty = false)
        .withLocalParticipation(eventDao.getEventByIdIncludingDeleted(dto.id))
    val previousSegment = persisted.parentEventId
        ?.takeIf { scope == EventEditScope.THIS_AND_FUTURE.apiValue && it != dto.id }
        ?.let { parentId ->
            val local = eventDao.getEventByIdIncludingDeleted(parentId)
            remote(parentId)?.withLocalParticipation(local)
                ?: if (local != null && occurrenceStart != null) {
                    local.copy(recurrenceUntil = occurrenceStart.minusMillis(1), version = local.version + 1)
                } else null
        }
    return eventDao.applySyncedSeriesEdit(persisted, listOfNotNull(occurrence, series, previousSegment))
}

internal fun Event.toApiValues(): Map<String, Any?> = linkedMapOf(
    "calendar_id" to calendarId,
    "title" to title,
    "description" to description,
    "start_at" to startAt.toString(),
    "end_at" to endAt.toString(),
    "all_day" to allDay,
    "location" to location,
    "url" to url,
    "label_color" to labelColor,
    "recurrence_rule" to recurrenceRule,
    "recurrence_until" to recurrenceUntil?.toString(),
    "reminder_offsets" to reminderOffsets,
    "pinned" to pinned,
    "status" to when (status) {
        EventStatus.CONFIRMED -> "confirmed"
        EventStatus.TENTATIVE -> "tentative"
        EventStatus.CANCELLED -> "cancelled"
    },
    "attendee_group_id" to attendeeGroupId,
)

private fun parseApiErrorDetails(failure: HttpException): Map<String, Any?>? = runCatching {
    val type = object : com.google.gson.reflect.TypeToken<Map<String, Any?>>() {}.type
    val envelope: Map<String, Any?> = eventJson.fromJson(failure.response()?.errorBody()?.string(), type)
    @Suppress("UNCHECKED_CAST")
    (envelope["error"] as? Map<String, Any?>)?.get("details") as? Map<String, Any?>
}.getOrNull()
