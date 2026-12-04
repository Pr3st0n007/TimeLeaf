package com.timeleaf.ui.calendar

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.timeleaf.R
import com.timeleaf.data.devicecal.DeviceCalendarEvent
import com.timeleaf.data.devicecal.DeviceCalendarImporter
import com.timeleaf.data.devicecal.DeviceCalendarPreferences
import com.timeleaf.ui.settings.LocalUserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Exposes the read-only device-calendar overlay for the calendar UI.
 *
 * SECURITY (T-C5): events emitted here are typed [DeviceCalendarEvent] and are
 * never forwarded to `EventRepository` or `SyncRepository`. They exist purely
 * for rendering.
 */
@HiltViewModel
class DeviceCalendarOverlayViewModel @Inject constructor(
    private val importer: DeviceCalendarImporter,
    private val preferences: DeviceCalendarPreferences,
) : ViewModel() {

    private val _events = MutableStateFlow<List<DeviceCalendarEvent>>(emptyList())
    val events: StateFlow<List<DeviceCalendarEvent>> = _events

    private val window = MutableStateFlow<ClosedRange<Instant>?>(null)
    private val refreshTick = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            combine(
                preferences.enabledFlow,
                preferences.selectedIdsFlow,
                window,
                refreshTick,
            ) { enabled, ids, range, _ -> Triple(enabled, ids, range) }
                .collect { (enabled, ids, range) ->
                    importer.invalidate()
                    refresh(enabled, ids, range)
                }
        }
    }

    fun setWindow(range: ClosedRange<Instant>) {
        window.value = range
    }

    /** Re-check provider permission and events when returning to the foreground. */
    fun refresh() {
        refreshTick.value += 1
    }

    private suspend fun refresh(
        enabled: Boolean,
        ids: Set<String>,
        range: ClosedRange<Instant>?,
    ) {
        if (!enabled || ids.isEmpty() || range == null || !importer.hasPermission()) {
            _events.value = emptyList()
            return
        }
        _events.value = try {
            withContext(Dispatchers.IO) { importer.loadEvents(range, ids) }
        } catch (_: SecurityException) {
            // Permission may be revoked while the provider query is in flight.
            // Do not log the exception message/stack: provider details may be sensitive.
            Log.w("DeviceCalendarOverlay", "Calendar read denied (SecurityException); clearing device events.")
            emptyList()
        }
    }
}

/**
 * Presents read-only device events for the calendar's visible date range.
 * The bounded list keeps the main month/week/day view usable when the provider
 * returns many events, while preserving access to the rest by scrolling.
 */
@Composable
fun DeviceCalendarOverlay(
    window: ClosedRange<Instant>,
    modifier: Modifier = Modifier,
    viewModel: DeviceCalendarOverlayViewModel = hiltViewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(window) { viewModel.setWindow(window) }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val events by viewModel.events.collectAsStateWithLifecycle()
    val visibleEvents = events
        .asSequence()
        .filter { it.startAt < window.endInclusive && it.endAt > window.start }
        .sortedBy(DeviceCalendarEvent::startAt)
        .toList()
    if (visibleEvents.isEmpty()) return

    LazyColumn(
        modifier = modifier.fillMaxWidth().heightIn(max = 144.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(
            items = visibleEvents,
            key = { "${it.calendarId}-${it.eventId}-${it.startAt}" },
        ) { event ->
            DeviceEventPill(event)
        }
    }
}

@Composable
fun DeviceEventPill(event: DeviceCalendarEvent) {
    val deviceTint = MaterialTheme.colorScheme.tertiary
    val badgeCd = stringResource(R.string.device_cal_event_badge_cd)
    // CalendarContract all-day timestamps encode calendar dates at midnight UTC.
    val zone = if (event.allDay) ZoneOffset.UTC else LocalUserPreferences.current.displayZone()
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val start = event.startAt.atZone(zone)
    val end = event.endAt.atZone(zone)
    val date = start.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val timeLabel = if (event.allDay) {
        "$date · ${stringResource(R.string.event_all_day)}"
    } else {
        val startTime = start.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        val endTime = end.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        if (start.toLocalDate() == end.toLocalDate()) {
            "$date · $startTime–$endTime"
        } else {
            val endDate = end.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
            "$date $startTime – $endDate $endTime"
        }
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawDashedBorder(color = deviceTint, cornerRadiusPx = 16.dp.toPx())
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.PhoneAndroid,
                contentDescription = badgeCd,
                tint = deviceTint,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title.ifBlank { "—" },
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                )
                Text(
                    text = timeLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = stringResource(R.string.device_cal_event_badge),
                modifier = Modifier.padding(start = 8.dp),
                color = deviceTint,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDashedBorder(
    color: Color,
    cornerRadiusPx: Float,
) {
    drawRoundRect(
        color = color,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
        style = Stroke(
            width = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
        ),
    )
}
