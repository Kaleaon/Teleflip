package com.teleflip.app.media

import android.app.Application
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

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
        val nv21 = buildNv21WithQr(expected, frameWidth = size, frameHeight = size, qrSize = size, offsetX = 0, offsetY = 0)

        val decoded = QrCodeScanner.decodeNv21(nv21, size, size)
        assertEquals(expected, decoded)
    }

    @Test
    fun decodeNv21CropsRectangularFramesToCenteredSquare() {
        val expected = "tg://login?token=CenteredCropToken_12345"
        val centeredFrame =
            buildNv21WithQr(
                text = expected,
                frameWidth = 640,
                frameHeight = 480,
                qrSize = 256,
                offsetX = (640 - 256) / 2,
                offsetY = (480 - 256) / 2,
            )
        assertEquals(expected, QrCodeScanner.decodeNv21(centeredFrame, 640, 480))

        // QR placed completely inside the left 80px margin outside the centered 480x480 square
        val outsideCropFrame =
            buildNv21WithQr(
                text = expected,
                frameWidth = 640,
                frameHeight = 480,
                qrSize = 72,
                offsetX = 4,
                offsetY = 200,
            )
        assertNull(QrCodeScanner.decodeNv21(outsideCropFrame, 640, 480))
    }

    @Test
    fun decodeNv21ReturnsNullForBlankOrInvalidBuffer() {
        val blank = ByteArray(100 * 100 * 3 / 2) { 255.toByte() }
        assertNull(QrCodeScanner.decodeNv21(blank, 100, 100))
        assertNull(QrCodeScanner.decodeNv21(ByteArray(10), 100, 100))
        assertNull(QrCodeScanner.decodeNv21(ByteArray(0), 0, 0))
    }

    @Test
    fun extractLuminancePlaneHandlesPaddedRowStride() {
        val width = 4
        val height = 3
        val rowStride = 6
        val raw =
            byteArrayOf(
                1, 2, 3, 4, 99, 99,
                5, 6, 7, 8, 99, 99,
                9, 10, 11, 12,
            )
        val image = mockYuvImage(width, height, raw, rowStride = rowStride, pixelStride = 1)
        val extracted = QrCodeScanner.extractLuminancePlane(image)
        assertNotNull(extracted)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), extracted)
    }

    @Test
    fun preferredRearCameraIdPrefersBackCameraOverFront() {
        val frontChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_FRONT, listOf(Size(640, 480)))
        val backChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_BACK, listOf(Size(640, 480)))
        val scanner = QrCodeScanner(context)
        scanner.cameraIdListProvider = { arrayOf("0", "1") }
        scanner.cameraCharacteristicsProvider = { id -> if (id == "0") frontChars else backChars }

        assertEquals("1", scanner.preferredRearCameraId())
    }

    @Test
    fun preferredRearCameraIdFallsBackToFirstCameraWhenNoBackCamera() {
        val frontChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_FRONT, listOf(Size(640, 480)))
        val scanner = QrCodeScanner(context)
        scanner.cameraIdListProvider = { arrayOf("0") }
        scanner.cameraCharacteristicsProvider = { frontChars }

        assertEquals("0", scanner.preferredRearCameraId())
    }

    @Test
    fun startScanningDeliversFalseWhenNoCamerasExist() {
        val scanner = QrCodeScanner(context)
        scanner.cameraIdListProvider = { emptyArray() }
        val started = startAndAwait(scanner, mockSurfaceHolder())
        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.cameraDevice)
    }

    @Test
    fun startScanningDeliversFalseWhenCameraOpenThrows() {
        val backChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_BACK, listOf(Size(640, 480)))
        val scanner = QrCodeScanner(context)
        scanner.cameraIdListProvider = { arrayOf("0") }
        scanner.cameraCharacteristicsProvider = { backChars }
        scanner.cameraOpener = { _, _, _ -> throw RuntimeException("Camera busy") }
        val started = startAndAwait(scanner, mockSurfaceHolder())
        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.cameraDevice)
    }

    @Test
    fun startAutoFocusAndStopRunCamera2HalOffMainThreadAndDeliverCallbacksOnMainLooper() {
        val mainThread = Looper.getMainLooper().thread
        val openThread = AtomicReference<Thread?>()
        val previewThread = AtomicReference<Thread?>()
        val focusThread = AtomicReference<Thread?>()
        val releaseThread = AtomicReference<Thread?>()
        val onStartedThread = AtomicReference<Thread?>()
        val focusLatch = CountDownLatch(1)
        val previewAfMode = AtomicReference<Int?>()
        val focusAfMode = AtomicReference<Int?>()

        val env = mockCamera2Environment(640, 480)
        doAnswer {
            releaseThread.set(Thread.currentThread())
            null
        }.`when`(env.device).close()

        val scanner =
            createScanner(env).apply {
                cameraOpener = { _, callback, _ ->
                    openThread.set(Thread.currentThread())
                    callback.onOpened(env.device)
                }
                repeatingRequestStarter = { _, _, _, afMode, _ ->
                    previewThread.set(Thread.currentThread())
                    previewAfMode.set(afMode)
                }
                autoFocusTriggerRunner = { _, _, _, afMode, _ ->
                    focusThread.set(Thread.currentThread())
                    focusAfMode.set(afMode)
                    focusLatch.countDown()
                }
            }

        val startLatch = CountDownLatch(1)
        val startedResult = AtomicBoolean(false)
        scanner.startScanning(
            holder = mockSurfaceHolder(),
            onQrDecoded = {},
            onInvalidQr = {},
            onStarted = { ok ->
                onStartedThread.set(Thread.currentThread())
                startedResult.set(ok)
                startLatch.countDown()
            },
        )
        awaitLatchAndIdleMain(startLatch)
        assertTrue(startedResult.get())
        assertEquals(mainThread, onStartedThread.get())
        assertNotEquals(mainThread, openThread.get())
        assertNotEquals(mainThread, previewThread.get())
        assertEquals(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE, previewAfMode.get())

        scanner.requestAutoFocus()
        assertTrue("Expected autofocus capture to run on worker", focusLatch.await(5, TimeUnit.SECONDS))
        assertNotEquals(mainThread, focusThread.get())
        assertEquals(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE, focusAfMode.get())

        stopAndAwait(scanner)
        assertNotNull(releaseThread.get())
        assertNotEquals(mainThread, releaseThread.get())
        assertFalse(scanner.isScanning())
        assertNull(scanner.cameraDevice)
        assertNull(scanner.captureSession)
        assertNull(scanner.imageReader)
        verify(env.session).close()
        verify(env.imageReader).close()
    }

    @Test
    fun stopScanningWhileCameraOpenInFlightReleasesCameraAndSuppressesOnStarted() {
        val env = mockCamera2Environment(640, 480)
        val openEntered = CountDownLatch(1)
        val openReleaseGate = CountDownLatch(1)
        val onStartedCalled = AtomicBoolean(false)

        val scanner =
            createScanner(env).apply {
                cameraOpener = { _, callback, _ ->
                    openEntered.countDown()
                    openReleaseGate.await(5, TimeUnit.SECONDS)
                    callback.onOpened(env.device)
                }
            }

        scanner.startScanning(
            holder = mockSurfaceHolder(),
            onQrDecoded = {},
            onInvalidQr = {},
            onStarted = { onStartedCalled.set(true) },
        )
        assertTrue("Expected CameraManager.openCamera to start on worker", openEntered.await(5, TimeUnit.SECONDS))

        val stopLatch = CountDownLatch(1)
        scanner.stopScanning { stopLatch.countDown() }
        openReleaseGate.countDown()
        awaitLatchAndIdleMain(stopLatch)

        verify(env.device).close()
        assertFalse("Stale onStarted callback must be suppressed", onStartedCalled.get())
        assertFalse(scanner.isScanning())
        assertNull(scanner.cameraDevice)
    }

    @Test
    fun yuvImageFramesAreThrottledClosedInFinallyAndIgnoredAfterStop() {
        val env = mockCamera2Environment(640, 480)
        val listenerCaptor = ArgumentCaptor.forClass(ImageReader.OnImageAvailableListener::class.java)
        val decodeLatch = CountDownLatch(1)
        val decodeCount = AtomicInteger(0)
        val nowMs = AtomicLong(1_000L)
        val capturedFormat = AtomicInteger(0)
        val capturedMaxImages = AtomicInteger(0)

        val scanner =
            createScanner(env).apply {
                imageReaderFactory = { _, _, format, maxImages ->
                    capturedFormat.set(format)
                    capturedMaxImages.set(maxImages)
                    env.imageReader
                }
                timeProvider = { nowMs.get() }
                frameDecoder = { _, _, _ ->
                    decodeCount.incrementAndGet()
                    decodeLatch.countDown()
                    null
                }
            }

        assertTrue(startAndAwait(scanner, mockSurfaceHolder()))
        assertEquals(ImageFormat.YUV_420_888, capturedFormat.get())
        assertEquals(2, capturedMaxImages.get())
        verify(env.imageReader).setOnImageAvailableListener(listenerCaptor.capture(), any())

        val listener = listenerCaptor.value
        val frame1 = mockYuvImage(640, 480, ByteArray(640 * 480) { 128.toByte() })
        val frame2 = mockYuvImage(640, 480, ByteArray(640 * 480) { 64.toByte() })
        val frame3 = mockYuvImage(640, 480, ByteArray(640 * 480) { 32.toByte() })
        `when`(env.imageReader.acquireLatestImage()).thenReturn(frame1, frame2, frame3)

        // Frame 1 at t=1000ms is decoded and closed
        listener.onImageAvailable(env.imageReader)
        assertTrue("Expected frame 1 decode", decodeLatch.await(5, TimeUnit.SECONDS))
        verify(frame1, times(1)).close()

        // Frame 2 at t=1050ms is throttled (<200ms) and still closed in finally
        nowMs.set(1_050L)
        listener.onImageAvailable(env.imageReader)
        verify(frame2, times(1)).close()
        assertEquals(1, decodeCount.get())

        // Frame 3 after stopScanning is ignored and closed
        stopAndAwait(scanner)
        nowMs.set(2_000L)
        listener.onImageAvailable(env.imageReader)
        verify(frame3, times(1)).close()
        assertEquals(1, decodeCount.get())
        verify(env.imageReader, times(1)).setOnImageAvailableListener(null, null)
    }

    @Test
    fun choosePreviewSizePrefersCloseTo640x480WithinCap() {
        val sizes = listOf(1920 to 1080, 1280 to 720, 640 to 480, 320 to 240)
        assertEquals(640 to 480, QrCodeScanner.choosePreviewSize(sizes))
        assertNull(QrCodeScanner.choosePreviewSize(emptyList()))
    }

    @Test
    fun startScanning_lateOnOpenedAfterTimeoutClosesCameraOnceWithoutStopScanning() {
        val env = mockCamera2Environment(640, 480)
        val capturedCallback = AtomicReference<CameraDevice.StateCallback?>()
        val scanner =
            createScanner(env).apply {
                cameraLifecycleHelper.callbackTimeoutMs = 25L
                cameraOpener = { _, callback, _ -> capturedCallback.set(callback) }
            }

        val started = startAndAwait(scanner, mockSurfaceHolder())

        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.cameraDevice)
        assertNotNull("Expected cameraOpener callback to be captured", capturedCallback.get())

        // Simulate late onOpened without QrScannerDialog ever calling stopScanning()
        capturedCallback.get()!!.onOpened(env.device)

        verify(env.device, times(1)).close()
        assertNull(scanner.cameraDevice)
    }

    @Test
    fun startScanning_lateOnConfiguredAfterTimeoutClosesCaptureSessionOnce() {
        val env = mockCamera2Environment(640, 480)
        val capturedCallback = AtomicReference<CameraCaptureSession.StateCallback?>()
        val scanner =
            createScanner(env).apply {
                cameraLifecycleHelper.callbackTimeoutMs = 25L
                captureSessionCreator = { _, _, callback, _ -> capturedCallback.set(callback) }
            }

        val started = startAndAwait(scanner, mockSurfaceHolder())

        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.captureSession)
        assertNull(scanner.cameraDevice)
        assertNotNull("Expected captureSessionCreator callback to be captured", capturedCallback.get())
        verify(env.device, times(1)).close()

        capturedCallback.get()!!.onConfigured(env.session)

        verify(env.session, times(1)).close()
        assertNull(scanner.captureSession)
    }

    private data class Camera2Env(
        val characteristics: CameraCharacteristics,
        val device: CameraDevice,
        val session: CameraCaptureSession,
        val imageReader: ImageReader,
    )

    private fun createScanner(env: Camera2Env): QrCodeScanner =
        QrCodeScanner(context).apply {
            cameraIdListProvider = { arrayOf("0") }
            cameraCharacteristicsProvider = { env.characteristics }
            cameraOpener = { _, callback, _ -> callback.onOpened(env.device) }
            captureSessionCreator = { _, _, callback, _ -> callback.onConfigured(env.session) }
            imageReaderFactory = { _, _, _, _ -> env.imageReader }
            repeatingRequestStarter = { _, _, _, _, _ -> }
            autoFocusTriggerRunner = { _, _, _, _, _ -> }
            cameraHandlerProvider = { mock(Handler::class.java) }
        }

    private fun mockCamera2Environment(
        previewWidth: Int,
        previewHeight: Int,
    ): Camera2Env {
        val characteristics =
            mockCharacteristics(
                CameraCharacteristics.LENS_FACING_BACK,
                listOf(Size(previewWidth, previewHeight)),
                intArrayOf(
                    CaptureRequest.CONTROL_AF_MODE_AUTO,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                ),
            )
        val device = mock(CameraDevice::class.java)
        val session = mock(CameraCaptureSession::class.java)
        val imageReader = mock(ImageReader::class.java)
        val readerSurface = mock(Surface::class.java)

        `when`(imageReader.surface).thenReturn(readerSurface)
        return Camera2Env(characteristics, device, session, imageReader)
    }

    private fun mockCharacteristics(
        lensFacing: Int,
        outputSizes: List<Size>,
        afModes: IntArray = intArrayOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE),
    ): CameraCharacteristics {
        val characteristics = mock(CameraCharacteristics::class.java)
        val streamMap = mock(StreamConfigurationMap::class.java)
        `when`(streamMap.getOutputSizes(ImageFormat.YUV_420_888)).thenReturn(outputSizes.toTypedArray())
        `when`(characteristics.get(CameraCharacteristics.LENS_FACING)).thenReturn(lensFacing)
        `when`(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streamMap)
        `when`(characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)).thenReturn(afModes)
        return characteristics
    }

    private fun mockSurfaceHolder(): SurfaceHolder {
        val holder = mock(SurfaceHolder::class.java)
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(true)
        `when`(holder.surface).thenReturn(surface)
        return holder
    }

    private fun mockYuvImage(
        width: Int,
        height: Int,
        yBytes: ByteArray,
        rowStride: Int = width,
        pixelStride: Int = 1,
    ): Image {
        val image = mock(Image::class.java)
        val yPlane = mock(Image.Plane::class.java)
        `when`(yPlane.buffer).thenReturn(ByteBuffer.wrap(yBytes))
        `when`(yPlane.rowStride).thenReturn(rowStride)
        `when`(yPlane.pixelStride).thenReturn(pixelStride)
        `when`(image.width).thenReturn(width)
        `when`(image.height).thenReturn(height)
        `when`(image.planes).thenReturn(arrayOf(yPlane))
        return image
    }

    private fun startAndAwait(
        scanner: QrCodeScanner,
        holder: SurfaceHolder,
    ): Boolean {
        val latch = CountDownLatch(1)
        val started = AtomicBoolean(false)
        scanner.startScanning(
            holder = holder,
            onQrDecoded = {},
            onInvalidQr = {},
            onStarted = { ok ->
                started.set(ok)
                latch.countDown()
            },
        )
        awaitLatchAndIdleMain(latch)
        return started.get()
    }

    private fun stopAndAwait(scanner: QrCodeScanner) {
        val latch = CountDownLatch(1)
        scanner.stopScanning { latch.countDown() }
        awaitLatchAndIdleMain(latch)
    }

    private fun awaitLatchAndIdleMain(latch: CountDownLatch) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            latch.await(10, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Timed out waiting for QrCodeScanner callback", 0L, latch.count)
    }

    private fun buildNv21WithQr(
        text: String,
        frameWidth: Int,
        frameHeight: Int,
        qrSize: Int,
        offsetX: Int,
        offsetY: Int,
    ): ByteArray {
        val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, qrSize, qrSize)
        val nv21 = ByteArray(frameWidth * frameHeight * 3 / 2) { 255.toByte() }
        for (y in 0 until qrSize) {
            val rowOffset = (offsetY + y) * frameWidth + offsetX
            for (x in 0 until qrSize) {
                nv21[rowOffset + x] = if (bitMatrix[x, y]) 0.toByte() else 255.toByte()
            }
        }
        for (i in (frameWidth * frameHeight) until nv21.size) {
            nv21[i] = 128.toByte()
        }
        return nv21
    }
}
