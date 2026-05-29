package com.timeleaf.di

import android.content.Context
import androidx.room.Room
import com.timeleaf.data.db.ALL_MIGRATIONS
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.SessionTokenStore
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.createApiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): TimeLeafDatabase =
        Room.databaseBuilder(context, TimeLeafDatabase::class.java, TimeLeafDatabase.DATABASE_NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .build()

    @Provides
    fun provideEventDao(db: TimeLeafDatabase): EventDao = db.eventDao()

    @Provides
    fun provideTaskDao(db: TimeLeafDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideCalendarDao(db: TimeLeafDatabase): CalendarDao = db.calendarDao()

    @Provides
    fun provideNotificationDao(db: TimeLeafDatabase): NotificationDao = db.notificationDao()

    @Provides
    @Singleton
    fun provideTimeLeafApi(sessionTokenStore: SessionTokenStore): TimeLeafApi =
        createApiClient(baseUrl = "http://10.0.2.2:3000/", tokenProvider = { sessionTokenStore.get() })
}
