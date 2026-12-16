// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.StarGiftPolicy
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class StarGiftDialogsTest {
    private val annChat =
        ChatModel(
            id = 200L,
            title = "Ann",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = "A",
            chatType = ChatType.DIRECT,
        )
    private val botChat =
        ChatModel(
            id = 777000L,
            title = "Premium Bot",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = "PB",
            chatType = ChatType.DIRECT,
        )

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.ArgumentMatchers.any<T>()
        return null as T
    }

    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun dialogOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }

    private fun createManager(
        features: TelegramFeatures,
        chats: List<ChatModel> = listOf(annChat),
    ): TelegramManager {
        val manager = mock(TelegramManager::class.java)
        `when`(manager.features).thenReturn(features)
        `when`(manager.chats).thenReturn(MutableStateFlow(chats))
        `when`(manager.keypadTimeoutMs).thenReturn(700L)
        `when`(manager.getDirectChatUserId(annChat.id)).thenReturn(annChat.id)
        return manager
    }

    private fun sampleReceivedGift(
        id: String,
        stars: Long = 25L,
        sellStars: Long = 21L,
        upgradeStars: Long = 25L,
        isSaved: Boolean = true,
        isPinned: Boolean = false,
        canBeUpgraded: Boolean = true,
    ): TdApi.ReceivedGift {
        val regular =
            TdApi.Gift().apply {
                this.id = 10L
                sticker = TdApi.Sticker().apply { emoji = "🎂" }
                starCount = stars
                upgradeStarCount = upgradeStars
            }
        return TdApi.ReceivedGift().apply {
            receivedGiftId = id
            senderId = TdApi.MessageSenderUser(annChat.id)
            text = TdApi.FormattedText("Happy birthday!", emptyArray())
            this.isSaved = isSaved
            this.isPinned = isPinned
            this.canBeUpgraded = canBeUpgraded
            date = 1_796_083_200
            gift = TdApi.SentGiftRegular(regular)
            sellStarCount = sellStars
        }
    }

    @Test
    fun openFromMessageFetchesGiftOnDemandAndOffersManagementActions() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetMessage -> {
                        val content =
                            TdApi.MessageGift().apply {
                                gift =
                                    TdApi.Gift().apply {
                                        id = 10L
                                        sticker = TdApi.Sticker().apply { emoji = "🎂" }
                                        starCount = 25L
                                        upgradeStarCount = 25L
                                    }
                                senderId = TdApi.MessageSenderUser(annChat.id)
                                receiverId = TdApi.MessageSenderUser(1L)
                                receivedGiftId = "gift-msg-1"
                                text = TdApi.FormattedText("Happy birthday!", emptyArray())
                                sellStarCount = 21L
                                isSaved = true
                                canBeUpgraded = true
                            }
                        done(
                            TdApi.Message().apply {
                                id = req.messageId
                                chatId = req.chatId
                                date = 1_796_083_200
                                isOutgoing = false
                                this.content = content
                            },
                        )
                    }
                    is TdApi.GetReceivedGift -> done(sampleReceivedGift("gift-msg-1", isPinned = true))
                    is TdApi.ToggleGiftIsSaved -> done(TdApi.Ok())
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features)
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, err -> toasts.add(msg to err) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        val message =
            MessageModel(
                id = 55L,
                chatId = annChat.id,
                senderName = "Ann",
                text = "🎂 [Star Gift: 25 Stars] (Saved)",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.STAR_GIFT,
            )
        menus.starGifts.openFromMessage(message)
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        val header = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(header.contains("From Ann"))
        assertTrue(header.contains("25 Stars"))
        assertTrue(header.contains("Happy birthday!"))

        val titles = dialogOptionTitles(dialog)
        assertTrue(titles.contains("Hide from Profile"))
        assertTrue(titles.contains("Unpin Gift"))
        assertTrue(titles.contains("Upgrade Gift (25 Stars)"))
        assertTrue(titles.contains("Convert to 21 Stars"))
        assertTrue(titles.contains("Send Star Gift to Ann"))

        // Press 1 -> Hide from Profile
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val toggleReq = requests.filterIsInstance<TdApi.ToggleGiftIsSaved>().single()
        assertEquals("gift-msg-1", toggleReq.receivedGiftId)
        assertFalse(toggleReq.isSaved)
        assertTrue(toasts.any { it.first.contains("hidden", ignoreCase = true) && !it.second })
    }

    @Test
    fun receivedGiftsBrowserPaginatesBeyond20AndRefreshesAfterPinAndConvert() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val page1 = (1..9).map { sampleReceivedGift("g-$it", isPinned = it == 1) }.toTypedArray()
        val page2 = (10..18).map { sampleReceivedGift("g-$it") }.toTypedArray()
        val page3 = (19..24).map { sampleReceivedGift("g-$it") }.toTypedArray()

        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetMe -> done(TdApi.User().apply { id = 1L })
                    is TdApi.GetReceivedGifts -> {
                        assertEquals(StarGiftPolicy.PAGE_SIZE, req.limit)
                        when (req.offset) {
                            "" -> done(TdApi.ReceivedGifts(24, page1, true, "cursor-2"))
                            "cursor-2" -> done(TdApi.ReceivedGifts(24, page2, true, "cursor-3"))
                            "cursor-3" -> done(TdApi.ReceivedGifts(24, page3, true, ""))
                            else -> done(TdApi.ReceivedGifts(24, emptyArray(), true, ""))
                        }
                    }
                    is TdApi.SetPinnedGifts -> done(TdApi.Ok())
                    is TdApi.SellGift -> done(TdApi.Ok())
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features)
        val dialogs =
            StarGiftDialogs(
                activity = activity,
                manager = manager,
                api = { features },
                menu = { title, opts -> OptionsMenuDialog(activity, title, opts).show() },
                notify = { msg, err -> toasts.add(msg to err) },
            )

        dialogs.openReceivedGifts()
        ShadowLooper.idleMainLooper()

        // Page 1 has 9 gifts + Next Page ► on OptionsMenuDialog page 2
        val firstDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(firstDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Page 1 (24 total)"))
        firstDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        assertTrue(dialogOptionTitles(firstDialog).contains("Next Page ►"))
        firstDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        // Page 2 -> Next Page ► -> Page 3 (gifts 19..24, beyond 20!)
        val secondDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(secondDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Page 2 (24 total)"))
        secondDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        secondDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val thirdDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(thirdDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Page 3 (24 total)"))

        // Select gift #19 (item 1 on page 3) -> Convert to 21 Stars (option 4)
        thirdDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        val actionDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        actionDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        ShadowLooper.idleMainLooper()

        // Explicit PromptDialog confirmation with exact Star amount
        val confirmPrompt = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(confirmPrompt.isShowing)
        val confirmMsg = confirmPrompt.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(confirmMsg.contains("21 Stars"))

        confirmPrompt.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val sellReq = requests.filterIsInstance<TdApi.SellGift>().single()
        assertEquals("g-19", sellReq.receivedGiftId)
        // Refreshes current page ("cursor-3") after mutation
        val cursor3Calls = requests.filterIsInstance<TdApi.GetReceivedGifts>().filter { it.offset == "cursor-3" }
        assertEquals(2, cursor3Calls.size)
    }

    @Test
    fun sendGiftInsufficientStarsLaunchesPremiumBotRecoveryAndRetriesOnBack() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var failWithLowBalance = true
        var activeChat: ChatModel? = annChat

        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetAvailableGifts -> {
                        val gift =
                            TdApi.Gift().apply {
                                id = 505L
                                sticker = TdApi.Sticker().apply { emoji = "🌹" }
                                starCount = 50L
                            }
                        done(TdApi.AvailableGifts(arrayOf(TdApi.AvailableGift(gift, 0, 0L, "Rose"))))
                    }
                    is TdApi.SendGift -> {
                        if (failWithLowBalance) {
                            done(TdApi.Error(400, "BALANCE_TOO_LOW"))
                        } else {
                            done(TdApi.Ok())
                        }
                    }
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features)
        `when`(manager.openPremiumBotChat(anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[0] as (ChatModel?, String?) -> Unit
            cb(botChat, null)
        }

        val recovery =
            StarsTopUpRecoveryCoordinator(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> toasts.add(msg to err) },
                activeChat = { activeChat },
                openConversation = { chat, _ -> activeChat = chat },
                showChatList = { activeChat = null },
            )
        val dialogs =
            StarGiftDialogs(
                activity = activity,
                manager = manager,
                api = { features },
                menu = { title, opts -> OptionsMenuDialog(activity, title, opts).show() },
                notify = { msg, err -> toasts.add(msg to err) },
                starsTopUpRecovery = recovery,
            )

        // Start Send Gift flow for Ann
        dialogs.openSendGiftFlow(annChat)
        ShadowLooper.idleMainLooper()

        // Pick Rose (50 Stars)
        val catalogDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        catalogDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        // Enter optional note in KeypadTextDialog and submit
        val noteDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        noteDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText("For you!")
        noteDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()

        // Confirm send in PromptDialog showing exact Star cost
        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(confirmDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString().contains("50 Stars"))
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        // Insufficient Stars -> PromptDialog recovery
        val recoveryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)
        assertTrue(recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString().contains("50 Stars"))

        // Top Up Stars -> opens @PremiumBot
        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(botChat.id, activeChat?.id)

        // Return from @PremiumBot -> retry prompt
        failWithLowBalance = false
        assertTrue(recovery.returnFromTopUpIfActive(activeChat))
        recovery.maybePromptRetry(activeChat)
        ShadowLooper.idleMainLooper()

        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(retryDialog.isShowing)
        assertEquals("Send (50 Stars)", retryDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())

        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val sends = requests.filterIsInstance<TdApi.SendGift>()
        assertEquals(2, sends.size)
        assertEquals(505L, sends.last().giftId)
        assertEquals("For you!", sends.last().text.text)
        assertTrue(toasts.any { it.first.contains("sent to Ann", ignoreCase = true) && !it.second })
    }

    @Test
    fun upgradeFailurePropagatesTdlibErrorVerbatim() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetMe -> done(TdApi.User().apply { id = 1L })
                    is TdApi.GetReceivedGifts -> done(TdApi.ReceivedGifts(1, arrayOf(sampleReceivedGift("g-up")), true, ""))
                    is TdApi.UpgradeGift -> done(TdApi.Error(400, "STARGIFT_UPGRADE_UNAVAILABLE"))
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val dialogs =
            StarGiftDialogs(
                activity = activity,
                manager = createManager(features),
                api = { features },
                menu = { title, opts -> OptionsMenuDialog(activity, title, opts).show() },
                notify = { msg, err -> toasts.add(msg to err) },
            )

        dialogs.openReceivedGifts()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        // Option 3 -> Upgrade Gift (25 Stars)
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()
        val confirm = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(confirm.findViewById<TextView>(R.id.tv_prompt_message).text.toString().contains("25 Stars"))
        confirm.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(toasts.any { it.first == "STARGIFT_UPGRADE_UNAVAILABLE" && it.second })
    }

    @Test
    fun showPremiumStarsMenuReplacesNoopGiftRowsWithInteractiveActions() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.loadPremiumStars(anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[0] as (List<String>, String?) -> Unit
            cb(
                listOf(
                    "💎 Telegram Premium: active",
                    "⭐ Stars balance: 120 Stars",
                    "🎁 Gifts received: 24",
                    "🎁 25 Stars (from Ann)",
                    "…and 4 more",
                ),
                null,
            )
        }
        var openedReceived = false
        var openedSend = false
        val dialogs =
            ReportStatsDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                openReceivedGifts = { openedReceived = true },
                openSendStarGift = { openedSend = true },
            )

        dialogs.showPremiumStarsMenu()
        ShadowLooper.idleMainLooper()

        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertNotNull(menuDialog)
        val titles = dialogOptionTitles(menuDialog)
        assertTrue(titles[0].contains("Top up Stars"))
        assertEquals("🎁 Browse Received Gifts (24)", titles[1])
        assertEquals("✨ Send a Star Gift", titles[2])
        assertFalse(titles.any { it.contains("…and 4 more") })
        assertFalse(titles.any { it.contains("🎁 25 Stars (from Ann)") })

        menuDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        assertTrue(openedReceived)

        dialogs.showPremiumStarsMenu()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()
        assertTrue(openedSend)
    }

    @Test
    fun messageOptionsMenuOffersInspectManageStarGiftAction() {
        val activity = createActivity()
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetMessage -> {
                        val content =
                            TdApi.MessageGift().apply {
                                gift =
                                    TdApi.Gift().apply {
                                        id = 10L
                                        sticker = TdApi.Sticker().apply { emoji = "🎂" }
                                        starCount = 25L
                                    }
                                senderId = TdApi.MessageSenderUser(annChat.id)
                                receiverId = TdApi.MessageSenderUser(1L)
                                receivedGiftId = "gift-opt-1"
                                sellStarCount = 21L
                            }
                        done(
                            TdApi.Message().apply {
                                id = req.messageId
                                chatId = req.chatId
                                isOutgoing = false
                                this.content = content
                            },
                        )
                    }
                    is TdApi.GetReceivedGift -> done(sampleReceivedGift("gift-opt-1"))
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features)
        val menus =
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
                featureMenus = menus,
                reportStatsDialogs = mock(ReportStatsDialogs::class.java),
                voicePlayer = { mock(VoicePlayer::class.java) },
                hosts =
                    MessageOptionsHosts(
                        compose = mock(MessageComposeHost::class.java),
                        assist = mock(MessageAssistHost::class.java),
                        media = mock(MessageMediaHost::class.java),
                    ),
            )
        val starGiftMessage =
            MessageModel(
                id = 88L,
                chatId = annChat.id,
                senderName = "Ann",
                text = "🎂 [Star Gift: 25 Stars]",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.STAR_GIFT,
            )

        optionsDialogs.showMessageOptionsMenu(starGiftMessage)
        ShadowLooper.idleMainLooper()

        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = dialogOptionTitles(optionsDialog)
        val inspectIdx = titles.indexOfFirst { it.contains("Inspect / Manage Star Gift") }
        assertTrue(inspectIdx in 0..8)

        optionsDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + inspectIdx))
        ShadowLooper.idleMainLooper()

        val giftActionDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(giftActionDialog.isShowing)
        assertTrue(giftActionDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("From Ann"))
    }
}
