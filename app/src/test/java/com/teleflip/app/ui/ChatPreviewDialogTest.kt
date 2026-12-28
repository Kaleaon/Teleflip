// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatPreviewDialogTest {
    private lateinit var context: Context
    private var controller: ActivityController<MainActivity>? = null
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
    private var historyResponses: MutableMap<Long, List<TdApi.Message>> = mutableMapOf()

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        PasscodeManager.disablePasscode(context)
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        historyResponses = mutableMapOf()

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            when (query) {
                is TdApi.GetChatHistory -> {
                    val msgs = historyResponses[query.fromMessageId].orEmpty()
                    handler?.onResult(TdApi.Messages(msgs.size, msgs.toTypedArray()))
                }
                is TdApi.GetUser -> {
                    val user =
                        TdApi.User().apply {
                            id = query.userId
                            firstName = "User${query.userId}"
                            lastName = ""
                        }
                    handler?.onResult(user)
                }
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())
    }

    @After
    fun tearDown() {
        ShadowDialog.getLatestDialog()?.dismiss()
        controller?.pause()?.stop()?.destroy()
        controller = null
        ShadowLooper.idleMainLooper()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        TelegramManager.resetInstanceForTesting()
    }

    private fun launchReadyActivity(chats: List<ChatModel>): MainActivity {
        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        controller = ctrl
        val activity = ctrl.get()
        activity.telegramManager.setTdClientForTesting(mockClient)
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.telegramManager.setChatsForTesting(chats)
        ShadowLooper.idleMainLooper()
        sentQueries.clear()
        return activity
    }

    private fun currentScreenOf(activity: MainActivity): Screen {
        val field = MainActivity::class.java.getDeclaredField("currentScreen")
        field.isAccessible = true
        return field.get(activity) as Screen
    }

    private fun sampleChat(
        id: Long = 100L,
        title: String = "Family Group",
        unreadCount: Int = 4,
        isMarkedUnread: Boolean = false,
        isForum: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Running 10 minutes late",
            time = "6:18 PM",
            unreadCount = unreadCount,
            chatType = ChatType.GROUP,
            avatarLetters = "FG",
            isMarkedUnread = isMarkedUnread,
            isForum = isForum,
        )

    private fun textMessage(
        id: Long,
        chatId: Long = 100L,
        senderUserId: Long = 10L,
        body: String,
        dateSec: Int = 1_700_000_000,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            this.senderId = TdApi.MessageSenderUser(senderUserId)
            this.date = dateSec
            this.isOutgoing = false
            this.content = TdApi.MessageText(TdApi.FormattedText(body, emptyArray()), null, null)
        }

    @Test
    fun previewFromThisChatMenuOpensPreviewWithoutReadReceiptsOrScreenChange() {
        val chat = sampleChat(id = 100L, title = "Family Group", unreadCount = 4)
        historyResponses[0L] =
            listOf(
                textMessage(id = 200L, body = "Running 10 minutes late!", dateSec = 1_700_000_120),
                textMessage(id = 199L, body = "Are you coming over?", dateSec = 1_700_000_060),
            )
        val activity = launchReadyActivity(listOf(chat))

        // Open Chat Options (LSK) -> 3 (This Chat) -> 1 (Preview Chat)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        val rootMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("LSK on chat list must open Chat Options menu", rootMenu)
        rootMenu!!.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()
        val thisChatMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Slot 3 must open This Chat submenu", thisChatMenu)
        thisChatMenu!!.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? ChatPreviewDialog
        assertNotNull("Selecting Preview Chat from This Chat menu must open ChatPreviewDialog", dialog)
        assertEquals(Screen.CHAT_LIST, currentScreenOf(activity))
        assertEquals("Preview: Family Group", dialog!!.findViewById<TextView>(R.id.tv_preview_title).text.toString())
        assertEquals(
            "Read-only · 4 unread preserved",
            dialog.findViewById<TextView>(R.id.tv_preview_subtitle).text.toString(),
        )

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_preview_messages)
        assertEquals(2, rv.adapter?.itemCount)

        // Close via Right Softkey
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()

        assertFalse("Dialog must be dismissed after RSK", dialog.isShowing)
        assertEquals(Screen.CHAT_LIST, currentScreenOf(activity))
        assertTrue(
            "GetChatHistory must be called with limit <= 25",
            sentQueries.any { it is TdApi.GetChatHistory && it.chatId == 100L && it.limit == 25 },
        )
        assertFalse(
            "Preview must never send TdApi.ViewMessages",
            sentQueries.any { it is TdApi.ViewMessages },
        )
        assertFalse(
            "Preview must never send TdApi.OpenChat",
            sentQueries.any { it is TdApi.OpenChat },
        )
        assertEquals(4, activity.telegramManager.chats.value.first().unreadCount)
    }

    @Test
    fun centerOkOpensConversationNormally() {
        val chat = sampleChat(id = 100L, title = "Family Group", unreadCount = 2)
        historyResponses[0L] = listOf(textMessage(id = 200L, body = "Hello"))
        val activity = launchReadyActivity(listOf(chat))

        var openedChat: ChatModel? = null
        val dialog =
            ChatPreviewDialog(
                context = activity,
                telegramManager = activity.telegramManager,
                chat = chat,
                onOpenChat = { openedChat = it },
                onMarkRead = {},
                onToggleUnread = {},
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()

        assertFalse(dialog.isShowing)
        assertEquals(chat.id, openedChat?.id)
    }

    @Test
    fun leftSoftkeyMarksUnreadChatReadAndDismisses() {
        val chat = sampleChat(id = 100L, title = "Family Group", unreadCount = 3)
        historyResponses[0L] = listOf(textMessage(id = 200L, body = "Hello"))
        val activity = launchReadyActivity(listOf(chat))

        var markedReadChat: ChatModel? = null
        val dialog =
            ChatPreviewDialog(
                context = activity,
                telegramManager = activity.telegramManager,
                chat = chat,
                onOpenChat = {},
                onMarkRead = { markedReadChat = it },
                onToggleUnread = {},
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals("Mark Read", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        assertFalse(dialog.isShowing)
        assertEquals(chat.id, markedReadChat?.id)
    }

    @Test
    fun emptyForumChatShowsEmptyStateWithoutCrashing() {
        val forumChat = sampleChat(id = 200L, title = "Dev Forum", unreadCount = 0, isForum = true)
        historyResponses[0L] = emptyList()
        val activity = launchReadyActivity(listOf(forumChat))

        val dialog =
            ChatPreviewDialog(
                context = activity,
                telegramManager = activity.telegramManager,
                chat = forumChat,
                onOpenChat = {},
                onMarkRead = {},
                onToggleUnread = {},
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, dialog.findViewById<TextView>(R.id.tv_preview_empty).visibility)
        assertEquals("Mark Unread", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals(Screen.CHAT_LIST, currentScreenOf(activity))
        assertFalse(sentQueries.any { it is TdApi.ViewMessages })
        dialog.dismiss()
    }

    @Test
    fun dpadUpAtTopLoadsAtMostOneOlderBatchWithoutViewMessages() {
        val chat = sampleChat(id = 100L, title = "Family Group", unreadCount = 5)
        val firstBatch = (25 downTo 1).map { i -> textMessage(id = 1000L + i, body = "Msg $i", dateSec = 1_700_000_000 + i) }
        val olderBatch = (5 downTo 1).map { i -> textMessage(id = 500L + i, body = "Older $i", dateSec = 1_699_999_000 + i) }
        historyResponses[0L] = firstBatch
        historyResponses[1001L] = olderBatch
        val activity = launchReadyActivity(listOf(chat))

        val dialog =
            ChatPreviewDialog(
                context = activity,
                telegramManager = activity.telegramManager,
                chat = chat,
                onOpenChat = {},
                onMarkRead = {},
                onToggleUnread = {},
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_preview_messages)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        assertEquals(25, rv.adapter?.itemCount)

        // Step up from newest (index 24) to oldest (index 0) via D-pad Up
        repeat(24) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        }
        // Pressing Up once more at top (index 0) loads one older batch
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        ShadowLooper.idleMainLooper()

        assertEquals(30, rv.adapter?.itemCount)
        val historyCalls = sentQueries.filterIsInstance<TdApi.GetChatHistory>()
        assertEquals(2, historyCalls.size)
        assertEquals(0L, historyCalls[0].fromMessageId)
        assertEquals(1001L, historyCalls[1].fromMessageId)

        // Step to top again and press Up — must NOT load a second older batch
        repeat(5) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        }
        ShadowLooper.idleMainLooper()

        assertEquals(2, sentQueries.filterIsInstance<TdApi.GetChatHistory>().size)
        assertFalse(sentQueries.any { it is TdApi.ViewMessages })
        dialog.dismiss()
    }
}
