package com.timeleaf.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.data.sync.TaskConflictEvent
import kotlinx.coroutines.runBlocking
import java.io.IOException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class SessionRefreshTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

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
        ConflictSessionBoundary.activate()
        server.shutdown()
    }

    private fun api() = NetworkModule.provideTimeLeafApi(
        NetworkModule.provideAuthenticatedHttpClient(
            context,
            com.timeleaf.data.auth.TokenRefreshCoordinator(context),
        ),
    )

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

        val response = api().getPeople()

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
            api().getPeople()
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
            api().getPeople()
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure !is HttpException)
        assertTrue(!SessionStore.hasSession(context))
    }

    @Test
    fun `logout clears conflicts and rejects old and inactive emissions`() = runBlocking {
        val bus = ConflictEventBus()
        val generation = ConflictSessionBoundary.capture()
        val old = TaskConflictEvent(mapOf("title" to "Private task"), mapOf("title" to "Server"), "task", 2)
        bus.emitTaskConflict(old, generation)
        bus.rejectTaskAssignment("task", "Private task", generation)
        SessionStore.clear(context)
        assertTrue(bus.taskConflicts.value.isEmpty())
        assertTrue(bus.taskAssignmentErrors.value.isEmpty())
        val current = old.copy(sessionGeneration = ConflictSessionBoundary.capture())
        bus.emitTaskConflict(current, ConflictSessionBoundary.capture())
        assertTrue(bus.taskConflicts.value.isEmpty())
        SessionStore.saveSession(context, "new-token", "New user", "", "new-user")
        bus.emitTaskConflict(old, generation)
        assertTrue(bus.taskConflicts.value.isEmpty())
    }

    @Test
    fun `server switch and token expiry clear retained state but token rotation does not`() = runBlocking {
        val bus = ConflictEventBus()
        val old = TaskConflictEvent(mapOf("title" to "Private"), emptyMap(), "task", 2)
        val generation = ConflictSessionBoundary.capture()
        bus.emitTaskConflict(old, generation)
        SessionStore.updateTokens(context, "rotated", "rotated-refresh")
        assertEquals(old, bus.taskConflict("task"))
        SessionStore.setServerBaseUrl(context, "https://different.example")
        assertTrue(bus.taskConflicts.value.isEmpty())
        SessionStore.saveSession(context, "new-token", "User", "", "new-user")
        bus.emitTaskConflict(old, generation)
        assertTrue(bus.taskConflicts.value.isEmpty())
        val current = old.copy(sessionGeneration = ConflictSessionBoundary.capture())
        bus.emitTaskConflict(current, ConflictSessionBoundary.capture())
        assertEquals(current, bus.taskConflict("task"))
        SessionStore.clearTokens(context)
        assertTrue(bus.taskConflicts.value.isEmpty())
    }

    @Test
    fun `new login clears retained conflicts even for the same account`() = runBlocking {
        val bus = ConflictEventBus()
        val old = TaskConflictEvent(mapOf("title" to "Private"), emptyMap(), "task", 2)
        bus.emitTaskConflict(old, ConflictSessionBoundary.capture())

        SessionStore.saveSession(context, "new-token", "Test User", "test@example.com", "user")

        assertTrue(bus.taskConflicts.value.isEmpty())
        bus.emitTaskConflict(old, ConflictSessionBoundary.capture())
        assertTrue(bus.taskConflicts.value.isEmpty())
        val current = old.copy(sessionGeneration = ConflictSessionBoundary.capture())
        bus.emitTaskConflict(current, ConflictSessionBoundary.capture())
        assertEquals(current, bus.taskConflict("task"))
    }
}