package com.timeleaf.di

import android.content.Context
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.AvatarUploadSessionTag
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.TokenRefreshCoordinator
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.BackendCompatibilityInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import javax.inject.Singleton

private val AUTH_ENDPOINT_SUFFIXES = listOf(
    "/auth/login", "/auth/register", "/auth/refresh", "/auth/logout",
)

private const val INTERNAL_PLACEHOLDER_BASE_URL = "http://127.0.0.1/"

private fun responseCount(response: Response): Int {
    var count = 1
    var prior = response.priorResponse
    while (prior != null) {
        count++
        prior = prior.priorResponse
    }
    return count
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideAuthenticatedHttpClient(
        @ApplicationContext context: Context,
        tokenRefreshCoordinator: TokenRefreshCoordinator,
    ): OkHttpClient {
        // SECURITY (OWASP A09): BASIC only — BODY would log bearer tokens from
        // the Authorization header and the login/refresh response bodies.
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
            redactHeader("Cookie")
            redactHeader("Set-Cookie")
        }
        val client = OkHttpClient.Builder()
            // Rewrite scheme/host/port to the user-configured server on every request,
            // so changing the server URL at runtime (after login) takes effect without
            // recreating the singleton Retrofit instance.
            .addInterceptor { chain ->
                val original = chain.request()
                val boundAvatarSession = original.tag(AvatarUploadSessionTag::class.java)
                val configured = if (boundAvatarSession == null) {
                    SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL).toHttpUrlOrNull()
                } else {
                    null
                }
                val request = if (configured != null) {
                    val newUrl = original.url.newBuilder()
                        .scheme(configured.scheme)
                        .host(configured.host)
                        .port(configured.port)
                        .build()
                    original.newBuilder().url(newUrl).build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .addInterceptor(logging)
            .addInterceptor { chain ->
                val token = SessionStore.accessToken(context)
                val builder = chain.request().newBuilder()
                    // Ask the backend for body-based refresh tokens (no cookies on Android).
                    .header("X-TimeLeaf-Client", "native")
                if (token != null && chain.request().header("Authorization") == null) {
                    builder.header("Authorization", "Bearer $token")
                }
                chain.proceed(builder.build())
            }
            // On 401, refresh the token pair once and retry with the new access token.
            .addInterceptor(BackendCompatibilityInterceptor())
            .authenticator { _, response ->
                if (response.request.tag(AvatarUploadSessionTag::class.java) != null) return@authenticator null
                val path = response.request.url.encodedPath
                if (AUTH_ENDPOINT_SUFFIXES.any { path.endsWith(it) }) return@authenticator null
                if (responseCount(response) >= 2) {
                    throw IOException("The session could not be renewed. Please sign in again.")
                }
                val staleToken = response.request.header("Authorization")?.removePrefix("Bearer ")
                val newToken = tokenRefreshCoordinator.refreshBlocking(staleToken)
                if (newToken == null) {
                    if (SessionStore.hasSession(context)) {
                        throw IOException("Unable to refresh session. Check your connection and try again.")
                    }
                    throw IOException("The session has expired. Please sign in again.")
                }
                response.request.newBuilder()
                    .header("Authorization", "Bearer $newToken")
                    .build()
            }
            .build()
        return client
    }

    @Provides
    @Singleton
    fun provideTimeLeafApi(client: OkHttpClient): TimeLeafApi {
        val placeholderBaseUrl = INTERNAL_PLACEHOLDER_BASE_URL
        return Retrofit.Builder()
            .baseUrl(placeholderBaseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TimeLeafApi::class.java)
    }
}
