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
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.ui.widgets.AgendaWidget
import com.timeleaf.ui.widgets.MonthCalendarWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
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
    private val syncRepository: SyncRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val force = inputData.getBoolean(KEY_FORCE, false)
            syncRepository.pullAll(force = force)

            // Update widgets after a successful sync. updateAll() is suspend-capable
            // and safe to invoke directly from the worker's coroutine context.
            try {
                MonthCalendarWidget().updateAll(applicationContext)
                AgendaWidget().updateAll(applicationContext)
            } catch (e: Exception) {
                android.util.Log.e("SyncWorker", "Failed to update widgets", e)
            }

            Result.success(workDataOf("synced_at" to Instant.now().toString()))
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val WORK_NAME = "timeleaf_sync"
        const val KEY_FORCE = "force"

        /** One-time full reconciliation used by the manual "Sync Now" action.
         *  force = true resets the cursor so server-side deletions that were
         *  missed by earlier incremental pulls are applied locally. */
        fun forceRequest(): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setInputData(workDataOf(KEY_FORCE to true))
                .build()

        fun periodicRequest(): PeriodicWorkRequest {
            return PeriodicWorkRequestBuilder<SyncWorker>(5, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
        }
    }
}
