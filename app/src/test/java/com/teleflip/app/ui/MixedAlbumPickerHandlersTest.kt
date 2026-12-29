package com.teleflip.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Looper
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.AlbumMediaItem
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
class MixedAlbumPickerHandlersTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var composeEditText: EditText
    private lateinit var sendOptionsDialogs: SendOptionsDialogs
    private lateinit var telegramManager: TelegramManager
    private lateinit var features: TelegramFeatures
    private var capturedAlbumRequest: TdApi.SendMessageAlbum? = null
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private val mimeTypes = mutableMapOf<Uri, String>()

    private val directChat =
        ChatModel(
            id = 77L,
            title = "Alice",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        composeEditText = EditText(activity)
        notifications.clear()
        mimeTypes.clear()
        capturedAlbumRequest = null

        ShadowContentResolver.registerProviderInternal(
            "test",
            object : ContentProvider() {
                override fun onCreate(): Boolean = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor? = null

                override fun getType(uri: Uri): String? = mimeTypes[uri]

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ): Int = 0
            },
        )

        features =
            TelegramFeatures(
                send = { fn, cb ->
                    if (fn is TdApi.SendMessageAlbum) {
                        capturedAlbumRequest = fn
                        cb(TdApi.Messages())
                    }
                },
            )
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.features).thenReturn(features)

        sendOptionsDialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, err -> notifications.add(msg to err) },
                commitInputEngines = {},
                host =
                    object : SendOptionsHost {
                        override fun dispatchOutbound(
                            chat: ChatModel,
                            disableNotification: Boolean,
                            schedulingState: TdApi.MessageSchedulingState?,
                            disableLinkPreview: Boolean,
                            effectId: Long,
                        ) = Unit

                        override fun draftText(): String = composeEditText.text.toString()

                        override fun isEditing(): Boolean = false

                        override fun clearDraft() {
                            composeEditText.setText("")
                        }

                        override fun launchVideoPicker() = Unit
                    },
            )
    }

    @After
    fun tearDown() {
        StorageManager.getCacheDirectory(activity).listFiles()?.filter { it.name.startsWith("album_") }?.forEach { it.delete() }
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createHandlers(): PickerResultHandlers =
        PickerResultHandlers(
            activity = activity,
            telegramManager = telegramManager,
            notify = { msg, err -> notifications.add(msg to err) },
            host =
                object : PickerResultHost {
                    override fun activeChat(): ChatModel = directChat

                    override fun composeInput(): EditText = composeEditText

                    override fun activeReplyMessageId(): Long = 0L

                    override fun commitInputEngines() = Unit

                    override fun launchAlbumPicker() = Unit

                    override fun takePickerUriPermission(uri: Uri): Boolean = true

                    override fun clearReplyOrEditMode() = Unit
                },
            sendOptionsDialogs = { sendOptionsDialogs },
        )

    private fun registerContent(
        uriString: String,
        mimeType: String,
        bytes: ByteArray = byteArrayOf(1, 2, 3, 4),
    ): Uri {
        val uri = Uri.parse(uriString)
        val shadowResolver = shadowOf(activity.contentResolver)
        shadowResolver.registerInputStream(uri, ByteArrayInputStream(bytes))
        mimeTypes[uri] = mimeType
        return uri
    }

    private fun clipIntent(uris: List<Uri>): Intent {
        val clip = ClipData.newRawUri("album", uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        return Intent().apply { clipData = clip }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun clickOption(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
        adapter.onBindViewHolder(holder, index)
        holder.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun formatAlbumDeliveryTitleHandlesMixedAndSingleMediaCounts() {
        assertEquals("Send Album (3 photos, 2 videos)", formatAlbumDeliveryTitle(3, 2))
        assertEquals("Send Album (1 photo, 1 video)", formatAlbumDeliveryTitle(1, 1))
        assertEquals("Send Album (2 photos)", formatAlbumDeliveryTitle(2, 0))
        assertEquals("Send Album (4 videos)", formatAlbumDeliveryTitle(0, 4))
    }

    @Test
    fun mixedAlbumSelectionOpensDeliveryMenuAndSendsSpoilerAndTopCaption() {
        composeEditText.setText("Weekend trip clips")
        val handlers = createHandlers()
        handlers.pickPhotoAlbum(directChat)

        val uri1 = registerContent("content://test/photo1", "image/jpeg")
        val uri2 = registerContent("content://test/photo2", "image/png")
        val uri3 = registerContent("content://test/video1", "video/mp4")

        handlers.receivePhotoAlbum(Activity.RESULT_OK, clipIntent(listOf(uri1, uri2, uri3)))
        awaitCondition { ShadowDialog.getLatestDialog() is OptionsMenuDialog }

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(
            "Send Album (2 photos, 1 video)",
            dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        assertEquals(
            "Caption: \"Weekend trip clips\"",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )

        // Toggle Spoiler (index 2) and Caption Above Media (index 3), then confirm with LSK Send
        clickOption(dialog, 2)
        clickOption(dialog, 3)
        dialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        awaitCondition { capturedAlbumRequest != null }

        val req = capturedAlbumRequest!!
        assertEquals(3, req.inputMessageContents.size)
        val first = req.inputMessageContents[0] as TdApi.InputMessagePhoto
        val second = req.inputMessageContents[1] as TdApi.InputMessagePhoto
        val third = req.inputMessageContents[2] as TdApi.InputMessageVideo
        assertTrue(first.hasSpoiler)
        assertTrue(second.hasSpoiler)
        assertTrue(third.hasSpoiler)
        assertTrue(first.showCaptionAboveMedia)
        assertFalse(second.showCaptionAboveMedia)
        assertFalse(third.showCaptionAboveMedia)
        assertTrue((first.photo.photo as TdApi.InputFileLocal).path.endsWith(".jpg"))
        assertTrue((third.video.video as TdApi.InputFileLocal).path.endsWith(".mp4"))
    }

    @Test
    fun invalidAlbumMimeTypeRejectsSelectionAndDeletesTempFiles() {
        val handlers = createHandlers()
        handlers.pickPhotoAlbum(directChat)

        val cacheDir = StorageManager.getCacheDirectory(activity)
        val before = cacheDir.listFiles()?.filter { it.name.startsWith("album_") }.orEmpty().toSet()

        val uri1 = registerContent("content://test/photo_ok", "image/jpeg")
        val uri2 = registerContent("content://test/doc_bad", "application/pdf")

        handlers.receivePhotoAlbum(Activity.RESULT_OK, clipIntent(listOf(uri1, uri2)))
        awaitCondition { notifications.isNotEmpty() }

        assertTrue(notifications.any { it.second && it.first.contains("photos or videos", ignoreCase = true) })
        val after = cacheDir.listFiles()?.filter { it.name.startsWith("album_") }.orEmpty().toSet()
        assertEquals(before, after)
    }

    @Test
    fun albumWithFewerThanTwoItemsRejectsWithErrorToast() {
        val handlers = createHandlers()
        handlers.pickPhotoAlbum(directChat)

        val uri1 = registerContent("content://test/single_photo", "image/jpeg")
        handlers.receivePhotoAlbum(Activity.RESULT_OK, Intent().apply { data = uri1 })
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(notifications.any { it.second && it.first.contains("2–10", ignoreCase = true) })
    }

    @Test
    fun cancellingAlbumDeliveryMenuDeletesTempFiles() {
        val handlers = createHandlers()
        handlers.pickPhotoAlbum(directChat)

        val cacheDir = StorageManager.getCacheDirectory(activity)
        val before = cacheDir.listFiles()?.filter { it.name.startsWith("album_") }.orEmpty().toSet()

        val uri1 = registerContent("content://test/c_photo", "image/jpeg")
        val uri2 = registerContent("content://test/c_video", "video/mp4")

        handlers.receivePhotoAlbum(Activity.RESULT_OK, clipIntent(listOf(uri1, uri2)))
        awaitCondition { ShadowDialog.getLatestDialog() is OptionsMenuDialog }

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val after = cacheDir.listFiles()?.filter { it.name.startsWith("album_") }.orEmpty().toSet()
        assertEquals(before, after)
    }

    @Test
    fun albumMediaItemDefaultsToPhoto() {
        val item = AlbumMediaItem("/tmp/a.jpg")
        assertFalse(item.isVideo)
    }

    @Test
    fun uncompressedAlbumSendsDocumentAlbumWithDisableContentTypeDetectionAndPreservedExtensions() {
        composeEditText.setText("Scanned receipts")
        val handlers = createHandlers()
        handlers.pickPhotoAlbum(directChat)

        val uri1 = registerContent("content://test/page1", "image/jpeg")
        val uri2 = registerContent("content://test/page2", "image/png")
        val uri3 = registerContent("content://test/clip3", "video/mp4")

        handlers.receivePhotoAlbum(Activity.RESULT_OK, clipIntent(listOf(uri1, uri2, uri3)))
        awaitCondition { ShadowDialog.getLatestDialog() is OptionsMenuDialog }

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Toggle Send Without Compression ON (index 1) and Send Silently ON (index 4), then click row 0 ("Send Album as Files")
        clickOption(dialog, 1)
        clickOption(dialog, 4)
        clickOption(dialog, 0)
        awaitCondition { capturedAlbumRequest != null }

        val req = capturedAlbumRequest!!
        assertTrue(req.options.disableNotification)
        assertEquals(3, req.inputMessageContents.size)
        val docs = req.inputMessageContents.map { it as TdApi.InputMessageDocument }
        assertTrue(docs.all { it.document.disableContentTypeDetection })
        assertTrue((docs[0].document.document as TdApi.InputFileLocal).path.endsWith(".jpg"))
        assertTrue((docs[1].document.document as TdApi.InputFileLocal).path.endsWith(".png"))
        assertTrue((docs[2].document.document as TdApi.InputFileLocal).path.endsWith(".mp4"))
        assertEquals("Scanned receipts", docs[0].caption.text)
        assertEquals("", docs[1].caption.text)
        assertEquals("", docs[2].caption.text)
        assertTrue(notifications.any { !it.second && it.first.contains("without compression", ignoreCase = true) })
    }
}
