package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(
    tableName = "task_subtasks",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("taskId")],
)
data class SubtaskEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val createdBy: String,
    val title: String,
    val isDone: Boolean = false,
    val position: Int = 0,
    val createdAt: Instant,
    val updatedAt: Instant,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val syncedAt: Instant? = null,
)
