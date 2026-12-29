package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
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
import org.junit.Assert.assertFalse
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

    private fun inlineAnimationResult(
        id: String,
        title: String,
        fileId: Int,
    ): TdApi.InlineQueryResultAnimation =
        TdApi.InlineQueryResultAnimation().apply {
            this.id = id
            this.title = title
            animation = uncachedAnimation(fileId, duration = 2, fileName = "$id.mp4")
        }

    private fun layoutAtViewport(
        view: View,
        width: Int,
        height: Int,
    ) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @Test
    fun testZeroResultGifSearchShowsEmptyMessageAndRecoveryButtonInsteadOfFallback() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val gifBotChat =
            TdApi.Chat().apply {
                id = 999L
                type = TdApi.ChatTypePrivate(999L)
            }
        val inlineHandlers = mutableMapOf<String, Client.ResultHandler?>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(TdApi.StickerSets().apply { sets = emptyArray() })
                is TdApi.GetSavedAnimations -> handler?.onResult(sampleAnimations())
                is TdApi.SearchPublicChat -> handler?.onResult(gifBotChat)
                is TdApi.GetInlineQueryResults -> inlineHandlers[query.query] = handler
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_zero_gif_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val tabLayout = root.findViewById<TabLayout>(R.id.tab_layout_media)
            tabLayout.getTabAt(1)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)
            val pb = root.findViewById<ProgressBar>(R.id.pb_media_loading)
            val tvEmpty = root.findViewById<TextView>(R.id.tv_empty_state)
            val btnShowSaved = root.findViewById<Button>(R.id.btn_show_saved_gifs)

            assertNotNull("Saved GIFs should initially populate the grid", rv.adapter)
            assertEquals(View.GONE, btnShowSaved.visibility)

            etSearch.setText("flipphone")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)

            assertEquals(View.VISIBLE, pb.visibility)
            assertTrue("Expected inline query for flipphone", inlineHandlers.containsKey("flipphone"))

            inlineHandlers["flipphone"]?.onResult(
                TdApi.InlineQueryResults().apply {
                    inlineQueryId = 77L
                    results = emptyArray()
                },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(View.GONE, pb.visibility)
            assertNull("Zero-result search must clear rvMediaGrid instead of showing fallback", rv.adapter)
            assertEquals(View.VISIBLE, tvEmpty.visibility)
            assertEquals("No GIFs found for \"flipphone\"", tvEmpty.text.toString())
            assertEquals(View.VISIBLE, btnShowSaved.visibility)
            assertTrue("Recovery button must be D-pad focusable", btnShowSaved.isFocusable)

            layoutAtViewport(root, 240, 320)
            assertTrue(btnShowSaved.width > 0 && btnShowSaved.height > 0)
            layoutAtViewport(root, 320, 480)
            assertTrue(btnShowSaved.width > 0 && btnShowSaved.height > 0)

            // Clicking "Show saved GIFs" clears the search and restores saved GIFs
            btnShowSaved.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals("", etSearch.text.toString())
            assertEquals(View.GONE, tvEmpty.visibility)
            assertEquals(View.GONE, btnShowSaved.visibility)
            assertNotNull("Saved GIFs grid should be restored", rv.adapter)
            assertEquals(2, rv.adapter?.itemCount)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testStaleOutOfOrderInlineGifCallbacksAreIgnored() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val gifBotChat =
            TdApi.Chat().apply {
                id = 999L
                type = TdApi.ChatTypePrivate(999L)
            }
        val inlineHandlers = mutableMapOf<String, Client.ResultHandler?>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(TdApi.StickerSets().apply { sets = emptyArray() })
                is TdApi.GetSavedAnimations -> handler?.onResult(sampleAnimations())
                is TdApi.SearchPublicChat -> handler?.onResult(gifBotChat)
                is TdApi.GetInlineQueryResults -> inlineHandlers[query.query] = handler
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_stale_gif_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            root.findViewById<TabLayout>(R.id.tab_layout_media).getTabAt(1)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)
            val tvEmpty = root.findViewById<TextView>(R.id.tv_empty_state)
            val btnShowSaved = root.findViewById<Button>(R.id.btn_show_saved_gifs)

            // First query ("cats") dispatched, stays in flight
            etSearch.setText("cats")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            val catsHandler = inlineHandlers["cats"]
            assertNotNull(catsHandler)

            // Second query ("dogs") supersedes "cats"
            etSearch.setText("dogs")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            val dogsHandler = inlineHandlers["dogs"]
            assertNotNull(dogsHandler)

            // "dogs" returns empty first
            dogsHandler?.onResult(
                TdApi.InlineQueryResults().apply {
                    inlineQueryId = 200L
                    results = emptyArray()
                },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("No GIFs found for \"dogs\"", tvEmpty.text.toString())
            assertEquals(View.VISIBLE, btnShowSaved.visibility)
            assertNull(rv.adapter)

            // Late "cats" response arrives with 1 result -> MUST BE IGNORED
            catsHandler?.onResult(
                TdApi.InlineQueryResults().apply {
                    inlineQueryId = 100L
                    results = arrayOf(inlineAnimationResult("cat_1", "Cat GIF", 901))
                },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("Stale response must not overwrite newer zero-result state", rv.adapter)
            assertEquals("No GIFs found for \"dogs\"", tvEmpty.text.toString())
            assertEquals(View.VISIBLE, btnShowSaved.visibility)

            // Clearing search invalidates in-flight queries too
            etSearch.setText("birds")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            val birdsHandler = inlineHandlers["birds"]
            assertNotNull(birdsHandler)

            etSearch.setText("")
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(2, rv.adapter?.itemCount)

            birdsHandler?.onResult(
                TdApi.InlineQueryResults().apply {
                    inlineQueryId = 300L
                    results = emptyArray()
                },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Cleared search must stay on saved GIFs even if late empty callback arrives", 2, rv.adapter?.itemCount)
            assertEquals(View.GONE, tvEmpty.visibility)
            assertEquals(View.GONE, btnShowSaved.visibility)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testBlankSearchWithZeroSavedGifsPreservesReactionFallback() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(TdApi.StickerSets().apply { sets = emptyArray() })
                is TdApi.GetSavedAnimations -> handler?.onResult(TdApi.Animations().apply { animations = emptyArray() })
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_blank_fallback_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            root.findViewById<TabLayout>(R.id.tab_layout_media).getTabAt(1)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)
            val tvEmpty = root.findViewById<TextView>(R.id.tv_empty_state)
            val btnShowSaved = root.findViewById<Button>(R.id.btn_show_saved_gifs)

            assertNotNull("Blank search with zero saved GIFs should still show reaction fallback", rv.adapter)
            assertEquals(8, rv.adapter?.itemCount)
            assertEquals(View.GONE, tvEmpty.visibility)
            assertEquals(View.GONE, btnShowSaved.visibility)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MediaPickerKeypadAndLayoutTest {
    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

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

    private fun stubMediaPickerClient(client: Client) {
        val installedSets = TdApi.StickerSets().apply { sets = arrayOf(TdApi.StickerSetInfo().apply { id = 10L }) }
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(installedSets)
                is TdApi.GetStickerSet -> handler?.onResult(sampleStickerSet())
                is TdApi.GetSavedAnimations -> handler?.onResult(sampleAnimations())
            }
            null
        }.`when`(client).send(any(), any())
    }

    private fun layoutAtViewport(
        view: View,
        width: Int,
        height: Int,
    ) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @Test
    fun testCenterKeyPassesThroughForNonGridControlsWithoutSendingItemZero() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val sentMessages = mutableListOf<TdApi.SendMessage>()
        val gifBotChat =
            TdApi.Chat().apply {
                id = 999L
                type = TdApi.ChatTypePrivate(999L)
            }
        val inlineHandlers = mutableMapOf<String, Client.ResultHandler?>()
        val installedSets = TdApi.StickerSets().apply { sets = arrayOf(TdApi.StickerSetInfo().apply { id = 10L }) }
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(installedSets)
                is TdApi.GetStickerSet -> handler?.onResult(sampleStickerSet())
                is TdApi.GetSavedAnimations -> handler?.onResult(sampleAnimations())
                is TdApi.SearchPublicChat -> handler?.onResult(gifBotChat)
                is TdApi.GetInlineQueryResults -> inlineHandlers[query.query] = handler
                is TdApi.SendMessage -> sentMessages.add(query)
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_center_passthrough_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            layoutAtViewport(root, 240, 320)

            val mainTabs = root.findViewById<TabLayout>(R.id.tab_layout_media)
            val packTabs = root.findViewById<TabLayout>(R.id.tab_layout_sticker_packs)

            // Focus main tab and press Center -> must not send sticker 0
            val tabView = mainTabs.getTabAt(0)?.view
            assertNotNull(tabView)
            tabView?.requestFocus()
            val realDialog = dialog.requireDialog()
            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Center on tab_layout_media must not send item 0", sentMessages.isEmpty())
            assertTrue("Dialog should remain open", realDialog.isShowing)

            // Focus secondary pack tab and press Center -> must not send sticker 0
            val packTabView = packTabs.getTabAt(0)?.view
            assertNotNull(packTabView)
            packTabView?.requestFocus()
            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Center on tab_layout_sticker_packs must not send item 0", sentMessages.isEmpty())
            assertTrue("Dialog should remain open", realDialog.isShowing)

            // Switch to GIFs tab, trigger empty search, focus btn_show_saved_gifs, press Center -> restores saved GIFs
            mainTabs.getTabAt(MediaPickerBottomSheetDialog.TAB_GIFS)?.select()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val btnShowSaved = root.findViewById<Button>(R.id.btn_show_saved_gifs)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)

            etSearch.setText("noresultgif")
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
            inlineHandlers["noresultgif"]?.onResult(
                TdApi.InlineQueryResults().apply {
                    inlineQueryId = 88L
                    results = emptyArray()
                },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.VISIBLE, btnShowSaved.visibility)
            btnShowSaved.requestFocus()
            assertTrue("Recovery button should hold focus", btnShowSaved.hasFocus())

            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Center on btn_show_saved_gifs must not send a message", sentMessages.isEmpty())
            assertEquals(View.GONE, btnShowSaved.visibility)
            assertEquals(2, rv.adapter?.itemCount)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testCenterKeyActivatesFocusedGridTile() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val sentMessages = mutableListOf<TdApi.SendMessage>()
        val installedSets = TdApi.StickerSets().apply { sets = arrayOf(TdApi.StickerSetInfo().apply { id = 10L }) }
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetInstalledStickerSets -> handler?.onResult(installedSets)
                is TdApi.GetStickerSet -> handler?.onResult(sampleStickerSet())
                is TdApi.SendMessage -> sentMessages.add(query)
            }
            null
        }.`when`(client).send(any(), any())

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog = MediaPickerBottomSheetDialog.newInstance(1001L)
            dialog.show(activity.supportFragmentManager, "media_picker_grid_center_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            layoutAtViewport(root, 240, 320)
            val rv = root.findViewById<RecyclerView>(R.id.rv_media_grid)
            val secondTile = rv.findViewHolderForAdapterPosition(1)?.itemView
            assertNotNull("Second sticker tile should be laid out", secondTile)
            secondTile?.requestFocus()
            assertTrue("Second sticker tile should be focused", secondTile?.hasFocus() == true)

            val realDialog = dialog.requireDialog()
            assertTrue(realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, sentMessages.size)
            val content = sentMessages[0].inputMessageContent as TdApi.InputMessageSticker
            val inputSticker = content.sticker as TdApi.InputSticker
            val inputFile = inputSticker.sticker as TdApi.InputFileId
            assertEquals(702, inputFile.id)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testSearchRightSoftkeyShowsClearDeletesSingleCharAndDismissesWhenEmpty() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        stubMediaPickerClient(client)

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog =
                MediaPickerBottomSheetDialog.newInstance(
                    chatId = 1001L,
                    initialTab = MediaPickerBottomSheetDialog.TAB_GIFS,
                )
            dialog.show(activity.supportFragmentManager, "media_picker_clear_softkey_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val tvRight = root.findViewById<TextView>(R.id.tv_softkey_right)
            val realDialog = dialog.requireDialog()

            assertEquals("Back", tvRight.text.toString())

            etSearch.requestFocus()
            etSearch.setText("hi")
            etSearch.setSelection(2)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Clear", tvRight.text.toString())

            // Right softkey deletes one character without dismissing
            assertTrue(realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("h", etSearch.text.toString())
            assertTrue(realDialog.isShowing)
            assertEquals("Clear", tvRight.text.toString())

            // Edge case: cursor at index 0 still deletes trailing char on Back instead of getting stuck
            etSearch.setSelection(0)
            assertTrue(realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("", etSearch.text.toString())
            assertTrue(realDialog.isShowing)
            assertEquals("Back", tvRight.text.toString())

            // Once empty, Right softkey dismisses the dialog
            assertTrue(realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(realDialog.isShowing)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testSearchRightSoftkeyRestoresBackAndDismissesWhenSearchUnfocused() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        stubMediaPickerClient(client)

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        try {
            val dialog =
                MediaPickerBottomSheetDialog.newInstance(
                    chatId = 1001L,
                    initialTab = MediaPickerBottomSheetDialog.TAB_GIFS,
                )
            dialog.show(activity.supportFragmentManager, "media_picker_unfocused_dismiss_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val etSearch = root.findViewById<EditText>(R.id.et_gif_search)
            val mainTabs = root.findViewById<TabLayout>(R.id.tab_layout_media)
            val tvRight = root.findViewById<TextView>(R.id.tv_softkey_right)
            val realDialog = dialog.requireDialog()

            etSearch.requestFocus()
            etSearch.setText("cat")
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Clear", tvRight.text.toString())

            mainTabs.getTabAt(1)?.view?.requestFocus()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Back", tvRight.text.toString())

            assertTrue(realDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(realDialog.isShowing)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testCompactViewportKeepsSoftkeyBarVisibleAcrossAllTabs() {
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
            dialog.show(activity.supportFragmentManager, "media_picker_compact_viewport_test")
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val root = dialog.requireView()
            val mainTabs = root.findViewById<TabLayout>(R.id.tab_layout_media)
            val softkeyBar = root.findViewById<View>(R.id.softkey_bar)

            val tabs =
                listOf(
                    MediaPickerBottomSheetDialog.TAB_STICKERS,
                    MediaPickerBottomSheetDialog.TAB_GIFS,
                    MediaPickerBottomSheetDialog.TAB_EMOJIS,
                )
            for (tab in tabs) {
                mainTabs.getTabAt(tab)?.select()
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                layoutAtViewport(root, 240, 320)
                assertEquals("Softkey bar should be visible on tab $tab", View.VISIBLE, softkeyBar.visibility)
                assertTrue("Softkey bar should have positive height on tab $tab", softkeyBar.height > 0)
                assertTrue(
                    "Softkey bar bottom (${softkeyBar.bottom}) must fit within 320px viewport on tab $tab",
                    softkeyBar.bottom <= 320,
                )
            }

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
