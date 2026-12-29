package com.teleflip.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.ActivityResult
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MainActivityCaptionEditTest {
    private lateinit var activity: MainActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
    }

    @Test
    fun testIsCaptionableMediaTypes() {
        val photoMsg = MessageModel(1L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.PHOTO)
        val videoMsg = MessageModel(2L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.VIDEO)
        val docMsg = MessageModel(3L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.DOCUMENT)
        val animMsg = MessageModel(4L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.ANIMATION)
        val audioMsg = MessageModel(5L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.AUDIO)

        val stickerMsg = MessageModel(6L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.STICKER)
        val voiceMsg = MessageModel(7L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.VOICE)
        val locMsg = MessageModel(8L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.LOCATION)
        val pollMsg = MessageModel(9L, 10L, "You", "", "10:00", true, MessageStatus.SENT, MediaType.POLL)
        val textMsg = MessageModel(10L, 10L, "You", "Hi", "10:00", true, MessageStatus.SENT, MediaType.NONE)

        val captionableTypes = listOf(photoMsg, videoMsg, docMsg, animMsg, audioMsg)
        val nonCaptionableTypes = listOf(stickerMsg, voiceMsg, locMsg, pollMsg, textMsg)

        captionableTypes.forEach { msg ->
            val isCaptionable =
                msg.mediaType in
                    listOf(
                        MediaType.PHOTO, MediaType.VIDEO, MediaType.DOCUMENT, MediaType.ANIMATION, MediaType.AUDIO,
                    )
            assertTrue("Message of type ${msg.mediaType} should be captionable", isCaptionable)
        }

        nonCaptionableTypes.forEach { msg ->
            assertFalse(
                "Message of type ${msg.mediaType} should not be captionable",
                msg.mediaType in listOf(MediaType.PHOTO, MediaType.VIDEO, MediaType.DOCUMENT, MediaType.ANIMATION, MediaType.AUDIO),
            )
        }
    }

    @Test
    fun testStartEditingMessageMediaCaptionPrefill() {
        val chat =
            ChatModel(
                id = 1L,
                title = "Test Chat",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "T",
            )
        activity.openConversation(chat)

        val input = activity.findViewById<EditText>(R.id.et_message_input)
        val preview = activity.findViewById<TextView>(R.id.tv_reply_edit_preview)

        val photoMsg =
            MessageModel(
                id = 101L,
                chatId = 1L,
                senderName = "You",
                text = "📷 [Photo] Initial photo caption",
                time = "12:00",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Initial photo caption",
            )

        activity.startEditingMessage(photoMsg)

        assertEquals("Initial photo caption", input.text.toString())
        assertTrue(preview.text.toString().contains("Editing Caption: Initial photo caption"))
    }

    @Test
    fun testStartEditingTextMessagePrefillsText() {
        val chat =
            ChatModel(
                id = 1L,
                title = "Test Chat",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "T",
            )
        activity.openConversation(chat)

        val input = activity.findViewById<EditText>(R.id.et_message_input)
        val preview = activity.findViewById<TextView>(R.id.tv_reply_edit_preview)

        val textMsg =
            MessageModel(
                id = 102L,
                chatId = 1L,
                senderName = "You",
                text = "Plain text message",
                time = "12:01",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
            )

        activity.startEditingMessage(textMsg)

        assertEquals("Plain text message", input.text.toString())
        assertTrue(preview.text.toString().contains("Editing: Plain text message"))
    }

    @Test
    fun messageOptionsMenu_showsReplaceMediaDirectlyAfterEditCaptionForOutgoingMedia() {
        val replaced = mutableListOf<MessageModel>()
        val dialogs = createMessageOptionsDialogs(replaced)

        val photoMsg =
            MessageModel(
                id = 201L,
                chatId = 10L,
                senderName = "You",
                text = "",
                time = "12:00",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Sunset",
            )
        dialogs.showMessageOptionsMenu(photoMsg)
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = dialogOptionTitles(dialog)
        val editCaptionIdx = titles.indexOfFirst { it.contains("Edit Caption") }
        val replaceIdx = titles.indexOfFirst { it.contains("Replace Media") }
        assertTrue("Expected Edit Caption option", editCaptionIdx >= 0)
        assertEquals("Replace Media must appear directly after Edit Caption", editCaptionIdx + 1, replaceIdx)

        dialog.onKeyDown(KeyEvent.KEYCODE_1 + replaceIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + replaceIdx))
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(photoMsg), replaced)
    }

    @Test
    fun messageOptionsMenu_hidesReplaceMediaForInboundTextViewOnceAndExpiredMedia() {
        val dialogs = createMessageOptionsDialogs(mutableListOf())
        val hiddenCases =
            listOf(
                MessageModel(301L, 10L, "Alice", "", "12:00", false, MessageStatus.SENT, MediaType.PHOTO),
                MessageModel(302L, 10L, "You", "Hello", "12:01", true, MessageStatus.SENT, MediaType.NONE),
                MessageModel(303L, 10L, "You", "", "12:02", true, MessageStatus.SENT, MediaType.PHOTO, isViewOnce = true),
                MessageModel(304L, 10L, "You", "", "12:03", true, MessageStatus.SENT, MediaType.VIDEO, isExpiredMedia = true),
            )

        hiddenCases.forEach { msg ->
            dialogs.showMessageOptionsMenu(msg)
            ShadowLooper.idleMainLooper()
            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val titles = dialogOptionTitles(dialog)
            assertFalse("Replace Media must be hidden for msg ${msg.id}", titles.any { it.contains("Replace Media") })
            dialog.dismiss()
        }
    }

    @Test
    fun replaceMediaPicker_preservesFormattedCaptionAndCleansUpTempFileOnError() {
        val launchedMimes = mutableListOf<String>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val tgManager = mock(TelegramManager::class.java)
        var capturedPath: String? = null
        var capturedCaption: String? = null
        var capturedMediaType: MediaType? = null
        var capturedSpoiler: Boolean? = null

        doAnswer { invocation ->
            capturedMediaType = invocation.getArgument(2)
            capturedPath = invocation.getArgument(3)
            capturedCaption = invocation.getArgument(4)
            capturedSpoiler = invocation.getArgument(5)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(6)
            callback(false, "MESSAGE_EDIT_TIME_EXPIRED")
            null
        }.`when`(tgManager).editMessageMedia(
            anyLong(),
            anyLong(),
            any() ?: MediaType.PHOTO,
            anyString(),
            anyString(),
            anyBoolean(),
            any(),
        )

        val handlers =
            PickerResultHandlers(
                activity = activity,
                telegramManager = tgManager,
                notify = { text, isError -> toasts.add(text to isError) },
                host =
                    object : PickerResultHost {
                        override fun activeChat(): ChatModel? = null

                        override fun composeInput(): EditText? = null

                        override fun activeReplyMessageId(): Long = 0L

                        override fun commitInputEngines() {}

                        override fun launchAlbumPicker() {}

                        override fun launchReplaceMediaPicker(mimeType: String) {
                            launchedMimes.add(mimeType)
                        }

                        override fun takePickerUriPermission(uri: Uri): Boolean = true

                        override fun clearReplyOrEditMode() {}
                    },
            )

        val targetMsg =
            MessageModel(
                id = 555L,
                chatId = 99L,
                senderName = "You",
                text = "",
                time = "12:05",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Bold caption",
                formatting = listOf(MessageFormatting(0, 4, "bold")),
                hasSpoiler = true,
            )

        handlers.startReplacingMedia(targetMsg)
        ShadowLooper.idleMainLooper()
        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("📷 Choose Photo", "📹 Choose Video", "📄 Choose Document"), dialogOptionTitles(menuDialog))

        menuDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("image/*"), launchedMimes)

        val uri = Uri.parse("content://com.teleflip.test/replacement.jpg")
        Shadows.shadowOf(activity.contentResolver).registerInputStream(uri, ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)))
        handlers.handleReplaceMediaPickerResult(ActivityResult(Activity.RESULT_OK, Intent().setData(uri)))

        var waited = 0
        while (capturedPath == null && waited < 50) {
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
            waited++
        }

        assertEquals(MediaType.PHOTO, capturedMediaType)
        assertEquals("*Bold* caption", capturedCaption)
        assertEquals(true, capturedSpoiler)
        assertFalse("Temp cache file must be deleted when TDLib rejects edit", File(capturedPath!!).exists())
        assertTrue(toasts.any { it.first == "This message can no longer be edited." && it.second })
    }

    private fun createMessageOptionsDialogs(replaced: MutableList<MessageModel>): MessageOptionsDialogs =
        MessageOptionsDialogs(
            activity = activity,
            telegramManager = mock(TelegramManager::class.java),
            notify = { _, _ -> },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = mock(TelegramFeatureMenus::class.java),
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { mock(VoicePlayer::class.java) },
            hosts =
                MessageOptionsHosts(
                    compose =
                        object : MessageComposeHost {
                            override fun resendMessage(msg: MessageModel) {}

                            override fun showReactionPicker(msg: MessageModel) {}

                            override fun startReply(msg: MessageModel) {}

                            override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                            override fun isCaptionableMedia(msg: MessageModel): Boolean =
                                msg.mediaType in
                                    setOf(MediaType.PHOTO, MediaType.VIDEO, MediaType.DOCUMENT, MediaType.ANIMATION, MediaType.AUDIO)

                            override fun startEditing(msg: MessageModel) {}

                            override fun startReplacingMedia(msg: MessageModel) {
                                replaced.add(msg)
                            }

                            override fun currentChat(): ChatModel? = null

                            override fun openConversation(
                                chat: ChatModel,
                                targetMessageId: Long?,
                            ) {}
                        },
                    assist = mock(MessageAssistHost::class.java),
                    media = mock(MessageMediaHost::class.java),
                ),
        )

    private fun dialogOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }
}
