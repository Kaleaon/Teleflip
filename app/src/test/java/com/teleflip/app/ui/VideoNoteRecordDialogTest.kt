package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.media.VideoNoteRecording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class VideoNoteRecordDialogTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

    @Test
    fun holdingCenterStartsRecordingOnceAndSecondDistinctPressStopsAndSends() {
        val sent = mutableListOf<VideoNoteRecording>()
        val dialog = VideoNoteRecordDialog(context, "Alice", onSend = { sent.add(it) }, onStatus = { _, _ -> })
        dialog.show()

        val recordingFile = tempFolder.newFile("note.mp4")
        val mockRecorder = mock(VideoNoteRecorder::class.java)
        var recording = false
        var startCount = 0
        var stopCount = 0
        val mockSurface = mock(Surface::class.java)
        `when`(mockSurface.isValid).thenReturn(true)
        val mockHolder = mock(SurfaceHolder::class.java)
        `when`(mockHolder.surface).thenReturn(mockSurface)

        fun <T> anyArg(fallback: T): T {
            any<T>()
            return fallback
        }

        `when`(mockRecorder.isRecording()).thenAnswer { recording }
        `when`(
            mockRecorder.startRecording(
                anyArg(mockSurface),
                anyArg({ _: Long -> }),
                anyArg({ _: VideoNoteRecording? -> }),
            ),
        ).thenAnswer {
            startCount++
            recording = true
            true
        }
        `when`(mockRecorder.stopRecording()).thenAnswer {
            stopCount++
            recording = false
            VideoNoteRecording(recordingFile, durationSeconds = 3, length = 240)
        }

        VideoNoteRecordDialog::class.java.getDeclaredField("recorder").apply {
            isAccessible = true
            set(dialog, mockRecorder)
        }
        VideoNoteRecordDialog::class.java.getDeclaredField("surfaceHolder").apply {
            isAccessible = true
            set(dialog, mockHolder)
        }

        // First press + held repeats + release: starts recording once and keeps recording
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 2)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1, startCount)
        assertEquals(0, stopCount)
        assertTrue(recording)
        assertTrue(dialog.isShowing)

        // Second distinct press stops and sends
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1, startCount)
        assertEquals(1, stopCount)
        assertEquals(1, sent.size)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun swallowsUnboundSoftLeftCallAndCancelRepeatsAndActionUp() {
        val statuses = mutableListOf<String>()
        val dialog = VideoNoteRecordDialog(context, "Alice", onSend = {}, onStatus = { msg, _ -> statuses.add(msg) })
        dialog.show()

        // Unbound Soft Left (MENU, SOFT_LEFT) and KEYCODE_CALL are swallowed on DOWN, repeat, and UP
        for (code in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_CALL)) {
            assertTrue(dialog.dispatchKeyEvent(down(code, repeatCount = 0)))
            assertTrue(dialog.dispatchKeyEvent(down(code, repeatCount = 1)))
            assertTrue(dialog.dispatchKeyEvent(up(code)))
        }
        assertTrue(dialog.isShowing)
        assertTrue(statuses.isEmpty())

        // Repeat and ACTION_UP on Back / Soft Right (vendor 61) do not cancel
        assertTrue(dialog.dispatchKeyEvent(down(61, repeatCount = 1)))
        assertTrue(dialog.dispatchKeyEvent(up(61)))
        assertTrue(dialog.isShowing)

        // Initial Soft Right cancels once
        assertTrue(dialog.dispatchKeyEvent(down(61, repeatCount = 0)))
        assertTrue(dialog.dispatchKeyEvent(up(61)))
        assertFalse(dialog.isShowing)
        assertEquals(1, statuses.size)
    }
}
