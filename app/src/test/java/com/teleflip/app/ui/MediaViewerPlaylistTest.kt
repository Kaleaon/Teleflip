package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.TextView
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
}
