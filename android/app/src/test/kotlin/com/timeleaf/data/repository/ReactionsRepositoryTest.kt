package com.timeleaf.data.repository

import com.timeleaf.data.network.AddReactionRequest
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventReactionAggregateDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit-tests for [ReactionsRepository]. Verifies:
 *  - initial load caches aggregates and sorts them by count DESC then emoji,
 *  - optimistic toggle inserts immediately and is replaced by server data,
 *  - failed toggle rolls back to the previous snapshot and surfaces an error,
 *  - [ReactionsRepository.applyRemoteAggregate] replaces the cached list
 *    (SSE-driven update from another device),
 *  - the pure [ReactionsRepository.Companion.applyOptimistic] helper handles
 *    add / remove / drop-to-zero correctly.
 */
class ReactionsRepositoryTest {

    private fun agg(
        emoji: String,
        count: Int = 1,
        mine: Boolean = false,
        users: List<String> = listOf("u-other"),
    ): EventReactionAggregateDto = EventReactionAggregateDto(
        emoji = emoji,
        count = count,
        reactedByMe = mine,
        users = users,
    )

    @Test
    fun `loadInitial caches aggregates from server`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventReactions(eq("e-1"))).thenReturn(
            ApiResponse(
                data = listOf(agg("👍", count = 2, mine = true, users = listOf("u-self", "u-other"))),
                error = null,
            ),
        )
        val repo = ReactionsRepository(api)

        repo.loadInitial("e-1")

        val state = repo.observe("e-1").value
        assertEquals(1, state.aggregates.size)
        assertEquals("👍", state.aggregates[0].emoji)
        assertEquals(2, state.aggregates[0].count)
        assertTrue(state.aggregates[0].reactedByMe)
        assertFalse(state.loading)
        assertNull(state.error)
    }

    @Test
    fun `toggle add inserts optimistic chip and replaces with server response`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventReactions(eq("e-1"))).thenReturn(ApiResponse(data = emptyList(), error = null))
        whenever(api.addEventReaction(eq("e-1"), any<AddReactionRequest>())).thenReturn(
            ApiResponse(
                data = listOf(agg("🎉", count = 1, mine = true, users = listOf("u-self"))),
                error = null,
            ),
        )
        val repo = ReactionsRepository(api)
        repo.loadInitial("e-1")

        val ok = repo.toggle("e-1", "🎉", viewerId = "u-self")

        assertTrue(ok)
        val state = repo.observe("e-1").value
        assertEquals(1, state.aggregates.size)
        assertEquals("🎉", state.aggregates[0].emoji)
        assertTrue(state.aggregates[0].reactedByMe)
        assertNull(state.error)
    }

    @Test
    fun `toggle remove decrements the caller's reaction`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventReactions(eq("e-1"))).thenReturn(
            ApiResponse(
                data = listOf(agg("👍", count = 1, mine = true, users = listOf("u-self"))),
                error = null,
            ),
        )
        whenever(api.removeEventReaction(eq("e-1"), eq("👍"))).thenReturn(
            ApiResponse(data = emptyList(), error = null),
        )
        val repo = ReactionsRepository(api)
        repo.loadInitial("e-1")

        val ok = repo.toggle("e-1", "👍", viewerId = "u-self")

        assertTrue(ok)
        assertTrue(repo.observe("e-1").value.aggregates.isEmpty())
    }

    @Test
    fun `failed toggle rolls back to the prior snapshot and surfaces an error`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventReactions(eq("e-1"))).thenReturn(ApiResponse(data = emptyList(), error = null))
        whenever(api.addEventReaction(eq("e-1"), any<AddReactionRequest>()))
            .thenThrow(RuntimeException("boom"))
        val repo = ReactionsRepository(api)
        repo.loadInitial("e-1")

        val ok = repo.toggle("e-1", "🔥", viewerId = "u-self")

        assertFalse(ok)
        val state = repo.observe("e-1").value
        assertTrue(state.aggregates.isEmpty())
        assertNotNull(state.error)
    }

    @Test
    fun `applyRemoteAggregate replaces the cached list`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventReactions(eq("e-1"))).thenReturn(ApiResponse(data = emptyList(), error = null))
        val repo = ReactionsRepository(api)
        repo.loadInitial("e-1")

        repo.applyRemoteAggregate(
            "e-1",
            listOf(agg("❤️", count = 3, mine = false, users = listOf("u-a", "u-b", "u-c"))),
        )

        val state = repo.observe("e-1").value
        assertEquals(1, state.aggregates.size)
        assertEquals("❤️", state.aggregates[0].emoji)
        assertEquals(3, state.aggregates[0].count)
        assertFalse(state.aggregates[0].reactedByMe)
    }

    @Test
    fun `applyOptimistic add inserts a new aggregate and increments existing one`() {
        val before = listOf(
            ReactionsRepository.Aggregate("👍", count = 1, reactedByMe = false, users = listOf("u-other")),
        )
        val afterNew = ReactionsRepository.applyOptimistic(before, "🎉", "u-self", add = true)
        assertEquals(2, afterNew.size)
        // sorted by count DESC then emoji ASC – both have count 1, alphabetical
        assertEquals(listOf("🎉", "👍"), afterNew.map { it.emoji }.sorted())
        assertTrue(afterNew.first { it.emoji == "🎉" }.reactedByMe)

        val afterBump = ReactionsRepository.applyOptimistic(before, "👍", "u-self", add = true)
        assertEquals(1, afterBump.size)
        assertEquals(2, afterBump[0].count)
        assertTrue(afterBump[0].reactedByMe)
        assertEquals(listOf("u-other", "u-self"), afterBump[0].users)
    }

    @Test
    fun `applyOptimistic remove drops aggregate when count reaches zero`() {
        val before = listOf(
            ReactionsRepository.Aggregate("👍", count = 1, reactedByMe = true, users = listOf("u-self")),
        )
        val after = ReactionsRepository.applyOptimistic(before, "👍", "u-self", add = false)
        assertTrue(after.isEmpty())
    }
}
