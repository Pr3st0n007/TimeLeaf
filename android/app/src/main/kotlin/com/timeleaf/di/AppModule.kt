package com.timeleaf.di

import android.content.Context
import android.net.ConnectivityManager
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.dao.NotificationDao
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Supplemental Hilt bindings introduced with the d-d2 feature stack.
 *
 * The database and the event/task/calendar DAOs are provided by
 * [DatabaseModule] (the refactor's source of truth). This module only adds the
 * [NotificationDao] binding required by the notifications inbox + SSE sync,
 * which DatabaseModule did not yet expose. TimeLeafApi is provided by
 * [NetworkModule] using the [com.timeleaf.data.auth.SessionStore] object, so it
 * is intentionally not re-declared here.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun provideNotificationDao(db: TimeLeafDatabase): NotificationDao = db.notificationDao()

    @Provides
    @Singleton
    fun provideConnectivityManager(@ApplicationContext context: Context): ConnectivityManager =
        checkNotNull(context.getSystemService(ConnectivityManager::class.java))
}
