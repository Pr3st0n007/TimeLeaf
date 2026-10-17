package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val COMMON_TIMEZONES = listOf(
    "UTC", "Europe/Berlin", "Europe/London", "Europe/Paris", "Europe/Madrid",
    "America/New_York", "America/Chicago", "America/Los_Angeles",
    "Asia/Tokyo", "Asia/Shanghai", "Asia/Kolkata", "Australia/Sydney",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember { mutableStateOf(SessionStore.displayName(context)) }
    var email by remember { mutableStateOf(SessionStore.email(context)) }
    var timezone by remember { mutableStateOf("UTC") }
    var useBrowserTimezone by remember { mutableStateOf(false) }
    var tzMenuOpen by remember { mutableStateOf(false) }
    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var defaultEventCalendarId by remember { mutableStateOf("") }
    var defaultTaskCalendarId by remember { mutableStateOf("") }
    var defaultMemoCalendarId by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            calendars = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars().data.orEmpty() }
            val resp = withContext(Dispatchers.IO) { context.uiDeps().api().getMe() }
            resp.data?.let {
                displayName = it.display_name
                email = it.email.orEmpty()
                timezone = it.timezone
                useBrowserTimezone = it.use_browser_timezone
                val fallbackId = calendars.firstOrNull { calendar -> calendar.personal_user_id == it.id }?.id
                    ?: calendars.firstOrNull { calendar -> calendar.is_default }?.id.orEmpty()
                defaultEventCalendarId = it.default_event_calendar_id ?: fallbackId
                defaultTaskCalendarId = it.default_task_calendar_id ?: fallbackId
                defaultMemoCalendarId = it.default_memo_calendar_id ?: fallbackId
            }
        } catch (_: Exception) {
            // Keep cached values from SessionStore.
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (success) {
                Text("Profile updated", color = MaterialTheme.colorScheme.primary)
            }
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error)
            }

            OutlinedTextField(
                value = email,
                onValueChange = {},
                label = { Text("Email") },
                readOnly = true,
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Display name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = useBrowserTimezone, onCheckedChange = { useBrowserTimezone = it })
                Spacer(Modifier.width(8.dp))
                Text("Use device timezone")
            }

            ExposedDropdownMenuBox(
                expanded = tzMenuOpen,
                onExpandedChange = { if (!useBrowserTimezone) tzMenuOpen = !tzMenuOpen },
            ) {
                OutlinedTextField(
                    value = timezone,
                    onValueChange = {},
                    readOnly = true,
                    enabled = !useBrowserTimezone,
                    label = { Text("Default timezone") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tzMenuOpen) },
                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, !useBrowserTimezone).fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = tzMenuOpen,
                    onDismissRequest = { tzMenuOpen = false },
                ) {
                    val options = (COMMON_TIMEZONES + timezone).distinct()
                    options.forEach { tz ->
                        DropdownMenuItem(
                            text = { Text(tz, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                timezone = tz
                                tzMenuOpen = false
                            },
                        )
                    }
                }
            }

            DefaultCalendarPicker(
                label = "Default calendar for events",
                calendars = calendars,
                selectedId = defaultEventCalendarId,
                onSelected = { defaultEventCalendarId = it },
            )
            DefaultCalendarPicker(
                label = "Default calendar for tasks",
                calendars = calendars,
                selectedId = defaultTaskCalendarId,
                onSelected = { defaultTaskCalendarId = it },
            )
            DefaultCalendarPicker(
                label = "Default calendar for memos",
                calendars = calendars,
                selectedId = defaultMemoCalendarId,
                onSelected = { defaultMemoCalendarId = it },
            )

            Button(
                onClick = {
                    saving = true
                    error = null
                    success = false
                    scope.launch {
                        try {
                            val resp = withContext(Dispatchers.IO) {
                                val changes = mutableMapOf<String, Any?>(
                                    "display_name" to displayName.trim(),
                                    "timezone" to timezone,
                                    "use_browser_timezone" to useBrowserTimezone,
                                )
                                if (defaultEventCalendarId.isNotBlank()) changes["default_event_calendar_id"] = defaultEventCalendarId
                                if (defaultTaskCalendarId.isNotBlank()) changes["default_task_calendar_id"] = defaultTaskCalendarId
                                if (defaultMemoCalendarId.isNotBlank()) changes["default_memo_calendar_id"] = defaultMemoCalendarId
                                context.uiDeps().api().updateMe(changes)
                            }
                            if (resp.data != null) {
                                SessionStore.updateProfile(context, resp.data.display_name, resp.data.email.orEmpty())
                                success = true
                            } else {
                                error = resp.error?.message ?: "Unknown error"
                            }
                        } catch (e: Exception) {
                            error = e.message ?: "Failed to update profile"
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled = !saving && displayName.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (saving) "Saving…" else "Save profile")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DefaultCalendarPicker(
    label: String,
    calendars: List<CalendarDto>,
    selectedId: String,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = calendars.firstOrNull { it.id == selectedId }?.name.orEmpty()
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            enabled = calendars.isNotEmpty(),
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            calendars.forEach { calendar ->
                DropdownMenuItem(
                    text = { Text(calendar.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        onSelected(calendar.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
