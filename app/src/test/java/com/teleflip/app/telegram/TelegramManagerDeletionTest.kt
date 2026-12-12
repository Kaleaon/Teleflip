package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TelegramManagerDeletionTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockClient: Client
    private lateinit var telegramManager: TelegramManager
    private val sentQueries = mutableListOf<TdApi.Function<*>>()

    @Before
    fun setUp() {
        sentQueries.clear()
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockClient = mock(Client::class.java)

        val tempCache =
            File.createTempFile("teleflip_del_test", "").apply {
                delete()
                mkdirs()
            }
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockContext.cacheDir).thenReturn(tempCache)

        doAnswer { invocation ->
            val func = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(func)
            handler?.onResult(TdApi.Ok())
            null
        }.`when`(mockClient).send(any(), any())

        telegramManager = TelegramManager(mockContext)
        telegramManager.setTdClientForTesting(mockClient)
    }

    @Test
    fun deleteChatHistorySelfOnlySendsRevokeFalseAndRemoveFromChatListFalse() =
        runBlocking {
            telegramManager.deleteChatHistory(chatId = 100L, revoke = false, removeFromChatList = false)
            delay(150)

            val query = sentQueries.filterIsInstance<TdApi.DeleteChatHistory>().single()
            assertEquals(100L, query.chatId)
            assertFalse(query.revoke)
            assertFalse(query.removeFromChatList)
        }

    @Test
    fun deleteDirectChatMutualSendsRevokeTrueAndRemoveFromChatListTrue() =
        runBlocking {
            telegramManager.deleteChat(
                chatId = 200L,
                chatType = ChatType.DIRECT,
                revoke = true,
            )
            delay(150)

            val query = sentQueries.filterIsInstance<TdApi.DeleteChatHistory>().single()
            assertEquals(200L, query.chatId)
            assertTrue(query.revoke)
            assertTrue(query.removeFromChatList)
        }

    @Test
    fun deleteSecretChatClosesSecretChatAndRemovesHistory() =
        runBlocking {
            telegramManager.deleteChat(
                chatId = 300L,
                chatType = ChatType.DIRECT,
                isSecretChat = true,
                secretChatId = 77,
                revoke = false,
            )
            delay(150)

            val close = sentQueries.filterIsInstance<TdApi.CloseSecretChat>().single()
            val delHistory = sentQueries.filterIsInstance<TdApi.DeleteChatHistory>().single()
            assertEquals(77, close.secretChatId)
            assertEquals(300L, delHistory.chatId)
            assertTrue(delHistory.removeFromChatList)
            assertFalse(delHistory.revoke)
        }

    @Test
    fun deleteGroupForSelfCallsLeaveChat() =
        runBlocking {
            telegramManager.deleteChat(
                chatId = 400L,
                chatType = ChatType.GROUP,
                deleteForAllMembers = false,
            )
            delay(150)

            val leave = sentQueries.filterIsInstance<TdApi.LeaveChat>().single()
            assertEquals(400L, leave.chatId)
        }

    @Test
    fun deleteChannelForAllMembersCallsDeleteChat() =
        runBlocking {
            telegramManager.deleteChat(
                chatId = 500L,
                chatType = ChatType.CHANNEL,
                deleteForAllMembers = true,
            )
            delay(150)

            val del = sentQueries.filterIsInstance<TdApi.DeleteChat>().single()
            assertEquals(500L, del.chatId)
        }
}
