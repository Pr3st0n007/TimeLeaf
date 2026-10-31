package com.timeleaf.data.repository

import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.MemoCommentDto
import com.timeleaf.data.network.MemoCommentPageDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class MemoInteractionsRepositoryTest {
    @Test
    fun `listComments follows every cursor page`() = runTest {
        val api = mock<TimeLeafApi>()
        val firstPage = (1..30).map { commentDto("comment-$it", it) }
        whenever(api.getMemoComments(eq("memo-1"), eq(null), eq(100))).thenReturn(
            ApiResponse(data = MemoCommentPageDto(firstPage, "older"), error = null),
        )
        whenever(api.getMemoComments(eq("memo-1"), eq("older"), eq(100))).thenReturn(
            ApiResponse(data = MemoCommentPageDto(listOf(commentDto("comment-31", 31)), null), error = null),
        )

        val comments = MemoInteractionsRepository(api).listComments("memo-1")

        assertEquals(31, comments.size)
        assertEquals("comment-31", comments.last().id)
        verify(api).getMemoComments(eq("memo-1"), eq(null), eq(100))
        verify(api).getMemoComments(eq("memo-1"), eq("older"), eq(100))
    }

    private fun commentDto(id: String, minute: Int) = MemoCommentDto(
        id = id,
        memo_id = "memo-1",
        author_id = "user-1",
        author_name = "User",
        body = "Comment $minute",
        created_at = "2026-05-01T10:${minute.toString().padStart(2, '0')}:00Z",
        updated_at = "2026-05-01T10:${minute.toString().padStart(2, '0')}:00Z",
        deleted_at = null,
    )
}
