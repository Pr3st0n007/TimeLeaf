package com.timeleaf.ui.auth

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SplashScreenStartupTest {
    @Test
    fun `cached calendar opens before session verification completes`() = runTest {
        val verification = CompletableDeferred<String?>()
        var calendarOpened = false
        var sessionExpired = false

        val job = startSessionVerification(
            scope = backgroundScope,
            openCachedSession = { calendarOpened = true },
            verifySession = { verification.await() },
            onSessionExpired = { sessionExpired = true },
        )

        assertThat(calendarOpened).isTrue()
        assertThat(job.isCompleted).isFalse()
        assertThat(sessionExpired).isFalse()

        verification.complete(null)
        advanceUntilIdle()

        assertThat(job.isCompleted).isTrue()
        assertThat(sessionExpired).isFalse()
    }

    @Test
    fun `definitive session expiry is handled after cached calendar opens`() = runTest {
        val order = mutableListOf<String>()

        startSessionVerification(
            scope = backgroundScope,
            openCachedSession = { order += "calendar" },
            verifySession = { "session expired" },
            onSessionExpired = { order += "login" },
        )
        advanceUntilIdle()

        assertThat(order).containsExactly("calendar", "login").inOrder()
    }
}
