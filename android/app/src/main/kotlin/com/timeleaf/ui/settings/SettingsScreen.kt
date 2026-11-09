package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.work.WorkManager
import com.timeleaf.BuildConfig
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.network.LogoutRequest
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.widgets.MonthCalendarWidget
import com.timeleaf.data.sync.SyncWorker
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.util.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showDensityDialog by remember { mutableStateOf(false) }
    val preferences = remember(context) { UserPreferencesRepository(context.applicationContext) }
    val monthDensity = LocalUserPreferences.current.monthDensity
    var showPeopleManagement by remember { mutableStateOf(false) }

    val unknownUser = stringResource(R.string.settings_unknown_user)
    val displayName = remember(unknownUser) { SessionStore.displayName(context).ifBlank { unknownUser } }
    val userEmail = remember { SessionStore.email(context).ifBlank { "–" } }
    val isAdmin = remember { SessionStore.isAdmin(context) }
    val languageLabel = stringResource(
        LANGUAGE_OPTIONS.firstOrNull { it.first == AppLanguage.current(context) }?.second ?: R.string.profile_language_system
    )
    val syncStartedMessage = stringResource(R.string.settings_sync_started)
    val initials = remember(displayName) {
        displayName.trim().split(" ").filter { it.isNotBlank() }
            .take(2).map { it.first().uppercaseChar() }
            .joinToString("").ifBlank { "?" }
    }

    Scaffold(
        topBar = { CompactTopAppBar(title = { Text(stringResource(R.string.nav_settings)) }) },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
        ) {
            // Profile header
            Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                            Text(
                                initials,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(displayName, style = MaterialTheme.typography.titleLarge)
                        Text(
                            userEmail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            SettingsSection(title = stringResource(R.string.settings_section_account)) {
                SettingsItem(
                    icon = Icons.Default.Person,
                    title = stringResource(R.string.settings_profile),
                    subtitle = stringResource(R.string.settings_profile_subtitle),
                    onClick = { unsavedChangesGuard.requestLeave { navController.navigate(Screen.Profile.route) } },
                )
                SettingsItem(
                    icon = Icons.Default.Groups,
                    title = stringResource(R.string.settings_people_groups),
                    subtitle = stringResource(R.string.settings_people_groups_subtitle),
                    onClick = { showPeopleManagement = true },
                )
                if (isAdmin) {
                    SettingsItem(
                        icon = Icons.Default.AdminPanelSettings,
                        title = stringResource(R.string.admin_title),
                        subtitle = stringResource(R.string.settings_admin_subtitle),
                        onClick = { unsavedChangesGuard.requestLeave { navController.navigate(Screen.Admin.route) } },
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_calendars)) {
                SettingsItem(
                    icon = Icons.Default.CalendarMonth,
                    title = stringResource(R.string.settings_manage_calendars),
                    subtitle = stringResource(R.string.settings_manage_calendars_subtitle),
                    onClick = { unsavedChangesGuard.requestLeave { navController.navigate(Screen.Calendars.route) } },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_app)) {
                SettingsItem(
                    icon = Icons.Default.DarkMode,
                    title = stringResource(R.string.settings_theme),
                    subtitle = stringResource(themeMode.labelRes()),
                    onClick = { showThemeDialog = true },
                )
                SettingsItem(
                    icon = Icons.Default.Language,
                    title = stringResource(R.string.profile_language),
                    subtitle = languageLabel,
                    onClick = { unsavedChangesGuard.requestLeave { navController.navigate(Screen.Profile.route) } },
                )
                SettingsItem(
                    icon = Icons.Default.CalendarViewMonth,
                    title = stringResource(R.string.settings_month_density),
                    subtitle = stringResource(R.string.settings_month_density_subtitle, monthDensity.label),
                    onClick = { showDensityDialog = true },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_advanced)) {
                SettingsItem(
                    icon = Icons.Default.Sync,
                    title = stringResource(R.string.settings_sync_now),
                    subtitle = stringResource(R.string.settings_sync_now_subtitle),
                    onClick = {
                        WorkManager.getInstance(context).enqueue(
                            SyncWorker.forceRequest()
                        )
                        scope.launch { snackbarHost.showSnackbar(syncStartedMessage) }
                    },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_about)) {
                SettingsItem(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_version),
                    subtitle = stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    onClick = {},
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = { showLogoutDialog = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.settings_sign_out))
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    if (showPeopleManagement) {
        PeopleManagementDialog(onOpenCalendar = { id -> showPeopleManagement = false; navController.navigate("calendar_detail/$id") }, onDismiss = { showPeopleManagement = false })
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.settings_theme)) },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .selectable(selected = themeMode == mode, role = Role.RadioButton, onClick = {
                                    onThemeModeChange(mode)
                                    showThemeDialog = false
                                })
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(mode.labelRes()))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text(stringResource(R.string.common_close)) }
            },
        )
    }

    if (showDensityDialog) {
        AlertDialog(
            onDismissRequest = { showDensityDialog = false },
            title = { Text(stringResource(R.string.settings_month_density)) },
            text = {
                Column {
                    MonthDensity.entries.forEach { density ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected = monthDensity == density, role = Role.RadioButton, onClick = {
                                    showDensityDialog = false
                                    scope.launch {
                                        preferences.setMonthDensity(density)
                                        withContext(Dispatchers.IO) {
                                            MonthCalendarWidget.refreshAll(context, fetch = false)
                                        }
                                    }
                                }),
                        ) {
                            RadioButton(selected = monthDensity == density, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(density.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDensityDialog = false }) { Text(stringResource(R.string.common_close)) } },
        )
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
                        scope.launch {
                            context.uiDeps().foregroundSync().stop()
                            context.uiDeps().syncRepository().cancelSync()
                            // Best-effort server-side revocation of the refresh token.
                            val refreshToken = SessionStore.refreshToken(context)
                            if (refreshToken != null) {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        context.uiDeps().api().logout(LogoutRequest(refreshToken))
                                    }
                                }
                            }
                            SessionStore.clear(context)
                            navController.navigate(Screen.Login.route) {
                                popUpTo(0) { inclusive = true }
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
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Column { content() }
    }
}

@Composable
private fun SettingsItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}
