package com.example

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.core.ImageCompressor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageCompressorTest {

    /** Builds a large in-memory JPEG (2x the max dimension, noisy-ish gradient). */
    private fun bigJpeg(width: Int = 2400, height: Int = 1800): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height step 24) {
            for (x in 0 until width step 24) {
                val color = android.graphics.Color.rgb((x * 7) % 256, (y * 13) % 256, (x + y) % 256)
                for (dy in 0 until 24) {
                    for (dx in 0 until 24) {
                        if (x + dx < width && y + dy < height) bitmap.setPixel(x + dx, y + dy, color)
                    }
                }
            }
        }
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
        return stream.toByteArray()
    }

    @Test
    fun `large photo compresses to kb-level payload`() {
        val compressed = ImageCompressor.compress(bigJpeg())
        assertNotNull(compressed)
        // KB-level: far below the hard limit, small enough for fast AI upload + Firestore doc.
        assertTrue(compressed!!.byteSize in 1 until 190_000)
        // Longest edge is capped at 896px so AI scanning stays fast.
        assertTrue(maxOf(compressed.width, compressed.height) <= 896)
    }

    @Test
    fun `base64 payload round-trips into a decodable jpeg`() {
        val compressed = ImageCompressor.compress(bigJpeg())!!
        val decoded = Base64.decode(compressed.base64, Base64.NO_WRAP)
        val roundTrip = BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
        assertNotNull(roundTrip)
        assertEquals(compressed.width, roundTrip.width)
        assertEquals(compressed.height, roundTrip.height)
    }

    @Test
    fun `small photo passes through without damage`() {
        val small = bigJpeg(width = 320, height = 240)
        val compressed = ImageCompressor.compress(small)
        assertNotNull(compressed)
        assertTrue(compressed!!.byteSize > 0)
    }

    @Test
    fun `garbage and empty bytes never crash`() {
        val bad = "not an image at all".toByteArray()
        // Real devices return null for undecodable bytes; Robolectric fabricates a 100x100
        // fallback bitmap. Either way the compressor must not throw.
        val result = ImageCompressor.compress(bad)
        if (result != null) {
            assertTrue(result.byteSize > 0 && result.base64.isNotBlank())
        }
        // Empty input is always rejected outright.
        assertTrue(ImageCompressor.compress(ByteArray(0)) == null)
    }
}
