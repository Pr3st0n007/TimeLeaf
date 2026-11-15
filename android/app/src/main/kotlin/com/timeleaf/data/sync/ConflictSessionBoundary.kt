package com.timeleaf.data.sync

import java.lang.ref.WeakReference

/**
 * Synchronous process-local fence for retained conflict data. Token rotation is
 * not a new session; logout, environment changes and new logins are.
 */
object ConflictSessionBoundary {
    private val lock = Any()
    private var generation = 0L
    private var active = true
    private val buses = mutableListOf<WeakReference<ConflictEventBus>>()

    internal fun register(bus: ConflictEventBus) {
        synchronized(lock) {
            buses.removeAll { it.get() == null }
            buses.add(WeakReference(bus))
        }
    }

    fun capture(): Long = synchronized(lock) { generation }

    fun isCurrent(token: Long): Boolean = synchronized(lock) {
        active && token == generation
    }

    internal fun ifCurrent(token: Long, action: () -> Unit) = synchronized(lock) {
        if (active && token == generation) action()
    }

    /** Prevent old and newly-started work from publishing until a login succeeds. */
    fun invalidate() { transition(active = false) }

    /** Start a new authenticated session, even when logging in as the same user. */
    fun activate() { transition(active = true) }

    private fun transition(active: Boolean) = synchronized(lock) {
        generation++
        this.active = active
        buses.removeAll { ref ->
            val bus = ref.get()
            if (bus == null) true else {
                bus.clearForSessionBoundary()
                false
            }
        }
    }
}
