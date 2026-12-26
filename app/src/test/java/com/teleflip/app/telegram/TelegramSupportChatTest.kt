package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class TelegramSupportChatTest {
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        Mockito.`when`(context.getSharedPreferences(Mockito.anyString(), Mockito.anyInt())).thenReturn(prefs)
        Mockito.`when`(prefs.edit()).thenReturn(editor)
        Mockito.`when`(editor.putStringSet(Mockito.anyString(), Mockito.any())).thenReturn(editor)
        telegramManager = TelegramManager(context)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun openSupportChatResolvesSupportUserAndCreatesPrivateChat() {
        val client = mock(Client::class.java)
        val supportUser =
            TdApi.User().apply {
                id = 424000L
                firstName = "Telegram"
                lastName = "Support"
            }
        val supportChat =
            TdApi.Chat().apply {
                id = 424000L
                title = "Telegram Support"
                type = TdApi.ChatTypePrivate(424000L)
            }

        val capturedQueries = mutableListOf<TdApi.Function<*>>()
        Mockito.doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            capturedQueries.add(query)
            when (query) {
                is TdApi.GetSupportUser -> handler.onResult(supportUser)
                is TdApi.CreatePrivateChat -> handler.onResult(supportChat)
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(client)
        telegramManager.setAuthStateForTesting(AuthState.Ready)

        var resolvedChat: ChatModel? = null
        var resolvedError: String? = "unset"
        val latch = CountDownLatch(1)

        telegramManager.openSupportChat { chat, err ->
            resolvedChat = chat
            resolvedError = err
            latch.countDown()
        }

        assertTrue("openSupportChat should complete", latch.await(3, TimeUnit.SECONDS))
        assertNull(resolvedError)
        assertNotNull(resolvedChat)
        assertEquals(424000L, resolvedChat?.id)
        assertEquals("Telegram Support", resolvedChat?.title)
        assertTrue(capturedQueries.any { it is TdApi.GetSupportUser })
        val createReq = capturedQueries.filterIsInstance<TdApi.CreatePrivateChat>().single()
        assertEquals(424000L, createReq.userId)
    }

    @Test
    fun openSupportChatReturnsErrorWhenTdClientIsNull() {
        telegramManager.setAuthStateForTesting(AuthState.Ready)
        var resolvedChat: ChatModel? = null
        var resolvedError: String? = null

        telegramManager.openSupportChat { chat, err ->
            resolvedChat = chat
            resolvedError = err
        }

        assertNull(resolvedChat)
        assertEquals("Connecting to Telegram. Try again in a moment.", resolvedError)
    }

    @Test
    fun openSupportChatReturnsErrorWhenUnauthenticated() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber())

        var resolvedChat: ChatModel? = null
        var resolvedError: String? = null

        telegramManager.openSupportChat { chat, err ->
            resolvedChat = chat
            resolvedError = err
        }

        assertNull(resolvedChat)
        assertNotNull(resolvedError)
        assertTrue(resolvedError!!.contains("log in", ignoreCase = true))
    }

    @Test
    fun openSupportChatHandlesTdlibErrorWithoutCrashing() {
        val client = mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(500, "SUPPORT_UNAVAILABLE"))
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(client)
        telegramManager.setAuthStateForTesting(AuthState.Ready)

        var resolvedChat: ChatModel? = null
        var resolvedError: String? = null
        val latch = CountDownLatch(1)

        telegramManager.openSupportChat { chat, err ->
            resolvedChat = chat
            resolvedError = err
            latch.countDown()
        }

        assertTrue("openSupportChat should complete on error", latch.await(3, TimeUnit.SECONDS))
        assertNull(resolvedChat)
        assertNotNull(resolvedError)
        assertTrue(resolvedError!!.contains("SUPPORT_UNAVAILABLE"))
    }

    @Test
    fun openSupportChatTimesOutCleanlyWhenTdlibDoesNotRespond() {
        val client = mock(Client::class.java)
        // Deliberately never invoke the ResultHandler to simulate a stalled network call.
        telegramManager.setTdClientForTesting(client)
        telegramManager.setAuthStateForTesting(AuthState.Ready)

        var resolvedChat: ChatModel? = null
        var resolvedError: String? = null
        val latch = CountDownLatch(1)

        telegramManager.openSupportChat(timeoutMs = 100L) { chat, err ->
            resolvedChat = chat
            resolvedError = err
            latch.countDown()
        }

        assertTrue("openSupportChat should time out cleanly", latch.await(3, TimeUnit.SECONDS))
        assertNull(resolvedChat)
        assertNotNull(resolvedError)
        assertTrue(resolvedError!!.contains("timed out", ignoreCase = true))
    }
}
