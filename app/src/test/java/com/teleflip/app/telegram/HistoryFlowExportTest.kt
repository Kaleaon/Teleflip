package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.ChatExportOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

class HistoryFlowExportTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockClient: Client
    private lateinit var storageDir: File
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockClient = mock(Client::class.java)
        storageDir = tempFolder.newFolder("InternalStorage")
        cacheDir = tempFolder.newFolder("CacheStorage")

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockContext.getExternalFilesDir(null)).thenReturn(storageDir)
        `when`(mockContext.filesDir).thenReturn(storageDir)
        `when`(mockContext.cacheDir).thenReturn(cacheDir)
        `when`(mockPrefs.getString(anyString(), anyString())).thenReturn("internal")
    }

    @Test
    fun testForEachCloudMessageBatchAndExportChatHistory_streamsNewestFirstToOldestFirst() =
        runBlocking {
            val batch0 = (0 until 100).map { i -> tdMessage((150 - i).toLong(), "Cloud #${150 - i}") }.toTypedArray()
            val batch1 = (0 until 50).map { i -> tdMessage((50 - i).toLong(), "Cloud #${50 - i}") }.toTypedArray()

            `when`(mockClient.send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))).thenAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.GetChatHistory
                val handler = invocation.arguments[1] as Client.ResultHandler
                val response =
                    when (fn.fromMessageId) {
                        0L -> TdApi.Messages(batch0.size, batch0)
                        51L -> TdApi.Messages(batch1.size, batch1)
                        else -> TdApi.Messages(0, emptyArray())
                    }
                handler.onResult(response)
                Unit
            }

            val historyFlow =
                HistoryFlow(
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                    context = mockContext,
                    tdClient = { mockClient },
                    messages = MutableStateFlow(emptyMap()),
                    chats = MutableStateFlow(emptyList()),
                    chatMap = mutableMapOf(),
                    pendingChats = mutableMapOf(),
                    replacedMessageIds = BoundedCache(16),
                    downloadedFilePaths = BoundedCache(16),
                    sendQuery = { TdApi.Ok() },
                    toMessageModel = { msg ->
                        val text = (msg.content as? TdApi.MessageText)?.text?.text.orEmpty()
                        MessageModel(
                            id = msg.id,
                            chatId = msg.chatId,
                            senderName = "Sender",
                            text = text,
                            time = "10:00",
                            isOutbound = false,
                            status = MessageStatus.READ,
                            mediaType = MediaType.NONE,
                        )
                    },
                    getSenderDisplayName = { "Alice" },
                    extractMediaFileInfo = { 0 to null },
                    requestFileDownload = { _, _ -> },
                    downloadFileSuspending = { null },
                    activeChatCacheStore = { mock(ChatCacheStore::class.java) },
                    sortChatList = { it },
                    reportOperationError = {},
                )

            val seenBatches = mutableListOf<Int>()
            val total =
                historyFlow.forEachCloudMessageBatch(500L) { batch, _ ->
                    seenBatches.add(batch.size)
                }
            assertEquals(150, total)
            assertEquals(listOf(100, 50), seenBatches)

            val exportResult =
                historyFlow.exportChatHistory(
                    chatId = 500L,
                    chatTitle = "Cloud Stream Chat",
                    options = ChatExportOptions(includeText = true, includePhotos = false),
                )
            assertTrue("Cloud streaming export failed: ${exportResult.exceptionOrNull()}", exportResult.isSuccess)
            val exportDir = exportResult.getOrNull()!!
            val jsonText = File(exportDir, "messages.json").readText()
            assertTrue(jsonText.contains("\"messageCount\": 150"))
            val idxOldest = jsonText.indexOf("Cloud #1\"")
            val idxNewest = jsonText.indexOf("Cloud #150\"")
            assertTrue("Oldest cloud message should appear before newest", idxOldest in 0 until idxNewest)
            assertTrue(cacheDir.listFiles()?.none { it.name.startsWith("chat_export_mgr_") } == true)
        }

    private fun tdMessage(
        id: Long,
        text: String,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = 500L
            this.date = 1700000000 + id.toInt()
            this.content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
        }
}
