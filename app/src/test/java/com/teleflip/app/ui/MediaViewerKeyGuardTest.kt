package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerKeyGuardTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var samplePhotoFile: File
    private lateinit var samplePhotoMessage: MessageModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)

        samplePhotoFile = tempFolder.newFile("sample_photo.jpg")
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        FileOutputStream(samplePhotoFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }

        samplePhotoMessage =
            MessageModel(
                id = 1L,
                chatId = 100L,
                senderName = "Test",
                text = "Photo caption",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = samplePhotoFile.absolutePath,
            )
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

    @Test
    fun buttonModeGuardsCenterAndCallRepeatsAndSwallowsActionUp() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        // Highlighted button starts at Zoom + (1.0f -> 1.5f on one click)
        assertTrue(dialog.findViewById<View>(R.id.btn_viewer_zoom_in).isFocused)

        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1.5f, dialog.zoomLevel)

        // KEYCODE_CALL clicks once on initial press and swallows repeats and ACTION_UP (1.5f -> 2.0f)
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_CALL, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_CALL)))
        assertEquals(2.0f, dialog.zoomLevel)

        // D-pad arrow moves once on ACTION_DOWN and swallows ACTION_UP without moving again
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.findViewById<View>(R.id.btn_viewer_zoom_out).isFocused)

        // '*' toggles to stage mode once on initial press and swallows repeats and ACTION_UP
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_STAR, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_STAR)))
        assertFalse(dialog.findViewById<View>(R.id.btn_viewer_zoom_out).isFocused)

        dialog.dismiss()
    }

    @Test
    fun lockedPaidMediaSwallowsUnboundSoftLeftAndCall() {
        val lockedPaid =
            samplePhotoMessage.copy(
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = true,
            )
        val dialog = MediaViewerDialog(context, lockedPaid, {}, {})
        dialog.show()

        for (code in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_CALL)) {
            assertTrue(dialog.dispatchKeyEvent(down(code, 0)))
            assertTrue(dialog.dispatchKeyEvent(down(code, 1)))
            assertTrue(dialog.dispatchKeyEvent(up(code)))
        }
        assertEquals(1.0f, dialog.zoomLevel)

        dialog.dismiss()
    }

    @Test
    fun photoOneShotKeysIgnoreRepeatsWhileDpadPanRepeats() {
        var saveCount = 0
        val secondPhoto = samplePhotoMessage.copy(id = 2L, text = "Second")
        val thirdPhoto = samplePhotoMessage.copy(id = 3L, text = "Third")
        val dialog =
            MediaViewerDialog(
                context = context,
                message = samplePhotoMessage,
                onSaveMedia = { saveCount++ },
                onRequestDownload = {},
                playlist = listOf(samplePhotoMessage, secondPhoto, thirdPhoto),
                playlistPosition = 0,
            )
        dialog.show()

        // '*' toggles button mode to stage mode once, ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, down(KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, down(KeyEvent.KEYCODE_STAR, 1)))
        assertFalse(dialog.findViewById<View>(R.id.btn_viewer_zoom_in).isFocused)

        // '1' saves once, ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_1, down(KeyEvent.KEYCODE_1, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_1, down(KeyEvent.KEYCODE_1, 1)))
        assertEquals(1, saveCount)

        // '2' zooms in once (1.0f -> 1.5f), ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2, 1)))
        assertEquals(1.5f, dialog.zoomLevel)

        // D-pad pan continues repeating when held
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertEquals(-96f, dialog.panX)

        // '8' zooms out once (1.5f -> 1.0f), ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_8, down(KeyEvent.KEYCODE_8, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_8, down(KeyEvent.KEYCODE_8, 1)))
        assertEquals(1.0f, dialog.zoomLevel)

        // '9' steps playlist once (0 -> 1), ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_9, down(KeyEvent.KEYCODE_9, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_9, down(KeyEvent.KEYCODE_9, 1)))
        assertEquals(1, dialog.playlistIndex)

        // '7' steps playlist back once (1 -> 0), ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_7, down(KeyEvent.KEYCODE_7, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_7, down(KeyEvent.KEYCODE_7, 1)))
        assertEquals(0, dialog.playlistIndex)

        dialog.dismiss()
    }

    @Test
    fun videoOneShotKeysIgnoreRepeatsWhileDpadVolumeRepeats() {
        val videoMessage = samplePhotoMessage.copy(mediaType = MediaType.VIDEO, mediaFilePath = null)
        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(15)
        `when`(mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(9)
        dialog.audioManager = mockAudioManager
        dialog.show()

        // Switch to stage mode
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, down(KeyEvent.KEYCODE_STAR, 0)))

        // '3' cycles speed once (1.0f -> 1.25f), ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_3, down(KeyEvent.KEYCODE_3, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_3, down(KeyEvent.KEYCODE_3, 1)))
        assertEquals(1.25f, dialog.playbackSpeed)

        // '5' toggles mute once, ignoring repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, down(KeyEvent.KEYCODE_5, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, down(KeyEvent.KEYCODE_5, 1)))
        verify(mockAudioManager, times(1)).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_MUTE,
            0,
        )

        // D-pad Up continues adjusting volume on repeat
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, down(KeyEvent.KEYCODE_DPAD_UP, 0)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, down(KeyEvent.KEYCODE_DPAD_UP, 1)))
        verify(mockAudioManager, times(2)).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_RAISE,
            AudioManager.FLAG_SHOW_UI,
        )

        dialog.dismiss()
    }

    private fun assertNoButtonFocused(dialog: MediaViewerDialog) {
        assertEquals(null, dialog.currentFocus)
        val buttonIds =
            listOf(
                R.id.btn_viewer_zoom_in,
                R.id.btn_viewer_zoom_out,
                R.id.btn_viewer_reset,
                R.id.btn_viewer_play_pause,
                R.id.btn_viewer_rewind,
                R.id.btn_viewer_fast_forward,
                R.id.btn_viewer_speed,
                R.id.btn_viewer_save,
                R.id.btn_zoom_in,
                R.id.btn_zoom_out,
                R.id.btn_pan_left,
                R.id.btn_pan_right,
                R.id.btn_pan_up,
                R.id.btn_pan_down,
                R.id.btn_reset,
                R.id.btn_save,
            )
        buttonIds.forEach { id ->
            assertFalse("Button $id should not be focused in stage mode", dialog.findViewById<View>(id).isFocused)
        }
    }

    @Test
    fun stageModePhotoDispatchKeyEvent_pansWhenZoomed_consumesWhenUnzoomed_andSwallowsActionUp() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        // Exit button mode via '*'
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_STAR)))
        assertNoButtonFocused(dialog)
        assertFalse(dialog.findViewById<View>(R.id.btn_viewer_zoom_in).isFocusableInTouchMode)
        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Zoom", centerSoftkey.text.toString())

        // Unzoomed: all D-pad arrows are consumed on DOWN and UP without focusing buttons
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) {
            assertTrue(dialog.dispatchKeyEvent(down(code, 0)))
            assertTrue(dialog.dispatchKeyEvent(up(code)))
        }
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)
        assertNoButtonFocused(dialog)
        assertEquals("Zoom", centerSoftkey.text.toString())

        // Zoomed: D-pad arrows pan on initial press and held repeat, and ACTION_UP is consumed without panning again
        dialog.cycleZoomIn()
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(-96f, dialog.panX)

        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(48f, dialog.panY)
        assertNoButtonFocused(dialog)

        dialog.dismiss()
    }

    @Test
    fun stageModeVideoDispatchKeyEvent_seeksAndAdjustsVolumeWithRepeats_andSwallowsActionUp() {
        val videoMessage = samplePhotoMessage.copy(mediaType = MediaType.VIDEO, mediaFilePath = null)
        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(15)
        `when`(mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(9)
        dialog.audioManager = mockAudioManager
        dialog.show()

        // Exit button mode via '*'
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_STAR)))
        assertNoButtonFocused(dialog)
        assertFalse(dialog.findViewById<View>(R.id.btn_viewer_play_pause).isFocusableInTouchMode)

        // D-pad Right seeks forward on initial press and repeat, and ACTION_UP does not seek again
        val vvVideo = dialog.findViewById<VideoView>(R.id.vv_viewer_video)
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(10000, vvVideo.currentPosition)

        // D-pad Left seeks backward once and swallows ACTION_UP
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_LEFT, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(5000, vvVideo.currentPosition)

        // D-pad Up/Down adjust volume on initial press and repeat, and swallow ACTION_UP
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 0)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 1)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_UP)))
        verify(mockAudioManager, times(2)).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_RAISE,
            AudioManager.FLAG_SHOW_UI,
        )

        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_DOWN, 0)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_DOWN)))
        verify(mockAudioManager, times(1)).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI,
        )
        assertNoButtonFocused(dialog)

        dialog.dismiss()
    }

    @Test
    fun lockedPaidMediaDispatchKeyEvent_consumesArrowsWithoutFocusingControls() {
        val lockedPaid =
            samplePhotoMessage.copy(
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = true,
            )
        val dialog = MediaViewerDialog(context, lockedPaid, {}, {})
        dialog.show()

        assertNoButtonFocused(dialog)
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) {
            assertTrue(dialog.dispatchKeyEvent(down(code, 0)))
            assertTrue(dialog.dispatchKeyEvent(up(code)))
        }
        assertEquals(1.0f, dialog.zoomLevel)
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)
        assertNoButtonFocused(dialog)

        dialog.dismiss()
    }
}
