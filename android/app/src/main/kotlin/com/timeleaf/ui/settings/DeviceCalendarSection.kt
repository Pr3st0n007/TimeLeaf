package com.timeleaf.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timeleaf.R

/**
 * Settings entry-point for the device-calendar overlay (T-C5). Embedded into
 * [ProfileScreen] to avoid introducing a separate Settings activity for a
 * single feature toggle.
 */
@Composable
fun DeviceCalendarSection(
    viewModel: DeviceCalendarSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshCalendars()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }

    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().background(colors.surface)) {
        // Master toggle row.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = state.enabled, role = Role.Switch, onValueChange = viewModel::setEnabled)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.device_cal_toggle_label),
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(R.string.device_cal_toggle_hint),
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = state.enabled,
                onCheckedChange = null,
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))

        // Permission gate. If missing → rationale + grant button. Once granted,
        // the calendar list below populates automatically.
        if (!state.permissionGranted) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.device_cal_permission_rationale),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { launcher.launch(Manifest.permission.READ_CALENDAR) }) {
                    Text(
                        stringResource(R.string.device_cal_permission_grant),
                        color = colors.primary,
                    )
                }
            }
        } else if (!state.enabled) {
            // Toggle off — calendars hidden; nothing else to render.
            Spacer(modifier = Modifier.height(4.dp))
        } else {
            Text(
                stringResource(R.string.device_cal_list_label),
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
            )
            if (state.calendars.isEmpty()) {
                Text(
                    stringResource(R.string.device_cal_no_calendars),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    state.calendars.forEach { cal ->
                        val selected = state.selectedIds.contains(cal.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = selected, role = Role.Checkbox, onValueChange = { viewModel.toggleCalendar(cal.id, it) })
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Color swatch from the platform calendar.
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (cal.color != 0) Color(cal.color) else colors.primary,
                                    ),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    cal.displayName,
                                    color = colors.onSurface,
                                    fontSize = 14.sp,
                                )
                                if (cal.accountName.isNotBlank() &&
                                    cal.accountName != cal.displayName
                                ) {
                                    Text(
                                        cal.accountName,
                                        color = colors.onSurfaceVariant,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Checkbox(
                                checked = selected,
                                onCheckedChange = null,
                            )
                        }
                    }
                }
            }
        }
    }
}
