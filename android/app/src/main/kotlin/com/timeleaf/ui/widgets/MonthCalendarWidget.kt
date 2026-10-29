package com.timeleaf.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.ui.calendar.widgetSpanMetrics
import com.timeleaf.ui.MainActivity
import com.timeleaf.ui.calendar.CalendarEventSpan
import com.timeleaf.ui.calendar.eventSpansDays
import com.timeleaf.ui.calendar.layoutCalendarSpans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as JavaTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

class MonthCalendarWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        runOffMainThread {
            appWidgetIds.forEach { appWidgetId ->
                ensureDefaults(context, appWidgetId)
                refreshSingle(context, appWidgetId)
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach {
            MonthWidgetPrefs.clear(context, it)
            MonthWidgetStore.clear(context, it)
            androidx.work.WorkManager.getInstance(context).cancelUniqueWork("month-widget-$it")
        }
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
        if (intent.action in listOf(Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) {
            runOffMainThread { refreshAll(context) }
            return
        }
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId)?.provider !=
            ComponentName(context, MonthCalendarWidget::class.java)) return

        when (intent.action) {
            ACTION_TOGGLE_TASKS -> {
                MonthWidgetPrefs.toggleTasks(context, appWidgetId)
                runOffMainThread { refreshSingle(context, appWidgetId, fetch = false) }
            }

            ACTION_PREV_MONTH -> {
                val current = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId).monthOffset
                val next = current - 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                MonthWidgetPrefs.setSelection(context, appWidgetId, next, monthStart.toEpochDay())
                runOffMainThread { refreshSingle(context, appWidgetId) }
            }

            ACTION_NEXT_MONTH -> {
                val current = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId).monthOffset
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
                val selected = runCatching { LocalDate.ofEpochDay(selectedEpochDay) }.getOrNull() ?: return
                if (selected.year !in 1..9999) return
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
        internal const val ACTION_TOGGLE_TASKS = "com.timeleaf.widget.month.TOGGLE_TASKS"

        internal const val EXTRA_SELECTED_EPOCH_DAY = "selected_epoch_day"
        internal const val EXTRA_MONTH_OFFSET = "month_offset"
        internal const val EXTRA_APP_WIDGET_ID = "widget_id"

        private const val REQUEST_BASE_PREV = 0x4D10
        private const val REQUEST_BASE_NEXT = 0x4D20
        private const val REQUEST_BASE_TODAY = 0x4D30
        private const val REQUEST_BASE_ADD = 0x4D50
        private const val REQUEST_BASE_MONTH_TITLE = 0x4D60
        private const val REQUEST_BASE_TASKS = 0x4D70
        private const val REQUEST_BASE_DAY_CLICK = 0x4E00

        suspend fun refreshAll(context: Context, fetch: Boolean = true) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MonthCalendarWidget::class.java))
            ids.forEach {
                refreshSingle(context, it, fetch = false)
                if (fetch) MonthWidgetSyncWorker.enqueue(context, it)
            }
        }

        fun clearSession(context: Context) {
            MonthWidgetStore.clearAll(context)
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, MonthCalendarWidget::class.java)).forEach { widgetId ->
                MonthWidgetPrefs.clear(context, widgetId)
                runCatching { androidx.work.WorkManager.getInstance(context).cancelUniqueWork("month-widget-$widgetId") }
                val views = RemoteViews(context.packageName, R.layout.widget_month_calendar)
                views.setViewVisibility(R.id.widget_month_events, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_month_empty, android.view.View.VISIBLE)
                views.setTextViewText(R.id.widget_month_empty, context.getString(R.string.widget_sign_in))
                manager.updateAppWidget(widgetId, views)
            }
        }

        suspend fun refreshSingle(context: Context, appWidgetId: Int, fetch: Boolean = true) {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.getAppWidgetInfo(appWidgetId)?.provider != ComponentName(context, MonthCalendarWidget::class.java)) return
            // Snapshot the selection version before doing any work. If a newer selection lands
            // while we prepare/render (e.g. a user tap racing with a background sync refresh),
            // the version-gated push in updateWidget drops this now-stale render so it cannot
            // revert the user's selection.
            val versionAtStart = MonthWidgetPrefs.getSelectionVersion(context, appWidgetId)
            val state = MonthWidgetDataSource.resolveWidgetState(context, appWidgetId)
            // One atomic push renders the label, the day grid and the event list together, so the
            // three surfaces can never display different selection generations.
            updateWidget(context, manager, appWidgetId, state, versionAtStart)
            val snapshot = MonthWidgetStore.read(context, appWidgetId, LocalDate.ofEpochDay(state.selectedEpochDay).withDayOfMonth(1))
            if (fetch && (snapshot == null || System.currentTimeMillis() - snapshot.syncedAt > 60_000)) {
                MonthWidgetSyncWorker.enqueue(context, appWidgetId)
            }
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
            val ownerAtStart = MonthWidgetStore.owner(context)
            val model = try {
                MonthWidgetDataSource.getModel(context, appWidgetId, state)
            } catch (e: Exception) {
                Log.e(WIDGET_ACTION_TAG, "getModel failed for widget $appWidgetId", e)
                return false
            }

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 320)
            val views = createViews(context, appWidgetId, model, height)
            synchronized(MonthWidgetStore) {
                synchronized(MonthWidgetPrefs) {
                    if (MonthWidgetStore.owner(context) != ownerAtStart || (expectedVersion != null &&
                        MonthWidgetPrefs.getSelectionVersion(context, appWidgetId) != expectedVersion)) return false
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
            if (Build.VERSION.SDK_INT < 31) appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_events)
            Log.d(WIDGET_ACTION_TAG, "Widget rendered in ${SystemClock.elapsedRealtime() - startedAt}ms")
            return true
        }

        internal fun createViews(context: Context, appWidgetId: Int, model: MonthWidgetModel, height: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_month_calendar)
            val fontScale = context.resources.configuration.fontScale
            val locale = Locale.getDefault()

            views.setTextViewText(R.id.widget_month_title,
                model.currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)))
            views.setTextViewText(R.id.widget_month_selected_date,
                model.selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)))
            val selectedCount = model.selectedEvents.size
            val selectedCountLabel = context.resources.getQuantityString(R.plurals.widget_day_entry_count, selectedCount, selectedCount)
            views.setTextViewText(R.id.widget_month_selected_count, if (selectedCount > 0) selectedCountLabel else "")
            views.setContentDescription(R.id.widget_month_selected_header, context.getString(R.string.widget_selected_day_entries,
                model.selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)), selectedCountLabel))
            val snapshot = model.snapshot
            val emptyMessage = when {
                !SessionStore.hasSession(context) -> R.string.widget_sign_in
                snapshot == null -> R.string.widget_sync_pending
                snapshot.selectedPeople.isEmpty() && snapshot.selectedCalendars.orEmpty().isEmpty() -> R.string.widget_choose_people
                model.showTasks -> R.string.widget_month_no_items
                else -> R.string.widget_month_no_events
            }
            views.setTextViewText(R.id.widget_month_empty, context.getString(emptyMessage))
            // ImageButton (rather than CheckBox) is supported by RemoteViews before Android 12 too.
            views.setImageViewResource(R.id.widget_month_tasks,
                if (model.showTasks) R.drawable.widget_tasks_on else R.drawable.widget_tasks_off)
            views.setInt(R.id.widget_month_tasks, "setColorFilter",
                context.getColor(if (model.showTasks) R.color.widget_primary else R.color.widget_secondary))
            views.setContentDescription(R.id.widget_month_tasks, context.getString(
                if (model.showTasks) R.string.widget_tasks_shown else R.string.widget_tasks_hidden))
            views.setTextViewText(R.id.widget_month_summary, monthSummary(context, model))
            val people = snapshot?.people.orEmpty().map { it.name } + snapshot?.calendarNames.orEmpty()
            val contentLabel = context.getString(if (model.showTasks) R.string.widget_content_both else R.string.widget_content_events)
            val selectionLabel = if (people.isEmpty()) context.getString(R.string.widget_choose_people)
                else people.take(2).joinToString(" · ") + if (people.size > 2) " +${people.size - 2}" else ""
            views.setTextViewText(R.id.widget_month_people, selectionLabel)
            views.setContentDescription(R.id.widget_month_people,
                context.getString(R.string.widget_configure_content, contentLabel, selectionLabel))
            views.setTextViewText(R.id.widget_month_sync, snapshot?.let {
                context.getString(R.string.widget_sync_time, android.text.format.DateFormat.getDateFormat(context).format(it.syncedAt) + " " +
                    android.text.format.DateFormat.getTimeFormat(context).format(it.syncedAt))
            } ?: "")

            val weekSpans = model.dayCells.chunked(7).map { week -> weekSpans(model, week.first().date) }
            val neededLanes = weekSpans.maxOf { spans -> spans.maxOfOrNull { it.lane + 1 } ?: 0 }
            val layout = WidgetGridLayout.forHeight(height, fontScale, neededLanes, model.monthDensity)
            views.setViewVisibility(R.id.widget_month_sync, if (layout.showSync) android.view.View.VISIBLE else android.view.View.GONE)
            val density = context.resources.displayMetrics.density
            val horizontalPadding = (10 * density).toInt()
            val verticalPadding = (layout.rootVerticalPadding * density).toInt()
            views.setViewPadding(R.id.widget_month_root, horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            if (Build.VERSION.SDK_INT >= 31) {
                views.setViewLayoutHeight(R.id.widget_month_grid, layout.gridHeight, TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutHeight(R.id.widget_month_subtitle, layout.subtitleHeight, TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutHeight(R.id.widget_month_selected_header, layout.selectedHeaderHeight, TypedValue.COMPLEX_UNIT_DIP)
                views.setTextViewTextSize(R.id.widget_month_title, TypedValue.COMPLEX_UNIT_SP, layout.titleSp)
            }

            applyWeekdayHeader(views)
            bindHeaderActions(context, views, appWidgetId, model.selectedDate)
            renderGrid(context, views, appWidgetId, model, layout, weekSpans)
            renderEvents(context, views, appWidgetId, model)

            return views
        }

        /** Multi-day bars (never tasks) laid out in lanes for the week starting at [weekStart]. */
        private fun weekSpans(model: MonthWidgetModel, weekStart: LocalDate): List<CalendarEventSpan<WidgetOccurrence>> =
            layoutCalendarSpans(
                model.occurrences.filter { !it.isTask && eventSpansDays(it.start, it.end, it.calendarZone(model.zone)) },
                weekStart, 7, model.zone, WidgetOccurrence::start, WidgetOccurrence::end,
                WidgetOccurrence::pinned,
                allDay = { it.allDay && !it.isTask },
            )

        /** "12 events · 3 tasks" for the displayed month, or an empty string before the first sync. */
        private fun monthSummary(context: Context, model: MonthWidgetModel): String {
            if (model.snapshot == null) return ""
            val monthStart = model.currentMonth
            val monthEnd = monthStart.plusMonths(1).minusDays(1)
            val inMonth = model.occurrences.filter { occurrence ->
                val zone = occurrence.calendarZone(model.zone)
                val first = occurrence.start.atZone(zone).toLocalDate()
                !first.isAfter(monthEnd) && !occurrence.inclusiveEndDate(zone).isBefore(monthStart)
            }
            val events = inMonth.count { !it.isTask }
            val tasks = inMonth.count { it.isTask }
            val parts = mutableListOf(context.resources.getQuantityString(R.plurals.widget_month_event_count, events, events))
            if (model.showTasks) parts += context.resources.getQuantityString(R.plurals.widget_month_task_count, tasks, tasks)
            return parts.joinToString(" · ")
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

        private fun bindHeaderActions(context: Context, views: RemoteViews, appWidgetId: Int, selectedDate: LocalDate) {
            views.setOnClickPendingIntent(R.id.widget_month_tasks,
                widgetBroadcastPendingIntent(context, appWidgetId, ACTION_TOGGLE_TASKS, REQUEST_BASE_TASKS))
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

            val openCalendar = Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://calendar?date=$selectedDate")).apply {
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
                action = Intent.ACTION_VIEW
                data = Uri.parse("timeleaf://calendar?date=$selectedDate&create=true")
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
            val configure = Intent(context, MonthWidgetConfigureActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse("timeleaf://widget/month/$appWidgetId/configure")
            }
            views.setOnClickPendingIntent(R.id.widget_month_people, PendingIntent.getActivity(context,
                appWidgetId, configure, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }

        /**
         * Renders the 6x7 day grid inline into the parent RemoteViews. Inline rendering (instead of
         * a RemoteViewsService/Factory collection) is deliberate: the selected-date label, the grid
         * highlight and the event list are all built from the SAME [model] and pushed in a single
         * updateAppWidget call, so they are atomically consistent. A collection refreshes through a
         * separate async channel and could display a different selection generation than the label.
         */
        private fun renderGrid(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            model: MonthWidgetModel,
            layout: WidgetGridLayout,
            weekSpans: List<List<CalendarEventSpan<WidgetOccurrence>>>,
        ) {
            val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())
            views.removeAllViews(R.id.widget_month_grid)
            model.dayCells.chunked(7).forEachIndexed { weekIndex, week ->
                val row = RemoteViews(context.packageName, R.layout.widget_month_week_row)
                val spans = weekSpans[weekIndex]
                val laneCount = minOf(spans.maxOfOrNull { it.lane + 1 } ?: 0, layout.maxLanes)
                if (laneCount > 0) {
                    row.setViewVisibility(R.id.widget_week_spans, android.view.View.VISIBLE)
                    if (Build.VERSION.SDK_INT >= 31) {
                        row.setViewLayoutHeight(R.id.widget_week_spans, layout.lanePitch * laneCount, TypedValue.COMPLEX_UNIT_DIP)
                    }
                    row.setImageViewBitmap(R.id.widget_week_span_image, spanBitmap(context, spans, laneCount, model.monthDensity))
                }
                week.forEachIndexed { dayIndex, day ->
                    val cell = RemoteViews(context.packageName,
                        if (spans.isNotEmpty()) R.layout.widget_month_span_day_cell else R.layout.widget_month_day_cell)
                    cell.setTextViewText(R.id.widget_day_number, day.date.dayOfMonth.toString())
                    if (Build.VERSION.SDK_INT >= 31) {
                        cell.setViewLayoutWidth(R.id.widget_day_number, layout.numberDp, TypedValue.COMPLEX_UNIT_DIP)
                        cell.setViewLayoutHeight(R.id.widget_day_number, layout.numberDp, TypedValue.COMPLEX_UNIT_DIP)
                        cell.setTextViewTextSize(R.id.widget_day_number, TypedValue.COMPLEX_UNIT_SP, layout.numberSp)
                        if (spans.isEmpty()) {
                            cell.setViewLayoutWidth(R.id.widget_day_dots, layout.numberDp + 1, TypedValue.COMPLEX_UNIT_DIP)
                            cell.setViewLayoutMargin(R.id.widget_day_dots, RemoteViews.MARGIN_TOP, layout.dotGap, TypedValue.COMPLEX_UNIT_DIP)
                        }
                    }
                    cell.setInt(R.id.widget_day_number, "setBackgroundResource", when {
                        day.isSelected -> R.drawable.widget_day_selected
                        day.isToday -> R.drawable.widget_day_today
                        else -> 0
                    })
                    val textColor = when {
                        day.isSelected -> context.getColor(R.color.widget_on_primary)
                        day.isToday -> context.getColor(R.color.widget_primary)
                        !day.isCurrentMonth -> context.getColor(R.color.widget_muted)
                        else -> context.getColor(R.color.widget_text)
                    }
                    cell.setTextColor(R.id.widget_day_number, textColor)
                    // Adjacent-month days keep their dots for orientation, but recede visually.
                    val dotAlpha = if (day.isCurrentMonth) 255 else 102
                    setDot(cell, R.id.widget_day_dot_1, day.dotColors.getOrNull(0), day.pendingDots.getOrNull(0) == true, dotAlpha)
                    setDot(cell, R.id.widget_day_dot_2, day.dotColors.getOrNull(1), day.pendingDots.getOrNull(1) == true, dotAlpha)
                    setDot(cell, R.id.widget_day_dot_3, day.dotColors.getOrNull(2), day.pendingDots.getOrNull(2) == true, dotAlpha)
                    val singleCount = model.occurrences.count { it.overlaps(day.date, model.zone) &&
                        !eventSpansDays(it.start, it.end, it.calendarZone(model.zone)) }
                    val spanCount = spans.count { dayIndex in it.startDay until it.endDayExclusive }
                    val hiddenCount = (singleCount - 3).coerceAtLeast(0) +
                        spans.count { it.lane >= laneCount && dayIndex in it.startDay until it.endDayExclusive }
                    cell.setTextViewText(R.id.widget_day_more, "+$hiddenCount")
                    cell.setTextColor(R.id.widget_day_more,
                        context.getColor(if (day.isCurrentMonth) R.color.widget_secondary else R.color.widget_muted))
                    cell.setViewVisibility(R.id.widget_day_more, if (hiddenCount > 0) android.view.View.VISIBLE else android.view.View.GONE)
                    val totalCount = singleCount + spanCount
                    cell.setContentDescription(R.id.widget_day_click_target,
                        day.date.format(dateFormatter) +
                            (if (day.isSelected) context.getString(R.string.widget_day_selected_suffix) else if (day.isToday) context.getString(R.string.widget_day_today_suffix) else "") +
                            if (totalCount > 0) ", " + context.resources.getQuantityString(R.plurals.widget_day_entry_count, totalCount, totalCount) else "")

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
                    if (laneCount > 0) {
                        val target = RemoteViews(context.packageName, R.layout.widget_month_span_hit)
                        val entries = spans.filter { dayIndex in it.startDay until it.endDayExclusive }
                        target.setContentDescription(R.id.widget_span_hit,
                            day.date.toString() + ": " + entries.joinToString { it.item.title })
                        target.setOnClickPendingIntent(R.id.widget_span_hit, PendingIntent.getBroadcast(
                            context, REQUEST_BASE_DAY_CLICK + appWidgetId * 64 + weekIndex * 7 + dayIndex,
                            selectIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                        row.addView(R.id.widget_week_span_targets, target)
                    }
                }
                views.addView(R.id.widget_month_grid, row)
            }
        }

        private fun spanBitmap(context: Context, spans: List<CalendarEventSpan<WidgetOccurrence>>, lanes: Int, density: MonthDensity): Bitmap {
            val metrics = density.widgetSpanMetrics()
            val fontScale = context.resources.configuration.fontScale
            val rowPixels = kotlin.math.ceil(metrics.pitch(fontScale) * 2).toInt()
            val chipPixels = rowPixels - metrics.gap * 2
            val bitmap = Bitmap.createBitmap(560, rowPixels * lanes, Bitmap.Config.ARGB_8888)
            bitmap.density = android.util.DisplayMetrics.DENSITY_DEFAULT * 2
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            spans.filter { it.lane < lanes }.forEach { span ->
                val left = span.startDay * 80f + 1f
                val right = span.endDayExclusive * 80f - 1f
                val top = span.lane * rowPixels.toFloat() + metrics.gap
                val color = if (span.item.busy) context.getColor(R.color.widget_muted) else parseCalendarColorInt(span.item.colorHex)
                paint.color = color
                val startRadius = if (span.continuesBefore) 0f else 5f
                val endRadius = if (span.continuesAfter) 0f else 5f
                val path = Path().apply {
                    addRoundRect(RectF(left, top, right, top + chipPixels),
                        floatArrayOf(startRadius, startRadius, endRadius, endRadius, endRadius, endRadius, startRadius, startRadius), Path.Direction.CW)
                }
                canvas.drawPath(path, paint)
                canvas.save()
                canvas.clipRect(left + 12f, top, right - 12f, top + chipPixels)
                paint.color = if (android.graphics.Color.luminance(color) > 0.55) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                paint.textSize = metrics.fontSize * 2 * fontScale
                val text = span.item.title
                val baseline = top + chipPixels / 2 - (paint.ascent() + paint.descent()) / 2
                canvas.drawText(text, (left + right - paint.measureText(text)) / 2, baseline, paint)
                canvas.restore()
                if (span.continuesBefore) canvas.drawText("\u2039", left + 2f, baseline, paint)
                if (span.continuesAfter) canvas.drawText("\u203a", right - 12f, baseline, paint)
            }
            return bitmap
        }

        /** Renders the selected day's events inline (see [renderGrid] for why inline). */
        private fun renderEvents(context: Context, views: RemoteViews, appWidgetId: Int, model: MonthWidgetModel) {
            val template = Intent(context, MainActivity::class.java).apply { action = Intent.ACTION_VIEW }
            views.setPendingIntentTemplate(R.id.widget_month_events, PendingIntent.getActivity(context, appWidgetId,
                template, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))
            if (Build.VERSION.SDK_INT >= 31) {
                val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(false).setViewTypeCount(1)
                model.selectedEvents.forEachIndexed { index, event -> items.addItem(index.toLong(), eventRow(context, event, model.selectedDate, model.monthDensity)) }
                views.setRemoteAdapter(R.id.widget_month_events, items.build())
            } else {
                val service = Intent(context, MonthWidgetListService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    putExtra("selected_date", model.selectedDate.toString())
                    putExtra("selection_version", MonthWidgetPrefs.getSelectionVersion(context, appWidgetId))
                    putExtra("month_density", model.monthDensity.name)
                    data = Uri.parse("timeleaf://widget/month/$appWidgetId/list/${model.selectedDate}/" +
                        "${MonthWidgetPrefs.getSelectionVersion(context, appWidgetId)}/${model.snapshot?.owner?.hashCode()}/${model.monthDensity.name}")
                }
                views.setRemoteAdapter(R.id.widget_month_events, service)
            }
            if (model.selectedEvents.isEmpty()) {
                views.setViewVisibility(R.id.widget_month_events, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_month_empty, android.view.View.VISIBLE)
                return
            }
            views.setViewVisibility(R.id.widget_month_empty, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_month_events, android.view.View.VISIBLE)
        }

        internal fun eventRow(context: Context, event: WidgetDayEvent, date: LocalDate, density: MonthDensity = MonthDensity.STANDARD): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_month_event_item)
            // Set both modes explicitly: launchers may reapply onto a previously compact row.
            val compact = density == MonthDensity.COMPACT
            val dp = context.resources.displayMetrics.density
            val padding = ((if (compact) 3 else 6) * dp).toInt()
            row.setInt(R.id.widget_event_root, "setMinimumHeight", ((if (compact) 48 else 56) * dp).toInt())
            row.setViewPadding(R.id.widget_event_root, 0, padding, 0, padding)
            row.setTextViewTextSize(R.id.widget_event_title, TypedValue.COMPLEX_UNIT_SP, if (compact) 13f else 14f)
            row.setInt(R.id.widget_event_title, "setMaxLines", if (compact) 1 else 2)
            row.setTextViewTextSize(R.id.widget_event_time, TypedValue.COMPLEX_UNIT_SP, if (compact) 11f else 12f)
            row.setTextViewText(R.id.widget_event_time, timeLabelText(context, event.timeLabel))
            row.setTextViewText(R.id.widget_event_title, if (event.isTask) "\u2611 ${event.title}" else event.title)
            row.setInt(R.id.widget_event_color, "setColorFilter", if (event.busy) context.getColor(R.color.widget_muted) else event.colorInt)
            val subtitle = event.people.ifBlank { if (event.pending) context.getString(R.string.widget_pending) else "" }
            row.setTextViewText(R.id.widget_event_people, subtitle)
            row.setViewVisibility(R.id.widget_event_people, if (subtitle.isBlank()) android.view.View.GONE else android.view.View.VISIBLE)
            row.setOnClickFillInIntent(R.id.widget_event_root, Intent(Intent.ACTION_VIEW, event.deepLink(date)))
            return row
        }

        /**
         * The first line of a time label (start time, "All day", "Task") is emphasized; any
         * following line (the end time) stays secondary so a row reads start → end at a glance.
         */
        private fun timeLabelText(context: Context, label: String): CharSequence {
            val text = SpannableString(label)
            val firstLineEnd = label.indexOf('\n').let { if (it < 0) label.length else it }
            text.setSpan(ForegroundColorSpan(context.getColor(R.color.widget_text)), 0, firstLineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (firstLineEnd < label.length) {
                text.setSpan(RelativeSizeSpan(0.92f), firstLineEnd + 1, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return text
        }

        private fun setDot(views: RemoteViews, viewId: Int, color: Int?, pending: Boolean, alpha: Int) {
            if (color == null) {
                views.setViewVisibility(viewId, android.view.View.GONE)
            } else {
                views.setViewVisibility(viewId, android.view.View.VISIBLE)
                views.setImageViewResource(viewId, if (pending) R.drawable.widget_dot_pending else R.drawable.widget_dot)
                views.setInt(viewId, "setColorFilter", color)
                // ImageView.setImageAlpha is remotable on every supported API; View.setAlpha is not before 31.
                views.setInt(viewId, "setImageAlpha", alpha)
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

/**
 * Size-dependent layout for the month grid. Every value is in dp (or sp for text) and is derived
 * so that a week row can always hold its cells: a date row needs [numberDp] (+ [dotGap] + 5dp of
 * dots when no multi-day bars share the week) and each bar lane needs [lanePitch]. Rows are sized
 * for the lanes this month actually uses, so surplus widget height flows to the agenda list
 * instead of stretching the grid.
 */
internal data class WidgetGridLayout(
    val numberDp: Float,
    val numberSp: Float,
    val dotGap: Float,
    val lanePitch: Float,
    val maxLanes: Int,
    val gridHeight: Float,
    val subtitleHeight: Float,
    val selectedHeaderHeight: Float,
    val rootVerticalPadding: Float,
    val titleSp: Float,
    val showSync: Boolean,
) {
    companion object {
        const val DOT_DP = 5f
        private const val LANE_CAP = 3
        private const val MAX_ROW_SLACK_DP = 8f

        /** @param neededLanes the largest number of multi-day lanes any week of the month requires. */
        fun forHeight(height: Int, fontScale: Float, neededLanes: Int, density: MonthDensity): WidgetGridLayout {
            val compact = height < 380
            val legacy = Build.VERSION.SDK_INT < 31
            // Larger numbers only when the grid is tall and no multi-day bars compete for row height,
            // so every week of a month shares one cell size.
            val spacious = height >= 480 && neededLanes == 0 && !legacy
            val numberDp = if (spacious) 20f else 18f
            val numberSp = if (spacious) 12f else 11f
            val dotGap = when {
                compact && !legacy -> 0f
                spacious -> 2f
                else -> 1f
            }
            val subtitleHeight = if (compact) 16f else 20f
            val selectedHeaderHeight = if (compact && !legacy) 20f else 24f
            val rootVerticalPadding = if (compact) 6f else 8f
            val showSync = height >= 440
            val weekdayRow = kotlin.math.ceil(11f * fontScale * 1.2f) + 4f
            val fixedChrome = rootVerticalPadding * 2 + 48f + subtitleHeight + weekdayRow + 3f + selectedHeaderHeight +
                (if (showSync) 16f else 0f)
            val stacked = numberDp + dotGap + DOT_DP
            val pitch = kotlin.math.ceil(density.widgetSpanMetrics().pitch(fontScale) * 2) / 2
            val gridBudget = if (legacy) 144f else (height - fixedChrome - 56f).coerceAtLeast(stacked * 6)
            val maxLanes = ((gridBudget / 6 - numberDp) / pitch).toInt().coerceIn(0, minOf(neededLanes, LANE_CAP))
            val baseWeek = maxOf(stacked, numberDp + maxLanes * pitch)
            // A little breathing room on tall widgets, but never more than the list would miss.
            val slack = if (compact) 0f else kotlin.math.floor(gridBudget / 6 - baseWeek).coerceIn(0f, MAX_ROW_SLACK_DP)
            val gridHeight = if (legacy) 144f else (baseWeek + slack) * 6
            return WidgetGridLayout(
                numberDp = numberDp,
                numberSp = numberSp,
                dotGap = dotGap,
                lanePitch = pitch,
                maxLanes = maxLanes,
                gridHeight = gridHeight,
                subtitleHeight = subtitleHeight,
                selectedHeaderHeight = selectedHeaderHeight,
                rootVerticalPadding = rootVerticalPadding,
                titleSp = if (height >= 480) 16f else 15f,
                showSync = showSync,
            )
        }
    }
}

internal enum class MonthWidgetContent(val includesEvents: Boolean, val includesTasks: Boolean) {
    EVENTS(true, false), TASKS(false, true), BOTH(true, true),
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
    private fun peopleKey(widgetId: Int) = "people_$widgetId"
    private fun contentKey(widgetId: Int) = "content_$widgetId"

    fun getContent(context: Context, widgetId: Int): MonthWidgetContent =
        if (getShowTasks(context, widgetId)) MonthWidgetContent.BOTH else MonthWidgetContent.EVENTS

    private fun tasksKey(widgetId: Int) = "show_tasks_$widgetId"

    fun getShowTasks(context: Context, widgetId: Int): Boolean =
        prefs(context).getBoolean(tasksKey(widgetId),
            prefs(context).getString(contentKey(widgetId), null) in setOf("TASKS", "BOTH"))

    fun toggleTasks(context: Context, widgetId: Int) {
        // Same lock order as sync/render. Invalidate old generations without clearing data.
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                prefs(context).edit()
                    .putBoolean(tasksKey(widgetId), !getShowTasks(context, widgetId))
                    .putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                    .commit()
            }
        }
    }

    fun getPeople(context: Context, widgetId: Int): Set<String>? =
        prefs(context).getStringSet(peopleKey(widgetId), null)?.toSet()

    private fun calendarsKey(widgetId: Int) = "calendars_$widgetId"

    fun getCalendars(context: Context, widgetId: Int): Set<String> =
        prefs(context).getStringSet(calendarsKey(widgetId), null)?.toSet().orEmpty()

    // calendars == null keeps the stored calendar selection.
    fun setPeople(context: Context, widgetId: Int, people: Set<String>, calendars: Set<String>? = null,
        content: MonthWidgetContent? = null) {
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                val preferences = prefs(context)
                preferences.edit()
                    .putStringSet(peopleKey(widgetId), people.toSet())
                    .apply { if (calendars != null) putStringSet(calendarsKey(widgetId), calendars.toSet()) }
                    .apply { if (content != null) putBoolean(tasksKey(widgetId), content.includesTasks) }
                    .putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                    .remove(cacheMonthOffsetKey(widgetId))
                    .remove(cachePayloadKey(widgetId))
                    .remove(cacheWrittenAtKey(widgetId))
                    .commit()
                MonthWidgetStore.clear(context, widgetId)
            }
        }
    }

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
    @Synchronized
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
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                prefs(context).edit()
                    .remove(contentKey(widgetId))
                    .remove(tasksKey(widgetId))
                    .remove(peopleKey(widgetId))
                    .remove(calendarsKey(widgetId))
                    .remove(monthOffsetKey(widgetId))
                    .remove(selectedEpochDayKey(widgetId))
                    // Monotonic tombstone: recreation cannot admit a pre-deletion render.
                    .putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                    .remove(displayMonthOffsetKey(widgetId))
                    .remove(displayEpochDayKey(widgetId))
                    .remove(cacheMonthOffsetKey(widgetId))
                    .remove(cachePayloadKey(widgetId))
                    .remove(cacheWrittenAtKey(widgetId))
                    .commit()
            }
        }
    }

    fun clearCache(context: Context, widgetId: Int) {
        prefs(context).edit()
            .remove(cacheMonthOffsetKey(widgetId))
            .remove(cachePayloadKey(widgetId))
            .remove(cacheWrittenAtKey(widgetId))
            .apply()
    }
}

internal object MonthWidgetDataSource {
    suspend fun getModel(
        context: Context,
        appWidgetId: Int,
        state: MonthWidgetState = resolveWidgetState(context, appWidgetId),
    ): MonthWidgetModel = withContext(Dispatchers.IO) {
        val preferences = com.timeleaf.data.preferences.UserPreferencesRepository(context).prefsFlow.first()
        val zone = preferences.displayZone()
        val today = LocalDate.now(zone)

        val monthOffset = state.monthOffset
        val currentMonth = today.withDayOfMonth(1).plusMonths(monthOffset.toLong())
        val selectedDate = resolveSelectedDate(
            state.selectedEpochDay,
            currentMonth,
            today,
        )

        val gridStart = currentMonth.minusDays((currentMonth.dayOfWeek.value - 1).toLong())

        val snapshot = MonthWidgetStore.read(context, appWidgetId, currentMonth, zone)
        val showTasks = MonthWidgetPrefs.getShowTasks(context, appWidgetId)
        val occurrences = snapshot?.entries.orEmpty().filter { showTasks || !it.task }.map { entry ->
            WidgetOccurrence(entry.id, entry.title, Instant.parse(entry.start), Instant.parse(entry.end),
                entry.allDay, entry.color ?: "#777777", entry.busy, entry.people, entry.pending,
                isTask = entry.task, pinned = entry.pinned)
        }

        val weeks = (0..5).flatMap { week ->
            (0..6).map { day -> gridStart.plusDays((week * 7 + day).toLong()) }
        }

        val dayCells = weeks.map { date ->
            val daily = occurrences.filter { it.overlaps(date, zone) }
                .sortedWith(compareBy<WidgetOccurrence> { !it.allDay }.thenBy { it.start })
            WidgetDayCell(
                date = date,
                isCurrentMonth = date.month == currentMonth.month,
                isToday = date == today,
                isSelected = date == selectedDate,
                dotColors = daily.filterNot { eventSpansDays(it.start, it.end, it.calendarZone(zone)) }.take(3).map { parseCalendarColorInt(it.colorHex) },
                pendingDots = daily.filterNot { eventSpansDays(it.start, it.end, it.calendarZone(zone)) }.take(3).map { it.pending },
                hasMore = daily.size > 3 || daily.count { eventSpansDays(it.start, it.end, it.calendarZone(zone)) } > 1,
            )
        }

        val selectedEvents = occurrences
            .asSequence()
            .filter { it.overlaps(selectedDate, zone) }
            .sortedWith(compareBy<WidgetOccurrence> { !it.allDay }.thenBy { it.start })
            .map {
                WidgetDayEvent(
                    id = it.id,
                    title = it.title,
                    timeLabel = if (it.isTask) context.getString(R.string.widget_task_label) else it.toTimeLabel(context, selectedDate, zone),
                    colorInt = parseCalendarColorInt(it.colorHex),
                    busy = it.busy,
                    people = it.people,
                    pending = it.pending,
                    isTask = it.isTask,
                )
            }
            .toList()

        MonthWidgetModel(
            currentMonth = currentMonth,
            selectedDate = selectedDate,
            occurrences = occurrences,
            dayCells = dayCells,
            selectedEvents = selectedEvents,
            snapshot = snapshot,
            zone = zone,
            monthDensity = preferences.monthDensity,
            showTasks = showTasks,
        )
    }

    internal fun resolveWidgetState(context: Context, appWidgetId: Int): MonthWidgetState {
        val selectedEpochDay = MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) ?: LocalDate.now().toEpochDay()
        val monthOffset = ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1),
            LocalDate.ofEpochDay(selectedEpochDay).withDayOfMonth(1)).toInt()
        return MonthWidgetState(monthOffset = monthOffset, selectedEpochDay = selectedEpochDay)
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

}

internal data class MonthWidgetState(
    val monthOffset: Int,
    val selectedEpochDay: Long,
)

internal data class MonthWidgetModel(
    val currentMonth: LocalDate,
    val selectedDate: LocalDate,
    val occurrences: List<WidgetOccurrence>,
    val dayCells: List<WidgetDayCell>,
    val selectedEvents: List<WidgetDayEvent>,
    val snapshot: MonthWidgetSnapshot?,
    val zone: ZoneId = ZoneId.systemDefault(),
    val monthDensity: MonthDensity = MonthDensity.STANDARD,
    val showTasks: Boolean = false,
)

internal data class WidgetDayCell(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val isSelected: Boolean,
    val dotColors: List<Int>,
    val pendingDots: List<Boolean>,
    val hasMore: Boolean,
)

internal data class WidgetOccurrence(
    val id: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val colorHex: String,
    val busy: Boolean,
    val people: String,
    val pending: Boolean,
    val isTask: Boolean = false,
    val pinned: Boolean = false,
)

private fun WidgetOccurrence.calendarZone(zone: ZoneId): ZoneId =
    if (allDay && !isTask) java.time.ZoneOffset.UTC else zone

private fun WidgetOccurrence.overlaps(day: LocalDate, zone: ZoneId): Boolean {
    val eventZone = calendarZone(zone)
    val startDate = start.atZone(eventZone).toLocalDate()
    val endDate = inclusiveEndDate(eventZone)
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

private fun WidgetOccurrence.toTimeLabel(context: Context, day: LocalDate, zone: ZoneId): String {
    if (allDay) return context.getString(R.string.widget_all_day)
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM", Locale.getDefault())
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    val startLocal = start.atZone(zone)
    val endLocal = end.atZone(zone)
    val startsToday = startLocal.toLocalDate() == day
    val endsToday = endLocal.toLocalDate() == day

    return when {
        startsToday && endsToday -> "${startLocal.format(timeFormatter)}\n${endLocal.format(timeFormatter)}"
        startsToday -> context.getString(R.string.widget_from_time, startLocal.format(timeFormatter))
        endsToday -> context.getString(R.string.widget_until_time, endLocal.format(timeFormatter))
        else -> context.getString(R.string.widget_multi_day, startLocal.format(dateFormatter), endLocal.format(dateFormatter))
    }
}

internal data class WidgetDayEvent(
    val id: String,
    val title: String,
    val timeLabel: String,
    val colorInt: Int,
    val busy: Boolean,
    val people: String,
    val pending: Boolean,
    val isTask: Boolean = false,
)

internal fun WidgetDayEvent.deepLink(date: LocalDate): Uri = when {
    busy -> Uri.parse("timeleaf://calendar?date=$date")
    isTask -> Uri.Builder().scheme("timeleaf").authority("task").appendPath(id).build()
    else -> Uri.Builder().scheme("timeleaf").authority("event").appendPath(id)
        .appendQueryParameter("details", "true").build()
}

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
