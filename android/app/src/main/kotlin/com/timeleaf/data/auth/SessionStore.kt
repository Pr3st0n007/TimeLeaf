package com.timeleaf.data.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent, AES-256-GCM encrypted store for auth tokens.
 *
 * Replaces the in-memory-only `SessionTokenStore` introduced in T-B4 and the
 * (never-shipped) plaintext `SessionStore` planned for T-A2. Holds both the
 * access token (short-lived bearer, attached by [createApiClient]'s
 * interceptor) and the rotated refresh token returned by the backend.
 *
 * Reads are served from an in-memory cache so the OkHttp interceptor stays
 * lock-free on every request; writes go through to disk via
 * [EncryptedSharedPreferences].
 *
 * SECURITY:
 * - Backed by [EncryptedSharedPreferences] (AES256-SIV keys, AES256-GCM values).
 * - Tokens are never logged. Callers must not log return values either.
 * - On first construction, plaintext tokens from a prior install (legacy
 *   "session_prefs" file) are migrated and the legacy file is deleted. The
 *   migration is idempotent — subsequent constructions are no-ops.
 */
@Singleton
class SessionStore @VisibleForTesting internal constructor(
    private val prefs: SharedPreferences,
) {
    @Inject
    constructor(secureProvider: SecureSessionPrefsProvider) : this(secureProvider.prefs)

    private val accessTokenCache = AtomicReference<String?>(prefs.getString(KEY_ACCESS_TOKEN, null))
    private val refreshTokenCache = AtomicReference<String?>(prefs.getString(KEY_REFRESH_TOKEN, null))

    /** Bearer access token. May be null when no user is signed in. */
    fun getAccessToken(): String? = accessTokenCache.get()

    /** Rotated refresh token persisted across process restarts. */
    fun getRefreshToken(): String? = refreshTokenCache.get()

    /**
     * Replace stored tokens. Pass `null` to clear an individual token. If
     * [refreshToken] is omitted the previously stored refresh token is kept
     * (used by the access-token-only `/auth/refresh` response path).
     */
    fun saveTokens(accessToken: String?, refreshToken: String? = getRefreshToken()) {
        accessTokenCache.set(accessToken)
        refreshTokenCache.set(refreshToken)
        prefs.edit().apply {
            if (accessToken == null) remove(KEY_ACCESS_TOKEN) else putString(KEY_ACCESS_TOKEN, accessToken)
            if (refreshToken == null) remove(KEY_REFRESH_TOKEN) else putString(KEY_REFRESH_TOKEN, refreshToken)
        }.apply()
    }

    /** Wipe tokens from cache and disk (logout). */
    fun clear() {
        accessTokenCache.set(null)
        refreshTokenCache.set(null)
        prefs.edit().clear().apply()
    }

    companion object {
        const val PREFS_NAME = "tl_secure_session"
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"

        /** Legacy plaintext file produced by earlier debug builds, if any. */
        const val LEGACY_PREFS_NAME = "session_prefs"
        const val LEGACY_KEY_ACCESS_TOKEN = "access_token"
        const val LEGACY_KEY_REFRESH_TOKEN = "refresh_token"
    }
}

/**
 * Hilt-provided factory for the encrypted [SharedPreferences] file backing
 * [SessionStore]. Kept separate so unit tests can construct [SessionStore] with
 * a plain in-memory [SharedPreferences] without dragging in the Android
 * Keystore.
 */
@Singleton
class SecureSessionPrefsProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val prefs: SharedPreferences by lazy { createEncryptedPrefs() }

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val encrypted = EncryptedSharedPreferences.create(
            context,
            SessionStore.PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        migrateLegacyPlaintextTokens(context, encrypted)
        return encrypted
    }
}

/**
 * One-shot, idempotent migration from the legacy plaintext "session_prefs"
 * file (created by earlier builds before T-C3 hardening) into the supplied
 * encrypted store. Visible for testing.
 *
 * Behaviour:
 * - If the legacy file is absent or empty, this is a no-op.
 * - Otherwise tokens are copied (never overwriting existing encrypted values),
 *   the legacy file is cleared, and `deleteSharedPreferences` removes the file
 *   from disk on API >= 24 (which is the project's [minSdk]).
 * - Subsequent calls are no-ops because the legacy file is gone.
 */
@VisibleForTesting
internal fun migrateLegacyPlaintextTokens(
    context: Context,
    encrypted: SharedPreferences,
) {
    val legacy = context.getSharedPreferences(SessionStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    val legacyAccess = legacy.getString(SessionStore.LEGACY_KEY_ACCESS_TOKEN, null)
    val legacyRefresh = legacy.getString(SessionStore.LEGACY_KEY_REFRESH_TOKEN, null)
    if (legacyAccess == null && legacyRefresh == null) return

    val edits = encrypted.edit()
    if (legacyAccess != null && !encrypted.contains(SessionStore.KEY_ACCESS_TOKEN)) {
        edits.putString(SessionStore.KEY_ACCESS_TOKEN, legacyAccess)
    }
    if (legacyRefresh != null && !encrypted.contains(SessionStore.KEY_REFRESH_TOKEN)) {
        edits.putString(SessionStore.KEY_REFRESH_TOKEN, legacyRefresh)
    }
    edits.apply()

    legacy.edit().clear().apply()
    // minSdk = 26 (> API 24), so deleteSharedPreferences is always available.
    // Wrapped in runCatching because mocked Contexts in tests may not implement it.
    runCatching { context.deleteSharedPreferences(SessionStore.LEGACY_PREFS_NAME) }
}

@Module
@InstallIn(SingletonComponent::class)
object SessionStoreModule {
    @Provides
    @Singleton
    fun provideSecureSessionPrefsProvider(
        @ApplicationContext context: Context,
    ): SecureSessionPrefsProvider = SecureSessionPrefsProvider(context)
}
