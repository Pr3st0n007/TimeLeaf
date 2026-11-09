package com.timeleaf.ui

import android.content.Context
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.EventRepository
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.data.sync.ForegroundSyncObserver
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.domain.usecase.CreateEventUseCase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Hilt entry point used by `@Composable` functions to access singletons without
 * constructor injection (the project doesn't currently use Hilt ViewModels in the UI layer).
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface UiEntryPoint {
    fun api(): TimeLeafApi
    fun createEvent(): CreateEventUseCase
    fun syncRepository(): SyncRepository
    fun foregroundSync(): ForegroundSyncObserver
    fun conflictEventBus(): ConflictEventBus
    fun eventRepository(): EventRepository
    fun taskRepository(): TaskRepository
    fun subtaskRepository(): SubtaskRepository
    fun calendarDao(): CalendarDao
}

internal fun Context.uiDeps(): UiEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, UiEntryPoint::class.java)
