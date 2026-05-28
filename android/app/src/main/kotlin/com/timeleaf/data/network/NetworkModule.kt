package com.timeleaf.data.network

import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideTimeLeafApi(sessionStore: SessionStore): TimeLeafApi =
        createApiClient(
            baseUrl = BuildConfig.API_BASE_URL,
            tokenProvider = { sessionStore.getAccessToken() },
        )
}
