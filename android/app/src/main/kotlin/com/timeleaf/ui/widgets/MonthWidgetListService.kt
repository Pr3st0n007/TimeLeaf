package com.timeleaf.ui.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class MonthWidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        private val date = runCatching { LocalDate.parse(intent.getStringExtra("selected_date")) }.getOrDefault(LocalDate.now())
        private val version = intent.getLongExtra("selection_version", -1)
        private val density = com.timeleaf.data.preferences.MonthDensity.entries
            .firstOrNull { it.name == intent.getStringExtra("month_density") }
            ?: com.timeleaf.data.preferences.MonthDensity.STANDARD
        private val owner = MonthWidgetStore.owner(applicationContext)
        private var events = emptyList<WidgetDayEvent>()
        private fun isCurrent(): Boolean = owner != null && owner == MonthWidgetStore.owner(applicationContext) &&
            version == MonthWidgetPrefs.getSelectionVersion(applicationContext, widgetId)
        override fun onCreate() = Unit
        override fun onDestroy() { events = emptyList() }
        override fun onDataSetChanged() {
            val offset = ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), date.withDayOfMonth(1)).toInt()
            val model = runBlocking { MonthWidgetDataSource.getModel(applicationContext, widgetId, MonthWidgetState(offset, date.toEpochDay())) }
            events = model.selectedEvents
        }
        override fun getCount(): Int = if (isCurrent()) events.size else 0
        override fun getViewAt(position: Int): RemoteViews? = events.getOrNull(position)?.takeIf { isCurrent() }?.let {
            MonthCalendarWidget.eventRow(applicationContext, it, date, density)
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = false
    }
}