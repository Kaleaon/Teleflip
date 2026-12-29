package com.teleflip.app

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InChatSearchSession
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.InChatSearchSessionController
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h800dp")
@Suppress("LargeClass")
class MainActivityConversationDpadTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    private val chatId = 2001L
    private val sampleMessages =
        listOf(
            MessageModel(
                id = 101L,
                chatId = chatId,
                senderName = "Alice",
                text = "First pinned message",
                time = "10:00",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                isPinned = true,
            ),
            MessageModel(
                id = 102L,
                chatId = chatId,
                senderName = "Bob",
                text = "Second pinned message",
                time = "10:01",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                isPinned = true,
            ),
            MessageModel(
                id = 103L,
                chatId = chatId,
                senderName = "Alice",
                text = "Replying to first",
                time = "10:02",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                replyToMessageId = 101L,
                replyToPreview = "Alice: First pinned message",
            ),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun openTestConversation(
        pinnedIds: List<Long> = listOf(101L, 102L),
        messages: List<MessageModel> = sampleMessages,
    ): ChatModel {
        val chat =
            ChatModel(
                id = chatId,
                title = "Alice",
                lastMessage = messages.lastOrNull()?.text.orEmpty(),
                time = "10:02",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AL",
                pinnedMessageIds = pinnedIds,
            )

        val messagesField = TelegramManager::class.java.getDeclaredField("_messages")
        messagesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val messagesFlow = messagesField.get(telegramManager) as MutableStateFlow<Map<Long, List<MessageModel>>>
        messagesFlow.value = mapOf(chatId to messages)

        val renderMethod =
            MainActivity::class.java.getDeclaredMethod(
                "renderConversation",
                ChatModel::class.java,
                java.lang.Long::class.java,
            )
        renderMethod.isAccessible = true
        renderMethod.invoke(activity, chat, null)
        ShadowLooper.idleMainLooper()

        // Lay out conversation views so RecyclerView ViewHolders exist and can take focus.
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 320, 800)
        ShadowLooper.idleMainLooper()

        return chat
    }

    private fun dispatchDown(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
        return handled
    }

    private fun dispatchUp(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        ShadowLooper.idleMainLooper()
        return handled
    }

    private fun getField(name: String): Any? {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.get(activity)
    }

    private fun focusMessage(pos: Int) {
        val method =
            MainActivity::class.java.getDeclaredMethod(
                "focusMessageAt",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(activity, pos, 0)
        ShadowLooper.idleMainLooper()
    }

    private fun getDialogOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(dialog) as List<MenuOption>
    }

    @Test
    fun testDpadUpAtRowZeroLoadsHistoryAndFocusesPinnedBannerAndCenterCyclesPins() {
        openTestConversation(pinnedIds = listOf(101L, 102L))
        Mockito.reset(mockClient)

        val pinnedBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        val pinnedText = activity.findViewById<TextView>(R.id.tv_pinned_banner_text)
        val tvCenterSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, pinnedBanner.visibility)
        assertTrue(pinnedText.text.toString().contains("First pinned message"))

        focusMessage(0)
        assertEquals(101L, getField("focusedMessageId"))

        // D-pad Up at row 0 triggers older history load AND focuses visible pinned banner
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue("Pinned banner should receive focus", pinnedBanner.hasFocus())
        assertEquals("Jump", tvCenterSoftkey.text.toString())

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
        assertTrue(
            "D-pad Up at row 0 must request older history via GetChatHistory",
            captor.allValues.any { it is TdApi.GetChatHistory && it.fromMessageId == 101L },
        )

        // Pressing Center on pinned banner jumps to first pin and cycles banner text to second pin
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(101L, getField("focusedMessageId"))
        assertTrue(pinnedText.text.toString().contains("Second pinned message"))

        // D-pad Up again reaches banner, Center jumps to second pin
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(pinnedBanner.hasFocus())
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(102L, getField("focusedMessageId"))
        assertTrue(pinnedText.text.toString().contains("First pinned message"))

        // D-pad Down from pinned banner returns to row 0
        pinnedBanner.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(101L, getField("focusedMessageId"))
    }

    @Test
    fun testVerticalAndHorizontalDpadRoutingAcrossBottomZones() {
        openTestConversation()

        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)
        val btnSend = activity.findViewById<Button>(R.id.btn_send)
        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val replyBar = activity.findViewById<View>(R.id.layout_reply_edit_bar)
        val btnCancelReply = activity.findViewById<Button>(R.id.btn_cancel_reply_edit)
        val tvCenterSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Make bottom controls visible
        val startReplyMethod =
            MainActivity::class.java.getDeclaredMethod("startReplyToMessage", MessageModel::class.java)
        startReplyMethod.isAccessible = true
        startReplyMethod.invoke(activity, sampleMessages[0])
        ShadowLooper.idleMainLooper()
        btnJumpToBottom.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper()

        assertTrue("Compose input should have focus after startReplyToMessage", etCompose.hasFocus())
        assertEquals(View.VISIBLE, btnJumpToBottom.visibility)

        // Horizontal: compose (empty/at end) -> DPAD_RIGHT -> btn_send -> DPAD_LEFT -> compose
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Send button should receive focus", btnSend.hasFocus())
        assertEquals("Send", tvCenterSoftkey.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("Compose input should regain focus", etCompose.hasFocus())

        // Vertical Up: compose -> reply bar -> jump to bottom -> rv_messages
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue("Reply bar should receive focus", replyBar.isFocused)
        assertEquals("Jump", tvCenterSoftkey.text.toString())

        // Horizontal on reply bar: reply bar -> DPAD_RIGHT -> btn_cancel_reply_edit -> DPAD_LEFT -> reply bar
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Cancel reply button should receive focus", btnCancelReply.isFocused)
        assertEquals("Cancel", tvCenterSoftkey.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("Reply bar should regain focus", replyBar.isFocused)

        // Continue Up: reply bar -> rv_messages directly (<= 2 Up presses from compose)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertNotNull("Message list should receive focus", getField("focusedMessageId"))

        // Vertical Down from bottom-most message: rv_messages -> btn_jump_to_bottom -> reply bar -> compose
        focusMessage(sampleMessages.size - 1)
        btnJumpToBottom.visibility = View.VISIBLE
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Jump to bottom should be focused stepping down from messages", btnJumpToBottom.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Reply bar should be focused stepping down from jump to bottom", replyBar.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Compose input should be focused stepping down from reply bar", etCompose.hasFocus())

        // Center on reply bar jumps to replied message
        replyBar.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(101L, getField("focusedMessageId"))

        // Center on btn_cancel_reply_edit clears reply mode and focuses compose
        btnCancelReply.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(getField("activeReplyMessage"))
        assertEquals(View.GONE, replyBar.visibility)
        assertTrue(etCompose.hasFocus())
    }

    @Test
    fun testRightSoftkeyShowsCancelAndClearsReplyAndEditModesBeforeExitingChat() {
        openTestConversation()

        val tvRightSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_right)
        val replyBar = activity.findViewById<View>(R.id.layout_reply_edit_bar)
        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)

        assertEquals("Back", tvRightSoftkey.text.toString())

        // Enter reply mode -> right softkey updates to Cancel
        val startReplyMethod =
            MainActivity::class.java.getDeclaredMethod("startReplyToMessage", MessageModel::class.java)
        startReplyMethod.isAccessible = true
        startReplyMethod.invoke(activity, sampleMessages[0])
        ShadowLooper.idleMainLooper()

        assertEquals("Cancel", tvRightSoftkey.text.toString())
        assertEquals(View.VISIBLE, replyBar.visibility)

        // Pressing right softkey cancels reply mode without leaving CONVERSATION
        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_RIGHT))
        assertNull("Reply mode should be cleared", getField("activeReplyMessage"))
        assertEquals(View.GONE, replyBar.visibility)
        assertEquals("Back", tvRightSoftkey.text.toString())
        assertEquals("CONVERSATION", getField("currentScreen").toString())

        // Enter edit mode -> right softkey updates to Cancel
        activity.startEditingMessage(sampleMessages[1])
        ShadowLooper.idleMainLooper()
        assertEquals("Cancel", tvRightSoftkey.text.toString())
        assertEquals("Second pinned message", etCompose.text.toString())

        // Pressing right softkey cancels edit mode without leaving CONVERSATION
        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_RIGHT))
        assertNull("Edit mode should be cleared", getField("activeEditMessage"))
        assertEquals("", etCompose.text.toString())
        assertEquals("Back", tvRightSoftkey.text.toString())
        assertEquals("CONVERSATION", getField("currentScreen").toString())

        // Pressing right softkey again (no active reply/edit) leaves CONVERSATION
        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_RIGHT))
        assertEquals("CHAT_LIST", getField("currentScreen").toString())
    }

    @Test
    fun testHidingFocusedPinnedBannerRestoresFocusToMessages() {
        val chat = openTestConversation(pinnedIds = listOf(101L))
        val pinnedBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)

        pinnedBanner.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(pinnedBanner.hasFocus())

        // Unpin all messages so updatePinnedMessageBanner hides the focused banner
        val updatePinnedMethod =
            MainActivity::class.java.getDeclaredMethod(
                "updatePinnedMessageBanner",
                ChatModel::class.java,
                List::class.java,
            )
        updatePinnedMethod.isAccessible = true
        updatePinnedMethod.invoke(activity, chat.copy(pinnedMessageIds = emptyList()), sampleMessages)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, pinnedBanner.visibility)
        assertFalse(pinnedBanner.hasFocus())
        assertTrue("Focus should return to rv_messages when pinned banner hides", rv.hasFocus())
    }

    @Test
    fun testQuotedMessageJumpInMessageOptionsMenuAndAccessibilityAction() {
        openTestConversation()
        val replyMsg = sampleMessages[2]
        val plainMsg = sampleMessages[0]

        val showOptionsMenuMethod =
            MainActivity::class.java.getDeclaredMethod("showMessageOptionsMenu", MessageModel::class.java)
        showOptionsMenuMethod.isAccessible = true

        // Plain message should NOT expose Jump to Quoted Message
        showOptionsMenuMethod.invoke(activity, plainMsg)
        ShadowLooper.idleMainLooper()
        val plainDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        assertNull(
            "Non-reply message should not show Jump to Quoted Message",
            getDialogOptions(plainDialog).find { it.title == "⤴ Jump to Quoted Message" },
        )
        plainDialog.dismiss()
        ShadowLooper.idleMainLooper()

        // Reply message SHOULD expose Jump to Quoted Message and focus target message 101L
        showOptionsMenuMethod.invoke(activity, replyMsg)
        ShadowLooper.idleMainLooper()
        val replyDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val jumpOption = getDialogOptions(replyDialog).find { it.title == "⤴ Jump to Quoted Message" }
        assertNotNull("Reply message should show Jump to Quoted Message", jumpOption)

        focusMessage(2)
        assertEquals(103L, getField("focusedMessageId"))
        jumpOption!!.action.invoke()
        ShadowLooper.idleMainLooper()
        assertEquals("Selecting menu jump option should focus quoted message 101L", 101L, getField("focusedMessageId"))

        // Accessibility action should also jump to quoted message 101L
        focusMessage(2)
        assertEquals(103L, getField("focusedMessageId"))
        val handleA11yMethod =
            MainActivity::class.java.getDeclaredMethod(
                "handleMessageAccessibilityAction",
                Int::class.javaPrimitiveType,
                MessageModel::class.java,
            )
        handleA11yMethod.isAccessible = true
        val handled = handleA11yMethod.invoke(activity, R.id.action_message_jump_to_quoted, replyMsg) as Boolean
        ShadowLooper.idleMainLooper()
        assertTrue("Accessibility jump action should return true for reply message", handled)
        assertEquals("Accessibility jump action should focus quoted message 101L", 101L, getField("focusedMessageId"))
    }

    @Test
    fun testTouchscreenClicksOnBannersAndButtonsWorkWithoutRegression() {
        openTestConversation(pinnedIds = listOf(101L, 102L))

        val pinnedBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val replyBar = activity.findViewById<View>(R.id.layout_reply_edit_bar)
        val btnCancelReply = activity.findViewById<Button>(R.id.btn_cancel_reply_edit)

        // Touch click on pinned banner jumps to first pinned message
        assertTrue(pinnedBanner.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals(101L, getField("focusedMessageId"))

        // Touch click on jump to bottom jumps to last message
        btnJumpToBottom.visibility = View.VISIBLE
        assertTrue(btnJumpToBottom.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals(103L, getField("focusedMessageId"))

        // Touch click on reply bar jumps to replied message, cancel button clears reply mode
        val startReplyMethod =
            MainActivity::class.java.getDeclaredMethod("startReplyToMessage", MessageModel::class.java)
        startReplyMethod.isAccessible = true
        startReplyMethod.invoke(activity, sampleMessages[0])
        ShadowLooper.idleMainLooper()

        assertTrue(replyBar.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals(101L, getField("focusedMessageId"))

        assertTrue(btnCancelReply.performClick())
        ShadowLooper.idleMainLooper()
        assertNull(getField("activeReplyMessage"))
        assertEquals(View.GONE, replyBar.visibility)
    }

    private fun messagesWithInlineControls(): List<MessageModel> =
        listOf(
            sampleMessages[0].copy(isPinned = false),
            MessageModel(
                id = 102L,
                chatId = chatId,
                senderName = "Alice",
                text = "🎤 [Voice Note]",
                time = "10:01",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.VOICE,
                durationSeconds = 5,
                replyToMessageId = 101L,
                replyToPreview = "Alice: First pinned message",
                reactions =
                    listOf(
                        MessageReactionSummary("👍", totalCount = 1, isChosen = false),
                        MessageReactionSummary("❤️", totalCount = 1, isChosen = false),
                    ),
            ),
            MessageModel(
                id = 103L,
                chatId = chatId,
                senderName = "Bob",
                text = "Bottom plain message",
                time = "10:02",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
            ),
        )

    @Test
    fun testInlineControlsDpadSteppingSoftkeySyncAndVerticalExit() {
        openTestConversation(pinnedIds = emptyList(), messages = messagesWithInlineControls())

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        val vh0 = rv.findViewHolderForAdapterPosition(0)!!
        val vh1 = rv.findViewHolderForAdapterPosition(1)!!
        val vh2 = rv.findViewHolderForAdapterPosition(2)!!
        val tvQuote = vh1.itemView.findViewById<View>(R.id.tv_reply_quote)
        val btnTranscribe = vh1.itemView.findViewById<View>(R.id.btn_transcribe)
        val tvReactions = vh1.itemView.findViewById<View>(R.id.tv_reactions)

        // Plain row clamps Left/Right on itemView and consumes the key
        focusMessage(0)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(vh0.itemView.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(vh0.itemView.isFocused)

        // Row with all three inline controls steps Right and syncs softkeys
        focusMessage(1)
        assertEquals("Play", tvLeft.text.toString())
        assertEquals("Options", tvCenter.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvQuote.isFocused)
        assertEquals(102L, getField("focusedMessageId"))
        assertEquals("Options", tvLeft.text.toString())
        assertEquals("Jump", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(btnTranscribe.isFocused)
        assertEquals("Transcribe", tvCenter.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvReactions.isFocused)
        assertEquals("React", tvCenter.text.toString())

        // Clamps at end and steps back Left to itemView restoring row softkeys
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvReactions.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(btnTranscribe.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(tvQuote.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(vh1.itemView.isFocused)
        assertEquals("Play", tvLeft.text.toString())
        assertEquals("Options", tvCenter.text.toString())
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(vh1.itemView.isFocused)

        // Vertical Up/Down exits directly to adjacent rows even from a child control
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(btnTranscribe.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(101L, getField("focusedMessageId"))
        assertTrue(vh0.itemView.isFocused)

        focusMessage(1)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvReactions.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(103L, getField("focusedMessageId"))
        assertTrue(vh2.itemView.isFocused)
    }

    @Test
    fun testInlineControlsCenterActivationAndTouchClickParity() {
        openTestConversation(pinnedIds = emptyList(), messages = messagesWithInlineControls())

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val vh1 = rv.findViewHolderForAdapterPosition(1)!!
        val tvQuote = vh1.itemView.findViewById<View>(R.id.tv_reply_quote)
        val btnTranscribe = vh1.itemView.findViewById<View>(R.id.btn_transcribe)
        val tvReactions = vh1.itemView.findViewById<View>(R.id.tv_reactions)

        // Center on tv_reply_quote jumps to quoted message 101L
        focusMessage(1)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvQuote.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(101L, getField("focusedMessageId"))

        // Center on btn_transcribe triggers TdApi.RecognizeSpeech
        focusMessage(1)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(btnTranscribe.isFocused)
        Mockito.reset(mockClient)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        waitForRecognizeSpeech(102L)

        // Center on tv_reactions opens reaction picker dialog
        ShadowAlertDialog.reset()
        stubAvailableReactions()
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvReactions.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))
        val dpadDialog = waitForOptionsDialog()
        assertTrue(getDialogOptions(dpadDialog).any { it.title.contains("👍") })
        dpadDialog.dismiss()
        ShadowLooper.idleMainLooper()

        // Touchscreen performClick() parity on all three inline controls
        focusMessage(1)
        assertTrue(tvQuote.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals(101L, getField("focusedMessageId"))

        Mockito.reset(mockClient)
        assertTrue(btnTranscribe.performClick())
        waitForRecognizeSpeech(102L)

        ShadowAlertDialog.reset()
        stubAvailableReactions()
        assertTrue(tvReactions.performClick())
        val touchDialog = waitForOptionsDialog()
        assertTrue(getDialogOptions(touchDialog).any { it.title.contains("👍") })
        touchDialog.dismiss()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun testKeypadZeroJumpsToBottomWhenVisibleAndPreservesComposeInput() {
        openTestConversation(pinnedIds = emptyList())

        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)

        assertEquals("⬇ Jump to Bottom [0]", btnJumpToBottom.text.toString())

        // Scrolled up with a message focused and btn_jump_to_bottom visible: 0 jumps to bottom
        focusMessage(0)
        assertEquals(101L, getField("focusedMessageId"))
        btnJumpToBottom.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_0))
        assertTrue(dispatchUp(KeyEvent.KEYCODE_0))
        assertEquals("KEYCODE_0 should jump to the last message", 103L, getField("focusedMessageId"))
        assertFalse("Compose input should not gain focus when KEYCODE_0 jumps to bottom", etCompose.hasFocus())
        assertEquals("", etCompose.text.toString())

        // When et_message_input has focus, 0 still types a space into compose instead of jumping
        focusMessage(0)
        btnJumpToBottom.visibility = View.VISIBLE
        etCompose.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(etCompose.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_0))
        assertTrue(dispatchUp(KeyEvent.KEYCODE_0))
        assertTrue("Compose input should retain focus when typing 0", etCompose.hasFocus())
        assertEquals(" ", etCompose.text.toString())
        etCompose.setText("")

        // When audio capture/review mode is active, 0 and DPAD_RIGHT must not jump to bottom
        focusMessage(0)
        btnJumpToBottom.visibility = View.VISIBLE
        activity.pendingVoiceRecording = VoiceRecording(File("dummy.m4a"), 2)
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_0))
        assertTrue(dispatchUp(KeyEvent.KEYCODE_0))
        assertEquals("KEYCODE_0 must not jump during audio review", 101L, getField("focusedMessageId"))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse("DPAD_RIGHT must not focus jump button during audio review", btnJumpToBottom.isFocused)
        assertEquals(101L, getField("focusedMessageId"))
        activity.pendingVoiceRecording = null

        // When btn_jump_to_bottom is GONE, 0 does not jump to bottom and falls through to compose
        focusMessage(0)
        btnJumpToBottom.visibility = View.GONE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_0))
        assertTrue(dispatchUp(KeyEvent.KEYCODE_0))
        assertTrue("Compose input should receive KEYCODE_0 when jump button is hidden", etCompose.hasFocus())
        assertEquals(" ", etCompose.text.toString())
    }

    @Test
    fun testDpadRightFromMessageRowRoutesToJumpToBottomAndDpadLeftReturns() {
        openTestConversation(pinnedIds = emptyList(), messages = messagesWithInlineControls())

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        val vh0 = rv.findViewHolderForAdapterPosition(0)!!
        val vh1 = rv.findViewHolderForAdapterPosition(1)!!
        val tvQuote = vh1.itemView.findViewById<View>(R.id.tv_reply_quote)
        val btnTranscribe = vh1.itemView.findViewById<View>(R.id.btn_transcribe)
        val tvReactions = vh1.itemView.findViewById<View>(R.id.tv_reactions)

        // Plain row + btn_jump_to_bottom visible: DPAD_RIGHT focuses btn_jump_to_bottom
        focusMessage(0)
        btnJumpToBottom.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("DPAD_RIGHT from plain message should focus btn_jump_to_bottom", btnJumpToBottom.isFocused)
        assertNull("focusedMessageId should clear when btn_jump_to_bottom takes focus", getField("focusedMessageId"))
        assertEquals("Bottom", tvCenter.text.toString())

        // DPAD_LEFT from btn_jump_to_bottom returns focus to the message list
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse("btn_jump_to_bottom should lose focus on DPAD_LEFT", btnJumpToBottom.isFocused)
        assertNotNull("Message list should regain focus on DPAD_LEFT", getField("focusedMessageId"))

        // Row with inline controls + btn_jump_to_bottom visible: steps through all controls first, then jumps to pill
        focusMessage(1)
        btnJumpToBottom.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvQuote.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(btnTranscribe.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(tvReactions.isFocused)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("DPAD_RIGHT after last inline control should focus btn_jump_to_bottom", btnJumpToBottom.isFocused)
        assertNull(getField("focusedMessageId"))
        assertEquals("Bottom", tvCenter.text.toString())

        // DPAD_LEFT from btn_jump_to_bottom returns focus to the message list
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(btnJumpToBottom.isFocused)
        assertNotNull(getField("focusedMessageId"))

        // When btn_jump_to_bottom is GONE, DPAD_RIGHT clamps on the message row
        focusMessage(0)
        btnJumpToBottom.visibility = View.GONE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Plain row should keep focus when btn_jump_to_bottom is hidden", vh0.itemView.isFocused)
        assertFalse(btnJumpToBottom.isFocused)
    }

    @Test
    fun testInChatSearchBannerDpadUpAndHorizontalSkipsDisabledButtons() {
        openTestConversation(pinnedIds = emptyList())

        val searchController = getInChatSearchController()
        val btnPrev = activity.findViewById<Button>(R.id.btn_in_chat_search_prev)
        val btnNext = activity.findViewById<Button>(R.id.btn_in_chat_search_next)
        val btnList = activity.findViewById<Button>(R.id.btn_in_chat_search_list)
        val btnClose = activity.findViewById<Button>(R.id.btn_in_chat_search_close)

        val matches =
            listOf(
                MessageSearchResult(101L, chatId, "Alice", "Alice", "First pinned message", "10:00"),
                MessageSearchResult(102L, chatId, "Alice", "Bob", "Second pinned message", "10:01"),
            )

        // Match 1 of 2: btnPrev is disabled, so DPAD_UP from row 0 must focus btnNext.
        searchController.startSession(
            InChatSearchSession(
                chatId = chatId,
                query = "pinned",
                results = matches,
                currentIndex = 0,
                nextFromMessageId = 0L,
            ),
        )
        ShadowLooper.idleMainLooper()
        assertFalse("btnPrev should be disabled on match 1", btnPrev.isEnabled)
        assertTrue("btnNext should be enabled on match 1", btnNext.isEnabled)

        focusMessage(0)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue("DPAD_UP on match 1 should focus enabled btnNext", btnNext.isFocused)
        assertFalse("Disabled btnPrev must not receive focus", btnPrev.isFocused)

        // Last match (2 of 2): btnNext is disabled, so DPAD_RIGHT from btnPrev skips btnNext to btnList
        // and DPAD_LEFT from btnList returns to btnPrev.
        searchController.startSession(
            InChatSearchSession(
                chatId = chatId,
                query = "pinned",
                results = matches,
                currentIndex = 1,
                nextFromMessageId = 0L,
            ),
        )
        ShadowLooper.idleMainLooper()
        assertTrue("btnPrev should be enabled on last match", btnPrev.isEnabled)
        assertFalse("btnNext should be disabled on last match", btnNext.isEnabled)

        focusMessage(0)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue("DPAD_UP on last match should focus enabled btnPrev", btnPrev.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("DPAD_RIGHT from btnPrev should skip disabled btnNext to btnList", btnList.isFocused)
        assertFalse(btnNext.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("DPAD_RIGHT from btnList should focus btnClose", btnClose.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("DPAD_LEFT from btnClose should focus btnList", btnList.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("DPAD_LEFT from btnList should skip disabled btnNext back to btnPrev", btnPrev.isFocused)
    }

    private fun getInChatSearchController(): InChatSearchSessionController {
        val method = MainActivity::class.java.getDeclaredMethod("getInChatSearchSessionController")
        method.isAccessible = true
        return method.invoke(activity) as InChatSearchSessionController
    }

    // recognizeSpeech launches async (scope.launch in
    // MediaNoteFlow), so an immediate verify races the
    // send (CI #2241 lost that race on the touch half).
    // Poll the mock until the request lands.
    private fun waitForRecognizeSpeech(messageId: Long) {
        repeat(80) {
            ShadowLooper.idleMainLooper()
            val invocations = Mockito.mockingDetails(mockClient).invocations
            val sent = invocations.mapNotNull { it.arguments.getOrNull(0) as? TdApi.RecognizeSpeech }
            if (sent.any { it.messageId == messageId }) return
            Thread.sleep(25)
        }
        assertTrue("RecognizeSpeech for message $messageId was never sent", false)
    }

    private fun waitForOptionsDialog(): OptionsMenuDialog {
        repeat(40) {
            ShadowLooper.idleMainLooper()
            val dialog = ShadowAlertDialog.getLatestDialog() as? OptionsMenuDialog
            if (dialog != null && dialog.isShowing) return dialog
            Thread.sleep(25)
        }
        ShadowLooper.idleMainLooper()
        return ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
    }

    private fun stubAvailableReactions() {
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (fn is TdApi.GetMessageAvailableReactions) {
                handler?.onResult(
                    TdApi.AvailableReactions(
                        arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false)),
                        emptyArray(),
                        emptyArray(),
                        false,
                        false,
                        null,
                    ),
                )
            }
            null
        }.`when`(mockClient).send(Mockito.any(), Mockito.any())
    }
}
