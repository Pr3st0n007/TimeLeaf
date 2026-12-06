package com.timeleaf.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val HOUR_HEIGHT_DP = 56.dp
private val TIME_GUTTER_WIDTH_DP = 44.dp
private val ALL_DAY_ROW_HEIGHT_DP = 22.dp
private const val ALL_DAY_MAX_ROWS = 3
private const val MINUTES_PER_DAY = 24 * 60

private sealed interface WeekPreviewItem {
    data class Event(val event: com.timeleaf.domain.model.Event) : WeekPreviewItem
    data class Task(val task: com.timeleaf.domain.model.Task) : WeekPreviewItem
    data class Holiday(val holiday: GermanPublicHoliday) : WeekPreviewItem
}

private data class WeekItemPreview(
    val item: WeekPreviewItem,
    val anchorBounds: Rect,
    val fromOverflow: Boolean,
)

internal sealed interface AllDayDayItem {
    data class Holiday(val holiday: GermanPublicHoliday) : AllDayDayItem
    data class Task(val task: com.timeleaf.domain.model.Task) : AllDayDayItem
    data class Overflow(val count: Int) : AllDayDayItem
}

internal data class PositionedAllDayDayItem(
    val row: Int,
    val item: AllDayDayItem,
)

private fun Modifier.previewLongClickable(
    label: String,
    onLongClick: () -> Unit,
): Modifier = this
    .pointerInput(label, onLongClick) {
        detectTapGestures(onLongPress = { onLongClick() })
    }
    .semantics {
        onLongClick(label = label) {
            onLongClick()
            true
        }
    }

// Anchor Monday: 1969-12-29 is a Monday close to the epoch. Weeks before this
// give negative indices, which is exactly what we want for a bidirectional pager.
private val WEEK_EPOCH = LocalDate.of(1969, 12, 29)

/**
 * Position of one timed event inside a single day after column-splitting
 * overlapping ranges. [column] is 0-based; [columnCount] is the width of the
 * cluster the event belongs to.
 */
internal data class TimedEventLayout(
    val event: Event,
    val startMinutes: Int,
    val endMinutes: Int,
    val column: Int,
    val columnCount: Int,
)

/**
 * Compute the column layout for all timed events that intersect [day] in the
 * given [zone]. All-day events are excluded — they belong in the all-day strip.
 *
 * The algorithm sorts events by start time then end time, and assigns each
 * event the lowest-numbered free column. A cluster of mutually overlapping
 * events shares the same [TimedEventLayout.columnCount].
 */
internal fun layoutDayEvents(
    events: List<Event>,
    day: LocalDate,
    zone: ZoneId,
    locale: Locale = Locale.getDefault(),
): List<TimedEventLayout> {
    val dayStart = day.atStartOfDay(zone).toInstant()
    val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
    val tieComparator = calendarEventTieComparator(locale)

    data class Interval(val event: Event, val start: Int, val end: Int)

    val intervals = events
        .asSequence()
        .filter { !it.allDay && !eventSpansDays(it.startAt, it.endAt, zone) }
        .filter { it.endAt.isAfter(dayStart) && it.startAt.isBefore(dayEnd) }
        .map { ev ->
            val rawStart = if (ev.startAt.isBefore(dayStart)) 0
                else Duration.between(dayStart, ev.startAt).toMinutes().toInt()
            val rawEnd = if (ev.endAt.isAfter(dayEnd)) MINUTES_PER_DAY
                else Duration.between(dayStart, ev.endAt).toMinutes().toInt()
            val start = rawStart.coerceIn(0, MINUTES_PER_DAY)
            // Ensure at least 1 minute so zero-length events still render.
            val end = max(start + 1, rawEnd.coerceIn(0, MINUTES_PER_DAY))
            Interval(ev, start, end)
        }
        .sortedWith(
            compareBy<Interval> { it.start }
                .thenBy { it.end }
                .thenComparator { first, second ->
                    tieComparator.compare(first.event, second.event)
                },
        )
        .toList()

    val result = mutableListOf<TimedEventLayout>()
    // Indices into result of events belonging to the current cluster.
    var clusterIndices = mutableListOf<Int>()
    var clusterEnd = -1
    // For each column, the end-minute of the last event placed there.
    val columnEnds = mutableListOf<Int>()

    fun flushCluster() {
        val width = columnEnds.size
        clusterIndices.forEach { idx ->
            val current = result[idx]
            result[idx] = current.copy(columnCount = width)
        }
        clusterIndices = mutableListOf()
        columnEnds.clear()
        clusterEnd = -1
    }

    for ((event, start, end) in intervals) {
        if (clusterIndices.isNotEmpty() && start >= clusterEnd) {
            flushCluster()
        }
        // Find lowest free column.
        var col = columnEnds.indexOfFirst { it <= start }
        if (col == -1) {
            col = columnEnds.size
            columnEnds.add(end)
        } else {
            columnEnds[col] = end
        }
        result.add(
            TimedEventLayout(
                event = event,
                startMinutes = start,
                endMinutes = end,
                column = col,
                columnCount = 0, // filled by flushCluster
            )
        )
        clusterIndices.add(result.lastIndex)
        clusterEnd = max(clusterEnd, end)
    }
    if (clusterIndices.isNotEmpty()) flushCluster()
    return result
}

/** True iff [event] is all-day and intersects [day] in the given [zone]. */
internal fun isAllDayOnDay(event: Event, day: LocalDate, zone: ZoneId): Boolean {
    return event.allDay && event.occursOn(day, zone)
}

/** Weeks since [WEEK_EPOCH] for a date, treating Monday as the start of week. */
internal fun weekIndexSinceEpoch(
    date: LocalDate,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
): Long {
    val anchor = WEEK_EPOCH.with(java.time.temporal.TemporalAdjusters.previousOrSame(weekStart))
    val monday = date.with(java.time.temporal.TemporalAdjusters.previousOrSame(weekStart))
    return java.time.temporal.ChronoUnit.WEEKS.between(anchor, monday)
}

internal fun weekStartDayOfWeek(preference: Int): DayOfWeek = when (preference) {
    0 -> DayOfWeek.SUNDAY
    6 -> DayOfWeek.SATURDAY
    else -> DayOfWeek.MONDAY
}

private fun dateFromWeekIndex(
    index: Long,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
): LocalDate {
    val anchor = WEEK_EPOCH.with(java.time.temporal.TemporalAdjusters.previousOrSame(weekStart))
    return anchor.plusWeeks(index)
}

/**
 * TimeTree-inspired week view: a horizontally-swipeable pager of weeks. Each
 * week shows an all-day strip on top and a vertical hourly grid below with
 * timed events positioned by start/end minute and split into columns when they
 * overlap.
 */
@Composable
fun WeekView(
    currentDate: LocalDate,
    eventsLoader: (LocalDate) -> List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onWeekChanged: (LocalDate) -> Unit,
    onEventClick: (Event) -> Unit,
    onTaskClick: (Task) -> Unit,
    onCreateAt: (LocalDate, LocalTime) -> Unit,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
    holidays: List<GermanPublicHoliday> = emptyList(),
) {
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()
    val haptics = LocalHapticFeedback.current
    var preview by remember { mutableStateOf<WeekItemPreview?>(null) }
    var hostBounds by remember { mutableStateOf(Rect.Zero) }
    val previewAction = stringResource(R.string.event_preview_action)
    // Anchored bidirectional pager from zero through Int.MAX_VALUE, with the center page
    // representing the week containing [currentDate].
    val basePage = remember { Int.MAX_VALUE / 2 }
    val anchorIndex = remember(weekStart) { weekIndexSinceEpoch(currentDate, weekStart) }
    val pagerState = rememberPagerState(
        initialPage = basePage,
        pageCount = { Int.MAX_VALUE },
    )
    val dismissPreview = { preview = null }
    val showPreview: (WeekPreviewItem, Rect, Boolean) -> Unit = { item, bounds, fromOverflow ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        preview = WeekItemPreview(item, bounds, fromOverflow)
    }

    // When the parent changes [currentDate] (e.g. via header navigation), jump
    // the pager to the corresponding week if it doesn't already match.
    LaunchedEffect(currentDate, weekStart, anchorIndex) {
        val targetOffset = (weekIndexSinceEpoch(currentDate, weekStart) - anchorIndex).toInt()
        val targetPage = basePage + targetOffset
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    // Notify the parent when the user swipes to a new week so the header label
    // and the events query window can follow along.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val weekOffset = page - basePage
                val pageWeekStart = dateFromWeekIndex(anchorIndex + weekOffset, weekStart)
                onWeekChanged(pageWeekStart)
            }
    }

    LaunchedEffect(pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress) dismissPreview()
    }
    LaunchedEffect(currentDate) { dismissPreview() }
    val windowSize = LocalWindowInfo.current.containerSize
    LaunchedEffect(windowSize) {
        dismissPreview()
    }
    BackHandler(enabled = preview?.fromOverflow == false, onBack = dismissPreview)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val position = coordinates.positionInWindow()
                hostBounds = Rect(
                    position.x,
                    position.y,
                    position.x + coordinates.size.width,
                    position.y + coordinates.size.height,
                )
            },
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val weekOffset = page - basePage
            val pageWeekStart = remember(anchorIndex, weekOffset, weekStart) {
                dateFromWeekIndex(anchorIndex + weekOffset, weekStart)
            }
            WeekPage(
                weekStart = pageWeekStart,
                zone = zone,
                events = eventsLoader(pageWeekStart),
                tasks = tasks,
                calendarsById = calendarsById,
                fallbackColor = fallbackColor,
                onEventClick = onEventClick,
                onTaskClick = onTaskClick,
                onCreateAt = onCreateAt,
                holidays = holidays,
                preview = preview,
                onItemPreview = showPreview,
                previewAction = previewAction,
                onPreviewDismiss = dismissPreview,
            )
        }

        preview?.takeUnless { it.fromOverflow }?.let { active ->
            WeekItemPreviewOverlay(
                preview = active,
                hostBounds = hostBounds,
                zone = zone,
                calendarsById = calendarsById,
                fallbackColor = fallbackColor,
                onOpen = {
                    preview = null
                    when (val item = active.item) {
                        is WeekPreviewItem.Event -> onEventClick(item.event)
                        is WeekPreviewItem.Task -> onTaskClick(item.task)
                        is WeekPreviewItem.Holiday -> Unit
                    }
                },
                onDismiss = dismissPreview,
            )
        }
    }
}

@Composable
private fun TaskPreviewCard(
    task: Task,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onOpen: () -> Unit,
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val calendar = calendarsById[task.calendarId]?.takeUnless { it.isDeleted }
    val accentColor = parseHexColor(calendar?.color, fallbackColor)
    val date = task.dueDate?.format(
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale),
    ) ?: stringResource(R.string.tasks_due_filter_no_due_date)
    Surface(
        modifier = Modifier
            .testTag("task-preview")
            .heightIn(max = 440.dp)
            .combinedClickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = stringResource(R.string.tasks_edit),
                onClick = onOpen,
            ),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .testTag("task-preview-accent"),
                )
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                "${stringResource(R.string.tasks_field_due_date)}: $date",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${stringResource(R.string.tasks_field_status)}: ${weekTaskStatusLabel(task.status)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${stringResource(R.string.tasks_field_priority)}: ${weekTaskPriorityLabel(task.priority)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HolidayPreviewCard(holiday: GermanPublicHoliday) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val date = holiday.date.format(
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale),
    )
    val jurisdiction = when {
        holiday.applicableStates.isEmpty() || holiday.isNationwide ->
            stringResource(R.string.calendar_holiday_nationwide)
        else -> {
            val names = GermanFederalStates.all
                .filter { it.code in holiday.applicableStates }
                .joinToString { it.name }
            stringResource(R.string.calendar_holiday_applies_in, names)
        }
    }
    Surface(
        modifier = Modifier
            .testTag("holiday-preview")
            .heightIn(max = 440.dp)
            .pointerInput(holiday) {
                detectTapGestures(onTap = {})
            },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary)
                        .testTag("holiday-preview-accent"),
                )
                Text(
                    holiday.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                date,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                jurisdiction,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun weekTaskPriorityLabel(priority: TaskPriority): String = stringResource(
    when (priority) {
        TaskPriority.LOW -> R.string.tasks_priority_low
        TaskPriority.MEDIUM -> R.string.tasks_priority_medium
        TaskPriority.HIGH -> R.string.tasks_priority_high
        TaskPriority.URGENT -> R.string.tasks_priority_urgent
    },
)

@Composable
private fun weekTaskStatusLabel(status: TaskStatus): String = stringResource(
    when (status) {
        TaskStatus.OPEN -> R.string.tasks_filter_open
        TaskStatus.IN_PROGRESS -> R.string.tasks_filter_in_progress
        TaskStatus.DONE -> R.string.tasks_filter_done
        TaskStatus.CANCELLED -> R.string.tasks_filter_cancelled
    },
)

@Composable
private fun WeekPage(
    weekStart: LocalDate,
    zone: ZoneId,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onEventClick: (Event) -> Unit,
    onTaskClick: (Task) -> Unit,
    onCreateAt: (LocalDate, LocalTime) -> Unit,
    holidays: List<GermanPublicHoliday>,
    preview: WeekItemPreview?,
    onItemPreview: (WeekPreviewItem, Rect, Boolean) -> Unit,
    previewAction: String,
    onPreviewDismiss: () -> Unit,
) {
    val days = remember(weekStart) { (0..6).map { weekStart.plusDays(it.toLong()) } }
    val today = remember { LocalDate.now() }
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales.get(0) ?: Locale.getDefault() }
    val outline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary

    Column(modifier = Modifier.fillMaxSize()) {
        // Day header row (weekday + day-number, today highlighted as a green pill).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(TIME_GUTTER_WIDTH_DP))
            days.forEach { day ->
                val isToday = day == today
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        day.dayOfWeek
                            .getDisplayName(DateTextStyle.SHORT, locale)
                            .uppercase(locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) accent else onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (isToday) accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            day.dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary else onSurface,
                        )
                    }
                }
            }
        }

        // All-day strip.
        AllDayStrip(
            days = days,
            events = events,
            tasks = tasks,
            zone = zone,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onEventClick = onEventClick,
            onTaskClick = onTaskClick,
            holidays = holidays,
            preview = preview,
            onItemPreview = onItemPreview,
            previewAction = previewAction,
            onPreviewDismiss = onPreviewDismiss,
        )

        // Hourly grid + positioned event blocks.
        HourGridAndEvents(
            days = days,
            today = today,
            events = events,
            zone = zone,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            outline = outline,
            onSurfaceVariant = onSurfaceVariant,
            onEventClick = onEventClick,
            onCreateAt = onCreateAt,
            onEventPreview = { event, bounds ->
                onItemPreview(WeekPreviewItem.Event(event), bounds, false)
            },
            previewAction = previewAction,
            onPreviewDismiss = onPreviewDismiss,
        )
    }
}

@Composable
private fun AllDayStrip(
    days: List<LocalDate>,
    events: List<Event>,
    tasks: List<Task>,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onEventClick: (Event) -> Unit,
    onTaskClick: (Task) -> Unit,
    holidays: List<GermanPublicHoliday>,
    preview: WeekItemPreview?,
    onItemPreview: (WeekPreviewItem, Rect, Boolean) -> Unit,
    previewAction: String,
    onPreviewDismiss: () -> Unit,
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val untitledLabel = stringResource(R.string.event_preview_untitled)
    val busyLabel = stringResource(R.string.event_visibility_busy)
    val spans = remember(days, events, zone, locale) {
        layoutCalendarSpans(events.filter { it.allDay || eventSpansDays(it.startAt, it.endAt, zone) },
            days.first(), 7, zone, Event::startAt, Event::endAt, Event::pinned, allDay = Event::allDay,
            tieBreaker = calendarEventTieComparator(locale),
        )
    }
    var overflowDayValue by rememberSaveable { mutableStateOf<String?>(null) }
    val overflowDay = overflowDayValue?.let(LocalDate::parse)
    val tasksByDay = remember(days, tasks) {
        days.associateWith { day -> tasks.filter { it.dueDate == day } }
    }
    val holidaysByDay = remember(days, holidays) {
        days.associateWith { day -> holidays.filter { it.date == day } }
    }
    val maxCount = days.maxOfOrNull { day ->
        spans.count { days.indexOf(day) in it.startDay until it.endDayExclusive } +
            tasksByDay[day].orEmpty().size + holidaysByDay[day].orEmpty().size
    } ?: 0
    if (maxCount == 0) {
        Spacer(modifier = Modifier.height(4.dp))
        return
    }
    val eventRows = min(spans.maxOfOrNull { it.lane + 1 } ?: 0, ALL_DAY_MAX_ROWS)
    val itemsByDay = days.mapIndexed { dayIndex, day ->
        val eventLanes = spans
            .filter { it.lane < eventRows && dayIndex in it.startDay until it.endDayExclusive }
            .mapTo(mutableSetOf()) { it.lane }
        val dayHolidays = holidaysByDay[day].orEmpty()
        val dayTasks = tasksByDay[day].orEmpty()
        val visibleHolidays = dayHolidays.take(ALL_DAY_MAX_ROWS)
        val visibleTasks = dayTasks.take((ALL_DAY_MAX_ROWS - visibleHolidays.size).coerceAtLeast(0))
        val hiddenEvents = spans.count {
            it.lane >= eventRows && dayIndex in it.startDay until it.endDayExclusive
        }
        val overflow =
            hiddenEvents + dayTasks.size - visibleTasks.size + dayHolidays.size - visibleHolidays.size
        positionAllDayDayItems(
            eventLanes = eventLanes,
            holidays = visibleHolidays,
            tasks = visibleTasks,
            overflow = overflow,
            overflowMinRow = eventRows,
        ).associateBy { it.row }
    }
    val stripRows = max(
        eventRows,
        itemsByDay.maxOfOrNull { positioned -> positioned.keys.maxOrNull()?.plus(1) ?: 0 } ?: 0,
    )

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(TIME_GUTTER_WIDTH_DP))
                CalendarSpanBars(
                    spans.filter { it.lane < eventRows },
                    stripRows,
                    calendarsById,
                    fallbackColor,
                    onClick = { event, _ -> onEventClick(event) },
                    rowHeight = ALL_DAY_ROW_HEIGHT_DP,
                    metrics = MonthChipMetrics(11f, 16f, 0f, 0f),
                    compact = true,
                    eventTitle = { weekEventDisplayTitle(it, untitledLabel, busyLabel) },
                    onLongClick = { event, bounds ->
                        onItemPreview(WeekPreviewItem.Event(event), bounds, false)
                    },
                    longClickLabel = previewAction,
                )
            }
            Row(
                modifier = Modifier.matchParentSize(),
            ) {
                Spacer(Modifier.width(TIME_GUTTER_WIDTH_DP))
                days.forEachIndexed { dayIndex, day ->
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 1.dp),
                    ) {
                        repeat(stripRows) { row ->
                            when (val item = itemsByDay[dayIndex][row]?.item) {
                                is AllDayDayItem.Holiday -> {
                                    var anchorBounds by remember {
                                        mutableStateOf<Rect?>(null)
                                    }
                                    PublicHolidayLabel(
                                        holiday = item.holiday,
                                        modifier = Modifier
                                            .previewLongClickable(
                                                label = previewAction,
                                                onLongClick = {
                                                    anchorBounds?.let {
                                                        onItemPreview(
                                                            WeekPreviewItem.Holiday(item.holiday),
                                                            it,
                                                            false,
                                                        )
                                                    }
                                                },
                                            )
                                            .onGloballyPositioned { coordinates ->
                                                val position = coordinates.positionInWindow()
                                                anchorBounds = Rect(
                                                    position.x,
                                                    position.y,
                                                    position.x + coordinates.size.width,
                                                    position.y + coordinates.size.height,
                                                )
                                            },
                                        clipHeight = ALL_DAY_ROW_HEIGHT_DP,
                                        centerContent = true,
                                    )
                                }

                                is AllDayDayItem.Task -> {
                                    var anchorBounds by remember {
                                        mutableStateOf<Rect?>(null)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(ALL_DAY_ROW_HEIGHT_DP)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .testTag("week-task-chip-${item.task.id}")
                                            .combinedClickable(
                                                role = androidx.compose.ui.semantics.Role.Button,
                                                onLongClickLabel = previewAction,
                                                onLongClick = {
                                                    anchorBounds?.let {
                                                        onItemPreview(
                                                            WeekPreviewItem.Task(item.task),
                                                            it,
                                                            false,
                                                        )
                                                    }
                                                },
                                                onClick = { onTaskClick(item.task) },
                                            )
                                            .onGloballyPositioned { coordinates ->
                                                val position = coordinates.positionInWindow()
                                                anchorBounds = Rect(
                                                    position.x,
                                                    position.y,
                                                    position.x + coordinates.size.width,
                                                    position.y + coordinates.size.height,
                                                )
                                            }
                                            .semantics { contentDescription = item.task.title },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "\u2611 ${item.task.title}",
                                            modifier = Modifier.fillMaxWidth().padding(
                                                start = 5.dp,
                                                end = 5.dp,
                                            ),
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                is AllDayDayItem.Overflow -> Box(
                                    modifier = Modifier
                                        .height(ALL_DAY_ROW_HEIGHT_DP)
                                        .clickable { overflowDayValue = day.toString() },
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        "+${item.count} more",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }

                                null -> Spacer(modifier = Modifier.height(ALL_DAY_ROW_HEIGHT_DP))
                            }
                        }
                    }
                }
            }
        }
    }
    overflowDay?.let { day ->
        AlertDialog(
            onDismissRequest = {
                overflowDayValue = null
                if (preview?.fromOverflow == true) onPreviewDismiss()
            },
            title = { Text(day.toString()) },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .testTag("week-overflow-list"),
                ) {
                    spans.filter { days.indexOf(day) in it.startDay until it.endDayExclusive }.forEach { span ->
                        OverflowPreviewRow(
                            text = span.item.title,
                            tag = "overflow-event-${span.item.id}",
                            icon = Icons.Filled.CalendarMonth,
                            iconDescription = stringResource(R.string.calendar_item_type_event),
                            previewAction = previewAction,
                            onClick = { onEventClick(span.item) },
                            onPreview = { bounds ->
                                onItemPreview(
                                    WeekPreviewItem.Event(span.item),
                                    bounds,
                                    true,
                                )
                            },
                        )
                    }
                    holidaysByDay[day].orEmpty().forEach { holiday ->
                        OverflowPreviewRow(
                            text = holiday.name,
                            tag = "overflow-holiday-${holiday.date}-${holiday.name}",
                            icon = Icons.Filled.Celebration,
                            iconDescription = stringResource(R.string.calendar_item_type_public_holiday),
                            previewAction = previewAction,
                            onClick = null,
                            onPreview = { bounds ->
                                onItemPreview(
                                    WeekPreviewItem.Holiday(holiday),
                                    bounds,
                                    true,
                                )
                            },
                        )
                    }
                    tasksByDay[day].orEmpty().forEach { task ->
                        OverflowPreviewRow(
                            text = task.title,
                            tag = "overflow-task-${task.id}",
                            icon = Icons.Filled.CheckCircle,
                            iconDescription = stringResource(R.string.calendar_item_type_task),
                            previewAction = previewAction,
                            onClick = { onTaskClick(task) },
                            onPreview = { bounds ->
                                onItemPreview(
                                    WeekPreviewItem.Task(task),
                                    bounds,
                                    true,
                                )
                            },
                        )
                    }
                }
            },
            confirmButton = {},
        )
        preview?.takeIf { it.fromOverflow }?.let { active ->
            OverflowItemPreviewDialog(
                preview = active,
                zone = zone,
                calendarsById = calendarsById,
                fallbackColor = fallbackColor,
                onOpen = {
                    onPreviewDismiss()
                    when (val item = active.item) {
                        is WeekPreviewItem.Event -> onEventClick(item.event)
                        is WeekPreviewItem.Task -> onTaskClick(item.task)
                        is WeekPreviewItem.Holiday -> Unit
                    }
                },
                onDismiss = onPreviewDismiss,
            )
        }
    }
}

@Composable
private fun OverflowPreviewRow(
    text: String,
    tag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconDescription: String,
    previewAction: String,
    onClick: (() -> Unit)?,
    onPreview: (Rect) -> Unit,
) {
    var anchorBounds by remember { mutableStateOf<Rect?>(null) }
    val clickModifier = if (onClick != null) {
        Modifier.combinedClickable(
            role = androidx.compose.ui.semantics.Role.Button,
            onLongClickLabel = previewAction,
            onLongClick = { anchorBounds?.let(onPreview) },
            onClick = onClick,
        )
    } else {
        Modifier.previewLongClickable(
            label = previewAction,
            onLongClick = { anchorBounds?.let(onPreview) },
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .then(clickModifier)
            .onGloballyPositioned { coordinates ->
                val position = coordinates.positionInWindow()
                anchorBounds = Rect(
                    position.x,
                    position.y,
                    position.x + coordinates.size.width,
                    position.y + coordinates.size.height,
                )
            }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = iconDescription,
            modifier = Modifier.size(20.dp).testTag("$tag-icon"),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun positionAllDayDayItems(
    eventLanes: Set<Int>,
    holidays: List<GermanPublicHoliday>,
    tasks: List<Task>,
    overflow: Int,
    overflowMinRow: Int,
): List<PositionedAllDayDayItem> {
    val occupiedRows = eventLanes.toMutableSet()
    val positioned = mutableListOf<PositionedAllDayDayItem>()

    fun place(item: AllDayDayItem, minRow: Int = 0) {
        val row = generateSequence(minRow) { it + 1 }.first { it !in occupiedRows }
        occupiedRows += row
        positioned += PositionedAllDayDayItem(row, item)
    }

    holidays.forEach { place(AllDayDayItem.Holiday(it)) }
    tasks.forEach { place(AllDayDayItem.Task(it)) }
    if (overflow > 0) place(AllDayDayItem.Overflow(overflow), overflowMinRow)
    return positioned
}

@Composable
private fun HourGridAndEvents(
    days: List<LocalDate>,
    today: LocalDate,
    events: List<Event>,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    outline: Color,
    onSurfaceVariant: Color,
    onEventClick: (Event) -> Unit,
    onCreateAt: (LocalDate, LocalTime) -> Unit,
    onEventPreview: (Event, Rect) -> Unit,
    previewAction: String,
    onPreviewDismiss: () -> Unit,
) {
    val scroll = rememberScrollState()
    val totalHeight = HOUR_HEIGHT_DP * 24
    LaunchedEffect(scroll.isScrollInProgress) {
        if (scroll.isScrollInProgress) onPreviewDismiss()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(totalHeight)) {
            // Time gutter labels.
            Column(
                modifier = Modifier
                    .width(TIME_GUTTER_WIDTH_DP)
                    .fillMaxHeight(),
            ) {
                for (hour in 0..23) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HOUR_HEIGHT_DP)
                            .padding(end = 4.dp, top = 0.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Text(
                            "%02d:00".format(hour),
                            style = MaterialTheme.typography.labelSmall,
                            color = onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
            // Day columns.
            days.forEach { day ->
                DayColumn(
                    day = day,
                    isToday = day == today,
                    events = events,
                    zone = zone,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    outline = outline,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onEventClick = onEventClick,
                    onCreateAt = onCreateAt,
                    onEventPreview = onEventPreview,
                    previewAction = previewAction,
                )
            }
        }
    }
}

@Composable
private fun DayColumn(
    day: LocalDate,
    isToday: Boolean,
    events: List<Event>,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    outline: Color,
    modifier: Modifier = Modifier,
    onEventClick: (Event) -> Unit,
    onCreateAt: (LocalDate, LocalTime) -> Unit,
    onEventPreview: (Event, Rect) -> Unit,
    previewAction: String,
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val laid = remember(day, events, zone, locale) { layoutDayEvents(events, day, zone, locale) }
    val hourHeight = HOUR_HEIGHT_DP
    val untitledLabel = stringResource(R.string.event_preview_untitled)
    val busyLabel = stringResource(R.string.event_visibility_busy)

    Box(
        modifier = modifier
            .testTag("week-day-column-$day")
            .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.035f)
                .compositeOver(MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.surface)
            .pointerInput(day) {
                detectTapGestures(
                    onLongPress = { offset ->
                        val totalWidth = size.width.toFloat()
                        val eventAtOffset = laid.any { item ->
                            val columnWidth = totalWidth / item.columnCount.coerceAtLeast(1)
                            val left = item.column * columnWidth
                            val right = left + columnWidth
                            val top = item.startMinutes / 60f * hourHeight.toPx()
                            val bottom = item.endMinutes / 60f * hourHeight.toPx()
                            offset.x >= left && offset.x < right && offset.y >= top && offset.y < bottom
                        }
                        if (eventAtOffset) return@detectTapGestures
                        val totalDp = with(this) { offset.y.toDp() }
                        val minutes = (totalDp / hourHeight) * 60f
                        val hour = (minutes / 60f).toInt().coerceIn(0, 22)
                        onCreateAt(day, LocalTime.of(hour, 0))
                    },
                )
            },
    ) {
        // Hour grid lines + 30-minute half-lines.
        Column(modifier = Modifier.fillMaxSize()) {
            for (hour in 0..23) {
                Column(modifier = Modifier.fillMaxWidth().height(hourHeight)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(outline.copy(alpha = 0.6f)),
                    )
                    Spacer(modifier = Modifier.height(hourHeight / 2 - 1.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(outline.copy(alpha = 0.25f)),
                    )
                }
            }
        }

        // Vertical divider on the right edge.
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(outline.copy(alpha = 0.6f))
                .align(Alignment.CenterEnd),
        )

        // Positioned event blocks via custom Layout: each child's measured
        // width/height/x/y derives from its TimedEventLayout.
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                laid.forEach { item ->
                    val calendar = calendarsById[item.event.calendarId]?.takeUnless { it.isDeleted }
                    val calendarColor = parseHexColor(calendar?.color, fallbackColor)
                    val labelColor = item.event.labelColor.takeIf { item.event.visibility == "full" }
                    val hasLabelColor = labelColor != null
                    val color = parseHexColor(labelColor, calendarColor)
                    val effectiveColor = if (hasLabelColor) color.compositeOver(MaterialTheme.colorScheme.surface)
                        else color.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surface)
                    val eventTextColor = if (hasLabelColor) {
                        if (effectiveColor.luminance() > 0.55f) Color(0xFF111827) else Color.White
                    } else MaterialTheme.colorScheme.onSurface
                    val shape = RoundedCornerShape(6.dp)
                    var anchorBounds by remember { mutableStateOf<Rect?>(null) }
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(effectiveColor)
                            .border(
                                1.dp,
                                if (hasLabelColor) calendarColor else color.copy(alpha = 0.55f),
                                shape,
                            )
                            .combinedClickable(
                                role = androidx.compose.ui.semantics.Role.Button,
                                onLongClickLabel = previewAction,
                                onLongClick = {
                                    anchorBounds?.let { onEventPreview(item.event, it) }
                                },
                                onClick = { onEventClick(item.event) },
                            )
                            .onGloballyPositioned { coordinates ->
                                val position = coordinates.positionInWindow()
                                anchorBounds = Rect(
                                    position.x,
                                    position.y,
                                    position.x + coordinates.size.width,
                                    position.y + coordinates.size.height,
                                )
                            }
                            .testTag("week-event-${item.event.id}")
                            .semantics {
                                contentDescription = listOfNotNull(
                                    weekEventDisplayTitle(item.event, untitledLabel, busyLabel),
                                    calendar?.name?.takeIf {
                                        item.event.visibility == "full" && it.isNotBlank()
                                    },
                                ).joinToString(", ")
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hasLabelColor) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .testTag("week-calendar-marker-${item.event.id}")
                                    .background(calendarColor),
                            )
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(
                                start = if (hasLabelColor) 5.dp else 0.dp,
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                weekEventDisplayTitle(item.event, untitledLabel, busyLabel),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = eventTextColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val durationMin = item.endMinutes - item.startMinutes
                            if (durationMin >= 45) {
                                val start = LocalTime.MIN.plusMinutes(item.startMinutes.toLong())
                                Text(
                                    start.format(DateTimeFormatter.ofPattern("HH:mm")),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (hasLabelColor) eventTextColor.copy(alpha = 0.8f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val totalWidth = constraints.maxWidth
            val totalHeightPx = (hourHeight.toPx() * 24f).toInt()
            val placeables = measurables.mapIndexed { idx, m ->
                val item = laid[idx]
                val colWidth = if (item.columnCount > 0) totalWidth / item.columnCount else totalWidth
                val heightPx = ((item.endMinutes - item.startMinutes) / 60f * hourHeight.toPx()).toInt()
                m.measure(
                    Constraints.fixed(
                        width = max(0, colWidth - 2),
                        height = max(0, heightPx - 2),
                    )
                ) to item
            }
            layout(totalWidth, totalHeightPx) {
                placeables.forEach { (p, item) ->
                    val colWidth = if (item.columnCount > 0) totalWidth / item.columnCount else totalWidth
                    val x = item.column * colWidth + 1
                    val y = (item.startMinutes / 60f * hourHeight.toPx()).toInt() + 1
                    p.placeRelative(x, y)
                }
            }
        }

        // Now-line for today (overlaid on top of grid + events).
        if (isToday) {
            val nowMin = LocalTime.now(zone).toSecondOfDay() / 60
            val nowOffsetDp = hourHeight * (nowMin / 60f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = nowOffsetDp)
                    .height(2.dp)
                    .background(Color(0xFFE53935)),
            )
            Box(
                modifier = Modifier
                    .padding(top = nowOffsetDp - 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE53935))
                    .align(Alignment.TopStart),
            )
        }
    }
}

internal fun weekEventDisplayTitle(
    event: Event,
    untitledLabel: String,
    busyLabel: String,
): String = when (event.visibility) {
    "busy", "none" -> busyLabel
    else -> event.title.ifBlank { untitledLabel }
}

internal fun eventPreviewDateTimeLabel(
    event: Event,
    zone: ZoneId,
    locale: Locale,
    allDayLabel: String,
): String {
    val eventZone = event.calendarZone(zone)
    val start = event.startAt.atZone(eventZone)
    val end = event.endAt.atZone(eventZone)
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    val timeFormat = DateTimeFormatter.ofPattern("HH:mm", locale)
    return if (event.allDay || eventSpansDays(event.startAt, event.endAt, eventZone)) {
        val endDate = lastOccupiedDate(event.startAt, event.endAt, eventZone)
        val dates = if (start.toLocalDate() == endDate) start.format(dateFormat)
            else "${start.format(dateFormat)} – ${endDate.format(dateFormat)}"
        "$dates · $allDayLabel"
    } else {
        "${start.format(dateFormat)}, ${start.format(timeFormat)} – ${end.format(timeFormat)}"
    }
}

@Composable
private fun WeekItemPreviewOverlay(
    preview: WeekItemPreview,
    hostBounds: Rect,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    centered: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("event-preview-scrim")
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onDismiss,
                )
                .pointerInput(preview) {
                    detectDragGestures(
                        onDragStart = { onDismiss() },
                        onDrag = { _, _ -> },
                    )
                },
        )
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                WeekItemPreviewCard(
                    item = preview.item,
                    zone = zone,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onOpen = onOpen,
                )
            },
        ) { measurables, constraints ->
            val margin = 8.dp.roundToPx()
            val width = min(constraints.maxWidth - margin * 2, 320.dp.roundToPx())
            val maxHeight = max(0, constraints.maxHeight - margin * 2)
            val placeable = measurables.single().measure(
                Constraints(
                    minWidth = width,
                    maxWidth = width,
                    maxHeight = maxHeight,
                ),
            )
            val x: Int
            val y: Int
            if (centered) {
                x = ((constraints.maxWidth - placeable.width) / 2).coerceAtLeast(margin)
                y = ((constraints.maxHeight - placeable.height) / 2).coerceAtLeast(margin)
            } else {
                val anchorLeft = preview.anchorBounds.left - hostBounds.left
                val anchorTop = preview.anchorBounds.top - hostBounds.top
                val anchorBottom = preview.anchorBounds.bottom - hostBounds.top
                x = anchorLeft.coerceIn(
                    margin.toFloat(),
                    (constraints.maxWidth - margin - placeable.width).coerceAtLeast(margin).toFloat(),
                ).toInt()
                val below = anchorBottom + margin
                val above = anchorTop - margin - placeable.height
                val desiredY = if (below + placeable.height <= constraints.maxHeight - margin) below else above
                y = desiredY.coerceIn(
                    margin.toFloat(),
                    (constraints.maxHeight - margin - placeable.height).coerceAtLeast(margin).toFloat(),
                ).toInt()
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeRelative(x, y)
            }
        }
    }
}

@Composable
private fun OverflowItemPreviewDialog(
    preview: WeekItemPreview,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        WeekItemPreviewOverlay(
            preview = preview,
            hostBounds = Rect.Zero,
            zone = zone,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onOpen = onOpen,
            onDismiss = onDismiss,
            centered = true,
        )
    }
}

@Composable
private fun WeekItemPreviewCard(
    item: WeekPreviewItem,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onOpen: () -> Unit,
) {
    when (item) {
        is WeekPreviewItem.Event -> EventPreviewCard(
            event = item.event,
            zone = zone,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onOpen = onOpen,
        )
        is WeekPreviewItem.Task -> TaskPreviewCard(
            task = item.task,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onOpen = onOpen,
        )
        is WeekPreviewItem.Holiday -> HolidayPreviewCard(holiday = item.holiday)
    }
}

@Composable
private fun EventPreviewCard(
    event: Event,
    zone: ZoneId,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onOpen: () -> Unit,
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val calendar = calendarsById[event.calendarId]?.takeUnless { it.isDeleted }
    val calendarColor = parseHexColor(calendar?.color, fallbackColor)
    val labelColor = event.labelColor.takeIf { event.visibility == "full" }
    val accentColor = parseHexColor(labelColor, calendarColor)
    val fullVisibility = event.visibility == "full"
    val openDetails = stringResource(R.string.event_preview_open_details)
    Surface(
        modifier = Modifier
            .testTag("event-preview")
            .heightIn(max = 440.dp)
            .combinedClickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = openDetails,
                onClick = onOpen,
            ),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .testTag("event-preview-accent"),
                )
                Text(
                    text = weekEventDisplayTitle(
                        event,
                        stringResource(R.string.event_preview_untitled),
                        stringResource(R.string.event_visibility_busy),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = eventPreviewDateTimeLabel(
                    event,
                    zone,
                    locale,
                    stringResource(R.string.event_all_day),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (fullVisibility) {
                calendar?.name?.takeIf(String::isNotBlank)?.let { name ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(calendarColor)
                                .testTag("event-preview-calendar-marker"),
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                event.location?.takeIf(String::isNotBlank)?.let { location ->
                    Text(
                        location,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
