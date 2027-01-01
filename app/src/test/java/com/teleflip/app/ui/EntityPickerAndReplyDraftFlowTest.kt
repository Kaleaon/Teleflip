package com.teleflip.app.ui

import android.content.Intent
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class EntityPickerAndReplyDraftFlowTest {
    private fun createActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        return activity
    }

    @Test
    fun testSingleEntitySkipsPickerAndOpensConfirmPromptDirectly() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val openedUrls = mutableListOf<String>()
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = { openedUrls.add(it) },
            )
        val msg =
            MessageModel(
                id = 10L,
                chatId = 5L,
                senderName = "Alex",
                text = "Run /status",
                time = "10:42",
                isOutbound = false,
                formatting = listOf(MessageFormatting(4, 7, "botcommand")),
            )

        menus.entities(msg)
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        val titleView = dialog.findViewById<TextView>(R.id.tv_menu_title)
        assertTrue(titleView.text.toString().contains("Run bot command?"))
    }

    @Test
    fun testMultipleEntitiesOpenNumberedPickerWithActionSubtitles() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
        val text = "Ping @alex #weekend /status +15550148 ops@teleflip.app"
        val msg =
            MessageModel(
                id = 11L,
                chatId = 5L,
                senderName = "Alex",
                text = text,
                time = "10:42",
                isOutbound = false,
                formatting =
                    listOf(
                        MessageFormatting(text.indexOf("@alex"), 5, "mention"),
                        MessageFormatting(text.indexOf("#weekend"), 8, "hashtag"),
                        MessageFormatting(text.indexOf("/status"), 7, "botcommand"),
                        MessageFormatting(text.indexOf("+15550148"), 9, "phone"),
                        MessageFormatting(text.indexOf("ops@teleflip.app"), 16, "email"),
                    ),
            )

        menus.entities(msg)
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertEquals("Items in this message", dialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString())
    }

    @Test
    fun testHashtagOpensScopedMessagesSearchWithPrefilledQuery() {
        val activity = createActivity()
        val chat = ChatModel(5L, "Design Team", "Hi", "10:42", 0, ChatType.GROUP, "DT")
        val manager = mock(TelegramManager::class.java)
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(chat)))
        var capturedChat: ChatModel? = null
        var capturedHashtag: String? = null
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            ).apply {
                currentChatProvider = { chat }
                hashtagSearchLauncher = { targetChat, hashtag ->
                    capturedChat = targetChat
                    capturedHashtag = hashtag
                }
            }
        val msg =
            MessageModel(
                id = 12L,
                chatId = 5L,
                senderName = "Alex",
                text = "Check #weekend",
                time = "10:42",
                isOutbound = false,
                formatting = listOf(MessageFormatting(6, 8, "hashtag")),
            )

        menus.entities(msg)
        assertEquals(chat, capturedChat)
        assertEquals("#weekend", capturedHashtag)
    }

    @Test
    fun testPhoneAndEmailIntentsLaunchAfterConfirmation() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        val phoneMsg =
            MessageModel(
                id = 13L,
                chatId = 5L,
                senderName = "Alex",
                text = "Call +15550148",
                time = "10:42",
                isOutbound = false,
                formatting = listOf(MessageFormatting(5, 9, "phone")),
            )
        menus.entities(phoneMsg)
        val phoneConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        phoneConfirm.onKeyDown(android.view.KeyEvent.KEYCODE_2, android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_2))
        val dialIntent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertTrue(dialIntent.data.toString().startsWith("tel:"))

        val emailMsg =
            MessageModel(
                id = 14L,
                chatId = 5L,
                senderName = "Alex",
                text = "Mail ops@teleflip.app",
                time = "10:42",
                isOutbound = false,
                formatting = listOf(MessageFormatting(5, 16, "email")),
            )
        menus.entities(emailMsg)
        val emailConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        emailConfirm.onKeyDown(android.view.KeyEvent.KEYCODE_2, android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_2))
        val mailIntent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, mailIntent.action)
        assertTrue(mailIntent.data.toString().startsWith("mailto:"))
    }

    @Test
    fun testReplyEditComposeFlowPersistsAndClearsReplyDraftWithoutClobberingDuringEdit() {
        val activity = createActivity()
        val chat = ChatModel(5L, "Design Team", "Hi", "10:42", 0, ChatType.GROUP, "DT")
        val targetMsg =
            MessageModel(
                id = 99L,
                chatId = 5L,
                senderName = "Alex",
                text = "Ping @alex about #weekend deploy",
                time = "10:42",
                isOutbound = false,
            )
        val manager = mock(TelegramManager::class.java)
        val editText = EditText(activity).apply { setText("On it") }
        val replyBar = View(activity)
        val preview = TextView(activity)
        var activeReply: MessageModel? = null
        var activeQuote: QuoteChunk? = null
        var activeEdit: MessageModel? = null

        val flow =
            ReplyEditComposeFlow(
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                views =
                    object : ReplyEditComposeViews {
                        override fun etComposeInput(): EditText = editText

                        override fun layoutReplyEditBar(): View = replyBar

                        override fun tvReplyEditPreview(): TextView = preview

                        override fun layoutSlowModeBanner(): View? = null
                    },
                host =
                    object : ReplyEditComposeHost {
                        override var activeReplyQuote: QuoteChunk?
                            get() = activeQuote
                            set(value) {
                                activeQuote = value
                            }

                        override fun activeReplyMessage(): MessageModel? = activeReply

                        override fun setActiveReplyMessage(msg: MessageModel?) {
                            activeReply = msg
                        }

                        override fun activeEditMessage(): MessageModel? = activeEdit

                        override fun setActiveEditMessage(msg: MessageModel?) {
                            activeEdit = msg
                        }

                        override fun activeChat(): ChatModel = chat

                        override fun updateComposeSoftkeys(chat: ChatModel) {}

                        override fun cancelDraftSync() {}

                        override fun showFormattingMenu(onInsertTag: (String, String) -> Unit) {}

                        override fun showLargePasteOptions(
                            charCount: Int,
                            onSendAsTxt: () -> Unit,
                            onKeepEditing: () -> Unit,
                        ) {}
                    },
            )

        val quote = QuoteChunk("about #weekend", 11)
        flow.startReplyToMessage(targetMsg, quote)
        verify(manager).saveChatDraft(5L, "On it", 99L, "about #weekend", 11)

        flow.clearReplyOrEditMode()
        verify(manager).saveChatDraft(5L, "On it")

        // Editing an existing message must not overwrite saved reply draft
        val editManager = mock(TelegramManager::class.java)
        val editFlow =
            ReplyEditComposeFlow(
                telegramManager = editManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                views =
                    object : ReplyEditComposeViews {
                        override fun etComposeInput(): EditText = editText

                        override fun layoutReplyEditBar(): View = replyBar

                        override fun tvReplyEditPreview(): TextView = preview

                        override fun layoutSlowModeBanner(): View? = null
                    },
                host =
                    object : ReplyEditComposeHost {
                        override var activeReplyQuote: QuoteChunk?
                            get() = activeQuote
                            set(value) {
                                activeQuote = value
                            }

                        override fun activeReplyMessage(): MessageModel? = activeReply

                        override fun setActiveReplyMessage(msg: MessageModel?) {
                            activeReply = msg
                        }

                        override fun activeEditMessage(): MessageModel? = activeEdit

                        override fun setActiveEditMessage(msg: MessageModel?) {
                            activeEdit = msg
                        }

                        override fun activeChat(): ChatModel = chat

                        override fun updateComposeSoftkeys(chat: ChatModel) {}

                        override fun cancelDraftSync() {}

                        override fun showFormattingMenu(onInsertTag: (String, String) -> Unit) {}

                        override fun showLargePasteOptions(
                            charCount: Int,
                            onSendAsTxt: () -> Unit,
                            onKeepEditing: () -> Unit,
                        ) {}
                    },
            )
        editFlow.startEditingMessage(targetMsg)
        editFlow.clearReplyOrEditMode()
        verify(editManager, never()).saveChatDraft(5L, "", 0L, null, 0)
        verify(editManager, never()).saveChatDraft(5L, "")
    }

    @Test
    fun testUpdateChatDraftMessageSyncsReplyToFromAnotherClient() {
        val activity = createActivity()
        val manager = TelegramManager.getInstance(activity.applicationContext)
        val mockClient = mock(Client::class.java)
        manager.setTdClientForTesting(mockClient)
        val chat = ChatModel(55L, "Design Team", "Hi", "10:42", 0, ChatType.GROUP, "DT")
        manager.setChatsForTesting(listOf(chat))

        val tdDraft =
            TdApi.DraftMessage(
                TdApi.InputMessageReplyToMessage(
                    321L,
                    TdApi.InputTextQuote(TdApi.FormattedText("deploy soon", emptyArray()), emptyArray(), 4),
                    0,
                    "",
                ),
                99999,
                TdApi.DraftMessageContentText(TdApi.FormattedText("On it", emptyArray()), null),
                0L,
                null,
            )
        manager.onResult(TdApi.UpdateChatDraftMessage(55L, tdDraft, emptyArray()))

        val synced = manager.getChatDraftState(55L)
        assertNotNull(synced)
        assertEquals("On it", synced?.text)
        assertEquals(321L, synced?.replyToMessageId)
        assertEquals("deploy soon", synced?.quoteText)
        assertEquals(4, synced?.quotePosition)

        // Cleanup singleton state
        manager.saveChatDraft(55L, "")
        assertNull(manager.getChatDraftState(55L))
    }

    @Test
    fun testSchemelessExternalUrlEntityNormalizesToHttpsOnConfirm() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val openedUrls = mutableListOf<String>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, isError -> notifications.add(msg to isError) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = { openedUrls.add(it) },
            )
        val msg =
            MessageModel(
                id = 15L,
                chatId = 5L,
                senderName = "Alex",
                text = "Watch youtube.com/watch?v=abc",
                time = "10:42",
                isOutbound = false,
                formatting = listOf(MessageFormatting(6, 23, "url", url = "youtube.com/watch?v=abc")),
            )

        menus.entities(msg)
        val confirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirm.onKeyDown(
            android.view.KeyEvent.KEYCODE_2,
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_2),
        )

        assertTrue(notifications.none { it.first == "Unsupported link type" })
        val startedIntent = shadowOf(activity).nextStartedActivity
        if (openedUrls.isNotEmpty()) {
            assertEquals(listOf("https://youtube.com/watch?v=abc"), openedUrls)
        } else {
            assertNotNull(startedIntent)
            assertEquals(Intent.ACTION_VIEW, startedIntent.action)
            assertEquals("https://youtube.com/watch?v=abc", startedIntent.data.toString())
        }
    }
}
