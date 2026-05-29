package com.timeleaf.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class BiometricLockControllerTest {

    /**
     * Convenience: create a controller bound to a single mutable clock and
     * return both so each test can drive time forward.
     */
    private class Fixture(val timeoutMs: Long = 60_000L) {
        var now: Long = 0L
        val controller: BiometricLockController = object : BiometricLockController() {
            override val backgroundTimeoutMs: Long = this@Fixture.timeoutMs
        }.also { it.nowMs = { now } }
    }

    @Test
    fun `starts disabled`() {
        val f = Fixture()
        assertEquals(LockState.DISABLED, f.controller.state.value)
    }

    @Test
    fun `enable transitions to LOCKED`() {
        val f = Fixture()
        f.controller.enable()
        assertEquals(LockState.LOCKED, f.controller.state.value)
    }

    @Test
    fun `enable is idempotent and never re-locks an unlocked session`() {
        val f = Fixture()
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.onUnlockSucceeded()
        assertEquals(LockState.UNLOCKED, f.controller.state.value)
        f.controller.enable() // toggling the setting on while already unlocked
        assertEquals(LockState.UNLOCKED, f.controller.state.value)
    }

    @Test
    fun `disable resets to DISABLED from any state`() {
        val f = Fixture()
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.disable()
        assertEquals(LockState.DISABLED, f.controller.state.value)
    }

    @Test
    fun `unlock flow LOCKED to UNLOCKING to UNLOCKED`() {
        val f = Fixture()
        f.controller.enable()
        f.controller.onUnlockStarted()
        assertEquals(LockState.UNLOCKING, f.controller.state.value)
        f.controller.onUnlockSucceeded()
        assertEquals(LockState.UNLOCKED, f.controller.state.value)
    }

    @Test
    fun `unlock failure returns to LOCKED`() {
        val f = Fixture()
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.onUnlockFailed()
        assertEquals(LockState.LOCKED, f.controller.state.value)
    }

    @Test
    fun `background under threshold does NOT re-lock`() {
        val f = Fixture(timeoutMs = 60_000L)
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.onUnlockSucceeded()

        f.now = 1_000L
        f.controller.onAppBackgrounded()
        f.now = 30_000L // 29 s later
        f.controller.onAppForegrounded()

        assertEquals(LockState.UNLOCKED, f.controller.state.value)
    }

    @Test
    fun `background past threshold re-locks`() {
        val f = Fixture(timeoutMs = 60_000L)
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.onUnlockSucceeded()

        f.now = 1_000L
        f.controller.onAppBackgrounded()
        f.now = 70_000L // 69 s later — over the 60 s threshold
        f.controller.onAppForegrounded()

        assertEquals(LockState.LOCKED, f.controller.state.value)
    }

    @Test
    fun `background timer is irrelevant when DISABLED`() {
        val f = Fixture()
        // No enable() call → controller stays DISABLED.
        f.controller.onAppBackgrounded()
        f.now = 999_999L
        f.controller.onAppForegrounded()
        assertEquals(LockState.DISABLED, f.controller.state.value)
    }

    @Test
    fun `foreground without prior background is a no-op`() {
        val f = Fixture()
        f.controller.enable()
        f.controller.onUnlockStarted()
        f.controller.onUnlockSucceeded()
        f.controller.onAppForegrounded() // never went to background
        assertEquals(LockState.UNLOCKED, f.controller.state.value)
    }
}
