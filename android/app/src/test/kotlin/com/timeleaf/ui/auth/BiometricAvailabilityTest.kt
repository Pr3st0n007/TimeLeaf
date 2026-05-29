package com.timeleaf.ui.auth

import androidx.biometric.BiometricManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the pure mapping in [BiometricAvailability.fromCode]. The wrapper
 * around [BiometricManager.from] itself is exercised by instrumentation tests
 * on a real device — here we only assert that each documented status code
 * lands in the right [BiometricAvailability.Availability] bucket so the
 * settings toggle behaves correctly.
 */
class BiometricAvailabilityTest {

    @Test
    fun `success maps to Available`() {
        assertEquals(
            BiometricAvailability.Availability.Available,
            BiometricAvailability.fromCode(BiometricManager.BIOMETRIC_SUCCESS),
        )
    }

    @Test
    fun `none enrolled maps to NoneEnrolled`() {
        assertEquals(
            BiometricAvailability.Availability.NoneEnrolled,
            BiometricAvailability.fromCode(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED),
        )
    }

    @Test
    fun `no hardware maps to Unsupported`() {
        assertEquals(
            BiometricAvailability.Availability.Unsupported,
            BiometricAvailability.fromCode(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE),
        )
    }

    @Test
    fun `hardware unavailable maps to Unsupported`() {
        assertEquals(
            BiometricAvailability.Availability.Unsupported,
            BiometricAvailability.fromCode(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE),
        )
    }

    @Test
    fun `security update required maps to Unsupported`() {
        assertEquals(
            BiometricAvailability.Availability.Unsupported,
            BiometricAvailability.fromCode(BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED),
        )
    }

    @Test
    fun `unknown codes are surfaced verbatim`() {
        val mapped = BiometricAvailability.fromCode(-9999)
        assertTrue(mapped is BiometricAvailability.Availability.Unknown)
        assertEquals(-9999, (mapped as BiometricAvailability.Availability.Unknown).code)
    }

    @Test
    fun `allowed authenticators include strong biometric and device credential`() {
        val mask = BiometricAvailability.ALLOWED_AUTHENTICATORS
        assertTrue(
            (mask and BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.Authenticators.BIOMETRIC_STRONG,
        )
        assertTrue(
            (mask and BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
    }
}
