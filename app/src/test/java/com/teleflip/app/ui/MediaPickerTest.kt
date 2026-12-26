package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.tabs.TabLayout
import com.teleflip.app.R
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MediaPickerTest {
    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun testMediaPickerNewInstance() {
        val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
        assertNotNull(dialog)
        assertEquals(1001L, dialog.arguments?.getLong("arg_chat_id"))
    }

    @Test
    fun testStickerSetModelData() {
        val stickers =
            listOf(
                StickerItem(fileId = 1, emoji = "👍", filePath = "/path/to/sticker1.png", setName = "Emojis"),
                StickerItem(fileId = 2, emoji = "❤️", filePath = null, setName = "Emojis"),
            )
        val pack = StickerSetModel(id = 10L, title = "Emojis", stickers = stickers)

        assertEquals(10L, pack.id)
        assertEquals("Emojis", pack.title)
        assertEquals(2, pack.stickers.size)
        assertEquals("/path/to/sticker1.png", pack.stickers[0].filePath)
    }

    @Test
    fun testSavedGifItemWithQueryId() {
        val item =
            SavedGifItem(
                fileId = 100,
                filePath = "/path/to/gif.mp4",
                durationSeconds = 3,
                caption = "Funny cat",
                queryId = 55555L,
                resultId = "cat_01",
            )

        assertEquals(100, item.fileId)
        assertEquals("/path/to/gif.mp4", item.filePath)
        assertEquals(3, item.durationSeconds)
        assertEquals("Funny cat", item.caption)
        assertEquals(55555L, item.queryId)
        assertEquals("cat_01", item.resultId)
    }

    private class MediaPickerRpcCounters {
        var savedGifsRpcCount: Int = 0
        var inlineSearchRpcCount: Int = 0
    }

    private class AdapterChangeRecorder : RecyclerView.AdapterDataObserver() {
        var fullReloads: Int = 0
        val changedRows = mutableListOf<Int>()

        override fun onChanged() {
            fullReloads++
        }

        override fun onItemRangeChanged(
            positionStart: Int,
            itemCount: Int,
        ) {
            for (i in positionStart until positionStart + itemCount) {
                changedRows.add(i)
            }
        }
    }

    private fun completedUpdateFile(
        fileId: Int,
        path: String,
    ): TdApi.UpdateFile =
        TdApi.UpdateFile(
            TdApi.File().apply {
                id = fileId
                local =
                    TdApi.LocalFile().apply {
                        isDownloadingCompleted = true
                        this.path = path
                    }
            },
        )

    private fun uncachedSticker(
        fileId: Int,
        emoji: String,
    ): TdApi.Sticker =
        TdApi.Sticker().apply {
            this.emoji = emoji
            sticker =
                TdApi.File().apply {
                    id = fileId
                    local = TdApi.LocalFile().apply { path = "" }
                }
        }

    private fun uncachedAnimation(
        fileId: Int,
        duration: Int,
        fileName: String,
    ): TdApi.Animation =
        TdApi.Animation().apply {
            this.duration = duration
            this.fileName = fileName
            animation =
                TdApi.File().apply {
                    id = fileId
                    local = TdApi.LocalFile().apply { path = "" }
                }
        }

    private fun sampleStickerSet(): TdApi.StickerSet =
        TdApi.StickerSet().apply {
            id = 10L
            title = "Pack A"
            stickers = arrayOf(uncachedSticker(701, "🔥"), uncachedSticker(702, "🎉"))
        }

    private fun sampleAnimations(): TdApi.Animations =
        TdApi.Animations().apply {
            animations = arrayOf(uncachedAnimation(801, 2, "gif1.mp4"), uncachedAnimation(802, 3, "gif2.mp4"))
        }

    private fun stubMediaPickerClient(client: Client): MediaPickerRpcCounters {
        val counters = MediaPickerRpcCounters()
        val installedSets = TdApi.StickerSets().apply { sets = arrayOf(TdApi.StickerSetInfo().apply { id = 10L }) }
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(installedSets)
                is TdApi.GetStickerSet -> handler?.onResult(sampleStickerSet())
                is TdApi.GetSavedAnimations -> {
                    counters.savedGifsRpcCount++
                    handler?.onResult(sampleAnimations())
                }
                is TdApi.GetInlineQueryResults -> counters.inlineSearchRpcCount++
            }
            null
        }.`when`(client).send(any(), any())
        return counters
    }

    @Test
    fun testStickerTabFileUpdateFiltersUnrelatedAndUpdatesRowInPlace() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        stubMediaPickerClient(client)

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_stickers_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = dialog.requireView().findViewById<RecyclerView>(R.id.rv_media_grid)
            val stickerAdapter = rv.adapter as MediaPickerBottomSheetDialog.StickerGridAdapter
            val recorder = AdapterChangeRecorder()
            stickerAdapter.registerAdapterDataObserver(recorder)

            manager.onResult(completedUpdateFile(9999, "/tmp/unrelated.jpg"))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertSame(stickerAdapter, rv.adapter)
            assertEquals(0, recorder.fullReloads)
            assertTrue(recorder.changedRows.isEmpty())

            manager.onResult(completedUpdateFile(702, "/tmp/sticker_702.webp"))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertSame(stickerAdapter, rv.adapter)
            assertEquals(0, recorder.fullReloads)
            assertEquals(listOf(1), recorder.changedRows)

            val holder = stickerAdapter.onCreateViewHolder(rv, 0)
            holder.ivSticker.setImageDrawable(
                BitmapDrawable(activity.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)),
            )
            stickerAdapter.onViewRecycled(holder)
            assertNull("StickerGridAdapter.onViewRecycled must clear drawable", holder.ivSticker.drawable)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("onDestroyView must clear rvMediaGrid.adapter", rv.adapter)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testGifTabFileUpdateTriggersZeroExtraRpcsAndUpdatesRowInPlace() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val counters = stubMediaPickerClient(client)

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_gifs_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val tabLayout = dialog.requireView().findViewById<TabLayout>(R.id.tab_layout_media)
            tabLayout.getTabAt(1)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, counters.savedGifsRpcCount)
            assertEquals(0, counters.inlineSearchRpcCount)

            val rv = dialog.requireView().findViewById<RecyclerView>(R.id.rv_media_grid)
            val gifAdapter = rv.adapter as MediaPickerBottomSheetDialog.GifGridAdapter
            val recorder = AdapterChangeRecorder()
            gifAdapter.registerAdapterDataObserver(recorder)

            manager.onResult(completedUpdateFile(8888, "/tmp/unrelated2.mp4"))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, counters.savedGifsRpcCount)
            assertEquals(0, counters.inlineSearchRpcCount)
            assertSame(gifAdapter, rv.adapter)
            assertEquals(0, recorder.fullReloads)
            assertTrue(recorder.changedRows.isEmpty())

            manager.onResult(completedUpdateFile(801, "/tmp/gif_801.mp4"))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, counters.savedGifsRpcCount)
            assertEquals(0, counters.inlineSearchRpcCount)
            assertSame(gifAdapter, rv.adapter)
            assertEquals(0, recorder.fullReloads)
            assertEquals(listOf(0), recorder.changedRows)

            val holder = gifAdapter.onCreateViewHolder(rv, 0)
            holder.ivGif.setImageDrawable(
                BitmapDrawable(activity.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)),
            )
            gifAdapter.onViewRecycled(holder)
            assertNull("GifGridAdapter.onViewRecycled must clear drawable", holder.ivGif.drawable)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("onDestroyView must clear rvMediaGrid.adapter", rv.adapter)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testEmojiTabShowsSearchPackTabsSoftkeysAndInsertsWithoutSending() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RecentEmojiStore(app).clear()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val sendMessageCount = mutableListOf<TdApi.SendMessage>()
        val cancelDownloadIds = mutableListOf<Int>()
        val customSet =
            TdApi.StickerSet().apply {
                id = 55L
                title = "Sparkles"
                name = "Sparkles"
                stickerType = TdApi.StickerTypeCustomEmoji()
                isInstalled = true
                stickers =
                    arrayOf(
                        TdApi.Sticker().apply {
                            emoji = "✨"
                            fullType = TdApi.StickerFullTypeCustomEmoji(99001L, false)
                            sticker =
                                TdApi.File().apply {
                                    id = 910
                                    local = TdApi.LocalFile().apply { path = "" }
                                }
                        },
                    )
            }
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> {
                    val sets =
                        if (query.stickerType is TdApi.StickerTypeCustomEmoji) {
                            arrayOf(TdApi.StickerSetInfo().apply { id = 55L })
                        } else {
                            emptyArray()
                        }
                    handler?.onResult(TdApi.StickerSets().apply { this.sets = sets })
                }
                is TdApi.GetStickerSet -> handler?.onResult(customSet)
                is TdApi.SendMessage -> sendMessageCount.add(query)
                is TdApi.CancelDownloadFile -> cancelDownloadIds.add(query.fileId)
            }
            null
        }.`when`(client).send(any(), any())

        val insertedUnicode = mutableListOf<String>()
        val insertedCustom = mutableListOf<StickerItem>()

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog =
                MediaPickerBottomSheetDialog.newInstance(
                    chatId = 1001L,
                    initialTab = MediaPickerBottomSheetDialog.TAB_EMOJIS,
                    onInsertEmoji = { insertedUnicode.add(it) },
                    onInsertCustomEmoji = { insertedCustom.add(it) },
                )
            dialog.show(activity.supportFragmentManager, "media_picker_emoji_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val packTabs = root.findViewById<TabLayout>(R.id.tab_layout_sticker_packs)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)

            assertEquals(View.VISIBLE, etSearch.visibility)
            assertEquals("Search emojis...", etSearch.hint.toString())
            assertEquals(View.VISIBLE, packTabs.visibility)
            assertEquals("Packs", root.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
            assertEquals("Insert", root.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
            assertEquals("Back", root.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

            // Tabs: Recent + 5 Unicode categories + 1 installed custom emoji pack = 7
            assertEquals(7, packTabs.tabCount)
            assertEquals("Sparkles", packTabs.getTabAt(6)?.text.toString())

            // Select custom emoji pack tab, bind item (triggers thumbnail download), then click to insert
            packTabs.getTabAt(6)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val emojiAdapter = rv.adapter as EmojiGridAdapter
            assertEquals(1, emojiAdapter.itemCount)
            val holder = emojiAdapter.onCreateViewHolder(rv, 0)
            emojiAdapter.onBindViewHolder(holder, 0)
            holder.itemView.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, insertedCustom.size)
            assertEquals(99001L, insertedCustom[0].customEmojiId)
            assertTrue("Emoji picker must insert into composer, not send immediately", sendMessageCount.isEmpty())
            assertTrue("Pending custom emoji thumbnail download must cancel on dismiss", 910 in cancelDownloadIds)
            assertEquals(1, RecentEmojiStore(app).loadRecent().size)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testEmojiTabDebouncedSearchDropsStaleResponses() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RecentEmojiStore(app).clear()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val pendingSearchCallbacks = mutableListOf<Pair<String, Client.ResultHandler>>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(TdApi.StickerSets().apply { sets = emptyArray() })
                is TdApi.SearchEmojis -> if (handler != null) pendingSearchCallbacks.add(query.text to handler)
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog =
                MediaPickerBottomSheetDialog.newInstance(
                    chatId = 1001L,
                    initialTab = MediaPickerBottomSheetDialog.TAB_EMOJIS,
                    onInsertEmoji = {},
                    onInsertCustomEmoji = {},
                )
            dialog.show(activity.supportFragmentManager, "media_picker_emoji_search_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)

            // Typing first query does not fire immediately (debounced >= 300ms)
            etSearch.setText("fir")
            assertEquals(0, pendingSearchCallbacks.size)

            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            assertEquals(1, pendingSearchCallbacks.size)
            assertEquals("fir", pendingSearchCallbacks[0].first)

            // Typing second query before first returns invalidates first response
            etSearch.setText("heart")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            assertEquals(2, pendingSearchCallbacks.size)
            assertEquals("heart", pendingSearchCallbacks[1].first)

            // Deliver newer response first, then stale older response
            pendingSearchCallbacks[1].second.onResult(
                TdApi.EmojiKeywords(arrayOf(TdApi.EmojiKeyword("❤️", "heart"))),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val adapterAfterSecond = rv.adapter as EmojiGridAdapter
            assertEquals(1, adapterAfterSecond.itemCount)

            pendingSearchCallbacks[0].second.onResult(
                TdApi.EmojiKeywords(
                    arrayOf(
                        TdApi.EmojiKeyword("🔥", "fire"),
                        TdApi.EmojiKeyword("🚒", "fire engine"),
                    ),
                ),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, (rv.adapter as EmojiGridAdapter).itemCount)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
