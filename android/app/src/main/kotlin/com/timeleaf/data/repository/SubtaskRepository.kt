package com.timeleaf.data.repository

import android.util.Log
import com.timeleaf.data.db.dao.SubtaskDao
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.network.SubtaskDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SubtaskRepository"

@Singleton
class SubtaskRepository @Inject constructor(
    private val subtaskDao: SubtaskDao,
    private val api: TimeLeafApi,
) {
    fun getSubtasks(taskId: String): Flow<List<SubtaskEntity>> =
        subtaskDao.getSubtasks(taskId)

    /** Fetch subtasks from server and upsert into local DB. */
    suspend fun fetchAndSync(taskId: String) {
        runCatching {
            val response = api.getSubtasks(taskId)
            val dtos = response.data?.items ?: return
            val entities = dtos.map { it.toEntity(taskId) }
            subtaskDao.upsertAll(entities)
        }.onFailure { e ->
            Log.e(TAG, "fetchAndSync failed for task $taskId", e)
        }
    }

    /**
     * Create a subtask locally (as dirty) then push to the server.
     * On success the local placeholder is replaced with the server-assigned id.
     */
    suspend fun createSubtask(taskId: String, title: String, position: Int = 0) {
        val localId = "local-${UUID.randomUUID()}"
        val now = Instant.now()
        val placeholder = SubtaskEntity(
            id = localId,
            taskId = taskId,
            createdBy = "",
            title = title,
            isDone = false,
            position = position,
            createdAt = now,
            updatedAt = now,
            isDirty = true,
            isDeleted = false,
            syncedAt = null,
        )
        subtaskDao.upsert(placeholder)
        runCatching {
            val response = api.createSubtask(taskId, mapOf("title" to title, "position" to position))
            val dto = response.data ?: return@runCatching
            subtaskDao.delete(localId)
            subtaskDao.upsert(dto.toEntity(taskId, syncedAt = Instant.now()))
        }.onFailure { e ->
            Log.e(TAG, "createSubtask API call failed", e)
        }
    }

    /** Toggle done state locally and push to server. */
    suspend fun toggleDone(subtask: SubtaskEntity) {
        val newDone = !subtask.isDone
        subtaskDao.toggleDone(subtask.id, newDone)
        runCatching {
            api.updateSubtask(subtask.taskId, subtask.id, mapOf("is_done" to newDone))
        }.onFailure { e ->
            Log.e(TAG, "toggleDone API call failed for subtask ${subtask.id}", e)
        }
    }

    /** Soft-delete locally and push DELETE to server. */
    suspend fun deleteSubtask(subtask: SubtaskEntity) {
        subtaskDao.softDelete(subtask.id)
        runCatching {
            api.deleteSubtask(subtask.taskId, subtask.id)
        }.onFailure { e ->
            Log.e(TAG, "deleteSubtask API call failed for subtask ${subtask.id}", e)
        }
    }

    private fun SubtaskDto.toEntity(
        taskId: String,
        syncedAt: Instant = Instant.now(),
    ) = SubtaskEntity(
        id = id,
        taskId = taskId,
        createdBy = created_by,
        title = title,
        isDone = is_done,
        position = position,
        createdAt = Instant.parse(created_at),
        updatedAt = Instant.parse(updated_at),
        isDirty = false,
        isDeleted = false,
        syncedAt = syncedAt,
    )
}
