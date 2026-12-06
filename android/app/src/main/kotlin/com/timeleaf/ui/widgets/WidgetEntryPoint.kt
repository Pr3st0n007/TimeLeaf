package com.timeleaf.ui.widgets

import android.content.Context
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.CalendarOptionsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Hilt entry point used by Glance widgets to access the Room DAOs.
 *
 * Glance [androidx.glance.appwidget.GlanceAppWidget] instances are constructed by the
 * framework and cannot use constructor injection. The receivers also don't need any
 * injected fields, so we resolve dependencies on demand from the application context.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun eventDao(): EventDao
    fun calendarDao(): CalendarDao
    fun taskDao(): TaskDao
    fun api(): TimeLeafApi
    fun collaborationDao(): CollaborationDao
    fun calendarOptionsRepository(): CalendarOptionsRepository
}

internal fun Context.widgetDeps(): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, WidgetEntryPoint::class.java)
