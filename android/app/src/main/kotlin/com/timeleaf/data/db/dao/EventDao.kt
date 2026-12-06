package com.timeleaf.data.db.dao

import androidx.room.*
import com.timeleaf.data.db.entity.EventEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface EventDao {
    @Query("""
        SELECT * FROM events 
        WHERE (isDeleted = 0 OR (isDirty = 1 AND recurrenceRule IS NOT NULL AND pendingScope != 'all'))
        AND (
            (recurrenceRule IS NULL AND startAt < :to AND endAt >= :from)
            OR 
            (recurrenceRule IS NOT NULL AND startAt < :to AND (recurrenceUntil IS NULL OR recurrenceUntil >= :from))
        )
        ORDER BY startAt ASC
    """)
    fun getEventsInRange(from: Instant, to: Instant): Flow<List<EventEntity>>

    /**
     * One-shot query used by home-screen widgets (Glance) and other non-Flow callers.
     * Returns events that overlap the [from, to] window so multi-day events are not missed.
     */
    @Query("""
        SELECT * FROM events 
        WHERE (isDeleted = 0 OR (isDirty = 1 AND recurrenceRule IS NOT NULL AND pendingScope != 'all'))
        AND (
            (recurrenceRule IS NULL AND startAt < :to AND endAt >= :from)
            OR 
            (recurrenceRule IS NOT NULL AND startAt < :to AND (recurrenceUntil IS NULL OR recurrenceUntil >= :from))
        )
        ORDER BY startAt ASC LIMIT :limit
    """)
    suspend fun getEventsBetween(from: Instant, to: Instant, limit: Int): List<EventEntity>

    /** One-shot variant used by the reminder scheduler when re-arming alarms. */
    @Query("SELECT * FROM events WHERE isDeleted = 0 AND startAt >= :from AND startAt <= :to ORDER BY startAt ASC")
    suspend fun getEventsBetween(from: Instant, to: Instant): List<EventEntity>

    @Query("SELECT * FROM events WHERE id = :id AND isDeleted = 0")
    suspend fun getEventById(id: String): EventEntity?

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun getEventByIdIncludingDeleted(id: String): EventEntity?

    @Query("SELECT * FROM events WHERE id = :id AND isDeleted = 0")
    fun observeEvent(id: String): Flow<EventEntity?>

    @Query("SELECT * FROM events WHERE isDirty = 1")
    suspend fun getDirtyEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE syncedAt IS NOT NULL")
    suspend fun getSyncedEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE calendarId = :calendarId")
    suspend fun getEventsForCalendar(calendarId: String): List<EventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: EventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(events: List<EventEntity>)

    @Transaction
    suspend fun upsertRemoteIfClean(event: EventEntity): Boolean {
        if (getEventByIdIncludingDeleted(event.id)?.isDirty == true) return false
        upsert(event)
        return true
    }

    @Transaction
    suspend fun deleteRemoteIfClean(id: String): Boolean {
        if (getEventByIdIncludingDeleted(id)?.isDirty == true) return false
        delete(id)
        return true
    }

    @Transaction
    suspend fun applySyncedCreate(expected: EventEntity, saved: EventEntity): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        if (saved.id != expected.id && getEventByIdIncludingDeleted(saved.id)?.isDirty == true) return false
        delete(expected.id)
        upsert(saved)
        return true
    }

    @Transaction
    suspend fun replaceIfUnchanged(expected: EventEntity, replacement: EventEntity): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        upsert(replacement)
        return true
    }

    @Transaction
    suspend fun applySyncedOccurrenceUpdate(
        expected: EventEntity,
        master: EventEntity,
        override: EventEntity,
    ): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        val existingOverride = getEventByIdIncludingDeleted(override.id)
        if (existingOverride?.isDirty == true && existingOverride != expected) return false
        upsert(master)
        upsert(override)
        return true
    }

    @Transaction
    suspend fun applySyncedSeriesSplit(
        expected: EventEntity,
        previous: EventEntity,
        future: EventEntity,
    ): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        val existingFuture = getEventByIdIncludingDeleted(future.id)
        if (existingFuture?.isDirty == true && existingFuture != expected) return false
        upsert(previous)
        upsert(future)
        return true
    }

    /** Replaces [expected] and other clean rows of its series after a synced series-scoped edit. */
    @Transaction
    suspend fun applySyncedSeriesEdit(expected: EventEntity, rows: List<EventEntity>): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        rows.forEach { row ->
            if (row.id == expected.id || getEventByIdIncludingDeleted(row.id)?.isDirty != true) upsert(row)
        }
        return true
    }

    @Transaction
    suspend fun applySyncedOverrideDelete(expected: EventEntity, master: EventEntity): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        delete(expected.id)
        upsert(master)
        return true
    }

    @Transaction
    suspend fun deleteIfUnchanged(expected: EventEntity): Boolean {
        if (getEventByIdIncludingDeleted(expected.id) != expected) return false
        delete(expected.id)
        return true
    }

    @Query("UPDATE events SET isDeleted = 1, isDirty = 1 WHERE id = :id")
    suspend fun softDelete(id: String)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: String)

    /**
     * Server-synced, non-dirty, single (non-recurring) events overlapping the
     * [from, to] window that were last synced at or before [cutoff]. Used by
     * range refresh to reconcile remote deletions: any returned id that the
     * authoritative server response no longer contains has been deleted
     * remotely and must be removed locally. The [cutoff] guard excludes events
     * that arrived (e.g. via SSE) after the refresh snapshot was taken, so a
     * concurrently created event is never mistaken for a remote deletion.
     */
    @Query("""
        SELECT id FROM events
        WHERE isDirty = 0 AND recurrenceRule IS NULL AND calendarId = :calendarId
        AND startAt < :to AND endAt >= :from
        AND syncedAt IS NOT NULL AND syncedAt <= :cutoff
    """)
    suspend fun getReconcilableIdsInRange(calendarId: String, from: Instant, to: Instant, cutoff: Instant): List<String>

    @Query("DELETE FROM events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM events WHERE id IN (:ids) AND isDirty = 0 AND syncedAt <= :cutoff")
    suspend fun deleteCleanByIds(ids: List<String>, cutoff: Instant)
}
