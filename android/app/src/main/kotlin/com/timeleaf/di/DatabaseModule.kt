package com.timeleaf.di

import android.content.Context
import androidx.room.Room
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.MIGRATION_7_8
import com.timeleaf.data.db.MIGRATION_8_9
import com.timeleaf.data.db.MIGRATION_13_14
import com.timeleaf.data.db.MIGRATION_14_15
import com.timeleaf.data.db.MIGRATION_15_16
import com.timeleaf.data.db.MIGRATION_16_17
import com.timeleaf.data.db.MIGRATION_17_18
import com.timeleaf.data.db.MIGRATION_18_19
import com.timeleaf.data.db.MIGRATION_19_20
import com.timeleaf.data.db.MIGRATION_20_21
import com.timeleaf.data.db.MIGRATION_21_22
import com.timeleaf.data.db.MIGRATION_22_23
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.SubtaskDao
import com.timeleaf.data.db.dao.TaskDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): TimeLeafDatabase =
        Room.databaseBuilder(
            context,
            TimeLeafDatabase::class.java,
            TimeLeafDatabase.DATABASE_NAME
        )
            .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23)
            .fallbackToDestructiveMigration(true)
            .build()

    @Provides
    fun provideEventDao(db: TimeLeafDatabase): EventDao = db.eventDao()

    @Provides
    fun provideCalendarDao(db: TimeLeafDatabase): CalendarDao = db.calendarDao()

    @Provides
    fun provideCalendarInviteeDao(db: TimeLeafDatabase): CalendarInviteeDao = db.calendarInviteeDao()

    @Provides
    fun provideTaskDao(db: TimeLeafDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideSubtaskDao(db: TimeLeafDatabase): SubtaskDao = db.subtaskDao()

    @Provides
    fun provideCollaborationDao(db: TimeLeafDatabase): CollaborationDao = db.collaborationDao()
}
