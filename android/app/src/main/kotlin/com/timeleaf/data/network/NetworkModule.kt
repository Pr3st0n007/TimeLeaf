package com.timeleaf.data.network

import android.content.Context
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideTimeLeafApi(@ApplicationContext context: Context): TimeLeafApi =
        createApiClient(
            baseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL),
            tokenProvider = { SessionStore.accessToken(context) },
        )
}
