package com.timeleaf.data.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.TokenRefreshCoordinator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that keeps the SSE connection alive even when the app is in the background.
 * This ensures that near-real-time updates (deletions, edits) are received immediately without
 * waiting for the 5-minute WorkManager sync.
 *
 * Lifecycle:
 * - Automatically started when the app comes to foreground (MainActivity.onStart)
 * - Stops when the app goes to background after a grace period (MainActivity.onStop)
 */
@AndroidEntryPoint
class SseService : Service() {
    @Inject lateinit var sseSyncClient: SseSyncClient
    @Inject lateinit var tokenRefreshCoordinator: TokenRefreshCoordinator

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                createNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(
                NOTIFICATION_ID,
                createNotification(),
            )
        }
        startSSE()
        return START_STICKY
    }

    private fun startSSE() {
        scope.launch {
            runCatching {
                // Ensure the client has the latest base URL and token before starting.
                val token = SessionStore.accessToken(this@SseService)
                val baseUrl = SessionStore.serverBaseUrl(
                    this@SseService,
                    com.timeleaf.BuildConfig.API_BASE_URL
                )
                sseSyncClient.setTokenRefresher {
                    withContext(Dispatchers.IO) {
                        tokenRefreshCoordinator.refreshBlocking(
                            SessionStore.accessToken(this@SseService)
                        )
                    }
                }
                sseSyncClient.configure(baseUrl, token)
                sseSyncClient.start()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TimeLeaf Sync",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Real-time sync with server"
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("TimeLeaf")
            .setContentText("Syncing events and tasks")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        runCatching { sseSyncClient.stop() }
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 9001
        private const val CHANNEL_ID = "sse_sync"

        fun start(context: Context) {
            val intent = Intent(context, SseService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SseService::class.java)
            context.stopService(intent)
        }
    }
}
