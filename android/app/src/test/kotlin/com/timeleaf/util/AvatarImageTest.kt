package com.timeleaf.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarImageTest {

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
}
