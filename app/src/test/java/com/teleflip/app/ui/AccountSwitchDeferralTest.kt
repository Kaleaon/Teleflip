// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.AuthStateFlow
import com.teleflip.app.telegram.SessionTeardownFlow
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AccountSwitchDeferralTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun unmarkOccupiedReleasesAnySlotAndFallsBackToPrimaryWhenEmpty() {
        AccountSlots.markOccupied(context, 1)
        AccountSlots.markOccupied(context, 2)
        assertEquals(setOf(1, 2), AccountSlots.occupiedSlots(context))

        // Removing slot 1 while slot 2 remains leaves only slot 2.
        assertTrue(AccountSlots.unmarkOccupied(context, 1))
        assertEquals(setOf(2), AccountSlots.occupiedSlots(context))

        // Removing the last remaining slot falls back to slot 1.
        assertTrue(AccountSlots.unmarkOccupied(context, 2))
        assertEquals(setOf(1), AccountSlots.occupiedSlots(context))

        assertFalse(AccountSlots.unmarkOccupied(context, 0))
        assertFalse(AccountSlots.unmarkOccupied(context, 4))
    }

    @Test
    fun authStateReadyMarksActiveSlotOccupied() {
        AccountSlots.setActiveSlot(context, 2)
        assertEquals(setOf(1), AccountSlots.occupiedSlots(context))

        val authState = MutableStateFlow<AuthState>(AuthState.WaitPhoneNumber())
        val flow =
            AuthStateFlow(
                context = context,
                tag = "Test",
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                authState = authState,
                tdClient = { null },
                resultHandler = Client.ResultHandler {},
                apiId = { 12345 },
                apiHash = { "hash" },
                clearAuthTimeoutSafeguard = {},
                setAuthQueryInProgress = {},
                mapWaitCodeState = { AuthState.WaitCode() },
                loadChats = {},
                loadActiveStories = {},
                loadCurrentUser = {},
                loadChatFolders = {},
                loadScopeNotificationSettings = {},
                scheduleAutoContactSync = {},
                resumePendingDownloads = {},
                clearCallSession = {},
                releaseClosedClient = { false },
                start = {},
            )

        flow.handleAuthState(TdApi.AuthorizationStateReady())

        assertEquals(AuthState.Ready, authState.value)
        assertEquals(setOf(1, 2), AccountSlots.occupiedSlots(context))
    }

    @Test
    fun logoutReleasesSlotClearsLabelAndSwitchesToLowestRemainingSlot() {
        AccountSlots.markOccupied(context, 1)
        AccountSlots.markOccupied(context, 2)
        AccountSlots.setLabel(context, 1, "Personal")
        AccountSlots.setLabel(context, 2, "Work")
        AccountSlots.setActiveSlot(context, 2)

        val mockClient = mock(Client::class.java)
        var reconnectPending = false
        var clearedAccountState = false
        val flow =
            SessionTeardownFlow(
                context = context,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                tag = "Test",
                tdClient = { mockClient },
                resultHandler = Client.ResultHandler {},
                clientLock = Any(),
                isClosingClient = { false },
                setIsClosingClient = {},
                setReconnectPending = { reconnectPending = it },
                currentUser = MutableStateFlow(null),
                clearCallFlowSession = {},
                clearPaidMediaQuotes = {},
                clearAllChatActions = {},
                clearAccountScopedState = { clearedAccountState = true },
                start = {},
            )

        flow.logOut()

        assertEquals(1, AccountSlots.activeSlot(context))
        assertEquals(setOf(1), AccountSlots.occupiedSlots(context))
        assertEquals("Account 2", AccountSlots.label(context, 2))
        assertEquals("Personal", AccountSlots.label(context, 1))
        assertTrue("Expected reconnectPending=true to restart on fallback slot", reconnectPending)
        assertTrue("Expected account-scoped state to be cleared on fallback switch", clearedAccountState)
    }

    @Test
    fun loginScreenShowsSwitchAccountButtonOnlyWhenAnotherOccupiedSlotExists() {
        // Single-account state: active=1, occupied={1} -> Switch Account hidden.
        AccountSlots.setActiveSlot(context, 1)
        val controller1 = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity1 = controller1.get()
        activity1.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber())
        ShadowLooper.idleMainLooper()

        val btnSwitchHidden = activity1.findViewById<Button>(R.id.btn_switch_account)
        val btnProxy1 = activity1.findViewById<Button>(R.id.btn_login_proxy)
        assertNotNull(btnSwitchHidden)
        assertEquals(View.GONE, btnSwitchHidden.visibility)
        assertEquals(R.id.btn_config_credentials, btnProxy1.nextFocusDownId)
        controller1.pause().stop().destroy()
        ShadowLooper.idleMainLooper()

        // Multi-account add flow: active=2 (unauthenticated), occupied={1} -> Switch Account visible & focusable.
        AccountSlots.setActiveSlot(context, 2)
        val controller2 = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity2 = controller2.get()
        activity2.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber())
        ShadowLooper.idleMainLooper()

        val btnSwitchVisible = activity2.findViewById<Button>(R.id.btn_switch_account)
        val btnProxy2 = activity2.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig2 = activity2.findViewById<Button>(R.id.btn_config_credentials)
        assertEquals(View.VISIBLE, btnSwitchVisible.visibility)
        assertEquals(R.id.btn_switch_account, btnProxy2.nextFocusDownId)
        assertEquals(R.id.btn_login_proxy, btnSwitchVisible.nextFocusUpId)
        assertEquals(R.id.btn_config_credentials, btnSwitchVisible.nextFocusDownId)
        assertEquals(R.id.btn_switch_account, btnConfig2.nextFocusUpId)

        btnSwitchVisible.requestFocus()
        val tvSoftkeyCenter = activity2.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Accounts", tvSoftkeyCenter?.text?.toString())
        controller2.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun switchAccountToFreeSlotDefersOccupancyAndCancelLeavesSlotFree() {
        AccountSlots.setActiveSlot(context, 1)
        AccountSlots.markOccupied(context, 1)
        AccountSlots.setLabel(context, 1, "Personal")

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        var startedOk = false
        activity.telegramManager.switchAccountSlot(2) { ok, _ -> startedOk = ok }
        assertTrue(startedOk)
        assertEquals(2, AccountSlots.activeSlot(context))
        assertEquals("Free slot must remain unmarked until AuthorizationStateReady", setOf(1), AccountSlots.occupiedSlots(context))

        var returnedOk = false
        activity.telegramManager.switchAccountSlot(1) { ok, _ -> returnedOk = ok }
        assertTrue(returnedOk)
        assertEquals(1, AccountSlots.activeSlot(context))
        assertEquals("Abandoned slot 2 must remain free after returning to slot 1", setOf(1), AccountSlots.occupiedSlots(context))

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun chatListOptionsMenuShowsAccountsRowInMoreTools() {
        AccountSlots.setActiveSlot(context, 1)
        AccountSlots.markOccupied(context, 1)
        AccountSlots.markOccupied(context, 2)
        AccountSlots.setLabel(context, 1, "Personal")
        AccountSlots.setLabel(context, 2, "Work")

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val field = MainActivity::class.java.getDeclaredField("chatListOptionsDialogs\$delegate")
        field.isAccessible = true
        val lazyHolder = field.get(activity) as Lazy<*>
        val optionsDialogs = lazyHolder.value as ChatListOptionsDialogs
        optionsDialogs.showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val rootDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Chat Options dialog to open", rootDialog)
        val rootRv = rootDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rootRv)
        rootRv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rootRv.layout(0, 0, 320, 480)
        val moreToolsPos = (rootRv.adapter?.itemCount ?: 0) - 1
        assertTrue("Expected More Tools row at end of root menu", moreToolsPos >= 0)
        rootRv.findViewHolderForAdapterPosition(moreToolsPos)?.itemView?.performClick()
        ShadowLooper.idleMainLooper()

        val moreToolsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected More Tools dialog to open", moreToolsDialog)
        val rv = moreToolsDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        val firstRow = rv.findViewHolderForAdapterPosition(0)?.itemView
        assertNotNull("Expected first More Tools menu row to be bound", firstRow)
        val rowText =
            buildString {
                fun collect(v: View) {
                    if (v is TextView) append(v.text)
                    if (v is android.view.ViewGroup) {
                        for (i in 0 until v.childCount) collect(v.getChildAt(i))
                    }
                }
                collect(firstRow!!)
            }
        assertTrue(
            "Expected Accounts row with active name and occupied count, got: $rowText",
            rowText.contains("👥 Accounts: Personal (2 of 3)"),
        )
        moreToolsDialog.dismiss()
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }
}
