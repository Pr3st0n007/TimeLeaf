package com.timeleaf.data.repository

import com.timeleaf.data.network.CreateMemoRequest
import com.timeleaf.data.network.MemoDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateMemoRequest
import com.timeleaf.domain.model.Memo
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Network-only access to calendar memos ("Keep", T-E2).
 *
 * Memos are cheap to refetch and scoped to the currently selected calendar,
 * so no Room caching is used — same trade-off as [CommentsRepository].
 */
@Singleton
class MemosRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    suspend fun list(calendarId: String): List<Memo> {
        val response = api.getMemos(calendarId)
        val data = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to load memos")
        return data.map { it.toDomain() }
    }

    suspend fun create(calendarId: String, body: String): Memo {
        val response = api.createMemo(calendarId, CreateMemoRequest(body))
        val data = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to create memo")
        return data.toDomain()
    }

    suspend fun update(id: String, body: String): Memo {
        val response = api.updateMemo(id, UpdateMemoRequest(body))
        val data = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to update memo")
        return data.toDomain()
    }

    suspend fun delete(id: String) {
        val response = api.deleteMemo(id)
        // A calendar memo that is already gone has the outcome the user asked for.
        if (!response.isSuccessful && response.code() != 404) {
            throw IllegalStateException("Failed to delete memo (HTTP ${response.code()})")
        }
    }

    private fun MemoDto.toDomain() = Memo(
        id = id,
        calendarId = calendarId,
        authorId = authorId,
        authorName = authorName,
        body = body,
        createdAt = parseInstant(createdAt),
        updatedAt = parseInstant(updatedAt),
        commentsCount = commentsCount,
    )

    private fun parseInstant(value: String): Instant =
        runCatching { Instant.parse(value) }.getOrDefault(Instant.now())
}
