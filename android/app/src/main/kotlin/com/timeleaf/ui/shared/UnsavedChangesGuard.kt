package com.timeleaf.ui.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.timeleaf.R

/**
 * Tracks the edit state of the screen currently in front of the user and
 * intercepts leave requests (back, close, navigation).
 *
 * Screens re-register on every composition via [register]. Legacy callers only
 * pass `isDirty`/`saving`/`discard` and keep the two-choice dialog. Settings
 * screens additionally pass [register]'s `save` and `leaveWhenDone` to get
 * "Save and leave" and automatic leaving once an in-progress request succeeds.
 */
@Stable
class UnsavedChangesGuard {
    var hasUnsavedChanges by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var confirmationVisible by mutableStateOf(false)
        private set
    var canSaveAndLeave by mutableStateOf(false)
        private set

    /** A leave request is waiting for the in-progress save/operation to finish. */
    var leavePending by mutableStateOf(false)
        private set

    private var discardChanges: (() -> Unit)? = null
    private var saveChanges: (() -> Boolean)? = null
    private var pendingAction: (() -> Unit)? = null
    private var leaveWhenDone = false
    private var saveJustRequested = false

    /**
     * @param save starts saving the screen synchronously (so `saving` is true on the next composition) and returns
     *   `false` when nothing was started (e.g. validation failed).
     * @param failed true when the request that just finished did not succeed; keeps the user on the screen.
     * @param leaveWhenDone queue leave requests made while [saving] instead of blocking them.
     */
    fun register(
        isDirty: Boolean,
        saving: Boolean,
        discard: () -> Unit,
        save: (() -> Boolean)? = null,
        failed: Boolean = false,
        leaveWhenDone: Boolean = false,
    ) {
        // A save that completes before the next composition is never observed as saving.
        val wasSaving = isSaving || saveJustRequested
        saveJustRequested = false
        hasUnsavedChanges = isDirty
        isSaving = saving
        discardChanges = discard
        saveChanges = save
        canSaveAndLeave = save != null
        this.leaveWhenDone = leaveWhenDone
        if (leavePending && wasSaving && !saving) {
            val action = pendingAction
            pendingAction = null
            leavePending = false
            when {
                failed -> Unit
                isDirty -> { pendingAction = action; confirmationVisible = true }
                else -> action?.invoke()
            }
        }
    }

    fun unregister() {
        hasUnsavedChanges = false
        isSaving = false
        canSaveAndLeave = false
        leavePending = false
        leaveWhenDone = false
        saveJustRequested = false
        discardChanges = null
        saveChanges = null
        pendingAction = null
        confirmationVisible = false
    }

    fun requestLeave(action: () -> Unit) {
        if (confirmationVisible || leavePending) return
        if (isSaving) {
            if (leaveWhenDone) {
                pendingAction = action
                leavePending = true
            } else {
                confirmationVisible = true
                pendingAction = null
            }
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

    fun cancelPendingLeave() {
        if (!leavePending) return
        leavePending = false
        pendingAction = null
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

    fun saveAndLeave() {
        val save = saveChanges ?: return
        if (isSaving) return
        confirmationVisible = false
        if (save()) {
            leavePending = true
            saveJustRequested = true
        } else {
            pendingAction = null
        }
    }
}

@Stable
class LogoutNavigationGuard {
    var isBlocked by mutableStateOf(false)
        private set

    fun updateBlockedState(blocked: Boolean) {
        isBlocked = blocked
    }

    fun requestNavigation(action: () -> Unit) {
        if (!isBlocked) action()
    }
}

val LocalLogoutNavigationGuard = staticCompositionLocalOf { LogoutNavigationGuard() }

val LocalUnsavedChangesGuard = staticCompositionLocalOf { UnsavedChangesGuard() }

@Composable
fun UnsavedChangesGuardDialog(guard: UnsavedChangesGuard) {
    if (!guard.confirmationVisible) return

    val saving = guard.isSaving
    when {
        saving -> AlertDialog(
            onDismissRequest = guard::continueEditing,
            title = { Text(stringResource(R.string.unsaved_changes_saving_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_saving_body)) },
            confirmButton = {
                TextButton(onClick = guard::continueEditing) { Text(stringResource(R.string.unsaved_changes_continue)) }
            },
        )
        guard.canSaveAndLeave -> AlertDialog(
            onDismissRequest = guard::continueEditing,
            title = { Text(stringResource(R.string.unsaved_changes_save_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_save_body)) },
            confirmButton = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = guard::saveAndLeave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.unsaved_changes_save_and_leave))
                    }
                    OutlinedButton(
                        onClick = guard::discardAndLeave,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.unsaved_changes_discard_and_leave))
                    }
                    TextButton(onClick = guard::continueEditing, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.unsaved_changes_continue))
                    }
                }
            },
        )
        else -> AlertDialog(
            onDismissRequest = guard::continueEditing,
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_body)) },
            confirmButton = {
                TextButton(onClick = guard::discardAndLeave) { Text(stringResource(R.string.unsaved_changes_discard)) }
            },
            dismissButton = {
                TextButton(onClick = guard::continueEditing) { Text(stringResource(R.string.unsaved_changes_continue)) }
            },
        )
    }
}
