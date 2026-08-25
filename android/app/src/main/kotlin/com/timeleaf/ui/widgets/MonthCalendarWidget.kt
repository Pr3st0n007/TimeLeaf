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
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.timeleaf.R
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.ui.MainActivity
import com.timeleaf.util.RecurrenceRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        // Widget rendering reads the Room database; run it off the main thread
        // (AppWidgetProvider callbacks arrive on the main thread) to avoid ANRs.
        runOffMainThread {
            appWidgetIds.forEach { appWidgetId ->
                ensureDefaults(context, appWidgetId)
                val state = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
                updateWidget(context, appWidgetManager, appWidgetId, state)
            }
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
        runOffMainThread { refreshSingle(context, appWidgetId) }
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
                MonthWidgetPrefs.setSelection(context, appWidgetId, next, monthStart.toEpochDay())
                runOffMainThread { refreshSingle(context, appWidgetId) }
            }

            ACTION_NEXT_MONTH -> {
                val current = MonthWidgetPrefs.getMonthOffset(context, appWidgetId)
                val next = current + 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                MonthWidgetPrefs.setSelection(context, appWidgetId, next, monthStart.toEpochDay())
                runOffMainThread { refreshSingle(context, appWidgetId) }
            }

            ACTION_GO_TODAY -> {
                val today = LocalDate.now()
                MonthWidgetPrefs.setSelection(context, appWidgetId, 0, today.toEpochDay())
                runOffMainThread { refreshSingle(context, appWidgetId) }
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

                MonthWidgetPrefs.setSelection(context, appWidgetId, monthOffset, selectedEpochDay)
                Log.d(WIDGET_ACTION_TAG, "SelectDateAction: requesting widget refresh")
                runOffMainThread { refreshSingle(context, appWidgetId) }
                Log.d(WIDGET_ACTION_TAG, "SelectDateAction: widget refresh requested")
            }
        }
    }

    /**
     * Runs [block] on a background dispatcher while keeping the broadcast alive
     * via [goAsync]. AppWidgetProvider callbacks arrive on the main thread, and
     * rendering reads the Room database, so it must not run inline.
     */
    private fun runOffMainThread(block: suspend () -> Unit) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                block()
            } catch (e: Exception) {
                Log.e(WIDGET_ACTION_TAG, "Widget background work failed", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        // Shared process-wide scope for widget broadcast work; receiver instances
        // are short-lived, and each job is bounded by goAsync's broadcast window.
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
        // Per-cell click PendingIntents for the inline grid/event rows. Combined with a unique data
        // Uri per item, these request-code bases keep every cell's PendingIntent distinct.
        private const val REQUEST_BASE_DAY_CLICK = 0x4E00
        private const val REQUEST_BASE_EVENT_CLICK = 0x4F00

        suspend fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MonthCalendarWidget::class.java))
            ids.forEach { refreshSingle(context, it) }
        }

        suspend fun refreshSingle(context: Context, appWidgetId: Int) {
            val manager = AppWidgetManager.getInstance(context)
            // Snapshot the selection version before doing any work. If a newer selection lands
            // while we prepare/render (e.g. a user tap racing with a background sync refresh),
            // the version-gated push in updateWidget drops this now-stale render so it cannot
            // revert the user's selection.
            val versionAtStart = MonthWidgetPrefs.getSelectionVersion(context, appWidgetId)
            val state = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
            MonthWidgetPrefs.clearCache(context, appWidgetId)
            // One atomic push renders the label, the day grid and the event list together, so the
            // three surfaces can never display different selection generations.
            updateWidget(context, manager, appWidgetId, state, versionAtStart)
        }

        private fun ensureDefaults(context: Context, appWidgetId: Int) {
            if (!MonthWidgetPrefs.hasMonthOffset(context, appWidgetId)) {
                MonthWidgetPrefs.setMonthOffset(context, appWidgetId, 0)
            }
            if (MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) == null) {
                MonthWidgetPrefs.setSelectedEpochDay(context, appWidgetId, LocalDate.now().toEpochDay())
            }
        }

        /**
         * Renders the provider views for [appWidgetId]. When [expectedVersion] is non-null the
         * final push is gated on the persisted selection version still matching, so a stale render
         * (older selection) cannot overwrite a newer one. Returns true if the views were pushed.
         */
        private suspend fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            state: MonthWidgetState,
            expectedVersion: Long? = null,
        ): Boolean {
            val startedAt = SystemClock.elapsedRealtime()
            val model = try {
                MonthWidgetDataSource.getModel(context, appWidgetId, state)
            } catch (e: Exception) {
                Log.e(WIDGET_ACTION_TAG, "getModel failed for widget $appWidgetId", e)
                return false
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
            renderGrid(context, views, appWidgetId, model)
            renderEvents(context, views, appWidgetId, model)

            if (expectedVersion != null &&
                MonthWidgetPrefs.getSelectionVersion(context, appWidgetId) != expectedVersion
            ) {
                Log.d(
                    WIDGET_ACTION_TAG,
                    "updateWidget($appWidgetId): skipping stale render (selection version changed)"
                )
                return false
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
            Log.d(
                WIDGET_ACTION_TAG,
                "updateWidget($appWidgetId): model ready in ${SystemClock.elapsedRealtime() - startedAt}ms (occ=${model.occurrences.size})"
            )
            return true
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

        /**
         * Renders the 6x7 day grid inline into the parent RemoteViews. Inline rendering (instead of
         * a RemoteViewsService/Factory collection) is deliberate: the selected-date label, the grid
         * highlight and the event list are all built from the SAME [model] and pushed in a single
         * updateAppWidget call, so they are atomically consistent. A collection refreshes through a
         * separate async channel and could display a different selection generation than the label.
         */
        private fun renderGrid(context: Context, views: RemoteViews, appWidgetId: Int, model: MonthWidgetModel) {
            views.removeAllViews(R.id.widget_month_grid)
            model.dayCells.chunked(7).forEachIndexed { weekIndex, week ->
                val row = RemoteViews(context.packageName, R.layout.widget_month_week_row)
                week.forEachIndexed { dayIndex, day ->
                    val cell = RemoteViews(context.packageName, R.layout.widget_month_day_cell)
                    cell.setTextViewText(R.id.widget_day_number, day.date.dayOfMonth.toString())
                    cell.setInt(
                        R.id.widget_day_root,
                        "setBackgroundColor",
                        if (day.isSelected) 0xFFCCE8D3.toInt() else 0x00000000,
                    )
                    val textColor = when {
                        day.isSelected || day.isToday -> 0xFF3B8752.toInt()
                        !day.isCurrentMonth -> 0xFF9CA3AF.toInt()
                        day.date.dayOfWeek == DayOfWeek.SUNDAY -> 0xFFC84B43.toInt()
                        else -> 0xFF1A1C1E.toInt()
                    }
                    cell.setTextColor(R.id.widget_day_number, textColor)
                    setDot(cell, R.id.widget_day_dot_1, day.dotColors.getOrNull(0))
                    setDot(cell, R.id.widget_day_dot_2, day.dotColors.getOrNull(1))
                    setDot(cell, R.id.widget_day_dot_3, day.dotColors.getOrNull(2))

                    val epochDay = day.date.toEpochDay()
                    val selectIntent = Intent(context, MonthCalendarWidget::class.java).apply {
                        action = ACTION_SELECT_DATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        putExtra(EXTRA_SELECTED_EPOCH_DAY, epochDay)
                        // Unique data Uri per date so each cell's PendingIntent is distinct under
                        // Intent.filterEquals() (which ignores extras).
                        data = Uri.parse("timeleaf://widget/month/$appWidgetId/select/$epochDay")
                    }
                    cell.setOnClickPendingIntent(
                        R.id.widget_day_click_target,
                        PendingIntent.getBroadcast(
                            context,
                            REQUEST_BASE_DAY_CLICK + appWidgetId * 64 + (weekIndex * 7 + dayIndex),
                            selectIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                    row.addView(R.id.widget_week_row, cell)
                }
                views.addView(R.id.widget_month_grid, row)
            }
        }

        /** Renders the selected day's events inline (see [renderGrid] for why inline). */
        private fun renderEvents(context: Context, views: RemoteViews, appWidgetId: Int, model: MonthWidgetModel) {
            views.removeAllViews(R.id.widget_month_events)
            if (model.selectedEvents.isEmpty()) {
                views.setViewVisibility(R.id.widget_month_events, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_month_empty, android.view.View.VISIBLE)
                return
            }
            views.setViewVisibility(R.id.widget_month_empty, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_month_events, android.view.View.VISIBLE)
            model.selectedEvents.forEachIndexed { index, event ->
                val row = RemoteViews(context.packageName, R.layout.widget_month_event_item)
                row.setTextViewText(R.id.widget_event_time, event.timeLabel)
                row.setTextViewText(R.id.widget_event_title, event.title)
                row.setInt(R.id.widget_event_color, "setBackgroundColor", event.colorInt)
                val openEvent = Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://event/${event.id}")).apply {
                    setPackage(context.packageName)
                }
                row.setOnClickPendingIntent(
                    R.id.widget_event_root,
                    PendingIntent.getActivity(
                        context,
                        REQUEST_BASE_EVENT_CLICK + appWidgetId * 16 + index,
                        openEvent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                views.addView(R.id.widget_month_events, row)
            }
        }

        private fun setDot(views: RemoteViews, viewId: Int, color: Int?) {
            if (color == null) {
                views.setViewVisibility(viewId, android.view.View.INVISIBLE)
            } else {
                views.setViewVisibility(viewId, android.view.View.VISIBLE)
                views.setTextColor(viewId, color)
            }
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

internal object MonthWidgetPrefs {
    private const val PREFS_NAME = "month_widget_state"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun monthOffsetKey(widgetId: Int) = "month_offset_$widgetId"
    private fun selectedEpochDayKey(widgetId: Int) = "selected_epoch_day_$widgetId"
    private fun selectionVersionKey(widgetId: Int) = "selection_version_$widgetId"
    private fun displayMonthOffsetKey(widgetId: Int) = "display_month_offset_$widgetId"
    private fun displayEpochDayKey(widgetId: Int) = "display_epoch_day_$widgetId"
    private fun cacheMonthOffsetKey(widgetId: Int) = "cache_month_offset_$widgetId"
    private fun cachePayloadKey(widgetId: Int) = "cache_payload_$widgetId"
    private fun cacheWrittenAtKey(widgetId: Int) = "cache_written_$widgetId"

    fun hasMonthOffset(context: Context, widgetId: Int): Boolean =
        prefs(context).contains(monthOffsetKey(widgetId))

    fun getMonthOffset(context: Context, widgetId: Int): Int =
        prefs(context).getInt(monthOffsetKey(widgetId), 0)

    fun setMonthOffset(context: Context, widgetId: Int, value: Int) {
        prefs(context).edit().putInt(monthOffsetKey(widgetId), value).commit()
    }

    fun getSelectedEpochDay(context: Context, widgetId: Int): Long? {
        val key = selectedEpochDayKey(widgetId)
        if (!prefs(context).contains(key)) return null
        return prefs(context).getLong(key, LocalDate.now().toEpochDay())
    }

    fun setSelectedEpochDay(context: Context, widgetId: Int, value: Long) {
        prefs(context).edit().putLong(selectedEpochDayKey(widgetId), value).commit()
    }

    fun setDisplaySnapshot(context: Context, widgetId: Int, monthOffset: Int, epochDay: Long) {
        prefs(context).edit()
            .putInt(displayMonthOffsetKey(widgetId), monthOffset)
            .putLong(displayEpochDayKey(widgetId), epochDay)
            .commit()
    }

    /**
     * Returns the display snapshot committed by the last successful render, or null if the widget
     * has never been rendered yet (fall back to live selection in that case).
     */
    fun getDisplaySnapshot(context: Context, widgetId: Int): MonthWidgetState? {
        val p = prefs(context)
        if (!p.contains(displayEpochDayKey(widgetId))) return null
        return MonthWidgetState(
            monthOffset = p.getInt(displayMonthOffsetKey(widgetId), 0),
            selectedEpochDay = p.getLong(displayEpochDayKey(widgetId), LocalDate.now().toEpochDay()),
        )
    }

    /** Monotonic counter bumped on every user-driven selection change. */
    fun getSelectionVersion(context: Context, widgetId: Int): Long =
        prefs(context).getLong(selectionVersionKey(widgetId), 0L)

    /**
     * Atomically persists the selection (month offset + selected day) and bumps the monotonic
     * selection version in a single synchronous (committed) transaction. Returns the new version.
     * Synchronous + atomic so an immediate read-back during refresh always sees a consistent,
     * up-to-date selection and a strictly increasing version for last-write-wins gating.
     */
    fun setSelection(context: Context, widgetId: Int, monthOffset: Int, selectedEpochDay: Long): Long {
        val sp = prefs(context)
        val nextVersion = sp.getLong(selectionVersionKey(widgetId), 0L) + 1
        sp.edit()
            .putInt(monthOffsetKey(widgetId), monthOffset)
            .putLong(selectedEpochDayKey(widgetId), selectedEpochDay)
            .putLong(selectionVersionKey(widgetId), nextVersion)
            .commit()
        return nextVersion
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
            .remove(selectionVersionKey(widgetId))
            .remove(displayMonthOffsetKey(widgetId))
            .remove(displayEpochDayKey(widgetId))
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
    suspend fun getModel(
        context: Context,
        appWidgetId: Int,
        state: MonthWidgetState = resolveWidgetState(context, appWidgetId),
    ): MonthWidgetModel = withContext(Dispatchers.IO) {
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

internal data class MonthWidgetState(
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

