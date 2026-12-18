package com.teleflip.app.media

import android.app.Application
import android.hardware.Camera
import android.view.SurfaceHolder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@Suppress("DEPRECATION")
@RunWith(AndroidJUnit4::class)
class QrCodeScannerTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun decodeNv21DecodesQrCodeGeneratedByZxing() {
        val expected = "tg://login?token=TeleFlipTestToken_987654"
        val size = 256
        val bitMatrix = QRCodeWriter().encode(expected, BarcodeFormat.QR_CODE, size, size)
        // Build NV21 buffer: Y plane (size * size) + interleaved VU plane (size * size / 2)
        val nv21 = ByteArray(size * size * 3 / 2)
        for (y in 0 until size) {
            val rowOffset = y * size
            for (x in 0 until size) {
                nv21[rowOffset + x] = if (bitMatrix[x, y]) 0.toByte() else 255.toByte()
            }
        }
        for (i in (size * size) until nv21.size) {
            nv21[i] = 128.toByte()
        }

        val decoded = QrCodeScanner.decodeNv21(nv21, size, size)
        assertEquals(expected, decoded)
    }

    @Test
    fun decodeNv21ReturnsNullForBlankOrInvalidBuffer() {
        val blank = ByteArray(100 * 100 * 3 / 2) { 255.toByte() }
        assertNull(QrCodeScanner.decodeNv21(blank, 100, 100))
        assertNull(QrCodeScanner.decodeNv21(ByteArray(10), 100, 100))
        assertNull(QrCodeScanner.decodeNv21(ByteArray(0), 0, 0))
    }

    @Test
    fun preferredRearCameraIdPrefersBackCameraOverFront() {
        val scanner = QrCodeScanner(context)
        scanner.cameraCountProvider = { 2 }
        scanner.cameraInfoProvider = { id, info ->
            info.facing =
                if (id == 0) {
                    Camera.CameraInfo.CAMERA_FACING_FRONT
                } else {
                    Camera.CameraInfo.CAMERA_FACING_BACK
                }
        }
        assertEquals(1, scanner.preferredRearCameraId())
    }

    @Test
    fun startScanningReturnsFalseWhenNoCamerasExist() {
        val scanner = QrCodeScanner(context)
        scanner.cameraCountProvider = { 0 }
        val holder = mock(SurfaceHolder::class.java)
        assertFalse(scanner.startScanning(holder, onQrDecoded = {}, onInvalidQr = {}))
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun startScanningReturnsFalseWhenCameraOpenThrows() {
        val scanner = QrCodeScanner(context)
        scanner.cameraCountProvider = { 1 }
        scanner.cameraInfoProvider = { _, info -> info.facing = Camera.CameraInfo.CAMERA_FACING_BACK }
        scanner.cameraOpener = { throw RuntimeException("Camera busy") }
        val holder = mock(SurfaceHolder::class.java)
        assertFalse(scanner.startScanning(holder, onQrDecoded = {}, onInvalidQr = {}))
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun choosePreviewSizePrefersCloseTo640x480WithinCap() {
        val sizes = listOf(1920 to 1080, 1280 to 720, 640 to 480, 320 to 240)
        assertEquals(640 to 480, QrCodeScanner.choosePreviewSize(sizes))
        assertNull(QrCodeScanner.choosePreviewSize(emptyList()))
    }
}
