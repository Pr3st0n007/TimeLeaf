package com.timeleaf.data.sync

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConflictResolver @Inject constructor(
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
) {
    /**
     * Default conflict resolution: server wins.
     * Callers can override by passing a custom strategy.
     */
    suspend fun resolveEventConflict(
        localEvent: EventEntity,
        serverDetails: Map<String, Any>?,
        strategy: ConflictStrategy = ConflictStrategy.SERVER_WINS,
    ) {
        when (strategy) {
            ConflictStrategy.SERVER_WINS -> {
                // Mark local as not dirty so it gets overwritten on next sync
                eventDao.upsert(localEvent.copy(isDirty = false))
            }
            ConflictStrategy.CLIENT_WINS -> {
                // Bump version to force re-send
                eventDao.upsert(localEvent.copy(isDirty = true))
            }
        }
    }

    suspend fun resolveTaskConflict(
        localTask: TaskEntity,
        serverDetails: Map<String, Any>?,
        strategy: ConflictStrategy = ConflictStrategy.SERVER_WINS,
    ) {
        when (strategy) {
            ConflictStrategy.SERVER_WINS -> {
                taskDao.upsert(localTask.copy(isDirty = false))
            }
            ConflictStrategy.CLIENT_WINS -> {
                taskDao.upsert(localTask.copy(isDirty = true))
            }
        }
    }

    enum class ConflictStrategy {
        SERVER_WINS,
        CLIENT_WINS,
    }
}
