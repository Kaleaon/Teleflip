package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@Suppress("LargeClass")
@RunWith(RobolectricTestRunner::class)
class ActiveCallOverlayTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager

    private var activeTestActivity: MainActivity? = null

    @Before
    fun setUp() {
        tvLeft = mock(TextView::class.java)
        tvCenter = mock(TextView::class.java)
        tvRight = mock(TextView::class.java)
        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
    }

    @After
    fun tearDown() {
        activeTestActivity?.let { activity ->
            clearActiveCall(activity)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
        activeTestActivity = null
    }

    @Test
    fun testActiveCallModelCreationAndMuteToggle() {
        val call =
            ActiveCall(
                callId = 1001,
                userId = 42L,
                userName = "Alice Smith",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 45,
                isMuted = false,
                isSpeakerOn = false,
            )

        assertEquals(1001, call.callId)
        assertEquals(42L, call.userId)
        assertEquals("Alice Smith", call.userName)
        assertTrue(call.isOutgoing)
        assertEquals(CallState.READY, call.state)
        assertEquals(45, call.durationSec)
        assertFalse(call.isMuted)

        val mutedCall = call.copy(isMuted = true)
        assertTrue(mutedCall.isMuted)
    }

    @Test
    fun testInCallSoftkeysActiveCall() {
        var minimizeClicked = false
        var muteClicked = false
        var endCallClicked = false

        softkeyManager.update(
            left = "Minimize",
            center = "Mute",
            right = "End Call",
            onLeft = { minimizeClicked = true },
            onCenter = { muteClicked = true },
            onRight = { endCallClicked = true },
        )

        verify(tvLeft).text = "Minimize"
        verify(tvCenter).text = "Mute"
        verify(tvRight).text = "End Call"

        // Test LSK click (Minimize)
        val lskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val lskHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_LEFT, lskEvent)
        assertTrue(lskHandled)
        assertTrue(minimizeClicked)

        // Test Center click (Mute)
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val centerHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        assertTrue(centerHandled)
        assertTrue(muteClicked)

        // Test RSK click (End Call)
        val rskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val rskHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, rskEvent)
        assertTrue(rskHandled)
        assertTrue(endCallClicked)
    }

    @Test
    fun testMinimizedOverlaySoftkeys() {
        var returnToCallClicked = false
        var unmuteClicked = false
        var endCallClicked = false

        softkeyManager.update(
            left = "Return to Call",
            center = "Unmute",
            right = "End Call",
            onLeft = { returnToCallClicked = true },
            onCenter = { unmuteClicked = true },
            onRight = { endCallClicked = true },
        )

        verify(tvLeft).text = "Return to Call"
        verify(tvCenter).text = "Unmute"
        verify(tvRight).text = "End Call"

        val lskDescCaptor = ArgumentCaptor.forClass(CharSequence::class.java)
        verify(tvLeft).contentDescription = lskDescCaptor.capture()
        assertEquals("Return to Call softkey", lskDescCaptor.value.toString())

        // Test Return to Call action
        val lskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val lskHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_LEFT, lskEvent)
        assertTrue(lskHandled)
        assertTrue(returnToCallClicked)

        // Test Unmute action
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val centerHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        assertTrue(centerHandled)
        assertTrue(unmuteClicked)

        // Test End Call action
        val rskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val rskHandled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, rskEvent)
        assertTrue(rskHandled)
        assertTrue(endCallClicked)
    }

    @Test
    fun testHardwareCallKeyTriggersCenterOrReturnToCallAction() {
        var returnToCallTriggered = false
        softkeyManager.update(
            left = "Return to Call",
            center = "Mute",
            right = "End Call",
            onCenter = { returnToCallTriggered = true },
        )

        val callKeyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL)
        val handled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_CALL, callKeyEvent)
        assertTrue("KEYCODE_CALL should be handled by SoftkeyManager", handled)
        assertTrue("KEYCODE_CALL should trigger Center/Call action", returnToCallTriggered)
    }

    @Test
    fun testOverlayLayoutPlacementAndFocusAttributes() {
        val mainDoc = parseLayout("activity_main.xml")
        val rootChildren = mainDoc.documentElement.childNodes
        var overlayIndex = -1
        var containerIndex = -1
        for (i in 0 until rootChildren.length) {
            val child = rootChildren.item(i)
            val layoutAttr = child.attributes?.getNamedItem("layout")?.nodeValue
            val idAttr = child.attributes?.getNamedItemNS(androidNs, "id")?.nodeValue
            if (child.nodeName == "include" && layoutAttr == "@layout/view_active_call_overlay") {
                overlayIndex = i
            }
            if (idAttr == "@+id/main_container") {
                containerIndex = i
            }
        }
        assertTrue("view_active_call_overlay include should exist", overlayIndex >= 0)
        assertTrue("main_container should exist", containerIndex >= 0)
        assertTrue("view_active_call_overlay must appear above main_container", overlayIndex < containerIndex)

        val overlayDoc = parseLayout("view_active_call_overlay.xml")
        val root = overlayDoc.documentElement
        assertEquals("true", root.attributes.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        assertEquals("true", root.attributes.getNamedItemNS(androidNs, "clickable")?.nodeValue)
        assertEquals(
            "@drawable/bg_item_selector",
            root.attributes.getNamedItemNS(androidNs, "background")?.nodeValue,
        )
    }

    @Test
    fun testHostScreenSoftkeysSurviveOneSecondTimerUpdatesWhileBannerUnfocused() {
        val activity = createCleanActivity()
        val call =
            ActiveCall(
                callId = 501,
                userId = 42L,
                userName = "Alice",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 10,
                isMuted = false,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)

        // 1. CHAT_LIST
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertOverlayVisibleAndUnfocused(activity)
        assertSoftkeys(activity, "Options", "Open", "Exit")

        emitActiveCall(activity, call.copy(durationSec = 11))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("In Call • 00:11", activity.findViewById<TextView>(R.id.tv_overlay_status).text.toString())
        assertSoftkeys(activity, "Options", "Open", "Exit")

        // 2. CONVERSATION
        val chat = testChat(id = 42L, title = "Alice")
        activity.openConversation(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertOverlayVisibleAndUnfocused(activity)
        assertSoftkeys(activity, "Attach", "Quick", "Back")

        emitActiveCall(activity, call.copy(durationSec = 12))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("In Call • 00:12", activity.findViewById<TextView>(R.id.tv_overlay_status).text.toString())
        assertSoftkeys(activity, "Attach", "Quick", "Back")

        // 3. SETTINGS
        invokeNoArg(activity, "renderSettingsScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertOverlayVisibleAndUnfocused(activity)
        assertSoftkeys(activity, "Help", "Open", "Back")

        emitActiveCall(activity, call.copy(durationSec = 13))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSoftkeys(activity, "Help", "Open", "Back")

        // 4. PROFILE
        invokeWithChat(activity, "renderProfileScreen", chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertOverlayVisibleAndUnfocused(activity)
        assertSoftkeys(activity, "Open", "Open", "Back")

        emitActiveCall(activity, call.copy(durationSec = 14))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSoftkeys(activity, "Open", "Open", "Back")
    }

    @Test
    fun testConversationBannerFocusAndDownRestorePreservesDraft() {
        val activity = createCleanActivity()
        val call =
            ActiveCall(
                callId = 502,
                userId = 42L,
                userName = "Bob",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 42,
                isMuted = false,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)

        val chat = testChat(id = 42L, title = "Bob")
        activity.openConversation(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val etCompose = activity.findViewById<EditText>(R.id.et_message_input)
        etCompose.setText("Unsent draft")
        etCompose.requestFocus()
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        val initialChild = mainContainer.getChildAt(0)

        // D-pad Up from empty conversation compose input focuses the call banner
        val upHandled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue("DPAD_UP should move focus to call overlay", upHandled)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue("layout_active_call_overlay should have focus", overlay.hasFocus())
        assertSoftkeys(activity, "Return to Call", "Mute", "End Call")

        // Mute state change while banner is focused updates center label to Unmute
        emitActiveCall(activity, call.copy(isMuted = true, durationSec = 43))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSoftkeys(activity, "Return to Call", "Unmute", "End Call")

        // D-pad Down returns focus to compose box and restores softkeys without re-inflating or clearing draft
        val downHandled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("DPAD_DOWN should return focus to host screen", downHandled)
        assertFalse("layout_active_call_overlay should no longer have focus", overlay.hasFocus())
        assertTrue("et_message_input should regain focus", etCompose.hasFocus())
        assertSame("Conversation view must not be re-inflated", initialChild, mainContainer.getChildAt(0))
        assertEquals("Unsent draft must be preserved", "Unsent draft", etCompose.text.toString())
        assertSoftkeys(activity, "Attach", "Send", "Back")
    }

    @Test
    fun testChatListAndProfileDpadTraversalDoesNotReinflate() {
        val activity = createCleanActivity()
        val call =
            ActiveCall(
                callId = 503,
                userId = 42L,
                userName = "Carol",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 20,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)

        // CHAT_LIST
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        val chatListChild = mainContainer.getChildAt(0)
        val tabAll = activity.findViewById<View>(R.id.tab_all)
        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())

        val status = activity.findViewById<View>(R.id.tv_connection_status)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(status.hasFocus())
        assertSoftkeys(activity, "Options", "Status", "Exit")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(overlay.hasFocus())
        assertSoftkeys(activity, "Return to Call", "Mute", "End Call")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertFalse(overlay.hasFocus())
        assertTrue(status.hasFocus())
        assertSame("Chat list view must not be re-inflated on focus exit", chatListChild, mainContainer.getChildAt(0))
        assertSoftkeys(activity, "Options", "Status", "Exit")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(tabAll.hasFocus())
        assertSoftkeys(activity, "Options", "Open", "Exit")

        // Call ending while on CHAT_LIST also must not re-inflate
        emitActiveCall(activity, null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSame("Chat list view must not be re-inflated on call end", chatListChild, mainContainer.getChildAt(0))
        assertSoftkeys(activity, "Options", "Open", "Exit")

        // PROFILE
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)
        val chat = testChat(id = 42L, title = "Carol")
        invokeWithChat(activity, "renderProfileScreen", chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val profileChild = mainContainer.getChildAt(0)
        val firstVisible =
            listOf(
                R.id.layout_profile_avatar_container,
                R.id.layout_profile_phone_row,
                R.id.layout_profile_username_row,
                R.id.layout_profile_bio_row,
                R.id.btn_profile_tg_call,
            ).mapNotNull { activity.findViewById<View>(it) }.first { it.visibility == View.VISIBLE }
        assertEquals(R.id.layout_active_call_overlay, firstVisible.nextFocusUpId)
        firstVisible.requestFocus()

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(overlay.hasFocus())
        assertSoftkeys(activity, "Return to Call", "Mute", "End Call")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertFalse(overlay.hasFocus())
        assertSame("Profile view must not be re-inflated on focus exit", profileChild, mainContainer.getChildAt(0))
    }

    @Test
    fun testFocusedBannerIncomingPendingSoftkeysAndDeclinePassesZero() {
        val activity = createCleanActivity()
        val tmSpy = spy(activity.telegramManager)
        activity.telegramManager = tmSpy

        val pendingCall =
            ActiveCall(
                callId = 601,
                userId = 77L,
                userName = "Dave",
                isOutgoing = false,
                state = CallState.PENDING,
                durationSec = 15,
            )
        setLastHandledCallId(activity, pendingCall.callId)
        emitActiveCall(activity, pendingCall)
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        assertSoftkeys(activity, "Accept", "Return to Call", "Decline")

        // Press RSK (Decline) -> discardCall(callId, 0)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        verify(tmSpy).discardCall(601, 0)
    }

    @Test
    fun testFocusedBannerEndCallUsesActiveCallDurationSecNotStaleField() {
        val activity = createCleanActivity()
        val tmSpy = spy(activity.telegramManager)
        activity.telegramManager = tmSpy

        val activeCall =
            ActiveCall(
                callId = 602,
                userId = 88L,
                userName = "Eve",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 87,
            )
        setLastHandledCallId(activity, activeCall.callId)
        setStaleCallDurationSec(activity, 3)
        emitActiveCall(activity, activeCall)
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        assertSoftkeys(activity, "Return to Call", "Mute", "End Call")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        verify(tmSpy).endCurrentCall()
        verify(tmSpy).discardCall(602, 87)
        verify(tmSpy, never()).discardCall(602, 3)
    }

    @Test
    fun testTouchClickReturnsToInCallAndOverlayHiddenInModalOrRestrictedScreens() {
        val activity = createCleanActivity()
        val call =
            ActiveCall(
                callId = 603,
                userId = 99L,
                userName = "Frank",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 5,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertEquals(View.VISIBLE, overlay.visibility)

        // Modal dialog hides overlay
        activity.onDialogShown()
        assertEquals(View.GONE, overlay.visibility)
        activity.onDialogDismissed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, overlay.visibility)

        // Touch click returns to Screen.IN_CALL and hides overlay
        assertTrue(overlay.performClick())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(Screen.IN_CALL, getCurrentScreen(activity))
        assertEquals(View.GONE, overlay.visibility)
    }

    @Test
    fun testHidingFocusedCallOverlayOnChatListFocusesSelectedTabWhileDpadDownStillTargetsStatus() {
        val activity = createCleanActivity()
        val call =
            ActiveCall(
                callId = 604,
                userId = 100L,
                userName = "Grace",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 12,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        val status = activity.findViewById<View>(R.id.tv_connection_status)
        val tabAll = activity.findViewById<View>(R.id.tab_all)
        val tabUnread = activity.findViewById<View>(R.id.tab_unread)
        assertEquals(View.VISIBLE, overlay.visibility)

        // Explicit DPAD_DOWN from focused call overlay still steps down to tv_connection_status.
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_DOWN from active call overlay should still focus tv_connection_status", status.hasFocus())
        assertSoftkeys(activity, "Options", "Status", "Exit")

        // Hiding a focused call overlay restores focus to the selected tab instead of tv_connection_status.
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        emitActiveCall(activity, null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(View.GONE, overlay.visibility)
        assertFalse("tv_connection_status must not receive focus when call overlay hides", status.hasFocus())
        assertTrue("Selected tab should receive focus when call overlay hides", tabAll.hasFocus())
        assertSoftkeys(activity, "Options", "Open", "Exit")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_RIGHT should switch to Unread tab after call overlay hides", tabUnread.hasFocus())
    }

    private fun createCleanActivity(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activeTestActivity = activity
        clearActiveCall(activity)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        return activity
    }

    private fun clearActiveCall(activity: MainActivity) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = null
    }

    private fun assertOverlayVisibleAndUnfocused(activity: MainActivity) {
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        assertNotNull(overlay)
        assertEquals(View.VISIBLE, overlay.visibility)
        assertFalse("Banner should not hold focus by default", overlay.hasFocus())
    }

    private fun assertSoftkeys(
        activity: MainActivity,
        left: String,
        center: String,
        right: String,
    ) {
        assertEquals(left, activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals(center, activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals(right, activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }

    private fun emitActiveCall(
        activity: MainActivity,
        call: ActiveCall?,
    ) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = call
        invokeNoArg(activity, "updateActiveCallOverlay")
    }

    private fun setLastHandledCallId(
        activity: MainActivity,
        callId: Int?,
    ) {
        val field = MainActivity::class.java.getDeclaredField("lastHandledCallId")
        field.isAccessible = true
        field.set(activity, callId)
    }

    private fun setStaleCallDurationSec(
        activity: MainActivity,
        seconds: Int,
    ) {
        val field = MainActivity::class.java.getDeclaredField("callDurationSec")
        field.isAccessible = true
        field.setInt(activity, seconds)
    }

    private fun getCurrentScreen(activity: MainActivity): Screen {
        val field = MainActivity::class.java.getDeclaredField("currentScreen")
        field.isAccessible = true
        return field.get(activity) as Screen
    }

    private fun invokeNoArg(
        activity: MainActivity,
        methodName: String,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName)
        method.isAccessible = true
        method.invoke(activity)
    }

    private fun invokeWithChat(
        activity: MainActivity,
        methodName: String,
        chat: ChatModel,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName, ChatModel::class.java)
        method.isAccessible = true
        method.invoke(activity, chat)
    }

    private fun testChat(
        id: Long,
        title: String,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = title.take(2).uppercase(),
            chatType = ChatType.DIRECT,
        )

    private fun parseLayout(filename: String): org.w3c.dom.Document {
        val path = "src/main/res/layout/$filename"
        val file = File(path).takeIf { it.exists() } ?: File("app/$path")
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
    }
}
