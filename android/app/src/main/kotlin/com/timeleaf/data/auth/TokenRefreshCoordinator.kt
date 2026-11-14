package com.timeleaf.data.auth

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.timeleaf.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TokenRefresh"
private const val MAX_REFRESH_ATTEMPTS = 3
private const val RETRY_DELAY_MS = 250L
private val JSON = "application/json; charset=utf-8".toMediaType()

/**
 * Single-flight exchange of the stored refresh token for a new token pair.
 *
 * Used by the OkHttp [okhttp3.Authenticator] (blocking, on OkHttp threads) and
 * by the SSE client's token refresher. Uses its own plain [OkHttpClient] so a
 * 401 on the refresh call itself can never recurse into the authenticator.
 */
@Singleton
class TokenRefreshCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val lock = Any()

    private data class RefreshEnvelope(val data: TokenData?)
    private data class TokenData(
        @field:SerializedName("access_token") val accessToken: String?,
        @field:SerializedName("refresh_token") val refreshToken: String?,
    )

    /**
     * Returns a valid access token or null if the session cannot be refreshed.
     *
     * [staleAccessToken] is the token that just got a 401; if another caller
     * already rotated the pair while we waited for the lock, the fresh token
     * is returned without a second network call.
     */
    fun refreshBlocking(staleAccessToken: String?): String? = synchronized(lock) {
        val current = SessionStore.accessToken(context)
        if (!current.isNullOrBlank() && current != staleAccessToken) return current

        val refreshToken = SessionStore.refreshToken(context)
        if (refreshToken.isNullOrBlank()) {
            SessionStore.clearTokens(context)
            return null
        }
        val baseUrl = SessionStore
            .serverBaseUrl(context, BuildConfig.API_BASE_URL)
            .trimEnd('/')
        val body = gson.toJson(mapOf("refresh_token" to refreshToken)).toRequestBody(JSON)
        val request = Request.Builder()
            .url("$baseUrl/api/v1/auth/refresh")
            .header("X-TimeLeaf-Client", "native")
            .post(body)
            .build()

        for (attempt in 1..MAX_REFRESH_ATTEMPTS) {
            try {
                val accessToken = http.newCall(request).execute().use { response ->
                    if (response.code == 401) {
                        // Refresh token revoked/expired: session is over for good.
                        SessionStore.clearTokens(context)
                        return null
                    }
                    if (!response.isSuccessful) {
                        if ((response.code != 429 && response.code < 500) || attempt == MAX_REFRESH_ATTEMPTS) {
                            return null
                        }
                        null
                    } else {
                        val payload = response.body.string()
                        val envelope = runCatching {
                            gson.fromJson(payload, RefreshEnvelope::class.java)
                        }.getOrNull()
                        val newAccessToken = envelope?.data?.accessToken?.takeIf { it.isNotBlank() }
                            ?: return null
                        val rotatedRefreshToken = envelope.data.refreshToken?.takeIf { it.isNotBlank() }
                        SessionStore.updateTokens(context, newAccessToken, rotatedRefreshToken ?: refreshToken)
                        newAccessToken
                    }
                }
                if (accessToken != null) return accessToken
            } catch (e: IOException) {
                if (attempt == MAX_REFRESH_ATTEMPTS) {
                    Log.w(TAG, "Token refresh failed: ${e.message}")
                    return null
                }
            }

            if (attempt < MAX_REFRESH_ATTEMPTS) {
                try {
                    Thread.sleep(RETRY_DELAY_MS * attempt)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
        }
        null
    }
}
