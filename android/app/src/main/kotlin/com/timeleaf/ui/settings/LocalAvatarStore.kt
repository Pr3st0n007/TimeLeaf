package com.timeleaf.ui.settings

import android.content.Context
import android.net.Uri
import com.timeleaf.util.AvatarImage
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalAvatarStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : AvatarStore {
    override suspend fun prepareJpeg(source: Uri): ByteArray? = withContext(Dispatchers.IO) {
        AvatarImage.compressToJpeg(
            opener = { context.contentResolver.openInputStream(source) },
        )
    }

    override suspend fun clearLegacyCache() = withContext(Dispatchers.IO) {
        File(context.filesDir, "avatars").deleteRecursively()
        Unit
    }
}

@Module
@InstallIn(SingletonComponent::class)
// Hilt consumes this binding through generated code.
@Suppress("unused")
abstract class AvatarStoreModule {
    @dagger.Binds
    @Singleton
    abstract fun bindAvatarStore(impl: LocalAvatarStore): AvatarStore
}
