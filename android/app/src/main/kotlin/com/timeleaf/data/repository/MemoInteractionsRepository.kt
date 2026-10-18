package com.timeleaf.data.repository

import com.timeleaf.data.network.AddReactionRequest
import com.timeleaf.data.network.CreateEventCommentRequest
import com.timeleaf.data.network.MemoCommentDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateEventCommentRequest
import com.timeleaf.domain.model.MemoComment
import com.timeleaf.domain.model.MemoReaction
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoInteractionsRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    suspend fun listComments(memoId: String): List<MemoComment> {
        val comments = mutableListOf<MemoCommentDto>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val response = api.getMemoComments(memoId, cursor, COMMENT_PAGE_SIZE)
            val page = response.data
                ?: throw IllegalStateException(response.error?.message ?: "Failed to load comments")
            comments += page.items
            cursor = page.next_cursor
            if (cursor != null && !cursors.add(cursor)) {
                throw IllegalStateException("Memo comment pagination did not advance")
            }
        } while (cursor != null)
        return comments.map { it.toDomain() }
    }

    suspend fun listReactions(memoId: String): List<MemoReaction> {
        val response = api.getMemoReactions(memoId)
        val aggregates = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to load reactions")
        return aggregates.map { MemoReaction(it.emoji, it.count, it.reactedByMe) }
    }

    suspend fun createComment(memoId: String, body: String): MemoComment {
        val response = api.createMemoComment(memoId, CreateEventCommentRequest(body))
        val comment = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to add comment")
        return comment.toDomain()
    }

    suspend fun updateComment(memoId: String, commentId: String, body: String): MemoComment {
        val response = api.updateMemoComment(memoId, commentId, UpdateEventCommentRequest(body))
        val comment = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to update comment")
        return comment.toDomain()
    }

    suspend fun deleteComment(memoId: String, commentId: String) {
        val response = api.deleteMemoComment(memoId, commentId)
        if (!response.isSuccessful) {
            throw IllegalStateException("Failed to delete comment (HTTP ${response.code()})")
        }
    }

    suspend fun toggleReaction(memoId: String, emoji: String, reactedByMe: Boolean): List<MemoReaction> {
        val response = if (reactedByMe) {
            api.removeMemoReaction(memoId, emoji)
        } else {
            api.addMemoReaction(memoId, AddReactionRequest(emoji))
        }
        val aggregates = response.data
            ?: throw IllegalStateException(response.error?.message ?: "Failed to update reaction")
        return aggregates.map { MemoReaction(it.emoji, it.count, it.reactedByMe) }
    }

    private fun MemoCommentDto.toDomain() = MemoComment(
        id = id,
        memoId = memo_id,
        authorId = author_id,
        authorName = author_name,
        body = body,
        createdAt = created_at.toInstant(),
        updatedAt = updated_at.toInstant(),
    )

    private fun String.toInstant(): Instant =
        runCatching { Instant.parse(this) }.getOrDefault(Instant.now())

    private companion object {
        const val COMMENT_PAGE_SIZE = 100
    }
}
