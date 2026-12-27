package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Suppress("LargeClass")
class MediaViewerDialogTest {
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

    private fun createTestMessage(mediaType: MediaType): MessageModel {
        return MessageModel(
            id = 1,
            chatId = 100L,
            senderName = "Test User",
            text = "Test media caption",
            time = "12:00 PM",
            isOutbound = false,
            mediaType = mediaType,
            mediaFilePath = null,
        )
    }

    @Test
    fun unlockedPaidVideoUsesKeypadVideoControls() {
        val message = samplePhotoMessage.copy(mediaType = MediaType.PAID_MEDIA, mediaFilePath = null, isPaidMediaLocked = false, mediaMimeType = "video/mp4")
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()
        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Play", centerSoftkey.text.toString())
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_play_pause).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_rewind).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_fast_forward).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_speed).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_save).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.btn_zoom_in).visibility)
        dialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertEquals(1.25f, dialog.playbackSpeed)
        dialog.dismiss()
    }

    @Test
    fun panBy_returnsFalseWhenUnzoomed_andTrueWhenZoomedIn() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        assertEquals(1.0f, dialog.zoomLevel)
        assertFalse("panBy should return false when unzoomed", dialog.panBy(24f, 24f))
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)

        dialog.cycleZoomIn()
        assertTrue(dialog.zoomLevel > 1.0f)
        assertTrue("panBy should return true when zoomed in", dialog.panBy(24f, 24f))
        assertEquals(24f, dialog.panX)
        assertEquals(24f, dialog.panY)

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_dpadKeys_moveButtonFocusWhenUnzoomed() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        assertEquals(1.0f, dialog.zoomLevel)

        // Buttons are highlighted on open (Joe, Dec 13 2026):
        // arrows move the highlight, they do not pan.
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        val zoomIn = dialog.findViewById<View>(R.id.btn_zoom_in)
        val zoomOut = dialog.findViewById<View>(R.id.btn_zoom_out)
        assertTrue("first control button should start highlighted", zoomIn.isFocused)

        val rightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertTrue("Right should highlight Zoom -", zoomOut.isFocused)
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)

        val leftEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, leftEvent))
        assertTrue("Left should highlight Zoom + again", zoomIn.isFocused)

        // Photo mode exposes a single button row, so Down and Up stay on Zoom +.
        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, downEvent))
        assertTrue(zoomIn.isFocused)
        val upEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, upEvent))
        assertTrue(zoomIn.isFocused)
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)

        dialog.dismiss()
    }

    @Test
    fun centerPressesHighlightedButton_andStarSwitchesToStageKeys() {
        var savedMessage: MessageModel? = null
        val dialog = MediaViewerDialog(context, samplePhotoMessage, { savedMessage = it }, {})
        dialog.show()

        // Center on the highlighted Zoom + button zooms.
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(dialog.dispatchKeyEvent(centerEvent))
        assertEquals(1.5f, dialog.zoomLevel)

        // Walk the highlight across the single photo row to Save and
        // press it with Center.
        val rightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(7) { dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent) }
        assertTrue(dialog.findViewById<View>(R.id.btn_save).isFocused)
        assertTrue(dialog.dispatchKeyEvent(centerEvent))
        assertEquals(samplePhotoMessage.id, savedMessage?.id)

        // `*` hands the D-pad back to the photo: Right pans.
        val starEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, starEvent))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertEquals(-48f, dialog.panX)

        // `*` again returns to the buttons.
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, starEvent))
        assertTrue(dialog.findViewById<View>(R.id.btn_zoom_in).isFocused)

        dialog.dismiss()
    }

    @Test
    fun videoViewer_startsWithPlayPauseHighlighted() {
        val videoFile = tempFolder.newFile("video_focus.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val message = createTestMessage(MediaType.VIDEO).copy(mediaFilePath = videoFile.absolutePath)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        assertTrue(dialog.findViewById<View>(R.id.btn_viewer_play_pause).isFocused)
        val rightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertTrue(dialog.findViewById<View>(R.id.btn_viewer_rewind).isFocused)

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_dpadKeys_consumedWhenZoomedIn() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()
        dialog.onKeyDown(KeyEvent.KEYCODE_STAR, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))

        dialog.cycleZoomIn()
        assertTrue(dialog.zoomLevel > 1.0f)

        val upEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        val upHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, upEvent)
        assertTrue("KEYCODE_DPAD_UP should be consumed when zoomed in", upHandled)
        assertEquals(48f, dialog.panY)

        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        val downHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, downEvent)
        assertTrue("KEYCODE_DPAD_DOWN should be consumed when zoomed in", downHandled)
        assertEquals(0f, dialog.panY)

        val leftEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        val leftHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, leftEvent)
        assertTrue("KEYCODE_DPAD_LEFT should be consumed when zoomed in", leftHandled)
        assertEquals(48f, dialog.panX)

        val rightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        val rightHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent)
        assertTrue("KEYCODE_DPAD_RIGHT should be consumed when zoomed in", rightHandled)
        assertEquals(0f, dialog.panX)

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_dpadKeys_switchStateWhenZoomChanges() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()
        dialog.onKeyDown(KeyEvent.KEYCODE_STAR, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))

        // Unzoomed initially
        val rightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertEquals(0f, dialog.panX)

        // Zoom in
        dialog.cycleZoomIn()
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertEquals(-48f, dialog.panX)

        // Reset zoom back to 1.0f
        dialog.resetZoomAndPan()
        assertEquals(1.0f, dialog.zoomLevel)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, rightEvent))
        assertEquals(0f, dialog.panX)

        dialog.dismiss()
    }

    @Test
    fun testPlaybackSpeedCyclingSequence() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})

        assertEquals(1.0f, dialog.playbackSpeed, 0.001f)

        // 1.0x -> 1.25x
        val s1 = dialog.cyclePlaybackSpeed()
        assertEquals(1.25f, s1, 0.001f)
        assertEquals(1.25f, dialog.playbackSpeed, 0.001f)

        // 1.25x -> 1.5x
        val s2 = dialog.cyclePlaybackSpeed()
        assertEquals(1.5f, s2, 0.001f)
        assertEquals(1.5f, dialog.playbackSpeed, 0.001f)

        // 1.5x -> 2.0x
        val s3 = dialog.cyclePlaybackSpeed()
        assertEquals(2.0f, s3, 0.001f)
        assertEquals(2.0f, dialog.playbackSpeed, 0.001f)

        // 2.0x -> 1.0x
        val s4 = dialog.cyclePlaybackSpeed()
        assertEquals(1.0f, s4, 0.001f)
        assertEquals(1.0f, dialog.playbackSpeed, 0.001f)
    }

    @Test
    fun testSpeedBadgeLabelFormatting() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})

        assertEquals("1.0x", dialog.formatSpeedLabel(1.0f))
        assertEquals("1.25x", dialog.formatSpeedLabel(1.25f))
        assertEquals("1.5x", dialog.formatSpeedLabel(1.5f))
        assertEquals("2.0x", dialog.formatSpeedLabel(2.0f))
    }

    @Test
    fun testSpeedBadgeOverlayUpdatesOnCycle() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        val badgeTextView = dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
        assertEquals("1.0x", badgeTextView.text.toString())

        dialog.cyclePlaybackSpeed()
        assertEquals("1.25x", badgeTextView.text.toString())

        dialog.cyclePlaybackSpeed()
        assertEquals("1.5x", badgeTextView.text.toString())

        dialog.cyclePlaybackSpeed()
        assertEquals("2.0x", badgeTextView.text.toString())

        dialog.cyclePlaybackSpeed()
        assertEquals("1.0x", badgeTextView.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testKeycode3CyclesSpeedInVideoMode() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        val key3Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)
        val handled = dialog.dispatchKeyEvent(key3Event)

        assertTrue(handled)
        assertEquals(1.25f, dialog.playbackSpeed, 0.001f)

        val badgeTextView = dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
        assertEquals("1.25x", badgeTextView.text.toString())

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_dpadVerticalKeys_adjustVolumeDuringVideoPlayback() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(15)
        `when`(mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(9)
        dialog.audioManager = mockAudioManager
        dialog.show()
        dialog.onKeyDown(KeyEvent.KEYCODE_STAR, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))

        val upEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)

        assertTrue("KEYCODE_DPAD_UP should be consumed in video mode", dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, upEvent))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        assertTrue("KEYCODE_DPAD_DOWN should be consumed in video mode", dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, downEvent))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        // Both presses read the level back for the "Volume N%" announce.
        verify(mockAudioManager, times(2)).getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        verify(mockAudioManager, times(2)).getStreamVolume(AudioManager.STREAM_MUSIC)

        dialog.dismiss()
    }

    @Test
    fun softkeyManager_configuresCorrectLabels_forPhotoVideoAndLockedMedia() {
        // Photo mode
        val photoDialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        photoDialog.show()
        val photoLeft = photoDialog.findViewById<TextView>(R.id.tv_softkey_left)
        val photoCenter = photoDialog.findViewById<TextView>(R.id.tv_softkey_center)
        val photoRight = photoDialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Zoom", photoLeft.text.toString())
        assertEquals("Zoom +", photoCenter.text.toString())
        assertEquals("Back", photoRight.text.toString())
        photoDialog.dismiss()

        // Video mode
        val videoMessage = createTestMessage(MediaType.VIDEO)
        val videoDialog = MediaViewerDialog(context, videoMessage, {}, {})
        videoDialog.show()
        val videoLeft = videoDialog.findViewById<TextView>(R.id.tv_softkey_left)
        val videoCenter = videoDialog.findViewById<TextView>(R.id.tv_softkey_center)
        val videoRight = videoDialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Restart", videoLeft.text.toString())
        assertEquals("Play", videoCenter.text.toString())
        assertEquals("Back", videoRight.text.toString())
        videoDialog.dismiss()

        // Locked media mode
        val lockedMessage =
            samplePhotoMessage.copy(
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = true,
                starCount = 50,
            )
        val lockedDialog = MediaViewerDialog(context, lockedMessage, {}, {})
        lockedDialog.show()
        val lockedLeft = lockedDialog.findViewById<TextView>(R.id.tv_softkey_left)
        val lockedCenter = lockedDialog.findViewById<TextView>(R.id.tv_softkey_center)
        val lockedRight = lockedDialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("", lockedLeft.text.toString())
        assertEquals("", lockedCenter.text.toString())
        assertEquals("Back", lockedRight.text.toString())
        lockedDialog.dismiss()
    }

    @Test
    fun softkeyManager_updatesCenterLabel_onPlaybackStateChange() {
        val sampleVideoFile = tempFolder.newFile("sample_video_softkey.mp4")
        FileOutputStream(sampleVideoFile).use { it.write("test content".toByteArray()) }

        val videoMessage =
            createTestMessage(MediaType.VIDEO).copy(
                mediaFilePath = sampleVideoFile.absolutePath,
            )
        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        dialog.show()

        val centerText = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Play", centerText.text.toString())

        val mockPlayer = mock(MediaPlayer::class.java)
        dialog.mediaPlayer = mockPlayer

        // Toggle playback via center softkey
        centerText.performClick()
        assertEquals("Playing ▶", dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
        assertEquals("Pause", centerText.text.toString())

        // Toggle again to pause
        centerText.performClick()
        assertEquals("Paused ⏸", dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
        assertEquals("Play", centerText.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testKeycode3DoesNotCycleSpeedInPhotoMode() {
        val message = createTestMessage(MediaType.PHOTO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        val key3Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)
        dialog.dispatchKeyEvent(key3Event)

        assertEquals(1.0f, dialog.playbackSpeed, 0.001f)
        dialog.dismiss()
    }

    @Test
    fun testApplyPlaybackSpeedWithMockMediaPlayer() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})

        val mockMediaPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)

        dialog.mediaPlayer = mockMediaPlayer
        dialog.sdkVersion = android.os.Build.VERSION_CODES.M

        dialog.cyclePlaybackSpeed()
        verify(mockParams).setSpeed(1.25f)
        verify(mockMediaPlayer).playbackParams = mockParams
    }

    @Test
    fun testApplyPlaybackSpeedHandlesExceptionGracefully() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})

        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.playbackParams).thenThrow(IllegalStateException("Driver error"))

        dialog.mediaPlayer = mockMediaPlayer
        dialog.sdkVersion = android.os.Build.VERSION_CODES.M

        // Should not throw
        dialog.cyclePlaybackSpeed()
        assertEquals(1.25f, dialog.playbackSpeed, 0.001f)
    }

    @Test
    fun setupPhoto_withValidFile_loadsBitmapAsynchronously() {
        val message =
            MessageModel(
                id = 1,
                chatId = 100,
                senderName = "Test Sender",
                text = "Photo Test",
                time = "10:00 AM",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = samplePhotoFile.absolutePath,
                mediaFileId = 1234,
            )

        val dialog =
            MediaViewerDialog(
                context = context,
                message = message,
                onSaveMedia = {},
                onRequestDownload = {},
            )

        dialog.show()

        val ivPhoto = dialog.findViewById<ImageView>(R.id.iv_viewer_photo)
        val tvStatus = dialog.findViewById<TextView>(R.id.tv_viewer_status)

        // Execute background coroutine tasks and main looper tasks
        val startTime = System.currentTimeMillis()
        while (ivPhoto.visibility != View.VISIBLE && System.currentTimeMillis() - startTime < 3000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertEquals(View.VISIBLE, ivPhoto.visibility)
        assertEquals(View.GONE, tvStatus.visibility)
        assertNotNull(ivPhoto.drawable)

        dialog.dismiss()
    }

    @Test
    fun setupPhoto_withMissingFile_showsDownloadingStatus() {
        val missingPath = File(tempFolder.root, "missing_photo.jpg").absolutePath
        val message =
            MessageModel(
                id = 2,
                chatId = 100,
                senderName = "Test Sender",
                text = "Missing Photo",
                time = "10:00 AM",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = missingPath,
                mediaFileId = 5678,
            )

        var downloadFileId = 0
        val dialog =
            MediaViewerDialog(
                context = context,
                message = message,
                onSaveMedia = {},
                onRequestDownload = { downloadFileId = it },
            )

        dialog.show()

        val ivPhoto = dialog.findViewById<ImageView>(R.id.iv_viewer_photo)
        val tvStatus = dialog.findViewById<TextView>(R.id.tv_viewer_status)

        val startTime = System.currentTimeMillis()
        while (downloadFileId == 0 && System.currentTimeMillis() - startTime < 3000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertEquals(View.GONE, ivPhoto.visibility)
        assertEquals(View.VISIBLE, tvStatus.visibility)
        assertEquals(5678, downloadFileId)

        dialog.dismiss()
    }

    @Test
    fun dialogStop_cancelsBackgroundDecodingJobsSafely() {
        val message =
            MessageModel(
                id = 3,
                chatId = 100,
                senderName = "Test Sender",
                text = "Photo Cancel Test",
                time = "10:00 AM",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = samplePhotoFile.absolutePath,
                mediaFileId = 999,
            )

        val dialog =
            MediaViewerDialog(
                context = context,
                message = message,
                onSaveMedia = {},
                onRequestDownload = {},
            )

        dialog.show()
        // Immediately dismiss dialog before background coroutines finish
        dialog.dismiss()

        shadowOf(android.os.Looper.getMainLooper()).idle()
        // Should close cleanly without crashing or updating dismissed views
    }

    @Test
    fun testProgressLayoutVisibility_videoAndAnimation_visibleWhenFileExists() {
        val sampleVideoFile = tempFolder.newFile("sample_video.mp4")
        FileOutputStream(sampleVideoFile).use { it.write("fake video content".toByteArray()) }

        val videoMessage =
            MessageModel(
                id = 10,
                chatId = 100,
                senderName = "Test",
                text = "Video test",
                time = "10:00 AM",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                mediaFilePath = sampleVideoFile.absolutePath,
            )

        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        dialog.show()

        val layoutProgress = dialog.findViewById<View>(R.id.layout_viewer_progress)
        assertNotNull(layoutProgress)
        val startTime = System.currentTimeMillis()
        while (layoutProgress.visibility != View.VISIBLE && System.currentTimeMillis() - startTime < 3000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(View.VISIBLE, layoutProgress.visibility)

        dialog.dismiss()
    }

    @Test
    fun openViewerUsesDownloadedPathWithoutBeingReopened() {
        val pending = samplePhotoMessage.copy(mediaFileId = 7, mediaFilePath = null)
        val updates = kotlinx.coroutines.flow.MutableStateFlow(mapOf(100L to listOf(pending)))
        var saved: MessageModel? = null
        var downloadRequests = 0
        val dialog = MediaViewerDialog(context, pending, { saved = it }, { downloadRequests++ }, updates)
        dialog.show()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        updates.value = mapOf(100L to listOf(pending.copy(mediaFilePath = samplePhotoFile.absolutePath)))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals(samplePhotoFile.absolutePath, saved?.mediaFilePath)
        assertEquals(1, downloadRequests)
        dialog.dismiss()
    }

    @Test
    fun testProgressLayoutVisibility_photoAndSticker_gone() {
        val photoMessage =
            MessageModel(
                id = 11,
                chatId = 100,
                senderName = "Test",
                text = "Photo test",
                time = "10:00 AM",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = samplePhotoFile.absolutePath,
            )

        val dialog = MediaViewerDialog(context, photoMessage, {}, {})
        dialog.show()

        val layoutProgress = dialog.findViewById<View>(R.id.layout_viewer_progress)
        assertNotNull(layoutProgress)
        assertEquals(View.GONE, layoutProgress.visibility)

        dialog.dismiss()
    }

    @Test
    fun testFormatTimeMs_formatsMinutesAndSecondsAccurately() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})

        assertEquals("00:00", dialog.formatTimeMs(0))
        assertEquals("00:05", dialog.formatTimeMs(5000))
        assertEquals("01:05", dialog.formatTimeMs(65000))
        assertEquals("10:00", dialog.formatTimeMs(600000))
        assertEquals("00:00", dialog.formatTimeMs(-1000))
    }

    @Test
    fun testUpdateProgressUI_withValidDuration_updatesProgressBarAndText() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        val pb = dialog.findViewById<ProgressBar>(R.id.pb_viewer_progress)
        val tv = dialog.findViewById<TextView>(R.id.tv_viewer_time)

        dialog.updateProgressUI(currentMs = 15000, totalMs = 60000)

        assertEquals(60000, pb.max)
        assertEquals(15000, pb.progress)
        assertEquals("00:15 / 01:00", tv.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testUpdateProgressUI_withZeroOrNegativeDuration_showsFallback() {
        val message = createTestMessage(MediaType.VIDEO)
        val dialog = MediaViewerDialog(context, message, {}, {})
        dialog.show()

        val pb = dialog.findViewById<ProgressBar>(R.id.pb_viewer_progress)
        val tv = dialog.findViewById<TextView>(R.id.tv_viewer_time)

        dialog.updateProgressUI(currentMs = 0, totalMs = 0)

        assertEquals(100, pb.max)
        assertEquals(0, pb.progress)
        assertEquals("0:00 / 0:00", tv.text.toString())

        dialog.updateProgressUI(currentMs = 5000, totalMs = -1)

        assertEquals(100, pb.max)
        assertEquals(0, pb.progress)
        assertEquals("0:00 / 0:00", tv.text.toString())

        dialog.dismiss()
    }

    @Test
    fun webmStickerUsesVideoDownloadPath() {
        val pending = samplePhotoMessage.copy(mediaType = MediaType.STICKER, mediaFileId = 7, mediaFilePath = null, stickerFormat = "webm")
        val dialog = MediaViewerDialog(context, pending, {}, {})
        dialog.show()
        val status = dialog.findViewById<TextView>(R.id.tv_viewer_status)
        assertTrue(status.text.toString().contains("video/GIF"))
        dialog.dismiss()
    }

    @Test
    fun testFooterActionButtonsExistAndAreFocusable() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        val btnZoomIn = dialog.findViewById<View>(R.id.btn_zoom_in)
        val btnZoomOut = dialog.findViewById<View>(R.id.btn_zoom_out)
        val btnPanLeft = dialog.findViewById<View>(R.id.btn_pan_left)
        val btnPanRight = dialog.findViewById<View>(R.id.btn_pan_right)
        val btnReset = dialog.findViewById<View>(R.id.btn_reset)
        val btnSave = dialog.findViewById<View>(R.id.btn_save)

        assertNotNull(btnZoomIn)
        assertNotNull(btnZoomOut)
        assertNotNull(btnPanLeft)
        assertNotNull(btnPanRight)
        assertNotNull(btnReset)
        assertNotNull(btnSave)

        assertTrue(btnZoomIn.isFocusable)
        assertTrue(btnZoomOut.isFocusable)
        assertTrue(btnPanLeft.isFocusable)
        assertTrue(btnPanRight.isFocusable)
        assertTrue(btnReset.isFocusable)
        assertTrue(btnSave.isFocusable)

        dialog.dismiss()
    }

    @Test
    fun testFooterActionButtonsPerformZoomPanResetSave() {
        var savedMessage: MessageModel? = null
        val dialog = MediaViewerDialog(context, samplePhotoMessage, { savedMessage = it }, {})
        dialog.show()

        val btnZoomIn = dialog.findViewById<View>(R.id.btn_zoom_in)
        val btnZoomOut = dialog.findViewById<View>(R.id.btn_zoom_out)
        val btnPanLeft = dialog.findViewById<View>(R.id.btn_pan_left)
        val btnPanRight = dialog.findViewById<View>(R.id.btn_pan_right)
        val btnReset = dialog.findViewById<View>(R.id.btn_reset)
        val btnSave = dialog.findViewById<View>(R.id.btn_save)

        // Initial state
        assertEquals(1.0f, dialog.zoomLevel)
        assertEquals(0f, dialog.panX)

        // Click Zoom In
        btnZoomIn.performClick()
        assertEquals(1.5f, dialog.zoomLevel)

        // Click Pan Left
        btnPanLeft.performClick()
        assertEquals(48f, dialog.panX)

        // Click Pan Right
        btnPanRight.performClick()
        assertEquals(0f, dialog.panX)

        // Click Reset
        btnPanLeft.performClick()
        assertEquals(48f, dialog.panX)
        btnReset.performClick()
        assertEquals(1.0f, dialog.zoomLevel)
        assertEquals(0f, dialog.panX)

        // Click Zoom Out
        btnZoomIn.performClick()
        assertEquals(1.5f, dialog.zoomLevel)
        btnZoomOut.performClick()
        assertEquals(1.0f, dialog.zoomLevel)

        // Click Save
        btnSave.performClick()
        assertEquals(samplePhotoMessage.id, savedMessage?.id)

        dialog.dismiss()
    }

    @Test
    fun testOnScreenControlButtonsInPhotoMode() {
        var savedMessage: MessageModel? = null
        val dialog = MediaViewerDialog(context, samplePhotoMessage, { savedMessage = it }, {})
        dialog.show()

        val layoutControls = dialog.findViewById<View>(R.id.layout_viewer_controls)
        val layoutFooterActions = dialog.findViewById<View>(R.id.layout_viewer_footer_actions)
        val btnZoomIn = dialog.findViewById<android.widget.Button>(R.id.btn_zoom_in)
        val btnZoomOut = dialog.findViewById<android.widget.Button>(R.id.btn_zoom_out)
        val btnReset = dialog.findViewById<android.widget.Button>(R.id.btn_reset)
        val btnSave = dialog.findViewById<android.widget.Button>(R.id.btn_save)

        val btnPlayPause = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_play_pause)
        val btnSpeed = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_speed)
        val btnVideoSave = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_save)

        assertNotNull(btnZoomIn)
        assertNotNull(btnZoomOut)
        assertNotNull(btnReset)
        assertNotNull(btnSave)

        assertEquals(View.GONE, layoutControls.visibility)
        assertEquals(View.VISIBLE, layoutFooterActions.visibility)
        assertEquals(View.VISIBLE, btnZoomIn.visibility)
        assertEquals(View.VISIBLE, btnZoomOut.visibility)
        assertEquals(View.VISIBLE, btnReset.visibility)
        assertEquals(View.VISIBLE, btnSave.visibility)

        assertEquals(View.GONE, btnPlayPause.visibility)
        assertEquals(View.GONE, btnSpeed.visibility)
        assertEquals(View.GONE, btnVideoSave.visibility)

        assertTrue("btnZoomIn should be focusable", btnZoomIn.isFocusable)
        assertTrue("btnSave should be focusable", btnSave.isFocusable)

        // Click Zoom In button
        assertEquals(1.0f, dialog.zoomLevel)
        btnZoomIn.performClick()
        assertTrue(dialog.zoomLevel > 1.0f)
        val zoomedDesc = ContentDescriptionFormatter.getZoomDescription(context, dialog.zoomLevel)
        assertEquals(zoomedDesc, ViewCompat.getStateDescription(btnZoomIn)?.toString())
        assertEquals(zoomedDesc, ViewCompat.getStateDescription(btnZoomOut)?.toString())
        assertEquals(zoomedDesc, ViewCompat.getStateDescription(btnReset)?.toString())

        // Click Reset button
        btnReset.performClick()
        assertEquals(1.0f, dialog.zoomLevel)

        // Click Save button
        btnSave.performClick()
        assertEquals(samplePhotoMessage.id, savedMessage?.id)

        dialog.dismiss()
    }

    @Test
    fun testOnScreenControlButtonsInVideoMode() {
        val videoFile = tempFolder.newFile("video_controls.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val videoMessage = createTestMessage(MediaType.VIDEO).copy(mediaFilePath = videoFile.absolutePath)
        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        dialog.show()

        val layoutControls = dialog.findViewById<View>(R.id.layout_viewer_controls)
        val layoutFooterActions = dialog.findViewById<View>(R.id.layout_viewer_footer_actions)
        val btnZoomIn = dialog.findViewById<android.widget.Button>(R.id.btn_zoom_in)
        val btnPlayPause = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_play_pause)
        val btnRewind = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_rewind)
        val btnFastForward = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_fast_forward)
        val btnSpeed = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_speed)
        val btnSave = dialog.findViewById<android.widget.Button>(R.id.btn_viewer_save)

        assertEquals(View.VISIBLE, layoutControls.visibility)
        assertEquals(View.GONE, layoutFooterActions.visibility)
        assertEquals(View.GONE, btnZoomIn.visibility)

        assertEquals(View.VISIBLE, btnPlayPause.visibility)
        assertEquals(View.VISIBLE, btnRewind.visibility)
        assertEquals(View.VISIBLE, btnFastForward.visibility)
        assertEquals(View.VISIBLE, btnSpeed.visibility)
        assertEquals(View.VISIBLE, btnSave.visibility)

        assertTrue("btnPlayPause should be focusable", btnPlayPause.isFocusable)
        assertTrue("btnSpeed should be focusable", btnSpeed.isFocusable)

        // Click Speed button
        assertEquals(1.0f, dialog.playbackSpeed, 0.001f)
        btnSpeed.performClick()
        assertEquals(1.25f, dialog.playbackSpeed, 0.001f)
        assertEquals("1.25x", btnSpeed.text.toString())

        dialog.dismiss()
    }

    @Test
    fun dispatchKeyEvent_dpadNavigationAcrossFooterButtons_updatesCenterSoftkeyEveryStep() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Zoom +", centerSoftkey.text.toString())

        val expectedFooterSteps =
            listOf(
                R.id.btn_zoom_in to "Zoom +",
                R.id.btn_zoom_out to "Zoom -",
                R.id.btn_pan_left to "Pan ◀",
                R.id.btn_pan_right to "Pan ▶",
                R.id.btn_pan_up to "Pan ▲",
                R.id.btn_pan_down to "Pan ▼",
                R.id.btn_reset to "Reset",
                R.id.btn_save to "Save",
            )

        expectedFooterSteps.forEachIndexed { index, (buttonId, expectedLabel) ->
            if (index > 0) {
                assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            }
            assertTrue("Expected button $expectedLabel to be focused", dialog.findViewById<View>(buttonId).isFocused)
            assertEquals(expectedLabel, centerSoftkey.text.toString())
        }

        // Walk back left one step to Reset
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(dialog.findViewById<View>(R.id.btn_reset).isFocused)
        assertEquals("Reset", centerSoftkey.text.toString())

        // Up and Down stay on Reset since photo mode has a single button row
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.findViewById<View>(R.id.btn_reset).isFocused)
        assertEquals("Reset", centerSoftkey.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.findViewById<View>(R.id.btn_reset).isFocused)
        assertEquals("Reset", centerSoftkey.text.toString())

        dialog.dismiss()
    }

    @Test
    fun videoMediaModes_hideAllFooterPhotoButtons_andShowVideoControls() {
        val footerIds =
            listOf(
                R.id.btn_zoom_in,
                R.id.btn_zoom_out,
                R.id.btn_pan_left,
                R.id.btn_pan_right,
                R.id.btn_pan_up,
                R.id.btn_pan_down,
                R.id.btn_reset,
                R.id.btn_save,
            )
        val videoFile = tempFolder.newFile("video_modes.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val videoMessages =
            listOf(
                createTestMessage(MediaType.VIDEO).copy(mediaFilePath = videoFile.absolutePath),
                createTestMessage(MediaType.ANIMATION).copy(mediaFilePath = videoFile.absolutePath),
                samplePhotoMessage.copy(mediaType = MediaType.STICKER, mediaFilePath = videoFile.absolutePath, stickerFormat = "webm"),
                samplePhotoMessage.copy(
                    mediaType = MediaType.PAID_MEDIA,
                    mediaFilePath = videoFile.absolutePath,
                    isPaidMediaLocked = false,
                    mediaMimeType = "video/mp4",
                ),
            )

        videoMessages.forEach { msg ->
            val dialog = MediaViewerDialog(context, msg, {}, {})
            dialog.show()

            assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
            assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
            footerIds.forEach { id ->
                assertEquals("Footer button should be GONE for ${msg.mediaType}", View.GONE, dialog.findViewById<View>(id).visibility)
            }
            assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_play_pause).visibility)

            // D-pad Down stays on Row 1 since Row 2 is hidden
            val playPause = dialog.findViewById<View>(R.id.btn_viewer_play_pause)
            assertTrue(playPause.isFocused)
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            assertTrue(playPause.isFocused)

            dialog.dismiss()
        }
    }

    @Test
    fun videoViewGifErrorFallback_boundsCoilDecodeSizeToDisplayMetrics() {
        val animFile = tempFolder.newFile("looping_anim.mp4")
        animFile.writeBytes(byteArrayOf(0, 1, 2, 3))

        val recordedRequests = mutableListOf<ImageRequest>()
        val recordedSizes = mutableListOf<Size>()
        val recordingLoader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .eventListener(
                    object : EventListener {
                        override fun onStart(request: ImageRequest) {
                            recordedRequests.add(request)
                        }

                        override fun resolveSizeEnd(
                            request: ImageRequest,
                            size: Size,
                        ) {
                            recordedSizes.add(size)
                        }
                    },
                )
                .build()

        val previousLoader = Coil.imageLoader(context)
        Coil.setImageLoader(recordingLoader)
        try {
            val animMessage =
                samplePhotoMessage.copy(
                    mediaType = MediaType.ANIMATION,
                    mediaFilePath = animFile.absolutePath,
                )
            val dialog = MediaViewerDialog(context, animMessage, {}, {})
            dialog.show()
            shadowOf(Looper.getMainLooper()).idle()

            val vvVideo = dialog.findViewById<VideoView>(R.id.vv_viewer_video)
            assertNotNull(vvVideo)
            val waitStart = System.currentTimeMillis()
            while (shadowOf(vvVideo).onErrorListener == null && System.currentTimeMillis() - waitStart < 3000) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            val errorListener = shadowOf(vvVideo).onErrorListener
            assertNotNull("VideoView error listener should be registered for ANIMATION", errorListener)
            errorListener.onError(null, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
            shadowOf(Looper.getMainLooper()).idle()

            val expectedWidth = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val expectedHeight = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            assertTrue("Expected Coil fallback request on VideoView error", recordedRequests.isNotEmpty())
            assertEquals(animFile, recordedRequests.first().data)
            assertTrue("Expected resolved decode size on GIF error fallback", recordedSizes.isNotEmpty())
            assertEquals(Dimension.Pixels(expectedWidth), recordedSizes.first().width)
            assertEquals(Dimension.Pixels(expectedHeight), recordedSizes.first().height)

            dialog.dismiss()
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
        }
    }

    @Test
    fun onOptionsBindsLeftSoftkeyAndMenuKeyToActionsWhilePreservingStepping() {
        var optionsCalls = 0
        var lastStep = 0
        val dialog =
            MediaViewerDialog(
                context = context,
                message = samplePhotoMessage,
                onSaveMedia = {},
                onRequestDownload = {},
                onStepAdjacent = { delta ->
                    lastStep = delta
                    true
                },
                onOptions = { optionsCalls++ },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val leftSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val rightSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Actions", leftSoftkey.text.toString())
        assertEquals("Back", rightSoftkey.text.toString())

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(1, optionsCalls)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU)))
        assertEquals(2, optionsCalls)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, lastStep)

        dialog.dismiss()
    }

    @Test
    fun dispatchKeyEvent_stageModeStorySteppingAndTouchscreenClicks_keepButtonsUnfocused() {
        val steppedDeltas = mutableListOf<Int>()
        var savedMessage: MessageModel? = null
        val dialog =
            MediaViewerDialog(
                context = context,
                message = samplePhotoMessage,
                onSaveMedia = { savedMessage = it },
                onRequestDownload = {},
                onStepAdjacent = { delta ->
                    steppedDeltas.add(delta)
                    true
                },
            )
        dialog.show()

        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val btnZoomIn = dialog.findViewById<View>(R.id.btn_zoom_in)
        val btnZoomOut = dialog.findViewById<View>(R.id.btn_zoom_out)
        val btnSave = dialog.findViewById<View>(R.id.btn_save)
        assertEquals("Zoom", centerSoftkey.text.toString())
        assertFalse(btnZoomIn.isFocused)

        // Story stepping via dispatchKeyEvent runs once per press and swallows ACTION_UP without focusing buttons
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(listOf(1, -1), steppedDeltas)
        assertEquals(null, dialog.currentFocus)
        assertEquals("Zoom", centerSoftkey.text.toString())

        // Enter button mode, move focus, then exit back to stage mode: touch-mode focusability resets
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))
        assertTrue(btnZoomIn.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(btnZoomOut.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))
        assertEquals(null, dialog.currentFocus)
        assertFalse(btnZoomIn.isFocusableInTouchMode)
        assertFalse(btnZoomOut.isFocusableInTouchMode)
        assertFalse(btnSave.isFocusableInTouchMode)
        assertTrue(btnSave.isFocusable)

        // Touchscreen tap on a visible button fires click listener without keeping focus
        assertTrue(btnSave.performClick())
        assertEquals(samplePhotoMessage.id, savedMessage?.id)
        assertEquals(null, dialog.currentFocus)
        assertFalse(btnSave.isFocused)

        dialog.dismiss()
    }

    @Test
    fun gifAnimationDocumentGifAndDecodeFallback_alignControlsSoftkeysFocusAndKeys() {
        val gifFile = tempFolder.newFile("funny.gif").apply { writeBytes(samplePhotoFile.readBytes()) }
        val gifDialog = MediaViewerDialog(context, samplePhotoMessage.copy(mediaType = MediaType.ANIMATION, mediaFilePath = gifFile.absolutePath), {}, {})
        gifDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, gifDialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.VISIBLE, gifDialog.findViewById<View>(R.id.btn_zoom_in).visibility)
        assertEquals(View.GONE, gifDialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertTrue(gifDialog.findViewById<View>(R.id.btn_zoom_in).isFocused)
        assertEquals("Zoom", gifDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Back", gifDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
        val badge = gifDialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
        assertEquals("LOOP", badge.text.toString())

        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_STAR, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals(1.5f, gifDialog.zoomLevel, 0.001f)
        assertEquals("1.5x", badge.text.toString())
        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(-48f, gifDialog.panX, 0.001f)
        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_8, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8)))
        assertEquals("LOOP", badge.text.toString())
        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(gifDialog.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertEquals(1.0f, gifDialog.zoomLevel, 0.001f)
        assertEquals("LOOP", badge.text.toString())
        gifDialog.dismiss()

        val mp4File = tempFolder.newFile("loop_doc.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(15)
        `when`(mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(8)
        val docMsg = samplePhotoMessage.copy(mediaType = MediaType.DOCUMENT, mediaMimeType = "image/gif", mediaFilePath = mp4File.absolutePath)
        val docDialog = MediaViewerDialog(context, docMsg, {}, {}).apply { audioManager = mockAudioManager }
        docDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, docDialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, docDialog.findViewById<View>(R.id.btn_viewer_play_pause).visibility)
        assertEquals(View.GONE, docDialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertTrue(docDialog.findViewById<View>(R.id.btn_viewer_play_pause).isFocused)
        assertEquals("Restart", docDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertEquals(1.25f, docDialog.playbackSpeed, 0.001f)
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_STAR, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_6, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6)))
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(docDialog.onKeyDown(KeyEvent.KEYCODE_0, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        docDialog.dismiss()

        val animDialog = MediaViewerDialog(context, samplePhotoMessage.copy(mediaType = MediaType.ANIMATION, mediaFilePath = mp4File.absolutePath), {}, {})
        animDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        val vvVideo = animDialog.findViewById<VideoView>(R.id.vv_viewer_video)
        val waitStart = System.currentTimeMillis()
        while (shadowOf(vvVideo).onErrorListener == null && System.currentTimeMillis() - waitStart < 3000) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(animDialog.findViewById<View>(R.id.btn_viewer_play_pause).isFocused)
        assertNotNull(shadowOf(vvVideo).onErrorListener)
        shadowOf(vvVideo).onErrorListener.onError(null, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, animDialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, animDialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertTrue("Focus should move to a visible footer button", animDialog.findViewById<View>(R.id.btn_zoom_in).isFocused)
        assertEquals("Zoom", animDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertTrue(animDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals(1.5f, animDialog.zoomLevel, 0.001f)
        animDialog.dismiss()
    }
}
