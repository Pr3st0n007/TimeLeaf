package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.Task
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val HOUR_HEIGHT_DP = 56.dp
private val TIME_GUTTER_WIDTH_DP = 44.dp
private val ALL_DAY_ROW_HEIGHT_DP = 22.dp
private const val ALL_DAY_MAX_ROWS = 3
private const val MINUTES_PER_DAY = 24 * 60

private sealed interface AllDayDayItem {
    data class Holiday(val holiday: GermanPublicHoliday) : AllDayDayItem
    data class Task(val task: com.timeleaf.domain.model.Task) : AllDayDayItem
    data class Overflow(val count: Int) : AllDayDayItem
}

private data class PositionedAllDayDayItem(
    val row: Int,
    val item: AllDayDayItem,
)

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
    // Anchored bidirectional pager from zero through Int.MAX_VALUE, with the center page
    // representing the week containing [currentDate].
    val basePage = remember { Int.MAX_VALUE / 2 }
    val anchorIndex = remember(weekStart) { weekIndexSinceEpoch(currentDate, weekStart) }
    val pagerState = rememberPagerState(
        initialPage = basePage,
        pageCount = { Int.MAX_VALUE },
    )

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
        )
    }
}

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
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val spans = remember(days, events, zone, locale) {
        layoutCalendarSpans(events.filter { it.allDay || eventSpansDays(it.startAt, it.endAt, zone) },
            days.first(), 7, zone, Event::startAt, Event::endAt, Event::pinned, allDay = Event::allDay,
            tieBreaker = calendarEventTieComparator(locale),
        )
    }
    var overflowDay by remember { mutableStateOf<LocalDate?>(null) }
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
        val occupiedRows = eventLanes
        val positioned = mutableListOf<PositionedAllDayDayItem>()

        fun place(item: AllDayDayItem, minRow: Int = 0) {
            val row = generateSequence(minRow) { it + 1 }.first { it !in occupiedRows }
            occupiedRows += row
            positioned += PositionedAllDayDayItem(row, item)
        }

        visibleHolidays.forEach { place(AllDayDayItem.Holiday(it)) }
        visibleTasks.forEach { place(AllDayDayItem.Task(it), eventRows) }
        if (overflow > 0) place(AllDayDayItem.Overflow(overflow), eventRows)
        positioned.associateBy { it.row }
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
                                is AllDayDayItem.Holiday -> PublicHolidayLabel(
                                    holiday = item.holiday,
                                    clipHeight = ALL_DAY_ROW_HEIGHT_DP,
                                    centerContent = true,
                                )

                                is AllDayDayItem.Task -> Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(ALL_DAY_ROW_HEIGHT_DP)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .testTag("week-task-chip-${item.task.id}")
                                        .clickable { onTaskClick(item.task) }
                                        .semantics { contentDescription = item.task.title }
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        "\u2611 ${item.task.title}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                is AllDayDayItem.Overflow -> Box(
                                    modifier = Modifier
                                        .height(ALL_DAY_ROW_HEIGHT_DP)
                                        .clickable { overflowDay = day },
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
            onDismissRequest = { overflowDay = null },
            title = { Text(day.toString()) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    spans.filter { days.indexOf(day) in it.startDay until it.endDayExclusive }.forEach { span ->
                        TextButton(onClick = { overflowDay = null; onEventClick(span.item) }) { Text(span.item.title) }
                    }
                    holidaysByDay[day].orEmpty().forEach { holiday -> Text(holiday.name) }
                    tasksByDay[day].orEmpty().forEach { task ->
                        TextButton(onClick = { overflowDay = null; onTaskClick(task) }) { Text(task.title) }
                    }
                }
            },
            confirmButton = {},
        )
    }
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
) {
    val scroll = rememberScrollState()
    val totalHeight = HOUR_HEIGHT_DP * 24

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
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val laid = remember(day, events, zone, locale) { layoutDayEvents(events, day, zone, locale) }
    val hourHeight = HOUR_HEIGHT_DP

    Box(
        modifier = modifier
            .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.035f)
                .compositeOver(MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.surface)
            .pointerInput(day) {
                detectTapGestures(
                    onLongPress = { offset ->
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
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(effectiveColor)
                            .border(
                                1.dp,
                                if (hasLabelColor) calendarColor else color.copy(alpha = 0.55f),
                                shape,
                            )
                            .clickable { onEventClick(item.event) }
                            .testTag("week-event-${item.event.id}")
                            .semantics {
                                contentDescription = listOfNotNull(
                                    item.event.title,
                                    calendar?.name?.takeIf(String::isNotBlank),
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
                                item.event.title.ifBlank { "(no title)" },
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
