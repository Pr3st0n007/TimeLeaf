package com.timeleaf.ui.sync

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.repository.EventRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Lightweight bridge mirroring [SyncRepositoryEntryPoint] for composables
 * that need read-only access to local calendars (e.g. the quick-add flow
 * triggered by [com.timeleaf.ui.widgets.QuickAddWidget]) and to the event
 * repository for the offline-first create path.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface EventDataEntryPoint {
    fun calendarDao(): CalendarDao
    fun eventRepository(): EventRepository
}

fun Context.eventDataEntryPoint(): EventDataEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, EventDataEntryPoint::class.java)

@Composable
fun rememberCalendarDao(): CalendarDao {
    val context = LocalContext.current
    return remember(context.applicationContext) { context.eventDataEntryPoint().calendarDao() }
}

@Composable
fun rememberEventRepository(): EventRepository {
    val context = LocalContext.current
    return remember(context.applicationContext) { context.eventDataEntryPoint().eventRepository() }
}
