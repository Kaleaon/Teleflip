package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.ChatHydration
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class StarSubscriptionMenusTest {
    private lateinit var context: Context
    private lateinit var activity: MainActivity
    private lateinit var manager: TelegramManager
    private val requests = mutableListOf<TdApi.Function<*>>()
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private val openedChats = mutableListOf<ChatModel>()
    private lateinit var menus: TelegramFeatureMenus

    private var tdResponder: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }

    @Before
    fun setUp() {
        ShadowDialog.reset()
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        val controller = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        activity = controller.get()
        manager = activity.telegramManager
        manager.setAuthStateForTesting(AuthState.Ready)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            requests.add(req)
            handler?.onResult(tdResponder(req))
            null
        }.`when`(client).send(any(), any())

        menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { message, isError -> notifications.add(message to isError) },
                openChat = { openedChats.add(it) },
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
    }

    private fun keyDown(code: Int) = KeyEvent(KeyEvent.ACTION_DOWN, code)

    private fun channelChat(
        chatId: Long,
        chatTitle: String,
    ) = TdApi.Chat().apply {
        id = chatId
        title = chatTitle
        type = TdApi.ChatTypeSupergroup(chatId, true)
    }

    private fun latestOptionsDialog(): OptionsMenuDialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog() as OptionsMenuDialog
    }

    @Test
    fun paidInviteShowsPreviewConfirmsAndOpensJoinedChannel() {
        var joinedOnServer = false
        tdResponder = { req ->
            when (req) {
                is TdApi.CheckChatInviteLink ->
                    TdApi.ChatInviteLinkInfo().apply {
                        chatId = if (joinedOnServer) 9001L else 0L
                        title = "Pro Signals"
                        memberCount = 1234
                        description = "Daily market notes"
                        subscriptionInfo =
                            TdApi.ChatInviteLinkSubscriptionInfo(
                                TdApi.StarSubscriptionPricing(2_592_000, 150),
                                false,
                                77L,
                            )
                    }
                is TdApi.GetPaymentForm ->
                    TdApi.PaymentForm(
                        77L,
                        TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(2_592_000, 150)),
                        0L,
                        null,
                    )
                is TdApi.SendPaymentForm -> {
                    joinedOnServer = true
                    TdApi.PaymentResult(true, "")
                }
                is TdApi.GetChat -> channelChat(9001L, "Pro Signals")
                else -> TdApi.Ok()
            }
        }

        menus.openTelegramLink("https://t.me/+paidinvite")
        val dialog = latestOptionsDialog()
        val titleText = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(titleText.contains("Pro Signals"))
        assertTrue(titleText.contains("1234 members"))
        assertTrue(titleText.contains("Daily market notes"))
        assertTrue(titleText.contains("150 Stars / month"))
        assertTrue(requests.none { it is TdApi.SendPaymentForm })

        // Press 2 to confirm payment
        dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
        assertEquals(1, openedChats.size)
        assertEquals(9001L, openedChats.single().id)
        assertEquals("Pro Signals", openedChats.single().title)
    }

    @Test
    fun alreadyMemberInviteOpensChannelDirectlyWithoutPayment() {
        tdResponder = { req ->
            when (req) {
                is TdApi.CheckChatInviteLink ->
                    TdApi.ChatInviteLinkInfo().apply {
                        chatId = 8001L
                        title = "Already Joined VIP"
                        memberCount = 50
                        subscriptionInfo =
                            TdApi.ChatInviteLinkSubscriptionInfo(
                                TdApi.StarSubscriptionPricing(2_592_000, 99),
                                false,
                                0L,
                            )
                    }
                is TdApi.GetChat -> channelChat(8001L, "Already Joined VIP")
                else -> TdApi.Ok()
            }
        }

        menus.openTelegramLink("https://t.me/+alreadyjoined")
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(requests.none { it is TdApi.GetPaymentForm })
        assertTrue(requests.none { it is TdApi.SendPaymentForm })
        assertEquals(1, openedChats.size)
        assertEquals(8001L, openedChats.single().id)
    }

    @Test
    fun reusableSubscriptionInvitePromptsFreeRejoinWithoutChargingStars() {
        tdResponder = { req ->
            when (req) {
                is TdApi.CheckChatInviteLink ->
                    TdApi.ChatInviteLinkInfo().apply {
                        chatId = 0L
                        title = "Returning Club"
                        memberCount = 210
                        description = "Welcome back"
                        subscriptionInfo =
                            TdApi.ChatInviteLinkSubscriptionInfo(
                                TdApi.StarSubscriptionPricing(2_592_000, 60),
                                true,
                                0L,
                            )
                    }
                is TdApi.JoinChatByInviteLink -> channelChat(7001L, "Returning Club")
                else -> TdApi.Ok()
            }
        }

        menus.openTelegramLink("https://t.me/+rejoinclub")
        val dialog = latestOptionsDialog()
        val titleText = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(titleText.contains("Returning Club"))
        assertTrue(titleText.contains("Rejoin for free"))

        dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(requests.none { it is TdApi.SendPaymentForm })
        assertEquals(1, requests.filterIsInstance<TdApi.JoinChatByInviteLink>().size)
        assertEquals(7001L, openedChats.single().id)
    }

    @Test
    fun lowStarsCheckoutFailureShowsErrorAndKeepsChannelLocked() {
        tdResponder = { req ->
            when (req) {
                is TdApi.CheckChatInviteLink ->
                    TdApi.ChatInviteLinkInfo().apply {
                        chatId = 0L
                        title = "Locked VIP"
                        memberCount = 10
                        subscriptionInfo =
                            TdApi.ChatInviteLinkSubscriptionInfo(
                                TdApi.StarSubscriptionPricing(2_592_000, 500),
                                false,
                                88L,
                            )
                    }
                is TdApi.GetPaymentForm ->
                    TdApi.PaymentForm(
                        88L,
                        TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(2_592_000, 500)),
                        0L,
                        null,
                    )
                is TdApi.SendPaymentForm -> TdApi.Error(400, "BALANCE_TOO_LOW")
                else -> TdApi.Ok()
            }
        }

        menus.openTelegramLink("https://t.me/+lowbalance")
        val dialog = latestOptionsDialog()
        dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(openedChats.isEmpty())
        assertTrue(notifications.any { it.second && it.first.contains("Insufficient Telegram Stars") })
    }

    private fun configureSubscriptionsResponder(): Array<TdApi.StarSubscription> {
        val futureSec = ((System.currentTimeMillis() / 1000L) + 86_400L * 20).toInt()
        val page1Subs =
            (1..10).map { i ->
                TdApi.StarSubscription(
                    "sub_$i",
                    1000L + i,
                    futureSec,
                    i == 2,
                    i == 3,
                    TdApi.StarSubscriptionPricing(2_592_000, (i * 10).toLong()),
                    TdApi.StarSubscriptionTypeChannel(i == 3, "https://t.me/+c$i"),
                )
            }.toTypedArray()
        val page2Subs =
            arrayOf(
                TdApi.StarSubscription(
                    "sub_11",
                    1011L,
                    futureSec,
                    false,
                    false,
                    TdApi.StarSubscriptionPricing(2_592_000, 110L),
                    TdApi.StarSubscriptionTypeChannel(false, ""),
                ),
            )
        tdResponder = { req ->
            when (req) {
                is TdApi.GetStarSubscriptions ->
                    if (req.offset.isEmpty()) {
                        TdApi.StarSubscriptions(TdApi.StarAmount(300, 0), page1Subs, 0, "offset_page_2")
                    } else {
                        TdApi.StarSubscriptions(TdApi.StarAmount(300, 0), page2Subs, 0, "")
                    }
                is TdApi.GetChat -> channelChat(req.chatId, "Channel ${req.chatId - 1000L}")
                is TdApi.EditStarSubscription -> TdApi.Ok()
                is TdApi.ReuseStarSubscription -> TdApi.Ok()
                else -> TdApi.Ok()
            }
        }
        return page1Subs
    }

    @Test
    fun settingsSubscriptionsListsPagesAndRestoresFocusOnDismiss() {
        configureSubscriptionsResponder()

        activity.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_0))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        activity.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_1))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_1))

        val btnSubs = activity.findViewById<Button>(R.id.btn_star_subscriptions)
        assertNotNull(btnSubs)
        btnSubs.isFocusableInTouchMode = true
        btnSubs.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(btnSubs.hasFocus())

        btnSubs.performClick()
        val listDialog = latestOptionsDialog()
        val listTitle = listDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(listTitle.contains("Star Subscriptions"))
        assertTrue(listTitle.contains("1/2"))

        listDialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(1, listDialog.currentPage)
        listDialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_BACK))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(listDialog.isShowing)
        assertTrue("Focus should return to Star Subscriptions button", btnSubs.hasFocus())
    }

    @Test
    fun settingsSubscriptionsSupportsCancelResumeRejoinAndServerLoadMore() {
        configureSubscriptionsResponder()

        // Cancel renewal on sub_1 (active)
        menus.starSubscriptions.openSubscriptions()
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_1))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        val cancelReq = requests.filterIsInstance<TdApi.EditStarSubscription>().first { it.subscriptionId == "sub_1" }
        assertTrue(cancelReq.isCanceled)

        // Resume renewal on sub_2 (canceled)
        latestOptionsDialog().dismiss()
        menus.starSubscriptions.openSubscriptions()
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        val resumeReq = requests.filterIsInstance<TdApi.EditStarSubscription>().first { it.subscriptionId == "sub_2" }
        assertFalse(resumeReq.isCanceled)

        // Rejoin active reusable channel on sub_3 (canReuse = true)
        latestOptionsDialog().dismiss()
        menus.starSubscriptions.openSubscriptions()
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_3))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_1))
        latestOptionsDialog().dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        val reuseReq = requests.filterIsInstance<TdApi.ReuseStarSubscription>().single()
        assertEquals("sub_3", reuseReq.subscriptionId)
        assertEquals(1003L, openedChats.last().id)

        // Server-side "Load more subscriptions…" on page 2
        menus.starSubscriptions.openSubscriptions()
        val listDialog5 = latestOptionsDialog()
        listDialog5.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        listDialog5.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(requests.filterIsInstance<TdApi.GetStarSubscriptions>().any { it.offset == "offset_page_2" })
    }

    @Test
    fun openSubscriptionsCapsConcurrentGetChatCallsAtSixAcross100UncachedSubscriptions() {
        val subscriptions =
            Array(100) { idx ->
                val chatId = 5000L + idx
                TdApi.StarSubscription(
                    "sub_$idx",
                    chatId,
                    1_900_000_000,
                    false,
                    false,
                    TdApi.StarSubscriptionPricing(2_592_000, 100),
                    TdApi.StarSubscriptionTypeChannel(false, ""),
                )
            }
        val pendingGetChats = ArrayDeque<Pair<Long, Client.ResultHandler>>()
        val fetchedIds = mutableListOf<Long>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        val deferredClient = mock(Client::class.java)
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (req) {
                is TdApi.GetStarSubscriptions ->
                    handler?.onResult(
                        TdApi.StarSubscriptions(
                            TdApi.StarAmount(500L, 0),
                            subscriptions,
                            0L,
                            "",
                        ),
                    )
                is TdApi.GetChat -> {
                    fetchedIds.add(req.chatId)
                    val current = inFlight.incrementAndGet()
                    if (current > peakInFlight) peakInFlight = current
                    if (handler != null) pendingGetChats.addLast(req.chatId to handler)
                }
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(deferredClient).send(any(), any())
        manager.setTdClientForTesting(deferredClient)

        menus.starSubscriptions.openSubscriptions()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pendingGetChats.size)

        while (pendingGetChats.isNotEmpty()) {
            val (chatId, handler) = pendingGetChats.removeFirst()
            inFlight.decrementAndGet()
            handler.onResult(channelChat(chatId, "VIP Channel $chatId"))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                "In-flight GetChat RPCs must stay <= ${ChatHydration.DEFAULT_MAX_CONCURRENCY}",
                inFlight.get() <= ChatHydration.DEFAULT_MAX_CONCURRENCY,
            )
        }

        val dialog = latestOptionsDialog()
        val titleText = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
        assertEquals(100, fetchedIds.size)
        assertTrue(titleText.contains("Star Subscriptions"))
    }
}
