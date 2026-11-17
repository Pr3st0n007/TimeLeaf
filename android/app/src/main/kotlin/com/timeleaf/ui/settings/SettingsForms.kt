package com.timeleaf.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.timeleaf.R
import com.timeleaf.ui.util.userFacingErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Feedback shown by [SettingsStatusBanner] after a save or an action. */
sealed interface FormStatus {
    val message: String

    data class Success(override val message: String) : FormStatus

    /** The action itself succeeded, but a follow-up (refresh) or part of a batch did not. */
    data class Partial(override val message: String) : FormStatus

    data class Error(override val message: String, val retry: (() -> Unit)? = null) : FormStatus
}

/**
 * Runs one request at a time and turns its outcome into a [FormStatus].
 *
 * [lastFailed] tells the unsaved-changes guard whether a queued leave may
 * proceed. A refresh failure after a completed operation is reported as
 * [FormStatus.Partial]; cancellations keep the user on the current screen.
 */
@Stable
class OperationRunner(
    private val scope: CoroutineScope,
    private val describe: (Throwable) -> String,
    private val refreshFailedMessage: String,
) {
    var busy by mutableStateOf(false)
        private set
    /** Identifies the running operation, e.g. [SAVE_TAG] for a staged Save; null when idle. */
    var busyTag by mutableStateOf<Any?>(null)
        private set
    var status by mutableStateOf<FormStatus?>(null)
    var lastFailed by mutableStateOf(false)
        private set
    private var version by mutableIntStateOf(0)

    val isSaving: Boolean get() = busy && busyTag == SAVE_TAG

    fun clearStatus() {
        status = null
    }

    fun run(
        successMessage: String? = null,
        retry: (() -> Unit)? = null,
        refresh: (suspend () -> Unit)? = null,
        tag: Any? = null,
        operation: suspend () -> Unit,
    ) {
        val current = ++version
        busy = true
        busyTag = tag
        status = null
        lastFailed = false
        scope.launch {
            var completed = false
            try {
                operation()
                completed = true
                refresh?.invoke()
                if (current == version && successMessage != null) status = FormStatus.Success(successMessage)
            } catch (cancelled: CancellationException) {
                if (current == version) {
                    lastFailed = true
                    status = if (completed) {
                        FormStatus.Partial(listOfNotNull(successMessage?.trimEnd('.'), refreshFailedMessage).joinToString(". "))
                    } else {
                        FormStatus.Error(describe(cancelled), retry)
                    }
                }
                throw cancelled
            } catch (failure: Exception) {
                if (current == version) {
                    if (completed) {
                        status = FormStatus.Partial(listOfNotNull(successMessage?.trimEnd('.'), refreshFailedMessage).joinToString(". "))
                    } else {
                        lastFailed = true
                        status = if (failure is StagedSaveFailure && failure.outcome.applied > 0) {
                            FormStatus.Partial(describe(failure))
                        } else {
                            FormStatus.Error(describe(failure), retry)
                        }
                    }
                }
            } finally {
                if (current == version) {
                    busy = false
                    busyTag = null
                }
            }
        }
    }

    companion object {
        const val SAVE_TAG = "save"
    }
}

/** @param describeOverride returns a message for failures the screen knows better, or null to use the default. */
@Composable
fun rememberOperationRunner(describeOverride: ((Throwable) -> String?)? = null): OperationRunner {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val refreshFailed = resources.getString(R.string.people_management_refresh_failed)
    return remember(scope, resources) {
        OperationRunner(scope, { failure ->
            describeOverride?.invoke(failure) ?: when (failure) {
                is StagedSaveFailure -> resources.getString(
                    R.string.settings_partial_save,
                    failure.outcome.applied,
                    failure.outcome.total,
                    failure.outcome.failedLabel.orEmpty(),
                    context.userFacingErrorMessage(failure.outcome.failure ?: failure),
                )
                else -> context.userFacingErrorMessage(failure)
            }
        }, refreshFailed)
    }
}

/** One independently persisted edit that is part of a staged Save. */
data class StagedChange(val label: String, val apply: suspend () -> Unit)

data class StagedSaveOutcome(
    val applied: Int,
    val total: Int,
    val failedLabel: String? = null,
    val failure: Throwable? = null,
) {
    val complete: Boolean get() = failure == null
}

/** Thrown by a Save operation so the runner reports how much of the batch was persisted. */
class StagedSaveFailure(val outcome: StagedSaveOutcome) : RuntimeException(outcome.failure)

/** Applies [changes] in order and stops at the first failure so the remaining edits stay in the draft. */
suspend fun applyStagedChanges(changes: List<StagedChange>): StagedSaveOutcome {
    var applied = 0
    for ((label, apply) in changes) {
        try {
            apply()
            applied++
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return StagedSaveOutcome(applied, changes.size, label, failure)
        }
    }
    return StagedSaveOutcome(applied, changes.size)
}
