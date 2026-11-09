package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.timeleaf.R
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.GroupDto
import com.timeleaf.data.network.GroupMemberDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.PersonManagerDto
import com.timeleaf.data.network.PersonShareDto
import com.timeleaf.data.network.TimeLeafApi

@Composable
internal fun localizedVisibilityChoices(): List<Pair<String, String>> = listOf(
    "none" to stringResource(R.string.visibility_choice_none),
    "busy" to stringResource(R.string.visibility_choice_busy),
    "title" to stringResource(R.string.visibility_choice_title),
    "full" to stringResource(R.string.visibility_choice_full),
)

@Composable
internal fun groupCalendarRoleChoices(): List<Pair<String, String>> = listOf(
    "reader" to stringResource(R.string.role_reader),
    "editor" to stringResource(R.string.role_member),
)

@Composable
internal fun groupRoleChoices(): List<Pair<String, String>> = listOf(
    "member" to stringResource(R.string.people_management_member_role),
    "admin" to stringResource(R.string.people_management_admin_role),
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
            OutlinedButton(enabled = enabled, onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.small) {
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

/** A one-off action that must be confirmed before it runs. */
internal data class PendingConfirmation(
    val title: String,
    val message: String,
    val actionLabel: String,
    val destructive: Boolean = false,
    val submit: () -> Unit,
)

@Composable
internal fun ConfirmActionDialog(confirmation: PendingConfirmation?, busy: Boolean, onDismiss: () -> Unit) {
    val pending = confirmation ?: return
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(pending.title) },
        text = { Text(pending.message) },
        confirmButton = {
            TextButton(
                enabled = !busy,
                colors = if (pending.destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
                onClick = { onDismiss(); pending.submit() },
            ) { Text(pending.actionLabel) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.event_cancel)) } },
    )
}
