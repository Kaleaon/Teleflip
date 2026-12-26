// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationMuteFlowHydrationTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockClient: Client
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockClient = mock(Client::class.java)
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(mockPrefs.edit()).thenReturn(editor)
        `when`(editor.putStringSet(anyString(), any())).thenReturn(editor)
        `when`(editor.putBoolean(anyString(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(editor)
        `when`(editor.putString(anyString(), any())).thenReturn(editor)
        `when`(editor.remove(anyString())).thenReturn(editor)
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun chatModel(
        id: Long,
        title: String,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "C",
        )

    private fun createFlow(
        scope: CoroutineScope,
        chatMap: MutableMap<Long, ChatModel> = LinkedHashMap(),
        pendingChats: MutableMap<Long, ChatModel> = LinkedHashMap(),
        settingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings> = BoundedCache(256),
    ): NotificationMuteFlow =
        NotificationMuteFlow(
            context = mockContext,
            prefs = mockPrefs,
            scope = scope,
            tdClient = { mockClient },
            chatMap = chatMap,
            chatNotificationSettingsCache = settingsCache,
            mutateChat = { _, _ -> false },
            mutateAllChats = { false },
            reportOperationError = {},
            mutePrefsProvider = { mockPrefs },
            activeSlotProvider = { 1 },
            ioDispatcher = testDispatcher,
            pendingChats = pendingChats,
        )

    private fun remoteChatResponse(chatId: Long): TdApi.Object {
        if (chatId == 50L) return TdApi.Error(404, "CHAT_NOT_FOUND")
        return TdApi.Chat().apply {
            id = chatId
            title = "Remote Group $chatId"
            notificationSettings =
                TdApi.ChatNotificationSettings().apply {
                    useDefaultMuteFor = false
                    muteFor = if (chatId % 2L == 0L) 3600 else 0
                    useDefaultSound = false
                    soundId = if (chatId == 3L) 777L else 0L
                }
        }
    }

    @Test
    fun getChatNotificationSettingsExceptions_capsConcurrencyChecksCachesAndPreservesOrderAndMuteFields() {
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val chatMap = linkedMapOf(1L to chatModel(1L, "From ChatMap"))
        val pendingChats = linkedMapOf(2L to chatModel(2L, "From PendingChats"))
        val settingsCache = BoundedCache<Long, TdApi.ChatNotificationSettings>(256)
        val flow = createFlow(scope, chatMap = chatMap, pendingChats = pendingChats, settingsCache = settingsCache)

        val allIds = LongArray(102) { (it + 1).toLong() }
        val fetchedIds = mutableListOf<Long>()
        val pendingGetChats = ArrayDeque<Pair<Long, Client.ResultHandler>>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            when (fn) {
                is TdApi.GetChatNotificationSettingsExceptions ->
                    handler.onResult(TdApi.Chats(allIds.size, allIds))
                is TdApi.GetChat -> {
                    fetchedIds.add(fn.chatId)
                    val current = inFlight.incrementAndGet()
                    if (current > peakInFlight) peakInFlight = current
                    pendingGetChats.addLast(fn.chatId to handler)
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var delivered: List<NotificationExceptionChat>? = null
        var error: String? = "unset"
        flow.getChatNotificationSettingsExceptions(TdApi.NotificationSettingsScopeGroupChats()) { list, err ->
            delivered = list
            error = err
        }

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pendingGetChats.size)
        assertFalse("chatMap entry 1L must not trigger GetChat", fetchedIds.contains(1L))
        assertFalse("pendingChats entry 2L must not trigger GetChat", fetchedIds.contains(2L))

        while (pendingGetChats.isNotEmpty()) {
            val (chatId, handler) = pendingGetChats.removeFirst()
            inFlight.decrementAndGet()
            handler.onResult(remoteChatResponse(chatId))
            assertTrue(
                "In-flight GetChat RPCs must stay <= ${ChatHydration.DEFAULT_MAX_CONCURRENCY}",
                inFlight.get() <= ChatHydration.DEFAULT_MAX_CONCURRENCY,
            )
        }

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
        assertEquals(100, fetchedIds.size)
        assertNull(error)
        val result = delivered!!
        assertEquals(102, result.size)
        assertEquals(allIds.toList(), result.map { it.chatId })
        assertEquals("From ChatMap", result[0].title)
        assertEquals("From PendingChats", result[1].title)
        assertEquals("Remote Group 3", result[2].title)
        assertFalse(result[2].isMuted)
        assertFalse(result[2].isSoundMuted)
        assertTrue(result[2].hasCustomSound)
        assertEquals("Remote Group 4", result[3].title)
        assertTrue(result[3].isMuted)
        assertTrue(result[3].isSoundMuted)
        assertEquals("Chat 50", result[49].title)
        assertEquals(3600, settingsCache[4L]?.muteFor)
    }

    @Test
    fun getChatNotificationSettingsExceptions_cancelingScopeStopsQueuedGetChats() {
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val flow = createFlow(scope)
        val allIds = LongArray(100) { (it + 1).toLong() }
        val dispatched = mutableListOf<Long>()
        val pendingGetChats = ArrayDeque<Client.ResultHandler>()

        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            when (fn) {
                is TdApi.GetChatNotificationSettingsExceptions ->
                    handler.onResult(TdApi.Chats(allIds.size, allIds))
                is TdApi.GetChat -> {
                    dispatched.add(fn.chatId)
                    pendingGetChats.addLast(handler)
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var callbackInvoked = false
        flow.getChatNotificationSettingsExceptions(TdApi.NotificationSettingsScopeGroupChats()) { _, _ ->
            callbackInvoked = true
        }

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, dispatched.size)
        scope.cancel()
        while (pendingGetChats.isNotEmpty()) {
            pendingGetChats.removeFirst().onResult(TdApi.Chat().apply { title = "Late" })
        }

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, dispatched.size)
        assertFalse("Callback must not fire after scope cancellation", callbackInvoked)
    }
}
