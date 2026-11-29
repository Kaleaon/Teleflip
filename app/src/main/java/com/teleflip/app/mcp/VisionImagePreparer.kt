package com.teleflip.app.mcp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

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
        if (!hasImageMagic(file)) return null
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

    /**
     * Reject a missing file and non-image bytes before decoding. On-device
     * BitmapFactory already returns null for these, but Robolectric's
     * BitmapFactory shadow fabricates a bitmap for any input, so the null
     * contract would not hold under test without this guard. Only the
     * formats BitmapFactory decodes on this minSdk are accepted.
     */
    private fun hasImageMagic(file: File): Boolean {
        if (!file.isFile) return false
        val header = ByteArray(HEADER_BYTES)
        val read =
            try {
                FileInputStream(file).use { stream -> stream.read(header) }
            } catch (ignored: Exception) {
                return false
            }
        if (read < MIN_MAGIC_BYTES) return false
        val jpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()
        val png = header[0] == 0x89.toByte() && header[1] == 0x50.toByte()
        val gif = header[0] == 0x47.toByte() && header[1] == 0x49.toByte()
        val bmp = header[0] == 0x42.toByte() && header[1] == 0x4D.toByte()
        val webp = read >= HEADER_BYTES && isRiffWebP(header)
        return jpeg || png || gif || bmp || webp
    }

    private fun isRiffWebP(header: ByteArray): Boolean =
        header[0] == 0x52.toByte() &&
            header[1] == 0x49.toByte() &&
            header[2] == 0x46.toByte() &&
            header[3] == 0x46.toByte() &&
            header[8] == 0x57.toByte() &&
            header[9] == 0x45.toByte() &&
            header[10] == 0x42.toByte() &&
            header[11] == 0x50.toByte()

    private const val HEADER_BYTES = 12
    private const val MIN_MAGIC_BYTES = 2
}
