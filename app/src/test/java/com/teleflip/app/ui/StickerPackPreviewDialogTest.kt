// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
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

    private fun extractOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true

        @Suppress("UNCHECKED_CAST")
        return (field.get(dialog) as List<MenuOption>).map { it.title }
    }
}
