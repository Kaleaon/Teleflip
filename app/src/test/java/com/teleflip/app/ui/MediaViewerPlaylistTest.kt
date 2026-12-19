package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidMediaItem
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

// Playlist stepping tests split out of MediaViewerDialogTest, which
// crossed detekt's TooManyFunctions threshold (41/40, CI #1124).
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerPlaylistTest {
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

    private fun galleryMessage(
        id: Long,
        name: String,
        mediaType: MediaType = MediaType.PHOTO,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 0L,
            senderName = "",
            text = name,
            time = "",
            isOutbound = false,
            mediaType = mediaType,
            mediaFilePath = samplePhotoFile.absolutePath,
            mediaFileId = 0,
        )

    private fun galleryPlaylist(): List<MessageModel> =
        listOf(
            galleryMessage(1, "a.jpg"),
            galleryMessage(2, "b.jpg"),
            galleryMessage(3, "c.gif", MediaType.ANIMATION),
        )

    @Test
    fun stepPicture_withoutPlaylist_returnsFalse() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        assertFalse(dialog.stepPicture(1))
        assertFalse(dialog.stepPicture(-1))
        assertEquals(0, dialog.playlistIndex)

        dialog.dismiss()
    }

    @Test
    fun stepPicture_stepsThroughPlaylistAndStaysPutAtEnds() {
        val playlist = galleryPlaylist()
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 0)
        dialog.show()

        val caption = dialog.findViewById<TextView>(R.id.tv_viewer_caption)
        assertEquals("a.jpg", caption.text.toString())

        assertTrue(dialog.stepPicture(1))
        assertEquals(1, dialog.playlistIndex)
        assertEquals("b.jpg", caption.text.toString())

        assertTrue(dialog.stepPicture(1))
        assertEquals(2, dialog.playlistIndex)
        assertEquals("c.gif", caption.text.toString())

        // Stay-put at the last picture.
        assertTrue(dialog.stepPicture(1))
        assertEquals(2, dialog.playlistIndex)
        assertEquals("c.gif", caption.text.toString())

        assertTrue(dialog.stepPicture(-1))
        assertEquals(1, dialog.playlistIndex)

        assertTrue(dialog.stepPicture(-1))
        assertEquals(0, dialog.playlistIndex)
        assertEquals("a.jpg", caption.text.toString())

        // Stay-put at the first picture.
        assertTrue(dialog.stepPicture(-1))
        assertEquals(0, dialog.playlistIndex)

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_7and9_stepThroughPlaylist() {
        val playlist = galleryPlaylist()
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 1)
        dialog.show()

        assertEquals(1, dialog.playlistIndex)

        val key9 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_9, key9))
        assertEquals(2, dialog.playlistIndex)

        val key7 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_7, key7))
        assertEquals(1, dialog.playlistIndex)

        dialog.dismiss()
    }

    @Test
    fun onKeyDown_7and9_notConsumedWithoutPlaylist() {
        val dialog = MediaViewerDialog(context, samplePhotoMessage, {}, {})
        dialog.show()

        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_9, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9)))
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_7, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))

        dialog.dismiss()
    }

    @Test
    fun stepPicture_resetsZoomOnStep() {
        val playlist = galleryPlaylist()
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 0)
        dialog.show()

        dialog.cycleZoomIn()
        assertEquals(1.5f, dialog.zoomLevel)

        assertTrue(dialog.stepPicture(1))
        assertEquals(1.0f, dialog.zoomLevel)
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)

        dialog.dismiss()
    }

    @Test
    fun playlistPosition_outOfRange_clampsIntoRange() {
        val playlist = galleryPlaylist()
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 99)
        assertEquals(2, dialog.playlistIndex)
        dialog.show()
        val caption = dialog.findViewById<TextView>(R.id.tv_viewer_caption)
        assertEquals("c.gif", caption.text.toString())
        dialog.dismiss()
    }

    @Test
    fun buildPaidMediaPlaylist_buildsItemsOnlyForUnlockedBundles() {
        val items =
            listOf(
                PaidMediaItem(fileId = 10, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                PaidMediaItem(fileId = 11, filePath = null, mimeType = "video/mp4", isVideo = true, durationSeconds = 12),
            )
        val unlockedBundle =
            samplePhotoMessage.copy(
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = false,
                paidMediaCount = 2,
                paidMediaItems = items,
            )
        val lockedBundle = unlockedBundle.copy(isPaidMediaLocked = true)
        val singleItem = unlockedBundle.copy(paidMediaCount = 1, paidMediaItems = listOf(items[0]))

        assertTrue(buildPaidMediaPlaylist(lockedBundle).isEmpty())
        assertTrue(buildPaidMediaPlaylist(singleItem).isEmpty())

        val playlist = buildPaidMediaPlaylist(unlockedBundle)
        assertEquals(2, playlist.size)
        assertEquals(10, playlist[0].mediaFileId)
        assertEquals("", playlist[0].mediaMimeType)
        assertEquals(11, playlist[1].mediaFileId)
        assertEquals("video/mp4", playlist[1].mediaMimeType)
        assertEquals(12, playlist[1].durationSeconds)
    }

    @Test
    fun paidMediaPlaylist_stepsWith7and9_updatesTitleAndMixedControls() {
        val videoFile = tempFolder.newFile("paid_item.mp4").apply { writeText("video") }
        val bundle =
            samplePhotoMessage.copy(
                id = 50L,
                chatId = 500L,
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = false,
                paidMediaCount = 3,
                paidMediaItems =
                    listOf(
                        PaidMediaItem(fileId = 101, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                        PaidMediaItem(fileId = 102, filePath = videoFile.absolutePath, mimeType = "video/mp4", isVideo = true, durationSeconds = 10),
                        PaidMediaItem(fileId = 103, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                    ),
            )
        val playlist = buildPaidMediaPlaylist(bundle)
        val dialog = MediaViewerDialog(context, bundle, {}, {}, playlist = playlist, playlistPosition = 0)
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_viewer_title)
        assertEquals("🔓 Unlocked Paid Media (1/3)", title.text.toString())
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_zoom_in).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.btn_viewer_play_pause).visibility)
        assertTrue(dialog.findViewById<View>(R.id.btn_zoom_in).isFocused)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_9, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9)))
        assertEquals(1, dialog.playlistIndex)
        assertEquals("🔓 Unlocked Paid Media (2/3)", title.text.toString())
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_play_pause).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.btn_zoom_in).visibility)
        assertTrue(dialog.findViewById<View>(R.id.btn_viewer_play_pause).isFocused)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_9, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9)))
        assertEquals(2, dialog.playlistIndex)
        assertEquals("🔓 Unlocked Paid Media (3/3)", title.text.toString())
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_zoom_in).visibility)
        assertTrue(dialog.findViewById<View>(R.id.btn_zoom_in).isFocused)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_7, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertEquals(1, dialog.playlistIndex)
        assertEquals("🔓 Unlocked Paid Media (2/3)", title.text.toString())

        dialog.dismiss()
    }

    @Test
    fun paidMediaPlaylist_updateMessagePreservesPlaylistIndexAndRefreshesDownloadedPath() {
        val secondPhotoFile = tempFolder.newFile("paid_second.jpg")
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        FileOutputStream(secondPhotoFile).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }

        val initialBundle =
            samplePhotoMessage.copy(
                id = 60L,
                chatId = 600L,
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = false,
                paidMediaCount = 2,
                paidMediaItems =
                    listOf(
                        PaidMediaItem(fileId = 201, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                        PaidMediaItem(fileId = 202, filePath = null, mimeType = "", isVideo = false),
                    ),
            )
        val requestedDownloads = mutableListOf<Int>()
        val dialog =
            MediaViewerDialog(
                context = context,
                message = initialBundle,
                onSaveMedia = {},
                onRequestDownload = { requestedDownloads.add(it) },
                playlist = buildPaidMediaPlaylist(initialBundle),
                playlistPosition = 0,
            )
        dialog.show()

        assertTrue(dialog.stepPicture(1))
        assertEquals(1, dialog.playlistIndex)
        assertTrue(requestedDownloads.contains(202))
        val status = dialog.findViewById<TextView>(R.id.tv_viewer_status)
        assertTrue(status.text.toString().contains("Downloading"))

        val updatedBundle =
            initialBundle.copy(
                paidMediaItems =
                    listOf(
                        initialBundle.paidMediaItems[0],
                        initialBundle.paidMediaItems[1].copy(filePath = secondPhotoFile.absolutePath),
                    ),
            )
        dialog.updateMessage(updatedBundle)

        val waitStart = System.currentTimeMillis()
        while (status.text.toString().contains("Downloading") && System.currentTimeMillis() - waitStart < 3000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertEquals(1, dialog.playlistIndex)
        val title = dialog.findViewById<TextView>(R.id.tv_viewer_title)
        assertEquals("🔓 Unlocked Paid Media (2/2)", title.text.toString())
        assertFalse(status.text.toString().contains("Downloading"))

        dialog.dismiss()
    }

    @Test
    fun paidMediaPlaylist_steppingAwayFromVideoSavesResumeAndAbandonsAudioFocus() {
        val videoFile = tempFolder.newFile("paid_resume_video.mp4").apply { writeText("video") }
        val bundle =
            samplePhotoMessage.copy(
                id = 70L,
                chatId = 700L,
                mediaType = MediaType.PAID_MEDIA,
                isPaidMediaLocked = false,
                paidMediaCount = 2,
                paidMediaItems =
                    listOf(
                        PaidMediaItem(fileId = 301, filePath = videoFile.absolutePath, mimeType = "video/mp4", isVideo = true, durationSeconds = 120),
                        PaidMediaItem(fileId = 302, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                    ),
            )
        val dialog =
            MediaViewerDialog(
                context = context,
                message = bundle,
                onSaveMedia = {},
                onRequestDownload = {},
                playlist = buildPaidMediaPlaylist(bundle),
                playlistPosition = 0,
            )
        val audioManager = mock(AudioManager::class.java)
        dialog.audioManager = audioManager
        dialog.show()

        val videoView = dialog.findViewById<VideoView>(R.id.vv_viewer_video)
        val mockPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        shadowOf(videoView).onPreparedListener?.onPrepared(mockPlayer)
        shadowOf(videoView).setDuration(120_000)
        videoView.seekTo(30_000)

        assertTrue(dialog.stepPicture(1))
        assertEquals(1, dialog.playlistIndex)

        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        assertEquals(30_000, prefs.getInt("video_resume_301", 0))
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_viewer_controls).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_footer_actions).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_zoom_in).visibility)

        dialog.dismiss()
    }
}
