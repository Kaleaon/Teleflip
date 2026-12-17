package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class GifStickerPickerLazyDownloadTest {
    private lateinit var context: Application
    private lateinit var telegramManager: TelegramManager
    private lateinit var client: Client
    private val testChat = ChatModel(1001L, "Alice", "Hello", "10:00", 0, ChatType.DIRECT, "A")

    @Before
    fun setUp() {
        context =
            ApplicationProvider.getApplicationContext<Application>().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        telegramManager = TelegramManager(context)
        client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
    }

    private fun layoutPicker(dialog: GifStickerPickerDialog): RecyclerView {
        val rootView = dialog.findViewById<View>(R.id.layout_picker_dialog_root)
        assertNotNull(rootView)
        val dm = context.resources.displayMetrics
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY),
        )
        rootView.layout(0, 0, dm.widthPixels, dm.heightPixels)
        return dialog.findViewById(R.id.rv_picker_grid)
    }

    private fun uncachedSticker(
        fileId: Int,
        emoji: String = "🔥",
    ): TdApi.Sticker =
        TdApi.Sticker().apply {
            this.emoji = emoji
            this.sticker =
                TdApi.File().apply {
                    this.id = fileId
                    this.local =
                        TdApi.LocalFile().apply {
                            this.path = ""
                            this.isDownloadingCompleted = false
                            this.isDownloadingActive = false
                            this.canBeDownloaded = true
                        }
                }
        }

    private fun uncachedAnimation(
        fileId: Int,
        caption: String,
    ): TdApi.Animation =
        TdApi.Animation().apply {
            this.duration = 2
            this.fileName = caption
            this.animation =
                TdApi.File().apply {
                    this.id = fileId
                    this.local =
                        TdApi.LocalFile().apply {
                            this.path = ""
                            this.isDownloadingCompleted = false
                            this.isDownloadingActive = false
                            this.canBeDownloaded = true
                        }
                }
        }

    private class PickerMockClientHarness(
        val downloadIds: MutableList<Int> = mutableListOf(),
        val cancelIds: MutableList<Int> = mutableListOf(),
    ) {
        var installedSetsRequests: Int = 0
        var savedStickersRequests: Int = 0
        var savedGifsRequests: Int = 0
    }

    private fun stubMultiPackClient(
        packCount: Int,
        stickersPerPack: Int,
        savedGifCount: Int,
    ): PickerMockClientHarness {
        val harness = PickerMockClientHarness()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetSavedAnimations -> {
                    harness.savedGifsRequests++
                    handler?.onResult(
                        TdApi.Animations().apply {
                            animations = Array(savedGifCount) { idx -> uncachedAnimation(1000 + idx, "GIF $idx") }
                        },
                    )
                }
                is TdApi.GetFavoriteStickers -> {
                    harness.savedStickersRequests++
                    handler?.onResult(TdApi.Stickers().apply { stickers = emptyArray() })
                }
                is TdApi.GetInstalledStickerSets -> {
                    harness.installedSetsRequests++
                    handler?.onResult(
                        TdApi.StickerSets().apply {
                            sets = Array(packCount) { p -> TdApi.StickerSetInfo().apply { id = (p + 1).toLong() } }
                        },
                    )
                }
                is TdApi.GetStickerSet -> {
                    val p = query.setId.toInt()
                    handler?.onResult(
                        TdApi.StickerSet().apply {
                            id = query.setId
                            title = "Pack $p"
                            stickers = Array(stickersPerPack) { idx -> uncachedSticker(2000 + p * 100 + idx) }
                        },
                    )
                }
                is TdApi.DownloadFile -> harness.downloadIds.add(query.fileId)
                is TdApi.CancelDownloadFile -> harness.cancelIds.add(query.fileId)
            }
            null
        }.`when`(client).send(any(), any())
        return harness
    }

    @Test
    fun openingPicker_loadsOnlyActiveMediaTypeAndCapsDownloadsToVisiblePlusLookahead() {
        val packCount = 3
        val stickersPerPack = 20
        val savedGifCount = 30
        val harness = stubMultiPackClient(packCount, stickersPerPack, savedGifCount)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Only GIF remote loader ran; sticker loaders stay deferred
        assertEquals(1, harness.savedGifsRequests)
        assertEquals(0, harness.savedStickersRequests)
        assertEquals(0, harness.installedSetsRequests)

        val visibleBoundCount = rv.childCount
        assertTrue("Expected bound visible children", visibleBoundCount > 0)
        assertTrue(
            "Downloads (${harness.downloadIds.size}) must be capped to visible ($visibleBoundCount) + 1 lookahead row (3)",
            harness.downloadIds.size <= visibleBoundCount + 3,
        )
        assertTrue(
            "Downloads (${harness.downloadIds.size}) must be strictly less than all $savedGifCount saved GIFs + ${packCount * stickersPerPack} stickers",
            harness.downloadIds.size < savedGifCount,
        )
        assertTrue("All initial downloads must belong to active Saved GIFs pack", harness.downloadIds.all { it in 1000 until 1030 })
        println(
            "PICKER_DOWNLOAD_METRIC: before_eager=${packCount * stickersPerPack + savedGifCount}, " +
                "after_lazy=${harness.downloadIds.size}, visible_bound=$visibleBoundCount",
        )

        // recordPending = false: SharedPreferences must not persist picker thumbnail IDs
        val pendingPrefs =
            context
                .getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
                .getStringSet("pending_download_file_ids", emptySet())
        assertTrue("Picker thumbnails must not be recorded in pending_download_file_ids", pendingPrefs.isNullOrEmpty())

        val initialGifDownloads = harness.downloadIds.toSet()

        // Navigate: Saved GIFs (0) -> Reaction GIFs (1) -> Saved Stickers (2) -> Pack 1 (3)
        dialog.nextPack()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Switching away from Saved GIFs must cancel its in-flight downloads", harness.cancelIds.containsAll(initialGifDownloads))

        dialog.nextPack()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, harness.savedStickersRequests)
        assertEquals(1, harness.installedSetsRequests)

        harness.downloadIds.clear()
        dialog.nextPack() // Pack 1 (first installed pack)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val packRv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val packVisibleCount = packRv.childCount
        assertTrue(packVisibleCount > 0)
        assertTrue(
            "Active pack downloads (${harness.downloadIds.size}) must be capped to visible ($packVisibleCount) + 3",
            harness.downloadIds.size <= packVisibleCount + 3,
        )
        assertTrue("Zero downloads for inactive packs 2 and 3", harness.downloadIds.all { it in 2100 until 2120 })

        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun packSwitchSearchReplacementAndOnStop_cancelPickerDownloadsButPreserveExternalDownloads() {
        val downloadIds = mutableListOf<Int>()
        val cancelIds = mutableListOf<Int>()

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetSavedAnimations -> {
                    val anims =
                        TdApi.Animations().apply {
                            animations =
                                arrayOf(
                                    uncachedAnimation(3001, "Externally Pending"),
                                    uncachedAnimation(3002, "Picker Owned A"),
                                    uncachedAnimation(3003, "Picker Owned B"),
                                )
                        }
                    handler?.onResult(anims)
                }
                is TdApi.SearchStickers -> {
                    val stickers =
                        TdApi.Stickers().apply {
                            stickers =
                                arrayOf(
                                    uncachedSticker(4001, "🐱"),
                                    uncachedSticker(4002, "🐶"),
                                )
                        }
                    handler?.onResult(stickers)
                }
                is TdApi.DownloadFile -> downloadIds.add(query.fileId)
                is TdApi.CancelDownloadFile -> cancelIds.add(query.fileId)
            }
            null
        }.`when`(client).send(any(), any())

        // Explicitly request 3001 outside the picker (e.g. download manager)
        telegramManager.downloadFilePriority(3001)
        downloadIds.clear()

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Picker requests 3002 and 3003, skips already-pending 3001
        assertEquals(setOf(3002, 3003), downloadIds.toSet())

        // Search replacement cancels 3002 and 3003, never 3001
        dialog.performSearch("pets", isGif = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(3002 in cancelIds)
        assertTrue(3003 in cancelIds)
        assertFalse("Must never cancel externally requested download 3001", 3001 in cancelIds)

        // Dismiss (onStop) cancels search sticker downloads 4001 and 4002
        cancelIds.clear()
        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(4001 in cancelIds)
        assertTrue(4002 in cancelIds)
        assertFalse(3001 in cancelIds)
    }

    @Test
    fun lateLoaderCallbacksAfterDismissal_doNotModifyUiState() {
        val pendingCallbacks = mutableListOf<() -> Unit>()
        val downloadIds = mutableListOf<Int>()

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.GetSavedAnimations -> {
                    pendingCallbacks.add {
                        handler?.onResult(
                            TdApi.Animations().apply {
                                animations = arrayOf(uncachedAnimation(5001, "Late GIF"))
                            },
                        )
                    }
                }
                is TdApi.DownloadFile -> downloadIds.add(query.fileId)
            }
            null
        }.`when`(client).send(any(), any())

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, pendingCallbacks.size)
        assertTrue(dialog.currentPack?.items?.isEmpty() == true)

        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Deliver late callback after dismiss
        pendingCallbacks.forEach { it() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Late callback after dismiss must not populate pack items", dialog.currentPack?.items?.isEmpty() == true)
        assertTrue("Late callback after dismiss must not issue downloads", downloadIds.isEmpty())
    }

    @Test
    fun fileUpdateListener_ignoresUnrelatedFilesAndUpdatesMatchingTileInPlace() {
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.GetSavedAnimations) {
                handler?.onResult(
                    TdApi.Animations().apply {
                        animations =
                            arrayOf(
                                uncachedAnimation(6001, "First GIF"),
                                uncachedAnimation(6002, "Second GIF"),
                            )
                    },
                )
            }
            null
        }.`when`(client).send(any(), any())

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val adapter = rv.adapter
        assertNotNull(adapter)

        var fullReloads = 0
        val changedPositions = mutableListOf<Int>()
        adapter!!.registerAdapterDataObserver(
            object : RecyclerView.AdapterDataObserver() {
                override fun onChanged() {
                    fullReloads++
                }

                override fun onItemRangeChanged(
                    positionStart: Int,
                    itemCount: Int,
                ) {
                    for (i in positionStart until positionStart + itemCount) {
                        changedPositions.add(i)
                    }
                }
            },
        )

        // Unrelated chat download completion
        telegramManager.onResult(
            TdApi.UpdateFile(
                TdApi.File().apply {
                    id = 99999
                    local =
                        TdApi.LocalFile().apply {
                            isDownloadingCompleted = true
                            path = "/tmp/unrelated_chat_photo.jpg"
                        }
                },
            ),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, fullReloads)
        assertTrue("Unrelated file update must not notify adapter", changedPositions.isEmpty())

        // Matching file completion for index 1 (fileId = 6002)
        telegramManager.onResult(
            TdApi.UpdateFile(
                TdApi.File().apply {
                    id = 6002
                    local =
                        TdApi.LocalFile().apply {
                            isDownloadingCompleted = true
                            path = "/tmp/second_gif.mp4"
                        }
                },
            ),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Matching file update must not trigger full rebuild", 0, fullReloads)
        assertEquals(listOf(1), changedPositions)
        assertEquals("/tmp/second_gif.mp4", dialog.currentPack?.items?.get(1)?.filePath)

        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
}
