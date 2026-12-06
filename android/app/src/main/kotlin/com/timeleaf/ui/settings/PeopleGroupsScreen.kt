package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.network.GroupDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.ui.Screen
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps

private enum class CreateTarget { PERSON, GROUP }

/**
 * Overview of everyone the user shares with. Lists are read-only here; names,
 * roles and privacy are edited on the detail screens. Creating and responding
 * to invitations are explicit actions.
 */
@Composable
fun PeopleGroupsScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val api = remember(context) { context.uiDeps().api() }
    val repository = remember(context) { context.uiDeps().offlineCollaborationRepository() }
    val guard = LocalUnsavedChangesGuard.current
    val runner = rememberOperationRunner()

    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupDto>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var usingCache by remember { mutableStateOf(false) }
    var createTarget by remember { mutableStateOf<CreateTarget?>(null) }
    var createName by remember { mutableStateOf("") }

    suspend fun refresh() {
        val nextPeople = repository.people()
        val nextGroups = repository.groups()
        people = nextPeople.values
        groups = nextGroups.values
        usingCache = nextPeople.isCached || nextGroups.isCached
        loaded = true
    }
    fun load() = runner.run(retry = ::load) { refresh() }
    LaunchedEffect(Unit) { load() }

    val createDraftDirty = createTarget != null && createName.isNotBlank()
    val guardSaving = runner.busy && loaded
    val guardFailed = runner.lastFailed
    SideEffect {
        guard.register(
            isDirty = createDraftDirty,
            saving = guardSaving,
            discard = { createName = ""; createTarget = null },
            failed = guardFailed,
            leaveWhenDone = true,
        )
    }
    DisposableEffect(guard) { onDispose { guard.unregister() } }

    val goBack = { guard.requestLeave { navController.popBackStack() } }
    val openPerson = { id: String -> guard.requestLeave { navController.navigate(Screen.PersonDetail.route(id)) } }
    val openGroup = { id: String -> guard.requestLeave { navController.navigate(Screen.GroupDetail.route(id)) } }

    SettingsScaffold(
        title = stringResource(R.string.settings_people_groups),
        onBack = goBack,
        actions = {
            IconButton(onClick = ::load, enabled = !runner.busy) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.people_management_refresh))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (runner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (usingCache) Text(
                stringResource(R.string.offline_cached_data),
                modifier = Modifier.padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            LeavePendingBanner(guard, Modifier.padding(horizontal = 12.dp))
            SettingsStatusBanner(runner.status, Modifier.padding(horizontal = 12.dp))

            val invitations = groups.filter { it.acceptedAt == null }
            if (invitations.isNotEmpty()) {
                SettingsSection(title = stringResource(R.string.people_section_invitations)) {
                    invitations.forEachIndexed { index, invitation ->
                        if (index > 0) HorizontalDivider()
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(invitation.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.people_invitation_body, groupRoleLabel(invitation.role)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !runner.busy && !usingCache, onClick = {
                                    runner.run(resources.getString(R.string.people_management_invitation_accepted), refresh = ::refresh) {
                                        api.respondGroup(invitation.id, mapOf("accept" to true)).requiredData()
                                    }
                                }) { Text(stringResource(R.string.people_management_accept)) }
                                TextButton(enabled = !runner.busy && !usingCache, onClick = {
                                    runner.run(resources.getString(R.string.people_management_invitation_declined), refresh = ::refresh) {
                                        api.respondGroup(invitation.id, mapOf("accept" to false)).requiredData()
                                    }
                                }) { Text(stringResource(R.string.people_management_decline)) }
                            }
                        }
                    }
                }
            }

            SettingsSection(
                title = stringResource(R.string.people_management_people_tab),
                description = stringResource(R.string.people_section_people_hint),
            ) {
                if (loaded && people.isEmpty()) {
                    Text(stringResource(R.string.people_management_no_people), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                people.forEach { person ->
                    SettingsNavRow(
                        icon = Icons.Default.Person,
                        title = person.displayName,
                        subtitle = stringResource(
                            when {
                                !person.canManage -> R.string.people_management_read_only
                                person.userId == null -> R.string.people_management_managed_profile
                                else -> R.string.people_management_login_active
                            },
                        ),
                        enabled = !runner.busy,
                        onClick = { openPerson(person.id) },
                    )
                }
                HorizontalDivider()
                FilledTonalButton(
                    enabled = !runner.busy && !usingCache,
                    onClick = { createTarget = CreateTarget.PERSON },
                    modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.people_add_person))
                }
            }

            SettingsSection(
                title = stringResource(R.string.people_management_groups_tab),
                description = stringResource(R.string.people_section_groups_hint),
            ) {
                val joined = groups.filter { it.acceptedAt != null }
                if (loaded && joined.isEmpty()) {
                    Text(stringResource(R.string.people_management_no_groups), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                joined.forEach { group ->
                    SettingsNavRow(
                        icon = Icons.Default.Groups,
                        title = group.name,
                        subtitle = stringResource(R.string.people_group_role_subtitle, groupRoleLabel(group.role)),
                        enabled = !runner.busy,
                        onClick = { openGroup(group.id) },
                    )
                }
                HorizontalDivider()
                FilledTonalButton(
                    enabled = !runner.busy && !usingCache,
                    onClick = { createTarget = CreateTarget.GROUP },
                    modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.GroupAdd, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.people_management_create_group))
                }
            }
        }
    }

    createTarget?.let { target ->
        val isPerson = target == CreateTarget.PERSON
        val dismiss = { guard.requestLeave { createName = ""; createTarget = null } }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(if (isPerson) R.string.people_management_new_profile else R.string.people_management_new_group)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(if (isPerson) R.string.people_new_person_hint else R.string.people_new_group_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it.take(120) },
                        enabled = !runner.busy,
                        singleLine = true,
                        label = { Text(stringResource(if (isPerson) R.string.people_management_person_name else R.string.people_management_group_name)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(enabled = !runner.busy && createName.isNotBlank(), onClick = {
                    val name = createName.trim()
                    if (isPerson) {
                        runner.run(resources.getString(R.string.people_management_profile_created), refresh = ::refresh) {
                            api.createPerson(mapOf("display_name" to name)).requiredData()
                            createName = ""
                            createTarget = null
                        }
                    } else {
                        var createdId: String? = null
                        runner.run(resources.getString(R.string.people_management_group_created), refresh = {
                            refresh()
                            createdId?.let { navController.navigate(Screen.GroupDetail.route(it)) }
                        }) {
                            createdId = api.createGroup(mapOf("name" to name)).requiredData().id
                            createName = ""
                            createTarget = null
                        }
                    }
                }) { Text(stringResource(if (isPerson) R.string.people_management_create_profile else R.string.people_management_create_group)) }
            },
            dismissButton = { TextButton(enabled = !runner.busy, onClick = dismiss) { Text(stringResource(R.string.event_cancel)) } },
        )
    }
}

@Composable
internal fun groupRoleLabel(role: String): String =
    stringResource(if (role == "admin") R.string.people_management_admin_role else R.string.people_management_member_role)
