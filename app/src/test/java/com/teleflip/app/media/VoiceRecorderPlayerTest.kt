package com.teleflip.app.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.io.IOException
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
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
    fun testVoiceRecorderStopRecordingYieldsFilePlayableByVoicePlayer() {
        val appContext = RuntimeEnvironment.getApplication()
        val recorder = VoiceRecorder(appContext)
        val mockMediaRecorder = mock(MediaRecorder::class.java)
        val tempFile = createNonEmptyAudioFile("recorder_to_player")

        try {
            recorder.recorder = mockMediaRecorder
            recorder.currentFile = tempFile
            recorder.isRecording = true

            val recording = recorder.stopRecording()
            assertNotNull("stopRecording should return a VoiceRecording for non-empty file", recording)
            assertEquals(tempFile.absolutePath, recording!!.file.absolutePath)
            assertTrue("Duration should be at least 1 second", recording.durationSeconds >= 1)

            ShadowMediaPlayer.addMediaInfo(
                DataSource.toDataSource(appContext, Uri.fromFile(recording.file)),
                ShadowMediaPlayer.MediaInfo(3000, 0),
            )
            val player = VoicePlayer(appContext)
            val playStarted =
                player.play(
                    path = recording.file.absolutePath,
                    onCompletion = {},
                )
            assertTrue("VoicePlayer should accept file produced by VoiceRecorder", playStarted)
            assertTrue("VoicePlayer should track the recorded path as active", player.isActivePath(recording.file.absolutePath))
            player.stop()
        } finally {
            tempFile.delete()
        }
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
    fun testStopVoiceRecordingEntersReviewModeWithoutSending() {
        val (activity, mockClient, chat) = createConversationActivity()
        val tempFile = createNonEmptyAudioFile("review_enter")
        val mockMediaRecorder = mock(MediaRecorder::class.java)

        try {
            activity.voiceRecorder.recorder = mockMediaRecorder
            activity.voiceRecorder.currentFile = tempFile
            activity.voiceRecorder.isRecording = true
            Mockito.reset(mockClient)

            activity.stopVoiceRecordingForReview(chat)
            ShadowLooper.idleMainLooper()

            assertNotNull("Pending recording should be held for review", activity.pendingVoiceRecording)
            assertEquals(tempFile.absolutePath, activity.pendingVoiceRecording?.file?.absolutePath)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_voice_recording).visibility)
            assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_compose).visibility)
            assertEquals("Preview ready (OK: Play)", activity.findViewById<TextView>(R.id.tv_record_status).text.toString())
            assertEquals("Discard", activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
            assertEquals("Play", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
            assertEquals("Send", activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

            val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
            assertTrue(
                "Stopping recording for review should not send a message",
                captor.allValues.none { it is TdApi.SendMessage },
            )
            assertTrue(
                "Stopping recording for review should cancel recording chat action",
                captor.allValues.filterIsInstance<TdApi.SendChatAction>().any {
                    it.chatId == chat.id && it.action is TdApi.ChatActionCancel
                },
            )
        } finally {
            activity.cancelActiveVoiceOperations(chat)
            tempFile.delete()
        }
    }

    @Test
    fun testEmptyRecordingRestoresComposeModeWithoutReview() {
        val (activity, _, chat) = createConversationActivity()
        val emptyFile = File.createTempFile("review_empty", ".m4a")
        val mockMediaRecorder = mock(MediaRecorder::class.java)

        try {
            activity.voiceRecorder.recorder = mockMediaRecorder
            activity.voiceRecorder.currentFile = emptyFile
            activity.voiceRecorder.isRecording = true

            activity.stopVoiceRecordingForReview(chat)
            ShadowLooper.idleMainLooper()

            assertNull("Empty recording should not enter review mode", activity.pendingVoiceRecording)
            assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_voice_recording).visibility)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_compose).visibility)
            assertEquals("Attach", activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
            assertEquals("Quick", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
            assertEquals("Back", activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
        } finally {
            emptyFile.delete()
        }
    }

    @Test
    fun testPreviewKeyRoutingCenterTogglesPlaybackAndCallSends() {
        val (activity, mockClient, chat) = createConversationActivity()
        val tempFile = createNonEmptyAudioFile("review_keys")
        val mockPlayer = mock(VoicePlayer::class.java)
        activity.voicePlayer = mockPlayer

        var capturedProgress: ((Int, Int) -> Unit)? = null
        var capturedCompletion: (() -> Unit)? = null
        `when`(
            mockPlayer.play(
                eqNonNull(tempFile.absolutePath),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                anyCompletion(),
            ),
        ).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            capturedProgress = invocation.getArgument(1) as? ((Int, Int) -> Unit)
            @Suppress("UNCHECKED_CAST")
            capturedCompletion = invocation.getArgument(4) as? (() -> Unit)
            true
        }

        try {
            enterReviewMode(activity, chat, tempFile)
            Mockito.reset(mockClient)

            // Center key starts playback and updates softkey to Pause
            val handledCenter = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            ShadowLooper.idleMainLooper()
            assertTrue("Center key should be handled during preview", handledCenter)
            assertEquals("Pause", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

            // Progress callback updates timer text
            capturedProgress?.invoke(2000, 5000)
            ShadowLooper.idleMainLooper()
            assertEquals("00:02/00:05", activity.findViewById<TextView>(R.id.tv_record_timer).text.toString())

            // Completion callback toggles center softkey back to Play
            capturedCompletion?.invoke()
            ShadowLooper.idleMainLooper()
            assertEquals("Play", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

            // Call key sends the pending voice note
            val handledCall = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL))
            ShadowLooper.idleMainLooper()
            assertTrue("Call key should be handled during preview", handledCall)
            assertNull("Pending recording should be cleared after sending", activity.pendingVoiceRecording)
            assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_voice_recording).visibility)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_compose).visibility)
            verify(mockPlayer, atLeastOnce()).stop()

            val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
            val sendVoiceRequest = captor.allValues.filterIsInstance<TdApi.SendMessage>().firstOrNull()
            assertNotNull("Expected TdApi.SendMessage to be dispatched on Call key", sendVoiceRequest)
            assertTrue(
                "Expected InputMessageVoiceNote content",
                sendVoiceRequest!!.inputMessageContent is TdApi.InputMessageVoiceNote,
            )
        } finally {
            tempFile.delete()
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
    fun testPreviewDiscardBackPressAndStopCleanupDeletePendingFile() {
        val (activity, _, chat) = createConversationActivity()
        val mockPlayer = mock(VoicePlayer::class.java)
        activity.voicePlayer = mockPlayer

        // 1. Explicit discard
        val discardFile = createNonEmptyAudioFile("review_discard")
        enterReviewMode(activity, chat, discardFile)
        activity.discardPendingVoiceRecording(chat)
        ShadowLooper.idleMainLooper()
        assertNull(activity.pendingVoiceRecording)
        assertFalse("Discarded recording file should be deleted", discardFile.exists())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_voice_recording).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_compose).visibility)

        // 2. Back press during review
        val backFile = createNonEmptyAudioFile("review_back")
        enterReviewMode(activity, chat, backFile)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull(activity.pendingVoiceRecording)
        assertFalse("Back press should delete pending recording file", backFile.exists())

        // 3. Lifecycle teardown / backgrounding cleanup
        val stopFile = createNonEmptyAudioFile("review_stop")
        enterReviewMode(activity, chat, stopFile)
        activity.cancelActiveVoiceOperations(chat)
        ShadowLooper.idleMainLooper()
        assertNull(activity.pendingVoiceRecording)
        assertFalse("Lifecycle cleanup should delete pending recording file", stopFile.exists())
        verify(mockPlayer, atLeastOnce()).stop()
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

    @Test
    fun testConversationKeypadBlockedDuringVoiceRecordingAndResumesAfterCancel() {
        val (activity, mockClient, chat) = createConversationActivity()
        val tempFile = createNonEmptyAudioFile("recording_keypad_guard")
        val mockMediaRecorder = mock(MediaRecorder::class.java)
        val composeInput = activity.findViewById<EditText>(R.id.et_message_input)
        val modeIndicator = activity.findViewById<TextView>(R.id.tv_input_mode)
        val initialMode = modeIndicator.text.toString()

        try {
            activity.voiceRecorder.recorder = mockMediaRecorder
            activity.voiceRecorder.currentFile = tempFile
            activity.voiceRecorder.isRecording = true
            activity.findViewById<View>(R.id.layout_compose).visibility = View.GONE
            activity.findViewById<View>(R.id.layout_voice_recording).visibility = View.VISIBLE
            Mockito.reset(mockClient)
            ShadowDialog.reset()

            val blockedKeys =
                listOf(
                    KeyEvent.KEYCODE_2,
                    KeyEvent.KEYCODE_4,
                    KeyEvent.KEYCODE_6,
                    KeyEvent.KEYCODE_STAR,
                    KeyEvent.KEYCODE_POUND,
                )
            for (keyCode in blockedKeys) {
                assertTrue(
                    "Key $keyCode DOWN should be consumed during voice recording",
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)),
                )
                assertTrue(
                    "Key $keyCode UP should be consumed during voice recording",
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)),
                )
            }
            ShadowLooper.idleMainLooper()

            assertEquals("Draft should remain empty during voice recording", "", composeInput.text.toString())
            assertEquals("Input mode should not cycle during voice recording", initialMode, modeIndicator.text.toString())
            assertNull("SymbolsDialog should not open during voice recording", ShadowDialog.getLatestDialog())
            val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            Mockito.verify(mockClient, Mockito.never()).send(captor.capture(), Mockito.any())

            // End recording and verify normal keypad typing resumes
            activity.cancelActiveVoiceOperations(chat)
            ShadowLooper.idleMainLooper()

            assertTrue(
                "Digit key should be handled after voice recording ends",
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
            )
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
            ShadowLooper.idleMainLooper()

            assertTrue(
                "Compose input should receive typed text after voice recording ends",
                composeInput.text.toString().isNotEmpty(),
            )
        } finally {
            activity.cancelActiveVoiceOperations(chat)
            tempFile.delete()
        }
    }

    @Test
    fun testConversationKeypadBlockedDuringVoiceReviewAndResumesAfterDiscard() {
        val (activity, mockClient, chat) = createConversationActivity()
        val tempFile = createNonEmptyAudioFile("review_keypad_guard")
        val composeInput = activity.findViewById<EditText>(R.id.et_message_input)
        val modeIndicator = activity.findViewById<TextView>(R.id.tv_input_mode)
        val initialMode = modeIndicator.text.toString()

        try {
            enterReviewMode(activity, chat, tempFile)
            Mockito.reset(mockClient)
            ShadowDialog.reset()

            val blockedKeys =
                listOf(
                    KeyEvent.KEYCODE_2,
                    KeyEvent.KEYCODE_4,
                    KeyEvent.KEYCODE_6,
                    KeyEvent.KEYCODE_STAR,
                    KeyEvent.KEYCODE_POUND,
                )
            for (keyCode in blockedKeys) {
                assertTrue(
                    "Key $keyCode DOWN should be consumed during voice review",
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)),
                )
                assertTrue(
                    "Key $keyCode UP should be consumed during voice review",
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)),
                )
            }
            ShadowLooper.idleMainLooper()

            assertEquals("Draft should remain empty during voice review", "", composeInput.text.toString())
            assertEquals("Input mode should not cycle during voice review", initialMode, modeIndicator.text.toString())
            assertNull("SymbolsDialog should not open during voice review", ShadowDialog.getLatestDialog())
            val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
            Mockito.verify(mockClient, Mockito.never()).send(captor.capture(), Mockito.any())

            // Discard pending recording and verify normal keypad typing, mode toggle, and symbol picker resume
            activity.discardPendingVoiceRecording(chat)
            ShadowLooper.idleMainLooper()

            assertTrue(
                "Digit key should be handled after voice review ends",
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
            )
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
            assertTrue(
                "Pound key should cycle mode after voice review ends",
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)),
            )
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND))
            ShadowLooper.idleMainLooper()

            assertTrue(
                "Compose input should receive typed text after voice review ends",
                composeInput.text.toString().isNotEmpty(),
            )
            assertFalse(
                "Input mode should cycle after voice review ends",
                initialMode == modeIndicator.text.toString(),
            )
        } finally {
            activity.cancelActiveVoiceOperations(chat)
            tempFile.delete()
        }
    }

    @Test
    fun testConversationKeypadIgnoredWhenComposeLayoutHidden() {
        val (activity, mockClient, _) = createConversationActivity()
        val composeInput = activity.findViewById<EditText>(R.id.et_message_input)
        activity.findViewById<View>(R.id.layout_compose).visibility = View.GONE
        Mockito.reset(mockClient)
        ShadowDialog.reset()

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        ShadowLooper.idleMainLooper()

        assertEquals("Draft should remain empty when compose input is hidden", "", composeInput.text.toString())
        assertNull("SymbolsDialog should not open when compose input is hidden", ShadowDialog.getLatestDialog())
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(mockClient, Mockito.never()).send(captor.capture(), Mockito.any())
    }

    private fun createConversationActivity(): Triple<MainActivity, Client, ChatModel> {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val mockClient = mock(Client::class.java)
        activity.telegramManager.setTdClientForTesting(mockClient)
        val chat =
            ChatModel(
                id = 4242L,
                title = "Voice Reviewer",
                lastMessage = "",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "VR",
            )
        activity.openConversation(chat)
        ShadowLooper.idleMainLooper()
        return Triple(activity, mockClient, chat)
    }

    private fun enterReviewMode(
        activity: MainActivity,
        chat: ChatModel,
        file: File,
    ) {
        val mockMediaRecorder = mock(MediaRecorder::class.java)
        activity.voiceRecorder.recorder = mockMediaRecorder
        activity.voiceRecorder.currentFile = file
        activity.voiceRecorder.isRecording = true
        activity.stopVoiceRecordingForReview(chat)
        ShadowLooper.idleMainLooper()
    }

    private fun createNonEmptyAudioFile(prefix: String): File {
        val file = File.createTempFile(prefix, ".m4a")
        file.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
        return file
    }

    private fun eqNonNull(value: String): String {
        Mockito.eq(value)
        return value
    }

    private fun anyCompletion(): () -> Unit {
        Mockito.any<() -> Unit>()
        return {}
    }

    private fun dummyContext(): Context {
        return mock(Context::class.java)
    }
}
