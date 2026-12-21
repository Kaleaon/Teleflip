package com.teleflip.app.media

import android.app.Application
import android.graphics.ImageFormat
import android.hardware.Camera
import android.os.Looper
import android.view.SurfaceHolder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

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
    fun startScanningDeliversFalseWhenNoCamerasExist() {
        val scanner = QrCodeScanner(context)
        scanner.cameraCountProvider = { 0 }
        val started = startAndAwait(scanner, mock(SurfaceHolder::class.java))
        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun startScanningDeliversFalseWhenCameraOpenThrows() {
        val scanner = QrCodeScanner(context)
        scanner.cameraCountProvider = { 1 }
        scanner.cameraInfoProvider = { _, info -> info.facing = Camera.CameraInfo.CAMERA_FACING_BACK }
        scanner.cameraOpener = { throw RuntimeException("Camera busy") }
        val started = startAndAwait(scanner, mock(SurfaceHolder::class.java))
        assertFalse(started)
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun startAutoFocusAndStopRunCameraHalOffMainThreadAndDeliverCallbacksOnMainLooper() {
        val mainThread = Looper.getMainLooper().thread
        val openThread = AtomicReference<Thread?>()
        val previewThread = AtomicReference<Thread?>()
        val focusThread = AtomicReference<Thread?>()
        val releaseThread = AtomicReference<Thread?>()
        val onStartedThread = AtomicReference<Thread?>()
        val focusLatch = CountDownLatch(1)

        val mockCamera = mockCameraWithPreviewSize(640, 480)
        doAnswer {
            previewThread.set(Thread.currentThread())
            null
        }.`when`(mockCamera).startPreview()
        doAnswer {
            focusThread.set(Thread.currentThread())
            focusLatch.countDown()
            null
        }.`when`(mockCamera).autoFocus(any())
        doAnswer {
            releaseThread.set(Thread.currentThread())
            null
        }.`when`(mockCamera).release()

        val scanner =
            createScanner(mockCamera).apply {
                cameraOpener = {
                    openThread.set(Thread.currentThread())
                    mockCamera
                }
            }

        val startLatch = CountDownLatch(1)
        val startedResult = AtomicBoolean(false)
        scanner.startScanning(
            holder = mock(SurfaceHolder::class.java),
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

        scanner.requestAutoFocus()
        assertTrue("Expected autoFocus to run on worker", focusLatch.await(5, TimeUnit.SECONDS))
        assertNotEquals(mainThread, focusThread.get())

        stopAndAwait(scanner)
        assertNotNull(releaseThread.get())
        assertNotEquals(mainThread, releaseThread.get())
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun stopScanningWhileCameraOpenInFlightReleasesCameraAndSuppressesOnStarted() {
        val mockCamera = mockCameraWithPreviewSize(640, 480)
        val openEntered = CountDownLatch(1)
        val openReleaseGate = CountDownLatch(1)
        val onStartedCalled = AtomicBoolean(false)

        val scanner =
            createScanner(mockCamera).apply {
                cameraOpener = {
                    openEntered.countDown()
                    openReleaseGate.await(5, TimeUnit.SECONDS)
                    mockCamera
                }
            }

        scanner.startScanning(
            holder = mock(SurfaceHolder::class.java),
            onQrDecoded = {},
            onInvalidQr = {},
            onStarted = { onStartedCalled.set(true) },
        )
        assertTrue("Expected Camera.open to start on worker", openEntered.await(5, TimeUnit.SECONDS))

        val stopLatch = CountDownLatch(1)
        scanner.stopScanning { stopLatch.countDown() }
        openReleaseGate.countDown()
        awaitLatchAndIdleMain(stopLatch)

        verify(mockCamera).release()
        assertFalse("Stale onStarted callback must be suppressed", onStartedCalled.get())
        assertFalse(scanner.isScanning())
        assertNull(scanner.camera)
    }

    @Test
    fun previewBuffersArePreallocatedReusedWithoutCopyingAndNotReturnedAfterStop() {
        val mockCamera = mockCameraWithPreviewSize(640, 480)
        val callbackCaptor = ArgumentCaptor.forClass(Camera.PreviewCallback::class.java)
        // Returned from both this thread (throttled) and the decode worker.
        val addedBuffers = Collections.synchronizedList(mutableListOf<ByteArray>())
        val bufferReturnedLatch = CountDownLatch(1)
        val decodeCount = AtomicInteger(0)
        val decodedBufferRef = AtomicReference<ByteArray?>()
        val nowMs = AtomicLong(1_000L)

        doAnswer { inv ->
            val buf = inv.getArgument<ByteArray>(0)
            addedBuffers.add(buf)
            if (addedBuffers.size == 4) {
                bufferReturnedLatch.countDown()
            }
            null
        }.`when`(mockCamera).addCallbackBuffer(any())

        val scanner =
            createScanner(mockCamera).apply {
                timeProvider = { nowMs.get() }
                frameDecoder = { data, _, _ ->
                    decodedBufferRef.set(data)
                    decodeCount.incrementAndGet()
                    null
                }
            }

        assertTrue(startAndAwait(scanner, mock(SurfaceHolder::class.java)))
        verify(mockCamera).setPreviewCallbackWithBuffer(callbackCaptor.capture())
        val expectedSize = QrCodeScanner.calculatePreviewBufferSize(640, 480, ImageFormat.NV21)
        assertEquals(640 * 480 * 3 / 2, expectedSize)
        assertEquals(2, addedBuffers.size)
        assertEquals(expectedSize, addedBuffers[0].size)
        assertEquals(expectedSize, addedBuffers[1].size)

        val previewCallback = callbackCaptor.value
        val firstBuffer = addedBuffers[0]
        val secondBuffer = addedBuffers[1]

        // Frame 1 at t=1000ms is decoded in-place (no copy) and returned in finally
        previewCallback.onPreviewFrame(firstBuffer, mockCamera)
        // Frame 2 at t=1050ms is throttled and immediately returned to the camera
        nowMs.set(1_050L)
        previewCallback.onPreviewFrame(secondBuffer, mockCamera)
        assertTrue("Expected both throttled and decoded buffers to be returned", bufferReturnedLatch.await(5, TimeUnit.SECONDS))

        assertEquals(1, decodeCount.get())
        assertSame("Decoded frame must reuse callback buffer without copyOf()", firstBuffer, decodedBufferRef.get())
        // Return order races: the throttled frame returns synchronously on
        // this thread, the decoded frame from the decode worker, so either
        // buffer may land at index 2. Assert the returned pair as a set.
        val returnedBuffers = listOf(addedBuffers[2], addedBuffers[3])
        assertTrue("First buffer must be returned", returnedBuffers.any { it === firstBuffer })
        assertTrue("Second buffer must be returned", returnedBuffers.any { it === secondBuffer })

        stopAndAwait(scanner)
        val countBeforePostStopFrame = addedBuffers.size
        previewCallback.onPreviewFrame(firstBuffer, mockCamera)
        assertEquals("Post-stop frame must not call addCallbackBuffer", countBeforePostStopFrame, addedBuffers.size)
        verify(mockCamera, times(1)).setPreviewCallbackWithBuffer(null)
    }

    @Test
    fun choosePreviewSizePrefersCloseTo640x480WithinCap() {
        val sizes = listOf(1920 to 1080, 1280 to 720, 640 to 480, 320 to 240)
        assertEquals(640 to 480, QrCodeScanner.choosePreviewSize(sizes))
        assertNull(QrCodeScanner.choosePreviewSize(emptyList()))
    }

    private fun createScanner(mockCamera: Camera): QrCodeScanner =
        QrCodeScanner(context).apply {
            cameraCountProvider = { 1 }
            cameraInfoProvider = { _, info ->
                info.facing = Camera.CameraInfo.CAMERA_FACING_BACK
                info.orientation = 90
            }
            cameraOpener = { mockCamera }
        }

    private fun mockCameraWithPreviewSize(
        previewWidth: Int,
        previewHeight: Int,
    ): Camera {
        val mockCamera = mock(Camera::class.java)
        val mockParams = mock(Camera.Parameters::class.java)
        val size =
            mock(Camera.Size::class.java).apply {
                width = previewWidth
                height = previewHeight
            }
        `when`(mockParams.supportedPreviewFormats).thenReturn(listOf(ImageFormat.NV21))
        `when`(mockParams.supportedPreviewSizes).thenReturn(listOf(size))
        `when`(mockParams.previewSize).thenReturn(size)
        `when`(mockParams.previewFormat).thenReturn(ImageFormat.NV21)
        `when`(mockCamera.parameters).thenReturn(mockParams)
        return mockCamera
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
