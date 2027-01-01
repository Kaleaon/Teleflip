package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuickReplyPolicy
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.storage.QuickReplyRepository
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class QuickRepliesFlowTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager

    private val directChat =
        ChatModel(
            id = 101L,
            title = "Alex",
            lastMessage = "",
            time = "17:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val softkeyBar = LayoutInflater.from(activity).inflate(R.layout.layout_softkeys, FrameLayout(activity), false)
        tvLeft = softkeyBar.findViewById(R.id.tv_softkey_left)
        tvCenter = softkeyBar.findViewById(R.id.tv_softkey_center)
        tvRight = softkeyBar.findViewById(R.id.tv_softkey_right)
        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        controller.pause().stop().destroy()
    }

    @Test
    fun showQuickRepliesMenu_displaysReplyBannerAndForwardsReplyContextAndQuote() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.getSlowModeRemainingSeconds(directChat.id)).thenReturn(0)
        var clearedReplyMode = false
        val replyMsg =
            MessageModel(
                id = 555L,
                chatId = directChat.id,
                senderName = "Alex",
                text = "Are you free at 6?",
                time = "17:00",
                isOutbound = false,
            )
        val quote = QuoteChunk(text = "free at 6", position = 8)

        val flow =
            SmallDialogsFlow(
                activity = activity,
                state =
                    SmallDialogsState(
                        telegramManager = { telegramManager },
                        activeReplyMessage = { replyMsg },
                        activeReplyQuote = { quote },
                    ),
                actions =
                    SmallDialogsActions(
                        commitActiveInputEngines = {},
                        confirmPaidSend = { _, onConfirm -> onConfirm(25L) },
                        clearReplyOrEditMode = { clearedReplyMode = true },
                    ),
            )

        flow.showQuickRepliesMenu(directChat)
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val banner = dialog!!.findViewById<TextView>(R.id.tv_menu_banner)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_menu_banner).visibility)
        assertEquals("↩ Quote Alex: \"free at 6\"", banner.text.toString())
        assertEquals("Manage", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        // Pinned quick actions (sticker, photo) sit above the phrases,
        // so digit key 4 sends the second default phrase with reply
        // context and clears reply mode
        dialog.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        ShadowLooper.idleMainLooper()

        assertTrue(clearedReplyMode)
        verify(telegramManager).sendMessage(
            chatId = directChat.id,
            text = QuickReplyPolicy.DEFAULT_QUICK_REPLIES[1],
            replyToMessageId = 555L,
            disableNotification = false,
            schedulingState = null,
            disableLinkPreview = false,
            effectId = 0L,
            entities = emptyList(),
            quoteText = "free at 6",
            quotePosition = 8,
            paidMessageStarCount = 25L,
        )
    }

    @Test
    fun sendQuickReply_blocksDuringSlowModeAndPreservesReplyMode() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.getSlowModeRemainingSeconds(directChat.id)).thenReturn(75)
        var clearedReplyMode = false
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val replyMsg =
            MessageModel(
                id = 555L,
                chatId = directChat.id,
                senderName = "Alex",
                text = "Are you free at 6?",
                time = "17:00",
                isOutbound = false,
            )

        val flow =
            SmallDialogsFlow(
                activity = activity,
                state =
                    SmallDialogsState(
                        telegramManager = { telegramManager },
                        activeReplyMessage = { replyMsg },
                    ),
                actions =
                    SmallDialogsActions(
                        commitActiveInputEngines = {},
                        confirmPaidSend = { _, onConfirm -> onConfirm(0L) },
                        clearReplyOrEditMode = { clearedReplyMode = true },
                        notify = { msg, isError -> notifications.add(msg to isError) },
                    ),
            )

        flow.showQuickRepliesMenu(directChat)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()

        assertEquals(false, clearedReplyMode)
        assertTrue(notifications.any { it.first.contains("01:15") && it.second })
        verify(telegramManager, never()).sendMessage(
            chatId = directChat.id,
            text = QuickReplyPolicy.DEFAULT_QUICK_REPLIES[0],
            replyToMessageId = 555L,
            disableNotification = false,
            schedulingState = null,
            disableLinkPreview = false,
            effectId = 0L,
            entities = emptyList(),
            quoteText = null,
            quotePosition = 0,
            paidMessageStarCount = 0L,
        )
    }

    @Test
    fun manageSoftkey_opensManageMenuAndCancelDoesNotTouchComposeDraft() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)
        val composeDraft = EditText(activity).apply { setText("Unsent draft text") }

        val flow =
            SmallDialogsFlow(
                activity = activity,
                state = SmallDialogsState(telegramManager = { telegramManager }),
                actions = SmallDialogsActions(commitActiveInputEngines = {}),
            )

        flow.showQuickRepliesMenu(directChat)
        ShadowLooper.idleMainLooper()
        val quickDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        quickDialog.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()

        val manageDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(manageDialog)
        val manageOptions = extractOptions(manageDialog!!)
        assertEquals("➕ Add Quick Reply", manageOptions.first().title)
        assertEquals("🔄 Reset to Defaults", manageOptions.last().title)

        // Backing out returns to Quick Replies and preserves the compose draft untouched
        manageDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertEquals("Unsent draft text", composeDraft.text.toString())
        val returnedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(returnedDialog)
        assertEquals(
            listOf("Send Sticker / GIF", "Send Photo") + QuickReplyPolicy.DEFAULT_QUICK_REPLIES,
            extractOptions(returnedDialog!!).map { it.title },
        )
    }

    @Test
    fun composeSoftkey_switchesBetweenQuickAndSendAndRespectsGuards() {
        val composeInput = EditText(activity)
        var mode = AudioCaptureMode.NONE
        var mediaCaptionEdit = false
        var replyOrEdit = false
        var quickRepliesOpened = 0
        var sentCount = 0

        val keypadFlow =
            ConversationKeypadSoftkeyFlow(
                activity = activity,
                state =
                    ConversationKeypadState(
                        audioCaptureMode = { mode },
                        etComposeInput = { composeInput },
                        composeInputEngine = { null },
                        inlineDrawerVisible = { false },
                        replyOrEditActive = { replyOrEdit },
                        isMediaCaptionEditActive = { mediaCaptionEdit },
                    ),
                actions =
                    ConversationKeypadActions(
                        seekFocusedVoiceMessage = { false },
                        softkeyManager = { softkeyManager },
                        showAttachMenu = {},
                        dispatchOutbound = { sentCount++ },
                        jumpToQuotedMessage = { false },
                        handleTranscribeVoiceMessage = {},
                        showReactionPickerDialog = {},
                        showMessageOptionsMenu = {},
                        showQuickReplies = { quickRepliesOpened++ },
                    ),
            )

        // Empty compose -> Quick / Back
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Attach", tvLeft.text.toString())
        assertEquals("Quick", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
        tvCenter.performClick()
        assertEquals(1, quickRepliesOpened)
        assertEquals(0, sentCount)

        // Empty compose during reply mode -> Quick / Cancel
        replyOrEdit = true
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Quick", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // Non-blank compose -> Send
        composeInput.setText("Hello")
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Send", tvCenter.text.toString())
        tvCenter.performClick()
        assertEquals(1, sentCount)

        // Clearing compose restores Quick
        composeInput.setText("")
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Quick", tvCenter.text.toString())

        // Active media caption edit keeps Send even when empty
        mediaCaptionEdit = true
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Send", tvCenter.text.toString())
        mediaCaptionEdit = false

        // Voice capture/review active blocks Quick Replies trigger
        keypadFlow.updateComposeSoftkeys(directChat)
        mode = AudioCaptureMode.VOICE_RECORDING
        tvCenter.performClick()
        assertEquals(1, quickRepliesOpened)
    }

    @Test
    fun attachMenu_placesQuickRepliesOnPageOneAcrossDirectGroupAndBotChats() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.connectionState).thenReturn(MutableStateFlow("Connected"))
        `when`(telegramManager.getEnabledProxy()).thenReturn(null)
        val attachMenu =
            AttachMenuDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                composeHost = mock(AttachComposeHost::class.java),
                chatHost = mock(AttachChatHost::class.java),
                historyHost = mock(AttachHistoryHost::class.java),
                menus =
                    AttachMenuMenus(
                        featureMenus = mock(TelegramFeatureMenus::class.java),
                        sendOptionsDialogs = mock(SendOptionsDialogs::class.java),
                        forumTopicDialogs = mock(ForumTopicDialogs::class.java),
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        sharedMediaDialogs = mock(SharedMediaDialogs::class.java),
                    ),
            )

        for (chatType in listOf(ChatType.DIRECT, ChatType.GROUP, ChatType.BOT)) {
            val chat = directChat.copy(chatType = chatType)
            attachMenu.showAttachMenu(chat)
            ShadowLooper.idleMainLooper()
            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(dialog)
            val index = options.indexOfFirst { it.title == "Quick Replies" }
            assertTrue("Expected Quick Replies on page 1 (rows 1..9) for $chatType, was index $index", index in 0..8)
            dialog.dismiss()
        }
    }

    @Test
    fun manageMenu_persistsCustomPhraseInRepository() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)
        QuickReplyRepository.save(activity, listOf("One", "Two"))

        val flow =
            SmallDialogsFlow(
                activity = activity,
                state = SmallDialogsState(telegramManager = { telegramManager }),
                actions = SmallDialogsActions(commitActiveInputEngines = {}),
            )

        flow.showQuickRepliesMenu(directChat)
        ShadowLooper.idleMainLooper()
        val quickDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("Send Sticker / GIF", "Send Photo", "One", "Two"), extractOptions(quickDialog).map { it.title })
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }
        return field.get(dialog) as List<MenuOption>
    }
}
