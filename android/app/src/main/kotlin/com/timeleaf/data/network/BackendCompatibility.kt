package com.timeleaf.data.network

import java.net.ProtocolException
import okhttp3.Interceptor
import okhttp3.Response

class BackendCompatibilityException : ProtocolException(
    "This server does not support the current people, groups and calendar permissions. Update the TimeLeaf backend and check the server address in Settings."
)

class BackendCompatibilityInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code == 404 && response.request.url.encodedPath in setOf("/api/v1/people", "/api/v1/groups", "/api/v1/events/people")) {
            response.close()
            throw BackendCompatibilityException()
        }
        return response
    }
}

internal fun SyncChanges.requireEventSnapshot() {
    if (!event_snapshot) throw BackendCompatibilityException()
}