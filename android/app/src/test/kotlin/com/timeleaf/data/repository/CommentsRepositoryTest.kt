package com.timeleaf.data.repository

import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CreateEventCommentRequest
import com.timeleaf.data.network.EventCommentDto
import com.timeleaf.data.network.EventCommentPageDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateEventCommentRequest
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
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
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Unit-tests for [CommentsRepository]. Verifies:
 *   - initial load fetches the newest page and exposes hasMore correctly,
 *   - optimistic insert appends a temp entry that is later replaced by the
 *     server response (T-D1 acceptance: own comments are immediately visible),
 *   - failed create rolls the optimistic entry back and surfaces an error,
 *   - cursor pagination merges older pages without duplicates,
 *   - SSE-driven upsert and delete update the cached state in place.
 */
class CommentsRepositoryTest {

    private fun dto(
        id: String,
        author: String = "u-self",
        body: String = "hi",
        createdAt: String = "2026-05-01T10:00:00Z",
    ): EventCommentDto = EventCommentDto(
        id = id,
        eventId = "e-1",
        authorId = author,
        body = body,
        createdAt = createdAt,
        updatedAt = createdAt,
        deletedAt = null,
    )

    @Test
    fun `loadInitial caches comments newest-first and exposes hasMore`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventComments(eq("e-1"), eq(null), any())).thenReturn(
            ApiResponse(
                data = EventCommentPageDto(
                    items = listOf(dto("c2", createdAt = "2026-05-01T10:02:00Z"), dto("c1")),
                    nextCursor = "cursor-1",
                ),
                error = null,
            ),
        )
        val repo = CommentsRepository(api)

        repo.loadInitial("e-1")

        val state = repo.observe("e-1").value
        assertEquals(listOf("c2", "c1"), state.comments.map { it.id })
        assertTrue(state.hasMore)
        assertEquals("cursor-1", state.nextCursor)
        assertFalse(state.loading)
    }

    @Test
    fun `create inserts optimistic temp entry and replaces it with the server response`() = runTest {
        val api = mock<TimeLeafApi>()
        val serverDto = dto("real-1", body = "hello")
        whenever(api.createEventComment(eq("e-1"), any<CreateEventCommentRequest>()))
            .thenReturn(ApiResponse(data = serverDto, error = null))
        val repo = CommentsRepository(api)

        val result = repo.create("e-1", authorId = "u-self", body = "hello")

        assertTrue(result.isSuccess)
        val state = repo.observe("e-1").value
        assertEquals(1, state.comments.size)
        assertEquals("real-1", state.comments.first().id)
        verify(api).createEventComment(eq("e-1"), eq(CreateEventCommentRequest("hello")))
    }

    @Test
    fun `create exposes optimistic comment only until delayed server result arrives`() = runTest {
        val api = mockk<TimeLeafApi>()
        val pending = CompletableDeferred<ApiResponse<EventCommentDto>>()
        coEvery { api.createEventComment("e-1", CreateEventCommentRequest("hello")) } coAnswers { pending.await() }
        val repo = CommentsRepository(api)

        val result = async { repo.create("e-1", "u-self", "hello") }
        testScheduler.runCurrent()

        val optimistic = repo.observe("e-1").value.comments.single()
        assertTrue(optimistic.id.startsWith("temp-"))
        assertEquals("hello", optimistic.body)
        assertTrue(repo.observe("e-1").value.comments.isNotEmpty())

        pending.complete(ApiResponse(dto("real-1", body = "hello"), null))

        assertTrue(result.await().isSuccess)
        assertEquals(listOf("real-1"), repo.observe("e-1").value.comments.map { it.id })
    }

    @Test
    fun `delayed create failure removes optimistic comment and is not successful`() = runTest {
        val api = mockk<TimeLeafApi>()
        val pending = CompletableDeferred<ApiResponse<EventCommentDto>>()
        coEvery { api.createEventComment("e-1", CreateEventCommentRequest("nope")) } coAnswers { pending.await() }
        val repo = CommentsRepository(api)

        val result = async { repo.create("e-1", "u-self", "nope") }
        testScheduler.runCurrent()
        assertEquals(1, repo.observe("e-1").value.comments.size)

        pending.complete(ApiResponse(null, ApiError("server", "boom", null)))

        assertTrue(result.await().isFailure)
        assertTrue(repo.observe("e-1").value.comments.isEmpty())
        assertNotNull(repo.observe("e-1").value.error)
    }

    @Test
    fun `failed create rolls back the optimistic entry and surfaces an error`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.createEventComment(eq("e-1"), any<CreateEventCommentRequest>()))
            .thenReturn(ApiResponse(data = null, error = ApiError("server", "boom", null)))
        val repo = CommentsRepository(api)

        val result = repo.create("e-1", "u-self", "nope")

        assertTrue(result.isFailure)
        val state = repo.observe("e-1").value
        assertTrue(state.comments.isEmpty())
        assertNotNull(state.error)
    }

    @Test
    fun `loadOlder appends comments and clears hasMore when cursor is null`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.getEventComments(eq("e-1"), eq(null), any())).thenReturn(
            ApiResponse(
                data = EventCommentPageDto(
                    items = listOf(dto("c3", createdAt = "2026-05-01T10:03:00Z")),
                    nextCursor = "cursor-x",
                ),
                error = null,
            ),
        )
        whenever(api.getEventComments(eq("e-1"), eq("cursor-x"), any())).thenReturn(
            ApiResponse(
                data = EventCommentPageDto(
                    items = listOf(
                        dto("c2", createdAt = "2026-05-01T10:02:00Z"),
                        dto("c1", createdAt = "2026-05-01T10:01:00Z"),
                    ),
                    nextCursor = null,
                ),
                error = null,
            ),
        )
        val repo = CommentsRepository(api)
        repo.loadInitial("e-1")

        repo.loadOlder("e-1")

        val state = repo.observe("e-1").value
        assertEquals(listOf("c3", "c2", "c1"), state.comments.map { it.id })
        assertFalse(state.hasMore)
        assertNull(state.nextCursor)
    }

    @Test
    fun `applyRemoteUpsert inserts a new comment and replaces an existing one`() = runTest {
        val api = mock<TimeLeafApi>()
        val repo = CommentsRepository(api)

        repo.applyRemoteUpsert("e-1", dto("c1", body = "first"))
        repo.applyRemoteUpsert("e-1", dto("c1", body = "edited"))
        repo.applyRemoteUpsert("e-1", dto("c2", body = "from-peer", createdAt = "2026-05-01T11:00:00Z"))

        val state = repo.observe("e-1").value
        assertEquals(2, state.comments.size)
        // Newest first thanks to the sort applied during upsert.
        assertEquals("c2", state.comments[0].id)
        assertEquals("edited", state.comments.first { it.id == "c1" }.body)
    }

    @Test
    fun `applyRemoteDelete removes the comment from the cache`() = runTest {
        val api = mock<TimeLeafApi>()
        val repo = CommentsRepository(api)
        repo.applyRemoteUpsert("e-1", dto("c1"))
        repo.applyRemoteUpsert("e-1", dto("c2"))

        repo.applyRemoteDelete("e-1", "c1")

        val ids = repo.observe("e-1").value.comments.map { it.id }
        assertEquals(listOf("c2"), ids)
    }

    @Test
    fun `update swaps the cached entry with the server response`() = runTest {
        val api = mock<TimeLeafApi>()
        val repo = CommentsRepository(api)
        repo.applyRemoteUpsert("e-1", dto("c1", body = "old"))
        val updated = dto("c1", body = "new").copy(updatedAt = "2026-05-01T11:00:00Z")
        whenever(api.updateEventComment(eq("e-1"), eq("c1"), any<UpdateEventCommentRequest>()))
            .thenReturn(ApiResponse(data = updated, error = null))

        val result = repo.update("e-1", "c1", "new")

        assertTrue(result.isSuccess)
        assertEquals("new", repo.observe("e-1").value.comments.first().body)
    }
}
