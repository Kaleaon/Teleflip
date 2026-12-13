package com.teleflip.app.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatExportTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testEscapeHtml() {
        val raw = "<script>alert('xss & \"hello\"')</script>"
        val escaped = ChatExportFormatter.escapeHtml(raw)
        assertEquals("&lt;script&gt;alert(&#39;xss &amp; &quot;hello&quot;&#39;)&lt;/script&gt;", escaped)
    }

    @Test
    fun testEscapeHtml_emptyAndPlainStringsReturnOriginalInstance() {
        val empty = ""
        assertSame(empty, ChatExportFormatter.escapeHtml(empty))

        val plain = "Hello world 123! Unicode: 📎 日本語"
        assertSame(plain, ChatExportFormatter.escapeHtml(plain))
    }

    @Test
    fun testEscapeHtml_repeatedAndEdgePositionSpecialCharacters() {
        assertEquals("&amp;&amp;&lt;&lt;&gt;&gt;&quot;&quot;&#39;&#39;", ChatExportFormatter.escapeHtml("&&<<>>\"\"''"))
        assertEquals("&amp;amp;&amp;lt;&amp;gt;&amp;quot;&amp;#39;", ChatExportFormatter.escapeHtml("&amp;&lt;&gt;&quot;&#39;"))
        assertEquals("&lt;start", ChatExportFormatter.escapeHtml("<start"))
        assertEquals("end&gt;", ChatExportFormatter.escapeHtml("end>"))
        assertEquals(
            "A &amp; B &lt; C &gt; D &quot;E&quot; &#39;F&#39; &amp; &lt;tag attr=&quot;val&quot;&gt;it&#39;s ok&lt;/tag&gt;",
            ChatExportFormatter.escapeHtml("A & B < C > D \"E\" 'F' & <tag attr=\"val\">it's ok</tag>"),
        )
    }

    @Test
    fun testFormatToJson_validStructureAndContents() {
        val messages =
            listOf(
                ExportMessage(
                    messageId = 101L,
                    timestamp = 1700000000L,
                    dateFormatted = "2026-10-19 08:00:00",
                    senderId = 1L,
                    senderName = "Alice",
                    text = "Hello world!",
                    attachmentType = null,
                    attachmentDetails = null,
                    isOutbound = false,
                ),
                ExportMessage(
                    messageId = 102L,
                    timestamp = 1700000060L,
                    dateFormatted = "2026-10-19 08:01:00",
                    senderId = 2L,
                    senderName = "Me",
                    text = "Hi Alice, look at this photo",
                    attachmentType = "Photo",
                    attachmentDetails = "1080x1920",
                    isOutbound = true,
                ),
            )

        val jsonStr = ChatExportFormatter.formatToJson(12345L, "Test Chat", messages, "2026-10-19 08:30:00")
        assertNotNull(jsonStr)

        val jsonObj = JSONObject(jsonStr)
        assertEquals(12345L, jsonObj.getLong("chat_id"))
        assertEquals("Test Chat", jsonObj.getString("chat_title"))
        assertEquals("2026-10-19 08:30:00", jsonObj.getString("exported_at"))
        assertEquals(2, jsonObj.getInt("message_count"))

        val array = jsonObj.getJSONArray("messages")
        assertEquals(2, array.length())

        val msg1 = array.getJSONObject(0)
        assertEquals(101L, msg1.getLong("id"))
        assertEquals("Alice", msg1.getString("sender_name"))
        assertEquals("Hello world!", msg1.getString("text"))
        assertFalse(msg1.getBoolean("is_outbound"))
        assertTrue(msg1.isNull("attachment_type"))

        val msg2 = array.getJSONObject(1)
        assertEquals(102L, msg2.getLong("id"))
        assertEquals("Me", msg2.getString("sender_name"))
        assertTrue(msg2.getBoolean("is_outbound"))
        assertEquals("Photo", msg2.getString("attachment_type"))
        assertEquals("1080x1920", msg2.getString("attachment_details"))
    }

    @Test
    fun testWriteJsonTo_streamsValidJsonAndReportsFlushProgress() {
        val messages =
            (1..450).map { i ->
                ExportMessage(
                    messageId = i.toLong(),
                    timestamp = 1700000000L + i,
                    dateFormatted = "2026-10-19 08:00:00",
                    senderId = i.toLong(),
                    senderName = "Sender \"$i\"",
                    text = "Line $i\nTab\tSlash\\",
                    attachmentType = if (i % 2 == 0) "Document" else null,
                    attachmentDetails = if (i % 2 == 0) "doc_$i.pdf" else null,
                    isOutbound = i % 2 == 0,
                )
            }

        val flushedCounts = mutableListOf<Int>()
        val writer = java.io.StringWriter()
        ChatExportFormatter.writeJsonTo(
            writer = writer,
            chatId = 555L,
            chatTitle = "Stream \"Check\"",
            messages = messages,
            exportedAt = "2026-10-19 08:30:00",
            onFlushProgress = { count -> flushedCounts.add(count) },
        )

        assertEquals(listOf(200, 400, 450), flushedCounts)

        val streamedJson = writer.toString()
        val jsonObj = JSONObject(streamedJson)
        assertEquals(555L, jsonObj.getLong("chat_id"))
        assertEquals("Stream \"Check\"", jsonObj.getString("chat_title"))
        assertEquals(450, jsonObj.getInt("message_count"))

        val array = jsonObj.getJSONArray("messages")
        assertEquals(450, array.length())
        assertEquals("Line 1\nTab\tSlash\\", array.getJSONObject(0).getString("text"))
        assertTrue(array.getJSONObject(0).isNull("attachment_type"))
        assertEquals("Document", array.getJSONObject(1).getString("attachment_type"))
        assertEquals("doc_2.pdf", array.getJSONObject(1).getString("attachment_details"))
    }

    @Test
    fun testFormatToHtml_validStructureAndEscaping() {
        val messages =
            listOf(
                ExportMessage(
                    messageId = 201L,
                    timestamp = 1700000000L,
                    dateFormatted = "2026-10-19 08:00:00",
                    senderId = 1L,
                    senderName = "Bob & Alice <Tag>",
                    text = "Line 1\nLine 2 & <More>",
                    attachmentType = "Document",
                    attachmentDetails = "report.pdf",
                    isOutbound = false,
                ),
            )

        val htmlStr = ChatExportFormatter.formatToHtml(999L, "Group <Test>", messages, "2026-10-19 08:30:00")
        assertNotNull(htmlStr)

        assertTrue(htmlStr.contains("<!DOCTYPE html>"))
        assertTrue(htmlStr.contains("<title>Chat Export - Group &lt;Test&gt;</title>"))
        assertTrue(htmlStr.contains("Chat Export: Group &lt;Test&gt;"))
        assertTrue(htmlStr.contains("Bob &amp; Alice &lt;Tag&gt;"))
        assertTrue(htmlStr.contains("Line 1<br>Line 2 &amp; &lt;More&gt;"))
        assertTrue(htmlStr.contains("📎 [Document]: report.pdf"))
        assertTrue(htmlStr.contains("2026-10-19 08:00:00"))
    }

    @Test
    fun testParseMessage_variousTypes() {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

        // Text Message
        val textMsg = TdApi.Message()
        textMsg.id = 1L
        textMsg.date = 1700000000
        textMsg.senderId = TdApi.MessageSenderUser(100L)
        textMsg.isOutgoing = false
        textMsg.content = TdApi.MessageText(TdApi.FormattedText("Sample Text", emptyArray()), null, null)

        val parsedText = ChatExportEngine.parseMessage(textMsg, "Alice", dateFormat)
        assertEquals(1L, parsedText.messageId)
        assertEquals(100L, parsedText.senderId)
        assertEquals("Alice", parsedText.senderName)
        assertEquals("Sample Text", parsedText.text)
        assertNull(parsedText.attachmentType)

        // Photo Message
        val photoMsg = TdApi.Message()
        photoMsg.id = 2L
        photoMsg.date = 1700000010
        photoMsg.senderId = TdApi.MessageSenderUser(101L)
        photoMsg.isOutgoing = true
        val photoSize = TdApi.PhotoSize()
        photoSize.width = 1280
        photoSize.height = 720
        val photo = TdApi.Photo()
        photo.sizes = arrayOf(photoSize)
        val photoContent = TdApi.MessagePhoto()
        photoContent.photo = photo
        photoContent.caption = TdApi.FormattedText("Caption Text", emptyArray())
        photoMsg.content = photoContent

        val parsedPhoto = ChatExportEngine.parseMessage(photoMsg, "Bob", dateFormat)
        assertEquals("Caption Text", parsedPhoto.text)
        assertEquals("Photo", parsedPhoto.attachmentType)
        assertEquals("1280x720", parsedPhoto.attachmentDetails)
        assertTrue(parsedPhoto.isOutbound)

        // Poll Message
        val pollMsg = TdApi.Message()
        pollMsg.id = 3L
        pollMsg.date = 1700000020
        pollMsg.senderId = TdApi.MessageSenderChat(555L)
        val poll = TdApi.Poll()
        poll.question = TdApi.FormattedText("Which option?", emptyArray())
        poll.options = arrayOf(TdApi.PollOption(), TdApi.PollOption())
        val pollContent = TdApi.MessagePoll()
        pollContent.poll = poll
        pollMsg.content = pollContent

        val parsedPoll = ChatExportEngine.parseMessage(pollMsg, "Channel", dateFormat)
        assertEquals("Which option?", parsedPoll.text)
        assertEquals("Poll", parsedPoll.attachmentType)
        assertEquals("2 options", parsedPoll.attachmentDetails)
    }

    @Test
    fun testExportChatHistory_incrementalAndBothFormats(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            val msg1 = TdApi.Message()
            msg1.id = 1000L
            msg1.date = 1700000000
            msg1.senderId = TdApi.MessageSenderUser(10L)
            msg1.content = TdApi.MessageText(TdApi.FormattedText("First Message", emptyArray()), null, null)

            val msg2 = TdApi.Message()
            msg2.id = 900L
            msg2.date = 1700000060
            msg2.senderId = TdApi.MessageSenderUser(20L)
            msg2.content = TdApi.MessageText(TdApi.FormattedText("Second Message", emptyArray()), null, null)

            `when`(mockManager.getChatHistoryBatch(999L, 0L, 100)).thenReturn(listOf(msg1, msg2))
            `when`(mockManager.getChatHistoryBatch(999L, 900L, 100)).thenReturn(emptyList())
            `when`(mockManager.resolveSenderName(org.mockito.ArgumentMatchers.any())).thenReturn("Alice")

            val completionDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            var progressCount = 0

            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = this,
                    telegramManager = mockManager,
                    chatId = 999L,
                    chatTitle = "Unit Test Chat",
                    format = ExportFormat.BOTH,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = { count ->
                        progressCount = count
                    },
                    onComplete = { res ->
                        completionDeferred.complete(res)
                    },
                )

            job.join()
            val result = completionDeferred.await()
            assertTrue(result.isSuccess)

            val files = result.getOrNull()!!
            assertEquals(2, files.size)

            val jsonFile = files.find { it.name.endsWith(".json") }
            val htmlFile = files.find { it.name.endsWith(".html") }

            assertNotNull(jsonFile)
            assertNotNull(htmlFile)

            assertTrue(jsonFile!!.file!!.exists())
            assertTrue(htmlFile!!.file!!.exists())

            val jsonText = jsonFile.file!!.readText()
            assertTrue(jsonText.contains("First Message"))
            assertTrue(jsonText.contains("Second Message"))

            val htmlText = htmlFile.file!!.readText()
            assertTrue(htmlText.contains("First Message"))
            assertTrue(htmlText.contains("Second Message"))

            // Cleanup test files
            jsonFile.file?.delete()
            htmlFile.file?.delete()
        }

    @Test
    fun testExportChatHistory_highVolumeMessages(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            val batchCount = 10 // 10 batches of 100 = 1,000 messages
            val fakeBatches = mutableMapOf<Long, List<TdApi.Message>>()

            var currentMsgId = 10000L
            var fromId = 0L

            for (b in 0 until batchCount) {
                val batch = mutableListOf<TdApi.Message>()
                for (i in 0 until 100) {
                    currentMsgId--
                    val msg = TdApi.Message()
                    msg.id = currentMsgId
                    msg.date = (1700000000 + (b * 100) + i)
                    msg.senderId = TdApi.MessageSenderUser(1L)
                    msg.content = TdApi.MessageText(TdApi.FormattedText("Msg #$currentMsgId in batch $b", emptyArray()), null, null)
                    batch.add(msg)
                }
                fakeBatches[fromId] = batch
                fromId = batch.last().id
            }
            fakeBatches[fromId] = emptyList()

            for ((fId, list) in fakeBatches) {
                `when`(mockManager.getChatHistoryBatch(888L, fId, 100)).thenReturn(list)
            }
            `when`(mockManager.resolveSenderName(org.mockito.ArgumentMatchers.any())).thenReturn("User1")

            val completionDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            var maxProgress = 0

            val testScope = CoroutineScope(Dispatchers.IO)
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = testScope,
                    telegramManager = mockManager,
                    chatId = 888L,
                    chatTitle = "High Volume Chat",
                    format = ExportFormat.JSON,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = { count ->
                        maxProgress = count
                    },
                    onComplete = { res ->
                        completionDeferred.complete(res)
                    },
                )

            job.join()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = completionDeferred.await()
            if (result.isFailure) {
                println("HighVolume test failure: " + result.exceptionOrNull()?.message)
                result.exceptionOrNull()?.printStackTrace()
            }
            assertTrue(result.isSuccess)

            val files = result.getOrNull()!!
            assertEquals(1, files.size)
            assertEquals(1000, maxProgress)

            val exportedJson = files[0].file!!.readText()
            val jsonObj = JSONObject(exportedJson)
            assertEquals(1000, jsonObj.getInt("message_count"))

            // Cleanup
            files[0].file?.delete()
        }

    @Test
    fun testExportChatHistory_cancellationPreventsCorruptFiles(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            val msg1 = TdApi.Message()
            msg1.id = 500L
            msg1.date = 1700000000
            msg1.senderId = TdApi.MessageSenderUser(1L)
            msg1.content = TdApi.MessageText(TdApi.FormattedText("Msg 1", emptyArray()), null, null)

            val batchStarted = CountDownLatch(1)
            val releaseBatch = CountDownLatch(1)
            `when`(mockManager.getChatHistoryBatch(777L, 0L, 100)).thenAnswer {
                batchStarted.countDown()
                check(releaseBatch.await(5, TimeUnit.SECONDS)) { "Test did not release the history read" }
                listOf(msg1)
            }
            `when`(mockManager.resolveSenderName(msg1.senderId)).thenReturn("User1")

            val completionDeferred = CompletableDeferred<Result<List<ExportedFile>>>()

            val testScope = CoroutineScope(Dispatchers.IO)
            val exportJob =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = testScope,
                    telegramManager = mockManager,
                    chatId = 777L,
                    chatTitle = "Cancelled Export",
                    format = ExportFormat.BOTH,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { res ->
                        completionDeferred.complete(res)
                    },
                )

            // Cancel while a history read is in progress, before it can finish exporting.
            assertTrue("History read must start", batchStarted.await(5, TimeUnit.SECONDS))
            exportJob.cancel()
            releaseBatch.countDown()
            exportJob.join()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            val result = kotlinx.coroutines.withTimeout(5000) { completionDeferred.await() }
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is CancellationException)
        }

    @Test
    fun testExportChatHistory_prefetchesDistinctSendersConcurrentlyAndCachesAcrossBatches(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            // Batch 1: 100 messages across 3 distinct senders (users 10, 20 and chat 30)
            val batch1 =
                (0 until 100).map { i ->
                    TdApi.Message().apply {
                        id = 2000L - i
                        date = 1700000000 + i
                        senderId =
                            when (i % 3) {
                                0 -> TdApi.MessageSenderUser(10L)
                                1 -> TdApi.MessageSenderUser(20L)
                                else -> TdApi.MessageSenderChat(30L)
                            }
                        content = TdApi.MessageText(TdApi.FormattedText("Batch1 #$i", emptyArray()), null, null)
                    }
                }

            // Batch 2: reuses user 10 (already resolved) and adds new user 40
            val batch2Msg1 =
                TdApi.Message().apply {
                    id = 1800L
                    date = 1700000200
                    senderId = TdApi.MessageSenderUser(10L)
                    content = TdApi.MessageText(TdApi.FormattedText("Batch2 reused", emptyArray()), null, null)
                }
            val batch2Msg2 =
                TdApi.Message().apply {
                    id = 1799L
                    date = 1700000201
                    senderId = TdApi.MessageSenderUser(40L)
                    content = TdApi.MessageText(TdApi.FormattedText("Batch2 new", emptyArray()), null, null)
                }

            `when`(mockManager.getChatHistoryBatch(555L, 0L, 100)).thenReturn(batch1)
            `when`(mockManager.getChatHistoryBatch(555L, batch1.last().id, 100)).thenReturn(listOf(batch2Msg1, batch2Msg2))

            // All 3 distinct senders in batch 1 must enter resolveSenderName concurrently to release the latch.
            val batch1ConcurrentLatch = CountDownLatch(3)
            val resolveCounts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()

            `when`(mockManager.resolveSenderName(org.mockito.ArgumentMatchers.any())).thenAnswer { invocation ->
                val sender = invocation.arguments[0] as? TdApi.MessageSender
                when (sender) {
                    is TdApi.MessageSenderUser -> {
                        resolveCounts.computeIfAbsent("user:${sender.userId}") { java.util.concurrent.atomic.AtomicInteger(0) }.incrementAndGet()
                        if (sender.userId == 10L || sender.userId == 20L) {
                            batch1ConcurrentLatch.countDown()
                            check(batch1ConcurrentLatch.await(5, TimeUnit.SECONDS)) {
                                "Expected distinct uncached senders in batch 1 to be resolved concurrently"
                            }
                        }
                        "UserName_${sender.userId}"
                    }
                    is TdApi.MessageSenderChat -> {
                        resolveCounts.computeIfAbsent("chat:${sender.chatId}") { java.util.concurrent.atomic.AtomicInteger(0) }.incrementAndGet()
                        batch1ConcurrentLatch.countDown()
                        check(batch1ConcurrentLatch.await(5, TimeUnit.SECONDS)) {
                            "Expected distinct uncached senders in batch 1 to be resolved concurrently"
                        }
                        "ChatName_${sender.chatId}"
                    }
                    else -> "Unknown"
                }
            }

            val completionDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            val testScope = CoroutineScope(Dispatchers.IO)
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = testScope,
                    telegramManager = mockManager,
                    chatId = 555L,
                    chatTitle = "Concurrent Group Chat",
                    format = ExportFormat.JSON,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { res -> completionDeferred.complete(res) },
                )

            job.join()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = completionDeferred.await()
            assertTrue("Export should succeed: ${result.exceptionOrNull()}", result.isSuccess)

            // Each distinct sender should have been resolved exactly once across both batches.
            assertEquals(1, resolveCounts["user:10"]?.get())
            assertEquals(1, resolveCounts["user:20"]?.get())
            assertEquals(1, resolveCounts["chat:30"]?.get())
            assertEquals(1, resolveCounts["user:40"]?.get())

            val file = result.getOrNull()!!.single().file!!
            val jsonObj = JSONObject(file.readText())
            assertEquals(102, jsonObj.getInt("message_count"))
            val exportedText = file.readText()
            assertTrue(exportedText.contains("UserName_10"))
            assertTrue(exportedText.contains("UserName_20"))
            assertTrue(exportedText.contains("ChatName_30"))
            assertTrue(exportedText.contains("UserName_40"))

            file.delete()
        }

    @Test
    fun testExportChatHistory_fallsBackGracefullyWhenSenderResolutionFails(): Unit =
        runBlocking {
            val mockManager = mock(TelegramManager::class.java)

            val okMsg =
                TdApi.Message().apply {
                    id = 300L
                    date = 1700000000
                    senderId = TdApi.MessageSenderUser(101L)
                    content = TdApi.MessageText(TdApi.FormattedText("From Alice", emptyArray()), null, null)
                }
            val failingUserMsg =
                TdApi.Message().apply {
                    id = 299L
                    date = 1700000010
                    senderId = TdApi.MessageSenderUser(202L)
                    content = TdApi.MessageText(TdApi.FormattedText("From Missing User", emptyArray()), null, null)
                }
            val failingChatMsg =
                TdApi.Message().apply {
                    id = 298L
                    date = 1700000020
                    senderId = TdApi.MessageSenderChat(303L)
                    content = TdApi.MessageText(TdApi.FormattedText("From Missing Chat", emptyArray()), null, null)
                }
            val nullSenderMsg =
                TdApi.Message().apply {
                    id = 297L
                    date = 1700000030
                    senderId = null
                    content = TdApi.MessageText(TdApi.FormattedText("From Null Sender", emptyArray()), null, null)
                }

            `when`(mockManager.getChatHistoryBatch(666L, 0L, 100)).thenReturn(
                listOf(okMsg, failingUserMsg, failingChatMsg, nullSenderMsg),
            )
            `when`(mockManager.resolveSenderName(org.mockito.ArgumentMatchers.any())).thenAnswer { invocation ->
                when (val sender = invocation.arguments[0] as? TdApi.MessageSender) {
                    is TdApi.MessageSenderUser ->
                        if (sender.userId == 101L) {
                            "Alice"
                        } else {
                            throw RuntimeException("TDLib user fetch failed")
                        }
                    is TdApi.MessageSenderChat -> throw RuntimeException("TDLib chat fetch failed")
                    else -> "Unknown"
                }
            }

            val completionDeferred = CompletableDeferred<Result<List<ExportedFile>>>()
            val testScope = CoroutineScope(Dispatchers.IO)
            val job =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = testScope,
                    telegramManager = mockManager,
                    chatId = 666L,
                    chatTitle = "Fallback Test Chat",
                    format = ExportFormat.JSON,
                    mainDispatcher = Dispatchers.Unconfined,
                    onProgress = {},
                    onComplete = { res -> completionDeferred.complete(res) },
                )

            job.join()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val result = completionDeferred.await()
            assertTrue("Export should succeed even when some senders fail to resolve", result.isSuccess)

            val file = result.getOrNull()!!.single().file!!
            val messages = JSONObject(file.readText()).getJSONArray("messages")
            assertEquals(4, messages.length())
            assertEquals("Alice", messages.getJSONObject(0).getString("sender_name"))
            assertEquals("User 202", messages.getJSONObject(1).getString("sender_name"))
            assertEquals("Chat 303", messages.getJSONObject(2).getString("sender_name"))
            assertEquals("Unknown", messages.getJSONObject(3).getString("sender_name"))

            file.delete()
        }
}
