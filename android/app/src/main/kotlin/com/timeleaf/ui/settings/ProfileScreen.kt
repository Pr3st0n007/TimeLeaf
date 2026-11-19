package com.timeleaf.ui.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.timeleaf.domain.model.GermanFederalStates
import coil.request.ImageRequest
import coil.compose.AsyncImage
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.germanStatesForProfile
import com.timeleaf.data.preferences.GermanPublicHolidayPreferences
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.auth.BiometricAvailability
import com.timeleaf.ui.shared.DateTimeFormats
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.widgets.AgendaWidget
import com.timeleaf.ui.widgets.MonthCalendarWidget
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.util.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/** Everything on the Profile screen that is staged until Save. */
private data class ProfileDraftValues(
    val displayName: String,
    val timezone: String,
    val useDeviceTimezone: Boolean,
    val dateFormat: String,
    val timeFormat: String,
    val weekStart: Int,
    val language: String,
    val germanStates: Set<String>,
    val publicHolidaysEnabled: Boolean,
    val defaultEventCalendarId: String,
    val defaultTaskCalendarId: String,
    val defaultMemoCalendarId: String,
    val biometricEnabled: Boolean,
)

/**
 * Account + preferences screen: language, display name, timezone, formats,
 * week start, default calendars and the biometric app lock are staged and
 * saved together. Changing the photo is an immediate action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val viewModel: ProfileViewModel = hiltViewModel()
    val localPrefs by viewModel.state.collectAsState()
    val savedBiometric by viewModel.biometricEnabled.collectAsState()
    val avatarStatus by viewModel.avatarStatus.collectAsState()
    val preferencesRepository = remember(context) { UserPreferencesRepository(context.applicationContext) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current

    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(SessionStore.email(context)) }
    var draft by remember {
        mutableStateOf(
            ProfileDraftValues(
                displayName = SessionStore.displayName(context), timezone = "UTC", useDeviceTimezone = false,
                dateFormat = "auto", timeFormat = "auto", weekStart = 1, language = AppLanguage.current(context),
                germanStates = emptySet(), publicHolidaysEnabled = true,
                defaultEventCalendarId = "", defaultTaskCalendarId = "", defaultMemoCalendarId = "", biometricEnabled = false,
            ),
        )
    }
    var baseline by remember { mutableStateOf<ProfileDraftValues?>(null) }
    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var biometricNotice by remember { mutableStateOf<String?>(null) }
    var tzMenuOpen by remember { mutableStateOf(false) }

    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<FormStatus?>(null) }
    var saveFailed by remember { mutableStateOf(false) }

    // The biometric switch lives in DataStore; keep baseline and an untouched draft in step with it.
    LaunchedEffect(savedBiometric) {
        val current = baseline ?: return@LaunchedEffect
        if (draft.biometricEnabled == current.biometricEnabled) draft = draft.copy(biometricEnabled = savedBiometric)
        baseline = current.copy(biometricEnabled = savedBiometric)
    }

    val loaded = baseline != null
    val isDirty = loaded && draft != baseline
    val fieldsEnabled = !loading && !saving

    suspend fun loadProfile() {
        loading = true
        status = null
        val avatarScope = viewModel.currentAvatarScope()
        try {
            calendars = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars().requiredData() }
            val user = withContext(Dispatchers.IO) { context.uiDeps().api().getMe().requiredData() }
            preferencesRepository.setTimezone(user.timezone, user.useBrowserTimezone)
            preferencesRepository.setPublicHolidayPreferences(user.germanStatesForProfile(), user.publicHolidaysEnabled)
            if (avatarScope != null && avatarScope == viewModel.currentAvatarScope()) {
                preferencesRepository.setAvatarUrl(user.avatarUrl, avatarScope)
            }
            SessionStore.setIsAdmin(context, user.isAdmin)
            SessionStore.setDefaultCalendarIds(context, user.defaultEventCalendarId, user.defaultTaskCalendarId)
            username = user.username
            email = user.email.orEmpty()
            val fallbackId = calendars.firstOrNull { calendar -> calendar.personalUserId == user.id }?.id
                ?: calendars.firstOrNull { calendar -> calendar.isDefault }?.id.orEmpty()
            val migratedStates = GermanPublicHolidayPreferences.accountPreferences(
                context,
                GermanPublicHolidayPreferences.activeAccountKey(context),
            ).selectedStates
            val loadedValues = ProfileDraftValues(
                displayName = user.displayName,
                timezone = user.timezone,
                useDeviceTimezone = user.useBrowserTimezone,
                dateFormat = user.dateFormat,
                timeFormat = user.timeFormat,
                weekStart = user.weekStart,
                germanStates = migratedStates,
                publicHolidaysEnabled = user.publicHolidaysEnabled,
                // A local override wins until the user explicitly saves a different language.
                language = AppLanguage.current(context).takeIf { it != AppLanguage.SYSTEM } ?: AppLanguage.fromServer(user.language),
                defaultEventCalendarId = user.defaultEventCalendarId ?: fallbackId,
                defaultTaskCalendarId = user.defaultTaskCalendarId ?: fallbackId,
                defaultMemoCalendarId = user.defaultMemoCalendarId ?: fallbackId,
                biometricEnabled = savedBiometric,
            )
            draft = loadedValues
            baseline = loadedValues
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            status = FormStatus.Error(context.userFacingErrorMessage(failure)) { scope.launch { loadProfile() } }
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { loadProfile() }

    fun discard() {
        baseline?.let { draft = it }
        biometricNotice = null
    }

    fun save(): Boolean {
        val current = baseline ?: return false
        if (!isDirty || saving || draft.displayName.isBlank()) return false
        val values = draft
        saving = true
        status = null
        saveFailed = false
        scope.launch {
            try {
                val resp = withContext(Dispatchers.IO) {
                    val changes = mutableMapOf<String, Any?>(
                        "display_name" to values.displayName.trim(),
                        "timezone" to values.timezone,
                        "use_browser_timezone" to values.useDeviceTimezone,
                        "date_format" to values.dateFormat,
                        "time_format" to values.timeFormat,
                        "week_start" to values.weekStart,
                        "german_states" to values.germanStates.toList().sorted(),
                        "public_holidays_enabled" to values.publicHolidaysEnabled,
                    )
                    if (values.language != AppLanguage.SYSTEM) changes["language"] = values.language
                    if (values.defaultEventCalendarId.isNotBlank()) changes["default_event_calendar_id"] = values.defaultEventCalendarId
                    if (values.defaultTaskCalendarId.isNotBlank()) changes["default_task_calendar_id"] = values.defaultTaskCalendarId
                    if (values.defaultMemoCalendarId.isNotBlank()) changes["default_memo_calendar_id"] = values.defaultMemoCalendarId
                    context.uiDeps().api().updateMe(changes)
                }
                val saved = resp.data
                if (saved != null) {
                    SessionStore.updateProfile(context, saved.displayName, saved.email.orEmpty())
                    SessionStore.setDefaultCalendarIds(context, saved.defaultEventCalendarId, saved.defaultTaskCalendarId)
                    preferencesRepository.setTimezone(saved.timezone, saved.useBrowserTimezone)
                    preferencesRepository.setDateFormat(saved.dateFormat)
                    preferencesRepository.setTimeFormat(saved.timeFormat)
                    preferencesRepository.setWeekStart(saved.weekStart)
                    preferencesRepository.setPublicHolidayPreferences(saved.germanStatesForProfile(), saved.publicHolidaysEnabled)
                    preferencesRepository.setDisplayName(saved.displayName)
                    try {
                        withContext(Dispatchers.IO) {
                            MonthCalendarWidget.refreshAll(context, fetch = false)
                        }
                        AgendaWidget().updateAll(context)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The saved account settings remain authoritative; the next widget update reads them.
                    }
                    if (values.biometricEnabled != current.biometricEnabled) viewModel.setBiometricEnabled(values.biometricEnabled)
                    baseline = values
                    status = FormStatus.Success(resources.getString(R.string.profile_updated))
                    if (AppLanguage.set(context, values.language)) {
                        (context as? Activity)?.recreate()
                    }
                } else {
                    saveFailed = true
                    status = FormStatus.Error(
                        resp.error?.let { resources.getString(apiErrorMessageResource(it.code)) } ?: resources.getString(R.string.common_error_generic),
                    ) { save() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                saveFailed = true
                status = FormStatus.Error(context.userFacingErrorMessage(failure)) { save() }
            } finally {
                saving = false
            }
        }
        return true
    }

    val guardSaving = saving
    val guardFailed = saveFailed
    SideEffect {
        unsavedChangesGuard.register(
            isDirty = isDirty,
            saving = guardSaving,
            discard = ::discard,
            save = ::save,
            failed = guardFailed,
            leaveWhenDone = true,
        )
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onAvatarPicked(uri)
    }

    val previewLocale = remember(draft.language) {
        if (draft.language == AppLanguage.SYSTEM) Locale.getDefault() else Locale.forLanguageTag(draft.language)
    }
    val previewNow = remember { LocalDateTime.now() }
    val datePreview = remember(draft.dateFormat, previewLocale) { previewNow.format(DateTimeFormats.date(draft.dateFormat, previewLocale)) }
    val timePreview = remember(draft.timeFormat, previewLocale) { previewNow.format(DateTimeFormats.time(draft.timeFormat, previewLocale)) }

    SettingsScaffold(
        title = stringResource(R.string.profile_title),
        onBack = { unsavedChangesGuard.requestLeave { navController.popBackStack() } },
        bottomBar = {
            SettingsSaveBar(
                isDirty = isDirty,
                saving = saving,
                saveEnabled = draft.displayName.isNotBlank(),
                onSave = { save() },
                onDiscard = ::discard,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            LeavePendingBanner(unsavedChangesGuard, Modifier.padding(horizontal = 12.dp))
            SettingsStatusBanner(status, Modifier.padding(horizontal = 12.dp))

            // Avatar + identity header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 20.dp),
            ) {
                val avatarLabel = stringResource(R.string.profile_avatar_cd)
                Box(contentAlignment = Alignment.BottomEnd) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                        Box(Modifier.size(72.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                            val avatarScope = viewModel.currentAvatarScope()
                            val avatarUrl = localPrefs.avatarUrl
                                ?.takeIf { localPrefs.avatarScope == avatarScope }
                                ?.let(viewModel::avatarImageUrl)
                            val avatarRequest = remember(avatarUrl, avatarScope) {
                                avatarUrl?.let {
                                    ImageRequest.Builder(context)
                                        .data(it)
                                        .memoryCacheKey("$avatarScope|$it")
                                        .diskCacheKey("$avatarScope|$it")
                                        .build()
                                }
                            }
                            if (avatarRequest != null) {
                                AsyncImage(model = avatarRequest, contentDescription = avatarLabel,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(
                                    draft.displayName.trim().split(" ").filter { it.isNotBlank() }.take(2)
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
                    Text(draft.displayName.ifBlank { stringResource(R.string.profile_no_name) }, style = MaterialTheme.typography.titleLarge)
                    if (username.isNotBlank()) {
                        Text("@$username", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (avatarStatus) {
                        AvatarStatus.Uploading -> Text(stringResource(R.string.profile_avatar_uploading), style = MaterialTheme.typography.bodySmall)
                        is AvatarStatus.Failed -> {
                            Text(stringResource(R.string.profile_avatar_upload_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = viewModel::retryAvatarUpload) {
                                Text(stringResource(R.string.profile_avatar_retry))
                            }
                        }
                        AvatarStatus.Idle -> Unit
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.profile_section_account)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draft.displayName,
                        onValueChange = { draft = draft.copy(displayName = it.take(120)) },
                        enabled = fieldsEnabled,
                        isError = loaded && draft.displayName.isBlank(),
                        label = { Text(stringResource(R.string.profile_display_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                }
            }

            SettingsSection(
                title = stringResource(R.string.profile_section_language),
                description = stringResource(R.string.profile_language_hint),
            ) {
                Column(Modifier.padding(16.dp)) {
                    ChoiceDropdown(
                        label = stringResource(R.string.profile_language),
                        options = LANGUAGE_OPTIONS.map { (value, res) -> value to stringResource(res) },
                        selected = draft.language,
                        enabled = fieldsEnabled,
                        onSelected = { draft = draft.copy(language = it) },
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.profile_section_time)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.profile_use_device_timezone),
                    description = java.time.ZoneId.systemDefault().id,
                    checked = draft.useDeviceTimezone,
                    enabled = fieldsEnabled,
                    onCheckedChange = { draft = draft.copy(useDeviceTimezone = it) },
                )
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    ExposedDropdownMenuBox(
                        expanded = tzMenuOpen,
                        onExpandedChange = { if (!draft.useDeviceTimezone && fieldsEnabled) tzMenuOpen = !tzMenuOpen },
                    ) {
                        OutlinedTextField(
                            value = draft.timezone,
                            onValueChange = {},
                            readOnly = true,
                            enabled = !draft.useDeviceTimezone && fieldsEnabled,
                            label = { Text(stringResource(R.string.profile_default_timezone)) },
                            supportingText = { Text(stringResource(R.string.profile_timezone_help)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tzMenuOpen) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, !draft.useDeviceTimezone).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = tzMenuOpen, onDismissRequest = { tzMenuOpen = false }) {
                            (COMMON_TIMEZONES + draft.timezone).distinct().forEach { tz ->
                                DropdownMenuItem(
                                    text = { Text(tz, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { draft = draft.copy(timezone = tz); tzMenuOpen = false },
                                )
                            }
                        }
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.profile_section_format)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceDropdown(
                        label = stringResource(R.string.profile_date_format),
                        options = DATE_FORMAT_OPTIONS.map { (value, res) -> value to stringResource(res) },
                        selected = draft.dateFormat,
                        enabled = fieldsEnabled,
                        supporting = stringResource(R.string.profile_preview, datePreview),
                        onSelected = { draft = draft.copy(dateFormat = it) },
                    )
                    ChoiceDropdown(
                        label = stringResource(R.string.profile_time_format),
                        options = TIME_FORMAT_OPTIONS.map { (value, res) -> value to stringResource(res) },
                        selected = draft.timeFormat,
                        enabled = fieldsEnabled,
                        supporting = stringResource(R.string.profile_preview, timePreview),
                        onSelected = { draft = draft.copy(timeFormat = it) },
                    )
                    ChoiceDropdown(
                        label = stringResource(R.string.profile_week_start),
                        options = WEEK_START_OPTIONS.map { (value, res) -> value.toString() to stringResource(res) },
                        selected = draft.weekStart.toString(),
                        enabled = fieldsEnabled,
                        onSelected = { draft = draft.copy(weekStart = it.toInt()) },
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.profile_section_holidays)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.profile_show_public_holidays),
                        description = stringResource(R.string.profile_show_public_holidays_hint),
                        checked = draft.publicHolidaysEnabled,
                        enabled = fieldsEnabled,
                        onCheckedChange = { draft = draft.copy(publicHolidaysEnabled = it) },
                    )
                    PublicHolidayStateSelector(
                        selectedStates = draft.germanStates,
                        enabled = fieldsEnabled && draft.publicHolidaysEnabled,
                        onSelectedStatesChange = { draft = draft.copy(germanStates = it) },
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.profile_section_default_calendars)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DefaultCalendarPicker(
                        label = stringResource(R.string.profile_default_event_calendar),
                        calendars = calendars,
                        selectedId = draft.defaultEventCalendarId,
                        enabled = fieldsEnabled,
                        onSelected = { draft = draft.copy(defaultEventCalendarId = it) },
                    )
                    DefaultCalendarPicker(
                        label = stringResource(R.string.profile_default_task_calendar),
                        calendars = calendars,
                        selectedId = draft.defaultTaskCalendarId,
                        enabled = fieldsEnabled,
                        onSelected = { draft = draft.copy(defaultTaskCalendarId = it) },
                    )
                    DefaultCalendarPicker(
                        label = stringResource(R.string.profile_default_memo_calendar),
                        calendars = calendars,
                        selectedId = draft.defaultMemoCalendarId,
                        enabled = fieldsEnabled,
                        onSelected = { draft = draft.copy(defaultMemoCalendarId = it) },
                    )
                }

            }

            DeviceCalendarSection()

            SettingsSection(title = stringResource(R.string.profile_section_security)) {
                val noneEnrolled = stringResource(R.string.biometric_unavailable_none_enrolled)
                val unsupported = stringResource(R.string.biometric_unavailable_unsupported)
                SettingsSwitchRow(
                    title = stringResource(R.string.biometric_setting_label),
                    description = stringResource(R.string.biometric_setting_hint),
                    checked = draft.biometricEnabled,
                    enabled = fieldsEnabled,
                    onCheckedChange = { wantEnabled ->
                        biometricNotice = null
                        if (!wantEnabled) {
                            draft = draft.copy(biometricEnabled = false)
                        } else when (BiometricAvailability.canAuthenticate(context)) {
                            BiometricAvailability.Availability.Available -> draft = draft.copy(biometricEnabled = true)
                            BiometricAvailability.Availability.NoneEnrolled -> biometricNotice = noneEnrolled
                            else -> biometricNotice = unsupported
                        }

                    },
                )
                biometricNotice?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
private fun PublicHolidayStateSelector(
    selectedStates: Set<String>,
    enabled: Boolean,
    onSelectedStatesChange: (Set<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val selectedLabel = if (selectedStates.isEmpty()) {
        stringResource(R.string.calendar_holidays_nationwide)
    } else {
        pluralStringResource(
            R.plurals.calendar_holidays_states_selected,
            selectedStates.size,
            selectedStates.size,
        )
    }
    OutlinedButton(
        onClick = { open = true },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(selectedLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (!open) return
    var draft by remember(selectedStates) { mutableStateOf(selectedStates) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.calendar_holidays_select_states)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.calendar_holidays_nationwide_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    GermanFederalStates.all.forEach { state ->
                        val checked = state.code in draft
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { selected ->
                                    draft = if (selected) draft + state.code else draft - state.code
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(state.name, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSelectedStatesChange(draft)
                open = false
            }) { Text(stringResource(R.string.tasks_field_save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { draft = emptySet() }) {
                    Text(stringResource(R.string.calendar_holidays_nationwide))
                }
                TextButton(onClick = { open = false }) {
                    Text(stringResource(R.string.tasks_field_cancel))
                }
            }
        },
    )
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
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled).fillMaxWidth(),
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
