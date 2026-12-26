// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaStorePickerIntegrationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var provider: StubMediaStoreProvider
    private lateinit var originalSdCardDetector: (android.content.Context) -> File?
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        provider = StubMediaStoreProvider(tempFolder.newFolder("picker_blobs"), activity.contentResolver)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)
        originalSdCardDetector = StorageManager.sdCardDetector
        StorageManager.invalidateCache()
        notifications.clear()
    }

    @After
    fun tearDown() {
        StorageManager.sdCardDetector = originalSdCardDetector
        StorageManager.invalidateCache()
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun captureString(captor: ArgumentCaptor<String>): String = captor.capture() ?: ""

    private fun directChat(): ChatModel =
        ChatModel(
            id = 77L,
            title = "Chat",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "C",
        )

    private fun awaitCondition(condition: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun visibleMenuLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { idx ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(idx))
            adapter.onBindViewHolder(holder, idx)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    private fun clickMenuOption(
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
    fun imageBrowserScanDeviceImagesCombinesMediaStoreAndSdCardAndBindsContentUri() {
        val sdRoot = tempFolder.newFolder("SDCARD")
        val sdAppFiles = File(sdRoot, "Android/data/com.teleflip.app/files").apply { mkdirs() }
        val sdDcim = File(sdRoot, "DCIM").apply { mkdirs() }
        val sdOnly = File(sdDcim, "sd_pic.jpg").apply { writeBytes(ByteArray(32) { 1 }) }
        StorageManager.sdCardDetector = { sdAppFiles }
        StorageManager.invalidateCache()

        provider.addItem(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 10L, "gallery.jpg", 200L, "jpg-data".toByteArray())

        val entries = ImageBrowserDialog.scanDeviceImages(activity)
        assertEquals(listOf("gallery.jpg", sdOnly.name), entries.map { it.name })
        assertNotNull(entries.first().contentUri)

        val dialog = ImageBrowserDialog(activity, onOpenImage = { _, _, _ -> }, initialEntries = entries)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 480, 800)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, rv.adapter?.itemCount)
    }

    @Test
    fun conversationMenusDocumentPickerQueriesMediaStoreAndStagesContentUriToCache() {
        val payload = "pdf-bytes-api34".toByteArray()
        provider.addItem(MediaStore.Downloads.EXTERNAL_CONTENT_URI, 5L, "manual.pdf", 500L, payload)

        val menus =
            ConversationMenus(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications += msg to isErr },
                commitInputEngines = {},
                views = ConversationMenusViews(etComposeInput = { null }),
                host = noopConversationHost(),
            )

        menus.showSendMediaPicker(directChat(), isPhoto = false)
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        awaitCondition { visibleMenuLabels(dialog).any { it.contains("manual.pdf") } }

        clickMenuOption(dialog, 1)
        awaitCondition { notifications.any { it.first.contains("manual.pdf") } }

        val pathCaptor = ArgumentCaptor.forClass(String::class.java)
        verify(telegramManager).sendDocument(
            anyLong(),
            captureString(pathCaptor),
            anyString(),
            anyBoolean(),
            org.mockito.ArgumentMatchers.isNull(),
            anyLong(),
            anyLong(),
        )
        val stagedFile = File(pathCaptor.value)
        assertTrue(stagedFile.exists())
        assertArrayEquals(payload, stagedFile.readBytes())
    }

    @Test
    fun sendOptionsDialogsVideoPickerQueriesMediaStoreAndStagesGifUriToCache() {
        val gifPayload = "GIF89a-payload".toByteArray()
        provider.addItem(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 9L, "wave.gif", 600L, gifPayload)

        val dialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications += msg to isErr },
                commitInputEngines = {},
                host = noopSendHost(),
            )

        dialogs.showSendVideoOrGifPicker(directChat())
        shadowOf(Looper.getMainLooper()).idle()
        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        awaitCondition { visibleMenuLabels(pickerDialog).any { it.contains("wave.gif") } }

        clickMenuOption(pickerDialog, 1)
        val deliveryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(deliveryDialog, 0)
        awaitCondition { notifications.any { it.first.contains("wave.gif") } }

        val pathCaptor = ArgumentCaptor.forClass(String::class.java)
        verify(telegramManager).sendAnimation(
            anyLong(),
            captureString(pathCaptor),
            anyString(),
            anyBoolean(),
            org.mockito.ArgumentMatchers.isNull(),
            anyBoolean(),
            anyLong(),
            anyLong(),
            anyBoolean(),
        )
        val stagedFile = File(pathCaptor.value)
        assertTrue(stagedFile.exists())
        assertArrayEquals(gifPayload, stagedFile.readBytes())
    }

    @Test
    fun sendOptionsDialogsVideoPickerStagesVideoUriAndCallsSendVideo() {
        val mp4Payload = "mp4-video-payload".toByteArray()
        provider.addItem(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, 12L, "clip.mp4", 700L, mp4Payload)

        val dialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications += msg to isErr },
                commitInputEngines = {},
                host = noopSendHost(),
            )

        dialogs.showSendVideoOrGifPicker(directChat())
        shadowOf(Looper.getMainLooper()).idle()
        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        awaitCondition { visibleMenuLabels(pickerDialog).any { it.contains("clip.mp4") } }

        clickMenuOption(pickerDialog, 1)
        val deliveryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(deliveryDialog, 0)
        awaitCondition { notifications.any { it.first.contains("clip.mp4") } }

        val pathCaptor = ArgumentCaptor.forClass(String::class.java)
        verify(telegramManager).sendVideo(
            anyLong(),
            captureString(pathCaptor),
            anyInt(),
            anyString(),
            anyBoolean(),
            org.mockito.ArgumentMatchers.isNull(),
            anyBoolean(),
            anyLong(),
            anyBoolean(),
            anyLong(),
            anyBoolean(),
        )
        val stagedFile = File(pathCaptor.value)
        assertTrue(stagedFile.exists())
        assertArrayEquals(mp4Payload, stagedFile.readBytes())
    }

    @Test
    fun conversationMenusPhotoAndStickerPickersStageMediaStoreUrisAndSend() {
        val photoPayload = "jpeg-photo-bytes".toByteArray()
        val stickerPayload = "webp-sticker-bytes".toByteArray()
        provider.addItem(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 21L, "sunset.jpg", 800L, photoPayload)
        provider.addItem(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 22L, "wave.webp", 900L, stickerPayload)

        val menus =
            ConversationMenus(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications += msg to isErr },
                commitInputEngines = {},
                views = ConversationMenusViews(etComposeInput = { null }),
                host = noopConversationHost(),
            )

        // Photo pick mode via ImageBrowserDialog
        menus.showSendMediaPicker(directChat(), isPhoto = true, isSticker = false)
        shadowOf(Looper.getMainLooper()).idle()
        val browserDialog = ShadowDialog.getLatestDialog() as ImageBrowserDialog
        awaitCondition {
            val rv = browserDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            (rv?.adapter?.itemCount ?: 0) >= 2
        }
        val rv = browserDialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 480, 800)
        shadowOf(Looper.getMainLooper()).idle()
        // Row 0 is newest ("wave.webp"), row 1 is "sunset.jpg"
        rv.findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val photoDeliveryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(photoDeliveryDialog, 0)
        awaitCondition { notifications.any { it.first.contains("sunset.jpg") } }

        val photoCaptor = ArgumentCaptor.forClass(String::class.java)
        verify(telegramManager).sendPhoto(
            anyLong(),
            captureString(photoCaptor),
            anyString(),
            anyBoolean(),
            org.mockito.ArgumentMatchers.isNull(),
            anyBoolean(),
            anyLong(),
            anyBoolean(),
            anyLong(),
            anyBoolean(),
        )
        assertArrayEquals(photoPayload, File(photoCaptor.value).readBytes())

        // Sticker pick mode
        ShadowDialog.reset()
        menus.showSendMediaPicker(directChat(), isPhoto = true, isSticker = true)
        shadowOf(Looper.getMainLooper()).idle()
        val stickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        awaitCondition { visibleMenuLabels(stickerDialog).any { it.contains("wave.webp") } }
        clickMenuOption(stickerDialog, 1)

        val stickerCaptor = ArgumentCaptor.forClass(String::class.java)
        awaitCondition {
            try {
                verify(telegramManager).sendLocalSticker(anyLong(), captureString(stickerCaptor), anyLong(), anyLong())
                true
            } catch (_: AssertionError) {
                false
            }
        }
        assertArrayEquals(stickerPayload, File(stickerCaptor.value).readBytes())
    }

    private fun noopConversationHost(): ConversationMenusHost =
        object : ConversationMenusHost {
            override fun refreshAfterTimerChange(updated: ChatModel) = Unit

            override fun pickerIntent(type: String): Intent = Intent(type)

            override fun launchStickerPicker(intent: Intent) = Unit

            override fun launchPhotoPicker(intent: Intent) = Unit

            override fun launchDocumentPicker(intent: Intent) = Unit

            override fun showBotCommands(chat: ChatModel) = Unit

            override fun initiateAudioCall(
                userId: Long,
                onResult: (Boolean, String?) -> Unit,
            ) = Unit
        }

    private fun noopSendHost(): SendOptionsHost =
        object : SendOptionsHost {
            override fun dispatchOutbound(
                chat: ChatModel,
                disableNotification: Boolean,
                schedulingState: TdApi.MessageSchedulingState?,
                disableLinkPreview: Boolean,
                effectId: Long,
            ) = Unit

            override fun draftText(): String = ""

            override fun isEditing(): Boolean = false

            override fun clearDraft() = Unit

            override fun launchVideoPicker() = Unit
        }

    private class StubMediaStoreProvider(
        private val blobDir: File,
        private val contentResolver: android.content.ContentResolver,
    ) : ContentProvider() {
        private val rowsByCollection = LinkedHashMap<Uri, MutableList<Array<Any?>>>()
        private val blobsByUri = HashMap<Uri, File>()

        fun addItem(
            collection: Uri,
            id: Long,
            name: String,
            modifiedSec: Long,
            bytes: ByteArray,
        ) {
            rowsByCollection.getOrPut(collection) { mutableListOf() }.add(
                arrayOf(id, name, modifiedSec, modifiedSec, bytes.size.toLong(), 0),
            )
            val uri = ContentUris.withAppendedId(collection, id)
            blobsByUri[uri] = File(blobDir, "${id}_$name").apply { writeBytes(bytes) }
            shadowOf(contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val columns =
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.IS_PENDING,
                )
            return MatrixCursor(columns).apply {
                rowsByCollection[uri].orEmpty().forEach { addRow(it) }
            }
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            val file = blobsByUri[uri] ?: throw java.io.FileNotFoundException("No blob for $uri")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String? = null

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
    }
}
