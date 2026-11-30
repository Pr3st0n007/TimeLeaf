package com.timeleaf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.ui.Screen
import com.timeleaf.ui.shared.CALENDAR_COLOR_PRESETS
import com.timeleaf.ui.shared.CalendarColorPicker
import com.timeleaf.ui.shared.parseCalendarColorOrNull
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.isValidCalendarColor
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.util.userFacingErrorResource
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PendingInviteDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.InvitesListResult
import com.timeleaf.data.repository.InvitesRepository
import com.timeleaf.data.sync.MutationQueue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CalendarsUiState(
    val calendars: List<CalendarDto> = emptyList(),
    val pendingInvites: List<PendingInviteDto> = emptyList(),
    val ownerOptions: List<CalendarOwnerOption> = emptyList(),
    val loading: Boolean = true,
    val error: Int? = null,
)

/** A person or group that may own a new calendar; `null` id means the signed-in user. */
data class CalendarOwnerOption(val id: String?, val label: String, val isGroup: Boolean)

internal fun completeNotificationInvite(
    invite: PendingInviteDto,
    openInviteId: String?,
    notificationCalendarId: String?,
    onNotificationInviteAccepted: (() -> Unit)?,
): Boolean {
    if (invite.id != openInviteId || invite.calendarId != notificationCalendarId || onNotificationInviteAccepted == null) return false
    onNotificationInviteAccepted()
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InvitationSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        content()
    }
}

@HiltViewModel
class CalendarsViewModel @Inject constructor(
    private val api: TimeLeafApi,
    private val invitesRepository: InvitesRepository,
    private val calendarDao: CalendarDao,
    private val mutationQueue: MutationQueue,
) : ViewModel() {
    private val _state = MutableStateFlow(CalendarsUiState())
    val state: StateFlow<CalendarsUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val calsResp = api.getCalendars()
                val serverCals = calsResp.data ?: emptyList()
                
                // Load local dirty calendars (offline-created or pending sync)
                val localDirtyCals = calendarDao.getDirtyCalendars()
                    .filterNot { it.isDeleted }
                    .map { entity ->
                        CalendarDto(
                            id = entity.id,
                            ownerId = entity.ownerId,
                            name = entity.name,
                            color = entity.color,
                            description = entity.description,
                            isDefault = entity.isDefault,
                            createdAt = entity.createdAt.toString(),
                            updatedAt = entity.updatedAt.toString(),
                        )
                    }
                
                // Merge: server calendars + local dirty calendars (server takes precedence)
                val serverIds = serverCals.map { it.id }.toSet()
                val merged = serverCals + localDirtyCals.filter { it.id !in serverIds }
                
                val invitesResult = invitesRepository.listPending()
                val invites = (invitesResult as? InvitesListResult.Success)?.invites ?: emptyList()
                // Owner choices are optional extras; failing to load them must not fail the screen.
                val owners = runCatching {
                    val me = api.getMe().data?.id
                    val people = api.getPeople().data.orEmpty().filter { it.canManage && it.userId != me }
                    val groups = api.getGroups().data.orEmpty().filter { it.acceptedAt != null && it.role == "admin" }
                    people.map { CalendarOwnerOption("person:${it.id}", it.displayName, isGroup = false) } +
                        groups.map { CalendarOwnerOption("group:${it.id}", it.name, isGroup = true) }
                }.getOrDefault(emptyList())
                _state.value = CalendarsUiState(
                    calendars = merged,
                    pendingInvites = invites,
                    ownerOptions = owners,
                    loading = false,
                    error = calsResp.error?.let { apiErrorMessageResource(it.code) },
                )
            } catch (t: Throwable) {
                _state.update { it.copy(loading = false, error = userFacingErrorResource(t)) }
            }
        }
    }

    fun createCalendar(
        name: String,
        description: String?,
        color: String = CALENDAR_COLOR_PRESETS.first(),
        owner: String? = null,
        visibility: String = "full",
        onResult: (Int?) -> Unit,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) {
            onResult(R.string.edit_dialog_name_required)
            return
        }
        val normalizedColor = color.trim().uppercase()
        if (!isValidCalendarColor(normalizedColor)) {
            onResult(R.string.calendar_color_invalid)
            return
        }

        viewModelScope.launch {
            try {
                if (owner == null && visibility == "full") {
                    val calendarId = java.util.UUID.randomUUID().toString()
                    mutationQueue.enqueueCalendarCreate(
                        id = calendarId,
                        name = trimmedName,
                        color = normalizedColor,
                        description = description?.trim()?.ifBlank { null },
                    )
                } else {
                    // Owner and visibility are not part of the offline queue; create online.
                    val body = buildMap<String, Any?> {
                        put("name", trimmedName)
                        put("color", normalizedColor)
                        put("description", description?.trim()?.ifBlank { null })
                        put("default_visibility", visibility)
                        if (owner != null) put(if (owner.startsWith("group:")) "group_id" else "owner_id", owner.substringAfter(':'))
                    }
                    api.createCalendar(body).requiredData()
                }
                refresh()
                onResult(null)
            } catch (t: Throwable) {
                onResult(userFacingErrorResource(t))
            }
        }
    }

    fun deleteCalendar(
        calendarId: String,
        onResult: (Int?) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                mutationQueue.enqueueCalendarDelete(calendarId)
                refresh()
                onResult(null)
            } catch (t: Throwable) {
                onResult(userFacingErrorResource(t))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarsScreen(
    navController: NavController,
    openInviteId: String? = null,
    notificationCalendarId: String? = null,
    notificationId: String? = null,
    notificationOwner: String? = null,
    onNotificationOpened: (String, String) -> Unit = { _, _ -> },
    onNotificationTargetMissing: (() -> Unit)? = null,
    onNotificationInviteAccepted: (() -> Unit)? = null,
) {
    val vm: CalendarsViewModel = hiltViewModel()
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val currentUserId = remember(context) { SessionStore.userId(context) }
    var showInvites by remember { mutableStateOf(false) }
    var notificationError by remember { mutableStateOf(false) }
    // Saved so returning to this entry after the invitation was answered does not report it missing.
    var notificationOpened by rememberSaveable(openInviteId, notificationCalendarId) { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingDeleteCalendar by remember { mutableStateOf<CalendarDto?>(null) }

    LaunchedEffect(openInviteId, notificationCalendarId, notificationId, notificationOwner, currentUserId, state.pendingInvites, state.calendars, state.loading) {
        if (notificationId == null || notificationOwner == null) return@LaunchedEffect
        if (notificationOpened) return@LaunchedEffect
        val reportMissingTarget = {
            if (onNotificationTargetMissing != null) onNotificationTargetMissing() else notificationError = true
        }
        if (notificationOwner != currentUserId) {
            reportMissingTarget()
            return@LaunchedEffect
        }
        if (openInviteId != null) {
            if (state.loading) return@LaunchedEffect
            if (state.pendingInvites.any { it.id == openInviteId && it.calendarId == notificationCalendarId }) {
                showInvites = true
            } else {
                reportMissingTarget()
            }
        } else if (notificationCalendarId != null && !state.loading) {
            if (state.pendingInvites.any { it.calendarId == notificationCalendarId }) {
                showInvites = true
            } else {
                reportMissingTarget()
            }
        }
    }

    LaunchedEffect(showInvites, openInviteId, notificationId, notificationOwner, state.pendingInvites) {
        if (!showInvites || openInviteId == null || notificationId == null || notificationOwner == null ||
            notificationOpened || currentUserId != notificationOwner ||
            state.pendingInvites.none { it.id == openInviteId }) return@LaunchedEffect
        notificationOpened = true
        onNotificationOpened(notificationId, notificationOwner)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.calendars_title)) },
                navigationIcon = {
                    IconButton(onClick = { unsavedChangesGuard.requestLeave { navController.popBackStack() } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                actions = {
                    IconButton(onClick = { unsavedChangesGuard.requestLeave { navController.navigate(Screen.People.route) } }) { Icon(Icons.Default.People, contentDescription = stringResource(R.string.settings_people_groups)) }
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(R.string.calendars_create_action),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (state.pendingInvites.isNotEmpty()) {
                        BadgedBox(
                            badge = {
                                Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                                    Text(state.pendingInvites.size.toString())
                                }
                            },
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            IconButton(onClick = { showInvites = true }) {
                                Icon(
                                    Icons.Default.Email,
                                    contentDescription = stringResource(R.string.calendars_pending_invites),
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (notificationError) item {
                        Text(
                            stringResource(R.string.notification_target_unavailable),
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.calendars_list_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${state.calendars.size} calendars",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FilledTonalButton(onClick = { showCreateDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.calendars_create_action))
                            }
                        }
                    }

                    if (state.error != null) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.error?.let {
                                    Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                TextButton(onClick = { vm.refresh() }) {
                                    Icon(Icons.Default.Refresh, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.keep_retry))
                                }
                            }
                        }
                    }

                    if (state.calendars.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.calendars_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    items(state.calendars, key = { it.id }) { cal ->
                        val hasPending = state.pendingInvites.any { it.calendarId == cal.id }
                        CalendarRow(
                            calendar = cal,
                            hasPendingInvite = hasPending,
                            canDelete = cal.personalUserId == null && currentUserId != null && (cal.role == "owner" || cal.ownerId == currentUserId),
                            onClick = { navController.navigate("calendar_detail/${cal.id}") { launchSingleTop = true } },
                            onDelete = { pendingDeleteCalendar = cal },
                        )
                    }
                }
            }

            if (showInvites) {
                InvitationSheet(onDismiss = { showInvites = false }) {
                    InvitesScreen(
                        onDone = {
                            showInvites = false
                            vm.refresh()
                        },
                        onAccepted = { invite ->
                            completeNotificationInvite(invite, openInviteId, notificationCalendarId, onNotificationInviteAccepted)
                        },
                    )
                }
            }

            if (showCreateDialog) {
                CreateCalendarDialog(
                    ownerOptions = state.ownerOptions,
                    onDismiss = { showCreateDialog = false },
                    onSubmit = { name, description, color, owner, visibility, onResult ->
                        vm.createCalendar(name, description, color, owner, visibility) { error ->
                            onResult(error)
                            if (error == null) {
                                showCreateDialog = false
                            }
                        }
                    },
                )
            }

            pendingDeleteCalendar?.let { calendar ->
                DeleteCalendarDialog(
                    calendar = calendar,
                    onDismiss = { pendingDeleteCalendar = null },
                    onConfirm = { onResult ->
                        vm.deleteCalendar(calendar.id) { error ->
                            onResult(error)
                            if (error == null) {
                                pendingDeleteCalendar = null
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CalendarRow(
    calendar: CalendarDto,
    hasPendingInvite: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val color = parseCalendarColorOrNull(calendar.color) ?: MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp).height(40.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    calendar.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = calendar.description?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.calendars_no_description),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(
                            if (calendar.isDefault) R.string.calendars_label_default
                            else R.string.calendars_label_custom,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasPendingInvite) {
                        Text(
                            stringResource(R.string.calendars_label_invites),
                            color = MaterialTheme.colorScheme.tertiary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.calendars_delete_action) + ": " + calendar.name,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CreateCalendarDialog(
    ownerOptions: List<CalendarOwnerOption>,
    onDismiss: () -> Unit,
    onSubmit: (String, String?, String, String?, String, (Int?) -> Unit) -> Unit,
) {
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(CALENDAR_COLOR_PRESETS.first()) }
    var owner by remember { mutableStateOf<String?>(null) }
    var visibility by remember { mutableStateOf("full") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val isDirty = name.isNotBlank() || description.isNotBlank() || color != CALENDAR_COLOR_PRESETS.first() || owner != null || visibility != "full"
    val guardSaving = submitting
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(
            isDirty = isDirty,
            saving = guardSaving,
            discard = {
                name = ""
                description = ""
                color = CALENDAR_COLOR_PRESETS.first()
                owner = null
                visibility = "full"
            },
        )
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    AlertDialog(
        onDismissRequest = requestDismiss,
        title = { Text(stringResource(R.string.calendars_create_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.calendars_create_name_label)) },
                    singleLine = true,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = {
                        description = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.calendars_create_description_label)) },
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.calendar_color),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                CalendarColorPicker(value = color, onValueChange = { color = it; error = null }, enabled = !submitting)
                if (ownerOptions.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    val meLabel = stringResource(R.string.calendars_owner_me)
                    val personSuffix = stringResource(R.string.people_management_person)
                    val groupSuffix = stringResource(R.string.people_management_groups_tab)
                    SettingChoice(
                        stringResource(R.string.people_management_owner),
                        owner ?: "me",
                        listOf("me" to meLabel) + ownerOptions.map { (it.id ?: "me") to "${it.label} · ${if (it.isGroup) groupSuffix else personSuffix}" },
                        !submitting,
                    ) { owner = it.takeUnless { choice -> choice == "me" } }
                }
                Spacer(Modifier.height(12.dp))
                SettingChoice(stringResource(R.string.edit_dialog_default_visibility), visibility, localizedVisibilityChoices(), !submitting) { visibility = it }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            val nameRequiredError = R.string.edit_dialog_name_required
            Button(
                enabled = !submitting && isValidCalendarColor(color),
                onClick = {
                    if (name.isBlank()) {
                        error = nameRequiredError
                        return@Button
                    }
                    submitting = true
                    onSubmit(name, description.ifBlank { null }, color, owner, visibility) { submitError ->
                        submitting = false
                        error = submitError
                    }
                },
            ) {
                Text(stringResource(R.string.calendars_create_action))
            }
        },
        dismissButton = {
            TextButton(
                enabled = !submitting,
                onClick = requestDismiss,
            ) {
                Text(stringResource(R.string.calendars_create_cancel))
            }
        },
    )
}

@Composable
private fun DeleteCalendarDialog(
    calendar: CalendarDto,
    onDismiss: () -> Unit,
    onConfirm: ((Int?) -> Unit) -> Unit,
) {
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text(stringResource(R.string.calendars_delete_title)) },
        text = {
            Column {
                Text(stringResource(R.string.calendars_delete_message, calendar.name))
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !deleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    deleting = true
                    onConfirm { deleteError ->
                        deleting = false
                        error = deleteError
                    }
                },
            ) {
                Text(stringResource(R.string.calendars_delete_action))
            }
        },
        dismissButton = {
            TextButton(
                enabled = !deleting,
                onClick = onDismiss,
            ) {
                Text(stringResource(R.string.calendars_create_cancel))
            }
        },
    )
}
