package com.timeleaf.di

import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.createApiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing the TimeLeaf REST API client.
 *
 * Notes for parallel-work isolation (T-B2): no Hilt providers existed on
 * origin/main when this branch was cut. T-A4 added an AppModule on a parallel
 * branch — when both branches merge, the two providers must be reconciled
 * (only one provider for [TimeLeafApi] may exist). For now this module is
 * self-contained for T-B2.
 *
 * The access token comes from [TokenStore]. Until login is wired end-to-end,
 * the store starts empty and unauthenticated requests will return 401, which
 * the UI surfaces as an error state.
 */
@Module
@InstallIn(SingletonComponent::class)
object RepositoriesModule {

    private const val DEFAULT_BASE_URL = "http://10.0.2.2:3000/"

    @Provides
    @Singleton
    fun provideTokenStore(): TokenStore = TokenStore()

    @Provides
    @Singleton
    fun provideTimeLeafApi(tokenStore: TokenStore): TimeLeafApi =
        createApiClient(DEFAULT_BASE_URL) { tokenStore.accessToken }
}

/**
 * Thread-safe in-memory holder for the access token used by Retrofit
 * interceptor. Real persistence lives in a separate ticket.
 */
@Singleton
class TokenStore @javax.inject.Inject constructor() {
    @Volatile
    var accessToken: String? = null
}
