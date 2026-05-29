package com.timeleaf.data.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.atomic.AtomicReference

/**
 * In-memory bearer-token holder shared by Retrofit and SSE clients. Populated
 * once the LoginScreen wires up real backend authentication (out of T-B4
 * scope); used now so [TimeLeafApi.updateMe] etc. carry an `Authorization`
 * header as soon as a token exists.
 */
@Singleton
class SessionTokenStore @Inject constructor() {
    private val ref = AtomicReference<String?>(null)

    fun get(): String? = ref.get()

    fun set(token: String?) {
        ref.set(token)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object SessionModule {
    @Provides
    @Singleton
    fun provideSessionTokenStore(): SessionTokenStore = SessionTokenStore()
}
