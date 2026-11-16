package com.timeleaf.data.repository

import android.util.Log
import com.timeleaf.data.db.dao.SubtaskDao
import com.timeleaf.data.db.entity.SubtaskEntity
import com.timeleaf.data.network.SubtaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.sync.ConflictSessionBoundary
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
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        runCatching {
            val response = api.getSubtasks(taskId)
            val dtos = response.data ?: return
            val entities = dtos.map { it.toEntity(taskId) }
            if (response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                subtaskDao.upsertAll(entities)
            }
        }.onFailure { e ->
            Log.e(TAG, "fetchAndSync failed for task $taskId", e)
        }
    }

    /**
     * Create a subtask locally (as dirty) then push to the server.
     * On success the local placeholder is replaced with the server-assigned id.
     */
    suspend fun createSubtask(taskId: String, title: String, position: Int = 0) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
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
            if (response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                subtaskDao.replaceIfUnchanged(placeholder, dto.toEntity(taskId))
            }
        }.onFailure { e ->
            Log.e(TAG, "createSubtask API call failed", e)
        }
    }

    /** Toggle done state locally and push to server. */
    suspend fun toggleDone(subtask: SubtaskEntity) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        val newDone = !subtask.isDone
        subtaskDao.toggleDone(subtask.id, newDone)
        runCatching {
            val changed = subtaskDao.getById(subtask.id) ?: return@runCatching
            val response = api.updateSubtask(
                subtask.taskId,
                subtask.id,
                mapOf("is_done" to newDone, "title" to changed.title, "position" to changed.position),
            )
            if (response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                val saved = response.data?.toEntity(subtask.taskId)
                    ?: changed.copy(isDirty = false, syncedAt = Instant.now())
                subtaskDao.replaceIfUnchanged(changed, saved)
            }
        }.onFailure { e ->
            Log.e(TAG, "toggleDone API call failed for subtask ${subtask.id}", e)
        }
    }

    /** Soft-delete locally and push DELETE to server. */
    suspend fun deleteSubtask(subtask: SubtaskEntity) {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        subtaskDao.softDelete(subtask.id)
        runCatching {
            val changed = subtaskDao.getById(subtask.id) ?: return@runCatching
            val response = api.deleteSubtask(subtask.taskId, subtask.id)
            if (response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                subtaskDao.delete(changed.id)
            }
        }.onFailure { e ->
            Log.e(TAG, "deleteSubtask API call failed for subtask ${subtask.id}", e)
        }
    }

    suspend fun hasPendingChanges(): Boolean = subtaskDao.getAllDirtySubtasks().isNotEmpty()

    suspend fun flushPendingChanges() {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return
        for (subtask in subtaskDao.getAllDirtySubtasks()) {
            if (!ConflictSessionBoundary.isCurrent(generation)) return
            try {
                when {
                    subtask.isDeleted && subtask.syncedAt == null -> {
                        subtaskDao.delete(subtask.id)
                    }
                    subtask.isDeleted -> {
                        val response = api.deleteSubtask(subtask.taskId, subtask.id)
                        if (response.error == null && ConflictSessionBoundary.isCurrent(generation)) {
                            subtaskDao.delete(subtask.id)
                        }
                    }
                    subtask.syncedAt == null -> {
                        val response = api.createSubtask(
                            subtask.taskId,
                            mapOf("title" to subtask.title, "position" to subtask.position, "is_done" to subtask.isDone),
                        )
                        val dto = response.data
                        if (response.error == null && dto != null && ConflictSessionBoundary.isCurrent(generation)) {
                            subtaskDao.replaceIfUnchanged(subtask, dto.toEntity(subtask.taskId))
                        }
                    }
                    else -> {
                        val response = api.updateSubtask(
                            subtask.taskId,
                            subtask.id,
                            mapOf("title" to subtask.title, "position" to subtask.position, "is_done" to subtask.isDone),
                        )
                        val dto = response.data
                        if (response.error == null && dto != null && ConflictSessionBoundary.isCurrent(generation)) {
                            subtaskDao.replaceIfUnchanged(subtask, dto.toEntity(subtask.taskId))
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the change locally queued when the server is unavailable.
            }
        }
    }

    private fun SubtaskDto.toEntity(
        taskId: String,
        syncedAt: Instant = Instant.now(),
    ) = SubtaskEntity(
        id = id,
        taskId = taskId,
        createdBy = createdBy,
        title = title,
        isDone = isDone,
        position = position,
        createdAt = Instant.parse(createdAt),
        updatedAt = Instant.parse(updatedAt),
        isDirty = false,
        isDeleted = false,
        syncedAt = syncedAt,
    )
}
