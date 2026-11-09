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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import com.timeleaf.data.network.*
import com.timeleaf.ui.settings.SettingChoice
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.userFacingErrorMessage
import kotlinx.coroutines.launch
import com.timeleaf.data.repository.toApiError
import retrofit2.HttpException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventCollaborationDialog(eventId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val api = deps.api()
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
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
        // Permission changes while open must not reveal cached private data.
        if ((loadedEvent.visibility ?: "full") != "full") { loaded = false; return }
        people = api.getPeople().requiredData()
        attendees = api.getEventAttendees(eventId).requiredData()
        invitees = if (loadedEvent.can_edit) api.getEventInvitees(loadedEvent.calendar_id).requiredData() else emptyList()
        if (!noteInitialized) { note = event?.private_note.orEmpty(); noteInitialized = true }
        permissions = if (event?.can_manage_permissions == true) api.getEventPermissions(eventId).requiredData() else emptyList()
        loaded = true
    }
    fun run(operation: suspend () -> Unit) {
        scope.launch {
            busy = true; error = null
            try { operation(); refresh(); deps.syncRepository().pullAll(force = false) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: HttpException) {
                if (failure.code() == 403 || failure.code() == 404) { loaded = false; event = null }
                error = context.userFacingErrorMessage(failure)
            }
            catch (failure: Exception) { error = context.userFacingErrorMessage(failure) }
            finally { busy = false }
        }
    }
    LaunchedEffect(eventId) { run {} }
    val canSetPolicy = event?.can_manage_permissions == true
    val permission = permissions.firstOrNull { it.person_id == recipientId }
    val visibilityOptions = listOf(
        "none" to stringResource(R.string.event_visibility_none),
        "busy" to stringResource(R.string.event_visibility_busy),
        "title" to stringResource(R.string.event_visibility_title),
        "full" to stringResource(R.string.event_visibility_full),
    )
    val responseOptions = listOf(
        "pending" to stringResource(R.string.event_rsvp_pending),
        "accepted" to stringResource(R.string.event_rsvp_accepted),
        "tentative" to stringResource(R.string.event_status_tentative),
        "declined" to stringResource(R.string.event_rsvp_declined),
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(topBar = {
            TopAppBar(title = { Text(stringResource(R.string.event_participation)) }, navigationIcon = {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.event_close)) }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { run {} }, enabled = !busy) { Text(stringResource(R.string.event_file_retry)) }
                }
                if (event != null && (event?.visibility ?: "full") != "full") Text(stringResource(R.string.event_visibility_limited))
                if (loaded && (event?.visibility ?: "full") == "full") {
                    Text(stringResource(R.string.event_attendees), style = MaterialTheme.typography.titleMedium)
                    if (attendees.isEmpty()) Text(stringResource(R.string.event_attendees_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    attendees.forEach { attendee ->
                        val person = people.firstOrNull { it.id == attendee.user_id }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(person?.display_name ?: attendee.display_name ?: stringResource(R.string.event_participant), modifier = Modifier.weight(1f))
                                if (event?.can_edit == true) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(R.string.event_optional), style = MaterialTheme.typography.bodySmall)
                                        Checkbox(checked = attendee.is_optional, enabled = !busy, onCheckedChange = { isOptional ->
                                            run { api.respondEvent(eventId, attendee.user_id, mapOf("is_optional" to isOptional)).requiredData() }
                                        })
                                    }
                                } else if (attendee.is_optional) {
                                    Text(stringResource(R.string.event_optional), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (person?.can_manage == true) SettingChoice(stringResource(R.string.event_response), attendee.response_status ?: "pending",
                                responseOptions, !busy) { response ->
                                if (response != "pending") run { api.respondEvent(eventId, person.id, mapOf("response_status" to response)).requiredData() }
                            } else Text(responseOptions.firstOrNull { it.first == attendee.response_status }?.second
                                ?: stringResource(R.string.event_rsvp_pending), style = MaterialTheme.typography.bodyMedium)
                            if (!attendee.is_optional) Text(stringResource(R.string.event_required), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider(Modifier.padding(top = 12.dp))
                        }
                    }
                    if (event?.can_edit == true) {
                        OutlinedTextField(
                            value = inviteeSearch,
                            onValueChange = { inviteeSearch = it },
                            label = { Text(stringResource(R.string.event_invite_search)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (selectedInvitees.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                selectedInvitees.forEach { id ->
                                    val name = invitees.firstOrNull { it.id == id }?.display_name ?: stringResource(R.string.event_participant)
                                    InputChip(
                                        selected = true,
                                        onClick = { selectedInvitees = selectedInvitees - id },
                                        label = { Text(name, maxLines = 1) },
                                        trailingIcon = { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.event_invitee_remove, name)) },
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
                                        optionalInvitees = if (checked) optionalInvitees else optionalInvitees - person.id
                                    })
                                    Text(person.display_name, modifier = Modifier.weight(1f))
                                    if (person.id in selectedInvitees) {
                                        Text(stringResource(R.string.event_optional), style = MaterialTheme.typography.bodySmall)
                                        Checkbox(checked = person.id in optionalInvitees, enabled = !busy, onCheckedChange = { isOptional ->
                                            optionalInvitees = if (isOptional) optionalInvitees + person.id else optionalInvitees - person.id
                                        })
                                    }
                                }
                            }
                            if (candidates.isEmpty()) Text(stringResource(R.string.event_invite_empty), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !busy && selectedInvitees.isNotEmpty(), onClick = {
                            val ids = selectedInvitees.toList()
                            run {
                                ids.forEach { id -> api.inviteEventPerson(eventId, mapOf("user_id" to id, "is_optional" to (id in optionalInvitees))).requiredData() }
                                selectedInvitees = emptySet()
                                optionalInvitees = emptySet()
                            }
                        }) { Text(stringResource(R.string.event_invite_selected)) }
                    }
                    if (canSetPolicy) {
                        HorizontalDivider()
                        Text(stringResource(R.string.event_privacy), style = MaterialTheme.typography.titleMedium)
                        // Read every existing policy without a second person-selector tap.
                        if (permissions.isEmpty()) Text(stringResource(R.string.event_permissions_default), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        permissions.forEach { policy ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(people.firstOrNull { it.id == policy.person_id }?.display_name ?: stringResource(R.string.event_participant),
                                    style = MaterialTheme.typography.titleSmall)
                                Text(visibilityOptions.firstOrNull { it.first == policy.visibility }?.second ?: stringResource(R.string.event_permissions_default))
                                Text(stringResource(when (policy.can_edit) {
                                    true -> R.string.event_can_edit
                                    false -> R.string.event_read_only
                                    null -> R.string.event_permissions_default
                                }),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        SettingChoice(stringResource(R.string.event_permissions_for), recipientId, people.filter { it.id != event?.created_by }.map { it.id to it.display_name }, !busy) { recipientId = it }
                        if (recipientId.isNotBlank()) {
                            SettingChoice(stringResource(R.string.event_visibility), permission?.visibility ?: "inherit", listOf("inherit" to stringResource(R.string.event_permissions_default)) + visibilityOptions, !busy) { visibility -> run {
                                api.setEventPermission(eventId, mapOf("person_id" to recipientId, "visibility" to visibility.takeUnless { it == "inherit" }, "can_edit" to permission?.can_edit)).requiredData()
                            } }
                            SettingChoice(
                                label = stringResource(R.string.event_edit_policy_for, people.firstOrNull { it.id == recipientId }?.display_name.orEmpty()),
                                value = when (permission?.can_edit) {
                                    true -> "edit"
                                    false -> "read-only"
                                    null -> "inherit"
                                },
                                choices = listOf(
                                    "inherit" to stringResource(R.string.event_permissions_default),
                                    "read-only" to stringResource(R.string.event_read_only),
                                    "edit" to stringResource(R.string.event_can_edit),
                                ),
                                enabled = !busy,
                            ) { selected ->
                                val canEdit = when (selected) {
                                    "edit" -> true
                                    "read-only" -> false
                                    else -> null
                                }
                                run {
                                    api.setEventPermission(eventId, mapOf("person_id" to recipientId, "visibility" to permission?.visibility, "can_edit" to canEdit)).requiredData()
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.event_private_note), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.event_private_note_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(enabled = !busy, value = note, onValueChange = { if (it.length <= 4000) note = it }, label = { Text(stringResource(R.string.event_private_note)) }, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = !busy, onClick = { run { api.setEventNote(eventId, mapOf("private_note" to note)).requiredData() } }) { Text(stringResource(R.string.event_private_note_save)) }
                }
            }
        }
    }
}
