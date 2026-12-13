package com.timeleaf.data.sync

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.ui.widgets.AgendaWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * 15-minute fallback sync. Real-time updates flow through
 * [com.timeleaf.data.sync.SseSyncClient]; this worker keeps the device
 * consistent during prolonged background phases when SSE is stopped.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val mutationQueue: MutationQueue,
    private val syncRepository: SyncRepository,
    private val subtaskRepository: SubtaskRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val generation = ConflictSessionBoundary.capture()
            if (!SessionStore.hasSession(applicationContext) ||
                !ConflictSessionBoundary.isCurrent(generation)
            ) {
                return Result.success()
            }
            val force = inputData.getBoolean(KEY_FORCE, false)
            mutationQueue.flush()
            subtaskRepository.flushPendingChanges()
            if (!ConflictSessionBoundary.isCurrent(generation)) return Result.success()
            syncRepository.pullAll(force = force)
            if (!ConflictSessionBoundary.isCurrent(generation)) return Result.success()

            // Update widgets after a successful sync.
            try {
                AgendaWidget().updateAll(applicationContext)
            } catch (e: Exception) {
                android.util.Log.e("SyncWorker", "Failed to update widgets", e)
            }

            Result.success(workDataOf("synced_at" to Instant.now().toString()))
        } catch (cancelled: CancellationException) {
            // A stopped worker is rescheduled by WorkManager; it is not a failed attempt.
            throw cancelled
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val WORK_NAME = "timeleaf_sync"
        const val TAG = "timeleaf_sync"
        const val KEY_FORCE = "force"

        /** One-time full reconciliation used by the manual "Sync Now" action.
         *  force = true resets the cursor so server-side deletions that were
         *  missed by earlier incremental pulls are applied locally. It waits for a
         *  connection instead of using up its attempts while offline. */
        fun forceRequest(): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setInputData(workDataOf(KEY_FORCE to true))
                .setConstraints(connected())
                .addTag(TAG)
                .build()

        private fun connected(): Constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun periodicRequest(): PeriodicWorkRequest {
            return PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connected())
                .addTag(TAG)
                .build()
        }
    }
}
