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
import com.timeleaf.data.repository.CachedOptions
import com.timeleaf.data.repository.OfflineCachedOptions
import com.timeleaf.ui.settings.SettingChoice
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.userFacingErrorMessage
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

private data class CollaborationEventState(
    val id: String,
    val calendarId: String,
    val createdBy: String,
    val visibility: String,
    val canEdit: Boolean,
    val canManagePermissions: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventCollaborationDialog(eventId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val deps = remember(context) { context.uiDeps() }
    val api = deps.api()
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var event by remember { mutableStateOf<CollaborationEventState?>(null) }
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var invitees by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var attendees by remember { mutableStateOf<List<EventAttendeeDto>>(emptyList()) }
    var inviteeSearch by remember { mutableStateOf("") }
    var selectedInvitees by remember { mutableStateOf<Set<String>>(emptySet()) }
    var optionalInvitees by remember { mutableStateOf<Set<String>>(emptySet()) }
    var permissions by remember { mutableStateOf<List<EventPermissionDto>>(emptyList()) }
    var recipientId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var usingCache by remember { mutableStateOf(false) }
    var attendeeMutationPending by remember { mutableStateOf(false) }
    var attendeeMutationError by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        val loadedEvent = try {
            val remote = api.getEvent(eventId).requiredData()
            CollaborationEventState(
                remote.id,
                remote.calendarId,
                remote.createdBy,
                remote.visibility ?: "full",
                remote.canEdit,
                remote.canManagePermissions,
            ).also { usingCache = false }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: IOException) {
            val local = deps.eventDao().getEventById(eventId) ?: throw failure
            usingCache = true
            CollaborationEventState(
                local.id,
                local.calendarId,
                local.createdBy,
                local.visibility,
                local.canEdit,
                false,
            )
        }
        event = loadedEvent
        // Permission changes while open must not reveal cached private data.
        if (loadedEvent.visibility != "full") { loaded = false; return }
        val peopleResult = deps.offlineCollaborationRepository().people()
        val attendeesResult = deps.offlineCollaborationRepository().eventAttendees(eventId)
        val inviteesResult = if (loadedEvent.canEdit) {
            deps.calendarOptionsRepository().invitees(loadedEvent.calendarId)
        } else CachedOptions<List<PersonDto>>(emptyList(), false)
        val permissionsResult = if (event?.canManagePermissions == true) {
            deps.offlineCollaborationRepository().eventPermissions(eventId)
        } else OfflineCachedOptions<List<EventPermissionDto>>(emptyList(), usingCache, null)
        people = peopleResult.values
        attendees = attendeesResult.values
        invitees = inviteesResult.values
        permissions = permissionsResult.values
        val pendingMutation = deps.offlineCollaborationRepository().pendingAttendeeMutation(eventId)
        attendeeMutationPending = pendingMutation != null
        attendeeMutationError = pendingMutation?.lastErrorCode
        usingCache = usingCache || peopleResult.isCached || attendeesResult.isCached ||
            inviteesResult.isCached || permissionsResult.isCached
        loaded = true
    }
    fun run(operation: suspend () -> Unit) {
        scope.launch {
            busy = true; error = null
            try { operation(); refresh(); deps.syncRepository().pullAll(force = false) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: HttpException) {
                if (failure.code() == 403 || failure.code() == 404) {
                    loaded = false
                    event = null
                    deps.offlineCollaborationRepository().retainAfterAuthorizationFailure(eventId)
                }
                error = context.userFacingErrorMessage(failure)
            }
            catch (failure: Exception) { error = context.userFacingErrorMessage(failure) }
            finally { busy = false }
        }
    }
    LaunchedEffect(eventId) { run {} }
    val canSetPolicy = event?.canManagePermissions == true
    val permission = permissions.firstOrNull { it.personId == recipientId }
    val visibilityOptions = listOf(
        "none" to stringResource(R.string.event_visibility_none),
        "busy" to stringResource(R.string.event_visibility_busy),
        "title" to stringResource(R.string.event_visibility_title),
        "full" to stringResource(R.string.event_visibility_full),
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
                if (usingCache) Text(stringResource(R.string.offline_cached_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (attendeeMutationError != null) {
                    Text(stringResource(R.string.event_attendee_sync_failed), color = MaterialTheme.colorScheme.error)
                } else if (attendeeMutationPending) {
                    Text(stringResource(R.string.event_attendee_sync_pending), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (event != null && event?.visibility != "full") Text(stringResource(R.string.event_visibility_limited))
                if (loaded && event?.visibility == "full") {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.event_attendees), style = MaterialTheme.typography.titleMedium)
                    if (attendees.isEmpty()) Text(stringResource(R.string.event_attendees_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    attendees.forEach { attendee ->
                        val person = people.firstOrNull { it.id == attendee.userId }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val compact = maxWidth < 400.dp
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text(person?.displayName ?: attendee.displayName ?: stringResource(R.string.event_participant))
                                        if (event?.canEdit != true) Text(
                                            stringResource(if (attendee.isOptional) R.string.event_optional else R.string.event_required),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!compact) AttendeeResponse(attendee, person?.canManage == true && !usingCache, !busy) { id, response ->
                                        run { api.respondEvent(eventId, id, mapOf("response_status" to response)).requiredData() }
                                    }
                                }
                                if (compact) AttendeeResponse(attendee, person?.canManage == true && !usingCache, !busy) { id, response ->
                                    run { api.respondEvent(eventId, id, mapOf("response_status" to response)).requiredData() }
                                }
                                if (event?.canEdit == true) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            enabled = !busy,
                                            onClick = {
                                                run {
                                                    deps.offlineCollaborationRepository().stageParticipantSelection(
                                                        eventId,
                                                        attendees.map { it.userId }.toSet() - attendee.userId,
                                                        attendees.filter { it.isOptional }
                                                            .map { it.userId }.toSet() - attendee.userId,
                                                    )
                                                    deps.mutationQueue().flush()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = stringResource(R.string.event_invitee_remove, person?.displayName ?: attendee.displayName ?: attendee.userId),
                                            )
                                        }
                                        Text(stringResource(R.string.event_optional), style = MaterialTheme.typography.bodySmall)
                                        Checkbox(checked = attendee.isOptional, enabled = !busy && !usingCache, onCheckedChange = { isOptional ->
                                            run { api.respondEvent(eventId, attendee.userId, mapOf("is_optional" to isOptional)).requiredData() }
                                        })
                                    }
                                }
                            }
                        }
                    }
                    if (event?.canEdit == true) {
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
                                    val name = invitees.firstOrNull { it.id == id }?.displayName ?: stringResource(R.string.event_participant)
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
                            attendees.none { it.userId == person.id } && person.displayName.contains(inviteeSearch.trim(), ignoreCase = true)
                        }
                        Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                            candidates.forEach { person ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Checkbox(checked = person.id in selectedInvitees, enabled = !busy, onCheckedChange = { checked ->
                                        selectedInvitees = if (checked) selectedInvitees + person.id else selectedInvitees - person.id
                                        optionalInvitees = if (checked) optionalInvitees else optionalInvitees - person.id
                                    })
                                    Text(person.displayName, modifier = Modifier.weight(1f))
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
                                deps.offlineCollaborationRepository().stageParticipantSelection(
                                    eventId,
                                    attendees.map { it.userId }.toSet() + ids,
                                    attendees.filter { it.isOptional }.map { it.userId }.toSet() +
                                        optionalInvitees.intersect(ids.toSet()),
                                )
                                deps.mutationQueue().flush()
                                selectedInvitees = emptySet()
                                optionalInvitees = emptySet()
                            }
                        }) { Text(stringResource(R.string.event_invite_selected)) }
                    }
                    }
                    }
                    if (canSetPolicy) {
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.event_privacy), style = MaterialTheme.typography.titleMedium)
                        // Read every existing policy without a second person-selector tap.
                        if (permissions.isEmpty()) Text(stringResource(R.string.event_permissions_default), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        permissions.forEach { policy ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(people.firstOrNull { it.id == policy.personId }?.displayName ?: stringResource(R.string.event_participant),
                                    style = MaterialTheme.typography.titleSmall)
                                Text(visibilityOptions.firstOrNull { it.first == policy.visibility }?.second ?: stringResource(R.string.event_permissions_default))
                                Text(stringResource(when (policy.canEdit) {
                                    true -> R.string.event_can_edit
                                    false -> R.string.event_read_only
                                    null -> R.string.event_permissions_default
                                }),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        SettingChoice(stringResource(R.string.event_permissions_for), recipientId, people.filter { it.id != event?.createdBy }.map { it.id to it.displayName }, !busy) { recipientId = it }
                        if (recipientId.isNotBlank()) {
                            SettingChoice(stringResource(R.string.event_visibility), permission?.visibility ?: "inherit", listOf("inherit" to stringResource(R.string.event_permissions_default)) + visibilityOptions, !busy) { visibility -> run {
                                api.setEventPermission(eventId, mapOf("person_id" to recipientId, "visibility" to visibility.takeUnless { it == "inherit" }, "can_edit" to permission?.canEdit)).requiredData()
                            } }
                            SettingChoice(
                                label = stringResource(R.string.event_edit_policy_for, people.firstOrNull { it.id == recipientId }?.displayName.orEmpty()),
                                value = when (permission?.canEdit) {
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
                        }
                    }
                }
            }
        }
    }
}
