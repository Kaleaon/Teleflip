// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.resolveForTest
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@OptIn(ExperimentalCoroutinesApi::class)
class StickerFlowPackManagementTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var client: Client
    private val stringSetStore = mutableMapOf<String, MutableSet<String>>()

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        context = mock(Context::class.java)
        prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(prefs.getStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)
            stringSetStore[key]?.toSet() ?: emptySet<String>()
        }
        `when`(editor.putStringSet(anyString(), any())).thenAnswer { invocation ->
            val key = invocation.getArgument<String>(0)

            @Suppress("UNCHECKED_CAST")
            val next = invocation.getArgument<Set<String>>(1)
            stringSetStore[key] = next.toMutableSet()
            editor
        }
        client = mock(Client::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildFlow(): StickerFlow =
        StickerFlow(
            context = context,
            prefs = prefs,
            scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher()),
            tdClient = { client },
            tag = "StickerFlowPackManagementTest",
            dispatchMessage = {},
            createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
            requestFileDownload = { _, _ -> },
            resolveFile = { _, _ -> 0 to null },
            registerCustomEmojiSticker = { _, _ -> },
            reportOperationError = {},
        )

    private fun makeSticker(
        fileId: Int,
        emoji: String,
        setId: Long = 0L,
    ): TdApi.Sticker =
        TdApi.Sticker().apply {
            this.setId = setId
            this.emoji = emoji
            this.sticker =
                TdApi.File().apply {
                    this.id = fileId
                    this.local =
                        TdApi.LocalFile().apply {
                            this.path = ""
                            this.isDownloadingCompleted = false
                        }
                }
        }

    @Test
    fun extractStickerInfo_returnsEmojiPremiumAndSetId() {
        val extractor = MessageExtractFlow(resolveText = { it.resolveForTest() })
        val msg =
            TdApi.MessageSticker().apply {
                sticker = makeSticker(11, "😺", setId = 987654321L)
            }
        val info = extractor.extractStickerInfo(msg)
        assertEquals("😺", info.first)
        assertFalse(info.second)
        assertEquals(987654321L, info.third)
    }

    @Test
    fun getStickerSet_andSearchStickerSet_mapMetadataAndStickers() {
        val flow = buildFlow()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetStickerSet -> {
                    handler.onResult(
                        TdApi.StickerSet().apply {
                            id = query.setId
                            title = "Retro Cats"
                            name = "RetroCats"
                            isInstalled = true
                            stickerType = TdApi.StickerTypeRegular()
                            stickers = arrayOf(makeSticker(101, "😺", query.setId))
                        },
                    )
                }
                is TdApi.SearchStickerSet -> {
                    handler.onResult(
                        TdApi.StickerSet().apply {
                            id = 55L
                            title = "Custom Glow"
                            name = query.name
                            isInstalled = false
                            stickerType = TdApi.StickerTypeCustomEmoji()
                            stickers = arrayOf(makeSticker(202, "✨", 55L))
                        },
                    )
                }
            }
            null
        }.`when`(client).send(any(), any())

        var byId: Result<StickerSetModel>? = null
        flow.getStickerSet(42L) { byId = it }
        assertTrue(byId!!.isSuccess)
        assertEquals("Retro Cats", byId!!.getOrThrow().title)
        assertTrue(byId!!.getOrThrow().isInstalled)
        assertFalse(byId!!.getOrThrow().isCustomEmoji)
        assertEquals(1, byId!!.getOrThrow().stickers.size)

        var bySlug: Result<StickerSetModel>? = null
        flow.searchStickerSet("CustomGlow") { bySlug = it }
        assertTrue(bySlug!!.isSuccess)
        assertEquals(55L, bySlug!!.getOrThrow().id)
        assertTrue(bySlug!!.getOrThrow().isCustomEmoji)
        assertFalse(bySlug!!.getOrThrow().isInstalled)
    }

    @Test
    fun installAndUninstallStickerSet_sendChangeStickerSetWithExpectedFlags() {
        val flow = buildFlow()
        val captured = mutableListOf<TdApi.ChangeStickerSet>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (query is TdApi.ChangeStickerSet) {
                captured.add(query)
                handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(any(), any())

        var installRes: Result<Unit>? = null
        flow.installStickerSet(77L) { installRes = it }
        assertTrue(installRes!!.isSuccess)

        var uninstallRes: Result<Unit>? = null
        flow.uninstallStickerSet(77L) { uninstallRes = it }
        assertTrue(uninstallRes!!.isSuccess)

        assertEquals(2, captured.size)
        assertEquals(77L, captured[0].setId)
        assertTrue(captured[0].isInstalled)
        assertEquals(77L, captured[1].setId)
        assertFalse(captured[1].isInstalled)
    }

    @Test
    fun removeFavoriteSticker_andRemoveSavedGif_callTdlibAndClearLocalCacheAndPrefs() {
        val flow = buildFlow()
        flow.addLocalSavedSticker(StickerItem(fileId = 301, emoji = "🔥", setName = "Favs"))
        flow.addLocalSavedSticker(StickerItem(fileId = 302, emoji = "🎉", setName = "Favs"))
        flow.addLocalSavedGif(SavedGifItem(fileId = 401, durationSeconds = 2, caption = "Wave"))
        flow.addLocalSavedGif(SavedGifItem(fileId = 402, durationSeconds = 3, caption = "Clap"))

        var removedStickerFileId = 0
        var removedGifFileId = 0
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.RemoveFavoriteSticker -> {
                    removedStickerFileId = (query.sticker as TdApi.InputFileId).id
                    handler.onResult(TdApi.Ok())
                }
                is TdApi.RemoveSavedAnimation -> {
                    removedGifFileId = (query.animation as TdApi.InputFileId).id
                    handler.onResult(TdApi.Ok())
                }
            }
            null
        }.`when`(client).send(any(), any())

        var stickerOk = false
        flow.removeFavoriteSticker(301) { stickerOk = it }
        assertTrue(stickerOk)
        assertEquals(301, removedStickerFileId)
        assertEquals(listOf(302), flow.getLocalSavedStickers().map { it.fileId })
        assertTrue(stringSetStore["teleflip_saved_stickers"].orEmpty().none { it.startsWith("301::") })

        var gifOk = false
        flow.removeSavedGif(401) { gifOk = it }
        assertTrue(gifOk)
        assertEquals(401, removedGifFileId)
        assertEquals(listOf(402), flow.getLocalSavedGifs().map { it.fileId })
        assertTrue(stringSetStore["teleflip_saved_gifs"].orEmpty().none { it.startsWith("401::") })
    }
}
