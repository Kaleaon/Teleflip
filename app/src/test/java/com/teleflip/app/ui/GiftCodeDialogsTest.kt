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
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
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
class GiftCodeDialogsTest {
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

    private fun createManager(features: TelegramFeatures): TelegramManager {
        val manager = mock(TelegramManager::class.java)
        `when`(manager.features).thenReturn(features)
        `when`(manager.chats).thenReturn(MutableStateFlow(emptyList()))
        return manager
    }

    @Test
    fun openFromMessageFetchesCodeOnDemandAndRedeemsAfterConfirmation() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                when (req) {
                    is TdApi.GetMessage -> {
                        val gift =
                            TdApi.MessagePremiumGiftCode().apply {
                                isFromGiveaway = true
                                isUnclaimed = true
                                monthCount = 3
                                dayCount = 0
                                code = "SECRET_GIFT_777"
                            }
                        done(
                            TdApi.Message().apply {
                                id = req.messageId
                                chatId = req.chatId
                                content = gift
                            },
                        )
                    }
                    is TdApi.CheckPremiumGiftCode -> {
                        done(
                            TdApi.PremiumGiftCodeInfo(
                                null,
                                1_700_000_000,
                                true,
                                0L,
                                3,
                                0,
                                0L,
                                0,
                            ),
                        )
                    }
                    is TdApi.ApplyPremiumGiftCode -> done(TdApi.Ok())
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

        val giftMessage =
            MessageModel(
                id = 55L,
                chatId = 10L,
                senderName = "Giveaway",
                text = GiveawayBoostPolicy.giftCodeLabel(3, 0, isFromGiveaway = true, isUnclaimed = true),
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PREMIUM_GIFT_CODE,
            )
        assertFalse(giftMessage.text.contains("SECRET_GIFT_777"))

        menus.giftCodes.openFromMessage(giftMessage)
        ShadowLooper.idleMainLooper()

        assertTrue(requests.any { it is TdApi.GetMessage })
        val checkReq = requests.filterIsInstance<TdApi.CheckPremiumGiftCode>().single()
        assertEquals("SECRET_GIFT_777", checkReq.code)

        val previewDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(previewDialog)
        val titles = dialogOptionTitles(previewDialog!!)
        assertTrue(titles.any { it.contains("Redeem Gift Code") })
        assertTrue(titles.any { it.contains("Copy Gift Link") })
        assertTrue(titles.any { it.contains("3 months of Telegram Premium") })
        assertTrue(titles.any { it.contains("Unclaimed") })

        // Select option 1 (Redeem Gift Code) -> opens Confirm dialog
        previewDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(confirmDialog)
        val confirmTitle = confirmDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(confirmTitle.contains("Redeem Gift Code?"))

        // Select option 2 (Confirm) -> calls ApplyPremiumGiftCode
        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val applyReq = requests.filterIsInstance<TdApi.ApplyPremiumGiftCode>().single()
        assertEquals("SECRET_GIFT_777", applyReq.code)
        assertTrue(toasts.any { it.first.contains("Telegram Premium activated", ignoreCase = true) && !it.second })
    }

    @Test
    fun alreadyClaimedAndExpiredCodesDisableRedeemAction() {
        val activity = createActivity()
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.CheckPremiumGiftCode -> {
                        if (req.code == "CLAIMED_CODE") {
                            done(TdApi.PremiumGiftCodeInfo(null, 1_700_000_000, false, 0L, 6, 0, 99L, 1_700_100_000))
                        } else {
                            done(TdApi.Error(400, "GIFT_SLUG_EXPIRED"))
                        }
                    }
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = createManager(features),
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        menus.giftCodes.openByCode("CLAIMED_CODE")
        ShadowLooper.idleMainLooper()

        val claimedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val claimedTitles = dialogOptionTitles(claimedDialog)
        assertFalse(claimedTitles.any { it.contains("Redeem Gift Code") })
        assertTrue(claimedTitles.any { it.contains("Already claimed") })
        assertTrue(claimedTitles.any { it.contains("Copy Gift Link") })
        claimedDialog.dismiss()

        menus.giftCodes.openByCode("EXPIRED_CODE")
        ShadowLooper.idleMainLooper()

        val expiredDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val expiredTitle = expiredDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        val expiredTitles = dialogOptionTitles(expiredDialog)
        assertTrue(expiredTitle.contains("expired", ignoreCase = true))
        assertFalse(expiredTitles.any { it.contains("Redeem") })
        expiredDialog.dismiss()
    }

    @Test
    fun copyGiftLinkCopiesCanonicalUrlAndMessageOptionsCopyTextStaysRedacted() {
        val activity = createActivity()
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.CheckPremiumGiftCode -> {
                        done(TdApi.PremiumGiftCodeInfo(null, 1_700_000_000, false, 0L, 3, 0, 0L, 0))
                    }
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

        menus.giftCodes.openByCode("SHARE_CODE_1")
        ShadowLooper.idleMainLooper()

        val previewDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Option 2 is Copy Gift Link
        previewDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://t.me/giftcode/SHARE_CODE_1", clipboard.primaryClip?.getItemAt(0)?.text.toString())

        // Verify MessageOptionsDialogs shows Inspect / Redeem Gift Code and Copy Text copies only redacted label
        val redactedText = GiveawayBoostPolicy.giftCodeLabel(3, 0, isFromGiveaway = false, isUnclaimed = true)
        val giftMsg =
            MessageModel(
                id = 77L,
                chatId = 10L,
                senderName = "Alice",
                text = redactedText,
                time = "12:01",
                isOutbound = false,
                mediaType = MediaType.PREMIUM_GIFT_CODE,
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
        optionsDialogs.showMessageOptionsMenu(giftMsg)
        ShadowLooper.idleMainLooper()

        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = dialogOptionTitles(optionsDialog)
        assertTrue(titles.any { it.contains("Inspect / Redeem Gift Code") })
        val copyTextIndex = titles.indexOfFirst { it == "Copy Text" }
        assertTrue(copyTextIndex in 0..8)
        optionsDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1 + copyTextIndex))
        ShadowLooper.idleMainLooper()

        val copiedText = clipboard.primaryClip?.getItemAt(0)?.text.toString()
        assertEquals(redactedText, copiedText)
        assertFalse(copiedText.contains("SHARE_CODE_1"))
    }

    @Test
    fun internalRoutingDispatchesAllGiftCodeUrlShapesToNativePreview() {
        val activity = createActivity()
        val checkedCodes = mutableListOf<String>()
        var openedBrowser = false
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.CheckPremiumGiftCode -> {
                        checkedCodes.add(req.code)
                        done(TdApi.PremiumGiftCodeInfo(null, 1_700_000_000, false, 0L, 3, 0, 0L, 0))
                    }
                    else -> done(TdApi.Error(400, "UNEXPECTED"))
                }
            }
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = createManager(features),
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = { openedBrowser = true },
                openMiniAppUrl = { openedBrowser = true },
            )

        val urls =
            listOf(
                "https://t.me/giftcode/CODE_HTTPS" to "CODE_HTTPS",
                "t.me/giftcode/CODE_SCHEMELESS" to "CODE_SCHEMELESS",
                "telegram.me/giftcode/CODE_TELEGRAM_ME" to "CODE_TELEGRAM_ME",
                "tg://giftcode?slug=CODE_TG_SCHEME" to "CODE_TG_SCHEME",
            )
        urls.forEach { (url, expectedCode) ->
            menus.openTelegramLink(url)
            ShadowLooper.idleMainLooper()

            val previewDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Expected preview dialog for $url", previewDialog)
            previewDialog?.dismiss()
            assertEquals(expectedCode, checkedCodes.lastOrNull())
        }

        // Malformed gift code URLs should show a plain-text error dialog without leaving the app
        val countBeforeMalformed = checkedCodes.size
        menus.openTelegramLink("https://t.me/giftcode/")
        ShadowLooper.idleMainLooper()
        val errorDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(errorDialog)
        val errorTitle = errorDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(errorTitle.contains("invalid", ignoreCase = true))
        assertEquals(countBeforeMalformed, checkedCodes.size)
        errorDialog.dismiss()

        assertFalse(openedBrowser)
    }
}
