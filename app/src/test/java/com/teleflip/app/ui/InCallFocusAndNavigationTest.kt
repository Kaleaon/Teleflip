package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class InCallFocusAndNavigationTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity

    private fun getLayoutFile(filename: String): File {
        val path = "src/main/res/layout/$filename"
        val file = File(path)
        if (file.exists()) return file
        return File("app/$path")
    }

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        setActiveCall(null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    @After
    fun tearDown() {
        setActiveCall(null)
        controller.pause().stop().destroy()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    @Test
    fun testInCallLayoutXmlFocusAttributes() {
        val file = getLayoutFile("view_in_call.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val acceptNode = findNodeById(doc, "@+id/btn_call_accept")
        assertNotNull("btn_call_accept should exist", acceptNode)
        assertEquals("true", getAttr(acceptNode, "focusable"))
        assertEquals("true", getAttr(acceptNode, "focusableInTouchMode"))
        assertEquals("@+id/btn_call_end", getAttr(acceptNode, "nextFocusUp"))
        assertEquals("@+id/btn_call_mute", getAttr(acceptNode, "nextFocusDown"))
        assertEquals("@+id/btn_call_accept", getAttr(acceptNode, "nextFocusLeft"))
        assertEquals("@+id/btn_call_accept", getAttr(acceptNode, "nextFocusRight"))

        val muteNode = findNodeById(doc, "@+id/btn_call_mute")
        assertNotNull("btn_call_mute should exist", muteNode)
        assertEquals("true", getAttr(muteNode, "focusable"))
        assertEquals("true", getAttr(muteNode, "focusableInTouchMode"))
        assertEquals("@+id/btn_call_accept", getAttr(muteNode, "nextFocusUp"))
        assertEquals("@+id/btn_call_end", getAttr(muteNode, "nextFocusDown"))
        assertEquals("@+id/btn_call_speaker", getAttr(muteNode, "nextFocusLeft"))
        assertEquals("@+id/btn_call_speaker", getAttr(muteNode, "nextFocusRight"))

        val speakerNode = findNodeById(doc, "@+id/btn_call_speaker")
        assertNotNull("btn_call_speaker should exist", speakerNode)
        assertEquals("true", getAttr(speakerNode, "focusable"))
        assertEquals("true", getAttr(speakerNode, "focusableInTouchMode"))
        assertEquals("@+id/btn_call_accept", getAttr(speakerNode, "nextFocusUp"))
        assertEquals("@+id/btn_call_end", getAttr(speakerNode, "nextFocusDown"))
        assertEquals("@+id/btn_call_mute", getAttr(speakerNode, "nextFocusLeft"))
        assertEquals("@+id/btn_call_mute", getAttr(speakerNode, "nextFocusRight"))

        val endNode = findNodeById(doc, "@+id/btn_call_end")
        assertNotNull("btn_call_end should exist", endNode)
        assertEquals("true", getAttr(endNode, "focusable"))
        assertEquals("true", getAttr(endNode, "focusableInTouchMode"))
        assertEquals("@+id/btn_call_mute", getAttr(endNode, "nextFocusUp"))
        assertEquals("@+id/btn_call_accept", getAttr(endNode, "nextFocusDown"))
        assertEquals("@+id/btn_call_end", getAttr(endNode, "nextFocusLeft"))
        assertEquals("@+id/btn_call_end", getAttr(endNode, "nextFocusRight"))
    }

    @Test
    fun testIncomingPendingCallFocusesAcceptButton() {
        val incomingCall =
            ActiveCall(
                callId = 100,
                userId = 200L,
                userName = "Alice",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        val showInCallScreenMethod = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        showInCallScreenMethod.isAccessible = true
        showInCallScreenMethod.invoke(activity, incomingCall)

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        assertNotNull("btn_call_accept should be in activity view hierarchy", btnAccept)
        assertEquals(View.VISIBLE, btnAccept.visibility)
        assertTrue("btn_call_accept should be focused for incoming pending calls", btnAccept.isFocused)
    }

    @Test
    fun testActiveCallFocusesMuteButton() {
        val activeCall =
            ActiveCall(
                callId = 101,
                userId = 201L,
                userName = "Bob",
                isOutgoing = true,
                state = CallState.READY,
            )

        val showInCallScreenMethod = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        showInCallScreenMethod.isAccessible = true
        showInCallScreenMethod.invoke(activity, activeCall)

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        assertNotNull("btn_call_mute should exist", btnMute)
        assertEquals(View.GONE, btnAccept.visibility)
        assertTrue("btn_call_mute should be focused for active call screens", btnMute.isFocused)
    }

    @Test
    fun testPendingToActiveCallTransitionTransfersFocusToMuteButton() {
        val pendingCall =
            ActiveCall(
                callId = 102,
                userId = 202L,
                userName = "Charlie",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        val showInCallScreenMethod = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        showInCallScreenMethod.isAccessible = true
        showInCallScreenMethod.invoke(activity, pendingCall)

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        assertTrue("btn_call_accept should initially be focused", btnAccept.isFocused)

        val connectedCall = pendingCall.copy(state = CallState.READY)
        val updateInCallUIMethod = MainActivity::class.java.getDeclaredMethod("updateInCallUI", ActiveCall::class.java)
        updateInCallUIMethod.isAccessible = true
        updateInCallUIMethod.invoke(activity, connectedCall)

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(View.GONE, btnAccept.visibility)
        assertTrue("btn_call_mute should receive focus after accept button becomes GONE", btnMute.isFocused)
    }

    @Test
    fun testDpadCenterKeyTriggersClickOnFocusedButton() {
        val activeCall =
            ActiveCall(
                callId = 103,
                userId = 203L,
                userName = "Dave",
                isOutgoing = true,
                state = CallState.READY,
            )

        val showInCallScreenMethod = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        showInCallScreenMethod.isAccessible = true
        showInCallScreenMethod.invoke(activity, activeCall)

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        assertTrue("btn_call_mute should be focused", btnMute.isFocused)

        var clicked = false
        btnMute.setOnClickListener { clicked = true }

        val centerKeyEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = activity.dispatchKeyEvent(centerKeyEvent)

        assertTrue("dispatchKeyEvent should consume DPAD_CENTER event for focused button", handled)
        assertTrue("Focused button click listener should be invoked on DPAD_CENTER press", clicked)
    }

    @Test
    fun testIncomingPendingDpadNavigationKeepsFocusOnSelectedButton() {
        val incomingCall =
            ActiveCall(
                callId = 104,
                userId = 204L,
                userName = "Eve",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        setActiveCall(incomingCall)
        showInCallScreen(incomingCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)
        val btnEnd = activity.findViewById<Button>(R.id.btn_call_end)

        assertTrue("Initial focus should land on btn_call_accept", btnAccept.isFocused)

        for (target in listOf(btnMute, btnSpeaker, btnEnd)) {
            assertTrue("Target button should accept focus", target.requestFocus())
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            assertEquals("Focus should stay on selected button after focus listener", target, focusedView())
            assertTrue("Selected button should remain focused", target.isFocused)

            updateInCallUI(incomingCall)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            assertEquals("Focus should stay on selected button after updateInCallUI", target, focusedView())
            assertTrue("Selected button should remain focused after updateInCallUI", target.isFocused)
        }
    }

    @Test
    fun testIncomingPendingImmediateMoveNotOverriddenByInitialPostedFocus() {
        val incomingCall =
            ActiveCall(
                callId = 105,
                userId = 205L,
                userName = "Frank",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        setActiveCall(incomingCall)
        showInCallScreen(incomingCall)

        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        assertTrue("btn_call_mute should accept focus before queued posts run", btnMute.requestFocus())

        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Queued initial focus post must not override D-pad move", btnMute, focusedView())
        assertTrue("btn_call_mute should stay focused", btnMute.isFocused)
    }

    @Test
    fun testIncomingPendingMuteAndSpeakerTogglesPreserveButtonFocus() {
        val incomingCall =
            ActiveCall(
                callId = 106,
                userId = 206L,
                userName = "Grace",
                isOutgoing = false,
                state = CallState.PENDING,
                isSpeakerOn = true,
            )

        setActiveCall(incomingCall)
        showInCallScreen(incomingCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)

        assertTrue("btn_call_mute should accept focus", btnMute.requestFocus())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        btnMute.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Unmute Mic", btnMute.text.toString())
        assertEquals("Toggling mute while ringing should keep focus on btn_call_mute", btnMute, focusedView())
        assertTrue("btn_call_mute should remain focused after toggle", btnMute.isFocused)

        assertEquals("Earpiece", btnSpeaker.text.toString())
        assertTrue("btn_call_speaker should accept focus", btnSpeaker.requestFocus())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        btnSpeaker.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Speaker", btnSpeaker.text.toString())
        assertEquals("Toggling speaker while ringing should keep focus on btn_call_speaker", btnSpeaker, focusedView())
        assertTrue("btn_call_speaker should remain focused after toggle", btnSpeaker.isFocused)
    }

    @Test
    fun testIncomingPendingLostFocusRecoversToAcceptButton() {
        val incomingCall =
            ActiveCall(
                callId = 107,
                userId = 207L,
                userName = "Heidi",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        setActiveCall(incomingCall)
        showInCallScreen(incomingCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        assertTrue("Initial focus should land on btn_call_accept", btnAccept.isFocused)

        btnAccept.clearFocus()
        updateInCallUI(incomingCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Lost focus while ringing should recover to btn_call_accept", btnAccept, focusedView())
        assertTrue("btn_call_accept should regain focus", btnAccept.isFocused)
    }

    @Test
    fun testIncomingPendingToActiveTransitionFocusesMuteWithActiveCallPopulated() {
        val incomingCall =
            ActiveCall(
                callId = 108,
                userId = 208L,
                userName = "Ivan",
                isOutgoing = false,
                state = CallState.PENDING,
            )

        setActiveCall(incomingCall)
        showInCallScreen(incomingCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        assertTrue("btn_call_accept should initially be focused", btnAccept.isFocused)

        val connectedCall = incomingCall.copy(state = CallState.READY)
        setActiveCall(connectedCall)
        updateInCallUI(connectedCall)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(View.GONE, btnAccept.visibility)
        assertEquals("Pending-to-active transition should focus btn_call_mute", btnMute, focusedView())
        assertTrue("btn_call_mute should be focused after transition", btnMute.isFocused)
    }

    @Test
    fun testActiveCallOverlayRoundTripDpadNavigationWithCallsScreen() {
        val activeCall =
            ActiveCall(
                callId = 109,
                userId = 209L,
                userName = "Judy",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 42,
            )

        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(Screen.CALLS, activity.currentScreen)

        val lastHandledField = MainActivity::class.java.getDeclaredField("lastHandledCallId")
        lastHandledField.isAccessible = true
        lastHandledField.set(activity, activeCall.callId)
        setActiveCall(activeCall)
        val updateOverlayMethod = MainActivity::class.java.getDeclaredMethod("updateActiveCallOverlay")
        updateOverlayMethod.isAccessible = true
        updateOverlayMethod.invoke(activity)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        assertEquals(View.VISIBLE, overlay.visibility)
        assertTrue(overlay.requestFocus() || overlay.requestFocusFromTouch())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Active call overlay should be focused", overlay.hasFocus())
        assertEquals("Mute", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_DOWN from overlay should focus selected Calls tab", tabAll.hasFocus())
        assertEquals("Select", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_UP from Calls tab should return focus to active call overlay", overlay.hasFocus())
        assertEquals("Mute", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
    }

    private fun focusedView(): View? = activity.currentFocus ?: activity.window?.decorView?.findFocus()

    private fun setActiveCall(call: ActiveCall?) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = call
    }

    private fun showInCallScreen(call: ActiveCall) {
        val method = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        method.isAccessible = true
        method.invoke(activity, call)
    }

    private fun updateInCallUI(call: ActiveCall) {
        val method = MainActivity::class.java.getDeclaredMethod("updateInCallUI", ActiveCall::class.java)
        method.isAccessible = true
        method.invoke(activity, call)
    }

    private fun getAttr(
        node: org.w3c.dom.Node?,
        attrName: String,
    ): String? {
        return node?.attributes?.getNamedItemNS(androidNs, attrName)?.nodeValue
    }

    private fun findNodeById(
        node: org.w3c.dom.Node,
        targetId: String,
    ): org.w3c.dom.Node? {
        var result: org.w3c.dom.Node? = null
        if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
            val element = node as org.w3c.dom.Element
            val idAttr = element.getAttributeNS(androidNs, "id")
            if (idAttr == targetId || idAttr == targetId.replace("@+id/", "@id/")) {
                result = element
            }
        }
        if (result == null) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val found = findNodeById(children.item(i), targetId)
                if (found != null) {
                    result = found
                    break
                }
            }
        }
        return result
    }
}
