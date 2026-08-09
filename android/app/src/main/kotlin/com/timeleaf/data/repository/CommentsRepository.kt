package com.timeleaf.data.repository

import com.timeleaf.data.network.CreateEventCommentRequest
import com.timeleaf.data.network.EventCommentDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateEventCommentRequest
import com.timeleaf.domain.model.EventComment
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory chat-style cache of event comments keyed by event-id.
 *
 *  - Comments are observed via [observe] and updated optimistically. Server
 *    responses replace the optimistic temp entry by `id`.
 *  - SSE-driven upsert/delete is applied via [applyRemoteUpsert] and
 *    [applyRemoteDelete] which the [SyncRepository] forwards from the
 *    [com.timeleaf.data.sync.SseRemoteSink] callbacks.
 *  - Pagination is cursor-based: [loadInitial] fetches the newest page,
 *    [loadOlder] continues with the persisted `next_cursor`. State exposes
 *    `hasMore` so the UI can show a "load more" affordance.
 *
 * Storage is intentionally in-memory only — comments are cheap to refetch
 * and TimeLeaf already persists the events themselves in Room.
 */
@Singleton
class CommentsRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    data class State(
        val comments: List<EventComment> = emptyList(),
        val nextCursor: String? = null,
        val hasMore: Boolean = false,
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val mutex = Mutex()
    private val states = mutableMapOf<String, MutableStateFlow<State>>()

    /** Hot stream of cached comments (newest-first) for a single event. */
    fun observe(eventId: String): StateFlow<State> = flowFor(eventId).asStateFlow()

    /** Fetches the newest page from the server, replacing any cached state. */
    suspend fun loadInitial(eventId: String, limit: Int = DEFAULT_PAGE_SIZE) {
        val flow = flowFor(eventId)
        flow.value = flow.value.copy(loading = true, error = null)
        val response = runCatching { api.getEventComments(eventId, cursor = null, limit = limit) }
        val page = response.getOrNull()?.data
        if (page == null) {
            flow.value = flow.value.copy(
                loading = false,
                error = response.exceptionOrNull()?.message ?: "load_failed",
            )
            return
        }
        val mapped = page.items.map { it.toDomain() }
        flow.value = State(
            comments = mapped.sortedByDescending { it.createdAt },
            nextCursor = page.next_cursor,
            hasMore = page.next_cursor != null,
            loading = false,
            error = null,
        )
    }

    /** Pulls the next older page using the persisted [State.nextCursor]. */
    suspend fun loadOlder(eventId: String, limit: Int = DEFAULT_PAGE_SIZE) {
        val flow = flowFor(eventId)
        val cursor = flow.value.nextCursor ?: return
        if (flow.value.loading) return
        flow.value = flow.value.copy(loading = true, error = null)
        val response = runCatching { api.getEventComments(eventId, cursor = cursor, limit = limit) }
        val page = response.getOrNull()?.data
        if (page == null) {
            flow.value = flow.value.copy(
                loading = false,
                error = response.exceptionOrNull()?.message ?: "load_failed",
            )
            return
        }
        val mapped = page.items.map { it.toDomain() }
        flow.value = flow.value.copy(
            comments = mergeOlder(flow.value.comments, mapped),
            nextCursor = page.next_cursor,
            hasMore = page.next_cursor != null,
            loading = false,
        )
    }

    /**
     * Optimistically appends a comment authored by [authorId] and replaces
     * the entry once the server acknowledges. On failure the temp entry is
     * removed and the error is exposed on [State.error] so the UI can
     * re-enable the input.
     */
    suspend fun create(eventId: String, authorId: String, body: String): Result<EventComment> {
        val tempId = "temp-${UUID.randomUUID()}"
        val now = Instant.now()
        val optimistic = EventComment(
            id = tempId,
            eventId = eventId,
            authorId = authorId,
            body = body,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        val flow = flowFor(eventId)
        flow.value = flow.value.copy(
            comments = listOf(optimistic) + flow.value.comments,
            error = null,
        )
        val response = runCatching {
            api.createEventComment(eventId, CreateEventCommentRequest(body = body))
        }
        val dto = response.getOrNull()?.data
        if (dto == null) {
            flow.value = flow.value.copy(
                comments = flow.value.comments.filterNot { it.id == tempId },
                error = response.exceptionOrNull()?.message ?: "create_failed",
            )
            return Result.failure(response.exceptionOrNull() ?: IllegalStateException("create_failed"))
        }
        val real = dto.toDomain()
        flow.value = flow.value.copy(
            comments = flow.value.comments.map { if (it.id == tempId) real else it },
        )
        return Result.success(real)
    }

    /** Updates an existing own comment. Server response replaces the entry. */
    suspend fun update(eventId: String, commentId: String, body: String): Result<EventComment> {
        val flow = flowFor(eventId)
        val response = runCatching {
            api.updateEventComment(eventId, commentId, UpdateEventCommentRequest(body = body))
        }
        val dto = response.getOrNull()?.data
        if (dto == null) {
            flow.value = flow.value.copy(
                error = response.exceptionOrNull()?.message ?: "update_failed",
            )
            return Result.failure(response.exceptionOrNull() ?: IllegalStateException("update_failed"))
        }
        val updated = dto.toDomain()
        flow.value = flow.value.copy(
            comments = flow.value.comments.map { if (it.id == updated.id) updated else it },
            error = null,
        )
        return Result.success(updated)
    }

    /** Soft-deletes a comment. Allowed for the author or the calendar owner;
     *  the server enforces the rule and surfaces a 403 otherwise. */
    suspend fun delete(eventId: String, commentId: String): Result<Unit> {
        val flow = flowFor(eventId)
        val response = runCatching { api.deleteEventComment(eventId, commentId) }
        if (response.isFailure || response.getOrNull()?.data == null) {
            flow.value = flow.value.copy(
                error = response.exceptionOrNull()?.message ?: "delete_failed",
            )
            return Result.failure(response.exceptionOrNull() ?: IllegalStateException("delete_failed"))
        }
        flow.value = flow.value.copy(
            comments = flow.value.comments.filterNot { it.id == commentId },
            error = null,
        )
        return Result.success(Unit)
    }

    /** SSE hook — adds a new comment or replaces an existing one in place. */
    suspend fun applyRemoteUpsert(eventId: String, dto: EventCommentDto) {
        val flow = flowFor(eventId)
        mutex.withLock {
            val current = flow.value.comments
            val incoming = dto.toDomain()
            val existing = current.indexOfFirst { it.id == incoming.id }
            val next = if (existing >= 0) {
                current.toMutableList().also { it[existing] = incoming }
            } else {
                (listOf(incoming) + current).sortedByDescending { it.createdAt }
            }
            flow.value = flow.value.copy(comments = next)
        }
    }

    /** SSE hook — removes a comment by id. */
    suspend fun applyRemoteDelete(eventId: String, commentId: String) {
        val flow = flowFor(eventId)
        mutex.withLock {
            flow.value = flow.value.copy(
                comments = flow.value.comments.filterNot { it.id == commentId },
            )
        }
    }

    /** Clears the cached error message after the UI has shown it. */
    fun clearError(eventId: String) {
        val flow = flowFor(eventId)
        if (flow.value.error != null) {
            flow.value = flow.value.copy(error = null)
        }
    }

    /** Clears all in-memory comment state (used when switching backend env). */
    fun clearAll() {
        synchronized(states) {
            states.values.forEach { it.value = State() }
            states.clear()
        }
    }

    private fun flowFor(eventId: String): MutableStateFlow<State> =
        synchronized(states) {
            states.getOrPut(eventId) { MutableStateFlow(State()) }
        }

    companion object {
        const val DEFAULT_PAGE_SIZE = 30
    }
}

private fun EventCommentDto.toDomain(): EventComment = EventComment(
    id = id,
    eventId = event_id,
    authorId = author_id,
    body = body,
    createdAt = Instant.parse(created_at),
    updatedAt = Instant.parse(updated_at),
    deletedAt = deleted_at?.let(Instant::parse),
)

private fun mergeOlder(existing: List<EventComment>, older: List<EventComment>): List<EventComment> {
    val seen = existing.map { it.id }.toHashSet()
    val merged = existing + older.filter { it.id !in seen }
    return merged.sortedByDescending { it.createdAt }
}
