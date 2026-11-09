package com.timeleaf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.CalendarMemberDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.CalendarMembersRepository
import com.timeleaf.data.repository.CalendarUpdateResult
import com.timeleaf.data.repository.InviteSendResult
import com.timeleaf.data.repository.InvitesRepository
import com.timeleaf.data.repository.MemberMutationResult
import com.timeleaf.data.repository.MembersResult
import com.timeleaf.ui.shared.CALENDAR_COLOR_PRESETS
import com.timeleaf.ui.shared.CalendarColorPicker
import com.timeleaf.ui.shared.parseCalendarColorOrNull
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.isValidCalendarColor
import com.timeleaf.ui.util.apiErrorMessageResource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/**
 * UI state for the calendar detail screen.
 *
 * Visibility of owner actions (rename role, remove, delete calendar) is
 * derived from [currentUserRole] which is computed by [CalendarDetailViewModel]
 * after the member list arrives. Until [currentUserId] is wired through
 * authentication, role inference falls back to matching the calendar owner.
 */
data class CalendarDetailUiState(
    val calendar: CalendarDto? = null,
    val members: List<CalendarMemberDto> = emptyList(),
    val currentUserRole: String? = null,
    val loading: Boolean = true,
    val errorCode: String? = null,
    val showInviteDialog: Boolean = false,
    val showEditDialog: Boolean = false,
)

@HiltViewModel
class CalendarDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: TimeLeafApi,
    private val membersRepository: CalendarMembersRepository,
    private val invitesRepository: InvitesRepository,
    private val calendarDao: CalendarDao,
) : ViewModel() {

    val calendarId: String = checkNotNull(savedStateHandle["calendarId"]) {
        "calendarId nav arg is required"
    }
    private var currentUserId: String? = null

    private val _state = MutableStateFlow(CalendarDetailUiState())
    val state: StateFlow<CalendarDetailUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, errorCode = null) }
            // Best-effort fetch of current user id for role inference.
            if (currentUserId == null) {
                try {
                    currentUserId = api.getMe().data?.id
                } catch (_: Throwable) { /* keep null; falls back to owner_id */ }
            }
            when (val r = membersRepository.listMembers(calendarId)) {
                is MembersResult.Success -> {
                    val role = inferRole(r.calendar, r.members, currentUserId)
                    _state.value = CalendarDetailUiState(
                        calendar = r.calendar,
                        members = r.members,
                        currentUserRole = role,
                        loading = false,
                    )
                }
                is MembersResult.Failure -> _state.update {
                    it.copy(loading = false, errorCode = r.code)
                }
            }
        }
    }

    /** Pure logic — exercised by unit tests. */
    internal fun inferRole(
        calendar: CalendarDto,
        members: List<CalendarMemberDto>,
        userId: String?,
    ): String? = inferCurrentUserRole(calendar, members, userId)

    fun isOwner(): Boolean = _state.value.currentUserRole == "owner"

    fun updateMemberRole(memberId: String, role: String) {
        viewModelScope.launch {
            val result = membersRepository.updateRole(calendarId, memberId, role, _state.value.calendar?.group_id)
            if (result is MemberMutationResult.Failure) {
                _state.update { it.copy(errorCode = result.code) }
            }
            if (result !is MemberMutationResult.Failure) refresh()
        }
    }

    fun removeMember(memberId: String) {
        viewModelScope.launch {
            val result = membersRepository.removeMember(calendarId, memberId, _state.value.calendar?.group_id)
            if (result is MemberMutationResult.Failure) {
                _state.update { it.copy(errorCode = result.code) }
            }
            if (result !is MemberMutationResult.Failure) refresh()
        }
    }

    fun openInviteDialog() = _state.update { it.copy(showInviteDialog = true) }
    fun closeInviteDialog() = _state.update { it.copy(showInviteDialog = false) }
    fun openEditDialog() = _state.update { it.copy(showEditDialog = true) }
    fun closeEditDialog() = _state.update { it.copy(showEditDialog = false) }

    fun sendInvite(username: String, role: String, onResult: (InviteSendResult) -> Unit) {
        viewModelScope.launch {
            val result = invitesRepository.sendInvite(calendarId, username, role)
            if (result is InviteSendResult.Success) refresh()
            onResult(result)
        }
    }

    fun saveCalendar(
        draft: CalendarEditDraft,
        onResult: (CalendarUpdateResult) -> Unit,
    ) {
        viewModelScope.launch {
            val result = membersRepository.updateCalendar(
                calendarId, draft.description, draft.durationMinutes, draft.startHour, draft.defaultVisibility,
                draft.defaultEventAssignment, draft.defaultTaskAssignment,
                name = draft.name, color = draft.color,
            )
            if (result is CalendarUpdateResult.Success) {
                // Keep the offline cache (calendar views, widgets) in step with the server.
                runCatching { calendarDao.getCalendarById(calendarId) }.getOrNull()?.let { local ->
                    calendarDao.upsert(
                        local.copy(
                            name = result.calendar.name,
                            color = result.calendar.color,
                            description = result.calendar.description,
                            updatedAt = runCatching { Instant.parse(result.calendar.updated_at) }.getOrDefault(local.updatedAt),
                        ),
                    )
                }
                refresh()
            }
            onResult(result)
        }
    }

    fun leaveCalendar(onDone: () -> Unit) {
        val me = currentUserId ?: return
        val myMember = _state.value.members.firstOrNull { it.user_id == me } ?: return
        viewModelScope.launch {
            val groupId = _state.value.calendar?.group_id
            val result = if (groupId != null) membersRepository.removeMember(calendarId, myMember.id, groupId)
            else membersRepository.leaveCalendar(calendarId)
            if (result is MemberMutationResult.Failure) _state.update { it.copy(errorCode = result.code) }
            else onDone()
        }
    }

    fun deleteCalendar(onDone: () -> Unit) {
        viewModelScope.launch {
            val result = membersRepository.deleteCalendar(calendarId)
            if (result is MemberMutationResult.Failure) _state.update { it.copy(errorCode = result.code) }
            else onDone()
        }
    }

    fun isUsernameValid(username: String) = invitesRepository.isValidUsername(username)
}

/** Values collected by [EditCalendarDialog]. */
data class CalendarEditDraft(
    val name: String,
    val color: String,
    val description: String?,
    val durationMinutes: Int,
    val startHour: Int,
    val defaultVisibility: String,
    val defaultEventAssignment: String,
    val defaultTaskAssignment: String,
)

/**
 * Top-level pure helper for inferring the current user's role on a calendar.
 * Extracted so unit tests do not need to instantiate a Hilt-managed
 * ViewModel (which requires a Main dispatcher and a real Application graph).
 */
fun inferCurrentUserRole(
    calendar: CalendarDto,
    members: List<CalendarMemberDto>,
    userId: String?,
): String? {
    val uid = userId ?: return null
    members.firstOrNull { it.user_id == uid }?.let {
        return if (it.accepted_at == null) null else calendar.role ?: it.role
    }
    calendar.role?.takeIf { it in setOf("owner", "member", "reader") }?.let { return it }
    return if (calendar.owner_id == uid) "owner" else null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarDetailScreen(navController: NavController) {
    val vm: CalendarDetailViewModel = hiltViewModel()
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val state by vm.state.collectAsState()
    val cal = state.calendar
    val isOwner = state.currentUserRole == "owner"
    val isPersonal = cal?.personal_user_id != null
    var pendingMemberRemoval by remember { mutableStateOf<CalendarMemberDto?>(null) }
    var showGroupManagement by remember { mutableStateOf(false) }
    var showReminders by remember { mutableStateOf(false) }
    if (showReminders) CalendarRemindersDialog(calendarId = cal?.id, isOwner = isOwner, onDismiss = { showReminders = false })
    if (showGroupManagement) PeopleManagementDialog(initialGroupId = cal?.group_id, onOpenCalendar = { id -> showGroupManagement = false; navController.navigate("calendar_detail/$id") }, onDismiss = { showGroupManagement = false; vm.refresh() })

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        cal?.name ?: stringResource(R.string.calendar_detail_loading),
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { unsavedChangesGuard.requestLeave { navController.popBackStack() } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    if (isOwner) {
                        if (cal != null) IconButton(onClick = { if (cal.group_id != null) showGroupManagement = true else vm.openInviteDialog() }) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.calendar_detail_invite))
                        }
                        TextButton(onClick = { vm.openEditDialog() }) {
                            Text(stringResource(R.string.calendar_detail_edit), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Color strip under header
            val colorParsed = cal?.let { parseCalendarColorOrNull(it.color) }
                ?: MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(colorParsed),
            )

            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                return@Column
            }
            if (cal == null) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        state.errorCode?.let { context.getString(apiErrorMessageResource(it)) }
                            ?: stringResource(R.string.common_error_generic),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = vm::refresh) { Text(stringResource(R.string.keep_retry)) }
                }
                return@Column
            }

            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
            state.errorCode?.let {
                Text(context.getString(apiErrorMessageResource(it)), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp))
                TextButton(onClick = vm::refresh) { Text(stringResource(R.string.keep_retry)) }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth(),
                color = MaterialTheme.colorScheme.background,
                enabled = isOwner,
                onClick = { vm.openEditDialog() },
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (isPersonal) "Personal calendar" else "Shared calendar",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        cal.description?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.calendar_detail_description_hint),
                        color = if (cal.description.isNullOrBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }

                    TextButton(onClick = { showReminders = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Icon(Icons.Default.NotificationsNone, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.reminder_settings_title))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.calendar_detail_members) + " · ${state.members.size}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
                items(state.members, key = { it.id }) { m ->
                    MemberRow(
                        member = m,
                        showOwnerActions = isOwner,
                        canChangeRole = cal.group_id == null,
                        canTransferOwnership = !isPersonal && cal.group_id == null,
                        canRemoveMember = !isPersonal || m.user_id != cal.personal_user_id,
                        onRoleChange = { newRole -> vm.updateMemberRole(m.id, newRole) },
                        onRemove = { pendingMemberRemoval = m },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            // Footer: leave / delete
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (isOwner && !isPersonal) {
                TextButton(
                    onClick = { vm.deleteCalendar { navController.popBackStack() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                ) {
                    Text(
                        stringResource(R.string.calendar_detail_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else if (!isOwner) {
                TextButton(
                    onClick = { vm.leaveCalendar { navController.popBackStack() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                ) {
                    Text(
                        stringResource(R.string.calendar_detail_leave),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (state.showInviteDialog) {
        InviteDialog(
            onDismiss = { vm.closeInviteDialog() },
            onSubmit = { username, role, onResult -> vm.sendInvite(username, role) { result -> onResult(result) } },
            validateUsername = { vm.isUsernameValid(it) },
        )
    }
    pendingMemberRemoval?.let { member ->
        AlertDialog(
            onDismissRequest = { pendingMemberRemoval = null },
            title = { Text(stringResource(R.string.member_remove_confirm_title)) },
            text = { Text(stringResource(R.string.member_remove_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeMember(member.id)
                    pendingMemberRemoval = null
                }) {
                    Text(stringResource(R.string.member_action_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingMemberRemoval = null }) {
                    Text(stringResource(R.string.tasks_cancel))
                }
            },
        )
    }
    if (state.showEditDialog && cal != null) {
        EditCalendarDialog(
            calendar = cal,
            onDismiss = { vm.closeEditDialog() },
            onSubmit = { draft, onResult ->
                vm.saveCalendar(draft) { r ->
                    onResult(r)
                    if (r is CalendarUpdateResult.Success) vm.closeEditDialog()
                }
            },
        )
    }
}

@Composable
private fun MemberRow(
    member: CalendarMemberDto,
    showOwnerActions: Boolean,
    canChangeRole: Boolean,
    canTransferOwnership: Boolean,
    canRemoveMember: Boolean,
    onRoleChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Avatar circle with monogram
        val monogram = (member.display_name ?: member.email ?: "?").trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(monogram, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                member.display_name ?: member.email ?: "?",
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            member.email?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            RoleChip(member.role)
        }
        if (showOwnerActions && (canChangeRole || canTransferOwnership || canRemoveMember)) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.member_actions_label) + ": " + (member.display_name ?: member.email ?: "?"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    if (canChangeRole && member.role != "member") {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.member_action_make_member)) },
                            onClick = { menuOpen = false; onRoleChange("member") },
                        )
                    }
                    if (canChangeRole && member.role != "reader") {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.member_action_make_reader)) },
                            onClick = { menuOpen = false; onRoleChange("reader") },
                        )
                    }
                    if (canTransferOwnership && member.role != "owner") {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.member_action_make_owner)) },
                            onClick = { menuOpen = false; onRoleChange("owner") },
                        )
                    }
                    if (canRemoveMember) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.member_action_remove)) },
                            onClick = { menuOpen = false; onRemove() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleChip(role: String) {
    val (label, color) = when (role) {
        "owner" -> stringResource(R.string.role_owner) to MaterialTheme.colorScheme.primary
        "reader" -> stringResource(R.string.role_reader) to MaterialTheme.colorScheme.onSurfaceVariant
        else -> stringResource(R.string.role_member) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = color.copy(alpha = 0.15f),
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun InviteDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String, (InviteSendResult) -> Unit) -> Unit,
    validateUsername: (String) -> Boolean,
) {
    val context = LocalContext.current
    var username by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("reader") }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = username.isNotBlank() || role != "reader", saving = sending, discard = { username = ""; role = "reader" })
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }
    val invalidUsername = stringResource(R.string.invite_dialog_username_invalid)
    val userNotFound = stringResource(R.string.invite_dialog_user_not_found)
    val alreadyMember = stringResource(R.string.invite_dialog_already_member)

    AlertDialog(
        onDismissRequest = requestDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(stringResource(R.string.invite_dialog_title)) },
        text = {
            Column {
                SettingChoice(
                    label = stringResource(R.string.invite_dialog_calendar_role),
                    value = role,
                    choices = listOf(
                        "reader" to stringResource(R.string.role_reader),
                        "member" to stringResource(R.string.role_member),
                    ),
                    enabled = !sending,
                    onChange = { role = it },
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; error = null },
                    label = { Text(stringResource(R.string.invite_dialog_username)) },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!validateUsername(username)) {
                        error = invalidUsername
                        return@Button
                    }
                    sending = true
                    onSubmit(username, role) { result ->
                        sending = false
                        when (result) {
                            is InviteSendResult.Success -> onDismiss()
                            InviteSendResult.InvalidUsername -> error = invalidUsername
                            is InviteSendResult.Failure -> error = when (result.code) {
                                "RESOURCE_NOT_FOUND" -> userNotFound
                                "CONFLICT" -> alreadyMember
                                else -> context.getString(apiErrorMessageResource(result.code))
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                enabled = !sending,
            ) { Text(stringResource(R.string.invite_dialog_send)) }
        },
        dismissButton = {
            TextButton(onClick = requestDismiss, enabled = !sending) {
                Text(stringResource(R.string.invite_dialog_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun EditCalendarDialog(
    calendar: CalendarDto,
    onDismiss: () -> Unit,
    onSubmit: (CalendarEditDraft, (CalendarUpdateResult) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    var name by remember { mutableStateOf(calendar.name) }
    val initialColor = remember(calendar.id) { calendar.color.ifBlank { CALENDAR_COLOR_PRESETS.first() } }
    var color by remember { mutableStateOf(initialColor) }
    var description by remember { mutableStateOf(calendar.description ?: "") }
    var duration by remember { mutableStateOf((calendar.default_event_duration_minutes ?: 60).toString()) }
    var startHour by remember { mutableStateOf((calendar.default_event_start_hour ?: 12).toString()) }
    var visibility by remember { mutableStateOf(calendar.default_visibility ?: "full") }
    var eventAssignment by remember { mutableStateOf(calendar.default_event_assignment ?: if (calendar.personal_user_id != null) "creator" else "all") }
    var taskAssignment by remember { mutableStateOf(calendar.default_task_assignment ?: if (calendar.personal_user_id != null) "creator" else "all") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val originalDescription = calendar.description.orEmpty()
    val originalDuration = (calendar.default_event_duration_minutes ?: 60).toString()
    val originalStartHour = (calendar.default_event_start_hour ?: 12).toString()
    val originalVisibility = calendar.default_visibility ?: "full"
    val originalEventAssignment = calendar.default_event_assignment ?: if (calendar.personal_user_id != null) "creator" else "all"
    val originalTaskAssignment = calendar.default_task_assignment ?: if (calendar.personal_user_id != null) "creator" else "all"
    val isDirty = name != calendar.name || color != initialColor || description != originalDescription ||
        duration != originalDuration || startHour != originalStartHour || visibility != originalVisibility ||
        eventAssignment != originalEventAssignment || taskAssignment != originalTaskAssignment
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = saving, discard = {
            name = calendar.name
            color = initialColor
            description = originalDescription
            duration = originalDuration
            startHour = originalStartHour
            visibility = originalVisibility
            eventAssignment = originalEventAssignment
            taskAssignment = originalTaskAssignment
        })
    }
    DisposableEffect(unsavedChangesGuard, calendar.id) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    AlertDialog(
        onDismissRequest = requestDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(stringResource(R.string.edit_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120); error = null },
                    label = { Text(stringResource(R.string.calendars_create_name_label)) },
                    isError = name.isBlank(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.calendar_color),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                CalendarColorPicker(value = color, onValueChange = { color = it; error = null })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.edit_dialog_description)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = duration,
                    onValueChange = { duration = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.edit_dialog_duration)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = startHour,
                    onValueChange = { startHour = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.edit_dialog_start_hour)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                SettingChoice(stringResource(R.string.edit_dialog_default_visibility), visibility, localizedVisibilityChoices()) { visibility = it }
                val creatorLabel = stringResource(R.string.edit_dialog_assign_creator)
                val allLabel = stringResource(R.string.edit_dialog_assign_all)
                val nobodyLabel = stringResource(R.string.edit_dialog_assign_none)
                val assignmentChoices = buildList {
                    add("creator" to creatorLabel)
                    if (calendar.personal_user_id == null) add("all" to allLabel)
                    add("none" to nobodyLabel)
                }
                SettingChoice(stringResource(R.string.edit_dialog_default_attendees), eventAssignment, assignmentChoices) { eventAssignment = it }
                SettingChoice(stringResource(R.string.edit_dialog_default_assignees), taskAssignment, assignmentChoices) { taskAssignment = it }
            }
        },
        confirmButton = {
            val nameRequired = stringResource(R.string.edit_dialog_name_required)
            val colorInvalid = stringResource(R.string.calendar_color_invalid)
            val durationInvalid = stringResource(R.string.edit_dialog_duration_invalid)
            val hourInvalid = stringResource(R.string.edit_dialog_start_hour_invalid)
            Button(
                onClick = {
                    val dur = duration.toIntOrNull()
                    val hour = startHour.toIntOrNull()
                    if (name.isBlank()) {
                        error = nameRequired; return@Button
                    }
                    if (!isValidCalendarColor(color)) {
                        error = colorInvalid; return@Button
                    }
                    if (dur == null || dur !in 1..1440) {
                        error = durationInvalid; return@Button
                    }
                    if (hour == null || hour !in 0..23) {
                        error = hourInvalid; return@Button
                    }
                    val draft = CalendarEditDraft(
                        name = name.trim(),
                        color = color.trim().uppercase(),
                        description = description,
                        durationMinutes = dur,
                        startHour = hour,
                        defaultVisibility = visibility,
                        defaultEventAssignment = eventAssignment,
                        defaultTaskAssignment = taskAssignment,
                    )
                    saving = true
                    onSubmit(draft) { result ->
                        saving = false
                        if (result is CalendarUpdateResult.Failure) {
                            error = context.getString(apiErrorMessageResource(result.code))
                        }
                    }
                },
                enabled = !saving,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) { Text(stringResource(R.string.edit_dialog_save)) }
        },
        dismissButton = {
            TextButton(onClick = requestDismiss, enabled = !saving) {
                Text(stringResource(R.string.edit_dialog_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
