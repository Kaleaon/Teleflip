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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import javax.imageio.ImageIO

/**
 * Robolectric (Gradle-only): the prepare step needs `android.graphics`.
 *
 * Dimensions are checked with the host JVM's ImageIO: Robolectric's
 * BitmapFactory shadow does not decode real JPEG bytes, so a real decode
 * of the prepared output is the honest check that the longest side
 * landed at or under 1024 px.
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
        val image = ImageIO.read(ByteArrayInputStream(prepared))
        assertNotNull(image)
        val longest = maxOf(image!!.width, image.height)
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
}
