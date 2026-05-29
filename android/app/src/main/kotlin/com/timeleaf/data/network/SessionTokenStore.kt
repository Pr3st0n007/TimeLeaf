package com.timeleaf.data.network

import com.timeleaf.data.auth.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backwards-compatible facade over [SessionStore].
 *
 * Originally an in-memory-only bearer holder (T-B4). T-C3 promoted token
 * storage to [SessionStore] (AES-256-GCM `EncryptedSharedPreferences`). This
 * class now delegates so any existing callers keep working without churn;
 * new code should depend on [SessionStore] directly.
 */
@Deprecated(
    message = "Use SessionStore (com.timeleaf.data.auth.SessionStore) directly.",
    replaceWith = ReplaceWith("SessionStore", "com.timeleaf.data.auth.SessionStore"),
)
@Singleton
class SessionTokenStore @Inject constructor(
    private val sessionStore: SessionStore,
) {
    fun get(): String? = sessionStore.getAccessToken()

    fun set(token: String?) {
        sessionStore.saveTokens(accessToken = token)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object SessionModule {
    @Suppress("DEPRECATION")
    @Provides
    @Singleton
    fun provideSessionTokenStore(sessionStore: SessionStore): SessionTokenStore =
        SessionTokenStore(sessionStore)
}
