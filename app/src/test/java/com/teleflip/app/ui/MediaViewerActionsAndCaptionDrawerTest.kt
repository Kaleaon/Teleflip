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
import com.teleflip.app.telegram.DownloadProgress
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
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MediaViewerActionsAndCaptionDrawerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var samplePhotoFile: File
    private lateinit var sampleVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)

        samplePhotoFile = tempFolder.newFile("sample_photo.jpg")
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        FileOutputStream(samplePhotoFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        sampleVideoFile = tempFolder.newFile("sample_video.mp4").apply { writeText("video") }
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

    private fun photoMessage(
        id: Long = 1L,
        caption: String = "Short caption",
        isOutbound: Boolean = false,
        mediaType: MediaType = MediaType.PHOTO,
        filePath: String? = samplePhotoFile.absolutePath,
        mimeType: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 100L,
            senderName = "Alice",
            text = "",
            mediaCaption = caption,
            time = "12:00",
            isOutbound = isOutbound,
            mediaType = mediaType,
            mediaFilePath = filePath,
            mediaFileId = id.toInt(),
            mediaMimeType = mimeType,
        )

    private fun buildMediaMessageActions(
        activity: AppCompatActivity,
        messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>,
        onShowChatMediaOptions: (MessageModel, () -> Unit) -> Unit,
    ): MediaMessageActions {
        val tm = mock(TelegramManager::class.java)
        `when`(tm.messages).thenReturn(messagesFlow)
        `when`(tm.downloadProgress).thenReturn(MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap()))
        return MediaMessageActions(
            activity = activity,
            telegramManager = tm,
            notify = { _, _ -> },
            commitInputEngines = {},
            saveMessageToDevice = {},
            requestVideoNotePermissions = {},
            showChatMediaOptions = onShowChatMediaOptions,
        )
    }

    @Test
    fun actionsMenu_containsExpectedOptionsAndDismissesOnlyOnNavigatingOrDestructiveActions() {
        val events = mutableListOf<String>()
        var dismissedCount = 0
        val dismissViewer = {
            dismissedCount++
            events.add("dismiss")
            Unit
        }
        val host =
            MediaViewerChatActionsHost(
                startReply = { events.add("reply:${it.id}") },
                showForwardDialog = { events.add("forward:${it.id}") },
                showReactionPicker = { events.add("react:${it.id}") },
                isCaptionableMedia = { it.mediaType == MediaType.PHOTO },
                startEditing = { events.add("edit:${it.id}") },
                saveMediaToDevice = { events.add("save:${it.id}") },
                deleteMessage = { events.add("delete:${it.id}") },
                copyCaption = { events.add("copy:$it") },
                shareMessage = { events.add("share:${it.id}") },
            )

        val outboundWithCaption = photoMessage(id = 42L, caption = "Mountain trail", isOutbound = true)
        val options = MediaViewerActionsMenu.buildOptions(outboundWithCaption, dismissViewer, host)
        val labels = options.map { it.resolveTitle(context) }
        assertEquals(
            listOf(
                "↩ Reply",
                "↪ Forward",
                "📤 Share…",
                "😊 React with Emoji",
                "📋 Copy Caption",
                "✏️ Edit Caption",
                "💾 Save Media to Device",
                "🗑 Delete Message",
            ),
            labels,
        )

        // Non-navigating actions keep viewer open.
        options.first { it.resolveTitle(context).contains("Forward") }.action()
        options.first { it.resolveTitle(context).contains("Share") }.action()
        options.first { it.resolveTitle(context).contains("React") }.action()
        options.first { it.resolveTitle(context).contains("Copy Caption") }.action()
        options.first { it.resolveTitle(context).contains("Save Media") }.action()
        assertEquals(0, dismissedCount)
        assertEquals(
            listOf("forward:42", "share:42", "react:42", "copy:Mountain trail", "save:42"),
            events,
        )

        // Navigating/destructive actions dismiss before acting.
        events.clear()
        options.first { it.resolveTitle(context).contains("Reply") }.action()
        assertEquals(listOf("dismiss", "reply:42"), events)

        events.clear()
        options.first { it.resolveTitle(context).contains("Edit Caption") }.action()
        assertEquals(listOf("dismiss", "edit:42"), events)

        events.clear()
        options.first { it.resolveTitle(context).contains("Delete Message") }.action()
        assertEquals(listOf("dismiss", "delete:42"), events)

        // Inbound media without caption omits Copy Caption and Edit Caption.
        val inboundNoCaption = photoMessage(id = 43L, caption = "", isOutbound = false)
        val inboundLabels = MediaViewerActionsMenu.buildOptions(inboundNoCaption, dismissViewer, host).map { it.resolveTitle(context) }
        assertFalse(inboundLabels.any { it.contains("Copy Caption") })
        assertFalse(inboundLabels.any { it.contains("Edit Caption") })
        assertEquals(6, inboundLabels.size)
    }

    @Test
    fun openChatMedia_andInAppOpenDocument_wireActionsSoftkey_whileLockedAndViewOnceStayRestricted() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val openedOptionsFor = mutableListOf<Long>()
        val messagesFlow = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        val actions =
            buildMediaMessageActions(activity, messagesFlow) { msg, dismiss ->
                openedOptionsFor.add(msg.id)
                dismiss()
            }

        val supportedCases =
            listOf(
                photoMessage(id = 10L, mediaType = MediaType.PHOTO),
                photoMessage(id = 11L, mediaType = MediaType.VIDEO, filePath = sampleVideoFile.absolutePath),
                photoMessage(id = 12L, mediaType = MediaType.ANIMATION, filePath = sampleVideoFile.absolutePath),
                photoMessage(id = 13L, mediaType = MediaType.STICKER),
                photoMessage(id = 14L, mediaType = MediaType.PAID_MEDIA).copy(isPaidMediaLocked = false),
            )
        for (msg in supportedCases) {
            messagesFlow.value = mapOf(100L to listOf(msg))
            actions.openChatMedia(msg)
            val viewer = ShadowDialog.getLatestDialog() as? MediaViewerDialog
            assertNotNull("Expected MediaViewerDialog for ${msg.mediaType}", viewer)
            val leftSoftkey = viewer!!.findViewById<TextView>(R.id.tv_softkey_left)
            assertEquals("Actions", leftSoftkey.text.toString())
            viewer.onKeyDown(KeyEvent.KEYCODE_MENU, down(KeyEvent.KEYCODE_MENU))
            assertTrue("Expected onOptions to fire for ${msg.id}", openedOptionsFor.contains(msg.id))
            assertFalse("dismiss callback should close viewer", viewer.isShowing)
        }

        // In-app image document routed through openDocument also gets Actions on Left Softkey.
        val imageDoc =
            photoMessage(
                id = 15L,
                mediaType = MediaType.DOCUMENT,
                mimeType = "image/jpeg",
                filePath = samplePhotoFile.absolutePath,
            )
        messagesFlow.value = mapOf(100L to listOf(imageDoc))
        actions.openDocument(imageDoc)
        val docViewer = ShadowDialog.getLatestDialog() as? MediaViewerDialog
        assertNotNull(docViewer)
        assertEquals("Actions", docViewer!!.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        docViewer.dismiss()

        // Locked paid media remains restricted without Actions softkey.
        val lockedPaid = photoMessage(id = 16L, mediaType = MediaType.PAID_MEDIA).copy(isPaidMediaLocked = true)
        actions.openChatMedia(lockedPaid)
        val lockedViewer = ShadowDialog.getLatestDialog() as? MediaViewerDialog
        assertNotNull(lockedViewer)
        assertEquals("", lockedViewer!!.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        lockedViewer.onKeyDown(KeyEvent.KEYCODE_MENU, down(KeyEvent.KEYCODE_MENU))
        assertFalse(openedOptionsFor.contains(16L))
        lockedViewer.dismiss()

        // View-once media opens ViewOnceMediaDialog instead of MediaViewerDialog.
        val viewOnce = photoMessage(id = 17L, mediaType = MediaType.PHOTO).copy(isViewOnce = true)
        actions.openChatMedia(viewOnce)
        val viewOnceDialog = ShadowDialog.getLatestDialog()
        assertTrue(viewOnceDialog is ViewOnceMediaDialog)
        viewOnceDialog.dismiss()

        controller.pause().stop().destroy()
    }

    @Test
    fun shortCaption_hidesExpandToggleAndPreservesDefaultFocusOrder() {
        val msg = photoMessage(caption = "Two short lines\nsecond line")
        val dialog = MediaViewerDialog(context, msg, {}, {}, onOptions = {})
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, dialog.findViewById<View>(R.id.btn_caption).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.tv_viewer_caption_more).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.tv_viewer_caption_header).visibility)
        assertTrue("Zoom + should remain default first focused button", dialog.findViewById<View>(R.id.btn_zoom_in).isFocused)
        assertEquals("Actions", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        // '#' does nothing when caption is not truncated.
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, down(KeyEvent.KEYCODE_POUND)))
        assertFalse(dialog.captionController!!.isExpanded)

        // Photo zoom keys (2, 8, 5) still work when Left Softkey is Actions.
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2)))
        assertEquals(1.5f, dialog.zoomLevel)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_8, down(KeyEvent.KEYCODE_8)))
        assertEquals(1.0f, dialog.zoomLevel)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_5, down(KeyEvent.KEYCODE_5)))
        assertEquals(1.0f, dialog.zoomLevel)

        dialog.dismiss()
    }

    @Test
    fun longCaption_expandsScrollsAndCollapsesOnPoundCenterAndBackWithoutDismissingViewer() {
        val longCaption =
            "Line 1: Made it to the ridge overlook right before sunset.\n" +
                "Line 2: The north switchbacks were icy past mile four.\n" +
                "Line 3: Bring microspikes if you hike this weekend.\n" +
                "Line 4: Let me know if you want the GPX track.\n" +
                "Line 5: Or the trailhead parking pin before Saturday morning."
        val updates = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        var optionsOpened = 0
        val msg = photoMessage(id = 77L, caption = longCaption)
        val dialog =
            MediaViewerDialog(
                context = context,
                message = msg,
                onSaveMedia = {},
                onRequestDownload = {},
                messageUpdates = updates,
                onOptions = { optionsOpened++ },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val btnCaption = dialog.findViewById<Button>(R.id.btn_caption)
        val moreCue = dialog.findViewById<TextView>(R.id.tv_viewer_caption_more)
        val header = dialog.findViewById<TextView>(R.id.tv_viewer_caption_header)
        val scrollView = dialog.findViewById<MaxHeightScrollView>(R.id.scroll_viewer_caption)
        val tvCaption = dialog.findViewById<TextView>(R.id.tv_viewer_caption)
        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val leftSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_left)

        assertTrue(dialog.captionController!!.isTruncated)
        assertEquals(View.VISIBLE, btnCaption.visibility)
        assertEquals(View.VISIBLE, moreCue.visibility)
        assertEquals(View.GONE, header.visibility)
        assertEquals(2, tvCaption.maxLines)

        // Expand via '#' key.
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.captionController!!.isExpanded)
        assertEquals(View.VISIBLE, header.visibility)
        assertEquals(View.GONE, moreCue.visibility)
        assertEquals(Int.MAX_VALUE, tvCaption.maxLines)
        assertEquals("Actions", leftSoftkey.text.toString())
        assertEquals("Collapse", centerSoftkey.text.toString())
        assertTrue("maxHeightPx should be bounded when expanded", scrollView.maxHeightPx in 1 until Int.MAX_VALUE)

        // D-pad Up and Down are consumed by the expanded drawer instead of moving buttons or panning.
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(0f, dialog.panX)
        assertEquals(0f, dialog.panY)

        // Left Softkey still triggers Actions while expanded.
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_MENU, down(KeyEvent.KEYCODE_MENU)))
        assertEquals(1, optionsOpened)

        // Back collapses drawer without dismissing dialog.
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_BACK)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_BACK)))
        assertFalse(dialog.captionController!!.isExpanded)
        assertTrue("Viewer should remain open after Back collapses caption", dialog.isShowing)
        assertEquals(View.GONE, header.visibility)
        assertEquals(View.VISIBLE, moreCue.visibility)
        assertEquals(2, tvCaption.maxLines)

        // Expand via Caption button click, then collapse via Center key.
        btnCaption.performClick()
        assertTrue(dialog.captionController!!.isExpanded)
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(dialog.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(dialog.captionController!!.isExpanded)
        assertTrue(dialog.isShowing)

        // Expand via '#' and collapse via '#'.
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.captionController!!.isExpanded)
        assertTrue(dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_POUND)))
        assertFalse(dialog.captionController!!.isExpanded)

        // Live message update refreshes caption while viewer stays open.
        updates.value = mapOf(100L to listOf(msg.copy(mediaCaption = "Updated short caption")))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Updated short caption", tvCaption.text.toString())
        assertEquals(View.GONE, btnCaption.visibility)

        // Now Back dismisses the viewer since caption is collapsed.
        dialog.onBackPressedDispatcher.onBackPressed()
        assertFalse(dialog.isShowing)
    }

    @Test
    fun videoViewerWithLongCaption_showsVideoCaptionToggleAndPreservesZeroRestart() {
        val longVideoCaption = "Line 1\nLine 2\nLine 3\nLine 4"
        val videoMsg = photoMessage(id = 88L, caption = longVideoCaption, mediaType = MediaType.VIDEO, filePath = sampleVideoFile.absolutePath)
        val dialog = MediaViewerDialog(context, videoMsg, {}, {}, onOptions = {})
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Actions", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.btn_viewer_caption).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.btn_caption).visibility)

        // Key '0' still restarts video when Left Softkey is Actions.
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_0, down(KeyEvent.KEYCODE_0)))

        // Clicking video Caption button expands the drawer and shows Collapse on Center softkey.
        dialog.findViewById<Button>(R.id.btn_viewer_caption).performClick()
        assertTrue(dialog.captionController!!.isExpanded)
        assertEquals("Collapse", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        // onBackPressed collapses drawer instead of closing viewer.
        dialog.onBackPressedDispatcher.onBackPressed()
        assertFalse(dialog.captionController!!.isExpanded)
        assertTrue(dialog.isShowing)

        dialog.dismiss()
    }
}
