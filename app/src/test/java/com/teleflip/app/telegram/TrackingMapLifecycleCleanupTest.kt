package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class TrackingMapLifecycleCleanupTest {
    private lateinit var manager: TelegramManager
    private lateinit var client: Client
    private val pendingDownloadStore = mutableSetOf<String>()

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(prefs.getString(anyString(), any())).thenReturn("NEVER")
        `when`(prefs.getStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)
            if (key == "pending_download_file_ids") pendingDownloadStore.toSet() else emptySet<String>()
        }
        `when`(editor.putStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)
            if (key == "pending_download_file_ids") {
                @Suppress("UNCHECKED_CAST")
                val next = invocation.getArgument<Set<String>>(1)
                pendingDownloadStore.clear()
                pendingDownloadStore.addAll(next)
            }
            editor
        }
        manager = TelegramManager(context)
        client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> getPrivateField(name: String): T {
        val field = TelegramManager::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(manager) as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun pendingSenderUserIdsCache(): BoundedCache<Long, MutableSet<Pair<Long, Long>>> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageLoadFlow")
        method.isAccessible = true
        val flow = method.invoke(manager) as MessageLoadFlow
        val field = MessageLoadFlow::class.java.getDeclaredField("pendingSenderUserIds")
        field.isAccessible = true
        return field.get(flow) as BoundedCache<Long, MutableSet<Pair<Long, Long>>>
    }

    private fun invokeClearAccountScopedState() {
        val method = TelegramManager::class.java.getDeclaredMethod("clearAccountScopedState")
        method.isAccessible = true
        method.invoke(manager)
    }

    private fun invokeClearCallSession() {
        val method = TelegramManager::class.java.getDeclaredMethod("getCallFlow")
        method.isAccessible = true
        val flow = method.invoke(manager) as CallFlow
        flow.clearCallSession()
    }

    private fun seedDownloadTracking(fileId: Int) {
        getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[fileId] = 1024L
        getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs")[fileId] = 5000L
        getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent")[fileId] = 40
        getPrivateField<MutableSet<Int>>("pausedDownloadIds").add(fileId)
        getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").add(fileId)
    }

    private fun assertDownloadTrackingCleared(fileId: Int) {
        assertFalse(getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes").containsKey(fileId))
        assertFalse(getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs").containsKey(fileId))
        assertFalse(getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent").containsKey(fileId))
        assertFalse(getPrivateField<MutableSet<Int>>("pausedDownloadIds").contains(fileId))
        assertFalse(getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").contains(fileId))
    }

    private fun tdFile(
        id: Int,
        active: Boolean = false,
        downloadedSize: Long = 0L,
        expectedSize: Long = 10_000L,
    ) = TdApi.File().apply {
        this.id = id
        this.expectedSize = expectedSize
        this.size = expectedSize
        local =
            TdApi.LocalFile().apply {
                path = ""
                isDownloadingActive = active
                isDownloadingCompleted = false
                canBeDownloaded = true
                this.downloadedSize = downloadedSize
            }
    }

    @Test
    fun `download timeout cleans all tracking maps and retains failed row`() =
        runTest {
            doAnswer { invocation ->
                val fn = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                if (fn is TdApi.GetFile) handler.onResult(tdFile(11))
                null
            }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

            val deferred = async { manager.downloadFileSuspending(11, noProgressTimeoutMs = 1_000L) }
            advanceTimeBy(100L)
            manager.onResult(TdApi.UpdateFile(tdFile(11, active = true, downloadedSize = 512L)))
            getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").add(11)

            advanceTimeBy(2_500L)
            assertNull(deferred.await())

            assertDownloadTrackingCleared(11)
            assertTrue(manager.downloadProgress.value[11]?.isFailed == true)
        }

    @Test
    fun `download TdApi Error cleans all tracking maps and retains failed row`() {
        seedDownloadTracking(12)
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.DownloadFile) {
                handler.onResult(TdApi.Error(400, "FILE_REFERENCE_EXPIRED"))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        manager.downloadFilePriority(12)

        assertDownloadTrackingCleared(12)
        assertTrue(manager.downloadProgress.value[12]?.isFailed == true)
    }

    @Test
    fun `download send exception cleans all tracking maps and retains failed row`() {
        seedDownloadTracking(13)
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            if (fn is TdApi.DownloadFile) {
                throw IllegalStateException("TDLib closed")
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        manager.downloadFilePriority(13)

        assertDownloadTrackingCleared(13)
        assertTrue(manager.downloadProgress.value[13]?.isFailed == true)
    }

    @Test
    fun `download null client cleans all tracking maps and completes waiter with null`() {
        seedDownloadTracking(14)
        val waiter = CompletableDeferred<String?>()
        manager.fileDownloadWaiters[14] = CopyOnWriteArrayList(listOf(waiter))
        manager.setTdClientForTesting(null)

        manager.downloadFilePriority(14)

        assertDownloadTrackingCleared(14)
        assertTrue(waiter.isCompleted)
        assertNull(waiter.getCompleted())
        assertFalse(manager.fileDownloadWaiters.containsKey(14))
    }

    @Test
    fun `evicting failed downloads past MAX_FAILED_DOWNLOADS cleans tracking maps for evicted ids`() {
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.DownloadFile) {
                handler.onResult(TdApi.Error(500, "SERVER_ERROR"))
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        val total = DownloadFlow.MAX_FAILED_DOWNLOADS + 5
        for (fileId in 1..total) {
            manager.downloadFilePriority(fileId)
        }
        // Re-seed tracking maps for an already-failed oldest id (1) to simulate lingering tracking
        // before triggering one more eviction.
        val oldestRemainingId = 6
        seedDownloadTracking(oldestRemainingId)
        manager.downloadFilePriority(total + 1)

        assertEquals(DownloadFlow.MAX_FAILED_DOWNLOADS, manager.downloadProgress.value.values.count { it.isFailed })
        assertFalse(manager.downloadProgress.value.containsKey(oldestRemainingId))
        assertDownloadTrackingCleared(oldestRemainingId)
        assertDownloadTrackingCleared(total + 1)
    }

    @Test
    fun `FileUpdateFlow stop without local file cleans tracking maps when not paused`() {
        manager.onResult(TdApi.UpdateFile(tdFile(20, active = true, downloadedSize = 2048L)))
        getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").add(20)
        assertTrue(getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes").containsKey(20))
        assertTrue(getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs").containsKey(20))
        assertTrue(getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent").containsKey(20))

        manager.onResult(TdApi.UpdateFile(tdFile(20, active = false, downloadedSize = 2048L)))

        assertDownloadTrackingCleared(20)
    }

    @Test
    fun `FileUpdateFlow stop without local file keeps paused download tracking intact`() {
        getPrivateField<MutableSet<Int>>("pausedDownloadIds").add(21)
        manager.onResult(TdApi.UpdateFile(tdFile(21, active = false, downloadedSize = 2048L)))

        assertTrue(getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes").containsKey(21))
        assertTrue(getPrivateField<MutableSet<Int>>("pausedDownloadIds").contains(21))
    }

    @Test
    fun `missedNotifiedCallIds enforces bound and clears on clearMissedCallCount clearCallSession and clearAccountScopedState`() {
        val missedNotifiedCallIds = getPrivateField<BoundedSet<Int>>("missedNotifiedCallIds")
        for (i in 1..(TelegramManager.MISSED_CALL_NOTIFY_CACHE_LIMIT + 20)) {
            missedNotifiedCallIds.add(i)
        }
        assertEquals(TelegramManager.MISSED_CALL_NOTIFY_CACHE_LIMIT, missedNotifiedCallIds.size())

        manager.clearMissedCallCount()
        assertEquals(0, missedNotifiedCallIds.size())

        missedNotifiedCallIds.add(101)
        invokeClearCallSession()
        assertEquals(0, missedNotifiedCallIds.size())

        missedNotifiedCallIds.add(102)
        invokeClearAccountScopedState()
        assertEquals(0, missedNotifiedCallIds.size())
    }

    @Test
    fun `pendingSenderUserIds deduplicates in-flight GetUser requests and cleans up on error`() {
        val sentGetUserIds = mutableListOf<Long>()
        val handlers = mutableListOf<Client.ResultHandler>()
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.GetUser) {
                sentGetUserIds.add(fn.userId)
                handlers.add(handler)
            }
            null
        }.`when`(client).send(any<TdApi.Function<*>>(), any<Client.ResultHandler>())

        val msg1 =
            TdApi.Message().apply {
                id = 1L
                chatId = 100L
                isOutgoing = false
                senderId = TdApi.MessageSenderUser(700L)
            }
        val msg2 =
            TdApi.Message().apply {
                id = 2L
                chatId = 100L
                isOutgoing = false
                senderId = TdApi.MessageSenderUser(700L)
            }

        assertEquals("Contact", manager.getSenderDisplayName(msg1))
        assertEquals("Contact", manager.getSenderDisplayName(msg2))

        assertEquals(listOf(700L), sentGetUserIds)
        val pending = pendingSenderUserIdsCache()
        assertEquals(setOf(100L to 1L, 100L to 2L), pending[700L])

        handlers.single().onResult(TdApi.Error(404, "USER_NOT_FOUND"))
        assertNull(pending[700L])
        assertEquals(0, pending.size())
    }

    @Test
    fun `updateUserCache removes pendingSenderUserIds entry even when fullName is blank`() {
        val msg =
            TdApi.Message().apply {
                id = 10L
                chatId = 200L
                isOutgoing = false
                senderId = TdApi.MessageSenderUser(800L)
            }
        manager.setMessagesForTesting(
            mapOf(
                200L to
                    listOf(
                        MessageModel(
                            id = 10L,
                            chatId = 200L,
                            senderName = "Contact",
                            text = "hi",
                            time = "10:00",
                            isOutbound = false,
                            status = MessageStatus.READ,
                            mediaType = MediaType.NONE,
                        ),
                    ),
            ),
        )
        manager.getSenderDisplayName(msg)
        val pending = pendingSenderUserIdsCache()
        assertEquals(1, pending.size())

        val blankNameUser =
            TdApi.User().apply {
                id = 800L
                firstName = "   "
                lastName = ""
            }
        manager.updateUserCache(blankNameUser)

        assertEquals(0, pending.size())
        assertEquals("Contact", manager.messages.value[200L]?.single()?.senderName)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `pendingSenderUserIds clears on onTrimMemory and clearAccountScopedState`() {
        val pending = pendingSenderUserIdsCache()
        pending[901L] = mutableSetOf(1L to 1L)
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, pending.size())

        pending[902L] = mutableSetOf(1L to 2L)
        invokeClearAccountScopedState()
        assertEquals(0, pending.size())
    }
}
