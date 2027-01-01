// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class VideoNoteRecorderTest {
    @Test
    fun preferredCameraId_prefersFrontCameraOverBack() {
        val backChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_BACK, listOf(Size(384, 384)))
        val frontChars = mockCharacteristics(CameraCharacteristics.LENS_FACING_FRONT, listOf(Size(384, 384)))
        val recorder =
            VideoNoteRecorder(mock(Context::class.java)).apply {
                cameraIdListProvider = { arrayOf("0", "1") }
                cameraCharacteristicsProvider = { id -> if (id == "0") backChars else frontChars }
            }

        assertEquals("1", recorder.preferredCameraId())
    }

    @Test
    fun startRecording_failsCleanlyWhenCharacteristicsReadThrows() {
        val env = mockCamera2Environment(listOf(384 to 384))
        val recorder =
            createRecorder(env).apply {
                cameraCharacteristicsProvider = { throw RuntimeException("camera disconnected") }
            }

        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertNull(recorder.cameraDevice)
        assertNull(recorder.recorder)
    }

    @Test
    fun startRecording_failsCleanlyWhenNoSquareSizeAvailable() {
        val env = mockCamera2Environment(listOf(640 to 480))
        val openCalled = AtomicBoolean(false)
        val recorder =
            createRecorder(env).apply {
                cameraOpener = { _, callback, _ ->
                    openCalled.set(true)
                    callback.onOpened(env.device)
                }
            }

        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertFalse("Camera must not be opened when no square size is available", openCalled.get())
        assertNull(recorder.cameraDevice)
    }

    @Test
    fun startRecording_releasesCameraAndDeletesFileWhenCaptureSessionConfigureFails() {
        val tempDir = Files.createTempDirectory("videonote_session_err").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            val previewSurface = mock(Surface::class.java)
            var outputFile: File? = null
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                outputFile = File(path).apply { writeBytes(byteArrayOf(1, 2, 3)) }
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    captureSessionCreator = { _, _, callback, _ ->
                        callback.onConfigureFailed(env.session)
                    }
                }

            val started = startAndAwait(recorder, preview = previewSurface)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.cameraDevice)
            assertNull(recorder.captureSession)
            assertNull(recorder.recorder)
            assertNull(recorder.recorderSurface)
            assertNull(recorder.currentFile)
            assertNotNull("Expected partial file to have been created", outputFile)
            assertFalse("Partial file must be deleted on session failure", outputFile!!.exists())
            verify(mockMediaRecorder, never()).stop()
            val order = inOrder(mockMediaRecorder, env.device, env.recorderSurface)
            order.verify(mockMediaRecorder).reset()
            order.verify(mockMediaRecorder).release()
            order.verify(env.device).close()
            order.verify(env.recorderSurface).release()
            verify(previewSurface, never()).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderCameraAndFileWhenSetVideoSizeThrows() {
        val tempDir = Files.createTempDirectory("videonote_size_err").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder()
            doThrow(IllegalArgumentException("unsupported size"))
                .`when`(mockMediaRecorder)
                .setVideoSize(anyInt(), anyInt())

            val recorder = createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir)
            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.cameraDevice)
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            verify(mockMediaRecorder, never()).stop()
            verify(mockMediaRecorder).reset()
            verify(mockMediaRecorder).release()
            verify(env.device).close()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderCameraAndDeletesPartialFileWhenPrepareThrows() {
        val tempDir = Files.createTempDirectory("videonote_prepare_err").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            val previewSurface = mock(Surface::class.java)
            var outputFile: File? = null
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                outputFile = File(path).apply { writeBytes(byteArrayOf(0x01, 0x02)) }
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doThrow(IOException("prepare failed")).`when`(mockMediaRecorder).prepare()

            val recorder = createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir)
            val started = startAndAwait(recorder, preview = previewSurface)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.cameraDevice)
            assertNull(recorder.recorder)
            assertNull(recorder.recorderSurface)
            assertNull(recorder.currentFile)
            assertNotNull("Expected setOutputFile to be called", outputFile)
            assertFalse("Partial output file must be deleted on prepare failure", outputFile!!.exists())
            verify(mockMediaRecorder, never()).stop()
            verify(mockMediaRecorder).reset()
            verify(mockMediaRecorder).release()
            verify(env.device).close()
            verify(env.recorderSurface, never()).release()
            verify(previewSurface, never()).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderSessionCameraAndDeletesPartialFileWhenStartThrows() {
        val tempDir = Files.createTempDirectory("videonote_start_err").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            val previewSurface = mock(Surface::class.java)
            var outputFile: File? = null
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                outputFile = File(path).apply { writeBytes(byteArrayOf(0x01, 0x02, 0x03)) }
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doThrow(RuntimeException("start failed")).`when`(mockMediaRecorder).start()

            val recorder = createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir)
            val started = startAndAwait(recorder, preview = previewSurface)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.cameraDevice)
            assertNull(recorder.captureSession)
            assertNull(recorder.recorder)
            assertNull(recorder.recorderSurface)
            assertNull(recorder.currentFile)
            assertNotNull("Expected setOutputFile to be called", outputFile)
            assertFalse("Partial output file must be deleted on start failure", outputFile!!.exists())
            verify(mockMediaRecorder, never()).stop()
            val order = inOrder(env.session, mockMediaRecorder, env.device, env.recorderSurface)
            order.verify(env.session).close()
            order.verify(mockMediaRecorder).reset()
            order.verify(mockMediaRecorder).release()
            order.verify(env.device).close()
            order.verify(env.recorderSurface).release()
            verify(previewSurface, never()).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_preparesSurfaceSourceBeforeCreatingRecordSession() {
        val tempDir = Files.createTempDirectory("videonote_surface_order").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            val previewSurface = mock(Surface::class.java)
            val boundSurfaces = AtomicReference<List<Surface>>()
            val recordTargets = AtomicReference<List<Surface>>()
            val preparedBeforeSession = AtomicBoolean(false)
            val prepared = AtomicBoolean(false)

            doAnswer {
                prepared.set(true)
                null
            }.`when`(mockMediaRecorder).prepare()

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    captureSessionCreator = { _, surfaces, callback, _ ->
                        preparedBeforeSession.set(prepared.get())
                        boundSurfaces.set(surfaces)
                        callback.onConfigured(env.session)
                    }
                    recordRequestStarter = { _, _, targets, _ ->
                        recordTargets.set(targets)
                    }
                }

            val latch = CountDownLatch(1)
            val started = AtomicBoolean(false)
            recorder.startRecording(
                preview = previewSurface,
                onTick = {},
                onAutoStop = {},
                onStarted = { ok ->
                    started.set(ok)
                    latch.countDown()
                },
            )
            awaitLatchAndIdleMain(latch)

            assertTrue(started.get())
            assertTrue("MediaRecorder.prepare() must run before session creation", preparedBeforeSession.get())
            assertEquals(listOf(previewSurface, env.recorderSurface), boundSurfaces.get())
            assertEquals(listOf(previewSurface, env.recorderSurface), recordTargets.get())
            verify(mockMediaRecorder).setVideoSource(MediaRecorder.VideoSource.SURFACE)

            val order = inOrder(mockMediaRecorder)
            order.verify(mockMediaRecorder).prepare()
            order.verify(mockMediaRecorder).start()

            cancelAndAwait(recorder)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_neverExecutesCameraOpenOrMediaRecorderPrepareSynchronouslyOnCallerThread() {
        val tempDir = Files.createTempDirectory("videonote_offload_regression").toFile()
        try {
            val callerThread = Thread.currentThread()
            val openThread = AtomicReference<Thread?>()
            val prepareThread = AtomicReference<Thread?>()
            val openRanBeforeReturn = AtomicBoolean(false)
            val releaseGate = CountDownLatch(1)
            val startedLatch = CountDownLatch(1)

            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            doAnswer {
                prepareThread.set(Thread.currentThread())
                null
            }.`when`(mockMediaRecorder).prepare()

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    cameraOpener = { _, callback, _ ->
                        openThread.set(Thread.currentThread())
                        releaseGate.await(5, TimeUnit.SECONDS)
                        openRanBeforeReturn.set(true)
                        callback.onOpened(env.device)
                    }
                }

            recorder.startRecording(
                preview = mock(Surface::class.java),
                onTick = {},
                onAutoStop = {},
                onStarted = { startedLatch.countDown() },
            )

            assertFalse("CameraManager.openCamera must not block caller thread", openRanBeforeReturn.get())
            releaseGate.countDown()
            awaitLatchAndIdleMain(startedLatch)

            assertNotNull("Expected camera open to run", openThread.get())
            assertNotNull("Expected MediaRecorder.prepare to run", prepareThread.get())
            assertNotEquals("Camera open must run off caller thread", callerThread, openThread.get())
            assertNotEquals("MediaRecorder.prepare must run off caller thread", callerThread, prepareThread.get())

            cancelAndAwait(recorder)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startAndStopRunHardwareAndFileIoOffMainThreadAndDeliverCallbacksOnMainLooper() {
        val tempDir = Files.createTempDirectory("videonote_lifecycle_threads").toFile()
        try {
            val mainThread = Looper.getMainLooper().thread
            val openThread = AtomicReference<Thread?>()
            val dirThread = AtomicReference<Thread?>()
            val stopThread = AtomicReference<Thread?>()
            val onStartedThread = AtomicReference<Thread?>()
            val onStopThread = AtomicReference<Thread?>()
            val nowMs = AtomicLong(1_000L)

            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                File(path).writeBytes(ByteArray(1024) { 1 })
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doAnswer {
                stopThread.set(Thread.currentThread())
                null
            }.`when`(mockMediaRecorder).stop()

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    timeProvider = { nowMs.get() }
                    cameraOpener = { _, callback, _ ->
                        openThread.set(Thread.currentThread())
                        callback.onOpened(env.device)
                    }
                    outputDirProvider = {
                        dirThread.set(Thread.currentThread())
                        tempDir
                    }
                }

            val startLatch = CountDownLatch(1)
            val startedResult = AtomicBoolean(false)
            val previewSurface = mock(Surface::class.java)
            recorder.startRecording(
                preview = previewSurface,
                onTick = {},
                onAutoStop = {},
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
            assertNotEquals(mainThread, dirThread.get())

            nowMs.set(4_500L)
            val stopLatch = CountDownLatch(1)
            val recordingRef = AtomicReference<VideoNoteRecording?>()
            recorder.stopRecording { rec ->
                onStopThread.set(Thread.currentThread())
                recordingRef.set(rec)
                stopLatch.countDown()
            }
            awaitLatchAndIdleMain(stopLatch)

            val recording = recordingRef.get()
            assertNotNull(recording)
            assertEquals(3, recording!!.durationSeconds)
            assertEquals(384, recording.length)
            assertEquals(mainThread, onStopThread.get())
            assertNotEquals(mainThread, stopThread.get())
            assertNull(recorder.recorderSurface)
            val order = inOrder(env.session, mockMediaRecorder, env.device, env.recorderSurface)
            order.verify(env.session).close()
            order.verify(mockMediaRecorder).release()
            order.verify(env.device).close()
            order.verify(env.recorderSurface).release()
            verify(previewSurface, never()).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cancelRecordingWhileCameraOpenInFlightClosesDeviceWithoutStarting() {
        val env = mockCamera2Environment(listOf(384 to 384))
        val openEntered = CountDownLatch(1)
        val openReleaseGate = CountDownLatch(1)
        val startedResult = AtomicBoolean(true)
        val startLatch = CountDownLatch(1)

        val recorder =
            createRecorder(env).apply {
                cameraOpener = { _, callback, _ ->
                    openEntered.countDown()
                    openReleaseGate.await(5, TimeUnit.SECONDS)
                    callback.onOpened(env.device)
                }
            }

        recorder.startRecording(
            preview = mock(Surface::class.java),
            onTick = {},
            onAutoStop = {},
            onStarted = { ok ->
                startedResult.set(ok)
                startLatch.countDown()
            },
        )
        assertTrue("Expected camera open to begin", openEntered.await(5, TimeUnit.SECONDS))

        val cancelLatch = CountDownLatch(1)
        recorder.cancelRecording { cancelLatch.countDown() }
        openReleaseGate.countDown()
        awaitLatchAndIdleMain(startLatch)
        awaitLatchAndIdleMain(cancelLatch)

        assertFalse(startedResult.get())
        assertFalse(recorder.isRecording())
        verify(env.device).close()
    }

    @Test
    fun autoStop_stopsRecorderOnWorkerThreadAndDeliversResultOnMainLooper() {
        val tempDir = Files.createTempDirectory("videonote_autostop").toFile()
        try {
            val mainThread = Looper.getMainLooper().thread
            val stopThread = AtomicReference<Thread?>()
            val autoStopThread = AtomicReference<Thread?>()
            val autoStopResult = AtomicReference<VideoNoteRecording?>()
            val autoStopLatch = CountDownLatch(1)
            val nowMs = AtomicLong(10_000L)

            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                File(path).writeBytes(ByteArray(2048) { 2 })
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doAnswer {
                stopThread.set(Thread.currentThread())
                null
            }.`when`(mockMediaRecorder).stop()

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    timeProvider = { nowMs.get() }
                }

            val startLatch = CountDownLatch(1)
            recorder.startRecording(
                preview = mock(Surface::class.java),
                onTick = {},
                onAutoStop = { rec ->
                    autoStopThread.set(Thread.currentThread())
                    autoStopResult.set(rec)
                    autoStopLatch.countDown()
                },
                onStarted = { startLatch.countDown() },
            )
            awaitLatchAndIdleMain(startLatch)

            nowMs.set(70_500L)
            shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
            awaitLatchAndIdleMain(autoStopLatch)

            assertNotNull(autoStopResult.get())
            assertEquals(VideoNoteSpec.MAX_DURATION_SECONDS, autoStopResult.get()!!.durationSeconds)
            assertEquals(mainThread, autoStopThread.get())
            assertNotEquals(mainThread, stopThread.get())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startAndStopDispatchLatencyStaysUnderFiveMillisecondsWhenWorkerBlocks() {
        val tempDir = Files.createTempDirectory("videonote_latency").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                File(path).writeBytes(ByteArray(512) { 3 })
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doAnswer {
                Thread.sleep(50)
                null
            }.`when`(mockMediaRecorder).stop()

            val recorder =
                createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir).apply {
                    cameraOpener = { _, callback, _ ->
                        Thread.sleep(50)
                        callback.onOpened(env.device)
                    }
                }

            val preview = mock(Surface::class.java)
            val warmupLatch = CountDownLatch(1)
            recorder.workerExecutor.execute { warmupLatch.countDown() }
            assertTrue("Timed out warming up VideoNoteRecorder worker", warmupLatch.await(5, TimeUnit.SECONDS))

            val startLatch = CountDownLatch(1)
            val startDispatchNs =
                measureNanos {
                    recorder.startRecording(
                        preview = preview,
                        onTick = {},
                        onAutoStop = {},
                        onStarted = { startLatch.countDown() },
                    )
                }
            assertTrue("Expected startRecording dispatch < 5ms, was ${startDispatchNs / 1_000_000.0}ms", startDispatchNs < 5_000_000L)
            awaitLatchAndIdleMain(startLatch)

            val stopLatch = CountDownLatch(1)
            val stopDispatchNs =
                measureNanos {
                    recorder.stopRecording { stopLatch.countDown() }
                }
            assertTrue("Expected stopRecording dispatch < 5ms, was ${stopDispatchNs / 1_000_000.0}ms", stopDispatchNs < 5_000_000L)
            awaitLatchAndIdleMain(stopLatch)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cancelRecording_releasesRecorderSurfaceOnceAfterMediaRecorderAndKeepsPreviewSurface() {
        val tempDir = Files.createTempDirectory("videonote_cancel_surface").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val mockMediaRecorder = mockMediaRecorder(env.recorderSurface)
            val previewSurface = mock(Surface::class.java)
            val recorder = createRecorder(env, mockMediaRecorder = mockMediaRecorder, outputDir = tempDir)

            assertTrue(startAndAwait(recorder, preview = previewSurface))
            assertEquals(env.recorderSurface, recorder.recorderSurface)

            cancelAndAwait(recorder)
            cancelAndAwait(recorder)

            assertNull(recorder.recorderSurface)
            val order = inOrder(env.session, mockMediaRecorder, env.device, env.recorderSurface)
            order.verify(env.session).close()
            order.verify(mockMediaRecorder).release()
            order.verify(env.device).close()
            order.verify(env.recorderSurface).release()
            verify(previewSurface, never()).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_lateOnOpenedAfterTimeoutClosesCameraDeviceOnce() {
        val env = mockCamera2Environment(listOf(384 to 384))
        val capturedCallback = AtomicReference<CameraDevice.StateCallback?>()
        val recorder =
            createRecorder(env).apply {
                cameraLifecycleHelper.callbackTimeoutMs = 25L
                cameraOpener = { _, callback, _ -> capturedCallback.set(callback) }
            }

        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertNull(recorder.cameraDevice)
        assertNotNull("Expected cameraOpener callback to be captured", capturedCallback.get())

        capturedCallback.get()!!.onOpened(env.device)

        verify(env.device, times(1)).close()
        assertNull(recorder.cameraDevice)
    }

    @Test
    fun startRecording_lateOnConfiguredAfterTimeoutClosesCaptureSessionOnce() {
        val tempDir = Files.createTempDirectory("videonote_session_timeout").toFile()
        try {
            val env = mockCamera2Environment(listOf(384 to 384))
            val capturedCallback = AtomicReference<CameraCaptureSession.StateCallback?>()
            val recorder =
                createRecorder(env, outputDir = tempDir).apply {
                    cameraLifecycleHelper.callbackTimeoutMs = 25L
                    captureSessionCreator = { _, _, callback, _ -> capturedCallback.set(callback) }
                }

            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.captureSession)
            assertNull(recorder.cameraDevice)
            assertNotNull("Expected captureSessionCreator callback to be captured", capturedCallback.get())
            verify(env.device, times(1)).close()

            capturedCallback.get()!!.onConfigured(env.session)

            verify(env.session, times(1)).close()
            assertNull(recorder.captureSession)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

private data class Camera2Env(
    val characteristics: CameraCharacteristics,
    val device: CameraDevice,
    val session: CameraCaptureSession,
    val recorderSurface: Surface,
)

private fun mockCamera2Environment(dimensions: List<Pair<Int, Int>>): Camera2Env {
    val characteristics =
        mockCharacteristics(
            CameraCharacteristics.LENS_FACING_FRONT,
            dimensions.map { (w, h) -> Size(w, h) },
        )
    val device = mock(CameraDevice::class.java)
    val session = mock(CameraCaptureSession::class.java)
    val recorderSurface = mock(Surface::class.java)
    return Camera2Env(characteristics, device, session, recorderSurface)
}

private fun mockCharacteristics(
    lensFacing: Int,
    outputSizes: List<Size>,
    sensorOrientation: Int = 270,
): CameraCharacteristics {
    val characteristics = mock(CameraCharacteristics::class.java)
    val streamMap = mock(StreamConfigurationMap::class.java)
    `when`(streamMap.getOutputSizes(MediaRecorder::class.java)).thenReturn(outputSizes.toTypedArray())
    `when`(characteristics.get(CameraCharacteristics.LENS_FACING)).thenReturn(lensFacing)
    `when`(characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION)).thenReturn(sensorOrientation)
    `when`(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streamMap)
    return characteristics
}

private fun mockMediaRecorder(recorderSurface: Surface = mock(Surface::class.java)): MediaRecorder =
    mock(MediaRecorder::class.java).apply {
        `when`(surface).thenReturn(recorderSurface)
    }

private fun createRecorder(
    env: Camera2Env,
    mockMediaRecorder: MediaRecorder = mockMediaRecorder(env.recorderSurface),
    outputDir: File = File("/tmp"),
): VideoNoteRecorder =
    VideoNoteRecorder(mock(Context::class.java)).apply {
        cameraIdListProvider = { arrayOf("0") }
        cameraCharacteristicsProvider = { env.characteristics }
        cameraOpener = { _, callback, _ -> callback.onOpened(env.device) }
        captureSessionCreator = { _, _, callback, _ -> callback.onConfigured(env.session) }
        recordRequestStarter = { _, _, _, _ -> }
        cameraHandlerProvider = { mock(Handler::class.java) }
        mediaRecorderFactory = { mockMediaRecorder }
        outputDirProvider = { outputDir }
    }

private fun startAndAwait(
    recorder: VideoNoteRecorder,
    preview: Surface = mock(Surface::class.java),
): Boolean {
    val latch = CountDownLatch(1)
    val result = AtomicBoolean(false)
    recorder.startRecording(
        preview = preview,
        onTick = {},
        onAutoStop = {},
        onStarted = { ok ->
            result.set(ok)
            latch.countDown()
        },
    )
    awaitLatchAndIdleMain(latch)
    return result.get()
}

private fun cancelAndAwait(recorder: VideoNoteRecorder) {
    val latch = CountDownLatch(1)
    recorder.cancelRecording { latch.countDown() }
    awaitLatchAndIdleMain(latch)
}

private fun awaitLatchAndIdleMain(latch: CountDownLatch) {
    val deadline = System.currentTimeMillis() + 5_000L
    while (latch.count > 0 && System.currentTimeMillis() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        latch.await(10, TimeUnit.MILLISECONDS)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Timed out waiting for VideoNoteRecorder callback", 0L, latch.count)
}

private fun measureNanos(block: () -> Unit): Long {
    val start = System.nanoTime()
    block()
    return System.nanoTime() - start
}
