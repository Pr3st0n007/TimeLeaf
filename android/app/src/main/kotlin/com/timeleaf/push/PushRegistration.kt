package com.timeleaf.push

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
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
 *
 * Status transitions (mirrored to [statusFlow]):
 *   Unregistered  ── registerApp()        ──▶ Picking | NoDistributor | Registered
 *   Picking       ── onNewEndpoint()      ──▶ Registered
 *   Picking       ── onRegistrationFailed ──▶ Failed
 *   Registered    ── pickDistributor()    ──▶ Picking  (then ▶ Registered for new one)
 *   *             ── onUnregistered()     ──▶ Unregistered
 */
@Singleton
class PushRegistration @VisibleForTesting internal constructor(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val unifiedPush: UnifiedPushBridge,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        context = context,
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        unifiedPush = DefaultUnifiedPushBridge,
    )

    sealed interface Status {
        data object Unregistered : Status
        data object Picking : Status
        data object NoDistributor : Status
        data class Registered(val endpoint: String, val distributor: String) : Status
        data class Failed(val reason: String) : Status
    }

    private val _statusFlow = MutableStateFlow(initialStatus())
    val statusFlow: StateFlow<Status> = _statusFlow.asStateFlow()

    /** Stable instance id, generated lazily on first call and persisted. */
    fun instanceId(): String {
        prefs.getString(KEY_INSTANCE_ID, null)?.let { return it }
        val fresh = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTANCE_ID, fresh).apply()
        return fresh
    }

    /** Persisted endpoint URL from the last successful [onNewEndpoint]. */
    fun currentEndpoint(): String? = prefs.getString(KEY_ENDPOINT, null)

    /** Saved distributor package name, when the user has picked one. */
    fun currentDistributor(): String? =
        unifiedPush.getDistributor(context).takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_DISTRIBUTOR, null)

    /**
     * Idempotent: ensures the app is registered with the chosen distributor
     * if one exists. If exactly one distributor is installed it is selected
     * automatically. Returns the resulting status snapshot.
     */
    fun ensureRegistered(): Status {
        val saved = unifiedPush.getDistributor(context).takeIf { it.isNotBlank() }
        if (saved != null) {
            unifiedPush.registerApp(context, instanceId())
            _statusFlow.value = currentEndpoint()
                ?.let { Status.Registered(it, saved) }
                ?: Status.Picking
            return _statusFlow.value
        }
        val distributors = unifiedPush.getDistributors(context)
        return when {
            distributors.isEmpty() -> {
                _statusFlow.value = Status.NoDistributor
                Status.NoDistributor
            }
            distributors.size == 1 -> {
                unifiedPush.saveDistributor(context, distributors.first())
                prefs.edit().putString(KEY_DISTRIBUTOR, distributors.first()).apply()
                unifiedPush.registerApp(context, instanceId())
                _statusFlow.value = Status.Picking
                Status.Picking
            }
            else -> {
                _statusFlow.value = Status.Picking
                Status.Picking
            }
        }
    }

    /**
     * Open the UnifiedPush distributor picker. The library shows its own
     * picker dialog when multiple distributors are present.
     */
    fun pickDistributor(activity: Activity) {
        val distributors = unifiedPush.getDistributors(activity)
        if (distributors.isEmpty()) {
            _statusFlow.value = Status.NoDistributor
            return
        }
        _statusFlow.value = Status.Picking
        unifiedPush.openDialog(activity, instanceId())
    }

    /** Explicit unregister from the current distributor. */
    fun unregister() {
        unifiedPush.unregisterApp(context, instanceId())
    }

    // --- callbacks invoked by PushReceiver -------------------------------

    internal fun onEndpointRegistered(endpoint: String) {
        val distributor = unifiedPush.getDistributor(context).ifBlank { "unknown" }
        prefs.edit()
            .putString(KEY_ENDPOINT, endpoint)
            .putString(KEY_DISTRIBUTOR, distributor)
            .apply()
        _statusFlow.value = Status.Registered(endpoint, distributor)
    }

    internal fun onRegistrationFailed(reason: String) {
        _statusFlow.value = Status.Failed(reason)
    }

    internal fun onUnregistered() {
        prefs.edit().remove(KEY_ENDPOINT).apply()
        _statusFlow.value = Status.Unregistered
    }

    private fun initialStatus(): Status {
        val endpoint = prefs.getString(KEY_ENDPOINT, null)
        val distributor = prefs.getString(KEY_DISTRIBUTOR, null)
        return if (endpoint != null && distributor != null) {
            Status.Registered(endpoint, distributor)
        } else if (unifiedPush.getDistributors(context).isEmpty()) {
            Status.NoDistributor
        } else {
            Status.Unregistered
        }
    }

    companion object {
        const val PREFS_NAME = "push_registration"
        private const val KEY_INSTANCE_ID = "instance_id"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_DISTRIBUTOR = "distributor"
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
    fun openDialog(activity: Activity, instance: String)
}

internal object DefaultUnifiedPushBridge : UnifiedPushBridge {
    override fun getDistributor(context: Context): String =
        UnifiedPush.getDistributor(context)

    override fun getDistributors(context: Context): List<String> =
        UnifiedPush.getDistributors(context)

    override fun saveDistributor(context: Context, distributor: String) {
        UnifiedPush.saveDistributor(context, distributor)
    }

    override fun registerApp(context: Context, instance: String) {
        UnifiedPush.registerApp(context, instance = instance)
    }

    override fun unregisterApp(context: Context, instance: String) {
        UnifiedPush.unregisterApp(context, instance = instance)
    }

    override fun openDialog(activity: Activity, instance: String) {
        // The library exposes a packaged picker via `registerAppWithDialog`.
        UnifiedPush.registerAppWithDialog(activity, instance = instance)
    }
}
