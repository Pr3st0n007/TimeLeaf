package com.timeleaf.ui.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnsavedChangesGuardTest {

    private class Screen(val guard: UnsavedChangesGuard) {
        var dirty = false
        var saving = false
        var failed = false
        var saveStarted = 0
        var discarded = 0
        var saveReturns = true

        fun compose(leaveWhenDone: Boolean = true) = guard.register(
            isDirty = dirty,
            saving = saving,
            discard = { discarded++; dirty = false },
            save = { saveStarted++; if (saveReturns) { saving = true; failed = false }; saveReturns },
            failed = failed,
            leaveWhenDone = leaveWhenDone,
        )
    }

    @Test
    fun leaveWithoutChangesNavigatesImmediately() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { compose() }
        var left = 0
        guard.requestLeave { left++ }
        assertEquals(1, left)
        assertFalse(guard.confirmationVisible)
    }

    @Test
    fun saveAndLeaveWaitsForSuccessThenNavigates() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        assertTrue(guard.confirmationVisible)
        assertTrue(guard.canSaveAndLeave)

        guard.saveAndLeave()
        screen.compose()
        assertEquals(1, screen.saveStarted)
        assertTrue(guard.leavePending)
        assertTrue(guard.isSaving)
        assertEquals(0, left)

        screen.saving = false
        screen.dirty = false
        screen.compose()
        assertEquals(1, left)
        assertFalse(guard.leavePending)
    }

    @Test
    fun failedSaveKeepsUserOnScreenWithDraft() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.saveAndLeave()
        screen.compose()

        screen.saving = false
        screen.failed = true
        screen.compose()
        assertEquals(0, left)
        assertFalse(guard.leavePending)
        assertTrue(guard.hasUnsavedChanges)
        assertEquals(0, screen.discarded)
    }

    @Test
    fun saveFinishingBeforeNextCompositionStillLeaves() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.saveAndLeave()
        // The save completed synchronously: the screen never composes with saving = true.
        screen.saving = false
        screen.dirty = false
        screen.compose()
        assertEquals(1, left)
        assertFalse(guard.leavePending)
    }

    @Test
    fun saveThatDoesNotStartDoesNotQueueLeave() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; saveReturns = false; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.saveAndLeave()
        screen.compose()
        assertFalse(guard.leavePending)
        assertFalse(guard.confirmationVisible)
        assertEquals(0, left)
    }

    @Test
    fun discardAndLeaveRestoresBaselineAndNavigates() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.discardAndLeave()
        assertEquals(1, screen.discarded)
        assertEquals(1, left)
        assertFalse(guard.hasUnsavedChanges)
    }

    @Test
    fun continueEditingKeepsEverything() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.continueEditing()
        assertEquals(0, left)
        assertEquals(0, screen.discarded)
        assertFalse(guard.confirmationVisible)
        assertTrue(guard.hasUnsavedChanges)
    }

    @Test
    fun leaveDuringActionIsHonoredAfterSuccess() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { saving = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        assertFalse("no blocking dialog while an action runs", guard.confirmationVisible)
        assertTrue(guard.leavePending)

        screen.saving = false
        screen.compose()
        assertEquals(1, left)
    }

    @Test
    fun leaveDuringActionStaysAfterFailure() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { saving = true; compose() }
        var left = 0
        guard.requestLeave { left++ }

        screen.saving = false
        screen.failed = true
        screen.compose()
        assertEquals(0, left)
        assertFalse(guard.leavePending)
    }

    @Test
    fun leaveDuringActionAsksWhenDraftRemains() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { saving = true; dirty = true; compose() }
        var left = 0
        guard.requestLeave { left++ }

        screen.saving = false
        screen.compose()
        assertEquals(0, left)
        assertTrue("remaining edits need an explicit decision", guard.confirmationVisible)
        guard.discardAndLeave()
        assertEquals(1, left)
    }

    @Test
    fun pendingLeaveCanBeCancelled() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { saving = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.cancelPendingLeave()
        screen.saving = false
        screen.compose()
        assertEquals(0, left)
    }

    @Test
    fun legacyCallersKeepBlockingDialogWhileSaving() {
        val guard = UnsavedChangesGuard()
        guard.register(isDirty = true, saving = true, discard = {})
        var left = 0
        guard.requestLeave { left++ }
        assertTrue(guard.confirmationVisible)
        assertFalse(guard.canSaveAndLeave)
        assertFalse(guard.leavePending)
        guard.continueEditing()
        assertEquals(0, left)
    }

    @Test
    fun unregisterDropsQueuedLeave() {
        val guard = UnsavedChangesGuard()
        val screen = Screen(guard).apply { saving = true; compose() }
        var left = 0
        guard.requestLeave { left++ }
        guard.unregister()
        screen.saving = false
        screen.compose()
        assertEquals(0, left)
        assertFalse(guard.leavePending)
    }
}
