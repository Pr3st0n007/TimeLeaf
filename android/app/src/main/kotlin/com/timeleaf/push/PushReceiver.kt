package com.timeleaf.push

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.network.PushDeviceUpsertRequest
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.NotificationRepository
import com.timeleaf.notifications.SystemNotifier
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import javax.inject.Inject

/**
 * UnifiedPush receiver. Persists every push as an inbox entry (so it surfaces
 * in `NotificationsScreen` alongside synced entries) and shows it through
 * [SystemNotifier] on the channel of its notification type.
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
    @Inject lateinit var notificationRepository: NotificationRepository
    @Inject lateinit var notifier: SystemNotifier

    override fun onMessage(context: Context, message: PushMessage, instance: String) {
        val pending = goAsync()
        val parsed = PushPayload.parse(message.content)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val currentUserId = SessionStore.userId(context)
                // The backend tags every push with its account; an untagged one cannot be
                // attributed and must not land in whichever account is signed in.
                val ownerUserId = parsed.ownerUserId ?: return@launch
                if (ownerUserId != currentUserId) return@launch
                val entity = PushPayload.toEntity(parsed).copy(ownerUserId = ownerUserId)
                try {
                    notificationDao.insertIfAbsent(entity)
                } catch (err: Throwable) {
                    logError("onMessage persistence failed", err)
                }
                // Best effort: the server row carries the item title the push omits.
                withTimeoutOrNull(SYNC_TIMEOUT_MS) {
                    runCatching { notificationRepository.syncLatest() }
                }
                val notification = runCatching { notificationRepository.find(entity.id, ownerUserId) }.getOrNull()
                    ?: PushPayload.toNotification(entity)
                // Already read in the inbox, or already shown by the local alarm for the same reminder.
                if (!notification.isUnread) return@launch
                val targetType = parsed.targetType
                val targetId = parsed.targetId
                val triggerAt = parsed.reminderTriggerAt
                val claimed = targetType != null && targetId != null && triggerAt != null
                if (claimed && !notifier.claimReminder(targetType, targetId, triggerAt)) return@launch
                val shown = notifier.post(notification)
                if (!shown && claimed) notifier.releaseReminder(targetType, targetId, triggerAt)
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

    private fun logError(message: String, err: Throwable? = null) {
        // No PII in logs — only message text + class name. Body/payload omitted.
        android.util.Log.w("PushReceiver", message + (err?.let { ": ${it.javaClass.simpleName}" } ?: ""))
    }

    private companion object {
        const val SYNC_TIMEOUT_MS = 5_000L
    }
}
