package com.teleflip.app.ui

import android.app.Application
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.view.KeyEvent
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

/**
 * Audio-focus + mute behaviour of [MediaViewerDialog] (phase110
 * step 4). Split from [MediaViewerDialogTest] because that class
 * already sits at the detekt `TooManyFunctions` threshold.
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerDialogAudioFocusTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var sampleVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        sampleVideoFile = tempFolder.newFile("sample_video_focus.mp4")
        FileOutputStream(sampleVideoFile).use { it.write("test content".toByteArray()) }
    }

    private fun videoMessage(): MessageModel {
        return MessageModel(
            id = 1,
            chatId = 100L,
            senderName = "Test User",
            text = "Test video caption",
            time = "12:00 PM",
            isOutbound = false,
            mediaType = MediaType.VIDEO,
            mediaFilePath = sampleVideoFile.absolutePath,
        )
    }

    private fun photoMessage(): MessageModel {
        return MessageModel(
            id = 1,
            chatId = 100L,
            senderName = "Test User",
            text = "Test photo caption",
            time = "12:00 PM",
            isOutbound = false,
            mediaType = MediaType.PHOTO,
            mediaFilePath = sampleVideoFile.absolutePath,
        )
    }

    private fun mockAudioManager(granted: Boolean = true): AudioManager {
        val mockAudioManager = mock(AudioManager::class.java)
        val result =
            if (granted) AudioManager.AUDIOFOCUS_REQUEST_GRANTED else AudioManager.AUDIOFOCUS_REQUEST_FAILED
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java))).thenReturn(result)
        `when`(
            mockAudioManager.requestAudioFocus(
                any(AudioManager.OnAudioFocusChangeListener::class.java),
                eq(AudioManager.STREAM_MUSIC),
                eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
            ),
        ).thenReturn(result)
        return mockAudioManager
    }

    private fun startPlayingVideo(dialog: MediaViewerDialog) {
        val mockPlayer = mock(MediaPlayer::class.java)
        dialog.mediaPlayer = mockPlayer
        val centerText = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        centerText.performClick()
        assertEquals("Playing ▶", dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
    }

    @Test
    fun requestVideoAudioFocus_grantedOnModernApi() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.O

        assertTrue(dialog.videoAudioController.requestVideoAudioFocus())
        verify(mockAudioManager).requestAudioFocus(any(AudioFocusRequest::class.java))
    }

    @Test
    fun requestVideoAudioFocus_deniedOnModernApi() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = false)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.O

        assertFalse(dialog.videoAudioController.requestVideoAudioFocus())
        verify(mockAudioManager).requestAudioFocus(any(AudioFocusRequest::class.java))
    }

    @Test
    fun requestVideoAudioFocus_usesLegacyCallOnOldApi() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.M

        assertTrue(dialog.videoAudioController.requestVideoAudioFocus())
        verify(mockAudioManager).requestAudioFocus(
            dialog.videoAudioController.audioFocusChangeListener,
            AudioManager.STREAM_MUSIC,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        )
    }

    @Test
    fun abandonVideoAudioFocus_abandonsRequestOnModernApi() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.O
        dialog.videoAudioController.requestVideoAudioFocus()
        val request = checkNotNull(dialog.videoAudioController.audioFocusRequest)

        dialog.videoAudioController.abandonVideoAudioFocus()

        verify(mockAudioManager).abandonAudioFocusRequest(request)
        assertNull(dialog.videoAudioController.audioFocusRequest)
    }

    @Test
    fun abandonVideoAudioFocus_usesLegacyCallOnOldApi() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.M

        dialog.videoAudioController.abandonVideoAudioFocus()

        verify(mockAudioManager).abandonAudioFocus(dialog.videoAudioController.audioFocusChangeListener)
    }

    @Test
    fun onPrepared_requestsAudioFocus() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.O
        dialog.show()

        val mockPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(1.0f)).thenReturn(mockParams)
        val videoView = dialog.findViewById<VideoView>(R.id.vv_viewer_video)
        val waitStart = System.currentTimeMillis()
        while (shadowOf(videoView).onPreparedListener == null && System.currentTimeMillis() - waitStart < 3000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(videoView).onPreparedListener?.onPrepared(mockPlayer)

        verify(mockAudioManager).requestAudioFocus(any(AudioFocusRequest::class.java))
        dialog.dismiss()
    }

    @Test
    fun focusLossTransient_pausesPlayingVideo() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        dialog.show()
        startPlayingVideo(dialog)

        dialog.videoAudioController.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)

        assertEquals("Paused ⏸", dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
        assertEquals("Play", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        dialog.dismiss()
    }

    @Test
    fun focusLoss_stopsPlayingVideoAndAbandonsFocus() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mockAudioManager(granted = true)
        dialog.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = android.os.Build.VERSION_CODES.O
        dialog.videoAudioController.requestVideoAudioFocus()
        val request = checkNotNull(dialog.videoAudioController.audioFocusRequest)
        dialog.show()
        startPlayingVideo(dialog)

        dialog.videoAudioController.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)

        assertEquals("Paused ⏸", dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
        assertEquals("Play", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        verify(mockAudioManager).abandonAudioFocusRequest(request)
        assertNull(dialog.videoAudioController.audioFocusRequest)
        dialog.dismiss()
    }

    @Test
    fun focusLossTransient_doesNothingWhenPaused() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        dialog.show()
        val badgeBefore = dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString()

        dialog.videoAudioController.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)

        assertEquals(badgeBefore, dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
        assertEquals("Play", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        dialog.dismiss()
    }

    @Test
    fun key5_mutesAndUnmutesInVideoMode() {
        val dialog = MediaViewerDialog(context, videoMessage(), {}, {})
        val mockAudioManager = mock(AudioManager::class.java)
        dialog.audioManager = mockAudioManager
        dialog.show()

        val key5Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, key5Event))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, key5Event))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        dialog.dismiss()
    }

    @Test
    fun key5_resetsZoomInPhotoModeWithoutMuting() {
        val dialog = MediaViewerDialog(context, photoMessage(), {}, {})
        val mockAudioManager = mock(AudioManager::class.java)
        dialog.audioManager = mockAudioManager
        dialog.show()
        dialog.cycleZoomIn()
        assertEquals(1.5f, dialog.zoomLevel, 0.001f)

        val key5Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, key5Event))

        assertEquals(1.0f, dialog.zoomLevel, 0.001f)
        verify(mockAudioManager, never()).adjustStreamVolume(anyInt(), anyInt(), anyInt())
        dialog.dismiss()
    }
}
