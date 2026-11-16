package com.timeleaf.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.timeleaf.data.db.entity.SubtaskEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface SubtaskDao {
    @Query("SELECT * FROM task_subtasks WHERE taskId = :taskId AND isDeleted = 0 ORDER BY position ASC")
    fun getSubtasks(taskId: String): Flow<List<SubtaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(subtask: SubtaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(subtasks: List<SubtaskEntity>)

    @Query("UPDATE task_subtasks SET isDeleted = 1, isDirty = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long = Instant.now().toEpochMilli())

    @Query("UPDATE task_subtasks SET isDone = :isDone, isDirty = 1, updatedAt = :now WHERE id = :id")
    suspend fun toggleDone(id: String, isDone: Boolean, now: Long = Instant.now().toEpochMilli())

    @Query("SELECT * FROM task_subtasks WHERE isDirty = 1 AND taskId = :taskId")
    suspend fun getDirtySubtasks(taskId: String): List<SubtaskEntity>

    @Query("SELECT * FROM task_subtasks WHERE isDirty = 1")
    suspend fun getAllDirtySubtasks(): List<SubtaskEntity>

    @Query("SELECT * FROM task_subtasks WHERE id = :id")
    suspend fun getById(id: String): SubtaskEntity?

    @Query("DELETE FROM task_subtasks WHERE id = :id")
    suspend fun delete(id: String)

    @androidx.room.Transaction
    suspend fun replaceIfUnchanged(expected: SubtaskEntity, replacement: SubtaskEntity): Boolean {
        if (getById(expected.id) != expected) return false
        upsert(replacement)
        return true
    }
}
