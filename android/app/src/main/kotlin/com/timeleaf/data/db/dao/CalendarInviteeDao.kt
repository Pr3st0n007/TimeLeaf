package com.timeleaf.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.timeleaf.data.db.entity.CalendarInviteeEntity

@Dao
interface CalendarInviteeDao {
    @Query("SELECT * FROM calendar_invitees WHERE calendarId = :calendarId ORDER BY displayName")
    suspend fun getForCalendar(calendarId: String): List<CalendarInviteeEntity>

    @Query("SELECT * FROM calendar_invitees ORDER BY displayName")
    suspend fun getAll(): List<CalendarInviteeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(invitees: List<CalendarInviteeEntity>)

    @Query("DELETE FROM calendar_invitees WHERE calendarId = :calendarId")
    suspend fun deleteForCalendar(calendarId: String)

    @Transaction
    suspend fun replaceForCalendar(calendarId: String, invitees: List<CalendarInviteeEntity>) {
        deleteForCalendar(calendarId)
        upsertAll(invitees)
    }
}
