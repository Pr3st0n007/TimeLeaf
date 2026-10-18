package com.timeleaf.ui.widgets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests for the month-widget selected-day race condition: a newer selection must never
 * be overwritten by a stale one. These exercise the persistence invariants that the fix relies on
 * (atomic synchronous write, read-after-write consistency, and a strictly increasing version used
 * for last-write-wins gating in the refresh pipeline).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class MonthWidgetPrefsSelectionTest {

    private val widgetId = 42
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MonthWidgetPrefs.clear(context, widgetId)
    }

    @Test
    fun `setSelection is immediately readable (read-after-write consistency)`() {
        val day = 20_000L
        MonthWidgetPrefs.setSelection(context, widgetId, monthOffset = 3, selectedEpochDay = day)

        assertEquals(day, MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertEquals(3, MonthWidgetPrefs.getMonthOffset(context, widgetId))
    }

    @Test
    fun `setSelection increments the version monotonically`() {
        val v1 = MonthWidgetPrefs.setSelection(context, widgetId, 0, 19_000L)
        val v2 = MonthWidgetPrefs.setSelection(context, widgetId, 0, 19_001L)
        val v3 = MonthWidgetPrefs.setSelection(context, widgetId, 0, 19_002L)

        assertTrue(v2 > v1)
        assertTrue(v3 > v2)
        assertEquals(v3, MonthWidgetPrefs.getSelectionVersion(context, widgetId))
    }

    @Test
    fun `rapid selections settle on the last value (last-tap-wins)`() {
        var lastVersion = 0L
        var lastDay = 0L
        repeat(10) { i ->
            lastDay = 19_000L + i
            lastVersion = MonthWidgetPrefs.setSelection(context, widgetId, 0, lastDay)
        }

        assertEquals(lastDay, MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertEquals(lastVersion, MonthWidgetPrefs.getSelectionVersion(context, widgetId))
    }

    @Test
    fun `a refresh captured before a newer selection detects the stale version`() {
        // Simulate a refresh (e.g. background sync) that snapshots the version, then a user tap
        // that bumps the selection. The gate condition in refreshSingle/updateWidget is
        // "persisted version != capturedVersion" -> skip the stale render.
        MonthWidgetPrefs.setSelection(context, widgetId, 0, 19_000L)
        val capturedVersion = MonthWidgetPrefs.getSelectionVersion(context, widgetId)

        // User taps a new day after the refresh captured its version.
        MonthWidgetPrefs.setSelection(context, widgetId, 1, 19_100L)

        val currentVersion = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        assertNotEquals(
            "stale refresh must be detectable via version mismatch",
            capturedVersion,
            currentVersion,
        )
        assertEquals(19_100L, MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
    }

    @Test
    fun `people selection is isolated per widget and invalidates stale data`() {
        MonthWidgetPrefs.setCache(context, widgetId, 0, "old data")
        val previousVersion = MonthWidgetPrefs.getSelectionVersion(context, widgetId)

        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"))

        assertEquals(setOf("self", "child"), MonthWidgetPrefs.getPeople(context, widgetId))
        assertEquals(null, MonthWidgetPrefs.getPeople(context, widgetId + 1))
        assertEquals(null, MonthWidgetPrefs.getCachePayload(context, widgetId))
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) > previousVersion)
        MonthWidgetPrefs.clear(context, widgetId)
        assertEquals(null, MonthWidgetPrefs.getPeople(context, widgetId))
    }

    @Test
    fun `clear resets selection and version`() {
        MonthWidgetPrefs.setSelection(context, widgetId, 5, 19_500L)
        MonthWidgetPrefs.clear(context, widgetId)

        assertEquals(null, MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertEquals(0, MonthWidgetPrefs.getMonthOffset(context, widgetId))
        assertEquals(0L, MonthWidgetPrefs.getSelectionVersion(context, widgetId))
    }

    @Test
    fun `content defaults to events and is persisted independently per widget`() {
        MonthWidgetPrefs.clear(context, widgetId + 1)
        assertEquals(MonthWidgetContent.EVENTS, MonthWidgetPrefs.getContent(context, widgetId))
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"), setOf("family"), MonthWidgetContent.TASKS)
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        assertEquals(MonthWidgetContent.TASKS, MonthWidgetPrefs.getContent(context, widgetId))
        assertEquals(MonthWidgetContent.EVENTS, MonthWidgetPrefs.getContent(context, widgetId + 1))
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"))
        assertEquals(MonthWidgetContent.TASKS, MonthWidgetPrefs.getContent(context, widgetId))
        assertEquals(setOf("family"), MonthWidgetPrefs.getCalendars(context, widgetId))
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"), content = MonthWidgetContent.BOTH)
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) > version)
        assertEquals(MonthWidgetContent.BOTH, MonthWidgetPrefs.getContent(context, widgetId))
        MonthWidgetPrefs.clear(context, widgetId)
        assertEquals(MonthWidgetContent.EVENTS, MonthWidgetPrefs.getContent(context, widgetId))
    }
}
