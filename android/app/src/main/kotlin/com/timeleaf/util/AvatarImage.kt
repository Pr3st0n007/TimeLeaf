package com.timeleaf.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import kotlin.math.roundToInt
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.InputStream

object AvatarImage {
    const val MAX_DIM = 512
    const val MAX_BYTES = 1024 * 1024
    const val DEFAULT_QUALITY = 85
    private const val MIN_QUALITY = 45

    /**
     * Computes target dimensions for an avatar image, preserving aspect ratio
     * and clamping the longer edge to [maxDim]. Pure function — safe to unit
     * test on a JVM without Android.
     */
    fun targetDimensions(srcW: Int, srcH: Int, maxDim: Int = MAX_DIM): Pair<Int, Int> {
        require(srcW > 0 && srcH > 0) { "source dimensions must be positive" }
        val longest = maxOf(srcW, srcH)
        if (longest <= maxDim) return srcW to srcH
        val scale = maxDim.toDouble() / longest
        // round() to avoid 1-pixel rounding biases at the limits.
        val w = maxOf(1, (srcW * scale).roundToInt())
        val h = maxOf(1, (srcH * scale).roundToInt())
        return w to h
    }

    /**
     * Computes the [BitmapFactory.Options.inSampleSize] for power-of-two
     * downsampling toward [targetDim]. Pure function.
     */
    fun sampleSize(srcW: Int, srcH: Int, targetDim: Int = MAX_DIM): Int {
        var sample = 1
        var w = srcW
        var h = srcH
        while (w / 2 >= targetDim && h / 2 >= targetDim) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample
    }

    /**
     * Decode + resize + JPEG-compress an image stream into bytes suitable for
     * upload or local storage. Returns null on decoding failure.
     */
    fun compressToJpeg(
        opener: () -> InputStream?,
        maxDim: Int = MAX_DIM,
        quality: Int = DEFAULT_QUALITY,
        maxBytes: Int = MAX_BYTES,
    ): ByteArray? {
        val source = try {
            opener()?.use { input -> input.readBytes() } ?: return null
        } catch (_: Exception) {
            return null
        }

        return try {
            // 1) Read bounds without decoding pixels.
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ByteArrayInputStream(source).use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            // 2) Decode with subsampling toward the target.
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(srcW, srcH, maxDim)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = ByteArrayInputStream(source).use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            // 3) Final scale to clamp the longer edge.
            val (tw, th) = targetDimensions(decoded.width, decoded.height, maxDim)
            val scaled = if (tw == decoded.width && th == decoded.height) {
                decoded
            } else {
                decoded.scale(tw, th, filter = true).also {
                    if (it !== decoded) decoded.recycle()
                }
            }

            try {
                var currentQuality = quality.coerceIn(1, 100)
                var jpeg: ByteArray
                do {
                    val out = ByteArrayOutputStream()
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, currentQuality, out)) return null
                    jpeg = out.toByteArray()
                    if (jpeg.size <= maxBytes || currentQuality <= MIN_QUALITY) {
                        break
                    }
                    currentQuality = maxOf(MIN_QUALITY, currentQuality - 10)
                } while (true)
                jpeg.takeIf { it.size <= maxBytes }
            } finally {
                scaled.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }
}
