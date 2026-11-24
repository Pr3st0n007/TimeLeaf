package com.timeleaf.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStorageException
import com.timeleaf.data.auth.TokenRefreshCoordinator
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.SubtaskRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Process-owned, visible-app-only real-time sync. ProcessLifecycleOwner already
 * debounces configuration changes; no Activity-owned delayed stop or service is
 * needed. WorkManager and UnifiedPush remain the best-effort background paths.
 * Lifecycle and session hooks are called on the main thread.
 */
@Singleton
class ForegroundSyncObserver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: SseSyncClient,
    private val tokenRefreshCoordinator: TokenRefreshCoordinator,
    private val syncRepository: SyncRepository,
    private val mutationQueue: MutationQueue,
    private val subtaskRepository: SubtaskRepository,
    private val connectivityManager: ConnectivityManager,
    private val calendarRefreshBus: VisibleCalendarRefreshBus,
) : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var attached = false
    private var visible = false
    private var sessionSuspended = false
    private var running = false
    private var catchUpJob: Job? = null
    private var catchUpRequested = false
    private var networkCallbackRegistered = false
    private var hasValidatedNetwork = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                if (!hasValidatedNetwork) {
                    hasValidatedNetwork = true
                    if (visible && !sessionSuspended) calendarRefreshBus.requestRefresh()
                }
                scope.launch { scheduleCatchUp() }
            } else {
                hasValidatedNetwork = false
            }
        }

        override fun onLost(network: Network) {
            hasValidatedNetwork = false
        }
    }

    fun attach(lifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle) {
        if (attached) return
        attached = true
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        visible = true
        startIfVisible()
    }

    override fun onStop(owner: LifecycleOwner) {
        visible = false
        closeConnection()
    }

    /** Login/registration may complete without restarting the Activity. */
    fun sessionChanged() {
        closeConnection()
        sessionSuspended = false
        startIfVisible()
    }

    /** Stop before clearing credentials or replacing an account/server's data. */
    fun stop() {
        sessionSuspended = true
        closeConnection()
    }

    private fun startIfVisible() {
        if (!visible || sessionSuspended || running) return
        val token: String
        val baseUrl: String
        try {
            token = SessionStore.accessToken(context)?.takeIf { it.isNotBlank() } ?: return
            baseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
        } catch (e: SessionStorageException) {
            Log.e("ForegroundSync", "Cannot start sync because session storage is unavailable", e)
            return
        }
        if (baseUrl.isBlank()) return

        if (!networkCallbackRegistered) {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
        client.setTokenRefresher {
            val refreshed = withContext(Dispatchers.IO) {
                tokenRefreshCoordinator.refreshBlocking(SessionStore.accessToken(context))
            }
            // A transient failure keeps retries alive; a revoked session must
            // not leave an unauthenticated stream reconnecting indefinitely.
            if (refreshed == null && !SessionStore.hasSession(context)) {
                withContext(Dispatchers.Main.immediate) { stop() }
            }
            refreshed
        }
        client.configure(baseUrl, token)
        client.start()
        running = true
    }

    private fun scheduleCatchUp() {
        if (!visible || sessionSuspended) return
        if (catchUpJob?.isActive == true) {
            catchUpRequested = true
            return
        }
        catchUpJob = scope.launch {
            do {
                catchUpRequested = false
                try {
                    mutationQueue.flush()
                    subtaskRepository.flushPendingChanges()
                    syncRepository.pullAll(force = false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Log.w("ForegroundSync", "Foreground catch-up failed", e)
                }
            } while (catchUpRequested && visible && !sessionSuspended)
        }
    }

    private fun closeConnection() {
        catchUpJob?.cancel()
        catchUpJob = null
        catchUpRequested = false
        hasValidatedNetwork = false
        if (networkCallbackRegistered) {
            connectivityManager.unregisterNetworkCallback(networkCallback)
            networkCallbackRegistered = false
        }
        client.stop()
        client.setTokenRefresher(null)
        running = false
    }
}
