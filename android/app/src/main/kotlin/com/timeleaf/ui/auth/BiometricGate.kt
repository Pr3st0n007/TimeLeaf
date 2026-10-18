package com.timeleaf.ui.auth

import android.content.Context
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.timeleaf.R
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// --- State machine -------------------------------------------------------

/** App-lock state exposed by [BiometricLockController]. */
enum class LockState {
    /** Lock is disabled in settings — UI is always visible. */
    DISABLED,
    /** Lock is enabled and the gate must be passed before the UI renders. */
    LOCKED,
    /** BiometricPrompt is currently visible / authenticating. */
    UNLOCKING,
    /** Authentication succeeded — UI is visible. */
    UNLOCKED,
}

/**
 * Singleton state holder for the biometric gate.
 *
 * Pure Kotlin: no Android framework types, so it is unit-testable with
 * fake clocks. The Compose gate calls [onUnlockStarted] / [onUnlockSucceeded]
 * / [onUnlockFailed] in response to BiometricPrompt callbacks, and the
 * application-wide lifecycle observer ([attachToProcessLifecycle]) calls
 * [onAppBackgrounded] / [onAppForegrounded] so the app re-locks after
 * [backgroundTimeoutMs] of inactivity.
 *
 * State machine (sourced from a [LockState.DISABLED] initial state):
 *
 * ```
 * DISABLED ── enable() ──▶ LOCKED
 *                          │
 *                          ├─ onUnlockStarted() ─▶ UNLOCKING
 *                          │                        │
 *                          │                        ├─ onUnlockSucceeded() ─▶ UNLOCKED
 *                          │                        └─ onUnlockFailed()    ─▶ LOCKED
 *                          │
 * UNLOCKED ── onAppBackgrounded() + foregrounded after `backgroundTimeoutMs` ─▶ LOCKED
 * any      ── disable()                                                       ─▶ DISABLED
 * ```
 */
@Singleton
open class BiometricLockController @Inject constructor() {

    /** Re-lock threshold in milliseconds. 60 s per spec. */
    open val backgroundTimeoutMs: Long get() = DEFAULT_TIMEOUT_MS

    /** Pluggable clock for tests. */
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    private val _state = MutableStateFlow(LockState.DISABLED)
    open val state: StateFlow<LockState> = _state.asStateFlow()

    private var backgroundedAt: Long? = null

    /** Marks the gate as required. Called when the user enables the setting. */
    open fun enable() {
        if (_state.value == LockState.DISABLED) _state.value = LockState.LOCKED
    }

    /** Disables the gate entirely. Called when the user turns the setting off. */
    open fun disable() {
        _state.value = LockState.DISABLED
        backgroundedAt = null
    }

    /** Called when the gate opens BiometricPrompt. */
    open fun onUnlockStarted() {
        if (_state.value == LockState.LOCKED) _state.value = LockState.UNLOCKING
    }

    /** Called on `onAuthenticationSucceeded`. */
    open fun onUnlockSucceeded() {
        _state.value = LockState.UNLOCKED
        backgroundedAt = null
    }

    /**
     * Called on `onAuthenticationError(USER_CANCELED | NEGATIVE_BUTTON | …)`
     * — the gate stays visible and the user can retry.
     */
    open fun onUnlockFailed() {
        if (_state.value == LockState.UNLOCKING) _state.value = LockState.LOCKED
    }

    /** Called by ProcessLifecycleOwner ON_STOP. */
    open fun onAppBackgrounded() {
        // Only meaningful if we are currently showing UI; otherwise the gate
        // is already up and the timestamp is irrelevant.
        if (_state.value == LockState.UNLOCKED) backgroundedAt = nowMs()
    }

    /**
     * Called by ProcessLifecycleOwner ON_START. Re-locks the app if the
     * background gap exceeded [backgroundTimeoutMs]. Single rotations do not
     * trigger this because `ProcessLifecycleOwner` debounces them.
     */
    open fun onAppForegrounded() {
        val last = backgroundedAt ?: return
        backgroundedAt = null
        if (_state.value == LockState.UNLOCKED && nowMs() - last >= backgroundTimeoutMs) {
            _state.value = LockState.LOCKED
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 60_000L
    }
}

/**
 * Lifecycle observer wired in [com.timeleaf.TimeLeafApplication] so the
 * controller learns about app-wide background / foreground transitions.
 */
class BiometricLockLifecycleObserver @Inject constructor(
    private val controller: BiometricLockController,
) : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) = controller.onAppForegrounded()
    override fun onStop(owner: LifecycleOwner) = controller.onAppBackgrounded()
    fun attach() = ProcessLifecycleOwner.get().lifecycle.addObserver(this)
}

@Module
@InstallIn(SingletonComponent::class)
object BiometricLockModule {
    @Provides @Singleton
    fun provideBiometricLockController(): BiometricLockController = BiometricLockController()
}

// --- Compose gate --------------------------------------------------------

/**
 * Wraps [content] with the biometric lock screen. When the controller is in
 * [LockState.UNLOCKED] or [LockState.DISABLED] the content is rendered as-is.
 * Otherwise a dark TimeTree-styled lock screen is shown with an "Entsperren"
 * button that opens [BiometricPrompt].
 *
 * The host activity MUST be a [FragmentActivity] — required by `BiometricPrompt`.
 */
@Composable
fun BiometricGate(
    controller: BiometricLockController,
    content: @Composable () -> Unit,
) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    when (state) {
        LockState.DISABLED, LockState.UNLOCKED -> content()
        LockState.LOCKED, LockState.UNLOCKING -> {
            LockScreen(
                onUnlock = {
                    activity?.let { promptBiometric(it, controller) }
                },
            )
            // Auto-open the prompt on first entry so the user doesn't have to
            // tap twice after returning from background.
            LaunchedEffect(state == LockState.LOCKED) {
                if (state == LockState.LOCKED && activity != null) {
                    promptBiometric(activity, controller)
                }
            }
        }
    }
}

private fun promptBiometric(activity: FragmentActivity, controller: BiometricLockController) {
    if (controller.state.value == LockState.UNLOCKING) return
    controller.onUnlockStarted()
    val executor: Executor = androidx.core.content.ContextCompat.getMainExecutor(activity)
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            controller.onUnlockSucceeded()
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            // Any error keeps the gate up — including USER_CANCELED and NEGATIVE_BUTTON.
            controller.onUnlockFailed()
        }

        override fun onAuthenticationFailed() {
            // Single failed attempt — BiometricPrompt stays on screen and the user
            // can retry; do not flip state.
        }
    }
    val prompt = BiometricPrompt(activity, executor, callback)
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(activity.getString(R.string.biometric_prompt_title))
        .setSubtitle(activity.getString(R.string.biometric_prompt_subtitle))
        .setAllowedAuthenticators(BiometricAvailability.ALLOWED_AUTHENTICATORS)
        .build()
    prompt.authenticate(info)
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var ctx: Context? = this
    while (ctx != null) {
        if (ctx is FragmentActivity) return ctx
        ctx = (ctx as? android.content.ContextWrapper)?.baseContext
    }
    return null
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 440.dp)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AuthBrand()
            Spacer(modifier = Modifier.height(32.dp))
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.biometric_lock_title),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.biometric_lock_subtitle),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = onUnlock,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.biometric_unlock_button))
            }
        }
    }
}
