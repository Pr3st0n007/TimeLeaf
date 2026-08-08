package com.timeleaf.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-process bus that forwards a "Quick-Add" request originating from the
 * home-screen widget ([com.timeleaf.ui.widgets.QuickAddWidget]) into the
 * calendar UI, which subsequently shows the event editor with pre-filled
 * start/end values.
 *
 * Modelled as a singleton with `replay = 1` so a late subscriber (e.g. the
 * calendar screen that is still composing when the activity intent fires on
 * cold start) still observes the pending request.
 *
 * Each request carries a monotonically incrementing token so consumers can
 * distinguish a fresh trigger from a replay they have already handled.
 */
object QuickAddBus {
    data class Request(val token: Long)

    @Volatile
    private var counter: Long = 0L
    private val _requests = MutableSharedFlow<Request>(replay = 1, extraBufferCapacity = 1)

    /** Stream of quick-add requests. Subscribers should ignore tokens they have already handled. */
    val requests: SharedFlow<Request> = _requests.asSharedFlow()

    /** Publishes a new quick-add request. Safe to call from any thread. */
    fun requestQuickAdd() {
        val token = synchronized(this) { ++counter }
        _requests.tryEmit(Request(token))
    }
}
