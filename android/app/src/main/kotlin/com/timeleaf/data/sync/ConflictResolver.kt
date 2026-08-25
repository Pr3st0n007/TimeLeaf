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
        serverVersion: Int? = null,
    ) {
        when (strategy) {
            ConflictStrategy.SERVER_WINS -> {
                // Mark local as not dirty so it gets overwritten on next sync
                eventDao.upsert(localEvent.copy(isDirty = false))
            }
            ConflictStrategy.CLIENT_WINS -> {
                // Adopt the server's version so the re-sent mutation passes the
                // backend's optimistic-concurrency check instead of conflicting again.
                eventDao.upsert(
                    localEvent.copy(
                        isDirty = true,
                        version = serverVersion ?: localEvent.version,
                    )
                )
            }
        }
    }

    suspend fun resolveTaskConflict(
        localTask: TaskEntity,
        serverDetails: Map<String, Any>?,
        strategy: ConflictStrategy = ConflictStrategy.SERVER_WINS,
        serverVersion: Int? = null,
    ) {
        when (strategy) {
            ConflictStrategy.SERVER_WINS -> {
                taskDao.upsert(localTask.copy(isDirty = false))
            }
            ConflictStrategy.CLIENT_WINS -> {
                taskDao.upsert(
                    localTask.copy(
                        isDirty = true,
                        version = serverVersion ?: localTask.version,
                    )
                )
            }
        }
    }

    enum class ConflictStrategy {
        SERVER_WINS,
        CLIENT_WINS,
    }
}
