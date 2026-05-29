package com.timeleaf.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.ui.QuickAddBus
import com.timeleaf.ui.settings.FormatPrefs
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.sync.rememberCalendarDao
import com.timeleaf.ui.sync.rememberEventRepository
import com.timeleaf.ui.sync.rememberSyncRepository
import com.timeleaf.util.computeNextFullHour
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.format.TextStyle
import java.util.Locale

private val TimeTreeGreen = Color(0xFF2F855A)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(navController: NavController) {
    val events = remember { mutableStateListOf<Event>() }
    val syncRepository = rememberSyncRepository()
    val calendarDao = rememberCalendarDao()
    val eventRepository = rememberEventRepository()
    val coroutineScope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()

    // Quick-Add (T-C4): widget tap → bus → editor with prefilled next full hour.
    var quickAddInitial by remember { mutableStateOf<EventEditorInitialValues?>(null) }
    var lastQuickAddToken by remember { mutableStateOf(0L) }
    val noCalendarMsg = stringResource(R.string.quick_add_no_calendar)
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        QuickAddBus.requests.collect { req ->
            if (req.token == lastQuickAddToken) return@collect
            lastQuickAddToken = req.token
            val calendar = calendarDao.getAllCalendars().first()
                .let { list -> list.firstOrNull { it.isDefault } ?: list.firstOrNull() }
            if (calendar == null) {
                snackbar.showSnackbar(noCalendarMsg)
                return@collect
            }
            val start = computeNextFullHour(Instant.now())
            quickAddInitial = EventEditorInitialValues(
                calendarId = calendar.id,
                title = "",
                startAt = start,
                endAt = start.plusSeconds(3600),
                labelColor = calendar.color,
            )
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            coroutineScope.launch {
                runCatching { syncRepository.pullAll(force = true) }
                isRefreshing = false
            }
        },
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = isRefreshing,
                containerColor = Color.White,
                color = TimeTreeGreen,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(
                stringResource(R.string.calendar_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(onClick = { navController.navigate("tasks") }) {
                    Text(stringResource(R.string.nav_tasks))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            WeekdayHeaderRow()
            Spacer(modifier = Modifier.height(8.dp))
            if (events.isEmpty()) {
                Text(
                    stringResource(R.string.calendar_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(events) { event ->
                        EventCard(event, onClick = { navController.navigate("event/${event.id}") })
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // T-C5: read-only overlay of device calendar events for the visible
            // 7-day window. Rendered as dashed/dimmed pills, non-editable.
            val now = remember { Instant.now() }
            DeviceCalendarOverlay(
                window = now..now.plusSeconds(7 * 24 * 60 * 60L),
            )
        }
    }

    quickAddInitial?.let { initial ->
        EventEditorDialog(
            initial = initial,
            onDismiss = { quickAddInitial = null },
            onSave = { draft, _ ->
                coroutineScope.launch {
                    runCatching { eventRepository.createEvent(draft) }
                }
                quickAddInitial = null
            },
        )
    }
    androidx.compose.material3.SnackbarHost(hostState = snackbar)
}

@Composable
fun EventCard(event: Event, onClick: (() -> Unit)? = null) {
    val cardModifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable { onClick() }
    } else {
        Modifier.fillMaxWidth()
    }
    Card(modifier = cardModifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(event.title, style = MaterialTheme.typography.titleMedium)
            Text(event.startAt.toString(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Weekday header reflecting the user's [UserFormatPrefs.weekStart] preference.
 * 1 = Monday (Mo-So), 0 = Sunday (So-Sa), 6 = Saturday (Sa-Fr).
 */
@Composable
private fun WeekdayHeaderRow() {
    val prefs = LocalUserPreferences.current
    val order = FormatPrefs.weekdaysInOrder(prefs.weekStart)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        order.forEach { isoDow ->
            val label = DayOfWeek.of(isoDow).getDisplayName(TextStyle.SHORT, Locale.getDefault())
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
