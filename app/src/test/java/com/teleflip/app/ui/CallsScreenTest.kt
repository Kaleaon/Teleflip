package com.teleflip.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h640dp")
class CallsScreenTest {
    private lateinit var context: Context
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var tdClient: Client
    private val sentFunctions = mutableListOf<TdApi.Function<*>>()
    private val sentHandlers = mutableListOf<Client.ResultHandler>()

    private class NoOpTransport : CallTransport {
        override fun protocol() = TdApi.CallProtocol(true, true, 92, 220, arrayOf("supported"))

        override fun start(
            callId: Int,
            isOutgoing: Boolean,
            ready: TdApi.CallStateReady,
            initiallyMuted: Boolean,
            onSignaling: (ByteArray) -> Unit,
            onState: (TransportState) -> Unit,
        ) = Unit

        override fun receiveSignaling(
            callId: Int,
            data: ByteArray,
        ) = Unit

        override fun setMuted(
            callId: Int,
            muted: Boolean,
        ) = Unit

        override fun stop(callId: Int) = Unit
    }

    @Before
    fun setUp() {
        // #294 made unlock verify async (PBKDF2 offloaded);
        // unconfined dispatchers keep it synchronous in tests.
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        PasscodeManager.disablePasscode(context)
        NotificationHelper.resetChannelsCreatedForTests()
        sentFunctions.clear()
        sentHandlers.clear()

        tdClient = mock(Client::class.java)
        `when`(tdClient.send(any(), any())).thenAnswer { invocation ->
            sentFunctions.add(invocation.getArgument(0))
            sentHandlers.add(invocation.getArgument(1))
            Unit
        }
    }

    @After
    fun tearDown() {
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        if (::controller.isInitialized) {
            runCatching {
                controller.get().telegramManager.clearMissedCallCount()
                controller.pause().stop().destroy()
            }
        }
        PasscodeManager.disablePasscode(context)
        TelegramManager.resetInstanceForTesting()
        ShadowLooper.idleMainLooper()
    }

    private fun launchMainActivity(intent: Intent = Intent(context, MainActivity::class.java)): MainActivity {
        val tm =
            TelegramManager(
                context,
                transportFactory = { NoOpTransport() },
                audioFactory = { mock(CallAudioSession::class.java) },
                tonePlayerFactory = { mock(CallTonePlayer::class.java) },
                protocolProvider = { NoOpTransport().protocol() },
            )
        TelegramManager.setInstanceForTesting(tm)
        tm.setTdClientForTesting(tdClient)
        tm.setAuthStateForTesting(AuthState.Ready)
        tm.setConnectionStateForTesting("Ready")
        tm.setAuthQueryInProgressForTesting(false)

        controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        activity = controller.get()
        activity.telegramManager.setTdClientForTesting(tdClient)
        ShadowLooper.idleMainLooper()
        return activity
    }

    private fun respondLatestCallSearch(
        messages: Array<TdApi.Message>,
        nextOffset: String = "",
    ) {
        val idx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        assertTrue("Expected a SearchCallMessages request", idx >= 0)
        sentHandlers[idx].onResult(TdApi.FoundMessages(messages.size, messages, nextOffset))
        ShadowLooper.idleMainLooper()
    }

    private fun awaitAdapterCount(
        rv: RecyclerView,
        expected: Int,
    ) {
        repeat(40) {
            ShadowLooper.idleMainLooper()
            if (rv.adapter?.itemCount == expected) return
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(expected, rv.adapter?.itemCount)
    }

    private fun callMessage(
        id: Long,
        chatId: Long,
        isOutgoing: Boolean,
        reason: TdApi.CallDiscardReason,
        duration: Int = 0,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            this.isOutgoing = isOutgoing
            this.date = 1_700_000_000 + id.toInt()
            this.content = TdApi.MessageCall(id, false, reason, duration)
        }

    @Test
    fun callKeyHoldOnChatListOpensCallsScreenAndBackReturnsToChatList() {
        launchMainActivity()
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)

        // Tap is voice input (Dec 24 2026); the calls screen moved
        // to holding the Call key.
        assertTrue(activity.dispatchKeyEvent(KeyEvent(1_000L, 1_000L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(1_000L, 1_700L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CALL, 0)))
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.CALLS, activity.currentScreen)
        assertFalse(activity.callsScreen.isOnlyMissedTab)
        val req = sentFunctions.lastOrNull { it is TdApi.SearchCallMessages } as? TdApi.SearchCallMessages
        assertNotNull(req)
        assertEquals(false, req!!.onlyMissed)

        // Right softkey returns to CHAT_LIST
        activity.findViewById<TextView>(R.id.tv_softkey_right).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
    }

    @Test
    fun tabSwitchingQueriesOnlyMissedAndPreservesFocus() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()

        respondLatestCallSearch(
            arrayOf(
                callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30),
                callMessage(2L, 20L, false, TdApi.CallDiscardReasonMissed(), 0),
            ),
        )

        // Press D-pad Right to switch to Missed tab
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.idleMainLooper()
        assertTrue(activity.callsScreen.isOnlyMissedTab)

        val missedReq = sentFunctions.last { it is TdApi.SearchCallMessages } as TdApi.SearchCallMessages
        assertEquals(true, missedReq.onlyMissed)
        respondLatestCallSearch(
            arrayOf(callMessage(2L, 20L, false, TdApi.CallDiscardReasonMissed(), 0)),
        )

        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        // Press '*' to toggle back to All tab
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        ShadowLooper.idleMainLooper()
        assertFalse(activity.callsScreen.isOnlyMissedTab)
        val allReq = sentFunctions.last { it is TdApi.SearchCallMessages } as TdApi.SearchCallMessages
        assertEquals(false, allReq.onlyMissed)
    }

    @Test
    fun paginationAppendsOlderPagesWithoutDuplicates() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()

        val firstPage =
            Array(5) { i ->
                callMessage(100L + i, 500L + i, false, TdApi.CallDiscardReasonHungUp(), 20)
            }
        respondLatestCallSearch(firstPage, nextOffset = "page_2")

        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        assertEquals(5, rv.adapter?.itemCount)

        // D-pad down triggers prefetch near bottom
        repeat(4) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            ShadowLooper.idleMainLooper()
        }

        val page2Req = sentFunctions.last { it is TdApi.SearchCallMessages } as TdApi.SearchCallMessages
        assertEquals("page_2", page2Req.offset)

        // Respond with one overlapping ID (104L) and one new ID (105L)
        respondLatestCallSearch(
            arrayOf(
                callMessage(104L, 504L, false, TdApi.CallDiscardReasonHungUp(), 20),
                callMessage(105L, 505L, false, TdApi.CallDiscardReasonMissed(), 0),
            ),
            nextOffset = "",
        )

        awaitAdapterCount(rv, 6)
    }

    @Test
    fun callKeyAndLeftSoftkeyOptionsWorkOnFocusedCallRow() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()

        respondLatestCallSearch(
            arrayOf(callMessage(10L, 4242L, false, TdApi.CallDiscardReasonMissed(), 0)),
        )
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        // Left softkey opens OptionsMenuDialog with Telegram Call, Cellular Dialer, Open Chat, View Profile
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
        ShadowLooper.idleMainLooper()

        // Holding KEYCODE_CALL redials the focused caller via initiateAudioCall -> TdApi.CreateCall
        assertTrue(activity.dispatchKeyEvent(KeyEvent(1_000L, 1_000L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(1_000L, 1_700L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CALL, 0)))
        ShadowLooper.idleMainLooper()
        val createIdx = sentFunctions.indexOfLast { it is TdApi.CreateCall }
        assertTrue("Expected TdApi.CreateCall to be sent on redial", createIdx >= 0)
        val createCall = sentFunctions[createIdx] as TdApi.CreateCall
        assertEquals(4242L, createCall.userId)
        // Complete CreateCall callback so singleton callRequestPending resets cleanly
        sentHandlers[createIdx].onResult(TdApi.Error(500, "test_cleanup"))
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun missedCallNotificationIntentRespectsPasscodeLockAndOpensMissedTab() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, true)
            }
        launchMainActivity(intent)

        assertEquals(Screen.PASSCODE_LOCK, activity.currentScreen)
        assertTrue(activity.pendingOpenMissedCalls)

        activity.passcodeEntry = "1234"
        activity.attemptPasscodeUnlock()
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.CALLS, activity.currentScreen)
        assertTrue(activity.callsScreen.isOnlyMissedTab)
        assertFalse(activity.pendingOpenMissedCalls)
    }

    @Test
    fun chatListOptionsShowsCallsEntryWithMissedBadge() {
        launchMainActivity()
        activity.telegramManager.handleCallUpdate(
            TdApi.Call().apply {
                id = 301
                userId = 10L
                isOutgoing = false
                state = TdApi.CallStateDiscarded(TdApi.CallDiscardReasonMissed(), false, false, false)
            },
        )
        ShadowLooper.idleMainLooper()
        assertEquals(1, activity.telegramManager.missedCallCount.value)

        // Open Chat Options via Left softkey
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 640)
        val callsRow =
            (0 until (rv.adapter?.itemCount ?: 0))
                .mapNotNull { rv.findViewHolderForAdapterPosition(it)?.itemView }
                .firstOrNull { row ->
                    row.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()?.contains("Calls") == true
                }
        assertNotNull(callsRow)
        val label = callsRow!!.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        assertEquals("📞 Calls (1 missed)", label)

        callsRow.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.CALLS, activity.currentScreen)
        assertEquals(0, activity.telegramManager.missedCallCount.value)
    }

    private fun emitActiveCall(call: ActiveCall?) {
        val lastHandledField = MainActivity::class.java.getDeclaredField("lastHandledCallId")
        lastHandledField.isAccessible = true
        if (call != null) {
            lastHandledField.set(activity, call.callId)
        }
        val activeCallField = TelegramManager::class.java.getDeclaredField("_activeCall")
        activeCallField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = activeCallField.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = call
        val updateMethod = MainActivity::class.java.getDeclaredMethod("updateActiveCallOverlay")
        updateMethod.isAccessible = true
        updateMethod.invoke(activity)
        ShadowLooper.idleMainLooper()
    }

    private fun assertSoftkeys(
        left: String,
        center: String,
        right: String,
    ) {
        assertEquals(left, activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals(center, activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals(right, activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }

    @Test
    fun activeCallOverlayDpadDownExitsToCallsTabAndRestoresSoftkeys() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(
            arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)),
        )

        val call =
            ActiveCall(
                callId = 701,
                userId = 10L,
                userName = "Alice",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 15,
            )
        emitActiveCall(call)

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertEquals(View.VISIBLE, overlay.visibility)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertTrue(overlay.hasFocus())
        assertSoftkeys("Return to Call", "Mute", "End Call")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()

        assertFalse(overlay.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.tab_calls_all).hasFocus())
        assertSoftkeys("Options", "Select", "Back")
    }

    @Test
    fun activeCallEndWhileOverlayFocusedOnCallsRestoresTabFocusAndSoftkeys() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = true)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(emptyArray())

        val call =
            ActiveCall(
                callId = 702,
                userId = 20L,
                userName = "Bob",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 25,
            )
        emitActiveCall(call)

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertTrue(overlay.hasFocus())
        assertSoftkeys("Return to Call", "Mute", "End Call")

        emitActiveCall(call.copy(state = CallState.DISCARDED))

        assertEquals(View.GONE, overlay.visibility)
        assertFalse(overlay.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.tab_calls_missed).hasFocus())
        assertSoftkeys("Options", "Select", "Back")
    }

    @Test
    fun centerKeyAndSoftkeyOnCallsTabClickTabInsteadOfRedialing() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(
            arrayOf(callMessage(10L, 4242L, false, TdApi.CallDiscardReasonMissed(), 0)),
        )
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        assertTrue(tabMissed.requestFocus() || tabMissed.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()

        assertTrue(activity.callsScreen.isOnlyMissedTab)
        assertTrue(tabMissed.hasFocus())
        assertFalse("Center press on Calls tab must not redial", sentFunctions.any { it is TdApi.CreateCall })

        respondLatestCallSearch(
            arrayOf(callMessage(10L, 4242L, false, TdApi.CallDiscardReasonMissed(), 0)),
        )
        awaitAdapterCount(rv, 1)

        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()

        activity.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse(activity.callsScreen.isOnlyMissedTab)
        assertTrue(tabAll.hasFocus())
        assertFalse("Center softkey tap on Calls tab must not redial", sentFunctions.any { it is TdApi.CreateCall })
    }

    @Test
    fun tabSwitchMovesFocusToSelectedTabAndEmptyTabDoesNotStealOverlayFocus() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(
            arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)),
        )
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        // With tab focused, D-pad Right switches tab and moves focus to Missed tab immediately
        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.idleMainLooper()
        assertTrue(activity.callsScreen.isOnlyMissedTab)
        assertTrue(tabMissed.hasFocus())

        // Empty response keeps focus on Missed tab when list is hidden
        respondLatestCallSearch(emptyArray())
        assertEquals(View.GONE, rv.visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_calls_empty).visibility)
        assertTrue(tabMissed.hasFocus())

        // Switch back to populated All tab (row gets focus), then switch to empty Missed tab
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(
            arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)),
        )
        awaitAdapterCount(rv, 1)

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(emptyArray())
        assertEquals(View.GONE, rv.visibility)
        assertTrue(tabMissed.hasFocus())

        // Async empty page load must not steal focus from layout_active_call_overlay
        val call =
            ActiveCall(
                callId = 703,
                userId = 30L,
                userName = "Carol",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 5,
            )
        emitActiveCall(call)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertTrue(overlay.hasFocus())

        activity.callsScreen.switchTab(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(emptyArray())

        assertTrue("Empty page load must not steal focus from active call overlay", overlay.hasFocus())
    }

    private fun readyCall(
        callId: Int,
        userId: Long,
        userName: String,
    ) = ActiveCall(callId, userId, userName, isOutgoing = true, state = CallState.READY, durationSec = 10)

    @Test
    fun dpadUpFromCallsTabsReturnsToVisibleActiveCallOverlay() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)))

        val call = readyCall(704, 10L, "Alice")
        emitActiveCall(call)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)

        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertSoftkeys("Options", "Select", "Back")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("DPAD_UP from All tab should return focus to active call overlay", overlay.hasFocus())
        assertSoftkeys("Return to Call", "Mute", "End Call")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue(tabAll.hasFocus())
        assertSoftkeys("Options", "Select", "Back")

        assertTrue(tabMissed.requestFocus() || tabMissed.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("DPAD_UP from Missed tab should return focus to active call overlay", overlay.hasFocus())

        // When overlay is hidden, DPAD_UP from tab must not focus overlay
        emitActiveCall(call.copy(state = CallState.DISCARDED))
        assertEquals(View.GONE, overlay.visibility)
        assertTrue(tabAll.hasFocus())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        ShadowLooper.idleMainLooper()
        assertFalse(overlay.hasFocus())
        assertTrue(tabAll.hasFocus())
    }

    @Test
    fun focusMovementUpdatesCenterSoftkeyWithoutSwitchingTabs() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        assertSoftkeys("Options", "", "Back")

        respondLatestCallSearch(arrayOf(callMessage(10L, 4242L, false, TdApi.CallDiscardReasonMissed(), 0)))
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        val row0 = rv.findViewHolderForAdapterPosition(0)?.itemView
        assertNotNull(row0)
        assertTrue("Initial entry should focus row 0", row0!!.hasFocus())
        assertSoftkeys("Options", "Call", "Back")

        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        val searchesBeforeFocus = sentFunctions.count { it is TdApi.SearchCallMessages }
        assertTrue(tabMissed.requestFocus() || tabMissed.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertFalse("Focusing Missed tab must not trigger switchTab", activity.callsScreen.isOnlyMissedTab)
        assertEquals(searchesBeforeFocus, sentFunctions.count { it is TdApi.SearchCallMessages })
        assertSoftkeys("Options", "Select", "Back")

        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertSoftkeys("Options", "Select", "Back")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue(row0.hasFocus())
        assertSoftkeys("Options", "Call", "Back")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()
        val createIdx = sentFunctions.indexOfLast { it is TdApi.CreateCall }
        assertTrue("Center key on focused call row should initiate call", createIdx >= 0)
        sentHandlers[createIdx].onResult(TdApi.Error(500, "test_cleanup"))
        ShadowLooper.idleMainLooper()

        val titleView = activity.findViewById<View>(R.id.tv_calls_title)
        titleView.isFocusable = true
        titleView.isFocusableInTouchMode = true
        assertTrue(titleView.requestFocus() || titleView.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        assertSoftkeys("Options", "", "Back")
    }

    @Test
    fun tabSwitchesWhileTabFocusedRetainTabFocusAfterNonEmptyPageLoad() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)))
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue(tabAll.hasFocus())

        val keySteps =
            listOf(
                KeyEvent.KEYCODE_DPAD_RIGHT to true,
                KeyEvent.KEYCODE_DPAD_LEFT to false,
                KeyEvent.KEYCODE_STAR to true,
                KeyEvent.KEYCODE_POUND to false,
            )
        for ((keyCode, expectMissed) in keySteps) {
            assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            ShadowLooper.idleMainLooper()
            val msg =
                if (expectMissed) {
                    callMessage(2L, 20L, false, TdApi.CallDiscardReasonMissed(), 0)
                } else {
                    callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)
                }
            respondLatestCallSearch(arrayOf(msg))
            awaitAdapterCount(rv, 1)
            assertEquals(expectMissed, activity.callsScreen.isOnlyMissedTab)
            assertTrue((if (expectMissed) tabMissed else tabAll).hasFocus())
            assertSoftkeys("Options", "Select", "Back")
        }

        assertTrue(tabMissed.requestFocus() || tabMissed.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        tabMissed.performClick()
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(arrayOf(callMessage(2L, 20L, false, TdApi.CallDiscardReasonMissed(), 0)))
        awaitAdapterCount(rv, 1)
        assertTrue(activity.callsScreen.isOnlyMissedTab)
        assertTrue("Missed tab should keep focus after click load", tabMissed.hasFocus())
        assertSoftkeys("Options", "Select", "Back")
    }

    @Test
    fun asyncPageLoadDoesNotStealFocusFromActiveCallOverlayOrOpenDialog() {
        launchMainActivity()
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(arrayOf(callMessage(1L, 10L, false, TdApi.CallDiscardReasonHungUp(), 30)))
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        val call = readyCall(705, 30L, "Dan")
        emitActiveCall(call)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()

        activity.callsScreen.switchTab(onlyMissed = true)
        ShadowLooper.idleMainLooper()
        respondLatestCallSearch(arrayOf(callMessage(2L, 20L, false, TdApi.CallDiscardReasonMissed(), 0)))
        awaitAdapterCount(rv, 1)
        assertTrue("Non-empty page load must not steal focus from active call overlay", overlay.hasFocus())
        assertSoftkeys("Return to Call", "Mute", "End Call")

        emitActiveCall(call.copy(state = CallState.DISCARDED))
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        val freshRv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing && activity.activeDialogCount > 0)

        respondLatestCallSearch(arrayOf(callMessage(3L, 30L, false, TdApi.CallDiscardReasonHungUp(), 45)))
        awaitAdapterCount(freshRv, 1)
        assertTrue("Dialog should remain open after async load", dialog.isShowing)
        assertFalse("Async load must not focus row 0 while modal dialog is open", freshRv.hasFocus())
        assertFalse("Async load must not focus tabs while modal dialog is open", tabAll.hasFocus() || tabMissed.hasFocus())
        dialog.dismiss()
        ShadowLooper.idleMainLooper()
    }
}
