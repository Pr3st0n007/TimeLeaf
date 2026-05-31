package com.timeleaf.data.sync

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.ui.widgets.AgendaWidget
import com.timeleaf.ui.widgets.MonthCalendarWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant
import java.util.concurrent.TimeUnit

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val lastSync = inputData.getString("last_sync") ?: "1970-01-01T00:00:00Z"
            val response = api.getChanges(lastSync)
            val changes = response.data ?: return Result.failure()

            val events = changes.events.map { it.toEntity() }
            eventDao.upsertAll(events)

            val tasks = changes.tasks.map { it.toEntity() }
            taskDao.upsertAll(tasks)

            // Update widgets after successful sync. updateAll() is suspend-capable and
            // safe to invoke directly from the worker's coroutine context, so we don't
            // need to switch to the main dispatcher.
            try {
                MonthCalendarWidget().updateAll(applicationContext)
                AgendaWidget().updateAll(applicationContext)
            } catch (e: Exception) {
                android.util.Log.e("SyncWorker", "Failed to update widgets", e)
            }

            Result.success(
                workDataOf("synced_at" to Instant.now().toString())
            )
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    private fun EventDto.toEntity() = EventEntity(
        id = id,
        calendarId = calendar_id,
        createdBy = created_by,
        title = title,
        description = description,
        startAt = Instant.parse(start_at),
        endAt = Instant.parse(end_at),
        allDay = all_day,
        location = location,
        recurrenceRule = recurrence_rule,
        status = status,
        version = version,
        syncedAt = Instant.now(),
        createdAt = Instant.parse(created_at),
        updatedAt = Instant.parse(updated_at),
    )

    private fun TaskDto.toEntity() = TaskEntity(
        id = id,
        calendarId = calendar_id,
        createdBy = created_by,
        assignedTo = assigned_to,
        title = title,
        description = description,
        priority = priority,
        dueDate = due_date,
        status = status,
        version = version,
        syncedAt = Instant.now(),
        createdAt = Instant.parse(created_at),
        updatedAt = Instant.parse(updated_at),
    )

    companion object {
        const val WORK_NAME = "timeleaf_sync"

        fun periodicRequest(): PeriodicWorkRequest {
            return PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
        }
    }
}
