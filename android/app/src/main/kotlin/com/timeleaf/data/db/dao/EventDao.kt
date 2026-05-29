package com.timeleaf.data.db.dao

import androidx.room.*
import com.timeleaf.data.db.entity.EventEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE isDeleted = 0 AND startAt >= :from AND endAt <= :to ORDER BY startAt ASC")
    fun getEventsInRange(from: Instant, to: Instant): Flow<List<EventEntity>>

    /** One-shot variant used by the reminder scheduler when re-arming alarms. */
    @Query("SELECT * FROM events WHERE isDeleted = 0 AND startAt >= :from AND startAt <= :to ORDER BY startAt ASC")
    suspend fun getEventsBetween(from: Instant, to: Instant): List<EventEntity>

    @Query("SELECT * FROM events WHERE id = :id AND isDeleted = 0")
    suspend fun getEventById(id: String): EventEntity?

    @Query("SELECT * FROM events WHERE isDirty = 1")
    suspend fun getDirtyEvents(): List<EventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: EventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(events: List<EventEntity>)

    @Query("UPDATE events SET isDeleted = 1, isDirty = 1 WHERE id = :id")
    suspend fun softDelete(id: String)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: String)
}
