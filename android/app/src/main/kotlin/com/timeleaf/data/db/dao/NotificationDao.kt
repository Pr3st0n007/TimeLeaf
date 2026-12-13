package com.timeleaf.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.timeleaf.data.db.entity.NotificationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE ownerUserId = :ownerUserId ORDER BY createdAt DESC")
    fun observeAll(ownerUserId: String): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE ownerUserId = :ownerUserId AND readAt IS NULL")
    fun observeUnreadCount(ownerUserId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM notifications WHERE ownerUserId = :ownerUserId AND isDirty = 1")
    fun observePendingReadCount(ownerUserId: String): Flow<Int>

    @Query("SELECT * FROM notifications WHERE id = :id AND ownerUserId = :ownerUserId")
    suspend fun getById(id: String, ownerUserId: String): NotificationEntity?

    @Query(
        "SELECT * FROM notifications WHERE ownerUserId = :ownerUserId AND type = 'reminder' " +
            "AND targetType = :targetType AND targetId = :targetId AND readAt IS NULL",
    )
    suspend fun getUnreadReminders(ownerUserId: String, targetType: String, targetId: String): List<NotificationEntity>

    @Query("SELECT * FROM notifications WHERE isDirty = 1 AND ownerUserId = :ownerUserId")
    suspend fun getDirty(ownerUserId: String): List<NotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<NotificationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: NotificationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(item: NotificationEntity): Long

    @Query("UPDATE notifications SET readAt = :readAt, isDirty = :dirty WHERE id = :id AND ownerUserId = :ownerUserId AND readAt IS NULL")
    suspend fun markRead(id: String, ownerUserId: String, readAt: Long, dirty: Boolean): Int

    @Query("UPDATE notifications SET readAt = :readAt, isDirty = :dirty WHERE ownerUserId = :ownerUserId AND readAt IS NULL")
    suspend fun markAllRead(ownerUserId: String, readAt: Long, dirty: Boolean): Int

    @Query("UPDATE notifications SET isDirty = 0 WHERE id = :id AND ownerUserId = :ownerUserId")
    suspend fun clearDirty(id: String, ownerUserId: String)

    /** Deletes read, synced entries older than the newest [keep] entries of the account. */
    @Query(
        "DELETE FROM notifications WHERE ownerUserId = :ownerUserId AND readAt IS NOT NULL AND isDirty = 0 " +
            "AND id NOT IN (SELECT id FROM notifications WHERE ownerUserId = :ownerUserId " +
            "ORDER BY createdAt DESC LIMIT :keep)",
    )
    suspend fun pruneRead(ownerUserId: String, keep: Int)

    @Query("DELETE FROM notifications WHERE ownerUserId = :ownerUserId AND eventId IS NOT NULL AND id NOT IN (:visibleIds)")
    suspend fun removeHiddenEventNotifications(ownerUserId: String, visibleIds: List<String>)
}
