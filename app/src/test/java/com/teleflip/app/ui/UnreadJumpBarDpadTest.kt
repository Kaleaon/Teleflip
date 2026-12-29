package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h640dp")
class UnreadJumpBarDpadTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    private val chatId = 3001L
    private val sampleMessages =
        listOf(
            MessageModel(
                id = 201L,
                chatId = chatId,
                senderName = "Alex",
                text = "Updated the build script",
                time = "14:12",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
            ),
            MessageModel(
                id = 202L,
                chatId = chatId,
                senderName = "You",
                text = "Thanks, checking now",
                time = "14:13",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                secondaryMetadata = MessageSecondaryMetadata(unreadReactionCount = 2),
            ),
            MessageModel(
                id = 203L,
                chatId = chatId,
                senderName = "Sam",
                text = "@you can you verify the APK?",
                time = "14:15",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                secondaryMetadata = MessageSecondaryMetadata(containsUnreadMention = true),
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
        TelegramManager.resetInstanceForTesting()
    }

    private fun openChat(
        unreadMentionCount: Int = 3,
        unreadReactionCount: Int = 2,
        messages: List<MessageModel> = sampleMessages,
    ): ChatModel {
        val chat =
            ChatModel(
                id = chatId,
                title = "Engineering Group",
                lastMessage = messages.lastOrNull()?.text.orEmpty(),
                time = "14:15",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "EG",
                unreadMentionCount = unreadMentionCount,
                unreadReactionCount = unreadReactionCount,
            )

        val messagesField = TelegramManager::class.java.getDeclaredField("_messages")
        messagesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val messagesFlow = messagesField.get(telegramManager) as MutableStateFlow<Map<Long, List<MessageModel>>>
        messagesFlow.value = mapOf(chatId to messages)

        val chatsField = TelegramManager::class.java.getDeclaredField("_chats")
        chatsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val chatsFlow = chatsField.get(telegramManager) as MutableStateFlow<List<ChatModel>>
        chatsFlow.value = listOf(chat)

        val renderMethod =
            MainActivity::class.java.getDeclaredMethod(
                "renderConversation",
                ChatModel::class.java,
                java.lang.Long::class.java,
            )
        renderMethod.isAccessible = true
        renderMethod.invoke(activity, chat, null)
        ShadowLooper.idleMainLooper()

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

    private fun getField(name: String): Any? {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.get(activity)
    }

    @Test
    fun openingChatShowsJumpBarOnlyWhenUnreadCountsPositive() {
        openChat(unreadMentionCount = 3, unreadReactionCount = 2)

        val bar = activity.findViewById<View>(R.id.layout_unread_jump_bar)
        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        val reactionPill = activity.findViewById<Button>(R.id.btn_jump_unread_reaction)

        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals(View.VISIBLE, mentionPill.visibility)
        assertEquals(View.VISIBLE, reactionPill.visibility)
        assertEquals("@ 3", mentionPill.text.toString())
        assertEquals("♡ 2", reactionPill.text.toString())
        assertEquals("Jump to unread mention, 3 remaining", mentionPill.contentDescription.toString())
        assertEquals("Jump to unread reaction, 2 remaining", reactionPill.contentDescription.toString())

        openChat(unreadMentionCount = 0, unreadReactionCount = 0)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_unread_jump_bar).visibility)
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btn_jump_unread_mention).visibility)
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btn_jump_unread_reaction).visibility)
    }

    @Test
    fun dpadTraversesBetweenMessagesJumpToBottomUnreadBarReplyBarAndCompose() {
        openChat(unreadMentionCount = 3, unreadReactionCount = 2)

        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)
        val replyBar = activity.findViewById<View>(R.id.layout_reply_edit_bar)
        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        val reactionPill = activity.findViewById<Button>(R.id.btn_jump_unread_reaction)
        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        replyBar.visibility = View.VISIBLE
        btnJumpToBottom.visibility = View.VISIBLE
        etCompose.requestFocus()
        ShadowLooper.idleMainLooper()

        // Up from compose: compose -> replyBar -> rv_messages (<= 2 Up presses)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(replyBar.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(203L, getField("focusedMessageId"))

        // Down from last message enters unified horizontal jump strip at first visible pill (mentionPill)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(mentionPill.hasFocus())
        assertEquals("Clear all", tvLeft.text.toString())
        assertEquals("Jump", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        // Right/Left across all pills in the unified strip: mention -> reaction -> jumpToBottom
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(reactionPill.hasFocus())
        assertEquals("Clear all", tvLeft.text.toString())
        assertEquals("Jump", tvCenter.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(btnJumpToBottom.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(reactionPill.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(mentionPill.hasFocus())

        // Up from unified jump strip returns directly to message list
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(mentionPill.hasFocus())
        assertEquals(203L, getField("focusedMessageId"))

        // Down: rv_messages -> unified jump strip -> replyBar -> etCompose
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(mentionPill.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(replyBar.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(etCompose.hasFocus())
    }

    @Test
    fun centerOnReactionPillJumpsToOutboundMessageAndMarksViewed() {
        openChat(unreadMentionCount = 0, unreadReactionCount = 2)
        Mockito.reset(mockClient)

        val reactionPill = activity.findViewById<Button>(R.id.btn_jump_unread_reaction)
        reactionPill.requestFocus()
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))

        val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(reqCaptor.capture(), handlerCaptor.capture())

        val searchIdx = reqCaptor.allValues.indexOfFirst { it is TdApi.SearchChatMessages }
        assertTrue("Expected SearchChatMessages call", searchIdx >= 0)
        val searchReq = reqCaptor.allValues[searchIdx] as TdApi.SearchChatMessages
        assertTrue(searchReq.filter is TdApi.SearchMessagesFilterUnreadReaction)

        val tdMsg = TdApi.Message().apply { id = 202L }
        handlerCaptor.allValues[searchIdx].onResult(TdApi.FoundChatMessages(1, arrayOf(tdMsg), 0L))
        ShadowLooper.idleMainLooper()

        assertEquals(202L, getField("focusedMessageId"))

        val postCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(postCaptor.capture(), Mockito.any())
        assertTrue(
            "Jumping to outbound reacted message must send ViewMessages(forceRead=true)",
            postCaptor.allValues.any {
                it is TdApi.ViewMessages &&
                    it.chatId == chatId &&
                    it.messageIds.contentEquals(longArrayOf(202L)) &&
                    it.forceRead
            },
        )
    }

    @Test
    fun centerOnMentionPillFetchesUncachedMessageViaJumpToMessage() {
        openChat(unreadMentionCount = 1, unreadReactionCount = 0)
        Mockito.reset(mockClient)

        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        mentionPill.requestFocus()
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_CENTER))

        val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(reqCaptor.capture(), handlerCaptor.capture())

        val searchIdx = reqCaptor.allValues.indexOfFirst { it is TdApi.SearchChatMessages }
        assertTrue(searchIdx >= 0)
        val uncachedId = 99L
        val tdMsg = TdApi.Message().apply { id = uncachedId }
        handlerCaptor.allValues[searchIdx].onResult(TdApi.FoundChatMessages(1, arrayOf(tdMsg), 0L))
        ShadowLooper.idleMainLooper()

        val getMsgCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val getMsgHandlers = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(getMsgCaptor.capture(), getMsgHandlers.capture())

        val getIdx = getMsgCaptor.allValues.indexOfFirst { it is TdApi.GetMessage && it.messageId == uncachedId }
        assertTrue("Expected GetMessage via jumpToMessage for uncached mention", getIdx >= 0)
    }

    @Test
    fun leftSoftkeyClearAllInvokesReadAllAndRestoresFocus() {
        openChat(unreadMentionCount = 3, unreadReactionCount = 0)
        Mockito.reset(mockClient)

        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        val bar = activity.findViewById<View>(R.id.layout_unread_jump_bar)
        mentionPill.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(mentionPill.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_MENU))

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
        assertTrue(
            "Left softkey Clear all must send ReadAllChatMentions",
            captor.allValues.any { it is TdApi.ReadAllChatMentions && it.chatId == chatId },
        )

        assertEquals(View.GONE, mentionPill.visibility)
        assertEquals(View.GONE, bar.visibility)
        assertFalse("Hidden mention pill must not retain focus", mentionPill.hasFocus())
        val currentFocus = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        assertTrue("Focus must be restored to a visible view", currentFocus != null && currentFocus.isShown)
    }

    @Test
    fun liveChatUpdateHidesFocusedPillAndRestoresFocus() {
        val chat = openChat(unreadMentionCount = 2, unreadReactionCount = 0)
        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        mentionPill.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(mentionPill.hasFocus())

        val chatsField = TelegramManager::class.java.getDeclaredField("_chats")
        chatsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val chatsFlow = chatsField.get(telegramManager) as MutableStateFlow<List<ChatModel>>
        chatsFlow.value = listOf(chat.copy(unreadMentionCount = 0))
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, mentionPill.visibility)
        assertFalse(mentionPill.hasFocus())
        val currentFocus = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        assertTrue("Focus must be restored after live update hides pill", currentFocus != null && currentFocus.isShown)
    }

    @Test
    fun keypadDigitTypingFromJumpPillRoutesToComposeInput() {
        openChat(unreadMentionCount = 2, unreadReactionCount = 0)
        val mentionPill = activity.findViewById<Button>(R.id.btn_jump_unread_mention)
        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)

        mentionPill.requestFocus()
        ShadowLooper.idleMainLooper()
        assertTrue(mentionPill.hasFocus())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_2))
        assertTrue("T9 keypad digit should move focus to compose input", etCompose.hasFocus())
    }
}
