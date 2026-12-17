package com.teleflip.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.StorageMediaCategory
import com.teleflip.app.storage.StorageUsageSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ChatOpsStorageUsageTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var chatMap: MutableMap<Long, ChatModel>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
        chatMap = mutableMapOf()
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun buildFlow(client: Client?): ChatOpsFlow =
        ChatOpsFlow(
            scope = scope,
            tdClient = { client },
            context = context,
            resultHandler = Client.ResultHandler {},
            tag = "TestTag",
            messages = MutableStateFlow(emptyMap<Long, List<MessageModel>>()),
            mutateChat = { _, _ -> false },
            chatTitlesSnapshot = {
                synchronized(chatMap) {
                    chatMap.mapValues { (_, chat) -> chat.title }
                }
            },
        )

    @Test
    fun getStorageStatisticsMapsChatsAndSortsDescending() {
        val client = mock(Client::class.java)
        chatMap[100L] =
            ChatModel(
                id = 100L,
                title = "Weekend Group",
                lastMessage = "hi",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "WG",
            )

        var sentLimit = -1
        doAnswer { invocation ->
            val req = invocation.arguments[0] as TdApi.GetStorageStatistics
            sentLimit = req.chatLimit
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(
                TdApi.StorageStatistics(
                    30_000_000L,
                    15,
                    arrayOf(
                        TdApi.StorageStatisticsByChat(
                            0L,
                            5_000_000L,
                            3,
                            arrayOf(TdApi.StorageStatisticsByFileType(TdApi.FileTypeSticker(), 5_000_000L, 3)),
                        ),
                        TdApi.StorageStatisticsByChat(
                            100L,
                            20_000_000L,
                            10,
                            arrayOf(
                                TdApi.StorageStatisticsByFileType(TdApi.FileTypeVideo(), 15_000_000L, 4),
                                TdApi.StorageStatisticsByFileType(TdApi.FileTypePhoto(), 5_000_000L, 6),
                            ),
                        ),
                        TdApi.StorageStatisticsByChat(
                            200L,
                            5_000_000L,
                            2,
                            arrayOf(TdApi.StorageStatisticsByFileType(TdApi.FileTypeVoiceNote(), 5_000_000L, 2)),
                        ),
                    ),
                ),
            )
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var received: StorageUsageSummary? = null
        var receivedError: String? = "unexpected"
        buildFlow(client).getStorageStatistics(chatLimit = 50) { summary, error ->
            received = summary
            receivedError = error
        }

        assertEquals(50, sentLimit)
        assertNull(receivedError)
        assertNotNull(received)
        assertEquals(30_000_000L, received!!.totalBytes)
        assertEquals(3, received!!.byChat.size)
        assertEquals("Weekend Group", received!!.byChat[0].title)
        assertEquals(20_000_000L, received!!.byChat[0].sizeBytes)
        assertEquals("Other / System", received!!.byChat[1].title)
        assertEquals("Chat #200", received!!.byChat[2].title)
    }

    @Test
    fun getStorageStatisticsWhenDisconnectedReturnsError() {
        var received: StorageUsageSummary? = null
        var receivedError: String? = null
        buildFlow(null).getStorageStatistics { summary, error ->
            received = summary
            receivedError = error
        }
        assertNull(received)
        assertEquals("Not connected", receivedError)
    }

    @Test
    fun optimizeStorageCacheSendsScopedRequestAndReturnsFreedBytes() {
        val client = mock(Client::class.java)
        var capturedReq: TdApi.OptimizeStorage? = null
        doAnswer { invocation ->
            capturedReq = invocation.arguments[0] as TdApi.OptimizeStorage
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.StorageStatistics(12_345_678L, 4, emptyArray()))
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var okResult = false
        var freedResult = 0L
        var errorResult: String? = "unexpected"
        buildFlow(client).optimizeStorageCache(
            chatIds = longArrayOf(42L),
            mediaCategories = listOf(StorageMediaCategory.VIDEOS),
        ) { ok, freed, error ->
            okResult = ok
            freedResult = freed
            errorResult = error
        }

        assertTrue(okResult)
        assertEquals(12_345_678L, freedResult)
        assertNull(errorResult)
        assertNotNull(capturedReq)
        assertEquals(0L, capturedReq!!.size)
        assertEquals(0, capturedReq!!.ttl)
        assertEquals(0, capturedReq!!.count)
        assertEquals(0, capturedReq!!.immunityDelay)
        assertTrue(capturedReq!!.returnDeletedFileStatistics)
        assertArrayEquals(longArrayOf(42L), capturedReq!!.chatIds)
        assertTrue(capturedReq!!.fileTypes.any { it is TdApi.FileTypeVideo })
    }

    @Test
    fun clearMediaCacheIncludesTdlibFreedBytesAndPreservesChatCacheStore() {
        val client = mock(Client::class.java)
        val scratchFile = File(context.cacheDir, "temp_media_preview.bin").apply { writeBytes(ByteArray(4096)) }
        val persistentMeta = File(context.cacheDir, "chat_cache_meta.json").apply { writeText("{\"v\":1}") }
        val persistentChats = File(context.cacheDir, "chatcache-acct2").apply { mkdirs() }
        val persistentAcctFile = File(persistentChats, "meta.json").apply { writeText("{\"v\":1}") }

        var capturedReq: TdApi.OptimizeStorage? = null
        doAnswer { invocation ->
            capturedReq = invocation.arguments[0] as TdApi.OptimizeStorage
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.StorageStatistics(8_000_000L, 6, emptyArray()))
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        val latch = CountDownLatch(1)
        var okResult = false
        var totalFreed = 0L
        buildFlow(client).clearMediaCache(ttlDays = 0) { ok, freed ->
            okResult = ok
            totalFreed = freed
            latch.countDown()
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertTrue(okResult)
        assertTrue("Expected local + TDLib freed bytes", totalFreed >= 8_004_096L)
        assertFalse("Temp media file should be removed", scratchFile.exists())
        assertTrue("Persistent ChatCacheStore must survive clearMediaCache", persistentAcctFile.exists())
        assertNotNull(capturedReq)
        assertTrue(capturedReq!!.returnDeletedFileStatistics)

        persistentMeta.delete()
        persistentChats.deleteRecursively()
    }
}
