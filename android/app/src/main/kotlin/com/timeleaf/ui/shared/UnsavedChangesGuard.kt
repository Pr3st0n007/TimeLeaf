package com.timeleaf.ui.shared

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.timeleaf.R

@Stable
class UnsavedChangesGuard {
    var hasUnsavedChanges by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var confirmationVisible by mutableStateOf(false)
        private set

    private var discardChanges: (() -> Unit)? = null
    private var pendingAction: (() -> Unit)? = null

    fun register(isDirty: Boolean, saving: Boolean, discard: () -> Unit) {
        hasUnsavedChanges = isDirty
        isSaving = saving
        discardChanges = discard
    }

    fun unregister() {
        hasUnsavedChanges = false
        isSaving = false
        discardChanges = null
        pendingAction = null
        confirmationVisible = false
    }

    fun requestLeave(action: () -> Unit) {
        if (confirmationVisible) return
        if (isSaving) {
            confirmationVisible = true
            pendingAction = null
            return
        }
        if (!hasUnsavedChanges) {
            action()
            return
        }
        pendingAction = action
        confirmationVisible = true
    }

    fun continueEditing() {
        pendingAction = null
        confirmationVisible = false
    }

    fun discardAndLeave() {
        if (isSaving) {
            continueEditing()
            return
        }
        val action = pendingAction
        pendingAction = null
        confirmationVisible = false
        discardChanges?.invoke()
        hasUnsavedChanges = false
        action?.invoke()
    }
}

val LocalUnsavedChangesGuard = staticCompositionLocalOf { UnsavedChangesGuard() }

@Composable
fun UnsavedChangesGuardDialog(guard: UnsavedChangesGuard) {
    if (!guard.confirmationVisible) return

    val saving = guard.isSaving
    AlertDialog(
        onDismissRequest = guard::continueEditing,
        title = { Text(stringResource(if (saving) R.string.unsaved_changes_saving_title else R.string.unsaved_changes_title)) },
        text = {
            Text(stringResource(if (saving) R.string.unsaved_changes_saving_body else R.string.unsaved_changes_body))
        },
        confirmButton = {
            if (saving) {
                TextButton(onClick = guard::continueEditing) { Text(stringResource(R.string.unsaved_changes_continue)) }
            } else {
                TextButton(onClick = guard::discardAndLeave) { Text(stringResource(R.string.unsaved_changes_discard)) }
            }
        },
        dismissButton = {
            if (!saving) {
                TextButton(onClick = guard::continueEditing) { Text(stringResource(R.string.unsaved_changes_continue)) }
            }
        },
    )
}
