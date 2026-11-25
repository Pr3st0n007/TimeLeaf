package com.timeleaf.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.widgets.MonthCalendarWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

// Leave time for the guard's Compose update to surface the result within the five-second UX bound.
private const val APPEARANCE_OPERATION_TIMEOUT_MS = 4_500L

private class AppearanceOperationTimeoutException(
    val densityPersisted: Boolean,
    cause: Throwable,
) : RuntimeException(cause)

private class AppearanceWidgetRefreshException(cause: Throwable) : RuntimeException(cause)

internal fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

internal fun MonthDensity.labelRes(): Int = when (this) {
    MonthDensity.STANDARD -> R.string.settings_density_standard
    MonthDensity.COMPACT -> R.string.settings_density_compact
}

/**
 * Theme and month density. The theme previews app-wide while editing (via
 * [onThemeModeChange]) but is only persisted on Save; leaving without saving
 * restores the saved theme.
 */
@Composable
fun AppearanceScreen(
    navController: NavController,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    preferences: UserPreferencesRepository = rememberUserPreferencesRepository(),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val guard = LocalUnsavedChangesGuard.current
    val runner = rememberOperationRunner { failure ->
        when (failure) {
            is AppearanceOperationTimeoutException -> resources.getString(
                if (failure.densityPersisted) R.string.settings_appearance_widget_refresh_failed
                else R.string.settings_appearance_save_timeout,
            )
            is AppearanceWidgetRefreshException -> resources.getString(R.string.settings_appearance_widget_refresh_failed)
            else -> null
        }
    }
    val persistedDensity = LocalUserPreferences.current.monthDensity

    var savedTheme by remember { mutableStateOf(SessionStore.themeMode(context)) }
    var densityBaseline by remember { mutableStateOf(persistedDensity) }
    var densityDraft by remember { mutableStateOf(persistedDensity) }
    LaunchedEffect(persistedDensity) {
        if (densityDraft == densityBaseline) densityDraft = persistedDensity
        densityBaseline = persistedDensity
    }

    val isDirty = themeMode != savedTheme || densityDraft != densityBaseline

    fun discard() {
        onThemeModeChange(savedTheme)
        densityDraft = densityBaseline
    }

    fun refreshWidgets() {
        runner.run(
            successMessage = resources.getString(R.string.settings_saved),
            retry = ::refreshWidgets,
            tag = OperationRunner.SAVE_TAG,
        ) {
            try {
                withTimeout(APPEARANCE_OPERATION_TIMEOUT_MS.milliseconds) {
                    withContext(Dispatchers.IO) { MonthCalendarWidget.refreshAll(context, fetch = false) }
                }
            } catch (timeout: TimeoutCancellationException) {
                throw AppearanceWidgetRefreshException(timeout)
            }
        }
    }

    fun save(): Boolean {
        if (!isDirty) return false
        val density = densityDraft
        var widgetRefreshStarted = false
        fun retry() {
            if (widgetRefreshStarted) refreshWidgets() else save()
        }
        runner.run(
            successMessage = resources.getString(R.string.settings_saved),
            retry = ::retry,
            tag = OperationRunner.SAVE_TAG,
        ) {
            try {
                withTimeout(APPEARANCE_OPERATION_TIMEOUT_MS.milliseconds) {
                    SessionStore.setThemeMode(context, themeMode)
                    savedTheme = themeMode
                    if (density != densityBaseline) {
                        preferences.setMonthDensity(density)
                        densityBaseline = density
                        widgetRefreshStarted = true
                        withContext(Dispatchers.IO) { MonthCalendarWidget.refreshAll(context, fetch = false) }
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                throw AppearanceOperationTimeoutException(widgetRefreshStarted, timeout)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (widgetRefreshStarted) throw AppearanceWidgetRefreshException(failure)
                throw failure
            }
        }
        return true
    }

    val guardSaving = runner.busy
    val guardFailed = runner.lastFailed
    SideEffect {
        guard.register(isDirty = isDirty, saving = guardSaving, discard = ::discard, save = ::save, failed = guardFailed, leaveWhenDone = true)
    }
    // Leaving without saving must not keep an unsaved theme preview active.
    DisposableEffect(guard) {
        onDispose {
            if (themeMode != savedTheme) onThemeModeChange(savedTheme)
            guard.unregister()
        }
    }

    SettingsScaffold(
        title = stringResource(R.string.settings_appearance),
        onBack = { guard.requestLeave { navController.popBackStack() } },
        bottomBar = { SettingsSaveBar(isDirty = isDirty, saving = runner.busy, onSave = { save() }, onDiscard = ::discard) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LeavePendingBanner(guard, Modifier.padding(horizontal = 12.dp))
            SettingsStatusBanner(runner.status, Modifier.padding(horizontal = 12.dp))

            SettingsSection(
                title = stringResource(R.string.settings_theme),
                description = stringResource(R.string.settings_theme_preview_hint),
            ) {
                ThemeMode.entries.forEach { mode ->
                    ChoiceRow(
                        label = stringResource(mode.labelRes()),
                        selected = themeMode == mode,
                        enabled = !runner.busy,
                        onClick = { onThemeModeChange(mode) },
                    )
                }
            }

            SettingsSection(
                title = stringResource(R.string.settings_month_density),
                description = stringResource(R.string.settings_month_density_hint),
            ) {
                MonthDensity.entries.forEach { density ->
                    ChoiceRow(
                        label = stringResource(density.labelRes()),
                        selected = densityDraft == density,
                        enabled = !runner.busy,
                        onClick = { densityDraft = density },
                        trailing = { DensityPreview(density) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberUserPreferencesRepository(): UserPreferencesRepository {
    val context = LocalContext.current
    return remember(context) { UserPreferencesRepository(context.applicationContext) }
}

@Composable
private fun ChoiceRow(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Miniature month cell showing how many event rows fit at this density. */
@Composable
private fun DensityPreview(density: MonthDensity) {
    val rows = if (density == MonthDensity.COMPACT) 4 else 3
    val rowHeight = if (density == MonthDensity.COMPACT) 4.dp else 6.dp
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.size(width = 44.dp, height = 40.dp).padding(5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(rows) {
                Box(
                    Modifier.fillMaxWidth().height(rowHeight)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), MaterialTheme.shapes.extraSmall),
                )
            }
        }
    }
}
