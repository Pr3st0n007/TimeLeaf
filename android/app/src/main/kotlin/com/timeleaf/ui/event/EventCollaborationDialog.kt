package com.timeleaf.ui.event

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.timeleaf.data.network.*
import com.timeleaf.ui.settings.SettingChoice
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.ui.settings.visibilityChoices
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.launch
import com.timeleaf.data.repository.toApiError
import retrofit2.HttpException

@Composable
fun EventCollaborationDialog(eventId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val api = deps.api()
    val scope = rememberCoroutineScope()
    var event by remember { mutableStateOf<EventDto?>(null) }
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var invitees by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var attendees by remember { mutableStateOf<List<EventAttendeeDto>>(emptyList()) }
    var inviteeSearch by remember { mutableStateOf("") }
    var selectedInvitees by remember { mutableStateOf<Set<String>>(emptySet()) }
    var optionalInvitees by remember { mutableStateOf<Set<String>>(emptySet()) }
    var permissions by remember { mutableStateOf<List<EventPermissionDto>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var noteInitialized by remember { mutableStateOf(false) }
    var recipientId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        val loadedEvent = api.getEvent(eventId).requiredData()
        event = loadedEvent
        people = api.getPeople().requiredData()
        attendees = api.getEventAttendees(eventId).requiredData()
        invitees = if (loadedEvent.can_edit) api.getEventInvitees(loadedEvent.calendar_id).requiredData() else emptyList()
        if (!noteInitialized) { note = event?.private_note.orEmpty(); noteInitialized = true }
        permissions = if (event?.can_manage_permissions == true) api.getEventPermissions(eventId).requiredData() else emptyList()
    }
    fun run(operation: suspend () -> Unit) {
        scope.launch {
            busy = true; error = null
            try { operation(); refresh(); deps.syncRepository().pullAll(force = false) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: HttpException) { error = failure.toApiError().message }
            catch (failure: Exception) { error = failure.message ?: "Request failed" }
            finally { busy = false }
        }
    }
    LaunchedEffect(eventId) { run {} }
    val canSetPolicy = event?.can_manage_permissions == true
    val permission = permissions.firstOrNull { it.person_id == recipientId }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Participation and privacy") }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            attendees.forEach { attendee ->
                val person = people.firstOrNull { it.id == attendee.user_id }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(person?.display_name ?: attendee.display_name ?: "Participant", modifier = Modifier.weight(1f))
                        if (event?.can_edit == true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Optional", style = MaterialTheme.typography.bodySmall)
                                Checkbox(checked = attendee.is_optional, enabled = !busy, onCheckedChange = { isOptional ->
                                    run { api.respondEvent(eventId, attendee.user_id, mapOf("is_optional" to isOptional)).requiredData() }
                                })
                            }
                        } else if (attendee.is_optional) {
                            Text("Optional", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (person?.can_manage == true) SettingChoice(person.display_name, attendee.response_status ?: "pending",
                        listOf("pending" to "Pending", "accepted" to "Accepted", "tentative" to "Tentative", "declined" to "Declined"), !busy) { response ->
                        if (response != "pending") run { api.respondEvent(eventId, person.id, mapOf("response_status" to response)).requiredData() }
                    } else attendee.response_status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (event?.can_edit == true) {
                OutlinedTextField(
                    value = inviteeSearch,
                    onValueChange = { inviteeSearch = it },
                    label = { Text("Find people to invite") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (selectedInvitees.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        selectedInvitees.forEach { id ->
                            val name = invitees.firstOrNull { it.id == id }?.display_name ?: "Participant"
                            InputChip(
                                selected = true,
                                onClick = { selectedInvitees = selectedInvitees - id },
                                label = { Text(name, maxLines = 1) },
                                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove $name") },
                            )
                        }
                    }
                }
                val candidates = invitees.filter { person ->
                    attendees.none { it.user_id == person.id } && person.display_name.contains(inviteeSearch.trim(), ignoreCase = true)
                }
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    candidates.forEach { person ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(checked = person.id in selectedInvitees, enabled = !busy, onCheckedChange = { checked ->
                                selectedInvitees = if (checked) selectedInvitees + person.id else selectedInvitees - person.id
                                optionalInvitees = if (checked) optionalInvitees + person.id else optionalInvitees - person.id
                            })
                            Text(person.display_name, modifier = Modifier.weight(1f), maxLines = 2)
                            if (person.id in selectedInvitees) {
                                Text("Optional", style = MaterialTheme.typography.bodySmall)
                                Checkbox(checked = person.id in optionalInvitees, enabled = !busy, onCheckedChange = { isOptional ->
                                    optionalInvitees = if (isOptional) optionalInvitees + person.id else optionalInvitees - person.id
                                })
                            }
                        }
                    }
                    if (candidates.isEmpty()) Text("No matching people", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(enabled = !busy && selectedInvitees.isNotEmpty(), onClick = {
                    val ids = selectedInvitees.toList()
                    run {
                        ids.forEach { id -> api.inviteEventPerson(eventId, mapOf("user_id" to id, "is_optional" to (id in optionalInvitees))).requiredData() }
                        selectedInvitees = emptySet()
                        optionalInvitees = emptySet()
                    }
                }) { Text("Invite selected") }
            }
            if (canSetPolicy) {
                SettingChoice("Permissions for", recipientId, people.filter { it.id != event?.created_by }.map { it.id to it.display_name }, !busy) { recipientId = it }
                if (recipientId.isNotBlank()) {
                    SettingChoice("Event visibility", permission?.visibility ?: "inherit", listOf("inherit" to "Default permissions") + visibilityChoices, !busy) { visibility -> run {
                        api.setEventPermission(eventId, mapOf("person_id" to recipientId, "visibility" to visibility.takeUnless { it == "inherit" }, "can_edit" to (permission?.can_edit ?: false))).requiredData()
                    } }
                    Row {
                        Checkbox(checked = permission?.can_edit == true, enabled = !busy, onCheckedChange = { canEdit -> run {
                            api.setEventPermission(eventId, mapOf("person_id" to recipientId, "visibility" to permission?.visibility, "can_edit" to canEdit)).requiredData()
                        } })
                        Text("Can edit", modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            OutlinedTextField(value = note, onValueChange = { if (it.length <= 4000) note = it }, label = { Text("Private note") }, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !busy, onClick = { run { api.setEventNote(eventId, mapOf("private_note" to note)).requiredData() } }) { Text("Save private note") }
        }
    })
}