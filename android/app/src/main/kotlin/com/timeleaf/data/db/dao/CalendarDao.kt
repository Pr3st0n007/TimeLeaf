package com.timeleaf.data.db.dao

import androidx.room.*
import com.timeleaf.data.db.entity.CalendarEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendars WHERE isDirty = 0 OR isDirty = 1")
    fun getAllCalendars(): Flow<List<CalendarEntity>>

    /** One-shot variant for non-Flow callers (e.g. Glance widgets). */
    @Query("SELECT * FROM calendars")
    suspend fun getAllCalendarsOnce(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE id = :id")
    suspend fun getCalendarById(id: String): CalendarEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(calendar: CalendarEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(calendars: List<CalendarEntity>)

    @Query("DELETE FROM calendars WHERE id = :id")
    suspend fun delete(id: String)
}
