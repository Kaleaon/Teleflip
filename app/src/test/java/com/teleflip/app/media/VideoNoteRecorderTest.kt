// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.hardware.Camera
import android.media.MediaRecorder
import android.os.Looper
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

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
class VideoNoteRecorderTest {
    @Test
    fun startRecording_releasesCameraWhenSetDisplayOrientationThrows() {
        val mockCamera = mock(Camera::class.java)
        doThrow(RuntimeException("orientation unsupported")).`when`(mockCamera).setDisplayOrientation(anyInt())

        val recorder = createRecorder(mockCamera = mockCamera)
        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertNull(recorder.camera)
        assertNull(recorder.recorder)
        assertNull(recorder.currentFile)
        verify(mockCamera).release()
    }

    @Test
    fun startRecording_releasesCameraWhenChooseLengthThrows() {
        val mockCamera = mock(Camera::class.java)
        `when`(mockCamera.parameters).thenThrow(RuntimeException("camera disconnected"))

        val recorder = createRecorder(mockCamera = mockCamera)
        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertNull(recorder.camera)
        verify(mockCamera).lock()
        verify(mockCamera).release()
    }

    @Test
    fun startRecording_releasesCameraWhenNoSquareSizeAvailable() {
        val mockCamera = mockCameraWithSizes(listOf(640 to 480))

        val recorder = createRecorder(mockCamera = mockCamera)
        val started = startAndAwait(recorder)

        assertFalse(started)
        assertFalse(recorder.isRecording())
        assertNull(recorder.camera)
        verify(mockCamera).lock()
        verify(mockCamera).release()
    }

    @Test
    fun startRecording_releasesCameraAndDeletesFileWhenUnlockThrows() {
        val tempDir = Files.createTempDirectory("videonote_unlock_err").toFile()
        try {
            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val recorder = createRecorder(mockCamera = mockCamera, outputDir = tempDir)
            var createdFile: File? = null
            doAnswer {
                val file = recorder.currentFile
                assertTrue("Expected currentFile to be pre-assigned before unlock", file != null)
                file!!.writeBytes(byteArrayOf(1, 2, 3))
                createdFile = file
                throw RuntimeException("unlock failed")
            }.`when`(mockCamera).unlock()

            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.camera)
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            assertTrue("Expected partial file to have been created", createdFile != null)
            assertFalse("Partial file must be deleted on unlock failure", createdFile!!.exists())
            verify(mockCamera).lock()
            verify(mockCamera).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderCameraAndFileWhenSetVideoSizeThrows() {
        val tempDir = Files.createTempDirectory("videonote_size_err").toFile()
        try {
            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            doThrow(IllegalArgumentException("unsupported size"))
                .`when`(mockMediaRecorder)
                .setVideoSize(anyInt(), anyInt())

            val recorder =
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                )
            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.camera)
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            verify(mockMediaRecorder, never()).stop()
            verify(mockMediaRecorder).reset()
            verify(mockMediaRecorder).release()
            verify(mockCamera).lock()
            verify(mockCamera).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderCameraAndDeletesPartialFileWhenPrepareThrows() {
        val tempDir = Files.createTempDirectory("videonote_prepare_err").toFile()
        try {
            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            var outputFile: File? = null
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                outputFile = File(path).apply { writeBytes(byteArrayOf(0x01, 0x02)) }
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doThrow(IOException("prepare failed")).`when`(mockMediaRecorder).prepare()

            val recorder =
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                )
            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.camera)
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            assertTrue("Expected setOutputFile to be called", outputFile != null)
            assertFalse("Partial output file must be deleted on prepare failure", outputFile!!.exists())
            verify(mockMediaRecorder, never()).stop()
            verify(mockMediaRecorder).reset()
            verify(mockMediaRecorder).release()
            verify(mockCamera).lock()
            verify(mockCamera).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startRecording_releasesRecorderCameraAndDeletesPartialFileWhenStartThrows() {
        val tempDir = Files.createTempDirectory("videonote_start_err").toFile()
        try {
            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            var outputFile: File? = null
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                outputFile = File(path).apply { writeBytes(byteArrayOf(0x01, 0x02, 0x03)) }
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doThrow(RuntimeException("start failed")).`when`(mockMediaRecorder).start()

            val recorder =
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                )
            val started = startAndAwait(recorder)

            assertFalse(started)
            assertFalse(recorder.isRecording())
            assertNull(recorder.camera)
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            assertTrue("Expected setOutputFile to be called", outputFile != null)
            assertFalse("Partial output file must be deleted on start failure", outputFile!!.exists())
            verify(mockMediaRecorder, never()).stop()
            verify(mockMediaRecorder).reset()
            verify(mockMediaRecorder).release()
            verify(mockCamera).lock()
            verify(mockCamera).release()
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

            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            doAnswer {
                prepareThread.set(Thread.currentThread())
                null
            }.`when`(mockMediaRecorder).prepare()

            val recorder =
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                ).apply {
                    cameraOpener = {
                        openThread.set(Thread.currentThread())
                        releaseGate.await(5, TimeUnit.SECONDS)
                        openRanBeforeReturn.set(true)
                        mockCamera
                    }
                }

            recorder.startRecording(
                preview = mock(Surface::class.java),
                onTick = {},
                onAutoStop = {},
                onStarted = { startedLatch.countDown() },
            )

            assertFalse("Camera.open must not block or execute synchronously on caller thread", openRanBeforeReturn.get())
            releaseGate.countDown()
            awaitLatchAndIdleMain(startedLatch)

            assertNotNull("Expected Camera.open to run", openThread.get())
            assertNotNull("Expected MediaRecorder.prepare to run", prepareThread.get())
            assertNotEquals("Camera.open must run off caller thread", callerThread, openThread.get())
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

            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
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
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                ).apply {
                    timeProvider = { nowMs.get() }
                    cameraOpener = {
                        openThread.set(Thread.currentThread())
                        mockCamera
                    }
                    outputDirProvider = {
                        dirThread.set(Thread.currentThread())
                        tempDir
                    }
                }

            val startLatch = CountDownLatch(1)
            val startedResult = AtomicBoolean(false)
            recorder.startRecording(
                preview = mock(Surface::class.java),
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
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun chooseLength_cachesCameraParametersOnceWhenFallingBackToPreviewSizes() {
        val tempDir = Files.createTempDirectory("videonote_params_cache").toFile()
        try {
            val mockCamera = mock(Camera::class.java)
            val mockParams = mock(Camera.Parameters::class.java)
            val size =
                mock(Camera.Size::class.java).apply {
                    width = 384
                    height = 384
                }
            `when`(mockParams.supportedVideoSizes).thenReturn(null)
            `when`(mockParams.supportedPreviewSizes).thenReturn(listOf(size))
            `when`(mockCamera.parameters).thenReturn(mockParams)

            val recorder = createRecorder(mockCamera = mockCamera, outputDir = tempDir)
            assertTrue(startAndAwait(recorder))
            verify(mockCamera, times(1)).parameters
            cancelAndAwait(recorder)
        } finally {
            tempDir.deleteRecursively()
        }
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

            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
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
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                ).apply {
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
            val mockCamera = mockCameraWithSizes(listOf(384 to 384))
            val mockMediaRecorder = mock(MediaRecorder::class.java)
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
                createRecorder(
                    mockCamera = mockCamera,
                    mockMediaRecorder = mockMediaRecorder,
                    outputDir = tempDir,
                ).apply {
                    cameraOpener = {
                        Thread.sleep(50)
                        mockCamera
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

    private fun startAndAwait(recorder: VideoNoteRecorder): Boolean {
        val latch = CountDownLatch(1)
        val result = AtomicBoolean(false)
        recorder.startRecording(
            preview = mock(Surface::class.java),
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

    private fun createRecorder(
        mockCamera: Camera,
        mockMediaRecorder: MediaRecorder = mock(MediaRecorder::class.java),
        outputDir: File = File("/tmp"),
    ): VideoNoteRecorder =
        VideoNoteRecorder(mock(Context::class.java)).apply {
            cameraCountProvider = { 1 }
            cameraInfoProvider = { _, info ->
                info.facing = Camera.CameraInfo.CAMERA_FACING_FRONT
                info.orientation = 90
            }
            cameraOpener = { mockCamera }
            mediaRecorderFactory = { mockMediaRecorder }
            outputDirProvider = { outputDir }
        }

    private fun mockCameraWithSizes(dimensions: List<Pair<Int, Int>>): Camera {
        val mockCamera = mock(Camera::class.java)
        val mockParams = mock(Camera.Parameters::class.java)
        val sizes =
            dimensions.map { (w, h) ->
                mock(Camera.Size::class.java).apply {
                    width = w
                    height = h
                }
            }
        `when`(mockParams.supportedVideoSizes).thenReturn(sizes)
        `when`(mockCamera.parameters).thenReturn(mockParams)
        return mockCamera
    }
}
