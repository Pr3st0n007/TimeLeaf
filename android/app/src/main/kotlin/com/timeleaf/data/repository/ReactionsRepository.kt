package com.timeleaf.data.repository

import com.timeleaf.data.network.AddReactionRequest
import com.timeleaf.data.network.EventReactionAggregateDto
import com.timeleaf.data.network.TimeLeafApi
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory cache of event-reaction aggregates keyed by event-id. Each
 * entry is the same shape the backend returns from `GET /events/:id/reactions`.
 *
 *  - [loadInitial] pulls the current aggregate from the server.
 *  - [toggle] flips the caller's reaction optimistically:
 *      • adds the emoji and increments the count by one if the caller
 *        hasn't reacted with it yet,
 *      • removes the emoji and decrements the count otherwise.
 *    The server response always replaces the optimistic state. On failure
 *    the cache is rolled back to its previous snapshot.
 *  - [applyRemoteAggregate] is called by [SyncRepository] from SSE frames
 *    so a peer's reaction lands live without a round trip.
 *
 * Per-event mutations are serialized through a [Mutex] so the optimistic
 * rollback path cannot interleave with a concurrent SSE update.
 */
@Singleton
class ReactionsRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    data class Aggregate(
        val emoji: String,
        val count: Int,
        val reactedByMe: Boolean,
        val users: List<String>,
    )

    data class State(
        val aggregates: List<Aggregate> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val mutex = Mutex()
    private val states = mutableMapOf<String, MutableStateFlow<State>>()

    fun observe(eventId: String): StateFlow<State> = flowFor(eventId).asStateFlow()

    suspend fun loadInitial(eventId: String) {
        val flow = flowFor(eventId)
        flow.value = flow.value.copy(loading = true, error = null)
        val result = runCatching { api.getEventReactions(eventId) }
        val data = result.getOrNull()?.data
        if (data == null) {
            flow.value = flow.value.copy(
                loading = false,
                error = result.exceptionOrNull()?.message ?: "load_failed",
            )
            return
        }
        flow.value = State(aggregates = data.map { it.toDomain() }, loading = false, error = null)
    }

    /**
     * Adds the emoji if the caller hasn't reacted with it, otherwise
     * removes it. Returns true if the request was issued and the server
     * acknowledged it.
     */
    suspend fun toggle(eventId: String, emoji: String, viewerId: String): Boolean {
        val flow = flowFor(eventId)
        val snapshot: State
        val willAdd: Boolean
        mutex.withLock {
            snapshot = flow.value
            val existing = snapshot.aggregates.firstOrNull { it.emoji == emoji }
            willAdd = existing?.reactedByMe != true
            val optimistic = applyOptimistic(snapshot.aggregates, emoji, viewerId, add = willAdd)
            flow.value = snapshot.copy(aggregates = optimistic, error = null)
        }
        val response = runCatching {
            if (willAdd) {
                api.addEventReaction(eventId, AddReactionRequest(emoji))
            } else {
                api.removeEventReaction(eventId, emoji)
            }
        }
        val data = response.getOrNull()?.data
        if (data == null) {
            // Roll back optimistic update; serialize with [Mutex] so we
            // don't fight a concurrent SSE update that arrived in between.
            mutex.withLock {
                flow.value = snapshot.copy(
                    error = response.exceptionOrNull()?.message ?: "toggle_failed",
                )
            }
            return false
        }
        mutex.withLock {
            flow.value = State(aggregates = data.map { it.toDomain() }, loading = false, error = null)
        }
        return true
    }

    /** SSE hook — replaces the cached aggregate with the server-broadcast list. */
    suspend fun applyRemoteAggregate(eventId: String, aggregates: List<EventReactionAggregateDto>) {
        val flow = flowFor(eventId)
        mutex.withLock {
            flow.value = flow.value.copy(aggregates = aggregates.map { it.toDomain() })
        }
    }

    fun clearError(eventId: String) {
        val flow = flowFor(eventId)
        if (flow.value.error != null) {
            flow.value = flow.value.copy(error = null)
        }
    }

    /** Clears all in-memory reaction state (used when switching backend env). */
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

    internal companion object {
        /** Recomputes the cached aggregate as if the toggle had already
         *  succeeded. Visible for tests. */
        fun applyOptimistic(
            current: List<Aggregate>,
            emoji: String,
            viewerId: String,
            add: Boolean,
        ): List<Aggregate> {
            val existing = current.firstOrNull { it.emoji == emoji }
            val updated = if (add) {
                if (existing == null) {
                    Aggregate(emoji = emoji, count = 1, reactedByMe = true, users = listOf(viewerId))
                } else {
                    existing.copy(
                        count = existing.count + 1,
                        reactedByMe = true,
                        users = if (viewerId in existing.users) existing.users else existing.users + viewerId,
                    )
                }
            } else {
                existing?.copy(
                    count = (existing.count - 1).coerceAtLeast(0),
                    reactedByMe = false,
                    users = existing.users.filterNot { it == viewerId },
                )
            }
            val next = current.toMutableList()
            val index = next.indexOfFirst { it.emoji == emoji }
            when {
                updated == null -> Unit
                updated.count == 0 -> if (index >= 0) next.removeAt(index)
                index >= 0 -> next[index] = updated
                else -> next.add(updated)
            }
            return next.sortedWith(
                compareByDescending<Aggregate> { it.count }.thenBy { it.emoji },
            )
        }
    }
}

private fun EventReactionAggregateDto.toDomain(): ReactionsRepository.Aggregate =
    ReactionsRepository.Aggregate(emoji = emoji, count = count, reactedByMe = reactedByMe, users = users)
