// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.StickerSetModel
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StickerFlowEmojiTest {
    private lateinit var manager: TelegramManager
    private lateinit var client: Client

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        val app = ApplicationProvider.getApplicationContext<Application>()
        manager = TelegramManager.getInstance(app)
        client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun searchEmojisReturnsDistinctUnicodeResultsAndSkipsBlankQuery() {
        val searchQueries = mutableListOf<String>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.SearchEmojis) {
                searchQueries.add(query.text)
                handler?.onResult(
                    TdApi.EmojiKeywords(
                        arrayOf(
                            TdApi.EmojiKeyword("🔥", "fire"),
                            TdApi.EmojiKeyword("🔥", "flame"),
                            TdApi.EmojiKeyword("❤️‍🔥", "heart on fire"),
                        ),
                    ),
                )
            }
            null
        }.`when`(client).send(any(), any())

        var blankResults: List<String>? = null
        manager.searchEmojis("   ") { blankResults = it }
        assertEquals(emptyList<String>(), blankResults)
        assertTrue(searchQueries.isEmpty())

        var results: List<String>? = null
        manager.searchEmojis("fire") { results = it }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("fire"), searchQueries)
        assertEquals(listOf("🔥", "❤️‍🔥"), results)
    }

    @Test
    fun loadInstalledCustomEmojiSetsUsesCustomEmojiStickerTypeAndPopulatesCustomEmojiId() {
        var requestedStickerType: TdApi.StickerType? = null
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> {
                    requestedStickerType = query.stickerType
                    handler?.onResult(
                        TdApi.StickerSets().apply {
                            sets =
                                arrayOf(
                                    TdApi.StickerSetInfo().apply { id = 101L },
                                    TdApi.StickerSetInfo().apply { id = 102L },
                                )
                        },
                    )
                }
                is TdApi.GetStickerSet -> {
                    val customId = if (query.setId == 101L) 50001L else 50002L
                    val title = if (query.setId == 101L) "Pack One" else "Pack Two"
                    val emoji = if (query.setId == 101L) "🚀" else "✨"
                    handler?.onResult(
                        TdApi.StickerSet().apply {
                            id = query.setId
                            this.title = title
                            name = title.replace(" ", "")
                            stickerType = TdApi.StickerTypeCustomEmoji()
                            isInstalled = true
                            stickers =
                                arrayOf(
                                    TdApi.Sticker().apply {
                                        this.emoji = emoji
                                        fullType = TdApi.StickerFullTypeCustomEmoji(customId, false)
                                        sticker =
                                            TdApi.File().apply {
                                                id = query.setId.toInt()
                                                local = TdApi.LocalFile().apply { path = "" }
                                            }
                                    },
                                )
                        },
                    )
                }
            }
            null
        }.`when`(client).send(any(), any())

        var loadedSets: List<StickerSetModel>? = null
        manager.loadInstalledCustomEmojiSets { loadedSets = it }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(requestedStickerType is TdApi.StickerTypeCustomEmoji)
        assertEquals(2, loadedSets?.size)
        assertEquals("Pack One", loadedSets!![0].title)
        assertTrue(loadedSets!![0].isCustomEmoji)
        assertEquals(50001L, loadedSets!![0].stickers[0].customEmojiId)
        assertEquals("Pack Two", loadedSets!![1].title)
        assertEquals(50002L, loadedSets!![1].stickers[0].customEmojiId)
    }
}
