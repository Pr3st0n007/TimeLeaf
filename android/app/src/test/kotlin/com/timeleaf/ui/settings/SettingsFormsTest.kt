package com.timeleaf.ui.settings

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsFormsTest {

    private fun TestScope.runner() = OperationRunner(
        scope = this,
        describe = { failure -> if (failure is StagedSaveFailure) "partial:${failure.outcome.applied}/${failure.outcome.total}:${failure.outcome.failedLabel}" else "failed:${failure.message}" },
        refreshFailedMessage = "Refresh failed.",
    )

    @Test
    fun successReportsMessageAndClearsBusy() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        runner.run("Invitation sent", tag = "invite") { }
        assertTrue(runner.busy)
        assertEquals("invite", runner.busyTag)
        advanceUntilIdle()
        assertFalse(runner.busy)
        assertNull(runner.busyTag)
        assertFalse(runner.lastFailed)
        assertEquals(FormStatus.Success("Invitation sent"), runner.status)
    }

    @Test
    fun failureBeforeCompletionIsAnErrorWithRetry() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        var retried = 0
        runner.run("Invitation sent", retry = { retried++ }) { throw IOException("offline") }
        advanceUntilIdle()
        assertTrue(runner.lastFailed)
        val status = runner.status as FormStatus.Error
        assertEquals("failed:offline", status.message)
        status.retry!!.invoke()
        assertEquals(1, retried)
    }

    @Test
    fun refreshFailureAfterCompletedActionIsPartialNotFailure() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        runner.run("Invitation sent.", refresh = { throw IOException("offline") }) { }
        advanceUntilIdle()
        assertFalse("the action itself succeeded", runner.lastFailed)
        assertEquals(FormStatus.Partial("Invitation sent. Refresh failed."), runner.status)
    }

    @Test
    fun partialStagedSaveIsReportedAsPartialAndFailed() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        runner.run("Saved") {
            val outcome = applyStagedChanges(listOf(
                StagedChange("Name") { },
                StagedChange("Role for Max") { throw IOException("offline") },
                StagedChange("Role for Mia") { error("must not run") },
            ))
            if (!outcome.complete) throw StagedSaveFailure(outcome)
        }
        advanceUntilIdle()
        assertTrue(runner.lastFailed)
        assertEquals(FormStatus.Partial("partial:1/3:Role for Max"), runner.status)
    }

    @Test
    fun stagedSaveWithNothingAppliedIsAnError() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        runner.run("Saved") {
            val outcome = applyStagedChanges(listOf(StagedChange("Name") { throw IOException("offline") }))
            if (!outcome.complete) throw StagedSaveFailure(outcome)
        }
        advanceUntilIdle()
        assertTrue(runner.status is FormStatus.Error)
    }

    @Test
    fun staleResultsOfSupersededRunsAreIgnored() = runTest(StandardTestDispatcher()) {
        val runner = runner()
        runner.run("first") { throw IOException("late failure") }
        runner.run("second") { }
        advanceUntilIdle()
        assertEquals(FormStatus.Success("second"), runner.status)
        assertFalse(runner.lastFailed)
    }

    @Test
    fun applyStagedChangesStopsAtFirstFailure() = runTest {
        var applied = 0
        val outcome = applyStagedChanges(listOf(
            StagedChange("a") { applied++ },
            StagedChange("b") { applied++ },
            StagedChange("c") { throw IllegalStateException("boom") },
            StagedChange("d") { applied++ },
        ))
        assertEquals(2, applied)
        assertEquals(2, outcome.applied)
        assertEquals(4, outcome.total)
        assertEquals("c", outcome.failedLabel)
        assertFalse(outcome.complete)
    }
}
