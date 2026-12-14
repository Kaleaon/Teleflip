// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.hardware.Camera
import android.media.MediaRecorder
import android.view.Surface
import org.junit.Assert.assertFalse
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
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.nio.file.Files

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
class VideoNoteRecorderTest {
    @Test
    fun startRecording_releasesCameraWhenSetDisplayOrientationThrows() {
        val mockCamera = mock(Camera::class.java)
        doThrow(RuntimeException("orientation unsupported")).`when`(mockCamera).setDisplayOrientation(anyInt())

        val recorder = createRecorder(mockCamera = mockCamera)
        val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
        val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
        val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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

            val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
            val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
            val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
            val started = recorder.startRecording(mock(Surface::class.java), onTick = {}, onAutoStop = {})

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
