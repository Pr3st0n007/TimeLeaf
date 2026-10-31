package com.timeleaf.ui.shared

import com.timeleaf.data.network.PersonDto

fun defaultCalendarParticipantIds(
    mode: String?,
    isGroupCalendar: Boolean,
    creatorId: String?,
    people: List<PersonDto>,
): List<String> = when (mode ?: if (isGroupCalendar) "all" else "creator") {
    "all" -> people.map { it.id }.distinct()
    "creator" -> if (creatorId == null) emptyList() else listOfNotNull(people.firstOrNull { it.user_id == creatorId }?.id)
    else -> emptyList()
}