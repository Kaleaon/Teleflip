package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.DownloadProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageAdapterDownloadProgressTest {
    private lateinit var context: Context
    private lateinit var adapter: MessageAdapter

    private val photoMsg =
        MessageModel(
            id = 103L,
            chatId = 1L,
            senderName = "Alice",
            text = "Photo caption",
            time = "10:02 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.PHOTO,
            mediaFileId = 7,
        )

    private val progress25 = DownloadProgress(7, 1_258_291, 5_033_164, true)
    private val progress30 = DownloadProgress(7, 1_510_000, 5_033_164, true)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // The message layout resolves ?attr/tf* colors, which only exist under
        // Theme.TeleFlip; the raw application context resolves DeviceDefault.
        context.setTheme(R.style.Theme_TeleFlip)
        adapter = MessageAdapter()
        adapter.submitList(listOf(photoMsg))
    }

    private fun bindAt(position: Int = 0): MessageAdapter.MessageViewHolder {
        val parent = FrameLayout(context)
        val viewHolder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(viewHolder, position)
        return viewHolder
    }

    private fun progressRow(holder: MessageAdapter.MessageViewHolder): View {
        val row = holder.itemView.findViewById<View>(R.id.layout_download_progress)
        assertNotNull(row)
        return row
    }

    @Test
    fun bindShowsProgressRowWithLabelWhileDownloading() {
        adapter.progressByFileId = mapOf(7 to progress25)
        val holder = bindAt()
        assertEquals(View.VISIBLE, progressRow(holder).visibility)
        val label = holder.itemView.findViewById<TextView>(R.id.tv_download_progress)
        assertEquals("1.2 MB of 4.8 MB · 25%", label.text.toString())
        val bar = holder.itemView.findViewById<ProgressBar>(R.id.pb_download_progress)
        assertEquals(25, bar.progress)
        assertEquals("Downloading, 25 percent, 1.2 MB of 4.8 MB", progressRow(holder).contentDescription.toString())
    }

    @Test
    fun bindHidesProgressRowWhenFileIsLocal() {
        adapter.progressByFileId = mapOf(7 to progress25)
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.submitList(listOf(photoMsg.copy(mediaFilePath = "/tmp/photo.jpg"))) {
            adapter.onBindViewHolder(holder, 0)
            assertEquals(View.GONE, progressRow(holder).visibility)
        }
    }

    @Test
    fun bindHidesProgressRowWithoutEntry() {
        val holder = bindAt()
        assertEquals(View.GONE, progressRow(holder).visibility)
    }

    @Test
    fun bindShowsBytesOnlyLabelWhenTotalUnknown() {
        adapter.progressByFileId = mapOf(7 to DownloadProgress(7, 1_258_291, 0, true))
        val holder = bindAt()
        assertEquals(View.VISIBLE, progressRow(holder).visibility)
        val label = holder.itemView.findViewById<TextView>(R.id.tv_download_progress)
        assertEquals("1.2 MB downloaded", label.text.toString())
        assertEquals("Downloading, 1.2 MB downloaded", progressRow(holder).contentDescription.toString())
    }

    @Test
    fun downloadProgressPayloadUpdatesOnlyBarAndLabel() {
        adapter.progressByFileId = mapOf(7 to progress25)
        val holder = bindAt()
        val tvText = holder.itemView.findViewById<TextView>(R.id.tv_message_text)
        assertEquals("Photo caption", tvText.text.toString())

        adapter.progressByFileId = mapOf(7 to progress30)
        adapter.onBindViewHolder(holder, 0, mutableListOf(MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS))

        val label = holder.itemView.findViewById<TextView>(R.id.tv_download_progress)
        assertEquals("1.4 MB of 4.8 MB · 30%", label.text.toString())
        assertEquals("Photo caption", tvText.text.toString())
    }

    @Test
    fun recycledHolderHidesProgressRow() {
        adapter.progressByFileId = mapOf(7 to progress25)
        val holder = bindAt()
        assertEquals(View.VISIBLE, progressRow(holder).visibility)
        adapter.onViewRecycled(holder)
        assertEquals(View.GONE, progressRow(holder).visibility)
    }

    @Test
    fun bindShowsStaticFailedLabelAndHidesProgressBar() {
        adapter.progressByFileId =
            mapOf(
                7 to
                    DownloadProgress(
                        fileId = 7,
                        downloadedBytes = 1_258_291,
                        totalBytes = 5_033_164,
                        isActive = false,
                        isFailed = true,
                        errorMessage = "Network lost",
                    ),
            )
        val holder = bindAt()
        assertEquals(View.VISIBLE, progressRow(holder).visibility)
        val bar = holder.itemView.findViewById<ProgressBar>(R.id.pb_download_progress)
        assertEquals(View.GONE, bar.visibility)
        val label = holder.itemView.findViewById<TextView>(R.id.tv_download_progress)
        assertEquals("Download failed: Network lost", label.text.toString())
        assertEquals(
            "Download failed: Network lost. Retry from Settings Downloads.",
            progressRow(holder).contentDescription.toString(),
        )
    }

    @Test
    fun bindFailedWithBlankReasonFallsBackToGenericLabelAndRetryRestoresBar() {
        adapter.progressByFileId =
            mapOf(
                7 to
                    DownloadProgress(
                        fileId = 7,
                        downloadedBytes = 0,
                        totalBytes = 0,
                        isActive = false,
                        isFailed = true,
                        errorMessage = "",
                    ),
            )
        val holder = bindAt()
        val bar = holder.itemView.findViewById<ProgressBar>(R.id.pb_download_progress)
        val label = holder.itemView.findViewById<TextView>(R.id.tv_download_progress)
        assertEquals(View.GONE, bar.visibility)
        assertEquals("Download failed — retry in Downloads", label.text.toString())

        adapter.progressByFileId = mapOf(7 to progress25)
        adapter.onBindViewHolder(holder, 0, mutableListOf(MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS))
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals("1.2 MB of 4.8 MB · 25%", label.text.toString())
    }
}
