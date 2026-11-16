package com.timeleaf.ui.conflict

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.timeleaf.R

@Composable
fun ConflictDialog(
    yourChanges: Map<String, Any?>,
    serverState: Map<String, Any?>,
    onAcceptServer: () -> Unit,
    onKeepYours: () -> Unit,
    onDismiss: () -> Unit,
    isResolving: Boolean = false,
    canKeepYours: Boolean = true,
    error: Int? = null,
    keepYoursUnavailableMessage: Int? = null,
) {
    Dialog(onDismissRequest = { if (!isResolving) onDismiss() }) {
        Card {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(stringResource(R.string.conflict_title), style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.conflict_body), style = MaterialTheme.typography.bodyMedium)
                Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.conflict_your_changes), style = MaterialTheme.typography.labelLarge)
                    Text(yourChanges.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.conflict_server_state), style = MaterialTheme.typography.labelLarge)
                    Text(serverState.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (!canKeepYours) {
                    Text(stringResource(keepYoursUnavailableMessage ?: R.string.conflict_version_unavailable))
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
