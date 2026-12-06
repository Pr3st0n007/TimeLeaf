package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.PersonManagerDto
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.PasswordOutlinedTextField
import com.timeleaf.ui.uiDeps

private val PROFILE_USERNAME_PATTERN = Regex("[a-zA-Z0-9._-]{3,40}")

/**
 * One person: staged name and privacy are saved together; managers, login
 * activation, release and deletion are explicit actions.
 */
@Composable
fun PersonDetailScreen(navController: NavController, personId: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val api = remember(context) { context.uiDeps().api() }
    val repository = remember(context) { context.uiDeps().offlineCollaborationRepository() }
    val guard = LocalUnsavedChangesGuard.current
    val runner = rememberOperationRunner()

    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var managers by remember { mutableStateOf<List<PersonManagerDto>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var usingCache by remember { mutableStateOf(false) }
    var nameBaseline by remember { mutableStateOf("") }
    var nameDraft by remember { mutableStateOf("") }
    var privacyBaseline by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var privacyDraft by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<PendingConfirmation?>(null) }

    val person = people.firstOrNull { it.id == personId }
    val selfPersonId = remember(people) { people.firstOrNull { it.userId == SessionStore.userId(context) }?.id }

    suspend fun refresh() {
        val peopleResult = repository.people()
        val nextPeople = peopleResult.values
        val nextPerson = nextPeople.firstOrNull { it.id == personId }
        val detailsResult = nextPerson?.takeIf { it.canManage }?.let { repository.personDetails(it.id) }
        val details = detailsResult?.values
        usingCache = peopleResult.isCached || detailsResult?.isCached == true
        val nextName = nextPerson?.displayName.orEmpty()
        val nextPrivacy = nextPeople.filter { it.id != personId }
            .associate { recipient -> recipient.id to (details?.shares?.firstOrNull { it.recipientId == recipient.id }?.visibility ?: "none") }
        // Keep edits the user made while a refresh was running.
        if (nameDraft == nameBaseline) nameDraft = nextName
        privacyDraft = nextPrivacy.mapValues { (id, value) -> privacyDraft[id]?.takeIf { it != privacyBaseline[id] } ?: value }
        nameBaseline = nextName
        privacyBaseline = nextPrivacy
        people = nextPeople
        managers = details?.managers.orEmpty()
        loaded = true
    }
    fun load() = runner.run(retry = ::load) { refresh() }
    LaunchedEffect(personId) { load() }

    val nameChanged = person != null && canEditManagedProfile(person) && nameDraft.trim() != nameBaseline && nameDraft.isNotBlank()
    val changedPrivacy = privacyDraft.filter { (id, value) -> privacyBaseline[id] != value }
    val isDirty = nameChanged || changedPrivacy.isNotEmpty()

    fun discard() {
        nameDraft = nameBaseline
        privacyDraft = privacyBaseline
    }

    fun save(): Boolean {
        val target = person ?: return false
        if (!isDirty) return false
        val changes = buildList {
            if (nameChanged) add(StagedChange(resources.getString(R.string.people_management_name)) {
                api.renamePerson(target.id, mapOf("display_name" to nameDraft.trim())).requiredData()
                nameBaseline = nameDraft.trim()
            })
            changedPrivacy.forEach { (recipientId, visibility) ->
                val recipient = people.firstOrNull { it.id == recipientId }?.displayName ?: recipientId
                add(StagedChange(resources.getString(R.string.visibility_for_person, recipient)) {
                    api.setPersonShare(target.id, mapOf("recipient_id" to recipientId, "visibility" to visibility)).requiredData()
                    privacyBaseline = privacyBaseline + (recipientId to visibility)
                })
            }
        }
        runner.run(resources.getString(R.string.settings_saved), refresh = ::refresh, tag = OperationRunner.SAVE_TAG) {
            val outcome = applyStagedChanges(changes)
            if (!outcome.complete) throw StagedSaveFailure(outcome)
        }
        return true
    }

    val guardSaving = runner.busy && loaded
    val guardFailed = runner.lastFailed
    SideEffect {
        guard.register(
            isDirty = isDirty,
            saving = guardSaving,
            discard = ::discard,
            save = ::save,
            failed = guardFailed,
            leaveWhenDone = true,
        )
    }
    DisposableEffect(guard, personId) { onDispose { guard.unregister() } }

    val goBack = { guard.requestLeave { navController.popBackStack() } }
    val editable = loaded && !runner.busy && !usingCache

    SettingsScaffold(
        title = person?.displayName ?: stringResource(R.string.people_management_person),
        onBack = goBack,
        bottomBar = {
            if (person?.canManage == true) {
                SettingsSaveBar(isDirty = isDirty, saving = runner.isSaving, onSave = { save() }, onDiscard = ::discard)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (runner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (usingCache) Text(
                stringResource(R.string.offline_cached_data),
                modifier = Modifier.padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LeavePendingBanner(guard, Modifier.padding(horizontal = 12.dp))
            SettingsStatusBanner(runner.status, Modifier.padding(horizontal = 12.dp))
            if (person == null) {
                if (loaded) Text(stringResource(R.string.people_management_no_people), Modifier.padding(20.dp))
                return@Column
            }

            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(person.displayName, style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(if (person.userId == null) R.string.people_management_managed_profile else R.string.people_management_login_active),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(if (person.canManage) R.string.people_management_can_manage else R.string.people_management_read_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (canEditManagedProfile(person)) {
                SettingsSection(title = stringResource(R.string.people_management_name)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it.take(120) },
                        enabled = editable,
                        singleLine = true,
                        isError = nameDraft.isBlank(),
                        label = { Text(stringResource(R.string.profile_display_name)) },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }

            if (person.canManage) {
                val recipients = people.filter { it.id != person.id }
                if (recipients.isNotEmpty()) {
                    SettingsSection(
                        title = stringResource(R.string.people_management_calendar_privacy),
                        description = stringResource(R.string.person_privacy_hint, person.displayName),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            recipients.forEach { recipient ->
                                SettingChoice(
                                    stringResource(R.string.visibility_for_person, recipient.displayName),
                                    privacyDraft[recipient.id] ?: "none",
                                    localizedVisibilityChoices(),
                                    editable,
                                ) { privacyDraft = privacyDraft + (recipient.id to it) }
                            }
                        }
                    }
                }

                SettingsSection(
                    title = stringResource(R.string.people_management_managers),
                    description = stringResource(R.string.person_managers_hint),
                ) {
                    if (managers.isEmpty()) Text(stringResource(R.string.people_management_no_managers), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    managers.forEach { manager ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            supportingContent = { Text(stringResource(if (manager.canRevoke) R.string.people_management_manager else R.string.people_management_protected_manager)) },
                            trailingContent = {
                                if (manager.canRevoke) IconButton(enabled = editable, onClick = {
                                    confirmation = PendingConfirmation(
                                        resources.getString(R.string.people_management_revoke_title, manager.displayName),
                                        resources.getString(R.string.people_management_revoke_body, manager.displayName, person.displayName),
                                        resources.getString(R.string.people_management_revoke_action),
                                        destructive = true,
                                    ) {
                                        runner.run(resources.getString(R.string.person_manager_removed), refresh = ::refresh) {
                                            check(api.removePersonManager(person.id, manager.managerId).requiredData()["deleted"] == true)
                                        }
                                    }
                                }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.people_management_revoke_cd, manager.displayName)) }
                            },
                        ) {
                            Text(if (manager.managerId == selfPersonId) stringResource(R.string.people_management_member_is_you, manager.displayName) else manager.displayName)
                        }
                    }
                    val candidates = availablePersonManagers(people, person.id, managers)
                    if (candidates.isNotEmpty()) {
                        HorizontalDivider()
                        Column(Modifier.padding(16.dp)) {
                            SettingChoice(stringResource(R.string.people_management_add_manager), "", candidates.map { it.id to it.displayName }, editable) { id ->
                                val managerName = candidates.first { it.id == id }.displayName
                                confirmation = PendingConfirmation(
                                    resources.getString(R.string.people_management_add_manager_title, managerName),
                                    resources.getString(R.string.people_management_add_manager_body, person.displayName),
                                    resources.getString(R.string.people_management_add_manager),
                                ) {
                                            runner.run(resources.getString(R.string.person_manager_added, managerName), refresh = ::refresh) {
                                        api.addPersonManager(person.id, mapOf("manager_id" to id)).requiredData()
                                    }
                                }
                            }
                        }
                    }
                }

                if (person.userId == null) {
                    SettingsSection(
                        title = stringResource(R.string.people_management_activate_login),
                        description = stringResource(R.string.person_login_hint, person.displayName),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(value = username, onValueChange = { username = it.take(40) }, enabled = editable, singleLine = true,
                                label = { Text(stringResource(R.string.people_management_profile_username)) },
                                supportingText = { Text(stringResource(R.string.people_management_username_rules)) }, modifier = Modifier.fillMaxWidth())
                            PasswordOutlinedTextField(value = password, onValueChange = { password = it.take(128) }, enabled = editable,
                                label = stringResource(R.string.people_management_profile_password),
                                supportingText = stringResource(R.string.setup_password_rules), modifier = Modifier.fillMaxWidth())
                            Button(
                                enabled = editable && PROFILE_USERNAME_PATTERN.matches(username.trim()) && password.length in 12..128,
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = {
                                    val credentials = mapOf("username" to username.trim(), "password" to password)
                                    runner.run(resources.getString(R.string.people_management_login_activated), refresh = ::refresh) {
                                        api.activatePerson(person.id, credentials).requiredData()
                                        password = ""
                                        username = ""
                                    }
                                },
                            ) { Text(stringResource(R.string.people_management_activate_login)) }
                        }
                    }
                }

                if (canEditManagedProfile(person) || (person.canRelease && person.userId != null)) {
                    SettingsSection(title = stringResource(R.string.settings_section_danger)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (person.canRelease && person.userId != null) {
                                OutlinedButton(enabled = editable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                                    confirmation = PendingConfirmation(
                                        resources.getString(R.string.people_management_release_title, person.displayName),
                                        resources.getString(R.string.people_management_release_body),
                                        resources.getString(R.string.people_management_release_profile),
                                        destructive = true,
                                    ) {
                                        runner.run(resources.getString(R.string.person_released), refresh = { navController.popBackStack() }) {
                                            check(api.releasePerson(person.id).requiredData()["released"] == true)
                                        }
                                    }
                                }) { Text(stringResource(R.string.people_management_release_profile)) }
                            }
                            if (canEditManagedProfile(person)) {
                                OutlinedButton(
                                    enabled = editable,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    onClick = {
                                        confirmation = PendingConfirmation(
                                            resources.getString(R.string.people_management_delete_profile_title, person.displayName),
                                            resources.getString(R.string.people_management_delete_profile_body),
                                            resources.getString(R.string.keep_delete_memo),
                                            destructive = true,
                                        ) {
                                            runner.run(resources.getString(R.string.person_deleted), refresh = { navController.popBackStack() }) {
                                                check(api.deletePerson(person.id).requiredData()["deleted"] == true)
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.people_management_delete_profile_cd, person.displayName))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    ConfirmActionDialog(confirmation, runner.busy) { confirmation = null }
}
