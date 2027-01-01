// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import com.teleflip.app.IdleTimeoutExecutors
import com.teleflip.app.storage.VoiceRecordingCachePruner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class MediaThreadLifecycleTest {
    @Before
    fun setUp() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @After
    fun tearDown() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @Test
    fun voiceRecorderSharedWorkerConfiguresIdleCoreTimeout() {
        val recorder = VoiceRecorder(mock(Context::class.java))
        val executor = recorder.workerExecutor as? ThreadPoolExecutor
        assertNotNull("VoiceRecorder.workerExecutor must be a ThreadPoolExecutor", executor)
        assertTrue("VoiceRecorder worker must allow core thread timeout", executor!!.allowsCoreThreadTimeOut())
        assertEquals(1, executor.corePoolSize)
        assertEquals(1, executor.maximumPoolSize)
        assertEquals(IdleTimeoutExecutors.DEFAULT_KEEP_ALIVE_SECONDS, executor.getKeepAliveTime(TimeUnit.SECONDS))

        val observedThread = AtomicReference<Thread>()
        executor.submit { observedThread.set(Thread.currentThread()) }.get(2, TimeUnit.SECONDS)
        assertEquals("VoiceRecorderWorker", observedThread.get().name)
        assertTrue(observedThread.get().isDaemon)
    }

    @Test
    fun pcmRecorderSharedWorkerConfiguresIdleCoreTimeout() {
        val recorder = PcmRecorder(mock(Context::class.java))
        val executor = recorder.workerExecutor as? ThreadPoolExecutor
        assertNotNull("PcmRecorder.workerExecutor must be a ThreadPoolExecutor", executor)
        assertTrue("PcmRecorder worker must allow core thread timeout", executor!!.allowsCoreThreadTimeOut())
        assertEquals(1, executor.corePoolSize)
        assertEquals(1, executor.maximumPoolSize)
        assertEquals(IdleTimeoutExecutors.DEFAULT_KEEP_ALIVE_SECONDS, executor.getKeepAliveTime(TimeUnit.SECONDS))

        val observedThread = AtomicReference<Thread>()
        executor.submit { observedThread.set(Thread.currentThread()) }.get(2, TimeUnit.SECONDS)
        assertEquals("PcmRecorderWorker", observedThread.get().name)
        assertTrue(observedThread.get().isDaemon)
    }

    @Test
    fun voiceRecorderWorkerExitsWhenIdleAndRespawnsOnNextRecording() {
        val tempDir = Files.createTempDirectory("voice_idle_reclaim").toFile()
        val shortIdleExecutor = IdleTimeoutExecutors.newSingleThreadExecutor("VoiceRecorderWorker", 50L, TimeUnit.MILLISECONDS)
        try {
            val workerThreadRef = AtomicReference<Thread>()
            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    workerExecutor = shortIdleExecutor
                    outputDirProvider = {
                        workerThreadRef.set(Thread.currentThread())
                        tempDir
                    }
                    mediaRecorderFactory = { mockWritingMediaRecorder() }
                }

            runVoiceRecordCycle(recorder)
            val firstThread = workerThreadRef.get()
            assertNotNull(firstThread)
            assertEquals("VoiceRecorderWorker", firstThread.name)
            assertTrue(firstThread.isDaemon)

            waitUntil(2_000L) { !firstThread.isAlive && shortIdleExecutor.poolSize == 0 }
            assertFalse("Idle VoiceRecorderWorker thread must exit after timeout", firstThread.isAlive)
            assertEquals(0, shortIdleExecutor.poolSize)

            runVoiceRecordCycle(recorder)
            val secondThread = workerThreadRef.get()
            assertNotSame("New recording after idle expiry must spawn a fresh worker thread", firstThread, secondThread)
            assertEquals("VoiceRecorderWorker", secondThread.name)
            assertTrue(secondThread.isDaemon)
        } finally {
            shortIdleExecutor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pcmRecorderWorkerExitsWhenIdleAndRespawnsOnNextRecording() {
        val tempDir = Files.createTempDirectory("pcm_idle_reclaim").toFile()
        val shortIdleExecutor = IdleTimeoutExecutors.newSingleThreadExecutor("PcmRecorderWorker", 50L, TimeUnit.MILLISECONDS)
        try {
            val workerThreadRef = AtomicReference<Thread>()
            val recorder =
                PcmRecorder(mock(Context::class.java)).apply {
                    workerExecutor = shortIdleExecutor
                    minBufferSizeProvider = { 4096 }
                    outputDirProvider = {
                        workerThreadRef.set(Thread.currentThread())
                        tempDir
                    }
                    audioRecordFactory = { mockWritingAudioRecord() }
                }

            runPcmRecordCycle(recorder)
            val firstThread = workerThreadRef.get()
            assertNotNull(firstThread)
            assertEquals("PcmRecorderWorker", firstThread.name)
            assertTrue(firstThread.isDaemon)

            waitUntil(2_000L) { !firstThread.isAlive && shortIdleExecutor.poolSize == 0 }
            assertFalse("Idle PcmRecorderWorker thread must exit after timeout", firstThread.isAlive)
            assertEquals(0, shortIdleExecutor.poolSize)

            runPcmRecordCycle(recorder)
            val secondThread = workerThreadRef.get()
            assertNotSame("New PCM recording after idle expiry must spawn a fresh worker thread", firstThread, secondThread)
            assertEquals("PcmRecorderWorker", secondThread.name)
            assertTrue(secondThread.isDaemon)
        } finally {
            shortIdleExecutor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cameraClassesDoNotRetainCompanionSharedCameraHandlerSingletons() {
        val qrCompanionFields = QrCodeScanner::class.java.declaredFields.map { it.name }
        val videoCompanionFields = VideoNoteRecorder::class.java.declaredFields.map { it.name }
        assertFalse("QrCodeScanner must not hold sharedCameraHandler singleton", qrCompanionFields.any { it.contains("sharedCameraHandler") })
        assertFalse(
            "VideoNoteRecorder must not hold sharedCameraHandler singleton",
            videoCompanionFields.any { it.contains("sharedCameraHandler") },
        )
    }

    @Test
    fun qrCodeScannerQuitsSessionHandlerThreadOnStopAndCreatesFreshThreadOnRetry() {
        val env = mockQrCameraEnv()
        val capturedHandler = AtomicReference<Handler?>()
        val scanner =
            createRealThreadQrScanner(env).apply {
                cameraOpener = { _, callback, handler ->
                    capturedHandler.set(handler)
                    callback.onOpened(env.device)
                }
            }

        assertTrue(startQrAndAwait(scanner))
        val firstThread = scanner.cameraThread
        assertNotNull("Expected session HandlerThread to start", firstThread)
        assertEquals("QrCodeScannerCamera", firstThread!!.name)
        assertTrue(firstThread.isDaemon)
        assertTrue(firstThread.isAlive)
        assertEquals(firstThread.looper, capturedHandler.get()?.looper)

        stopQrAndAwait(scanner)
        assertNull(scanner.cameraThread)
        waitUntil(2_000L) { !firstThread.isAlive }
        assertFalse("QrCodeScannerCamera thread must exit after stopScanning", firstThread.isAlive)
        assertNoLiveThreadsNamed("QrCodeScannerCamera")

        assertTrue(startQrAndAwait(scanner))
        val secondThread = scanner.cameraThread
        assertNotNull("Expected retry session to create a fresh HandlerThread", secondThread)
        assertNotSame(firstThread, secondThread)
        assertTrue(secondThread!!.isAlive)

        stopQrAndAwait(scanner)
        waitUntil(2_000L) { !secondThread.isAlive }
        assertFalse("Retry QrCodeScannerCamera thread must exit after stopScanning", secondThread.isAlive)
        assertNoLiveThreadsNamed("QrCodeScannerCamera")
    }

    @Test
    fun qrCodeScannerQuitsSessionHandlerThreadOnCancelAndSetupFailures() {
        val env = mockQrCameraEnv()
        val openEntered = CountDownLatch(1)
        val openRelease = CountDownLatch(1)
        val cancelScanner =
            createRealThreadQrScanner(env).apply {
                cameraOpener = { _, callback, _ ->
                    openEntered.countDown()
                    openRelease.await(5, TimeUnit.SECONDS)
                    callback.onOpened(env.device)
                }
            }
        cancelScanner.startScanning(mockSurfaceHolder(), {}, {}, {})
        assertTrue(openEntered.await(5, TimeUnit.SECONDS))
        val cancelThread = cancelScanner.cameraThread
        assertNotNull(cancelThread)
        val stopLatch = CountDownLatch(1)
        cancelScanner.stopScanning { stopLatch.countDown() }
        openRelease.countDown()
        awaitLatchAndIdleMain(stopLatch)
        assertNull(cancelScanner.cameraThread)
        waitUntil(2_000L) { !cancelThread!!.isAlive }
        assertFalse("QrCodeScannerCamera thread must exit on mid-open cancel", cancelThread!!.isAlive)

        val openFailThreadRef = AtomicReference<HandlerThread?>()
        val openFailScanner =
            createRealThreadQrScanner(env).apply {
                cameraOpener = { _, _, _ ->
                    openFailThreadRef.set(cameraThread)
                    throw RuntimeException("camera busy")
                }
            }
        assertFalse(startQrAndAwait(openFailScanner))
        assertNull(openFailScanner.cameraThread)
        val openFailThread = openFailThreadRef.get()
        assertNotNull(openFailThread)
        waitUntil(2_000L) { !openFailThread!!.isAlive }
        assertFalse("QrCodeScannerCamera thread must exit on camera open failure", openFailThread!!.isAlive)

        val sessionFailThreadRef = AtomicReference<HandlerThread?>()
        val sessionFailScanner =
            createRealThreadQrScanner(env).apply {
                captureSessionCreator = { _, _, callback, _ ->
                    sessionFailThreadRef.set(cameraThread)
                    callback.onConfigureFailed(env.session)
                }
            }
        assertFalse(startQrAndAwait(sessionFailScanner))
        assertNull(sessionFailScanner.cameraThread)
        val sessionFailThread = sessionFailThreadRef.get()
        assertNotNull(sessionFailThread)
        waitUntil(2_000L) { !sessionFailThread!!.isAlive }
        assertFalse("QrCodeScannerCamera thread must exit on capture-session failure", sessionFailThread!!.isAlive)
        assertNoLiveThreadsNamed("QrCodeScannerCamera")
    }

    @Test
    fun videoNoteRecorderQuitsSessionHandlerThreadOnStopAndCreatesFreshThreadOnRetry() {
        val tempDir = Files.createTempDirectory("videonote_thread_lifecycle").toFile()
        try {
            val env = mockVideoCameraEnv()
            val capturedHandler = AtomicReference<Handler?>()
            val recorder =
                createRealThreadVideoRecorder(env, tempDir).apply {
                    cameraOpener = { _, callback, handler ->
                        capturedHandler.set(handler)
                        callback.onOpened(env.device)
                    }
                }

            assertTrue(startVideoAndAwait(recorder))
            val firstThread = recorder.cameraThread
            assertNotNull("Expected VideoNoteRecorder session HandlerThread to start", firstThread)
            assertEquals("VideoNoteRecorderCamera", firstThread!!.name)
            assertTrue(firstThread.isDaemon)
            assertTrue(firstThread.isAlive)
            assertEquals(firstThread.looper, capturedHandler.get()?.looper)

            stopVideoAndAwait(recorder)
            assertNull(recorder.cameraThread)
            waitUntil(2_000L) { !firstThread.isAlive }
            assertFalse("VideoNoteRecorderCamera thread must exit after stopRecording", firstThread.isAlive)
            assertNoLiveThreadsNamed("VideoNoteRecorderCamera")

            assertTrue(startVideoAndAwait(recorder))
            val secondThread = recorder.cameraThread
            assertNotNull("Expected retry session to create a fresh HandlerThread", secondThread)
            assertNotSame(firstThread, secondThread)
            assertTrue(secondThread!!.isAlive)

            cancelVideoAndAwait(recorder)
            waitUntil(2_000L) { !secondThread.isAlive }
            assertFalse("Retry VideoNoteRecorderCamera thread must exit after cancelRecording", secondThread.isAlive)
            assertNoLiveThreadsNamed("VideoNoteRecorderCamera")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun videoNoteRecorderQuitsSessionHandlerThreadOnCancelAndSetupFailures() {
        val tempDir = Files.createTempDirectory("videonote_thread_fail").toFile()
        try {
            val env = mockVideoCameraEnv()
            val openEntered = CountDownLatch(1)
            val openRelease = CountDownLatch(1)
            val startLatch = CountDownLatch(1)
            val cancelRecorder =
                createRealThreadVideoRecorder(env, tempDir).apply {
                    cameraOpener = { _, callback, _ ->
                        openEntered.countDown()
                        openRelease.await(5, TimeUnit.SECONDS)
                        callback.onOpened(env.device)
                    }
                }
            cancelRecorder.startRecording(mock(Surface::class.java), {}, {}, { startLatch.countDown() })
            assertTrue(openEntered.await(5, TimeUnit.SECONDS))
            val cancelThread = cancelRecorder.cameraThread
            assertNotNull(cancelThread)
            val cancelLatch = CountDownLatch(1)
            cancelRecorder.cancelRecording { cancelLatch.countDown() }
            openRelease.countDown()
            awaitLatchAndIdleMain(startLatch)
            awaitLatchAndIdleMain(cancelLatch)
            assertNull(cancelRecorder.cameraThread)
            waitUntil(2_000L) { !cancelThread!!.isAlive }
            assertFalse("VideoNoteRecorderCamera thread must exit on mid-open cancel", cancelThread!!.isAlive)

            val openFailThreadRef = AtomicReference<HandlerThread?>()
            val openFailRecorder =
                createRealThreadVideoRecorder(env, tempDir).apply {
                    cameraOpener = { _, _, _ ->
                        openFailThreadRef.set(cameraThread)
                        throw RuntimeException("camera busy")
                    }
                }
            assertFalse(startVideoAndAwait(openFailRecorder))
            assertNull(openFailRecorder.cameraThread)
            val openFailThread = openFailThreadRef.get()
            assertNotNull(openFailThread)
            waitUntil(2_000L) { !openFailThread!!.isAlive }
            assertFalse("VideoNoteRecorderCamera thread must exit on camera open failure", openFailThread!!.isAlive)

            val sessionFailThreadRef = AtomicReference<HandlerThread?>()
            val sessionFailRecorder =
                createRealThreadVideoRecorder(env, tempDir).apply {
                    captureSessionCreator = { _, _, callback, _ ->
                        sessionFailThreadRef.set(cameraThread)
                        callback.onConfigureFailed(env.session)
                    }
                }
            assertFalse(startVideoAndAwait(sessionFailRecorder))
            assertNull(sessionFailRecorder.cameraThread)
            val sessionFailThread = sessionFailThreadRef.get()
            assertNotNull(sessionFailThread)
            waitUntil(2_000L) { !sessionFailThread!!.isAlive }
            assertFalse("VideoNoteRecorderCamera thread must exit on capture-session failure", sessionFailThread!!.isAlive)
            assertNoLiveThreadsNamed("VideoNoteRecorderCamera")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private data class QrCameraEnv(
        val characteristics: CameraCharacteristics,
        val device: CameraDevice,
        val session: CameraCaptureSession,
        val imageReader: ImageReader,
    )

    private data class VideoCameraEnv(
        val characteristics: CameraCharacteristics,
        val device: CameraDevice,
        val session: CameraCaptureSession,
        val recorderSurface: Surface,
    )

    private fun mockQrCameraEnv(): QrCameraEnv {
        val characteristics = mock(CameraCharacteristics::class.java)
        val streamMap = mock(StreamConfigurationMap::class.java)
        `when`(streamMap.getOutputSizes(ImageFormat.YUV_420_888)).thenReturn(arrayOf(Size(640, 480)))
        `when`(characteristics.get(CameraCharacteristics.LENS_FACING)).thenReturn(CameraCharacteristics.LENS_FACING_BACK)
        `when`(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streamMap)
        `when`(characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
            .thenReturn(intArrayOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE))
        val imageReader = mock(ImageReader::class.java)
        `when`(imageReader.surface).thenReturn(mock(Surface::class.java))
        return QrCameraEnv(
            characteristics = characteristics,
            device = mock(CameraDevice::class.java),
            session = mock(CameraCaptureSession::class.java),
            imageReader = imageReader,
        )
    }

    private fun mockVideoCameraEnv(): VideoCameraEnv {
        val characteristics = mock(CameraCharacteristics::class.java)
        val streamMap = mock(StreamConfigurationMap::class.java)
        `when`(streamMap.getOutputSizes(MediaRecorder::class.java)).thenReturn(arrayOf(Size(384, 384)))
        `when`(characteristics.get(CameraCharacteristics.LENS_FACING)).thenReturn(CameraCharacteristics.LENS_FACING_FRONT)
        `when`(characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION)).thenReturn(270)
        `when`(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streamMap)
        return VideoCameraEnv(
            characteristics = characteristics,
            device = mock(CameraDevice::class.java),
            session = mock(CameraCaptureSession::class.java),
            recorderSurface = mock(Surface::class.java),
        )
    }

    private fun createRealThreadQrScanner(env: QrCameraEnv): QrCodeScanner =
        QrCodeScanner(mock(Context::class.java)).apply {
            cameraIdListProvider = { arrayOf("0") }
            cameraCharacteristicsProvider = { env.characteristics }
            cameraOpener = { _, callback, _ -> callback.onOpened(env.device) }
            captureSessionCreator = { _, _, callback, _ -> callback.onConfigured(env.session) }
            imageReaderFactory = { _, _, _, _ -> env.imageReader }
            repeatingRequestStarter = { _, _, _, _, _ -> }
            autoFocusTriggerRunner = { _, _, _, _, _ -> }
        }

    private fun createRealThreadVideoRecorder(
        env: VideoCameraEnv,
        outputDir: File,
    ): VideoNoteRecorder =
        VideoNoteRecorder(mock(Context::class.java)).apply {
            cameraIdListProvider = { arrayOf("0") }
            cameraCharacteristicsProvider = { env.characteristics }
            cameraOpener = { _, callback, _ -> callback.onOpened(env.device) }
            captureSessionCreator = { _, _, callback, _ -> callback.onConfigured(env.session) }
            recordRequestStarter = { _, _, _, _ -> }
            mediaRecorderFactory = { mockWritingMediaRecorder(env.recorderSurface) }
            outputDirProvider = { outputDir }
        }

    private fun mockWritingMediaRecorder(surface: Surface? = null): MediaRecorder =
        mock(MediaRecorder::class.java).apply {
            if (surface != null) {
                `when`(this.surface).thenReturn(surface)
            }
            doAnswer { invocation ->
                File(invocation.getArgument<String>(0)).writeBytes(ByteArray(1024) { 1 })
                null
            }.`when`(this).setOutputFile(anyString())
        }

    private fun mockWritingAudioRecord(): AudioRecord {
        val reads = AtomicInteger(0)
        return mock(AudioRecord::class.java).apply {
            `when`(state).thenReturn(AudioRecord.STATE_INITIALIZED)
            doAnswer { invocation ->
                val buf = invocation.getArgument<ByteArray>(0)
                if (reads.incrementAndGet() == 1) {
                    buf[0] = 0x11
                    buf[1] = 0x22
                    2
                } else {
                    -1
                }
            }.`when`(this).read(any(ByteArray::class.java), anyInt(), anyInt())
        }
    }

    private fun mockSurfaceHolder(): SurfaceHolder {
        val holder = mock(SurfaceHolder::class.java)
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(true)
        `when`(holder.surface).thenReturn(surface)
        return holder
    }

    private fun runVoiceRecordCycle(recorder: VoiceRecorder) {
        val startLatch = CountDownLatch(1)
        val started = AtomicBoolean(false)
        recorder.startRecording(
            onTick = {},
            onStarted = { ok ->
                started.set(ok)
                startLatch.countDown()
            },
        )
        awaitLatchAndIdleMain(startLatch)
        assertTrue(started.get())

        val stopLatch = CountDownLatch(1)
        recorder.stopRecording { stopLatch.countDown() }
        awaitLatchAndIdleMain(stopLatch)
    }

    private fun runPcmRecordCycle(recorder: PcmRecorder) {
        val startLatch = CountDownLatch(1)
        val started = AtomicBoolean(false)
        recorder.startRecording(
            onTick = {},
            onStarted = { ok ->
                started.set(ok)
                startLatch.countDown()
            },
        )
        awaitLatchAndIdleMain(startLatch)
        assertTrue(started.get())

        val stopLatch = CountDownLatch(1)
        recorder.stopRecording { stopLatch.countDown() }
        awaitLatchAndIdleMain(stopLatch)
    }

    private fun startQrAndAwait(scanner: QrCodeScanner): Boolean {
        val latch = CountDownLatch(1)
        val started = AtomicBoolean(false)
        scanner.startScanning(
            holder = mockSurfaceHolder(),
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

    private fun stopQrAndAwait(scanner: QrCodeScanner) {
        val latch = CountDownLatch(1)
        scanner.stopScanning { latch.countDown() }
        awaitLatchAndIdleMain(latch)
    }

    private fun startVideoAndAwait(recorder: VideoNoteRecorder): Boolean {
        val latch = CountDownLatch(1)
        val started = AtomicBoolean(false)
        recorder.startRecording(
            preview = mock(Surface::class.java),
            onTick = {},
            onAutoStop = {},
            onStarted = { ok ->
                started.set(ok)
                latch.countDown()
            },
        )
        awaitLatchAndIdleMain(latch)
        return started.get()
    }

    private fun stopVideoAndAwait(recorder: VideoNoteRecorder) {
        val latch = CountDownLatch(1)
        recorder.stopRecording { latch.countDown() }
        awaitLatchAndIdleMain(latch)
    }

    private fun cancelVideoAndAwait(recorder: VideoNoteRecorder) {
        val latch = CountDownLatch(1)
        recorder.cancelRecording { latch.countDown() }
        awaitLatchAndIdleMain(latch)
    }

    private fun assertNoLiveThreadsNamed(name: String) {
        val live = Thread.getAllStackTraces().keys.filter { it.name == name && it.isAlive }
        assertEquals("Expected zero live threads named $name", 0, live.size)
    }

    private fun awaitLatchAndIdleMain(latch: CountDownLatch) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            latch.await(10, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Timed out waiting for media callback", 0L, latch.count)
    }

    private fun waitUntil(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L)
        }
    }
}
