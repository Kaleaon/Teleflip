package com.teleflip.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.browser.MessageEntity
import com.teleflip.app.browser.MessageEntityKind
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class QuoteReplyFlowTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun dialogOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }

    @Test
    fun messageOptionsMenu_showsQuoteOptionForTextAndHidesForMediaOnly() {
        val activity = createActivity()
        val quotedSelections = mutableListOf<Pair<MessageModel, QuoteChunk>>()
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) {}

                override fun showReactionPicker(msg: MessageModel) {}

                override fun startReply(msg: MessageModel) {}

                override fun startQuotedReply(
                    msg: MessageModel,
                    quote: QuoteChunk,
                ) {
                    quotedSelections.add(msg to quote)
                }

                override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) {}

                override fun currentChat(): ChatModel? = null

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {}
            }
        val dialogs =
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
                        compose = composeHost,
                        assist = mock(MessageAssistHost::class.java),
                        media = mock(MessageMediaHost::class.java),
                    ),
            )

        val mediaOnly =
            MessageModel(
                id = 11L,
                chatId = 1L,
                senderName = "Bob",
                text = "",
                mediaCaption = "",
                mediaType = MediaType.VOICE,
                time = "10:00",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(mediaOnly)
        ShadowLooper.idleMainLooper()
        val mediaDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val mediaTitles = dialogOptionTitles(mediaDialog)
        assertTrue(mediaTitles.any { it.contains("Reply to Message") })
        assertFalse(mediaTitles.any { it.contains("Quote Part & Reply") })
        mediaDialog.dismiss()

        val textMsg =
            MessageModel(
                id = 12L,
                chatId = 1L,
                senderName = "Alice",
                text = "First sentence. Second question? Third line!",
                time = "10:01",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(textMsg)
        ShadowLooper.idleMainLooper()
        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val menuTitles = dialogOptionTitles(menuDialog)
        val replyIdx = menuTitles.indexOfFirst { it.contains("Reply to Message") }
        val quoteIdx = menuTitles.indexOfFirst { it.contains("Quote Part & Reply") }
        assertTrue(replyIdx >= 0)
        assertEquals(replyIdx + 1, quoteIdx)

        // Press digit key for "Quote Part & Reply"
        menuDialog.onKeyDown(KeyEvent.KEYCODE_1 + quoteIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + quoteIdx))
        ShadowLooper.idleMainLooper()

        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val chunkTitles = dialogOptionTitles(pickerDialog)
        assertEquals(listOf("First sentence.", "Second question?", "Third line!"), chunkTitles)

        // Press '2' to select the second sentence
        pickerDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        assertEquals(1, quotedSelections.size)
        assertEquals(12L, quotedSelections.single().first.id)
        assertEquals(QuoteChunk("Second question?", 16), quotedSelections.single().second)

        // Single-chunk message: RSK returns to Message Actions menu where Reply to Message is available
        val singleChunkMsg =
            MessageModel(
                id = 13L,
                chatId = 1L,
                senderName = "Alice",
                text = "Just one sentence.",
                time = "10:02",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(singleChunkMsg)
        ShadowLooper.idleMainLooper()
        val singleMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val singleQuoteIdx = dialogOptionTitles(singleMenu).indexOfFirst { it.contains("Quote Part & Reply") }
        singleMenu.onKeyDown(KeyEvent.KEYCODE_1 + singleQuoteIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + singleQuoteIdx))
        ShadowLooper.idleMainLooper()
        val singlePicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("Just one sentence."), dialogOptionTitles(singlePicker))

        singlePicker.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogOptionTitles(returnedMenu).any { it.contains("Reply to Message") })
    }

    @Test
    fun replyEditComposeFlow_setsQuotePreviewFocusesInputDispatchesQuoteAndClearsOnCancel() {
        val activity = createActivity()
        val root = LinearLayout(activity)
        val layoutBar = LinearLayout(activity).apply { visibility = View.GONE }
        val tvPreview = TextView(activity)
        val etCompose = EditText(activity).apply { isFocusableInTouchMode = true }
        root.addView(layoutBar)
        root.addView(tvPreview)
        root.addView(etCompose)
        activity.setContentView(root)

        val chat =
            ChatModel(
                id = 42L,
                title = "Group",
                lastMessage = "",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "G",
                chatType = ChatType.GROUP,
            )
        var activeReply: MessageModel? = null
        var activeQuote: QuoteChunk? = null
        var activeEdit: MessageModel? = null

        val manager = mock(TelegramManager::class.java)
        `when`(manager.getSlowModeRemainingSeconds(42L)).thenReturn(0)

        val flow =
            ReplyEditComposeFlow(
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                views =
                    object : ReplyEditComposeViews {
                        override fun etComposeInput(): EditText = etCompose

                        override fun layoutReplyEditBar(): View = layoutBar

                        override fun tvReplyEditPreview(): TextView = tvPreview

                        override fun layoutSlowModeBanner(): View? = null
                    },
                host =
                    object : ReplyEditComposeHost {
                        override fun activeReplyMessage(): MessageModel? = activeReply

                        override fun setActiveReplyMessage(msg: MessageModel?) {
                            activeReply = msg
                        }

                        override var activeReplyQuote: QuoteChunk?
                            get() = activeQuote
                            set(value) {
                                activeQuote = value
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

        val targetMsg =
            MessageModel(
                id = 500L,
                chatId = 42L,
                senderName = "Alice",
                text = "Hello! Can we meet at 5?",
                time = "10:02",
                isOutbound = false,
            )
        val quote = QuoteChunk("Can we meet at 5?", 7)

        flow.startReplyToMessage(targetMsg, quote)

        assertEquals(View.VISIBLE, layoutBar.visibility)
        assertTrue(tvPreview.text.toString().contains("Can we meet at 5?"))
        assertTrue(etCompose.hasFocus())
        assertEquals(targetMsg, activeReply)
        assertEquals(quote, activeQuote)

        // Cancel reply mode clears both activeReplyMessage and activeReplyQuote
        flow.clearReplyOrEditMode()
        assertNull(activeReply)
        assertNull(activeQuote)
        assertEquals(View.GONE, layoutBar.visibility)
        assertEquals("", tvPreview.text.toString())

        // Start quoted reply again and send
        flow.startReplyToMessage(targetMsg, quote)
        etCompose.setText("Yes, 5 works!")
        flow.dispatchOutboundMessageWithOptions(chat)

        verify(manager).sendMessage(
            chatId = 42L,
            text = "Yes, 5 works!",
            replyToMessageId = 500L,
            disableNotification = false,
            schedulingState = null,
            disableLinkPreview = false,
            effectId = 0L,
            entities = emptyList(),
            quoteText = "Can we meet at 5?",
            quotePosition = 7,
        )
        assertNull(activeReply)
        assertNull(activeQuote)
    }

    @Test
    fun messageAdapter_rendersPartialQuoteInTvReplyQuote() {
        val activity = createActivity()
        val parent = FrameLayout(activity)
        val adapter = MessageAdapter()
        val quotedReply =
            MessageModel(
                id = 900L,
                chatId = 42L,
                senderName = "You",
                text = "Yes, 5 works!",
                time = "10:03",
                isOutbound = true,
                replyToMessageId = 500L,
                replyToPreview = "Can we meet at 5?",
            )
        adapter.submitList(listOf(quotedReply))
        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0)

        val tvReplyQuote = holder.itemView.findViewById<TextView>(R.id.tv_reply_quote)
        assertEquals(View.VISIBLE, tvReplyQuote.visibility)
        assertEquals("↩ Can we meet at 5?", tvReplyQuote.text.toString())
    }

    private fun createOptionsDialogs(
        activity: AppCompatActivity,
        notifications: MutableList<Pair<String, Boolean>>,
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) {}

                override fun showReactionPicker(msg: MessageModel) {}

                override fun startReply(msg: MessageModel) {}

                override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) {}

                override fun currentChat(): ChatModel? = null

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {}
            }
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = mock(TelegramManager::class.java),
            notify = { text, isError -> notifications.add(text to isError) },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = mock(TelegramFeatureMenus::class.java),
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { mock(VoicePlayer::class.java) },
            hosts =
                MessageOptionsHosts(
                    compose = composeHost,
                    assist = mock(MessageAssistHost::class.java),
                    media = mock(MessageMediaHost::class.java),
                ),
        )
    }

    @Test
    fun messageEntityMenus_dispatchesCodeEntityToClipboard() {
        val activity = createActivity()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val entityMenus =
            MessageEntityMenus(
                activity = activity,
                manager = mock(TelegramManager::class.java),
                menu = { _, _ -> },
                confirm = { _, _, _ -> },
                notify = { text, isError -> notifications.add(text to isError) },
                browse = {},
                openChat = {},
                openMessage = { _, _ -> },
                currentChatProvider = { null },
                hashtagSearchLauncher = { null },
            )
        val rawCode = "val a = 1\n  val b = 2"
        val msg =
            MessageModel(
                id = 20L,
                chatId = 1L,
                senderName = "Bot",
                text = rawCode,
                time = "10:10",
                isOutbound = false,
            )

        entityMenus.dispatch(msg, MessageEntity(MessageEntityKind.CODE, "val a = 1 val b = 2", rawCode))

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip!!
        assertEquals("Telegram Code", clip.description.label.toString())
        assertEquals(rawCode, clip.getItemAt(0).text.toString())
        assertEquals(listOf("Copied code to clipboard" to false), notifications)
    }

    @Test
    fun messageOptionsMenu_copyCodeVisibilityDirectCopyAndMultiCodePicker() {
        val activity = createActivity()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createOptionsDialogs(activity, notifications)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val plainMsg =
            MessageModel(
                id = 21L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hello without code.",
                time = "10:11",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(plainMsg)
        ShadowLooper.idleMainLooper()
        val plainDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(dialogOptionTitles(plainDialog).contains("Copy Code"))
        plainDialog.dismiss()

        val singleCodeMsg =
            MessageModel(
                id = 22L,
                chatId = 1L,
                senderName = "Auth Bot",
                text = "Your login code is 482910",
                time = "10:12",
                isOutbound = false,
                formatting = listOf(MessageFormatting(19, 6, "code")),
            )
        dialogs.showMessageOptionsMenu(singleCodeMsg)
        ShadowLooper.idleMainLooper()
        val singleDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val singleTitles = dialogOptionTitles(singleDialog)
        val copyTextIdx = singleTitles.indexOf("Copy Text")
        val copyCodeIdx = singleTitles.indexOf("Copy Code")
        assertEquals(copyTextIdx + 1, copyCodeIdx)

        singleDialog.onKeyDown(KeyEvent.KEYCODE_1 + copyCodeIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + copyCodeIdx))
        ShadowLooper.idleMainLooper()
        assertEquals("Telegram Code", clipboard.primaryClip!!.description.label.toString())
        assertEquals("482910", clipboard.primaryClip!!.getItemAt(0).text.toString())
        assertEquals("Copied code to clipboard" to false, notifications.last())

        val multiLineBlock = "line1()\n  line2()"
        val multiCodeBody = "Run git status or:\n$multiLineBlock"
        val multiCodeMsg =
            MessageModel(
                id = 23L,
                chatId = 1L,
                senderName = "Dev",
                text = multiCodeBody,
                time = "10:13",
                isOutbound = false,
                formatting =
                    listOf(
                        MessageFormatting(multiCodeBody.indexOf("git status"), 10, "code"),
                        MessageFormatting(multiCodeBody.indexOf(multiLineBlock), multiLineBlock.length, "code"),
                    ),
            )
        dialogs.showMessageOptionsMenu(multiCodeMsg)
        ShadowLooper.idleMainLooper()
        val multiDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val multiCopyCodeIdx = dialogOptionTitles(multiDialog).indexOf("Copy Code")
        multiDialog.onKeyDown(KeyEvent.KEYCODE_1 + multiCopyCodeIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + multiCopyCodeIdx))
        ShadowLooper.idleMainLooper()

        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("git status", "line1() line2()"), dialogOptionTitles(pickerDialog))

        // Back returns to Message Options
        pickerDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val returnedCopyCodeIdx = dialogOptionTitles(returnedMenu).indexOf("Copy Code")
        assertTrue(returnedCopyCodeIdx >= 0)

        // Open picker again and select second multi-line block
        returnedMenu.onKeyDown(KeyEvent.KEYCODE_1 + returnedCopyCodeIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + returnedCopyCodeIdx))
        ShadowLooper.idleMainLooper()
        val reopenedPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        reopenedPicker.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        assertEquals("Telegram Code", clipboard.primaryClip!!.description.label.toString())
        assertEquals(multiLineBlock, clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun messageOptionsMenu_copyPartVisibilitySelectionAndBackNavigation() {
        val activity = createActivity()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = createOptionsDialogs(activity, notifications)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val singleChunkMsg =
            MessageModel(
                id = 24L,
                chatId = 1L,
                senderName = "Alice",
                text = "Only one sentence here.",
                time = "10:14",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(singleChunkMsg)
        ShadowLooper.idleMainLooper()
        val singleDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(dialogOptionTitles(singleDialog).contains("Copy Part"))
        singleDialog.dismiss()

        val multiChunkMsg =
            MessageModel(
                id = 25L,
                chatId = 1L,
                senderName = "Alice",
                text = "First line.\nSecond sentence? Third part!",
                time = "10:15",
                isOutbound = false,
            )
        dialogs.showMessageOptionsMenu(multiChunkMsg)
        ShadowLooper.idleMainLooper()
        val multiDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val multiTitles = dialogOptionTitles(multiDialog)
        val copyPartIdx = multiTitles.indexOf("Copy Part")
        assertTrue(copyPartIdx >= 0)

        multiDialog.onKeyDown(KeyEvent.KEYCODE_1 + copyPartIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + copyPartIdx))
        ShadowLooper.idleMainLooper()
        val chunkPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("First line.", "Second sentence?", "Third part!"), dialogOptionTitles(chunkPicker))

        // Back returns to Message Options
        chunkPicker.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val returnedCopyPartIdx = dialogOptionTitles(returnedMenu).indexOf("Copy Part")
        assertTrue(returnedCopyPartIdx >= 0)

        // Open picker again and copy second chunk
        returnedMenu.onKeyDown(KeyEvent.KEYCODE_1 + returnedCopyPartIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + returnedCopyPartIdx))
        ShadowLooper.idleMainLooper()
        val reopenedPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        reopenedPicker.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        assertEquals("Telegram Message", clipboard.primaryClip!!.description.label.toString())
        assertEquals("Second sentence?", clipboard.primaryClip!!.getItemAt(0).text.toString())
        assertEquals("Copied to clipboard" to false, notifications.last())
    }
}
