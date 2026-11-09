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
import com.timeleaf.data.network.*
import com.timeleaf.ui.uiDeps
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
    check(error == null) { error?.message.orEmpty() }
    return checkNotNull(data) { "No data returned" }
}

@Composable
internal fun SettingChoice(label: String, value: String, choices: List<Pair<String, String>>, enabled: Boolean = true, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(enabled = enabled, onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                Text(choices.firstOrNull { it.first == value }?.second ?: "Select", modifier = Modifier.weight(1f))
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
    val isDirty = personName.isNotBlank() || groupName.isNotBlank() || inviteUsername.isNotBlank() ||
        username.isNotBlank() || password.isNotBlank() || calendarName.isNotBlank() ||
        calendarOwner != calendarOwnerBaseline || calendarVisibility != calendarVisibilityBaseline ||
        (rename != null && renameDraft != rename?.value)
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy && isDirty, discard = {
            personName = ""
            groupName = ""
            inviteUsername = ""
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
                val detail = if (failure is HttpException) failure.toApiError().message else failure.message ?: "Request failed"
                if (version == requestVersion) error = if (completed && message != null) "$message. Refresh failed: $detail" else detail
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
                TopAppBar(title = { Text("People and calendars") }, navigationIcon = {
                    IconButton(enabled = !busy, onClick = requestDismiss) { Icon(Icons.Default.Close, contentDescription = "Close management") }
                })
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("People", "Groups", "Calendars").forEachIndexed { index, label ->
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
                        TextButton(enabled = !busy, onClick = { run {} }) { Text("Refresh") }
                    }
                    success?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    when (tab) {
                        0 -> {
                            if (!busy && people.isEmpty()) Text("No people yet")
                            SettingChoice("Person", profileId, people.map { it.id to it.display_name }, !busy) { id ->
                                unsavedChangesGuard.requestLeave {
                                    profileId = id
                                    shares = emptyList()
                                    run(reconcile = false) {}
                                }
                            }
                            profile?.takeIf { detailsReady }?.let { person ->
                                Text(person.display_name, style = MaterialTheme.typography.titleMedium)
                                Text(if (person.user_id == null) "Managed profile · No login" else "Login active")
                                Text(if (person.can_manage) "You can manage this profile" else "Shared profile · Read only")
                                if (canEditManagedProfile(person)) {
                                    Row {
                                        IconButton(enabled = !busy, onClick = {
                                            renameDraft = person.display_name
                                            rename = ManagementRename("Rename profile", person.display_name, 120) { value -> api.renamePerson(person.id, mapOf("display_name" to value)).requiredData() }
                                        }) { Icon(Icons.Default.Edit, contentDescription = "Rename ${person.display_name}") }
                                        IconButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation("Delete ${person.display_name}?", "Deleting this profile removes its personal calendar and access. This cannot be undone.", "Delete") {
                                                check(api.deletePerson(person.id).requiredData()["deleted"] == true)
                                                people = emptyList(); shares = emptyList(); calendars = emptyList(); members = emptyList()
                                            }
                                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete ${person.display_name}") }
                                    }
                                }
                                if (person.can_manage) {
                                    HorizontalDivider()
                                    Text("Calendar privacy", style = MaterialTheme.typography.titleSmall)
                                    people.filter { it.id != person.id }.forEach { recipient ->
                                        SettingChoice(stringResource(R.string.visibility_for_person, recipient.display_name), shares.firstOrNull { it.recipient_id == recipient.id }?.visibility ?: "none", localizedVisibilityChoices(), !busy) { visibility ->
                                            run("Privacy updated") { api.setPersonShare(person.id, mapOf("recipient_id" to recipient.id, "visibility" to visibility)).requiredData() }
                                        }
                                    }
                                    Text("Managers", style = MaterialTheme.typography.titleSmall)
                                    if (managers.isEmpty()) Text("No managers")
                                    managers.forEach { manager ->
                                        ListItem(
                                            headlineContent = { Text(manager.display_name + if (manager.manager_id == selfPersonId) " (You)" else "") },
                                            supportingContent = { Text(if (manager.can_revoke) "Manager" else "Protected manager") },
                                            trailingContent = {
                                                if (manager.can_revoke) IconButton(enabled = !busy, onClick = {
                                                    confirmation = ManagementConfirmation("Revoke management for ${manager.display_name}?", "${manager.display_name} will lose management-derived access to ${person.display_name} and its personal calendar. Independent sharing access will be retained.", "Revoke management") {
                                                        check(api.removePersonManager(person.id, manager.manager_id).requiredData()["deleted"] == true)
                                                    }
                                                }) { Icon(Icons.Default.Delete, contentDescription = "Revoke management for ${manager.display_name}") }
                                            },
                                        )
                                    }
                                    SettingChoice("Additional manager", "", availablePersonManagers(people, person.id, managers).map { it.id to it.display_name }, !busy) { id ->
                                        val managerName = people.first { it.id == id }.display_name
                                        confirmation = ManagementConfirmation("Add $managerName as manager?", "They will be able to manage ${person.display_name} and its personal calendar.", "Add manager") {
                                            api.addPersonManager(person.id, mapOf("manager_id" to id)).requiredData()
                                        }
                                    }
                                    if (person.user_id == null) {
                                        Text("Activate login", style = MaterialTheme.typography.titleSmall)
                                        OutlinedTextField(value = username, onValueChange = { username = it.take(40) }, enabled = !busy, singleLine = true, label = { Text("Profile username") }, supportingText = { Text("3–40 characters: letters, numbers, dot, hyphen, underscore") }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = password, onValueChange = { password = it.take(128) }, enabled = !busy, singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Profile password") }, supportingText = { Text("12–128 characters") }, modifier = Modifier.fillMaxWidth())
                                        Button(enabled = !busy && username.trim().matches(Regex("[a-zA-Z0-9._-]{3,40}")) && password.length in 12..128, onClick = {
                                            val credentials = mapOf("username" to username.trim(), "password" to password)
                                            run("Login activated") { api.activatePerson(person.id, credentials).requiredData(); password = ""; username = "" }
                                        }) { Text("Activate login") }
                                    }
                                    if (person.can_release && person.user_id != null) {
                                        TextButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation("Release ${person.display_name}?", "Permanently give up your creator access to this profile and its personal calendar. Their login remains active. This cannot be undone.", "Release profile") {
                                                check(api.releasePerson(person.id).requiredData()["released"] == true)
                                                shares = emptyList(); people = emptyList(); calendars = emptyList()
                                            }
                                        }) { Text("Release profile") }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text("New managed profile", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = personName, onValueChange = { personName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text("Person name") }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && personName.isNotBlank(), onClick = {
                                val name = personName.trim()
                                run("Profile created") { profileId = api.createPerson(mapOf("display_name" to name)).requiredData().id; personName = "" }
                            }) { Text("Create profile") }
                        }
                        1 -> {
                            groups.filter { it.accepted_at == null }.forEach { invitation ->
                                Text(invitation.name, style = MaterialTheme.typography.titleMedium)
                                Text("Invitation pending · ${invitation.role}")
                                Row {
                                    TextButton(enabled = !busy, onClick = { run("Invitation accepted") { api.respondGroup(invitation.id, mapOf("accept" to true)).requiredData(); groupId = invitation.id } }) { Text("Accept") }
                                    TextButton(enabled = !busy, onClick = { run("Invitation declined") { api.respondGroup(invitation.id, mapOf("accept" to false)).requiredData() } }) { Text("Decline") }
                                }
                            }
                            if (!busy && groups.none { it.accepted_at != null }) Text("No joined groups")
                            SettingChoice("Group", groupId, groups.filter { it.accepted_at != null }.map { it.id to it.name }, !busy) { id ->
                                unsavedChangesGuard.requestLeave {
                                    groupId = id
                                    members = emptyList()
                                    run(reconcile = false) {}
                                }
                            }
                            group?.takeIf { detailsReady }?.let { selected ->
                                Text(selected.name, style = MaterialTheme.typography.titleMedium)
                                Text("Your role: ${selected.role} · Joined")
                                if (selected.role == "admin") {
                                    Row {
                                        IconButton(enabled = !busy, onClick = {
                                            renameDraft = selected.name
                                            rename = ManagementRename("Rename group", selected.name, 120) { value -> api.renameGroup(selected.id, mapOf("name" to value)).requiredData() }
                                        }) { Icon(Icons.Default.Edit, contentDescription = "Rename ${selected.name}") }
                                        IconButton(enabled = !busy, onClick = {
                                            confirmation = ManagementConfirmation("Delete ${selected.name}?", "Deleting this group removes its shared calendars and access for all members. This cannot be undone.", "Delete") {
                                                check(api.deleteGroup(selected.id).requiredData()["deleted"] == true)
                                                groups = emptyList(); members = emptyList(); calendars = emptyList()
                                            }
                                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete ${selected.name}") }
                                    }
                                }
                                Text("Members", style = MaterialTheme.typography.titleSmall)
                                if (!busy && members.isEmpty()) Text("No members")
                                members.forEach { member ->
                                    val self = member.person_id == selfPersonId
                                    val lastAdmin = isLastAcceptedAdmin(member, members)
                                    Text(member.display_name + if (self) " (You)" else "", style = MaterialTheme.typography.titleSmall)
                                    Text("${member.role} · ${if (member.accepted_at == null) "Invitation pending" else "Joined"}")
                                    if (lastAdmin) Text("Last admin · Add another admin before leaving or changing role", style = MaterialTheme.typography.bodySmall)
                                    if (selected.role == "admin") {
                                        SettingChoice("Role for ${member.display_name}", member.role, listOf("member" to "Member", "admin" to "Admin"), !busy && !lastAdmin) { role ->
                                            run("Role updated") { api.changeGroupRole(selected.id, member.id, mapOf("role" to role)).requiredData() }
                                        }
                                    }
                                    if (selected.role == "admin" || self) {
                                        val action = if (member.accepted_at == null) "Cancel invitation" else if (self) "Leave group" else "Remove member"
                                        TextButton(enabled = !busy && !lastAdmin, onClick = {
                                            confirmation = ManagementConfirmation("$action?", if (member.accepted_at == null) "Cancel the invitation for ${member.display_name}?" else "${member.display_name} will lose group calendar access. Their personal calendar and existing attendance remain unchanged.", action) {
                                                api.removeGroupMember(selected.id, member.id).requiredData()
                                                members = emptyList(); calendars = emptyList()
                                            }
                                        }) { Text(action) }
                                    }
                                    HorizontalDivider()
                                }
                                if (selected.role == "admin") {
                                    OutlinedTextField(value = inviteUsername, onValueChange = { inviteUsername = it }, enabled = !busy, singleLine = true, label = { Text("Invite username") }, modifier = Modifier.fillMaxWidth())
                                    Button(enabled = !busy && inviteUsername.isNotBlank(), onClick = {
                                        val invited = inviteUsername.trim()
                                        run("Invitation sent") { api.addGroupMember(selected.id, mapOf("username" to invited)).requiredData(); inviteUsername = "" }
                                    }) { Text("Invite") }
                                    SettingChoice("Add managed person", "", people.filter { it.can_manage && members.none { member -> member.person_id == it.id } }.map { it.id to it.display_name }, !busy) { id ->
                                        run("Person added") { api.addGroupMember(selected.id, mapOf("person_id" to id)).requiredData() }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text("New group", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = groupName, onValueChange = { groupName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text("Group name") }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && groupName.isNotBlank(), onClick = {
                                val name = groupName.trim()
                                run("Group created") { groupId = api.createGroup(mapOf("name" to name)).requiredData().id; groupName = "" }
                            }) { Text("Create group") }
                        }
                        2 -> {
                            Text("Calendars", style = MaterialTheme.typography.titleMedium)
                            if (!busy && calendars.isEmpty()) Text("No calendars")
                            calendars.forEach { calendar ->
                                ListItem(headlineContent = { Text(calendar.name) }, supportingContent = { Text(if (calendar.group_id != null) "Group calendar" else "Personal calendar") }, trailingContent = {
                                    if (onOpenCalendar != null) IconButton(enabled = !busy, onClick = {
                                        unsavedChangesGuard.requestLeave { onOpenCalendar(calendar.id) }
                                    }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Manage ${calendar.name}")
                                    }
                                })
                            }
                            HorizontalDivider()
                            Text("New calendar", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = calendarName, onValueChange = { calendarName = it.take(120) }, enabled = !busy, singleLine = true, label = { Text("Calendar name") }, modifier = Modifier.fillMaxWidth())
                            SettingChoice("Owner", calendarOwner, people.filter { it.can_manage }.map { "person:${it.id}" to "${it.display_name} · Person" } + groups.filter { it.accepted_at != null && it.role == "admin" }.map { "group:${it.id}" to "${it.name} · Group" }, !busy) { calendarOwner = it }
                            SettingChoice(stringResource(R.string.edit_dialog_default_visibility), calendarVisibility, localizedVisibilityChoices(), !busy) { calendarVisibility = it }
                            Button(enabled = !busy && calendarName.isNotBlank() && calendarOwner.isNotBlank(), onClick = {
                                val owner = calendarOwner
                                val body = mapOf("name" to calendarName.trim(), (if (owner.startsWith("group:")) "group_id" else "owner_id") to owner.substringAfter(':'), "default_visibility" to calendarVisibility)
                                run("Calendar created") {
                                    api.createCalendar(body).requiredData()
                                    calendarName = ""
                                    calendarOwnerBaseline = calendarOwner
                                    calendarVisibilityBaseline = calendarVisibility
                                }
                            }) { Text("Create calendar") }
                        }
                    }
                }
            }
        }
        confirmation?.let { pending ->
            AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(pending.title) }, text = { Text(pending.message) },
                confirmButton = { TextButton(enabled = !busy, onClick = { confirmation = null; run("${pending.action} completed", operation = pending.submit) }) { Text(pending.action) } },
                dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } })
        }
        rename?.let { pending ->
            AlertDialog(onDismissRequest = { rename = null }, title = { Text(pending.title) }, text = {
                OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it.take(pending.limit) }, singleLine = true, label = { Text("Name") })
            }, confirmButton = { TextButton(enabled = !busy && renameDraft.isNotBlank() && renameDraft.trim() != pending.value, onClick = {
                val value = renameDraft.trim()
                rename = null
                run("Name updated") { pending.submit(value) }
            }) { Text("Save") } }, dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
        }
    }
}