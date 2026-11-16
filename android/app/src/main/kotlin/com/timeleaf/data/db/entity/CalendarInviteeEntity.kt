package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "calendar_invitees",
    primaryKeys = ["calendarId", "id"],
    indices = [Index("calendarId")],
)
data class CalendarInviteeEntity(
    val calendarId: String,
    val id: String,
    val userId: String?,
    val displayName: String,
    val canManage: Boolean,
    val canRelease: Boolean,
)
