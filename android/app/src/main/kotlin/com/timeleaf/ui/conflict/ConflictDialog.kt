package com.timeleaf.ui.conflict

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
fun ConflictDialog(
    yourChanges: Map<String, Any?>,
    serverState: Map<String, Any?>,
    onAcceptServer: () -> Unit,
    onKeepYours: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card {
            Column(modifier = Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                Text("⚠️ Conflict Detected", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                Text("This item was modified by someone else.", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(16.dp))
                Text("Your Changes:", style = MaterialTheme.typography.labelLarge)
                Text(
                    yourChanges.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("Server State:", style = MaterialTheme.typography.labelLarge)
                Text(
                    serverState.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onKeepYours) { Text("Keep Mine") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onAcceptServer) { Text("Accept Server") }
                }
            }
        }
    }
}
