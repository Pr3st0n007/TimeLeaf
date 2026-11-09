package com.timeleaf.ui.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.repository.toApiError
import com.timeleaf.ui.auth.BiometricAvailability
import com.timeleaf.ui.shared.DateTimeFormats
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.util.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.time.LocalDateTime
import java.util.Locale

private val COMMON_TIMEZONES = listOf(
    "UTC", "Europe/Berlin", "Europe/London", "Europe/Paris", "Europe/Madrid",
    "America/New_York", "America/Chicago", "America/Los_Angeles",
    "Asia/Tokyo", "Asia/Shanghai", "Asia/Kolkata", "Australia/Sydney",
)

private val DATE_FORMAT_OPTIONS = listOf(
    "auto" to R.string.profile_date_auto,
    "iso" to R.string.profile_date_iso,
    "eu_dot" to R.string.profile_date_eu_dot,
    "eu_slash" to R.string.profile_date_eu_slash,
    "us_slash" to R.string.profile_date_us_slash,
    "long" to R.string.profile_date_long,
)

private val TIME_FORMAT_OPTIONS = listOf(
    "auto" to R.string.profile_time_auto,
    "h24" to R.string.profile_time_h24,
    "h12" to R.string.profile_time_h12,
)

private val WEEK_START_OPTIONS = listOf(
    1 to R.string.profile_weekstart_monday,
    0 to R.string.profile_weekstart_sunday,
    6 to R.string.profile_weekstart_saturday,
)

internal val LANGUAGE_OPTIONS = listOf(
    AppLanguage.SYSTEM to R.string.profile_language_system,
    "en" to R.string.profile_language_en,
    "de" to R.string.profile_language_de,
    "es" to R.string.profile_language_es,
)

/**
 * Account + preferences screen. Mirrors the web "Profile" settings card:
 * language, username, email, display name, timezone, date/time format, week start,
 * default calendars — plus Android-only avatar and biometric app lock.
 */
private data class ProfileDraftValues(
    val displayName: String,
    val timezone: String,
    val useDeviceTimezone: Boolean,
    val dateFormat: String,
    val timeFormat: String,
    val weekStart: Int,
    val language: String,
    val defaultEventCalendarId: String,
    val defaultTaskCalendarId: String,
    val defaultMemoCalendarId: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel: ProfileViewModel = hiltViewModel()
    val localPrefs by viewModel.state.collectAsState()
    val biometricEnabled by viewModel.biometricEnabled.collectAsState()
    val avatarStatus by viewModel.avatarStatus.collectAsState()
    val preferencesRepository = remember(context) { UserPreferencesRepository(context.applicationContext) }

    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf(SessionStore.displayName(context)) }
    var email by remember { mutableStateOf(SessionStore.email(context)) }
    var timezone by remember { mutableStateOf("UTC") }
    var useDeviceTimezone by remember { mutableStateOf(false) }
    var tzMenuOpen by remember { mutableStateOf(false) }
    var dateFormat by remember { mutableStateOf("auto") }
    var timeFormat by remember { mutableStateOf("auto") }
    var weekStart by remember { mutableIntStateOf(1) }
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var defaultEventCalendarId by remember { mutableStateOf("") }
    var defaultTaskCalendarId by remember { mutableStateOf("") }
    var defaultMemoCalendarId by remember { mutableStateOf("") }
    var biometricNotice by remember { mutableStateOf<String?>(null) }

    var loading by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    var savedProfileValues by remember { mutableStateOf<ProfileDraftValues?>(null) }
    val profileValues = ProfileDraftValues(
        displayName, timezone, useDeviceTimezone, dateFormat, timeFormat, weekStart,
        language, defaultEventCalendarId, defaultTaskCalendarId, defaultMemoCalendarId,
    )
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current

    fun restoreProfileValues(values: ProfileDraftValues) {
        displayName = values.displayName
        timezone = values.timezone
        useDeviceTimezone = values.useDeviceTimezone
        dateFormat = values.dateFormat
        timeFormat = values.timeFormat
        weekStart = values.weekStart
        language = values.language
        defaultEventCalendarId = values.defaultEventCalendarId
        defaultTaskCalendarId = values.defaultTaskCalendarId
        defaultMemoCalendarId = values.defaultMemoCalendarId
    }

    SideEffect {
        val baseline = savedProfileValues
        unsavedChangesGuard.register(
            isDirty = loaded && baseline != null && profileValues != baseline,
            saving = saving,
            discard = { baseline?.let(::restoreProfileValues) },
        )
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onAvatarPicked(uri)
    }

    suspend fun loadProfile() {
        loading = true
        loaded = false
        error = null
        try {
            calendars = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars().requiredData() }
            val user = withContext(Dispatchers.IO) { context.uiDeps().api().getMe().requiredData() }
            preferencesRepository.setTimezone(user.timezone, user.use_browser_timezone)
            SessionStore.setIsAdmin(context, user.is_admin)
            username = user.username
            displayName = user.display_name
            email = user.email.orEmpty()
            timezone = user.timezone
            useDeviceTimezone = user.use_browser_timezone
            dateFormat = user.date_format
            timeFormat = user.time_format
            weekStart = user.week_start
            // A local override wins until the user explicitly saves a different language.
            language = AppLanguage.current(context).takeIf { it != AppLanguage.SYSTEM } ?: AppLanguage.fromServer(user.language)
            val fallbackId = calendars.firstOrNull { calendar -> calendar.personal_user_id == user.id }?.id
                ?: calendars.firstOrNull { calendar -> calendar.is_default }?.id.orEmpty()
            defaultEventCalendarId = user.default_event_calendar_id ?: fallbackId
            defaultTaskCalendarId = user.default_task_calendar_id ?: fallbackId
            defaultMemoCalendarId = user.default_memo_calendar_id ?: fallbackId
            savedProfileValues = ProfileDraftValues(
                displayName, timezone, useDeviceTimezone, dateFormat, timeFormat, weekStart,
                language, defaultEventCalendarId, defaultTaskCalendarId, defaultMemoCalendarId,
            )
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = context.userFacingErrorMessage(failure)
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { loadProfile() }

    val previewLocale = remember(language) {
        if (language == AppLanguage.SYSTEM) Locale.getDefault() else Locale.forLanguageTag(language)
    }
    val previewNow = remember { LocalDateTime.now() }
    val datePreview = remember(dateFormat, previewLocale) { previewNow.format(DateTimeFormats.date(dateFormat, previewLocale)) }
    val timePreview = remember(timeFormat, previewLocale) { previewNow.format(DateTimeFormats.time(timeFormat, previewLocale)) }
    val fieldsEnabled = !loading && !saving

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_title)) },
                navigationIcon = {
                    IconButton(onClick = { unsavedChangesGuard.requestLeave { navController.popBackStack() } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (success) {
                Text(stringResource(R.string.profile_updated), color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                TextButton(enabled = fieldsEnabled, onClick = { scope.launch { loadProfile() } }) {
                    Text(stringResource(R.string.profile_reload))
                }
            }

            // Avatar + identity header
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val avatarLabel = stringResource(R.string.profile_avatar_cd)
                Box(contentAlignment = Alignment.BottomEnd) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                        Box(Modifier.size(72.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                            val avatarUrl = localPrefs.avatarUrl
                            if (avatarUrl != null) {
                                AsyncImage(model = avatarUrl, contentDescription = avatarLabel,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(
                                    displayName.trim().split(" ").filter { it.isNotBlank() }.take(2)
                                        .map { it.first().uppercaseChar() }.joinToString("").ifBlank { "?" },
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    FilledTonalIconButton(
                        onClick = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = avatarStatus !is AvatarStatus.Uploading,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = stringResource(R.string.profile_change_avatar), modifier = Modifier.size(18.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(displayName.ifBlank { stringResource(R.string.profile_no_name) }, style = MaterialTheme.typography.titleLarge)
                    if (username.isNotBlank()) {
                        Text("@$username", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (val status = avatarStatus) {
                        AvatarStatus.Uploading -> Text(stringResource(R.string.profile_avatar_uploading), style = MaterialTheme.typography.bodySmall)
                                is AvatarStatus.Failed -> Text(stringResource(R.string.common_error_generic), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        AvatarStatus.Idle -> Unit
                    }
                }
            }

            SectionLabel(stringResource(R.string.profile_section_language))
            ChoiceDropdown(
                label = stringResource(R.string.profile_language),
                options = LANGUAGE_OPTIONS.map { (value, res) -> value to stringResource(res) },
                selected = language,
                enabled = fieldsEnabled,
                onSelected = { language = it; success = false },
            )
            Text(stringResource(R.string.profile_language_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            SectionLabel(stringResource(R.string.profile_section_account))
            OutlinedTextField(
                value = username,
                onValueChange = {},
                label = { Text(stringResource(R.string.profile_username)) },
                readOnly = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = email,
                onValueChange = {},
                label = { Text(stringResource(R.string.profile_email)) },
                placeholder = { Text(stringResource(R.string.profile_not_set)) },
                readOnly = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(120); success = false },
                enabled = fieldsEnabled,
                label = { Text(stringResource(R.string.profile_display_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionLabel(stringResource(R.string.profile_section_time))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = useDeviceTimezone, enabled = fieldsEnabled, role = Role.Switch) {
                        useDeviceTimezone = !useDeviceTimezone; success = false
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.profile_use_device_timezone))
                    Text(java.time.ZoneId.systemDefault().id, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = useDeviceTimezone, enabled = fieldsEnabled, onCheckedChange = null)
            }

            ExposedDropdownMenuBox(
                expanded = tzMenuOpen,
                onExpandedChange = { if (!useDeviceTimezone && fieldsEnabled) tzMenuOpen = !tzMenuOpen },
            ) {
                OutlinedTextField(
                    value = timezone,
                    onValueChange = {},
                    readOnly = true,
                    enabled = !useDeviceTimezone && fieldsEnabled,
                    label = { Text(stringResource(R.string.profile_default_timezone)) },
                    supportingText = { Text(stringResource(R.string.profile_timezone_help)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tzMenuOpen) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, !useDeviceTimezone).fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = tzMenuOpen, onDismissRequest = { tzMenuOpen = false }) {
                    (COMMON_TIMEZONES + timezone).distinct().forEach { tz ->
                        DropdownMenuItem(
                            text = { Text(tz, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = { timezone = tz; tzMenuOpen = false; success = false },
                        )
                    }
                }
            }

            SectionLabel(stringResource(R.string.profile_section_format))
            ChoiceDropdown(
                label = stringResource(R.string.profile_date_format),
                options = DATE_FORMAT_OPTIONS.map { (value, res) -> value to stringResource(res) },
                selected = dateFormat,
                enabled = fieldsEnabled,
                supporting = stringResource(R.string.profile_preview, datePreview),
                onSelected = { dateFormat = it; success = false },
            )
            ChoiceDropdown(
                label = stringResource(R.string.profile_time_format),
                options = TIME_FORMAT_OPTIONS.map { (value, res) -> value to stringResource(res) },
                selected = timeFormat,
                enabled = fieldsEnabled,
                supporting = stringResource(R.string.profile_preview, timePreview),
                onSelected = { timeFormat = it; success = false },
            )
            ChoiceDropdown(
                label = stringResource(R.string.profile_week_start),
                options = WEEK_START_OPTIONS.map { (value, res) -> value.toString() to stringResource(res) },
                selected = weekStart.toString(),
                enabled = fieldsEnabled,
                onSelected = { weekStart = it.toInt(); success = false },
            )

            SectionLabel(stringResource(R.string.profile_section_default_calendars))
            DefaultCalendarPicker(
                label = stringResource(R.string.profile_default_event_calendar),
                calendars = calendars,
                selectedId = defaultEventCalendarId,
                enabled = fieldsEnabled,
                onSelected = { defaultEventCalendarId = it; success = false },
            )
            DefaultCalendarPicker(
                label = stringResource(R.string.profile_default_task_calendar),
                calendars = calendars,
                selectedId = defaultTaskCalendarId,
                enabled = fieldsEnabled,
                onSelected = { defaultTaskCalendarId = it; success = false },
            )
            DefaultCalendarPicker(
                label = stringResource(R.string.profile_default_memo_calendar),
                calendars = calendars,
                selectedId = defaultMemoCalendarId,
                enabled = fieldsEnabled,
                onSelected = { defaultMemoCalendarId = it; success = false },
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
                                    "use_browser_timezone" to useDeviceTimezone,
                                    "date_format" to dateFormat,
                                    "time_format" to timeFormat,
                                    "week_start" to weekStart,
                                )
                                if (language != AppLanguage.SYSTEM) changes["language"] = language
                                if (defaultEventCalendarId.isNotBlank()) changes["default_event_calendar_id"] = defaultEventCalendarId
                                if (defaultTaskCalendarId.isNotBlank()) changes["default_task_calendar_id"] = defaultTaskCalendarId
                                if (defaultMemoCalendarId.isNotBlank()) changes["default_memo_calendar_id"] = defaultMemoCalendarId
                                context.uiDeps().api().updateMe(changes)
                            }
                            val saved = resp.data
                            if (saved != null) {
                                SessionStore.updateProfile(context, saved.display_name, saved.email.orEmpty())
                                preferencesRepository.setTimezone(saved.timezone, saved.use_browser_timezone)
                                preferencesRepository.setDateFormat(saved.date_format)
                                preferencesRepository.setTimeFormat(saved.time_format)
                                preferencesRepository.setWeekStart(saved.week_start)
                                preferencesRepository.setDisplayName(saved.display_name)
                                savedProfileValues = profileValues
                                success = true
                                if (AppLanguage.set(context, language)) {
                                    (context as? Activity)?.recreate()
                                }
                            } else {
                                error = resp.error?.let { context.getString(apiErrorMessageResource(it.code)) }
                                    ?: context.getString(R.string.common_error_generic)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = context.userFacingErrorMessage(failure)
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled = loaded && fieldsEnabled && displayName.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (saving) R.string.tasks_saving else R.string.profile_save))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel(stringResource(R.string.profile_section_security))
            val biometricLabel = stringResource(R.string.biometric_setting_label)
            val noneEnrolled = stringResource(R.string.biometric_unavailable_none_enrolled)
            val unsupported = stringResource(R.string.biometric_unavailable_unsupported)
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .selectable(selected = biometricEnabled, role = Role.Switch) {
                        val wantEnabled = !biometricEnabled
                        biometricNotice = null
                        if (!wantEnabled) {
                            viewModel.setBiometricEnabled(false)
                        } else when (BiometricAvailability.canAuthenticate(context)) {
                            BiometricAvailability.Availability.Available -> viewModel.setBiometricEnabled(true)
                            BiometricAvailability.Availability.NoneEnrolled -> biometricNotice = noneEnrolled
                            else -> biometricNotice = unsupported
                        }
                    }
                    .semantics { contentDescription = biometricLabel },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(biometricLabel)
                    Text(stringResource(R.string.biometric_setting_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = biometricEnabled, onCheckedChange = null)
            }
            biometricNotice?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceDropdown(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    enabled: Boolean,
    onSelected: (String) -> Unit,
    supporting: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second ?: selected
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            supportingText = supporting?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { onSelected(value); expanded = false },
                )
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
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = calendars.firstOrNull { it.id == selectedId }?.name.orEmpty()
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled && calendars.isNotEmpty()) expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            enabled = enabled && calendars.isNotEmpty(),
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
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
