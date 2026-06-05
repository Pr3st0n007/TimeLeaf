package com.timeleaf.ui.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.*
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.*
import androidx.glance.appwidget.lazy.*
import androidx.glance.appwidget.state.*
import androidx.glance.layout.*
import androidx.glance.state.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Month Calendar Widget — Timetree-style compact month grid showing events as colored dots.
 * User can tap a day to open the app at that date, or tap the header to open the calendar.
 */
class MonthCalendarWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val today = LocalDate.now()
        val monthOffset = state[MonthWidgetState.MONTH_OFFSET] ?: 0
        val currentDate = today.withDayOfMonth(1).plusMonths(monthOffset.toLong())
        val selectedDate = resolveSelectedDate(state, currentDate, today)
        val zone = ZoneId.systemDefault()

        // Cover the whole 6-week grid plus a buffer day on each side
        val firstDayOfMonth = currentDate.withDayOfMonth(1)
        val gridStart = firstDayOfMonth
            .minusDays((firstDayOfMonth.dayOfWeek.value - 1).toLong())
            .minusDays(1)
        val gridEnd = gridStart.plusDays(43)

        val deps = context.widgetDeps()
        val events = runCatching {
            deps.eventDao().getEventsBetween(
                from = gridStart.atStartOfDay(zone).toInstant(),
                to = gridEnd.atStartOfDay(zone).toInstant(),
                limit = 500,
            )
        }.getOrDefault(emptyList())
        val calendars = runCatching { deps.calendarDao().getAllCalendarsOnce() }
            .getOrDefault(emptyList())
            .associateBy({ it.id }, { it.color })

        // For each day in the visible window, collect up to 3 distinct calendar colors.
        // Multi-day events are clamped to the 6-week visible grid to avoid
        // unbounded iteration on very long events (e.g. year-long holidays).
        val dayColors: Map<LocalDate, List<String>> = buildMap {
            events.forEach { event ->
                val rawStart = event.startAt.atZone(zone).toLocalDate()
                val rawEnd = event.eventInclusiveEndDate(zone)
                val start = if (rawStart.isBefore(gridStart)) gridStart else rawStart
                val end = if (rawEnd.isAfter(gridEnd)) gridEnd else rawEnd
                if (end.isBefore(start)) return@forEach
                val color = calendars[event.calendarId] ?: "#3B8752"
                var day = start
                while (!day.isAfter(end)) {
                    val list = (this[day] ?: emptyList()).toMutableList()
                    if (color !in list && list.size < 3) list += color
                    this[day] = list
                    day = day.plusDays(1)
                }
            }
        }

        val selectedEvents = events
            .asSequence()
            .filter { event ->
                val start = event.startAt.atZone(zone).toLocalDate()
                val end = event.eventInclusiveEndDate(zone)
                !selectedDate.isBefore(start) && !selectedDate.isAfter(end)
            }
            .sortedBy { it.startAt }
            .take(6)
            .map { event ->
                WidgetDayEvent(
                    id = event.id,
                    title = event.title,
                    timeLabel = event.toTimeLabel(selectedDate, zone),
                    colorHex = event.labelColor ?: calendars[event.calendarId] ?: "#3B8752",
                )
            }
            .toList()

        provideContent {
            MonthCalendarContent(
                context = context,
                currentDate = currentDate,
                selectedDate = selectedDate,
                dayColors = dayColors,
                selectedEvents = selectedEvents,
            )
        }
    }

    private fun resolveSelectedDate(
        state: Preferences,
        currentDate: LocalDate,
        today: LocalDate,
    ): LocalDate {
        val saved = state[MonthWidgetState.SELECTED_EPOCH_DAY]?.let(LocalDate::ofEpochDay)
        return when {
            saved != null && saved.month == currentDate.month && saved.year == currentDate.year -> saved
            today.month == currentDate.month && today.year == currentDate.year -> today
            else -> currentDate
        }
    }

    @Composable
    @Suppress("NonObservableLocale")
    private fun MonthCalendarContent(
        context: Context,
        currentDate: LocalDate,
        selectedDate: LocalDate,
        dayColors: Map<LocalDate, List<String>>,
        selectedEvents: List<WidgetDayEvent>,
    ) {
        val colorScheme = ColorScheme(
            primary = ColorProvider(Color(0xFF3B8752)),
            onPrimary = ColorProvider(Color.White),
            surface = ColorProvider(Color.White),
            onSurface = ColorProvider(Color(0xFF1A1C1E)),
            onSurfaceVariant = ColorProvider(Color(0xFF6B7280)),
            selectedDay = ColorProvider(Color(0xFFE8F5E9)),
            selectedDetailsSurface = ColorProvider(Color(0xFFF6F7F9)),
        )
        
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(colorScheme.surface)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            // Header with month/year and navigation
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                        .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Horizontal.Start,
            ) {
                Text(
                    "Heute",
                    style = TextStyle(
                            fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                    ),
                    modifier = GlanceModifier.clickable(
                        actionRunCallback<GoTodayAction>()
                    ),
                )

                Spacer(modifier = GlanceModifier.defaultWeight())

                Text(
                    "‹",
                    style = TextStyle(
                            fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    ),
                        modifier = GlanceModifier.padding(end = 6.dp)
                            .clickable(actionRunCallback<PreviousMonthAction>()),
                )

                val monthYear = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                Text(
                    monthYear,
                    style = TextStyle(
                            fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    ),
                    modifier = GlanceModifier.clickable(
                        actionStartActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://calendar")).apply {
                                setPackage(context.packageName)
                            },
                        ),
                    ),
                )

                Text(
                    "›",
                    style = TextStyle(
                            fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    ),
                        modifier = GlanceModifier.padding(start = 6.dp)
                            .clickable(actionRunCallback<NextMonthAction>()),
                )

                Spacer(modifier = GlanceModifier.defaultWeight())

                Text(
                    "+",
                    style = TextStyle(
                            fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    ),
                    modifier = GlanceModifier.clickable(
                        actionStartActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://calendar")).apply {
                                setPackage(context.packageName)
                            },
                        ),
                    ),
                )
            }
            
            // Weekday headers (locale-aware, starting Monday).
            val weekdayLabels = (0..6).map { offset ->
                DayOfWeek.MONDAY.plus(offset.toLong())
                    .getDisplayName(JavaTextStyle.SHORT, Locale.getDefault())
                        .replace(".", "")
                        .take(2)
            }
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                weekdayLabels.forEachIndexed { index, day ->
                    Box(
                            modifier = GlanceModifier.defaultWeight().padding(horizontal = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            day,
                            style = TextStyle(
                                    fontSize = 9.sp,
                                color = if (index == 6) ColorProvider(Color(0xFFC84B43)) else colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
            
            Spacer(modifier = GlanceModifier.height(3.dp))
            
            // Month grid
            val firstDayOfMonth = currentDate.withDayOfMonth(1)
            val startDate = firstDayOfMonth.minusDays((firstDayOfMonth.dayOfWeek.value - 1).toLong())
            val weeks = (0..5).map { week ->
                (0..6).map { day ->
                    startDate.plusDays((week * 7 + day).toLong())
                }
            }
            
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                weeks.forEach { week ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                                .height(32.dp)
                                .padding(vertical = 0.dp)
                    ) {
                        week.forEach { date ->
                            val isCurrentMonth = date.month == currentDate.month
                            val isToday = date == LocalDate.now()
                            val isSelected = date == selectedDate
                            
                            Box(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .fillMaxHeight()
                                        .padding(0.dp)
                                    .cornerRadius(4.dp)
                                    .then(
                                        if (isSelected || isToday) {
                                            GlanceModifier.background(colorScheme.selectedDay)
                                        } else {
                                            GlanceModifier
                                        }
                                    ),
                                // All days are selectable, including visible spill-over days.
                                // Selecting a spill-over day automatically switches month.
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(
                                    modifier = GlanceModifier
                                        .fillMaxSize()
                                        .clickable(
                                            actionRunCallback<SelectDateAction>(
                                                actionParametersOf(
                                                    MonthWidgetState.PARAM_DATE to date.toString(),
                                                ),
                                            ),
                                        ),
                                contentAlignment = Alignment.TopCenter
                                ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = GlanceModifier.padding(2.dp)
                                ) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        style = TextStyle(
                                                fontSize = 10.sp,
                                            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isToday -> colorScheme.primary
                                                isSelected -> colorScheme.primary
                                                !isCurrentMonth -> colorScheme.onSurfaceVariant
                                                date.dayOfWeek == DayOfWeek.SUNDAY -> ColorProvider(Color(0xFFC84B43))
                                                else -> colorScheme.onSurface
                                            }
                                        )
                                    )
                                    
                                    // Real event dots, up to 3 per day (one per calendar color).
                                    Spacer(modifier = GlanceModifier.height(2.dp))
                                    Row(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = GlanceModifier.fillMaxWidth()
                                    ) {
                                        val colors = dayColors[date].orEmpty()
                                        colors.forEachIndexed { index, hex ->
                                            if (index > 0) {
                                                Spacer(modifier = GlanceModifier.width(2.dp))
                                            }
                                            Box(
                                                modifier = GlanceModifier
                                                    .size(4.dp)
                                                    .cornerRadius(2.dp)
                                                    .background(ColorProvider(parseCalendarColor(hex))),
                                            ) {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
            
            Spacer(modifier = GlanceModifier.height(6.dp))

            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .cornerRadius(10.dp)
                    .background(colorScheme.selectedDetailsSurface)
                        .padding(6.dp),
            ) {
                Text(
                    selectedDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                    style = TextStyle(
                            fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    ),
                )
                Spacer(modifier = GlanceModifier.height(6.dp))

                if (selectedEvents.isEmpty()) {
                    Text(
                        "Keine Termine",
                        style = TextStyle(
                                fontSize = 10.sp,
                            color = colorScheme.onSurfaceVariant,
                        ),
                    )
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                        items(selectedEvents) { event ->
                            MonthWidgetEventRow(context, event, colorScheme)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun MonthWidgetEventRow(
        context: Context,
        event: WidgetDayEvent,
        colorScheme: ColorScheme,
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clickable(
                    actionStartActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("timeleaf://event/${event.id}")).apply {
                            setPackage(context.packageName)
                        },
                    ),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .width(3.dp)
                    .height(22.dp)
                    .cornerRadius(2.dp)
                    .background(ColorProvider(parseCalendarColor(event.colorHex))),
            ) {}

            Spacer(modifier = GlanceModifier.width(6.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    event.timeLabel,
                    style = TextStyle(
                        fontSize = 9.sp,
                        color = colorScheme.onSurfaceVariant,
                    ),
                )
                Text(
                    event.title,
                    maxLines = 1,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                    ),
                )
            }
        }
    }
}

private data class WidgetDayEvent(
    val id: String,
    val title: String,
    val timeLabel: String,
    val colorHex: String,
)

private object MonthWidgetState {
    val MONTH_OFFSET = intPreferencesKey("month_offset")
    val SELECTED_EPOCH_DAY = longPreferencesKey("selected_epoch_day")
    val PARAM_DATE = ActionParameters.Key<String>("date")
}

class SelectDateAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val raw = parameters[MonthWidgetState.PARAM_DATE] ?: return
        val selected = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return
        val todayMonth = LocalDate.now().withDayOfMonth(1)
        val selectedMonth = selected.withDayOfMonth(1)
        val monthOffset = ChronoUnit.MONTHS.between(todayMonth, selectedMonth).toInt()

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[MonthWidgetState.MONTH_OFFSET] = monthOffset
                this[MonthWidgetState.SELECTED_EPOCH_DAY] = selected.toEpochDay()
            }
        }
        MonthCalendarWidget().update(context, glanceId)
    }
}

class PreviousMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val current = prefs[MonthWidgetState.MONTH_OFFSET] ?: 0
                val next = current - 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                this[MonthWidgetState.MONTH_OFFSET] = next
                this[MonthWidgetState.SELECTED_EPOCH_DAY] = monthStart.toEpochDay()
            }
        }
        MonthCalendarWidget().update(context, glanceId)
    }
}

class NextMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val current = prefs[MonthWidgetState.MONTH_OFFSET] ?: 0
                val next = current + 1
                val monthStart = LocalDate.now().withDayOfMonth(1).plusMonths(next.toLong())
                this[MonthWidgetState.MONTH_OFFSET] = next
                this[MonthWidgetState.SELECTED_EPOCH_DAY] = monthStart.toEpochDay()
            }
        }
        MonthCalendarWidget().update(context, glanceId)
    }
}

class GoTodayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val today = LocalDate.now()
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[MonthWidgetState.MONTH_OFFSET] = 0
                this[MonthWidgetState.SELECTED_EPOCH_DAY] = today.toEpochDay()
            }
        }
        MonthCalendarWidget().update(context, glanceId)
    }
}

private fun com.timeleaf.data.db.entity.EventEntity.eventInclusiveEndDate(zone: ZoneId): LocalDate {
    val start = startAt.atZone(zone)
    val end = endAt.atZone(zone)
    if (end.toLocalDate().isAfter(start.toLocalDate()) && end.toLocalTime() == LocalTime.MIDNIGHT) {
        return end.toLocalDate().minusDays(1)
    }
    return end.toLocalDate()
}

private fun com.timeleaf.data.db.entity.EventEntity.toTimeLabel(
    day: LocalDate,
    zone: ZoneId,
): String {
    if (allDay) return "Ganztägig"
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM")
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val start = startAt.atZone(zone)
    val end = endAt.atZone(zone)
    val startsToday = start.toLocalDate() == day
    val endsToday = end.toLocalDate() == day

    return when {
        startsToday && endsToday -> "${start.format(timeFormatter)} - ${end.format(timeFormatter)}"
        startsToday -> "ab ${start.format(timeFormatter)}"
        endsToday -> "bis ${end.format(timeFormatter)}"
        else -> "Mehrtagig (${start.format(dateFormatter)} - ${end.format(dateFormatter)})"
    }
}

/**
 * Receiver for the MonthCalendarWidget. The widget instance accesses the Room DAOs
 * through [WidgetEntryPoint] on demand, so no injected fields are needed here.
 */
class MonthCalendarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonthCalendarWidget()
}

// Helper data classes
data class ColorScheme(
    val primary: ColorProvider,
    val onPrimary: ColorProvider,
    val surface: ColorProvider,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    val selectedDay: ColorProvider,
    val selectedDetailsSurface: ColorProvider,
)

/** Safely parses a CSS-style hex color, falling back to the brand green. */
internal fun parseCalendarColor(hex: String?): androidx.compose.ui.graphics.Color {
    if (hex.isNullOrBlank()) return androidx.compose.ui.graphics.Color(0xFF3B8752)
    return try {
        androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(hex))
    } catch (_: IllegalArgumentException) {
        androidx.compose.ui.graphics.Color(0xFF3B8752)
    }
}
