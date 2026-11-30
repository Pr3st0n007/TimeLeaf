package com.timeleaf.push

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.unifiedpush.android.connector.UnifiedPush
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the UnifiedPush instance id, registration calls, and observable
 * registration state. Kept independent of any Activity / Compose code so the
 * `PushReceiver` and Hilt-injected callers can both touch it without
 * triggering a UI dependency.
 */
@Singleton
class PushRegistration @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("push_prefs", Context.MODE_PRIVATE)

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val statusFlow: StateFlow<Status> = _status.asStateFlow()

    @VisibleForTesting
    internal var bridge: UnifiedPushBridge = DefaultUnifiedPushBridge

    fun ensureRegistered() {
        if (_status.value is Status.Registered) return

        var currentDistributor = bridge.getDistributor(context)
        if (currentDistributor.isEmpty()) {
            val distributors = bridge.getDistributors(context).distinct()
            if (distributors.size == 1) {
                currentDistributor = distributors.single()
                bridge.saveDistributor(context, currentDistributor)
            }
        }
        if (currentDistributor.isEmpty()) {
            _status.value = Status.NoDistributor
            return
        }

        val instance = getOrCreateInstanceId()
        _status.value = Status.Registering
        bridge.registerApp(context, instance)
    }

    fun pickDistributor(activity: Activity) {
        getOrCreateInstanceId()
        _status.value = Status.Registering
        bridge.openDialog(activity)
    }

    fun unregister() {
        val instance = getOrCreateInstanceId()
        bridge.unregisterApp(context, instance)
        _status.value = Status.Idle
    }

    /** Identifies this installation's push registration on the backend. */
    fun instanceId(): String = getOrCreateInstanceId()

    /**
     * Called by [PushReceiver] when the library confirms registration.
     */
    fun onEndpointRegistered(endpoint: String) {
        _status.value = Status.Registered(endpoint)
    }

    fun onEndpointRegistrationFailed() {
        _status.value = Status.Idle
    }

    /**
     * Called by [PushReceiver] when the library confirms unregistration.
     */
    fun onUnregistered() {
        _status.value = Status.Idle
    }

    /**
     * Called by [PushReceiver] if registration fails.
     */
    fun onRegistrationFailed() {
        _status.value = Status.NoDistributor
    }

    private fun getOrCreateInstanceId(): String {
        var id = prefs.getString("instance_id", null)
        if (id == null) {
            id = UUID.randomUUID().toString()
            prefs.edit { putString("instance_id", id) }
        }
        return id
    }

    sealed interface Status {
        object Idle : Status
        object NoDistributor : Status
        object Registering : Status
        data class Registered(val endpoint: String) : Status
    }
}

/**
 * Tiny adapter around [UnifiedPush] static functions so [PushRegistration]
 * can be unit-tested with a fake bridge. The real implementation forwards
 * directly to the library.
 */
interface UnifiedPushBridge {
    fun getDistributor(context: Context): String
    fun getDistributors(context: Context): List<String>
    fun saveDistributor(context: Context, distributor: String)
    fun registerApp(context: Context, instance: String)
    fun unregisterApp(context: Context, instance: String)
    fun openDialog(activity: Activity)
}

internal object DefaultUnifiedPushBridge : UnifiedPushBridge {
    override fun getDistributor(context: Context): String =
        UnifiedPush.getSavedDistributor(context) ?: ""

    override fun getDistributors(context: Context): List<String> =
        UnifiedPush.getDistributors(context)

    override fun saveDistributor(context: Context, distributor: String) {
        UnifiedPush.saveDistributor(context, distributor)
    }

    override fun registerApp(context: Context, instance: String) {
        UnifiedPush.register(context, instance = instance)
    }

    override fun unregisterApp(context: Context, instance: String) {
        UnifiedPush.unregister(context, instance = instance)
    }

    override fun openDialog(activity: Activity) {
        UnifiedPush.tryPickDistributor(activity) {
        }
    }
}
