package com.timeleaf.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConflictEventBusTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun signIn(userId: String) = SessionStore.saveSession(
        context = context,
        accessToken = "token",
        displayName = "Test",
        email = "test@example.invalid",
        userId = userId,
    )

    @Test
    fun `discarded edit notice survives a restart until it was shown`() {
        signIn("user-1")
        ConflictEventBus(context).reportEventTargetDeleted("event-1", "Dentist", ConflictSessionBoundary.capture())

        val restarted = ConflictEventBus(context)
        assertEquals(
            mapOf("event-1" to EventTargetDeletedNotice("event-1", "Dentist")),
            restarted.eventTargetDeletedNotices.value,
        )

        restarted.clearEventTargetDeletedNotice("event-1")
        assertTrue(ConflictEventBus(context).eventTargetDeletedNotices.value.isEmpty())
    }

    @Test
    fun `discarded edit notice is not shown to another account`() {
        signIn("user-1")
        ConflictEventBus(context).reportEventTargetDeleted("event-1", "Dentist", ConflictSessionBoundary.capture())

        signIn("user-2")

        assertTrue(ConflictEventBus(context).eventTargetDeletedNotices.value.isEmpty())
    }
}
