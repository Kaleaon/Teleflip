package com.teleflip.app.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.File
import java.io.IOException
import java.nio.file.Files

class VoiceRecorderPlayerTest {
    @Test
    fun testVoicePlayerInitialStateAndSafeStop() {
        val player = VoicePlayer(dummyContext())
        assertFalse("VoicePlayer should not be playing initially", player.isPlayingPath("/fake/path.m4a"))

        // Ensure safe stop on non-playing instance does not throw exceptions
        player.stop()
        assertFalse("VoicePlayer should remain idle after stop", player.isPlayingPath("/fake/path.m4a"))
    }

    @Test
    fun testVoicePlayerStopHaltsActiveSessionAndResetsState() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        player.mediaPlayer = mockMediaPlayer

        player.stop()

        assertNull("VoicePlayer mediaPlayer should be null after stop", player.mediaPlayer)
        assertFalse("VoicePlayer should not be playing any path after stop", player.isPlayingPath("/fake/path.m4a"))
        verify(mockMediaPlayer).stop()
        verify(mockMediaPlayer).release()
    }

    @Test
    fun testVoicePlayerSpeedCyclingSequence() {
        val player = VoicePlayer(dummyContext())
        assertEquals(1.0f, player.currentSpeed, 0.001f)

        // 1.0x -> 1.5x
        val speed1 = player.cyclePlaybackSpeed()
        assertEquals(1.5f, speed1, 0.001f)
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        // 1.5x -> 2.0x
        val speed2 = player.cyclePlaybackSpeed()
        assertEquals(2.0f, speed2, 0.001f)
        assertEquals(2.0f, player.currentSpeed, 0.001f)

        // 2.0x -> 1.0x
        val speed3 = player.cyclePlaybackSpeed()
        assertEquals(1.0f, speed3, 0.001f)
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerPlaybackParamsFallbackOnFailure() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)

        `when`(mockMediaPlayer.playbackParams).thenThrow(IllegalStateException("Audio driver error"))

        player.mediaPlayer = mockMediaPlayer
        player.setPlaybackSpeed(1.5f)

        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoiceRecorderInitialStateAndSafeStop() {
        val recorder = VoiceRecorder(dummyContext())
        assertFalse("VoiceRecorder should not be recording initially", recorder.isRecording())

        // Ensure stopRecording returns null when not active
        val recording = recorder.stopRecording()
        assertNull("stopRecording should return null when not recording", recording)

        // Ensure cancelRecording on idle recorder executes without errors
        recorder.cancelRecording()
        assertFalse("VoiceRecorder should remain idle after cancel", recorder.isRecording())
    }

    @Test
    fun testVoiceRecorderCancelRecordingHaltsActiveSessionAndResetsState() {
        val recorder = VoiceRecorder(dummyContext())
        val mockMediaRecorder = mock(MediaRecorder::class.java)
        val tempFile = File.createTempFile("test_voice_recording", ".m4a")

        recorder.recorder = mockMediaRecorder
        recorder.currentFile = tempFile
        recorder.isRecording = true

        assertTrue("VoiceRecorder should be recording initially", recorder.isRecording())
        assertTrue("Temp recording file should exist initially", tempFile.exists())

        recorder.cancelRecording()

        assertFalse("VoiceRecorder should not be recording after cancelRecording", recorder.isRecording())
        assertNull("VoiceRecorder recorder should be null after cancelRecording", recorder.recorder)
        assertNull("VoiceRecorder currentFile should be null after cancelRecording", recorder.currentFile)
        assertFalse("Temp recording file should be deleted on cancelRecording", tempFile.exists())

        verify(mockMediaRecorder).stop()
        verify(mockMediaRecorder).release()
    }

    @Test
    fun testVoiceRecorderStartRecordingInvokesOnErrorForInitExceptions() {
        val cases =
            listOf(
                SecurityException("Missing RECORD_AUDIO") to VoiceRecorderError.PERMISSION_DENIED,
                IOException("Disk full") to VoiceRecorderError.STORAGE_ERROR,
                IllegalStateException("Mic busy") to VoiceRecorderError.HARDWARE_UNAVAILABLE,
                IllegalArgumentException("Unsupported AAC profile") to VoiceRecorderError.ENCODER_FAILURE,
                RuntimeException("Native start failed") to VoiceRecorderError.RUNTIME_ERROR,
            )

        for ((exception, expectedError) in cases) {
            val tempDir = Files.createTempDirectory("voice_init_err").toFile()
            try {
                val recorder = VoiceRecorder(dummyContext())
                val mockMediaRecorder = mock(MediaRecorder::class.java)
                doThrow(exception).`when`(mockMediaRecorder).prepare()

                recorder.mediaRecorderFactory = { mockMediaRecorder }
                recorder.outputDirProvider = { tempDir }

                var capturedError: VoiceRecorderError? = null
                var capturedMessage: String? = null
                val started =
                    recorder.startRecording(
                        onTick = {},
                        onError = { error, message ->
                            capturedError = error
                            capturedMessage = message
                        },
                    )

                assertFalse("startRecording should return false on $expectedError", started)
                assertEquals("Expected $expectedError for ${exception.javaClass.simpleName}", expectedError, capturedError)
                assertEquals(exception.message, capturedMessage)
                assertFalse("VoiceRecorder should not be recording after init failure", recorder.isRecording())
                assertNull("VoiceRecorder recorder should be null after init failure", recorder.recorder)
                assertNull("VoiceRecorder currentFile should be null after init failure", recorder.currentFile)
                verify(mockMediaRecorder).release()
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    @Test
    fun testVoiceRecorderRuntimeErrorListenerTriggersCleanupAndCallback() {
        val tempDir = Files.createTempDirectory("voice_runtime_err").toFile()
        try {
            val recorder = VoiceRecorder(dummyContext())
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            recorder.mediaRecorderFactory = { mockMediaRecorder }
            recorder.outputDirProvider = { tempDir }

            var capturedError: VoiceRecorderError? = null
            val started =
                recorder.startRecording(
                    onTick = {},
                    onError = { error, _ -> capturedError = error },
                )
            assertTrue("startRecording should succeed", started)
            assertTrue("VoiceRecorder should be recording", recorder.isRecording())

            val activeFile = recorder.currentFile!!
            activeFile.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue("Recording file should exist before error", activeFile.exists())

            val errorCaptor = ArgumentCaptor.forClass(MediaRecorder.OnErrorListener::class.java)
            verify(mockMediaRecorder).setOnErrorListener(errorCaptor.capture())

            errorCaptor.value.onError(mockMediaRecorder, MediaRecorder.MEDIA_ERROR_SERVER_DIED, 0)

            assertEquals(VoiceRecorderError.HARDWARE_UNAVAILABLE, capturedError)
            assertFalse("VoiceRecorder should stop recording on runtime error", recorder.isRecording())
            assertNull("VoiceRecorder recorder should be null after runtime error", recorder.recorder)
            assertNull("VoiceRecorder currentFile should be null after runtime error", recorder.currentFile)
            assertFalse("Partial recording file should be deleted on runtime error", activeFile.exists())
            verify(mockMediaRecorder).stop()
            verify(mockMediaRecorder).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testVoiceRecorderRuntimeUnknownErrorMapsToRuntimeError() {
        val tempDir = Files.createTempDirectory("voice_unknown_err").toFile()
        try {
            val recorder = VoiceRecorder(dummyContext())
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            recorder.mediaRecorderFactory = { mockMediaRecorder }
            recorder.outputDirProvider = { tempDir }

            var capturedError: VoiceRecorderError? = null
            assertTrue(
                recorder.startRecording(
                    onTick = {},
                    onError = { error, _ -> capturedError = error },
                ),
            )

            val errorCaptor = ArgumentCaptor.forClass(MediaRecorder.OnErrorListener::class.java)
            verify(mockMediaRecorder).setOnErrorListener(errorCaptor.capture())

            errorCaptor.value.onError(mockMediaRecorder, MediaRecorder.MEDIA_RECORDER_ERROR_UNKNOWN, -1)

            assertEquals(VoiceRecorderError.RUNTIME_ERROR, capturedError)
            assertFalse(recorder.isRecording())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testVoiceRecorderInfoListenerHandlesStorageLimitAndIgnoresNonFatalInfo() {
        val tempDir = Files.createTempDirectory("voice_info_err").toFile()
        try {
            val recorder = VoiceRecorder(dummyContext())
            val mockMediaRecorder = mock(MediaRecorder::class.java)
            recorder.mediaRecorderFactory = { mockMediaRecorder }
            recorder.outputDirProvider = { tempDir }

            var capturedError: VoiceRecorderError? = null
            assertTrue(
                recorder.startRecording(
                    onTick = {},
                    onError = { error, _ -> capturedError = error },
                ),
            )

            val infoCaptor = ArgumentCaptor.forClass(MediaRecorder.OnInfoListener::class.java)
            verify(mockMediaRecorder).setOnInfoListener(infoCaptor.capture())

            // Non-fatal info should not cancel recording or fire onError
            infoCaptor.value.onInfo(mockMediaRecorder, MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING, 0)
            assertNull("Non-fatal info should not trigger onError", capturedError)
            assertTrue("Recording should stay active after non-fatal info", recorder.isRecording())

            // Fatal storage limit info should trigger STORAGE_ERROR and cleanup
            infoCaptor.value.onInfo(mockMediaRecorder, MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED, 0)
            assertEquals(VoiceRecorderError.STORAGE_ERROR, capturedError)
            assertFalse("Recording should stop on max file size reached", recorder.isRecording())
            verify(mockMediaRecorder).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testVoiceRecorderStaleErrorCallbackAfterStopOrRestartIsIgnored() {
        val tempDir = Files.createTempDirectory("voice_stale_err").toFile()
        try {
            val recorder = VoiceRecorder(dummyContext())
            val firstMock = mock(MediaRecorder::class.java)
            val secondMock = mock(MediaRecorder::class.java)
            var callCount = 0
            recorder.mediaRecorderFactory = {
                callCount++
                if (callCount == 1) firstMock else secondMock
            }
            recorder.outputDirProvider = { tempDir }

            var firstErrorCount = 0
            assertTrue(
                recorder.startRecording(
                    onTick = {},
                    onError = { _, _ -> firstErrorCount++ },
                ),
            )
            val firstErrorCaptor = ArgumentCaptor.forClass(MediaRecorder.OnErrorListener::class.java)
            verify(firstMock).setOnErrorListener(firstErrorCaptor.capture())

            // Stop first session and immediately start a second session
            recorder.stopRecording()
            var secondErrorCount = 0
            assertTrue(
                recorder.startRecording(
                    onTick = {},
                    onError = { _, _ -> secondErrorCount++ },
                ),
            )

            // Late media server disconnect from the first session must not disrupt the second session
            firstErrorCaptor.value.onError(firstMock, MediaRecorder.MEDIA_ERROR_SERVER_DIED, 0)

            assertEquals("Stale callback must not invoke first onError", 0, firstErrorCount)
            assertEquals("Stale callback must not invoke second onError", 0, secondErrorCount)
            assertTrue("Second recording session should remain active", recorder.isRecording())

            recorder.cancelRecording()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun dummyContext(): Context {
        return mock(Context::class.java)
    }
}
