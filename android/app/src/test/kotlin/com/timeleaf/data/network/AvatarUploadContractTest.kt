package com.timeleaf.data.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.AvatarUploadSessionTag
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.auth.TokenRefreshCoordinator
import com.timeleaf.di.NetworkModule
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class AvatarUploadContractTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private lateinit var context: Context
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SessionStore.clear(context)
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        SessionStore.clear(context)
        server.shutdown()
    }

    @Test
    fun `avatar upload keeps its captured URL and sends the JPEG multipart contract`() = runBlocking {
        SessionStore.setServerBaseUrl(context, "https://unused.example")
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"avatar_url":"/api/v1/users/u1/avatar?v=new"},"error":null}""",
            ),
        )
        val client = NetworkModule.provideAuthenticatedHttpClient(context, TokenRefreshCoordinator(context))
        val api = NetworkModule.provideTimeLeafApi(client)
        val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 1, 2, 0xff.toByte(), 0xd9.toByte())
        val part = MultipartBody.Part.createFormData(
            "file",
            "avatar.jpg",
            jpeg.toRequestBody("image/jpeg".toMediaType()),
        )

        val response = api.uploadUserAvatar(
            url = server.url("/api/v1/users/me/avatar").toString(),
            authorization = listOf("Bearer", "captured-token").joinToString(" "),
            sessionTag = AvatarUploadSessionTag("u1", server.url("/").toString().trimEnd('/')),
            file = part,
        )

        assertEquals("/api/v1/users/u1/avatar?v=new", response.data?.avatarUrl)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/users/me/avatar", request.path)
        assertEquals(
            listOf("Bearer", "captured-token").joinToString(" "),
            request.getHeader("Authorization"),
        )
        assertTrue(request.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data; boundary="))
        val body = request.body.readUtf8()
        assertTrue(body.contains("name=\"file\""))
        assertTrue(body.contains("filename=\"avatar.jpg\""))
        assertTrue(body.contains("Content-Type: image/jpeg"))
    }
}
