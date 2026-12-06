package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.GroupDto
import com.timeleaf.data.network.GroupMemberDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps

/** Staged per-member roles; keys are member ids. */
internal data class MemberRoleDraft(val role: String, val calendarRole: String)

internal fun List<GroupMemberDto>.roleDrafts(): Map<String, MemberRoleDraft> =
    associate { it.id to MemberRoleDraft(it.role, it.calendarRole) }

/**
 * One group: the name and member roles are staged and saved together. Inviting,
 * adding, accepting, removing, leaving and deleting are explicit actions. The
 * calendar role chosen for invitations is a reusable default, not an edit.
 */
@Composable
fun GroupDetailScreen(navController: NavController, groupId: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val api = remember(context) { context.uiDeps().api() }
    val repository = remember(context) { context.uiDeps().offlineCollaborationRepository() }
    val guard = LocalUnsavedChangesGuard.current
    val runner = rememberOperationRunner()

    var groups by remember { mutableStateOf<List<GroupDto>>(emptyList()) }
    var members by remember { mutableStateOf<List<GroupMemberDto>>(emptyList()) }
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var usingCache by remember { mutableStateOf(false) }
    var nameBaseline by remember { mutableStateOf("") }
    var nameDraft by remember { mutableStateOf("") }
    var rolesBaseline by remember { mutableStateOf<Map<String, MemberRoleDraft>>(emptyMap()) }
    var rolesDraft by remember { mutableStateOf<Map<String, MemberRoleDraft>>(emptyMap()) }
    var inviteUsername by remember { mutableStateOf("") }
    var inviteCalendarRole by remember { mutableStateOf("reader") }
    var confirmation by remember { mutableStateOf<PendingConfirmation?>(null) }

    val group = groups.firstOrNull { it.id == groupId }
    val isAdmin = group?.role == "admin" && group.acceptedAt != null
    val selfPersonId = remember(people) { people.firstOrNull { it.userId == SessionStore.userId(context) }?.id }

    suspend fun refresh() {
        val groupsResult = repository.groups()
        val nextGroups = groupsResult.values
        val nextGroup = nextGroups.firstOrNull { it.id == groupId }
        val membersResult = if (nextGroup?.acceptedAt != null) repository.groupMembers(groupId) else null
        val nextMembers = membersResult?.values.orEmpty()
        val peopleResult = repository.people()
        val nextPeople = peopleResult.values
        usingCache = groupsResult.isCached || membersResult?.isCached == true || peopleResult.isCached
        val nextName = nextGroup?.name.orEmpty()
        val nextRoles = nextMembers.roleDrafts()
        // Keep edits the user made while a refresh was running.
        if (nameDraft == nameBaseline) nameDraft = nextName
        rolesDraft = nextRoles.mapValues { (id, value) -> rolesDraft[id]?.takeIf { it != rolesBaseline[id] } ?: value }
        nameBaseline = nextName
        rolesBaseline = nextRoles
        groups = nextGroups
        members = nextMembers
        people = nextPeople
        loaded = true
    }
    fun load() = runner.run(retry = ::load) { refresh() }
    LaunchedEffect(groupId) { load() }

    val nameChanged = isAdmin && nameDraft.isNotBlank() && nameDraft.trim() != nameBaseline
    val changedRoles = rolesDraft.filter { (id, value) -> rolesBaseline[id] != value }
    val isDirty = nameChanged || changedRoles.isNotEmpty()

    fun discard() {
        nameDraft = nameBaseline
        rolesDraft = rolesBaseline
    }

    fun save(): Boolean {
        val target = group ?: return false
        if (!isDirty) return false
        val changes = buildList {
            if (nameChanged) add(StagedChange(resources.getString(R.string.people_management_group_name)) {
                api.renameGroup(target.id, mapOf("name" to nameDraft.trim())).requiredData()
                nameBaseline = nameDraft.trim()
            })
            changedRoles.forEach { (memberId, draft) ->
                val baseline = rolesBaseline[memberId] ?: return@forEach
                val memberName = members.firstOrNull { it.id == memberId }?.displayName ?: memberId
                if (draft.role != baseline.role) add(StagedChange(resources.getString(R.string.people_management_role_for, memberName)) {
                    api.changeGroupRole(target.id, memberId, mapOf("role" to draft.role)).requiredData()
                    rolesBaseline = rolesBaseline + (memberId to (rolesBaseline.getValue(memberId).copy(role = draft.role)))
                })
                if (draft.calendarRole != baseline.calendarRole) add(StagedChange(resources.getString(R.string.group_calendar_role_for, memberName)) {
                    api.changeGroupRole(target.id, memberId, mapOf("calendar_role" to draft.calendarRole)).requiredData()
                    rolesBaseline = rolesBaseline + (memberId to (rolesBaseline.getValue(memberId).copy(calendarRole = draft.calendarRole)))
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
    DisposableEffect(guard, groupId) { onDispose { guard.unregister() } }

    val goBack = { guard.requestLeave { navController.popBackStack() } }
    val editable = loaded && !runner.busy && !usingCache

    SettingsScaffold(
        title = group?.name ?: stringResource(R.string.people_management_groups_tab),
        onBack = goBack,
        bottomBar = {
            if (isAdmin) {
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
            if (group == null) {
                if (loaded) Text(stringResource(R.string.people_management_no_groups), Modifier.padding(20.dp))
                return@Column
            }

            if (group.acceptedAt == null) {
                SettingsSection(title = stringResource(R.string.group_invitation_title)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.people_invitation_body, groupRoleLabel(group.role)))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = editable, onClick = {
                                runner.run(resources.getString(R.string.people_management_invitation_accepted), refresh = ::refresh) {
                                    api.respondGroup(group.id, mapOf("accept" to true)).requiredData()
                                }
                            }) { Text(stringResource(R.string.people_management_accept)) }
                            TextButton(enabled = editable, onClick = {
                                runner.run(resources.getString(R.string.people_management_invitation_declined), refresh = { navController.popBackStack() }) {
                                    api.respondGroup(group.id, mapOf("accept" to false)).requiredData()
                                }
                            }) { Text(stringResource(R.string.people_management_decline)) }
                        }
                    }
                }
                return@Column
            }

            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(group.name, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.people_group_role_subtitle, groupRoleLabel(group.role)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (isAdmin) {
                SettingsSection(title = stringResource(R.string.people_management_group_name)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it.take(120) },
                        enabled = editable,
                        singleLine = true,
                        isError = nameDraft.isBlank(),
                        label = { Text(stringResource(R.string.people_management_name)) },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }

            SettingsSection(
                title = stringResource(R.string.people_management_members),
                description = if (isAdmin) stringResource(R.string.group_members_hint) else null,
            ) {
                if (members.isEmpty()) Text(stringResource(R.string.people_management_no_members), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                members.forEachIndexed { index, member ->
                    if (index > 0) HorizontalDivider()
                    val self = member.personId == selfPersonId
                    val lastAdmin = isLastAcceptedAdmin(member, members)
                    val draft = rolesDraft[member.id] ?: MemberRoleDraft(member.role, member.calendarRole)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (self) stringResource(R.string.people_management_member_is_you, member.displayName) else member.displayName,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(
                                R.string.people_management_invitation_or_joined,
                                groupRoleLabel(member.role),
                                stringResource(if (member.acceptedAt == null) R.string.people_management_invitation_pending_status else R.string.people_management_joined_status),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (lastAdmin) Text(stringResource(R.string.people_management_last_admin), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        if (isAdmin) {
                            SettingChoice(stringResource(R.string.people_management_role_for, member.displayName), draft.role, groupRoleChoices(), editable && !lastAdmin) { role ->
                                rolesDraft = rolesDraft + (member.id to draft.copy(role = role))
                            }
                            if (draft.role == "member" && member.acceptedAt != null) {
                                SettingChoice(stringResource(R.string.people_management_calendar_role), draft.calendarRole, groupCalendarRoleChoices(), editable) { calendarRole ->
                                    rolesDraft = rolesDraft + (member.id to draft.copy(calendarRole = calendarRole))
                                }
                            }
                        }
                        if (isAdmin || self) {
                            val action = when {
                                member.acceptedAt == null -> stringResource(R.string.people_management_cancel_invitation)
                                self -> stringResource(R.string.people_management_leave_group)
                                else -> stringResource(R.string.people_management_remove_member)
                            }
                            TextButton(
                                enabled = editable && !lastAdmin,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                onClick = {
                                    confirmation = PendingConfirmation(
                                        action,
                                        if (member.acceptedAt == null) resources.getString(R.string.people_management_cancel_invitation_body, member.displayName)
                                        else resources.getString(R.string.people_management_remove_member_body, member.displayName),
                                        action,
                                        destructive = true,
                                    ) {
                                        runner.run(action, refresh = { if (self) navController.popBackStack() else refresh() }) {
                                            api.removeGroupMember(group.id, member.id).requiredData()
                                        }
                                    }
                                },
                            ) { Text(action) }
                        }
                    }
                }
            }

            if (isAdmin) {
                SettingsSection(
                    title = stringResource(R.string.group_invite_title),
                    description = stringResource(R.string.group_invite_hint),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingChoice(stringResource(R.string.people_management_calendar_role), inviteCalendarRole, groupCalendarRoleChoices(), editable) { inviteCalendarRole = it }
                        OutlinedTextField(
                            value = inviteUsername,
                            onValueChange = { inviteUsername = it },
                            enabled = editable,
                            singleLine = true,
                            label = { Text(stringResource(R.string.people_management_invite_username)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(enabled = editable && inviteUsername.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            val invited = inviteUsername.trim()
                            runner.run(resources.getString(R.string.people_management_invite_sent), refresh = ::refresh) {
                                api.addGroupMember(group.id, mapOf("username" to invited, "calendar_role" to inviteCalendarRole)).requiredData()
                                inviteUsername = ""
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.group_send_invitation))
                        }
                        val candidates = people.filter { it.canManage && members.none { member -> member.personId == it.id } }
                        if (candidates.isNotEmpty()) {
                            HorizontalDivider()
                            SettingChoice(stringResource(R.string.people_management_add_managed_person), "", candidates.map { it.id to it.displayName }, editable) { id ->
                                val personName = candidates.first { it.id == id }.displayName
                                confirmation = PendingConfirmation(
                                    resources.getString(R.string.group_add_person_title, personName),
                                    resources.getString(R.string.group_add_person_body, personName, group.name),
                                    resources.getString(R.string.people_management_add_managed_person),
                                ) {
                                        runner.run(resources.getString(R.string.people_management_person_added), refresh = ::refresh) {
                                        api.addGroupMember(group.id, mapOf("person_id" to id, "calendar_role" to inviteCalendarRole)).requiredData()
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSection(title = stringResource(R.string.settings_section_danger)) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedButton(
                            enabled = editable,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            onClick = {
                                confirmation = PendingConfirmation(
                                    resources.getString(R.string.people_management_delete_group_title, group.name),
                                    resources.getString(R.string.people_management_delete_group_body),
                                    resources.getString(R.string.keep_delete_memo),
                                    destructive = true,
                                ) {
                                        runner.run(resources.getString(R.string.group_deleted), refresh = { navController.popBackStack() }) {
                                        check(api.deleteGroup(group.id).requiredData()["deleted"] == true)
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.group_delete, group.name))
                        }
                    }
                }
            }
        }
    }

    ConfirmActionDialog(confirmation, runner.busy) { confirmation = null }
}
