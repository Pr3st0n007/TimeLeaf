package com.timeleaf.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.timeleaf.R
import com.timeleaf.util.AppLanguage
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.network.PushDeviceUpsertRequest
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import javax.inject.Inject

/**
 * UnifiedPush receiver. Persists every push as a notification (so it surfaces
 * in `NotificationsScreen` alongside server-pushed entries) and posts a
 * system notification on the dedicated "push" channel.
 *
 * Backend round-trip:
 *   - `onNewEndpoint`  → PUT `/api/v1/devices/push`
 *   - `onUnregistered` → DELETE `/api/v1/devices/push/{instanceId}`
 *
 * Network calls are launched on a [SupervisorJob] scope tied to the broadcast
 * `goAsync()` lifetime — we never block the receiver's main thread.
 */
@AndroidEntryPoint
class PushReceiver : MessagingReceiver() {

    @Inject lateinit var notificationDao: NotificationDao
    @Inject lateinit var api: TimeLeafApi
    @Inject lateinit var pushRegistration: PushRegistration

    override fun onMessage(context: Context, message: PushMessage, instance: String) {
        val pending = goAsync()
        val parsed = PushPayload.parse(message.content)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val currentUserId = SessionStore.userId(context)
                val ownerUserId = parsed.ownerUserId ?: currentUserId
                if (currentUserId == null || ownerUserId != currentUserId) return@launch
                val entity = PushPayload.toEntity(parsed).copy(ownerUserId = ownerUserId)
                try {
                    notificationDao.insertIfAbsent(entity)
                } catch (err: Throwable) {
                    logError("onMessage persistence failed", err)
                }
                showSystemNotification(context, parsed)
            } catch (err: Throwable) {
                logError("onMessage processing failed", err)
            } finally {
                pending?.finish()
            }
        }
    }

    override fun onNewEndpoint(context: Context, endpoint: PushEndpoint, instance: String) {
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val response = api.putPushDevice(
                    PushDeviceUpsertRequest(endpoint = endpoint.url, instanceId = instance),
                )
                if (response.error != null) {
                    pushRegistration.onEndpointRegistrationFailed()
                    logError("device upsert API error: ${response.error.code}")
                } else {
                    pushRegistration.onEndpointRegistered(endpoint.url)
                }
            } catch (err: Throwable) {
                pushRegistration.onEndpointRegistrationFailed()
                logError("device upsert failed", err)
            } finally {
                pending?.finish()
            }
        }
    }

    override fun onRegistrationFailed(context: Context, reason: FailedReason, instance: String) {
        pushRegistration.onRegistrationFailed()
        logError("onRegistrationFailed for instance=$instance reason=${reason.name}")
    }

    override fun onUnregistered(context: Context, instance: String) {
        pushRegistration.onUnregistered()
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val response = api.deletePushDevice(instance)
                if (!response.isSuccessful && response.code() != 404) {
                    logError("device delete API status=${response.code()}")
                }
            } catch (err: Throwable) {
                logError("device delete failed", err)
            } finally {
                pending?.finish()
            }
        }
    }

    private fun showSystemNotification(rawContext: Context, parsed: PushPayload.Parsed) {
        val context = AppLanguage.wrap(rawContext)
        ensureChannel(context)
        val notificationPermissionGranted =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        if (!canPostSystemNotification(Build.VERSION.SDK_INT, notificationPermissionGranted)) return
        val title = parsed.title.ifBlank { context.getString(R.string.push_default_title) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.timetree_green))
            .setContentTitle(title)
            .setContentText(parsed.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(parsed.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(deepLinkIntent(context, parsed))
            .build()
        NotificationManagerCompat.from(context)
            .notify(parsed.id.hashCode(), notification)
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.push_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.push_channel_description)
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    private fun deepLinkIntent(context: Context, parsed: PushPayload.Parsed): PendingIntent {
        val launch = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            parsed.eventId?.let { putExtra(MainActivity.EXTRA_EVENT_ID, it) }
            parsed.targetType?.let { putExtra(MainActivity.EXTRA_TARGET_TYPE, it) }
            parsed.targetId?.let { putExtra(MainActivity.EXTRA_TARGET_ID, it) }
            putExtra(MainActivity.EXTRA_NOTIFICATION_TYPE, parsed.type)
            parsed.inviteId?.let { putExtra(MainActivity.EXTRA_INVITE_ID, it) }
            parsed.ownerUserId?.let { putExtra(MainActivity.EXTRA_NOTIFICATION_OWNER, it) }
            parsed.occurrenceStart?.let { putExtra(MainActivity.EXTRA_OCCURRENCE_START, it) }
            putExtra(MainActivity.EXTRA_NOTIFICATION_ID, parsed.id)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, parsed.id.hashCode(), launch, flags)
    }

    private fun logError(message: String, err: Throwable? = null) {
        // No PII in logs — only message text + class name. Body/payload omitted.
        android.util.Log.w("PushReceiver", message + (err?.let { ": ${it.javaClass.simpleName}" } ?: ""))
    }

    companion object {
        const val CHANNEL_ID = "push"
    }
}

internal fun canPostSystemNotification(sdkInt: Int, permissionGranted: Boolean): Boolean =
    sdkInt < Build.VERSION_CODES.TIRAMISU || permissionGranted
