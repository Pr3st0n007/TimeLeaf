package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import com.timeleaf.data.network.*
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.launch
import com.timeleaf.data.repository.toApiError
import retrofit2.HttpException

internal val visibilityChoices = listOf("none" to "Nothing", "busy" to "Busy only", "title" to "Title and time", "full" to "All details")

internal fun <Value> ApiResponse<Value>.requiredData(): Value {
    check(error == null) { error?.message.orEmpty() }
    return checkNotNull(data) { "No data returned" }
}

@Composable
internal fun SettingChoice(label: String, value: String, choices: List<Pair<String, String>>, enabled: Boolean = true, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            TextButton(enabled = enabled, onClick = { expanded = true }) { Text(choices.firstOrNull { it.first == value }?.second ?: "Select") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onChange(id) }) }
            }
        }
    }
}

@Composable
fun PeopleManagementDialog(initialGroupId: String? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val api = deps.api()
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupDto>>(emptyList()) }
    var members by remember { mutableStateOf<List<GroupMemberDto>>(emptyList()) }
    var shares by remember { mutableStateOf<List<PersonShareDto>>(emptyList()) }
    var profileId by remember { mutableStateOf("") }
    var groupId by remember { mutableStateOf(initialGroupId.orEmpty()) }
    var personName by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var inviteUsername by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var calendarName by remember { mutableStateOf("") }
    var calendarOwner by remember { mutableStateOf("") }
    var calendarVisibility by remember { mutableStateOf("full") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<GroupMemberDto?>(null) }

    suspend fun refresh() {
        people = api.getPeople().requiredData()
        groups = api.getGroups().requiredData()
        if (people.none { it.id == profileId && it.can_manage }) profileId = people.firstOrNull { it.can_manage }?.id.orEmpty()
        shares = if (profileId.isNotBlank()) api.getPersonShares(profileId).requiredData() else emptyList()
        members = if (groups.any { it.id == groupId && it.accepted_at != null }) api.getGroupMembers(groupId).requiredData() else emptyList()
    }
    fun run(operation: suspend () -> Unit) {
        scope.launch {
            busy = true; error = null
            try { operation(); refresh() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: HttpException) { error = failure.toApiError().message }
            catch (failure: Exception) { error = failure.message ?: "Request failed" }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { run {} }
    val profile = people.firstOrNull { it.id == profileId }
    val group = groups.firstOrNull { it.id == groupId }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("People and groups", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close") }
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Groups", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it }, label = { Text("Group name") }, modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy && groupName.isNotBlank(), onClick = { run { groupId = api.createGroup(mapOf("name" to groupName)).requiredData().id; groupName = "" } }) { Text("Create group") }
                    groups.forEach { entry ->
                        if (entry.accepted_at == null) {
                            Text(entry.name)
                            Row {
                                TextButton(enabled = !busy, onClick = { run { api.respondGroup(entry.id, mapOf("accept" to true)).requiredData() } }) { Text("Accept") }
                                TextButton(enabled = !busy, onClick = { run { api.respondGroup(entry.id, mapOf("accept" to false)).requiredData() } }) { Text("Decline") }
                            }
                        } else TextButton(enabled = !busy, onClick = { groupId = entry.id; run {} }) { Text(entry.name) }
                    }
                    if (group?.accepted_at != null) {
                        Text(group.name, style = MaterialTheme.typography.titleSmall)
                        members.forEach { member ->
                            Text(member.display_name)
                            if (group.role == "admin") {
                                SettingChoice("Role", member.role, listOf("member" to "Member", "admin" to "Admin"), !busy) { role -> run { api.changeGroupRole(group.id, member.id, mapOf("role" to role)).requiredData() } }
                                TextButton(enabled = !busy, onClick = { pendingRemoval = member }) { Text("Remove member") }
                            } else if (member.person_id == com.timeleaf.data.auth.SessionStore.userId(context)) {
                                TextButton(enabled = !busy, onClick = { pendingRemoval = member }) { Text("Leave group") }
                            }
                        }
                        if (group.role == "admin") {
                            OutlinedTextField(value = inviteUsername, onValueChange = { inviteUsername = it }, label = { Text("Invite username") }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && inviteUsername.isNotBlank(), onClick = { run { api.addGroupMember(group.id, mapOf("username" to inviteUsername)).requiredData(); inviteUsername = "" } }) { Text("Invite") }
                            SettingChoice("Add managed person", "", people.filter { it.can_manage && members.none { member -> member.person_id == it.id } }.map { it.id to it.display_name }, !busy) { id -> run { api.addGroupMember(group.id, mapOf("person_id" to id)).requiredData() } }
                        }
                    }
                    HorizontalDivider()
                    Text("Profiles", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = personName, onValueChange = { personName = it }, label = { Text("Person name") }, modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy && personName.isNotBlank(), onClick = { run { profileId = api.createPerson(mapOf("display_name" to personName)).requiredData().id; personName = "" } }) { Text("Create profile") }
                    SettingChoice("Manage profile", profileId, people.filter { it.can_manage }.map { it.id to it.display_name }, !busy) { id -> profileId = id; password = ""; username = ""; run {} }
                    if (profile != null) {
                        people.filter { it.id != profile.id }.forEach { recipient ->
                            SettingChoice("Visibility for ${recipient.display_name}", shares.firstOrNull { it.recipient_id == recipient.id }?.visibility ?: "none", visibilityChoices, !busy) { visibility -> run { api.setPersonShare(profile.id, mapOf("recipient_id" to recipient.id, "visibility" to visibility)).requiredData() } }
                        }
                        SettingChoice("Additional manager", "", people.filter { it.id != profile.id && it.user_id != null }.map { it.id to it.display_name }, !busy) { id -> run { api.addPersonManager(profile.id, mapOf("manager_id" to id)).requiredData() } }
                        if (profile.user_id == null) {
                            OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Profile username") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = password, onValueChange = { password = it }, visualTransformation = PasswordVisualTransformation(), label = { Text("Profile password") }, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy && username.length >= 3 && password.length >= 12, onClick = { run { api.activatePerson(profile.id, mapOf("username" to username, "password" to password)).requiredData(); password = ""; username = "" } }) { Text("Activate login") }
                        }
                    }
                    HorizontalDivider()
                    Text("Create calendar", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = calendarName, onValueChange = { calendarName = it }, label = { Text("Calendar name") }, modifier = Modifier.fillMaxWidth())
                    SettingChoice("Owner", calendarOwner, people.filter { it.can_manage }.map { "person:${it.id}" to it.display_name } + groups.filter { it.accepted_at != null && it.role == "admin" }.map { "group:${it.id}" to it.name }, !busy) { calendarOwner = it }
                    SettingChoice("Default visibility", calendarVisibility, visibilityChoices, !busy) { calendarVisibility = it }
                    Button(enabled = !busy && calendarName.isNotBlank() && calendarOwner.isNotBlank(), onClick = { run {
                        val ownerField = if (calendarOwner.startsWith("group:")) "group_id" else "owner_id"
                        api.createCalendar(mapOf("name" to calendarName, ownerField to calendarOwner.substringAfter(':'), "default_visibility" to calendarVisibility)).requiredData()
                        calendarName = ""; deps.syncRepository().pullAll(force = true)
                    } }) { Text("Create calendar") }
                }
            }
        }
    }
    pendingRemoval?.let { member -> AlertDialog(onDismissRequest = { pendingRemoval = null }, title = { Text("Remove ${member.display_name}?") }, text = {
        Text(stringResource(R.string.group_member_remove_confirm_message))
    }, confirmButton = {
        TextButton(onClick = { pendingRemoval = null; run { api.removeGroupMember(groupId, member.id).requiredData() } }) { Text("Remove") }
    }, dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") } }) }
}