package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.network.NotificationPreferencesDto
import com.timeleaf.data.network.NotificationPushPreferencesDto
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

    SideEffect {
        guard.register(
            isDirty = isDirty,
            saving = runner.isSaving,
            discard = ::discard,
            save = ::save,
            failed = runner.lastFailed,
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
