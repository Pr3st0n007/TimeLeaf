package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.glance.appwidget.updateAll
import androidx.work.WorkManager
import com.timeleaf.BuildConfig
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.network.LogoutRequest
import com.timeleaf.data.network.NotificationPreferencesDto
import com.timeleaf.data.network.NotificationPushPreferencesDto
import com.timeleaf.data.sync.SyncWorker
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.ui.Screen
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.ui.shared.LocalLogoutNavigationGuard
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.widgets.AgendaWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class LogoutPreparation { READY, CONFIRM_DISCARD }

internal suspend fun prepareLogout(
    syncPendingChanges: suspend () -> Unit,
    hasPendingChanges: suspend () -> Boolean,
): LogoutPreparation {
    try {
        syncPendingChanges()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
    }

    val pending = try {
        hasPendingChanges()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        true
    }
    return if (pending) LogoutPreparation.CONFIRM_DISCARD else LogoutPreparation.READY
}

/** Settings home: navigation only. Every editable value lives on a sub-screen with its own Save. */
@Composable
fun SettingsScreen(navController: NavController, themeMode: ThemeMode) {
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val logoutNavigationGuard = LocalLogoutNavigationGuard.current
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showPendingLogoutDialog by remember { mutableStateOf(false) }
    var logoutInProgress by remember { mutableStateOf(false) }
    var pushPreferences by remember { mutableStateOf(NotificationPushPreferencesDto()) }
    var pushPreferencesLoading by remember { mutableStateOf(true) }
    var pushPreferencesLoaded by remember { mutableStateOf(false) }
    var pushPreferencesSaving by remember { mutableStateOf(false) }
    var pushPreferencesError by remember { mutableStateOf(false) }
    val monthDensity = LocalUserPreferences.current.monthDensity

    val unknownUser = stringResource(R.string.settings_unknown_user)
    val displayName = remember(unknownUser) { SessionStore.displayName(context).ifBlank { unknownUser } }
    val userEmail = remember { SessionStore.email(context).ifBlank { "–" } }
    val isAdmin = remember { SessionStore.isAdmin(context) }
    val syncStartedMessage = stringResource(R.string.settings_sync_started)
    val logoutPendingErrorMessage = stringResource(R.string.settings_sign_out_pending_message)
    val logoutFailedMessage = stringResource(R.string.common_error_generic)
    val notificationSavedMessage = stringResource(R.string.notification_preferences_saved)
    val notificationFailedMessage = stringResource(R.string.notification_preferences_failed)
    val initials = remember(displayName) {
        displayName.trim().split(" ").filter { it.isNotBlank() }
            .take(2).map { it.first().uppercaseChar() }
            .joinToString("").ifBlank { "?" }
    }
    fun setLogoutInProgress(inProgress: Boolean) {
        logoutInProgress = inProgress
        logoutNavigationGuard.setBlocked(inProgress)
    }
    BackHandler(enabled = logoutInProgress) {}
    DisposableEffect(logoutNavigationGuard) {
        onDispose { logoutNavigationGuard.setBlocked(false) }
    }
    val navigate = { route: String ->
        logoutNavigationGuard.requestNavigation {
            unsavedChangesGuard.requestLeave { navController.navigate(route) }
        }
    }
    fun loadPushPreferences() {
        pushPreferencesLoading = true
        scope.launch {
            val response = try {
                withContext(Dispatchers.IO) { context.uiDeps().api().getNotificationPreferences() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (response?.error == null && response?.data != null) {
                pushPreferences = response.data.push
                pushPreferencesLoaded = true
                pushPreferencesError = false
            } else {
                pushPreferencesError = true
            }
            pushPreferencesLoading = false
        }
    }
    LaunchedEffect(context) { loadPushPreferences() }

    fun savePushPreferences(updated: NotificationPushPreferencesDto) {
        val previous = pushPreferences
        pushPreferences = updated
        pushPreferencesSaving = true
        pushPreferencesError = false
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    context.uiDeps().api().saveNotificationPreferences(NotificationPreferencesDto(updated))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (saved?.error == null && saved?.data != null) {
                pushPreferences = saved.data.push
                snackbarHost.showSnackbar(notificationSavedMessage)
            } else {
                pushPreferences = previous
                pushPreferencesError = true
                snackbarHost.showSnackbar(notificationFailedMessage)
            }
            pushPreferencesSaving = false
        }
    }

    val completeLogout: suspend () -> Unit = {
        val refreshToken = SessionStore.refreshToken(context)
        ConflictSessionBoundary.invalidate()
        context.uiDeps().foregroundSync().stop()
        context.uiDeps().syncRepository().cancelSync()
        if (refreshToken != null) {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.uiDeps().api().logout(LogoutRequest(refreshToken))
                }
            }
        }
        context.uiDeps().syncRepository().resetLocalStateForEnvironmentSwitch()
        SessionStore.clear(context)
        try {
            AgendaWidget().updateAll(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
        navController.navigate(Screen.Login.route) {
            popUpTo(0) { inclusive = true }
        }
    }

    Scaffold(
        topBar = { CompactTopAppBar(title = { Text(stringResource(R.string.nav_settings)) }) },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { paddingValues ->
        Column(
            modifier = Modifier.fillMaxSize().padding(paddingValues).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        Text(initials, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(displayName, style = MaterialTheme.typography.titleLarge)
                    Text(userEmail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_account)) {
                SettingsNavRow(
                    icon = Icons.Default.Person,
                    title = stringResource(R.string.settings_profile),
                    subtitle = stringResource(R.string.settings_profile_subtitle),
                    onClick = { navigate(Screen.Profile.route) },
                    enabled = !logoutInProgress,
                )
                SettingsNavRow(
                    icon = Icons.Default.Palette,
                    title = stringResource(R.string.settings_appearance),
                    subtitle = stringResource(R.string.settings_appearance_subtitle, stringResource(themeMode.labelRes()), stringResource(monthDensity.labelRes())),
                    onClick = { navigate(Screen.Appearance.route) },
                    enabled = !logoutInProgress,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_sharing)) {
                SettingsNavRow(
                    icon = Icons.Default.CalendarMonth,
                    title = stringResource(R.string.settings_manage_calendars),
                    subtitle = stringResource(R.string.settings_calendars_subtitle),
                    onClick = { navigate(Screen.Calendars.route) },
                    enabled = !logoutInProgress,
                )
                SettingsNavRow(
                    icon = Icons.Default.Groups,
                    title = stringResource(R.string.settings_people_groups),
                    subtitle = stringResource(R.string.settings_people_groups_subtitle),
                    onClick = { navigate(Screen.People.route) },
                    enabled = !logoutInProgress,
                )
            }

            SettingsSection(title = stringResource(R.string.notification_preferences_title)) {
                Text(
                    stringResource(R.string.notification_preferences_description),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (pushPreferencesLoading) {
                    Text(
                        stringResource(R.string.reminder_refresh),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else if (pushPreferencesLoaded) {
                    NotificationPreferenceRow(stringResource(R.string.notification_category_new_events), pushPreferences.newEvent, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(newEvent = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_event_changes), pushPreferences.eventUpdate, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(eventUpdate = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_calendar_invites), pushPreferences.calendarInvite, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(calendarInvite = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_reminders), pushPreferences.reminder, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(reminder = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_task_assignments), pushPreferences.taskAssignment, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(taskAssignment = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_event_activity), pushPreferences.eventActivity, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(eventActivity = it))
                    }
                    NotificationPreferenceRow(stringResource(R.string.notification_category_membership), pushPreferences.calendarMembership, pushPreferencesSaving) {
                        savePushPreferences(pushPreferences.copy(calendarMembership = it))
                    }
                } else {
                    Text(
                        stringResource(R.string.notification_preferences_error),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = ::loadPushPreferences, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.reminder_refresh))
                    }
                }
                if (pushPreferencesError && pushPreferencesLoaded) {
                    Text(
                        stringResource(R.string.notification_preferences_error),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (isAdmin) {
                SettingsSection(title = stringResource(R.string.settings_section_server)) {
                    SettingsNavRow(
                        icon = Icons.Default.AdminPanelSettings,
                        title = stringResource(R.string.admin_title),
                        subtitle = stringResource(R.string.settings_admin_subtitle),
                        onClick = { navigate(Screen.Admin.route) },
                        enabled = !logoutInProgress,
                    )
                }

            }

            SettingsSection(title = stringResource(R.string.settings_section_data)) {
                SettingsNavRow(
                    icon = Icons.Default.Sync,
                    title = stringResource(R.string.settings_sync_now),
                    subtitle = stringResource(R.string.settings_sync_now_subtitle),
                    enabled = !logoutInProgress,
                    onClick = {
                        WorkManager.getInstance(context).enqueue(SyncWorker.forceRequest())
                        scope.launch { snackbarHost.showSnackbar(syncStartedMessage) }
                    },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_about)) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.settings_version), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

            }

            OutlinedButton(
                onClick = { showLogoutDialog = true },
                enabled = !logoutInProgress,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.settings_sign_out))
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(stringResource(R.string.settings_sign_out)) },
            text = { Text(stringResource(R.string.settings_sign_out_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        setLogoutInProgress(true)
                        scope.launch {
                            try {
                                val preparation = withContext(Dispatchers.IO) {
                                    val deps = context.uiDeps()
                                    prepareLogout(
                                        syncPendingChanges = {
                                            deps.mutationQueue().flush()
                                            deps.subtaskRepository().flushPendingChanges()
                                        },
                                        hasPendingChanges = {
                                            deps.mutationQueue().hasPendingChanges() ||
                                                deps.subtaskRepository().hasPendingChanges()
                                        },
                                    )
                                }
                                if (preparation == LogoutPreparation.CONFIRM_DISCARD) {
                                    showPendingLogoutDialog = true
                                    setLogoutInProgress(false)
                                    logoutNavigationGuard.setBlocked(true)
                                } else {
                                    completeLogout()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                setLogoutInProgress(false)
                                snackbarHost.showSnackbar(logoutFailedMessage)
                            }
                        }
                    }
                ) { Text(stringResource(R.string.settings_sign_out)) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) { Text(stringResource(R.string.event_cancel)) }
            },
        )
    }

    if (showPendingLogoutDialog) {
        AlertDialog(
            onDismissRequest = {
                showPendingLogoutDialog = false
                logoutNavigationGuard.setBlocked(false)
            },
            title = { Text(stringResource(R.string.settings_sign_out_pending_title)) },
            text = { Text(logoutPendingErrorMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPendingLogoutDialog = false
                        setLogoutInProgress(true)
                        scope.launch {
                            try {
                                completeLogout()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                setLogoutInProgress(false)
                                snackbarHost.showSnackbar(logoutFailedMessage)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.settings_sign_out_discard)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPendingLogoutDialog = false
                    logoutNavigationGuard.setBlocked(false)
                }) {
                    Text(stringResource(R.string.event_cancel))
                }
            },
        )
    }
}

@Composable
private fun NotificationPreferenceRow(
    label: String,
    checked: Boolean,
    saving: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = !saving,
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = label },
        )
    }
}
