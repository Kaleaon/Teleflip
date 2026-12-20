// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChatAndConversationLoadStateUiTest {
    private fun extractTelegramManager(activity: MainActivity): TelegramManager {
        val field = MainActivity::class.java.getDeclaredField("telegramManager")
        field.isAccessible = true
        return field.get(activity) as TelegramManager
    }

    private fun showChatList(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("showChatListScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun openConversation(
        activity: MainActivity,
        chat: ChatModel,
    ) {
        activity.openConversation(chat)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sampleChat(
        id: Long,
        title: String = "Alex Kim",
        type: ChatType = ChatType.DIRECT,
    ) = ChatModel(
        id = id,
        title = title,
        lastMessage = "",
        time = "",
        unreadCount = 0,
        chatType = type,
        avatarLetters = "AK",
    )

    private fun sampleMessage(
        chatId: Long,
        id: Long,
        text: String,
    ) = MessageModel(
        id = id,
        chatId = chatId,
        senderName = "Alex Kim",
        text = text,
        time = "10:00",
        isOutbound = false,
    )

    @Test
    fun zeroChatOnlineAccountTransitionsFromSpinnerToEmptyState() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        val mockClient = mock(Client::class.java)
        tm.setTdClientForTesting(mockClient)
        tm.setChatsForTesting(emptyList())

        tm.loadChats(100)
        showChatList(activity)

        val progress = activity.findViewById<View>(R.id.progress_chats)
        val emptyState = activity.findViewById<View>(R.id.layout_empty_state)
        assertEquals(View.VISIBLE, progress.visibility)
        assertEquals(View.GONE, emptyState.visibility)

        tm.onResult(
            TdApi.Chats().apply {
                totalCount = 0
                chatIds = LongArray(0)
            },
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, progress.visibility)
        assertEquals(View.VISIBLE, emptyState.visibility)
        val tabAll = activity.findViewById<View>(R.id.tab_all)
        assertTrue("Selected tab must hold focus when chat list is empty", tabAll.hasFocus())
    }

    @Test
    fun emptyFilterTabShowsEmptyStateImmediatelyWhenLoaded() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        val mockClient = mock(Client::class.java)
        tm.setTdClientForTesting(mockClient)
        tm.setChatsForTesting(listOf(sampleChat(1L, "Alex Kim", ChatType.DIRECT)))
        tm.loadChats(30)
        tm.onResult(
            TdApi.Chats().apply {
                totalCount = 1
                chatIds = longArrayOf(1L)
            },
        )

        showChatList(activity)

        val tabBots = activity.findViewById<TextView>(R.id.tab_bots)
        tabBots.requestFocus()
        tabBots.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, activity.findViewById<View>(R.id.progress_chats).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_empty_state).visibility)
        assertTrue("Focus should stay on Bots tab when empty", tabBots.hasFocus())
    }

    @Test
    fun uncachedConversationShowsSpinnerThenEmptyStateAndHidesOnFirstMessage() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        val mockClient = mock(Client::class.java)
        tm.setTdClientForTesting(mockClient)
        val chat = sampleChat(42L, "Alex Kim")
        tm.setChatsForTesting(listOf(chat))

        openConversation(activity, chat)

        val progress = activity.findViewById<View>(R.id.progress_messages)
        val emptyLayout = activity.findViewById<View>(R.id.layout_messages_empty)
        val composeInput = activity.findViewById<EditText>(R.id.et_message_input)

        assertEquals(View.VISIBLE, progress.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)
        assertTrue("Compose box should hold D-pad focus while loading", composeInput.hasFocus())

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(fnCaptor.capture(), handlerCaptor.capture())
        val historyIndex = fnCaptor.allValues.indexOfLast { it is TdApi.GetChatHistory }
        assertTrue("Expected GetChatHistory call", historyIndex >= 0)

        handlerCaptor.allValues[historyIndex].onResult(TdApi.Messages(0, emptyArray()))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, progress.visibility)
        assertEquals(View.VISIBLE, emptyLayout.visibility)
        assertEquals("No messages yet", activity.findViewById<TextView>(R.id.tv_messages_empty_title).text.toString())
        assertEquals(
            "Type below to start the conversation",
            activity.findViewById<TextView>(R.id.tv_messages_empty_subtitle).text.toString(),
        )
        assertTrue("Compose box should keep D-pad focus when conversation is empty", composeInput.hasFocus())

        // Receiving or sending a first message immediately hides the empty state
        tm.setMessagesForTesting(mapOf(chat.id to listOf(sampleMessage(chat.id, 1001L, "Hi Alex!"))))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, progress.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)
        assertEquals(1, activity.findViewById<RecyclerView>(R.id.rv_messages).adapter?.itemCount)
    }

    @Test
    fun cachedConversationDoesNotShowSpinnerDuringBackgroundRefresh() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        val mockClient = mock(Client::class.java)
        tm.setTdClientForTesting(mockClient)
        val chat = sampleChat(99L, "Cached Chat")
        tm.setChatsForTesting(listOf(chat))
        tm.setMessagesForTesting(mapOf(chat.id to listOf(sampleMessage(chat.id, 501L, "Already cached"))))

        openConversation(activity, chat)

        assertEquals(View.GONE, activity.findViewById<View>(R.id.progress_messages).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_messages_empty).visibility)
    }
}
