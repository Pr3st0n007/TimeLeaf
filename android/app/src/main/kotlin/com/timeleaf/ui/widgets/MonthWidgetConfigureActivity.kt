package com.timeleaf.ui.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.preferences.GermanPublicHolidayAccountPreferences
import com.timeleaf.data.preferences.GermanPublicHolidayPreferences
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.ui.MainActivity
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.auth.BiometricGate
import com.timeleaf.ui.auth.BiometricLockController
import com.timeleaf.ui.calendar.GermanPublicHolidayFilterControls
import com.timeleaf.ui.settings.requiredData
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MonthWidgetConfigureActivity : FragmentActivity() {
    @Inject lateinit var biometricLockController: BiometricLockController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        val monthWidget = provider == ComponentName(this, MonthCalendarWidget::class.java)
        val agendaWidget = provider == ComponentName(this, AgendaWidgetReceiver::class.java)
        if (!monthWidget && !agendaWidget) {
            finish()
            return
        }
        setContent {
            TimeLeafTheme {
                BiometricGate(biometricLockController) {
                    if (monthWidget) PeoplePicker(widgetId) else AgendaHolidayPicker(widgetId)
                }
            }
        }
    }

    @Composable
    private fun PeoplePicker(widgetId: Int) {
        var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
        var selected by remember { mutableStateOf(MonthWidgetPrefs.getPeople(this, widgetId).orEmpty()) }
        var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
        var selectedCalendars by remember { mutableStateOf(MonthWidgetPrefs.getCalendars(this, widgetId)) }
        var content by remember { mutableStateOf(MonthWidgetPrefs.getContent(this, widgetId)) }
        val holidayAccountKey = GermanPublicHolidayPreferences.activeAccountKey(this)
        var holidayPrefs by remember(widgetId, holidayAccountKey) {
            mutableStateOf(
                GermanPublicHolidayPreferences.widgetPreferences(
                    this,
                    widgetId,
                    holidayAccountKey,
                    GermanPublicHolidayPreferences.accountPreferences(this, holidayAccountKey).selectedStates,
                ),
            )
        }
        var profileHolidaysEnabled by remember(holidayAccountKey) {
            mutableStateOf(
                GermanPublicHolidayPreferences.accountPreferences(this, holidayAccountKey).profileEnabled,
            )
        }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        var attempt by remember { mutableIntStateOf(0) }
        val owner = remember { MonthWidgetStore.owner(this) }
        LaunchedEffect(attempt, holidayAccountKey) {
            loading = true
            failed = false
            try {
                if (owner != null) {
                    val response = widgetDeps().api().getPeople()
                    check(response.error == null)
                    people = checkNotNull(response.data)
                    selected = MonthWidgetPrefs.getPeople(this@MonthWidgetConfigureActivity, widgetId)
                        ?: people.filter { it.userId == SessionStore.userId(this@MonthWidgetConfigureActivity) }.map { it.id }.toSet()
                    selected = selected.intersect(people.map { it.id }.toSet())
                    val calendarResponse = widgetDeps().api().getCalendars()
                    check(calendarResponse.error == null)
                    calendars = checkNotNull(calendarResponse.data).filter { it.deletedAt == null }
                    selectedCalendars = selectedCalendars.intersect(calendars.map { it.id }.toSet())
                    val holidayAccount = loadWidgetHolidayAccount(checkNotNull(holidayAccountKey))
                    profileHolidaysEnabled = holidayAccount.profileEnabled
                    holidayPrefs = GermanPublicHolidayPreferences.widgetPreferences(
                        this@MonthWidgetConfigureActivity,
                        widgetId,
                        holidayAccountKey,
                        holidayAccount.selectedStates,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                loading = false
            }
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp)) {
                Text(stringResource(R.string.widget_configuration_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                when {
                    owner == null -> Button(onClick = { startActivity(Intent(this@MonthWidgetConfigureActivity, MainActivity::class.java)); finish() }) {
                        Text(stringResource(R.string.widget_sign_in))
                    }
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    failed -> {
                        Text(stringResource(R.string.widget_people_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.widget_people_retry)) }
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    item(key = "content") {
                        MonthWidgetContentPicker(content) { content = it }
                        Text(stringResource(R.string.widget_people_title), Modifier.padding(top = 16.dp),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    item(key = "holidays") {
                        Text(
                            stringResource(R.string.widget_holidays_title),
                            Modifier.padding(start = 16.dp, top = 16.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        GermanPublicHolidayFilterControls(
                            selectedStates = holidayPrefs.selectedStates,
                            visible = holidayPrefs.visible,
                            enabled = profileHolidaysEnabled,
                            onVisibleChange = { holidayPrefs = holidayPrefs.copy(visible = it) },
                            onSelectedStatesChange = {
                                holidayPrefs = holidayPrefs.copy(selectedStates = it)
                            },
                        )
                    }
                    items(people, key = { "p-" + it.id }) { person ->
                        Row(Modifier.fillMaxWidth().toggleable(value = person.id in selected, role = Role.Checkbox,
                            onValueChange = { checked -> selected = if (checked) selected + person.id else selected - person.id }
                        ).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = person.id in selected, onCheckedChange = null)
                            Text(person.displayName, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if (calendars.isNotEmpty()) item(key = "calendars-title") {
                        Text(stringResource(R.string.widget_calendars_title), Modifier.padding(top = 16.dp),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    items(calendars, key = { "c-" + it.id }) { calendar ->
                        Row(Modifier.fillMaxWidth().toggleable(value = calendar.id in selectedCalendars, role = Role.Checkbox,
                            onValueChange = { checked -> selectedCalendars = if (checked) selectedCalendars + calendar.id else selectedCalendars - calendar.id }
                        ).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = calendar.id in selectedCalendars, onCheckedChange = null)
                            Text(calendar.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Button(modifier = Modifier.fillMaxWidth(), enabled = !loading && !failed && owner != null,
                    onClick = {
                        if (
                            owner != MonthWidgetStore.owner(this@MonthWidgetConfigureActivity) ||
                            holidayAccountKey != GermanPublicHolidayPreferences.activeAccountKey(this@MonthWidgetConfigureActivity)
                        ) {
                            finish()
                            return@Button
                        }
                        loading = true
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                MonthWidgetPrefs.setPeople(this@MonthWidgetConfigureActivity, widgetId, selected, selectedCalendars, content)
                                GermanPublicHolidayPreferences.setWidgetPreferences(
                                    this@MonthWidgetConfigureActivity,
                                    widgetId,
                                    holidayPrefs.selectedStates,
                                    holidayPrefs.visible,
                                    holidayAccountKey,
                                )
                                MonthWidgetStore.clear(this@MonthWidgetConfigureActivity, widgetId)
                            }
                            MonthCalendarWidget.refreshSingle(this@MonthWidgetConfigureActivity, widgetId)
                            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                            finish()
                        }
                    }) { Text(stringResource(R.string.widget_people_save)) }
            }
        }
    }

    @Composable
    private fun AgendaHolidayPicker(widgetId: Int) {
        val holidayAccountKey = GermanPublicHolidayPreferences.activeAccountKey(this)
        var holidayPrefs by remember(widgetId, holidayAccountKey) {
            mutableStateOf(
                GermanPublicHolidayPreferences.widgetPreferences(
                    this,
                    widgetId,
                    holidayAccountKey,
                    GermanPublicHolidayPreferences.accountPreferences(this, holidayAccountKey).selectedStates,
                ),
            )
        }
        var profileHolidaysEnabled by remember(holidayAccountKey) {
            mutableStateOf(
                GermanPublicHolidayPreferences.accountPreferences(this, holidayAccountKey).profileEnabled,
            )
        }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        var attempt by remember { mutableIntStateOf(0) }

        LaunchedEffect(attempt, holidayAccountKey) {
            loading = true
            failed = false
            try {
                if (holidayAccountKey != null) {
                    val account = loadWidgetHolidayAccount(holidayAccountKey)
                    profileHolidaysEnabled = account.profileEnabled
                    holidayPrefs = GermanPublicHolidayPreferences.widgetPreferences(
                        this@MonthWidgetConfigureActivity,
                        widgetId,
                        holidayAccountKey,
                        account.selectedStates,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                loading = false
            }
        }

        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
            ) {
                Text(
                    stringResource(R.string.agenda_widget_configuration_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(16.dp))
                when {
                    !SessionStore.hasSession(this@MonthWidgetConfigureActivity) -> Button(
                        onClick = {
                            startActivity(Intent(this@MonthWidgetConfigureActivity, MainActivity::class.java))
                            finish()
                        },
                    ) {
                        Text(stringResource(R.string.widget_sign_in))
                    }
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    failed -> {
                        Text(stringResource(R.string.widget_people_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) {
                            Text(stringResource(R.string.widget_people_retry))
                        }
                    }
                }
                Text(
                    stringResource(R.string.widget_holidays_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                GermanPublicHolidayFilterControls(
                    selectedStates = holidayPrefs.selectedStates,
                    visible = holidayPrefs.visible,
                    enabled = profileHolidaysEnabled,
                    onVisibleChange = { holidayPrefs = holidayPrefs.copy(visible = it) },
                    onSelectedStatesChange = {
                        holidayPrefs = holidayPrefs.copy(selectedStates = it)
                    },
                )
                Spacer(Modifier.weight(1f))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading && !failed && holidayAccountKey != null,
                    onClick = {
                        if (holidayAccountKey != GermanPublicHolidayPreferences.activeAccountKey(
                                this@MonthWidgetConfigureActivity,
                            )
                        ) {
                            finish()
                            return@Button
                        }
                        loading = true
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                GermanPublicHolidayPreferences.setWidgetPreferences(
                                    this@MonthWidgetConfigureActivity,
                                    widgetId,
                                    holidayPrefs.selectedStates,
                                    holidayPrefs.visible,
                                    holidayAccountKey,
                                )
                            }
                            val glanceManager = GlanceAppWidgetManager(this@MonthWidgetConfigureActivity)
                            AgendaWidget().update(
                                this@MonthWidgetConfigureActivity,
                                glanceManager.getGlanceIdBy(widgetId),
                            )
                            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                            finish()
                        }
                    },
                ) {
                    Text(stringResource(R.string.widget_people_save))
                }
            }
        }
    }
}

private suspend fun MonthWidgetConfigureActivity.loadWidgetHolidayAccount(
    expectedAccountKey: String,
): GermanPublicHolidayAccountPreferences {
    val user = widgetDeps().api().getUsersMe().requiredData()
    check(GermanPublicHolidayPreferences.activeAccountKey(this) == expectedAccountKey) {
        "The signed-in account changed while loading widget settings"
    }
    GermanPublicHolidayPreferences.syncProfile(
        applicationContext,
        user.germanState,
        user.publicHolidaysEnabled,
        expectedAccountKey,
    )
    return GermanPublicHolidayPreferences.accountPreferences(this, expectedAccountKey)
}

@Composable
internal fun MonthWidgetContentPicker(content: MonthWidgetContent, onSelect: (MonthWidgetContent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = content.includesTasks, role = Role.Checkbox,
                onValueChange = { onSelect(if (it) MonthWidgetContent.BOTH else MonthWidgetContent.EVENTS) })
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = content.includesTasks, onCheckedChange = null)
        Text(stringResource(R.string.calendar_show_tasks), Modifier.padding(start = 12.dp),
            style = MaterialTheme.typography.bodyLarge)
    }
}