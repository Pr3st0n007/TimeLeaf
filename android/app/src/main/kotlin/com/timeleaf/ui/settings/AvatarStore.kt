package com.timeleaf.ui.settings

import android.net.Uri

/**
 * Persists an avatar bitmap selected from the photo picker. Abstracted from
 * the ViewModel so unit tests can swap in a no-op implementation without
 * pulling in an Android runtime.
 */
interface AvatarStore {
    /**
     * Reads the image at [source], compresses it to a max-edge 512 JPEG and
     * writes it to local storage. Returns a `file://` URI to the cached image,
     * or null when the source could not be decoded.
     */
    suspend fun cacheLocally(source: Uri): String?
}
