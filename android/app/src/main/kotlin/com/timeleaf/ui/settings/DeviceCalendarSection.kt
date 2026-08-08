package com.timeleaf.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.timeleaf.R

private val TimeTreeGreenLocal = Color(0xFF2F855A)
private val RowBgLocal = Color(0xFF2A333E)
private val DividerLocal = Color(0xFF1A222C)
private val TextPrimaryLocal = Color(0xFFE6ECF1)
private val TextSecondaryLocal = Color(0xFF9AA7B4)

/**
 * Settings entry-point for the device-calendar overlay (T-C5). Embedded into
 * [ProfileScreen] to avoid introducing a separate Settings activity for a
 * single feature toggle.
 */
@Composable
fun DeviceCalendarSection(
    viewModel: DeviceCalendarSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }

    Column(modifier = Modifier.fillMaxWidth().background(RowBgLocal)) {
        // Master toggle row.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TimeTreeGreenLocal.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    tint = TimeTreeGreenLocal,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.device_cal_toggle_label),
                    color = TextPrimaryLocal,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(R.string.device_cal_toggle_hint),
                    color = TextSecondaryLocal,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = state.enabled,
                onCheckedChange = { viewModel.setEnabled(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TimeTreeGreenLocal,
                ),
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerLocal))

        // Permission gate. If missing → rationale + grant button. Once granted,
        // the calendar list below populates automatically.
        if (!state.permissionGranted) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.device_cal_permission_rationale),
                    color = TextSecondaryLocal,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { launcher.launch(Manifest.permission.READ_CALENDAR) }) {
                    Text(
                        stringResource(R.string.device_cal_permission_grant),
                        color = TimeTreeGreenLocal,
                    )
                }
            }
        } else if (!state.enabled) {
            // Toggle off — calendars hidden; nothing else to render.
            Spacer(modifier = Modifier.height(4.dp))
        } else {
            Text(
                stringResource(R.string.device_cal_list_label).uppercase(),
                color = TextSecondaryLocal,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
            )
            if (state.calendars.isEmpty()) {
                Text(
                    stringResource(R.string.device_cal_no_calendars),
                    color = TextSecondaryLocal,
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
                                .clickable { viewModel.toggleCalendar(cal.id, !selected) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Color swatch from the platform calendar.
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (cal.color != 0) Color(cal.color) else TimeTreeGreenLocal,
                                    ),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    cal.displayName,
                                    color = TextPrimaryLocal,
                                    fontSize = 14.sp,
                                )
                                if (cal.accountName.isNotBlank() &&
                                    cal.accountName != cal.displayName
                                ) {
                                    Text(
                                        cal.accountName,
                                        color = TextSecondaryLocal,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Checkbox(
                                checked = selected,
                                onCheckedChange = { viewModel.toggleCalendar(cal.id, it) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = TimeTreeGreenLocal,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
