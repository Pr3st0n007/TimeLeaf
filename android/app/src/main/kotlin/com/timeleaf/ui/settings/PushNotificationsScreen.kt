package com.timeleaf.ui.settings

import android.app.Activity
import android.app.AlarmManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.network.NotificationPreferencesDto
import com.timeleaf.data.network.NotificationPushPreferencesDto
import com.timeleaf.push.PushRegistration
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

private const val PUSH_PREFERENCES_TIMEOUT_MS = 4_500L

@Composable
fun PushNotificationsScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val guard = LocalUnsavedChangesGuard.current
    val api = remember(context) { context.uiDeps().api() }
    val runner = rememberOperationRunner {
        resources.getString(R.string.notification_preferences_error)
    }

    var baseline by remember { mutableStateOf<NotificationPushPreferencesDto?>(null) }
    var draft by remember { mutableStateOf<NotificationPushPreferencesDto?>(null) }

    suspend fun readPreferences(): NotificationPushPreferencesDto {
        val response = withTimeout(PUSH_PREFERENCES_TIMEOUT_MS.milliseconds) {
            withContext(Dispatchers.IO) { api.getNotificationPreferences() }
        }
        return response.data?.push
            ?: throw IllegalStateException(response.error?.message ?: "Notification preferences unavailable")
    }

    fun load() = runner.run(retry = ::load) {
        val loaded = readPreferences()
        baseline = loaded
        draft = draft?.takeIf { current -> baseline != null && current != baseline } ?: loaded
    }

    LaunchedEffect(api) { load() }

    val isDirty = baseline != null && draft != null && draft != baseline

    fun discard() {
        draft = baseline
        runner.clearStatus()
    }

    fun save(): Boolean {
        val current = draft ?: return false
        if (!isDirty || runner.busy) return false
        runner.run(
            successMessage = resources.getString(R.string.notification_preferences_saved),
            retry = { save() },
            tag = OperationRunner.SAVE_TAG,
        ) {
            val response = withTimeout(PUSH_PREFERENCES_TIMEOUT_MS.milliseconds) {
                withContext(Dispatchers.IO) {
                    api.saveNotificationPreferences(NotificationPreferencesDto(current))
                }
            }
            val saved = response.data?.push
                ?: throw IllegalStateException(
                    response.error?.message ?: resources.getString(R.string.notification_preferences_failed),
                )
            baseline = saved
            draft = saved
        }
        return true
    }

    val guardSaving = runner.isSaving
    val guardFailed = runner.lastFailed
    SideEffect {
        guard.register(
            isDirty = isDirty,
            saving = guardSaving,
            discard = ::discard,
            save = ::save,
            failed = guardFailed,
            leaveWhenDone = true,
        )
    }
    DisposableEffect(guard) { onDispose { guard.unregister() } }

    SettingsScaffold(
        title = stringResource(R.string.notification_preferences_title),
        onBack = { guard.requestLeave { navController.popBackStack() } },
        bottomBar = { SettingsSaveBar(isDirty = isDirty, saving = runner.isSaving, onSave = { save() }, onDiscard = ::discard) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (runner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LeavePendingBanner(guard, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            SettingsStatusBanner(runner.status, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))

            DeviceNotificationSection()

            draft?.let { preferences ->
                SettingsSection(
                    title = stringResource(R.string.notification_preferences_categories),
                    description = stringResource(R.string.notification_preferences_description),
                ) {
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_new_events),
                        checked = preferences.newEvent,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(newEvent = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_event_changes),
                        checked = preferences.eventUpdate,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(eventUpdate = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_calendar_invites),
                        checked = preferences.calendarInvite,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(calendarInvite = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_reminders),
                        checked = preferences.reminder,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(reminder = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_task_assignments),
                        checked = preferences.taskAssignment,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(taskAssignment = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_event_activity),
                        checked = preferences.eventActivity,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(eventActivity = it) },
                    )
                    PushPreferenceSwitch(
                        title = stringResource(R.string.notification_category_membership),
                        checked = preferences.calendarMembership,
                        enabled = !runner.busy,
                        onCheckedChange = { draft = preferences.copy(calendarMembership = it) },
                    )
                }
            }
        }
    }
}

/**
 * Explains why notifications may not arrive on this device and links to the
 * system setting that fixes it. Refreshes when the user returns from Settings.
 */
@Composable
private fun DeviceNotificationSection() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pushRegistration = remember(context) { context.uiDeps().pushRegistration() }
    val pushStatus by pushRegistration.statusFlow.collectAsState()
    var notificationsEnabled by remember { mutableStateOf(areNotificationsEnabled(context)) }
    var exactAlarmsAllowed by remember { mutableStateOf(areExactAlarmsAllowed(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = areNotificationsEnabled(context)
                exactAlarmsAllowed = areExactAlarmsAllowed(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsSection(title = stringResource(R.string.notification_device_section)) {
        DeviceStatusText(
            text = stringResource(
                if (notificationsEnabled) R.string.notification_device_enabled
                else R.string.notification_device_disabled,
            ),
            warning = !notificationsEnabled,
        )
        TextButton(
            onClick = {
                openSystemSettings(
                    context,
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        ) { Text(stringResource(R.string.notification_device_open_settings)) }

        if (!exactAlarmsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            DeviceStatusText(stringResource(R.string.notification_device_exact_alarm), warning = true)
            TextButton(
                onClick = {
                    openSystemSettings(
                        context,
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            "package:${context.packageName}".toUri(),
                        ),
                    )
                },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.notification_device_allow_exact_alarm)) }
        }

        if (pushStatus == PushRegistration.Status.NoDistributor) {
            DeviceStatusText(stringResource(R.string.notification_device_no_push_service), warning = true)
            val activity = remember(context) { context.findActivity() }
            if (activity != null) {
                TextButton(
                    onClick = { runCatching { pushRegistration.pickDistributor(activity) } },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) { Text(stringResource(R.string.notification_device_choose_push_service)) }
            }
        }
    }
}

@Composable
private fun DeviceStatusText(text: String, warning: Boolean) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun areNotificationsEnabled(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun areExactAlarmsAllowed(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    return alarmManager.canScheduleExactAlarms()
}

private fun openSystemSettings(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull()

@Composable
private fun PushPreferenceSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsSwitchRow(
        title = title,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
    )
}
