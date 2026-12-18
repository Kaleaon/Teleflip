package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class StickerFlowLazyDownloadTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var client: Client
    private val pendingDownloadStore = mutableSetOf<String>()

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        context = mock(Context::class.java)
        prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.getString(anyString(), any())).thenReturn("NEVER")
        `when`(prefs.edit()).thenReturn(editor)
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
        client = mock(Client::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun makeSticker(
        fileId: Int,
        emoji: String,
        cachedPath: String = "",
        completed: Boolean = false,
    ): TdApi.Sticker =
        TdApi.Sticker().apply {
            this.emoji = emoji
            this.sticker =
                TdApi.File().apply {
                    this.id = fileId
                    this.local =
                        TdApi.LocalFile().apply {
                            this.path = cachedPath
                            this.isDownloadingCompleted = completed
                            this.isDownloadingActive = false
                            this.canBeDownloaded = true
                        }
                }
        }

    private fun makeAnimation(
        fileId: Int,
        fileName: String,
        cachedPath: String = "",
        completed: Boolean = false,
    ): TdApi.Animation =
        TdApi.Animation().apply {
            this.duration = 2
            this.fileName = fileName
            this.animation =
                TdApi.File().apply {
                    this.id = fileId
                    this.local =
                        TdApi.LocalFile().apply {
                            this.path = cachedPath
                            this.isDownloadingCompleted = completed
                            this.isDownloadingActive = false
                            this.canBeDownloaded = true
                        }
                }
        }

    private fun makeCustomEmojiSticker(
        fileId: Int,
        customEmojiId: Long,
        emoji: String,
        cachedPath: String = "",
        completed: Boolean = false,
    ): TdApi.Sticker =
        makeSticker(fileId, emoji, cachedPath, completed).apply {
            this.fullType = TdApi.StickerFullTypeCustomEmoji(customEmojiId, false)
        }

    private fun buildStickerFlow(
        downloadCalls: AtomicInteger,
        resolveFileCalls: AtomicInteger = AtomicInteger(0),
        registerCustomEmoji: (String, StickerItem) -> Unit = { _, _ -> },
        tdClientProvider: () -> Client? = { client },
    ): StickerFlow =
        StickerFlow(
            context = context,
            prefs = prefs,
            scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher()),
            tdClient = tdClientProvider,
            tag = "StickerFlowTest",
            dispatchMessage = {},
            createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
            requestFileDownload = { _, _ -> downloadCalls.incrementAndGet() },
            resolveFile = { _, _ ->
                resolveFileCalls.incrementAndGet()
                0 to null
            },
            registerCustomEmojiSticker = registerCustomEmoji,
            reportOperationError = {},
        )

    @Test
    fun loadInstalledStickers_issuesZeroDownloadsForUncachedItemsAndPreservesCachedPaths() {
        val downloadCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> {
                    val sets =
                        TdApi.StickerSets().apply {
                            this.sets =
                                arrayOf(
                                    TdApi.StickerSetInfo().apply { id = 10L },
                                    TdApi.StickerSetInfo().apply { id = 20L },
                                )
                        }
                    handler.onResult(sets)
                }
                is TdApi.GetStickerSet -> {
                    val set =
                        TdApi.StickerSet().apply {
                            id = query.setId
                            title = "Pack ${query.setId}"
                            stickers =
                                arrayOf(
                                    makeSticker(query.setId.toInt() + 1, "🔥", "/cache/cached_${query.setId}.webp", completed = true),
                                    makeSticker(query.setId.toInt() + 2, "🎉", "", completed = false),
                                    makeSticker(query.setId.toInt() + 3, "👍", "", completed = false),
                                )
                        }
                    handler.onResult(set)
                }
            }
            null
        }.`when`(client).send(any(), any())

        var result: List<StickerSetModel> = emptyList()
        flow.loadInstalledStickers { result = it }

        assertEquals(0, downloadCalls.get())
        assertEquals(2, result.size)
        val firstPack = result.first { it.id == 10L }
        assertEquals(3, firstPack.stickers.size)
        assertEquals("/cache/cached_10.webp", firstPack.stickers[0].filePath)
        assertNull(firstPack.stickers[1].filePath)
        assertNull(firstPack.stickers[2].filePath)
    }

    @Test
    fun loadSavedGifs_issuesZeroDownloadsForUncachedItemsAndPreservesCachedPaths() {
        val downloadCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (query is TdApi.GetSavedAnimations) {
                val animations =
                    TdApi.Animations().apply {
                        this.animations =
                            arrayOf(
                                makeAnimation(101, "cached.mp4", "/cache/cached.mp4", completed = true),
                                makeAnimation(102, "uncached1.mp4", "", completed = false),
                                makeAnimation(103, "uncached2.mp4", "", completed = false),
                            )
                    }
                handler.onResult(animations)
            }
            null
        }.`when`(client).send(any(), any())

        var result: List<SavedGifItem> = emptyList()
        flow.loadSavedGifs { result = it }

        assertEquals(0, downloadCalls.get())
        assertEquals(3, result.size)
        assertEquals("/cache/cached.mp4", result[0].filePath)
        assertNull(result[1].filePath)
        assertNull(result[2].filePath)
    }

    @Test
    fun searchStickers_issuesZeroDownloadsForUncachedItemsAndPreservesCachedPaths() {
        val downloadCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (query is TdApi.SearchStickers) {
                val stickers =
                    TdApi.Stickers().apply {
                        this.stickers =
                            arrayOf(
                                makeSticker(501, "🐱", "/cache/cat.webp", completed = true),
                                makeSticker(502, "🐶", "", completed = false),
                                makeSticker(503, "🦊", "", completed = false),
                            )
                    }
                handler.onResult(stickers)
            }
            null
        }.`when`(client).send(any(), any())

        var result: List<StickerItem> = emptyList()
        flow.searchStickers("cat") { result = it }

        assertEquals(0, downloadCalls.get())
        assertEquals(3, result.size)
        assertEquals("/cache/cat.webp", result[0].filePath)
        assertNull(result[1].filePath)
        assertNull(result[2].filePath)
    }

    @Test
    fun ephemeralDownloads_doNotPersistPendingAndDoNotCancelExternalDownloads() {
        val manager = TelegramManager(context)
        manager.setTdClientForTesting(client)

        val downloadIds = mutableListOf<Int>()
        val cancelIds = mutableListOf<Int>()
        doAnswer { invocation ->
            when (val query = invocation.getArgument<TdApi.Function<*>>(0)) {
                is TdApi.DownloadFile -> downloadIds.add(query.fileId)
                is TdApi.CancelDownloadFile -> cancelIds.add(query.fileId)
            }
            null
        }.`when`(client).send(any(), any())

        // Ephemeral request succeeds and does not write pending_download_file_ids
        assertTrue(manager.requestEphemeralFileDownload(701))
        assertEquals(listOf(701), downloadIds)
        assertTrue(pendingDownloadStore.isEmpty())

        // Explicit download persists pending_download_file_ids
        manager.downloadFilePriority(702)
        assertTrue("702" in pendingDownloadStore)
        // Ephemeral request refuses to take ownership of an externally pending download
        assertFalse(manager.requestEphemeralFileDownload(702))

        // Cancelling ephemeral 701 succeeds, but refusing to cancel externally pending 702
        assertTrue(manager.cancelEphemeralFileDownload(701))
        assertFalse(manager.cancelEphemeralFileDownload(702))
        assertEquals(listOf(701), cancelIds)
    }

    @Test
    fun fetchCustomEmojiStickers_issuesZeroResolveOrDownloadCallsAndPreservesCachedPaths() {
        val downloadCalls = AtomicInteger(0)
        val resolveCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls = downloadCalls, resolveFileCalls = resolveCalls)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetRecentStickers -> {
                    val stickers =
                        TdApi.Stickers().apply {
                            this.stickers =
                                arrayOf(
                                    makeCustomEmojiSticker(101, 9001L, "🔥", "/cache/recent_101.webp", completed = true),
                                    makeCustomEmojiSticker(102, 9002L, "✨", "", completed = false),
                                    makeCustomEmojiSticker(103, 9003L, "⭐", "   ", completed = true),
                                )
                        }
                    handler.onResult(stickers)
                }
                is TdApi.GetInstalledStickerSets -> {
                    val sets =
                        TdApi.StickerSets().apply {
                            this.sets = arrayOf(TdApi.StickerSetInfo().apply { id = 50L })
                        }
                    handler.onResult(sets)
                }
                is TdApi.GetStickerSet -> {
                    val set =
                        TdApi.StickerSet().apply {
                            id = query.setId
                            title = "Custom Pack"
                            stickers =
                                arrayOf(
                                    makeCustomEmojiSticker(201, 9101L, "🚀", "/cache/pack_201.webp", completed = true),
                                    makeCustomEmojiSticker(202, 9102L, "💎", "", completed = false),
                                    makeCustomEmojiSticker(203, 9103L, "🎉", "", completed = true),
                                )
                        }
                    handler.onResult(set)
                }
            }
            null
        }.`when`(client).send(any(), any())

        var result: List<StickerItem> = emptyList()
        flow.fetchCustomEmojiStickers { result = it }

        assertEquals(0, resolveCalls.get())
        assertEquals(0, downloadCalls.get())
        assertEquals(6, result.size)
        val byId = result.associateBy { it.fileId }
        assertEquals("/cache/recent_101.webp", byId[101]?.filePath)
        assertNull(byId[102]?.filePath)
        assertNull(byId[103]?.filePath)
        assertEquals("/cache/pack_201.webp", byId[201]?.filePath)
        assertNull(byId[202]?.filePath)
        assertNull(byId[203]?.filePath)
    }

    @Test
    fun loadInstalledStickers_capsConcurrentGetStickerSetAtFourAcrossTwentyPacks() {
        val downloadCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls)
        val executor = Executors.newFixedThreadPool(8)
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val onResultCalls = AtomicInteger(0)
        val done = CountDownLatch(1)
        var delivered: List<StickerSetModel> = emptyList()

        try {
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                when (query) {
                    is TdApi.GetInstalledStickerSets -> {
                        val sets =
                            TdApi.StickerSets().apply {
                                this.sets = Array(20) { idx -> TdApi.StickerSetInfo().apply { id = (idx + 1).toLong() } }
                            }
                        executor.execute { handler.onResult(sets) }
                    }
                    is TdApi.GetStickerSet -> {
                        val current = inFlight.incrementAndGet()
                        maxInFlight.accumulateAndGet(current, ::maxOf)
                        executor.execute {
                            try {
                                Thread.sleep(15)
                                val response: TdApi.Object =
                                    if (query.setId == 5L || query.setId == 13L) {
                                        TdApi.Error(404, "Not found")
                                    } else {
                                        TdApi.StickerSet().apply {
                                            id = query.setId
                                            title = "Pack ${query.setId}"
                                            stickers = arrayOf(makeSticker(query.setId.toInt() * 10, "🔥"))
                                        }
                                    }
                                inFlight.decrementAndGet()
                                handler.onResult(response)
                            } catch (e: InterruptedException) {
                                Thread.currentThread().interrupt()
                            }
                        }
                    }
                }
                null
            }.`when`(client).send(any(), any())

            flow.loadInstalledStickers {
                delivered = it
                onResultCalls.incrementAndGet()
                done.countDown()
            }

            assertTrue("loadInstalledStickers timed out", done.await(10, TimeUnit.SECONDS))
            assertEquals(1, onResultCalls.get())
            assertEquals(18, delivered.size)
            assertTrue("Expected max in-flight <= 4, got ${maxInFlight.get()}", maxInFlight.get() <= 4)
            assertTrue("Expected concurrent fetches > 1, got ${maxInFlight.get()}", maxInFlight.get() > 1)
            assertEquals(0, downloadCalls.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun fetchCustomEmojiStickers_capsConcurrentGetStickerSetAtFourAcrossTwentyPacks() {
        val downloadCalls = AtomicInteger(0)
        val resolveCalls = AtomicInteger(0)
        val flow = buildStickerFlow(downloadCalls = downloadCalls, resolveFileCalls = resolveCalls)
        val executor = Executors.newFixedThreadPool(8)
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val onResultCalls = AtomicInteger(0)
        val done = CountDownLatch(1)
        var delivered: List<StickerItem> = emptyList()

        try {
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                when (query) {
                    is TdApi.GetRecentStickers -> {
                        executor.execute {
                            handler.onResult(TdApi.Stickers().apply { this.stickers = emptyArray() })
                        }
                    }
                    is TdApi.GetInstalledStickerSets -> {
                        val sets =
                            TdApi.StickerSets().apply {
                                this.sets = Array(20) { idx -> TdApi.StickerSetInfo().apply { id = (idx + 1).toLong() } }
                            }
                        executor.execute { handler.onResult(sets) }
                    }
                    is TdApi.GetStickerSet -> {
                        val current = inFlight.incrementAndGet()
                        maxInFlight.accumulateAndGet(current, ::maxOf)
                        executor.execute {
                            try {
                                Thread.sleep(15)
                                val response: TdApi.Object =
                                    if (query.setId == 7L || query.setId == 19L) {
                                        TdApi.Error(500, "Failed")
                                    } else {
                                        TdApi.StickerSet().apply {
                                            id = query.setId
                                            title = "Emoji Pack ${query.setId}"
                                            stickers =
                                                arrayOf(
                                                    makeCustomEmojiSticker(
                                                        fileId = query.setId.toInt() * 100,
                                                        customEmojiId = 50_000L + query.setId,
                                                        emoji = "✨",
                                                    ),
                                                )
                                        }
                                    }
                                inFlight.decrementAndGet()
                                handler.onResult(response)
                            } catch (e: InterruptedException) {
                                Thread.currentThread().interrupt()
                            }
                        }
                    }
                }
                null
            }.`when`(client).send(any(), any())

            flow.fetchCustomEmojiStickers {
                delivered = it
                onResultCalls.incrementAndGet()
                done.countDown()
            }

            assertTrue("fetchCustomEmojiStickers timed out", done.await(10, TimeUnit.SECONDS))
            assertEquals(1, onResultCalls.get())
            assertEquals(18, delivered.size)
            assertTrue("Expected max in-flight <= 4, got ${maxInFlight.get()}", maxInFlight.get() <= 4)
            assertTrue("Expected concurrent fetches > 1, got ${maxInFlight.get()}", maxInFlight.get() > 1)
            assertEquals(0, resolveCalls.get())
            assertEquals(0, downloadCalls.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun fetchCustomEmojiStickers_boundsRegistryWritesToCanonicalRecentKeysOnly() {
        val downloadCalls = AtomicInteger(0)
        val registeredKeys = Collections.synchronizedList(mutableListOf<String>())
        val flow =
            buildStickerFlow(
                downloadCalls = downloadCalls,
                registerCustomEmoji = { key, _ -> registeredKeys.add(key) },
            )

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetRecentStickers -> {
                    val recent =
                        Array(100) { idx ->
                            makeCustomEmojiSticker(
                                fileId = 1_000 + idx,
                                customEmojiId = 80_000L + idx,
                                emoji = "⭐",
                            )
                        }
                    handler.onResult(TdApi.Stickers().apply { this.stickers = recent })
                }
                is TdApi.GetInstalledStickerSets -> {
                    val sets =
                        TdApi.StickerSets().apply {
                            this.sets = Array(3) { idx -> TdApi.StickerSetInfo().apply { id = (idx + 1).toLong() } }
                        }
                    handler.onResult(sets)
                }
                is TdApi.GetStickerSet -> {
                    val packStickers =
                        Array(10) { idx ->
                            val base = query.setId.toInt() * 100 + idx
                            makeCustomEmojiSticker(
                                fileId = 5_000 + base,
                                customEmojiId = 90_000L + base,
                                emoji = "🚀",
                            )
                        }
                    handler.onResult(
                        TdApi.StickerSet().apply {
                            id = query.setId
                            title = "Installed ${query.setId}"
                            stickers = packStickers
                        },
                    )
                }
            }
            null
        }.`when`(client).send(any(), any())

        var result: List<StickerItem> = emptyList()
        flow.fetchCustomEmojiStickers { result = it }

        assertEquals(130, result.size)
        assertTrue(
            "Expected bounded registry writes below cache limit, got ${registeredKeys.size}",
            registeredKeys.size in 1 until TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT,
        )
        assertEquals(64, registeredKeys.size)
        assertTrue(
            "All registered keys must be canonical recent custom_emoji_<customEmojiId> keys",
            registeredKeys.all { it.startsWith("custom_emoji_80") },
        )
        assertEquals(registeredKeys.size, registeredKeys.distinct().size)
    }

    @Test
    fun loaders_handleNullClientAndEmptyInstalledSetsCleanly() {
        val nullFlow = buildStickerFlow(downloadCalls = AtomicInteger(0), tdClientProvider = { null })
        var regularCalls = 0
        var customCalls = 0
        nullFlow.loadInstalledStickers {
            regularCalls++
            assertTrue(it.isEmpty())
        }
        nullFlow.fetchCustomEmojiStickers {
            customCalls++
            assertTrue(it.isEmpty())
        }
        assertEquals(1, regularCalls)
        assertEquals(1, customCalls)

        val flow = buildStickerFlow(downloadCalls = AtomicInteger(0))
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetRecentStickers -> {
                    handler.onResult(
                        TdApi.Stickers().apply {
                            this.stickers = arrayOf(makeCustomEmojiSticker(301, 7001L, "🔥"))
                        },
                    )
                }
                is TdApi.GetInstalledStickerSets -> {
                    handler.onResult(TdApi.StickerSets().apply { this.sets = emptyArray() })
                }
            }
            null
        }.`when`(client).send(any(), any())

        var regularResult: List<StickerSetModel>? = null
        var customResult: List<StickerItem>? = null
        flow.loadInstalledStickers { regularResult = it }
        flow.fetchCustomEmojiStickers { customResult = it }

        assertEquals(emptyList<StickerSetModel>(), regularResult)
        assertEquals(1, customResult?.size)
        assertEquals(301, customResult?.first()?.fileId)
    }
}
