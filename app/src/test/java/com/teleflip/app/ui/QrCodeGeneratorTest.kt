package com.teleflip.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QrCodeGeneratorTest {
    @Test
    fun testGenerateQrCodeBitmapWithValidText() {
        val testLink = "tg://login?token=AQAA_test_token_123"
        val bitmap = QrCodeGenerator.generateQrCodeBitmap(testLink, 256)

        assertNotNull("Bitmap should be generated for valid text", bitmap)
        assertEquals(256, bitmap?.width)
        assertEquals(256, bitmap?.height)
    }

    @Test
    fun testGenerateQrCodeBitmapWithBlankTextReturnsNull() {
        val bitmap = QrCodeGenerator.generateQrCodeBitmap("  ", 256)
        assertNull("Bitmap should be null when text is blank", bitmap)
    }

    @Test
    fun testGenerateQrCodeBitmapAsyncWithValidText() {
        runBlocking {
            val testLink = "tg://login?token=AQAA_test_token_123"
            val bitmap = QrCodeGenerator.generateQrCodeBitmapAsync(testLink, 256)

            assertNotNull("Bitmap should be generated asynchronously for valid text", bitmap)
            assertEquals(256, bitmap?.width)
            assertEquals(256, bitmap?.height)
        }
    }

    @Test
    fun testGenerateQrCodeBitmapAsyncWithBlankTextReturnsNull() {
        runBlocking {
            val bitmap = QrCodeGenerator.generateQrCodeBitmapAsync("  ", 256)
            assertNull("Bitmap should be null asynchronously when text is blank", bitmap)
        }
    }

    @Test
    fun testGenerateQrCodeBitmapDefaultUses256Rgb565AndPopulatesPixels() {
        val testLink = "https://t.me/teleflip_user"
        val bitmap = QrCodeGenerator.generateQrCodeBitmap(testLink)

        assertNotNull("Bitmap should be generated with default size", bitmap)
        val nonNullBitmap = bitmap!!
        assertEquals(256, nonNullBitmap.width)
        assertEquals(256, nonNullBitmap.height)
        assertEquals(Bitmap.Config.RGB_565, nonNullBitmap.config)
        assertEquals(131072, nonNullBitmap.allocationByteCount)

        var hasBlack = false
        var hasWhite = false
        for (y in 0 until nonNullBitmap.height step 4) {
            for (x in 0 until nonNullBitmap.width step 4) {
                when (nonNullBitmap.getPixel(x, y)) {
                    Color.BLACK -> hasBlack = true
                    Color.WHITE -> hasWhite = true
                }
            }
        }
        assertTrue("QR bitmap should contain black modules", hasBlack)
        assertTrue("QR bitmap should contain white quiet zone / modules", hasWhite)
    }

    @Test
    fun testGenerateQrCodeBitmapAsyncDefaultUses256Rgb565() {
        runBlocking {
            val testLink = "tg://login?token=AQAA_test_token_123"
            val bitmap = QrCodeGenerator.generateQrCodeBitmapAsync(testLink)

            assertNotNull("Bitmap should be generated asynchronously with default size", bitmap)
            val nonNullBitmap = bitmap!!
            assertEquals(256, nonNullBitmap.width)
            assertEquals(256, nonNullBitmap.height)
            assertEquals(Bitmap.Config.RGB_565, nonNullBitmap.config)
            assertEquals(131072, nonNullBitmap.allocationByteCount)
        }
    }
}
