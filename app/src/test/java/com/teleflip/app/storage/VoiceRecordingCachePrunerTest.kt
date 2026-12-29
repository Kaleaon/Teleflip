// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.ChatOpsFlow
import com.teleflip.app.ui.SoftkeyManager
import com.teleflip.app.ui.VoiceRecordingFlow
import com.teleflip.app.ui.VoiceRecordingHost
import com.teleflip.app.ui.VoiceRecordingViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class VoiceRecordingCachePrunerTest {
    private lateinit var context: Context
    private val originalTimeProvider = VoiceRecordingCachePruner.timeProvider
    private val originalSdDispatcher = StorageManager.sdRefreshDispatcher

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VoiceRecordingCachePruner.clearActiveForTesting()
        VoiceRecordingCachePruner.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    @After
    fun tearDown() {
        VoiceRecordingCachePruner.clearActiveForTesting()
        VoiceRecordingCachePruner.timeProvider = originalTimeProvider
        StorageManager.sdRefreshDispatcher = originalSdDispatcher
        StorageManager.invalidateCache()
        File(context.cacheDir, VoiceRecordingCachePruner.SUBDIR_NAME).deleteRecursively()
    }

    @Test
    fun pruneDirectoryDeletesFilesOlderThan24HoursAndKeepsRecentFiles() {
        val dir = Files.createTempDirectory("vr_prune_age").toFile()
        try {
            val now = 1_700_000_000_000L
            val stale =
                File(dir, "voice_old.m4a").apply {
                    writeBytes(ByteArray(1024))
                    setLastModified(now - VoiceRecordingCachePruner.MAX_AGE_MS - 1_000L)
                }
            val fresh =
                File(dir, "voice_new.m4a").apply {
                    writeBytes(ByteArray(2048))
                    setLastModified(now - 60_000L)
                }

            val result = VoiceRecordingCachePruner.pruneDirectory(dir, nowMs = now)

            assertEquals(1, result.deletedCount)
            assertEquals(1024L, result.freedBytes)
            assertFalse(stale.exists())
            assertTrue(fresh.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneDirectoryTrimsOldestFilesAboveByteCapAndSparesActiveFile() {
        val dir = Files.createTempDirectory("vr_prune_cap").toFile()
        try {
            val now = 1_700_000_000_000L
            val activeFile =
                File(dir, "voice_active.m4a").apply {
                    writeBytes(ByteArray(400))
                    setLastModified(now - VoiceRecordingCachePruner.MAX_AGE_MS - 10_000L)
                }
            val oldest =
                File(dir, "voice_1.m4a").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 30_000L)
                }
            val middle =
                File(dir, "dictate_2.pcm").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 20_000L)
                }
            val newest =
                File(dir, "voice_3.m4a").apply {
                    writeBytes(ByteArray(500))
                    setLastModified(now - 10_000L)
                }

            VoiceRecordingCachePruner.markActive(activeFile)
            val result =
                VoiceRecordingCachePruner.pruneDirectory(
                    dir = dir,
                    nowMs = now,
                    maxAgeMs = VoiceRecordingCachePruner.MAX_AGE_MS,
                    maxTotalBytes = 1_000L,
                )

            assertTrue("Active recording file must be spared from both age and size pruning", activeFile.exists())
            assertFalse("Oldest file should be evicted first", oldest.exists())
            assertFalse("Second oldest file should be evicted to stay within 1000-byte cap", middle.exists())
            assertTrue("Newest file should be kept within byte cap", newest.exists())
            assertEquals(2, result.deletedCount)
            assertEquals(1_000L, result.freedBytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pendingRecordingInVoiceRecordingFlowIsProtectedUntilSentAndNotDeletedImmediatelyOnSend() {
        val dir = Files.createTempDirectory("vr_pending_protect").toFile()
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val now = 1_700_000_000_000L
            val previewFile =
                File(dir, "voice_preview.m4a").apply {
                    writeBytes(ByteArray(512) { 7 })
                    setLastModified(now - VoiceRecordingCachePruner.MAX_AGE_MS - 10_000L)
                }
            var sentPath: String? = null
            val flow =
                VoiceRecordingFlow(
                    activity = activity,
                    reqAudioPerm = 1,
                    notify = { _, _ -> },
                    voiceRecorder = { mock(VoiceRecorder::class.java) },
                    voicePlayer = { mock(VoicePlayer::class.java) },
                    softkeyManager = { mock(SoftkeyManager::class.java) },
                    sendVoiceNote = { _, path, _, _, _, _, _, _ -> sentPath = path },
                    views =
                        VoiceRecordingViews(
                            layoutCompose = { null },
                            layoutVoiceRecording = { null },
                            tvRecordTimer = { null },
                            tvRecordStatus = { null },
                        ),
                    host =
                        object : VoiceRecordingHost {
                            override fun activeChat(): ChatModel? = null

                            override fun restoreConversationSoftkeys(chat: ChatModel) = Unit

                            override fun cancelDictation() = Unit

                            override fun stopTts() = Unit

                            override fun cancelPcmIfRecording(): Boolean = false
                        },
                )

            flow.pendingRecording = VoiceRecording(previewFile, 3)

            val whilePending = VoiceRecordingCachePruner.pruneDirectory(dir, nowMs = now)
            assertEquals(0, whilePending.deletedCount)
            assertTrue("Pending preview file must be protected from pruning", previewFile.exists())

            val chat =
                ChatModel(
                    id = 99L,
                    title = "Preview Chat",
                    lastMessage = "",
                    time = "",
                    unreadCount = 0,
                    chatType = ChatType.DIRECT,
                    avatarLetters = "PC",
                )
            flow.sendPendingVoiceRecording(chat)

            assertEquals(previewFile.absolutePath, sentPath)
            assertTrue("Sent voice note must remain on disk for TDLib InputFileLocal upload", previewFile.exists())

            // Once sent and unmarked, subsequent age-based pruning can reclaim it
            val afterSend = VoiceRecordingCachePruner.pruneDirectory(dir, nowMs = now)
            assertEquals(1, afterSend.deletedCount)
            assertFalse("Sent file should be eligible for background pruning once past retention", previewFile.exists())
        } finally {
            controller.pause().stop().destroy()
            dir.deleteRecursively()
        }
    }

    @Test
    fun storageManagerWarmCacheAsyncTriggersVoiceRecordingPruningInBackground() {
        val voiceDir = File(context.cacheDir, VoiceRecordingCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        VoiceRecordingCachePruner.timeProvider = { now }
        val stale =
            File(voiceDir, "voice_stale.m4a").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - VoiceRecordingCachePruner.MAX_AGE_MS - 5_000L)
            }

        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-vr-warm-prune") }
        val dispatcher = executor.asCoroutineDispatcher()
        StorageManager.sdRefreshDispatcher = dispatcher
        try {
            StorageManager.warmCacheAsync(
                context = context,
                warmConfigs = true,
                warmChatCacheMaxBytes = { ChatCacheLimits.DEFAULT_MAX_BYTES },
            )
            val flushed = CountDownLatch(1)
            executor.submit { flushed.countDown() }
            assertTrue(flushed.await(5, TimeUnit.SECONDS))
            assertFalse("Stale voice recording should be pruned during warmCacheAsync", stale.exists())
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun chatOpsOptimizeStorageCacheTriggersVoiceRecordingPruningInBackground() {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        val voiceDir = File(context.cacheDir, VoiceRecordingCachePruner.SUBDIR_NAME).apply { mkdirs() }
        val now = 1_700_000_000_000L
        VoiceRecordingCachePruner.timeProvider = { now }
        val stale =
            File(voiceDir, "voice_stale_opt.m4a").apply {
                writeBytes(ByteArray(512))
                setLastModified(now - VoiceRecordingCachePruner.MAX_AGE_MS - 5_000L)
            }

        try {
            val client = mock(Client::class.java)
            doAnswer { invocation ->
                val handler = invocation.arguments[1] as Client.ResultHandler
                handler.onResult(TdApi.StorageStatistics(100L, 1, emptyArray()))
                null
            }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

            val flow =
                ChatOpsFlow(
                    scope = scope,
                    tdClient = { client },
                    context = context,
                    resultHandler = Client.ResultHandler {},
                    tag = "TestTag",
                    messages = MutableStateFlow(emptyMap<Long, List<MessageModel>>()),
                    mutateChat = { _, _ -> false },
                ).apply {
                    ioDispatcher = testDispatcher
                }

            var ok = false
            flow.optimizeStorageCache { success, _, _ -> ok = success }

            assertTrue(ok)
            assertFalse("Stale voice recording should be pruned during optimizeStorageCache", stale.exists())
        } finally {
            scope.cancel()
            Dispatchers.resetMain()
        }
    }
}
