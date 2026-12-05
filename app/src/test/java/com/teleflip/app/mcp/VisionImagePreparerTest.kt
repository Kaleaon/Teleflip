package com.teleflip.app.mcp

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream

/**
 * Robolectric (Gradle-only): the prepare step needs `android.graphics`.
 *
 * Dimensions are read from the JPEG SOF marker directly: Robolectric's
 * BitmapFactory shadow does not decode real JPEG bytes, so reading the
 * dimensions out of the prepared output is the honest check that the
 * longest side landed at or under 1024 px — and `javax.imageio` is not
 * on the Android unit-test classpath, so ImageIO cannot do the decoding.
 */
@RunWith(RobolectricTestRunner::class)
class VisionImagePreparerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testLargeBitmapDownscalesTo1024() {
        val bitmap = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
        val file = tempFolder.newFile("big.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val prepared = VisionImagePreparer.prepareImageBytes(file)
        assertNotNull(prepared)
        // JPEG magic bytes.
        assertEquals(0xFF, prepared!![0].toInt() and 0xFF)
        assertEquals(0xD8, prepared[1].toInt() and 0xFF)
        val dimensions = jpegDimensions(prepared)
        assertNotNull(dimensions)
        val longest = maxOf(dimensions!!.first, dimensions.second)
        assertTrue(longest <= VisionImagePreparer.MAX_IMAGE_DIMENSION)
        assertTrue(longest > VisionImagePreparer.MAX_IMAGE_DIMENSION / 2)
    }

    @Test
    fun testCorruptFileReturnsNull() {
        val file = tempFolder.newFile("corrupt.jpg")
        file.writeBytes("not an image".toByteArray())
        assertNull(VisionImagePreparer.prepareImageBytes(file))
    }

    @Test
    fun testMissingFileReturnsNull() {
        assertNull(VisionImagePreparer.prepareImageBytes(File(tempFolder.root, "nope.jpg")))
    }

    /** Read (width, height) from a JPEG's SOF marker, or null if absent. */
    private fun jpegDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 4) return null
        if (bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
        var pos = 2
        while (pos + 1 < bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) return null
            val marker = bytes[pos + 1].toInt() and 0xFF
            if (isStandaloneMarker(marker)) {
                // Standalone markers carry no length: SOI, TEM, RSTn.
                pos += 2
                continue
            }
            if (marker == 0xD9) return null // EOI before any SOF.
            if (pos + 3 >= bytes.size) return null
            val length = segmentLength(bytes, pos)
            if (length < 2 || pos + 2 + length > bytes.size) return null
            if (isSofMarker(marker)) {
                return readSofDimensions(bytes, pos, length)
            }
            pos += 2 + length
        }
        return null
    }

    /** Markers that carry no length field: SOI, TEM, RSTn. */
    private fun isStandaloneMarker(marker: Int): Boolean = marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7

    /** SOF0–SOF15 except DHT (0xC4), JPG (0xC8) and DAC (0xCC). */
    private fun isSofMarker(marker: Int): Boolean = marker in 0xC0..0xCF && marker !in setOf(0xC4, 0xC8, 0xCC)

    /** Two-byte big-endian segment length at [pos] + 2 (includes itself). */
    private fun segmentLength(
        bytes: ByteArray,
        pos: Int,
    ): Int = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)

    /** SOF payload: precision (1 byte), height (2), width (2). */
    private fun readSofDimensions(
        bytes: ByteArray,
        pos: Int,
        length: Int,
    ): Pair<Int, Int>? {
        if (length < 7) return null
        val height = ((bytes[pos + 5].toInt() and 0xFF) shl 8) or (bytes[pos + 6].toInt() and 0xFF)
        val width = ((bytes[pos + 7].toInt() and 0xFF) shl 8) or (bytes[pos + 8].toInt() and 0xFF)
        return width to height
    }
}
