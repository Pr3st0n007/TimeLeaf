package com.timeleaf.ui.widgets

import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import androidx.core.net.toUri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.*
import java.time.format.DateTimeFormatter
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.preferences.GermanPublicHolidayPreferences
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.domain.model.GermanPublicHolidays
import kotlinx.coroutines.flow.first

/**
 * Agenda Widget — Timetree-style vertical list of upcoming events with date, time, title, and calendar color.
 * User can tap an event to open it in the app.
 */
class AgendaWidget : GlanceAppWidget() {
    
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val generation = ConflictSessionBoundary.capture()
        val hasSession = SessionStore.hasSession(context)
        val zone = UserPreferencesRepository(context).prefsFlow.first().displayZone()
        val now = Instant.now()
        val horizon = now.plus(Duration.ofDays(14))
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val accountKey = GermanPublicHolidayPreferences.activeAccountKey(context)
        val accountHolidayPreferences =
            GermanPublicHolidayPreferences.accountPreferences(context, accountKey)
        val widgetHolidayPreferences = GermanPublicHolidayPreferences.widgetPreferences(
            context,
            widgetId,
            accountKey,
            accountHolidayPreferences.selectedStates,
        )

        val deps = context.widgetDeps()
        val calendars = if (hasSession) runCatching { deps.calendarDao().getAllCalendarsOnce() }
            .getOrDefault(emptyList())
            .associateBy { it.id }
        else emptyMap()
        val events = if (hasSession) runCatching {
            deps.eventDao().getEventsBetween(from = now, to = horizon, limit = 50)
        }.getOrDefault(emptyList())
        else emptyList()

        val upcoming = events
            .filter { it.endAt.isAfter(now) }
            .take(20)
            .map { event ->
                val calendar = calendars[event.calendarId]
                val fullVisibility = event.visibility == "full"
                AgendaEvent(
                    id = event.id,
                    title = event.title,
                    startAt = event.startAt.atZone(if (event.allDay) ZoneOffset.UTC else zone),
                    endAt = event.endAt.atZone(if (event.allDay) ZoneOffset.UTC else zone),
                    location = event.location,
                    calendarColor = calendar?.color ?: "#3B8752",
                    allDay = event.allDay,
                    labelColor = event.labelColor.takeIf { fullVisibility },
                    calendarName = calendar?.name?.takeIf { fullVisibility },
                )
            }
        val firstHolidayDate = now.atZone(zone).toLocalDate()
        val lastHolidayDate = horizon.atZone(zone).toLocalDate()
        val upcomingHolidays = if (accountHolidayPreferences.profileEnabled && widgetHolidayPreferences.visible) {
            (firstHolidayDate.year..lastHolidayDate.year)
                .flatMap { GermanPublicHolidays.forYear(it, widgetHolidayPreferences.selectedStates) }
                .filter { it.date in firstHolidayDate..lastHolidayDate }
                .map { holiday ->
                    val start = holiday.date.atStartOfDay(zone)
                    AgendaEvent(
                        id = "holiday-${holiday.date}-${holiday.name}",
                        title = holiday.name,
                        startAt = start,
                        endAt = start.plusDays(1),
                        location = null,
                        calendarColor = "#A15C00",
                        allDay = true,
                        isHoliday = true,
                    )
                }
        } else emptyList()
        val visibleEvents = agendaEventsForSession(
            hasSession && SessionStore.hasSession(context) && ConflictSessionBoundary.isCurrent(generation),
            (upcoming + upcomingHolidays).sortedWith(
                compareBy<AgendaEvent> { it.startAt }.thenByDescending { it.isHoliday },
            ),
        )
        val signedOut = !SessionStore.hasSession(context)

        provideContent {
            AgendaContent(context, visibleEvents, signedOut, widgetId)
        }
    }
    
    @Composable
    fun AgendaContent(
        context: Context,
        events: List<AgendaEvent>,
        signedOut: Boolean = false,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ) {
        val colorScheme = ColorScheme(
            primary = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color(0xFF3B8752)),
            onPrimary = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color.White),
            surface = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color.White),
            onSurface = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color(0xFF1A1C1E)),
            onSurfaceVariant = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color(0xFF6B7280)),
            selectedDay = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color(0xFFE8F5E9)),
            selectedDetailsSurface = fixedWidgetColorProvider(androidx.compose.ui.graphics.Color(0xFFF6F7F9))
        )
        
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(colorScheme.surface)
                .padding(12.dp)
        ) {
            // Header
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "🌿 Upcoming Events",
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    ),
                    modifier = GlanceModifier
                        .clickable(
                            androidx.glance.appwidget.action.actionStartActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    "timeleaf://calendar".toUri()
                                ).apply {
                                    setPackage(context.packageName)
                                }
                            )
                        )
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    context.getString(com.timeleaf.R.string.widget_configure),
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurfaceVariant,
                    ),
                    modifier = GlanceModifier.padding(8.dp).clickable(
                        actionStartActivity(
                            Intent(context, MonthWidgetConfigureActivity::class.java).apply {
                                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                                data = "timeleaf://widget/agenda/$widgetId/configure".toUri()
                            },
                        ),
                    ).semantics {
                        contentDescription = context.getString(com.timeleaf.R.string.widget_configure)
                    },
                )
            }
            
            if (events.isEmpty()) {
                // Empty state
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (signedOut) context.getString(com.timeleaf.R.string.widget_sign_in) else "No upcoming events",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                    )
                    Spacer(modifier = GlanceModifier.height(8.dp))
                    Text(
                        "Tap to open TimeLeaf",
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = colorScheme.onSurfaceVariant
                        ),
                        modifier = GlanceModifier.clickable(
                            androidx.glance.appwidget.action.actionStartActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    "timeleaf://calendar".toUri()
                                ).apply {
                                    setPackage(context.packageName)
                                }
                            )
                        )
                    )
                }
            } else {
                // Event list
                LazyColumn(
                    modifier = GlanceModifier.fillMaxSize()
                ) {
                    items(events) { event ->
                        AgendaEventRow(context, event, colorScheme)
                    }
                }
            }
        }
    }
    
    @Composable
    fun AgendaEventRow(
        context: Context,
        event: AgendaEvent,
        colorScheme: ColorScheme
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clickable(
                    actionStartActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            if (event.isHoliday) "timeleaf://calendar?date=${event.startAt.toLocalDate()}".toUri()
                            else "timeleaf://event/${event.id}".toUri(),
                        ).apply {
                            setPackage(context.packageName)
                        },
                    ),
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Colored stripe
            Box(
                modifier = GlanceModifier
                    .width(4.dp)
                    .height(40.dp)
                    .cornerRadius(2.dp)
                    .background(agendaEventColorProvider(event.calendarColor))
            ) {}
            
            Spacer(modifier = GlanceModifier.width(8.dp))
            
            // Event details
            Column(modifier = GlanceModifier.defaultWeight()) {
                // Date (show only if different from previous event)
                Text(
                    event.startAt.format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                    style = TextStyle(
                        fontSize = 10.sp,
                        color = colorScheme.onSurfaceVariant
                    )
                )
                Spacer(modifier = GlanceModifier.height(2.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth().semantics {
                        contentDescription = listOfNotNull(
                            event.title,
                            event.calendarName?.takeIf(String::isNotBlank),
                        ).joinToString(", ")
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        event.title,
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurface
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    event.labelColor?.let {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Box(
                            modifier = GlanceModifier.size(6.dp).cornerRadius(3.dp)
                                .background(agendaEventColorProvider(it)),
                        ) {}
                    }
                }
                Spacer(modifier = GlanceModifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (event.isHoliday) context.getString(com.timeleaf.R.string.widget_public_holiday)
                        else if (event.allDay) "All-day"
                        else event.startAt.format(DateTimeFormatter.ofPattern("HH:mm")),
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                    )
                    event.location?.let { location ->
                        Text(
                            " • $location",
                            style = TextStyle(
                                fontSize = 11.sp,
                                color = colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Receiver for the AgendaWidget. The widget uses [WidgetEntryPoint] to access DAOs,
 * so the receiver does not require Hilt injection.
 */
class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { GermanPublicHolidayPreferences.clearWidget(context, it) }
    }
}

// Data model for agenda events
data class AgendaEvent(
    val id: String,
    val title: String,
    val startAt: ZonedDateTime,
    val endAt: ZonedDateTime,
    val location: String?,
    val calendarColor: String,
    val allDay: Boolean = false,
    val labelColor: String? = null,
    val calendarName: String? = null,
    val isHoliday: Boolean = false,
)

internal fun agendaEventsForSession(hasSession: Boolean, events: List<AgendaEvent>): List<AgendaEvent> =
    if (hasSession) events else emptyList()

// Helper to parse hex color strings — delegates to the shared widget helper.
private fun parseColor(hex: String): androidx.compose.ui.graphics.Color = parseCalendarColor(hex)

internal fun agendaEventColorProvider(hex: String): ColorProvider = fixedWidgetColorProvider(parseColor(hex))
