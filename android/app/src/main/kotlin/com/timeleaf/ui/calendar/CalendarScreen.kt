package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    navController: NavController,
    initialDate: String? = null,
    openEventId: String? = null
) {
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var viewMode by remember { mutableStateOf(ViewMode.MONTH) }
    var showViewModePicker by remember { mutableStateOf(false) }
    var showEventEditor by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<Event?>(null) }
    // Pre-filled times for new events created via long-press on the week view.
    var creatingStartTime by remember { mutableStateOf<LocalTime?>(null) }
    var creatingEndTime by remember { mutableStateOf<LocalTime?>(null) }

    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val zone = remember { ZoneId.systemDefault() }

    // Calendars observed from the local DB so events from every calendar can be
    // shown in their own colour. The DB is populated by the refresh effect below.
    val calendars by deps.calendarDao().getAllCalendars()
        .collectAsState(initial = emptyList())
    val calendarsById = remember(calendars) { calendars.associateBy { it.id } }

    // Hidden calendar IDs (user-selected filter). Persisted across launches.
    var hiddenCalendarIds by remember {
        mutableStateOf(CalendarFilterPrefs.getHiddenIds(context))
    }

    // Visible window depends on view mode + selected date. Recompute when either changes.
    val window = remember(selectedDate, viewMode, zone) {
        when (viewMode) {
            ViewMode.MONTH -> {
                val first = selectedDate.withDayOfMonth(1)
                val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
                val gridEnd = gridStart.plusWeeks(6)
                gridStart.atStartOfDay(zone).toInstant() to gridEnd.atStartOfDay(zone).toInstant()
            }
            ViewMode.WEEK -> {
                val weekStart = selectedDate.minusDays((selectedDate.dayOfWeek.value - 1).toLong())
                weekStart.atStartOfDay(zone).toInstant() to weekStart.plusWeeks(1).atStartOfDay(zone).toInstant()
            }
            ViewMode.DAY -> {
                selectedDate.atStartOfDay(zone).toInstant() to selectedDate.plusDays(1).atStartOfDay(zone).toInstant()
            }
        }
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    val allEvents by deps.eventRepository()
        .getEventsInRange(window.first, window.second)
        .collectAsState(initial = emptyList())

    // Apply the user's calendar filter for display.
    val events = remember(allEvents, hiddenCalendarIds) {
        if (hiddenCalendarIds.isEmpty()) allEvents
        else allEvents.filter { it.calendarId !in hiddenCalendarIds }
    }

    // Refresh from API whenever the window changes or a save/refresh is requested.
    // Also persists the calendar list into the local DB so we have colours/names
    // available for rendering and filtering.
    LaunchedEffect(window, refreshTick) {
        try {
            val calendarsResponse = withContext(Dispatchers.IO) { deps.api().getCalendars() }
            val dtos = calendarsResponse.data.orEmpty()
            if (dtos.isNotEmpty()) {
                val now = Instant.now()
                val entities = dtos.map { dto ->
                    CalendarEntity(
                        id = dto.id,
                        ownerId = dto.owner_id,
                        name = dto.name,
                        color = dto.color,
                        description = dto.description,
                        isDefault = dto.is_default,
                        syncedAt = now,
                        isDirty = false,
                        createdAt = runCatching { Instant.parse(dto.created_at) }.getOrDefault(now),
                        updatedAt = runCatching { Instant.parse(dto.updated_at) }.getOrDefault(now),
                    )
                }
                withContext(Dispatchers.IO) { deps.calendarDao().upsertAll(entities) }
                val ids = dtos.map { it.id }
                withContext(Dispatchers.IO) {
                    deps.eventRepository().refresh(ids, window.first, window.second)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("CalendarScreen", "Failed to refresh events", e)
        }
    }
    
    // Handle deep link initial date
    LaunchedEffect(initialDate) {
        initialDate?.let {
            try {
                selectedDate = LocalDate.parse(it)
            } catch (_: Exception) {
                // Do not log the raw input — it comes from an external deep link.
                android.util.Log.e("CalendarScreen", "Invalid date format from deep link")
            }
        }
    }
    
    // Handle deep link event ID — look the event up in the local DB and open it
    // in the editor in EDIT mode (not the create form).
    LaunchedEffect(openEventId, allEvents) {
        val id = openEventId ?: return@LaunchedEffect
        val found = allEvents.firstOrNull { it.id == id }
        if (found != null && editingEvent == null && !showEventEditor) {
            editingEvent = found
            showEventEditor = true
        }
    }

    val fallbackColor = MaterialTheme.colorScheme.primary
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { showViewModePicker = true }
                    ) {
                        Text(
                            when (viewMode) {
                                ViewMode.MONTH -> selectedDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                                ViewMode.WEEK -> "Week ${selectedDate.format(DateTimeFormatter.ofPattern("w, MMM yyyy"))}"
                                ViewMode.DAY -> selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy"))
                            }
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = "Select calendar",
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { selectedDate = LocalDate.now() }) {
                        Icon(Icons.Default.Today, contentDescription = "Today")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        selectedDate = when (viewMode) {
                            ViewMode.MONTH -> selectedDate.minusMonths(1)
                            ViewMode.WEEK -> selectedDate.minusWeeks(1)
                            ViewMode.DAY -> selectedDate.minusDays(1)
                        }
                    }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous")
                    }
                    IconButton(onClick = {
                        selectedDate = when (viewMode) {
                            ViewMode.MONTH -> selectedDate.plusMonths(1)
                            ViewMode.WEEK -> selectedDate.plusWeeks(1)
                            ViewMode.DAY -> selectedDate.plusDays(1)
                        }
                    }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next")
                    }
                    IconButton(onClick = { showViewModePicker = true }) {
                        Icon(Icons.Default.ViewWeek, contentDescription = "View mode")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingEvent = null
                    showEventEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create event")
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (calendars.isNotEmpty()) {
                CalendarFilterRow(
                    calendars = calendars,
                    hiddenIds = hiddenCalendarIds,
                    fallbackColor = fallbackColor,
                    onToggle = { id ->
                        val updated = hiddenCalendarIds.toMutableSet().apply {
                            if (!add(id)) remove(id)
                        }
                        hiddenCalendarIds = updated
                        CalendarFilterPrefs.setHiddenIds(context, updated)
                    },
                )
            }
            when (viewMode) {
                ViewMode.MONTH -> MonthView(
                    currentDate = selectedDate,
                    events = events,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onDateClick = { date ->
                        selectedDate = date
                        viewMode = ViewMode.DAY
                    },
                )
                ViewMode.WEEK -> WeekView(
                    currentDate = selectedDate,
                    eventsLoader = { day ->
                        val dayStart = day.atStartOfDay(zone).toInstant()
                        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
                        events.filter {
                            it.endAt.isAfter(dayStart) && it.startAt.isBefore(dayEnd)
                        }
                    },
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onWeekChanged = { newMonday ->
                        // Keep selectedDate in the same week so the header label and
                        // the events query window track the visible page.
                        val currentMonday = selectedDate.minusDays(
                            (selectedDate.dayOfWeek.value - 1).toLong()
                        )
                        if (newMonday != currentMonday) {
                            selectedDate = newMonday
                        }
                    },
                    onEventClick = { event ->
                        editingEvent = event
                        showEventEditor = true
                    },
                    onCreateAt = { date, time ->
                        selectedDate = date
                        editingEvent = null
                        creatingStartTime = time
                        creatingEndTime = time.plusHours(1)
                        showEventEditor = true
                    },
                )
                ViewMode.DAY -> DayView(
                    currentDate = selectedDate,
                    events = events,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onEventClick = { event ->
                        editingEvent = event
                        showEventEditor = true
                    },
                )
            }
        }
    }

    if (showViewModePicker) {
        AlertDialog(
            onDismissRequest = { showViewModePicker = false },
            title = { Text("View") },
            text = {
                Column {
                    ViewMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewMode = mode
                                    showViewModePicker = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = viewMode == mode,
                                onClick = {
                                    viewMode = mode
                                    showViewModePicker = false
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when (mode) {
                                    ViewMode.MONTH -> "Month"
                                    ViewMode.WEEK -> "Week"
                                    ViewMode.DAY -> "Day"
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showViewModePicker = false }) { Text("Close") }
            },
        )
    }

    if (showEventEditor) {
        EventEditorDialog(
            initialDate = selectedDate,
            existingEvent = editingEvent,
            initialStartTime = creatingStartTime,
            initialEndTime = creatingEndTime,
            onDismiss = {
                showEventEditor = false
                editingEvent = null
                creatingStartTime = null
                creatingEndTime = null
            },
            onSaved = {
                showEventEditor = false
                editingEvent = null
                creatingStartTime = null
                creatingEndTime = null
                refreshTick++
            },
        )
    }
}

@Composable
private fun CalendarFilterRow(
    calendars: List<CalendarEntity>,
    hiddenIds: Set<String>,
    fallbackColor: Color,
    onToggle: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        calendars.forEach { cal ->
            val color = parseHexColor(cal.color, fallbackColor)
            val visible = cal.id !in hiddenIds
            FilterChip(
                selected = visible,
                onClick = { onToggle(cal.id) },
                label = { Text(cal.name, maxLines = 1) },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (visible) color else color.copy(alpha = 0.35f))
                            .border(1.dp, color, CircleShape),
                    )
                },
            )
        }
    }
}

@Composable
fun MonthView(
    currentDate: LocalDate,
    events: List<Event>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onDateClick: (LocalDate) -> Unit,
) {
    val maxVisibleEventsPerDay = 3
    Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
        // Weekday headers (locale-aware, starting Monday).
        val weekdayLabels = remember {
            (0..6).map { offset ->
                DayOfWeek.MONDAY.plus(offset.toLong())
                    .getDisplayName(DateTextStyle.SHORT, Locale.getDefault())
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { day ->
                Text(
                    day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Month grid
        val firstDayOfMonth = currentDate.withDayOfMonth(1)
        val startDate = firstDayOfMonth.minusDays((firstDayOfMonth.dayOfWeek.value - 1).toLong())
        
        val weeks = (0..5).map { week ->
            (0..6).map { day ->
                startDate.plusDays((week * 7 + day).toLong())
            }
        }
        
        weeks.forEach { week ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
            ) {
                week.forEach { date ->
                    val isCurrentMonth = date.month == currentDate.month
                    val isToday = date == LocalDate.now()
                    val zone = ZoneId.systemDefault()
                    val dayStart = date.atStartOfDay(zone).toInstant()
                    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
                    val dayEvents = events.filter {
                        it.endAt.isAfter(dayStart) && it.startAt.isBefore(dayEnd)
                    }.sortedBy { it.startAt }
                    val visibleEvents = dayEvents.take(maxVisibleEventsPerDay)
                    val hiddenEventsCount = (dayEvents.size - visibleEvents.size).coerceAtLeast(0)
                    
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { if (isCurrentMonth) onDateClick(date) }
                            .then(
                                if (isToday) Modifier.background(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                ) else Modifier
                            ),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            horizontalAlignment = Alignment.Start,
                            modifier = Modifier.padding(4.dp)
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = when {
                                    isToday -> MaterialTheme.colorScheme.primary
                                    !isCurrentMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )

                            if (visibleEvents.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    visibleEvents.forEach { event ->
                                        val eventColor = parseHexColor(
                                            calendarsById[event.calendarId]?.color,
                                            fallbackColor,
                                        )
                                        MonthEventBar(
                                            title = event.title,
                                            backgroundColor = eventColor,
                                        )
                                    }
                                    if (hiddenEventsCount > 0) {
                                        Text(
                                            text = "+$hiddenEventsCount more",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun MonthEventBar(
    title: String,
    backgroundColor: Color,
) {
    val textColor = if (backgroundColor.luminance() > 0.55f) Color(0xFF111827) else Color.White
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(backgroundColor)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = title,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
@Composable
fun DayView(
    currentDate: LocalDate,
    events: List<Event>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onEventClick: (Event) -> Unit,
) {
    val dayStart = currentDate.atStartOfDay(ZoneId.systemDefault()).toInstant()
    val dayEnd = currentDate.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
    val dayEvents = events.filter {
        it.endAt.isAfter(dayStart) && it.startAt.isBefore(dayEnd)
    }
    
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (dayEvents.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No events on this day",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        } else {
            items(dayEvents) { event ->
                val color = parseHexColor(
                    calendarsById[event.calendarId]?.color,
                    fallbackColor,
                )
                EventCard(
                    event = event,
                    accentColor = color,
                    calendarName = calendarsById[event.calendarId]?.name,
                    onClick = { onEventClick(event) },
                )
            }
        }
    }
}

@Composable
fun EventCard(
    event: Event,
    accentColor: Color,
    calendarName: String?,
    onClick: () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(48.dp)
                    .background(
                        accentColor,
                        shape = RoundedCornerShape(2.dp)
                    )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    event.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "${event.startAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))} - ${event.endAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                calendarName?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                    )
                }
                event.location?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Place,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

enum class ViewMode {
    MONTH, WEEK, DAY
}
