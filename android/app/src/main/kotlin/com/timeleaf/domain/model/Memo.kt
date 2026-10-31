package com.timeleaf.domain.model

import java.time.Instant

/** A shared calendar note ("Keep" feature, T-E2). */
data class Memo(
    val id: String,
    val calendarId: String,
    val authorId: String,
    val authorName: String,
    val body: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val commentsCount: Int = 0,
)
