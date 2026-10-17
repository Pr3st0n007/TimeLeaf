package com.timeleaf.ui.event

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var attendees by remember { mutableStateOf<List<EventAttendeeDto>>(emptyList()) }
    var permissions by remember { mutableStateOf<List<EventPermissionDto>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var noteInitialized by remember { mutableStateOf(false) }
    var recipientId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        event = api.getEvent(eventId).requiredData()
        people = api.getPeople().requiredData()
        attendees = api.getEventAttendees(eventId).requiredData()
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
                if (person?.can_manage == true) SettingChoice(person.display_name, attendee.response_status,
                    listOf("pending" to "Pending", "accepted" to "Accepted", "tentative" to "Tentative", "declined" to "Declined"), !busy) { response ->
                    if (response != "pending") run { api.respondEvent(eventId, person.id, mapOf("response_status" to response)).requiredData() }
                } else Text("${person?.display_name ?: "Participant"}: ${attendee.response_status}")
            }
            if (event?.can_edit == true) SettingChoice("Invite participant", "", people.filter { person -> attendees.none { it.user_id == person.id } }.map { it.id to it.display_name }, !busy) { id ->
                run { api.inviteEventPerson(eventId, mapOf("user_id" to id)).requiredData() }
            }
            if (canSetPolicy) {
                Row {
                    Checkbox(checked = event?.participants_visible == true, enabled = !busy, onCheckedChange = { visible -> run {
                        api.updateEvent(eventId, scope = "all", changes = mapOf("participants_visible" to visible, "version" to event!!.version)).requiredData()
                    } })
                    Text("Share participant list", modifier = Modifier.padding(top = 12.dp))
                }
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