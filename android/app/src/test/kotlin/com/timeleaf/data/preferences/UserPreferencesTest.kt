package com.timeleaf.data.preferences

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class UserPreferencesTest {
    @Test
    fun `month density defaults to standard persists and emits without changing server formats`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = UserPreferencesRepository(context)
        assertEquals(MonthDensity.STANDARD, repository.prefsFlow.first().monthDensity)
        try {
            val updated = async {
                withTimeout(5.seconds) { repository.prefsFlow.first { it.monthDensity == MonthDensity.COMPACT } }
            }
            repository.setMonthDensity(MonthDensity.COMPACT)
            assertEquals(MonthDensity.COMPACT, updated.await().monthDensity)
            val reopened = UserPreferencesRepository(context)
            assertEquals(MonthDensity.COMPACT, reopened.prefsFlow.first().monthDensity)
            reopened.applyFromServer("iso", "h24", 0, "/api/v1/users/u1/avatar?v=test", "server|u1", "Alex", null, true)
            val preferences = reopened.prefsFlow.first()
            assertEquals(MonthDensity.COMPACT, preferences.monthDensity)
            assertEquals("iso", preferences.dateFormat)
            assertEquals("h24", preferences.timeFormat)
            assertEquals(0, preferences.weekStart)
            assertEquals("/api/v1/users/u1/avatar?v=test", preferences.avatarUrl)
            assertEquals("server|u1", preferences.avatarScope)
            reopened.setMonthDensity(MonthDensity.STANDARD)
            assertEquals(MonthDensity.STANDARD, repository.prefsFlow.first().monthDensity)
        } finally {
            repository.setMonthDensity(MonthDensity.STANDARD)
        }
    }

    @Test
    fun `public holiday preferences default enabled and persist account state`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = UserPreferencesRepository(context)
        try {
            repository.setPublicHolidayPreferences(null, true)
            assertEquals(null, repository.prefsFlow.first().germanState)
            assertEquals(true, repository.prefsFlow.first().publicHolidaysEnabled)

            repository.setPublicHolidayPreferences("BE", false)
            val reopened = UserPreferencesRepository(context).prefsFlow.first()
            assertEquals("BE", reopened.germanState)
            assertEquals(false, reopened.publicHolidaysEnabled)

            repository.setPublicHolidayPreferences(null, true)
            val reset = repository.prefsFlow.first()
            assertEquals(null, reset.germanState)
            assertEquals(true, reset.publicHolidaysEnabled)
        } finally {
            repository.setPublicHolidayPreferences(null, true)
        }
    }

    @Test
    fun `holiday selections migrate once and widget preferences are isolated by account and instance`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val accountA = "https://one.example|user-a"
        val accountB = "https://two.example|user-b"
        GermanPublicHolidayPreferences.clearAll(context)
        try {
            GermanPublicHolidayPreferences.syncProfile(context, "BE", true, accountA)
            assertEquals(
                setOf("BE"),
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).selectedStates,
            )

            GermanPublicHolidayPreferences.setCalendarStates(context, emptySet(), accountA)
            GermanPublicHolidayPreferences.syncProfile(context, "BY", false, accountA)
            assertEquals(
                emptySet<String>(),
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).selectedStates,
            )
            assertEquals(
                false,
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).profileEnabled,
            )
            assertEquals(
                emptySet<String>(),
                GermanPublicHolidayPreferences.accountPreferences(context, accountB).selectedStates,
            )

            GermanPublicHolidayPreferences.setWidgetPreferences(
                context, 17, setOf("SN"), false, accountA,
            )
            assertEquals(
                GermanPublicHolidayWidgetPreferences(setOf("SN"), false),
                GermanPublicHolidayPreferences.widgetPreferences(context, 17, accountA, emptySet()),
            )
            assertEquals(
                GermanPublicHolidayWidgetPreferences(emptySet(), true),
                GermanPublicHolidayPreferences.widgetPreferences(context, 17, accountB, emptySet()),
            )
            assertEquals(
                GermanPublicHolidayWidgetPreferences(setOf("BY"), true),
                GermanPublicHolidayPreferences.widgetPreferences(context, 18, accountA, setOf("BY")),
            )
        } finally {
            GermanPublicHolidayPreferences.clearAll(context)
        }
    }
}
