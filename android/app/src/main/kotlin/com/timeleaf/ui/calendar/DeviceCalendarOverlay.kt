package com.timeleaf.ui.calendar

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.R
import com.timeleaf.data.devicecal.DeviceCalendarEvent
import com.timeleaf.data.devicecal.DeviceCalendarImporter
import com.timeleaf.data.devicecal.DeviceCalendarPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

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

    init {
        viewModelScope.launch {
            combine(
                preferences.enabledFlow,
                preferences.selectedIdsFlow,
                window,
            ) { enabled, ids, w -> Triple(enabled, ids, w) }
                .collect { (enabled, ids, w) ->
                    importer.invalidate()
                    refresh(enabled, ids, w)
                }
        }
    }

    fun setWindow(w: ClosedRange<Instant>) {
        window.value = w
    }

    private suspend fun refresh(
        enabled: Boolean,
        ids: Set<String>,
        w: ClosedRange<Instant>?,
    ) {
        if (!enabled || ids.isEmpty() || w == null || !importer.hasPermission()) {
            _events.value = emptyList()
            return
        }
        val loaded = withContext(Dispatchers.IO) { importer.loadEvents(w, ids) }
        _events.value = loaded
    }
}

/**
 * Renders the visual overlay layer for device events. Shows a dashed,
 * dimmed TimeTree pill with a phone badge to make the events clearly
 * non-editable.
 */
@Composable
fun DeviceCalendarOverlay(
    window: ClosedRange<Instant>,
    modifier: Modifier = Modifier,
    viewModel: DeviceCalendarOverlayViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    LaunchedEffect(window) { viewModel.setWindow(window) }

    // Force re-evaluation when permission state changes (e.g. on resume).
    var permissionTick by remember { mutableStateOf(0) }
    val granted by produceState(initialValue = hasReadCalendar(context), permissionTick) {
        value = hasReadCalendar(context)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissionTick++ }
    LaunchedEffect(granted) {
        if (granted) viewModel.setWindow(window)
    }
    // Permission request entry point — caller may also request via Settings.
    @Suppress("UNUSED_EXPRESSION") permissionLauncher

    val events by viewModel.events.collectAsState()
    if (events.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        events.forEach { event -> DeviceEventPill(event) }
    }
}

@Composable
fun DeviceEventPill(event: DeviceCalendarEvent) {
    val dimmedGreen = Color(0xFF2F855A).copy(alpha = 0.60f)
    val pillShape = RoundedCornerShape(16.dp)
    val badgeCd = stringResource(R.string.device_cal_event_badge_cd)
    Surface(
        shape = pillShape,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawDashedBorder(color = dimmedGreen, cornerRadiusPx = 16.dp.toPx())
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.PhoneAndroid,
                contentDescription = badgeCd,
                tint = dimmedGreen,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title.ifBlank { "—" },
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = event.startAt.toString(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .height(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.device_cal_event_badge),
                    color = dimmedGreen,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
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

private fun hasReadCalendar(context: android.content.Context): Boolean =
    context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
