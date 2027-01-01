// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FileUpdateFlowAutoSaveQueueTest {
    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(true)
        // The auto-save config is cached process-wide in StorageManager;
        // drop any earlier test's cached copy so the mocked prefs above
        // are what FileUpdateFlow actually reads.
        StorageManager.invalidateCache()
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        if (::testScope.isInitialized) {
            testScope.cancel()
        }
        StorageManager.invalidateCache()
    }

    @Test
    fun burstOf50AutoSavesExecutesSeriallyThroughBoundedQueueAndTrimsEachTime() {
        val burstSize = 50
        val chatId = 100L
        val index = FileReferenceIndex()
        val residentMessages =
            (1..burstSize).map { fileId ->
                MessageModel(
                    id = fileId.toLong(),
                    chatId = chatId,
                    senderName = "Sender",
                    text = "",
                    time = "10:00",
                    isOutbound = false,
                    status = MessageStatus.SENT,
                    mediaType = MediaType.PHOTO,
                    mediaFileId = fileId,
                )
            }
        index.indexMessages(chatId, residentMessages)
        val activeWorkers = AtomicInteger(0)
        val maxConcurrentWorkers = AtomicInteger(0)
        val executedCount = AtomicInteger(0)
        val trimCount = AtomicInteger(0)
        val allDone = CountDownLatch(burstSize)

        val flow =
            FileUpdateFlow(
                context = mockContext,
                tag = "FileUpdateFlowAutoSaveQueueTest",
                scope = testScope,
                avatarDownloadsInFlight = ConcurrentHashMap.newKeySet(),
                fileUpdateListeners = CopyOnWriteArrayList(),
                pausedDownloadIds = ConcurrentHashMap.newKeySet(),
                downloadedFilePaths = BoundedCache(200),
                downloadProgressSizes = ConcurrentHashMap(),
                lastProgressEmittedAtMs = ConcurrentHashMap(),
                lastProgressEmittedPercent = ConcurrentHashMap(),
                downloadProgress = MutableStateFlow(emptyMap()),
                fileDownloadWaiters = ConcurrentHashMap(),
                updateCustomEmojiFilePath = { _, _ -> },
                fileReferenceIndex = index,
                pendingChats = ConcurrentHashMap<Long, ChatModel>(),
                // maybeAutoSaveToDownloads resolves the owning chat to
                // pick its scope rule; without the chat in chatMap every
                // file is (correctly) skipped and nothing queues.
                chatMap =
                    ConcurrentHashMap<Long, ChatModel>().apply {
                        put(
                            chatId,
                            ChatModel(
                                id = chatId,
                                title = "Chat",
                                lastMessage = "",
                                time = "10:00",
                                unreadCount = 0,
                                chatType = ChatType.DIRECT,
                                avatarLetters = "C",
                            ),
                        )
                    },
                scheduleChatListFlush = {},
                messages = MutableStateFlow(mapOf(chatId to residentMessages)),
                localFilePath = { file -> file.local?.path?.takeIf { it.isNotBlank() && file.local?.isDownloadingCompleted == true } },
                clearPendingDownload = {},
                trimTdMediaCache = {
                    trimCount.incrementAndGet()
                    allDone.countDown()
                },
                autoSaveExecutor = {
                    val active = activeWorkers.incrementAndGet()
                    maxConcurrentWorkers.accumulateAndGet(active, Math::max)
                    try {
                        Thread.sleep(2)
                        executedCount.incrementAndGet()
                    } finally {
                        activeWorkers.decrementAndGet()
                    }
                },
            )

        for (fileId in 1..burstSize) {
            val diskFile = temp.newFile("media_$fileId.jpg").apply { writeText("payload-$fileId") }
            val tdFile =
                TdApi.File().apply {
                    id = fileId
                    local =
                        TdApi.LocalFile().apply {
                            path = diskFile.absolutePath
                            isDownloadingCompleted = true
                            canBeDownloaded = true
                        }
                }
            flow.handleFileUpdate(tdFile)
        }

        assertTrue("Expected all 50 serial auto-saves to complete", allDone.await(15, TimeUnit.SECONDS))
        assertEquals(burstSize, executedCount.get())
        assertEquals(burstSize, trimCount.get())
        assertEquals("Auto-save queue must never exceed 1 concurrent worker", 1, maxConcurrentWorkers.get())
    }
}
