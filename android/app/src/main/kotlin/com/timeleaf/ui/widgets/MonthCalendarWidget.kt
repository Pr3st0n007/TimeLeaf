package com.timeleaf.ui.widgets

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.GermanPublicHolidayPreferences
import com.timeleaf.domain.model.GermanPublicHolidays
import com.timeleaf.ui.MainActivity
import com.timeleaf.ui.shared.parsePickerHex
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
            GermanPublicHolidayPreferences.clearWidget(context, it)
            MonthWidgetStore.clearForDeletedWidget(context, it)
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
                val selectionChanged =
                    MonthWidgetPrefs.getMonthOffset(context, appWidgetId) != monthOffset ||
                        MonthWidgetPrefs.getSelectedEpochDay(context, appWidgetId) != selectedEpochDay

                if (!selectionChanged) {
                    Log.d(WIDGET_ACTION_TAG, "SelectDateAction: skipping no-op update")
                } else {
                    MonthWidgetPrefs.setSelection(context, appWidgetId, monthOffset, selectedEpochDay)
                    Log.d(WIDGET_ACTION_TAG, "SelectDateAction: requesting widget refresh")
                    runOffMainThread { refreshSingle(context, appWidgetId) }
                    Log.d(WIDGET_ACTION_TAG, "SelectDateAction: widget refresh requested")
                }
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
            ids.forEach { refreshSingle(context, it, fetch) }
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
            val month = LocalDate.ofEpochDay(state.selectedEpochDay).withDayOfMonth(1)
            val snapshot = MonthWidgetStore.read(context, appWidgetId, month)
            val needsFetch = fetch && (snapshot == null || System.currentTimeMillis() - snapshot.syncedAt > 60_000 ||
                MonthWidgetStore.isOffline(context, appWidgetId))
            if (needsFetch) {
                MonthWidgetPrefs.setSyncStatus(context, appWidgetId, versionAtStart, MonthWidgetSyncStatus.LOADING)
            }
            // One atomic push renders the label, the day grid and the event list together, so the
            // three surfaces can never display different selection generations.
            updateWidget(context, manager, appWidgetId, state, versionAtStart)
            if (needsFetch) MonthWidgetSyncWorker.enqueue(context, appWidgetId)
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
                        MonthWidgetPrefs.getSelectionVersion(context, appWidgetId) != expectedVersion) ||
                        (model.snapshot != null && MonthWidgetStore.isProjectionBlocked(context, appWidgetId)) ||
                        model.isOffline != MonthWidgetStore.isOffline(context, appWidgetId)) return false
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
            if (Build.VERSION.SDK_INT < 31) {
                notifyLegacyCollectionDataChanged(appWidgetManager, appWidgetId)
            }
            Log.d(WIDGET_ACTION_TAG, "Widget rendered in ${SystemClock.elapsedRealtime() - startedAt}ms")
            return true
        }

        @Suppress("DEPRECATION")
        private fun notifyLegacyCollectionDataChanged(appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            // API 31 collection items replace the legacy notify callback on newer Android versions.
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_month_events)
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
            val syncStatus = MonthWidgetPrefs.getSyncStatus(context, appWidgetId)
            val emptyMessage = when {
                !SessionStore.hasSession(context) -> R.string.widget_sign_in
                snapshot == null && model.showTasks -> R.string.widget_month_no_items
                snapshot == null -> R.string.widget_month_no_events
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
            val selection = snapshot ?: MonthWidgetStore.readSelection(context, appWidgetId)
            val people = selection?.people.orEmpty().map { it.name } + selection?.calendarNames.orEmpty()
            val contentLabel = context.getString(if (model.showTasks) R.string.widget_content_both else R.string.widget_content_events)
            val selectionLabel = if (people.isEmpty()) context.getString(R.string.widget_choose_people)
                else people.take(2).joinToString(" · ") + if (people.size > 2) " +${people.size - 2}" else ""
            views.setTextViewText(R.id.widget_month_people, selectionLabel)
            views.setContentDescription(R.id.widget_month_people,
                context.getString(R.string.widget_configure_content, contentLabel, selectionLabel))
            val formattedSyncTime = model.lastSyncedAt?.let {
                android.text.format.DateFormat.getDateFormat(context).format(it) + " " +
                    android.text.format.DateFormat.getTimeFormat(context).format(it)
            }
            val syncStatusText = when (syncStatus) {
                MonthWidgetSyncStatus.RETRYING -> context.getString(R.string.widget_sync_retrying)
                MonthWidgetSyncStatus.FAILED -> context.getString(R.string.widget_sync_failed)
                else -> null
            }
            val syncLabel = when {
                model.isOffline -> formattedSyncTime?.let {
                    context.getString(R.string.widget_sync_time_offline, it)
                } ?: context.getString(R.string.widget_sync_offline)
                syncStatusText != null && formattedSyncTime != null ->
                    context.getString(R.string.widget_sync_time_status, formattedSyncTime, syncStatusText)
                syncStatusText != null -> syncStatusText
                formattedSyncTime != null -> context.getString(R.string.widget_sync_time, formattedSyncTime)
                else -> ""
            }
            views.setTextViewText(R.id.widget_month_sync, syncLabel)
            views.setTextViewText(R.id.widget_month_sync_compact, syncLabel)

            val compactSync = height < 380 && syncLabel.isNotEmpty()
            val layout = WidgetGridLayout.forHeight(height, fontScale, model.dayCells.size / 7,
                height >= 380 && syncLabel.isNotEmpty())
            views.setViewVisibility(R.id.widget_month_sync, if (layout.showSync) android.view.View.VISIBLE else android.view.View.GONE)
            views.setViewVisibility(R.id.widget_month_sync_compact, if (compactSync) android.view.View.VISIBLE else android.view.View.GONE)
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
            renderGrid(context, views, appWidgetId, model, layout)
            renderEvents(context, views, appWidgetId, model)

            return views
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

            val openCalendar = Intent(Intent.ACTION_VIEW, "timeleaf://calendar?date=$selectedDate".toUri()).apply {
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
                data = "timeleaf://calendar?date=$selectedDate&create=true".toUri()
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
                data = "timeleaf://widget/month/$appWidgetId/configure".toUri()
            }
            views.setOnClickPendingIntent(R.id.widget_month_people, PendingIntent.getActivity(context,
                appWidgetId, configure, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }

        /**
         * Renders the month's four to six weeks inline into the parent RemoteViews. Inline rendering (instead of
         * a RemoteViewsService/Factory collection) is deliberate: the selected-date label, the grid
         * highlight and the event list are all built from the SAME [model] and pushed in a single
         * updateAppWidget call, so they are atomically consistent. A collection refreshes through a
         * separate async channel and could display a different selection generation than the label.
         */
        private fun renderGrid(context: Context, views: RemoteViews, appWidgetId: Int, model: MonthWidgetModel, layout: WidgetGridLayout) {
            val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())
            views.removeAllViews(R.id.widget_month_grid)
            model.dayCells.chunked(7).forEachIndexed { weekIndex, week ->
                val row = RemoteViews(context.packageName, R.layout.widget_month_week_row)
                if (Build.VERSION.SDK_INT >= 31) {
                    row.setViewLayoutHeight(R.id.widget_week_row, 0f, TypedValue.COMPLEX_UNIT_DIP)
                }
                week.forEachIndexed { dayIndex, day ->
                    val cell = RemoteViews(context.packageName, R.layout.widget_month_day_cell)
                    cell.setTextViewText(R.id.widget_day_number, day.date.dayOfMonth.toString())
                    if (Build.VERSION.SDK_INT >= 31) {
                        cell.setViewLayoutWidth(R.id.widget_day_number, layout.numberDp, TypedValue.COMPLEX_UNIT_DIP)
                        cell.setViewLayoutHeight(R.id.widget_day_number, layout.numberDp, TypedValue.COMPLEX_UNIT_DIP)
                        cell.setTextViewTextSize(R.id.widget_day_number, TypedValue.COMPLEX_UNIT_SP, layout.numberSp)
                        cell.setViewLayoutMargin(R.id.widget_day_dots, RemoteViews.MARGIN_TOP, layout.dotGap, TypedValue.COMPLEX_UNIT_DIP)
                        // A corner badge, not body text: the full count is in the cell's content description.
                        cell.setTextViewTextSize(R.id.widget_day_more, TypedValue.COMPLEX_UNIT_SP, 11f)
                    }
                    cell.setInt(R.id.widget_day_click_target, "setBackgroundResource",
                        if (day.isSelected) R.drawable.widget_day_cell_selected else 0)
                    cell.setInt(R.id.widget_day_number, "setBackgroundResource",
                        if (day.isToday) R.drawable.widget_day_selected else 0)
                    val textColor = when {
                        day.isToday -> context.getColor(R.color.widget_on_primary)
                        !day.isCurrentMonth -> context.getColor(R.color.widget_muted)
                        else -> context.getColor(R.color.widget_text)
                    }
                    cell.setTextColor(R.id.widget_day_number, textColor)
                    // Adjacent-month days keep their dots for orientation, but recede visually.
                    val dotAlpha = if (day.isCurrentMonth) 255 else 102
                    setEventDot(cell, R.id.widget_day_dot_1, R.id.widget_day_ring_1, R.id.widget_day_label_dot_1,
                        day.dotColors.getOrNull(0), day.labelDotColors.getOrNull(0),
                        day.pendingDots.getOrNull(0) == true, dotAlpha)
                    setEventDot(cell, R.id.widget_day_dot_2, R.id.widget_day_ring_2, R.id.widget_day_label_dot_2,
                        day.dotColors.getOrNull(1), day.labelDotColors.getOrNull(1),
                        day.pendingDots.getOrNull(1) == true, dotAlpha)
                    setEventDot(cell, R.id.widget_day_dot_3, R.id.widget_day_ring_3, R.id.widget_day_label_dot_3,
                        day.dotColors.getOrNull(2), day.labelDotColors.getOrNull(2),
                        day.pendingDots.getOrNull(2) == true, dotAlpha)
                    val totalCount = model.occurrences.count { it.overlaps(day.date, model.zone) }
                    val hiddenCount = (totalCount - day.dotColors.size).coerceAtLeast(0)
                    cell.setTextViewText(R.id.widget_day_more, "+$hiddenCount")
                    cell.setTextColor(R.id.widget_day_more,
                        context.getColor(if (day.isCurrentMonth) R.color.widget_secondary else R.color.widget_muted))
                    cell.setViewVisibility(R.id.widget_day_more, if (hiddenCount > 0) android.view.View.VISIBLE else android.view.View.GONE)
                    cell.setViewVisibility(
                        R.id.widget_day_holiday,
                        if (day.holidayNames.isNotEmpty()) android.view.View.VISIBLE else android.view.View.GONE,
                    )
                    cell.setContentDescription(R.id.widget_day_click_target,
                        day.date.format(dateFormatter) +
                            (if (day.isSelected) context.getString(R.string.widget_day_selected_suffix) else if (day.isToday) context.getString(R.string.widget_day_today_suffix) else "") +
                            (if (totalCount + day.holidayNames.size > 0) ", " + context.resources.getQuantityString(
                                R.plurals.widget_day_entry_count,
                                totalCount + day.holidayNames.size,
                                totalCount + day.holidayNames.size,
                            ) else "") +
                            day.calendarNames.takeIf { it.isNotEmpty() }?.let { ", " + it.joinToString(", ") }.orEmpty() +
                            day.holidayNames.takeIf { it.isNotEmpty() }?.let { ", " + it.joinToString(", ") }.orEmpty())

                    val epochDay = day.date.toEpochDay()
                    val selectIntent = daySelectionIntent(context, appWidgetId, epochDay)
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
                    data = ("timeleaf://widget/month/$appWidgetId/list/${model.selectedDate}/" +
                        "${MonthWidgetPrefs.getSelectionVersion(context, appWidgetId)}/${model.snapshot?.owner?.hashCode()}/${model.monthDensity.name}").toUri()
                }
                setLegacyRemoteAdapter(views, service)
            }
            if (model.selectedEvents.isEmpty()) {
                views.setViewVisibility(R.id.widget_month_events, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_month_empty, android.view.View.VISIBLE)
                return
            }
            views.setViewVisibility(R.id.widget_month_empty, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_month_events, android.view.View.VISIBLE)
        }

        @Suppress("DEPRECATION")
        private fun setLegacyRemoteAdapter(views: RemoteViews, service: Intent) {
            // The collection-item overload introduced in API 31 is unavailable to older widgets.
            views.setRemoteAdapter(R.id.widget_month_events, service)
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
            row.setInt(
                R.id.widget_event_color,
                "setColorFilter",
                when {
                    event.isHoliday -> context.getColor(R.color.widget_holiday)
                    event.busy -> context.getColor(R.color.widget_muted)
                    else -> event.colorInt
                },
            )
            setDot(row, R.id.widget_event_label_color, event.labelColorInt, false, 255)
            row.setContentDescription(
                R.id.widget_event_root,
                listOfNotNull(event.title, event.calendarName?.takeIf(String::isNotBlank)).joinToString(", "),
            )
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
                // setColorFilter(int) uses SRC_ATOP, which blends a translucent tint with the
                // white drawable instead of making it translucent. Apply color alpha separately.
                views.setInt(viewId, "setColorFilter", color or 0xFF000000.toInt())
                // ImageView.setImageAlpha is remotable on every supported API; View.setAlpha is not before 31.
                views.setInt(viewId, "setImageAlpha", ((color ushr 24) * alpha + 127) / 255)
            }
        }

        private fun setEventDot(
            views: RemoteViews,
            calendarDotId: Int,
            calendarRingId: Int,
            labelDotId: Int,
            calendarColor: Int?,
            labelColor: Int?,
            pending: Boolean,
            alpha: Int,
        ) {
            if (calendarColor == null) {
                views.setViewVisibility(calendarDotId, android.view.View.GONE)
                views.setViewVisibility(calendarRingId, android.view.View.GONE)
                views.setViewVisibility(labelDotId, android.view.View.GONE)
                return
            }
            if (labelColor == null) {
                views.setViewVisibility(calendarRingId, android.view.View.GONE)
                views.setViewVisibility(labelDotId, android.view.View.GONE)
                setDot(views, calendarDotId, calendarColor, pending, alpha)
                return
            }
            views.setViewVisibility(calendarDotId, android.view.View.GONE)
            views.setViewVisibility(calendarRingId, android.view.View.VISIBLE)
            views.setImageViewResource(
                calendarRingId,
                if (pending) R.drawable.widget_dot_pending_combined else R.drawable.widget_dot_ring,
            )
            views.setInt(calendarRingId, "setColorFilter", calendarColor)
            views.setInt(calendarRingId, "setImageAlpha", alpha)
            setDot(views, labelDotId, labelColor, false, alpha)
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
 * Size-dependent layout for the month grid (dp, or sp for text). Week rows keep the same
 * compact height across months; fewer weeks leave more room for the selected day's agenda.
 */
internal data class WidgetGridLayout(
    val numberDp: Float,
    val numberSp: Float,
    val dotGap: Float,
    val gridHeight: Float,
    val subtitleHeight: Float,
    val selectedHeaderHeight: Float,
    val rootVerticalPadding: Float,
    val titleSp: Float,
    val showSync: Boolean,
) {
    companion object {
        const val DOT_DP = 6f
        private const val MAX_ROW_DP = 44f
        /** One full two-line agenda row (56dp minimum plus text growth) must always stay visible. */
        private const val MIN_LIST_DP = 64f

        fun forHeight(height: Int, fontScale: Float, weekCount: Int, forceShowSync: Boolean = false): WidgetGridLayout {
            val compact = height < 380
            val legacy = Build.VERSION.SDK_INT < 31
            val subtitleHeight = kotlin.math.ceil(16f * fontScale).coerceAtLeast(if (compact) 16f else 20f)
            val selectedHeaderHeight = if (compact && !legacy) 18f else 24f
            val rootVerticalPadding = if (compact) 6f else 8f
            val showSync = height >= 440 || forceShowSync
            val weekdayRow = kotlin.math.ceil(11f * fontScale * 1.2f) + 2f
            // Grid lines: one above each week plus the closing divider.
            val fixedChrome = rootVerticalPadding * 2 + 48f + subtitleHeight + weekdayRow + 7f + selectedHeaderHeight +
                (if (showSync) 16f else 0f)
            val available = height - fixedChrome
            val originalRow = if (legacy) 24f
                else kotlin.math.floor(minOf(available - MIN_LIST_DP, available * 0.6f) / 6).coerceIn(23f, MAX_ROW_DP)
            val (numberDp, numberSp) = when {
                originalRow >= 38f -> 24f to 13f
                originalRow >= 30f -> 22f to 12f
                else -> 18f to 11f
            }
            // Six weeks use roughly the space five previously used, without shrinking dates/dots.
            val row = if (legacy) 24f else kotlin.math.floor(originalRow * (5f / 6f))
                .coerceAtLeast(numberDp + DOT_DP)
            val dotGap = (row - numberDp - DOT_DP).coerceIn(0f, 3f)
            return WidgetGridLayout(
                numberDp = numberDp,
                numberSp = numberSp,
                dotGap = dotGap,
                gridHeight = (row + 1) * weekCount,
                subtitleHeight = subtitleHeight,
                selectedHeaderHeight = selectedHeaderHeight,
                rootVerticalPadding = rootVerticalPadding,
                titleSp = if (height >= 480) 16f else 15f,
                showSync = showSync,
            )
        }
    }
}

internal enum class MonthWidgetContent(val includesTasks: Boolean) {
    EVENTS(false), TASKS(true), BOTH(true),
}

internal object MonthWidgetPrefs {
    private const val PREFS_NAME = "month_widget_state"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun monthOffsetKey(widgetId: Int) = "month_offset_$widgetId"
    private fun selectedEpochDayKey(widgetId: Int) = "selected_epoch_day_$widgetId"
    private fun selectionVersionKey(widgetId: Int) = "selection_version_$widgetId"
    private fun syncStatusKey(widgetId: Int) = "sync_status_$widgetId"
    private fun syncStatusVersionKey(widgetId: Int) = "sync_status_version_$widgetId"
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
                prefs(context).edit(commit = true) {
                    putBoolean(tasksKey(widgetId), !getShowTasks(context, widgetId))
                    putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                }
            }
        }
    }

    fun getPeople(context: Context, widgetId: Int): Set<String>? =
        prefs(context).getStringSet(peopleKey(widgetId), null)?.toSet()

    private fun calendarsKey(widgetId: Int) = "calendars_$widgetId"

    fun getCalendars(context: Context, widgetId: Int): Set<String> =
        prefs(context).getStringSet(calendarsKey(widgetId), null)?.toSet().orEmpty()

    // calendars == null keeps the stored calendar selection.
    @SuppressLint("ApplySharedPref")
    fun setPeople(context: Context, widgetId: Int, people: Set<String>, calendars: Set<String>? = null,
        content: MonthWidgetContent? = null) {
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                val preferences = prefs(context)
                preferences.edit(commit = true) {
                    putStringSet(peopleKey(widgetId), people.toSet())
                    if (calendars != null) putStringSet(calendarsKey(widgetId), calendars.toSet())
                    if (content != null) putBoolean(tasksKey(widgetId), content.includesTasks)
                    putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                    remove(cacheMonthOffsetKey(widgetId))
                    remove(cachePayloadKey(widgetId))
                    remove(cacheWrittenAtKey(widgetId))
                    // Commit the new filters and generation before invalidating their cached projection.
                }
                MonthWidgetStore.clear(context, widgetId)
            }
        }
    }

    fun hasMonthOffset(context: Context, widgetId: Int): Boolean =
        prefs(context).contains(monthOffsetKey(widgetId))

    fun getMonthOffset(context: Context, widgetId: Int): Int =
        prefs(context).getInt(monthOffsetKey(widgetId), 0)

    @SuppressLint("ApplySharedPref")
    fun setMonthOffset(context: Context, widgetId: Int, value: Int) {
        // Persist defaults before the first widget refresh reads its selection.
        prefs(context).edit(commit = true) { putInt(monthOffsetKey(widgetId), value) }
    }

    fun getSelectedEpochDay(context: Context, widgetId: Int): Long? {
        val key = selectedEpochDayKey(widgetId)
        if (!prefs(context).contains(key)) return null
        return prefs(context).getLong(key, LocalDate.now().toEpochDay())
    }

    @SuppressLint("ApplySharedPref")
    fun setSelectedEpochDay(context: Context, widgetId: Int, value: Long) {
        // Persist defaults before the first widget refresh reads its selection.
        prefs(context).edit(commit = true) { putLong(selectedEpochDayKey(widgetId), value) }
    }

    /** Monotonic counter bumped on every user-driven selection change. */
    fun getSelectionVersion(context: Context, widgetId: Int): Long =
        prefs(context).getLong(selectionVersionKey(widgetId), 0L)

    fun getSyncStatus(context: Context, widgetId: Int): MonthWidgetSyncStatus? {
        val preferences = prefs(context)
        if (preferences.getLong(syncStatusVersionKey(widgetId), -1L) != getSelectionVersion(context, widgetId)) return null
        return preferences.getString(syncStatusKey(widgetId), null)?.let {
            runCatching { MonthWidgetSyncStatus.valueOf(it) }.getOrNull()
        }
    }

    fun setSyncStatus(context: Context, widgetId: Int, expectedVersion: Long, status: MonthWidgetSyncStatus) {
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                if (getSelectionVersion(context, widgetId) != expectedVersion) return
                prefs(context).edit(commit = true) {
                    putLong(syncStatusVersionKey(widgetId), expectedVersion)
                    putString(syncStatusKey(widgetId), status.name)
                }
            }
        }
    }

    fun clearSyncStatus(context: Context, widgetId: Int, expectedVersion: Long) {
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                val preferences = prefs(context)
                if (preferences.getLong(syncStatusVersionKey(widgetId), -1L) != expectedVersion) return
                preferences.edit(commit = true) {
                    remove(syncStatusVersionKey(widgetId))
                    remove(syncStatusKey(widgetId))
                }
            }
        }
    }

    /**
     * Atomically persists the selection (month offset + selected day) and bumps the monotonic
     * selection version in a single synchronous (committed) transaction. Returns the new version.
     * Synchronous + atomic so an immediate read-back during refresh always sees a consistent,
     * up-to-date selection and a strictly increasing version for last-write-wins gating.
     */
    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun setSelection(context: Context, widgetId: Int, monthOffset: Int, selectedEpochDay: Long): Long {
        val sp = prefs(context)
        val nextVersion = sp.getLong(selectionVersionKey(widgetId), 0L) + 1
        sp.edit(commit = true) {
            putInt(monthOffsetKey(widgetId), monthOffset)
            putLong(selectedEpochDayKey(widgetId), selectedEpochDay)
            putLong(selectionVersionKey(widgetId), nextVersion)
        }
        return nextVersion
    }

    fun getCachePayload(context: Context, widgetId: Int): String? =
        prefs(context).getString(cachePayloadKey(widgetId), null)

    fun setCache(context: Context, widgetId: Int, monthOffset: Int, payload: String) {
        prefs(context).edit {
            putInt(cacheMonthOffsetKey(widgetId), monthOffset)
            putString(cachePayloadKey(widgetId), payload)
            putLong(cacheWrittenAtKey(widgetId), System.currentTimeMillis())
        }
    }

    fun clear(context: Context, widgetId: Int) {
        synchronized(MonthWidgetStore) {
            synchronized(this) {
                prefs(context).edit(commit = true) {
                    remove(contentKey(widgetId))
                    remove(tasksKey(widgetId))
                    remove(peopleKey(widgetId))
                    remove(calendarsKey(widgetId))
                    remove(monthOffsetKey(widgetId))
                    remove(selectedEpochDayKey(widgetId))
                    remove(syncStatusKey(widgetId))
                    remove(syncStatusVersionKey(widgetId))
                    // Monotonic tombstone: recreation cannot admit a pre-deletion render.
                    putLong(selectionVersionKey(widgetId), getSelectionVersion(context, widgetId) + 1)
                    remove(displayMonthOffsetKey(widgetId))
                    remove(displayEpochDayKey(widgetId))
                    remove(cacheMonthOffsetKey(widgetId))
                    remove(cachePayloadKey(widgetId))
                    remove(cacheWrittenAtKey(widgetId))
                }
            }
        }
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
        val selection = if (snapshot == null) MonthWidgetStore.readSelection(context, appWidgetId) else null
        val roomSnapshot = if (selection != null) {
            try {
                readRoomSnapshot(context, appWidgetId, currentMonth, gridStart, zone, selection)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        val displayedSnapshot = snapshot ?: roomSnapshot
        val showTasks = MonthWidgetPrefs.getShowTasks(context, appWidgetId)
        val accountKey = GermanPublicHolidayPreferences.activeAccountKey(context)
        val accountHolidayPreferences =
            GermanPublicHolidayPreferences.accountPreferences(context, accountKey)
        val occurrences = displayedSnapshot?.entries.orEmpty().filter { showTasks || !it.task }.map { entry ->
            WidgetOccurrence(entry.id, entry.title, Instant.parse(entry.start), Instant.parse(entry.end),
                entry.allDay, entry.labelColor ?: entry.color ?: "#777777", entry.busy, entry.people, entry.pending,
                isTask = entry.task, pinned = entry.pinned, calendarColorHex = entry.color,
                labelColorHex = entry.labelColor, calendarName = entry.calendarName)
        }

        val weekCount = (currentMonth.dayOfWeek.value - 1 + currentMonth.lengthOfMonth() + 6) / 7
        val weeks = (0 until weekCount * 7).map { gridStart.plusDays(it.toLong()) }
        val holidayNamesByDate = if (accountHolidayPreferences.profileEnabled) {
            (weeks.first().year.coerceAtLeast(1)..weeks.last().year.coerceAtMost(9999))
                .flatMap { GermanPublicHolidays.forYear(it, accountHolidayPreferences.selectedStates) }
                .filter { it.date in weeks.first()..weeks.last() }
                .groupBy({ it.date }, { it.name })
        } else emptyMap()

        val dayCells = weeks.map { date ->
            val daily = occurrences.filter { it.overlaps(date, zone) }
                .sortedWith(compareBy<WidgetOccurrence> { !it.allDay }.thenBy { it.start })
            WidgetDayCell(
                date = date,
                isCurrentMonth = date.month == currentMonth.month,
                isToday = date == today,
                isSelected = date == selectedDate,
                // Multi-day entries are dots on every day they cover, just like single-day ones.
                dotColors = daily.take(3).map { parseCalendarColorInt(it.calendarColorHex ?: it.colorHex) },
                pendingDots = daily.take(3).map { it.pending },
                labelDotColors = daily.take(3).map { it.labelColorHex?.let(::parseCalendarColorInt) },
                calendarNames = daily.mapNotNull { it.calendarName }.distinct(),
                hasMore = daily.size > 3,
                holidayNames = holidayNamesByDate[date].orEmpty(),
            )
        }

        val selectedHolidayEvents = holidayNamesByDate[selectedDate].orEmpty().map { name ->
            WidgetDayEvent(
                id = "holiday-${selectedDate}-$name",
                title = name,
                timeLabel = context.getString(R.string.widget_public_holiday),
                colorInt = context.getColor(R.color.widget_holiday),
                busy = false,
                people = "",
                pending = false,
                isHoliday = true,
            )
        }
        val selectedEvents = selectedHolidayEvents + occurrences
            .asSequence()
            .filter { it.overlaps(selectedDate, zone) }
            .sortedWith(compareBy<WidgetOccurrence> { !it.allDay }.thenBy { it.start })
            .map {
                WidgetDayEvent(
                    id = it.id,
                    title = it.title,
                    timeLabel = if (it.isTask) context.getString(R.string.widget_task_label) else it.toTimeLabel(context, selectedDate, zone),
                    colorInt = parseCalendarColorInt(it.calendarColorHex ?: it.colorHex),
                    labelColorInt = it.labelColorHex?.let(::parseCalendarColorInt),
                    busy = it.busy,
                    people = it.people,
                    pending = it.pending,
                    isTask = it.isTask,
                    calendarName = it.calendarName,
                    occurrenceStart = it.start,
                )
            }
            .toList()

        MonthWidgetModel(
            currentMonth = currentMonth,
            selectedDate = selectedDate,
            occurrences = occurrences,
            dayCells = dayCells,
            selectedEvents = selectedEvents,
            snapshot = displayedSnapshot,
            zone = zone,
            monthDensity = preferences.monthDensity,
            showTasks = showTasks,
            lastSyncedAt = snapshot?.syncedAt,
            isOffline = MonthWidgetStore.isOffline(context, appWidgetId),
        )
    }

    private suspend fun readRoomSnapshot(
        context: Context,
        widgetId: Int,
        month: LocalDate,
        gridStart: LocalDate,
        zone: ZoneId,
        selection: MonthWidgetSnapshot,
    ): MonthWidgetSnapshot? {
        val owner = MonthWidgetStore.owner(context) ?: return null
        val selectionVersion = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        val selectedPeople = selection.selectedPeople.toSet()
        val selectedCalendars = selection.selectedCalendars.orEmpty().toSet()
        if (selectedPeople.isEmpty() && selectedCalendars.isEmpty()) return null

        val dependencies = context.widgetDeps()
        val calendars = dependencies.calendarDao().getAllCalendarsOnce().filterNot { it.isDeleted }
        val validCalendarIds = calendars.filter { it.id in selectedCalendars }.map { it.id }.toSet()
        val from = gridStart.atStartOfDay(zone).toInstant()
        val to = gridStart.plusDays(42).atStartOfDay(zone).toInstant()
        val events = dependencies.eventDao().getEventsBetween(from, to, 2_000)
        val cachedAttendees = SessionStore.userId(context)?.let { userId ->
            dependencies.collaborationDao().eventAttendeesForEvents(
                userId,
                events.map { it.id },
            ).groupBy { it.eventId }
        }.orEmpty()
        val eventEntries = projectMonthWidgetRoomEvents(
            events,
            selectedPeople,
            validCalendarIds,
            selection.people,
            calendars.associate { it.id to it.color },
            from,
            to,
            calendars.filter { it.id in selectedCalendars }.associate { it.id to it.name },
            cachedAttendees,
        )
        val taskEntries = projectMonthWidgetRoomTasks(
            dependencies.taskDao().getActiveTasks(),
            selectedPeople,
            validCalendarIds,
            gridStart,
            zone,
        )
        val entries = (eventEntries + taskEntries).distinctBy { it.id to it.start }
        if (entries.isEmpty() || owner != MonthWidgetStore.owner(context) ||
            selectionVersion != MonthWidgetPrefs.getSelectionVersion(context, widgetId)) return null

        return selection.copy(
            owner = owner,
            month = month.toString(),
            zone = zone.id,
            entries = entries,
            calendarNames = calendars.filter { it.id in selectedCalendars }.map { it.name },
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
    val lastSyncedAt: Long? = snapshot?.syncedAt,
    val isOffline: Boolean = false,
)

internal data class WidgetDayCell(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val isSelected: Boolean,
    val dotColors: List<Int>,
    val pendingDots: List<Boolean>,
    val hasMore: Boolean,
    val labelDotColors: List<Int?> = emptyList(),
    val calendarNames: List<String> = emptyList(),
    val holidayNames: List<String> = emptyList(),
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
    val calendarColorHex: String? = null,
    val labelColorHex: String? = null,
    val calendarName: String? = null,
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
    val labelColorInt: Int? = null,
    val calendarName: String? = null,
    val isHoliday: Boolean = false,
    val occurrenceStart: Instant? = null,
)

internal fun WidgetDayEvent.deepLink(date: LocalDate): Uri = when {
    isHoliday -> holidayDayDeepLink(date)
    busy -> "timeleaf://calendar?date=$date".toUri()
    isTask -> Uri.Builder().scheme("timeleaf").authority("task").appendPath(id).build()
    else -> Uri.Builder().scheme("timeleaf").authority("event").appendPath(id)
        .appendQueryParameter("details", "true")
        .appendQueryParameter("widgetDate", date.toString())
        .apply {
            occurrenceStart?.let { appendQueryParameter("occurrenceStart", it.toString()) }
        }
        .build()
}

internal fun holidayDayDeepLink(date: LocalDate): Uri =
    "timeleaf://calendar?date=$date&openDay=true&monthView=true".toUri()

internal fun daySelectionIntent(context: Context, appWidgetId: Int, epochDay: Long): Intent =
    Intent(context, MonthCalendarWidget::class.java).apply {
        action = MonthCalendarWidget.ACTION_SELECT_DATE
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        putExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, epochDay)
        data = "timeleaf://widget/month/$appWidgetId/select/$epochDay".toUri()
    }

private const val WIDGET_ACTION_TAG = "MonthCalendarWidgetAction"

internal fun parseCalendarColorInt(hex: String?): Int {
    return parsePickerHex(hex.orEmpty())?.toArgb() ?: 0xFF3B8752.toInt()
}

data class ColorScheme(
    val primary: ColorProvider,
    val onPrimary: ColorProvider,
    val surface: ColorProvider,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    val selectedDay: ColorProvider = fixedWidgetColorProvider(Color(0xFFE8F5E9)),
    val selectedDetailsSurface: ColorProvider = fixedWidgetColorProvider(Color(0xFFF6F7F9)),
)

internal fun fixedWidgetColorProvider(color: Color): ColorProvider = ColorProvider(day = color, night = color)

internal fun parseCalendarColor(hex: String?): Color {
    return parsePickerHex(hex.orEmpty()) ?: Color(0xFF3B8752)
}
