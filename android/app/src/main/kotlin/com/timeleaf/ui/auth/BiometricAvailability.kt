package com.timeleaf.ui.auth

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators

/**
 * Tiny wrapper around [BiometricManager] so the call site is unit-testable
 * via [Availability] without needing to mock the framework class.
 *
 * `canAuthenticate` uses `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` so the
 * gate falls back to PIN / pattern / password when no fingerprint or face
 * is enrolled — that satisfies the T-C6 fallback requirement.
 */
object BiometricAvailability {

    /** Result of an availability probe. */
    sealed interface Availability {
        /** At least one biometric or device-credential factor can authenticate. */
        data object Available : Availability

        /** The device has hardware but no enrolled factor (no fingerprint, no PIN). */
        data object NoneEnrolled : Availability

        /** Hardware is missing or permanently unavailable. */
        data object Unsupported : Availability

        /** Temporary failure (hw busy / security update pending). Caller may retry. */
        data class Unknown(val code: Int) : Availability
    }

    /** Allowed authenticators used everywhere in the gate. */
    const val ALLOWED_AUTHENTICATORS: Int =
        Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL

    fun canAuthenticate(context: Context): Availability =
        fromCode(BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS))

    /**
     * Pure mapping from `BiometricManager` constants to [Availability].
     * Exposed so tests can verify the mapping without needing a real device.
     */
    internal fun fromCode(code: Int): Availability = when (code) {
        BiometricManager.BIOMETRIC_SUCCESS -> Availability.Available
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Availability.NoneEnrolled
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
        BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED,
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> Availability.Unsupported
        else -> Availability.Unknown(code)
    }
}
