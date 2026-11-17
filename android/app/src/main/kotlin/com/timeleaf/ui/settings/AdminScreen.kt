package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.AdminCreateUserRequest
import com.timeleaf.data.network.AdminResetPasswordRequest
import com.timeleaf.data.network.AdminSettingsRequest
import com.timeleaf.data.network.AdminUserDto
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

private val ADMIN_USERNAME_PATTERN = Regex("^[a-zA-Z0-9._-]{3,40}$")

/**
 * Administration: the self-registration policy is staged and saved; creating,
 * resetting and deleting users are explicit actions with their own dialogs.
 */
@Composable
fun AdminScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val api = remember(context) { context.uiDeps().api() }
    val guard = LocalUnsavedChangesGuard.current
    val currentUserId = remember { SessionStore.userId(context) }
    val forbidden = stringResource(R.string.admin_forbidden)
    val runner = rememberOperationRunner { failure ->
        if (failure is HttpException && failure.code() == 403) forbidden else null
    }

    var selfRegBaseline by remember { mutableStateOf(false) }
    var selfRegDraft by remember { mutableStateOf(false) }
    var users by remember { mutableStateOf<List<AdminUserDto>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var resetTarget by remember { mutableStateOf<AdminUserDto?>(null) }
    var deleteTarget by remember { mutableStateOf<AdminUserDto?>(null) }

    suspend fun refresh() {
        val (settings, list) = withContext(Dispatchers.IO) {
            api.getAdminSettings().requiredData() to api.getAdminUsers().requiredData()
        }
        if (selfRegDraft == selfRegBaseline) selfRegDraft = settings.allowSelfRegistration
        selfRegBaseline = settings.allowSelfRegistration
        users = list.items.sortedWith(compareByDescending<AdminUserDto> { it.isAdmin }.thenBy { it.displayName.lowercase() })
        loaded = true
    }
    fun load() = runner.run(retry = ::load) { refresh() }
    LaunchedEffect(Unit) { load() }

    val isDirty = loaded && selfRegDraft != selfRegBaseline
    fun discard() { selfRegDraft = selfRegBaseline }
    fun save(): Boolean {
        if (!isDirty || runner.busy) return false
        val next = selfRegDraft
        runner.run(resources.getString(if (next) R.string.admin_self_registration_enabled else R.string.admin_self_registration_disabled), tag = OperationRunner.SAVE_TAG) {
            val saved = withContext(Dispatchers.IO) { api.updateAdminSettings(AdminSettingsRequest(next)).requiredData() }
            selfRegBaseline = saved.allowSelfRegistration
            selfRegDraft = saved.allowSelfRegistration
        }
        return true
    }

    val dialogOpen = showCreate || resetTarget != null || deleteTarget != null
    val guardSaving = runner.busy && loaded
    val guardFailed = runner.lastFailed
    if (!dialogOpen) {
        SideEffect {
            guard.register(isDirty = isDirty, saving = guardSaving, discard = ::discard, save = ::save, failed = guardFailed, leaveWhenDone = true)
        }
    }
    DisposableEffect(guard) { onDispose { guard.unregister() } }

    val editable = loaded && !runner.busy
    val dialogError = (runner.status as? FormStatus.Error)?.message

    SettingsScaffold(
        title = stringResource(R.string.admin_title),
        onBack = { guard.requestLeave { navController.popBackStack() } },
        actions = {
            IconButton(onClick = ::load, enabled = !runner.busy) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.admin_refresh))
            }
        },
        bottomBar = { SettingsSaveBar(isDirty = isDirty, saving = runner.isSaving, onSave = { save() }, onDiscard = ::discard) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (runner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LeavePendingBanner(guard, Modifier.padding(horizontal = 12.dp))
            if (!dialogOpen) SettingsStatusBanner(runner.status, Modifier.padding(horizontal = 12.dp))

            SettingsSection(title = stringResource(R.string.admin_section_access)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.admin_allow_self_registration),
                    description = stringResource(R.string.admin_allow_self_registration_hint),
                    checked = selfRegDraft,
                    enabled = editable,
                    onCheckedChange = { selfRegDraft = it },
                )
            }

            SettingsSection(
                title = pluralStringResource(R.plurals.admin_users_header, users.size, users.size),
                description = stringResource(R.string.admin_users_hint),
            ) {
                if (loaded && users.isEmpty()) {
                    Text(stringResource(R.string.admin_no_users), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
                users.forEachIndexed { index, user ->
                    if (index > 0) HorizontalDivider()
                    val isSelf = user.id == currentUserId
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    user.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (user.isAdmin) {
                                    AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(R.string.admin_badge)) })
                                }
                                if (isSelf) {
                                    Text(stringResource(R.string.admin_you), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(
                                "@${user.username}" + (user.email?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { runner.clearStatus(); resetTarget = user }, enabled = editable) {
                            Icon(Icons.Default.LockReset, contentDescription = stringResource(R.string.admin_reset_password_cd, user.displayName))
                        }
                        IconButton(onClick = { runner.clearStatus(); deleteTarget = user }, enabled = editable && !isSelf) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.admin_delete_user_cd, user.displayName),
                                tint = if (isSelf) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                HorizontalDivider()
                FilledTonalButton(enabled = editable, onClick = { runner.clearStatus(); showCreate = true }, modifier = Modifier.padding(16.dp).heightIn(min = 48.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.admin_create_user))
                }
            }
        }
    }

    if (showCreate) {
        AdminCreateUserDialog(
            busy = runner.busy,
            error = dialogError,
            onDismiss = { runner.clearStatus(); showCreate = false },
            onCreate = { request ->
                runner.run(resources.getString(R.string.admin_user_created, request.displayName), refresh = ::refresh) {
                    withContext(Dispatchers.IO) { api.createAdminUser(request).requiredData() }
                    showCreate = false
                }
            },
        )
    }

    resetTarget?.let { target ->
        AdminResetPasswordDialog(
            user = target,
            busy = runner.busy,
            error = dialogError,
            onDismiss = { runner.clearStatus(); resetTarget = null },
            onReset = { password ->
                runner.run(resources.getString(R.string.admin_password_reset_done, target.displayName)) {
                    withContext(Dispatchers.IO) { api.resetAdminUserPassword(target.id, AdminResetPasswordRequest(password)) }
                    resetTarget = null
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!runner.busy) { runner.clearStatus(); deleteTarget = null } },
            title = { Text(stringResource(R.string.admin_delete_user_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.admin_delete_user_body, target.displayName, target.username))
                    dialogError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !runner.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        runner.run(resources.getString(R.string.admin_user_deleted, target.displayName), refresh = ::refresh) {
                            withContext(Dispatchers.IO) { api.deleteAdminUser(target.id) }
                            deleteTarget = null
                        }
                    },
                ) { Text(stringResource(if (runner.busy) R.string.tasks_saving else R.string.tasks_delete)) }
            },
            dismissButton = {
                TextButton(enabled = !runner.busy, onClick = { runner.clearStatus(); deleteTarget = null }) { Text(stringResource(R.string.event_cancel)) }
            },
        )
    }
}

@Composable
private fun AdminCreateUserDialog(
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (AdminCreateUserRequest) -> Unit,
) {
    var displayName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isAdmin by rememberSaveable { mutableStateOf(false) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val isDirty = displayName.isNotBlank() || username.isNotBlank() || email.isNotBlank() || password.isNotBlank() || isAdmin
    val guardFailed = error != null
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy, discard = {
            displayName = ""
            username = ""
            email = ""
            password = ""
            isAdmin = false
        }, failed = guardFailed, leaveWhenDone = true)
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    val usernameValid = ADMIN_USERNAME_PATTERN.matches(username.trim())
    val passwordValid = password.length in 8..128
    val emailValid = email.isBlank() || android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val canSubmit = !busy && displayName.isNotBlank() && usernameValid && passwordValid && emailValid

    AlertDialog(
        onDismissRequest = requestDismiss,
        title = { Text(stringResource(R.string.admin_create_user)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = displayName, onValueChange = { displayName = it.take(120) },
                    label = { Text(stringResource(R.string.register_label_display_name)) },
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username, onValueChange = { username = it.take(40) },
                    label = { Text(stringResource(R.string.register_label_username)) },
                    isError = username.isNotEmpty() && !usernameValid,
                    supportingText = { Text(stringResource(R.string.setup_username_rules)) },
                    singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email, onValueChange = { email = it },
                    label = { Text(stringResource(R.string.register_label_email_optional)) },
                    isError = !emailValid, singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text(stringResource(R.string.admin_initial_password)) },
                    supportingText = { Text(stringResource(R.string.setup_password_rules)) },
                    isError = password.isNotEmpty() && !passwordValid,
                    singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = isAdmin, enabled = !busy, role = Role.Checkbox) { isAdmin = !isAdmin },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = isAdmin, onCheckedChange = null, enabled = !busy)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.admin_make_admin))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = {
                    onCreate(
                        AdminCreateUserRequest(
                            username = username.trim(),
                            email = email.trim().ifBlank { null },
                            password = password,
                            displayName = displayName.trim(),
                            isAdmin = isAdmin,
                        )
                    )
                },
            ) { Text(stringResource(if (busy) R.string.tasks_saving else R.string.admin_create)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = requestDismiss) { Text(stringResource(R.string.event_cancel)) }
        },
    )
}

@Composable
private fun AdminResetPasswordDialog(
    user: AdminUserDto,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onReset: (String) -> Unit,
) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val isDirty = password.isNotBlank() || confirm.isNotBlank()
    val guardFailed = error != null
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy, discard = {
            password = ""
            confirm = ""
        }, failed = guardFailed, leaveWhenDone = true)
    }
    DisposableEffect(unsavedChangesGuard, user.id) {
        onDispose { unsavedChangesGuard.unregister() }
    }
    val passwordValid = password.length in 8..128
    val matches = confirm == password

    AlertDialog(
        onDismissRequest = requestDismiss,
        title = { Text(stringResource(R.string.admin_reset_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.admin_reset_password_body, user.displayName))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text(stringResource(R.string.admin_new_password)) },
                    supportingText = { Text(stringResource(R.string.setup_password_rules)) },
                    isError = password.isNotEmpty() && !passwordValid,
                    singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirm, onValueChange = { confirm = it },
                    label = { Text(stringResource(R.string.register_confirm_password)) },
                    isError = confirm.isNotEmpty() && !matches,
                    singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && passwordValid && matches, onClick = { onReset(password) }) {
                Text(stringResource(if (busy) R.string.tasks_saving else R.string.admin_reset_password_action))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = requestDismiss) { Text(stringResource(R.string.event_cancel)) }
        },
    )
}
