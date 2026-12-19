package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerUnifiedSteppingTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var samplePhotoFile: File
    private lateinit var sampleVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)

        samplePhotoFile = tempFolder.newFile("photo.jpg")
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(samplePhotoFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        sampleVideoFile = tempFolder.newFile("clip.mp4").apply { writeText("video") }
    }

    private fun mediaMessage(
        id: Long,
        mediaType: MediaType,
        text: String = "",
        filePath: String? = samplePhotoFile.absolutePath,
        fileId: Int = id.toInt(),
        mimeType: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 100L,
            senderName = "Alice",
            text = text,
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaFilePath = filePath,
            mediaFileId = fileId,
            mediaMimeType = mimeType,
        )

    @Test
    fun renderMedia_showsPositionCounterForAllMediaTypesInMultiItemPlaylist() {
        val playlist =
            listOf(
                mediaMessage(1L, MediaType.PHOTO, text = "Trail"),
                mediaMessage(2L, MediaType.VIDEO, filePath = sampleVideoFile.absolutePath),
                mediaMessage(3L, MediaType.ANIMATION, filePath = sampleVideoFile.absolutePath),
                mediaMessage(4L, MediaType.DOCUMENT, mimeType = "image/png"),
            )
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 0)
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_viewer_title)
        assertEquals("📷 Photo Viewer (1/4)", title.text.toString())

        assertTrue(dialog.stepPicture(1))
        assertEquals("📹 Video Player (2/4)", title.text.toString())

        assertTrue(dialog.stepPicture(1))
        assertEquals("🎞️ GIF Viewer (3/4)", title.text.toString())

        assertTrue(dialog.stepPicture(1))
        assertEquals("📷 Photo Viewer (4/4)", title.text.toString())

        dialog.dismiss()
    }

    @Test
    fun prevAndNextButtons_visibleOnlyForMultiItemPlaylistAndStepWithFocusLabels() {
        val single = mediaMessage(1L, MediaType.PHOTO, text = "Only")
        val singleDialog = MediaViewerDialog(context, single, {}, {})
        singleDialog.show()
        assertEquals(View.GONE, singleDialog.findViewById<View>(R.id.btn_viewer_prev).visibility)
        assertEquals(View.GONE, singleDialog.findViewById<View>(R.id.btn_viewer_next).visibility)
        assertEquals("📷 Photo Viewer", singleDialog.findViewById<TextView>(R.id.tv_viewer_title).text.toString())
        singleDialog.dismiss()

        val playlist =
            listOf(
                mediaMessage(1L, MediaType.PHOTO, text = "First"),
                mediaMessage(2L, MediaType.PHOTO, text = "Second"),
                mediaMessage(3L, MediaType.PHOTO, text = "Third"),
            )
        val dialog = MediaViewerDialog(context, playlist[0], {}, {}, playlist = playlist, playlistPosition = 0)
        dialog.show()

        val btnPrev = dialog.findViewById<Button>(R.id.btn_viewer_prev)
        val btnNext = dialog.findViewById<Button>(R.id.btn_viewer_next)
        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_viewer_step_controls).visibility)
        assertEquals(View.VISIBLE, btnPrev.visibility)
        assertEquals(View.VISIBLE, btnNext.visibility)
        assertTrue("Zoom + starts highlighted in consolidated photo bar", dialog.findViewById<View>(R.id.btn_zoom_in).isFocused)

        // D-pad Down moves from the photo bar to Prev, and Right moves to Next.
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Prev button should be focused", btnPrev.isFocused)
        assertEquals("Prev", centerSoftkey.text.toString())

        btnNext.performClick()
        assertEquals(1, dialog.playlistIndex)
        assertEquals("📷 Photo Viewer (2/3)", dialog.findViewById<TextView>(R.id.tv_viewer_title).text.toString())

        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Next button should be focused", btnNext.isFocused)
        assertEquals("Next", centerSoftkey.text.toString())

        btnPrev.performClick()
        assertEquals(0, dialog.playlistIndex)

        dialog.dismiss()
    }

    @Test
    fun messageUpdates_refreshesBothActiveAndBackgroundPlaylistEntries() {
        val secondPhoto = tempFolder.newFile("downloaded_second.jpg")
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        FileOutputStream(secondPhoto).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }

        val first = mediaMessage(10L, MediaType.PHOTO, filePath = samplePhotoFile.absolutePath, fileId = 101)
        val secondUncached = mediaMessage(11L, MediaType.PHOTO, filePath = null, fileId = 102)
        val updates = MutableStateFlow<Map<Long, List<MessageModel>>>(mapOf(100L to listOf(first, secondUncached)))
        val requestedDownloads = mutableListOf<Int>()

        val dialog =
            MediaViewerDialog(
                context = context,
                message = first,
                onSaveMedia = {},
                onRequestDownload = { requestedDownloads.add(it) },
                messageUpdates = updates,
                playlist = listOf(first, secondUncached),
                playlistPosition = 0,
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Background download finishes for item #2 while viewing item #1.
        val secondDownloaded = secondUncached.copy(mediaFilePath = secondPhoto.absolutePath)
        updates.value = mapOf(100L to listOf(first, secondDownloaded))
        shadowOf(Looper.getMainLooper()).idle()

        // Stepping to item #2 should immediately use the downloaded path without requesting another download.
        assertTrue(dialog.stepPicture(1))
        assertEquals(secondPhoto.absolutePath, dialog.currentMessage.mediaFilePath)
        assertFalse(requestedDownloads.contains(102))

        dialog.dismiss()
    }

    @Test
    fun stepAnnouncementLabel_usesReadableMediaTypeWhenCaptionIsBlank() {
        assertEquals(
            "Photo",
            MediaViewerGalleryOverlay.stepAnnouncementLabel(mediaMessage(1L, MediaType.PHOTO, text = ""), isVideoMedia = false),
        )
        assertEquals(
            "Video",
            MediaViewerGalleryOverlay.stepAnnouncementLabel(mediaMessage(2L, MediaType.VIDEO, text = "   "), isVideoMedia = true),
        )
        assertEquals(
            "GIF",
            MediaViewerGalleryOverlay.stepAnnouncementLabel(mediaMessage(3L, MediaType.ANIMATION, text = ""), isVideoMedia = true),
        )
        assertEquals(
            "Weekend hike",
            MediaViewerGalleryOverlay.stepAnnouncementLabel(
                mediaMessage(4L, MediaType.PHOTO, text = "Weekend hike"),
                isVideoMedia = false,
            ),
        )
    }

    @Test
    fun sharedMediaDialogs_launchesViewerForPhotosVideosGifsAndJumpsForOtherCategories() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)
        val jumped = mutableListOf<Pair<Long, Long>>()
        var capturedPlaylist: List<MessageModel> = emptyList()
        var capturedIndex = -1
        var capturedOptions: (() -> Unit)? = null
        var createdViewer: MediaViewerDialog? = null

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                onJumpToMessage = { chatId, messageId -> jumped.add(chatId to messageId) },
                openMediaViewer = { msg, playlist, index, onOptions ->
                    capturedPlaylist = playlist
                    capturedIndex = index
                    capturedOptions = onOptions
                    MediaViewerDialog(
                        context = activity,
                        message = msg,
                        onSaveMedia = {},
                        onRequestDownload = {},
                        playlist = playlist,
                        playlistPosition = index,
                        onOptions = onOptions,
                    ).also {
                        createdViewer = it
                        it.show()
                    }
                },
            )

        val photo1 = mediaMessage(50L, MediaType.PHOTO, text = "Newest")
        val photo2 = mediaMessage(40L, MediaType.PHOTO, text = "Older")
        val items =
            listOf(
                SharedMediaPolicy.Item(50L, "Newest", "Alice", "2026-12-10", viewerMessage = photo1),
                SharedMediaPolicy.Item(40L, "Older", "Alice", "2026-12-09", viewerMessage = photo2),
            )

        dialogs.handleItemSelection(100L, SharedMediaPolicy.Category.PHOTOS, items, items[1])

        assertEquals(listOf(50L, 40L), capturedPlaylist.map { it.id })
        assertEquals(1, capturedIndex)
        assertNotNull(capturedOptions)
        assertNotNull(createdViewer)
        assertTrue(jumped.isEmpty())

        // Step to item 0 and verify Actions callback exists.
        assertTrue(createdViewer!!.stepPicture(-1))
        assertEquals(50L, createdViewer!!.currentMessage.id)
        createdViewer!!.dismiss()

        // Non-viewer category (FILES) still jumps directly to chat.
        val fileItem = SharedMediaPolicy.Item(99L, "report.pdf", "Alice", "2026-12-10")
        dialogs.handleItemSelection(100L, SharedMediaPolicy.Category.FILES, listOf(fileItem), fileItem)
        assertEquals(listOf(100L to 99L), jumped)
    }
}
