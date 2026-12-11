package com.example.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log

/**
 * Compresses a captured photo into a small KB-level JPEG so scanning stays FAST and
 * LIGHTWEIGHT: small payload to encode to Base64, small Firestore document, quick AI
 * vision upload. Pipeline: bounded decode (inSampleSize) -> scale to a max dimension
 * -> JPEG quality stepping until under the target size.
 */
object ImageCompressor {

    private const val TAG = "ImageCompressor"

    /** Longest edge kept after scaling — plenty for AI product recognition. */
    private const val MAX_DIMENSION = 896

    /** Target compressed payload (bytes). ~110KB keeps the Firestore doc far below the 1MB limit. */
    private const val TARGET_BYTES = 110_000

    /** Hard ceiling — anything above this is scaled down again regardless of quality. */
    private const val HARD_LIMIT_BYTES = 190_000

    private val qualitySteps = intArrayOf(62, 50, 40, 30, 22)

    data class CompressedImage(
        val jpegBytes: ByteArray,
        val base64: String,
        val width: Int,
        val height: Int,
        val byteSize: Int
    )

    fun compress(jpegBytes: ByteArray): CompressedImage? {
        return try {
            if (jpegBytes.isEmpty()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
                ?: return null

            val scaled = scaleToMaxDimension(decoded, MAX_DIMENSION)

            var out: ByteArray = ByteArray(0)
            var bitmap = scaled
            for (quality in qualitySteps) {
                out = renderJpeg(bitmap, quality)
                if (out.size <= TARGET_BYTES) break
            }

            // Still too big (very large sensor shots)? Halve the dimensions and try again.
            while (out.size > HARD_LIMIT_BYTES && bitmap.width > 320) {
                val half = scaleToMaxDimension(bitmap, (bitmap.width / 2).coerceAtLeast(320))
                if (half === bitmap && half.width == bitmap.width) break
                bitmap = half
                out = renderJpeg(bitmap, 40)
            }

            val base64 = Base64.encodeToString(out, Base64.NO_WRAP)
            CompressedImage(
                jpegBytes = out,
                base64 = base64,
                width = bitmap.width,
                height = bitmap.height,
                byteSize = out.size
            )
        } catch (t: Throwable) {
            Log.w(TAG, "compression failed", t)
            null
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= maxDim) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    private fun scaleToMaxDimension(source: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxDim) return source
        val ratio = maxDim.toFloat() / longest
        val w = (source.width * ratio).toInt().coerceAtLeast(1)
        val h = (source.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        if (scaled !== source) source.recycle()
        return scaled
    }

    private fun renderJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val stream = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        return stream.toByteArray()
    }
}
