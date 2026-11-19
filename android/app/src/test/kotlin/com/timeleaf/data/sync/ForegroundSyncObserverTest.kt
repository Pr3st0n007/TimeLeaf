package com.timeleaf.data.sync

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import android.annotation.SuppressLint
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.TokenRefreshCoordinator
import com.timeleaf.data.repository.SyncRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import io.mockk.verifyOrder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ForegroundSyncObserverTest {
    private val client = mockk<SseSyncClient>(relaxed = true)
    private val refreshCoordinator = mockk<TokenRefreshCoordinator>()
    private val repository = mockk<SyncRepository>(relaxed = true)
    private val mutationQueue = mockk<MutationQueue>(relaxed = true)
    private val subtaskRepository = mockk<com.timeleaf.data.repository.SubtaskRepository>(relaxed = true)
    private val connectivityManager = mockk<ConnectivityManager>(relaxed = true)
    private val calendarRefreshBus = VisibleCalendarRefreshBus()
    private val networkCallback = slot<ConnectivityManager.NetworkCallback>()
    private val process = TestProcess()
    private lateinit var observer: ForegroundSyncObserver
    private lateinit var context: Context
    private var token: String? = "access-a"
    private var baseUrl = "https://first.example/"

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        mockkObject(SessionStore)
        every { SessionStore.accessToken(context) } answers { token }
        every { SessionStore.hasSession(context) } answers { !token.isNullOrBlank() }
        every { SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL) } answers { baseUrl }
        every { connectivityManager.registerDefaultNetworkCallback(capture(networkCallback)) } returns Unit
        observer = ForegroundSyncObserver(
            context, client, refreshCoordinator, repository, mutationQueue, subtaskRepository, connectivityManager,
            calendarRefreshBus,
        )
        process.registry.currentState = Lifecycle.State.CREATED
        observer.attach(process.lifecycle)
    }

    @After
    fun tearDown() {
        observer.stop()
        process.registry.currentState = Lifecycle.State.DESTROYED
        unmockkObject(SessionStore)
        Dispatchers.resetMain()
    }

    @Test
    fun `cold start is idle until process is visible and attachment is idempotent`() = runTest {
        observer.attach(process.lifecycle)
        verify(exactly = 0) { client.start() }
        process.foreground()
        runCurrent()
        verify(exactly = 1) { client.configure(baseUrl, "access-a") }
        verify(exactly = 1) { client.start() }
        networkAvailable()
        runCurrent()
        coVerify(exactly = 1) { mutationQueue.flush() }
        coVerify(exactly = 1) { repository.pullAll(force = false) }

        // Resume/pause within STARTED (e.g. dialogs) must not churn the socket.
        process.registry.currentState = Lifecycle.State.RESUMED
        process.registry.currentState = Lifecycle.State.STARTED
        verify(exactly = 1) { client.start() }
    }

    @Test
    fun `process stop closes immediately and resume catches up with current credentials`() = runTest {
        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        process.background()
        // No Activity scope or delayed job is needed to perform this stop.
        verify(exactly = 1) { client.stop() }
        verify { client.setTokenRefresher(null) }

        token = "rotated-access"
        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        verify(exactly = 2) { client.start() }
        verify { client.configure(baseUrl, "rotated-access") }
        coVerify(exactly = 2) { mutationQueue.flush() }
        coVerify(exactly = 2) { repository.pullAll(force = false) }
    }

    @Test
    fun `login or registration while visible starts without Activity restart`() = runTest {
        token = null
        process.foreground()
        runCurrent()
        verify(exactly = 0) { client.start() }
        coVerify(exactly = 0) { repository.pullAll(any()) }

        token = "new-session"
        observer.sessionChanged()
        networkAvailable()
        runCurrent()
        verify { client.configure(baseUrl, "new-session") }
        verify(exactly = 1) { client.start() }
        coVerify(exactly = 1) { mutationQueue.flush() }
        coVerify(exactly = 1) { repository.pullAll(force = false) }
    }

    @Test
    fun `auth completion while backgrounded defers SSE and catch-up until foreground`() = runTest {
        observer.sessionChanged()
        runCurrent()
        verify(exactly = 0) { client.start() }
        coVerify(exactly = 0) { repository.pullAll(any()) }

        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        verify(exactly = 1) { client.start() }
        coVerify(exactly = 1) { mutationQueue.flush() }
        coVerify(exactly = 1) { repository.pullAll(force = false) }
    }

    @Test
    fun `logout or server switch suspends resume until a new session is supplied`() = runTest {
        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        observer.stop()
        // Credentials can still be present while logout revocation is in flight.
        process.background()
        process.foreground()
        runCurrent()
        verify(exactly = 1) { client.start() }
        coVerify(exactly = 1) { repository.pullAll(any()) }

        token = "account-b"
        baseUrl = "https://second.example/"
        observer.sessionChanged()
        runCurrent()
        verifyOrder {
            client.configure("https://first.example/", "access-a")
            client.start()
            client.stop()
            client.configure("https://second.example/", "account-b")
            client.start()
        }
    }

    @Test
    fun `session replacement closes active connection before reconfiguration`() = runTest {
        process.foreground()
        runCurrent()
        token = "replacement"
        observer.sessionChanged()
        runCurrent()
        verifyOrder {
            client.start()
            client.stop()
            client.configure(baseUrl, "replacement")
            client.start()
        }
    }

    @Test
    fun `background and logout cancel in-flight foreground catch-up`() = runTest {
        var cancelled = 0
        coEvery { repository.pullAll(any()) } coAnswers {
            try {
                awaitCancellation()
            } finally {
                cancelled++
            }
        }
        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        process.background()
        runCurrent()
        assertEquals(1, cancelled)

        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()
        observer.stop()
        runCurrent()
        assertEquals(2, cancelled)
    }

    @Test
    fun `refresher uses latest stored access token and existing refresh coordinator`() = runTest {
        val refresher = slot<suspend () -> String?>()
        every { client.setTokenRefresher(capture(refresher)) } returns Unit
        every { refreshCoordinator.refreshBlocking("latest") } returns "refreshed"
        process.foreground()
        token = "latest"
        assertEquals("refreshed", refresher.captured.invoke())
        verify(exactly = 1) { refreshCoordinator.refreshBlocking("latest") }
    }

    @Test
    fun `revoked refresh stops reconnecting but transient refresh failure does not`() = runTest {
        val refresher = slot<suspend () -> String?>()
        every { client.setTokenRefresher(capture(refresher)) } returns Unit
        every { refreshCoordinator.refreshBlocking(any()) } returns null
        process.foreground()
        assertEquals(null, refresher.captured.invoke())
        verify(exactly = 0) { client.stop() }

        token = null // The coordinator clears persisted tokens on definitive 401.
        assertEquals(null, refresher.captured.invoke())
        verify(exactly = 1) { client.stop() }
    }

    @Test
    fun `missing endpoint or blank token never opens a connection`() = runTest {
        baseUrl = ""
        process.foreground()
        token = " "
        baseUrl = "https://first.example/"
        observer.sessionChanged()
        runCurrent()
        verify(exactly = 0) { client.start() }
    }

    @Test
    fun `network availability while visible flushes pending mutations again`() = runTest {
        process.foreground()
        runCurrent()
        networkAvailable()
        runCurrent()

        networkAvailable()
        runCurrent()

        coVerify(exactly = 2) { mutationQueue.flush() }
        coVerify(exactly = 2) { repository.pullAll(force = false) }
    }

    @Test
    fun `validated reconnect requests one visible calendar refresh per connection`() = runTest {
        val requests = mutableListOf<Unit>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            calendarRefreshBus.requests.collect { requests += it }
        }
        process.foreground()
        runCurrent()

        networkAvailable()
        networkAvailable()
        runCurrent()
        assertEquals(1, requests.size)

        networkLost()
        networkAvailable()
        runCurrent()
        assertEquals(2, requests.size)
        collector.cancel()
    }

    private fun networkAvailable() {
        val capabilities = mockk<NetworkCapabilities>()
        every {
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } returns true
        networkCallback.captured.onCapabilitiesChanged(mockk<Network>(), capabilities)
    }

    private fun networkLost() {
        networkCallback.captured.onLost(mockk())
    }

    @Test
    @SuppressLint("RestrictedApi")
    fun `periodic fallback uses Android minimum interval and connected network`() {
        // WorkInfo does not expose the schedule interval or constraints.
        val spec = SyncWorker.periodicRequest().workSpec
        assertEquals(TimeUnit.MINUTES.toMillis(15), spec.intervalDuration)
        assertEquals(androidx.work.NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertTrue(spec.isPeriodic)
    }

    private class TestProcess : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle = registry
        fun foreground() { registry.currentState = Lifecycle.State.STARTED }
        fun background() { registry.currentState = Lifecycle.State.CREATED }
    }
}
