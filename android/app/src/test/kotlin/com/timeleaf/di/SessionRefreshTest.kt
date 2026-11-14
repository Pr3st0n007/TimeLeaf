package com.timeleaf.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.SessionStore
import kotlinx.coroutines.runBlocking
import java.io.IOException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class SessionRefreshTest {
    private lateinit var context: Context
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SessionStore.clear(context)
        server = MockWebServer().apply { start() }
        SessionStore.setServerBaseUrl(context, server.url("/").toString().trimEnd('/'))
        SessionStore.saveSession(
            context = context,
            accessToken = "expired-access",
            displayName = "Test User",
            email = "test@example.com",
            refreshToken = "valid-refresh",
        )
    }

    @After
    fun tearDown() {
        SessionStore.clear(context)
        server.shutdown()
    }

    @Test
    fun `transient refresh failure retries and replays request with rotated tokens`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":900},"error":null}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"data":[],"error":null}"""))

        val response = NetworkModule.provideTimeLeafApi(context, com.timeleaf.data.auth.TokenRefreshCoordinator(context))
            .getPeople()

        assertTrue(response.data?.isEmpty() == true)
        assertEquals("fresh-access", SessionStore.accessToken(context))
        assertEquals("rotated-refresh", SessionStore.refreshToken(context))
        val initialRequest = server.takeRequest()
        val firstRefreshRequest = server.takeRequest()
        val secondRefreshRequest = server.takeRequest()
        val retriedRequest = server.takeRequest()
        assertEquals("/api/v1/people", initialRequest.path)
        assertEquals("Bearer expired-access", initialRequest.getHeader("Authorization"))
        assertEquals("/api/v1/auth/refresh", firstRefreshRequest.path)
        assertEquals("""{"refresh_token":"valid-refresh"}""", firstRefreshRequest.body.readUtf8())
        assertEquals("/api/v1/auth/refresh", secondRefreshRequest.path)
        assertEquals("/api/v1/people", retriedRequest.path)
        assertEquals("Bearer fresh-access", retriedRequest.getHeader("Authorization"))
    }

    @Test
    fun `refresh outage does not expose unauthorized or discard saved credentials`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503)) }

        val failure = runCatching {
            NetworkModule.provideTimeLeafApi(context, com.timeleaf.data.auth.TokenRefreshCoordinator(context))
                .getPeople()
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure !is HttpException)
        assertNotNull(SessionStore.accessToken(context))
        assertEquals("valid-refresh", SessionStore.refreshToken(context))
    }

    @Test
    fun `rejected refresh clears session without exposing protected request unauthorized`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))

        val failure = runCatching {
            NetworkModule.provideTimeLeafApi(context, com.timeleaf.data.auth.TokenRefreshCoordinator(context))
                .getPeople()
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure !is HttpException)
        assertTrue(!SessionStore.hasSession(context))
    }
}