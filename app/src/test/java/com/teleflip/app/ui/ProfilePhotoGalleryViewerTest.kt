package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ProfilePhotoGalleryViewerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var photo1File: File
    private lateinit var photo2File: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)

        photo1File = createSampleJpeg("profile_1.jpg")
        photo2File = createSampleJpeg("profile_2.jpg")
    }

    private fun createSampleJpeg(name: String): File {
        val file = tempFolder.newFile(name)
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return file
    }

    private fun profilePhotoMessage(
        idx: Int,
        total: Int,
        fileId: Int,
        localPath: String?,
    ): MessageModel {
        val caption = "Profile photo ${idx + 1} of $total · D-pad ◀ ▶ to browse"
        return MessageModel(
            id = -(idx + 1L),
            chatId = 100L,
            senderName = "Alex Rivera",
            text = caption,
            time = "",
            isOutbound = false,
            mediaType = MediaType.PHOTO,
            mediaCaption = caption,
            mediaFilePath = localPath,
            mediaFileId = fileId,
        )
    }

    @Test
    fun galleryViewer_rendersHeaderDotsAndStepsWithDpadLeftRight() {
        val playlist =
            listOf(
                profilePhotoMessage(0, 3, fileId = 501, localPath = photo1File.absolutePath),
                profilePhotoMessage(1, 3, fileId = 502, localPath = null),
                profilePhotoMessage(2, 3, fileId = 503, localPath = photo2File.absolutePath),
            )
        val requestedDownloads = mutableListOf<Int>()
        var viewer: MediaViewerDialog? = null
        viewer =
            MediaViewerDialog(
                context = context,
                message = playlist.first(),
                onSaveMedia = {},
                onRequestDownload = { requestedDownloads.add(it) },
                playlist = playlist,
                playlistPosition = 0,
                onStepAdjacent = { delta -> viewer?.stepPicture(delta) ?: false },
            ).apply {
                titleProvider = { msg, idx, count ->
                    if (count > 1) "${msg.senderName} · ${idx + 1} / $count" else msg.senderName
                }
            }
        viewer.show()
        shadowOf(Looper.getMainLooper()).idle()

        val tvTitle = viewer.findViewById<TextView>(R.id.tv_viewer_title)
        val tvCaption = viewer.findViewById<TextView>(R.id.tv_viewer_caption)
        val prevIndicator = viewer.findViewById<View>(R.id.tv_viewer_prev_indicator)
        val nextIndicator = viewer.findViewById<View>(R.id.tv_viewer_next_indicator)
        val dots = viewer.findViewById<LinearLayout>(R.id.layout_viewer_dots)

        assertEquals("Alex Rivera · 1 / 3", tvTitle.text.toString())
        assertEquals("Profile photo 1 of 3 · D-pad ◀ ▶ to browse", tvCaption.text.toString())
        assertEquals(View.VISIBLE, prevIndicator.visibility)
        assertEquals(View.VISIBLE, nextIndicator.visibility)
        assertEquals(View.VISIBLE, dots.visibility)
        assertEquals(3, dots.childCount)

        // Step right to uncached photo #2 -> triggers onRequestDownload(502)
        assertTrue(viewer.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, viewer.playlistIndex)
        assertEquals("Alex Rivera · 2 / 3", tvTitle.text.toString())
        assertTrue("Uncached photo should trigger priority download", 502 in requestedDownloads)

        // Simulate file download completion updating photo #2 in place
        viewer.updateMessage(
            MessageModel(
                id = 0L,
                chatId = 100L,
                senderName = "Alex Rivera",
                text = "",
                time = "",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = photo2File.absolutePath,
                mediaFileId = 502,
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        // Step left back to photo #1
        assertTrue(viewer.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, viewer.playlistIndex)
        assertEquals("Alex Rivera · 1 / 3", tvTitle.text.toString())

        viewer.dismiss()
    }
}
