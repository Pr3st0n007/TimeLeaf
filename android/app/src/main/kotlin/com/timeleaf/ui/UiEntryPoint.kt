package com.timeleaf.ui

import android.content.Context
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.data.repository.EventRepository
import com.timeleaf.data.repository.CalendarOptionsRepository
import com.timeleaf.data.repository.OfflineCollaborationRepository
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.data.sync.ForegroundSyncObserver
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.sync.VisibleCalendarRefreshBus
import com.timeleaf.domain.usecase.CreateEventUseCase
import com.timeleaf.push.PushRegistration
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
    fun eventAttachmentRepository(): EventAttachmentRepository
    fun createEvent(): CreateEventUseCase
    fun syncRepository(): SyncRepository
    fun foregroundSync(): ForegroundSyncObserver
    fun visibleCalendarRefreshBus(): VisibleCalendarRefreshBus
    fun conflictEventBus(): ConflictEventBus
    fun mutationQueue(): MutationQueue
    fun eventRepository(): EventRepository
    fun taskRepository(): TaskRepository
    fun subtaskRepository(): SubtaskRepository
    fun calendarDao(): CalendarDao
    fun eventDao(): EventDao
    fun calendarInviteeDao(): CalendarInviteeDao
    fun calendarOptionsRepository(): CalendarOptionsRepository
    fun offlineCollaborationRepository(): OfflineCollaborationRepository
    fun collaborationDao(): CollaborationDao
    fun pushRegistration(): PushRegistration
}

internal fun Context.uiDeps(): UiEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, UiEntryPoint::class.java)
