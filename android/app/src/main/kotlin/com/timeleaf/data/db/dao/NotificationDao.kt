package com.timeleaf.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.timeleaf.data.db.entity.NotificationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE readAt IS NULL")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM notifications WHERE id = :id")
    suspend fun getById(id: String): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE isDirty = 1")
    suspend fun getDirty(): List<NotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<NotificationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: NotificationEntity)

    @Query("UPDATE notifications SET readAt = :readAt, isDirty = :dirty WHERE id = :id AND readAt IS NULL")
    suspend fun markRead(id: String, readAt: Long, dirty: Boolean): Int

    @Query("UPDATE notifications SET readAt = :readAt, isDirty = :dirty WHERE readAt IS NULL")
    suspend fun markAllRead(readAt: Long, dirty: Boolean): Int

    @Query("UPDATE notifications SET isDirty = 0 WHERE id = :id")
    suspend fun clearDirty(id: String)

    @Query("DELETE FROM notifications WHERE eventId IS NOT NULL AND id NOT IN (:visibleIds)")
    suspend fun removeHiddenEventNotifications(visibleIds: List<String>)
}
