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
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.telegram.DownloadProgress
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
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

    @Test
    fun applyPlaylistChatUpdates_reconcilesMultiItemPlaylistInOnePassAndReusesListWhenUnchanged() {
        val first = mediaMessage(10L, MediaType.PHOTO, filePath = samplePhotoFile.absolutePath, fileId = 101)
        val secondUncached = mediaMessage(11L, MediaType.PHOTO, filePath = null, fileId = 102)
        val thirdUncached = mediaMessage(12L, MediaType.VIDEO, filePath = null, fileId = 103)
        val unrelated = mediaMessage(99L, MediaType.PHOTO, filePath = "/tmp/other.jpg", fileId = 999)
        val playlist = listOf(first, secondUncached, thirdUncached)

        val unchanged =
            MediaViewerGalleryOverlay.applyPlaylistChatUpdates(
                messages = listOf(first, secondUncached, thirdUncached, unrelated),
                playlist = playlist,
                playlistIndex = 0,
                currentMessage = first,
            )
        assertSame(playlist, unchanged.playlist)
        assertTrue(unchanged.shouldApplyToCurrent)
        assertEquals(first, unchanged.matchedActiveMessage)

        val unchangedSingle =
            MediaViewerGalleryOverlay.applyPlaylistFileUpdate(
                playlist = playlist,
                playlistIndex = 0,
                currentMessage = first,
                updated = first,
            )
        assertSame(playlist, unchangedSingle.playlist)

        val secondDownloaded = secondUncached.copy(mediaFilePath = "/tmp/second.jpg")
        val thirdDownloaded = thirdUncached.copy(mediaFilePath = "/tmp/third.mp4")
        val batchUpdated =
            MediaViewerGalleryOverlay.applyPlaylistChatUpdates(
                messages = listOf(unrelated, thirdDownloaded, secondDownloaded, first),
                playlist = playlist,
                playlistIndex = 0,
                currentMessage = first,
            )
        assertNotSame(playlist, batchUpdated.playlist)
        assertEquals(samplePhotoFile.absolutePath, batchUpdated.playlist[0].mediaFilePath)
        assertEquals("/tmp/second.jpg", batchUpdated.playlist[1].mediaFilePath)
        assertEquals("/tmp/third.mp4", batchUpdated.playlist[2].mediaFilePath)
        assertTrue(batchUpdated.shouldApplyToCurrent)
        assertEquals(first, batchUpdated.currentTarget)
        assertEquals(first, batchUpdated.matchedActiveMessage)
    }

    @Test
    fun observeViewerFlows_skipsUnrelatedChatAndDownloadProgressEmissions() {
        val activeMsg = mediaMessage(10L, MediaType.PHOTO, filePath = null, fileId = 102)
        val otherChatMsg1 = mediaMessage(20L, MediaType.PHOTO, filePath = null, fileId = 201).copy(chatId = 999L)
        val otherChatMsg2 = otherChatMsg1.copy(mediaFilePath = "/tmp/other.jpg")

        val activeChatList1 = listOf(activeMsg)
        val activeChatList2 = listOf(activeMsg.copy(mediaFilePath = samplePhotoFile.absolutePath))

        val messageUpdates = MutableStateFlow<Map<Long, List<MessageModel>>>(mapOf(999L to listOf(otherChatMsg1)))
        val downloadProgress = MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap())

        var current = activeMsg
        var downloaded = false
        var label = "photo"
        val receivedBatches = mutableListOf<List<MessageModel>>()
        val receivedStates = mutableListOf<ViewerDownloadState>()

        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            observeViewerFlows(
                scope = scope,
                bindings =
                    ViewerFlowBindings(
                        messageUpdates = messageUpdates,
                        downloadProgress = downloadProgress,
                        currentMessage = { current },
                        isDownloaded = { downloaded },
                        mediaLabelProvider = { label },
                        onChatMessagesUpdated = { receivedBatches.add(it) },
                        onDownloadState = { receivedStates.add(it) },
                    ),
            )

            // Initial unrelated chat emission and subsequent unrelated chat updates produce zero batch callbacks.
            messageUpdates.value = mapOf(999L to listOf(otherChatMsg2))
            assertEquals(0, receivedBatches.size)

            // Active chat appears once, then an unrelated chat updates while active chat list reference is unchanged.
            messageUpdates.value = mapOf(100L to activeChatList1, 999L to listOf(otherChatMsg2))
            assertEquals(1, receivedBatches.size)
            messageUpdates.value = mapOf(100L to activeChatList1, 999L to listOf(otherChatMsg1))
            assertEquals(1, receivedBatches.size)

            // Active chat list changes -> delivered once.
            messageUpdates.value = mapOf(100L to activeChatList2, 999L to listOf(otherChatMsg1))
            assertEquals(2, receivedBatches.size)

            // Initial downloadProgress emission resolves pending state once; unrelated file emissions do not redraw.
            assertEquals(1, receivedStates.size)
            downloadProgress.value =
                mapOf(999 to DownloadProgress(fileId = 999, downloadedBytes = 50L, totalBytes = 100L, isActive = true))
            downloadProgress.value =
                mapOf(999 to DownloadProgress(fileId = 999, downloadedBytes = 90L, totalBytes = 100L, isActive = true))
            assertEquals(1, receivedStates.size)

            // Active file progress delivers once and deduplicates identical progress/state.
            val activeProgress = DownloadProgress(fileId = 102, downloadedBytes = 2048L, totalBytes = 4096L, isActive = true)
            downloadProgress.value = mapOf(102 to activeProgress)
            assertEquals(2, receivedStates.size)
            assertEquals(50, receivedStates.last().progressPercent)

            downloadProgress.value =
                mapOf(
                    102 to activeProgress,
                    999 to DownloadProgress(fileId = 999, downloadedBytes = 100L, totalBytes = 100L, isActive = true),
                )
            assertEquals(2, receivedStates.size)

            // Stepping to a downloaded item resets cache so stepping back to an undownloaded item receives fresh state.
            downloaded = true
            downloadProgress.value = mapOf(102 to activeProgress)
            assertEquals(2, receivedStates.size)

            downloaded = false
            downloadProgress.value =
                mapOf(
                    102 to activeProgress,
                    777 to DownloadProgress(fileId = 777, downloadedBytes = 10L, totalBytes = 100L, isActive = true),
                )
            assertEquals(3, receivedStates.size)
            assertEquals(50, receivedStates.last().progressPercent)

            // Changing mediaLabel (e.g. stepping to video/GIF) also refreshes state.
            label = "video/GIF"
            downloadProgress.value = mapOf(102 to activeProgress)
            assertEquals(4, receivedStates.size)
            assertTrue(receivedStates.last().title.contains("video/GIF"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun messageUpdates_preservesMultiItemPaidMediaUnlockHandling() {
        val secondPhoto = tempFolder.newFile("paid_batch_second.jpg")
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        FileOutputStream(secondPhoto).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }

        val initialBundle =
            mediaMessage(60L, MediaType.PAID_MEDIA, filePath = samplePhotoFile.absolutePath, fileId = 201).copy(
                isPaidMediaLocked = false,
                paidMediaCount = 2,
                paidMediaItems =
                    listOf(
                        PaidMediaItem(fileId = 201, filePath = samplePhotoFile.absolutePath, mimeType = "", isVideo = false),
                        PaidMediaItem(fileId = 202, filePath = null, mimeType = "", isVideo = false),
                    ),
            )
        val updates = MutableStateFlow<Map<Long, List<MessageModel>>>(mapOf(100L to listOf(initialBundle)))
        val dialog =
            MediaViewerDialog(
                context = context,
                message = initialBundle,
                onSaveMedia = {},
                onRequestDownload = {},
                messageUpdates = updates,
                playlist = buildPaidMediaPlaylist(initialBundle),
                playlistPosition = 0,
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(dialog.stepPicture(1))
        assertEquals(1, dialog.playlistIndex)

        val updatedBundle =
            initialBundle.copy(
                paidMediaItems =
                    listOf(
                        initialBundle.paidMediaItems[0],
                        initialBundle.paidMediaItems[1].copy(filePath = secondPhoto.absolutePath),
                    ),
            )
        updates.value = mapOf(100L to listOf(updatedBundle))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, dialog.playlistIndex)
        assertEquals(secondPhoto.absolutePath, dialog.currentMessage.mediaFilePath)
        dialog.dismiss()
    }
}
