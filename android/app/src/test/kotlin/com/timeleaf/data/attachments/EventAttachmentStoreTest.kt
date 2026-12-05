package com.timeleaf.data.attachments

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.network.EventAttachmentDto
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class EventAttachmentStoreTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val identity = EventAttachmentIdentity("https://calendar.example/", "user-1")

    @Test
    fun `explicit save persists metadata and file across store instances`() = runBlocking {
        val bytes = "private attachment".toByteArray()
        val store = EventAttachmentStore(context)
        store.save(identity, attachment().copy(sizeBytes = bytes.size.toLong()), "application/pdf", bytes.size.toLong(), { true }) {
            it.writeBytes(bytes)
        }

        val reopened = EventAttachmentStore(context).find(identity, "event-1", "file-1")

        assertNotNull(reopened)
        assertEquals(bytes.toList(), reopened!!.file.readBytes().toList())
        assertEquals("agenda.pdf", reopened.attachment.originalName)
        assertEquals("application/pdf", reopened.attachment.mimeType)
    }

    @Test
    fun `partial cancelled and invalid saves are not discoverable`() = runBlocking {
        val store = EventAttachmentStore(context)
        val item = attachment()

        assertIOException {
            store.save(identity, item, "application/pdf", item.sizeBytes, { true }) {
                it.writeBytes(byteArrayOf(1, 2))
            }
        }
        assertCancellation {
            store.save(identity, item, "application/pdf", item.sizeBytes, { true }) {
                it.writeBytes(byteArrayOf(1))
                throw CancellationException()
            }
        }
        assertIOException {
            store.save(identity, item.copy(checksumSha256 = "wrong"), "application/pdf", item.sizeBytes, { true }) {
                it.writeBytes(byteArrayOf(1, 2, 3))
            }
        }

        assertNull(store.find(identity, item.eventId, item.id))
    }

    @Test
    fun `storage failure preserves other saved copies`() = runBlocking {
        val store = EventAttachmentStore(context)
        val other = attachment(id = "file-2")
        store.save(identity, other, "application/pdf", other.sizeBytes, { true }) {
            it.writeBytes(byteArrayOf(1, 2, 3))
        }

        assertIOException {
            store.save(identity, attachment(), "application/pdf", 3, { true }) {
                it.writeBytes(byteArrayOf(1))
                throw IOException("disk full")
            }
        }

        assertNotNull(store.find(identity, "event-1", "file-2"))
        assertNull(store.find(identity, "event-1", "file-1"))
    }

    @Test
    fun `authoritative reconciliation removes inaccessible copies only for that event`() = runBlocking {
        val store = EventAttachmentStore(context)
        val keptEvent = attachment(id = "file-2", eventId = "event-2")
        store.save(identity, attachment(), "application/pdf", 3, { true }) { it.writeBytes(byteArrayOf(1, 2, 3)) }
        store.save(identity, keptEvent, "application/pdf", 3, { true }) { it.writeBytes(byteArrayOf(1, 2, 3)) }

        store.reconcile(identity, "event-1", emptyList())

        assertNull(store.find(identity, "event-1", "file-1"))
        assertNotNull(store.find(identity, "event-2", "file-2"))
    }

    @Test
    fun `logout account changes and server changes clear saved copies`() = runBlocking {
        val previousServer = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
        val store = EventAttachmentStore(context)
        try {
            SessionStore.clear(context)
            SessionStore.saveSession(context, "token-1", "User", "user@example.test", "user-1")
            store.save(identity, attachment(), "application/pdf", 3, { true }) {
                it.writeBytes(byteArrayOf(1, 2, 3))
            }

            SessionStore.saveSession(context, "token-2", "User 2", "user2@example.test", "user-2")
            assertNull(store.find(identity, "event-1", "file-1"))

            val secondIdentity = EventAttachmentIdentity(identity.serverBaseUrl, "user-2")
            store.save(secondIdentity, attachment(), "application/pdf", 3, { true }) {
                it.writeBytes(byteArrayOf(1, 2, 3))
            }
            SessionStore.setServerBaseUrl(context, "https://other.example/")
            assertFalse(store.list(secondIdentity, "event-1").isNotEmpty())

            SessionStore.setServerBaseUrl(context, previousServer)
            store.save(secondIdentity, attachment(), "application/pdf", 3, { true }) {
                it.writeBytes(byteArrayOf(1, 2, 3))
            }
            SessionStore.clear(context)
            assertTrue(store.list(secondIdentity, "event-1").isEmpty())
        } finally {
            SessionStore.clear(context)
            SessionStore.setServerBaseUrl(context, previousServer)
        }
    }

    private fun attachment(
        id: String = "file-1",
        eventId: String = "event-1",
    ) = EventAttachmentDto(
        id = id,
        eventId = eventId,
        uploadedBy = "user-1",
        originalName = "agenda.pdf",
        mimeType = "application/pdf",
        sizeBytes = 3,
        checksumSha256 = null,
        createdAt = "2026-11-16T00:00:00Z",
    )

    private suspend fun assertIOException(block: suspend () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IOException")
        } catch (_: IOException) {
        }
    }

    private suspend fun assertCancellation(block: suspend () -> Unit) {
        try {
            block()
            throw AssertionError("Expected cancellation")
        } catch (_: CancellationException) {
        }
    }
}
