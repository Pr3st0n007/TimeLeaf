package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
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

    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val zone = remember { ZoneId.systemDefault() }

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
    val events by deps.eventRepository()
        .getEventsInRange(window.first, window.second)
        .collectAsState(initial = emptyList())

    // Refresh from API whenever the window changes or a save/refresh is requested.
    LaunchedEffect(window, refreshTick) {
        try {
            val calendarsResponse = withContext(Dispatchers.IO) { deps.api().getCalendars() }
            val ids = calendarsResponse.data.orEmpty().map { it.id }
            if (ids.isNotEmpty()) {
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
    
    // Handle deep link event ID
    LaunchedEffect(openEventId) {
        openEventId?.let {
            // TODO: Open event editor for this event
            showEventEditor = true
        }
    }
    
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
                onClick = { showEventEditor = true },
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
            when (viewMode) {
                ViewMode.MONTH -> MonthView(
                    currentDate = selectedDate,
                    events = events,
                    onDateClick = { date ->
                        selectedDate = date
                        viewMode = ViewMode.DAY
                    }
                )
                ViewMode.WEEK -> WeekView(selectedDate, events)
                ViewMode.DAY -> DayView(selectedDate, events, onEventClick = { showEventEditor = true })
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
            onDismiss = { showEventEditor = false },
            onSaved = {
                showEventEditor = false
                refreshTick++
            },
        )
    }
}

@Composable
fun MonthView(
    currentDate: LocalDate,
    events: List<Event>,
    onDateClick: (LocalDate) -> Unit
) {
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
        val lastDayOfMonth = currentDate.withDayOfMonth(currentDate.lengthOfMonth())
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
                    .height(60.dp)
            ) {
                week.forEach { date ->
                    val isCurrentMonth = date.month == currentDate.month
                    val isToday = date == LocalDate.now()
                    val dayEvents = events.filter {
                        val eventDate = it.startAt.atZone(ZoneId.systemDefault()).toLocalDate()
                        eventDate == date
                    }
                    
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
                            horizontalAlignment = Alignment.CenterHorizontally,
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
                            
                            // Event dots
                            if (dayEvents.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    dayEvents.take(3).forEach { event ->
                                        Box(
                                            modifier = Modifier
                                                .size(4.dp)
                                                .padding(horizontal = 1.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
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
fun WeekView(currentDate: LocalDate, events: List<Event>) {
    // TODO: Implement week view
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text("Week View - Coming Soon", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DayView(
    currentDate: LocalDate,
    events: List<Event>,
    onEventClick: () -> Unit
) {
    val dayEvents = events.filter {
        val eventDate = it.startAt.atZone(ZoneId.systemDefault()).toLocalDate()
        eventDate == currentDate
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
                EventCard(event, onClick = onEventClick)
            }
        }
    }
}

@Composable
fun EventCard(event: Event, onClick: () -> Unit = {}) {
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
                        MaterialTheme.colorScheme.primary,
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
