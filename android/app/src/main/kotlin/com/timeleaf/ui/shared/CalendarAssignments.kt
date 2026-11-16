package com.timeleaf.ui.shared

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.PersonDto
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DefaultCalendarIds(val eventCalendarId: String?, val taskCalendarId: String?)

/** The user's default calendars; offline this returns the values last seen online. */
suspend fun loadDefaultCalendarIds(context: Context): DefaultCalendarIds {
    try {
        val user = withContext(Dispatchers.IO) { context.uiDeps().api().getMe().data }
        if (user != null) {
            SessionStore.setDefaultCalendarIds(context, user.defaultEventCalendarId, user.defaultTaskCalendarId)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Offline or failed: keep the cached defaults.
    }
    return DefaultCalendarIds(
        SessionStore.defaultEventCalendarId(context),
        SessionStore.defaultTaskCalendarId(context),
    )
}

fun defaultCalendarParticipantIds(
    mode: String?,
    isGroupCalendar: Boolean,
    creatorId: String?,
    people: List<PersonDto>,
): List<String> = when (mode ?: if (isGroupCalendar) "all" else "creator") {
    "all" -> people.map { it.id }.distinct()
    "creator" -> if (creatorId == null) emptyList() else listOfNotNull(people.firstOrNull { it.userId == creatorId }?.id)
    else -> emptyList()
}