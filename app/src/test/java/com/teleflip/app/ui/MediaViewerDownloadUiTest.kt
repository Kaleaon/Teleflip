package com.teleflip.app.ui

import android.app.Application
import android.media.MediaPlayer
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.Decoder
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.DownloadProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MediaViewerDownloadUiTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    private fun pendingMessage(
        mediaType: MediaType,
        fileId: Int = 501,
    ): MessageModel =
        MessageModel(
            id = 10L,
            chatId = 20L,
            senderName = "Alice",
            text = "Media",
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaFileId = fileId,
            mediaFilePath = null,
        )

    @Test
    fun photoAndVideoPendingStates_omitPrioritizeHintAndBlockKey1Save() {
        var saveCalls = 0
        val photoDialog =
            MediaViewerDialog(
                context = context,
                message = pendingMessage(MediaType.PHOTO, fileId = 501),
                onSaveMedia = { saveCalls++ },
                onRequestDownload = {},
            )
        photoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val photoStatus = photoDialog.findViewById<TextView>(R.id.tv_viewer_status).text.toString()
        assertFalse("Photo status must not mention [1] prioritize hint", photoStatus.contains("[1]"))
        photoDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals("KEYCODE_1 must not save undownloaded photo", 0, saveCalls)
        photoDialog.dismiss()

        val videoDialog =
            MediaViewerDialog(
                context = context,
                message = pendingMessage(MediaType.VIDEO, fileId = 502),
                onSaveMedia = { saveCalls++ },
                onRequestDownload = {},
            )
        videoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val videoStatus = videoDialog.findViewById<TextView>(R.id.tv_viewer_status).text.toString()
        assertFalse("Video status must not mention [1] prioritize hint", videoStatus.contains("[1]"))
        assertTrue(videoStatus.contains("video/GIF"))
        videoDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals("KEYCODE_1 must not save undownloaded video", 0, saveCalls)
        videoDialog.dismiss()
    }

    @Test
    fun downloadProgressUpdatesFailureAndSoftkeyRetry() {
        val progressFlow = MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap())
        val retriedIds = mutableListOf<Int>()
        val dialog =
            MediaViewerDialog(
                context = context,
                message = pendingMessage(MediaType.PHOTO, fileId = 777),
                onSaveMedia = {},
                onRequestDownload = {},
                downloadProgress = progressFlow,
                onRetryDownload = { retriedIds.add(it) },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<View>(R.id.layout_viewer_download_status)
        val tvStatus = dialog.findViewById<TextView>(R.id.tv_viewer_status)
        val tvDetail = dialog.findViewById<TextView>(R.id.tv_viewer_download_detail)
        val pb = dialog.findViewById<ProgressBar>(R.id.pb_viewer_download_progress)
        val tvBytes = dialog.findViewById<TextView>(R.id.tv_viewer_download_bytes)
        val tvPrompt = dialog.findViewById<TextView>(R.id.tv_viewer_download_prompt)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, container.visibility)
        assertTrue(pb.isIndeterminate)

        // Emit active progress
        progressFlow.value =
            mapOf(
                777 to
                    DownloadProgress(
                        fileId = 777,
                        downloadedBytes = 1024L * 1024L,
                        totalBytes = 4L * 1024L * 1024L,
                        isActive = true,
                    ),
            )
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(pb.isIndeterminate)
        assertEquals(25, pb.progress)
        assertEquals("1.0 MB of 4.0 MB · 25%", tvBytes.text.toString())

        // Emit failed progress
        progressFlow.value =
            mapOf(
                777 to
                    DownloadProgress(
                        fileId = 777,
                        downloadedBytes = 1024L * 1024L,
                        totalBytes = 4L * 1024L * 1024L,
                        isActive = false,
                        isFailed = true,
                        errorMessage = "Network connection lost",
                    ),
            )
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(tvStatus.text.toString().contains("Download failed"))
        assertEquals(View.VISIBLE, tvDetail.visibility)
        assertEquals("Network connection lost", tvDetail.text.toString())
        assertEquals("Press OK to retry", tvPrompt.text.toString())
        assertEquals("Retry", tvCenter.text.toString())

        // Pressing Center softkey invokes onRetryDownload and returns to downloading state
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(777), retriedIds)
        assertTrue(tvStatus.text.toString().contains("Downloading photo"))
        assertEquals(View.GONE, tvPrompt.visibility)

        // Emit paused progress -> Center softkey becomes Resume
        progressFlow.value =
            mapOf(
                777 to
                    DownloadProgress(
                        fileId = 777,
                        downloadedBytes = 2L * 1024L * 1024L,
                        totalBytes = 4L * 1024L * 1024L,
                        isActive = false,
                        isPaused = true,
                    ),
            )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Resume", tvCenter.text.toString())
        assertEquals("Press OK to resume", tvPrompt.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(777, 777), retriedIds)

        dialog.dismiss()
    }

    @Test
    fun viewOnceCorruptPhotoShowsErrorAndDoesNotDispatchOpenContent() {
        val corruptFile = tempFolder.newFile("corrupt.jpg").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val previousLoader = Coil.imageLoader(context)
        val failingLoader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .components {
                    add(
                        Decoder.Factory { _, _, _ ->
                            Decoder { error("Corrupt image bytes") }
                        },
                    )
                }
                .build()
        Coil.setImageLoader(failingLoader)
        try {
            val opened = mutableListOf<Pair<Long, Long>>()
            val message =
                MessageModel(
                    id = 707L,
                    chatId = 42L,
                    senderName = "Alex",
                    text = "📷 [Photo]",
                    time = "19:50",
                    isOutbound = false,
                    mediaType = MediaType.PHOTO,
                    mediaFileId = 1007,
                    mediaFilePath = corruptFile.absolutePath,
                    isViewOnce = true,
                )
            val dialog =
                ViewOnceMediaDialog(
                    context = context,
                    message = message,
                    onOpenContent = { chatId, msgId -> opened.add(chatId to msgId) },
                    onRequestDownload = {},
                    ioDispatcher = UnconfinedTestDispatcher(),
                )
            dialog.show()
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue("Corrupt view-once photo must not call onOpenContent", opened.isEmpty())
            val tvStatus = dialog.findViewById<TextView>(R.id.tv_view_once_status)
            assertEquals(View.VISIBLE, tvStatus.visibility)
            assertEquals("Unable to display view-once photo", tvStatus.text.toString())
            dialog.dismiss()
        } finally {
            Coil.setImageLoader(previousLoader)
            failingLoader.shutdown()
        }
    }

    @Test
    fun viewOnceVideoDispatchesOpenContentOnlyWhenPrepared() {
        val videoFile = tempFolder.newFile("vo_prepare.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val opened = mutableListOf<Pair<Long, Long>>()
        val message =
            MessageModel(
                id = 708L,
                chatId = 42L,
                senderName = "Alex",
                text = "📹 [Video]",
                time = "19:51",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                mediaFileId = 1008,
                mediaFilePath = videoFile.absolutePath,
                isViewOnce = true,
            )
        val dialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { chatId, msgId -> opened.add(chatId to msgId) },
                onRequestDownload = {},
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Video must not call onOpenContent before onPrepared", opened.isEmpty())
        val shadowVideo = shadowOf(dialog.findViewById<VideoView>(R.id.vv_view_once_video))
        shadowVideo.onPreparedListener.onPrepared(mock(MediaPlayer::class.java))
        assertEquals(listOf(42L to 708L), opened)
        dialog.dismiss()
    }

    @Test
    fun viewOnceDownloadProgressShowsFailureAndRetriesViaCenterSoftkey() {
        val progressFlow = MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap())
        val retried = mutableListOf<Int>()
        val message =
            MessageModel(
                id = 709L,
                chatId = 42L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:52",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFileId = 1009,
                mediaFilePath = null,
                isViewOnce = true,
            )
        val dialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { _, _ -> },
                onRequestDownload = {},
                ioDispatcher = UnconfinedTestDispatcher(),
                downloadProgress = progressFlow,
                onRetryDownload = { retried.add(it) },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val pb = dialog.findViewById<ProgressBar>(R.id.pb_view_once_download_progress)
        val tvDetail = dialog.findViewById<TextView>(R.id.tv_view_once_download_detail)
        val tvBytes = dialog.findViewById<TextView>(R.id.tv_view_once_download_bytes)
        val tvPrompt = dialog.findViewById<TextView>(R.id.tv_view_once_download_prompt)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        progressFlow.value =
            mapOf(
                1009 to
                    DownloadProgress(
                        fileId = 1009,
                        downloadedBytes = 512L * 1024L,
                        totalBytes = 1024L * 1024L,
                        isActive = true,
                    ),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(50, pb.progress)
        assertEquals("512.0 KB of 1.0 MB · 50%", tvBytes.text.toString())

        progressFlow.value =
            mapOf(
                1009 to
                    DownloadProgress(
                        fileId = 1009,
                        downloadedBytes = 512L * 1024L,
                        totalBytes = 1024L * 1024L,
                        isActive = false,
                        isFailed = true,
                        errorMessage = "Connection reset",
                    ),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Connection reset", tvDetail.text.toString())
        assertEquals("Press OK to retry", tvPrompt.text.toString())
        assertEquals("Retry", tvCenter.text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(1009), retried)
        assertEquals(View.GONE, tvPrompt.visibility)

        dialog.dismiss()
    }
}
