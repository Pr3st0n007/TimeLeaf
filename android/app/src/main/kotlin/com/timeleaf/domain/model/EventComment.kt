package com.timeleaf.domain.model

import java.time.Instant

/**
 * Domain representation of a chat-style comment attached to an event.
 * Mirrors `EventCommentSchema` in `packages/shared`. The `deletedAt` field
 * is only set for soft-deleted comments that the UI typically hides.
 */
data class EventComment(
    val id: String,
    val eventId: String,
    val authorId: String,
    val body: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
