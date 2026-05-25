package com.timeleaf.domain.model

import java.time.Instant

data class Event(
    val id: String,
    val calendarId: String,
    val createdBy: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean,
    val location: String?,
    val recurrenceRule: String?,
    val status: EventStatus,
    val version: Int,
    val syncedAt: Instant?,
    val isDirty: Boolean,
)

enum class EventStatus { CONFIRMED, TENTATIVE, CANCELLED }
