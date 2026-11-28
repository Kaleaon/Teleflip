package com.teleflip.app.mcp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Downscale a local image file to a small JPEG for upload (Phase 5c).
 *
 * Longest side ≤ [MAX_IMAGE_DIMENSION] px, JPEG quality 85. Returns null
 * when the file cannot be decoded. Android `BitmapFactory` — test under
 * Robolectric, not plain-JUnit. A corrupt file or an out-of-memory decode
 * must never crash the caller: both are caught and reported as null.
 */
object VisionImagePreparer {
    const val MAX_IMAGE_DIMENSION = 1024
    const val JPEG_QUALITY = 85

    fun prepareImageBytes(file: File): ByteArray? {
        return try {
            val bounds =
                BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null
            var sampleSize = 1
            while (longest / sampleSize > MAX_IMAGE_DIMENSION) sampleSize *= 2
            val options =
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
            try {
                ByteArrayOutputStream().use { stream ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) return null
                    stream.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        } catch (ignored: OutOfMemoryError) {
            null
        } catch (ignored: Exception) {
            null
        }
    }
}
