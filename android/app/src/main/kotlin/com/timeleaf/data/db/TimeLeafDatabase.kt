package com.timeleaf.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.SubtaskDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.CalendarInviteeEntity
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.db.entity.TaskEntity

@Database(
    entities = [
        EventEntity::class,
        TaskEntity::class,
        CalendarEntity::class,
        CalendarInviteeEntity::class,
        NotificationEntity::class,
        SubtaskEntity::class,
    ],
    version = 18,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class TimeLeafDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun taskDao(): TaskDao
    abstract fun calendarDao(): CalendarDao
    abstract fun calendarInviteeDao(): CalendarInviteeDao
    abstract fun notificationDao(): NotificationDao
    abstract fun subtaskDao(): SubtaskDao

    companion object {
        const val DATABASE_NAME = "timeleaf.db"
    }
}
