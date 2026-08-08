package com.timeleaf.di

import android.content.Context
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.TimeLeafApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideTimeLeafApi(@ApplicationContext context: Context): TimeLeafApi {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(logging)
            // Rewrite scheme/host/port to the user-configured server on every request,
            // so changing the server URL at runtime (after login) takes effect without
            // recreating the singleton Retrofit instance.
            .addInterceptor { chain ->
                val original = chain.request()
                val configured = SessionStore
                    .serverBaseUrl(context, BuildConfig.API_BASE_URL)
                    .toHttpUrlOrNull()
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
            .addInterceptor { chain ->
                val token = SessionStore.accessToken(context)
                val request = if (token != null) {
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build()
                } else {
                    chain.request()
                }
                chain.proceed(request)
            }
            .build()

        // baseUrl here is only a placeholder; the interceptor above rewrites it
        // for every request based on the currently configured server URL.
        val placeholderBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
        return Retrofit.Builder()
            .baseUrl(placeholderBaseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TimeLeafApi::class.java)
    }
}
