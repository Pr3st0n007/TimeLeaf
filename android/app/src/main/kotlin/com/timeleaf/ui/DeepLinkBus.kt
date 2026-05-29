package com.timeleaf.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-process bus used to forward deep-link requests from `MainActivity`
 * (reminder notification tap) to UI consumers (calendar / editor).
 *
 * Implemented as a singleton object so receivers, the activity and
 * Compose screens can publish/subscribe without having to thread a Hilt
 * dependency through every navigation graph. The bus replays the most
 * recent value so a late subscriber (calendar screen mounted after the
 * activity intent fires) still sees the pending request.
 */
object DeepLinkBus {
    private val _openEventRequests = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)

    /** Stream of event ids that should be opened in the editor. */
    val openEventRequests: SharedFlow<String> = _openEventRequests.asSharedFlow()

    /** Publishes a request to open the given event id. Safe to call from any thread. */
    fun requestOpenEvent(eventId: String) {
        _openEventRequests.tryEmit(eventId)
    }
}
