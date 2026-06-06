package com.timeleaf.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.timeleaf.R
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.ui.MainActivity
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

class MonthCalendarWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { appWidgetId ->
            ensureDefaults(context, appWidgetId)
            val state = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
            updateWidget(context, appWidgetManager, appWidgetId, state)
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_grid)
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_events)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { MonthWidgetPrefs.clear(context, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        refreshSingle(context, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        when (intent.action) {
            ACTION_PREV_MONTH -> {
                val current = MonthWidgetPrefs.getMonthOffset(context, appWidgetId)
                val next = current - 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, next)
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, monthStart.toEpochDay())
                refreshSingle(context, appWidgetId)
            }

            ACTION_NEXT_MONTH -> {
                val current = MonthWidgetPrefs.getMonthOffset(context, appWidgetId)
                val next = current + 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, next)
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, monthStart.toEpochDay())
                refreshSingle(context, appWidgetId)
            }

            ACTION_GO_TODAY -> {
                val today = LocalDate.now()
                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, 0)
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, today.toEpochDay())
                refreshSingle(context, appWidgetId)
            }

            ACTION_SELECT_DATE -> {
                val selectedEpochDay = intent.getLongExtra(EXTRA_SELECTED_EPOCH_DAY, Long.MIN_VALUE)
                if (selectedEpochDay == Long.MIN_VALUE) return
                val selected = LocalDate.ofEpochDay(selectedEpochDay)
                val todayMonth = LocalDate.now().withDayOfMonth(1)
                val selectedMonth = selected.withDayOfMonth(1)
                val monthOffset = ChronoUnit.MONTHS.between(todayMonth, selectedMonth).toInt()

                if (
                    MonthWidgetPrefs.getMonthOffset(context, appWidgetId) == monthOffset &&
                    MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) == selectedEpochDay
                ) {
                    Log.d(WIDGET_ACTION_TAG, "SelectDateAction: skipping no-op update")
                    return
                }

                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, monthOffset)
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, selectedEpochDay)
                Log.d(WIDGET_ACTION_TAG, "SelectDateAction: requesting widget refresh")
                refreshSingle(context, appWidgetId)
                Log.d(WIDGET_ACTION_TAG, "SelectDateAction: widget refresh requested")
            }
        }
    }

    companion object {
        internal const val ACTION_PREV_MONTH = "com.timeleaf.widget.month.PREV"
        internal const val ACTION_NEXT_MONTH = "com.timeleaf.widget.month.NEXT"
        internal const val ACTION_GO_TODAY = "com.timeleaf.widget.month.TODAY"
        internal const val ACTION_SELECT_DATE = "com.timeleaf.widget.month.SELECT_DATE"

        internal const val EXTRA_SELECTED_EPOCH_DAY = "selected_epoch_day"
        internal const val EXTRA_MONTH_OFFSET = "month_offset"
        internal const val EXTRA_APP_WIDGET_ID = "widget_id"

        private const val REQUEST_BASE_PREV = 0x4D10
        private const val REQUEST_BASE_NEXT = 0x4D20
        private const val REQUEST_BASE_TODAY = 0x4D30
        private const val REQUEST_BASE_TEMPLATE_DAY = 0x4D40
        private const val REQUEST_BASE_ADD = 0x4D50
        private const val REQUEST_BASE_MONTH_TITLE = 0x4D60
        private const val REQUEST_BASE_TEMPLATE_EVENT = 0x4D70

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MonthCalendarWidget::class.java))
            ids.forEach { refreshSingle(context, it) }
        }

        fun refreshSingle(context: Context, appWidgetId: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val state = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
            MonthWidgetPrefs.clearCache(context, appWidgetId)
            updateWidget(context, manager, appWidgetId, state)
            manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_grid)
            manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_events)
        }

        private fun ensureDefaults(context: Context, appWidgetId: Int) {
            if (!MonthWidgetPrefs.hasMonthOffset(context, appWidgetId)) {
                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, 0)
            }
            if (MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) == null) {
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, LocalDate.now().toEpochDay())
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            state: MonthWidgetState,
        ) {
            val startedAt = SystemClock.elapsedRealtime()
            val model = try {
                MonthWidgetDataSource.getModel(context, appWidgetId, state)
            } catch (e: Exception) {
                Log.e(WIDGET_ACTION_TAG, "getModel failed for widget $appWidgetId", e)
                return
            }

            val views = RemoteViews(context.packageName, R.layout.widget_month_calendar)

            views.setTextViewText(
                R.id.widget_month_title,
                model.currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
            )
            views.setTextViewText(
                R.id.widget_month_selected_date,
                model.selectedDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.getDefault())),
            )
            views.setTextViewText(R.id.widget_month_empty, context.getString(R.string.widget_month_no_events))

            applyWeekdayHeader(views)
            bindHeaderActions(context, views, appWidgetId)
            bindCollections(context, views, appWidgetId, state)

            appWidgetManager.updateAppWidget(appWidgetId, views)
            Log.d(
                WIDGET_ACTION_TAG,
                "updateWidget($appWidgetId): model ready in ${SystemClock.elapsedRealtime() - startedAt}ms (occ=${model.occurrences.size})"
            )
        }

        private fun applyWeekdayHeader(views: RemoteViews) {
            val labelIds = intArrayOf(
                R.id.widget_weekday_1,
                R.id.widget_weekday_2,
                R.id.widget_weekday_3,
                R.id.widget_weekday_4,
                R.id.widget_weekday_5,
                R.id.widget_weekday_6,
                R.id.widget_weekday_7,
            )
            (0..6).forEach { offset ->
                val text = DayOfWeek.MONDAY.plus(offset.toLong())
                    .getDisplayName(JavaTextStyle.SHORT, Locale.getDefault())
                    .replace(".", "")
                    .take(2)
                views.setTextViewText(labelIds[offset], text)
            }
        }

        private fun bindHeaderActions(context: Context, views: RemoteViews, appWidgetId: Int) {
            views.setOnClickPendingIntent(
                R.id.widget_month_prev,
                widgetBroadcastPendingIntent(context, appWidgetId, ACTION_PREV_MONTH, REQUEST_BASE_PREV),
            )
            views.setOnClickPendingIntent(
                R.id.widget_month_next,
                widgetBroadcastPendingIntent(context, appWidgetId, ACTION_NEXT_MONTH, REQUEST_BASE_NEXT),
            )
            views.setOnClickPendingIntent(
                R.id.widget_month_today,
                widgetBroadcastPendingIntent(context, appWidgetId, ACTION_GO_TODAY, REQUEST_BASE_TODAY),
            )

            val openCalendar = Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://calendar")).apply {
                setPackage(context.packageName)
            }
            views.setOnClickPendingIntent(
                R.id.widget_month_title,
                PendingIntent.getActivity(
                    context,
                    REQUEST_BASE_MONTH_TITLE + appWidgetId,
                    openCalendar,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = QuickAddWidget.ACTION_QUICK_ADD
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_month_add,
                PendingIntent.getActivity(
                    context,
                    REQUEST_BASE_ADD + appWidgetId,
                    quickAddIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }

        private fun bindCollections(context: Context, views: RemoteViews, appWidgetId: Int, state: MonthWidgetState) {
            val dayIntent = Intent(context, MonthDayGridService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(EXTRA_SELECTED_EPOCH_DAY, state.selectedEpochDay)
                putExtra(EXTRA_MONTH_OFFSET, state.monthOffset)
                data = Uri.parse("timeleaf://widget/month/$appWidgetId/grid/${state.monthOffset}/${state.selectedEpochDay}")
            }
            views.setRemoteAdapter(R.id.widget_month_grid, dayIntent)

            val dayTemplateIntent = Intent(context, MonthCalendarWidget::class.java).apply {
                action = ACTION_SELECT_DATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            views.setPendingIntentTemplate(
                R.id.widget_month_grid,
                PendingIntent.getBroadcast(
                    context,
                    REQUEST_BASE_TEMPLATE_DAY + appWidgetId,
                    dayTemplateIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                ),
            )

            val eventsIntent = Intent(context, MonthSelectedEventsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(EXTRA_SELECTED_EPOCH_DAY, state.selectedEpochDay)
                putExtra(EXTRA_MONTH_OFFSET, state.monthOffset)
                data = Uri.parse("timeleaf://widget/month/$appWidgetId/events/${state.monthOffset}/${state.selectedEpochDay}")
            }
            views.setRemoteAdapter(R.id.widget_month_events, eventsIntent)
            views.setEmptyView(R.id.widget_month_events, R.id.widget_month_empty)

            val eventTemplate = Intent(Intent.ACTION_VIEW).apply {
                setPackage(context.packageName)
            }
            views.setPendingIntentTemplate(
                R.id.widget_month_events,
                PendingIntent.getActivity(
                    context,
                    REQUEST_BASE_TEMPLATE_EVENT + appWidgetId,
                    eventTemplate,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                ),
            )
        }

        private fun widgetBroadcastPendingIntent(
            context: Context,
            appWidgetId: Int,
            action: String,
            requestBase: Int,
        ): PendingIntent {
            val intent = Intent(context, MonthCalendarWidget::class.java).apply {
                this.action = action
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                requestBase + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

class MonthDayGridService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val monthOffset = intent.getIntExtra(MonthCalendarWidget.EXTRA_MONTH_OFFSET, 0)
        val selectedEpochDay = intent.getLongExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, Long.MIN_VALUE)
        return MonthDayGridFactory(applicationContext, appWidgetId, monthOffset, selectedEpochDay)
    }
}

private class MonthDayGridFactory(
    private val context: Context,
    private val appWidgetId: Int,
    private val monthOffset: Int,
    private val selectedEpochDay: Long,
) : RemoteViewsService.RemoteViewsFactory {

    private var days: List<WidgetDayCell> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val safeState = if (selectedEpochDay == Long.MIN_VALUE)
            MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
        else
            MonthWidgetState(monthOffset = monthOffset, selectedEpochDay = selectedEpochDay)
        days = try {
            MonthWidgetDataSource.getModel(context, appWidgetId, safeState).dayCells
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        days = emptyList()
    }

    override fun getCount(): Int = days.size

    override fun getViewAt(position: Int): RemoteViews {
        val day = days.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_month_day_item)
        val views = RemoteViews(context.packageName, R.layout.widget_month_day_item)

        views.setTextViewText(R.id.widget_day_number, day.date.dayOfMonth.toString())
        views.setInt(R.id.widget_day_root, "setBackgroundColor", if (day.isSelected) 0xFFCCE8D3.toInt() else 0x00000000)

        val textColor = when {
            day.isSelected || day.isToday -> 0xFF3B8752.toInt()
            !day.isCurrentMonth -> 0xFF9CA3AF.toInt()
            day.date.dayOfWeek == DayOfWeek.SUNDAY -> 0xFFC84B43.toInt()
            else -> 0xFF1A1C1E.toInt()
        }
        views.setTextColor(R.id.widget_day_number, textColor)

        setDot(views, R.id.widget_day_dot_1, day.dotColors.getOrNull(0))
        setDot(views, R.id.widget_day_dot_2, day.dotColors.getOrNull(1))
        setDot(views, R.id.widget_day_dot_3, day.dotColors.getOrNull(2))

        val fillIn = Intent().apply {
            action = MonthCalendarWidget.ACTION_SELECT_DATE
            putExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, day.date.toEpochDay())
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        views.setOnClickFillInIntent(R.id.widget_day_click_target, fillIn)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = days.getOrNull(position)?.date?.toEpochDay() ?: position.toLong()

    override fun hasStableIds(): Boolean = true

    private fun setDot(views: RemoteViews, viewId: Int, color: Int?) {
        if (color == null) {
            views.setViewVisibility(viewId, android.view.View.INVISIBLE)
        } else {
            views.setViewVisibility(viewId, android.view.View.VISIBLE)
            views.setTextColor(viewId, color)
        }
    }
}

class MonthSelectedEventsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val monthOffset = intent.getIntExtra(MonthCalendarWidget.EXTRA_MONTH_OFFSET, 0)
        val selectedEpochDay = intent.getLongExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, Long.MIN_VALUE)
        return MonthSelectedEventsFactory(applicationContext, appWidgetId, monthOffset, selectedEpochDay)
    }
}

private class MonthSelectedEventsFactory(
    private val context: Context,
    private val appWidgetId: Int,
    private val monthOffset: Int,
    private val selectedEpochDay: Long,
) : RemoteViewsService.RemoteViewsFactory {

    private var events: List<WidgetDayEvent> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val safeState = if (selectedEpochDay == Long.MIN_VALUE)
            MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
        else
            MonthWidgetState(monthOffset = monthOffset, selectedEpochDay = selectedEpochDay)
        events = try {
            MonthWidgetDataSource.getModel(context, appWidgetId, safeState).selectedEvents
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        events = emptyList()
    }

    override fun getCount(): Int = events.size

    override fun getViewAt(position: Int): RemoteViews {
        val event = events.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_month_event_item)
        val views = RemoteViews(context.packageName, R.layout.widget_month_event_item)
        views.setTextViewText(R.id.widget_event_time, event.timeLabel)
        views.setTextViewText(R.id.widget_event_title, event.title)
        views.setInt(R.id.widget_event_color, "setBackgroundColor", event.colorInt)

        val fillIn = Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://event/${event.id}"))
        views.setOnClickFillInIntent(R.id.widget_event_root, fillIn)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = true
}

private object MonthWidgetPrefs {
    private const val PREFS_NAME = "month_widget_state"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun monthOffsetKey(widgetId: Int) = "month_offset_$widgetId"
    private fun selectedEpochDayKey(widgetId: Int) = "selected_epoch_day_$widgetId"
    private fun cacheMonthOffsetKey(widgetId: Int) = "cache_month_offset_$widgetId"
    private fun cachePayloadKey(widgetId: Int) = "cache_payload_$widgetId"
    private fun cacheWrittenAtKey(widgetId: Int) = "cache_written_$widgetId"

    fun hasMonthOffset(context: Context, widgetId: Int): Boolean =
        prefs(context).contains(monthOffsetKey(widgetId))

    fun getMonthOffset(context: Context, widgetId: Int): Int =
        prefs(context).getInt(monthOffsetKey(widgetId), 0)

    fun setMonthOffset(context: Context, widgetId: Int, value: Int) {
        prefs(context).edit().putInt(monthOffsetKey(widgetId), value).apply()
    }

    fun getSelectedEpochDay(context: Context, widgetId: Int): Long? {
        val key = selectedEpochDayKey(widgetId)
        if (!prefs(context).contains(key)) return null
        return prefs(context).getLong(key, LocalDate.now().toEpochDay())
    }

    fun setSelectedEpochDay(context: Context, widgetId: Int, value: Long) {
        prefs(context).edit().putLong(selectedEpochDayKey(widgetId), value).apply()
    }

    fun getCacheMonthOffset(context: Context, widgetId: Int): Int? {
        val key = cacheMonthOffsetKey(widgetId)
        if (!prefs(context).contains(key)) return null
        return prefs(context).getInt(key, 0)
    }

    fun getCachePayload(context: Context, widgetId: Int): String? =
        prefs(context).getString(cachePayloadKey(widgetId), null)

    fun getCacheWrittenAtEpochMs(context: Context, widgetId: Int): Long? {
        val key = cacheWrittenAtKey(widgetId)
        if (!prefs(context).contains(key)) return null
        return prefs(context).getLong(key, 0L)
    }

    fun setCache(context: Context, widgetId: Int, monthOffset: Int, payload: String) {
        prefs(context).edit()
            .putInt(cacheMonthOffsetKey(widgetId), monthOffset)
            .putString(cachePayloadKey(widgetId), payload)
            .putLong(cacheWrittenAtKey(widgetId), System.currentTimeMillis())
            .apply()
    }

    fun clear(context: Context, widgetId: Int) {
        prefs(context).edit()
            .remove(monthOffsetKey(widgetId))
            .remove(selectedEpochDayKey(widgetId))
            .remove(cacheMonthOffsetKey(widgetId))
            .remove(cachePayloadKey(widgetId))
            .remove(cacheWrittenAtKey(widgetId))
            .apply()
    }

    fun clearCache(context: Context, widgetId: Int) {
        prefs(context).edit()
            .remove(cacheMonthOffsetKey(widgetId))
            .remove(cachePayloadKey(widgetId))
            .remove(cacheWrittenAtKey(widgetId))
            .apply()
    }
}

private object MonthWidgetDataSource {
    private const val MONTH_CACHE_TTL_MS = 15_000L

    fun getModel(
        context: Context,
        appWidgetId: Int,
        state: MonthWidgetState = resolveWidgetState(context, appWidgetId),
    ): MonthWidgetModel = runBlocking {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()

        val monthOffset = state.monthOffset
        val currentMonth = today.withDayOfMonth(1).plusMonths(monthOffset.toLong())
        val selectedDate = resolveSelectedDate(
            state.selectedEpochDay,
            currentMonth,
            today,
        )

        val (gridStart, gridEnd) = monthGrid(currentMonth)

        val cacheUsable =
            MonthWidgetPrefs.getCacheMonthOffset(context, appWidgetId) == monthOffset &&
                !MonthWidgetPrefs.getCachePayload(context, appWidgetId).isNullOrBlank() &&
                !isCacheExpired(MonthWidgetPrefs.getCacheWrittenAtEpochMs(context, appWidgetId))

        val occurrences = if (cacheUsable) {
            deserializeOccurrences(MonthWidgetPrefs.getCachePayload(context, appWidgetId)!!)
        } else {
            val computed = computeOccurrences(context, zone, gridStart, gridEnd)
            MonthWidgetPrefs.setCache(context, appWidgetId, monthOffset, serializeOccurrences(computed))
            computed
        }

        val dayColors = buildDayColors(occurrences, zone, gridStart, gridEnd)

        val weeks = (0..5).flatMap { week ->
            (0..6).map { day -> gridStart.plusDays((week * 7 + day).toLong()) }
        }

        val dayCells = weeks.map { date ->
            WidgetDayCell(
                date = date,
                isCurrentMonth = date.month == currentMonth.month,
                isToday = date == today,
                isSelected = date == selectedDate,
                dotColors = dayColors[date].orEmpty().map { parseCalendarColorInt(it) }.take(3),
            )
        }

        val selectedEvents = occurrences
            .asSequence()
            .filter { it.overlaps(selectedDate, zone) }
            .sortedBy { it.start }
            .take(6)
            .map {
                WidgetDayEvent(
                    id = it.id,
                    title = it.title,
                    timeLabel = it.toTimeLabel(selectedDate, zone),
                    colorInt = parseCalendarColorInt(it.colorHex),
                )
            }
            .toList()

        MonthWidgetModel(
            currentMonth = currentMonth,
            selectedDate = selectedDate,
            occurrences = occurrences,
            dayCells = dayCells,
            selectedEvents = selectedEvents,
        )
    }

    internal fun resolveWidgetState(context: Context, appWidgetId: Int): MonthWidgetState {
        val monthOffset = MonthWidgetPrefs.getMonthOffset(context, appWidgetId)
        val selectedEpochDay = MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) ?: LocalDate.now().toEpochDay()
        return MonthWidgetState(monthOffset = monthOffset, selectedEpochDay = selectedEpochDay)
    }

    private suspend fun computeOccurrences(
        context: Context,
        zone: ZoneId,
        gridStart: LocalDate,
        gridEnd: LocalDate,
    ): List<WidgetOccurrence> {
        val deps = context.widgetDeps()
        val events = runCatching {
            deps.eventDao().getEventsBetween(
                from = gridStart.atStartOfDay(zone).toInstant(),
                to = gridEnd.plusDays(1).atStartOfDay(zone).toInstant(),
                limit = 300,
            )
        }.getOrDefault(emptyList())

        val calendars = runCatching { deps.calendarDao().getAllCalendarsOnce() }
            .getOrDefault(emptyList())
            .associateBy({ it.id }, { it.color })

        return expandOccurrences(events, calendars, zone, gridStart, gridEnd)
    }

    private fun resolveSelectedDate(
        selectedEpochDay: Long?,
        currentMonth: LocalDate,
        today: LocalDate,
    ): LocalDate {
        val safe = selectedEpochDay?.takeIf { it != Long.MIN_VALUE && it > -365_243_219_162L && it < 365_241_780_471L }
        val saved = safe?.let(LocalDate::ofEpochDay)
        return when {
            saved != null && saved.year == currentMonth.year && saved.month == currentMonth.month -> saved
            today.year == currentMonth.year && today.month == currentMonth.month -> today
            else -> currentMonth
        }
    }

    private fun monthGrid(currentMonth: LocalDate): Pair<LocalDate, LocalDate> {
        val firstDayOfMonth = currentMonth.withDayOfMonth(1)
        val gridStart = firstDayOfMonth.minusDays((firstDayOfMonth.dayOfWeek.value - 1).toLong())
        return gridStart to gridStart.plusDays(41)
    }

    private fun isCacheExpired(cacheWrittenAtEpochMs: Long?): Boolean {
        if (cacheWrittenAtEpochMs == null) return true
        return System.currentTimeMillis() - cacheWrittenAtEpochMs > MONTH_CACHE_TTL_MS
    }

    private fun expandOccurrences(
        events: List<EventEntity>,
        calendars: Map<String, String>,
        zone: ZoneId,
        gridStart: LocalDate,
        gridEnd: LocalDate,
    ): List<WidgetOccurrence> {
        val from = gridStart.atStartOfDay(zone).toInstant()
        val to = gridEnd.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1)

        return events.flatMap { event ->
            val color = event.labelColor ?: calendars[event.calendarId] ?: "#3B8752"
            val duration = Duration.between(event.startAt, event.endAt)
            val rule = RecurrenceRule.parseOrNull(event.recurrenceRule)

            if (rule == null) {
                listOf(
                    WidgetOccurrence(
                        id = event.id,
                        title = event.title,
                        start = event.startAt,
                        end = event.endAt,
                        allDay = event.allDay,
                        colorHex = color,
                    )
                )
            } else {
                rule.expand(event.startAt, from, to, zone)
                    .map { occurrenceStart ->
                        WidgetOccurrence(
                            id = event.id,
                            title = event.title,
                            start = occurrenceStart,
                            end = occurrenceStart.plus(duration),
                            allDay = event.allDay,
                            colorHex = color,
                        )
                    }
            }
        }
    }

    private fun buildDayColors(
        occurrences: List<WidgetOccurrence>,
        zone: ZoneId,
        gridStart: LocalDate,
        gridEnd: LocalDate,
    ): Map<LocalDate, List<String>> = buildMap {
        occurrences.forEach { occurrence ->
            val rawStart = occurrence.start.atZone(zone).toLocalDate()
            val rawEnd = occurrence.inclusiveEndDate(zone)
            val start = if (rawStart.isBefore(gridStart)) gridStart else rawStart
            val end = if (rawEnd.isAfter(gridEnd)) gridEnd else rawEnd
            if (end.isBefore(start)) return@forEach

            var day = start
            while (!day.isAfter(end)) {
                val list = (this[day] ?: emptyList()).toMutableList()
                if (occurrence.colorHex !in list && list.size < 3) list += occurrence.colorHex
                this[day] = list
                day = day.plusDays(1)
            }
        }
    }

    private fun serializeOccurrences(occurrences: List<WidgetOccurrence>): String {
        val array = JSONArray()
        occurrences.forEach { occurrence ->
            array.put(
                JSONObject().apply {
                    put("i", occurrence.id)
                    put("t", occurrence.title)
                    put("s", occurrence.start.toEpochMilli())
                    put("e", occurrence.end.toEpochMilli())
                    put("a", occurrence.allDay)
                    put("c", occurrence.colorHex)
                }
            )
        }
        return array.toString()
    }

    private fun deserializeOccurrences(payload: String): List<WidgetOccurrence> = runCatching {
        val array = JSONArray(payload)
        buildList(array.length()) {
            for (index in 0 until array.length()) {
                val obj = array.getJSONObject(index)
                add(
                    WidgetOccurrence(
                        id = obj.getString("i"),
                        title = obj.getString("t"),
                        start = Instant.ofEpochMilli(obj.getLong("s")),
                        end = Instant.ofEpochMilli(obj.getLong("e")),
                        allDay = obj.getBoolean("a"),
                        colorHex = obj.getString("c"),
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private data class MonthWidgetState(
    val monthOffset: Int,
    val selectedEpochDay: Long,
)

private data class MonthWidgetModel(
    val currentMonth: LocalDate,
    val selectedDate: LocalDate,
    val occurrences: List<WidgetOccurrence>,
    val dayCells: List<WidgetDayCell>,
    val selectedEvents: List<WidgetDayEvent>,
)

private data class WidgetDayCell(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val isSelected: Boolean,
    val dotColors: List<Int>,
)

private data class WidgetOccurrence(
    val id: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val colorHex: String,
)

private fun WidgetOccurrence.overlaps(day: LocalDate, zone: ZoneId): Boolean {
    val startDate = start.atZone(zone).toLocalDate()
    val endDate = inclusiveEndDate(zone)
    return !day.isBefore(startDate) && !day.isAfter(endDate)
}

private fun WidgetOccurrence.inclusiveEndDate(zone: ZoneId): LocalDate {
    val startZdt = start.atZone(zone)
    val endZdt = end.atZone(zone)
    if (endZdt.toLocalDate().isAfter(startZdt.toLocalDate()) && endZdt.toLocalTime() == LocalTime.MIDNIGHT) {
        return endZdt.toLocalDate().minusDays(1)
    }
    return endZdt.toLocalDate()
}

private fun WidgetOccurrence.toTimeLabel(day: LocalDate, zone: ZoneId): String {
    if (allDay) return "Ganztägig"
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM", Locale.getDefault())
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    val startLocal = start.atZone(zone)
    val endLocal = end.atZone(zone)
    val startsToday = startLocal.toLocalDate() == day
    val endsToday = endLocal.toLocalDate() == day

    return when {
        startsToday && endsToday -> "${startLocal.format(timeFormatter)} - ${endLocal.format(timeFormatter)}"
        startsToday -> "ab ${startLocal.format(timeFormatter)}"
        endsToday -> "bis ${endLocal.format(timeFormatter)}"
        else -> "Mehrtägig (${startLocal.format(dateFormatter)} - ${endLocal.format(dateFormatter)})"
    }
}

private data class WidgetDayEvent(
    val id: String,
    val title: String,
    val timeLabel: String,
    val colorInt: Int,
)

private const val WIDGET_ACTION_TAG = "MonthCalendarWidgetAction"

private fun parseCalendarColorInt(hex: String?): Int {
    if (hex.isNullOrBlank()) return 0xFF3B8752.toInt()
    return try {
        android.graphics.Color.parseColor(hex)
    } catch (_: IllegalArgumentException) {
        0xFF3B8752.toInt()
    }
}

data class ColorScheme(
    val primary: ColorProvider,
    val onPrimary: ColorProvider,
    val surface: ColorProvider,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    val selectedDay: ColorProvider = ColorProvider(Color(0xFFE8F5E9)),
    val selectedDetailsSurface: ColorProvider = ColorProvider(Color(0xFFF6F7F9)),
)

internal fun parseCalendarColor(hex: String?): Color {
    if (hex.isNullOrBlank()) return Color(0xFF3B8752)
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: IllegalArgumentException) {
        Color(0xFF3B8752)
    }
}

