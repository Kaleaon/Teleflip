// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class StickerPackPreviewDialogTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var manager: TelegramManager
    private lateinit var client: Client
    private val testChat = ChatModel(1001L, "Alice", "Hello", "10:00", 0, ChatType.DIRECT, "A")

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get().apply { setTheme(R.style.Theme_TeleFlip) }
        manager = TelegramManager(activity)
        client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        TelegramManager.resetInstanceForTesting()
    }

    private fun key(code: Int) = KeyEvent(KeyEvent.ACTION_DOWN, code)

    @Test
    fun previewDialog_displaysMetadataTogglesInstallAndCancelsEphemeralDownloadsOnStop() {
        val downloadIds = mutableListOf<Int>()
        val cancelIds = mutableListOf<Int>()
        val changeRequests = mutableListOf<TdApi.ChangeStickerSet>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.DownloadFile -> downloadIds.add(query.fileId)
                is TdApi.CancelDownloadFile -> cancelIds.add(query.fileId)
                is TdApi.ChangeStickerSet -> {
                    changeRequests.add(query)
                    handler.onResult(TdApi.Ok())
                }
            }
            null
        }.`when`(client).send(any(), any())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val initialSet =
            StickerSetModel(
                id = 500L,
                title = "Retro Cats",
                name = "RetroCats",
                isInstalled = false,
                stickers =
                    listOf(
                        StickerItem(fileId = 801, emoji = "😺", filePath = null, setName = "Retro Cats"),
                        StickerItem(fileId = 802, emoji = "😹", filePath = null, setName = "Retro Cats"),
                    ),
            )

        val dialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = initialSet,
                telegramManager = manager,
                activeChat = testChat,
                onNotify = { msg, err -> notifications.add(msg to err) },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Sticker Pack • 2 stickers", dialog.findViewById<TextView>(R.id.tv_pack_meta)?.text)
        assertEquals("Retro Cats", dialog.findViewById<TextView>(R.id.tv_pack_title)?.text)
        assertEquals("Not installed", dialog.findViewById<TextView>(R.id.tv_pack_status)?.text)
        assertEquals("Install", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text)
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text)
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right)?.text)
        assertTrue("Uncached thumbnails should request ephemeral download", 801 in downloadIds)

        // LSK installs the pack in place
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, changeRequests.size)
        assertTrue(changeRequests[0].isInstalled)
        assertEquals("Installed", dialog.findViewById<TextView>(R.id.tv_pack_status)?.text)
        assertEquals("Uninstall", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text)

        // LSK while installed shows confirmation dialog before uninstalling
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(1, changeRequests.size)
        confirmDialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, changeRequests.size)
        assertFalse(changeRequests[1].isInstalled)
        assertEquals("Not installed", dialog.findViewById<TextView>(R.id.tv_pack_status)?.text)
        assertEquals("Install", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text)

        // Dismiss cancels pending ephemeral downloads
        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Pending ephemeral downloads must be cancelled onStop", 801 in cancelIds)
    }

    @Test
    fun featureMenus_interceptsValidAndInvalidStickerPackLinksWithoutExternalBrowser() {
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val browserUrls = mutableListOf<String>()
        var searchedSlug: String? = null

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (query is TdApi.SearchStickerSet) {
                searchedSlug = query.name
                if (query.name == "RetroCats") {
                    handler.onResult(
                        TdApi.StickerSet().apply {
                            id = 700L
                            title = "Retro Cats"
                            name = "RetroCats"
                            isInstalled = false
                            stickerType = TdApi.StickerTypeRegular()
                            stickers = emptyArray()
                        },
                    )
                } else {
                    handler.onResult(TdApi.Error(400, "STICKERSET_INVALID"))
                }
            }
            null
        }.`when`(client).send(any(), any())

        val featureMenus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = { browserUrls.add(it) },
            )

        featureMenus.openTelegramLink("https://t.me/addstickers/RetroCats")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("RetroCats", searchedSlug)
        val preview = ShadowDialog.getLatestDialog()
        assertTrue("Valid pack link should open StickerPackPreviewDialog", preview is StickerPackPreviewDialog)
        preview?.dismiss()

        // Invalid slug on t.me/addemoji shows error inside Teleflip without external browser
        featureMenus.openTelegramLink("t.me/addemoji/MissingPack")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(notifications.any { it.second && it.first.contains("not found", ignoreCase = true) })
        assertTrue(browserUrls.isEmpty())

        // Malformed tg://addstickers without set param also intercepted
        notifications.clear()
        featureMenus.openTelegramLink("tg://addstickers")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(notifications.any { it.second && it.first.contains("not found", ignoreCase = true) })
    }

    @Test
    fun messageOptions_showsViewStickerPackOnlyWhenStickerSetIdNonZero() {
        val featureMenus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
        val optionsDialogs =
            MessageOptionsDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
                featureMenus = featureMenus,
                reportStatsDialogs = mock(ReportStatsDialogs::class.java),
                voicePlayer = { mock(VoicePlayer::class.java) },
                hosts =
                    MessageOptionsHosts(
                        compose = mock(MessageComposeHost::class.java),
                        assist = mock(MessageAssistHost::class.java),
                        media = mock(MessageMediaHost::class.java),
                    ),
            )

        val stickerWithSet =
            MessageModel(
                id = 1L,
                chatId = testChat.id,
                senderName = "Alice",
                text = "🎨 [Sticker 😺]",
                time = "10:00",
                isOutbound = false,
                mediaType = MediaType.STICKER,
                stickerEmoji = "😺",
                stickerSetId = 999L,
            )
        optionsDialogs.showMessageOptionsMenu(stickerWithSet)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val menuWithSet = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptionTitles(menuWithSet).any { it.contains("View Sticker Pack") })
        menuWithSet.dismiss()

        val stickerWithoutSet = stickerWithSet.copy(id = 2L, stickerSetId = 0L)
        optionsDialogs.showMessageOptionsMenu(stickerWithoutSet)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val menuWithoutSet = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(extractOptionTitles(menuWithoutSet).any { it.contains("View Sticker Pack") })
        menuWithoutSet.dismiss()
    }

    @Test
    fun previewDialog_asyncThumbnailUpdatePreservesNonZeroFocusAndActionsTargetFocusedSticker() {
        val sampleFile = File(activity.cacheDir, "preview_thumb_803.png")
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        FileOutputStream(sampleFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        try {
            val savedFavoriteIds = mutableListOf<Int>()
            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler?>(1)
                if (query is TdApi.AddFavoriteSticker) {
                    val input = query.sticker as? TdApi.InputFileId
                    if (input != null) savedFavoriteIds.add(input.id)
                    handler?.onResult(TdApi.Ok())
                }
                null
            }.`when`(client).send(any(), any())

            val sentStickers = mutableListOf<StickerItem>()
            val initialSet =
                StickerSetModel(
                    id = 501L,
                    title = "Focus Pack",
                    name = "FocusPack",
                    isInstalled = false,
                    stickers =
                        listOf(
                            StickerItem(fileId = 801, emoji = "😺", filePath = null, setName = "Focus Pack"),
                            StickerItem(fileId = 802, emoji = "😹", filePath = null, setName = "Focus Pack"),
                            StickerItem(fileId = 803, emoji = "😻", filePath = null, setName = "Focus Pack"),
                        ),
                )

            val dialog =
                StickerPackPreviewDialog(
                    context = activity,
                    initialSet = initialSet,
                    telegramManager = manager,
                    activeChat = testChat,
                    onSendSticker = { sentStickers.add(it) },
                )
            dialog.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = layoutPreviewDialog(dialog, widthPx = 240, heightPx = 320)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("Preview grid must disable RecyclerView itemAnimator", rv.itemAnimator)

            val holderBefore = rv.findViewHolderForAdapterPosition(2)
            assertNotNull("Cell 2 ViewHolder should be bound", holderBefore)
            assertTrue(holderBefore!!.itemView.requestFocus())
            assertEquals(2, focusedAdapterPosition(rv))

            // Async thumbnail completes for the focused cell (index 2, fileId = 803)
            manager.onResult(
                TdApi.UpdateFile(
                    TdApi.File().apply {
                        id = 803
                        local =
                            TdApi.LocalFile().apply {
                                isDownloadingCompleted = true
                                path = sampleFile.absolutePath
                            }
                    },
                ),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            layoutPreviewDialog(dialog, widthPx = 240, heightPx = 320)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Focus must remain on cell 2 after thumbnail update", 2, focusedAdapterPosition(rv))
            assertSame(
                "Payload binding must reuse existing ViewHolder without swapping it",
                holderBefore,
                rv.findViewHolderForAdapterPosition(2),
            )

            // '*' saves the focused sticker (803), never index 0 (801)
            dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(803), savedFavoriteIds)

            // Center sends the focused sticker (803) with its downloaded filePath
            dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, sentStickers.size)
            assertEquals(803, sentStickers[0].fileId)
            assertEquals(sampleFile.absolutePath, sentStickers[0].filePath)
        } finally {
            sampleFile.delete()
        }
    }

    @Test
    fun previewDialog_unfocusedGridAndEmptyPackDoNotFallbackToIndexZero() {
        val savedFavoriteIds = mutableListOf<Int>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.AddFavoriteSticker) {
                val input = query.sticker as? TdApi.InputFileId
                if (input != null) savedFavoriteIds.add(input.id)
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(any(), any())

        val sentStickers = mutableListOf<StickerItem>()
        val nonEmptySet =
            StickerSetModel(
                id = 502L,
                title = "Unfocused Pack",
                name = "UnfocusedPack",
                isInstalled = false,
                stickers =
                    listOf(
                        StickerItem(fileId = 901, emoji = "😺", filePath = null, setName = "Unfocused Pack"),
                        StickerItem(fileId = 902, emoji = "😹", filePath = null, setName = "Unfocused Pack"),
                    ),
            )

        val dialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = nonEmptySet,
                telegramManager = manager,
                activeChat = testChat,
                onSendSticker = { sentStickers.add(it) },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Move focus to a non-grid view and clear tracked position to simulate an unfocused grid
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_pack_preview_grid)
        val titleView = dialog.findViewById<TextView>(R.id.tv_pack_title)
        assertNotNull(rv)
        assertNotNull(titleView)
        titleView.isFocusable = true
        titleView.isFocusableInTouchMode = true
        assertTrue(titleView.requestFocus())
        assertNull("Grid should not have a focused child when title view holds focus", rv.findFocus())

        val trackedField = StickerPackPreviewDialog::class.java.getDeclaredField("lastFocusedPosition")
        trackedField.isAccessible = true
        trackedField.setInt(dialog, RecyclerView.NO_POSITION)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("'*' must not fall back to index 0 when unfocused", savedFavoriteIds.isEmpty())
        assertTrue("Center must not fall back to index 0 when unfocused", sentStickers.isEmpty())
        assertTrue("Dialog should remain open when Center has no focused sticker", dialog.isShowing)

        // When a non-zero cell was tracked and focus temporarily leaves the grid, actions target the tracked cell, not 0
        val cell1 = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(cell1)
        assertTrue(cell1!!.itemView.requestFocus())
        assertEquals(1, focusedAdapterPosition(rv))
        assertTrue(titleView.requestFocus())
        assertNull(rv.findFocus())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(902), savedFavoriteIds)
        savedFavoriteIds.clear()
        dialog.dismiss()

        // Empty pack keeps Center softkey blank and ignores Center / '*'
        val emptySet =
            StickerSetModel(
                id = 503L,
                title = "Empty Pack",
                name = "EmptyPack",
                isInstalled = false,
                stickers = emptyList(),
            )
        val emptyDialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = emptySet,
                telegramManager = manager,
                activeChat = testChat,
                onSendSticker = { sentStickers.add(it) },
            )
        emptyDialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("", emptyDialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        emptyDialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        emptyDialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(savedFavoriteIds.isEmpty())
        assertTrue(sentStickers.isEmpty())
        emptyDialog.dismiss()
    }

    @Test
    fun previewDialog_restoresTrackedGridFocusAfterUninstallConfirmationDismisses() {
        val initialSet =
            StickerSetModel(
                id = 504L,
                title = "Installed Cats",
                name = "InstalledCats",
                isInstalled = true,
                stickers =
                    listOf(
                        StickerItem(fileId = 811, emoji = "😺", filePath = null, setName = "Installed Cats"),
                        StickerItem(fileId = 812, emoji = "😹", filePath = null, setName = "Installed Cats"),
                        StickerItem(fileId = 813, emoji = "😻", filePath = null, setName = "Installed Cats"),
                    ),
            )
        val dialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = initialSet,
                telegramManager = manager,
                activeChat = testChat,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPreviewDialog(dialog, widthPx = 240, heightPx = 320)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val cell2 = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(cell2)
        assertTrue(cell2!!.itemView.requestFocus())
        assertEquals(2, focusedAdapterPosition(rv))

        // Open uninstall confirmation dialog and simulate losing grid focus while confirmation is active
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        cell2.itemView.clearFocus()

        // Cancel confirmation dialog; focus must return to cell 2
        confirmDialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_1))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "Focus should restore to last tracked cell 2 after confirmation closes",
            2,
            focusedAdapterPosition(rv),
        )
        dialog.dismiss()
    }

    @Test
    fun previewDialog_softkeyBarHasZeroHorizontalRootInsetAndDividerAboveIt() {
        val initialSet =
            StickerSetModel(
                id = 505L,
                title = "Retro Cats",
                name = "RetroCats",
                isInstalled = false,
                stickers =
                    listOf(
                        StickerItem(fileId = 821, emoji = "😺", filePath = null, setName = "Retro Cats"),
                        StickerItem(fileId = 822, emoji = "😹", filePath = null, setName = "Retro Cats"),
                        StickerItem(fileId = 823, emoji = "😻", filePath = null, setName = "Retro Cats"),
                    ),
            )
        val dialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = initialSet,
                telegramManager = manager,
                activeChat = testChat,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        layoutPreviewDialog(dialog, widthPx = 240, heightPx = 320)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val root = dialog.findViewById<View>(R.id.layout_pack_preview_root)
        val content = dialog.findViewById<View>(R.id.layout_pack_preview_content)
        val divider = dialog.findViewById<View>(R.id.view_pack_preview_softkey_divider)
        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)

        assertNotNull(root)
        assertNotNull(content)
        assertNotNull(divider)
        assertNotNull(softkeyBar)

        assertEquals("Root must have zero left padding", 0, root.paddingLeft)
        assertEquals("Root must have zero right padding", 0, root.paddingRight)
        assertEquals("Root must have zero bottom padding", 0, root.paddingBottom)
        assertTrue("Inner content container should retain padding", content.paddingLeft > 0)

        assertEquals("softkey_bar must align to left edge of dialog", 0, softkeyBar.left)
        assertEquals("softkey_bar must span full dialog width", root.width, softkeyBar.right)
        assertEquals("softkey_bar must sit flush at bottom edge", root.height, softkeyBar.bottom)
        assertEquals("Divider must sit directly above softkey_bar", softkeyBar.top, divider.bottom)
        assertTrue("Divider must have non-zero height", divider.height >= 1)
        dialog.dismiss()
    }

    @Test
    fun customEmojiPackPreviewShowsInsertSoftkeyAndInvokesCallback() {
        val inserted = mutableListOf<StickerItem>()
        val customSet =
            StickerSetModel(
                id = 610L,
                title = "Glow Emojis",
                name = "GlowEmojis",
                isCustomEmoji = true,
                isInstalled = true,
                stickers =
                    listOf(
                        StickerItem(
                            fileId = 901,
                            emoji = "✨",
                            filePath = null,
                            setName = "Glow Emojis",
                            customEmojiId = 77701L,
                        ),
                    ),
            )

        val dialog =
            StickerPackPreviewDialog(
                context = activity,
                initialSet = customSet,
                telegramManager = manager,
                activeChat = testChat,
                onNotify = { _, _ -> },
                onInsertCustomEmoji = { inserted.add(it) },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Insert", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text.toString())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, inserted.size)
        assertEquals(77701L, inserted[0].customEmojiId)
        assertFalse(dialog.isShowing)
    }

    private fun layoutPreviewDialog(
        dialog: StickerPackPreviewDialog,
        widthPx: Int,
        heightPx: Int,
    ): RecyclerView {
        val rootView = dialog.findViewById<View>(R.id.layout_pack_preview_root)
        assertNotNull(rootView)
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        rootView.layout(0, 0, widthPx, heightPx)
        return dialog.findViewById(R.id.rv_pack_preview_grid)
    }

    private fun focusedAdapterPosition(rv: RecyclerView): Int {
        val focused = rv.findFocus() ?: return RecyclerView.NO_POSITION
        return rv.findContainingViewHolder(focused)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
    }

    private fun extractOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true

        @Suppress("UNCHECKED_CAST")
        return (field.get(dialog) as List<MenuOption>).map { it.title }
    }
}
