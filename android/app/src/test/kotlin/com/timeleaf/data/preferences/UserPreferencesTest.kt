package com.timeleaf.data.preferences

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.SessionStoreTestRule
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class UserPreferencesTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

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
            reopened.applyFromServer("iso", "h24", 0, "/api/v1/users/u1/avatar?v=test", "server|u1", "Alex", emptySet(), true)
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
            repository.setPublicHolidayPreferences(emptySet(), true)
            assertEquals(emptySet<String>(), repository.prefsFlow.first().germanStates)
            assertEquals(true, repository.prefsFlow.first().publicHolidaysEnabled)

            repository.setPublicHolidayPreferences(setOf("BE"), false)
            val reopened = UserPreferencesRepository(context).prefsFlow.first()
            assertEquals(setOf("BE"), reopened.germanStates)
            assertEquals(false, reopened.publicHolidaysEnabled)

            repository.setPublicHolidayPreferences(emptySet(), true)
            val reset = repository.prefsFlow.first()
            assertEquals(emptySet<String>(), reset.germanStates)
            assertEquals(true, reset.publicHolidaysEnabled)
        } finally {
            repository.setPublicHolidayPreferences(emptySet(), true)
        }
    }

    @Test
    fun `holiday profile sync keeps existing local multi-state migration once`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val accountA = "https://one.example|user-a"
        val accountB = "https://two.example|user-b"
        val accountC = "https://three.example|user-c"
        GermanPublicHolidayPreferences.clearAll(context)
        try {
            GermanPublicHolidayPreferences.syncProfile(context, setOf("BE"), true, accountA)
            assertEquals(
                setOf("BE"),
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).selectedStates,
            )

            GermanPublicHolidayPreferences.setCalendarStates(context, emptySet(), accountA)
            GermanPublicHolidayPreferences.syncProfile(context, setOf("BY"), false, accountA)
            assertEquals(
                setOf("BY"),
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).selectedStates,
            )
            assertEquals(
                false,
                GermanPublicHolidayPreferences.accountPreferences(context, accountA).profileEnabled,
            )

            // Legacy local multi-state survives one-time migration when the server still mirrors one state.
            GermanPublicHolidayPreferences.setCalendarStates(context, setOf("BE", "BY"), accountB)
            GermanPublicHolidayPreferences.syncProfile(context, setOf("BE"), true, accountB)
            assertEquals(setOf("BE", "BY"), GermanPublicHolidayPreferences.accountPreferences(context, accountB).selectedStates)
            GermanPublicHolidayPreferences.syncProfile(context, setOf("BY"), true, accountB)
            assertEquals(setOf("BY"), GermanPublicHolidayPreferences.accountPreferences(context, accountB).selectedStates)

            GermanPublicHolidayPreferences.setCalendarStates(context, emptySet(), accountC)
            GermanPublicHolidayPreferences.syncProfile(context, setOf("BE"), true, accountC)
            assertEquals(emptySet<String>(), GermanPublicHolidayPreferences.accountPreferences(context, accountC).selectedStates)
        } finally {
            GermanPublicHolidayPreferences.clearAll(context)
        }
    }
}
