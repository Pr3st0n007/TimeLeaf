package com.timeleaf.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import com.timeleaf.data.repository.toApiError
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.util.userFacingErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

private val ADMIN_USERNAME_PATTERN = Regex("^[a-zA-Z0-9._-]{3,40}$")

/**
 * Administration: server-wide self-registration toggle and user management
 * (create, reset password, delete). Mirrors the web "Administration" settings card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentUserId = remember { SessionStore.userId(context) }

    var allowSelfRegistration by remember { mutableStateOf(false) }
    var users by remember { mutableStateOf<List<AdminUserDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var resetTarget by remember { mutableStateOf<AdminUserDto?>(null) }
    var deleteTarget by remember { mutableStateOf<AdminUserDto?>(null) }

    fun describe(failure: Exception): String = when (failure) {
        is HttpException -> if (failure.code() == 403) context.getString(R.string.admin_forbidden) else context.userFacingErrorMessage(failure)
        else -> context.userFacingErrorMessage(failure)
    }

    suspend fun load() {
        loading = true
        error = null
        try {
            val api = context.uiDeps().api()
            val (settings, list) = withContext(Dispatchers.IO) {
                api.getAdminSettings().requiredData() to api.getAdminUsers().requiredData()
            }
            allowSelfRegistration = settings.allow_self_registration
            users = list.items.sortedWith(compareByDescending<AdminUserDto> { it.is_admin }.thenBy { it.display_name.lowercase() })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = describe(failure)
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }

    fun run(block: suspend () -> String?) {
        busy = true
        error = null
        notice = null
        scope.launch {
            try {
                notice = block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = describe(failure)
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.admin_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { load() } }, enabled = !loading && !busy) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.admin_refresh))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.admin_create_user)) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            notice?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }

            item {
                Text(stringResource(R.string.admin_section_access), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(selected = allowSelfRegistration, enabled = !loading && !busy, role = Role.Switch) {
                            val next = !allowSelfRegistration
                            run {
                                val saved = withContext(Dispatchers.IO) {
                                    context.uiDeps().api().updateAdminSettings(AdminSettingsRequest(next)).requiredData()
                                }
                                allowSelfRegistration = saved.allow_self_registration
                                context.getString(
                                    if (saved.allow_self_registration) R.string.admin_self_registration_enabled
                                    else R.string.admin_self_registration_disabled
                                )
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.admin_allow_self_registration))
                        Text(
                            stringResource(R.string.admin_allow_self_registration_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = allowSelfRegistration, onCheckedChange = null, enabled = !loading && !busy)
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    pluralStringResource(R.plurals.admin_users_header, users.size, users.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!loading && users.isEmpty() && error == null) {
                item {
                    Text(stringResource(R.string.admin_no_users), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(users, key = { it.id }) { user ->
                val isSelf = user.id == currentUserId
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    user.display_name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (user.is_admin) {
                                    AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(R.string.admin_badge)) })
                                }
                                if (isSelf) {
                                    Text(stringResource(R.string.admin_you), style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        IconButton(onClick = { resetTarget = user }, enabled = !busy) {
                            Icon(Icons.Default.LockReset, contentDescription = stringResource(R.string.admin_reset_password_cd, user.display_name))
                        }
                        IconButton(onClick = { deleteTarget = user }, enabled = !busy && !isSelf) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.admin_delete_user_cd, user.display_name),
                                tint = if (isSelf) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AdminCreateUserDialog(
            busy = busy,
            onDismiss = { showCreate = false },
            onCreate = { request ->
                run {
                    val created = withContext(Dispatchers.IO) { context.uiDeps().api().createAdminUser(request).requiredData() }
                    users = (users + created).sortedWith(compareByDescending<AdminUserDto> { it.is_admin }.thenBy { it.display_name.lowercase() })
                    showCreate = false
                    context.getString(R.string.admin_user_created, created.display_name)
                }
            },
        )
    }

    resetTarget?.let { target ->
        AdminResetPasswordDialog(
            user = target,
            busy = busy,
            onDismiss = { resetTarget = null },
            onReset = { password ->
                run {
                    withContext(Dispatchers.IO) {
                        context.uiDeps().api().resetAdminUserPassword(target.id, AdminResetPasswordRequest(password))
                    }
                    resetTarget = null
                    context.getString(R.string.admin_password_reset_done, target.display_name)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!busy) deleteTarget = null },
            title = { Text(stringResource(R.string.admin_delete_user_title)) },
            text = { Text(stringResource(R.string.admin_delete_user_body, target.display_name, target.username)) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        run {
                            withContext(Dispatchers.IO) { context.uiDeps().api().deleteAdminUser(target.id) }
                            users = users.filterNot { it.id == target.id }
                            deleteTarget = null
                            context.getString(R.string.admin_user_deleted, target.display_name)
                        }
                    },
                ) { Text(stringResource(R.string.tasks_delete)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleteTarget = null }) { Text(stringResource(R.string.event_cancel)) }
            },
        )
    }
}

@Composable
private fun AdminCreateUserDialog(
    busy: Boolean,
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
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy && isDirty, discard = {
            displayName = ""
            username = ""
            email = ""
            password = ""
            isAdmin = false
        })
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            display_name = displayName.trim(),
                            is_admin = isAdmin,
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
    onDismiss: () -> Unit,
    onReset: (String) -> Unit,
) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val isDirty = password.isNotBlank() || confirm.isNotBlank()
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = isDirty, saving = busy && isDirty, discard = {
            password = ""
            confirm = ""
        })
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
                Text(stringResource(R.string.admin_reset_password_body, user.display_name))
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
