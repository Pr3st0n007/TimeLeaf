package com.timeleaf.data.attachments

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.TimeLeafApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class EventAttachmentRepositoryTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val api = mockk<TimeLeafApi>(relaxed = true)
    private val server = "https://attachments.example/"
    private val repository = EventAttachmentRepository(context, api)

    @Before
    fun setUp() {
        SessionStore.clear(context)
        SessionStore.setServerBaseUrl(context, server)
        SessionStore.saveSession(context, "token", "User", "user@example.test", "user-1")
    }

    @After
    fun tearDown() {
        SessionStore.clear(context)
        SessionStore.setServerBaseUrl(context, BuildConfig.API_BASE_URL)
    }

    @Test
    fun `explicit save is discoverable after repository recreation without a new request`() = runBlocking {
        val bytes = byteArrayOf(1, 2, 3)
        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            bytes.toResponseBody("application/pdf".toMediaType()),
        )

        repository.saveOffline(attachment())
        val reopened = EventAttachmentRepository(context, api).savedCopies("event-1")

        assertEquals(listOf("file-1"), reopened.map { it.attachment.id })
        assertNotNull(reopened.single().file)
        assertEquals(bytes.toList(), reopened.single().file.readBytes().toList())
        coVerify(exactly = 1) { api.downloadEventAttachment("event-1", "file-1") }
    }

    @Test
    fun `reading saved status and removing a local copy do not call server delete`() = runBlocking {
        val bytes = byteArrayOf(1, 2, 3)
        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            bytes.toResponseBody("application/pdf".toMediaType()),
        )
        repository.saveOffline(attachment())

        assertNotNull(repository.savedCopy("event-1", "file-1"))
        repository.removeLocalCopy("event-1", "file-1")

        assertNull(repository.savedCopy("event-1", "file-1"))
        coVerify(exactly = 0) { api.deleteEventAttachment(any(), any()) }
        coVerify(exactly = 1) { api.downloadEventAttachment("event-1", "file-1") }
    }

    @Test
    fun `successful validation failure and access loss preserve or remove local data appropriately`() = runBlocking {
        val bytes = byteArrayOf(1, 2, 3)
        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            bytes.toResponseBody("application/pdf".toMediaType()),
        )
        repository.saveOffline(attachment())
        repository.reconcile("event-1", listOf(attachment()))
        assertTrue(repository.savedCopies("event-1").isNotEmpty())

        repository.reconcile("event-1", emptyList())
        assertTrue(repository.savedCopies("event-1").isEmpty())

        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            byteArrayOf(1).toResponseBody("application/pdf".toMediaType()),
        )
        try {
            repository.saveOffline(attachment())
            throw AssertionError("Expected incomplete download failure")
        } catch (_: IOException) {
        }
        assertTrue(repository.savedCopies("event-1").isEmpty())
    }

    private fun attachment() = EventAttachmentDto(
        id = "file-1",
        eventId = "event-1",
        uploadedBy = "user-1",
        originalName = "agenda.pdf",
        mimeType = "application/pdf",
        sizeBytes = 3,
        checksumSha256 = null,
        createdAt = "2026-11-16T00:00:00Z",
    )
}
