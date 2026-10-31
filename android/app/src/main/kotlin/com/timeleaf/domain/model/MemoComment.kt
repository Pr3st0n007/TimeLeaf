package com.timeleaf.domain.model

import java.time.Instant

data class MemoComment(
    val id: String,
    val memoId: String,
    val authorId: String,
    val authorName: String,
    val body: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class MemoReaction(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean,
)
