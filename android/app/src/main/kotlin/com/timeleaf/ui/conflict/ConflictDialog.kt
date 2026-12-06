package com.timeleaf.ui.conflict

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.timeleaf.R
import com.timeleaf.ui.settings.LocalUserPreferences

@Composable
fun ConflictDialog(
    entityType: ConflictEntityType,
    yourChanges: Map<String, Any?>,
    serverState: Map<String, Any?>,
    calendarNames: Map<String, String> = emptyMap(),
    onAcceptServer: () -> Unit,
    onKeepYours: () -> Unit,
    onDismiss: () -> Unit,
    isResolving: Boolean = false,
    canKeepYours: Boolean = true,
    error: Int? = null,
    keepYoursUnavailableMessage: Int? = null,
) {
    val context = LocalContext.current
    val preferences = LocalUserPreferences.current
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val presentation = buildConflictPresentation(
        context = context,
        entityType = entityType,
        yourChanges = yourChanges,
        serverState = serverState,
        calendarNames = calendarNames,
        preferences = preferences,
        locale = locale,
    )
    Dialog(onDismissRequest = { if (!isResolving) onDismiss() }) {
        Card {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(stringResource(R.string.conflict_title), style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.conflict_body), style = MaterialTheme.typography.bodyMedium)
                Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Spacer(modifier = Modifier.height(16.dp))
                    presentation.explanation?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (presentation.fields.isEmpty() && presentation.explanation == null) {
                        Text(stringResource(R.string.conflict_no_visible_changes))
                    } else {
                        presentation.fields.forEachIndexed { index, field ->
                            if (index > 0) Spacer(modifier = Modifier.height(12.dp))
                            Text(field.label, style = MaterialTheme.typography.labelLarge)
                            Text(
                                stringResource(R.string.conflict_value_yours, field.yourValue),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                stringResource(R.string.conflict_value_server, field.serverValue),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (!canKeepYours) {
                    if (keepYoursUnavailableMessage == null || presentation.explanation == null) {
                        Text(
                            stringResource(
                                keepYoursUnavailableMessage ?: R.string.conflict_version_unavailable,
                            ),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onAcceptServer, enabled = !isResolving, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.conflict_accept_server))
                }
                OutlinedButton(onClick = onKeepYours, enabled = !isResolving && canKeepYours, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.conflict_keep_mine))
                }
                TextButton(onClick = onDismiss, enabled = !isResolving, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.conflict_later))
                }
            }
        }
    }
}
