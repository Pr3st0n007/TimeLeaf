package com.timeleaf.util

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class AvatarImageTest {

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `picker content is read once and converted to a bounded jpeg`() {
        val source = png(900, 600)
        var opens = 0

        val jpeg = AvatarImage.compressToJpeg(
            opener = {
                opens += 1
                if (opens == 1) ByteArrayInputStream(source) else null
            },
        )

        assertEquals(1, opens)
        assertNotNull(jpeg)
        assertTrue(jpeg!!.size <= AvatarImage.MAX_BYTES)
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
        assertEquals("image/jpeg", options.outMimeType)
        assertEquals(512, options.outWidth)
        assertEquals(341, options.outHeight)
    }

    @Test
    fun `image is rejected when JPEG cannot satisfy the upload byte limit`() {
        val source = png(512, 512)

        val jpeg = AvatarImage.compressToJpeg(
            opener = { ByteArrayInputStream(source) },
            maxBytes = 32,
        )

        org.junit.Assert.assertNull(jpeg)
    }

    @Test
    fun `landscape image is clamped to max edge 512`() {
        val (w, h) = AvatarImage.targetDimensions(srcW = 1024, srcH = 512, maxDim = 512)
        assertEquals(512, w)
        assertEquals(256, h)
    }

    @Test
    fun `portrait image is clamped on the longer edge`() {
        val (w, h) = AvatarImage.targetDimensions(srcW = 600, srcH = 1200, maxDim = 512)
        assertEquals(256, w)
        assertEquals(512, h)
    }

    @Test
    fun `images smaller than the max are not upscaled`() {
        val (w, h) = AvatarImage.targetDimensions(srcW = 300, srcH = 400, maxDim = 512)
        assertEquals(300, w)
        assertEquals(400, h)
    }

    @Test
    fun `square image is clamped exactly to the max edge`() {
        val (w, h) = AvatarImage.targetDimensions(srcW = 2000, srcH = 2000, maxDim = 512)
        assertEquals(512, w)
        assertEquals(512, h)
    }

    @Test
    fun `target dimensions never exceed the max edge for any aspect`() {
        val cases = listOf(
            1024 to 768,
            768 to 1024,
            3000 to 1500,
            5000 to 4000,
            513 to 513,
        )
        for ((sw, sh) in cases) {
            val (w, h) = AvatarImage.targetDimensions(sw, sh, maxDim = 512)
            assertTrue("w=$w out of bounds for src=${sw}x${sh}", w in 1..512)
            assertTrue("h=$h out of bounds for src=${sw}x${sh}", h in 1..512)
        }
    }

    @Test
    fun `sampleSize halves until both edges are near the target`() {
        // 4096 -> /8 -> 512: expect sample 8.
        assertEquals(8, AvatarImage.sampleSize(4096, 4096, 512))
        // 1024 -> /2 -> 512: expect sample 2.
        assertEquals(2, AvatarImage.sampleSize(1024, 1024, 512))
        // Already at or under target: sample 1.
        assertEquals(1, AvatarImage.sampleSize(400, 400, 512))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero source dimension throws`() {
        AvatarImage.targetDimensions(0, 100)
    }

    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = createBitmap(width, height)
        return try {
            ByteArrayOutputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
