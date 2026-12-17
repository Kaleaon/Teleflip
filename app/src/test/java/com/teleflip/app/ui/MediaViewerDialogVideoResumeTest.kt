package com.teleflip.app.ui

import android.app.Application
import android.content.Context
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

/**
 * Video resume position of [MediaViewerDialog] (phase110 step 5).
 * Split from [MediaViewerDialogTest] because that class already
 * sits at the detekt `TooManyFunctions` threshold.
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerDialogVideoResumeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var sampleVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        sampleVideoFile = tempFolder.newFile("sample_video_resume.mp4")
        FileOutputStream(sampleVideoFile).use { it.write("test content".toByteArray()) }
    }

    private fun videoMessage(fileId: Int): MessageModel {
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

    private fun resumePrefs() = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

    private fun resumeKey(fileId: Int) = "video_resume_$fileId"

    private fun seedResume(
        fileId: Int,
        positionMs: Int,
    ) {
        resumePrefs().edit().putInt(resumeKey(fileId), positionMs).apply()
    }

    private fun setVideoPosition(
        dialog: MediaViewerDialog,
        positionMs: Int,
        durationMs: Int,
    ) {
        val videoView = dialog.findViewById<VideoView>(R.id.vv_viewer_video)
        shadowOf(videoView).setDuration(durationMs)
        videoView.seekTo(positionMs)
    }

    private fun videoViewOf(dialog: MediaViewerDialog): VideoView {
        return dialog.findViewById(R.id.vv_viewer_video)
    }

    private fun firePrepared(dialog: MediaViewerDialog) {
        val mockPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        shadowOf(videoViewOf(dialog)).onPreparedListener?.onPrepared(mockPlayer)
    }

    private fun pressCenter(dialog: MediaViewerDialog) {
        dialog.findViewById<TextView>(R.id.tv_softkey_center).performClick()
    }

    @Test
    fun isResumablePosition_window() {
        val dialog = MediaViewerDialog(context, videoMessage(101), {}, {})

        assertTrue(dialog.isResumablePosition(83000, 120000))
        assertTrue(dialog.isResumablePosition(5001, 120000))
        assertTrue(dialog.isResumablePosition(114999, 120000))
        assertFalse(dialog.isResumablePosition(5000, 120000))
        assertFalse(dialog.isResumablePosition(0, 120000))
        assertFalse(dialog.isResumablePosition(115000, 120000))
        assertFalse(dialog.isResumablePosition(120000, 120000))
        assertFalse(dialog.isResumablePosition(83000, 0))
        assertFalse(dialog.isResumablePosition(83000, -1))
        assertFalse(dialog.isResumablePosition(-100, 120000))
    }

    @Test
    fun pause_savesMidPosition() {
        val dialog = MediaViewerDialog(context, videoMessage(101), {}, {})
        dialog.show()
        setVideoPosition(dialog, 83000, 120000)

        pressCenter(dialog)
        pressCenter(dialog)

        assertEquals(83000, resumePrefs().getInt(resumeKey(101), 0))
        dialog.dismiss()
    }

    @Test
    fun pause_doesNotSaveNearStart() {
        val dialog = MediaViewerDialog(context, videoMessage(102), {}, {})
        dialog.show()
        setVideoPosition(dialog, 3000, 120000)

        pressCenter(dialog)
        pressCenter(dialog)

        assertFalse(resumePrefs().contains(resumeKey(102)))
        dialog.dismiss()
    }

    @Test
    fun pause_doesNotSaveNearEnd() {
        val dialog = MediaViewerDialog(context, videoMessage(102), {}, {})
        dialog.show()
        setVideoPosition(dialog, 118000, 120000)

        pressCenter(dialog)
        pressCenter(dialog)

        assertFalse(resumePrefs().contains(resumeKey(102)))
        dialog.dismiss()
    }

    @Test
    fun pause_doesNotSaveForGalleryEntry() {
        val dialog = MediaViewerDialog(context, videoMessage(0), {}, {})
        dialog.show()
        setVideoPosition(dialog, 83000, 120000)

        pressCenter(dialog)
        pressCenter(dialog)

        assertFalse(resumePrefs().contains(resumeKey(0)))
        dialog.dismiss()
    }

    @Test
    fun dismiss_savesMidPosition() {
        val dialog = MediaViewerDialog(context, videoMessage(103), {}, {})
        dialog.show()
        setVideoPosition(dialog, 83000, 120000)

        dialog.dismiss()

        assertEquals(83000, resumePrefs().getInt(resumeKey(103), 0))
    }

    @Test
    fun prepare_restoresSavedPosition() {
        seedResume(104, 83000)
        val dialog = MediaViewerDialog(context, videoMessage(104), {}, {})
        dialog.show()

        val videoView = videoViewOf(dialog)
        val waitStart = System.currentTimeMillis()
        while (org.robolectric.Shadows.shadowOf(videoView).onPreparedListener == null &&
            System.currentTimeMillis() - waitStart < 3000
        ) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        firePrepared(dialog)

        assertEquals(83000, videoViewOf(dialog).currentPosition)
        dialog.dismiss()
    }

    @Test
    fun prepare_doesNotSeekWithoutSavedPosition() {
        val dialog = MediaViewerDialog(context, videoMessage(105), {}, {})
        dialog.show()

        firePrepared(dialog)

        assertEquals(0, videoViewOf(dialog).currentPosition)
        dialog.dismiss()
    }

    @Test
    fun prepare_doesNotRestoreForOtherFileId() {
        seedResume(999, 83000)
        val dialog = MediaViewerDialog(context, videoMessage(105), {}, {})
        dialog.show()

        firePrepared(dialog)

        assertEquals(0, videoViewOf(dialog).currentPosition)
        dialog.dismiss()
    }

    @Test
    fun restart_clearsSavedPosition() {
        seedResume(106, 83000)
        val dialog = MediaViewerDialog(context, videoMessage(106), {}, {})
        dialog.show()
        setVideoPosition(dialog, 83000, 120000)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_0, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))

        assertFalse(resumePrefs().contains(resumeKey(106)))
        assertEquals(0, videoViewOf(dialog).currentPosition)
        dialog.dismiss()
    }
}
