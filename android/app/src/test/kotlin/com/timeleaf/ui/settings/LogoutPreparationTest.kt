package com.timeleaf.ui.settings

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LogoutPreparationTest {
    @Test
    fun `sync failure with pending changes requires explicit discard choice`() = runTest {
        val result = prepareLogout(
            syncPendingChanges = { throw IllegalStateException("offline") },
            hasPendingChanges = { true },
        )

        assertThat(result).isEqualTo(LogoutPreparation.CONFIRM_DISCARD)
    }

    @Test
    fun `successful sync with no pending changes can sign out`() = runTest {
        val result = prepareLogout(
            syncPendingChanges = {},
            hasPendingChanges = { false },
        )

        assertThat(result).isEqualTo(LogoutPreparation.READY)
    }

    @Test
    fun `pending state lookup failure also requires explicit discard choice`() = runTest {
        val result = prepareLogout(
            syncPendingChanges = {},
            hasPendingChanges = { throw IllegalStateException("database unavailable") },
        )

        assertThat(result).isEqualTo(LogoutPreparation.CONFIRM_DISCARD)
    }
}
