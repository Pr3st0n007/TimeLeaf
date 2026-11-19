package com.timeleaf.data.sync

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Singleton
class VisibleCalendarRefreshBus @Inject constructor() {
    private val mutableRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests = mutableRequests.asSharedFlow()

    fun requestRefresh() {
        mutableRequests.tryEmit(Unit)
    }
}
