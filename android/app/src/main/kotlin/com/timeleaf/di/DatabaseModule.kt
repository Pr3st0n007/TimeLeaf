package com.timeleaf.di

import android.content.Context
import androidx.room.Room
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.ALL_MIGRATIONS
import com.timeleaf.data.db.dao.CalendarDao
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
            .addMigrations(*ALL_MIGRATIONS)
            .fallbackToDestructiveMigration(true)
            .build()

    @Provides
    fun provideEventDao(db: TimeLeafDatabase): EventDao = db.eventDao()

    @Provides
    fun provideCalendarDao(db: TimeLeafDatabase): CalendarDao = db.calendarDao()

    @Provides
    fun provideTaskDao(db: TimeLeafDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideSubtaskDao(db: TimeLeafDatabase): SubtaskDao = db.subtaskDao()
}
