package com.timeleaf.data.repository

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.SyncWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TimeLeafApi,
    private val taskDao: TaskDao,
) {
    fun schedulePeriodicSync() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            SyncWorker.periodicRequest(),
        )
    }

    fun cancelSync() {
        WorkManager.getInstance(context).cancelUniqueWork(SyncWorker.WORK_NAME)
    }

    /**
     * Fetch tasks modified after [updatedAfter] from the server and upsert
     * them into the local DB. Local dirty rows are skipped to avoid clobbering
     * pending offline edits.
     */
    suspend fun pullTasks(updatedAfter: Instant? = null) {
        val cutoff = updatedAfter ?: Instant.EPOCH
        val response = api.getChanges(cutoff.toString())
        val changes = response.data ?: return
        val dirtyIds = taskDao.getDirtyTasks().map { it.id }.toSet()
        val now = Instant.now()
        val entities = changes.tasks
            .filter { it.id !in dirtyIds }
            .map { dto ->
                TaskEntity(
                    id = dto.id,
                    calendarId = dto.calendar_id,
                    createdBy = dto.created_by,
                    assignedTo = dto.assigned_to,
                    title = dto.title,
                    description = dto.description,
                    priority = dto.priority,
                    dueDate = dto.due_date,
                    status = dto.status,
                    version = dto.version,
                    syncedAt = now,
                    isDirty = false,
                    isDeleted = false,
                    createdAt = Instant.parse(dto.created_at),
                    updatedAt = Instant.parse(dto.updated_at),
                )
            }
        if (entities.isNotEmpty()) {
            taskDao.upsertAll(entities)
        }
    }
}

