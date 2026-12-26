package com.teleflip.app

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.StatusMessageDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h640dp")
class MainActivityQuoteJumpBackTest {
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
                text = "Flight itinerary: Terminal 2, gate B14, boarding at 08:30",
                time = "09:14",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                isPinned = true,
            ),
            MessageModel(
                id = 102L,
                chatId = chatId,
                senderName = "Bob",
                text = "Got it, saving this for Friday",
                time = "09:18",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                replyToMessageId = 101L,
                replyToPreview = "Alice: Flight itinerary: Terminal 2...",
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
                replyToPreview = "Alice: Flight itinerary: Terminal 2...",
            ),
        )

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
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
        pinnedIds: List<Long> = listOf(101L),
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

        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 320, 640)
        ShadowLooper.idleMainLooper()
        return chat
    }

    private fun getField(name: String): Any? {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.get(activity)
    }

    private fun focusMessage(pos: Int) {
        val m = MainActivity::class.java.getDeclaredMethod("focusMessageAt", Int::class.java, Int::class.java)
        m.isAccessible = true
        m.invoke(activity, pos, 0)
        ShadowLooper.idleMainLooper()
    }

    private fun dispatchDown(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
        return handled
    }

    @Test
    fun testUnloadedQuoteClickFiresOnceFetchesFromTdlibAndRollsBackOnError() {
        val messagesWithUnloadedQuote =
            listOf(
                MessageModel(
                    id = 201L,
                    chatId = chatId,
                    senderName = "Alice",
                    text = "Recent message",
                    time = "10:10",
                    isOutbound = false,
                    status = MessageStatus.SENT,
                    mediaType = MediaType.NONE,
                ),
                MessageModel(
                    id = 202L,
                    chatId = chatId,
                    senderName = "Bob",
                    text = "Replying to very old message",
                    time = "10:11",
                    isOutbound = true,
                    status = MessageStatus.SENT,
                    mediaType = MediaType.NONE,
                    replyToMessageId = 50L,
                    replyToPreview = "Alice: Flight itinerary...",
                ),
            )
        openTestConversation(pinnedIds = emptyList(), messages = messagesWithUnloadedQuote)

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val btnJumpBack = activity.findViewById<Button>(R.id.btn_jump_back)
        val tvRightSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_right)

        focusMessage(1)
        val vh = rv.findViewHolderForAdapterPosition(1)!!
        val tvQuote = vh.itemView.findViewById<View>(R.id.tv_reply_quote)

        val handlers = mutableListOf<Client.ResultHandler?>()
        Mockito.reset(mockClient)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            if (fn is TdApi.GetMessage) {
                handlers.add(invocation.getArgument(1))
            }
            null
        }.`when`(mockClient).send(Mockito.any(), Mockito.any())

        assertTrue(tvQuote.performClick())
        ShadowLooper.idleMainLooper()

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
        val getMessageCalls = captor.allValues.filterIsInstance<TdApi.GetMessage>()
        assertEquals("Quote click must dispatch GetMessage exactly once", 1, getMessageCalls.size)
        assertEquals(chatId, getMessageCalls[0].chatId)
        assertEquals(50L, getMessageCalls[0].messageId)
        assertEquals(50L, getField("pendingTargetMessageId"))
        assertEquals(View.VISIBLE, btnJumpBack.visibility)
        assertEquals("Return", tvRightSoftkey.text.toString())

        // Simulate deleted/missing quote error from TDLib -> rollback stack & toast
        handlers.single()?.onResult(TdApi.Error(404, "Message not found"))
        ShadowLooper.idleMainLooper()

        assertNull(getField("pendingTargetMessageId"))
        assertEquals(View.GONE, btnJumpBack.visibility)
        assertEquals("Back", tvRightSoftkey.text.toString())
        assertEquals("Quoted message not found", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testJumpBackChipFocusNavigationRskPriorityAndBackPop() {
        openTestConversation()

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val btnJumpBack = activity.findViewById<Button>(R.id.btn_jump_back)
        val btnJumpToBottom = activity.findViewById<Button>(R.id.btn_jump_to_bottom)
        val tvCenterSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRightSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertEquals(View.GONE, btnJumpBack.visibility)
        assertEquals("↩ Return to previous", btnJumpBack.text.toString())

        // Focus message 103L (index 2) and click its quote pointing to 101L
        focusMessage(2)
        val vh2 = rv.findViewHolderForAdapterPosition(2)!!
        val tvQuote = vh2.itemView.findViewById<View>(R.id.tv_reply_quote)
        assertTrue(tvQuote.performClick())
        ShadowLooper.idleMainLooper()

        assertEquals(101L, getField("focusedMessageId"))
        assertEquals(View.VISIBLE, btnJumpBack.visibility)
        assertEquals("Return", tvRightSoftkey.text.toString())

        // D-Pad routing with both btn_jump_back and btn_jump_to_bottom visible
        focusMessage(sampleMessages.size - 1)
        btnJumpToBottom.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Return chip should focus stepping down from messages", btnJumpBack.isFocused)
        assertEquals("Return", tvCenterSoftkey.text.toString())
        assertEquals("Return", tvRightSoftkey.text.toString())

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Jump to bottom should focus stepping right from Return chip", btnJumpToBottom.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("Return chip should focus stepping left from Jump to bottom", btnJumpBack.isFocused)

        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertNotNull("Message list should focus stepping up from Return chip", getField("focusedMessageId"))

        // RSK priority: reply mode ("Cancel") takes precedence over jump-back ("Return")
        val startReplyMethod =
            MainActivity::class.java.getDeclaredMethod("startReplyToMessage", MessageModel::class.java)
        startReplyMethod.isAccessible = true
        startReplyMethod.invoke(activity, sampleMessages[0])
        ShadowLooper.idleMainLooper()
        assertEquals("Cancel", tvRightSoftkey.text.toString())

        // First Back cancels reply mode; jump-back stack remains active -> RSK shows "Return"
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull(getField("activeReplyMessage"))
        assertEquals(Screen.CONVERSATION, getField("currentScreen"))
        assertEquals("Return", tvRightSoftkey.text.toString())

        // Second Back pops jump-back stack and returns to 103L
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.CONVERSATION, getField("currentScreen"))
        assertEquals(103L, getField("focusedMessageId"))
        assertEquals(View.GONE, btnJumpBack.visibility)
        assertEquals("Back", tvRightSoftkey.text.toString())

        // Third Back exits conversation to chat list
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.CHAT_LIST, getField("currentScreen"))
    }

    @Test
    fun testBackPopFetchesUnloadedReturnTargetWithoutPushing() {
        openTestConversation()

        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)
        val btnJumpBack = activity.findViewById<Button>(R.id.btn_jump_back)
        val tvRightSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_right)

        // Jump from 103L -> 101L via quote click
        focusMessage(2)
        val vh2 = rv.findViewHolderForAdapterPosition(2)!!
        assertTrue(vh2.itemView.findViewById<View>(R.id.tv_reply_quote).performClick())
        ShadowLooper.idleMainLooper()
        assertEquals(101L, getField("focusedMessageId"))
        assertEquals(View.VISIBLE, btnJumpBack.visibility)
        assertEquals("Return", tvRightSoftkey.text.toString())

        // Simulate adapter window shifting so 103L is no longer loaded
        val adapterField = MainActivity::class.java.getDeclaredMethod("getMessageAdapter")
        adapterField.isAccessible = true
        val adapter = adapterField.invoke(activity) as com.teleflip.app.ui.MessageAdapter
        var committed = false
        adapter.submitList(listOf(sampleMessages[0])) { committed = true }
        repeat(50) {
            ShadowLooper.idleMainLooper()
            if (committed) return@repeat
            Thread.sleep(10)
        }
        assertTrue("Adapter diff should commit", committed)
        assertEquals(-1, adapter.getPositionForMessageId(103L))

        Mockito.reset(mockClient)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
        val getMessageCalls = captor.allValues.filterIsInstance<TdApi.GetMessage>()
        assertEquals(1, getMessageCalls.size)
        assertEquals(103L, getMessageCalls[0].messageId)
        assertEquals(103L, getField("pendingTargetMessageId"))
        assertEquals("Popping must not push a new stack entry", View.GONE, btnJumpBack.visibility)
        assertEquals("Back", tvRightSoftkey.text.toString())
    }
}
