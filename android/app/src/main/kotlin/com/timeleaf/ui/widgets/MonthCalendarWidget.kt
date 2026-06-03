package com.timeleaf.ui.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.*

/**
 * Month Calendar Widget — Timetree-style compact month grid showing events as colored dots.
 * User can tap a day to open the app at that date, or tap the header to open the calendar.
 */
class MonthCalendarWidget : GlanceAppWidget() {
    
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        // Cover the whole 6-week grid plus a buffer day on each side
        val firstDayOfMonth = today.withDayOfMonth(1)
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
                val rawEnd = event.endAt.atZone(zone).toLocalDate()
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

        provideContent {
            MonthCalendarContent(context, today, dayColors)
        }
    }

    @Composable
    @Suppress("NonObservableLocale")
    fun MonthCalendarContent(
        context: Context,
        currentDate: LocalDate,
        dayColors: Map<LocalDate, List<String>>,
    ) {
        val colorScheme = ColorScheme(
            primary = ColorProvider(androidx.compose.ui.graphics.Color(0xFF3B8752)),
            onPrimary = ColorProvider(androidx.compose.ui.graphics.Color.White),
            surface = ColorProvider(androidx.compose.ui.graphics.Color.White),
            onSurface = ColorProvider(androidx.compose.ui.graphics.Color(0xFF1A1C1E)),
            onSurfaceVariant = ColorProvider(androidx.compose.ui.graphics.Color(0xFF6B7280))
        )
        
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(colorScheme.surface)
                .padding(8.dp)
        ) {
            // Header with month/year and navigation
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val monthYear = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                Text(
                    monthYear,
                    style = TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    ),
                    modifier = GlanceModifier
                        .clickable(
                            onClick = androidx.glance.appwidget.action.actionStartActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("timeleaf://calendar")
                                ).apply {
                                    setPackage(context.packageName)
                                }
                            )
                        )
                )
            }
            
            // Weekday headers (locale-aware, starting Monday).
            val weekdayLabels = (0..6).map { offset ->
                DayOfWeek.MONDAY.plus(offset.toLong())
                    .getDisplayName(JavaTextStyle.SHORT, Locale.getDefault())
                    .take(2)
            }
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                weekdayLabels.forEach { day ->
                    Box(
                        modifier = GlanceModifier.defaultWeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            day,
                            style = TextStyle(
                                fontSize = 10.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
            
            Spacer(modifier = GlanceModifier.height(4.dp))
            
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
                            .padding(vertical = 2.dp)
                    ) {
                        week.forEach { date ->
                            val isCurrentMonth = date.month == currentDate.month
                            val isToday = date == LocalDate.now()
                            
                            Box(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .fillMaxHeight()
                                    .padding(1.dp)
                                    .cornerRadius(4.dp)
                                    .then(
                                        if (isToday) GlanceModifier.background(
                                            ColorProvider(androidx.compose.ui.graphics.Color(0xFFE8F5E9))
                                        ) else GlanceModifier
                                    )
                                    .then(
                                        if (isCurrentMonth) GlanceModifier.clickable(
                                            androidx.glance.appwidget.action.actionStartActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("timeleaf://calendar?date=${date}")
                                                ).apply {
                                                    setPackage(context.packageName)
                                                }
                                            )
                                        ) else GlanceModifier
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
                                            fontSize = 11.sp,
                                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isToday -> colorScheme.primary
                                                !isCurrentMonth -> ColorProvider(
                                                    androidx.compose.ui.graphics.Color(0xFF9CA3AF)
                                                )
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
                                        if (isCurrentMonth) {
                                            val colors = dayColors[date].orEmpty()
                                            colors.forEachIndexed { index, hex ->
                                                if (index > 0) {
                                                    Spacer(modifier = GlanceModifier.width(2.dp))
                                                }
                                                Box(
                                                    modifier = GlanceModifier
                                                        .size(4.dp)
                                                        .cornerRadius(2.dp)
                                                        .background(ColorProvider(parseCalendarColor(hex)))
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
            
            Spacer(modifier = GlanceModifier.defaultWeight())
            
            // Footer with last sync time
            Text(
                "Tap a day to open",
                style = TextStyle(
                    fontSize = 9.sp,
                    color = colorScheme.onSurfaceVariant
                ),
                modifier = GlanceModifier.padding(top = 4.dp)
            )
        }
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
    val onSurfaceVariant: ColorProvider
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
