package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.R
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.ReminderSubscriptionDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.util.userFacingErrorResource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class ReminderSettingsState(
    val loading: Boolean = true,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val error: Int? = null,
    val defaultEnabled: Boolean = false,
    val personalEnabled: Boolean = false,
    val mode: String = "inherit",
    val days: String = "1",
    val time: String = "09:00",
    val repeatMinutes: Int? = null,
)

@HiltViewModel
class ReminderSettingsViewModel @Inject constructor(private val api: TimeLeafApi) : ViewModel() {
    private val mutableState = MutableStateFlow(ReminderSettingsState())
    val state = mutableState.asStateFlow()

    fun change(value: ReminderSettingsState) { mutableState.value = value.copy(error = null) }

    fun load(calendarId: String?, eventId: String?) {
        viewModelScope.launch {
            mutableState.value = ReminderSettingsState()
            try {
                if (eventId != null) {
                    val preference = requireData(api.getEventCalendarReminder(eventId))
                    mutableState.value = ReminderSettingsState(loading = false, loaded = true, mode = preference.mode,
                        days = preference.daysBefore.toString(), time = preference.timeOfDay, repeatMinutes = preference.repeatMinutes)
                } else if (calendarId != null) {
                    val settings = requireData(api.getCalendarReminders(calendarId))
                    mutableState.value = ReminderSettingsState(loading = false, loaded = true,
                        defaultEnabled = settings.defaults.daysBefore != null,
                        personalEnabled = settings.subscription.enabled,
                        days = (settings.defaults.daysBefore ?: 1).toString(), time = settings.defaults.timeOfDay,
                        repeatMinutes = settings.defaults.repeatMinutes)
                }
            } catch (failure: Exception) {
                mutableState.update { it.copy(loading = false, error = userFacingErrorResource(failure)) }
            }
        }
    }

    fun save(calendarId: String?, eventId: String?, isOwner: Boolean, onDone: () -> Unit) {
        val value = mutableState.value
        if (value.saving || !value.loaded) return
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, error = null) }
            try {
                val body = mapOf<String, Any?>("days_before" to value.days.toInt(), "time_of_day" to value.time,
                    "repeat_minutes" to value.repeatMinutes)
                if (eventId != null) {
                    requireData(api.saveEventCalendarReminder(eventId, body + ("mode" to value.mode)))
                } else if (calendarId != null) {
                    if (isOwner) requireData(api.saveCalendarReminders(calendarId, body + ("days_before" to if (value.defaultEnabled) value.days.toInt() else null)))
                    val user = requireData(api.getMe())
                    val timezone = if (user.useBrowserTimezone) ZoneId.systemDefault().id else user.timezone
                    requireData(api.subscribeCalendarReminders(calendarId, ReminderSubscriptionDto(value.personalEnabled, timezone)))
                }
                onDone()
            } catch (failure: Exception) {
                mutableState.update { it.copy(error = userFacingErrorResource(failure)) }
            }
            finally { mutableState.update { it.copy(saving = false) } }
        }
    }

    private fun <T> requireData(response: ApiResponse<T>): T {
        response.error?.let { throw ApiFailureException(it.code) }
        return checkNotNull(response.data)
    }
}

@Composable
fun CalendarRemindersDialog(calendarId: String? = null, eventId: String? = null, isOwner: Boolean = false, onDismiss: () -> Unit) {
    val viewModel: ReminderSettingsViewModel = hiltViewModel()
    val state by viewModel.state.collectAsState()
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    var baseline by remember(calendarId, eventId) { mutableStateOf<ReminderSettingsState?>(null) }
    LaunchedEffect(state.loaded, calendarId, eventId) {
        if (state.loaded && baseline == null) baseline = state.copy(saving = false, error = null)
    }
    LaunchedEffect(calendarId, eventId) { viewModel.load(calendarId, eventId) }
    val isDirty = baseline != null && state.copy(loading = false, saving = false, error = null) != baseline
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    val editable = eventId != null || isOwner
    val showFields = if (eventId != null) state.mode == "custom" else state.defaultEnabled
    val valid = state.days.toIntOrNull() in 0..365 && Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(state.time)
    val canSave = state.loaded && !state.loading && !state.saving && valid
    fun save(): Boolean {
        if (!canSave) return false
        viewModel.save(calendarId, eventId, isOwner, onDismiss)
        return true
    }
    val guardSaving = state.saving
    val guardFailed = state.error != null
    SideEffect {
        unsavedChangesGuard.register(
            isDirty = isDirty,
            saving = guardSaving,
            discard = { baseline?.let(viewModel::change) },
            save = ::save,
            failed = guardFailed,
            leaveWhenDone = true,
        )
    }
    DisposableEffect(unsavedChangesGuard, calendarId, eventId) {
        onDispose { unsavedChangesGuard.unregister() }
    }
    AlertDialog(
        onDismissRequest = requestDismiss,
        title = { Text(stringResource(R.string.reminder_settings_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.loading) CircularProgressIndicator()
                else if (!state.loaded) {
                    Text(stringResource(R.string.reminder_error), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { viewModel.load(calendarId, eventId) }) { Text(stringResource(R.string.reminder_refresh)) }
                }
                else {
                    if (eventId != null) ReminderOption(stringResource(R.string.reminder_event_mode), state.mode,
                        listOf("inherit" to stringResource(R.string.reminder_inherit), "off" to stringResource(R.string.reminder_off), "custom" to stringResource(R.string.reminder_custom)), !state.saving) {
                        viewModel.change(state.copy(mode = it))
                    }
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.reminder_default_enabled), Modifier.weight(1f))
                        Switch(checked = state.defaultEnabled, onCheckedChange = { viewModel.change(state.copy(defaultEnabled = it)) }, enabled = isOwner && !state.saving)
                    }
                    if (showFields) {
                        OutlinedTextField(value = state.days, onValueChange = { viewModel.change(state.copy(days = it)) },
                            label = { Text(stringResource(R.string.reminder_days_before)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = editable && !state.saving)
                        OutlinedTextField(value = state.time, onValueChange = { viewModel.change(state.copy(time = it)) },
                            label = { Text(stringResource(R.string.reminder_time)) }, singleLine = true, enabled = editable && !state.saving)
                        ReminderOption(stringResource(R.string.reminder_repeat), (state.repeatMinutes ?: 0).toString(),
                            listOf("0" to stringResource(R.string.reminder_once), "60" to stringResource(R.string.reminder_hourly), "1440" to stringResource(R.string.reminder_daily), "10080" to stringResource(R.string.reminder_weekly)), editable && !state.saving) {
                            viewModel.change(state.copy(repeatMinutes = it.toInt().takeIf { minutes -> minutes > 0 }))
                        }
                        if (state.repeatMinutes != null) Text(stringResource(R.string.reminder_until_confirmed), style = MaterialTheme.typography.bodySmall)
                    }
                    if (eventId == null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.reminder_personal_enabled), Modifier.weight(1f))
                        Switch(checked = state.personalEnabled, onCheckedChange = { viewModel.change(state.copy(personalEnabled = it)) }, enabled = !state.saving)
                    }
                    state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(enabled = canSave, onClick = { save() }) { Text(stringResource(R.string.reminder_save)) } },
        dismissButton = { TextButton(enabled = !state.saving, onClick = requestDismiss) { Text(stringResource(R.string.tasks_cancel)) } },
    )
}

@Composable
private fun ReminderOption(label: String, value: String, choices: List<Pair<String, String>>, enabled: Boolean, onChange: (String) -> Unit) {
    SettingChoice(label, value, choices, enabled, onChange)
}