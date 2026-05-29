package com.timeleaf.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.timeleaf.R
import com.timeleaf.push.PushRegistration
import com.timeleaf.push.PushStatusViewModel
import com.timeleaf.ui.auth.BiometricAvailability

private val TimeTreeGreen = Color(0xFF2F855A)
private val ScreenBg = Color(0xFF1F2731)
private val RowBg = Color(0xFF2A333E)
private val Divider = Color(0xFF1A222C)
private val TextPrimary = Color(0xFFE6ECF1)
private val TextSecondary = Color(0xFF9AA7B4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    navController: NavController,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val prefs by viewModel.state.collectAsState()
    val avatarStatus by viewModel.avatarStatus.collectAsState()

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onAvatarPicked(uri)
    }

    Scaffold(
        containerColor = ScreenBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.profile_title), color = TextPrimary)
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null, tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ScreenBg),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            AvatarHeader(
                avatarUrl = prefs.avatarUrl,
                displayName = prefs.displayName,
                uploading = avatarStatus is AvatarStatus.Uploading,
                error = (avatarStatus as? AvatarStatus.Failed)?.message,
                onPick = {
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            )

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.profile_section_format))

            SettingsRow(
                icon = Icons.Filled.DateRange,
                label = stringResource(R.string.profile_date_format),
                value = dateFormatLabel(prefs.dateFormat),
                options = DATE_FORMAT_OPTIONS,
                onSelected = viewModel::setDateFormat,
            )
            SettingsRow(
                icon = Icons.Filled.Schedule,
                label = stringResource(R.string.profile_time_format),
                value = timeFormatLabel(prefs.timeFormat),
                options = TIME_FORMAT_OPTIONS,
                onSelected = viewModel::setTimeFormat,
            )
            SettingsRow(
                icon = Icons.Filled.CalendarMonth,
                label = stringResource(R.string.profile_week_start),
                value = weekStartLabel(prefs.weekStart),
                options = WEEK_START_OPTIONS.map { it.key.toString() to it.label },
                onSelected = { key -> viewModel.setWeekStart(key.toInt()) },
            )

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.profile_section_push))
            PushStatusSection()

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.profile_section_security))
            BiometricToggleRow(
                enabled = viewModel.biometricEnabled.collectAsState().value,
                onToggle = viewModel::setBiometricEnabled,
            )

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.device_cal_section))
            DeviceCalendarSection()
        }
    }
}

@Composable
private fun AvatarHeader(
    avatarUrl: String?,
    displayName: String?,
    uploading: Boolean,
    error: String?,
    onPick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .border(2.dp, TimeTreeGreen, CircleShape)
                .background(RowBg)
                .clickable(onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUrl != null) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = stringResource(R.string.profile_avatar_cd),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(56.dp),
                )
            }
            if (uploading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x99000000), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(TimeTreeGreen)
                    .align(Alignment.BottomEnd),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            displayName ?: stringResource(R.string.profile_no_name),
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (error != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        color = TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(RowBg)
                .clickable { expanded = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TimeTreeGreen.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = TimeTreeGreen, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                label,
                color = TextPrimary,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
            )
            Text(value, color = TextSecondary, fontSize = 14.sp)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Divider))
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelected(key)
                    },
                )
            }
        }
    }
}

// --- Option tables -------------------------------------------------------

private val DATE_FORMAT_OPTIONS = listOf(
    "eu_dot" to "dd.MM.yyyy",
    "us_slash" to "MM/dd/yyyy",
    "iso" to "yyyy-MM-dd",
)

private val TIME_FORMAT_OPTIONS = listOf(
    "h24" to "24h",
    "h12" to "12h",
)

private data class WeekStartOption(val key: Int, val label: String)

private val WEEK_START_OPTIONS = listOf(
    WeekStartOption(1, "Montag"),
    WeekStartOption(0, "Sonntag"),
    WeekStartOption(6, "Samstag"),
)

@Composable
private fun dateFormatLabel(value: String): String = when (value) {
    "eu_dot" -> "dd.MM.yyyy"
    "us_slash" -> "MM/dd/yyyy"
    "iso" -> "yyyy-MM-dd"
    "eu_slash" -> "dd/MM/yyyy"
    "long" -> "EEE, d. MMM yyyy"
    else -> stringResource(R.string.profile_value_auto)
}

@Composable
private fun timeFormatLabel(value: String): String = when (value) {
    "h24" -> "24h"
    "h12" -> "12h"
    else -> stringResource(R.string.profile_value_auto)
}

@Composable
private fun weekStartLabel(value: Int): String = when (value) {
    0 -> stringResource(R.string.profile_weekstart_sunday)
    6 -> stringResource(R.string.profile_weekstart_saturday)
    else -> stringResource(R.string.profile_weekstart_monday)
}

@Composable
private fun PushStatusSection(
    viewModel: PushStatusViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val status by viewModel.status.collectAsState()
    val statusLine = when (val s = status) {
        is PushRegistration.Status.Registered -> stringResource(R.string.push_status_registered, s.distributor)
        PushRegistration.Status.Picking -> stringResource(R.string.push_status_picking)
        PushRegistration.Status.NoDistributor -> stringResource(R.string.push_status_no_distributor)
        PushRegistration.Status.Unregistered -> stringResource(R.string.push_status_unregistered)
        is PushRegistration.Status.Failed -> stringResource(R.string.push_status_failed, s.reason)
    }
    Column(modifier = Modifier.background(RowBg).fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TimeTreeGreen.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Notifications, contentDescription = null, tint = TimeTreeGreen, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.push_status_label), color = TextSecondary, fontSize = 12.sp)
                Text(statusLine, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (status is PushRegistration.Status.NoDistributor) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                stringResource(R.string.push_no_distributor_hint),
                color = TextSecondary,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/io.heckel.ntfy/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }) {
                Text(stringResource(R.string.push_action_install_ntfy), color = TimeTreeGreen)
            }
        } else {
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status !is PushRegistration.Status.Registered) {
                    TextButton(onClick = { (context as? Activity)?.let(viewModel::register) }) {
                        Text(stringResource(R.string.push_action_register), color = TimeTreeGreen)
                    }
                }
                TextButton(onClick = { (context as? Activity)?.let(viewModel::changeDistributor) }) {
                    Text(stringResource(R.string.push_action_change_distributor), color = TimeTreeGreen)
                }
            }
        }
    }
}

/**
 * Toggle row for the "App mit Biometrie schützen" setting (T-C6).
 *
 * On enable we first probe [BiometricAvailability]; if neither biometrics nor
 * a device credential (PIN / pattern / password) are usable we surface a Toast
 * and leave the switch off. Disabling is always allowed.
 */
@Composable
private fun BiometricToggleRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RowBg)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TimeTreeGreen.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = TimeTreeGreen,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.biometric_setting_label),
                color = TextPrimary,
                fontSize = 15.sp,
            )
            Text(
                stringResource(R.string.biometric_setting_hint),
                color = TextSecondary,
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = { wanted ->
                if (!wanted) {
                    onToggle(false)
                    return@Switch
                }
                when (BiometricAvailability.canAuthenticate(context)) {
                    BiometricAvailability.Availability.Available -> onToggle(true)
                    BiometricAvailability.Availability.NoneEnrolled -> Toast.makeText(
                        context,
                        context.getString(R.string.biometric_unavailable_none_enrolled),
                        Toast.LENGTH_LONG,
                    ).show()
                    BiometricAvailability.Availability.Unsupported,
                    is BiometricAvailability.Availability.Unknown -> Toast.makeText(
                        context,
                        context.getString(R.string.biometric_unavailable_unsupported),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = TimeTreeGreen,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Divider,
            ),
        )
    }
}
