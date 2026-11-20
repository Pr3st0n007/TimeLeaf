package com.timeleaf.data.auth

import android.content.Context
import com.timeleaf.BuildConfig
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

data class AvatarUploadSessionTag(
    val userId: String,
    val serverBaseUrl: String,
)

data class AvatarSessionSnapshot(
    val userId: String,
    val serverBaseUrl: String,
    val accessToken: String,
) {
    val scope: String
        get() = "${serverBaseUrl.trimEnd('/')}|$userId"

    val uploadUrl: String
        get() = "${serverBaseUrl.trimEnd('/')}/api/v1/users/me/avatar"

    val uploadTag: AvatarUploadSessionTag
        get() = AvatarUploadSessionTag(userId, serverBaseUrl.trimEnd('/'))
}

interface AvatarSession {
    fun current(): AvatarSessionSnapshot?
}

internal fun resolveAvatarImageUrl(path: String?, serverBaseUrl: String?): String? {
    if (path.isNullOrBlank() || serverBaseUrl.isNullOrBlank()) return null
    val route = path.substringBefore('?')
    if (!route.startsWith("/api/v1/users/") || !route.endsWith("/avatar")) return null
    val userId = route.removePrefix("/api/v1/users/").removeSuffix("/avatar")
    if (userId.isBlank() || '/' in userId) return null
    return "${serverBaseUrl.trimEnd('/')}$path"
}

@Singleton
class CurrentAvatarSession @Inject constructor(
    @ApplicationContext private val context: Context,
) : AvatarSession {
    override fun current(): AvatarSessionSnapshot? {
        val userId = SessionStore.userId(context) ?: return null
        val accessToken = SessionStore.accessToken(context)?.takeIf(String::isNotBlank) ?: return null
        val serverBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL).trimEnd('/')
        return AvatarSessionSnapshot(userId, serverBaseUrl, accessToken)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AvatarSessionModule {
    @Binds
    @Singleton
    abstract fun bindAvatarSession(impl: CurrentAvatarSession): AvatarSession
}
