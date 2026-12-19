package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import com.teleflip.app.model.WallpaperKind
import com.teleflip.app.model.WallpaperOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class WallpaperThemeFlowTest {
    private data class DownloadCall(val fileId: Int, val priority: Int, val recordPending: Boolean)

    private lateinit var testScope: CoroutineScope
    private val downloadCalls = mutableListOf<DownloadCall>()
    private var activeChatId: Long = 0L

    @Before
    fun setUp() {
        val dispatcher = UnconfinedTestDispatcher()
        setTestMainDispatcher(dispatcher)
        testScope = CoroutineScope(dispatcher)
        downloadCalls.clear()
        activeChatId = 0L
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlow(
        client: Client? = null,
        localPaths: Map<Int, String> = emptyMap(),
        maxWallpapers: Int = 3,
        maxThemes: Int = 3,
    ): WallpaperThemeFlow =
        WallpaperThemeFlow(
            scope = testScope,
            tdClient = { client },
            localFilePath = { file -> localPaths[file.id] },
            requestFileDownload = { fileId, priority, recordPending ->
                downloadCalls.add(DownloadCall(fileId, priority, recordPending))
            },
            openChatId = { activeChatId },
            maxWallpaperEntries = maxWallpapers,
            maxThemeEntries = maxThemes,
        )

    private fun remoteBackground(
        id: Long,
        name: String = "bg-$id",
        fileId: Int = id.toInt(),
    ): TdApi.Background {
        val local =
            TdApi.LocalFile().apply {
                canBeDownloaded = true
                isDownloadingActive = false
                isDownloadingCompleted = false
                path = ""
            }
        val docFile =
            TdApi.File().apply {
                this.id = fileId
                this.local = local
            }
        val doc =
            TdApi.Document().apply {
                document = docFile
            }
        return TdApi.Background().apply {
            this.id = id
            this.name = name
            this.isDark = false
            this.type = TdApi.BackgroundTypeWallpaper(false, false)
            this.document = doc
        }
    }

    @Test
    fun recordChatWallpaper_doesNotDownloadUnopenedChat() {
        val flow = createFlow()
        val bg = TdApi.ChatBackground(remoteBackground(10L, fileId = 501), 0)

        flow.recordChatWallpaper(100L, bg)

        assertTrue(downloadCalls.isEmpty())
        val recorded = flow.chatWallpapers.value[100L]
        assertEquals(501, recorded?.documentFileId)
        assertNull(recorded?.documentPath)
    }

    @Test
    fun loadInstalledWallpapers_doesNotDownloadNonLocalWallpapers() {
        val client = mock(Client::class.java)
        val backgrounds = arrayOf(remoteBackground(1L, fileId = 701), remoteBackground(2L, fileId = 702))
        Mockito.doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Backgrounds(backgrounds))
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())

        val flow = createFlow(client = client)
        var loaded: List<WallpaperOption> = emptyList()
        flow.loadInstalledWallpapers(forDarkTheme = false) { loaded = it }

        assertEquals(2, loaded.size)
        assertTrue("Picker load must not trigger any wallpaper downloads", downloadCalls.isEmpty())
    }

    @Test
    fun ensureChatWallpaperDownloaded_deduplicatesAndUsesEphemeralDownload() {
        val flow = createFlow()
        flow.recordChatWallpaper(100L, TdApi.ChatBackground(remoteBackground(10L, fileId = 501), 0))

        flow.ensureChatWallpaperDownloaded(100L)
        flow.ensureChatWallpaperDownloaded(100L)

        assertEquals(listOf(DownloadCall(501, 1, false)), downloadCalls)
    }

    @Test
    fun setChatWallpaper_downloadsUncachedDocumentOnSuccess() {
        val client = mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Ok())
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())

        val flow = createFlow(client = client)
        val option =
            WallpaperOption(
                id = 20L,
                name = "Mountains",
                isDark = false,
                kind = WallpaperKind.WALLPAPER,
                documentFileId = 808,
                documentPath = null,
            )
        var result = false
        flow.setChatWallpaper(200L, option) { result = it }

        assertTrue(result)
        assertEquals(option, flow.chatWallpapers.value[200L])
        assertEquals(listOf(DownloadCall(808, 1, false)), downloadCalls)
    }

    @Test
    fun onWallpaperFileUpdated_updatesMatchingChatsAndShortCircuitsUnrelatedFiles() {
        val flow = createFlow()
        flow.recordChatWallpaper(100L, TdApi.ChatBackground(remoteBackground(10L, fileId = 501), 0))
        flow.recordChatWallpaper(101L, TdApi.ChatBackground(remoteBackground(11L, fileId = 502), 0))
        flow.ensureChatWallpaperDownloaded(100L)

        val beforeUnrelated = flow.chatWallpapers.value
        flow.onWallpaperFileUpdated(999, "/tmp/unrelated.jpg")
        assertSame(beforeUnrelated, flow.chatWallpapers.value)

        flow.onWallpaperFileUpdated(501, "/tmp/wallpaper_501.jpg")
        assertEquals("/tmp/wallpaper_501.jpg", flow.chatWallpapers.value[100L]?.documentPath)
        assertNull(flow.chatWallpapers.value[101L]?.documentPath)

        // Calling again with the same path is a no-op returning the same map instance.
        val afterComplete = flow.chatWallpapers.value
        flow.onWallpaperFileUpdated(501, "/tmp/wallpaper_501.jpg")
        assertSame(afterComplete, flow.chatWallpapers.value)
    }

    @Test
    fun recordChatWallpaper_noOpReturnsSameMapInstance() {
        val flow = createFlow()
        val initialEmpty = flow.chatWallpapers.value
        flow.recordChatWallpaper(100L, null)
        assertSame(initialEmpty, flow.chatWallpapers.value)

        val bg = TdApi.ChatBackground(remoteBackground(10L, fileId = 501), 0)
        flow.recordChatWallpaper(100L, bg)
        val afterInsert = flow.chatWallpapers.value

        flow.recordChatWallpaper(100L, bg)
        assertSame(afterInsert, flow.chatWallpapers.value)

        // Clearing an absent key returns the exact same non-empty map instance.
        flow.recordChatWallpaper(999L, null)
        assertSame(afterInsert, flow.chatWallpapers.value)
    }

    @Test
    fun recordChatTheme_noOpReturnsSameMapInstance() {
        val flow = createFlow()
        val initialEmpty = flow.chatThemes.value
        flow.recordChatTheme(100L, null)
        assertSame(initialEmpty, flow.chatThemes.value)

        flow.recordChatTheme(100L, TdApi.ChatThemeEmoji("🌊"))
        val afterInsert = flow.chatThemes.value

        flow.recordChatTheme(100L, TdApi.ChatThemeEmoji("🌊"))
        assertSame(afterInsert, flow.chatThemes.value)

        flow.recordChatTheme(999L, null)
        assertSame(afterInsert, flow.chatThemes.value)
    }

    @Test
    fun recordChatWallpaper_andTheme_evictOldestKeysPastCap() {
        val flow = createFlow(maxWallpapers = 3, maxThemes = 2)

        for (chatId in 1L..4L) {
            flow.recordChatWallpaper(chatId, TdApi.ChatBackground(remoteBackground(chatId, fileId = chatId.toInt()), 0))
        }
        assertEquals(setOf(2L, 3L, 4L), flow.chatWallpapers.value.keys)

        // Updating chat 2 moves it to newest, so chat 3 is evicted next.
        flow.recordChatWallpaper(2L, TdApi.ChatBackground(remoteBackground(22L, fileId = 22), 0))
        flow.recordChatWallpaper(5L, TdApi.ChatBackground(remoteBackground(5L, fileId = 5), 0))
        assertEquals(setOf(2L, 4L, 5L), flow.chatWallpapers.value.keys)

        flow.recordChatTheme(1L, TdApi.ChatThemeEmoji("🔥"))
        flow.recordChatTheme(2L, TdApi.ChatThemeEmoji("🌊"))
        flow.recordChatTheme(3L, TdApi.ChatThemeEmoji("🌿"))
        assertEquals(setOf(2L, 3L), flow.chatThemes.value.keys)
    }

    @Test
    fun onTrimMemory_retainsOnlyActiveChatAtLookupLevel() {
        val flow = createFlow(maxWallpapers = 10, maxThemes = 10)
        flow.recordChatWallpaper(1L, TdApi.ChatBackground(remoteBackground(1L, fileId = 101), 0))
        flow.recordChatWallpaper(2L, TdApi.ChatBackground(remoteBackground(2L, fileId = 102), 0))
        flow.recordChatTheme(1L, TdApi.ChatThemeEmoji("🔥"))
        flow.recordChatTheme(2L, TdApi.ChatThemeEmoji("🌊"))
        activeChatId = 2L

        // Tier 1 (RUNNING_LOW) does not trim lookup caches.
        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(setOf(1L, 2L), flow.chatWallpapers.value.keys)
        assertEquals(setOf(1L, 2L), flow.chatThemes.value.keys)

        // Tier 2 (RUNNING_CRITICAL) retains only the active open chat.
        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(setOf(2L), flow.chatWallpapers.value.keys)
        assertEquals(setOf(2L), flow.chatThemes.value.keys)

        // With no active chat, trim clears everything.
        activeChatId = 0L
        @Suppress("DEPRECATION")
        flow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(flow.chatWallpapers.value.isEmpty())
        assertTrue(flow.chatThemes.value.isEmpty())
    }
}
