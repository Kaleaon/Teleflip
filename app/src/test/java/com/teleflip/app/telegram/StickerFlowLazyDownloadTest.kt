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

    private fun buildStickerFlow(downloadCalls: AtomicInteger): StickerFlow =
        StickerFlow(
            context = context,
            prefs = prefs,
            scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher()),
            tdClient = { client },
            tag = "StickerFlowTest",
            dispatchMessage = {},
            createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
            requestFileDownload = { _, _ -> downloadCalls.incrementAndGet() },
            resolveFile = { _, _ -> 0 to null },
            registerCustomEmojiSticker = { _, _ -> },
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
}
