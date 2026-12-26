// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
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
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class BoostDialogsTest {
    private val fixedNow = 1_700_000_000L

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

    private fun dialogTitle(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun createManager(
        features: TelegramFeatures,
        chats: List<ChatModel> = emptyList(),
    ): TelegramManager {
        val manager = mock(TelegramManager::class.java)
        `when`(manager.features).thenReturn(features)
        `when`(manager.chats).thenReturn(MutableStateFlow(chats))
        return manager
    }

    private fun sampleChannel(
        id: Long = -10010L,
        title: String = "TeleFlip News",
    ) = ChatModel(
        id = id,
        title = title,
        lastMessage = "",
        time = "",
        unreadCount = 0,
        chatType = ChatType.CHANNEL,
        avatarLetters = "TN",
    )

    private fun sampleStatus(
        level: Int = 1,
        boostCount: Int = 3,
        appliedSlotIds: IntArray = intArrayOf(),
        boostUrl: String = "https://t.me/boost/teleflip_news",
        prepaid: Array<TdApi.PrepaidGiveaway> = emptyArray(),
    ) = TdApi.ChatBoostStatus(
        boostUrl,
        appliedSlotIds,
        level,
        0,
        boostCount,
        1,
        5,
        2,
        10.0,
        prepaid,
    )

    private fun createBoostDialogs(
        activity: AppCompatActivity,
        manager: TelegramManager,
        features: TelegramFeatures,
        toasts: MutableList<Pair<String, Boolean>>,
        openedChats: MutableList<ChatModel> = mutableListOf(),
    ): BoostDialogs =
        BoostDialogs(
            activity = activity,
            manager = manager,
            api = { features },
            menu = { title, opts -> OptionsMenuDialog(activity, title, opts).show() },
            confirm = { title, desc, action ->
                OptionsMenuDialog(activity, "$title\n$desc", listOf(MenuOption(1, "Cancel") {}, MenuOption(2, "Confirm", action))).show()
            },
            copy = { value ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Telegram", value))
                toasts.add("Copied" to false)
            },
            notify = { msg, err -> toasts.add(msg to err) },
            openChat = { openedChats.add(it) },
            nowSeconds = { fixedNow },
        )

    @Test
    fun openForChatShowsActionableRowsStatusLinesPrepaidAndCopiesBoostLink() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val prepaid = TdApi.PrepaidGiveaway(77L, 5, TdApi.GiveawayPrizePremium(3), 20, 0)
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetChatBoostStatus -> done(sampleStatus(prepaid = arrayOf(prepaid)))
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val dialogs = createBoostDialogs(activity, createManager(features), features, toasts)

        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val titles = dialogOptionTitles(dialog!!)
        assertEquals("🚀 Boost this chat", titles[0])
        assertEquals("📋 Copy boost link", titles[1])
        assertTrue(titles.any { it.contains("Boost level 1") })
        assertTrue(titles.any { it.contains("Launch giveaway") })

        // Key 2 copies boostUrl to clipboard and shows toast
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://t.me/boost/teleflip_news", clipboard.primaryClip?.getItemAt(0)?.text.toString())
        assertTrue(toasts.any { it.first == "Copied" && !it.second })
    }

    @Test
    fun freeSlotBoostAppliesAfterConfirmationAndRefreshesStatus() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var boosted = false
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetChatBoostStatus -> {
                        val status =
                            if (boosted) {
                                sampleStatus(level = 2, boostCount = 4, appliedSlotIds = intArrayOf(1))
                            } else {
                                sampleStatus(level = 1, boostCount = 3, appliedSlotIds = intArrayOf())
                            }
                        done(status)
                    }
                    is TdApi.GetAvailableChatBoostSlots -> {
                        done(TdApi.ChatBoostSlots(arrayOf(TdApi.ChatBoostSlot(1, 0L, 0, 0, 0))))
                    }
                    is TdApi.BoostChat -> {
                        boosted = true
                        done(TdApi.ChatBoostSlots(arrayOf(TdApi.ChatBoostSlot(1, req.chatId, fixedNow.toInt(), 0, 0))))
                    }
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val dialogs = createBoostDialogs(activity, createManager(features), features, toasts)

        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()

        // 1 -> Boost this chat
        val statusDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        statusDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        // 1 -> Select free slot #1
        val slotDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogOptionTitles(slotDialog)[0].contains("Free"))
        slotDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        // 2 -> Confirm boost
        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogTitle(confirmDialog).contains("Apply boost slot #1"))
        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val boostReq = requests.filterIsInstance<TdApi.BoostChat>().single()
        assertEquals(-10010L, boostReq.chatId)
        assertArrayEquals(intArrayOf(1), boostReq.slotIds)
        assertTrue(toasts.any { it.first.contains("Boosted TeleFlip News") && !it.second })

        // Status dialog refreshed with new level and applied slot count
        val refreshedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val refreshedTitles = dialogOptionTitles(refreshedDialog)
        assertTrue(refreshedTitles.any { it.contains("Boost level 2") })
        assertTrue(refreshedTitles.any { it.contains("Your boosts here: 1") })
    }

    @Test
    fun reassignableSlotWarnsAboutPreviousChatAndLockedSlotCannotBeApplied() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val oldChat = sampleChannel(id = -10020L, title = "Old Channel")
        val lockedChat = sampleChannel(id = -10030L, title = "Locked Channel")
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetChatBoostStatus -> done(sampleStatus())
                    is TdApi.GetAvailableChatBoostSlots -> {
                        val reassignable = TdApi.ChatBoostSlot(2, oldChat.id, 1_699_000_000, 0, (fixedNow - 10).toInt())
                        val locked = TdApi.ChatBoostSlot(3, lockedChat.id, 1_699_990_000, 0, (fixedNow + 3600).toInt())
                        done(TdApi.ChatBoostSlots(arrayOf(locked, reassignable)))
                    }
                    is TdApi.BoostChat -> done(TdApi.ChatBoostSlots(emptyArray()))
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features, chats = listOf(oldChat, lockedChat))
        val dialogs = createBoostDialogs(activity, manager, features, toasts)

        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val slotDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val slotTitles = dialogOptionTitles(slotDialog)
        // Reassignable sorted before Locked
        assertTrue(slotTitles[0].contains("Old Channel"))
        assertTrue(slotTitles[1].contains("Locked until"))
        assertTrue(slotTitles[1].contains("Locked Channel"))

        // Tapping locked slot (#2) refuses to call BoostChat and shows cooldown toast
        slotDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        assertTrue(requests.none { it is TdApi.BoostChat })
        assertTrue(toasts.any { it.first.contains("locked until", ignoreCase = true) && it.second })

        // Re-open slot picker and choose reassignable slot (#1)
        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val confirmText = dialogTitle(confirmDialog)
        assertTrue(confirmText.contains("Old Channel"))
        assertTrue(confirmText.contains("will lose this boost"))

        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val boostReq = requests.filterIsInstance<TdApi.BoostChat>().single()
        assertArrayEquals(intArrayOf(2), boostReq.slotIds)
    }

    @Test
    fun noSlotsShowsPremiumExplanationAndPremiumBotShortcut() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetChatBoostStatus -> done(sampleStatus())
                    is TdApi.GetAvailableChatBoostSlots -> done(TdApi.ChatBoostSlots(emptyArray()))
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val dialogs = createBoostDialogs(activity, createManager(features), features, toasts)

        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val noSlotsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogTitle(noSlotsDialog).contains("Telegram Premium", ignoreCase = true))
        val titles = dialogOptionTitles(noSlotsDialog)
        assertTrue(titles.any { it.contains("@PremiumBot") })
        assertTrue(titles.any { it == "Close" })
    }

    @Test
    fun internalRoutingDispatchesAllBoostLinkShapesToGetChatBoostLinkInfo() {
        val activity = createActivity()
        val linkInfoRequests = mutableListOf<String>()
        var openedBrowser = false
        val targetChannel = sampleChannel(id = -10055L, title = "Boosted Channel")
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetChatBoostLinkInfo -> {
                        linkInfoRequests.add(req.url)
                        done(TdApi.ChatBoostLinkInfo(true, targetChannel.id))
                    }
                    is TdApi.GetChatBoostStatus -> done(sampleStatus())
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val manager = createManager(features, chats = listOf(targetChannel))
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = { openedBrowser = true },
                openMiniAppUrl = { openedBrowser = true },
            )

        val urls =
            listOf(
                "https://t.me/boost/my_channel" to "https://t.me/boost/my_channel",
                "t.me/boost?c=123456" to "https://t.me/boost?c=123456",
                "t.me/my_channel?boost" to "https://t.me/my_channel?boost",
                "t.me/c/123456?boost" to "https://t.me/c/123456?boost",
                "telegram.me/boost/my_channel" to "https://t.me/boost/my_channel",
                "tg://boost?domain=my_channel" to "tg://boost?domain=my_channel",
            )
        urls.forEach { (input, expectedNormalized) ->
            menus.openTelegramLink(input)
            ShadowLooper.idleMainLooper()

            val boostDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Expected boost dialog for $input", boostDialog)
            assertTrue(dialogOptionTitles(boostDialog!!).any { it.contains("Boost this chat") })
            boostDialog.dismiss()
            assertEquals(expectedNormalized, linkInfoRequests.lastOrNull())
        }

        // Malformed boost URL shows error without falling through to browser or @boost
        val countBeforeMalformed = linkInfoRequests.size
        menus.openTelegramLink("https://t.me/boost/")
        ShadowLooper.idleMainLooper()
        val errDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(errDialog)
        assertTrue(dialogTitle(errDialog!!).contains("invalid", ignoreCase = true))
        assertEquals(countBeforeMalformed, linkInfoRequests.size)
        errDialog.dismiss()

        assertFalse(openedBrowser)
    }

    @Test
    fun boostSlotTitleResolutionCapsConcurrentGetChatCallsAtSixAcross100UncachedSlots() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val slots =
            Array(100) { idx ->
                TdApi.ChatBoostSlot(
                    idx + 1,
                    -(2000L + idx),
                    fixedNow.toInt() - 3600,
                    0,
                    fixedNow.toInt() - 10,
                )
            }
        val pendingGetChats = ArrayDeque<Pair<Long, (TdApi.Object) -> Unit>>()
        val fetchedIds = mutableListOf<Long>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.GetChatBoostStatus -> done(sampleStatus())
                    is TdApi.GetAvailableChatBoostSlots -> done(TdApi.ChatBoostSlots(slots))
                    is TdApi.GetChat -> {
                        fetchedIds.add(req.chatId)
                        val current = inFlight.incrementAndGet()
                        if (current > peakInFlight) peakInFlight = current
                        pendingGetChats.addLast(req.chatId to done)
                    }
                    else -> done(TdApi.Ok())
                }
            }

        val dialogs = createBoostDialogs(activity, createManager(features), features, toasts)
        dialogs.openForChat(sampleChannel())
        ShadowLooper.idleMainLooper()

        val statusDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        statusDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pendingGetChats.size)

        while (pendingGetChats.isNotEmpty()) {
            val (chatId, done) = pendingGetChats.removeFirst()
            inFlight.decrementAndGet()
            done(
                TdApi.Chat().apply {
                    id = chatId
                    title = "Boosted $chatId"
                },
            )
            ShadowLooper.idleMainLooper()
            assertTrue(
                "In-flight GetChat RPCs must stay <= ${ChatHydration.DEFAULT_MAX_CONCURRENCY}",
                inFlight.get() <= ChatHydration.DEFAULT_MAX_CONCURRENCY,
            )
        }

        val slotDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Boost slot picker should open after bounded hydration", slotDialog)
        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
        assertEquals(100, fetchedIds.size)
        assertTrue(dialogOptionTitles(slotDialog!!).any { it.contains("Boosted -2000") })
    }
}
