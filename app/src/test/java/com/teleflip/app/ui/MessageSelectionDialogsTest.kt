package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class MessageSelectionDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var manager: TelegramManager
    private lateinit var messagesFlow: MutableStateFlow<Map<Long, List<MessageModel>>>
    private lateinit var chatsFlow: MutableStateFlow<List<ChatModel>>
    private lateinit var notifications: MutableList<Pair<String, Boolean>>
    private lateinit var sentRequests: MutableList<TdApi.Function<*>>

    private val groupChat = chat(id = 100L, title = "Trip Group", chatType = ChatType.GROUP)
    private val personalChat = chat(id = 200L, title = "Alex DM", chatType = ChatType.DIRECT)
    private val secretChat = chat(id = 300L, title = "Secret Alex", chatType = ChatType.DIRECT, isSecretChat = true)
    private val savedChat = chat(id = 999L, title = "Saved Messages", chatType = ChatType.DIRECT, isSavedMessages = true)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        notifications = mutableListOf()
        sentRequests = mutableListOf()
        messagesFlow = MutableStateFlow(emptyMap())
        chatsFlow = MutableStateFlow(listOf(groupChat, personalChat, secretChat))
        manager = mock(TelegramManager::class.java)
        `when`(manager.messages).thenReturn(messagesFlow)
        `when`(manager.chats).thenReturn(chatsFlow)
        `when`(manager.isSavedMessagesChat(100L)).thenReturn(false)
        `when`(manager.features).thenReturn(
            TelegramFeatures { req, cb ->
                sentRequests.add(req)
                val response =
                    when (req) {
                        is TdApi.ForwardMessages ->
                            TdApi.Messages(
                                req.messageIds.size,
                                req.messageIds.map { id -> TdApi.Message().apply { this.id = id } }.toTypedArray(),
                            )
                        else -> TdApi.Ok()
                    }
                cb(response)
            },
        )
    }

    @After
    fun tearDown() {
        if (!activity.isDestroyed) {
            controller.pause().stop().destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun messageOptionsMenu_exposesSelectMessagesOnPageOneAndPreselectsFocusedMessage() {
        val m1 = msg(id = 1L, sender = "Alex", text = "Flight tickets", time = "14:18")
        val m2 = msg(id = 2L, sender = "Maya", text = "Which terminal?", time = "14:19")
        messagesFlow.value = mapOf(groupChat.id to listOf(m1, m2))

        val featureMenus = createFeatureMenus()
        val optionsDialogs = createMessageOptionsDialogs(featureMenus, groupChat)

        optionsDialogs.showMessageOptionsMenu(m1)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = visibleRowTitles(menuDialog)
        val selectIdx = titles.indexOf("Select Messages")
        assertTrue("Select Messages must be on page 1 (found at $selectIdx in $titles)", selectIdx in 0..8)

        menuDialog.onKeyDown(KeyEvent.KEYCODE_1 + selectIdx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + selectIdx))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val header = picker.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertEquals("Select Messages • 1 selected", header)

        val rowTitles = visibleRowTitles(picker)
        val rowSubtitles = visibleRowSubtitles(picker)
        assertEquals(listOf("○ Maya · 14:19", "✓ Alex · 14:18"), rowTitles)
        assertEquals(listOf("Which terminal?", "Flight tickets"), rowSubtitles)
        picker.dismiss()
    }

    @Test
    fun attachEntryPoint_startsWithZeroSelected_andTogglePreservesFocusAcrossPages() {
        val msgs =
            (1..12).map { i ->
                msg(
                    id = i.toLong(),
                    sender = if (i % 2 == 0) "Maya" else "Alex",
                    text = "Message number $i",
                    time = "14:${10 + i}",
                )
            }
        messagesFlow.value = mapOf(groupChat.id to msgs)

        val featureMenus = createFeatureMenus()
        featureMenus.selectMessages(groupChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Select Messages • 0 selected • 1/2", picker.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        val hint = picker.findViewById<TextView>(R.id.tv_menu_hint).text.toString()
        assertTrue("Hint should include LSK: Actions ($hint)", hint.contains("LSK: Actions"))
        assertTrue("Hint should include Toggle ($hint)", hint.contains("1–9: Toggle"))

        // Focus row 2 (3rd visible item) on page 1 and toggle via center softkey
        val rv = picker.findViewById<RecyclerView>(R.id.rv_menu_options)
        val row2 = rv.findViewHolderForAdapterPosition(2)?.itemView
        assertNotNull(row2)
        row2!!.requestFocus()
        assertTrue(row2.isFocused)

        pressCenterSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame("Picker dialog should update in place without recreating", picker, ShadowDialog.getLatestDialog())
        assertEquals(0, picker.currentPage)
        assertEquals("Select Messages • 1 selected • 1/2", picker.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        assertTrue("Row 2 should remain focused after toggle", rv.findViewHolderForAdapterPosition(2)?.itemView?.isFocused == true)
        assertTrue(visibleRowTitles(picker)[2].startsWith("✓ "))

        // Move to page 2, focus row 1, toggle via center softkey, verify focus stays on row 1 of page 2
        picker.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, picker.currentPage)

        val page2Row1 = rv.findViewHolderForAdapterPosition(1)?.itemView
        assertNotNull(page2Row1)
        page2Row1!!.requestFocus()
        assertTrue(page2Row1.isFocused)

        pressCenterSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(1, picker.currentPage)
        assertEquals("Select Messages • 2 selected • 2/2", picker.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        assertTrue("Row 1 on page 2 should remain focused after toggle", rv.findViewHolderForAdapterPosition(1)?.itemView?.isFocused == true)
        assertTrue(visibleRowTitles(picker)[1].startsWith("✓ "))
        picker.dismiss()
    }

    @Test
    fun actionsSubmenu_copyTextCopiesChronologicallyWithSenderPrefixes() {
        val m1 = msg(id = 10L, sender = "Alex", text = "Flight tickets are booked", time = "14:18")
        val m2 = msg(id = 20L, sender = "Maya", text = "", mediaType = MediaType.PHOTO, mediaCaption = "Boarding pass", time = "14:20")
        messagesFlow.value = mapOf(groupChat.id to listOf(m1, m2))

        val featureMenus = createFeatureMenus()
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(10L, 20L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pressLeftSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(
            listOf("Forward selected", "Copy Text", "Save to Saved Messages", "Delete selected"),
            visibleRowTitles(actionsDialog),
        )

        // Choose "Copy Text" (key 2)
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals("Alex: Flight tickets are booked\nMaya: Boarding pass", copied)
        assertTrue(notifications.any { !it.second && it.first.contains("Copied") })
        assertFalse(picker.isShowing)
    }

    @Test
    fun actionsSubmenu_saveToSavedMessagesForwardsSortedIdsInSingleRequest() {
        val m1 = msg(id = 50L, sender = "Alex", text = "Note A", time = "14:18")
        val m2 = msg(id = 10L, sender = "Maya", text = "Note B", time = "14:10")
        messagesFlow.value = mapOf(groupChat.id to listOf(m2, m1))

        doAnswer { invocation ->
            val cb = invocation.getArgument<(ChatModel?, String?) -> Unit>(0)
            cb(savedChat, null)
            null
        }.`when`(manager).openSavedMessages(anyKotlin())

        val featureMenus = createFeatureMenus()
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(50L, 10L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pressLeftSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Choose "Save to Saved Messages" (key 3)
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val forward = sentRequests.filterIsInstance<TdApi.ForwardMessages>().single()
        assertEquals(savedChat.id, forward.chatId)
        assertEquals(groupChat.id, forward.fromChatId)
        assertArrayEquals(longArrayOf(10L, 50L), forward.messageIds)
        assertFalse(forward.sendCopy)
        assertFalse(forward.removeCaption)
        assertTrue(notifications.any { !it.second && it.first.contains("Saved Messages") })
    }

    @Test
    fun actionsSubmenu_forwardSelectedRoutesThroughCategoriesAndPrivacyFlags() {
        val m1 = msg(id = 30L, sender = "Alex", text = "Tickets", time = "14:18")
        val m2 = msg(id = 15L, sender = "Alex", text = "", mediaType = MediaType.PHOTO, mediaCaption = "Boarding pass", time = "14:15")
        messagesFlow.value = mapOf(groupChat.id to listOf(m2, m1))

        val featureMenus = createFeatureMenus()
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(30L, 15L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pressLeftSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Choose "Forward selected" (key 1)
        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Batch forward now routes through the multi-select
        // ChatPickerDialog (ForwardSaveDialogs.showBatchForwardDialog),
        // not the old category OptionsMenuDialog. It must exclude
        // secretChat and the source groupChat, leaving only personalChat.
        val chatPicker = ShadowDialog.getLatestDialog() as ChatPickerDialog
        assertEquals(listOf(personalChat.id), chatPicker.visibleChatsForTesting().map { it.id })

        // The Personal tab keeps the same single target.
        chatPicker.selectCategory(ForwardTargetCategory.PERSONAL)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(listOf(personalChat.id), chatPicker.visibleChatsForTesting().map { it.id })

        chatPicker.toggleChatSelection(personalChat)
        assertEquals(listOf(personalChat.id), chatPicker.selectedChatsForTesting().map { it.id })
        chatPicker.handleConfirmPress()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Forward Options dialog should offer Hide Sender Name AND Remove Caption
        val options1 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("Hide Sender Name", "Remove Caption", "Send 2 Messages"), visibleRowTitles(options1))

        // Toggle Hide Sender Name (key 1)
        options1.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val options2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("✓ Hide Sender Name", "Remove Caption", "Send 2 Messages"), visibleRowTitles(options2))

        // Toggle Remove Caption (key 2)
        options2.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val options3 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("✓ Hide Sender Name", "✓ Remove Caption", "Send 2 Messages"), visibleRowTitles(options3))

        // Send 2 Messages (key 3)
        options3.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val forward = sentRequests.filterIsInstance<TdApi.ForwardMessages>().single()
        assertEquals(personalChat.id, forward.chatId)
        assertEquals(groupChat.id, forward.fromChatId)
        assertArrayEquals(longArrayOf(15L, 30L), forward.messageIds)
        assertTrue("sendCopy must be true", forward.sendCopy)
        assertTrue("removeCaption must be true", forward.removeCaption)
    }

    @Test
    fun batchForward_omitsRemoveCaptionWhenNoCaptionsAndRejectsViewOnceOnly() {
        val viewOnce = msg(id = 1L, sender = "Alex", text = "Secret photo", time = "14:00").copy(isViewOnce = true)
        val plain = msg(id = 2L, sender = "Alex", text = "Plain text", time = "14:01")
        messagesFlow.value = mapOf(groupChat.id to listOf(viewOnce, plain))

        val featureMenus = createFeatureMenus()
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(1L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pressLeftSoftkey(picker)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertTrue(notifications.any { it.second && it.first.contains("cannot be forwarded") })
        picker.dismiss()

        // Plain message only: Remove Caption must be hidden
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(2L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val picker2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pressLeftSoftkey(picker2)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Batch forward routes through ChatPickerDialog; only
        // personalChat is an eligible target here.
        val chatPicker = ShadowDialog.getLatestDialog() as ChatPickerDialog
        assertEquals(listOf(personalChat.id), chatPicker.visibleChatsForTesting().map { it.id })
        chatPicker.toggleChatSelection(personalChat)
        chatPicker.handleConfirmPress()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("Hide Sender Name", "Send Message"), visibleRowTitles(optionsDialog))
        optionsDialog.dismiss()
    }

    private fun pressLeftSoftkey(dialog: OptionsMenuDialog) {
        dialog.findViewById<TextView>(R.id.tv_softkey_left).performClick()
    }

    private fun pressCenterSoftkey(dialog: OptionsMenuDialog) {
        dialog.findViewById<TextView>(R.id.tv_softkey_center).performClick()
    }

    private fun chat(
        id: Long,
        title: String,
        chatType: ChatType,
        isSecretChat: Boolean = false,
        isSavedMessages: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "14:00",
            unreadCount = 0,
            avatarLetters = title.take(2).uppercase(),
            chatType = chatType,
            isSecretChat = isSecretChat,
            isSavedMessages = isSavedMessages,
        )

    private fun createFeatureMenus(): TelegramFeatureMenus =
        TelegramFeatureMenus(
            activity = activity,
            manager = manager,
            notify = { text, isError -> notifications.add(text to isError) },
            openChat = {},
            openMessage = { _, _ -> },
            shareLocation = {},
            openBrowserUrl = {},
        )

    private fun createMessageOptionsDialogs(
        featureMenus: TelegramFeatureMenus,
        activeChat: ChatModel,
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) = Unit

                override fun showReactionPicker(msg: MessageModel) = Unit

                override fun startReply(msg: MessageModel) = Unit

                override fun jumpToQuotedMessage(quotedMessageId: Long) = Unit

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) = Unit

                override fun currentChat(): ChatModel = activeChat

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) = Unit
            }
        val assistHost =
            object : MessageAssistHost {
                override fun readAloud(msg: MessageModel) = Unit

                override fun translate(msg: MessageModel) = Unit

                override fun summarize(msg: MessageModel) = Unit

                override suspend fun hasLocalPhotoFileAsync(msg: MessageModel): Boolean = false

                override fun describeImage(msg: MessageModel) = Unit
            }
        val mediaHost =
            object : MessageMediaHost {
                override fun openMediaViewer(msg: MessageModel) = Unit

                override fun handlePaidMedia(msg: MessageModel) = Unit

                override fun showPollVote(msg: MessageModel) = Unit

                override fun playVoice(msg: MessageModel) = Unit

                override fun transcribeVoice(msg: MessageModel) = Unit

                override fun setVoiceSpeed(
                    msg: MessageModel,
                    speed: Float,
                ) = Unit

                override fun isMediaSpoilerRevealed(messageId: Long): Boolean = false

                override fun revealMediaSpoiler(msg: MessageModel) = Unit
            }
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = manager,
            notify = { text, isError -> notifications.add(text to isError) },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = featureMenus,
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { mock(VoicePlayer::class.java) },
            hosts = MessageOptionsHosts(composeHost, assistHost, mediaHost),
        )
    }

    private fun msg(
        id: Long,
        sender: String,
        text: String,
        time: String,
        mediaType: MediaType = MediaType.NONE,
        mediaCaption: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = groupChat.id,
            senderName = sender,
            text = text,
            time = time,
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
        )

    private fun visibleRowTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).mapNotNull { i ->
            rv.findViewHolderForAdapterPosition(i)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
        }
    }

    private fun visibleRowSubtitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).mapNotNull { i ->
            rv.findViewHolderForAdapterPosition(i)?.itemView?.findViewById<TextView>(R.id.tv_option_subtitle)?.text?.toString()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
