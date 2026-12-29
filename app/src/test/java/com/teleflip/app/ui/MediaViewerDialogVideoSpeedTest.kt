package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Looper
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

/**
 * Video playback speed persistence tests for [MediaViewerDialog].
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerDialogVideoSpeedTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var sampleVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        speedPrefs().edit().clear().commit()
        sampleVideoFile = tempFolder.newFile("sample_video_speed.mp4")
        FileOutputStream(sampleVideoFile).use { it.write("test content".toByteArray()) }
    }

    private fun speedPrefs() = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

    private fun videoMessage(fileId: Int = 201): MessageModel {
        return MessageModel(
            id = 1,
            chatId = 100L,
            senderName = "Test User",
            text = "Test video caption",
            time = "12:00 PM",
            isOutbound = false,
            mediaType = MediaType.VIDEO,
            mediaFilePath = sampleVideoFile.absolutePath,
            mediaFileId = fileId,
        )
    }

    private fun videoViewOf(dialog: MediaViewerDialog): VideoView {
        return dialog.findViewById(R.id.vv_viewer_video)
    }

    @Test
    fun cyclePlaybackSpeed_persistsAndRestoresAcrossDialogInstances() {
        val firstDialog = MediaViewerDialog(context, videoMessage(201), {}, {})
        assertEquals(1.0f, firstDialog.playbackSpeed, 0.001f)

        assertEquals(1.25f, firstDialog.cyclePlaybackSpeed(), 0.001f)
        assertEquals(1.25f, speedPrefs().getFloat(MediaViewerDialog.VIDEO_SPEED_KEY, 0f), 0.001f)

        val secondDialog = MediaViewerDialog(context, videoMessage(202), {}, {})
        assertEquals(1.25f, secondDialog.playbackSpeed, 0.001f)
        assertEquals("1.25x", secondDialog.formatSpeedLabel(secondDialog.playbackSpeed))

        assertEquals(1.5f, secondDialog.cyclePlaybackSpeed(), 0.001f)
        assertEquals(1.5f, speedPrefs().getFloat(MediaViewerDialog.VIDEO_SPEED_KEY, 0f), 0.001f)
    }

    @Test
    fun prepare_appliesRestoredSpeedAndUpdatesBadge() {
        speedPrefs().edit().putFloat(MediaViewerDialog.VIDEO_SPEED_KEY, 1.25f).commit()
        val dialog = MediaViewerDialog(context, videoMessage(203), {}, {})
        dialog.show()

        val videoView = videoViewOf(dialog)
        val waitStart = System.currentTimeMillis()
        while (shadowOf(videoView).onPreparedListener == null &&
            System.currentTimeMillis() - waitStart < 3000
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        val mockPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)

        shadowOf(videoView).onPreparedListener?.onPrepared(mockPlayer)

        verify(mockParams).setSpeed(1.25f)
        verify(mockPlayer).playbackParams = mockParams
        val badge = dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
        assertEquals("1.25x", badge.text.toString())
        dialog.dismiss()
    }

    @Test
    fun invalidSavedSpeed_fallsBackToDefault() {
        speedPrefs().edit().putFloat(MediaViewerDialog.VIDEO_SPEED_KEY, 3.0f).commit()
        assertEquals(1.0f, MediaViewerDialog(context, videoMessage(204), {}, {}).playbackSpeed, 0.001f)

        speedPrefs().edit().putFloat(MediaViewerDialog.VIDEO_SPEED_KEY, Float.NaN).commit()
        assertEquals(1.0f, MediaViewerDialog(context, videoMessage(205), {}, {}).playbackSpeed, 0.001f)

        speedPrefs().edit().putString(MediaViewerDialog.VIDEO_SPEED_KEY, "corrupt").commit()
        assertEquals(1.0f, MediaViewerDialog(context, videoMessage(206), {}, {}).playbackSpeed, 0.001f)
    }
}
