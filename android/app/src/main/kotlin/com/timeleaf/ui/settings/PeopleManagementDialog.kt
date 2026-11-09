package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.data.auth.SessionStore
import androidx.compose.ui.res.stringResource
import com.timeleaf.R
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.*
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import kotlinx.coroutines.launch
import com.timeleaf.data.repository.toApiError
import retrofit2.HttpException

@Composable
internal fun localizedVisibilityChoices(): List<Pair<String, String>> = listOf(
    "none" to stringResource(R.string.visibility_choice_none),
    "busy" to stringResource(R.string.visibility_choice_busy),
    "title" to stringResource(R.string.visibility_choice_title),
    "full" to stringResource(R.string.visibility_choice_full),
)

internal fun <Value> ApiResponse<Value>.requiredData(): Value {
    error?.let { throw ApiFailureException(it.code) }
    return checkNotNull(data) { "No data returned" }
}

@Composable
internal fun SettingChoice(label: String, value: String, choices: List<Pair<String, String>>, enabled: Boolean = true, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(enabled = enabled, onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                Text(choices.firstOrNull { it.first == value }?.second ?: stringResource(R.string.people_management_select), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (id, name) -> DropdownMenuItem(enabled = enabled, text = { Text(name) }, onClick = { expanded = false; onChange(id) }) }
            }
        }
    }
}

internal fun canEditManagedProfile(person: PersonDto): Boolean = person.can_manage && person.user_id == null

internal fun isLastAcceptedAdmin(member: GroupMemberDto, members: List<GroupMemberDto>): Boolean =
    member.role == "admin" && member.accepted_at != null &&
        members.count { it.role == "admin" && it.accepted_at != null } <= 1

internal fun selectedManagementGroup(groups: List<GroupDto>, selectedId: String): String =
    groups.firstOrNull { it.id == selectedId && it.accepted_at != null }?.id
        ?: groups.firstOrNull { it.accepted_at != null }?.id.orEmpty()

internal fun selectedManagementProfile(people: List<PersonDto>, selectedId: String): String =
    people.firstOrNull { it.id == selectedId && it.can_manage }?.id
        ?: people.firstOrNull { it.can_manage }?.id
        ?: people.firstOrNull { it.id == selectedId }?.id
        ?: people.firstOrNull()?.id.orEmpty()

internal fun availablePersonManagers(people: List<PersonDto>, profileId: String, managers: List<PersonManagerDto>): List<PersonDto> =
    people.filter { person -> person.id != profileId && person.user_id != null && managers.none { it.manager_id == person.id } }

internal data class PersonManagementDetails(val profileId: String, val shares: List<PersonShareDto>, val managers: List<PersonManagerDto>)

internal suspend fun loadPersonManagementDetails(api: TimeLeafApi, person: PersonDto?): PersonManagementDetails {
    if (person == null || !person.can_manage) return PersonManagementDetails(person?.id.orEmpty(), emptyList(), emptyList())
    val managers = api.getPersonManagers(person.id).requiredData()
    return PersonManagementDetails(person.id, api.getPersonShares(person.id).requiredData(), managers)
}

private data class ManagementConfirmation(val title: String, val message: String, val action: String, val submit: suspend () -> Unit)
private data class ManagementRename(val title: String, val value: String, val limit: Int, val submit: suspend (String) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleManagementDialog(initialGroupId: String? = null, onOpenCalendar: ((String) -> Unit)? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val deps = remember(context) { context.uiDeps() }
    val api = deps.api()
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupDto>>(emptyList()) }
    var members by remember { mutableStateOf<List<GroupMemberDto>>(emptyList()) }
    var shares by remember { mutableStateOf<List<PersonShareDto>>(emptyList()) }
    var managers by remember { mutableStateOf<List<PersonManagerDto>>(emptyList()) }
    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var profileId by remember { mutableStateOf("") }
    var groupId by remember { mutableStateOf(initialGroupId.orEmpty()) }
    var inviteCalendarRole by remember(groupId) { mutableStateOf("reader") }
    var tab by remember { mutableIntStateOf(if (initialGroupId == null) 0 else 1) }
    var personName by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var inviteUsername by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var calendarName by remember { mutableStateOf("") }
    var calendarOwner by remember { mutableStateOf("") }
    var calendarVisibility by remember { mutableStateOf("full") }
    var calendarOwnerBaseline by remember { mutableStateOf("") }
    var calendarVisibilityBaseline by remember { mutableStateOf("full") }
    var managementBaselineReady by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<String?>(null) }
    var detailsReady by remember { mutableStateOf(false) }
    var requestVersion by remember { mutableIntStateOf(0) }
    var confirmation by remember { mutableStateOf<ManagementConfirmation?>(null) }
    var rename by remember { mutableStateOf<ManagementRename?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    val isDirty = personName.isNotBlank() || groupName.isNotBlank() || inviteUsername.isNotBlank() || inviteCalendarRole != "reader" ||
        username.isNotBlank() || password.isNotBlank() || calendarName.isNotBlank() ||
        calendarOwner != calendarOwnerBaseline || calendarVisibility != calendarVisibilityBaseline ||
        (rename != null && renameDraft != rename?.value)
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy && isDirty, discard = {
            personName = ""
            groupName = ""
            inviteUsername = ""
            inviteCalendarRole = "reader"
            username = ""
            password = ""
            calendarName = ""
            calendarOwner = calendarOwnerBaseline
            calendarVisibility = calendarVisibilityBaseline
            renameDraft = rename?.value.orEmpty()
        })
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    suspend fun refresh(version: Int) {
        detailsReady = false
        val requestedProfileId = profileId
        val requestedGroupId = groupId
        val nextPeople = api.getPeople().requiredData()
        val nextGroups = api.getGroups().requiredData()
        val nextProfileId = selectedManagementProfile(nextPeople, requestedProfileId)
        val nextGroupId = selectedManagementGroup(nextGroups, requestedGroupId)
        val nextDetails = loadPersonManagementDetails(api, nextPeople.firstOrNull { it.id == nextProfileId })
        val nextMembers = if (nextGroupId.isNotBlank()) api.getGroupMembers(nextGroupId).requiredData() else emptyList()
        val nextCalendars = api.getCalendars().requiredData()
        if (version != requestVersion || profileId != requestedProfileId || groupId != requestedGroupId) return
        people = nextPeople; groups = nextGroups; profileId = nextProfileId; groupId = nextGroupId
        shares = nextDetails.shares; managers = nextDetails.managers; members = nextMembers; calendars = nextCalendars
        val owners = nextPeople.filter { it.can_manage }.map { "person:${it.id}" } + nextGroups.filter { it.accepted_at != null && it.role == "admin" }.map { "group:${it.id}" }
        if (calendarOwner !in owners) calendarOwner = owners.firstOrNull().orEmpty()
        if (!managementBaselineReady) {
            calendarOwnerBaseline = calendarOwner
            calendarVisibilityBaseline = calendarVisibility
            managementBaselineReady = true
        }
        detailsReady = true
    }
    fun run(message: String? = null, reconcile: Boolean = true, operation: suspend () -> Unit) {
        busy = true; error = null; success = null
        detailsReady = false; shares = emptyList(); managers = emptyList()
        val version = ++requestVersion
        scope.launch {
            var completed = false
            try {
                operation()
                completed = true
                if (reconcile) deps.syncRepository().pullAll(force = true)
                refresh(version)
                if (version == requestVersion) success = message
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (version == requestVersion) {
                    error = if (completed && message != null) {
                        "$message. ${context.getString(R.string.people_management_refresh_failed)}"
                    } else context.userFacingErrorMessage(failure)
                }
            } finally { if (version == requestVersion) busy = false }
        }
    }
    LaunchedEffect(Unit) { run(reconcile = false) {} }
    LaunchedEffect(profileId, groupId, tab) { password = ""; username = ""; inviteUsername = ""; rename = null; confirmation = null }
    val profile = people.firstOrNull { it.id == profileId }
    val group = groups.firstOrNull { it.id == groupId }
    val selfPersonId = people.firstOrNull { it.user_id == SessionStore.userId(context) }?.id

    Dialog(onDismissRequest = requestDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                TopAppBar(title = { Text(stringResource(R.string.people_management_title)) }, navigationIcon = {
                    IconButton(enabled = !busy, onClick = requestDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.people_management_close)) }
                })
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf(
                        stringResource(R.string.people_management_people_tab),
                        stringResource(R.string.people_management_groups_tab),
                        stringResource(R.string.people_management_calendars_tab),
                    ).forEachIndexed { index, label ->
                        Tab(
                            selected = tab == index,
                            enabled = !busy,
                            onClick = {
                                unsavedChangesGuard.requestLeave {
                                    tab = index
                                    error = null
                                    success = null
                                }
                            },
                            text = { Text(label) },
                        )
                    }
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                        TextButton(enabled = !busy, onClick = { run {} }) { Text(stringResource(R.string.people_management_refresh)) }
                    }
                    success?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    when (tab) {
                        0 -> {
                            if (!busy && people.isEmpty()) Text(stringResource(R.string.people_management_no_people))
                            SettingChoice(stringResource(R.string.people_management_person), profileId, people.map { it.id to it.display_name }, !busy) { id ->
                                unsavedChangesGuard.requestLeave {
                                    profileId = id
                                    shares = emptyList()
                                    run(reconcile = false) {}
                                }
                            }
                            profile?.takeIf { detailsReady }?.let { person ->
                                Text(person.display_name, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(if (person.user_id == null) R.string.people_management_managed_profile else R.string.people_management_login_active))
                                Text(stringResource(if (person.can_manage) R.string.people_management_can_manage else R.string.people_management_read_only))
                                if (canEditManagedProfile(person)) {
                                    Row {
                                        IconButton(enabled = !busy, onClick = {
                                            renameDraft = person.display_name
                                            rename = ManagementRename(context.getString(R.string.people_management_rename_profile_cd, person.display_name), person.display_name, 120) { value -> api.renamePerson(person.id, mapOf("display_name" to value)).requiredData() }
                                        }) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.people_management_rename_profile_cd, person.display_name)) }
                                        IconButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation(
                                                context.getString(R.string.people_management_delete_profile_title, person.display_name),
                                                context.getString(R.string.people_management_delete_profile_body),
                                                context.getString(R.string.keep_delete_memo),
                                            ) {
                                                check(api.deletePerson(person.id).requiredData()["deleted"] == true)
                                                people = emptyList(); shares = emptyList(); calendars = emptyList(); members = emptyList()
                                            }
                                        }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.people_management_delete_profile_cd, person.display_name)) }
                                    }
                                }
                                if (person.can_manage) {
                                    HorizontalDivider()
                                    Text(stringResource(R.string.people_management_calendar_privacy), style = MaterialTheme.typography.titleSmall)
                                    people.filter { it.id != person.id }.forEach { recipient ->
                                        SettingChoice(stringResource(R.string.visibility_for_person, recipient.display_name), shares.firstOrNull { it.recipient_id == recipient.id }?.visibility ?: "none", localizedVisibilityChoices(), !busy) { visibility ->
                                            run(context.getString(R.string.people_management_privacy_updated)) { api.setPersonShare(person.id, mapOf("recipient_id" to recipient.id, "visibility" to visibility)).requiredData() }
                                        }
                                    }
                                    Text(stringResource(R.string.people_management_managers), style = MaterialTheme.typography.titleSmall)
                                    if (managers.isEmpty()) Text(stringResource(R.string.people_management_no_managers))
                                    managers.forEach { manager ->
                                        ListItem(
                                            headlineContent = { Text(manager.display_name + if (manager.manager_id == selfPersonId) " (You)" else "") },
                                            supportingContent = { Text(stringResource(if (manager.can_revoke) R.string.people_management_manager else R.string.people_management_protected_manager)) },
                                            trailingContent = {
                                                if (manager.can_revoke) IconButton(enabled = !busy, onClick = {
                                                    confirmation = ManagementConfirmation(
                                                        context.getString(R.string.people_management_revoke_title, manager.display_name),
                                                        context.getString(R.string.people_management_revoke_body, manager.display_name, person.display_name),
                                                        context.getString(R.string.people_management_revoke_action),
                                                    ) {
                                                        check(api.removePersonManager(person.id, manager.manager_id).requiredData()["deleted"] == true)
                                                    }
                                                }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.people_management_revoke_cd, manager.display_name)) }
                                            },
                                        )
                                    }
                                    SettingChoice(stringResource(R.string.people_management_add_manager), "", availablePersonManagers(people, person.id, managers).map { it.id to it.display_name }, !busy) { id ->
                                        val managerName = people.first { it.id == id }.display_name
                                        confirmation = ManagementConfirmation(
                                            context.getString(R.string.people_management_add_manager_title, managerName),
                                            context.getString(R.string.people_management_add_manager_body, person.display_name),
                                            context.getString(R.string.people_management_add_manager),
                                        ) {
                                            api.addPersonManager(person.id, mapOf("manager_id" to id)).requiredData()
                                        }
                                    }
                                    if (person.user_id == null) {
                                        Text(stringResource(R.string.people_management_activate_login), style = MaterialTheme.typography.titleSmall)
                                        OutlinedTextField(value = username, onValueChange = { username = it.take(40) }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.people_management_profile_username)) }, supportingText = { Text(stringResource(R.string.people_management_username_rules)) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = password, onValueChange = { password = it.take(128) }, enabled = !busy, singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.people_management_profile_password)) }, supportingText = { Text(stringResource(R.string.setup_password_rules)) }, modifier = Modifier.fillMaxWidth())
                                        Button(enabled = !busy && username.trim().matches(Regex("[a-zA-Z0-9._-]{3,40}")) && password.length in 12..128, onClick = {
                                            val credentials = mapOf("username" to username.trim(), "password" to password)
                                            run(context.getString(R.string.people_management_login_activated)) { api.activatePerson(person.id, credentials).requiredData(); password = ""; username = "" }
                                        }) { Text(stringResource(R.string.people_management_activate_login)) }
                                    }
                                    if (person.can_release && person.user_id != null) {
                                        TextButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation(
                                                context.getString(R.string.people_management_release_title, person.display_name),
                                                context.getString(R.string.people_management_release_body),
                                                context.getString(R.string.people_management_release_profile),
                                            ) {
                                                check(api.releasePerson(person.id).requiredData()["released"] == true)
                                                shares = emptyList(); people = emptyList(); calendars = emptyList()
                                            }
                                        }) { Text(stringResource(R.string.people_management_release_profile)) }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text(stringResource(R.string.people_management_new_profile), style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = personName, onValueChange = { personName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.people_management_person_name)) }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && personName.isNotBlank(), onClick = {
                                val name = personName.trim()
                                run(context.getString(R.string.people_management_profile_created)) { profileId = api.createPerson(mapOf("display_name" to name)).requiredData().id; personName = "" }
                            }) { Text(stringResource(R.string.people_management_create_profile)) }
                        }
                        1 -> {
                            groups.filter { it.accepted_at == null }.forEach { invitation ->
                                Text(invitation.name, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.people_management_invitation_pending, invitation.role))
                                Row {
                                    TextButton(enabled = !busy, onClick = { run(context.getString(R.string.people_management_invitation_accepted)) { api.respondGroup(invitation.id, mapOf("accept" to true)).requiredData(); groupId = invitation.id } }) { Text(stringResource(R.string.people_management_accept)) }
                                    TextButton(enabled = !busy, onClick = { run(context.getString(R.string.people_management_invitation_declined)) { api.respondGroup(invitation.id, mapOf("accept" to false)).requiredData() } }) { Text(stringResource(R.string.people_management_decline)) }
                                }
                            }
                            if (!busy && groups.none { it.accepted_at != null }) Text(stringResource(R.string.people_management_no_groups))
                            SettingChoice(stringResource(R.string.people_management_groups_tab), groupId, groups.filter { it.accepted_at != null }.map { it.id to it.name }, !busy) { id ->
                                unsavedChangesGuard.requestLeave {
                                    groupId = id
                                    members = emptyList()
                                    run(reconcile = false) {}
                                }
                            }
                            group?.takeIf { detailsReady }?.let { selected ->
                                Text(selected.name, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.people_management_your_role, selected.role))
                                if (selected.role == "admin") {
                                    Row {
                                        IconButton(enabled = !busy, onClick = {
                                            renameDraft = selected.name
                                            rename = ManagementRename(context.getString(R.string.people_management_rename_group_cd, selected.name), selected.name, 120) { value -> api.renameGroup(selected.id, mapOf("name" to value)).requiredData() }
                                        }) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.people_management_rename_group_cd, selected.name)) }
                                        IconButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation(context.getString(R.string.people_management_delete_group_title, selected.name), context.getString(R.string.people_management_delete_group_body), context.getString(R.string.keep_delete_memo)) {
                                                check(api.deleteGroup(selected.id).requiredData()["deleted"] == true)
                                                groups = emptyList(); members = emptyList(); calendars = emptyList()
                                            }
                                        }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.people_management_delete_person, selected.name)) }
                                    }
                                }
                                Text(stringResource(R.string.people_management_members), style = MaterialTheme.typography.titleSmall)
                                if (!busy && members.isEmpty()) Text(stringResource(R.string.people_management_no_members))
                                members.forEach { member ->
                                    val self = member.person_id == selfPersonId
                                    val lastAdmin = isLastAcceptedAdmin(member, members)
                                    Text(if (self) stringResource(R.string.people_management_member_is_you, member.display_name) else member.display_name, style = MaterialTheme.typography.titleSmall)
                                    Text(stringResource(R.string.people_management_invitation_or_joined, member.role, stringResource(if (member.accepted_at == null) R.string.people_management_invitation_pending_status else R.string.people_management_joined_status)))
                                    if (lastAdmin) Text(stringResource(R.string.people_management_last_admin), style = MaterialTheme.typography.bodySmall)
                                    if (selected.role == "admin") {
                                        SettingChoice(stringResource(R.string.people_management_role_for, member.display_name), member.role, listOf(
                                            "member" to stringResource(R.string.people_management_member_role),
                                            "admin" to stringResource(R.string.people_management_admin_role),
                                        ), !busy && !lastAdmin) { role ->
                                            run(context.getString(R.string.people_management_role_updated)) { api.changeGroupRole(selected.id, member.id, mapOf("role" to role)).requiredData() }
                                        }
                                        if (member.role == "member" && member.accepted_at != null) {
                                            SettingChoice(stringResource(R.string.people_management_calendar_role), member.calendar_role, listOf(
                                                "reader" to stringResource(R.string.role_reader),
                                                "editor" to stringResource(R.string.role_member),
                                            ), !busy) { calendarRole ->
                                                run(context.getString(R.string.people_management_role_updated)) {
                                                    api.changeGroupRole(selected.id, member.id, mapOf("calendar_role" to calendarRole)).requiredData()
                                                }
                                            }
                                        }
                                    }
                                    if (selected.role == "admin" || self) {
                                        val action = when {
                                            member.accepted_at == null -> stringResource(R.string.people_management_cancel_invitation)
                                            self -> stringResource(R.string.people_management_leave_group)
                                            else -> stringResource(R.string.people_management_remove_member)
                                        }
                                        TextButton(enabled = !busy && !lastAdmin, onClick = {
                                            confirmation = ManagementConfirmation(
                                                action,
                                                if (member.accepted_at == null) context.getString(R.string.people_management_cancel_invitation_body, member.display_name)
                                                else context.getString(R.string.people_management_remove_member_body, member.display_name),
                                                action,
                                            ) {
                                                api.removeGroupMember(selected.id, member.id).requiredData()
                                                members = emptyList(); calendars = emptyList()
                                            }
                                        }) { Text(action) }
                                    }
                                    HorizontalDivider()
                                }
                                if (selected.role == "admin") {
                                    SettingChoice(stringResource(R.string.people_management_calendar_role), inviteCalendarRole, listOf(
                                        "reader" to stringResource(R.string.role_reader),
                                        "editor" to stringResource(R.string.role_member),
                                    ), !busy) { inviteCalendarRole = it }
                                    OutlinedTextField(value = inviteUsername, onValueChange = { inviteUsername = it }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.people_management_invite_username)) }, modifier = Modifier.fillMaxWidth())
                                    Button(enabled = !busy && inviteUsername.isNotBlank(), onClick = {
                                        val invited = inviteUsername.trim()
                                        run(context.getString(R.string.people_management_invite_sent)) { api.addGroupMember(selected.id, mapOf("username" to invited, "calendar_role" to inviteCalendarRole)).requiredData(); inviteUsername = "" }
                                    }) { Text(stringResource(R.string.people_management_invite)) }
                                    SettingChoice(stringResource(R.string.people_management_add_managed_person), "", people.filter { it.can_manage && members.none { member -> member.person_id == it.id } }.map { it.id to it.display_name }, !busy) { id ->
                                        run(context.getString(R.string.people_management_person_added)) { api.addGroupMember(selected.id, mapOf("person_id" to id, "calendar_role" to inviteCalendarRole)).requiredData() }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text(stringResource(R.string.people_management_new_group), style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = groupName, onValueChange = { groupName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.people_management_group_name)) }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && groupName.isNotBlank(), onClick = {
                                val name = groupName.trim()
                                run(context.getString(R.string.people_management_group_created)) { groupId = api.createGroup(mapOf("name" to name)).requiredData().id; groupName = "" }
                            }) { Text(stringResource(R.string.people_management_create_group)) }
                        }
                        2 -> {
                            Text(stringResource(R.string.people_management_calendars_tab), style = MaterialTheme.typography.titleMedium)
                            if (!busy && calendars.isEmpty()) Text(stringResource(R.string.people_management_no_calendars))
                            calendars.forEach { calendar ->
                                ListItem(headlineContent = { Text(calendar.name) }, supportingContent = { Text(stringResource(if (calendar.group_id != null) R.string.people_management_group_calendar else R.string.people_management_personal_calendar)) }, trailingContent = {
                                    if (onOpenCalendar != null) IconButton(enabled = !busy, onClick = {
                                        unsavedChangesGuard.requestLeave { onOpenCalendar(calendar.id) }
                                    }) {
                                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.people_management_manage_calendar_cd, calendar.name))
                                    }
                                })
                            }
                            HorizontalDivider()
                            Text(stringResource(R.string.people_management_new_calendar), style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = calendarName, onValueChange = { calendarName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.calendars_create_name_label)) }, modifier = Modifier.fillMaxWidth())
                            SettingChoice(stringResource(R.string.people_management_owner), calendarOwner, people.filter { it.can_manage }.map { "person:${it.id}" to "${it.display_name} · ${stringResource(R.string.people_management_person)}" } + groups.filter { it.accepted_at != null && it.role == "admin" }.map { "group:${it.id}" to "${it.name} · ${stringResource(R.string.people_management_groups_tab)}" }, !busy) { calendarOwner = it }
                            SettingChoice(stringResource(R.string.edit_dialog_default_visibility), calendarVisibility, localizedVisibilityChoices(), !busy) { calendarVisibility = it }
                            Button(enabled = !busy && calendarName.isNotBlank() && calendarOwner.isNotBlank(), onClick = {
                                val owner = calendarOwner
                                val body = mapOf("name" to calendarName.trim(), (if (owner.startsWith("group:")) "group_id" else "owner_id") to owner.substringAfter(':'), "default_visibility" to calendarVisibility)
                                run(context.getString(R.string.people_management_calendar_created)) {
                                    api.createCalendar(body).requiredData()
                                    calendarName = ""
                                    calendarOwnerBaseline = calendarOwner
                                    calendarVisibilityBaseline = calendarVisibility
                                }
                            }) { Text(stringResource(R.string.calendars_create_action)) }
                        }
                    }
                }
            }
        }
        confirmation?.let { pending ->
            AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(pending.title) }, text = { Text(pending.message) },
                confirmButton = { TextButton(enabled = !busy, onClick = { confirmation = null; run(pending.action, operation = pending.submit) }) { Text(pending.action) } },
                dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.event_cancel)) } })
        }
        rename?.let { pending ->
            AlertDialog(onDismissRequest = { rename = null }, title = { Text(pending.title) }, text = {
                OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it.take(pending.limit) }, singleLine = true, label = { Text(stringResource(R.string.people_management_name)) })
            }, confirmButton = { TextButton(enabled = !busy && renameDraft.isNotBlank() && renameDraft.trim() != pending.value, onClick = {
                val value = renameDraft.trim()
                rename = null
                run(context.getString(R.string.people_management_name_updated)) { pending.submit(value) }
            }) { Text(stringResource(R.string.people_management_save)) } }, dismissButton = { TextButton(onClick = { rename = null }) { Text(stringResource(R.string.event_cancel)) } })
        }
    }
}