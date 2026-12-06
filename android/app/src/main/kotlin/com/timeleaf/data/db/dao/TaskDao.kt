package com.timeleaf.data.db.dao

import androidx.room.*
import com.timeleaf.data.db.entity.TaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE isDeleted = 0 OR (isDirty = 1 AND recurrenceRule IS NOT NULL AND pendingScope != 'all') ORDER BY dueDate ASC, createdAt ASC, id ASC")
    fun getAllTasks(): Flow<List<TaskEntity>>

    /**
     * Observe tasks filtered by an optional set of statuses and an optional
     * case-insensitive query that matches either the title or description.
     *
     * When [statusesEmpty] is 1, the status filter is bypassed (all statuses
     * are returned). When [queryEmpty] is 1, no text filtering is applied.
     * Deleted (tombstoned) tasks are always excluded.
     */
    @Query(
        """
        SELECT * FROM tasks
        WHERE isDeleted = 0
          AND (:statusesEmpty = 1 OR status IN (:statuses))
          AND (:queryEmpty = 1
               OR LOWER(title) LIKE '%' || :query || '%'
               OR (description IS NOT NULL AND LOWER(description) LIKE '%' || :query || '%'))
        ORDER BY
            CASE WHEN dueDate IS NULL THEN 1 ELSE 0 END,
            dueDate ASC,
            createdAt ASC,
            id ASC
        """
    )
    fun observeAll(
        statuses: List<String>,
        statusesEmpty: Int,
        query: String,
        queryEmpty: Int,
    ): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status = :status AND isDeleted = 0")
    fun getTasksByStatus(status: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id AND isDeleted = 0")
    suspend fun getTaskById(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskByIdIncludingDeleted(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE isDeleted = 0 OR (isDirty = 1 AND recurrenceRule IS NOT NULL AND pendingScope != 'all')")
    suspend fun getActiveTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE isDirty = 1")
    suspend fun getDirtyTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE calendarId = :calendarId")
    suspend fun getTasksForCalendar(calendarId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE isDeleted = 0 AND dueDate >= :startDate AND dueDate <= :endDate")
    suspend fun getTasksByDueDateRange(startDate: String, endDate: String): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<TaskEntity>)

    /** Do not overwrite edits made while a conflict dialog or network request was open. */
    @Transaction
    suspend fun replaceIfUnchanged(expected: TaskEntity, replacement: TaskEntity): Boolean {
        if (getTaskByIdIncludingDeleted(expected.id) != expected) return false
        upsert(replacement)
        return true
    }

    @Transaction
    suspend fun applySyncedCreate(expected: TaskEntity, saved: TaskEntity): Boolean {
        if (getTaskByIdIncludingDeleted(expected.id) != expected) return false
        if (saved.id != expected.id && getTaskByIdIncludingDeleted(saved.id)?.isDirty == true) return false
        delete(expected.id)
        upsert(saved)
        return true
    }

    @Transaction
    suspend fun replaceWithLocalCreateIfUnchanged(expected: TaskEntity, replacement: TaskEntity): Boolean {
        if (getTaskByIdIncludingDeleted(expected.id) != expected) return false
        if (getTaskByIdIncludingDeleted(replacement.id) != null) return false
        delete(expected.id)
        upsert(replacement)
        return true
    }

    @Transaction
    suspend fun deleteIfUnchanged(expected: TaskEntity): Boolean {
        if (getTaskByIdIncludingDeleted(expected.id) != expected) return false
        delete(expected.id)
        return true
    }

    @Transaction
    suspend fun upsertRemoteIfClean(task: TaskEntity): Boolean {
        if (getTaskByIdIncludingDeleted(task.id)?.isDirty == true) return false
        upsert(task)
        return true
    }

    @Transaction
    suspend fun deleteRemoteIfClean(id: String): Boolean {
        if (getTaskByIdIncludingDeleted(id)?.isDirty == true) return false
        delete(id)
        return true
    }

    @Transaction
    suspend fun applySyncedUpdate(expected: TaskEntity, saved: TaskEntity, next: TaskEntity?): Boolean {
        if (getTaskByIdIncludingDeleted(expected.id) != expected) return false
        if (saved.id != expected.id) {
            upsert(expected.copy(isDirty = false, pendingTaskChanges = null))
            if (getTaskByIdIncludingDeleted(saved.id)?.isDirty == true) return true
        }
        upsert(saved)
        if (next != null && getTaskByIdIncludingDeleted(next.id)?.isDirty != true) upsert(next)
        return true
    }

    @Query("UPDATE tasks SET isDeleted = 1, isDirty = 1 WHERE id = :id")
    suspend fun softDelete(id: String)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String)
}
